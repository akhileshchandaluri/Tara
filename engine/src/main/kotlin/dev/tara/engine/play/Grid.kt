package dev.tara.engine.play

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * How one square of any board looks: its own colour, and what is on it, stretched to 24 by 24 dots. Stretching makes the
 * same digit look the same wherever exactly it sits, and gives small ones enough dots to be told apart.
 */
class Tile(val ground: Int, /** Nothing on it. */ val blank: Boolean, val look: IntArray, /** Width by height of what is on it. */ val ratio: Float, /** Its height as a share of the square. */ val tall: Float) {
    /** Dots of this one that are nowhere near the same place on [o]. The outermost ones are often only half covered, and say nothing. */
    private fun strays(o: Tile): Int {
        val n = SIDE; var out = 0
        for (y in 1 until n - 1) for (x in 1 until n - 1) {
            val v = look[y * n + x]; var worst = 0
            for (s in intArrayOf(16, 8, 0)) {
                val k = (v shr s) and 255; var lo = 255; var hi = 0
                for (j in max(0, y - 1)..min(n - 1, y + 1)) for (i in max(0, x - 1)..min(n - 1, x + 1)) { val u = (o.look[j * n + i] shr s) and 255; if (u < lo) lo = u; if (u > hi) hi = u }
                worst = max(worst, max(k - hi, lo - k))
            }
            if (worst > 48) out++
        }
        return out
    }

    /** 0 for the same look. Above 1 a person would see a difference. */
    fun unlike(o: Tile): Float {
        val tint = Pixels.apart(ground, o.ground) / 24f
        if (blank != o.blank) return max(9f, tint)
        if (blank || tint > 3) return tint
        return max(tint, max(max(abs(ratio - o.ratio) / max(ratio, o.ratio) / .22f, abs(tall - o.tall) / max(tall, o.tall) / .22f), (strays(o) + o.strays(this)) / 9f))
    }
    companion object { const val SIDE = 24 }
}

/** Boards of any size, for every game that isn't chess. Where the board is comes from outside, roughly. Here it is measured. */
object GridEye {
    /** Moves a rough board onto the lines, gaps or rims that are really there. */
    fun settle(p: Pixels, rough: Lattice): Lattice = settle(rough, edges(p, rough, true), edges(p, rough, false))
    private fun settle(rough: Lattice, across: FloatArray, down: FloatArray): Lattice {
        val (x, w) = fit(across, rough, true); val (y, h) = fit(down, rough, false)
        return Lattice(x, y, w, rough.cols, rough.rows, h)
    }

    /**
     * Counts the squares of a board that lies at [box], by trying which even spacing puts its lines on the edges in the
     * picture. Guessing how many there are is where models go wrong, and big boards differ from app to app.
     */
    fun count(p: Pixels, box: Lattice, most: Int = 32): Lattice? {
        val wide = box.right - box.left; val high = box.bottom - box.top; val found = ArrayList<Pair<Lattice, Float>>()
        val across = edges(p, box, true); val down = edges(p, box, false)
        for (cols in 4..most) {
            val cell = wide / cols; if (cell < 9) break
            for (rows in setOf(Math.round(high / cell), (high / cell).toInt(), (high / cell).toInt() + 1)) {
                if (rows !in 4..most * 2 || abs(high / rows / cell - 1) > .09f) continue
                val l = settle(Lattice(box.left, box.top, cell, cols, rows, high / rows), across, down)
                // One column too many fits the lines as well, but then the board sticks out of the place where it is.
                if (abs(l.tall / l.cell - 1) > .035f || abs(l.cell * cols / wide - 1) > .028f || abs(l.tall * rows / high - 1) > .028f) continue
                found += l to sharp(l, across, down)
            }
        }
        val top = found.maxOfOrNull { it.second } ?: return null
        // Every second line of a board is an even spacing too, so among equally good ones the finest is the real one.
        return found.filter { it.second > top * .82f }.maxByOrNull { it.first.cols }?.first?.takeIf { top > 1.6f }?.let { whole(p, it) }
    }

