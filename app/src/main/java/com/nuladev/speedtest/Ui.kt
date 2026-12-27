package com.nuladev.speedtest

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.State
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.abs

/** Material 3 colors, from the wallpaper (Android 12 and newer) or a [Palette]. [level] goes by 0 fast, 1 okay, 2 slow. */
class Colors(s: ColorScheme, val dark: Boolean, black: Boolean = false) {
    val bg = if (black) Color(0xFF000000) else s.surface
    val panel = s.surfaceContainer
    val ink = s.onSurface
    val dim = s.onSurfaceVariant
    val line = s.surfaceContainerHighest
    val accent = s.primary
    val onAccent = s.onPrimary
    /** Upload; download is [accent]. Some wallpapers give two almost equal colors, then it is pink. */
    val up = s.tertiary.let { t ->
        val apart = abs(t.red - s.primary.red) + abs(t.green - s.primary.green) + abs(t.blue - s.primary.blue)
        if (apart > 0.3f) t else if (dark) Color(0xFFFFB1C8) else Color(0xFF9C405F)
    }
    val selected = s.secondaryContainer
    val onSelected = s.onSecondaryContainer
    val okay = if (dark) Color(0xFFFFD37A) else Color(0xFF8A5A00)
    val danger = s.error
    val good = if (dark) Color(0xFF9BE3AE) else Color(0xFF1B6E3A)
    val level = listOf(accent, okay, danger)
}

private val LocalColors = staticCompositionLocalOf { Colors(darkColorScheme(), true) }
val colors: Colors @Composable get() = LocalColors.current

private val Sora = FontFamily(
    Font(R.font.sora_regular, FontWeight.Normal),
    Font(R.font.sora_medium, FontWeight.Medium),
    Font(R.font.sora_semibold, FontWeight.SemiBold),
)

@Composable
fun isDark() = when (App.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }

/** The colors of a theme; null = from the wallpaper */
@Composable
fun schemeOf(p: Palette?, dark: Boolean): ColorScheme {
    val context = LocalContext.current
    return remember(p, dark) {
        when {
            p != null -> p.scheme(dark)
            Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            else -> if (dark) darkColorScheme() else lightColorScheme()
        }
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isDark()
    val scheme = schemeOf(App.palette, dark)
    val black = dark && App.black
    val c = remember(scheme, black) { Colors(scheme, dark, black) }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalColors provides c,
            LocalContentColor provides c.ink,
            LocalTextStyle provides TextStyle(fontFamily = Sora, fontSize = 16.sp, lineHeight = 23.sp),
            content = content,
        )
    }
}

/** How much things swing past their place, from the Animations setting */
private val swing get() = when (App.motion) { 1 -> 1f; 3 -> 0.3f; else -> 0.6f }
fun <T> bouncy() = if (App.anim) spring<T>(dampingRatio = swing, stiffness = Spring.StiffnessMediumLow) else snap<T>()

/** Tappable with the shared press effect: shrinks a little and springs back, with a light buzz. */
@Composable
fun Modifier.press(label: String? = null, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && App.anim) 0.95f else 1f, bouncy(), label = "press")
    val view = LocalView.current
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, onClickLabel = label, role = role) {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
}

/** A big number, with its unit small next to it. */
@Composable
fun Num(value: String, unit: String = "", size: Int = 74, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) =
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(value, Modifier.alignByBaseline(), color = color, fontSize = size.sp, lineHeight = (size * 1.1f).sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.05f * size).sp, maxLines = 1)
        if (unit.isNotEmpty()) Text(unit, Modifier.alignByBaseline(), color = color, fontSize = 20.sp, maxLines = 1)
    }

@Composable
fun Title(text: String, modifier: Modifier = Modifier) = Text(text, modifier, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5f).sp)

