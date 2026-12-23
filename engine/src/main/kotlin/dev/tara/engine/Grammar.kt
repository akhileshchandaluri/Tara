package dev.tara.engine

import java.time.LocalDateTime

internal sealed interface Part
internal class Lit(val words: Set<String>) : Part
internal class Group(val options: List<List<Part>>, val optional: Boolean) : Part
internal class Slot(val name: String, val kind: String) : Part

/** What a rule makes of a match: something to do, or one question to ask first. */
internal sealed interface Out
internal class Do(val acts: List<Act>, val weight: Int = 0) : Out
internal class Need(val gap: Gap) : Out

/** Text a rule caught, already turned into values. */
internal class Caught(val source: String, val tokens: List<Token>, val lexicon: Lexicon, val now: LocalDateTime, private val slots: Map<String, Any?>) {
    operator fun contains(name: String) = slots[name] != null
    /** Every word that was matched, as it was typed. */
    val whole: String get() = Words.slice(source, tokens, 0, tokens.size)
    fun text(name: String): String? = (slots[name] as? String)?.takeIf { it.isNotBlank() }
    fun long(name: String): Long? = slots[name] as? Long
    fun num(name: String): Double? = slots[name] as? Double
    @Suppress("UNCHECKED_CAST") fun <T> get(name: String): T? = slots[name] as? T
}

internal class Rule(val weight: Int, val parts: List<Part>, val build: (Caught) -> Out?) {
    /** Sets of words of which at least one must be present. Skips almost every rule without running it. */
    val anchors: List<Set<String>> = anchors(parts)

    private fun anchors(p: List<Part>): List<Set<String>> = p.flatMap { x ->
        when (x) {
            is Lit -> listOf(x.words)
            is Slot -> emptyList()
            is Group -> if (x.optional) emptyList() else {
                val each = x.options.map { anchors(it) }
                if (each.any { it.isEmpty() }) emptyList() else listOf(each.flatMap { it.minBy { s -> s.size } }.toSet())
            }
        }
    }
}

/**
 * A small pattern language. Words match themselves, (a|b) is a choice, [a|b] is optional and {name:kind} catches a value.
 * An @name stands for a shared set of words.
 */
internal class Patterns(private val sets: Map<String, String>) {
    fun compile(pattern: String): List<Part> {
        val s = Regex("""@(\w+)""").replace(pattern) { "(" + (sets[it.groupValues[1]] ?: error("No word set ${it.value}")) + ")" }
        val marks = Regex("""[()\[\]|]|\{\w+:\w+\}|[^\s()\[\]|{}]+""").findAll(s).map { it.value }.toList()
        var i = 0
        fun options(close: String?): List<List<Part>> {
            val all = ArrayList<List<Part>>()
            var now = ArrayList<Part>()
            while (i < marks.size) {
                val m = marks[i++]
                when {
                    m == close -> { all += now; return all }
                    m == "|" -> { all += now; now = ArrayList() }
                    m == "(" -> now += simple(options(")"), false)
                    m == "[" -> now += simple(options("]"), true)
                    m[0] == '{' -> { val (n, k) = m.trim('{', '}').split(':'); now += Slot(n, k) }
                    else -> now += Lit(setOf(m))
                }
            }
            require(close == null) { "Unclosed group in $pattern" }
            all += now
            return all
        }
        return options(null).single()
    }

    private fun simple(options: List<List<Part>>, optional: Boolean): Part {
        if (!optional && options.all { it.size == 1 && it[0] is Lit }) return Lit(options.flatMap { (it[0] as Lit).words }.toSet())
        return Group(options, optional)
    }
}

/** Runs rules over one request and keeps the best reading. */
internal class Matcher(private val source: String, private val t: List<Token>, private val lexicon: Lexicon, private val now: LocalDateTime) {
    private class State(val slots: Map<String, Any?>, val cost: Int, val hits: Int)

    class Found(val out: Out, val score: Int)

    private val present = t.mapTo(HashSet()) { it.low }

    fun best(rules: List<Rule>): Found? {
        var best: Found? = null
        for (r in rules) {
            if (r.anchors.any { a -> if (a.size <= present.size) a.none { it in present } else present.none { it in a } }) continue
            walk(r.parts, 0, 0, State(emptyMap(), 0, 0)) { end, s ->
                var i = end
                var cost = s.cost
                while (i < t.size) { if (t[i].low !in Words.soft) return@walk; cost++; i++ }
                val score = r.weight * 10 + s.hits * 3 - cost * 2
                if (best == null || score + MAX_WEIGHT > best!!.score) {
                    val out = r.build(Caught(source, t, lexicon, now, s.slots)) ?: return@walk
                    val real = score + if (out is Do) out.weight else 0
                    if (best == null || real > best!!.score) best = Found(out, real)
                }
            }
        }
        return best
    }

    private fun walk(parts: List<Part>, p: Int, i: Int, s: State, done: (Int, State) -> Unit) {
        if (p == parts.size) return done(i, s)
        when (val part = parts[p]) {
            is Lit -> {
                if (i >= t.size) return
                if (t[i].low in part.words) return walk(parts, p + 1, i + 1, State(s.slots, s.cost, s.hits + 1), done)
                if (t[i].low in Words.soft && s.cost < MAX_SKIP) walk(parts, p, i + 1, State(s.slots, s.cost + 1, s.hits), done)
            }
            is Group -> {
                for (o in part.options) walk(o, 0, i, s) { end, inner -> walk(parts, p + 1, end, inner, done) }
                if (part.optional) walk(parts, p + 1, i, s, done)
            }
            is Slot -> slot(parts, p, part, i, s, done)
        }
    }

