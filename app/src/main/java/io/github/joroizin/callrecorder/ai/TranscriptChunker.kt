package io.github.joroizin.callrecorder.ai

import io.github.joroizin.callrecorder.data.TranscriptChunk
import io.github.joroizin.callrecorder.data.TranscriptSegment
import org.json.JSONObject

data class TranscriptOutput(
    val language: String?,
    val fullText: String,
    val segments: List<TranscriptSegment>,
)

/**
 * Parses JSON output from Llamatik's `WhisperBridge.transcribeWavSegments`:
 * `{"language":"he","segments":[{"text":"...","t0":0,"t1":1200,"speaker_turn_next":false}]}`
 */
object WhisperOutputParser {
    fun parse(rawJson: String): TranscriptOutput {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return TranscriptOutput(null, "", emptyList())

        val obj = runCatching { JSONObject(trimmed) }.getOrNull()
        if (obj == null) {
            return TranscriptOutput(
                language = null,
                fullText = trimmed,
                segments = listOf(TranscriptSegment(trimmed, 0L, 0L)),
            )
        }

        if (obj.has("error")) {
            error("Whisper error: ${obj.optString("error")}")
        }

        val language = obj.optString("language", "").trim().takeIf { it.isNotEmpty() }
        val arr = obj.optJSONArray("segments")
        val segments = ArrayList<TranscriptSegment>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val text = item.optString("text", "").replace(Regex("""\s+"""), " ").trim()
                if (text.isNotEmpty()) {
                    val t0 = item.optLong("t0", 0L).coerceAtLeast(0L)
                    val t1 = item.optLong("t1", t0).coerceAtLeast(t0)
                    segments += TranscriptSegment(text = text, startMs = t0, endMs = t1)
                }
            }
        }
        val fullText = segments.joinToString(" ") { it.text }.trim()
        return TranscriptOutput(language = language, fullText = fullText, segments = segments)
    }
}

/**
 * Converts `sherpa-onnx` token-level output (`tokens` + per-token `timestamps` in seconds,
 * e.g. from NVIDIA Parakeet TDT) into clean sentence/phrase [TranscriptSegment]s for tap-to-seek
 * playback and timestamped Smart Search.
 */
object SherpaTokenSegmenter {
    private val SENTENCE_END = setOf('.', '?', '!')

    fun toSegments(
        fullText: String,
        tokens: Array<String>,
        timestampsSec: FloatArray,
        maxSegmentMs: Long = 8_000L,
        pauseSplitMs: Long = 1_400L,
    ): List<TranscriptSegment> {
        val cleanFull = fullText.replace(Regex("""\s+"""), " ").trim()
        if (cleanFull.isEmpty()) return emptyList()
        if (tokens.isEmpty() || timestampsSec.isEmpty()) {
            return listOf(TranscriptSegment(text = cleanFull, startMs = 0L, endMs = 0L))
        }

        val count = minOf(tokens.size, timestampsSec.size)
        val segments = ArrayList<TranscriptSegment>()
        val sb = StringBuilder()
        var segStartMs = -1L
        var lastTokenMs = 0L

        fun flush(endMs: Long) {
            val text = sb.toString().replace(Regex("""\s+"""), " ").trim()
            if (text.isNotEmpty()) {
                val start = segStartMs.coerceAtLeast(0L)
                segments += TranscriptSegment(text = text, startMs = start, endMs = endMs.coerceAtLeast(start))
            }
            sb.clear()
            segStartMs = -1L
        }

        for (i in 0 until count) {
            val rawTok = tokens[i]
            val tokMs = (timestampsSec[i] * 1000f).toLong().coerceAtLeast(0L)
            if (segStartMs < 0L) {
                segStartMs = tokMs
            } else if (tokMs - lastTokenMs >= pauseSplitMs && sb.isNotEmpty()) {
                flush(lastTokenMs)
                segStartMs = tokMs
            }

            // SentencePiece tokens often prefix word starts with U+2581 ('▁').
            val normalized = rawTok.replace('\u2581', ' ')
            sb.append(normalized)
            lastTokenMs = tokMs

            val trimmedTail = normalized.trimEnd()
            val endsSentence = trimmedTail.isNotEmpty() && trimmedTail.last() in SENTENCE_END
            val hitDurationLimit = tokMs - segStartMs >= maxSegmentMs && (normalized.startsWith(' ') || normalized.endsWith(' '))
            if (endsSentence || hitDurationLimit) {
                val nextMs = if (i + 1 < count) {
                    (timestampsSec[i + 1] * 1000f).toLong().coerceAtLeast(tokMs)
                } else {
                    tokMs + 400L
                }
                flush(nextMs)
            }
        }
        flush(lastTokenMs + 400L)
        return segments.ifEmpty { listOf(TranscriptSegment(cleanFull, 0L, 0L)) }
    }
}

/**
 * Splits timestamped transcript segments into overlapping retrieval chunks so semantic search
 * can point directly to the exact moment in a call where a topic was discussed.
 */
