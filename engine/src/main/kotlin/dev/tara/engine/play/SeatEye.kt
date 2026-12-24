package dev.tara.engine.play

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One seat on a cinema's or a bus's map. [row] and [col] count from the top left. */
data class Seat(val x: Int, val y: Int, val size: Int, val row: Int, val col: Int, val free: Boolean, val mine: Boolean)

/**
 * Reads a seat map. Apps draw it as one picture, so Android has no words for it: many small boxes of one size in rows, with
 * a coloured rim where the seat is still free, grey where it is sold, and filled where it has just been chosen.
 */
object SeatEye {
    private class Blob(var left: Int, var top: Int, var right: Int, var bottom: Int, var n: Int) { val w get() = right - left + 1; val h get() = bottom - top + 1; val x get() = (left + right) / 2; val y get() = (top + bottom) / 2 }

    /** Every seat that can be made out in [p]. Empty when this isn't a seat map. */
    fun look(p: Pixels): List<Seat> {
        val back = common(p)
        val mark = BooleanArray(p.w * p.h) { Pixels.apart(p.at[it], back) > 42 }
        val boxes = blobs(p, mark).filter { b -> b.w in 12..140 && b.h in 12..140 && b.w < b.h * 1.5 && b.h < b.w * 1.5 }
        if (boxes.size < 8) return emptyList()
        // Numbers in the seats and letters beside them are boxes too, but there are never as many of one size that cover as much.
        val size = boxes.map { max(it.w, it.h) }.let { all -> all.toSet().maxBy { s -> all.count { abs(it - s) <= max(1, s / 9) } * s.toLong() * s } }
        val same = boxes.filter { abs(max(it.w, it.h) - size) <= max(2, size / 6) && min(it.w, it.h) > size * .68 }.filter { a -> boxes.none { b -> b !== a && b.left <= a.left && b.right >= a.right && b.top <= a.top && b.bottom >= a.bottom && b.n > a.n && b.w < size * 1.5 } }
        if (same.size < 8) return emptyList()
        val rows = groups(same.map { it.y }, size / 2); val cols = groups(same.map { it.x }, size / 2)
        // A real map has several seats in most of its rows.
        if (rows.count { r -> same.count { abs(it.y - r) <= size / 2 } >= 3 } < 2) return emptyList()
        class Skin(val rim: Int, val fill: Int)
        fun skin(b: Blob): Skin {
            val rim = IntArray(3); var n = 0; val fill = IntArray(3); var m = 0; val edge = max(1, size / 14)
            for (y in b.top..b.bottom step max(1, size / 24)) for (x in b.left..b.right step max(1, size / 24)) {
                val c = p[x, y]; val far = min(min(x - b.left, b.right - x), min(y - b.top, b.bottom - y))
                if (far in 0..edge && Pixels.apart(c, back) > 42) { rim[0] += (c shr 16) and 255; rim[1] += (c shr 8) and 255; rim[2] += c and 255; n++ }
                // Just inside the rim, where no number is written.
                if (far in edge + max(2, size / 12)..edge + max(3, size / 6)) { fill[0] += (c shr 16) and 255; fill[1] += (c shr 8) and 255; fill[2] += c and 255; m++ }
            }
            fun mix(a: IntArray, k: Int) = if (k == 0) back else ((a[0] / k) shl 16) or ((a[1] / k) shl 8) or (a[2] / k)
            return Skin(mix(rim, n), mix(fill, m))
        }
        val skins = same.associateWith(::skin)
        // Grey is sold everywhere. A free seat has a colour on its rim and nothing inside, a chosen one is coloured all through.
        return same.map { b ->
            val s = skins.getValue(b); val colour = vivid(s.rim) > 38; val full = Pixels.apart(s.fill, back) > 90 && vivid(s.fill) > 38
            Seat(b.x, b.y, size, rows.indexOfFirst { abs(it - b.y) <= size / 2 }, cols.indexOfFirst { abs(it - b.x) <= size / 2 }, colour && !full, full)
        }.sortedWith(compareBy({ it.row }, { it.x }))
    }

