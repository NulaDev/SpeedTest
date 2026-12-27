package com.nuladev.speedtest

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class Net { WIFI, MOBILE, OTHER, NONE }
enum class Stage { IDLE, PING, DOWN, UP, DONE, FAILED }
enum class Tab { TEST, WIFI, HISTORY, SETTINGS }

/** Speeds in Mbps, times in ms. */
data class Result(
    val time: Long, val net: Net, val down: Double, val up: Double, val ping: Double,
    val jitter: Double, val busyPing: Double, val bytes: Long, val city: String,
    /** How it was connected: "5 GHz", "LTE", "5G"... Empty in results from 0.1.0. */
    val link: String = "",
    /** An automatic test: download only, so [up] is 0 */
    val auto: Boolean = false,
) {
    /** 0 = fast, 1 = okay, 2 = slow */
    val level get() = if (down >= 100 && ping < 50) 0 else if (down >= 20) 1 else 2
    /** 0 = smooth, 1 = may stutter, 2 = will lag */
    val busyLevel get() = if (busyPing < 80) 0 else if (busyPing < 200) 1 else 2
}

/** The whole app's state: one test at a time, saved results and settings. Used from the main thread. */
object App {
    private lateinit var prefs: SharedPreferences
    private lateinit var file: File
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var engine: Engine? = null
    /** The test that is running now; late answers from an old one are ignored */
    @Volatile private var current: Any? = null

    private var tabS by mutableStateOf(Tab.TEST)
    /** The finished test was already seen before another tab was opened */
    private var seen = false
    var tab: Tab get() = tabS
        set(v) {
            if (tabS == Tab.TEST && v != Tab.TEST) seen = stage == Stage.DONE || stage == Stage.FAILED
            // Coming back to Test, or tapping Test again on a result, shows Start
            if (v == Tab.TEST && (tabS == Tab.TEST || seen)) backToStart()
            tabS = v
        }
    /** False while the app is in the background, so nothing keeps scanning */
    var visible by mutableStateOf(true)
    var net by mutableStateOf(Net.NONE); private set
    var stage by mutableStateOf(Stage.IDLE); private set
    var why by mutableStateOf(Engine.Why.SERVER); private set
    var result by mutableStateOf<Result?>(null); private set
    var livePing by mutableDoubleStateOf(0.0); private set
    var liveDown by mutableDoubleStateOf(0.0); private set
    var liveUp by mutableDoubleStateOf(0.0); private set
    /** Every measured moment of the current test, for the live graph */
    private var stageAt = 0L
    var history by mutableStateOf<List<Result>>(emptyList()); private set

    // Settings
    private var langS by mutableIntStateOf(0)
    private var themeS by mutableIntStateOf(0)
    private var unitS by mutableIntStateOf(0)
    private var faceS by mutableStateOf(FaceStyle.LIQUID)
    private var kindS by mutableIntStateOf(0)
    private var serverS by mutableStateOf("")
    private var motionS by mutableIntStateOf(2)
    private var warnS by mutableStateOf(true)
    private var keepS by mutableStateOf(true)
    private var agreedS by mutableStateOf(false)
    /** 0 = English, 1 = Serbian */
    var lang: Int get() = langS; set(v) { langS = v; prefs.edit().putInt("lang", v).apply() }
    /** 0 = system, 1 = light, 2 = dark */
    var theme: Int get() = themeS; set(v) { themeS = v; prefs.edit().putInt("theme", v).apply() }
    /** 0 = Mbps, 1 = MB/s */
    private var paletteS by mutableStateOf("")
    /** The chosen color theme, null = colors from the wallpaper */
    var palette: Palette? get() = PALETTES.firstOrNull { it.id == paletteS }; set(v) { paletteS = v?.id.orEmpty(); prefs.edit().putString("palette", paletteS).apply() }
    private var blackS by mutableStateOf(false)
    /** The dark theme with a pure black background */
    var black: Boolean get() = blackS; set(v) { blackS = v; prefs.edit().putBoolean("black", v).apply() }
    var unit: Int get() = unitS; set(v) { unitS = v; prefs.edit().putInt("unit", v).apply() }
    /** How a running test looks */
    var face: FaceStyle get() = faceS; set(v) { faceS = v; prefs.edit().putString("look", v.name).apply() }
    /** What Start does: 0 = full test, 1 = quick (download only) */
    var kind: Int get() = kindS; set(v) {
        if (running) return
        if (v != kindS) backToStart()
        kindS = v
        prefs.edit().putInt("kind", v).apply()
    }
    /** The chosen test server, null = the closest one from M-Lab */
    var server: LibreServer? get() = LIBRE.firstOrNull { it.id == serverS }; set(v) {
        if (running) return
        backToStart()
        serverS = v?.id.orEmpty()
        prefs.edit().putString("server", serverS).apply()
    }
    /** The running or last test is download only */
    var quick by mutableStateOf(false); private set
    val anim: Boolean get() = motionS > 0
    /** How lively the app moves: 0 not at all, 1 calm, 2 bouncy, 3 wild */
    var motion: Int get() = motionS; set(v) { motionS = v; prefs.edit().putInt("motion", v).apply() }
    private var limitS by mutableIntStateOf(LIMITS.size - 1)
    /** Which of [LIMITS] holds for a test on mobile data */
    var limit: Int get() = limitS; set(v) { limitS = v; prefs.edit().putInt("limit", v).apply() }
    var warn: Boolean get() = warnS; set(v) { warnS = v; prefs.edit().putBoolean("warn", v).apply() }
    var keep: Boolean get() = keepS; set(v) { keepS = v; prefs.edit().putBoolean("keep", v).apply() }
    var agreed: Boolean get() = agreedS; set(v) { agreedS = v; prefs.edit().putBoolean("agreed", v).apply() }

