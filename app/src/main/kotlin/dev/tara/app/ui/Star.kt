package dev.tara.app.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class Mood { IDLE, LISTENING, WORKING, HAPPY, ASKING, SORRY, ASLEEP }

/**
 * Tara. Two soft marigold squares, one turned an eighth of a circle, make an eight-pointed star.
 * What the squares do says what she is doing: they line up when she sleeps and turn against each other when she works.
 */
class StarPose {
    /** How far the back square is turned from the front one, in degrees. 45 is a full star, 0 is a plain square. */
    var spread = 45f
    var turn = 0f
    /** Where the eyes look, each from -1 to 1. */
    var lookX = 0f
    var lookY = 0f
    /** 1 is open, 0 is a blink. */
    var open = 1f
    /** Above 0 the eyes become two happy arcs. */
    var smile = 0f
    var squash = 0f
    var swell = 0f
    /** From -1, worried, to 1, delighted. */
    var mood = .35f
}

private const val CLAY = """
uniform float2 at; uniform float side; uniform float wide; uniform float4 turns; uniform float3 sun; uniform float soft;
layout(color) uniform half4 front; layout(color) uniform half4 back; layout(color) uniform half4 air;
float box(float2 p, float b) { float k = b * .46; float2 q = abs(p) - b + k; return min(max(q.x, q.y), 0.) + length(max(q, 0.)) - k; }
// The height of the clay: round everywhere, with no ridge from corner to corner.
float rise(float2 p, float b) { float2 q = abs(p) / (b * 1.015); q *= q; float s = q.x * q.x * sqrt(sqrt(q.x)) + q.y * q.y * sqrt(sqrt(q.y)); float t = clamp(1. - s, 0., 1.); return sqrt(t) * .82 + t * .18; }
float2 rot(float2 p, float2 a) { return float2(p.x * a.x + p.y * a.y, p.y * a.x - p.x * a.y); }
half3 clay(float2 p, float2 a, float b, half3 base, float shade) {
    float e = b * .025; float2 q = rot(p, a);
    float2 g = float2(rise(q + float2(e, 0.), b) - rise(q - float2(e, 0.), b), rise(q + float2(0., e), b) - rise(q - float2(0., e), b)) / (2. * e) * b * .46;
    float3 n = normalize(float3(-g, 1.)); float3 l = normalize(float3(rot(sun.xy, a), sun.z)); float2 up = rot(float2(0., -1.), a);
    float d = dot(n, l) * .5 + .5; float lit = .34 + .86 * d * d; float3 h = normalize(l + float3(0., 0., 1.)); float s = max(dot(n, h), 0.); float edge = 1. - n.z;
    half3 c = base * half(lit * shade);
    // Light glows through where she is thin, the sky colours her upper edge, and one soft spot shines.
    c += base * half3(1., .52, .16) * half(edge * edge * .42 * shade); c += air.rgb * half(edge * .30 * clamp(dot(n.xy, up) + .35, 0., 1.)); c += half3(1., .98, .92) * half(pow(s, 70.) * .55 + pow(s, 12.) * .13);
    return c;
}
half4 main(float2 xy) {
    float2 p = xy - at; float df = box(rot(p, turns.zw), side); float db = box(rot(p, turns.xy), wide);
    float af = clamp(.5 - df / soft, 0., 1.); float ab = clamp(.5 - db / soft, 0., 1.);
    if (max(af, ab) <= 0.) return half4(0.);
    half3 c = half3(0.);
    if (af < 1.) c = clay(p, turns.xy, wide, back.rgb, mix(.74, 1.06, smoothstep(-.02, .26, df / side)));
    if (af > 0.) c = mix(c, clay(p, turns.zw, side, front.rgb, 1.), half(af));
    float o = max(af, ab); return half4(clamp(c, 0., 1.) * half(o), half(o));
}
"""

