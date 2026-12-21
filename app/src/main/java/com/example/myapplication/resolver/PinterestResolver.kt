package com.example.myapplication.resolver

import android.content.Context
import android.net.Uri
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.redactUrlForLog
import org.json.JSONObject

private const val AREA_PIN = "Resolve:Pinterest"

data class PinterestTarget(val pinId: String, val canonicalUrl: String)

fun parsePinterestPinId(rawUrl: String): String? {
    val parsed = parseSimpleUrl(rawUrl) ?: return null
    val match = Regex("/pin/(?:[^/?#]*--)?(\\d{5,})", RegexOption.IGNORE_CASE).find(parsed.path)
    return match?.groupValues?.getOrNull(1)
}

private data class PinterestImageCandidate(
    val key: String,
    val url: String,
    val width: Int?,
    val height: Int?
) {
    val area: Int get() = (width ?: 0) * (height ?: 0)
}

private data class PinterestMedia(
    val images: List<PinterestImageCandidate>,
    val videoUrls: List<Pair<String, String>>,
    val title: String?,
    val description: String?,
    val author: String?,
    val pinObject: JSONObject?
)

private fun parsePinterestMedia(
    pin: JSONObject,
    meta: HtmlMetadata
): PinterestMedia {
    val images = mutableListOf<PinterestImageCandidate>()

    fun addImagesFromObject(obj: JSONObject?) {
        if (obj == null) return
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.opt(key)
            when (value) {
                is JSONObject -> {
                    val url = value.optString("url").takeIf { it.isNotBlank() }
                        ?: value.optString("src").takeIf { it.isNotBlank() }
                    if (url != null) {
                        images += PinterestImageCandidate(
                            key = key,
                            url = url,
                            width = value.optIntOrNull("width"),
                            height = value.optIntOrNull("height")
                        )
                    }
                }
                is String -> {
                    if (normalizeHttpUrl(value) != null) {
                        images += PinterestImageCandidate(key, value, null, null)
                    }
                }
            }
        }
    }

    addImagesFromObject(pin.optJSONObject("images"))
    addImagesFromObject(pin.optJSONObject("image"))
    if (images.isEmpty()) {
        val imageArray = pin.optJSONArray("images")
        if (imageArray != null) {
            for (i in 0 until imageArray.length()) {
                val value = imageArray.optJSONObject(i) ?: continue
                val url = value.optString("url").takeIf { it.isNotBlank() } ?: continue
                images += PinterestImageCandidate(
                    key = "image$i",
                    url = url,
                    width = value.optIntOrNull("width"),
                    height = value.optIntOrNull("height")
                )
            }
        }
    }

    val videos = mutableListOf<Pair<String, String>>()
    fun addVideosFromObject(obj: JSONObject?) {
        if (obj == null) return
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            when (val value = obj.opt(key)) {
                is JSONObject -> {
                    val url = value.optString("url").takeIf { it.isNotBlank() } ?: continue
                    val label = buildString {
                        append(key)
                        val w = value.optInt("width")
                        val h = value.optInt("height")
                        if (w > 0 && h > 0) append(" • ${w}x$h")
                    }
                    videos += label to url
                }
                is String -> if (normalizeHttpUrl(value) != null) videos += key to value
            }
        }
    }
    addVideosFromObject(pin.optJSONObject("videos"))
    addVideosFromObject(pin.optJSONObject("video"))
    pin.optJSONArray("videos")?.let { arr ->
        for (i in 0 until arr.length()) {
            val v = arr.optJSONObject(i) ?: continue
            val url = v.optString("url").takeIf { it.isNotBlank() } ?: continue
            videos += "video$i" to url
        }
    }
    // Common Pinterest video field name variants.
    pin.optJSONObject("story")?.let { story ->
        addVideosFromObject(story.optJSONObject("videos"))
        addVideosFromObject(story.optJSONObject("video"))
    }

    val title = pin.optStringOrNull("title")
        ?: pin.optStringOrNull("grid_title")
        ?: pin.optStringOrNull("closeup_unified_title")
        ?: meta.title
    val description = pin.optStringOrNull("description")
        ?: pin.optStringOrNull("closeup_unified_description")
        ?: pin.optStringOrNull("rich_summary")
    val author = pin.optJSONObject("pinner")?.optStringOrNull("username")
        ?: pin.optJSONObject("originPinner")?.optStringOrNull("username")
        ?: pin.optJSONObject("native_creator")?.optStringOrNull("username")
    return PinterestMedia(
        images = images,
        videoUrls = videos,
        title = title,
        description = description,
        author = author,
        pinObject = pin
    )
}

