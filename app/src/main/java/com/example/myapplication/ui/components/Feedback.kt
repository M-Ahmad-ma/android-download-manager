package com.example.myapplication.ui.components

import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.LottieConstants
import com.example.myapplication.R
import com.example.myapplication.resolver.SupportedSite
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme

@Composable
fun LoadingState(
    modifier: Modifier = Modifier,
    progress: Float? = null
) {
    val colors = AppTheme.colors
    val animatedProgress by animateFloatAsState(
        targetValue = (progress ?: 0f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 180),
        label = "loadingProgress"
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(132.dp)
                .clip(CircleShape)
                .background(colors.surface),
            contentAlignment = Alignment.Center
        ) {
            LottieFeedback(
                animationRes = R.raw.anim_link_dispatch,
                modifier = Modifier.size(126.dp),
                contentDescription = "Resolving link",
                iterations = LottieConstants.IterateForever,
                fallbackIcon = AppIcon.Link,
                fallbackTint = colors.primary
            )
        }
        Spacer(Modifier.height(AppSpacing.xl))
        val barModifier = Modifier
            .fillMaxWidth(0.62f)
            .height(8.dp)
            .clip(CircleShape)
        if (progress == null) {
            LinearProgressIndicator(
                modifier = barModifier,
                color = colors.primary,
                trackColor = colors.primaryContainer
            )
        } else {
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = barModifier,
                color = colors.primary,
                trackColor = colors.primaryContainer
            )
        }
    }
}

@Composable
fun EmptyState(
    icon: AppIcon,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    animationRes: Int? = null
) {
    val colors = AppTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (animationRes != null) {
            LottieFeedback(
                animationRes = animationRes,
                modifier = Modifier.size(132.dp),
                contentDescription = title,
                iterations = LottieConstants.IterateForever,
                fallbackIcon = icon,
                fallbackTint = colors.textSecondary
            )
        } else {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(AppShapes.card))
                    .background(colors.surfaceSecondary),
                contentAlignment = Alignment.Center
            ) {
                AppIconView(
                    icon = icon,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = colors.textSecondary
                )
            }
        }
        Spacer(Modifier.height(AppSpacing.sm))
        Text(
            text = title,
            style = AppTheme.typography.titleMedium,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(AppSpacing.xxs))
        Text(
            text = message,
            style = AppTheme.typography.bodySmall,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(AppSpacing.md))
            SecondaryButton(
                text = actionLabel,
                onClick = onAction,
                modifier = Modifier.fillMaxWidth(0.7f)
            )
        }
    }
}

@Composable
fun ErrorState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    icon: AppIcon = AppIcon.Warning
) {
    val colors = AppTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(AppShapes.card))
                .background(colors.errorContainer),
            contentAlignment = Alignment.Center
        ) {
            AppIconView(
                icon = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = colors.error
            )
        }
        Spacer(Modifier.height(AppSpacing.sm))
        Text(
            text = title,
            style = AppTheme.typography.titleMedium,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(AppSpacing.xxs))
        Text(
            text = message,
            style = AppTheme.typography.bodySmall,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(AppSpacing.md))
            SecondaryButton(
                text = actionLabel,
                onClick = onAction,
                modifier = Modifier.fillMaxWidth(0.7f)
            )
        }
    }
}