    // ---- who provides the internet

    var provider by mutableStateOf(""); private set
    private var askedProvider = false
    /** Once per Wi-Fi connection */
    fun lookUpProvider() {
        if (askedProvider || net != Net.WIFI || !agreed) return
        askedProvider = true
        thread(name = "provider") {
            val name = findProvider()
            main.post { if (name == null) askedProvider = false else if (net == Net.WIFI) { provider = name; prefs.edit().putString("provider", name).apply() } }
        }
    }

    // ---- marks, failed tests, automatic tests

    var marks by mutableStateOf<List<Mark>>(emptyList()); private set
    private fun saveMarks(l: List<Mark>) { marks = l; prefs.edit().putString("marks", l.joinToString(";") { "${it.time},${it.what}" }).apply() }
    fun mark(what: Int) = saveMarks(marks + Mark(System.currentTimeMillis(), what))
    fun unmark(m: Mark) = saveMarks(marks - m)

    /** Times of tests that got no answer, for the report */
    var fails by mutableStateOf<List<Long>>(emptyList()); private set
    fun failed(w: Engine.Why) {
        if (w != Engine.Why.OFFLINE && w != Engine.Why.SERVER) return
        fails = (fails + System.currentTimeMillis()).takeLast(300)
        prefs.edit().putString("fails", fails.joinToString(",")).apply()
    }

    private var autoS by mutableIntStateOf(0)
    /** Automatic tests a day: 0, 1 or 2 */
    var auto: Int get() = autoS; set(v) { autoS = v; prefs.edit().putInt("auto", v).apply(); AutoTest.plan(app, v) }

    fun add(r: Result) { history = (listOf(r) + history).take(1000); save() }

    val running get() = stage == Stage.PING || stage == Stage.DOWN || stage == Stage.UP

