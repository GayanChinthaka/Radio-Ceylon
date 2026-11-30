package com.pokerlanka.radio_ceylon.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Vibration

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import java.util.Calendar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pokerlanka.radio_ceylon.data.repository.ChannelLayout
import com.pokerlanka.radio_ceylon.ui.components.ChannelCard
import com.pokerlanka.radio_ceylon.ui.components.ChannelListItem
import com.pokerlanka.radio_ceylon.ui.components.MiniPlayer
import com.pokerlanka.radio_ceylon.ui.components.SleepTimerDialog
import com.pokerlanka.radio_ceylon.ui.viewmodel.PlaybackStatus
import com.pokerlanka.radio_ceylon.ui.viewmodel.RadioViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: RadioViewModel,
    onNavigateToAlarm: () -> Unit,
    onNavigateToRemoteControl: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToAbout: () -> Unit
) {
    val channels by viewModel.channels.collectAsState()
    val favorites by viewModel.favoriteChannels.collectAsState()
    val currentChannel by viewModel.currentPlayingChannel.collectAsState()
    val playbackStatus by viewModel.playbackStatus.collectAsState()
    val volume by viewModel.volume.collectAsState()
    val sleepTimerSeconds by viewModel.sleepTimerSeconds.collectAsState()
    val alarmConfig by viewModel.alarmConfig.collectAsState()
    val channelLayout by viewModel.channelLayout.collectAsState()
    val gridColumns by viewModel.gridColumns.collectAsState()
    val savedTabIndex by viewModel.lastTabIndex.collectAsState()
    val remoteState by viewModel.remoteState.collectAsState()

    var selectedTabIndex by remember { mutableIntStateOf(savedTabIndex ?: 0) }
    var showMenu by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showActiveAlarmDialog by remember { mutableStateOf(false) }

    // The stored tab arrives a frame or two after the first composition (savedTabIndex is null
    // until then), so adopt it once when it is actually loaded.
    var hasAdoptedSavedTab by remember { mutableStateOf(false) }
    LaunchedEffect(savedTabIndex) {
        val stored = savedTabIndex ?: return@LaunchedEffect
        if (!hasAdoptedSavedTab) {
            selectedTabIndex = stored
            hasAdoptedSavedTab = true
        }
    }

    fun selectTab(index: Int) {
        selectedTabIndex = index
        hasAdoptedSavedTab = true
        viewModel.setLastTabIndex(index)
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Radio,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = "Radio Ceylon",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.5.sp
                                    )
                                )
                            }
                            if (remoteState.role == com.pokerlanka.radio_ceylon.remote.RemoteRole.CONTROLLER) {
                                val subtitle = if (remoteState.isConnected) {
                                    "Controlling ${remoteState.peerDeviceName ?: "remote device"}"
                                } else {
                                    "Connecting to ${remoteState.peerDeviceName ?: "device"}..."
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = if (remoteState.isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.Normal
                                    )
                                )
                            } else if (remoteState.role == com.pokerlanka.radio_ceylon.remote.RemoteRole.HOST) {
                                val subtitle = if (remoteState.isConnected) {
                                    "${remoteState.peerDeviceName ?: "A device"} connected"
                                } else {
                                    "Host mode (Code: ${remoteState.pairingCode ?: ""})"
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = if (remoteState.isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.Normal
                                    )
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    actions = {
                        if (alarmConfig.isEnabled) {
                            IconButton(onClick = { showActiveAlarmDialog = true }) {
                                Icon(
                                    imageVector = Icons.Default.Alarm,
                                    contentDescription = "Active Alarm",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = { showSleepTimerDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Bedtime,
                                contentDescription = "Sleep Timer",
                                tint = if (sleepTimerSeconds != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                            )
                        }
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Menu",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Remote Control") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Cast,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onNavigateToRemoteControl()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Alarm") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Alarm,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onNavigateToAlarm()
                                }
                            )

                            DropdownMenuItem(
                                text = { Text("Settings") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onNavigateToSettings()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("About") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onNavigateToAbout()
                                }
                            )
                        }
                    }
                )

                // Tabs: All Channels vs Bookmarks
                TabRow(
                    selectedTabIndex = selectedTabIndex,
                    containerColor = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.primary,
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTabIndex]),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                ) {
                    Tab(
                        selected = selectedTabIndex == 0,
                        onClick = { selectTab(0) },
                        text = {
                            Text(
                                text = "All Stations (${channels.size})",
                                fontWeight = if (selectedTabIndex == 0) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    )
                    Tab(
                        selected = selectedTabIndex == 1,
                        onClick = { selectTab(1) },
                        text = {
                            Text(
                                text = "Favorites (${favorites.size})",
                                fontWeight = if (selectedTabIndex == 1) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            val displayedList = if (selectedTabIndex == 0) channels else favorites

            if (displayedList.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize().padding(32.dp)
                ) {
                    Text(
                        text = if (selectedTabIndex == 1) "No favorite stations yet.\nTap the heart icon on any station to bookmark it!" else "No radio stations found.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            } else {
                val isPlayingAny = currentChannel != null && playbackStatus != PlaybackStatus.IDLE
                val isRemoteControlling = remoteState.role == com.pokerlanka.radio_ceylon.remote.RemoteRole.CONTROLLER && remoteState.isConnected
                val listContentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 16.dp,
                    bottom = if (isPlayingAny) 140.dp else 24.dp
                )

                when (channelLayout) {
                    ChannelLayout.GRID -> LazyVerticalGrid(
                        columns = GridCells.Fixed(gridColumns),
                        contentPadding = listContentPadding,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(displayedList, key = { it.id }) { channel ->
                            ChannelCard(
                                channel = channel,
                                isPlaying = currentChannel?.id == channel.id,
                                playbackStatus = playbackStatus,
                                onCardClick = { viewModel.playChannel(channel) },
                                onBookmarkClick = { viewModel.toggleBookmark(channel.id) },
                                isRemoteControlling = isRemoteControlling
                            )
                        }
                    }

                    ChannelLayout.LIST -> LazyColumn(
                        contentPadding = listContentPadding,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(displayedList, key = { it.id }) { channel ->
                            ChannelListItem(
                                channel = channel,
                                isPlaying = currentChannel?.id == channel.id,
                                playbackStatus = playbackStatus,
                                onCardClick = { viewModel.playChannel(channel) },
                                onBookmarkClick = { viewModel.toggleBookmark(channel.id) }
                            )
                        }
                    }
                }
            }

            // Bottom Mini Player Bar (docked edge-to-edge with 30dp top corners matching Flutter)
            AnimatedVisibility(
                visible = currentChannel != null && playbackStatus != PlaybackStatus.IDLE,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                val activeChannel = currentChannel
                if (activeChannel != null) {
                    MiniPlayer(
                        currentChannel = activeChannel,
                        playbackStatus = playbackStatus,
                        volume = volume,
                        sleepTimerSeconds = sleepTimerSeconds,
                        onPlayPauseClick = {
                            viewModel.stopPlayback()
                        },
                        onVolumeChange = { viewModel.setVolume(it) },
                        onSleepTimerClick = { showSleepTimerDialog = true }
                    )
                }
            }
        }
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            activeTimerSeconds = sleepTimerSeconds,
            onSetMinutes = { viewModel.startSleepTimer(it) },
            onCancelTimer = { viewModel.cancelSleepTimer() },
            onDismiss = { showSleepTimerDialog = false }
        )
    }

    if (showActiveAlarmDialog && alarmConfig.isEnabled) {
        val channelName = remember(alarmConfig.channelId, channels) {
            channels.firstOrNull { it.id == alarmConfig.channelId }?.name ?: "Radio Station"
        }
        val formattedTime = remember(alarmConfig.timeInMillis) {
            if (alarmConfig.timeInMillis > 0) {
                val cal = Calendar.getInstance().apply { timeInMillis = alarmConfig.timeInMillis }
                val hour = cal.get(Calendar.HOUR_OF_DAY)
                val minute = cal.get(Calendar.MINUTE)
                val amPm = if (hour >= 12) "PM" else "AM"
                val hour12 = if (hour % 12 == 0) 12 else hour % 12
                String.format("%02d:%02d %s", hour12, minute, amPm)
            } else {
                "Alarm"
            }
        }

        AlertDialog(
            onDismissRequest = { showActiveAlarmDialog = false },
            icon = {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Alarm,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            },
            title = {
                Text(
                    text = "Active Alarm",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = formattedTime,
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Radio,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = channelName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (alarmConfig.vibrate) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Vibration,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Vibration enabled",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showActiveAlarmDialog = false
                        onNavigateToAlarm()
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Change Alarm", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        viewModel.cancelAlarm()
                        showActiveAlarmDialog = false
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                ) {
                    Text("Turn Off")
                }
            },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}
