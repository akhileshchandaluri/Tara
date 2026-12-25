package dev.tara.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * What is likely to be said right now: the words on the screen, the names of apps and of people. Names from India are heard
 * in many spellings, so a name counts by its letters and, if it is long enough, by its bones: the sounds that stay the same
 * whether it is written Karthik, Kartik or Carthick.
 */
class Likely private constructor(internal val root: Node, internal val bones: Node, private val named: Map<String, List<Name>>, private val single: List<Name>, private val before: Likely?) {
    internal class Node(var gain: Float) { val next = HashMap<Char, Node>(4); /** A whole name ends here. */ var end = false }
    internal class Name(val label: String, val plain: String, val gain: Float)

    /** Knows [phrases] as well, each with how much likelier it is than any other word, from 0 to 1. This one stays as it is. */
    operator fun plus(phrases: Map<String, Float>): Likely {
        if (phrases.isEmpty()) return this
        val fresh = java.util.IdentityHashMap<Node, Boolean>(); val r = own(root, fresh); val b = own(bones, fresh); val names = HashMap<String, MutableList<Name>>(); val every = ArrayList<Name>()
        for ((p, g) in phrases) {
            val s = Names.plain(p); if (s.length < 2 || s.length > 60) continue
            put(r, s, g, fresh); every += Name(p.trim(), s, g); val k = bones(s); if (k.length >= 3) { put(b, k, g, fresh); names.getOrPut(k) { ArrayList(1) } += Name(p.trim(), s, g) }
        }
        return Likely(r, b, names, every, this)
    }
    /** A node that may be written to: the ones that were there before are copied first. */
    private fun own(n: Node, fresh: MutableMap<Node, Boolean>): Node = if (n in fresh) n else Node(n.gain).also { it.next.putAll(n.next); it.end = n.end; fresh[it] = true }
    private fun put(root: Node, s: String, g: Float, fresh: MutableMap<Node, Boolean>) { var n = root; for (c in s) { val o = n.next[c]; val x = if (o == null) Node(g).also { fresh[it] = true } else own(o, fresh); if (g > x.gain) x.gain = g; n.next[c] = x; n = x }; n.end = true }
    private fun called(bones: String): List<Name> { val a = named[bones].orEmpty(); val b = before?.called(bones).orEmpty(); return if (b.isEmpty()) a else if (a.isEmpty()) b else a + b }
    private val none: Boolean get() = single.isEmpty() && before?.none != false

    /** How far a sentence has come along the names it might be saying. */
    internal class Trail(val at: Array<Node>, val open: FloatArray, /** What is earned for good. */ val sure: Float, val fresh: Boolean) { val sum: Float get() { var m = 0f; for (o in open) m = max(m, o); return sure + m } }
    internal val start = Trail(arrayOf(root), floatArrayOf(0f), 0f, true); internal val startBones = Trail(arrayOf(bones), floatArrayOf(0f), 0f, true)

    /** One letter further. A blank ends the word: whole names keep what they have earned, and a name that broke off loses it. */
    internal fun step(t: Trail, c: Char): Trail {
        if (c == ' ') {
            if (t.fresh) return t
            var sure = t.sure; var best = 0f; for (i in t.at.indices) if (t.at[i].end) best = max(best, t.open[i]); sure += best
            // A longer name may go on after the blank, and a new one may begin.
            val go = t.at.indices.filter { t.at[it].next.containsKey(' ') }; val n = go.size
            return Trail(Array(n + 1) { if (it < n) t.at[go[it]].next[' ']!! else root }, FloatArray(n + 1) { if (it < n) max(0f, t.open[go[it]] - best) else 0f }, sure, true)
        }
        return along(t, c)
    }
    private fun along(t: Trail, c: Char): Trail {
        var n = 0; for (a in t.at) if (a.next.containsKey(c)) n++
        if (n == 0) return if (t.at.isEmpty() && !t.fresh) t else Trail(NONE, NO, t.sure, false)
        val at = arrayOfNulls<Node>(n); val open = FloatArray(n); var i = 0
        for (k in t.at.indices) t.at[k].next[c]?.let { x -> at[i] = x; open[i] = t.open[k] + x.gain; i++ }
        @Suppress("UNCHECKED_CAST") return Trail(at as Array<Node>, open, t.sure, false)
    }
    /** The bones of one more whole word. Where one word ends and the next begins is easily misheard, so names go on across it. */
    internal fun word(t: Trail, w: String): Trail {
        var x = t; for (c in bones(w)) x = along(x, c)
        var best = 0f; for (i in x.at.indices) if (x.at[i].end) best = max(best, x.open[i])
        val n = x.at.size; return Trail(Array(n + 1) { if (it < n) x.at[it] else bones }, FloatArray(n + 1) { if (it < n) max(0f, x.open[it] - best) else 0f }, x.sure + best, true)
    }