    fun start(context: Context) {
        if (::prefs.isInitialized) return
        val c = context.applicationContext
        app = c
        prefs = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
        file = File(c.filesDir, "results.json")
        val old = disk.submit<List<Result>> { load() }
        langS = prefs.getInt("lang", if (Locale.getDefault().language in listOf("sr", "bs", "hr")) 1 else 0)
        themeS = prefs.getInt("theme", 0)
        themePick = themeS
        paletteS = prefs.getString("palette", null).orEmpty()
        blackS = prefs.getBoolean("black", false)
        unitS = prefs.getInt("unit", 0)
        // Until 0.15 there were other looks, saved as a number under "face"; only Liquid stayed, so everyone starts with it
        faceS = FaceStyle.entries.firstOrNull { it.name == prefs.getString("look", null) } ?: FaceStyle.LIQUID
        // 2 was Stability until 0.11
        kindS = prefs.getInt("kind", 0).takeIf { it in 0..1 } ?: 0
        serverS = prefs.getString("server", null).orEmpty()
        // Until 0.14 there was only on and off
        motionS = prefs.getInt("motion", if (prefs.getBoolean("anim", true)) 2 else 0).coerceIn(0, 3)
        limitS = prefs.getInt("limit", LIMITS.size - 1).coerceIn(0, LIMITS.size - 1)
        warnS = prefs.getBoolean("warn", true)
        keepS = prefs.getBoolean("keep", true)
        agreedS = prefs.getBoolean("agreed", false)
        provider = prefs.getString("provider", null).orEmpty()
        marks = prefs.getString("marks", null).orEmpty().split(';').mapNotNull { m -> m.split(',').let { x -> runCatching { Mark(x[0].toLong(), x[1].toInt()) }.getOrNull() } }
        fails = prefs.getString("fails", null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }
        autoS = prefs.getInt("auto", 0)
        AutoTest.keepPlanned(c, autoS)
        Radio.start(c)
        Updater.start(c, prefs)
        Usage.start(prefs)
        // Left over from tools that are gone
        if (prefs.contains("known") || prefs.contains("rooms")) prefs.edit().remove("known").remove("rooms").apply()
        // A normal History is ready by now, so nothing appears late. A very long one comes a moment after the first screen.
        val ready = runCatching { old.get(40, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull()
        if (ready != null) loaded(ready) else disk.execute { val l = old.get(); main.post { loaded(l) } }

        val cm = c.getSystemService(ConnectivityManager::class.java)
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val n = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Net.WIFI
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Net.MOBILE
                    else -> Net.OTHER
                }
                main.post { if (n != net) { net = n; askedProvider = false } }
            }
            override fun onLost(network: Network) { main.post { net = Net.NONE } }
        })
    }

    /** The test runs by the clock: about 2 s to find a server and ping, then at most 10 s down and 10 s up. A part ends early once its speed has settled. */
    private fun stepLeft(ms: Float) = (1 - (SystemClock.elapsedRealtime() - stageAt) / ms).coerceIn(0.01f, 1f)

    fun secondsLeft(): Int = ceil(
        when (stage) {
            Stage.PING -> PING_MS * stepLeft(PING_MS) + if (quick) QUICK_MS else 2 * PART_MS
            Stage.DOWN -> if (quick) QUICK_MS * stepLeft(QUICK_MS) else PART_MS * stepLeft(PART_MS) + PART_MS
            Stage.UP -> PART_MS * stepLeft(PART_MS)
            else -> 0f
        } / 1000,
    ).toInt()

    private fun enter(s: Stage) {
        if (s == stage) return
        stageAt = SystemClock.elapsedRealtime()
        stage = s
    }

    fun runTest() {
        if (running) return
        AutoTest.giveWay()
        if (net == Net.NONE) { why = Engine.Why.OFFLINE; stage = Stage.FAILED; return }
        val on = net
        val short = kind == 1
        quick = short
        val token = Any()
        current = token
        val link = Radio.link(on)
        val most = if (on == Net.MOBILE) LIMITS[limit] * 1_000_000L else 0L
        livePing = 0.0; liveDown = 0.0; liveUp = 0.0
        result = null
        enter(Stage.PING)
        // Everything from the test comes back on the main thread, and only if it is still the current test
        fun ui(block: () -> Unit) = main.post { if (current === token) block() }
        // Made here, not in the thread: a tap on stop right away must find it
        val e = Engine(other = server)
        engine = e
        val count = Usage.begin(on)
        thread(name = "speed-test") {
            var used = 0L
            try {
                val o = e.run(short, most) { phase, v, _ ->
                    ui {
                        when (phase) {
                            Engine.Phase.PING -> { enter(Stage.PING); livePing = v }
                            Engine.Phase.DOWN -> { enter(Stage.DOWN); liveDown = v }
                            Engine.Phase.UP -> { enter(Stage.UP); liveUp = v }
                        }
                    }
                }
                used = o.bytes
                ui {
                    val r = Result(System.currentTimeMillis(), on, o.down, o.up, o.ping, o.jitter, o.busyPing, o.bytes, o.city, link)
                    livePing = r.ping; liveDown = r.down; liveUp = r.up
                    result = r
                    stage = Stage.DONE
                    finishedAt = SystemClock.elapsedRealtime()
                    engine = null
                    current = null
                    if (keep) add(r)
                }
            } catch (_: Engine.Stopped) {
            } catch (x: Throwable) {
                ui {
                    why = (x as? Engine.Failed)?.why ?: Engine.Why.SERVER
                    stage = Stage.FAILED
                    finishedAt = SystemClock.elapsedRealtime()
                    engine = null
                    current = null
                    // The report is about the Wi-Fi's provider
                    if (on == Net.WIFI) failed(why)
                }
            } finally {
                val bytes = used
                main.post { Usage.end(count, bytes) }
            }
        }
    }

    private var finishedAt = 0L
    /** Puts the finished test away, so Start shows again. The result stays under Last test and in History. */
    fun backToStart() {
        if (stage != Stage.DONE && stage != Stage.FAILED) return
        stage = Stage.IDLE
        result = null
    }
    /** After coming back to the app: a result older than 2 minutes is put away. */
    fun returned() { if (SystemClock.elapsedRealtime() - finishedAt > 120_000) backToStart() }

    // ---- changing how the app looks

    /** A change of theme that waits for a picture of the old screen, see [Dissolve] */
    var lookChange by mutableStateOf<(() -> Unit)?>(null)
    /** What the Theme switch shows. The colors follow a moment later, so its slide can be seen. */
    var themePick by mutableIntStateOf(0); private set
    private val applyTheme = Runnable { val t = themePick; if (t != theme) changeLook { theme = t } }
    fun pickTheme(v: Int) {
        themePick = v
        main.removeCallbacks(applyTheme)
        if (anim) main.postDelayed(applyTheme, 300) else applyTheme.run()
    }

    fun changeLook(change: () -> Unit) {
        val before = lookChange
        // Two quick taps: both changes count, in their order
        if (anim) lookChange = if (before == null) change else { { before(); change() } } else change()
    }

    /** Shows the question before a test on mobile data */
    var ask by mutableStateOf(false)
    /** The big button above the menu */
    fun go() {
        // A tap meant for Stop, just as the test ended, must not start a new one
        if (!running && finishedAt > 0 && SystemClock.elapsedRealtime() - finishedAt < 700) return
        when {
            running -> stopTest()
            net == Net.MOBILE && warn -> ask = true
            else -> runTest()
        }
    }

    fun stopTest() {
        current = null
        engine?.stop()
        engine = null
        if (running) stage = Stage.IDLE
    }

    fun delete(r: Result) {
        history = history - r
        save()
    }

    /** The middle of earlier results on the same kind of network and with the same server, once there are at least 3. */
    fun usual(r: Result): Double? = history.filter { it.net == r.net && it.city == r.city && it.time < r.time }.take(30).map { it.down }
        .takeIf { it.size >= 3 }?.let { Engine.median(it) }

    /** One after another and not on the main thread: writing hundreds of results made the end of a test stutter */
    private val disk = java.util.concurrent.Executors.newSingleThreadExecutor()
    /** False until the old results are read; saving before that would lose them */
    private var isLoaded = false
    private fun loaded(l: List<Result>) {
        val early = history
        history = (early + l).take(1000)
        isLoaded = true
        if (early.isNotEmpty()) save()
    }

    private fun save() {
        if (!isLoaded) return
        val all = history
        disk.execute {
            // Write next to it, then swap, so a crash can't leave half a file
            runCatching {
                val a = JSONArray()
                all.forEach {
                    a.put(
                        JSONObject().put("t", it.time).put("n", it.net.name).put("d", it.down).put("u", it.up).put("p", it.ping)
                            .put("j", it.jitter).put("b", it.busyPing).put("s", it.bytes).put("c", it.city).put("l", it.link).put("a", it.auto),
                    )
                }
                val tmp = File(file.path + ".tmp")
                tmp.writeText(a.toString())
                tmp.renameTo(file)
            }
        }
    }

    private fun load(): List<Result> = runCatching {
        val a = JSONArray(file.readText())
        // One unreadable result must not lose all the others
        (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                Result(
                    o.getLong("t"), Net.valueOf(o.getString("n")), o.getDouble("d"), o.getDouble("u"), o.getDouble("p"),
                    o.getDouble("j"), o.getDouble("b"), o.getLong("s"), o.optString("c"), o.optString("l"), o.optBoolean("a"),
                )
            }.getOrNull()
        }
    }.getOrDefault(emptyList())
}

