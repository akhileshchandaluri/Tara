package dev.tara.app.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import dev.tara.app.phone.Clockwork
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** The colours of the sky at one moment, from straight up down to the horizon, and what stands in it. */
@Immutable
class Heaven(val top: Color, val mid: Color, val low: Color, /** Sunlight or moonlight. */ val light: Color, /** 0 by day, 1 deep in the night. */ val night: Float, /** Degrees above the horizon. */ val sun: Float, /** How far the sun has come, 0 at sunrise and 1 at sunset. */ val way: Float, /** How far into its month the moon is, 0 to 1. */ val moon: Float) {
    /** Text on the upper sky. */
    val ink get() = if (night > .3f || sun < 1) Color.White else Color(0xFF0C2236)
    val dim get() = night > .3f || sun < 1
}

private class Key(val sun: Float, val top: Long, val mid: Long, val low: Long, val light: Long)
/** Measured by eye from a rooftop: clear air after dark, peach before sunrise, haze at noon, amber in the evening. */
private val MORNING = listOf(
    Key(-18f, 0xFF0A1E33, 0xFF12344E, 0xFF24526A, 0xFFBFD7E6), Key(-9f, 0xFF16375A, 0xFF3C6A8C, 0xFFC9A79B, 0xFFFFE1C4), Key(-1f, 0xFF3A74A6, 0xFF9DBFCF, 0xFFFFC7A3, 0xFFFFD9A8),
    Key(8f, 0xFF4A95CB, 0xFF9FD0E6, 0xFFFFE6C8, 0xFFFFF0CE), Key(30f, 0xFF3C8FD2, 0xFF8AC8EC, 0xFFDDF1F6, 0xFFFFF7DE), Key(70f, 0xFF2F84CC, 0xFF7ABFEA, 0xFFCDEAF3, 0xFFFFFBEA)
)
private val EVENING = listOf(
    Key(-18f, 0xFF0A1E33, 0xFF12344E, 0xFF24526A, 0xFFBFD7E6), Key(-9f, 0xFF123252, 0xFF2F627E, 0xFFC58B62, 0xFFFFC9A0), Key(-1f, 0xFF2B6190, 0xFF8FA9B4, 0xFFFF9D66, 0xFFFFC07A),
    Key(8f, 0xFF418BC0, 0xFFA5CBD4, 0xFFFFD199, 0xFFFFE0A6), Key(30f, 0xFF3C8FD2, 0xFF8AC8EC, 0xFFDDF1F6, 0xFFFFF7DE), Key(70f, 0xFF2F84CC, 0xFF7ABFEA, 0xFFCDEAF3, 0xFFFFFBEA)
)

/** Where the sun is, near enough for a picture: from the date, the hour and a latitude in the middle of the country. */
fun heaven(now: LocalDateTime, latitude: Double = 19.0, least: Float = -90f, most: Float = 90f): Heaven {
    val rad = PI / 180; val day = now.dayOfYear
    val tilt = -23.44 * cos(rad * (360.0 / 365 * (day + 10)))
    // India's clocks run about half an hour from the sun on average, which nobody notices in a picture.
    val hour = now.hour + now.minute / 60.0; val angle = 15 * (hour - 12.2)
    val high = asin(sin(latitude * rad) * sin(tilt * rad) + cos(latitude * rad) * cos(tilt * rad) * cos(angle * rad)) / rad
    val s = high.toFloat().coerceIn(least, most)
    val keys = if (hour < 12.2) MORNING else EVENING
    val i = keys.indexOfLast { it.sun <= s }.coerceIn(0, keys.size - 2); val a = keys[i]; val b = keys[i + 1]; val k = ((s - a.sun) / (b.sun - a.sun)).coerceIn(0f, 1f)
    fun mix(x: Long, y: Long) = lerp(Color(x), Color(y), k)
    val month = ((now.toLocalDate().toEpochDay() - 10962.76) / 29.530588).let { (it - Math.floor(it)).toFloat() }
    return Heaven(mix(a.top, b.top), mix(a.mid, b.mid), mix(a.low, b.low), mix(a.light, b.light), ((-s - 3) / 9f).coerceIn(0f, 1f), s, ((hour - 6.1) / 12.2).toFloat(), month)
}

/** Another hour than the real one, for looking at every sky without waiting a day. Only the debug build ever sets it. */
var skyHour by androidx.compose.runtime.mutableStateOf<Float?>(null)

val LocalHeaven = staticCompositionLocalOf { heaven(LocalDateTime.of(2026, 1, 1, 10, 0)) }

