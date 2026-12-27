package com.nuladev.speedtest

import kotlin.math.min

// The Wi-Fi analysis without Android classes, so it can be tested on a PC.

// ---- Wi-Fi channels

/** A Wi-Fi network from a scan. [freq] is its main channel, [center] the middle of everything it uses (MHz). */
data class WifiNet(
    val name: String, val id: String, val level: Int, val freq: Int, val center: Int, val width: Int,
    val security: String, val mine: Boolean,
    /** 4, 5, 6 or 8 (= Wi-Fi 7) like in Android, 0 = not known */
    val standard: Int = 0,
    /** The one this phone is connected to; [mine] is also true for the same router's other bands */
    val here: Boolean = false,
) {
    val band get() = bandOf(freq)
    val channel get() = channelOf(freq)
}

/** 0 = 2.4 GHz, 1 = 5 GHz, 2 = 6 GHz */
fun bandOf(freq: Int) = if (freq < 3000) 0 else if (freq < 5925) 1 else 2
fun bandName(band: Int) = listOf("2.4 GHz", "5 GHz", "6 GHz")[band]
fun channelOf(freq: Int) = when {
    freq == 2484 -> 14
    freq < 3000 -> (freq - 2407) / 5
    freq < 5925 -> (freq - 5000) / 5
    else -> (freq - 5950) / 5
}
fun freqOf(band: Int, channel: Int) = when (band) { 0 -> if (channel == 14) 2484 else 2407 + 5 * channel; 1 -> 5000 + 5 * channel; else -> 5950 + 5 * channel }

/** How much the neighbors get in the way of a network at [center]: stronger and more overlap = more. */
fun crowd(nets: List<WifiNet>, center: Int, width: Int): Double = nets.filter { !it.mine }.sumOf { n ->
    val shared = min(center + width / 2, n.center + n.width / 2) - maxOf(center - width / 2, n.center - n.width / 2)
    if (shared <= 0) 0.0 else (n.level + 95).coerceAtLeast(0) * shared / min(width, n.width).toDouble()
}

/** The quietest channel to set in the router. 2.4 GHz: 1, 6 or 11. 5 GHz: the first channel of each 80 MHz block. */
fun quietest(nets: List<WifiNet>, band: Int): Pair<Int, Double>? = when (band) {
    0 -> listOf(1, 6, 11).map { it to crowd(nets, freqOf(0, it), 20) }
    1 -> listOf(36, 52, 100, 116).map { it to crowd(nets, freqOf(1, it) + 30, 80) }
    else -> null
}?.minByOrNull { it.second }

/** "Home_5G" and "Home" are the same router: the name without its band, in small letters. */
fun baseName(name: String): String {
    val small = name.trim().lowercase()
    return small.replace(BAND_IN_NAME, "").ifBlank { small }
}
private val BAND_IN_NAME = Regex("[ _.\\-]*\\(?(2[.,]4|2|5|6) ?g(hz)?\\)?$")

/** One entry per router: networks with the same name, on any band. Hidden ones stay on their own. */
fun routers(nets: List<WifiNet>): List<List<WifiNet>> = nets.groupBy { baseName(it.name).ifEmpty { it.id } }.values.toList()

/** The first channel of the 80 MHz block a 5 GHz [channel] is in */
fun blockOf(channel: Int) = listOf(165, 149, 132, 116, 100, 52, 36).firstOrNull { channel >= it } ?: 36

/** How crowded it is where [me] is now. Wide networks count by the block of their main channel, so they compare fairly with [quietest]. */
fun crowdOf(nets: List<WifiNet>, me: WifiNet) = when {
    me.band == 0 -> crowd(nets, me.freq, 20)
    me.band == 1 && me.width >= 80 -> crowd(nets, freqOf(1, blockOf(me.channel)) + 30, 80)
    else -> crowd(nets, me.center, me.width)
}

/** Only a change that is clearly worth it */
fun worth(now: Double, best: Double) = now > 20 && best < now * 0.6
/** 0 free, 1 some neighbors, 2 crowded */
fun crowdLevel(c: Double) = if (c < 20) 0 else if (c < 60) 1 else 2

