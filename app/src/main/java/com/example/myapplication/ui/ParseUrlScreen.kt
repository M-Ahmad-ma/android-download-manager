package com.example.myapplication.ui

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.example.myapplication.browser.InAppBrowser
import com.example.myapplication.resolver.ResolvedPost
import com.example.myapplication.resolver.ResolveResult
import com.example.myapplication.resolver.SiteDetector
import com.example.myapplication.resolver.SiteResolverRegistry
import com.example.myapplication.resolver.SupportedSite
import com.example.myapplication.ui.components.AppIcon
import com.example.myapplication.ui.components.AppIconView
import com.example.myapplication.ui.components.BrandMark
import com.example.myapplication.ui.components.LoadingState
import com.example.myapplication.ui.components.PostSaverTextField
import com.example.myapplication.ui.components.PrimaryButton
import com.example.myapplication.ui.components.SecondaryButton
import com.example.myapplication.ui.components.SmallIconButton
import com.example.myapplication.ui.components.StatusBadge
import com.example.myapplication.ui.components.StatusTone
import com.example.myapplication.ui.components.SurfaceCard
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.cleanUserInputUrl
import com.example.myapplication.util.extractUrlFromText
import com.example.myapplication.util.isHtmlUrl
import com.example.myapplication.util.normalizePageUrl
import com.example.myapplication.util.redactUrlForLog
import kotlinx.coroutines.delay

private sealed interface UrlUiState {
    data object Start : UrlUiState
    data class Checking(
        val site: SupportedSite?,
        val url: String,
        val message: String
    ) : UrlUiState

    data class Resolved(val post: ResolvedPost) : UrlUiState
    data class Browser(
        val url: String,
        val targetSite: SupportedSite?,
        val notice: String?
    ) : UrlUiState

