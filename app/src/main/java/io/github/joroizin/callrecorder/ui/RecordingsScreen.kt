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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joroizin.callrecorder.R
import io.github.joroizin.callrecorder.ai.ProcessingUiState
import io.github.joroizin.callrecorder.ai.SearchHit
import io.github.joroizin.callrecorder.app
import io.github.joroizin.callrecorder.data.AiStatus
import io.github.joroizin.callrecorder.data.Direction
import io.github.joroizin.callrecorder.data.Recording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingsScreen(
    status: SetupStatus,
    onStatusChanged: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.app
    val scope = rememberCoroutineScope()
    val recordings by app.store.recordings.collectAsStateWithLifecycle()
    val settings by app.settings.flow.collectAsStateWithLifecycle()
    val processing by app.coordinator.state.collectAsStateWithLifecycle()

    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var smartSearching by remember { mutableStateOf(false) }
    var searchHits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var expandedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingDelete by remember { mutableStateOf<Recording?>(null) }
    var pendingExport by remember { mutableStateOf<Recording?>(null) }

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

    // Two-stage Smart Search: instant lexical pass followed by debounced semantic/AI search.
    LaunchedEffect(query, recordings) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            searchHits = emptyList()
            smartSearching = false
            return@LaunchedEffect
        }
        searchHits = app.coordinator.smartSearch(trimmed, useAiSemantic = false)
        if (settings.hasEmbedModel || settings.hasLlmModel) {
            smartSearching = true
            delay(350)
            searchHits = app.coordinator.smartSearch(trimmed, useAiSemantic = true)
            smartSearching = false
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

    val grouped = remember(recordings) { recordings.groupBy { startOfDay(it.startedAt) } }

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
                            placeholder = { Text("Smart search in plain language…") },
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
                        Text("Call Notes")
                    }
                },
                actions = {
                    if (searching) {
                        if (smartSearching) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.padding(end = 8.dp).size(18.dp),
                            )
                        }
                        IconButton(onClick = { searching = false; query = "" }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Close search")
                        }
                    } else {
                        if (status.hasRecordingsAccess) {
                            IconButton(
                                onClick = { app.coordinator.syncRecordingsAsync() },
                                enabled = !processing.scanning,
                            ) {
                                Icon(painterResource(R.drawable.ic_refresh), contentDescription = "Sync recordings")
                            }
                        }
                        if (recordings.isNotEmpty()) {
                            IconButton(onClick = { searching = true }) {
                                Icon(painterResource(R.drawable.ic_search), contentDescription = "Smart search")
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
            if (processing.scanning) {
                item(key = "scanning") {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            if (processing.isBusy) {
                item(key = "ai-busy") {
                    ProcessingBanner(processing, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
            }

            if (!status.ready || (!status.complete && !settings.hideSetupHints)) {
                item(key = "setup") {
                    SetupCard(
                        status = status,
                        onStatusChanged = onStatusChanged,
                        showCompleted = false,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        onOpenAiSettings = onOpenSettings,
                        onDismiss = { app.settings.update { it.copy(hideSetupHints = true) } },
                    )
                }
            }

            val trimmedQuery = query.trim()
            if (trimmedQuery.isNotEmpty()) {
                if (searchHits.isEmpty()) {
                    item(key = "no-hits") {
                        EmptyState(
                            if (smartSearching) "Searching transcripts and summaries…"
                            else "No calls match “$trimmedQuery”."
                        )
                    }
                } else {
                    item(key = "hits-header") {
                        Text(
                            text = "${searchHits.size} Smart Search match${if (searchHits.size == 1) "" else "es"}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(searchHits, key = { "hit-${it.recording.id}" }) { hit ->
                        SearchHitCard(
                            hit = hit,
                            expanded = expandedId == hit.recording.id,
                            player = player,
                            canProcessAi = settings.hasWhisperModel || (!hit.recording.transcript.isNullOrBlank() && settings.hasLlmModel),
                            onToggleExpanded = {
                                expandedId = if (expandedId == hit.recording.id) null else hit.recording.id
                            },
                            onJumpToMatch = { tsMs ->
                                expandedId = hit.recording.id
                                player.playFrom(context, hit.recording.id, hit.recording.contentUri, tsMs.toInt())
                            },
                            onProcessAi = { app.coordinator.enqueueRecording(hit.recording.id) },
                            onOpenAiSettings = onOpenSettings,
                            onCopyNotes = { copyNotes(context, hit.recording) },
                            onShare = { shareRecording(context, hit.recording) },
                            onExport = {
                                pendingExport = hit.recording
                                exportLauncher.launch(hit.recording.fileName)
                            },
                            onDelete = { pendingDelete = hit.recording },
                        )
                    }
                }
            } else {
                if (recordings.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            when {
                                !status.ready -> "Connect your GrapheneOS Recordings/CallRecordings folder above to see your calls."
                                processing.scanning -> "Scanning Recordings/CallRecordings…"
                                else -> "No call recordings found in Recordings/CallRecordings yet. Record a call in the GrapheneOS Phone app, then tap refresh."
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
                            canProcessAi = settings.hasWhisperModel || (!recording.transcript.isNullOrBlank() && settings.hasLlmModel),
                            onToggleExpanded = {
                                expandedId = if (expandedId == recording.id) null else recording.id
                            },
                            onProcessAi = { app.coordinator.enqueueRecording(recording.id) },
                            onOpenAiSettings = onOpenSettings,
                            onCopyNotes = { copyNotes(context, recording) },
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
    }

    pendingDelete?.let { recording ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete recording?") },
            text = {
                Text(
                    "Remove ${recording.title} from Call Notes? You can also delete the underlying file from Recordings/CallRecordings."
                )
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
                    }) { Text("Remove note only") }
                    TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
                }
            },
        )
    }
}

@Composable
private fun ProcessingBanner(state: ProcessingUiState, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = state.activeTitle ?: "Processing call",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val queueSuffix = if (state.queuedCount > 0) " · ${state.queuedCount} queued" else ""
                Text(
                    text = (state.activeStage ?: "Running local AI…") + queueSuffix,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun SearchHitCard(
    hit: SearchHit,
    expanded: Boolean,
    player: PlayerController,
    canProcessAi: Boolean,
    onToggleExpanded: () -> Unit,
    onJumpToMatch: (Long) -> Unit,
    onProcessAi: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onCopyNotes: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        RecordingRow(
            recording = hit.recording,
            expanded = expanded,
            player = player,
            canProcessAi = canProcessAi,
            highlightSnippet = hit.snippet,
            matchBadge = hit.reason.label,
            matchedTimestampMs = hit.matchedTimestampMs,
            onJumpToMatch = onJumpToMatch,
            onToggleExpanded = onToggleExpanded,
            onProcessAi = onProcessAi,
            onOpenAiSettings = onOpenAiSettings,
            onCopyNotes = onCopyNotes,
            onShare = onShare,
            onExport = onExport,
            onDelete = onDelete,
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
    canProcessAi: Boolean,
    highlightSnippet: String? = null,
    matchBadge: String? = null,
    matchedTimestampMs: Long? = null,
    onJumpToMatch: ((Long) -> Unit)? = null,
    onToggleExpanded: () -> Unit,
    onProcessAi: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onCopyNotes: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var showFullTranscript by rememberSaveable(recording.id) { mutableStateOf(false) }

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
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val time = DateFormat.getTimeFormat(context).format(Date(recording.startedAt))
                    val number = recording.number?.takeIf { recording.name != null }
                    val lang = recording.language?.uppercase(Locale.US)
                    Text(
                        listOfNotNull(time, formatDuration(recording.durationMs), lang, number).joinToString("  ·  "),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val previewText = highlightSnippet ?: recording.summary
                    if (!previewText.isNullOrBlank()) {
                        Text(
                            text = previewText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (matchBadge != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = matchBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                            if (matchedTimestampMs != null && onJumpToMatch != null) {
                                AssistChip(
                                    onClick = { onJumpToMatch(matchedTimestampMs) },
                                    label = { Text("Play ${formatDuration(matchedTimestampMs)}") },
                                )
                            }
                        }
                    }
                }
            },
            trailingContent = {
                when (recording.aiStatus) {
                    AiStatus.TRANSCRIBING, AiStatus.SUMMARIZING, AiStatus.EMBEDDING ->
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    AiStatus.READY -> if (!recording.summary.isNullOrBlank() || !recording.transcript.isNullOrBlank()) {
                        Icon(
                            painterResource(R.drawable.ic_sparkle),
                            contentDescription = "AI notes ready",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    AiStatus.FAILED -> Icon(
                        painterResource(R.drawable.ic_warning),
                        contentDescription = "AI processing error",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    AiStatus.PENDING -> Unit
                }
            },
        )

        AnimatedVisibility(visible = expanded) {
            Column(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PlayerBar(recording, player)

                AiNotesCard(
                    recording = recording,
                    player = player,
                    canProcessAi = canProcessAi,
                    showFullTranscript = showFullTranscript,
                    onToggleFullTranscript = { showFullTranscript = !showFullTranscript },
                    onSeekSegment = { startMs ->
                        player.playFrom(context, recording.id, recording.contentUri, startMs.toInt())
                    },
                    onProcessAi = onProcessAi,
                    onOpenAiSettings = onOpenAiSettings,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (!recording.summary.isNullOrBlank() || !recording.transcript.isNullOrBlank()) {
                        TextButton(onClick = onCopyNotes) {
                            Text("Copy notes")
                        }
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
                    TextButton(onClick = onDelete) {
                        Icon(painterResource(R.drawable.ic_delete), null, Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun AiNotesCard(
    recording: Recording,
    player: PlayerController,
    canProcessAi: Boolean,
    showFullTranscript: Boolean,
    onToggleFullTranscript: () -> Unit,
    onSeekSegment: (Long) -> Unit,
    onProcessAi: () -> Unit,
    onOpenAiSettings: () -> Unit,
) {
    val hasTranscript = !recording.transcript.isNullOrBlank()
    val hasSummary = !recording.summary.isNullOrBlank()
    val busy = recording.aiStatus in setOf(AiStatus.TRANSCRIBING, AiStatus.SUMMARIZING, AiStatus.EMBEDDING)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_sparkle),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Local AI Notes", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (busy) {
                    Text(
                        text = when (recording.aiStatus) {
                            AiStatus.TRANSCRIBING -> "Transcribing…"
                            AiStatus.SUMMARIZING -> "Summarizing…"
                            AiStatus.EMBEDDING -> "Indexing…"
                            else -> ""
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (canProcessAi && (!hasTranscript || !hasSummary || recording.aiStatus == AiStatus.FAILED)) {
                    FilledTonalButton(onClick = onProcessAi) {
                        Text(
                            when {
                                !hasTranscript -> "Transcribe & summarize"
                                !hasSummary -> "Summarize"
                                else -> "Retry"
                            }
                        )
                    }
                } else if (!canProcessAi && !hasTranscript) {
                    TextButton(onClick = onOpenAiSettings) { Text("Add AI models") }
                }
            }

            if (recording.aiStatus == AiStatus.FAILED && !recording.aiError.isNullOrBlank()) {
                Text(
                    text = recording.aiError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (hasSummary) {
                Text(recording.summary, style = MaterialTheme.typography.bodyMedium)
                if (recording.keyPoints.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        recording.keyPoints.forEach { point ->
                            Text(
                                text = "• $point",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else if (!hasTranscript && !busy) {
                Text(
                    text = if (canProcessAi) {
                        "Tap “Transcribe & summarize” to generate offline notes and enable Smart Search for this call."
                    } else {
                        "Import a local Whisper model (and optional GGUF LLM + embedding model) in Settings to transcribe and summarize calls offline."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (hasTranscript) {
                val segments = recording.segments
                val visibleSegments = if (showFullTranscript) segments else segments.take(4)
                TextButton(
                    onClick = onToggleFullTranscript,
                    modifier = Modifier.align(Alignment.Start),
                ) {
                    Text(
                        if (showFullTranscript) "Hide transcript"
                        else "Transcript (${if (segments.isNotEmpty()) "${segments.size} segments" else "full"})"
                    )
                }
                if (segments.isNotEmpty() && (showFullTranscript || !hasSummary)) {
                    val activePosMs = if (player.currentId == recording.id) player.positionMs.toLong() else -1L
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        visibleSegments.forEach { seg ->
                            val isCurrentSeg = activePosMs in seg.startMs..seg.endMs.coerceAtLeast(seg.startMs + 1_000L)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (isCurrentSeg) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                        else Color.Transparent
                                    )
                                    .clickable { onSeekSegment(seg.startMs) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    text = formatDuration(seg.startMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.width(44.dp),
                                )
                                Text(
                                    text = seg.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        if (!showFullTranscript && segments.size > visibleSegments.size) {
                            Text(
                                text = "+ ${segments.size - visibleSegments.size} more segments (tap Transcript to expand)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                            )
                        }
                    }
                } else if (showFullTranscript) {
                    Text(recording.transcript, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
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

private fun copyNotes(context: Context, recording: Recording) {
    val text = buildString {
        appendLine("# ${recording.title}")
        if (!recording.summary.isNullOrBlank()) {
            appendLine()
            appendLine("## Summary")
            appendLine(recording.summary)
        }
        if (recording.keyPoints.isNotEmpty()) {
            appendLine()
            appendLine("## Key Points")
            recording.keyPoints.forEach { appendLine("- $it") }
        }
        if (!recording.transcript.isNullOrBlank()) {
            appendLine()
            appendLine("## Transcript")
            if (recording.segments.isNotEmpty()) {
                recording.segments.forEach { appendLine("[${formatDuration(it.startMs)}] ${it.text}") }
            } else {
                appendLine(recording.transcript)
            }
        }
    }.trim()
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("Call notes", text))
    Toast.makeText(context, "Notes copied", Toast.LENGTH_SHORT).show()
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
