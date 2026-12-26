package com.example.myapplication.clipboard

import android.accessibilityservice.AccessibilityService
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import com.example.myapplication.R
import com.example.myapplication.download.DownloadService
import com.example.myapplication.download.mediaItemForUrl
import com.example.myapplication.media.isLikelyImageUrl
import com.example.myapplication.media.isLikelyVideoUrl
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.extractUrlFromText
import com.example.myapplication.util.redactUrlForLog
import java.util.Locale

/**
 * Experimental clipboard watcher. When accessibility is enabled, listens for copied
 * image/video URLs and shows a small downloadable sheet overlay above the current app.
 */
class ClipboardAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var clipboardManager: ClipboardManager? = null
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var lastHandledUrl: String? = null
    private var lastHandledAt = 0L
    private val dismissRunnable = Runnable { dismissOverlay() }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        handler.post { handleClipboardChanged() }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        AppLog.i(AREA, "Accessibility clipboard watcher connected")
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { clipboardManager?.removePrimaryClipChangedListener(clipListener) }
        dismissOverlay()
        AppLog.i(AREA, "Accessibility clipboard watcher destroyed")
        super.onDestroy()
    }

    private fun handleClipboardChanged() {
        val manager = clipboardManager ?: return
        val clip = runCatching { manager.primaryClip }.getOrNull() ?: return
        if (clip.itemCount <= 0) return
        val text = runCatching { clip.getItemAt(0).coerceToText(this)?.toString() }
            .getOrNull()
            ?.trim()
            .orEmpty()
        if (text.isEmpty()) return
        val url = extractUrlFromText(text)?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return
        val mediaType = detectDirectMedia(url) ?: return
        val now = System.currentTimeMillis()
        if (url == lastHandledUrl && now - lastHandledAt < 3_000L) return
        lastHandledUrl = url
        lastHandledAt = now
        AppLog.i(AREA, "Detected copied ${mediaType.label} link: ${redactUrlForLog(url)}")
        showOverlay(url, mediaType)
    }

    private fun detectDirectMedia(url: String): CopiedMediaType? {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val extension = uri.path?.substringAfterLast('.', "")?.lowercase(Locale.US).orEmpty()
        val isVideo = extension in VIDEO_EXTENSIONS || isLikelyVideoUrl(url)
        val isImage = extension in IMAGE_EXTENSIONS || isLikelyImageUrl(url)
        return when {
            isVideo -> CopiedMediaType.Video
            isImage -> CopiedMediaType.Image
            else -> null
        }
    }

    private fun showOverlay(url: String, mediaType: CopiedMediaType) {
        dismissOverlay()
        val wm = windowManager ?: return
        val view = runCatching {
            LayoutInflater.from(this).inflate(R.layout.view_clipboard_overlay, null)
        }.getOrNull() ?: return
        val host = runCatching { Uri.parse(url).host?.removePrefix("www.") }
            .getOrNull()
            ?.ifBlank { "copied link" }
            ?: "copied link"
        val title = view.findViewById<TextView>(R.id.overlayTitle)
        val subtitle = view.findViewById<TextView>(R.id.overlaySubtitle)
        val urlPreview = view.findViewById<TextView>(R.id.overlayUrl)
        val icon = view.findViewById<ImageView>(R.id.overlayIcon)
        val close = view.findViewById<View>(R.id.overlayClose)
        val dismiss = view.findViewById<View>(R.id.overlayDismiss)
        val download = view.findViewById<View>(R.id.overlayDownload)

        title.text = if (mediaType == CopiedMediaType.Video) {
            "Download copied video?"
        } else {
            "Download copied image?"
        }
        subtitle.text = "$host • ${mediaType.label}"
        urlPreview.text = redactUrlForLog(url)
        icon.setImageResource(if (mediaType == CopiedMediaType.Video) R.drawable.ic_video else R.drawable.ic_image)
        download.setOnClickListener {
            startBackgroundDownload(url, mediaType)
            dismissOverlay()
        }
        close.setOnClickListener { dismissOverlay() }
        dismiss.setOnClickListener { dismissOverlay() }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }
        runCatching {
            wm.addView(view, params)
            overlayView = view
            view.alpha = 0f
            view.translationY = 40f
            view.animate().alpha(1f).translationY(0f).setDuration(180L).start()
            handler.removeCallbacks(dismissRunnable)
            handler.postDelayed(dismissRunnable, 12_000L)
        }.onFailure { error ->
            AppLog.w(AREA, "Could not show clipboard overlay", error)
        }
    }

    private fun startBackgroundDownload(url: String, mediaType: CopiedMediaType) {
        val item = mediaItemForUrl(
            url = url,
            isVideo = mediaType == CopiedMediaType.Video,
            pageUrl = url
        )
        val started = runCatching {
            DownloadService.start(applicationContext, listOf(item), url)
            true
        }.getOrElse { error ->
            AppLog.w(AREA, "Could not start background download from overlay", error)
            false
        }
        Toast.makeText(
            this,
            if (started) {
                "Download started in background"
            } else {
                "Could not start download"
            },
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun dismissOverlay() {
        handler.removeCallbacks(dismissRunnable)
        val view = overlayView ?: return
        overlayView = null
        runCatching { windowManager?.removeView(view) }
    }

    private enum class CopiedMediaType(val label: String) {
        Image("Image"),
        Video("Video")
    }

    companion object {
        private const val AREA = "ClipboardWatcher"
        private val IMAGE_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "avif"
        )
        private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mov", "mkv")

        fun isEnabled(context: Context): Boolean {
            val enabled = runCatching {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                )
            }.getOrNull().orEmpty()
            if (enabled.isBlank()) return false
            val component = ComponentName(context, ClipboardAccessibilityService::class.java)
            return enabled.split(':').any { entry ->
                ComponentName.unflattenFromString(entry) == component
            }
        }

        fun openAccessibilitySettings(context: Context) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
                .onFailure { Log.w(AREA, "Could not open accessibility settings", it) }
        }
    }
}
