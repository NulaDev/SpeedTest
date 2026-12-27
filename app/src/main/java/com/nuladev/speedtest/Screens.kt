package com.nuladev.speedtest

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.pow
import kotlin.math.log10
import kotlin.math.exp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

@Composable
fun AppScreen() {
    if (!App.agreed) { Welcome(); return }
    // On every tab: if the screen turned off, the test would stop
    val view = LocalView.current
    val awake = App.running
    DisposableEffect(awake) {
        view.keepScreenOn = awake
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(enabled = App.tab == Tab.TEST && (App.stage == Stage.DONE || App.stage == Stage.FAILED)) { App.backToStart() }
    BackHandler(enabled = App.tab != Tab.TEST) { App.tab = Tab.TEST }
    Dissolve {
        Crossfade(App.tab, Modifier.fillMaxSize(), animationSpec = if (App.anim) tween(220) else snap(), label = "tab") { tab ->
            when (tab) {
                Tab.TEST -> TestScreen()
                Tab.WIFI -> WifiScreen()
                Tab.HISTORY -> HistoryScreen()
                Tab.SETTINGS -> SettingsScreen()
            }
        }
        Menu(Modifier.align(Alignment.BottomCenter))
    }
    LaunchedEffect(App.visible, App.net) { if (App.visible) { delay(1500); if (!App.running) Updater.look() } }
    if (Updater.offer && !App.running) UpdateSheet()
}

/**
 * Everything on screen. When the theme changes, a picture of the old screen lies on top of the new one and fades away,
 * so there is no flash in between and the slow first frame stays hidden.
 */
@Composable
private fun Dissolve(content: @Composable BoxScope.() -> Unit) {
    val change = App.lookChange
    val layer = rememberGraphicsLayer()
    var old by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(change) {
        if (change != null) {
            // Wait until the screen was drawn into [layer]
            repeat(2) { withFrameNanos { } }
            val picture = runCatching { layer.toImageBitmap() }.getOrNull()
            fade.snapTo(1f)
            old = picture
            withFrameNanos { }
            change()
            App.lookChange = null
        } else if (old != null) {
            repeat(2) { withFrameNanos { } }
            fade.animateTo(0f, tween(320))
            old = null
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().drawWithContent {
                if (App.lookChange != null) {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                } else drawContent()
            }.background(colors.bg),
            content = content,
        )
        old?.let { picture -> Canvas(Modifier.fillMaxSize()) { drawImage(picture, alpha = fade.value) } }
    }
}

/** Empty space at the end of every screen, so the last row can be scrolled above the floating menu. */
@Composable
fun MenuSpace() = Spacer(Modifier.navigationBarsPadding().height(118.dp))

/** Height of the start button with the space under it */
private const val START_ROOM = 68

/** Starts, stops and repeats the test. Always in the same place, also while the results are scrolled. */
@Composable
private fun StartButton(active: Boolean) {
    val run = App.running
    val stage = App.stage
    val back by animateColorAsState(if (run) colors.selected else colors.accent, if (App.anim) tween(220) else snap(), label = "startBack")
    val c = if (run) colors.onSelected else colors.onAccent
    // Rounder at rest, squarer while the test runs
    val corner by animateFloatAsState(if (run) 18f else 29f, bouncy(), label = "corner")
    Row(
        Modifier.fillMaxWidth().press { if (active) App.go() }.clip(RoundedCornerShape(corner.coerceAtLeast(0f).dp)).background(back).height(58.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Ic(if (run) R.drawable.ic_player_stop else if (stage == Stage.IDLE) R.drawable.ic_player_play else R.drawable.ic_refresh, 24, c)
        Text(
            when {
                run -> tr("Stop", "Zaustavi")
                stage == Stage.DONE -> tr("Test again", "Testiraj ponovo")
                stage == Stage.FAILED -> tr("Try again", "Pokušaj ponovo")
                else -> tr("Start test", "Pokreni test")
            },
            color = c, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
    }
}

/** The floating menu, on the Test tab with the start button above it; what scrolls behind it fades out. */
@Composable
private fun Menu(modifier: Modifier) = Column(
    modifier.fillMaxWidth()
        .background(Brush.verticalGradient(listOf(colors.bg.copy(alpha = 0f), colors.bg), 0f, 44 * LocalDensity.current.density))
        .navigationBarsPadding().padding(start = 14.dp, end = 14.dp, top = 34.dp, bottom = 12.dp),
) {
    val show = App.tab == Tab.TEST
    val part by animateFloatAsState(if (show) 1f else 0f, if (App.anim) tween(220) else snap(), label = "start")
    if (part > 0.01f) Box(Modifier.fillMaxWidth().height((START_ROOM * part).dp).graphicsLayer { alpha = part }) { StartButton(show) }
    val tabs = listOf(
        Triple(Tab.TEST, R.drawable.ic_gauge, tr("Test", "Test")),
        Triple(Tab.WIFI, R.drawable.ic_wifi, "Wi-Fi"),
        Triple(Tab.HISTORY, R.drawable.ic_chart_line, tr("History", "Istorija")),
        Triple(Tab.SETTINGS, R.drawable.ic_settings, tr("Settings", "Podešavanja")),
    )
    val place = slide(tabs.indexOfFirst { it.first == App.tab })
    val fill = colors.accent
    Box(Modifier.fillMaxWidth().clip(CircleShape).background(colors.panel).padding(6.dp)) {
        Row(Modifier.fillMaxWidth().drawBehind {
            val slot = size.width / tabs.size
            pill(fill, place.value * slot, (place.value + 1) * slot)
        }) {
            tabs.forEach { (tab, icon, name) ->
                val on = App.tab == tab
                val c by animateColorAsState(if (on) colors.onAccent else colors.dim, if (App.anim) tween(200) else snap(), label = "menu")
                Column(
                    Modifier.weight(1f).semantics { selected = on }.press(role = Role.Tab) { App.tab = tab }.padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Ic(icon, 24, c)
                    Text(name, Modifier.padding(top = 1.dp), color = c, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

// ---- first start

private const val PRIVACY = "https://www.measurementlab.net/privacy/"

@Composable
private fun openPrivacy(): () -> Unit {
    val context = LocalContext.current
    return { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY))) } }
}

@Composable
private fun aboutMlab() = tr("Tests use free servers from M-Lab, a research project, unless you choose another one.", "Testovi koriste besplatne servere istraživačkog projekta M-Lab, osim ako izaberete drugi.")

@Composable
private fun aboutIp() = tr(
    "M-Lab publishes every test, including your IP address. This app doesn’t send your name or location.",
    "M-Lab javno objavljuje svaki test, uključujući vašu IP adresu. Ova aplikacija ne šalje vaše ime ni lokaciju.",
)

/** The app icon, big; the shape turns slowly behind the gauge. Same drawing and colors as `ic_fg.xml`. */
@Composable
private fun Cookie(modifier: Modifier) {
    val turn = if (App.anim) rememberInfiniteTransition(label = "cookie").animateFloat(0f, 360f, infiniteRepeatable(tween(40_000, easing = LinearEasing)), label = "turn") else null
    val shape = remember { Path() }
    Canvas(modifier) {
        // The icon is about 60 units wide
        val k = size.minDimension / 60
        shape.rewind()
        for (i in 0 until 180) {
            val a = i * 2 * PI / 180
            val r = 28 * k * (1 + 0.065 * cos(9 * a))
            val x = (center.x + r * sin(a)).toFloat()
            val y = (center.y - r * cos(a)).toFloat()
            if (i == 0) shape.moveTo(x, y) else shape.lineTo(x, y)
        }
        shape.close()
        rotate(turn?.value ?: 0f, center) { drawPath(shape, Color(0xFF006399)) }
        val c = Offset(center.x, center.y + 3 * k)
        val r = 14.5f * k
        drawArc(Color(0xFFFFFFFF), 158f, 224f, false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = Stroke(5.4f * k, cap = StrokeCap.Round))
        drawLine(Color(0xFFFFB4A2), c, Offset(c.x + 5 * k, c.y - 6.4f * k), 6.2f * k, StrokeCap.Round)
    }
}

@Composable
private fun Welcome() = Column(Modifier.fillMaxSize().background(colors.bg).systemBarsPadding().padding(20.dp)) {
    Tabs(listOf("English", "Srpski"), App.lang) { App.lang = it }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Cookie(Modifier.padding(top = 26.dp, bottom = 22.dp).widthIn(max = 250.dp).fillMaxWidth(0.66f).aspectRatio(1f).align(Alignment.CenterHorizontally))
        Text(tr("See how fast your internet really is", "Saznajte koliko je vaš internet zaista brz"), fontSize = 31.sp, lineHeight = 38.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.8f).sp)
        Spacer(Modifier.height(12.dp))
        Text(aboutMlab(), color = colors.dim)
        Spacer(Modifier.height(10.dp))
        Text(aboutIp())
    }
    MainButton(tr("I agree, continue", "Slažem se, nastavi"), Modifier.padding(top = 12.dp)) { App.agreed = true }
    TextButton2(tr("Read M-Lab’s privacy policy", "Pročitajte M-Lab politiku privatnosti"), onClick = openPrivacy())
}

// ---- the dial

/** Reads [value] again about 30 times a second while it is on screen. Read the result inside a drawing, so only that is redone. */
@Composable
fun ticking(value: () -> Float): State<Float> {
    val now = remember { mutableFloatStateOf(value()) }
    LaunchedEffect(Unit) {
        while (true) {
            // Screen frames stop in the background, so this does too
            withFrameNanos { now.floatValue = value() }
            delay(25)
        }
    }
    return now
}

@Composable
private fun wavePhase(on: Boolean): State<Float>? = if (on && App.anim) rememberInfiniteTransition(label = "wave").animateFloat(
    0f, 6 * PI.toFloat(), infiniteRepeatable(tween(4900, easing = LinearEasing), RepeatMode.Restart), label = "phase",
) else null

/** Draws one of the looks from Faces.kt. */
@Composable
fun Face(style: FaceStyle, modifier: Modifier, data: () -> FaceData) {
    val context = LocalContext.current
    val c = colors
    val big = remember { ResourcesCompat.getFont(context, R.font.sora_semibold) }
    val small = remember { ResourcesCompat.getFont(context, R.font.sora_regular) }
    val pen = remember(c) { ComposePen(c, big, small) }
    Canvas(modifier) {
        pen.scope = this
        drawFace(pen, style, data(), size.width, size.height)
    }
}

/** Kept between frames, with one path that is filled again each time, so a running test leaves little to clean up. */
private class ComposePen(private val c: Colors, private val big: android.graphics.Typeface?, private val small: android.graphics.Typeface?) : Pen {
    lateinit var scope: DrawScope
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER }
    private val path = Path()
    override var up = false
    private val main get() = if (up) c.up else c.accent
    private fun path(p: FloatArray): Path {
        path.rewind()
        for (i in 0 until p.size / 2) if (i == 0) path.moveTo(p[0], p[1]) else path.lineTo(p[2 * i], p[2 * i + 1])
        return path
    }
    override fun line(points: FloatArray, width: Float, alpha: Float) =
        scope.drawPath(path(points), main.copy(alpha = alpha), style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    override fun fill(points: FloatArray, alpha: Float) = scope.drawPath(path(points).apply { close() }, main.copy(alpha = alpha))
    override fun circle(x: Float, y: Float, r: Float, alpha: Float, plain: Boolean) = scope.drawCircle((if (plain) c.ink else main).copy(alpha = alpha), r, Offset(x, y))
    override fun text(s: String, x: Float, y: Float, size: Float, bold: Boolean, alpha: Float, hero: Boolean, tint: Boolean) {
        paint.typeface = if (bold) big else small
        // Thin digits look better a little closer together
        paint.letterSpacing = if (bold) -0.05f else 0f
        paint.textSize = size
        paint.color = (if (hero) c.onAccent else if (tint) main else c.ink).copy(alpha = alpha).toArgb()
        scope.drawContext.canvas.nativeCanvas.drawText(s, x, y, paint)
    }
    override fun clip(points: FloatArray, draw: () -> Unit) = scope.clipPath(path(points).apply { close() }) { draw() }
}

/** What the dial shows right now. It moves a little on every frame toward what the test measured, and never jumps. */
private class Live {
    /** Speeds as log10(1 + Mbps), so slow and fast ones move alike */
    var down by mutableFloatStateOf(0f)
    var up by mutableFloatStateOf(0f)
    var turn by mutableFloatStateOf(0f)
    var wave by mutableFloatStateOf(0f)
    var phase by mutableFloatStateOf(0f)
    /** The words belong to this stage; they fade out before they change to the next one */
    var words by mutableStateOf(App.stage)
    var fade by mutableFloatStateOf(1f)
    private var downLead = 0f
    private var upLead = 0f
    init { jump() }

    private fun downGoal() = if (App.stage == Stage.DOWN || App.stage == Stage.UP || App.stage == Stage.DONE) log10(1 + App.liveDown).toFloat() else 0f
    private fun upGoal() = if (App.stage == Stage.UP || App.stage == Stage.DONE) log10(1 + App.liveUp).toFloat() else 0f
    private fun turnGoal() = if (App.stage == Stage.UP || App.stage == Stage.DONE) 1f else 0f

    /** Straight to the end, for when animations are off */
    fun jump() {
        down = downGoal(); up = upGoal(); downLead = down; upLead = up; turn = turnGoal(); wave = 0f
        words = App.stage; fade = 1f
    }

    /** One frame, [dt] seconds after the last one. False when everything stands still. */
    fun step(dt: Float): Boolean {
        fun near(now: Float, goal: Float, slow: Float): Float = if (abs(goal - now) < 0.0008f * maxOf(1f, abs(goal))) goal else now + (goal - now) * (1 - exp(-dt / slow))
        val stage = App.stage
        val run = App.running
        // Twice in a row: it also starts gently, not only stops gently
        downLead = near(downLead, downGoal(), 0.14f)
        upLead = near(upLead, upGoal(), 0.16f)
        down = near(down, downLead, 0.14f)
        up = near(up, upLead, 0.16f)
        turn = near(turn, turnGoal(), 0.3f)
        wave = near(wave, if (run) 1f else 0f, 0.3f)
        phase = (phase + dt * 3.85f * wave) % (6 * PI.toFloat())
        if (words != stage) {
            fade -= dt / 0.1f
            if (fade <= 0f) { fade = 0f; words = stage }
        } else if (fade < 1f) fade = (fade + dt / 0.2f).coerceAtMost(1f)
        return run || words != stage || fade < 1f || down != downGoal() || up != upGoal() || turn != turnGoal() || wave != 0f
    }
}

@Composable
private fun Dial() {
    val stage = App.stage
    val live = remember { Live() }
    val anim = App.anim
    LaunchedEffect(stage, anim) {
        if (!anim) while (true) {
            live.jump()
            if (!App.running) break
            delay(150)
        } else {
            var last = 0L
            do {
                val more = withFrameNanos { t ->
                    val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.05f)
                    last = t
                    live.step(dt)
                }
            } while (more)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // Every style gets the same height, so the screen doesn't jump
        val tall = (maxWidth * 0.78f).coerceAtMost(340.dp)
        Box(Modifier.width(tall * 0.96f).height(tall).semantics {
            // The numbers are drawn, so screen readers get them here
            if (stage == Stage.DONE) liveRegion = LiveRegionMode.Polite
            if (stage == Stage.DONE) contentDescription = tr("Download", "Preuzimanje") + " ${speed(App.liveDown)} $unitName" + if (App.liveUp > 0) ", " + tr("Upload", "Slanje") + " ${speed(App.liveUp)} $unitName" else ""
        }) {
            Face(App.face, Modifier.fillMaxSize()) {
                val words = live.words
                val still = words == Stage.IDLE || words == Stage.FAILED
                val ping = words == Stage.PING
                val isUp = words == Stage.UP
                fun mbps(l: Float) = 10.0.pow(l.toDouble()) - 1
                val quick = if (still) App.kind == 1 else App.quick
                val both = words == Stage.DONE && !quick
                FaceData(
                    (live.down / 3).coerceIn(0f, 1f), (live.up / 3).coerceIn(0f, 1f),
                    if (ping) "Ping" else if (isUp) tr("Upload", "Slanje") else tr("Download", "Preuzimanje"),
                    if (ping) (if (App.livePing > 0) ms(App.livePing).removeSuffix(" ms") else "…") else if (still) "0" else speed(if (words == Stage.DONE) App.liveDown else mbps(if (isUp) live.up else live.down)),
                    if (ping) "ms" else unitName, live.phase, live.wave, live.turn,
                    tr("Download", "Preuzimanje"), tr("Upload", "Slanje"), isUp,
                    idle = still,
                    quick = quick,
                    downDone = if (both || isUp) speed(App.liveDown) else "", upDone = if (both) speed(App.liveUp) else "",
                    fade = live.fade,
                )
            }
        }
    }
}

fun faceName(f: FaceStyle) = when (f) {
    FaceStyle.LIQUID -> tr("Liquid", "Tečnost")
    FaceStyle.EQUALIZER -> tr("Equalizer", "Ekvilajzer")
    FaceStyle.SPACE -> tr("Space", "Svemir")
    FaceStyle.BUBBLES -> tr("Bubbles", "Mehurići")
    FaceStyle.FLOWER -> tr("Flower", "Cvet")
    FaceStyle.DOTS -> tr("Dots", "Tačkice")
    FaceStyle.WAVES -> tr("Waves", "Talasi")
}

private val FACES = FaceStyle.entries

/** The chosen look with a pretend test; it wobbles when the look or the colors change. */
@Composable
private fun Preview() {
    val phase = wavePhase(true)
    val from = remember { SystemClock.elapsedRealtime() }
    // 7 seconds of test, then 2 seconds finished
    val at = if (App.anim) ticking { ((SystemClock.elapsedRealtime() - from) % 9000) / 7000f } else null
    val unit = unitName
    val picture = remember(unit, App.lang) { demoFace(0.62f, 1f, "", "", unit) { speed(it) } }
    val size = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(App.face to App.palette, isDark(), App.motion) {
        if (first) { first = false; return@LaunchedEffect }
        if (App.anim) { size.snapTo(0.84f); size.animateTo(1f, bouncy()) } else size.snapTo(1f)
    }
    Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
        Face(App.face, Modifier.width(174.dp).height(180.dp).graphicsLayer {
            scaleX = size.value; scaleY = size.value
            rotationZ = (size.value - 1) * 40
        }) { if (at != null) demoFace(at.value, phase?.value ?: 0f, "", "", unit) { speed(it) } else picture }
    }
}

// ---- Test

@Composable
private fun TestScreen() {
    val stage = App.stage
    val r = App.result
    var info by remember { mutableStateOf(false) }
    var servers by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf<Result?>(null) }
    var open by remember { mutableStateOf<Result?>(null) }
    val scroll = rememberScrollState()
    // Back to the top when a test starts
    LaunchedEffect(App.running) { if (App.running) scroll.animateScrollTo(0) }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(scroll)) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Way(Modifier.padding(top = 20.dp, bottom = 14.dp), onServer = { if (!App.running) servers = true }) { info = true }
            // Stays in place during a test, so nothing jumps; it can't be changed then
            Tabs(
                listOf(tr("Full", "Ceo"), tr("Quick", "Brzi")), App.kind,
                Modifier.alpha(if (App.running) 0.4f else 1f).padding(bottom = 8.dp), enabled = !App.running,
            ) { App.kind = it }
        }
        Dial()
        Column(Modifier.padding(horizontal = 20.dp)) {
            val sentence = when (stage) {
                Stage.PING -> tr("Finding the closest server", "Tražim najbliži server")
                Stage.DOWN -> tr("Measuring download", "Merim preuzimanje")
                Stage.UP -> tr("Measuring upload", "Merim slanje")
                Stage.FAILED -> when (App.why) {
                    Engine.Why.OFFLINE -> tr("You’re not connected to the internet", "Niste povezani na internet")
                    Engine.Why.LIMIT -> tr("No free test server right now", "Trenutno nema slobodnog servera za test")
                    Engine.Why.SERVER -> tr("The test server didn’t answer", "Server za test nije odgovorio")
                }
                // Before a test the switch says enough, and after it the answers do
                else -> ""
            }
            if (sentence.isNotEmpty()) Crossfade(sentence, Modifier.fillMaxWidth().padding(top = 10.dp), if (App.anim) tween(260) else snap(), label = "sentence") {
                Say(it, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, TextAlign.Center)
            }
            // Apart from the text above, so screen readers don't read every second
            if (App.running) {
                val left = ticking { App.secondsLeft().toFloat() }.value.toInt().coerceAtLeast(1)
                Text(tr("At most $left s left", "Najviše još $left s"), Modifier.fillMaxWidth(), color = colors.dim, textAlign = TextAlign.Center)
            }
            when (stage) {
                Stage.IDLE -> App.history.firstOrNull()?.let { last -> LastTest(last) { open = last } }
                Stage.FAILED -> {
                    Text(
                        when (App.why) {
                            Engine.Why.OFFLINE -> tr("Turn on Wi-Fi or mobile data, then try again.", "Uključite Wi-Fi ili mobilni internet, pa pokušajte ponovo.")
                            Engine.Why.LIMIT -> tr(
                                "M-Lab is full, or you used all 40 tests for today. Your internet may be fine.",
                                "M-Lab je zauzet ili ste iskoristili svih 40 testova za danas. Vaš internet je možda u redu.",
                            )
                            Engine.Why.SERVER -> tr("Your internet may be fine. Wait a moment and try again.", "Vaš internet je možda u redu. Sačekajte malo i pokušajte ponovo.")
                        },
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 18.dp), textAlign = TextAlign.Center,
                    )
                    if (App.why != Engine.Why.OFFLINE) Group(Modifier.padding(top = 18.dp)) {
                        LinkRow(R.drawable.ic_server, tr("Choose another server", "Izaberite drugi server"), tr("For example in Belgrade", "Na primer u Beogradu")) { servers = true }
                    }
                }
                else -> {
                    if (stage == Stage.DONE && r != null) Answers(r)
                    Row(Modifier.fillMaxWidth().padding(top = 20.dp)) {
                        Stat("Ping", if (App.livePing > 0) ms(App.livePing) else "–", Modifier.weight(1f))
                        if (stage == Stage.DONE) Stat(tr("Busy ping", "Pod opterećenjem"), r?.busyPing?.takeIf { it > 0 }?.let { ms(it) } ?: "–", Modifier.weight(1f))
                    }
                }
            }
            if (stage == Stage.DONE && r != null) Details(r) { share = r }
            MenuSpace()
            Spacer(Modifier.height(START_ROOM.dp))
        }
    }

    LaunchedEffect(App.visible, App.net) { if (App.visible) App.lookUpProvider() }
    LaunchedEffect(App.visible) { if (App.visible) Radio.readName(); while (App.visible) { Radio.look(); delay(2000) } }
    if (info) Sheet({ info = false }) { close ->
        Say(tr("Your connection", "Vaša veza"))
        ConnectionFacts(Modifier.padding(top = 8.dp))
        MainButton(tr("Close", "Zatvori"), Modifier.padding(top = 10.dp), close)
    }
    if (servers) Sheet({ servers = false }) { close ->
        Say(tr("Test server", "Server za test"))
        Text(tr("Closer servers usually show your real speed better.", "Bliži serveri obično bolje pokazuju vašu pravu brzinu."), color = colors.dim)
        Group(Modifier.padding(top = 8.dp)) {
            ServerRow(tr("Automatic", "Automatski"), tr("M-Lab, the closest one. Up to 40 tests a day.", "M-Lab, najbliži. Do 40 testova dnevno."), App.server == null) { App.server = null; close() }
            LIBRE.forEach { x -> ServerRow(tr(x.city, x.cityLocal), "LibreSpeed, " + x.owner, App.server === x) { App.server = x; close() } }
        }
        Small(tr("The server’s owner sees your IP address. LibreSpeed servers are run by volunteers, so one may be off sometimes.", "Vlasnik servera vidi vašu IP adresu. LibreSpeed servere održavaju volonteri, pa neki ponekad ne radi."), Modifier.padding(top = 10.dp))
        TextButton2(tr("Close", "Zatvori"), onClick = close)
    }
    if (App.ask) Sheet({ App.ask = false }) { close ->
        Say(tr("Test on mobile data?", "Testirati na mobilnom internetu?"))
        val most = LIMITS[App.limit]
        Text(
            if (most > 0) tr("This test stops at about $most MB. You can change that in Settings.", "Ovaj test staje na oko $most MB. To možete promeniti u podešavanjima.")
            else if (App.kind == 1) tr("On fast 5G, one quick test can use 300 MB or more.", "Na brzom 5G, jedan brzi test može da potroši 300 MB ili više.")
            else tr("On fast 5G, one test can use 500 MB or more. The quick one uses less.", "Na brzom 5G, jedan test može da potroši 500 MB ili više. Brzi troši manje."),
        )
        val used = Usage.now.mobile
        if (used > 0) Text(tr("This month your tests used ${dataText(used)} of mobile data.", "Ovog meseca su testovi potrošili ${dataText(used)} mobilnih podataka."), color = colors.accent, fontWeight = FontWeight.Medium)
        var never by remember { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp).semantics { toggleableState = ToggleableState(never) }.press(role = Role.Checkbox) { never = !never }.heightIn(min = 52.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            val shape = RoundedCornerShape(8.dp)
            Box(
                Modifier.width(26.dp).height(26.dp).clip(shape).background(if (never) colors.accent else colors.bg).border(2.dp, if (never) colors.accent else colors.dim, shape),
                contentAlignment = Alignment.Center,
            ) { if (never) Ic(R.drawable.ic_check, 20, colors.onAccent) }
            TwoLines(tr("Don’t show this again", "Ne prikazuj više"), tr("You can turn it back on in Settings", "Možete ponovo uključiti u podešavanjima"), Modifier.weight(1f))
        }
        MainButton(tr("Test anyway", "Ipak testiraj"), Modifier.padding(top = 8.dp)) { if (never) App.warn = false; close(); App.runTest() }
        TextButton2(tr("Close", "Zatvori"), onClick = close)
    }
    share?.let { ShareSheet(it) { share = null } }
    open?.let { ResultSheet(it, { open = null }) { x -> open = null; share = x } }
}

