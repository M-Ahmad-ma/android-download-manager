package com.example.myapplication.resolver

import android.content.Context
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.redactUrlForLog
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.util.Base64

private const val AREA_IG = "Resolve:Instagram"

data class InstagramTarget(
    val shortcode: String,
    val kind: String,
    val canonicalUrl: String
)

fun parseInstagramTarget(rawUrl: String): InstagramTarget? {
    val parsed = parseSimpleUrl(rawUrl) ?: return null
    val host = parsed.host
    val isIg = host == "instagram.com" || host.endsWith(".instagram.com") ||
        host == "instagr.am" || host.endsWith(".instagr.am")
    if (!isIg) return null
    val segments = parsed.path.split('/').filter { it.isNotBlank() }
    val kind = segments.getOrNull(0)?.lowercase() ?: return null
    if (kind !in setOf("p", "reel", "reels", "tv")) return null
    val code = segments.getOrNull(1)
        ?.takeIf { Regex("^[A-Za-z0-9_-]{5,}$").matches(it) }
        ?: return null
    val normalizedKind = if (kind == "reels") "reel" else kind
    return InstagramTarget(
        shortcode = code,
        kind = normalizedKind,
        canonicalUrl = "https://www.instagram.com/$normalizedKind/$code/"
    )
}

private fun largestFromCandidates(array: JSONArray?): JSONObject? {
    if (array == null) return null
    var best: JSONObject? = null
    var bestArea = -1
    for (i in 0 until array.length()) {
        val item = array.optJSONObject(i) ?: continue
        val area = item.optInt("width", 0) * item.optInt("height", 0)
        if (area > bestArea) {
            bestArea = area
            best = item
        }
    }
    return best
}

private fun findShortcodeMedia(root: Any?, shortcode: String): JSONObject? {
    var exact: JSONObject? = null
    var anyMedia: JSONObject? = null
    walkJson(root) { obj ->
        if (exact != null) return@walkJson
        val code = obj.optStringOrNull("shortcode") ?: obj.optStringOrNull("code")
        val hasMedia = obj.has("display_url") || obj.has("video_url") ||
            obj.has("image_versions2") || obj.has("video_versions") ||
            obj.has("carousel_media") || obj.has("edge_sidecar_to_children")
        if (code == shortcode && hasMedia) {
            exact = obj
        } else if (anyMedia == null && hasMedia && obj.has("owner")) {
            anyMedia = obj
        }
    }
    return exact ?: anyMedia
}

private fun extractShortcodeMedia(html: String, shortcode: String): JSONObject? {
    // 1. Embedded shortcode_media object in SSR or embed page.
    val markerObjects = listOf(
        extractBalancedJsonAfterMarker(html, "\"shortcode_media\""),
        extractBalancedJsonAfterMarker(html, "shortcode_media")
    )
    for (raw in markerObjects) {
        val parsed = parseJsonValueOrNull(raw) ?: continue
        if (parsed is JSONObject) {
            val found = findShortcodeMedia(parsed, shortcode)
            if (found != null) return found
        }
    }
    // 2. contextJSON string in embed/captioned pages.
    val contextRegex = Regex("\"contextJSON\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    val contextMatch = contextRegex.find(html)
    if (contextMatch != null) {
        val decoded = decodeEscapes(contextMatch.groupValues[1])
        val parsed = parseJsonValueOrNull(decoded)
        val found = findShortcodeMedia(parsed, shortcode)
        if (found != null) return found
    }
    // 3. Any embedded JSON script.
    for (script in extractJsonScripts(html)) {
        val parsed = parseJsonValueOrNull(script) ?: continue
        val found = findShortcodeMedia(parsed, shortcode)
        if (found != null) return found
    }
    return null
}

private data class IgMediaNode(
    val videoUrl: String?,
    val imageUrl: String?,
    val width: Int?,
    val height: Int?
)

private fun parseMediaNode(node: JSONObject): IgMediaNode? {
    val videoUrl = node.optStringOrNull("video_url")
        ?: largestFromCandidates(node.optJSONArray("video_versions"))?.let { v ->
            v.optStringOrNull("url")
        }
    val imageUrl = node.optStringOrNull("display_url")
        ?: node.optStringOrNull("thumbnail_src")
        ?: parseImageCandidateUrl(node)
    if (videoUrl == null && imageUrl == null) return null
    val dimensions = node.optJSONObject("dimensions")
    val width = dimensions?.optIntOrNull("width") ?: node.optIntOrNull("width")
    val height = dimensions?.optIntOrNull("height") ?: node.optIntOrNull("height")
    return IgMediaNode(
        videoUrl = normalizeHttpUrl(videoUrl),
        imageUrl = normalizeHttpUrl(imageUrl),
        width = width,
        height = height
    )
}

private fun parseImageCandidateUrl(node: JSONObject): String? {
    node.optJSONObject("image_versions2")?.optJSONArray("candidates")?.let { arr ->
        largestFromCandidates(arr)?.optStringOrNull("url")?.let { return it }
    }
    return null
}

private fun instagramMediaIdFromShortcode(shortcode: String): String? {
    return runCatching {
        val padded = shortcode + "=".repeat((4 - shortcode.length % 4) % 4)
        val bytes = Base64.getUrlDecoder().decode(padded)
        if (bytes.isEmpty()) return null
        BigInteger(1, bytes).toString()
    }.getOrNull()
}

private fun instagramCsrfToken(): String? {
    val cookie = runCatching {
        android.webkit.CookieManager.getInstance().getCookie("https://www.instagram.com/")
    }.getOrNull() ?: return null
    return cookie.split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("csrftoken=") }
        ?.substringAfter('=')
        ?.takeIf { it.isNotBlank() }
}

