package com.pokerlanka.radio_ceylon.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.pokerlanka.radio_ceylon.data.model.Channel
import com.pokerlanka.radio_ceylon.ui.viewmodel.RadioViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun EditChannelsScreen(
    viewModel: RadioViewModel,
    onNavigateBack: () -> Unit
) {
    val channels by viewModel.channels.collectAsState()

    // Local mutable list for silky smooth drag and drop reordering
    val localChannels = remember { mutableStateListOf<Channel>().apply { addAll(channels) } }

    var showAddDialog by remember { mutableStateOf(false) }
    var channelToEdit by remember { mutableStateOf<Channel?>(null) }
    var channelToDelete by remember { mutableStateOf<Channel?>(null) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }

    // Drag-and-drop state
    var draggingItemKey by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current

    // Sync localChannels with ViewModel when not dragging
    LaunchedEffect(channels) {
        if (draggingItemKey == null) {
            localChannels.clear()
            localChannels.addAll(channels)
        }
    }

    // Helper to check target items and swap smoothly across any number of items
    fun checkAndSwapItems() {
        val currentKey = draggingItemKey ?: return
        val draggedIndex = localChannels.indexOfFirst { it.id == currentKey }
        if (draggedIndex == -1) return

        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val draggedInfo = visibleItems.firstOrNull { it.key == currentKey } ?: return
        val draggedCenter = draggedInfo.offset + (draggedInfo.size / 2f) + dragOffsetY

        val targetItem = if (dragOffsetY > 0) {
            visibleItems
                .filter { it.index > draggedIndex && draggedCenter > it.offset + (it.size / 2f) }
                .maxByOrNull { it.index }
        } else if (dragOffsetY < 0) {
            visibleItems
                .filter { it.index < draggedIndex && draggedCenter < it.offset + (it.size / 2f) }
                .minByOrNull { it.index }
        } else {
            null
        }

        if (targetItem != null) {
            val targetIndex = localChannels.indexOfFirst { it.id == targetItem.key }
            if (targetIndex != -1 && targetIndex != draggedIndex) {
                val offsetDiff = targetItem.offset - draggedInfo.offset
                dragOffsetY -= offsetDiff
                val item = localChannels.removeAt(draggedIndex)
                localChannels.add(targetIndex, item)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    // Auto-scroll when dragged near top or bottom edges of the list
    LaunchedEffect(draggingItemKey) {
        while (draggingItemKey != null) {
            val currentKey = draggingItemKey ?: break
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            val draggedInfo = visibleItems.firstOrNull { it.key == currentKey }
            if (draggedInfo != null) {
                val draggedTop = draggedInfo.offset + dragOffsetY
                val draggedBottom = draggedTop + draggedInfo.size
                val viewportStart = listState.layoutInfo.viewportStartOffset.toFloat()
                val viewportEnd = listState.layoutInfo.viewportEndOffset.toFloat()
                val scrollThreshold = 100f

                val scrollDelta = when {
                    draggedTop < viewportStart + scrollThreshold -> {
                        val factor = ((viewportStart + scrollThreshold - draggedTop) / scrollThreshold).coerceIn(0.2f, 2.5f)
                        -12f * factor
                    }
                    draggedBottom > viewportEnd - scrollThreshold -> {
                        val factor = ((draggedBottom - (viewportEnd - scrollThreshold)) / scrollThreshold).coerceIn(0.2f, 2.5f)
                        12f * factor
                    }
                    else -> 0f
                }

                if (scrollDelta != 0f) {
                    val consumed = listState.scrollBy(scrollDelta)
                    dragOffsetY += consumed
                    checkAndSwapItems()
                }
            }
            delay(16)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Manage Channels", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showResetConfirmDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = "Restore Defaults",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Channel")
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        if (localChannels.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Radio,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "No stations available",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Add a custom station with '+' or restore default stations.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel.restoreDefaults() },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Restore Default Stations")
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                itemsIndexed(localChannels, key = { _, channel -> channel.id }) { index, channel ->
                    val isDragging = channel.id == draggingItemKey

                    val itemModifier = if (isDragging) {
                        Modifier
                            .zIndex(1f)
                            .graphicsLayer {
                                translationY = dragOffsetY
                                shadowElevation = 24.dp.toPx()
                                shape = RoundedCornerShape(16.dp)
                                clip = false
                            }
                    } else {
                        Modifier
                            .zIndex(0f)
                            .animateItemPlacement()
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(itemModifier)
                            .padding(vertical = 6.dp)
                    ) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isDragging)
                                    MaterialTheme.colorScheme.secondaryContainer
                                else
                                    MaterialTheme.colorScheme.surfaceVariant
                            ),
                            elevation = CardDefaults.cardElevation(
                                defaultElevation = if (isDragging) 8.dp else 0.dp
                            ),
                            border = if (isDragging)
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            else
                                null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)
                        ) {
                            // Drag handle — touch and drag to reorder immediately
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .pointerInput(channel.id) {
                                        detectDragGestures(
                                            onDragStart = {
                                                draggingItemKey = channel.id
                                                dragOffsetY = 0f
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetY += dragAmount.y
                                                checkAndSwapItems()
                                            },
                                            onDragEnd = {
                                                if (draggingItemKey != null) {
                                                    viewModel.reorderChannels(localChannels.toList())
                                                }
                                                draggingItemKey = null
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                if (draggingItemKey != null) {
                                                    localChannels.clear()
                                                    localChannels.addAll(channels)
                                                }
                                                draggingItemKey = null
                                                dragOffsetY = 0f
                                            }
                                        )
                                    }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DragHandle,
                                    contentDescription = "Reorder",
                                    tint = if (isDragging)
                                        MaterialTheme.colorScheme.primary
                                    else
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surface)
                            ) {
                                if (!channel.logo.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(channel.logo)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = channel.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Radio,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.name,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (channel.isCustom) "Custom Station" else "Default Station",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (channel.isCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Edit action
                            IconButton(
                                onClick = { channelToEdit = channel },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = "Edit",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            // Delete action
                            IconButton(
                                onClick = { channelToDelete = channel },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showAddDialog) {
        ChannelFormDialog(
            title = "Add Custom Station",
            initialName = "",
            initialUrl = "",
            initialLogo = "",
            onConfirm = { name, url, logo ->
                viewModel.addCustomChannel(name, url, logo)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false }
        )
    }

    if (channelToEdit != null) {
        val editing = channelToEdit!!
        ChannelFormDialog(
            title = "Edit Station",
            initialName = editing.name,
            initialUrl = editing.url,
            initialLogo = editing.logo ?: "",
            onConfirm = { name, url, logo ->
                viewModel.updateChannel(editing.id, name, url, logo)
                channelToEdit = null
            },
            onDismiss = { channelToEdit = null }
        )
    }

    if (channelToDelete != null) {
        val deleting = channelToDelete!!
        AlertDialog(
            onDismissRequest = { channelToDelete = null },
            title = { Text("Delete Station", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (deleting.isCustom) {
                        "Are you sure you want to delete '${deleting.name}'?"
                    } else {
                        "Are you sure you want to remove '${deleting.name}'? You can restore default stations anytime using the Restore button at the top."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteChannel(deleting.id)
                        channelToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { channelToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            title = { Text("Restore Default Stations", fontWeight = FontWeight.Bold) },
            text = { Text("Are you sure you want to reset all stations to default? Any custom channels will be preserved.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.restoreDefaults()
                        showResetConfirmDialog = false
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun ChannelFormDialog(
    title: String,
    initialName: String,
    initialUrl: String,
    initialLogo: String,
    onConfirm: (name: String, url: String, logo: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf(initialUrl) }
    var logo by remember { mutableStateOf(initialLogo) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Station Name *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Stream URL (e.g. mp3/aac) *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = logo,
                    onValueChange = { logo = it },
                    label = { Text("Logo Image URL (Optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank() && url.isNotBlank()) {
                        onConfirm(name.trim(), url.trim(), logo.trim().takeIf { it.isNotBlank() })
                    }
                },
                enabled = name.isNotBlank() && url.isNotBlank(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
