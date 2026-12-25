package dev.tara.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.abs

/**
 * What a piece of paper says: a bill and its last day, exams and their hours, an invitation. It is worked out on the phone, from the words
 * and from where they stand, so nothing of somebody's bill ever has to be sent anywhere.
 */
object Leaflet {
    enum class Kind { BILL, TABLE, WEEK, INVITE, OTHER }
    /** Something that happens. [day] is its weekday when it happens every week, and then it has no [date]. */
    data class Item(val what: String, val date: LocalDate?, val time: LocalTime? = null, val until: LocalTime? = null, val place: String? = null, val day: Int? = null)
    class Sheet(val kind: Kind, val items: List<Item>, val from: String? = null, val amount: Double? = null)

    // ---- Dates and times as they are printed ----

    private const val MONTH = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
    private val numbers = Regex("(?<![\\d.,/-])(\\d{1,2})\\s?([-/.])\\s?(\\d{1,2})\\s?\\2\\s?(\\d{4}|\\d{2})(?![\\d/-])"); private val iso = Regex("(?<!\\d)(20\\d{2})-(\\d{1,2})-(\\d{1,2})(?!\\d)")
    private val dayFirst = Regex("(?i)(?<!\\d)(\\d{1,2})\\s?(?:st|nd|rd|th)?[\\s,.\\-/]*(?:of\\s+)?($MONTH)\\b\\.?(?:[\\s,.'’\\-/]*(20\\d{2}|\\d{2}(?!\\s?[:.]\\d|\\s?[ap]\\.?m|\\d)))?"); private val monthFirst = Regex("(?i)\\b($MONTH)\\b\\.?\\s*(\\d{1,2})(?:st|nd|rd|th)?(?!\\d|\\s?[:.]\\d)(?:[\\s,.]+(20\\d{2}))?")
    private val names = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private class At<T>(val range: IntRange, val value: T)
    private fun safe(y: Int, m: Int, d: Int) = runCatching { LocalDate.of(y, m, d) }.getOrNull()
    /** Without a year the next such day is meant. */
    private fun year(s: String?, m: Int, d: Int, today: LocalDate): LocalDate? = if (!s.isNullOrEmpty()) safe(s.toInt().let { if (it < 100) 2000 + it else it }, m, d) else safe(today.year, m, d)?.let { if (it.isBefore(today)) safe(today.year + 1, m, d) else it } ?: safe(today.year + 1, m, d)

    private fun dates(s: String, today: LocalDate): List<At<LocalDate>> {
        val out = ArrayList<At<LocalDate>>(); fun add(r: IntRange, d: LocalDate?) { if (d != null && d.year in 2000..2100 && out.none { it.range.first <= r.last && r.first <= it.range.last }) out += At(r, d) }
        for (m in iso.findAll(s)) add(m.range, safe(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()))
        // The day comes first here. Only a month that can't be one gives away that it was written the other way round.
        for (m in numbers.findAll(s)) { val a = m.groupValues[1].toInt(); val b = m.groupValues[3].toInt(); add(m.range, if (b <= 12) year(m.groupValues[4], b, a, today) else if (a <= 12) year(m.groupValues[4], a, b, today) else null) }
        for (m in dayFirst.findAll(s)) add(m.range, year(m.groupValues[3], names.indexOf(m.groupValues[2].take(3).lowercase()) + 1, m.groupValues[1].toInt(), today))
        for (m in monthFirst.findAll(s)) add(m.range, year(m.groupValues[3], names.indexOf(m.groupValues[1].take(3).lowercase()) + 1, m.groupValues[2].toInt(), today))
        return out.sortedBy { it.range.first }
    }

