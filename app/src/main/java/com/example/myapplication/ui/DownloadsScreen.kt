package com.example.myapplication.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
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
import com.example.myapplication.ui.components.PrimaryButton
import com.example.myapplication.ui.components.SecondaryButton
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
    var vaultUnlocked by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }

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
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        val granted = hasMediaReadPermission(context)
                        hasPermission = granted
                        if (granted) refreshKey++
                    }
                    Lifecycle.Event.ON_STOP -> {
                        if (selectedTab == DownloadsTab.LOCKED || vaultUnlocked) {
                            selectedTab = DownloadsTab.DOWNLOADS
                            vaultUnlocked = false
                        }
                        if (selectedVaultItem != null) {
                            selectedItem = null
                            selectedVaultItem = null
                        }
                    }
                    else -> Unit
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

    fun requestAuth(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit
    ) {
        BiometricAuth.authenticate(
            context = context,
            title = "Grabbit",
            subtitle = title,
            description = subtitle,
            onSuccess = onSuccess,
            onError = { message -> showMessage(message) }
        )
    }

    fun lockSelectedItems(itemsToLock: List<DownloadedMediaItem>) {
        if (itemsToLock.isEmpty()) return
        val count = itemsToLock.size
        requestAuth(
            title = if (count == 1) "Lock 1 item" else "Lock $count items",
            subtitle = "Confirm fingerprint to move the selected media into the private vault"
        ) {
            scope.launch {
                var moved = 0
                var failed = 0
                var lastError = ""
                itemsToLock.forEach { item ->
                    PrivateVault.lockMedia(context, item)
                        .onSuccess { moved++ }
                        .onFailure { error ->
                            failed++
                            lastError = error.message.orEmpty()
                        }
                }
                selectionMode = false
                selectedUris = emptySet()
                refreshKey++
                val message = when {
                    moved > 0 && failed > 0 -> "Locked $moved item(s) • $failed failed"
                    moved > 0 -> if (moved == 1) "Moved 1 item to Locked" else "Moved $moved items to Locked"
                    else -> lastError.ifBlank { "Could not lock selected media" }
                }
                showMessage(message)
            }
        }
    }

    fun openLockedVault() {
        requestAuth(
            title = "Unlock locked vault",
            subtitle = "Confirm fingerprint to view your locked images and videos"
        ) {
            vaultUnlocked = true
            selectedTab = DownloadsTab.LOCKED
            selectionMode = false
            selectedUris = emptySet()
        }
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
        when {
            selectedTab == DownloadsTab.LOCKED -> {
                selectedTab = DownloadsTab.DOWNLOADS
                vaultUnlocked = false
            }
            selectionMode -> {
                selectionMode = false
                selectedUris = emptySet()
            }
            else -> onExit()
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
            if (selectedTab == DownloadsTab.DOWNLOADS && hasPermission && !items.isNullOrEmpty()) {
                TextActionButton(
                    text = if (selectionMode) "Done" else "Select",
                    onClick = {
                        selectionMode = !selectionMode
                        if (!selectionMode) selectedUris = emptySet()
                    }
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
                onClick = {
                    selectedTab = DownloadsTab.DOWNLOADS
                    vaultUnlocked = false
                    selectionMode = false
                    selectedUris = emptySet()
                }
            )
            DownloadsTabChip(
                label = "Locked",
                count = vaultItems?.size,
                icon = AppIcon.Lock,
                selected = selectedTab == DownloadsTab.LOCKED,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (selectedTab != DownloadsTab.LOCKED || !vaultUnlocked) {
                        openLockedVault()
                    }
                }
            )
        }

        Spacer(Modifier.height(AppSpacing.sm))

        if (selectedTab == DownloadsTab.DOWNLOADS && selectionMode) {
            val mediaItems = items.orEmpty()
            val allSelected = mediaItems.isNotEmpty() && mediaItems.all {
                it.uri.toString() in selectedUris
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.screenHorizontal),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${selectedUris.size} selected",
                    style = AppTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                TextActionButton(
                    text = if (allSelected) "Select none" else "Select all",
                    onClick = {
                        selectedUris = if (allSelected) {
                            emptySet()
                        } else {
                            mediaItems.map { it.uri.toString() }.toSet()
                        }
                    }
                )
            }
            Spacer(Modifier.height(AppSpacing.xs))
            PrimaryButton(
                text = when {
                    selectedUris.isEmpty() -> "Select items to lock"
                    selectedUris.size == 1 -> "Lock 1 item"
                    else -> "Lock ${selectedUris.size} items"
                },
                onClick = {
                    lockSelectedItems(
                        mediaItems.filter { it.uri.toString() in selectedUris }
                    )
                },
                enabled = selectedUris.isNotEmpty(),
                icon = AppIcon.Lock,
                modifier = Modifier.padding(horizontal = AppSpacing.screenHorizontal)
            )
            Spacer(Modifier.height(AppSpacing.sm))
        }

        if (selectedTab == DownloadsTab.LOCKED && !vaultUnlocked) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = AppSpacing.screenHorizontal),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                EmptyState(
                    icon = AppIcon.Lock,
                    title = "Locked vault",
                    message = "Confirm your fingerprint to view locked images and videos.",
                    actionLabel = "Unlock with fingerprint",
                    onAction = { openLockedVault() }
                )
            }
        } else if (selectedTab == DownloadsTab.LOCKED) {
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
                            VaultMediaCard(
                                item = item,
                                onClick = {
                                    selectedVaultItem = item
                                    selectedItem = item.toMediaItem()
                                }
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
                        val uri = item.uri.toString()
                        val isSelected = uri in selectedUris
                        DownloadedMediaCard(
                            item = item,
                            selected = isSelected,
                            selectionMode = selectionMode,
                            onClick = {
                                if (selectionMode) {
                                    selectedUris = if (isSelected) {
                                        selectedUris - uri
                                    } else {
                                        selectedUris + uri
                                    }
                                } else {
                                    selectedVaultItem = null
                                    selectedItem = item
                                }
                            },
                            onLongClick = {
                                selectionMode = true
                                selectedUris = if (uri in selectedUris) {
                                    selectedUris
                                } else {
                                    selectedUris + uri
                                }
                            }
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
private fun SelectionBadge(
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(
                if (selected) colors.primary else colors.mediaBackground.copy(alpha = 0.55f)
            )
            .border(
                width = 1.5.dp,
                color = if (selected) colors.primary else colors.mediaTextPrimary,
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            AppIconView(
                icon = AppIcon.Check,
                contentDescription = "Selected",
                modifier = Modifier.size(16.dp),
                tint = colors.onPrimary
            )
        }
    }
}

@Composable
private fun VideoBadge(
    text: String,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Surface(
        modifier = modifier,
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
                text = text,
                style = AppTheme.typography.labelSmall,
                color = colors.mediaTextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun VaultMediaCard(
    item: VaultItem,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.thumbnail)
    val mediaItem = remember(item.id) { item.toMediaItem() }
    var measuredRatio by remember(item.id) { mutableStateOf<Float?>(null) }
    val aspectRatio = measuredRatio?.coerceIn(0.5f, 2.5f) ?: 1f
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
                item = mediaItem,
                modifier = Modifier.fillMaxSize(),
                onImageSize = { width, height ->
                    if (width > 0 && height > 0) {
                        measuredRatio = width.toFloat() / height.toFloat()
                    }
                }
            )
            if (item.isVideo) {
                VideoBadge(
                    text = "VIDEO",
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(AppSpacing.xs)
                )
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadedMediaCard(
    item: DownloadedMediaItem,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(AppShapes.thumbnail)
    var measuredRatio by remember(item.uri) { mutableStateOf<Float?>(null) }
    val aspectRatio = item.aspectRatio
        ?: measuredRatio?.coerceIn(0.5f, 2.5f)
        ?: 1f
    val isHighlighted = selectionMode && selected
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .clip(shape)
                .background(colors.mediaSurface)
                .border(
                    width = if (isHighlighted) 2.dp else 1.dp,
                    color = if (isHighlighted) colors.primary else colors.mediaBorder,
                    shape = shape
                )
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
            if (selectionMode) {
                SelectionBadge(
                    selected = selected,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(AppSpacing.xs)
                )
            }
            if (item.isVideo) {
                VideoBadge(
                    text = formatDuration(item.durationMs) ?: "VIDEO",
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(AppSpacing.xs)
                )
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

private fun openMediaStream(context: Context, uri: Uri): java.io.InputStream? {
    if (uri.scheme == "file") {
        val path = uri.path ?: return null
        return runCatching { File(path).inputStream() }.getOrNull()
    }
    return runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
}

private fun loadVideoFrame(path: String): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(path)
        retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    } catch (e: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

private fun loadMediaThumbnail(context: Context, item: DownloadedMediaItem): Bitmap? {
    if (item.uri.scheme == "file") {
        val path = item.uri.path
        if (!path.isNullOrBlank()) {
            return runCatching {
                if (item.isVideo) {
                    loadVideoFrame(path)
                } else {
                    decodeSampledFromUri(context, item.uri, 512)
                }
            }.getOrNull()
        }
    }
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
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openMediaStream(context, uri)?.use { stream ->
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
    return openMediaStream(context, uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, options)
    }
}

private fun loadFullImage(context: Context, item: DownloadedMediaItem): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        runCatching {
            val source = if (item.uri.scheme == "file") {
                ImageDecoder.createSource(File(item.uri.path.orEmpty()))
            } else {
                ImageDecoder.createSource(context.contentResolver, item.uri)
            }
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

private fun applyVideoTransform(view: TextureView, videoWidth: Int, videoHeight: Int) {
    if (videoWidth <= 0 || videoHeight <= 0) return
    val viewWidth = view.width
    val viewHeight = view.height
    if (viewWidth <= 0 || viewHeight <= 0) return
    val viewRatio = viewWidth.toFloat() / viewHeight.toFloat()
    val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()
    val matrix = Matrix()
    if (viewRatio > videoRatio) {
        val scale = videoRatio / viewRatio
        matrix.setScale(scale, 1f, viewWidth / 2f, viewHeight / 2f)
    } else {
        val scale = viewRatio / videoRatio
        matrix.setScale(1f, scale, viewWidth / 2f, viewHeight / 2f)
    }
    view.setTransform(matrix)
}

@Composable
private fun VideoPlayer(item: DownloadedMediaItem) {
    val context = LocalContext.current
    val mediaPlayerRef = remember { mutableStateOf<MediaPlayer?>(null) }
    val surfaceRef = remember { mutableStateOf<Surface?>(null) }
    var prepared by remember(item.uri) { mutableStateOf(false) }
    var playing by remember(item.uri) { mutableStateOf(false) }
    var videoError by remember(item.uri) { mutableStateOf(false) }

    fun togglePlayback() {
        val player = mediaPlayerRef.value ?: return
        if (!prepared) return
        runCatching {
            if (player.isPlaying) {
                player.pause()
                playing = false
            } else {
                player.start()
                playing = true
            }
        }.onFailure { videoError = true }
    }

    DisposableEffect(item.uri) {
        onDispose {
            runCatching { mediaPlayerRef.value?.release() }
            mediaPlayerRef.value = null
            runCatching { surfaceRef.value?.release() }
            surfaceRef.value = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { viewContext ->
                TextureView(viewContext).apply {
                    val texture = this
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setOnClickListener { togglePlayback() }
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            runCatching { mediaPlayerRef.value?.release() }
                            runCatching { surfaceRef.value?.release() }
                            val surface = Surface(surfaceTexture)
                            surfaceRef.value = surface
                            val player = MediaPlayer()
                            mediaPlayerRef.value = player
                            try {
                                if (item.uri.scheme == "file") {
                                    player.setDataSource(item.uri.path.orEmpty())
                                } else {
                                    player.setDataSource(viewContext, item.uri)
                                }
                                player.setSurface(surface)
                                player.isLooping = false
                                player.setOnPreparedListener { mp ->
                                    prepared = true
                                    applyVideoTransform(texture, mp.videoWidth, mp.videoHeight)
                                    runCatching { mp.start() }
                                    playing = true
                                }
                                player.setOnVideoSizeChangedListener { mp, _, _ ->
                                    applyVideoTransform(texture, mp.videoWidth, mp.videoHeight)
                                }
                                player.setOnCompletionListener { playing = false }
                                player.setOnErrorListener { _, _, _ ->
                                    videoError = true
                                    playing = false
                                    true
                                }
                                player.prepareAsync()
                            } catch (t: Throwable) {
                                videoError = true
                                runCatching { player.release() }
                                mediaPlayerRef.value = null
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            val mp = mediaPlayerRef.value
                            if (mp != null && prepared) {
                                applyVideoTransform(texture, mp.videoWidth, mp.videoHeight)
                            }
                        }

                        override fun onSurfaceTextureDestroyed(
                            surfaceTexture: SurfaceTexture
                        ): Boolean {
                            runCatching { mediaPlayerRef.value?.release() }
                            mediaPlayerRef.value = null
                            runCatching { surfaceRef.value?.release() }
                            surfaceRef.value = null
                            prepared = false
                            playing = false
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (!prepared && !videoError) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
            }
        }

        if (prepared && !playing && !videoError) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { togglePlayback() },
                contentAlignment = Alignment.Center
            ) {
                AppIconView(
                    icon = AppIcon.Play,
                    contentDescription = "Play video",
                    modifier = Modifier.size(30.dp),
                    tint = Color.White
                )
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
