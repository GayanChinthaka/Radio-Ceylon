package com.pokerlanka.radio_ceylon.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ChannelStat(
    val totalMillis: Long = 0L,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L
)

/**
 * Listening statistics, keyed by channel id.
 *
 * Writes come from the media service rather than the UI, because playback outlives the Activity —
 * a session started from the notification or Android Auto still has to be counted.
 */
class PlayHistoryRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private object Keys {
        val HISTORY = stringPreferencesKey("play_history")
    }

    /** Sessions shorter than this are treated as channel-surfing and not recorded. */
    private val minimumSessionMillis = 5_000L

    val statsFlow: Flow<Map<String, ChannelStat>> = context.dataStore.data.map { preferences ->
        decode(preferences[Keys.HISTORY])
    }

    /**
     * Adds one finished listening session. [elapsedMillis] under the minimum is dropped, but the
     * play count still moves so "how often do I tap this station" stays honest.
     */
    suspend fun recordSession(channelId: String, elapsedMillis: Long, endedAt: Long) {
        context.dataStore.edit { preferences ->
            val current = decode(preferences[Keys.HISTORY]).toMutableMap()
            val existing = current[channelId] ?: ChannelStat()
            current[channelId] = existing.copy(
                totalMillis = existing.totalMillis +
                    (if (elapsedMillis >= minimumSessionMillis) elapsedMillis else 0L),
                playCount = existing.playCount + 1,
                lastPlayedAt = endedAt
            )
            preferences[Keys.HISTORY] = json.encodeToString(current.toMap())
        }
    }

    suspend fun reset() {
        context.dataStore.edit { preferences ->
            preferences.remove(Keys.HISTORY)
        }
    }

    private fun decode(raw: String?): Map<String, ChannelStat> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            json.decodeFromString<Map<String, ChannelStat>>(raw)
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
