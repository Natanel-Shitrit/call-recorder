package io.github.joroizin.callrecorder.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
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
import java.util.Date

// Pre-allocated shapes so scrolling allocates zero RoundedCornerShape objects per row.
private val GroupSingleShape = RoundedCornerShape(20.dp)
private val FloatingCardShape = RoundedCornerShape(18.dp)
private val PillShape = RoundedCornerShape(999.dp)
private val ActionPillShape = RoundedCornerShape(14.dp)
private val MiniPlayerShape = RoundedCornerShape(22.dp)
private val SheetTopShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

private const val ASYNC_COMPUTE_THRESHOLD = 150

/**
 * All painters, color filters, colors, and pre-merged TextStyles hoisted ONCE outside LazyColumn
 * so fast-flinging rows do zero painterResource() subcompositions, zero MaterialTheme lookups,
 * and zero TextStyle.merge() allocations.
 */
@Immutable
private class CallRowVisuals(
    // Dedicated VectorPainter per draw size so VectorPainter's internal bitmap cache
    // never collides between different icon dimensions (e.g. 20dp avatar vs 13dp badge vs 10dp corner).
    val incomingPainter20: Painter,
    val outgoingPainter20: Painter,
    val unknownPainter20: Painter,
    val playingPainter20: Painter,
    val incomingPainter10: Painter,
    val outgoingPainter10: Painter,
    val playingPainter13: Painter,
    val onPrimaryFilter: ColorFilter,
    val onPrimaryContainerFilter: ColorFilter,
    val onTertiaryFilter: ColorFilter,
    val onTertiaryContainerFilter: ColorFilter,
    val onSurfaceVariantFilter: ColorFilter,
    val surface: Color,
    val primary: Color,
    val primaryContainer: Color,
    val tertiary: Color,
    val tertiaryContainer: Color,
    val surfaceContainerLow: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val badgeBg: Color,
    val dividerColor: Color,
    val titleStyle: TextStyle,
    val playingTitleStyle: TextStyle,
    val subtitleStyle: TextStyle,
    val durationStyle: TextStyle,
    val playingDurationStyle: TextStyle,
    val initialsInStyle: TextStyle,
    val initialsOutStyle: TextStyle,
    val initialsUnknownStyle: TextStyle,
    val dayHeaderStyle: TextStyle,
    val dayCountStyle: TextStyle,
)