private fun fetchInstagramMediaInfoApi(context: Context, shortcode: String, referer: String): JSONObject? {
    val mediaId = instagramMediaIdFromShortcode(shortcode) ?: return null
    val csrf = instagramCsrfToken()
    val headers = linkedMapOf(
        "Accept" to "application/json, text/plain, */*",
        "X-IG-App-ID" to "936619743392459",
        "X-ASBD-ID" to "129477",
        "X-IG-WWW-Claim" to "0",
        "X-Requested-With" to "XMLHttpRequest",
        "Referer" to referer
    )
    if (!csrf.isNullOrBlank()) headers["X-CSRFToken"] = csrf
    val urls = listOf(
        "https://www.instagram.com/api/v1/media/$mediaId/info/",
        "https://i.instagram.com/api/v1/media/$mediaId/info/"
    )
    for (url in urls) {
        val response = HttpFetcher.fetchText(
            context = context,
            url = url,
            area = AREA_IG,
            headers = headers,
            maxBytes = 4 * 1024 * 1024
        ).getOrNull() ?: continue
        AppLog.i(
            AREA_IG,
            "Media info API ${redactUrlForLog(url)} -> HTTP ${response.status} " +
                "bytes=${response.body.length}"
        )
        if (response.status !in 200..299) continue
        val parsed = parseJsonValueOrNull(response.body) as? JSONObject ?: continue
        val items = parsed.optJSONArray("items") ?: continue
        val item = items.optJSONObject(0) ?: continue
        val hasMedia = item.has("carousel_media") || item.has("image_versions2") ||
            item.has("video_versions") || item.has("display_url") || item.has("video_url")
        if (hasMedia) return item
    }
    return null
}

