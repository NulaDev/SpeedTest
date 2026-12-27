package com.nuladev.speedtest

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The picture people share: big number, verdict, upload, ping and date. No Wi-Fi name, no IP address. */
fun sharePicture(context: Context, r: Result, colors: Colors): Bitmap {
    val w = 1080
    val h = 780
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val ink = colors.ink.toArgb()
    canvas.drawColor(colors.bg.toArgb())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }

    // Part of the ring of ticks, in the corner
    paint.color = colors.accent.toArgb()
    paint.strokeWidth = 9f
    paint.strokeCap = Paint.Cap.ROUND
    for (i in 0 until 60) {
        val a = i / 60.0 * 2 * PI
        canvas.drawLine((1000 + 150 * cos(a)).toFloat(), (70 + 150 * sin(a)).toFloat(), (1000 + 200 * cos(a)).toFloat(), (70 + 200 * sin(a)).toFloat(), paint)
    }
    paint.color = ink

    val bold = ResourcesCompat.getFont(context, R.font.sora_medium)
    val semi = ResourcesCompat.getFont(context, R.font.sora_regular)
    /** Draws one line, smaller if it wouldn't fit in [room] */
    fun line(s: String, y: Float, size: Float, strong: Boolean, x: Float = 72f, room: Float = w - x - 72f, color: Int = ink) {
        paint.typeface = if (strong) bold else semi
        paint.textSize = size
        paint.color = color
        val width = paint.measureText(s)
        if (width > room) paint.textSize = size * room / width
        canvas.drawText(s, x, y, paint)
    }
    line(tr("My internet", "Moj internet"), 125f, 48f, false)
    line(tr("Download", "Preuzimanje"), 250f, 52f, true, color = colors.accent.toArgb(), room = 440f)
    line(speed(r.down), 415f, 180f, true, room = 440f)
    line(unitName, 475f, 46f, false)
    if (r.up > 0) {
        line(tr("Upload", "Slanje"), 250f, 52f, true, 560f, 220f, colors.up.toArgb())
        line(speed(r.up), 415f, 180f, true, 560f)
        line(unitName, 475f, 46f, false, 560f)
    }
    line(verdict(r.level), 580f, 50f, true)
    line("Ping ${ms(r.ping)}", 645f, 44f, false)
    line("Speed Test, ${date(r.time)}", 700f, 42f, false)
    return bmp
}

fun sendPicture(context: Context, picture: Bitmap) {
    runCatching {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "speed-test.png")
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "com.nuladev.speedtest.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, tr("Share result", "Podeli rezultat")))
    }
}

/** The last 30 days on Wi-Fi, for the report. Null while there are fewer than 5 tests. */
class Report(val days: List<Double>, val down: Double, val up: Double, val count: Int, val failed: Int, val slow: String?)

fun report(): Report? {
    val now = System.currentTimeMillis()
    val byDay = App.history.filter { it.net == Net.WIFI && it.time > now - 31L * 86_400_000 }.groupBy { daysAgo(it.time) }.filterKeys { it in 0..29 }
    val l = byDay.values.flatten()
    if (l.size < 5) return null
    val days = (29 downTo 0).map { d -> Engine.median(byDay[d].orEmpty().map { it.down }) }
    val p = dayPattern(l)
    val i = p?.indices?.filter { p[it] > 0 }?.minByOrNull { p[it] }
    val slow = if (p != null && i != null && p[i] < p.max() * 0.85) tr("from ${i * 3} to ${i * 3 + 3}", "od ${i * 3} do ${i * 3 + 3}") + ", ${speed(p[i])} $unitName" else null
    return Report(days, l.map { it.down }.average(), l.filter { it.up > 0 }.map { it.up }.let { if (it.isEmpty()) 0.0 else it.average() }, l.size, App.fails.count { it > now - 30L * 86_400_000 }, slow)
}

/** One picture for the provider: a bar for each day, then the numbers. */
fun reportPicture(context: Context, r: Report, colors: Colors): Bitmap {
    val rows = listOfNotNull(
        tr("Average download", "Prosečno preuzimanje") to "${speed(r.down)} $unitName",
        if (r.up > 0) tr("Average upload", "Prosečno slanje") to "${speed(r.up)} $unitName" else null,
        r.slow?.let { tr("Slowest time", "Najsporije vreme") to it },
        tr("Tests", "Testova") to "${r.count}",
        tr("Tests without an answer", "Testova bez odgovora") to "${r.failed}",
        if (App.provider.isNotEmpty()) tr("Provider", "Provajder") to App.provider else null,
    )
    val w = 1080
    val h = 660 + rows.size * 74 + 90
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val ink = colors.ink.toArgb()
    canvas.drawColor(colors.bg.toArgb())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    val bold = ResourcesCompat.getFont(context, R.font.sora_medium)
    val semi = ResourcesCompat.getFont(context, R.font.sora_regular)
    fun text(s: String, x: Float, y: Float, size: Float, strong: Boolean, right: Boolean = false) {
        paint.typeface = if (strong) bold else semi
        paint.textSize = size
        canvas.drawText(s, if (right) x - paint.measureText(s) else x, y, paint)
    }
    val now = System.currentTimeMillis()
    text(tr("Internet report", "Izveštaj o internetu"), 72f, 140f, 76f, true)
    text("${date(now - 29L * 86_400_000)} – ${date(now)}", 72f, 205f, 42f, false)
    val top = maxOf(r.days.max(), 1.0)
    val base = 560f
    val step = (w - 144f) / 30
    r.days.forEachIndexed { i, v ->
        val x = 72f + i * step
        val tall = if (v > 0) (v / top * 290).toFloat().coerceAtLeast(10f) else 6f
        paint.color = (if (v > 0) colors.accent else colors.line).toArgb()
        canvas.drawRoundRect(x + 3, base - tall, x + step - 3, base, 8f, 8f, paint)
    }
    paint.color = ink
    text("${speed(top)} $unitName", 72f, 256f, 32f, false)
    rows.forEachIndexed { i, (name, value) ->
        val y = 660f + i * 74
        text(name, 72f, y, 44f, false)
        text(value, w - 72f, y, 44f, true, right = true)
    }
    text(tr("Measured over Wi-Fi with the Speed Test app.", "Mereno preko Wi-Fi mreže, aplikacija Speed Test."), 72f, h - 60f, 34f, false)
    return bmp
}
