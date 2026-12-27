package com.nuladev.speedtest

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import kotlin.math.cos
import kotlin.math.sin

fun sims(n: Int) = "$n dBm"
fun signalWord(rssi: Int) = when (signalLevel(rssi)) { 0 -> tr("Strong", "Jak"); 1 -> tr("Fair", "Srednji"); else -> tr("Weak", "Slab") }

@Composable
fun LinkRow(icon: Int, title: String, sub: String, onClick: () -> Unit) = Line(Modifier.press(onClick = onClick)) {
    Ic(icon, 26, colors.accent)
    TwoLines(title, sub, Modifier.weight(1f))
}

/** Everything known about the current connection: Wi-Fi band and channel, or LTE / 5G and carrier. */
@Composable
fun ConnectionFacts(modifier: Modifier = Modifier) = Group(modifier) {
    when (App.net) {
        Net.WIFI -> if (Radio.freq > 0) {
            if (Radio.name.isNotEmpty()) Fact(tr("Network", "Mreža"), Radio.name)
            Fact(tr("Band", "Opseg"), bandName(bandOf(Radio.freq)))
            Fact(tr("Channel", "Kanal"), "${channelOf(Radio.freq)}")
            if (Radio.standardName.isNotEmpty()) Fact(tr("Type", "Vrsta"), Radio.standardName)
            Fact(tr("Signal", "Signal"), "${signalWord(Radio.rssi)}, ${sims(Radio.rssi)}")
            if (Radio.linkSpeed > 0) Fact(tr("Link speed to router", "Brzina veze do rutera"), "${Radio.linkSpeed} Mbps")
        } else Fact(tr("Connection", "Veza"), "Wi-Fi")
        Net.MOBILE -> {
            Fact(tr("Network", "Mreža"), Radio.mobile.ifEmpty { netName(Net.MOBILE) })
            if (Radio.mobileMore.isNotEmpty()) Fact(tr("Type", "Vrsta"), Radio.mobileMore)
            if (Radio.carrier.isNotEmpty()) Fact(tr("Carrier", "Operater"), Radio.carrier)
            if (Radio.mobileDbm != 0) Fact("Signal", sims(Radio.mobileDbm))
            if (Radio.mobileBand.isNotEmpty()) Fact(tr("Band", "Opseg"), Radio.mobileBand)
        }
        else -> Fact(tr("Connection", "Veza"), netName(App.net))
    }
}

// ---- pieces of the Wi-Fi analysis

/** Asks for the location permission, or to turn location on: Android needs both to list networks. */
@Composable
fun Permission() {
    val context = LocalContext.current
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Radio.poll()
        refused = !Radio.allowed
    }
    fun open(action: String, app: Boolean = false) {
        runCatching { context.startActivity(if (app) Intent(action, Uri.parse("package:" + context.packageName)) else Intent(action)) }
    }
    Spacer(Modifier.height(18.dp))
    if (!Radio.allowed) {
        Tip(
            0, tr("See every network around you", "Pogledajte sve mreže oko vas"),
            if (refused) tr("Allow location, and choose “Precise”, in the app’s settings.", "Dozvolite lokaciju, i to „Preciznu“, u podešavanjima aplikacije.")
            else tr("Android needs the precise location permission for this. Your location stays on this phone.", "Android za ovo traži dozvolu za preciznu lokaciju. Vaša lokacija ostaje na ovom telefonu."),
        )
        MainButton(if (refused) tr("Open settings", "Otvori podešavanja") else tr("Show networks", "Prikaži mreže"), Modifier.padding(top = 6.dp)) {
            if (refused) open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true)
            else ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    } else {
        Tip(1, tr("Location is turned off", "Lokacija je isključena"), tr("Android shows networks only while location is on.", "Android prikazuje mreže samo dok je lokacija uključena."))
        MainButton(tr("Turn on location", "Uključi lokaciju"), Modifier.padding(top = 6.dp)) { open(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }
    }
}

