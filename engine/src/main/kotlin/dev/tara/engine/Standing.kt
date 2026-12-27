package dev.tara.engine

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** What can be done with something she does by herself. */
@Serializable enum class PlanOp { SHOW, OFF, ON, DROP, /** It is to happen at another time. */ MOVE }

/** Something she does without being asked each time: a routine, a rule with an occasion, a reminder, or a step set for later. */
class Plan(
    val id: String, val name: String, val acts: List<Act>, val trigger: Trigger? = null,
    /** When it comes next, for what the clock holds. */
    val at: LocalDateTime? = null, val days: Set<Int> = emptySet(), /** Seconds between two times, for "every two hours". */ val every: Long? = null, val on: Boolean = true, val made: Long = 0,
    /** It is a task of the clock, and not on the shelf with the routines. */
    val task: Boolean = false,
) {
    /** What comes down to in the end, whatever it depends on. */
    val deeds: List<Act> get() = open(acts)
    /** To the person it is a reminder, however it was made. */
    val reminds: Boolean get() = deeds.any { it is Act.Remind }
    val rings: Boolean get() = deeds.any { it is Act.Remind && it.ring }
    /** Whether it can happen on [d]. What waits for an occasion can happen on any day. */
    fun on(d: LocalDate): Boolean { val w = (trigger as? Trigger.At)?.days ?: days; return if (trigger != null && trigger !is Trigger.At || every != null) true else if (w.isNotEmpty()) d.dayOfWeek.value in w else at?.toLocalDate() == d }

    companion object {
        fun of(r: Routine) = Plan(r.id, r.name, r.acts, r.trigger, on = r.on, made = r.made)
        private fun open(l: List<Act>): List<Act> = l.flatMap { a -> when (a) { is Act.Either -> open(a.then + a.other); is Act.Later -> open(a.acts); is Act.Briefly -> listOf(a.act); else -> listOf(a) } }
    }
}

/**
 * "Stop reminding me about the umbrella", "delete my morning routine", "I don't need the water reminder any more". Nobody
 * remembers what a rule was called, or whether it was a rule at all. So the words are held against everything that is there:
 * its name, what it does, when it happens. Words count that mean nearly the same, because the table of words she reads with
 * knows that a pill is medicine.
 */
object Standing {
    private const val LEAD = "(?:(?:please|can you|could you|will you|would you|hey|ok|okay|tara|now|just|then|actually|so|and|well|no) )*"
    private val kind = Regex("\\b(?:routines?|rules?|automations?|reminders?|skills?|scheduled (?:tasks?|messages?|things?)|price (?:watch(?:es)?|alerts?|alarms?))\\b")
    private val reminder = Regex("\\breminders?\\b"); private val alarm = Regex("\\balarms?\\b"); private val several = Regex("\\b(?:routines|rules|automations|reminders|skills|tasks|messages|things|watches|alerts|alarms)\\b")
    private val every = Regex("\\b(?:all|every (?:single )?(?:one|routine|rule|reminder|automation)|everything|each (?:one|routine|rule|reminder)|saare|sab|anni)\\b")
    private val newest = Regex("\\b(?:last|latest|newest|that|this|it|recent|just (?:made|set|created|added|now))\\b")