/** Most megabytes one test may use on mobile data; 0 = no limit */
val LIMITS = listOf(100, 200, 500, 0)

private const val PING_MS = 2000f
private const val PART_MS = 10_400f
private const val QUICK_MS = 6_200f

// ---- texts and numbers

/** Every text in the app, in both languages side by side. Serbian uses "vi". */
fun tr(en: String, sr: String): String = if (App.lang == 1) sr else en

val unitName get() = if (App.unit == 1) "MB/s" else "Mbps"

// Kept, because a running test asks for a number on every frame. Main thread only, like everything that shows numbers.
private val formats = listOf(false, true).map { sr ->
    val symbols = DecimalFormatSymbols(Locale.US).apply { if (sr) { decimalSeparator = ','; groupingSeparator = '.' } }
    DecimalFormat("0.0", symbols) to DecimalFormat("#,##0", symbols)
}

/** A speed in the chosen unit: one decimal under 10, none above. */
fun speed(mbps: Double): String {
    val v = if (App.unit == 1) mbps / 8 else mbps
    val (small, big) = formats[if (App.lang == 1) 1 else 0]
    return (if (v < 9.95) small else big).format(v)
}

fun ms(v: Double): String = "${if (v in 0.01..1.0) 1 else v.roundToInt()} ms"
/** "2.1 GB" or "820 MB" */
fun dataText(b: Long): String = if (b >= 999_500_000) String.format(Locale.US, "%.1f GB", b / 1e9) else megabytes(b)
/** "2026-12" becomes "December 2026" */
fun monthText(m: String): String {
    val names = tr("January February March April May June July August September October November December", "Januar Februar Mart April Maj Jun Jul Avgust Septembar Oktobar Novembar Decembar").split(' ')
    return names.getOrElse((m.substringAfter('-').toIntOrNull() ?: 1) - 1) { "" } + " " + m.substringBefore('-')
}
fun megabytes(b: Long): String = "${(b / 1e6).roundToInt()} MB"

