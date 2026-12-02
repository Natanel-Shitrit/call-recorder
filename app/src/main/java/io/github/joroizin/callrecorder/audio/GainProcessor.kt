package io.github.joroizin.callrecorder.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Automatic gain for call audio captured by the microphone.
 *
 * During a call we only get the microphone, so our own voice is loud while the other party is
 * whatever leaks out of the earpiece — easily 30 dB quieter. This is a leveller: it follows the
 * signal level in 5 ms blocks and raises quiet passages towards a common target, up to
 * [maxGainDb], while a noise-floor estimate keeps it from amplifying plain background hiss.
 *
 * Pure Kotlin, no Android dependencies, processes 16-bit mono PCM in place.
 */
class GainProcessor(private val sampleRate: Int, private val maxGainDb: Float) {

    private val blockSize = max(1, sampleRate / 200)
    private val work = FloatArray(blockSize)

    // One block (5 ms) of look-ahead: the level is measured on the incoming audio while the gain
    // is applied to audio from one block earlier, so the gain is already down when a loud onset
    // reaches the output. The output is simply the input delayed by 5 ms.
    private val delay = FloatArray(blockSize)
    private var delayPos = 0

    // One-pole DC blocker / high-pass (~80 Hz): removes rumble that would fool the level meter.
    private val hpCoeff = (1.0 - 2.0 * Math.PI * 80.0 / sampleRate).toFloat()
    private var hpPrevIn = 0f
    private var hpPrevOut = 0f

    private var envelopeDb = FLOOR_DB
    private var holdRemaining = 0f
    private var noiseDb = -70f
    private var gainDb = 0f

    /** Gain currently applied, in dB (for tests and diagnostics). */
    val currentGainDb: Float get() = gainDb

    fun process(samples: ShortArray, length: Int) {
        var pos = 0
        while (pos < length) {
            val n = min(blockSize, length - pos)
            processBlock(samples, pos, n)
            pos += n
        }
    }

    private fun processBlock(samples: ShortArray, offset: Int, n: Int) {
        var sumSquares = 0.0
        for (i in 0 until n) {
            val x = samples[offset + i] / 32768f
            val y = x - hpPrevIn + hpCoeff * hpPrevOut
            hpPrevIn = x
            hpPrevOut = y
            work[i] = y
            sumSquares += (y * y).toDouble()
        }
        val levelDb = max(FLOOR_DB, (10.0 * log10(sumSquares / n + 1e-12)).toFloat())
        val dt = n.toFloat() / sampleRate

        // Level envelope: instant attack, then hold, then linear release. The hold stops the gain
        // from pumping between syllables; the release lets it rise when the quiet side talks.
        if (levelDb >= envelopeDb) {
            envelopeDb = levelDb
            holdRemaining = HOLD_SECONDS
        } else if (holdRemaining > 0f) {
            holdRemaining -= dt
        } else {
            envelopeDb = max(levelDb, envelopeDb - RELEASE_DB_PER_SECOND * dt)
        }

        // Noise floor: drops quickly onto minima, creeps up slowly.
        noiseDb = if (levelDb < noiseDb) {
            noiseDb + (levelDb - noiseDb) * min(1f, dt / 0.05f)
        } else {
            noiseDb + NOISE_RISE_DB_PER_SECOND * dt
        }.coerceIn(FLOOR_DB, NOISE_MAX_DB)

        var wanted = (TARGET_DB - envelopeDb).coerceIn(0f, maxGainDb)
        if (envelopeDb < noiseDb + SPEECH_MARGIN_DB) {
            // Nothing but background noise: lift it no higher than the ceiling.
            wanted = min(wanted, max(0f, NOISE_CEILING_DB - noiseDb))
        }

        val previousGainDb = gainDb
        gainDb = if (wanted < gainDb) {
            wanted // drop within this block; thanks to the look-ahead the onset is not out yet
        } else {
            gainDb + (wanted - gainDb) * min(1f, dt / GAIN_RISE_SECONDS)
        }

        val g0 = dbToLinear(previousGainDb)
        val g1 = dbToLinear(gainDb)
        for (i in 0 until n) {
            val g = g0 + (g1 - g0) * (i + 1) / n
            val delayed = delay[delayPos]
            delay[delayPos] = work[i]
            delayPos = if (delayPos + 1 == blockSize) 0 else delayPos + 1
            val v = softLimit(delayed * g)
            samples[offset + i] = (v * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private fun dbToLinear(db: Float): Float = 10.0.pow(db / 20.0).toFloat()

    /** Transparent below the knee, smoothly saturating above it; never exceeds full scale. */
    private fun softLimit(v: Float): Float {
        val a = abs(v)
        if (a <= LIMIT_KNEE) return v
        val over = (a - LIMIT_KNEE) / (1f - LIMIT_KNEE)
        val limited = LIMIT_KNEE + (1f - LIMIT_KNEE) * tanh(over)
        return if (v < 0) -limited else limited
    }

    private companion object {
        const val FLOOR_DB = -90f
        const val TARGET_DB = -15f
        const val HOLD_SECONDS = 0.12f
        const val RELEASE_DB_PER_SECOND = 90f
        const val GAIN_RISE_SECONDS = 0.06f
        const val NOISE_RISE_DB_PER_SECOND = 2f
        const val NOISE_MAX_DB = -35f
        const val SPEECH_MARGIN_DB = 8f
        const val NOISE_CEILING_DB = -50f
        const val LIMIT_KNEE = 0.8f
    }
}
