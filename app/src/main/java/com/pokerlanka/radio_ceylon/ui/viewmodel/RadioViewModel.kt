package com.pokerlanka.radio_ceylon.ui.viewmodel

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.pokerlanka.radio_ceylon.alarm.AlarmConfig
import com.pokerlanka.radio_ceylon.alarm.RadioAlarmScheduler
import com.pokerlanka.radio_ceylon.data.model.Channel
import com.pokerlanka.radio_ceylon.data.repository.AutoBrowseOrder
import com.pokerlanka.radio_ceylon.data.repository.ChannelLayout
import com.pokerlanka.radio_ceylon.data.repository.ChannelRepository
import com.pokerlanka.radio_ceylon.data.repository.ChannelStat
import com.pokerlanka.radio_ceylon.data.repository.PlayHistoryRepository
import com.pokerlanka.radio_ceylon.data.repository.SettingsRepository
import com.pokerlanka.radio_ceylon.data.repository.StreamQuality
import com.pokerlanka.radio_ceylon.data.repository.ThemeMode
import com.pokerlanka.radio_ceylon.ui.theme.ChannelColorExtractor
import com.pokerlanka.radio_ceylon.ui.theme.ThemeAccent
import com.pokerlanka.radio_ceylon.ui.theme.asReadableAccent
import com.pokerlanka.radio_ceylon.remote.RemoteControlManager
import com.pokerlanka.radio_ceylon.remote.RemoteRole
import com.pokerlanka.radio_ceylon.remote.RemoteState
import com.pokerlanka.radio_ceylon.remote.SavedPairing
import com.pokerlanka.radio_ceylon.service.RadioMediaLibraryService
import com.pokerlanka.radio_ceylon.service.SleepTimerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class PlaybackStatus {
    IDLE, BUFFERING, PLAYING, ERROR
}

@OptIn(UnstableApi::class)
class RadioViewModel(application: Application) : AndroidViewModel(application) {

    private val channelRepository = ChannelRepository(application)
    private val settingsRepository = SettingsRepository(application)
    private val playHistoryRepository = PlayHistoryRepository(application)
    private val alarmScheduler = RadioAlarmScheduler(application)

    val remoteControlManager: RemoteControlManager = RemoteControlManager(
        context = application,
        onExecuteHostCommand = { action, channelId, vol ->
            when (action) {
                "play" -> {
                    if (channelId != null) {
                        viewModelScope.launch {
                            val all = channelRepository.getChannelsOnce()
                            val target = all.firstOrNull { it.id == channelId }
                            // playChannel() toggles, which suits a tap on this phone. A remote
                            // "play" must not stop a station the controller had not seen start.
                            if (target != null && !isPlayingOrBuffering(target)) playChannel(target)
                            // Always answer: the controller shows "buffering" until it hears back.
                            remoteControlManager.broadcastHostSync()
                        }
                    }
                }
                "stop" -> stopPlayback()
                "setVolume" -> {
                    if (vol != null) setVolume(vol)
                }
            }
        },
        getHostChannels = { channels.value },
        getHostCurrentChannelId = { currentPlayingChannel.value?.id },
        getHostPlaybackStatus = { playbackStatus.value.name },
        getHostVolume = { volume.value }
    )

    val remoteState: StateFlow<RemoteState> = remoteControlManager.state

    val savedRemotePairing: StateFlow<SavedPairing?> = remoteControlManager.savedPairing
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * While driving another phone the UI mirrors that phone, so every path that writes this
     * phone's own (idle) player state checks this first.
     */
    private val isControllingRemote: Boolean
        get() = remoteState.value.let { it.role == RemoteRole.CONTROLLER && it.isConnected }

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    val channels: StateFlow<List<Channel>> = combine(
        channelRepository.channelsFlow,
        remoteControlManager.state
    ) { localChannels, rState ->
        if (rState.role == RemoteRole.CONTROLLER && rState.isConnected && rState.remoteChannels.isNotEmpty()) {
            rState.remoteChannels
        } else {
            localChannels
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val themeMode: StateFlow<ThemeMode> = settingsRepository.themeModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeMode.DARK)

    val themeAccent: StateFlow<ThemeAccent> = settingsRepository.themeAccentFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeAccent.GREEN)

