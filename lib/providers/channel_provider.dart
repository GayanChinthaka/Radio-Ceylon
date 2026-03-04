import 'dart:convert';
import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';
import '../models/channel.dart';
import '../services/audio_handler.dart';
import 'package:just_audio/just_audio.dart';
import 'package:audio_service/audio_service.dart';
import 'package:uuid/uuid.dart';
import 'package:alarm/alarm.dart';

class ChannelProvider with ChangeNotifier {
  List<Channel> _channels = [];
  Channel? _currentChannel;
  bool _isInitialized = false;
  bool _isHandlingAlarm = false;
  DateTime? _lastChannelSwitchTime;

  static const String allChannelsKey = 'all_channels';
  static const String bookmarksKey = 'bookmarked_channel_ids';

  // Backwards compatibility for the custom channels key, will be migrated
  static const String customChannelsKey = 'custom_channels';

  List<Channel> get channels => _channels;
  List<Channel> get bookmarkedChannels =>
      _channels.where((c) => c.isBookmarked).toList();
  Channel? get currentChannel => _currentChannel;

  bool get isPlaying => audioHandler.player.playing;
  Stream<PlayerState> get playerStateStream =>
      audioHandler.player.playerStateStream;
  Stream<double> get volumeStream => audioHandler.player.volumeStream;

  Future<void> init() async {
    if (_isInitialized) return;
    _isInitialized = true;

    await audioHandler.init();
    await _loadChannels();
    // Listen for playback state changes from the system/notification
    audioHandler.playbackState.listen((state) {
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
    });

    // Listen for alarms
    // We add a small delay to avoid "stale" events that sometimes fire on cold start
    final initTime = DateTime.now();
    Alarm.ringing.listen((settings) async {
      if (_isHandlingAlarm) return;

      // Ignore if event arrives instantly on boot (usually stale)
      if (DateTime.now().difference(initTime).inSeconds < 2) {
        print("Ignoring stale alarm trigger on startup.");
        return;
      }

      _isHandlingAlarm = true;

      print("Alarm ringing! Starting radio...");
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

  Future<void> _loadChannels() async {
    final prefs = await SharedPreferences.getInstance();

    final allChannelsJson = prefs.getStringList(allChannelsKey);

    if (allChannelsJson != null && allChannelsJson.isNotEmpty) {
      // Load saved channels
      List<Channel> loadedChannels = [];
      for (var jsonStr in allChannelsJson) {
        try {
          loadedChannels.add(Channel.fromJson(jsonDecode(jsonStr)));
        } catch (e) {
          print("Error loading channel: $e");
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
        } catch (e) {}
      }
      await _saveChannels();
    }

    // Load bookmarks (We keep this separate for easier toggling without saving the whole list every time)
    final bookmarkedIds = prefs.getStringList(bookmarksKey) ?? [];
    for (var channel in _channels) {
      if (bookmarkedIds.contains(channel.id)) {
        channel.isBookmarked = true;
      }
    }

    notifyListeners();
  }

  Future<void> _saveChannels() async {
    final prefs = await SharedPreferences.getInstance();
    final jsonList = _channels.map((c) => jsonEncode(c.toJson())).toList();
    await prefs.setStringList(allChannelsKey, jsonList);
  }

  Future<void> _saveBookmarks() async {
    final prefs = await SharedPreferences.getInstance();
    final bookmarkedIds = _channels
        .where((c) => c.isBookmarked)
        .map((c) => c.id)
        .toList();
    await prefs.setStringList(bookmarksKey, bookmarkedIds);
  }

  void toggleBookmark(String channelId) {
    final index = _channels.indexWhere((c) => c.id == channelId);
    if (index != -1) {
      _channels[index].isBookmarked = !_channels[index].isBookmarked;
      _saveBookmarks();
      notifyListeners();
    }
  }

  void addChannel(String name, String url, String? logoUrl) {
    var uuid = Uuid();
    final newChannel = Channel(
      id: uuid.v4(),
      name: name,
      url: url,
      logo: logoUrl,
      isCustom: true,
    );
    _channels.add(newChannel);
    _saveChannels();
    notifyListeners();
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
      _saveChannels();
      notifyListeners();
    }
  }

  void removeChannel(String channelId) {
    _channels.removeWhere((c) => c.id == channelId);
    if (_currentChannel?.id == channelId) {
      stop();
    }
    _saveChannels();
    notifyListeners();
  }

  Future<void> restoreDefaults() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.remove(allChannelsKey);
    await stop();
    await _loadChannels(); // This will reload the initial data
  }

  Future<void> playChannel(Channel channel) async {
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

      final mediaItem = MediaItem(
        id: channel.id,
        title: channel.name,
        artist: 'Radio Ceylon',
        artUri: channel.logo != null ? Uri.parse(channel.logo!) : null,
      );
      await audioHandler.playStream(channel.url, mediaItem);
    } catch (e) {
      print("Error in playChannel: $e");
    }
  }

  Future<void> stop() async {
    await audioHandler.stop();
    _currentChannel = null;
    notifyListeners();
  }

  Future<void> setVolume(double volume) async {
    await audioHandler.setVolume(volume);
  }
}