    data class File(val url: String) : UrlUiState
    data object Downloads : UrlUiState
    data object Accounts : UrlUiState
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
            site = site,
            url = normalized,
            message = if (site != null) "Resolving ${site.displayName} link…" else "Checking link…"
        )
        requestId++
    }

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

    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            (fadeIn(tween(220)) + slideInVertically(tween(220)) { fullHeight -> fullHeight / 32 })
                .togetherWith(fadeOut(tween(140)))
        },
        label = "GrabbitScreenTransition"
    ) { current ->
        when (current) {
            is UrlUiState.Start -> StartScreen(
                onOpen = { openLink(it) },
                onOpenDownloads = { screen = UrlUiState.Downloads },
                onOpenAccounts = { screen = UrlUiState.Accounts },
                onOpenBrowser = { browserUrl ->
                    screen = UrlUiState.Browser(
                        url = browserUrl,
                        targetSite = null,
                        notice = null
                    )
                }
            )
            is UrlUiState.Checking -> CheckingScreen(
                site = current.site,
                url = current.url,
                message = current.message
            )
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
            is UrlUiState.Downloads -> key(current) {
                DownloadsScreen(onExit = { goHome() })
            }
            is UrlUiState.Accounts -> key(current) {
                AccountsScreen(
                    onExit = { goHome() },
                    onOpenLogin = { loginUrl, label ->
                        screen = UrlUiState.Browser(
                            url = loginUrl,
                            targetSite = null,
                            notice = "Sign in to $label. Your session will be saved for shared links."
                        )
                    }
                )
            }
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

private data class BrowserShortcut(
    val label: String,
    val icon: AppIcon,
    val url: String,
    val color: Color
)

private val BROWSER_SHORTCUTS = listOf(
    BrowserShortcut("Instagram", AppIcon.Instagram, "https://www.instagram.com/", Color(0xFFE1306C)),
    BrowserShortcut("Facebook", AppIcon.Facebook, "https://www.facebook.com/", Color(0xFF1877F2)),
    BrowserShortcut("YouTube", AppIcon.YouTube, "https://m.youtube.com/", Color(0xFFFF0000)),
    BrowserShortcut("Pinterest", AppIcon.Pinterest, "https://www.pinterest.com/", Color(0xFFE60023)),
    BrowserShortcut("TikTok", AppIcon.TikTok, "https://www.tiktok.com/", Color(0xFF111111)),
    BrowserShortcut("X", AppIcon.X, "https://x.com/", Color(0xFF111111)),
    BrowserShortcut("Reddit", AppIcon.Reddit, "https://www.reddit.com/", Color(0xFFFF4500)),
    BrowserShortcut("Google", AppIcon.Search, "https://www.google.com/", Color(0xFF4285F4))
)

@Composable
private fun BrowserShortcutItem(
    shortcut: BrowserShortcut,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(AppShapes.input))
            .clickable(onClick = onClick)
            .padding(vertical = AppSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(shortcut.color),
            contentAlignment = Alignment.Center
        ) {
            AppIconView(
                icon = shortcut.icon,
                contentDescription = shortcut.label,
                modifier = Modifier.size(28.dp),
                tint = Color.White
            )
        }
        Spacer(Modifier.height(AppSpacing.xxs))
        Text(
            text = shortcut.label,
            style = AppTheme.typography.labelSmall,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StartScreen(
    onOpen: (String) -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenAccounts: () -> Unit = {},
    onOpenBrowser: (String) -> Unit = onOpen
) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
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
        fun scheduleClipboardRead() {
            handler.removeCallbacks(readRunnable)
            handler.postDelayed(readRunnable, 250)
        }
        if (lifecycleOwner == null) {
            scheduleClipboardRead()
            onDispose { handler.removeCallbacks(readRunnable) }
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

    fun submit() {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        keyboardController?.hide()
        focusManager.clearFocus()
        val link = extractUrlFromText(trimmed)
        if (link != null) {
            onOpen(link)
        } else {
            val searchUrl = "https://www.google.com/search?q=${Uri.encode(trimmed)}"
            onOpenBrowser(searchUrl)
        }
    }

    val isAutoFilled = text.isNotBlank() && text == lastAutoFilledUrl

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppSpacing.screenHorizontal)
    ) {
        Spacer(Modifier.height(AppSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrandMark(size = 42.dp)
            Spacer(Modifier.width(AppSpacing.sm))
            Column {
                Text(
                    text = "Grabbit",
                    style = AppTheme.typography.headlineSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = "MEDIA STUDIO",
                    style = AppTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                    color = colors.textSecondary
                )
            }
        }

        Spacer(Modifier.height(AppSpacing.xl))
        Text(
            text = "Search or paste\nany link.",
            style = AppTheme.typography.displayLarge,
            color = colors.textPrimary
        )
        Spacer(Modifier.height(AppSpacing.sm))
        Text(
            text = "Search the web or open your favorite social apps in Grabbit's built-in " +
                "browser, then tap the download button on any post.",
            style = AppTheme.typography.bodyLarge,
            color = colors.textSecondary
        )

        Spacer(Modifier.height(AppSpacing.xl))
        SurfaceCard(
            shape = RoundedCornerShape(AppShapes.largeContainer),
            contentPadding = PaddingValues(AppSpacing.md)
        ) {
            Text(
                text = "SEARCH OR PASTE A LINK",
                style = AppTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                color = colors.textSecondary
            )
            Spacer(Modifier.height(AppSpacing.xs))
            PostSaverTextField(
                value = text,
                onValueChange = { newValue ->
                    text = newValue
                    if (newValue != lastAutoFilledUrl) {
                        lastAutoFilledUrl = if (newValue.isBlank()) "" else lastAutoFilledUrl
                    }
                },

                placeholder = "Search the web or paste a link",
                leadingIcon = AppIcon.Search,
                trailingContent = {
                    if (text.isNotBlank()) {
                        SmallIconButton(
                            icon = AppIcon.Close,
                            contentDescription = "Clear link",
                            onClick = {
                                text = ""
                                lastAutoFilledUrl = ""
                            },
                            backgroundColor = colors.surfaceSecondary
                        )
                    } else {
                        SmallIconButton(
                            icon = AppIcon.Paste,
                            contentDescription = "Paste from clipboard",
                            onClick = { autoFillFromClipboard() },
                            tint = colors.primary,
                            backgroundColor = colors.surfaceSecondary
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(onGo = { submit() })
            )
            if (isAutoFilled) {
                Spacer(Modifier.height(AppSpacing.sm))
                StatusBadge(
                    text = "Filled from clipboard",
                    tone = StatusTone.PRIMARY,
                    icon = AppIcon.Paste
                )
            }
            Spacer(Modifier.height(AppSpacing.md))
            PrimaryButton(
                text = "Search or Open",
                onClick = { submit() },
                enabled = text.isNotBlank(),
                icon = AppIcon.Search
            )
        }

        Spacer(Modifier.height(AppSpacing.lg))
        SecondaryButton(
            text = "See downloaded media",
            onClick = onOpenDownloads,
            icon = AppIcon.Image
        )

        Spacer(Modifier.height(AppSpacing.xs))
        SecondaryButton(
            text = "Accounts & logins",
            onClick = onOpenAccounts,
            icon = AppIcon.Account
        )

        Spacer(Modifier.height(AppSpacing.sm))
        BROWSER_SHORTCUTS.chunked(4).forEach { rowShortcuts ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)
            ) {
                rowShortcuts.forEach { shortcut ->
                    BrowserShortcutItem(
                        shortcut = shortcut,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenBrowser(shortcut.url) }
                    )
                }
                repeat(4 - rowShortcuts.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }


        Spacer(Modifier.height(AppSpacing.xl))
    }
}

@Composable
fun CheckingScreen(
    site: SupportedSite? = null,
    url: String = "",
    message: String = "Opening link…"
) {
    val colors = AppTheme.colors
    val host = remember(url) {
        runCatching { android.net.Uri.parse(url).host?.removePrefix("www.") }
            .getOrNull()
            .orEmpty()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = AppSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        LoadingState(
            title = when (site) {
                SupportedSite.YOUTUBE -> "Resolving YouTube video"
                SupportedSite.PINTEREST -> "Resolving Pinterest pin"
                SupportedSite.FACEBOOK -> "Resolving Facebook post"
                SupportedSite.INSTAGRAM -> "Resolving Instagram post"
                SupportedSite.X -> "Resolving X post"
                SupportedSite.REDDIT -> "Resolving Reddit post"
                null -> "Checking your link"
            },
            message = when (site) {
                null -> "Inspecting the link and choosing the best way to save it."
                else -> "Finding the original media and available formats. This can take a moment."
            },
            platform = site
        )
        if (host.isNotBlank()) {
            Spacer(Modifier.height(AppSpacing.md))
            Text(
                text = host,
                style = AppTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        }
    }
}
