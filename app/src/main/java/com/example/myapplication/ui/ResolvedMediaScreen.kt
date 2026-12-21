package com.example.myapplication.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.myapplication.browser.RemoteThumbnail
import com.example.myapplication.download.rememberMediaDownloader
import com.example.myapplication.resolver.MediaKind
import com.example.myapplication.resolver.ResolvedMediaItem
import com.example.myapplication.resolver.ResolvedPost
import com.example.myapplication.util.redactUrlForLog

private fun formatByteSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return when {
        bytes >= 1024L * 1024L * 1024L -> String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        mb >= 1.0 -> String.format("%.1f MB", mb)
        bytes >= 1024L -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }
}

private fun videoSelectionKey(item: ResolvedMediaItem): String =
    item.ytDlpSpec?.let { spec ->
        "ytdlp:${spec.formatSelector}:${spec.expectedHeight ?: "?"}"
    } ?: item.url

@Composable
fun ResolvedMediaScreen(
    post: ResolvedPost,
    onExit: () -> Unit,
    onOpenBrowser: (String) -> Unit
) {
    val images = remember(post) { post.media.filter { it.kind == MediaKind.IMAGE } }
    val videos = remember(post) { post.media.filter { it.kind == MediaKind.VIDEO } }
    var selectedVideoKey by remember(post) {
        mutableStateOf(videos.firstOrNull()?.let(::videoSelectionKey))
    }
    var selectedImageUrls by remember(post) {
        mutableStateOf(images.map { it.url }.toSet())
    }
    var status by remember(post) { mutableStateOf("") }
    val requestDownloads = rememberMediaDownloader(
        pageUrl = post.canonicalUrl,
        onStatus = { status = it }
    )

    BackHandler { onExit() }

    val selectedItems: List<ResolvedMediaItem> = buildList {
        videos.firstOrNull { videoSelectionKey(it) == selectedVideoKey }?.let { add(it) }
        addAll(images.filter { it.url in selectedImageUrls })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onExit) { Text("Home") }
            Spacer(modifier = Modifier.weight(1f))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = post.site.displayName,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        val previewUrl = post.thumbnailUrl
            ?: images.firstOrNull()?.url
            ?: post.media.firstOrNull()?.url
        if (!previewUrl.isNullOrBlank()) {
            var previewSize by remember(previewUrl) { mutableStateOf<Pair<Int, Int>?>(null) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .padding(top = 4.dp)
            ) {
                RemoteThumbnail(
                    url = previewUrl,
                    pageUrl = post.canonicalUrl,
                    modifier = Modifier.fillMaxSize(),
                    onImageSize = { width, height -> previewSize = width to height }
                )
                if (images.isNotEmpty()) {
                    val previewWidth = images.firstOrNull()?.width ?: previewSize?.first
                    val previewHeight = images.firstOrNull()?.height ?: previewSize?.second
                    if (previewWidth != null && previewHeight != null) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp),
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                        ) {
                            Text(
                                text = "$previewWidth × $previewHeight",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = post.title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 12.dp)
        )
        if (!post.author.isNullOrBlank()) {
            Text(
                text = post.author,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        if (!post.description.isNullOrBlank()) {
            Text(
                text = post.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = redactUrlForLog(post.canonicalUrl),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        if (videos.isNotEmpty()) {
            Text(
                text = if (videos.size > 1) "Choose video format" else "Video",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
            )
            videos.forEach { item ->
                val selectionKey = videoSelectionKey(item)
                val selected = selectionKey == selectedVideoKey
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        )
                        .clickable { selectedVideoKey = selectionKey }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = { selectedVideoKey = selectionKey }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val resolutionText = when {
                            item.width != null && item.height != null ->
                                "${item.width} × ${item.height}"
                            item.height != null -> "${item.height}p"
                            else -> null
                        }
                        val details = listOfNotNull(resolutionText, item.sizeBytes?.let(::formatByteSize))
                            .joinToString(" • ")
                        if (details.isNotBlank()) {
                            Text(
                                text = details,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (images.isNotEmpty()) {
            Text(
                text = if (images.size > 1) "Images in this post" else "Image",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
            )
            images.forEach { item ->
                val checked = item.url in selectedImageUrls
                var loadedImageSize by remember(item.url) {
                    mutableStateOf<Pair<Int, Int>?>(null)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .clickable {
                            selectedImageUrls = if (checked) {
                                selectedImageUrls - item.url
                            } else {
                                selectedImageUrls + item.url
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { isChecked ->
                            selectedImageUrls = if (isChecked) {
                                selectedImageUrls + item.url
                            } else {
                                selectedImageUrls - item.url
                            }
                        }
                    )
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(6.dp))
                    ) {
                        RemoteThumbnail(
                            url = item.url,
                            pageUrl = post.canonicalUrl,
                            modifier = Modifier.size(52.dp),
                            onImageSize = { width, height ->
                                loadedImageSize = width to height
                            }
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp)
                    ) {
                        Text(text = item.label, style = MaterialTheme.typography.bodyMedium)
                        val resolvedWidth = item.width ?: loadedImageSize?.first
                        val resolvedHeight = item.height ?: loadedImageSize?.second
                        val resolution = when {
                            resolvedWidth != null && resolvedHeight != null ->
                                "${resolvedWidth} × ${resolvedHeight}"
                            resolvedHeight != null -> "${resolvedHeight}p"
                            else -> null
                        }
                        val details = listOfNotNull(
                            resolution,
                            item.sizeBytes?.let(::formatByteSize),
                            item.mimeType
                        ).joinToString(" • ")
                        if (details.isNotBlank()) {
                            Text(
                                text = details,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        Button(
            onClick = { requestDownloads(selectedItems) },
            enabled = selectedItems.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
        ) {
            Text(
                when {
                    selectedItems.size > 1 -> "Download ${selectedItems.size} files"
                    selectedItems.firstOrNull()?.kind == MediaKind.VIDEO -> "Download video"
                    else -> "Download image"
                }
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            TextButton(onClick = { onOpenBrowser(post.canonicalUrl) }) {
                Text("Open page in browser")
            }
        }

        if (status.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Text(
                    text = status,
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
