package com.nuladev.speedtest

import android.content.SharedPreferences
import android.net.TrafficStats
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.YearMonth

/** What the tests used in one month, in bytes. [month] is like "2026-12". */
data class MonthUse(val month: String, val mobile: Long = 0, val wifi: Long = 0, val mobileTests: Int = 0, val wifiTests: Int = 0) {
    fun plus(onMobile: Boolean, bytes: Long) =
        if (onMobile) copy(mobile = mobile + bytes, mobileTests = mobileTests + 1) else copy(wifi = wifi + bytes, wifiTests = wifiTests + 1)
    fun text() = "$month,$mobile,$wifi,$mobileTests,$wifiTests"
}

fun readMonths(text: String): List<MonthUse> = text.split(';').mapNotNull { m ->
    val x = m.split(',')
    runCatching { MonthUse(x[0], x[1].toLong(), x[2].toLong(), x[3].toInt(), x[4].toInt()) }.getOrNull()
}

/** Adds to the month [now], newest first; a year is kept. */
fun addUse(all: List<MonthUse>, now: String, onMobile: Boolean, bytes: Long): List<MonthUse> =
    (listOf((all.firstOrNull { it.month == now } ?: MonthUse(now)).plus(onMobile, bytes)) + all.filter { it.month != now }).sortedByDescending { it.month }.take(12)

/** Counts all data of every test, also stopped and failed ones, the way Android counts it for this app. Main thread only. */
object Usage {
    private lateinit var prefs: SharedPreferences
    private val main = Handler(Looper.getMainLooper())
    var months by mutableStateOf<List<MonthUse>>(emptyList()); private set
    val now get() = YearMonth.now().toString().let { m -> months.firstOrNull { it.month == m } ?: MonthUse(m) }

    /** The count when the running test began, or -1 */
    private var from = -1L
    private var open = false
    private var onMobile = false
    private var id = 0
    private val closer = Runnable { close(id) }

    fun start(p: SharedPreferences) { prefs = p; months = readMonths(p.getString("usage", null).orEmpty()) }

    private fun total(): Long {
        val down = TrafficStats.getUidRxBytes(Process.myUid())
        val up = TrafficStats.getUidTxBytes(Process.myUid())
        return if (down < 0 || up < 0) -1 else down + up
    }

    /** A test starts. Give the returned number to [end] or [close], so a late answer from an old test changes nothing. */
    fun begin(net: Net): Int {
        close(id)
        from = total()
        onMobile = net == Net.MOBILE
        open = true
        return ++id
    }

    /** Android's count can be a second old, so it is read a little later. */
    fun end(test: Int, bytes: Long = 0) { if (test == id && open) { known = bytes; main.postDelayed(closer, 1300) } }
    /** The test's own count, for phones that don't tell theirs */
    private var known = 0L

    fun close(test: Int, bytes: Long = known) {
        if (test != id || !open) return
        main.removeCallbacks(closer)
        open = false
        known = 0
        val t = total()
        val used = if (from < 0 || t < from) bytes else t - from
        months = addUse(months, YearMonth.now().toString(), onMobile, used)
        prefs.edit().putString("usage", months.joinToString(";") { it.text() }).apply()
    }
}
