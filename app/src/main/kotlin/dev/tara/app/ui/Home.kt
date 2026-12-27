package dev.tara.app.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.positionInParent
import dev.tara.app.phone.Ears
import dev.tara.app.phone.Hands
import dev.tara.app.phone.Notices
import kotlin.math.sin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.Tara
import dev.tara.app.data.By
import dev.tara.app.data.Need
import dev.tara.app.data.Status
import dev.tara.app.phone.Clockwork
import dev.tara.app.run.Live
import dev.tara.engine.Act
import dev.tara.engine.ClockOp
import dev.tara.engine.Domain
import dev.tara.engine.Say
import dev.tara.engine.domain
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime

private enum class Face { IDLE, OFFERS, PLAN, GAP, HEARING, NOW }

/**
 * Home, and the panel that opens over other apps. Tara lives in the sky over the rooftops, and what she suggests hangs
 * on her strings as kites. Whatever is asked for unfolds as a sheet of kite paper: pale while it is only a plan, solid
 * once the phone has confirmed it, and as high as it is loud, bright, full or far along. Tara rides on its edge.
 */
@Composable
fun DeskView(desk: Desk, small: Boolean, link: () -> Unit, day: () -> Unit, foot: @Composable (ink: Color) -> Unit) {
    val p = LocalPaints.current
    val sky = LocalHeaven.current
    val still = LocalStill.current
    val density = LocalDensity.current
    val touch = LocalHapticFeedback.current
    val live by Tara.runner.live.collectAsStateWithLifecycle()
    val tapped by Tara.ear.on.collectAsStateWithLifecycle()
    val ears by Tara.ears.state.collectAsStateWithLifecycle()
    val heard by Tara.ears.words.collectAsStateWithLifecycle()
    val prefs by Tara.store.prefs.flow.collectAsStateWithLifecycle()
    val pulse by Tara.phone.pulse.collectAsStateWithLifecycle()
    val star = remember { StarState() }
    val typing = WindowInsets.ime.getBottom(density) > 0
    val hearing = tapped || ears == Ears.State.HEARING || ears == Ears.State.SETTLING && heard.isNotBlank()

    // A question from a routine continues as the question being answered here.
    LaunchedEffect(live?.id, live?.gap) { live?.gap?.let { desk.gap = it; if (live?.voice != true) Tara.runner.dismiss() } }

    val r = desk.reading
    val l = live?.takeIf { !it.faint }
    val waits = l != null && (l.check != null || l.pick != null || l.asks != null)
    val face = when {
        !desk.blank && !waits && r != null && (r.known || r.gap != null) -> Face.PLAN
        !desk.blank && !waits -> Face.OFFERS
        hearing && !waits -> Face.HEARING
        desk.gap != null -> Face.GAP
        l != null -> Face.NOW
        else -> Face.IDLE
    }
    val g = if (face == Face.NOW && l != null) gauge(l, pulse) else Gauge(0f)
    val act = when (face) { Face.PLAN -> r!!.acts.firstOrNull(); Face.NOW -> l!!.acts.getOrNull(if (l.busy) l.step else 0); else -> null }
    val domain = when (face) {
        Face.PLAN -> act?.domain ?: gapDomain(r!!.gap!!.lead)
        Face.GAP -> gapDomain(desk.gap!!.lead)
        Face.NOW -> act?.domain ?: Domain.APPS
        else -> null
    }
    var held by remember { mutableStateOf(Domain.APPS) }
    if (domain != null && domain != held) held = domain
    var pictured by remember { mutableStateOf<Act?>(null) }
    if (act != null && act != pictured) pictured = act
    val paint = p.of(held)
    val fade = if (still) snap<Color>() else tween(150)
    val pale by animateColorAsState(paint.pale, fade, label = "pale")
    val solid by animateColorAsState(paint.solid, fade, label = "solid")
    val deep by animateColorAsState(paint.deep, fade, label = "deep")
    val on by animateColorAsState(paint.on, fade, label = "on")
    val washed = face == Face.PLAN || face == Face.GAP || face == Face.NOW
    val wash by animateFloatAsState(if (washed) 1f else 0f, if (still) snap() else tween(if (washed) 340 else 220, easing = Glide), label = "wash")
    val poured = face == Face.NOW && l != null && (l.undone || l.words != null || l.outcomes.any { it.status == Status.DONE } && (l.acts.size > 1 || l.last?.status == Status.DONE))
    val pour by animateFloatAsState(if (poured) 1f else 0f, if (still) snap() else spring(dampingRatio = .82f, stiffness = 260f), label = "pour")
    /** Where the paper unfolds from: the kite that was touched, or the button that sent it. */
    var from by remember { mutableStateOf<Offset?>(null) }

    var drag by remember(l?.id) { mutableStateOf<Float?>(null) }
    val level by animateFloatAsState(drag ?: g.level, if (still || drag != null) snap() else if (g.linear) tween(260, easing = { it }) else spring(dampingRatio = .72f, stiffness = 300f), label = "level")

    LaunchedEffect(desk.strokes) { if (desk.strokes > 0 && !still) star.nudge() }
    val near by Tara.ear.level.collectAsStateWithLifecycle(); val far by Tara.ears.level.collectAsStateWithLifecycle()
    val loud = maxOf(near, far)
    LaunchedEffect(loud, hearing) { if (hearing) star.hear(loud) }
    star.mood = when {
        hearing -> Mood.LISTENING
        face == Face.GAP -> Mood.ASKING
        face == Face.IDLE && !prefs.awake -> Mood.ASLEEP
        face != Face.NOW || l == null -> Mood.IDLE
        waits || l.held != null -> Mood.ASKING
        l.busy -> Mood.WORKING
        l.last?.status == Status.FAILED -> Mood.SORRY
        l.last?.status == Status.NEEDS -> Mood.ASKING
        else -> Mood.HAPPY
    }
    BackHandler(!desk.blank || desk.gap != null || l != null || tapped) { if (tapped) Tara.ear.stop() else if (!desk.blank) desk.clear() else if (desk.gap != null) desk.gap = null else Tara.runner.dismiss() }

    val wind = sway(still)
    var origin by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val d = density.density
        val bar = if (small) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val top = bar.value * d
        var room by remember { mutableFloatStateOf(h * .8f) }
        var words by remember(l?.id) { androidx.compose.runtime.mutableIntStateOf(0) }
        var slips by remember { mutableFloatStateOf(0f) }
        fun surface(at: Float) = (1f - at) * room
        val line = lerp(h + 60f, surface(level), pour)

        // Where Tara stands.
        val roomy = maxHeight > 620.dp && !small
        val air = Offset(w * .5f, top + 112 * d + (room - slips - top - 112 * d) * .70f)
        val plan = if (face == Face.PLAN) promise(r!!.acts.singleOrNull(), Tara.phone) else null
        val edge = 58 * d
        fun ride(at: Float) = surface(at).coerceIn(top + edge, (room - edge * .7f).coerceAtLeast(top + edge))
        val spot = when (face) {
            Face.IDLE -> if (roomy) air else Offset(w - edge, top + edge)
            Face.HEARING -> Offset(w / 2, top + (room - top) * .40f)
            Face.NOW -> Offset(w - edge, if (poured) ride(drag ?: g.level) else top + edge)
            else -> Offset(w - edge, plan?.let(::ride) ?: (top + edge))
        }
        val size = when (face) { Face.IDLE -> if (roomy) 158f else 88f; Face.HEARING -> if (small) 130f else 196f; else -> 88f }
        val move = if (still) snap<Float>() else spring(dampingRatio = .74f, stiffness = 230f)
        val glued = drag != null || (g.linear && pour > .98f && face == Face.NOW)
        val seatX = animateFloatAsState(spot.x, move, label = "starX")
        val seatY = animateFloatAsState(spot.y, if (glued) snap() else move, label = "starY")
        val seatS = animateFloatAsState(size, move, label = "starSize")
        val s by seatS
        fun bob() = if (face == Face.IDLE || face == Face.HEARING) sin(wind() * 1.3f) * 5 * d else 0f
        val perch = remember(d) { Perch({ origin.x + seatX.value }, { origin.y + seatY.value }, { seatS.value * .46f * d }) }
        star.gaze = when { drag != null -> Offset(-.9f, 0f); hearing -> Offset(0f, -.2f); !desk.blank -> Offset(-.55f, .9f); face == Face.IDLE -> Offset(-.1f, .25f); else -> Offset(-.8f, .15f) }

        if (wash < 1f || !small && line > h) Sky(sky, Modifier.fillMaxSize(), still || wash > .99f, if (small) .16f else .24f, body = !small, roofs = !typing)
        // Rings of sound run outward from her while someone is talking.
        if (face == Face.HEARING) Box(Modifier.fillMaxSize().drawBehind { for (i in 0..3) { val k = (wind() * .55f + i / 4f) % 1f; drawCircle(sky.ink, (92 + 150 * k) * d * (1 + loud * .25f), Offset(seatX.value, seatY.value + bob()), (1 - k) * (.12f + .30f * loud), style = Stroke((4 - 3 * k) * d)) } })
        val kind = pictured?.motif ?: Motif.CHART
        /** A long answer starts at the top, where a picture would only be in its way. */
        val reading = l?.art != null || l?.last?.art != null || l?.words != null || (l?.last?.big?.length ?: 0) > 64 || l?.last?.rows?.isNotEmpty() == true || l?.acts.orEmpty().size > 1
        Box(Modifier.fillMaxSize().drawBehind {
            if (wash <= 0f) return@drawBehind
            fun paper() {
                drawRect(pale); drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = if (p.dark) .05f else .34f), Color.Transparent, Color.Black.copy(alpha = .06f)), Offset.Zero, Offset(this.size.width, this.size.height)))
                // In the small panel there is hardly any room above the words, and a picture there would only lie across them.
                val under = if (g.linear) line.coerceAtMost(room) else line.coerceAtMost(top + (room - top) * .5f)
                if (l?.art == null && l?.last?.art == null && !(small && under - top < 210 * d)) motif(kind, paint.copy(pale = pale, solid = solid, deep = deep, on = on), if (pour > 0) level * pour else plan ?: 0f, under, top + 58 * d, wind(), wash * wash, (l?.text ?: desk.text.text).hashCode(), pictured)
                if (line < this.size.height) {
                    val round = CornerRadius((34 * d).coerceAtMost(line.coerceAtLeast(0f))); val at = Offset(0f, line); val sheet = Size(this.size.width, this.size.height - line + 60 * d)
                    // The solid sheet lies on top of the pale one, so its edge throws a shadow and catches the light.
                    for (k in 1..4) drawRoundRect(Color.Black, at - Offset(0f, k * 3 * d), sheet, round, alpha = .035f)
                    drawRoundRect(solid, at, sheet, round); drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .20f), Color.Transparent), line, line + 150 * d), at, sheet, round); drawRoundRect(Color.White, at, sheet, round, Stroke(1.6f * d), .34f)
                    // Filled to the top there is no pale paper left to draw on, so the picture is printed on the solid sheet, tone on tone.
                    val clear = ((top + 170 * d - line) / (110 * d)).coerceIn(0f, 1f) * pour
                    if (clear > 0 && !reading) motif(kind, Pigment(lerp(solid, on, .30f), solid, solid, lerp(solid, on, .62f)), level, room * .47f, top + 62 * d, wind(), wash * clear, (l?.text ?: "").hashCode(), pictured)
                }
                fibres(alpha = if (p.dark) .14f else .20f)
            }
            if (wash >= 1f) paper() else {
                val c = from ?: Offset(this.size.width * .5f, this.size.height * .92f); val reach = maxOf(c.x, this.size.width - c.x) + maxOf(c.y, this.size.height - c.y); val k = reach * wash
                clipPath(Path().apply { moveTo(c.x, c.y - k); lineTo(c.x + k, c.y); lineTo(c.x, c.y + k); lineTo(c.x - k, c.y); close() }) { paper() }
            }
        })
        if (!small) {
            val dark = if (wash > .5f) (if (line < bar.value * d * .6f) solid else pale).dim() else sky.dim
            dev.tara.app.Bars(dark)
            dev.tara.app.Feet(if (wash > .5f) (if (pour > .5f) solid else pale).dim() else true)
        }

        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { room = it.height.toFloat() }, Alignment.TopCenter) {
                val gauge by rememberUpdatedState(g)
                val control = if (face != Face.NOW || !poured) Modifier else Modifier
                    .pointerInput(l?.id) { detectTapGestures { gauge.flip?.let { it(); touch.performHapticFeedback(HapticFeedbackType.LongPress) } } }
                    .pointerInput(l?.id) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (gauge.slide == null) return@awaitEachGesture
                            var v = gauge.level
                            var notch = -1
                            fun go(dy: Float) {
                                v = (v - dy / room).coerceIn(0f, 1f); drag = v; gauge.slide?.invoke(v)
                                val n = (v * (if (gauge.notches > 0) gauge.notches else 20)).toInt()
                                if (n != notch) { if (notch >= 0) touch.performHapticFeedback(HapticFeedbackType.TextHandleMove); notch = n }
                            }
                            val first = awaitVerticalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
                            go(first.positionChange().y)
                            verticalDrag(first.id) { go(it.positionChange().y); it.consume() }
                            drag = null
                        }
                    }
                    .semantics {
                        g.slide?.let { f -> progressBarRangeInfo = ProgressBarRangeInfo(g.level, 0f..1f); setProgress { v -> f(v.coerceIn(0f, 1f)); true } }
                        g.flip?.let { f -> onClick("Switch it") { f(); true } }
                        g.big?.let { contentDescription = it }
                    }
                Box(Modifier.fillMaxSize().then(control))
                CompositionLocalProvider(LocalPerch provides if (face == Face.IDLE) null else perch) { Box(Modifier.widthIn(max = if (face == Face.IDLE) 760.dp else 640.dp).fillMaxSize().then(if (washed) Modifier.graphicsLayer { alpha = ((wash - .45f) / .55f).coerceIn(0f, 1f) }.duotone({ line }, { deep }, { on }) else Modifier)) {
                    val high = with(density) { room.toDp() }
                    when (face) {
                        Face.IDLE -> Idle(desk, small, roomy, wind, { Offset(seatX.value, seatY.value + bob()) }, { slips = it }) { from = it }
                        Face.OFFERS -> Offers(desk)
                        Face.PLAN -> OnStage { Plan(r!!, high) }
                        Face.GAP -> OnStage { Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), Arrangement.Bottom) { Question(desk.gap!!, high) { desk.go(it) }; Gap(24.dp) } }
                        Face.HEARING -> Hearing(heard.ifBlank { desk.text.text }, sky.ink, small)
                        Face.NOW -> OnStage { Column(Modifier.fillMaxSize().padding(top = bar)) { Asked(l!!); Now(l, g, high, desk, { words = it }, link) } }
                    }
                } }
                // A drawing keeps its own colours, so it lies on the sheet and not in it.
                val left by animateDpAsState(with(density) { (room - words).toDp() } - bar - 62.dp - 18.dp, label = "left")
                val lines = l?.takeIf { face == Face.NOW }?.let { x -> x.art ?: x.last?.art?.let { n -> remember(n) { Tara.store.art(n)?.let(dev.tara.engine.Sketch::read) } } }
                if (lines != null) { val side = minOf(with(density) { w.toDp() } - 40.dp, left, 560.dp); if (words > 0 && side > 110.dp) Easel(lines, side, Modifier.padding(top = bar + 62.dp).graphicsLayer { alpha = ((wash - .45f) / .55f).coerceIn(0f, 1f) }, ready = l?.art == null, what = (l?.acts?.firstOrNull() as? Act.Draw)?.what.orEmpty()) }
                // So does the picture at hand.
                if (l != null && face == Face.NOW && l.pictures && lines == null) { val side = minOf(with(density) { w.toDp() } - 40.dp, 560.dp); val tall = left; if (words > 0 && tall > 110.dp) Print(side, tall, Modifier.padding(top = bar + 62.dp).graphicsLayer { alpha = ((wash - .45f) / .55f).coerceIn(0f, 1f) }, 6.dp) }
                val news = desk.trouble ?: Tara.ears.trouble.collectAsStateWithLifecycle().value?.takeIf { prefs.awake && face == Face.IDLE }
                news?.let { t -> Row(Modifier.align(Alignment.BottomCenter).padding(20.dp).hit("Dismiss", act = { desk.trouble = null }).clip(RoundedCornerShape(20.dp)).background(p.ink).padding(horizontal = 18.dp, vertical = 14.dp)) { Words(t, style = Type.small, color = p.base) } }
            }
            val under = if (washed) (if (pour > .5f) on else deep) else Color.White
            Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)), horizontalAlignment = Alignment.CenterHorizontally) {
                Dock(desk, l, tapped, prefs.awake, ears) { from = null }
                if (!typing) foot(under)
            }
        }
        val wake = prefs.awake
        Box(Modifier.graphicsLayer { translationX = seatX.value - 95 * d; translationY = seatY.value - 95 * d + bob(); scaleX = s / 190f; scaleY = s / 190f }.then(if (face == Face.IDLE) Modifier.size(190.dp).hit(if (wake) "Pause Tara" else "Wake Tara", give = .9f, round = 95.dp) { toggle(null, wake) } else Modifier)) { Star(star, 190.dp) }
    }
    // Anything that opens another app gets the keyboard out of the way first.
    val focus = LocalFocusManager.current
    LaunchedEffect(l?.id) { if (l != null) focus.clearFocus() }
}