/** Draws Tara on any canvas, so the app, the floating companion and the widget all show the same star. */
class StarPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Path()
    private val clay: Any? = if (Build.VERSION.SDK_INT >= 33) RuntimeShader(CLAY) else null
    /** Where the light comes from: right, down and towards the person. */
    var sun = floatArrayOf(-.45f, -.72f, .62f)
    /** The colour of the air around her. */
    var air = 0xFF9FD0E6.toInt()

    private fun shade(c: Int, k: Float): Int { val f = { s: Int -> (((c shr s) and 255) * k).toInt().coerceIn(0, 255) }; return (0xFF shl 24) or (f(16) shl 16) or (f(8) shl 8) or f(0) }

    fun draw(c: Canvas, cx: Float, cy: Float, r: Float, p: StarPose, front: Int, back: Int, ink: Int, white: Int = -1) {
        c.save()
        c.translate(cx, cy)
        c.scale(1f + p.squash * .16f, 1f - p.squash * .16f)
        val side = r * .735f
        val b = r * .825f * (1f + p.swell * .16f)
        val tb = Math.toRadians((p.turn + p.spread).toDouble()); val tf = Math.toRadians((-p.turn * .5f).toDouble())
        if (Build.VERSION.SDK_INT >= 33 && c.isHardwareAccelerated) {
            val s = clay as RuntimeShader
            s.setFloatUniform("at", 0f, 0f); s.setFloatUniform("side", side); s.setFloatUniform("wide", b); s.setFloatUniform("soft", 1.1f)
            s.setFloatUniform("turns", cos(tb).toFloat(), sin(tb).toFloat(), cos(tf).toFloat(), sin(tf).toFloat()); s.setFloatUniform("sun", sun[0], sun[1], sun[2])
            s.setColorUniform("front", front); s.setColorUniform("back", back); s.setColorUniform("air", air)
            body.shader = s; val o = r * 1.32f; c.drawRect(-o, -o, o, o, body)
        } else {
            val soft = side * .46f
            fill.shader = android.graphics.RadialGradient(sun[0] * r * .7f, sun[1] * r * .7f, r * 2f, intArrayOf(shade(back, 1.12f), back, shade(back, .74f)), floatArrayOf(0f, .45f, 1f), android.graphics.Shader.TileMode.CLAMP)
            c.save(); c.rotate(p.turn + p.spread); c.drawRoundRect(-b, -b, b, b, soft, soft, fill); c.restore()
            fill.shader = android.graphics.RadialGradient(sun[0] * r * .55f, sun[1] * r * .55f, r * 1.75f, intArrayOf(shade(front, 1.16f), front, shade(front, .80f)), floatArrayOf(0f, .42f, 1f), android.graphics.Shader.TileMode.CLAMP)
            c.save(); c.rotate(-p.turn * .5f); c.drawRoundRect(-side, -side, side, side, soft, soft, fill); c.restore()
            fill.shader = null
        }
        face(c, r, p, ink, white)
        c.restore()
    }

    private fun face(c: Canvas, r: Float, p: StarPose, ink: Int, white: Int) {
        val gap = r * .295f
        val w = r * .185f
        val h = r * .235f
        val shiftX = p.lookX * r * .10f
        val shiftY = p.lookY * r * .085f - r * .09f
        if (p.mood > .55f || p.smile > .5f) { fill.color = 0x3CE0431C; for (s in intArrayOf(-1, 1)) c.drawOval(s * r * .52f + shiftX - r * .12f, shiftY + r * .25f, s * r * .52f + shiftX + r * .12f, shiftY + r * .40f, fill) }
        for (s in intArrayOf(-1, 1)) {
            val x = s * gap + shiftX
            if (p.smile > .5f) {
                pen.color = ink; pen.strokeWidth = r * .085f
                arc.reset(); arc.moveTo(x - w * .85f, shiftY + h * .28f); arc.quadTo(x, shiftY - h * .75f, x + w * .85f, shiftY + h * .28f)
                c.drawPath(arc, pen)
                continue
            }
            val o = p.open.coerceIn(0f, 1.25f)
            if (o < .14f) { pen.color = ink; pen.strokeWidth = r * .07f; c.drawLine(x - w * .8f, shiftY + h * .1f, x + w * .8f, shiftY + h * .1f, pen); continue }
            // The eyes sit in the clay, so they cast a little shadow at their upper rim.
            fill.color = 0x30401800; c.drawOval(x - w * 1.10f, shiftY - h * min(o, 1f) * 1.10f, x + w * 1.10f, shiftY + h * min(o, 1f) * 1.02f, fill)
            fill.color = white
            c.save()
            c.clipRect(x - w, shiftY - h * o, x + w, shiftY + h * o)
            c.drawOval(x - w, shiftY - h * min(o, 1f) - h * (1 - min(o, 1f)) * .2f, x + w, shiftY + h * min(o, 1f) + h * (1 - min(o, 1f)) * .2f, fill)
            fill.color = ink
            val pr = w * .68f
            val px = x + p.lookX * (w - pr) * .95f
            val py = shiftY + p.lookY * (h - pr) * .8f
            c.drawCircle(px, py, pr, fill)
            fill.color = white
            c.drawCircle(px - pr * .3f, py - pr * .36f, pr * .29f, fill); fill.color = 0x66FFFFFF; c.drawCircle(px + pr * .34f, py + pr * .36f, pr * .15f, fill)
            c.restore()
        }
        val my = shiftY + r * .36f; val mx = shiftX * 1.1f; val mw = r * (.13f + .05f * p.mood)
        pen.color = ink; pen.strokeWidth = r * .052f; arc.reset(); arc.moveTo(mx - mw, my); arc.quadTo(mx, my + r * .17f * p.mood, mx + mw, my); c.drawPath(arc, pen)
    }
}

