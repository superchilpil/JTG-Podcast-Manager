package com.superchilpil.jtgpodcastmanager

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.superchilpil.jtgpodcastmanager.watch.WatchAdbEndpoint
import com.superchilpil.jtgpodcastmanager.watch.WatchAdbServiceType
import com.superchilpil.jtgpodcastmanager.watch.WatchDeviceInfo
import com.superchilpil.jtgpodcastmanager.data.DiscoveredVideo as StoredVideo
import com.superchilpil.jtgpodcastmanager.data.EpisodeEntity
import com.superchilpil.jtgpodcastmanager.data.EpisodeStatus
import com.superchilpil.jtgpodcastmanager.data.PlaylistEntity
import com.superchilpil.jtgpodcastmanager.work.EpisodeDownloadWorker
import com.superchilpil.jtgpodcastmanager.work.PlaylistCheckWorker
import com.superchilpil.jtgpodcastmanager.work.WatchSyncWorker
import coil.compose.AsyncImage
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class AppTab(val label: String) {
    HOME("Home"), PLAYLISTS("Playlists"), LIBRARY("Library"), WATCH("Watch"), SETTINGS("Settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PodcastApplication
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    PodcastManagerApp(app)
                }
            }
        }
    }
}

@Composable
private fun PodcastManagerApp(app: PodcastApplication) {
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var selected by remember { mutableStateOf(AppTab.HOME) }
    Scaffold(bottomBar = {
        NavigationBar {
            AppTab.entries.forEach { tab ->
                val icon = when (tab) {
                    AppTab.HOME -> Icons.Default.Home
                    AppTab.PLAYLISTS -> Icons.Default.PlaylistPlay
                    AppTab.LIBRARY -> Icons.Default.LibraryMusic
                    AppTab.WATCH -> Icons.Default.Watch
                    AppTab.SETTINGS -> Icons.Default.Settings
                }
                NavigationBarItem(
                    selected = selected == tab,
                    onClick = { selected = tab },
                    icon = { Icon(icon, contentDescription = tab.label) },
                    label = { Text(tab.label) }
                )
            }
        }
    }) { padding ->
        when (selected) {
            AppTab.HOME -> DashboardScreen(app, Modifier.padding(padding)) { selected = it }
            AppTab.PLAYLISTS -> PlaylistScreen(app, Modifier.padding(padding))
            AppTab.LIBRARY -> LibraryScreen(app, Modifier.padding(padding))
            AppTab.WATCH -> WatchScreen(app, Modifier.padding(padding))
            AppTab.SETTINGS -> SettingsScreen(app, Modifier.padding(padding))
        }
    }
}