    private val drop = Regex("\\b(?:delete|remove|erase|cancel|scrap|discard|trash|get rid of|throw (?:away|out)|take (?:away|out|down|off)|forget(?: about)?|drop|clear (?=all|my|the|every|out)|hatao|hata (?:do|de|dena)|nikal (?:do|de)|tees\\w+)\\b")
    private val off = Regex("\\b(?:stop|(?:switch|turn|shut|put)(?:(?: \\w+){0,7}?) off|disable|deactivate|pause|suspend|end|quit|no longer|no more|no need|enough of|off|band|bandh|roko|rok (?:do|de)|nahi chahiye|mat (?:karo|karna))\\b"); private val weak = Regex("\\b(?:dont|do not|never|not|mat|enough)\\b")
    private val on = Regex("\\b(?:(?:switch|turn|put|bring)(?:(?: \\w+){0,7}?) (?:back on|on|back)|start(?:(?: \\w+){1,9}?) again|enable|activate|reactivate|resume|unpause|reinstate|on again|back on|chalu|shuru)\\b")
    /** What is written to somebody, noted or looked up may be about reminders as well, and none of it is hers to carry out. A new wish begins with its time or its occasion. */
    private val dictates = Regex("^$LEAD(?:message|text|whatsapp|tell (?!me\\b|us\\b)|ask|send|write|reply|mail|email|note|remind me (?!of my|about my (?:routines|reminders))|remember|add|search|google|look up|play|call|dial|type|translate|say|draw|post|share|create|learn|teach|compare|every|when|whenever|if|at|on|in|tomorrow|tonight|after|before)\\b|\\b(?:dont|do not|cant|never)(?: \\w+){0,3}? forget\\b|\\bmake sure (?:i|you)\\b")
    private val wonders = Regex("^$LEAD(?:why|what|who|where|which|is|are|was|were|did|does|has|have|should|do i|did i|can i|could i|am i|whats|i (?:always|often|sometimes|usually|keep|forget|forgot|cant|might|may|had|got))\\b"); private val howto = Regex("^$LEAD(?:how (?:do|can|could|should|would|to)|is it possible to|where (?:do|can) i)\\b")
    private val refuse = Regex("^$LEAD(?:dont|do not|never) (?:ever )?(?:delete|remove|cancel|erase|forget|drop|switch off|turn off|stop|disable|pause|touch|change)\\b")
    private val shows = Regex("^$LEAD(?:show|list|see|read|check|view|open|what|whats|which|how many|do i have|have i|did i|are there|is there|any|tell me|give me|let me see|display)\\b|\\b(?:dikhao|batao|chupinchu|do i have|have i (?:set|made|got)|did i (?:set|make))\\b")
    private val herself = Regex("^$LEAD(?:what|which|show me what|tell me what|list what) .{0,30}?\\byou\\b.{0,40}?\\b(?:by yourself|automatically|on your own|by itself|without (?:me )?asking)\\b")
    private val asks = Regex("^$LEAD(?:when|what time|at what time|how often) (?:do|will|are|is|does) .*\\b(?:remind\\w*|routines?|rules?|reminders?)\\b"); private val have = Regex("^$LEAD(?:is there|are there|do i have|have i|did i|any)\\b"); private val moves = Regex("^$LEAD(?:change|move|shift|set|make|push|reschedule|put|bring|postpone|delay) (.+?) (?:to|at|for|until|till) (?=\\S)")
    /** "The shoes thing": whoever says it like that means something of theirs. */
    private val thing = Regex("\\b(?:the|my|that) (?:\\w+ ){1,3}(?:thing|one)\\b"); private val manner = Regex("\\b(?:for good|for ever|forever|completely|permanently|for now|entirely)\\b"); private val lately = setOf("last", "latest", "newest", "recent", "recently", "just", "added")
    /** Something general and nothing of theirs: "a good morning routine for dry skin". */
    private val general = Regex("\\b(?:an?|some|good|best|new|any good|healthy|perfect|ideal|another)\\b(?: \\w+){0,3}? (?:routines?|rules?|reminders?|skills?|automations?)\\b|\\b(?:routines?|rules?|skills?) (?:for|of|to|in|on (?:google|youtube|the internet))\\b")

    /** "Remind", "tell", "wake": she speaks up by herself, and is to leave it. */
    private val nags = Regex("\\b(?:remind(?:ing|s)?|tell(?:ing)?|notif(?:y|ying)|warn(?:ing)?|alert(?:ing)?|nag(?:ging)?|ping(?:ing)?|wak(?:e|ing)|bother(?:ing)?|yaad dil\\w*)\\b")
    /** "Stop reminding me", "you don't have to tell me". With other words in between it is about something else: "stop the music and remind me". */
    private val leave = Regex("\\b(?:stop|quit|enough|dont|do not|never|not|no longer|no need|pause|end)(?: (?:you|need|have|to|want|ever|please|for|with|of|the|all|your|that|always|keep))* (?:remind(?:ing)?|tell(?:ing)?|notify(?:ing)?|warn(?:ing)?|alert(?:ing)?|nag(?:ging)?|ping(?:ing)?|wak(?:e|ing)|bother(?:ing)?) (?:me|us)\\b|\\byaad dil\\w* (?:band|bandh|mat|roko)\\b"); private val truly = Regex("\\b(?:remind\\w*|nag\\w*|yaad dil\\w*)\\b")
    private val looks = Regex("\\b(?:watch|check|look|track|follow|monitor|keep(?:ing)? an eye)(?:ing)?\\b")
    /** It is about what happens again and again, and not about this moment. */
    private val habit = Regex("\\b(?:any ?more|any longer|no longer|every(?:day)?|each|daily|always|automatically|by yourself|on your own|when(?:ever)?|again|at \\d|in the (?:morning|evening|afternoon)|at night|from now on)\\b")