    /**
     * Adds the rows and columns of a board that the first idea left out, and drops those that aren't part of it. A row
     * belongs to the board when something changes at most of its lines. Words and frames beside it don't line up like that.
     */
    fun whole(p: Pixels, l: Lattice): Lattice {
        fun change(x: Float, y: Float, upright: Boolean): Int {
            // The line itself can be a dot or two off, and a thin one is only seen from its own sides.
            val i = x.toInt(); val j = y.toInt(); var m = 0
            for (d in 1..3) m = max(m, if (upright) Pixels.apart(p.clamp(i - d, j), p.clamp(i + d, j)) else Pixels.apart(p.clamp(i, j - d), p.clamp(i, j + d)))
            return m
        }
        /** How much changes at each line that crosses row [k], or column [k]. */
        fun across(k: Int, row: Boolean, from: Int, until: Int): IntArray = IntArray(until - from - 1) { n ->
            val at = from + n + 1; var sum = 0
            for (q in 1..4) { val part = k + .1f + q * .16f; sum += if (row) change(l.left + at * l.cell, l.top + part * l.tall, true) else change(l.left + part * l.cell, l.top + at * l.tall, false) }
            sum / 4
        }
        fun edge(row: Boolean, size: Int, other: Int): Pair<Int, Int> {
            val usual = (0 until size).flatMap { across(it, row, 0, other).toList() }.sorted().let { it[it.size / 4] }.coerceAtLeast(6)
            fun part(k: Int) = across(k, row, 0, other).let { v -> v.count { it > usual * .45f }.toFloat() / v.size }
            val end = if (row) p.h / l.tall else p.w / l.cell; val start = if (row) l.top / l.tall else l.left / l.cell
            var first = 0; var last = size
            while (first > -5 && start + first - 1 >= -.1f && part(first - 1) >= .7f) first--
            while (last - first < 40 && start + last + 1 <= end + .1f && last < size + 5 && part(last) >= .7f) last++
            if (first == 0) while (last - first > 4 && part(first) < .15f) first++
            if (last == size) while (last - first > 4 && part(last - 1) < .15f) last--
            return first to last
        }
        val (top, bottom) = edge(true, l.rows, l.cols); val (first, last) = edge(false, l.cols, l.rows)
        return Lattice(l.left + first * l.cell, l.top + top * l.tall, l.cell, last - first, bottom - top, l.tall)
    }

    /** How much more changes on the lines of [l] than halfway between them. */
    private fun sharp(l: Lattice, across: FloatArray, down: FloatArray): Float {
        fun one(upright: Boolean): Pair<Float, Float> {
            val e = if (upright) across else down; val n = if (upright) l.cols else l.rows; val start = if (upright) l.left else l.top; val cell = if (upright) l.cell else l.tall; val reach = max(1, (cell * .08f).toInt())
            fun near(v: Float): Float { var m = 0f; for (k in -reach..reach) m = max(m, e.getOrElse(Math.round(v) + k) { 0f }); return m }
            val on = (1 until n).map { near(start + it * cell) }.sorted(); val off = (0 until n).map { near(start + (it + .5f) * cell) }.sorted()
            // The weaker lines decide: a spacing that only sometimes hits a line is not the right one.
            return on[on.size / 4] to off[off.size / 2]
        }
        val (a, x) = one(true); val (b, y) = one(false)
        return (a + b) / (x + y + 4f)
    }

    /** How much colour changes across each line of the picture, along the length of the board. */
    private fun edges(p: Pixels, l: Lattice, upright: Boolean): FloatArray {
        val across = if (upright) p.w else p.h; val from = max(0, (if (upright) l.top else l.left).toInt()); val until = min((if (upright) p.h else p.w) - 1, (if (upright) l.bottom else l.right).toInt())
        val step = max(1, (until - from) / 240)
        return FloatArray(across) { i -> if (i < 1 || i >= across - 1) 0f else { var s = 0; var n = 0; var j = from; while (j <= until) { s += min(160, if (upright) Pixels.apart(p[i - 1, j], p[i + 1, j]) else Pixels.apart(p[j, i - 1], p[j, i + 1])); n++; j += step }; s / max(1, n).toFloat() } }
    }

