package com.nuladev.speedtest

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** New versions from the app's GitHub releases. Android itself asks before it installs one. */
object Updater {
    private const val LATEST = "https://api.github.com/repos/NulaDev/SpeedTest/releases/latest"
    private const val DAY = 24 * 3_600_000L

    class Release(val version: String, val url: String, val size: Long, private val text: String) {
        /** What is new, in the app's language. The release text has a part for each. */
        val notes get() = text.replace("\r", "").substringAfter(tr("### English", "### Srpski"), "").substringBefore("\n#").trim()
    }
    enum class State { QUIET, CHECKING, NEWEST, OFFLINE, LOADING, FAILED }

    var state by mutableStateOf(State.QUIET); private set
    var found by mutableStateOf<Release?>(null); private set
    /** The window about a new version is open */
    var offer by mutableStateOf(false)
    /** 0..1 while downloading */
    var part by mutableFloatStateOf(0f); private set

    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val main = Handler(Looper.getMainLooper())

    fun start(c: Context, p: SharedPreferences) { app = c; prefs = p }

    /** When the app is opened, at most once a day. Says nothing unless there is a new version. */
    fun look() {
        val since = System.currentTimeMillis() - prefs.getLong("updateLook", 0)
        if (since in 0 until DAY || App.net == Net.NONE || state != State.QUIET) return
        check(quiet = true)
    }

    fun check(quiet: Boolean = false) {
        if (state == State.CHECKING || state == State.LOADING) return
        if (!quiet) state = State.CHECKING
        thread(name = "update look") {
            val answer = runCatching { ask() }
            main.post {
                if (state == State.LOADING) return@post
                if (answer.isSuccess) prefs.edit().putLong("updateLook", System.currentTimeMillis()).apply()
                val r = answer.getOrNull()
                if (r != null) { found = r; offer = true }
                state = if (quiet || r != null) State.QUIET else if (answer.isSuccess) State.NEWEST else State.OFFLINE
            }
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "SpeedTest/" + BuildConfig.VERSION_NAME)
    }

    /** The newest release if it is newer than this app, else null. Fails when GitHub doesn't answer. */
    private fun ask(): Release? {
        val c = open(LATEST)
        val text = try {
            // No release yet
            if (c.responseCode == 404) return null
            c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
        val o = JSONObject(text)
        val version = o.getString("tag_name").removePrefix("v")
        if (!newer(version, BuildConfig.VERSION_NAME)) return null
        val files = o.getJSONArray("assets")
        val f = (0 until files.length()).map { files.getJSONObject(it) }.firstOrNull { it.getString("name") == "SpeedTest-$version.apk" } ?: return null
        return Release(version, f.getString("browser_download_url"), f.getLong("size"), o.optString("body"))
    }

    /** Downloads the new version and hands it to Android. */
    fun install() {
        val r = found ?: return
        if (state == State.LOADING) return
        if (!app.packageManager.canRequestPackageInstalls()) {
            // Android wants a yes for this app once; after that, tap Update again
            runCatching { app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        state = State.LOADING
        part = 0f
        thread(name = "update") {
            val file = runCatching { load(r) }.getOrNull()
            main.post {
                state = if (file == null) State.FAILED else State.QUIET
                if (file != null && runCatching { show(file) }.isFailure) state = State.FAILED
            }
        }
    }

    private fun load(r: Release): File {
        val dir = File(app.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "SpeedTest-${r.version}.apk")
        if (file.length() == r.size && ours(file)) return file
        dir.listFiles()?.forEach { it.delete() }
        val c = open(r.url)
        try {
            c.inputStream.use { from ->
                file.outputStream().use { to ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = 0
                    while (true) {
                        val n = from.read(buf)
                        if (n < 0) break
                        to.write(buf, 0, n)
                        done += n
                        val percent = (done * 100 / r.size.coerceAtLeast(1)).toInt().coerceAtMost(100)
                        if (percent != shown) { shown = percent; main.post { part = percent / 100f } }
                    }
                }
            }
        } finally { c.disconnect() }
        if (file.length() != r.size || !ours(file)) { file.delete(); error("not a complete Speed Test update") }
        return file
    }

    /** The file is this app, newer, and signed with the same key. */
    private fun ours(file: File): Boolean {
        val pm = app.packageManager
        val new = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: return false
        val old = pm.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES) ?: return false
        fun keys(p: PackageInfo) = p.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
        return new.packageName == app.packageName && new.longVersionCode > old.longVersionCode && keys(new).isNotEmpty() && keys(new) == keys(old)
    }

    private fun show(file: File) = app.startActivity(
        Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(app, "com.nuladev.speedtest.files", file), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/** "0.10.0" is newer than "0.9.2". */
fun newer(a: String, b: String): Boolean {
    val x = a.split('.').map { it.toIntOrNull() ?: 0 }
    val y = b.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 }).let { if (it != 0) return it > 0 }
    return false
}
