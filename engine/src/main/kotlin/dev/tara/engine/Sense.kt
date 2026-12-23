package dev.tara.engine

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.tanh

/** What one part of a sentence asks for. The order is the one the model was trained with. */
enum class Kind { SELFIE, PHOTO, VIDEO, FETCH, EDIT, POST, GIVE, KEEP, OPEN, FIND, PLAY, GET, CALL, DO, ASK, PAUSE, RESUME, STOP, CHANGE }

/** What a word stands for within its part. */
enum class Sort { NONE, APP, WHO, TEXT, THING, PLACE, WHEN, LIKE }

/** One part of a sentence: what is wanted, how sure that is, its own words, and the names in it. */
class Clause(val kind: Kind, val sure: Float, val words: String, val slots: Map<Sort, String>) {
    operator fun get(s: Sort) = slots[s]
    override fun toString() = "$kind ${"%.2f".format(java.util.Locale.ROOT, sure)} “$words”" + slots.entries.joinToString("") { " ${it.key}=${it.value}" }
}

/**
 * The model that lives inside the app. It reads a whole sentence and says which steps are in it, whatever words were used:
 * "ek selfie lo, uspe crown laga ke insta pe daal do" is a selfie, a change to it, and a post on Instagram. It was trained
 * for exactly this, has fewer than 300,000 numbers, and takes a few milliseconds on any phone, with no internet at all.
 */
class Sense private constructor(private val at: Map<String, Int>, private val meaning: ByteArray, private val deep: Int, private val scale: Float, private val grams: Grid, private val into: Layer, private val gates: List<Gate>, private val out: Layer) {

    /** Reads [text]. [apps] are the names of what is installed and [people] the first names someone has saved, all folded by [Names.plain]. */
    fun read(text: String, apps: Set<String> = emptySet(), people: Set<String> = emptySet()): List<Clause> {
        val all = Words.split(text); val t = ArrayList<Token>(); val pause = ArrayList<Boolean>(); var gap = false
        for (x in all) if (x.low.any(Char::isLetterOrDigit)) { t += x; pause += gap && t.size > 1; gap = false } else if (x.low == "," || x.low == "." || x.low == ";") gap = true
        if (t.isEmpty() || t.size > MOST) return emptyList()
        val app = BooleanArray(t.size)
        var i = 0
        while (i < t.size) { val n = (4 downTo 1).firstOrNull { n -> i + n <= t.size && t.subList(i, i + n).joinToString(" ") { it.low } in apps }; if (n != null) { for (j in i until i + n) app[j] = true; i += n } else i++ }
        val rows = Array(t.size) { k -> enter(t[k].low, app[k], t[k].low in people, pause[k]) }
        val o = gates.chunked(2).fold(rows) { r, (go, back) -> val a = go.run(r, false); val b = back.run(r, true); Array(r.size) { a[it] + b[it] } }.map(out::of)
        return parts(text, t, o)
    }

    private fun enter(w: String, app: Boolean, person: Boolean, pause: Boolean): FloatArray {
        val x = FloatArray(deep + grams.wide + 4)
        at[w]?.let { r -> for (j in 0 until deep) x[j] = meaning[r * deep + j] * scale }
        val g = shreds(w); for (r in g) for (j in 0 until grams.wide) x[deep + j] += grams.at(r, j) / g.size
        val n = deep + grams.wide; if (app) x[n] = 1f; if (person) x[n + 1] = 1f; if (w in NUMBERS || w[0].isDigit()) x[n + 2] = 1f; if (pause) x[n + 3] = 1f
        return into.of(x).also { for (j in it.indices) it[j] = tanh(it[j]) }
    }

    /** The word itself and its pieces of three and four letters, so a word nobody has taught her still looks like something. */
    private fun shreds(w: String): IntArray {
        val x = "<$w>"; val l = ArrayList<String>(); l += x
        for (i in 0..x.length - 3) l += x.substring(i, i + 3); for (i in 0..x.length - 4) l += x.substring(i, i + 4)
        return IntArray(minOf(l.size, 14)) { var h = 0x811c9dc5L; for (c in l[it]) h = ((h xor c.code.toLong()) * 0x01000193L) and 0xffffffffL; (h % (grams.high - 1)).toInt() + 1 }
    }

