package dev.tara.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The picture of a sentence that the speech model reads: how strong each of eighty tones is, a hundred times a second.
 * It grows with the sentence, and what has been drawn once is never drawn again.
 */
class Mel(private val bins: Int = 80) {
    private var pcm = FloatArray(16_000 * 4); private var have = 0
    private var rows = FloatArray(400 * bins); private var drawn = 0
    private val re = DoubleArray(SIZE); private val im = DoubleArray(SIZE); private val tones = Tones(SIZE)

    val samples get() = have

    fun add(s: ShortArray, n: Int = s.size) {
        if (have + n > pcm.size) pcm = pcm.copyOf(max(pcm.size * 2, have + n))
        for (i in 0 until n) pcm[have + i] = s[i] / 32768f
        have += n
    }

    /** How many columns the sound so far is enough for. */
    val ready get() = max(0, (have - WIDE / 2 - HOP / 2) / HOP + 1)

    /** Column [t], eighty numbers starting at [at] of [out]. Whatever lies beyond the end of the sound is silence. */
    private fun draw(t: Int, out: FloatArray, at: Int) {
        val from = t * HOP + HOP / 2 - WIDE / 2; val s = DoubleArray(WIDE); var mean = 0.0
        for (i in 0 until WIDE) { var k = from + i; if (k < 0) k = -k - 1; val v = if (k < have) pcm[k].toDouble() else 0.0; s[i] = v; mean += v }
        mean /= WIDE; for (i in 0 until WIDE) s[i] -= mean
        // High tones are lifted a little first, the way the model was taught.
        for (i in WIDE - 1 downTo 1) s[i] -= .97 * s[i - 1]; s[0] -= .97 * s[0]
        for (i in 0 until SIZE) { re[i] = if (i < WIDE) s[i] * SHAPE[i] else 0.0; im[i] = 0.0 }
        tones.split(re, im)
        for (b in 0 until bins) { val w = bank[b]; var e = 0.0; for (k in w.weight.indices) { val f = w.from + k; e += w.weight[k] * (re[f] * re[f] + im[f] * im[f]) }; out[at + b] = ln(max(e, LEAST)).toFloat() }
    }

    /** Columns [from] until [to]. Those beyond the end of the sound are what silence looks like, so a sentence can be looked at before it is over. */
    fun picture(from: Int, to: Int): FloatArray {
        val n = min(ready, to); if (n * bins > rows.size) rows = rows.copyOf(max(rows.size * 2, n * bins))
        while (drawn < n) { draw(drawn, rows, drawn * bins); drawn++ }
        val out = FloatArray((to - from) * bins)
        for (t in from until to) if (t < drawn) rows.copyInto(out, (t - from) * bins, t * bins, (t + 1) * bins) else draw(t, out, (t - from) * bins)
        return out
    }

    private class Strip(val from: Int, val weight: DoubleArray)
    private val bank: List<Strip> = run {
        fun mel(f: Double) = 1127 * ln(1 + f / 700)
        val low = mel(20.0); val step = (mel(7600.0) - low) / (bins + 1)
        List(bins) { b ->
            val l = low + b * step; val w = DoubleArray(SIZE / 2 + 1) { k -> val m = mel(k * 16_000.0 / SIZE); max(0.0, min((m - l) / step, (l + 2 * step - m) / step)) }
            val from = w.indexOfFirst { it > 0 }.coerceAtLeast(0); val to = w.indexOfLast { it > 0 }; Strip(from, if (to < from) DoubleArray(0) else w.copyOfRange(from, to + 1))
        }
    }

    companion object {
        const val SIZE = 512; const val HOP = 160; private const val WIDE = 400; private const val LEAST = 1.1920929e-7
        private val SHAPE = DoubleArray(WIDE) { (.5 - .5 * cos(2 * PI * it / (WIDE - 1))).pow(.85) }
    }
}
