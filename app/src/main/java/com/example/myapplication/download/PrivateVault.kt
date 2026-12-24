package com.example.myapplication.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.myapplication.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class VaultItem(
    val id: String,
    val fileName: String,
    val displayName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val sizeBytes: Long,
    val dateAddedSeconds: Long,
    val file: File
) {
    fun toMediaItem(): DownloadedMediaItem = DownloadedMediaItem(
        id = 0L,
        uri = Uri.fromFile(file),
        displayName = displayName,
        mimeType = mimeType,
        isVideo = isVideo,
        sizeBytes = sizeBytes,
        dateAddedSeconds = dateAddedSeconds,
        durationMs = null,
        width = null,
        height = null
    )
}

/**
 * Stores locked media in app-private internal storage so it never appears in the
 * device gallery or public MediaStore folders.
 */
object PrivateVault {
    private const val PREFS_NAME = "grabbit_private_vault"
    private const val KEY_ITEMS = "items"
    private const val VAULT_FOLDER = "vault"
    private const val AREA = "PrivateVault"

    private fun vaultDir(context: Context): File =
        File(context.filesDir, VAULT_FOLDER).apply {
            if (!exists()) mkdirs()
            val noMedia = File(this, ".nomedia")
            if (!noMedia.exists()) runCatching { noMedia.createNewFile() }
        }

    private fun readItems(context: Context): MutableList<VaultItem> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, null)
            ?: return mutableListOf()
        return runCatching {
            val array = JSONArray(raw)
            val dir = vaultDir(context)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val fileName = obj.optString("fileName")
                    if (fileName.isBlank()) continue
                    add(
                        VaultItem(
                            id = obj.optString("id").ifBlank { fileName },
                            fileName = fileName,
                            displayName = obj.optString("displayName").ifBlank { fileName },
                            mimeType = obj.optString("mimeType"),
                            isVideo = obj.optBoolean("isVideo", false),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            dateAddedSeconds = obj.optLong("dateAddedSeconds", 0L),
                            file = File(dir, fileName)
                        )
                    )
                }
            }.toMutableList()
        }.getOrElse { error ->
            AppLog.w(AREA, "Could not read vault index", error)
            mutableListOf()
        }
    }

    private fun writeItems(context: Context, items: List<VaultItem>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("fileName", item.fileName)
                    put("displayName", item.displayName)
                    put("mimeType", item.mimeType)
                    put("isVideo", item.isVideo)
                    put("sizeBytes", item.sizeBytes)
                    put("dateAddedSeconds", item.dateAddedSeconds)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, array.toString())
            .apply()
    }

    suspend fun listItems(context: Context): List<VaultItem> = withContext(Dispatchers.IO) {
        val items = readItems(context)
        val existing = items.filter { it.file.exists() }
        if (existing.size != items.size) {
            writeItems(context, existing)
        }
        existing.sortedByDescending { it.dateAddedSeconds }
    }

    suspend fun lockMedia(
        context: Context,
        item: DownloadedMediaItem
    ): Result<VaultItem> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = vaultDir(context)
            val id = System.currentTimeMillis().toString()
            val extension = extensionFor(item)
            val baseName = sanitizeName(item.displayName.substringBeforeLast('.', item.displayName))
            val storedName = "${id}_${baseName}.$extension"
            val target = File(dir, storedName)
            val temp = File(dir, "$storedName.part")
            try {
                context.contentResolver.openInputStream(item.uri)?.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Could not open the downloaded file")
                if (temp.length() <= 0L) error("Downloaded file is empty")
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                val deleted = context.contentResolver.delete(item.uri, null, null)
                if (deleted <= 0) {
                    error("Could not remove the item from gallery storage")
                }
                val vaultItem = VaultItem(
                    id = id,
                    fileName = storedName,
                    displayName = item.displayName,
                    mimeType = item.mimeType,
                    isVideo = item.isVideo,
                    sizeBytes = target.length(),
                    dateAddedSeconds = System.currentTimeMillis() / 1000L,
                    file = target
                )
                val items = readItems(context)
                items.add(vaultItem)
                writeItems(context, items)
                AppLog.i(AREA, "Locked ${item.displayName} into private vault ($storedName)")
                vaultItem
            } catch (t: Throwable) {
                runCatching { temp.delete() }
                runCatching { target.delete() }
                throw t
            }
        }
    }

    suspend fun unlockItem(
        context: Context,
        item: VaultItem
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val source = item.file
            if (!source.exists()) error("Locked file is missing")
            val mime = item.mimeType.ifBlank {
                if (item.isVideo) "video/mp4" else "image/jpeg"
            }
            val topFolder = if (item.isVideo) {
                Environment.DIRECTORY_MOVIES
            } else {
                Environment.DIRECTORY_PICTURES
            }
            val name = ensureExtension(item.displayName, item.isVideo, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val collection = if (item.isVideo) {
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        "$topFolder/$GRABBIT_FOLDER_NAME/"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(collection, values)
                    ?: error("Could not create gallery file")
                try {
                    resolver.openOutputStream(uri)?.use { output ->
                        source.inputStream().use { input -> input.copyTo(output) }
                    } ?: error("Could not open gallery output")
                    val done = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    resolver.update(uri, done, null, null)
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
            } else {
                @Suppress("DEPRECATION")
                val directory = File(
                    Environment.getExternalStoragePublicDirectory(topFolder),
                    GRABBIT_FOLDER_NAME
                )
                if (!directory.exists() && !directory.mkdirs()) {
                    error("Could not create gallery folder")
                }
                var destination = File(directory, name)
                if (destination.exists()) {
                    val base = name.substringBeforeLast('.')
                    val ext = name.substringAfterLast('.', "bin")
                    destination = File(directory, "${base}_${System.currentTimeMillis()}.$ext")
                }
                source.inputStream().use { input ->
                    destination.outputStream().use { output -> input.copyTo(output) }
                }
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(destination.absolutePath),
                    arrayOf(mime),
                    null
                )
            }
            val items = readItems(context)
            items.removeAll { it.id == item.id || it.fileName == item.fileName }
            writeItems(context, items)
            runCatching { source.delete() }
            AppLog.i(AREA, "Moved vault item back to gallery: ${item.displayName}")
        }
    }

    private fun sanitizeName(raw: String): String =
        raw.trim()
            .replace(Regex("[^A-Za-z0-9_-]+"), "_")
            .trim('_')
            .take(48)
            .ifBlank { "media" }

    private fun extensionFor(item: DownloadedMediaItem): String {
        val fromName = item.displayName.substringAfterLast('.', "")
            .lowercase()
            .takeIf { it.length in 2..5 && it.all { ch -> ch.isLetterOrDigit() } }
        if (fromName != null) return fromName
        val mime = item.mimeType.lowercase()
        return when {
            mime.contains("jpeg") -> "jpg"
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            mime.contains("avif") -> "avif"
            mime.contains("heic") -> "heic"
            mime.contains("webm") -> "webm"
            mime.contains("quicktime") -> "mov"
            item.isVideo -> "mp4"
            else -> "jpg"
        }
    }

    private fun ensureExtension(name: String, isVideo: Boolean, mime: String): String {
        if (name.contains('.')) return name
        val ext = when {
            mime.contains("jpeg") -> "jpg"
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            mime.contains("webm") -> "webm"
            mime.contains("quicktime") -> "mov"
            isVideo -> "mp4"
            else -> "jpg"
        }
        return "$name.$ext"
    }
}