fun netName(n: Net) = when (n) {
    Net.WIFI -> "Wi-Fi"
    Net.MOBILE -> tr("Mobile data", "Mobilni internet")
    Net.OTHER -> tr("Other network", "Druga mreža")
    Net.NONE -> tr("No internet", "Nema interneta")
}

/** "Wi-Fi 5 GHz", "LTE", "5G", or just the kind of network when more isn't known */
fun connection(n: Net, link: String) = when {
    link.isEmpty() -> netName(n)
    n == Net.WIFI -> "Wi-Fi $link"
    else -> link
}

/** A result's server for people: "Beograd, SOX" or "M-Lab, Sofia". A server no longer in the list keeps its name in old results. */
fun serverText(city: String): String = LIBRE.firstOrNull { it.id == city }?.let { tr(it.city, it.cityLocal) + ", " + it.owner } ?: if ('(' in city) city.replace(" (", ", ").removeSuffix(")") else "M-Lab, $city"

fun verdict(level: Int) = when (level) {
    0 -> tr("Fast. Everything will run smoothly.", "Brzo. Sve će raditi glatko.")
    1 -> tr("Good enough for most things.", "Dovoljno dobro za većinu stvari.")
    else -> tr("Slow. Expect some waiting.", "Sporo. Biće čekanja.")
}

/** Days ago by the calendar: 0 = today, 1 = yesterday. */
fun daysAgo(time: Long): Int {
    fun day(t: Long) = Calendar.getInstance().apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    return ((day(System.currentTimeMillis()) - day(time)) / 86_400_000.0).roundToInt()
}

private val clockFormat = SimpleDateFormat("HH:mm", Locale.US)
private val dateFormat = SimpleDateFormat("d. M. yyyy.", Locale.US)
private fun SimpleDateFormat.here(time: Long): String { timeZone = java.util.TimeZone.getDefault(); return format(Date(time)) }
fun clock(time: Long): String = clockFormat.here(time)
fun date(time: Long): String = dateFormat.here(time)
fun whenText(time: Long): String = when (daysAgo(time)) {
    0 -> tr("today", "danas") + " " + clock(time)
    1 -> tr("yesterday", "juče") + " " + clock(time)
    else -> date(time) + " " + clock(time)
}