private fun gapDomain(lead: String): Domain = lead.lowercase().let { t ->
    when {
        listOf("call", "text", "message", "whatsapp", "email", "reply", "mail").any { t.startsWith(it) } -> Domain.PEOPLE
        listOf("timer", "alarm", "remind", "set", "wake", "event", "add event").any { t.startsWith(it) } -> Domain.TIME
        listOf("note", "add", "translate").any { t.startsWith(it) } -> Domain.ANSWERS
        listOf("play", "volume").any { t.startsWith(it) } -> Domain.SOUND
        listOf("navigate", "directions", "weather").any { t.startsWith(it) } -> Domain.PLACES
        else -> Domain.APPS
    }
}

/** Wakes her or lets her rest. Waking asks for the microphone the first time, because that is the whole point of it. */
private fun toggle(c: Activity?, awake: Boolean) { if (awake) Tara.wake(false) else { Tara.wake(true); if (!Tara.ears.allowed) (c ?: dev.tara.app.phone.Door.activity)?.let { Allow.ask(it, Need.MIC) } } }

/** The words that led to what is on the stage, and the way out of it. */
@Composable
private fun Asked(l: Live) = Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 104.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Round(Glyph.CLOSE, "Close", size = 48.dp, icon = 20.dp) { Tara.runner.dismiss() }
    Words(l.text, Modifier.padding(start = 6.dp), style = Type.small, color = LocalPaints.current.soft, lines = 2)
}

