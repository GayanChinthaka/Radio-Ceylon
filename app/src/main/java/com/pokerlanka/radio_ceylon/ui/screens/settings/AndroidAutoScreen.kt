package com.pokerlanka.radio_ceylon.ui.screens.settings

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pokerlanka.radio_ceylon.data.repository.AutoBrowseOrder
import com.pokerlanka.radio_ceylon.ui.components.SettingsGroup
import com.pokerlanka.radio_ceylon.ui.components.SettingsItem
import com.pokerlanka.radio_ceylon.ui.viewmodel.RadioViewModel

private const val ANDROID_AUTO_PACKAGE = "com.google.android.projection.gearhead"

@Composable
fun AndroidAutoScreen(
    viewModel: RadioViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val browseOrder by viewModel.autoBrowseOrder.collectAsState()

    val isInstalled = remember {
        try {
            context.packageManager.getPackageInfo(ANDROID_AUTO_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    SettingsScaffold(title = "Android Auto", onNavigateBack = onNavigateBack) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isInstalled) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                }
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            ) {
                Icon(
                    imageVector = if (isInstalled) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (isInstalled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = if (isInstalled) "Android Auto is ready" else "Android Auto not installed",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isInstalled) {
                            "Connect your phone to your car and pick Radio Ceylon from the media apps."
                        } else {
                            "Install Android Auto from the Play Store to browse your stations in the car."
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        SettingsGroup(
            title = "Browse order",
            items = listOf(
                SettingsItem(
                    icon = Icons.Default.Favorite,
                    title = { Text("Favourites first") },
                    description = { Text("Your bookmarked stations at the top of the car list") },
                    trailingContent = {
                        RadioButton(
                            selected = browseOrder == AutoBrowseOrder.FAVORITES_FIRST,
                            onClick = { viewModel.setAutoBrowseOrder(AutoBrowseOrder.FAVORITES_FIRST) }
                        )
                    },
                    onClick = { viewModel.setAutoBrowseOrder(AutoBrowseOrder.FAVORITES_FIRST) }
                ),
                SettingsItem(
                    icon = Icons.Default.Radio,
                    title = { Text("All stations first") },
                    description = { Text("The full station list at the top of the car list") },
                    trailingContent = {
                        RadioButton(
                            selected = browseOrder == AutoBrowseOrder.ALL_FIRST,
                            onClick = { viewModel.setAutoBrowseOrder(AutoBrowseOrder.ALL_FIRST) }
                        )
                    },
                    onClick = { viewModel.setAutoBrowseOrder(AutoBrowseOrder.ALL_FIRST) }
                )
            )
        )

        if (isInstalled) {
            Spacer(modifier = Modifier.height(16.dp))

            SettingsGroup(
                items = listOf(
                    SettingsItem(
                        icon = Icons.AutoMirrored.Filled.OpenInNew,
                        title = { Text("Open Android Auto") },
                        description = { Text("Change car settings in the Android Auto app") },
                        onClick = {
                            try {
                                val intent = context.packageManager
                                    .getLaunchIntentForPackage(ANDROID_AUTO_PACKAGE)
                                    ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                if (intent != null) context.startActivity(intent)
                            } catch (_: Exception) {
                                // Nothing sensible to do — the row simply does nothing.
                            }
                        }
                    )
                )
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Radio Ceylon uses AndroidX Media3, so the same session drives the car screen, " +
                "the notification and your headphone buttons. Testing on a phone requires " +
                "developer mode inside the Android Auto app.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(24.dp))
    }
}
