package com.example.myapplication.resolver

import android.content.Context
import android.webkit.CookieManager
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.chromeLikeUserAgent
import com.example.myapplication.util.redactHeadersForLog
import com.example.myapplication.util.redactUrlForLog
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

data class HttpTextResponse(
    val requestUrl: String,
    val finalUrl: String,
    val status: Int,
    val contentType: String?,
    val contentLength: Long?,
    val body: String,
    val redirects: List<String>,
    val truncated: Boolean
)

data class HttpBinaryResponse(
    val requestUrl: String,
    val finalUrl: String,
    val status: Int,
    val contentType: String?,
    val contentLength: Long?,
    val contentRange: String?,
    val bytes: ByteArray,
    val redirects: List<String>,
    val truncated: Boolean
)

object HttpFetcher {
    private const val MAX_REDIRECTS = 7
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 20_000

    private data class RawResponse(
        val requestUrl: String,
        val finalUrl: String,
        val status: Int,
        val contentType: String?,
        val contentLength: Long?,
        val contentRange: String?,
        val bytes: ByteArray,
        val redirects: List<String>,
        val truncated: Boolean
    )

    private fun logArea(area: String): String = area

    fun fetchText(
        context: Context,
        url: String,
        area: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 4 * 1024 * 1024,
        useCookies: Boolean = true
    ): Result<HttpTextResponse> = runCatching {
        AppLog.d(
            logArea(area),
            "GET ${redactUrlForLog(url)} useCookies=$useCookies headers=[${redactHeadersForLog(headers)}]"
        )
        val raw = execute(context, url, "GET", headers, null, area, maxBytes, useCookies)
        val body = String(raw.bytes, StandardCharsets.UTF_8)
        HttpTextResponse(
            requestUrl = raw.requestUrl,
            finalUrl = raw.finalUrl,
            status = raw.status,
            contentType = raw.contentType,
            contentLength = raw.contentLength,
            body = body,
            redirects = raw.redirects,
            truncated = raw.truncated
        )
    }.onFailure { AppLog.e(logArea(area), "GET failed for ${redactUrlForLog(url)}", it) }

    fun postJson(
        context: Context,
        url: String,
        jsonBody: String,
        area: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 4 * 1024 * 1024
    ): Result<HttpTextResponse> = runCatching {
        val mergedHeaders = headers + mapOf("Content-Type" to "application/json; charset=UTF-8")
        AppLog.d(logArea(area), "POST ${redactUrlForLog(url)} headers=[${redactHeadersForLog(mergedHeaders)}]")
        val raw = execute(
            context,
            url,
            "POST",
            mergedHeaders,
            jsonBody.toByteArray(StandardCharsets.UTF_8),
            area,
            maxBytes
        )
        HttpTextResponse(
            requestUrl = raw.requestUrl,
            finalUrl = raw.finalUrl,
            status = raw.status,
            contentType = raw.contentType,
            contentLength = raw.contentLength,
            body = String(raw.bytes, StandardCharsets.UTF_8),
            redirects = raw.redirects,
            truncated = raw.truncated
        )
    }.onFailure { AppLog.e(logArea(area), "POST failed for ${redactUrlForLog(url)}", it) }

    /**
     * Ranged GET used to validate that a candidate URL really serves the expected
     * media type before it is shown to the user.
     */
    fun probeBytes(
        context: Context,
        url: String,
        area: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 4096
    ): Result<HttpBinaryResponse> = runCatching {
        val probeHeaders = headers + mapOf("Range" to "bytes=0-${maxBytes - 1}")
        AppLog.d(logArea(area), "PROBE ${redactUrlForLog(url)}")
        val raw = execute(context, url, "GET", probeHeaders, null, area, maxBytes)
        HttpBinaryResponse(
            requestUrl = raw.requestUrl,
            finalUrl = raw.finalUrl,
            status = raw.status,
            contentType = raw.contentType,
            contentLength = raw.contentLength,
            contentRange = raw.contentRange,
            bytes = raw.bytes,
            redirects = raw.redirects,
            truncated = raw.truncated
        )
    }.onFailure { AppLog.w(logArea(area), "PROBE failed for ${redactUrlForLog(url)}", it) }