    /** What the sentence has earned if it ends here. */
    internal fun total(t: Trail): Float { var best = 0f; for (i in t.at.indices) if (t.at[i].end) best = max(best, t.open[i]); return t.sure + best }

    /** Writes names the way they are written: "tell Bavana" becomes "tell Bhavana" when there is one. */
    fun write(text: String, /** Whether something is an ordinary word. Those are only changed when they are hardly different. */ common: (String) -> Boolean = { false }): String {
        if (none) return text
        val t = Words.split(text).filter { x -> x.low.any(Char::isLetterOrDigit) }; if (t.isEmpty()) return text; val low = t.map { Names.plain(it.low) }; val code = low.map(::bones)
        val out = StringBuilder(); var from = 0; var i = 0
        while (i < t.size) {
            var hit: Triple<Int, Name, Int>? = null; val b = StringBuilder()
            for (n in 1..minOf(5, t.size - i)) {
                b.append(code[i + n - 1]); if (b.length > 24) break
                // Little words have no bones. They only belong to a name if that brings it closer: "a MB" is AMB, "Bavana I" is not.
                val all = called(b.toString())
                for (x in all) {
                    val far = far(low, i, n, x); if (n > 1 && (code[i].isEmpty() && far(low, i + 1, n - 1, x) <= far || code[i + n - 1].isEmpty() && far(low, i, n - 1, x) <= far)) continue
                    val most = max(Names.sound(low.subList(i, i + n).joinToString("")).length, Names.sound(x.plain).length); val usual = low.subList(i, i + n).all { it.length < 3 || common(it) }
                    if ((far == 0 && low.subList(i, i + n).joinToString("") == x.plain.replace(" ", "") || far * 100 <= most * (if (usual) (if (x.gain >= 1f) 26 else 0) else 45)) && (hit == null || hit.first < n || hit.third > far)) hit = Triple(n, x, far)
                }
            }
            // "Rahal" is no word, and Rahul is somebody she knows.
            if (hit == null && low[i].length >= 4 && !common(low[i])) near(low[i])?.let { hit = Triple(1, it, 1) }
            if (hit != null) { val end = t[i + hit.first - 1].end; out.append(text, from, t[i].start).append(if (hit.third == 0 && low.subList(i, i + hit.first).joinToString(" ") == hit.second.plain) text.substring(t[i].start, end) else hit.second.label); from = end; i += hit.first } else i++
        }
        return out.append(text, from, text.length).toString()
    }

    /** The only name that is hardly different from [word]. Only apps, people and what is on the screen come into question. */
    private fun near(word: String): Name? {
        val w = Names.sound(word); var best: Name? = null; var least = 99; var twice = false; var l: Likely? = this
        while (l != null) { for (all in l.close) if (all.plain[0] == word[0] || all.plain[0] in "kcq" && word[0] in "kcq") { val s = Names.sound(all.plain); if (kotlin.math.abs(s.length - w.length) > 1 || minOf(s.length, w.length) < 4) continue; val d = Names.distance(w, s, 1); if (d < least) { least = d; best = all; twice = false } else if (d == least && best?.plain != all.plain) twice = true }; l = l.before }
        return best.takeIf { least <= 1 && !twice }
    }
    private val close by lazy(LazyThreadSafetyMode.PUBLICATION) { single.filter { it.gain >= .6f && ' ' !in it.plain && it.plain.length >= 4 } }

    private fun far(low: List<String>, i: Int, n: Int, x: Name) = Names.distance(Names.sound(low.subList(i, i + n).joinToString("")), Names.sound(x.plain), 6)

    companion object {
        private val NONE = emptyArray<Node>(); private val NO = FloatArray(0); val NOTHING = Likely(Node(0f), Node(0f), emptyMap(), emptyList(), null)
        operator fun invoke(phrases: Map<String, Float>) = NOTHING + phrases
        private val FOLD = listOf("tch" to "c", "chh" to "c", "ph" to "f", "bh" to "b", "dh" to "d", "th" to "t", "kh" to "k", "gh" to "g", "jh" to "j", "sh" to "s", "ck" to "k", "ch" to "c", "qu" to "k")
        private val folded = java.util.concurrent.ConcurrentHashMap<String, String>()
        /** What is left of a name when only its firm sounds count. */
        fun bones(s: String): String {
            if (folded.size > 4000) folded.clear()
            return folded.getOrPut(s) {
                var x = s.lowercase(); for ((a, b) in FOLD) x = x.replace(a, b)
                val o = StringBuilder(); var was = ' '; for ((i, c0) in x.withIndex()) { val c = when (c0) { 'c' -> if (x.getOrNull(i + 1)?.let { it in "eiy" } == true) 's' else 'k'; 'q' -> 'k'; 'z' -> 's'; 'w' -> 'v'; else -> c0 }; if (c == 'x') { o.append("ks"); was = 's' } else if (c == 'h' && x.getOrNull(i - 1)?.let { it in "aeiou" } == true && x.getOrNull(i + 1)?.let { it in "aeiou" } == true) { o.append('h'); was = 'h' } else if (c.isLetterOrDigit() && c !in "aeiouyh") { if (c != was) o.append(c); was = c } else was = ' ' }; o.toString()
            }
        }
    }
}

