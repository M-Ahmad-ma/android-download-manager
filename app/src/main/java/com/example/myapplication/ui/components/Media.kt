package com.example.myapplication.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.myapplication.browser.RemoteThumbnail
import com.example.myapplication.media.mediaFileName
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme

@Composable
fun MediaThumbnail(
    url: String,
    pageUrl: String,
    modifier: Modifier = Modifier,
    useImageAspectRatio: Boolean = false,
    onImageSize: ((Int, Int) -> Unit)? = null,
    shape: RoundedCornerShape = RoundedCornerShape(AppShapes.thumbnail),
    contentDescription: String = "Media preview"
) {
    RemoteThumbnail(
        url = url,
        pageUrl = pageUrl,
        modifier = modifier,
        useImageAspectRatio = useImageAspectRatio,
        onImageSize = onImageSize,
        shape = shape,
        contentDescription = contentDescription
    )
}

@Composable
private fun SelectionIndicator(
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDarkSurface: Boolean = true
) {
    val colors = AppTheme.colors
    val scale by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(160),
        label = "selectionScale"
    )
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(
                when {
                    !enabled -> colors.surfaceSecondary
                    selected -> colors.primary
                    onDarkSurface -> colors.mediaBackground.copy(alpha = 0.50f)
                    else -> colors.surfaceSecondary
                }
            )
            .border(
                width = 1.5.dp,
                color = when {
                    selected -> colors.primary
                    onDarkSurface -> colors.mediaTextPrimary.copy(alpha = 0.72f)
                    else -> colors.textSecondary.copy(alpha = 0.55f)
                },
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Box(modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
                AppIconView(
                    icon = AppIcon.Check,
                    contentDescription = "Selected",
                    modifier = Modifier.size(16.dp),
                    tint = colors.onPrimary
                )
            }
        }
    }
}

@Composable
fun MediaSelectionCard(
    imageUrl: String,
    pageUrl: String,
    selected: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    aspectRatio: Float? = null,
    resolutionOverride: String? = null,
    captionTitle: String? = null,
    captionMetadata: String? = null,
    onImageSize: ((Int, Int) -> Unit)? = null
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.thumbnail)
    var loadedSize by remember(imageUrl) { mutableStateOf<Pair<Int, Int>?>(null) }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(90),
        label = "mediaCardScale"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (aspectRatio != null) Modifier.aspectRatio(aspectRatio) else Modifier)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(shape)
                .background(colors.mediaSurface)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) colors.primary else colors.mediaBorder,
                    shape = shape
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onToggle
                )
        ) {
            MediaThumbnail(
                url = imageUrl,
                pageUrl = pageUrl,
                modifier = if (aspectRatio != null) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                useImageAspectRatio = aspectRatio == null,
                onImageSize = { width, height ->
                    loadedSize = width to height
                    onImageSize?.invoke(width, height)
                },
                shape = RoundedCornerShape(0.dp),
                contentDescription = "Image preview"
            )
            SelectionIndicator(
                selected = selected,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(AppSpacing.xs)
            )
            val resolution = resolutionOverride ?: loadedSize?.let { (width, height) ->
                "$width × $height"
            }
            if (!resolution.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(AppSpacing.xs),
                    shape = RoundedCornerShape(AppShapes.smallControl),
                    color = colors.mediaBackground.copy(alpha = 0.78f)
                ) {
                    Text(
                        text = resolution,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = AppTheme.typography.labelSmall,
                        color = colors.mediaTextPrimary,
                        maxLines = 1
                    )
                }
            }
        }

        if (!captionTitle.isNullOrBlank() || !captionMetadata.isNullOrBlank()) {
            Column(modifier = Modifier.padding(top = AppSpacing.xs, start = 2.dp, end = 2.dp)) {
                if (!captionTitle.isNullOrBlank()) {
                    Text(
                        text = captionTitle,
                        style = AppTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!captionMetadata.isNullOrBlank()) {
                    Text(
                        text = captionMetadata,
                        style = AppTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun MediaListItem(
    videoUrl: String,
    isStream: Boolean,
    selected: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int? = null
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.input)
    val fileName = mediaFileName(videoUrl)
    val host = runCatching { android.net.Uri.parse(videoUrl).host?.removePrefix("www.") }
        .getOrNull()
        .orEmpty()
    val title = if (index != null) "Video ${index + 1}" else fileName
    val supportText = when {
        isStream -> "HLS / DASH stream • Not directly downloadable"
        !host.isNullOrBlank() -> "Direct video • $host"
        else -> "Direct video"
    }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !isStream) 0.99f else 1f,
        animationSpec = tween(90),
        label = "mediaRowScale"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale },
        shape = shape,
        color = if (selected) colors.primaryContainer.copy(alpha = 0.45f) else colors.surface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) colors.primary else colors.border
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    enabled = !isStream,
                    interactionSource = interactionSource,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = onToggle
                )
                .padding(AppSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 92.dp, height = 66.dp)
                    .clip(RoundedCornerShape(AppShapes.thumbnail))
                    .background(colors.mediaSurface),
                contentAlignment = Alignment.Center
            ) {
                if (isStream) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AppIconView(
                            icon = AppIcon.Video,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = colors.mediaTextSecondary
                        )
                        Spacer(Modifier.size(2.dp))
                        Text(
                            text = "HLS",
                            style = AppTheme.typography.labelSmall,
                            color = colors.mediaTextSecondary
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(colors.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        AppIconView(
                            icon = AppIcon.Play,
                            contentDescription = "Play video",
                            modifier = Modifier.size(19.dp),
                            tint = colors.onPrimary
                        )
                    }
                }
            }
            Spacer(Modifier.width(AppSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = AppTheme.typography.titleSmall,
                    color = if (isStream) colors.textSecondary else colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.size(2.dp))
                Text(
                    text = supportText,
                    style = AppTheme.typography.bodySmall,
                    color = if (isStream) colors.warning else colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (isStream) {
                    Spacer(Modifier.size(AppSpacing.xxs))
                    StatusBadge(text = "Unsupported", tone = StatusTone.WARNING)
                }
            }
            Spacer(Modifier.width(AppSpacing.xs))
            if (isStream) {
                AppIconView(
                    icon = AppIcon.Warning,
                    contentDescription = "Stream not supported",
                    modifier = Modifier.size(20.dp),
                    tint = colors.warning
                )
            } else {
                SelectionIndicator(
                    selected = selected,
                    onDarkSurface = false
                )
            }
        }
    }
}