/** Everything that moves about Tara, as springs. */
@Stable
class StarState {
    private val spread = Animatable(45f)
    private val turn = Animatable(0f)
    private val lookX = Animatable(0f)
    private val lookY = Animatable(0f)
    private val open = Animatable(1f)
    private val smile = Animatable(0f)
    private val squash = Animatable(0f)
    private val swell = Animatable(0f)
    private val feel = Animatable(.35f)
    var mood by mutableStateOf(Mood.IDLE)
    var gaze by mutableStateOf(Offset.Zero)
    private val pose = StarPose()

    /** Reads every value, so drawing repeats exactly when one of them moves. */
    fun pose(): StarPose = pose.apply {
        spread = this@StarState.spread.value; turn = this@StarState.turn.value; lookX = this@StarState.lookX.value; lookY = this@StarState.lookY.value
        open = this@StarState.open.value; smile = this@StarState.smile.value; squash = this@StarState.squash.value; swell = this@StarState.swell.value
        mood = feel.value
    }

    /** One small twist for every key pressed, so typing feels like winding her up. */
    suspend fun nudge(by: Float = 11f) = coroutineScope {
        launch { spread.animateTo(45f + by, spring(stiffness = 3000f)); spread.animateTo(45f, spring(dampingRatio = .38f, stiffness = 420f)) }
        launch { squash.animateTo(.25f, tween(40)); squash.animateTo(0f, spring(dampingRatio = .4f, stiffness = 600f)) }
    }

    suspend fun hear(level: Float) { swell.animateTo(level.coerceIn(0f, 1f), spring(stiffness = 1500f)) }

