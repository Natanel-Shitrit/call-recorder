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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class DirectionFilter(val label: String) {
    ALL("All"),
    INCOMING("Incoming"),
    OUTGOING("Outgoing"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingsScreen(
    status: SetupStatus,
    styleConfig: UiStyleConfig,
    onStatusChanged: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStylePicker: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.app
    val scope = rememberCoroutineScope()
    val realRecordings by app.store.recordings.collectAsStateWithLifecycle()
    val settings by app.settings.flow.collectAsStateWithLifecycle()
    val scanning by app.scanning.collectAsStateWithLifecycle()

    // Demo data state (resets whenever previewData switches back into DEMO_CALLS)
    val demoRecordings = remember { mutableStateListOf<Recording>() }
    LaunchedEffect(styleConfig.previewData) {
        if (styleConfig.previewData == PreviewDataMode.DEMO_CALLS && demoRecordings.isEmpty()) {
            demoRecordings.addAll(DemoRecordings.build())
        }
    }

    val effectiveStatus = when (styleConfig.previewData) {
        PreviewDataMode.REAL -> status
        PreviewDataMode.DEMO_CALLS -> SetupStatus(folderSelected = true, mediaAudioGranted = true, callDetails = true)
        PreviewDataMode.FIRST_RUN -> SetupStatus(folderSelected = false, mediaAudioGranted = false, callDetails = false)
        PreviewDataMode.EMPTY -> SetupStatus(folderSelected = true, mediaAudioGranted = true, callDetails = true)
    }
    val effectiveRecordings: List<Recording> = when (styleConfig.previewData) {
        PreviewDataMode.REAL -> realRecordings
        PreviewDataMode.DEMO_CALLS -> demoRecordings.toList()
        PreviewDataMode.FIRST_RUN, PreviewDataMode.EMPTY -> emptyList()
    }

    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var directionFilter by rememberSaveable { mutableStateOf(DirectionFilter.ALL) }
    var expandedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var playingSheetRecording by remember { mutableStateOf<Recording?>(null) }
    var pendingDelete by remember { mutableStateOf<Recording?>(null) }
    var pendingExport by remember { mutableStateOf<Recording?>(null) }
    var inspectingMetadata by remember { mutableStateOf<Recording?>(null) }

    val listState = rememberLazyListState()
    val player = remember { PlayerController() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(effectiveRecordings) {
        val playing = player.currentId
        if (playing != null && effectiveRecordings.none { it.id == playing }) player.release()
    }
    LaunchedEffect(player.isPlaying) {
        while (player.isPlaying) {
            player.tick()
            delay(150)
        }
    }
    // When switching playback style, clear stale expanded/sheet states
    LaunchedEffect(styleConfig.playbackStyle) {
        if (styleConfig.playbackStyle == PlaybackStyleOption.C_BOTTOM_SHEET) {
            expandedId = null
        } else {
            playingSheetRecording = null
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/*")
    ) { uri ->
        val recording = pendingExport
        pendingExport = null
        if (uri != null && recording != null) {
            if (recording.id < 0L) {
                Toast.makeText(context, "Demo recording — export works on real files", Toast.LENGTH_SHORT).show()
                return@rememberLauncherForActivityResult
            }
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

    val incomingCount = remember(effectiveRecordings) { effectiveRecordings.count { it.direction == Direction.INCOMING } }
    val outgoingCount = remember(effectiveRecordings) { effectiveRecordings.count { it.direction == Direction.OUTGOING } }
    val hasDirections = incomingCount > 0 || outgoingCount > 0

    // Reset direction filter if chips are hidden or directions disappear
    LaunchedEffect(styleConfig.showFilterChips, hasDirections) {
        if (!styleConfig.showFilterChips || !hasDirections) {
            directionFilter = DirectionFilter.ALL
        }
    }

    val filtered = remember(effectiveRecordings, query, directionFilter) {
        val q = query.trim()
        effectiveRecordings.filter { rec ->
            val dirMatch = when (directionFilter) {
                DirectionFilter.ALL -> true
                DirectionFilter.INCOMING -> rec.direction == Direction.INCOMING
                DirectionFilter.OUTGOING -> rec.direction == Direction.OUTGOING
            }
            val queryMatch = q.isEmpty() ||
                rec.title.contains(q, ignoreCase = true) ||
                rec.number?.contains(q) == true
            dirMatch && queryMatch
        }
    }
    val grouped = remember(filtered) { filtered.groupBy { startOfDay(it.startedAt) } }
    val totalDurationMs = remember(effectiveRecordings) { effectiveRecordings.sumOf { it.durationMs } }

    val currentPlayingRecording = remember(effectiveRecordings, player.currentId) {
        player.currentId?.let { id -> effectiveRecordings.firstOrNull { it.id == id } }
    }
    val isPlayingRowVisible by remember(listState, player.currentId) {
        derivedStateOf {
            val id = player.currentId ?: return@derivedStateOf false
            listState.layoutInfo.visibleItemsInfo.any { it.key == id }
        }
    }
    val showMiniPlayer = styleConfig.playbackStyle == PlaybackStyleOption.A_INLINE_PLUS_MINI &&
        currentPlayingRecording != null &&
        (expandedId != currentPlayingRecording.id || !isPlayingRowVisible)

    val cohesiveMotion = styleConfig.motionStyle == MotionStyleOption.A_COHESIVE

    val largeScrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val compactScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val scaffoldModifier = when (styleConfig.topBarStyle) {
        TopBarStyleOption.A_LARGE_COLLAPSING -> Modifier.nestedScroll(largeScrollBehavior.nestedScrollConnection)
        TopBarStyleOption.C_COMPACT -> Modifier.nestedScroll(compactScrollBehavior.nestedScrollConnection)
        TopBarStyleOption.B_SEARCH_PILL -> Modifier
    }

    val performRefresh = {
        if (styleConfig.previewData == PreviewDataMode.REAL && effectiveStatus.hasRecordingsAccess) {
            app.syncRecordingsAsync()
        } else if (styleConfig.previewData == PreviewDataMode.DEMO_CALLS) {
            demoRecordings.clear()
            demoRecordings.addAll(DemoRecordings.build())
            Toast.makeText(context, "Demo calls refreshed", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        modifier = scaffoldModifier,
        topBar = {
            when (styleConfig.topBarStyle) {
                TopBarStyleOption.A_LARGE_COLLAPSING -> {
                    LargeTopAppBar(
                        scrollBehavior = largeScrollBehavior,
                        title = {
                            if (searching) {
                                TopBarSearchPill(
                                    query = query,
                                    onQueryChange = { query = it },
                                    onClose = { searching = false; query = "" },
                                )
                            } else {
                                Column {
                                    Text("Recall")
                                    if (effectiveRecordings.isNotEmpty() && largeScrollBehavior.state.collapsedFraction < 0.55f) {
                                        Text(
                                            text = buildHeaderSubtitle(effectiveRecordings.size, totalDurationMs),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        },
                        actions = {
                            if (!searching) {
                                if (effectiveRecordings.isNotEmpty()) {
                                    IconButton(onClick = { searching = true }) {
                                        Icon(painterResource(R.drawable.ic_search), contentDescription = "Search")
                                    }
                                }
                                IconButton(onClick = onOpenStylePicker) {
                                    Icon(painterResource(R.drawable.ic_tune), contentDescription = "UI Style Playground")
                                }
                                IconButton(onClick = onOpenSettings) {
                                    Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                                }
                            }
                        },
                    )
                }

                TopBarStyleOption.B_SEARCH_PILL -> {
                    AlwaysVisibleSearchPillHeader(
                        query = query,
                        onQueryChange = { query = it },
                        subtitle = if (effectiveRecordings.isNotEmpty()) {
                            buildHeaderSubtitle(effectiveRecordings.size, totalDurationMs)
                        } else null,
                        onOpenStylePicker = onOpenStylePicker,
                        onOpenSettings = onOpenSettings,
                    )
                }

                TopBarStyleOption.C_COMPACT -> {
                    TopAppBar(
                        scrollBehavior = compactScrollBehavior,
                        title = {
                            if (searching) {
                                TopBarSearchPill(
                                    query = query,
                                    onQueryChange = { query = it },
                                    onClose = { searching = false; query = "" },
                                )
                            } else {
                                Text("Recall")
                            }
                        },
                        actions = {
                            if (!searching) {
                                if (effectiveRecordings.isNotEmpty()) {
                                    IconButton(onClick = { searching = true }) {
                                        Icon(painterResource(R.drawable.ic_search), contentDescription = "Search")
                                    }
                                }
                                IconButton(onClick = onOpenStylePicker) {
                                    Icon(painterResource(R.drawable.ic_tune), contentDescription = "UI Style Playground")
                                }
                                IconButton(onClick = onOpenSettings) {
                                    Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                                }
                            }
                        },
                    )
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            PullToRefreshBox(
                isRefreshing = scanning,
                onRefresh = performRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        top = 4.dp,
                        bottom = if (showMiniPlayer) 96.dp else 28.dp,
                    ),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (scanning) {
                        item(key = "scanning") {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }

                    // Direction filter chips
                    if (styleConfig.showFilterChips && hasDirections) {
                        item(key = "filters") {
                            DirectionFilterRow(
                                selected = directionFilter,
                                totalCount = effectiveRecordings.size,
                                incomingCount = incomingCount,
                                outgoingCount = outgoingCount,
                                onSelect = { directionFilter = it },
                            )
                        }
                    }

                    // Setup / Welcome card
                    val showSetup = !effectiveStatus.ready || (!effectiveStatus.complete && !settings.hideSetupHints)
                    if (showSetup) {
                        item(key = "setup") {
                            if (styleConfig.setupEmptyStyle == SetupEmptyOption.A_WELCOME_HERO && !effectiveStatus.ready) {
                                WelcomeHeroSetupCard(
                                    status = effectiveStatus,
                                    onStatusChanged = onStatusChanged,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                )
                            } else {
                                SetupCard(
                                    status = effectiveStatus,
                                    onStatusChanged = onStatusChanged,
                                    showCompleted = false,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    onDismiss = { app.settings.update { it.copy(hideSetupHints = true) } },
                                )
                            }
                        }
                    }

                    // Empty state (Option 6A hides redundant empty text when Welcome Hero is already shown)
                    val suppressEmptyForHero = styleConfig.setupEmptyStyle == SetupEmptyOption.A_WELCOME_HERO &&
                        !effectiveStatus.ready
                    if (filtered.isEmpty() && !suppressEmptyForHero) {
                        item(key = "empty") {
                            when {
                                effectiveRecordings.isNotEmpty() && query.isNotBlank() -> IllustratedEmptyState(
                                    iconRes = R.drawable.ic_search,
                                    title = "No matching calls",
                                    subtitle = "Nothing matched “${query.trim()}”.",
                                    actionLabel = "Clear search",
                                    onAction = { query = ""; searching = false },
                                )
                                effectiveRecordings.isNotEmpty() && directionFilter != DirectionFilter.ALL -> IllustratedEmptyState(
                                    iconRes = R.drawable.ic_phone,
                                    title = "No ${directionFilter.label.lowercase()} calls",
                                    subtitle = "Switch back to All to see your other recordings.",
                                    actionLabel = "Show all calls",
                                    onAction = { directionFilter = DirectionFilter.ALL },
                                )
                                !effectiveStatus.ready -> IllustratedEmptyState(
                                    iconRes = R.drawable.ic_folder,
                                    title = "No folder connected",
                                    subtitle = "Connect Recordings/CallRecordings above to load your GrapheneOS calls.",
                                )
                                scanning -> IllustratedEmptyState(
                                    iconRes = R.drawable.ic_refresh,
                                    title = "Scanning recordings…",
                                    subtitle = "Looking inside Recordings/CallRecordings.",
                                )
                                else -> IllustratedEmptyState(
                                    iconRes = R.drawable.ic_graphic_eq,
                                    title = "No call recordings yet",
                                    subtitle = "Recordings made in GrapheneOS's Dialer will appear here automatically.",
                                    actionLabel = "Scan now",
                                    onAction = performRefresh,
                                )
                            }
                        }
                    }

                    // Grouped recordings
                    grouped.forEach { (day, list) ->
                        item(key = "day-$day") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = compactDayLabel(day),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = if (list.size == 1) "1 call" else "${list.size} calls",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        itemsIndexed(list, key = { _, rec -> rec.id }) { index, recording ->
                            val isFirst = index == 0
                            val isLast = index == list.lastIndex
                            val isExpanded = styleConfig.playbackStyle != PlaybackStyleOption.C_BOTTOM_SHEET &&
                                expandedId == recording.id

                            RecordingRow(
                                recording = recording,
                                expanded = isExpanded,
                                isFirstInGroup = isFirst,
                                isLastInGroup = isLast,
                                styleConfig = styleConfig,
                                player = player,
                                modifier = Modifier.animateItem(),
                                onRowClick = {
                                    if (styleConfig.playbackStyle == PlaybackStyleOption.C_BOTTOM_SHEET) {
                                        playingSheetRecording = recording
                                    } else {
                                        expandedId = if (expandedId == recording.id) null else recording.id
                                    }
                                },
                                onShowMetadata = { inspectingMetadata = recording },
                                onShare = {
                                    if (recording.id < 0L) {
                                        Toast.makeText(context, "Demo recording — share works on real files", Toast.LENGTH_SHORT).show()
                                    } else {
                                        shareRecording(context, recording)
                                    }
                                },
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

            // Floating bottom mini-player (Option 4A)
            AnimatedVisibility(
                visible = showMiniPlayer,
                enter = if (cohesiveMotion) {
                    fadeIn(tween(180)) + slideInVertically(
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                        initialOffsetY = { it },
                    )
                } else fadeIn(tween(80)),
                exit = if (cohesiveMotion) {
                    fadeOut(tween(140)) + slideOutVertically(targetOffsetY = { it })
                } else fadeOut(tween(80)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                currentPlayingRecording?.let { playingRec ->
                    FloatingMiniPlayer(
                        recording = playingRec,
                        player = player,
                        cohesiveMotion = cohesiveMotion,
                        onOpenRow = {
                            expandedId = playingRec.id
                            // Scroll near the playing recording if visible list knows its index
                            val flatIndex = filtered.indexOfFirst { it.id == playingRec.id }
                            if (flatIndex >= 0) {
                                scope.launch { listState.animateScrollToItem(flatIndex) }
                            }
                        },
                        onClose = { player.release() },
                    )
                }
            }
        }
    }

    // Option 4C — Dedicated Now-Playing Bottom Sheet
    playingSheetRecording?.let { recording ->
        NowPlayingBottomSheet(
            recording = recording,
            player = player,
            cohesiveMotion = cohesiveMotion,
            onDismiss = { playingSheetRecording = null },
            onShowMetadata = {
                playingSheetRecording = null
                inspectingMetadata = recording
            },
            onShare = {
                if (recording.id < 0L) {
                    Toast.makeText(context, "Demo recording — share works on real files", Toast.LENGTH_SHORT).show()
                } else {
                    shareRecording(context, recording)
                }
            },
            onExport = {
                pendingExport = recording
                exportLauncher.launch(recording.fileName)
            },
            onDelete = {
                playingSheetRecording = null
                pendingDelete = recording
            },
        )
    }

    // Metadata Info Sheet
    inspectingMetadata?.let { recording ->
        RecordingMetadataSheet(
            recording = recording,
            onDismiss = { inspectingMetadata = null },
        )
    }

    // Delete Confirmation (Option 5A Bottom Sheet vs Option 5B Polished AlertDialog)
    pendingDelete?.let { recording ->
        val performDeleteFile = {
            if (player.currentId == recording.id) player.release()
            if (recording.id < 0L) {
                demoRecordings.removeAll { it.id == recording.id }
                Toast.makeText(context, "Removed demo recording", Toast.LENGTH_SHORT).show()
            } else {
                scope.launch(Dispatchers.IO) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, recording.contentUri) }
                    app.store.delete(recording.id)
                }
            }
            pendingDelete = null
        }
        val performRemoveOnly = {
            if (player.currentId == recording.id) player.release()
            if (recording.id < 0L) {
                demoRecordings.removeAll { it.id == recording.id }
                Toast.makeText(context, "Removed demo recording", Toast.LENGTH_SHORT).show()
            } else {
                app.store.delete(recording.id)
            }
            pendingDelete = null
        }

        if (styleConfig.actionsDeleteStyle == ActionsDeleteOption.A_STRIP_AND_SHEET) {
            DeleteRecordingBottomSheet(
                recording = recording,
                onDeleteFile = performDeleteFile,
                onRemoveOnly = performRemoveOnly,
                onDismiss = { pendingDelete = null },
            )
        } else {
            PolishedDeleteDialog(
                recording = recording,
                onDeleteFile = performDeleteFile,
                onRemoveOnly = performRemoveOnly,
                onDismiss = { pendingDelete = null },
            )
        }
    }
}

@Composable
private fun TopBarSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 12.dp)
            .height(44.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_search),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search name or number…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus),
                )
            }
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = "Close search",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun AlwaysVisibleSearchPillHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    subtitle: String?,
    onOpenStylePicker: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search Recall…",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear search")
                    }
                } else {
                    IconButton(onClick = onOpenStylePicker) {
                        Icon(painterResource(R.drawable.ic_tune), contentDescription = "UI Style Playground")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                    }
                }
            }
        }
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

@Composable
private fun DirectionFilterRow(
    selected: DirectionFilter,
    totalCount: Int,
    incomingCount: Int,
    outgoingCount: Int,
    onSelect: (DirectionFilter) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == DirectionFilter.ALL,
            onClick = { onSelect(DirectionFilter.ALL) },
            label = { Text("All ($totalCount)") },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        )
        if (incomingCount > 0) {
            FilterChip(
                selected = selected == DirectionFilter.INCOMING,
                onClick = { onSelect(DirectionFilter.INCOMING) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_call_in),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text("Incoming ($incomingCount)") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }
        if (outgoingCount > 0) {
            FilterChip(
                selected = selected == DirectionFilter.OUTGOING,
                onClick = { onSelect(DirectionFilter.OUTGOING) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_call_out),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text("Outgoing ($outgoingCount)") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ),
            )
        }
    }
}

@Composable
private fun IllustratedEmptyState(
    iconRes: Int,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(4.dp))
            FilledTonalButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun RecordingRow(
    recording: Recording,
    expanded: Boolean,
    isFirstInGroup: Boolean,
    isLastInGroup: Boolean,
    styleConfig: UiStyleConfig,
    player: PlayerController,
    modifier: Modifier = Modifier,
    onRowClick: () -> Unit,
    onShowMetadata: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val isCurrent = player.currentId == recording.id
    val isPlaying = isCurrent && player.isPlaying
    val cohesiveMotion = styleConfig.motionStyle == MotionStyleOption.A_COHESIVE

    val targetContainerColor = when (styleConfig.listStyle) {
        ListStyleOption.A_GROUPED_CARDS -> when {
            expanded || isPlaying -> MaterialTheme.colorScheme.surfaceContainerHigh
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        }
        ListStyleOption.B_FLOATING_CARDS -> when {
            expanded || isPlaying -> MaterialTheme.colorScheme.surfaceContainerHigh
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        }
        ListStyleOption.C_MINIMAL_FLAT -> when {
            expanded || isPlaying -> MaterialTheme.colorScheme.surfaceContainerLow
            else -> Color.Transparent
        }
    }
    val containerColor = if (cohesiveMotion) {
        animateColorAsState(targetValue = targetContainerColor, animationSpec = tween(200), label = "row-bg").value
    } else {
        targetContainerColor
    }

    val shape = when (styleConfig.listStyle) {
        ListStyleOption.A_GROUPED_CARDS -> RoundedCornerShape(
            topStart = if (isFirstInGroup) 20.dp else 0.dp,
            topEnd = if (isFirstInGroup) 20.dp else 0.dp,
            bottomStart = if (isLastInGroup) 20.dp else 0.dp,
            bottomEnd = if (isLastInGroup) 20.dp else 0.dp,
        )
        ListStyleOption.B_FLOATING_CARDS -> RoundedCornerShape(18.dp)
        ListStyleOption.C_MINIMAL_FLAT -> if (expanded || isPlaying) RoundedCornerShape(16.dp) else RoundedCornerShape(0.dp)
    }

    val outerPadding = when (styleConfig.listStyle) {
        ListStyleOption.A_GROUPED_CARDS -> PaddingValues(horizontal = 16.dp)
        ListStyleOption.B_FLOATING_CARDS -> PaddingValues(horizontal = 16.dp, vertical = 4.dp)
        ListStyleOption.C_MINIMAL_FLAT -> PaddingValues(horizontal = if (expanded || isPlaying) 8.dp else 0.dp)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(outerPadding),
        shape = shape,
        color = containerColor,
    ) {
        Column(Modifier.fillMaxWidth()) {
            // Main clickable row header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onRowClick)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CallerAvatar(
                    recording = recording,
                    avatarStyle = styleConfig.avatarStyle,
                    isPlaying = isPlaying,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = recording.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isPlaying) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    val time = DateFormat.getTimeFormat(context).format(Date(recording.startedAt))
                    val number = recording.number?.takeIf { recording.name != null }
                    Text(
                        text = listOfNotNull(time, number).joinToString("  ·  "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(10.dp))
                DurationBadge(
                    durationMs = recording.durationMs,
                    isPlaying = isPlaying,
                )
            }

            // Expanded inline player + actions (Options 4A & 4B)
            val expandContent: @Composable () -> Unit = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    SpaciousPlayerBar(
                        recording = recording,
                        player = player,
                        cohesiveMotion = cohesiveMotion,
                    )
                    TonalActionStrip(
                        onShowMetadata = onShowMetadata,
                        onShare = onShare,
                        onExport = onExport,
                        onDelete = onDelete,
                    )
                }
            }

            if (cohesiveMotion) {
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(tween(180)) + expandVertically(
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                    ),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(160)),
                ) {
                    expandContent()
                }
            } else if (expanded) {
                expandContent()
            }

            // Subtle divider between items inside a grouped day card or minimal flat list
            if (!isLastInGroup && styleConfig.listStyle != ListStyleOption.B_FLOATING_CARDS) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 70.dp, end = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                )
            }
        }
    }
}

@Composable
private fun CallerAvatar(
    recording: Recording,
    avatarStyle: AvatarStyleOption,
    isPlaying: Boolean,
) {
    val bgColor = when {
        isPlaying -> MaterialTheme.colorScheme.primary
        recording.direction == Direction.INCOMING -> MaterialTheme.colorScheme.primaryContainer
        recording.direction == Direction.OUTGOING -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val fgColor = when {
        isPlaying -> MaterialTheme.colorScheme.onPrimary
        recording.direction == Direction.INCOMING -> MaterialTheme.colorScheme.onPrimaryContainer
        recording.direction == Direction.OUTGOING -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val dirIcon = when (recording.direction) {
        Direction.INCOMING -> R.drawable.ic_call_in
        Direction.OUTGOING -> R.drawable.ic_call_out
        Direction.UNKNOWN -> R.drawable.ic_phone
    }
    val dirDesc = when (recording.direction) {
        Direction.INCOMING -> "Incoming call"
        Direction.OUTGOING -> "Outgoing call"
        Direction.UNKNOWN -> "Call"
    }

    if (avatarStyle == AvatarStyleOption.ICON || isPlaying) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(bgColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(if (isPlaying) R.drawable.ic_graphic_eq else dirIcon),
                contentDescription = if (isPlaying) "Playing" else dirDesc,
                tint = fgColor,
                modifier = Modifier.size(20.dp),
            )
        }
    } else {
        val initials = remember(recording.name) { extractInitials(recording.name) }
        Box(modifier = Modifier.size(42.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(bgColor),
                contentAlignment = Alignment.Center,
            ) {
                if (initials != null) {
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = fgColor,
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_phone),
                        contentDescription = dirDesc,
                        tint = fgColor,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            if (recording.direction != Direction.UNKNOWN) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(17.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(1.5.dp)
                        .clip(CircleShape)
                        .background(
                            if (recording.direction == Direction.INCOMING) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.tertiary
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(dirIcon),
                        contentDescription = dirDesc,
                        tint = if (recording.direction == Direction.INCOMING) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onTertiary,
                        modifier = Modifier.size(10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DurationBadge(
    durationMs: Long,
    isPlaying: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (isPlaying) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isPlaying) {
                Icon(
                    painter = painterResource(R.drawable.ic_graphic_eq),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = formatDuration(durationMs),
                style = MaterialTheme.typography.labelMedium,
                color = if (isPlaying) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SpaciousPlayerBar(
    recording: Recording,
    player: PlayerController,
    cohesiveMotion: Boolean,
) {
    val context = LocalContext.current
    val isCurrent = player.currentId == recording.id
    val playing = isCurrent && player.isPlaying
    val duration = (if (isCurrent && player.durationMs > 0) player.durationMs.toLong() else recording.durationMs)
        .coerceAtLeast(1L)
    var dragging by remember(recording.id) { mutableStateOf(false) }
    var dragValue by remember(recording.id) { mutableFloatStateOf(0f) }
    val position = when {
        dragging -> dragValue
        isCurrent -> player.positionMs.toFloat()
        else -> 0f
    }.coerceIn(0f, duration.toFloat())

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // Row 1: Full-width scrubber + timestamps
        Slider(
            value = position,
            valueRange = 0f..duration.toFloat(),
            onValueChange = {
                dragging = true
                dragValue = it
            },
            onValueChangeFinished = {
                val targetMs = dragValue.toInt()
                if (isCurrent) {
                    player.seekTo(recording.id, targetMs)
                } else {
                    player.playFrom(context, recording.id, recording.contentUri, targetMs, recording.durationMs)
                }
                dragging = false
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDuration(position.toLong()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatDuration(duration),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Row 2: Speed pill, -10s, prominent Play/Pause, +10s
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Speed pill
            val speedLabel = if (player.playbackSpeed % 1f == 0f) {
                "${player.playbackSpeed.toInt()}x"
            } else {
                "${player.playbackSpeed}x"
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { player.cycleSpeed() },
            ) {
                Text(
                    text = speedLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }

            // Center transport cluster
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalIconButton(
                    onClick = {
                        player.skipBy(context, recording.id, recording.contentUri, -10_000, recording.durationMs)
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_replay_10),
                        contentDescription = "Back 10 seconds",
                        modifier = Modifier.size(20.dp),
                    )
                }

                FilledIconButton(
                    onClick = { player.toggle(context, recording.id, recording.contentUri, recording.durationMs) },
                    modifier = Modifier.size(50.dp),
                ) {
                    if (cohesiveMotion) {
                        AnimatedContent(
                            targetState = playing,
                            transitionSpec = {
                                (fadeIn(tween(140)) + scaleIn(initialScale = 0.85f, animationSpec = tween(140))) togetherWith
                                    (fadeOut(tween(100)) + scaleOut(targetScale = 0.85f, animationSpec = tween(100)))
                            },
                            label = "play-pause",
                        ) { isNowPlaying ->
                            Icon(
                                painter = painterResource(if (isNowPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                                contentDescription = if (isNowPlaying) "Pause" else "Play",
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    } else {
                        Icon(
                            painter = painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                            contentDescription = if (playing) "Pause" else "Play",
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }

                FilledTonalIconButton(
                    onClick = {
                        player.skipBy(context, recording.id, recording.contentUri, 10_000, recording.durationMs)
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_forward_10),
                        contentDescription = "Forward 10 seconds",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Symmetric spacer to keep Play button visually centered
            Spacer(Modifier.width(44.dp))
        }
    }
}

@Composable
private fun TonalActionStrip(
    onShowMetadata: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ActionPillButton(
            iconRes = R.drawable.ic_info,
            label = "Info",
            onClick = onShowMetadata,
            modifier = Modifier.weight(1f),
        )
        ActionPillButton(
            iconRes = R.drawable.ic_share,
            label = "Share",
            onClick = onShare,
            modifier = Modifier.weight(1f),
        )
        ActionPillButton(
            iconRes = R.drawable.ic_save,
            label = "Save",
            onClick = onExport,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onDelete,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_delete),
                contentDescription = "Delete",
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ActionPillButton(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f),
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FloatingMiniPlayer(
    recording: Recording,
    player: PlayerController,
    cohesiveMotion: Boolean,
    onOpenRow: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val duration = (if (player.durationMs > 0) player.durationMs.toLong() else recording.durationMs).coerceAtLeast(1L)
    val progress = (player.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onOpenRow),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_graphic_eq),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = recording.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${formatDuration(player.positionMs.toLong())} / ${formatDuration(duration)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledIconButton(
                    onClick = { player.toggle(context, recording.id, recording.contentUri, recording.durationMs) },
                    modifier = Modifier.size(38.dp),
                ) {
                    if (cohesiveMotion) {
                        AnimatedContent(targetState = player.isPlaying, label = "mini-play") { playing ->
                            Icon(
                                painter = painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                                contentDescription = if (playing) "Pause" else "Play",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        Icon(
                            painter = painterResource(if (player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                            contentDescription = if (player.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = "Stop playback",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                trackColor = MaterialTheme.colorScheme.surfaceContainer,
            )
        }
    }
}

/**
 * Option 4C — Dedicated Now-Playing ModalBottomSheet when tapping a recording row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingBottomSheet(
    recording: Recording,
    player: PlayerController,
    cohesiveMotion: Boolean,
    onDismiss: () -> Unit,
    onShowMetadata: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val recordedAtText = remember(recording.startedAt) {
        java.text.DateFormat.getDateTimeInstance(
            java.text.DateFormat.MEDIUM,
            java.text.DateFormat.SHORT,
        ).format(Date(recording.startedAt))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CallerAvatar(
                    recording = recording,
                    avatarStyle = AvatarStyleOption.ICON,
                    isPlaying = player.currentId == recording.id && player.isPlaying,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = recording.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            recordedAtText,
                            recording.number?.takeIf { recording.name != null },
                        ).joinToString("  ·  "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(Modifier.padding(16.dp)) {
                    SpaciousPlayerBar(
                        recording = recording,
                        player = player,
                        cohesiveMotion = cohesiveMotion,
                    )
                }
            }

            TonalActionStrip(
                onShowMetadata = onShowMetadata,
                onShare = onShare,
                onExport = onExport,
                onDelete = onDelete,
            )
        }
    }
}

/**
 * Option 5A — Sleek ModalBottomSheet for delete confirmation matching RecordingMetadataSheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeleteRecordingBottomSheet(
    recording: Recording,
    onDeleteFile: () -> Unit,
    onRemoveOnly: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.errorContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Delete recording?",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = recording.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            // Primary destructive option: Delete file & entry
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(onClick = onDeleteFile),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Delete audio file & entry",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        text = "Permanently deletes the file from Recordings/CallRecordings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                    )
                }
            }

            // Secondary option: Remove from Recall only
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(onClick = onRemoveOnly),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Remove from Recall only",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Keeps the audio file untouched on your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Cancel")
            }
        }
    }
}

/**
 * Option 5B — Polished AlertDialog with clean vertical destructive buttons.
 */
@Composable
private fun PolishedDeleteDialog(
    recording: Recording,
    onDeleteFile: () -> Unit,
    onRemoveOnly: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                painter = painterResource(R.drawable.ic_delete),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text("Delete recording?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Remove ${recording.title} from Recall, or also delete the audio file from Recordings/CallRecordings.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onDeleteFile,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Delete audio file & entry")
                    }
                    FilledTonalButton(
                        onClick = onRemoveOnly,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Remove from Recall only")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordingMetadataSheet(
    recording: Recording,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tech by remember(recording.id) { mutableStateOf<AudioTechnicalMetadata?>(null) }
    var loading by remember(recording.id) { mutableStateOf(true) }

    var showHeader by remember(recording.id) { mutableStateOf(false) }
    var showGrid by remember(recording.id) { mutableStateOf(false) }
    var showFileCard by remember(recording.id) { mutableStateOf(false) }

    LaunchedEffect(recording.id) {
        showHeader = true
        delay(55)
        showGrid = true
        delay(65)
        showFileCard = true
    }

    LaunchedEffect(recording.id) {
        loading = true
        tech = if (recording.id < 0L) {
            delay(180)
            AudioTechnicalMetadata(
                containerMime = "audio/ogg",
                codecMime = "audio/opus",
                durationMs = recording.durationMs,
                bitrateBps = 32_000,
                sampleRateHz = 48_000,
                channelCount = 1,
            )
        } else {
            withContext(Dispatchers.IO) { RecordingMetadataReader.read(context, recording) }
        }
        loading = false
    }

    val fields = remember(recording, tech) {
        RecordingMetadataFormatter.buildFields(recording, tech)
    }
    val effectiveDuration = tech?.durationMs ?: recording.durationMs
    val extLabel = remember(recording.fileName) { RecordingMetadataFormatter.formatExtension(recording.fileName) }
    val codecShort = remember(tech) { RecordingMetadataFormatter.formatCodecShort(tech?.codecMime) }
    val directionLabel = when (recording.direction) {
        Direction.INCOMING -> "Incoming"
        Direction.OUTGOING -> "Outgoing"
        Direction.UNKNOWN -> null
    }
    val recordedAtText = remember(recording.startedAt) {
        java.text.DateFormat.getDateTimeInstance(
            java.text.DateFormat.MEDIUM,
            java.text.DateFormat.SHORT,
        ).format(Date(recording.startedAt))
    }

    val enterSpec = fadeIn(tween(240)) + slideInVertically(
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        initialOffsetY = { it / 4 },
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AnimatedVisibility(visible = showHeader, enter = enterSpec) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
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
                                contentDescription = directionLabel ?: "Call",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = recording.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = recordedAtText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (directionLabel != null) {
                            MetadataPill(
                                text = directionLabel,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        if (extLabel != null) {
                            MetadataPill(
                                text = extLabel,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        AnimatedVisibility(visible = codecShort != null, enter = fadeIn(tween(220))) {
                            if (codecShort != null) {
                                MetadataPill(
                                    text = codecShort,
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showGrid, enter = enterSpec) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetadataStatTile(
                            label = "Duration",
                            value = formatDuration(effectiveDuration),
                            caption = "Audio length",
                            modifier = Modifier.weight(1f),
                        )
                        MetadataStatTile(
                            label = "File size",
                            value = RecordingMetadataFormatter.formatSizeShort(recording.sizeBytes),
                            caption = RecordingMetadataFormatter.formatExactBytes(recording.sizeBytes) ?: "On device",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val bitrateText = when {
                            loading -> "…"
                            else -> RecordingMetadataFormatter.formatBitrate(tech?.bitrateBps) ?: "—"
                        }
                        val sampleRateText = when {
                            loading -> "…"
                            else -> RecordingMetadataFormatter.formatSampleRate(tech?.sampleRateHz) ?: "—"
                        }
                        val channelsCaption = when {
                            loading -> "Inspecting…"
                            else -> RecordingMetadataFormatter.formatChannels(tech?.channelCount) ?: "Audio stream"
                        }
                        MetadataStatTile(
                            label = "Bitrate",
                            value = bitrateText,
                            caption = "Average rate",
                            modifier = Modifier.weight(1f),
                        )
                        MetadataStatTile(
                            label = "Sample rate",
                            value = sampleRateText,
                            caption = channelsCaption,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showFileCard, enter = enterSpec) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "FILE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = recording.fileName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                        )
                        val formatDetails = RecordingMetadataFormatter.formatFormatSummary(
                            fileName = recording.fileName,
                            containerMime = tech?.containerMime ?: recording.mimeType,
                            codecMime = tech?.codecMime,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Container & codec",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = formatDetails,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (recording.lastModified > 0L &&
                            kotlin.math.abs(recording.lastModified - recording.startedAt) > 60_000L
                        ) {
                            val modifiedText = remember(recording.lastModified) {
                                java.text.DateFormat.getDateTimeInstance(
                                    java.text.DateFormat.MEDIUM,
                                    java.text.DateFormat.SHORT,
                                ).format(Date(recording.lastModified))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Last modified",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = modifiedText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("Close") }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = {
                    val plain = RecordingMetadataFormatter.formatAsPlainText(fields)
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Recording metadata", plain))
                    Toast.makeText(context, "Metadata copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy details") }
            }
        }
    }
}

@Composable
private fun MetadataPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun MetadataStatTile(
    label: String,
    value: String,
    caption: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            AnimatedContent(
                targetState = value,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
                label = "stat-$label",
            ) { displayValue ->
                Text(
                    text = displayValue,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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

private fun buildHeaderSubtitle(count: Int, totalDurationMs: Long): String {
    val countText = if (count == 1) "1 recording" else "$count recordings"
    val totalMinutes = (totalDurationMs / 60_000L).toInt()
    val durationText = when {
        totalDurationMs <= 0L -> null
        totalMinutes < 1 -> "${(totalDurationMs / 1000L).coerceAtLeast(1L)}s"
        totalMinutes < 60 -> "${totalMinutes}m"
        else -> "${totalMinutes / 60}h ${totalMinutes % 60}m"
    }
    return listOfNotNull(countText, durationText).joinToString(" · ")
}

private fun extractInitials(name: String?): String? {
    val parts = name?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }.orEmpty()
    if (parts.isEmpty()) return null
    val first = parts.first().firstOrNull { it.isLetterOrDigit() } ?: return null
    val second = parts.getOrNull(1)?.firstOrNull { it.isLetterOrDigit() }
    return if (second != null) "${first.uppercaseChar()}${second.uppercaseChar()}" else "${first.uppercaseChar()}"
}

private fun startOfDay(time: Long): Long {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = time
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

private fun compactDayLabel(day: Long): String = when {
    DateUtils.isToday(day) -> "Today"
    DateUtils.isToday(day + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> {
        val nowYear = Calendar.getInstance().get(Calendar.YEAR)
        val dayCal = Calendar.getInstance().apply { timeInMillis = day }
        val pattern = if (dayCal.get(Calendar.YEAR) == nowYear) "EEE, MMM d" else "EEE, MMM d, yyyy"
        SimpleDateFormat(pattern, Locale.getDefault()).format(Date(day))
    }
}
