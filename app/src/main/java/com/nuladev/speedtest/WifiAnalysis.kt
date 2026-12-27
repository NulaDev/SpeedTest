package com.nuladev.speedtest

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// The Wi-Fi tab: your network and what could be better, the channels, and all networks around.

/** How many seconds the signal graph shows */
private const val SHOWN = 60

@Composable
fun WifiScreen() {
    var tab by remember { mutableIntStateOf(0) }
    /** The signal of the last minute, a new one every second */
    var past by remember { mutableStateOf<List<Int>>(emptyList()) }
    LaunchedEffect(App.visible) {
        while (App.visible) {
            Radio.look()
            past = if (Radio.freq > 0) (past + Radio.rssi).takeLast(SHOWN) else emptyList()
            Radio.scan()
            delay(1000)
        }
    }
    var router by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(App.net) { router = withContext(Dispatchers.IO) { runCatching { Radio.lan().second }.getOrNull() } }
    val on = Radio.freq > 0
    val nets = Radio.nets
    val me = if (on) nets.firstOrNull { it.here } ?: nets.firstOrNull { it.mine && it.freq == Radio.freq } else null
    val ready = Radio.allowed && Radio.locationOn

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Title(tr("Wi-Fi analysis", "Wi-Fi analiza"), Modifier.padding(top = 14.dp))
        Tabs(listOf(tr("Overview", "Pregled"), tr("Channels", "Kanali"), tr("Networks", "Mreže")), tab, Modifier.padding(top = 10.dp)) { tab = it }
        when {
            tab == 0 -> Overview(on, past, nets, me, ready, router)
            !ready -> Permission()
            nets.isEmpty() -> Text(tr("Looking for networks…", "Tražim mreže…"), Modifier.padding(top = 18.dp), color = colors.dim)
            tab == 1 -> Channels(nets, me, router)
            else -> Around(nets, on)
        }
        MenuSpace()
    }
}

// ---- overview

@Composable
private fun Overview(on: Boolean, past: List<Int>, nets: List<WifiNet>, me: WifiNet?, ready: Boolean, router: String?) {
    if (!on) Text(
        tr("Connect to Wi-Fi to check your own network. Channels and Networks work without it.", "Povežite se na Wi-Fi da proverite svoju mrežu. Kanali i Mreže rade i bez toga."),
        Modifier.padding(top = 18.dp), color = colors.dim,
    )
    else Column(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(28.dp)).background(colors.selected).padding(18.dp)) {
        Text(Radio.name.ifEmpty { tr("Your Wi-Fi", "Vaš Wi-Fi") }, color = colors.onSelected, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
        Small(bandName(bandOf(Radio.freq)) + ", " + tr("channel ", "kanal ") + channelOf(Radio.freq) + if (Radio.standardName.isNotEmpty()) ", " + Radio.standardName else "", color = colors.onSelected)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(signalWord(Radio.rssi), Modifier.alignByBaseline(), color = colors.onSelected, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.8f).sp)
            Text(sims(Radio.rssi), Modifier.alignByBaseline(), color = colors.onSelected)
        }
        SignalGraph(past)
        Small(tr("The last minute. Walk around and see where it drops.", "Poslednji minut. Prošetajte i gledajte gde signal pada."), Modifier.padding(top = 8.dp), color = colors.onSelected)
    }
    if (!ready) { Permission(); return }
    if (!on) return
    if (me == null) { Text(tr("Checking your network…", "Proveravam vašu mrežu…"), Modifier.padding(top = 18.dp), color = colors.dim); return }
    // The signal goes up and down all the time; the advice should not flicker with it
    val usual = past.takeLast(8).ifEmpty { listOf(Radio.rssi) }.average().toInt()
    val all = hints(nets, me, usual)
    Heading(if (all.any { it.level > 0 }) tr("What you can improve", "Šta možete poboljšati") else tr("Your Wi-Fi is set up well", "Vaš Wi-Fi je dobro podešen"))
    Group { all.forEach { HintRow(it, me, router) } }
}

