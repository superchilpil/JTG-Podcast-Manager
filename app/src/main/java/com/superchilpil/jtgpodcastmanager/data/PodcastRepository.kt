package com.superchilpil.jtgpodcastmanager.data

import androidx.room.withTransaction
import java.io.File
import java.io.IOException

/**
 * Android port of the Windows manager's playlist-mirroring rules.
 *
 * A caller may only invoke reconcilePlaylist after yt-dlp has returned a
 * complete, successful playlist snapshot. Failed fetches must not be passed
 * here because missing entries are interpreted as removals.
 */
class PodcastRepository(private val database: PodcastDatabase) {
    private val dao = database.podcastDao()

    suspend fun playlists(): List<PlaylistEntity> = dao.getPlaylists()
    suspend fun episodes(): List<EpisodeEntity> = dao.getAllEpisodes()
    suspend fun episodes(playlistId: Long): List<EpisodeEntity> = dao.getEpisodesForPlaylist(playlistId)
    suspend fun pendingDeletions(): List<PendingWatchDeletionEntity> = dao.getPendingWatchDeletions()
    suspend fun downloadCandidates(): List<EpisodeEntity> = dao.getDownloadCandidates()
    suspend fun playlistFolderForEpisode(videoId: String): String =
        sanitizeFolderName(dao.getPrimaryPlaylistTitle(videoId) ?: "Podcasts")

    suspend fun addPlaylist(url: String, title: String): Long {
        require(url.startsWith("https://www.youtube.com/") || url.startsWith("https://youtube.com/")) {
            "Only YouTube playlist URLs are supported."
        }
        require(url.contains("list=")) { "The URL does not contain a YouTube playlist ID." }
        val existing = dao.getPlaylists().firstOrNull { it.url == url }
        if (existing != null) {
            dao.upsertPlaylist(existing.copy(title = title, enabled = true))
            return existing.id
        }
        return dao.upsertPlaylist(PlaylistEntity(url = url, title = title))
    }


    suspend fun removePlaylist(playlistId: Long, watchRoot: String = "/sdcard/Music/Podcasts"): List<PendingWatchDeletionEntity> =
        database.withTransaction {
            val episodesInPlaylist = dao.getEpisodesForPlaylist(playlistId)
            dao.deletePlaylist(playlistId)
            val queued = mutableListOf<PendingWatchDeletionEntity>()
            episodesInPlaylist.forEach { episode ->
                if (dao.membershipCount(episode.videoId) == 0) {
                    listOfNotNull(episode.localFilePath, episode.artworkPath).forEach { path ->
                        val file = File(path)
                        if (file.exists() && !file.delete()) {
                            throw IOException("Could not remove local episode file: $path")
                        }
                    }
                    val relative = episode.watchRelativePath
                    if (!relative.isNullOrBlank()) {
                        val deletion = PendingWatchDeletionEntity(
                            remotePath = joinRemotePath(watchRoot, relative),
                            videoId = episode.videoId,
                            localPath = episode.localFilePath,
                            queuedAt = System.currentTimeMillis()
                        )
                        dao.queueWatchDeletion(deletion)
                        queued += deletion
                    }
                    dao.deleteEpisode(episode.videoId)
                }
            }
            queued
        }

    suspend fun setPlaylistEnabled(playlist: PlaylistEntity, enabled: Boolean) {
        dao.upsertPlaylist(playlist.copy(enabled = enabled))
    }