    private val padding = ("the a an my mine your yours this that these those it its of for to at in on by with from about into me i we us you she he is are am was were be been being do does did have has had having will would can could " +
        "should shall may might must need needs want wants please pls now then also too just ok okay hey tara so and or as if when whenever while each any some one ones thing things stuff which who what whats where how here there " +
        "anymore more longer again once ever no yes well actually like let lets got get give make set made named called name saying say says said phone automatically yourself own itself single whole entire anything something myself karo kar do de dena " +
        "wala wali vala vali ka ki ko ke hai set running active turned switched currently upcoming pending saved left still already because since bro yaar bhai today's s t show showing list many scheduled task tasks message messages back").split(' ').toSet()
    private val states = setOf("on", "off", "today", "tomorrow", "active", "running", "all", "everything", "there", "planned", "created", "exist", "every")

    /**
     * What [text] wants of the things in [plans]. Null when it isn't about any of them. [read] is how she understands a sentence otherwise,
     * and [near] says how close two words are in meaning.
     */
    fun asked(text: String, all: () -> List<Plan>, now: LocalDateTime, near: (String, String) -> Float = { a, b -> Sense.own?.near(a, b) ?: 0f }, read: (String) -> Reading): Reading? {
        val p = manner.replace(Names.plain(text), " ").replace(Regex(" {2,}"), " ").trim(); val n = p.split(' ').size; if (n !in 2..26) return null
        // This is asked at every key that is pressed, so whatever has nothing to do with it leaves at once.
        val named = kind.containsMatchIn(p); val op = op(p); if (op == null && !named && !herself.containsMatchIn(p) && !asks.containsMatchIn(p)) return null
        if (dictates.containsMatchIn(p) && !asks.containsMatchIn(p)) return null
        // Somebody who asks how it's done, or wonders about it, hasn't asked for it.
        if (op != null && howto.containsMatchIn(p)) return if (named) Reading(text, listOf(Act.Answer(text, "Just say it", "“Stop reminding me about water”, “delete the umbrella rule”, or “show my reminders” to see them all")), firm = true) else null
        if (op != null && wonders.containsMatchIn(p)) return null
        val plans = all(); val nag = nags.containsMatchIn(p); val book by lazy { Book(plans, now, near) }
        if (herself.containsMatchIn(p)) return show(text, plans)
        if (op == null) {
            // "Move my college routine to nine."
            if (named) moves.find(p)?.let { m -> move(text, m.groupValues[1], book, plans, now)?.let { return it } }
            if (asks.containsMatchIn(p)) return book.best(content(p).filter { !nags.matches(it) && it !in setOf("time", "often") }, plans, .5f)?.let { show(text, it.some) }
            val has = have.containsMatchIn(p); if (!named || !shows.containsMatchIn(p) || !has && general.containsMatchIn(p)) return null
            val some = kinds(p, plans); val rest = content(p).filter { it !in states && it !in DAYS }; val day = day(p, now); if (rest.isEmpty()) return show(text, some.ifEmpty { if (reminder.containsMatchIn(p)) emptyList() else plans }.filter { day == null || it.on(day) })
            // "What does my night routine do?" It has to be one of theirs. Anything else is a question for somebody who knows the world.
            return book.best(rest, some, .75f)?.let { show(text, it.some) } ?: if (has && reminder.containsMatchIn(p)) Reading(text, listOf(Act.Plans(PlanOp.SHOW, name = rest.joinToString(" "))), firm = true) else null
        }
        if (named && op != null && refuse.containsMatchIn(p)) return Reading(text, declined = true, firm = true)
        // "Delete the umbrella rule and wake me at seven": two wishes, of which one is about something else.
        fun plainly(t: String) = read(t).takeIf { r -> r.known && r.sure && r.gap == null && r.acts.none { it is Act.Ask || it is Act.Open && it.id == null } }
        for (m in Regex("(?i)[,.]? (?:and then|and|then) ").findAll(text)) { val a = text.substring(0, m.range.first); val b = text.substring(m.range.last + 1); if (b.split(' ').size < 2) continue
            val first = asked(a, all, now, near, read) ?: plainly(a) ?: continue; val second = asked(b, all, now, near, read) ?: plainly(b) ?: continue; val both = first.acts + second.acts
            if (first.acts.isNotEmpty() && second.acts.isNotEmpty() && both.any { it is Act.Plans }) return Reading(text, both, firm = true) }

        val words = content(bare(p, op).replace(every, " ").replace(kind, " "))
        fun of(l: List<Plan>, all: Boolean = false, check: Boolean = false): Reading { val x = l.singleOrNull()
            // What has no time and no occasion is never off. Switching it on means that it is wanted now.
            return Reading(text, listOf(if (op == PlanOp.ON && x != null && x.trigger == null && !x.task && x.acts.none { it.hasGap() }) Act.Run(x.id) else Act.Plans(op, l.map { it.id }, x?.name ?: words.joinToString(" ").ifEmpty { null }, all, check && x != null)), firm = true) }
        /** Words that fit only nearly are worth a question. */
        fun of(b: Best) = of(b.some, check = b.fit < .8f)

        // What the phone can do at once, it does at once: "turn off do not disturb" is no wish about a rule that has it in its name.
        val r by lazy { read(text) }; val again = habit.containsMatchIn(p); val direct by lazy { r.declined || r.gap == null && r.sure && r.known && r.acts.none { it is Act.Ask || it is Act.Open && it.id == null || it is Act.Job } }
        // By the name it has, and nothing else beside it: "switch off wind down".
        val called = " " + p.replace(Regex("^$LEAD"), "") + " "
        if (op != PlanOp.OFF || off.containsMatchIn(p)) plans.filter { x -> val nm = Names.plain(x.name).removeSuffix(" on").removeSuffix(" off"); nm.length > 2 && " $nm " in called && content(bare(called.replace(" $nm ", " "), op)).isEmpty() }.maxByOrNull { it.name.length }?.let { if (named || !direct) return of(listOf(it)) }

        if (named) {
            if (op == PlanOp.ON && general.containsMatchIn(p)) return null
            val some = kinds(p, plans).let { l -> if (op == PlanOp.ON) l.filter { !it.on }.ifEmpty { l } else l }
            if (words.all { it in lately }) return when {
                some.isEmpty() -> of(emptyList())
                every.containsMatchIn(p) || several.containsMatchIn(p) && some.size > 1 -> of(some, all = true)
                some.size == 1 -> of(some)
                newest.containsMatchIn(p) -> of(listOf(some.maxBy { it.made }), check = true)
                else -> of(some)
            }
            // "The umbrella and the water reminder" are two.
            val parts = content(bare(p, op).replace(kind, " "), keep = "and").let { l -> l.indices.filter { l[it] == "and" }.let { c -> (listOf(-1) + c + l.size).zipWithNext { a, b -> l.subList(a + 1, b) } }.filter { it.isNotEmpty() } }
            if (parts.size > 1) { val each = parts.map { book.best(it, some, .6f)?.some?.singleOrNull() }; if (each.none { it == null } && each.toSet().size == parts.size) return of(each.map { it!! }, all = true) }
            (book.best(words, some, .4f) ?: book.best(words, plans, .75f))?.let { return if (it.some.size > 1 && every.containsMatchIn(p)) of(it.some, all = true) else of(it) }
            // It may be in some app, and none of hers.
            return if (Regex("\\b(?:in|on|from) (?:the |my )?(?:app|calendar|keep|google|samsung|website|page)\\b").containsMatchIn(p)) null else if (plans.isEmpty()) of(emptyList()) else Reading(text, listOf(Act.Plans(op, emptyList(), words.joinToString(" "))), firm = true)
        }
        if (alarm.containsMatchIn(p) && plans.any { it.rings }) book.best(words.filter { !alarm.matches(it) }, plans.filter { it.rings }, .6f)?.let { return of(it) }

        // "Stop reminding me to drink water."
        if (nag && (op == PlanOp.ON || leave.containsMatchIn(p))) {
            val some = plans.filter { it.reminds }; val what = words.filter { !nags.matches(it) }
            if (op == PlanOp.DROP) return null; if (op == PlanOp.ON) return book.best(what, some.filter { !it.on }, .5f)?.let { of(it) }
            if (what.isEmpty()) return if (truly.containsMatchIn(p) && some.isNotEmpty() && !Regex("\\b(?:remind\\w*) me\\b.*\\bto\\b").containsMatchIn(p)) of(some, check = true) else null
            book.best(what, some, .5f)?.let { return of(it) }
            return if (truly.containsMatchIn(p)) Reading(text, listOf(Act.Plans(op, emptyList(), what.joinToString(" "))), firm = true) else null
        }
        // "Stop looking for headphones."
        if (looks.containsMatchIn(p)) { val some = plans.filter { x -> x.acts.any { it is Act.Job && it.below != null } && (op != PlanOp.ON || !x.on) }; book.best(words.filter { !looks.matches(it) && it != "price" }, some, .5f)?.let { return of(it) } }

        if (thing.containsMatchIn(p)) book.best(words, if (op == PlanOp.ON) plans.filter { !it.on } else plans, .75f)?.let { return of(it) }
        if (!again || op == PlanOp.ON || op == PlanOp.DROP) return null
        // "Don't turn on do not disturb at ten any more", "stop opening Spotify when I plug in my headphones". She reads the rest, and looks which of them does just that.
        val rest = MARKS.replace(p.replace(Regex("^$LEAD"), "").replaceFirst(Regex("^(?:stop|dont|do not|no longer|never|quit|you (?:dont|do not) (?:need|have) to)(?: ever)? "), ""), " ").trim().split(' ').toMutableList(); if (rest.size < 2) return null
        rest[0] = base(rest[0]); val x = read(rest.joinToString(" ")).let { x -> if (x.acts.any { it !is Act.Ask }) x else read(rest.joinToString(" ").replace(Regex(" (?:(?:in the|every|each) (?:morning|afternoon|evening|night)|at night|(?:every|each) day|daily)\\b"), "")) }; val cue = (x.acts.singleOrNull() as? Act.Automate)?.trigger; val time = ((cue as? Trigger.At)?.time ?: (x.acts.singleOrNull() as? Act.Later)?.at?.time)?.takeIf { p.any(Char::isDigit) || NUMBERS.any { " at $it" in p } }; val part = listOf("morning", "afternoon", "evening", "night").firstOrNull { it in p.split(' ') }
        val does = Plan("", "", x.acts.flatMap { (it as? Act.Automate)?.acts ?: listOf(it) }).deeds.filter { it !is Act.Ask }
        val same = plans.filter { y -> y.trigger != null || y.at != null }.filter { y -> does.isNotEmpty() && does.all { d -> y.deeds.any { it == d } } && (time == null || (y.trigger as? Trigger.At)?.time == time || y.at?.let { "%02d:%02d".format(it.hour, it.minute) } == time) && (part == null || time != null || part in hours((y.trigger as? Trigger.At)?.let { LocalTime.parse(it.time) } ?: y.at?.toLocalTime())) && (cue == null || cue is Trigger.At || cue == y.trigger) }
        return if (same.isNotEmpty()) of(same) else null
    }

