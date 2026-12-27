package dev.tara.engine

import java.io.DataInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The words the models know, and what each of them means as a row of numbers. Both models read with the same table.
 * On disk every weight is a whole number of one byte with one scale for each row.
 */
internal class Lore(private val ids: Map<String, Int>, private val rows: ByteArray, private val scales: FloatArray, val wide: Int) {
    val none = ids["[UNK]"] ?: 0; val begin = ids["[CLS]"] ?: 0; val end = ids["[SEP]"] ?: 0

    /** One word as the pieces that are known, longest first: "bujhao" is "bu", "##jh", "##ao". */
    fun pieces(word: String, most: Int = 6): IntArray {
        val r = ArrayList<Int>(4); var k = 0
        while (k < word.length) {
            // A run of letters and digits is taken apart as one. Any other sign stands alone.
            var e = k; while (e < word.length && plain(word[e])) e++; if (e == k) e++
            var i = k
            while (i < e) {
                var j = e; var hit = -1
                while (j > i) { hit = ids[if (i > k) "##" + word.substring(i, j) else word.substring(i, j)] ?: -1; if (hit >= 0) break; j-- }
                if (hit < 0) { r += none; break }
                r += hit; i = j
            }
            k = e
        }
        return if (r.isEmpty()) intArrayOf(none) else IntArray(min(r.size, most)) { r[it] }
    }
    private fun plain(c: Char) = c in 'a'..'z' || c in '0'..'9'
    /** Whether [word] is an ordinary word, known as a whole. */
    fun whole(word: String) = word in ids

    /** What all words have in common. It says nothing about any of them, so it is taken away before two are compared. */
    private val middle: FloatArray by lazy { val m = FloatArray(wide); val x = FloatArray(wide); var n = 0; for (i in 1000 until scales.size step 7) { put(i, x, 0); for (j in 0 until wide) m[j] += x[j]; n++ }; for (j in 0 until wide) m[j] /= max(1, n).toFloat(); m }
    private val met = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()
    private fun row(word: String): FloatArray? = met[word] ?: pieces(word).takeIf { p -> p.size <= 2 && none !in p }?.let { p ->
        val v = FloatArray(wide); val x = FloatArray(wide); for (i in p) { put(i, x, 0); for (j in 0 until wide) v[j] += x[j] / p.size - middle[j] / p.size }
        var s = 0f; for (j in 0 until wide) s += v[j] * v[j]; val by = 1f / sqrt(s + 1e-9f); for (j in 0 until wide) v[j] = v[j] * by; if (met.size > 500) met.clear(); met[word] = v; v
    }
    /** How close two words are in meaning: "pill" and "medicine" about a third, "pill" and "rent" nothing. */
    fun near(a: String, b: String): Float { val x = row(a) ?: return 0f; val y = row(b) ?: return 0f; var s = 0f; for (j in 0 until wide) s += x[j] * y[j]; return s }

    /** Puts what [id] means into row [t] of [x]. */
    fun put(id: Int, x: FloatArray, t: Int) { val s = scales[id]; val r = id * wide; val o = t * wide; for (j in 0 until wide) x[o + j] = rows[r + j] * s }
}

/**
 * The arithmetic of a small transformer, in nothing but Kotlin. That way it runs on every phone, whatever its processor,
 * with no library to load. The weights stay the small whole numbers they are on disk, so both models together need about
 * 30 MB of memory, and only the few rows that are being used are spread out into ordinary numbers. The inner loops are
 * written so that Android turns them into instructions for four numbers at a time, and a few helpers share the columns
 * between them, so slow phones wait as little as possible.
 */
internal class Net private constructor(private val lore: Lore, private val heads: Int, private val places: FloatArray, private val first: Norm, private val notes: Dense, private val layers: List<Layer>) {
    private val wide = lore.wide
    /** The longest text it can read, in pieces of words. */
    val far = places.size / wide

    /** Reads the pieces [id], each with [notes] of its own in [m]. Gives back what it made of each of them. */
    fun read(id: IntArray, m: FloatArray): FloatArray {
        val n = id.size; val x = FloatArray(n * wide)
        for (t in 0 until n) { lore.put(id[t], x, t); val o = t * wide; for (j in 0 until wide) x[o + j] += places[o + j] }
        for (t in 0 until n) first.one(x, t)
        val extra = FloatArray(n * wide); notes.run(m, extra, n); for (i in x.indices) x[i] += extra[i]
        val room = Room(n, wide, heads, layers.firstOrNull()?.up?.b ?: 0)
        for (l in layers) l.run(x, n, room)
        return x
    }

    /** Working space for one text. */
    private class Room(n: Int, wide: Int, val heads: Int, up: Int) { val q = FloatArray(n * wide); val k = FloatArray(n * wide); val v = FloatArray(n * wide); val y = FloatArray(n * wide); val s = FloatArray(n * wide); val h = FloatArray(n * up) }