/** The sky as it is now. It follows the clock, and stays on the dark or the bright side for people who chose one. */
@Composable
fun rememberHeaven(look: dev.tara.app.data.Look): Heaven {
    val now = minute()
    val at = skyHour?.let { Clockwork.local(now).toLocalDate().atStartOfDay().plusSeconds((it * 3600).toLong()) } ?: Clockwork.local(now)
    return remember(now / 60_000, look, skyHour) { heaven(at, least = if (look == dev.tara.app.data.Look.LIGHT) 6f else -90f, most = if (look == dev.tara.app.data.Look.DARK) -8f else 90f) }
}

private const val AIR = """
uniform float2 size; uniform float time; uniform float2 sun; uniform float glow; uniform float night; uniform float clouds;
layout(color) uniform half4 top; layout(color) uniform half4 mid; layout(color) uniform half4 low; layout(color) uniform half4 light;
float hash(float2 p) { float3 q = fract(float3(p.xyx) * .1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
float noise(float2 p) { float2 i = floor(p), f = fract(p); f = f * f * (3. - 2. * f); return mix(mix(hash(i), hash(i + float2(1, 0)), f.x), mix(hash(i + float2(0, 1)), hash(i + float2(1, 1)), f.x), f.y); }
float fbm(float2 p) { return noise(p) * .53 + noise(p * 2.03 + float2(17., 9.)) * .27 + noise(p * 4.1 + float2(5., 31.)) * .13 + noise(p * 8.3) * .07; }
half4 main(float2 xy) {
    float2 uv = xy / size;
    half3 c = mix(top.rgb, mid.rgb, half(smoothstep(0., .58, uv.y)));
    c = mix(c, low.rgb, half(smoothstep(.42, 1., uv.y)));
    float d = distance(xy, sun) / size.x;
    c += light.rgb * half(glow * (exp(-d * 2.6) * .30 + exp(-d * 9.) * .34));
    float2 q = float2(uv.x * 1.7 + time * .011, uv.y * size.y / size.x * 1.9);
    float n = fbm(q + fbm(q * 1.4 - time * .006) * .55);
    float k = smoothstep(.60 - clouds * .22, .92 - clouds * .12, n) * smoothstep(1.02, .55, uv.y) * smoothstep(-.1, .22, uv.y);
    // Lit from the side the sun is on, a little darker underneath.
    half3 puff = mix(mix(half3(1.), light.rgb, .4), mid.rgb, half(.25 + .35 * smoothstep(.65, 1., n)));
    puff = mix(puff, mix(mid.rgb, light.rgb, .22), half(night));
    c = mix(c, puff, half(k * mix(.78, .34, night)));
    c += half((hash(xy + fract(time) * 61.) - .5) * .014);
    return half4(c, 1.);
}
"""

@RequiresApi(33)
private class Air {
    val shader = RuntimeShader(AIR); val paint = android.graphics.Paint()
    fun draw(s: DrawScope, h: Heaven, sun: Offset, t: Float, clouds: Float) = s.drawIntoCanvas { c ->
        shader.setFloatUniform("size", s.size.width, s.size.height); shader.setFloatUniform("time", t); shader.setFloatUniform("sun", sun.x, sun.y); shader.setFloatUniform("glow", if (h.night > .6f) .5f else 1f); shader.setFloatUniform("night", h.night); shader.setFloatUniform("clouds", clouds)
        shader.setColorUniform("top", h.top.toArgb()); shader.setColorUniform("mid", h.mid.toArgb()); shader.setColorUniform("low", h.low.toArgb()); shader.setColorUniform("light", h.light.toArgb())
        paint.shader = shader; c.nativeCanvas.drawRect(0f, 0f, s.size.width, s.size.height, paint)
    }
}

/** A clock for things that drift. It ticks a few times a second, because nobody can see a cloud move between two frames. */
@Composable
fun drift(still: Boolean, step: Long = 66): () -> Float {
    var t by remember { mutableFloatStateOf(4f) }
    LaunchedEffect(still) { val from = System.nanoTime(); val at = t; while (!still) { delay(step); t = at + (System.nanoTime() - from) / 1e9f } }
    return { t }
}

/**
 * The sky over the rooftops, as it is outside right now. [ground] is how much of the height the roofs take. It is drawn
 * small and enlarged, which looks the same for something this soft and costs a ninth of the work.
 */
