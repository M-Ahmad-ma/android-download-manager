package com.example.myapplication.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.myapplication.browser.InAppBrowser
import com.example.myapplication.download.DownloadService
import com.example.myapplication.download.mediaItemForUrl
import com.example.myapplication.media.isLikelyVideoUrl
import com.example.myapplication.resolver.MediaKind
import com.example.myapplication.resolver.ResolvedMediaItem
import com.example.myapplication.resolver.ResolvedPost
import com.example.myapplication.resolver.ResolveResult
import com.example.myapplication.resolver.SiteDetector
import com.example.myapplication.resolver.SiteResolverRegistry
import com.example.myapplication.resolver.SupportedSite
import com.example.myapplication.ui.components.AppIcon
import com.example.myapplication.ui.components.AppIconView
import com.example.myapplication.ui.components.BrandMark
import com.example.myapplication.ui.components.ErrorState
import com.example.myapplication.ui.components.IconActionButton
import com.example.myapplication.ui.components.LoadingState
import com.example.myapplication.ui.components.MediaSelectionCard
import com.example.myapplication.ui.components.MediaThumbnail
import com.example.myapplication.ui.components.PlatformBadge
import com.example.myapplication.ui.components.PrimaryButton
import com.example.myapplication.ui.components.ResolutionChip
import com.example.myapplication.ui.components.SecondaryButton
import com.example.myapplication.ui.components.SectionHeader
import com.example.myapplication.ui.components.StatusBadge
import com.example.myapplication.ui.components.StatusTone
import com.example.myapplication.ui.components.SurfaceCard
import com.example.myapplication.ui.components.TextActionButton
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

private sealed interface ShareSheetState {
    data object Resolving : ShareSheetState
    data class Resolved(val post: ResolvedPost) : ShareSheetState
    data class Direct(val url: String) : ShareSheetState
    data class Error(
        val title: String,
        val message: String,
        val url: String,
        val site: SupportedSite? = null,
        val needsLogin: Boolean = false
    ) : ShareSheetState
    data class Browser(
        val url: String,
        val site: SupportedSite?,
        val notice: String?
    ) : ShareSheetState
}

private fun formatByteSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return when {
        bytes >= 1024L * 1024L * 1024L -> String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        mb >= 1.0 -> String.format("%.1f MB", mb)
        bytes >= 1024L -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }
}

private fun selectionKey(item: ResolvedMediaItem): String =
    item.ytDlpSpec?.let { spec ->
        "ytdlp:${spec.formatSelector}:${spec.expectedHeight ?: "?"}"
    } ?: item.url

private fun resolutionLabel(item: ResolvedMediaItem): String? = when {
    item.width != null && item.height != null -> "${item.width} × ${item.height}"
    item.height != null -> "${item.height}p"
    else -> null
}

