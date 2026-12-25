package dev.tara.engine

import dev.tara.engine.play.SeatList
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/** What an errand is about, taken out of the sentence it was asked for in. */
class Wants(val thing: String?, val place: String?, val date: LocalDate?, val time: LocalTime?, /** "Evening" and the like, when no time was named. */ val part: ClosedRange<LocalTime>?, val count: Int?, val extras: List<String>, /** Someone has to judge or compare, "the cheapest" for example. */ val judged: Boolean, /** Half of the day wasn't said: "at 9:30". */ val loose: Boolean = false, /** "Two paneer rolls and a cold coffee": each thing with its number, when it is more than a single one. */ val basket: List<Item> = emptyList()) {
    data class Item(val name: String, val n: Int)

    /** Everything that is named here counts, and the rest stays as it was in [before]. */
    private fun over(before: Wants, thing: String?) = Wants(thing, place ?: before.place, date ?: before.date, time ?: before.time.takeIf { part == null }, part ?: before.part.takeIf { time == null }, count ?: before.count, extras.ifEmpty { before.extras }, false, if (time != null) loose else before.loose)
    /** Whether anything of an errand is named at all, even if not what it is about. */
    val some get() = place != null || date != null || time != null || part != null || count != null || extras.isNotEmpty()

    override fun toString() = "thing=$thing place=$place date=$date time=$time count=$count extras=$extras" + (if (basket.isEmpty()) "" else " basket=$basket") + if (judged) " judged" else ""

