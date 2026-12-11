// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
package com.evilenor.tuner.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Self-updater backed by GitHub Releases, same as LiteQR and LiteDocs. The only network requests the app
 * ever makes are the release check and the APK download itself.
 */
object Updater {

    private const val REPO = "Evilenor/PencilTune"
    private const val API_BASE = "https://api.github.com/repos/$REPO/releases"
    private const val DL_BASE = "https://github.com/$REPO/releases/download"
    private const val APK_NAME = "PencilTune.apk"
    private const val UA = "PencilTune-Updater"
    private const val MAX_APK_BYTES = 20L * 1024 * 1024
    /** Slowest acceptable download: readTimeout is per read, so without this a slow drip could run forever. */
    private const val MAX_DOWNLOAD_MS = 10 * 60 * 1000L
    /** At most this many redirects are followed, each re-validated against the allowlist. */
    private const val MAX_REDIRECTS = 5

    /** A SHA-256 digest is exactly 64 hex chars; anything else means "no checksum", never "skip the check". */
    fun isValidSha256(s: String?): Boolean =
        s != null && s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    /** Hosts an update may ever come from. Anything else — including a redirect target — is rejected. */
    fun isAllowedUpdateHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val h = host.lowercase().removeSuffix(".")
        if (h == "github.com" || h == "api.github.com" ||
            h == "objects.githubusercontent.com" || h == "release-assets.githubusercontent.com"
        ) return true
        return h == "githubusercontent.com" || h.endsWith(".githubusercontent.com")
    }

    /** True for an https URL on an allowlisted update host. */
    fun isAllowedUpdateUrl(url: String): Boolean = try {
        val u = URL(url)
        u.protocol.equals("https", ignoreCase = true) && isAllowedUpdateHost(u.host)
    } catch (_: Exception) {
        false
    }

    class Info(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val size: Long,
        val sha256: String?,
        val pageUrl: String
    )

    class Cancelled : IOException("cancelled")

    // ---- persistence: what we know about a pending update survives restarts ----

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("litetuner", Context.MODE_PRIVATE)

    /** Downloaded updates live here, away from any cache clean-ups. */
    fun updateDir(ctx: Context): File = File(ctx.filesDir, "update").apply { mkdirs() }

    fun savePending(ctx: Context, i: Info) {
        prefs(ctx).edit()
            .putString("upd_ver", i.version).putString("upd_notes", i.notes)
            .putString("upd_url", i.apkUrl).putLong("upd_size", i.size)
            .putString("upd_sha", i.sha256).putString("upd_page", i.pageUrl)
            .apply()
    }

    fun loadPending(ctx: Context): Info? {
        val p = prefs(ctx)
        val v = p.getString("upd_ver", null) ?: return null
        val url = p.getString("upd_url", null) ?: return null
        return Info(
            version = v, notes = p.getString("upd_notes", "") ?: "", apkUrl = url,
            size = p.getLong("upd_size", -1), sha256 = p.getString("upd_sha", null),
            pageUrl = p.getString("upd_page", "") ?: ""
        )
    }

    fun clearPending(ctx: Context) {
        prefs(ctx).edit().remove("upd_ver").remove("upd_notes").remove("upd_url")
            .remove("upd_size").remove("upd_sha").remove("upd_page").apply()
    }

    /** The APK we already downloaded for [info], if it is still there and still valid. Otherwise null. */
    fun readyFile(ctx: Context, info: Info): File? {
        val f = File(updateDir(ctx), "PencilTune-${info.version}.apk")
        if (!f.isFile) return null
        // Fail closed: a download whose size or checksum is unknown (e.g. saved by an older
        // version) is never trusted — it is deleted and downloaded again, verified, instead.
        val sha = info.sha256
        if (sha == null || !isValidSha256(sha) || info.size <= 0) { f.delete(); return null }
        if (f.length() != info.size || fileSha256(f) != sha.lowercase()) { f.delete(); return null }
        @Suppress("DEPRECATION")
        val pi = ctx.packageManager.getPackageArchiveInfo(f.path, signingFlags())
        if (pi == null || pi.packageName != ctx.packageName ||
            compare(pi.versionName ?: "0", installedVersion(ctx)) <= 0 ||
            !sameSigner(ctx, pi)
        ) { f.delete(); return null }
        return f
    }

    /** After an update was installed: forget it and delete leftover files for versions we already have. */
    fun cleanup(ctx: Context) {
        val cur = installedVersion(ctx)
        val p = loadPending(ctx)
        if (p != null && compare(p.version, cur) <= 0) clearPending(ctx)
        updateDir(ctx).listFiles()?.forEach { f ->
            val v = f.name.removePrefix("PencilTune-").removeSuffix(".part").removeSuffix(".apk")
            if (compare(v, cur) <= 0) f.delete()
        }
    }

    fun installedVersion(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
    } catch (_: Exception) {
        "0"
    }

    /**
     * Returns release info if a newer build than the installed one exists, otherwise null. Throws on network errors.
     *
     * Built to keep working when things go wrong:
     *  1. The newest tag comes from the redirect of the public "releases/latest" page: a few hundred bytes, and
     *     it does not use the GitHub API quota (which is shared by everyone behind the same IP address).
     *  2. Only when that tag is newer, the release details (notes, size, checksum) are fetched from the API.
     *  3. If the API is unavailable, the standard asset address and its .sha256 file are used instead.
     *  4. If the redirect itself fails, the API alone is tried.
     */
    fun check(ctx: Context): Info? {
        val installed = installedVersion(ctx)
        val tag = try { latestTag() } catch (_: IOException) { null }
        if (tag == null) return checkViaApi("$API_BASE/latest", installed)
        val version = tag.removePrefix("v").removePrefix("V")
        if (version.isEmpty() || compare(version, installed) <= 0) return null
        val viaApi = try { checkViaApi("$API_BASE/tags/$tag", installed) } catch (_: IOException) { null }
        if (viaApi != null) return viaApi
        // Last resort: the standard asset address and its .sha256 file. The size comes from a
        // HEAD request on the APK itself. A newer release with no checksum or no size is not
        // an update: offering it would hand an unverified APK to the installer, so fail loudly
        // instead — the check reports an error (and retries) rather than pretending nothing is new.
        val sha = fetchSha256("$DL_BASE/$tag/$APK_NAME.sha256")
        val size = fetchSize("$DL_BASE/$tag/$APK_NAME")
        if (!isValidSha256(sha) || size <= 0) throw IOException("Cannot verify update $version")
        return Info(
            version = version,
            notes = "",
            apkUrl = "$DL_BASE/$tag/$APK_NAME",
            size = size,
            sha256 = sha,
            pageUrl = "https://github.com/$REPO/releases/tag/$tag"
        )
    }

    /** The tag of the newest published release, read from where "releases/latest" redirects to. */
    private fun latestTag(): String {
        val c = open("https://github.com/$REPO/releases/latest")
        try {
            c.instanceFollowRedirects = false
            c.requestMethod = "HEAD"
            val code = c.responseCode
            val where = c.getHeaderField("Location")
            if (code !in 300..399 || where == null) throw IOException("HTTP $code")
            val tag = Uri.decode(where.substringAfterLast("/tag/", ""))
            if (tag.isEmpty() || tag.contains('/')) throw IOException("No release")
            return tag
        } finally {
            c.disconnect()
        }
    }

    private fun checkViaApi(url: String, installed: String): Info? {
        val c = openConnected(url) { it.setRequestProperty("Accept", "application/vnd.github+json") }
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            if (j.optBoolean("draft") || j.optBoolean("prerelease")) return null
            val tagName = j.optString("tag_name")
            val tag = tagName.removePrefix("v").removePrefix("V")
            if (tag.isEmpty() || compare(tag, installed) <= 0) return null
            val assets = j.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name")
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                val digest = a.optString("digest", "")
                val apk = a.getString("browser_download_url")
                // A newer release with no checksum or no size is not an update: offering it
                // would hand an unverified APK to the installer. Fail loudly so the check
                // reports an error (and retries) instead of silently pretending nothing is new.
                val sha = if (digest.startsWith("sha256:")) digest.substring(7).lowercase()
                else fetchSha256("$apk.sha256")
                val size = a.optLong("size", -1)
                if (!isValidSha256(sha) || size <= 0) throw IOException("Cannot verify update $tag")
                return Info(
                    version = tag,
                    notes = j.optString("body", "").trim(),
                    apkUrl = apk,
                    size = size,
                    sha256 = sha,
                    pageUrl = j.optString("html_url")
                )
            }
            return null
        } finally {
            c.disconnect()
        }
    }

    /** Reads a "<hex>  name" checksum file. Null when it is missing or not a SHA-256. */
    private fun fetchSha256(url: String): String? = try {
        val c = openConnected(url)
        try {
            if (c.responseCode != 200) null
            else {
                val hex = c.inputStream.bufferedReader().use { it.readText() }.trim().substringBefore(' ').lowercase()
                if (hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }) hex else null
            }
        } finally {
            c.disconnect()
        }
    } catch (_: IOException) {
        null
    }

    /**
     * Downloads the APK. The file is only kept when everything verifies: the size and the
     * SHA-256 from the release metadata must both be known and must both match the downloaded
     * bytes, and the APK must be this app, newer than the installed one, and signed with the
     * same key. Anything else deletes the partial file and throws — an unverified update is
     * never handed to the installer.
     */
    fun download(
        ctx: Context,
        info: Info,
        progress: (done: Long, total: Long) -> Unit,
        cancelled: () -> Boolean
    ): File {
        // Fail closed before any network use: without a checksum and a size there is nothing
        // to verify the download against.
        val sha = info.sha256?.lowercase()
        if (sha == null || !isValidSha256(sha) || info.size <= 0) throw IOException("Update cannot be verified")
        val dir = updateDir(ctx)
        dir.listFiles()?.forEach {
            if (it.name.endsWith(".part") || (it.name.endsWith(".apk") && it.name != "PencilTune-${info.version}.apk")) it.delete()
        }
        val part = File(dir, "PencilTune-${info.version}.apk.part")
        val out = File(dir, "PencilTune-${info.version}.apk")
        out.delete()
        val md = MessageDigest.getInstance("SHA-256")
        val c = openConnected(info.apkUrl)
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            // URLConnection.contentLengthLong is only available on API 24+, while the
            // app supports API 21. APKs are far below Int.MAX_VALUE, so use the
            // compatible property and keep the updater working on older devices.
            val contentLength = c.contentLength
            val total = if (contentLength > 0) contentLength.toLong() else info.size
            if (total > MAX_APK_BYTES) throw IOException("Unexpectedly large update")
            var done = 0L
            var last = 0L
            val startedAt = System.currentTimeMillis()
            c.inputStream.use { input ->
                FileOutputStream(part).use { os ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        if (cancelled()) throw Cancelled()
                        // readTimeout is per read: a slow drip of one byte at a time would
                        // otherwise keep this download alive forever.
                        if (System.currentTimeMillis() - startedAt > MAX_DOWNLOAD_MS) throw IOException("Download timed out")
                        val n = input.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        md.update(buf, 0, n)
                        done += n
                        // Enforced on every chunk, not only when the size is known up front:
                        // with a chunked response both Content-Length and info.size can be -1.
                        if (done > MAX_APK_BYTES) throw IOException("Unexpectedly large update")
                        val now = System.currentTimeMillis()
                        if (now - last > 120) { last = now; progress(done, total) }
                    }
                }
            }
            progress(done, total)
            if (part.length() != info.size) throw IOException("Incomplete download")
        } catch (t: Throwable) {
            part.delete()
            throw t
        } finally {
            c.disconnect()
        }

        val hex = md.digest().joinToString("") { "%02x".format(it) }
        if (hex != sha) {
            part.delete()
            throw IOException("Checksum mismatch")
        }
        if (!part.renameTo(out)) throw IOException("Cannot store update")

        // Sanity checks: must be this app, newer than the installed one, and signed with the same key.
        @Suppress("DEPRECATION")
        val pi = ctx.packageManager.getPackageArchiveInfo(out.path, signingFlags())
        if (pi == null || pi.packageName != ctx.packageName) {
            out.delete()
            throw IOException("Not a PencilTune package")
        }
        if (compare(pi.versionName ?: "0", installedVersion(ctx)) <= 0) {
            out.delete()
            throw IOException("Not a newer version")
        }
        if (!sameSigner(ctx, pi)) {
            out.delete()
            throw IOException("Update is not signed by the same key")
        }
        return out
    }

    /** True when the system lets this app hand the APK to the package installer. */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))

    fun installIntent(file: File): Intent {
        val uri = ShareProvider.uriFor(file.name)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** Numeric dotted-version comparison: 1.10.0 > 1.9.3 > 1.9. */
    fun compare(a: String, b: String): Int {
        val x = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12_000
        c.readTimeout = 20_000
        // Redirects are followed by hand in openConnected() so every hop can be checked
        // against the allowlist; an automatic redirect could otherwise land on any host.
        c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", UA)
        return c
    }

    /**
     * Opens [url] and follows redirects by hand, validating the https scheme and the host of
     * the original URL and of every redirect target. Returns a connected connection (or throws).
     * [configure] runs on every hop, before it connects.
     */
    private fun openConnected(url: String, configure: (HttpURLConnection) -> Unit = {}): HttpURLConnection {
        var current = url
        repeat(MAX_REDIRECTS) {
            if (!isAllowedUpdateUrl(current)) throw IOException("Blocked update URL")
            val c = open(current)
            configure(c)
            val code = c.responseCode
            if (code !in 300..399) return c
            val loc = c.getHeaderField("Location")
            c.disconnect()
            if (loc.isNullOrBlank()) throw IOException("Redirect without Location")
            current = URL(URL(current), loc).toString()
        }
        throw IOException("Too many redirects")
    }

    /** Content-Length of [url] (HEAD request), or -1 when the server does not say. */
    private fun fetchSize(url: String): Long = try {
        val c = openConnected(url) { it.requestMethod = "HEAD" }
        try {
            if (c.responseCode != 200) -1 else c.contentLength.toLong().takeIf { it > 0 } ?: -1
        } finally {
            c.disconnect()
        }
    } catch (_: IOException) {
        -1
    }

    /** SHA-256 of a file, lowercase hex. */
    private fun fileSha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Flags that ask for an APK's signing certificates: the modern flag on API 28+, the old one before that. */
    @Suppress("DEPRECATION")
    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES

    /** SHA-256 digests of the certificates that signed [pi], or empty when they cannot be read. */
    @Suppress("DEPRECATION")
    private fun signerDigests(pi: PackageInfo): Set<String> {
        val sigs: Array<Signature>? = if (Build.VERSION.SDK_INT >= 28) {
            pi.signingInfo?.apkContentsSigners
        } else {
            pi.signatures
        }
        if (sigs.isNullOrEmpty()) return emptySet()
        return sigs.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    /**
     * True when [apk] is signed by at least one certificate that also signed the installed app.
     * Fail-closed: false when either side cannot be read.
     */
    private fun sameSigner(ctx: Context, apk: PackageInfo): Boolean {
        val installed = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, signingFlags())
        } catch (_: Exception) {
            null
        } ?: return false
        val installedDigests = signerDigests(installed)
        val apkDigests = signerDigests(apk)
        if (installedDigests.isEmpty() || apkDigests.isEmpty()) return false
        return installedDigests.intersect(apkDigests).isNotEmpty()
    }
}
