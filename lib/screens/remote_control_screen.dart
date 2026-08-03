import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:provider/provider.dart';

import '../providers/remote_control_provider.dart';

enum _ScreenMode { choice, controllerEntry }

class RemoteControlScreen extends StatefulWidget {
  const RemoteControlScreen({super.key});

  @override
  State<RemoteControlScreen> createState() => _RemoteControlScreenState();
}

class _RemoteControlScreenState extends State<RemoteControlScreen> {
  _ScreenMode _mode = _ScreenMode.choice;
  final _codeController = TextEditingController();

  @override
  void dispose() {
    _codeController.dispose();
    super.dispose();
  }

  void _showMessage(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(
        SnackBar(
          content: Text(message),
          behavior: SnackBarBehavior.floating,
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
          margin: const EdgeInsets.all(16),
        ),
      );
  }

  Future<void> _startHosting() async {
    final remote = context.read<RemoteControlProvider>();
    await remote.startHosting();
    if (remote.lastError != null) _showMessage(remote.lastError!);
  }

  /// A failed retry can leave this screen showing something else entirely
  /// (a revoked pairing drops back to the role choice), so the reason has to
  /// be surfaced explicitly or the screen just changes with no explanation.
  Future<void> _retry() async {
    final remote = context.read<RemoteControlProvider>();
    final connected = await remote.retryReconnect();
    if (!connected && remote.lastError != null) {
      _showMessage(remote.lastError!);
    }
  }

  Future<void> _connect() async {
    final code = _codeController.text.trim();
    if (code.length != 6) {
      _showMessage('Enter the 6-digit code shown on the other device.');
      return;
    }
    final remote = context.read<RemoteControlProvider>();
    final result = await remote.connectWithCode(code);
    if (!result.success && remote.lastError != null) {
      _showMessage(remote.lastError!);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Theme.of(context).scaffoldBackgroundColor,
      appBar: AppBar(
        title: const Text(
          'Remote Control',
          style: TextStyle(fontWeight: FontWeight.bold),
        ),
        elevation: 0,
        backgroundColor: Theme.of(context).scaffoldBackgroundColor,
      ),
      body: Consumer<RemoteControlProvider>(
        builder: (context, remote, _) {
          if (remote.role == RemoteRole.host) {
            return _HostView(remote: remote);
          }
          if (remote.role == RemoteRole.controller) {
            return _ControllerConnectedView(remote: remote);
          }
          if (_mode == _ScreenMode.controllerEntry) {
            return _ControllerEntryView(
              controller: _codeController,
              isBusy: remote.isBusy,
              onConnect: _connect,
              onBack: () => setState(() => _mode = _ScreenMode.choice),
            );
          }
          if (remote.savedHostNameHint != null) {
            return _SavedControllerView(
              remote: remote,
              onRetry: _retry,
              onEnterDifferentCode: () =>
                  setState(() => _mode = _ScreenMode.controllerEntry),
            );
          }
          return _ChoiceView(
            isBusy: remote.isBusy,
            onHost: _startHosting,
            onControl: () => setState(() => _mode = _ScreenMode.controllerEntry),
          );
        },
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// Role choice
// ---------------------------------------------------------------------------

class _ChoiceView extends StatelessWidget {
  final bool isBusy;
  final VoidCallback onHost;
  final VoidCallback onControl;

  const _ChoiceView({
    required this.isBusy,
    required this.onHost,
    required this.onControl,
  });

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            'Control Radio Ceylon on another phone over the same Wi-Fi network — no internet required.',
            style: TextStyle(
              color: Theme.of(context).disabledColor,
              fontSize: 14,
              height: 1.5,
            ),
          ),
          const SizedBox(height: 28),
          _RoleCard(
            icon: Icons.speaker,
            title: 'Make This Device the Remote',
            subtitle:
                'Show a 6-digit code so another phone can control playback here.',
            onTap: isBusy ? null : onHost,
            trailing: isBusy
                ? const SizedBox(
                    width: 20,
                    height: 20,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : null,
          ),
          const SizedBox(height: 16),
          _RoleCard(
            icon: Icons.settings_remote,
            title: 'Control Another Device',
            subtitle: 'Enter the 6-digit code shown on the other phone.',
            onTap: isBusy ? null : onControl,
          ),
        ],
      ),
    );
  }
}

