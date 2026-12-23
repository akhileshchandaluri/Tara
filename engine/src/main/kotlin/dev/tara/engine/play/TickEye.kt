package dev.tara.engine.play

import dev.tara.engine.Box
import dev.tara.engine.Scene

/**
 * Many lists show with a small circle at the end of a row whether it is chosen, and tell Android nothing about it. Pressing
 * such a row looks as if nothing had happened, so it gets pressed again, which takes the choice back. The picture knows.
 */
object TickEye {
    private val chooses = Regex("(?i)^(?:done|save|apply|ok|confirm|select|choose|add|next|continue|finish|update|share|send|create)\\b.{0,14}$")

    /** The rows with something small and nameless at one end, and where that is. Empty when this isn't a list to choose from. */
    fun rows(s: Scene): Map<Int, Box> {
        if (s.nodes.none { s.visible(it) && chooses.matches(s.name(it).trim()) }) return emptyMap()
        val out = HashMap<Int, Box>()
        for (r in s.nodes) {
            if (!r.clickable || r.checkable || !s.visible(r) || r.box.width < s.width / 2 || r.box.height !in s.height / 40..s.height / 7) continue
            val end = s.nodes.filter { n -> n.at != r.at && s.visible(n) && !n.clickable && s.name(n).isBlank() && n.text.isBlank() && n.box.width in s.width / 30..s.width / 5 && n.box.height in s.width / 30..s.width / 5 && n.box.width < n.box.height * 2 && n.box.height < n.box.width * 2 &&
                n.box.top >= r.box.top - 8 && n.box.bottom <= r.box.bottom + 8 && (n.box.x > r.box.right - r.box.width / 5 || n.box.x < r.box.left + r.box.width / 7) }
            // Where a row has pictures at both ends, the circle is the one at the right.
            end.maxByOrNull { it.box.x }?.let { out[r.at] = it.box }
        }
        return if (out.size >= 2) out else emptyMap()
    }

    /** True when the little thing in [b] is filled in, false when it is only a ring, a frame or a plus, null when nothing is there. */
    fun filled(p: Pixels, b: Box): Boolean? {
        val l = b.left.coerceIn(0, p.w - 1); val r = b.right.coerceIn(l + 1, p.w); val t = b.top.coerceIn(0, p.h - 1); val d = b.bottom.coerceIn(t + 1, p.h); val w = r - l; val h = d - t
        if (w < 16 || h < 16) return null
        // The ground is what the rim shows.
        val rim = ArrayList<Int>(); for (x in l until r step 2) { rim += p[x, t]; rim += p[x, d - 1] }; for (y in t until d step 2) { rim += p[l, y]; rim += p[r - 1, y] }
        fun mid(s: Int): Int = rim.map { (it shr s) and 255 }.sorted()[rim.size / 2]
        val ground = (mid(16) shl 16) or (mid(8) shl 8) or mid(0)
        // Only the biggest thing in there counts. An edge of something else may reach into the corner.
        val on = BooleanArray(w * h) { Pixels.apart(p[l + it % w, t + it / w], ground) > 90 }; val todo = IntArray(w * h); var most = 0; var full = 0f
        for (start in on.indices) {
            if (!on[start]) continue
            var head = 0; var tail = 0; todo[tail++] = start; on[start] = false; var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
            while (head < tail) { val q = todo[head++]; val x = q % w; val y = q / w; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                for (n in intArrayOf(if (x > 0) q - 1 else -1, if (x < w - 1) q + 1 else -1, q - w, if (y < h - 1) q + w else -1)) if (n >= 0 && on[n]) { on[n] = false; todo[tail++] = n } }
            val bw = x1 - x0 + 1; val bh = y1 - y0 + 1
            if (bw * bh > most && bw >= 12 && bh >= 12 && bw <= bh * 1.5 && bh <= bw * 1.5) { most = bw * bh; full = tail / (bw * bh).toFloat() }
        }
        return if (most == 0) null else full >= .52f
    }

    /** Which rows are chosen, when at least two of them can be told. */
    fun read(p: Pixels, rows: Map<Int, Box>): Map<Int, Boolean> = rows.mapNotNull { (k, b) -> filled(p, b)?.let { k to it } }.toMap().let { if (it.size >= 2) it else emptyMap() }
}
