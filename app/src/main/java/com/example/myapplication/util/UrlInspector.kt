package com.example.myapplication.util

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import android.webkit.WebSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * WebView's default UA contains "; wv" and "Version/4.0", which makes some sites
 * (including Instagram) show a restricted/login-blocked page. Stripping those tokens
 * makes the embedded browser present itself like Chrome.
 */
fun chromeLikeUserAgent(context: Context): String {
    val defaultUa = WebSettings.getDefaultUserAgent(context)
    val chromeVersion = Regex("Chrome/([0-9.]+)")
        .find(defaultUa)
        ?.groupValues
        ?.getOrNull(1)
        ?: "131.0.0.0"
    val androidVersion = Build.VERSION.RELEASE?.ifBlank { "13" } ?: "13"
    val model = Build.MODEL
        ?.replace(Regex("[^A-Za-z0-9 _-]"), " ")
        ?.trim()
        ?.ifBlank { "Android Device" }
        ?: "Android Device"
    // The default WebView UA contains "; wv", "Version/4.0" and "Build/..." tokens which
    // sites can use to detect/restrict embedded browsers. Build a normal Chrome UA instead.
    return "Mozilla/5.0 (Linux; Android $androidVersion; $model) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/$chromeVersion Mobile Safari/537.36"
}

fun isInstagramLoginUrl(uri: Uri): Boolean {
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty()
    return (host == "instagram.com" || host.endsWith(".instagram.com")) &&
        path.startsWith("/accounts/login")
}

fun isPostPageUrl(uri: Uri): Boolean {
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty()
    if (host != "instagram.com" && !host.endsWith(".instagram.com")) return false
    return path.startsWith("/p/") ||
        path.startsWith("/reel/") ||
        path.startsWith("/reels/") ||
        path.startsWith("/tv/")
}


private val URL_SCHEME_REGEX = Regex("https?://", RegexOption.IGNORE_CASE)
private val BARE_DOMAIN_REGEX = Regex(
    "^(?:[A-Za-z0-9-]+\\.)+[A-Za-z]{2,}(?::\\d+)?(?:/\\S*)?(?:\\?\\S*)?$"
)

/**
 * Extracts the first plausible URL from arbitrary text (e.g. clipboard content
 * such as "Check this out https://youtu.be/..."). Returns null for ordinary text.
 */
fun extractUrlFromText(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val httpMatch = Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(text)
    if (httpMatch != null) {
        return cleanUserInputUrl(httpMatch.value).takeIf { it.isNotBlank() }
    }
    val wwwMatch = Regex(
        "(?<![\\w.])www\\.[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+(?:/\\S*)?",
        RegexOption.IGNORE_CASE
    ).find(text)
    if (wwwMatch != null) {
        return cleanUserInputUrl("https://${wwwMatch.value}").takeIf { it.isNotBlank() }
    }
    val token = cleanUserInputUrl(text)
    if (token.isNotBlank() && !token.any { it.isWhitespace() } && BARE_DOMAIN_REGEX.matches(token)) {
        return token
    }
    return null
}

/**
 * Cleans manual/share-sheet input. If multiple links get concatenated by a bad paste
 * (e.g. "...==https://..."), keep only the first URL and strip trailing punctuation.
 */
fun cleanUserInputUrl(raw: String): String {
    var value = raw.trim()
    if (value.isEmpty()) return ""

    val firstScheme = URL_SCHEME_REGEX.find(value)
    if (firstScheme != null) {
        value = value.substring(firstScheme.range.first)
        val secondScheme = URL_SCHEME_REGEX.find(value, firstScheme.value.length)
        if (secondScheme != null) {
            value = value.substring(0, secondScheme.range.first)
        }
    }
    return value
        .takeWhile { !it.isWhitespace() }
        .trimEnd('.', ',', ';', ')', ']', '}')
}

fun normalizePageUrl(urlString: String): String {
    val cleaned = cleanUserInputUrl(urlString)
    if (cleaned.isBlank()) return ""
    return if (
        cleaned.startsWith("http://", ignoreCase = true) ||
            cleaned.startsWith("https://", ignoreCase = true)
    ) cleaned else "https://$cleaned"
}