    suspend fun reconcilePlaylist(
        playlistId: Long,
        snapshot: List<DiscoveredVideo>,
        checkedAt: Long = System.currentTimeMillis(),
        watchRoot: String = "/sdcard/Music/Podcasts"
    ): ReconciliationResult = database.withTransaction {
        require(snapshot.map { it.videoId }.distinct().size == snapshot.size) {
            "Playlist snapshot contains duplicate video IDs."
        }
        val playlist = dao.getPlaylist(playlistId)
            ?: throw IllegalArgumentException("Playlist $playlistId does not exist.")

        val currentIds = snapshot.map { it.videoId }.toSet()
        val previousIds = dao.getPlaylistVideoIds(playlistId).toSet()
        val newlyDiscovered = snapshot.count { dao.getEpisode(it.videoId) == null }
        val queued = mutableListOf<PendingWatchDeletionEntity>()

        snapshot.forEach { video ->
            val existing = dao.getEpisode(video.videoId)
            val episode = if (existing == null) {
                EpisodeEntity(
                    videoId = video.videoId,
                    title = video.title,
                    channelName = video.channelName,
                    webpageUrl = video.webpageUrl,
                    publishedAt = video.publishedAt,
                    discoveredAt = checkedAt
                )
            } else {
                existing.copy(
                    title = video.title,
                    channelName = video.channelName ?: existing.channelName,
                    webpageUrl = video.webpageUrl,
                    publishedAt = video.publishedAt ?: existing.publishedAt
                )
            }
            // Preserve DELETED/manual suppression: a later scan must not
            // re-queue a user-deleted episode for download.
            dao.upsertEpisode(episode)
            dao.addMembership(PlaylistMembershipEntity(playlistId, video.videoId))
        }

        val removedIds = previousIds - currentIds
        removedIds.forEach { videoId ->
            dao.removeMembership(playlistId, videoId)
            if (dao.membershipCount(videoId) == 0) {
                val episode = dao.getEpisode(videoId)
                if (episode != null) {
                    listOfNotNull(episode.localFilePath, episode.artworkPath).forEach { path ->
                        val localFile = File(path)
                        if (localFile.exists() && !localFile.delete()) {
                            throw IOException("Could not remove local episode file: $path")
                        }
                    }
                    val relativePath = episode.watchRelativePath
                    if (!relativePath.isNullOrBlank()) {
                        val remote = joinRemotePath(watchRoot, relativePath)
                        val deletion = PendingWatchDeletionEntity(
                            remotePath = remote,
                            videoId = videoId,
                            localPath = episode.localFilePath,
                            queuedAt = checkedAt
                        )
                        dao.queueWatchDeletion(deletion)
                        queued += deletion
                    }
                    dao.deleteEpisode(videoId)
                }
            }
        }

        dao.setPlaylistChecked(playlistId, checkedAt)
        ReconciliationResult(
            playlistTitle = playlist.title,
            newlyDiscovered = newlyDiscovered,
            removedFromPlaylist = removedIds.size,
            queuedWatchDeletions = queued
        )
    }

    suspend fun markEpisodeManuallyDeleted(videoId: String, watchRoot: String = "/sdcard/Music/Podcasts") {
        database.withTransaction {
            val episode = dao.getEpisode(videoId) ?: return@withTransaction
            listOfNotNull(episode.localFilePath, episode.artworkPath).forEach { path ->
                val localFile = File(path)
                if (localFile.exists() && !localFile.delete()) {
                    throw IOException("Could not remove local episode file: $path")
                }
            }
            val relativePath = episode.watchRelativePath
            if (!relativePath.isNullOrBlank()) {
                dao.queueWatchDeletion(
                    PendingWatchDeletionEntity(
                        remotePath = joinRemotePath(watchRoot, relativePath),
                        videoId = videoId,
                        localPath = episode.localFilePath,
                        queuedAt = System.currentTimeMillis()
                    )
                )
            }
            // Keep the record and playlist memberships so a playlist scan
            // does not mistake this intentional deletion for a new episode.
            dao.markManuallyDeleted(videoId)
        }
    }

    suspend fun updateEpisodeState(videoId: String, status: EpisodeStatus, localPath: String?, error: String? = null) {
        dao.setEpisodeState(videoId, status, localPath, error)
    }

    suspend fun queueEpisodesForDownload(videoIds: Set<String>): Int {
        var queued = 0
        videoIds.forEach { queued += dao.queueEpisodeForDownload(it) }
        return queued
    }

    suspend fun markEpisodeDownloaded(videoId: String, localPath: String, artworkPath: String?, watchRelativePath: String) {
        dao.setEpisodeDownloaded(videoId, localPath, artworkPath, watchRelativePath)
    }

    suspend fun markEpisodeWatchSynced(videoId: String) {
        dao.markEpisodeWatchSynced(videoId)
    }

    suspend fun updateWatchRelativePath(videoId: String, relativePath: String) {
        dao.setWatchRelativePath(videoId, relativePath)
    }

    suspend fun acknowledgeWatchDeletion(remotePath: String) {
        dao.resolveWatchDeletion(remotePath)
    }

    private fun sanitizeFolderName(value: String): String {
        val cleaned = value
            .replace("/", "_").replace("\\", "_")
            .replace(":", "_").replace("*", "_")
            .replace("?", "_").replace("\"", "_")
            .replace("<", "_").replace(">", "_").replace("|", "_")
            .filterNot { it.isISOControl() }
            .trim().trimEnd('.')
        return cleaned.ifBlank { "Podcasts" }
    }

    private fun joinRemotePath(root: String, relative: String): String =
        root.trimEnd('/') + "/" + relative.trimStart('/')
}

data class ReconciliationResult(
    val playlistTitle: String,
    val newlyDiscovered: Int,
    val removedFromPlaylist: Int,
    val queuedWatchDeletions: List<PendingWatchDeletionEntity>
)
