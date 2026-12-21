package com.example.myapplication.ui

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.myapplication.browser.InAppBrowser
import com.example.myapplication.util.TAG
import com.example.myapplication.util.cleanUserInputUrl
import com.example.myapplication.util.isHtmlUrl
import com.example.myapplication.util.normalizePageUrl
import kotlinx.coroutines.delay

private enum class LinkType { HTML, FILE }

@Composable
fun ParseUrl(initialUrl: String = "") {
    var pendingUrl by remember { mutableStateOf("") }
    var currentUrl by remember { mutableStateOf("") }
    var linkType by remember { mutableStateOf<LinkType?>(null) }
    var isChecking by remember { mutableStateOf(false) }

    fun openLink(raw: String) {
        val cleaned = cleanUserInputUrl(raw)
        if (cleaned.isBlank()) return
        val normalized = normalizePageUrl(cleaned)
        Log.i(TAG, "ParseUrl: input='$raw' -> cleaned='$normalized'")
        pendingUrl = normalized
        currentUrl = ""
        linkType = null
        isChecking = true
    }

    // Handles links sent from other apps via the Android share sheet.
    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotBlank()) {
            openLink(initialUrl)
        }
    }

    LaunchedEffect(pendingUrl) {
        if (pendingUrl.isBlank()) {
            isChecking = false
            return@LaunchedEffect
        }
        isChecking = true
        delay(300)
        val result = isHtmlUrl(pendingUrl)
        Log.i(
            TAG,
            "ParseUrl: '$pendingUrl' -> isHtml=$result, showing " +
                if (result) "InAppBrowser" else "DownloadScreen"
        )
        currentUrl = pendingUrl
        linkType = if (result) LinkType.HTML else LinkType.FILE
        isChecking = false
    }

    when (linkType) {
        LinkType.HTML -> key(currentUrl) {
            InAppBrowser(
                url = currentUrl,
                onExit = {
                    linkType = null
                    currentUrl = ""
                    pendingUrl = ""
                },
                onOpenUrl = { newUrl -> openLink(newUrl) }
            )
        }
        LinkType.FILE -> DownloadScreen(
            initialUrl = currentUrl,
            onExit = {
                linkType = null
                currentUrl = ""
                pendingUrl = ""
            }
        )
        null -> if (isChecking) {
            CheckingScreen()
        } else {
            StartScreen(onOpen = { openLink(it) })
        }
    }
}

@Composable
fun StartScreen(onOpen: (String) -> Unit) {
    // Always starts empty so pasting a new link never appends to an old URL.
    var text by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "PostSaver",
            style = MaterialTheme.typography.headlineMedium
        )
        Text(
            text = "Paste a link from Instagram, TikTok, X, Facebook, Reddit, Pinterest or any website. " +
                "The built-in browser lets you log in and pick images/videos to save.",
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp)
        )
        TextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            placeholder = { Text("https://...") }
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onOpen(text) },
                enabled = text.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text("Open Link")
            }
            if (text.isNotBlank()) {
                TextButton(onClick = { text = "" }) {
                    Text("Clear")
                }
            }
        }
    }
}

@Composable
fun CheckingScreen() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Text(
            text = "Opening link…",
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}
