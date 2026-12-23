package dev.tara.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as Tint
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tara.engine.Stroke

/** Turns the lines of a drawing into something Android can draw, on the screen as well as into a file. */
class Art(val strokes: List<Stroke>) {
    /** One shape: its outline, holes included, and how it is coloured. */
    private class Shape(val path: Path, val from: Stroke, val long: Float)
    private val shapes: List<Shape> = buildList {
        var i = 0
        while (i < strokes.size) {
            val first = strokes[i]; val p = Path().apply { fillType = Path.FillType.EVEN_ODD }; var long = 0f
            do { val q = strokes[i].at; p.moveTo(q[0], q[1]); for (k in 2 until q.size step 2) p.lineTo(q[k], q[k + 1]); if (strokes[i].closed) p.close(); long += strokes[i].long; i++ } while (i < strokes.size && strokes[i].joined)
            add(Shape(p, first, long))
        }
    }
    val size get() = shapes.size
    /** How long a hand would take for shape [i], in milliseconds. */
    fun time(i: Int) = (shapes[i].long * .30f).coerceIn(70f, 620f)

    /** Draws the first [upTo] shapes, the last one only as far as the pencil has got. Returns where the pencil is. */
    fun paint(c: Canvas, side: Float, upTo: Float = size.toFloat()): FloatArray? {
        val k = side / 1000f; val ink = Paint(Paint.ANTI_ALIAS_FLAG); var tip: FloatArray? = null
        c.save(); c.scale(k, k); c.clipRect(0f, 0f, 1000f, 1000f)
        for ((i, s) in shapes.withIndex()) {
            val t = (upTo - i).coerceIn(0f, 1f); if (t <= 0f) break
            // The outline comes first, the way someone would draw it, and the colour flows in after it.
            val line = (t / .72f).coerceAtMost(1f); val wash = ((t - .5f) / .5f).coerceIn(0f, 1f)
            s.from.fill?.let { v -> if (wash > 0) { ink.style = Paint.Style.FILL; ink.color = v; ink.alpha = (Tint.alpha(v) * wash).toInt(); c.drawPath(s.path, ink) } }
            val own = s.from.ink; if (own == null && t >= 1f) continue
            ink.style = Paint.Style.STROKE; ink.strokeCap = Paint.Cap.ROUND; ink.strokeJoin = Paint.Join.ROUND
            if (own != null) { ink.color = own; ink.strokeWidth = s.from.wide } else { val v = s.from.fill ?: Tint.GRAY; ink.color = Tint.rgb(Tint.red(v) * 6 / 10, Tint.green(v) * 6 / 10, Tint.blue(v) * 6 / 10); ink.alpha = (200 * (1 - wash)).toInt(); ink.strokeWidth = 3.5f }
            if (line >= 1f) c.drawPath(s.path, ink) else {
                val m = PathMeasure(s.path, false); var left = s.long * line; val part = Path(); val at = FloatArray(2)
                do { val n = m.length; if (left <= 0) break; m.getSegment(0f, minOf(left, n), part, true); m.getPosTan(minOf(left, n), at, null); left -= n } while (m.nextContour())
                c.drawPath(part, ink); tip = floatArrayOf(at[0] * k, at[1] * k)
            }
        }
        c.restore(); return tip
    }

    fun picture(side: Int = 2048): Bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { b -> Canvas(b).let { c -> c.drawColor(Tint.WHITE); paint(c, side.toFloat()) } }
}

/** The page Tara draws on. Shapes that arrive are drawn one after another, quicker when many are waiting. */
@Composable
fun Easel(strokes: List<Stroke>, side: Dp, modifier: Modifier = Modifier, /** A finished drawing is shown as it is. */ ready: Boolean = false, what: String = "") {
    val art = remember(strokes) { Art(strokes) }
    val still = LocalStill.current
    var at by remember(ready) { mutableFloatStateOf(if (ready || still) 1e6f else 0f) }
    val now by rememberUpdatedState(art)
    LaunchedEffect(ready, still) { if (ready || still) return@LaunchedEffect; var t = 0L; while (true) withFrameNanos { f -> if (t > 0 && at < now.size) { val i = at.toInt(); val rush = 1f + (now.size - i - 2).coerceAtLeast(0) * .28f; at = (at + (f - t) / 1e6f / now.time(i) * rush).coerceAtMost(now.size.toFloat()) }; t = f } }
    Box(modifier.size(side).shadow(16.dp, RoundedCornerShape(26.dp), ambientColor = Color(0x5504121F), spotColor = Color(0x8804121F)).clip(RoundedCornerShape(26.dp)).background(Color.White).drawBehind { fibres(alpha = .07f) }.semantics { contentDescription = if (what.isEmpty()) "Drawing" else "A drawing of $what" }) {
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { c ->
                val tip = art.paint(c.nativeCanvas, size.width, at)
                // The pencil rests for a moment where it is while the next line is on its way.
                if (tip != null) { val d = 1.dp.toPx(); val p = Paint(Paint.ANTI_ALIAS_FLAG); c.nativeCanvas.apply { save(); translate(tip[0], tip[1]); rotate(38f); p.color = 0xFF2B2B2B.toInt(); drawPath(Path().apply { moveTo(0f, 0f); lineTo(-3 * d, -9 * d); lineTo(3 * d, -9 * d); close() }, p); p.color = 0xFFF1D2A2.toInt(); drawPath(Path().apply { moveTo(-3 * d, -9 * d); lineTo(-5 * d, -15 * d); lineTo(5 * d, -15 * d); lineTo(3 * d, -9 * d); close() }, p); p.color = 0xFFFFB020.toInt(); drawRect(-5 * d, -62 * d, 5 * d, -15 * d, p); p.color = 0xFFD98B00.toInt(); drawRect(1.5f * d, -62 * d, 5 * d, -15 * d, p); p.color = 0xFFE8558B.toInt(); drawRoundRect(-5 * d, -70 * d, 5 * d, -62 * d, 3 * d, 3 * d, p); restore() } }
            }
        }
    }
}
