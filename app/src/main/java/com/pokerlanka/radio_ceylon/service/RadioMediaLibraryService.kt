package com.pokerlanka.radio_ceylon.service

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.pokerlanka.radio_ceylon.MainActivity
import com.pokerlanka.radio_ceylon.data.model.Channel
import com.pokerlanka.radio_ceylon.data.repository.AutoBrowseOrder
import com.pokerlanka.radio_ceylon.data.repository.ChannelRepository
import com.pokerlanka.radio_ceylon.data.repository.PlayHistoryRepository
import com.pokerlanka.radio_ceylon.data.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

import android.content.Context
import android.os.Bundle
import androidx.media3.common.ForwardingPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider

@OptIn(UnstableApi::class)
class RadioMediaLibraryService : MediaLibraryService() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /**
     * Separate from [serviceScope] on purpose: the final listening session is flushed from
     * onDestroy, which is exactly when serviceScope is being cancelled.
     */
    private val statsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private lateinit var channelRepository: ChannelRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var playHistoryRepository: PlayHistoryRepository

    private var mediaLibrarySession: MediaLibrarySession? = null
    private lateinit var player: Player

    /** Snapshot of the audio preferences, read once when the player is built. */
    private var autoReconnectEnabled: Boolean = true

    // Listening-session bookkeeping. Recorded here rather than in the ViewModel because playback
    // outlives the Activity — a session started from Android Auto still has to count.
    private var statsChannelId: String? = null
    private var statsStartedAt: Long = 0L

    private var reconnectAttempt: Int = 0

    /** Last station that played, so Next/Previous still work after Stop has cleared the player. */
    private var lastStationId: String? = null

    companion object {
        const val ROOT_ID = "[root]"
        const val FAVORITES_ID = "[favorites]"
        const val ALL_CHANNELS_ID = "[all_channels]"

        const val ACTION_PLAY_CHANNEL = "com.pokerlanka.radio_ceylon.ACTION_PLAY_CHANNEL"
        const val EXTRA_CHANNEL_ID = "channel_id"

        /** Live streams have no tracks to skip, so Next/Previous move between stations instead. */
        private val STATION_SKIP_COMMANDS = intArrayOf(
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        )
    }

    override fun onCreate() {
        super.onCreate()
        channelRepository = ChannelRepository(applicationContext)
        settingsRepository = SettingsRepository(applicationContext)
        playHistoryRepository = PlayHistoryRepository(applicationContext)

        // The player is built exactly once, and LoadControl is fixed at build time, so the audio
        // preferences have to be read up front. The Audio screen says as much.
        val quality = runBlocking { settingsRepository.streamQualityFlow.first() }
        val pauseOnUnplug = runBlocking { settingsRepository.pauseOnUnplugFlow.first() }
        val duckOnNotification = runBlocking { settingsRepository.duckOnNotificationFlow.first() }
        autoReconnectEnabled = runBlocking { settingsRepository.autoReconnectFlow.first() }

        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        val httpDataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent("RadioCeylon/2.0 (Linux; Android)")

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                quality.minBufferMs,
                quality.maxBufferMs,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .build()

        val basePlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpDataSourceFactory))
            .setAudioAttributes(audioAttributes, duckOnNotification)
            .setHandleAudioBecomingNoisy(pauseOnUnplug)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setLoadControl(loadControl)
            .build()

        // Only meaningful for stations that publish multiple variants (HLS); a no-op on the
        // fixed-bitrate ICY streams most of these are.
        quality.maxAudioBitrate?.let { cap ->
            basePlayer.trackSelectionParameters = basePlayer.trackSelectionParameters
                .buildUpon()
                .setMaxAudioBitrate(cap)
                .build()
        }

        basePlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                handlePlayerError(error)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    reconnectAttempt = 0
                    beginStatsSession(basePlayer.currentMediaItem?.mediaId)
                } else {
                    endStatsSession()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                mediaItem?.mediaId?.takeIf { it.isNotBlank() }?.let { lastStationId = it }
                endStatsSession()
                if (basePlayer.isPlaying) beginStatsSession(mediaItem?.mediaId)
            }
        })

        player = object : ForwardingPlayer(basePlayer) {
            override fun pause() {
                // Live radio cannot be paused; stop and clear stream
                stop()
                clearMediaItems()
            }

            // Next/Previous (notification, steering wheel buttons, car launchers) switch stations.
            override fun getAvailableCommands(): Player.Commands =
                super.getAvailableCommands().buildUpon().addAll(*STATION_SKIP_COMMANDS).build()

            override fun isCommandAvailable(command: Int): Boolean =
                command in STATION_SKIP_COMMANDS || super.isCommandAvailable(command)

            override fun hasNextMediaItem(): Boolean = true

            override fun hasPreviousMediaItem(): Boolean = true

            override fun seekToNext() = switchStation(1)

            override fun seekToNextMediaItem() = switchStation(1)

            override fun seekToPrevious() = switchStation(-1)

            override fun seekToPreviousMediaItem() = switchStation(-1)
        }

        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(sessionActivityPendingIntent)
            .build()

        setMediaNotificationProvider(RadioMediaNotificationProvider(this))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_PLAY_CHANNEL) {
            val channelId = intent.getStringExtra(EXTRA_CHANNEL_ID)
            if (!channelId.isNullOrBlank()) {
                playChannelById(channelId)
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Live streams drop for all sorts of transient reasons — a tunnel, a Wi-Fi handover, the
     * station's own server hiccuping. Back off and try again a few times before giving up.
     */
    private fun handlePlayerError(error: PlaybackException) {
        if (!autoReconnectEnabled) return

        val isNetworkError = error.errorCode in
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED..PlaybackException.ERROR_CODE_IO_NO_PERMISSION
        if (!isNetworkError) return

        if (reconnectAttempt >= 3) {
            reconnectAttempt = 0
            return
        }

        val delayMs = 2_000L shl reconnectAttempt // 2s, 4s, 8s
        reconnectAttempt++

        serviceScope.launch {
            delay(delayMs)
            if (player.mediaItemCount > 0) {
                player.prepare()
                player.play()
            }
        }
    }

    private fun beginStatsSession(channelId: String?) {
        if (channelId.isNullOrBlank()) return
        if (statsChannelId == channelId) return
        statsChannelId = channelId
        statsStartedAt = System.currentTimeMillis()
    }

    private fun endStatsSession() {
        val channelId = statsChannelId ?: return
        val startedAt = statsStartedAt
        statsChannelId = null
        statsStartedAt = 0L
        if (startedAt <= 0L) return

        val endedAt = System.currentTimeMillis()
        statsScope.launch {
            withContext(NonCancellable) {
                runCatching {
                    playHistoryRepository.recordSession(channelId, endedAt - startedAt, endedAt)
                }
            }
        }
    }

    private fun playChannelById(channelId: String) {
        serviceScope.launch {
            val channels = channelRepository.getChannelsOnce()
            val target = channels.firstOrNull { it.id == channelId } ?: channels.firstOrNull()
            if (target != null) {
                val mediaItem = createMediaItem(target)
                player.setMediaItem(mediaItem)
                player.prepare()
                player.play()
            }
        }
    }

    /** Plays the station [step] places away from the current one in the user's station order, wrapping around. */
    private fun switchStation(step: Int) {
        serviceScope.launch {
            val channels = channelRepository.getChannelsOnce()
            if (channels.isEmpty()) return@launch
            val currentId = player.currentMediaItem?.mediaId ?: lastStationId
            val index = channels.indexOfFirst { it.id == currentId }
            val target = when {
                index >= 0 -> Math.floorMod(index + step, channels.size)
                step > 0 -> 0
                else -> channels.lastIndex
            }
            player.setMediaItem(createMediaItem(channels[target]))
            player.prepare()
            player.play()
        }
    }

    private fun createMediaItem(channel: Channel): MediaItem {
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

        return MediaItem.Builder()
            .setMediaId(channel.id)
            .setUri(Uri.parse(channel.url))
            .setMediaMetadata(metadata)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onDestroy() {
        endStatsSession()
        serviceScope.cancel()
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    private fun browsableCategory(id: String, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val rootItem = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("Radio Ceylon")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(rootItem, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            return when (parentId) {
                ROOT_ID -> {
                    val settable = com.google.common.util.concurrent.SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
                    serviceScope.launch {
                        val favoritesCategory = browsableCategory(FAVORITES_ID, "Favorites")
                        val allChannelsCategory = browsableCategory(ALL_CHANNELS_ID, "All Stations")

                        val order = settingsRepository.autoBrowseOrderFlow.first()
                        val ordered = if (order == AutoBrowseOrder.ALL_FIRST) {
                            ImmutableList.of(allChannelsCategory, favoritesCategory)
                        } else {
                            ImmutableList.of(favoritesCategory, allChannelsCategory)
                        }
                        settable.set(LibraryResult.ofItemList(ordered, params))
                    }
                    settable
                }
                FAVORITES_ID -> {
                    val settable = com.google.common.util.concurrent.SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
                    serviceScope.launch {
                        val favorites = channelRepository.channelsFlow.first().filter { it.isBookmarked }
                        // Previously this quietly listed every station when nothing was bookmarked,
                        // which made the two categories look identical in the car.
                        val items = if (favorites.isEmpty()) {
                            ImmutableList.of(
                                MediaItem.Builder()
                                    .setMediaId("[favorites_empty]")
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle("No favourites yet")
                                            .setSubtitle("Bookmark stations in the app")
                                            .setIsBrowsable(false)
                                            .setIsPlayable(false)
                                            .build()
                                    )
                                    .build()
                            )
                        } else {
                            ImmutableList.copyOf(favorites.map { createMediaItem(it) })
                        }
                        settable.set(LibraryResult.ofItemList(items, params))
                    }
                    settable
                }
                ALL_CHANNELS_ID -> {
                    val settable = com.google.common.util.concurrent.SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
                    serviceScope.launch {
                        val channels = channelRepository.channelsFlow.first()
                        val items = channels.map { createMediaItem(it) }
                        settable.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
                    }
                    settable
                }
                else -> {
                    Futures.immediateFuture(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
                }
            }
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val settable = com.google.common.util.concurrent.SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch {
                val channels = channelRepository.getChannelsOnce()
                val channel = channels.firstOrNull { it.id == mediaId }
                if (channel != null) {
                    settable.set(LibraryResult.ofItem(createMediaItem(channel), null))
                } else {
                    settable.set(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
                }
            }
            return settable
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val settable = com.google.common.util.concurrent.SettableFuture.create<MutableList<MediaItem>>()
            serviceScope.launch {
                val channels = channelRepository.getChannelsOnce()
                val resolvedItems = mediaItems.map { reqItem ->
                    val matchedChannel = channels.firstOrNull { it.id == reqItem.mediaId }
                    if (matchedChannel != null) {
                        createMediaItem(matchedChannel)
                    } else {
                        reqItem
                    }
                }.toMutableList()
                settable.set(resolvedItems)
            }
            return settable
        }

        override fun onPlayerCommandRequest(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            playerCommand: Int
        ): Int {
            if (playerCommand == Player.COMMAND_STOP) {
                player.stop()
                player.clearMediaItems()
                return SessionResult.RESULT_SUCCESS
            }
            return super.onPlayerCommandRequest(session, controller, playerCommand)
        }
    }

    private inner class RadioMediaNotificationProvider(context: Context) :
        DefaultMediaNotificationProvider(context) {

        override fun getMediaButtons(
            session: MediaSession,
            playerCommands: Player.Commands,
            customLayout: ImmutableList<CommandButton>,
            showPauseButton: Boolean
        ): ImmutableList<CommandButton> {
            val builder = ImmutableList.builder<CommandButton>()
            // Compact view order: previous (0), play/stop (1), next (2).
            val extras = Bundle().apply {
                putInt(COMMAND_KEY_COMPACT_VIEW_INDEX, 1)
            }

            val previousButton = CommandButton.Builder(CommandButton.ICON_PREVIOUS)
                .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS)
                .setIconResId(androidx.media3.session.R.drawable.media3_icon_previous)
                .setDisplayName("Previous station")
                .setExtras(Bundle().apply { putInt(COMMAND_KEY_COMPACT_VIEW_INDEX, 0) })
                .build()
            builder.add(previousButton)

            if (showPauseButton) {
                // Live radio: display STOP instead of PAUSE
                val stopButton = CommandButton.Builder(CommandButton.ICON_STOP)
                    .setPlayerCommand(Player.COMMAND_STOP)
                    .setIconResId(androidx.media3.session.R.drawable.media3_icon_stop)
                    .setDisplayName("Stop")
                    .setExtras(extras)
                    .build()
                builder.add(stopButton)
            } else {
                val playButton = CommandButton.Builder(CommandButton.ICON_PLAY)
                    .setPlayerCommand(Player.COMMAND_PLAY_PAUSE)
                    .setIconResId(androidx.media3.session.R.drawable.media3_icon_play)
                    .setDisplayName("Play")
                    .setExtras(extras)
                    .build()
                builder.add(playButton)
            }

            val nextButton = CommandButton.Builder(CommandButton.ICON_NEXT)
                .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT)
                .setIconResId(androidx.media3.session.R.drawable.media3_icon_next)
                .setDisplayName("Next station")
                .setExtras(Bundle().apply { putInt(COMMAND_KEY_COMPACT_VIEW_INDEX, 2) })
                .build()
            builder.add(nextButton)
            return builder.build()
        }
    }
}