/** The signal as a line that moves left; the two dashed lines are where strong ends and weak begins. */
@Composable
private fun SignalGraph(past: List<Int>) {
    val c = colors
    val path = remember { Path() }
    val area = remember { Path() }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(112.dp)) {
        Canvas(Modifier.weight(1f).fillMaxHeight()) {
            val d = density
            val end = size.width - 7 * d
            fun x(i: Int) = end - (past.size - 1 - i) * end / (SHOWN - 1)
            fun y(v: Float) = 7 * d + ((-35 - v) / 55f).coerceIn(0f, 1f) * (size.height - 14 * d)
            for (v in listOf(-65f, -75f)) {
                var from = 0f
                while (from < size.width) { drawLine(c.onSelected.copy(alpha = 0.3f), Offset(from, y(v)), Offset(from + 5 * d, y(v)), 1.4f * d); from += 11 * d }
            }
            if (past.isEmpty()) return@Canvas
            if (past.size > 1) {
                path.rewind()
                past.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v.toFloat())) else path.lineTo(x(i), y(v.toFloat())) }
                area.rewind()
                area.addPath(path)
                area.lineTo(end, size.height); area.lineTo(x(0), size.height); area.close()
                drawPath(area, c.accent.copy(alpha = 0.18f))
                drawPath(path, c.accent, style = Stroke(3 * d, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            drawCircle(c.accent, 5.5f * d, Offset(end, y(past.last().toFloat())))
        }
        // Next to the graph, so the line never runs through the words
        Column(Modifier.width(58.dp).fillMaxHeight().padding(start = 8.dp)) {
            Box(Modifier.weight(0.54f), contentAlignment = Alignment.CenterStart) { Mark(tr("Strong", "Jak")) }
            Box(Modifier.weight(0.18f), contentAlignment = Alignment.CenterStart) { Mark(tr("Fair", "Srednji")) }
            Box(Modifier.weight(0.28f), contentAlignment = Alignment.CenterStart) { Mark(tr("Weak", "Slab")) }
        }
    }
}

@Composable
private fun Mark(text: String) = Text(text, color = colors.onSelected, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1)

@Composable
private fun HintRow(h: Hint, me: WifiNet, router: String?) {
    val at = if (router != null) tr(" In your router’s settings, at $router.", " U podešavanjima rutera, na $router.") else tr(" In your router’s settings.", " U podešavanjima rutera.")
    val other = h.net
    val (icon, title, text) = when (h.fix) {
        Fix.WEAK -> Triple(R.drawable.ic_antenna_bars_2, tr("The signal is weak here", "Signal je ovde slab"), tr("Move closer to the router, or put the router higher and away from walls.", "Priđite ruteru, ili ga postavite više i dalje od zidova."))
        Fix.BAND_UP -> Triple(
            R.drawable.ic_circle_arrow_up, tr("Switch to ${bandName(other!!.band)}", "Pređite na ${bandName(other.band)}"),
            tr("Your router has it and it’s strong enough here, so it should be faster.", "Vaš ruter ga ima i ovde je dovoljno jak, pa bi trebalo da bude brži.") + " " +
                if (other.name != me.name && other.name.isNotBlank()) tr("Connect to “${other.name}”.", "Povežite se na „${other.name}“.")
                else tr("Turn Wi-Fi off and on. If the phone picks 2.4 GHz again, give the 5 GHz one its own name in the router.", "Isključite i uključite Wi-Fi. Ako telefon opet izabere 2.4 GHz, dajte mreži na 5 GHz posebno ime u ruteru."),
        )
        Fix.BAND_DOWN -> Triple(
            R.drawable.ic_circle_arrow_down, tr("2.4 GHz is better here", "Ovde je bolji 2.4 GHz"),
            tr("5 GHz is weak this far from the router. ", "5 GHz je slab ovako daleko od rutera. ") +
                if (other!!.name != me.name && other.name.isNotBlank()) tr("Connect to “${other.name}”.", "Povežite se na „${other.name}“.") else tr("Turn Wi-Fi off and on, so the phone picks again.", "Isključite i uključite Wi-Fi da telefon ponovo izabere."),
        )
        Fix.BAND_OK -> Triple(R.drawable.ic_wifi, tr("The band is fine", "Opseg je u redu"), tr("You’re on ${bandName(me.band)}, which is faster than 2.4 GHz.", "Na ${bandName(me.band)} ste, što je brže od 2.4 GHz."))
        Fix.CHANNEL -> Triple(
            R.drawable.ic_switch_horizontal, tr("Change channel ${me.channel} to ${h.number}", "Promenite kanal ${me.channel} u ${h.number}"),
            tr("Networks sharing yours: ${h.count}. Channel ${h.number} is clearly quieter.", "Mreža koje dele vaš: ${h.count}. Kanal ${h.number} je primetno slobodniji.") + at +
                // From 52 up the router must first listen for radar
                if (me.band == 1 && h.number >= 52) tr(" After that the network can be gone for a few minutes.", " Posle toga mreža može da nestane na nekoliko minuta.") else "",
        )
        Fix.CHANNEL_OK -> Triple(R.drawable.ic_switch_horizontal, tr("The channel is fine", "Kanal je u redu"), tr("No other channel is clearly better than ${me.channel}.", "Nijedan drugi kanal nije primetno bolji od kanala ${me.channel}."))
        Fix.OPEN -> Triple(R.drawable.ic_lock_open, tr("This network has no password", "Ova mreža nema lozinku"), tr("Anyone nearby can join it. If it’s yours, turn on WPA2 or WPA3.", "Svako u blizini može da se poveže. Ako je vaša, uključite WPA2 ili WPA3.") + at)
        Fix.OLD -> Triple(R.drawable.ic_lock_open, tr("The protection is old", "Zaštita je zastarela"), tr("${me.security} is easy to break. Choose WPA2 or WPA3.", "${me.security} se lako probija. Izaberite WPA2 ili WPA3.") + at)
        Fix.SAFE -> Triple(R.drawable.ic_shield_check, tr("The protection is fine", "Zaštita je u redu"), me.security)
        Fix.WIDE -> Triple(R.drawable.ic_arrows_horizontal, tr("Set the channel width to ${h.number} MHz", "Podesite širinu kanala na ${h.number} MHz"), tr("With this many neighbors, ${me.width} MHz picks up more interference.", "Sa ovoliko komšija, ${me.width} MHz hvata više smetnji.") + at)
        Fix.NARROW -> Triple(R.drawable.ic_arrows_horizontal, tr("Set the channel width to ${h.number} MHz", "Podesite širinu kanala na ${h.number} MHz"), tr("Yours is ${me.width} MHz, and there’s room here. Wider is faster.", "Vaša je ${me.width} MHz, a ovde ima mesta. Šira je brža.") + at)
        Fix.WIDTH_OK -> Triple(R.drawable.ic_arrows_horizontal, tr("The channel width is fine", "Širina kanala je u redu"), "${me.width} MHz")
    }
    Line {
        Ic(icon, 26, if (h.level == 0) colors.good else colors.level[h.level])
        TwoLines(title, text, Modifier.weight(1f))
    }
}