    private const val HALF = "a\\.?\\s?m\\b\\.?|p\\.?\\s?m\\b\\.?|noon|hrs?\\b"
    private val span = Regex("(?i)(?<![\\d.])(\\d{1,2})(?:[:.](\\d{2}))?\\s*($HALF)?\\s*(?:-|–|—|to|till|until)\\s*(\\d{1,2})(?:[:.](\\d{2}))?\\s*($HALF)?(?![\\d%])"); private val single = Regex("(?i)(?<![\\d.])(\\d{1,2})(?:[:.](\\d{2}))?\\s*($HALF)?(?![\\d%])")
    private fun hour(h: String, m: String, half: String, other: String = ""): LocalTime? {
        var x = h.toInt(); val min = m.ifEmpty { "0" }.toInt(); if (x > 23 || min > 59) return null; val p = half.lowercase()
        if (p.startsWith("p") && x < 12) x += 12 else if (p.startsWith("a") && x == 12) x = 0
        // Nobody sits an exam at two in the night, so a bare "2.00" is the afternoon.
        else if (p.isEmpty() && x in 1..6 && !other.lowercase().startsWith("a")) x += 12
        return LocalTime.of(x, min)
    }
    /** From when until when, with everything that is a date taken out of [s] before. */
    private fun times(s: String): At<Pair<LocalTime, LocalTime?>>? {
        for (m in span.findAll(s)) {
            val g = m.groupValues; if (g[2].isEmpty() && g[3].isEmpty() && g[5].isEmpty() && g[6].isEmpty()) continue
            val end = hour(g[4], g[5], g[6]) ?: continue
            // "10 to 1 PM" begins in the morning, "2 to 5 PM" doesn't.
            val from = if (g[3].isEmpty() && g[6].isNotEmpty()) hour(g[1], g[2], g[6]).let { a -> if (a != null && a.isBefore(end)) a else hour(g[1], g[2], "am") } else hour(g[1], g[2], g[3]); if (from != null) return At(m.range, from to end)
        }
        for (m in single.findAll(s)) { val g = m.groupValues; if (g[2].isEmpty() && g[3].isEmpty()) continue; hour(g[1], g[2], g[3])?.let { return At(m.range, it to null) } }
        return null
    }
    private fun without(s: String, r: List<IntRange>): String { val b = StringBuilder(s); for (x in r) for (i in x) b[i] = ' '; return b.toString() }

    // ---- The page ----

    /** Lines that stand beside each other are one row. */
    private fun rows(l: List<Painted>): List<List<Painted>> {
        val out = ArrayList<MutableList<Painted>>()
        for (x in l.sortedBy { it.box.y }) { val r = out.lastOrNull()?.takeIf { r -> r.any { abs(it.box.y - x.box.y) < minOf(it.box.height, x.box.height) * 55 / 100 } }; if (r != null) r += x else out += mutableListOf(x) }
        return out.map { r -> r.sortedBy { it.box.left } }
    }
    /** Plain text as if it were painted, one line below the other. What wide gaps keep apart are cells of a table. */
    fun lines(text: String): List<Painted> = text.lines().flatMapIndexed { i, l -> Regex("\\S(?:.*?\\S)??(?=\\s{3,}|\\t|\\s*$)").findAll(l).map { m -> Painted(m.value, Box(m.range.first * 12, i * 40, (m.range.last + 1) * 12, i * 40 + 30), 1f) }.toList() }

    /** How far a page has moved between two looks, in pixels. Bars at the top and the bottom stay where they are, so what moved together counts. */
    fun moved(was: List<Painted>, now: List<Painted>, tall: Int): Int {
        fun once(l: List<Painted>) = l.groupBy { it.text }.filter { it.value.size == 1 }.mapValues { it.value[0].box.y }
        val a = once(was); val b = once(now)
        val far = a.mapNotNull { (t, y) -> b[t]?.let { y - it } }.filter { it > 12 }; if (far.isEmpty()) return if (a.keys.count { it in b } >= maxOf(3, b.size * 8 / 10)) 0 else tall
        return far.groupBy { it / 24 }.maxBy { it.value.size }.value.average().toInt()
    }

