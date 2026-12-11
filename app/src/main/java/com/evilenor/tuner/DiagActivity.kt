// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.evilenor.tuner.audio.TunerAudio
import com.evilenor.tuner.music.Notes

/**
 * "Microphone check": shows what this phone's microphone actually delivers while you play, so a problem
 * (too quiet, wrong source, noise, no pitch found) can be seen in ten seconds instead of guessed.
 * Nothing is recorded or stored; the screen only reads the live levels.
 */
class DiagActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var audio: TunerAudio
    private lateinit var bar: LevelBar
    private lateinit var body: TextView
    private val h = Handler(Looper.getMainLooper())
    private var running = false
    private var maxDb = -120f
    private var rate = 0f
    private var lastChunks = 0L
    private var lastAt = 0L
    private var report = ""

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            render()
            h.postDelayed(this, 100L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        Palette.apply(Palette.isDark(this, prefs.theme))
        super.onCreate(savedInstanceState)
        Ui.window(this)
        audio = TunerAudio(applicationContext)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val pad = Ui.dp(this, 20f)
        col.setPadding(pad, pad, pad, pad)

        val title = Ui.label(this, "Microphone check", 26f, Palette.text, true)
        col.addView(title)
        val sub = Ui.label(
            this, "Play a string and watch the numbers. Nothing is recorded.", 14f, Palette.textDim
        )
        sub.setPadding(0, Ui.dp(this, 4f), 0, Ui.dp(this, 16f))
        col.addView(sub)

        bar = LevelBar(this)
        col.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 26f)))

        body = Ui.label(this, "", 14f, Palette.text)
        body.typeface = Typeface.MONOSPACE
        body.setPadding(0, Ui.dp(this, 16f), 0, Ui.dp(this, 16f))
        body.setLineSpacing(0f, 1.15f)
        col.addView(body)

        val copy = Ui.label(this, "Copy report", 16f, Palette.onAccent, true)
        copy.gravity = Gravity.CENTER
        copy.minHeight = Ui.dp(this, 52f)
        copy.background = Ui.tap(this, Palette.accent, 26f)
        copy.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("PencilTune microphone check", report))
            Ui.toast(this, "Copied")
        }
        col.addView(copy, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val back = Ui.label(this, "Back", 16f, Palette.text, true)
        back.gravity = Gravity.CENTER
        back.minHeight = Ui.dp(this, 52f)
        back.setOnClickListener { finish() }
        col.addView(back, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(this)
        scroll.addView(col)
        setContentView(scroll)
        Ui.insets(scroll) { l, top, r, bottom -> scroll.setPadding(l, top, r, bottom) }
    }

    override fun onResume() {
        super.onResume()
        if (!hasMic()) {
            body.text = "The microphone permission is off.\nOpen the tuner once and allow it, then come back."
            return
        }
        maxDb = -120f
        lastChunks = 0L
        lastAt = SystemClock.uptimeMillis()
        Thread { audio.start() }.start()
        running = true
        h.post(tick)
    }

    override fun onPause() {
        running = false
        h.removeCallbacks(tick)
        audio.stop()
        super.onPause()
    }

    private fun hasMic() =
        Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun render() {
        val now = SystemClock.uptimeMillis()
        val c = audio.chunks
        if (now - lastAt >= 1000L) {
            rate = (c - lastChunks) * 1000f / (now - lastAt)
            lastChunks = c
            lastAt = now
        }
        val db = audio.rawRmsDb
        if (c > 0 && db > maxDb) maxDb = db
        bar.level = ((db + 70f) / 60f).coerceIn(0f, 1f)

        val a4 = prefs.a4.toFloat()
        val r = audio.latest
        val heard: String
        val status: String
        if (r == null || c == 0L) {
            heard = "-"
            status = "waiting for audio..."
        } else if (r.freq > 0f) {
            val m = Notes.nearestMidi(r.freq, a4)
            val n = Notes.name(m, prefs.flats, false)
            val cents = Notes.cents(r.freq, Notes.freq(m, a4))
            heard = "%.2f Hz = %s%s%d %+.1f cents, clarity %d%%".format(
                r.freq, n.letter, n.accidental, n.octave, cents, (r.clarity * 100f).toInt()
            )
            status = "pitch found"
        } else {
            heard = "-"
            status = if (db < -62f) "too quiet: move the phone closer to the sound hole or turn the guitar up"
            else "sound heard but no clear pitch (noise, or between notes)"
        }

        val level = when {
            c == 0L -> "-"
            maxDb < -60f -> "very quiet. Play louder or hold the phone closer."
            maxDb < -45f -> "quiet but workable."
            maxDb > -3f -> "clipping! Move the phone away from the strings."
            else -> "good."
        }

        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val raw = if (Build.VERSION.SDK_INT >= 24) am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true" else false

        val sb = StringBuilder()
        sb.append("Phone     ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(", Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("App       ").append(com.evilenor.tuner.update.Updater.installedVersion(this)).append('\n')
        sb.append("Raw mic   ").append(if (raw) "supported" else "not supported").append('\n')
        val rateText = if (audio.sampleRate > 0) "${audio.sampleRate} Hz" else "44100 Hz (requested)"
        sb.append("Source    ").append(audio.sourceName.ifEmpty { "-" }).append("  (").append(rateText).append(", mono)\n")
        sb.append("Level     %.1f dB now, %.1f dB loudest so far\n".format(db, maxDb))
        sb.append("          ").append(level).append('\n')
        sb.append("Heard     ").append(heard).append('\n')
        sb.append("Status    ").append(status).append('\n')
        sb.append("Speed     %.0f reads/s, %.2f ms each\n".format(rate, audio.detectMs))
        if (audio.failed) sb.append("ERROR     the microphone could not be opened\n")
        report = sb.toString()
        body.text = report
    }

    /** A rounded level meter (-70 dB .. -10 dB) with a mark where a good playing level starts. */
    private class LevelBar(ctx: Context) : View(ctx) {
        var level = 0f
            set(v) { field = v; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            p.color = Palette.surface
            r.set(0f, 0f, w, h)
            c.drawRoundRect(r, h / 2f, h / 2f, p)
            p.color = if (level > 0.97f) 0xFFFF5A6E.toInt() else Palette.good
            r.set(0f, 0f, maxOf(h, w * level), h)
            c.drawRoundRect(r, h / 2f, h / 2f, p)
            p.color = Palette.text
            val x = w * ((-45f + 70f) / 60f)
            c.drawRect(x, 3f, x + 3f, h - 3f, p)
        }
    }
}
