package com.example.myapplication.util

import android.net.Uri
import android.util.Log

/**
 * Kept from the earlier app versions so existing `adb logcat -s ImageDownloader`
 * filters continue to work. Every log line is prefixed with an area such as
 * `[Resolve:YouTube]` or `[Download]` so the whole pipeline can be followed.
 */
internal const val TAG = "ImageDownloader"

private val SENSITIVE_QUERY_TOKENS = listOf(
    "sig", "signature", "token", "key", "expire", "expires", "expiry",
    "oh", "oe", "hash", "policy", "auth", "secret", "password", "session"
)

private val SAFE_QUERY_KEYS = setOf(
    "v", "id", "fbid", "story_fbid", "mime", "itag", "format", "fm",
    "ext", "type", "dur", "clen", "quality", "quality_label", "filename"
)

private fun isSensitiveQueryKey(key: String): Boolean {
    val lower = key.lowercase()
    return SENSITIVE_QUERY_TOKENS.any { token ->
        lower == token || lower.contains("token") || lower.contains("sig") ||
            lower.contains("expire") || lower.contains("key") || lower.contains("secret")
    }
}

/**
 * Produces a log-safe URL: host/path plus query parameter names. Values are kept
 * only for harmless keys (format hints, ids) and masked for signed CDN URLs so
 * access tokens do not end up in shared logcat output.
 */
fun redactUrlForLog(raw: String?): String {
    if (raw.isNullOrBlank()) return "<blank>"
    return runCatching {
        val uri = Uri.parse(raw)
        if (uri.scheme.isNullOrBlank() || uri.host.isNullOrBlank()) return raw.take(240)
        val builder = uri.buildUpon().clearQuery()
        val names = uri.queryParameterNames.orEmpty().toList()
        names.forEach { name ->
            val value = uri.getQueryParameter(name).orEmpty()
            val safeValue = when {
                name.lowercase() in SAFE_QUERY_KEYS && !isSensitiveQueryKey(name) -> value.take(80)
                isSensitiveQueryKey(name) -> "***"
                else -> "***"
            }
            builder.appendQueryParameter(name, safeValue)
        }
        val rebuilt = builder.build().toString()
        if (rebuilt.length > 320) rebuilt.take(320) + "…" else rebuilt
    }.getOrDefault(raw.take(240))
}

fun redactHeadersForLog(headers: Map<String, String>): String =
    headers.entries.joinToString(", ") { (key, value) ->
        if (key.equals("Cookie", ignoreCase = true) || key.equals("Authorization", ignoreCase = true)) {
            "$key=***"
        } else {
            "$key=$value"
        }
    }

object AppLog {
    private fun safely(block: () -> Unit) {
        runCatching(block)
    }

    fun v(area: String, message: String) {
        safely { Log.v(TAG, "[$area] $message") }
    }

    fun d(area: String, message: String) {
        safely { Log.d(TAG, "[$area] $message") }
    }

    fun i(area: String, message: String) {
        safely { Log.i(TAG, "[$area] $message") }
    }

    fun w(area: String, message: String, error: Throwable? = null) {
        safely {
            if (error != null) {
                Log.w(TAG, "[$area] $message: ${error.javaClass.simpleName}: ${error.message}", error)
            } else {
                Log.w(TAG, "[$area] $message")
            }
        }
    }

    fun e(area: String, message: String, error: Throwable? = null) {
        safely {
            if (error != null) {
                Log.e(TAG, "[$area] $message: ${error.javaClass.simpleName}: ${error.message}", error)
            } else {
                Log.e(TAG, "[$area] $message")
            }
        }
    }
}
