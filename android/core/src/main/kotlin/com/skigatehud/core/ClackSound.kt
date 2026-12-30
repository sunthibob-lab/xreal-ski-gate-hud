package com.skigatehud.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * The gate "clack", generated in code (no recorded sound): a sharp click, two short plastic
 * resonances and a low knock, about 120 ms, as 16-bit PCM. [pan] −1 = left only, +1 = right only;
 * the far side keeps 35 % so it is never silent in one ear.
 */
object ClackSound {
    const val SAMPLE_RATE = 44_100
    const val LENGTH_S = 0.12

    /** Interleaved stereo samples (L, R, L, R, …). */
    fun stereo(pan: Float, sampleRate: Int = SAMPLE_RATE, seed: Long = 11L): ShortArray {
        val mono = mono(sampleRate, seed)
        val gl = if (pan > 0) 1f - 0.65f * pan else 1f
        val gr = if (pan < 0) 1f + 0.65f * pan else 1f
        val out = ShortArray(mono.size * 2)
        for (i in mono.indices) {
            out[2 * i] = (mono[i] * gl * Short.MAX_VALUE).toInt().toShort()
            out[2 * i + 1] = (mono[i] * gr * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    /** Mono signal in −1..1, peak normalised to 0.9. */
    fun mono(sampleRate: Int = SAMPLE_RATE, seed: Long = 11L): FloatArray {
        val n = (LENGTH_S * sampleRate).toInt()
        val rnd = java.util.Random(seed)
        val x = FloatArray(n)
        var hp = 0.0; var prev = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            // Click: high-passed noise burst, ~4 ms.
            val noise = rnd.nextGaussian()
            hp = 0.85 * (hp + noise - prev); prev = noise
            val click = hp * exp(-t / 0.004)
            // Plastic pole ringing: two inharmonic modes, short decay.
            val ring = 0.55 * sin(2 * PI * 1850 * t) * exp(-t / 0.018) + 0.35 * sin(2 * PI * 3170 * t) * exp(-t / 0.010)
            // Knock of the hinge/base.
            val knock = 0.6 * sin(2 * PI * 190 * t) * exp(-t / 0.028)
            // 1 ms fade-in so the start does not pop; fade-out over the last 10 ms.
            val env = minOf(1.0, t / 0.001) * minOf(1.0, (LENGTH_S - t) / 0.010)
            x[i] = ((0.8 * click + ring + knock) * env).toFloat()
        }
        val peak = x.maxOf { abs(it) }.coerceAtLeast(1e-6f)
        for (i in x.indices) x[i] = x[i] / peak * 0.9f
        return x
    }

    /** A playable 16-bit stereo WAV of [stereo] (for listening on a computer). */
    fun wav(pan: Float = 0f): ByteArray {
        val pcm = stereo(pan)
        val data = java.nio.ByteBuffer.allocate(44 + pcm.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        fun str(s: String) = s.forEach { data.put(it.code.toByte()) }
        str("RIFF"); data.putInt(36 + pcm.size * 2); str("WAVE")
        str("fmt "); data.putInt(16); data.putShort(1); data.putShort(2); data.putInt(SAMPLE_RATE)
        data.putInt(SAMPLE_RATE * 4); data.putShort(4); data.putShort(16)
        str("data"); data.putInt(pcm.size * 2)
        pcm.forEach { data.putShort(it) }
        return data.array()
    }
}