@Composable
fun Sky(h: Heaven, modifier: Modifier = Modifier, still: Boolean = LocalStill.current, ground: Float = .2f, clouds: Float = .45f, body: Boolean = true, roofs: Boolean = true) {
    val t = drift(still)
    val air = if (Build.VERSION.SDK_INT >= 33) remember { Air() } else null
    val stars = remember { Random(8).let { r -> List(90) { floatArrayOf(r.nextFloat(), r.nextFloat() * .78f, .35f + r.nextFloat() * r.nextFloat() * 1.5f, r.nextFloat() * 6.28f) } } }
    val town = remember { Town(Random(27)) }
    val show by animateFloatAsState(h.night, if (still) snap() else tween(900), label = "night")
    Box(modifier) {
        Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawBehind {
            val at = place(h, size, ground)
            if (air != null && Build.VERSION.SDK_INT >= 33) air.draw(this, h, at, t(), clouds)
            else { drawRect(Brush.verticalGradient(0f to h.top, .55f to h.mid, 1f to h.low)); drawCircle(Brush.radialGradient(listOf(h.light.copy(alpha = .55f), h.light.copy(alpha = 0f)), at, size.width * .7f), size.width * .7f, at) }
        })
        Box(Modifier.fillMaxSize().drawBehind {
            if (show > .02f) for (s in stars) { val y = s[1] * size.height; drawCircle(Color.White, s[2] * 1.5.dp.toPx(), Offset(s[0] * size.width, y), alpha = show * (.45f + .4f * sin(if (still) s[3] else t() * (.5f + s[2]) + s[3])).coerceIn(.1f, .9f) * (1 - s[1] * .7f)) }
            if (body) sunOrMoon(h, place(h, size, ground))
        })
        if (roofs) Box(Modifier.fillMaxSize().drawBehind { town.draw(this, h, ground, if (still) 0f else t()) })
    }
}

/** The sun climbs from the left, stands high at noon and sets on the right. The moon does the same at night. */
private fun place(h: Heaven, s: Size, ground: Float): Offset {
    val floor = s.height * (1 - ground)
    if (h.sun > -4) { val x = .10f + .80f * h.way.coerceIn(0f, 1f); return Offset(s.width * x, floor - (floor * .80f) * sin((h.sun.coerceIn(-4f, 62f) + 4) / 66f * PI.toFloat() / 2)) }
    return Offset(s.width * .80f, floor * .20f)
}

private fun DrawScope.sunOrMoon(h: Heaven, at: Offset) {
    val r = 21.dp.toPx()
    if (h.sun > -4) { drawCircle(h.light.copy(alpha = .28f), r * 1.7f, at); drawCircle(lerp(h.light, Color.White, .55f), r, at) }
    else {
        // The real phase: how much of the disc is lit tonight, and from which side.
        val lit = Color(0xFFF3F1E4); drawCircle(Brush.radialGradient(listOf(lit.copy(alpha = .34f), lit.copy(alpha = .07f), Color.Transparent), at, r * 3.4f), r * 3.4f, at); drawCircle(lerp(h.top, lit, .16f), r, at)
        val k = cos(h.moon * 2 * PI.toFloat()); val right = h.moon < .5f
        val p = Path().apply {
            val box = androidx.compose.ui.geometry.Rect(at, r); arcTo(box, -90f, if (right) 180f else -180f, true)
            val w = abs(k) * r; arcTo(androidx.compose.ui.geometry.Rect(at.x - w, at.y - r, at.x + w, at.y + r), 90f, if ((k > 0) == right) -180f else 180f, false); close()
        }
        drawPath(p, lit)
        // The dark plains everyone knows the face of the moon by.
        clipPath(p) { for ((x, y, k2) in listOf(Triple(-.30f, -.28f, .30f), Triple(.10f, -.40f, .20f), Triple(-.42f, .12f, .24f), Triple(.30f, -.05f, .17f), Triple(-.05f, .45f, .15f))) drawCircle(Color(0xFFCFCDBB), r * k2, at + Offset(x * r, y * r), .75f) }
    }
}

/** A town of flat roofs: water tanks, stair heads, washing lines, and windows that light up in the evening. */
private class Town(r: Random) {
    private class House(val x: Float, val w: Float, val h: Float, val tank: Float, val stair: Float, val lit: List<Boolean>, val mast: Boolean)
    private val rows = List(3) { row -> var x = -.05f; buildList { while (x < 1.05f) { val w = (.09f + r.nextFloat() * .13f) * (1 + row * .35f); add(House(x, w, .35f + r.nextFloat() * .55f, if (r.nextFloat() < .42f) r.nextFloat() * .6f + .1f else -1f, if (r.nextFloat() < .5f) r.nextFloat() * .55f else -1f, List(18) { r.nextFloat() < .34f }, r.nextFloat() < .3f)); x += w + if (r.nextFloat() < .2f) .015f else 0f } } }
    private val hills = List(9) { r.nextFloat() }

