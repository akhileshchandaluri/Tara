package dev.tara.engine

import kotlin.math.max
import kotlin.math.min

/** How words sound, as far as their letters tell. English is written in odd ways, and this only has to be good enough to say what was heard for what. */
object Sounds {
    private val pairs = listOf("tion" to "Sn", "sion" to "Zn", "ight" to "Yt", "ough" to "o", "tch" to "C", "chh" to "C", "sch" to "sk", "ch" to "C", "sh" to "S", "th" to "T", "ph" to "f", "gh" to "g", "ck" to "k", "kn" to "n", "wr" to "r", "qu" to "kw", "wh" to "w", "ng" to "N",
        "bh" to "b", "dh" to "d", "kh" to "k", "jh" to "j", "ee" to "i", "ea" to "i", "ie" to "i", "ey" to "i", "oo" to "u", "ou" to "W", "ow" to "W", "ai" to "e", "ay" to "e", "ei" to "e", "oa" to "o", "au" to "o", "aw" to "o", "aa" to "a", "x" to "ks")
    private const val VOWELS = "aeiouYW"
    private val kin = listOf("pb", "td", "kg", "fv", "szZ", "SCjZ", "TtdsfT", "mnN", "lr", "vw", "bv", "sS", "Cts")
    private val known = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The sounds of [s], one sign for each. */
    fun of(s: String): String {
        if (known.size > 4000) known.clear()
        return known.getOrPut(s) { Names.plain(s).split(' ').joinToString("") { word(it) } }
    }
    private fun word(w0: String): String {
        var w = w0.filter { it.isLetterOrDigit() }; if (w.isEmpty()) return ""; if (w[0].isDigit()) return w
        // "Chase" and "home" end with the sound before the e, and the vowel in front is long.
        if (w.length > 3 && w.endsWith('e') && w[w.length - 2] !in "aeiou" && w.dropLast(1).any { it in "aeiouy" }) w = w.dropLast(1)
        val o = StringBuilder(); var i = 0
        while (i < w.length) {
            val p = pairs.firstOrNull { w.startsWith(it.first, i) }; if (p != null) { o.append(p.second); i += p.first.length; continue }
            val c = w[i]; val next = w.getOrNull(i + 1)
            o.append(when (c) { 'c' -> if (next != null && next in "eiy") 's' else 'k'; 'q' -> 'k'; 'g' -> if (next != null && next in "eiy" && i > 0) 'j' else 'g'; 'y' -> if (i == 0) 'y' else 'i'; else -> c }); i++
        }
        val out = StringBuilder(); for (c in o) if (out.isEmpty() || out.last() != c) out.append(c); return out.toString()
    }

    private fun swap(a: Char, b: Char): Float = if (a == b) 0f else if (a in VOWELS && b in VOWELS) .32f else if (a in VOWELS || b in VOWELS) 1f else if (kin.any { a in it && b in it }) .4f else .95f
    private fun drop(c: Char): Float = if (c in VOWELS) .4f else if (c in "hyw") .35f else if (c in "tdsnzk") .6f else .75f

    /** How far apart two stretches of speech sound, from 0 to about 1. "Chess" and "just" are .4 apart, "chess" and "volume" nearly 1. */
    fun far(a: String, b: String): Float {
        val x = of(a); val y = of(b); if (x.isEmpty() || y.isEmpty()) return 1f; if (x == y) return 0f
        var d = FloatArray(y.length + 1); for (j in 1..y.length) d[j] = d[j - 1] + drop(y[j - 1])
        for (i in 1..x.length) { val p = d; d = FloatArray(y.length + 1); d[0] = p[0] + drop(x[i - 1]); for (j in 1..y.length) d[j] = min(p[j - 1] + swap(x[i - 1], y[j - 1]), min(p[j] + drop(x[i - 1]), d[j - 1] + drop(y[j - 1]))) }
        return min(1f, d[y.length] / (max(x.length, y.length) * .82f))
    }
}

/**
 * Somebody says it again, or says only the word that matters once more. Nobody does that when things went right. So she has
 * made a mistake, and finds out which one: a word was heard wrong, and then the new one is put where it belongs in the sentence
 * from before. Or the words were right and their meaning wasn't, and then doing the same thing again would be the same mistake.
 * None of this knows any app or any wish. It only compares what was said with what was said before it.
 */
