package dev.tara.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** Whether an hour without am or pm is more likely someone waking up or someone doing something. */
enum class Purpose { WAKE, DO }

/** Durations, clock times, dates and repeats, in English and Hindi. */
object Times {
    private val seconds = setOf("s", "sec", "secs", "second", "seconds", "sekand")
    private val minutes = setOf("m", "min", "mins", "minute", "minutes", "minat", "mint", "mints", "minit", "minits", "mnt")
    private val hours = setOf("h", "hr", "hrs", "hour", "hours", "ghanta", "ghante", "ghanto", "ghnta", "ghnte")
    private val days = setOf("day", "days", "din", "dino")
    private val weeks = setOf("week", "weeks", "hafta", "hafte", "haftey")

    fun unit(w: String): Long? = when (w) {
        in seconds -> 1L
        in minutes -> 60L
        in hours -> 3600L
        in days -> 86_400L
        in weeks -> 604_800L
        else -> null
    }

    private fun low(t: List<Token>, i: Int) = t.getOrNull(i)?.low

    /**
     * A length of time. With [bare], a lone number counts as minutes and 1:30 as a minute and a half,
     * which only makes sense when the person is already talking about a timer.
     */
    fun duration(t: List<Token>, at: Int, bare: Boolean = false): Hit<Long>? {
        var i = at
        var total = 0.0
        var smallest = Long.MAX_VALUE
        var seen = false
        while (i < t.size) {
            var j = i
            if (seen && low(t, j) in setOf("and", ",", "aur")) j++
            val piece = piece(t, j) ?: break
            if (piece.value.second >= smallest) break
            total += piece.value.first
            smallest = piece.value.second
            seen = true
            i = piece.end
        }
        if (seen) return Hit(Math.round(total), i).takeIf { it.value > 0 }
        if (!bare || at >= t.size) return null
        val clock = t[at].low.split(':')
        if (clock.size in 2..3 && clock.all { it.isNotEmpty() && it.all(Char::isDigit) } && clock.drop(1).all { it.length == 2 && it.toInt() < 60 }) {
            val n = clock.map { it.toLong() }
            val s = if (n.size == 2) n[0] * 60 + n[1] else n[0] * 3600 + n[1] * 60 + n[2]
            return Hit(s, at + 1).takeIf { s > 0 }
        }
        val n = Numbers.hindiFraction(t, at) ?: Numbers.read(t, at) ?: return null
        return Hit(Math.round(n.value * 60), n.end).takeIf { it.value > 0 }
    }

    /** One number and unit, as seconds and the size of the unit. */
    private fun piece(t: List<Token>, at: Int): Hit<Pair<Double, Long>>? {
        val w = low(t, at) ?: return null
        // half an hour, half a minute, quarter of an hour, three quarters of an hour
        val fraction = when {
            w == "half" -> 0.5 to at + 1
            w == "quarter" -> 0.25 to at + 1
            w == "a" && low(t, at + 1) == "half" -> 0.5 to at + 2
            w == "a" && low(t, at + 1) == "quarter" -> 0.25 to at + 2
            w == "three" && low(t, at + 1) == "quarters" -> 0.75 to at + 2
            else -> null
        }
        if (fraction != null) {
            var j = fraction.second
            while (low(t, j) in setOf("of", "a", "an")) j++
            val u = low(t, j)?.let(::unit) ?: return null
            return Hit(fraction.first * u to u, j + 1)
        }
        val n = Numbers.hindiFraction(t, at) ?: Numbers.read(t, at, loose = true) ?: return null
        var j = n.end
        if (low(t, j) == "-") j++
        if (low(t, j) == "of" && w == "couple") j++
        if (w == "a" && low(t, at + 1) == "couple") {
            j = at + 2
            if (low(t, j) == "of") j++
            val u = low(t, j)?.let(::unit) ?: return null
            return Hit(2.0 * u to u, j + 1)
        }
        val u = low(t, j)?.let(::unit) ?: return null
        j++
        // an hour and a half, 2 hours and a quarter
        if (low(t, j) == "and" && low(t, j + 1) == "a" && low(t, j + 2) in setOf("half", "quarter") && low(t, j + 3)?.let(::unit) == null) {
            return Hit((n.value + if (low(t, j + 2) == "half") 0.5 else 0.25) * u to u, j + 3)
        }
        return Hit(n.value * u to u, j)
    }