    private fun parts(text: String, t: List<Token>, o: List<FloatArray>): List<Clause> {
        val spans = ArrayList<IntArray>(); var open: IntArray? = null
        for (i in t.indices) when (best(o[i], 0, 3)) { 1 -> open = intArrayOf(i, i).also { spans += it }; 2 -> if (open != null) open[1] = i else open = intArrayOf(i, i).also { spans += it }; else -> open = null }
        val kinds = Kind.entries.size; val slots = Sort.entries.size
        return spans.map { (a, end) ->
            // "Add a hat and" ends with the hat.
            var b = end; while (b > a && t[b].low in JOINTS) b--
            val sum = DoubleArray(kinds)
            for (i in a..end) { var top = Float.NEGATIVE_INFINITY; for (k in 0 until kinds) top = max(top, o[i][3 + k]); var all = 0.0; for (k in 0 until kinds) all += exp((o[i][3 + k] - top).toDouble()); val l = ln(all); for (k in 0 until kinds) sum[k] += (o[i][3 + k] - top).toDouble() - l }
            val k = sum.indices.maxBy { sum[it] }; val names = LinkedHashMap<Sort, String>()
            var i = a
            while (i <= b) {
                val s = Sort.entries[best(o[i], 3 + kinds, slots)]; var j = i; while (j < b && Sort.entries[best(o[j + 1], 3 + kinds, slots)] == s) j++
                // Two stretches of the same sort are one name with a word lost in the middle, or the longer of the two.
                if (s != Sort.NONE) { val said = text.substring(t[i].start, t[j].end).trim(); val had = names[s]; names[s] = if (had == null || said.length > had.length) said else had }
                i = j + 1
            }
            Clause(Kind.entries[k], exp(sum[k] / (end - a + 1)).toFloat(), text.substring(t[a].start, t[b].end).trim(), names)
        }
    }

    private fun best(o: FloatArray, from: Int, n: Int): Int { var b = 0; for (i in 1 until n) if (o[from + i] > o[from + b]) b = i; return b }

    // ---- The arithmetic ----

    /** A table of small whole numbers with one scale for each row, which takes a quarter of the space. */
    private class Grid(val high: Int, val wide: Int, val by: FloatArray, val of: ByteArray) { fun at(r: Int, c: Int) = of[r * wide + c] * by[r] }
    private class Table(val high: Int, val wide: Int, val of: FloatArray) { fun times(r: Int, x: FloatArray): Float { var s = 0f; val o = r * wide; for (i in 0 until wide) s += of[o + i] * x[i]; return s } }
    private class Layer(val w: Table, val b: FloatArray) { fun of(x: FloatArray) = FloatArray(w.high) { w.times(it, x) + b[it] } }
    /** One direction of one layer that remembers what came before each word. */
    private class Gate(val x: Table, val h: Table, val bx: FloatArray, val bh: FloatArray) {
        fun run(rows: Array<FloatArray>, back: Boolean): Array<FloatArray> {
            val n = h.wide; var s = FloatArray(n); val out = Array(rows.size) { s }
            for (q in rows.indices) {
                val i = if (back) rows.size - 1 - q else q; val r = rows[i]; val now = FloatArray(n)
                for (j in 0 until n) {
                    val reset = sig(x.times(j, r) + bx[j] + h.times(j, s) + bh[j]); val keep = sig(x.times(n + j, r) + bx[n + j] + h.times(n + j, s) + bh[n + j])
                    now[j] = (1 - keep) * tanh(x.times(2 * n + j, r) + bx[2 * n + j] + reset * (h.times(2 * n + j, s) + bh[2 * n + j])) + keep * s[j]
                }
                s = now; out[i] = now
            }
            return out
        }
        private fun sig(v: Float) = 1f / (1f + exp(-v))
    }

    companion object {
        /** Longer than anyone speaks in one breath. */
        const val MOST = 48
        private val JOINTS = setOf("and", "then", "aur", "phir", "also", "ani")
        private val NUMBERS = "one two three four five six seven eight nine ten eleven twelve dozen half ek do teen char paanch".split(' ').toSet()

        /** The model that comes with the app. Null only if the file is damaged, and then everything works as it did without it. */
        val own: Sense? by lazy { runCatching { Sense::class.java.getResourceAsStream("/sense.bin")!!.buffered(1 shl 16).use(::load) }.getOrNull() }

        fun load(s: InputStream): Sense {
            val d = DataInputStream(s); require(d.readInt() == 0x54415241)
            fun bytes(n: Int) = ByteArray(n).also(d::readFully)
            fun floats(n: Int) = FloatArray(n) { d.readFloat() }
            fun grid(): Grid { val r = d.readInt(); val c = d.readInt(); return Grid(r, c, floats(r), bytes(r * c)) }
            fun table() = grid().let { g -> Table(g.high, g.wide, FloatArray(g.high * g.wide) { g.of[it] * g.by[it / g.wide] }) }
            fun layer() = table().let { Layer(it, floats(it.high)) }
            val words = String(bytes(d.readInt()), Charsets.UTF_8).split(' '); val deep = d.readInt(); val scale = d.readFloat(); val meaning = bytes(words.size * deep)
            val at = HashMap<String, Int>(words.size * 2); words.forEachIndexed { i, w -> at[w] = i }
            return Sense(at, meaning, deep, scale, grid(), layer(), List(4) { val x = table(); val h = table(); Gate(x, h, floats(x.high), floats(h.high)) }, layer())
        }
    }
}