object Mend {
    /** The last wish: the words she made of it, what else the same sound could have been, and everything she has done for it so far. */
    class Wish(val text: String, val others: List<String> = emptyList(), val tried: List<List<Act>> = emptyList())

    sealed interface Said {
        /** The same wish. [text] is all of it, the way it was meant. [heard] says that she had the words right, so it was their meaning that was wrong. */
        data class Again(val text: String, val heard: Boolean, /** The word she got wrong, and what it was. */ val slip: Slip? = null) : Said
        /** Something was heard wrong, but she can't be certain what it was. [texts] are the likeliest sentences. */
        data class Unsure(val texts: List<String>) : Said
        /** It was wrong, and that is all they say. */
        data object Wrong : Said
    }

    private class Part(val low: List<String>, val raw: List<String>) { val size get() = low.size; fun low(i: Int, k: Int) = low.subList(i, i + k).joinToString(" ") }
    private fun part(s: String) = Words.split(s).filter { it.low.any(Char::isLetterOrDigit) }.let { t -> Part(t.map { Names.plain(it.low) }, t.map { it.raw }) }

    /** What people say in front of a correction. */
    private const val NO = "no+|nope|nah|nahi|nahin|wrong|not (?:that|this|it)(?: one)?|sorry|arre|arey|are"
    private val lead = Regex("(?i)^(?:(?:$NO|hey|tara|wait|listen|oh|ok|okay|but|actually|please|again|once more|well|i)[\\s,.!]+(?=\\S))*?(?:(?:i|we) (?:said|say|meant?|asked(?: you)? for|asked you to|told you to|want(?:ed)?|need|was saying|am saying)(?: to say)?|i'?m saying|it'?s|that'?s|what i (?:said|meant) (?:was|is))[\\s,:]+(?=\\S)")
    private val nos = Regex("(?i)^(?:(?:$NO|hey|tara|wait|oh|but|actually|again)[\\s,.!]+(?=\\S))*(?:$NO|again)[\\s,.!]+(?=\\S)"); private val tail = Regex("(?i)[\\s,]+(?:again|instead|i said|i meant|not (?:that|this)(?: one)?)[.!]?$")
    private val wrongs = Regex("^(?:(?:no|nope|nah|hey|tara|oh|but|nahi|arre|wait|stop) )*(?:no|nope|nah|nahi|nahin|galat|wrong|no no|not (?:that|this|it)(?: one)?|(?:that|this|it) (?:is|s) (?:wrong|not it|not right|not correct)|thats (?:wrong|not it|not right)|wrong (?:one|app|thing|song|video|page)|not (?:that|this) (?:app|song|video|page|thing)|" +
        "(?:that|this|it)(?: is| s|s)? not what i (?:said|meant|asked(?: for)?|want(?:ed)?)|not what i (?:said|meant|asked(?: for)?|want(?:ed)?)|you (?:got|heard|understood|took) (?:it|that|me|this) wrong|you misunderstood(?: me| it| that)?|you didnt understand(?: me| it| that)?|i did(?:nt| not) (?:say|mean|ask for|want) (?:that|this|it))(?: (?:tara|please|yaar|bro|bhai))*$")

    /** What a "no" in front of something else is easily heard as. */
    private val blurred = Regex("(?i)^(?:note|know|now|nor|not|knot|node|nah)[\\s,.]+(?=\\S)")
    /**
     * Whether two sentences are about the same thing, so that the one can explain the other. "Make the music louder" explains "louder", but whoever says
     * "turn off the torch" after it has gone on to something else, and "call papa" says nothing about what "call mom" means.
     */
    fun about(a: String, b: String): Boolean { val y = part(b).low.telling(); return part(a).low.telling().any { it.length > 2 && it !in verbs && it in y } }
    /** Whether somebody says outright that it was wrong: "no, I said chess". */
    fun firm(text: String) = lead.containsMatchIn(text) || nos.containsMatchIn(text) || wrongs.matches(Names.plain(text))
    /** A "no" that has nothing to do with a mistake. */
    private val polite = Regex("^(?:no+ )+(?:thanks|thank|problem|problems|worries|need|one|way|idea|more|longer|matter|doubt|hurry|rush|issue|issues)\\b|^(?:sorry (?:to|about|for|i|im)|its (?:ok|okay|fine|good|raining|done)|it s (?:ok|okay|fine|good|raining|done))\\b")

