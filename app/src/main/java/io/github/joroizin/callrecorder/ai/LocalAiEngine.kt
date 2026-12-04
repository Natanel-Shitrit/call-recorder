package io.github.joroizin.callrecorder.ai

import com.llamatik.core.platform.LlamaBridge
import com.llamatik.core.platform.WhisperBridge
import io.github.joroizin.callrecorder.data.DiagLog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Abstraction over on-device Whisper, LLM, and embedding engines so the pipeline is testable. */
interface AiEngine {
    suspend fun transcribe(wavFile: File, whisperModelPath: String, languageCode: String): WhisperTranscript
    suspend fun summarize(transcript: String, callTitle: String, llmModelPath: String): SummaryResult
    suspend fun embedTexts(texts: List<String>, embedModelPath: String): List<FloatArray>
    suspend fun embedQuery(query: String, embedModelPath: String): FloatArray?
    suspend fun expandQueryKeywords(query: String, llmModelPath: String): List<String>
}

/**
 * On-device AI runtime backed by Llamatik (`whisper.cpp` + `llama.cpp` JNI).
 *
 * Uses a single [Mutex] and always releases one model before loading another so RAM usage stays
 * bounded on mobile devices even when running Whisper, an LLM, and an embedding model.
 */
class LlamatikAiEngine : AiEngine {
    private val lock = Mutex()
    private var loadedEmbedPath: String? = null

    private val cpuThreads: Int
        get() = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 6)

    override suspend fun transcribe(
        wavFile: File,
        whisperModelPath: String,
        languageCode: String,
    ): WhisperTranscript = lock.withLock {
        unloadLlamaIfNeeded()
        val langArg = languageCode.takeUnless { it.isBlank() || it == "auto" }
        DiagLog.log("ai: whisper init (${File(whisperModelPath).name}, lang=${langArg ?: "auto"})")
        check(WhisperBridge.initModel(whisperModelPath)) {
            "Failed to initialize Whisper model: ${File(whisperModelPath).name}"
        }
        try {
            val rawJson = WhisperBridge.transcribeWavSegments(
                wavPath = wavFile.absolutePath,
                language = langArg,
                initialPrompt = null,
                translate = false,
                diarize = false,
            )
            WhisperOutputParser.parse(rawJson)
        } finally {
            runCatching { WhisperBridge.release() }
        }
    }

    override suspend fun summarize(
        transcript: String,
        callTitle: String,
        llmModelPath: String,
    ): SummaryResult = lock.withLock {
        unloadLlamaIfNeeded()
        DiagLog.log("ai: llm summarize init (${File(llmModelPath).name})")
        LlamaBridge.updateGenerateParams(
            temperature = 0.2f,
            maxTokens = 384,
            topP = 0.9f,
            topK = 40,
            repeatPenalty = 1.1f,
            contextLength = 4096,
            numThreads = cpuThreads,
            useMmap = true,
            flashAttention = true,
            batchSize = 512,
            gpuLayers = 0,
        )
        check(LlamaBridge.initGenerateModel(llmModelPath)) {
            "Failed to initialize LLM model: ${File(llmModelPath).name}"
        }
        try {
            val contextBlock = SummaryParser.prepareContext(transcript)
            val userPrompt = SummaryParser.buildUserPrompt(callTitle)
            val raw = LlamaBridge.generateWithContext(
                systemPrompt = SummaryParser.SYSTEM_PROMPT,
                contextBlock = contextBlock,
                userPrompt = userPrompt,
            )
            SummaryParser.parse(raw)
        } finally {
            runCatching { LlamaBridge.shutdown() }
        }
    }

    override suspend fun embedTexts(texts: List<String>, embedModelPath: String): List<FloatArray> = lock.withLock {
        if (texts.isEmpty()) return@withLock emptyList()
        ensureEmbedModelLoaded(embedModelPath)
        texts.map { text ->
            runCatching { LlamaBridge.embed(text) }.getOrDefault(FloatArray(0))
        }
    }

    override suspend fun embedQuery(query: String, embedModelPath: String): FloatArray? = lock.withLock {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withLock null
        ensureEmbedModelLoaded(embedModelPath)
        runCatching { LlamaBridge.embed(trimmed) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
    }

    override suspend fun expandQueryKeywords(query: String, llmModelPath: String): List<String> = lock.withLock {
        unloadLlamaIfNeeded()
        LlamaBridge.updateGenerateParams(
            temperature = 0.1f,
            maxTokens = 64,
            topP = 0.9f,
            topK = 20,
            repeatPenalty = 1.1f,
            contextLength = 1024,
            numThreads = cpuThreads,
            useMmap = true,
            flashAttention = true,
            batchSize = 256,
            gpuLayers = 0,
        )
        if (!LlamaBridge.initGenerateModel(llmModelPath)) return@withLock emptyList()
        try {
            val raw = LlamaBridge.generateWithContext(
                systemPrompt = "Extract 4 to 8 short search keywords or synonyms in the SAME language as the user's query to find matching phone call transcripts. Output ONLY a comma-separated list of words.",
                contextBlock = "",
                userPrompt = query.trim(),
            )
            raw.replace(Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE), "")
                .split(',', '\n', ';')
                .map { it.trim().trim('"', '\'', '-', '•', '.') }
                .filter { it.length >= 2 }
                .distinct()
                .take(8)
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { LlamaBridge.shutdown() }
        }
    }

    private fun ensureEmbedModelLoaded(embedModelPath: String) {
        if (loadedEmbedPath == embedModelPath) return
        unloadLlamaIfNeeded()
        DiagLog.log("ai: embed init (${File(embedModelPath).name})")
        check(LlamaBridge.initEmbedModel(embedModelPath)) {
            "Failed to initialize embedding model: ${File(embedModelPath).name}"
        }
        loadedEmbedPath = embedModelPath
    }

    private fun unloadLlamaIfNeeded() {
        if (loadedEmbedPath != null) {
            runCatching { LlamaBridge.shutdown() }
            loadedEmbedPath = null
        }
    }
}