class _RoleCard extends StatelessWidget {
  final IconData icon;
  final String title;
  final String subtitle;
  final VoidCallback? onTap;
  final Widget? trailing;

  const _RoleCard({
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.onTap,
    this.trailing,
  });

  @override
  Widget build(BuildContext context) {
    final primaryColor = Theme.of(context).primaryColor;
    return Material(
      color: Theme.of(context).cardColor,
      borderRadius: BorderRadius.circular(16),
      child: InkWell(
        borderRadius: BorderRadius.circular(16),
        onTap: onTap,
        child: Container(
          padding: const EdgeInsets.all(18),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(16),
            border: Border.all(color: primaryColor.withValues(alpha: 0.3)),
          ),
          child: Row(
            children: [
              Container(
                width: 48,
                height: 48,
                decoration: BoxDecoration(
                  color: primaryColor.withValues(alpha: 0.15),
                  shape: BoxShape.circle,
                ),
                child: Icon(icon, color: primaryColor),
              ),
              const SizedBox(width: 16),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      title,
                      style: TextStyle(
                        fontWeight: FontWeight.bold,
                        fontSize: 15,
                        color: Theme.of(context).textTheme.bodyLarge?.color,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      subtitle,
                      style: TextStyle(
                        fontSize: 12,
                        color: Theme.of(context).disabledColor,
                        height: 1.4,
                      ),
                    ),
                  ],
                ),
              ),
              trailing ??
                  Icon(Icons.chevron_right, color: Theme.of(context).disabledColor),
            ],
          ),
        ),
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// Host role
// ---------------------------------------------------------------------------

class _HostView extends StatelessWidget {
  final RemoteControlProvider remote;

  const _HostView({required this.remote});

  @override
  Widget build(BuildContext context) {
    final code = remote.pairingCode ?? '';
    final formattedCode =
        code.length == 6 ? '${code.substring(0, 3)} ${code.substring(3)}' : '······';
    final connected = remote.isPeerConnected;
    final hasTrust = remote.hasTrustedPeer;
    final primaryColor = Theme.of(context).primaryColor;

    final String statusText;
    final Color statusColor;
    final IconData statusIcon;
    if (connected) {
      statusText = 'Connected to ${remote.peerDeviceName ?? "a device"}';
      statusColor = Colors.greenAccent;
      statusIcon = Icons.link;
    } else if (hasTrust) {
      statusText =
          'Waiting for ${remote.trustedPeerNameHint ?? "the paired device"} to reconnect…';
      statusColor = primaryColor;
      statusIcon = Icons.sync;
    } else {
      statusText = 'Waiting for a device to connect…';
      statusColor = Theme.of(context).disabledColor;
      statusIcon = Icons.hourglass_empty;
    }

    return Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        children: [
          const SizedBox(height: 12),
          Text(
            'Enter this code on the other phone',
            style: TextStyle(color: Theme.of(context).disabledColor, fontSize: 14),
          ),
          const SizedBox(height: 20),
          GestureDetector(
            onTap: () {
              Clipboard.setData(ClipboardData(text: code));
              ScaffoldMessenger.of(context)
                ..clearSnackBars()
                ..showSnackBar(
                  SnackBar(
                    content: const Text('Code copied'),
                    behavior: SnackBarBehavior.floating,
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(12),
                    ),
                    margin: const EdgeInsets.all(16),
                  ),
                );
            },
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 28, vertical: 18),
              decoration: BoxDecoration(
                color: Theme.of(context).cardColor,
                borderRadius: BorderRadius.circular(20),
                border: Border.all(
                  color: primaryColor.withValues(alpha: 0.4),
                  width: 1.5,
                ),
              ),
              child: Text(
                formattedCode,
                style: TextStyle(
                  fontSize: 40,
                  fontWeight: FontWeight.bold,
                  letterSpacing: 4,
                  color: primaryColor,
                ),
              ),
            ),
          ),
          const SizedBox(height: 28),
          Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(statusIcon, size: 18, color: statusColor),
              const SizedBox(width: 8),
              Flexible(
                child: Text(
                  statusText,
                  style: TextStyle(color: statusColor, fontWeight: FontWeight.w600),
                  textAlign: TextAlign.center,
                ),
              ),
            ],
          ),
          const Spacer(),
          if (hasTrust) ...[
            OutlinedButton.icon(
              onPressed: remote.forgetPairedDevice,
              icon: const Icon(Icons.link_off),
              label: const Text('Forget Paired Device'),
              style: OutlinedButton.styleFrom(minimumSize: const Size(double.infinity, 50)),
            ),
            const SizedBox(height: 12),
          ],
          OutlinedButton.icon(
            onPressed: remote.refreshCode,
            icon: const Icon(Icons.refresh),
            label: const Text('Refresh Code'),
            style: OutlinedButton.styleFrom(minimumSize: const Size(double.infinity, 50)),
          ),
          const SizedBox(height: 12),
          ElevatedButton.icon(
            onPressed: remote.stopHosting,
            icon: const Icon(Icons.stop_circle_outlined),
            label: const Text('Stop Hosting'),
            style: ElevatedButton.styleFrom(minimumSize: const Size(double.infinity, 50)),
          ),
        ],
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// Controller role — code entry
// ---------------------------------------------------------------------------

