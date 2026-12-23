package dev.tara.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.tara.engine.Act
import dev.tara.engine.Domain
import dev.tara.engine.domain
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Kite paper: thin, a little uneven, with fibres in it. Made once and tiled wherever colour is supposed to be paper. */
object Paper {
    private const val SIDE = 256
    private val fibres: ImageBitmap by lazy {
        val r = Random(5); val px = IntArray(SIDE * SIDE) { 0x7f }
        fun dab(x: Int, y: Int, v: Int) { val i = Math.floorMod(y, SIDE) * SIDE + Math.floorMod(x, SIDE); px[i] = (px[i] + v).coerceIn(0, 255) }
        for (i in px.indices) px[i] = (px[i] + r.nextInt(-9, 10))
        repeat(420) { var x = r.nextFloat() * SIDE; var y = r.nextFloat() * SIDE; var a = r.nextFloat() * 6.28f; val v = if (r.nextBoolean()) 26 else -22; repeat(14 + r.nextInt(34)) { dab(x.toInt(), y.toInt(), v); x += cos(a); y += sin(a); a += (r.nextFloat() - .5f) * .35f } }
        android.graphics.Bitmap.createBitmap(IntArray(px.size) { val v = px[it]; if (v > 0x7f) ((v - 0x7f) * 2).coerceAtMost(255) shl 24 or 0xffffff else ((0x7f - v) * 2).coerceAtMost(255) shl 24 }, SIDE, SIDE, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val brush: ShaderBrush by lazy { ShaderBrush(ImageShader(fibres, TileMode.Repeated, TileMode.Repeated)) }
}

/** Lays fibres over whatever colour is there. */
fun DrawScope.fibres(at: Offset = Offset.Zero, size: Size = this.size, alpha: Float = .5f) = drawRect(Paper.brush, at, size, alpha = alpha)

/** The outline of a patang: a bow across the shoulders, a spine down the middle and a small fin at the foot. */
private fun kite(w: Float, h: Float) = Path().apply {
    val y = -h * .10f
    moveTo(0f, -h * .5f); quadraticTo(w * .20f, -h * .34f, w * .5f, y); lineTo(0f, h * .5f); lineTo(-w * .5f, y); quadraticTo(-w * .20f, -h * .34f, 0f, -h * .5f); close()
}

fun DrawScope.patang(centre: Offset, w: Float, g: Pigment, glyph: Glyph, light: Float, flutter: Float) {
    val h = w * 1.16f; val body = kite(w, h)
    val second = if (g.solid.dim()) lerp(g.solid, Color.White, .34f) else lerp(g.solid, Color(0xFFF07C12), .55f)
    drawContext.transform.translate(centre.x, centre.y)
    // Its shadow falls on the air behind it, which is what lifts it off the sky.
    drawContext.transform.translate(w * .05f, w * .09f); drawPath(body, Color(0xFF04121F), alpha = .14f); drawContext.transform.translate(-w * .05f, -w * .09f)
    val fin = Path().apply { moveTo(0f, h * .43f); lineTo(w * .13f, h * .66f); quadraticTo(0f, h * .61f + flutter * w * .03f, -w * .13f, h * .66f); close() }
    drawPath(fin, second)
    drawPath(body, g.solid)
    clipPath(body) {
        // Two papers meet along the spine, and the sun comes through the thinner one.
        drawPath(Path().apply { moveTo(0f, -h * .5f); lineTo(w * .5f, -h * .10f); lineTo(0f, h * .5f); close() }, second, alpha = .92f)
        drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = .30f * light), Color.Transparent, Color.Black.copy(alpha = .16f)), Offset(-w * .4f, -h * .5f), Offset(w * .3f, h * .5f)), Offset(-w, -h), Size(w * 2, h * 2))
        fibres(Offset(-w, -h), Size(w * 2, h * 2), .55f)
    }
    val stick = lerp(g.on, g.solid, .25f)
    drawLine(stick, Offset(0f, -h * .5f), Offset(0f, h * .5f), 1.6f * density, alpha = .55f)
    drawPath(Path().apply { moveTo(-w * .5f, -h * .10f); quadraticTo(0f, -h * .52f, w * .5f, -h * .10f) }, stick, .55f, Stroke(1.6f * density, cap = StrokeCap.Round))
    // The icon sits on a round of paper glued over the crossing, the way a champion's mark does.
    val r = w * .225f; val at = Offset(0f, h * .02f); drawCircle(lerp(Color.White, g.solid, .06f), r, at); drawCircle(Color.Black.copy(alpha = .10f), r, at, style = Stroke(1f * density))
    glyph.draw(this, g.deep.let { if (it.dim()) it else Color(0xFF12241B) }, r * 1.28f, at.x - r * .64f, at.y - r * .64f, 2.2f)
    drawContext.transform.translate(-centre.x, -centre.y)
}