@Composable
private fun ServerRow(name: String, sub: String, on: Boolean, onClick: () -> Unit) = Line(Modifier.semantics { selected = on }.press(role = Role.RadioButton, onClick = onClick)) {
    Ic(R.drawable.ic_server, 26, if (on) colors.accent else colors.dim)
    TwoLines(name, sub, Modifier.weight(1f))
    if (on) Ic(R.drawable.ic_check, 24, colors.accent)
}

/** One quiet line under the empty look; tap it for everything about that test. */
@Composable
private fun LastTest(last: Result, onClick: () -> Unit) =
    Column(Modifier.fillMaxWidth().press(onClick = onClick).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SpeedLine(last)
        Small(tr("Last test, ", "Poslednji test, ") + whenText(last.time), Modifier.padding(top = 2.dp))
    }

@Composable
private fun ColumnScope.Details(r: Result, onShare: () -> Unit) {
    if (r.busyPing > 0) {
        Heading(tr("When others download", "Kad drugi preuzimaju"))
        Text(tr("Ping goes from ${ms(r.ping)} to ${ms(r.busyPing)}.", "Ping se menja sa ${ms(r.ping)} na ${ms(r.busyPing)}."), color = colors.dim)
        Text(
            when (r.busyLevel) {
                0 -> tr("Calls and games stay smooth.", "Pozivi i igre rade glatko.")
                1 -> tr("Calls and games may stutter.", "Pozivi i igre mogu da seckaju.")
                else -> tr("Calls and games will lag.", "Pozivi i igre će kasniti.")
            },
            color = colors.level[r.busyLevel], fontWeight = FontWeight.Medium,
        )
    }

    Heading(tr("More", "Još"))
    Group {
        Fact(tr("Connection", "Veza"), connection(r.net, r.link))
        Fact(tr("Jitter", "Džiter"), ms(r.jitter))
        App.usual(r)?.let { Fact(tr("Your usual on ", "Uobičajeno: ") + netName(r.net), "${speed(it)} $unitName") }
        Fact(tr("Data used", "Potrošeno podataka"), megabytes(r.bytes))
        if (r.city.isNotEmpty()) Fact(tr("Server", "Server"), serverText(r.city))
    }
    TextButton2(tr("Share result", "Podeli rezultat"), R.drawable.ic_share, onClick = onShare)
}

