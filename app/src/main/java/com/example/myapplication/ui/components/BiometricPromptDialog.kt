package com.example.myapplication.ui.components

import android.os.CancellationSignal
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.myapplication.security.BiometricAuth
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme

/**
 * App-themed wrapper shown around the system biometric prompt. It presents Grabbit's
 * branding, lock icon, instructions, and retry/cancel states while the platform handles
 * the actual secure fingerprint verification.
 */
@Composable
internal fun BiometricPromptDialog(
    title: String,
    subtitle: String,
    onCancel: () -> Unit,
    onAuthenticated: () -> Unit
) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    var attempt by remember { mutableIntStateOf(0) }
    var authenticating by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var cancellationSignal by remember { mutableStateOf<CancellationSignal?>(null) }

    fun cancelPrompt() {
        runCatching { cancellationSignal?.cancel() }
        cancellationSignal = null
        onCancel()
    }

    DisposableEffect(Unit) {
        onDispose { runCatching { cancellationSignal?.cancel() } }
    }

    LaunchedEffect(attempt) {
        errorMessage = null
        authenticating = true
        cancellationSignal = BiometricAuth.authenticate(
            context = context,
            title = title,
            subtitle = subtitle,
            onSuccess = {
                authenticating = false
                cancellationSignal = null
                onAuthenticated()
            },
            onError = { message ->
                authenticating = false
                cancellationSignal = null
                if (message.contains("cancel", ignoreCase = true)) {
                    onCancel()
                } else {
                    errorMessage = message
                }
            }
        )
    }

    Dialog(
        onDismissRequest = { cancelPrompt() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.46f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { cancelPrompt() }
                ),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.xl)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                shape = RoundedCornerShape(AppShapes.largeContainer),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border),
                shadowElevation = 12.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpacing.xl, vertical = AppSpacing.xl),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    BrandMark(size = 50.dp)
                    Spacer(Modifier.height(AppSpacing.md))
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(colors.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        AppIconView(
                            icon = AppIcon.Fingerprint,
                            contentDescription = "Fingerprint authentication",
                            modifier = Modifier.size(42.dp),
                            tint = colors.primary
                        )
                    }
                    Spacer(Modifier.height(AppSpacing.md))
                    Text(
                        text = title,
                        style = AppTheme.typography.headlineSmall,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(AppSpacing.xs))
                    Text(
                        text = subtitle,
                        style = AppTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    val error = errorMessage
                    if (error != null) {
                        Spacer(Modifier.height(AppSpacing.md))
                        StatusBanner(
                            message = error,
                            tone = StatusTone.ERROR,
                            icon = AppIcon.Warning
                        )
                    } else if (authenticating) {
                        Spacer(Modifier.height(AppSpacing.md))
                        Text(
                            text = "Follow the fingerprint prompt on your device.",
                            style = AppTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                    Spacer(Modifier.height(AppSpacing.xl))
                    PrimaryButton(
                        text = if (error != null) "Try again" else "Verify fingerprint",
                        onClick = { attempt++ },
                        loading = authenticating,
                        enabled = !authenticating,
                        icon = AppIcon.Fingerprint
                    )
                    Spacer(Modifier.height(AppSpacing.xs))
                    SecondaryButton(
                        text = "Cancel",
                        onClick = { cancelPrompt() }
                    )
                }
            }
        }
    }
}
