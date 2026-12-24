package com.example.myapplication.resolver

import android.net.Uri

enum class SupportedSite(val displayName: String) {
    YOUTUBE("YouTube"),
    PINTEREST("Pinterest"),
    FACEBOOK("Facebook"),
    INSTAGRAM("Instagram"),
    X("X"),
    REDDIT("Reddit")
}

enum class MediaKind { IMAGE, VIDEO }

/**
 * When present, the item is downloaded by the bundled yt-dlp executable instead of
 * a direct HTTP download. This enables muxing separate video+audio streams via ffmpeg.
 */
data class YtDlpSpec(
    val sourceUrl: String,
    val formatSelector: String,
    val expectedHeight: Int? = null
)

data class ResolvedMediaItem(
    val url: String,
    val kind: MediaKind,
    val label: String,
    val mimeType: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val sizeBytes: Long? = null,
    val sourceSite: SupportedSite? = null,
    val fileNameHint: String? = null,
    val headers: Map<String, String> = emptyMap(),
    /** YouTube progressive downloads must contain an audio track to be playable. */
    val requiresAudio: Boolean = false,
    val ytDlpSpec: YtDlpSpec? = null
)

data class ResolvedPost(
    val site: SupportedSite,
    val canonicalUrl: String,
    val title: String,
    val author: String? = null,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    val media: List<ResolvedMediaItem>
)

sealed interface ResolveResult {
    data class Success(val post: ResolvedPost) : ResolveResult
    data class NeedsLogin(val site: SupportedSite, val url: String, val reason: String) : ResolveResult
    data class Failed(val site: SupportedSite, val url: String, val reason: String) : ResolveResult
}

object SiteDetector {
    private val PINTEREST_HOST = Regex("(^|\\.)pinterest\\.[a-z.]+$", RegexOption.IGNORE_CASE)

    fun detect(rawUrl: String): SupportedSite? {
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return null
        val host = uri.host?.lowercase().orEmpty()
        if (host.isBlank()) return null
        return when {
            host == "youtu.be" ||
                host == "youtube.com" ||
                host.endsWith(".youtube.com") ||
                host == "youtube-nocookie.com" ||
                host.endsWith(".youtube-nocookie.com") -> SupportedSite.YOUTUBE

            host == "pin.it" ||
                host == "www.pin.it" ||
                PINTEREST_HOST.matches(host) -> SupportedSite.PINTEREST

            host == "fb.watch" ||
                host == "fb.me" ||
                host == "fb.com" ||
                host.endsWith(".fb.com") ||
                host == "facebook.com" ||
                host.endsWith(".facebook.com") -> SupportedSite.FACEBOOK

            host == "instagram.com" ||
                host.endsWith(".instagram.com") ||
                host == "instagr.am" ||
                host.endsWith(".instagr.am") -> SupportedSite.INSTAGRAM

            host == "x.com" ||
                host.endsWith(".x.com") ||
                host == "twitter.com" ||
                host.endsWith(".twitter.com") -> SupportedSite.X

            host == "reddit.com" ||
                host.endsWith(".reddit.com") ||
                host == "redd.it" ||
                host.endsWith(".redd.it") -> SupportedSite.REDDIT

            else -> null
        }
    }
}

internal fun resolveSiteUrl(url: String): String = runCatching {
    val uri = Uri.parse(url)
    if (uri.scheme.isNullOrBlank()) "https://$url" else url
}.getOrDefault(url)
