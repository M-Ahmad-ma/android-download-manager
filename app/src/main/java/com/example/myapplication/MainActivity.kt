package com.example.myapplication

import android.Manifest
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.util.Log
import android.util.LruCache
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.myapplication.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "ImageDownloader"

class MainActivity : ComponentActivity() {
    private var incomingUrl by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        incomingUrl = extractSharedUrl(intent)

        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Box(
                        modifier = Modifier.fillMaxSize().padding(innerPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        ParseUrl(initialUrl = incomingUrl)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingUrl = extractSharedUrl(intent)
    }
}

private fun extractSharedUrl(intent: Intent?): String {
    if (intent == null) return ""
    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
    if (sharedText.isNotEmpty()) {
        val match = Regex("https?://\\S+").find(sharedText)
        return (match?.value ?: sharedText).trim()
    }
    return intent.dataString?.trim().orEmpty()
}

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

private fun isInstagramLoginUrl(uri: Uri): Boolean {
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty()
    return (host == "instagram.com" || host.endsWith(".instagram.com")) &&
        path.startsWith("/accounts/login")
}

private fun isPostPageUrl(uri: Uri): Boolean {
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty()
    if (host != "instagram.com" && !host.endsWith(".instagram.com")) return false
    return path.startsWith("/p/") ||
        path.startsWith("/reel/") ||
        path.startsWith("/reels/") ||
        path.startsWith("/tv/")
}


private val URL_SCHEME_REGEX = Regex("https?://", RegexOption.IGNORE_CASE)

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

private enum class LinkType { HTML, FILE }

@Composable
fun ParseUrl(initialUrl: String = "") {
    var pendingUrl by remember { mutableStateOf("") }
    var currentUrl by remember { mutableStateOf("") }
    var linkType by remember { mutableStateOf<LinkType?>(null) }
    var isChecking by remember { mutableStateOf(false) }

    fun openLink(raw: String) {
        val cleaned = cleanUserInputUrl(raw)
        if (cleaned.isBlank()) return
        val normalized = normalizePageUrl(cleaned)
        Log.i(TAG, "ParseUrl: input='$raw' -> cleaned='$normalized'")
        pendingUrl = normalized
        currentUrl = ""
        linkType = null
        isChecking = true
    }

    // Handles links sent from other apps via the Android share sheet.
    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotBlank()) {
            openLink(initialUrl)
        }
    }

    LaunchedEffect(pendingUrl) {
        if (pendingUrl.isBlank()) {
            isChecking = false
            return@LaunchedEffect
        }
        isChecking = true
        delay(300)
        val result = isHtmlUrl(pendingUrl)
        Log.i(
            TAG,
            "ParseUrl: '$pendingUrl' -> isHtml=$result, showing " +
                if (result) "InAppBrowser" else "DownloadScreen"
        )
        currentUrl = pendingUrl
        linkType = if (result) LinkType.HTML else LinkType.FILE
        isChecking = false
    }

    when (linkType) {
        LinkType.HTML -> key(currentUrl) {
            InAppBrowser(
                url = currentUrl,
                onExit = {
                    linkType = null
                    currentUrl = ""
                    pendingUrl = ""
                },
                onOpenUrl = { newUrl -> openLink(newUrl) }
            )
        }
        LinkType.FILE -> DownloadScreen(
            initialUrl = currentUrl,
            onExit = {
                linkType = null
                currentUrl = ""
                pendingUrl = ""
            }
        )
        null -> if (isChecking) {
            CheckingScreen()
        } else {
            StartScreen(onOpen = { openLink(it) })
        }
    }
}

@Composable
fun StartScreen(onOpen: (String) -> Unit) {
    // Always starts empty so pasting a new link never appends to an old URL.
    var text by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "PostSaver",
            style = MaterialTheme.typography.headlineMedium
        )
        Text(
            text = "Paste a link from Instagram, TikTok, Facebook or any website. " +
                "The built-in browser lets you log in and pick the images to save.",
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp)
        )
        TextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            placeholder = { Text("https://www.instagram.com/p/...") }
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onOpen(text) },
                enabled = text.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text("Open Link")
            }
            if (text.isNotBlank()) {
                TextButton(onClick = { text = "" }) {
                    Text("Clear")
                }
            }
        }
    }
}

