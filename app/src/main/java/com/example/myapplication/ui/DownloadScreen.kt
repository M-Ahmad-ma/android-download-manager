package com.example.myapplication.ui

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.myapplication.download.mediaItemForUrl
import com.example.myapplication.download.rememberMediaDownloader
import com.example.myapplication.media.isLikelyVideoUrl
import com.example.myapplication.util.TAG
import com.example.myapplication.util.normalizePageUrl

@Composable
fun DownloadScreen(initialUrl: String, onExit: () -> Unit = {}) {
    var url by remember { mutableStateOf(initialUrl) }
    var status by remember { mutableStateOf("") }
    val requestDownloads = rememberMediaDownloader(
        pageUrl = normalizePageUrl(url),
        onStatus = { status = it }
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        TextField(
            value = url,
            onValueChange = { url = it },
            placeholder = { Text("Enter a file url") },
            shape = RoundedCornerShape(16.dp)
        )
        Button(
            onClick = {
                Log.d(TAG, "[Route] DownloadScreen: download clicked for '$url'")
                val normalizedTarget = normalizePageUrl(url)
                requestDownloads(
                    listOf(
                        mediaItemForUrl(
                            url = normalizedTarget,
                            isVideo = isLikelyVideoUrl(normalizedTarget),
                            pageUrl = normalizedTarget
                        )
                    )
                )
            }
        ) {
            Text("Download")
        }
        if (status.isNotBlank()) {
            Text(text = status, modifier = Modifier.padding(top = 8.dp))
        }
        TextButton(onClick = onExit) {
            Text("Back")
        }
    }
}
