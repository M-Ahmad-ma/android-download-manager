package com.example.myapplication.download

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.example.myapplication.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

const val GRABBIT_FOLDER_NAME = "Grabbit"

data class DownloadedMediaItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val sizeBytes: Long,
    val dateAddedSeconds: Long,
    val durationMs: Long?,
    val width: Int?,
    val height: Int?
) {
    val aspectRatio: Float?
        get() {
            val w = width?.takeIf { it > 0 } ?: return null
            val h = height?.takeIf { it > 0 } ?: return null
            return (w.toFloat() / h.toFloat()).coerceIn(0.5f, 2.5f)
        }
}

fun requiredMediaReadPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
    )
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

fun hasMediaReadPermission(context: Context): Boolean {
    val permissions = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> listOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> listOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
        else -> listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    return permissions.any { permission ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}

/**
 * Reads media saved by Grabbit from MediaStore, restricted to the app's
 * Pictures/Grabbit and Movies/Grabbit folders.
 */
suspend fun queryDownloadedMedia(context: Context): List<DownloadedMediaItem> =
    withContext(Dispatchers.IO) {
        if (!hasMediaReadPermission(context)) return@withContext emptyList()
        val results = mutableListOf<DownloadedMediaItem>()
        runCatching { results += queryCollection(context, isVideo = false) }
            .onFailure { AppLog.w("Downloads", "Could not query downloaded images", it) }
        runCatching { results += queryCollection(context, isVideo = true) }
            .onFailure { AppLog.w("Downloads", "Could not query downloaded videos", it) }
        results.sortedByDescending { it.dateAddedSeconds }
    }

private fun queryCollection(context: Context, isVideo: Boolean): List<DownloadedMediaItem> {
    val collection = if (isVideo) {
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    } else {
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    }
    val folderName = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
    val projection = buildList {
        add(MediaStore.MediaColumns._ID)
        add(MediaStore.MediaColumns.DISPLAY_NAME)
        add(MediaStore.MediaColumns.MIME_TYPE)
        add(MediaStore.MediaColumns.SIZE)
        add(MediaStore.MediaColumns.DATE_ADDED)
        add(MediaStore.MediaColumns.WIDTH)
        add(MediaStore.MediaColumns.HEIGHT)
        if (isVideo) add(MediaStore.Video.VideoColumns.DURATION)
    }.toTypedArray()
    val selection: String
    val selectionArgs: Array<String>
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        selectionArgs = arrayOf("$folderName/$GRABBIT_FOLDER_NAME/%")
    } else {
        @Suppress("DEPRECATION")
        val directory = File(
            Environment.getExternalStoragePublicDirectory(folderName),
            GRABBIT_FOLDER_NAME
        )
        selection = "${MediaStore.MediaColumns.DATA} LIKE ?"
        selectionArgs = arrayOf("${directory.absolutePath}/%")
    }
    val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"
    val items = mutableListOf<DownloadedMediaItem>()
    context.contentResolver
        .query(collection, projection, selection, selectionArgs, sortOrder)
        ?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val dateIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val widthIndex = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val heightIndex = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val durationIndex = if (isVideo) {
                cursor.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)
            } else {
                -1
            }
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIndex)
                val name = cursor.getString(nameIndex)
                    ?: if (isVideo) "Video" else "Image"
                val mimeType = cursor.getString(mimeIndex)
                    ?: if (isVideo) "video/mp4" else "image/*"
                val duration = if (durationIndex >= 0 && !cursor.isNull(durationIndex)) {
                    cursor.getLong(durationIndex)
                } else {
                    null
                }
                val width = if (widthIndex >= 0 && !cursor.isNull(widthIndex)) {
                    cursor.getInt(widthIndex).takeIf { it > 0 }
                } else {
                    null
                }
                val height = if (heightIndex >= 0 && !cursor.isNull(heightIndex)) {
                    cursor.getInt(heightIndex).takeIf { it > 0 }
                } else {
                    null
                }
                items += DownloadedMediaItem(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    displayName = name,
                    mimeType = mimeType,
                    isVideo = isVideo,
                    sizeBytes = cursor.getLong(sizeIndex),
                    dateAddedSeconds = cursor.getLong(dateIndex),
                    durationMs = duration,
                    width = width,
                    height = height
                )
            }
        }
    return items
}
