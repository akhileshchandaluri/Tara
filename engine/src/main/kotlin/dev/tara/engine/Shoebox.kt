package dev.tara.engine

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.ln
import kotlinx.serialization.Serializable

/** A screenshot that has been read: what stands on it, and when it was taken. It is kept on the phone and nowhere else. */
@Serializable
data class Snapped(val id: Long, val at: Long, val text: String)

/** "Find the screenshot with my registration number": hundreds of pictures, and the one that is meant is known by its words. */
object Shoebox {
    class Asked(val words: List<String>, val from: LocalDate?, val to: LocalDate?, /** Which of the hits, counted from 1. */ val nth: Int)

    private const val LEAD = "(?:(?:please|can you|could you|will you|hey|ok|okay|tara|now) )*"
    private val shots = Regex("^$LEAD(?:find|show|open|get|search|pull up|look for|bring up|fetch|where (?:is|s|are)|wheres|which is)\\b(.{0,44}?)\\bscreen ?shots?\\b(.*)$")
    private val photos = Regex("^$LEAD(?:find|show|open|get|search|pull up|look for|bring up|fetch|where (?:is|s|are)|wheres)\\b.{0,24}?\\b(?:photo|picture|image|pic)s?\\b.{0,12}?\\b(?:that says|which says|with the (?:words?|text)|containing the (?:words?|text)|where it says|that has the (?:words?|text))\\b(.*)$")
    private val nth = Regex("\\b(?:number|no) (\\d{1,2})\\b"); private val firsts = listOf("first", "second", "third", "fourth", "fifth")
    private val padding = ("of with about containing contains contain that this has have had having says said say shows show showing shown which where i we took take taken made saved save my me the a an it its is was were in on from for at to and or wanted want buy bought looking looked at see saw seen last latest newest recent new old one some any all " +
        "please tara where when what whole stuff thing things please ago phone screen screenshot screenshots number one of").split(' ').toSet() - setOf("number", "phone")
    private val months = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")

    fun asked(text: String, now: LocalDateTime): Asked? {
        val p = Names.plain(text); var rest = shots.find(p)?.let { (it.groupValues[1] + " " + it.groupValues[2]).trim() } ?: photos.find(p)?.groupValues?.get(1)?.trim() ?: return null; val today = now.toLocalDate(); var from: LocalDate? = null; var to: LocalDate? = null
        var n = 1; nth.find(rest)?.let { n = it.groupValues[1].toInt().coerceIn(1, 20); rest = rest.replace(it.value, " ") }
        fun cut(r: String, a: LocalDate, b: LocalDate) { val m = Regex("\\b(?:from |in |taken |of |i took )*$r\\b").find(rest) ?: return; if (from == null) { from = a; to = b; rest = rest.replace(m.value, " ") } }
        cut("today", today, today); cut("yesterday", today.minusDays(1), today.minusDays(1)); cut("this week", today.minusDays(7), today); cut("last week", today.minusDays(14), today.minusDays(4)); cut("this month", today.withDayOfMonth(1), today)
        cut("last month", today.minusMonths(1).withDayOfMonth(1), today.withDayOfMonth(1).plusDays(6)); cut("(?:a )?few (?:days|weeks) ago", today.minusDays(40), today.minusDays(2)); cut("last year", LocalDate.of(today.year - 1, 1, 1), LocalDate.of(today.year - 1, 12, 31))
        for ((i, m) in months.withIndex()) if (from == null && Regex("\\b(?:in|from|of) $m\\b").containsMatchIn(rest)) { val a = LocalDate.of(if (i + 1 > today.monthValue) today.year - 1 else today.year, i + 1, 1); cut(m, a, a.plusMonths(1).minusDays(1)) }
        val words = rest.split(' ').filter { it.isNotEmpty() && it !in padding && it !in firsts }.distinct().take(8); if (words.isEmpty() && from == null) return null
        return Asked(words, from, to, n)
    }

    /** What people call a thing, and what stands on a picture of it. */
    private val kin = """
        registration regn reg usn enrollment enrolment roll|password passcode pwd passphrase key|wifi ssid router network|laptop notebook macbook thinkpad ideapad vivobook zenbook pavilion inspiron aspire ryzen intel ssd rtx processor windows|phone mobile smartphone iphone galaxy redmi oneplus realme pixel vivo oppo motorola nothing
        ticket pnr booking boarding seat seats confirmed|address street road lane pincode landmark layout nagar|recipe ingredients tbsp tsp cup onion oven bake boil simmer|marks result results cgpa sgpa grade score percentage|exam exams timetable semester hall|headphones headphone earbuds earphones airpods headset buds
        shoes shoe sneakers sneaker running nike adidas puma|shirt tshirt hoodie jacket dress kurta jeans|order tracking delivered shipped awb courier dispatched|flight airport departure arrival gate indigo airlines|train railway irctc coach berth platform|bus depot boarding|job internship hiring vacancy apply salary ctc stipend
        error exception failed traceback crash|medicine tablet dose doctor prescription mg|meeting zoom meet webinar|map directions route km|email mail inbox subject|hotel room checkin checkout nights|bill invoice due payable total|event concert show venue|book author pages isbn|movie film imdb trailer|contact number mobile call
    """.trim().split('|', '\n').map { it.trim().split(' ').toSet() }.filter { it.size > 1 }

    private fun words(t: String) = Names.plain(t).split(' ').filter { it.isNotEmpty() }
    private fun stem(w: String) = if (w.length > 4) w.removeSuffix("s") else w

    /** The likeliest first. What stands on many of them says little about which one is meant. */
    fun rank(q: Asked, all: List<Snapped>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<Snapped, Float>> {
        val some = all.filter { s -> val d = Instant.ofEpochMilli(s.at).atZone(zone).toLocalDate(); (q.from == null || !d.isBefore(q.from)) && (q.to == null || !d.isAfter(q.to)) }
        if (q.words.isEmpty()) return some.sortedByDescending { it.at }.map { it to 1f }
        val sets = some.map { s -> words(s.text).map(::stem).toSet() }; val run = some.map { Names.plain(it.text).replace(" ", "") }
        fun hit(w: String, i: Int): Float { val x = stem(w); val s = sets[i]
            if (x in s) return 1f; if (w.length >= 5 && w in run[i]) return .85f; if (x.length >= 5 && s.any { it.length >= 5 && Names.distance(it, x, 1) <= 1 }) return .75f
            return if (kin.any { k -> k.any { stem(it) == x } && k.any { stem(it) != x && stem(it) in s } }) .55f else 0f }
        val got = q.words.map { w -> FloatArray(some.size) { hit(w, it) } }; 
        // A word that stands on none of them is only how somebody put it: "number" where the picture says "No".
        val rare = got.map { g -> val n = g.count { it > 0 }; if (n == 0) .9f else ln(1f + some.size / (1f + n)) + .3f }; val whole = rare.sum()
        return some.indices.map { i -> some[i] to got.indices.sumOf { (got[it][i] * rare[it]).toDouble() }.toFloat() / whole }.filter { it.second >= .45f }.sortedWith(compareByDescending<Pair<Snapped, Float>> { (it.second * 12).toInt() }.thenByDescending { it.first.at })
    }

    /** The piece of the text that was looked for, so somebody sees at once whether it is the right one. */
    fun piece(q: Asked, s: Snapped): String { val l = s.text.lines().filter { it.isNotBlank() }; val w = q.words.map(::stem); return (l.maxByOrNull { x -> val t = words(x).map(::stem); w.count { it in t } * 10 + (if (x.any(Char::isDigit)) 1 else 0) } ?: "").trim().take(90) }
}