class _ControllerEntryView extends StatelessWidget {
  final TextEditingController controller;
  final bool isBusy;
  final VoidCallback onConnect;
  final VoidCallback onBack;

  const _ControllerEntryView({
    required this.controller,
    required this.isBusy,
    required this.onConnect,
    required this.onBack,
  });

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          TextButton.icon(
            onPressed: isBusy ? null : onBack,
            icon: const Icon(Icons.arrow_back, size: 18),
            label: const Text('Back'),
            style: TextButton.styleFrom(
              alignment: Alignment.centerLeft,
              padding: EdgeInsets.zero,
            ),
          ),
          const SizedBox(height: 12),
          Text(
            'Enter the 6-digit code shown on the other phone. Both phones must be on the same Wi-Fi network.',
            style: TextStyle(
              color: Theme.of(context).disabledColor,
              fontSize: 14,
              height: 1.5,
            ),
          ),
          const SizedBox(height: 24),
          TextField(
            controller: controller,
            enabled: !isBusy,
            autofocus: true,
            keyboardType: TextInputType.number,
            textAlign: TextAlign.center,
            maxLength: 6,
            inputFormatters: [FilteringTextInputFormatter.digitsOnly],
            style: const TextStyle(fontSize: 32, fontWeight: FontWeight.bold, letterSpacing: 8),
            decoration: InputDecoration(
              counterText: '',
              hintText: '000000',
              border: OutlineInputBorder(borderRadius: BorderRadius.circular(14)),
            ),
            onSubmitted: (_) => isBusy ? null : onConnect(),
          ),
          const SizedBox(height: 24),
          ElevatedButton.icon(
            onPressed: isBusy ? null : onConnect,
            icon: isBusy
                ? const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(strokeWidth: 2, color: Colors.black),
                  )
                : const Icon(Icons.link, color: Colors.black),
            label: Text(
              isBusy ? 'Connecting…' : 'Connect',
              style: const TextStyle(color: Colors.black, fontWeight: FontWeight.bold),
            ),
            style: ElevatedButton.styleFrom(
              minimumSize: const Size(double.infinity, 52),
              backgroundColor: Theme.of(context).primaryColor,
            ),
          ),
        ],
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// Controller role — connected
// ---------------------------------------------------------------------------

class _ControllerConnectedView extends StatelessWidget {
  final RemoteControlProvider remote;

