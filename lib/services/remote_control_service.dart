import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:flutter/foundation.dart';
import 'package:uuid/uuid.dart';

/// Raw networking for LAN pairing between two instances of the app.
///
/// Discovery is a small custom UDP broadcast handshake (no NSD/mDNS plugin,
/// so no extra Android runtime permission is required beyond INTERNET).
/// The actual command/state channel is a plain WebSocket.
///
/// Two credentials can authenticate a connection: the ephemeral 6-digit
/// [_currentCode] a human types once, or a long-lived [_trustedToken] minted
/// the first time a code-based pairing succeeds — used for silent
/// reconnects after an app restart. Callers (RemoteControlProvider) own
/// persisting the token; this class only validates/issues it.
class RemoteControlService {
  static const int discoveryPort = 47530;
  static const int controlPort = 47531;
  static const _uuid = Uuid();

  /// Keepalive for the control socket, applied on both ends. Without it a
  /// peer that goes away silently (Wi-Fi power save with the screen off, Doze
  /// freezing the process) leaves a half-open socket that Dart still reports
  /// as connected — which used to leave the host answering `discover_busy` to
  /// the very controller trying to come back. Dart closes the socket if no
  /// pong arrives within the interval, so it self-heals in ~2x this.
  static const _keepAlive = Duration(seconds: 10);

  // --- Host-side state ---------------------------------------------------
  RawDatagramSocket? _hostDiscoverySocket;
  HttpServer? _httpServer;
  WebSocket? _hostSocket;
  StreamSubscription? _hostSocketSub;
  String? _currentCode;
  String? _trustedToken;
  String? _peerDeviceName;
  String _localDeviceName = 'This device';

  /// Fired when a command arrives from the connected controller.
  void Function(Map<String, dynamic> cmd)? onCommand;

  /// Fired right after a controller successfully authenticates.
  void Function(String? peerDeviceName)? onPeerConnected;

  /// Fired when the connected controller disconnects or is kicked.
  void Function()? onPeerDisconnected;

  // --- Controller-side state ---------------------------------------------
  WebSocket? _controllerSocket;
  StreamSubscription? _controllerSocketSub;

  /// Fired whenever a state snapshot arrives from the host.
  void Function(Map<String, dynamic> sync)? onSync;

  /// Fired when the host explicitly unpairs us, or the connection drops.
  void Function(String reason)? onUnpaired;

  bool get isHostActive => _httpServer != null;
  bool get isPeerConnected => _hostSocket != null;
  bool get isConnectedToHost => _controllerSocket != null;
  String? get currentCode => _currentCode;
  String? get trustedToken => _trustedToken;
  String? get peerDeviceName => _peerDeviceName;

  String _generateCode() {
    final rand = Random.secure();
    return (100000 + rand.nextInt(900000)).toString();
  }

  String _generateToken() => _uuid.v4();

  // -------------------------------------------------------------------------
  // Host role
  // -------------------------------------------------------------------------

  Future<String> startHosting({
    required String deviceName,
    String? restoredTrustedToken,
  }) async {
    _localDeviceName = deviceName;
    _currentCode = _generateCode();
    _trustedToken = restoredTrustedToken;

    _httpServer = await HttpServer.bind(InternetAddress.anyIPv4, controlPort);
    _httpServer!.listen((request) async {
      if (WebSocketTransformer.isUpgradeRequest(request)) {
        final socket = await WebSocketTransformer.upgrade(request);
        _handleIncomingSocket(socket);
      } else {
        request.response.statusCode = HttpStatus.forbidden;
        await request.response.close();
      }
    });

    _hostDiscoverySocket = await RawDatagramSocket.bind(
      InternetAddress.anyIPv4,
      discoveryPort,
    );
    _hostDiscoverySocket!.broadcastEnabled = true;
    _hostDiscoverySocket!.listen((event) {
      if (event != RawSocketEvent.read) return;
      final datagram = _hostDiscoverySocket!.receive();
      if (datagram == null) return;
      _handleDiscoveryPacket(datagram);
    });

    return _currentCode!;
  }

  void _handleDiscoveryPacket(Datagram datagram) {
    try {
      final msg = jsonDecode(utf8.decode(datagram.data)) as Map<String, dynamic>;
      if (msg['type'] != 'discover') return;

      final byCode = msg['code'] != null && msg['code'] == _currentCode;
      final byToken = !byCode &&
          msg['token'] != null &&
          _trustedToken != null &&
          msg['token'] == _trustedToken;
      if (!byCode && !byToken) return;

      final reply = _hostSocket != null
          ? {'type': 'discover_busy'}
          : {
              'type': 'discover_ack',
              'port': controlPort,
              'deviceName': _localDeviceName,
            };
      _hostDiscoverySocket!.send(
        utf8.encode(jsonEncode(reply)),
        datagram.address,
        datagram.port,
      );
    } catch (e) {
      debugPrint('Discovery packet error: $e');
    }
  }

