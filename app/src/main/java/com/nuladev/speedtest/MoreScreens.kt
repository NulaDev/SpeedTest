package com.nuladev.speedtest

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// ---- Insights (in History)

private fun changeName(i: Int) = when (i) {
    0 -> tr("Moved the router", "Pomeren ruter")
    1 -> tr("New Wi-Fi channel", "Novi Wi-Fi kanal")
    2 -> tr("New router or mesh", "Novi ruter ili mesh")
    3 -> tr("New internet plan", "Novi internet paket")
    else -> tr("Something else", "Nešto drugo")
}

@Composable
fun Insights() {
    var mark by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Mark?>(null) }
    DayCard()

    Heading(tr("Your connections compared", "Poređenje vaših veza"))
    val kinds = remember(App.history, App.lang) { App.history.filter { it.link.isNotEmpty() }.groupBy { connection(it.net, it.link) }.map { (k, l) -> Triple(k, l.map { it.down }.average(), l) }.sortedByDescending { it.second } }
    val top = kinds.firstOrNull()?.second ?: 1.0
    Group {
        if (kinds.isEmpty()) Line { Small(tr("Shows your average on 2.4 GHz, 5 GHz, LTE and 5G after you test on them.", "Pokazuje prosek na 2.4 GHz, 5 GHz, LTE i 5G kada na njima uradite test."), Modifier.weight(1f)) }
        kinds.forEach { (name, avg, l) ->
            Line {
                Column(Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(name, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Text("${speed(avg)} $unitName", fontWeight = FontWeight.Medium)
                    }
                    Bar(avg / top, colors.level[if (avg >= 100) 0 else if (avg >= 20) 1 else 2])
                    Small(tr(if (l.size == 1) "1 test" else "${l.size} tests", "Testova: ${l.size}"), Modifier.padding(top = 4.dp))
                }
            }
        }
        val two = kinds.firstOrNull { it.first == "Wi-Fi 2.4 GHz" && it.third.size >= 3 }
        val five = kinds.firstOrNull { it.first == "Wi-Fi 5 GHz" && it.third.size >= 3 }
        if (two != null && five != null && five.second > two.second * 1.3) Line {
            val x = five.second / two.second
            val n = if (x < 9.5) String.format(Locale.US, "%.1f", x).removeSuffix(".0") else "${x.roundToInt()}"
            Text(tr("5 GHz is about $n times as fast as 2.4 GHz for you.", "5 GHz je kod vas oko $n puta brži od 2.4 GHz."), Modifier.weight(1f))
        }
    }

    Heading(tr("Before and after", "Pre i posle"))
    val tests = remember(App.history) { App.history.filter { it.net == Net.WIFI }.map { it.time to it.down } }
    if (App.marks.isEmpty()) Small(tr("Mark when you change something, like moving the router. Later you see if it helped.", "Označite kada nešto promenite, na primer pomerite ruter. Kasnije vidite da li je pomoglo."), Modifier)
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        App.marks.sortedByDescending { it.time }.take(5).forEach { m ->
            val c = change(tests, m, App.marks)
            Column(Modifier.fillMaxWidth().press { open = m }.padding(top = 4.dp)) {
                Text("${changeName(m.what)}, ${date(m.time).dropLast(6)}", color = colors.dim)
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.Bottom) {
                    Side(tr("Before", "Pre"), c.before, c.beforeCount, 42, colors.dim)
                    Side(tr("After", "Posle"), c.after, c.afterCount, 58, colors.accent)
                }
                val percent = (abs(c.gain) * 100).roundToInt()
                Text(
                    when {
                        c.beforeCount < 3 -> tr("There were too few Wi-Fi tests before this to compare.", "Pre ovoga je bilo premalo Wi-Fi testova za poređenje.")
                        !c.enough -> tr("Wi-Fi tests still needed: ${3 - c.afterCount}", "Potrebno još Wi-Fi testova: ${3 - c.afterCount}")
                        c.gain > 0.1 -> tr("It helped: $percent% faster", "Pomoglo je: $percent% brže")
                        c.gain < -0.1 -> tr("It got $percent% slower", "Sporije je za $percent%")
                        else -> tr("No real difference", "Nema prave razlike")
                    },
                    Modifier.padding(top = 8.dp), fontSize = 18.sp, fontWeight = FontWeight.Medium,
                )
            }
        }
    }
    TextButton2(tr("Mark a change", "Označi promenu"), R.drawable.ic_flag) { mark = true }
    Group { LinkRow(R.drawable.ic_file_description, tr("Report for your provider", "Izveštaj za provajdera"), tr("Your last 30 days in one picture", "Poslednjih 30 dana na jednoj slici")) { report = true } }

    if (mark) Sheet({ mark = false }) { close ->
        Say(tr("What did you change?", "Šta ste promenili?"))
        Group(Modifier.padding(top = 8.dp)) { (0..4).forEach { i -> Line(Modifier.press { App.mark(i); close() }) { Text(changeName(i), Modifier.weight(1f), fontWeight = FontWeight.Medium); Ic(R.drawable.ic_plus, color = colors.accent) } } }
        TextButton2(tr("Close", "Zatvori"), onClick = close)
    }
    open?.let { m ->
        Sheet({ open = null }) { close ->
            Say(changeName(m.what))
            Text(whenText(m.time))
            Text(tr("Compares up to 20 Wi-Fi tests on each side, within 30 days.", "Poredi do 20 Wi-Fi testova sa svake strane, u okviru 30 dana."))
            TextButton2(tr("Delete this mark", "Obriši ovu oznaku"), R.drawable.ic_trash, colors.danger) { App.unmark(m); close() }
            MainButton(tr("Close", "Zatvori"), onClick = close)
        }
    }
    if (report) ReportSheet { report = false }
}

@Composable
private fun Side(name: String, v: Double, count: Int, size: Int, color: Color) = Column {
    Num(if (count > 0) speed(v) else "–", size = size, color = color)
    Small(name)
}

@Composable
private fun ReportSheet(onClose: () -> Unit) = Sheet(onClose) { close ->
    val context = LocalContext.current
    val c = colors
    val r = remember { report() }
    Say(tr("Report for your provider", "Izveštaj za provajdera"))
    if (r == null) Text(tr("Needs at least 5 Wi-Fi tests from the last 30 days. Automatic tests in Settings can collect them for you.", "Potrebno je bar 5 Wi-Fi testova iz poslednjih 30 dana. Automatski testovi u podešavanjima mogu da ih sakupe."))
    else {
        val picture = remember(r, c.dark) { reportPicture(context, r, c) }
        Image(
            picture.asImageBitmap(), contentDescription = tr("Average download", "Prosečno preuzimanje") + " ${speed(r.down)} $unitName",
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).aspectRatio(picture.width / picture.height.toFloat()).clip(RoundedCornerShape(28.dp)),
        )
        MainButton(tr("Share picture", "Podeli sliku")) { sendPicture(context, picture); close() }
    }
    TextButton2(tr("Close", "Zatvori"), onClick = close)
}
