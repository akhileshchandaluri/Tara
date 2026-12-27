package dev.tara.engine

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/** Everything a part of a sentence can ask for. The model knows them by these names. */
enum class Kind {
    TORCH_ON, TORCH_OFF, BRIGHTER, DIMMER, BRIGHT_SET, LOUDER, QUIETER, VOLUME_SET, MUTE, UNMUTE, SILENT, VIBRATE, RING, DND_ON, DND_OFF, SWITCH_ON,
    SWITCH_OFF, SETTINGS, MEDIA_PLAY, MEDIA_PAUSE, NEXT, PREVIOUS, FORWARD, REWIND, SONG, TIMER, TIMER_STOP, TIMER_LEFT, STOPWATCH, ALARM, ALARM_OFF,
    ALARM_SHOW, SNOOZE, REMIND, EVENT, AGENDA, CALL, ANSWER, HANGUP, MESSAGE, MAIL, REPLY, INBOX, INBOX_CLEAR, MISSED, CODE, ROUTE, NEAR, WEATHER,
    WHERE, OPEN, CLOSE, CLOSE_ALL, INSTALL, UNINSTALL, UPDATE_APPS, HOME, BACK, RECENTS, SHADE, QUICK, LOCK, POWER, SCREENSHOT, SPLIT, LAST_APP,
    WIDE, NARROW, SCROLL, ZOOM, TAP, TYPE, INSIDE, GAME, DRAW, SCREEN_ASK, NOTE, NOTES, FORGET, TRANSLATE, SUM, CLOCK, STATUS, KNOW, CHAT, WRITE,
    GET, FIND, PLAY, UNDO, AGAIN, HELP, SLEEP, STOP, PAUSE, RESUME, PAY, LOGIN, RULE, SELFIE, PHOTO, VIDEO, EDIT, POST, GIVE, KEEP, NONE, CHANGE,
    FETCH
}

/** What a word stands for within its part. */
enum class Sort { NONE, APP, WHO, TEXT, THING, PLACE, WHEN, LIKE, NUM, LANG }

/** One part of a sentence: what is wanted, how sure that is, its own words, and the names in it. */
class Clause(val kind: Kind, val sure: Float, val words: String, val slots: Map<Sort, String>, /** What it would be otherwise, and how likely that is. */ val other: Kind = kind, val rival: Float = 0f) {
    operator fun get(s: Sort) = slots[s]
    override fun toString() = "$kind ${"%.2f".format(java.util.Locale.ROOT, sure)} “$words”" + slots.entries.joinToString("") { " ${it.key}=${it.value}" }
}

/**
 * The model that lives inside the app. It reads a whole sentence and says which wishes are in it, whatever words were used:
 * "ek selfie lo, uspe crown laga ke insta pe daal do" is a selfie, a change to it, and a post on Instagram, and "I can't see
 * a thing in here" is the torch. It was taught for exactly this, and needs no internet at all.
 */
class Sense private constructor(internal val lore: Lore, private val net: Net, private val out: Net.Dense, tops: List<String>, names: List<String>) {
    private val kinds = tops.map { n -> Kind.entries.firstOrNull { it.name == n } ?: Kind.NONE }; private val sorts = names.map { n -> Sort.entries.firstOrNull { it.name == n } ?: Sort.NONE }

    /** Whether [word] is one that everybody uses, and not a name or something misheard. */
    fun common(word: String) = lore.whole(word)
    /** How close two words are in meaning, from nothing to one. */
    fun near(a: String, b: String) = lore.near(a, b)

