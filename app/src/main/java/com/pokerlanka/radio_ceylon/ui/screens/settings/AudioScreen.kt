package com.pokerlanka.radio_ceylon.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.pokerlanka.radio_ceylon.data.repository.StreamQuality
import com.pokerlanka.radio_ceylon.ui.components.SettingsGroup
import com.pokerlanka.radio_ceylon.ui.components.SettingsItem
import com.pokerlanka.radio_ceylon.ui.viewmodel.RadioViewModel

@Composable
fun AudioScreen(
    viewModel: RadioViewModel,
    onNavigateBack: () -> Unit
) {
    val quality by viewModel.streamQuality.collectAsState()
    val autoReconnect by viewModel.autoReconnect.collectAsState()
    val pauseOnUnplug by viewModel.pauseOnUnplug.collectAsState()
    val duckOnNotification by viewModel.duckOnNotification.collectAsState()

    SettingsScaffold(title = "Audio", onNavigateBack = onNavigateBack) {
        Text(
            text = "STREAM QUALITY",
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp
            ),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            QualityCard(
                quality = StreamQuality.DATA_SAVER,
                icon = Icons.Default.DataSaverOn,
                subtitle = "Smallest buffer",
                selected = quality == StreamQuality.DATA_SAVER,
                onClick = { viewModel.setStreamQuality(StreamQuality.DATA_SAVER) },
                modifier = Modifier.weight(1f)
            )
            QualityCard(
                quality = StreamQuality.AUTO,
                icon = Icons.Default.GraphicEq,
                subtitle = "Balanced",
                selected = quality == StreamQuality.AUTO,
                onClick = { viewModel.setStreamQuality(StreamQuality.AUTO) },
                modifier = Modifier.weight(1f)
            )
            QualityCard(
                quality = StreamQuality.BEST,
                icon = Icons.Default.HighQuality,
                subtitle = "Largest buffer",
                selected = quality == StreamQuality.BEST,
                onClick = { viewModel.setStreamQuality(StreamQuality.BEST) },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Say plainly what this control does and does not do — Sri Lankan stations almost all
        // publish a single fixed-bitrate stream, where a bitrate cap is simply a no-op.
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "What this actually changes",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "The buffer window always applies — it is what decides whether playback " +
                        "stutters on a weak connection. Larger buffers are steadier but slower to " +
                        "start and use more data ahead of time.\n\n" +
                        "The bitrate cap only applies to stations that offer more than one quality " +
                        "(HLS). Most stations here broadcast a single fixed-bitrate stream, so on " +
                        "those the cap does nothing.\n\n" +
                        "Buffer changes take effect the next time you start a station.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        SettingsGroup(
            title = "Playback behaviour",
            items = listOf(
                SettingsItem(
                    icon = Icons.Default.Autorenew,
                    title = { Text("Auto-reconnect") },
                    description = { Text("Retry automatically when a stream drops") },
                    trailingContent = {
                        Switch(
                            checked = autoReconnect,
                            onCheckedChange = { viewModel.setAutoReconnect(it) }
                        )
                    },
                    onClick = { viewModel.setAutoReconnect(!autoReconnect) }
                ),
                SettingsItem(
                    icon = Icons.Default.Headset,
                    title = { Text("Stop on headphone unplug") },
                    description = { Text("Stop playing when headphones are disconnected") },
                    trailingContent = {
                        Switch(
                            checked = pauseOnUnplug,
                            onCheckedChange = { viewModel.setPauseOnUnplug(it) }
                        )
                    },
                    onClick = { viewModel.setPauseOnUnplug(!pauseOnUnplug) }
                ),
                SettingsItem(
                    icon = Icons.Default.NotificationsActive,
                    title = { Text("Duck for other apps") },
                    description = { Text("Lower the volume for navigation and notifications") },
                    trailingContent = {
                        Switch(
                            checked = duckOnNotification,
                            onCheckedChange = { viewModel.setDuckOnNotification(it) }
                        )
                    },
                    onClick = { viewModel.setDuckOnNotification(!duckOnNotification) }
                )
            )
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Playback behaviour changes apply the next time a station starts.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun QualityCard(
    quality: StreamQuality,
    icon: ImageVector,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        ),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
            }
        ),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = quality.title,
                tint = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = quality.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