    /**
     * Where the first square starts and how long each is. All squares are laid over one another: with the right length their
     * edges fall together, and with the right start what is seen is the same from both sides, whether that is a line, a
     * gap between tiles or the rims of round things. A line alone would do for some boards, but on many the strongest
     * edges belong to what stands on them.
     */
    private fun fit(raw: FloatArray, l: Lattice, upright: Boolean): Pair<Float, Float> {
        val n = if (upright) l.cols else l.rows; val start = if (upright) l.left else l.top; val cell = if (upright) l.cell else l.tall
        fun at(v: Float): Float { val i = v.toInt(); return if (v < 0 || i >= raw.size - 1) 0f else raw[i] + (raw[i + 1] - raw[i]) * (v - i) }
        fun fold(size: Float): FloatArray { val out = FloatArray(BINS); val fine = 2; for (k in 0 until n) for (i in 0 until BINS * fine) out[i / fine] += at(start + (k + (i + .5f) / (BINS * fine)) * size) / (n * fine); return out }
        var best = cell; var top = -1f; var f = -26
        while (f <= 26) { val size = cell * (1 + f * .0014f); val p = fold(size); val mean = p.sum() / BINS; val v = p.sumOf { ((it - mean) * (it - mean)).toDouble() }.toFloat() * (1 - abs(f) * .0012f); if (v > top) { top = v; best = size }; f++ }
        val p = fold(best); val all = p.sum() + 1e-3f
        // The start is where the picture reads the same in both directions. The middle of a square does so too, but starting
        // there takes in half a row of page, which looks unlike the other rows. What lies outside is never looked at: a
        // score above the board has nothing to say about where the board is.
        val sums = FloatArray(raw.size + 1); for (i in raw.indices) sums[i + 1] = sums[i] + raw[i]
        fun sum(v: Float): Float { val c = v.coerceIn(0f, raw.size - .001f); val i = c.toInt(); return sums[i] + raw[i] * (c - i) }
        fun unlike(o: Float): Float {
            val mean = FloatArray(PARTS); val each = Array(n) { k -> FloatArray(PARTS) { i -> sum(o + (k + (i + 1f) / PARTS) * best) - sum(o + (k + i.toFloat() / PARTS) * best) } }
            for (e in each) for (i in 0 until PARTS) mean[i] += e[i] / n
            var d = 0f; var t = 1e-3f; for (e in each) for (i in 0 until PARTS) { d += abs(e[i] - mean[i]); t += e[i] }
            return d / t
        }
        var shift = 0f; var least = Float.MAX_VALUE; val reach = BINS * 11 / 20
        for (h in -reach..reach) {
            var off = 0f; for (d in 0 until BINS / 2) off += abs(p[Math.floorMod(h + d, BINS)] - p[Math.floorMod(h - 1 - d, BINS)])
            // Lines and gaps are between squares, never across their middle.
            var line = 0f; for (d in -BINS / 12..BINS / 12) line += p[Math.floorMod(h + d, BINS)] - p[Math.floorMod(h + BINS / 2 + d, BINS)]
            // The first idea is rarely off by more than a sixtieth of the picture. For big squares that is far less than half of one.
            val z = h / BINS.toFloat() * best / (raw.size * .016f)
            val v = off / all + unlike(start + h / BINS.toFloat() * best) * 2f - line / all * .7f + z * z * .03f
            if (v < least) { least = v; shift = h.toFloat() }
        }
        return start + shift / BINS * best to best
    }
    private const val BINS = 56
    private const val PARTS = 8

