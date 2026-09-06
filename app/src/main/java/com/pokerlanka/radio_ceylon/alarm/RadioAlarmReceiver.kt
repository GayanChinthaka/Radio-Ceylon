package com.pokerlanka.radio_ceylon.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.ContextCompat
import com.pokerlanka.radio_ceylon.service.RadioMediaLibraryService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

class RadioAlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_ALARM = "com.pokerlanka.radio_ceylon.ACTION_ALARM"
        const val EXTRA_CHANNEL_ID = "alarm_channel_id"
        const val EXTRA_VIBRATE = "alarm_vibrate"
    }

    override fun onReceive(context: Context, intent: Intent) {
        // A boot broadcast is not an alarm going off. Without this branch every reboot started
        // playing the first station, because the channel id was simply absent.
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            rescheduleStoredAlarm(context)
            return
        }

        startAlarmPlayback(context, intent)
    }

    private fun startAlarmPlayback(context: Context, intent: Intent) {
        val channelId = intent.getStringExtra(EXTRA_CHANNEL_ID)
        val vibrate = intent.getBooleanExtra(EXTRA_VIBRATE, false)

        if (vibrate) {
            triggerVibration(context)
        }

        val serviceIntent = Intent(context, RadioMediaLibraryService::class.java).apply {
            action = RadioMediaLibraryService.ACTION_PLAY_CHANNEL
            putExtra(RadioMediaLibraryService.EXTRA_CHANNEL_ID, channelId)
        }

        ContextCompat.startForegroundService(context, serviceIntent)
    }

    /** Exact alarms do not survive a reboot, so re-arm the stored one. */
    private fun rescheduleStoredAlarm(context: Context) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            try {
                val scheduler = RadioAlarmScheduler(appContext)
                val config = scheduler.alarmConfigFlow.first()
                val channelId = config.channelId
                if (config.isEnabled && channelId != null) {
                    val calendar = Calendar.getInstance().apply {
                        timeInMillis = config.timeInMillis
                    }
                    scheduler.scheduleAlarm(
                        hour = calendar.get(Calendar.HOUR_OF_DAY),
                        minute = calendar.get(Calendar.MINUTE),
                        channelId = channelId,
                        vibrate = config.vibrate
                    )
                }
            } catch (_: Exception) {
                // Nothing useful to do on boot; the user can re-arm from the Alarm screen.
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun triggerVibration(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator?.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 500, 200, 500), -1)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 200, 500), -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(longArrayOf(0, 500, 200, 500), -1)
                }
            }
        } catch (_: Exception) {}
    }
}
