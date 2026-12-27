package dev.tara.engine

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.exp

/**
 * Finds what to press on a screen for a request, by what things mean and not only by what they say: "what are people
 * saying" is the button "Comments", and "my old orders" begins with "Account". It learned that on screens that were made
 * up, knows no app by name, and says so when nothing on the screen fits. It reads the screen on the phone itself.
 */
class Finger private constructor(private val lore: Lore, private val net: Net, private val two: Net.Dense, private val no: Net.Dense) {
    /** [node] is what to press. [there] says that it is what was asked for, and not only the way to it. [twins] is how many others look just the same. */
    class Pick(val node: Node, val sure: Float, val there: Boolean, val label: String, val twins: Int = 0)

    /** What to press on [s] for [goal]. Null when nothing there has to do with it. */
    fun pick(goal: String, s: Scene): Pick? {
        val things = seen(s).ifEmpty { return null }; val words = Words.split(goal).map { it.low }.filter { it.any(Char::isLetterOrDigit) }.take(26)
        val id = ArrayList<Int>(MOST); val marks = ArrayList<FloatArray>(MOST); val blank = FloatArray(NOTES)
        id += lore.begin; marks += blank; for (w in words) for (p in lore.pieces(w)) { id += p; marks += blank }; id += lore.end; marks += blank
        val at = IntArray(things.size) { -1 }
        for ((i, x) in things.withIndex()) {
            val (n, label) = x; val p = ArrayList<Int>(EACH); for (w in cut(label)) { for (q in lore.pieces(w)) if (p.size < EACH) p += q; if (p.size == EACH) break }; if (p.isEmpty()) p += lore.none
            if (id.size + p.size >= MOST) break
            at[i] = id.size
            for ((k, q) in p.withIndex()) {
                val m = FloatArray(NOTES); m[ORDER.indexOf(n.role).coerceAtLeast(0)] = 1f; val r = ORDER.size
                m[r] = 1f; if (k == 0) m[r + 1] = 1f; m[r + 2] = n.box.x.toFloat() / s.width; m[r + 3] = n.box.y.toFloat() / s.height; if (n.clickable || n.editable) m[r + 4] = 1f; if (n.checked) m[r + 5] = 1f; if (n.selected) m[r + 6] = 1f
                id += q; marks += m
            }
        }
        id += lore.end; marks += blank
        val m = FloatArray(id.size * NOTES); marks.forEachIndexed { i, x -> x.copyInto(m, i * NOTES) }; val x = net.read(id.toIntArray(), m)
        // Everything on the screen is weighed against everything else, and against "it isn't here".
        val score = FloatArray(1 + 2 * things.size) { Float.NEGATIVE_INFINITY }; score[0] = no.some(x, intArrayOf(0))[0][0]
        val here = things.indices.filter { at[it] >= 0 }; two.some(x, IntArray(here.size) { at[here[it]] }).forEachIndexed { k, o -> score[1 + here[k]] = o[0]; score[1 + things.size + here[k]] = o[1] }
        val top = score.max(); var all = 0f; for (i in score.indices) { score[i] = exp(score[i] - top); all += score[i] }
        val k = score.indices.maxBy { score[it] }
        // The same button several times, such as "Like" under every post: together they are as sure as one alone would be, and the one in the middle of the screen is what somebody is looking at.
        val first = if (k == 0) 0 else if (k <= things.size) 1 else 1 + things.size; val best = if (k == 0) return null else k - first
        // A window that begins with "Play against the computer", its heading and the button of that name are one thing to somebody who asks for it. What gets pressed is the button.
        val word = things[best].second.substringBefore(',').trim(); fun able(j: Int) = things[j].first.let { it.clickable || it.editable }
        val kin = things.indices.filter { j -> j == best || at[j] >= 0 && word.length > 2 && things[j].second.substringBefore(',').trim().equals(word, true) && (!able(j) || !able(best) || within(things[j].first.box, things[best].first.box) || within(things[best].first.box, things[j].first.box)) }
        val i = kin.filter(::able).minByOrNull { things[it].first.box.let { b -> b.width.toLong() * b.height } } ?: best; val (n, label) = things[i]
        val same = things.indices.filter { j -> things[j].second == label && things[j].first.role == n.role && at[j] >= 0 }
        val sure = (same + kin).distinct().sumOf { score[first + it].toDouble() }.toFloat() / all; val node = if (same.size < 2) n else things[same.minBy { kotlin.math.abs(things[it].first.box.y - s.height * 45 / 100) }].first
        return Pick(node, sure, first == 1, label, same.size - 1)
    }

