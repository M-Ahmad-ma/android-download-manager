package com.example.myapplication.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

private val PostSaverColorScheme = lightColorScheme(
    primary = PostSaverLightColors.primary,
    onPrimary = PostSaverLightColors.onPrimary,
    primaryContainer = PostSaverLightColors.primaryContainer,
    onPrimaryContainer = PostSaverLightColors.onPrimaryContainer,
    secondary = PostSaverLightColors.primaryDark,
    onSecondary = PostSaverLightColors.onPrimary,
    secondaryContainer = PostSaverLightColors.primaryContainer,
    onSecondaryContainer = PostSaverLightColors.onPrimaryContainer,
    tertiary = PostSaverLightColors.success,
    onTertiary = PostSaverLightColors.onSuccess,
    background = PostSaverLightColors.background,
    onBackground = PostSaverLightColors.textPrimary,
    surface = PostSaverLightColors.surface,
    onSurface = PostSaverLightColors.textPrimary,
    surfaceVariant = PostSaverLightColors.surfaceSecondary,
    onSurfaceVariant = PostSaverLightColors.textSecondary,
    outline = PostSaverLightColors.border,
    outlineVariant = PostSaverLightColors.border,
    error = PostSaverLightColors.error,
    onError = PostSaverLightColors.onError,
    errorContainer = PostSaverLightColors.errorContainer,
    onErrorContainer = PostSaverLightColors.error,
    surfaceTint = PostSaverLightColors.primary,
    scrim = PostSaverLightColors.scrim
)

object AppTheme {
    val colors: AppColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAppColors.current

    val typography: androidx.compose.material3.Typography
        @Composable
        @ReadOnlyComposable
        get() = MaterialTheme.typography

    val shapes: androidx.compose.material3.Shapes
        @Composable
        @ReadOnlyComposable
        get() = MaterialTheme.shapes
}

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalAppColors provides PostSaverLightColors) {
        MaterialTheme(
            colorScheme = PostSaverColorScheme,
            typography = PostSaverTypography,
            shapes = AppMaterialShapes,
            content = content
        )
    }
}