  void _handleIncomingSocket(WebSocket socket) {
    if (_hostSocket != null) {
      socket.add(jsonEncode({'type': 'auth_fail', 'reason': 'busy'}));
      socket.close();
      return;
    }

    socket.pingInterval = _keepAlive;

    late StreamSubscription sub;
    Timer? authTimeout;

    sub = socket.listen(
      (data) {
        try {
          final msg = jsonDecode(data as String) as Map<String, dynamic>;
          _handleHostMessage(socket, sub, msg);
        } catch (e) {
          debugPrint('Malformed message from controller: $e');
        }
      },
      onDone: () {
        authTimeout?.cancel();
        if (identical(socket, _hostSocket)) {
          _cleanupHostSocket();
          onPeerDisconnected?.call();
        }
      },
      onError: (Object e) {
        authTimeout?.cancel();
        debugPrint('Host socket error: $e');
        if (identical(socket, _hostSocket)) {
          _cleanupHostSocket();
          onPeerDisconnected?.call();
        }
      },
    );

    // Unauthenticated connections must complete the auth handshake quickly.
    authTimeout = Timer(const Duration(seconds: 8), () {
      if (!identical(socket, _hostSocket)) {
        sub.cancel();
        socket.close();
      }
    });
  }

  void _handleHostMessage(
    WebSocket socket,
    StreamSubscription sub,
    Map<String, dynamic> msg,
  ) {
    switch (msg['type']) {
      case 'auth':
        if (_hostSocket != null) {
          socket.add(jsonEncode({'type': 'auth_fail', 'reason': 'busy'}));
          socket.close();
          return;
        }
        final presentedToken = msg['token'] as String?;
        final codeOk = msg['code'] != null && msg['code'] == _currentCode;
        final tokenOk = !codeOk &&
            presentedToken != null &&
            _trustedToken != null &&
            presentedToken == _trustedToken;

        if (codeOk || tokenOk) {
          _hostSocket = socket;
          _hostSocketSub = sub;
          _peerDeviceName = msg['deviceName'] as String?;
          if (codeOk) {
            // A brand-new pairing via the human code mints a fresh trust
            // token so this same controller can silently reconnect later.
            _trustedToken = _generateToken();
          }
          socket.add(
            jsonEncode({
              'type': 'auth_ok',
              'deviceName': _localDeviceName,
              'token': _trustedToken,
            }),
          );
          onPeerConnected?.call(_peerDeviceName);
        } else {
          socket.add(
            jsonEncode({
              'type': 'auth_fail',
              'reason': presentedToken != null ? 'token_invalid' : 'invalid_code',
            }),
          );
          socket.close();
        }
        break;
      case 'cmd':
        if (identical(socket, _hostSocket)) {
          onCommand?.call(msg);
        }
        break;
      case 'unpair':
        if (identical(socket, _hostSocket)) {
          _cleanupHostSocket();
          onPeerDisconnected?.call();
        }
        break;
    }
  }

  void _cleanupHostSocket({bool closeSocket = false}) {
    if (closeSocket) {
      try {
        _hostSocket?.close();
      } catch (_) {}
    }
    _hostSocketSub?.cancel();
    _hostSocketSub = null;
    _hostSocket = null;
    _peerDeviceName = null;
  }

  /// Rotates only the ephemeral human pairing code. Does not touch an
  /// existing trust token or kick a live connection (which authenticated
  /// with the token, not the code, if it's a returning controller).
  String refreshCode() {
    _currentCode = _generateCode();
    return _currentCode!;
  }

  /// Revokes the trusted device: kicks the live connection (if any) and
  /// clears the trust token so it can no longer silently reconnect.
  void forgetTrustedDevice() {
    _trustedToken = null;
    if (_hostSocket != null) {
      try {
        _hostSocket!.add(jsonEncode({'type': 'unpaired', 'reason': 'forgotten'}));
      } catch (_) {}
      _cleanupHostSocket(closeSocket: true);
    }
  }

  void sendSync(Map<String, dynamic> snapshot) {
    if (_hostSocket == null) return;
    try {
      _hostSocket!.add(jsonEncode({'type': 'sync', ...snapshot}));
    } catch (e) {
      debugPrint('Error sending sync: $e');
    }
  }

  Future<void> stopHosting() async {
    if (_hostSocket != null) {
      try {
        _hostSocket!.add(jsonEncode({'type': 'unpaired', 'reason': 'host_stopped'}));
      } catch (_) {}
    }
    _cleanupHostSocket(closeSocket: true);
    _hostDiscoverySocket?.close();
    _hostDiscoverySocket = null;
    await _httpServer?.close(force: true);
    _httpServer = null;
    _currentCode = null;
    _trustedToken = null;
  }