    fun tile(p: Pixels, l: Lattice, c: Int, r: Int, inset: Float = .11f): Tile {
        val x0 = (l.left + (c + inset) * l.cell).toInt(); val x1 = (l.left + (c + 1 - inset) * l.cell).toInt(); val y0 = (l.top + (r + inset) * l.tall).toInt(); val y1 = (l.top + (r + 1 - inset) * l.tall).toInt()
        val w = max(1, x1 - x0); val h = max(1, y1 - y0)
        // The colour most of the rim has is the square itself.
        val rim = ArrayList<Int>(); for (i in 0..11) { val fx = x0 + w * i / 11; val fy = y0 + h * i / 11; rim += p.clamp(fx, y0); rim += p.clamp(fx, y1); rim += p.clamp(x0, fy); rim += p.clamp(x1, fy) }
        val ground = rim.minBy { a -> rim.sumOf { min(120, Pixels.apart(a, it)) } }
        var left = w; var right = -1; var top = h; var low = -1; var n = 0
        for (y in 0 until h) for (x in 0 until w) if (Pixels.apart(p.clamp(x0 + x, y0 + y), ground) > 90) { n++; if (x < left) left = x; if (x > right) right = x; if (y < top) top = y; if (y > low) low = y }
        if (n < w * h / 90 || right - left < 2 || low - top < 2) return Tile(ground, true, IntArray(0), 1f, 0f)
        val s = Tile.SIDE; val sw = (right - left + 1) / s.toFloat(); val sh = (low - top + 1) / s.toFloat()
        val look = IntArray(s * s) { i ->
            val fx = x0 + left + (i % s) * sw; val fy = y0 + top + (i / s) * sh; val ax = fx.toInt(); val bx = max(ax + 1, Math.round(fx + sw)); val ay = fy.toInt(); val by = max(ay + 1, Math.round(fy + sh))
            var red = 0; var green = 0; var blue = 0; var k = 0
            for (y in ay until by) for (x in ax until bx) { val v = p.clamp(x, y); red += (v shr 16) and 255; green += (v shr 8) and 255; blue += v and 255; k++ }
            ((red / k) shl 16) or ((green / k) shl 8) or (blue / k)
        }
        return Tile(ground, false, look, (right - left + 1f) / (low - top + 1f), (low - top + 1f) / h)
    }
    fun tiles(p: Pixels, l: Lattice): List<Tile> = (0 until l.rows * l.cols).map { tile(p, l, it % l.cols, it / l.cols) }
}

/** The different things seen on a board, and what each is called once that is known. */
class Sorts {
    class Sort(val tile: Tile, var name: String? = null)
    val all = ArrayList<Sort>()
    fun of(t: Tile, add: Boolean = true): Int {
        var best = -1; var near = 1f
        for ((i, s) in all.withIndex()) { val d = s.tile.unlike(t); if (d < near) { near = d; best = i } }
        if (best < 0 && add) { all += Sort(t); return all.size - 1 }
        return best
    }
}

/** Three in a row on nine squares. 0 is empty, 1 is ours, 2 is theirs. */
object Noughts {
    private val LINES = listOf(listOf(0, 1, 2), listOf(3, 4, 5), listOf(6, 7, 8), listOf(0, 3, 6), listOf(1, 4, 7), listOf(2, 5, 8), listOf(0, 4, 8), listOf(2, 4, 6))
    fun won(b: IntArray, who: Int) = LINES.any { l -> l.all { b[it] == who } }
    fun over(b: IntArray) = won(b, 1) || won(b, 2) || 0 !in b
    fun best(b: IntArray): Int? {
        if (over(b)) return null
        fun value(who: Int, depth: Int): Int { if (won(b, 1)) return 20 - depth; if (won(b, 2)) return depth - 20; if (0 !in b) return 0; var v = if (who == 1) -99 else 99; for (i in 0..8) if (b[i] == 0) { b[i] = who; val x = value(3 - who, depth + 1); b[i] = 0; v = if (who == 1) max(v, x) else min(v, x) }; return v }
        // Among equally good squares the middle and the corners leave the other side the most ways to go wrong.
        return listOf(4, 0, 2, 6, 8, 1, 3, 5, 7).filter { b[it] == 0 }.maxByOrNull { i -> b[i] = 1; val v = value(2, 1); b[i] = 0; v }
    }
}