/** Comes in softly instead of popping up */
@Composable
private fun Modifier.appear(): Modifier {
    val a = remember { Animatable(if (App.anim) 0f else 1f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(400)) }
    return graphicsLayer { alpha = a.value; translationY = (1 - a.value) * 24 }
}

/** Right under a result: is it faster or slower than usual, and what is it good enough for. */
@Composable
private fun ColumnScope.Answers(r: Result) {
    val part = App.usual(r)?.takeIf { it > 0 }?.let { r.down / it - 1 }
    // About the same isn't worth a word
    if (part != null && abs(part) >= 0.1) {
        val percent = (abs(part) * 100).roundToInt()
        Text(
            if (part > 0) tr("$percent% faster than usual", "$percent% brže nego obično") else tr("$percent% slower than usual", "$percent% sporije nego obično"),
            Modifier.align(Alignment.CenterHorizontally).appear().padding(top = 10.dp).clip(CircleShape).background(colors.panel).padding(horizontal = 18.dp, vertical = 8.dp),
            color = if (part > 0) colors.good else colors.okay, fontWeight = FontWeight.Medium,
        )
    }
    Row(Modifier.fillMaxWidth().appear().padding(top = 18.dp)) {
        Answer(R.drawable.ic_movie, "4K video", r.down >= 25)
        // A quick test doesn't measure the upload
        if (r.up > 0) Answer(R.drawable.ic_video, tr("Calls", "Pozivi"), r.down >= 4 && r.up >= 3 && r.ping < 80)
        Answer(R.drawable.ic_device_gamepad_2, tr("Games", "Igre"), r.ping < 50 && r.jitter < 15)
        if (r.up > 0) Answer(R.drawable.ic_cloud_upload, tr("Big files", "Veliki fajlovi"), r.up >= 20)
    }
}

