package com.example.myapplication.resolver

import android.content.Context
import android.net.Uri
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.chromeLikeUserAgent
import com.example.myapplication.util.redactUrlForLog

private const val AREA_FB = "Resolve:Facebook"

enum class FacebookTargetKind { VIDEO, PHOTO, UNKNOWN }

data class FacebookTarget(
    val url: String,
    val kind: FacebookTargetKind,
    val videoId: String?,
    val photoId: String?,
    val contextToken: String?
)

private fun unwrapFacebookRedirect(url: String): String {
    var current = normalizeHttpUrl(url) ?: url
    repeat(3) {
        val parsed = parseSimpleUrl(current) ?: return current
        val host = parsed.host
        val path = parsed.path.lowercase()
        if ((host == "l.facebook.com" || host == "lm.facebook.com") && path.startsWith("/l.php")) {
            val target = normalizeHttpUrl(queryParameter(parsed.rawQuery, "u")) ?: return current
            if (target != current) {
                AppLog.i(AREA_FB, "Unwrapped l.facebook.com redirect -> ${redactUrlForLog(target)}")
                current = target
                return@repeat
            }
        }
        return current
    }
    return current
}

internal fun resolveFacebookEffectiveUrl(rawUrl: String): String {
    var current = unwrapFacebookRedirect(normalizeHttpUrl(rawUrl) ?: rawUrl)
    repeat(5) {
        val parsed = parseSimpleUrl(current) ?: return current
        val next = queryParameter(parsed.rawQuery, "next")
            ?.let { normalizeHttpUrl(it) }
            ?: return current
        if (next == current) return current
        val nextParsed = parseSimpleUrl(next) ?: return current
        val nextPath = nextParsed.path
        val keepParams = setOf("v", "fbid", "story_fbid", "id", "set", "mibextid")
        val cleanQuery = nextParsed.rawQuery
            ?.split('&')
            ?.filter { part ->
                val key = part.substringBefore('=').lowercase()
                key in keepParams
            }
            ?.joinToString("&")
            .orEmpty()
        // The login redirect reveals the canonical post URL. Normalise it back to
        // www.facebook.com and strip tracking/share query params.
        val canonical = buildString {
            append("https://www.facebook.com")
            append(if (nextPath.startsWith("/")) nextPath else "/$nextPath")
            if (cleanQuery.isNotBlank()) append("?").append(cleanQuery)
        }
        AppLog.i(
            AREA_FB,
            "Unwrapped Facebook login/redirect target -> ${redactUrlForLog(canonical)}"
        )
        current = canonical
        if (!nextPath.contains("/login", ignoreCase = true) &&
            !nextPath.contains("/share/", ignoreCase = true) &&
            !nextPath.contains("unified/login", ignoreCase = true)
        ) {
            return current
        }
    }
    return current
}

fun parseFacebookTarget(rawUrl: String): FacebookTarget? {
    val normalized = resolveFacebookEffectiveUrl(rawUrl)
    val parsed = parseSimpleUrl(normalized) ?: return null
    val host = parsed.host
    val isFacebook = host == "fb.watch" || host == "fb.me" || host == "fb.com" ||
        host.endsWith(".fb.com") || host == "facebook.com" || host.endsWith(".facebook.com")
    if (!isFacebook) return null
    val path = parsed.path
    val lowerPath = path.lowercase()
    val queryV = queryParameter(parsed.rawQuery, "v")?.takeIf { it.isNotBlank() }
    val queryFbid = queryParameter(parsed.rawQuery, "fbid")?.takeIf { it.isNotBlank() }
    val queryStoryFbid = queryParameter(parsed.rawQuery, "story_fbid")?.takeIf { it.isNotBlank() }

    val videoId = when {
        host == "fb.watch" || host == "fb.me" -> null
        lowerPath.contains("/reel/") -> Regex("/reel/(\\d+)").find(lowerPath)?.groupValues?.getOrNull(1)
        lowerPath.contains("/videos/") -> Regex("/videos/(?:[^/]+/)?(\\d+)").find(lowerPath)?.groupValues?.getOrNull(1)
        lowerPath.contains("/share/v/") -> Regex("/share/v/([^/?#]+)").find(lowerPath)?.groupValues?.getOrNull(1)
        else -> queryV
    }
    val photoId = queryFbid
        ?: Regex("/photos/(?:[^/]+/)*?(\\d+)/?$").find(lowerPath)?.groupValues?.getOrNull(1)
    val storyId = queryStoryFbid
        ?: Regex("/posts/(?:[^/]+/)?(\\d+)").find(lowerPath)?.groupValues?.getOrNull(1)

    val kind = when {
        host == "fb.watch" || host == "fb.me" -> FacebookTargetKind.VIDEO
        lowerPath.contains("/reel/") ||
            lowerPath.contains("/reels/") ||
            lowerPath.contains("/videos/") ||
            lowerPath.contains("/video/") ||
            lowerPath.contains("/share/v/") ||
            lowerPath.contains("/watch") ||
            queryV != null -> FacebookTargetKind.VIDEO
        lowerPath.contains("/photos/") ||
            lowerPath.contains("/photo/") ||
            lowerPath.contains("photo.php") ||
            queryFbid != null -> FacebookTargetKind.PHOTO
        else -> FacebookTargetKind.UNKNOWN
    }
    val contextToken = when (kind) {
        FacebookTargetKind.VIDEO -> videoId
        FacebookTargetKind.PHOTO -> photoId
        FacebookTargetKind.UNKNOWN -> storyId ?: photoId
    }
    return FacebookTarget(normalized, kind, videoId, photoId, contextToken)
}

