package com.nuladev.speedtest

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// The seven ways to show a running test. Only shapes here (no Android), so they can be drawn on a PC too.
// In all of them the left side is the download and the right side the upload, and more of it means faster.

/** The names are saved in the settings, so they must stay as they are. */
enum class FaceStyle { LIQUID, EQUALIZER, SPACE, BUBBLES, FLOWER, DOTS, WAVES }

/**
 * What a face shows. [down] and [up] are the speeds on the scale of [scalePart]: download fills the left side, upload the right.
 * [phase] moves everything: it runs from 0 to 6 pi and starts again, so only whole turns of it are used and nothing jumps.
 * [wave] is how much moves, 1 during a test and 0 at rest. [turn] goes from 0 to 1 when the upload takes over; the busy side moves more.
 */
class FaceData(
    val down: Float, val up: Float, val label: String, val value: String, val unit: String,
    val phase: Float, val wave: Float, val turn: Float, val downName: String, val upName: String,
    /** The big number is the upload */
    val isUp: Boolean = false,
    /** No test yet: a quiet 0 without a name */
    val idle: Boolean = false,
    /** Download only: both sides are one part */
    val quick: Boolean = false,
    /** The finished speeds. Once [upDone] is set, both are shown with the same size. */
    val downDone: String = "",
    val upDone: String = "",
    /** How visible the words are, while they change */
    val fade: Float = 1f,
)

/** Shapes are in the download color, or the upload color while [up] is on. Text is in the text color, or with [tint] like the shapes; [hero] = text on top of the accent. A [plain] circle has the text color. Points are x, y, x, y... */
interface Pen {
    var up: Boolean
    fun line(points: FloatArray, width: Float, alpha: Float = 1f)
    fun fill(points: FloatArray, alpha: Float = 1f)
    fun circle(x: Float, y: Float, r: Float, alpha: Float = 1f, plain: Boolean = false)
    fun text(s: String, x: Float, y: Float, size: Float, bold: Boolean, alpha: Float = 1f, hero: Boolean = false, tint: Boolean = false)
    fun clip(points: FloatArray, draw: () -> Unit)
}

/** 1 Mbps is a tenth of the scale, 100 two thirds and 1000 all of it. */
fun scalePart(mbps: Double) = (log10(1 + mbps) / 3).coerceIn(0.0, 1.0).toFloat()

/** How visible the empty part is */
private const val LOW = 0.13f
private val chance = java.util.Random(11).let { r -> FloatArray(400) { r.nextFloat() } }
/** Always the same "random" number for the same [i] */
private fun any(i: Int) = chance[i % 400]
private const val TURN = (2 * PI).toFloat()

/** [n] points as x, y, x, y...; plain numbers, because this runs on every screen frame */
private inline fun points(n: Int, x: (Int) -> Float, y: (Int) -> Float): FloatArray {
    val l = FloatArray(2 * n)
    for (i in 0 until n) { l[2 * i] = x(i); l[2 * i + 1] = y(i) }
    return l
}

/** An arc as points; angles are parts of a full turn, 0 = top. */
private fun arc(cx: Float, cy: Float, r: Float, from: Float, to: Float, wave: Float = 0f, phase: Float = 0f): FloatArray {
    val n = (220 * (to - from)).roundToInt().coerceAtLeast(2)
    fun angle(i: Int) = (from + (to - from) * i / n) * TURN
    fun far(a: Float) = r + wave * sin(18 * a + phase)
    return points(n + 1, { val a = angle(it); cx + far(a) * sin(a) }, { val a = angle(it); cy - far(a) * cos(a) })
}

/** Draws in the upload color */
private inline fun Pen.upload(draw: () -> Unit) { up = true; draw(); up = false }

/** Smaller when a long number wouldn't fit in [room] */
private fun fit(s: String, size: Float, room: Float) = min(size, room / (0.6f * s.length.coerceAtLeast(1)))