@Composable
private fun RowScope.Answer(icon: Int, name: String, ok: Boolean) {
    val c = if (ok) colors.good else colors.danger
    val said = name + ": " + if (ok) tr("works well", "radi dobro") else tr("will struggle", "teško")
    Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = said }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            Ic(icon, 32, c)
            // Not only the color: a check or a cross in the corner
            Box(Modifier.align(Alignment.BottomEnd).graphicsLayer { translationX = 9 * density; translationY = 5 * density }.clip(CircleShape).background(colors.bg).padding(1.dp)) {
                Ic(if (ok) R.drawable.ic_check else R.drawable.ic_x, 17, c)
            }
        }
        Text(name, Modifier.padding(top = 6.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

// ---- History

@Composable
private fun HistoryScreen() {
    var view by remember { mutableIntStateOf(0) }
    var filter by remember { mutableIntStateOf(0) }
    var data by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Result?>(null) }
    var share by remember { mutableStateOf<Result?>(null) }
    val list = remember(App.history, filter) { App.history.filter { filter == 0 || it.net == (if (filter == 1) Net.WIFI else Net.MOBILE) } }
    // 0 today, 1 yesterday, 2 earlier. Worked out once, not again for every row while scrolling.
    val groups = remember(list, App.visible) { list.map { daysAgo(it.time).coerceAtMost(2) } }
    val side = Modifier.padding(horizontal = 20.dp)
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Column(side) {
                Title(tr("History", "Istorija"), Modifier.padding(top = 14.dp))
                Tabs(listOf(tr("Results", "Rezultati"), tr("Insights", "Uvidi")), view, Modifier.padding(top = 10.dp)) { view = it }
                if (view == 1) { Insights(); return@Column }
                if (Usage.months.isNotEmpty()) DataCard { data = true }
                if (list.isNotEmpty()) {
                    Text(tr("Average", "Prosek"), Modifier.padding(top = 14.dp), color = colors.dim)
                    BothSpeeds(list.map { it.down }.average(), list.map { it.up }.filter { it > 0 }.let { if (it.isEmpty()) 0.0 else it.average() })
                }
            }
            if (view == 0) {
                if (list.size >= 3) HistoryLine(list.take(20).reversed())
                Tabs(listOf(tr("All", "Sve"), "Wi-Fi", tr("Mobile", "Mobilni")), filter, side.padding(top = 10.dp)) { filter = it }
                if (list.isEmpty()) Text(tr("No tests saved here yet.", "Ovde još nema sačuvanih testova."), side.padding(top = 24.dp), color = colors.dim)
            }
        }
        if (view == 0) itemsIndexed(list) { i, r ->
            val group = groups[i]
            val before = groups.getOrNull(i - 1)
            Column(side) {
                if (group != before) Heading(when (group) { 0 -> tr("Today", "Danas"); 1 -> tr("Yesterday", "Juče"); else -> tr("Earlier", "Ranije") })
                val after = groups.getOrNull(i + 1)
                val a = if (group != before) 26.dp else 8.dp
                val b = if (group != after) 26.dp else 8.dp
                Line(Modifier.padding(bottom = 3.dp).press { open = r }.clip(RoundedCornerShape(topStart = a, topEnd = a, bottomEnd = b, bottomStart = b))) {
                    Column(Modifier.weight(1f)) {
                        SpeedLine(r)
                        Small(
                            (if (group < 2) clock(r.time) else date(r.time).dropLast(6) + ", " + clock(r.time)) + ", " + r.link.ifEmpty { netName(r.net) } +
                                if (r.auto) tr(", automatic", ", automatski") else if (r.up <= 0) tr(", quick", ", brzi") else "",
                        )
                    }
                }
            }
        }
        item { MenuSpace() }
    }
    open?.let { ResultSheet(it, { open = null }) { x -> open = null; share = x } }
    share?.let { ShareSheet(it) { share = null } }
    if (data) Sheet({ data = false }) { close ->
        Say(tr("Data used by tests", "Potrošnja testova"))
        Usage.months.forEach { m ->
            Text(monthText(m.month), Modifier.padding(top = 12.dp, bottom = 6.dp), color = colors.accent, fontWeight = FontWeight.Medium)
            Group {
                Fact(tr("Mobile, tests: ", "Mobilni, testova: ") + m.mobileTests, dataText(m.mobile))
                Fact(tr("Wi-Fi, tests: ", "Wi-Fi, testova: ") + m.wifiTests, dataText(m.wifi))
            }
        }
        Small(tr("Counted since version 0.20.0, also stopped and failed tests.", "Računa se od verzije 0.20.0, i zaustavljeni i neuspeli testovi."), Modifier.padding(top = 8.dp))
        MainButton(tr("Close", "Zatvori"), Modifier.padding(top = 12.dp), close)
    }
}