  const _ControllerConnectedView({required this.remote});

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        children: [
          const SizedBox(height: 40),
          Icon(Icons.cast_connected, size: 64, color: Theme.of(context).primaryColor),
          const SizedBox(height: 20),
          Text(
            'Connected to ${remote.peerDeviceName ?? "the other device"}',
            style: TextStyle(
              fontSize: 18,
              fontWeight: FontWeight.bold,
              color: Theme.of(context).textTheme.bodyLarge?.color,
            ),
            textAlign: TextAlign.center,
          ),
          const SizedBox(height: 8),
          Text(
            'Play, pause, stop and switch channels here — audio plays on the other device.',
            style: TextStyle(color: Theme.of(context).disabledColor, fontSize: 13),
            textAlign: TextAlign.center,
          ),
          const Spacer(),
          OutlinedButton.icon(
            onPressed: remote.disconnectController,
            icon: const Icon(Icons.pause_circle_outline),
            label: const Text('Disconnect'),
            style: OutlinedButton.styleFrom(minimumSize: const Size(double.infinity, 50)),
          ),
          const SizedBox(height: 12),
          TextButton.icon(
            onPressed: remote.forgetThisDevice,
            icon: const Icon(Icons.link_off, size: 18),
            label: const Text('Forget This Device'),
          ),
        ],
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// Controller role — saved pairing, reconnecting or unreachable
// ---------------------------------------------------------------------------

class _SavedControllerView extends StatelessWidget {
  final RemoteControlProvider remote;
  final VoidCallback onRetry;
  final VoidCallback onEnterDifferentCode;

  const _SavedControllerView({
    required this.remote,
    required this.onRetry,
    required this.onEnterDifferentCode,
  });

  @override
  Widget build(BuildContext context) {
    final reconnecting = remote.isAutoReconnecting;
    final hostName = remote.savedHostNameHint ?? 'the other device';

    return Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        // stretch is load-bearing, not cosmetic: Scaffold hands its body loose
        // width constraints, and while reconnecting the full-width buttons
        // below are hidden — so without it this Column shrink-wraps to the
        // text and Scaffold parks the whole thing against the left edge.
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // Centred vertically too, since the hidden buttons would otherwise
          // leave the status stranded up against the app bar.
          Expanded(
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                Icon(
                  reconnecting ? Icons.sync : Icons.link_off,
                  size: 64,
                  color: reconnecting
                      ? Theme.of(context).primaryColor
                      : Theme.of(context).disabledColor,
                ),
                const SizedBox(height: 20),
                Text(
                  reconnecting
                      ? 'Reconnecting to $hostName…'
                      : "Couldn't reach $hostName",
                  style: TextStyle(
                    fontSize: 18,
                    fontWeight: FontWeight.bold,
                    color: Theme.of(context).textTheme.bodyLarge?.color,
                  ),
                  textAlign: TextAlign.center,
                ),
                if (!reconnecting) ...[
                  const SizedBox(height: 8),
                  Text(
                    'Make sure both phones are on the same Wi-Fi network, and that '
                    'the other phone is awake. Retrying automatically…',
                    style: TextStyle(
                      color: Theme.of(context).disabledColor,
                      fontSize: 13,
                      height: 1.4,
                    ),
                    textAlign: TextAlign.center,
                  ),
                ],
              ],
            ),
          ),
          if (!reconnecting) ...[
            ElevatedButton.icon(
              onPressed: onRetry,
              icon: const Icon(Icons.refresh, color: Colors.black),
              label: const Text(
                'Retry',
                style: TextStyle(color: Colors.black, fontWeight: FontWeight.bold),
              ),
              style: ElevatedButton.styleFrom(
                minimumSize: const Size(double.infinity, 52),
                backgroundColor: Theme.of(context).primaryColor,
              ),
            ),
            const SizedBox(height: 12),
            OutlinedButton.icon(
              onPressed: remote.forgetThisDevice,
              icon: const Icon(Icons.link_off),
              label: const Text('Forget This Device'),
              style: OutlinedButton.styleFrom(minimumSize: const Size(double.infinity, 50)),
            ),
            const SizedBox(height: 12),
            TextButton(
              onPressed: onEnterDifferentCode,
              child: const Text('Enter a different code'),
            ),
          ],
        ],
      ),
    );
  }
}