/** What she hears, as large as it fits, while it is still being said. */
@Composable
private fun Hearing(words: String, ink: Color, small: Boolean) = Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), Arrangement.Bottom, Alignment.CenterHorizontally) {
    if (words.isBlank()) Flex("I’m listening", Modifier.fillMaxWidth(), color = ink, max = 64.sp, lines = 1, weight = 860f)
    else Flex(words.replaceFirstChar(Char::uppercase), Modifier.fillMaxWidth(), color = ink, max = if (small) 40.sp else 60.sp, min = 22.sp, lines = 5, tall = 260.dp, weight = 800f)
    Gap(26.dp)
}

/** A sheet of paper to read from, for lists that have to be legible whatever the sky is doing. */
@Composable
fun Sheet(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = LocalPaints.current
    Column(modifier.padding(horizontal = 12.dp).fillMaxWidth().shadow(18.dp, RoundedCornerShape(30.dp), ambientColor = Color(0x5504121F), spotColor = Color(0x7704121F)).clip(RoundedCornerShape(30.dp)).background(p.base).drawBehind { fibres(alpha = .12f) }.padding(horizontal = 18.dp, vertical = 10.dp)) { content() }
}

@Composable
private fun Offers(desk: Desk) = Column(Modifier.fillMaxSize(), Arrangement.Bottom) {
    val r = desk.reading
    val prefs by Tara.store.prefs.flow.collectAsStateWithLifecycle()
    Sheet {
        if (desk.offers.isEmpty() && r != null) Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Flex(if (r.declined) "Then Tara won’t" else if (prefs.link != null) "Tara works this out with ${prefs.link!!.provider}" else "One for FreeAI", Modifier.fillMaxWidth(), max = 34.sp, lines = 2, weight = 840f)
                Words(if (r.declined) "She read that as a request not to do something." else if (prefs.link != null) "An answer, a setting or a whole job inside an app. She finds out which." else "Tara doesn’t know this one herself. Send it to connect FreeAI, which is free.", Modifier.padding(top = 6.dp), Type.small, LocalPaints.current.soft)
            }
        }
        desk.offers.forEach { Offer(it) { desk.go(it) } }
    }
    Gap(6.dp)
}

