import 'dart:async';
import 'dart:math';

import 'package:device_info_plus/device_info_plus.dart';
import 'package:flutter/foundation.dart';
import 'package:just_audio/just_audio.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../models/channel.dart';
import '../services/remote_control_service.dart';

enum RemoteRole { none, host, controller }

/// Orchestrates LAN pairing on top of [RemoteControlService] and exposes
/// pairing/connection state to the UI. [ChannelProvider] attaches to this via
/// [onHostCommand] (host role: execute incoming commands) and [broadcastSync]
/// (host role: push local state out) and reads the `remote*` getters
/// (controller role: mirror the host's state).
///
/// Pairing survives app restarts: once a controller pairs via the 6-digit
/// code, a long-lived trust token is minted and persisted on both sides
/// (see [restoreSession]), so future launches silently reconnect without
/// re-entering the code.
class RemoteControlProvider with ChangeNotifier {
  static const _kLastRole = 'remote_last_role';
  static const _kHostTrustedToken = 'remote_host_trusted_token';
  static const _kHostTrustedPeerName = 'remote_host_trusted_peer_name';
  static const _kControllerToken = 'remote_controller_token';
  static const _kControllerHostName = 'remote_controller_host_name';
  static const _kControllerHostAddress = 'remote_controller_host_address';

  /// Backoff for silent controller reconnects. The conditions that kill a LAN
  /// socket — Wi-Fi power save with the screen off, Doze freezing the host —
  /// clear up on their own within seconds to minutes, so we keep trying rather
  /// than making the user go find the Retry button.
  static const _reconnectBackoff = <Duration>[
    Duration(seconds: 2),
    Duration(seconds: 5),
    Duration(seconds: 10),
    Duration(seconds: 20),
    Duration(seconds: 30),
  ];

  final RemoteControlService _service = RemoteControlService();
  SharedPreferences? _prefsCache;

  Timer? _reconnectTimer;
  int _reconnectAttempt = 0;

  /// Set when the user (or the host) ended the pairing deliberately, so the
  /// backoff loop and the resume hook stay quiet until they ask again.
  bool _suppressAutoReconnect = false;

  Future<SharedPreferences> _getPrefs() async {
    return _prefsCache ??= await SharedPreferences.getInstance();
  }