    /** Little words that hold a sentence together. Whether they were said again says nothing. */
    private val glue = "the a an to in on at of for and then with my me your it its this that please can could will would you i we us now just hey tara ok okay so up from by into some is are do does want need like let lets go get one thing also too here there about as or if".split(' ').toSet()
    private val verbs = "open play search find show watch listen start launch call text message send book order buy get turn set switch make take read write check go navigate close stop pause add remove delete remind note draw translate tell ask put scroll tap press click type post share download install use look see give bring compare".split(' ').toSet()
    private fun List<String>.telling() = filter { it !in glue }

    /**
     * What [now] says about [wish]. The likeliest of what was heard comes first in [now]. [ms] is how long ago the last wish was done with, and 0 while
     * she is still at it. [read] is how she understands a sentence, and [sound] what is left of both recordings. Null when it is a wish of its own.
     */
    fun of(now: List<String>, wish: Wish, ms: Long, read: (String) -> Reading, sound: Sound? = null, /** She has just asked what was meant, so this is the answer. */ asked: Boolean = false, /** Whether a name is somebody's or an app's. */ knows: (String) -> Boolean = { false }, /** It was typed, so it is certain, and meant for her. */ typed: Boolean = false, /** What she tried has come to nothing. */ failed: Boolean = false): Said? {
        val first = now.firstOrNull()?.trim().orEmpty(); if (first.isEmpty()) return null; val plain = Names.plain(first); if (polite.containsMatchIn(plain)) return null
        if (wrongs.matches(plain)) return if (ms < FAR) Said.Wrong else null
        var rest = lead.replace(first, ""); var mark = rest != first; if (!mark) { rest = nos.replace(first, ""); mark = rest != first }; tail.find(rest)?.let { if (it.range.first > 0) { rest = rest.substring(0, it.range.first); mark = true } }; mark = mark || asked; rest = rest.trim().trimEnd('.', '!', '?', ',')
        // "No, the calculator" and "note the calculator" sound the same. Right after something else was opened, it is a no.
        if (!mark && !typed && ms < SOON && blurred.containsMatchIn(first)) (of(listOf(blurred.replace(first, "no, ")), wish, ms, read, sound, asked, knows) as? Said.Again)?.takeIf { s -> !s.heard && read(s.text).let { r -> sense(r) == 1f && r.acts.map { it::class } == wish.tried.lastOrNull()?.map { it::class } } }?.let { return it }
        // Without a "no" in front it has to come soon. Later on, the same word may well belong to something new.
        if (ms > (if (mark) FAR else NEAR)) return null
        val b = part(wish.text); val n = part(rest); if (n.size == 0 || b.size == 0 || n.size > 24) return null; val own = read(rest)
        val said = n.low.telling().ifEmpty { n.low }; val there = (0..b.size - n.size).any { b.low.subList(it, it + n.size) == n.low }
        // "Next" and "louder" are about what is playing. "My resume" would be as well, if it weren't what they had asked for.
        if (!mark && own.known && own.gap == null && own.acts.all(::steers) && !(there && n.size > 1) || !mark && n.size > 2 && !there && own.acts.any { it is Act.Tell || it is Act.Answer || it is Act.Weather || it is Act.Chance }) return null

        // The very same words. Whatever she did for them wasn't it.
        if (n.low == b.low || n.low.telling() == b.low.telling() && n.low.telling().isNotEmpty()) return if (mark || guessed(wish)) Said.Again(wish.text, true) else null

        val verb = n.low.firstOrNull { it !in glue }?.takeIf { it in verbs }; val new = own.known && own.gap == null && own.sure && own.acts.none { it is Act.Ask || it is Act.Open && it.id == null }; val before = sense(read(wish.text))
        // The whole sentence once more, with one word that was heard differently this time. "Open YouTube" after "open WhatsApp" makes sense either way, so there the words have to sound nearly the same.
        val fit = fit(n, b, if (new && before > 0f && !mark) .25f else CLOSE)
        if (n.size >= 2 && n.size * 10 >= b.size * 6 && fit.share >= .55f && (mark || fit.strange == 0)) {
            if (fit.strange == 0 && fit.alike == 0) return if (mark || guessed(wish)) Said.Again(if (n.size >= b.size) rest else wish.text, true) else null
            // "Both earphones" after "search for both irrephones": what she had right in front of it and behind it stays.
            val all = (b.raw.subList(0, if (n.low[0] in verbs) 0 else fit.from) + rest + b.raw.subList(fit.to, b.size)).joinToString(" ")
            return Said.Again(all.replaceFirstChar(Char::uppercase), false, Slips.between(wish.text, all))
        }

        // Only the part that matters. She heard that before, so it isn't the words that were wrong.
        if (there || said.all { it in b.low }) return if (mark || guessed(wish)) Said.Again(wish.text, true) else null

        // Somebody who begins with something else to do, and names nothing from before, has gone on to something else.
        // A whole new sentence that is nothing like the last one isn't a piece of it.
        if (!mark && n.size > 2 && n.size * 10 >= b.size * 6) return null
        if (!mark && new && before > 0f && (verb != null && verb !in b.low || n.size * 10 >= b.size * 6)) return null

        // A sentence with the new word in the right place makes sense, sounds alike and is something people say.
        val ways = now.map { nos.replace(lead.replace(it.trim(), ""), "").trim().trimEnd('.', '!', '?', ',') }.filter { it.isNotEmpty() }.distinctBy { Names.plain(it) }.take(4); val again = mark || guessed(wish)
        fun placed(limit: Float): Said? {
            val l = place(ways, wish, read, again, before, sense(own), sound); val (t, p) = l.firstOrNull() ?: return null; if (p <= limit) return null
            if (t.same) return Said.Again(wish.text, true)
            // Doing a second wrong thing is worse than asking. If the last sentence made no sense at all, there is little to lose.
            if (p < (if (typed) .25f else SAFE) && !mark && !failed && before > 0f) return Said.Unsure(l.filter { !it.first.same && it.second > limit / 3 }.take(3).map { it.first.text.replaceFirstChar(Char::uppercase) })
            return t.text.replaceFirstChar(Char::uppercase).let { Said.Again(it, false, Slips.between(wish.text, it)) }
        }
        // "Eight", after "remind me at seven to call papa": a number takes the place of the number.
        if (n.low.all(::count) && b.low.any(::count)) slot(rest, wish, b)?.let { t -> if (Names.plain(t) != Names.plain(wish.text) && read(t).acts.isNotEmpty()) return Said.Again(t.replaceFirstChar(Char::uppercase), false, Slips.between(wish.text, t)) }
        // "To telugu", after "translate this to hindi": the little word in front says where it belongs.
        anchored(rest, n, b, mark || typed)?.let { t -> val r = read(t); if (r.acts.isNotEmpty() && sense(r) >= before && r.acts.map { it::class } == wish.tried.lastOrNull()?.map { it::class } && r.acts.map(::key) != wish.tried.lastOrNull()?.map(::key)) return Said.Again(t.replaceFirstChar(Char::uppercase), false, Slips.between(wish.text, t)) }
        placed(if (n.size <= 3 && said.any { it.length > 2 } && knows(rest)) .15f else if (failed) .2f else if (mark || ms < 6_000 || before == 0f) .3f else .4f)?.let { return it }

        // "No, open WhatsApp": something else entirely, and the first thing was wrong.
        if (mark && new) return Said.Again(rest.replaceFirstChar(Char::uppercase), false)
        // It sounds like nothing in there. "Dad" after "call mom" still says who it is, and takes the place of what was asked for.
        if (verb == null && (mark || ms < SOON && !Brain.asking(rest)) && n.size <= 5) slot(rest, wish, b)?.let { t -> val r = read(t); if (mark || (knows(rest) || typed && own.acts.all { it is Act.Ask }) && r.known && r.sure && r.gap == null && r.acts.none { it is Act.Ask || it is Act.Open && it.id == null || it is Act.Search && !mark } && r.acts.map(::key) != wish.tried.lastOrNull()?.map(::key)) return Said.Again(t.replaceFirstChar(Char::uppercase), false) }
        // They say that it belongs to the last sentence, so it goes to the best place there is.
        return if (mark && verb != null) Said.Again(rest.replaceFirstChar(Char::uppercase), false) else if (mark || typed) placed(if (mark) .05f else .1f) else null
    }

