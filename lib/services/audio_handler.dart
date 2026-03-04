import 'dart:async';
import 'package:audio_service/audio_service.dart';
import 'package:just_audio/just_audio.dart';
import 'package:audio_session/audio_session.dart';
import 'package:alarm/alarm.dart';
import 'package:flutter/foundation.dart';

class MyAudioHandler extends BaseAudioHandler with SeekHandler {
  final AudioPlayer _player = AudioPlayer();

  // Tracks whether a playStream is in progress.
  // If a new request comes in while one is active, the old one is cancelled.
  int _playRequestId = 0;

  // Subscription for the error-logging listener added in init().
  StreamSubscription<PlaybackEvent>? _errorListenerSub;

  MyAudioHandler() {
    _player.playbackEventStream.map(_transformEvent).pipe(playbackState);
  }

  Future<void> init() async {
    final session = await AudioSession.instance;
    await session.configure(const AudioSessionConfiguration.music());

    _errorListenerSub = _player.playbackEventStream.listen(
      (event) {},
      onError: (Object e, StackTrace stackTrace) {
        debugPrint('A stream error occurred: $e');
      },
    );
  }

  /// Cancel subscriptions and release the player. Call this when the app
  /// is shutting down or the handler is no longer needed.
  Future<void> disposeHandler() async {
    await _errorListenerSub?.cancel();
    _errorListenerSub = null;
    await _player.dispose();
  }

  PlaybackState _transformEvent(PlaybackEvent event) {
    return PlaybackState(
      controls: [if (_player.playing) MediaControl.stop else MediaControl.play],
      systemActions: const {MediaAction.seek},
      androidCompactActionIndices: const [0],
      processingState: const {
        ProcessingState.idle: AudioProcessingState.idle,
        ProcessingState.loading: AudioProcessingState.loading,
        ProcessingState.buffering: AudioProcessingState.buffering,
        ProcessingState.ready: AudioProcessingState.ready,
        ProcessingState.completed: AudioProcessingState.completed,
      }[_player.processingState]!,
      playing: _player.playing,
      updatePosition: _player.position,
      bufferedPosition: _player.bufferedPosition,
      speed: _player.speed,
      queueIndex: event.currentIndex,
    );
  }

  @override
  Future<void> play() => _player.play();

  @override
  Future<void> pause() => _player.pause();

  @override
  Future<void> stop() async {
    // Invalidate any in-progress play request
    _playRequestId++;
    try {
      await _player.stop();
    } catch (_) {}
    // Stop any ringing alarms too
    try {
      final alarms = await Alarm.getAlarms();
      if (alarms.isNotEmpty) {
        await Alarm.stopAll();
      }
    } catch (_) {}
  }

  Future<void> playStream(String url, MediaItem item) async {
    // Each call gets a unique ID. If a newer call comes in while we await,
    // we bail out early and let the newer call take over.
    final myId = ++_playRequestId;

    mediaItem.add(item);

    try {
      // Stop current playback first, safely
      try {
        await _player.stop();
      } catch (_) {}

      // Check if we've been superseded by a newer call
      if (myId != _playRequestId) return;

      await _player.setUrl(url);

      // Check again after the potentially slow setUrl
      if (myId != _playRequestId) return;

      await _player.play();
    } catch (e) {
      // Only log errors for the active request
      if (myId == _playRequestId) {
        debugPrint('Error loading audio source: $e');
      }
    }
  }

  Future<void> setVolume(double volume) async {
    await _player.setVolume(volume);
  }

  AudioPlayer get player => _player;
}

// Global instance to be initialized in main
late MyAudioHandler audioHandler;