@Composable
private fun DashboardScreen(app: PodcastApplication, modifier: Modifier = Modifier, navigate: (AppTab) -> Unit) {
    val scope = rememberCoroutineScope()
    var playlistCount by remember { mutableStateOf(0) }
    var episodeCount by remember { mutableStateOf(0) }
    var watchInfo by remember { mutableStateOf<WatchDeviceInfo?>(null) }
    var connected by remember { mutableStateOf(app.watchAdbManager.isConnected()) }
    var connecting by remember { mutableStateOf(false) }
    var watchMessage by remember { mutableStateOf<String?>(null) }
    var automaticSync by remember {
        mutableStateOf(app.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("automatic_sync", false))
    }
    LaunchedEffect(Unit) {
        playlistCount = app.podcastRepository.playlists().size
        episodeCount = app.podcastRepository.episodes().size
        while (true) {
            connected = app.watchAdbManager.isConnected()
            if (connected) {
                watchInfo = runCatching { app.watchAdbManager.getDeviceInfo() }.getOrNull()
            }
            delay(2_000)
        }
    }
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("JTG Podcast Manager", style = MaterialTheme.typography.headlineMedium)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Watch status", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (connected) "Connected over Wireless ADB" else "Disconnected",
                    color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                Text(
                    watchInfo?.model ?: app.watchAdbManager.lastKnownWatchName()
                        ?: if (connected) "Paired watch" else "No watch paired yet",
                    style = MaterialTheme.typography.bodyMedium
                )
                watchInfo?.let { info ->
                    if (info.storageTotalBytes != null && info.storageAvailableBytes != null) {
                        Text("${formatBytes(info.storageAvailableBytes)} free of ${formatBytes(info.storageTotalBytes)}")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !connected && !connecting, onClick = {
                        scope.launch {
                            connecting = true
                            watchMessage = "Looking for the previously paired watch…"
                            val result = runCatching { app.watchAdbManager.reconnectLastKnown(20_000) }
                            connected = result.getOrDefault(false)
                            if (connected) {
                                watchInfo = runCatching { app.watchAdbManager.getDeviceInfo() }.getOrNull()
                                watchMessage = "Connected to the watch."
                                WatchSyncWorker.enqueue(app.applicationContext)
                            } else {
                                watchMessage = result.exceptionOrNull()?.message
                                    ?: "Watch not found. Enable Wireless debugging and keep the watch nearby."
                            }
                            connecting = false
                        }
                    }) { Text(if (connecting) "Connecting…" else if (connected) "Connected" else "Connect") }
                    TextButton(onClick = { navigate(AppTab.WATCH) }) { Text("Manage watch") }
                }
                watchMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCard("Playlists", playlistCount.toString(), Modifier.weight(1f))
            MetricCard("Episodes", episodeCount.toString(), Modifier.weight(1f))
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("Automatic synchronization", style = MaterialTheme.typography.titleMedium)
                        Text("Playlist checks and watch updates")
                    }
                    Switch(checked = automaticSync, onCheckedChange = {
                        automaticSync = it
                        app.setAutomaticSyncEnabled(it)
                    })
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Quick actions", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { navigate(AppTab.PLAYLISTS) }) { Text("Add playlist") }
                    TextButton(onClick = { navigate(AppTab.LIBRARY) }) { Text("Open library") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { PlaylistCheckWorker.enqueue(app.applicationContext) }) { Text("Check playlists") }
                    TextButton(onClick = { WatchSyncWorker.enqueue(app.applicationContext) }) { Text("Sync watch") }
                }
            }
        }
    }
}
@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium)
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlaylistScreen(app: PodcastApplication, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var playlists by remember { mutableStateOf(emptyList<PlaylistEntity>()) }
    var expandedPlaylistId by remember { mutableStateOf<Long?>(null) }
    var expandedEpisodes by remember { mutableStateOf(emptyList<EpisodeEntity>()) }
    var selectedVideoIds by remember { mutableStateOf(emptySet<String>()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    suspend fun reload() { playlists = app.podcastRepository.playlists() }
    LaunchedEffect(Unit) { reload() }
    LaunchedEffect(expandedPlaylistId) {
        val playlistId = expandedPlaylistId ?: return@LaunchedEffect
        while (true) {
            expandedEpisodes = app.podcastRepository.episodes(playlistId)
            delay(1_000)
        }
    }

    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("YouTube playlists", style = MaterialTheme.typography.headlineSmall)
        Text("Public playlists only. No YouTube login or browser cookies.")
        OutlinedTextField(
            value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("Public YouTube playlist URL") }, singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !loading && url.isNotBlank(), onClick = {
                scope.launch {
                    loading = true
                    message = null
                    runCatching {
                        val snapshot = app.ytDlpService.getPlaylistSnapshot(url.trim())
                        val id = app.podcastRepository.addPlaylist(url.trim(), snapshot.title)
                        app.podcastRepository.reconcilePlaylist(id, snapshot.videos.map {
                            StoredVideo(it.videoId, it.title, it.channelName, it.webpageUrl, it.publishedAt)
                        })
                        url = ""
                        reload()
                        EpisodeDownloadWorker.enqueue(app.applicationContext)
                        message = "Added ${snapshot.title}."
                    }.onFailure { message = it.message ?: "Could not add playlist." }
                    loading = false
                }
            }) { Text("Add playlist") }

            TextButton(enabled = !loading && playlists.isNotEmpty(), onClick = {
                scope.launch {
                    loading = true
                    message = null
                    runCatching {
                        playlists.filter { it.enabled }.forEach { playlist ->
                            val snapshot = app.ytDlpService.getPlaylistSnapshot(playlist.url)
                            app.podcastRepository.reconcilePlaylist(playlist.id, snapshot.videos.map {
                                StoredVideo(it.videoId, it.title, it.channelName, it.webpageUrl, it.publishedAt)
                            })
                        }
                        reload()
                        EpisodeDownloadWorker.enqueue(app.applicationContext)
                        message = "Playlist check completed."
                    }.onFailure { message = it.message ?: "Playlist check failed." }
                    loading = false
                }
            }) { Text("Check all") }
        }
        if (loading) CircularProgressIndicator()
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(playlists, key = { it.id }) { playlist ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(playlist.title, style = MaterialTheme.typography.titleMedium)
                        Text(playlist.url, style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(if (playlist.enabled) "Automatic checks enabled" else "Paused")
                            Switch(checked = playlist.enabled, onCheckedChange = { enabled ->
                                scope.launch {
                                    app.podcastRepository.setPlaylistEnabled(playlist, enabled)
                                    if (enabled) EpisodeDownloadWorker.enqueue(app.applicationContext)
                                    reload()
                                }
                            })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(enabled = !loading, onClick = {
                                scope.launch {
                                    loading = true
                                    runCatching {
                                        val snapshot = app.ytDlpService.getPlaylistSnapshot(playlist.url)
                                        app.podcastRepository.reconcilePlaylist(playlist.id, snapshot.videos.map {
                                            StoredVideo(it.videoId, it.title, it.channelName, it.webpageUrl, it.publishedAt)
                                        })
                                        EpisodeDownloadWorker.enqueue(app.applicationContext)
                                        message = "Updated ${playlist.title}."
                                    }.onFailure { message = it.message ?: "Playlist check failed." }
                                    reload()
                                    if (expandedPlaylistId == playlist.id) {
                                        expandedEpisodes = app.podcastRepository.episodes(playlist.id)
                                    }
                                    loading = false
                                }
                            }) { Text("Refresh") }
                            TextButton(enabled = !loading, onClick = {
                                scope.launch {
                                    if (expandedPlaylistId == playlist.id) {
                                        expandedPlaylistId = null
                                        expandedEpisodes = emptyList()
                                        selectedVideoIds = emptySet()
                                    } else {
                                        expandedPlaylistId = playlist.id
                                        selectedVideoIds = emptySet()
                                        expandedEpisodes = app.podcastRepository.episodes(playlist.id)
                                    }
                                }
                            }) { Text(if (expandedPlaylistId == playlist.id) "Hide episodes" else "Episodes") }
                            TextButton(enabled = !loading, onClick = {
                                scope.launch {
                                    loading = true
                                    runCatching {
                                        app.podcastRepository.removePlaylist(playlist.id)
                                        if (expandedPlaylistId == playlist.id) {
                                            expandedPlaylistId = null
                                            expandedEpisodes = emptyList()
                                            selectedVideoIds = emptySet()
                                        }
                                        reload()
                                        WatchSyncWorker.enqueue(app.applicationContext)
                                        message = "Removed ${playlist.title}."
                                    }.onFailure { message = it.message ?: "Could not remove playlist." }
                                    loading = false
                                }
                            }) { Text("Remove") }
                        }
                        if (expandedPlaylistId == playlist.id) {
                            Text("${expandedEpisodes.size} episodes", style = MaterialTheme.typography.labelMedium)
                            expandedEpisodes.forEach { episode ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Checkbox(
                                        checked = episode.videoId in selectedVideoIds,
                                        enabled = episode.status != EpisodeStatus.DELETED,
                                        onCheckedChange = { checked ->
                                            selectedVideoIds = if (checked) selectedVideoIds + episode.videoId
                                            else selectedVideoIds - episode.videoId
                                        }
                                    )
                                    episode.artworkPath?.let { path ->
                                        AsyncImage(model = File(path), contentDescription = null, modifier = Modifier.size(44.dp))
                                    }
                                    Column(Modifier.weight(1f).padding(top = 10.dp)) {
                                        Text(episode.channelName?.let { "$it — ${episode.title}" } ?: episode.title)
                                        Text(episodeStatusLabel(episode.status), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = !loading && selectedVideoIds.isNotEmpty(),
                                    onClick = {
                                        scope.launch {
                                            loading = true
                                            runCatching {
                                                val queued = app.podcastRepository.queueEpisodesForDownload(selectedVideoIds)
                                                if (queued > 0) EpisodeDownloadWorker.enqueue(app.applicationContext)
                                                message = "Queued $queued episode(s) for download."
                                                selectedVideoIds = emptySet()
                                            }.onFailure { message = it.message ?: "Could not queue selected episodes." }
                                            loading = false
                                        }
                                    }
                                ) { Text("Download selected") }
                                TextButton(
                                    enabled = !loading && selectedVideoIds.isNotEmpty(),
                                    onClick = {
                                        scope.launch {
                                            loading = true
                                            runCatching {
                                                selectedVideoIds.forEach { app.podcastRepository.markEpisodeManuallyDeleted(it) }
                                                WatchSyncWorker.enqueue(app.applicationContext)
                                                expandedEpisodes = app.podcastRepository.episodes(playlist.id)
                                                selectedVideoIds = emptySet()
                                                message = "Selected episodes deleted and watch removals queued."
                                            }.onFailure { message = it.message ?: "Could not delete selected episodes." }
                                            loading = false
                                        }
                                    }
                                ) { Text("Delete selected") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryScreen(app: PodcastApplication, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var episodes by remember { mutableStateOf(emptyList<EpisodeEntity>()) }
    var message by remember { mutableStateOf<String?>(null) }
    suspend fun reload() { episodes = app.podcastRepository.episodes() }
    LaunchedEffect(Unit) { reload() }

    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Episode library", style = MaterialTheme.typography.headlineSmall)
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(episodes, key = { it.videoId }) { episode ->
                EpisodeCard(episode) {
                    scope.launch {
                        runCatching {
                            app.podcastRepository.markEpisodeManuallyDeleted(episode.videoId)
                            message = "Deleted; the watch copy is queued for the next sync."
                            WatchSyncWorker.enqueue(app.applicationContext)
                            reload()
                        }.onFailure { message = it.message ?: "Could not delete episode." }
                    }
                }
            }
        }
    }
}

private fun episodeStatusLabel(status: EpisodeStatus): String = when (status) {
    EpisodeStatus.DISCOVERED -> "Waiting to download"
    EpisodeStatus.QUEUED -> "Queued for download"
    EpisodeStatus.DOWNLOADING -> "Downloading MP3…"
    EpisodeStatus.DOWNLOADED -> "Downloaded — waiting for watch sync"
    EpisodeStatus.WATCH_SYNCED -> "Synced to watch"
    EpisodeStatus.FAILED -> "Download failed — will retry"
    EpisodeStatus.DELETED -> "Deleted"
}

@Composable
private fun EpisodeCard(episode: EpisodeEntity, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            episode.artworkPath?.let { path ->
                AsyncImage(
                    model = File(path),
                    contentDescription = "Artwork for ${episode.title}",
                    modifier = Modifier.size(64.dp)
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(episode.channelName?.let { "$it — ${episode.title}" } ?: episode.title, style = MaterialTheme.typography.titleMedium)
                Text(episodeStatusLabel(episode.status), style = MaterialTheme.typography.labelMedium)
                if (episode.status != EpisodeStatus.DELETED) {
                    TextButton(onClick = onDelete) { Text("Delete episode") }
                }
            }
        }
    }
}

@Composable
private fun WatchScreen(app: PodcastApplication, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val discovery by app.watchAdbManager.discoveryState.collectAsState()
    var pairingCode by remember { mutableStateOf("") }
    var pairingMode by remember { mutableStateOf(false) }
    var activeEndpoint by remember { mutableStateOf(app.watchAdbManager.currentEndpoint()) }
    var connected by remember { mutableStateOf(app.watchAdbManager.isConnected()) }
    var files by remember { mutableStateOf(emptyList<String>()) }
    var deviceInfo by remember { mutableStateOf<WatchDeviceInfo?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(connected) {
        deviceInfo = if (connected) runCatching { app.watchAdbManager.getDeviceInfo() }.getOrNull() else null
    }

    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Wear OS watch", style = MaterialTheme.typography.headlineSmall)
        Text(if (connected) "Connected" else "Disconnected")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { app.watchAdbManager.startDiscovery() }) { Text("Discover watch") }
            TextButton(onClick = { app.watchAdbManager.stopDiscovery(); files = emptyList() }) { Text("Stop") }
        }
        if (pairingMode) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pair a new watch", style = MaterialTheme.typography.titleMedium)
                    Text("On the watch, open Developer options → Wireless debugging → Pair new device.")
                    OutlinedTextField(
                        value = pairingCode,
                        onValueChange = { pairingCode = it.filter(Char::isDigit).take(6) },
                        label = { Text("Six-digit pairing code") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = { pairingMode = false; pairingCode = "" }) { Text("Cancel") }
                }
            }
        } else {
            TextButton(onClick = {
                pairingMode = true
                pairingCode = ""
                app.watchAdbManager.startDiscovery()
            }) { Text("Pair a new watch") }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pairingMode) items(discovery.pairDevices, key = { "pair-${it.host}:${it.port}" }) { endpoint ->
                EndpointCard(endpoint, "Pair") {
                    scope.launch {
                        loading = true
                        message = null
                        runCatching {
                            app.watchAdbManager.pair(endpoint, pairingCode)
                            pairingCode = ""
                            pairingMode = false
                            message = "Paired. Refreshing connection endpoints."
                            app.watchAdbManager.stopDiscovery()
                            delay(500)
                            app.watchAdbManager.startDiscovery()
                        }.onFailure { message = it.message ?: "Pairing failed." }
                        loading = false
                    }
                }
            }
            item { Text("Connection endpoints", style = MaterialTheme.typography.titleMedium) }
            items(discovery.connectDevices.filter {
                it.serviceType == WatchAdbServiceType.TLS_CONNECT
            }, key = { "connect-${it.host}:${it.port}" }) { endpoint ->
                val endpointConnected = connected && activeEndpoint?.let { it.host == endpoint.host && it.port == endpoint.port } == true
                EndpointCard(endpoint, if (endpointConnected) "Connected" else "Connect", actionEnabled = !endpointConnected && !loading) {
                    scope.launch {
                        loading = true
                        message = null
                        runCatching {
                            app.watchAdbManager.connect(endpoint)
                            activeEndpoint = endpoint
                            connected = true
                            WatchSyncWorker.enqueue(app.applicationContext)
                            message = "Connected to ${endpoint.name}."
                        }.onFailure { message = it.message ?: "Connection failed." }
                        loading = false
                    }
                }
            }
            if (connected) {
                item {
                    deviceInfo?.let { info ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(info.model, style = MaterialTheme.typography.titleMedium)
                                Text("Android / Wear OS: ${info.androidVersion}")
                                if (info.storageTotalBytes != null && info.storageAvailableBytes != null) {
                                    Text("Storage: ${formatBytes(info.storageAvailableBytes)} free of ${formatBytes(info.storageTotalBytes)}")
                                }
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !loading, onClick = {
                            scope.launch {
                                loading = true
                                runCatching {
                                    files = app.watchAdbManager.listFiles("/sdcard/Music/Podcasts")
                                    message = "Watch library refreshed."
                                }.onFailure { message = it.message ?: "Could not read watch library." }
                                loading = false
                            }
                        }) { Text("Read watch library") }
                        TextButton(enabled = !loading, onClick = {
                            scope.launch {
                                app.watchAdbManager.disconnect(forgetDevice = true)
                                connected = false
                                activeEndpoint = null
                                files = emptyList()
                                deviceInfo = null
                            }
                        }) { Text("Disconnect") }
                    }
                }
                items(files, key = { it }) { path ->
                    WatchFileRow(displayWatchPath(path))
                }
            }
        }
        if (loading) CircularProgressIndicator()
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    }
}