    private class Fit(/** How much of both sentences is the same. */ val share: Float, /** Words that only sound the same. */ val alike: Int, /** Words that are nowhere in the other. */ val strange: Int, /** Where in the last sentence the new words begin and end. */ val from: Int, val to: Int)
    /** Holds two sentences side by side, word by word. */
    private fun fit(n: Part, b: Part, close: Float): Fit {
        fun w(x: String) = if (x in glue) .25f else 1f
        val best = Array(n.size + 1) { FloatArray(b.size + 1) }; val from = Array(n.size + 1) { IntArray(b.size + 1) }
        for (i in 1..n.size) for (j in 1..b.size) {
            val far = if (n.low[i - 1] == b.low[j - 1]) 0f else if (n.low[i - 1].any(Char::isDigit) || b.low[j - 1].any(Char::isDigit)) 1f else Sounds.far(n.low[i - 1], b.low[j - 1])
            val hit = if (far == 0f) 1f else if (far < close) 1f - far else -1f; var v = best[i - 1][j]; var f = 1; if (best[i][j - 1] > v) { v = best[i][j - 1]; f = 2 }
            if (hit > 0 && best[i - 1][j - 1] + hit * min(w(n.low[i - 1]), w(b.low[j - 1])) > v) { v = best[i - 1][j - 1] + hit * min(w(n.low[i - 1]), w(b.low[j - 1])); f = 3 }
            best[i][j] = v; from[i][j] = f
        }
        var i = n.size; var j = b.size; var alike = 0; val met = HashMap<Int, Int>()
        while (i > 0 && j > 0) when (from[i][j]) { 3 -> { if (n.low[i - 1] != b.low[j - 1] && n.low[i - 1] !in glue) alike++; met[i - 1] = j - 1; i--; j-- }; 1 -> i--; else -> j-- }
        val whole = max(n.low.sumOf { w(it).toDouble() }, b.low.sumOf { w(it).toDouble() }).toFloat()
        return Fit(best[n.size][b.size] / whole, alike, n.low.indices.count { it !in met && n.low[it] !in glue }, met[0] ?: 0, met[n.size - 1]?.plus(1) ?: b.size)
    }

