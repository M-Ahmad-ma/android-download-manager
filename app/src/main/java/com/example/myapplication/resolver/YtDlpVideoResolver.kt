package com.example.myapplication.resolver

import android.content.Context
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.redactUrlForLog
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoFormat
import com.yausername.youtubedl_android.mapper.VideoInfo
import java.io.File

sealed interface YtDlpResolveOutcome {
    data class Success(val post: ResolvedPost) : YtDlpResolveOutcome
    data class Failure(val reason: String, val needsLogin: Boolean) : YtDlpResolveOutcome
}

private data class YtDlpQualityChoice(
    val height: Int?,
    val width: Int?,
    val sizeBytes: Long?,
    val selector: String,
    val label: String
)

private fun formatSizeBytes(format: VideoFormat): Long {
    val exact = format.fileSize
    if (exact > 0) return exact
    return format.fileSizeApproximate.takeIf { it > 0 } ?: 0L
}

private fun formatIsVideo(format: VideoFormat): Boolean {
    val codec = format.vcodec.orEmpty().lowercase()
    return codec.isNotBlank() && codec != "none"
}

private fun formatIsAudioOnly(format: VideoFormat): Boolean {
    val video = format.vcodec.orEmpty().lowercase()
    val audio = format.acodec.orEmpty().lowercase()
    return (video.isBlank() || video == "none") && audio.isNotBlank() && audio != "none"
}

private fun formatHasAudio(format: VideoFormat): Boolean {
    val audio = format.acodec.orEmpty().lowercase()
    return audio.isNotBlank() && audio != "none"
}

private fun buildYtDlpSelector(height: Int?): String {
    if (height == null) {
        return "bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio/" +
            "best[ext=mp4]/best"
    }
    val cap = "height<=$height"
    return "bestvideo[$cap][ext=mp4]+bestaudio[ext=m4a]/" +
        "bestvideo[$cap]+bestaudio/" +
        "best[$cap][ext=mp4]/best[$cap]"
}

private fun buildQualityChoices(info: VideoInfo): List<YtDlpQualityChoice> {
    val formats = info.formats.orEmpty()
    val videoFormats = formats.filter(::formatIsVideo)
    val audioFormats = formats.filter(::formatIsAudioOnly)
    val heights = videoFormats
        .mapNotNull { it.height.takeIf { h -> h > 0 } }
        .distinct()
        .sortedDescending()

    val bestAudio = audioFormats.maxWithOrNull(
        compareBy<VideoFormat> { it.abr.takeIf { abr -> abr > 0 } ?: 0 }
            .thenBy { it.tbr.takeIf { tbr -> tbr > 0 } ?: 0 }
            .thenBy { formatSizeBytes(it) }
    )

    if (heights.isEmpty()) {
        val fallbackHeight = info.height.takeIf { it > 0 }
        val fallbackWidth = info.width.takeIf { it > 0 }
        val fallbackSize = info.fileSize.takeIf { it > 0 }
            ?: info.fileSizeApproximate.takeIf { it > 0 }
        val label = if (fallbackHeight != null) {
            "${fallbackHeight}p • MP4 • video + audio"
        } else {
            "Best quality • MP4 • video + audio"
        }
        return listOf(
            YtDlpQualityChoice(
                height = fallbackHeight,
                width = fallbackWidth,
                sizeBytes = fallbackSize?.takeIf { it > 0 },
                selector = buildYtDlpSelector(fallbackHeight),
                label = label
            )
        )
    }

    return heights.take(8).map { height ->
        val matchingVideo = videoFormats.filter { it.height == height }
        val bestVideoOnly = matchingVideo
            .filter { !formatHasAudio(it) }
            .maxWithOrNull(compareBy<VideoFormat> { it.tbr }.thenBy { formatSizeBytes(it) })
        val bestMuxed = matchingVideo
            .filter(::formatHasAudio)
            .maxWithOrNull(compareBy<VideoFormat> { it.tbr }.thenBy { formatSizeBytes(it) })
        val fallbackVideo = matchingVideo.maxByOrNull { it.tbr }
        val representative = bestVideoOnly ?: bestMuxed ?: fallbackVideo
        val estimatedSize = run {
            val videoSize = bestVideoOnly?.let(::formatSizeBytes) ?: 0L
            val audioSize = bestAudio?.let(::formatSizeBytes) ?: 0L
            val combined = if (videoSize > 0) videoSize + audioSize else 0L
            if (combined > 0) combined else bestMuxed?.let(::formatSizeBytes)?.takeIf { it > 0 }
        }
        YtDlpQualityChoice(
            height = height,
            width = representative?.width?.takeIf { it > 0 },
            sizeBytes = estimatedSize,
            selector = buildYtDlpSelector(height),
            label = "${height}p • MP4 • video + audio"
        )
    }
}

private fun requestInfo(url: String, cookieFile: File?): VideoInfo {
    val request = YoutubeDLRequest(url)
    request.addOption("--no-playlist")
    request.addOption("--socket-timeout", "20")
    if (cookieFile != null && cookieFile.length() > 0) {
        request.addOption("--cookies", cookieFile.absolutePath)
    }
    return YoutubeDL.getInstance().getInfo(request)
}

private fun errorText(error: Throwable): String {
    val message = error.message?.trim().orEmpty()
    return message.ifBlank { "${error.javaClass.simpleName}: ${error.message ?: "unknown error"}" }
}

private fun looksLikeLoginError(message: String): Boolean {
    val lower = message.lowercase()
    return listOf(
        "sign in", "log in", "login", "cookies", "age-restricted", "age restricted",
        "confirm your age", "private video", "members-only", "requires authentication",
        "not available in your country", "use --cookies"
    ).any { lower.contains(it) }
}

object YtDlpVideoResolver {
    private const val AREA = "YtDlp"

