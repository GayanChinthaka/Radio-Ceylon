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

This project is configured with **GitHub Actions** (`.github/workflows/build_apk.yml`) to automatically build and publish the native Android Release APK.

### 🏷️ Creating a New Release via Git Tag

Whenever a new version tag (e.g. `v2.0.2` or `2.0.2`) is pushed to GitHub, the workflow automatically:
1. Sets up JDK 21 and Gradle cache.
2. Compiles the signed release APK via `./gradlew assembleRelease`.
3. Renames the APK artifact to `RadioCeylon-<tag>.apk`.
4. Creates a new **GitHub Release** and attaches the APK file with automated release notes.

#### How to tag and trigger a release:

```bash
# 1. Commit any pending changes
git add .
git commit -m "chore: release v2.0.2"

# 2. Create an annotated git tag
git tag -a v2.0.2 -m "Radio Ceylon Release v2.0.2"

# 3. Push the commit and the tag to GitHub
git push origin main
git push origin v2.0.2
```

### ⚙️ Manual Build Trigger (Workflow Dispatch)

You can also trigger a release build manually without pushing a tag:
1. Go to the **Actions** tab in the GitHub repository.
2. Select **Build & Release Android APK** from the left sidebar.
3. Click **Run workflow**, specify the desired release tag (e.g., `v2.0.2`), and click **Run workflow**.