@Composable
private fun rememberCallRowVisuals(): CallRowVisuals {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val inPainter20 = painterResource(R.drawable.ic_call_in)
    val outPainter20 = painterResource(R.drawable.ic_call_out)
    val phonePainter20 = painterResource(R.drawable.ic_phone)
    val eqPainter20 = painterResource(R.drawable.ic_graphic_eq)
    val inPainter10 = painterResource(R.drawable.ic_call_in)
    val outPainter10 = painterResource(R.drawable.ic_call_out)
    val eqPainter13 = painterResource(R.drawable.ic_graphic_eq)

    return remember(
        cs, ty,
        inPainter20, outPainter20, phonePainter20, eqPainter20,
        inPainter10, outPainter10, eqPainter13,
    ) {
        CallRowVisuals(
            incomingPainter20 = inPainter20,
            outgoingPainter20 = outPainter20,
            unknownPainter20 = phonePainter20,
            playingPainter20 = eqPainter20,
            incomingPainter10 = inPainter10,
            outgoingPainter10 = outPainter10,
            playingPainter13 = eqPainter13,
            onPrimaryFilter = ColorFilter.tint(cs.onPrimary),
            onPrimaryContainerFilter = ColorFilter.tint(cs.onPrimaryContainer),
            onTertiaryFilter = ColorFilter.tint(cs.onTertiary),
            onTertiaryContainerFilter = ColorFilter.tint(cs.onTertiaryContainer),
            onSurfaceVariantFilter = ColorFilter.tint(cs.onSurfaceVariant),
            surface = cs.surface,
            primary = cs.primary,
            primaryContainer = cs.primaryContainer,
            tertiary = cs.tertiary,
            tertiaryContainer = cs.tertiaryContainer,
            surfaceContainerLow = cs.surfaceContainerLow,
            surfaceContainerHigh = cs.surfaceContainerHigh,
            surfaceContainerHighest = cs.surfaceContainerHighest,
            badgeBg = cs.surfaceContainerHighest.copy(alpha = 0.7f),
            dividerColor = cs.outlineVariant.copy(alpha = 0.4f),
            titleStyle = ty.bodyLarge.copy(fontWeight = FontWeight.Medium, color = cs.onSurface),
            playingTitleStyle = ty.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = cs.primary),
            subtitleStyle = ty.bodySmall.copy(color = cs.onSurfaceVariant),
            durationStyle = ty.labelMedium.copy(color = cs.onSurfaceVariant),
            playingDurationStyle = ty.labelMedium.copy(color = cs.onPrimaryContainer),
            initialsInStyle = ty.titleSmall.copy(fontWeight = FontWeight.SemiBold, color = cs.onPrimaryContainer),
            initialsOutStyle = ty.titleSmall.copy(fontWeight = FontWeight.SemiBold, color = cs.onTertiaryContainer),
            initialsUnknownStyle = ty.titleSmall.copy(fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant),
            dayHeaderStyle = ty.labelLarge.copy(color = cs.primary),
            dayCountStyle = ty.labelSmall.copy(color = cs.onSurfaceVariant),
        )
    }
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

    // Precompute formatted display items & summary stats off the per-row composition path.
    // Small lists run synchronously (zero flicker); large lists run on Dispatchers.Default.
    val timeFormat = remember(context) { DateFormat.getTimeFormat(context) }
    val displayResult by produceState(
        initialValue = if (effectiveRecordings.size <= ASYNC_COMPUTE_THRESHOLD) {
            RecordingsListBuilder.buildDisplayItems(effectiveRecordings, timeFormat)
        } else {
            emptyList<RecordingDisplayItem>() to RecordingsSummaryStats()
        },
        key1 = effectiveRecordings,
        key2 = timeFormat,
    ) {
        value = if (effectiveRecordings.size <= ASYNC_COMPUTE_THRESHOLD) {
            RecordingsListBuilder.buildDisplayItems(effectiveRecordings, timeFormat)
        } else {
            withContext(Dispatchers.Default) {
                RecordingsListBuilder.buildDisplayItems(effectiveRecordings, timeFormat)
            }
        }
    }
    val displayItems = displayResult.first
    val summaryStats = displayResult.second

    LaunchedEffect(styleConfig.showFilterChips, summaryStats.hasDirections) {
        if (!styleConfig.showFilterChips || !summaryStats.hasDirections) {
            directionFilter = DirectionFilter.ALL
        }
    }

    // Build flat LazyColumn entries (day headers + calls) in O(N), off main thread for large libraries.
    val entries by produceState(
        initialValue = if (displayItems.size <= ASYNC_COMPUTE_THRESHOLD) {
            RecordingsListBuilder.buildEntries(displayItems, query, directionFilter)
        } else {
            emptyList()
        },
        key1 = displayItems,
        key2 = query,
        key3 = directionFilter,
    ) {
        value = if (displayItems.size <= ASYNC_COMPUTE_THRESHOLD) {
            RecordingsListBuilder.buildEntries(displayItems, query, directionFilter)
        } else {
            withContext(Dispatchers.Default) {
                RecordingsListBuilder.buildEntries(displayItems, query, directionFilter)
            }
        }
    }

    // Read currentId (rarely changes) without reading positionMs (changes 6-7x/sec) here.
    val currentPlayingId = player.currentId
    val isCurrentlyPlaying = player.isPlaying
    val currentPlayingRecording = remember(effectiveRecordings, currentPlayingId) {
        currentPlayingId?.let { id -> effectiveRecordings.firstOrNull { it.id == id } }
    }

    // Only observe listState.layoutInfo when playback is actually active + mini-player mode is enabled!
    val showMiniPlayer by remember(
        styleConfig.playbackStyle,
        currentPlayingId,
        expandedId,
        listState,
    ) {
        derivedStateOf {
            if (styleConfig.playbackStyle != PlaybackStyleOption.A_INLINE_PLUS_MINI) return@derivedStateOf false
            val id = currentPlayingId ?: return@derivedStateOf false
            if (expandedId != id) return@derivedStateOf true
            listState.layoutInfo.visibleItemsInfo.none { it.key == id }
        }
    }

    val cohesiveMotion = styleConfig.motionStyle == MotionStyleOption.A_COHESIVE
    val rowVisuals = rememberCallRowVisuals()

    val largeScrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val compactScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val scaffoldModifier = when (styleConfig.topBarStyle) {
        TopBarStyleOption.A_LARGE_COLLAPSING -> Modifier.nestedScroll(largeScrollBehavior.nestedScrollConnection)
        TopBarStyleOption.C_COMPACT -> Modifier.nestedScroll(compactScrollBehavior.nestedScrollConnection)
        TopBarStyleOption.B_SEARCH_PILL -> Modifier
    }

    val performRefresh = remember(styleConfig.previewData, effectiveStatus.hasRecordingsAccess) {
        {
            if (styleConfig.previewData == PreviewDataMode.REAL && effectiveStatus.hasRecordingsAccess) {
                app.syncRecordingsAsync(force = true)
            } else if (styleConfig.previewData == PreviewDataMode.DEMO_CALLS) {
                demoRecordings.clear()
                demoRecordings.addAll(DemoRecordings.build())
                Toast.makeText(context, "Demo calls refreshed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Stable per-screen callbacks so individual rows don't get new lambda allocations.
    val onRowClick = remember(styleConfig.playbackStyle) {
        { rec: Recording ->
            if (styleConfig.playbackStyle == PlaybackStyleOption.C_BOTTOM_SHEET) {
                playingSheetRecording = rec
            } else {
                expandedId = if (expandedId == rec.id) null else rec.id
            }
        }
    }
    val onShowMetadata = remember { { rec: Recording -> inspectingMetadata = rec } }
    val onShare = remember(context) {
        { rec: Recording ->
            if (rec.id < 0L) {
                Toast.makeText(context, "Demo recording — share works on real files", Toast.LENGTH_SHORT).show()
            } else {
                shareRecording(context, rec)
            }
        }
    }
    val onExport = remember(exportLauncher) {
        { rec: Recording ->
            pendingExport = rec
            exportLauncher.launch(rec.fileName)
        }
    }
    val onDelete = remember { { rec: Recording -> pendingDelete = rec } }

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
                                CollapsingRecallTitle(
                                    subtitle = summaryStats.headerSubtitle,
                                    topAppBarState = largeScrollBehavior.state,
                                )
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
                        subtitle = summaryStats.headerSubtitle,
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
                val showSetup = !effectiveStatus.ready || (!effectiveStatus.complete && !settings.hideSetupHints)
                val suppressEmptyForHero = styleConfig.setupEmptyStyle == SetupEmptyOption.A_WELCOME_HERO &&
                    !effectiveStatus.ready
                val isInlinePlayback = styleConfig.playbackStyle != PlaybackStyleOption.C_BOTTOM_SHEET

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        top = 4.dp,
                        bottom = if (showMiniPlayer) 96.dp else 28.dp,
                    ),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (scanning) {
                        item(key = "scanning", contentType = "scanning") {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }

                    if (styleConfig.showFilterChips && summaryStats.hasDirections) {
                        item(key = "filters", contentType = "filters") {
                            DirectionFilterRow(
                                selected = directionFilter,
                                totalCount = summaryStats.totalCount,
                                incomingCount = summaryStats.incomingCount,
                                outgoingCount = summaryStats.outgoingCount,
                                onSelect = { directionFilter = it },
                            )
                        }
                    }

                    if (showSetup) {
                        item(key = "setup", contentType = "setup") {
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

                    val preparingLargeList = effectiveRecordings.isNotEmpty() && displayItems.isEmpty()
                    if (entries.isEmpty() && !suppressEmptyForHero && !preparingLargeList) {
                        item(key = "empty", contentType = "empty") {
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

                    items(
                        items = entries,
                        key = { entry ->
                            when (entry) {
                                is RecordingsListEntry.DayHeader -> "day-${entry.dayMs}"
                                is RecordingsListEntry.CallItem -> entry.item.recording.id
                            }
                        },
                        contentType = { entry ->
                            when (entry) {
                                is RecordingsListEntry.DayHeader -> "day"
                                is RecordingsListEntry.CallItem -> {
                                    if (isInlinePlayback && expandedId == entry.item.recording.id) "call_expanded"
                                    else "call"
                                }
                            }
                        },
                    ) { entry ->
                        when (entry) {
                            is RecordingsListEntry.DayHeader -> {
                                DayHeaderRow(
                                    label = entry.label,
                                    countLabel = entry.countLabel,
                                    visuals = rowVisuals,
                                )
                            }

                            is RecordingsListEntry.CallItem -> {
                                val rec = entry.item.recording
                                val isExpanded = isInlinePlayback && expandedId == rec.id
                                val isPlayingRow = currentPlayingId == rec.id && isCurrentlyPlaying

                                RecordingRow(
                                    item = entry.item,
                                    expanded = isExpanded,
                                    isPlaying = isPlayingRow,
                                    isFirstInGroup = entry.isFirstInGroup,
                                    isLastInGroup = entry.isLastInGroup,
                                    listStyle = styleConfig.listStyle,
                                    avatarStyle = styleConfig.avatarStyle,
                                    cohesiveMotion = cohesiveMotion,
                                    visuals = rowVisuals,
                                    onRowClick = onRowClick,
                                    expandedContent = if (isExpanded) {
                                        {
                                            ExpandedCallControls(
                                                recording = rec,
                                                player = player,
                                                cohesiveMotion = cohesiveMotion,
                                                onShowMetadata = onShowMetadata,
                                                onShare = onShare,
                                                onExport = onExport,
                                                onDelete = onDelete,
                                            )
                                        }
                                    } else null,
                                )
                            }
                        }
                    }
                }
            }

            // Floating bottom mini-player (Option 4A)
            AnimatedVisibility(
                visible = showMiniPlayer && currentPlayingRecording != null,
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
                            val targetIdx = entries.indexOfFirst {
                                it is RecordingsListEntry.CallItem && it.item.recording.id == playingRec.id
                            }
                            if (targetIdx >= 0) {
                                scope.launch { listState.animateScrollToItem(targetIdx) }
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
            visuals = rowVisuals,
            cohesiveMotion = cohesiveMotion,
            onDismiss = { playingSheetRecording = null },
            onShowMetadata = {
                playingSheetRecording = null
                inspectingMetadata = recording
            },
            onShare = { onShare(recording) },
            onExport = { onExport(recording) },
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

/**
 * Isolates reading `topAppBarState.collapsedFraction` inside draw-phase `graphicsLayer`
 * so scrolling the collapsing LargeTopAppBar triggers zero recompositions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollapsingRecallTitle(
    subtitle: String?,
    topAppBarState: TopAppBarState,
) {
    Column {
        Text("Recall")
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer {
                    alpha = (1f - topAppBarState.collapsedFraction * 2.2f).coerceIn(0f, 1f)
                },
            )
        }
    }
}

@Composable
private fun DayHeaderRow(
    label: String,
    countLabel: String,
    visuals: CallRowVisuals,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            style = visuals.dayHeaderStyle,
            maxLines = 1,
        )
        BasicText(
            text = countLabel,
            style = visuals.dayCountStyle,
            maxLines = 1,
        )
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
        shape = PillShape,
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
            shape = PillShape,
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

/**
 * Minimal-node, zero-clip, skippable call row built for locked 60/120fps fast flinging:
 * - Zero painterResource() / VectorPainter subcompositions per row (shared hoisted Painters)
 * - Zero MaterialTheme / CompositionLocal / TextStyle.merge() reads per row (direct BasicText)
 * - Zero .clip() outline layers & zero HorizontalDivider child nodes (drawn in drawBehind)
 * - Fixed 66.dp header height for fast O(1) measurement
 */
@Composable
private fun RecordingRow(
    item: RecordingDisplayItem,
    expanded: Boolean,
    isPlaying: Boolean,
    isFirstInGroup: Boolean,
    isLastInGroup: Boolean,
    listStyle: ListStyleOption,
    avatarStyle: AvatarStyleOption,
    cohesiveMotion: Boolean,
    visuals: CallRowVisuals,
    onRowClick: (Recording) -> Unit,
    expandedContent: (@Composable () -> Unit)?,
) {
    val containerColor = when (listStyle) {
        ListStyleOption.A_GROUPED_CARDS, ListStyleOption.B_FLOATING_CARDS ->
            if (expanded || isPlaying) visuals.surfaceContainerHigh else visuals.surfaceContainerLow
        ListStyleOption.C_MINIMAL_FLAT ->
            if (expanded || isPlaying) visuals.surfaceContainerLow else Color.Transparent
    }
    val drawDivider = !isLastInGroup && listStyle != ListStyleOption.B_FLOATING_CARDS

    val outerModifier = when (listStyle) {
        ListStyleOption.A_GROUPED_CARDS -> Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        ListStyleOption.B_FLOATING_CARDS -> Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        ListStyleOption.C_MINIMAL_FLAT ->
            if (expanded || isPlaying) Modifier.fillMaxWidth().padding(horizontal = 8.dp) else Modifier.fillMaxWidth()
    }

    val backgroundModifier = outerModifier.drawBehind {
        if (containerColor != Color.Transparent) {
            drawRowCardBackground(
                color = containerColor,
                listStyle = listStyle,
                isFirstInGroup = isFirstInGroup,
                isLastInGroup = isLastInGroup,
                highlighted = expanded || isPlaying,
            )
        }
        if (drawDivider) {
            val stroke = 1.dp.toPx()
            val y = size.height - stroke * 0.5f
            drawLine(
                color = visuals.dividerColor,
                start = Offset(70.dp.toPx(), y),
                end = Offset(size.width - 16.dp.toPx(), y),
                strokeWidth = stroke,
            )
        }
    }

    if (expandedContent == null) {
        // Collapsed fast path: single Row with only 4 leaf children (no outer Column)
        Row(
            modifier = backgroundModifier
                .height(66.dp)
                .clickable { onRowClick(item.recording) }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CallerAvatar(
                direction = item.recording.direction,
                initials = item.initials,
                avatarStyle = avatarStyle,
                isPlaying = isPlaying,
                visuals = visuals,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp, end = 10.dp),
            ) {
                BasicText(
                    text = item.title,
                    style = if (isPlaying) visuals.playingTitleStyle else visuals.titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    text = item.subtitleText,
                    style = visuals.subtitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            DurationBadge(
                durationText = item.durationText,
                isPlaying = isPlaying,
                visuals = visuals,
            )
        }
    } else {
        // Expanded path (at most 1 row on screen at a time)
        val expandedMod = if (cohesiveMotion) {
            backgroundModifier.animateContentSize(
                animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
            )
        } else backgroundModifier

        Column(modifier = expandedMod) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .clickable { onRowClick(item.recording) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CallerAvatar(
                    direction = item.recording.direction,
                    initials = item.initials,
                    avatarStyle = avatarStyle,
                    isPlaying = isPlaying,
                    visuals = visuals,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp, end = 10.dp),
                ) {
                    BasicText(
                        text = item.title,
                        style = if (isPlaying) visuals.playingTitleStyle else visuals.titleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    BasicText(
                        text = item.subtitleText,
                        style = visuals.subtitleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                DurationBadge(
                    durationText = item.durationText,
                    isPlaying = isPlaying,
                    visuals = visuals,
                )
            }
            expandedContent()
        }
    }
}

/** Draws card background with zero Path/Shape allocations and zero hardware outline clipping. */
private fun DrawScope.drawRowCardBackground(
    color: Color,
    listStyle: ListStyleOption,
    isFirstInGroup: Boolean,
    isLastInGroup: Boolean,
    highlighted: Boolean,
) {
    when (listStyle) {
        ListStyleOption.A_GROUPED_CARDS -> {
            val r = 20.dp.toPx()
            when {
                isFirstInGroup && isLastInGroup -> {
                    drawRoundRect(color = color, cornerRadius = CornerRadius(r, r))
                }
                isFirstInGroup -> {
                    drawRoundRect(color = color, cornerRadius = CornerRadius(r, r))
                    val fillH = (size.height - r).coerceAtLeast(0f)
                    if (fillH > 0f) drawRect(color = color, topLeft = Offset(0f, r), size = Size(size.width, fillH))
                }
                isLastInGroup -> {
                    drawRoundRect(color = color, cornerRadius = CornerRadius(r, r))
                    val fillH = (size.height - r).coerceAtLeast(0f)
                    if (fillH > 0f) drawRect(color = color, topLeft = Offset.Zero, size = Size(size.width, fillH))
                }
                else -> {
                    drawRect(color = color)
                }
            }
        }
        ListStyleOption.B_FLOATING_CARDS -> {
            val r = 18.dp.toPx()
            drawRoundRect(color = color, cornerRadius = CornerRadius(r, r))
        }
        ListStyleOption.C_MINIMAL_FLAT -> {
            if (highlighted) {
                val r = 16.dp.toPx()
                drawRoundRect(color = color, cornerRadius = CornerRadius(r, r))
            } else {
                drawRect(color = color)
            }
        }
    }
}

@Composable
private fun ExpandedCallControls(
    recording: Recording,
    player: PlayerController,
    cohesiveMotion: Boolean,
    onShowMetadata: (Recording) -> Unit,
    onShare: (Recording) -> Unit,
    onExport: (Recording) -> Unit,
    onDelete: (Recording) -> Unit,
) {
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
            onShowMetadata = { onShowMetadata(recording) },
            onShare = { onShare(recording) },
            onExport = { onExport(recording) },
            onDelete = { onDelete(recording) },
        )
    }
}

@Composable
private fun CallerAvatar(
    direction: Direction,
    initials: String?,
    avatarStyle: AvatarStyleOption,
    isPlaying: Boolean,
    visuals: CallRowVisuals,
) {
    val bgColor = when {
        isPlaying -> visuals.primary
        direction == Direction.INCOMING -> visuals.primaryContainer
        direction == Direction.OUTGOING -> visuals.tertiaryContainer
        else -> visuals.surfaceContainerHighest
    }
    val iconFilter = when {
        isPlaying -> visuals.onPrimaryFilter
        direction == Direction.INCOMING -> visuals.onPrimaryContainerFilter
        direction == Direction.OUTGOING -> visuals.onTertiaryContainerFilter
        else -> visuals.onSurfaceVariantFilter
    }
    val dirPainter20 = when (direction) {
        Direction.INCOMING -> visuals.incomingPainter20
        Direction.OUTGOING -> visuals.outgoingPainter20
        Direction.UNKNOWN -> visuals.unknownPainter20
    }

    if (avatarStyle == AvatarStyleOption.ICON || isPlaying) {
        val painter = if (isPlaying) visuals.playingPainter20 else dirPainter20
        Spacer(
            modifier = Modifier
                .size(42.dp)
                .drawBehind {
                    drawCircle(color = bgColor)
                    val iconPx = 20.dp.toPx()
                    val offset = (size.width - iconPx) * 0.5f
                    translate(left = offset, top = offset) {
                        with(painter) {
                            draw(size = Size(iconPx, iconPx), colorFilter = iconFilter)
                        }
                    }
                },
        )
    } else {
        val initialsStyle = when (direction) {
            Direction.INCOMING -> visuals.initialsInStyle
            Direction.OUTGOING -> visuals.initialsOutStyle
            Direction.UNKNOWN -> visuals.initialsUnknownStyle
        }
        val badgeColor = if (direction == Direction.INCOMING) visuals.primary else visuals.tertiary
        val badgeFilter = if (direction == Direction.INCOMING) visuals.onPrimaryFilter else visuals.onTertiaryFilter
        val cornerPainter10 = if (direction == Direction.INCOMING) visuals.incomingPainter10 else visuals.outgoingPainter10
        Box(
            modifier = Modifier
                .size(42.dp)
                .drawBehind {
                    drawCircle(color = bgColor)
                    if (initials == null) {
                        val iconPx = 20.dp.toPx()
                        val offset = (size.width - iconPx) * 0.5f
                        translate(left = offset, top = offset) {
                            with(visuals.unknownPainter20) {
                                draw(size = Size(iconPx, iconPx), colorFilter = iconFilter)
                            }
                        }
                    }
                    if (direction != Direction.UNKNOWN) {
                        val outerR = 8.5.dp.toPx()
                        val innerR = 7.dp.toPx()
                        val center = Offset(size.width - outerR, size.height - outerR)
                        drawCircle(color = visuals.surface, radius = outerR, center = center)
                        drawCircle(color = badgeColor, radius = innerR, center = center)
                        val miniPx = 10.dp.toPx()
                        translate(left = center.x - miniPx * 0.5f, top = center.y - miniPx * 0.5f) {
                            with(cornerPainter10) {
                                draw(size = Size(miniPx, miniPx), colorFilter = badgeFilter)
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (initials != null) {
                BasicText(text = initials, style = initialsStyle, maxLines = 1)
            }
        }
    }
}

@Composable
private fun DurationBadge(
    durationText: String,
    isPlaying: Boolean,
    visuals: CallRowVisuals,
) {
    val bgColor = if (isPlaying) visuals.primaryContainer else visuals.badgeBg
    if (!isPlaying) {
        // Collapsed fast path: single BasicText leaf node with pill drawn behind (zero Row, zero clip)
        BasicText(
            text = durationText,
            style = visuals.durationStyle,
            maxLines = 1,
            modifier = Modifier
                .drawBehind {
                    val r = size.height * 0.5f
                    drawRoundRect(color = bgColor, cornerRadius = CornerRadius(r, r))
                }
                .padding(horizontal = 9.dp, vertical = 4.dp),
        )
    } else {
        Row(
            modifier = Modifier
                .drawBehind {
                    val r = size.height * 0.5f
                    drawRoundRect(color = bgColor, cornerRadius = CornerRadius(r, r))
                }
                .padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Spacer(
                modifier = Modifier
                    .size(13.dp)
                    .drawBehind {
                        with(visuals.playingPainter13) {
                            draw(size = size, colorFilter = visuals.onPrimaryContainerFilter)
                        }
                    },
            )
            BasicText(
                text = durationText,
                style = visuals.playingDurationStyle,
                maxLines = 1,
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
                text = RecordingsListBuilder.formatDurationFast(position.toLong()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = RecordingsListBuilder.formatDurationFast(duration),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val speedLabel = if (player.playbackSpeed % 1f == 0f) {
                "${player.playbackSpeed.toInt()}x"
            } else {
                "${player.playbackSpeed}x"
            }
            Box(
                modifier = Modifier
                    .clip(PillShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable { player.cycleSpeed() }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    text = speedLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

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
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(ActionPillShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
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
        shape = MiniPlayerShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), MiniPlayerShape)
            .clip(MiniPlayerShape)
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
                        text = "${RecordingsListBuilder.formatDurationFast(player.positionMs.toLong())} / ${RecordingsListBuilder.formatDurationFast(duration)}",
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingBottomSheet(
    recording: Recording,
    player: PlayerController,
    visuals: CallRowVisuals,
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
        shape = SheetTopShape,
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
                    direction = recording.direction,
                    initials = null,
                    avatarStyle = AvatarStyleOption.ICON,
                    isPlaying = player.currentId == recording.id && player.isPlaying,
                    visuals = visuals,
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
                shape = GroupSingleShape,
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
        shape = SheetTopShape,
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

            Surface(
                shape = FloatingCardShape,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(FloatingCardShape)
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

            Surface(
                shape = FloatingCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(FloatingCardShape)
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
        shape = SheetTopShape,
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
                            value = RecordingsListBuilder.formatDurationFast(effectiveDuration),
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
                    shape = FloatingCardShape,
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
        shape = PillShape,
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
        shape = FloatingCardShape,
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