@Composable
private fun EndpointCard(endpoint: WatchAdbEndpoint, actionLabel: String, actionEnabled: Boolean = true, onAction: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(endpoint.name, style = MaterialTheme.typography.titleSmall)
                Text("${endpoint.host}:${endpoint.port}", style = MaterialTheme.typography.bodySmall)
                Text(endpoint.serviceType.name, style = MaterialTheme.typography.labelSmall)
            }
            Button(enabled = actionEnabled, onClick = onAction) { Text(actionLabel) }
        }
    }
}


@Composable
private fun WatchFileRow(displayPath: String) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.MusicNote, contentDescription = "MP3 audio file", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(displayPath.substringAfterLast('/'), style = MaterialTheme.typography.titleSmall)
                Text(displayPath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun displayWatchPath(path: String): String {
    val marker = "/Watch Podcasts/"
    val markerIndex = path.indexOf(marker)
    if (markerIndex >= 0) return path.substring(markerIndex)
    val legacyRoot = "/sdcard/Music/Podcasts"
    if (path.startsWith(legacyRoot)) return "/Watch Podcasts" + path.removePrefix(legacyRoot)
    return "/Watch Podcasts/" + path.substringAfterLast('/')
}

@Composable
private fun SettingsScreen(app: PodcastApplication, modifier: Modifier = Modifier) {
    var bitrate by remember { mutableStateOf(app.mp3BitrateKbps()) }
    var automaticSync by remember {
        mutableStateOf(app.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("automatic_sync", false))
    }
    var intervalHours by remember {
        mutableStateOf(app.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("check_interval_hours", 1).toFloat())
    }
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Text("MP3 bitrate")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(128, 192, 256, 320).forEach { option ->
                FilterChip(
                    selected = bitrate == option,
                    onClick = { bitrate = option; app.setMp3BitrateKbps(option) },
                    label = { Text("$option kbps") }
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("Automatic synchronization", style = MaterialTheme.typography.titleMedium)
                Text("Check public playlists and sync the watch every hour when network is available.")
            }
            Switch(
                checked = automaticSync,
                onCheckedChange = {
                    automaticSync = it
                    app.setAutomaticSyncEnabled(it)
                }
            )
        }
        Text("Playlist check interval: ${intervalHours.toInt()} hour(s)")
        Slider(
            value = intervalHours,
            onValueChange = { intervalHours = it },
            onValueChangeFinished = { app.setCheckIntervalHours(intervalHours.toInt()) },
            valueRange = 1f..168f,
            steps = 166
        )
        Text("Content: public YouTube videos in public playlists only")
        Text("Authentication and browser cookies: disabled")
    }
}

private fun formatBytes(value: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var size = value.toDouble()
    var unit = 0
    while (size >= 1024 && unit < units.lastIndex) {
        size /= 1024
        unit++
    }
    return "%.1f %s".format(size, units[unit])
}
