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

## 📦 CI/CD & Automated Releases

This project uses **GitHub Actions** to automatically build and release the native Android APK.

### Creating a New Release via Git Tag

Whenever a version tag matching `v*` (e.g., `v2.0.0`) is pushed to GitHub, the workflow automatically compiles the release APK and creates a new GitHub Release with the APK attached.

```bash
# 1. Create an annotated tag (must start with 'v')
git tag -a v2.0.0 -m "Radio Ceylon v2.0.0 Release"

# 2. Push the tag to GitHub
git push origin v2.0.0
```

### Manual Trigger (Workflow Dispatch)

You can also trigger a release build manually from the GitHub web interface:
1. Navigate to the **Actions** tab in the repository.
2. Select **Build & Release Android APK** from the left sidebar.
3. Click **Run workflow**, enter the release tag (e.g., `v2.0.0`), and click **Run workflow**.

