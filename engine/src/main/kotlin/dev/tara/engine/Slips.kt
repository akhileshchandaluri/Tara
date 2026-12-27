package dev.tara.engine

import kotlinx.serialization.Serializable

/** Words she knows from her owner's part of the world, whether or not they stand on the screen. */
object Places {
    /** For India, some six hundred names of places, dishes, apps, films and people. */
    val known: List<String> by lazy { if (!Say.indian) emptyList() else Places::class.java.getResourceAsStream("/india.txt")!!.bufferedReader().readLines().filter { it.isNotBlank() && it[0] != '#' }.flatMap { it.split('|') }.map { it.trim() }.distinct() }
}

/** Something she once heard wrong, and what was meant. [after] is the word in front of it, if what she heard is an ordinary word: then it only counts there. */
@Serializable data class Slip(val heard: String, val meant: String, val times: Int = 1, val at: Long = 0, val after: String? = null)

/**
 * She gets used to a voice. When somebody corrects her, or says a sentence again and this time it works, the word she got
 * wrong is kept with the one that was meant. All of it stays on the phone.
 */
object Slips {
    /** Puts right what she has got wrong before. */
    fun mend(text: String, all: List<Slip>): String {
        val slips = all.filter { !counted(it.heard) && !counted(it.meant) && (it.after == null || it.times >= 2) }; if (slips.isEmpty()) return text
        val t = Words.split(text).filter { it.low.any(Char::isLetterOrDigit) }; val low = t.map { Names.plain(it.low) }; val by = slips.groupBy { Names.plain(it.heard) }; val most = by.keys.maxOf { it.count { c -> c == ' ' } + 1 }
        val out = StringBuilder(); var from = 0; var i = 0
        while (i < t.size) {
            val hit = (minOf(most, t.size - i) downTo 1).firstNotNullOfOrNull { n -> by[low.subList(i, i + n).joinToString(" ")]?.filter { it.after == null || it.after == low.getOrNull(i - 1).orEmpty() }?.maxByOrNull { it.times * 1000L + it.at / 1_000_000_000 }?.let { n to it } }
            if (hit != null) { out.append(text, from, t[i].start).append(hit.second.meant); from = t[i + hit.first - 1].end; i += hit.first } else i++
        }
        return out.append(text, from, text.length).toString()
    }

    private class Part(val low: List<String>, val raw: List<String>)
    private fun part(s: String) = Words.split(s).filter { it.low.any(Char::isLetterOrDigit) }.let { t -> Part(t.map { Names.plain(it.low) }, t.map { it.raw }) }

    /** What is different between two tries at the same sentence, if the one can have been heard for the other. */
    fun between(first: String, second: String, common: (String) -> Boolean = { Sense.own?.common(it) == true }): Slip? {
        val a = part(first); val b = part(second); if (a.low == b.low || a.low.isEmpty() || b.low.isEmpty()) return null
        var i = 0; while (i < a.low.size && i < b.low.size && a.low[i] == b.low[i]) i++
        var j = 0; while (j < a.low.size - i && j < b.low.size - i && a.low[a.low.size - 1 - j] == b.low[b.low.size - 1 - j]) j++
        val x = a.low.subList(i, a.low.size - j); val y = b.low.subList(i, b.low.size - j); if (x.isEmpty() || y.isEmpty() || x.size > 4 || y.size > 4) return null
        // Somebody who says "open the camera" after "open the gallery" has changed their mind.
        if (!alike(x.joinToString(""), y.joinToString(""))) return null
        // Nobody who says fifteen always means fifty.
        if (x.any(::counted) || y.any(::counted)) return null
        // "Jazz" and "chess" are both words. Learning that one is always the other would only do harm, so it takes more than once, and only counts in the same place.
        return Slip(x.joinToString(" "), b.raw.subList(i, b.raw.size - j).joinToString(" "), after = if (x.size == 1 && common(x[0])) a.low.getOrNull(i - 1).orEmpty() else null)
    }
    private fun counted(s: String) = Names.plain(s).split(' ').any { it in Mend.COUNTS || it.firstOrNull()?.isDigit() == true }

    /** Whether [a] could be [b], heard badly. */
    fun alike(a: String, b: String): Boolean {
        if (a == b) return true; val x = Likely.bones(a); val y = Likely.bones(b); val s = Names.sound(a); val t = Names.sound(b); val most = maxOf(s.length, t.length); val far = Names.distance(s, t, 8)
        return x == y && x.length >= 2 && far * 100 <= most * 60 || most >= 4 && far * 100 <= most * 36 || x.length >= 4 && y.length >= 4 && Names.distance(x, y, 2) <= 1 && far * 100 <= most * 50
    }

