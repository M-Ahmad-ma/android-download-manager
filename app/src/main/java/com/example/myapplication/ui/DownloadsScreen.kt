package com.example.myapplication.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import android.view.ViewGroup
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.core.content.FileProvider
import com.example.myapplication.download.DownloadedMediaItem
import com.example.myapplication.download.PrivateVault
import com.example.myapplication.download.VaultItem
import com.example.myapplication.download.hasMediaReadPermission
import com.example.myapplication.download.queryDownloadedMedia
import com.example.myapplication.download.requiredMediaReadPermissions
import com.example.myapplication.security.BiometricAuth
import com.example.myapplication.ui.components.AppIcon
import com.example.myapplication.ui.components.AppIconView
import com.example.myapplication.ui.components.EmptyState
import com.example.myapplication.ui.components.IconActionButton
import com.example.myapplication.ui.components.SecondaryButton
import com.example.myapplication.ui.components.SmallIconButton
import com.example.myapplication.ui.components.TextActionButton
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppSpacing
import com.example.myapplication.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DownloadsTab { DOWNLOADS, LOCKED }

@Composable
fun DownloadsScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    val scope = rememberCoroutineScope()
    var hasPermission by remember { mutableStateOf(hasMediaReadPermission(context)) }
    var permissionDenied by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<DownloadedMediaItem>?>(null) }
    var vaultItems by remember { mutableStateOf<List<VaultItem>?>(null) }
    var selectedTab by remember { mutableStateOf(DownloadsTab.DOWNLOADS) }
    var refreshKey by remember { mutableStateOf(0) }
    var selectedItem by remember { mutableStateOf<DownloadedMediaItem?>(null) }
    var selectedVaultItem by remember { mutableStateOf<VaultItem?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val granted = hasMediaReadPermission(context)
        hasPermission = granted
        permissionDenied = !granted
        if (granted) refreshKey++
    }

    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val granted = hasMediaReadPermission(context)
                    hasPermission = granted
                    if (granted) refreshKey++
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    LaunchedEffect(hasPermission, refreshKey) {
        if (!hasPermission) {
            items = emptyList()
            return@LaunchedEffect
        }
        items = null
        items = queryDownloadedMedia(context)
    }

    LaunchedEffect(refreshKey) {
        vaultItems = PrivateVault.listItems(context)
    }

    fun showMessage(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun lockMediaItem(item: DownloadedMediaItem) {
        BiometricAuth.authenticate(
            context = context,
            title = "Lock media",
            subtitle = "Confirm fingerprint to move this item to the private vault",
            onSuccess = {
                scope.launch {
                    PrivateVault.lockMedia(context, item)
                        .onSuccess {
                            refreshKey++
                            showMessage("Moved to Locked")
                        }
                        .onFailure { error ->
                            showMessage(error.message ?: "Could not lock this item")
                        }
                }
            },
            onError = { message -> showMessage(message) }
        )
    }

    fun openVaultItem(item: VaultItem) {
        BiometricAuth.authenticate(
            context = context,
            title = if (item.isVideo) "Unlock video" else "Unlock image",
            subtitle = "Confirm fingerprint to view this locked item",
            onSuccess = {
                selectedVaultItem = item
                selectedItem = item.toMediaItem()
            },
            onError = { message -> showMessage(message) }
        )
    }

    fun unlockVaultItem(item: VaultItem) {
        scope.launch {
            PrivateVault.unlockItem(context, item)
                .onSuccess {
                    selectedItem = null
                    selectedVaultItem = null
                    refreshKey++
                    showMessage("Moved back to gallery")
                }
                .onFailure { error ->
                    showMessage(error.message ?: "Could not unlock this item")
                }
        }
    }

    BackHandler {
        if (selectedTab == DownloadsTab.LOCKED) {
            selectedTab = DownloadsTab.DOWNLOADS
        } else {
            onExit()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.height(AppSpacing.xs))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.screenHorizontal),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconActionButton(
                icon = AppIcon.ArrowBack,
                contentDescription = "Back to home",
                onClick = onExit,
                showBorder = false,
                containerColor = Color.Transparent
            )
            Spacer(Modifier.width(AppSpacing.xs))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (selectedTab == DownloadsTab.LOCKED) "Locked media" else "Downloads",
                    style = AppTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                Text(
                    text = if (selectedTab == DownloadsTab.LOCKED) {
                        "Protected with fingerprint"
                    } else {
                        "Saved with Grabbit"
                    },
                    style = AppTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            if (selectedTab == DownloadsTab.LOCKED || hasPermission) {
                IconActionButton(
                    icon = AppIcon.Refresh,
                    contentDescription = "Refresh media",
                    onClick = { refreshKey++ },
                    containerColor = colors.surfaceSecondary,
                    showBorder = false
                )
            }
        }

        Spacer(Modifier.height(AppSpacing.xs))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.screenHorizontal),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)
        ) {
            DownloadsTabChip(
                label = "Downloads",
                count = items?.size,
                icon = AppIcon.Image,
                selected = selectedTab == DownloadsTab.DOWNLOADS,
                modifier = Modifier.weight(1f),
                onClick = { selectedTab = DownloadsTab.DOWNLOADS }
            )
            DownloadsTabChip(
                label = "Locked",
                count = vaultItems?.size,
                icon = AppIcon.Lock,
                selected = selectedTab == DownloadsTab.LOCKED,
                modifier = Modifier.weight(1f),
                onClick = { selectedTab = DownloadsTab.LOCKED }
            )
        }

        Spacer(Modifier.height(AppSpacing.sm))

        if (selectedTab == DownloadsTab.LOCKED) {
            when {
                vaultItems == null -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.primary, strokeWidth = 2.5.dp)
                    }
                }
                vaultItems.isNullOrEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = AppSpacing.screenHorizontal),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        EmptyState(
                            icon = AppIcon.Lock,
                            title = "No locked media",
                            message = "Lock images or videos from your downloads. Locked items are removed from the gallery and need your fingerprint to open.",
                            actionLabel = "Go to downloads",
                            onAction = { selectedTab = DownloadsTab.DOWNLOADS }
                        )
                    }
                }
                else -> {
                    val locked = vaultItems.orEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpacing.screenHorizontal),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${locked.size} locked item${if (locked.size == 1) "" else "s"}",
                            style = AppTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                            color = colors.textSecondary
                        )
                    }
                    Spacer(Modifier.height(AppSpacing.xs))
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = AppSpacing.screenHorizontal,
                            end = AppSpacing.screenHorizontal,
                            bottom = AppSpacing.xxl
                        ),
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                        verticalItemSpacing = AppSpacing.sm
                    ) {
                        items(locked, key = { it.id }) { item ->
                            LockedMediaCard(
                                item = item,
                                onClick = { openVaultItem(item) }
                            )
                        }
                    }
                }
            }
        } else when {
            !hasPermission -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = AppSpacing.screenHorizontal),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyState(
                        icon = AppIcon.Image,
                        title = "See your downloads",
                        message = if (permissionDenied) {
                            "Media access was denied. Allow access to see images and videos saved by Grabbit."
                        } else {
                            "Allow access to photos and videos so Grabbit can show media saved in Pictures/Grabbit and Movies/Grabbit."
                        },
                        actionLabel = "Allow access",
                        onAction = { permissionLauncher.launch(requiredMediaReadPermissions()) }
                    )
                    if (permissionDenied) {
                        TextActionButton(
                            text = "Open app settings",
                            onClick = { openAppSettings(context) }
                        )
                    }
                }
            }
            items == null -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = colors.primary, strokeWidth = 2.5.dp)
                }
            }
            items.isNullOrEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = AppSpacing.screenHorizontal),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyState(
                        icon = AppIcon.Download,
                        title = "No downloads yet",
                        message = "Images and videos you save with Grabbit will appear here."
                    )
                }
            }
            else -> {
                val mediaItems = items.orEmpty()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpacing.screenHorizontal),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${mediaItems.size} item${if (mediaItems.size == 1) "" else "s"}",
                        style = AppTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                        color = colors.textSecondary
                    )
                }
                Spacer(Modifier.height(AppSpacing.xs))
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AppSpacing.screenHorizontal,
                        end = AppSpacing.screenHorizontal,
                        bottom = AppSpacing.xxl
                    ),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                    verticalItemSpacing = AppSpacing.sm
                ) {
                    items(mediaItems, key = { it.uri.toString() }) { item ->
                        DownloadedMediaCard(
                            item = item,
                            onClick = {
                                selectedVaultItem = null
                                selectedItem = item
                            },
                            onLock = { lockMediaItem(item) }
                        )
                    }
                }
            }
        }
    }

    selectedItem?.let { item ->
        val vaultItem = selectedVaultItem
        MediaViewerDialog(
            item = item,
            onDismiss = {
                selectedItem = null
                selectedVaultItem = null
            },
            onUnlock = vaultItem?.let { locked -> { unlockVaultItem(locked) } }
        )
    }
}