/** Four in a row, for boards of up to nine columns. Discs fall down. Row 0 is the top. */
class Four(private val cols: Int, private val rows: Int) {
    private val order = (0 until cols).sortedBy { abs(it * 2 - (cols - 1)) }
    fun drop(b: IntArray, c: Int): Int? = (rows - 1 downTo 0).firstOrNull { b[it * cols + c] == 0 }?.let { it * cols + c }
    fun won(b: IntArray, who: Int): Boolean { for (r in 0 until rows) for (c in 0 until cols) if (b[r * cols + c] == who) for ((dx, dy) in WAYS) if ((1..3).all { k -> val x = c + dx * k; val y = r + dy * k; x in 0 until cols && y in 0 until rows && b[y * cols + x] == who }) return true; return false }
    private fun four(b: IntArray, at: Int): Boolean { val who = b[at]; val c = at % cols; val r = at / cols; for ((dx, dy) in WAYS) { var n = 1; for (s in intArrayOf(1, -1)) { var x = c + dx * s; var y = r + dy * s; while (x in 0 until cols && y in 0 until rows && b[y * cols + x] == who) { n++; x += dx * s; y += dy * s } }; if (n >= 4) return true }; return false }
    private fun worth(b: IntArray): Int {
        var v = 0
        for (r in 0 until rows) for (c in 0 until cols) for ((dx, dy) in WAYS) { if (c + dx * 3 !in 0 until cols || r + dy * 3 !in 0 until rows) continue; var a = 0; var o = 0; for (k in 0..3) when (b[(r + dy * k) * cols + c + dx * k]) { 1 -> a++; 2 -> o++ }; if (o == 0) v += SCORE[a] else if (a == 0) v -= SCORE[o] }
        for (r in 0 until rows) { val m = b[r * cols + cols / 2]; if (m == 1) v += 3 else if (m == 2) v -= 3 }
        return v
    }
    /** The best column, looking ahead as far as [ms] allows. */
    fun best(b: IntArray, ms: Long = 500): Int? {
        val open = order.filter { drop(b, it) != null }; if (open.isEmpty() || won(b, 1) || won(b, 2)) return null
        val end = System.nanoTime() + ms * 1_000_000; var pick = open[0]; var late = false
        fun value(who: Int, depth: Int, lo: Int, hi: Int, ply: Int): Int {
            if (System.nanoTime() > end) { late = true; return 0 }
            var a = lo; var z = hi; var any = false; var best = if (who == 1) -99_999 else 99_999
            for (c in order) { val at = drop(b, c) ?: continue; any = true; b[at] = who; val v = if (four(b, at)) (if (who == 1) 10_000 - ply else ply - 10_000) else if (depth <= 1) worth(b) else value(3 - who, depth - 1, a, z, ply + 1); b[at] = 0; if (late) return 0; if (who == 1) { best = max(best, v); a = max(a, v) } else { best = min(best, v); z = min(z, v) }; if (a >= z) break }
            return if (any) best else 0
        }
        for (depth in 2..20) {
            var top = -99_999; var now = pick
            for (c in listOf(pick) + (open - pick)) { val at = drop(b, c)!!; b[at] = 1; val v = if (four(b, at)) 10_000 else value(2, depth - 1, top, 99_999, 1); b[at] = 0; if (late) break; if (v > top) { top = v; now = c } }
            if (late) break
            pick = now; if (abs(top) > 9_000) break
        }
        return pick
    }
    private companion object { val WAYS = listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1); val SCORE = intArrayOf(0, 1, 6, 40, 0) }
}

/** Reversi on eight by eight. 1 is ours, 2 is theirs. */
object Reversi {
    private val WORTH = intArrayOf(120, -20, 20, 5, 5, 20, -20, 120, -20, -40, -5, -5, -5, -5, -40, -20, 20, -5, 15, 3, 3, 15, -5, 20, 5, -5, 3, 3, 3, 3, -5, 5).let { q -> IntArray(64) { i -> val r = i / 8; q[(if (r < 4) r else 7 - r) * 8 + i % 8] } }
    private val WAYS = (-1..1).flatMap { y -> (-1..1).map { it to y } }.filter { it != 0 to 0 }
    fun flips(b: IntArray, at: Int, who: Int): List<Int> { if (b[at] != 0) return emptyList(); val out = ArrayList<Int>(); for ((dx, dy) in WAYS) { val line = ArrayList<Int>(); var x = at % 8 + dx; var y = at / 8 + dy; while (x in 0..7 && y in 0..7 && b[y * 8 + x] == 3 - who) { line += y * 8 + x; x += dx; y += dy }; if (line.isNotEmpty() && x in 0..7 && y in 0..7 && b[y * 8 + x] == who) out += line }; return out }
    fun best(b: IntArray, depth: Int = 5): Int? {
        fun worth(): Int { val left = b.count { it == 0 }; if (left < 10) return b.sumOf { (if (it == 1) 1 else if (it == 2) -1 else 0).toInt() } * 20; var v = 0; for (i in 0..63) if (b[i] == 1) v += WORTH[i] else if (b[i] == 2) v -= WORTH[i]; return v + ((0..63).count { flips(b, it, 1).isNotEmpty() } - (0..63).count { flips(b, it, 2).isNotEmpty() }) * 8 }
        fun value(who: Int, d: Int, lo: Int, hi: Int, passed: Boolean): Int {
            if (d == 0) return worth()
            var a = lo; var z = hi; var any = false; var best = if (who == 1) -999_999 else 999_999
            for (i in 0..63) { val f = flips(b, i, who); if (f.isEmpty()) continue; any = true; b[i] = who; f.forEach { b[it] = who }; val v = value(3 - who, d - 1, a, z, false); b[i] = 0; f.forEach { b[it] = 3 - who }; if (who == 1) { best = max(best, v); a = max(a, v) } else { best = min(best, v); z = min(z, v) }; if (a >= z) break }
            return if (any) best else if (passed) b.sumOf { (if (it == 1) 1 else if (it == 2) -1 else 0).toInt() } * 1000 else value(3 - who, d - 1, lo, hi, true)
        }
        return (0..63).filter { flips(b, it, 1).isNotEmpty() }.maxByOrNull { i -> val f = flips(b, i, 1); b[i] = 1; f.forEach { b[it] = 1 }; val v = value(2, depth - 1, -999_999, 999_999, false); b[i] = 0; f.forEach { b[it] = 2 }; v }
    }
}

