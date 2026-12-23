package dev.tara.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin

/** Splits a piece of sound into its tones and puts it together again. */
class Tones(val n: Int) {
    private val turnRe = DoubleArray(n / 2) { cos(-2 * PI * it / n) }; private val turnIm = DoubleArray(n / 2) { sin(-2 * PI * it / n) }
    init { require(Integer.bitCount(n) == 1) }

    fun split(re: DoubleArray, im: DoubleArray) {
        var j = 0
        for (i in 1 until n) { var b = n shr 1; while (j and b != 0) { j = j xor b; b = b shr 1 }; j = j or b; if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
        var len = 2
        while (len <= n) {
            val step = n / len; val half = len / 2; var i = 0
            while (i < n) {
                for (k in 0 until half) {
                    val wr = turnRe[k * step]; val wi = turnIm[k * step]; val a = i + k; val b = a + half
                    val xr = re[b] * wr - im[b] * wi; val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr; im[b] = im[a] - xi; re[a] += xr; im[a] += xi
                }
                i += len
            }
            len = len shl 1
        }
    }
    fun join(re: DoubleArray, im: DoubleArray) { for (i in 0 until n) im[i] = -im[i]; split(re, im); for (i in 0 until n) { re[i] /= n; im[i] = -im[i] / n } }
}

/** How strong a short piece of sound is in each of a few strips, from the lowest to the highest tones that matter in a voice. */
class Bands(rate: Int, size: Int, private val edges: IntArray = FEW) {
    val n = Integer.highestOneBit(size)
    val count = edges.size - 1
    private val shape = DoubleArray(n) { .5 - .5 * cos(2 * PI * it / (n - 1)) }
    private val norm = 1.0 / shape.sumOf { it * it } / n
    private val tones = Tones(n); private val re = DoubleArray(n); private val im = DoubleArray(n)
    private val low = IntArray(count) { max(1, (edges[it] * n / rate.toDouble()).toInt()) }
    private val high = IntArray(count) { max(low[it] + 1, (edges[it + 1] * n / rate.toDouble()).toInt()) }

    /** Decibels per strip. [at] gives the samples from -1 to 1. */
    inline fun of(at: (Int) -> Double): DoubleArray { val s = DoubleArray(n); for (i in 0 until n) s[i] = at(i); return measure(s) }

    fun measure(s: DoubleArray): DoubleArray {
        for (i in 0 until n) { re[i] = s[i] * shape[i]; im[i] = 0.0 }
        tones.split(re, im)
        return DoubleArray(count) { b -> var e = 0.0; for (k in low[b] until minOf(high[b], n / 2)) e += re[k] * re[k] + im[k] * im[k]; 10 * log10(max(1e-12, e * norm)) }
    }

    companion object {
        /** Enough to tell a voice from a video. */
        val FEW = intArrayOf(350, 600, 900, 1300, 1900, 2800, 4200, 6500)
        /** About as fine as an ear hears. */
        val MANY = intArrayOf(90, 200, 300, 400, 510, 630, 770, 920, 1080, 1270, 1480, 1720, 2000, 2320, 2700, 3150, 3700, 4400, 5300, 6400, 8000)
        val COUNT = FEW.size - 1
    }
}

/**
 * Takes the phone's own sound out of a recording, so that only the people in the room are left. For every strip it knows how
 * loud the speaker arrives at the microphone, and turns down whatever isn't clearly louder than that. In its own tones a
 * voice is, even when the video is louder on the whole.
 *
 * Works on pieces of 20 milliseconds and hands each one back a tenth of a second later. In that time it can see whether
 * someone has begun to talk, so the first sound of a word isn't lost, and while nobody talks nothing at all comes through.
 */
class Hush(rate: Int = 16_000) {
    private val hop = rate / 50; private val wide = hop * 2; private val n = Integer.highestOneBit(wide - 1) * 2
    private val k = Bands.MANY.size - 1
    private val shape = DoubleArray(wide) { sin(PI * (it + .5) / wide) }
    private val tones = Tones(n); private val re = DoubleArray(n); private val im = DoubleArray(n)
    private val input = DoubleArray(wide); private val tail = DoubleArray(hop)
    private val edge = IntArray(k + 1) { (Bands.MANY[it] * n / rate.toDouble()).toInt().coerceIn(1, n / 2) }
    private val mid = DoubleArray(k) { (edge[it] + edge[it + 1]) / 2.0 }
    private val past = Array(24) { DoubleArray(k) }; private var t = 0
    private val apart = DoubleArray(k); private var learnt = 0
    private val gain = DoubleArray(k) { 1.0 }
    private val waiting = ArrayDeque<ShortArray>(); private val rises = ArrayDeque<Double>(); private var open = 1.0

