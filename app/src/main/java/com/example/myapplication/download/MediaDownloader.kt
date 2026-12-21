package com.example.myapplication.download

import android.Manifest
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.Log
import android.webkit.CookieManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.example.myapplication.media.buildImageFileName
import com.example.myapplication.media.isLikelyVideoUrl
import com.example.myapplication.media.isStreamUrl
import com.example.myapplication.util.TAG
import com.example.myapplication.util.chromeLikeUserAgent
import java.util.Collections

fun enqueueMediaDownload(
    context: Context,
    imageUrl: String,
    pageUrl: String,
    userAgent: String,
    index: Int,
    isVideoOverride: Boolean? = null
): Long {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val isVideo = isVideoOverride ?: isLikelyVideoUrl(imageUrl)
    val fileName = buildImageFileName(imageUrl, index, isVideo)
    Log.d(
        TAG,
        "enqueueMediaDownload: file=$fileName video=$isVideo imageUrl=$imageUrl referer=$pageUrl"
    )
    val request = DownloadManager.Request(Uri.parse(imageUrl)).apply {
        setTitle(fileName)
        setDescription(if (isVideo) "Downloading video" else "Downloading image")
        setNotificationVisibility(
            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
        )
        setAllowedNetworkTypes(
            DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE
        )
        setAllowedOverRoaming(true)
        setDestinationInExternalPublicDir(
            if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES,
            "$fileName"
        )

        addRequestHeader("User-Agent", userAgent)
        runCatching { addRequestHeader("Referer", pageUrl) }
        CookieManager.getInstance().getCookie(imageUrl)
            ?.takeIf { it.isNotBlank() }
            ?.let { cookie -> runCatching { addRequestHeader("Cookie", cookie) } }
    }
    return dm.enqueue(request)
}

private data class PendingDownloadRequest(val urls: List<String>, val isVideo: Boolean)

/**
 * Returns a function that downloads the given image/video URLs into Pictures/Movies,
 * requesting the legacy storage permission on Android 9 and below when needed.
 */
@Composable
fun rememberMediaDownloader(
    pageUrl: String,
    onStatus: (String) -> Unit
): (List<String>, Boolean) -> Unit {
    val context = LocalContext.current
    val userAgent = remember { chromeLikeUserAgent(context) }
    val trackedIds = remember { Collections.synchronizedMap(mutableMapOf<Long, Boolean>()) }
    val pendingDownloads = remember { mutableStateOf<PendingDownloadRequest?>(null) }
    val currentOnStatus by rememberUpdatedState(onStatus)
    val currentPageUrl by rememberUpdatedState(pageUrl)

    val receiver = remember {
        object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) ?: -1L
                if (id == -1L) return
                val isVideo = trackedIds.remove(id) ?: return
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                val successful = dm?.let { manager ->
                    manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                        cursor.moveToFirst() &&
                            cursor.getInt(
                                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                            ) == DownloadManager.STATUS_SUCCESSFUL
                    }
                } == true
                currentOnStatus(
                    when {
                        !successful -> "Download failed"
                        isVideo -> "Video saved to Movies"
                        else -> "Image saved to Pictures"
                    }
                )
            }
        }
    }

    DisposableEffect(context) {
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        ContextCompat.registerReceiver(
            context, receiver, filter, ContextCompat.RECEIVER_EXPORTED
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    fun startDownloads(urls: List<String>, isVideoGroup: Boolean) {
        if (urls.isEmpty()) {
            Log.d(TAG, "startDownloads: no urls")
            return
        }
        Log.i(TAG, "startDownloads: ${urls.size} url(s), videoGroup=$isVideoGroup, pageUrl=$currentPageUrl")
        var started = 0
        var skippedStreams = 0
        urls.forEachIndexed { index, mediaUrl ->
            if (isStreamUrl(mediaUrl)) {
                skippedStreams++
                Log.d(TAG, "Skipping stream URL (not directly downloadable): $mediaUrl")
                return@forEachIndexed
            }
            try {
                val isVideo = isVideoGroup || isLikelyVideoUrl(mediaUrl)
                val id = enqueueMediaDownload(
                    context = context,
                    imageUrl = mediaUrl,
                    pageUrl = currentPageUrl,
                    userAgent = userAgent,
                    index = index,
                    isVideoOverride = isVideo
                )
                trackedIds[id] = isVideo
                started++
            } catch (e: Exception) {
                Log.e(TAG, "Could not enqueue $mediaUrl", e)
            }
        }
        currentOnStatus(
            when {
                started > 0 -> "Started $started download(s)"
                skippedStreams > 0 -> "HLS/DASH streams cannot be downloaded directly"
                else -> "Could not start download"
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingDownloads.value
        pendingDownloads.value = null
        if (granted && pending != null) {
            startDownloads(pending.urls, pending.isVideo)
        } else if (!granted) {
            currentOnStatus("Storage permission is required to save media")
        }
    }

    return { urls, isVideo ->
        if (urls.isNotEmpty()) {
            val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                pendingDownloads.value = PendingDownloadRequest(urls, isVideo)
                permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                startDownloads(urls, isVideo)
            }
        }
    }
}
