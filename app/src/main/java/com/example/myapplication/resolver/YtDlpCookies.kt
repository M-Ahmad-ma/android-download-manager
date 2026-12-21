package com.example.myapplication.resolver

import android.content.Context
import android.webkit.CookieManager
import com.example.myapplication.util.AppLog
import java.io.File

/**
 * Exports the app WebView's own cookies for the shared page's site into a
 * Netscape-format cookie file that yt-dlp can read. Only cookies already stored
 * in this app for the user's own session are exported; nothing is bypassed.
 */
object YtDlpCookies {
    private const val AREA = "YtDlp"

    private fun cookieDomain(host: String): String {
        val clean = host.lowercase().removePrefix("www.").removePrefix("m.").removePrefix("mbasic.")
        return when {
            clean.endsWith("youtube.com") -> ".youtube.com"
            clean.endsWith("facebook.com") -> ".facebook.com"
            clean.endsWith("pinterest.com") -> ".pinterest.com"
            clean.contains(".") -> ".$clean"
            else -> clean
        }
    }

    fun writeCookieFile(context: Context, pageUrl: String, targetFile: File): Boolean {
        val parsed = parseSimpleUrl(pageUrl) ?: return false
        val host = parsed.host
        if (host.isBlank()) return false
        return try {
            runCatching { CookieManager.getInstance().flush() }
            val cookieManager = CookieManager.getInstance()
            val siteUrl = if (parsed.scheme == "http") "http://$host/" else "https://$host/"
            val rawCookie = cookieManager.getCookie(siteUrl)
                ?.takeIf { it.isNotBlank() }
                ?: cookieManager.getCookie("https://$host")?.takeIf { it.isNotBlank() }
            if (rawCookie.isNullOrBlank()) {
                AppLog.d(AREA, "No WebView cookies available for $host")
                return false
            }
            val domain = cookieDomain(host)
            val lines = mutableListOf<String>()
            rawCookie.split(';').forEach { part ->
                val trimmed = part.trim()
                if (trimmed.isEmpty()) return@forEach
                val name = trimmed.substringBefore('=', "").trim()
                val value = trimmed.substringAfter('=', "").trim()
                if (name.isBlank() || value.isEmpty()) return@forEach
                if (name.any { it == '\t' || it == '\n' || it == '\r' } ||
                    value.any { it == '\t' || it == '\n' || it == '\r' }
                ) {
                    return@forEach
                }
                lines += "$domain\tTRUE\t/\tTRUE\t0\t$name\t$value"
            }
            if (lines.isEmpty()) {
                AppLog.d(AREA, "WebView cookies for $host produced no usable entries")
                return false
            }
            targetFile.parentFile?.mkdirs()
            targetFile.writeText(lines.joinToString("\n") + "\n")
            AppLog.i(AREA, "Exported ${lines.size} WebView cookie(s) for $host to yt-dlp cookie file")
            true
        } catch (t: Throwable) {
            AppLog.w(AREA, "Could not export WebView cookies for $host", t)
            false
        }
    }
}