    private val anew = Regex("^$LEAD(?:(?:switch|turn|put|set) (?:it|that|this|them|that one|this one) (?:back )?(on|off)(?: again| back)?|(on|off) again|(?:switch|turn) (?:back )?(on|off) again|(enable|disable) (?:it|that|this)(?: again)?)(?: please| now)*$")
    private val gone = Regex("^$LEAD(?:delete|remove|erase|get rid of) (?:it|that|this|that one|this one|them)(?: completely| too| as well| please| now)*$")
    private val nth = Regex("\\b(?:(first|second|third|fourth|fifth|sixth|last)(?: one| routine| rule| reminder)?|(?:number|no) (\\d{1,2}))\\b"); private val ORDER = listOf("first", "second", "third", "fourth", "fifth", "sixth")
    /** "Switch it on again", "delete the second one", right after she has shown or changed some of them. */
    fun after(text: String, last: Act.Plans): Act.Plans? {
        val p = Names.plain(text); if (last.ids.isEmpty()) return null
        if (last.ids.size == 1 || last.all && last.op != PlanOp.SHOW) {
            anew.find(p)?.let { m -> val w = m.groupValues.drop(1).first { it.isNotEmpty() }; return last.copy(op = if (w == "on" || w == "enable") PlanOp.ON else PlanOp.OFF, check = false) }
            if (gone.matches(p)) return last.copy(op = PlanOp.DROP, check = false)
        }
        if (last.op != PlanOp.SHOW || last.ids.size < 2) return null; val op = op(p)?.takeIf { it != PlanOp.SHOW } ?: return null; val m = nth.find(p) ?: return null
        val i = m.groupValues[2].toIntOrNull()?.minus(1) ?: if (m.groupValues[1] == "last") last.ids.size - 1 else ORDER.indexOf(m.groupValues[1]); return last.ids.getOrNull(i)?.let { Act.Plans(op, listOf(it)) }
    }