  RemoteControlProvider() {
    _service.onCommand = (cmd) => onHostCommand?.call(cmd);
    _service.onPeerConnected = (peerName) {
      _peerDeviceName = peerName;
      notifyListeners();
      onHostPeerConnected?.call();
      _persistHostTrust(peerName);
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

  /// True once a controller has trusted-paired with this device (whether or
  /// not it's currently connected) — drives the host's "Forget Paired
  /// Device" affordance.
  bool get hasTrustedPeer => _service.trustedToken != null;

  /// Name of the trusted controller, even before it has reconnected this
  /// session — lets the host show "Waiting for X to reconnect…".
  String? _trustedPeerNameHint;
  String? get trustedPeerNameHint => _trustedPeerNameHint;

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

  /// True while silently retrying a saved pairing in the background (app
  /// launch, or a manual [retryReconnect]) — distinct from [isBusy], which
  /// covers the user-initiated manual pairing flow.
  bool _isAutoReconnecting = false;
  bool get isAutoReconnecting => _isAutoReconnecting;

  /// Name of a previously-paired host, set once a saved controller trust is
  /// found — even before/without a live connection — so the UI can show
  /// "Reconnecting to X…" instead of the plain choice screen.
  String? _savedControllerHostName;
  String? get savedHostNameHint => _savedControllerHostName;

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
  // Startup restore
  // -------------------------------------------------------------------------

  /// Reads persisted pairing state and silently resumes it: re-enables
  /// hosting (with the restored trust token) if this device was hosting
  /// last time, or attempts a background token-based reconnect if it was a
  /// connected controller. Safe to call once at app startup; no-ops if
  /// nothing was ever paired.
  Future<void> restoreSession() async {
    final prefs = await _getPrefs();
    final lastRole = prefs.getString(_kLastRole);

    if (lastRole == 'host') {
      await startHosting();
    } else if (lastRole == 'controller') {
      final token = prefs.getString(_kControllerToken);
      final hostName = prefs.getString(_kControllerHostName);
      if (token != null) {
        _savedControllerHostName = hostName;
        _suppressAutoReconnect = false;
        notifyListeners();
        await _attemptTokenReconnect(token);
        if (_role != RemoteRole.controller) _scheduleReconnect();
      }
    }
  }

  /// Manually retries a saved-but-not-currently-connected pairing. Returns
  /// true once connected; on failure [lastError] says why. Failing here just
  /// hands back to the automatic backoff loop.
  Future<bool> retryReconnect() async {
    final prefs = await _getPrefs();
    final token = prefs.getString(_kControllerToken);
    if (token == null) return false;
    _cancelReconnect();
    _suppressAutoReconnect = false;
    _reconnectAttempt = 0;
    await _attemptTokenReconnect(token, manual: true);
    final connected = _role == RemoteRole.controller;
    if (!connected) _scheduleReconnect();
    return connected;
  }

  /// Call when the app returns to the foreground. A socket that died while the
  /// screen was off can't be noticed until now, and the host is only reliably
  /// reachable once it's awake too, so this is the cheapest moment to get the
  /// pairing back without the user doing anything.
  void onAppResumed() {
    if (_role == RemoteRole.host || _suppressAutoReconnect) return;
    if (isPeerConnected) return;
    _cancelReconnect();
    _reconnectAttempt = 0;
    _scheduleReconnect(immediate: true);
  }

  void _scheduleReconnect({bool immediate = false}) {
    if (_suppressAutoReconnect || _reconnectTimer != null || _isAutoReconnecting) {
      return;
    }
    final delay = immediate
        ? Duration.zero
        : _reconnectBackoff[min(_reconnectAttempt, _reconnectBackoff.length - 1)];
    if (!immediate) _reconnectAttempt++;
    _reconnectTimer = Timer(delay, () async {
      _reconnectTimer = null;
      if (_suppressAutoReconnect || _role == RemoteRole.controller) return;
      final prefs = await _getPrefs();
      final token = prefs.getString(_kControllerToken);
      if (token == null) return;
      await _attemptTokenReconnect(token);
      if (_role != RemoteRole.controller) _scheduleReconnect();
    });
  }

  void _cancelReconnect() {
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
  }

  // -------------------------------------------------------------------------
  // Host role
  // -------------------------------------------------------------------------

  Future<void> startHosting() async {
    _isBusy = true;
    _lastError = null;
    // This device is the audio end now — nothing here should be chasing a
    // saved controller pairing in the background.
    _cancelReconnect();
    notifyListeners();
    try {
      final name = await _deviceName();
      final prefs = await _getPrefs();
      final restoredToken = prefs.getString(_kHostTrustedToken);
      _trustedPeerNameHint = prefs.getString(_kHostTrustedPeerName);
      await _service.startHosting(deviceName: name, restoredTrustedToken: restoredToken);
      _role = RemoteRole.host;
      await prefs.setString(_kLastRole, 'host');
    } catch (e) {
      _lastError = 'Could not start hosting on this network: $e';
    } finally {
      _isBusy = false;
      notifyListeners();
    }
  }

  /// Rotates only the ephemeral human pairing code — does not affect an
  /// existing trust token or a live connection.
  void refreshCode() {
    _service.refreshCode();
    notifyListeners();
  }

  /// Revokes the currently trusted controller: kicks it if connected and
  /// clears the persisted trust token so it can't silently reconnect again.
  Future<void> forgetPairedDevice() async {
    _service.forgetTrustedDevice();
    _peerDeviceName = null;
    _trustedPeerNameHint = null;
    final prefs = await _getPrefs();
    await prefs.remove(_kHostTrustedToken);
    await prefs.remove(_kHostTrustedPeerName);
    notifyListeners();
  }

  Future<void> stopHosting() async {
    await _service.stopHosting();
    _role = RemoteRole.none;
    _peerDeviceName = null;
    final prefs = await _getPrefs();
    await prefs.remove(_kLastRole);
    notifyListeners();
  }

  /// Called by ChannelProvider after any local playback/channel-list change
  /// while hosting; no-ops unless a controller is actually connected.
  void broadcastSync(Map<String, dynamic> snapshot) {
    _service.sendSync(snapshot);
  }

  Future<void> _persistHostTrust(String? peerName) async {
    final token = _service.trustedToken;
    if (token == null) return;
    final prefs = await _getPrefs();
    await prefs.setString(_kHostTrustedToken, token);
    if (peerName != null) {
      await prefs.setString(_kHostTrustedPeerName, peerName);
      _trustedPeerNameHint = peerName;
    }
  }

  // -------------------------------------------------------------------------
  // Controller role
  // -------------------------------------------------------------------------

  Future<PairResult> connectWithCode(String code) async {
    _isBusy = true;
    _lastError = null;
    _cancelReconnect();
    _suppressAutoReconnect = false;
    _reconnectAttempt = 0;
    notifyListeners();
    try {
      final name = await _deviceName();
      final result = await _service.pairWithCode(code, deviceName: name);
      if (result.success) {
        _role = RemoteRole.controller;
        _peerDeviceName = result.peerDeviceName;
        await _persistControllerTrust(
          result.token,
          result.peerDeviceName,
          hostAddress: result.hostAddress,
        );
      } else {
        _lastError = _describeError(result.errorReason);
      }
      return result;
    } finally {
      _isBusy = false;
      notifyListeners();
    }
  }

  Future<void> _attemptTokenReconnect(String token, {bool manual = false}) async {
    if (_isAutoReconnecting || _service.isConnectedToHost) return;
    _isAutoReconnecting = true;
    if (manual) _lastError = null;
    notifyListeners();
    try {
      final name = await _deviceName();
      final prefs = await _getPrefs();
      final result = await _service.reconnectWithToken(
        token,
        deviceName: name,
        lastKnownAddress: prefs.getString(_kControllerHostAddress),
      );
      if (result.success) {
        _role = RemoteRole.controller;
        _peerDeviceName = result.peerDeviceName;
        _reconnectAttempt = 0;
        _lastError = null;
        await _persistControllerTrust(
          result.token,
          result.peerDeviceName ?? _savedControllerHostName,
          hostAddress: result.hostAddress,
        );
      } else if (result.errorReason == 'token_invalid') {
        // Host explicitly rejected this token (revoked) — stop retrying.
        _suppressAutoReconnect = true;
        _cancelReconnect();
        _lastError = _describeError(result.errorReason);
        await _clearControllerTrust();
      } else if (manual) {
        _lastError = _describeError(result.errorReason);
      }
      // Any other failure (timeout/busy/connection_error) just means the
      // host isn't reachable right now — keep the saved token for later.
    } finally {
      _isAutoReconnecting = false;
      notifyListeners();
    }
  }

  String _describeError(String? reason) {
    switch (reason) {
      case 'busy':
        return 'That device is already paired with another controller.';
      case 'invalid_code':
        return 'Incorrect or expired code.';
      case 'token_invalid':
        return 'This pairing was revoked by the other device.';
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
      'forgotten' => "The host removed this device's access.",
      'host_stopped' => 'The host stopped remote control.',
      _ => 'Disconnected from the remote device.',
    };
    if (reason == 'forgotten') {
      _suppressAutoReconnect = true;
      _cancelReconnect();
      _clearControllerTrust();
    } else if (reason == 'connection_lost') {
      // Wi-Fi power save and Doze both drop the socket without warning while
      // the screen is off — get back on it ourselves rather than leaving the
      // user to notice and press Retry.
      _scheduleReconnect();
    }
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

  /// Ends the current session only — the saved trust token is kept so the
  /// next app launch (or [retryReconnect]) can silently reconnect again.
  Future<void> disconnectController() async {
    _suppressAutoReconnect = true;
    _cancelReconnect();
    await _service.disconnectFromHost();
    _role = RemoteRole.none;
    _peerDeviceName = null;
    _remoteChannels = [];
    _remoteCurrentChannelId = null;
    _remoteIsPlaying = false;
    notifyListeners();
  }

  /// Disconnects and permanently forgets the saved host — nothing will
  /// auto-reconnect next launch until a fresh code is entered.
  Future<void> forgetThisDevice() async {
    _suppressAutoReconnect = true;
    _cancelReconnect();
    await _service.disconnectFromHost();
    _role = RemoteRole.none;
    _peerDeviceName = null;
    _remoteChannels = [];
    _remoteCurrentChannelId = null;
    _remoteIsPlaying = false;
    await _clearControllerTrust();
    notifyListeners();
  }

  Future<void> _persistControllerTrust(
    String? token,
    String? hostName, {
    String? hostAddress,
  }) async {
    if (token == null) return;
    final prefs = await _getPrefs();
    await prefs.setString(_kLastRole, 'controller');
    await prefs.setString(_kControllerToken, token);
    if (hostName != null) {
      await prefs.setString(_kControllerHostName, hostName);
      _savedControllerHostName = hostName;
    }
    // Remembered so the next reconnect can go straight to the host over
    // unicast, instead of depending on a broadcast that a sleeping Wi-Fi chip
    // will silently drop.
    if (hostAddress != null) {
      await prefs.setString(_kControllerHostAddress, hostAddress);
    }
  }

  Future<void> _clearControllerTrust() async {
    final prefs = await _getPrefs();
    await prefs.remove(_kLastRole);
    await prefs.remove(_kControllerToken);
    await prefs.remove(_kControllerHostName);
    await prefs.remove(_kControllerHostAddress);
    _savedControllerHostName = null;
  }

  @override
  void dispose() {
    _cancelReconnect();
    _remotePlayerStateController.close();
    _remoteVolumeController.close();
    _service.dispose();
    super.dispose();
  }
}
