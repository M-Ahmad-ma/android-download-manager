package com.example.myapplication

import android.Manifest
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.util.Log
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import org.json.JSONTokener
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

private val CHROME_PACKAGES = listOf(
    "com.android.chrome",
    "com.chrome.beta",
    "com.chrome.dev",
    "com.chrome.canary"
)

/**
 * Opens a link in a real browser (Chrome preferred) using Chrome Custom Tabs.
 * The package is set explicitly because otherwise Android may hand the URL to an
 * installed social app (e.g. Instagram), which opens its own in-app browser instead.
 */
fun openInChrome(context: Context, rawUrl: String) {
    val uri = Uri.parse(normalizePageUrl(rawUrl))
    val pm = context.packageManager
    val browseIntent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)

    val targetPackage = CHROME_PACKAGES.firstOrNull { pkg ->
        pm.resolveActivity(
            Intent(browseIntent).setPackage(pkg),
            PackageManager.MATCH_DEFAULT_ONLY
        ) != null
    } ?: runCatching { CustomTabsClient.getPackageName(context, null) }.getOrNull()

    Log.i(TAG, "openInChrome: url=$uri targetPackage=$targetPackage")

    val customTabIntent = CustomTabsIntent.Builder()
        .setShowTitle(true)
        .setShareState(CustomTabsIntent.SHARE_STATE_ON)
        .build()

    val intent = customTabIntent.intent.apply {
        data = uri
        addCategory(Intent.CATEGORY_BROWSABLE)
        if (targetPackage != null) {
            setPackage(targetPackage)
        }
    }

    try {
        if (targetPackage == null) {
            val fallback = Intent(browseIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(Intent.createChooser(fallback, "Open link with"))
        } else {
            context.startActivity(intent)
        }
    } catch (e: ActivityNotFoundException) {
        Log.e(TAG, "openInChrome: no activity for $uri", e)
        val fallback = Intent(browseIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(Intent.createChooser(fallback, "Open link with")) }
    }
}

/**
 * WebView's default UA contains "; wv" and "Version/4.0", which makes some sites
 * (including Instagram) show a restricted/login-blocked page. Stripping those tokens
 * makes the embedded browser present itself like Chrome.
 */
fun chromeLikeUserAgent(context: Context): String {
    return WebSettings.getDefaultUserAgent(context)
        .replace("; wv", "")
        .replace(" Version/4.0", "")
}


