package com.superchilpil.jtgpodcastmanager.work

import android.content.Context
import android.os.Environment
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.superchilpil.jtgpodcastmanager.PodcastApplication
import com.superchilpil.jtgpodcastmanager.data.DiscoveredVideo as StoredVideo
import com.superchilpil.jtgpodcastmanager.data.EpisodeStatus
import java.io.File
import java.util.concurrent.TimeUnit

private const val PERIODIC_PLAYLIST_CHECK = "periodic-public-playlist-check"
private const val PERIODIC_WATCH_SYNC = "periodic-wearos-watch-sync"
private const val DOWNLOAD_EPISODES = "download-podcast-episodes"
private const val SYNC_WATCH = "sync-wearos-watch"
private const val WATCH_ROOT = "/sdcard/Music/Podcasts"

class PlaylistCheckWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    companion object {
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<PlaylistCheckWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "check-playlists-now", ExistingWorkPolicy.APPEND_OR_REPLACE, request
            )
        }
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as PodcastApplication
        val playlists = app.podcastRepository.playlists().filter { it.enabled }
        for (playlist in playlists) {
            try {
                val snapshot = app.ytDlpService.getPlaylistSnapshot(playlist.url)
                app.podcastRepository.reconcilePlaylist(
                    playlist.id,
                    snapshot.videos.map {
                        StoredVideo(it.videoId, it.title, it.channelName, it.webpageUrl, it.publishedAt)
                    }
                )
            } catch (_: Exception) {
                // A failed or partial fetch is deliberately not reconciled:
                // it must never be interpreted as playlist removals.
            }
        }
        EpisodeDownloadWorker.enqueue(applicationContext)
        return Result.success()
    }
}

class EpisodeDownloadWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val app = applicationContext as PodcastApplication
        val candidates = app.podcastRepository.downloadCandidates()
        if (candidates.isEmpty()) {
            WatchSyncWorker.enqueue(applicationContext)
            return Result.success()
        }

        val musicRoot = app.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: app.filesDir
        val audioDirectory = File(musicRoot, "Podcasts")
        val artworkDirectory = File(audioDirectory, "Artwork")
        var failed = false

        for (episode in candidates) {
            try {
                app.podcastRepository.updateEpisodeState(
                    episode.videoId, EpisodeStatus.DOWNLOADING, null
                )
                val artwork = runCatching {
                    app.ytDlpService.downloadThumbnail(
                        episode.webpageUrl, episode.videoId, artworkDirectory
                    )
                }.getOrNull()

                val mp3 = app.ytDlpService.downloadMp3(
                    videoUrl = episode.webpageUrl,
                    videoId = episode.videoId,
                    outputDirectory = audioDirectory,
                    bitrateKbps = app.mp3BitrateKbps(),
                    artwork = artwork,
                    title = episode.title,
                    channel = episode.channelName
                )
                app.podcastRepository.markEpisodeDownloaded(
                    videoId = episode.videoId,
                    localPath = mp3.absolutePath,
                    artworkPath = artwork?.absolutePath,
                    watchRelativePath = mp3.name
                )
            } catch (error: Exception) {
                app.podcastRepository.updateEpisodeState(
                    episode.videoId,
                    EpisodeStatus.FAILED,
                    null,
                    error.message ?: "Download failed."
                )
                failed = true
            }
        }

        WatchSyncWorker.enqueue(applicationContext)
        return if (failed) Result.retry() else Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<EpisodeDownloadWorker>()
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                DOWNLOAD_EPISODES, ExistingWorkPolicy.APPEND_OR_REPLACE, request
            )
        }
    }
}

class WatchSyncWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val app = applicationContext as PodcastApplication
        val adb = app.watchAdbManager
        try {
            if (!adb.isConnected() && !adb.reconnectLastKnown()) return Result.success()

            // Process removals first. The queue item is only acknowledged after
            // the remote path is confirmed absent.
            for (deletion in app.podcastRepository.pendingDeletions()) {
                adb.deleteRemoteFile(deletion.remotePath)
                app.podcastRepository.acknowledgeWatchDeletion(deletion.remotePath)
            }

            val episodes = app.podcastRepository.episodes().filter {
                it.status == EpisodeStatus.DOWNLOADED || it.status == EpisodeStatus.WATCH_SYNCED
            }
            for (episode in episodes) {
                val localPath = episode.localFilePath ?: continue
                val relativePath = episode.watchRelativePath ?: continue
                val localFile = File(localPath)
                if (!localFile.isFile) continue

                val remotePath = WATCH_ROOT.trimEnd('/') + "/" + relativePath.trimStart('/')
                val remoteSize = adb.remoteFileSize(remotePath)
                if (remoteSize != localFile.length()) {
                    adb.pushFile(localFile, remotePath)
                }
                app.podcastRepository.markEpisodeWatchSynced(episode.videoId)
            }
            return Result.success()
        } catch (_: Exception) {
            // Pending deletion rows and unsynchronized episode states remain
            // persisted, so a retry can safely resume.
            return Result.retry()
        }
    }

    companion object {
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<WatchSyncWorker>()
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                SYNC_WATCH, ExistingWorkPolicy.APPEND_OR_REPLACE, request
            )
        }
    }
}

object AutomaticSyncScheduler {
    fun enable(context: Context, intervalHours: Int = 1) {
        val safeInterval = intervalHours.coerceIn(1, 168)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val playlistCheck = PeriodicWorkRequestBuilder<PlaylistCheckWorker>(safeInterval.toLong(), TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        val watchSync = PeriodicWorkRequestBuilder<WatchSyncWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_PLAYLIST_CHECK, ExistingPeriodicWorkPolicy.UPDATE, playlistCheck
        )
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WATCH_SYNC, ExistingPeriodicWorkPolicy.UPDATE, watchSync
        )
        PlaylistCheckWorker.enqueue(context)
        WatchSyncWorker.enqueue(context)
    }

    fun disable(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_PLAYLIST_CHECK)
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WATCH_SYNC)
    }
}