  // -------------------------------------------------------------------------
  // Controller role
  // -------------------------------------------------------------------------

  Future<_DiscoveryReply> _discover({
    String? code,
    String? token,
    required String deviceName,
  }) async {
    final discSocket = await RawDatagramSocket.bind(InternetAddress.anyIPv4, 0);
    discSocket.broadcastEnabled = true;
    final completer = Completer<_DiscoveryReply>();

    final sub = discSocket.listen((event) {
      if (event != RawSocketEvent.read) return;
      final datagram = discSocket.receive();
      if (datagram == null) return;
      try {
        final msg = jsonDecode(utf8.decode(datagram.data)) as Map<String, dynamic>;
        if (completer.isCompleted) return;
        if (msg['type'] == 'discover_ack') {
          completer.complete(
            _DiscoveryReply(
              address: datagram.address,
              port: msg['port'] as int,
              deviceName: msg['deviceName'] as String?,
            ),
          );
        } else if (msg['type'] == 'discover_busy') {
          completer.completeError('busy');
        }
      } catch (_) {}
    });

    try {
      final broadcastAddresses = await _computeBroadcastAddresses();
      final payload = utf8.encode(
        jsonEncode({
          'type': 'discover',
          'code': ?code,
          'token': ?token,
          'deviceName': deviceName,
        }),
      );

      for (var attempt = 0; attempt < 4 && !completer.isCompleted; attempt++) {
        for (final addr in broadcastAddresses) {
          try {
            discSocket.send(payload, addr, discoveryPort);
          } catch (_) {}
        }
        if (attempt < 3) {
          await Future.delayed(const Duration(milliseconds: 600));
        }
      }

      return await completer.future.timeout(
        const Duration(seconds: 2),
        onTimeout: () => throw 'timeout',
      );
    } finally {
      await sub.cancel();
      discSocket.close();
    }
  }

  Future<Set<InternetAddress>> _computeBroadcastAddresses() async {
    final addresses = <InternetAddress>{InternetAddress('255.255.255.255')};
    try {
      final interfaces = await NetworkInterface.list(
        type: InternetAddressType.IPv4,
        includeLoopback: false,
        includeLinkLocal: false,
      );
      for (final iface in interfaces) {
        for (final addr in iface.addresses) {
          final parts = addr.address.split('.');
          if (parts.length == 4) {
            addresses.add(InternetAddress('${parts[0]}.${parts[1]}.${parts[2]}.255'));
          }
        }
      }
    } catch (e) {
      debugPrint('Could not enumerate network interfaces: $e');
    }
    return addresses;
  }

  Future<PairResult> pairWithCode(String code, {required String deviceName}) =>
      _pair(code: code, deviceName: deviceName);

  /// Silent reconnect using a previously-issued trust token instead of a
  /// human-entered code — used to resume a pairing after an app restart.
  ///
  /// [lastKnownAddress] is tried as a direct unicast connect before falling
  /// back to the broadcast handshake: a Wi-Fi chip in power save (host screen
  /// off) drops inbound broadcast frames, so discovery goes unanswered even
  /// though a plain TCP connect to that same host still lands.
  Future<PairResult> reconnectWithToken(
    String token, {
    required String deviceName,
    String? lastKnownAddress,
  }) =>
      _pair(
        token: token,
        deviceName: deviceName,
        lastKnownAddress: lastKnownAddress,
      );

  /// Verdicts that came from the host itself — no point re-asking over a
  /// different transport with the same credentials.
  static const _definitiveAuthFailures = {'busy', 'token_invalid', 'invalid_code'};

  Future<PairResult> _pair({
    String? code,
    String? token,
    required String deviceName,
    String? lastKnownAddress,
  }) async {
    if (_controllerSocket != null) {
      return const PairResult.failure('already_connected');
    }

    if (lastKnownAddress != null) {
      final direct = await _connectAndAuth(
        address: lastKnownAddress,
        port: controlPort,
        code: code,
        token: token,
        deviceName: deviceName,
      );
      if (direct != null &&
          (direct.success || _definitiveAuthFailures.contains(direct.errorReason))) {
        return direct;
      }
      // Unreachable at that address (new DHCP lease, different network) —
      // fall through and go looking for it.
    }

    try {
      final reply = await _discover(code: code, token: token, deviceName: deviceName);
      final result = await _connectAndAuth(
        address: reply.address.address,
        port: reply.port,
        code: code,
        token: token,
        deviceName: deviceName,
      );
      return result ?? const PairResult.failure('connection_error');
    } catch (e) {
      if (e == 'busy') return const PairResult.failure('busy');
      if (e == 'timeout') return const PairResult.failure('timeout');
      debugPrint('Pairing error: $e');
      return const PairResult.failure('connection_error');
    }
  }