fun drawFace(pen: Pen, style: FaceStyle, f: FaceData, w: Float, h: Float) {
    val cx = w / 2
    val cy = h / 2
    val u = min(w, h) / 160f
    val both = f.upDone.isNotEmpty()
    fun say(s: String, x: Float, y: Float, size: Float, bold: Boolean, alpha: Float = 1f, hero: Boolean = false, tint: Boolean = false) =
        pen.text(s, x, y, size, bold, alpha * f.fade, hero, tint)
    fun value(y: Float, size: Float, hero: Boolean = false) = say(f.value, cx, y, size, true, if (f.idle) 0.5f else 1f, hero)
    fun unit(y: Float, size: Float, alpha: Float = 1f, hero: Boolean = false) = say(f.unit, cx, y, size, false, if (f.idle) 0.5f else alpha, hero)
    /** What the big number is */
    fun label(y: Float, size: Float, hero: Boolean = false) {
        if (f.idle) return
        pen.up = f.isUp
        say(f.label, cx, y, size, false, hero = hero, tint = true)
        pen.up = false
    }
    /** Both results next to each other, [off] from the middle */
    fun columns(off: Float, y1: Float, small: Float, y2: Float, size: Float, y3: Float, hero: Boolean = false) {
        val down = f.downDone.ifEmpty { f.value }
        val up = if (f.isUp) f.value else f.upDone.ifEmpty { "–" }
        val s = min(fit(down, size, off * 1.8f), fit(up, size, off * 1.8f))
        say(f.downName, cx - off, y1, small, false, hero = hero, tint = true)
        pen.upload { say(f.upName, cx + off, y1, small, false, hero = hero, tint = true) }
        say(down, cx - off, y2, s, true, hero = hero)
        say(up, cx + off, y2, s, true, hero = hero)
        say(f.unit, cx - off, y3, small * 0.9f, false, 0.75f, hero)
        say(f.unit, cx + off, y3, small * 0.9f, false, 0.75f, hero)
    }
    fun words(hero: Boolean = false) {
        label(cy - 23 * u, 9.5f * u, hero)
        value(cy + 12 * u, 35 * u, hero)
        unit(cy + 27 * u, 9.5f * u, hero = hero)
    }
    // Each side has its own number, also while it is measured
    val split = both || !f.quick && !f.idle && (f.label == f.downName || f.label == f.upName)
    if (style != FaceStyle.LIQUID) {
        // Drawn as 240 wide and 252 high: the picture on top, the words under it
        val k = min(w / 240, h / 252)
        val top = (h - 252 * k) / 2
        for (right in listOf(false, true)) {
            pen.up = right && !f.quick
            side(pen, style, f, right, cx, top, k)
        }
        pen.up = false
        val middle = when (style) { FaceStyle.SPACE -> 7f; FaceStyle.FLOWER -> 11 * (1 + 0.06f * f.wave * sin(f.phase)); FaceStyle.WAVES -> 10f; else -> 0f }
        if (middle > 0) pen.circle(cx, top + 88 * k, middle * k, plain = true)
        if (split) columns(58 * k, top + 198 * k, 13 * k, top + 229 * k, 31 * k, top + 246 * k)
        else {
            label(top + 198 * k, 13 * k)
            value(top + 229 * k, 34 * k)
            unit(top + 246 * k, 12 * k, 0.75f)
        }
        return
    }
    val r = 72 * u
    val round = arc(cx, cy, r, 0f, 1f)
    fun write(hero: Boolean) = if (split) columns(33 * u, cy - 19 * u, 9 * u, cy + 9 * u, 28 * u, cy + 23 * u, hero) else words(hero)
    // Two halves of a round glass, each filled as high as its speed
    fun box(l: Float, right: Float, top: Float = cy - r) = floatArrayOf(l, top, right, top, right, cy + r, l, cy + r)
    // The halves split only when each has its own number, so nothing cuts through the 0 or the ping; a whole pixel, so no thin line is left where the halves meet
    val mid = if (!split) cx.roundToInt().toFloat() else cx
    val gap = if (!split) 0f else 1.2f * u
    val left = box(cx - r, if (f.quick) cx + r else mid - gap)
    val right = box(mid + gap, cx + r)
    pen.clip(left) { pen.fill(round, 0.12f) }
    if (!f.quick) pen.clip(right) { pen.upload { pen.fill(round, 0.12f) } }
    write(false)
    fun water(level: Float): FloatArray {
        val top = cy + r - level * 2 * r
        val high = min((2f + 1.5f * f.wave) * u, level * r)
        return points(51, { if (it <= 48) cx - r + 2 * r * it / 48 else if (it == 49) cx + r else cx - r }, { if (it <= 48) top + high * sin(it / 5f + f.phase) else cy + r })
    }
    // The words turn to the background color where the liquid covers them
    if (f.down > 0.004f) pen.clip(round) { pen.clip(left) { pen.clip(water(f.down)) { pen.fill(round); write(true) } } }
    if (f.up > 0.004f && !f.quick) pen.clip(round) { pen.clip(right) { pen.clip(water(f.up)) { pen.upload { pen.fill(round) }; write(true) } } }
}

