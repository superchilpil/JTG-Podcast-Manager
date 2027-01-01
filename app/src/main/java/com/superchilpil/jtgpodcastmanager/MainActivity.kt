package com.superchilpil.jtgpodcastmanager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    DashboardPlaceholder()
                }
            }
        }
    }
}

@Composable
private fun DashboardPlaceholder() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("JTG Podcast Manager", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Android foundation initialized",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            "The dashboard, playlist library, downloader, Wireless ADB connection, and watch synchronization are being implemented in separate modules.",
            style = MaterialTheme.typography.bodyLarge
        )
        Text(
            "No YouTube account or browser authentication will be requested. Only public videos in public playlists are supported.",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}
