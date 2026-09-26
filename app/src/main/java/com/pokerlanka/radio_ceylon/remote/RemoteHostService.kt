package com.pokerlanka.radio_ceylon.remote

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pokerlanka.radio_ceylon.MainActivity
import com.pokerlanka.radio_ceylon.R
import com.pokerlanka.radio_ceylon.RadioApplication

/**
 * Runs for as long as this phone is hosting, so a controller can still reach it with the screen
 * off.
 *
 * While something plays, the media service's own foreground status covers this. An idle host has
 * none, and a few minutes after its screen goes off Doze cuts the app's network — which is when
 * controllers used to lose the connection. The locks in [RemoteControlManager] cannot prevent
 * that: Doze ignores wake locks, and from Android 14 a high-perf Wi-Fi lock only holds while the
 * screen is on.
 *
 * The hosting itself stays in [RemoteControlManager]; this only keeps the process eligible for
 * network access.
 */
class RemoteHostService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        } catch (e: Exception) {
            Log.w(TAG, "Could not move the host service to the foreground: ${e.message}")
            stopSelf()
        }
        // If the process dies, the hosting dies with it, so a restarted service would have
        // nothing to keep alive.
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, RadioApplication.CHANNEL_ID_REMOTE)
            .setSmallIcon(R.drawable.ic_notification_remote)
            .setContentTitle(getString(R.string.remote_host_notification_title))
            .setContentText(getString(R.string.remote_host_notification_text))
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "RemoteHostService"
        private const val NOTIFICATION_ID = 47531

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, RemoteHostService::class.java)
                )
            } catch (e: Exception) {
                // Android 12+ refuses this from the background, e.g. a session restored just as
                // the app was sent away. Hosting still works then, just without the screen-off
                // protection until hosting is next started.
                Log.w(TAG, "Could not start the host service: ${e.message}")
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RemoteHostService::class.java))
        }
    }
}
