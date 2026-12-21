package com.example.myapplication.media

import android.net.Uri

private const val MIN_IMAGE_SIDE = 400
private val SMALL_IMAGE_SIZE_REGEX = Regex("(?:^|[^a-z0-9])s(\\d{2,4})x(\\d{2,4})(?:[^0-9]|$)")

private val IMAGE_EXTENSIONS = listOf(
    ".jpg", ".jpeg", ".png", ".webp", ".gif", ".heic", ".bmp", ".avif"
)
private val IMAGE_QUERY_HINTS = listOf(
    "format=jpg", "format=jpeg", "format=png", "format=webp", "format=gif", "format=avif",
    "fm=jpg", "fm=jpeg", "fm=png", "fm=webp", "name=orig", "name=large"
)
private val VIDEO_EXTENSIONS = listOf(".mp4", ".m4v", ".webm", ".mov", ".mkv")
private val STREAM_EXTENSIONS = listOf(".m3u8", ".mpd")
private val NON_MEDIA_EXTENSIONS = listOf(
    ".js", ".css", ".json", ".html", ".htm", ".xml", ".svg",
    ".woff", ".woff2", ".ttf", ".ico", ".pdf", ".zip", ".txt"
)

fun isInstagramMediaHost(host: String): Boolean {
    val h = host.lowercase()
    if (h.startsWith("static.")) return false
    return h.startsWith("scontent") ||
        h.endsWith(".cdninstagram.com") ||
        (h.startsWith("instagram.") && h.contains(".fbcdn.net"))
}

private fun isInstagramRelatedHost(host: String): Boolean {
    val h = host.lowercase()
    return h.contains("fbcdn.net") ||
        h.endsWith(".cdninstagram.com") ||
        h.startsWith("scontent") ||
        h.startsWith("instagram.")
}

private fun isStaticAssetHost(host: String): Boolean {
    val h = host.lowercase()
    return h.startsWith("static.cdninstagram.com") ||
        h.startsWith("static.cdnfacebook") ||
        h == "static.xx.fbcdn.net"
}

/**
 * Filters out Instagram profile pictures (t51.2885-19 asset family) and resized thumbnail
 * variants such as s150x150, s320x320 or stp=dst-jpg_s150x150_tt6.
 */
private fun isExcludedInstagramMedia(url: String): Boolean {
    val lower = url.lowercase()
    if (lower.contains("2885-19")) return true
    if (lower.contains("profile_pic") || lower.contains("profilepic")) return true
    return SMALL_IMAGE_SIZE_REGEX.findAll(lower).any { match ->
        val width = match.groupValues[1].toIntOrNull() ?: 0
        val height = match.groupValues[2].toIntOrNull() ?: 0
        width < MIN_IMAGE_SIDE || height < MIN_IMAGE_SIDE
    }
}

private fun isClearlyNonMediaPath(path: String): Boolean {
    return NON_MEDIA_EXTENSIONS.any { path.endsWith(it) } ||
        path.contains("rsrc.php") ||
        path.contains("favicon") ||
        path.contains("/sprite") ||
        path.contains("emoji")
}

private fun hasImagePathOrHint(path: String, query: String): Boolean {
    if (IMAGE_EXTENSIONS.any { path.endsWith(it) }) return true
    return IMAGE_QUERY_HINTS.any { query.contains(it) }
}

private fun hasVideoExtension(path: String): Boolean = VIDEO_EXTENSIONS.any { path.endsWith(it) }

fun isStreamUrl(url: String): Boolean {
    val path = Uri.parse(url).path?.lowercase().orEmpty()
    return STREAM_EXTENSIONS.any { path.endsWith(it) }
}

/**
 * Generic image URL check used by intercept/fallback logic. Any site's image URLs are
 * accepted when their path extension or query hints (e.g. X/Twitter ?format=jpg) indicate
 * an image. Instagram-specific size/profile filtering only runs for Instagram hosts.
 */
fun isLikelyImageUrl(url: String): Boolean {
    val uri = Uri.parse(url)
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty()
    val query = uri.encodedQuery?.lowercase().orEmpty()
    if (host.isBlank()) return false

    if (isStaticAssetHost(host)) return false
    if (isClearlyNonMediaPath(path)) return false
    if (hasVideoExtension(path) || STREAM_EXTENSIONS.any { path.endsWith(it) }) return false

    if (isInstagramRelatedHost(host)) {
        return isInstagramMediaHost(host) && !isExcludedInstagramMedia(url)
    }
    return hasImagePathOrHint(path, query)
}

