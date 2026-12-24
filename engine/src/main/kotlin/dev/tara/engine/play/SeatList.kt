package dev.tara.engine.play

import dev.tara.engine.Box
import dev.tara.engine.Names
import dev.tara.engine.Scene
import kotlin.math.abs

/** One seat as the app itself tells it to Android: "Row G, Seat 5, GRAND, Price 300.00. Available". */
data class Place(val row: String, val no: Int, val kind: String, val price: Int?, val free: Boolean, val mine: Boolean, val box: Box) {
    val name get() = "$row$no"
    /** Seats at the edge of the screen are cut off, so their middle isn't where it seems to be. */
    val key get() = "$kind/$row/$no"
}

/**
 * Seat maps that come with words. Some apps draw the whole hall as one picture, but describe every seat to people who can't
 * see it. That is exact: which row, which number, which class, what it costs and whether it is still free.
 */
object SeatList {
    private val rowed = Regex("(?i)\\brow\\s*:?\\s*([a-z]{1,3}|\\d{1,2})\\b[\\s,.:;-]{0,4}(?:seat|column|col|number|no)\\b\\s*(?:no\\.?|number)?\\s*:?\\s*[a-z]{0,2}(\\d{1,3})\\b")
    private val plain = Regex("(?i)\\bseat\\s*(?:no\\.?|number)?\\s*:?\\s*([a-z]{0,2})\\s?-?\\s?(\\d{1,3})\\b")
    private val taken = Regex("(?i)\\b(?:booked|sold(?: out)?|occupied|unavailable|not available|reserved|blocked|taken|filled)\\b")
    private val chosen = Regex("(?i)(?<!not )(?<!un)\\b(?:selected|chosen)\\b")
    private val cost = Regex("(?i)(?:price|cost|rs\\.?|₹|inr)\\s*:?\\s*₹?\\s*([\\d,]+)")
    private val state = Regex("(?i)^(?:available|vacant|free|open|booked|sold.*|occupied|unavailable|selected|not selected|unselected|reserved|blocked|taken|bestseller|button|double tap.*|\\W*)$")

    fun read(words: String, box: Box, selected: Boolean = false): Place? {
        val a = rowed.find(words); val b = if (a == null) plain.find(words) else null
        val row = (a?.groupValues?.get(1) ?: b?.groupValues?.get(1) ?: return null).uppercase(); val no = (a ?: b)!!.groupValues[2].toInt()
        // What is neither the seat nor its price nor its state is the class it belongs to.
        val kind = words.replace((a ?: b)!!.value, "").replace(cost, "").split(',', '.', ';', '|', '\n').map { it.trim(' ', '-', ':') }.firstOrNull { p -> p.length in 2..24 && p.any(Char::isLetter) && !state.matches(p) }.orEmpty()
        val mine = selected || chosen.containsMatchIn(words)
        return Place(row, no, kind, cost.find(words)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull(), !mine && !taken.containsMatchIn(words), mine, box)
    }

    /** Every seat the page has words for. Empty when it isn't a seat map. */
    fun read(s: Scene): List<Place> = s.nodes.filter { s.visible(it) && (it.hint.isNotBlank() || it.text.isNotBlank()) && !it.editable }.mapNotNull { n -> read(n.hint.ifBlank { n.text }, n.box, n.selected || n.checked) }.distinctBy { it.key }.takeIf { it.size >= 6 }.orEmpty()

