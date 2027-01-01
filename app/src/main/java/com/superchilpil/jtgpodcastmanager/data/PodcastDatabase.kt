package com.superchilpil.jtgpodcastmanager.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        PlaylistEntity::class,
        EpisodeEntity::class,
        PlaylistMembershipEntity::class,
        PendingWatchDeletionEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class PodcastDatabase : RoomDatabase() {
    abstract fun podcastDao(): PodcastDao
}
