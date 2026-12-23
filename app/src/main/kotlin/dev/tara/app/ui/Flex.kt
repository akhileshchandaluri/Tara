package dev.tara.app.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import dev.tara.app.R

/**
 * Tara's big type. The typeface can be stretched and thickened like rubber, so every line is made exactly as wide
 * as the space it has. Measuring happens at three widths only and is interpolated, which keeps it far below a frame.
 */
object Rubber {
    private lateinit var face: Typeface
    private val paints = HashMap<Int, Paint>()
    private val widths = object : LinkedHashMap<String, FloatArray>(256, .75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, FloatArray>) = size > 600
    }
    private val stops = floatArrayOf(25f, 100f, 151f)
    private const val SIZE = 200f

    fun ready(context: Context) { if (!::face.isInitialized) face = ResourcesCompat.getFont(context, R.font.tara) ?: Typeface.DEFAULT_BOLD }

    /** Settings are rounded, so an animation reuses a handful of faces instead of making one per frame. */
    @Synchronized fun paint(weight: Float, width: Float): Paint {
        val g = (weight / 20).toInt() * 20
        val w = (width / 2).toInt() * 2 + 1
        return paints.getOrPut(g * 1000 + w) {
            if (paints.size > 220) paints.clear()
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = face; textSize = SIZE; fontVariationSettings = "'wght' $g, 'wdth' $w, 'opsz' 144" }
        }
    }

    @Synchronized private fun masters(s: String, weight: Float): FloatArray = widths.getOrPut("$weight|$s") { FloatArray(3) { paint(weight, stops[it]).measureText(s) / SIZE } }

    /** How wide [s] is at size 1 when stretched to [width]. */
    fun measure(s: String, weight: Float, width: Float): Float {
        val m = masters(s, weight)
        return if (width <= 100f) m[0] + (m[1] - m[0]) * (width - 25f) / 75f else m[1] + (m[2] - m[1]) * (width - 100f) / 51f
    }

    /** The stretch at which [s] fills [room], kept between [least] and [most]. */
    fun stretch(s: String, weight: Float, size: Float, room: Float, least: Float, most: Float): Float {
        val m = masters(s, weight)
        val want = room / size
        val w = if (want <= m[1]) 25f + 75f * (want - m[0]) / (m[1] - m[0]).coerceAtLeast(.001f) else 100f + 51f * (want - m[1]) / (m[2] - m[1]).coerceAtLeast(.001f)
        return w.coerceIn(least, most)
    }

    class Line(val text: String, val width: Float)
    class Fit(val size: Float, val lines: List<Line>, val leading: Float) { val height get() = leading * lines.size }

    /** Breaks and stretches [text] into the largest block that fits [room] by [tall]. */
    fun fit(text: String, weight: Float, room: Float, tall: Float, biggest: Float, smallest: Float, maxLines: Int, least: Float = 62f, most: Float = 151f): Fit {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty() || room <= 0) return Fit(smallest, emptyList(), smallest)
        var size = biggest
        while (true) {
            val lines = wrap(words, weight, size, room, least, maxLines)
            val leading = size * LEADING
            if (lines != null && lines.size * leading <= tall + 1) return Fit(size, lines.map { Line(it, stretch(it, weight, size, room, least, most)) }, leading)
            if (size <= smallest) break
            size = maxOf(smallest, size * .93f)
        }
        // Too much to say at any size: show what fits and end with an ellipsis.
        val n = minOf(maxLines, maxOf(1, (tall / (smallest * LEADING)).toInt()))
        val out = ArrayList<String>()
        var rest = words
        while (out.size < n && rest.isNotEmpty()) {
            var take = 1
            while (take < rest.size && measure(rest.take(take + 1).joinToString(" "), weight, least) * smallest <= room) take++
            out += rest.take(take).joinToString(" ")
            rest = rest.drop(take)
        }
        var last = out.last() + if (rest.isNotEmpty()) "…" else ""
        while (last.length > 2 && measure(last, weight, least) * smallest > room) last = last.dropLast(2).trimEnd('…', ' ') + "…"
        out[out.size - 1] = last
        return Fit(smallest, out.map { Line(it, stretch(it, weight, smallest, room, least, most)) }, smallest * LEADING)
    }

    /** The fewest lines that hold every word, then evened out so no line is left with a scrap. */
    private fun wrap(words: List<String>, weight: Float, size: Float, room: Float, least: Float, maxLines: Int): List<String>? {
        fun fill(limit: Float): List<String>? {
            val out = ArrayList<String>()
            var line = ""
            for (w in words) {
                val longer = if (line.isEmpty()) w else "$line $w"
                if (measure(longer, weight, least) * size <= limit) line = longer
                else { if (line.isEmpty() || measure(w, weight, least) * size > limit) return null; out += line; line = w }
            }
            out += line
            return out.takeIf { it.size <= maxLines }
        }
        var best = fill(room) ?: return null
        if (best.size == 1) return best
        var limit = room
        while (limit > room * .4f) { limit *= .95f; val tighter = fill(limit) ?: break; if (tighter.size > best.size) break; best = tighter }
        return best
    }

    /** [space] says how much room a line has between two heights, for when something is standing in its way. */
    fun draw(scope: DrawScope, fit: Fit, weight: Float, color: Color, x: Float = 0f, y: Float = 0f, space: ((Float, Float) -> Float)? = null) = scope.drawIntoCanvas { c ->
        fit.lines.forEachIndexed { i, l ->
            var width = l.width
            var size = fit.size
            val base = y + fit.leading * i + fit.size * ASCENT
            val room = space?.invoke(base - fit.size * CAP, base) ?: Float.MAX_VALUE
            if (measure(l.text, weight, width) * size > room) {
                width = stretch(l.text, weight, size, room, 25f, width)
                size = minOf(size, room / measure(l.text, weight, width))
            }
            val p = paint(weight, width)
            p.textSize = size
            p.color = color.toArgb()
            c.nativeCanvas.drawText(l.text, x, base, p)
            p.textSize = SIZE
        }
    }

    const val LEADING = 1.0f
    private const val ASCENT = .79f
    private const val CAP = .72f
}

