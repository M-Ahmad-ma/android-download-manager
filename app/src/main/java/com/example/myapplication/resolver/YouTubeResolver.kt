package com.example.myapplication.resolver

import android.content.Context
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.redactUrlForLog

private const val AREA_YT = "Resolve:YouTube"

data class YouTubeTarget(val videoId: String, val canonicalUrl: String)

fun parseYouTubeTarget(rawUrl: String): YouTubeTarget? {
    val parsed = parseSimpleUrl(rawUrl) ?: return null
    val host = parsed.host
    val isYouTubeHost = host == "youtu.be" ||
        host == "youtube.com" ||
        host.endsWith(".youtube.com") ||
        host == "youtube-nocookie.com" ||
        host.endsWith(".youtube-nocookie.com")
    if (!isYouTubeHost) return null
    val idPattern = Regex("^[A-Za-z0-9_-]{6,20}$")

    fun validId(candidate: String?): String? =
        candidate?.trim()?.takeIf { idPattern.matches(it) }

    val pathSegments = parsed.path.split('/').filter { it.isNotBlank() }
    val id = when {
        host == "youtu.be" -> validId(pathSegments.firstOrNull())
        pathSegments.firstOrNull()?.lowercase() == "watch" ->
            validId(queryParameter(parsed.rawQuery, "v"))
        pathSegments.size >= 2 && pathSegments[0].lowercase() in
            setOf("shorts", "embed", "live", "v", "watch") -> validId(pathSegments[1])
        else -> validId(queryParameter(parsed.rawQuery, "v"))
    } ?: return null
    return YouTubeTarget(id, "https://www.youtube.com/watch?v=$id")
}

object YouTubeResolver {
    fun resolve(context: Context, rawUrl: String): ResolveResult {
        val target = parseYouTubeTarget(rawUrl)
        if (target == null) {
            AppLog.w(AREA_YT, "Could not parse a YouTube video id from ${redactUrlForLog(rawUrl)}")
            return ResolveResult.Failed(
                SupportedSite.YOUTUBE,
                rawUrl,
                "Not a recognized YouTube video link"
            )
        }
        AppLog.i(
            AREA_YT,
            "Resolving YouTube id=${target.videoId} via yt-dlp: " +
                redactUrlForLog(target.canonicalUrl)
        )
        runCatching { android.webkit.CookieManager.getInstance().flush() }
        return when (
            val outcome = YtDlpVideoResolver.resolve(
                context = context,
                sourceUrl = target.canonicalUrl,
                site = SupportedSite.YOUTUBE,
                fallbackTitle = "YouTube video ${target.videoId}",
                fallbackThumbnail = "https://i.ytimg.com/vi/${target.videoId}/hqdefault.jpg"
            )
        ) {
            is YtDlpResolveOutcome.Success -> {
                AppLog.i(
                    AREA_YT,
                    "YouTube resolved: ${outcome.post.media.size} quality option(s) " +
                        "for \"${outcome.post.title}\""
                )
                ResolveResult.Success(outcome.post)
            }
            is YtDlpResolveOutcome.Failure -> {
                AppLog.w(AREA_YT, "YouTube resolution failed: ${outcome.reason}")
                if (outcome.needsLogin) {
                    ResolveResult.NeedsLogin(
                        SupportedSite.YOUTUBE,
                        target.canonicalUrl,
                        outcome.reason
                    )
                } else {
                    ResolveResult.Failed(
                        SupportedSite.YOUTUBE,
                        target.canonicalUrl,
                        outcome.reason
                    )
                }
            }
        }
    }
}
