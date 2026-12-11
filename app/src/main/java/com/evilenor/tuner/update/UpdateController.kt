// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner.update

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.evilenor.tuner.R
import com.evilenor.tuner.Ui
import java.io.File

/**
 * Drives the GitHub self-update for one screen: silent check on launch (at most every 10 minutes), the APK is fetched
 * in the background as soon as it is found, and one tap installs it. The screen only has to draw [phase] / [percent]
 * and forward the tap to [primary].
 */
class UpdateController(private val act: Activity, private val onChange: () -> Unit) {

    enum class Phase { NONE, AVAILABLE, DOWNLOADING, READY, FAILED }

    var phase = Phase.NONE
        private set
    var info: Updater.Info? = null
        private set
    var percent = 0
        private set
    var cancelling = false
        private set
    private var file: File? = null

    private val ui = Handler(Looper.getMainLooper())
    private var checking = false
    private var busy = false
    private var retried = false
    private var pendingInstall = false

    /** Set false to keep the screen quiet (a manual check always reports back). */
    private val deferred = Runnable { if (!act.isFinishing) check(false) }

    val isChecking: Boolean get() = checking

    /** Shows what an earlier run already knows (a pending update, a finished download). */
    fun restore() {
        try { Updater.cleanup(act) } catch (_: Throwable) { }
        Updater.loadPending(act)?.let { show(it) }
    }

    fun scheduleSilentCheck() {
        ui.removeCallbacks(deferred)
        ui.postDelayed(deferred, 1200)
    }

    fun stop() { ui.removeCallbacks(deferred) }

    /** Back from the "allow installs" settings page: finish the install that was waiting for it. */
    fun onResume() {
        if (pendingInstall && Updater.canInstall(act)) {
            pendingInstall = false
            val f = file
            if (f != null && f.isFile) install(f)
        }
    }

    /** Looks for a newer GitHub release. [manual] checks always report their outcome, silent ones never do. */
    fun check(manual: Boolean) {
        if (busy || checking) return
        val prefs = act.getSharedPreferences("litetuner", android.content.Context.MODE_PRIVATE)
        // A silent check costs a few hundred bytes, so it may run every 10 minutes. A failed check does not count.
        if (!manual && System.currentTimeMillis() - prefs.getLong("upd_check", 0L) < 10 * 60_000L) return
        checking = true
        if (manual) onChange()
        try {
            Thread {
                var found: Updater.Info? = null
                var failed = false
                try {
                    found = Updater.check(act)
                } catch (_: Throwable) {
                    failed = true
                }
                val result = found
                if (!failed) {
                    retried = false
                    prefs.edit().putLong("upd_check", System.currentTimeMillis()).apply()
                    if (result != null) Updater.savePending(act, result) else Updater.clearPending(act)
                }
                ui.post {
                    checking = false
                    if (act.isFinishing || busy) return@post
                    if (failed && !manual && !retried) {
                        retried = true
                        ui.postDelayed(deferred, 30_000)
                    }
                    if (result != null) {
                        show(result)
                        if (file == null) startDownload(result, autoInstall = false)
                    } else if (!failed) {
                        info = null; file = null; phase = Phase.NONE
                        onChange()
                    } else onChange()
                    if (result == null && manual) {
                        Ui.toast(
                            act,
                            if (failed) act.getString(R.string.update_check_failed)
                            else act.getString(R.string.update_up_to_date, Updater.installedVersion(act))
                        )
                    }
                }
            }.start()
        } catch (_: Exception) {
            checking = false
        }
    }

    private fun show(i: Updater.Info) {
        if (info?.version != i.version || file == null) file = Updater.readyFile(act, i)
        info = i
        phase = if (file != null) Phase.READY else Phase.AVAILABLE
        onChange()
    }

    /** The button next to the update message was tapped. */
    fun primary() {
        val ready = file
        if (ready != null && ready.isFile) { install(ready); return }
        if (ready != null) {
            // The saved APK is gone (storage cleaned): go back to "Update" and download again.
            file = null
            info?.let { show(it) }
        }
        val i = info ?: return
        if (busy) { cancelling = true; onChange(); return }
        startDownload(i, autoInstall = true)
    }

    private fun startDownload(i: Updater.Info, autoInstall: Boolean) {
        if (busy) return
        busy = true
        cancelling = false
        percent = 0
        phase = Phase.DOWNLOADING
        onChange()
        try {
            Thread {
                var done: File? = null
                for (attempt in 0 until 2) {
                    try {
                        done = Updater.download(
                            act, i,
                            { d, total ->
                                val p = if (total > 0) (d * 100 / total).toInt().coerceIn(0, 100) else 0
                                ui.post { percent = p; if (busy) onChange() }
                            },
                            { act.isFinishing || cancelling }
                        )
                        break
                    } catch (t: Throwable) {
                        Log.w("PencilTune", "update download failed (attempt ${attempt + 1})", t)
                        if (act.isFinishing || cancelling) break
                        try { Thread.sleep(1500) } catch (_: InterruptedException) { break }
                    }
                }
                val f = done
                ui.post {
                    busy = false
                    if (act.isFinishing) return@post
                    if (f == null) {
                        phase = if (cancelling || !autoInstall) Phase.AVAILABLE else Phase.FAILED
                    } else {
                        file = f
                        phase = Phase.READY
                        if (autoInstall) install(f)
                    }
                    cancelling = false
                    onChange()
                }
            }.start()
        } catch (_: Exception) {
            busy = false
            phase = Phase.AVAILABLE
            onChange()
        }
    }

    private fun install(f: File) {
        if (!Updater.canInstall(act)) {
            pendingInstall = true
            Ui.toast(act, R.string.update_allow)
            try { act.startActivity(Updater.unknownSourcesIntent(act)) } catch (_: Exception) { }
            return
        }
        try {
            act.startActivity(Updater.installIntent(f))
        } catch (_: Exception) {
            Ui.toast(act, R.string.update_failed)
        }
    }
}
