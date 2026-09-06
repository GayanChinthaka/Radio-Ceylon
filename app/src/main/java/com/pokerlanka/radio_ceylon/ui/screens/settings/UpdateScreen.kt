package com.pokerlanka.radio_ceylon.ui.screens.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pokerlanka.radio_ceylon.BuildConfig
import com.pokerlanka.radio_ceylon.ui.components.SettingsGroup
import com.pokerlanka.radio_ceylon.ui.components.SettingsItem
import com.pokerlanka.radio_ceylon.ui.viewmodel.RadioViewModel
import com.pokerlanka.radio_ceylon.utils.ReleaseInfo
import com.pokerlanka.radio_ceylon.utils.Updater
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val latest: ReleaseInfo) : UpdateUiState
    data class Available(val latest: ReleaseInfo) : UpdateUiState
    data class Failed(val message: String) : UpdateUiState
}

@Composable
fun UpdateScreen(
    viewModel: RadioViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val autoCheck by viewModel.checkForUpdates.collectAsState()
    val lastCheckTime by viewModel.lastUpdateCheckTime.collectAsState()

    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }

    fun check() {
        if (state is UpdateUiState.Checking) return
        state = UpdateUiState.Checking
        scope.launch {
            viewModel.markUpdateChecked()
            Updater.getLatestRelease().fold(
                onSuccess = { release ->
                    state = if (Updater.isUpdateAvailable(release.tagName, BuildConfig.VERSION_NAME)) {
                        UpdateUiState.Available(release)
                    } else {
                        UpdateUiState.UpToDate(release)
                    }
                },
                onFailure = { error ->
                    state = UpdateUiState.Failed(error.message ?: "Could not reach GitHub")
                }
            )
        }
    }

    // Opening the page is itself a request to know, so check straight away.
    LaunchedEffect(Unit) { check() }

    SettingsScaffold(title = "Updater", onNavigateBack = onNavigateBack) {
        StatusCard(state = state)

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = { check() },
                enabled = state !is UpdateUiState.Checking,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Check now")
            }

            val available = state as? UpdateUiState.Available
            if (available != null) {
                Button(
                    onClick = {
                        val url = available.latest.downloadUrl ?: available.latest.htmlUrl
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        } catch (_: Exception) {
                            // No browser to handle it; the release URL is still shown above.
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Download")
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        SettingsGroup(
            title = "Preferences",
            items = listOf(
                SettingsItem(
                    icon = Icons.Default.Notifications,
                    title = { Text("Check automatically") },
                    description = {
                        Text(
                            if (lastCheckTime > 0L) {
                                "Last checked ${formatTimestamp(lastCheckTime)}"
                            } else {
                                "Notify me when a new version is released"
                            }
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = autoCheck,
                            onCheckedChange = { viewModel.setCheckForUpdates(it) }
                        )
                    },
                    onClick = { viewModel.setCheckForUpdates(!autoCheck) }
                )
            )
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Updates come from github.com/GayanChinthaka/Radio-Ceylon. Download opens the " +
                "release APK in your browser — Android will ask before installing it.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun StatusCard(state: UpdateUiState) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = when (state) {
                is UpdateUiState.Available -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(26.dp)
                ) {
                    when (state) {
                        is UpdateUiState.Checking -> CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        is UpdateUiState.Available -> Icon(
                            Icons.Default.NewReleases,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                        is UpdateUiState.Failed -> Icon(
                            Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(26.dp)
                        )
                        else -> Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column {
                    Text(
                        text = when (state) {
                            is UpdateUiState.Checking -> "Checking for updates…"
                            is UpdateUiState.Available -> "Update available"
                            is UpdateUiState.UpToDate -> "You are up to date"
                            is UpdateUiState.Failed -> "Could not check"
                            UpdateUiState.Idle -> "Updater"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = when (state) {
                            is UpdateUiState.Available ->
                                "${BuildConfig.VERSION_NAME} → ${state.latest.tagName} · ${state.latest.publishedAt}"
                            is UpdateUiState.UpToDate ->
                                "Version ${BuildConfig.VERSION_NAME} is the latest release"
                            is UpdateUiState.Failed -> state.message
                            else -> "Installed version ${BuildConfig.VERSION_NAME}"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val body = (state as? UpdateUiState.Available)?.latest?.body?.takeIf { it.isNotBlank() }
            if (body != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "WHAT'S NEW",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(6.dp))
                // Release notes can be long; keep them inside their own scroller.
                Box(modifier = Modifier.height(200.dp)) {
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    )
                }
            }
        }
    }
}

private fun formatTimestamp(millis: Long): String =
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(millis))