/** One side of a look. [right] is the upload, or in a quick test the other half of the download. */
private fun side(pen: Pen, style: FaceStyle, f: FaceData, right: Boolean, cx: Float, top: Float, k: Float) {
    val m = if (right) 1f else -1f
    val s = if (right) 1 else 0
    val level = if (right && !f.quick) f.up else f.down
    /** How much this side moves now */
    val busy = f.wave * if (f.quick) 1f else if (right) 0.35f + 0.65f * f.turn else 1 - 0.65f * f.turn
    /** Goes [times] around while [FaceData.phase] runs through once */
    fun swing(times: Int, from: Float) = sin(f.phase / 3 * times + from)
    /** 0..1 and again, [times] while the phase runs through once */
    fun flow(times: Int, from: Float) = (f.phase / (3 * TURN) * times + from) % 1f
    fun x(v: Float) = cx + v * k
    fun y(v: Float) = top + v * k
    /** Part [i] of [n]: 0 dark, 1 lit; the newest one grows */
    fun lit(i: Int, n: Int) = (level * n - i).coerceIn(0f, 1f)
    val some = level > 0.004f
    when (style) {
        FaceStyle.EQUALIZER -> for (i in 0..7) {
            val at = x(m * (9 + i * 14.2f))
            val full = (1 - 0.075f * i - if (i % 2 == 1) 0.12f else 0f) * 142
            pen.line(floatArrayOf(at, y(162f), at, y(162 - full)), 9 * k, LOW)
            if (some) pen.line(floatArrayOf(at, y(162f), at, y(162 - full * level * (1 - 0.32f * busy * (0.5f + 0.5f * swing(4 + (any(i + 9 * s) * 5).toInt(), 2f * i))))), 9 * k)
        }
        // Stars fly in with the download and out with the upload; a faster connection gives them longer, brighter tails
        FaceStyle.SPACE -> for (i in 0..33) {
            val a = (0.03f + 0.94f * (i + any(i + 40 * s)) / 34) * PI.toFloat() * m
            val p = flow(1 + i % 2, any(i + 80 + 40 * s)).let { if (right) it else 1 - it }
            val near = 14 + 80 * p * p
            val far = near + 2 + 30 * level * p
            val shine = (0.4f + 0.6f * level) * min(1f, p * 4) * min(1f, (1 - p) * 6)
            pen.line(floatArrayOf(x(near * sin(a)), y(88 - near * cos(a) * 0.76f), x(far * sin(a)), y(88 - far * cos(a) * 0.76f)), (1.5f + 2.6f * p) * k, shine)
        }
        FaceStyle.BUBBLES -> {
            pen.circle(x(56 * m), y(88f), 54 * k, LOW)
            // Small ones rise behind the big one
            if (some && f.wave > 0) for (i in 0..8) {
                val p = flow(1 + i % 3, any(i + 160 + 20 * s))
                pen.circle(x(56 * m + (any(i + 200 + 20 * s) - 0.5f) * 96 + 4 * swing(2, 1f * i)), y(170 - 164 * p), (2 + 4.5f * any(i + 240)) * k * min(1f, level * 2), 0.55f * f.wave * sin(p * PI.toFloat()))
            }
            val r = 14 + 39 * level
            fun edge(i: Int) = r * (1 + f.wave * (0.05f * sin(3 * i / 60f * TURN + f.phase) + 0.035f * sin(5 * i / 60f * TURN - f.phase / 3 * 4)))
            if (some) pen.fill(points(60, { x(56 * m + edge(it) * cos(it / 60f * TURN)) }, { y(88 + edge(it) * sin(it / 60f * TURN)) }))
        }
        // Six petals on each side, opening from the bottom up
        FaceStyle.FLOWER -> for (i in 0..5) {
            val a = (165 - 30 * i) * m / 360 * TURN + 0.05f * f.wave * swing(2, 1f * i)
            fun petal(open: Float, alpha: Float) {
                val long = (13 + 22 * open)
                val wide = 11 * (0.45f + 0.55f * open)
                val out = 14 + long
                pen.fill(points(26, {
                    val t = it / 26f * TURN
                    x((out + long * cos(t)) * sin(a) + wide * sin(t) * cos(a))
                }, {
                    val t = it / 26f * TURN
                    y(88 - (out + long * cos(t)) * cos(a) + wide * sin(t) * sin(a))
                }), alpha)
            }
            petal(1f, LOW)
            val open = lit(i, 6)
            if (some && open > 0.02f) petal(open, 1f)
        }
        FaceStyle.DOTS -> for (row in 0..6) for (i in 0..6) {
            val dx = x(m * (12 + 16 * i))
            val dy = y(156 - 22f * row)
            pen.circle(dx, dy, 4.6f * k, LOW)
            val on = if (some) lit(row * 7 + i, 49) else 0f
            if (on > 0) pen.circle(dx, dy, 6.2f * k * on * (1 + 0.2f * busy * swing(5, -0.9f * row - 0.5f * i)))
        }
        FaceStyle.WAVES -> for (i in 0..5) {
            val r = (26 + 16.5f * i) * k
            fun arch(half: Float, alpha: Float) = pen.line(arc(cx, y(88f), r, 0.25f * m - half, 0.25f * m + half), 9.5f * k, alpha)
            arch(0.124f, LOW)
            val on = lit(i, 6)
            // The light runs toward the phone for download and away from it for upload
            if (some && on > 0.02f) arch(0.124f * on, 1 - 0.45f * busy * (0.5f + 0.5f * swing(5, if (right) -1f * i else 1f * i)))
        }
        FaceStyle.LIQUID -> {}
    }
}

