package com.example.myapplication.share

import android.content.ContentValues
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.example.myapplication.ShareSheetActivity
import com.example.myapplication.util.TAG
import com.example.myapplication.util.cleanUserInputUrl
import com.example.myapplication.util.normalizePageUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@Suppress("DEPRECATION")
internal fun handleIncomingIntent(
    activity: ComponentActivity,
    intent: Intent?,
    onLinkReceived: (String) -> Unit
) {
    if (intent == null) return
    val type = intent.type.orEmpty().lowercase()
    val uris: List<Uri> = when (intent.action) {
        Intent.ACTION_SEND_MULTIPLE -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            }.orEmpty()
        }
        Intent.ACTION_SEND -> {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            }
            listOfNotNull(uri)
        }
        else -> emptyList()
    }
    val isMediaShare = uris.isNotEmpty() && (
        type.startsWith("image/") ||
            type.startsWith("video/") ||
            uris.any {
                val mime = runCatching { activity.contentResolver.getType(it) }
                    .getOrNull()
                    .orEmpty()
                mime.startsWith("image/") || mime.startsWith("video/")
            }
        )
    val sharedTextUrl = extractSharedUrl(intent)
    if (isMediaShare) {
        if (sharedTextUrl.isNotBlank()) {
            // Social apps often share a post preview image/video together with the post link.
            // Prefer resolving the shared post link instead of only saving the preview.
            val shareIntent = Intent(activity, ShareSheetActivity::class.java).apply {
                action = Intent.ACTION_SEND
                setType("text/plain")
                putExtra(Intent.EXTRA_TEXT, sharedTextUrl)
            }
            activity.startActivity(shareIntent)
        } else {
            onLinkReceived("")
            saveSharedMedia(activity, uris, type)
        }
    } else {
        onLinkReceived(sharedTextUrl)
    }
}

private val SHARED_HTTP_URL_REGEX =
    Regex("(?:https?://|www\\.)[^\\s<>\"']+", RegexOption.IGNORE_CASE)
private val SHARED_BARE_URL_REGEX =
    Regex("(?<![\\w./])(?:[A-Za-z0-9-]+\\.)+(?:[A-Za-z]{2,})(?:/[^\\s<>\"']*)?", RegexOption.IGNORE_CASE)

private fun findUrlInSharedText(text: String): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val httpMatch = SHARED_HTTP_URL_REGEX.find(trimmed)?.value
    if (httpMatch != null) {
        val cleaned = cleanUserInputUrl(httpMatch)
        return normalizePageUrl(cleaned).takeIf { it.isNotBlank() }
    }
    val bareMatch = SHARED_BARE_URL_REGEX.find(trimmed)?.value
    if (bareMatch != null) {
        val cleaned = cleanUserInputUrl(bareMatch)
        return normalizePageUrl(cleaned).takeIf { it.isNotBlank() }
    }
    return null
}

@Suppress("DEPRECATION")
internal fun extractSharedUrl(intent: Intent?): String {
    if (intent == null) return ""
    val texts = mutableListOf<String>()

    fun addText(value: CharSequence?) {
        val text = value?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) texts += text
    }

    addText(runCatching { intent.getCharSequenceExtra(Intent.EXTRA_TEXT) }.getOrNull())
    addText(runCatching { intent.getStringExtra(Intent.EXTRA_TEXT) }.getOrNull())
    runCatching {
        intent.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT)?.forEach { addText(it) }
    }
    runCatching {
        intent.getStringArrayListExtra(Intent.EXTRA_TEXT)?.forEach { addText(it) }
    }
    addText(runCatching { intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT) }.getOrNull())
    addText(intent.dataString)
    intent.clipData?.let { clip ->
        for (index in 0 until clip.itemCount) {
            val item = clip.getItemAt(index)
            addText(item.text)
            addText(item.htmlText)
            addText(item.uri?.toString())
            addText(runCatching { item.intent?.dataString }.getOrNull())
        }
    }
    runCatching {
        intent.extras?.keySet()?.forEach { key ->
            when (val value = intent.extras?.get(key)) {
                is CharSequence -> addText(value)
                is Array<*> -> value.forEach { if (it is CharSequence) addText(it) }
                is ArrayList<*> -> value.forEach { if (it is CharSequence) addText(it) }
                else -> Unit
            }
        }
    }

    for (text in texts) {
        val direct = findUrlInSharedText(text)
        if (direct != null) return direct
    }
    return texts.firstOrNull().orEmpty()
}

@Suppress("DEPRECATION")
private fun saveSharedMedia(
    activity: ComponentActivity,
    uris: List<Uri>,
    fallbackMime: String
) {
    activity.lifecycleScope.launch {
        var saved = 0
        var lastFolder = ""
        withContext(Dispatchers.IO) {
            uris.forEachIndexed { index, uri ->
                val mime = runCatching { activity.contentResolver.getType(uri) }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: fallbackMime.ifBlank { "application/octet-stream" }
                val isVideo = mime.startsWith("video/")
                val ext = extensionForMime(mime)
                val folder = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
                val name = sharedDisplayName(activity, uri, index, ext)
                val ok = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val collection = if (isVideo) {
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        } else {
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                        }
                        val values = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                            put(MediaStore.MediaColumns.MIME_TYPE, mime)
                            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                        val itemUri = activity.contentResolver.insert(collection, values)
                            ?: error("MediaStore insert failed")
                        activity.contentResolver.openOutputStream(itemUri)?.use { out ->
                            activity.contentResolver.openInputStream(uri)?.use { input ->
                                input.copyTo(out)
                            } ?: error("Cannot open shared input")
                        } ?: error("Cannot open MediaStore output")
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        activity.contentResolver.update(itemUri, values, null, null)
                    } else {
                        val dir = Environment.getExternalStoragePublicDirectory(folder)
                        if (!dir.exists()) dir.mkdirs()
                        val file = File(dir, name)
                        activity.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(file).use { out -> input.copyTo(out) }
                        } ?: error("Cannot open shared input")
                        MediaScannerConnection.scanFile(
                            activity,
                            arrayOf(file.absolutePath),
                            arrayOf(mime),
                            null
                        )
                    }
                    true
                }.getOrElse { e ->
                    Log.e(TAG, "Failed to save shared media $uri", e)
                    false
                }
                if (ok) {
                    saved++
                    lastFolder = folder
                }
            }
        }
        val message = if (saved > 0) {
            "Saved $saved file(s) to $lastFolder"
        } else {
            "Could not save shared media"
        }
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }
}

private fun sharedDisplayName(activity: ComponentActivity, uri: Uri, index: Int, ext: String): String {
    val queried = runCatching {
        activity.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    val safe = queried
        ?.takeIf { it.isNotBlank() }
        ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
    if (!safe.isNullOrBlank()) {
        return if (safe.contains('.')) safe else "$safe.$ext"
    }
    return "shared_${System.currentTimeMillis()}_$index.$ext"
}

private fun extensionForMime(mime: String): String = when (mime.lowercase()) {
    "image/jpeg" -> "jpg"
    "image/png" -> "png"
    "image/webp" -> "webp"
    "image/gif" -> "gif"
    "image/heic" -> "heic"
    "video/mp4" -> "mp4"
    "video/webm" -> "webm"
    "video/quicktime" -> "mov"
    else -> if (mime.startsWith("video/")) "mp4" else "jpg"
}
