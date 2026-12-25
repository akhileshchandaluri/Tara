package dev.tara.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The model that reads the letters in a picture has never seen a rupee sign. It takes it for a 7, a 2 or an F, and ₹95 would become 795.
 * Its shape tells it apart from everything else: two bars across the top, nothing on the left between them, and a single leg.
 */
object Rupee {
    private val sum = Regex("(?<![\\p{L}\\d.,])([^\\s\\d₹(+\\-]?)(\\d[\\d,]*(?:\\.\\d{1,2})?)")

    /** [text] with the sign put where it stands in the picture. [at] is where on the line each of its letters stands, [v] the picture of the line, [w] by [h], one colour after the other. */
    fun mend(text: String, at: IntArray, v: FloatArray, w: Int, h: Int): String {
        val sums = sum.findAll(text).toList(); if (sums.isEmpty() || at.size < text.length) return text
        val ink = ink(v, w, h) ?: return text; val marks = marks(ink, w, h); val out = StringBuilder(text)
        for (m in sums.asReversed()) {
            val i = m.range.first; val x = at[i]; val n = marks.indices.minByOrNull { away(marks[it], x) }?.takeIf { away(marks[it], x) < h * .3 } ?: continue; var g = marks[n]
            // It touches the first digit: then it ends where there is the least ink between the two.
            if (g.last - g.first > h * .8 && i + 1 < text.length && at[i + 1] > x) (x..minOf(at[i + 1], g.last)).minByOrNull { c -> (0 until h).count { ink[it * w + c] > ON } }?.let { g = g.first until it }
            if (sign(ink, w, h, g)) out.setCharAt(i, '₹')
            // Now and then it is passed over altogether.
            else marks.getOrNull(n - 1)?.takeIf { g.first - it.last < h * .5 && (i == 0 || at[i - 1] < it.first) && sign(ink, w, h, it) }?.let { out.insert(i, '₹') }
        }
        return out.toString()
    }

    private const val ON = .45f
    private fun away(r: IntRange, x: Int) = if (x in r) 0 else minOf(abs(x - r.first), abs(x - r.last))

    /** How much every spot differs from the paper, from 0 to 1, whether the writing is dark or light. */
    private fun ink(v: FloatArray, w: Int, h: Int): FloatArray? {
        val n = w * h; if (n == 0 || v.size < n) return null; val c = v.size / n; val g = FloatArray(n) { i -> var s = 0f; for (z in 0 until c) s += v[z * n + i]; s / c }
        val rim = ArrayList<Float>(2 * (w + h)); for (x in 0 until w) { rim += g[x]; rim += g[(h - 1) * w + x] }; for (y in 0 until h) { rim += g[y * w]; rim += g[y * w + w - 1] }; rim.sort(); val paper = rim[rim.size / 2]
        var most = 0f; for (i in 0 until n) { g[i] = abs(g[i] - paper); most = max(most, g[i]) }; if (most < .2f) return null
        for (i in 0 until n) g[i] /= most; return g
    }

    /** The letters as they stand beside each other, from the first to the last column of each. */
    private fun marks(ink: FloatArray, w: Int, h: Int): List<IntRange> {
        val out = ArrayList<IntRange>(); var from = -1
        for (x in 0..w) { val on = x < w && (0 until h).any { ink[it * w + x] > ON }; if (on && from < 0) from = x; if (!on && from >= 0) { out += from until x; from = -1 } }
        return out
    }

    internal fun sign(ink: FloatArray, w: Int, h: Int, g: IntRange): Boolean {
        val rows = (0 until h).filter { y -> g.any { ink[y * w + it] > ON } }; if (rows.isEmpty() || g.isEmpty()) return false
        val up = rows.first(); val high = rows.last() - up + 1; val wide = g.last - g.first + 1; if (high < h * .4 || wide.toFloat() / high !in .35f..1.05f) return false
        fun on(y: Int, x: Int) = ink[(up + y) * w + g.first + x] > ON
        val full = FloatArray(high) { y -> (0 until wide).count { on(y, it) }.toFloat() / wide }
        fun band(a: Double, b: Double): IntRange { val s = (a * high).toInt(); return s until max(s + 1, (b * high).roundToInt()).coerceAtMost(high) }
        val one = band(.0, .16).maxByOrNull { full[it] }!!; val two = band(.16, .40).maxByOrNull { full[it] }!!; if (full[one] < .70f || full[two] < .70f || two <= one) return false
        val gap = (one..two).minByOrNull { full[it] }!!; if (full[gap] > .62f || band(.90, 1.0).map { full[it] }.average() > .44) return false
        val side = max(1, (.22 * wide).toInt()); if ((0 until side).count { on(gap, it) } > .34 * side) return false
        val corner = max(1, (.24 * wide).toInt()); val low = (.72 * high).toInt() until high
        return low.sumOf { y -> (0 until corner).count { on(y, it) } } <= .55 * low.count() * corner
    }
}
