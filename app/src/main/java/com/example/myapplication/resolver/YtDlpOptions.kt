package com.example.myapplication.resolver

import com.yausername.youtubedl_android.YoutubeDLRequest

internal fun isYouTubeSourceUrl(url: String): Boolean {
    val host = parseSimpleUrl(url)?.host ?: return false
    return host == "youtu.be" ||
        host == "youtube.com" ||
        host.endsWith(".youtube.com") ||
        host == "youtube-nocookie.com" ||
        host.endsWith(".youtube-nocookie.com")
}

/**
 * Shared options for metadata extraction and downloads.
 *
 * The visionos client currently returns direct https video/audio formats without
 * requiring a GVS PO Token, and avoids the very slow JS-challenge path on 32-bit
 * devices. Using only visionos (not appending web) prevents yt-dlp from doing that
 * slow web-client JS challenge on every request. android_vr is avoided here because
 * most of its high-resolution https formats require a PO Token that the bundled
 * runtime cannot provide, which causes "Requested format is not available".
 */
internal fun addYtDlpCommonOptions(request: YoutubeDLRequest, url: String) {
    request.addOption("--no-playlist")
    request.addOption("--socket-timeout", "15")
    request.addOption("--extractor-retries", "1")
    if (isYouTubeSourceUrl(url)) {
        request.addOption("--extractor-args", "youtube:player_client=visionos")
    }
}
