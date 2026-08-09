import 'dart:async';

import 'package:flutter/material.dart';
import 'package:provider/provider.dart';
import 'package:google_fonts/google_fonts.dart';
import 'package:audio_service/audio_service.dart';
import 'providers/channel_provider.dart';
import 'providers/remote_control_provider.dart';
import 'providers/theme_provider.dart';
import 'screens/home_screen.dart';
import 'services/audio_handler.dart';
import 'package:alarm/alarm.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();

  audioHandler = await AudioService.init(
    builder: () => MyAudioHandler(),
    config: const AudioServiceConfig(
      androidNotificationChannelId: 'com.oldceylon.radio.channel.audio',
      androidNotificationChannelName: 'Radio Playback',
      androidNotificationOngoing: true,
      androidStopForegroundOnPause: true,
      androidNotificationIcon: 'mipmap/launcher_icon',
    ),
  );

  await Alarm.init();

  final channelProvider = ChannelProvider();
  final remoteControlProvider = RemoteControlProvider();
  channelProvider.attachRemoteControl(remoteControlProvider);

  // Silently resumes a previous pairing (host or controller) in the
  // background — must not block first frame, so it's fire-and-forget.
  unawaited(remoteControlProvider.restoreSession());

  runApp(
    MultiProvider(
      providers: [
        ChangeNotifierProvider.value(value: channelProvider),
        ChangeNotifierProvider.value(value: remoteControlProvider),
        ChangeNotifierProvider(create: (_) => ThemeProvider()),
      ],
      child: const RadioApp(),
    ),
  );
}

class RadioApp extends StatefulWidget {
  const RadioApp({super.key});

  @override
  State<RadioApp> createState() => _RadioAppState();
}

class _RadioAppState extends State<RadioApp> with WidgetsBindingObserver {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // A remote pairing dropped while the screen was off can't be noticed until
    // the app is foregrounded again — pick it back up quietly here.
    if (state == AppLifecycleState.resumed) {
      context.read<RemoteControlProvider>().onAppResumed();
    }
  }

  @override
  Widget build(BuildContext context) {
    return Consumer<ThemeProvider>(
      builder: (context, themeProvider, child) {
        return MaterialApp(
          title: 'Radio Ceylon',
          debugShowCheckedModeBanner: false,
          themeMode: themeProvider.isDarkMode
              ? ThemeMode.dark
              : ThemeMode.light,
          theme: ThemeData(
            brightness: Brightness.light,
            primaryColor: const Color(0xFF008A4B),
            scaffoldBackgroundColor: const Color(0xFFF5F5F7),
            cardColor: Colors.white,
            colorScheme: const ColorScheme.light(
              primary: Color(0xFF008A4B),
              secondary: Color(0xFF00BFA5),
              surface: Colors.white,
            ),
            textTheme: GoogleFonts.outfitTextTheme(ThemeData.light().textTheme),
          ),
          darkTheme: ThemeData(
            brightness: Brightness.dark,
            primaryColor: const Color(0xFF00E676), // A sleek vibrant green
            scaffoldBackgroundColor: Colors.black,
            cardColor: const Color(0xFF1E1E1E),
            colorScheme: const ColorScheme.dark(
              primary: Color(0xFF00E676),
              secondary: Color(0xFF1DE9B6),
              surface: Color(0xFF1E1E1E),
            ),
            textTheme: GoogleFonts.outfitTextTheme(
              ThemeData.dark().textTheme,
            ).apply(bodyColor: Colors.white, displayColor: Colors.white),
          ),
          home: HomeScreen(),
        );
      },
    );
  }
}
