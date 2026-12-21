package com.example.myapplication.media

import com.example.myapplication.resolver.MediaKind
import java.nio.charset.StandardCharsets

data class DetectedMedia(
    val kind: MediaKind,
    val mimeType: String,
    val extension: String,
    val formatName: String
)

private fun asciiAt(bytes: ByteArray, offset: Int, value: String): Boolean {
    if (offset < 0 || offset + value.length > bytes.size) return false
    for (i in value.indices) {
        if (bytes[offset + i].toInt().and(0xFF) != value[i].code) return false
    }
    return true
}

private fun ascii(bytes: ByteArray, start: Int, endExclusive: Int): String {
    if (start < 0 || endExclusive > bytes.size || start >= endExclusive) return ""
    return String(bytes, start, endExclusive - start, StandardCharsets.US_ASCII)
}

fun describeBytesForLog(bytes: ByteArray, limit: Int = 24): String =
    bytes.take(limit).joinToString(" ") { "%02x".format(it.toInt().and(0xFF)) }

fun contentMimeType(contentType: String?): String? =
    contentType?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

/**
 * Detects media from the actual file signature so an HTML error/login page or a
 * mismatched extension is never saved as an image/video. Returns null when the
 * bytes do not look like a supported media container.
 */
fun sniffMedia(bytes: ByteArray, contentType: String?): DetectedMedia? {
    if (bytes.isEmpty()) return null
    val mime = contentMimeType(contentType)

    // JPEG
    if (bytes.size >= 3 &&
        bytes[0].toInt().and(0xFF) == 0xFF &&
        bytes[1].toInt().and(0xFF) == 0xD8 &&
        bytes[2].toInt().and(0xFF) == 0xFF
    ) {
        return DetectedMedia(MediaKind.IMAGE, "image/jpeg", "jpg", "JPEG")
    }

    // PNG
    if (bytes.size >= 8 &&
        bytes[0].toInt().and(0xFF) == 0x89 &&
        asciiAt(bytes, 1, "PNG\r\n\u001a\n")
    ) {
        return DetectedMedia(MediaKind.IMAGE, "image/png", "png", "PNG")
    }

    // GIF
    if (asciiAt(bytes, 0, "GIF87a") || asciiAt(bytes, 0, "GIF89a")) {
        return DetectedMedia(MediaKind.IMAGE, "image/gif", "gif", "GIF")
    }

    // WebP
    if (bytes.size >= 12 && asciiAt(bytes, 0, "RIFF") && asciiAt(bytes, 8, "WEBP")) {
        return DetectedMedia(MediaKind.IMAGE, "image/webp", "webp", "WebP")
    }

    // BMP
    if (bytes.size >= 2 && asciiAt(bytes, 0, "BM")) {
        return DetectedMedia(MediaKind.IMAGE, "image/bmp", "bmp", "BMP")
    }

    // ISO BMFF (MP4 / MOV / HEIC / AVIF): box size (4 bytes) + "ftyp" + brand.
    if (bytes.size >= 12 && asciiAt(bytes, 4, "ftyp")) {
        val brand = ascii(bytes, 8, 12).lowercase()
        val compatibleBrands = buildList {
            var offset = 16
            while (offset + 4 <= bytes.size && offset < 64) {
                add(ascii(bytes, offset, offset + 4).lowercase())
                offset += 4
            }
        }
        val allBrands = listOf(brand) + compatibleBrands
        if (allBrands.any { it == "avif" || it == "avis" }) {
            return DetectedMedia(MediaKind.IMAGE, "image/avif", "avif", "AVIF")
        }
        if (allBrands.any { it in setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs") }) {
            return DetectedMedia(MediaKind.IMAGE, "image/heic", "heic", "HEIC")
        }
        if (brand == "mif1" || brand == "msf1") {
            // Generic HEIF brand; treat as an image unless video MIME explicitly says otherwise.
            if (mime?.startsWith("video/") == true) {
                return DetectedMedia(MediaKind.VIDEO, "video/mp4", "mp4", "MP4")
            }
            return DetectedMedia(MediaKind.IMAGE, "image/heic", "heic", "HEIF")
        }
        if (brand == "m4a " || brand == "m4b " || brand == "m4p ") {
            return null
        }
        if (brand == "qt  ") {
            return DetectedMedia(MediaKind.VIDEO, "video/quicktime", "mov", "MOV")
        }
        return DetectedMedia(MediaKind.VIDEO, "video/mp4", "mp4", "MP4")
    }

    // Some progressive MP4s start with another top-level box before ftyp (moov/mdat/free/wide).
    if (bytes.size >= 8 && (
            asciiAt(bytes, 4, "moov") ||
                asciiAt(bytes, 4, "mdat") ||
                asciiAt(bytes, 4, "free") ||
                asciiAt(bytes, 4, "wide")
            )
    ) {
        return DetectedMedia(MediaKind.VIDEO, "video/mp4", "mp4", "MP4")
    }

    // WebM / Matroska (EBML)
    if (bytes.size >= 4 &&
        bytes[0].toInt().and(0xFF) == 0x1A &&
        bytes[1].toInt().and(0xFF) == 0x45 &&
        bytes[2].toInt().and(0xFF) == 0xDF &&
        bytes[3].toInt().and(0xFF) == 0xA3
    ) {
        val head = String(bytes, 0, minOf(bytes.size, 128), StandardCharsets.US_ASCII).lowercase()
        return if (head.contains("matroska")) {
            DetectedMedia(MediaKind.VIDEO, "video/x-matroska", "mkv", "Matroska")
        } else {
            DetectedMedia(MediaKind.VIDEO, "video/webm", "webm", "WebM")
        }
    }

    return null
}

fun looksLikeTextOrHtml(bytes: ByteArray, contentType: String?): Boolean {
    val mime = contentMimeType(contentType)
    if (mime != null && (
            mime.startsWith("text/") ||
                mime.contains("html") ||
                mime.contains("json") ||
                mime.contains("xml") ||
                mime == "application/javascript"
            )
    ) {
        return true
    }
    val prefix = runCatching {
        String(bytes, 0, minOf(bytes.size, 128), StandardCharsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\r', '\n', '\t')
            .lowercase()
    }.getOrDefault("")
    return prefix.startsWith("<!doctype") ||
        prefix.startsWith("<html") ||
        prefix.startsWith("<head") ||
        prefix.startsWith("<script") ||
        prefix.startsWith("<?xml") ||
        prefix.startsWith("{") ||
        prefix.startsWith("[")
}