/** One request, ready to go. The icon and colour come from reading it, so they are always right. */
@Composable
private fun Offer(text: String, act: () -> Unit) {
    val p = LocalPaints.current
    val mind by Tara.mind.collectAsStateWithLifecycle()
    val a = remember(text, mind) { mind.reader.read(text).acts.firstOrNull() }
    Row(Modifier.fillMaxWidth().hit(text, give = .985f, act = act).defaultMinSize(minHeight = 58.dp).padding(vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Chit(a?.glyph ?: Glyph.HELP, p.of(a?.domain ?: Domain.APPS), true, 42.dp)
        Words(text.replaceFirstChar(Char::uppercase), Modifier.weight(1f), Type.line, lines = 2)
    }
}

private fun greeting(hour: Int) = when (hour) { in 4..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Up late?" }

@Composable
private fun Idle(desk: Desk, small: Boolean, roomy: Boolean, wind: () -> Float, tara: () -> Offset, slips: (Float) -> Unit, from: (Offset) -> Unit) {
    val h = LocalHeaven.current
    val d = LocalDensity.current
    val mind by Tara.mind.collectAsStateWithLifecycle()
    val now = minute(); val prefs by Tara.store.prefs.flow.collectAsStateWithLifecycle()
    // What lies under the panel is the last thing she saw before it opened.
    val front = Hands.live?.gaze?.now?.collectAsStateWithLifecycle()?.value ?: remember(small) { if (small) Hands.live?.gaze?.last?.takeIf { android.os.SystemClock.uptimeMillis() - it.second < 5 * 60_000 }?.first else null }
    val likely = remember(mind, now / 600_000, small, front?.app, prefs.link != null) {
        val here = if (small && front != null) mind.suggest.about(front, Tara.apps.label(front.app)) else emptyList()
        // Two ways to ask for the same thing are one suggestion.
        val show = if (prefs.link != null && !small) dev.tara.engine.Suggest.SHOW.let { l -> val n = LocalDate.now().toEpochDay().toInt() * 2; listOf(l[n.mod(l.size)], l[(n + 1).mod(l.size)]) } else emptyList()
        (here + mind.suggest.likely(LocalDateTime.now(), 9).let { l -> l.take(3) + show + l.drop(3) }).distinctBy { s -> mind.reader.read(s).acts.map { a -> if (a is Act.Volume || a is Act.Brightness || a is Act.Timer) a::class else a } }.take(if (small) 4 else 5)
    }
    val top = if (small) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(Modifier.fillMaxSize()) {
        if (!small) Column(Modifier.padding(start = 24.dp, end = 24.dp, top = top + 12.dp)) {
            val today = LocalDate.now()
            fun up(s: String) = s.lowercase().replaceFirstChar(Char::uppercase)
            Flex(greeting(Clockwork.local(now).hour), Modifier.fillMaxWidth(.86f), color = h.ink, max = 44.sp, lines = 1, weight = 860f, title = true)
            Words("${up(today.dayOfWeek.name)}, ${today.dayOfMonth} ${up(today.month.name)}", Modifier.padding(top = 2.dp), Type.strong, h.ink.copy(alpha = .88f))
        }
        if (roomy) {
            var at by remember { mutableStateOf(Offset.Zero) }
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { at = it.positionInParent().let { q -> Offset(0f, q.y) } }) {
                // With little room, the one in the middle would only hide behind her.
                Kites((if (maxHeight < 270.dp) likely.take(2) else likely).map { it to mind.reader.read(it).acts.firstOrNull() }, { tara() - at }, wind = wind) { s, c -> from(c + at); desk.go(s) }
            }
        } else {
            Box(Modifier.weight(1f)) { Flex(if (small) "What do you need?" else greeting(Clockwork.local(now).hour), Modifier.fillMaxWidth(.70f).padding(start = 22.dp, top = 24.dp), color = h.ink, max = 36.sp, lines = 2, weight = 860f, title = true) }
            Sheet { likely.forEach { Offer(it) { desk.go(it) } } }
        }
        Column(Modifier.onSizeChanged { slips(it.height.toFloat()) }) { if (!small) Fond(); Slips(desk) }
        Gap(4.dp)
    }
}

/** Asks once whether they like her, after ten things that went well. Both answers close it for good, and so does a week without one. */
@Composable
private fun Fond() {
    val prefs by Tara.store.prefs.flow.collectAsStateWithLifecycle(); val diary by Tara.store.diary.flow.collectAsStateWithLifecycle(); val fresh by Tara.store.fresh.flow.collectAsStateWithLifecycle()
    // A new version comes first. One card at a time is enough.
    val due = remember(prefs.fond, prefs.fondSince, diary.size, fresh.news) { Tara.store.fond() && Tara.updater.newer(fresh) == null }; if (!due) return
    val p = LocalPaints.current; val c = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { if (prefs.fondSince == 0L) Tara.store.prefs.change { it.copy(fondSince = System.currentTimeMillis()) } }
    Sheet(Modifier.widthIn(max = 640.dp)) {
        Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(17.dp)).background(p.star), Alignment.Center) { Icon(Glyph.STAR, color = p.onStar, size = 30.dp, pen = 2.2f) }
            Column(Modifier.weight(1f)) {
                Flex("Do you like Tara?", Modifier.fillMaxWidth(), max = 27.sp, lines = 1, weight = 840f)
                Words("She’s free and open source. A star on GitHub helps other people find her.", Modifier.padding(top = 2.dp), Type.small, p.soft)
            }
        }
        Row(Modifier.padding(top = 10.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Press("Star on GitHub", glyph = Glyph.STAR, tone = Tone.MAIN) { Tara.store.prefs.change { it.copy(fond = 1) }; c.visit(dev.tara.app.data.Maker.HOME) }
            Press("No thanks", tone = Tone.QUIET) { Tara.store.prefs.change { it.copy(fond = 2) } }
        }
    }
}