// ---- channels

@Composable
private fun Channels(nets: List<WifiNet>, me: WifiNet?, router: String?) {
    val bands = if (nets.any { it.band == 2 }) 3 else 2
    var picked by remember { mutableIntStateOf(me?.band ?: 0) }
    val band = picked.coerceAtMost(bands - 1)
    val list = nets.filter { it.band == band }
    // The router's own network on this band, also when the phone uses the other one
    val own = me?.takeIf { it.band == band } ?: list.filter { it.mine }.maxByOrNull { it.level }
    Tabs((0 until bands).map { bandName(it) }, band, Modifier.padding(top = 4.dp)) { picked = it }
    if (list.isEmpty()) Text(tr("No networks on this band, so every channel is free.", "Nema mreža na ovom opsegu, pa je svaki kanal slobodan."), Modifier.padding(top = 14.dp), color = colors.dim)
    else {
        ChannelChart(list, band)
        Small(tr("Taller means stronger. Overlapping shapes slow each other down.", "Viši oblik znači jači signal. Oblici koji se preklapaju usporavaju jedan drugog."), Modifier.padding(top = 6.dp))
    }
    if (band == 2) {
        Small(tr("6 GHz has plenty of room. Leave the router on automatic.", "Na 6 GHz ima dosta mesta. Ostavite ruter na automatskom izboru."), Modifier.padding(top = 14.dp))
        return
    }
    Heading(tr("Which channel is best", "Koji kanal je najbolji"))
    Group {
        spots(list, band, own).forEach { s ->
            val level = crowdLevel(s.crowd)
            Line {
                Text(s.name, Modifier.width(78.dp), fontWeight = FontWeight.SemiBold, maxLines = 1)
                Box(Modifier.weight(1f).height(9.dp).clip(CircleShape).background(colors.line)) {
                    Box(Modifier.fillMaxWidth((s.crowd / 120).coerceIn(0.05, 1.0).toFloat()).fillMaxHeight().clip(CircleShape).background(listOf(colors.good, colors.okay, colors.danger)[level]))
                }
                Column(Modifier.width(84.dp), horizontalAlignment = Alignment.End) {
                    Text(listOf(tr("Free", "Slobodan"), tr("Medium", "Srednje"), tr("Crowded", "Gužva"))[level], maxLines = 1)
                    if (s.mine) Small(tr("yours", "vaš"), color = colors.accent)
                    if (s.best) Small(tr("best", "najbolji"), color = colors.good)
                }
            }
        }
    }
    if (own != null) {
        val h = hints(list, own, own.level).firstOrNull { it.fix == Fix.CHANNEL || it.fix == Fix.CHANNEL_OK }
        if (h != null) Group(Modifier.padding(top = 10.dp)) { HintRow(h, own, router) }
    }
}