/** 2048 and its many cousins. A board is sixteen numbers, each the power of two on it, 0 for an empty square. */
object Merge {
    enum class To { LEFT, RIGHT, UP, DOWN }
    private val left = IntArray(65536); private val right = IntArray(65536); private val worth = FloatArray(65536)
    init {
        for (row in 0 until 65536) {
            val l = IntArray(4) { (row shr (it * 4)) and 15 }
            fun slide(v: List<Int>): List<Int> { val t = v.filter { it > 0 }.toMutableList(); var i = 0; while (i < t.size - 1) { if (t[i] == t[i + 1] && t[i] < 15) { t[i]++; t.removeAt(i + 1) }; i++ }; return t + List(4 - t.size) { 0 } }
            fun pack(v: List<Int>) = v[0] or (v[1] shl 4) or (v[2] shl 8) or (v[3] shl 12)
            left[row] = pack(slide(l.toList())); right[row] = pack(slide(l.reversed()).reversed())
            // Empty squares and neighbours that can merge are room to move. Rows that fall steadily to one side keep the big ones together.
            var up = 0f; var down = 0f; var same = 0; var empty = 0; var sum = 0f
            for (i in 0..3) { if (l[i] == 0) empty++; sum += pow(l[i], 3.5f); if (i < 3) { if (l[i] == l[i + 1] && l[i] > 0) same++; if (l[i] > l[i + 1]) down += pow(l[i], 4f) - pow(l[i + 1], 4f) else up += pow(l[i + 1], 4f) - pow(l[i], 4f) } }
            worth[row] = 200_000f + 270f * empty + 700f * same - 47f * min(up, down) - 11f * sum
        }
    }
    private fun pow(b: Int, e: Float) = Math.pow(b.toDouble(), e.toDouble()).toFloat()
    private fun pack(b: IntArray): Long { var v = 0L; for (i in 0..15) v = v or ((b[i].coerceIn(0, 15)).toLong() shl (i * 4)); return v }
    private fun turn(x: Long): Long { var o = 0L; for (r in 0..3) for (c in 0..3) o = o or (((x ushr ((r * 4 + c) * 4)) and 15) shl ((c * 4 + r) * 4)); return o }
    private fun rows(x: Long, t: IntArray): Long = (t[(x and 0xffff).toInt()].toLong() and 0xffff) or ((t[((x ushr 16) and 0xffff).toInt()].toLong() and 0xffff) shl 16) or ((t[((x ushr 32) and 0xffff).toInt()].toLong() and 0xffff) shl 32) or ((t[((x ushr 48) and 0xffff).toInt()].toLong() and 0xffff) shl 48)
    private fun move(x: Long, to: To): Long = when (to) { To.LEFT -> rows(x, left); To.RIGHT -> rows(x, right); To.UP -> turn(rows(turn(x), left)); To.DOWN -> turn(rows(turn(x), right)) }
    private fun value(x: Long): Float { val t = turn(x); var v = 0f; for (i in 0..3) v += worth[((x ushr (i * 16)) and 0xffff).toInt()] + worth[((t ushr (i * 16)) and 0xffff).toInt()]; return v }
    fun slide(b: IntArray, to: To): IntArray { val v = move(pack(b), to); return IntArray(16) { ((v ushr (it * 4)) and 15).toInt() } }

