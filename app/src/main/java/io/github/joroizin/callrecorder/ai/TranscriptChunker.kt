package io.github.joroizin.callrecorder.ai

import io.github.joroizin.callrecorder.data.TranscriptChunk
import io.github.joroizin.callrecorder.data.TranscriptSegment
import org.json.JSONObject

data class WhisperTranscript(
    val language: String?,
    val fullText: String,
    val segments: List<TranscriptSegment>,
)

/**
 * Parses JSON output from Llamatik's `WhisperBridge.transcribeWavSegments`:
 * `{"language":"he","segments":[{"text":"...","t0":0,"t1":1200,"speaker_turn_next":false}]}`
 */
object WhisperOutputParser {
    fun parse(rawJson: String): WhisperTranscript {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return WhisperTranscript(null, "", emptyList())

        val obj = runCatching { JSONObject(trimmed) }.getOrNull()
        if (obj == null) {
            // Fallback if bridge returned plain text instead of JSON.
            return WhisperTranscript(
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
        return WhisperTranscript(language = language, fullText = fullText, segments = segments)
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
                // Single segment longer than maxChars: include it in full so we always advance.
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
