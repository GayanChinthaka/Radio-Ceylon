import 'dart:async';
import 'package:flutter/material.dart';
import 'package:provider/provider.dart';
import 'package:shared_preferences/shared_preferences.dart';
import '../providers/channel_provider.dart';
import '../models/channel.dart';
import 'package:cached_network_image/cached_network_image.dart';
import 'package:just_audio/just_audio.dart';
import '../providers/remote_control_provider.dart';
import 'edit_channels_screen.dart';
import 'settings_screen.dart';
import 'about_screen.dart';
import 'alarm_setup_screen.dart';
import 'donate_screen.dart';
import 'remote_control_screen.dart';

// ---------------------------------------------------------------------------
// Sleep timer
// ---------------------------------------------------------------------------

/// Sentinel used by the "Other..." radio option in the sleep-timer dialog.
const int _kCustomSleepOption = -1;

/// Owns the sleep-timer deadline and ticks once a second so only the widgets
/// that show the countdown rebuild – never the whole channel grid.
///
/// The deadline is persisted so a restart does not silently drop the timer.
class _SleepTimerModel extends ChangeNotifier {
  static const String _deadlineKey = 'sleep_timer_deadline_ms';
  static const String _minutesKey = 'sleep_timer_minutes';

  /// Called when the timer runs out – stops playback.
  final Future<void> Function() onElapsed;

  Timer? _stopTimer;
  Timer? _ticker;
  DateTime? _deadline;
  int? _minutes;

  _SleepTimerModel({required this.onElapsed});

  bool get isActive => _deadline != null;

  /// The duration the user picked, not what is left – used to tick the radio.
  int? get minutes => _minutes;

  DateTime? get deadline => _deadline;

  Duration? get remaining {
    final deadline = _deadline;
    if (deadline == null) return null;
    final left = deadline.difference(DateTime.now());
    return left.isNegative ? Duration.zero : left;
  }

  /// Restores a timer that was still running when the app was last closed.
  Future<void> restore() async {
    final prefs = await SharedPreferences.getInstance();
    final deadlineMs = prefs.getInt(_deadlineKey);
    final minutes = prefs.getInt(_minutesKey);
    if (deadlineMs == null || minutes == null) return;

    final deadline = DateTime.fromMillisecondsSinceEpoch(deadlineMs);
    final left = deadline.difference(DateTime.now());
    if (left.isNegative || left == Duration.zero) {
      await _clearPersisted();
      return;
    }
    _arm(minutes, deadline, left);
  }

  Future<void> start(int minutes) async {
    final deadline = DateTime.now().add(Duration(minutes: minutes));
    _arm(minutes, deadline, Duration(minutes: minutes));

    final prefs = await SharedPreferences.getInstance();
    await prefs.setInt(_deadlineKey, deadline.millisecondsSinceEpoch);
    await prefs.setInt(_minutesKey, minutes);
  }

  Future<void> cancel() async {
    _disarm();
    notifyListeners();
    await _clearPersisted();
  }

  void _arm(int minutes, DateTime deadline, Duration left) {
    _stopTimer?.cancel();
    _ticker?.cancel();
    _minutes = minutes;
    _deadline = deadline;
    _stopTimer = Timer(left, () async {
      _disarm();
      notifyListeners();
      await _clearPersisted();
      await onElapsed();
    });
    // Drives the countdown label in the player chip and the dialog.
    _ticker = Timer.periodic(const Duration(seconds: 1), (_) {
      notifyListeners();
    });
    notifyListeners();
  }

  void _disarm() {
    _stopTimer?.cancel();
    _stopTimer = null;
    _ticker?.cancel();
    _ticker = null;
    _deadline = null;
    _minutes = null;
  }

  Future<void> _clearPersisted() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.remove(_deadlineKey);
    await prefs.remove(_minutesKey);
  }

  @override
  void dispose() {
    _disarm();
    super.dispose();
  }
}