// ---- What is going on right now ----

/** One thing that is going on, on a slip of paper: what it is, how it stands and what can be done about it. */
@Composable
private fun Slip(d: Domain, glyph: Glyph, title: String, sub: String?, act: () -> Unit, full: Float? = null, tail: (@Composable () -> Unit)? = null) {
    val p = LocalPaints.current; val g = p.of(d)
    Row(
        Modifier.shadow(9.dp, RoundedCornerShape(22.dp), ambientColor = Color(0x5504121F), spotColor = Color(0x7704121F)).clip(RoundedCornerShape(22.dp)).background(p.raised)
            .drawBehind { full?.let { drawRect(g.solid, size = Size(size.width * it.coerceIn(0f, 1f), size.height), alpha = .20f) }; fibres(alpha = .10f) }.hit(title, round = 22.dp, act = act).height(62.dp).padding(start = 11.dp, end = if (tail == null) 18.dp else 5.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Chit(glyph, g, true, 40.dp)
        Column(Modifier.padding(start = 11.dp).widthIn(max = 168.dp)) { Words(title, style = Type.strong, lines = 1); sub?.let { Words(it, style = Type.small, color = p.soft, lines = 1) } }
        tail?.let { androidx.compose.foundation.layout.Spacer(Modifier.width(4.dp)); it() }
    }
}

/** Timers, music, reminders, messages and whatever Tara keeps an eye on. Nothing is shown when nothing is going on. */
@Composable
private fun Slips(desk: Desk) {
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(500); value = System.currentTimeMillis() } }
    val clocks by Tara.clock.state.collectAsStateWithLifecycle()
    val pulse by Tara.phone.pulse.collectAsStateWithLifecycle()
    val slow = now / 3000
    val playing = remember(slow, pulse) { Notices.playing() }
    val unread = remember(slow) { if (Notices.on) Notices.all().size else 0 }
    val watching = remember(slow) { Hands.live?.gaze?.lookouts.orEmpty() }
    val battery = remember(slow) { Tara.phone.battery() }
    val run = Tara.runner
    val fresh by Tara.store.fresh.flow.collectAsStateWithLifecycle()
    val newer = remember(fresh.news) { Tara.updater.newer(fresh) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
        newer?.let { Slip(Domain.ANSWERS, Glyph.DOWNLOAD, "Tara ${it.name} is ready", "Tap to update", { Tara.wanted.value = dev.tara.app.Wanted.FRESH }) }
        clocks.timers.sortedBy { it.remaining(now) }.take(3).forEach { t ->
            Slip(Domain.TIME, if (t.rang) Glyph.BELL else Glyph.TIMER, if (t.rang) "Time’s up" else Say.clock((t.remaining(now) + 999) / 1000), t.label ?: "Timer", { run.begin("Show timers", listOf(Act.TimerControl(ClockOp.SHOW))) }, if (t.rang) 1f else t.remaining(now).toFloat() / t.total) {
                if (!t.rang) Round(if (t.paused) Glyph.PLAY else Glyph.PAUSE, if (t.paused) "Resume" else "Pause", icon = 20.dp) { if (t.paused) Tara.clock.resume(t.id) else Tara.clock.pause(t.id) }
                Round(Glyph.CLOSE, if (t.rang) "Stop" else "Cancel the timer", icon = 17.dp) { Tara.clock.stop(t.id) }
            }
        }
        playing?.let { s ->
            val m = s.metadata; val on = s.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
            m?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title -> Slip(Domain.SOUND, Glyph.MUSIC, title, m.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() } ?: Tara.apps.label(s.packageName), { desk.go("what song is this") }) {
                Round(if (on) Glyph.PAUSE else Glyph.PLAY, "Play or pause", icon = 20.dp) { run.quick(Act.Media(dev.tara.engine.MediaOp.TOGGLE)) }; Round(Glyph.NEXT, "Next track", icon = 20.dp) { run.quick(Act.Media(dev.tara.engine.MediaOp.NEXT)) }
            } }
        }
        watching.forEach { l -> Slip(Domain.APPS, Glyph.EYE, "Watching", l.what, { }) { Round(Glyph.CLOSE, "Stop watching", icon = 17.dp) { Hands.live?.gaze?.drop(l) } } }
        clocks.tasks.filter { it.at - now in 0..(12 * 3_600_000L) }.sortedBy { it.at }.take(2).forEach { t -> Slip(Domain.TIME, Glyph.BELL, t.text, Say.time(Clockwork.local(t.at).toLocalTime()), { desk.go("show my calendar") }) }
        if (unread > 0) Slip(Domain.PEOPLE, Glyph.MESSAGE, "$unread new", "Show them to me", { desk.go(if (Tara.store.prefs.value.link != null) "summarise my notifications" else "read my notifications") })
        if (battery.first <= 20 && !battery.second) Slip(Domain.LIGHT, Glyph.BATTERY, "Battery ${battery.first}%", "Turn on battery saver", { desk.go("turn on battery saver") })
    }
}

