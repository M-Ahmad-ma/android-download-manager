package com.example.myapplication.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.example.myapplication.clipboard.ClipboardAccessibilityService
import com.example.myapplication.resolver.YtDlpManager
import com.example.myapplication.ui.components.AppIcon
import com.example.myapplication.ui.components.AppIconView
import com.example.myapplication.ui.components.IconActionButton
import com.example.myapplication.ui.components.PrimaryButton
import com.example.myapplication.ui.components.SecondaryButton
import com.example.myapplication.ui.components.StatusBadge
import com.example.myapplication.ui.components.StatusTone
import com.example.myapplication.ui.components.SurfaceCard
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AccountProvider(
    val label: String,
    val subtitle: String,
    val icon: AppIcon,
    val color: Color,
    val loginUrl: String
)

private val ACCOUNT_PROVIDERS = listOf(
    AccountProvider(
        label = "Google",
        subtitle = "Add or switch Google account for Google sign-in",
        icon = AppIcon.Google,
        color = Color(0xFF4285F4),
        loginUrl = "https://accounts.google.com/"
    ),
    AccountProvider(
        label = "Instagram",
        subtitle = "Sign in to Instagram",
        icon = AppIcon.Instagram,
        color = Color(0xFFE1306C),
        loginUrl = "https://www.instagram.com/accounts/login/"
    ),
    AccountProvider(
        label = "Facebook",
        subtitle = "Sign in to Facebook",
        icon = AppIcon.Facebook,
        color = Color(0xFF1877F2),
        loginUrl = "https://www.facebook.com/login/"
    ),
    AccountProvider(
        label = "Pinterest",
        subtitle = "Sign in to Pinterest",
        icon = AppIcon.Pinterest,
        color = Color(0xFFE60023),
        loginUrl = "https://www.pinterest.com/login/"
    ),
    AccountProvider(
        label = "TikTok",
        subtitle = "Sign in to TikTok",
        icon = AppIcon.TikTok,
        color = Color(0xFF111111),
        loginUrl = "https://www.tiktok.com/login"
    ),
    AccountProvider(
        label = "X",
        subtitle = "Sign in to X / Twitter",
        icon = AppIcon.X,
        color = Color(0xFF111111),
        loginUrl = "https://x.com/i/flow/login"
    ),
    AccountProvider(
        label = "Reddit",
        subtitle = "Sign in to Reddit",
        icon = AppIcon.Reddit,
        color = Color(0xFFFF4500),
        loginUrl = "https://www.reddit.com/login/"
    )
)