/** The sentence that says what a screen found. */
@Composable
fun Say(text: String, modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(text, modifier, fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, textAlign = align)

@Composable
fun Small(text: String, modifier: Modifier = Modifier, color: Color = colors.dim, align: TextAlign? = null) =
    Text(text, modifier, color = color, fontSize = 14.sp, lineHeight = 20.sp, textAlign = align)

@Composable
fun Heading(text: String) = Text(text, Modifier.padding(top = 32.dp, bottom = 10.dp), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium)

@Composable
fun Ic(id: Int, size: Int = 23, color: Color = LocalContentColor.current) =
    Icon(painterResource(id), contentDescription = null, modifier = Modifier.size(size.dp), tint = color)

/** Rows under each other on soft backgrounds, with big corners around the whole group. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)), verticalArrangement = Arrangement.spacedBy(3.dp), content = content)

/** The space and the background of one row. */
@Composable
fun Modifier.cell(): Modifier = clip(RoundedCornerShape(8.dp)).background(colors.panel).padding(horizontal = 16.dp, vertical = 11.dp)

@Composable
fun Line(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().heightIn(min = 58.dp).cell(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically, content = content)

@Composable
fun Fact(name: String, value: String) = Line {
    Text(name, Modifier.weight(1f), color = colors.dim)
    Text(value, Modifier.widthIn(max = 220.dp), fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
}

@Composable
fun TwoLines(title: String, sub: String, modifier: Modifier = Modifier) = Column(modifier) {
    Text(title, fontWeight = FontWeight.Medium)
    Small(sub)
}

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(
        modifier.fillMaxWidth().press(onClick = onClick).clip(CircleShape).background(colors.accent).padding(16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = colors.onAccent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }

@Composable
fun TextButton2(text: String, icon: Int? = null, color: Color = colors.accent, onClick: () -> Unit) =
    Row(
        Modifier.fillMaxWidth().press(onClick = onClick).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Ic(icon, 19, color)
        Text(text, color = color, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }

/** The move of every pill: quick, with a small bounce at the end */
@Composable
fun slide(index: Int, stiffness: Float = 420f): State<Float> =
    animateFloatAsState(index.toFloat(), if (App.anim) spring(dampingRatio = swing, stiffness = stiffness) else snap(), label = "pill")

/** Draws the colored pill of a round track; it may be squeezed a little at the ends, but never leaves the track. */
fun DrawScope.pill(color: Color, from: Float, to: Float) {
    val l = from.coerceAtLeast(0f)
    val r = to.coerceAtMost(size.width)
    drawRoundRect(color, Offset(l, 0f), Size((r - l).coerceAtLeast(0f), size.height), CornerRadius(size.height / 2))
}

/**
 * Choices in a round track, like in the bus app: one colored pill slides to the chosen one, which gets half a place more room.
 * Tap a choice, or slide a finger along the track.
 */
@Composable
fun Tabs(options: List<String>, index: Int, modifier: Modifier = Modifier, enabled: Boolean = true, onPick: (Int) -> Unit) {
    val n = options.size
    val place = slide(index)
    val now by rememberUpdatedState(index)
    val enabledNow by rememberUpdatedState(enabled)
    val pick by rememberUpdatedState { i: Int -> if (enabled && i != index) onPick(i) }
    val c = colors
    val view = LocalView.current
    Box(modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp).clip(CircleShape).background(c.line).padding(4.dp)) {
        Row(
            Modifier.fillMaxWidth().height(48.dp)
                .drawBehind {
                    val unit = size.width / (n + 0.5f)
                    pill(c.accent, place.value * unit, (place.value + 1.5f) * unit)
                }
                .pointerInput(n) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val i = (change.position.x / size.width * n).toInt().coerceIn(0, n - 1)
                        if (enabledNow && i != now) { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); pick(i) }
                    }
                },
        ) {
            options.forEachIndexed { i, o ->
                val on = i == index
                val ink by animateColorAsState(if (on) c.onAccent else c.dim, if (App.anim) tween(200) else snap(), label = "pillText")
                Box(
                    Modifier.weight(1f).fillMaxHeight().semantics { selected = on }.press(role = Role.RadioButton) { pick(i) }
                        .graphicsLayer {
                            // The touch areas are equal; the words move to the middle of their real place
                            val p = place.value.coerceIn(0f, n - 1f)
                            val near = (1 - abs(i - p)).coerceAtLeast(0f)
                            val middle = i + 0.5f * (i - p).coerceIn(0f, 1f) + (1 + 0.5f * near) / 2
                            translationX = middle * size.width * n / (n + 0.5f) - (i + 0.5f) * size.width
                        },
                    contentAlignment = Alignment.Center,
                ) { Text(o, color = ink, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1) }
            }
        }
    }
}

/**
 * A thick slider with steps: slide a finger along it or tap a step, and the blob stretches and springs over there.
 * [names] stand under the steps; without them the chosen one is next to the title. [cell] draws a step in the given color.
 */
@Composable
fun Steps(title: String, about: String, names: List<String>, index: Int, under: Boolean = true, onPick: (Int) -> Unit, cell: @Composable (Int, Color) -> Unit) = Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
    val n = names.size
    val c = colors
    // One end of the blob is faster than the other, so it stretches on the way
    val fast = slide(index, 520f)
    val slow = slide(index, 230f)
    val now by rememberUpdatedState(index)
    val view = LocalView.current
    val pick by rememberUpdatedState { i: Int -> if (i != now) { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onPick(i) } }
    Row(Modifier.fillMaxWidth()) {
        Text(title, Modifier.weight(1f).alignByBaseline(), fontWeight = FontWeight.Medium)
        if (!under) Text(names.getOrElse(index) { "" }, Modifier.alignByBaseline(), color = c.accent, fontWeight = FontWeight.Medium)
    }
    if (about.isNotEmpty()) Small(about)
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).height(56.dp).clip(CircleShape).background(c.panel)
            .drawBehind {
                val step = size.width / n
                val gap = 4.dp.toPx()
                val from = (minOf(fast.value, slow.value) * step + gap).coerceIn(gap, size.width - step + gap)
                val to = ((maxOf(fast.value, slow.value) + 1) * step - gap).coerceIn(step - gap, size.width - gap)
                val tall = size.height - 2 * gap
                drawRoundRect(c.accent, Offset(from, gap), Size(to - from, tall), CornerRadius(tall / 2))
            }
            .pointerInput(n) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    pick((change.position.x / size.width * n).toInt().coerceIn(0, n - 1))
                }
            },
    ) {
        names.forEachIndexed { i, name ->
            val on = i == index
            val ink by animateColorAsState(if (on) c.onAccent else c.dim, if (App.anim) tween(180) else snap(), label = "step")
            val big = animateFloatAsState(if (on) 1.22f else 1f, bouncy(), label = "stepSize")
            Box(
                Modifier.weight(1f).fillMaxHeight().semantics { selected = on; contentDescription = name }.press(role = Role.RadioButton) { pick(i) }
                    .graphicsLayer { scaleX = big.value; scaleY = big.value },
                contentAlignment = Alignment.Center,
            ) { cell(i, ink) }
        }
    }
    // The steps above already say their names to screen readers
    if (under) Row(Modifier.fillMaxWidth().padding(top = 5.dp).clearAndSetSemantics { }) {
        names.forEachIndexed { i, name ->
            Text(
                // Seven long names are a little wider than their places, so they may use the space between them
                name, Modifier.weight(1f).let { if (n > 6) it.wrapContentWidth(unbounded = true) else it }, color = if (i == index) c.accent else c.dim, fontSize = if (n > 6) 10.5.sp else 11.5.sp, lineHeight = 15.sp,
                fontWeight = if (i == index) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 2,
            )
        }
    }
}

