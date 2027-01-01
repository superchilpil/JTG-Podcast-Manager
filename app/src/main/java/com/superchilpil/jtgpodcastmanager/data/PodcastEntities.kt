package com.superchilpil.jtgpodcastmanager.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "playlists",
    indices = [Index(value = ["url"], unique = true)]
)
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val enabled: Boolean = true,
    val lastCheckedAt: Long? = null
)

@Entity(tableName = "episodes")
data class EpisodeEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val channelName: String?,
    val webpageUrl: String,
    val status: EpisodeStatus = EpisodeStatus.DISCOVERED,
    val localFilePath: String? = null,
    val artworkPath: String? = null,
    val watchRelativePath: String? = null,
    val publishedAt: Long? = null,
    val discoveredAt: Long,
    val lastError: String? = null,
    val manuallyDeleted: Boolean = false
)

@Entity(
    tableName = "playlist_memberships",
    primaryKeys = ["playlistId", "videoId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = EpisodeEntity::class,
            parentColumns = ["videoId"],
            childColumns = ["videoId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("videoId")]
)
data class PlaylistMembershipEntity(
    val playlistId: Long,
    val videoId: String
)

@Entity(tableName = "pending_watch_deletions")
data class PendingWatchDeletionEntity(
    @PrimaryKey val remotePath: String,
    val videoId: String,
    val localPath: String?,
    val queuedAt: Long
)

enum class EpisodeStatus {
    DISCOVERED,
    QUEUED,
    DOWNLOADING,
    DOWNLOADED,
    FAILED,
    DELETED,
    WATCH_SYNCED
}

data class DiscoveredVideo(
    val videoId: String,
    val title: String,
    val channelName: String?,
    val webpageUrl: String,
    val publishedAt: Long? = null
)
