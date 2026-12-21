package com.example.myapplication.resolver

import android.content.Context
import com.example.myapplication.util.AppLog
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

/**
 * Owns the one-time initialization of the bundled youtubedl-android runtime
 * (Python + yt-dlp + ffmpeg). The first initialization unzips the bundled payloads
 * into app-private storage, so it must run off the main thread.
 */
object YtDlpManager {
    private const val AREA = "YtDlp"

    private val initLock = Any()
    private val updateLock = Any()

    @Volatile
    private var initialized = false

    @Volatile
    var lastInitError: String? = null
        private set

    @Volatile
    private var lastUpdateAttemptAt = 0L

    fun ensureInitialized(context: Context): Boolean {
        if (initialized) return true
        synchronized(initLock) {
            if (initialized) return true
            val appContext = context.applicationContext
            val startedAt = System.currentTimeMillis()
            return try {
                AppLog.i(AREA, "Initializing yt-dlp runtime (Python + ffmpeg)…")
                YoutubeDL.getInstance().init(appContext)
                FFmpeg.getInstance().init(appContext)
                initialized = true
                val elapsed = System.currentTimeMillis() - startedAt
                val version = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull()
                AppLog.i(
                    AREA,
                    "yt-dlp runtime initialized in ${elapsed}ms (version=${version ?: "unknown"})"
                )
                true
            } catch (t: Throwable) {
                lastInitError = "${t.javaClass.simpleName}: ${t.message}"
                AppLog.e(AREA, "yt-dlp runtime initialization failed", t)
                false
            }
        }
    }

    /**
     * Downloads the latest nightly yt-dlp binary and refreshes the bundled copy.
     * Used only as a retry path when extraction fails (and from the prewarm task).
     */
    fun updateBinary(context: Context): Boolean {
        if (!ensureInitialized(context)) return false
        synchronized(updateLock) {
            val appContext = context.applicationContext
            val now = System.currentTimeMillis()
            if (now - lastUpdateAttemptAt < 10 * 60_000L) {
                AppLog.i(AREA, "Skipping yt-dlp update: already attempted recently")
                return false
            }
            lastUpdateAttemptAt = now
            return try {
                AppLog.i(AREA, "Updating yt-dlp binary from nightly channel…")
                val startedAt = System.currentTimeMillis()
                val status = YoutubeDL.getInstance().updateYoutubeDL(
                    appContext,
                    YoutubeDL.UpdateChannel.NIGHTLY
                )
                val version = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull()
                AppLog.i(
                    AREA,
                    "yt-dlp update finished in ${System.currentTimeMillis() - startedAt}ms: " +
                        "status=${status?.name ?: "unknown"} version=${version ?: "unknown"}"
                )
                true
            } catch (t: Throwable) {
                AppLog.w(AREA, "yt-dlp update failed", t)
                false
            }
        }
    }
}