    /** An hour and minute. [sure] is false when am or pm was left out. */
    data class Clock(val hour: Int, val minute: Int, val sure: Boolean)

    private val am = setOf("am", "morning", "subah", "savere", "subeh")
    private val pm = setOf("pm", "afternoon", "evening", "shaam", "sham", "dopahar", "dopeher", "eve")
    private val night = setOf("night", "raat", "tonight", "rat")

    private fun shift(hour: Int, minute: Int, part: String): Clock? {
        if (hour > 12) return Clock(hour, minute, true).takeIf { hour < 24 }
        val h = when (part) {
            in am -> hour % 12
            in pm -> if (part == "dopahar" && hour in 10..11) hour else hour % 12 + 12
            in night -> if (hour == 12) 0 else if (hour in 1..4) hour else hour % 12 + 12
            else -> return null
        }
        return Clock(h, minute, true)
    }

    fun clock(t: List<Token>, at: Int): Hit<Clock>? {
        var i = at
        val w = low(t, i) ?: return null
        when (w) {
            "noon", "midday" -> return Hit(Clock(12, 0, true), i + 1)
            "midnight" -> return Hit(Clock(0, 0, true), i + 1)
        }
        // "subah 7 baje", "morning 7"
        var lead: String? = null
        if ((w in am || w in pm || w in night) && w != "am" && w != "pm") {
            lead = w
            i++
            if (low(t, i) in setOf("ke", "ko", "at", "mein")) i++
        }
        var hour: Int
        var minute = 0
        val start = low(t, i) ?: return null
        val fraction = Numbers.hindiFraction(t, i)
        if (start in setOf("half", "quarter") && low(t, i + 1) in setOf("past", "to", "after")) {
            val h = Numbers.read(t, i + 2) ?: return null
            hour = h.value.toInt()
            minute = if (start == "half") 30 else 15
            if (low(t, i + 1) == "to") { hour = if (hour == 1) 12 else hour - 1; minute = 60 - minute }
            i = h.end
        } else if (fraction != null) {
            if (low(t, fraction.end) !in setOf("baje", "bajey", "bje") && lead == null) return null
            hour = fraction.value.toInt()
            minute = Math.round((fraction.value - hour) * 60).toInt()
            i = fraction.end
        } else if (t[i].isNumber) {
            val s = t[i].low
            val parts = s.split(':', '.')
            when {
                parts.size == 2 && parts[1].length == 2 && parts[0].length <= 2 -> { hour = parts[0].toInt(); minute = parts[1].toInt() }
                parts.size == 1 && s.length <= 2 -> hour = s.toInt()
                parts.size == 1 && s.length in 3..4 -> { hour = s.dropLast(2).toInt(); minute = s.takeLast(2).toInt() }
                else -> return null
            }
            i++
            // ten past seven, 20 to 8
            val rel = if (low(t, i) in minutes) i + 1 else i
            if (minute == 0 && low(t, rel) in setOf("past", "to") && s.length <= 2) {
                val h = Numbers.read(t, rel + 1)
                if (h != null && h.value in 1.0..12.0 && s.toInt() in 1..59) {
                    if (low(t, rel) == "past") { minute = hour; hour = h.value.toInt() }
                    else { minute = 60 - hour; hour = if (h.value.toInt() == 1) 12 else h.value.toInt() - 1 }
                    i = h.end
                }
            }
        } else {
            val h = Numbers.read(t, i) ?: (if (low(t, i + 1) in setOf("baje", "bje")) Numbers.read(t, i, loose = true) else null) ?: return null
            if (h.value != Math.floor(h.value) || h.value > 59) return null
            hour = h.value.toInt()
            i = h.end
            // "Ten to seven" is a time. "At seven to call papa" is one as well, and a different one.
            val real = if (low(t, i) in setOf("past", "to")) Numbers.read(t, i + 1)?.takeIf { it.value in 1.0..12.0 } else null
            if (real != null) {
                if (low(t, i) == "past") { minute = hour; hour = real.value.toInt() }
                else { minute = 60 - hour; hour = if (real.value.toInt() == 1) 12 else real.value.toInt() - 1 }
                i = real.end
            } else if (hour in 21..29 || hour > 24) {
                // "seven thirty" folds to one number only when the first word is a ten
                return null
            } else {
                val m = Numbers.read(t, i)
                if (m != null && m.value in 5.0..59.0 && m.value == Math.floor(m.value) && !t[i].isNumber && unit(low(t, m.end) ?: "") == null) {
                    minute = m.value.toInt(); i = m.end
                }
            }
        }
        if (hour > 24 || minute > 59) return null
        if (hour == 24) hour = 0
        var said = false
        if (low(t, i) in setOf("oclock", "baje", "bajey", "bje", "hrs", "hours")) { said = true; i++ }
        // "7 baj kar 20 minute"
        if (low(t, i) == "bajkar") {
            val m = Numbers.read(t, i + 1, loose = true)
            if (m != null && m.value < 60) { minute = m.value.toInt(); i = m.end; if (low(t, i) in minutes) i++ }
        }
        var j = i
        if (low(t, j) in setOf("in", "at", "this") && low(t, j + 1) in setOf("the", "morning", "night", "afternoon", "evening")) j++
        if (low(t, j) == "the") j++
        val tail = low(t, j)
        if (tail != null && (tail in am || tail in pm || tail in night)) {
            shift(hour, minute, tail)?.let { return Hit(it, j + 1) }
        }
        if (lead != null) return shift(hour, minute, lead)?.let { Hit(it, i) }
        val sure = hour > 12 || hour == 0 || (t[at].low.startsWith("0") && t[at].low.contains(':'))
        if (!sure && !said && hour == 0) return null
        return Hit(Clock(hour, minute, sure), i)
    }