@Composable
fun StatusBanner(
    message: String,
    modifier: Modifier = Modifier,
    tone: StatusTone = StatusTone.PRIMARY,
    icon: AppIcon? = null,
    onDismiss: (() -> Unit)? = null
) {
    val colors = AppTheme.colors
    val (container, content) = when (tone) {
        StatusTone.NEUTRAL -> colors.surfaceSecondary to colors.textSecondary
        StatusTone.PRIMARY -> colors.primaryContainer to colors.onPrimaryContainer
        StatusTone.SUCCESS -> colors.successContainer to colors.success
        StatusTone.WARNING -> colors.warningContainer to colors.warning
        StatusTone.ERROR -> colors.errorContainer to colors.error
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = container,
        shape = RoundedCornerShape(AppShapes.input)
    ) {
        Row(
            modifier = Modifier.padding(
                start = AppSpacing.sm,
                end = if (onDismiss != null) AppSpacing.xxs else AppSpacing.sm,
                top = AppSpacing.xs,
                bottom = AppSpacing.xs
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIconView(
                icon = icon ?: when (tone) {
                    StatusTone.SUCCESS -> AppIcon.CheckCircle
                    StatusTone.WARNING -> AppIcon.Warning
                    StatusTone.ERROR -> AppIcon.Error
                    else -> AppIcon.Link
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = content
            )
            Spacer(Modifier.width(AppSpacing.xs))
            Text(
                text = message,
                style = AppTheme.typography.bodySmall,
                color = content,
                modifier = Modifier.weight(1f)
            )
            if (onDismiss != null) {
                SmallIconButton(
                    icon = AppIcon.Close,
                    contentDescription = "Dismiss",
                    onClick = onDismiss,
                    tint = content,
                    backgroundColor = Color.Transparent
                )
            }
        }
    }
}

private enum class DownloadPhase { PREPARING, DOWNLOADING, SUCCESS, FAILED, WARNING }

private data class DownloadStatusInfo(
    val phase: DownloadPhase,
    val title: String,
    val message: String,
    val progress: Int?
)

private fun parseDownloadStatus(status: String): DownloadStatusInfo {
    val trimmed = status.trim()
    val lower = trimmed.lowercase()
    val percent = Regex("Downloading\\s+(\\d+)%", RegexOption.IGNORE_CASE)
        .find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()
    return when {
        lower.startsWith("saved ") || lower.contains(" saved to ") -> DownloadStatusInfo(
            phase = DownloadPhase.SUCCESS,
            title = "Saved to your gallery",
            message = trimmed,
            progress = null
        )
        lower.startsWith("download failed") || lower.contains("could not start") ||
            lower.contains("could not enqueue") || lower.contains("permission is required") ||
            lower.contains("failed") && !lower.startsWith("downloading") -> DownloadStatusInfo(
            phase = DownloadPhase.FAILED,
            title = "Download failed",
            message = trimmed,
            progress = null
        )
        lower.contains("hls/dash") || lower.contains("cannot be downloaded") ||
            lower.contains("already in progress") || lower.contains("skipping") -> DownloadStatusInfo(
            phase = DownloadPhase.WARNING,
            title = "Download unavailable",
            message = trimmed,
            progress = null
        )
        lower.contains("downloading") -> DownloadStatusInfo(
            phase = DownloadPhase.DOWNLOADING,
            title = "Downloading media",
            message = trimmed,
            progress = percent
        )
        else -> DownloadStatusInfo(
            phase = DownloadPhase.PREPARING,
            title = "Preparing download",
            message = trimmed,
            progress = null
        )
    }
}

@Composable
fun DownloadProgressCard(
    status: String,
    modifier: Modifier = Modifier
) {
    if (status.isBlank()) return
    val colors = AppTheme.colors
    val info = parseDownloadStatus(status)
    val (container, accent, icon) = when (info.phase) {
        DownloadPhase.SUCCESS -> Triple(colors.successContainer, colors.success, AppIcon.CheckCircle)
        DownloadPhase.FAILED -> Triple(colors.errorContainer, colors.error, AppIcon.Error)
        DownloadPhase.WARNING -> Triple(colors.warningContainer, colors.warning, AppIcon.Warning)
        DownloadPhase.DOWNLOADING -> Triple(colors.primaryContainer, colors.primaryDark, AppIcon.Download)
        DownloadPhase.PREPARING -> Triple(colors.surface, colors.primary, AppIcon.Download)
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppShapes.card),
        color = container,
        border = if (info.phase == DownloadPhase.PREPARING) {
            androidx.compose.foundation.BorderStroke(1.dp, colors.border)
        } else {
            null
        }
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (info.phase == DownloadPhase.SUCCESS) {
                    LottieFeedback(
                        animationRes = R.raw.anim_download_success,
                        modifier = Modifier.size(42.dp),
                        contentDescription = "Download complete",
                        iterations = 1,
                        restartKey = status,
                        fallbackIcon = AppIcon.CheckCircle,
                        fallbackTint = colors.success
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.surface.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center
                    ) {
                        AppIconView(
                            icon = icon,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp),
                            tint = accent
                        )
                    }
                }
                Spacer(Modifier.width(AppSpacing.sm))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = info.title,
                        style = AppTheme.typography.titleSmall,
                        color = colors.textPrimary
                    )
                    Text(
                        text = info.message,
                        style = AppTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            when (info.phase) {
                DownloadPhase.DOWNLOADING -> {
                    Spacer(Modifier.height(AppSpacing.sm))
                    if (info.progress != null) {
                        LinearProgressIndicator(
                            progress = { info.progress.coerceIn(0, 100) / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = accent,
                            trackColor = colors.surface.copy(alpha = 0.75f)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = accent,
                            trackColor = colors.surface.copy(alpha = 0.75f)
                        )
                    }
                }
                DownloadPhase.PREPARING -> {
                    Spacer(Modifier.height(AppSpacing.sm))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(CircleShape),
                        color = accent,
                        trackColor = colors.surfaceSecondary
                    )
                }
                else -> Unit
            }
        }
    }
}