@Composable
fun CheckingScreen() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Text(
            text = "Opening link…",
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

/**
 * URL filter used by shouldInterceptRequest. Instagram image/video assets are served from
 * scontent/cdninstagram hosts, often without a file extension but with query parameters.
 */
private const val MIN_IMAGE_SIDE = 400
private val SMALL_IMAGE_SIZE_REGEX = Regex("(?:^|[^a-z0-9])s(\\d{2,4})x(\\d{2,4})(?:[^0-9]|$)")

private fun isInstagramMediaHost(host: String): Boolean {
    val h = host.lowercase()
    if (h.startsWith("static.")) return false
    return h.startsWith("scontent") ||
        h.endsWith(".cdninstagram.com") ||
        (h.startsWith("instagram.") && h.contains(".fbcdn.net"))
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

/**
 * URL filter used by shouldInterceptRequest. Instagram post media is served from
 * scontent / instagram.*.fbcdn.net hosts, often without a file extension but with query
 * parameters; static.cdninstagram.com (logos, sprites, icons) is excluded.
 */
fun isLikelyImageUrl(url: String): Boolean {
    val uri = Uri.parse(url)
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty()

    if (host.startsWith("static.")) return false
    if (
        path.endsWith(".svg") ||
        path.endsWith(".mp4") ||
        path.endsWith(".mov") ||
        path.endsWith(".m4v") ||
        path.endsWith(".webm") ||
        path.endsWith(".m3u8") ||
        path.endsWith(".js") ||
        path.endsWith(".css") ||
        path.contains("rsrc.php")
    ) {
        return false
    }

    val instagramCdnHost = host.contains("fbcdn.net") ||
        host.endsWith(".cdninstagram.com") ||
        host.startsWith("scontent") ||
        host.startsWith("instagram.")
    if (instagramCdnHost) {
        return isInstagramMediaHost(host) && !isExcludedInstagramMedia(url)
    }

    return path.endsWith(".jpg") ||
        path.endsWith(".jpeg") ||
        path.endsWith(".png") ||
        path.endsWith(".webp") ||
        path.endsWith(".gif") ||
        path.endsWith(".heic") ||
        path.endsWith(".bmp")
}

fun normalizeImageUrl(raw: String?): String? {
    val value = raw?.trim()?.replace("\\/", "/") ?: return null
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
    if (
        host.startsWith("static.") ||
        path.endsWith(".svg") ||
        path.endsWith(".mp4") ||
        path.endsWith(".webm") ||
        path.endsWith(".m3u8") ||
        path.contains("rsrc.php") ||
        path.contains("/favicon")
    ) {
        return null
    }

    val instagramCdnHost = host.contains("fbcdn.net") ||
        host.endsWith(".cdninstagram.com") ||
        host.startsWith("scontent") ||
        host.startsWith("instagram.")
    if (instagramCdnHost) {
        if (!isInstagramMediaHost(host)) return null
        if (isExcludedInstagramMedia(withScheme)) return null
    }
    return withScheme
}

fun isLikelyVideoUrl(url: String): Boolean {
    val path = Uri.parse(url).path?.lowercase().orEmpty()
    return path.endsWith(".mp4") ||
        path.endsWith(".m4v") ||
        path.endsWith(".webm") ||
        path.endsWith(".mov")
}

fun normalizeVideoUrl(raw: String?): String? {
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
    return if (isLikelyVideoUrl(withScheme)) withScheme else null
}

fun buildImageFileName(imageUrl: String, index: Int): String {
    val path = Uri.parse(imageUrl).path ?: ""
    val raw = path.substringAfterLast('/', "")
    val extension = raw.substringAfterLast('.', "").lowercase()
        .takeIf {
            it in setOf(
                "jpg", "jpeg", "png", "webp", "gif", "heic", "bmp",
                "mp4", "m4v", "webm", "mov"
            )
        } ?: if (isLikelyVideoUrl(imageUrl)) "mp4" else "jpg"
    val base = raw.substringBeforeLast('.', "").takeIf { it.isNotBlank() }
        ?: if (isLikelyVideoUrl(imageUrl)) "video" else "image"
    val safeBase = base.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        .take(40)
        .ifBlank { if (isLikelyVideoUrl(imageUrl)) "video" else "image" }
    return "${safeBase}_${System.currentTimeMillis()}_$index.$extension"
}

fun enqueueImageDownload(
    context: Context,
    imageUrl: String,
    pageUrl: String,
    userAgent: String,
    index: Int
): Long {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val fileName = buildImageFileName(imageUrl, index)
    val isVideo = isLikelyVideoUrl(imageUrl)
    Log.d(
        TAG,
        "enqueueImageDownload: file=$fileName video=$isVideo imageUrl=$imageUrl referer=$pageUrl"
    )
    val request = DownloadManager.Request(Uri.parse(imageUrl)).apply {
        setTitle(fileName)
        setDescription(if (isVideo) "Downloading video" else "Downloading image")
        setNotificationVisibility(
            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
        )
        setAllowedNetworkTypes(
            DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE
        )
        setAllowedOverRoaming(true)
        setDestinationInExternalPublicDir(
            if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES,
            "$fileName"
        )

        addRequestHeader("User-Agent", userAgent)
        runCatching { addRequestHeader("Referer", pageUrl) }
        CookieManager.getInstance().getCookie(imageUrl)
            ?.takeIf { it.isNotBlank() }
            ?.let { cookie -> runCatching { addRequestHeader("Cookie", cookie) } }
    }
    return dm.enqueue(request)
}

/**
 * Returns a function that downloads the given image/video URLs into Pictures/Movies,
 * requesting the legacy storage permission on Android 9 and below when needed.
 */
@Composable
fun rememberImageDownloader(pageUrl: String, onStatus: (String) -> Unit): (List<String>) -> Unit {
    val context = LocalContext.current
    val userAgent = remember { chromeLikeUserAgent(context) }
    val trackedIds = remember { Collections.synchronizedMap(mutableMapOf<Long, Boolean>()) }
    val pendingDownloads = remember { mutableStateOf<List<String>?>(null) }
    val currentOnStatus by rememberUpdatedState(onStatus)
    val currentPageUrl by rememberUpdatedState(pageUrl)

    val receiver = remember {
        object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) ?: -1L
                if (id == -1L) return
                val isVideo = trackedIds.remove(id) ?: return
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                val successful = dm?.let { manager ->
                    manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                        cursor.moveToFirst() &&
                            cursor.getInt(
                                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                            ) == DownloadManager.STATUS_SUCCESSFUL
                    }
                } == true
                currentOnStatus(
                    when {
                        !successful -> "Download failed"
                        isVideo -> "Video saved to Movies"
                        else -> "Image saved to Pictures"
                    }
                )
            }
        }
    }

    DisposableEffect(context) {
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        ContextCompat.registerReceiver(
            context, receiver, filter, ContextCompat.RECEIVER_EXPORTED
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    fun startDownloads(urls: List<String>) {
        if (urls.isEmpty()) {
            Log.d(TAG, "startDownloads: no urls")
            return
        }
        Log.i(TAG, "startDownloads: ${urls.size} url(s), pageUrl=$currentPageUrl")
        var started = 0
        urls.forEachIndexed { index, imageUrl ->
            try {
                val isVideo = isLikelyVideoUrl(imageUrl)
                val id = enqueueImageDownload(
                    context = context,
                    imageUrl = imageUrl,
                    pageUrl = currentPageUrl,
                    userAgent = userAgent,
                    index = index
                )
                trackedIds[id] = isVideo
                started++
            } catch (e: Exception) {
                Log.e(TAG, "Could not enqueue $imageUrl", e)
            }
        }
        currentOnStatus(if (started > 0) "Started $started download(s)" else "Could not start download")
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingDownloads.value
        pendingDownloads.value = null
        if (granted && pending != null) {
            startDownloads(pending)
        } else if (!granted) {
            currentOnStatus("Storage permission is required to save media")
        }
    }

    return { urls ->
        if (urls.isNotEmpty()) {
            val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                pendingDownloads.value = urls
                permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                startDownloads(urls)
            }
        }
    }
}