/// `m:ss` under an hour, `h:mm:ss` above it.
String _formatRemaining(Duration d) {
  final hours = d.inHours;
  final minutes = d.inMinutes.remainder(60);
  final seconds = d.inSeconds.remainder(60);
  final paddedSeconds = seconds.toString().padLeft(2, '0');
  if (hours > 0) {
    return '$hours:${minutes.toString().padLeft(2, '0')}:$paddedSeconds';
  }
  return '$minutes:$paddedSeconds';
}

/// Locale-aware wall-clock time the radio will stop at, e.g. `11:04 PM`.
String _formatStopTime(BuildContext context, DateTime deadline) =>
    TimeOfDay.fromDateTime(deadline).format(context);

// ---------------------------------------------------------------------------
// Home Screen
// ---------------------------------------------------------------------------

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen>
    with TickerProviderStateMixin {
  late AnimationController _glowController;
  late Animation<double> _glowAnimation;
  late TabController _tabController;

  static const String _lastTabKey = 'last_tab_index';

  /// Cancellable sleep timer – prevents dangling callbacks after dispose.
  late final _SleepTimerModel _sleepTimer;

  @override
  void initState() {
    super.initState();

    _sleepTimer = _SleepTimerModel(
      onElapsed: () async {
        if (!mounted) return;
        await Provider.of<ChannelProvider>(context, listen: false).stop();
      },
    );
    _sleepTimer.restore();

    _tabController = TabController(length: 2, vsync: this);
    _loadLastTab();

    _tabController.addListener(() {
      if (!_tabController.indexIsChanging) {
        _saveLastTab(_tabController.index);
      }
    });

    WidgetsBinding.instance.addPostFrameCallback((_) {
      Provider.of<ChannelProvider>(context, listen: false).init();
    });

    _glowController = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 1500),
    )..repeat(reverse: true);

    _glowAnimation = Tween<double>(begin: 0.2, end: 1.0).animate(
      CurvedAnimation(parent: _glowController, curve: Curves.easeInOut),
    );
  }

  Future<void> _loadLastTab() async {
    final prefs = await SharedPreferences.getInstance();
    final index = prefs.getInt(_lastTabKey) ?? 0;
    if (mounted && index != _tabController.index) {
      _tabController.animateTo(index);
    }
  }

  Future<void> _saveLastTab(int index) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setInt(_lastTabKey, index);
  }

  @override
  void dispose() {
    _glowController.dispose();
    _tabController.dispose();
    _sleepTimer.dispose();
    super.dispose();
  }

  // -------------------------------------------------------------------------
  // Helpers
  // -------------------------------------------------------------------------

  void _startSleepTimer(int minutes) {
    _sleepTimer.start(minutes);
    final deadline = DateTime.now().add(Duration(minutes: minutes));
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(
          'Radio will stop at ${_formatStopTime(context, deadline)} '
          '(in $minutes min).',
        ),
      ),
    );
  }

  // -------------------------------------------------------------------------
  // Build
  // -------------------------------------------------------------------------

  @override
  Widget build(BuildContext context) {
    final textColor =
        Theme.of(context).textTheme.bodyLarge?.color ?? Colors.white;

    return Scaffold(
        backgroundColor: Theme.of(context).scaffoldBackgroundColor,
        appBar: AppBar(
          title: Consumer<RemoteControlProvider>(
            builder: (context, remote, _) {
              String? subtitle;
              if (remote.role == RemoteRole.controller && remote.isPeerConnected) {
                subtitle = 'Controlling ${remote.peerDeviceName ?? "remote device"}';
              } else if (remote.role == RemoteRole.host && remote.isPeerConnected) {
                subtitle = '${remote.peerDeviceName ?? "A device"} connected';
              }
              return Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text(
                    'Radio Ceylon',
                    style: TextStyle(fontWeight: FontWeight.bold),
                  ),
                  if (subtitle != null)
                    Text(
                      subtitle,
                      style: TextStyle(
                        fontSize: 11,
                        fontWeight: FontWeight.normal,
                        color: Theme.of(context).primaryColor,
                      ),
                    ),
                ],
              );
            },
          ),
          backgroundColor: Theme.of(context).scaffoldBackgroundColor,
          elevation: 0,
          actions: [
            PopupMenuButton<String>(
              icon: Icon(Icons.account_circle, size: 28, color: textColor),
              color: Theme.of(context).cardColor,
              onSelected: (value) {
                if (value == 'edit') {
                  Navigator.push(
                    context,
                    MaterialPageRoute(
                      builder: (context) => const EditChannelsScreen(),
                    ),
                  );
                } else if (value == 'remote') {
                  Navigator.push(
                    context,
                    MaterialPageRoute(
                      builder: (context) => const RemoteControlScreen(),
                    ),
                  );
                } else if (value == 'settings') {
                  Navigator.push(
                    context,
                    MaterialPageRoute(
                      builder: (context) => const SettingsScreen(),
                    ),
                  );
                } else if (value == 'timer') {
                  _showSleepTimerDialog();
                } else if (value == 'alarm') {
                  Navigator.push(
                    context,
                    MaterialPageRoute(
                      builder: (context) => const AlarmSetupScreen(),
                    ),
                  );
                } else if (value == 'donate') {
                  Navigator.push(
                    context,
                    MaterialPageRoute(
                      builder: (context) => const DonateScreen(),
                    ),
                  );
                } else if (value == 'about') {
                  Navigator.push(
                    context,
                    MaterialPageRoute(
                      builder: (context) => const AboutScreen(),
                    ),
                  );
                }
              },
              itemBuilder: (BuildContext context) {
                final isRemoteControlling = Provider.of<ChannelProvider>(
                  context,
                  listen: false,
                ).isRemoteControlling;
                return [
                  if (!isRemoteControlling)
                    PopupMenuItem<String>(
                      value: 'edit',
                      child: Row(
                        children: [
                          Icon(Icons.edit, color: textColor, size: 20),
                          const SizedBox(width: 10),
                          Text(
                            'Edit Channels',
                            style: TextStyle(color: textColor),
                          ),
                        ],
                      ),
                    ),
                  PopupMenuItem<String>(
                    value: 'remote',
                    child: Row(
                      children: [
                        Icon(Icons.settings_remote, color: textColor, size: 20),
                        const SizedBox(width: 10),
                        Text('Remote Control', style: TextStyle(color: textColor)),
                      ],
                    ),
                  ),
                  PopupMenuItem<String>(
                    value: 'timer',
                    // Shows the live countdown so an active timer is obvious
                    // without having to open the dialog.
                    child: AnimatedBuilder(
                      animation: _sleepTimer,
                      builder: (context, _) {
                        final remaining = _sleepTimer.remaining;
                        final accent = Theme.of(context).primaryColor;
                        return Row(
                          children: [
                            Icon(
                              remaining == null
                                  ? Icons.timer_outlined
                                  : Icons.timer,
                              color: remaining == null ? textColor : accent,
                              size: 20,
                            ),
                            const SizedBox(width: 10),
                            Text(
                              'Sleep Timer',
                              style: TextStyle(color: textColor),
                            ),
                            if (remaining != null) ...[
                              const SizedBox(width: 8),
                              Text(
                                '${_formatRemaining(remaining)} left',
                                style: TextStyle(color: accent, fontSize: 11),
                              ),
                            ],
                          ],
                        );
                      },
                    ),
                  ),
                  PopupMenuItem<String>(
                    value: 'alarm',
                    child: Row(
                      children: [
                        Icon(Icons.alarm, color: textColor, size: 20),
                        const SizedBox(width: 10),
                        Text('Alarm Clock', style: TextStyle(color: textColor)),
                      ],
                    ),
                  ),
                  PopupMenuItem<String>(
                    value: 'settings',
                    child: Row(
                      children: [
                        Icon(Icons.settings, color: textColor, size: 20),
                        const SizedBox(width: 10),
                        Text('Settings', style: TextStyle(color: textColor)),
                      ],
                    ),
                  ),
                  PopupMenuItem<String>(
                    value: 'donate',
                    child: Row(
                      children: [
                        Icon(Icons.favorite_outline, color: textColor, size: 20),
                        const SizedBox(width: 10),
                        Text('Donate', style: TextStyle(color: textColor)),
                      ],
                    ),
                  ),
                  PopupMenuItem<String>(
                    value: 'about',
                    child: Row(
                      children: [
                        Icon(Icons.info_outline, color: textColor, size: 20),
                        const SizedBox(width: 10),
                        Text('About us', style: TextStyle(color: textColor)),
                      ],
                    ),
                  ),
                ];
              },
            ),
          ],
          bottom: TabBar(
            controller: _tabController,
            indicatorColor: Theme.of(context).primaryColor,
            labelColor: Theme.of(context).primaryColor,
            unselectedLabelColor: Theme.of(context).disabledColor,
            tabs: const [
              Tab(text: "All"),
              Tab(text: "Favourites"),
            ],
          ),
        ),
        // -------------------------------------------------------------------
        // Body – two Selectors so grid and player rebuild independently.
        // -------------------------------------------------------------------
        body: Column(
          children: [
            // Grid – rebuilds only when the channel list or current-channel id changes.
            Expanded(
              child:
                  Selector<
                    ChannelProvider,
                    ({
                      List<Channel> all,
                      List<Channel> bookmarked,
                      String? currentId,
                    })
                  >(
                    selector: (_, p) => (
                      all: p.channels,
                      bookmarked: p.bookmarkedChannels,
                      currentId: p.currentChannel?.id,
                    ),
                    shouldRebuild: (prev, next) =>
                        prev.currentId != next.currentId ||
                        prev.all != next.all ||
                        prev.bookmarked != next.bookmarked,
                    builder: (context, data, _) {
                      if (data.all.isEmpty) {
                        return const Center(child: CircularProgressIndicator());
                      }
                      return TabBarView(
                        controller: _tabController,
                        children: [
                          _buildChannelGrid(data.all, data.currentId),
                          _buildChannelGrid(data.bookmarked, data.currentId),
                        ],
                      );
                    },
                  ),
            ),
            // Bottom player – rebuilds only when currentChannel changes.
            Selector<ChannelProvider, Channel?>(
              selector: (_, p) => p.currentChannel,
              builder: (context, currentChannel, _) {
                if (currentChannel == null) return const SizedBox.shrink();
                return _BottomPlayer(
                  channel: currentChannel,
                  sleepTimer: _sleepTimer,
                  onSleepTimerTap: _showSleepTimerDialog,
                );
              },
            ),
          ],
        ),
    );
  }

  // -------------------------------------------------------------------------
  // Channel grid
  // -------------------------------------------------------------------------

  Widget _buildChannelGrid(List<Channel> channels, String? currentId) {
    if (channels.isEmpty) {
      return Center(
        child: Text(
          'No channels here.',
          style: TextStyle(color: Theme.of(context).disabledColor),
        ),
      );
    }
    final width = MediaQuery.of(context).size.width;
    final columnCount = (width / 180).floor().clamp(2, 6);
    return GridView.builder(
      padding: const EdgeInsets.all(16),
      gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
        crossAxisCount: columnCount,
        crossAxisSpacing: 16,
        mainAxisSpacing: 16,
        childAspectRatio: 0.85,
      ),
      itemCount: channels.length,
      itemBuilder: (context, index) {
        final channel = channels[index];
        return _ChannelCard(
          key: ValueKey(channel.id),
          channel: channel,
          isPlayingThis: currentId == channel.id,
          glowAnimation: _glowAnimation,
        );
      },
    );
  }

  // -------------------------------------------------------------------------
  // Sleep Timer dialogs
  // -------------------------------------------------------------------------

  void _showSleepTimerDialog() {
    const options = [15, 30, 45, 60];
    showDialog(
      context: context,
      builder: (dialogContext) {
        // Rebuilds on every tick so the "stops at / left" line stays live and
        // the radio moves the moment a duration is picked or cleared.
        return AnimatedBuilder(
          animation: _sleepTimer,
          builder: (context, _) {
            final textColor = Theme.of(context).textTheme.bodyLarge?.color;
            final accent = Theme.of(context).primaryColor;
            final disabledColor = Theme.of(context).disabledColor;

            final active = _sleepTimer.isActive;
            final selected = _sleepTimer.minutes;
            final isCustom = active && !options.contains(selected);

            return AlertDialog(
              backgroundColor: Theme.of(context).cardColor,
              titlePadding: const EdgeInsets.fromLTRB(24, 20, 24, 8),
              contentPadding: const EdgeInsets.only(bottom: 8),
              title: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Icon(
                        active ? Icons.timer : Icons.timer_outlined,
                        color: active ? accent : textColor,
                        size: 22,
                      ),
                      const SizedBox(width: 10),
                      Text('Sleep Timer', style: TextStyle(color: textColor)),
                    ],
                  ),
                  const SizedBox(height: 6),
                  Text(
                    active
                        ? 'Stops at '
                              '${_formatStopTime(context, _sleepTimer.deadline!)}'
                              ' · ${_formatRemaining(_sleepTimer.remaining!)} left'
                        : 'No timer set',
                    style: TextStyle(
                      fontSize: 12,
                      fontWeight: FontWeight.normal,
                      color: active ? accent : disabledColor,
                    ),
                  ),
                ],
              ),
              content: SingleChildScrollView(
                child: RadioGroup<int>(
                  groupValue: active
                      ? (isCustom ? _kCustomSleepOption : selected)
                      : null,
                  onChanged: (value) {
                    if (value == null) return;
                    if (value == _kCustomSleepOption) {
                      Navigator.pop(context);
                      _showCustomSleepTimerDialog();
                      return;
                    }
                    _startSleepTimer(value);
                    Navigator.pop(context);
                  },
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      ...options.map(
                        (mins) => RadioListTile<int>(
                          value: mins,
                          activeColor: accent,
                          title: Text(
                            '$mins minutes',
                            style: TextStyle(color: textColor),
                          ),
                        ),
                      ),
                      RadioListTile<int>(
                        value: _kCustomSleepOption,
                        activeColor: accent,
                        title: Text(
                          isCustom ? 'Other... ($selected min)' : 'Other...',
                          style: TextStyle(color: textColor),
                        ),
                      ),
                      const Divider(height: 4),
                      ListTile(
                        enabled: active,
                        leading: Icon(
                          Icons.timer_off_outlined,
                          size: 20,
                          color: active
                              ? Theme.of(context).colorScheme.error
                              : disabledColor,
                        ),
                        title: Text(
                          'Turn off timer',
                          style: TextStyle(
                            color: active
                                ? Theme.of(context).colorScheme.error
                                : disabledColor,
                          ),
                        ),
                        onTap: active
                            ? () {
                                _sleepTimer.cancel();
                                Navigator.pop(context);
                                ScaffoldMessenger.of(
                                  this.context,
                                ).showSnackBar(
                                  const SnackBar(
                                    content: Text('Sleep timer turned off.'),
                                  ),
                                );
                              }
                            : null,
                      ),
                    ],
                  ),
                ),
              ),
            );
          },
        );
      },
    );
  }

  void _showCustomSleepTimerDialog() {
    showDialog(
      context: context,
      // The dialog owns its controller so it is guaranteed to be disposed
      // when the widget is removed from the tree.
      builder: (_) => _CustomSleepTimerDialog(onSet: _startSleepTimer),
    );
  }
}