@Composable
private fun DownloadsTabChip(
    label: String,
    count: Int?,
    icon: AppIcon,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(AppShapes.input))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(AppShapes.input),
        color = if (selected) colors.primary else colors.surfaceSecondary
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            AppIconView(
                icon = icon,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = if (selected) colors.onPrimary else colors.textSecondary
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (count != null) "$label ($count)" else label,
                style = AppTheme.typography.labelMedium,
                color = if (selected) colors.onPrimary else colors.textSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LockedMediaCard(
    item: VaultItem,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.thumbnail)
    val title = if (item.isVideo) "Locked video" else "Locked image"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .background(colors.mediaSurface)
                .border(1.dp, colors.mediaBorder, shape),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AppIconView(
                    icon = AppIcon.Lock,
                    contentDescription = "Locked media",
                    modifier = Modifier.size(30.dp),
                    tint = colors.mediaTextPrimary
                )
                Spacer(Modifier.height(AppSpacing.xxs))
                Text(
                    text = "Tap to unlock",
                    style = AppTheme.typography.labelSmall,
                    color = colors.mediaTextSecondary
                )
            }
        }
        Spacer(Modifier.height(AppSpacing.xs))
        Text(
            text = title,
            style = AppTheme.typography.bodyMedium,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Text(
            text = "${formatMediaSize(item.sizeBytes)} • ${formatMediaDate(item.dateAddedSeconds)}",
            style = AppTheme.typography.bodySmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun DownloadedMediaCard(
    item: DownloadedMediaItem,
    onClick: () -> Unit,
    onLock: () -> Unit
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.thumbnail)
    var measuredRatio by remember(item.uri) { mutableStateOf<Float?>(null) }
    val aspectRatio = item.aspectRatio
        ?: measuredRatio?.coerceIn(0.5f, 2.5f)
        ?: 1f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .clip(shape)
                .background(colors.mediaSurface)
                .border(1.dp, colors.mediaBorder, shape)
        ) {
            DownloadedThumbnail(
                item = item,
                modifier = Modifier.fillMaxSize(),
                onImageSize = { width, height ->
                    if (width > 0 && height > 0) {
                        measuredRatio = width.toFloat() / height.toFloat()
                    }
                }
            )
            SmallIconButton(
                icon = AppIcon.Lock,
                contentDescription = "Lock ${item.displayName}",
                onClick = onLock,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(AppSpacing.xxs),
                tint = colors.mediaTextPrimary,
                backgroundColor = colors.mediaBackground.copy(alpha = 0.72f)
            )
            if (item.isVideo) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(AppSpacing.xs),
                    shape = RoundedCornerShape(AppShapes.smallControl),
                    color = colors.mediaBackground.copy(alpha = 0.78f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIconView(
                            icon = AppIcon.Play,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = colors.mediaTextPrimary
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = formatDuration(item.durationMs) ?: "VIDEO",
                            style = AppTheme.typography.labelSmall,
                            color = colors.mediaTextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(AppSpacing.xs))
        Text(
            text = item.displayName,
            style = AppTheme.typography.bodyMedium,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Text(
            text = "${formatMediaSize(item.sizeBytes)} • ${formatMediaDate(item.dateAddedSeconds)}",
            style = AppTheme.typography.bodySmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun DownloadedThumbnail(
    item: DownloadedMediaItem,
    modifier: Modifier = Modifier,
    onImageSize: ((Int, Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    val bitmap by produceState<Bitmap?>(initialValue = null, item.uri, item.isVideo) {
        value = withContext(Dispatchers.IO) { loadMediaThumbnail(context, item) }
    }
    val thumb = bitmap
    LaunchedEffect(thumb) {
        if (thumb != null) onImageSize?.invoke(thumb.width, thumb.height)
    }
    Box(
        modifier = modifier.background(colors.mediaSurface),
        contentAlignment = Alignment.Center
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb.asImageBitmap(),
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AppIconView(
                icon = if (item.isVideo) AppIcon.Video else AppIcon.Image,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = colors.mediaTextSecondary
            )
        }
    }
}

private fun loadMediaThumbnail(context: Context, item: DownloadedMediaItem): Bitmap? {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching {
            resolver.loadThumbnail(item.uri, Size(512, 512), null)
        }.getOrNull()?.let { return it }
    }
    return runCatching {
        if (item.isVideo) {
            @Suppress("DEPRECATION")
            MediaStore.Video.Thumbnails.getThumbnail(
                resolver,
                item.id,
                MediaStore.Video.Thumbnails.MINI_KIND,
                null
            )
        } else {
            decodeSampledFromUri(context, item.uri, 512)
        }
    }.getOrNull()
}

private fun decodeSampledFromUri(context: Context, uri: Uri, requestedSize: Int): Bitmap? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    } ?: return null
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > requestedSize * 2 ||
        bounds.outHeight / sampleSize > requestedSize * 2
    ) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return resolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, options)
    }
}