private val thumbnailCache = LruCache<String, Bitmap>(64)

private fun canonicalMediaKey(url: String): String {
    val uri = Uri.parse(url)
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path.orEmpty()
    return if (host.isNotBlank() && path.isNotBlank()) "$host$path" else url
}

private fun mediaFileName(url: String): String {
    val raw = Uri.parse(url).path?.substringAfterLast('/', "").orEmpty()
    return raw.ifBlank { Uri.parse(url).host ?: "media" }.take(60)
}

private fun loadThumbnailBitmap(
    context: Context,
    url: String,
    pageUrl: String,
    maxDimensionPx: Int = 256
): Bitmap? {
    thumbnailCache.get(url)?.let { return it }
    var conn: HttpURLConnection? = null
    try {
        conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", chromeLikeUserAgent(context))
        if (pageUrl.isNotBlank()) {
            runCatching { conn.setRequestProperty("Referer", normalizePageUrl(pageUrl)) }
        }
        CookieManager.getInstance().getCookie(url)
            ?.takeIf { it.isNotBlank() }
            ?.let { cookie -> runCatching { conn.setRequestProperty("Cookie", cookie) } }
        if (conn.responseCode !in 200..299) {
            Log.v(TAG, "Thumbnail HTTP ${conn.responseCode} for $url")
            return null
        }
        val bytes = conn.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            val limit = 8 * 1024 * 1024
            while (total < limit) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                total += read
            }
            out.toByteArray()
        }
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDimensionPx ||
            bounds.outHeight / sampleSize > maxDimensionPx
        ) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (bitmap != null) {
            thumbnailCache.put(url, bitmap)
        }
        return bitmap
    } catch (e: Exception) {
        Log.v(TAG, "Thumbnail load failed for $url: ${e.message}")
        return null
    } finally {
        conn?.disconnect()
    }
}

