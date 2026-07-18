import 'dart:async';

import 'package:device_info_plus/device_info_plus.dart';
import 'package:flutter/foundation.dart';
import 'package:just_audio/just_audio.dart';

import '../models/channel.dart';
import '../services/remote_control_service.dart';

enum RemoteRole { none, host, controller }

/// Orchestrates LAN pairing on top of [RemoteControlService] and exposes
/// pairing/connection state to the UI. [ChannelProvider] attaches to this via
/// [onHostCommand] (host role: execute incoming commands) and [broadcastSync]
/// (host role: push local state out) and reads the `remote*` getters
/// (controller role: mirror the host's state).
class RemoteControlProvider with ChangeNotifier {
  final RemoteControlService _service = RemoteControlService();

  RemoteControlProvider() {
    _service.onCommand = (cmd) => onHostCommand?.call(cmd);
    _service.onPeerConnected = (peerName) {
      _peerDeviceName = peerName;
      notifyListeners();
      onHostPeerConnected?.call();
    };
    _service.onPeerDisconnected = () {
      _peerDeviceName = null;
      notifyListeners();
    };
    _service.onSync = _handleSync;
    _service.onUnpaired = _handleUnpaired;
  }

  RemoteRole _role = RemoteRole.none;
  RemoteRole get role => _role;

  String? get pairingCode => _service.currentCode;
  bool get isPeerConnected =>
      _role == RemoteRole.host ? _service.isPeerConnected : _service.isConnectedToHost;
  bool get isControllerConnected => _role == RemoteRole.controller && isPeerConnected;

  String? _peerDeviceName;
  String? get peerDeviceName => _peerDeviceName;

  bool _isBusy = false;
  bool get isBusy => _isBusy;

  String? _lastError;
  String? get lastError => _lastError;

  /// Registered by ChannelProvider to execute commands received while hosting.
  void Function(Map<String, dynamic> cmd)? onHostCommand;

  /// Registered by ChannelProvider to push an initial sync the moment a
  /// controller finishes authenticating (otherwise the controller sees an
  /// empty channel list until the host happens to change something).
  void Function()? onHostPeerConnected;

  // --- Controller-side mirrored state -------------------------------------
  List<Channel> _remoteChannels = [];
  List<Channel> get remoteChannels => _remoteChannels;

  String? _remoteCurrentChannelId;
  Channel? get remoteCurrentChannel {
    if (_remoteCurrentChannelId == null) return null;
    for (final c in _remoteChannels) {
      if (c.id == _remoteCurrentChannelId) return c;
    }
    return null;
  }

  bool _remoteIsPlaying = false;
  bool get remoteIsPlaying => _remoteIsPlaying;

  double _remoteVolume = 1.0;
  double get remoteVolume => _remoteVolume;

  final StreamController<PlayerState> _remotePlayerStateController =
      StreamController<PlayerState>.broadcast();
  Stream<PlayerState> get remotePlayerStateStream => _remotePlayerStateController.stream;

  final StreamController<double> _remoteVolumeController =
      StreamController<double>.broadcast();
  Stream<double> get remoteVolumeStream => _remoteVolumeController.stream;

  String? _localDeviceName;

  Future<String> _deviceName() async {
    if (_localDeviceName != null) return _localDeviceName!;
    try {
      final info = await DeviceInfoPlugin().androidInfo;
      _localDeviceName = info.model.isNotEmpty ? info.model : 'Android device';
    } catch (e) {
      debugPrint('Could not read device info: $e');
      _localDeviceName = 'Android device';
    }
    return _localDeviceName!;
  }

  // -------------------------------------------------------------------------
  // Host role
  // -------------------------------------------------------------------------

  Future<void> startHosting() async {
    _isBusy = true;
    _lastError = null;
    notifyListeners();
    try {
      final name = await _deviceName();
      await _service.startHosting(deviceName: name);
      _role = RemoteRole.host;
    } catch (e) {
      _lastError = 'Could not start hosting on this network: $e';
    } finally {
      _isBusy = false;
      notifyListeners();
    }
  }

