package io.github.joroizin.callrecorder.shell

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Looper
import android.os.ParcelFileDescriptor
import io.github.joroizin.callrecorder.audio.DirectMixer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin
import kotlin.system.exitProcess

/**
 * Debug builds only. Answers "does high quality recording work on this phone?" without Shizuku, by
 * running the capture service the way Shizuku would: as the shell user, over adb.
 *
 *     adb push app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/callrec.apk
 *     adb shell CLASSPATH=/data/local/tmp/callrec.apk app_process /system/bin \
 *         io.github.joroizin.callrecorder.shell.CaptureProbe 20 phone
 *
 * Arguments: seconds to capture, then `phone` (default) or `internet` for the kind of call that
 * is in progress. Run it during a call. It stores nothing and prints the format it got and the
 * level of each side.
 *
 * `internet tone` needs no call: it plays a faint tone the way a calling app plays the other
 * person's voice, and checks that the capture hears it.
 */
object CaptureProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        val seconds = args.getOrNull(0)?.toIntOrNull() ?: 10
        val internet = args.getOrNull(1) == "internet"
        val tone = args.getOrNull(2) == "tone"
        @Suppress("DEPRECATION")
        Looper.prepareMainLooper()
        val service = ShellCaptureService()
        val pipe = service.start(if (internet) CaptureStream.MODE_INTERNET else CaptureStream.MODE_PHONE)
        if (pipe == null) {
            println("FAILED to start: ${service.lastError()}")
            exitProcess(1)
        }
        val input = ParcelFileDescriptor.AutoCloseInputStream(pipe)
        val header = ByteArray(CaptureStream.HEADER_BYTES)
        var got = 0
        while (got < header.size) {
            val n = input.read(header, got, header.size - got)
            if (n < 0) break
            got += n
        }
        val format = CaptureStream.parse(header)
        if (format == null) {
            println("FAILED: no stream (${service.lastError()})")
            exitProcess(1)
        }
        println("capturing ${if (internet) "an internet call" else "a phone call"}: ${format.describe}, for $seconds s ...")
        // Without a call the phone may deliver nothing and the loop below would wait forever.
        val timedOut = AtomicBoolean(false)
        Thread {
            Thread.sleep(seconds * 1000L + 1500)
            timedOut.set(true)
            service.stop()
        }.apply { isDaemon = true }.start()
        if (tone) Thread { playTone(service, seconds) }.apply { isDaemon = true }.start()

        val mixer = DirectMixer(format, separateChannels = true, maxGainDb = 0f)
        val frameBytes = format.channels * 2
        val block = format.sampleRate / 50
        val bytes = ByteArray(block * frameBytes)
        val samples = ShortArray(block * format.channels)
        val out = ShortArray(block * format.channels)
        val wanted = format.sampleRate.toLong() * seconds
        var frames = 0L
        var filled = 0
        while (frames < wanted) {
            val n = input.read(bytes, filled, bytes.size - filled)
            if (n < 0) break
            filled += n
            val count = filled / frameBytes
            if (count == 0) continue
            ByteBuffer.wrap(bytes, 0, count * frameBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                .get(samples, 0, count * format.channels)
            mixer.process(samples, count, out)
            frames += count
            filled -= count * frameBytes
            if (filled > 0) System.arraycopy(bytes, count * frameBytes, bytes, 0, filled)
        }
        service.stop()
        val stats = mixer.stats(completed = frames >= wanted)
        if (timedOut.get()) println("the phone stopped delivering audio (normal when no call is connected)")
        println("captured ${stats.durationMs} ms of the $seconds s asked for, error=${service.lastError()}")
        if (format.layout == CaptureStream.LAYOUT_SPLIT) {
            println("you:         %.1f dBFS".format(stats.nearLevelDb))
            println("other party: %.1f dBFS, heard for ${stats.farEndActiveMs} ms".format(stats.farLevelDb))
        } else {
            println("call (mixed): %.1f dBFS, audio for ${stats.farEndActiveMs} ms".format(stats.nearLevelDb))
        }
        println(if (stats.farEndActiveMs >= 1000) "RESULT: call audio is being captured" else "RESULT: silence (no call, or this phone blocks it)")
        exitProcess(0)
    }

    /** Stands in for a calling app: plays a quiet 440 Hz tone labelled as voice communication. */
    private fun playTone(service: ShellCaptureService, seconds: Int) {
        try {
            val rate = 16_000
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val builder = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(rate) // 0.5 s
            if (android.os.Build.VERSION.SDK_INT >= 34) service.shellContext?.let { builder.setContext(it) }
            val track = builder.build()
            track.play()
            // About -40 dBFS: enough to measure, barely audible even with the phone at your ear.
            val chunk = ShortArray(rate / 10) { i -> (330 * sin(2 * PI * 440 * i / rate)).toInt().toShort() }
            repeat(seconds * 10) { track.write(chunk, 0, chunk.size) }
            track.stop()
            track.release()
            println("test tone played")
        } catch (e: Throwable) {
            println("test tone failed: $e")
        }
    }
}