    /** [n] free seats next to each other, as close as possible to where someone wants to sit. [where] is what they said, [screen] whether the screen is drawn at the bottom. */
    fun pick(all: List<Seat>, n: Int, where: String, screenBelow: Boolean = true): List<Seat> {
        if (all.isEmpty() || n < 1) return emptyList()
        val w = " " + where.lowercase() + " "; fun says(vararg k: String) = k.any { it in w }
        val left = all.minOf { it.x }; val right = all.maxOf { it.x }; val top = all.minOf { it.y }; val bottom = all.maxOf { it.y }
        val depth = if (says("back", "last row", "rear", "far", "peeche", "top row")) .06f else if (says("front", "close to the screen", "first row", "near the screen", "aage")) .94f else if (says("middle", "center", "centre", "beech", "mid")) .5f else .38f
        val side = if (says("left", "baaye")) .12f else if (says("right", "daaye")) .88f else if (says("corner", "aisle", "side", "end", "kone")) -1f else .5f
        val ty = top + (bottom - top) * (if (screenBelow) depth else 1 - depth)
        fun runs(k: Int) = all.groupBy { it.row }.values.flatMap { r -> r.sortedBy { it.x }.windowed(k).filter { g -> g.all { it.free } && g.zipWithNext().all { (a, b) -> b.x - a.x < a.size * 1.9 } } }
        fun far(g: List<Seat>): Float {
            val x = g.sumOf { it.x } / g.size.toFloat(); val y = g[0].y
            val dx = if (side < 0) min(abs(x - left), abs(right - x)) else abs(x - (left + (right - left) * side)); return dx * dx * 1.2f + (y - ty) * (y - ty) * 1.6f
        }
        runs(n).minByOrNull(::far)?.let { return it }; if (n < 3) return emptyList()
        // No row has that many in one piece: two groups, beside each other or one right behind the other.
        val half = (n + 1) / 2; val a = runs(half).sortedBy(::far).take(90); val b = runs(n - half).sortedBy(::far).take(140); val size = all[0].size
        return a.flatMap { x -> b.filter { y -> abs(x[0].row - y[0].row) <= 1 && x.none { it in y } }.map { x + it } }.minByOrNull { g -> val wide = g.maxOf { it.x } - g.minOf { it.x }; far(g) + (wide * wide + (g.maxOf { it.y } - g.minOf { it.y }).let { it * it } + size * size) * .8f }.orEmpty()
    }

    private fun vivid(c: Int): Int { val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255; return max(r, max(g, b)) - min(r, min(g, b)) }

    private fun common(p: Pixels): Int {
        val seen = HashMap<Int, Int>(); var i = 0; while (i < p.at.size) { val c = p.at[i] and 0xf0f0f0; seen[c] = (seen[c] ?: 0) + 1; i += 7 }
        val top = seen.maxBy { it.value }.key; var r = 0L; var g = 0L; var b = 0L; var n = 0; i = 0
        while (i < p.at.size) { val c = p.at[i]; if (c and 0xf0f0f0 == top) { r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255; n++ }; i += 7 }
        return ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
    }

    private fun blobs(p: Pixels, mark: BooleanArray): List<Blob> {
        val out = ArrayList<Blob>(); val seen = BooleanArray(mark.size); val stack = IntArray(mark.size)
        for (s in mark.indices) if (mark[s] && !seen[s]) {
            var top = 0; stack[top++] = s; seen[s] = true; val b = Blob(s % p.w, s / p.w, s % p.w, s / p.w, 0)
            while (top > 0) {
                val c = stack[--top]; val x = c % p.w; val y = c / p.w; b.n++
                if (x < b.left) b.left = x; if (x > b.right) b.right = x; if (y < b.top) b.top = y; if (y > b.bottom) b.bottom = y
                for (dy in -1..1) for (dx in -1..1) { val nx = x + dx; val ny = y + dy; if (nx in 0 until p.w && ny in 0 until p.h) { val k = ny * p.w + nx; if (mark[k] && !seen[k]) { seen[k] = true; stack[top++] = k } } }
            }
            if (b.n > 12) out += b
        }
        return out
    }

    /** The middles of values that lie close together. */
    private fun groups(v: List<Int>, near: Int): List<Int> { val out = ArrayList<MutableList<Int>>(); for (x in v.sorted()) if (out.isNotEmpty() && x - out.last().last() <= near) out.last() += x else out += mutableListOf(x); return out.map { it.sum() / it.size } }
}