private fun findPinObject(root: Any?, pinId: String): JSONObject? {
    var exact: JSONObject? = null
    walkJson(root) { obj ->
        if (exact != null) return@walkJson
        val id = obj.opt("id")?.toString()
        val hasMedia = obj.has("images") || obj.has("videos") || obj.has("video")
        if (id == pinId && hasMedia) {
            exact = obj
        }
    }
    return exact
}

private fun findPinObjectInHtml(html: String, pinId: String): JSONObject? {
    val scriptCandidates = mutableListOf<String>()
    listOf("__PWS_INITIAL_PROPS__", "__PWS_DATA__", "__INITIAL_STATE__", "__PWS_INITIAL_PROPS__").forEach { id ->
        extractScriptById(html, id)?.let { scriptCandidates += it }
    }
    scriptCandidates += extractJsonScripts(html)
    // Also try the raw state marker used by Pinterest pages.
    extractBalancedJsonAfterMarker(html, "\"initialReduxState\"")?.let { scriptCandidates += it }
    extractBalancedJsonAfterMarker(html, "__PWS_INITIAL_PROPS__")?.let { scriptCandidates += it }

    var inspected = 0
    for (candidate in scriptCandidates) {
        if (candidate.isBlank()) continue
        inspected++
        val decoded = decodeHtmlEntities(candidate)
        val parsed = parseJsonValueOrNull(decoded) ?: parseJsonValueOrNull(candidate) ?: continue
        val found = findPinObject(parsed, pinId)
        if (found != null) {
            AppLog.i(AREA_PIN, "Found pin object in embedded page JSON (script #$inspected)")
            return found
        }
    }
    AppLog.i(AREA_PIN, "No pin object found in $inspected embedded JSON script(s)")
    return null
}

private fun fetchPinResource(
    context: Context,
    pinId: String,
    canonicalUrl: String
): JSONObject? {
    val data = JSONObject()
        .put(
            "options",
            JSONObject()
                .put("id", pinId)
                .put("field_set_key", "detailed")
        )
        .toString()
    val endpoint = "https://www.pinterest.com/resource/PinResource/get/?source_url=" +
        Uri.encode("/pin/$pinId/") + "&data=" + Uri.encode(data)
    AppLog.d(AREA_PIN, "Requesting PinResource for pin=$pinId")
    val response = HttpFetcher.fetchText(
        context,
        endpoint,
        AREA_PIN,
        headers = mapOf(
            "Accept" to "application/json, text/plain, */*",
            "X-Requested-With" to "XMLHttpRequest",
            "X-Pinterest-AppState" to "active",
            "Referer" to canonicalUrl
        ),
        maxBytes = 3 * 1024 * 1024
    ).getOrNull()
    if (response == null) {
        AppLog.w(AREA_PIN, "PinResource request failed")
        return null
    }
    if (response.status !in 200..299) {
        AppLog.w(AREA_PIN, "PinResource HTTP ${response.status}: ${response.body.take(160)}")
        return null
    }
    val root = parseJsonValueOrNull(response.body)
    val found = findPinObject(root, pinId)
    if (found != null) {
        AppLog.i(AREA_PIN, "PinResource returned the pin object")
    } else {
        AppLog.w(AREA_PIN, "PinResource response did not contain pin $pinId: ${response.body.take(200)}")
    }
    return found
}

