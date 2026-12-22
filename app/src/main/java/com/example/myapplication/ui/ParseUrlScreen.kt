package com.example.myapplication.ui

import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.example.myapplication.browser.InAppBrowser
import com.example.myapplication.resolver.ResolvedPost
import com.example.myapplication.resolver.ResolveResult
import com.example.myapplication.resolver.SiteDetector
import com.example.myapplication.resolver.SiteResolverRegistry
import com.example.myapplication.resolver.SupportedSite
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.cleanUserInputUrl
import com.example.myapplication.util.extractUrlFromText
import com.example.myapplication.util.isHtmlUrl
import com.example.myapplication.util.normalizePageUrl
import com.example.myapplication.util.redactUrlForLog
import kotlinx.coroutines.delay

private sealed interface UrlUiState {
    data object Start : UrlUiState
    data class Checking(val message: String) : UrlUiState
    data class Resolved(val post: ResolvedPost) : UrlUiState
    data class Browser(
        val url: String,
        val targetSite: SupportedSite?,
        val notice: String?
    ) : UrlUiState

    data class File(val url: String) : UrlUiState
}

@Composable
fun ParseUrl(initialUrl: String = "", initialRequestId: Long = 0L) {
    val context = LocalContext.current
    var pendingUrl by remember { mutableStateOf("") }
    var requestId by remember { mutableStateOf(0) }
    var screen by remember { mutableStateOf<UrlUiState>(UrlUiState.Start) }

    fun goHome() {
        pendingUrl = ""
        requestId++
        screen = UrlUiState.Start
    }

    fun openLink(raw: String) {
        val cleaned = cleanUserInputUrl(raw)
        if (cleaned.isBlank()) return
        val normalized = normalizePageUrl(cleaned)
        val site = SiteDetector.detect(normalized)
        AppLog.i(
            "Route",
            "ParseUrl input='${redactUrlForLog(raw)}' cleaned='${redactUrlForLog(normalized)}' " +
                "site=${site?.displayName ?: "generic"}"
        )
        pendingUrl = normalized
        screen = UrlUiState.Checking(
            if (site != null) "Resolving ${site.displayName} link…" else "Opening link…"
        )
        requestId++
    }

    // Handles links sent from other apps via the Android share sheet. The request id
    // also re-triggers when the same link is shared again while the app is open.
    LaunchedEffect(initialRequestId, initialUrl) {
        if (initialUrl.isNotBlank()) {
            openLink(initialUrl)
        }
    }

    LaunchedEffect(requestId) {
        if (requestId == 0 || pendingUrl.isBlank()) return@LaunchedEffect
        val url = pendingUrl
        val site = SiteDetector.detect(url)
        val myRequest = requestId
        if (site != null) {
            val result = SiteResolverRegistry.resolve(context, url)
            if (requestId != myRequest) {
                AppLog.d("Route", "Ignoring stale resolver result for ${redactUrlForLog(url)}")
                return@LaunchedEffect
            }
            when (result) {
                is ResolveResult.Success -> {
                    AppLog.i(
                        "Route",
                        "${site.displayName} resolved -> showing ResolvedMediaScreen " +
                            "(${result.post.media.size} item(s))"
                    )
                    screen = UrlUiState.Resolved(result.post)
                }
                is ResolveResult.NeedsLogin -> {
                    AppLog.w(
                        "Route",
                        "${site.displayName} needs login -> opening targeted browser: ${result.reason}"
                    )
                    screen = UrlUiState.Browser(
                        url = result.url,
                        targetSite = site,
                        notice = "Login may be required: ${result.reason}. Log in, then tap Scan."
                    )
                }
                is ResolveResult.Failed -> {
                    AppLog.w(
                        "Route",
                        "${site.displayName} resolution failed -> opening targeted browser: " +
                            "${result.reason}"
                    )
                    screen = UrlUiState.Browser(
                        url = result.url,
                        targetSite = site,
                        notice = "Could not resolve this ${site.displayName} link directly: ${result.reason}"
                    )
                }
            }
        } else {
            delay(300)
            val isHtml = isHtmlUrl(url)
            AppLog.i(
                "Route",
                "Generic link ${redactUrlForLog(url)} -> isHtml=$isHtml, showing " +
                    if (isHtml) "InAppBrowser" else "DownloadScreen"
            )
            screen = if (isHtml) {
                UrlUiState.Browser(url = url, targetSite = null, notice = null)
            } else {
                UrlUiState.File(url)
            }
        }
    }

    when (val current = screen) {
        is UrlUiState.Start -> StartScreen(onOpen = { openLink(it) })
        is UrlUiState.Checking -> CheckingScreen(message = current.message)
        is UrlUiState.Resolved -> key(current.post.canonicalUrl) {
            ResolvedMediaScreen(
                post = current.post,
                onExit = { goHome() },
                onOpenBrowser = { browserUrl ->
                    screen = UrlUiState.Browser(
                        url = browserUrl,
                        targetSite = current.post.site,
                        notice = null
                    )
                }
            )
        }
        is UrlUiState.Browser -> key(current) {
            InAppBrowser(
                url = current.url,
                targetSite = current.targetSite,
                initialNotice = current.notice,
                onExit = { goHome() },
                onOpenUrl = { newUrl -> openLink(newUrl) }
            )
        }
        is UrlUiState.File -> key(current.url) {
            DownloadScreen(
                initialUrl = current.url,
                onExit = { goHome() }
            )
        }
    }
}

private fun readClipboardUrl(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return null
    if (clip.itemCount <= 0) return null
    val rawText = runCatching { clip.getItemAt(0).coerceToText(context)?.toString() }
        .getOrNull()
        ?.trim()
        .orEmpty()
    if (rawText.isEmpty()) return null
    val extracted = extractUrlFromText(rawText) ?: return null
    return normalizePageUrl(cleanUserInputUrl(extracted))
}

@Composable
fun StartScreen(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    // Always starts empty so pasting a new link never appends to an old URL.
    var text by remember { mutableStateOf("") }
    var lastAutoFilledUrl by remember { mutableStateOf("") }

    fun autoFillFromClipboard() {
        val clipboardUrl = readClipboardUrl(context) ?: return
        if (clipboardUrl == lastAutoFilledUrl) return
        if (text.isBlank() || text == lastAutoFilledUrl) {
            text = clipboardUrl
            lastAutoFilledUrl = clipboardUrl
            AppLog.i(
                "Clipboard",
                "Auto-filled URL from clipboard: ${redactUrlForLog(clipboardUrl)}"
            )
        } else {
            AppLog.d("Clipboard", "Clipboard URL available but input already has user text")
        }
    }

    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        val handler = Handler(Looper.getMainLooper())
        val readRunnable = Runnable { autoFillFromClipboard() }
        // Android 10+ can reject clipboard reads until the activity window has focus,
        // so retry shortly after resume.
        fun scheduleClipboardRead() {
            handler.removeCallbacks(readRunnable)
            handler.postDelayed(readRunnable, 250)
        }
        if (lifecycleOwner == null) {
            scheduleClipboardRead()
            onDispose {
                handler.removeCallbacks(readRunnable)
            }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    scheduleClipboardRead()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                scheduleClipboardRead()
            }
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                handler.removeCallbacks(readRunnable)
            }
        }
    }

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
            text = "Paste a link from YouTube, Pinterest, Facebook, Instagram, TikTok, X, " +
                "Reddit or any website. Supported links resolve directly to the post's media; " +
                "other sites open in the built-in browser.",
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp)
        )
        TextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            placeholder = { Text("https://...") }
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
fun CheckingScreen(message: String = "Opening link…") {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Text(
            text = message,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}
