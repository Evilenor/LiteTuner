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
 */
class TunerAudio(private val ctx: Context) {

    @Volatile var minHz = 27f
    @Volatile var maxHz = 2100f
    @Volatile var latest: PitchResult? = null
    @Volatile var seq = 0
    @Volatile var failed = false

    private val detector = PitchDetector()
    @Volatile private var running = false
    private var rec: AudioRecord? = null
    private var thread: Thread? = null

    val isRunning: Boolean get() = running

    @SuppressLint("MissingPermission")
    @Synchronized
    fun start(): Boolean {
        if (running) return true
        failed = false
        val minBuf = AudioRecord.getMinBufferSize(
            PitchDetector.SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) { failed = true; return false }
        val size = maxOf(minBuf, 16384)

        var r: AudioRecord? = null
        for (src in sources()) {
            try {
                val x = AudioRecord(
                    src, PitchDetector.SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size
                )
                if (x.state == AudioRecord.STATE_INITIALIZED) { r = x; break } else x.release()
            } catch (_: Throwable) {
            }
        }
        if (r == null) { failed = true; return false }
        try {
            r.startRecording()
        } catch (_: Throwable) {
            r.release(); failed = true; return false
        }
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            r.release(); failed = true; return false
        }

        rec = r
        detector.reset()
        latest = null
        running = true
        val t = Thread({ loop(r) }, "tuner-audio")
        thread = t
        t.start()
        return true
    }

    private fun loop(r: AudioRecord) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        } catch (_: Throwable) {
        }
        val buf = ShortArray(1024)
        while (running) {
            val n = try { r.read(buf, 0, buf.size) } catch (_: Throwable) { -1 }
            if (n < 0) { failed = true; break }
            if (n == 0) continue
            detector.push(buf, n)
            latest = detector.detect(minHz, maxHz)
            seq++
        }
        running = false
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

    /** Raw microphone first (no AGC / noise suppression, which smear a tuner's reading), then the least processed fallbacks. */
    private fun sources(): IntArray {
        val list = ArrayList<Int>(3)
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