private data class RankedFbCandidate(
    val url: String,
    val priority: Int,
    val key: String,
    val source: String = "json",
    val nearTarget: Boolean = false
)

private fun isDirectFbMediaUrl(url: String, kind: MediaKind): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty()
    if (host.isBlank()) return false
    if (host == "facebook.com" || host.endsWith(".facebook.com") ||
        host == "fb.com" || host.endsWith(".fb.com") || host == "fb.watch"
    ) {
        return false
    }
    if (path.endsWith(".php") || path.endsWith(".js") || path.endsWith(".css") ||
        path.endsWith(".html") || path.endsWith(".htm") ||
        path.endsWith(".m3u8") || path.endsWith(".mpd") ||
        path.endsWith(".svg") || path.endsWith(".ico")
    ) {
        return false
    }
    if (path.contains("/plugins/") || path.contains("/rsrc.php")) return false
    if (kind == MediaKind.VIDEO) {
        if (path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".png") ||
            path.endsWith(".webp") || path.endsWith(".gif")
        ) {
            return false
        }
    } else if (kind == MediaKind.IMAGE) {
        if (path.endsWith(".mp4") || path.endsWith(".webm") || path.endsWith(".mov")) return false
    }
    return true
}

private fun isFbImageHost(url: String): Boolean {
    val host = safeHost(url)
    return host.contains("fbcdn.net") || host.contains("fbsbx.com") || host.contains("cdninstagram.com")
}

private fun videoKeyPriority(key: String): Int = when (key) {
    "browser_native_hd_url", "playable_url_quality_hd", "hd_src" -> 95
    "browser_native_sd_url", "playable_url", "sd_src" -> 75
    "video_url", "videoUrl", "playback_url", "playableUrl", "download_url" -> 60
    else -> 50
}

private fun extractFbVideoCandidates(
    html: String,
    meta: HtmlMetadata,
    target: FacebookTarget
): List<RankedFbCandidate> {
    val out = mutableListOf<RankedFbCandidate>()
    val seen = mutableSetOf<String>()
    fun add(raw: String?, priority: Int, key: String, source: String, window: String? = null) {
        val url = normalizeHttpUrl(raw) ?: return
        if (!isDirectFbMediaUrl(url, MediaKind.VIDEO)) return
        if (!seen.add(url)) return
        val near = target.contextToken?.let { token ->
            token.isNotBlank() && (window?.contains(token) == true)
        } ?: false
        out += RankedFbCandidate(url, priority, key, source, near)
    }

    add(
        meta.firstMeta("og:video:secure_url", "og:video:url", "og:video", "twitter:player:stream"),
        100,
        "og:video",
        "meta"
    )
    val searchable = decodeEscapes(decodeEscapes(html))
    val keyRegex = Regex(
        "\"(playable_url_quality_hd|browser_native_hd_url|hd_src|playable_url|browser_native_sd_url|sd_src|video_url|videoUrl|playback_url|playableUrl|download_url)\"\\s*:\\s*\"([^\"]+)\""
    )
    var matches = 0
    for (match in keyRegex.findAll(searchable)) {
        matches++
        if (matches > 80) break
        val key = match.groupValues[1]
        val rawUrl = decodeEscapes(match.groupValues[2])
        val start = (match.range.first - 2500).coerceAtLeast(0)
        val end = (match.range.last + 2500).coerceAtMost(searchable.length)
        add(rawUrl, videoKeyPriority(key), key, "regex", searchable.substring(start, end))
    }
    AppLog.i(
        AREA_FB,
        "Video candidate scan: meta=${out.count { it.source == "meta" }} " +
            "jsonKeys=$matches unique=${out.size} targetToken=${target.contextToken ?: "none"}"
    )
    return out.sortedWith(
        compareByDescending<RankedFbCandidate> { it.nearTarget }
            .thenByDescending { it.priority }
    )
}