    companion object {
        private fun w(s: String) = s.split(' ').filter { it.isNotEmpty() }.toSet()
        private val VERBS = w("book order buy get find search look for up reserve purchase bring fetch arrange take need want wanna i we me us my to please pls can could would will you tara hey ok okay so just now a an the of some and then also karo kar do kardo de mangwa mangao mangwao manga chahiye ek oka cheyyi chey kavali pettu bhai bro yaar quickly go ahead let lets make sure there is are if show shows showing any available possible with from via using through on in at it give help ticket tickets seat seats movie film cinema one ones booking se pe par mein me lo nunchi ka ki ke ko na naa mere mera meri liye kosam")
        internal val LANGUAGES = w("telugu hindi english tamil kannada malayalam marathi bengali punjabi gujarati"); internal val FORMATS = w("2d 3d imax 4dx dolby screenx")
        private val OPTIONS = LANGUAGES + FORMATS + w("small medium large regular veg nonveg recliner sleeper ac economy business premium iced spicy")
        private val JUDGES = Regex("\\b(?:cheap\\w*|best|top rated|highest|lowest|nearest|closest|earliest|latest show|last show|first show|fastest|least|most|under|below|less than|more than|above|between|within|compare|or|any\\w*|whichever|popular|good|same as|again|last time|usual|previous|except|without|not|instead|budget|discount|offer|coupon)\\b")
        internal val PARTS = mapOf("morning" to (LocalTime.of(5, 0)..LocalTime.of(11, 59)), "afternoon" to (LocalTime.of(12, 0)..LocalTime.of(16, 30)), "evening" to (LocalTime.of(16, 0)..LocalTime.of(20, 30)), "night" to (LocalTime.of(19, 30)..LocalTime.of(23, 59)), "matinee" to (LocalTime.of(11, 0)..LocalTime.of(15, 0)))
        private val NUMBERS = "one two three four five six seven eight nine ten".split(' ').withIndex().associate { it.value to it.index + 1 }
        private val COUNTED = w("ticket tickets seat seats people persons plates plate pieces piece packets packet bottles guests adults nos")

        /** How a change begins. It says nothing about what is wanted. */
        private val TURN = Regex("(?i)\\b(?:instead|(?:can you |please )?(?:make|change|switch) (?:it|that|this)(?: to| into)?|actually|sorry|no|nope|wait|not that(?: one)?|i mean|i meant|i said|rather|only|just|karo|kar do|chahiye|the|one|ones)\\b"); private val TURNS = Regex("(?i)\\b(?:instead|make (?:it|that)|change (?:it|that)|switch (?:it|that)?|actually|i meant?|not that|rather|sorry)\\b")
        /** What is said in the middle of an errand changes it, and whatever isn't named stays as it was in [before]. Null if the words are about something else. */
        fun change(said: String, app: String, now: LocalDateTime, before: Wants): Wants? {
            if (before.thing == null) return null; val w = of(TURN.replace(said, " ").replace(Regex("\\s+"), " ").trim(), app, now)
            return if (w.judged) null else if (w.thing == null || w.thing == before.thing) w.takeIf { it.some }?.over(before, before.thing) else if (TURNS.containsMatchIn(said)) w.over(before, w.thing) else null
        }

        /** "9 30" and "the 930 show", the way they are written down when somebody says them. */
        private val SPOKEN = Regex("(?i)(?<![\\d:.])(\\d|1[0-2]) ([0-5]\\d)(?![\\d:.])(?! ?(?:tickets?|seats?|people|persons|rs|rupees|minutes|plates?)\\b)"); private val CLOSE = Regex("(?i)(?<![\\d:.])(\\d|1[0-2])([0-5]\\d)(?= ?(?:shows?|one|[ap]\\.?m)\\b)")

        private val ANDS = setOf("and", "aur", "plus", "n"); private val BUYS = Regex("\\b(?:order|buy|get|add|bring|fetch|need|want|mangwa|mangao|manga|mangwao|kharido|chahiye|kavali|teppinchu|konu)\\b")
        /** What isn't a thing to buy. Then somebody has to think about the sentence. */
        private val ELSE = w("pay paying send call tell text open play home address cash card upi deliver delivery delivered coupon apply check compare from with without for on it them that this those these if when after before instead extra no not less more only ticket tickets seat seats show movie film flight train bus cab ride table room")
        /** "Two paneer rolls, a samosa and one cold coffee", taken apart. Empty unless every part is plainly a thing with or without a number. */
        private fun basket(goal: String, t: List<Token>, gone: (Int) -> Boolean): List<Item> {
            val parts = arrayListOf(ArrayList<Token>())
            for (i in t.indices) { val and = t[i].low in ANDS; if ((and || i > 0 && ',' in goal.substring(t[i - 1].end, t[i].start)) && parts.last().any { it.low !in VERBS }) parts += ArrayList<Token>(); if (!and && !gone(i)) parts.last() += t[i] }
            val out = parts.filter { it.isNotEmpty() }.map { p ->
                val at = p.indexOfFirst { (it.low.toIntOrNull() ?: NUMBERS[it.low]) in 1..20 }; val n = if (at < 0) 1 else p[at].low.toIntOrNull() ?: NUMBERS.getValue(p[at].low)
                if (at > 0 && p.take(at).any { it.low !in VERBS } || p.any { it.low in ELSE }) return emptyList()
                val name = p.drop(at + 1).filter { it.low !in VERBS && it.low !in COUNTED }.map { it.low }; if (name.isEmpty() || name.size > 4 || name.any { it.none(Char::isLetter) }) return emptyList(); Item(name.joinToString(" "), n)
            }
            return if (out.size > 6 || out.map { it.name }.toSet().size != out.size) emptyList() else out
        }

        fun of(said: String, app: String, now: LocalDateTime): Wants {
            var loose = false; val goal = CLOSE.replace(SPOKEN.replace(said, "$1:$2"), "$1:$2")
            var t = Words.split(goal).filter { it.low.any(Char::isLetterOrDigit) }; val plain = Names.plain(goal)
            // "3D" is one word, not a number and a letter.
            t = buildList { var i = 0; while (i < t.size) { val b = t.getOrNull(i + 1); if (t[i].isNumber && b != null && b.start == t[i].end && b.low in setOf("d", "dx")) { add(Token(t[i].raw + b.raw, t[i].low + b.low, t[i].start, b.end)); i += 2 } else add(t[i++]) } }
            // "On Show Time" says where, and that is where she is.
            val name = Names.plain(app).split(' '); (0..t.size - name.size).firstOrNull { i -> name.indices.all { t[i + it].low == name[it] } }?.let { i -> t = t.take(if (i > 0 && t[i - 1].low in setOf("on", "in", "from", "using", "at", "via")) i - 1 else i) + t.drop(i + name.size) }
            val used = BooleanArray(t.size); var date: LocalDate? = null; var time: LocalTime? = null; var part: ClosedRange<LocalTime>? = null; var count: Int? = null
            // How many comes first, or "2 tickets" would be two o'clock.
            for (i in t.indices) { val n = t[i].low.toIntOrNull() ?: NUMBERS[t[i].low] ?: continue; if (n in 1..20 && t.getOrNull(i + 1)?.low in COUNTED) { count = n; used[i] = true; used[i + 1] = true; break } }
            if (count == null) t.indexOfFirst { it.low == "ticket" || it.low == "seat" }.takeIf { it > 0 && (0 until it).any { j -> t[j].low == "a" || t[j].low == "one" || t[j].low == "me" } }?.let { count = 1 }
            var i = 0
            while (i < t.size) {
                if (used[i]) { i++; continue }
                val lead = t[i].low in setOf("at", "around", "by", "about"); val from = if (lead) i + 1 else i; val d = Times.date(t, from, now.toLocalDate())
                val c = if (used.getOrElse(from) { true }) null else Times.clock(t, from)?.takeIf { h -> h.end > from + 1 || t[from].low.contains(':') || lead && t[from].low.toIntOrNull() in 1..12 || t.getOrNull(h.end)?.low == "show" }
                if (c != null && time == null) { val text = goal.substring(t[from].start, t[c.end - 1].end); loose = !Regex("(?i)\\d\\s*[ap]\\.?\\s?m?\\b|\\b(?:1[3-9]|2[0-3])[:. ]").containsMatchIn(text); time = clock(text) ?: runCatching { Times.settle(c.value, now, date, Purpose.DO) }.getOrNull(); for (k in i until c.end) used[k] = true; i = c.end; continue }
                if (d != null && date == null && !(d.end == from + 1 && t[from].isNumber)) { date = d.value; for (k in (if (i > 0 && t[i - 1].low == "on") i - 1 else i) until d.end) used[k] = true; i = d.end; continue }
                PARTS[t[i].low]?.let { part = it; used[i] = true }
                if (t[i].low == "tonight") { date = now.toLocalDate(); part = PARTS["night"]; used[i] = true }
                i++
            }
            // "... at AMB Cinemas Kapali", up to where something else begins.
            var place: String? = null
            for (k in t.indices) if (!used[k] && t[k].low in setOf("at", "in", "near") && k > 0) {
                var e = k + 1; while (e < t.size && !used[e] && t[e].low !in setOf("on", "for", "at", "with", "from", "by", "if", "and", "in", "show", "around", "please", "then", "tomorrow", "to")) e++
                val said = t.subList(k + 1, e).dropWhile { it.low in setOf("the", "a") }; if (said.isEmpty() || said.all { it.low in OPTIONS }) continue
                place = said.joinToString(" ") { it.low }; for (x in k until e) used[x] = true; break
            }
            val left = t.indices.filter { !used[it] }.map { t[it].low }; val extras = left.filter { it in OPTIONS }
            // For food, a number stands right before what is meant: "2 masala dosas".
            val rest = left.filter { it !in OPTIONS && it !in VERBS }.toMutableList(); if (count == null && rest.isNotEmpty()) (rest[0].toIntOrNull() ?: NUMBERS[rest[0]])?.takeIf { it in 1..20 && rest.size > 1 }?.let { count = it; rest.removeAt(0) }
            val list = if (BUYS.containsMatchIn(plain) && date == null && time == null && part == null && place == null && !JUDGES.containsMatchIn(plain)) basket(goal, t) { false } else emptyList()
            if (list.size > 1 || (list.singleOrNull()?.n ?: 1) > 1) return Wants(list[0].name, null, null, null, null, list.singleOrNull()?.n, extras, false, false, list)
            val several = Regex("\\band\\b").containsMatchIn(plain) && rest.isNotEmpty() && plain.substringAfter(" and ").split(' ').any { it in rest } && plain.substringBefore(" and ").split(' ').any { it in rest }
            return Wants(rest.joinToString(" ").takeIf { it.length > 1 && rest.size <= 6 && !several }, place, date, time, part.takeIf { time == null }, count, extras, JUDGES.containsMatchIn(plain) || several, loose && time != null)
        }

        /** "02:00 PM" and "2.30 pm", as they stand on buttons and in sentences. */
        fun clock(s: String): LocalTime? {
            val m = Regex("(?i)^\\W*(\\d{1,2})(?:[:. ](\\d{2}))?\\s*([ap])?\\.?\\s?(?:m\\b)?").find(s.trim()) ?: return null; if (m.groupValues[2].isEmpty() && m.groupValues[3].isEmpty()) return null
            var h = m.groupValues[1].toInt(); val min = m.groupValues[2].ifEmpty { "0" }.toInt(); if (h > 23 || min > 59) return null
            when (m.groupValues[3].lowercase()) { "p" -> if (h < 12) h += 12; "a" -> if (h == 12) h = 0; else -> Unit }; return LocalTime.of(h, min)
        }
    }
}