    val channelLayout: StateFlow<ChannelLayout> = settingsRepository.channelLayoutFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ChannelLayout.GRID)

    val gridColumns: StateFlow<Int> = settingsRepository.gridColumnsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 2)

    /** Null until the stored value has been read, so the UI can tell "not loaded" from "All". */
    val lastTabIndex: StateFlow<Int?> = settingsRepository.lastTabIndexFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val streamQuality: StateFlow<StreamQuality> = settingsRepository.streamQualityFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StreamQuality.AUTO)

    val autoReconnect: StateFlow<Boolean> = settingsRepository.autoReconnectFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val pauseOnUnplug: StateFlow<Boolean> = settingsRepository.pauseOnUnplugFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val duckOnNotification: StateFlow<Boolean> = settingsRepository.duckOnNotificationFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val autoBrowseOrder: StateFlow<AutoBrowseOrder> = settingsRepository.autoBrowseOrderFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AutoBrowseOrder.FAVORITES_FIRST)

    val checkForUpdates: StateFlow<Boolean> = settingsRepository.checkForUpdatesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val lastUpdateCheckTime: StateFlow<Long> = settingsRepository.lastUpdateCheckTimeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val playStats: StateFlow<Map<String, ChannelStat>> = playHistoryRepository.statsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /**
     * Accent colour sampled from the current station's logo, for [ThemeAccent.DYNAMIC].
     *
     * Deliberately keeps its last value once playback stops: dropping back to `null` would leave
     * the theme with nothing to show, which is how this used to fall through to the system
     * wallpaper colour and look random.
     */
    private val _dynamicAccentColor = MutableStateFlow<Color?>(null)
    val dynamicAccentColor: StateFlow<Color?> = _dynamicAccentColor.asStateFlow()

    private val accentCache = mutableMapOf<String, Color>()
    private var accentIsDark: Boolean = true

    /** Unclamped sample, so a theme switch re-derives from the source instead of re-clamping. */
    private var lastRawAccent: Color? = null

    val alarmConfig: StateFlow<AlarmConfig> = alarmScheduler.alarmConfigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AlarmConfig(false, 0L, null, true))

    val sleepTimerSeconds: StateFlow<Long?> = SleepTimerManager.remainingSeconds

    private val _currentPlayingChannel = MutableStateFlow<Channel?>(null)
    val currentPlayingChannel: StateFlow<Channel?> = _currentPlayingChannel.asStateFlow()

    private val _playbackStatus = MutableStateFlow(PlaybackStatus.IDLE)
    val playbackStatus: StateFlow<PlaybackStatus> = _playbackStatus.asStateFlow()

    private val _volume = MutableStateFlow(1.0f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    val favoriteChannels: StateFlow<List<Channel>> = channels
        .map { list -> list.filter { it.isBookmarked } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        initMediaController()
        // Silently pick a previous pairing back up; must not block anything on the UI thread.
        remoteControlManager.restoreSession()

        // Synchronize remote controller state to local UI observables when acting as Controller
        viewModelScope.launch {
            var wasControlling = false
            remoteControlManager.state.collect { rState ->
                val controlling = rState.role == RemoteRole.CONTROLLER && rState.isConnected
                if (controlling) {
                    _volume.value = rState.remoteVolume
                    val status = PlaybackStatus.entries
                        .firstOrNull { it.name == rState.remotePlaybackStatus } ?: PlaybackStatus.IDLE
                    _playbackStatus.value = status
                    val targetId = rState.remoteCurrentChannelId
                    if (targetId == null || status == PlaybackStatus.IDLE) {
                        _currentPlayingChannel.value = null
                    } else {
                        val all = rState.remoteChannels.ifEmpty { channelRepository.getChannelsOnce() }
                        val channel = all.firstOrNull { it.id == targetId }
                        _currentPlayingChannel.value = channel
                        if (channel != null) refreshDynamicAccent(channel)
                    }
                } else if (wasControlling) {
                    // The link is gone, dropped or disconnected. Taps now reach this phone's own
                    // player, so show that instead of what the host was last doing.
                    _currentPlayingChannel.value = null
                    _playbackStatus.value = PlaybackStatus.IDLE
                    mediaController?.let { _volume.value = it.volume }
                    updatePlayerState()
                }
                wasControlling = controlling
            }
        }

        // Continuous sync broadcast on Host whenever playing channel, status, volume, or channels change
        viewModelScope.launch {
            combine(
                _currentPlayingChannel,
                _playbackStatus,
                _volume,
                channelRepository.channelsFlow
            ) { _, _, _, _ ->
                if (remoteControlManager.state.value.role == RemoteRole.HOST &&
                    remoteControlManager.state.value.isConnected) {
                    remoteControlManager.broadcastHostSync()
                }
            }.collect()
        }

        viewModelScope.launch {
            // Warm the in-memory cache so a relaunch shows the right accent without a round trip.
            settingsRepository.getAccentCache().forEach { (id, argb) ->
                accentCache[id] = Color(argb)
            }
            _currentPlayingChannel.value?.let { refreshDynamicAccent(it) }
        }
    }

    /**
     * The dark/light decision lives in Compose (System mode resolves against the OS), so the UI
     * pushes it down here. Re-clamps the current colour for the new theme.
     */
    fun onDarkThemeChanged(isDark: Boolean) {
        if (accentIsDark == isDark) return
        accentIsDark = isDark
        lastRawAccent?.let { _dynamicAccentColor.value = it.asReadableAccent(isDark) }
    }

    private fun refreshDynamicAccent(channel: Channel) {
        accentCache[channel.id]?.let { raw ->
            lastRawAccent = raw
            _dynamicAccentColor.value = raw.asReadableAccent(accentIsDark)
            return
        }

        viewModelScope.launch {
            val raw = ChannelColorExtractor.extractRawAccent(getApplication(), channel.logo)
                ?: return@launch
            accentCache[channel.id] = raw
            settingsRepository.putAccentCache(channel.id, raw.toArgb())
            // Guard against a fast station switch landing the wrong colour.
            if (_currentPlayingChannel.value?.id == channel.id) {
                lastRawAccent = raw
                _dynamicAccentColor.value = raw.asReadableAccent(accentIsDark)
            }
        }
    }

    private fun initMediaController() {
        val sessionToken = SessionToken(
            getApplication(),
            ComponentName(getApplication(), RadioMediaLibraryService::class.java)
        )
        controllerFuture = MediaController.Builder(getApplication(), sessionToken).buildAsync()
        controllerFuture?.addListener({
            try {
                mediaController = controllerFuture?.get()
                setupPlayerListener()
                updatePlayerState()
            } catch (_: Exception) {}
        }, ContextCompat.getMainExecutor(getApplication()))
    }

    private fun setupPlayerListener() {
        mediaController?.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                updatePlayerState()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updatePlayerState()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayerState()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updatePlayerState()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                updatePlayingChannelFromItem(mediaItem)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!isControllingRemote) _playbackStatus.value = PlaybackStatus.ERROR
            }
        })
    }

    private fun updatePlayerState() {
        val controller = mediaController ?: return
        // Runs on every resume and player event. On a controller this phone's player is idle, and
        // letting it through wiped the mirrored host state, which hid the mini player.
        if (isControllingRemote) return
        when {
            controller.isPlaying || (controller.playWhenReady && controller.playbackState == Player.STATE_READY) -> {
                _playbackStatus.value = PlaybackStatus.PLAYING
                updatePlayingChannelFromItem(controller.currentMediaItem)
            }
            controller.playbackState == Player.STATE_BUFFERING && controller.playWhenReady -> {
                _playbackStatus.value = PlaybackStatus.BUFFERING
                updatePlayingChannelFromItem(controller.currentMediaItem)
            }
            controller.playerError != null -> {
                _playbackStatus.value = PlaybackStatus.ERROR
            }
            else -> {
                _playbackStatus.value = PlaybackStatus.IDLE
                if (!controller.playWhenReady) {
                    _currentPlayingChannel.value = null
                }
            }
        }
        remoteControlManager.broadcastHostSync()
    }

    private fun updatePlayingChannelFromItem(mediaItem: MediaItem?) {
        if (isControllingRemote) return
        if (mediaItem == null) {
            _currentPlayingChannel.value = null
            return
        }
        val mediaId = mediaItem.mediaId
        viewModelScope.launch {
            val all = channelRepository.getChannelsOnce()
            val channel = all.firstOrNull { it.id == mediaId }
            if (isControllingRemote) return@launch
            _currentPlayingChannel.value = channel
            if (channel != null) refreshDynamicAccent(channel)
        }
    }

    private fun isPlayingOrBuffering(channel: Channel): Boolean =
        _currentPlayingChannel.value?.id == channel.id &&
            (_playbackStatus.value == PlaybackStatus.PLAYING || _playbackStatus.value == PlaybackStatus.BUFFERING)

    fun playChannel(channel: Channel) {
        // Tapping the station that is already on stops it, whether it plays here or on the host.
        if (isPlayingOrBuffering(channel)) {
            stopPlayback()
            return
        }

        if (isControllingRemote) {
            remoteControlManager.sendRemotePlay(channel.id)
            return
        }

        val controller = mediaController ?: return

        _currentPlayingChannel.value = channel
        _playbackStatus.value = PlaybackStatus.BUFFERING
        refreshDynamicAccent(channel)

        val metadata = MediaMetadata.Builder()
            .setTitle(channel.name)
            .setDisplayTitle(channel.name)
            .setIsPlayable(true)
            .apply {
                if (!channel.logo.isNullOrBlank()) {
                    setArtworkUri(Uri.parse(channel.logo))
                }
            }
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId(channel.id)
            .setUri(Uri.parse(channel.url))
            .setMediaMetadata(metadata)
            .build()

        controller.setMediaItem(mediaItem)
        controller.prepare()
        controller.play()
    }

    fun stopPlayback() {
        if (isControllingRemote) {
            remoteControlManager.sendRemoteStop()
            return
        }
        mediaController?.stop()
        mediaController?.clearMediaItems()
        _playbackStatus.value = PlaybackStatus.IDLE
        _currentPlayingChannel.value = null
        remoteControlManager.broadcastHostSync()
    }

    fun setVolume(vol: Float) {
        val clamped = vol.coerceIn(0.0f, 1.0f)
        if (isControllingRemote) {
            _volume.value = clamped
            remoteControlManager.sendRemoteVolume(clamped)
            return
        }
        _volume.value = clamped
        mediaController?.volume = clamped
        remoteControlManager.broadcastHostSync()
    }

    // Remote Control delegations
    fun startRemoteHosting() = remoteControlManager.startHosting()
    fun refreshRemoteHostCode() = remoteControlManager.refreshHostCode()
    fun connectRemoteToHost(code: String) {
        // From here the audio comes from the other phone and the mini player mirrors it, so a
        // stream left playing on this phone would have nothing on screen to stop it.
        stopPlayback()
        remoteControlManager.connectToHost(code)
    }
    fun disconnectRemote() = remoteControlManager.disconnect()
    fun stopAndForgetRemote() = remoteControlManager.stopAndForget()
    fun stopRemoteControl() = remoteControlManager.stopAndForget()
    fun onAppResumed() {
        remoteControlManager.onAppResumed()
        updatePlayerState()
    }
    fun sendRemotePlay(channelId: String) = remoteControlManager.sendRemotePlay(channelId)
    fun sendRemoteStop() = remoteControlManager.sendRemoteStop()
    fun sendRemoteVolume(vol: Float) = remoteControlManager.sendRemoteVolume(vol)

    fun toggleBookmark(channelId: String) {
        viewModelScope.launch {
            channelRepository.toggleBookmark(channelId)
            remoteControlManager.broadcastHostSync()
        }
    }

    fun setThemeAccent(accent: ThemeAccent) {
        viewModelScope.launch {
            settingsRepository.setThemeAccent(accent)
        }
    }

    fun startSleepTimer(minutes: Int) {
        SleepTimerManager.startTimer(minutes) {
            stopPlayback()
        }
    }

    fun cancelSleepTimer() {
        SleepTimerManager.cancelTimer()
    }

    fun scheduleAlarm(hour: Int, minute: Int, channelId: String, vibrate: Boolean) {
        viewModelScope.launch {
            alarmScheduler.scheduleAlarm(hour, minute, channelId, vibrate)
        }
    }

    fun cancelAlarm() {
        viewModelScope.launch {
            alarmScheduler.cancelAlarm()
        }
    }

    fun addCustomChannel(name: String, url: String, logo: String?) {
        viewModelScope.launch {
            channelRepository.addCustomChannel(name, url, logo)
            remoteControlManager.broadcastHostSync()
        }
    }

    fun updateChannel(id: String, name: String, url: String, logo: String?) {
        viewModelScope.launch {
            channelRepository.updateChannel(id, name, url, logo)
            remoteControlManager.broadcastHostSync()
        }
    }

    fun deleteChannel(id: String) {
        viewModelScope.launch {
            if (_currentPlayingChannel.value?.id == id) {
                stopPlayback()
            }
            channelRepository.deleteChannel(id)
            remoteControlManager.broadcastHostSync()
        }
    }

    fun moveChannel(fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            channelRepository.moveChannel(fromIndex, toIndex)
            remoteControlManager.broadcastHostSync()
        }
    }

    fun reorderChannels(channels: List<Channel>) {
        viewModelScope.launch {
            channelRepository.reorderChannels(channels)
            remoteControlManager.broadcastHostSync()
        }
    }

    fun restoreDefaults() {
        viewModelScope.launch {
            stopPlayback()
            channelRepository.restoreDefaults()
            remoteControlManager.broadcastHostSync()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun setChannelLayout(layout: ChannelLayout) {
        viewModelScope.launch { settingsRepository.setChannelLayout(layout) }
    }

    fun setGridColumns(columns: Int) {
        viewModelScope.launch { settingsRepository.setGridColumns(columns) }
    }

    fun setLastTabIndex(index: Int) {
        viewModelScope.launch { settingsRepository.setLastTabIndex(index) }
    }

    fun setStreamQuality(quality: StreamQuality) {
        viewModelScope.launch { settingsRepository.setStreamQuality(quality) }
    }

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoReconnect(enabled) }
    }

    fun setPauseOnUnplug(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setPauseOnUnplug(enabled) }
    }

    fun setDuckOnNotification(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDuckOnNotification(enabled) }
    }

    fun setAutoBrowseOrder(order: AutoBrowseOrder) {
        viewModelScope.launch { settingsRepository.setAutoBrowseOrder(order) }
    }

    fun setCheckForUpdates(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setCheckForUpdates(enabled) }
    }

    fun markUpdateChecked() {
        viewModelScope.launch {
            settingsRepository.setLastUpdateCheckTime(System.currentTimeMillis())
        }
    }

    fun resetPlayStats() {
        viewModelScope.launch { playHistoryRepository.reset() }
    }

    override fun onCleared() {
        super.onCleared()
        remoteControlManager.stopAll()
        controllerFuture?.let { MediaController.releaseFuture(it) }
    }
}
