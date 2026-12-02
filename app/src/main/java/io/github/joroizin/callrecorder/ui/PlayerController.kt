package io.github.joroizin.callrecorder.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Plays one recording at a time; state is observable from Compose. */
class PlayerController {
    var currentId by mutableStateOf<Long?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableIntStateOf(0)
        private set
    var durationMs by mutableIntStateOf(0)
        private set

    private var player: MediaPlayer? = null

    fun toggle(id: Long, file: File) {
        if (currentId == id && player != null) {
            if (isPlaying) pause() else resume()
            return
        }
        release()
        try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.path)
            mp.prepare()
            mp.setOnCompletionListener {
                isPlaying = false
                positionMs = 0
                it.seekTo(0)
            }
            player = mp
            currentId = id
            durationMs = mp.duration
            positionMs = 0
            resume()
        } catch (_: Exception) {
            release()
        }
    }

    fun seekTo(id: Long, ms: Int) {
        if (currentId != id) return
        player?.seekTo(ms)
        positionMs = ms
    }

    fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
        isPlaying = false
    }

    private fun resume() {
        player?.start()
        isPlaying = player != null
    }

    /** Called periodically while playing to refresh [positionMs]. */
    fun tick() {
        val mp = player ?: return
        if (isPlaying) positionMs = mp.currentPosition
    }

    fun release() {
        player?.release()
        player = null
        currentId = null
        isPlaying = false
        positionMs = 0
        durationMs = 0
    }
}