/**
 * Takes the steps in an app that nobody has to think about: the film that was named, the day, the time under the right
 * cinema, how many, and the button that leads on. It knows no app. It only knows what was asked for, and looks for that on
 * the screen, wherever it stands. Whatever isn't plain is left to FreeAI, and so is every page where a step led nowhere.
 */
class Pilot(goal: String, app: String, private val now: LocalDateTime, /** What is wanted, if that is known already. */ given: Wants? = null, /** Who was at it before. What was chosen then and still holds is known. */ before: Pilot? = null) {
    val wants = given ?: Wants.of(goal, app, now)
    /** Whether this is a job she can help with at all. */
    val able = wants.thing != null && !wants.judged && (given != null || GETS.containsMatchIn(Names.plain(goal)))
    /** One step, what it is for, and what to tell. */
    class Move(val wish: Wish, val why: String) {
        /** What was named stands there. Anything else is the next best thing, and on a page that is still filling up the best may be about to come. */
        val sure: Boolean get() = why.endsWith("is what was asked for") || wish is Wish.Tap && CLEAR.containsMatchIn(why)
        private companion object { val CLEAR = Regex("^\\d{1,2}[:.]\\d{2}.{0,8} at \\S") }
    }
    private class Was(val settled: Set<String>, val tried: Set<String>, val looked: Set<String>, val picks: Map<String, String>, val got: Map<String, Int>, val last: String?, val adding: String?)
    private var was: Was? = null
    /** Takes the last move back, as if she had never looked. */
    fun undo() { val w = was ?: return; fun <T> MutableSet<T>.back(x: Set<T>) { clear(); addAll(x) }; settled.back(w.settled); tried.back(w.tried); looked.back(w.looked); picks.clear(); picks.putAll(w.picks); got.clear(); got.putAll(w.got); last = w.last; adding = w.adding; was = null }

    /** A cab: the destination is what it is about, and which car it will be is chosen by whoever sits in it. */
    val cab: Boolean get() = ride
    private val ride = RIDE.containsMatchIn(Names.plain("$goal $app"))
    private val kept = HashSet<String>(); private val looked = HashSet<String>(); private val settled = HashSet<String>(); private val tried = HashSet<String>(); private val picks = LinkedHashMap<String, String>(); private var last: String? = null
    private fun plain(s: String) = Names.plain(s).replace(Regex("\\b(\\d) (dx?)\\b"), "$1$2")

    /** What came of the last step. One that changed nothing isn't repeated, and what it was to settle is open again. */
    fun came(moved: Boolean) { if (!moved) { last?.let { k -> settled.remove(k.substringBefore('|')) }; adding?.takeIf { last?.startsWith("on|${plain(it)} ") == true }?.let { got[it] = (got[it] ?: 1) - 1 } }; last = null }
    /** FreeAI did something in between. What it pressed may have been one of the things that were wanted. */
    fun other(label: String) { val w = wants; if (w.thing != null && covers(w.thing, label)) settle("thing", label); Wants.clock(label)?.takeIf { label.length <= 40 && Regex("\\d[:.]\\d|(?i)\\d\\s?[ap]m").containsMatchIn(label) }?.let { t -> if (w.time == t || w.part?.contains(t) == true || w.time == null && w.part == null || "time" in settled) settle("time", label) }; if (w.date != null && label.length < 26 && DAYS.containsMatchIn(label) && Regex("\\b0?${w.date.dayOfMonth}\\b").containsMatchIn(label)) settle("date", label.replace(",", "")); if (w.count != null && plain(label) == "${w.count}") settle("count", label) }

    private fun settle(k: String, label: String) { settled += k; picks[k] = label.replace('\n', ' ').trim() }
    init {
        if (before != null && before.wants.thing == wants.thing) for ((k, v) in before.picks) if (when (k) { "thing", "version" -> true; "place" -> before.wants.place == wants.place; "time" -> before.wants.time == wants.time && before.wants.part == wants.part && before.wants.place == wants.place; "date" -> before.wants.date == wants.date; else -> false }) { picks[k] = v; kept += k }
    }
    private fun move(s: Scene, k: String, label: String, w: Wish, why: String): Move? {
        val key = "$k|${plain(label).take(40)}|${s.words.take(6).hashCode()}"; if (!tried.add(key)) return null
        last = key; if (k != "on" && k != "away" && k != "find" && k != "look") settle(k, label); return Move(w, why)
    }

