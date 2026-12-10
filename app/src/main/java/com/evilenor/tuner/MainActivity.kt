// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.evilenor.tuner.audio.PitchResult
import com.evilenor.tuner.audio.ToneSynth
import com.evilenor.tuner.audio.TunerAudio
import com.evilenor.tuner.music.Instruments
import com.evilenor.tuner.music.Notes
import com.evilenor.tuner.update.UpdateController

/**
 * The tuner. One custom view ([TunerView]) draws everything; this activity listens to the microphone, feeds the
 * detector's readings to the [TunerEngine] and keeps the screen in step. Nothing runs in the background:
 * the microphone is released the moment the app is not in front.
 */
class MainActivity : Activity(), TunerView.Host {

    private lateinit var prefs: Prefs
    private lateinit var tv: TunerView
    private lateinit var bar: LinearLayout
    private lateinit var barText: TextView
    private lateinit var barBtn: TextView
    private lateinit var upd: UpdateController
    private lateinit var audio: TunerAudio
    private val engine = TunerEngine()
    private val choreo: Choreographer by lazy { Choreographer.getInstance() }

    private var active = false
    /** Uptime when the tuner last left the front (0 = it is in front or was never left), for [TunerEngine.comeBack]. */
    private var pausedAt = 0L
    private var audioReady = false
    private var lastSeq = -1
    private var lastResultAt = 0L
    private var lastFrame = 0L
    private var muteUntil = 0L
    /** A chime mute (not a reference tone) is in force: when it ends the string is still ringing. */
    private var chimeMuted = false
    private var insetBottom = 0
    private var micBlocked = false
    private var demoMidi = -1
    private var demoCents = 0f

