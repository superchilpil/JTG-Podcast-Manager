package com.superchilpil.jtgpodcastmanager.work

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.os.Environment
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.superchilpil.jtgpodcastmanager.PodcastApplication
import com.superchilpil.jtgpodcastmanager.data.DiscoveredVideo as StoredVideo
import com.superchilpil.jtgpodcastmanager.data.EpisodeStatus
import java.io.File
import java.io.IOException
import java.security.MessageDigest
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
        if (playlists.isEmpty()) return Result.success()
        setForeground(PodcastNotifications.foregroundInfo(
            applicationContext, "Checking YouTube playlists", "Preparing playlist checks",
            PodcastNotifications.PLAYLIST_ID, 0, playlists.size
        ))
        var checked = 0
        var discovered = 0
        var unavailable = 0
        for ((index, playlist) in playlists.withIndex()) {
            setForeground(PodcastNotifications.foregroundInfo(
                applicationContext, "Checking YouTube playlists", playlist.title,
                PodcastNotifications.PLAYLIST_ID, index, playlists.size
            ))
            try {
                val snapshot = app.ytDlpService.getPlaylistSnapshot(playlist.url)
                val result = app.podcastRepository.reconcilePlaylist(
                    playlist.id,
                    snapshot.videos.map {
                        StoredVideo(it.videoId, it.title, it.channelName, it.webpageUrl, it.publishedAt)
                    }
                )
                discovered += result.newlyDiscovered
                checked++
            } catch (_: Exception) {
                unavailable++
                // A failed or partial fetch is deliberately not reconciled:
                // it must never be interpreted as playlist removals.
            }
        }
        PodcastNotifications.show(applicationContext, "Playlist check complete", "$checked playlist(s) checked; $discovered new episode(s); $unavailable unavailable.", PodcastNotifications.PLAYLIST_ID)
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
        setForeground(PodcastNotifications.foregroundInfo(
            applicationContext, "Downloading podcasts", "Preparing ${candidates.size} episode(s)",
            PodcastNotifications.DOWNLOAD_ID, 0, candidates.size
        ))

        val musicRoot = app.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: app.filesDir
        val audioDirectory = File(musicRoot, "Podcasts")
        val artworkDirectory = File(audioDirectory, "Artwork")
        var failed = false
        var completed = 0

        for ((index, episode) in candidates.withIndex()) {
            setForeground(PodcastNotifications.foregroundInfo(
                applicationContext, "Downloading podcasts", episode.title,
                PodcastNotifications.DOWNLOAD_ID, index, candidates.size
            ))
            try {
                app.podcastRepository.updateEpisodeState(
                    episode.videoId, EpisodeStatus.DOWNLOADING, null
                )
                val artwork = runCatching {
                    app.ytDlpService.downloadThumbnail(
                        episode.webpageUrl, episode.videoId, artworkDirectory
                    )
                }.getOrNull()

                val playlistFolder = app.podcastRepository.playlistFolderForEpisode(episode.videoId)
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
                    watchRelativePath = "$playlistFolder/${mp3.name}"
                )
                completed++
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
        PodcastNotifications.show(
            applicationContext,
            if (failed) "Some downloads need retry" else "Podcast downloads complete",
            "$completed of ${candidates.size} episode(s) downloaded.",
            PodcastNotifications.DOWNLOAD_ID
        )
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

    private suspend fun trySetForeground(info: ForegroundInfo) {
        try {
            setForeground(info)
        } catch (_: ForegroundServiceStartNotAllowedException) {
            // Android may reject foreground-service launches for scheduled background work.
            // Continue as ordinary WorkManager work; persisted sync state makes retries safe.
        }
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as PodcastApplication
        val adb = app.watchAdbManager
        try {
            trySetForeground(PodcastNotifications.foregroundInfo(
                applicationContext, "Synchronizing watch", "Connecting to Wear OS watch",
                PodcastNotifications.WATCH_ID
            ))
            if (!adb.isConnected() && !adb.reconnectLastKnown()) return Result.success()

            // Process removals first. The queue item is only acknowledged after
            // the remote path is confirmed absent.
            val deletions = app.podcastRepository.pendingDeletions()
            for ((index, deletion) in deletions.withIndex()) {
                trySetForeground(PodcastNotifications.foregroundInfo(
                    applicationContext, "Synchronizing watch", "Removing ${deletion.videoId}",
                    PodcastNotifications.WATCH_ID, index, deletions.size
                ))
                adb.deleteRemoteFile(deletion.remotePath)
                app.podcastRepository.acknowledgeWatchDeletion(deletion.remotePath)
            }

            val episodes = app.podcastRepository.episodes().filter {
                it.status == EpisodeStatus.DOWNLOADED || it.status == EpisodeStatus.WATCH_SYNCED
            }
            var transferred = 0
            for ((index, episode) in episodes.withIndex()) {
                trySetForeground(PodcastNotifications.foregroundInfo(
                    applicationContext, "Synchronizing watch", episode.title,
                    PodcastNotifications.WATCH_ID, index, episodes.size
                ))
                val localPath = episode.localFilePath ?: continue
                val previousRelativePath = episode.watchRelativePath ?: continue
                val localFile = File(localPath)
                if (!localFile.isFile) continue

                val playlistFolder = app.podcastRepository.playlistFolderForEpisode(episode.videoId)
                val relativePath = "$playlistFolder/${localFile.name}"
                val remotePath = WATCH_ROOT.trimEnd('/') + "/" + relativePath.trimStart('/')
                val previousRemotePath = WATCH_ROOT.trimEnd('/') + "/" + previousRelativePath.trimStart('/')
                val localSize = localFile.length()
                val remoteSize = adb.remoteFileSize(remotePath)
                var shouldPush = remoteSize != localSize
                var localHash: String? = null
                if (!shouldPush) {
                    localHash = sha256(localFile)
                    val remoteHash = adb.remoteSha256(remotePath)
                    if (remoteHash != null && remoteHash != localHash) shouldPush = true
                }
                if (shouldPush) {
                    if (localHash == null) localHash = sha256(localFile)
                    adb.pushFile(localFile, remotePath)
                    val verifiedSize = adb.remoteFileSize(remotePath)
                    val verifiedHash = adb.remoteSha256(remotePath)
                    if (verifiedSize != localSize || (verifiedHash != null && verifiedHash != localHash)) {
                        throw IOException("Watch transfer verification failed for ${episode.title}.")
                    }
                }
                // Keep the old flat copy until the new playlist-folder copy is verified.
                if (previousRelativePath != relativePath && adb.remoteFileSize(previousRemotePath) != null) {
                    adb.deleteRemoteFile(previousRemotePath)
                }
                if (previousRelativePath != relativePath) {
                    app.podcastRepository.updateWatchRelativePath(episode.videoId, relativePath)
                }
                app.podcastRepository.markEpisodeWatchSynced(episode.videoId)
                transferred++
            }
            PodcastNotifications.show(applicationContext, "Watch synchronization complete", "$transferred episode(s) checked on the watch.", PodcastNotifications.WATCH_ID)
            return Result.success()
        } catch (error: Exception) {
            PodcastNotifications.show(applicationContext, "Watch synchronization needs retry", error.message ?: "The watch could not be synchronized.", PodcastNotifications.WATCH_ID)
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

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
