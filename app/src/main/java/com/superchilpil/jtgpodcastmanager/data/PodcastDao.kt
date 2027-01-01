package com.superchilpil.jtgpodcastmanager.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface PodcastDao {
    @Query("SELECT * FROM playlists ORDER BY title COLLATE NOCASE")
    suspend fun getPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylist(playlistId: Long): PlaylistEntity?

    @Upsert
    suspend fun upsertPlaylist(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT e.* FROM episodes e INNER JOIN playlist_memberships m ON m.videoId = e.videoId WHERE m.playlistId = :playlistId ORDER BY e.discoveredAt DESC")
    suspend fun getEpisodesForPlaylist(playlistId: Long): List<EpisodeEntity>

    @Query("SELECT * FROM episodes ORDER BY discoveredAt DESC")
    suspend fun getAllEpisodes(): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE videoId = :videoId LIMIT 1")
    suspend fun getEpisode(videoId: String): EpisodeEntity?

    @Upsert
    suspend fun upsertEpisode(episode: EpisodeEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMembership(membership: PlaylistMembershipEntity)

    @Query("SELECT videoId FROM playlist_memberships WHERE playlistId = :playlistId")
    suspend fun getPlaylistVideoIds(playlistId: Long): List<String>

    @Query("SELECT p.title FROM playlists p INNER JOIN playlist_memberships m ON m.playlistId = p.id WHERE m.videoId = :videoId ORDER BY p.title COLLATE NOCASE LIMIT 1")
    suspend fun getPrimaryPlaylistTitle(videoId: String): String?

    @Query("DELETE FROM playlist_memberships WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun removeMembership(playlistId: Long, videoId: String)

    @Query("SELECT COUNT(*) FROM playlist_memberships WHERE videoId = :videoId")
    suspend fun membershipCount(videoId: String): Int

    @Query("DELETE FROM episodes WHERE videoId = :videoId")
    suspend fun deleteEpisode(videoId: String)

    @Query("UPDATE playlists SET lastCheckedAt = :checkedAt WHERE id = :playlistId")
    suspend fun setPlaylistChecked(playlistId: Long, checkedAt: Long)

    @Query("UPDATE episodes SET status = :status, localFilePath = :localPath, lastError = :error WHERE videoId = :videoId AND manuallyDeleted = 0")
    suspend fun setEpisodeState(videoId: String, status: EpisodeStatus, localPath: String?, error: String?)

    @Query("UPDATE episodes SET status = 'DOWNLOADED', localFilePath = :localPath, artworkPath = :artworkPath, watchRelativePath = :watchRelativePath, lastError = NULL WHERE videoId = :videoId AND manuallyDeleted = 0")
    suspend fun setEpisodeDownloaded(videoId: String, localPath: String, artworkPath: String?, watchRelativePath: String)

    @Query("UPDATE episodes SET watchRelativePath = :relativePath WHERE videoId = :videoId")
    suspend fun setWatchRelativePath(videoId: String, relativePath: String)

    @Query("UPDATE episodes SET status = 'WATCH_SYNCED' WHERE videoId = :videoId AND manuallyDeleted = 0")
    suspend fun markEpisodeWatchSynced(videoId: String)

    @Query("UPDATE episodes SET status = 'DELETED', manuallyDeleted = 1, localFilePath = NULL, artworkPath = NULL, lastError = NULL WHERE videoId = :videoId")
    suspend fun markManuallyDeleted(videoId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun queueWatchDeletion(deletion: PendingWatchDeletionEntity)

    @Query("SELECT * FROM pending_watch_deletions ORDER BY queuedAt")
    suspend fun getPendingWatchDeletions(): List<PendingWatchDeletionEntity>

    @Query("DELETE FROM pending_watch_deletions WHERE remotePath = :remotePath")
    suspend fun resolveWatchDeletion(remotePath: String)

    @Query("SELECT DISTINCT e.* FROM episodes e INNER JOIN playlist_memberships m ON m.videoId = e.videoId INNER JOIN playlists p ON p.id = m.playlistId WHERE e.manuallyDeleted = 0 AND (e.status IN ('QUEUED', 'DOWNLOADING') OR (p.enabled = 1 AND e.status IN ('DISCOVERED', 'FAILED')))")
    suspend fun getDownloadCandidates(): List<EpisodeEntity>

    @Query("UPDATE episodes SET status = 'QUEUED', lastError = NULL WHERE videoId = :videoId AND manuallyDeleted = 0 AND status IN ('DISCOVERED', 'FAILED', 'QUEUED')")
    suspend fun queueEpisodeForDownload(videoId: String): Int

    @Query("SELECT COUNT(*) FROM playlists")
    suspend fun playlistCount(): Int

    @Query("SELECT COUNT(*) FROM episodes")
    suspend fun episodeCount(): Int
}