    private fun whole(all: List<Place>): Int = all.map { it.box.width }.sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] }

    /** How far the map has moved from [a] to [b], or null when nothing on it can be recognised. */
    fun shift(a: List<Place>, b: List<Place>): Pair<Int, Int>? {
        val w = whole(a); val at = a.filter { it.box.width >= w }.associateBy { it.key }
        val both = b.filter { it.box.width >= w }.mapNotNull { n -> at[n.key]?.let { o -> o.box.left - n.box.left to o.box.top - n.box.top } }.ifEmpty { return null }
        return both.map { it.first }.sorted()[both.size / 2] to both.map { it.second }.sorted()[both.size / 2]
    }

    /** Adds what came into view in [b] to [a], in the places it has on [a]. */
    fun join(a: List<Place>, b: List<Place>): List<Place> {
        val (dx, dy) = shift(a, b) ?: return a; val w = whole(a); val had = a.filter { it.box.width >= w }.associateBy { it.key }
        return had.values + b.filter { it.key !in had }.map { it.copy(box = Box(it.box.left + dx, it.box.top + dy, it.box.right + dx, it.box.bottom + dy)) }
    }

    /** What is free, in one line for the model: "GRAND ₹300: G 1-8 12-16, F 1-12". */
    fun tell(all: List<Place>): String = all.groupBy { it.kind to it.price }.entries.joinToString("; ") { (k, seats) ->
        listOfNotNull(k.first.ifBlank { null }, k.second?.let { "₹$it" }).joinToString(" ").ifBlank { "seats" } + " free: " + (seats.groupBy { it.row }.entries.mapNotNull { (r, s) -> runs(s.filter { it.free }.map { it.no }.sorted()).ifBlank { null }?.let { "$r $it" } }.joinToString(", ").ifBlank { "none" })
    } + (all.filter { it.mine }.ifEmpty { null }?.let { m -> "; chosen now: " + m.joinToString(", ") { it.name } } ?: "; none chosen yet")

    private fun runs(n: List<Int>): String { val out = ArrayList<IntArray>(); for (x in n) { val l = out.lastOrNull(); if (l != null && x == l[1] + 1) l[1] = x else out += intArrayOf(x, x) }; return out.joinToString(" ") { if (it[0] == it[1]) "${it[0]}" else "${it[0]}-${it[1]}" } }

    /**
     * [n] free seats, as near as possible to what was asked for: a class, a row, exact seats, or a part of the hall. Side by
     * side if it can be. If no row has that many in one piece, two groups that sit beside or right behind each other.
     */
    fun pick(all: List<Place>, n: Int, where: String): List<Place> {
        if (all.isEmpty() || n < 1) return emptyList()
        named(all, where)?.let { return it }
        ranked(all, n, where).minByOrNull { it.score }?.let { return it.seats }
        if (n < 3) return emptyList()
        // Many halls fill up by themselves, from the seat that is touched to the right. So the group that is touched first ends where the free seats end.
        val free = all.filter { it.free }.groupBy { it.row }; fun ends(r: Run) = r.seats.last().let { l -> free[l.row].orEmpty().none { it.box.left > l.box.left && it.box.left - l.box.left < whole(all) * 1.9 } }
        val half = (n + 1) / 2; val a = ranked(all, half, where).sortedBy { it.score }.take(90); val b = if (n - half == half) a else ranked(all, n - half, where).sortedBy { it.score }.take(140); val size = whole(all).coerceAtLeast(1)
        var best: List<Place> = emptyList(); var least = Float.MAX_VALUE
        for (x in a) for (y in b) {
            val rows = abs(x.line - y.line); if (rows > 2 || x.seats.any { it in y.seats }) continue
            val gap = if (rows == 0) (maxOf(x.seats[0].box.left, y.seats[0].box.left) - minOf(x.seats.last().box.right, y.seats.last().box.right)) / size.toFloat() else abs(x.x - y.x) / size * .7f + rows * .8f
            val score = x.score + y.score + gap * .12f + (if (ends(x) || ends(y)) 0f else .1f); if (score < least) { least = score; best = if (ends(x) || !ends(y)) x.seats + y.seats else y.seats + x.seats }
        }
        return best
    }

    /** What is chosen already, and the best places for everybody else, as near to it as possible. */
    fun near(all: List<Place>, mine: List<Place>, n: Int, where: String): List<Place> {
        val left = n - mine.size; if (left <= 0 || mine.isEmpty()) return mine
        val had = mine.map { it.key }.toSet(); val size = whole(all).coerceAtLeast(1); val rows = all.groupBy { it.row }.entries.sortedBy { it.value[0].box.top }.map { it.key }
        for (k in left downTo 1) ranked(all, k, where).filter { r -> r.seats.none { it.key in had } }.minByOrNull { r ->
            mine.minOf { m -> val apart = abs(rows.indexOf(m.row) - rows.indexOf(r.seats[0].row)); if (apart == 0) r.seats.minOf { abs(it.box.left - m.box.left) } / size.toFloat() else abs(r.x - m.box.x) / size * .7f + apart * .8f }
        }?.let { return near(all, mine + it.seats, n, where) }
        return mine
    }

    /** Whether they all sit in one row, each right beside the next. */
    fun together(some: List<Place>): Boolean { val w = whole(some); return some.map { it.row }.distinct().size <= 1 && some.sortedBy { it.box.left }.zipWithNext().all { (a, b) -> b.box.left - a.box.left < w * 1.9 } }

    /** Seats that were asked for by their names. */
    private fun named(all: List<Place>, where: String): List<Place>? {
        val named = Regex(" ([a-z]{1,2}) ?(\\d{1,3})(?= )").findAll(" " + Names.plain(where) + " ").mapNotNull { m -> all.firstOrNull { it.row.equals(m.groupValues[1], true) && it.no == m.groupValues[2].toInt() } }.toList().ifEmpty { return null }
        return if (named.all { it.free || it.mine }) named else emptyList()
    }

    private class Run(val score: Float, val line: Int, val x: Float, val seats: List<Place>)

    /** Every run of [n] free seats, and how far it is from what was asked for. */
    private fun ranked(all: List<Place>, n: Int, where: String): List<Run> {
        val w = " " + Names.plain(where) + " "; fun says(vararg k: String) = k.any { " $it " in w }
        val kinds = all.map { it.kind }.distinct().filter { it.isNotBlank() }; val prices = all.mapNotNull { it.price }.distinct()
        val kind = kinds.filter { k -> Names.plain(k).let { p -> " $p " in w || p.split(' ').any { x -> x.length > 3 && " $x " in w } } }
        val price = when { says("cheap", "cheapest", "lowest price", "sasta", "sabse sasta") -> prices.minOrNull(); says("expensive", "most expensive", "best class", "premium", "costliest") && kind.isEmpty() -> prices.maxOrNull(); else -> null }
        val row = Regex(" row ([a-z]{1,2}|\\d{1,2}) ").find(w)?.groupValues?.get(1)?.takeIf { r -> all.any { it.row.equals(r, true) } }
        val some = all.filter { (kind.isEmpty() || it.kind in kind) && (price == null || it.price == price) && (row == null || it.row.equals(row, true)) }.ifEmpty { return emptyList() }
        val left = all.minOf { it.box.left }; val right = all.maxOf { it.box.right }; val size = whole(all)
        val lines = some.groupBy { it.row }.entries.sortedBy { it.value[0].box.top }; val last = (lines.size - 1).coerceAtLeast(1)
        // The hall is drawn with the screen where row A is, and that is nearly always at the bottom.
        val below = lines.size < 2 || lines.first().key.let { a -> lines.last().key.let { b -> if (a.length == b.length) a > b else a.length > b.length } }
        val depth = if (says("back", "last row", "last rows", "rear", "peeche", "top row", "behind")) 0f else if (says("front", "first row", "near the screen", "close to the screen", "aage")) 1f else if (says("middle", "center", "centre", "beech", "mid")) .5f else .33f
        val side = if (says("left", "baaye")) .12f else if (says("right", "daaye")) .88f else if (says("corner", "aisle", "side", "end", "kone")) -1f else .5f
        return lines.withIndex().flatMap { (i, l) -> l.value.sortedBy { it.box.left }.windowed(n).filter { g -> g.all { it.free } && g.zipWithNext().all { (a, b) -> b.box.left - a.box.left < size * 1.9 } }.map { i to it } }.map { (i, g) ->
            val x = g.sumOf { it.box.x } / g.size.toFloat(); val width = (right - left).coerceAtLeast(1)
            val dx = (if (side < 0) minOf(abs(x - left), abs(right - x)) else abs(x - (left + width * side))) / width; val at = i / last.toFloat(); val dy = abs(at - (if (below) depth else 1 - depth))
            Run(dx * dx * 2.2f + dy * dy * .8f, i, x, g)
        }
    }
}