    /** [played] is what the speaker plays right now in [Bands.MANY], [lag] how many pieces later it is heard, and [rise] how far the room is above it, as [OwnSound] knows. */
    fun clean(s: ShortArray, played: DoubleArray, lag: Int, rise: Double): ShortArray {
        val voice = rise > 3
        System.arraycopy(input, hop, input, 0, hop); for (i in 0 until hop) input[hop + i] = s[i] / 32768.0
        for (b in 0 until k) past[t % past.size][b] = Math.pow(10.0, played[b] / 10)
        t++
        java.util.Arrays.fill(re, 0.0); java.util.Arrays.fill(im, 0.0); for (i in 0 until wide) re[i] = input[i] * shape[i]
        tones.split(re, im)
        fun was(b: Int, back: Int) = if (back < 0 || back >= t) 0.0 else past[Math.floorMod(t - 1 - back, past.size)][b]
        for (b in 0 until k) {
            var m = 0.0; for (i in edge[b] until max(edge[b] + 1, edge[b + 1])) m += re[i] * re[i] + im[i] * im[i]
            // One piece here is as long as two there, and a room lets a sound die away slowly.
            val e = maxOf(maxOf(was(b, lag), was(b, lag + 1)), maxOf(.6 * was(b, lag - 1), .5 * was(b, lag + 2)), maxOf(.2 * was(b, lag + 3), .08 * was(b, lag + 4)))
            val d = 10 * log10(max(1e-12, m)) - 10 * log10(max(1e-14, e))
            if (e > 1e-9) { if (learnt == 0) apart[b] = d else { val step = if (learnt < 60) .7 else .1; apart[b] += if (d > apart[b]) step * (if (voice) .2 else 1.4) else -step } }
            val own = e * Math.pow(10.0, apart[b] / 10)
            val want = kotlin.math.sqrt(max(LEAST * LEAST, 1 - TOO_MUCH * own / max(1e-14, m)))
            gain[b] = .25 * gain[b] + .75 * want
        }
        learnt++
        for (i in 0..n / 2) {
            var b = 0; while (b < k - 1 && i > mid[b + 1]) b++
            val g = if (i <= mid[0]) gain[0] else if (i >= mid[k - 1]) gain[k - 1] else { val x = (i - mid[b]) / (mid[b + 1] - mid[b]); gain[b] * (1 - x) + gain[b + 1] * x }
            re[i] *= g; im[i] *= g; if (i in 1 until n / 2) { re[n - i] *= g; im[n - i] *= g }
        }
        tones.join(re, im)
        val out = ShortArray(hop) { ((tail[it] + re[it] * shape[it]) * 32768).coerceIn(-32768.0, 32767.0).toInt().toShort() }
        for (i in 0 until hop) tail[i] = re[hop + i] * shape[hop + i]
        // What comes out now was heard five pieces ago, and by now it is known whether a voice followed.
        waiting += out; rises += rise; if (rises.size > AHEAD + 4) rises.removeFirst()
        if (waiting.size <= AHEAD) return ShortArray(hop)
        val want = ((rises.max() - 1.5) / 2.0).coerceIn(LEAST, 1.0); val from = open; open = if (want > open) want else .6 * open + .4 * want
        return waiting.removeFirst().also { p -> for (i in p.indices) p[i] = (p[i] * (from + (open - from) * i / hop)).toInt().toShort() }
    }

    fun reset() { t = 0; learnt = 0; java.util.Arrays.fill(tail, 0.0); java.util.Arrays.fill(input, 0.0); java.util.Arrays.fill(gain, 1.0); open = 1.0; waiting.clear(); rises.clear() }

