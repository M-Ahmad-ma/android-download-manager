package com.example.myapplication.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.download.rememberMediaDownloader
import com.example.myapplication.resolver.MediaKind
import com.example.myapplication.resolver.ResolvedMediaItem
import com.example.myapplication.resolver.ResolvedPost
import com.example.myapplication.ui.components.AppIcon
import com.example.myapplication.ui.components.AppIconView
import com.example.myapplication.ui.components.DownloadProgressCard
import com.example.myapplication.ui.components.IconActionButton
import com.example.myapplication.ui.components.MediaSelectionCard
import com.example.myapplication.ui.components.MediaThumbnail
import com.example.myapplication.ui.components.MetadataRow
import com.example.myapplication.ui.components.PlatformBadge
import com.example.myapplication.ui.components.PrimaryButton
import com.example.myapplication.ui.components.ResolutionChip
import com.example.myapplication.ui.components.SecondaryButton
import com.example.myapplication.ui.components.SectionHeader
import com.example.myapplication.ui.components.SurfaceCard
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme
import com.example.myapplication.util.redactUrlForLog

private fun formatByteSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return when {
        bytes >= 1024L * 1024L * 1024L -> String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        mb >= 1.0 -> String.format("%.1f MB", mb)
        bytes >= 1024L -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }
}

private fun videoSelectionKey(item: ResolvedMediaItem): String =
    item.ytDlpSpec?.let { spec ->
        "ytdlp:${spec.formatSelector}:${spec.expectedHeight ?: "?"}"
    } ?: item.url

private fun formatResolution(item: ResolvedMediaItem): String? = when {
    item.width != null && item.height != null -> "${item.width} × ${item.height}"
    item.height != null -> "${item.height}p"
    else -> null
}

@Composable
private fun SelectionCircle(selected: Boolean) {
    val colors = AppTheme.colors
    val dotScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(150),
        label = "qualitySelectionDot"
    )
    Box(
        modifier = Modifier
            .size(24.dp)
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
                .size(10.dp)
                .graphicsLayer {
                    scaleX = dotScale
                    scaleY = dotScale
                    alpha = dotScale
                }
                .clip(CircleShape)
                .background(colors.primary)
        )
    }
}

@Composable
private fun VideoQualityOption(
    item: ResolvedMediaItem,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.input)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.988f else 1f,
        animationSpec = tween(90),
        label = "qualityOptionScale"
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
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
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    onClick = onClick
                )
                .padding(horizontal = AppSpacing.md, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SelectionCircle(selected = selected)
            Spacer(Modifier.width(AppSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.height?.let { "${it}p" } ?: item.label,
                    style = AppTheme.typography.titleMedium,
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
                    Spacer(Modifier.height(2.dp))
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
            ResolutionChip(
                text = "MP4",
                selected = selected
            )
        }
    }
}

