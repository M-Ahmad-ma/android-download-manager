package com.example.myapplication.browser

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.example.myapplication.R
import com.example.myapplication.media.isStreamUrl
import com.example.myapplication.ui.components.AppIcon
import com.example.myapplication.ui.components.AppIconView
import com.example.myapplication.ui.components.DownloadProgressCard
import com.example.myapplication.ui.components.EmptyState
import com.example.myapplication.ui.components.IconActionButton
import com.example.myapplication.ui.components.MediaListItem
import com.example.myapplication.ui.components.MediaSelectionCard
import com.example.myapplication.ui.components.PrimaryButton
import com.example.myapplication.ui.components.TextActionButton
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme

internal enum class MediaTab { IMAGES, VIDEOS }

@Composable
internal fun MediaPanel(
    images: List<String>,
    videos: List<String>,
    selectedImages: Set<String>,
    selectedVideos: Set<String>,
    selectedTab: MediaTab,
    status: String,
    pageUrl: String,
    onTabSelected: (MediaTab) -> Unit,
    onSelectedImagesChange: (Set<String>) -> Unit,
    onSelectedVideosChange: (Set<String>) -> Unit,
    onDownloadImages: (List<String>) -> Unit,
    onDownloadVideos: (List<String>) -> Unit,
    onScan: () -> Unit,
    onHide: () -> Unit
) {
    val colors = AppTheme.colors
    val configuration = LocalConfiguration.current
    val gridMaxHeight = remember(configuration.screenHeightDp) {
        (configuration.screenHeightDp * 0.36f).dp.coerceIn(168.dp, 300.dp)
    }
    val videoListMaxHeight = remember(configuration.screenHeightDp) {
        (configuration.screenHeightDp * 0.30f).dp.coerceIn(150.dp, 252.dp)
    }
    val panelShape = RoundedCornerShape(
        topStart = AppShapes.bottomSheetTop,
        topEnd = AppShapes.bottomSheetTop,
        bottomStart = 0.dp,
        bottomEnd = 0.dp
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = panelShape,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 3.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = AppSpacing.sm)
        ) {
            Box(
                modifier = Modifier
                    .padding(top = AppSpacing.xs)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(colors.border)
                    .align(Alignment.CenterHorizontally)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = AppSpacing.md, end = AppSpacing.xs, top = AppSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Media found",
                        style = AppTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "${images.size} image${if (images.size == 1) "" else "s"} • " +
                            "${videos.size} video${if (videos.size == 1) "" else "s"}",
                        style = AppTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
                IconActionButton(
                    icon = AppIcon.Refresh,
                    contentDescription = "Scan page again",
                    onClick = onScan,
                    showBorder = false,
                    containerColor = colors.surfaceSecondary,
                    tint = colors.textPrimary
                )
                Spacer(Modifier.width(AppSpacing.xxs))
                IconActionButton(
                    icon = AppIcon.ChevronDown,
                    contentDescription = "Hide media panel",
                    onClick = onHide,
                    showBorder = false,
                    containerColor = colors.surfaceSecondary,
                    tint = colors.textPrimary
                )
            }

            Spacer(Modifier.height(AppSpacing.sm))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)
            ) {
                if (images.isNotEmpty() || selectedTab == MediaTab.IMAGES) {
                    MediaTabChip(
                        icon = AppIcon.Image,
                        label = "Images",
                        count = images.size,
                        selected = selectedTab == MediaTab.IMAGES,
                        onClick = { onTabSelected(MediaTab.IMAGES) }
                    )
                }
                if (videos.isNotEmpty() || selectedTab == MediaTab.VIDEOS) {
                    MediaTabChip(
                        icon = AppIcon.Video,
                        label = "Videos",
                        count = videos.size,
                        selected = selectedTab == MediaTab.VIDEOS,
                        onClick = { onTabSelected(MediaTab.VIDEOS) }
                    )
                }
            }

            if (status.isNotBlank()) {
                Spacer(Modifier.height(AppSpacing.xs))
                DownloadProgressCard(
                    status = status,
                    modifier = Modifier.padding(horizontal = AppSpacing.md)
                )
            }

            Spacer(Modifier.height(AppSpacing.xs))
            when (selectedTab) {
                MediaTab.IMAGES -> {
                    if (images.isEmpty()) {
                        EmptyState(
                            icon = AppIcon.Image,
                            title = "No images found",
                            message = "Open a page or tap Scan again. Thumbnails, ads and profile pictures are filtered out.",
                            actionLabel = "Scan page",
                            onAction = onScan,
                            animationRes = R.raw.anim_mascot_waiting
                        )
                    } else {
                        val selectedList = images.filter { it in selectedImages }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = AppSpacing.md),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${selectedList.size} of ${images.size} selected",
                                style = AppTheme.typography.labelMedium,
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            TextActionButton(
                                text = if (selectedList.size == images.size) "Select none" else "Select all",
                                onClick = {
                                    onSelectedImagesChange(
                                        if (selectedList.size == images.size) {
                                            emptySet()
                                        } else {
                                            images.toSet()
                                        }
                                    )
                                }
                            )
                        }
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(2),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = gridMaxHeight)
                                .padding(horizontal = AppSpacing.md),
                            verticalItemSpacing = AppSpacing.xs,
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)
                        ) {
                            items(images, key = { it }) { imageUrl ->
                                val checked = imageUrl in selectedImages
                                MediaSelectionCard(
                                    imageUrl = imageUrl,
                                    pageUrl = pageUrl,
                                    selected = checked,
                                    onToggle = {
                                        onSelectedImagesChange(
                                            if (checked) {
                                                selectedImages - imageUrl
                                            } else {
                                                selectedImages + imageUrl
                                            }
                                        )
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(AppSpacing.sm))
                        PrimaryButton(
                            text = "Download images (${selectedList.size})",
                            onClick = { onDownloadImages(selectedList) },
                            enabled = selectedList.isNotEmpty(),
                            icon = AppIcon.Download,
                            modifier = Modifier.padding(horizontal = AppSpacing.md)
                        )
                    }
                }
                MediaTab.VIDEOS -> {
                    if (videos.isEmpty()) {
                        EmptyState(
                            icon = AppIcon.Video,
                            title = "No videos found",
                            message = "Open a reel or video post, then tap Scan again.",
                            actionLabel = "Scan page",
                            onAction = onScan,
                            animationRes = R.raw.anim_mascot_waiting
                        )
                    } else {
                        val downloadableVideos = videos.filterNot { isStreamUrl(it) }
                        val selectedVideoList = downloadableVideos.filter { it in selectedVideos }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = AppSpacing.md),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${selectedVideoList.size} of ${downloadableVideos.size} selected",
                                style = AppTheme.typography.labelMedium,
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            TextActionButton(
                                text = if (
                                    selectedVideoList.size == downloadableVideos.size &&
                                    downloadableVideos.isNotEmpty()
                                ) "Select none" else "Select all",
                                onClick = {
                                    onSelectedVideosChange(
                                        if (
                                            selectedVideoList.size == downloadableVideos.size &&
                                            downloadableVideos.isNotEmpty()
                                        ) {
                                            emptySet()
                                        } else {
                                            downloadableVideos.toSet()
                                        }
                                    )
                                },
                                enabled = downloadableVideos.isNotEmpty()
                            )
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = videoListMaxHeight)
                                .padding(horizontal = AppSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)
                        ) {
                            itemsIndexed(videos, key = { _, url -> url }) { index, videoUrl ->
                                val isStream = isStreamUrl(videoUrl)
                                val checked = !isStream && videoUrl in selectedVideos
                                MediaListItem(
                                    videoUrl = videoUrl,
                                    isStream = isStream,
                                    selected = checked,
                                    index = index,
                                    onToggle = {
                                        onSelectedVideosChange(
                                            if (checked) {
                                                selectedVideos - videoUrl
                                            } else {
                                                selectedVideos + videoUrl
                                            }
                                        )
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(AppSpacing.sm))
                        PrimaryButton(
                            text = "Download videos (${selectedVideoList.size})",
                            onClick = { onDownloadVideos(selectedVideoList) },
                            enabled = selectedVideoList.isNotEmpty(),
                            icon = AppIcon.Download,
                            modifier = Modifier.padding(horizontal = AppSpacing.md)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaTabChip(
    icon: AppIcon,
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    val container by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.surfaceSecondary,
        animationSpec = tween(180),
        label = "mediaTabContainer"
    )
    val content by animateColorAsState(
        targetValue = if (selected) colors.onPrimary else colors.textSecondary,
        animationSpec = tween(180),
        label = "mediaTabContent"
    )
    Surface(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(AppShapes.input))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(AppShapes.input),
        color = container
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIconView(
                icon = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = content
            )
            Spacer(Modifier.width(AppSpacing.xs))
            Text(
                text = "$label ($count)",
                style = AppTheme.typography.labelLarge,
                color = content,
                maxLines = 1
            )
        }
    }
}