    /** The next step on [s], or null when somebody has to think about it. */
    fun next(s: Scene): Move? {
        if (!able) return null
        was = Was(settled.toSet(), tried.toSet(), looked.toSet(), LinkedHashMap(picks), HashMap(got), last, adding)
        // What was settled before the change still is, unless the app stands at its front door again.
        if (kept.isNotEmpty()) { if (!s.front) settled += kept; kept.clear() }
        val can = s.nodes.filter { s.visible(it) && it.enabled && !it.editable && !it.password && s.touchable(it).let { t -> t.clickable && t.enabled } && s.name(it).length in 1..140 && !Scene.advert(s.name(it)) }.distinctBy { s.touchable(it).at to plain(s.name(it)) }
        val lines = s.nodes.filter { s.visible(it) && it.text.isNotBlank() && !it.password }.sortedBy { it.box.top }

        if (wants.thing != null && wants.basket.isEmpty() && "thing" !in settled) titled(s, can)?.let { settle("thing", it) }
        if (ride && "thing" in settled) can.firstOrNull { RIDES.containsMatchIn(plain(s.name(it))) }?.let { go ->
            val fare = lines.map { it.text.trim() }.filter { Regex("^₹\\s?[\\d,.]+$").matches(it) }.minByOrNull { it.filter { c -> c.isDigit() || c == '.' }.toFloatOrNull() ?: 9e9f }
            return Move(Wish.Done("Rides to ${(picks["thing"] ?: wants.thing.orEmpty()).substringBefore(',')}${fare?.let { " from $it" }.orEmpty()}. Which car it will be is yours to choose, and “${s.name(go).replace('\n', ' ').take(40)}” is yours to press."), "The destination is set") }
        // At the till, with everything chosen: from here on it is the person's.
        can.firstOrNull { Guard.spends(s.name(it), s.app) }?.let { pay -> if (open().isEmpty() || open() == setOf("count") && "seats" in settled) return Move(Wish.Done(told(s, s.name(pay))), "Everything is chosen") }

        // One button is one show, however many words it has. A page that still says "Book tickets" has none yet: its times are how long the trailers are.
        // And the front door has none either: "3:45 PM" there belongs to an old booking.
        val times = if (s.front || can.any { plain(s.name(it)).let { w -> w in LEADS || RESUMES.matches(w) } }) emptyList() else can.filter { n -> s.name(n).length <= 40 && Wants.clock(s.name(n)) != null && Regex("\\d[:.]\\d|(?i)\\d\\s?[ap]m").containsMatchIn(s.name(n)) }.groupBy { s.touchable(it).at }.values.map { g -> g.maxBy { s.name(it).length } }
        val timed = times.isNotEmpty() && "time" !in settled && (wants.time != null || wants.part != null)
        // Seats in another cinema are worse than none. The name of the hall stands at the top.
        if (wants.place != null && "place" !in settled && SeatList.read(s).size >= 12 && lines.any { it.box.y < s.height / 6 && it.text.count(Char::isLetter) > 8 } && lines.none { it.box.y < s.height / 4 && covers(wants.place, it.text) } && tried.add("hall|" + s.words.take(4).hashCode())) return Move(Wish.Press(Key.BACK), "This is another cinema")
        // The hall is open already, and other shows stand above it. Changing the show comes first, because it empties the seats.
        if (timed && SeatList.read(s).size >= 12) return time(s, times, lines) ?: sideways(s, times) ?: which(s, times, lines)
        seats(s)?.let { return it }
        day(s, can)?.let { return it.takeIf { it.why.isNotEmpty() } }
        // Another day was asked for, and the row of days isn't there yet. The shows that are would be today's.
        if ((timed || times.size >= 2) && wants.date != null && wants.date != now.toLocalDate() && "date" !in settled && tried.add("days")) return Move(Wish.Wait(1), "Waits for the days")
        if (timed) return time(s, times, lines) ?: sideways(s, times) ?: which(s, times, lines)
        // Whoever opened a hall has chosen its show.
        if (times.size >= 2 && "time" !in settled && SeatList.read(s).size < 12) return which(s, times, lines)

        if (wants.basket.isNotEmpty() && "thing" !in settled) return fill(s, can)
        many(s, can)?.let { return it }
        thing(s, can)?.let { return it }
        for (x in wants.extras) if (x !in settled) option(s, can, lines, x)?.let { return it }
        version(s, can, lines)?.let { return it }
        return onward(s, can)
    }

    /** What was asked for and isn't chosen yet. */
    private fun open() = buildSet { if (wants.thing != null && "thing" !in settled) add("thing"); if ((wants.time != null || wants.part != null) && "time" !in settled) add("time"); if (wants.count != null && "count" !in settled && "seats" !in settled) add("count"); wants.extras.filterTo(this) { it !in settled } }

    /** A place is looked for again once another day or another format is on the page. */
    private fun where(place: String) = "$place|${picks["date"]}|${picks["version"]}"

    /** Whether [label] is what was meant by [want]: every word of it is there, perhaps with one letter off. */
    private fun covers(want: String, label: String): Boolean { val have = plain(label).split(' '); return plain(want).split(' ').all { w -> have.any { h -> h == w || w.length > 3 && (h.removeSuffix("s") == w.removeSuffix("s") || h.length > 3 && Names.distance(h, w, 1) <= 1) } } }

    // ---- What was asked for ----

