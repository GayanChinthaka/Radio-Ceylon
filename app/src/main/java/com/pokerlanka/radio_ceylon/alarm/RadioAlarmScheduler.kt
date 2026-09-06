package com.pokerlanka.radio_ceylon.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pokerlanka.radio_ceylon.data.repository.dataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Calendar

data class AlarmConfig(
    val isEnabled: Boolean,
    val timeInMillis: Long,
    val channelId: String?,
    val vibrate: Boolean
)

class RadioAlarmScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private object Keys {
        val ENABLED = booleanPreferencesKey("alarm_enabled")
        val TIME_MILLIS = longPreferencesKey("alarm_time_millis")
        val CHANNEL_ID = stringPreferencesKey("alarm_channel_id")
        val VIBRATE = booleanPreferencesKey("alarm_vibrate")
    }

    val alarmConfigFlow: Flow<AlarmConfig> = context.dataStore.data.map { prefs ->
        AlarmConfig(
            isEnabled = prefs[Keys.ENABLED] ?: false,
            timeInMillis = prefs[Keys.TIME_MILLIS] ?: 0L,
            channelId = prefs[Keys.CHANNEL_ID],
            vibrate = prefs[Keys.VIBRATE] ?: true
        )
    }

    suspend fun scheduleAlarm(hour: Int, minute: Int, channelId: String, vibrate: Boolean) {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (before(Calendar.getInstance())) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        val triggerTime = calendar.timeInMillis
        val intent = Intent(context, RadioAlarmReceiver::class.java).apply {
            // The receiver also handles BOOT_COMPLETED, so it needs to tell the two apart.
            action = RadioAlarmReceiver.ACTION_ALARM
            putExtra(RadioAlarmReceiver.EXTRA_CHANNEL_ID, channelId)
            putExtra(RadioAlarmReceiver.EXTRA_VIBRATE, vibrate)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerTime,
                pendingIntent
            )
        } else {
            alarmManager.setExact(
                AlarmManager.RTC_WAKEUP,
                triggerTime,
                pendingIntent
            )
        }

        context.dataStore.edit { prefs ->
            prefs[Keys.ENABLED] = true
            prefs[Keys.TIME_MILLIS] = triggerTime
            prefs[Keys.CHANNEL_ID] = channelId
            prefs[Keys.VIBRATE] = vibrate
        }
    }

    suspend fun cancelAlarm() {
        // PendingIntent equality includes the action, so this must match scheduleAlarm exactly.
        val intent = Intent(context, RadioAlarmReceiver::class.java).apply {
            action = RadioAlarmReceiver.ACTION_ALARM
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            1001,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }

        context.dataStore.edit { prefs ->
            prefs[Keys.ENABLED] = false
        }
    }
}