    private class Norm(val g: FloatArray, val b: FloatArray) {
        /** Brings row [t] back to a common size. */
        fun one(x: FloatArray, t: Int) {
            val w = g.size; val o = t * w; var s = 0f; for (i in 0 until w) s += x[o + i]; val mean = s / w
            var v = 0f; for (i in 0 until w) { val d = x[o + i] - mean; v += d * d }; val by = 1f / sqrt(v / w + 1e-12f)
            for (i in 0 until w) x[o + i] = (x[o + i] - mean) * by * g[i] + b[i]
        }
    }

    /** [a] numbers in, [b] out. [w] has one row for each number that goes in, and [by] the scale of each row. */
    class Dense(val a: Int, val b: Int, val w: ByteArray, val by: FloatArray, val c: FloatArray) {
        /** The first [n] rows of [x], each turned into a row of [y]. */
        fun run(x: FloatArray, y: FloatArray, n: Int, bent: Boolean = false) { val k = parts(); share(k) { p -> part(x, y, n, b * p / k, b * (p + 1) / k, bent) } }
        /** How many pieces its columns are shared out in. */
        fun parts() = max(1, b / 96)
        /** The rows [at] of [x] only. */
        fun some(x: FloatArray, at: IntArray): Array<FloatArray> { val q = FloatArray(at.size * a); for ((i, t) in at.withIndex()) x.copyInto(q, i * a, t * a, t * a + a); val y = FloatArray(at.size * b); run(q, y, at.size); return Array(at.size) { y.copyOfRange(it * b, it * b + b) } }

        /** The columns from [from] until [to], for every row. With [bent] they go through the curve as well. */
        fun part(x: FloatArray, y: FloatArray, n: Int, from: Int, to: Int, bent: Boolean) {
            val m = to - from; if (m <= 0) return; val r0 = FloatArray(m); val r1 = FloatArray(m); val r2 = FloatArray(m); val r3 = FloatArray(m)
            for (t in 0 until n) c.copyInto(y, t * b + from, from, to)
            var j = 0
            // Four rows at once: that saves three of four trips to memory for what comes out.
            while (j + 3 < a) {
                open(j, from, r0); open(j + 1, from, r1); open(j + 2, from, r2); open(j + 3, from, r3); val s0 = by[j]; val s1 = by[j + 1]; val s2 = by[j + 2]; val s3 = by[j + 3]
                for (t in 0 until n) { val i = t * a + j; add4(y, t * b + from, x[i] * s0, x[i + 1] * s1, x[i + 2] * s2, x[i + 3] * s3, r0, r1, r2, r3) }
                j += 4
            }
            while (j < a) { open(j, from, r0); val s = by[j]; for (t in 0 until n) add1(y, t * b + from, x[t * a + j] * s, r0); j++ }
            if (bent) for (t in 0 until n) { val o = t * b; for (i in o + from until o + to) y[i] = bend(y[i]) }
        }
        private fun open(row: Int, from: Int, r: FloatArray) { val w = w; val p = row * b + from; for (i in r.indices) r[i] = w[p + i].toFloat() }
        private fun add4(y: FloatArray, o: Int, s0: Float, s1: Float, s2: Float, s3: Float, r0: FloatArray, r1: FloatArray, r2: FloatArray, r3: FloatArray) { val n = r0.size; for (i in 0 until n) y[o + i] = y[o + i] + s0 * r0[i] + s1 * r1[i] + s2 * r2[i] + s3 * r3[i] }
        private fun add1(y: FloatArray, o: Int, s: Float, r: FloatArray) { val n = r.size; for (i in 0 until n) y[o + i] = y[o + i] + s * r[i] }
    }

    private class Layer(val q: Dense, val k: Dense, val v: Dense, val o: Dense, val n1: Norm, val up: Dense, val down: Dense, val n2: Norm) {
        fun run(x: FloatArray, n: Int, r: Room) {
            val z = q.parts(); share(3 * z) { p -> val d = when (p / z) { 0 -> q; 1 -> k; else -> v }; val to = when (p / z) { 0 -> r.q; 1 -> r.k; else -> r.v }; val i = p % z; d.part(x, to, n, d.b * i / z, d.b * (i + 1) / z, false) }
            share(n) { t -> look(r, n, t) }
            o.run(r.y, r.s, n); add(x, r.s); for (t in 0 until n) n1.one(x, t)
            up.run(x, r.h, n, true); down.run(r.h, r.s, n); add(x, r.s); for (t in 0 until n) n2.one(x, t)
        }
        private fun add(x: FloatArray, s: FloatArray) { for (i in x.indices) x[i] = x[i] + s[i] }
        /** What word [t] takes from all the others. */
        private fun look(r: Room, n: Int, t: Int) {
            val wide = q.b; val d = wide / r.heads; val by = 1f / sqrt(d.toFloat()); val a = FloatArray(n); val y = r.y; val at = t * wide; for (i in at until at + wide) y[i] = 0f
            for (h in 0 until r.heads) {
                val o = h * d; var top = Float.NEGATIVE_INFINITY
                for (u in 0 until n) { a[u] = dot(r.q, at + o, r.k, u * wide + o, d) * by; top = max(top, a[u]) }
                var sum = 0f; for (u in 0 until n) { a[u] = exp(a[u] - top); sum += a[u] }
                for (u in 0 until n) mix(y, at + o, a[u] / sum, r.v, u * wide + o, d)
            }
        }
        private fun dot(p: FloatArray, i: Int, q: FloatArray, j: Int, d: Int): Float { var s0 = 0f; var s1 = 0f; var s2 = 0f; var s3 = 0f; var k = 0; while (k < d) { s0 += p[i + k] * q[j + k]; s1 += p[i + k + 1] * q[j + k + 1]; s2 += p[i + k + 2] * q[j + k + 2]; s3 += p[i + k + 3] * q[j + k + 3]; k += 4 }; return s0 + s1 + s2 + s3 }
        private fun mix(y: FloatArray, o: Int, s: Float, v: FloatArray, p: Int, d: Int) { for (i in 0 until d) y[o + i] = y[o + i] + s * v[p + i] }
    }