/** Five bars that move with the voice, or breathe slowly while it is quiet. */
@Composable
private fun Bars5(level: () -> Float, t: () -> Float, ink: Color) = Box(Modifier.size(26.dp).drawBehind {
    val u = size.width / 9; for (i in 0..4) { val k = (.22f + .10f * sin(t() * 2.2f + i * .9f) + level() * (.5f + .3f * sin(t() * 11f + i * 1.7f))).coerceIn(.14f, 1f); val hh = size.height * k; drawRoundRect(ink, Offset(i * 2 * u, (size.height - hh) / 2), Size(u, hh), CornerRadius(u)) }
})

/** Where everything starts. The left button wakes and pauses her, typing previews, Enter runs. */
@Composable
private fun Dock(desk: Desk, l: Live?, tapped: Boolean, awake: Boolean, ears: Ears.State, sent: () -> Unit) {
    val p = LocalPaints.current
    val c = LocalContext.current
    val still = LocalStill.current
    val asks = l?.asks ?: l?.check?.big ?: l?.pick?.ask
    val busy = l?.busy == true && desk.blank && asks == null
    val ghost = desk.ghost
    val t = sway(still || !awake)
    val loud by Tara.ears.level.collectAsStateWithLifecycle()
    val able = awake && ears != Ears.State.OFF
    val secret by Tara.runner.agent.secret.collectAsStateWithLifecycle()
    Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).shadow(16.dp, RoundedCornerShape(33.dp), ambientColor = Color(0x5504121F), spotColor = Color(0x8804121F)).clip(RoundedCornerShape(33.dp)).background(p.raised).drawBehind { fibres(alpha = .10f) }.padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
        val back by animateColorAsState(if (able) p.star else p.sunk, label = "ear")
        Box(Modifier.size(52.dp).hit(if (awake) "Pause Tara. She stops listening and watching." else "Wake Tara, so she listens until you pause her", round = 26.dp, give = .9f) { if (tapped) Tara.ear.finish() else toggle(c as? Activity, awake) }.clip(CircleShape).background(back), Alignment.Center) {
            if (able) Bars5({ loud }, t, p.onStar) else Icon(Glyph.MIC, color = p.ink, size = 24.dp)
        }
        BasicTextField(
            desk.text, desk::type,
            Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 10.dp).semantics { contentDescription = "Ask Tara" }.onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) false
                else if (e.key == Key.Enter || e.key == Key.NumPadEnter) { sent(); desk.send(); true }
                else if (e.key == Key.Tab && ghost != null) { desk.put(desk.text.text + ghost); true } else false
            },
            textStyle = Type.input.copy(color = p.ink), cursorBrush = SolidColor(p.starBack), maxLines = 4,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, imeAction = ImeAction.Send), keyboardActions = KeyboardActions { sent(); desk.send() }
        ) { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (desk.text.text.isEmpty()) Words(when { desk.gap != null || asks != null -> "Say or type your answer"; busy -> "Say stop, or change her mind"; secret -> "Private, nothing is kept"; able -> "Just say it, or type"; else -> "Type it, or wake her to talk" }, style = Type.input, color = p.soft, lines = 1)
                else if (ghost != null) BasicText(buildAnnotatedString { withStyle(SpanStyle(color = Color.Transparent)) { append(desk.text.text) }; withStyle(SpanStyle(color = p.soft.copy(alpha = .7f))) { append(ghost) } }, style = Type.input, maxLines = 1, softWrap = false)
                inner()
            }
        }
        val go = !desk.blank
        if (go || busy) Round(if (go) Glyph.UP else Glyph.STOP, if (go) "Send" else "Stop", back = if (go) p.star else p.stop, ink = if (go) p.onStar else p.onStop, size = 52.dp, icon = 24.dp) { if (go) { sent(); desk.send(By.YOU) } else Tara.runner.stop() }
        else if (able) Round(Glyph.PAUSE, "Pause Tara", ink = p.soft, size = 52.dp, icon = 24.dp) { Tara.wake(false) }
    }
}