    private companion object { /** Never quite silent, or what is left sounds chopped. */ const val LEAST = .05; const val TOO_MUCH = 2.2; const val AHEAD = 5 }
}

/**
 * Knows the phone's own sound from a voice in the room. What the speaker plays reaches the microphone a moment later, and in
 * every strip always by about the same distance. What rises above that came from someone else.
 *
 * It is fed once every 20 milliseconds with what the microphone hears and what the speaker plays, both in [Bands].
 */
class OwnSound {
    private val k = Bands.COUNT
    private val mics = Array(LONG) { DoubleArray(k) { QUIET } }
    private val outs = Array(LONG) { DoubleArray(k) { QUIET } }
    private var n = 0
    /** How much louder the microphone gets a strip than the speaker plays it. */
    private val apart = DoubleArray(k)
    /** The room when nothing plays. */
    private val room = DoubleArray(k) { -50.0 }
    private var learnt = 0
    /** How long the way through the speaker, the air and the microphone takes, in steps. */
    var lag = 4; private set
    /** How far, in decibels, the microphone is above everything the speaker explains. */
    var rise = 0.0; private set
    /** Enough has been heard to tell the two apart. */
    val sure get() = learnt >= LEARN
    /** The speaker is silent although something is said to be playing, so its sound comes from somewhere this can't see. */
    var blind = false; private set
    private var mute = 0

    fun hear(mic: DoubleArray, out: DoubleArray) {
        mic.copyInto(mics[n % LONG]); out.copyInto(outs[n % LONG]); n++
        mute = if (out.all { it < SILENT }) mute + 1 else 0; blind = mute > 150
        if (n < SMOOTH + 16) return
        if (n % 100 == 0) align()
        var sum = 0.0; var heard = 0
        for (b in 0 until k) {
            val m = level(mics, b, 0)
            // A room holds on to a sound for a moment, and nothing here is timed to the last millisecond.
            val s = maxOf(level(outs, b, lag), maxOf(level(outs, b, maxOf(0, lag - 1)), level(outs, b, lag + 1)) - 1.5, level(outs, b, lag + 3) - 6)
            room[b] = minOf(m, room[b] + .02)
            val d = m - s
            if (s > SILENT && m > room[b] + 4) {
                // The middle of all distances so far, found in small steps, so a voice that is only there now and then doesn't move it.
                if (learnt == 0) apart[b] = d else { val step = if (learnt < LEARN) .6 else .08; apart[b] += if (d > apart[b]) step * (if (sure && rise > 3) .25 else 1.0) else -step }
                heard++
            }
            val own = 10 * log10(Math.pow(10.0, (s + apart[b]) / 10) + Math.pow(10.0, room[b] / 10))
            sum += (m - own).coerceIn(-10.0, 25.0)
        }
        if (heard >= k / 2) learnt++
        rise = sum / k
    }

    /** The average over the last [SMOOTH] steps, [back] steps ago. */
    private fun level(of: Array<DoubleArray>, b: Int, back: Int): Double { var p = 0.0; for (i in 1..SMOOTH) p += Math.pow(10.0, of[Math.floorMod(n - i - back, LONG)][b] / 10); return 10 * log10(p / SMOOTH) }

    /** Finds out how far the microphone runs behind, by trying which shift makes the two curves most alike. */
    private fun align() {
        val have = minOf(n, LONG) - 20; if (have < 120) return
        fun curve(of: Array<DoubleArray>, i: Int) = of[Math.floorMod(n - 1 - i, LONG)].average()
        var best = lag; var top = .45
        for (l in 0..14) {
            var mx = 0.0; var my = 0.0; for (i in 0 until have) { mx += curve(mics, i); my += curve(outs, i + l) }; mx /= have; my /= have
            var p = 0.0; var q = 1e-9; var r = 1e-9; for (i in 0 until have) { val x = curve(mics, i) - mx; val y = curve(outs, i + l) - my; p += x * y; q += x * x; r += y * y }
            val c = p / kotlin.math.sqrt(q * r); if (c > top + (if (l == lag) 0.0 else .01)) { top = c; best = l }
        }
        lag = best
    }

    /** Another video, on the same phone in the same hand. What was learnt still holds. */
    fun again() { n = 0; rise = 0.0; mute = 0; blind = false }
    fun reset() { n = 0; learnt = 0; rise = 0.0; mute = 0; blind = false; for (b in 0 until k) { room[b] = -50.0; apart[b] = 0.0 } }

    companion object {
        private const val LONG = 320; private const val SMOOTH = 6; private const val LEARN = 60; private const val QUIET = -110.0; private const val SILENT = -88.0
    }
}