object InstagramResolver {
    fun resolve(context: Context, rawUrl: String): ResolveResult {
        runCatching { android.webkit.CookieManager.getInstance().flush() }
        val target = parseInstagramTarget(rawUrl)
        if (target == null) {
            AppLog.w(AREA_IG, "Could not parse an Instagram post code from ${redactUrlForLog(rawUrl)}")
            return ResolveResult.Failed(
                SupportedSite.INSTAGRAM,
                rawUrl,
                "This Instagram link does not point to a post or reel"
            )
        }
        AppLog.i(AREA_IG, "Resolving Instagram ${target.kind}/${target.shortcode}")

        val embedCaptioned = "https://www.instagram.com/${target.kind}/${target.shortcode}/embed/captioned/"
        val embedPlain = "https://www.instagram.com/${target.kind}/${target.shortcode}/embed/"
        val attemptSpecs = listOf(
            embedCaptioned to true,
            target.canonicalUrl to true,
            embedPlain to true,
            // Public embed pages often expose full sidecar/carousel data even when the
            // logged-in page is an app shell without embedded media JSON.
            embedCaptioned to false,
            embedPlain to false
        )
        var foundMediaNode: JSONObject? = null
        var meta: HtmlMetadata? = null
        var lastStatus = 0
        var sawLoginWall = false
        for ((attemptUrl, useCookies) in attemptSpecs) {
            val response = HttpFetcher.fetchText(
                context,
                attemptUrl,
                AREA_IG,
                headers = mapOf(
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Referer" to "https://www.instagram.com/",
                    "Sec-Fetch-Dest" to "document",
                    "Sec-Fetch-Mode" to "navigate",
                    "Sec-Fetch-Site" to "none",
                    "Sec-Fetch-User" to "?1",
                    "Upgrade-Insecure-Requests" to "1"
                ),
                maxBytes = 4 * 1024 * 1024,
                useCookies = useCookies
            ).getOrNull() ?: continue
            lastStatus = response.status
            val finalPath = parseSimpleUrl(response.finalUrl)?.path?.lowercase().orEmpty()
            val bodyLower = response.body.take(250_000).lowercase()
            if (response.status == 401 || finalPath.contains("/accounts/login") ||
                finalPath.contains("/challenge") || finalPath.contains("/checkpoint") ||
                bodyLower.contains("id=\"login_form\"") ||
                bodyLower.contains("name=\"login_form\"") ||
                bodyLower.contains("please wait a few minutes before you try again")
            ) {
                sawLoginWall = true
            }
            val htmlMeta = extractHtmlMetadata(response.body)
            if (meta == null || htmlMeta.meta.isNotEmpty()) meta = htmlMeta
            AppLog.i(
                AREA_IG,
                "Fetched ${redactUrlForLog(response.finalUrl)} (cookies=$useCookies) -> " +
                    "HTTP ${response.status} bytes=${response.body.length} " +
                    "title=\"${htmlMeta.title ?: "?"}\""
            )
            if (response.status in 200..299) {
                foundMediaNode = extractShortcodeMedia(response.body, target.shortcode)
                if (foundMediaNode != null) {
                    AppLog.i(AREA_IG, "Found shortcode_media JSON for ${target.shortcode}")
                    break
                }
            }
        }
        if (foundMediaNode == null) {
            foundMediaNode = fetchInstagramMediaInfoApi(
                context = context,
                shortcode = target.shortcode,
                referer = target.canonicalUrl
            )
            if (foundMediaNode != null) {
                AppLog.i(AREA_IG, "Found media via Instagram media-info API for ${target.shortcode}")
            }
        }
        val metadata = meta ?: HtmlMetadata(emptyMap(), null)

        val images = mutableListOf<ResolvedMediaItem>()
        val videos = mutableListOf<ResolvedMediaItem>()
        val requestHeaders = mapOf(
            "Referer" to target.canonicalUrl,
            "Origin" to "https://www.instagram.com"
        )
        val mediaNode = foundMediaNode
        val caption = mediaNode?.optJSONObject("edge_media_to_caption")
            ?.optJSONArray("edges")?.optJSONObject(0)?.optJSONObject("node")?.optStringOrNull("text")
            ?: mediaNode?.optJSONObject("caption")?.optStringOrNull("text")
            ?: mediaNode?.optStringOrNull("text")
            ?: metadata.firstMeta("og:description")
        val author = mediaNode?.optJSONObject("owner")?.optStringOrNull("username")
            ?: mediaNode?.optJSONObject("user")?.optStringOrNull("username")
            ?: metadata.firstMeta("og:title")?.substringBefore(" on Instagram", "")?.takeIf { it.isNotBlank() }
        val title = caption?.lineSequence()?.firstOrNull()?.trim()?.take(90)?.takeIf { it.isNotBlank() }
            ?: metadata.title?.takeIf { it.isNotBlank() }
            ?: "Instagram post"

        fun addValidatedImage(url: String?, width: Int? = null, height: Int? = null) {
            val normalized = normalizeHttpUrl(url) ?: return
            if (images.any { it.url == normalized }) return
            val verdict = probeMediaCandidate(context, normalized, MediaKind.IMAGE, AREA_IG, requestHeaders)
            if (!verdict.valid) return
            images += ResolvedMediaItem(
                url = normalized,
                kind = MediaKind.IMAGE,
                label = if (images.isEmpty()) "Instagram image" else "Instagram image ${images.size + 1}",
                mimeType = verdict.detected?.mimeType,
                width = width?.takeIf { it > 0 } ?: verdict.width,
                height = height?.takeIf { it > 0 } ?: verdict.height,
                sizeBytes = verdict.totalBytes,
                sourceSite = SupportedSite.INSTAGRAM,
                fileNameHint = author?.let { "instagram_$it" } ?: "instagram_${target.shortcode}",
                headers = requestHeaders
            )
        }

        fun addValidatedVideo(url: String?, width: Int? = null, height: Int? = null) {
            val normalized = normalizeHttpUrl(url) ?: return
            if (videos.any { it.url == normalized }) return
            val verdict = probeMediaCandidate(context, normalized, MediaKind.VIDEO, AREA_IG, requestHeaders)
            if (!verdict.valid) return
            videos += ResolvedMediaItem(
                url = normalized,
                kind = MediaKind.VIDEO,
                label = "Instagram video • MP4 • video + audio",
                mimeType = verdict.detected?.mimeType ?: "video/mp4",
                width = width?.takeIf { it > 0 },
                height = height?.takeIf { it > 0 },
                sizeBytes = verdict.totalBytes,
                sourceSite = SupportedSite.INSTAGRAM,
                fileNameHint = author?.let { "instagram_$it" } ?: "instagram_${target.shortcode}",
                headers = requestHeaders,
                requiresAudio = false
            )
        }

        if (mediaNode != null) {
            val carousel = mediaNode.optJSONArray("carousel_media")
            val sidecarEdges = mediaNode.optJSONObject("edge_sidecar_to_children")
                ?.optJSONArray("edges")
            val nodes = when {
                carousel != null && carousel.length() > 0 ->
                    (0 until carousel.length()).mapNotNull { carousel.optJSONObject(it) }
                sidecarEdges != null && sidecarEdges.length() > 0 ->
                    (0 until sidecarEdges.length()).mapNotNull { index ->
                        sidecarEdges.optJSONObject(index)?.optJSONObject("node")
                    }
                else -> listOf(mediaNode)
            }
            AppLog.i(AREA_IG, "Instagram media nodes for ${target.shortcode}: ${nodes.size}")
            for (node in nodes) {
                val parsed = parseMediaNode(node)
                if (parsed?.videoUrl != null) {
                    addValidatedVideo(parsed.videoUrl, parsed.width, parsed.height)
                } else {
                    val imageUrl = parsed?.imageUrl ?: parseImageCandidateUrl(node)
                    addValidatedImage(imageUrl, parsed?.width, parsed?.height)
                }
            }
        }

        if (images.isEmpty() && videos.isEmpty()) {
            val metaImage = metadata.firstMeta("og:image", "og:image:secure_url", "twitter:image")
            val metaVideo = metadata.firstMeta("og:video:secure_url", "og:video:url", "og:video")
            if (!metaVideo.isNullOrBlank()) addValidatedVideo(metaVideo)
            if (images.isEmpty() && !metaImage.isNullOrBlank()) addValidatedImage(metaImage)
        }

        val media = videos + images
        if (media.isEmpty()) {
            // Instagram pages change frequently; use the yt-dlp extractor with the WebView
            // session cookies as a fallback for posts/reels the HTML parser misses.
            AppLog.i(AREA_IG, "No media in HTML for ${target.shortcode}; trying yt-dlp fallback")
            val ytDlpOutcome = YtDlpVideoResolver.resolve(
                context = context,
                sourceUrl = target.canonicalUrl,
                site = SupportedSite.INSTAGRAM,
                fallbackTitle = title,
                fallbackThumbnail = metadata.firstMeta("og:image")
            )
            when (ytDlpOutcome) {
                is YtDlpResolveOutcome.Success -> {
                    AppLog.i(
                        AREA_IG,
                        "Resolved Instagram ${target.shortcode} via yt-dlp fallback: " +
                            "${ytDlpOutcome.post.media.size} item(s)"
                    )
                    return ResolveResult.Success(ytDlpOutcome.post)
                }
                is YtDlpResolveOutcome.Failure -> {
                    AppLog.w(AREA_IG, "yt-dlp Instagram fallback failed: ${ytDlpOutcome.reason}")
                    val needsLogin = sawLoginWall || ytDlpOutcome.needsLogin ||
                        lastStatus in listOf(401, 403, 429)
                    val reason = if (needsLogin) {
                        "Instagram requires login or verification for this post: ${ytDlpOutcome.reason}"
                    } else {
                        "No downloadable Instagram media was found for this post: ${ytDlpOutcome.reason}"
                    }
                    return if (needsLogin) {
                        ResolveResult.NeedsLogin(SupportedSite.INSTAGRAM, target.canonicalUrl, reason)
                    } else {
                        ResolveResult.Failed(SupportedSite.INSTAGRAM, target.canonicalUrl, reason)
                    }
                }
            }
        }

        val thumbnail = images.firstOrNull()?.url
            ?: mediaNode?.optStringOrNull("display_url")
            ?: metadata.firstMeta("og:image")
        AppLog.i(AREA_IG, "Resolved Instagram post: ${videos.size} video(s), ${images.size} image(s)")
        return ResolveResult.Success(
            ResolvedPost(
                site = SupportedSite.INSTAGRAM,
                canonicalUrl = target.canonicalUrl,
                title = title,
                author = author,
                description = caption?.replace(Regex("\\s+"), " ")?.trim()?.take(300),
                thumbnailUrl = thumbnail,
                media = media
            )
        )
    }
}
