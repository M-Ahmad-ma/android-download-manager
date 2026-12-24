package com.example.myapplication.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.myapplication.MainActivity
import com.example.myapplication.R
import com.example.myapplication.resolver.MediaKind
import com.example.myapplication.resolver.ResolvedMediaItem
import com.example.myapplication.resolver.YtDlpSpec
import com.example.myapplication.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque

/**
 * Runs downloads started from the share sheet as a foreground service so the sheet can
 * close immediately while the files keep downloading with progress/final notifications.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = ArrayDeque<DownloadJob>()
    private var workerJob: Job? = null
    private var lastNotificationAt = 0L
    private var lastNotificationText = ""
    private var lastNotificationPercent = -1

    private data class DownloadJob(
        val items: List<ResolvedMediaItem>,
        val pageUrl: String
    )

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val job = intent?.let { parseJob(it) }
        if (job == null || job.items.isEmpty()) {
            if (queue.isEmpty() && workerJob?.isActive != true) {
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        ensureChannel()
        startForegroundWithNotification(
            text = "Preparing download…",
            percent = null,
            force = true
        )
        queue.addLast(job)
        if (workerJob?.isActive != true) {
            workerJob = scope.launch { processQueue() }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun processQueue() {
        var totalSaved = 0
        var totalFailed = 0
        var lastFolder = ""
        var lastError = ""
        try {
            while (queue.isNotEmpty()) {
                val job = queue.removeFirst()
                AppLog.i(
                    "DownloadService",
                    "Processing background job: items=${job.items.size} page=${job.pageUrl}"
                )
                job.items.forEachIndexed { index, item ->
                    val prefix = if (job.items.size > 1) {
                        "Item ${index + 1} of ${job.items.size} • "
                    } else {
                        ""
                    }
                    updateProgressNotification(
                        text = "${prefix}${item.label}",
                        percent = null,
                        force = true
                    )
                    val outcome = downloadItemAndSaveMedia(
                        context = applicationContext,
                        item = item,
                        pageUrl = job.pageUrl,
                        onProgress = { percent ->
                            if (percent >= 0) {
                                updateProgressNotification(
                                    text = "${prefix}${item.label}",
                                    percent = percent,
                                    force = false
                                )
                            } else {
                                updateProgressNotification(
                                    text = "${prefix}${item.label}",
                                    percent = null,
                                    force = false
                                )
                            }
                        }
                    )
                    when (outcome) {
                        is DownloadOutcome.Success -> {
                            totalSaved++
                            lastFolder = outcome.folder
                            AppLog.i(
                                "DownloadService",
                                "Background download saved ${outcome.displayName} to ${outcome.folder}"
                            )
                        }
                        is DownloadOutcome.Failure -> {
                            totalFailed++
                            lastError = outcome.reason
                            AppLog.w(
                                "DownloadService",
                                "Background download failed for ${item.url}: ${outcome.reason}"
                            )
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            totalFailed++
            lastError = t.message ?: t.javaClass.simpleName
            AppLog.e("DownloadService", "Background download crashed", t)
        } finally {
            workerJob = null
        }

        val title = if (totalSaved > 0) "Download complete" else "Download failed"
        val text = if (totalSaved > 0) {
            buildString {
                append("Saved $totalSaved file${if (totalSaved == 1) "" else "s"}")
                if (lastFolder.isNotBlank()) append(" to $lastFolder")
                if (totalFailed > 0) append(" • $totalFailed failed")
            }
        } else {
            if (lastError.isNotBlank()) "Download failed: $lastError" else "Download failed"
        }
        NotificationManagerCompat.from(this).notify(
            RESULT_NOTIFICATION_ID,
            buildResultNotification(title = title, text = text)
        )
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateProgressNotification(
        text: String,
        percent: Int?,
        force: Boolean
    ) {
        val now = System.currentTimeMillis()
        if (!force) {
            if (percent != null && percent in 0..99) {
                if (now - lastNotificationAt < 250) return
            } else if (text == lastNotificationText && lastNotificationPercent == -1) {
                return
            }
        }
        if (!force && text == lastNotificationText && percent == lastNotificationPercent) return
        lastNotificationAt = now
        lastNotificationText = text
        lastNotificationPercent = percent ?: -1
        val notification = buildProgressNotification(text, percent)
        NotificationManagerCompat.from(this).notify(PROGRESS_NOTIFICATION_ID, notification)
    }

    private fun startForegroundWithNotification(
        text: String,
        percent: Int?,
        force: Boolean
    ) {
        val notification = buildProgressNotification(text, percent)
        if (force) {
            lastNotificationAt = System.currentTimeMillis()
            lastNotificationText = text
            lastNotificationPercent = percent ?: -1
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                PROGRESS_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(PROGRESS_NOTIFICATION_ID, notification)
        }
    }

    private fun buildProgressNotification(text: String, percent: Int?): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("Downloading with Grabbit")
            .setContentText(text)
            .setContentIntent(contentIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (percent == null) {
            builder.setProgress(0, 0, true)
        } else {
            val clamped = percent.coerceIn(0, 100)
            builder.setProgress(100, clamped, false)
        }
        return builder.build()
    }

    private fun buildResultNotification(title: String, text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent())
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }

    private fun contentIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Downloads",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Download progress and results"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun parseJob(intent: Intent): DownloadJob? {
        val pageUrl = intent.getStringExtra(EXTRA_PAGE_URL).orEmpty()
        val itemsJson = intent.getStringExtra(EXTRA_ITEMS_JSON) ?: return null
        val items = runCatching { parseItems(itemsJson) }.getOrElse { error ->
            AppLog.e("DownloadService", "Could not parse download job", error)
            emptyList()
        }
        return DownloadJob(items = items, pageUrl = pageUrl)
    }

    companion object {
        private const val CHANNEL_ID = "grabbit_downloads"
        private const val PROGRESS_NOTIFICATION_ID = 1001
        private const val RESULT_NOTIFICATION_ID = 1002
        private const val EXTRA_ITEMS_JSON = "extra_items_json"
        private const val EXTRA_PAGE_URL = "extra_page_url"

        fun start(
            context: Context,
            items: List<ResolvedMediaItem>,
            pageUrl: String
        ) {
            if (items.isEmpty()) return
            val intent = Intent(context, DownloadService::class.java).apply {
                putExtra(EXTRA_ITEMS_JSON, serializeItems(items))
                putExtra(EXTRA_PAGE_URL, pageUrl)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        private fun serializeItems(items: List<ResolvedMediaItem>): String {
            val array = JSONArray()
            items.forEach { item ->
                val obj = JSONObject().apply {
                    put("url", item.url)
                    put("kind", item.kind.name)
                    put("label", item.label)
                    item.mimeType?.let { put("mimeType", it) }
                    item.width?.let { put("width", it) }
                    item.height?.let { put("height", it) }
                    item.sizeBytes?.let { put("sizeBytes", it) }
                    item.fileNameHint?.let { put("fileNameHint", it) }
                    put("requiresAudio", item.requiresAudio)
                    if (item.headers.isNotEmpty()) {
                        val headers = JSONObject()
                        item.headers.forEach { (key, value) -> headers.put(key, value) }
                        put("headers", headers)
                    }
                    item.ytDlpSpec?.let { spec ->
                        val specObj = JSONObject().apply {
                            put("sourceUrl", spec.sourceUrl)
                            put("formatSelector", spec.formatSelector)
                            spec.expectedHeight?.let { put("expectedHeight", it) }
                        }
                        put("ytDlpSpec", specObj)
                    }
                }
                array.put(obj)
            }
            return array.toString()
        }

        private fun parseItems(json: String): List<ResolvedMediaItem> {
            val array = JSONArray(json)
            val items = mutableListOf<ResolvedMediaItem>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val url = obj.optString("url")
                if (url.isBlank()) continue
                val kind = runCatching {
                    MediaKind.valueOf(obj.optString("kind", MediaKind.IMAGE.name))
                }.getOrDefault(MediaKind.IMAGE)
                val headers = mutableMapOf<String, String>()
                obj.optJSONObject("headers")?.let { headerObj ->
                    val keys = headerObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        headers[key] = headerObj.optString(key)
                    }
                }
                val ytDlpSpec = obj.optJSONObject("ytDlpSpec")?.let { specObj ->
                    val sourceUrl = specObj.optString("sourceUrl")
                    val selector = specObj.optString("formatSelector")
                    if (sourceUrl.isBlank() || selector.isBlank()) {
                        null
                    } else {
                        YtDlpSpec(
                            sourceUrl = sourceUrl,
                            formatSelector = selector,
                            expectedHeight = if (
                                specObj.has("expectedHeight") &&
                                !specObj.isNull("expectedHeight")
                            ) {
                                specObj.optInt("expectedHeight").takeIf { it > 0 }
                            } else {
                                null
                            }
                        )
                    }
                }
                items += ResolvedMediaItem(
                    url = url,
                    kind = kind,
                    label = obj.optString("label", if (kind == MediaKind.VIDEO) "Video" else "Image"),
                    mimeType = obj.optString("mimeType").takeIf { it.isNotBlank() },
                    width = if (obj.has("width")) obj.optInt("width").takeIf { it > 0 } else null,
                    height = if (obj.has("height")) obj.optInt("height").takeIf { it > 0 } else null,
                    sizeBytes = if (obj.has("sizeBytes")) obj.optLong("sizeBytes").takeIf { it > 0 } else null,
                    fileNameHint = obj.optString("fileNameHint").takeIf { it.isNotBlank() },
                    headers = headers,
                    requiresAudio = obj.optBoolean("requiresAudio", false),
                    ytDlpSpec = ytDlpSpec
                )
            }
            return items
        }
    }
}
