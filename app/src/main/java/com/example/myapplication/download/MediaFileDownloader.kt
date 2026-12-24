package com.example.myapplication.download

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.CookieManager
import com.example.myapplication.media.DetectedMedia
import com.example.myapplication.media.contentMimeType
import com.example.myapplication.media.describeBytesForLog
import com.example.myapplication.media.isStreamUrl
import com.example.myapplication.media.looksLikeTextOrHtml
import com.example.myapplication.media.sniffMedia
import com.example.myapplication.resolver.MediaKind
import com.example.myapplication.resolver.ResolvedMediaItem
import com.example.myapplication.resolver.YtDlpCookies
import com.example.myapplication.resolver.YtDlpManager
import com.example.myapplication.resolver.YtDlpSpec
import com.example.myapplication.resolver.addYtDlpCommonOptions
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.chromeLikeUserAgent
import com.example.myapplication.util.redactHeadersForLog
import com.example.myapplication.util.redactUrlForLog
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

private const val AREA_DOWNLOAD = "Download"
private const val MAX_REDIRECTS = 7
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 45_000
private const val SNIFF_BYTES = 8192
private const val COPY_BUFFER_BYTES = 64 * 1024

sealed interface DownloadOutcome {
    data class Success(
        val savedUri: Uri?,
        val displayName: String,
        val folder: String,
        val bytes: Long,
        val mimeType: String
    ) : DownloadOutcome

    data class Failure(val reason: String) : DownloadOutcome
}

private class DownloadValidationException(message: String) : Exception(message)

private fun sanitizeFileBase(raw: String?): String {
    val stripped = raw
        ?.trim()
        ?.substringBeforeLast('.', raw)
        ?.replace(Regex("[^A-Za-z0-9_-]+"), "_")
        ?.trim('_')
        ?.take(50)
        .orEmpty()
    return stripped.ifBlank { "media" }
}

private fun buildVerifiedFileName(item: ResolvedMediaItem, detected: DetectedMedia): String {
    val hint = item.fileNameHint?.takeIf { it.isNotBlank() }
        ?: runCatching {
            Uri.parse(item.url).path?.substringAfterLast('/', "")?.substringBeforeLast('.', "")
        }.getOrNull()
    val base = sanitizeFileBase(hint ?: if (item.kind == MediaKind.VIDEO) "video" else "image")
    return "${base}_${System.currentTimeMillis()}.${detected.extension}"
}

private fun headerValue(headers: Map<String, String>, name: String): String? =
    headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

private suspend fun reportProgress(onProgress: (Int) -> Unit, percent: Int) {
    withContext(Dispatchers.Main.immediate) {
        runCatching { onProgress(if (percent < 0) -1 else percent.coerceIn(0, 100)) }
    }
}

private fun validateImageFile(file: File, detected: DetectedMedia, area: String) {
    // BitmapFactory doesn't know AVIF/HEIC on all supported API levels; only check
    // formats it can definitely decode bounds for.
    if (detected.extension in setOf("avif", "heic")) {
        AppLog.d(area, "Skipping BitmapFactory bounds check for ${detected.formatName}")
        return
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) {
        throw DownloadValidationException(
            "Downloaded image is corrupt or unreadable (decoder bounds=${options.outWidth}x${options.outHeight})"
        )
    }
    AppLog.i(area, "Image validation passed: ${options.outWidth}x${options.outHeight}")
}

private fun validateVideoFile(file: File, detected: DetectedMedia, requireAudio: Boolean, area: String) {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.absolutePath)
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
        val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes" ||
            (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0) > 0
        val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
        AppLog.i(
            area,
            "Video metadata: duration=${duration}ms hasVideo=$hasVideo hasAudio=$hasAudio " +
                "size=${width ?: "?"}x${height ?: "?"} mime=$mime format=${detected.formatName}"
        )
        if (duration <= 0 || !hasVideo) {
            throw DownloadValidationException(
                "Downloaded file is not a playable video (duration=${duration}ms, hasVideo=$hasVideo)"
            )
        }
        if (requireAudio && !hasAudio) {
            throw DownloadValidationException(
                "Downloaded video has no audio track (video-only stream); refusing corrupt output"
            )
        }
    } catch (e: DownloadValidationException) {
        throw e
    } catch (e: Exception) {
        throw DownloadValidationException(
            "Could not parse downloaded video (${e.javaClass.simpleName}: ${e.message})"
        )
    } finally {
        runCatching { retriever.release() }
    }
}

