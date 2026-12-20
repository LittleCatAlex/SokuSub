package com.sokusub.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.sokusub.app.data.SettingsRepository
import com.sokusub.app.model.ModelDownloader
import com.sokusub.app.update.AppUpdateManager

class SokuSubApp : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var modelDownloader: ModelDownloader
        private set

    lateinit var appUpdateManager: AppUpdateManager
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        modelDownloader = ModelDownloader(this)
        appUpdateManager = AppUpdateManager(this)
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            NOTIF_CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val NOTIF_CHANNEL_ID = "sokusub_live_channel"
    }
}
