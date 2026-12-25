package com.example.myapplication.resolver

import android.content.Context
import com.example.myapplication.util.AppLog
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.util.Calendar
import java.util.TimeZone

/**
 * Owns the one-time initialization of the bundled youtubedl-android runtime
 * (Python + yt-dlp + ffmpeg). The first initialization unzips the bundled payloads
 * into app-private storage, so it must run off the main thread.
 */
object YtDlpManager {
    private const val AREA = "YtDlp"
    private const val PREFS_NAME = "ytdlp_meta"
    private const val KEY_LAST_CHECK_AT = "last_check_at"
    private const val KEY_LAST_UPDATE_AT = "last_update_at"
    private const val KEY_LAST_VERSION = "last_version"

    private const val AUTO_CHECK_INTERVAL_MS = 3L * 24L * 60L * 60L * 1000L
    private const val UPDATE_COOLDOWN_MS = 10L * 60L * 1000L
    private const val STALE_VERSION_DAYS = 45L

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
                val version = currentVersionInternal(appContext)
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

    fun currentVersion(context: Context): String? {
        if (!ensureInitialized(context)) return null
        return currentVersionInternal(context.applicationContext)
    }

    private fun currentVersionInternal(context: Context): String? =
        runCatching { YoutubeDL.getInstance().version(context) }.getOrNull()

    private fun versionDateMillis(version: String?): Long? {
        val match = Regex("(\\d{4})\\.(\\d{1,2})\\.(\\d{1,2})").find(version ?: return null)
            ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        return runCatching {
            Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(year, month - 1, day)
            }.timeInMillis
        }.getOrNull()
    }

    private fun versionAgeDays(version: String?): Long? {
        val dateMs = versionDateMillis(version) ?: return null
        return ((System.currentTimeMillis() - dateMs) / (24L * 60L * 60L * 1000L)).coerceAtLeast(0L)
    }

    /**
     * Periodically refreshes yt-dlp when the bundled version is aging or the app has
     * not checked for updates in a few days. Safe to call from background startup work.
     */
    fun checkAndAutoUpdate(context: Context) {
        if (!ensureInitialized(context)) return
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastCheck = prefs.getLong(KEY_LAST_CHECK_AT, 0L)
        val version = currentVersionInternal(appContext)
        val ageDays = versionAgeDays(version)
        val checkDue = now - lastCheck >= AUTO_CHECK_INTERVAL_MS
        val versionStale = ageDays != null && ageDays >= STALE_VERSION_DAYS
        if (!checkDue) {
            AppLog.d(
                AREA,
                "Skipping yt-dlp auto update check (version=$version ageDays=${ageDays ?: "?"})"
            )
            return
        }
        prefs.edit().putLong(KEY_LAST_CHECK_AT, now).apply()
        AppLog.i(
            AREA,
            "Checking for yt-dlp update: version=$version ageDays=${ageDays ?: "?"} " +
                "checkDue=$checkDue stale=$versionStale"
        )
        val updated = updateBinary(appContext, force = false)
        if (!updated) {
            AppLog.w(AREA, "yt-dlp auto update check did not complete; will retry later")
        }
    }

    /**
     * Downloads the latest nightly yt-dlp binary and refreshes the bundled copy.
     * [force] bypasses the short in-memory cooldown for manual updates.
     */
    fun updateBinary(context: Context, force: Boolean = false): Boolean {
        if (!ensureInitialized(context)) return false
        synchronized(updateLock) {
            val appContext = context.applicationContext
            val now = System.currentTimeMillis()
            if (!force && now - lastUpdateAttemptAt < UPDATE_COOLDOWN_MS) {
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
                val version = currentVersionInternal(appContext)
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_LAST_UPDATE_AT, now)
                    .putString(KEY_LAST_VERSION, version)
                    .apply()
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