    private fun within(a: Box, b: Box) = a.left >= b.left && a.right <= b.right && a.top >= b.top && a.bottom <= b.bottom

    /** A label as the words it was taught with. */
    private fun cut(s: String): List<String> = SIGNS.replace(s.lowercase(), " ").trim().split(SPACE).filter { it.isNotEmpty() }.take(12)

    companion object {
        private const val MOST = 360; private const val EACH = 9
        /** The order the model learned them in. */
        private val ORDER = listOf(Role.BUTTON, Role.FIELD, Role.SWITCH, Role.CHECK, Role.TAB, Role.ITEM, Role.SLIDER, Role.IMAGE, Role.TEXT, Role.LIST, Role.OTHER, Role.OPTION, Role.DROPDOWN)
        private val NOTES = ORDER.size + 7
        private val SIGNS = Regex("[^a-z0-9₹+/%.&' ]"); private val SPACE = Regex("\\s+")

        /** The things on [s] that could be meant, from top to bottom, with what somebody would call them. */
        fun seen(s: Scene): List<Pair<Node, String>> {
            val taken = HashSet<Int>(); val out = ArrayList<Pair<Node, String>>()
            for (n in s.nodes) {
                if (!s.visible(n) || n.password) continue
                val t = s.touchable(n); val able = t.enabled && (t.clickable || t.editable)
                val label = (if (able) s.name(t).ifBlank { s.name(n) } else n.text).ifBlank { if (able) n.id.replace('_', ' ') else "" }.replace('\n', ' ').trim()
                if (label.isBlank() || Scene.advert(label)) continue
                if (able) { if (taken.add(t.at)) out += t to label } else if (label.length <= 60 && n.role == Role.TEXT) out += n to label
            }
            return out.sortedWith(compareBy({ (it.first.box.y * 50 / s.height.coerceAtLeast(1)) }, { it.first.box.x })).distinctBy { (n, l) -> l to n.box }
        }

        /**
         * How sure she may be of [p]. On real pages, a button that shares a word with the wish was the right one in 15 of 16 cases. One that shares none was only right
         * in 3 of 4, and in 5 of 8 if its meaning isn't close either, however sure she was. "Updates" is a guess when somebody asks for the traffic. If there is
         * [somebody] who can be asked, she doesn't guess.
         */
        fun honest(goal: String, p: Pick, somebody: Boolean): Pick {
            if (!p.there || Here.word(goal, p.label) > 0f) return p; val l = Names.plain(p.label).split(' ').filter { it.length > 1 }; val own = Sense.own ?: return p
            val near = Names.plain(goal).split(' ').filter { it.length > 1 && it !in LITTLE }.maxOfOrNull { g -> l.maxOfOrNull { own.near(g, it) } ?: 0f } ?: 0f
            return if (near > .3f || p.sure >= .95f && (near > .2f || !somebody)) p else Pick(p.node, p.sure * (if (near > .2f || !somebody) .84f else .75f), true, p.label, p.twins)
        }
        private val LITTLE = "the an to in on at of for my me it this that open show go with how do is what get from by and".split(' ').toSet()

        /** Loads it, and lets Android get used to the arithmetic, so the first real look isn't the slow one. */
        fun warm() {
            val names = listOf("Back", "Search", "More options", "Best biryani recipe, 12 minutes", "Like", "Dislike", "Share", "Subscribe", "Comments 1.2K", "Home", "Shorts", "You")
            val s = Scene("warm", names.mapIndexed { i, n -> Node(i, -1, if (i > 8) Role.TAB else Role.BUTTON, n, box = Box(100, 150 * i + 50, 500, 150 * i + 150), clickable = true) }); repeat(3) { own?.pick("open the comments", s) }
        }

        val own: Finger? by lazy { Sense.own?.let { s -> runCatching { Finger::class.java.getResourceAsStream("/finger.bin")!!.buffered(1 shl 16).use { load(it, s) } }.getOrNull() } }
        fun load(s: InputStream, words: Sense): Finger { val d = DataInputStream(s); require(d.readInt() == 0x54414631); val net = Net.load(d, words.lore); return Finger(words.lore, net, Net.dense(d), Net.dense(d)) }
    }
}