enum class Tab(val label: String) { HOME("Home"), ROUTINES("Routines"), ACTIVITY("Activity"), FEEDBACK("Feedback"), SETTINGS("Settings") }

/** Five words that share one line. The one you are on stretches and the others make room. */
@Composable
fun Tabs(now: Tab, ink: Color, go: (Tab) -> Unit) {
    val still = LocalStill.current
    Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Tab.entries.forEach { t ->
            val on by animateFloatAsState(if (t == now) 1f else 0f, if (still) snap() else spring(dampingRatio = .62f, stiffness = 420f), label = "tab")
            Box(Modifier.weight(lerp(1f, 1.55f, on.coerceIn(0f, 1.2f))).hit(t.label, Role.Tab, round = 14.dp) { go(t) }.defaultMinSize(minHeight = 48.dp).padding(horizontal = 8.dp).semantics { selected = t == now; contentDescription = t.label }, Alignment.Center) { Stretch(t.label, on, ink) }
        }
    }
}

@Composable
private fun Stretch(text: String, on: Float, ink: Color, size: Dp = 24.dp) {
    Rubber.ready(LocalContext.current)
    Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = size).drawBehind {
        val to = on.coerceIn(0f, 1f)
        val weight = lerp(480f, 860f, to)
        val px = 17.sp.toPx()
        val width = Rubber.stretch(text, weight, px, this.size.width, 50f, lerp(88f, 140f, to))
        val real = Rubber.measure(text, weight, width) * px
        Rubber.draw(this, Rubber.Fit(px, listOf(Rubber.Line(text, width)), px), weight, ink.copy(alpha = lerp(.74f, 1f, to)), (this.size.width - real) / 2, (this.size.height - px) / 2)
    })
}