    fun resolve(
        context: Context,
        sourceUrl: String,
        site: SupportedSite,
        fallbackTitle: String? = null,
        fallbackThumbnail: String? = null
    ): YtDlpResolveOutcome {
        if (!YtDlpManager.ensureInitialized(context)) {
            return YtDlpResolveOutcome.Failure(
                "yt-dlp runtime failed to initialize: ${YtDlpManager.lastInitError ?: "unknown error"}",
                needsLogin = false
            )
        }
        AppLog.i(AREA, "Resolving ${site.displayName} video with yt-dlp: ${redactUrlForLog(sourceUrl)}")
        val startedAt = System.currentTimeMillis()
        val cookieFile = File(context.cacheDir, "ytdlp_cookies_${System.currentTimeMillis()}.txt")
        val hasCookieFile = YtDlpCookies.writeCookieFile(context, sourceUrl, cookieFile)
        val cookieArg = if (hasCookieFile) cookieFile else null
        try {
            return resolveWithCookies(
                context = context,
                sourceUrl = sourceUrl,
                site = site,
                fallbackTitle = fallbackTitle,
                fallbackThumbnail = fallbackThumbnail,
                startedAt = startedAt,
                cookieArg = cookieArg
            )
        } finally {
            runCatching { cookieFile.delete() }
        }
    }

    private fun resolveWithCookies(
        context: Context,
        sourceUrl: String,
        site: SupportedSite,
        fallbackTitle: String?,
        fallbackThumbnail: String?,
        startedAt: Long,
        cookieArg: File?
    ): YtDlpResolveOutcome {
        var firstError: String? = null
        val firstResult = runCatching { requestInfo(sourceUrl, cookieArg) }
        var info: VideoInfo? = firstResult.getOrNull()
        if (info == null) {
            val firstException = firstResult.exceptionOrNull()
            firstError = errorText(firstException ?: IllegalStateException("yt-dlp getInfo failed"))
            AppLog.w(
                AREA,
                "yt-dlp getInfo failed after ${System.currentTimeMillis() - startedAt}ms: $firstError"
            )
            AppLog.i(AREA, "Retrying once after updating yt-dlp binary")
            if (YtDlpManager.updateBinary(context)) {
                val retryAt = System.currentTimeMillis()
                val retry = runCatching { requestInfo(sourceUrl, cookieArg) }
                info = retry.getOrNull()
                if (info == null) {
                    val retryError = errorText(retry.exceptionOrNull() ?: IllegalStateException("yt-dlp retry failed"))
                    AppLog.w(
                        AREA,
                        "yt-dlp retry after update failed after ${System.currentTimeMillis() - retryAt}ms: $retryError"
                    )
                    firstError = retryError
                } else {
                    AppLog.i(AREA, "yt-dlp retry after update succeeded")
                }
            } else {
                AppLog.w(AREA, "yt-dlp update skipped/failed; cannot retry extraction")
            }
        }

        val videoInfo = info
        if (videoInfo == null) {
            val reason = firstError ?: "yt-dlp could not extract this video"
            return YtDlpResolveOutcome.Failure(reason, needsLogin = looksLikeLoginError(reason))
        }

        val title = videoInfo.title?.takeIf { it.isNotBlank() }
            ?: videoInfo.fulltitle?.takeIf { it.isNotBlank() }
            ?: fallbackTitle
            ?: "${site.displayName} video"
        val author = videoInfo.uploader?.takeIf { it.isNotBlank() }
        val thumbnail = videoInfo.thumbnail?.takeIf { it.isNotBlank() }
            ?: videoInfo.thumbnails?.lastOrNull()?.url?.takeIf { it.isNotBlank() }
            ?: fallbackThumbnail
        val canonicalUrl = videoInfo.webpageUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: sourceUrl
        val formats = videoInfo.formats.orEmpty()
        val videoFormats = formats.filter(::formatIsVideo)
        AppLog.i(
            AREA,
            "yt-dlp info extracted in ${System.currentTimeMillis() - startedAt}ms: " +
                "title=\"$title\" uploader=${author ?: "?"} formats=${formats.size} " +
                "videoFormats=${videoFormats.size} " +
                "heights=${videoFormats.mapNotNull { it.height.takeIf { h -> h > 0 } }.distinct().sortedDescending()}"
        )
        if (videoFormats.isEmpty() && formats.isNotEmpty()) {
            val reason = "yt-dlp returned ${formats.size} format(s) but none with video"
            AppLog.w(AREA, reason)
            return YtDlpResolveOutcome.Failure(reason, needsLogin = false)
        }

        val choices = buildQualityChoices(videoInfo)
        AppLog.i(
            AREA,
            "Built ${choices.size} yt-dlp quality choice(s): " +
                choices.joinToString { "${it.height ?: "?"}p size=${it.sizeBytes ?: "?"}" }
        )
        val media = choices.map { choice ->
            ResolvedMediaItem(
                url = sourceUrl,
                kind = MediaKind.VIDEO,
                label = choice.label,
                mimeType = "video/mp4",
                width = choice.width,
                height = choice.height,
                sizeBytes = choice.sizeBytes,
                sourceSite = site,
                fileNameHint = title,
                requiresAudio = true,
                ytDlpSpec = YtDlpSpec(
                    sourceUrl = sourceUrl,
                    formatSelector = choice.selector,
                    expectedHeight = choice.height
                )
            )
        }
        val description = videoInfo.description
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(300)
            ?.takeIf { it.isNotBlank() }
        return YtDlpResolveOutcome.Success(
            ResolvedPost(
                site = site,
                canonicalUrl = canonicalUrl,
                title = title,
                author = author,
                description = description,
                thumbnailUrl = thumbnail,
                media = media
            )
        )
    }
}