    /**
     * What is still known of the sound: how well sentences fit what was said the last time, and how well words fit what was said just now. The more, the
     * better, and null means that it can't have been that.
     */
    class Sound(val before: (List<String>) -> List<Float?>, val now: (List<String>) -> List<Float?>)

    /** One place where the new words could belong, and what speaks for it. */
    internal class Try(val text: String, /** What the new words are taken for. */ val word: String, /** How different it sounds from what it takes the place of. */ val far: Float, /** It comes in between and takes the place of nothing. */ val into: Boolean, /** How much more or less usual the sentence becomes. */ val usual: Float,
        /** How many words more the sentence has. */ val more: Int, /** What goes was no real word. */ val odd: Boolean, /** Only little words go. */ val small: Boolean, /** Which of the ways the new words were heard. */ val nth: Int, /** It is one of the other ways the last sentence could have been heard. */ val other: Boolean,
        /** The word was in the last sentence already, and it is the new one that was heard wrong. */ val same: Boolean = false) {
        /** What she makes of it: nothing, something loose, or something certain. Asked last, because it takes the longest. */ var sense = 0f
        /** Whether this can have been said, going by the sound of the last sentence. */ var fits = false
        /** How much worse the word fits the sound of the new words than what they were heard as. */ var heard = 0f
        fun each() = floatArrayOf(far, if (into) 1f else 0f, usual, kotlin.math.abs(more).toFloat(), if (odd) 1f else 0f, if (small) 1f else 0f, nth.toFloat(), if (other) 1f else 0f, sense, if (same) 1f else 0f, if (fits) 1f else 0f, heard)
        fun worth(w: FloatArray): Float { val x = each(); var v = 0f; for (i in w.indices) v += w[i] * x[i]; return v }
    }
    /**
     * How much each of these counts. None of it is made up: it was learned from sentences that her ear had really got wrong, and from others it had got right,
     * by trying every place the word that was said again could go. See tools/ear/mend.py.
     */
    internal val LETTERS = floatArrayOf(-1.53f, -1.25f, .35f, -1.70f, -.09f, -.15f, -.46f, .86f, .90f, 2.15f)
    private val SOUND = floatArrayOf(-.99f, -.85f, .32f, -1.39f, -.09f, -.15f, -.31f, .27f, .80f, 1.88f, 2.10f, .13f)
    private val SURE = floatArrayOf(-3.93f, -1.04f, -.03f, .36f, -.40f, .17f, -.03f, -.06f, .18f, .37f, .65f, .08f, .42f, .03f, -.05f, -.50f); private const val DOUBT = -.37f
    /** How likely it is that [t] is what was meant, from 0 to 1. [before] and [own] are what the last sentence and the new words make on their own. */
    private fun sure(t: Try, before: Float, own: Float, words: Int): Float {
        val x = t.each() + floatArrayOf(t.worth(SOUND), before, own, min(4, words).toFloat()); var v = DOUBT; for (i in SURE.indices) v += SURE[i] * x[i]; return 1f / (1f + kotlin.math.exp(-v))
    }