    private val again = Regex("(?i)^(?:(?:no|nope|nah|wrong|not that|sorry|hey|tara|wait)[\\s,.!]+)*(?:i (?:said|meant|mean|was saying|am saying)|i'm saying|i asked for|it's|it is|that's)[\\s,]+(.+?)[.!]?$")
    private val not = Regex("(?i)^(?:(?:no|nope|wrong|sorry|tara)[\\s,.!]+)*not (.+?)[\\s,]+(?:but |i (?:said|meant|mean) |it's )?(\\S.*?)[.!]?$")
    private val both = Regex("(?i)^(.+?)[\\s,]+not (.+)$")

    private val meantIt = Regex("(?i)^(?:(?:no|nope|nah|wrong|not that(?: one)?|sorry)[\\s,.]+)*(?:i|we) (?:meant?|was talking about|want(?:ed)?)(?: to say)? (.+?)[.!]?$")
    /**
     * "No, I meant the college portal": she heard it well and took it for something else. Returns the sentence as it was meant: a whole
     * wish if they said one, and otherwise the old one with the new thing in it.
     */
    fun meant(text: String, before: String, whole: (String) -> Boolean): String? {
        val m = meantIt.find(text.trim()) ?: return null; if (!Regex("(?i)^(?:no|nope|nah|wrong|not|sorry|i meant?|we meant?)\\b").containsMatchIn(text.trim())) return null
        val x = m.groupValues[1].trim().ifEmpty { return null }; if (whole(x)) return x.replaceFirstChar(Char::uppercase)
        val b = Words.split(before).filter { it.low.any(Char::isLetterOrDigit) }; val verb = b.indexOfFirst { it.low in DOES }.takeIf { it >= 0 } ?: return null
        return (before.substring(0, b[verb].end) + " " + x).trim().replaceFirstChar(Char::uppercase)
    }
    private val DOES = "open launch start go show check play call text message search find order book buy get turn set switch read send take navigate close".split(' ').toSet()

    /** "No, I said Bhavana": the sentence before, the way it was meant. Null when [text] is no correction, or fits nowhere. */
    fun told(text: String, before: String, /** The names in the sentence before, which are what is most easily misheard. */ names: List<String> = emptyList()): String? {
        val m = again.find(text.trim()); val n = if (m == null) not.find(text.trim()) else null
        var meant = m?.groupValues?.get(1) ?: n?.groupValues?.get(2) ?: return null; both.find(meant)?.let { meant = it.groupValues[1] }
        val b = part(before); val y = part(meant); if (y.low.isEmpty() || b.low.isEmpty() || y.low.size > 14) return null
        // The whole request once more.
        val firm = Regex("(?i)^(?:no|nope|nah|wrong|not)\\b").containsMatchIn(text.trim())
        if (y.low.size >= 2 && y.low[0] == b.low[0] || firm && y.low.size >= b.low.size && b.low.size > 1) return meant.replaceFirstChar(Char::uppercase)
        val want = y.low.joinToString(""); var best: Triple<Int, Int, Int>? = null
        for (k in 1..minOf(4, b.low.size)) for (i in 0..b.low.size - k) { val said = b.low.subList(i, i + k).joinToString(""); if (!alike(said, want)) continue; val far = Names.distance(Names.sound(said), Names.sound(want), 12); if (best == null || far < best.third) best = Triple(i, k, far) }
        // Nothing sounds like it, but "not X" said which word it was.
        if (best == null && n != null) { val x = part(n.groupValues[1]).low; val i = (0..b.low.size - x.size).firstOrNull { b.low.subList(it, it + x.size) == x }; if (i != null) best = Triple(i, x.size, 0) }
        // "No, I said Rohit" is plain enough, however different it sounds from what she heard.
        if (best == null && firm && y.low.size <= 4) names.ifEmpty { if (b.low.size in 2..3) listOf(b.low.last()) else emptyList() }.map { part(it).low }.filter { it.isNotEmpty() }.minByOrNull { Names.distance(Names.sound(it.joinToString("")), Names.sound(want), 30) }?.let { x -> (0..b.low.size - x.size).firstOrNull { b.low.subList(it, it + x.size) == x }?.let { best = Triple(it, x.size, 0) } }
        val (i, k) = best ?: return null
        return (b.raw.subList(0, i) + meant + b.raw.subList(i + k, b.raw.size)).joinToString(" ")
    }
}
