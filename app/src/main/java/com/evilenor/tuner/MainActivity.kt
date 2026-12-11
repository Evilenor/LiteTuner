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
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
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
    private var demoUpdate = 0
    /** Debug demo: seconds the faked string takes to be tuned from [demoCents] to pure (0 = it stays where it is). */
    private var demoSweep = 0f
    private var demoT0 = 0L
    /** The very first launch: the signature is written slowly, and again once the microphone question is answered. */
    private var firstRun = false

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
        // the volume keys set the loudness of the notes, not of the ringer
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        audio = TunerAudio(applicationContext)

        tv = TunerView(this)
        tv.engine = engine
        tv.host = this
        val root = FrameLayout(this)
        root.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        Ui.insets(root) { _, top, _, bottom ->
            insetBottom = bottom
            tv.setInsets(top, bottom)
        }

        upd = UpdateController(this) { renderUpdate() }
        upd.restore()
        applyTuning()
        if (demoUpdate > 0) renderUpdate()
        if (!prefs.sp.getBoolean("intro_done", false)) {
            prefs.sp.edit().putBoolean("intro_done", true).apply()
            firstRun = true
            tv.sign(true)
        }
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
        demoUpdate = i.getIntExtra("demo_update", 0)
        demoSweep = i.getFloatExtra("demo_sweep", 0f)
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
        ToneSynth.voice = ToneSynth.Voice.of(inst.id)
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
            var cents = demoCents
            if (demoSweep > 0f) {
                // a string being tuned: it climbs from where it started to pure, wobbling a little like a turning peg
                if (demoT0 == 0L) demoT0 = now
                val t = (now - demoT0) / 1000f
                val k = (t / demoSweep).coerceIn(0f, 1f)
                cents = demoCents * (1f - k) * (1f - k) + 1.4f * Math.sin(t * 5.3).toFloat() * (1f - k)
            }
            val f = (Notes.freq(demoMidi, prefs.a4.toFloat()) * Math.pow(2.0, cents / 1200.0)).toFloat()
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
        if (firstRun) { firstRun = false; tv.sign(true) }   // the system dialog covered the welcome: play it now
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
    // updates: a badge on the tuner, and a sheet with the release notes and one button
    // ------------------------------------------------------------------------------------------------------------

    private var updStatus: TextView? = null
    private var updButton: TextView? = null

    private fun renderUpdate() {
        val state = if (demoUpdate > 0) demoUpdate else when (upd.phase) {
            UpdateController.Phase.NONE -> TunerView.UPD_NONE
            UpdateController.Phase.AVAILABLE -> TunerView.UPD_AVAILABLE
            UpdateController.Phase.DOWNLOADING -> TunerView.UPD_LOADING
            UpdateController.Phase.READY -> TunerView.UPD_READY
            UpdateController.Phase.FAILED -> TunerView.UPD_FAILED
        }
        tv.setUpdate(state, upd.percent)
        renderUpdateSheet()
    }

    private fun renderUpdateSheet() {
        val status = updStatus ?: return
        val button = updButton ?: return
        val v = upd.info?.version ?: if (demoUpdate > 0) "9.9.9" else ""
        when (upd.phase) {
            UpdateController.Phase.DOWNLOADING -> {
                status.text = getString(R.string.update_downloading, upd.percent)
                button.text = getString(R.string.update_cancel)
            }
            UpdateController.Phase.READY -> {
                status.text = getString(R.string.update_ready, v)
                button.text = getString(R.string.update_install)
            }
            UpdateController.Phase.FAILED -> {
                status.text = getString(R.string.update_failed)
                button.text = getString(R.string.update)
            }
            else -> {
                status.text = getString(R.string.update_available, v)
                button.text = getString(R.string.update)
            }
        }
        button.isEnabled = !upd.cancelling
    }

    override fun onUpdate() {
        // Debug demo (CI screenshots): the badge was faked, so the sheet shows made-up notes
        val demo = demoUpdate > 0 && upd.info == null
        val i = upd.info
        if (i == null && !demo) return
        val version = i?.version ?: "9.9.9"
        val sh = Sheet(this, insetBottom)
        sh.title(getString(R.string.whats_new, version))
        // Release notes are Markdown; show them as plain, lightly cleaned text.
        val raw = i?.notes ?: "## Demo\n- A pencil that signs the tuner\n- Strings you can strum\n- A badge when a new version is out"
        val notes = raw.replace(Regex("(?m)^#+\\s*"), "").replace("**", "").replace("`", "")
            .replace(Regex("\\[([^\\]]+)\\]\\(([^)]+)\\)"), "$1").trim()
        if (notes.isNotEmpty()) {
            val scroll = MaxHeightScroll(this, (resources.displayMetrics.heightPixels * 0.45f).toInt())
            val body = Ui.label(this, notes, 15f, Palette.textDim)
            body.setLineSpacing(0f, 1.15f)
            scroll.addView(body)
            sh.add(scroll)
        }
        val status = Ui.label(this, "", 14f, Palette.text, true)
        status.gravity = Gravity.CENTER
        sh.add(status, 14f)
        val button = Ui.label(this, "", 16f, Palette.onAccent, true)
        button.gravity = Gravity.CENTER
        button.minHeight = Ui.dp(this, 52f)
        button.background = Ui.tap(this, Palette.accent, 26f)
        button.setOnClickListener { upd.primary() }
        sh.add(button, 10f)
        updStatus = status
        updButton = button
        renderUpdateSheet()
        sh.show()
    }

    companion object {
        private const val REQ_MIC = 7
        const val DONATE_URL = "https://the-evilenor.vercel.app/support"
    }
}