    private fun thing(s: Scene, can: List<Node>): Move? {
        val want = wants.thing ?: return null; if ("thing" in settled) return null
        // "ADD" beside the dish. Its own row says what it adds.
        val adds = can.filter { plain(s.name(it)).let { n -> n in ADDS || n.startsWith("add ") && covers(want, n) } }
        if (adds.isNotEmpty()) { val hit = adds.map { it to row(s, it) }.filter { (_, r) -> r != null && covers(want, r) }; val best = hit.minByOrNull { (_, r) -> plain(r!!).length }
            if (best != null && hit.count { (_, r) -> plain(r!!) == plain(best.second!!) } == 1 && (wants.count ?: 1) == 1) return move(s, "thing", best.second!!, Wish.Tap(best.first.at), "${best.second} is what was asked for") else if (hit.isNotEmpty()) return null }
        // The card of an old booking names the film as well, but with its own cinema and day. Whether that one fits is decided below.
        val old = can.filter { RESUMES.matches(plain(s.name(it))) }
        val hits = can.filter { covers(want, s.name(it).substringBefore('\n').take(80)) && it.role != Role.TAB && old.none { b -> abs(b.box.y - it.box.y) < s.height * 18 / 100 } }.distinctBy { s.touchable(it).at }
        // Several that fit are a question of taste, unless one of them says exactly that.
        val one = hits.singleOrNull() ?: hits.filter { plain(s.name(it).substringBefore('\n')) == plain(want) }.singleOrNull() ?: hits.map { plain(s.name(it).substringBefore('\n').substringBefore(',')) }.distinct().singleOrNull()?.let { hits.first() }
        // The list of places begins with the likeliest.
        if (ride && one == null) hits.filter { it.box.top > (s.searchBox?.box?.bottom ?: 0) }.minByOrNull { it.box.top }?.let { return move(s, "thing", s.name(it).substringBefore('\n').take(60), Wish.Tap(it.at), "${Names.short(s.name(it))} is where it goes") }
        if (one != null) return move(s, "thing", s.name(one).substringBefore('\n').take(60), Wish.Tap(one.at), "${Names.short(s.name(one))} is what was asked for")
        if (hits.isNotEmpty()) return null
        resume(s, can)?.let { return it }
        s.searchBox?.let { b -> if (!covers(want, b.text.ifBlank { "-" })) return move(s, "look", "box", Wish.Type(b.at, want, true), "Looks for $want") }
        s.glass()?.let { g -> return move(s, "look", s.name(g), Wish.Tap(g.at), "Opens the search") }
        return null
    }

    private val got = HashMap<String, Int>(); private var adding: String? = null; private val names = HashMap<String, String>()
    /** Puts one thing after the other into the basket, as often as it was asked for, and looks for those that aren't on the page. */
    private fun fill(s: Scene, can: List<Node>): Move? {
        // A sheet with sizes and extras came up. Its own button puts the thing in, unless something has to be chosen first.
        val adds = can.filter { plain(s.name(it)) in ADDS }
        can.filter { n -> SHEET.containsMatchIn(plain(s.name(n))) && s.touchable(n).box.let { it.width > s.width * 35 / 100 && it.y > s.height / 2 } }.singleOrNull()?.takeIf { adding != null && adds.size <= 1 }?.let { b ->
            if (s.nodes.any { s.visible(it) && it.role == Role.OPTION && it.enabled } && s.nodes.none { s.visible(it) && it.role == Role.OPTION && (it.checked || it.selected) }) return null
            return move(s, "on", s.name(b), Wish.Tap(b.at), "Puts it in") }
        val x = wants.basket.firstOrNull { (got[it.name] ?: 0) < it.n } ?: run { settle("thing", wants.basket.joinToString(", ") { it.name }); settle("count", ""); return onward(s, can) }
        val have = got[x.name] ?: 0
        fun beside(from: List<Node>) = from.map { it to row(s, it) }.filter { (_, r) -> r != null && covers(x.name, r) }.let { hit -> hit.minByOrNull { (_, r) -> plain(r!!).length }?.takeIf { b -> hit.count { (_, r) -> plain(r!!) == plain(b.second!!) } == 1 } }
        val hit = (if (have > 0) beside(can.filter { n -> s.name(n).trim().let { it == "+" || plain(it) in PLUS } }) else null) ?: beside(adds)
        if (hit != null) { val (b, r) = hit; got[x.name] = have + 1; adding = x.name; names[x.name] = r!!.trim(); return move(s, "on", "${x.name} ${have + 1}", Wish.Tap(b.at), if (x.n > 1) "$r, ${have + 1} of ${x.n}" else "$r is what was asked for") ?: run { got[x.name] = have; null } }
        if (have > 0) return null
        s.searchBox?.let { b -> if (!covers(x.name, b.text.ifBlank { "-" })) return move(s, "look", x.name, Wish.Type(b.at, x.name, true), "Looks for ${x.name}") }
        s.glass()?.let { g -> return move(s, "look", s.name(g) + x.name, Wish.Tap(g.at), "Opens the search") }
        return if (s.scrolls && looked.add(x.name)) Move(Wish.Find(x.name), "Looks for ${x.name}") else null
    }

    /** What this page is about, if that is what was asked for: it stands at the top and leads nowhere, so it was chosen on the way here. The front door is about nothing yet. */
    private fun titled(s: Scene, can: List<Node>): String? {
        val want = wants.thing!!; if (s.front || !s.searchBox?.text.isNullOrBlank() || can.any { covers(want, s.name(it).substringBefore('\n').take(80)) && it.role != Role.TAB }) return null
        return s.nodes.firstOrNull { n -> s.visible(n) && n.text.isNotBlank() && n.text.length < 60 && n.box.y < s.height * 45 / 100 && covers(want, n.text) }?.text?.substringBefore('\n')
    }

    /** "Pick up where you left off": the same film, the same cinema and the same day, begun some other time. The show can still be changed in the hall. */
    private fun resume(s: Scene, can: List<Node>): Move? {
        val b = can.filter { RESUMES.matches(plain(s.name(it))) }.singleOrNull() ?: return null
        val said = s.nodes.filter { s.visible(it) && it.at != b.at && abs(it.box.y - b.box.y) < s.height * 18 / 100 }.joinToString(" ") { s.name(it) }
        if (!covers(wants.thing!!, said) || wants.place != null && !covers(wants.place, said) || wants.date != null && !Regex("\\b0?${wants.date.dayOfMonth}(?:st|nd|rd|th)?\\b").containsMatchIn(said)) return null
        return move(s, "on", s.name(b), Wish.Tap(b.at), "This booking was begun before")
    }