/** One way to understand what was said. */
class Guess(val text: String, /** How well it fits the sound, and what is likely, as a logarithm. */ val score: Float, /** The sound alone. */ val sound: Float)

/**
 * Makes words of what the speech model hears. For every moment it says which bit of a word might come next, given the bits
 * before. Several readings are followed at once, because the likeliest sentence isn't the likeliest bit at every moment, and
 * because a name that is written on the screen is likelier than one that only sounds like it.
 */
class Spell(private val joint: Joint, private val likely: Likely = Likely.NOTHING, private val usual: Usual? = null, private val width: Int = 8, /** What one letter of an expected name is worth. */ private val pull: Float = PULL, /** What a usual way to put things is worth. */ private val lean: Float = LEAN, private val common: (String) -> Boolean = COMMON) {
    private val bits = joint.bits
    private val letters = Array(bits.size) { bits[it].map { c -> if (c == '▁') ' ' else c.lowercaseChar() }.filter { c -> c == ' ' || c.isLetterOrDigit() || c == '\'' }.toCharArray() }

    /** One reading, bit by bit. What a bit adds is worked out once, however often it is looked at. */
    private inner class Path(val before: Path?, val bit: Int, val trail: Likely.Trail, val frame: Likely.Trail, /** The last two whole words, and the one that is being said. */ val first: String, val second: String, val word: String, /** What usual words have earned. */ val used: Float, private val long: Int) {
        val next = HashMap<Int, Path>(4)
        val a: Int get() = before?.bit ?: -1
        /** A name counts by its letters or by its bones, whichever says more. */
        val worth = pull * max(trail.sum, BONE * frame.sum) + lean * used + EACH * long
        fun grow(b: Int): Path = next.getOrPut(b) {
            var t = trail; var f = first; var s = second; var w = word; var u = used; var x = frame
            for (c in letters[b]) { if (c != '\'') t = likely.step(t, c); if (c == ' ') { if (w.isNotEmpty()) { u += usual?.gain(f, s, w) ?: 0f; x = likely.word(x, w); f = s; s = w; w = "" } } else if (c != '\'') w += c }
            Path(this, b, t, x, f, s, w, u, long + 1)
        }
        /** The same for a whole word, without looking at bits. */
        fun word(x: String): Path { var t = likely.step(trail, ' '); for (c in x) t = likely.step(t, c); val u = used + if (word.isNotEmpty()) usual?.gain(first, second, word) ?: 0f else 0f; return Path(this, BLANK, t, if (word.isNotEmpty()) likely.word(frame, word) else frame, if (word.isEmpty()) first else second, if (word.isEmpty()) second else word, x, u, long + max(1, x.length / 3)) }
        /** What it is worth if nothing comes after it. */
        fun whole() = pull * max(likely.total(trail), BONE * likely.total(if (word.isNotEmpty()) likely.word(frame, word) else frame)) + lean * (used + (if (word.isNotEmpty() && usual != null) usual.gain(first, second, word) + usual.gain(second, word, Usual.END) else 0f)) + EACH * long
        fun text(): String { val l = ArrayList<String>(); var x: Path = this; while (x.before != null) { l += bits[x.bit]; x = x.before!! }; return l.asReversed().joinToString("").replace('▁', ' ').trim() }
    }
    private class Way(val path: Any, val sound: Float, val worth: Float)

    private var ways = listOf(Way(Path(null, BLANK, likely.start, likely.startBones, "", Usual.BEGIN, "", 0f, 0), 0f, 0f))
    private val room = ArrayList<FloatArray>()

    /** Goes on from here without changing this one: for looking at a sentence that isn't over yet. */
    fun fork(): Spell = Spell(joint, likely, usual, width, pull, lean).also { it.ways = ways }

    /** Takes in [n] more rows. */
    fun hear(rows: FloatArray, n: Int) { for (m in 0 until n) step(rows, m * joint.wide) }

