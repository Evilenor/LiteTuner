// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner.audio

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Reference tones, synthesised on the fly (no audio files in the APK): one string sound per instrument family and a
 * short "ding" for the in-tune sound. Additive synthesis with whole-number harmonics only, so the pitch is exact.
 */
object ToneSynth {

    /**
     * The colour of an instrument. [pick] is where the string is plucked (fraction of its length, 0 = bowed),
     * [tilt] how fast the harmonics get weaker, [decay] and [damping] how fast the sound and its highs die away.
     */
    enum class Voice(
        val pick: Double, val tilt: Double, val decay: Double, val damping: Double,
        val partials: Int, val attack: Double, val level: Double
    ) {
        GUITAR(0.18, 0.75, 1.2, 0.45, 14, 0.004, 0.85),
        BASS(0.22, 0.70, 1.0, 0.22, 20, 0.006, 0.85),
        UKULELE(0.28, 0.90, 2.0, 0.60, 10, 0.004, 0.85),
        BOWED(0.0, 1.00, 0.0, 0.0, 14, 0.090, 0.70),
        BANJO(0.09, 0.45, 2.6, 0.35, 16, 0.002, 0.85),
        MANDOLIN(0.12, 0.60, 2.2, 0.40, 14, 0.002, 0.85),
        OUD(0.15, 0.85, 1.8, 0.55, 12, 0.005, 0.85);

        companion object {
            fun of(instrument: String): Voice = when (instrument) {
                "bass" -> BASS
                "ukulele" -> UKULELE
                "violin", "viola", "cello" -> BOWED
                "banjo" -> BANJO
                "mandolin" -> MANDOLIN
                "oud" -> OUD
                else -> GUITAR
            }
        }
    }

    internal const val SR = 22050
    private const val LENGTH_MS = 2600
    private const val CACHE_MAX = 16
    private const val LAYER_GAIN = 0.9f
    private const val TAG = "PencilTuneTone"

    /** The instrument whose sound is played; set when the instrument changes. */
    @Volatile var voice = Voice.GUITAR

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
        val v = voice
        val key = v.ordinal * 10_000_000 + Math.round(freq * 100f)
        synchronized(cache) { cache[key]?.let { return it } }
        val pcm = render(freq, v)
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

    /**
     * A loaded, ready-to-play track holding [pcm], or null. A MODE_STATIC track reports STATE_NO_STATIC_DATA until
     * the samples are written, so STATE_INITIALIZED may only be required AFTER write(); checking it before silenced
     * every sound of the app.
     */
    @Suppress("DEPRECATION")
    private fun load(pcm: ShortArray): AudioTrack? {
        val t = AudioTrack(
            AudioManager.STREAM_MUSIC, SR, AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT, pcm.size * 2, AudioTrack.MODE_STATIC
        )
        if (t.state != AudioTrack.STATE_UNINITIALIZED &&
            t.write(pcm, 0, pcm.size) == pcm.size && t.state == AudioTrack.STATE_INITIALIZED
        ) return t
        Log.w(TAG, "track failed, state=${t.state}")
        t.release()
        return null
    }

    private fun playLayer(key: Int, pcm: ShortArray) {
        try {
            val t = load(pcm) ?: return
            // Several strings add up in the mixer: the more are ringing, the quieter each new one starts.
            val ringing = synchronized(layers) { layers.size }
            try { t.setVolume(LAYER_GAIN / kotlin.math.sqrt((ringing + 1).toFloat())) } catch (_: Throwable) { }
            val old = synchronized(layers) { layers.put(key, t) }
            if (old != null) release(old)
            t.play()
            Thread {
                try { Thread.sleep(LENGTH_MS + 150L) } catch (_: InterruptedException) { }
                val mine = synchronized(layers) { if (layers[key] === t) { layers.remove(key); true } else false }
                if (mine) { logPlayed(t, "string"); release(t) }
            }.start()
        } catch (e: Throwable) {
            Log.w(TAG, "play failed", e)
        }
    }

    /** How many samples actually left the track: CI reads this to prove that the app makes sound. */
    private fun logPlayed(t: AudioTrack, what: String) {
        try { Log.i(TAG, "played $what head=${t.playbackHeadPosition}") } catch (_: Throwable) { }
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
     * The sound of a string of frequency [freq]: 16-bit mono PCM at [SR], [LENGTH_MS] long. Pure maths with no
     * Android calls, so a unit test can measure that every partial sits exactly on a multiple of [freq].
     */
    internal fun render(freq: Float, v: Voice = Voice.GUITAR): ShortArray {
        val n = SR * LENGTH_MS / 1000
        val buf = DoubleArray(n)
        val count = min(v.partials, max(3, (8000f / freq).toInt()))
        for (k in 1..count) {
            val f = freq.toDouble() * k
            var a = 1.0 / k.toDouble().pow(v.tilt)
            if (v.pick > 0.0) a *= abs(sin(PI * k * v.pick))
            // Phone speakers cannot reproduce very low tones, so low strings lean on their overtones.
            a *= (f / 170.0).coerceIn(0.2, 1.0)
            val w = 2.0 * PI * f / SR
            val c = 2.0 * cos(w)
            val fall = exp(-(v.decay + v.damping * (k - 1)) / SR)
            var prev = -sin(w)
            var now = 0.0
            var env = a
            for (i in 0 until n) {
                buf[i] += env * now
                val next = c * now - prev
                prev = now
                now = next
                env *= fall
            }
        }
        val attack = (SR * v.attack).toInt()
        val release = SR / 4
        var peak = 0.0
        for (i in 0 until n) {
            if (i < attack) buf[i] *= i.toDouble() / attack
            if (i >= n - release) buf[i] *= (n - 1 - i).toDouble() / release
            peak = max(peak, abs(buf[i]))
        }
        val g = if (peak > 0.0) v.level / peak else 0.0
        return ShortArray(n) { (buf[it] * g * 32767.0).toInt().coerceIn(-32768, 32767).toShort() }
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
            val s = 0.6f * sin(2.0 * PI * f1 * t) + 0.35f * sin(2.0 * PI * f2 * t)
            pcm[i] = (s * env * 0.55f * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
        play(pcm, 450)
    }

    private fun play(pcm: ShortArray, ms: Int) {
        stop()
        val my = ++token
        try {
            val t = load(pcm) ?: return
            current = t
            t.play()
            // Release the track once it has finished, unless something newer has replaced it.
            Thread {
                try { Thread.sleep(ms + 150L) } catch (_: InterruptedException) { }
                if (token == my) { logPlayed(t, "tone"); stop() }
            }.start()
        } catch (e: Throwable) {
            Log.w(TAG, "play failed", e)
        }
    }

    @Synchronized
    fun stop() {
        val t = current
        current = null
        if (t != null) release(t)
    }
}