/** On a small phone three have to do, side by side, or their names would run into one another. */
private val FEW = listOf(Offset(.81f, .34f), Offset(.19f, .30f), Offset(.50f, .0f))
/** Where up to five kites hang, as shares of the sky around Tara. The likeliest is closest to the thumb. */
private val HANG = listOf(Offset(.83f, .46f), Offset(.17f, .42f), Offset(.77f, .07f), Offset(.23f, .04f), Offset(.50f, .22f))

/** A second hand for things that sway. It follows the screen's own rhythm and stops when nothing should move. */
@Composable
fun sway(still: Boolean): () -> Float {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(still) { if (!still) { val from = withFrameNanos { it }; val at = t; while (true) withFrameNanos { t = at + (it - from) / 1e9f } } }
    return { t }
}

/**
 * What Tara thinks comes next, flown as kites on her strings. Pressing one runs it, and its paper opens up into the
 * screen that shows how it went.
 */
@Composable
fun Kites(offers: List<Pair<String, Act?>>, tara: () -> Offset, modifier: Modifier = Modifier, wind: () -> Float, pick: (String, Offset) -> Unit) {
    val p = LocalPaints.current; val h = LocalHeaven.current; val still = LocalStill.current; val d = LocalDensity.current.density
    val rise = remember { List(HANG.size) { Animatable(if (still) 1f else 0f) } }
    LaunchedEffect(offers.size) { if (!still) HANG.indices.forEach { i -> launch { delay(70L * i); rise[i].animateTo(1f, spring(dampingRatio = .68f, stiffness = 120f)) } } }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat(); val t = constraints.maxHeight.toFloat(); val side = 82f * d; val spots = if (t < 470 * d) FEW else HANG; val some = offers.take(spots.size)
        fun hang(i: Int): Offset { val a = spots[i]; val s = wind(); val up = rise[i].value; val home = Offset(a.x * w, side * .7f + a.y * (t - side * 1.9f)); return home + Offset(sin(s * .62f + i * 1.9f) * 7 * d, sin(s * .83f + i * 2.7f) * 6 * d + (1 - up) * (t * .5f)) }
        fun lean(i: Int) = sin(wind() * .7f + i * 1.3f) * 4.5f + (spots[i].x - .5f) * 16f
        // Threads, slack in the middle, all leading to her.
        Box(Modifier.fillMaxSize().drawBehind { val to = tara(); some.indices.forEach { i -> val a = hang(i) + Offset(0f, side * .5f); val mid = Offset((a.x + to.x) / 2, (a.y + to.y) / 2 + 20 * d + sin(wind() * 1.1f + i) * 4 * d); drawPath(Path().apply { moveTo(a.x, a.y); quadraticTo(mid.x, mid.y, to.x, to.y) }, h.ink, .42f * rise[i].value, Stroke(1.1f * d)) } })
        some.forEachIndexed { i, (text, a) ->
            key(text) {
                val g = p.of(a?.domain ?: Domain.APPS); val glyph = a?.glyph ?: Glyph.HELP
                Column(
                    Modifier.graphicsLayer { val c = hang(i); translationX = (c.x - 62 * d).coerceIn(4 * d, w - 128 * d); translationY = c.y - side * .62f; alpha = rise[i].value.coerceIn(0f, 1f) }.width(124.dp)
                        .hit(text, give = .90f, round = 24.dp) { pick(text, hang(i)) }.semantics { contentDescription = text }, horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.size(100.dp, 108.dp).graphicsLayer { rotationZ = lean(i) }.drawBehind { patang(Offset(size.width / 2, size.height * .46f), 82.dp.toPx(), g, glyph, if (h.night > .5f) .35f else 1f, sin(wind() * 5 + i)) })
                    Words(text.replaceFirstChar(Char::uppercase), Modifier.padding(horizontal = 2.dp), Type.smallStrong.copy(textAlign = TextAlign.Center, shadow = Shadow(if (h.dim) Color.Black.copy(alpha = .45f) else Color.White.copy(alpha = .75f), blurRadius = 9f)), h.ink, 2)
                }
            }
        }
    }
}