/** Made-up test for the preview in Settings; [at] is how far it is. */
fun demoFace(at: Float, phase: Float, downName: String, upName: String, unit: String, number: (Double) -> String): FaceData {
    val p = at.coerceIn(0f, 1f)
    val done = p >= 1f
    val up = p >= DEMO_UP && !done
    fun speed(from: Float, goal: Double): Double {
        val t = (p - from) * 22
        return if (done) goal else (goal * (1 - Math.exp(-t * 1.5)) * (1 + 0.06 * sin(t * 4) + 0.03 * sin(t * 11))).coerceAtLeast(0.0)
    }
    val down = if (p < DEMO_DOWN) 0.0 else if (p >= DEMO_UP) 248.0 else speed(DEMO_DOWN, 248.0)
    val sent = if (p < DEMO_UP) 0.0 else speed(DEMO_UP, 90.0)
    return FaceData(
        scalePart(down), scalePart(sent), if (up) upName else downName, number(if (up) sent else down), unit,
        phase, if (done) 0f else 1f, ((p - DEMO_UP) * 25).coerceIn(0f, 1f), downName, upName, up,
        downDone = if (p >= DEMO_UP) number(248.0) else "", upDone = if (done) number(90.0) else "",
    )
}
private const val DEMO_DOWN = 0.06f
private const val DEMO_UP = 0.53f
