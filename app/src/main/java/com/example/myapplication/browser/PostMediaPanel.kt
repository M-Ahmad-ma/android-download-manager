package com.example.myapplication.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.example.myapplication.media.isStreamUrl
import com.example.myapplication.resolver.MediaKind
import com.example.myapplication.resolver.ResolvedMediaItem
import com.example.myapplication.ui.components.AppIcon
import com.example.myapplication.ui.components.DownloadProgressCard
import com.example.myapplication.ui.components.IconActionButton
import com.example.myapplication.ui.components.MediaSelectionCard
import com.example.myapplication.ui.components.PrimaryButton
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme
import java.util.Locale

internal data class PostMediaPanelState(
    val loading: Boolean = false,
    val media: List<ResolvedMediaItem> = emptyList(),
    val error: String? = null
)

internal fun postMediaSelectionKey(item: ResolvedMediaItem): String =
    item.ytDlpSpec?.let { spec ->
        "ytdlp:${spec.formatSelector}:${spec.expectedHeight ?: "?"}"
    } ?: item.url

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L ->
        String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L ->
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

@Composable
internal fun PostMediaPanel(
    state: PostMediaPanelState,
    selectedKeys: Set<String>,
    status: String,
    pageUrl: String,
    onSelectionChange: (Set<String>) -> Unit,
    onDownload: (List<ResolvedMediaItem>) -> Unit,
    onClose: () -> Unit
) {
    val colors = AppTheme.colors
    val images = state.media.filter { it.kind == MediaKind.IMAGE }
    val videos = state.media.filter { it.kind == MediaKind.VIDEO }
    val selectedItems = state.media.filter { postMediaSelectionKey(it) in selectedKeys }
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
                        text = "Post media",
                        style = AppTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    Text(
                        text = when {
                            state.loading -> "Finding media for this post…"
                            state.error != null -> state.error
                            else -> "${images.size} image${if (images.size == 1) "" else "s"} • " +
                                "${videos.size} video${if (videos.size == 1) "" else "s"}"
                        },
                        style = AppTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
                IconActionButton(
                    icon = AppIcon.Close,
                    contentDescription = "Close post media",
                    onClick = onClose,
                    showBorder = false,
                    containerColor = colors.surfaceSecondary,
                    tint = colors.textPrimary
                )
            }

            if (status.isNotBlank()) {
                Spacer(Modifier.height(AppSpacing.xs))
                DownloadProgressCard(
                    status = status,
                    modifier = Modifier.padding(horizontal = AppSpacing.md)
                )
            }

            when {
                state.loading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpacing.md, vertical = AppSpacing.xl),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = colors.primary,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(AppSpacing.sm))
                        Text(
                            text = "Checking this post for downloadable media…",
                            style = AppTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                }
                state.error != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpacing.md, vertical = AppSpacing.lg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = state.error,
                            style = AppTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }
                state.media.isNotEmpty() -> {
                    Spacer(Modifier.height(AppSpacing.sm))
                    if (images.isNotEmpty()) {
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(2),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 190.dp)
                                .padding(horizontal = AppSpacing.md),
                            verticalItemSpacing = AppSpacing.xs,
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)
                        ) {
                            items(images, key = { postMediaSelectionKey(it) }) { item ->
                                val key = postMediaSelectionKey(item)
                                val checked = key in selectedKeys
                                val ratio = item.width?.takeIf { it > 0 }
                                    ?.let { width ->
                                        item.height?.takeIf { it > 0 }?.let { height ->
                                            (width.toFloat() / height.toFloat()).coerceIn(0.6f, 1.8f)
                                        }
                                    } ?: 1f
                                MediaSelectionCard(
                                    imageUrl = item.url,
                                    pageUrl = pageUrl,
                                    selected = checked,
                                    onToggle = {
                                        onSelectionChange(
                                            if (checked) selectedKeys - key else selectedKeys + key
                                        )
                                    },
                                    aspectRatio = ratio
                                )
                            }
                        }
                    }
                    if (videos.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 160.dp)
                                .padding(horizontal = AppSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)
                        ) {
                            itemsIndexed(videos, key = { _, item -> postMediaSelectionKey(item) }) { index, item ->
                                val isStream = isStreamUrl(item.url)
                                val key = postMediaSelectionKey(item)
                                val checked = !isStream && key in selectedKeys
                                PostVideoOption(
                                    item = item,
                                    index = index,
                                    selected = checked,
                                    onClick = {
                                        onSelectionChange(
                                            if (checked) selectedKeys - key else selectedKeys + key
                                        )
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(AppSpacing.sm))
                    PrimaryButton(
                        text = when {
                            selectedItems.isEmpty() -> "Select media"
                            selectedItems.size == 1 && selectedItems[0].kind == MediaKind.VIDEO -> "Download video"
                            selectedItems.size == 1 -> "Download image"
                            else -> "Download ${selectedItems.size} files"
                        },
                        onClick = { onDownload(selectedItems) },
                        enabled = selectedItems.isNotEmpty(),
                        icon = AppIcon.Download,
                        modifier = Modifier.padding(horizontal = AppSpacing.md)
                    )
                }
            }
        }
    }
}

@Composable
private fun PostVideoOption(
    item: ResolvedMediaItem,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.input)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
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
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(colors.primary)
                    )
                }
            }
            Spacer(Modifier.width(AppSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.label.ifBlank {
                        item.height?.takeIf { it > 0 }?.let { "${it}p" }
                            ?: "Video ${index + 1}"
                    },
                    style = AppTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1
                )
                val details = listOfNotNull(
                    if (item.width != null && item.height != null) "${item.width} × ${item.height}" else null,
                    item.sizeBytes?.takeIf { it > 0 }?.let(::formatSize),
                    item.mimeType ?: "video/mp4"
                ).joinToString(" • ")
                if (details.isNotBlank()) {
                    Text(
                        text = details,
                        style = AppTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
