package com.example.myapplication.resolver

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.net.URLDecoder

internal data class SimpleUrl(
    val scheme: String?,
    val host: String,
    val path: String,
    val rawQuery: String?
)

internal fun parseSimpleUrl(raw: String, defaultScheme: String = "https"): SimpleUrl? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val withScheme = when {
        trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
        trimmed.startsWith("//") -> "$defaultScheme:$trimmed"
        else -> "$defaultScheme://$trimmed"
    }
    val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (host.isBlank()) return null
    return SimpleUrl(
        scheme = uri.scheme?.lowercase(),
        host = host,
        path = uri.path.orEmpty(),
        rawQuery = uri.rawQuery
    )
}

internal fun queryParameter(rawQuery: String?, name: String): String? {
    if (rawQuery.isNullOrBlank()) return null
    return rawQuery.split('&').firstNotNullOfOrNull { part ->
        if (part.isEmpty()) return@firstNotNullOfOrNull null
        val rawKey = part.substringBefore('=')
        val rawValue = if (part.contains('=')) part.substringAfter('=') else ""
        val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrDefault(rawKey)
        if (key == name) {
            runCatching { URLDecoder.decode(rawValue, "UTF-8") }.getOrDefault(rawValue)
        } else {
            null
        }
    }
}

private val NUMERIC_HTML_ENTITY_REGEX = Regex("&#(x?[0-9A-Fa-f]+);")

internal fun decodeHtmlEntities(value: String): String {
    val basic = value
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&#x2F;", "/")
        .replace("&#x2f;", "/")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
    if (!basic.contains("&#")) return basic
    return NUMERIC_HTML_ENTITY_REGEX.replace(basic) { match ->
        val token = match.groupValues[1]
        val codePoint = if (token.startsWith("x", ignoreCase = true)) {
            token.drop(1).toIntOrNull(16)
        } else {
            token.toIntOrNull()
        }
        if (codePoint != null && codePoint > 0 && codePoint <= 0x10FFFF &&
            codePoint !in 0xD800..0xDFFF
        ) {
            String(Character.toChars(codePoint))
        } else {
            match.value
        }
    }
}

/** Decodes JavaScript/JSON string escapes present in embedded page state. */
internal fun decodeEscapes(raw: String): String {
    val input = decodeHtmlEntities(raw)
    val out = StringBuilder(input.length)
    var i = 0
    while (i < input.length) {
        val ch = input[i]
        if (ch != '\\' || i == input.length - 1) {
            out.append(ch)
            i++
            continue
        }
        val next = input[i + 1]
        when (next) {
            'u' -> {
                if (i + 5 < input.length) {
                    val hex = input.substring(i + 2, i + 6)
                    val code = hex.toIntOrNull(16)
                    if (code != null) {
                        out.append(code.toChar())
                        i += 6
                        continue
                    }
                }
                out.append(ch)
                i++
            }
            '/' -> {
                out.append('/')
                i += 2
            }
            '"' -> {
                out.append('"')
                i += 2
            }
            '\\' -> {
                out.append('\\')
                i += 2
            }
            'n' -> {
                out.append('\n')
                i += 2
            }
            'r' -> {
                out.append('\r')
                i += 2
            }
            't' -> {
                out.append('\t')
                i += 2
            }
            else -> {
                out.append(ch)
                i++
            }
        }
    }
    return out.toString()
}

internal fun decodeUrlParam(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
}

internal fun normalizeHttpUrl(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    var value = decodeEscapes(raw).trim()
    if (value.startsWith("//")) value = "https:$value"
    if (!value.startsWith("http://", ignoreCase = true) &&
        !value.startsWith("https://", ignoreCase = true)
    ) {
        return null
    }
    return value
}

internal data class HtmlMetadata(
    val meta: Map<String, String>,
    val title: String?
) {
    fun firstMeta(vararg keys: String): String? {
        keys.forEach { key ->
            meta[key.lowercase()]?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }
}

private fun htmlAttribute(tag: String, attrName: String): String? {
    val regex = Regex(
        "(?:^|\\s)${Regex.escape(attrName)}\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))",
        RegexOption.IGNORE_CASE
    )
    val match = regex.find(tag) ?: return null
    val value = match.groupValues[1].ifEmpty {
        match.groupValues[2].ifEmpty { match.groupValues[3] }
    }
    return decodeHtmlEntities(value)
}

internal fun extractHtmlMetadata(html: String): HtmlMetadata {
    val map = mutableMapOf<String, String>()
    val metaRegex = Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE)
    metaRegex.findAll(html).forEach { match ->
        val tag = match.value
        val key = htmlAttribute(tag, "property")
            ?: htmlAttribute(tag, "name")
            ?: htmlAttribute(tag, "itemprop")
        val content = htmlAttribute(tag, "content")
        if (!key.isNullOrBlank() && content != null) {
            map.putIfAbsent(key.lowercase(), content)
        }
    }
    val linkRegex = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    linkRegex.findAll(html).forEach { match ->
        val tag = match.value
        val rel = htmlAttribute(tag, "rel")?.lowercase()
        if (rel == "image_src") {
            htmlAttribute(tag, "href")?.let { map.putIfAbsent("image_src", it) }
        }
    }
    val title = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
        ?.let { decodeHtmlEntities(it).replace(Regex("\\s+"), " ").trim() }
        ?.takeIf { it.isNotBlank() }
    return HtmlMetadata(map, title)
}