@Composable
fun AccountsScreen(
    onExit: () -> Unit,
    onOpenLogin: (url: String, label: String) -> Unit
) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    val scope = rememberCoroutineScope()
    var ytDlpVersion by remember { mutableStateOf<String?>(null) }
    var ytDlpUpdating by remember { mutableStateOf(false) }
    var clipboardWatcherEnabled by remember {
        mutableStateOf(ClipboardAccessibilityService.isEnabled(context))
    }
    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    clipboardWatcherEnabled = ClipboardAccessibilityService.isEnabled(context)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }
    var ytDlpStatus by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        ytDlpVersion = withContext(Dispatchers.IO) {
            YtDlpManager.currentVersion(context)
        }
    }
    BackHandler { onExit() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppSpacing.screenHorizontal)
    ) {
        Spacer(Modifier.height(AppSpacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconActionButton(
                icon = AppIcon.ArrowBack,
                contentDescription = "Back to home",
                onClick = onExit,
                showBorder = false,
                containerColor = Color.Transparent
            )
            Spacer(Modifier.width(AppSpacing.xs))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Accounts & logins",
                    style = AppTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                Text(
                    text = "Keep your social sessions signed in",
                    style = AppTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }

        Spacer(Modifier.height(AppSpacing.lg))
        SurfaceCard(
            shape = RoundedCornerShape(AppShapes.card),
            contentPadding = PaddingValues(AppSpacing.md)
        ) {
            Text(
                text = "SIGN IN ONCE",
                style = AppTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                color = colors.textSecondary
            )
            Spacer(Modifier.height(AppSpacing.xs))
            Text(
                text = "Add your Google account or sign in to social apps here. Grabbit keeps " +
                    "the browser session so shared links and the in-app browser stay logged in.",
                style = AppTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
        }

        Spacer(Modifier.height(AppSpacing.lg))
        Text(
            text = "CHOOSE A SERVICE",
            style = AppTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
            color = colors.textSecondary
        )
        Spacer(Modifier.height(AppSpacing.xs))
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            ACCOUNT_PROVIDERS.forEach { provider ->
                SurfaceCard(
                    shape = RoundedCornerShape(AppShapes.input),
                    contentPadding = PaddingValues(AppSpacing.sm),
                    onClick = { onOpenLogin(provider.loginUrl, provider.label) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(provider.color),
                            contentAlignment = Alignment.Center
                        ) {
                            AppIconView(
                                icon = provider.icon,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                                tint = Color.White
                            )
                        }
                        Spacer(Modifier.width(AppSpacing.sm))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = provider.label,
                                style = AppTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = provider.subtitle,
                                style = AppTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(AppSpacing.xs))
                        AppIconView(
                            icon = AppIcon.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = colors.textSecondary
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(AppSpacing.xl))
        Text(
            text = "CLIPBOARD WATCHER",
            style = AppTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
            color = colors.textSecondary
        )
        Spacer(Modifier.height(AppSpacing.xs))
        SurfaceCard(
            shape = RoundedCornerShape(AppShapes.card),
            contentPadding = PaddingValues(AppSpacing.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Copied media links",
                    style = AppTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                StatusBadge(
                    text = if (clipboardWatcherEnabled) "ACTIVE" else "OFF",
                    tone = if (clipboardWatcherEnabled) StatusTone.SUCCESS else StatusTone.NEUTRAL
                )
            }
            Spacer(Modifier.height(AppSpacing.xxs))
            Text(
                text = "Experimental: watches for copied image or video links and shows a small " +
                    "download sheet over your current app. Requires Android Accessibility access.",
                style = AppTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            Spacer(Modifier.height(AppSpacing.md))
            SecondaryButton(
                text = if (clipboardWatcherEnabled) {
                    "Open Accessibility settings"
                } else {
                    "Enable clipboard watcher"
                },
                onClick = { ClipboardAccessibilityService.openAccessibilitySettings(context) },
                icon = AppIcon.Link
            )
        }
        Spacer(Modifier.height(AppSpacing.xl))
        Text(
            text = "DOWNLOADER ENGINE",
            style = AppTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
            color = colors.textSecondary
        )
        Spacer(Modifier.height(AppSpacing.xs))
        SurfaceCard(
            shape = RoundedCornerShape(AppShapes.card),
            contentPadding = PaddingValues(AppSpacing.md)
        ) {
            Text(
                text = "yt-dlp",
                style = AppTheme.typography.titleMedium,
                color = colors.textPrimary
            )
            Spacer(Modifier.height(AppSpacing.xxs))
            Text(
                text = "Version: ${ytDlpVersion ?: "Checking…"}",
                style = AppTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            Spacer(Modifier.height(AppSpacing.xxs))
            Text(
                text = "Used for YouTube, X/Twitter and Reddit. Updates automatically when the " +
                    "engine gets old, or update it manually here.",
                style = AppTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            if (ytDlpStatus.isNotBlank()) {
                Spacer(Modifier.height(AppSpacing.sm))
                Text(
                    text = ytDlpStatus,
                    style = AppTheme.typography.bodySmall,
                    color = colors.primary
                )
            }
            Spacer(Modifier.height(AppSpacing.md))
            SecondaryButton(
                text = "Update yt-dlp",
                onClick = {
                    if (ytDlpUpdating) return@SecondaryButton
                    ytDlpUpdating = true
                    ytDlpStatus = ""
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            YtDlpManager.updateBinary(context, force = true)
                        }
                        ytDlpVersion = withContext(Dispatchers.IO) {
                            YtDlpManager.currentVersion(context)
                        }
                        ytDlpUpdating = false
                        ytDlpStatus = if (ok) {
                            "yt-dlp updated successfully"
                        } else {
                            "Update failed. Check your connection and try again."
                        }
                    }
                },
                loading = ytDlpUpdating,
                icon = AppIcon.Refresh
            )
        }
        Spacer(Modifier.height(AppSpacing.xl))
    }
}