// ---------------------------------------------------------------------------
// Custom Sleep Timer dialog – owns its own TextEditingController
// ---------------------------------------------------------------------------

class _CustomSleepTimerDialog extends StatefulWidget {
  final void Function(int minutes) onSet;

  const _CustomSleepTimerDialog({required this.onSet});

  @override
  State<_CustomSleepTimerDialog> createState() =>
      _CustomSleepTimerDialogState();
}

class _CustomSleepTimerDialogState extends State<_CustomSleepTimerDialog> {
  final TextEditingController _controller = TextEditingController();

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      backgroundColor: Theme.of(context).cardColor,
      title: Text(
        'Custom Sleep Timer',
        style: TextStyle(color: Theme.of(context).textTheme.bodyLarge?.color),
      ),
      content: TextField(
        controller: _controller,
        keyboardType: TextInputType.number,
        style: TextStyle(color: Theme.of(context).textTheme.bodyLarge?.color),
        decoration: InputDecoration(
          hintText: 'Enter minutes',
          hintStyle: TextStyle(color: Theme.of(context).disabledColor),
          enabledBorder: UnderlineInputBorder(
            borderSide: BorderSide(color: Theme.of(context).primaryColor),
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Cancel'),
        ),
        TextButton(
          onPressed: () {
            final mins = int.tryParse(_controller.text);
            if (mins != null && mins > 0) {
              widget.onSet(mins);
              Navigator.pop(context);
            }
          },
          child: const Text('Set'),
        ),
      ],
    );
  }
}