fun normalizeImageUrl(raw: String?): String? {
    val value = raw
        ?.trim()
        ?.replace("\\/", "/")
        ?.replace("\\u0026", "&")
        ?.replace("&amp;", "&")
        ?: return null
    if (value.isEmpty()) return null
    if (value.startsWith("data:", ignoreCase = true) || value.startsWith("blob:", ignoreCase = true)) {
        return null
    }

    val withScheme = when {
        value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true) -> value
        value.startsWith("//") -> "https:$value"
        else -> return null
    }

    val parsed = Uri.parse(withScheme)
    val host = parsed.host?.lowercase().orEmpty()
    val path = parsed.path?.lowercase().orEmpty()
    if (host.isBlank()) return null
    if (isStaticAssetHost(host)) return null
    if (isClearlyNonMediaPath(path)) return null
    if (hasVideoExtension(path) || STREAM_EXTENSIONS.any { path.endsWith(it) }) return null

    if (isInstagramRelatedHost(host)) {
        if (!isInstagramMediaHost(host)) return null
        if (isExcludedInstagramMedia(withScheme)) return null
    }
    // DOM/JS candidates are pre-validated (img/picture/meta/JSON); allow extensionless
    // CDN URLs because many sites serve images via query parameters only.
    return withScheme
}

fun isLikelyVideoUrl(url: String): Boolean {
    val uri = Uri.parse(url)
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty()
    val query = uri.encodedQuery?.lowercase().orEmpty()
    if (isClearlyNonMediaPath(path)) return false
    if (hasVideoExtension(path)) return true
    if (host.contains("tiktokcdn") ||
        host.contains("tiktokv") ||
        host.contains("byteoversea") ||
        host.contains("muscdn") ||
        path.contains("/video/tos/")
    ) {
        return true
    }
    if (host.contains("googlevideo.com") && path.contains("/videoplayback")) return true
    return query.contains("mime=video") || query.contains("format=mp4")
}

fun normalizeVideoUrl(raw: String?, allowExtensionless: Boolean = false): String? {
    val value = raw
        ?.trim()
        ?.replace("\\/", "/")
        ?.replace("\\u0026", "&")
        ?.replace("&amp;", "&")
        ?: return null
    if (value.isEmpty()) return null
    if (value.startsWith("data:", ignoreCase = true) ||
        value.startsWith("blob:", ignoreCase = true)
    ) {
        return null
    }
    val withScheme = when {
        value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true) -> value
        value.startsWith("//") -> "https:$value"
        else -> return null
    }
    val path = Uri.parse(withScheme).path?.lowercase().orEmpty()
    if (isStreamUrl(withScheme)) {
        return if (allowExtensionless) withScheme else null
    }
    if (isLikelyVideoUrl(withScheme)) return withScheme
    if (!allowExtensionless) return null
    if (IMAGE_EXTENSIONS.any { path.endsWith(it) } || isClearlyNonMediaPath(path)) return null
    return withScheme
}

fun buildImageFileName(imageUrl: String, index: Int, isVideo: Boolean = isLikelyVideoUrl(imageUrl)): String {
    val uri = Uri.parse(imageUrl)
    val path = uri.path ?: ""
    val raw = path.substringAfterLast('/', "")
    val queryFormat = uri.getQueryParameter("format")
        ?.lowercase()
        ?.substringBefore('/')
        ?: uri.getQueryParameter("fm")?.lowercase()?.substringBefore('/')
    val allowed = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "heic", "bmp", "avif",
        "mp4", "m4v", "webm", "mov", "mkv"
    )
    val extension = raw.substringAfterLast('.', "").lowercase()
        .takeIf { it in allowed }
        ?: queryFormat?.takeIf { it in allowed }
        ?: if (isVideo) "mp4" else "jpg"
    val base = raw.substringBeforeLast('.', "").takeIf { it.isNotBlank() }
        ?: if (isVideo) "video" else "image"
    val safeBase = base.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        .take(40)
        .ifBlank { if (isVideo) "video" else "image" }
    return "${safeBase}_${System.currentTimeMillis()}_$index.$extension"
}

fun canonicalMediaKey(url: String): String {
    val uri = Uri.parse(url)
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path.orEmpty()
    return if (host.isNotBlank() && path.isNotBlank()) "$host$path" else url
}

fun mediaFileName(url: String): String {
    val raw = Uri.parse(url).path?.substringAfterLast('/', "").orEmpty()
    return raw.ifBlank { Uri.parse(url).host ?: "media" }.take(60)
}