    /** The words that go with a button in a list: those in its own row, or right above it. */
    private fun row(s: Scene, n: Node): String? = s.nodes.filter { it.at != n.at && s.visible(it) && it.text.count(Char::isLetter) >= 3 && it.text.length < 90 && plain(it.text) !in ADDS && !it.clickable && (it.box.bottom > n.box.top - n.box.height && it.box.top < n.box.bottom) && it.box.left < n.box.right }
        .minByOrNull { abs(it.box.y - n.box.y) + abs(it.box.x - n.box.x) / 6 + if (Regex("₹|\\brs\\b|\\d+ ?(?:min|km|cal|ratings)").containsMatchIn(it.text.lowercase()) && it.text.count(Char::isLetter) < 6) 400 else 0 }?.text?.substringBefore('\n')

    /** "English 3D" over some times: a format, and not the name of a place. */
    private fun format(line: String) = plain(line).split(' ').let { w -> w.size <= 7 && (w[0] in Wants.LANGUAGES || w[0] in Wants.FORMATS) }
    /** Everything that stands over [n] down from the group before it: the name of the cinema over its times. One cinema may have several rows of them, each under its own format. */
    private fun heads(n: Node, lines: List<Node>, alike: List<Node>): List<String> {
        val same = alike.map { it.at }.toSet(); val out = ArrayList<String>()
        for (x in lines.asReversed()) { if (x.box.bottom > n.box.top + 6 || x.at == n.at) continue; if (x.at in same || alike.any { it.box.holds(x.box) }) { if (out.any { !format(it) }) break else continue }; out += x.text; if (out.size > 8) break }
        return out
    }

    private fun time(s: Scene, times: List<Node>, lines: List<Node>): Move? {
        val fits = times.filter { n -> Wants.clock(s.name(n)).let { t -> if (wants.time != null) t == wants.time else t!! in wants.part!! } }
            // "At 9:30" is the evening, if there is only one in the evening.
            .ifEmpty { if (wants.loose) times.filter { Wants.clock(s.name(it)) == wants.time!!.plusHours(12) } else emptyList() }
        val place = wants.place
        if (place == null) return (if (wants.time != null) fits.singleOrNull() else fits.firstOrNull()?.takeIf { f -> times.all { heads(it, lines, times).firstOrNull() == heads(f, lines, times).firstOrNull() } })?.let { move(s, "time", s.name(it), Wish.Tap(it.at), "${s.name(it)} is the time") }
        val here = fits.filter { n -> heads(n, lines, times).any { covers(place, it) } }
        here.firstOrNull()?.let { n -> val over = heads(n, lines, times); over.firstOrNull(::format)?.let { picks["version"] = it.trim() }; settle("place", over.first { covers(place, it) }); return move(s, "time", s.name(n), Wish.Tap(n.at), "${s.name(n)} at ${picks["place"]}") }
        // The page is about this one cinema only.
        if (fits.size == 1 && lines.any { it.box.y < s.height / 4 && covers(place, it.text) }) return move(s, "time", s.name(fits[0]), Wish.Tap(fits[0].at), "${s.name(fits[0])} is the time")
        // It is further down. If the place is in sight and that time isn't, somebody has to decide what to do instead.
        if (lines.none { covers(place, it.text) } && s.scrolls && looked.add(where(place))) return move(s, "find", place, Wish.Find(place), "Looks for $place")
        return null
    }

    /** A row of times that goes on to the side: the evening is often out of sight. */
    private fun sideways(s: Scene, times: List<Node>): Move? {
        val row = times.groupBy { it.box.y / 24 }.values.maxByOrNull { it.size }?.sortedBy { it.box.left } ?: return null; if (row.size < 2) return null
        val strip = s.nodes.filter { it.scrollable && s.visible(it) && it.box.height < s.height / 4 && row.all { t -> it.box.holds(t.box) } }.minByOrNull { it.box.height } ?: return null
        val want = wants.time ?: wants.part?.start ?: return null; val seen = row.mapNotNull { Wants.clock(s.name(it)) }; val later = seen.all { it < want }; if (!later && !seen.all { it > want } || !tried.add("side|" + s.name(row.last())) || tried.count { it.startsWith("side|") } > 5) return null
        return Move(Wish.Scroll(if (later) Way.RIGHT else Way.LEFT, strip.at), if (later) "Looks at the later shows" else "Looks at the earlier shows")
    }

    /** No time was named, there is none like that, or more than one cinema has it. Whoever wants to go knows best, and that takes one tap instead of a guess. */
    private fun which(s: Scene, times: List<Node>, lines: List<Node>): Move? {
        val place = wants.place; val gone = place != null && lines.none { covers(place, it.text) }
        if (gone && s.scrolls && looked.add(where(place!!))) return Move(Wish.Find(place), "Looks for $place")
        if (!tried.add("which|" + times.joinToString { s.name(it) }.hashCode())) return null
        val here = if (place == null) times else times.filter { n -> heads(n, lines, times).any { covers(place, it) } }.ifEmpty { times }
        val same = if (wants.time == null) emptyList() else here.filter { Wants.clock(s.name(it)) == wants.time }; val list = same.ifEmpty { here }.take(8); if (list.size < 2) return null
        fun head(n: Node) = heads(n, lines, times).let { l -> l.firstOrNull { place != null && covers(place, it) } ?: l.firstOrNull() }
        val at = list.map(::head).distinct().singleOrNull(); val hour = wants.time?.let(Say::time)
        val ask = if (gone) "${place!!.replaceFirstChar(Char::uppercase)} isn’t here. Which show instead?" else if (same.isNotEmpty()) "$hour, but where?" else (if (hour != null) "No $hour show${at?.let { " at ${Names.short(it, 28)}" }.orEmpty()}. Which one?" else "Which show${at?.let { " at ${Names.short(it, 28)}" }.orEmpty()}?")
        return Move(Wish.Choose(ask, list.map { n -> Triple(n.at, s.name(n).replace('\n', ' ').trim(), if (at == null) head(n) else null) }.distinctBy { it.second to it.third }), "Only you know which").also { if (at != null && !gone) picks["place"] = at }
    }

    /** What the person chose, and what it stands under. */
    fun chose(what: String, label: String, under: String?) { settle(what, label); if (under != null) picks["place"] = under.trim() }