    private fun usual(l: List<String>, from: Int = 0, to: Int = l.size): Float {
        val u = Usual.own ?: return 0f; var s = 0f
        fun w(i: Int): String = if (i < 0) Usual.BEGIN else if (i >= l.size) Usual.END else l[i]
        for (i in from.coerceAtLeast(0)..to.coerceAtMost(l.size)) s += u.gain(w(i - 2), w(i - 1), w(i))
        return s
    }
    /** Every place in the last sentence where [now] could belong. */
    internal fun tries(now: List<String>, wish: Wish, common: (String) -> Boolean = { Sense.own?.common(it) == true }): List<Try> {
        val b = part(wish.text); val all = ArrayList<Try>(); val again = HashMap<String, Try>()
        for ((k, s) in now.withIndex()) {
            val n = part(s); if (n.size == 0 || n.size > 8) continue; val said = n.low.telling().ifEmpty { n.low }; val one = n.low.joinToString("")
            for (len in 0..min(b.size, n.size + 3)) for (i in 0..b.size - len) {
                val gone = b.low.subList(i, i + len); val far = if (len == 0) 0f else Sounds.far(one, gone.joinToString(""))
                // The same word twice, and the second time it was heard wrong. A single short word is the hardest thing to hear.
                if (len > 0 && far < WIDE && gone.first() !in glue && gone.last() !in glue) { val w = b.low(i, len); if ((again[w]?.far ?: 9f) > far) again[w] = Try(wish.text, w, far, false, 0f, 0, false, false, k, false, same = true) }
                // A number takes the place of a number, and of nothing else: "eight" after "remind me at seven to call papa".
                if (far >= WIDE || n.low.all(::count) != (len > 0 && gone.all(::count)) && (n.low.any(::count) || gone.any(::count))) continue
                val new = b.low.subList(0, i) + n.low + b.low.subList(i + len, b.size); if (new == b.low) continue; val u = usual(new, i, i + n.size + 1) - usual(b.low, i, i + len + 1)
                // "Blue truth" is one word that was torn apart, and not one word too many.
                all += Try((b.raw.subList(0, i) + s + b.raw.subList(i + len, b.size)).joinToString(" "), s, far, len == 0, u, if (len > 0 && far < TORN) 0 else n.size - len, gone.any { !common(it) && it.none(Char::isDigit) }, len > 0 && gone.all { it in glue }, k, false)
            }
            // One of the other ways she could have heard it has these very words in it. What was cut short is none.
            for (o in wish.others) { val x = part(o); if (x.size == 0 || !((0..x.size - n.size).any { x.low.subList(it, it + n.size) == n.low } || said.size > 1 && said.all { it in x.low }) || x.low.any { it !in b.low && it !in n.low && !common(it) }) continue
                all += Try(o, s, .1f, false, usual(x.low) - usual(b.low), x.size - b.size, false, false, k, true) }
        }
        return all.sortedByDescending { it.worth(LETTERS) }.distinctBy { Names.plain(it.text) } + again.values.sortedBy { it.far }.take(2)
    }
    /** Listens to both once more. */
    internal fun listen(l: List<Try>, now: List<String>, sound: Sound) {
        val fit = sound.before(l.filter { !it.same }.map { it.text }); l.filter { !it.same }.forEachIndexed { i, t -> t.fits = fit[i] != null }; l.filter { it.same }.forEach { it.fits = true }
        val words = (listOf(now[0]) + l.map { it.word }).distinct(); val how = sound.now(words); val best = how.filterNotNull().maxOrNull() ?: 0f; for (t in l) t.heard = max(-15f, (how[words.indexOf(t.word)] ?: -99f) - best)
    }
    internal val COUNTS = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty thirty forty fifty sixty seventy eighty ninety hundred thousand half quarter".split(' ').toSet()
    private fun count(w: String) = w in COUNTS || w[0].isDigit()
    /** What [r] is worth as an answer to what somebody wants. */
    internal fun sense(r: Reading): Float = if (r.declined || r.acts.isEmpty() && r.gap == null || r.acts.any { it is Act.Ask || it is Act.Open && it.id == null }) 0f else if (r.gap != null || !r.sure || r.acts.any { it is Act.Search || it is Act.Play || it is Act.Tap || it is Act.Job || it is Act.Type }) .6f else 1f

