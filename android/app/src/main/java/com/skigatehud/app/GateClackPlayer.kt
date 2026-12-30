package com.skigatehud.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.skigatehud.core.ClackSound

/**
 * Plays the generated gate clack ([ClackSound]): one static AudioTrack per side, so a gate on
 * your left clacks mostly in the left ear. Uses only the platform AudioTrack API
 * (AudioTrack.Builder, MODE_STATIC, reloadStaticData); any failure just means no sound.
 */
class GateClackPlayer {
    private val tracks = HashMap<Int, AudioTrack>()
    /** Clacks played (also counted when the track could not be built, for tests). */
    var played = 0; private set
    var lastSide = 0; private set

    /** [side] −1 = left gate, 0 = centre, +1 = right gate. */
    fun play(side: Int) {
        played++; lastSide = side
        runCatching {
            val t = tracks.getOrPut(side) { build(side * 0.8f) }
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
            t.reloadStaticData()
            t.play()
        }
    }

    fun release() {
        tracks.values.forEach { runCatching { it.release() } }
        tracks.clear()
    }

    private fun build(pan: Float): AudioTrack {
        val pcm = ClackSound.stereo(pan)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(ClackSound.SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        t.write(pcm, 0, pcm.size)
        return t
    }
}