    fun best(b: IntArray): To? {
        val x = pack(b); val seen = HashMap<Long, Float>(4096)
        val many = b.filter { it > 0 }.distinct().size; val deep = max(2, min(4, many - 3))
        fun think(v: Long, d: Int): Float { var top = 0f; for (t in To.entries) { val n = move(v, t); if (n != v) top = max(top, chance(n, d, seen, ::think)) }; return top }
        return To.entries.filter { move(x, it) != x }.maxByOrNull { chance(move(x, it), deep, seen, ::think) }
    }
    private fun chance(v: Long, d: Int, seen: HashMap<Long, Float>, think: (Long, Int) -> Float): Float {
        if (d <= 0) return value(v)
        val key = v * 31 + d; seen[key]?.let { return it }
        var sum = 0f; var n = 0; var empty = 0; for (i in 0..15) if ((v ushr (i * 4)) and 15 == 0L) empty++
        // With much room the new tile matters little, so not every place for it is looked at.
        val skip = if (empty > 8) 3 else if (empty > 5) 2 else 1; var k = 0
        for (i in 0..15) if ((v ushr (i * 4)) and 15 == 0L && k++ % skip == 0) { sum += .9f * think(v or (1L shl (i * 4)), d - 1) + .1f * think(v or (2L shl (i * 4)), if (d > 1) d - 2 else 0); n++ }
        return (if (n == 0) think(v, d - 1) else sum / n).also { if (seen.size < 200_000) seen[key] = it }
    }
}

/** Games where neighbours swap places to make three of a kind. Every number is a colour, below 0 is a wall. */
object Triples {
    class Swap(val from: Int, val to: Int, val worth: Int)
    /** The best swap that isn't [barred], as from * 1000 + to. */
    fun best(b: IntArray, cols: Int, rows: Int, barred: Set<Long> = emptySet()): Swap? {
        fun run(at: Int, dx: Int, dy: Int): Int { val k = b[at]; var n = 1; for (s in intArrayOf(1, -1)) { var x = at % cols + dx * s; var y = at / cols + dy * s; while (x in 0 until cols && y in 0 until rows && b[y * cols + x] == k) { n++; x += dx * s; y += dy * s } }; return n }
        fun gain(at: Int): Int { if (b[at] < 0) return 0; val h = run(at, 1, 0); val v = run(at, 0, 1); var g = 0; if (h >= 3) g += h * h * 10; if (v >= 3) g += v * v * 10; if (h >= 3 && v >= 3) g += 60; return if (g > 0) g + at / cols else 0 }
        var best: Swap? = null
        for (i in b.indices) for ((dx, dy) in listOf(1 to 0, 0 to 1)) {
            val x = i % cols + dx; val y = i / cols + dy; if (x >= cols || y >= rows) continue
            val j = y * cols + x; if (b[i] < 0 || b[j] < 0 || b[i] == b[j] || i * 1000L + j in barred) continue
            val t = b[i]; b[i] = b[j]; b[j] = t; val g = gain(i) + gain(j); b[j] = b[i]; b[i] = t
            if (g > 0 && (best == null || g > best!!.worth)) best = Swap(i, j, g)
        }
        return best
    }
}

/** Minesweeper. Numbers 0 to 8 are open squares, [CLOSED] and [FLAG] are not. */
object Mines {
    const val CLOSED = -1; const val FLAG = -2
    /** The square that is safest to open, and whether that is certain. */
    fun best(b: IntArray, cols: Int, rows: Int): Pair<Int, Boolean>? = pick(b, cols, rows)?.let { it.first[0] to it.second }