    fun draw(s: DrawScope, h: Heaven, ground: Float, t: Float) = with(s) {
        val base = size.height; val tall = size.height * ground; val floor = base - tall
        val shade = lerp(Color(0xFF183A48), Color(0xFF071521), h.night)
        fun tone(far: Float) = lerp(lerp(h.low, h.mid, .35f), shade, far)
        // Hills far away, almost the colour of the air.
        val p = Path().apply { moveTo(0f, base); val n = hills.size - 1; for (i in 0..n) { val x = size.width * i / n; val y = floor + tall * (.02f + hills[i] * .16f); if (i == 0) lineTo(x, y) else { val px = size.width * (i - 1) / n; cubicTo(px + (x - px) / 2, floor + tall * (.02f + hills[i - 1] * .16f), px + (x - px) / 2, y, x, y) } }; lineTo(size.width, base); close() }
        drawPath(p, tone(.22f))
        rows.forEachIndexed { row, houses ->
            val c = tone(.40f + row * .24f); val top = floor + tall * (.16f + row * .20f); val room = tall * .42f; val edge = lerp(c, h.light, if (h.night > .5f) .10f else .30f)
            for (b in houses) {
                val x = b.x * size.width; val w = b.w * size.width; val y = top + room * (1 - b.h) * .8f
                drawRect(c, Offset(x, y), Size(w + 1, base - y)); drawRect(edge, Offset(x, y), Size(w, 1.6.dp.toPx()))
                val u = 5.dp.toPx() * (1 + row * .4f)
                if (b.stair >= 0) { val sx = x + w * b.stair; drawRect(c, Offset(sx, y - u * 2.6f), Size(u * 4.2f, u * 2.7f)); drawRect(edge, Offset(sx, y - u * 2.6f), Size(u * 4.2f, 1.3.dp.toPx())) }
                if (b.tank >= 0 && b.stair !in b.tank - .3f..b.tank + .3f) { val tx = x + w * b.tank; drawRoundRect(c, Offset(tx, y - u * 2.5f), Size(u * 2.6f, u * 2.5f), CornerRadius(u * .8f)); drawRect(c, Offset(tx + u * .8f, y - u * 3f), Size(u, u)) }
                if (b.mast) { val mx = x + w * .8f; drawLine(c, Offset(mx, y), Offset(mx, y - u * 4.4f), 1.4.dp.toPx()); for (k in 0..2) drawLine(c, Offset(mx - u * (1.2f - k * .3f), y - u * (4.2f - k * .6f)), Offset(mx + u * (1.2f - k * .3f), y - u * (4.2f - k * .6f)), 1.1.dp.toPx()) }
                if (row > 0) { val cols = maxOf(1, (w / (u * 3.4f)).toInt()); for (i in 0 until cols * 3) if (b.lit[i % b.lit.size]) { val wx = x + w * (i % cols + .5f) / cols - u * .5f; val wy = y + u * (1.7f + 2.7f * (i / cols)); if (wy < base) drawRect(if (h.night > .15f) Color(0xFFFFC765).copy(alpha = (.35f + .5f * h.night)) else lerp(c, h.mid, .22f), Offset(wx, wy), Size(u * 1.05f, u * 1.35f)) } }
            }
        }
        // The street below is dark, so whatever is written over it stays easy to read.
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, lerp(shade, Color(0xFF04121F), .55f).copy(alpha = .94f)), base - tall * .62f, base - tall * .10f), Offset(0f, base - tall * .62f), Size(size.width, tall * .62f))
        // Washing between two roofs, moving with the wind.
        val y = floor + tall * .52f; val a = Offset(size.width * .06f, y); val z = Offset(size.width * .36f, y - 5.dp.toPx()); val sag = 9.dp.toPx()
        val line = Path().apply { moveTo(a.x, a.y); quadraticTo((a.x + z.x) / 2, y + sag, z.x, z.y) }; drawPath(line, shade.copy(alpha = .75f), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
        listOf(0xFFD1105F, 0xFFFFC400, 0xFFEEF5EA, 0xFF00697F, 0xFFB8431D).forEachIndexed { i, c -> val k = .16f + i * .16f; val x = a.x + (z.x - a.x) * k; val yy = a.y + (z.y - a.y) * k + sag * 2 * k * (1 - k) * 1f; val sway = sin(t * 1.3f + i) * 2.2.dp.toPx(); val w = 8.dp.toPx(); val hh = (9 + i * 7 % 6).dp.toPx()
            drawPath(Path().apply { moveTo(x, yy); lineTo(x + w, yy); lineTo(x + w + sway, yy + hh); lineTo(x + sway, yy + hh); close() }, lerp(Color(c), shade, .28f + h.night * .42f)) }
    }
}
