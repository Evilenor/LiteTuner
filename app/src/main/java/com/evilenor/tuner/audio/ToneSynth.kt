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
    private const val CACHE_MAX = 16
    private const val LAYER_GAIN = 0.9f

    @Volatile private var current: AudioTrack? = null
    @Volatile private var token = 0
    @Volatile private var request = 0
    @Volatile private var layerEpoch = 0

    /** Strings of a strum that are still ringing, by pitch (a string plucked again restarts its own sound). */
    private val layers = HashMap<Int, AudioTrack>()

    /** The last few synthesised strings: a strum must not wait for the maths of every string it crosses. */
    private val cache = object : LinkedHashMap<Int, ShortArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ShortArray>?): Boolean = size > CACHE_MAX
    }

    private fun cached(freq: Float): ShortArray {
        val key = Math.round(freq * 100f)
        synchronized(cache) { cache[key]?.let { return it } }
        val pcm = render(freq)
        synchronized(cache) { cache[key] = pcm }
        return pcm
    }

    /** Synthesises these strings ahead of time (call off the main thread) so the first touch already sounds at once. */
    fun warm(freqs: FloatArray) {
        for (f in freqs) cached(f)
    }

    /** Stops the sound and drops one that is still being synthesised. */
    fun cancel() {
        request++
        layerEpoch++
        stop()
        stopLayers()
    }

    /** Plays a string of frequency [freq]. Returns the length of the sound in milliseconds. */
    fun pluck(freq: Float): Int {
        val mine = ++request
        val pcm = cached(freq)
        // A newer tap (or stop) arrived while this one was being synthesised: drop it.
        if (mine == request) {
            stopLayers()
            play(pcm, LENGTH_MS)
        }
        return LENGTH_MS
    }

    /**
     * Plays a string of frequency [freq] without cutting the strings already ringing, so a finger sliding over the
     * neck leaves every string it crossed sounding together, like a strum. The same string plucked again restarts.
     */
    fun pluckLayered(freq: Float): Int {
        val epoch = layerEpoch
        val pcm = cached(freq)
        if (epoch == layerEpoch) playLayer(Math.round(freq * 100f), pcm)
        return LENGTH_MS
    }

    @Suppress("DEPRECATION")
    private fun playLayer(key: Int, pcm: ShortArray) {
        try {
            val t = AudioTrack(
                AudioManager.STREAM_MUSIC, SR, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT, pcm.size * 2, AudioTrack.MODE_STATIC
            )
            if (t.state != AudioTrack.STATE_INITIALIZED) { t.release(); return }
            t.write(pcm, 0, pcm.size)
            // Several strings add up in the mixer: the more are ringing, the quieter each new one starts.
            val ringing = synchronized(layers) { layers.size }
            try { t.setVolume(LAYER_GAIN / kotlin.math.sqrt((ringing + 1).toFloat())) } catch (_: Throwable) { }
            val old = synchronized(layers) { layers.put(key, t) }
            if (old != null) release(old)
            t.play()
            Thread {
                try { Thread.sleep(LENGTH_MS + 150L) } catch (_: InterruptedException) { }
                val mine = synchronized(layers) { if (layers[key] === t) { layers.remove(key); true } else false }
                if (mine) release(t)
            }.start()
        } catch (_: Throwable) {
        }
    }

    private fun stopLayers() {
        val all = synchronized(layers) { val l = ArrayList(layers.values); layers.clear(); l }
        for (t in all) release(t)
    }

    private fun release(t: AudioTrack) {
        try { t.stop() } catch (_: Throwable) { }
        try { t.release() } catch (_: Throwable) { }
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
