package com.nuladev.speedtest

import kotlin.math.abs

/**
 * Tells when a speed has settled, so a fast test can end early and use less data (no Android classes here).
 * A speed that still rises or jumps runs the whole time. So does a slow line: it uses little data anyway.
 * [most] = this many bytes end it in any case; the result is then the best that could be measured.
 * [skip] = the first seconds don't show the real speed, [base] = from when the result counts, [full] = length of the whole part.
 */
class Settled(private val skip: Double, private val base: Double, private val full: Double, private val most: Long = Long.MAX_VALUE) {
    private val times = ArrayList<Double>().apply { add(0.0) }
    private val sums = ArrayList<Long>().apply { add(0L) }

    /** Megabits moved up to the time [t] */
    private fun at(t: Double): Double {
        var i = times.binarySearch(t)
        if (i >= 0) return sums[i] * 8 / 1e6
        i = -i - 1
        if (i >= times.size) return sums.last() * 8 / 1e6
        val part = (t - times[i - 1]) / (times[i] - times[i - 1])
        return (sums[i - 1] + (sums[i] - sums[i - 1]) * part) * 8 / 1e6
    }
    private fun speed(a: Double, b: Double) = (at(b) - at(a)) / (b - a)

    /** A new measurement: [bytes] in all after [t] seconds. Gives the result in Mbps once it is certain enough, until then null. */
    fun add(t: Double, bytes: Long): Double? {
        if (t <= times.last()) return null
        times += t
        sums += bytes
        if (bytes >= most && t >= 0.5) return speed(if (t >= skip + 1) skip else t / 2, t)
        if (t < skip + 2.5 || t >= full || bytes < ENOUGH) return null
        val all = speed(skip, t)
        // The average has stopped moving, and the second half is like the first
        val calm = abs(all / speed(skip, t - 1) - 1) <= 0.02
        val middle = (skip + t) / 2
        if (!calm || abs(speed(middle, t) / speed(skip, middle) - 1) > 0.05) return null
        // What the whole part would have shown, so old and new results can be compared
        return (at(t) - at(base) + all * (full - t)) / (full - base)
    }

    private companion object { const val ENOUGH = 30_000_000L }
}