/** What the tests used this month; opens the earlier months. */
@Composable
private fun DataCard(onClick: () -> Unit) {
    val m = Usage.now
    val all = (m.mobile + m.wifi).coerceAtLeast(1).toDouble()
    Column(Modifier.fillMaxWidth().padding(top = 14.dp).press(onClick = onClick).clip(RoundedCornerShape(26.dp)).background(colors.panel).padding(horizontal = 18.dp, vertical = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Ic(R.drawable.ic_chart_bar, 26, colors.accent)
            TwoLines(tr("Data used this month", "Potrošeno ovog meseca"), tr("Only the tests, ", "Samo testovi, ") + monthText(m.month).substringBefore(' ').lowercase().let { if (App.lang == 0) it.replaceFirstChar { c -> c.uppercase() } else it }, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Used(dataText(m.mobile), tr("Mobile, tests: ", "Mobilni, testova: ") + m.mobileTests, m.mobile / all, colors.accent)
            Used(dataText(m.wifi), tr("Wi-Fi, tests: ", "Wi-Fi, testova: ") + m.wifiTests, m.wifi / all, colors.up)
        }
    }
}

@Composable
private fun RowScope.Used(value: String, name: String, part: Double, color: Color) = Column(Modifier.weight(1f)) {
    Text(value, fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5f).sp, maxLines = 1)
    Small(name)
    Bar(part, color)
}