private fun buildOriginalPinimgUrl(rawUrl: String): String? {
    val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return null
    val host = uri.host?.lowercase().orEmpty()
    if (!host.endsWith("pinimg.com")) return null
    val path = uri.path.orEmpty()
    val match = Regex("^/([^/]+)(/.*)$").find(path) ?: return null
    val sizeSegment = match.groupValues[1].lowercase()
    val isSizeSegment = sizeSegment == "originals" ||
        Regex("^(?:\\d+x\\d*|\\d*x\\d+|\\d+x)$").matches(sizeSegment)
    if (!isSizeSegment) return null
    if (sizeSegment == "originals") return null
    val newPath = "/originals" + match.groupValues[2]
    return uri.buildUpon().path(newPath).build().toString()
}

object PinterestResolver {
    fun resolve(context: Context, rawUrl: String): ResolveResult {
        runCatching { android.webkit.CookieManager.getInstance().flush() }
        val normalized = normalizeHttpUrl(rawUrl) ?: rawUrl
        var pinId = parsePinterestPinId(normalized)
        AppLog.i(
            AREA_PIN,
            "Resolving ${redactUrlForLog(normalized)} pinId=${pinId ?: "unknown (short/redirect link)"}"
        )

        val page = HttpFetcher.fetchText(
            context,
            normalized,
            AREA_PIN,
            headers = mapOf(
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            ),
            maxBytes = 5 * 1024 * 1024
        )
        val pageResponse = page.getOrNull()
        if (pageResponse == null) {
            return ResolveResult.Failed(
                SupportedSite.PINTEREST,
                normalized,
                "Could not download the Pinterest page"
            )
        }
        val html = pageResponse.body
        val meta = extractHtmlMetadata(html)
        AppLog.i(
            AREA_PIN,
            "Page HTTP ${pageResponse.status} final=${redactUrlForLog(pageResponse.finalUrl)} " +
                "bytes=${html.length} title=\"${meta.title ?: "?"}\" redirects=${pageResponse.redirects.size}"
        )
        if (pinId == null) {
            pinId = parsePinterestPinId(pageResponse.finalUrl)
                ?: Regex("pinterest\\.[a-z.]+/pin/(?:[^/\"'?#]*--)?(\\d{5,})", RegexOption.IGNORE_CASE)
                    .find(html)
                    ?.groupValues
                    ?.getOrNull(1)
            AppLog.i(AREA_PIN, "Resolved short link -> pinId=${pinId ?: "not found"}")
        }
        if (pinId == null) {
            val isBlocked = pageResponse.status in listOf(401, 403, 429) ||
                html.contains("captcha", ignoreCase = true)
            return if (isBlocked) {
                ResolveResult.NeedsLogin(
                    SupportedSite.PINTEREST,
                    pageResponse.finalUrl,
                    "Pinterest blocked the request (HTTP ${pageResponse.status}); open in browser"
                )
            } else {
                ResolveResult.Failed(
                    SupportedSite.PINTEREST,
                    pageResponse.finalUrl,
                    "Could not find a Pinterest pin id in this link"
                )
            }
        }

        val canonical = "https://www.pinterest.com/pin/$pinId/"
        var pinObject = findPinObjectInHtml(html, pinId)
        if (pinObject == null) {
            AppLog.i(AREA_PIN, "Pin object not in page HTML; trying PinResource endpoint")
            pinObject = fetchPinResource(context, pinId, canonical)
        }
        var media = pinObject?.let { parsePinterestMedia(it, meta) }
            ?: PinterestMedia(emptyList(), emptyList(), meta.title, null, null, null)

        // Fall back to metadata-only media if embedded JSON did not have images/videos.
        if (media.images.isEmpty() && media.videoUrls.isEmpty()) {
            val metaImage = meta.firstMeta("og:image", "twitter:image", "image_src")
            val metaVideo = meta.firstMeta("og:video:secure_url", "og:video:url", "og:video", "twitter:player:stream")
            AppLog.i(
                AREA_PIN,
                "No pin JSON media; meta fallback image=${metaImage?.let { redactUrlForLog(it) } ?: "none"} " +
                    "video=${metaVideo?.let { redactUrlForLog(it) } ?: "none"}"
            )
            val images = mutableListOf<PinterestImageCandidate>()
            if (!metaImage.isNullOrBlank()) {
                images += PinterestImageCandidate("og:image", normalizeHttpUrl(metaImage) ?: metaImage, null, null)
            }
            val videos = mutableListOf<Pair<String, String>>()
            if (!metaVideo.isNullOrBlank()) {
                val direct = normalizeHttpUrl(metaVideo)
                if (direct != null) videos += "meta video" to direct
            }
            media = media.copy(images = images, videoUrls = videos)
        }

        AppLog.i(
            AREA_PIN,
            "Pin media candidates: images=${media.images.size} " +
                "(${media.images.joinToString { it.key }}) videos=${media.videoUrls.size} " +
                "(${media.videoUrls.joinToString { it.first }})"
        )

        val verifiedImages = mutableListOf<ResolvedMediaItem>()
        val verifiedVideos = mutableListOf<ResolvedMediaItem>()
        val rejections = mutableListOf<String>()
        val requestHeaders = mapOf("Referer" to canonical)
        val posterUrl = media.images.maxByOrNull { it.area }?.url?.let { normalizeHttpUrl(it) ?: it }

        // Validate videos first if the pin is a video pin; images on video pins are posters.
        val videoCandidates = media.videoUrls
            .mapNotNull { (label, url) -> normalizeHttpUrl(url)?.let { label to it } }
            .filterNot { (_, url) ->
                val path = safePath(url)
                path.endsWith(".m3u8") || path.endsWith(".mpd")
            }
            .sortedByDescending { (label, _) ->
                Regex("(\\d{3,4})p", RegexOption.IGNORE_CASE).find(label)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            }
        if (media.videoUrls.isNotEmpty() && videoCandidates.isEmpty()) {
            AppLog.w(AREA_PIN, "Pin has video entries but only HLS/DASH manifests: ${media.videoUrls.map { it.first }}")
        }
        for ((label, url) in videoCandidates.take(4)) {
            val verdict = probeMediaCandidate(context, url, MediaKind.VIDEO, AREA_PIN, requestHeaders)
            if (!verdict.valid) {
                rejections += "video $label: ${verdict.reason}"
                continue
            }
            verifiedVideos += ResolvedMediaItem(
                url = url,
                kind = MediaKind.VIDEO,
                label = "Pin video • $label",
                mimeType = verdict.detected?.mimeType ?: "video/mp4",
                sourceSite = SupportedSite.PINTEREST,
                fileNameHint = media.title ?: "pinterest_$pinId",
                headers = requestHeaders,
                requiresAudio = false
            )
        }

        val isVideoPin = media.videoUrls.isNotEmpty() || isLikelyVideoPinUrl(normalized)
        if (!isVideoPin) {
            val sortedImages = media.images
                .mapNotNull { candidate ->
                    normalizeHttpUrl(candidate.url)?.let { candidate.copy(url = it) }
                }
                .sortedWith(
                    compareByDescending<PinterestImageCandidate> { it.key.lowercase() == "orig" || it.key.lowercase() == "originals" }
                        .thenByDescending { it.area }
                )
            val tried = mutableSetOf<String>()
            for (candidate in sortedImages) {
                if (!tried.add(candidate.url)) continue
                val original = buildOriginalPinimgUrl(candidate.url)
                val candidatesToTry = listOfNotNull(original, candidate.url).distinct()
                var accepted: Pair<String, ProbeVerdict>? = null
                for (attemptUrl in candidatesToTry) {
                    val verdict = probeMediaCandidate(context, attemptUrl, MediaKind.IMAGE, AREA_PIN, requestHeaders)
                    if (verdict.valid) {
                        accepted = attemptUrl to verdict
                        break
                    } else {
                        rejections += "image ${candidate.key}: ${verdict.reason}"
                    }
                }
                if (accepted != null) {
                    val (url, verdict) = accepted
                    val resolvedWidth = candidate.width?.takeIf { it > 0 } ?: verdict.width
                    val resolvedHeight = candidate.height?.takeIf { it > 0 } ?: verdict.height
                    verifiedImages += ResolvedMediaItem(
                        url = url,
                        kind = MediaKind.IMAGE,
                        label = "Pin image${if (url != candidate.url) " • original" else " (${candidate.key})"}",
                        mimeType = verdict.detected?.mimeType,
                        width = resolvedWidth,
                        height = resolvedHeight,
                        sizeBytes = verdict.totalBytes,
                        sourceSite = SupportedSite.PINTEREST,
                        fileNameHint = media.title ?: "pinterest_$pinId",
                        headers = requestHeaders
                    )
                    if (verifiedImages.size >= 1) break
                }
            }
        }

        val allVerified = verifiedVideos + verifiedImages
        if (allVerified.isEmpty()) {
            if (isVideoPin) {
                AppLog.i(AREA_PIN, "Trying yt-dlp fallback for Pinterest video pin $pinId")
                when (
                    val ytDlp = YtDlpVideoResolver.resolve(
                        context = context,
                        sourceUrl = canonical,
                        site = SupportedSite.PINTEREST,
                        fallbackTitle = media.title,
                        fallbackThumbnail = posterUrl
                    )
                ) {
                    is YtDlpResolveOutcome.Success -> {
                        AppLog.i(
                            AREA_PIN,
                            "Resolved Pinterest video via yt-dlp: " +
                                "${ytDlp.post.media.size} option(s)"
                        )
                        return ResolveResult.Success(ytDlp.post)
                    }
                    is YtDlpResolveOutcome.Failure -> {
                        AppLog.w(AREA_PIN, "yt-dlp Pinterest fallback failed: ${ytDlp.reason}")
                    }
                }
            }
            val reason = buildString {
                append("No valid pin media found")
                if (media.videoUrls.isNotEmpty() && videoCandidates.isEmpty()) {
                    append(" (video is HLS/DASH-only)")
                }
                if (rejections.isNotEmpty()) {
                    append(": ")
                    append(rejections.joinToString("; ").take(400))
                }
            }
            AppLog.w(AREA_PIN, reason)
            val blocked = pageResponse.status in listOf(401, 403, 429) ||
                html.contains("captcha", ignoreCase = true)
            return if (blocked) {
                ResolveResult.NeedsLogin(SupportedSite.PINTEREST, pageResponse.finalUrl, reason)
            } else {
                ResolveResult.Failed(SupportedSite.PINTEREST, pageResponse.finalUrl, reason)
            }
        }

        AppLog.i(
            AREA_PIN,
            "Resolved pin $pinId: ${verifiedVideos.size} video(s), ${verifiedImages.size} image(s)"
        )
        return ResolveResult.Success(
            ResolvedPost(
                site = SupportedSite.PINTEREST,
                canonicalUrl = canonical,
                title = media.title ?: "Pinterest pin $pinId",
                author = media.author,
                description = media.description,
                thumbnailUrl = posterUrl,
                media = allVerified
            )
        )
    }
}

private fun isLikelyVideoPinUrl(url: String): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    return uri.getQueryParameter("type")?.lowercase() == "video" ||
        uri.path.orEmpty().contains("video", ignoreCase = true)
}