private data class UrlProbe(
    val method: String,
    val responseCode: Int,
    val contentType: String?,
    val finalUrl: String,
    val snippet: String
)

private fun isHtmlContentType(contentType: String?): Boolean {
    val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
    return mime == "text/html" || mime == "application/xhtml+xml"
}

private fun probeUrl(url: String, method: String): UrlProbe? {
    var conn: HttpURLConnection? = null
    return try {
        conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 8_000
        conn.readTimeout = 8_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        )
        conn.setRequestProperty(
            "Accept",
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"
        )
        conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        if (method == "GET") {
            conn.setRequestProperty("Range", "bytes=0-2047")
        }

        val code = conn.responseCode
        val contentType = conn.contentType
        val finalUrl = conn.url?.toString() ?: url
        var snippet = ""
        if (method == "GET") {
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val preview = stream?.use { input ->
                val buffer = ByteArray(2048)
                val read = input.read(buffer)
                if (read > 0) String(buffer, 0, read, Charsets.UTF_8) else ""
            }.orEmpty()
            snippet = preview.replace(Regex("\\s+"), " ").trim().take(120)
        }
        UrlProbe(method, code, contentType, finalUrl, snippet)
    } catch (e: Exception) {
        Log.e(TAG, "probeUrl($method) failed for '$url': ${e.javaClass.simpleName}: ${e.message}", e)
        null
    } finally {
        conn?.disconnect()
    }
}

suspend fun isHtmlUrl(urlString: String): Boolean = withContext(Dispatchers.IO) {
    val trimmed = urlString.trim()
    if (trimmed.isBlank()) {
        Log.d(TAG, "isHtmlUrl: blank url -> false")
        return@withContext false
    }

    val normalized = normalizePageUrl(trimmed)
    try {
        val uri = URI(normalized)
        if (!uri.isAbsolute || uri.scheme?.lowercase() !in listOf("http", "https")) {
            Log.w(TAG, "isHtmlUrl: unsupported scheme for '$normalized' -> false")
            return@withContext false
        }

        val head = probeUrl(normalized, "HEAD")
        if (head != null) {
            Log.d(
                TAG,
                "isHtmlUrl HEAD url=$normalized code=${head.responseCode} " +
                    "contentType=${head.contentType} finalUrl=${head.finalUrl}"
            )
            if (head.responseCode in 200..299 && isHtmlContentType(head.contentType)) {
                Log.i(TAG, "isHtmlUrl: '$normalized' is HTML (from HEAD) -> true")
                return@withContext true
            }
        }

        // HEAD is often blocked/misconfigured (Instagram, CDNs). Fall back to a ranged GET
        // and inspect both the header and the first bytes of the body.
        val get = probeUrl(normalized, "GET")
        if (get == null) {
            Log.w(TAG, "isHtmlUrl: both HEAD and GET probes failed for '$normalized' -> false")
            return@withContext false
        }
        Log.d(
            TAG,
            "isHtmlUrl GET url=$normalized code=${get.responseCode} " +
                "contentType=${get.contentType} finalUrl=${get.finalUrl} preview=\"${get.snippet}\""
        )
        val bodyLooksLikeHtml = get.snippet.startsWith("<!doctype html", ignoreCase = true) ||
            get.snippet.startsWith("<html", ignoreCase = true) ||
            get.snippet.contains("<head", ignoreCase = true)
        val html = get.responseCode in 200..299 &&
            (isHtmlContentType(get.contentType) || bodyLooksLikeHtml)
        Log.i(
            TAG,
            "isHtmlUrl: '$normalized' -> isHtml=$html " +
                "(code=${get.responseCode}, contentType=${get.contentType}, bodyLooksLikeHtml=$bodyLooksLikeHtml)"
        )
        html
    } catch (e: Exception) {
        Log.e(TAG, "isHtmlUrl failed for '$normalized'", e)
        false
    }
}