    private val split = Regex("\\b(?:switch|turn|shut|put|bring)((?: \\w+){1,7}?) (?:back on|off|on|back)\\b")
    /** [p] without the words that say what is to happen: "turn the umbrella reminder off" is about "the umbrella reminder". */
    private fun bare(p: String, op: PlanOp) = p.replace(split) { it.groupValues[1] }.replace(drop, " ").replace(if (op == PlanOp.ON) on else off, " ").replace(weak, " ")

    /** [what] at another time. Only something with a time can be moved. */
    private fun move(text: String, what: String, book: Book, plans: List<Plan>, now: LocalDateTime): Reading? {
        val t = Words.split(text); val from = t.indices.lastOrNull { i -> t[i].low in setOf("to", "at", "for", "until", "till") && Times.moment(t, i + 1, now)?.let { it.end == t.size && it.value.time != null } == true } ?: return null; val m = Times.moment(t, from + 1, now)!!.value
        fun Plan.moves() = trigger is Trigger.At || at != null && every == null
        val some = kinds(what, plans); val words = content(what.replace(kind, " ")).filter { it != "time" }; val b = (if (words.isEmpty()) Best(some.filter { it.moves() }, 1f) else book.best(words, some, .5f)) ?: return null
        // The one that is meant may have no time that could be moved. Then that is what she says, and leaves the others alone.
        val fit = b.some.filter { it.moves() }.ifEmpty { b.some }; if (fit.isEmpty()) return null
        return Reading(text, listOf(Act.Plans(PlanOp.MOVE, fit.map { it.id }, fit.singleOrNull()?.name, check = fit.size == 1 && b.fit < .8f, to = m)), firm = true)
    }