@Composable
fun Bar(part: Double, color: Color, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().padding(top = 8.dp).height(6.dp).clip(CircleShape).background(colors.line)) {
        Box(Modifier.fillMaxWidth(part.coerceIn(0.02, 1.0).toFloat()).fillMaxHeight().clip(CircleShape).background(color))
    }

/** A number with its name under it. */
@Composable
fun Stat(name: String, value: String, modifier: Modifier = Modifier, color: Color = colors.dim) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    Small(name, color = color, align = TextAlign.Center)
}

/** Advice: a heading in the color of how serious it is, and one line of help. */
@Composable
fun Tip(level: Int, title: String, text: String, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
    Text(title, color = colors.level[level], fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
    Text(text, Modifier.padding(top = 2.dp), color = colors.dim)
}

/** Ticks along a circle; angles in degrees, 0 = top. [length] says how long each one is (px), [color] its color. */
fun DrawScope.ticks(center: Offset, from: Float, to: Float, count: Int, inner: Float, width: Float, length: (Int) -> Float, color: (Int) -> Color) {
    for (i in 0..count) {
        val a = Math.toRadians((from + (to - from) * i / count).toDouble())
        val x = sin(a).toFloat()
        val y = -cos(a).toFloat()
        val r = inner + length(i)
        drawLine(color(i), Offset(center.x + inner * x, center.y + inner * y), Offset(center.x + r * x, center.y + r * y), width, StrokeCap.Round)
    }
}

/** Download and upload next to each other with the same size, each with its name and color. */
@Composable
fun BothSpeeds(down: Double, up: Double, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Column(Modifier.weight(1f)) {
        Text(tr("Download", "Preuzimanje"), color = colors.accent, fontWeight = FontWeight.Medium)
        Num(speed(down), unitName, 44)
    }
    if (up > 0) Column(Modifier.weight(1f)) {
        Text(tr("Upload", "Slanje"), color = colors.up, fontWeight = FontWeight.Medium)
        Num(speed(up), unitName, 44)
    }
}

/** "276 Download   31 Upload" on one line, for lists. [color] is for colored backgrounds. */
@Composable
fun SpeedLine(r: Result, color: Color? = null) {
    val down = color ?: colors.accent
    val up = color ?: colors.up
    Text(
        buildAnnotatedString {
            fun one(value: Double, name: String, c: Color) {
                withStyle(SpanStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold)) { append(speed(value)) }
                withStyle(SpanStyle(color = c, fontSize = 14.sp, fontWeight = FontWeight.Medium)) { append("\u00A0" + name) }
            }
            one(r.down, tr("Download", "Preuzimanje"), down)
            if (r.up > 0) { append("   "); one(r.up, tr("Upload", "Slanje"), up) }
        },
        color = color ?: colors.ink,
    )
}