/** Networks around the phone. Only the distance means something (signal); a phone can't tell the direction. */
@Composable
fun Radar(list: List<WifiNet>, connected: Boolean) {
    val c = colors
    val context = LocalContext.current
    val font = remember { ResourcesCompat.getFont(context, R.font.sora_regular) }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    // Each network keeps its place: a new one gets the next free direction
    val places = remember { HashMap<String, Float>() }
    val turn = if (App.anim && App.visible) rememberInfiniteTransition(label = "radar").animateFloat(0f, 360f, infiniteRepeatable(tween(5000, easing = LinearEasing)), label = "turn") else null
    val now = Radio.rssi
    val name = Radio.name
    val mineId = (list.firstOrNull { it.here } ?: list.firstOrNull { it.mine })?.id
    Canvas(Modifier.fillMaxWidth().padding(vertical = 10.dp).aspectRatio(1.14f)) {
        val r = minOf(size.width, size.height) / 2 - 3.dp.toPx()
        for (i in 1..3) drawCircle(c.line, r * i / 3, center, style = Stroke(1.6.dp.toPx()))
        turn?.let { t -> rotate(t.value, center) { drawArc(c.accent.copy(alpha = 0.13f), -90f, 60f, true, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r)) } }
        drawCircle(c.ink, 7.dp.toPx(), center)
        paint.typeface = font
        paint.textSize = 13.sp.toPx()

        val taken = ArrayList<android.graphics.RectF>()
        fun dot(id: String, level: Int, text: String, mine: Boolean) {
            val a = Math.toRadians(places.getOrPut(id) { (55f + places.size * 137.5f) % 360 }.toDouble())
            // -35 dBm and better is next to the middle, -92 at the edge
            val far = r * ((-35 - level) / 57f).coerceIn(0.2f, 0.97f)
            val p = Offset(center.x + far * sin(a).toFloat(), center.y - far * cos(a).toFloat())
            val size1 = (if (mine) 11 else 6).dp.toPx()
            drawCircle(if (mine) c.accent else c.dim, size1, p)
            val s = text.take(16).ifBlank { return }
            val wide = paint.measureText(s)
            val gap = size1 + 6.dp.toPx()
            val x = if (p.x + gap + wide < size.width) p.x + gap else p.x - gap - wide
            val h = 8.dp.toPx()
            val box = android.graphics.RectF(x - gap / 2, p.y - h, x + wide, p.y + h)
            // A name that would cover another one is left out; it is in the list below
            if (x < 0 || taken.any { android.graphics.RectF.intersects(it, box) }) return
            taken += box
            paint.color = (if (mine) c.accent else c.dim).toArgb()
            drawContext.canvas.nativeCanvas.drawText(s, x, p.y + 4.5.dp.toPx(), paint)
        }
        if (connected && mineId == null) dot("me", now, name.ifEmpty { "Wi-Fi" }, true)
        // Yours first, then the strongest
        list.sortedWith(compareByDescending<WifiNet> { it.id == mineId }.thenByDescending { it.level }).take(16).forEach {
            dot(it.id, if (connected && it.id == mineId) now else it.level, it.name, it.id == mineId)
        }
    }
}

fun netTitle(n: WifiNet) = n.name.ifBlank { tr("Hidden network", "Skrivena mreža") }

