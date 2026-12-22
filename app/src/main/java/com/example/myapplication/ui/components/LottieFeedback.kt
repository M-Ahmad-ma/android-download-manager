package com.example.myapplication.ui.components

import android.content.Context
import android.provider.Settings
import androidx.annotation.RawRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.example.myapplication.ui.theme.AppTheme

private fun systemAnimationsEnabled(context: Context): Boolean {
    val scale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }.getOrDefault(1f)
    return scale > 0.01f
}

/**
 * Small wrapper around Lottie Compose that:
 * - uses raw-res JSON assets bundled in the app
 * - respects the system animator duration scale (reduced motion fallback)
 * - supports loop/one-shot playback and optional restart key
 */
@Composable
fun LottieFeedback(
    @RawRes animationRes: Int,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    iterations: Int = LottieConstants.IterateForever,
    restartKey: Any? = Unit,
    fallbackIcon: AppIcon? = null,
    fallbackTint: Color = AppTheme.colors.primary
) {
    val context = LocalContext.current
    val animationsEnabled = remember { systemAnimationsEnabled(context) }

    key(restartKey) {
        val composition by rememberLottieComposition(
            spec = LottieCompositionSpec.RawRes(animationRes)
        )
        val readyComposition = composition
        if (!animationsEnabled || readyComposition == null) {
            if (fallbackIcon != null) {
                Box(modifier = modifier, contentAlignment = Alignment.Center) {
                    AppIconView(
                        icon = fallbackIcon,
                        contentDescription = contentDescription,
                        modifier = Modifier.fillMaxSize(0.42f),
                        tint = fallbackTint
                    )
                }
            }
        } else {
            val progress by animateLottieCompositionAsState(
                composition = readyComposition,
                iterations = iterations
            )
            // Hold the final pose just inside the end frame so one-shot animations
            // remain visible after completion instead of disappearing at progress == 1.
            val displayProgress = if (iterations == LottieConstants.IterateForever) {
                progress
            } else {
                progress.coerceIn(0f, 0.98f)
            }
            LottieAnimation(
                composition = readyComposition,
                progress = { displayProgress },
                modifier = modifier.semantics {
                    if (!contentDescription.isNullOrBlank()) {
                        this.contentDescription = contentDescription
                    }
                },
                contentScale = ContentScale.Fit
            )
        }
    }
}