    private fun execute(
        context: Context,
        initialUrl: String,
        initialMethod: String,
        headers: Map<String, String>,
        body: ByteArray?,
        area: String,
        maxBytes: Int,
        useCookies: Boolean = true
    ): RawResponse {
        var currentUrl = normalizeRequestUrl(initialUrl)
        var method = initialMethod
        var requestBody = body
        val redirects = mutableListOf<String>()
        val startedAt = System.currentTimeMillis()
        val cookieManager = CookieManager.getInstance()

        repeat(MAX_REDIRECTS + 1) { attempt ->
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = method
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    useCaches = false
                }
                val defaultHeaders = linkedMapOf(
                    "User-Agent" to chromeLikeUserAgent(context),
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Accept-Language" to "en-US,en;q=0.9",
                    "Accept-Encoding" to "identity"
                )
                val merged = linkedMapOf<String, String>()
                merged.putAll(defaultHeaders)
                merged.putAll(headers)
                if (useCookies && merged.keys.none { it.equals("Cookie", ignoreCase = true) }) {
                    runCatching { cookieManager.getCookie(currentUrl) }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { merged["Cookie"] = it }
                }
                merged.forEach { (key, value) ->
                    conn.setRequestProperty(key, value)
                }
                if (method == "POST" && requestBody != null) {
                    conn.doOutput = true
                    conn.setFixedLengthStreamingMode(requestBody.size)
                    conn.outputStream.use { out -> out.write(requestBody) }
                }
                val code = conn.responseCode
                val contentType = conn.contentType
                val contentLength = conn.getHeaderField("Content-Length")?.toLongOrNull()
                val contentRange = conn.getHeaderField("Content-Range")
                val location = conn.getHeaderField("Location")
                if (useCookies) {
                    storeResponseCookies(cookieManager, currentUrl, conn, area)
                }

                if (code in 300..399 && !location.isNullOrBlank()) {
                    val nextUrl = runCatching { URL(URL(currentUrl), location).toString() }
                        .getOrElse { throw IllegalStateException("Bad redirect Location: $location") }
                    redirects += nextUrl
                    AppLog.i(
                        area,
                        "Redirect $code ${redactUrlForLog(currentUrl)} -> ${redactUrlForLog(nextUrl)}"
                    )
                    conn.disconnect()
                    currentUrl = nextUrl
                    if (code == 301 || code == 302 || code == 303) {
                        method = "GET"
                        requestBody = null
                    }
                    if (attempt == MAX_REDIRECTS) {
                        throw IllegalStateException("Too many redirects (> $MAX_REDIRECTS)")
                    }
                    return@repeat
                }

                if (attempt == MAX_REDIRECTS && code in 300..399) {
                    throw IllegalStateException("Too many redirects (> $MAX_REDIRECTS)")
                }

                val stream = if (code in 200..299) {
                    conn.inputStream
                } else {
                    conn.errorStream
                }
                val buffer = ByteArrayOutputStream()
                var truncated = false
                if (stream != null) {
                    stream.use { input ->
                        val chunk = ByteArray(16 * 1024)
                        while (true) {
                            val remaining = maxBytes - buffer.size()
                            if (remaining <= 0) {
                                // Check whether the response actually has more bytes.
                                truncated = input.read() >= 0
                                break
                            }
                            val read = input.read(chunk, 0, minOf(chunk.size, remaining))
                            if (read < 0) break
                            buffer.write(chunk, 0, read)
                        }
                    }
                }
                val elapsed = System.currentTimeMillis() - startedAt
                AppLog.i(
                    area,
                    "$method ${redactUrlForLog(currentUrl)} -> HTTP $code " +
                        "type=${contentType ?: "?"} length=${contentLength ?: "?"} " +
                        "bytes=${buffer.size()}${if (truncated) "+" else ""} " +
                        "final=${redactUrlForLog(currentUrl)} ${elapsed}ms"
                )
                return RawResponse(
                    requestUrl = initialUrl,
                    finalUrl = currentUrl,
                    status = code,
                    contentType = contentType,
                    contentLength = contentLength,
                    contentRange = contentRange,
                    bytes = buffer.toByteArray(),
                    redirects = redirects,
                    truncated = truncated
                )
            } finally {
                conn?.disconnect()
            }
        }
        throw IllegalStateException("Request loop ended without a response for $currentUrl")
    }

    private fun storeResponseCookies(
        cookieManager: CookieManager,
        url: String,
        conn: HttpURLConnection,
        area: String
    ) {
        runCatching {
            val cookies = conn.headerFields
                .filterKeys { it.equals("Set-Cookie", ignoreCase = true) }
                .values
                .flatten()
            if (cookies.isNotEmpty()) {
                cookies.forEach { cookie ->
                    cookieManager.setCookie(url, cookie)
                }
                AppLog.d(area, "Stored ${cookies.size} response cookie(s) for ${redactUrlForLog(url)}")
            }
        }.onFailure { AppLog.w(area, "Could not store response cookies", it) }
    }

    private fun normalizeRequestUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> "https://$trimmed"
        }
    }
}