private suspend fun finalizeTempFile(
    context: Context,
    file: File,
    item: ResolvedMediaItem,
    media: DetectedMedia,
    onProgress: (Int) -> Unit
): DownloadOutcome {
    // Validation stage: reject corrupt/unplayable files before publishing.
    reportProgress(onProgress, 98)
    if (item.kind == MediaKind.VIDEO) {
        validateVideoFile(file, media, item.requiresAudio, AREA_DOWNLOAD)
    } else {
        validateImageFile(file, media, AREA_DOWNLOAD)
    }
    val fileName = buildVerifiedFileName(item, media)
    val mimeType = media.mimeType
    val topFolder = if (item.kind == MediaKind.VIDEO) {
        Environment.DIRECTORY_MOVIES
    } else {
        Environment.DIRECTORY_PICTURES
    }
    val folder = "$topFolder/$GRABBIT_FOLDER_NAME"
    AppLog.i(
        AREA_DOWNLOAD,
        "Publishing file=$fileName mime=$mimeType folder=$folder bytes=${file.length()}"
    )
    val savedUri: Uri?
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val collection = if (item.kind == MediaKind.VIDEO) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw DownloadValidationException("MediaStore insert failed for $folder")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            } ?: throw DownloadValidationException("Could not open MediaStore output stream")
            val doneValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            savedUri = uri
            AppLog.i(
                AREA_DOWNLOAD,
                "Saved to MediaStore: uri=$uri relativePath=${folder}/$fileName"
            )
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            AppLog.e(AREA_DOWNLOAD, "Failed writing MediaStore item; deleted pending row", e)
            throw e
        }
    } else {
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(topFolder), GRABBIT_FOLDER_NAME)
        if (!dir.exists() && !dir.mkdirs()) {
            throw DownloadValidationException("Could not create folder ${dir.absolutePath}")
        }
        val destination = File(dir, fileName)
        file.inputStream().use { input ->
            destination.outputStream().use { out -> input.copyTo(out) }
        }
        MediaScannerConnection.scanFile(
            context,
            arrayOf(destination.absolutePath),
            arrayOf(mimeType),
            null
        )
        savedUri = Uri.fromFile(destination)
        AppLog.i(
            AREA_DOWNLOAD,
            "Saved to public storage: path=${destination.absolutePath} bytes=${destination.length()}"
        )
    }
    reportProgress(onProgress, 100)
    return DownloadOutcome.Success(
        savedUri = savedUri,
        displayName = fileName,
        folder = folder,
        bytes = file.length(),
        mimeType = mimeType
    )
}

private fun truncateLog(value: String?, limit: Int = 1800): String {
    val text = value?.trim().orEmpty()
    return if (text.length <= limit) text else text.take(limit) + "…"
}

private fun findYtDlpOutputFile(workDir: File): File? {
    val mediaExtensions = setOf("mp4", "mkv", "webm", "mov", "m4v", "3gp", "flv")
    val candidates = workDir.walkTopDown()
        .filter { it.isFile }
        .filter { file ->
            val name = file.name.lowercase()
            !name.endsWith(".part") && !name.endsWith(".ytdl") &&
                !name.endsWith(".temp") && !name.endsWith(".json") &&
                name.substringAfterLast('.', "") in mediaExtensions
        }
        .toList()
    return candidates.maxWithOrNull(
        compareBy<File> { it.lastModified() }.thenBy { it.length() }
    ) ?: candidates.maxByOrNull { it.length() }
}