private fun extractFbImageCandidates(
    html: String,
    meta: HtmlMetadata,
    target: FacebookTarget
): List<RankedFbCandidate> {
    val out = mutableListOf<RankedFbCandidate>()
    val seen = mutableSetOf<String>()
    fun add(raw: String?, priority: Int, key: String, source: String, requireFbHost: Boolean, window: String? = null) {
        val url = normalizeHttpUrl(raw) ?: return
        if (!isDirectFbMediaUrl(url, MediaKind.IMAGE)) return
        if (requireFbHost && !isFbImageHost(url)) return
        if (!seen.add(url)) return
        val near = target.contextToken?.let { token ->
            token.isNotBlank() && (window?.contains(token) == true)
        } ?: false
        out += RankedFbCandidate(url, priority, key, source, near)
    }

    add(
        meta.firstMeta("og:image:secure_url", "og:image:url", "og:image", "twitter:image", "image_src"),
        100,
        "og:image",
        "meta",
        requireFbHost = false
    )
    val searchable = decodeEscapes(decodeEscapes(html))
    val keyRegex = Regex(
        "\"(photo_image_url|full_image_url|photo_url|image_url|display_url|photoImageUrl|viewer_image_url)\"\\s*:\\s*\"([^\"]+)\""
    )
    var matches = 0
    for (match in keyRegex.findAll(searchable)) {
        matches++
        if (matches > 60) break
        val key = match.groupValues[1]
        val start = (match.range.first - 2500).coerceAtLeast(0)
        val end = (match.range.last + 2500).coerceAtMost(searchable.length)
        add(
            decodeEscapes(match.groupValues[2]),
            70,
            key,
            "regex",
            requireFbHost = true,
            window = searchable.substring(start, end)
        )
    }
    // Common shape: "image":{"uri":"https://scontent...","width":...}
    val imageObjectRegex = Regex("\"(?:image|photo_image)\"\\s*:\\s*\\{[^{}]{0,400}?\"(?:uri|url)\"\\s*:\\s*\"([^\"]+)\"")
    var objectMatches = 0
    for (match in imageObjectRegex.findAll(searchable)) {
        objectMatches++
        if (objectMatches > 40) break
        val start = (match.range.first - 2500).coerceAtLeast(0)
        val end = (match.range.last + 2500).coerceAtMost(searchable.length)
        add(
            decodeEscapes(match.groupValues[1]),
            65,
            "image.uri",
            "jsonObject",
            requireFbHost = true,
            window = searchable.substring(start, end)
        )
    }
    AppLog.i(
        AREA_FB,
        "Image candidate scan: unique=${out.size} keyMatches=$matches imageObjects=$objectMatches " +
            "contextToken=${target.contextToken ?: "none"}"
    )
    return out.sortedWith(
        compareByDescending<RankedFbCandidate> { it.nearTarget }
            .thenByDescending { it.priority }
    )
}

private fun looksLikeLoginWall(response: HttpTextResponse): Boolean {
    val finalUri = runCatching { Uri.parse(response.finalUrl) }.getOrNull()
    val host = finalUri?.host?.lowercase().orEmpty()
    val path = finalUri?.path?.lowercase().orEmpty()
    if (host.contains("login") || path.startsWith("/login") || path.startsWith("/checkpoint")) return true
    if (response.status == 401) return true
    val lower = response.body.take(250_000).lowercase()
    return lower.contains("id=\"login_form\"") ||
        lower.contains("id='login_form'") ||
        lower.contains("id=\"loginform\"") ||
        lower.contains("name=\"login_form\"") ||
        lower.contains("you must log in to continue") ||
        lower.contains("log in to continue") ||
        lower.contains("login-and-registration")
}