/** One channel (or 5 GHz block) in the comparison. */
class Spot(val name: String, val crowd: Double, val mine: Boolean, val best: Boolean)

fun spots(nets: List<WifiNet>, band: Int, me: WifiNet?): List<Spot> {
    val best = quietest(nets, band) ?: return emptyList()
    val now = me?.let { crowdOf(nets, it) } ?: 0.0
    val move = me == null || worth(now, best.second)
    val mineAt = me?.let { if (band == 0) it.channel else blockOf(it.channel) }
    val all = (if (band == 0) listOf(1, 6, 11) else listOf(36, 52, 100, 116)) + listOfNotNull(mineAt)
    return all.distinct().sorted().map { c ->
        val mine = c == mineAt
        Spot(
            if (band == 0) "$c" else if (c == 165) "165" else "$c–${c + 12}",
            if (mine) now else if (band == 0) crowd(nets, freqOf(0, c), 20) else crowd(nets, freqOf(1, c) + 30, 80), mine, c == best.first && (move || mine),
        )
    }
}

enum class Fix { WEAK, BAND_UP, BAND_DOWN, BAND_OK, CHANNEL, CHANNEL_OK, OPEN, OLD, SAFE, WIDE, NARROW, WIDTH_OK }
/** Something to improve ([level] 1 or 2) or that is fine (0). [net] is the better network, [number] a channel or a width, [count] how many networks share the channel. */
data class Hint(val fix: Fix, val level: Int, val net: WifiNet? = null, val number: Int = 0, val count: Int = 0)

/** What could be better about the network [me], the most important first. [rssi] is its signal right now. */
fun hints(nets: List<WifiNet>, me: WifiNet, rssi: Int): List<Hint> {
    val l = ArrayList<Hint>()
    val own = nets.filter { it.mine && it.id != me.id }
    if (rssi <= -76) l += Hint(Fix.WEAK, 2)
    val faster = own.filter { it.band > 0 && it.level >= -70 }.maxByOrNull { it.level }
    val farther = own.filter { it.band == 0 && it.level >= rssi + 10 }.maxByOrNull { it.level }
    if (me.band == 0) { if (faster != null) l += Hint(Fix.BAND_UP, 1, faster) }
    else l += if (rssi < -78 && farther != null) Hint(Fix.BAND_DOWN, 1, farther) else Hint(Fix.BAND_OK, 0)
    val sharing = nets.count { !it.mine && crowd(listOf(it), me.center, me.width) > 0 }
    val now = crowdOf(nets, me)
    val best = quietest(nets, me.band)
    if (best != null) l += if (worth(now, best.second)) Hint(Fix.CHANNEL, 1, number = best.first, count = sharing) else Hint(Fix.CHANNEL_OK, 0, count = sharing)
    l += when (me.security) { "" -> Hint(Fix.OPEN, 2); "WEP", "WPA" -> Hint(Fix.OLD, 2); else -> Hint(Fix.SAFE, 0) }
    l += when {
        me.band == 0 && me.width >= 40 && sharing >= 3 -> Hint(Fix.WIDE, 1, number = 20)
        me.band == 1 && me.width >= 160 && crowd(nets, me.center, me.width) > 40 -> Hint(Fix.WIDE, 1, number = 80)
        me.band == 1 && me.width == 20 && (best?.second ?: 99.0) < 40 -> Hint(Fix.NARROW, 1, number = 80)
        else -> Hint(Fix.WIDTH_OK, 0, number = me.width)
    }
    return l.sortedByDescending { it.level }
}

/** 0 strong, 1 fair, 2 weak */
fun signalLevel(rssi: Int) = if (rssi <= -120) 1 else if (rssi >= -65) 0 else if (rssi >= -75) 1 else 2

// ---- best time of day

/** Usual speed in 8 parts of the day (0-3, 3-6 ... 21-24). [hours] pairs each test's hour with its speed; 0 = no tests. */
fun byTime(hours: List<Pair<Int, Double>>): List<Double> =
    (0 until 8).map { b -> Engine.median(hours.filter { it.first / 3 == b }.map { it.second }) }
