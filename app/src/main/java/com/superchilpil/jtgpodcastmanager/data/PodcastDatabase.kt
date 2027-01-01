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
    version = 2,
    exportSchema = true
)
abstract class PodcastDatabase : RoomDatabase() {
    abstract fun podcastDao(): PodcastDao

    companion object {
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE episodes ADD COLUMN artworkPath TEXT")
            }
        }
    }
}

class PodcastConverters {
    @TypeConverter
    fun statusToString(value: EpisodeStatus): String = value.name

    @TypeConverter
    fun stringToStatus(value: String): EpisodeStatus = EpisodeStatus.valueOf(value)
}