    private fun slot(parts: List<Part>, p: Int, slot: Slot, i: Int, s: State, done: (Int, State) -> Unit) {
        if (i >= t.size) return
        fun take(value: Any?, end: Int, bonus: Int) =
            walk(parts, p + 1, end, State(s.slots + (slot.name to value), s.cost, s.hits + bonus), done)

        var found = false
        when (slot.kind) {
            "dur" -> Times.duration(t, i)?.let { found = true; take(it.value, it.end, 2) }
            "durb" -> Times.duration(t, i, bare = true)?.let { found = true; take(it.value, it.end, 2) }
            "when" -> Times.moment(t, i, now)?.let { found = true; take(it.value, it.end, it.end - i) }
            "wake" -> Times.moment(t, i, now, Purpose.WAKE)?.let { found = true; take(it.value, it.end, it.end - i) }
            "num" -> (Numbers.hindiFraction(t, i) ?: Numbers.read(t, i))?.let { found = true; take(it.value, it.end, 2) }
            "word" -> if (t[i].low.any(Char::isLetterOrDigit)) { found = true; take(Words.slice(source, t, i, i + 1), i + 1, 0) }
            "text" -> {
                val last = p == parts.size - 1
                if (last) { Words.slice(source, t, i, t.size).takeIf { it.isNotEmpty() }?.let { take(it, t.size, 0) } }
                else for (end in i + 1..t.size) Words.slice(source, t, i, end).takeIf { it.isNotEmpty() }?.let { take(it, end, 0) }
                return
            }
            // A few words, for names of lists, labels and people the phone does not know
            "name" -> {
                for (end in i + 1..minOf(t.size, i + 5)) Words.slice(source, t, i, end).takeIf { it.isNotEmpty() }?.let { take(it, end, 0) }
                return
            }
            "who" -> { who(i).forEach { found = true; take(it.value.first, it.end, it.value.second) } }
            "app" -> { app(i).forEach { found = true; take(it.value.first, it.end, it.value.second) } }
            "site" -> site(i)?.let { found = true; take(it.value, it.end, 2) }
            "page" -> Reader.page(t, i)?.let { found = true; take(it.value, it.end, 2) }
            "radio" -> Reader.radio(t, i)?.let { found = true; take(it.value, it.end, 2) }
            "lang" -> t[i].low.takeIf { it in Reader.languages }?.let { found = true; take(Reader.languages.getValue(it), i + 1, 2) }
            else -> error("Unknown slot kind ${slot.kind}")
        }
        if (!found && t[i].low in Words.soft && s.cost < MAX_SKIP) slot(parts, p, slot, i + 1, State(s.slots, s.cost + 1, s.hits), done)
    }

    private fun site(i: Int): Hit<Site>? = if (t[i].low == "x" && i == t.size - 1 && i > 1 && t[i - 1].low == "on") Hit(Site.X, i + 1) else Site.byName.firstOrNull { (words, _) ->
        words.indices.all { t.getOrNull(i + it)?.low == words[it] }
    }?.let { Hit(it.second, i + it.first.size) }

    /** People the phone knows first, then a number, then whatever short name was said. */
    private fun who(i: Int): List<Hit<Pair<String, Int>>> {
        val out = ArrayList<Hit<Pair<String, Int>>>()
        val number = StringBuilder()
        var j = i
        while (j < t.size && (t[j].isNumber || (t[j].low == "+" && j == i) || (t[j].low == "-" && j > i))) {
            if (t[j].low != "-") number.append(t[j].low.filter { it.isDigit() || it == '+' }); j++
        }
        if (number.count(Char::isDigit) in 3..15) return listOf(Hit(number.toString() to 4, j))
        if (t[i].low in NOT_A_NAME) return out
        for (end in i + 1..minOf(t.size, i + 4)) {
            if (t[end - 1].isNumber || t[end - 1].low in ENDS_A_NAME) break
            if (t[end - 1].low in Words.soft && t[end - 1].low !in setOf("ji", "bhai", "bro", "tara")) { if (end - 1 > i) break else continue }
            val said = Words.slice(source, t, i, end)
            if (said.isEmpty()) continue
            val hit = lexicon.peopleFinder.rank(said).firstOrNull()
            if (hit != null) out += Hit(hit.item.name.takeIf { lexicon.peopleFinder.only(said) != null }.orEmpty().ifEmpty { said } to 3 + (hit.score * 4).toInt() + end - i, end)
            else out += Hit(said to if (end - i == 1) 0 else -1, end)
        }
        return out
    }

    private fun app(i: Int): List<Hit<Pair<AppName, Int>>> {
        val out = ArrayList<Hit<Pair<AppName, Int>>>()
        for (end in minOf(t.size, i + 5) downTo i + 1) {
            val said = Words.slice(source, t, i, end)
            if (said.isEmpty()) continue
            val hit = lexicon.appFinder.rank(said).firstOrNull() ?: continue
            out += Hit(hit.item to (hit.score * 5).toInt() + (end - i), end)
        }
        return out
    }

    companion object {
        private const val MAX_SKIP = 7
        /** The most a rule can add by itself, for a person the phone knows. */
        private const val MAX_WEIGHT = 40
        private val ENDS_A_NAME = setOf("at", "on", "in", "about", "that", "saying", "tomorrow", "tonight", "today", "and", "then", ",", ":", "every", "when", "if", "after", "before", "by")
        private val NOT_A_NAME = setOf("me", "you", "it", "this", "that", "him", "her", "them", "us", "a", "an", "the", "my", "of", "to", "for", "off", "on")
    }
}