  /// Kicks any connected controller and rotates the code. Used for both the
  /// explicit "Refresh Code" and "Unpair" actions on the host.
  void refreshCode() {
    _service.refreshCode();
    _peerDeviceName = null;
    notifyListeners();
  }

  Future<void> stopHosting() async {
    await _service.stopHosting();
    _role = RemoteRole.none;
    _peerDeviceName = null;
    notifyListeners();
  }

  /// Called by ChannelProvider after any local playback/channel-list change
  /// while hosting; no-ops unless a controller is actually connected.
  void broadcastSync(Map<String, dynamic> snapshot) {
    _service.sendSync(snapshot);
  }

  // -------------------------------------------------------------------------
  // Controller role
  // -------------------------------------------------------------------------

  Future<PairResult> connectWithCode(String code) async {
    _isBusy = true;
    _lastError = null;
    notifyListeners();
    try {
      final name = await _deviceName();
      final result = await _service.pairWithCode(code, deviceName: name);
      if (result.success) {
        _role = RemoteRole.controller;
        _peerDeviceName = result.peerDeviceName;
      } else {
        _lastError = _describeError(result.errorReason);
      }
      return result;
    } finally {
      _isBusy = false;
      notifyListeners();
    }
  }

  String _describeError(String? reason) {
    switch (reason) {
      case 'busy':
        return 'That device is already paired with another controller.';
      case 'invalid_code':
        return 'Incorrect or expired code.';
      case 'timeout':
        return 'No device found with that code on this network.';
      case 'connection_lost':
        return 'Connection lost.';
      default:
        return 'Could not connect. Please try again.';
    }
  }

  void _handleSync(Map<String, dynamic> msg) {
    final channelsJson =
        (msg['channels'] as List<dynamic>? ?? []).cast<Map<String, dynamic>>();
    _remoteChannels = channelsJson.map((j) => Channel.fromJson(j)).toList();
    _remoteCurrentChannelId = msg['currentChannelId'] as String?;
    _remoteIsPlaying = msg['isPlaying'] as bool? ?? false;
    _remoteVolume = (msg['volume'] as num?)?.toDouble() ?? 1.0;

    final processingState = _parseProcessingState(msg['processingState'] as String?);
    _remotePlayerStateController.add(PlayerState(_remoteIsPlaying, processingState));
    _remoteVolumeController.add(_remoteVolume);

    notifyListeners();
  }

  ProcessingState _parseProcessingState(String? value) {
    if (value == null) return ProcessingState.idle;
    try {
      return ProcessingState.values.byName(value);
    } catch (_) {
      return ProcessingState.idle;
    }
  }

  void _handleUnpaired(String reason) {
    _role = RemoteRole.none;
    _peerDeviceName = null;
    _remoteChannels = [];
    _remoteCurrentChannelId = null;
    _remoteIsPlaying = false;
    _lastError = switch (reason) {
      'code_refreshed' => 'The host refreshed its pairing code.',
      'host_stopped' => 'The host stopped remote control.',
      _ => 'Disconnected from the remote device.',
    };
    notifyListeners();
  }

  void sendPlayCommand(String channelId) {
    _service.sendCommand({'action': 'play', 'channelId': channelId});
  }

  void sendStopCommand() {
    _service.sendCommand({'action': 'stop'});
  }

  void sendVolumeCommand(double volume) {
    _service.sendCommand({'action': 'setVolume', 'value': volume});
  }

  Future<void> disconnectController() async {
    await _service.disconnectFromHost();
    _role = RemoteRole.none;
    _peerDeviceName = null;
    _remoteChannels = [];
    _remoteCurrentChannelId = null;
    _remoteIsPlaying = false;
    notifyListeners();
  }

  @override
  void dispose() {
    _remotePlayerStateController.close();
    _remoteVolumeController.close();
    _service.dispose();
    super.dispose();
  }
}
