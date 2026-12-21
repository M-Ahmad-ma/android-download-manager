package com.example.myapplication.resolver

import android.content.Context
import android.graphics.BitmapFactory
import com.example.myapplication.media.DetectedMedia
import com.example.myapplication.media.describeBytesForLog
import com.example.myapplication.media.looksLikeTextOrHtml
import com.example.myapplication.media.sniffMedia
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.redactUrlForLog

data class ProbeVerdict(
    val valid: Boolean,
    val detected: DetectedMedia?,
    val reason: String,
    val finalUrl: String? = null,
    val status: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
    val totalBytes: Long? = null
)

private fun parseTotalContentLength(
    contentRange: String?,
    contentLength: Long?,
    status: Int
): Long? {
    if (!contentRange.isNullOrBlank()) {
        contentRange.substringAfterLast('/', "")
            .trim()
            .toLongOrNull()
            ?.takeIf { it > 0 }
            ?.let { return it }
    }
    return if (status == 200) contentLength?.takeIf { it > 0 } else null
}

fun probeMediaCandidate(
    context: Context,
    url: String,
    expectedKind: MediaKind,
    area: String,
    headers: Map<String, String> = emptyMap()
): ProbeVerdict {
    // Images need a larger ranged read so JPEG/PNG dimensions can be decoded from
    // the header before we show the resolution to the user.
    val probeBytes = if (expectedKind == MediaKind.IMAGE) 128 * 1024 else 8192
    val result = HttpFetcher.probeBytes(context, url, area, headers, maxBytes = probeBytes)
    val response = result.getOrElse { error ->
        val reason = "network error: ${error.javaClass.simpleName}: ${error.message}"
        AppLog.w(area, "Rejected candidate ${redactUrlForLog(url)}: $reason")
        return ProbeVerdict(false, null, reason)
    }
    if (response.status !in 200..299) {
        val reason = "HTTP ${response.status}"
        AppLog.w(
            area,
            "Rejected candidate ${redactUrlForLog(url)}: $reason " +
                "type=${response.contentType} final=${redactUrlForLog(response.finalUrl)}"
        )
        return ProbeVerdict(false, null, reason, response.finalUrl, response.status)
    }
    if (looksLikeTextOrHtml(response.bytes, response.contentType)) {
        val reason = "response is HTML/text/JSON, not media (type=${response.contentType})"
        AppLog.w(area, "Rejected candidate ${redactUrlForLog(url)}: $reason")
        return ProbeVerdict(false, null, reason, response.finalUrl, response.status)
    }
    val detected = sniffMedia(response.bytes, response.contentType)
    if (detected == null) {
        val reason = "unrecognized file signature [${describeBytesForLog(response.bytes)}] " +
            "type=${response.contentType}"
        AppLog.w(area, "Rejected candidate ${redactUrlForLog(url)}: $reason")
        return ProbeVerdict(false, null, reason, response.finalUrl, response.status)
    }
    if (detected.kind != expectedKind) {
        val reason = "detected ${detected.formatName}/${detected.mimeType} but expected $expectedKind"
        AppLog.w(area, "Rejected candidate ${redactUrlForLog(url)}: $reason")
        return ProbeVerdict(false, detected, reason, response.finalUrl, response.status)
    }
    var width: Int? = null
    var height: Int? = null
    if (expectedKind == MediaKind.IMAGE) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            BitmapFactory.decodeByteArray(response.bytes, 0, response.bytes.size, options)
        }
        if (options.outWidth > 0 && options.outHeight > 0) {
            width = options.outWidth
            height = options.outHeight
        }
    }
    val totalBytes = parseTotalContentLength(
        response.contentRange,
        response.contentLength,
        response.status
    )
    val acceptedReason = "${detected.formatName} ${detected.mimeType} " +
        "HTTP ${response.status} type=${response.contentType ?: "?"} " +
        "bytes=${response.bytes.size}" +
        (if (width != null && height != null) " dimensions=${width}x$height" else "") +
        (if (totalBytes != null) " totalBytes=$totalBytes" else "")
    AppLog.i(area, "Accepted candidate ${redactUrlForLog(url)}: $acceptedReason")
    return ProbeVerdict(
        valid = true,
        detected = detected,
        reason = acceptedReason,
        finalUrl = response.finalUrl,
        status = response.status,
        width = width,
        height = height,
        totalBytes = totalBytes
    )
}
