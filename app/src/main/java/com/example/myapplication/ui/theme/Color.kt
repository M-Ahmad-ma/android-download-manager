package com.example.myapplication.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Central semantic color tokens for PostSaver.
 * Composables must reference AppTheme.colors instead of hardcoded hex values.
 */
data class AppColors(
    val primary: Color,
    val primaryDark: Color,
    val primaryContainer: Color,
    val onPrimary: Color,
    val onPrimaryContainer: Color,

    val background: Color,
    val surface: Color,
    val surfaceSecondary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val border: Color,

    val success: Color,
    val warning: Color,
    val error: Color,
    val successContainer: Color,
    val warningContainer: Color,
    val errorContainer: Color,
    val onSuccess: Color,
    val onWarning: Color,
    val onError: Color,

    // Dark surfaces used for media previews and gallery cards.
    val mediaBackground: Color,
    val mediaSurface: Color,
    val mediaElevated: Color,
    val mediaTextPrimary: Color,
    val mediaTextSecondary: Color,
    val mediaBorder: Color,

    val scrim: Color,
    val transparent: Color
)

val PostSaverLightColors = AppColors(
    primary = Color(0xFF6654E8),
    primaryDark = Color(0xFF4938C6),
    primaryContainer = Color(0xFFEEEAFE),
    onPrimary = Color(0xFFFFFFFF),
    onPrimaryContainer = Color(0xFF3A2CA8),

    background = Color(0xFFF7F7FB),
    surface = Color(0xFFFFFFFF),
    surfaceSecondary = Color(0xFFF0F0F6),
    textPrimary = Color(0xFF171827),
    textSecondary = Color(0xFF85869A),
    border = Color(0xFFE9E8F0),

    success = Color(0xFF20A879),
    warning = Color(0xFFE5A13C),
    error = Color(0xFFE05252),
    successContainer = Color(0xFFE8F7F1),
    warningContainer = Color(0xFFFDF3E4),
    errorContainer = Color(0xFFFCECEC),
    onSuccess = Color(0xFFFFFFFF),
    onWarning = Color(0xFFFFFFFF),
    onError = Color(0xFFFFFFFF),

    mediaBackground = Color(0xFF10111A),
    mediaSurface = Color(0xFF1C1D2A),
    mediaElevated = Color(0xFF27283A),
    mediaTextPrimary = Color(0xFFFFFFFF),
    mediaTextSecondary = Color(0xFFA5A6B8),
    mediaBorder = Color(0xFF303145),

    scrim = Color(0x66000000),
    transparent = Color(0x00000000)
)

val LocalAppColors = staticCompositionLocalOf { PostSaverLightColors }