    suspend fun live(still: Boolean) = coroutineScope {
        launch { look() }
        launch { feel.animateTo(when (mood) { Mood.HAPPY -> 1f; Mood.SORRY -> -.7f; Mood.WORKING -> .12f; Mood.ASKING -> .2f; Mood.LISTENING -> .5f; Mood.ASLEEP -> .1f; Mood.IDLE -> .4f }, spring(stiffness = 260f)) }
        when (mood) {
            Mood.IDLE -> { settle(this); if (!still) blink() }
            Mood.LISTENING -> { settle(this, open = 1.18f); }
            Mood.WORKING -> {
                launch { smile.snapTo(0f); open.animateTo(.72f, tween(120)) }
                if (!still) while (true) { turn.animateTo(turn.value + 90f, tween(620, easing = { t -> t * t * (3 - 2 * t) })) } else settle(this)
            }
            Mood.HAPPY -> {
                settle(this)
                launch { spread.animateTo(135f, spring(dampingRatio = .55f, stiffness = 260f)); spread.snapTo(45f) }
                smile.snapTo(1f)
                squash.animateTo(-.35f, tween(90)); squash.animateTo(0f, spring(dampingRatio = .35f, stiffness = 380f))
                delay(900); smile.snapTo(0f); if (!still) blink()
            }
            Mood.ASKING -> { settle(this, open = 1.1f); turn.animateTo(12f, spring(dampingRatio = .5f, stiffness = 300f)) }
            Mood.SORRY -> { smile.snapTo(0f); launch { spread.animateTo(18f, spring(dampingRatio = .6f, stiffness = 200f)) }; open.animateTo(.5f, tween(160)) }
            Mood.ASLEEP -> { smile.snapTo(0f); launch { spread.animateTo(0f, spring(dampingRatio = .8f, stiffness = 60f)) }; open.animateTo(0f, tween(400)) }
        }
    }

    private fun settle(s: CoroutineScope, open: Float = 1f) {
        s.launch { spread.animateTo(45f, spring(dampingRatio = .5f, stiffness = 300f)) }
        s.launch { val rest = Math.round(turn.value / 90f) * 90f; turn.animateTo(rest, spring(dampingRatio = .7f, stiffness = 200f)); turn.snapTo(0f) }
        s.launch { smile.snapTo(0f); this@StarState.open.animateTo(open, spring(dampingRatio = .6f, stiffness = 700f)) }
        s.launch { swell.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
    }

    private suspend fun look() {
        val g = gaze
        val d = hypot(g.x, g.y)
        val k = if (d > 1f) 1f / d else 1f
        coroutineScope {
            launch { lookX.animateTo(g.x * k, spring(dampingRatio = .75f, stiffness = 420f)) }
            launch { lookY.animateTo(g.y * k, spring(dampingRatio = .75f, stiffness = 420f)) }
        }
    }

    private suspend fun blink() {
        while (true) {
            delay(Random.nextLong(2600, 6200))
            open.animateTo(0f, tween(70)); open.animateTo(1f, tween(120))
            if (Random.nextInt(5) == 0) { open.animateTo(0f, tween(60)); open.animateTo(1f, tween(110)) }
        }
    }
}

@Composable
fun Star(state: StarState, size: Dp, modifier: Modifier = Modifier, still: Boolean = LocalStill.current) {
    val paints = LocalPaints.current
    val painter = remember { StarPainter() }
    val h = LocalHeaven.current
    // Lit by the same sun or moon as the sky she is in.
    remember(h) { painter.sun = if (h.sun > -4) floatArrayOf((h.way - .5f) * 1.25f, -.80f, .62f) else floatArrayOf(.62f, -.62f, .70f); painter.air = (if (h.night > .5f) h.light else h.mid).toArgb() }
    LaunchedEffect(state.mood, state.gaze, still) { state.live(still) }
    Box(modifier.size(size).drawBehind {
        val p = state.pose()
        drawIntoCanvas { painter.draw(it.nativeCanvas, this.size.width / 2, this.size.height / 2, this.size.minDimension / 2 * .9f, p, paints.star.toArgb(), paints.starBack.toArgb(), 0xFF12241B.toInt()) }
    })
}

/** A point on a circle, clock style: 0 is the top and it runs clockwise. */
fun around(centre: Offset, r: Float, turn: Float): Offset = (turn * 2 * Math.PI - Math.PI / 2).let { Offset(centre.x + r * cos(it).toFloat(), centre.y + r * sin(it).toFloat()) }

internal fun near(a: Float, b: Float) = abs(a - b) < .01f
