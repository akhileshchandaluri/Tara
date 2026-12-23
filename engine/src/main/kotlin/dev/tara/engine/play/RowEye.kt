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
        val all = runs.map { l + (it[0] + it[1]) / 2 }
        if (all.size !in 3..15) return emptyList()
        val gaps = all.zipWithNext { a, c -> c - a }; val mid = gaps.sorted()[gaps.size / 2]
        return if (gaps.all { it * 4 in mid * 3..mid * 5 } && runs.all { it[1] - it[0] < mid * 9 / 8 }) all else emptyList()
    }
}
