// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Process

/**
 * Microphone capture + pitch detection on one background thread. The UI polls [latest] (a few
 * hundred bytes, no allocation per frame beyond the tiny result object), so there is no message
 * passing and nothing runs while the app is in the background: [stop] releases the microphone.
 *
 * Phones differ a lot: some deliver digital silence from the raw (UNPROCESSED) source, some only
 * work with VOICE_RECOGNITION or MIC. The capture therefore walks down a list of sources and, if the
 * chosen one produces nothing but zeros for about two seconds, quietly switches to the next.
 */
class TunerAudio(private val ctx: Context) {

    @Volatile var minHz = 27f
    @Volatile var maxHz = 2100f
    /** String frequencies of the tuning in Hz (null = chromatic) and the manually chosen string (-1 = auto): enables the string spotter. */
    @Volatile var targets: FloatArray? = null
    @Volatile var focus = -1
    /** String currently shown on screen (-1 none); the detector keeps measuring it on its own. */
    @Volatile var hint = -1
    @Volatile var latest: PitchResult? = null
    @Volatile var seq = 0
    @Volatile var failed = false

    // Read-only diagnostics for the Microphone check screen.
    @Volatile var sourceName = ""
    @Volatile var rawRmsDb = -120f
    @Volatile var rawPeak = 0f
    @Volatile var detectMs = 0f
    @Volatile var chunks = 0L

    private val detector = PitchDetector()
    @Volatile private var running = false
    @Volatile private var rec: AudioRecord? = null
    private var thread: Thread? = null
    private var srcList = IntArray(0)

    val isRunning: Boolean get() = running

    /** Opens and starts the first working source at index [from] or later. Returns the record and its source index. */
    @SuppressLint("MissingPermission")
    private fun open(from: Int): Pair<AudioRecord, Int>? {
        val minBuf = AudioRecord.getMinBufferSize(
            PitchDetector.SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val size = maxOf(minBuf, 16384)
        for (i in from until srcList.size) {
            var x: AudioRecord? = null
            try {
                x = AudioRecord(
                    srcList[i], PitchDetector.SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size
                )
                if (x.state != AudioRecord.STATE_INITIALIZED) { x.release(); continue }
                x.startRecording()
                if (x.recordingState != AudioRecord.RECORDSTATE_RECORDING) { x.release(); continue }
                return Pair(x, i)
            } catch (_: Throwable) {
                try { x?.release() } catch (_: Throwable) { }
            }
        }
        return null
    }

    @Synchronized
    fun start(): Boolean {
        if (running) return true
        failed = false
        srcList = sources()
        val opened = open(0)
        if (opened == null) { failed = true; return false }

        rec = opened.first
        sourceName = nameOf(srcList[opened.second])
        detector.reset()
        latest = null
        running = true
        val t = Thread({ loop(opened.first, opened.second) }, "tuner-audio")
        thread = t
        t.start()
        return true
    }

    private fun loop(first: AudioRecord, firstIdx: Int) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        } catch (_: Throwable) {
        }
        var r = first
        var idx = firstIdx
        val buf = ShortArray(1024)
        var silent = 0
        while (running) {
            val n = try { r.read(buf, 0, buf.size) } catch (_: Throwable) { -1 }
            if (n < 0) { failed = true; break }
            if (n == 0) continue

            // Digital silence (all zeros) for ~2 s: this source is dead on this phone, try the next one.
            var peak = 0
            var sumSq = 0.0
            for (i in 0 until n) { val v = buf[i].toInt(); val a = if (v < 0) -v else v; if (a > peak) peak = a; sumSq += (v * v).toDouble() }
            rawPeak = peak / 32768f
            rawRmsDb = (20.0 * Math.log10(Math.sqrt(sumSq / n) / 32768.0 + 1e-9)).toFloat()
            if (peak == 0) {
                if (++silent >= 90 && idx + 1 < srcList.size) {
                    val next = swap(r, idx + 1)
                    silent = 0
                    if (next != null) { r = next.first; idx = next.second; sourceName = nameOf(srcList[idx]); detector.reset() }
                    continue
                }
            } else {
                silent = 0
            }

            detector.push(buf, n)
            val t0 = System.nanoTime()
            detector.targets = targets
            detector.focus = focus
            detector.hint = hint
            latest = detector.detect(minHz, maxHz)
            detectMs += ((System.nanoTime() - t0) / 1e6f - detectMs) * 0.1f
            chunks++
            seq++
        }
        running = false
    }

    /** Replaces the dead record [old] by the next working source. Null (and [old] kept) when stopping or none works. */
    private fun swap(old: AudioRecord, from: Int): Pair<AudioRecord, Int>? {
        if (!running || rec !== old) return null
        // Opening a microphone can block for a while on some phones: never do it while holding the lock that the UI
        // thread needs in stop() (that was an ANR on slow devices). Only the quick hand-over below is locked.
        val next = open(from) ?: return null
        synchronized(this) {
            if (!running || rec !== old) {
                try { next.first.stop() } catch (_: Throwable) { }
                try { next.first.release() } catch (_: Throwable) { }
                return null
            }
            try { old.stop() } catch (_: Throwable) { }
            try { old.release() } catch (_: Throwable) { }
            rec = next.first
        }
        return next
    }

    @Synchronized
    fun stop() {
        running = false
        val t = thread
        thread = null
        try { t?.join(600) } catch (_: InterruptedException) { }
        val r = rec
        rec = null
        if (r != null) {
            try { r.stop() } catch (_: Throwable) { }
            try { r.release() } catch (_: Throwable) { }
        }
        latest = null
    }

    private fun nameOf(src: Int) = when (src) {
        MediaRecorder.AudioSource.VOICE_RECOGNITION -> "VOICE_RECOGNITION"
        MediaRecorder.AudioSource.MIC -> "MIC"
        else -> if (src == 9) "UNPROCESSED" else "source $src"
    }

    /** Raw microphone first (no AGC / noise suppression, which smear a tuner's reading), then the least processed fallbacks. */
    private fun sources(): IntArray {
        val list = ArrayList<Int>(4)
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                if (am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") {
                    list.add(MediaRecorder.AudioSource.UNPROCESSED)
                }
            } catch (_: Throwable) {
            }
        }
        list.add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        list.add(MediaRecorder.AudioSource.MIC)
        return list.toIntArray()
    }
}