    /** The day somebody asks about: "my reminders for tomorrow". */
    private fun day(p: String, now: LocalDateTime): LocalDate? { val w = p.split(' '); val t = now.toLocalDate(); return if ("today" in w || "tonight" in w) t else if ("tomorrow" in w) t.plusDays(1) else DAYS.indexOfFirst { it in w }.takeIf { it >= 0 }?.let { i -> (0L..6L).map(t::plusDays).first { it.dayOfWeek.value == i + 1 } } }

    private fun show(text: String, l: List<Plan>) = Reading(text, listOf(Act.Plans(PlanOp.SHOW, l.map { it.id }, l.singleOrNull()?.name, all = true)), firm = true)

    /** What is to happen with it. The first word that says so counts: "turn off the rule that turns on the torch". */
    private fun op(p: String): PlanOp? = listOfNotNull(drop.find(p)?.let { PlanOp.DROP to it.range.first }, (off.find(p)?.range?.first ?: weak.find(p)?.range?.first?.takeIf { w -> (kind.find(p)?.range?.first ?: nags.find(p)?.range?.first ?: Int.MAX_VALUE) > w })?.let { PlanOp.OFF to it }, on.find(p)?.let { PlanOp.ON to it.range.first }).minWithOrNull(compareBy({ it.second }, { it.first != PlanOp.ON }))?.first
        // "Which routines are off?" asks, and changes nothing.
        ?.takeUnless { shows.containsMatchIn(p) && !Regex("\\b(?:switch|turn|delete|remove|cancel|stop|disable|enable|dont|do not)\\b").containsMatchIn(p) }

