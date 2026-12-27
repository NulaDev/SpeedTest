package com.nuladev.speedtest

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** One stop on the way of a test. [level] is how good the part before it is: 0 good, 1 so-so, 2 bad. */
private class Stop(val icon: Int, val name: String, val sub: String, val level: Int = 0)

/** 0 good, 1 so-so, 2 bad. By Android's bars, because the same dBm means different things on LTE and 5G. */
fun mobileLevel(bars: Int) = if (bars < 0 || bars >= 3) 0 else if (bars == 2) 1 else 2
fun strength(level: Int) = when (level) { 0 -> tr("Strong", "Jak"); 1 -> tr("Fair", "Srednji"); else -> tr("Weak", "Slab") }

private fun stops(): List<Stop> {
    val phone = Radio.phoneName.ifEmpty { tr("Phone", "Telefon") }
    val failed = App.stage == Stage.FAILED && App.why != Engine.Why.OFFLINE
    val own = App.server
    // M-Lab picks the city itself, so it is known from the last such test
    val city = own?.let { tr(it.city, it.cityLocal) } ?: (listOfNotNull(App.result) + App.history).firstOrNull { it.city.isNotEmpty() && '(' !in it.city }?.city ?: "Server"
    val server = Stop(R.drawable.ic_server, city, own?.owner ?: "M-Lab", if (failed) 2 else 0)
    return when (App.net) {
        Net.WIFI -> {
            val known = Radio.freq > 0
            val level = if (known) signalLevel(Radio.rssi) else 0
            listOf(
                Stop(R.drawable.ic_device_mobile, phone, if (known) strength(level) else "Wi-Fi"),
                Stop(R.drawable.ic_router, tr("Router", "Ruter"), Radio.link(Net.WIFI).ifEmpty { "Wi-Fi" }, level),
                Stop(R.drawable.ic_world, App.provider.ifEmpty { tr("Provider", "Provajder") }, if (App.provider.isEmpty()) "Internet" else tr("Provider", "Provajder")),
                server,
            )
        }
        Net.MOBILE -> {
            val level = mobileLevel(Radio.mobileBars)
            listOf(
                Stop(R.drawable.ic_device_mobile, phone, if (Radio.mobileBars >= 0) strength(level) else tr("Mobile", "Mobilni")),
                Stop(R.drawable.ic_building_broadcast_tower, Radio.carrier.ifEmpty { tr("Carrier", "Operater") }, Radio.link(Net.MOBILE).ifEmpty { tr("Mobile data", "Mobilni") }, level),
                server,
            )
        }
        Net.OTHER -> listOf(Stop(R.drawable.ic_device_mobile, phone, ""), Stop(R.drawable.ic_world, "Internet", tr("Other network", "Druga mreža")), server)
        Net.NONE -> listOf(Stop(R.drawable.ic_device_mobile, phone, ""), Stop(R.drawable.ic_plug_connected_x, tr("No internet", "Nema interneta"), "", 2))
    }
}

/**
 * The way from the phone to the test server, as icons. During a test a light runs along it and each icon lights up as it passes:
 * back and forth for ping, toward the phone for download, away from it for upload. A weak part has a yellow or red line.
 */
@Composable
fun Way(modifier: Modifier = Modifier, onServer: () -> Unit, onInfo: () -> Unit) {
    val all = stops()
    val c = colors
    val stage = App.stage
    val moving = App.running && App.anim
    // Where the light is, a little outside both ends too, so it comes and goes softly
    val head = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(moving, stage) {
        if (!moving) return@LaunchedEffect
        var last = 0L
        // Goes on from where the light is, so it doesn't jump when the next part of the test starts
        val here = ((head.floatValue + 0.3f) / 1.6f).coerceIn(0f, 1f)
        var t = if (stage == Stage.DOWN) 1 - here else here
        while (true) withFrameNanos { now ->
            if (last != 0L) t = (t + ((now - last) / 1e9f).coerceAtMost(0.05f) / 1.5f) % 2f
            last = now
            val x = when (stage) {
                Stage.PING -> if (t < 1) t else 2 - t
                Stage.DOWN -> 1 - t % 1
                else -> t % 1
            }
            head.floatValue = -0.3f + 1.6f * x
        }
    }
    // 0 = everything lit, 1 = only where the light is
    val run = animateFloatAsState(if (moving) 1f else 0f, if (App.anim) tween(350) else snap(), label = "run")
    fun glow(at: Float): Float {
        val near = (1 - abs(head.floatValue - at) / 0.3f).coerceIn(0f, 1f)
        return 1 - run.value * (1 - near * near * (3 - 2 * near))
    }
    val lit by animateColorAsState(if (stage == Stage.UP) c.up else c.accent, if (App.anim) tween(300) else snap(), label = "lit")
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        all.forEachIndexed { i, s ->
            val at = i / (all.size - 1f)
            if (i > 0) Canvas(Modifier.weight(1f).padding(top = 13.dp).height(4.dp)) {
                val y = size.height / 2
                val color = if (s.level == 0) lit else c.level[s.level]
                drawLine(c.line, Offset(y, y), Offset(size.width - y, y), size.height, StrokeCap.Round)
                // As bright as the light is near, without steps
                val from = (i - 1) / (all.size - 1f)
                val shades = List(9) { k -> color.copy(alpha = glow(from + (at - from) * (0.15f + 0.7f * k / 8)).coerceAtLeast(if (s.level > 0) 0.6f else 0f)) }
                drawLine(Brush.horizontalGradient(shades, 0f, size.width), Offset(y, y), Offset(size.width - y, y), size.height, StrokeCap.Round)
            }
            val last = i == all.size - 1
            Column(
                Modifier.width(72.dp).press(label = if (last) tr("Choose the server", "Izaberite server") else tr("Show the connection", "Prikaži vezu"), onClick = if (last) onServer else onInfo),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.graphicsLayer { val g = 1 + 0.16f * run.value * glow(at); scaleX = g; scaleY = g }) {
                    Ic(s.icon, 30, c.dim.copy(alpha = 0.45f))
                    Box(Modifier.graphicsLayer { alpha = glow(at) }) { Ic(s.icon, 30, if (s.icon == R.drawable.ic_plug_connected_x) c.danger else lit) }
                }
                Text(s.name, Modifier.padding(top = 4.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (s.sub.isNotEmpty()) Text(s.sub, color = c.dim, fontSize = 12.5.sp, lineHeight = 16.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
