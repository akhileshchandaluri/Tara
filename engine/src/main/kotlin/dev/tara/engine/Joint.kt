package dev.tara.engine

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * The small end of the speech model. The big part turns sound into rows of numbers, twenty-five a second. This one says, for
 * such a row and the last two bits of words, which bit comes next. It is small enough to run here, for every reading of a
 * sentence that is being followed.
 */
class Joint private constructor(val bits: List<String>, val wide: Int, private val seen: Array<FloatArray>, private val mix: FloatArray, private val lead: Array<FloatArray>, private val leadUp: FloatArray, private val out: Array<FloatArray>, private val outUp: FloatArray) {
    /** What the last two bits lead to. The same ones come up again and again. */
    private val known = object : LinkedHashMap<Int, FloatArray>(256, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, FloatArray>) = size > 900 }

    fun after(a: Int, b: Int): FloatArray = known.getOrPut((a + 1) * 1024 + b) {
        val x = FloatArray(wide); val one = if (a >= 0) seen[a] else null; val two = seen[b]
        for (i in 0 until wide) { val g = i / 4 * 4; var v = 0f; for (k in 0 until 4) { if (one != null) v += mix[i * 8 + k * 2] * one[g + k]; v += mix[i * 8 + k * 2 + 1] * two[g + k] }; x[i] = max(0f, v) }
        leadUp.copyOf().also { times(x, lead, it) }
    }

    /** Adds the rows of [w], each as often as [x] says. Phones are quickest at four rows at a time. */
    private fun times(x: FloatArray, w: Array<FloatArray>, to: FloatArray) { var j = 0; while (j < x.size) { add4(to, x[j], x[j + 1], x[j + 2], x[j + 3], w[j], w[j + 1], w[j + 2], w[j + 3]); j += 4 } }
    private fun add4(y: FloatArray, a: Float, b: Float, c: Float, d: Float, p: FloatArray, q: FloatArray, r: FloatArray, s: FloatArray) { val n = p.size; for (i in 0 until n) y[i] = y[i] + a * p[i] + b * q[i] + c * r[i] + d * s[i] }

    private val sum = FloatArray(wide)
    /** How likely every bit is, as logarithms, for the row that starts at [at] of [rows]. */
    fun chances(rows: FloatArray, at: Int, after: FloatArray, to: FloatArray) {
        for (i in 0 until wide) { val x = rows[at + i] + after[i]; sum[i] = if (x > 9f) 1f else if (x < -9f) -1f else kotlin.math.tanh(x) }
        outUp.copyInto(to); times(sum, out, to)
        var top = Float.NEGATIVE_INFINITY; for (b in bits.indices) if (to[b] > top) top = to[b]
        var all = 0f; for (b in bits.indices) { val d = to[b] - top; if (d > -20f) all += exp(d) }; val l = top + ln(all); for (b in bits.indices) to[b] -= l
    }

    companion object {
        val own: Joint? by lazy { runCatching { Joint::class.java.getResourceAsStream("/ear.bin")!!.buffered(1 shl 16).use(::load) }.getOrNull() }

        fun load(s: InputStream): Joint {
            val d = DataInputStream(s); require(d.readInt() == 0x45415231); val n = d.readInt(); val wide = d.readInt(); d.readInt(); val bits = List(n) { ByteArray(d.readUnsignedShort()).also(d::readFully).decodeToString() }
            fun floats(k: Int): FloatArray { val b = ByteArray(k * 4).also(d::readFully); val f = java.nio.ByteBuffer.wrap(b).asFloatBuffer(); return FloatArray(k).also { f.get(it) } }
            fun table(r: Int, c: Int): FloatArray { val scale = floats(r); val b = ByteArray(r * c).also(d::readFully); return FloatArray(r * c) { b[it] * scale[it / c] } }
            /** Written by what comes out, and kept by what goes in. */
            fun turned(r: Int, c: Int): Array<FloatArray> { val t = table(r, c); return Array(c) { j -> FloatArray(r) { t[it * c + j] } } }
            val seen = table(n, wide).let { t -> Array(n) { r -> t.copyOfRange(r * wide, (r + 1) * wide) } }
            return Joint(bits, wide, seen, table(wide, 8), turned(wide, wide), floats(wide), turned(n, wide), floats(n))
        }
    }
}