    @Suppress("UNCHECKED_CAST")
    private fun step(rows: FloatArray, at: Int) {
        val now = LinkedHashMap<Path, Float>(width * 6)
        fun add(p: Path, s: Float) { val o = now[p]; now[p] = if (o == null) s else plus(o, s) }
        // Readings that end alike lead to the same next bits.
        val asked = HashMap<Int, FloatArray>(width * 2)
        for ((i, w) in ways.withIndex()) {
            val p = w.path as Path; val fits = asked.getOrPut((p.a + 1) * 1024 + p.bit) { if (room.size <= asked.size) room += FloatArray(bits.size); room[asked.size].also { joint.chances(rows, at, joint.after(p.a, p.bit), it) } }; val quiet = fits[BLANK]
            // Most moments bring nothing new, and then there is nothing to weigh.
            if (i == 0 && quiet > SURE) { ways = ways.map { Way(it.path, it.sound + quiet, it.worth + quiet) }; return }
            add(p, w.sound + quiet)
            for (b in FIRST until bits.size) if (fits[b] > FAR) add(p.grow(b), w.sound + fits[b])
        }
        val all = now.map { (p, s) -> Way(p, s, s + p.worth) }
        ways = if (all.size <= width) all.sortedByDescending { it.worth } else all.sortedByDescending { it.worth }.subList(0, width).let { l -> l.filter { it.worth > l[0].worth - 14f } }
    }

    /** What has been said so far, the likeliest first. */
    fun guesses(many: Int = 6): List<Guess> {
        val out = LinkedHashMap<String, Guess>()
        for (w in ways) { val p = w.path as Path; val t = likely.write(p.text(), common); val k = Names.plain(t); val g = w.sound + p.whole(); val o = out[k]
            // "Open YouTube" and "open youtube." are one sentence.
            out[k] = if (o == null) Guess(t, g, w.sound) else Guess(if (g > o.score) t else o.text, plus(o.score, g), plus(o.sound, w.sound)) }
        return out.values.sortedByDescending { it.score }.take(many)
    }

    /** What [text] is worth apart from its sound: the names in it, and how usual it is to say that. */
    private fun worth(text: String): Float { var p = Path(null, BLANK, likely.start, likely.startBones, "", Usual.BEGIN, "", 0f, 0); for (w in Names.plain(text).split(' ')) p = p.word(w); return p.whole() }

    /**
     * Holds sentences that came from somewhere else, such as the phone's own recogniser, against the same sound. What can't
     * have been said is left out.
     */
    fun check(rows: FloatArray, n: Int, texts: List<String>): List<Guess> = texts.mapNotNull { t ->
        val k = Names.plain(t); if (k.isEmpty() || k.length > 160) return@mapNotNull null
        Spell(joint, Likely(mapOf(k to 1f)), null, 5, 1.8f, 0f).also { it.hear(rows, n) }.guesses(5).firstOrNull { Names.plain(it.text) == k }?.let { Guess(t, it.sound + worth(t), it.sound) }
    }

    companion object {
        /**
         * Puts together what was understood when the same sound was listened to more than once. A sentence that several
         * times made sense counts for more than one that was only ever heard once.
         */
        fun agree(all: List<List<Guess>>): List<Guess> {
            if (all.size == 1) return all[0]; val text = LinkedHashMap<String, String>(); for (l in all) for (g in l) text.getOrPut(Names.plain(g.text)) { g.text }
            val by = all.map { l -> l.associateBy { Names.plain(it.text) } }; val least = all.map { l -> (l.minOfOrNull { it.score } ?: 0f) - 2.5f }
            return text.map { (k, t) -> Guess(t, by.indices.sumOf { (by[it][k]?.score ?: least[it]).toDouble() }.toFloat() / all.size, by.indices.sumOf { (by[it][k]?.sound ?: least[it]).toDouble() }.toFloat() / all.size) }.sortedByDescending { it.score }
        }

        private val COMMON: (String) -> Boolean = { Sense.own?.common(it) == true }
        /** There are about half as many bones in a name as letters. */
        private const val BONE = 1.7f
        /** Following several readings at once favours the short ones, so every bit that was heard counts a little. */
        private const val EACH = .6f
        const val PULL = .3f; const val LEAN = .2f
        private const val BLANK = 0; /** The first bit that is one: before it come the blank and two that are never said. */ private const val FIRST = 3
        private const val FAR = -8f; private const val SURE = -.012f
        private fun plus(a: Float, b: Float): Float { val hi = max(a, b); val d = if (a > b) b - a else a - b; return if (d < -14f) hi else hi + ln(1f + exp(d)) }
    }
}