@Composable
fun ShareSheetScreen(
    initialUrl: String,
    requestId: Long,
    onClose: () -> Unit,
    onOpenInApp: (String) -> Unit
) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    var state by remember { mutableStateOf<ShareSheetState>(ShareSheetState.Resolving) }
    var retryToken by remember { mutableStateOf(0) }

    LaunchedEffect(requestId, retryToken) {
        if (initialUrl.isBlank()) {
            state = ShareSheetState.Error(
                title = "No link found",
                message = "Share a post or link from another app to save its images or video.",
                url = ""
            )
            return@LaunchedEffect
        }
        val extracted = extractUrlFromText(initialUrl) ?: initialUrl.trim()
        val normalized = normalizePageUrl(cleanUserInputUrl(extracted))
        val parsed = runCatching { Uri.parse(normalized) }.getOrNull()
        val host = parsed?.host.orEmpty()
        if (normalized.isBlank() || !host.contains('.')) {
            state = ShareSheetState.Error(
                title = "No link found",
                message = "Share a post or link from another app to save its images or video.",
                url = ""
            )
            return@LaunchedEffect
        }

        AppLog.i("ShareSheet", "Resolving shared link: ${redactUrlForLog(normalized)}")
        state = ShareSheetState.Resolving
        val site = SiteDetector.detect(normalized)
        if (site != null) {
            when (val result = SiteResolverRegistry.resolve(context, normalized)) {
                is ResolveResult.Success -> {
                    AppLog.i(
                        "ShareSheet",
                        "${site.displayName} resolved in sheet: ${result.post.media.size} item(s)"
                    )
                    state = ShareSheetState.Resolved(result.post)
                }
                is ResolveResult.NeedsLogin -> {
                    AppLog.w("ShareSheet", "Needs login: ${result.reason}")
                    state = ShareSheetState.Error(
                        title = "Login needed",
                        message = result.reason,
                        url = result.url,
                        site = site,
                        needsLogin = true
                    )
                }
                is ResolveResult.Failed -> {
                    AppLog.w("ShareSheet", "Resolution failed: ${result.reason}")
                    state = ShareSheetState.Error(
                        title = "Couldn't resolve this link",
                        message = result.reason,
                        url = result.url,
                        site = site
                    )
                }
            }
        } else {
            delay(150)
            val html = isHtmlUrl(normalized)
            AppLog.i("ShareSheet", "Generic shared link isHtml=$html")
            state = if (html) {
                ShareSheetState.Error(
                    title = "Open in Grabbit",
                    message = "This link needs the built-in browser. Open it in Grabbit to find and save its media.",
                    url = normalized
                )
            } else {
                ShareSheetState.Direct(normalized)
            }
        }
    }

    BackHandler { onClose() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val maxSheetHeight = maxHeight * 0.90f
        val scrimInteraction = remember { MutableInteractionSource() }
        val sheetInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Color.Black.copy(alpha = 0.48f))
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                    onClick = onClose
                )
        )
        val isExpanded = state is ShareSheetState.Resolved || state is ShareSheetState.Browser
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(
                    if (isExpanded) Modifier.height(maxSheetHeight)
                    else Modifier.heightIn(max = maxSheetHeight)
                )
                .clickable(
                    interactionSource = sheetInteraction,
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(
                topStart = AppShapes.bottomSheetTop,
                topEnd = AppShapes.bottomSheetTop
            ),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.border),
            shadowElevation = 10.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = AppSpacing.sm, bottom = AppSpacing.xxs)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(colors.border)
                        .align(Alignment.CenterHorizontally)
                )
                when (val current = state) {
                    ShareSheetState.Resolving -> {
                        val site = remember(initialUrl) { SiteDetector.detect(initialUrl) }
                        ShareSheetHeader(
                            title = "Grabbit",
                            subtitle = "Quick save",
                            site = null,
                            onClose = onClose
                        )
                        LoadingState(
                            title = when (site) {
                                SupportedSite.YOUTUBE -> "Resolving YouTube video"
                                SupportedSite.PINTEREST -> "Resolving Pinterest pin"
                                SupportedSite.FACEBOOK -> "Resolving Facebook post"
                                SupportedSite.INSTAGRAM -> "Resolving Instagram post"
                                SupportedSite.X -> "Resolving X post"
                                SupportedSite.REDDIT -> "Resolving Reddit post"
                                null -> "Resolving link"
                            },
                            message = when (site) {
                                null -> "Finding the media behind this link."
                                else -> "Finding the original media and available formats."
                            },
                            platform = site,
                            modifier = Modifier.padding(bottom = AppSpacing.xl)
                        )
                    }
                    is ShareSheetState.Resolved -> {
                        ShareResolvedContent(
                            post = current.post,
                            onClose = onClose
                        )
                    }
                    is ShareSheetState.Direct -> {
                        ShareDirectContent(
                            url = current.url,
                            onClose = onClose
                        )
                    }
                    is ShareSheetState.Error -> {
                        ShareErrorContent(
                            error = current,
                            onClose = onClose,
                            onOpenInApp = onOpenInApp,
                            onOpenBrowser = { url, site, notice ->
                                state = ShareSheetState.Browser(
                                    url = url,
                                    site = site,
                                    notice = notice
                                )
                            },
                            onRetry = { retryToken++ }
                        )
                    }
                    is ShareSheetState.Browser -> {
                        InAppBrowser(
                            url = current.url,
                            targetSite = current.site,
                            initialNotice = current.notice,
                            onExit = { retryToken++ },
                            onOpenUrl = { newUrl ->
                                state = ShareSheetState.Browser(
                                    url = newUrl,
                                    site = SiteDetector.detect(newUrl),
                                    notice = null
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareSheetHeader(
    title: String,
    subtitle: String,
    site: SupportedSite?,
    onClose: () -> Unit
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.screenHorizontal)
            .padding(bottom = AppSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BrandMark(size = 36.dp)
        Spacer(Modifier.width(AppSpacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppTheme.typography.titleMedium,
                color = colors.textPrimary
            )
            Text(
                text = subtitle,
                style = AppTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
        if (site != null) {
            PlatformBadge(site = site)
            Spacer(Modifier.width(AppSpacing.xs))
        }
        IconActionButton(
            icon = AppIcon.Close,
            contentDescription = "Close share sheet",
            onClick = onClose,
            showBorder = false,
            containerColor = colors.surfaceSecondary,
            tint = colors.textPrimary
        )
    }
}

@Composable
private fun ShareErrorContent(
    error: ShareSheetState.Error,
    onClose: () -> Unit,
    onOpenInApp: (String) -> Unit,
    onOpenBrowser: (String, SupportedSite?, String?) -> Unit,
    onRetry: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ShareSheetHeader(
            title = "Grabbit",
            subtitle = "Quick save",
            site = error.site,
            onClose = onClose
        )
        ErrorState(
            title = error.title,
            message = error.message,
            modifier = Modifier.padding(top = AppSpacing.xs)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.screenHorizontal)
                .padding(bottom = AppSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)
        ) {
            if (error.url.isNotBlank()) {
                PrimaryButton(
                    text = if (error.needsLogin) "Log in" else "Open in browser",
                    onClick = {
                        onOpenBrowser(
                            error.url,
                            error.site,
                            if (error.needsLogin) {
                                "${error.message}. Log in here, then tap Media or go back to continue."
                            } else {
                                null
                            }
                        )
                    },
                    icon = if (error.needsLogin) AppIcon.Globe else AppIcon.OpenExternal
                )
            }
            SecondaryButton(
                text = "Try again",
                onClick = onRetry,
                icon = AppIcon.Refresh
            )
            if (error.url.isNotBlank()) {
                TextActionButton(
                    text = "Open full app instead",
                    onClick = { onOpenInApp(error.url) },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
        }
    }
}

private val SHARE_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "avif")
private val SHARE_VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mov", "mkv")

@Composable
private fun rememberShareBackgroundDownloader(
    pageUrl: String,
    onStarted: () -> Unit
): (List<ResolvedMediaItem>) -> Unit {
    val context = LocalContext.current
    val currentOnStarted by rememberUpdatedState(onStarted)
    val currentPageUrl by rememberUpdatedState(pageUrl)
    var pendingItems by remember { mutableStateOf<List<ResolvedMediaItem>?>(null) }

    fun startDownload(items: List<ResolvedMediaItem>) {
        if (items.isEmpty()) return
        DownloadService.start(context, items, currentPageUrl)
        currentOnStarted()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        val items = pendingItems
        pendingItems = null
        if (items != null) startDownload(items)
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val items = pendingItems
        pendingItems = null
        if (items != null) {
            if (granted) {
                startDownload(items)
            } else {
                Toast.makeText(
                    context,
                    "Storage permission is required to save media",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    return { items ->
        if (items.isNotEmpty()) {
            val needsStoragePermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) != PackageManager.PERMISSION_GRANTED
            val needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            when {
                needsStoragePermission -> {
                    pendingItems = items
                    storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
                needsNotificationPermission -> {
                    pendingItems = items
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                else -> startDownload(items)
            }
        }
    }
}

@Composable
private fun ShareDirectContent(
    url: String,
    onClose: () -> Unit
) {
    val colors = AppTheme.colors
    val key = remember(url) { url }
    val startDownload = rememberShareBackgroundDownloader(
        pageUrl = url,
        onStarted = onClose
    )
    val isVideo = remember(url) { isLikelyVideoUrl(url) }
    val extension = remember(url) {
        runCatching { Uri.parse(url).path?.substringAfterLast('.', "")?.lowercase() }
            .getOrNull()
            ?.takeIf { it.length in 2..5 && it.all { ch -> ch.isLetterOrDigit() } }
    }
    val isImage = extension in SHARE_IMAGE_EXTENSIONS
    val knownVideo = isVideo || extension in SHARE_VIDEO_EXTENSIONS
    val typeLabel = when {
        knownVideo -> "Video file"
        isImage -> "Image file"
        else -> "Direct file"
    }
    val typeIcon = when {
        knownVideo -> AppIcon.Video
        isImage -> AppIcon.Image
        else -> AppIcon.Link
    }
    val host = remember(url) {
        runCatching { Uri.parse(url).host?.removePrefix("www.") }.getOrNull().orEmpty()
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        ShareSheetHeader(
            title = "Direct link",
            subtitle = host.ifBlank { "File download" },
            site = null,
            onClose = onClose
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.screenHorizontal)
                .padding(bottom = AppSpacing.lg)
        ) {
            SurfaceCard(
                shape = RoundedCornerShape(AppShapes.card),
                contentPadding = PaddingValues(AppSpacing.md)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(AppShapes.input))
                            .background(colors.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        AppIconView(
                            icon = typeIcon,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = colors.primary
                        )
                    }
                    Spacer(Modifier.width(AppSpacing.sm))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = typeLabel,
                            style = AppTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = redactUrlForLog(url),
                            style = AppTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!extension.isNullOrBlank()) {
                        StatusBadge(
                            text = extension.uppercase(),
                            tone = if (knownVideo) StatusTone.PRIMARY else StatusTone.NEUTRAL
                        )
                    }
                }
            }
            Spacer(Modifier.height(AppSpacing.md))
            PrimaryButton(
                text = "Download file",
                onClick = {
                    startDownload(
                        listOf(
                            mediaItemForUrl(
                                url = key,
                                isVideo = isVideo,
                                pageUrl = key
                            )
                        )
                    )
                },
                icon = AppIcon.Download
            )
        }
    }
}

@Composable
private fun ShareQualityOption(
    item: ResolvedMediaItem,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.input)
    val dotScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(150),
        label = "shareQualityDot"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = if (selected) colors.primaryContainer.copy(alpha = 0.60f) else colors.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) colors.primary else colors.border
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = AppSpacing.sm, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .border(
                        width = 2.dp,
                        color = if (selected) colors.primary else colors.textSecondary.copy(alpha = 0.55f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .graphicsLayer {
                            scaleX = dotScale
                            scaleY = dotScale
                            alpha = dotScale
                        }
                        .clip(CircleShape)
                        .background(colors.primary)
                )
            }
            Spacer(Modifier.width(AppSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.height?.let { "${it}p" } ?: item.label,
                    style = AppTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val details = listOfNotNull(
                    if (item.width != null && item.height != null) "${item.width} × ${item.height}" else null,
                    item.sizeBytes?.let(::formatByteSize),
                    item.mimeType ?: "video/mp4"
                ).joinToString(" • ")
                if (details.isNotBlank()) {
                    Text(
                        text = details,
                        style = AppTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(AppSpacing.xs))
            ResolutionChip(text = "MP4", selected = selected)
        }
    }
}

@Composable
private fun ColumnScope.ShareResolvedContent(
    post: ResolvedPost,
    onClose: () -> Unit
) {
    val colors = AppTheme.colors
    val images = remember(post) { post.media.filter { it.kind == MediaKind.IMAGE } }
    val videos = remember(post) { post.media.filter { it.kind == MediaKind.VIDEO } }
    var selectedVideoKey by remember(post) {
        mutableStateOf(videos.firstOrNull()?.let(::selectionKey))
    }
    var selectedImageUrls by remember(post) {
        mutableStateOf(images.map { it.url }.toSet())
    }
    val startDownload = rememberShareBackgroundDownloader(
        pageUrl = post.canonicalUrl,
        onStarted = onClose
    )
    val selectedVideo = videos.firstOrNull { selectionKey(it) == selectedVideoKey }
    val selectedItems = buildList {
        selectedVideo?.let { add(it) }
        addAll(images.filter { it.url in selectedImageUrls })
    }
    val previewUrl = post.thumbnailUrl
        ?: images.firstOrNull()?.url
        ?: post.media.firstOrNull()?.url
    val previewAspectRatio = remember(post) {
        when {
            videos.isNotEmpty() -> 16f / 9f
            images.firstOrNull()?.let { it.width != null && it.height != null && it.height > 0 } == true -> {
                val image = images.first()
                (image.width!!.toFloat() / image.height!!.toFloat()).coerceIn(0.72f, 1.5f)
            }
            else -> 4f / 3f
        }
    }
    val singleImageAspectRatio = remember(post) {
        val image = images.firstOrNull()
        if (image?.width != null && image.height != null && image.height > 0) {
            (image.width.toFloat() / image.height.toFloat()).coerceIn(0.72f, 1.5f)
        } else {
            4f / 3f
        }
    }
    val host = remember(post.canonicalUrl) {
        runCatching { Uri.parse(post.canonicalUrl).host?.removePrefix("www.") }.getOrNull().orEmpty()
    }

    Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
        ShareSheetHeader(
            title = "Media ready",
            subtitle = host.ifBlank { post.site.displayName },
            site = post.site,
            onClose = onClose
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.screenHorizontal)
        ) {
            // Previews are for video posts (poster + quality choices). Image-only posts
            // use the selectable gallery cards directly so the same image isn't shown twice.
            if (!previewUrl.isNullOrBlank() && videos.isNotEmpty()) {
                var previewSize by remember(previewUrl) { mutableStateOf<Pair<Int, Int>?>(null) }
                val previewShape = RoundedCornerShape(AppShapes.largeContainer)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(previewAspectRatio)
                        .clip(previewShape)
                        .background(colors.mediaBackground)
                        .border(1.dp, colors.mediaBorder, previewShape)
                ) {
                    MediaThumbnail(
                        url = previewUrl,
                        pageUrl = post.canonicalUrl,
                        modifier = Modifier.fillMaxSize(),
                        onImageSize = { width, height -> previewSize = width to height },
                        shape = RoundedCornerShape(0.dp),
                        contentDescription = if (videos.isNotEmpty()) "Video preview" else "Image preview"
                    )
                    val isVideo = videos.isNotEmpty()
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(AppSpacing.sm),
                        shape = RoundedCornerShape(AppShapes.smallControl),
                        color = colors.mediaBackground.copy(alpha = 0.68f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppIconView(
                                icon = if (isVideo) AppIcon.Video else AppIcon.Image,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = colors.mediaTextPrimary
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (isVideo) "VIDEO" else "IMAGE",
                                style = AppTheme.typography.labelSmall,
                                color = colors.mediaTextPrimary
                            )
                        }
                    }
                    val previewResolution = if (isVideo) {
                        selectedVideo?.let(::resolutionLabel)
                    } else {
                        val width = images.firstOrNull()?.width ?: previewSize?.first
                        val height = images.firstOrNull()?.height ?: previewSize?.second
                        if (width != null && height != null) "$width × $height" else null
                    }
                    if (!previewResolution.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(AppSpacing.sm),
                            shape = RoundedCornerShape(AppShapes.smallControl),
                            color = colors.mediaBackground.copy(alpha = 0.78f)
                        ) {
                            Text(
                                text = previewResolution,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = AppTheme.typography.labelSmall,
                                color = colors.mediaTextPrimary
                            )
                        }
                    }
                    if (isVideo) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(colors.mediaBackground.copy(alpha = 0.55f))
                                .border(1.dp, colors.mediaTextPrimary.copy(alpha = 0.45f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            AppIconView(
                                icon = AppIcon.Play,
                                contentDescription = "Video",
                                modifier = Modifier.size(26.dp),
                                tint = colors.mediaTextPrimary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(AppSpacing.sm))
            }

            Text(
                text = post.title,
                style = AppTheme.typography.titleMedium,
                color = colors.textPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (!post.author.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = post.author,
                    style = AppTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            if (!post.description.isNullOrBlank()) {
                Spacer(Modifier.height(AppSpacing.xxs))
                Text(
                    text = post.description,
                    style = AppTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (videos.isNotEmpty()) {
                Spacer(Modifier.height(AppSpacing.md))
                SectionHeader(
                    title = "Video quality",
                    subtitle = if (videos.size > 1) "Choose the resolution to save" else "Best available format"
                )
                Spacer(Modifier.height(AppSpacing.xs))
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                    videos.forEach { item ->
                        val key = selectionKey(item)
                        ShareQualityOption(
                            item = item,
                            selected = key == selectedVideoKey,
                            onClick = { selectedVideoKey = key }
                        )
                    }
                }
            }

            if (images.isNotEmpty()) {
                Spacer(Modifier.height(AppSpacing.md))
                SectionHeader(
                    title = if (images.size > 1) "Images in this post" else "Image",
                    subtitle = if (images.size > 1) "${selectedImageUrls.size} of ${images.size} selected" else "Tap to keep or remove"
                )
                Spacer(Modifier.height(AppSpacing.xs))
                if (images.size == 1) {
                    val item = images.first()
                    val checked = item.url in selectedImageUrls
                    MediaSelectionCard(
                        imageUrl = item.url,
                        pageUrl = post.canonicalUrl,
                        selected = checked,
                        onToggle = {
                            selectedImageUrls = if (checked) {
                                selectedImageUrls - item.url
                            } else {
                                selectedImageUrls + item.url
                            }
                        },
                        aspectRatio = singleImageAspectRatio,
                        resolutionOverride = resolutionLabel(item),
                        captionTitle = item.label,
                        captionMetadata = listOfNotNull(
                            item.sizeBytes?.let(::formatByteSize),
                            item.mimeType
                        ).joinToString(" • ")
                    )
                } else {
                    images.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                        ) {
                            rowItems.forEach { item ->
                                val checked = item.url in selectedImageUrls
                                Box(modifier = Modifier.weight(1f)) {
                                    MediaSelectionCard(
                                        imageUrl = item.url,
                                        pageUrl = post.canonicalUrl,
                                        selected = checked,
                                        onToggle = {
                                            selectedImageUrls = if (checked) {
                                                selectedImageUrls - item.url
                                            } else {
                                                selectedImageUrls + item.url
                                            }
                                        },
                                        aspectRatio = 1f,
                                        resolutionOverride = resolutionLabel(item)
                                    )
                                }
                            }
                            if (rowItems.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                        Spacer(Modifier.height(AppSpacing.xs))
                    }
                }
            }
            Spacer(Modifier.height(AppSpacing.sm))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.screenHorizontal)
                .padding(top = AppSpacing.xs, bottom = AppSpacing.sm)
        ) {
            PrimaryButton(
                text = when {
                    selectedItems.size > 1 -> "Download ${selectedItems.size} files"
                    selectedItems.firstOrNull()?.kind == MediaKind.VIDEO -> "Download video"
                    else -> "Download image"
                },
                onClick = { startDownload(selectedItems) },
                enabled = selectedItems.isNotEmpty(),
                icon = AppIcon.Download
            )
        }
    }
}