  /// Opens a control socket to a known address and runs the auth handshake.
  /// Returns null when the socket could never be opened, so callers can try
  /// another address; otherwise the host's verdict.
  Future<PairResult?> _connectAndAuth({
    required String address,
    required int port,
    String? code,
    String? token,
    required String deviceName,
  }) async {
    final WebSocket ws;
    try {
      ws = await WebSocket.connect('ws://$address:$port')
          .timeout(const Duration(seconds: 5));
    } catch (e) {
      debugPrint('Control socket to $address:$port unreachable: $e');
      return null;
    }
    ws.pingInterval = _keepAlive;

    try {
      final authCompleter = Completer<PairResult>();
      late StreamSubscription wsSub;
      wsSub = ws.listen(
        (data) {
          try {
            final msg = jsonDecode(data as String) as Map<String, dynamic>;
            switch (msg['type']) {
              case 'auth_ok':
                if (!authCompleter.isCompleted) {
                  authCompleter.complete(
                    PairResult.success(
                      msg['deviceName'] as String?,
                      msg['token'] as String?,
                      hostAddress: address,
                    ),
                  );
                }
                break;
              case 'auth_fail':
                if (!authCompleter.isCompleted) {
                  authCompleter.complete(
                    PairResult.failure(msg['reason'] as String? ?? 'unknown'),
                  );
                }
                break;
              case 'sync':
                onSync?.call(msg);
                break;
              case 'unpaired':
                onUnpaired?.call(msg['reason'] as String? ?? 'unknown');
                _cleanupControllerSocket();
                break;
            }
          } catch (e) {
            debugPrint('Malformed message from host: $e');
          }
        },
        onDone: () => _handleControllerSocketClosed(ws, authCompleter),
        onError: (Object e) {
          debugPrint('Controller socket error: $e');
          _handleControllerSocketClosed(ws, authCompleter);
        },
      );

      ws.add(
        jsonEncode({
          'type': 'auth',
          'code': ?code,
          'token': ?token,
          'deviceName': deviceName,
        }),
      );

      final result = await authCompleter.future.timeout(
        const Duration(seconds: 5),
        onTimeout: () => const PairResult.failure('timeout'),
      );

      if (result.success) {
        _controllerSocket = ws;
        _controllerSocketSub = wsSub;
      } else {
        await wsSub.cancel();
        await ws.close();
      }
      return result;
    } catch (e) {
      debugPrint('Auth handshake with $address failed: $e');
      try {
        await ws.close();
      } catch (_) {}
      return const PairResult.failure('connection_error');
    }
  }

  /// A control socket closed. Before auth resolved this is just a failed
  /// attempt; after it, only the socket that actually became the live session
  /// may report an unpair — a host that rejects auth ('busy', bad token) also
  /// closes, and reporting that as a dropped session would clobber the real
  /// reason and kick off a pointless reconnect.
  void _handleControllerSocketClosed(
    WebSocket ws,
    Completer<PairResult> authCompleter,
  ) {
    if (!authCompleter.isCompleted) {
      authCompleter.complete(const PairResult.failure('connection_lost'));
      return;
    }
    if (!identical(ws, _controllerSocket)) return;
    onUnpaired?.call('connection_lost');
    _cleanupControllerSocket();
  }

  void sendCommand(Map<String, dynamic> cmd) {
    if (_controllerSocket == null) return;
    try {
      _controllerSocket!.add(jsonEncode({'type': 'cmd', ...cmd}));
    } catch (e) {
      debugPrint('Error sending command: $e');
    }
  }

  Future<void> disconnectFromHost() async {
    if (_controllerSocket != null) {
      try {
        _controllerSocket!.add(jsonEncode({'type': 'unpair'}));
      } catch (_) {}
    }
    await _cleanupControllerSocket();
  }

  Future<void> _cleanupControllerSocket() async {
    await _controllerSocketSub?.cancel();
    _controllerSocketSub = null;
    try {
      await _controllerSocket?.close();
    } catch (_) {}
    _controllerSocket = null;
  }

  Future<void> dispose() async {
    await stopHosting();
    await disconnectFromHost();
  }
}

class _DiscoveryReply {
  final InternetAddress address;
  final int port;
  final String? deviceName;

  const _DiscoveryReply({
    required this.address,
    required this.port,
    this.deviceName,
  });
}

class PairResult {
  final bool success;
  final String? errorReason;
  final String? peerDeviceName;
  final String? token;

  /// IP the host was actually reached on — persisted by the caller so the next
  /// reconnect can skip broadcast discovery and go straight there.
  final String? hostAddress;

  const PairResult.success(this.peerDeviceName, this.token, {this.hostAddress})
      : success = true,
        errorReason = null;

  const PairResult.failure(this.errorReason)
      : success = false,
        peerDeviceName = null,
        token = null,
        hostAddress = null;
}