fun normalizePageUrl(urlString: String): String {
    val trimmed = urlString.trim()
    return if (
        trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) trimmed else "https://$trimmed"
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

@Composable
fun ParseUrl(initialUrl: String = "") {
    var url by remember { mutableStateOf(initialUrl) }
    var isHtml by remember { mutableStateOf<Boolean?>(null) }

    // Handles links sent from other apps via the Android share sheet.
    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotBlank() && initialUrl != url) {
            url = initialUrl
        }
    }

    LaunchedEffect(url) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) {
            isHtml = null
            return@LaunchedEffect
        }
        delay(500)
        val result = isHtmlUrl(trimmed)
        Log.i(TAG, "ParseUrl: '$trimmed' -> isHtml=$result, showing ${if (result) "SimpleWebView" else "DownloadScreen"}")
        isHtml = result
    }

    when (isHtml) {
        true -> SimpleWebView(url = normalizePageUrl(url))
        false -> DownloadScreen(initialUrl = normalizePageUrl(url))
        else -> Box(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            TextField(
                value = url,
                onValueChange = { url = it },
                placeholder = { Text("Enter a url") },
                modifier = Modifier.fillMaxWidth()
            )
        }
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

fun buildImageFileName(imageUrl: String, index: Int): String {
    val path = Uri.parse(imageUrl).path ?: ""
    val raw = path.substringAfterLast('/', "")
    val extension = raw.substringAfterLast('.', "").lowercase()
        .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "bmp") } ?: "jpg"
    val base = raw.substringBeforeLast('.', "").takeIf { it.isNotBlank() } ?: "image"
    val safeBase = base.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        .take(40)
        .ifBlank { "image" }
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
    Log.d(TAG, "enqueueImageDownload: file=$fileName imageUrl=$imageUrl referer=$pageUrl")
    val request = DownloadManager.Request(Uri.parse(imageUrl)).apply {
        setTitle(fileName)
        setDescription("Downloading image")
        setNotificationVisibility(
            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
        )
        setAllowedNetworkTypes(
            DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE
        )
        setAllowedOverRoaming(true)
        setDestinationInExternalPublicDir(
            Environment.DIRECTORY_PICTURES,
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
 * Returns a function that downloads the given image URLs into Pictures/MyApplication,
 * requesting the legacy storage permission on Android 9 and below when needed.
 */
@Composable
fun rememberImageDownloader(pageUrl: String, onStatus: (String) -> Unit): (List<String>) -> Unit {
    val context = LocalContext.current
    val userAgent = remember { chromeLikeUserAgent(context) }
    val trackedIds = remember { Collections.synchronizedSet(mutableSetOf<Long>()) }
    val pendingDownloads = remember { mutableStateOf<List<String>?>(null) }
    val currentOnStatus by rememberUpdatedState(onStatus)
    val currentPageUrl by rememberUpdatedState(pageUrl)

    val receiver = remember {
        object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) ?: -1L
                if (id == -1L || !trackedIds.remove(id)) return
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
                    if (successful) "Image saved to Pictures/MyApplication" else "Download failed"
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
                val id = enqueueImageDownload(
                    context = context,
                    imageUrl = imageUrl,
                    pageUrl = currentPageUrl,
                    userAgent = userAgent,
                    index = index
                )
                trackedIds.add(id)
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
            currentOnStatus("Storage permission is required to save images")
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

private const val IMAGE_EXTRACTION_JS = """
(function() {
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
    add(img.currentSrc || img.src);
    const best = pickFromSrcset(img.getAttribute('srcset'));
    if (best) add(best);
  });
  root.querySelectorAll('source[srcset]').forEach((s) => {
    const best = pickFromSrcset(s.getAttribute('srcset'));
    if (best) add(best);
  });
  document.querySelectorAll('meta[property="og:image"], meta[name="twitter:image"]').forEach((m) => {
    if (m.content) add(m.content);
  });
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

@Composable
fun SimpleWebView(url: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val seenUrls = remember { ConcurrentHashMap.newKeySet<String>() }
    val images = remember { mutableStateListOf<String>() }
    val selected = remember { mutableStateOf<Set<String>>(emptySet()) }
    val webViewHolder = remember { arrayOfNulls<WebView>(1) }
    var expanded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val interceptedUrls = remember { ConcurrentHashMap.newKeySet<String>() }
    val domImagesFound = remember { AtomicBoolean(false) }

    val publishImages: (Collection<String>) -> Unit = remember {
        { candidates ->
            val added = candidates
                .mapNotNull { normalizeImageUrl(it) }
                .filter { seenUrls.add(it) }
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

    val requestDownloads = rememberImageDownloader(
        pageUrl = normalizePageUrl(url),
        onStatus = { status = it }
    )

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

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    tag = url
                    webViewHolder[0] = this
                    settings.userAgentString = chromeLikeUserAgent(ctx)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    Log.d(TAG, "WebView created UA=${settings.userAgentString}")
                    webChromeClient = object : WebChromeClient() {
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
                            val scheme = request?.url?.scheme?.lowercase()
                            if (scheme == "http" || scheme == "https") return false
                            // Never hand navigation over to the Instagram app (or other deep links).
                            Log.d(TAG, "Blocked non-web navigation: ${request?.url}")
                            return true
                        }

                        override fun doUpdateVisitedHistory(
                            view: WebView?,
                            url: String?,
                            isReload: Boolean
                        ) {
                            super.doUpdateVisitedHistory(view, url, isReload)
                            Log.d(TAG, "WebView visited: $url reload=$isReload")
                            if (view != null) {
                                scope.launch {
                                    delay(1_500)
                                    extractImages(view)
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

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val requestUrl = request?.url?.toString()
                            if (requestUrl != null && isLikelyImageUrl(requestUrl)) {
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
                            if (view == null) return
                            // Run once immediately, then again after JS/lazy images settle.
                            extractImages(view)
                            scope.launch {
                                delay(1_500)
                                extractImages(view)
                                delay(2_500)
                                extractImages(view)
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
                    Log.d(TAG, "WebView loadUrl: $url")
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

        Card(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(12.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (images.isEmpty()) {
                            "Looking for images…"
                        } else {
                            "${images.size} image(s) found"
                        },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { webViewHolder[0]?.let { extractImages(it) } }
                    ) {
                        Text("Scan")
                    }
                    TextButton(
                        onClick = { openInChrome(context, webViewHolder[0]?.url ?: url) }
                    ) {
                        Text("Chrome")
                    }
                    TextButton(
                        onClick = { expanded = !expanded },
                        enabled = images.isNotEmpty()
                    ) {
                        Text(if (expanded) "Hide" else "Show")
                    }
                }

                if (status.isNotBlank()) {
                    Text(
                        text = status,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }

                if (expanded && images.isNotEmpty()) {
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
                            Text("Download selected (${selectedList.size})")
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
                            .heightIn(max = 220.dp)
                    ) {
                        items(images, key = { it }) { imageUrl ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = imageUrl in selected.value,
                                    onCheckedChange = { checked ->
                                        selected.value = if (checked) {
                                            selected.value + imageUrl
                                        } else {
                                            selected.value - imageUrl
                                        }
                                    }
                                )
                                Text(
                                    text = imageUrl,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                } else {
                    Button(
                        onClick = { requestDownloads(images.toList()) },
                        enabled = images.isNotEmpty()
                    ) {
                        Text("Download all (${images.size})")
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadScreen(initialUrl: String) {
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
    }
}