    /** The same few sentences are asked about by several parts of the app at once, and every one of them costs. */
    private val seen = object : LinkedHashMap<List<Any>, List<Clause>>(32, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<List<Any>, List<Clause>>) = size > 24 }

    /** Reads [text]. [apps] are the names of what is installed and [people] the first names someone has saved, all folded by [Names.plain]. */
    fun read(text: String, apps: Set<String> = emptySet(), people: Set<String> = emptySet()): List<Clause> {
        val key = listOf(text, apps.size, people.size); synchronized(seen) { seen[key]?.let { return it } }
        val all = Words.split(text); val t = ArrayList<Token>(); val pause = ArrayList<Boolean>(); var gap = false
        for (x in all) if (x.low.any(Char::isLetterOrDigit)) { t += x; pause += gap && t.size > 1; gap = false } else if (x.low == "," || x.low == "." || x.low == ";") gap = true
        if (t.isEmpty() || t.size > MOST) return emptyList()
        val app = BooleanArray(t.size); var i = 0
        while (i < t.size) { val n = (4 downTo 1).firstOrNull { n -> i + n <= t.size && t.subList(i, i + n).joinToString(" ") { it.low } in apps }; if (n != null) { for (j in i until i + n) app[j] = true; i += n } else i++ }
        val cut = t.map { lore.pieces(it.low) }; val n = minOf(2 + cut.sumOf { it.size }, net.far); val id = IntArray(n); val m = FloatArray(n * 4); val at = IntArray(t.size); id[0] = lore.begin; var p = 1
        for ((k, c) in cut.withIndex()) {
            at[k] = minOf(p, n - 1); val w = t[k].low
            for (v in c) if (p < n - 1) { id[p] = v; if (app[k]) m[p * 4] = 1f; if (w in people) m[p * 4 + 1] = 1f; if (w in NUMBERS || w[0].isDigit()) m[p * 4 + 2] = 1f; if (pause[k]) m[p * 4 + 3] = 1f; p++ }
        }
        id[p] = lore.end; val o = out.some(net.read(id, m), at)
        return parts(text, t, o).also { r -> synchronized(seen) { seen[key] = r } }
    }

    private fun parts(text: String, t: List<Token>, o: Array<FloatArray>): List<Clause> {
        val spans = ArrayList<IntArray>(); var open: IntArray? = null
        for (i in t.indices) when (best(o[i], 0, 3)) { 1 -> open = intArrayOf(i, i).also { spans += it }; 2 -> if (open != null) open[1] = i else open = intArrayOf(i, i).also { spans += it }; else -> open = null }
        if (spans.isEmpty()) return emptyList()
        return spans.map { (a, end) ->
            // "Add a hat and" ends with the hat.
            var b = end; while (b > a && t[b].low in JOINTS) b--
            val p = kind(o, a, end); val k = p.indices.maxBy { p[it] }; val second = p.indices.filter { it != k }.maxBy { p[it] }; val names = LinkedHashMap<Sort, String>()
            var i = a
            while (i <= b) {
                val s = sorts[best(o[i], 3 + kinds.size, sorts.size)]; var j = i; while (j < b && sorts[best(o[j + 1], 3 + kinds.size, sorts.size)] == s) j++
                // Two stretches of the same sort are one name with a word lost in the middle, or the longer of the two.
                if (s != Sort.NONE) { val said = text.substring(t[i].start, t[j].end).trim(); val had = names[s]; names[s] = if (had == null || said.length > had.length) said else had }
                i = j + 1
            }
            Clause(kinds[k], p[k], text.substring(t[a].start, t[b].end).trim(), names, kinds[second], p[second])
        }
    }

    /** How likely each wish is for the words from [a] to [b], which all have a say. */
    private fun kind(o: Array<FloatArray>, a: Int, b: Int): FloatArray {
        val n = kinds.size; val sum = DoubleArray(n)
        for (i in a..b) { var top = Float.NEGATIVE_INFINITY; for (k in 0 until n) top = max(top, o[i][3 + k]); var all = 0.0; for (k in 0 until n) all += exp((o[i][3 + k] - top).toDouble()); val l = ln(all); for (k in 0 until n) sum[k] += (o[i][3 + k] - top).toDouble() - l }
        return FloatArray(n) { exp(sum[it] / (b - a + 1)).toFloat() }
    }

    private fun best(o: FloatArray, from: Int, n: Int): Int { var b = 0; for (i in 1 until n) if (o[from + i] > o[from + b]) b = i; return b }

    companion object {
        /** Longer than anyone speaks in one breath. */
        const val MOST = 46
        private val JOINTS = setOf("and", "then", "aur", "phir", "also", "ani")
        private val NUMBERS = "one two three four five six seven eight nine ten eleven twelve dozen half ek do teen char paanch".split(' ').toSet()

        /** The model that comes with the app. Null only if the file is damaged, and then everything works as it did without it. */
        val own: Sense? by lazy { runCatching { Sense::class.java.getResourceAsStream("/sense.bin")!!.buffered(1 shl 16).use(::load) }.getOrNull() }

        fun load(s: InputStream): Sense { val d = DataInputStream(s); require(d.readInt() == 0x54415232); val tops = Net.words(d); val names = Net.words(d); val lore = Net.lore(d); val net = Net.load(d, lore); return Sense(lore, net, Net.dense(d), tops, names) }
    }
}
