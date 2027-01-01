package com.superchilpil.jtgpodcastmanager

import android.app.Application
import androidx.room.Room
import com.superchilpil.jtgpodcastmanager.data.PodcastDatabase
import com.superchilpil.jtgpodcastmanager.data.PodcastRepository
import com.superchilpil.jtgpodcastmanager.watch.WatchAdbManager

class PodcastApplication : Application() {
    lateinit var database: PodcastDatabase
        private set

    lateinit var podcastRepository: PodcastRepository
        private set

    lateinit var watchAdbManager: WatchAdbManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(
            applicationContext,
            PodcastDatabase::class.java,
            "podcast-library.db"
        ).build()
        podcastRepository = PodcastRepository(database)
        watchAdbManager = WatchAdbManager(applicationContext)
    }
}
