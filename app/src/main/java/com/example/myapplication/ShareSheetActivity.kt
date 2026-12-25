package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.myapplication.share.extractSharedUrl
import com.example.myapplication.ui.ShareSheetScreen
import com.example.myapplication.ui.theme.MyApplicationTheme
import com.example.myapplication.util.AppLog
import com.example.myapplication.util.extractUrlFromText
import com.example.myapplication.util.normalizePageUrl
import com.example.myapplication.util.redactUrlForLog

/**
 * Lightweight translucent share target. Instead of opening the full app, it shows a
 * bottom sheet that resolves the shared link to that post's images/video.
 */
class ShareSheetActivity : ComponentActivity() {
    private var sharedUrl by mutableStateOf("")
    private var requestId by mutableStateOf(0L)
    private var nextRequestId = 1L

    private fun deliverSharedLink(intent: Intent?) {
        val raw = extractSharedUrl(intent)
        val extracted = extractUrlFromText(raw) ?: raw.trim()
        val normalized = if (extracted.isBlank()) "" else normalizePageUrl(extracted)
        AppLog.i(
            "ShareSheet",
            "Received shared link: ${redactUrlForLog(normalized)}"
        )
        sharedUrl = normalized
        requestId = nextRequestId++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        deliverSharedLink(intent)
        setContent {
            MyApplicationTheme {
                ShareSheetScreen(
                    initialUrl = sharedUrl,
                    requestId = requestId,
                    onClose = { finish() },
                    onOpenInApp = { url -> openInMainApp(url) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deliverSharedLink(intent)
    }

    override fun onPause() {
        runCatching { CookieManager.getInstance().setAcceptCookie(true) }
        runCatching { CookieManager.getInstance().flush() }
        super.onPause()
    }

    private fun openInMainApp(url: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
    }
}
