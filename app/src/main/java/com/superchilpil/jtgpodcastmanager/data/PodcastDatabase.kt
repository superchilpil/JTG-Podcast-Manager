package com.superchilpil.jtgpodcastmanager.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

@TypeConverters(PodcastConverters::class)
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

class PodcastConverters {
    @TypeConverter
    fun statusToString(value: EpisodeStatus): String = value.name

    @TypeConverter
    fun stringToStatus(value: String): EpisodeStatus = EpisodeStatus.valueOf(value)
}
