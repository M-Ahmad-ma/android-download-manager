package com.example.myapplication.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.resolver.SupportedSite
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme
import com.example.myapplication.ui.theme.BottomSheetShape

@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(AppShapes.card),
    color: Color = AppTheme.colors.surface,
    borderColor: Color = AppTheme.colors.border,
    contentPadding: PaddingValues = PaddingValues(AppSpacing.md),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val base = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(color)
        .border(1.dp, borderColor, shape)
    val interactive = if (onClick != null) base.clickable(onClick = onClick) else base
    Column(
        modifier = interactive.padding(contentPadding),
        content = content
    )
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppTheme.typography.titleLarge,
                color = AppTheme.colors.textPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = AppTheme.typography.bodySmall,
                    color = AppTheme.colors.textSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        if (actionLabel != null && onAction != null) {
            TextActionButton(text = actionLabel, onClick = onAction)
        }
    }
}

enum class StatusTone { NEUTRAL, PRIMARY, SUCCESS, WARNING, ERROR }

@Composable
fun StatusBadge(
    text: String,
    modifier: Modifier = Modifier,
    tone: StatusTone = StatusTone.NEUTRAL,
    icon: AppIcon? = null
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
        modifier = modifier,
        shape = RoundedCornerShape(AppShapes.smallControl),
        color = container
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                AppIconView(
                    icon = icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = content
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = text,
                style = AppTheme.typography.labelSmall,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun PlatformBadge(
    site: SupportedSite?,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val isKnown = site != null
    val container = if (isKnown) colors.primaryContainer else colors.surfaceSecondary
    val content = if (isKnown) colors.onPrimaryContainer else colors.textSecondary
    val label = (site?.displayName ?: "Web").uppercase()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(AppShapes.smallControl),
        color = container
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (isKnown) colors.primary else colors.textSecondary)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = AppTheme.typography.labelSmall.copy(letterSpacing = 0.7.sp),
                color = content,
                maxLines = 1
            )
        }
    }
}

@Composable
fun ResolutionChip(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.smallControl)
    val background = if (selected) colors.primaryContainer else colors.surface
    val border = if (selected) colors.primary else colors.border
    val contentColor = if (selected) colors.onPrimaryContainer else colors.textPrimary
    val base = modifier
        .clip(shape)
        .background(background)
        .border(1.dp, border, shape)
    val interactive = if (onClick != null) {
        base.defaultMinSize(minHeight = 48.dp).clickable(onClick = onClick)
    } else {
        base
    }
    Box(
        modifier = interactive.padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = AppTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1
        )
    }
}

@Composable
fun MetadataRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    icon: AppIcon? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            AppIconView(
                icon = icon,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = AppTheme.colors.textSecondary
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = AppTheme.typography.bodySmall,
            color = AppTheme.colors.textSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = AppTheme.typography.labelMedium,
            color = AppTheme.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = AppSpacing.sm)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = BottomSheetShape,
        containerColor = AppTheme.colors.surface,
        contentColor = AppTheme.colors.textPrimary,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = AppSpacing.sm, bottom = AppSpacing.xs)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(AppTheme.colors.border)
            )
        },
        modifier = modifier,
        content = content
    )
}

@Composable
fun DividerLine(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(AppTheme.colors.border)
    )
}