private fun sniffLocalFile(file: File): DetectedMedia? {
    val bytes = file.inputStream().use { input ->
        val buffer = ByteArray(SNIFF_BYTES)
        val read = input.read(buffer)
        if (read > 0) buffer.copyOf(read) else ByteArray(0)
    }
    return if (bytes.isEmpty()) null else sniffMedia(bytes, null)
}

private suspend fun downloadWithYtDlpAndPublish(
    context: Context,
    item: ResolvedMediaItem,
    spec: YtDlpSpec,
    onProgress: (Int) -> Unit
): DownloadOutcome = withContext(Dispatchers.IO) {
    val area = "YtDlp"
    AppLog.i(
        area,
        "Start yt-dlp download label=\"${item.label}\" source=${redactUrlForLog(spec.sourceUrl)} " +
            "selector=${spec.formatSelector} expectedHeight=${spec.expectedHeight ?: "?"}"
    )
    if (!YtDlpManager.ensureInitialized(context)) {
        return@withContext DownloadOutcome.Failure(
            "yt-dlp runtime failed to initialize: ${YtDlpManager.lastInitError ?: "unknown error"}"
        )
    }
    val workDir = File(context.cacheDir, "ytdlp_${System.currentTimeMillis()}_${System.nanoTime()}")
    val handler = Handler(Looper.getMainLooper())
    try {
        if (!workDir.exists() && !workDir.mkdirs()) {
            return@withContext DownloadOutcome.Failure("Could not create yt-dlp work directory")
        }
        var lastPostedPercent = -1
        var lastPostedAt = 0L
        var lastLoggedPercent = -1
        val callback: (Float, Long, String) -> Unit = { progress, etaSeconds, _ ->
            val percent = progress.roundToInt().coerceIn(0, 99)
            val now = System.currentTimeMillis()
            if (percent != lastPostedPercent && now - lastPostedAt >= 120) {
                lastPostedPercent = percent
                lastPostedAt = now
                handler.post {
                    runCatching { onProgress(percent) }
                }
            }
            if (percent in setOf(10, 25, 50, 75, 90) && percent != lastLoggedPercent) {
                lastLoggedPercent = percent
                AppLog.d(area, "yt-dlp progress=$percent% eta=${etaSeconds}s")
            }
        }

        fun buildRequest(): YoutubeDLRequest {
            val request = YoutubeDLRequest(spec.sourceUrl)
            addYtDlpCommonOptions(request, spec.sourceUrl)
            request.addOption("-f", spec.formatSelector)
            request.addOption("--merge-output-format", "mp4")
            request.addOption("--newline")
            request.addOption("--no-mtime")
            request.addOption("--retries", "3")
            request.addOption("--fragment-retries", "3")
            request.addOption("-o", File(workDir, "media.%(ext)s").absolutePath)
            val cookieFile = File(workDir, "cookies.txt")
            if (YtDlpCookies.writeCookieFile(context, spec.sourceUrl, cookieFile)) {
                request.addOption("--cookies", cookieFile.absolutePath)
            }
            return request
        }

        AppLog.i(area, "Running yt-dlp: selector=${spec.formatSelector} workDir=${workDir.name}")
        val processId = "ytdlp-${System.currentTimeMillis()}"
        var result = runCatching {
            YoutubeDL.getInstance().execute(buildRequest(), processId, callback)
        }
        if (result.isFailure) {
            val firstError = result.exceptionOrNull()
            AppLog.w(
                area,
                "yt-dlp download attempt failed (${firstError?.javaClass?.simpleName}: " +
                    "${truncateLog(firstError?.message, 600)}); trying update + retry"
            )
            if (YtDlpManager.updateBinary(context)) {
                workDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
                AppLog.i(area, "Retrying yt-dlp download after binary update")
                result = runCatching {
                    YoutubeDL.getInstance().execute(
                        buildRequest(),
                        "ytdlp-${System.currentTimeMillis()}",
                        callback
                    )
                }
            }
        }
        val response = result.getOrElse { error ->
            val reason = truncateLog(error.message ?: error.toString(), 500)
            AppLog.e(area, "yt-dlp download failed: $reason", error)
            return@withContext DownloadOutcome.Failure("yt-dlp failed: $reason")
        }
        AppLog.i(
            area,
            "yt-dlp finished exit=${response.exitCode} elapsed=${response.elapsedTime}ms " +
                "stderr=${truncateLog(response.err, 900)}"
        )
        if (response.out.isNotBlank()) {
            AppLog.d(area, "yt-dlp output tail=${truncateLog(response.out, 400)}")
        }
        val files = workDir.listFiles()?.map { "${it.name}(${it.length()})" }.orEmpty()
        AppLog.i(area, "yt-dlp work files: $files")
        val outputFile = findYtDlpOutputFile(workDir)
            ?: return@withContext DownloadOutcome.Failure(
                "yt-dlp finished but no output file was found. ${truncateLog(response.err, 300)}"
            )
        val detected = sniffLocalFile(outputFile)
            ?: return@withContext DownloadOutcome.Failure(
                "yt-dlp output file has an unrecognized media signature: ${outputFile.name}"
            )
        if (detected.kind != MediaKind.VIDEO) {
            return@withContext DownloadOutcome.Failure(
                "yt-dlp returned ${detected.kind}/${detected.formatName} instead of a video"
            )
        }
        AppLog.i(
            area,
            "yt-dlp output file=${outputFile.name} bytes=${outputFile.length()} " +
                "detected=${detected.formatName}/${detected.extension}"
        )
        finalizeTempFile(context, outputFile, item, detected, onProgress)
    } catch (e: DownloadValidationException) {
        AppLog.w(area, "yt-dlp result rejected: ${e.message}")
        DownloadOutcome.Failure(e.message ?: "Download failed validation")
    } catch (e: Throwable) {
        AppLog.e(area, "yt-dlp download error for ${redactUrlForLog(spec.sourceUrl)}", e)
        DownloadOutcome.Failure("${e.javaClass.simpleName}: ${e.message ?: "yt-dlp failed"}")
    } finally {
        runCatching { workDir.deleteRecursively() }
    }
}