// ---- networks

@Composable
private fun Around(nets: List<WifiNet>, on: Boolean) {
    var order by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf<List<WifiNet>?>(null) }
    // One row and one dot per router: the band this phone uses, or else the strongest one
    val all = remember(nets) { routers(nets).map { l -> l.sortedWith(compareByDescending<WifiNet> { it.here }.thenByDescending { it.level }) } }
    Radar(all.map { it.first() }, on)
    Small(tr("Closer to the middle is stronger", "Bliže sredini je jače"), Modifier.fillMaxWidth(), align = TextAlign.Center)
    Heading(tr("Networks: ", "Mreža: ") + all.size)
    Tabs(listOf(tr("Signal", "Signal"), tr("Channel", "Kanal"), tr("Name", "Ime")), order) { order = it }
    val mineFirst = compareByDescending<List<WifiNet>> { l -> l.any { it.here } }
    val sorted = all.sortedWith(
        when (order) {
            0 -> mineFirst.thenByDescending { it.first().level }
            1 -> mineFirst.thenBy { it.first().freq }
            // Hidden ones have no name, so they come last
            else -> mineFirst.thenBy { it.first().name.isBlank() }.thenBy { it.first().name.lowercase() }
        },
    )
    Group(Modifier.padding(top = 6.dp)) {
        sorted.forEach { l ->
            val n = l.first()
            val mine = l.any { it.mine }
            val level = if (n.here && on) Radio.rssi else n.level
            Line(Modifier.press { shown = l }) {
                Ic(bars(level), 26, if (mine) colors.accent else colors.dim)
                Column(Modifier.weight(1f)) {
                    Text(netTitle(n) + if (mine) tr(" (you)", " (vi)") else "", color = if (mine) colors.accent else colors.ink, fontWeight = FontWeight.Medium)
                    FlowRow(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        l.sortedBy { it.freq }.distinctBy { it.freq }.forEach { Chip(listOf("2.4", "5", "6")[it.band] + tr(": channel ", ": kanal ") + it.channel) }
                        Radio.wifiName(l.maxOf { it.standard }).let { if (it.isNotEmpty()) Chip(it) }
                        if (l.any { it.security.isEmpty() }) Chip(tr("No password", "Bez lozinke"), colors.okay)
                        else if (l.any { it.security == "WEP" || it.security == "WPA" }) Chip(tr("Old protection", "Stara zaštita"), colors.okay)
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(signalWord(level))
                    Small(sims(level))
                }
            }
        }
    }
    Small(tr("Updates about every 30 seconds.", "Osvežava se na oko 30 sekundi."), Modifier.padding(top = 6.dp))
    shown?.let { l ->
        Sheet({ shown = null }) { close ->
            Say(netTitle(l.first()))
            l.sortedBy { it.freq }.forEach { n ->
                Text(bandName(n.band) + if (n.name != l.first().name && n.name.isNotBlank()) ", " + n.name else "", Modifier.padding(top = 14.dp, bottom = 6.dp), color = colors.accent, fontWeight = FontWeight.Medium)
                Group {
                    Fact("Signal", signalWord(n.level) + ", " + sims(n.level))
                    Fact(tr("Channel", "Kanal"), "${n.channel}, ${n.width} MHz")
                    if (Radio.wifiName(n.standard).isNotEmpty()) Fact(tr("Type", "Vrsta"), Radio.wifiName(n.standard))
                    Fact(tr("Security", "Zaštita"), n.security.ifEmpty { tr("Open, no password", "Otvorena, bez lozinke") })
                }
            }
            MainButton(tr("Close", "Zatvori"), Modifier.padding(top = 14.dp), close)
        }
    }
}

private fun bars(dbm: Int) = when {
    dbm >= -55 -> R.drawable.ic_antenna_bars_5
    dbm >= -65 -> R.drawable.ic_antenna_bars_4
    dbm >= -75 -> R.drawable.ic_antenna_bars_3
    dbm >= -85 -> R.drawable.ic_antenna_bars_2
    else -> R.drawable.ic_antenna_bars_1
}

@Composable
private fun Chip(text: String, color: Color = colors.dim) =
    Text(text, Modifier.clip(CircleShape).background(colors.line).padding(horizontal = 9.dp, vertical = 2.dp), color = color, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 1)
