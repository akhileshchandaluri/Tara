package dev.tara.engine

import dev.tara.engine.play.SeatList

/**
 * The pages of a job, one after the other. "Go back to where we chose the theatre": nobody has to start again for that, because she still
 * knows which page it was and how far back it lies.
 */
object Trail {
    private const val LEAD = "(?:(?:please|no|wait|actually|hey|ok|okay|tara|hmm|sorry|can you|could you|let s|lets|let us) )*"
    private val stage = Regex("^$LEAD(?:go|come|take me|get|bring me|jump|step|move|return|head)(?: right)?(?: back)? (?:to|till) (?:the (?:step|page|part|place|point|screen|moment|list) )?(?:where|when) (?:we|you|i|u) (?:were |was |are |had |have )?(?:just )?(?:choos\\w*|chose|chosen|pick\\w*|select\\w*|look\\w* (?:at|for)|saw|seen|decid\\w*(?: on)?|on|at) (?:the |a |our |my )?(.{2,30}?)(?: (?:page|list|step|screen))?$")
    private val page = Regex("^$LEAD(?:go|come|take me|get|bring me|jump|step|return|head) back (?:to|till) (?:choosing |picking |selecting )?(?:the |our |my )?(.{2,30}?)(?: (?:page|list|step|screen|selection|part))?$")

    /** What was being chosen on the page somebody wants back to, or null when it is about something else. */
    fun asked(text: String): String? { val p = Names.plain(text); return (stage.find(p) ?: page.find(p))?.groupValues?.get(1)?.trim()?.takeIf { it !in setOf("home", "home screen", "it", "that", "this", "start", "sleep", "work", "previous", "last") } }

    private val hall = Regex("(?i)\\b(?:cinemas?|cineplex|theat(?:re|er)s?|multiplex|pvr|inox|talkies)\\b"); private val clock = Regex("(?i)\\b\\d{1,2}[:.]\\d{2}\\s?(?:[ap]m)?\\b"); private val price = Regex("₹\\s?\\d|(?i)\\brs\\.?\\s?\\d"); private val dayName = Regex("(?i)\\b(?:mon|tue|wed|thu|fri|sat|sun)[a-z]*\\b")
    /** "3D" is one word. */
    private fun whole(s: String) = Names.plain(s).replace(Regex("\\b(\\d) (d|dx|k)\\b"), "$1$2")
    /** How much [s] looks like the page where [what] was chosen, from 0 to 1. */
    fun fits(what: String, s: Scene): Float {
        val w = Names.plain(what); val t = s.nodes.filter { s.visible(it) }.map { s.name(it).ifBlank { it.text } }.filter { it.isNotBlank() }.distinct(); fun count(r: Regex) = t.count { r.containsMatchIn(it) }
        fun any(vararg x: String) = x.any { Regex("\\b$it(?:s|es)?\\b").containsMatchIn(w) }
        val seats = SeatList.read(s).size
        return when {
            any("theatre", "theater", "cinema", "hall", "multiplex", "venue") -> if (count(hall) >= 1 && count(clock) >= 2 && seats < 12) 1f else if (count(hall) >= 2) .8f else 0f
            any("seat") -> if (seats >= 12) 1f else 0f
            any("time", "show", "showtime", "slot", "timing") -> if (count(clock) >= 2 && seats < 12) 1f else 0f
            any("date", "day") -> if (count(dayName) >= 3) 1f else 0f
            any("restaurant", "hotel", "place") -> if (count(Regex("(?i)\\b\\d+(?:-\\d+)? ?mins?\\b")) >= 2) 1f else 0f
            any("dish", "menu", "food", "item") -> if (count(price) >= 3) 1f else 0f
            any("cart", "basket", "bag") -> if (count(Regex("(?i)\\b(?:your |my )?(?:cart|basket|bag)\\b")) >= 1) .9f else 0f
            any("film", "movie") -> if (s.front) .9f else if (count(Regex("(?i)\\b(?:movies?|films?)\\b")) >= 1) .6f else 0f
            else -> { val all = " " + t.joinToString(" ") { whole(it) } + " "; val x = whole(what).split(' ').filter { it.length > 2 || it.any(Char::isDigit) }.map { it.removeSuffix("s") }; if (x.isEmpty()) 0f else x.count { it in all }.toFloat() / x.size * .9f }
        }
    }

    /** Which of the pages before is meant: the latest one that fits, and never the one that is open. */
    fun find(what: String, pages: List<Scene>, now: Scene?): Int? = pages.indices.filter { now == null || !pages[it].same(now) }.map { it to fits(what, pages[it]) }.filter { it.second >= .55f }.maxWithOrNull(compareBy({ it.second }, { it.first }))?.first
}
