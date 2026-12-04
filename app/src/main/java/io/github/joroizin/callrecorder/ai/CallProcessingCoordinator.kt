package io.github.joroizin.callrecorder.ai

import android.content.Context
import io.github.joroizin.callrecorder.data.AiStatus
import io.github.joroizin.callrecorder.data.CallRecordingsScanner
import io.github.joroizin.callrecorder.data.DiagLog
import io.github.joroizin.callrecorder.data.RecordingStore
import io.github.joroizin.callrecorder.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

data class ProcessingUiState(
    val scanning: Boolean = false,
    val activeRecordingId: Long? = null,
    val activeTitle: String? = null,
    val activeStage: String? = null,
    val queuedCount: Int = 0,
    val lastSyncCount: Int? = null,
) {
    val isBusy: Boolean get() = activeRecordingId != null
}

/**
 * Coordinates scanning GrapheneOS's `Recordings/CallRecordings`, running the serialized on-device
 * AI pipeline (Whisper -> LLM summary -> chunk embeddings), and answering Smart Search queries.
 */
class CallProcessingCoordinator(
    context: Context,
    private val store: RecordingStore,
    private val settings: SettingsStore,
    private val engine: AiEngine = LlamatikAiEngine(),
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Long>(Channel.UNLIMITED)
    private val queuedIds = Collections.synchronizedSet(HashSet<Long>())

    private val _state = MutableStateFlow(ProcessingUiState())
    val state: StateFlow<ProcessingUiState> = _state

    init {
        scope.launch {
            for (recordingId in queue) {
                queuedIds.remove(recordingId)
                updateQueueCount()
                processRecording(recordingId)
            }
        }
    }

    fun syncRecordingsAsync() {
        scope.launch { syncRecordings() }
    }

    suspend fun syncRecordings(): Int = withContext(Dispatchers.IO) {
        if (_state.value.scanning) return@withContext store.recordings.value.size
        _state.value = _state.value.copy(scanning = true)
        try {
            val currentSettings = settings.flow.value
            val discovered = CallRecordingsScanner.scan(appContext, currentSettings)
            val newIds = store.syncDiscovered(discovered)
            DiagLog.log("sync: found ${discovered.size} recording(s), ${newIds.size} new")
            _state.value = _state.value.copy(lastSyncCount = discovered.size)
            if (currentSettings.autoProcessNewCalls && currentSettings.hasWhisperModel) {
                newIds.forEach(::enqueueRecording)
            }
            discovered.size
        } catch (e: Exception) {
            DiagLog.log("sync error: ${e.message}")
            store.recordings.value.size
        } finally {
            _state.value = _state.value.copy(scanning = false)
        }
    }

    fun enqueueRecording(recordingId: Long) {
        if (queuedIds.add(recordingId)) {
            queue.trySend(recordingId)
            updateQueueCount()
        }
    }

    fun enqueueAllUnprocessed(): Int {
        val currentSettings = settings.flow.value
        val targets = store.recordings.value.filter { rec ->
            val needsTranscript = rec.transcript.isNullOrBlank() && currentSettings.hasWhisperModel
            val needsSummary = !rec.transcript.isNullOrBlank() && rec.summary.isNullOrBlank() && currentSettings.hasLlmModel
            val needsRetry = rec.aiStatus == AiStatus.FAILED && currentSettings.hasWhisperModel
            needsTranscript || needsSummary || needsRetry
        }
        targets.forEach { enqueueRecording(it.id) }
        return targets.size
    }

    /**
     * Executes natural-language Smart Search across all calls.
     * - Always runs instant Unicode-aware lexical matching across caller, summary, and transcript chunks.
     * - When an embedding model is configured, embeds the query on-device for semantic vector search.
     * - When an LLM is configured without an embedding model (or when [useLlmExpansion] is requested),
     *   extracts natural-language synonyms/keywords via the local LLM to improve conceptual recall.
     */
    suspend fun smartSearch(query: String, useAiSemantic: Boolean = true): List<SearchHit> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext emptyList()

            val recordings = store.recordings.value
            val chunks = store.loadAllChunks()
            val cfg = settings.flow.value

            var queryEmbedding: FloatArray? = null
            var expandedKeywords: List<String> = emptyList()

            if (useAiSemantic && !_state.value.isBusy) {
                val embedPath = cfg.embedModelPath
                val hasStoredEmbeddings = chunks.any { it.embedding != null && it.embedding.isNotEmpty() }
                if (!embedPath.isNullOrBlank() && File(embedPath).exists() && hasStoredEmbeddings) {
                    queryEmbedding = runCatching { engine.embedQuery(trimmed, embedPath) }.getOrNull()
                } else if (!cfg.llmModelPath.isNullOrBlank() && File(cfg.llmModelPath).exists() && trimmed.contains(' ')) {
                    // Natural-language multi-word query without dedicated embedder: expand via local LLM.
                    expandedKeywords = runCatching { engine.expandQueryKeywords(trimmed, cfg.llmModelPath) }
                        .getOrDefault(emptyList())
                }
            }

            SmartSearchEngine.search(
                query = trimmed,
                recordings = recordings,
                chunks = chunks,
                queryEmbedding = queryEmbedding,
                expandedKeywords = expandedKeywords,
            )
        }

    private suspend fun processRecording(recordingId: Long) {
        val rec = store.getById(recordingId) ?: return
        val cfg = settings.flow.value
        val whisperPath = cfg.whisperModelPath?.takeIf { File(it).exists() }
        val llmPath = cfg.llmModelPath?.takeIf { File(it).exists() }
        val embedPath = cfg.embedModelPath?.takeIf { File(it).exists() }

        if (whisperPath == null && rec.transcript.isNullOrBlank()) {
            store.updateAiStatus(recordingId, AiStatus.FAILED, "Import a Whisper model in Settings to transcribe.")
            return
        }

        val tempWav = File(appContext.cacheDir, "whisper_${recordingId}.wav")
        try {
            var transcript = rec.transcript.orEmpty()
            var segments = rec.segments

            // Step 1: Transcription (if not already transcribed)
            if (transcript.isBlank() && whisperPath != null) {
                setStage(recordingId, rec.title, "Decoding audio…")
                store.updateAiStatus(recordingId, AiStatus.TRANSCRIBING)
                AudioWavDecoder.decodeTo16kMonoWav(appContext, rec.contentUri, tempWav)

                setStage(recordingId, rec.title, "Transcribing with Whisper…")
                val result = engine.transcribe(
                    wavFile = tempWav,
                    whisperModelPath = whisperPath,
                    languageCode = cfg.transcriptionLanguage.code,
                )
                transcript = result.fullText
                segments = result.segments

                val nextAfterWhisper = when {
                    transcript.isBlank() -> AiStatus.READY
                    llmPath != null -> AiStatus.SUMMARIZING
                    embedPath != null -> AiStatus.EMBEDDING
                    else -> AiStatus.READY
                }
                store.saveTranscription(
                    id = recordingId,
                    language = result.language,
                    transcript = transcript,
                    segments = segments,
                    nextStatus = nextAfterWhisper,
                )
                DiagLog.log("ai: transcribed id=$recordingId (${segments.size} segments, lang=${result.language ?: "?"})")
            }

            if (transcript.isBlank()) {
                store.updateAiStatus(recordingId, AiStatus.READY)
                return
            }

            // Step 2: Summarization via local GGUF LLM (if configured)
            if (llmPath != null && store.getById(recordingId)?.summary.isNullOrBlank()) {
                setStage(recordingId, rec.title, "Summarizing call…")
                store.updateAiStatus(recordingId, AiStatus.SUMMARIZING)
                val summary = engine.summarize(
                    transcript = transcript,
                    callTitle = rec.title,
                    llmModelPath = llmPath,
                )
                val nextAfterSummary = if (embedPath != null) AiStatus.EMBEDDING else AiStatus.READY
                store.saveSummary(
                    id = recordingId,
                    summary = summary.summary,
                    keyPoints = summary.keyPoints,
                    nextStatus = nextAfterSummary,
                )
                DiagLog.log("ai: summarized id=$recordingId (${summary.keyPoints.size} key points)")
            }

            // Step 3: Chunking + optional semantic embeddings for Smart Search
            val baseChunks = TranscriptChunker.chunk(
                recordingId = recordingId,
                segments = segments,
                fallbackTranscript = transcript,
            )
            if (embedPath != null && baseChunks.isNotEmpty()) {
                setStage(recordingId, rec.title, "Indexing for Smart Search…")
                store.updateAiStatus(recordingId, AiStatus.EMBEDDING)
                val vectors = engine.embedTexts(baseChunks.map { it.text }, embedPath)
                val embeddedChunks = baseChunks.mapIndexed { i, chunk ->
                    chunk.copy(embedding = vectors.getOrNull(i)?.takeIf { it.isNotEmpty() })
                }
                store.saveChunks(recordingId, embeddedChunks, AiStatus.READY)
                DiagLog.log("ai: embedded id=$recordingId (${embeddedChunks.size} chunks)")
            } else {
                store.saveChunks(recordingId, baseChunks, AiStatus.READY)
            }
        } catch (e: Exception) {
            DiagLog.log("ai error id=$recordingId: ${e.message}")
            store.updateAiStatus(recordingId, AiStatus.FAILED, e.message ?: "Processing failed")
        } finally {
            runCatching { tempWav.delete() }
            clearStage()
        }
    }

    private fun setStage(recordingId: Long, title: String, stage: String) {
        _state.value = _state.value.copy(
            activeRecordingId = recordingId,
            activeTitle = title,
            activeStage = stage,
            queuedCount = queuedIds.size,
        )
    }

    private fun clearStage() {
        _state.value = _state.value.copy(
            activeRecordingId = null,
            activeTitle = null,
            activeStage = null,
            queuedCount = queuedIds.size,
        )
    }

    private fun updateQueueCount() {
        _state.value = _state.value.copy(queuedCount = queuedIds.size)
    }
}