@Composable
fun RemoteThumbnail(
    url: String,
    pageUrl: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bitmap by remember(url) { mutableStateOf(thumbnailCache.get(url)) }
    var attempted by remember(url) { mutableStateOf(thumbnailCache.get(url) != null) }

    LaunchedEffect(url) {
        if (!attempted) {
            bitmap = withContext(Dispatchers.IO) {
                loadThumbnailBitmap(context, url, pageUrl)
            }
            attempted = true
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        when {
            bmp != null -> Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Image preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            !attempted -> CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp
            )
            else -> Text(
                text = "No preview",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private enum class MediaTab { IMAGES, VIDEOS }

private const val PAGE_DIAGNOSTICS_JS = """
(function() {
  try {
    const body = document.body;
    const text = body ? (body.innerText || '') : '';
    return JSON.stringify({
      url: location.href,
      title: document.title || '',
      readyState: document.readyState,
      bodyChildren: body ? body.children.length : -1,
      bodyTextLength: text.length,
      bodyText: text.replace(/\s+/g, ' ').trim().slice(0, 160),
      inputsFormsButtons: document.querySelectorAll('input, form, button').length,
      htmlLength: document.documentElement ? document.documentElement.outerHTML.length : 0
    });
  } catch (e) {
    return JSON.stringify({ error: String(e) });
  }
})()
"""

private const val IMAGE_EXTRACTION_JS = """
(function() {
  // Reel/IGTV links are video posts; their only image is the video poster.
  if (/^\/(reel|reels|tv)\//i.test(location.pathname)) {
    return JSON.stringify([]);
  }
  const out = [];
  const add = (u) => {
    if (!u || typeof u !== 'string') return;
    u = u.trim();
    if (!u || u.startsWith('data:') || u.startsWith('blob:')) return;
    out.push(u);
  };
  const pickFromSrcset = (srcset) => {
    if (!srcset) return null;
    let best = null;
    let bestScore = -1;
    srcset.split(',').forEach((part) => {
      const bits = part.trim().split(/\s+/);
      const u = bits[0];
      if (!u) return;
      const descriptor = bits[1] || '';
      let score = 1;
      if (descriptor.endsWith('w')) score = parseInt(descriptor, 10) || 1;
      else if (descriptor.endsWith('x')) score = (parseFloat(descriptor) || 1) * 1000;
      if (score > bestScore) { bestScore = score; best = u; }
    });
    return best;
  };
  const isProfileThumbnail = (img) => {
    const marker = ((img.getAttribute('alt') || '') + ' ' + (img.getAttribute('aria-label') || '')).toLowerCase();
    if (marker.indexOf('profile picture') !== -1 ||
        marker.indexOf('profile photo') !== -1 ||
        marker.indexOf('profile image') !== -1 ||
        marker.indexOf('profilbild') !== -1) {
      return true;
    }
    const link = img.closest('a[href]');
    if (!link) return false;
    try {
      const path = new URL(link.getAttribute('href'), location.href).pathname.toLowerCase();
      if (/^\/(p|reel|reels|tv|explore|stories)\//.test(path)) return false;
      // Single-segment paths such as /username/ are profile links.
      return path.split('/').filter(Boolean).length === 1;
    } catch (e) {
      return false;
    }
  };
  const selectRoot = () => {
    let candidates = Array.from(document.querySelectorAll('article'));
    if (!candidates.length) candidates = Array.from(document.querySelectorAll('main'));
    if (!candidates.length) return document;
    let bestRoot = candidates[0];
    let bestArea = -1;
    candidates.forEach((root) => {
      let area = 0;
      root.querySelectorAll('img').forEach((img) => {
        const w = img.naturalWidth || img.clientWidth || 0;
        const h = img.naturalHeight || img.clientHeight || 0;
        area = Math.max(area, w * h);
      });
      if (area > bestArea) { bestArea = area; bestRoot = root; }
    });
    return bestRoot;
  };
  // Only look inside the post's own container, not the whole page (suggestions, ads, sidebar).
  const root = selectRoot();
  const MIN_WIDTH = 360;
  const MIN_HEIGHT = 200;
  root.querySelectorAll('img').forEach((img) => {
    if (img.closest('header, nav, aside, footer')) return;
    if (isProfileThumbnail(img)) return;
    const w = img.naturalWidth || img.width || 0;
    const h = img.naturalHeight || img.height || 0;
    if (w < MIN_WIDTH || h < MIN_HEIGHT) return;
    const best = pickFromSrcset(img.getAttribute('srcset'));
    if (best) add(best);
    else add(img.currentSrc || img.src);
  });
  root.querySelectorAll('source[srcset]').forEach((s) => {
    const best = pickFromSrcset(s.getAttribute('srcset'));
    if (best) add(best);
  });
  const hasVideo = root.querySelectorAll('video').length > 0;
  const isInstagramPage = /(^|\.)instagram\.com$/i.test(location.hostname);
  // Instagram's og:image on reels/video posts is just the video poster; image posts
  // already expose their real <img> elements inside the post container.
  if (!hasVideo && !isInstagramPage) {
    document.querySelectorAll('meta[property="og:image"], meta[name="twitter:image"]').forEach((m) => {
      if (m.content) add(m.content);
    });
  }
  root.querySelectorAll('a[href]').forEach((a) => {
    if (a.closest('header, nav, aside, footer')) return;
    try {
      const u = new URL(a.getAttribute('href'), location.href);
      const path = u.pathname.toLowerCase();
      if (['.jpg', '.jpeg', '.png', '.webp', '.gif', '.heic'].some((ext) => path.endsWith(ext))) {
        add(u.href);
      }
    } catch (e) {}
  });
  return JSON.stringify(out);
})()
"""

private const val VIDEO_EXTRACTION_JS = """
(function() {
  const out = [];
  const isVideoUrl = (u) => {
    if (!/^https?:\/\//i.test(u)) return false;
    const clean = u.split('#')[0].split('?')[0].toLowerCase();
    return clean.endsWith('.mp4') || clean.endsWith('.m4v') ||
      clean.endsWith('.webm') || clean.endsWith('.mov');
  };
  const add = (u) => {
    if (!u || typeof u !== 'string') return;
    u = u.trim();
    if (!u || u.startsWith('data:') || u.startsWith('blob:')) return;
    if (u.startsWith('//')) u = 'https:' + u;
    if (!isVideoUrl(u)) return;
    out.push(u);
  };
  const selectRoot = () => {
    let candidates = Array.from(document.querySelectorAll('article'));
    if (!candidates.length) candidates = Array.from(document.querySelectorAll('main'));
    if (!candidates.length) return document;
    let bestRoot = candidates[0];
    let bestArea = -1;
    candidates.forEach((root) => {
      let area = 0;
      root.querySelectorAll('video').forEach((v) => {
        const r = v.getBoundingClientRect();
        const w = r.width || v.clientWidth || 0;
        const h = r.height || v.clientHeight || 0;
        area = Math.max(area, w * h);
      });
      if (area > bestArea) { bestArea = area; bestRoot = root; }
    });
    return bestRoot;
  };
  const root = selectRoot();
  root.querySelectorAll('video').forEach((v) => {
    add(v.currentSrc);
    add(v.src);
    const attrSrc = v.getAttribute('src');
    if (attrSrc) add(attrSrc);
    v.querySelectorAll('source[src]').forEach((s) => {
      add(s.src || s.getAttribute('src'));
    });
  });
  document.querySelectorAll('meta').forEach((m) => {
    const key = (m.getAttribute('property') || m.getAttribute('name') || '').toLowerCase();
    if (key === 'og:video' || key === 'og:video:secure_url' || key === 'twitter:player:stream') {
      if (m.content) add(m.content);
    }
  });
  return JSON.stringify({
    hasVideo: root.querySelectorAll('video').length > 0,
    videos: out
  });
})()
"""

@Composable
fun InAppBrowser(
    url: String,
    onExit: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val seenUrls = remember { ConcurrentHashMap.newKeySet<String>() }
    val images = remember { mutableStateListOf<String>() }
    val selected = remember { mutableStateOf<Set<String>>(emptySet()) }
    val seenVideos = remember { ConcurrentHashMap.newKeySet<String>() }
    val videos = remember { mutableStateListOf<String>() }
    val selectedVideos = remember { mutableStateOf<Set<String>>(emptySet()) }
    val webViewHolder = remember { arrayOfNulls<WebView>(1) }
    val interceptedUrls = remember { ConcurrentHashMap.newKeySet<String>() }
    val interceptedVideos = remember { ConcurrentHashMap.newKeySet<String>() }
    val domImagesFound = remember { AtomicBoolean(false) }
    var showImagesPanel by remember { mutableStateOf(false) }
    var selectedMediaTab by remember { mutableStateOf(MediaTab.IMAGES) }
    var status by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf(0) }
    var addressText by remember { mutableStateOf(url) }
    var currentPageUrl by remember { mutableStateOf(url) }
    var lastPostUrl by remember {
        mutableStateOf(if (isPostPageUrl(Uri.parse(url))) url else "")
    }
    var loginNextRewritten by remember { mutableStateOf(false) }
    var pageLoaderText by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }

    fun isLoginOrChallenge(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        return isInstagramLoginUrl(Uri.parse(value)) ||
            value.contains("challenge", ignoreCase = true)
    }

    fun trackPageUrl(value: String?) {
        if (value.isNullOrBlank()) return
        currentPageUrl = value
        addressText = value
        if (isPostPageUrl(Uri.parse(value))) {
            lastPostUrl = value
        }
        pageLoaderText = if (isLoginOrChallenge(value)) "Loading login page…" else null
    }

    fun maybeRewriteLoginUrl(view: WebView, target: Uri): Boolean {
        if (loginNextRewritten || !isInstagramLoginUrl(target)) return false
        if (lastPostUrl.isBlank() || !isPostPageUrl(Uri.parse(lastPostUrl))) return false
        val next = target.getQueryParameter("next")
        if (!next.isNullOrBlank() && next != "/") return false
        val fixed = target.buildUpon()
            .encodedQuery("next=${Uri.encode(lastPostUrl)}")
            .build()
            .toString()
        loginNextRewritten = true
        Log.d(TAG, "Login URL next adjusted to current post: $fixed")
        view.loadUrl(fixed)
        return true
    }

    fun updateNavState(view: WebView?) {
        canGoBack = view?.canGoBack() == true
        canGoForward = view?.canGoForward() == true
    }

    fun submitAddress() {
        val target = normalizePageUrl(addressText)
        if (target.isBlank()) return
        val view = webViewHolder[0]
        if (view != null && target == currentPageUrl) {
            view.loadUrl(target)
        } else {
            Log.d(TAG, "InAppBrowser: address submitted '$target'")
            onOpenUrl(target)
        }
    }

    BackHandler {
        val view = webViewHolder[0]
        if (view?.canGoBack() == true) {
            view.goBack()
        } else {
            onExit()
        }
    }

    val publishImages: (Collection<String>) -> Unit = remember {
        { candidates ->
            val added = candidates
                .mapNotNull { normalizeImageUrl(it) }
                .filter { seenUrls.add(canonicalMediaKey(it)) }
            if (added.isNotEmpty()) {
                Log.d(TAG, "publishImages: +${added.size} image(s) (${added.first()})")
                scope.launch {
                    images.addAll(added)
                    selected.value = selected.value + added
                }
            } else {
                Log.v(TAG, "publishImages: ${candidates.size} candidate(s), all duplicates/invalid")
            }
        }
    }

    val publishVideos: (Collection<String>) -> Unit = remember {
        { candidates ->
            val added = candidates
                .mapNotNull { normalizeVideoUrl(it) }
                .filter { seenVideos.add(canonicalMediaKey(it)) }
            if (added.isNotEmpty()) {
                Log.d(TAG, "publishVideos: +${added.size} video(s) (${added.first()})")
                scope.launch {
                    videos.addAll(added)
                    selectedVideos.value = selectedVideos.value + added
                }
            } else {
                Log.v(TAG, "publishVideos: ${candidates.size} candidate(s), all duplicates/invalid")
            }
        }
    }

    val extractImages: (WebView) -> Unit = remember {
        { view ->
            runCatching {
                view.evaluateJavascript(IMAGE_EXTRACTION_JS) { result ->
                    if (!result.isNullOrBlank() && result != "null") {
                        try {
                            val parsed = JSONTokener(result).nextValue()
                            val array = when (parsed) {
                                is JSONArray -> parsed
                                is String -> JSONArray(parsed)
                                else -> null
                            }
                            if (array != null) {
                                val found = (0 until array.length()).mapNotNull { index ->
                                    normalizeImageUrl(array.optString(index))
                                }
                                Log.d(TAG, "JS extraction: ${found.size} image candidate(s) on ${view.url}")
                                if (found.isNotEmpty()) {
                                    domImagesFound.set(true)
                                    publishImages(found)
                                }
                            } else {
                                Log.w(TAG, "JS extraction returned unexpected result: ${result.take(200)}")
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Could not parse extracted image list", e)
                        }
                    }
                }
            }
            Unit
        }
    }

    val extractVideos: (WebView) -> Unit = remember {
        { view ->
            runCatching {
                view.evaluateJavascript(VIDEO_EXTRACTION_JS) { result ->
                    if (!result.isNullOrBlank() && result != "null") {
                        try {
                            val parsed = JSONTokener(result).nextValue()
                            val rawJson = when (parsed) {
                                is String -> parsed
                                is JSONObject -> parsed.toString()
                                else -> null
                            }
                            val json = rawJson?.let { runCatching { JSONObject(it) }.getOrNull() }
                            if (json != null) {
                                val hasVideo = json.optBoolean("hasVideo", false)
                                val array = json.optJSONArray("videos")
                                val found = if (array != null) {
                                    (0 until array.length()).mapNotNull { index ->
                                        normalizeVideoUrl(array.optString(index))
                                    }
                                } else {
                                    emptyList()
                                }
                                Log.d(
                                    TAG,
                                    "JS video extraction: ${found.size} video candidate(s), " +
                                        "hasVideo=$hasVideo on ${view.url}"
                                )
                                if (found.isNotEmpty()) {
                                    publishVideos(found)
                                } else if (hasVideo && interceptedVideos.isNotEmpty()) {
                                    Log.d(
                                        TAG,
                                        "Video element uses blob/MSE; using " +
                                            "${interceptedVideos.size} intercepted video URL(s)"
                                    )
                                    publishVideos(interceptedVideos.toList())
                                }
                            } else {
                                Log.w(TAG, "JS video extraction returned unexpected result: ${result.take(200)}")
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Could not parse extracted video list", e)
                        }
                    }
                }
            }
            Unit
        }
    }

    val extractMedia: (WebView) -> Unit = remember {
        { view ->
            extractImages(view)
            extractVideos(view)
        }
    }

    val requestDownloads = rememberImageDownloader(
        pageUrl = normalizePageUrl(currentPageUrl),
        onStatus = { status = it }
    )

    val logPageDiagnostics = remember {
        { view: WebView, reason: String ->
            runCatching {
                view.evaluateJavascript(PAGE_DIAGNOSTICS_JS) { result ->
                    Log.d(TAG, "Page diagnostics [$reason]: $result")
                }
            }
            Unit
        }
    }

    fun checkLoginContent(view: WebView, attempt: Int) {
        runCatching {
            view.evaluateJavascript(PAGE_DIAGNOSTICS_JS) { result ->
                val raw = runCatching {
                    when (val parsed = JSONTokener(result).nextValue()) {
                        is String -> parsed
                        is JSONObject -> parsed.toString()
                        else -> null
                    }
                }.getOrNull()
                val json = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
                val textLength = json?.optInt("bodyTextLength", 0) ?: 0
                val inputs = json?.optInt("inputsFormsButtons", 0) ?: 0
                Log.d(TAG, "Page diagnostics [loginCheck#$attempt]: ${raw ?: result}")

                if (textLength > 0 || inputs > 0) {
                    pageLoaderText = null
                    return@evaluateJavascript
                }
                if (attempt < 6) {
                    scope.launch {
                        delay(if (attempt == 0) 800 else 1_500)
                        val current = webViewHolder[0]
                        if (current != null && isLoginOrChallenge(current.url)) {
                            checkLoginContent(current, attempt + 1)
                        }
                    }
                } else {
                    pageLoaderText = null
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewHolder[0]?.let { view ->
                runCatching {
                    view.stopLoading()
                    view.destroy()
                }
            }
            webViewHolder[0] = null
            runCatching { CookieManager.getInstance().flush() }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Browser address bar + progress.
        Surface(tonalElevation = 2.dp) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onExit) {
                        Text("Home")
                    }
                    TextField(
                        value = addressText,
                        onValueChange = { addressText = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = RoundedCornerShape(20.dp),
                        placeholder = { Text("Paste link") },
                        trailingIcon = {
                            if (addressText.isNotEmpty()) {
                                Text(
                                    text = "✕",
                                    modifier = Modifier
                                        .clickable { addressText = "" }
                                        .padding(8.dp)
                                )
                            }
                        }
                    )
                    TextButton(onClick = { submitAddress() }) {
                        Text("Go")
                    }
                }
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Web page area.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        // Compose's AndroidView defaults to WRAP_CONTENT LayoutParams.
                        // With WRAP_CONTENT, this WebView evaluates CSS vh/dvh units as 0px,
                        // which collapses height:100% pages (e.g. the Instagram login page).
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        tag = url
                        webViewHolder[0] = this
                        settings.userAgentString = chromeLikeUserAgent(ctx)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadsImagesAutomatically = true
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        // Without this + onCreateWindow below, login buttons that use
                        // target="_blank" / window.open silently do nothing.
                        settings.setSupportMultipleWindows(true)
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        Log.d(TAG, "WebView created UA=${settings.userAgentString}")

                        webChromeClient = object : WebChromeClient() {
                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?
                            ): Boolean {
                                val main = view ?: return false
                                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                Log.d(
                                    TAG,
                                    "WebView requested new window (dialog=$isDialog, " +
                                        "userGesture=$isUserGesture); routing to main browser"
                                )
                                // Popup windows (login buttons often use target=_blank) are routed
                                // back into the main browser so the user sees the page.
                                val popup = WebView(main.context).apply {
                                    settings.userAgentString = chromeLikeUserAgent(context)
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.javaScriptCanOpenWindowsAutomatically = true
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            popupView: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val target = request?.url?.toString()
                                            if (target != null && (
                                                    target.startsWith("http://", ignoreCase = true) ||
                                                        target.startsWith("https://", ignoreCase = true)
                                                    )
                                            ) {
                                                Log.d(TAG, "Popup URL opened in main browser: $target")
                                                main.post {
                                                    main.loadUrl(target)
                                                    runCatching { popupView?.destroy() }
                                                }
                                                return true
                                            }
                                            return false
                                        }
                                    }
                                }
                                transport.webView = popup
                                resultMsg.sendToTarget()
                                return true
                            }

                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }

                            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                Log.d(
                                    TAG,
                                    "JS console: ${consoleMessage?.message()} " +
                                        "(${consoleMessage?.sourceId()}:${consoleMessage?.lineNumber()})"
                                )
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val target = request?.url ?: return false
                                val scheme = target.scheme?.lowercase()
                                if (scheme == "http" || scheme == "https") {
                                    // If a "Log in" link would return to / after login, make it
                                    // return to the current post instead.
                                    if (view != null && maybeRewriteLoginUrl(view, target)) {
                                        return true
                                    }
                                    Log.d(TAG, "WebView navigating: $target")
                                    return false
                                }
                                // Some pages use intent:// links with a browser fallback URL. Load that
                                // fallback in the built-in browser instead of handing off to another app.
                                if (scheme == "intent") {
                                    try {
                                        val parsed = Intent.parseUri(target.toString(), Intent.URI_INTENT_SCHEME)
                                        val fallback = parsed.getStringExtra("browser_fallback_url")
                                        if (!fallback.isNullOrBlank() && view != null) {
                                            Log.d(TAG, "Intent link fallback opened in browser: $fallback")
                                            view.loadUrl(fallback)
                                            return true
                                        }
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Could not parse intent url: $target", e)
                                    }
                                }
                                // Never hand navigation over to the Instagram app (or other deep links).
                                Log.d(TAG, "Blocked non-web navigation: $target")
                                return true
                            }

                            override fun onPageStarted(
                                view: WebView?,
                                loadedUrl: String?,
                                favicon: Bitmap?
                            ) {
                                super.onPageStarted(view, loadedUrl, favicon)
                                Log.d(TAG, "WebView page started: $loadedUrl")
                                if (!loadedUrl.isNullOrBlank()) {
                                    if (view != null && maybeRewriteLoginUrl(view, Uri.parse(loadedUrl))) {
                                        return
                                    }
                                    trackPageUrl(loadedUrl)
                                }
                                progress = maxOf(progress, 10)
                                updateNavState(view)
                            }

                            override fun doUpdateVisitedHistory(
                                view: WebView?,
                                visitedUrl: String?,
                                isReload: Boolean
                            ) {
                                super.doUpdateVisitedHistory(view, visitedUrl, isReload)
                                Log.d(TAG, "WebView visited: $visitedUrl reload=$isReload")
                                if (!visitedUrl.isNullOrBlank()) {
                                    // Instagram can change to the login URL client-side, which
                                    // bypasses shouldOverrideUrlLoading; rewrite it here too.
                                    if (view != null && maybeRewriteLoginUrl(view, Uri.parse(visitedUrl))) {
                                        return
                                    }
                                    trackPageUrl(visitedUrl)
                                }
                                updateNavState(view)
                                if (view != null) {
                                    scope.launch {
                                        delay(1_500)
                                        extractMedia(view)
                                    }
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                Log.e(
                                    TAG,
                                    "WebView error on ${request?.url}: " +
                                        "${error?.errorCode} ${error?.description}"
                                )
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?
                            ) {
                                super.onReceivedHttpError(view, request, errorResponse)
                                Log.e(
                                    TAG,
                                    "WebView HTTP ${errorResponse?.statusCode} on ${request?.url}"
                                )
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val requestUrl = request?.url?.toString()
                                if (requestUrl != null && isLikelyVideoUrl(requestUrl)) {
                                    val normalizedVideo = normalizeVideoUrl(requestUrl)
                                    if (normalizedVideo != null && interceptedVideos.add(normalizedVideo)) {
                                        Log.d(TAG, "Intercepted video candidate: $normalizedVideo")
                                    }
                                } else if (requestUrl != null && isLikelyImageUrl(requestUrl)) {
                                    val normalized = normalizeImageUrl(requestUrl)
                                    if (normalized != null && interceptedUrls.add(normalized)) {
                                        Log.d(TAG, "Intercepted image candidate: $normalized")
                                    }
                                } else if (requestUrl != null && (
                                        requestUrl.contains("scontent", ignoreCase = true) ||
                                            requestUrl.contains("cdninstagram", ignoreCase = true) ||
                                            requestUrl.contains("fbcdn.net", ignoreCase = true)
                                        )
                                ) {
                                    Log.v(TAG, "Skipped filtered Instagram asset: $requestUrl")
                                }
                                // Return null so the WebView loads the resource normally.
                                return null
                            }

                            override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                super.onPageFinished(view, loadedUrl)
                                Log.d(TAG, "WebView onPageFinished: url=$loadedUrl title=${view?.title}")
                                runCatching { CookieManager.getInstance().flush() }
                                if (view == null) return
                                progress = 100
                                if (!loadedUrl.isNullOrBlank()) {
                                    trackPageUrl(loadedUrl)
                                }
                                updateNavState(view)
                                // Run once immediately, then again after JS/lazy images settle.
                                extractMedia(view)
                                logPageDiagnostics(view, "pageFinished")
                                if (isLoginOrChallenge(loadedUrl ?: view.url)) {
                                    // React-rendered login/challenge pages stay blank for a
                                    // moment after onPageFinished; keep a loader until visible.
                                    if (pageLoaderText == null) {
                                        pageLoaderText = "Loading login page…"
                                    }
                                    checkLoginContent(view, 0)
                                }
                                scope.launch {
                                    delay(1_500)
                                    extractMedia(view)
                                    delay(2_500)
                                    extractMedia(view)
                                    // Interception is only a fallback for non-Instagram pages where
                                    // DOM extraction found nothing. For Instagram the article-scoped
                                    // DOM scan is authoritative, so side-loaded ads/thumbnails stay out.
                                    if (!domImagesFound.get() && interceptedUrls.isNotEmpty()) {
                                        val fallback = interceptedUrls.filterNot { imageUrl ->
                                            val host = Uri.parse(imageUrl).host?.lowercase().orEmpty()
                                            isInstagramMediaHost(host)
                                        }
                                        if (fallback.isNotEmpty()) {
                                            Log.d(TAG, "DOM scan empty; publishing ${fallback.size} intercepted non-Instagram image(s)")
                                            publishImages(fallback)
                                        }
                                    }
                                }
                            }
                        }

                        loadUrl(url)
                        Log.d(TAG, "InAppBrowser loadUrl: $url")
                    }
                },
                update = { view ->
                    // Only load again if the requested page URL actually changed.
                    if (view.tag != url) {
                        view.tag = url
                        view.loadUrl(url)
                    }
                }
            )

            val loaderText = pageLoaderText
            if (loaderText != null) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Text(
                            text = loaderText,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                }
            }
        }

        // Media picker / download panel (separate from the page, not an overlay).
        if (showImagesPanel) {
            Surface(tonalElevation = 3.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (images.isNotEmpty() || selectedMediaTab == MediaTab.IMAGES) {
                            MediaTabChip(
                                label = "Images (${images.size})",
                                selected = selectedMediaTab == MediaTab.IMAGES,
                                onClick = { selectedMediaTab = MediaTab.IMAGES }
                            )
                        }
                        if (videos.isNotEmpty() || selectedMediaTab == MediaTab.VIDEOS) {
                            MediaTabChip(
                                label = "Videos (${videos.size})",
                                selected = selectedMediaTab == MediaTab.VIDEOS,
                                onClick = { selectedMediaTab = MediaTab.VIDEOS }
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = { webViewHolder[0]?.let { extractMedia(it) } }
                        ) {
                            Text("Scan")
                        }
                        TextButton(onClick = { showImagesPanel = false }) {
                            Text("Hide")
                        }
                    }

                    if (status.isNotBlank()) {
                        Text(
                            text = status,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }

                    if (selectedMediaTab == MediaTab.IMAGES) {
                        if (images.isEmpty()) {
                            Text(
                                text = "No images found yet. Log in or open a post, then tap Scan. " +
                                    "Thumbnails, ads and profile pictures are filtered out."
                            )
                        } else {
                            val selectedList = images.filter { it in selected.value }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { requestDownloads(selectedList) },
                                    enabled = selectedList.isNotEmpty()
                                ) {
                                    Text("Download images (${selectedList.size})")
                                }
                                TextButton(
                                    onClick = {
                                        selected.value = if (selectedList.size == images.size) {
                                            emptySet()
                                        } else {
                                            images.toSet()
                                        }
                                    }
                                ) {
                                    Text(if (selectedList.size == images.size) "Select none" else "Select all")
                                }
                            }

                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 230.dp)
                            ) {
                                items(images, key = { it }) { imageUrl ->
                                    val checked = imageUrl in selected.value
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selected.value = if (checked) {
                                                    selected.value - imageUrl
                                                } else {
                                                    selected.value + imageUrl
                                                }
                                            }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { isChecked ->
                                                selected.value = if (isChecked) {
                                                    selected.value + imageUrl
                                                } else {
                                                    selected.value - imageUrl
                                                }
                                            }
                                        )
                                        RemoteThumbnail(
                                            url = imageUrl,
                                            pageUrl = currentPageUrl,
                                            modifier = Modifier.size(84.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = mediaFileName(imageUrl),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            Text(
                                                text = "Image",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        if (videos.isEmpty()) {
                            Text(
                                text = "No videos found yet. Open a reel or video post, then tap Scan."
                            )
                        } else {
                            val selectedVideoList = videos.filter { it in selectedVideos.value }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { requestDownloads(selectedVideoList) },
                                    enabled = selectedVideoList.isNotEmpty()
                                ) {
                                    Text("Download videos (${selectedVideoList.size})")
                                }
                                TextButton(
                                    onClick = {
                                        selectedVideos.value = if (selectedVideoList.size == videos.size) {
                                            emptySet()
                                        } else {
                                            videos.toSet()
                                        }
                                    }
                                ) {
                                    Text(if (selectedVideoList.size == videos.size) "Select none" else "Select all")
                                }
                            }

                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 230.dp)
                            ) {
                                items(videos, key = { it }) { videoUrl ->
                                    val checked = videoUrl in selectedVideos.value
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedVideos.value = if (checked) {
                                                    selectedVideos.value - videoUrl
                                                } else {
                                                    selectedVideos.value + videoUrl
                                                }
                                            }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { isChecked ->
                                                selectedVideos.value = if (isChecked) {
                                                    selectedVideos.value + videoUrl
                                                } else {
                                                    selectedVideos.value - videoUrl
                                                }
                                            }
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(84.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "▶",
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = mediaFileName(videoUrl),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            Text(
                                                text = "Video",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Dedicated browser toolbar.
        Surface(tonalElevation = 4.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { webViewHolder[0]?.let { if (it.canGoBack()) it.goBack() } },
                    enabled = canGoBack
                ) {
                    Text("Back")
                }
                TextButton(
                    onClick = { webViewHolder[0]?.let { if (it.canGoForward()) it.goForward() } },
                    enabled = canGoForward
                ) {
                    Text("Forward")
                }
                TextButton(
                    onClick = { webViewHolder[0]?.reload() }
                ) {
                    Text("Reload")
                }
                TextButton(
                    onClick = {
                        if (!showImagesPanel) {
                            selectedMediaTab = if (images.isEmpty() && videos.isNotEmpty()) {
                                MediaTab.VIDEOS
                            } else {
                                MediaTab.IMAGES
                            }
                            showImagesPanel = true
                        } else {
                            showImagesPanel = false
                        }
                    }
                ) {
                    val label = when {
                        images.isNotEmpty() && videos.isNotEmpty() ->
                            "Media (${images.size + videos.size})"
                        videos.isNotEmpty() -> "Videos (${videos.size})"
                        images.isNotEmpty() -> "Images (${images.size})"
                        else -> "Media"
                    }
                    Text(label)
                }
            }
        }
    }
}

@Composable
private fun MediaTabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(end = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
fun DownloadScreen(initialUrl: String, onExit: () -> Unit = {}) {
    val context = LocalContext.current
    var url by remember { mutableStateOf(initialUrl) }
    var status by remember { mutableStateOf("") }
    val requestDownloads = rememberImageDownloader(
        pageUrl = normalizePageUrl(url),
        onStatus = { status = it }
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        TextField(
            value = url,
            onValueChange = { url = it },
            placeholder = { Text("Enter a file url") },
            shape = RoundedCornerShape(16.dp)
        )
        Button(
            onClick = {
                Log.d(TAG, "DownloadScreen: download clicked for '$url'")
                requestDownloads(listOf(normalizePageUrl(url)))
            }
        ) {
            Text("Download")
        }
        if (status.isNotBlank()) {
            Text(text = status, modifier = Modifier.padding(top = 8.dp))
        }
        TextButton(onClick = onExit) {
            Text("Back")
        }
    }
}
