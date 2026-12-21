package com.example.myapplication.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.myapplication.media.isStreamUrl

@Composable
private fun ImageGridCard(
    imageUrl: String,
    pageUrl: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    var imageSize by remember(imageUrl) { mutableStateOf<Pair<Int, Int>?>(null) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .clickable(onClick = onToggle)
            .padding(4.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            RemoteThumbnail(
                url = imageUrl,
                pageUrl = pageUrl,
                modifier = Modifier.fillMaxWidth(),
                useImageAspectRatio = true,
                onImageSize = { width, height -> imageSize = width to height }
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp),
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { onToggle() },
                    modifier = Modifier.size(36.dp),
                    colors = CheckboxDefaults.colors(
                        uncheckedColor = Color.Transparent, // border when unchecked
                        disabledUncheckedColor = Color.Transparent, // border when disabled & unchecked
                    )
                )
            }
            val size = imageSize
            if (size != null) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                ) {
                    Text(
                        text = "${size.first} × ${size.second}",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
//        Text(
//            text = mediaFileName(imageUrl),
//            maxLines = 1,
//            overflow = TextOverflow.Ellipsis,
//            style = MaterialTheme.typography.labelSmall,
//            modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp)
//        )
    }
}

internal enum class MediaTab { IMAGES, VIDEOS }

@Composable
internal fun MediaPanel(
    images: List<String>,
    videos: List<String>,
    selectedImages: Set<String>,
    selectedVideos: Set<String>,
    selectedTab: MediaTab,
    status: String,
    pageUrl: String,
    onTabSelected: (MediaTab) -> Unit,
    onSelectedImagesChange: (Set<String>) -> Unit,
    onSelectedVideosChange: (Set<String>) -> Unit,
    onDownloadImages: (List<String>) -> Unit,
    onDownloadVideos: (List<String>) -> Unit,
    onScan: () -> Unit,
    onHide: () -> Unit
) {
    Surface(tonalElevation = 3.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (images.isNotEmpty() || selectedTab == MediaTab.IMAGES) {
                    MediaTabChip(
                        label = "Images (${images.size})",
                        selected = selectedTab == MediaTab.IMAGES,
                        onClick = { onTabSelected(MediaTab.IMAGES) }
                    )
                }
                if (videos.isNotEmpty() || selectedTab == MediaTab.VIDEOS) {
                    MediaTabChip(
                        label = "Videos (${videos.size})",
                        selected = selectedTab == MediaTab.VIDEOS,
                        onClick = { onTabSelected(MediaTab.VIDEOS) }
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onScan) {
                    Text("Scan")
                }
                TextButton(onClick = onHide) {
                    Text("Hide")
                }
            }

            if (status.isNotBlank()) {
                Text(
                    text = status,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            if (selectedTab == MediaTab.IMAGES) {
                if (images.isEmpty()) {
                    Text(
                        text = "No images found yet. Log in or open a post, then tap Scan. " +
                            "Thumbnails, ads and profile pictures are filtered out."
                    )
                } else {
                    val selectedList = images.filter { it in selectedImages }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onDownloadImages(selectedList) },
                            enabled = selectedList.isNotEmpty()
                        ) {
                            Text("Download images (${selectedList.size})")
                        }
                        TextButton(
                            onClick = {
                                onSelectedImagesChange(
                                    if (selectedList.size == images.size) {
                                        emptySet()
                                    } else {
                                        images.toSet()
                                    }
                                )
                            }
                        ) {
                            Text(if (selectedList.size == images.size) "Select none" else "Select all")
                        }
                    }

                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalItemSpacing = 8.dp,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(images, key = { it }) { imageUrl ->
                            val checked = imageUrl in selectedImages
                            ImageGridCard(
                                imageUrl = imageUrl,
                                pageUrl = pageUrl,
                                checked = checked,
                                onToggle = {
                                    onSelectedImagesChange(
                                        if (checked) {
                                            selectedImages - imageUrl
                                        } else {
                                            selectedImages + imageUrl
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            } else {
                if (videos.isEmpty()) {
                    Text(
                        text = "No videos found yet. Open a reel or video post, then tap Scan."
                    )
                } else {
                    val downloadableVideos = videos.filterNot { isStreamUrl(it) }
                    val selectedVideoList = downloadableVideos.filter { it in selectedVideos }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onDownloadVideos(selectedVideoList) },
                            enabled = selectedVideoList.isNotEmpty()
                        ) {
                            Text("Download videos (${selectedVideoList.size})")
                        }
                        TextButton(
                            onClick = {
                                onSelectedVideosChange(
                                    if (
                                        selectedVideoList.size == downloadableVideos.size &&
                                        downloadableVideos.isNotEmpty()
                                    ) {
                                        emptySet()
                                    } else {
                                        downloadableVideos.toSet()
                                    }
                                )
                            }
                        ) {
                            Text(
                                if (
                                    selectedVideoList.size == downloadableVideos.size &&
                                    downloadableVideos.isNotEmpty()
                                ) "Select none" else "Select all"
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 230.dp)
                    ) {
                        items(videos, key = { it }) { videoUrl ->
                            val isStream = isStreamUrl(videoUrl)
                            val checked = !isStream && videoUrl in selectedVideos
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isStream) {
                                        onSelectedVideosChange(
                                            if (checked) {
                                                selectedVideos - videoUrl
                                            } else {
                                                selectedVideos + videoUrl
                                            }
                                        )
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    enabled = !isStream,
                                    onCheckedChange = { isChecked ->
                                        onSelectedVideosChange(
                                            if (isChecked) {
                                                selectedVideos + videoUrl
                                            } else {
                                                selectedVideos - videoUrl
                                            }
                                        )
                                    }
                                )
                                Box(
                                    modifier = Modifier
                                        .size(84.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (isStream) "HLS" else "▶",
                                        style = if (isStream) {
                                            MaterialTheme.typography.labelLarge
                                        } else {
                                            MaterialTheme.typography.headlineMedium
                                        },
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                if (isStream) {
                                    Text(
                                        text = "Stream (not directly downloadable)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaTabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(end = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge
        )
    }
}
