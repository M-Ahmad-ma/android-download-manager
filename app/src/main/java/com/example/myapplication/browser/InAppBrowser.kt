package com.example.myapplication.browser

import android.app.Dialog
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.util.Log
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.myapplication.ui.components.*
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme
import com.example.myapplication.download.mediaItemForUrl
import com.example.myapplication.download.rememberMediaDownloader
import com.example.myapplication.media.FACEBOOK_TARGET_EXTRACTION_JS
import com.example.myapplication.media.IMAGE_EXTRACTION_JS
import com.example.myapplication.media.PAGE_DIAGNOSTICS_JS
import com.example.myapplication.media.POST_OVERLAY_JS
import com.example.myapplication.media.VIDEO_EXTRACTION_JS
import com.example.myapplication.media.canonicalMediaKey
import com.example.myapplication.media.isLikelyImageUrl
import com.example.myapplication.media.isInstagramMediaHost
import com.example.myapplication.media.isLikelyVideoUrl
import com.example.myapplication.media.isStreamUrl
import com.example.myapplication.media.normalizeImageUrl
import com.example.myapplication.media.normalizeVideoUrl
import com.example.myapplication.resolver.MediaKind
import com.example.myapplication.resolver.ResolveResult
import com.example.myapplication.resolver.ResolvedMediaItem
import com.example.myapplication.resolver.ResolvedPost
import com.example.myapplication.resolver.SiteDetector
import com.example.myapplication.resolver.SiteResolverRegistry
import com.example.myapplication.resolver.SupportedSite
import com.example.myapplication.resolver.resolveFacebookEffectiveUrl
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.TAG
import com.example.myapplication.util.chromeLikeUserAgent
import com.example.myapplication.util.isInstagramLoginUrl
import com.example.myapplication.util.isPostPageUrl
import com.example.myapplication.util.normalizePageUrl
import com.example.myapplication.util.redactUrlForLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun InAppBrowser(
    url: String,
    onExit: () -> Unit,
    onOpenUrl: (String) -> Unit,
    targetSite: SupportedSite? = null,
    initialNotice: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val seenUrls = remember { ConcurrentHashMap.newKeySet<String>() }
    val images = remember { mutableStateListOf<String>() }
    val selected = remember { mutableStateOf<Set<String>>(emptySet()) }
    val seenVideos = remember { ConcurrentHashMap.newKeySet<String>() }
    val videos = remember { mutableStateListOf<String>() }
    val selectedVideos = remember { mutableStateOf<Set<String>>(emptySet()) }
    val webViewHolder = remember { arrayOfNulls<WebView>(1) }
    val popupDialogRef = remember { mutableStateOf<Dialog?>(null) }
    val popupWebViewRef = remember { mutableStateOf<WebView?>(null) }
    val interceptedUrls = remember { ConcurrentHashMap.newKeySet<String>() }
    val interceptedVideos = remember { ConcurrentHashMap.newKeySet<String>() }
    val domImagesFound = remember { AtomicBoolean(false) }
    val resolvingTarget = remember { AtomicBoolean(false) }
    var showImagesPanel by remember { mutableStateOf(false) }
    var selectedMediaTab by remember { mutableStateOf(MediaTab.IMAGES) }
    var status by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf(initialNotice) }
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
    var postMediaPanel by remember { mutableStateOf<PostMediaPanelState?>(null) }
    var postMediaSelectedUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    val postMediaRequestToken = remember { intArrayOf(0) }
    val postMediaBridgeHandler = remember { mutableStateOf<(String) -> Unit>({}) }
    val lastScrollScan = remember { longArrayOf(0L) }

    fun isLoginOrChallenge(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val lower = value.lowercase()
        return isInstagramLoginUrl(Uri.parse(value)) ||
            lower.contains("challenge") ||
            lower.contains("/login") ||
            lower.contains("checkpoint")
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
                .mapNotNull { normalizeVideoUrl(it, allowExtensionless = true) }
                .filter { seenVideos.add(canonicalMediaKey(it)) }
            if (added.isNotEmpty()) {
                val direct = added.filterNot { isStreamUrl(it) }
                Log.d(
                    TAG,
                    "publishVideos: +${added.size} video/stream(s), direct=${direct.size} " +
                        "(${added.first()})"
                )
                scope.launch {
                    videos.addAll(added)
                    selectedVideos.value = selectedVideos.value + direct
                }
            } else {
                Log.v(TAG, "publishVideos: ${candidates.size} candidate(s), all duplicates/invalid")
            }
        }
    }

    fun publishResolvedPost(post: ResolvedPost, reason: String) {
        val newImages = post.media
            .filter { it.kind == MediaKind.IMAGE }
            .map { it.url }
            .filter { seenUrls.add(canonicalMediaKey(it)) }
        val newVideos = post.media
            .filter { it.kind == MediaKind.VIDEO }
            .map { it.url }
            .filter { seenVideos.add(canonicalMediaKey(it)) }
        AppLog.i(
            "Browser",
            "Targeted resolver [$reason] for ${post.site.displayName}: " +
                "media=${post.media.size} newImages=${newImages.size} newVideos=${newVideos.size} " +
                "title=\"${post.title}\""
        )
        if (newImages.isNotEmpty()) {
            scope.launch {
                images.addAll(newImages)
                selected.value = selected.value + newImages
            }
        }
        if (newVideos.isNotEmpty()) {
            val directVideos = newVideos.filterNot { isStreamUrl(it) }
            scope.launch {
                videos.addAll(newVideos)
                // Default to the best single video format to avoid downloading duplicates.
                directVideos.firstOrNull()?.let { best ->
                    selectedVideos.value = selectedVideos.value + best
                }
            }
        }
        status = when {
            post.media.isEmpty() -> "No media found for this post"
            newImages.isEmpty() && newVideos.isEmpty() -> "Media already listed"
            else -> "Resolved ${post.media.size} item(s): ${post.title.take(60)}"
        }
    }

    fun extractTargetedDomMedia(view: WebView, site: SupportedSite, reason: String) {
        if (site != SupportedSite.FACEBOOK) return
        runCatching {
            view.evaluateJavascript(FACEBOOK_TARGET_EXTRACTION_JS) { result ->
                if (result.isNullOrBlank() || result == "null") return@evaluateJavascript
                try {
                    val parsed = JSONTokener(result).nextValue()
                    val rawJson = when (parsed) {
                        is String -> parsed
                        is JSONObject -> parsed.toString()
                        else -> null
                    }
                    val json = rawJson?.let { runCatching { JSONObject(it) }.getOrNull() }
                        ?: return@evaluateJavascript
                    val videoArray = json.optJSONArray("videos")
                    val imageArray = json.optJSONArray("images")
                    val foundVideos = if (videoArray != null) {
                        (0 until videoArray.length()).mapNotNull { i ->
                            normalizeVideoUrl(videoArray.optString(i), allowExtensionless = true)
                        }
                    } else emptyList()
                    val foundImages = if (imageArray != null) {
                        (0 until imageArray.length()).mapNotNull { i ->
                            normalizeImageUrl(imageArray.optString(i))
                        }
                    } else emptyList()
                    AppLog.i(
                        "Browser",
                        "Targeted DOM extraction [$reason] site=${site.displayName}: " +
                            "rawVideos=${videoArray?.length() ?: 0} rawImages=${imageArray?.length() ?: 0} " +
                            "normalizedVideos=${foundVideos.size} normalizedImages=${foundImages.size}"
                    )
                    if (foundVideos.isNotEmpty()) {
                        publishVideos(foundVideos)
                        status = "Resolved ${foundVideos.size} video(s) from the page"
                    } else if (foundImages.isNotEmpty()) {
                        publishImages(foundImages)
                        status = "Resolved ${foundImages.size} image(s) from the page"
                    }
                } catch (e: Exception) {
                    AppLog.w("Browser", "Could not parse targeted DOM extraction result", e)
                }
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
                                        normalizeVideoUrl(array.optString(index), allowExtensionless = true)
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

    fun resolveTargetInBrowser(view: WebView, reason: String) {
        val site = targetSite ?: return
        if (!resolvingTarget.compareAndSet(false, true)) {
            AppLog.v(TAG, "[Browser] Target resolve already running; skipping trigger=$reason")
            return
        }
        val rawPageUrl = view.url ?: currentPageUrl
        val pageUrl = if (site == SupportedSite.FACEBOOK) {
            resolveFacebookEffectiveUrl(rawPageUrl)
        } else {
            rawPageUrl
        }
        AppLog.i(
            "Browser",
            "Targeted resolve trigger=$reason site=${site.displayName} " +
                "rawPage=${redactUrlForLog(rawPageUrl)} effective=${redactUrlForLog(pageUrl)}"
        )
        scope.launch {
            try {
                when (val result = SiteResolverRegistry.resolve(context, pageUrl)) {
                    is ResolveResult.Success -> publishResolvedPost(result.post, reason)
                    is ResolveResult.NeedsLogin -> {
                        status = "Login required to access this ${site.displayName} post"
                        AppLog.w("Browser", "Targeted resolve needs login: ${result.reason}")
                        if (!isLoginOrChallenge(rawPageUrl)) {
                            extractTargetedDomMedia(view, site, reason)
                        }
                    }
                    is ResolveResult.Failed -> {
                        status = "Could not resolve this post: ${result.reason}"
                        AppLog.w("Browser", "Targeted resolve failed: ${result.reason}")
                        if (!isLoginOrChallenge(rawPageUrl)) {
                            extractTargetedDomMedia(view, site, reason)
                        }
                    }
                }
            } finally {
                resolvingTarget.set(false)
            }
        }
    }

    fun scanPage(view: WebView, reason: String) {
        if (targetSite == SupportedSite.INSTAGRAM) {
            AppLog.i("Browser", "Generic Instagram-scoped scan trigger=$reason")
            extractMedia(view)
        } else if (targetSite != null) {
            resolveTargetInBrowser(view, reason)
        } else {
            AppLog.d("Browser", "Generic media scan trigger=$reason")
            extractMedia(view)
        }
    }

    val requestDownloads = rememberMediaDownloader(
        pageUrl = normalizePageUrl(currentPageUrl),
        onStatus = { status = it }
    )

    postMediaBridgeHandler.value = { raw ->
        val parsed = runCatching { JSONObject(raw) }.getOrNull()
        if (parsed != null) {
            val postUrl = parsed.optString("postUrl").trim().takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
            val payloadPageUrl = parsed.optString("pageUrl").trim()
                .ifBlank { currentPageUrl }
            val domImages = jsonStringList(parsed.optJSONArray("images"))
            val domVideos = jsonStringList(parsed.optJSONArray("videos"))
            val requestToken = ++postMediaRequestToken[0]
            showImagesPanel = false
            status = ""
            postMediaSelectedUrls = emptySet()
            postMediaPanel = PostMediaPanelState(loading = true)
            AppLog.i(
                "Browser",
                "Post overlay tapped page=${redactUrlForLog(payloadPageUrl)} " +
                    "post=${redactUrlForLog(postUrl ?: "")} domImages=${domImages.size} domVideos=${domVideos.size}"
            )
            scope.launch {
                val site = postUrl?.let { SiteDetector.detect(it) }
                val resolvedMedia = if (postUrl != null && site != null) {
                    when (val result = withContext(Dispatchers.IO) {
                        SiteResolverRegistry.resolve(context, postUrl)
                    }) {
                        is ResolveResult.Success -> result.post.media
                        else -> emptyList()
                    }
                } else {
                    emptyList()
                }
                if (requestToken != postMediaRequestToken[0]) return@launch
                val media = if (resolvedMedia.isNotEmpty()) {
                    resolvedMedia
                } else {
                    buildPostMediaFromDom(domImages, domVideos, payloadPageUrl)
                }
                postMediaSelectedUrls = buildSet {
                    val selectedYtDlpSources = mutableSetOf<String>()
                    media.forEach { item ->
                        val spec = item.ytDlpSpec
                        if (spec == null) {
                            add(postMediaSelectionKey(item))
                        } else if (selectedYtDlpSources.add(spec.sourceUrl)) {
                            add(postMediaSelectionKey(item))
                        }
                    }
                }
                postMediaPanel = PostMediaPanelState(
                    loading = false,
                    media = media,
                    error = if (media.isEmpty()) "No downloadable media found for this post" else null
                )
            }
        }
    }

    val injectPostOverlay: (WebView) -> Unit = remember {
        { view ->
            runCatching {
                view.evaluateJavascript(POST_OVERLAY_JS) { result ->
                    AppLog.d(TAG, "Post overlay injection result: $result")
                }
            }
        }
    }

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
            popupWebViewRef.value?.let { popup ->
                runCatching {
                    popup.stopLoading()
                    popup.destroy()
                }
            }
            popupWebViewRef.value = null
            popupDialogRef.value?.let { dialog ->
                runCatching { dialog.dismiss() }
            }
            popupDialogRef.value = null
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

    val colors = AppTheme.colors
    Column(modifier = modifier.fillMaxSize().background(colors.background)) {
        // Minimal browser address bar + progress.
        Surface(
            color = colors.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconActionButton(
                        icon = AppIcon.Home,
                        contentDescription = "Back to home",
                        onClick = onExit,
                        showBorder = false,
                        containerColor = colors.surfaceSecondary,
                        tint = colors.textPrimary
                    )
                    Spacer(Modifier.width(AppSpacing.xs))
                    PostSaverTextField(
                        value = addressText,
                        onValueChange = { addressText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = "Paste a link",
                        trailingContent = {
                            if (addressText.isNotEmpty()) {
                                SmallIconButton(
                                    icon = AppIcon.Close,
                                    contentDescription = "Clear address",
                                    onClick = { addressText = "" },
                                    backgroundColor = colors.surfaceSecondary
                                )
                            }
                        },
                        singleLine = true,
                        minHeight = 48.dp,
                        textStyle = AppTheme.typography.bodyMedium,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(onGo = { submitAddress() })
                    )
                    Spacer(Modifier.width(AppSpacing.xs))
                    IconActionButton(
                        icon = AppIcon.ArrowForward,
                        contentDescription = "Go to address",
                        onClick = { submitAddress() },
                        showBorder = false,
                        containerColor = colors.primaryContainer,
                        tint = colors.primaryDark
                    )
                }
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = colors.primary,
                        trackColor = colors.primaryContainer
                    )
                }
                val noticeText = notice
                if (!noticeText.isNullOrBlank()) {
                    StatusBanner(
                        message = noticeText,
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 8.dp),
                        tone = StatusTone.PRIMARY,
                        icon = AppIcon.Link,
                        onDismiss = { notice = null }
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.border)
                )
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
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun onPostMedia(json: String) {
                                post { postMediaBridgeHandler.value(json) }
                            }
                        }, "GrabbitBridge")
                        settings.userAgentString = chromeLikeUserAgent(ctx)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadsImagesAutomatically = true
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.mediaPlaybackRequiresUserGesture = false
                        // Without this + onCreateWindow below, login buttons that use
                        // target="_blank" / window.open silently do nothing.
                        settings.setSupportMultipleWindows(true)
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        Log.d(TAG, "WebView created UA=${settings.userAgentString}")

                        // New media loads lazily while scrolling on many sites; rescan (throttled).
                        setOnScrollChangeListener { _, _, _, _, _ ->
                            val now = System.currentTimeMillis()
                            if (now - lastScrollScan[0] > 1500) {
                                lastScrollScan[0] = now
                                if (targetSite == null) {
                                    post { scanPage(this, "scroll") }
                                }
                            }
                        }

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
                                // Keep real popup WebViews alive in a visible dialog. Some login
                                // flows (for example X + Google Identity Services) require
                                // window.opener/postMessage to complete inside the popup.
                                val popup = WebView(main.context)
                                val dialog = Dialog(main.context)
                                val closed = AtomicBoolean(false)
                                fun closePopup() {
                                    if (!closed.compareAndSet(false, true)) return
                                    if (popupDialogRef.value === dialog) popupDialogRef.value = null
                                    if (popupWebViewRef.value === popup) popupWebViewRef.value = null
                                    runCatching { popup.stopLoading() }
                                    runCatching { popup.destroy() }
                                    runCatching { dialog.dismiss() }
                                }
                                popup.apply {
                                    settings.userAgentString = chromeLikeUserAgent(context)
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.javaScriptCanOpenWindowsAutomatically = true
                                    settings.useWideViewPort = true
                                    settings.loadWithOverviewMode = true
                                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    settings.setSupportMultipleWindows(true)
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    setBackgroundColor(android.graphics.Color.WHITE)
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onCloseWindow(window: WebView?) {
                                            Log.d(TAG, "Popup requested window.close()")
                                            closePopup()
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            popupView: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val scheme = request?.url?.scheme?.lowercase()
                                            if (scheme == "http" || scheme == "https") {
                                                Log.d(TAG, "Popup navigating: ${request?.url}")
                                                return false
                                            }
                                            Log.d(TAG, "Popup blocked non-web navigation: ${request?.url}")
                                            return true
                                        }

                                        override fun onPageFinished(
                                            popupView: WebView?,
                                            loadedUrl: String?
                                        ) {
                                            super.onPageFinished(popupView, loadedUrl)
                                            Log.d(TAG, "Popup page finished: $loadedUrl")
                                            runCatching { CookieManager.getInstance().flush() }
                                        }
                                    }
                                }
                                dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
                                dialog.setContentView(
                                    popup,
                                    ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                )
                                dialog.setCancelable(true)
                                dialog.setCanceledOnTouchOutside(false)
                                dialog.setOnCancelListener { closePopup() }
                                dialog.setOnDismissListener {
                                    if (!closed.get()) closePopup()
                                }
                                popupDialogRef.value = dialog
                                popupWebViewRef.value = popup
                                runCatching {
                                    dialog.show()
                                    dialog.window?.setLayout(
                                        WindowManager.LayoutParams.MATCH_PARENT,
                                        WindowManager.LayoutParams.MATCH_PARENT
                                    )
                                    dialog.window?.setSoftInputMode(
                                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                                    )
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
                                AppLog.i(
                                    "Browser",
                                    "Page started url=${redactUrlForLog(loadedUrl)} " +
                                        "targetSite=${targetSite?.displayName ?: "generic"}"
                                )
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
                                if (view != null && targetSite == null) {
                                    scope.launch {
                                        delay(1_500)
                                        scanPage(view, "history")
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
                                if (request?.isForMainFrame == true) {
                                    AppLog.e(
                                        "Browser",
                                        "Main-frame error on ${redactUrlForLog(request.url?.toString())}: " +
                                            "${error?.errorCode} ${error?.description}"
                                    )
                                }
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
                                if (request?.isForMainFrame == true) {
                                    AppLog.e(
                                        "Browser",
                                        "Main-frame HTTP ${errorResponse?.statusCode} on " +
                                            redactUrlForLog(request.url?.toString())
                                    )
                                }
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
                                        AppLog.d(
                                            "Browser",
                                            "Intercepted video candidate host=${Uri.parse(normalizedVideo).host} " +
                                                "path=${Uri.parse(normalizedVideo).path} " +
                                                "url=${redactUrlForLog(normalizedVideo)}"
                                        )
                                    }
                                } else if (requestUrl != null && isLikelyImageUrl(requestUrl)) {
                                    val normalized = normalizeImageUrl(requestUrl)
                                    if (normalized != null && interceptedUrls.add(normalized)) {
                                        Log.d(TAG, "Intercepted image candidate: $normalized")
                                        AppLog.d(
                                            "Browser",
                                            "Intercepted image candidate url=${redactUrlForLog(normalized)}"
                                        )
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
                                AppLog.i(
                                    "Browser",
                                    "Page finished url=${redactUrlForLog(loadedUrl ?: view?.url)} " +
                                        "title=\"${view?.title}\" targetSite=${targetSite?.displayName ?: "generic"}"
                                )
                                runCatching { CookieManager.getInstance().flush() }
                                if (view == null) return
                                progress = 100
                                if (!loadedUrl.isNullOrBlank()) {
                                    trackPageUrl(loadedUrl)
                                }
                                updateNavState(view)
                                injectPostOverlay(view)
                                if (targetSite != null) {
                                    // Targeted mode retries the site resolver using fresh WebView
                                    // cookies after login. Instagram posts are scanned with the
                                    // article-scoped generic extraction that already filters
                                    // profile pictures/thumbnails.
                                    scanPage(view, "pageFinished")
                                } else {
                                    // Run once immediately, then again after JS/lazy images settle.
                                    scanPage(view, "pageFinished")
                                }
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
                                    if (targetSite != null) {
                                        // Single delayed retry for late client-side URL changes.
                                        scanPage(view, "pageFinished+1.5s")
                                        return@launch
                                    }
                                    scanPage(view, "pageFinished+1.5s")
                                    repeat(3) {
                                        delay(2_500)
                                        scanPage(view, "delayedRescan")
                                    }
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
                                            AppLog.i(
                                                "Browser",
                                                "DOM scan empty; publishing ${fallback.size} intercepted " +
                                                    "non-Instagram image(s)"
                                            )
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
                        .background(colors.background.copy(alpha = 0.95f)),
                    contentAlignment = Alignment.Center
                ) {
                    LoadingState(
                        title = "Loading page",
                        message = loaderText,
                        platform = targetSite
                    )
                }
            }
        }

        postMediaPanel?.let { panel ->
            PostMediaPanel(
                state = panel,
                selectedKeys = postMediaSelectedUrls,
                status = status,
                pageUrl = normalizePageUrl(currentPageUrl),
                onSelectionChange = { postMediaSelectedUrls = it },
                onDownload = { items -> requestDownloads(items) },
                onClose = { postMediaPanel = null }
            )
        }

        if (showImagesPanel) {
            MediaPanel(
                images = images,
                videos = videos,
                selectedImages = selected.value,
                selectedVideos = selectedVideos.value,
                selectedTab = selectedMediaTab,
                status = status,
                pageUrl = currentPageUrl,
                onTabSelected = { selectedMediaTab = it },
                onSelectedImagesChange = { selected.value = it },
                onSelectedVideosChange = { selectedVideos.value = it },
                onDownloadImages = { urls ->
                    requestDownloads(
                        urls.map { mediaItemForUrl(it, isVideo = false, pageUrl = currentPageUrl) }
                    )
                },
                onDownloadVideos = { urls ->
                    requestDownloads(
                        urls.map { mediaItemForUrl(it, isVideo = true, pageUrl = currentPageUrl) }
                    )
                },
                onScan = { webViewHolder[0]?.let { scanPage(it, "mediaPanelScan") } },
                onHide = { showImagesPanel = false }
            )
        }

        // Dedicated compact browser toolbar.
        Surface(
            color = colors.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.border)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconActionButton(
                            icon = AppIcon.ArrowBack,
                            contentDescription = "Back",
                            onClick = { webViewHolder[0]?.let { if (it.canGoBack()) it.goBack() } },
                            enabled = canGoBack,
                            showBorder = false,
                            containerColor = colors.surfaceSecondary,
                            tint = colors.textPrimary
                        )
                        IconActionButton(
                            icon = AppIcon.ArrowForward,
                            contentDescription = "Forward",
                            onClick = { webViewHolder[0]?.let { if (it.canGoForward()) it.goForward() } },
                            enabled = canGoForward,
                            showBorder = false,
                            containerColor = colors.surfaceSecondary,
                            tint = colors.textPrimary
                        )
                        IconActionButton(
                            icon = AppIcon.Refresh,
                            contentDescription = "Reload",
                            onClick = { webViewHolder[0]?.reload() },
                            showBorder = false,
                            containerColor = colors.surfaceSecondary,
                            tint = colors.textPrimary
                        )
                    }
                    val mediaCount = images.size + videos.size
                    val mediaLabel = if (mediaCount > 0) "Media • $mediaCount" else "Media"
                    Surface(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(AppShapes.button))
                            .clickable {
                                if (!showImagesPanel) {
                                    postMediaPanel = null
                                    selectedMediaTab = if (images.isEmpty() && videos.isNotEmpty()) {
                                        MediaTab.VIDEOS
                                    } else {
                                        MediaTab.IMAGES
                                    }
                                    showImagesPanel = true
                                    webViewHolder[0]?.let { scanPage(it, "toolbarMedia") }
                                } else {
                                    showImagesPanel = false
                                }
                            },
                        shape = RoundedCornerShape(AppShapes.button),
                        color = if (showImagesPanel) colors.primary else colors.primaryContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .height(48.dp)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppIconView(
                                icon = AppIcon.Image,
                                contentDescription = null,
                                tint = if (showImagesPanel) colors.onPrimary else colors.onPrimaryContainer
                            )
                            Spacer(Modifier.width(AppSpacing.xs))
                            Text(
                                text = mediaLabel,
                                style = AppTheme.typography.labelLarge,
                                color = if (showImagesPanel) colors.onPrimary else colors.onPrimaryContainer,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun jsonStringList(array: JSONArray?): List<String> {
    if (array == null) return emptyList()
    val out = mutableListOf<String>()
    for (i in 0 until array.length()) {
        val value = array.optString(i).trim()
        if (value.isNotEmpty()) out += value
    }
    return out
}

private fun buildPostMediaFromDom(
    images: List<String>,
    videos: List<String>,
    pageUrl: String
): List<ResolvedMediaItem> {
    val out = mutableListOf<ResolvedMediaItem>()
    val seen = mutableSetOf<String>()
    images.forEach { raw ->
        val url = normalizeImageUrl(raw) ?: return@forEach
        if (seen.add(url)) out += mediaItemForUrl(url, isVideo = false, pageUrl = pageUrl)
    }
    videos.forEach { raw ->
        val url = normalizeVideoUrl(raw, allowExtensionless = true) ?: return@forEach
        if (seen.add(url)) out += mediaItemForUrl(url, isVideo = true, pageUrl = pageUrl)
    }
    return out
}
