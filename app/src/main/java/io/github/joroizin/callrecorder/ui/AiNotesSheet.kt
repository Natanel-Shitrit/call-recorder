package io.github.joroizin.callrecorder.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.joroizin.callrecorder.R
import io.github.joroizin.callrecorder.ai.MatchReason
import io.github.joroizin.callrecorder.ai.SearchHit
import io.github.joroizin.callrecorder.data.AiStatus
import io.github.joroizin.callrecorder.data.Recording
import io.github.joroizin.callrecorder.data.TranscriptSegment

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiNotesSheet(
    recording: Recording,
    hasSttModel: Boolean,
    player: PlayerController,
    onProcess: (Recording, Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isBusy = recording.aiStatus in setOf(
        AiStatus.QUEUED,
        AiStatus.TRANSCRIBING,
        AiStatus.SUMMARIZING,
        AiStatus.INDEXING,
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Hero Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sparkle),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = recording.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val statusMeta = buildList {
                        add(aiStatusLabel(recording.aiStatus))
                        recording.language?.takeIf { it.isNotBlank() }?.let { add(it.uppercase()) }
                        if (recording.durationMs > 0L) {
                            add(RecordingsListBuilder.formatDurationFast(recording.durationMs))
                        }
                    }.joinToString(" · ")
                    Text(
                        text = statusMeta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (recording.hasAiNotes) {
                    TextButton(
                        onClick = {
                            val copied = buildCopyableNotesText(recording)
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("Call AI Notes", copied))
                            Toast.makeText(context, "AI notes copied", Toast.LENGTH_SHORT).show()
                        },
                    ) { Text("Copy") }
                }
            }

            if (isBusy) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = aiStatusLabel(recording.aiStatus),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            if (recording.aiStatus == AiStatus.ERROR && !recording.aiError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = recording.aiError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            // Summary + Key Points Card
            val summary = recording.summary?.takeIf { it.isNotBlank() }
            if (summary != null || recording.keyPoints.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Summary",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (summary != null) {
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    textDirection = TextDirection.Content,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (recording.keyPoints.isNotEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Key points",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (point in recording.keyPoints) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "• $point",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                textDirection = TextDirection.Content,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Interactive Tap-to-Seek Transcript
            if (recording.segments.isNotEmpty() || !recording.transcript.isNullOrBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Transcript",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (recording.segments.isNotEmpty()) {
                            Text(
                                text = "Tap any line to jump audio",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (recording.segments.isNotEmpty()) {
                        val activePosMs = if (player.currentId == recording.id) player.positionMs.toLong() else -1L
                        for (seg in recording.segments) {
                            val isActive = activePosMs >= seg.startMs &&
                                (seg.endMs <= seg.startMs || activePosMs <= seg.endMs)
                            TranscriptSegmentRow(
                                segment = seg,
                                isActive = isActive,
                                onSeek = {
                                    player.playFrom(
                                        context = context,
                                        id = recording.id,
                                        uri = recording.contentUri,
                                        seekMs = seg.startMs.toInt(),
                                    )
                                },
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = recording.transcript.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    textDirection = TextDirection.Content,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                            )
                        }
                    }
                }
            } else if (!isBusy) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = if (hasSttModel) "Ready to transcribe offline" else "No AI model imported yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (hasSttModel) {
                                "Run local speech-to-text and summarization strictly on this device with zero internet access."
                            } else {
                                "Import a Whisper GGML model (such as ivrit.ai for Hebrew) or a sherpa-onnx folder in Settings to unlock offline AI notes and Smart Search."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (hasSttModel) {
                            FilledTonalButton(onClick = { onProcess(recording, false) }) {
                                Text("Transcribe & Summarize")
                            }
                        } else {
                            FilledTonalButton(onClick = {
                                onDismiss()
                                onOpenSettings()
                            }) {
                                Text("Open AI Settings")
                            }
                        }
                    }
                }
            }

            // Re-run button when already processed
            if (recording.hasAiNotes && hasSttModel && !isBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(onClick = { onProcess(recording, true) }) {
                        Text("Re-process")
                    }
                }
            }
        }
    }
}

@Composable
private fun TranscriptSegmentRow(
    segment: TranscriptSegment,
    isActive: Boolean,
    onSeek: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSeek),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
            ) {
                Text(
                    text = RecordingsListBuilder.formatDurationFast(segment.startMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Text(
                text = segment.text,
                style = MaterialTheme.typography.bodyMedium.copy(
                    textDirection = TextDirection.Content,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun SmartSearchHitCard(
    hit: SearchHit,
    onOpenNotes: (Recording) -> Unit,
    onPlayFrom: (Recording, Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rec = hit.recording
    val reasonLabel = when (hit.reason) {
        MatchReason.CALLER -> "Caller"
        MatchReason.SUMMARY -> "Summary"
        MatchReason.TRANSCRIPT -> "Transcript"
        MatchReason.SEMANTIC -> "Semantic match"
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clickable { onOpenNotes(rec) },
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = rec.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = reasonLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }

            hit.snippet?.takeIf { it.isNotBlank() }?.let { snippet ->
                Text(
                    text = snippet,
                    style = MaterialTheme.typography.bodySmall.copy(
                        textDirection = TextDirection.Content,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val jumpMs = hit.matchedTimestampMs
                if (jumpMs != null) {
                    FilledTonalButton(
                        onClick = { onPlayFrom(rec, jumpMs) },
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_play),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Play ${RecordingsListBuilder.formatDurationFast(jumpMs)}")
                    }
                } else {
                    FilledTonalButton(onClick = { onPlayFrom(rec, 0L) }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_play),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Play")
                    }
                }
                TextButton(onClick = { onOpenNotes(rec) }) {
                    Text("Open AI Notes")
                }
            }
        }
    }
}

fun aiStatusLabel(status: AiStatus): String = when (status) {
    AiStatus.NONE -> "Not processed"
    AiStatus.QUEUED -> "Queued for AI…"
    AiStatus.TRANSCRIBING -> "Transcribing…"
    AiStatus.SUMMARIZING -> "Summarizing…"
    AiStatus.INDEXING -> "Indexing…"
    AiStatus.DONE -> "AI Notes ready"
    AiStatus.ERROR -> "AI processing failed"
}

private fun buildCopyableNotesText(rec: Recording): String = buildString {
    appendLine(rec.title)
    rec.summary?.takeIf { it.isNotBlank() }?.let {
        appendLine()
        appendLine("Summary:")
        appendLine(it)
    }
    if (rec.keyPoints.isNotEmpty()) {
        appendLine()
        appendLine("Key points:")
        for (p in rec.keyPoints) appendLine("- $p")
    }
    rec.transcript?.takeIf { it.isNotBlank() }?.let {
        appendLine()
        appendLine("Transcript:")
        appendLine(it)
    }
}.trim()
