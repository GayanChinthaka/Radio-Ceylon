import 'dart:async';
import 'dart:convert';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';
import '../models/channel.dart';
import '../services/audio_handler.dart';
import 'package:just_audio/just_audio.dart';
import 'package:audio_service/audio_service.dart';
import 'package:uuid/uuid.dart';
import 'package:alarm/alarm.dart';
import 'remote_control_provider.dart';

class ChannelProvider with ChangeNotifier {
  List<Channel> _channels = [];
  List<Channel> _bookmarkedChannels = [];
  Channel? _currentChannel;
  bool _isInitialized = false;
  bool _isHandlingAlarm = false;
  DateTime? _lastChannelSwitchTime;

  // Cached SharedPreferences instance – initialised once in init()
  SharedPreferences? _prefs;

  // Set via attachRemoteControl() once both providers exist (see main.dart).
  RemoteControlProvider? _remote;

  // Reusable UUID generator
  static const _uuid = Uuid();

  // Subscriptions – cancelled in dispose()
  StreamSubscription? _playbackSub;
  StreamSubscription? _alarmSub;

  static const String allChannelsKey = 'all_channels';
  static const String bookmarksKey = 'bookmarked_channel_ids';

  // Backwards compatibility for the custom channels key, will be migrated
  static const String customChannelsKey = 'custom_channels';

  /// True while this device is paired as a controller and actively
  /// mirroring another device's playback instead of playing locally.
  bool get isRemoteControlling =>
      _remote != null &&
      _remote!.role == RemoteRole.controller &&
      _remote!.isPeerConnected;

  List<Channel> get channels =>
      isRemoteControlling ? _remote!.remoteChannels : _channels;

  /// Pre-computed list – rebuilt only when bookmarks change.
  List<Channel> get bookmarkedChannels => isRemoteControlling
      ? _remote!.remoteChannels.where((c) => c.isBookmarked).toList()
      : _bookmarkedChannels;

  Channel? get currentChannel =>
      isRemoteControlling ? _remote!.remoteCurrentChannel : _currentChannel;

  bool get isPlaying =>
      isRemoteControlling ? _remote!.remoteIsPlaying : audioHandler.player.playing;
  Stream<PlayerState> get playerStateStream => isRemoteControlling
      ? _remote!.remotePlayerStateStream
      : audioHandler.player.playerStateStream;
  Stream<double> get volumeStream => isRemoteControlling
      ? _remote!.remoteVolumeStream
      : audioHandler.player.volumeStream;

  /// Wires this provider to remote-control state. Called once from main.dart
  /// after both providers are constructed.
  void attachRemoteControl(RemoteControlProvider remote) {
    _remote = remote;
    remote.onHostCommand = _handleRemoteCommand;
    remote.onHostPeerConnected = _maybeBroadcastSync;
    remote.addListener(notifyListeners);
  }

  void _handleRemoteCommand(Map<String, dynamic> cmd) {
    switch (cmd['action']) {
      case 'play':
        final channelId = cmd['channelId'] as String?;
        Channel? channel;
        for (final c in _channels) {
          if (c.id == channelId) {
            channel = c;
            break;
          }
        }
        if (channel != null) playChannel(channel);
        break;
      case 'stop':
        stop();
        break;
      case 'setVolume':
        final value = (cmd['value'] as num?)?.toDouble();
        if (value != null) setVolume(value);
        break;
    }
  }

  /// Pushes a full state snapshot to a connected controller. No-ops unless
  /// this device is hosting with a controller actually attached.
  void _maybeBroadcastSync() {
    final remote = _remote;
    if (remote == null || remote.role != RemoteRole.host) return;
    remote.broadcastSync({
      'channels': _channels.map((c) => c.toJson()).toList(),
      'currentChannelId': _currentChannel?.id,
      'isPlaying': audioHandler.player.playing,
      'processingState': audioHandler.player.processingState.name,
      'volume': audioHandler.player.volume,
    });
  }

  Future<void> init() async {
    if (_isInitialized) return;
    _isInitialized = true;

    _prefs = await SharedPreferences.getInstance();

    await audioHandler.init();
    await _loadChannels();

    // Listen for playback state changes from the system/notification
    _playbackSub = audioHandler.playbackState.listen((state) {
      // If stopped from notification/system (not playing and idle)
      if (!state.playing &&
          state.processingState == AudioProcessingState.idle) {
        // Only clear the channel if this is a genuine external stop,
        // not an internal stop that happens during a channel switch.
        // We detect a switch by checking if a switch was initiated recently.
        final recentSwitch =
            _lastChannelSwitchTime != null &&
            DateTime.now().difference(_lastChannelSwitchTime!).inMilliseconds <
                3000;
        if (_currentChannel != null && !recentSwitch) {
          _currentChannel = null;
          notifyListeners();
        }
      }
      _maybeBroadcastSync();
    });

    // Listen for alarms.
    // We add a small delay to avoid "stale" events that sometimes fire on cold start.
    final initTime = DateTime.now();
    _alarmSub = Alarm.ringing.listen((settings) async {
      if (_isHandlingAlarm) return;

      // Ignore if event arrives instantly on boot (usually stale)
      if (DateTime.now().difference(initTime).inSeconds < 2) {
        debugPrint('Ignoring stale alarm trigger on startup.');
        return;
      }

      _isHandlingAlarm = true;

      debugPrint('Alarm ringing! Starting radio...');
      // Stop all alarms immediately
      await Alarm.stopAll();

      // Wait a moment for the alarm to actually stop before starting radio
      await Future.delayed(const Duration(milliseconds: 1000));

      if (_channels.isNotEmpty) {
        final target = _currentChannel ?? _channels.first;
        await playChannel(target);
      }

      // Reset handling flag after a delay to prevent immediate re-triggering
      Future.delayed(const Duration(seconds: 10), () {
        _isHandlingAlarm = false;
      });
    });
  }