@Composable
fun ResolvedMediaScreen(
    post: ResolvedPost,
    onExit: () -> Unit,
    onOpenBrowser: (String) -> Unit
) {
    val colors = AppTheme.colors
    val images = remember(post) { post.media.filter { it.kind == MediaKind.IMAGE } }
    val videos = remember(post) { post.media.filter { it.kind == MediaKind.VIDEO } }
    var selectedVideoKey by remember(post) {
        mutableStateOf(videos.firstOrNull()?.let(::videoSelectionKey))
    }
    var selectedImageUrls by remember(post) {
        mutableStateOf(images.map { it.url }.toSet())
    }
    var status by remember(post) { mutableStateOf("") }
    val requestDownloads = rememberMediaDownloader(
        pageUrl = post.canonicalUrl,
        onStatus = { status = it }
    )

    BackHandler { onExit() }

    val selectedVideo = videos.firstOrNull { videoSelectionKey(it) == selectedVideoKey }
    val selectedItems: List<ResolvedMediaItem> = buildList {
        selectedVideo?.let { add(it) }
        addAll(images.filter { it.url in selectedImageUrls })
    }
    val previewUrl = post.thumbnailUrl
        ?: images.firstOrNull()?.url
        ?: post.media.firstOrNull()?.url
    val sourceHost = remember(post.canonicalUrl) {
        runCatching { android.net.Uri.parse(post.canonicalUrl).host?.removePrefix("www.") }
            .getOrNull()
            .orEmpty()
    }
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
    val selectedSummary = when {
        selectedItems.isEmpty() -> "Select the media you want to save."
        selectedItems.size > 1 -> "${selectedItems.size} files selected • saved to Pictures/Grabbit or Movies/Grabbit"
        selectedItems.first().kind == MediaKind.VIDEO -> {
            val item = selectedItems.first()
            "${item.height?.let { "${it}p" } ?: "Video"} selected • saved to Movies/Grabbit"
        }
        else -> "Image selected • saved to Pictures/Grabbit"
    }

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
                    text = "Media ready",
                    style = AppTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                Text(
                    text = if (videos.isNotEmpty()) "Video download" else "Image download",
                    style = AppTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            PlatformBadge(site = post.site)
        }

        Spacer(Modifier.height(AppSpacing.md))
        if (!previewUrl.isNullOrBlank()) {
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
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIconView(
                            icon = if (isVideo) AppIcon.Video else AppIcon.Image,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = colors.mediaTextPrimary
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (isVideo) "VIDEO" else "IMAGE",
                            style = AppTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                            color = colors.mediaTextPrimary
                        )
                    }
                }
                val previewResolution = if (isVideo) {
                    selectedVideo?.let(::formatResolution)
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
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = AppTheme.typography.labelSmall,
                            color = colors.mediaTextPrimary
                        )
                    }
                }
                if (isVideo) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(60.dp)
                            .clip(CircleShape)
                            .background(colors.mediaBackground.copy(alpha = 0.55f))
                            .border(1.dp, colors.mediaTextPrimary.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        AppIconView(
                            icon = AppIcon.Play,
                            contentDescription = "Video",
                            modifier = Modifier.size(28.dp),
                            tint = colors.mediaTextPrimary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(AppSpacing.lg))
        Text(
            text = post.title,
            style = AppTheme.typography.headlineSmall,
            color = colors.textPrimary
        )
        if (!post.author.isNullOrBlank()) {
            Spacer(Modifier.height(AppSpacing.xxs))
            Text(
                text = post.author,
                style = AppTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
        }
        if (!post.description.isNullOrBlank()) {
            Spacer(Modifier.height(AppSpacing.xs))
            Text(
                text = post.description,
                style = AppTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (sourceHost.isNotBlank()) {
            Spacer(Modifier.height(AppSpacing.sm))
            MetadataRow(
                label = "Source",
                value = sourceHost,
                icon = AppIcon.Globe
            )
        }
        Spacer(Modifier.height(AppSpacing.xxs))
        Text(
            text = redactUrlForLog(post.canonicalUrl),
            style = AppTheme.typography.labelSmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        if (videos.isNotEmpty()) {
            Spacer(Modifier.height(AppSpacing.xl))
            SectionHeader(
                title = "Video quality",
                subtitle = if (videos.size > 1) {
                    "Choose the resolution you want to save"
                } else {
                    "Best available format is selected"
                }
            )
            Spacer(Modifier.height(AppSpacing.sm))
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                videos.forEach { item ->
                    val selectionKey = videoSelectionKey(item)
                    VideoQualityOption(
                        item = item,
                        selected = selectionKey == selectedVideoKey,
                        onClick = { selectedVideoKey = selectionKey }
                    )
                }
            }
        }

        if (images.isNotEmpty()) {
            Spacer(Modifier.height(AppSpacing.xl))
            SectionHeader(
                title = if (images.size > 1) "Images in this post" else "Image",
                subtitle = if (images.size > 1) {
                    "${selectedImageUrls.size} of ${images.size} selected"
                } else {
                    "Tap to keep or remove"
                }
            )
            Spacer(Modifier.height(AppSpacing.sm))

            fun imageMetadata(item: ResolvedMediaItem): String = listOfNotNull(
                item.sizeBytes?.let(::formatByteSize),
                item.mimeType
            ).joinToString(" • ")

            fun imageResolutionOverride(item: ResolvedMediaItem): String? = formatResolution(item)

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
                    aspectRatio = 4f / 3f,
                    resolutionOverride = imageResolutionOverride(item),
                    captionTitle = item.label,
                    captionMetadata = imageMetadata(item)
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
                                    resolutionOverride = imageResolutionOverride(item),
                                    captionTitle = item.label,
                                    captionMetadata = imageMetadata(item)
                                )
                            }
                        }
                        if (rowItems.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(AppSpacing.sm))
                }
            }
        }

        Spacer(Modifier.height(AppSpacing.xl))
        SurfaceCard(
            shape = RoundedCornerShape(AppShapes.largeContainer),
            contentPadding = PaddingValues(AppSpacing.md)
        ) {
            Text(
                text = "Ready to save",
                style = AppTheme.typography.titleMedium,
                color = colors.textPrimary
            )
            Spacer(Modifier.height(AppSpacing.xxs))
            Text(
                text = selectedSummary,
                style = AppTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            Spacer(Modifier.height(AppSpacing.md))
            PrimaryButton(
                text = when {
                    selectedItems.size > 1 -> "Download ${selectedItems.size} files"
                    selectedItems.firstOrNull()?.kind == MediaKind.VIDEO -> "Download video"
                    else -> "Download image"
                },
                onClick = { requestDownloads(selectedItems) },
                enabled = selectedItems.isNotEmpty(),
                icon = AppIcon.Download
            )
            Spacer(Modifier.height(AppSpacing.xs))
            SecondaryButton(
                text = "Open page in browser",
                onClick = { onOpenBrowser(post.canonicalUrl) },
                icon = AppIcon.OpenExternal
            )
        }
        if (status.isNotBlank()) {
            Spacer(Modifier.height(AppSpacing.sm))
            DownloadProgressCard(status = status)
        }
        Spacer(Modifier.height(AppSpacing.xxl))
    }
}
