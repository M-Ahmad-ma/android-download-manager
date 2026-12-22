package com.example.myapplication.ui

import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.download.mediaItemForUrl
import com.example.myapplication.download.rememberMediaDownloader
import com.example.myapplication.media.isLikelyVideoUrl
import com.example.myapplication.ui.components.AppIcon
import com.example.myapplication.ui.components.AppIconView
import com.example.myapplication.ui.components.DownloadProgressCard
import com.example.myapplication.ui.components.IconActionButton
import com.example.myapplication.ui.components.PostSaverTextField
import com.example.myapplication.ui.components.PrimaryButton
import com.example.myapplication.ui.components.SmallIconButton
import com.example.myapplication.ui.components.StatusBadge
import com.example.myapplication.ui.components.StatusTone
import com.example.myapplication.ui.components.SurfaceCard
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme
import com.example.myapplication.util.TAG
import com.example.myapplication.util.normalizePageUrl

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "avif")
private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mov", "mkv")

@Composable
fun DownloadScreen(initialUrl: String, onExit: () -> Unit = {}) {
    val colors = AppTheme.colors
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var url by remember { mutableStateOf(initialUrl) }
    var status by remember { mutableStateOf("") }
    val requestDownloads = rememberMediaDownloader(
        pageUrl = normalizePageUrl(url),
        onStatus = { status = it }
    )

    val normalized = normalizePageUrl(url)
    val isVideo = remember(normalized) { isLikelyVideoUrl(normalized) }
    val extension = remember(normalized) {
        runCatching { Uri.parse(normalized).path?.substringAfterLast('.', "")?.lowercase() }
            .getOrNull()
            ?.takeIf { it.length in 2..5 && it.all { ch -> ch.isLetterOrDigit() } }
    }
    val isImage = extension in IMAGE_EXTENSIONS
    val knownVideo = isVideo || extension in VIDEO_EXTENSIONS
    val fileTypeLabel = when {
        knownVideo -> "Video file"
        isImage -> "Image file"
        extension != null -> "Direct file"
        else -> "Direct link"
    }
    val fileTypeIcon = when {
        knownVideo -> AppIcon.Video
        isImage -> AppIcon.Image
        else -> AppIcon.Link
    }

    fun startDownload() {
        if (url.isBlank()) return
        keyboardController?.hide()
        focusManager.clearFocus()
        Log.d(TAG, "[Route] DownloadScreen: download clicked for '${normalizePageUrl(url)}'")
        val normalizedTarget = normalizePageUrl(url)
        requestDownloads(
            listOf(
                mediaItemForUrl(
                    url = normalizedTarget,
                    isVideo = isLikelyVideoUrl(normalizedTarget),
                    pageUrl = normalizedTarget
                )
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppSpacing.screenHorizontal)
    ) {
        Spacer(Modifier.height(AppSpacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconActionButton(
                icon = AppIcon.ArrowBack,
                contentDescription = "Back to home",
                onClick = onExit,
                showBorder = false,
                containerColor = androidx.compose.ui.graphics.Color.Transparent
            )
            Spacer(Modifier.width(AppSpacing.xs))
            Text(
                text = "Direct download",
                style = AppTheme.typography.titleLarge,
                color = colors.textPrimary
            )
        }

        Spacer(Modifier.height(AppSpacing.lg))
        Text(
            text = "Download a direct file link.",
            style = AppTheme.typography.displayMedium,
            color = colors.textPrimary
        )
        Spacer(Modifier.height(AppSpacing.xs))
        Text(
            text = "Paste a direct image or video URL. PostSaver verifies the file before saving it to your gallery.",
            style = AppTheme.typography.bodyLarge,
            color = colors.textSecondary
        )

        Spacer(Modifier.height(AppSpacing.xl))
        SurfaceCard(
            shape = RoundedCornerShape(AppShapes.largeContainer),
            contentPadding = PaddingValues(AppSpacing.md)
        ) {
            Text(
                text = "FILE URL",
                style = AppTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                color = colors.textSecondary
            )
            Spacer(Modifier.height(AppSpacing.xs))
            PostSaverTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = "https://example.com/media.mp4",
                leadingIcon = AppIcon.Link,
                trailingContent = {
                    if (url.isNotBlank()) {
                        SmallIconButton(
                            icon = AppIcon.Close,
                            contentDescription = "Clear URL",
                            onClick = { url = "" },
                            backgroundColor = colors.surfaceSecondary
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(onGo = { startDownload() })
            )
            Spacer(Modifier.height(AppSpacing.sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIconView(
                    icon = fileTypeIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = colors.primary
                )
                Spacer(Modifier.width(AppSpacing.xs))
                Text(
                    text = fileTypeLabel,
                    style = AppTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (!extension.isNullOrBlank()) {
                    StatusBadge(
                        text = extension.uppercase(),
                        tone = if (knownVideo) StatusTone.PRIMARY else StatusTone.NEUTRAL,
                        icon = if (knownVideo) AppIcon.Video else AppIcon.Image
                    )
                }
            }
            Spacer(Modifier.height(AppSpacing.md))
            PrimaryButton(
                text = "Download file",
                onClick = { startDownload() },
                enabled = url.isNotBlank(),
                icon = AppIcon.Download
            )
        }

        if (status.isNotBlank()) {
            Spacer(Modifier.height(AppSpacing.md))
            DownloadProgressCard(status = status)
        }

        Spacer(Modifier.height(AppSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "Direct links are downloaded as-is, without extracting a page.",
                style = AppTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
        Spacer(Modifier.height(AppSpacing.xxl))
    }
}
