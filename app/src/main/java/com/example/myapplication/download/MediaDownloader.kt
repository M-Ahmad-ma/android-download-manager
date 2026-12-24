package com.example.myapplication.download

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.example.myapplication.media.isStreamUrl
import com.example.myapplication.resolver.MediaKind
import com.example.myapplication.resolver.ResolvedMediaItem
import com.example.myapplication.resolver.SupportedSite
import com.example.myapplication.resolver.YtDlpSpec
import com.example.myapplication.resolver.parseRedditTarget
import com.example.myapplication.resolver.parseXTarget
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.TAG
import com.example.myapplication.util.redactUrlForLog
import kotlinx.coroutines.launch

/**
 * Returns an action that verifies and downloads the given resolved media items into
 * Pictures/Movies. Handles the legacy storage permission on Android 9 and below.
 */
@Composable
fun rememberMediaDownloader(
    pageUrl: String,
    onStatus: (String) -> Unit
): (List<ResolvedMediaItem>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pendingDownloads = remember { mutableStateOf<List<ResolvedMediaItem>?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    val currentOnStatus by rememberUpdatedState(onStatus)
    val currentPageUrl by rememberUpdatedState(pageUrl)

    fun reportStatus(message: String) {
        AppLog.i("Download", "Status: $message")
        currentOnStatus(message)
    }

    fun startDownloads(items: List<ResolvedMediaItem>) {
        if (isDownloading) {
            reportStatus("A download is already in progress")
            return
        }
        if (items.isEmpty()) {
            Log.d(TAG, "[Download] startDownloads: no items")
            return
        }
        isDownloading = true
        scope.launch {
            try {
                reportStatus("Preparing ${items.size} download(s)…")
                var saved = 0
                var failed = 0
                var lastSavedFolder = ""
                var lastFailure = ""
                items.forEachIndexed { index, item ->
                    if (isStreamUrl(item.url)) {
                        failed++
                        lastFailure = "HLS/DASH streams cannot be downloaded directly"
                        AppLog.w("Download", "Skipping stream ${redactUrlForLog(item.url)}")
                        return@forEachIndexed
                    }
                    val progressPrefix = if (items.size > 1) "Item ${index + 1}/${items.size} • " else ""
                    currentOnStatus("${progressPrefix}Downloading…")
                    val outcome = downloadItemAndSaveMedia(
                        context = context,
                        item = item,
                        pageUrl = currentPageUrl,
                        onProgress = { percent ->
                            if (percent in 1..99) {
                                currentOnStatus("${progressPrefix}Downloading $percent%")
                            } else if (percent < 0) {
                                currentOnStatus("${progressPrefix}Downloading…")
                            }
                        }
                    )
                    when (outcome) {
                        is DownloadOutcome.Success -> {
                            saved++
                            lastSavedFolder = outcome.folder
                            AppLog.i(
                                "Download",
                                "SUCCESS ${outcome.displayName} (${outcome.bytes} bytes, " +
                                    "${outcome.mimeType}) saved to ${outcome.folder}"
                            )
                        }
                        is DownloadOutcome.Failure -> {
                            failed++
                            lastFailure = outcome.reason
                            AppLog.w("Download", "FAILED ${redactUrlForLog(item.url)}: ${outcome.reason}")
                        }
                    }
                }
                val message = buildString {
                    if (saved > 0) {
                        append("Saved $saved file(s) to $lastSavedFolder")
                        if (failed > 0) append(" • $failed failed")
                    } else {
                        append("Download failed")
                        if (lastFailure.isNotBlank()) append(": $lastFailure")
                    }
                }
                reportStatus(message)
            } finally {
                isDownloading = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingDownloads.value
        pendingDownloads.value = null
        if (granted && pending != null) {
            startDownloads(pending)
        } else if (!granted) {
            reportStatus("Storage permission is required to save media")
        }
    }

    return { items ->
        if (items.isNotEmpty()) {
            val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                pendingDownloads.value = items
                permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                startDownloads(items)
            }
        }
    }
}

fun mediaItemForUrl(
    url: String,
    isVideo: Boolean,
    pageUrl: String
): ResolvedMediaItem {
    val headers = if (pageUrl.startsWith("http", ignoreCase = true)) {
        mapOf("Referer" to pageUrl)
    } else {
        emptyMap()
    }
    if (isVideo) {
        val uriHost = runCatching { android.net.Uri.parse(url).host?.lowercase().orEmpty() }
            .getOrDefault("")
        val isXVideo = uriHost == "video.twimg.com" || uriHost.endsWith(".twimg.com")
        val xPost = if (isXVideo) parseXTarget(pageUrl) else null
        if (xPost != null) {
            return ResolvedMediaItem(
                url = url,
                kind = MediaKind.VIDEO,
                label = "X video",
                headers = headers,
                sourceSite = SupportedSite.X,
                fileNameHint = "x_video_${xPost.statusId}",
                ytDlpSpec = YtDlpSpec(
                    sourceUrl = xPost.canonicalUrl,
                    formatSelector = "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best",
                    expectedHeight = null
                )
            )
        }
        val isRedditVideo = uriHost == "v.redd.it" || uriHost.endsWith(".v.redd.it") ||
            uriHost.contains("redditmedia.com")
        val redditPost = if (isRedditVideo) parseRedditTarget(pageUrl) else null
        if (redditPost != null) {
            return ResolvedMediaItem(
                url = url,
                kind = MediaKind.VIDEO,
                label = "Reddit video",
                headers = headers,
                sourceSite = SupportedSite.REDDIT,
                fileNameHint = "reddit_video_${redditPost.postId}",
                ytDlpSpec = YtDlpSpec(
                    sourceUrl = redditPost.canonicalUrl,
                    formatSelector = "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best",
                    expectedHeight = null
                )
            )
        }
    }
    return ResolvedMediaItem(
        url = url,
        kind = if (isVideo) MediaKind.VIDEO else MediaKind.IMAGE,
        label = if (isVideo) "Web video" else "Web image",
        headers = headers
    )
}
