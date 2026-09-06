package com.pokerlanka.radio_ceylon.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pokerlanka.radio_ceylon.ui.theme.ThemeAccent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class ThemeMode {
    SYSTEM, DARK, LIGHT
}

enum class ChannelLayout {
    GRID, LIST
}

/**
 * Every default station broadcasts a single fixed-bitrate ICY stream, so the bitrate cap only
 * bites on stations that publish multiple variants (HLS). The buffer window always applies and is
 * what actually decides whether playback stutters on a weak connection.
 */
enum class StreamQuality(
    val title: String,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    /** `null` means "no cap". */
    val maxAudioBitrate: Int?
) {
    DATA_SAVER("Data Saver", 15_000, 30_000, 64_000),
    AUTO("Auto", 30_000, 50_000, null),
    BEST("Best", 50_000, 120_000, null)
}

enum class AutoBrowseOrder {
    FAVORITES_FIRST, ALL_FIRST
}

class SettingsRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val THEME_ACCENT = stringPreferencesKey("theme_accent")
        val CHANNEL_LAYOUT = stringPreferencesKey("channel_layout")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val LAST_TAB_INDEX = intPreferencesKey("last_tab_index")
        val ACCENT_CACHE = stringPreferencesKey("channel_accent_cache_v4")

        val STREAM_QUALITY = stringPreferencesKey("stream_quality")
        val AUTO_RECONNECT = booleanPreferencesKey("audio_auto_reconnect")
        val PAUSE_ON_UNPLUG = booleanPreferencesKey("audio_pause_on_unplug")
        val DUCK_ON_NOTIFICATION = booleanPreferencesKey("audio_duck_on_notification")

        val AUTO_BROWSE_ORDER = stringPreferencesKey("auto_browse_order")

        val CHECK_FOR_UPDATES = booleanPreferencesKey("check_for_updates")
        val LAST_UPDATE_CHECK_TIME = longPreferencesKey("last_update_check_time")
        val LAST_NOTIFIED_UPDATE_VERSION = stringPreferencesKey("last_notified_update_version")
        val LAST_NOTIFIED_UPDATE_TIME = longPreferencesKey("last_notified_update_time")
    }

    // ---------------------------------------------------------------- appearance

    val themeModeFlow: Flow<ThemeMode> = context.dataStore.data.map { preferences ->
        preferences[Keys.THEME_MODE].toEnumOr(ThemeMode.DARK)
    }

    val themeAccentFlow: Flow<ThemeAccent> = context.dataStore.data.map { preferences ->
        preferences[Keys.THEME_ACCENT].toEnumOr(ThemeAccent.GREEN)
    }

    val channelLayoutFlow: Flow<ChannelLayout> = context.dataStore.data.map { preferences ->
        preferences[Keys.CHANNEL_LAYOUT].toEnumOr(ChannelLayout.GRID)
    }

    val gridColumnsFlow: Flow<Int> = context.dataStore.data.map { preferences ->
        (preferences[Keys.GRID_COLUMNS] ?: 2).coerceIn(2, 3)
    }

    val lastTabIndexFlow: Flow<Int> = context.dataStore.data.map { preferences ->
        (preferences[Keys.LAST_TAB_INDEX] ?: 0).coerceIn(0, 1)
    }

    suspend fun setThemeMode(mode: ThemeMode) = put(Keys.THEME_MODE, mode.name)

    suspend fun setThemeAccent(accent: ThemeAccent) = put(Keys.THEME_ACCENT, accent.name)

    suspend fun setChannelLayout(layout: ChannelLayout) = put(Keys.CHANNEL_LAYOUT, layout.name)

    suspend fun setGridColumns(columns: Int) = put(Keys.GRID_COLUMNS, columns.coerceIn(2, 3))

    suspend fun setLastTabIndex(index: Int) = put(Keys.LAST_TAB_INDEX, index)

    // ------------------------------------------------------ dynamic accent cache

    /**
     * Extracting a colour means downloading and decoding the logo, so the result is cached by
     * channel id. This keeps the accent instant on the second launch and correct while offline.
     */
    suspend fun getAccentCache(): Map<String, Int> {
        val raw = context.dataStore.data.first()[Keys.ACCENT_CACHE] ?: return emptyMap()
        return try {
            json.decodeFromString<Map<String, Int>>(raw)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    suspend fun putAccentCache(channelId: String, argb: Int) {
        val current = getAccentCache().toMutableMap()
        current[channelId] = argb
        put(Keys.ACCENT_CACHE, json.encodeToString(current))
    }

    // -------------------------------------------------------------------- audio

    val streamQualityFlow: Flow<StreamQuality> = context.dataStore.data.map { preferences ->
        preferences[Keys.STREAM_QUALITY].toEnumOr(StreamQuality.AUTO)
    }

    val autoReconnectFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[Keys.AUTO_RECONNECT] ?: true
    }

    val pauseOnUnplugFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[Keys.PAUSE_ON_UNPLUG] ?: true
    }

    val duckOnNotificationFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[Keys.DUCK_ON_NOTIFICATION] ?: true
    }

    suspend fun setStreamQuality(quality: StreamQuality) = put(Keys.STREAM_QUALITY, quality.name)

    suspend fun setAutoReconnect(enabled: Boolean) = put(Keys.AUTO_RECONNECT, enabled)

    suspend fun setPauseOnUnplug(enabled: Boolean) = put(Keys.PAUSE_ON_UNPLUG, enabled)

    suspend fun setDuckOnNotification(enabled: Boolean) = put(Keys.DUCK_ON_NOTIFICATION, enabled)

    // ------------------------------------------------------------- android auto

    val autoBrowseOrderFlow: Flow<AutoBrowseOrder> = context.dataStore.data.map { preferences ->
        preferences[Keys.AUTO_BROWSE_ORDER].toEnumOr(AutoBrowseOrder.FAVORITES_FIRST)
    }

    suspend fun setAutoBrowseOrder(order: AutoBrowseOrder) = put(Keys.AUTO_BROWSE_ORDER, order.name)

    // ------------------------------------------------------------------ updater

    val checkForUpdatesFlow: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[Keys.CHECK_FOR_UPDATES] ?: true
    }

    val lastUpdateCheckTimeFlow: Flow<Long> = context.dataStore.data.map { preferences ->
        preferences[Keys.LAST_UPDATE_CHECK_TIME] ?: 0L
    }

    suspend fun setCheckForUpdates(enabled: Boolean) = put(Keys.CHECK_FOR_UPDATES, enabled)

    suspend fun setLastUpdateCheckTime(millis: Long) = put(Keys.LAST_UPDATE_CHECK_TIME, millis)

    suspend fun getLastNotifiedUpdate(): Pair<String?, Long> {
        val preferences = context.dataStore.data.first()
        return preferences[Keys.LAST_NOTIFIED_UPDATE_VERSION] to
            (preferences[Keys.LAST_NOTIFIED_UPDATE_TIME] ?: 0L)
    }

    suspend fun setLastNotifiedUpdate(version: String, millis: Long) {
        context.dataStore.edit { preferences ->
            preferences[Keys.LAST_NOTIFIED_UPDATE_VERSION] = version
            preferences[Keys.LAST_NOTIFIED_UPDATE_TIME] = millis
        }
    }

    // ------------------------------------------------------------------ helpers

    private suspend fun <T : Any> put(key: androidx.datastore.preferences.core.Preferences.Key<T>, value: T) {
        context.dataStore.edit { preferences -> preferences[key] = value }
    }

    private inline fun <reified T : Enum<T>> String?.toEnumOr(fallback: T): T {
        if (this == null) return fallback
        return try {
            enumValueOf<T>(this)
        } catch (_: Exception) {
            fallback
        }
    }
}