/**
 * Finds a `{...}` or `[...]` literal after a marker (e.g. `ytInitialPlayerResponse`)
 * and extracts it with string/escape-aware bracket matching.
 */
internal fun extractBalancedJsonAfterMarker(text: String, marker: String): String? {
    var searchFrom = 0
    while (true) {
        val markerIndex = text.indexOf(marker, searchFrom)
        if (markerIndex < 0) return null
        var i = markerIndex + marker.length
        val limit = minOf(text.length, i + 260)
        var start = -1
        while (i < limit) {
            val c = text[i]
            if (c == '{' || c == '[') {
                start = i
                break
            }
            // Skip over `= null;` or an unrelated mention and look for the next marker.
            if (c == ';' || c == '<' || c == ',' || c == '}') break
            i++
        }
        if (start >= 0) {
            val extracted = extractBalancedJsonAt(text, start)
            if (extracted != null) return extracted
        }
        searchFrom = markerIndex + marker.length
    }
}

private fun extractBalancedJsonAt(text: String, start: Int): String? {
    val open = text[start]
    val close = if (open == '{') '}' else ']'
    var depth = 0
    var inString = false
    var quote = '\u0000'
    var escaped = false
    for (i in start until text.length) {
        val c = text[i]
        if (inString) {
            if (escaped) {
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == quote) {
                inString = false
            }
            continue
        }
        if (c == '"' || c == '\'') {
            inString = true
            quote = c
            continue
        }
        if (c == open) {
            depth++
        } else if (c == close) {
            depth--
            if (depth == 0) {
                return text.substring(start, i + 1)
            }
        }
    }
    return null
}

internal fun extractScriptById(html: String, id: String): String? {
    val regex = Regex(
        "<script\\b[^>]*id\\s*=\\s*[\"']${Regex.escape(id)}[\"'][^>]*>([\\s\\S]*?)</script>",
        RegexOption.IGNORE_CASE
    )
    return regex.find(html)?.groupValues?.getOrNull(1)?.trim()
}

internal fun extractJsonScripts(html: String): List<String> {
    val regex = Regex(
        "<script\\b[^>]*type\\s*=\\s*[\"']application/(?:ld\\+)?json[\"'][^>]*>([\\s\\S]*?)</script>",
        RegexOption.IGNORE_CASE
    )
    return regex.findAll(html).mapNotNull { match ->
        match.groupValues.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }.toList()
}

internal fun parseJsonValueOrNull(raw: String?): Any? {
    if (raw.isNullOrBlank()) return null
    return runCatching {
        val trimmed = raw.trim().trimEnd(';')
        JSONTokener(trimmed).nextValue()
    }.getOrNull()
}

/**
 * Visits every JSONObject/JSONArray node, with a node budget to stay safe on very
 * large embedded state blobs.
 */
internal fun walkJson(
    root: Any?,
    budget: Int = 40_000,
    visitor: (JSONObject) -> Unit
) {
    var remaining = budget
    fun walk(node: Any?) {
        if (node == null || remaining <= 0) return
        remaining--
        when (node) {
            is JSONObject -> {
                visitor(node)
                val keys = node.keys()
                while (keys.hasNext() && remaining > 0) {
                    walk(node.opt(keys.next()))
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (remaining <= 0) break
                    walk(node.opt(i))
                }
            }
        }
    }
    walk(root)
}

internal fun JSONObject.optStringOrNull(key: String): String? =
    optString(key).takeIf { it.isNotBlank() && it != "null" }

internal fun JSONObject.optIntOrNull(key: String): Int? =
    if (isNull(key)) null else runCatching { getInt(key) }.getOrNull()

internal fun JSONObject.optLongOrNull(key: String): Long? =
    if (isNull(key)) null else runCatching { getLong(key) }.getOrNull()

internal fun JSONObject.optDoubleOrNull(key: String): Double? =
    if (isNull(key)) null else runCatching { getDouble(key) }.getOrNull()

internal fun JSONObject.optObjectOrNull(key: String): JSONObject? =
    optJSONObject(key)?.takeIf { it.length() > 0 }

internal fun JSONObject.optArrayOrNull(key: String): JSONArray? =
    optJSONArray(key)?.takeIf { it.length() > 0 }

internal fun safeHost(url: String): String =
    runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")

internal fun safePath(url: String): String =
    runCatching { Uri.parse(url).path?.lowercase().orEmpty() }.getOrDefault("")
