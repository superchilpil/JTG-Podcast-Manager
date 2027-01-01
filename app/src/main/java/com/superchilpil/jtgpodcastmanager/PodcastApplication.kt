package com.superchilpil.jtgpodcastmanager

import android.app.Application
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import androidx.room.Room
import com.superchilpil.jtgpodcastmanager.data.PodcastDatabase
import com.superchilpil.jtgpodcastmanager.data.PodcastRepository
import com.superchilpil.jtgpodcastmanager.download.YtDlpService
import com.superchilpil.jtgpodcastmanager.watch.WatchAdbManager
import com.superchilpil.jtgpodcastmanager.work.AutomaticSyncScheduler
import com.superchilpil.jtgpodcastmanager.work.WatchSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PodcastApplication : Application() {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var database: PodcastDatabase
        private set

    lateinit var podcastRepository: PodcastRepository
        private set

    lateinit var ytDlpService: YtDlpService
        private set

    lateinit var watchAdbManager: WatchAdbManager
        private set

    fun setAutomaticSyncEnabled(enabled: Boolean) {
        val preferences = getSharedPreferences("settings", MODE_PRIVATE)
        preferences.edit().putBoolean("automatic_sync", enabled).apply()
        if (enabled) AutomaticSyncScheduler.enable(
            applicationContext,
            preferences.getInt("check_interval_hours", 1)
        ) else AutomaticSyncScheduler.disable(applicationContext)
    }

    fun mp3BitrateKbps(): Int {
        val value = getSharedPreferences("settings", MODE_PRIVATE).getInt("mp3_bitrate_kbps", 320)
        return if (value in setOf(128, 192, 256, 320)) value else 320
    }

    fun setMp3BitrateKbps(value: Int) {
        require(value in setOf(128, 192, 256, 320))
        getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("mp3_bitrate_kbps", value).apply()
    }

    fun setCheckIntervalHours(hours: Int) {
        val safeHours = hours.coerceIn(1, 168)
        val preferences = getSharedPreferences("settings", MODE_PRIVATE)
        preferences.edit().putInt("check_interval_hours", safeHours).apply()
        if (preferences.getBoolean("automatic_sync", false)) {
            AutomaticSyncScheduler.enable(applicationContext, safeHours)
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }
        database = Room.databaseBuilder(
            applicationContext,
            PodcastDatabase::class.java,
            "podcast-library.db"
        ).addMigrations(PodcastDatabase.MIGRATION_1_2).build()
        podcastRepository = PodcastRepository(database)
        ytDlpService = YtDlpService(applicationContext)
        watchAdbManager = WatchAdbManager(applicationContext)
        applicationScope.launch {
            if (watchAdbManager.reconnectLastKnown()) {
                WatchSyncWorker.enqueue(applicationContext)
            }
        }
        if (getSharedPreferences("settings", MODE_PRIVATE).getBoolean("automatic_sync", false)) {
            AutomaticSyncScheduler.enable(
                applicationContext,
                getSharedPreferences("settings", MODE_PRIVATE).getInt("check_interval_hours", 1)
            )
        }
    }
}