@Composable
fun ChannelChart(list: List<WifiNet>, band: Int) {
    val c = colors
    val context = LocalContext.current
    val font = remember { ResourcesCompat.getFont(context, R.font.sora_regular) }
    val ticks = when (band) {
        0 -> (1..13).toList()
        1 -> listOf(36, 52, 100, 116, 132, 149, 165).let { t -> if (list.any { it.channel > 144 }) t else t.filter { it < 149 } }
        else -> (1..233 step 32).toList()
    }
    val from = freqOf(band, ticks.first()) - if (band == 0) 14 else 20
    val to = freqOf(band, ticks.last()) + if (band == 0) 14 else if (band == 1) 90 else 60
    Canvas(Modifier.fillMaxWidth().padding(top = 8.dp).height(200.dp)) {
        val d = density
        val base = size.height - 24 * d
        fun x(f: Float) = (f - from) / (to - from) * size.width
        fun y(level: Int) = base - ((level + 95) / 65f).coerceIn(0.03f, 1f) * (base - 22 * d)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = font; textSize = 12.5f * d; textAlign = android.graphics.Paint.Align.CENTER }
        val canvas = drawContext.canvas.nativeCanvas

        // Weakest first, so strong ones and yours are on top
        val order = list.sortedWith(compareBy<WifiNet> { it.mine }.thenBy { it.level })
        order.forEach { n ->
            val half = n.width / 2f + 1
            val l = x(n.center - half)
            val r = x(n.center + half)
            val mid = (l + r) / 2
            val top = y(n.level)
            val w = mid - l
            val shape = Path().apply {
                moveTo(l, base)
                cubicTo(l + w * 0.35f, top, mid - w * 0.45f, top, mid, top)
                cubicTo(mid + w * 0.45f, top, r - w * 0.35f, top, r, base)
                close()
            }
            val color = if (n.mine) c.accent else c.dim
            drawPath(shape, color.copy(alpha = if (n.mine) 0.3f else 0.1f))
            drawPath(shape, color, style = Stroke((if (n.mine) 3f else 1.4f) * d))
        }
        // Names from the strongest down; one that would cover another is left out (it is in the list below)
        val taken = ArrayList<android.graphics.RectF>()
        order.reversed().forEach { n ->
            val s = n.name.take(14).ifBlank { return@forEach }
            val w = paint.measureText(s) / 2 + 3 * d
            val cx = x(n.center.toFloat()).coerceIn(w, (size.width - w).coerceAtLeast(w))
            val by = y(n.level) - 6 * d
            val box = android.graphics.RectF(cx - w, by - 12 * d, cx + w, by + 3 * d)
            if (taken.none { android.graphics.RectF.intersects(it, box) }) {
                taken += box
                paint.color = (if (n.mine) c.accent else c.dim).toArgb()
                canvas.drawText(s, cx, by, paint)
            }
        }
        drawLine(c.line, Offset(0f, base), Offset(size.width, base), 2 * d)
        paint.color = c.dim.toArgb()
        ticks.forEach { t -> canvas.drawText("$t", x(freqOf(band, t).toFloat()), size.height - 6 * d, paint) }
    }
}

// ---- best time of day (in History)

@Composable
fun DayCard() {
    val p = remember(App.history) { dayPattern() }
    Heading(tr("Wi-Fi through the day", "Wi-Fi tokom dana"))
    if (p == null) {
        Text(tr("Shows when your internet is slowest, after 10 Wi-Fi tests at different times of day.", "Pokazuje kada je internet najsporiji, posle 10 Wi-Fi testova u različito doba dana."), color = colors.dim)
        return
    }
    val top = p.max()
    val slow = p.indices.filter { p[it] > 0 }.minByOrNull { p[it] } ?: 0
    val fast = p.indexOf(top)
    val differs = p[slow] < top * 0.85
    val c = colors
    val context = LocalContext.current
    val font = remember { ResourcesCompat.getFont(context, R.font.sora_regular) }
    // A 24-hour clock: midnight on top, longer = faster
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.12f)) {
        val r = size.minDimension / 2 - 4.dp.toPx()
        val inner = r * 0.4f
        for (i in 0 until 8) ticks(
            center, i * 45f + 3.75f, i * 45f + 41.25f, 5, inner, 5.dp.toPx(),
            { if (p[i] > 0) (r - inner) * (p[i] / top).toFloat().coerceAtLeast(0.08f) else 2.dp.toPx() },
            { if (p[i] <= 0) c.line else if (differs && i == slow) c.danger else c.accent },
        )
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = font; textSize = 14.sp.toPx(); color = c.dim.toArgb(); textAlign = android.graphics.Paint.Align.CENTER }
        for (h in listOf(0, 6, 12, 18)) {
            val a = Math.toRadians(h * 15.0)
            drawContext.canvas.nativeCanvas.drawText("$h", center.x + inner * 0.66f * sin(a).toFloat(), center.y - inner * 0.66f * cos(a).toFloat() + 5.dp.toPx(), paint)
        }
    }
    Say(if (differs) tr("Slowest from ${slow * 3} to ${slow * 3 + 3}", "Najsporije od ${slow * 3} do ${slow * 3 + 3}") else tr("About the same all day", "Otprilike isto tokom celog dana"), Modifier.fillMaxWidth(), TextAlign.Center)
    if (differs) Text(
        tr("About ${speed(p[slow])} $unitName. Fastest from ${fast * 3} to ${fast * 3 + 3}.", "Oko ${speed(p[slow])} $unitName. Najbrže od ${fast * 3} do ${fast * 3 + 3}."),
        Modifier.fillMaxWidth(), color = c.dim, textAlign = TextAlign.Center,
    )
}
