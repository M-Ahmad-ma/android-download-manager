package com.example.myapplication.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.myapplication.ui.theme.AppSizes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme
import com.example.myapplication.ui.theme.AppShapes

@Composable
private fun pressScale(interactionSource: MutableInteractionSource): Float {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "buttonPressScale"
    )
    return scale
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: AppIcon? = null,
    trailingIcon: AppIcon? = null
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val scale = pressScale(interactionSource)
    val isEnabled = enabled && !loading
    Button(
        onClick = onClick,
        enabled = isEnabled,
        shape = RoundedCornerShape(AppShapes.button),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.primary,
            contentColor = colors.onPrimary,
            disabledContainerColor = if (loading) colors.primary else colors.surfaceSecondary,
            disabledContentColor = if (loading) colors.onPrimary else colors.textSecondary
        ),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        contentPadding = PaddingValues(horizontal = AppSpacing.lg, vertical = 0.dp),
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = AppSizes.buttonHeight)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = colors.onPrimary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
            } else if (icon != null) {
                AppIconView(icon = icon, contentDescription = null, modifier = Modifier.size(20.dp))
            }
            if (loading || icon != null) Spacer(Modifier.width(AppSpacing.xs))
            Text(
                text = text,
                style = AppTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (trailingIcon != null) {
                Spacer(Modifier.width(AppSpacing.xs))
                AppIconView(
                    icon = trailingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: AppIcon? = null
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val scale = pressScale(interactionSource)
    OutlinedButton(
        onClick = onClick,
        enabled = enabled && !loading,
        shape = RoundedCornerShape(AppShapes.button),
        border = BorderStroke(1.dp, if (enabled) colors.border else colors.border.copy(alpha = 0.6f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.surface,
            contentColor = colors.textPrimary,
            disabledContainerColor = colors.surfaceSecondary,
            disabledContentColor = colors.textSecondary
        ),
        contentPadding = PaddingValues(horizontal = AppSpacing.lg, vertical = 0.dp),
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = AppSizes.buttonHeight)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = colors.primary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(AppSpacing.xs))
        } else if (icon != null) {
            AppIconView(icon = icon, contentDescription = null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(AppSpacing.xs))
        }
        Text(
            text = text,
            style = AppTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun IconActionButton(
    icon: AppIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = AppTheme.colors.textPrimary,
    containerColor: Color = AppTheme.colors.surface,
    showBorder: Boolean = true,
    size: Dp = AppSizes.minTouchTarget
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.input)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (enabled) containerColor else colors.surfaceSecondary)
            .then(
                if (showBorder) {
                    Modifier.border(1.dp, colors.border, shape)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(size)
        ) {
            AppIconView(
                icon = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(20.dp),
                tint = if (enabled) tint else colors.textSecondary.copy(alpha = 0.55f)
            )
        }
    }
}

@Composable
fun TextActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = AppTheme.colors.primary
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = AppSizes.minTouchTarget),
        contentPadding = PaddingValues(horizontal = AppSpacing.sm, vertical = 0.dp)
    ) {
        Text(
            text = text,
            style = AppTheme.typography.labelLarge,
            color = if (enabled) color else AppTheme.colors.textSecondary
        )
    }
}

/** Used for compact icon-only surfaces where a ripple must stay inside a custom shape. */
@Composable
fun SmallIconButton(
    icon: AppIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = AppTheme.colors.textSecondary,
    backgroundColor: Color = AppTheme.colors.surfaceSecondary
) {
    val shape = RoundedCornerShape(AppShapes.smallControl)
    Box(
        modifier = modifier
            .size(AppSizes.minTouchTarget)
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(shape)
                .background(if (enabled) backgroundColor else backgroundColor.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center
        ) {
            AppIconView(
                icon = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(18.dp),
                tint = if (enabled) tint else tint.copy(alpha = 0.4f)
            )
        }
    }
}

@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val colors = AppTheme.colors
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(AppShapes.input))
            .background(colors.primary),
        contentAlignment = Alignment.Center
    ) {
        AppIconView(
            icon = AppIcon.Download,
            contentDescription = null,
            modifier = Modifier.size(size * 0.52f),
            tint = colors.onPrimary
        )
    }
}