private fun loadFullImage(context: Context, item: DownloadedMediaItem): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, item.uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val maxSide = 2048
                if (width > maxSide || height > maxSide) {
                    val scale = minOf(
                        maxSide.toFloat() / width.toFloat(),
                        maxSide.toFloat() / height.toFloat()
                    )
                    decoder.setTargetSize(
                        (width * scale).toInt().coerceAtLeast(1),
                        (height * scale).toInt().coerceAtLeast(1)
                    )
                }
            }
        }.getOrNull()?.let { return it }
    }
    return runCatching { decodeSampledFromUri(context, item.uri, 2048) }.getOrNull()
}

@Composable
private fun MediaViewerDialog(
    item: DownloadedMediaItem,
    onDismiss: () -> Unit,
    onUnlock: (() -> Unit)? = null
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (item.isVideo) {
                VideoPlayer(item = item)
            } else {
                FullImageView(item = item)
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = AppSpacing.xs, vertical = AppSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconActionButton(
                    icon = AppIcon.Close,
                    contentDescription = "Close preview",
                    onClick = onDismiss,
                    containerColor = Color.Black.copy(alpha = 0.55f),
                    showBorder = false,
                    tint = Color.White
                )
                Spacer(Modifier.width(AppSpacing.xs))
                Text(
                    text = item.displayName,
                    style = AppTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onUnlock != null) {
                    IconActionButton(
                        icon = AppIcon.LockOpen,
                        contentDescription = "Move back to gallery",
                        onClick = onUnlock,
                        containerColor = Color.Black.copy(alpha = 0.55f),
                        showBorder = false,
                        tint = Color.White
                    )
                    Spacer(Modifier.width(AppSpacing.xxs))
                }
                IconActionButton(
                    icon = AppIcon.OpenExternal,
                    contentDescription = "Open with another app",
                    onClick = { openExternally(context, item) },
                    containerColor = Color.Black.copy(alpha = 0.55f),
                    showBorder = false,
                    tint = Color.White
                )
            }
        }
    }
}