    /** The sentence from before with the new words where they belong, the likeliest first, and how likely each is. [again] says whether the same words may have been meant. */
    private fun place(now: List<String>, wish: Wish, read: (String) -> Reading, again: Boolean, before: Float, own: Float, sound: Sound?): List<Pair<Try, Float>> {
        // What was typed wasn't misheard. And where the words had only one meaning, saying them again changes nothing.
        val some = tries(now, wish).let { l -> l.filter { !it.same }.take(MOST) + (if (sound == null || !again) emptyList() else l.filter { it.same }) }; if (some.isEmpty()) return emptyList()
        for (t in some) t.sense = if (t.same) before else sense(read(t.text)); val by = some.sortedByDescending { it.worth(LETTERS) }
        // The sound is only asked where the letters leave room for doubt, because that takes a moment.
        val l = if (by.size < 2 || by[0].worth(LETTERS) - by[1].worth(LETTERS) > 2f) by.take(1) else by.take(4)
        if (sound != null) listen(l, now, sound) else l.forEach { it.fits = it.far < CLOSE && !it.into }
        return l.sortedByDescending { it.worth(SOUND) }.map { it to sure(it, before, own, now[0].split(' ').size) }
    }

    private val articles = setOf("the", "a", "an", "my", "some"); private val anchors = "to at in on from by with for of".split(' ').toSet()
    /** The sentence with [new] in place of what came after the same little word: "at eight" for "at seven". If there was none, it is added: "on YouTube". */
    private fun anchored(new: String, n: Part, b: Part, add: Boolean): String? {
        if (n.size !in 2..5 || n.low[0] !in anchors || n.low[1] in glue && n.size == 2) return null; val k = b.low.lastIndexOf(n.low[0]); if (k < 1) return if (add) b.raw.joinToString(" ") + " " + new else null; if (k == b.size - 1) return null
        var end = k + 1; while (end < b.size && (end == k + 1 || b.low[end] !in anchors && b.low[end] != "and" && b.low[end] !in verbs)) end++
        return (b.raw.subList(0, k) + new + b.raw.subList(end, b.size)).joinToString(" ")
    }
    /** The sentence with [new] in place of what was asked for: the song, the app, the person, the place. */
    private fun slot(new: String, wish: Wish, b: Part): String? {
        val a = wish.tried.lastOrNull()?.lastOrNull(); val what = when (a) { is Act.Open -> a.app; is Act.Call -> a.who; is Act.Message -> a.who; is Act.Give -> a.who; is Act.Mail -> a.who; is Act.Game -> a.name; is Act.Settings -> a.page.label; is Act.Toggle -> a.what.label; is Act.Alarm, is Act.Timer, is Act.Job, is Act.Ask, is Act.Compose, is Act.Draft -> null; else -> a?.freeText }
            // "Priya Sharma" is who was meant by "Priya".
            ?.let { w -> listOf(w, w.substringBefore(' ')).map(::part).firstOrNull { p -> p.size in 1..b.size && (0..b.size - p.size).any { b.low.subList(it, it + p.size) == p.low } } }
        val n = part(new); if (n.low.all(::count)) { val k = b.low.indexOfLast(::count); if (k < 0) return null
            // "Seven fifteen" takes the place of all of "six fifteen", and "twenty" only of its last part.
            var i = k; while (i > 0 && k - i + 1 < n.size && count(b.low[i - 1])) i--; return (b.raw.subList(0, i) + new + b.raw.subList(k + 1, b.size)).joinToString(" ") }
        val i = what?.let { w -> (b.size - w.size downTo 0).firstOrNull { b.low.subList(it, it + w.size) == w.low } }
        if (i != null) {
            // "Apple maps" takes the place of "Google Maps", and not only of "Maps".
            var from: Int = i; val end = i + what.size; if (n.low.last() == b.low[end - 1]) while (from > 0 && end - from < n.size && b.low[from - 1] !in glue && b.low[from - 1] !in verbs) from--
            // "The calculator" brings its own "the".
            if (from > 0 && n.low[0] in articles && b.low[from - 1] in articles) from--
            return (b.raw.subList(0, from) + new + b.raw.subList(end, b.size)).joinToString(" ")
        }
        // What was asked for comes after the last thing to do: "open chrome and play …".
        val v = b.low.indexOfLast { it in verbs }.takeIf { it in 0 until b.size - 1 } ?: return null; return (b.raw.subList(0, v + 1) + new).joinToString(" ")
    }