    /** Every square that is certain to be safe, or the one best guess when none is. */
    fun pick(b: IntArray, cols: Int, rows: Int): Pair<List<Int>, Boolean>? {
        val closed = b.indices.filter { b[it] == CLOSED }; if (closed.isEmpty()) return null
        fun near(i: Int) = (-1..1).flatMap { dy -> (-1..1).map { dx -> dx to dy } }.filter { it != 0 to 0 }.mapNotNull { (dx, dy) -> val x = i % cols + dx; val y = i / cols + dy; if (x in 0 until cols && y in 0 until rows) y * cols + x else null }
        // Each number says how many of a handful of squares are mines. Handfuls inside one another say more.
        val says = HashMap<Set<Int>, Int>()
        for (i in b.indices) if (b[i] > 0) { val n = near(i); val c = n.filter { b[it] == CLOSED }.toSet(); if (c.isNotEmpty()) says[c] = b[i] - n.count { b[it] == FLAG } }
        val safe = HashSet<Int>(); val mines = HashSet<Int>()
        repeat(12) {
            for ((s, n) in says) { if (n == 0) safe += s else if (n == s.size) mines += s }
            val more = HashMap<Set<Int>, Int>()
            for ((s, n) in says) { val left = s - safe - mines; if (left.isNotEmpty()) more[left] = n - s.count { it in mines } }
            val list = more.entries.toList()
            for (x in list) for (y in list) if (x.key.size < y.key.size && y.key.containsAll(x.key)) more[y.key - x.key] = y.value - x.value
            if (more == says) return@repeat
            says.clear(); says += more
        }
        (safe - mines).takeIf { it.isNotEmpty() }?.let { return it.sorted() to true }
        if (b.all { it == CLOSED }) return listOf(rows / 2 * cols + cols / 2) to true
        val odds = HashMap<Int, Float>(); for ((s, n) in says) for (i in s) odds[i] = max(odds[i] ?: 0f, n / s.size.toFloat())
        return closed.filter { it !in mines }.minByOrNull { odds[it] ?: .22f }?.let { listOf(it) to false }
    }
}

/** Fills in a sudoku. 0 is empty. */
object Sudoku {
    fun solve(b: IntArray): IntArray? {
        val g = b.copyOf(); val r = IntArray(9); val c = IntArray(9); val q = IntArray(9)
        for (i in 0..80) if (g[i] > 0) { val m = 1 shl g[i]; if ((r[i / 9] or c[i % 9] or q[i / 27 * 3 + i % 9 / 3]) and m != 0) return null; r[i / 9] = r[i / 9] or m; c[i % 9] = c[i % 9] or m; q[i / 27 * 3 + i % 9 / 3] = q[i / 27 * 3 + i % 9 / 3] or m }
        var steps = 0
        fun go(): Boolean {
            if (++steps > 200_000) return false
            var at = -1; var least = 10; var can = 0
            for (i in 0..80) if (g[i] == 0) { val m = (r[i / 9] or c[i % 9] or q[i / 27 * 3 + i % 9 / 3]).inv() and 0x3fe; val n = Integer.bitCount(m); if (n < least) { least = n; at = i; can = m; if (n < 2) break } }
            if (at < 0) return true
            for (d in 1..9) { val m = 1 shl d; if (can and m == 0) continue; val k = at / 27 * 3 + at % 9 / 3; g[at] = d; r[at / 9] += m; c[at % 9] += m; q[k] += m; if (go()) return true; g[at] = 0; r[at / 9] -= m; c[at % 9] -= m; q[k] -= m }
            return false
        }
        return if (go()) g else null
    }
}

/** Which of the games Tara plays by herself this is, from what it is called. */
enum class Pastime(val called: Regex) {
    CHESS(Regex("chess")), NOUGHTS(Regex("tic.?tac|noughts|crosses|\\bxo\\b|three in a row")), FOUR(Regex("connect.?(4|four)|four in a (row|line)|4 in a (row|line)")), REVERSI(Regex("reversi|othello")),
    MERGE(Regex("2048|1024|4096|merge the (number|tile)s?")), TRIPLES(Regex("match.?(3|three)|candy|jewel|bejeweled|gem|crush saga")), MINES(Regex("mine ?sweeper|\\bmines\\b")), SUDOKU(Regex("sudoku"));
    /** Columns and rows, for the games that always have the same. */
    val size: Pair<Int, Int>? get() = when (this) { NOUGHTS -> 3 to 3; MERGE -> 4 to 4; CHESS, REVERSI -> 8 to 8; SUDOKU -> 9 to 9; else -> null }
    companion object { fun of(name: String): Pastime? = name.lowercase().let { n -> entries.firstOrNull { it.called.containsMatchIn(n) } } }
}