@Composable
private fun FullImageView(item: DownloadedMediaItem) {
    val context = LocalContext.current
    var loaded by remember(item.uri) { mutableStateOf(false) }
    val bitmap by produceState<Bitmap?>(initialValue = null, item.uri) {
        value = withContext(Dispatchers.IO) { loadFullImage(context, item) }
        loaded = true
    }
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val image = bitmap
        when {
            image != null -> {
                Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            !loaded -> {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
            }
            else -> {
                Column(
                    modifier = Modifier.padding(horizontal = AppSpacing.xl),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Could not open this image in Grabbit",
                        style = AppTheme.typography.titleSmall,
                        color = Color.White
                    )
                    Spacer(Modifier.height(AppSpacing.sm))
                    SecondaryButton(
                        text = "Open with another app",
                        onClick = { openExternally(context, item) },
                        icon = AppIcon.OpenExternal
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoPlayer(item: DownloadedMediaItem) {
    val context = LocalContext.current
    val videoViewRef = remember { mutableStateOf<VideoView?>(null) }
    var videoError by remember(item.uri) { mutableStateOf(false) }
    AndroidView(
        factory = { viewContext ->
            VideoView(viewContext).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(android.graphics.Color.BLACK)
                setVideoURI(item.uri)
                val controller = MediaController(viewContext)
                controller.setAnchorView(this)
                setMediaController(controller)
                setOnPreparedListener { mediaPlayer ->
                    mediaPlayer.isLooping = false
                    start()
                }
                setOnErrorListener { _, _, _ ->
                    videoError = true
                    true
                }
                videoViewRef.value = this
            }
        },
        modifier = Modifier.fillMaxSize()
    )
    DisposableEffect(item.uri) {
        onDispose {
            runCatching { videoViewRef.value?.stopPlayback() }
        }
    }
    if (videoError) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.86f)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.padding(horizontal = AppSpacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Could not play this video in Grabbit",
                    style = AppTheme.typography.titleSmall,
                    color = Color.White
                )
                Spacer(Modifier.height(AppSpacing.sm))
                SecondaryButton(
                    text = "Open with another app",
                    onClick = { openExternally(context, item) },
                    icon = AppIcon.OpenExternal
                )
            }
        }
    }
}

private fun openExternally(context: Context, item: DownloadedMediaItem) {
    val mimeType = item.mimeType.takeIf { it.isNotBlank() }
        ?: if (item.isVideo) "video/*" else "image/*"
    val shareUri = if (item.uri.scheme == "file") {
        val file = item.uri.path?.let(::File)
        if (file != null && file.exists()) {
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrNull() ?: item.uri
        } else {
            item.uri
        }
    } else {
        item.uri
    }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(shareUri, mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(intent) }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    )
    runCatching { context.startActivity(intent) }
}

private fun formatMediaSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L ->
        String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L ->
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

private fun formatMediaDate(seconds: Long): String =
    SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(seconds * 1000L))

private fun formatDuration(durationMs: Long?): String? {
    if (durationMs == null || durationMs <= 0) return null
    val totalSeconds = durationMs / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}