    private val due = Regex("(?i)\\b(?:due\\s?(?:date|by|on)?|last\\s?(?:date|day)(?: (?:of|for|to) \\w+)?|(?:pay|payable|payment|paid) (?:by|before|on or before)|pay before|submit(?:ted)? (?:by|before)|closes on|valid (?:till|until|upto|up to)|expir(?:es|y)(?: (?:on|date))?)\\b"); private val firstDue = Regex("(?i)\\bdue\\b|\\bpay(?:able|ment)? (?:by|before)\\b")
    private val sum = Regex("(?i)\\b(?:(?:total |net )?amount (?:due|payable|to (?:be )?pa(?:y|id))|(?:net|total) (?:payable|due|amount)|payable amount|grand total|bill amount|amount payable|total)\\b"); private val money = Regex("(?i)(₹|\\brs\\.?|\\binr)?\\s*((?:\\d{1,3}(?:,\\d{2,3})+|\\d+)(?:\\.\\d{1,2})?)(?![\\d/-])")
    private val bills = Regex("(?i)\\b(?:bill|invoice|consumer|units? consumed|payable|premium|statement|instal?ment|emi|fees?)\\b")
    private val kinds = Regex("(?i)\\b(electricity|power|water|gas|broadband|internet|fibre|fiber|mobile|postpaid|phone|telephone|credit card|insurance|rent|school|college|exam(?:ination)?|tuition|hostel|property|maintenance|dth|cable)\\b")
    private val kindOf = Regex(kinds.pattern + "\\s+(?:bill|invoice|charges|fees?|dues|premium|statement)\\b")
    private val exams = Regex("(?i)\\b(?:exam(?:ination)?s?|tests?|time ?table|schedule|date ?sheet|subject|paper|semester|practicals?|viva|lectures?|sessions?|matches|fixtures|programme)\\b")
    private val generic = Regex("(?i)^(?:(?:tax |original |duplicate )?(?:invoice|bill|receipt|statement|copy)|page \\d.*|original.*|duplicate.*|date|time|day|subject|paper|code|venue|s\\.? ?no\\.?|sl\\.? ?no\\.?|semester|from|to)$")
    private val days = mapOf("mon" to 1, "tue" to 2, "wed" to 3, "thu" to 4, "fri" to 5, "sat" to 6, "sun" to 7); private val dayName = Regex("(?i)\\b(?:mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:rs(?:day)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)\\b\\.?")
    private val free = Regex("(?i)^(?:lunch|break|recess|free|interval|tea ?break|-+|–|x|nil|holiday)$"); private val venue = Regex("(?i)\\b(?:venue|place|location|where|address|hall)\\b\\s*[:\\-–]?\\s*")

    fun read(all: List<Painted>, now: LocalDateTime): Sheet {
        val l = all.filter { it.sure > .5f && it.text.isNotBlank() }; val today = now.toLocalDate(); val r = rows(l); val text = r.joinToString("\n") { row -> row.joinToString("  ") { it.text } }
        week(r)?.let { return Sheet(Kind.WEEK, it, head(r)) }
        val dated = r.count { row -> dates(row.joinToString("  ") { it.text }, today).isNotEmpty() }
        if (bills.containsMatchIn(text) || !exams.containsMatchIn(text)) bill(l, r, text, today)?.let { return it }
        if (dated >= 2 && (exams.containsMatchIn(text) || !bills.containsMatchIn(text))) table(r, text, today).takeIf { it.size >= 2 }?.let { return Sheet(Kind.TABLE, it, head(r)) }
        invite(r, today)?.let { return Sheet(Kind.INVITE, listOf(it), head(r)) }
        return Sheet(Kind.OTHER, emptyList(), head(r))
    }

