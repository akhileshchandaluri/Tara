package dev.tara.engine.play

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A picture as plain numbers, so everything that looks at one can be tested without a phone. */
class Pixels(val w: Int, val h: Int, val at: IntArray) {
    operator fun get(x: Int, y: Int) = at[y * w + x]
    fun clamp(x: Int, y: Int) = at[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)]

    /** The same picture [by] times smaller, each new pixel the average of the old ones. */
    fun shrink(by: Int): Pixels {
        if (by <= 1) return this
        val nw = w / by; val nh = h / by; val out = IntArray(nw * nh); val n = by * by
        for (y in 0 until nh) for (x in 0 until nw) {
            var r = 0; var g = 0; var b = 0
            for (j in 0 until by) { var i = (y * by + j) * w + x * by; for (k in 0 until by) { val c = at[i++]; r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255 } }
            out[y * nw + x] = ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
        }
        return Pixels(nw, nh, out)
    }

    /** A few numbers that change when something on the picture does. Looking at two of them tells whether to look closer. */
    fun digest(cols: Int = 27, rows: Int = 60): IntArray {
        val out = IntArray(cols * rows)
        for (j in 0 until rows) for (i in 0 until cols) {
            var s = 0; var n = 0
            val x0 = i * w / cols; val x1 = max(x0 + 1, (i + 1) * w / cols); val y0 = j * h / rows; val y1 = max(y0 + 1, (j + 1) * h / rows)
            var y = y0; val dy = max(1, (y1 - y0) / 6); val dx = max(1, (x1 - x0) / 6)
            while (y < y1) { var x = x0; while (x < x1) { s += light(at[y * w + x]); n++; x += dx }; y += dy }
            out[j * cols + i] = s / max(1, n)
        }
        return out
    }

    companion object {
        fun light(c: Int) = (((c shr 16) and 255) * 77 + ((c shr 8) and 255) * 151 + (c and 255) * 28) shr 8
        /** How different two colours are: 0 for the same, 765 for black and white. */
        fun apart(a: Int, b: Int) = abs(((a shr 16) and 255) - ((b shr 16) and 255)) + abs(((a shr 8) and 255) - ((b shr 8) and 255)) + abs((a and 255) - (b and 255))
        /** The share of a picture that changed, from 0 to 1. */
        fun changed(a: IntArray, b: IntArray, by: Int = 6): Float = if (a.size != b.size) 1f else a.indices.count { abs(a[it] - b[it]) > by } / a.size.toFloat()
        internal fun middle(a: Int, b: Int, c: Int, d: Int) = (a + b + c + d - min(min(a, b), min(c, d)) - max(max(a, b), max(c, d))) / 2
        /** The colour most of four samples agree on, so one that landed on a letter or a mark doesn't count. */
        internal fun agreed(a: Int, b: Int, c: Int, d: Int): Int {
            fun ch(s: Int) = middle((a shr s) and 255, (b shr s) and 255, (c shr s) and 255, (d shr s) and 255)
            return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
}

/** Equal squares in rows and columns somewhere in a picture. */
data class Lattice(val left: Float, val top: Float, val cell: Float, val cols: Int, val rows: Int, val tall: Float = cell) {
    val right get() = left + cell * cols
    val bottom get() = top + tall * rows
    fun x(col: Int) = left + (col + .5f) * cell
    fun y(row: Int) = top + (row + .5f) * tall
    fun times(k: Float) = Lattice(left * k, top * k, cell * k, cols, rows, tall * k)
    /** The square a point falls in, or null outside. */
    fun at(px: Float, py: Float): Pair<Int, Int>? { val c = Math.floor(((px - left) / cell).toDouble()).toInt(); val r = Math.floor(((py - top) / tall).toDouble()).toInt(); return if (c in 0 until cols && r in 0 until rows) c to r else null }
}

/** What stands on one square: its outline as 32 rows of 32 dots, how light each dot is, and its colours. */
class Cell(
    val full: Boolean, val shape: IntArray, val cover: Float,
    /** The colour of the thing itself. */ val tone: Int, /** The colour of the square under it. */ val ground: Int,
    /** How light every dot is, from 0 to 255. */ val light: IntArray, /** The dots that differ from the square. */ val mark: IntArray
) {
    /** How different two outlines are, and how far one has to be moved for the best fit: 0 for the same, 1 for nothing in common. */
    fun match(o: IntArray): Fit {
        var best = Int.MAX_VALUE; var bx = 0; var by = 0
        for (dy in -1..1) for (dx in -1..1) {
            var d = 0
            for (r in 0 until SIZE) { val a = shape.getOrElse(r + dy) { 0 }; val s = if (dx == 0) a else if (dx > 0) a ushr 1 else a shl 1; d += Integer.bitCount(s xor o[r]) }
            if (d < best) { best = d; bx = dx; by = dy }
        }
        val all = shape.sumOf { Integer.bitCount(it) } + o.sumOf { Integer.bitCount(it) }
        return Fit(if (all == 0) 0f else best / all.toFloat(), bx, by)
    }
    fun unlike(o: IntArray) = match(o).off

    class Fit(val off: Float, val dx: Int, val dy: Int)
    companion object { const val SIZE = 32 }
}

/** Finds boards in pictures and reads what stands on each square. Nothing here knows any particular app. */
object BoardEye {
    private const val EDGE = 24

    /** A long straight edge: where it is, where it starts and how long it goes on. */
    internal class Run(val at: Int, val from: Int, val long: Int)

    internal fun edges(p: Pixels, upright: Boolean, least: Int): List<Run> {
        val out = ArrayList<Run>()
        val across = if (upright) p.w else p.h; val along = if (upright) p.h else p.w
        for (i in 1 until across - 1) {
            var from = -1; var last = -9
            for (j in 0 until along) {
                val a = if (upright) p[i - 1, j] else p[j, i - 1]; val b = if (upright) p[i + 1, j] else p[j, i + 1]
                if (Pixels.apart(a, b) >= EDGE) { if (j - last > 4) { if (from >= 0 && last - from >= least) out += Run(i, from, last - from + 1); from = j }; last = j }
            }
            if (from >= 0 && last - from >= least) out += Run(i, from, last - from + 1)
        }
        return out
    }

    /** A chess or draughts board: eight by eight squares in two colours that take turns. */
    fun checkered(full: Pixels): Lattice? {
        val k = max(1, min(full.w, full.h) / 420); val p = full.shrink(k)
        val least = (min(p.w, p.h) * .42f).toInt()
        val ideas = LinkedHashSet<List<Int>>()
        fun idea(x: Float, y: Float, c: Float) { if (c >= 11 && x >= -3 && y >= -3 && x + 8 * c <= p.w + 3 && y + 8 * c <= p.h + 3) ideas += listOf(Math.round(x), Math.round(y), Math.round(c * 8)) }
        for (r in edges(p, true, least)) { val c = r.long / 8f; for (n in 0..8) idea(r.at - n * c, r.from.toFloat(), c) }
        for (r in edges(p, false, least)) { val c = r.long / 8f; for (n in 0..8) idea(r.from.toFloat(), r.at - n * c, c) }
        var best: Lattice? = null; var top = 0f
        for ((x, y, s) in ideas) { val l = Lattice(x.toFloat(), y.toFloat(), s / 8f, 8, 8); val v = turns(p, l); if (v > top) { top = v; best = l } }
        val l = best?.takeIf { top >= .84f } ?: return null
        val fine = settle(p, l)
        return (if (turns(p, fine) >= top - .02f) fine else l).times(k.toFloat())
    }

    /** The colour of the square itself. Eight places near its rim are asked, so letters in two corners and a tall crown are outvoted. */
    private fun ground(p: Pixels, l: Lattice, c: Int, r: Int): Int {
        fun at(x: Float, y: Float) = p.clamp((l.left + (c + x) * l.cell).toInt(), (l.top + (r + y) * l.tall).toInt())
        val v = intArrayOf(at(.07f, .07f), at(.93f, .07f), at(.07f, .93f), at(.93f, .93f), at(.5f, .05f), at(.05f, .5f), at(.95f, .5f), at(.5f, .96f))
        // The sample closest to all the others is a real colour of the square, never a mixture.
        return v.minBy { a -> v.map { Pixels.apart(a, it) }.sorted().take(5).sum() }
    }

    private fun corners(p: Pixels, l: Lattice, c: Int, r: Int, inset: Float = .1f): Int {
        val x0 = (l.left + (c + inset) * l.cell).toInt(); val x1 = (l.left + (c + 1 - inset) * l.cell).toInt(); val y0 = (l.top + (r + inset) * l.tall).toInt(); val y1 = (l.top + (r + 1 - inset) * l.tall).toInt()
        return Pixels.agreed(p.clamp(x0, y0), p.clamp(x1, y0), p.clamp(x0, y1), p.clamp(x1, y1))
    }

    /** The share of squares whose colour is the one their place calls for. Marks on the last move cost a little, nothing more. */
    fun turns(p: Pixels, l: Lattice): Float {
        val seen = IntArray(64); val sum = Array(2) { IntArray(3) }
        for (r in 0..7) for (c in 0..7) { val v = corners(p, l, c, r); seen[r * 8 + c] = v; val s = sum[(r + c) and 1]; s[0] += (v shr 16) and 255; s[1] += (v shr 8) and 255; s[2] += v and 255 }
        fun mean(s: IntArray) = ((s[0] / 32) shl 16) or ((s[1] / 32) shl 8) or (s[2] / 32)
        val a = mean(sum[0]); val b = mean(sum[1]); val gap = Pixels.apart(a, b)
        if (gap < 26) return 0f
        var good = 0; val rows = IntArray(8); val cols = IntArray(8); var loose = 0
        for (r in 0..7) for (c in 0..7) { val v = seen[r * 8 + c]; val own = Pixels.apart(v, if ((r + c) and 1 == 0) a else b); val other = Pixels.apart(v, if ((r + c) and 1 == 0) b else a); if (own < other) { good++; rows[r]++; cols[c]++; if (own > gap * .45f) loose++ } }
        if (rows.min() < 5 || cols.min() < 5) return 0f
        return good / 64f - loose / 400f
    }

    /** Moves the lines of a rough board onto the edges that are really there. */
    private fun settle(p: Pixels, l: Lattice): Lattice {
        fun fit(upright: Boolean): Pair<Float, Float> {
            val start = if (upright) l.left else l.top; val from = (if (upright) l.top else l.left).toInt(); val until = (if (upright) l.bottom else l.right).toInt()
            val reach = max(2, (l.cell * .09f).toInt())
            var n = 0.0; var sk = 0.0; var sx = 0.0; var skk = 0.0; var skx = 0.0
            for (k in 1..7) {
                val near = Math.round(start + k * l.cell); var best = 0; var sum = 0.0; var weight = 0.0
                for (i in near - reach..near + reach) {
                    if (i < 1 || i >= (if (upright) p.w else p.h) - 1) continue
                    var s = 0
                    for (j in max(0, from)..min((if (upright) p.h else p.w) - 1, until)) { val a = if (upright) p[i - 1, j] else p[j, i - 1]; val b = if (upright) p[i, j] else p[j, i]; if (Pixels.apart(a, b) >= EDGE / 2) s++ }
                    best = max(best, s); if (s > (until - from) / 3) { sum += i * s.toDouble(); weight += s.toDouble() }
                }
                if (weight > 0) { val x = sum / weight; val w = best.toDouble(); n += w; sk += w * k; sx += w * x; skk += w * k * k; skx += w * k * x }
            }
            val d = n * skk - sk * sk
            if (n == 0.0 || d < 1e-6) return start to l.cell
            val cell = (n * skx - sk * sx) / d
            return ((sx - cell * sk) / n).toFloat() to cell.toFloat()
        }
        val (x, cw) = fit(true); val (y, ch) = fit(false)
        // Squares are square. The two directions check each other.
        if (abs(cw - ch) > l.cell * .06f || abs(cw - l.cell) > l.cell * .08f) return l
        return Lattice(x, y, cw, 8, 8, ch)
    }

    private fun dots(p: Pixels, l: Lattice, c: Int, r: Int): IntArray {
        val n = Cell.SIZE; val inset = .035f
        val x0 = l.left + (c + inset) * l.cell; val y0 = l.top + (r + inset) * l.tall; val sx = l.cell * (1 - 2 * inset) / n; val sy = l.tall * (1 - 2 * inset) / n
        return IntArray(n * n) { i -> p.clamp((x0 + (i % n + .5f) * sx).toInt(), (y0 + (i / n + .5f) * sy).toInt()) }
    }
    private inline fun each(channel: (Int) -> Int) = (channel(16).coerceIn(0, 255) shl 16) or (channel(8).coerceIn(0, 255) shl 8) or channel(0).coerceIn(0, 255)

    /**
     * All 64 squares. On boards of stone or wood every square has frames and veins of its own, and empty ones look taken.
     * What most squares of one colour have in common is the empty square, and taken away from all of them it leaves flat
     * ground under the pieces.
     */
    fun cells(p: Pixels, l: Lattice): List<Cell> {
        val plain = List(64) { cell(p, l, it % 8, it / 8) }
        if (plain.count { it.full && it.cover > .55f } < 7 && plain.count { it.full } <= 32) return plain
        val n = Cell.SIZE; val seen = List(64) { dots(p, l, it % 8, it / 8) }; val out = arrayOfNulls<Cell>(64); val some = IntArray(32)
        for (colour in 0..1) {
            val own = (0 until 64).filter { (it % 8 + it / 8) % 2 == colour }
            fun middle(of: (Int) -> Int): Int { for (k in own.indices) some[k] = of(own[k]); some.sort(); return some[16] }
            val empty = IntArray(n * n) { i -> each { s -> middle { q -> (seen[q][i] shr s) and 255 } } }
            val base = each { s -> empty.map { (it shr s) and 255 }.sorted()[empty.size / 2] }
            val flat = own.map { q -> IntArray(n * n) { i -> each { s -> ((seen[q][i] shr s) and 255) - ((empty[i] shr s) and 255) + ((base shr s) and 255) } } }
            // Light on a square, such as the glow of the last move, lifts all of it. The rim shows by how much.
            val ring = (0 until n * n).filter { i -> val x = i % n; val y = i / n; x in 1..2 || y in 1..2 || x in n - 3..n - 2 || y in n - 3..n - 2 }
            val grounds = flat.map { f -> each { s -> ring.map { (f[it] shr s) and 255 }.sorted()[ring.size / 2] } }
            // Cracks run over empty squares as well. How strong they are shows on the emptiest half.
            val rough = flat.indices.map { k -> flat[k].map { Pixels.apart(it, grounds[k]) }.sorted().let { it[it.size * 96 / 100] } }.sorted().take(16).let { it[12] }
            for ((k, q) in own.withIndex()) out[q] = cell(flat[k], grounds[k], max(54, min(150, rough * 13 / 10)))
        }
        return out.map { it!! }
    }

    /** Reads one square. The outline is filled in, so a white piece and a black one of the same kind look alike. */
    fun cell(p: Pixels, l: Lattice, c: Int, r: Int): Cell = cell(dots(p, l, c, r), ground(p, l, c, r), 54)

    private fun cell(seen: IntArray, ground: Int, least: Int): Cell {
        val n = Cell.SIZE
        // A king in check often stands in a red glow. That is light on the square, not part of him.
        fun red(v: Int) = ((v shr 16) and 255).let { r -> r > 105 && r - ((v shr 8) and 255) > 58 && r - (v and 255) > 58 }
        if (!red(ground)) { val glow = (0 until n * n).filter { red(seen[it]) }; if (glow.size > n * n / 11) for (i in glow) seen[i] = ground }
        val mark = BooleanArray(n * n) { Pixels.apart(seen[it], ground) > least }
        // Many apps draw a thin line in the colour of the square through their pieces. Thickening closes such cracks.
        val thick = BooleanArray(n * n) { i -> val x = i % n; val y = i / n; mark[i] || x > 0 && mark[i - 1] || x < n - 1 && mark[i + 1] || y > 0 && mark[i - n] || y < n - 1 && mark[i + n] }
        // Whatever the outside can reach is outside. What is left is the thing and everything within its outline.
        val out = BooleanArray(n * n); val todo = IntArray(n * n); var head = 0; var tail = 0
        fun visit(i: Int) { if (!out[i] && !thick[i]) { out[i] = true; todo[tail++] = i } }
        for (i in 0 until n) { visit(i); visit((n - 1) * n + i); visit(i * n); visit(i * n + n - 1) }
        while (head < tail) { val i = todo[head++]; val x = i % n; val y = i / n; if (x > 0) visit(i - 1); if (x < n - 1) visit(i + 1); if (y > 0) visit(i - n); if (y < n - 1) visit(i + n) }
        // Thinned again by as much, so the outline is where it was.
        val solid = BooleanArray(n * n) { i -> val x = i % n; val y = i / n; mark[i] || !out[i] && !(x > 0 && out[i - 1]) && !(x < n - 1 && out[i + 1]) && !(y > 0 && out[i - n]) && !(y < n - 1 && out[i + n]) }
        // Letters and numbers in the corners are not pieces, so parts count only if their middle is near the middle.
        val keep = BooleanArray(n * n); val done = BooleanArray(n * n)
        for (start in 0 until n * n) {
            if (!solid[start] || done[start]) continue
            head = 0; tail = 0; done[start] = true; todo[tail++] = start; var sx2 = 0; var sy2 = 0
            fun join(i: Int) { if (solid[i] && !done[i]) { done[i] = true; todo[tail++] = i } }
            while (head < tail) { val i = todo[head++]; val x = i % n; val y = i / n; sx2 += x; sy2 += y; if (x > 0) join(i - 1); if (x < n - 1) join(i + 1); if (y > 0) join(i - n); if (y < n - 1) join(i + n) }
            val mx = sx2 / tail; val my = sy2 / tail
            if (tail >= 7 && mx in n * 24 / 100..n * 76 / 100 && my in n * 9 / 100..n * 93 / 100) for (k in 0 until tail) keep[todo[k]] = true
        }
        val shape = IntArray(n); var area = 0; var first = n; var last = -1; var wideFirst = n; var wideLast = -1
        for (y in 0 until n) for (x in 0 until n) if (keep[y * n + x]) { shape[y] = shape[y] or (1 shl x); area++; first = min(first, y); last = max(last, y); wideFirst = min(wideFirst, x); wideLast = max(wideLast, x) }
        // The colour most of the inside has. Lines drawn on the piece don't count, and neither does the square showing through between the
        // points of a crown, unless hardly anything else is there: then the piece has the colour of its square.
        fun within(on: BooleanArray) = (0 until n * n).filter { i -> val x = i % n; val y = i / n; keep[i] && x > 0 && x < n - 1 && y > 0 && y < n - 1 && on[i] && on[i - 1] && on[i + 1] && on[i - n] && on[i + n] }
        val inside = within(mark).takeIf { it.size > area / 14 } ?: within(keep)
        val usual = if (inside.isEmpty()) 0 else inside.map { Pixels.light(seen[it]) }.sorted()[inside.size / 2]
        var red = 0; var green = 0; var blue = 0; var count = 0
        for (i in inside) { val v = seen[i]; if (abs(Pixels.light(v) - usual) <= 34) { red += (v shr 16) and 255; green += (v shr 8) and 255; blue += v and 255; count++ } }
        val tone = if (count == 0) ground else ((red / count) shl 16) or ((green / count) shl 8) or (blue / count)
        val cover = area / (n * n).toFloat()
        // The dot that shows where a piece may go is small and round. A piece is taller than that, or at least taller than wide.
        val tall = last - first + 1; val wide = wideLast - wideFirst + 1
        val full = cover > .05f && wide >= n * .16f && (tall >= n * .45f || tall >= n * .3f && tall > wide * 1.15f)
        if (!full) return Cell(false, IntArray(n), 0f, ground, ground, IntArray(0), IntArray(0))
        val rows = IntArray(n); for (i in 0 until n * n) if (mark[i]) rows[i / n] = rows[i / n] or (1 shl (i % n))
        return Cell(true, shape, cover, tone, ground, IntArray(n * n) { Pixels.light(seen[it]) }, rows)
    }
}
