package com.pokerlanka.radio_ceylon.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pokerlanka.radio_ceylon.ui.components.SettingsGroup
import com.pokerlanka.radio_ceylon.ui.components.SettingsItem
import com.pokerlanka.radio_ceylon.ui.screens.settings.SettingsScaffold

private const val ANDROID_AUTO_PACKAGE = "com.google.android.projection.gearhead"

@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToAppearance: () -> Unit,
    onNavigateToAudio: () -> Unit,
    onNavigateToEditChannels: () -> Unit,
    onNavigateToStats: () -> Unit,
    onNavigateToAndroidAuto: () -> Unit,
    onNavigateToUpdater: () -> Unit,
    onNavigateToAbout: () -> Unit
) {
    val context = LocalContext.current

    // Only surface the Android Auto row on devices that actually have Auto installed — an empty
    // settings page for an app the user does not have is just noise.
    val hasAndroidAuto = remember {
        try {
            context.packageManager.getPackageInfo(ANDROID_AUTO_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    SettingsScaffold(title = "Settings", onNavigateBack = onNavigateBack) {
        SettingsGroup(
            title = "Look & Feel",
            items = listOf(
                SettingsItem(
                    icon = Icons.Default.Palette,
                    title = { Text("Appearance") },
                    description = { Text("Theme, accent colour and channel layout") },
                    onClick = onNavigateToAppearance
                )
            )
        )

        Spacer(modifier = Modifier.height(16.dp))

        SettingsGroup(
            title = "Playback",
            items = listOf(
                SettingsItem(
                    icon = Icons.Default.GraphicEq,
                    title = { Text("Audio") },
                    description = { Text("Stream quality, buffering and reconnect") },
                    onClick = onNavigateToAudio
                ),
                SettingsItem(
                    icon = Icons.Default.Tune,
                    title = { Text("Edit Channels") },
                    description = { Text("Add, edit or remove radio stations") },
                    onClick = onNavigateToEditChannels
                )
            )
        )

        Spacer(modifier = Modifier.height(16.dp))

        SettingsGroup(
            title = "Your Radio",
            items = listOf(
                SettingsItem(
                    icon = Icons.Default.Equalizer,
                    title = { Text("Stats") },
                    description = { Text("Listening time and play counts") },
                    onClick = onNavigateToStats
                )
            )
        )

        if (hasAndroidAuto) {
            Spacer(modifier = Modifier.height(16.dp))

            SettingsGroup(
                title = "Integrations",
                items = listOf(
                    SettingsItem(
                        icon = Icons.Default.DirectionsCar,
                        title = { Text("Android Auto") },
                        description = { Text("How stations appear in your car") },
                        onClick = onNavigateToAndroidAuto
                    )
                )
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        SettingsGroup(
            title = "System",
            items = listOf(
                SettingsItem(
                    icon = Icons.Default.SystemUpdate,
                    title = { Text("Updater") },
                    description = { Text("Check for a new version of the app") },
                    onClick = onNavigateToUpdater
                ),
                SettingsItem(
                    icon = Icons.Default.Info,
                    title = { Text("About") },
                    description = { Text("Version, developer and support") },
                    onClick = onNavigateToAbout
                )
            )
        )

        Spacer(modifier = Modifier.height(24.dp))
    }
}