    /** Picks am or pm the way a person would, given when they are speaking. */
    fun settle(c: Clock, now: LocalDateTime, date: LocalDate?, purpose: Purpose): LocalTime {
        if (c.sure) return LocalTime.of(c.hour, c.minute)
        val a = LocalTime.of(c.hour % 12, c.minute)
        val p = LocalTime.of(c.hour % 12 + 12, c.minute)
        if (date != null && date != now.toLocalDate()) return when {
            purpose == Purpose.WAKE -> if (c.hour == 12) p else a
            c.hour == 12 || c.hour in 1..6 -> p
            else -> a
        }
        fun wait(x: LocalTime): Long {
            var at = now.toLocalDate().atTime(x)
            if (!at.isAfter(now)) at = at.plusDays(1)
            return java.time.Duration.between(now, at).toMinutes()
        }
        // Alarms are for mornings, unless this is clearly a nap.
        if (purpose == Purpose.WAKE && date == null && c.hour in 4..11) return if (wait(p) <= 180) p else a
        if (purpose == Purpose.WAKE && date == null && c.hour == 12) return if (wait(a) <= 180) a else p
        if (date != null) return if (a.isAfter(now.toLocalTime())) a.takeIf { purpose == Purpose.WAKE || it.hour >= 6 } ?: p else p
        val awake = listOf(a, p).filter { purpose == Purpose.WAKE || it.hour in 6..22 }.ifEmpty { listOf(a, p) }
        return awake.minBy(::wait)
    }

    val weekdays: Map<String, Int> = """
        monday mon mondays somvar somwar|tuesday tue tues tuesdays mangalvar mangalwar|wednesday wed wednesdays budhvar budhwar
        thursday thu thur thurs thursdays guruvar guruwar veervar|friday fri fridays shukravar shukrawar|saturday sat saturdays shanivar shaniwar|sunday sun sundays ravivar raviwar itvar itwar
    """.trim().split('|', '\n').flatMapIndexed { i, names -> names.trim().split(' ').map { it to i + 1 } }.toMap()

    private val months: Map<String, Int> =
        "january jan|february feb|march mar|april apr|may|june jun|july jul|august aug|september sep sept|october oct|november nov|december dec"
            .split('|').flatMapIndexed { i, names -> names.split(' ').map { it to i + 1 } }.toMap()

    private fun ordinal(t: List<Token>, i: Int): Hit<Int>? {
        val tok = t.getOrNull(i) ?: return null
        if (!tok.isNumber) return null
        val n = tok.low.toIntOrNull() ?: return null
        if (n !in 1..31) return null
        val next = if (low(t, i + 1) in setOf("st", "nd", "rd", "th", "tarikh")) i + 2 else i + 1
        return Hit(n, next)
    }

