package io.github.joroizin.callrecorder.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joroizin.callrecorder.R
import io.github.joroizin.callrecorder.app
import io.github.joroizin.callrecorder.data.AudioTechnicalMetadata
import io.github.joroizin.callrecorder.data.Direction
import io.github.joroizin.callrecorder.data.Recording
import io.github.joroizin.callrecorder.data.RecordingMetadataFormatter
import io.github.joroizin.callrecorder.data.RecordingMetadataReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingsScreen(status: SetupStatus, onStatusChanged: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val scope = rememberCoroutineScope()
    val recordings by app.store.recordings.collectAsStateWithLifecycle()
    val settings by app.settings.flow.collectAsStateWithLifecycle()
    val scanning by app.scanning.collectAsStateWithLifecycle()

    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var expandedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingDelete by remember { mutableStateOf<Recording?>(null) }
    var pendingExport by remember { mutableStateOf<Recording?>(null) }
    var inspectingMetadata by remember { mutableStateOf<Recording?>(null) }

    val player = remember { PlayerController() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(recordings) {
        val playing = player.currentId
        if (playing != null && recordings.none { it.id == playing }) player.release()
    }
    LaunchedEffect(player.isPlaying) {
        while (player.isPlaying) {
            player.tick()
            delay(200)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/*")
    ) { uri ->
        val recording = pendingExport
        pendingExport = null
        if (uri != null && recording != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)!!.use { out ->
                            context.contentResolver.openInputStream(recording.contentUri)!!.use { it.copyTo(out) }
                        }
                    }.isSuccess
                }
                Toast.makeText(context, if (ok) "Copy saved" else "Could not save copy", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val filtered = remember(recordings, query) {
        val q = query.trim()
        if (q.isEmpty()) recordings
        else recordings.filter { it.title.contains(q, ignoreCase = true) || it.number?.contains(q) == true }
    }
    val grouped = remember(filtered) { filtered.groupBy { startOfDay(it.startedAt) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searching) {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Name or number") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    } else {
                        Text("Recall")
                    }
                },
                actions = {
                    if (searching) {
                        IconButton(onClick = { searching = false; query = "" }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Close search")
                        }
                    } else {
                        if (status.hasRecordingsAccess) {
                            IconButton(
                                onClick = { app.syncRecordingsAsync() },
                                enabled = !scanning,
                            ) {
                                Icon(painterResource(R.drawable.ic_refresh), contentDescription = "Sync recordings")
                            }
                        }
                        if (recordings.isNotEmpty()) {
                            IconButton(onClick = { searching = true }) {
                                Icon(painterResource(R.drawable.ic_search), contentDescription = "Search")
                            }
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            if (scanning) {
                item(key = "scanning") { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            }
            if (!status.ready || (!status.complete && !settings.hideSetupHints)) {
                item(key = "setup") {
                    SetupCard(
                        status = status,
                        onStatusChanged = onStatusChanged,
                        showCompleted = false,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        onDismiss = { app.settings.update { it.copy(hideSetupHints = true) } },
                    )
                }
            }
            if (filtered.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        when {
                            recordings.isNotEmpty() -> "No recordings match “${query.trim()}”."
                            !status.ready -> "Connect your GrapheneOS Recordings/CallRecordings folder above to see your calls."
                            scanning -> "Scanning Recordings/CallRecordings…"
                            else -> "No call recordings found in Recordings/CallRecordings yet."
                        }
                    )
                }
            }
            grouped.forEach { (day, list) ->
                item(key = "day-$day") {
                    Text(
                        text = dayLabel(day),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
                    )
                }
                items(list, key = { it.id }) { recording ->
                    RecordingRow(
                        recording = recording,
                        expanded = expandedId == recording.id,
                        player = player,
                        onToggleExpanded = {
                            expandedId = if (expandedId == recording.id) null else recording.id
                        },
                        onShowMetadata = { inspectingMetadata = recording },
                        onShare = { shareRecording(context, recording) },
                        onExport = {
                            pendingExport = recording
                            exportLauncher.launch(recording.fileName)
                        },
                        onDelete = { pendingDelete = recording },
                    )
                }
            }
        }
    }

    inspectingMetadata?.let { recording ->
        RecordingMetadataDialog(
            recording = recording,
            onDismiss = { inspectingMetadata = null },
        )
    }

    pendingDelete?.let { recording ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete recording?") },
            text = {
                Text("Remove ${recording.title} from Recall? You can also delete the file from Recordings/CallRecordings.")
            },
            confirmButton = {
                TextButton(onClick = {
                    if (player.currentId == recording.id) player.release()
                    scope.launch(Dispatchers.IO) {
                        runCatching { DocumentsContract.deleteDocument(context.contentResolver, recording.contentUri) }
                        app.store.delete(recording.id)
                    }
                    pendingDelete = null
                }) { Text("Delete file") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        if (player.currentId == recording.id) player.release()
                        app.store.delete(recording.id)
                        pendingDelete = null
                    }) { Text("Remove only") }
                    TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
                }
            },
        )
    }
}

@Composable
private fun EmptyState(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
    )
}

@Composable
private fun RecordingRow(
    recording: Recording,
    expanded: Boolean,
    player: PlayerController,
    onToggleExpanded: () -> Unit,
    onShowMetadata: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (expanded) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent)
    ) {
        ListItem(
            modifier = Modifier.clickable(onClick = onToggleExpanded),
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(
                            when (recording.direction) {
                                Direction.INCOMING -> R.drawable.ic_call_in
                                Direction.OUTGOING -> R.drawable.ic_call_out
                                Direction.UNKNOWN -> R.drawable.ic_phone
                            }
                        ),
                        contentDescription = when (recording.direction) {
                            Direction.INCOMING -> "Incoming call"
                            Direction.OUTGOING -> "Outgoing call"
                            Direction.UNKNOWN -> "Call"
                        },
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            headlineContent = { Text(recording.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                val time = DateFormat.getTimeFormat(context).format(Date(recording.startedAt))
                val number = recording.number?.takeIf { recording.name != null }
                Text(
                    listOfNotNull(time, formatDuration(recording.durationMs), number).joinToString("  ·  "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                PlayerBar(recording, player)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TextButton(onClick = onShowMetadata) {
                        Icon(painterResource(R.drawable.ic_info), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Info")
                    }
                    TextButton(onClick = onShare) {
                        Icon(painterResource(R.drawable.ic_share), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share")
                    }
                    TextButton(onClick = onExport) {
                        Icon(painterResource(R.drawable.ic_save), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save")
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onDelete) {
                        Icon(painterResource(R.drawable.ic_delete), contentDescription = "Delete")
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingMetadataDialog(
    recording: Recording,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var tech by remember(recording.id) { mutableStateOf<AudioTechnicalMetadata?>(null) }
    var loading by remember(recording.id) { mutableStateOf(true) }

    LaunchedEffect(recording.id) {
        loading = true
        tech = withContext(Dispatchers.IO) { RecordingMetadataReader.read(context, recording) }
        loading = false
    }

    val fields = remember(recording, tech) {
        RecordingMetadataFormatter.buildFields(recording, tech)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recording metadata") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Text("Reading audio format…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                fields.forEach { field ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = field.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = field.value,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        dismissButton = {
            TextButton(onClick = {
                val plain = RecordingMetadataFormatter.formatAsPlainText(fields)
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Recording metadata", plain))
                Toast.makeText(context, "Metadata copied", Toast.LENGTH_SHORT).show()
            }) { Text("Copy") }
        },
    )
}

@Composable
private fun PlayerBar(recording: Recording, player: PlayerController) {
    val context = LocalContext.current
    val isCurrent = player.currentId == recording.id
    val playing = isCurrent && player.isPlaying
    val duration = (if (isCurrent && player.durationMs > 0) player.durationMs.toLong() else recording.durationMs)
        .coerceAtLeast(1L)
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val position = when {
        dragging -> dragValue
        isCurrent -> player.positionMs.toFloat()
        else -> 0f
    }.coerceIn(0f, duration.toFloat())

    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledIconButton(onClick = { player.toggle(context, recording.id, recording.contentUri) }) {
            Icon(
                painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = if (playing) "Pause" else "Play",
            )
        }
        Spacer(Modifier.width(8.dp))
        Slider(
            value = position,
            valueRange = 0f..duration.toFloat(),
            enabled = isCurrent,
            onValueChange = {
                dragging = true
                dragValue = it
            },
            onValueChangeFinished = {
                player.seekTo(recording.id, dragValue.toInt())
                dragging = false
            },
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            "${formatDuration(position.toLong())} / ${formatDuration(duration)}",
            style = MaterialTheme.typography.labelMedium,
        )
        TextButton(onClick = { player.cycleSpeed() }) {
            val label = if (player.playbackSpeed % 1f == 0f) "${player.playbackSpeed.toInt()}x" else "${player.playbackSpeed}x"
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun shareRecording(context: Context, recording: Recording) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(recording.mimeType.ifBlank { "audio/*" })
        .putExtra(Intent.EXTRA_STREAM, recording.contentUri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Share recording"))
}

private fun formatDuration(ms: Long): String = DateUtils.formatElapsedTime((ms / 1000L).coerceAtLeast(0L))

private fun startOfDay(time: Long): Long {
    val calendar = java.util.Calendar.getInstance()
    calendar.timeInMillis = time
    calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
    calendar.set(java.util.Calendar.MINUTE, 0)
    calendar.set(java.util.Calendar.SECOND, 0)
    calendar.set(java.util.Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

private fun dayLabel(day: Long): String = when {
    DateUtils.isToday(day) -> "Today"
    DateUtils.isToday(day + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL).format(Date(day))
}