/** The last tests as one line, oldest first; clear dips get a dot. */
@Composable
private fun HistoryLine(list: List<Result>) {
    val c = colors
    Canvas(Modifier.fillMaxWidth().padding(top = 12.dp).height(180.dp)) {
        val top = list.maxOf { it.down }.coerceAtLeast(1.0)
        val usual = Engine.median(list.map { it.down })
        val points = list.mapIndexed { i, r -> Offset(size.width * i / (list.size - 1), size.height - (r.down / top).toFloat() * (size.height - 16.dp.toPx()) * 0.92f) }
        val line = Path().apply {
            moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size) {
                val a = points[i - 1]
                val b = points[i]
                val m = (a.x + b.x) / 2
                cubicTo(m, a.y, m, b.y, b.x, b.y)
            }
        }
        val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(area, c.accent.copy(alpha = 0.14f))
        drawPath(line, c.accent, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        points.forEachIndexed { i, p ->
            if (list[i].down < usual * 0.6) {
                drawCircle(c.bg, 7.dp.toPx(), p)
                drawCircle(c.accent, 7.dp.toPx(), p, style = Stroke(4.dp.toPx()))
            }
        }
    }
}

// ---- Settings

@Composable
private fun SettingsScreen() {
    var privacy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Title(tr("Settings", "Podešavanja"), Modifier.padding(top = 14.dp))
        Heading(tr("Look", "Izgled"))
        Preview()
        val dark = isDark()
        val all = listOf<Palette?>(null) + PALETTES
        Steps(
            tr("Colors", "Boje"), tr("Download on the left, upload on the right", "Levo preuzimanje, desno slanje"),
            all.map { p -> if (p == null) tr("Your wallpaper", "Vaša pozadina") else tr(p.en, p.sr) }, all.indexOf(App.palette), under = false, onPick = { App.palette = all[it] },
        ) { i, ink -> Swatch(all[i], dark, all[i] === App.palette, ink) }
        Steps(
            tr("Speed test look", "Izgled testa brzine"), "", FACES.map { faceName(it) }, FACES.indexOf(App.face), onPick = { App.face = FACES[it] },
        ) { i, ink -> Ic(listOf(R.drawable.ic_droplet, R.drawable.ic_chart_bar, R.drawable.ic_comet, R.drawable.ic_chart_bubble, R.drawable.ic_flower, R.drawable.ic_grid_dots, R.drawable.ic_access_point)[i], 23, ink) }
        // Light, like the phone, dark
        val order = listOf(1, 0, 2)
        Steps(
            tr("Theme", "Tema"), "", listOf(tr("Light", "Svetla"), tr("System", "Sistem"), tr("Dark", "Tamna")), order.indexOf(App.themePick), onPick = { App.pickTheme(order[it]) },
        ) { i, ink -> Ic(listOf(R.drawable.ic_sun, R.drawable.ic_device_mobile, R.drawable.ic_moon)[i], 23, ink) }
        Steps(
            tr("Animations", "Animacije"), tr("How much everything in the app moves", "Koliko se sve u aplikaciji pomera"),
            listOf(tr("None", "Bez"), tr("Calm", "Mirno"), tr("Bouncy", "Skočkasto"), tr("Wild", "Ludo")), App.motion, onPick = { App.motion = it },
        ) { i, ink -> Ic(listOf(R.drawable.ic_zzz, R.drawable.ic_wave_sine, R.drawable.ic_ball_tennis, R.drawable.ic_rocket)[i], 23, ink) }

        Heading(tr("Switches", "Prekidači"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Switch(R.drawable.ic_moon, tr("Black background", "Crna pozadina"), App.black, if (App.themePick == 1) tr("Only in dark", "Samo u tamnoj") else null) { v -> if (dark) App.changeLook { App.black = v } else App.black = v }
            Switch(R.drawable.ic_antenna_bars_5, tr("Ask on mobile data", "Pitaj na mobilnom"), App.warn) { App.warn = it }
            Switch(R.drawable.ic_history, tr("Save results", "Čuvaj rezultate"), App.keep) { App.keep = it }
        }

        Heading(tr("Tests", "Testovi"))
        Steps(
            tr("Mobile data limit", "Ograničenje mobilnih podataka"), tr("For one test. A lower limit is less exact on fast 5G.", "Za jedan test. Manje ograničenje je manje tačno na brzom 5G."),
            LIMITS.map { if (it > 0) "$it MB" else tr("No limit", "Bez granice") }, App.limit, onPick = { App.limit = it },
        ) { i, ink -> Ic(listOf(R.drawable.ic_battery_1, R.drawable.ic_battery_2, R.drawable.ic_battery_3, R.drawable.ic_infinity)[i], 25, ink) }
        Steps(
            tr("Automatic tests", "Automatski testovi"),
            tr("Small tests on Wi-Fi at random times, saved in History. Each can use 150 MB or more.", "Mali testovi na Wi-Fi mreži u nasumično vreme, sačuvani u istoriji. Svaki može da potroši 150 MB ili više."),
            listOf(tr("Off", "Isključeno"), tr("1 a day", "1 dnevno"), tr("2 a day", "2 dnevno")), App.auto, onPick = { App.auto = it },
        ) { i, ink -> Ic(listOf(R.drawable.ic_x, R.drawable.ic_number_1, R.drawable.ic_number_2)[i], 23, ink) }

        Heading(tr("Language and units", "Jezik i jedinice"))
        Group {
            Choice(tr("Language", "Jezik"), listOf("English", "Srpski"), App.lang) { App.lang = it }
            Choice(tr("Speed units", "Jedinica brzine"), listOf("Mbps", "MB/s"), App.unit) { App.unit = it }
        }
        Heading(tr("About", "O aplikaciji"))
        Group {
            Line(Modifier.press { privacy = true }) {
                Ic(R.drawable.ic_shield_lock, 26, colors.accent)
                TwoLines(tr("Privacy and M-Lab", "Privatnost i M-Lab"), tr("What is shared when you test", "Šta se deli kada testirate"), Modifier.weight(1f))
            }
            Line(Modifier.press { if (Updater.found != null) Updater.offer = true else Updater.check() }) {
                Ic(R.drawable.ic_refresh, 26, colors.accent)
                TwoLines(
                    tr("Check for updates", "Proveri ažuriranje"),
                    when {
                        Updater.state == Updater.State.CHECKING -> tr("Checking…", "Proveravam…")
                        Updater.state == Updater.State.LOADING -> tr("Downloading, ", "Preuzimam, ") + "${(Updater.part * 100).roundToInt()}%"
                        Updater.found != null -> tr("New version: ", "Nova verzija: ") + Updater.found?.version
                        Updater.state == Updater.State.NEWEST -> tr("You have the newest version, ", "Imate najnoviju verziju, ") + BuildConfig.VERSION_NAME
                        Updater.state == Updater.State.OFFLINE -> tr("GitHub didn’t answer. Try again later.", "GitHub nije odgovorio. Pokušajte kasnije.")
                        else -> tr("You have version ", "Imate verziju ") + BuildConfig.VERSION_NAME
                    },
                    Modifier.weight(1f),
                )
            }
        }
        MenuSpace()
    }
    if (privacy) Sheet({ privacy = false }) { close ->
        Say(tr("Privacy and M-Lab", "Privatnost i M-Lab"))
        Text(aboutMlab())
        Text(aboutIp())
        Text(tr("If you choose another server, its owner sees your IP address instead.", "Ako izaberete drugi server, umesto M-Lab-a vašu IP adresu vidi njegov vlasnik."))
        Text(tr("To show your provider’s name, the app asks RIPE, the organization that manages IP addresses in Europe. RIPE sees your IP address too.", "Da bi prikazala ime vašeg provajdera, aplikacija pita RIPE, organizaciju koja upravlja IP adresama u Evropi. I RIPE vidi vašu IP adresu."))
        TextButton2(tr("Read M-Lab’s privacy policy", "Pročitajte M-Lab politiku privatnosti"), onClick = openPrivacy())
        MainButton(tr("Close", "Zatvori"), onClick = close)
    }
}

