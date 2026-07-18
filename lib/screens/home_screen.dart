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
  Timer? _sleepTimer;

  @override
  void initState() {
    super.initState();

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
    _sleepTimer?.cancel();
    super.dispose();
  }

  // -------------------------------------------------------------------------
  // Helpers
  // -------------------------------------------------------------------------

  void _startSleepTimer(int minutes) {
    _sleepTimer?.cancel();
    _sleepTimer = Timer(Duration(minutes: minutes), () {
      Provider.of<ChannelProvider>(context, listen: false).stop();
    });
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
                  _showSleepTimerDialog(context);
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
                    child: Row(
                      children: [
                        Icon(Icons.timer_outlined, color: textColor, size: 20),
                        const SizedBox(width: 10),
                        Text('Sleep Timer', style: TextStyle(color: textColor)),
                      ],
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
                return _BottomPlayer(channel: currentChannel);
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

  void _showSleepTimerDialog(BuildContext context) {
    final options = [15, 30, 45, 60];
    showDialog(
      context: context,
      builder: (context) {
        return AlertDialog(
          backgroundColor: Theme.of(context).cardColor,
          title: Text(
            'Sleep Timer',
            style: TextStyle(
              color: Theme.of(context).textTheme.bodyLarge?.color,
            ),
          ),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              ListTile(
                title: Text(
                  'Off',
                  style: TextStyle(
                    color: Theme.of(context).textTheme.bodyLarge?.color,
                  ),
                ),
                onTap: () {
                  _sleepTimer?.cancel();
                  Navigator.pop(context);
                },
              ),
              ...options.map(
                (mins) => ListTile(
                  title: Text(
                    '$mins minutes',
                    style: TextStyle(
                      color: Theme.of(context).textTheme.bodyLarge?.color,
                    ),
                  ),
                  onTap: () {
                    _startSleepTimer(mins);
                    ScaffoldMessenger.of(context).showSnackBar(
                      SnackBar(
                        content: Text('Radio will stop in $mins minutes.'),
                      ),
                    );
                    Navigator.pop(context);
                  },
                ),
              ),
              ListTile(
                title: Text(
                  'Other...',
                  style: TextStyle(
                    color: Theme.of(context).textTheme.bodyLarge?.color,
                  ),
                ),
                onTap: () {
                  Navigator.pop(context);
                  _showCustomSleepTimerDialog(context);
                },
              ),
            ],
          ),
        );
      },
    );
  }

  void _showCustomSleepTimerDialog(BuildContext context) {
    showDialog(
      context: context,
      builder: (dialogContext) {
        // StatefulBuilder owns the controller so it is guaranteed to be
        // disposed when the dialog widget is removed from the tree.
        return _CustomSleepTimerDialog(
          onSet: (mins) {
            _startSleepTimer(mins);
            ScaffoldMessenger.of(context).showSnackBar(
              SnackBar(content: Text('Radio will stop in $mins minutes.')),
            );
          },
        );
      },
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

  const _BottomPlayer({required this.channel});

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
                            icon: const Icon(
                              Icons.play_arrow,
                              color: Colors.white,
                              size: 32,
                            ),
                            onPressed: () => provider.playChannel(channel),
                          );
                        } else {
                          return IconButton(
                            icon: const Icon(
                              Icons.stop,
                              color: Colors.white,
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
                        Icon(
                          volume == 0 ? Icons.volume_off : Icons.volume_down,
                          color: Colors.grey,
                          size: 20,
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
                        const Icon(
                          Icons.volume_up,
                          color: Colors.grey,
                          size: 20,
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