    /** The ones that go by what they were called: reminders, or everything else. */
    private fun kinds(p: String, plans: List<Plan>): List<Plan> = if (reminder.containsMatchIn(p)) plans.filter { it.reminds } else if (Regex("\\bprice\\b").containsMatchIn(p)) plans.filter { x -> x.acts.any { it is Act.Job && it.below != null } } else if ("scheduled" in p) plans.filter { it.task && !it.reminds } else plans.filter { !it.task }.ifEmpty { plans }

    private fun content(p: String, keep: String? = null) = p.split(' ').filter { it.isNotEmpty() && (it == keep || it !in padding && !kind.matches(it)) }

    private val MARKS = Regex("\\b(?:any ?more|any longer|automatically|by yourself|on your own|from now on|again|please)\\b *")
    /** "Opening" is "open", and "turning" is "turn". */
    private fun base(w: String): String { if (!w.endsWith("ing") || w.length < 6) return w; val s = w.dropLast(3); return if (s.length > 2 && s.last() == s[s.length - 2] && s.last() !in "sl") s.dropLast(1) else if (s in SILENT) s + "e" else s }
    private val SILENT = setOf("mut", "clos", "rais", "decreas", "increas", "activat", "tak", "mak", "writ", "vibrat", "silenc", "enabl", "disabl", "navigat", "paus", "sav", "shar", "us", "typ", "schedul", "resum", "chang", "increas")

    /** The words of a plan, and how well something that was said fits them. */
    private class Book(plans: List<Plan>, private val now: LocalDateTime, private val near: (String, String) -> Float) {
        private class Page(/** What it is called. */ val name: Set<String>, val stems: Set<String>, val words: List<String>, /** Words for its time. They are right or wrong, and never nearly right. */ val times: Set<String>)
        private val pages = plans.associateWith { page(it) }

        private fun page(x: Plan): Page {
            val t = x.trigger; val said = buildList { add(x.name); x.acts.filter { it !is Act.Remind }.forEach { a -> Say.plan(a, now).let { add(it.big); if (a !is Act.Later) it.small?.let(::add) } }; x.deeds.forEach { d -> d.freeText?.let(::add); if (d is Act.Job) d.app?.let(::add) }; if (t != null && t !is Trigger.At) add(Say.trigger(t)); if (t is Trigger.FirstUnlock) add("morning unlock") }.joinToString(" ")
            val w = Names.plain(said).split(' ').filter { it.isNotEmpty() && it !in padding && it !in LOW }.distinct(); val clock = (t as? Trigger.At)?.let { LocalTime.parse(it.time) } ?: x.at?.toLocalTime(); val days = (t as? Trigger.At)?.days ?: x.days
            return Page(Names.plain(x.name).split(' ').map(::stem).toSet(), w.map(::stem).toSet(), w, hours(clock) + days(days, x.at?.toLocalDate()) + (if (x.every != null) setOf("hourly", "hour", "hours") else emptySet()))
        }
        private fun days(d: Set<Int>, at: LocalDate?): Set<String> { val out = HashSet<String>(); if (d.size == 7) out += listOf("daily", "day", "everyday"); if (d == Times.WORK) out += listOf("weekday", "weekdays"); if (d == Times.REST) out += listOf("weekend", "weekends"); if (d.size < 7) d.forEach { out += DAYS[it - 1]; out += DAYS[it - 1] + "s" }
            if (at != null && d.isEmpty()) { out += DAYS[at.dayOfWeek.value - 1]; if (at == now.toLocalDate()) out += "today"; if (at == now.toLocalDate().plusDays(1)) out += "tomorrow" }; return out }

        private fun hit(w: String, p: Page): Float {
            // "My morning routine" is the one called that, before any other that happens in the morning.
            val s = stem(w); if (s in p.name) return 1f; if (w in p.times) return .9f; if (w in CLOCK || w in DAYS) return 0f; if (s in p.stems) return 1f; if (w[0].isDigit()) return 0f; if (w.length >= 5 && p.words.any { it.length >= 5 && Names.distance(it, w, 1) <= 1 }) return .9f; if (Names.others(w).any { stem(it) in p.stems }) return .9f
            return (p.words.maxOfOrNull { near(w, it) } ?: 0f).let { if (it >= .27f) minOf(.85f, .3f + it) else 0f }
        }

