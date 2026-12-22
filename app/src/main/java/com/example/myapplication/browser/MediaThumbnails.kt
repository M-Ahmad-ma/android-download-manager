package com.example.myapplication.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import android.webkit.CookieManager
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.myapplication.ui.components.AppIcon
import com.example.myapplication.ui.components.AppIconView
import com.example.myapplication.ui.theme.AppShapes
import com.example.myapplication.ui.theme.AppTheme
import com.example.myapplication.util.TAG
import com.example.myapplication.util.chromeLikeUserAgent
import com.example.myapplication.util.normalizePageUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

private val thumbnailCache = LruCache<String, Bitmap>(64)
private val imageDimensionCache = LruCache<String, Pair<Int, Int>>(64)

private fun loadThumbnailBitmap(
    context: Context,
    url: String,
    pageUrl: String,
    maxDimensionPx: Int = 256
): Bitmap? {
    thumbnailCache.get(url)?.let { return it }
    var conn: HttpURLConnection? = null
    try {
        conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", chromeLikeUserAgent(context))
        if (pageUrl.isNotBlank()) {
            runCatching { conn.setRequestProperty("Referer", normalizePageUrl(pageUrl)) }
        }
        CookieManager.getInstance().getCookie(url)
            ?.takeIf { it.isNotBlank() }
            ?.let { cookie -> runCatching { conn.setRequestProperty("Cookie", cookie) } }
        if (conn.responseCode !in 200..299) {
            Log.v(TAG, "Thumbnail HTTP ${conn.responseCode} for $url")
            return null
        }
        val bytes = conn.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            val limit = 8 * 1024 * 1024
            while (total < limit) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                total += read
            }
            out.toByteArray()
        }
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        imageDimensionCache.put(url, bounds.outWidth to bounds.outHeight)

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDimensionPx ||
            bounds.outHeight / sampleSize > maxDimensionPx
        ) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (bitmap != null) {
            thumbnailCache.put(url, bitmap)
        }
        return bitmap
    } catch (e: Exception) {
        Log.v(TAG, "Thumbnail load failed for $url: ${e.message}")
        return null
    } finally {
        conn?.disconnect()
    }
}

@Composable
fun RemoteThumbnail(
    url: String,
    pageUrl: String,
    modifier: Modifier = Modifier,
    useImageAspectRatio: Boolean = false,
    onImageSize: ((Int, Int) -> Unit)? = null,
    shape: RoundedCornerShape = RoundedCornerShape(AppShapes.thumbnail),
    contentDescription: String = "Image preview"
) {
    val context = LocalContext.current
    val currentOnImageSize by rememberUpdatedState(onImageSize)
    var bitmap by remember(url) { mutableStateOf(thumbnailCache.get(url)) }
    var attempted by remember(url) { mutableStateOf(thumbnailCache.get(url) != null) }
    var aspectRatio by remember(url) {
        val cached = thumbnailCache.get(url)
        mutableStateOf(
            if (cached != null && cached.height > 0) {
                (cached.width.toFloat() / cached.height.toFloat()).coerceIn(0.6f, 1.6f)
            } else {
                1f
            }
        )
    }

    LaunchedEffect(url) {
        imageDimensionCache.get(url)?.let { dims ->
            currentOnImageSize?.invoke(dims.first, dims.second)
        }
        if (!attempted) {
            val loaded = withContext(Dispatchers.IO) {
                loadThumbnailBitmap(context, url, pageUrl)
            }
            bitmap = loaded
            imageDimensionCache.get(url)?.let { dims ->
                currentOnImageSize?.invoke(dims.first, dims.second)
            }
            if (loaded != null && loaded.height > 0) {
                aspectRatio = (loaded.width.toFloat() / loaded.height.toFloat())
                    .coerceIn(0.6f, 1.6f)
            }
            attempted = true
        }
    }

    val boxModifier = if (useImageAspectRatio) {
        modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
    } else {
        modifier
    }

    val colors = AppTheme.colors
    Box(
        modifier = boxModifier
            .clip(shape)
            .background(colors.mediaSurface),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        val state = when {
            bmp != null -> "loaded"
            !attempted -> "loading"
            else -> "error"
        }
        Crossfade(targetState = state, animationSpec = tween(180), label = "thumbnailState") { current ->
            when (current) {
                "loaded" -> {
                    val loaded = bitmap
                    if (loaded != null) {
                        Image(
                            bitmap = loaded.asImageBitmap(),
                            contentDescription = contentDescription,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                "loading" -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = colors.primary
                    )
                }
                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    AppIconView(
                        icon = AppIcon.Image,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        tint = colors.mediaTextSecondary
                    )
                    Text(
                        text = "No preview",
                        style = AppTheme.typography.labelSmall,
                        color = colors.mediaTextSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}
