// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner.audio

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Reference tones, synthesised on the fly (no audio files in the APK): a plucked-string sound for the
 * manual mode and a short "ding" for the in-tune sound. Pure additive synthesis, so the pitch is exact.
 */
object ToneSynth {

    internal const val SR = 22050
    private const val LENGTH_MS = 2600

    @Volatile private var current: AudioTrack? = null
    @Volatile private var token = 0
    @Volatile private var request = 0

    /** Stops the sound and drops one that is still being synthesised. */
    fun cancel() {
        request++
        stop()
    }

    /** Plays a string of frequency [freq]. Returns the length of the sound in milliseconds. */
    fun pluck(freq: Float): Int {
        val mine = ++request
        val pcm = render(freq)
        // A newer tap (or stop) arrived while this one was being synthesised: drop it.
        if (mine == request) play(pcm, LENGTH_MS)
        return LENGTH_MS
    }

    /**
     * The sound of a plucked string of frequency [freq]: 16-bit mono PCM at [SR], [LENGTH_MS] long. Pure maths with
     * no Android calls, so a unit test can measure that every partial sits exactly on a multiple of [freq].
     */
    internal fun render(freq: Float): ShortArray {
        val secs = LENGTH_MS / 1000f
        val n = (SR * secs).toInt()
        val pcm = ShortArray(n)
        val partials = if (freq < 200f) 9 else if (freq < 600f) 7 else 5
        // Phone speakers cannot reproduce very low fundamentals, so the low strings lean on their overtones.
        val fundamental = (freq / 170f).coerceIn(0.35f, 1f)
        val amp = FloatArray(partials)
        val dec = FloatArray(partials)
        for (k in 1..partials) {
            var a = 1f / Math.pow(k.toDouble(), 1.15).toFloat()
            if (k == 1) a *= fundamental
            if (freq * k > 9000f) a = 0f
            amp[k - 1] = a
            dec[k - 1] = 1.3f + 1.1f * (k - 1)
        }
        var peak = 0f
        val buf = FloatArray(n)
        for (k in 1..partials) {
            val a = amp[k - 1]
            if (a == 0f) continue
            val w = 2.0 * PI * freq * k / SR
            val d = dec[k - 1]
            for (i in 0 until n) {
                val t = i.toFloat() / SR
                buf[i] += a * exp(-d * t) * sin(w * i).toFloat()
            }
        }
        val attack = (SR * 0.004f).toInt()
        for (i in 0 until n) {
            var v = buf[i]
            if (i < attack) v *= i.toFloat() / attack
            buf[i] = v
            peak = max(peak, kotlin.math.abs(v))
        }
        val g = if (peak > 0f) 0.85f / peak else 0f
        for (i in 0 until n) pcm[i] = (buf[i] * g * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        return pcm
    }

    /** A short bright "in tune" chime. */
    fun ding() {
        val n = (SR * 0.45f).toInt()
        val pcm = ShortArray(n)
        val f1 = 1318.5f
        val f2 = 1975.5f
        for (i in 0 until n) {
            val t = i.toFloat() / SR
            val env = min(1f, t / 0.003f) * exp(-9f * t)
            val v = 0.6f * sin(2.0 * PI * f1 * t) + 0.35f * sin(2.0 * PI * f2 * t)
            pcm[i] = (v * env * 0.55f * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
        play(pcm, 450)
    }

    @Suppress("DEPRECATION")
    private fun play(pcm: ShortArray, ms: Int) {
        stop()
        val my = ++token
        try {
            val t = AudioTrack(
                AudioManager.STREAM_MUSIC, SR, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT, pcm.size * 2, AudioTrack.MODE_STATIC
            )
            if (t.state != AudioTrack.STATE_INITIALIZED) { t.release(); return }
            t.write(pcm, 0, pcm.size)
            current = t
            t.play()
            // Release the track once it has finished, unless something newer has replaced it.
            Thread {
                try { Thread.sleep(ms + 150L) } catch (_: InterruptedException) { }
                if (token == my) stop()
            }.start()
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun stop() {
        val t = current
        current = null
        if (t != null) {
            try { t.stop() } catch (_: Throwable) { }
            try { t.release() } catch (_: Throwable) { }
        }
    }
}
