package io.github.joroizin.callrecorder.ai

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.github.joroizin.callrecorder.data.AiStatus
import io.github.joroizin.callrecorder.data.DiagLog
import io.github.joroizin.callrecorder.data.RecordingStore
import io.github.joroizin.callrecorder.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

data class ProcessingState(
    val activeRecordingId: Long? = null,
    val activeStage: AiStatus = AiStatus.NONE,
    /** Live sub-step description (e.g. "Decoding audio…", "Separating speakers…", "Transcribing part 2 of 4…"). */
    val detailLabel: String? = null,
    /** Overall 0f..1f pipeline progress for [activeRecordingId], or null when indeterminate. */
    val progress: Float? = null,
    val pendingCount: Int = 0,
    val lastError: String? = null,
) {
    val isBusy: Boolean get() = activeRecordingId != null || pendingCount > 0
}

/**
 * Orchestrates on-device AI processing (decode -> STT -> summarize -> chunk/embed) via AndroidX
 * [WorkManager] so long calls survive backgrounding, and exposes hybrid Smart Search.
 */
class CallProcessingCoordinator(
    context: Context,
    private val store: RecordingStore,
    private val settings: SettingsStore,
    private val modelManager: ModelManager,
    private val transcriptionEngine: TranscriptionEngine,
    private val summarizationEngine: SummarizationEngine,
    private val embeddingEngine: EmbeddingEngine,
    private val releaseCachedModels: suspend () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }

    private val _state = MutableStateFlow(ProcessingState())
    val state: StateFlow<ProcessingState> = _state

    /** Enqueues a single recording for on-device transcription / summarization / indexing. */
    fun enqueueRecording(recordingId: Long, force: Boolean = false) {
        val cfg = settings.flow.value
        if (!cfg.hasSttModel && !cfg.hasLlmModel && !cfg.hasEmbedModel) return
        store.setAiStatus(recordingId, AiStatus.QUEUED)
        submitWork(
            ids = listOf(recordingId),
            mode = CallProcessingWorker.MODE_PROCESS_SINGLE,
            force = force,
            policy = ExistingWorkPolicy.APPEND_OR_REPLACE,
        )
    }

    /** Enqueues all unprocessed calls (plus already-transcribed calls missing embeddings when configured). */
    fun enqueueAllUnprocessed() {
        val cfg = settings.flow.value
        val recordings = store.recordings.value
        val toProcess = if (cfg.hasSttModel) {
            recordings
                .filter { it.aiStatus == AiStatus.NONE || it.aiStatus == AiStatus.ERROR || it.transcript.isNullOrBlank() }
                .map { it.id }
        } else if (cfg.hasLlmModel) {
            recordings
                .filter { !it.transcript.isNullOrBlank() && it.summary.isNullOrBlank() }
                .map { it.id }
        } else {
            emptyList()
        }

        if (toProcess.isNotEmpty()) {
            for (id in toProcess) store.setAiStatus(id, AiStatus.QUEUED)
            submitWork(
                ids = toProcess,
                mode = CallProcessingWorker.MODE_PROCESS_SINGLE,
                force = false,
                policy = ExistingWorkPolicy.APPEND_OR_REPLACE,
            )
        }

        if (cfg.hasEmbedModel) {
            reindexMissingEmbeddings()
        }
    }

    /** Re-indexes already-transcribed calls whose chunks lack vector embeddings (e.g. after importing an embed model). */
    fun reindexMissingEmbeddings() {
        if (!settings.flow.value.hasEmbedModel) return
        val ids = store.findRecordingIdsMissingEmbeddings()
        if (ids.isEmpty()) return
        submitWork(
            ids = ids,
            mode = CallProcessingWorker.MODE_REINDEX_EMBEDDINGS,
            force = false,
            policy = ExistingWorkPolicy.APPEND_OR_REPLACE,
        )
    }

    /** Cancels any pending or running background AI work and resets queued states cleanly. */
    fun cancelAll() {
        workManager.cancelUniqueWork(CallProcessingWorker.UNIQUE_WORK_NAME)
        for (rec in store.recordings.value) {
            if (rec.aiStatus in setOf(AiStatus.QUEUED, AiStatus.TRANSCRIBING, AiStatus.SUMMARIZING, AiStatus.INDEXING)) {
                val fallback = if (rec.hasAiNotes) AiStatus.DONE else AiStatus.NONE
                store.setAiStatus(rec.id, fallback)
            }
        }
        _state.value = ProcessingState()
    }

    /** Runs the full local pipeline for one recording (invoked sequentially from [CallProcessingWorker]). */
    suspend fun processRecordingNow(recordingId: Long, force: Boolean = false) = withContext(Dispatchers.IO) {
        val rec = store.getById(recordingId) ?: return@withContext
        val cfg = settings.flow.value

        try {
            if (force) {
                store.clearAiNotes(recordingId)
            }
            var transcript = if (force) "" else rec.transcript.orEmpty()
            var segments = if (force) emptyList() else rec.segments

            // Stage 1: Audio decode + optional Diarization + Speech-to-Text (0% -> 72%)
            val hasLlm = cfg.llmModelPath?.takeIf { File(it).exists() } != null
            val hasEmbed = cfg.embedModelPath?.takeIf { File(it).exists() } != null
            val sttWeight = when {
                hasLlm && hasEmbed -> 0.72f
                hasLlm -> 0.75f
                hasEmbed -> 0.85f
                else -> 0.96f
            }

            if (force || transcript.isBlank()) {
                val sttDescriptor = modelManager.resolveSttDescriptor(cfg.sttModelPath)
                    ?: error("No valid Speech-to-Text model configured.")
                val diarizationDescriptor = modelManager.resolveDiarizationDescriptor(cfg.diarizationModelPath)
                updateActive(recordingId, AiStatus.TRANSCRIBING, detail = "Decoding audio…", progress = 0.03f)
                val tempWav = File(appContext.cacheDir, "ai_wav_$recordingId.wav")
                try {
                    DiagLog.log("ai: decode start (id=$recordingId)")
                    AudioWavDecoder.decodeTo16kMonoWav(appContext, rec.contentUri, tempWav)
                    val out = transcriptionEngine.transcribe(
                        wavFile = tempWav,
                        model = sttDescriptor,
                        languageCode = cfg.sttLanguage,
                        threadOverride = cfg.sttThreads,
                        diarization = diarizationDescriptor,
                        diarizationSpeakers = cfg.diarizationSpeakers,
                        onProgress = { detail, stageFraction ->
                            val overall = stageFraction?.let { (0.04f + it.coerceIn(0f, 1f) * (sttWeight - 0.04f)) }
                            updateProgress(recordingId, AiStatus.TRANSCRIBING, detail = detail, progress = overall)
                        },
                    )
                    transcript = out.fullText
                    segments = out.segments
                    store.saveTranscript(recordingId, transcript, segments, out.language)
                    DiagLog.log("ai: stt done (id=$recordingId, segments=${segments.size})")
                } finally {
                    tempWav.delete()
                }
            }

            if (transcript.isBlank()) {
                store.markAiDone(recordingId)
                return@withContext
            }

            // Stage 2: Optional LLM Summarization (72% -> 92%)
            val llmPath = cfg.llmModelPath?.takeIf { File(it).exists() }
            if (llmPath != null && (force || rec.summary.isNullOrBlank())) {
                updateActive(
                    recordingId,
                    AiStatus.SUMMARIZING,
                    detail = "Summarizing call & key points…",
                    progress = (sttWeight + 0.05f).coerceAtMost(0.88f),
                )
                val summaryInput = if (segments.any { it.speaker != null }) {
                    segments.joinToString("\n") { seg ->
                        val prefix = seg.speaker?.let { "Speaker ${it + 1}: " }.orEmpty()
                        "$prefix${seg.text}"
                    }
                } else {
                    transcript
                }
                val summary = summarizationEngine.summarize(
                    transcript = summaryInput,
                    callTitle = rec.title,
                    modelPath = llmPath,
                    backendPreference = cfg.llmBackend,
                )
                if (summary.summary.isNotBlank() || summary.keyPoints.isNotEmpty()) {
                    store.saveSummary(recordingId, summary.summary, summary.keyPoints)
                }
                DiagLog.log("ai: summarize done (id=$recordingId, points=${summary.keyPoints.size})")
            }

            // Stage 3: Chunking + optional semantic embeddings (92% -> 100%)
            val baseChunks = TranscriptChunker.chunk(
                recordingId = recordingId,
                segments = segments,
                fallbackTranscript = transcript,
            )
            updateActive(
                recordingId,
                AiStatus.INDEXING,
                detail = if (hasEmbed) "Indexing ${baseChunks.size} chunks for Smart Search…" else "Saving search index…",
                progress = 0.93f,
            )
            val embedPath = cfg.embedModelPath?.takeIf { File(it).exists() }
            val finalChunks = if (embedPath != null && baseChunks.isNotEmpty()) {
                val vectors = embeddingEngine.embedTexts(
                    texts = baseChunks.map { ModelFormatDetector.formatEmbedDocument(embedPath, it.text) },
                    embedModelPath = embedPath,
                )
                baseChunks.mapIndexed { idx, chunk ->
                    chunk.copy(embedding = vectors.getOrNull(idx)?.takeIf { it.isNotEmpty() })
                }
            } else {
                baseChunks
            }
            store.replaceChunks(recordingId, finalChunks)
            store.markAiDone(recordingId)
            updateProgress(recordingId, AiStatus.DONE, detail = "Done", progress = 1f)
            DiagLog.log("ai: done (id=$recordingId, chunks=${finalChunks.size})")
        } catch (t: Throwable) {
            val msg = t.message?.take(240) ?: t.javaClass.simpleName
            DiagLog.log("ai: error (id=$recordingId, type=${t.javaClass.simpleName})")
            store.setAiStatus(recordingId, AiStatus.ERROR, msg)
            _state.value = _state.value.copy(lastError = msg)
        }
    }

    /** Generates embeddings for an already-transcribed recording without re-running STT or LLM. */
    suspend fun reindexRecordingEmbeddings(recordingId: Long) = withContext(Dispatchers.IO) {
        val rec = store.getById(recordingId) ?: return@withContext
        val transcript = rec.transcript?.takeIf { it.isNotBlank() } ?: return@withContext
        val embedPath = settings.flow.value.embedModelPath?.takeIf { File(it).exists() } ?: return@withContext

        try {
            updateActive(recordingId, AiStatus.INDEXING, detail = "Indexing embeddings for Smart Search…", progress = 0.25f)
            val existing = store.loadChunksForRecording(recordingId)
            val baseChunks = existing.ifEmpty {
                TranscriptChunker.chunk(recordingId, rec.segments, fallbackTranscript = transcript)
            }
            if (baseChunks.isEmpty()) return@withContext
            updateProgress(recordingId, AiStatus.INDEXING, detail = "Embedding ${baseChunks.size} chunks…", progress = 0.55f)
            val vectors = embeddingEngine.embedTexts(
                texts = baseChunks.map { ModelFormatDetector.formatEmbedDocument(embedPath, it.text) },
                embedModelPath = embedPath,
            )
            val embedded = baseChunks.mapIndexed { idx, chunk ->
                chunk.copy(embedding = vectors.getOrNull(idx)?.takeIf { it.isNotEmpty() })
            }
            store.replaceChunks(recordingId, embedded)
            store.markAiDone(recordingId)
            DiagLog.log("ai: reindex embed done (id=$recordingId, chunks=${embedded.size})")
        } catch (t: Throwable) {
            DiagLog.log("ai: reindex embed error (id=$recordingId, type=${t.javaClass.simpleName})")
            store.setAiStatus(recordingId, AiStatus.DONE)
        }
    }

    internal suspend fun onWorkerFinished() {
        releaseCachedModels()
        _state.value = _state.value.copy(
            activeRecordingId = null,
            activeStage = AiStatus.NONE,
            detailLabel = null,
            progress = null,
            pendingCount = 0,
        )
    }

    /** Hybrid on-device Smart Search (lexical + optional semantic vector + optional LLM keyword expansion). */
    suspend fun smartSearch(query: String, useAiExpansion: Boolean = false): List<SearchHit> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext emptyList()

            val cfg = settings.flow.value
            val recordings = store.recordings.value
            val chunks = store.loadAllChunks()

            val embedPath = cfg.embedModelPath?.takeIf { File(it).exists() }
            val queryVector = if (embedPath != null && chunks.any { it.embedding != null }) {
                runCatching {
                    embeddingEngine.embedQuery(ModelFormatDetector.formatEmbedQuery(embedPath, trimmed), embedPath)
                }.getOrNull()
            } else {
                null
            }

            val expanded = if (useAiExpansion && queryVector == null) {
                val llmPath = cfg.llmModelPath?.takeIf { File(it).exists() }
                if (llmPath != null) {
                    runCatching {
                        summarizationEngine.expandQueryKeywords(trimmed, llmPath, cfg.llmBackend)
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            } else {
                emptyList()
            }

            SmartSearchEngine.search(
                query = trimmed,
                recordings = recordings,
                chunks = chunks,
                queryEmbedding = queryVector,
                expandedKeywords = expanded,
            )
        }

    private fun updateActive(
        recordingId: Long,
        stage: AiStatus,
        detail: String? = null,
        progress: Float? = null,
    ) {
        store.setAiStatus(recordingId, stage)
        _state.value = _state.value.copy(
            activeRecordingId = recordingId,
            activeStage = stage,
            detailLabel = detail,
            progress = progress,
            lastError = null,
        )
    }

    private fun updateProgress(
        recordingId: Long,
        stage: AiStatus,
        detail: String?,
        progress: Float?,
    ) {
        _state.value = _state.value.copy(
            activeRecordingId = recordingId,
            activeStage = stage,
            detailLabel = detail,
            progress = progress,
        )
    }

    private fun submitWork(
        ids: List<Long>,
        mode: String,
        force: Boolean,
        policy: ExistingWorkPolicy,
    ) {
        val cfg = settings.flow.value
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .setRequiresCharging(cfg.processOnlyWhileCharging)
            .build()
        val request = OneTimeWorkRequestBuilder<CallProcessingWorker>()
            .setConstraints(constraints)
            .setInputData(
                workDataOf(
                    CallProcessingWorker.KEY_MODE to mode,
                    CallProcessingWorker.KEY_RECORDING_IDS to ids.toLongArray(),
                    CallProcessingWorker.KEY_FORCE to force,
                )
            )
            .build()
        _state.value = _state.value.copy(pendingCount = _state.value.pendingCount + ids.size)
        workManager.enqueueUniqueWork(CallProcessingWorker.UNIQUE_WORK_NAME, policy, request)
    }
}
