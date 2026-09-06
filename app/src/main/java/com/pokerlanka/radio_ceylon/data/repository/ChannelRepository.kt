package com.pokerlanka.radio_ceylon.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pokerlanka.radio_ceylon.data.model.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "radio_ceylon_prefs")

class ChannelRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private object PreferencesKeys {
        val CHANNELS = stringPreferencesKey("channels_json")
        val BOOKMARKS = stringSetPreferencesKey("bookmarks_set")
    }

    val channelsFlow: Flow<List<Channel>> = context.dataStore.data.map { preferences ->
        val channelsJson = preferences[PreferencesKeys.CHANNELS]
        val bookmarks = preferences[PreferencesKeys.BOOKMARKS] ?: emptySet()

        val rawChannels = if (channelsJson.isNullOrBlank()) {
            Channel.initialChannels
        } else {
            try {
                json.decodeFromString<List<Channel>>(channelsJson)
            } catch (e: Exception) {
                Channel.initialChannels
            }
        }

        rawChannels.map { channel ->
            channel.copy(isBookmarked = bookmarks.contains(channel.id))
        }
    }

    suspend fun getChannelsOnce(): List<Channel> {
        return channelsFlow.first()
    }

    suspend fun toggleBookmark(channelId: String) {
        context.dataStore.edit { preferences ->
            val currentBookmarks = preferences[PreferencesKeys.BOOKMARKS]?.toMutableSet() ?: mutableSetOf()
            if (currentBookmarks.contains(channelId)) {
                currentBookmarks.remove(channelId)
            } else {
                currentBookmarks.add(channelId)
            }
            preferences[PreferencesKeys.BOOKMARKS] = currentBookmarks
        }
    }

    suspend fun addCustomChannel(name: String, url: String, logo: String?) {
        val currentChannels = getChannelsOnce().toMutableList()
        val newChannel = Channel(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            url = url.trim(),
            logo = logo?.trim()?.takeIf { it.isNotBlank() },
            isCustom = true
        )
        currentChannels.add(newChannel)
        saveChannels(currentChannels)
    }

    suspend fun updateChannel(id: String, name: String, url: String, logo: String?) {
        val currentChannels = getChannelsOnce().map { channel ->
            if (channel.id == id) {
                channel.copy(
                    name = name.trim(),
                    url = url.trim(),
                    logo = logo?.trim()?.takeIf { it.isNotBlank() }
                )
            } else {
                channel
            }
        }
        saveChannels(currentChannels)
    }

    suspend fun deleteChannel(id: String) {
        val currentChannels = getChannelsOnce().filterNot { it.id == id }
        saveChannels(currentChannels)
        // Also remove from bookmarks if present
        context.dataStore.edit { preferences ->
            val currentBookmarks = preferences[PreferencesKeys.BOOKMARKS]?.toMutableSet() ?: mutableSetOf()
            if (currentBookmarks.contains(id)) {
                currentBookmarks.remove(id)
                preferences[PreferencesKeys.BOOKMARKS] = currentBookmarks
            }
        }
    }

    suspend fun moveChannel(fromIndex: Int, toIndex: Int) {
        val currentChannels = getChannelsOnce().toMutableList()
        if (fromIndex in currentChannels.indices && toIndex in currentChannels.indices && fromIndex != toIndex) {
            val item = currentChannels.removeAt(fromIndex)
            currentChannels.add(toIndex, item)
            saveChannels(currentChannels)
        }
    }

    suspend fun reorderChannels(channels: List<Channel>) {
        saveChannels(channels)
    }

    /**
     * Resets the built-in stations to their shipped values while keeping anything the user added
     * themselves — which is what the confirmation dialog promises. Dropping the whole key would
     * silently delete every custom station.
     */
    suspend fun restoreDefaults() {
        val customChannels = getChannelsOnce().filter { it.isCustom }
        if (customChannels.isEmpty()) {
            context.dataStore.edit { preferences ->
                preferences.remove(PreferencesKeys.CHANNELS)
            }
        } else {
            saveChannels(Channel.initialChannels + customChannels)
        }
    }

    private suspend fun saveChannels(channels: List<Channel>) {
        val jsonString = json.encodeToString(channels)
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.CHANNELS] = jsonString
        }
    }
}