/** Offers a new version: what's new, then the download with a bar. Android asks before it installs. */
@Composable
private fun UpdateSheet() = Sheet({ Updater.offer = false }) { close ->
    val r = Updater.found ?: return@Sheet
    val loading = Updater.state == Updater.State.LOADING
    Say(tr("New version ", "Nova verzija ") + r.version)
    if (r.notes.isNotEmpty()) Text(r.notes.lines().joinToString("\n") { it.replaceFirst("- ", "• ") })
    if (Updater.state == Updater.State.FAILED) Text(tr("The update didn’t work. Try again.", "Ažuriranje nije uspelo. Pokušajte ponovo."), color = colors.danger)
    if (loading) {
        Text(tr("Downloading, ", "Preuzimam, ") + "${(Updater.part * 100).roundToInt()}%", color = colors.dim)
        Bar(Updater.part.toDouble(), colors.accent)
        TextButton2(tr("Close, it goes on", "Zatvori, nastavlja se"), onClick = close)
    } else {
        Small(tr("Size: ", "Veličina: ") + String.format(Locale.US, "%.1f MB", r.size / 1e6) + tr(". The first time, Android asks you to allow this app to install updates.", ". Prvi put Android traži da dozvolite ovoj aplikaciji da instalira ažuriranja."))
        MainButton(tr("Update", "Ažuriraj"), Modifier.padding(top = 10.dp)) { Updater.install() }
        TextButton2(tr("Later", "Kasnije"), onClick = close)
    }
}