    private fun safeDate(y: Int, m: Int, d: Int): LocalDate? = runCatching { LocalDate.of(y, m, d) }.getOrNull()

    fun date(t: List<Token>, at: Int, today: LocalDate): Hit<LocalDate>? {
        val w = low(t, at) ?: return null
        fun next(day: Int) = today.with(TemporalAdjusters.next(DayOfWeek.of(day)))
        when (w) {
            "today", "aaj" -> return Hit(today, at + 1)
            "tomorrow", "tmrw", "tmr", "tomorow", "tommorow", "tommorrow", "kal" -> return Hit(today.plusDays(1), at + 1)
            "parso", "parson" -> return Hit(today.plusDays(2), at + 1)
            "day" -> if (low(t, at + 1) == "after" && low(t, at + 2) in setOf("tomorrow", "tmrw")) return Hit(today.plusDays(2), at + 3)
            "the" -> if (low(t, at + 1) == "day" && low(t, at + 2) == "after") return date(t, at + 1, today)
            "next" -> {
                val day = weekdays[low(t, at + 1) ?: ""]
                if (day != null) {
                    // Next Friday means the one in next week, not the one three days away.
                    val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                    return Hit(monday.plusDays((day - 1).toLong()), at + 2)
                }
                if (low(t, at + 1) == "week") return Hit(today.plusWeeks(1), at + 2)
                if (low(t, at + 1) == "month") return Hit(today.plusMonths(1), at + 2)
            }
            "this", "coming", "is" -> {
                weekdays[low(t, at + 1) ?: ""]?.let { return Hit(next(it), at + 2) }
                if (low(t, at + 1) == "weekend") return Hit(today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)), at + 2)
            }
        }
        weekdays[w]?.let { if (w != "sun" && w != "sat" && w != "wed" || t.size == at + 1 || low(t, at + 1) in setOf("at", "ko", ",")) return Hit(next(it), at + 1) }
        // 5 March 2027, March 5, the 5th of March, 5/3, 2027-03-05
        var i = if (w == "the") at + 1 else at
        val year = fun(j: Int): Hit<Int?> {
            val k = if (low(t, j) == ",") j + 1 else j
            val y = low(t, k)?.takeIf { it.length == 4 && it.all(Char::isDigit) }?.toInt()?.takeIf { it in 1900..2200 }
            return if (y != null) Hit(y, k + 1) else Hit(null, j)
        }
        fun soonest(m: Int, d: Int, y: Int?): LocalDate? {
            if (y != null) return safeDate(y, m, d)
            val here = safeDate(today.year, m, d) ?: return safeDate(today.year + 1, m, d)
            return if (here.isBefore(today)) safeDate(today.year + 1, m, d) else here
        }
        if (t.getOrNull(i)?.isNumber == true) {
            val s = t[i].low
            val sep = low(t, i + 1)
            if (s.length == 4 && sep == "-" && low(t, i + 3) == "-" && t.getOrNull(i + 4)?.isNumber == true) {
                val m = t[i + 2].low.toIntOrNull()
                val d = t[i + 4].low.toIntOrNull()
                if (m != null && d != null) safeDate(s.toInt(), m, d)?.let { return Hit(it, i + 5) }
            }
            if (sep in setOf("/", "-") && t.getOrNull(i + 2)?.isNumber == true && t[i + 1].start == t[i].end) {
                val d = s.toIntOrNull()
                val m = t[i + 2].low.toIntOrNull()
                if (d != null && m != null && d in 1..31 && m in 1..12) {
                    if (low(t, i + 3) == sep && t.getOrNull(i + 4)?.isNumber == true) {
                        val y = t[i + 4].low.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
                        if (y != null) safeDate(y, m, d)?.let { return Hit(it, i + 5) }
                    }
                    soonest(m, d, null)?.let { return Hit(it, i + 3) }
                }
            }
            val d = ordinal(t, i) ?: return null
            i = if (low(t, d.end) == "of") d.end + 1 else d.end
            val m = months[low(t, i) ?: ""]
            if (m != null) {
                val y = year(i + 1)
                return soonest(m, d.value, y.value)?.let { Hit(it, y.end) }
            }
            // "on the 5th"
            if (d.end == at + 3 || (w == "the" && d.end == at + 3) || low(t, d.end - 1) in setOf("st", "nd", "rd", "th", "tarikh")) {
                var m0 = today.withDayOfMonth(1)
                repeat(13) {
                    safeDate(m0.year, m0.monthValue, d.value)?.let { if (!it.isBefore(today)) return Hit(it, d.end) }
                    m0 = m0.plusMonths(1)
                }
            }
            return null
        }
        months[low(t, i) ?: ""]?.let { m ->
            val d = ordinal(t, i + 1) ?: return null
            val y = year(d.end)
            return soonest(m, d.value, y.value)?.let { Hit(it, y.end) }
        }
        return null
    }

    /** "every day", "weekdays", "every Monday and Friday", "roz". */
    fun repeat(t: List<Token>, at: Int): Hit<Set<Int>>? {
        var i = at
        val w = low(t, i) ?: return null
        when (w) {
            "daily", "everyday", "roz", "rozana", "roj" -> return Hit(ALL, i + 1)
            "weekdays" -> return Hit(WORK, i + 1)
            "weekends" -> return Hit(REST, i + 1)
        }
        val every = w in setOf("every", "each", "har", "on")
        if (every) i++
        if (w == "on" && low(t, i) !in weekdays.keys.filter { it.endsWith("days") } && low(t, i) !in setOf("weekdays", "weekends")) return null
        when (low(t, i)) {
            "day", "din", "single" -> if (every && w != "on") return Hit(ALL, if (low(t, i) == "single") i + 2 else i + 1)
            "morning", "night", "evening", "afternoon", "subah", "raat", "shaam" -> if (every && w != "on") return Hit(ALL, i)
            "weekday" -> if (every && w != "on") return Hit(WORK, i + 1)
            "weekend" -> if (every && w != "on") return Hit(REST, i + 1)
            "weekdays" -> return Hit(WORK, i + 1)
            "weekends" -> return Hit(REST, i + 1)
        }
        val out = LinkedHashSet<Int>()
        while (i < t.size) {
            val day = weekdays[t[i].low] ?: break
            out += day
            i++
            if (low(t, i) in setOf("and", ",", "aur", "&") && weekdays[low(t, i + 1) ?: ""] != null) i++
        }
        if (out.isEmpty() || (!every && out.size < 2 && !t[at].low.endsWith("days"))) return null
        return Hit(out, i)
    }

    val ALL = (1..7).toSet()
    val WORK = (1..5).toSet()
    val REST = setOf(6, 7)

    private val parts = mapOf(
        "morning" to "09:00", "subah" to "09:00", "afternoon" to "15:00", "dopahar" to "14:00",
        "evening" to "18:00", "shaam" to "18:00", "sham" to "18:00", "night" to "20:00", "raat" to "21:00"
    )

    private fun hhmm(x: LocalTime) = "%02d:%02d".format(x.hour, x.minute)

    /** Any way of saying when. Returns the reading that uses the most words. */
    fun moment(t: List<Token>, at: Int, now: LocalDateTime, purpose: Purpose = Purpose.DO): Hit<Moment>? {
        if (at >= t.size) return null
        val today = now.toLocalDate()
        var best: Hit<Moment>? = null
        fun offer(m: Moment, end: Int) { if (best == null || end > best!!.end) best = Hit(m, end) }
        val w = t[at].low

        // in 20 minutes, after an hour, 20 minutes later, 20 minute baad
        if (w in setOf("in", "after", "within")) duration(t, at + 1)?.let { offer(Moment(inSeconds = it.value), it.end) }
        duration(t, at)?.let { d ->
            when {
                low(t, d.end) in setOf("later", "baad", "bad", "mein", "me") -> offer(Moment(inSeconds = d.value), d.end + 1)
                low(t, d.end) == "from" && low(t, d.end + 1) in setOf("now", "today") -> offer(Moment(inSeconds = d.value), d.end + 2)
                low(t, d.end) == "ke" && low(t, d.end + 1) in setOf("baad", "bad") -> offer(Moment(inSeconds = d.value), d.end + 2)
            }
        }

        fun link(i: Int): Int = if (low(t, i) in setOf("at", "by", "around", "ko", "on", ",", "@", "from", "ke")) i + 1 else i

        // every 2 hours, every half an hour, har ghante
        if (w in setOf("every", "each", "har") && low(t, at + 1) !in setOf("day", "days", "din", "week")) {
            val one = low(t, at + 1)?.let(::unit)?.let { Hit(it, at + 2) }
            (duration(t, at + 1) ?: one)?.takeIf { it.value in 300..43_200 }?.let { offer(Moment(every = it.value), if (low(t, it.end) in setOf("mein", "me")) it.end + 1 else it.end) }
        }
        if (w == "hourly") offer(Moment(every = 3600), at + 1)

        // every weekday at 7, 7 am every day
        val first = link(at)
        repeat(t, at)?.let { r ->
            val j = link(r.end)
            clock(t, j)?.let { c -> offer(Moment(time = hhmm(settle(c.value, now, today.plusDays(1), purpose)), days = r.value), c.end) }
                ?: parts[low(t, r.end)]?.let { offer(Moment(time = it, days = r.value), r.end + 1) }
                ?: offer(Moment(time = "09:00", days = r.value), r.end)
        }
        clock(t, first)?.let { c ->
            repeat(t, c.end)?.let { r -> offer(Moment(time = hhmm(settle(c.value, now, today.plusDays(1), purpose)), days = r.value), r.end) }
            val time = settle(c.value, now, null, purpose)
            // "at 5" alone is a time. A lone "5" is only a time when nothing else could claim it, so the caller decides.
            offer(Moment(time = hhmm(time)), c.end)
            val k = link(c.end)
            date(t, k, today)?.let { d -> offer(Moment(date = d.value.toString(), time = hhmm(settle(c.value, now, d.value, purpose))), d.end) }
        }
        if (w == "tonight") {
            offer(Moment(date = today.toString(), time = "20:00"), at + 1)
            clock(t, link(at + 1))?.let { c ->
                val h = if (!c.value.sure && c.value.hour in 5..11) c.value.hour + 12 else c.value.hour
                offer(Moment(date = today.toString(), time = "%02d:%02d".format(h % 24, c.value.minute)), c.end)
            }
        }
        // "Tomorrow morning" is a fine time for a reminder, but an alarm needs a real one.
        fun part(name: String) = if (purpose == Purpose.WAKE) null else parts.getValue(name)
        if (w == "this" && low(t, at + 1) in parts) offer(Moment(date = today.toString(), time = part(t[at + 1].low)), at + 2)
        if (w in parts && low(t, at + 1) !in setOf("ka", "ki", "ke")) offer(if (purpose == Purpose.WAKE) Moment(date = today.toString()) else Moment(time = part(w)), at + 1)
        date(t, first, today)?.let { d ->
            offer(Moment(date = d.value.toString()), d.end)
            val j = link(d.end)
            low(t, j)?.let { p -> if (p in parts) offer(Moment(date = d.value.toString(), time = part(p)), j + 1) }
            clock(t, j)?.let { c -> offer(Moment(date = d.value.toString(), time = hhmm(settle(c.value, now, d.value, purpose))), c.end) }
        }
        return best
    }
}

/** The first time this comes round after [now]. */
fun Moment.next(now: LocalDateTime): LocalDateTime {
    inSeconds?.let { return now.plusSeconds(it) }
    every?.let {
        val c = now.plusSeconds(it)
        val open = LocalTime.of(8, 0)
        return if (c.toLocalTime().isBefore(open)) c.toLocalDate().atTime(open) else if (c.toLocalTime().isAfter(LocalTime.of(22, 0))) c.toLocalDate().plusDays(1).atTime(open) else c
    }
    val at = time?.let { LocalTime.parse(it) } ?: LocalTime.of(9, 0)
    if (days.isNotEmpty()) {
        var d = now.toLocalDate()
        repeat(8) {
            val c = d.atTime(at)
            if (d.dayOfWeek.value in days && c.isAfter(now)) return c
            d = d.plusDays(1)
        }
    }
    date?.let { return LocalDate.parse(it).atTime(at) }
    val here = now.toLocalDate().atTime(at)
    return if (here.isAfter(now)) here else here.plusDays(1)
}