/** Where the star is standing, in pixels from the corner of the window. Big words squeeze aside for her as she passes. */
@Stable
class Perch(val x: () -> Float, val y: () -> Float, val radius: () -> Float)
val LocalPerch = staticCompositionLocalOf<Perch?> { null }

/** A headline as large as its box allows. Its weight can say something: loud things are heavy, quiet things are thin. */
@Composable
fun Flex(
    text: String, modifier: Modifier = Modifier, color: Color = LocalPaints.current.ink, max: TextUnit = 64.sp, min: TextUnit = 22.sp, lines: Int = 3, weight: Float = 780f,
    tall: Dp = Dp.Infinity, least: Float = 62f, most: Float = 151f, title: Boolean = false, says: String = text
) {
    val context = LocalContext.current
    Rubber.ready(context)
    val density = LocalDensity.current
    val perch = LocalPerch.current
    var at by remember { mutableStateOf(Offset.Zero) }
    val heavy = remember { Animatable(weight) }
    LaunchedEffect(weight) { heavy.animateTo(weight, spring(stiffness = 500f)) }
    BoxWithConstraints(modifier.semantics(mergeDescendants = true) { contentDescription = says; if (title) heading() }) {
        val room = constraints.maxWidth.toFloat()
        val high = with(density) { if (tall == Dp.Infinity) (if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else Float.MAX_VALUE) else tall.toPx() }
        val fit = remember(text, room, high, density, weight, lines, least, most, max, min) { with(density) { Rubber.fit(text, weight, room, high, max.toPx(), min.toPx(), lines, least, most) } }
        Canvas(Modifier.width(maxWidth).height(with(density) { fit.height.toDp() }).onGloballyPositioned { at = it.positionInRoot() }) {
            val soft = 14 * density.density
            Rubber.draw(this, fit, heavy.value, color, space = perch?.let { s -> { top, bottom ->
                val y = s.y() - at.y
                val off = maxOf(top - y, y - bottom, 0f)
                // Starts giving way a little before she arrives, so nothing jumps.
                val near = ((s.radius() + soft - off) / soft).coerceIn(0f, 1f)
                val free = s.x() - at.x - s.radius() - soft * .6f
                if (near == 0f || free >= room) room else (room + (free - room) * near).coerceAtLeast(room * .3f)
            } })
        }
    }
}