/** A color theme as a circle: download on the left, upload on the right. The one from the wallpaper has a small phone in it. */
@Composable
private fun Swatch(p: Palette?, dark: Boolean, on: Boolean, ink: Color) {
    val scheme = schemeOf(p, dark)
    val c = remember(scheme) { Colors(scheme, dark) }
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.width(26.dp).height(26.dp)) {
            val r = 11.dp.toPx()
            val at = Offset(center.x - r, center.y - r)
            drawArc(c.accent, 90f, 180f, true, at, Size(2 * r, 2 * r))
            drawArc(c.up, 270f, 180f, true, at, Size(2 * r, 2 * r))
            // The chosen one lies on its own color, so it needs an edge
            if (on) drawCircle(ink, r + 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        }
        if (p == null) Ic(R.drawable.ic_device_mobile, 14, c.onAccent)
    }
}

/** A round switch that turns squarer and lights up when it is on. */
@Composable
private fun RowScope.Switch(icon: Int, name: String, on: Boolean, note: String? = null, onChange: (Boolean) -> Unit) = Column(
    Modifier.weight(1f).semantics { toggleableState = ToggleableState(on) }.press(role = Role.Switch) { onChange(!on) },
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val corner by animateFloatAsState(if (on) 20f else 38f, bouncy(), label = "switch")
    val back by animateColorAsState(if (on) colors.accent else colors.panel, if (App.anim) tween(200) else snap(), label = "switchBack")
    val turn = animateFloatAsState(if (on) 1f else 0f, bouncy(), label = "switchIcon")
    Box(Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(corner.coerceAtLeast(0f).dp)).background(back), contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { val z = 1 + 0.2f * turn.value; scaleX = z; scaleY = z; rotationZ = -10 * turn.value }) { Ic(icon, 28, if (on) colors.onAccent else colors.dim) }
    }
    Text(name, Modifier.padding(top = 8.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    Text(note ?: if (on) tr("On", "Uključeno") else tr("Off", "Isključeno"), color = if (on && note == null) colors.accent else colors.dim, fontSize = 12.5.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
}

@Composable
private fun Choice(name: String, options: List<String>, index: Int, onPick: (Int) -> Unit) = Column(Modifier.fillMaxWidth().cell()) {
    Text(name, fontWeight = FontWeight.Medium)
    Tabs(options, index, onPick = onPick)
}

// ---- sheets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    @Suppress("DEPRECATION")
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = state, containerColor = colors.bg, contentColor = colors.ink) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) { content(onClose) }
    }
}

@Composable
private fun ResultSheet(r: Result, onClose: () -> Unit, onShare: (Result) -> Unit) = Sheet(onClose) { close ->
    BothSpeeds(r.down, r.up)
    Text("${connection(r.net, r.link)}, ${whenText(r.time)}")
    Group(Modifier.padding(top = 8.dp)) {
        Fact("Ping", ms(r.ping))
        if (r.busyPing > 0) Fact(tr("Ping while downloading", "Ping tokom preuzimanja"), ms(r.busyPing))
        Fact(tr("Jitter", "Džiter"), ms(r.jitter))
        Fact(tr("Data used", "Potrošeno podataka"), megabytes(r.bytes))
        if (r.city.isNotEmpty()) Fact(tr("Server", "Server"), serverText(r.city))
    }
    TextButton2(tr("Share result", "Podeli rezultat"), R.drawable.ic_share) { onShare(r) }
    TextButton2(tr("Delete this result", "Obriši ovaj rezultat"), R.drawable.ic_trash, colors.danger) { App.delete(r); close() }
    MainButton(tr("Close", "Zatvori"), onClick = close)
}

@Composable
private fun ShareSheet(r: Result, onClose: () -> Unit) = Sheet(onClose) { close ->
    val context = LocalContext.current
    val c = colors
    val picture = remember(r, App.lang, App.unit, c.dark) { sharePicture(context, r, c) }
    Say(tr("Share result", "Podeli rezultat"))
    Image(
        picture.asImageBitmap(), contentDescription = "${speed(r.down)} $unitName",
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).aspectRatio(picture.width / picture.height.toFloat()).clip(RoundedCornerShape(28.dp)),
    )
    Small(tr("The picture leaves out your Wi-Fi name and IP address.", "Na slici nema imena vašeg Wi-Fi-ja ni IP adrese."), Modifier.padding(vertical = 6.dp))
    MainButton(tr("Share picture", "Podeli sliku")) { sendPicture(context, picture); close() }
    TextButton2(tr("Close", "Zatvori"), onClick = close)
}