private fun buildFacebookAttemptUrls(originalUrl: String): List<String> {
    val uri = runCatching { Uri.parse(originalUrl) }.getOrNull() ?: return listOf(originalUrl)
    val host = uri.host?.lowercase().orEmpty()
    if (host == "fb.watch" || host == "fb.me") {
        return listOf(originalUrl)
    }
    val pathAndQuery = buildString {
        append(uri.encodedPath?.takeIf { it.isNotBlank() } ?: "/")
        uri.encodedQuery?.let { append("?").append(it) }
    }
    val urls = mutableListOf(originalUrl)
    listOf("www.facebook.com", "m.facebook.com", "mbasic.facebook.com").forEach { candidateHost ->
        if (candidateHost != host) {
            urls += "https://$candidateHost$pathAndQuery"
        }
    }
    return urls.distinct()
}

private fun videoLabelForKey(key: String): String = when {
    key.contains("hd", ignoreCase = true) || key == "og:video" -> "HD MP4 • video + audio"
    key.contains("sd", ignoreCase = true) -> "SD MP4 • video + audio"
    else -> "MP4 • video + audio"
}

object FacebookResolver {
    fun resolve(context: Context, rawUrl: String): ResolveResult {
        runCatching { android.webkit.CookieManager.getInstance().flush() }
        val target = parseFacebookTarget(rawUrl)
        if (target == null) {
            AppLog.w(AREA_FB, "Could not parse Facebook link ${redactUrlForLog(rawUrl)}")
            return ResolveResult.Failed(SupportedSite.FACEBOOK, rawUrl, "Not a recognized Facebook link")
        }
        AppLog.i(
            AREA_FB,
            "Resolving ${redactUrlForLog(target.url)} kind=${target.kind} " +
                "videoId=${target.videoId ?: "?"} photoId=${target.photoId ?: "?"} " +
                "contextToken=${target.contextToken ?: "?"}"
        )

        var ytDlpAttempted = false
        fun tryYtDlp(reason: String): ResolveResult.Success? {
            if (ytDlpAttempted) return null
            ytDlpAttempted = true
            return when (
                val ytDlp = YtDlpVideoResolver.resolve(
                    context = context,
                    sourceUrl = target.url,
                    site = SupportedSite.FACEBOOK
                )
            ) {
                is YtDlpResolveOutcome.Success -> {
                    AppLog.i(
                        AREA_FB,
                        "Resolved Facebook media via yt-dlp ($reason): ${ytDlp.post.media.size} option(s)"
                    )
                    ResolveResult.Success(ytDlp.post)
                }
                is YtDlpResolveOutcome.Failure -> {
                    AppLog.w(
                        AREA_FB,
                        "yt-dlp Facebook extraction failed ($reason): ${ytDlp.reason}"
                    )
                    null
                }
            }
        }

        if (target.kind == FacebookTargetKind.VIDEO) {
            tryYtDlp("video link")?.let { return it }
        }

        val baseAttemptUrls = buildFacebookAttemptUrls(target.url)
        val attemptSpecs = mutableListOf<Pair<String, Boolean>>()
        attemptSpecs += target.url to false
        attemptSpecs += target.url to true
        baseAttemptUrls.forEach { candidate ->
            if (candidate != target.url) {
                attemptSpecs += candidate to false
                attemptSpecs += candidate to true
            }
        }
        val seenAttempts = mutableSetOf<Pair<String, Boolean>>()
        val attempts = attemptSpecs.filter { seenAttempts.add(it) }.take(8)
        var lastResponse: HttpTextResponse? = null
        var sawLoginWall = false
        var sawAccessBlock = false
        var lastReason = "No media candidates found"
        var mediaFound: Pair<List<ResolvedMediaItem>, HttpTextResponse>? = null

        for ((attemptIndex, attempt) in attempts.withIndex()) {
            val (attemptUrl, useCookies) = attempt
            AppLog.i(
                AREA_FB,
                "Fetch attempt ${attemptIndex + 1}/${attempts.size}: ${redactUrlForLog(attemptUrl)} " +
                    "useCookies=$useCookies"
            )
            val userAgent = chromeLikeUserAgent(context)
            val chromeMajor = Regex("Chrome/(\\d+)").find(userAgent)?.groupValues?.getOrNull(1) ?: "131"
            // Facebook returns a bare HTTP 400 error page unless the request looks like
            // a real browser navigation (client hints + Sec-Fetch headers).
            val fbHeaders = mapOf(
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9," +
                    "image/avif,image/webp,image/apng,*/*;q=0.8," +
                    "application/signed-exchange;v=b3;q=0.7",
                "Upgrade-Insecure-Requests" to "1",
                "sec-ch-ua" to "\"Chromium\";v=\"$chromeMajor\", \"Not_A Brand\";v=\"24\"",
                "sec-ch-ua-mobile" to "?1",
                "sec-ch-ua-platform" to "\"Android\"",
                "Sec-Fetch-Dest" to "document",
                "Sec-Fetch-Mode" to "navigate",
                "Sec-Fetch-Site" to "none",
                "Sec-Fetch-User" to "?1"
            )
            val response = HttpFetcher.fetchText(
                context,
                attemptUrl,
                AREA_FB,
                headers = fbHeaders,
                maxBytes = 6 * 1024 * 1024,
                useCookies = useCookies
            ).getOrNull()
            if (response == null) {
                lastReason = "Network error while fetching Facebook page"
                continue
            }
            lastResponse = response
            val html = response.body
            val meta = extractHtmlMetadata(html)
            AppLog.i(
                AREA_FB,
                "Page HTTP ${response.status} final=${redactUrlForLog(response.finalUrl)} " +
                    "bytes=${html.length} title=\"${meta.title ?: "?"}\" redirects=${response.redirects.size}"
            )
            AppLog.d(
                AREA_FB,
                "Meta tags: og:type=\"${meta.firstMeta("og:type") ?: "?"}\" " +
                    "og:title=\"${meta.firstMeta("og:title") ?: "?"}\" " +
                    "og:url=${redactUrlForLog(meta.firstMeta("og:url") ?: "?")} " +
                    "og:image=${redactUrlForLog(meta.firstMeta("og:image") ?: "?")} " +
                    "og:video=${redactUrlForLog(meta.firstMeta("og:video", "og:video:secure_url") ?: "?")}"
            )

            val loginWall = looksLikeLoginWall(response)
            if (loginWall) {
                sawLoginWall = true
                AppLog.w(AREA_FB, "Response looks like a Facebook login/checkpoint wall")
            }
            if (response.status in listOf(404, 410)) {
                lastReason = "Facebook returned HTTP ${response.status} (post may be removed)"
                AppLog.w(AREA_FB, lastReason)
                continue
            }
            if (response.status !in 200..299) {
                if (response.status in listOf(400, 401, 403, 429)) {
                    sawAccessBlock = true
                }
                lastReason = "Facebook returned HTTP ${response.status}"
                AppLog.w(AREA_FB, lastReason)
                continue
            }

            val rejections = mutableListOf<String>()
            val requestHeaders = mapOf(
                "Referer" to response.finalUrl,
                "Origin" to "https://www.facebook.com"
            )

            fun resolveVideos(): List<ResolvedMediaItem> {
                val videoCandidates = extractFbVideoCandidates(html, meta, target)
                if (videoCandidates.isEmpty()) return emptyList()
                val verified = mutableListOf<ResolvedMediaItem>()
                val tried = mutableSetOf<String>()
                for (candidate in videoCandidates) {
                    if (tried.size >= 5) break
                    if (!tried.add(candidate.url)) continue
                    AppLog.d(
                        AREA_FB,
                        "Probing video candidate key=${candidate.key} source=${candidate.source} " +
                            "priority=${candidate.priority} nearTarget=${candidate.nearTarget} " +
                            "url=${redactUrlForLog(candidate.url)}"
                    )
                    val verdict = probeMediaCandidate(
                        context, candidate.url, MediaKind.VIDEO, AREA_FB, requestHeaders
                    )
                    if (!verdict.valid) {
                        rejections += "${candidate.key}: ${verdict.reason}"
                        continue
                    }
                    verified += ResolvedMediaItem(
                        url = candidate.url,
                        kind = MediaKind.VIDEO,
                        label = videoLabelForKey(candidate.key) + " (${candidate.key})",
                        mimeType = verdict.detected?.mimeType ?: "video/mp4",
                        sourceSite = SupportedSite.FACEBOOK,
                        fileNameHint = meta.firstMeta("og:title") ?: "facebook_video",
                        headers = requestHeaders
                    )
                    if (verified.size >= 2) break
                }
                return verified
            }

            fun resolveImages(): List<ResolvedMediaItem> {
                val imageCandidates = extractFbImageCandidates(html, meta, target)
                if (imageCandidates.isEmpty()) return emptyList()
                val verified = mutableListOf<ResolvedMediaItem>()
                val tried = mutableSetOf<String>()
                for (candidate in imageCandidates) {
                    if (tried.size >= 5) break
                    if (!tried.add(candidate.url)) continue
                    AppLog.d(
                        AREA_FB,
                        "Probing image candidate key=${candidate.key} source=${candidate.source} " +
                            "priority=${candidate.priority} nearTarget=${candidate.nearTarget} " +
                            "url=${redactUrlForLog(candidate.url)}"
                    )
                    val verdict = probeMediaCandidate(
                        context, candidate.url, MediaKind.IMAGE, AREA_FB, requestHeaders
                    )
                    if (!verdict.valid) {
                        rejections += "${candidate.key}: ${verdict.reason}"
                        continue
                    }
                    val item = ResolvedMediaItem(
                        url = candidate.url,
                        kind = MediaKind.IMAGE,
                        label = "Facebook photo",
                        mimeType = verdict.detected?.mimeType,
                        width = verdict.width,
                        height = verdict.height,
                        sizeBytes = verdict.totalBytes,
                        sourceSite = SupportedSite.FACEBOOK,
                        fileNameHint = meta.firstMeta("og:title") ?: "facebook_photo",
                        headers = requestHeaders
                    )
                    verified += item
                    // A photo/link post has one targeted image; do not pull in recommended images.
                    break
                }
                return verified
            }

            val verifiedMedia: List<ResolvedMediaItem> = when (target.kind) {
                FacebookTargetKind.VIDEO -> resolveVideos()
                FacebookTargetKind.PHOTO -> resolveImages()
                FacebookTargetKind.UNKNOWN -> {
                    val metaHasVideo = meta.firstMeta("og:type")?.contains("video", ignoreCase = true) == true
                    val htmlHasVideo = html.contains("playable_url", ignoreCase = true) ||
                        html.contains("browser_native_hd_url", ignoreCase = true) ||
                        html.contains("browser_native_sd_url", ignoreCase = true)
                    val videos = if (metaHasVideo || htmlHasVideo) resolveVideos() else emptyList()
                    if (videos.isNotEmpty()) videos else resolveImages()
                }
            }
            if (verifiedMedia.isNotEmpty()) {
                mediaFound = verifiedMedia to response
                break
            } else {
                lastReason = if (rejections.isNotEmpty()) {
                    "Media candidates failed validation: ${rejections.joinToString("; ").take(400)}"
                } else {
                    "No ${target.kind.name.lowercase()} media candidates found in Facebook page"
                }
                AppLog.w(AREA_FB, lastReason)
            }
        }

        val found = mediaFound
        if (found != null) {
            val (media, response) = found
            val meta = extractHtmlMetadata(response.body)
            val thumbnail = normalizeHttpUrl(
                meta.firstMeta("og:image:secure_url", "og:image:url", "og:image", "twitter:image")
            ) ?: if (media.firstOrNull()?.kind == MediaKind.IMAGE) media.first().url else null
            AppLog.i(
                AREA_FB,
                "Resolved ${media.size} Facebook media item(s): " +
                    media.joinToString { "${it.kind}:${it.label}" }
            )
            return ResolveResult.Success(
                ResolvedPost(
                    site = SupportedSite.FACEBOOK,
                    canonicalUrl = meta.firstMeta("og:url")?.let { normalizeHttpUrl(it) } ?: response.finalUrl,
                    title = meta.firstMeta("og:title")?.takeIf { it.isNotBlank() } ?: "Facebook post",
                    author = null,
                    description = meta.firstMeta("og:description"),
                    thumbnailUrl = thumbnail,
                    media = media
                )
            )
        }

        if (mediaFound == null && target.kind != FacebookTargetKind.PHOTO) {
            tryYtDlp("fallback after page extraction")?.let { return it }
        }

        val fallbackUrl = lastResponse?.finalUrl?.takeIf { it.isNotBlank() } ?: target.url
        return if (sawLoginWall || sawAccessBlock) {
            ResolveResult.NeedsLogin(
                SupportedSite.FACEBOOK,
                fallbackUrl,
                "Facebook needs a logged-in session or the share link could not be opened directly ($lastReason)"
            )
        } else {
            ResolveResult.Failed(SupportedSite.FACEBOOK, fallbackUrl, lastReason)
        }
    }
}