object TranscriptChunker {
    fun chunk(
        recordingId: Long,
        segments: List<TranscriptSegment>,
        fallbackTranscript: String? = null,
        maxChars: Int = 420,
        overlapSegments: Int = 1,
    ): List<TranscriptChunk> {
        val cleanSegments = segments.filter { it.text.isNotBlank() }
        if (cleanSegments.isEmpty()) {
            val plain = fallbackTranscript?.trim().orEmpty()
            if (plain.isEmpty()) return emptyList()
            return chunkPlainText(recordingId, plain, maxChars)
        }

        val chunks = ArrayList<TranscriptChunk>()
        var startIdx = 0
        var chunkIdx = 0

        while (startIdx < cleanSegments.size) {
            val sb = StringBuilder()
            var endIdx = startIdx
            while (endIdx < cleanSegments.size) {
                val segText = cleanSegments[endIdx].text.trim()
                if (sb.isNotEmpty() && sb.length + 1 + segText.length > maxChars) break
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(segText)
                endIdx++
            }
            if (endIdx == startIdx) {
                sb.append(cleanSegments[startIdx].text.trim())
                endIdx = startIdx + 1
            }

            chunks += TranscriptChunk(
                recordingId = recordingId,
                chunkIndex = chunkIdx++,
                startMs = cleanSegments[startIdx].startMs,
                endMs = cleanSegments[endIdx - 1].endMs,
                text = sb.toString(),
            )

            if (endIdx >= cleanSegments.size) break
            val nextStart = (endIdx - overlapSegments).coerceAtLeast(startIdx + 1)
            startIdx = nextStart
        }

        return chunks
    }

    private fun chunkPlainText(recordingId: Long, text: String, maxChars: Int): List<TranscriptChunk> {
        val words = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val chunks = ArrayList<TranscriptChunk>()
        val sb = StringBuilder()
        var idx = 0
        for (w in words) {
            if (sb.isNotEmpty() && sb.length + 1 + w.length > maxChars) {
                chunks += TranscriptChunk(
                    recordingId = recordingId,
                    chunkIndex = idx++,
                    startMs = 0L,
                    endMs = 0L,
                    text = sb.toString(),
                )
                sb.clear()
            }
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(w)
        }
        if (sb.isNotEmpty()) {
            chunks += TranscriptChunk(
                recordingId = recordingId,
                chunkIndex = idx,
                startMs = 0L,
                endMs = 0L,
                text = sb.toString(),
            )
        }
        return chunks
    }
}

data class AudioWindow(
    val startSample: Int,
    val endSample: Int,
    val startMs: Long,
    val endMs: Long,
)

/**
 * Splits long 16 kHz mono float audio into ~28 s windows (under Whisper's 30 s encoder limit),
 * choosing the lowest-energy pause in the `[22 s .. 29 s]` search zone so words aren't cut in half.
 */
object AudioWindowSplitter {
    fun split(
        samples: FloatArray,
        sampleRate: Int = PcmResampler.TARGET_SAMPLE_RATE,
        minWindowSec: Int = 22,
        maxWindowSec: Int = 29,
        silenceRmsThreshold: Float = 0.002f,
    ): List<AudioWindow> {
        if (samples.isEmpty() || sampleRate <= 0) return emptyList()
        val maxSamples = maxWindowSec * sampleRate
        val minSamples = minWindowSec * sampleRate
        val frameSamples = (sampleRate / 10).coerceAtLeast(1) // 100 ms frames

        val windows = ArrayList<AudioWindow>()
        var cursor = 0
        while (cursor < samples.size) {
            val remaining = samples.size - cursor
            val end = if (remaining <= maxSamples) {
                samples.size
            } else {
                val searchStart = (cursor + minSamples).coerceAtMost(samples.size)
                val searchEnd = (cursor + maxSamples).coerceAtMost(samples.size)
                findQuietestBoundary(samples, searchStart, searchEnd, frameSamples)
            }

            if (!isNearSilence(samples, cursor, end, silenceRmsThreshold)) {
                windows += AudioWindow(
                    startSample = cursor,
                    endSample = end,
                    startMs = (cursor.toLong() * 1000L) / sampleRate,
                    endMs = (end.toLong() * 1000L) / sampleRate,
                )
            }
            if (end <= cursor) break
            cursor = end
        }
        return windows
    }

    private fun findQuietestBoundary(
        samples: FloatArray,
        searchStart: Int,
        searchEnd: Int,
        frameSamples: Int,
    ): Int {
        var bestPos = searchEnd
        var bestEnergy = Double.MAX_VALUE
        var pos = searchStart
        while (pos + frameSamples <= searchEnd) {
            var sumSq = 0.0
            for (i in pos until pos + frameSamples) {
                val v = samples[i].toDouble()
                sumSq += v * v
            }
            if (sumSq < bestEnergy) {
                bestEnergy = sumSq
                bestPos = pos + frameSamples / 2
            }
            pos += frameSamples
        }
        return bestPos
    }

    private fun isNearSilence(samples: FloatArray, start: Int, end: Int, threshold: Float): Boolean {
        val len = end - start
        if (len <= 0) return true
        // Stride by 8 samples for fast silence check without touching every sample.
        var sumSq = 0.0
        var count = 0
        var i = start
        while (i < end) {
            val v = samples[i].toDouble()
            sumSq += v * v
            count++
            i += 8
        }
        val rms = kotlin.math.sqrt(sumSq / count.coerceAtLeast(1))
        return rms < threshold.toDouble()
    }
}