        /** The ones that [said] fits best, and at least by [least]. More than one when nobody could tell them apart, and null when there is none. */
        fun best(words: List<String>, some: List<Plan>, least: Float): Best? {
            // "The one that opens Spotify": what every other one does as well says nothing.
            val said = words.filter { it !in LOW }.ifEmpty { words }; if (said.isEmpty() || some.isEmpty()) return null; val got = some.map { x -> said.map { hit(it, pages.getValue(x)) } }
            // A word that is in all of them tells none of them from the others, and one that is in none was only part of the sentence: "I'm done with my plants".
            val weight = said.indices.map { i -> if (some.size > 1 && got.all { it[i] >= .9f }) .35f else if (got.all { it[i] == 0f }) .5f else 1f }; val fit = got.map { g -> g.indices.sumOf { (g[it] * weight[it]).toDouble() }.toFloat() / weight.sum() }; val top = fit.max()
            return if (top < least) null else Best(some.indices.filter { fit[it] > top - .06f }.map { some[it] }, top)
        }
    }
    private class Best(val some: List<Plan>, val fit: Float)

    /** What people say for a time of day. */
    private fun hours(t: LocalTime?): Set<String> { if (t == null) return emptySet(); val h = if (t.hour % 12 == 0) 12 else t.hour % 12; val m = "%02d".format(t.minute); val half = if (t.hour < 12) "am" else "pm"
        return setOf(half, "$h:$m", "%02d:$m".format(t.hour), "$h$half", "oclock", NUMBERS[h - 1], when (t.hour) { in 4..11 -> "morning"; in 12..16 -> "afternoon"; in 17..20 -> "evening"; else -> "night" }) + (if (t.minute == 0 || t.minute == 30) setOf("$h") else emptySet()) + (if (t.hour in 18..23) setOf("night", "evening", "tonight") else emptySet()) + (if (t.minute == 30) setOf("30", "thirty", "half", "past") else if (t.minute > 0) setOf("${t.minute}") else emptySet()) }
    private val DAYS = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"); private val NUMBERS = "one two three four five six seven eight nine ten eleven twelve".split(' ')
    private val CLOCK = setOf("am", "pm", "morning", "afternoon", "evening", "night", "tonight", "today", "tomorrow", "daily", "weekday", "weekdays", "weekend", "weekends", "oclock", "half", "thirty") + NUMBERS + DAYS.map { it + "s" }
    /** Words her own sentences are built with. They would fit everything. */
    private val LOW = setOf("on", "off", "every", "day", "tara", "keeps", "eye", "screen", "open", "opens", "your", "you", "reminder", "routine", "depending", "whether", "nothing", "then", "at", "less", "tell", "tells", "looks", "look", "costs", "alarm", "turns", "turn", "switches", "switch", "sets", "plays", "does", "starts", "runs", "comes", "says", "happens")

    /** "Drinking", "drinks" and "drink" are one word here. */
    internal fun stem(w: String): String {
        var s = w; for (e in listOf("ing", "ed", "es", "s")) if (s.length >= e.length + 3 && s.endsWith(e) && !s.endsWith("ss")) { s = s.dropLast(e.length); break }
        if (s.length > 3 && s.last() == s[s.length - 2]) s = s.dropLast(1); return if (s.length > 3 && (s.endsWith('e') || s.endsWith('y') || s.endsWith('i'))) s.dropLast(1) else s
    }

    /** When it happens, in a few words. */
    fun line(x: Plan, now: LocalDateTime): String = (x.trigger?.let(Say::trigger) ?: x.every?.let { Say.moment(Moment(every = it), now).replaceFirstChar(Char::uppercase) } ?: x.at?.let { t -> if (x.days.isNotEmpty()) Say.trigger(Trigger.At("%02d:%02d".format(t.hour, t.minute), x.days)) else Say.moment(Moment(date = t.toLocalDate().toString(), time = "%02d:%02d".format(t.hour, t.minute)), now).replaceFirstChar(Char::uppercase) } ?: "Only when you ask for it") + if (x.on) "" else ". Switched off"
}
