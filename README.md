# Radio Ceylon 📻

A modern, native Android radio streaming application built with **Kotlin** and **Jetpack Compose** (Material 3).

## ✨ Features

- **Live Streaming**: Stream Sri Lankan radio stations with low latency and high quality audio playback powered by Media3 ExoPlayer.
- **Background Playback & Media Notification**: Seamless playback in background with system lock screen controls and MediaSession integration.
- **Sleep Timer & Alarm**: Set sleep timer to automatically stop playback, and alarm scheduler to wake up to your favorite station.
- **Channel Customization & Management**:
  - Add, edit, or delete any radio station.
  - Smooth multi-item drag & drop channel reordering with haptic feedback.
  - Restore default stations at any time.
- **Remote Control**: Host and client synchronization over local network to control playback from another device.
- **Modern UI**: Full Material 3 dynamic themes, custom color accents, Grid & List layout switching, and responsive design.

## 🛠️ Tech Stack

- **Language**: Kotlin 2.0+
- **UI Framework**: Jetpack Compose with Material 3
- **Audio Engine**: AndroidX Media3 (ExoPlayer, MediaSession)
- **Architecture**: MVVM with Kotlin Coroutines & StateFlow
- **Persistence**: Jetpack DataStore Preferences
- **Image Loading**: Coil Compose

## 🚀 Building the Project

### Prerequisites
- Android Studio Ladybug or later
- JDK 21
- Android SDK Platform 35

### Build Commands
```bash
# Build Debug APK
./gradlew assembleDebug

# Build Release APK
./gradlew assembleRelease
```
The generated release APK will be located at:
`app/build/outputs/apk/release/app-release.apk`