    companion object {
        /** Helpers for the big sums. They sleep when there is nothing to read. */
        private val many = max(1, min(4, Runtime.getRuntime().availableProcessors() - 1))
        private val crew: ExecutorService? by lazy { if (many < 2) null else Executors.newFixedThreadPool(many - 1) { r -> Thread(r, "tara-reads").apply { isDaemon = true; priority = Thread.MAX_PRIORITY - 1 } } }

        /** Does [f] for every number below [n]. Whoever is quicker does more of them, because phones have fast and slow cores side by side. */
        private inline fun share(n: Int, crossinline f: (Int) -> Unit) {
            val c = crew; if (c == null || n < 2) { for (t in 0 until n) f(t); return }
            val next = AtomicInteger(); val help = min(many - 1, n - 1); val done = CountDownLatch(help)
            repeat(help) { c.execute { try { while (true) { val t = next.getAndIncrement(); if (t >= n) break; f(t) } } finally { done.countDown() } } }
            while (true) { val t = next.getAndIncrement(); if (t >= n) break; f(t) }
            done.await()
        }

        /** The curve between the two halves of a layer, looked up in a table because every sentence needs it ten thousand times. */
        private const val REACH = 8f; private const val FINE = 512
        private val curve = FloatArray((2 * REACH * FINE).toInt() + 2) { val x = it / FINE.toDouble() - REACH; (x * .5 * (1 + erf(x / sqrt(2.0)))).toFloat() }
        private fun bend(x: Float): Float { if (x >= REACH - .01f) return x; if (x <= -REACH + .01f) return 0f; val p = (x + REACH) * FINE; val i = p.toInt(); val r = p - i; return curve[i] * (1 - r) + curve[i + 1] * r }
        private fun erf(x: Double): Double { val z = abs(x); val t = 1 / (1 + .5 * z)
            val r = 1 - t * exp(-z * z - 1.26551223 + t * (1.00002368 + t * (.37409196 + t * (.09678418 + t * (-.18628806 + t * (.27886807 + t * (-1.13520398 + t * (1.48851587 + t * (-.82215223 + t * .17087277)))))))))
            return if (x >= 0) r else -r }

        private fun DataInputStream.bytes(n: Int) = ByteArray(n).also(::readFully)
        private fun DataInputStream.floats(n: Int): FloatArray { val b = java.nio.ByteBuffer.wrap(bytes(n * 4)).asFloatBuffer(); return FloatArray(n).also { b.get(it) } }
        fun words(d: DataInputStream) = String(d.bytes(d.readInt()), Charsets.UTF_8).split(' ')
        fun dense(d: DataInputStream): Dense { val r = d.readInt(); val c = d.readInt(); val by = d.floats(r); return Dense(r, c, d.bytes(r * c), by, d.floats(c)) }
        private fun norm(d: DataInputStream, n: Int) = Norm(d.floats(n), d.floats(n))
        fun lore(d: DataInputStream): Lore { val v = words(d); val ids = HashMap<String, Int>(v.size * 2); v.forEachIndexed { i, w -> ids[w] = i }; val wide = d.readInt(); val by = d.floats(v.size); return Lore(ids, d.bytes(v.size * wide), by, wide) }
        fun load(d: DataInputStream, lore: Lore): Net {
            val n = lore.wide; val heads = d.readInt(); val deep = d.readInt(); val far = d.readInt(); val places = d.floats(far * n); val first = norm(d, n); val notes = dense(d)
            return Net(lore, heads, places, first, notes, List(deep) { val q = dense(d); val k = dense(d); val v = dense(d); val o = dense(d); val n1 = norm(d, n); val up = dense(d); val down = dense(d); Layer(q, k, v, o, n1, up, down, norm(d, n)) })
        }
    }
}