    /** Who it is from: the first line at the top that is a name and not just the word "bill". */
    private fun head(r: List<List<Painted>>): String? = r.take(6).flatten().firstOrNull { it.text.count(Char::isLetter) >= 4 && it.text.count(Char::isDigit) <= 2 && !generic.matches(it.text.trim()) && !due.containsMatchIn(it.text) && dates(it.text, LocalDate.of(2026, 1, 1)).isEmpty() }?.text?.trim()?.take(48)?.let { t -> if (t.length > 8 && t.none(Char::isLowerCase)) t.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar(Char::uppercase) } else t }

    /** The value that belongs to a label: behind it, to the right of it, or in the column below it. */
    private fun <T> beside(l: List<Painted>, c: Painted, after: String, value: (String) -> T?): T? {
        value(after)?.let { return it }
        l.filter { it !== c && it.box.left >= c.box.x && abs(it.box.y - c.box.y) < c.box.height * 7 / 10 }.sortedBy { it.box.left }.firstNotNullOfOrNull { value(it.text) }?.let { return it }
        return l.filter { it.box.top >= c.box.bottom - c.box.height / 4 && it.box.top < c.box.bottom + c.box.height * 4 && it.box.right > c.box.left - c.box.height && it.box.left < c.box.right + c.box.height * 2 }.sortedWith(compareBy({ it.box.top / 20 }, { abs(it.box.x - c.box.x) })).firstNotNullOfOrNull { value(it.text) }
    }

    private fun bill(l: List<Painted>, r: List<List<Painted>>, text: String, today: LocalDate): Sheet? {
        val labels = l.mapNotNull { c -> due.find(c.text)?.let { c to it } }.sortedBy { (_, m) -> if (firstDue.containsMatchIn(m.value)) 0 else 1 }; if (labels.isEmpty() && !Regex("(?i)\\b(?:bill|invoice)\\b").containsMatchIn(text)) return null
        val date = labels.firstNotNullOfOrNull { (c, m) -> beside(l, c, c.text.substring(m.range.last + 1)) { t -> dates(t, today).firstOrNull()?.value } } ?: l.flatMap { dates(it.text, today) }.map { it.value }.filter { !it.isBefore(today) }.distinct().singleOrNull() ?: return null
        fun price(t: String): Double? { val clean = without(t, dates(t, today).map { it.range }); return money.findAll(clean).mapNotNull { m -> m.groupValues[2].replace(",", "").toDoubleOrNull()?.takeIf { it >= 1 && (m.groupValues[1].isNotEmpty() || "." in m.groupValues[2] || "," in m.groupValues[2] || it < 100000 && clean.trim() == m.value.trim()) } }.firstOrNull() }
        val amount = l.mapNotNull { c -> sum.find(c.text)?.let { c to it } }.sortedBy { (_, m) -> if (Regex("(?i)due|payable|pay|paid").containsMatchIn(m.value)) 0 else if (m.value.equals("total", true)) 2 else 1 }.firstNotNullOfOrNull { (c, m) -> beside(l, c, c.text.substring(m.range.last + 1), ::price) } ?: l.mapNotNull { c -> if (Regex("₹|(?i)\\brs\\b").containsMatchIn(c.text)) price(c.text) else null }.maxOrNull()
        val from = head(r); val what = (kindOf.find(text) ?: kinds.find(text))?.groupValues?.get(1)?.lowercase()?.let { if (it.startsWith("exam")) "exam fee" else if (it in setOf("school", "college", "tuition", "hostel")) "$it fee" else if (it == "rent") "rent" else "$it bill" } ?: from?.let { "$it bill" } ?: "bill"
        return Sheet(Kind.BILL, listOf(Item(what, date)), from, amount)
    }

    private fun tidy(s: String) = s.replace(Regex("\\s+"), " ").trim().trim(',', '.', ':', ';', '-', '–', '|', '/', '(', ')').trim()
    private fun table(r: List<List<Painted>>, text: String, today: LocalDate): List<Item> {
        // One time for all of them often stands above the table.
        val common = r.firstOrNull { row -> val t = row.joinToString("  ") { it.text }; dates(t, today).isEmpty() && times(t)?.value?.second != null }?.let { times(it.joinToString("  ") { x -> x.text })!!.value }
        class Raw(val date: LocalDate, val time: Pair<LocalTime, LocalTime?>?, var what: String, val left: Int, val right: Int, var bottom: Int, val high: Int, /** The day stands in its own row and wasn't taken over from the one above. */ val own: Boolean)
        val out = ArrayList<Raw>(); var last: LocalDate? = null
        for (row in r) {
            var date: LocalDate? = null; var time: Pair<LocalTime, LocalTime?>? = null; val rest = ArrayList<Pair<String, Painted>>()
            for (c in row) {
                var t = c.text; dates(t, today).firstOrNull()?.let { if (date == null) date = it.value }; t = without(t, dates(t, today).map { it.range })
                times(t)?.let { if (time == null) time = it.value; t = without(t, listOf(it.range)) }
                t = tidy(dayName.replace(t, " ")); if (t.count(Char::isLetter) >= 2 && !Regex("(?i)^(?:am|pm|to|hrs?|noon|fn|an|forenoon|afternoon|morning|evening)$").matches(t)) rest += t to c
            }
            val high = row.maxOf { it.box.height }; val top = row.minOf { it.box.top }
            // The name of a subject may go on in the line below.
            if (date == null && time == null) { val o = out.lastOrNull(); val more = rest.filter { (_, c) -> o != null && c.box.left < o.right && c.box.right > o.left }; if (o != null && more.isNotEmpty() && top - o.bottom < o.high * 9 / 10 && rest.size <= 2) { o.what = tidy(o.what + " " + more.joinToString(" ") { it.first }); o.bottom = row.maxOf { it.box.bottom } }; continue }
            val d = date ?: last ?: continue; last = d; if (rest.isEmpty()) continue
            // A code beside the name says nothing to anybody.
            val named = rest.filter { (t, _) -> !Regex("(?i)^[a-z]{0,4}\\s?-?\\d{2,}[a-z0-9-]*$").matches(t) }.ifEmpty { rest }; val best = named.maxBy { it.first.count(Char::isLetter) }
            out += Raw(d, time, best.first, best.second.box.left, best.second.box.right, row.maxOf { it.box.bottom }, high, date != null)
        }
        // "Doors close at 9:45" below a table isn't one more exam. What has no day of its own only belongs to it when it stands in the same column as the others.
        val own = out.filter { it.own }; if (own.size >= 2) out.removeAll { x -> !x.own && own.none { x.left < it.right && x.right > it.left } }
        return out.map { o -> val t = o.time ?: common; Item(o.what.take(70), o.date, t?.first, t?.second) }.filter { it.what.isNotEmpty() && !generic.matches(it.what) }.distinct()
    }

    /** The timetable of a week: a day at the head of every row, and hours above the columns. */
    private fun week(r: List<List<Painted>>): List<Item>? {
        fun day(s: String) = dayName.matchEntire(s.trim())?.value?.take(3)?.lowercase()?.let { days[it] }
        val rows = r.mapNotNull { row -> day(row[0].text)?.let { it to row.drop(1) } }; if (rows.map { it.first }.distinct().size < 4) return null
        val head = r.takeWhile { row -> day(row[0].text) == null }.lastOrNull { row -> row.count { times(it.text) != null } >= 2 } ?: return null; val hours = head.mapNotNull { c -> times(c.text)?.let { c.box.x to it.value } }
        return rows.flatMap { (d, cells) -> cells.mapNotNull { c -> val t = tidy(c.text); if (t.isEmpty() || free.matches(t)) null else hours.minByOrNull { abs(it.first - c.box.x) }?.let { (_, h) -> Item(t.take(60), null, h.first, h.second, day = d) } } }.distinct().takeIf { it.isNotEmpty() }
    }

    private fun invite(r: List<List<Painted>>, today: LocalDate): Item? {
        val at = r.indexOfFirst { row -> dates(row.joinToString("  ") { it.text }, today).any { !it.value.isBefore(today) } }; if (at < 0) return null
        val date = dates(r[at].joinToString("  ") { it.text }, today).first { !it.value.isBefore(today) }.value; val order = r.indices.sortedBy { abs(it - at) }
        val time = order.take(7).firstNotNullOfOrNull { i -> val t = r[i].joinToString("  ") { it.text }; times(without(t, dates(t, today).map { it.range }))?.value }
        val place = r.flatten().firstNotNullOfOrNull { c -> venue.find(c.text)?.let { m -> beside(r.flatten(), c, c.text.substring(m.range.last + 1)) { t -> tidy(t).takeIf { it.count(Char::isLetter) >= 3 } } } }
        val what = r.flatten().filter { c -> c.text.count(Char::isLetter) >= 4 && dates(c.text, today).isEmpty() && times(c.text) == null && !venue.containsMatchIn(c.text) && !Regex("(?i)^(?:you are |you're )?(?:cordially )?(?:invited?|invitation|date|time|rsvp|with best compliments).{0,20}$").matches(c.text.trim()) }.maxByOrNull { it.box.height * 100 - it.box.top / 30 }?.text ?: return null
        return Item(tidy(what).take(70), date, time?.first, time?.second, place?.take(80))
    }

    // ---- What somebody wants done with it ----

    /** [lead] is how long before in minutes, if they said so. [only] picks out one day, such as "tomorrow's exams". */
    class Ask(val alarm: Boolean, val calendar: Boolean, val remind: Boolean, val lead: Long?, val only: LocalDate?)
    private const val SHEETS = "bill|invoice|time ?table|schedule|date ?sheet|exams?|exam dates|invitation|invite|poster|notice|circular|document|pdf|fee (?:receipt|slip|challan)|statement|letter|flyer|pamphlet|warranty card|prescription|programme"
    private val named = Regex("\\b(?:this|these|the|my|that|those|its?|downloaded)\\b(?: \\w+){0,3}? (?:$SHEETS)\\b|^(?:read|scan|check|look at|go through) (?:\\w+ ){0,3}?(?:$SHEETS)\\b"); private val does = Regex("\\b(?:remind\\w*|alarms?|calendar|due|last date|save the dates?|note the dates?|wake me)\\b"); private val reads = Regex("^(?:(?:please|can you|could you|hey|ok|okay|tara|now) )*(?:read|scan|check|look at|go through|understand) (?:\\w+ ){0,3}?(?:bill|invoice|time ?table|date ?sheet|invitation|invite|notice|circular|pdf)\\b")
    private val before = Regex("\\b(\\d+|an?|one|two|three|four|five|six|seven|ten|fifteen|twenty|thirty|half an?|a couple of|a few) (minutes?|mins?|hours?|hrs?|days?|weeks?) (?:before|earlier|prior|ahead|in advance)\\b")
    private val counts = mapOf("a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0, "ten" to 10.0, "fifteen" to 15.0, "twenty" to 20.0, "thirty" to 30.0, "half an" to .5, "half a" to .5, "a couple of" to 2.0, "a few" to 3.0)

    /** Whether [text] is about a paper, and what is to be done with it. "Pay my bill" isn't: that is up to the person. */
    fun asked(text: String, now: LocalDateTime): Ask? {
        val p = Names.plain(text); if (Regex("^(?:(?:please|can you|tara) )*(?:pay|download|find|search|print|send|share|delete|email|mail)\\b").containsMatchIn(p) || p.split(' ').size > 30) return null
        if (!(named.containsMatchIn(p) && does.containsMatchIn(p) || reads.containsMatchIn(p))) return null
        // "Remind me to pay the electricity bill tomorrow" knows its day already and needs no paper.
        if (Regex("^(?:(?:please|can you|could you|hey|tara) )*remind me (?:to|about|on|tomorrow|at)\\b").containsMatchIn(p) && !Regex("\\bbefore (?:its|the|it s|it is)\\b|\\bthis\\b").containsMatchIn(p)) return null
        return wish(p, now)
    }

    private val points = Regex("\\b(?:this|these|it|its|them|all|each|everything|that|those|every one)\\b"); private val own = Regex("\\b(?:at|by|around) (?:\\d|noon|midnight)|\\b(?:tomorrow|tonight|today|in \\w+ (?:minutes?|mins?|hours?|days?)|on (?:mon|tues|wednes|thurs|fri|satur|sun)day|next (?:week|month))\\b(?! ?s\\b)")
    private val rule = Regex("\\b(?:if|unless|when|whenever|agar|daily)\\b|\\bevery (?!one\\b|exams?\\b|papers?\\b|tests?\\b|single\\b)\\w+"); private val paperwork = setOf("pay", "study", "prepare", "revise", "attend", "submit", "go", "leave", "renew", "be", "do", "write")
    /** What is wanted of the paper that has just been read: "remind me two days before", "add all of these to my calendar". With a day of its own it is an ordinary reminder. */
    fun after(text: String, now: LocalDateTime): Ask? {
        val p = Names.plain(text); if (p.split(' ').size > 18 || !does.containsMatchIn(p) || !Regex("\\b(?:remind\\w*|alarms?|calendar|save|note|wake me)\\b").containsMatchIn(p)) return null
        // "Every morning, if it rains, remind me to take an umbrella" has a subject and a time of its own, whatever was read before it.
        if (rule.containsMatchIn(p)) return null; val to = Regex("\\bremind me to (\\w+)").find(p)?.groupValues?.get(1); if (to != null && to !in paperwork && !Regex("\\b(?:this|these|that|those|them|it)\\b").containsMatchIn(p)) return null
        val lead = before.containsMatchIn(p); return if ((lead || points.containsMatchIn(p) || Regex("^(?:set|put|add) (?:the |an? )?(?:alarms?|reminders?)$").matches(p)) && (lead || !own.containsMatchIn(p))) wish(p, now) else null
    }

    private fun wish(p: String, now: LocalDateTime): Ask {
        val lead = before.find(p)?.let { m -> val n = counts[m.groupValues[1]] ?: m.groupValues[1].toDoubleOrNull() ?: 1.0; (n * when { m.groupValues[2].startsWith("m") -> 1.0; m.groupValues[2].startsWith("h") -> 60.0; m.groupValues[2].startsWith("d") -> 1440.0; else -> 10080.0 }).toLong() }
        val only = if (Regex("\\btomorrow(?: s)?\\b").containsMatchIn(p)) now.toLocalDate().plusDays(1) else if (Regex("\\btoday(?: s)?\\b").containsMatchIn(p)) now.toLocalDate() else null
        return Ask(Regex("\\balarms?\\b|\\bwake me\\b").containsMatchIn(p), "calendar" in p || "save the date" in p, Regex("\\bremind").containsMatchIn(p), lead, only)
    }

    private fun nice(d: LocalDate) = "${d.dayOfMonth} ${d.month.name.lowercase().replaceFirstChar(Char::uppercase)}"
    private fun nice(t: LocalTime) = "${(t.hour + 11) % 12 + 1}:${"%02d".format(t.minute)} ${if (t.hour < 12) "am" else "pm"}"
    fun rupees(v: Double) = "₹" + (if (v % 1.0 == 0.0) "%,d".format(v.toLong()) else "%,.2f".format(v))
    private fun at(t: LocalDateTime) = Moment(date = t.toLocalDate().toString(), time = "%02d:%02d".format(t.hour, t.minute))

    /** One line for each thing on [s], the way somebody would tell it. */
    fun tell(s: Sheet): List<Pair<String, String>> = s.items.map { i ->
        val whenIt = listOfNotNull(i.date?.let(::nice), i.day?.let { "Every " + DayOfWeek.of(it).name.lowercase().replaceFirstChar(Char::uppercase) }, i.time?.let(::nice)?.let { a -> if (i.until != null) "$a to ${nice(i.until)}" else a }, i.place).joinToString(", ")
        if (s.kind == Kind.BILL) "${i.what.replaceFirstChar(Char::uppercase)}${s.amount?.let { ", ${rupees(it)}" } ?: ""}" to "Due $whenIt" else i.what to whenIt
    }

    /** What is to be done about [s]. Nothing that is over already is on the list. */
    fun plan(s: Sheet, a: Ask, now: LocalDateTime): List<Act> {
        fun soon(t: LocalDateTime) = if (t.isAfter(now.plusMinutes(2))) t else null
        val items = s.items.filter { i -> i.date == null || !i.date.isBefore(now.toLocalDate()) }.filter { a.only == null || it.date == a.only || it.day == a.only.dayOfWeek.value }
        if (a.calendar) return items.filter { it.date != null }.map { i -> Act.Event(if (s.kind == Kind.BILL) "Pay the ${i.what}${s.amount?.let { ", ${rupees(it)}" } ?: ""}" else i.what, Moment(date = i.date.toString(), time = i.time?.toString()), i.place) }
        return when (s.kind) {
            Kind.BILL -> items.mapNotNull { i -> val d = i.date ?: return@mapNotNull null; val lead = a.lead ?: 2880; val t = if (lead >= 1440) d.minusDays(lead / 1440).atTime(9, 0) else d.atTime(9, 0).minusMinutes(lead)
                // Too late for two days before? Then as soon as somebody can still do something about it.
                val go = soon(t) ?: soon(d.atTime(9, 0)) ?: now.plusHours(1).withMinute(0); Act.Remind("Pay the ${i.what}${s.amount?.let { ", ${rupees(it)}" } ?: ""}, due ${nice(d)}", at(go), a.alarm) }
            Kind.WEEK -> {
                // An alarm for the first lesson of each day gets somebody up. Reminders are for every one of them.
                val some = if (a.alarm) items.groupBy { it.day }.values.map { d -> d.minBy { it.time!! } } else items; val lead = a.lead ?: if (a.alarm) 60 else 10
                some.map { i -> val t = i.time!!.minusMinutes(lead); Act.Remind("${i.what} at ${nice(i.time)}", Moment(time = "%02d:%02d".format(t.hour, t.minute), days = setOf(i.day!!)), a.alarm) }
            }
            else -> items.mapNotNull { i -> val d = i.date ?: return@mapNotNull null; val start = d.atTime(i.time ?: LocalTime.of(9, 0))
                val go = if (a.lead != null) start.minusMinutes(a.lead) else if (a.alarm) (if (i.time != null) start.minusHours(1) else d.atTime(7, 0)) else d.minusDays(1).atTime(18, 0)
                val t = soon(go) ?: soon(start.minusHours(1)) ?: soon(start) ?: return@mapNotNull null; Act.Remind(i.what + (if (i.time != null) ", ${if (t.toLocalDate() == d) "today" else nice(d)} at ${nice(i.time)}" else ", ${nice(d)}") + (i.place?.let { ", $it" } ?: ""), at(t), a.alarm) }
        }
    }
}
