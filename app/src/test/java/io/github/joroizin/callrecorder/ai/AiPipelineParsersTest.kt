package io.github.joroizin.callrecorder.ai

import io.github.joroizin.callrecorder.data.SegmentJson
import io.github.joroizin.callrecorder.data.TranscriptSegment
import io.github.joroizin.callrecorder.data.VectorCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AiPipelineParsersTest {

    @Test
    fun pcmResamplerDownmixesResamplesAndDecodesFloatWav() {
        val stereo = shortArrayOf(1000, -1000, 2000, 4000)
        val mono = PcmResampler.toMono(stereo, channels = 2)
        assertEquals(2, mono.size)
        assertEquals(0.toShort(), mono[0])
        assertEquals(3000.toShort(), mono[1])

        // 48 kHz -> 16 kHz reduces sample count by 3x.
        val input48k = ShortArray(480) { 1234 }
        val resampled = PcmResampler.resampleTo16k(input48k, sourceSampleRate = 48_000)
        assertEquals(160, resampled.size)
        assertEquals(1234.toShort(), resampled[80])

        val header = PcmResampler.buildWavHeader(pcmDataBytes = 4L)
        assertEquals(44, header.size)
        assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(header, 8, 4, Charsets.US_ASCII))
        val sr = ByteBuffer.wrap(header, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
        assertEquals(16_000, sr)

        val wav = ByteArrayOutputStream().apply {
            write(header)
            PcmResampler.writePcm16(this, shortArrayOf(16384, -16384))
        }.toByteArray()
        val floats = PcmResampler.decodeWavBytesToFloat(wav)
        assertEquals(2, floats.size)
        assertEquals(0.5f, floats[0], 1e-4f)
        assertEquals(-0.5f, floats[1], 1e-4f)
    }

    @Test
    fun parsesWhisperSegmentsJsonWithTimestampsAndLanguage() {
        val raw = """
            {
              "language": "he",
              "segments": [
                {"text": " שלום, מדבר דני. ", "t0": 0, "t1": 2100, "speaker_turn_next": false},
                {"text": "נתאם למחר בעשר.", "t0": 2100, "t1": 4500, "speaker_turn_next": true}
              ]
            }
        """.trimIndent()
        val parsed = WhisperOutputParser.parse(raw)
        assertEquals("he", parsed.language)
        assertEquals(2, parsed.segments.size)
        assertEquals(2100L, parsed.segments[1].startMs)
        assertEquals("שלום, מדבר דני. נתאם למחר בעשר.", parsed.fullText)
    }

    @Test
    fun sherpaTokenSegmenterGroupsSentencePieceTokensIntoTimestampedSegments() {
        val tokens = arrayOf("▁Hello", "▁Sarah.", "▁The", "▁rent", "▁is", "▁due", "▁Friday.")
        val timestamps = floatArrayOf(0.2f, 0.8f, 2.5f, 2.9f, 3.1f, 3.4f, 3.9f)
        val segments = SherpaTokenSegmenter.toSegments(
            fullText = "Hello Sarah. The rent is due Friday.",
            tokens = tokens,
            timestampsSec = timestamps,
        )
        assertEquals(2, segments.size)
        assertEquals("Hello Sarah.", segments[0].text)
        assertEquals(200L, segments[0].startMs)
        assertEquals("The rent is due Friday.", segments[1].text)
        assertEquals(2500L, segments[1].startMs)
    }

    @Test
    fun chunksSegmentsWithOverlapAndPreservesTimestamps() {
        val segments = listOf(
            TranscriptSegment("First sentence about the car service.", 0L, 4_000L),
            TranscriptSegment("Second sentence about brake pads replacement.", 4_000L, 9_000L),
            TranscriptSegment("Third sentence confirming Thursday at 9am.", 9_000L, 14_000L),
        )
        val chunks = TranscriptChunker.chunk(recordingId = 7L, segments = segments, maxChars = 70, overlapSegments = 1)
        assertTrue(chunks.size >= 2)
        assertEquals(0L, chunks.first().startMs)
        assertEquals(14_000L, chunks.last().endMs)
        assertTrue(chunks.all { it.recordingId == 7L })
    }

    @Test
    fun parsesStructuredSummaryAndStripsThinkBlocks() {
        val raw = """
            <think>Let me summarize this call.</think>
            SUMMARY: Confirmed car brake inspection with the garage for Thursday morning.
            KEY_POINTS:
            - Drop off car at 9:00 AM on Thursday
            - Estimated cost is 650 NIS
        """.trimIndent()
        val result = SummaryParser.parse(raw)
        assertEquals("Confirmed car brake inspection with the garage for Thursday morning.", result.summary)
        assertEquals(2, result.keyPoints.size)
        assertEquals("Drop off car at 9:00 AM on Thursday", result.keyPoints[0])
    }

    @Test
    fun parsesMarkdownBoldSummaryAndKeyPointsHeadersCleanly() {
        // Regression test from real Qwen2.5 & Gemma 4 outputs on Pixel hardware.
        val raw = """
            **SUMMARY:**
            Sarah confirmed the new monthly rent of $2,350 starting June 1st.

            **Key Points:**
            *   **New Rent:** $2,350 per month including parking and water
            *   **Deadline:** Sign lease and pay $150 deposit by Friday May 15th
        """.trimIndent()
        val result = SummaryParser.parse(raw)
        assertEquals("Sarah confirmed the new monthly rent of $2,350 starting June 1st.", result.summary)
        assertEquals(2, result.keyPoints.size)
        assertEquals("New Rent: $2,350 per month including parking and water", result.keyPoints[0])
        assertEquals("Deadline: Sign lease and pay $150 deposit by Friday May 15th", result.keyPoints[1])
    }

    @Test
    fun parsesHebrewHeadersAndBulletsCleanly() {
        val raw = """
            **סיכום:**
            דני אישר את מועד הבדיקה ליום חמישי בשעה 10:00.

            **נקודות עיקריות:**
            - עלות הבדיקה היא 450 ש"ח
            - יש להביא כרטיס ביטוח מעודכן
        """.trimIndent()
        val result = SummaryParser.parse(raw)
        assertEquals("דני אישר את מועד הבדיקה ליום חמישי בשעה 10:00.", result.summary)
        assertEquals(2, result.keyPoints.size)
        assertEquals("עלות הבדיקה היא 450 ש\"ח", result.keyPoints[0])
        assertEquals("יש להביא כרטיס ביטוח מעודכן", result.keyPoints[1])
    }

    @Test
    fun audioWindowSplitterSplitsLongAudioAtQuietestPauseUnder30Seconds() {
        val sr = 16_000
        // 65 seconds of active audio with a clear 1-second silence pause at 25.0s..26.0s.
        val samples = FloatArray(65 * sr) { idx ->
            val sec = idx / sr
            if (sec == 25) 0.0f else 0.25f
        }
        val windows = AudioWindowSplitter.split(samples, sampleRate = sr)
        assertTrue(windows.size >= 3)
        // First window should split right inside the quiet 25s..26s pause, well under 30s.
        assertTrue(windows[0].endMs in 25_000L..26_000L)
        assertEquals(windows[0].endMs, windows[1].startMs)
        assertEquals(65_000L, windows.last().endMs)
    }

    @Test
    fun vectorAndSegmentJsonRoundTrip() {
        val v = VectorCodec.l2Normalize(floatArrayOf(3f, 4f))
        assertEquals(0.6f, v[0], 1e-4f)
        assertEquals(0.8f, v[1], 1e-4f)
        val decoded = VectorCodec.decode(VectorCodec.encode(v))
        assertNotNull(decoded)
        assertEquals(1.0f, VectorCodec.cosineSimilarity(v, decoded!!), 1e-4f)

        val segs = listOf(TranscriptSegment("Hello world", 1200L, 3400L))
        val restored = SegmentJson.decode(SegmentJson.encode(segs))
        assertEquals(segs, restored)
    }
}