// ---------------------------------------------------------------------------
// Channel Card – extracted widget for element reuse in the grid
// ---------------------------------------------------------------------------

class _ChannelCard extends StatelessWidget {
  final Channel channel;
  final bool isPlayingThis;
  final Animation<double> glowAnimation;

  const _ChannelCard({
    super.key,
    required this.channel,
    required this.isPlayingThis,
    required this.glowAnimation,
  });

  @override
  Widget build(BuildContext context) {
    final provider = Provider.of<ChannelProvider>(context, listen: false);

    return GestureDetector(
      onTap: () => provider.playChannel(channel),
      child: AnimatedBuilder(
        animation: glowAnimation,
        builder: (context, child) {
          final isActivelyPlaying = isPlayingThis && provider.isPlaying;
          return Container(
            decoration: BoxDecoration(
              color: Theme.of(context).cardColor,
              borderRadius: BorderRadius.circular(20),
              border: Border.all(
                color: isPlayingThis
                    ? Theme.of(context).primaryColor.withValues(
                        alpha: isActivelyPlaying ? glowAnimation.value : 1.0,
                      )
                    : Colors.transparent,
                width: 2,
              ),
              boxShadow: isActivelyPlaying
                  ? [
                      BoxShadow(
                        color: Theme.of(context).primaryColor.withValues(
                          alpha: 0.4 * glowAnimation.value,
                        ),
                        blurRadius: 15 * glowAnimation.value,
                        spreadRadius: 2,
                      ),
                    ]
                  : const [],
            ),
            child: child,
          );
        },
        child: Stack(
          children: [
            Center(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Hero(
                    tag: channel.id,
                    child: Container(
                      width: 80,
                      height: 80,
                      decoration: const BoxDecoration(
                        shape: BoxShape.circle,
                        boxShadow: [
                          BoxShadow(
                            color: Colors.black26,
                            blurRadius: 10,
                            offset: Offset(0, 4),
                          ),
                        ],
                      ),
                      child: ClipOval(
                        child: channel.logo != null
                            ? CachedNetworkImage(
                                imageUrl: channel.logo!,
                                fit: BoxFit.cover,
                                placeholder: (context, url) => Container(
                                  color: Colors.grey[800],
                                  child: const Icon(
                                    Icons.radio,
                                    color: Colors.white54,
                                  ),
                                ),
                                errorWidget: (context, url, error) => Container(
                                  color: Colors.grey[800],
                                  child: const Icon(
                                    Icons.error,
                                    color: Colors.white54,
                                  ),
                                ),
                              )
                            : Container(
                                color: Colors.grey[800],
                                child: const Icon(
                                  Icons.radio,
                                  color: Colors.white54,
                                  size: 40,
                                ),
                              ),
                      ),
                    ),
                  ),
                  const SizedBox(height: 16),
                  Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 8.0),
                    child: Text(
                      channel.name,
                      style: TextStyle(
                        color: Theme.of(context).textTheme.bodyLarge?.color,
                        fontWeight: FontWeight.bold,
                        fontSize: 16,
                      ),
                      textAlign: TextAlign.center,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                  if (isPlayingThis)
                    Padding(
                      padding: const EdgeInsets.only(top: 8.0),
                      child: StreamBuilder<PlayerState>(
                        stream: Provider.of<ChannelProvider>(
                          context,
                          listen: false,
                        ).playerStateStream,
                        builder: (context, snapshot) {
                          final state = snapshot.data?.processingState;
                          if (state == ProcessingState.loading ||
                              state == ProcessingState.buffering) {
                            return Container(
                              margin: const EdgeInsets.symmetric(
                                horizontal: 24,
                              ),
                              child: LinearProgressIndicator(
                                backgroundColor: Colors.grey[800],
                                color: Theme.of(context).primaryColor,
                                minHeight: 2,
                              ),
                            );
                          }
                          return const SizedBox(height: 10);
                        },
                      ),
                    ),
                ],
              ),
            ),
            if (!provider.isRemoteControlling)
              Positioned(
                top: 8,
                right: 8,
                child: IconButton(
                  icon: Icon(
                    channel.isBookmarked ? Icons.favorite : Icons.favorite_border,
                    color: channel.isBookmarked ? Colors.redAccent : Colors.grey,
                    size: 22,
                  ),
                  onPressed: () => provider.toggleBookmark(channel.id),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

// ---------------------------------------------------------------------------
// Bottom Player – extracted widget with its own StreamBuilder scope
// ---------------------------------------------------------------------------

class _BottomPlayer extends StatelessWidget {
  final Channel channel;
  final _SleepTimerModel sleepTimer;
  final VoidCallback onSleepTimerTap;

  const _BottomPlayer({
    required this.channel,
    required this.sleepTimer,
    required this.onSleepTimerTap,
  });

  @override
  Widget build(BuildContext context) {
    final provider = Provider.of<ChannelProvider>(context, listen: false);

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
      decoration: const BoxDecoration(
        color: null, // filled below via theme
        borderRadius: BorderRadius.vertical(top: Radius.circular(30)),
        boxShadow: [
          BoxShadow(
            color: Colors.black54,
            blurRadius: 10,
            offset: Offset(0, -5),
          ),
        ],
      ),
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: Theme.of(context).cardColor,
          borderRadius: const BorderRadius.vertical(top: Radius.circular(30)),
        ),
        child: SafeArea(
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Row(
                  children: [
                    Hero(
                      tag: 'player_logo',
                      child: Container(
                        width: 50,
                        height: 50,
                        decoration: const BoxDecoration(shape: BoxShape.circle),
                        child: ClipOval(
                          child: channel.logo != null
                              ? CachedNetworkImage(
                                  imageUrl: channel.logo!,
                                  fit: BoxFit.cover,
                                )
                              : Container(
                                  color: Colors.grey[800],
                                  child: const Icon(
                                    Icons.radio,
                                    color: Colors.white,
                                  ),
                                ),
                        ),
                      ),
                    ),
                    const SizedBox(width: 16),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            channel.name,
                            style: TextStyle(
                              color: Theme.of(
                                context,
                              ).textTheme.bodyLarge?.color,
                              fontWeight: FontWeight.bold,
                              fontSize: 16,
                            ),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                          ),
                          StreamBuilder<PlayerState>(
                            stream: provider.playerStateStream,
                            builder: (context, snapshot) {
                              final state = snapshot.data?.processingState;
                              String statusInfo = 'Playing';
                              if (state == ProcessingState.loading ||
                                  state == ProcessingState.buffering) {
                                statusInfo = 'Buffering...';
                              } else if (snapshot.data?.playing == false) {
                                statusInfo = 'Stopped';
                              }
                              return Text(
                                statusInfo,
                                style: TextStyle(
                                  color: Theme.of(context).primaryColor,
                                  fontSize: 12,
                                ),
                              );
                            },
                          ),
                        ],
                      ),
                    ),
                    // Always-visible proof that a sleep timer is running –
                    // tap to change or clear it.
                    AnimatedBuilder(
                      animation: sleepTimer,
                      builder: (context, _) {
                        final remaining = sleepTimer.remaining;
                        if (remaining == null) return const SizedBox.shrink();
                        final accent = Theme.of(context).primaryColor;
                        return Padding(
                          padding: const EdgeInsets.only(right: 4),
                          child: Material(
                            color: accent.withValues(alpha: 0.15),
                            borderRadius: BorderRadius.circular(20),
                            child: InkWell(
                              borderRadius: BorderRadius.circular(20),
                              onTap: onSleepTimerTap,
                              child: Padding(
                                padding: const EdgeInsets.symmetric(
                                  horizontal: 10,
                                  vertical: 6,
                                ),
                                child: Row(
                                  children: [
                                    Icon(Icons.timer, color: accent, size: 14),
                                    const SizedBox(width: 4),
                                    Text(
                                      _formatRemaining(remaining),
                                      style: TextStyle(
                                        color: accent,
                                        fontSize: 12,
                                        fontWeight: FontWeight.w600,
                                        fontFeatures: const [
                                          FontFeature.tabularFigures(),
                                        ],
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                            ),
                          ),
                        );
                      },
                    ),
                    StreamBuilder<PlayerState>(
                      stream: provider.playerStateStream,
                      builder: (context, snapshot) {
                        final playerState = snapshot.data;
                        final processingState = playerState?.processingState;
                        final playing = playerState?.playing;

                        if (processingState == ProcessingState.loading ||
                            processingState == ProcessingState.buffering) {
                          return Container(
                            margin: const EdgeInsets.all(8.0),
                            width: 32.0,
                            height: 32.0,
                            child: CircularProgressIndicator(
                              color: Theme.of(context).primaryColor,
                            ),
                          );
                        } else if (playing != true) {
                          return IconButton(
                            icon: Icon(
                              Icons.play_arrow,
                              color: Theme.of(context).textTheme.bodyLarge?.color,
                              size: 32,
                            ),
                            onPressed: () => provider.playChannel(channel),
                          );
                        } else {
                          return IconButton(
                            icon: Icon(
                              Icons.stop,
                              color: Theme.of(context).textTheme.bodyLarge?.color,
                              size: 32,
                            ),
                            onPressed: provider.stop,
                          );
                        }
                      },
                    ),
                  ],
                ),
                StreamBuilder<double>(
                  stream: provider.volumeStream,
                  builder: (context, snapshot) {
                    final volume = snapshot.data ?? 1.0;
                    return Row(
                      children: [
                        IconButton(
                          icon: Icon(
                            volume == 0 ? Icons.volume_off : Icons.volume_down,
                            color: Colors.grey,
                            size: 20,
                          ),
                          onPressed: () => provider.setVolume(
                            (volume - 0.1).clamp(0.0, 1.0),
                          ),
                        ),
                        Expanded(
                          child: Slider(
                            value: volume,
                            min: 0.0,
                            max: 1.0,
                            activeColor: Theme.of(context).primaryColor,
                            onChanged: provider.setVolume,
                          ),
                        ),
                        IconButton(
                          icon: const Icon(
                            Icons.volume_up,
                            color: Colors.grey,
                            size: 20,
                          ),
                          onPressed: () => provider.setVolume(
                            (volume + 0.1).clamp(0.0, 1.0),
                          ),
                        ),
                      ],
                    );
                  },
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