  @override
  void dispose() {
    _playbackSub?.cancel();
    _alarmSub?.cancel();
    audioHandler.disposeHandler();
    super.dispose();
  }

  Future<void> _loadChannels() async {
    final prefs = _prefs!;

    final allChannelsJson = prefs.getStringList(allChannelsKey);

    if (allChannelsJson != null && allChannelsJson.isNotEmpty) {
      // Load saved channels
      final List<Channel> loadedChannels = [];
      for (var jsonStr in allChannelsJson) {
        try {
          loadedChannels.add(Channel.fromJson(jsonDecode(jsonStr)));
        } catch (e) {
          debugPrint('Error loading channel: $e');
        }
      }
      _channels = loadedChannels;
    } else {
      // First time launch or reset: Load default channels
      _channels = List.from(initialChannels);

      // Handle legacy migration if any (Phase 1 to Phase 2)
      final customChannelsJson = prefs.getStringList(customChannelsKey) ?? [];
      for (var jsonStr in customChannelsJson) {
        try {
          _channels.add(Channel.fromJson(jsonDecode(jsonStr)));
        } catch (e) {
          debugPrint('Skipping malformed legacy channel: $e');
        }
      }
      await _saveChannels();
    }

    // Load bookmarks (kept separate for easier toggling)
    final bookmarkedIds = prefs.getStringList(bookmarksKey) ?? [];
    for (var channel in _channels) {
      if (bookmarkedIds.contains(channel.id)) {
        channel.isBookmarked = true;
      }
    }

    _rebuildBookmarkCache();
    notifyListeners();
  }

  Future<void> _saveChannels() async {
    final jsonList = _channels.map((c) => jsonEncode(c.toJson())).toList();
    await _prefs!.setStringList(allChannelsKey, jsonList);
  }

  Future<void> _saveBookmarks() async {
    final bookmarkedIds = _bookmarkedChannels.map((c) => c.id).toList();
    await _prefs!.setStringList(bookmarksKey, bookmarkedIds);
  }

  void _rebuildBookmarkCache() {
    _bookmarkedChannels = _channels.where((c) => c.isBookmarked).toList();
  }

  void toggleBookmark(String channelId) {
    final index = _channels.indexWhere((c) => c.id == channelId);
    if (index != -1) {
      _channels[index].isBookmarked = !_channels[index].isBookmarked;
      _rebuildBookmarkCache();
      _saveBookmarks();
      notifyListeners();
      _maybeBroadcastSync();
    }
  }

  void addChannel(String name, String url, String? logoUrl) {
    final newChannel = Channel(
      id: _uuid.v4(),
      name: name,
      url: url,
      logo: logoUrl,
      isCustom: true,
    );
    _channels.add(newChannel);
    _rebuildBookmarkCache();
    _saveChannels();
    notifyListeners();
    _maybeBroadcastSync();
  }

  void editChannel(String id, String name, String url, String? logoUrl) {
    final index = _channels.indexWhere((c) => c.id == id);
    if (index != -1) {
      final oldChannel = _channels[index];
      _channels[index] = oldChannel.copyWith(
        name: name,
        url: url,
        logo: logoUrl,
      );
      _rebuildBookmarkCache();
      _saveChannels();
      notifyListeners();
      _maybeBroadcastSync();
    }
  }

  void removeChannel(String channelId) {
    _channels.removeWhere((c) => c.id == channelId);
    if (_currentChannel?.id == channelId) {
      stop();
    }
    _rebuildBookmarkCache();
    _saveChannels();
    notifyListeners();
    _maybeBroadcastSync();
  }

  Future<void> restoreDefaults() async {
    await _prefs!.remove(allChannelsKey);
    await stop();
    await _loadChannels(); // This will reload the initial data
    _maybeBroadcastSync();
  }

  Future<void> playChannel(Channel channel) async {
    if (isRemoteControlling) {
      if (currentChannel?.id == channel.id && isPlaying) {
        _remote!.sendStopCommand();
      } else {
        _remote!.sendPlayCommand(channel.id);
      }
      return;
    }
    try {
      if (_currentChannel?.id == channel.id && isPlaying) {
        // If clicking the currently playing channel, stop it
        await stop();
        return;
      }

      // Mark the time of this switch so the listener ignores interim idle states
      _lastChannelSwitchTime = DateTime.now();

      // Update UI immediately to the new channel
      _currentChannel = channel;
      notifyListeners();
      _maybeBroadcastSync();

      final mediaItem = MediaItem(
        id: channel.id,
        title: channel.name,
        artUri: channel.logo != null ? Uri.parse(channel.logo!) : null,
      );
      await audioHandler.playStream(channel.url, mediaItem);
      _maybeBroadcastSync();
    } catch (e) {
      debugPrint('Error in playChannel: $e');
    }
  }

  Future<void> stop() async {
    if (isRemoteControlling) {
      _remote!.sendStopCommand();
      return;
    }
    await audioHandler.stop();
    _currentChannel = null;
    notifyListeners();
    _maybeBroadcastSync();
  }

  Future<void> setVolume(double volume) async {
    if (isRemoteControlling) {
      _remote!.sendVolumeCommand(volume);
      return;
    }
    await audioHandler.setVolume(volume);
    _maybeBroadcastSync();
  }
}