    private val frameCb = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!active) return
            val now = SystemClock.uptimeMillis()
            if (now - lastFrame >= 14L) { lastFrame = now; pump(now) }
            choreo.postFrameCallback(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        readDemo()
        Palette.apply(Palette.isDark(this, prefs.theme))
        super.onCreate(savedInstanceState)
        Ui.window(this)
        audio = TunerAudio(applicationContext)

        tv = TunerView(this)
        tv.engine = engine
        tv.host = this
        val root = FrameLayout(this)
        root.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        buildUpdateBar(root)
        setContentView(root)
        Ui.insets(root) { _, top, _, bottom ->
            insetBottom = bottom
            tv.setInsets(top, bottom)
            (bar.layoutParams as FrameLayout.LayoutParams).bottomMargin = bottom + Ui.dp(this, 14f)
            bar.requestLayout()
        }

        upd = UpdateController(this) { renderUpdate() }
        upd.restore()
        applyTuning()
    }

    // ------------------------------------------------------------------------------------------------------------
    // lifecycle
    // ------------------------------------------------------------------------------------------------------------

    /**
     * Debug builds only (never in a release APK): lets the CI emulator show the tuner in a given state by faking the
     * microphone, e.g. `am start ... --ei demo_midi 40 --ef demo_cents -18 --es demo_inst guitar --ei demo_split 1`.
     */
    private fun readDemo() {
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return
        val i = intent ?: return
        i.getStringExtra("demo_inst")?.let { prefs.instrument = it }
        if (i.hasExtra("demo_split")) prefs.split = i.getIntExtra("demo_split", 1) == 1
        if (i.hasExtra("demo_theme")) prefs.theme = i.getIntExtra("demo_theme", 1)
        if (i.hasExtra("demo_auto")) prefs.auto = i.getIntExtra("demo_auto", 1) == 1
        demoMidi = i.getIntExtra("demo_midi", -1)
        demoCents = i.getFloatExtra("demo_cents", 0f)
    }

    override fun onResume() {
        super.onResume()
        if (Palette.isDark(this, prefs.theme) != Palette.dark) { recreate(); return }
        active = true
        if (pausedAt > 0L) engine.comeBack(SystemClock.uptimeMillis() - pausedAt)
        pausedAt = 0L
        applyTuning()
        if (prefs.keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (hasMic()) {
            startAudio()
        } else {
            // First launch: ask once, right away. Afterwards the hint on screen explains and a tap asks again.
            if (!prefs.sp.getBoolean("asked", false)) {
                prefs.sp.edit().putBoolean("asked", true).apply()
                requestMic()
            }
            tv.micState = if (micBlocked) 2 else 1
        }
        lastFrame = 0L
        choreo.postFrameCallback(frameCb)

        upd.onResume()
        if (prefs.autoUpdate) upd.scheduleSilentCheck()
    }

    override fun onPause() {
        active = false
        pausedAt = SystemClock.uptimeMillis()
        choreo.removeFrameCallback(frameCb)
        upd.stop()
        audioReady = false
        audio.stop()
        ToneSynth.cancel()
        tv.stopRing()
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (prefs.theme == 0 && Palette.isDark(this, 0) != Palette.dark) recreate()
    }

    // ------------------------------------------------------------------------------------------------------------
    // configuration
    // ------------------------------------------------------------------------------------------------------------

    /** Applies instrument, tuning, notation and reference pitch from the settings. */
    private fun applyTuning() {
        val inst = Instruments.find(prefs.instrument)
        val tun = inst.tuning(prefs.tuningId(inst.id))
        val a4 = prefs.a4
        val same = engine.tuning === tun
        engine.a4 = a4.toFloat()
        engine.pro = prefs.strict
        if (!same) {
            engine.tuning = tun
            engine.manualIndex = 0
            engine.clearTuned()
        }
        engine.auto = prefs.auto
        val r = Notes.searchRange(tun.notes, a4.toFloat())
        audio.minHz = r[0]
        audio.maxHz = r[1]
        syncSpot()
        tv.tuning = tun
        tv.tuningLabel = if (tun.isChromatic) getString(inst.nameRes) else getString(inst.nameRes) + " \u00B7 " + getString(tun.nameRes)
        tv.a4 = a4
        tv.flats = prefs.flats
        tv.solfege = prefs.solfege
        tv.split = prefs.split && inst.styleSelectable
        tv.auto = prefs.auto
        tv.refTone = prefs.tapSound
        warmTones()
    }

    private fun applyA4() {
        val a4 = prefs.a4
        val changed = a4.toFloat() != engine.a4
        engine.a4 = a4.toFloat()
        if (changed) {
            engine.clearTuned()
            engine.resetReading()
        }
        val r = Notes.searchRange(engine.tuning?.notes ?: IntArray(0), a4.toFloat())
        audio.minHz = r[0]
        audio.maxHz = r[1]
        syncSpot()
        tv.a4 = a4
        if (changed) warmTones()
    }

    /** Tells the audio thread which strings are being tuned (and which one alone in manual mode). */
    private fun syncSpot() {
        val t = engine.tuning
        val a4 = engine.a4
        audio.targets = if (t == null || t.isChromatic || t.notes.isEmpty()) null else FloatArray(t.notes.size) { Notes.freq(t.notes[it], a4) }
        audio.focus = if (engine.auto) -1 else engine.manualIndex
    }

    // ------------------------------------------------------------------------------------------------------------
    // the loop
    // ------------------------------------------------------------------------------------------------------------

    private fun pump(now: Long) {
        val s = engine.s
        if (demoMidi >= 0) {
            val f = (Notes.freq(demoMidi, prefs.a4.toFloat()) * Math.pow(2.0, demoCents / 1200.0)).toFloat()
            engine.update(PitchResult(f, 0.95f, 0.06f), now)
        } else if (audio.isRunning) {
            if (now < muteUntil) {
                s.level *= 0.92f
            } else {
                if (chimeMuted) {
                    // The chime mute just ended and the string is still ringing: exempt the mute
                    // interval from the pause rule so it resumes without re-settle / re-lock.
                    engine.muteEnded(now)
                    chimeMuted = false
                }
                val seq = audio.seq
                if (seq != lastSeq) {
                    lastSeq = seq
                    lastResultAt = now
                    engine.update(audio.latest, now)
                    audio.hint = if (s.hasReading) s.target else -1
                } else if (now - lastResultAt > 150L) {
                    engine.update(null, now)
                }
            }
        } else {
            // The microphone stopped or failed mid-session: keep feeding the engine silence so the
            // reading holds for HOLD_MS and then clears instead of freezing behind the error banner.
            chimeMuted = false
            engine.update(null, now)
        }
        if (s.justTuned) onTuned(now)
        if (audioReady && !audio.isRunning && audio.failed && tv.micState == 0) tv.micState = 3
        tv.tick(now)
        // justTuned is a one-shot: while the chime mutes the engine, update() is not called and would never clear it,
        // so onTuned() fired again on every frame, pushed muteUntil forward each time and the tuner stayed deaf for
        // good after the first green string. It is consumed here, after the view has seen it.
        s.justTuned = false
    }

    private fun onTuned(now: Long) {
        if (prefs.haptics) {
            tv.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
            )
        }
        if (prefs.ding) {
            // The chime must not be mistaken for the string: stay deaf for a moment.
            muteUntil = now + 650L
            chimeMuted = true
            ToneSynth.ding()
        }
    }

    private fun playReference(freq: Float) {
        muteUntil = SystemClock.uptimeMillis() + 2950L
        // A reference tone is not a chime: the lock stays reset, so the pause is not exempted.
        chimeMuted = false
        engine.resetReading()
        Thread { ToneSynth.pluck(freq) }.start()
    }

    // ------------------------------------------------------------------------------------------------------------
    // microphone
    // ------------------------------------------------------------------------------------------------------------

    private fun hasMic(): Boolean =
        Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestMic() {
        if (Build.VERSION.SDK_INT >= 23) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_MIC) return
        if (hasMic()) {
            micBlocked = false
            if (active) startAudio()
        } else if (Build.VERSION.SDK_INT >= 23) {
            micBlocked = !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            tv.micState = if (micBlocked) 2 else 1
        }
    }

    private fun startAudio() {
        if (audio.isRunning) { tv.micState = 0; audioReady = true; return }
        tv.micState = 0
        Thread {
            val ok = audio.start()
            runOnUiThread {
                if (!active) {
                    audio.stop()
                } else {
                    tv.micState = if (ok) 0 else 3
                    audioReady = true
                    lastSeq = -1
                }
            }
        }.start()
    }

    override fun onMicTap() {
        when {
            hasMic() -> startAudio()
            micBlocked -> {
                try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                } catch (_: Exception) { }
            }
            else -> requestMic()
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // TunerView.Host
    // ------------------------------------------------------------------------------------------------------------

    override fun onSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    override fun onDonate() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DONATE_URL)))
        } catch (_: Exception) {
            Ui.toast(this, DONATE_URL)
        }
    }

    override fun onPickTuning() {
        Sheet.tuningPicker(this, insetBottom, prefs) { applyTuning() }
    }

    override fun onPickA4() {
        Sheet.a4Picker(this, insetBottom, prefs) { applyA4() }
    }

    override fun onToggleAuto() {
        val a = !prefs.auto
        prefs.auto = a
        // Switching to manual keeps you on the string you were tuning.
        val s = engine.s
        if (!a && s.hasReading && s.target >= 0) engine.manualIndex = s.target
        engine.auto = a
        engine.resetReading()
        tv.auto = a
        syncSpot()
    }

    override fun onString(index: Int) {
        val t = engine.tuning ?: return
        if (index !in t.notes.indices) return
        // Note on: a tap only sounds the string, so Auto keeps following what you play.
        if (prefs.auto && !prefs.tapSound) {
            prefs.auto = false
            engine.auto = false
            tv.auto = false
        }
        engine.manualIndex = index
        syncSpot()
        if (prefs.tapSound) {
            val hz = Notes.freq(t.notes[index], prefs.a4.toFloat())
            playReference(hz)
            tv.ring(index, hz, SystemClock.uptimeMillis())
            warnIfMuted()
        }
    }

    private var lastVolumeWarn = 0L

    /** The note plays on the media volume: if that is turned all the way down, say so instead of staying silent. */
    private fun warnIfMuted() {
        val now = SystemClock.uptimeMillis()
        if (now - lastVolumeWarn < 5000L) return
        val am = getSystemService(AUDIO_SERVICE) as? android.media.AudioManager ?: return
        if (am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0) {
            lastVolumeWarn = now
            Ui.toast(this, R.string.volume_off)
        }
    }

    /**
     * A string of the neck was touched (it sounds the moment the finger lands on it) or crossed by a sliding finger.
     * Unlike a peg tap, it leaves the strings already ringing alone, so a strum sounds as one chord.
     */
    override fun onNeckString(index: Int) {
        val t = engine.tuning ?: return
        if (index !in t.notes.indices || !prefs.tapSound) return
        engine.manualIndex = index
        syncSpot()
        val hz = Notes.freq(t.notes[index], prefs.a4.toFloat())
        muteUntil = SystemClock.uptimeMillis() + 2950L
        chimeMuted = false
        engine.resetReading()
        Thread { ToneSynth.pluckLayered(hz) }.start()
        tv.ring(index, hz, SystemClock.uptimeMillis())
        warnIfMuted()
    }

    /** Synthesises the strings of the current tuning in the background so the first touch sounds without delay. */
    private fun warmTones() {
        val t = engine.tuning ?: return
        if (t.isChromatic || t.notes.isEmpty() || !prefs.tapSound) return
        val a4 = prefs.a4.toFloat()
        val fs = FloatArray(t.notes.size) { Notes.freq(t.notes[it], a4) }
        val th = Thread { try { ToneSynth.warm(fs) } catch (_: Throwable) { } }
        th.priority = Thread.MIN_PRIORITY
        th.start()
    }

    override fun onToggleNote() {
        val on = !prefs.tapSound
        prefs.tapSound = on
        tv.refTone = on
        if (!on) {
            ToneSynth.cancel()
            tv.stopRing()
            muteUntil = 0L
        } else warmTones()
    }

    // ------------------------------------------------------------------------------------------------------------
    // update banner
    // ------------------------------------------------------------------------------------------------------------

    private fun buildUpdateBar(root: FrameLayout) {
        bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.background = Ui.rounded(Palette.surfaceHi, Ui.dp(this, 24f).toFloat(), Palette.accent, Ui.dp(this, 1f))
        bar.setPadding(Ui.dp(this, 18f), Ui.dp(this, 8f), Ui.dp(this, 8f), Ui.dp(this, 8f))
        barText = Ui.label(this, "", 14f, Palette.text, true)
        barBtn = Ui.label(this, "", 14f, Palette.onAccent, true)
        barBtn.gravity = Gravity.CENTER
        barBtn.minHeight = Ui.dp(this, 40f)
        barBtn.setPadding(Ui.dp(this, 18f), 0, Ui.dp(this, 18f), 0)
        barBtn.background = Ui.tap(this, Palette.accent, 20f)
        bar.addView(barText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(barBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        bar.visibility = View.GONE
        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        lp.leftMargin = Ui.dp(this, 16f)
        lp.rightMargin = Ui.dp(this, 16f)
        lp.bottomMargin = Ui.dp(this, 14f)
        root.addView(bar, lp)
        barBtn.setOnClickListener { upd.primary() }
        barText.setOnClickListener { whatsNew() }
    }

    private fun renderUpdate() {
        val i = upd.info
        val v = i?.version ?: ""
        when (upd.phase) {
            UpdateController.Phase.NONE -> {
                bar.visibility = View.GONE
                tv.bottomReserve = 0
                return
            }
            UpdateController.Phase.AVAILABLE -> {
                barText.text = getString(R.string.update_available, v)
                barBtn.text = getString(R.string.update)
            }
            UpdateController.Phase.DOWNLOADING -> {
                barText.text = getString(R.string.update_downloading, upd.percent)
                barBtn.text = getString(R.string.update_cancel)
            }
            UpdateController.Phase.READY -> {
                barText.text = getString(R.string.update_ready, v)
                barBtn.text = getString(R.string.update_install)
            }
            UpdateController.Phase.FAILED -> {
                barText.text = getString(R.string.update_failed)
                barBtn.text = getString(R.string.update)
            }
        }
        barBtn.isEnabled = !upd.cancelling
        if (bar.visibility != View.VISIBLE) {
            bar.visibility = View.VISIBLE
            tv.bottomReserve = Ui.dp(this, 68f)
        }
    }

    private fun whatsNew() {
        val i = upd.info ?: return
        if (i.notes.isEmpty()) return
        // Release notes are Markdown; show them as plain, lightly cleaned text.
        val text = i.notes.replace(Regex("(?m)^#+\\s*"), "").replace("**", "").replace("`", "")
            .replace(Regex("\\[([^\\]]+)\\]\\(([^)]+)\\)"), "$1")
        Sheet.message(this, insetBottom, getString(R.string.whats_new, i.version), text, getString(R.string.ok))
    }

    companion object {
        private const val REQ_MIC = 7
        const val DONATE_URL = "https://the-evilenor.vercel.app/support"
    }
}


