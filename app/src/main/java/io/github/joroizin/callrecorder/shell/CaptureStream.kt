package io.github.joroizin.callrecorder.shell

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Wire format of the pipe from [ShellCaptureService] to the app: a 16-byte little-endian header
 * (magic, sample rate, channel count, layout) followed by interleaved 16-bit PCM until the pipe
 * closes.
 */
object CaptureStream {
    const val HEADER_BYTES = 16
    private const val MAGIC = 0x43455243 // "CREC"

    /** A call on the mobile network: read from the phone's telephony audio. */
    const val MODE_PHONE = 1

    /** A call inside an app such as WhatsApp: your microphone plus what the app plays. */
    const val MODE_INTERNET = 2

    /** Two channels: 0 is what this phone sends (you), 1 is what it receives (the other party). */
    const val LAYOUT_SPLIT = 1

    /** One channel with both sides already mixed by the phone. */
    const val LAYOUT_MIXED = 2

    data class Format(val sampleRate: Int, val channels: Int, val layout: Int) {
        val describe: String
            get() = (if (layout == LAYOUT_SPLIT) "both sides separately" else "mixed call audio") + " @ $sampleRate Hz"
    }

    fun header(format: Format): ByteArray =
        ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(MAGIC)
            .putInt(format.sampleRate)
            .putInt(format.channels)
            .putInt(format.layout)
            .array()

    /** Returns null unless [bytes] is a header this version understands. */
    fun parse(bytes: ByteArray): Format? {
        if (bytes.size < HEADER_BYTES) return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (b.int != MAGIC) return null
        val format = Format(sampleRate = b.int, channels = b.int, layout = b.int)
        val valid = format.sampleRate in 8_000..96_000 && when (format.layout) {
            LAYOUT_SPLIT -> format.channels == 2
            LAYOUT_MIXED -> format.channels == 1
            else -> false
        }
        return format.takeIf { valid }
    }
}
