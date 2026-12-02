package io.github.joroizin.callrecorder.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

class GainProcessorTest {
    private val rate = 48_000

    private fun sine(seconds: Double, peakDb: Double, hz: Double = 1000.0): ShortArray {
        val amp = 32767 * 10.0.pow(peakDb / 20)
        return ShortArray((seconds * rate).toInt()) { (amp * sin(2 * PI * hz * it / rate)).toInt().toShort() }
    }

    private fun noise(seconds: Double, rmsDb: Double): ShortArray {
        val random = Random(1)
        val sigma = 32767 * 10.0.pow(rmsDb / 20)
        return ShortArray((seconds * rate).toInt()) { (random.nextGaussian() * sigma).toInt().toShort() }
    }

    private fun rmsDb(samples: ShortArray, from: Int = 0, to: Int = samples.size): Double {
        var sum = 0.0
        for (i in from until to) sum += (samples[i] / 32768.0).pow(2)
        return 10 * log10(sum / (to - from) + 1e-12)
    }

    /** Feeds the processor in 20 ms chunks, the way the recorder does. */
    private fun run(processor: GainProcessor, samples: ShortArray): ShortArray {
        val out = samples.copyOf()
        val chunk = ShortArray(rate / 50)
        var pos = 0
        while (pos < out.size) {
            val n = minOf(chunk.size, out.size - pos)
            System.arraycopy(out, pos, chunk, 0, n)
            processor.process(chunk, n)
            System.arraycopy(chunk, 0, out, pos, n)
            pos += n
        }
        return out
    }

    @Test
    fun quietSpeechLevelIsRaisedByTheFullBoost() {
        val input = sine(2.0, peakDb = -50.0)
        val output = run(GainProcessor(rate, maxGainDb = 30f), input)
        val tail = rate // last second, after the gain has settled
        val gain = rmsDb(output, output.size - tail) - rmsDb(input, input.size - tail)
        assertEquals(30.0, gain, 1.5)
    }

    @Test
    fun loudSignalIsLeftAloneAndNeverClips() {
        val input = sine(1.0, peakDb = -6.0)
        val output = run(GainProcessor(rate, maxGainDb = 42f), input)
        val half = rate / 2
        assertEquals(rmsDb(input, half), rmsDb(output, half), 1.0)
        assertTrue(output.all { abs(it.toInt()) < 32767 })
    }

    @Test
    fun gainStopsAtTheTargetLevel() {
        // -30 dBFS RMS needs only ~15 dB to reach the target even though 42 dB are allowed.
        val input = sine(2.0, peakDb = -27.0)
        val output = run(GainProcessor(rate, maxGainDb = 42f), input)
        val level = rmsDb(output, output.size - rate)
        assertEquals(-15.0, level, 2.0)
    }

    @Test
    fun backgroundNoiseIsNotPumpedUp() {
        val input = noise(4.0, rmsDb = -70.0)
        val output = run(GainProcessor(rate, maxGainDb = 42f), input)
        val level = rmsDb(output, output.size - rate)
        assertTrue("noise ended up at $level dBFS", level < -45.0)
    }

    @Test
    fun gainRecoversForTheQuietPartyAfterTheLoudOne() {
        val loud = sine(1.0, peakDb = -10.0, hz = 300.0)
        val quiet = sine(1.5, peakDb = -45.0, hz = 800.0)
        val input = loud + quiet
        val output = run(GainProcessor(rate, maxGainDb = 30f), input)
        val from = input.size - rate / 2 // last 0.5 s of the quiet party
        val gain = rmsDb(output, from) - rmsDb(input, from)
        assertTrue("quiet party only got $gain dB", gain > 25.0)
        assertTrue(output.all { abs(it.toInt()) < 32767 })
    }

    @Test
    fun loudOnsetAfterSilenceDoesNotClipHard() {
        val input = noise(1.0, rmsDb = -65.0) + sine(0.5, peakDb = -3.0)
        val output = run(GainProcessor(rate, maxGainDb = 42f), input)
        assertTrue(output.all { abs(it.toInt()) < 32767 })
    }
}