suspend fun downloadItemAndSaveMedia(
    context: Context,
    item: ResolvedMediaItem,
    pageUrl: String,
    onProgress: (Int) -> Unit = {}
): DownloadOutcome {
    val spec = item.ytDlpSpec
    return if (spec != null) {
        downloadWithYtDlpAndPublish(context, item, spec, onProgress)
    } else {
        downloadAndSaveMedia(context, item, pageUrl, onProgress)
    }
}

/**
 * Downloads a single media item to a temporary file, verifies the file signature
 * and playability, then publishes it to MediaStore/Pictures or Movies.
 */
suspend fun downloadAndSaveMedia(
    context: Context,
    item: ResolvedMediaItem,
    pageUrl: String,
    onProgress: (Int) -> Unit = {}
): DownloadOutcome = withContext(Dispatchers.IO) {
    val url = item.url
    AppLog.i(
        AREA_DOWNLOAD,
        "Start kind=${item.kind} label=\"${item.label}\" url=${redactUrlForLog(url)} " +
            "page=${redactUrlForLog(pageUrl)} hint=${item.fileNameHint ?: "none"} " +
            "requiresAudio=${item.requiresAudio}"
    )
    if (isStreamUrl(url)) {
        val reason = "HLS/DASH streams cannot be downloaded directly"
        AppLog.w(AREA_DOWNLOAD, reason)
        return@withContext DownloadOutcome.Failure(reason)
    }
    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
        val reason = "Unsupported URL scheme"
        AppLog.w(AREA_DOWNLOAD, "$reason: ${redactUrlForLog(url)}")
        return@withContext DownloadOutcome.Failure(reason)
    }
    if (!pageUrl.isBlank() && pageUrl.startsWith("http", ignoreCase = true)) {
        AppLog.d(AREA_DOWNLOAD, "Referer page=${redactUrlForLog(pageUrl)}")
    }

    var tempFile: File? = null
    try {
        val tempDir = File(context.cacheDir, "media_downloads").apply { mkdirs() }
        val file = File.createTempFile("download_", ".part", tempDir)
        tempFile = file
        val userAgent = chromeLikeUserAgent(context)
        val baseHeaders = linkedMapOf<String, String>().apply {
            putAll(item.headers)
            put("User-Agent", userAgent)
            put("Accept", "*/*")
            put("Accept-Language", "en-US,en;q=0.9")
            put("Accept-Encoding", "identity")
            val hasReferer = item.headers.keys.any { it.equals("Referer", ignoreCase = true) }
            if (!hasReferer && pageUrl.isNotBlank()) put("Referer", pageUrl)
        }

        var currentUrl = url
        var detected: DetectedMedia? = null
        var downloadedBytes = 0L
        var contentLength: Long? = null
        var finalContentType: String? = null
        var finalStatus = 0
        var finalizedUrl = url
        var finishedTransfer = false
        val cookieManager = CookieManager.getInstance()

        for (attempt in 0..MAX_REDIRECTS) {
            val headers = LinkedHashMap(baseHeaders)
            if (headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
                runCatching { cookieManager.getCookie(currentUrl) }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { headers["Cookie"] = it }
            }
            AppLog.i(
                AREA_DOWNLOAD,
                "GET ${redactUrlForLog(currentUrl)} headers=[${redactHeadersForLog(headers)}]"
            )
            val conn = URL(currentUrl).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.requestMethod = "GET"
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.useCaches = false
                headers.forEach { (key, value) -> conn.setRequestProperty(key, value) }
                val code = conn.responseCode
                val contentType = conn.contentType
                val lengthHeader = conn.getHeaderField("Content-Length")?.toLongOrNull()
                val location = conn.getHeaderField("Location")
                AppLog.i(
                    AREA_DOWNLOAD,
                    "Response HTTP $code type=${contentType ?: "?"} length=${lengthHeader ?: "?"} " +
                        "url=${redactUrlForLog(currentUrl)}"
                )
                if (code in 300..399 && !location.isNullOrBlank()) {
                    val nextUrl = runCatching { URL(URL(currentUrl), location).toString() }
                        .getOrElse { throw DownloadValidationException("Bad redirect location") }
                    AppLog.i(
                        AREA_DOWNLOAD,
                        "Redirect $code ${redactUrlForLog(currentUrl)} -> ${redactUrlForLog(nextUrl)}"
                    )
                    currentUrl = nextUrl
                    if (attempt == MAX_REDIRECTS) {
                        throw DownloadValidationException("Too many redirects (> $MAX_REDIRECTS)")
                    }
                    continue
                }
                if (code !in 200..299) {
                    val preview = runCatching {
                        conn.errorStream?.use { stream ->
                            val buf = ByteArray(256)
                            val read = stream.read(buf)
                            if (read > 0) String(buf, 0, read, Charsets.UTF_8) else ""
                        }
                    }.getOrNull().orEmpty()
                    val reason = "Server returned HTTP $code" +
                        if (preview.isNotBlank() && contentType?.contains("html", true) == true) {
                            " (HTML error/login page)"
                        } else ""
                    AppLog.w(AREA_DOWNLOAD, "$reason preview=\"${preview.replace(Regex("\\s+"), " ").take(120)}\"")
                    throw DownloadValidationException(reason)
                }
                if (contentMimeType(contentType)?.let { mime ->
                        mime.startsWith("text/") || mime.contains("html") ||
                            mime.contains("json") || mime.contains("xml")
                    } == true
                ) {
                    throw DownloadValidationException(
                        "Server returned non-media Content-Type: $contentType"
                    )
                }
                val input = conn.inputStream
                try {
                    val initial = ByteArray(SNIFF_BYTES)
                    var initialRead = 0
                    while (initialRead < SNIFF_BYTES) {
                        val read = input.read(initial, initialRead, SNIFF_BYTES - initialRead)
                        if (read < 0) break
                        initialRead += read
                    }
                    if (initialRead <= 0) {
                        throw DownloadValidationException("Server returned an empty response")
                    }
                    val firstBytes = initial.copyOf(initialRead)
                    if (looksLikeTextOrHtml(firstBytes, contentType)) {
                        throw DownloadValidationException(
                            "Server returned HTML/text/JSON instead of media " +
                                "(type=${contentType ?: "?"}, starts=\"${
                                    String(firstBytes, 0, minOf(firstBytes.size, 60), Charsets.UTF_8)
                                        .replace(Regex("\\s+"), " ")
                                }\")"
                        )
                    }
                    val sniffed = sniffMedia(firstBytes, contentType)
                        ?: throw DownloadValidationException(
                            "Unrecognized media signature (type=${contentType ?: "?"}, " +
                                "bytes=${describeBytesForLog(firstBytes)})"
                        )
                    if (sniffed.kind != item.kind) {
                        throw DownloadValidationException(
                            "URL returned ${sniffed.kind}/${sniffed.formatName} but expected ${item.kind}"
                        )
                    }
                    detected = sniffed
                    finalContentType = contentType
                    finalStatus = code
                    finalizedUrl = currentUrl
                    contentLength = lengthHeader
                    downloadedBytes = initialRead.toLong()

                    val total = lengthHeader?.takeIf { it > 0 }
                    AppLog.i(
                        AREA_DOWNLOAD,
                        "Sniffed media: format=${sniffed.formatName} mime=${sniffed.mimeType} " +
                            "extension=${sniffed.extension} expectedKind=${item.kind} " +
                            "sniffedKind=${sniffed.kind} bytes=${firstBytes.size}"
                    )
                    file.outputStream().use { out ->
                        out.write(firstBytes)
                        var lastPercent = -1
                        var lastReportAt = 0L
                        reportProgress(onProgress, 0)
                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            downloadedBytes += read
                            if (total != null) {
                                val percent = ((downloadedBytes * 100) / total).toInt().coerceIn(0, 99)
                                val now = System.currentTimeMillis()
                                if (percent != lastPercent && (now - lastReportAt >= 120 || percent - lastPercent >= 2)) {
                                    lastPercent = percent
                                    lastReportAt = now
                                    reportProgress(onProgress, percent)
                                }
                            } else if (lastReportAt == 0L) {
                                lastReportAt = System.currentTimeMillis()
                                reportProgress(onProgress, -1)
                            }
                        }
                    }
                    reportProgress(onProgress, 96)
                    AppLog.i(
                        AREA_DOWNLOAD,
                        "Transfer complete: bytes=$downloadedBytes contentLength=${lengthHeader ?: "unknown"} " +
                            "HTTP $finalStatus type=$finalContentType final=${redactUrlForLog(finalizedUrl)}"
                    )
                    finishedTransfer = true
                } finally {
                    runCatching { input.close() }
                }
            } finally {
                runCatching { conn.disconnect() }
            }
            if (finishedTransfer) break
        }
        if (!finishedTransfer) {
            throw DownloadValidationException("Download did not complete after redirects")
        }
        val media = detected ?: throw DownloadValidationException("No media detected")
        finalizeTempFile(context, file, item, media, onProgress)
    } catch (e: DownloadValidationException) {
        AppLog.w(AREA_DOWNLOAD, "Download rejected: ${e.message}")
        DownloadOutcome.Failure(e.message ?: "Download failed validation")
    } catch (e: Exception) {
        AppLog.e(AREA_DOWNLOAD, "Download failed for ${redactUrlForLog(url)}", e)
        DownloadOutcome.Failure("${e.javaClass.simpleName}: ${e.message ?: "download failed"}")
    } finally {
        runCatching { tempFile?.delete() }
    }
}