    /** A strip of days. Empty words mean that somebody has to look at it. */
    private fun day(s: Scene, can: List<Node>): Move? {
        val want = wants.date ?: return null; if ("date" in settled) return null
        fun number(n: Node) = Regex("(?<!\\d)(\\d{1,2})(?!\\d|[:.]\\d)").find(s.name(n))?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..31 && s.name(n).length < 26 && Wants.clock(s.name(n)).let { c -> c == null || !Regex("(?i)[ap]m|:").containsMatchIn(s.name(n)) } }
        // "THU", "24" and "DEC" are often written into one button each on their own as well. The button counts once.
        val dated = can.filter { n -> number(n) != null }.groupBy { s.touchable(it).at }.values.map { g -> g.maxBy { s.name(it).length } }.groupBy { it.box.y / 20 }.values.firstOrNull { g -> g.size >= 3 && g.sortedBy { it.box.x }.zipWithNext().count { (a, b) -> number(b)!! == number(a)!! + 1 || number(b) == 1 } >= g.size - 2 && (g.any { DAYS.containsMatchIn(s.name(it)) } || s.nodes.any { s.visible(it) && DAYS.containsMatchIn(it.text) && abs(it.box.y - g[0].box.y) < s.height / 12 }) }
            ?: return if (want == now.toLocalDate()) { settle("date", "today"); null } else null
        val hit = dated.firstOrNull { number(it) == want.dayOfMonth } ?: return Move(Wish.Look, "")
        if (hit.selected || hit.checked || s.touchable(hit).selected) { settle("date", s.name(hit)); return null }
        return move(s, "date", want.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + want.dayOfMonth, Wish.Tap(hit.at), "The day that was asked for") ?: Move(Wish.Look, "")
    }

    private fun many(s: Scene, can: List<Node>): Move? {
        val n = wants.count ?: return null; if ("count" in settled) return null
        s.nodes.firstOrNull { s.visible(it) && it.value != null && it.places >= n }?.let { b -> val at = Math.round(b.value!! * (b.places - 1)) + 1; if (at == n) { settle("count", "$n"); return null }; return move(s, "count", "$n", Wish.Slide(b.at, n, false), "$n were asked for") }
        val row = can.filter { s.name(it).trim().toIntOrNull() in 1..20 }; if (row.size < 4 || (1..4).any { k -> row.none { s.name(it).trim() == "$k" } }) return null
        val hit = row.firstOrNull { s.name(it).trim() == "$n" } ?: return null
        if (hit.selected || hit.checked) { settle("count", "$n"); return null }
        return move(s, "count", "$n", Wish.Tap(hit.at), "$n were asked for")
    }

    /** A hall whose seats all have names, or one that is only a picture once it is clear that it must be the hall. Which ones are good is worked out elsewhere, without anybody's help. */
    private fun seats(s: Scene): Move? {
        val n = wants.count ?: return null; if ("seats" in settled) return null
        // Some draw the hall and tell Android nothing about it. Then most of the page seems empty, right after the show and the number were chosen.
        val drawn = "count" in settled && ("time" in settled || "place" in settled) && s.words.size <= 12 && (s.canvas != null || (s.clearing?.height ?: 0) > s.height * 45 / 100)
        if (SeatList.read(s).size < 12 && !drawn) return null
        // "4 Tickets" above the hall is where the number is changed.
        s.nodes.firstOrNull { b -> s.visible(b) && b.enabled && s.touchable(b).clickable && COUNTS.matchEntire(s.name(b).trim())?.groupValues?.get(1)?.toInt().let { it != null && it != n } }?.let { b -> move(s, "on", "to $n", Wish.Tap(b.at), "$n were asked for")?.let { return it } }
        return move(s, "seats", "$n seats", Wish.Seats(n, wants.extras.filter { it == "recliner" || it == "premium" }.joinToString(" ")), "Chooses $n good seats")
    }

    /** "Telugu", "3D", "large": a choice that goes by that very word, under the right heading if there are several. */
    private fun option(s: Scene, can: List<Node>, lines: List<Node>, x: String): Move? {
        val hits = can.filter { n -> plain(s.name(n)).split(' ').let { w -> w.size <= 4 && x in w } }
        // "Telugu" may be the heading and "2D" the button under it.
        val others = wants.extras.filter { it != x }
        val best = hits.filter { n -> val h = (heads(n, lines, can) + s.name(n)).joinToString(" ") { plain(it) }; others.all { o -> can.none { o in plain(s.name(it)).split(' ') } && lines.none { o in plain(it.text).split(' ') } || " $o " in " $h " } }
        val one = best.singleOrNull() ?: best.filter { plain(s.name(it)) == x }.singleOrNull() ?: return null
        if (one.checked || one.selected) { settle(x, s.name(one)); return null }
        return move(s, x, s.name(one), Wish.Tap(one.at), "${s.name(one)} was asked for")
    }

    /** "Select language and format", and nobody said which: the plain one in the language that stands first. It is told at the end, and a word changes it. */
    private fun version(s: Scene, can: List<Node>, lines: List<Node>): Move? {
        if ("version" in settled || wants.extras.any { it in Wants.LANGUAGES || it in Wants.FORMATS } || s.words.none { ASKS.containsMatchIn(it) }) return null
        val chips = can.filter { n -> plain(s.name(n)).split(' ').let { w -> w.size <= 4 && w.all { it in Wants.LANGUAGES || it in Wants.FORMATS || it == "atmos" } } }.sortedWith(compareBy({ it.box.top / 24 }, { it.box.left })); val first = chips.firstOrNull() ?: return null
        val over = heads(first, lines, can).firstOrNull { h -> plain(h).split(' ').any { it in Wants.LANGUAGES } }; val group = chips.filter { heads(it, lines, can).contains(over) || over == null }; val one = group.firstOrNull { plain(s.name(it)).split(' ').let { w -> "2d" in w && "imax" !in w && "4dx" !in w } } ?: first
        // A cinema was named, and it may show the film in only one of them. With all of them on the page, none is missed.
        if (wants.place != null) can.filter { n -> plain(s.name(n)).let { it == "select all" || it == "all" || it == "all formats" } }.filter { n -> over == null || heads(n, lines, can).any { it == over } }.minByOrNull { abs(it.box.y - first.box.y) }?.let { all -> return move(s, "version", over?.lowercase()?.replaceFirstChar(Char::uppercase) ?: "all formats", Wish.Tap(all.at), "Every format, so no show is missed") }
        return move(s, "version", listOfNotNull(over?.lowercase()?.replaceFirstChar(Char::uppercase), s.name(one)).joinToString(" "), Wish.Tap(one.at), "Nobody said which, so the usual one")
    }

    /** The one button that leads on, as long as nothing on the page waits to be chosen. */
    private fun onward(s: Scene, can: List<Node>): Move? {
        val small = s.words.size < 16
        if (small) can.firstOrNull { plain(s.name(it)) in AWAY }?.let { return move(s, "away", s.name(it), Wish.Tap(it.at), "Puts a notice away") }
        val waits = s.nodes.filter { s.visible(it) && it.role == Role.OPTION && it.enabled }; if (waits.isNotEmpty() && waits.none { it.checked || it.selected }) return null
        val on = can.filter { n -> plain(s.name(n)).let { w -> w in ONWARD || Regex("^(?:view|go to) (?:cart|bag|basket)\\b.*|^add item\\b.*|^continue\\b.{0,12}$").matches(w) } && !Guard.isFinal(s.name(n)) && !Guard.spends(s.name(n), s.app) }.distinctBy { plain(s.name(it)) }
        // Something is chosen, or the page itself is about the thing. A "Continue" in the middle of nowhere isn't hers to press.
        // The page that asks how many seats often says nothing about the film. With the number chosen, there is only one way on.
        if (on.size != 1 || "thing" !in settled && s.words.none { covers(wants.thing!!, it) } && !("count" in settled && "seat" in plain(s.name(on[0])))) return null
        return move(s, "on", s.name(on[0]), Wish.Tap(on[0].at), "${s.name(on[0])} leads on")
    }

    /** What is ready now, in one sentence, from what stood on the buttons. */
    private fun told(s: Scene, pay: String): String {
        val seats = s.words.firstOrNull { Regex("(?i)^(?:seats?:?\\s*)?[A-Z]{1,2}\\d{1,2}(?:\\s*,\\s*[A-Z]{1,2}\\d{1,2})*$").matches(it.trim()) } ?: picks["chosen"]; val n = wants.count
        val what = if (wants.basket.isNotEmpty()) wants.basket.map { "${it.n} × ${names[it.name] ?: it.name}" }.let { l -> if (l.size == 1) l[0] else l.dropLast(1).joinToString(", ") + " and " + l.last() } else (if (n != null && ("seats" in settled || "count" in settled)) "$n ${if ("seats" in settled || wants.time != null) (if (n == 1) "ticket for " else "tickets for ") else ""}" else "") + (picks["thing"] ?: wants.thing.orEmpty()).trim()
        return what.replaceFirstChar(Char::uppercase) + listOfNotNull(picks["version"]?.let { " in $it" }, picks["place"]?.let { " at $it" }, picks["date"]?.takeIf { it != "today" }?.let { ", $it" }, picks["time"]?.let { ", $it" }, seats?.let { ", ${if (it.contains("seat", true)) it else "seats $it"}" }).joinToString("") + ". ${picks["apart"].orEmpty()}Everything is chosen, and “$pay” is yours to press."
    }
    /** Which seats it became. */
    fun seated(names: String, apart: Boolean = false) { picks["chosen"] = names; if (apart) picks["apart"] = "No ${wants.count} seats side by side were free, so these are close together. " else picks.remove("apart") }

    private companion object {
        val RIDE = Regex("\\b(?:uber|ola|rapido|namma yatri|cab|taxi|auto|rickshaw|ride|blusmart|indrive)\\b"); val RIDES = Regex("^(?:choose|confirm|book|request|select)\\b.{0,30}\\b(?:uber|ola|auto|moto|bike|cab|ride|go|premier|xl|sedan|mini|prime|suv|car|pick ?up|comfort|electric|rickshaw|rapido)\\b|^(?:book|request) now$")
        val LEADS = setOf("book tickets", "book ticket", "book now", "see showtimes", "view showtimes", "view shows", "showtimes")
        val RESUMES = Regex("^(?:resume|continue|finish|complete)(?: your)? (?:booking|order|purchase)$")
        val COUNTS = Regex("(?i)^(\\d{1,2}) (?:tickets?|seats?)$")
        val GETS = Regex("\\b(?:book|order|buy|get|need|want|reserve|purchase|tickets?|seats?|mangwa|mangao|manga|mangwao|kharido|chahiye|kavali|teppinchu|konu)\\b")
        val ADDS = setOf("add", "add to cart", "add item", "add to bag", "add to basket"); val PLUS = setOf("plus", "increase", "increase quantity", "add one more", "add one", "increment", "increase count", "plus one"); val SHEET = Regex("^(?:add item|add to cart|add to bag|add to basket|update item)\\b")
        val ASKS = Regex("(?i)\\b(?:select|choose|pick)\\b.*\\b(?:language|format|version)s?\\b")
        val AWAY = setOf("not now", "skip", "maybe later", "no thanks", "later", "dismiss", "got it", "skip for now", "remind me later", "not interested")
        val ONWARD = setOf("book tickets", "book ticket", "select seats", "choose seats", "pick seats", "select seat", "view seats", "continue", "next", "proceed", "done", "confirm selection", "confirm seats", "apply", "proceed to seats", "proceed to select seats", "see showtimes", "view showtimes", "view shows", "view cart", "go to cart", "view bag")
        val DAYS = Regex("(?i)\\b(?:mon|tue|wed|thu|fri|sat|sun|today|tomorrow|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\b")
    }
}