    /** Whether something is done once more when it is said once more: louder, next, scroll down. */
    private fun steers(a: Act): Boolean = a is Act.Media || a is Act.Volume || a is Act.Brightness || a is Act.Scroll || a is Act.Zoom || a is Act.Press || a is Act.Mute || a is Act.Self || a is Act.TimerControl || a is Act.Stopwatch || a is Act.Alarms
    /** Whether anything about it was a guess. The torch is on or it isn't, but what somebody wants to play can be many things. */
    internal fun guessed(w: Wish): Boolean = w.tried.lastOrNull().let { l -> l == null || l.isEmpty() || l.any { a -> a is Act.Search || a is Act.Play || a is Act.Open && (a.id == null || l.size > 1) || a is Act.Ask || a is Act.Job || a is Act.Link || a is Act.Place || a is Act.Directions || a is Act.Game || a is Act.Tap || a is Act.Seek || a is Act.Share || a is Act.Compose || a is Act.Draft || a is Act.Draw || a is Act.Type || a is Act.Translate || a is Act.Copy } }

    /** Two acts with the same key are the same thing done twice. */
    fun key(a: Act): String = a::class.simpleName + ":" + Names.plain(when (a) { is Act.Job -> a.goal + " " + a.id; is Act.Open -> a.id ?: a.app; is Act.Game -> "${a.name} ${a.id}"; is Act.Search -> a.query + " " + a.site; is Act.Play -> a.query + " " + a.site; else -> Say.line(a) })

    /** So long after the last wish the same word alone is still about it, and so long a "no" is. */
    private const val NEAR = 16_000L; private const val SOON = 8_000L; private const val FAR = 90_000L
    /** From here on two words can't be mistaken for one another. With the sound at hand more is worth a try. */
    private const val CLOSE = .46f; private const val WIDE = .72f; private const val MOST = 5; private const val TORN = .25f
    /** She only does it when she is as certain as this. Otherwise she asks. */ private const val SAFE = .5f
}
