package dev.tara.engine

import kotlin.math.max
import kotlin.math.min

/** A line of writing in the picture of the screen, for pages that Android has no words for. */
class Painted(val text: String, val box: Box, /** How sure she is of it, from 0 to 1. */ val sure: Float)

/** Turns what the two reading models say about a picture into lines and words. */
object Painting {
    /**
     * Where there is writing. [p] says for every spot of a small picture, [w] by [h], how likely that is. Spots that hang
     * together are one line, and since they only cover the middle of the letters, the line gets a little room around it.
     */
    fun lines(p: FloatArray, w: Int, h: Int): List<Box> {
        val done = BooleanArray(w * h); val stack = IntArray(w * h); val out = ArrayList<Box>()
        for (i in 0 until w * h) {
            if (done[i] || p[i] <= .3f) continue
            var n = 0; stack[n++] = i; done[i] = true; var l = w; var t = h; var r = 0; var b = 0; var sum = 0.0; var count = 0
            while (n > 0) {
                val k = stack[--n]; val x = k % w; val y = k / w; sum += p[k]; count++; l = min(l, x); r = max(r, x); t = min(t, y); b = max(b, y)
                if (x > 0 && !done[k - 1] && p[k - 1] > .3f) { done[k - 1] = true; stack[n++] = k - 1 }; if (x < w - 1 && !done[k + 1] && p[k + 1] > .3f) { done[k + 1] = true; stack[n++] = k + 1 }
                if (y > 0 && !done[k - w] && p[k - w] > .3f) { done[k - w] = true; stack[n++] = k - w }; if (y < h - 1 && !done[k + w] && p[k + w] > .3f) { done[k + w] = true; stack[n++] = k + w }
            }
            val wide = r - l + 1; val high = b - t + 1; if (high < 4 || wide < 3 || sum / count < .5) continue
            val d = (wide * high * 1.7 / (2 * (wide + high))).toInt(); out += Box(max(0, l - d), max(0, t - d), min(w, r + 1 + d), min(h, b + 1 + d))
        }
        return out.sortedWith(compareBy({ it.top / 12 }, { it.left }))
    }

    /** The lines of a page in the order somebody would read them. What stands side by side belongs together. */
    fun page(lines: List<Painted>): String {
        val rows = ArrayList<MutableList<Painted>>()
        for (l in lines.sortedBy { it.box.y }) { val r = rows.lastOrNull()?.takeIf { r -> r.any { kotlin.math.abs(it.box.y - l.box.y) < min(it.box.height, l.box.height) * 45 / 100 } }; if (r != null) r += l else rows += mutableListOf(l) }
        return rows.joinToString("\n") { r -> r.sortedBy { it.box.left }.joinToString(" ") { it.text } }
    }

    /** What stands in a line. For each of [moments] steps along it [y] says how likely each of [kinds] letters is, and the first of them is none at all. */
    fun words(y: FloatArray, from: Int, moments: Int, kinds: Int, letters: List<String>, /** Is told at which moment each letter was. */ at: MutableList<Int>? = null): Pair<String, Float> {
        val s = StringBuilder(); var was = 0; var sum = 0f; var n = 0
        for (m in 0 until moments) {
            val row = from + m * kinds; var top = 0; for (k in 1 until kinds) if (y[row + k] > y[row + top]) top = k
            if (top != 0 && top != was) { val l = letters.getOrElse(top - 1) { " " }; s.append(l); repeat(l.length) { at?.add(m) }; sum += y[row + top]; n++ }; was = top
        }
        // What is cut off in front is no longer counted either.
        val lead = s.length - s.trimStart().length; repeat(lead) { at?.removeAt(0) }
        return s.toString().trim() to if (n == 0) 0f else sum / n
    }
}
