package com.pokerlanka.radio_ceylon

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.pokerlanka.radio_ceylon.utils.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RadioApplication : Application() {

    companion object {
        const val CHANNEL_ID_MEDIA = "radio_ceylon_media_playback"
        const val CHANNEL_ID_ALARM = "radio_ceylon_alarm"
        const val CHANNEL_ID_UPDATES = "radio_ceylon_updates"
        const val CHANNEL_ID_REMOTE = "radio_ceylon_remote_host"
    }

    private val applicationScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()

        // Fire-and-forget: throttled inside Updater, and a failure here must never block startup.
        applicationScope.launch {
            runCatching { Updater.checkAutoUpdate(this@RadioApplication) }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(NotificationManager::class.java)

            val mediaChannel = NotificationChannel(
                CHANNEL_ID_MEDIA,
                getString(R.string.media_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.media_notification_channel_desc)
                setShowBadge(false)
            }

            val alarmChannel = NotificationChannel(
                CHANNEL_ID_ALARM,
                getString(R.string.alarm_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.alarm_channel_desc)
                enableVibration(true)
            }

            val updatesChannel = NotificationChannel(
                CHANNEL_ID_UPDATES,
                getString(R.string.update_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.update_channel_desc)
            }

            val remoteChannel = NotificationChannel(
                CHANNEL_ID_REMOTE,
                getString(R.string.remote_host_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.remote_host_channel_desc)
                setShowBadge(false)
            }

            notificationManager?.createNotificationChannel(mediaChannel)
            notificationManager?.createNotificationChannel(alarmChannel)
            notificationManager?.createNotificationChannel(updatesChannel)
            notificationManager?.createNotificationChannel(remoteChannel)
        }
    }
}
