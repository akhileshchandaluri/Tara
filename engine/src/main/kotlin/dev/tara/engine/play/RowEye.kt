package dev.tara.engine.play

/**
 * Counts what is drawn along a slider, such as the numbers 1 to 10 under "How many seats?". Android only tells how far
 * such a slider is, and "11%" says nothing about how many seats that will be.
 */
object RowEye {
    /** Words on a page whose slider stands for a number of something. */
    private val counts = Regex("(?i)\\b(?:quantity|qty|how many|number of|no\\.? of|count|tickets?|seats?|guests?|people|persons?|passengers?|adults?|rooms?|nights?|items?)\\b")
    fun counts(words: String) = counts.containsMatchIn(words.replace('_', ' '))

    /** The middle of every number between [left] and [right], or nothing when there is only a line. */
    fun marks(p: Pixels, left: Int, top: Int, right: Int, bottom: Int): List<Int> {
        val l = left.coerceIn(0, p.w - 1); val r = right.coerceIn(l + 1, p.w); val t = top.coerceIn(0, p.h - 1); val b = bottom.coerceIn(t + 1, p.h)
        if (r - l < 60 || b - t < 12) return emptyList()
        val seen = HashMap<Int, Int>(); for (y in t until b step 3) for (x in l until r step 3) { val c = p[x, y] and 0xf0f0f0; seen[c] = (seen[c] ?: 0) + 1 }
        val back = seen.maxBy { it.value }.key or 0x080808
        val ink = BooleanArray(r - l) { i -> var n = 0; for (y in t until b) if (Pixels.apart(p[l + i, y], back) > 110) n++; n >= 2 }
        // The two digits of "10" stand close together, two numbers never do.
        val near = maxOf(4, (r - l) / 60); val runs = ArrayList<IntArray>()
        for (i in ink.indices) if (ink[i]) { val last = runs.lastOrNull(); if (last != null && i - last[1] <= near) last[1] = i else runs += intArrayOf(i, i) }
        if (runs.size !in 3..22) return emptyList()
        val mid = runs.map { (it[0] + it[1]) / 2f }; val wide = r - l
        // The numbers stand evenly. The rhythm that most of them follow is the right one, even if something lies over a few of
        // them, Tara's own star for example, or if one was only half drawn yet.
        var step = 0f; var from = 0f; var most = 0f; var hits = 0
        for (i in mid.indices) for (j in i + 1 until mid.size) for (k in 1..3) {
            val s = (mid[j] - mid[i]) / k; if (s < wide / 16f) continue
            val on = mid.indices.filter { runs[it][1] - runs[it][0] < s * 9 / 8 }.mapNotNull { x -> val q = (mid[x] - mid[i]) / s; val n = Math.round(q); if (kotlin.math.abs(q - n) < .15f) n to mid[x] else null }.distinctBy { it.first }
            val lost = (on.maxOf { it.first } - on.minOf { it.first } + 1) - on.size; val score = on.size - lost * .7f + s / wide * .2f
            if (score > most) { most = score; hits = on.size; step = s; from = mid[i]; if (on.size > 2) { val a = on.minBy { it.first }; val b = on.maxBy { it.first }; if (b.first > a.first) { step = (b.second - a.second) / (b.first - a.first); from = a.second } } }
        }
        if (hits < 3 || hits * 10 < runs.count { it[1] - it[0] < step * 9 / 8 } * 6) return emptyList()
        // The row goes on to both ends of the slider, whether or not the last ones could be seen.
        while (from - step >= step * .25f) from -= step
        val out = ArrayList<Int>(); var x = from; while (x <= wide - step * .25f || out.isEmpty()) { out += l + Math.round(x); x += step }
        return if (out.size in 3..15 && hits * 2 >= out.size) out else emptyList()
    }
}
