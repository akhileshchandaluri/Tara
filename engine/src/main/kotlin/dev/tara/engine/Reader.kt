package dev.tara.engine

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

data class Choice(val label: String, val say: String)

/** One thing Tara still needs to know. Typing or tapping an answer completes [lead]. */
data class Gap(val ask: String, val choices: List<Choice> = emptyList(), val lead: String = "") {
    fun with(answer: String) = if (lead.contains('…')) lead.replace("…", answer) else "$lead $answer".trim()
}

/** What Tara understood. [sure] is false when a word had to be corrected or guessed. */
data class Reading(
    val text: String,
    val acts: List<Act> = emptyList(),
    val gap: Gap? = null,
    val sure: Boolean = true,
    val declined: Boolean = false,
    /** Not from the rules: a model worked this out once and Tara remembered. */
    val learned: Boolean = false,
    /** The whole sentence was recognised as one thing. No guess about its parts may take its place. */
    val firm: Boolean = false,
) {
    /** True when the phone can do all of this by itself. */
    /** It is about a picture that is taken, changed or given to someone. */
    val pictures get() = acts.any { it is Act.Snap || it is Act.Fetch || it is Act.Edit || it is Act.Post || it is Act.Give || it is Act.Keep }
    val local get() = acts.isNotEmpty() && acts.none { it is Act.Ask || it is Act.Rewrite || it is Act.Draft || it is Act.Job && it.or == null && !it.roam && it.among.isEmpty() && it.back == null && !(it.show && it.id == "com.android.settings") || it is Act.Compose && it.or == null || it is Act.Draw }
    /** True when Tara knows what this is, even if a model has to help with it. */
    val known get() = acts.isNotEmpty() && acts.none { it is Act.Ask && it.about == null }
}

/**
 * Turns a request into Acts on the phone, with no model and no network.
 *
 * Every word has to be accounted for. A request with anything left over is not understood, so
 * "open display settings and make it purple" never quietly becomes "open display settings".
 */
class Reader(private val lexicon: Lexicon, private val clock: () -> LocalDateTime = { LocalDateTime.now() }) {

    /** The app a sentence is about, known before it is over. */
    fun early(said: String): AppName? = Early.app(said, lexicon.apps)

    /** [asked] says that it was only a question. Those are for her to show when they are about this phone, and for her to answer otherwise. */
    private fun guide(what: String, asked: Boolean): Reading? {
        val goal = what.trim().trimEnd('?', '.', '!').replace(Regex("(?i)\\s*\\b(?:step by step|please|tara|on (?:my|this) (?:phone|mobile)|in (?:my|this) phone)$"), ""); if (goal.length < 4) return null
        val r = settle(goal, null); val known = Signpost.knows(what, asked)
        // "Keep the screen on longer" has nothing to do with an app called Keep Notes.
        val app = Early.mentioned(goal, lexicon.apps)?.takeUnless { known && Names.plain(it.label) !in Names.plain(goal) }
        val set = r.acts.isNotEmpty() && r.acts.all { it is Act.Toggle || it is Act.Settings || it is Act.Brightness || it is Act.ScreenTimeout || it is Act.Quiet || it is Act.Ringer } || SETTING.containsMatchIn(Names.plain(goal)) || app == null && known
        // "Show me how to tie a tie" is no matter of a phone.
        val home = if (app == null && !set) Signpost.home(goal, lexicon.apps) else null
        if (app == null && home == null && !set && (asked || !PHONE.containsMatchIn(Names.plain(goal)))) return null
        val at = app ?: home ?: if (set) lexicon.apps.firstOrNull { it.id == "com.android.settings" } else null
        // "Put a password on my phone" is about the lock. Without the phone it would be about passwords.
        val whole = if (known && !Signpost.knows(goal, false)) what.trim().trimEnd('?', '.', '!') else goal
        return Reading(goal, listOf(Act.Job(whole.replaceFirstChar(Char::uppercaseChar), at?.label, at?.id, show = true)))
    }

    /** "Open battery usage in settings" is about a page of that app, and not about an app with a long name. */
    private fun within(text: String): Reading? {
        val m = WITHIN.find(text.trim()) ?: return null; val app = Names.only(m.groupValues[2], lexicon.apps) { it.label }?.takeIf { it.score > .9 }?.item ?: return null
        val what = m.groupValues[1].trim(); if (what.split(' ').size > 9 || Names.only(what.substringAfter(' ', ""), lexicon.apps) { it.label }?.let { it.score > .84 } == true) return null
        return Reading(text, listOf(Act.Job(what.replaceFirstChar(Char::uppercaseChar), app.label, app.id)))
    }
    /** Whether [text] names an app as the place where something is to be done. */
    fun placed(text: String): Boolean = within(text) != null

    /** "Get to know Amazon", "learn this app". "Learn how I check my attendance" is something else, and so is learning Spanish. */
    private fun roam(text: String): Reading? {
        val x = ROAMS.find(text)?.groupValues?.get(1)?.trim() ?: return null
        if (Names.plain(x) in setOf("this", "this app", "it", "the app", "this one", "this application")) return Reading(text, listOf(Act.Job("Get to know this app", roam = true)))
        val app = Names.only(x.replace(Regex("(?i) (?:app|application)$"), ""), lexicon.apps) { it.label }?.takeIf { it.score > .84 }?.item ?: return null
        return Reading(text, listOf(Act.Job("Get to know ${app.label}", app.label, app.id, roam = true)))
    }

    private val meanings by lazy { Meanings(lexicon, this) }

    internal class Heard(val acts: List<Act>, val gap: Gap?, val score: Int, val sure: Boolean = true)

    fun read(raw: String, last: Act? = null): Reading {
        val text = raw.trim()
        if (text.isEmpty()) return Reading(text)
        // "What's my battery at, look it up in settings" is one question, and where the answer comes from is Tara's business.
        ASIDE.find(text)?.let { m -> val r = read(text.substring(0, m.range.first), last); if (r.gap == null && r.acts.singleOrNull() is Act.Tell) return r.copy(text = text) }
        if (text.length > 1200) return Reading(text, listOf(Act.Ask(text)))
        // "Study routine off" is no routine with "off" in its blank, so this comes before the routines.
        standing(text, last)?.let { return it }
        // What somebody has shown her or named themself comes before anything she makes of the words.
        routine(text)?.let { return it.copy(firm = true) }
        roam(text)?.let { return it.copy(firm = true) }
        Usually.told(text)?.let { (name, what) -> return Reading(text, listOf(Act.Learn("${name.replaceFirstChar(Char::uppercase)} is $what")), firm = true) }
        // "Open Photos and show me the screenshots" is about a page in that app, and not about what is written on one.
        if (Shoebox.asked(text, clock()) != null && !Regex("(?i)^\\W*(?:please |ok(?:ay)? |now )*(?:open|launch|start|go to) (?:\\w+ ){1,3}and\\b").containsMatchIn(text.trim().replace(Regex("\\s+"), " "))) return Reading(text, listOf(Act.Shots(text)), firm = true)
        if (Bait.asked(text)) return Reading(text, listOf(Act.Trust), firm = true)
        if (Leaflet.asked(text, clock()) != null) return Reading(text, listOf(Act.Leaflet(text)), firm = true)
        if (OPENS.containsMatchIn(text)) within(text)?.let { r -> if (settle(text, last).acts.singleOrNull().let { it is Act.Open && it.id == null || it is Act.Ask }) return r }
        // Once a day, at the first unlock, because a shop only shows its prices to somebody who opens it.
        Stall.alert(text, lexicon.apps) { Here.site(it.id) in setOf(Site.AMAZON, Site.FLIPKART) }?.let { w -> return Reading(text, listOf(Act.Automate(Trigger.FirstUnlock, listOf(Act.Job(w.what, among = w.apps.mapNotNull { it.id }, below = w.below)), text)), firm = true) }
        Stall.asked(text, lexicon.apps)?.let { (what, at) -> return Reading(text, listOf(Act.Job(what, among = at.mapNotNull { it.id })), firm = true) }
        // "Like this song" is a wish, and not the question which song this is.
        if (LIKES.matches(Names.plain(text))) return Reading(text, listOf(Act.Job(text, null, null)))
        val plain = Names.plain(text)
        // "Show me how to turn on dark mode": she points at what comes next, and the person presses it.
        (HOWTO.find(text) ?: STEPS.find(text))?.let { m -> guide(m.groupValues[1], Regex("(?i)^\\W*(?:\\w+ ){0,3}?how\\b").containsMatchIn(text) && !Regex("(?i)\\b(?:show|teach|guide|walk|learn)\\b").containsMatchIn(text)) }?.let { return it.copy(text = text) }
        // "Tell me the price of gold" is for her to answer. Nobody called "Price" is to be told anything.
        val mine = TELLS.containsMatchIn(plain)
        val r = settle(text, last)
        val a = r.acts.singleOrNull()
        // A question doesn't open an app called "is it", and "find it" is about what can be seen.
        if (mine && a is Act.Message || a is Act.Open && a.id == null && (Brain.asking(text) || plain.endsWith(" kya")) || r.gap != null && (FINDS.matches(plain) || UNDOES.containsMatchIn(plain)) || a != null && doubtful(a, plain)) {
            // "Swiggy se biryani order karo" is no search for all of those words, but something to do in Swiggy.
            meanings.placed(text, r)?.let { return it }
            return Reading(text, listOf((if (a is Act.Search) Early.mentioned(text, lexicon.apps) else null)?.let { Act.Job(text.trimEnd('.', '!'), it.label, it.id) } ?: Act.Ask(text)))
        }
        // The app that was named is where it is to happen, whatever a rule has made of the rest.
        return meanings.placed(text, r) ?: r
    }

    /** What a pattern caught, but what makes no sense as what it was caught for. Somebody has to understand the whole sentence then. */
    private fun doubtful(a: Act, plain: String): Boolean = when (a) {
        is Act.Note -> a.list == null && (Regex("^(?:this|that|it|these|down|delete|read|open|show|remove|edit|share|list|kar|karo)\\b").containsMatchIn(Names.plain(a.text.orEmpty())) || ' ' !in a.text.trim())
        is Act.Notes -> a.list != null && Names.plain(a.list).split(' ').size >= 3
        is Act.Mail -> !plain.contains('@') && lexicon.peopleFinder.only(a.who ?: "") == null && Regex("\\b(?:attachment|attached|not|isn t|won t|can t|why|how|inbox|app|account|password|notification|settings)\\b").containsMatchIn(plain)
        is Act.Place -> Regex("^(?:is|are|was|does|do|it|this|that)\\b|\\b(?:password|button|settings?|files?|photos?|remote|charger|keys|it|my \\w+)\\b").containsMatchIn(Names.plain(a.query.orEmpty()))
        is Act.Directions -> Names.plain(a.to.orEmpty()) in setOf("it", "this", "that", "there", "here", "him", "her", "them", "this place", "that place")
        is Act.Copy -> Regex("\\b(?:and|then) \\w+").containsMatchIn(Names.plain(a.text.orEmpty()))
        is Act.Share -> Regex("\\band then\\b").containsMatchIn(plain)
        is Act.Play -> Regex("^(?:a |some |ek |one |good |funny )*(?:jokes?|story|stories|kahani|shayari|poem|kavita|riddle|fact|quote)s?(?: na| please| yaar)*$").matches(Names.plain(a.query.orEmpty()))
        is Act.Search -> a.site != Site.WEB && Here.errand(plain) && !Regex("\\b(?:search|find|look|show|dhundo|dhoondo|khojo|play)\\b").containsMatchIn(plain) || a.site != Site.WEB && Regex("\\b(?:reorder|re order|cart|checkout|check out|pay|bill|recharge|track|return|refund|cancel|my orders?|order (?:history|status)|last order|wishlist|address|login|account)\\b").containsMatchIn(Names.plain(a.query.orEmpty())) && !Regex("\\b(?:search|find|look)\\b").containsMatchIn(plain)
        is Act.Tell -> a.fact == Fact.VOLUME && Regex("\\b(?:change|set|different|new|badlo|tone)\\b").containsMatchIn(plain)
        is Act.Message -> a.text.orEmpty().trim().startsWith("group ", true) && !Regex("\\bgroup\\b").containsMatchIn(Names.plain(a.who.orEmpty()))
        else -> false
    }

    private fun settle(text: String, last: Act?): Reading {
        val now = clock()
        val t = Words.split(text); val p = Names.plain(text)
        if (CLEARS.matches(p)) return Reading(text, listOf(Act.Press(Key.CLEAR)))
        if (HOMES.matches(p)) return Reading(text, listOf(Act.Press(Key.HOME)))
        // "It's wrong, redraw it properly" is about the picture she has just drawn.
        if (last is Act.Draw && !last.here && REDRAWS.containsMatchIn(p) && (ABOUT.containsMatchIn(p) || t.size <= 4)) return Reading(text, listOf(Act.Draw(last.what, wish = text.take(160))))
        if (t.none { it.low.any(Char::isLetterOrDigit) }) return Reading(text, listOf(Act.Ask(text)))

        routine(text)?.let { return it }
        Motion.wide(text)?.let { return Reading(text, listOf(Act.Press(if (it) Key.WIDE else Key.NARROW))) }
        Motion.hop(text)?.let { return Reading(text, listOf(it)) }
        (Motion.zoom(text, last) ?: Motion.read(text, last))?.let { return Reading(text, listOf(it)) }
        if (Here.handles(text)) return Reading(text, listOf(Act.Ask(text)))
        Inside.find(text, { id -> lexicon.apps.any { it.id == id } })?.let { return Reading(text, listOf(Act.Link(it))) }
        link(text)?.let { return Reading(text, listOf(it)) }
        visit(text)?.let { return Reading(text, it, firm = true) }
        understand(text, t, now)?.let { h -> return Reading(text, tidy(h.acts).map { again(it, text, last) }, h.gap, h.sure) }
        if (last != null) follow(text, t, last, now)?.let { return Reading(text, listOf(it)) }
        Answers.of(text, t, now)?.let { return Reading(text, listOf(it)) }
        refusal(text, t, now)?.let { return it }

        // Only when nothing fits as typed: try again with likely slips corrected.
        errand(text, t)?.let { return Reading(text, listOf(it)) }
        val fixed = Typos.fix(t)
        if (fixed != null) understand(text, fixed, now)?.let { return Reading(text, tidy(it.acts), it.gap, sure = false) }
        return Reading(text, listOf(Act.Ask(text)))
    }

    /**
     * Work inside an app the person named, or on whatever is in front of them: "post a story on Instagram", "open
     * WhatsApp and mute the family group", "like this video". Recognised here so nothing has to be asked first.
     */
    private fun errand(text: String, t: List<Token>): Act? {
        fun app(from: Int, to: Int) = Words.slice(text, t, from, to).takeIf { it.isNotEmpty() }?.let { said -> lexicon.appFinder.only(said)?.item?.takeIf { Names.score(said, it.label) >= .9 } }
        fun rest(from: Int, to: Int = t.size) = Words.slice(text, t, from, to)
        if (t.size < 2 || t.size > 80) return null
        // open YouTube and like the first video
        val start = (if (t[0].low in setOf("open", "launch", "use", "in", "on")) 1 else if (t[0].low == "go" && t[1].low == "to") 2 else 0).let { if (it > 0 && t.getOrNull(it)?.low in setOf("the", "my")) it + 1 else it }
        if (start > 0) for (end in minOf(t.size - 1, start + 5) downTo start + 1) {
            var next = end; if (t.getOrNull(next)?.low == "app") next++
            if (t.getOrNull(next)?.low !in setOf("and", "then", "to", ",", ":", "aur")) continue
            while (t.getOrNull(next)?.low in JOINTS || t.getOrNull(next)?.low in setOf("to", ":")) next++
            if (next < t.size) app(start, end)?.let { a -> return Act.Job(rest(next), a.label, a.id) }
        }
        // post a story on Instagram
        val first = t[0].takeIf { it.low in ON_SCREEN } ?: t.firstOrNull { it.low !in Words.soft } ?: return null
        val ranked = t.any { it.low in RANKS }
        for (i in t.size - 2 downTo 1) {
            if (!(isWork(rest(0, i)) || ranked && first.low in setOf("find", "get", "open", "show", "play", "tell", "check", "see"))) continue
            if (t[i].low !in setOf("on", "in", "using", "from", "with", "inside", "via", "through", "at")) continue
            val from = if (t[i + 1].low == "the" || t[i + 1].low == "my") i + 2 else i + 1
            val to = if (t.last().low == "app") t.size - 1 else t.size
            if (from < to) app(from, to)?.let { a -> return Act.Job(rest(0, i), a.label, a.id) }
        }
        // book me an uber to the airport
        if (Here.errand(text) && !Brain.asking(text)) Early.mentioned(text, lexicon.apps)?.let { a -> return Act.Job(text.trim().trimEnd('.', '!'), a.label, a.id) }
        // like this video
        if (first.low in ON_SCREEN && t.any { it.low in setOf("this", "it", "that", "these", "all") }) return Act.Job(text.trim().trimEnd('.', '!'))
        return null
    }

    /** "make it shorter" right after an answer or a draft is about that, not about a text box somewhere. */
    private fun again(a: Act, text: String, last: Act?): Act = when {
        a !is Act.Rewrite -> a
        last is Act.Draft -> last.copy(how = listOfNotNull(last.how, a.how).joinToString(". "))
        last is Act.Ask -> Act.Ask(text)
        else -> a
    }

    /** "don't turn on the torch" is a request to do nothing, not a request Tara failed to understand. */
    private fun refusal(text: String, t: List<Token>, now: LocalDateTime): Reading? {
        val skip = when {
            t.first().low in setOf("dont", "never") -> 1
            t.first().low == "do" && t.getOrNull(1)?.low == "not" -> 2
            t.any { it.low == "mat" } -> return if (understand(text, t.filter { it.low != "mat" }, now) != null) Reading(text, declined = true) else null
            else -> return null
        }
        if (t.size <= skip) return null
        return if (understand(text, t.drop(skip), now) != null) Reading(text, declined = true) else null
    }

    private fun understand(text: String, t: List<Token>, now: LocalDateTime): Heard? {
        if (t.isEmpty()) return null
        automate(text, t, now)?.let { return it }
        val whole = one(text, t, now)
        val cuts = cuts(text, t)
        if (whole != null) {
            val act = whole.acts.lastOrNull()
            val free = act?.freeText?.let { Words.split(it) }.orEmpty()
            val joint = free.any { it.low in JOINTS } || (free.isNotEmpty() && text.contains('\n'))
            if (!joint || cuts.isEmpty()) return whole
            // Free text swallowed a joint. Split only if every part stands on its own.
            val strong = if (act!!.dictated) cuts.filter { it.firm } else cuts
            return (if (strong.isEmpty()) null else several(text, t, strong, now)) ?: whole
        }
        if (cuts.isNotEmpty()) several(text, t, cuts, now)?.let { return it }
        val verbs = (1 until t.size).filter { (t[it].low in VERBS || t[it].low in NOUNS) && t[it - 1].low !in VERBS && t[it - 1].low !in Words.soft }.map { Cut(it, it, false) }
        // With no joint between them, every part has to start with a word that clearly begins a request.
        return if (verbs.isNotEmpty() && verbs.size <= 6 && (t[0].low in VERBS || t[0].low in NOUNS)) several(text, t, verbs, now) else null
    }

    private class Cut(val from: Int, val to: Int, val firm: Boolean)

    private fun cuts(text: String, t: List<Token>): List<Cut> {
        val out = ArrayList<Cut>()
        var i = 0
        while (i < t.size) {
            val line = i > 0 && text.substring(t[i - 1].end, t[i].start).contains('\n')
            var j = i
            while (j < t.size && t[j].low in JOINTS) j++
            // "uske baad" and "after that" are joints too
            if (t.getOrNull(j)?.low == "uske" && t.getOrNull(j + 1)?.low == "baad") j += 2
            if (t.getOrNull(j)?.low == "after" && t.getOrNull(j + 1)?.low == "that") j += 2
            if ((j > i || line) && i > 0 && j < t.size) {
                out += Cut(i, j, line || t.subList(i, j).any { it.low in FIRM } || j - i >= 2 && t[j - 1].low in setOf("baad", "that"))
                i = maxOf(j, i + 1)
            } else i = maxOf(j, i + 1)
        }
        return out.take(9)
    }

    /** Splits a request at its joints so that every part makes sense, using as few parts as possible. */
    private fun several(text: String, t: List<Token>, cuts: List<Cut>, now: LocalDateTime): Heard? {
        val starts = listOf(0) + cuts.map { it.to }
        val ends = cuts.map { it.from } + t.size
        val memo = HashMap<Int, Heard?>()
        fun from(s: Int, prev: Act?): Heard? {
            val key = s * 31 + (prev?.hashCode() ?: 0)
            if (key in memo) return memo[key]
            var best: Heard? = null
            for (e in s until ends.size) {
                if (starts[s] >= ends[e]) continue
                val part = t.subList(starts[s], ends[e])
                val h = one(text, part, now) ?: prev?.let { p -> follow(text, part, p, now, joined = true)?.let { Heard(listOf(it), null, 500) } } ?: continue
                if (h.gap != null && e != ends.size - 1) continue
                val acts = carry(prev, h.acts)
                val rest = if (e == ends.size - 1) Heard(emptyList(), null, 0) else from(e + 1, acts.lastOrNull()) ?: continue
                // A part whose free text still hides a joint is a worse reading than one that was cut there.
                val hidden = acts.lastOrNull()?.takeIf { !it.dictated }?.freeText?.let { f -> Words.split(f).any { it.low in JOINTS } } == true
                val score = h.score + rest.score - 300 - if (hidden) 250 else 0
                if (best == null || score > best.score) best = Heard(acts + rest.acts, h.gap ?: rest.gap, score, h.sure && rest.sure)
            }
            memo[key] = best
            return best
        }
        return from(0, null)?.takeIf { it.acts.size + (if (it.gap != null) 1 else 0) >= 2 }
    }

    /** "turn off Wi-Fi and Bluetooth": the second part borrows the off. */
    private fun carry(prev: Act?, acts: List<Act>): List<Act> {
        val to = when (prev) { is Act.Toggle -> prev.to; is Act.Torch -> prev.to; is Act.Quiet -> prev.to; is Act.Mute -> prev.to; else -> null } ?: return acts
        return acts.mapIndexed { i, a ->
            if (i > 0) a else when {
                a is Act.Toggle && a.to == Switch.TOGGLE -> a.copy(to = to)
                a is Act.Torch && a.to == Switch.TOGGLE -> a.copy(to = to)
                a is Act.Quiet && a.to == Switch.TOGGLE -> a.copy(to = to)
                a is Act.Tell && a.fact == Fact.RADIO && a.radio != null -> Act.Toggle(a.radio, to)
                else -> a
            }
        }
    }

    private fun tidy(acts: List<Act>): List<Act> {
        val out = ArrayList<Act>()
        for (a in acts) {
            val p = out.lastOrNull()
            if (p is Act.Open && a is Act.Message && a.via == Channel.SMS) {
                val via = Channel.entries.firstOrNull { it != Channel.SMS && p.app.contains(it.label, true) }
                if (via != null) { out[out.size - 1] = a.copy(via = via); continue }
            }
            if (p is Act.Open && a is Act.Search && a.site == Site.WEB) {
                val site = Site.entries.firstOrNull { it != Site.WEB && it.label.equals(p.app, true) }
                if (site != null) { out[out.size - 1] = a.copy(site = site); continue }
            }
            if (p is Act.Open && a is Act.Play && a.site == null) {
                val site = Site.entries.firstOrNull { it.plays && it.label.equals(p.app, true) }
                if (site != null) { out[out.size - 1] = a.copy(site = site); continue }
            }
            if (p is Act.Camera && a is Act.Camera) { out[out.size - 1] = a; continue }
            out += a
        }
        return out
    }

    private fun one(text: String, t: List<Token>, now: LocalDateTime): Heard? {
        if (t.isEmpty()) return null
        val direct = Controls.read(t)?.let { Heard(it.first, null, it.second) }
        val found = Matcher(text, t, lexicon, now).best(Rules.all)?.let {
            when (val o = it.out) {
                is Do -> Heard(o.acts, null, it.score)
                is Need -> Heard(emptyList(), o.gap, it.score)
            }
        }
        val best = listOfNotNull(direct, found).maxByOrNull { it.score }
        // "open Spotify at 6 pm" is not an app called "Spotify at 6 pm".
        val greedy = best?.acts?.singleOrNull()?.let { it is Act.Play || it is Act.Directions || (it is Act.Open && it.id == null) } == true
        return if (best == null || greedy) timed(text, t, now) ?: best else best
    }

    /** "silent for an hour", "turn off Wi-Fi in 10 minutes", "10pm dnd on". */
    private fun timed(text: String, t: List<Token>, now: LocalDateTime): Heard? {
        fun inner(part: List<Token>): List<Act>? {
            if (part.isEmpty() || part.all { it.low in Words.soft }) return null
            Controls.read(part)?.let { return it.first }
            val f = Matcher(text, part, lexicon, now).best(Rules.all)?.out as? Do ?: return null
            return f.acts.takeIf { a -> a.all { it.canWait } }
        }
        for (i in 1 until t.size) {
            val w = t[i].low
            if (w == "for" || w == "until" || w == "till" || w == "til") {
                val m = if (w == "for") Times.duration(t, i + 1)?.takeIf { it.end == t.size }?.let { Moment(inSeconds = it.value) }
                else Times.moment(t, i + 1, now)?.takeIf { it.end == t.size }?.value
                if (m != null) inner(t.subList(0, i))?.takeIf { a -> a.all { it.canRevert } }?.let { a -> return Heard(a.map { Act.Briefly(it.wished(), m) }, null, 860) }
            }
        }
        // 10 minute ke liye silent karo
        Times.duration(t, 0)?.let { d ->
            if (t.getOrNull(d.end)?.low == "ke" && t.getOrNull(d.end + 1)?.low in setOf("liye", "lie"))
                inner(t.drop(d.end + 2))?.takeIf { a -> a.all { it.canRevert } }?.let { a -> return Heard(a.map { Act.Briefly(it.wished(), Moment(inSeconds = d.value)) }, null, 860) }
        }
        /** "play 24" names a song. A time needs a word or a colon to show that it is one. */
        fun clear(from: Int, to: Int) = to - from > 1 || t[from].low.contains(':') || !t[from].isNumber
        fun wait(m: Moment, part: List<Token>): Heard? {
            if (m.time == null && m.inSeconds == null) return null
            val acts = inner(part) ?: return null
            if (acts.any { !it.canWait }) return null
            if (m.days.isNotEmpty()) return Heard(listOf(Act.Automate(Trigger.At(m.time!!, m.days), acts, text)), null, 850)
            return Heard(listOf(Act.Later(m, acts)), null, 850)
        }
        for (i in 1 until t.size) Times.moment(t, i, now)?.takeIf { it.end == t.size && clear(i, t.size) }?.let { m -> wait(m.value, t.subList(0, i))?.let { return it } }
        Times.moment(t, 0, now)?.let { m -> if (m.end < t.size) wait(m.value, t.drop(m.end))?.let { return it } }
        return null
    }

    // ---- Automations ----

    private fun automate(text: String, t: List<Token>, now: LocalDateTime): Heard? {
        /** Set when the request is only to be told. */
        var tell = false
        fun acts(part: List<Token>): List<Act>? {
            var p = part
            tell = false
            while (p.isNotEmpty() && p.first().low in LEADS) p = p.drop(1)
            while (p.isNotEmpty() && p.last().low in setOf(",", ".")) p = p.dropLast(1)
            if (p.isEmpty()) return null
            if (p.joinToString(" ") { it.low } in TELL) { tell = true; return listOf(Act.Remind("", Moment(inSeconds = 0))) }
            // "when I plug in, remind me to stretch" reminds at that very moment
            if (p.size > 2 && p[0].low == "remind" && p[1].low == "me") {
                val from = if (p[2].low in setOf("to", "about", "that", "of")) 3 else 2
                val what = Words.slice(text, p, from, p.size)
                if (what.isNotEmpty() && (from until p.size).none { Times.moment(p, it, now)?.end == p.size }) return listOf(Act.Remind(what.replaceFirstChar(Char::uppercase), Moment(inSeconds = 0)))
            }
            val h = one(text, p, now)?.takeIf { x -> x.gap == null && x.acts.none { a -> a.freeText?.let { Words.split(it).any { w -> w.low in JOINTS } } == true } }
                ?: cuts(text, p).takeIf { it.isNotEmpty() }?.let { several(text, p, it, now) } ?: one(text, p, now) ?: return null
            return if (h.gap == null) tidy(h.acts).takeIf { a -> a.isNotEmpty() && a.none { it is Act.Automate || it is Act.Ask } } else null
        }
        fun heard(trigger: Trigger, a: List<Act>): Heard {
            // Being told that something is on the screen is wanted once. Pressing it is wanted every time.
            if (tell) return if (trigger is Trigger.Seen) Heard(listOf(Act.Watch("“${trigger.text}” shows up")), null, 950) else Heard(listOf(Act.Automate(trigger, listOf(Act.Remind(Say.happened(trigger), Moment(inSeconds = 0))), text)), null, 950)
            // "When you see Skip ad, tap it": it is the thing that was seen.
            val b = if (trigger is Trigger.Seen) a.map { if (it is Act.Tap && it.label.lowercase() in setOf("it", "that", "this")) it.copy(label = trigger.text) else it } else a
            return Heard(listOf(Act.Automate(trigger, b, text)), null, 950)
        }

        // "Every morning at 7, if it rains tell me to take an umbrella, otherwise remind me to go for a run"
        val or = t.indices.drop(3).firstOrNull { i -> t[i].low in setOf("else", "otherwise") || t[i].low == "if" && t.getOrNull(i + 1)?.low == "not" }; val iff = t.indexOfFirst { it.low == "if" || it.low == "agar" }
        if (or != null && iff in 0 until or - 2) {
            val rest = t.drop(if (t[or].low == "if") or + 2 else or + 1); val head = t.subList(iff + 1, if (t[or - 1].low in setOf("or", ",", "and", ".", ";")) or - 1 else or)
            if (rest.isNotEmpty()) for (end in 2 until head.size) {
                val so = Whether.read(head.take(end), now) ?: cue(text, head.take(end), now)?.let(Whether::of) ?: continue; val part = head.drop(end).dropWhile { it.low in setOf(",", "then") }; val then = acts(part) ?: continue
                val it = rest.indexOfFirst { x -> x.low == "it" }.takeIf { i -> i in 1..2 }; val thing = if (it == null) null else part.drop(1).takeWhile { x -> x.low !in setOf("to", "on", "off", "up", "down", "at", "in") }.takeIf { x -> x.isNotEmpty() && x.size < 5 }
                val other = (if (thing != null) (rest.take(it!!) + thing + rest.drop(it + 1)).joinToString(" ") { x -> x.low }.let { s -> one(s, Words.split(s), now) }?.takeIf { x -> x.gap == null }?.acts else null) ?: acts(rest) ?: continue; val a = Act.Either(so, then, other); if (iff == 0) return Heard(listOf(a), null, 960)
                val pre = t.subList(0, iff).dropLastWhile { it.low in setOf(",", "and") }; Times.moment(pre, 0, now)?.takeIf { it.end == pre.size && it.value.time != null }?.let { m -> return Heard(listOf(if (m.value.days.isNotEmpty()) Act.Automate(Trigger.At(m.value.time!!, m.value.days), listOf(a), text) else Act.Later(m.value, listOf(a))), null, 960) }
                whenAt(pre, 0)?.let { w -> cue(text, pre.drop(w), now) }?.let { c -> return Heard(listOf(Act.Automate(c, listOf(a), text)), null, 960) }
            }
        }
        onlyIf(text, t, now) { acts(it) }?.let { return it }
        val lead = whenAt(t, 0)
        if (lead != null) {
            var best: Heard? = null
            for (end in t.size - 1 downTo lead + 1) {
                val cue = cue(text, t.subList(lead, end), now) ?: continue
                val then = acts(t.drop(end)) ?: continue
                best = heard(cue, then)
                // A sender's name should be as short as possible, everything else as long as possible.
                if (cue !is Trigger.Notified) break
            }
            return best
        }
        // remind me when I plug in to call home
        if (t.size > 5 && t[0].low == "remind" && t[1].low == "me") whenAt(t, 2)?.let { w ->
            for (j in w + 1 until t.size - 1) if (t[j].low in setOf("to", "that", "about")) cue(text, t.subList(w, j), now)?.let { c ->
                return heard(c, listOf(Act.Remind(Words.slice(text, t, j + 1, t.size).replaceFirstChar(Char::uppercase), Moment(inSeconds = 0))))
            }
        }
        for (i in 1 until t.size - 1) {
            val w = whenAt(t, i) ?: continue
            val cue = cue(text, t.drop(w), now) ?: continue
            acts(t.subList(0, i))?.let { return heard(cue, it) }
        }
        // every weekday at 7 am turn off dnd and open Spotify
        Times.moment(t, 0, now)?.let { m ->
            if (m.value.days.isNotEmpty() && m.value.time != null && m.end < t.size) {
                val rest = t.drop(m.end)
                if (rest.none { it.low in setOf("alarm", "remind", "reminder", "wake") } || cuts(text, rest).isNotEmpty())
                    acts(rest)?.takeIf { a -> a.all { it.canWait } }?.let { return heard(Trigger.At(m.value.time, m.value.days), it) }
            }
        }
        for (i in 1 until t.size) {
            val m = Times.moment(t, i, now) ?: continue
            if (m.end != t.size || m.value.days.isEmpty() || m.value.time == null) continue
            val part = t.subList(0, i)
            if (part.any { it.low in setOf("alarm", "remind", "reminder", "wake") }) continue
            acts(part)?.takeIf { a -> a.all { it.canWait } }?.let { return heard(Trigger.At(m.value.time, m.value.days), it) }
        }
        return null
    }

    /** "Every morning at 7, if it rains remind me to take an umbrella", "wake me at 6 unless it rains". When it isn't so, nothing happens. */
    private fun onlyIf(text: String, t: List<Token>, now: LocalDateTime, acts: (List<Token>) -> List<Act>?): Heard? = t.indices.firstNotNullOfOrNull { k -> if (t[k].low in IFS && k < t.size - 2) onlyIf(text, t, k, now, acts) else null }
    private fun onlyIf(text: String, t: List<Token>, k: Int, now: LocalDateTime, acts: (List<Token>) -> List<Act>?): Heard? {
        val word = t[k].low; val rest = t.drop(k + 1); val today = now.toLocalDate()
        fun sky(w: Whether) = w is Whether.Rain || w is Whether.Heat
        fun so(p: List<Token>): Whether? = (Whether.read(p, now) ?: cue(text, p, now)?.let(Whether::of))?.takeIf { sky(it) || word !in setOf("when", "whenever") }?.let { if (word == "unless") Whether.not(it) else it }
        fun ahead(w: Whether) = (w as? Whether.Rain)?.day ?: (w as? Whether.Heat)?.day ?: 0
        /** Whoever looks on [day] has to look at the forecast for [goal]. */
        fun Whether.on(day: LocalDate, goal: LocalDate): Whether { val d = ChronoUnit.DAYS.between(day, goal).toInt().coerceIn(0, 6); return when (this) { is Whether.Rain -> copy(day = d); is Whether.Heat -> copy(day = d); else -> this } }
        fun Act.said(w: Whether) = if (this is Act.Remind) Act.Remind(this.text.ifBlank { Whether.say(w).replaceFirstChar(Char::uppercaseChar) }, Moment(inSeconds = 0), this.ring) else this
        /** "If the battery is below 30" alone is a rule for whenever it happens, and not a look at this moment. */
        fun rule(p: List<Token>, w: Whether) = !sky(w) && word != "unless" && w !is Whether.Clock && w !is Whether.Days && cue(text, p, now) != null
        /** What is to be done. "Remind me at 5 pm to…" keeps its time. */
        fun deeds(q: List<Token>): List<Act>? { val p = q.dropWhile { it.low in LEADS }; return (one(text, p, now)?.takeIf { it.gap == null }?.acts?.singleOrNull() as? Act.Remind)?.takeIf { it.at.time != null || it.at.date != null || it.at.days.isNotEmpty() || (it.at.inSeconds ?: 0) > 0 }?.let { listOf(it) } ?: acts(p) }
        fun heard(a: Act?) = a?.let { Heard(listOf(it), null, 955) }

        fun put(w: Whether, named: Boolean, rule: Boolean, a: List<Act>): Act? {
            val x = a.singleOrNull(); val goal = today.plusDays(ahead(w).toLong())
            fun at(m: Moment, then: List<Act>): Act { val d = m.next(now).toLocalDate(); return Act.Later(m, listOf(Act.Either(w.on(d, if (named) goal else d), then))) }
            return when {
                x is Act.Automate -> x.copy(acts = listOf(Act.Either(w, x.acts)), text = text)
                x is Act.Later -> at(x.at, x.acts)
                x is Act.Remind && x.at.every != null -> null
                x is Act.Remind && x.at.days.isNotEmpty() -> Act.Automate(Trigger.At(x.at.time ?: DAWN, x.at.days), listOf(Act.Either(w, listOf(x.said(w)))), text)
                x is Act.Remind && (x.at.time != null || x.at.date != null || (x.at.inSeconds ?: 0) > 0) -> at(if (x.at.inSeconds != null) x.at else x.at.copy(time = x.at.time ?: DAWN).next(now).let { Moment(date = it.toLocalDate().toString(), time = "%02d:%02d".format(it.hour, it.minute)) }, listOf(x.said(w)))
                rule -> null
                // An alarm has to be set the evening before, so the forecast for its day is asked now.
                a.any { it is Act.Alarm } -> if (x is Act.Alarm && x.days.isEmpty()) Act.Either(w.on(today, if (named) goal else today.atTime(x.hour, x.minute).let { d -> if (d.isAfter(now)) today else today.plusDays(1) }), a) else null
                sky(w) && ahead(w) > 0 -> Act.Later(Moment(date = goal.toString(), time = DAWN), listOf(Act.Either(w.on(goal, goal), a.map { it.said(w.on(goal, goal)) })))
                sky(w) && !named && a.all { it is Act.Remind } -> Act.Automate(Trigger.At(DAWN, Times.ALL), listOf(Act.Either(w, a.map { it.said(w) })), text)
                else -> Act.Either(w, a.map { it.said(w) })
            }
        }
        fun named(p: List<Token>) = p.any { it.low in setOf("today", "tomorrow", "tonight", "now", "outside", "later", "currently") }

        // The condition first: "if it rains tomorrow, remind me to take an umbrella", with a time or an occasion before it or without.
        val pre = t.subList(0, k).dropLastWhile { it.low in setOf(",", "and", "then", "but", "only") }.dropWhile { it.low in LEADS || it.low in Words.soft }
        for (end in rest.size - 1 downTo 2) {
            val w = so(rest.take(end)) ?: continue; val tail = rest.drop(end).dropWhile { it.low in setOf(",", "then") }; if (tail.isEmpty()) continue
            if (pre.size == 2 && pre[0].low == "remind" && pre[1].low == "me") { if (tail.size > 1 && tail[0].low in setOf("to", "about", "that")) return heard(put(w, named(rest.take(end)), rule(rest.take(end), w), listOf(Act.Remind(Words.slice(text, tail, 1, tail.size).replaceFirstChar(Char::uppercase), Moment(inSeconds = 0))))); continue }
            val a = deeds(tail) ?: continue
            if (pre.isEmpty()) return heard(put(w, named(rest.take(end)), rule(rest.take(end), w), a))
            val then = a.map { if (it is Act.Remind && (it.at.inSeconds == 0L || it.text.isBlank())) it.said(w) else it }
            Times.moment(pre, 0, now)?.takeIf { it.end == pre.size }?.value?.let { x ->
                // "Every morning" is before they leave the house, when it is about the weather.
                val m = if (sky(w) && x.time == "09:00" && pre.none { it.low.any(Char::isDigit) }) x.copy(time = DAWN) else x
                if (m.every != null) return null
                if (m.inSeconds != null) return heard(Act.Later(m, listOf(Act.Either(w, then)))); if (m.days.isNotEmpty()) return heard(Act.Automate(Trigger.At(m.time ?: DAWN, m.days), listOf(Act.Either(w, then)), text))
                val at = m.copy(time = m.time ?: DAWN).next(now); val d = at.toLocalDate(); return heard(Act.Later(Moment(date = d.toString(), time = "%02d:%02d".format(at.hour, at.minute)), listOf(Act.Either(w.on(d, d.plusDays(ahead(w).toLong())), then))))
            }
            whenAt(pre, 0)?.let { i -> cue(text, pre.drop(i), now) }?.let { c -> return heard(Act.Automate(c, listOf(Act.Either(w, then)), text)) }
            return null
        }
        // The condition last: "wake me at 6 unless it rains". It has to be all that follows, or it belongs to what is to be written.
        if (k < 2) return null; val w = so(rest) ?: return null; val head = t.subList(0, k).dropLastWhile { it.low in setOf(",", "but", "only", "and") }; if (head.isEmpty()) return null
        val told = head.joinToString(" ") { it.low }.let { it in TELL || it == "remind me" }
        // "Tell me if it rains tomorrow" is a question about the weather.
        if (told && sky(w) && word == "if" && head[0].low != "remind") return heard(Act.Weather(null, ahead(w)))
        val a = if (told) listOf(Act.Remind("", Moment(inSeconds = 0))).takeIf { sky(w) } else deeds(head) ?: understand(text, head, now)?.takeIf { it.gap == null }?.acts
        if (a.isNullOrEmpty() || a.any { it is Act.Ask || it is Act.Either || it is Act.Watch || it !is Act.Remind && !it.freeText.isNullOrBlank() }) return null
        return heard(put(w, named(rest), rule(rest, w), a))
    }

    private fun whenAt(t: List<Token>, i: Int): Int? {
        val a = t[i].low
        val b = t.getOrNull(i + 1)?.low
        return when {
            a in setOf("when", "whenever", "jab", "once", "if", "agar", "anytime") -> if (b in setOf("bhi", "ever")) i + 2 else i + 1
            a in setOf("every", "each") && b == "time" -> i + 2
            a == "as" && b == "soon" && t.getOrNull(i + 2)?.low == "as" -> i + 3
            else -> null
        }
    }

    private fun cue(text: String, t: List<Token>, now: LocalDateTime): Trigger? {
        var p = t
        while (p.isNotEmpty() && p.last().low in setOf(",", "then", "tab", "toh", "to")) p = p.dropLast(1)
        if (p.isEmpty()) return null
        return (Matcher(text, p, lexicon, now).best(Rules.cues)?.out as? Do)?.acts?.singleOrNull()?.let { (it as Act.Automate).trigger }
    }

    // ---- Routines, links and follow-ups ----

    /** "Stop reminding me about the umbrella", "delete my morning routine", and "switch it on again" right after that. */
    private fun standing(text: String, last: Act?): Reading? {
        (last as? Act.Plans)?.let { Standing.after(text, it) }?.let { return Reading(text, listOf(it), firm = true) }
        val r = Standing.asked(text, lexicon.plans, clock()) { settle(it, null) } ?: return null; val a = r.acts.firstOrNull() as? Act.Plans ?: return r
        // "Remove the reminder in Keep" is about that app, unless one of hers has to do with it.
        val app = Early.mentioned(text, lexicon.apps) ?: return r
        return r.takeIf { lexicon.plans().any { p -> p.id in a.ids && Names.plain(app.label) in Names.plain(p.name + " " + p.deeds.joinToString(" ") { Say.plan(it).big }) } }
    }

    private fun routine(text: String): Reading? {
        if (lexicon.routines.isEmpty()) return null
        var said = Names.plain(text)
        for (lead in listOf("run ", "start ", "do ", "begin ", "play ", "launch ", "tara ", "hey tara ")) if (said.startsWith(lead)) said = said.removePrefix(lead)
        for (tail in listOf(" routine", " mode", " karo", " chalao", " shuru karo")) if (said.endsWith(tail)) said = said.removeSuffix(tail)
        // "Start my wind down routine", unless one of them is really called "My evening".
        if (lexicon.routines.none { Names.plain(it.name).let { n -> n == said || n.startsWith("my ") || n.startsWith("the ") } }) said = said.removePrefix("my ").removePrefix("the ")
        // "Check the attendance of chemistry", after she was shown how it goes for physics.
        for (r in lexicon.routines) r.say?.let { s ->
            val p = Names.plain(s.replace(ITEM, " qqq ")).split(' ').joinToString(" ") { if (it == "qqq") "(.{2,60}?)" else Regex.escape(it) }; val m = Regex("^$p$").find(said) ?: return@let; val low = m.groupValues[1].split(' ')
            val t = Words.split(text); val i = (0..t.size - low.size).firstOrNull { k -> low.indices.all { t[k + it].low == low[it] } }; return Reading(text, listOf(Act.Run(r.id, if (i == null) m.groupValues[1] else text.substring(t[i].start, t[i + low.size - 1].end))))
        }
        val hit = lexicon.routines.filter { r ->
            val n = Names.plain(r.name)
            n.isNotEmpty() && (said == n || n == Names.plain(text) || (r.takesItem && said.startsWith("$n ")))
        }.maxByOrNull { it.name.length } ?: return null
        val name = Names.plain(hit.name)
        if (!hit.takesItem) return Reading(text, listOf(Act.Run(hit.id)))
        // Word for word what she was shown.
        if (hit.say != null) return Reading(text, listOf(Act.Run(hit.id, hit.sample)))
        // Take the item from the text as typed, so its capitals survive.
        val t = Words.split(text)
        val words = name.split(' ')
        val at = (0..t.size - words.size).firstOrNull { i -> words.indices.all { t[i + it].low == words[it] } } ?: 0
        val item = Words.slice(text, t, at + words.size, t.size)
        if (item.isEmpty() || item.lowercase() in setOf("mode", "routine", "karo", "please", "now")) return Reading(text, gap = Gap("${hit.name} what?", listOfNotNull(hit.sample).map { Choice(it, "${hit.name} $it") }, hit.name))
        return if (Routine.usable(item)) Reading(text, listOf(Act.Run(hit.id, item))) else null
    }

    /**
     * "Go to openlibrary.org and search for wings of fire": the address opens at once, in one step and without anybody typing it, and the rest is done there.
     * Spoken it is "open library dot org".
     */
    private fun visit(text: String): List<Act>? {
        var s = text.trim().trimEnd('.', '!', '?').replace(Regex("\\s+"), " "); val spoken = DOT.containsMatchIn(s); if (spoken) s = DOT.replace(s) { "." + it.groupValues[1].lowercase() }
        val m = (if (spoken) VISITS_SAID else VISITS).find(s) ?: return null
        val host = (if (spoken) m.groupValues[2].lowercase().split(' ').joinToString("") { w -> DIGITS.indexOf(w).takeIf { it >= 0 }?.toString() ?: w } else m.groupValues[2].lowercase()); if (host.substringAfterLast('.') !in TLDS || host.count { it == '.' } == 0) return null
        val url = Act.Link("https://$host${m.groupValues[3]}"); val rest = m.groupValues[4].trim(); val named = m.groupValues[1].trim(); if (rest.isEmpty() && named.isEmpty()) return listOf(url)
        val web = named.takeIf { it.isNotEmpty() }?.let { lexicon.appFinder.only(it)?.item }?.takeIf { it.id in BROWSERS } ?: lexicon.apps.firstOrNull { it.id == lexicon.browser } ?: lexicon.apps.firstOrNull { it.id in BROWSERS } ?: return null
        return if (rest.isEmpty()) listOf(url) else listOf(url, Act.Job(rest.replaceFirstChar(Char::uppercase), web.label, web.id))
    }

    private fun link(text: String): Act? {
        val s = text.replace(Regex("""^(?i)(please\s+)?(open|go to|visit|browse|load|show me)\s+"""), "").trim().trimEnd('.', '!')
        if (s.contains(' ') || !s.contains('.')) return null
        val full = Regex("""(?i)^https?://[^\s]+\.[^\s]+$""")
        if (full.matches(s)) return Act.Link(s)
        val m = Regex("""(?i)^([a-z0-9][a-z0-9-]*\.)+([a-z]{2,})(/[^\s]*)?$""").find(s) ?: return null
        return if (m.groupValues[2].lowercase() in TLDS) Act.Link("https://$s") else null
    }

    /** "make it 15", "a bit louder", "no, 7:30". Reads a short reply in the light of what just happened. */
    fun follow(text: String, tokens: List<Token>, last: Act, now: LocalDateTime, joined: Boolean = false): Act? {
        var t = tokens
        var led = joined
        loop@ while (t.isNotEmpty()) {
            for (l in FOLLOW) if (t.size > l.size && l.indices.all { t[it].low == l[it] }) { t = t.drop(l.size); led = true; continue@loop }
            break
        }
        if (t.isNotEmpty() && t.last().low == "instead" && t.size > 1) { t = t.dropLast(1); led = true }
        if (t.isEmpty()) return null
        fun <T> whole(h: Hit<T>?): T? = h?.takeIf { x -> (x.end until t.size).all { t[it].low in Words.soft } }?.value
        val words = Words.slice(text, t, 0, t.size)
        return when (last) {
            is Act.Timer -> whole(Times.duration(t, 0, bare = true))?.let { last.copy(seconds = it) }
            is Act.Alarm -> whole(Times.moment(t, 0, now, Purpose.WAKE))?.let { m -> m.time?.let { LocalTime.parse(it) } }?.let { last.copy(hour = it.hour, minute = it.minute) }
            is Act.Remind -> whole(Times.moment(t, 0, now))?.let { last.copy(at = it) }
            is Act.Event -> whole(Times.moment(t, 0, now))?.let { last.copy(at = it) }
            is Act.Volume, is Act.Mute -> {
                val sound = (last as? Act.Volume)?.sound ?: (last as Act.Mute).sound
                val word = Token("volume", "volume", 0, 0)
                val a = Controls.read(listOf(word) + t)?.first?.singleOrNull()
                    ?: (if (t.any { it.low in MORE }) Controls.read(listOf(word) + t.map { if (it.low in MORE) it.copy(low = if (last is Act.Volume && last.level.relative && last.level.percent < 0) "down" else "up") else it })?.first?.singleOrNull() else null)
                when (a) { is Act.Volume -> a.copy(sound = sound); is Act.Mute -> a.copy(sound = sound); else -> null }
            }
            is Act.Brightness -> {
                val word = Token("brightness", "brightness", 0, 0)
                val down = last.level?.relative == true && last.level.percent < 0
                Controls.read(listOf(word) + t.map { if (it.low in MORE) it.copy(low = if (down) "down" else "up") else it })?.first?.singleOrNull()?.takeIf { it is Act.Brightness }
            }
            is Act.Torch -> flip(t)?.let { last.copy(to = it) }
            is Act.Toggle -> flip(t)?.let { last.copy(to = it) }
            is Act.Quiet -> flip(t)?.let { last.copy(to = it) }
            is Act.Search -> if (led && !joined) last.copy(query = words) else null
            is Act.Play -> if (led && !joined) last.copy(query = words) else null
            is Act.Directions -> if (led && !joined) last.copy(to = words) else null
            is Act.Place -> if (led && !joined) last.copy(query = words) else null
            is Act.Weather -> if (led && !joined) Times.date(t, 0, now.toLocalDate())?.takeIf { it.end == t.size }?.let {
                last.copy(inDays = java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), it.value).toInt()) } ?: last.copy(place = words) else null
            is Act.Call -> if (led && !joined) last.copy(who = words) else null
            // "Add a hat", "make it blue": the drawing that is still on the page.
            is Act.Draw -> if (!joined && !last.here && tokens.size > 1 && tokens[0].low in setOf("add", "make", "give", "put", "change", "remove", "colour", "color", "paint", "turn", "now", "without", "with", "more", "less", "take", "draw")) Act.Draw(text.trim(), again = true) else null
            is Act.Message -> when {
                !led || joined -> null
                t.first().low in setOf("say", "tell") && t.size > 1 -> last.copy(text = Words.slice(text, t, 1, t.size))
                t.first().low == "to" && t.size > 1 -> last.copy(who = Words.slice(text, t, 1, t.size))
                else -> Channel.entries.firstOrNull { it.label.equals(words.removePrefix("on "), true) }?.let { last.copy(via = it) }
            }
            else -> null
        }
    }

    private fun flip(t: List<Token>): Switch? {
        val on = t.any { it.low in Controls.ON }
        val off = t.any { it.low in Controls.OFF }
        if (on == off || t.any { it.low !in Controls.ON && it.low !in Controls.OFF && it.low !in Words.soft && it.low !in setOf("turn", "switch", "it", "back") }) return null
        return if (on) Switch.ON else Switch.OFF
    }

    companion object {
        private val TELLS = Regex("^(?:(?:please|can you|could you|will you|hey|ok|okay|now|just|so|and|tara) )*(?:tell|inform|give|show|teach|explain|message|text|send|ask) (?:to )?(?:me|us)\\b")
        private const val BEFORE = "(?:(?:please|can you|could you|will you|just|now|ok|okay|yeah|yes|no|hey|tara|and|then|bro|so) )*"
        private val CLEARS = Regex("^$BEFORE(?:close|clear|kill|exit|shut|remove|end|quit|swipe away)(?: down| out)? (?:all|every)(?: of)?(?: the| my| these| those)?(?: other| open| opened| running| background| recent)* (?:apps?|applications?)(?: (?:in|from|running in|open in|on)(?: the| my)? (?:background|recents?|recent apps|phone))?(?: (?:please|now|yaar|bro))*$|^${BEFORE}clear (?:the |my )?(?:recents|recent apps|background apps)$")
        private val HOMES = Regex("^$BEFORE(?:go|come|take me|get|get me|move|return|bring me|switch|jump|back)(?: me)?(?: back)?(?: to)?(?: the| my)? home ?(?:screen|page|tab|menu)(?: and)?(?: close (?:the |this )?(?:app|it))?(?: (?:please|now|yaar|bro|only))*$")
        private val REDRAWS = Regex("\\b(?:redraw|re draw|read draw|draw (?:it |this |that )?(?:again|better|properly|correctly|proper)|again|wrong|not (?:right|correct|good|like that)|better|properly|accurate|accurately|correctly|improve|more detail|detailed|realistic|bad|ugly)\\b")
        private val ABOUT = Regex("\\b(?:draw|drew|drawing|redraw|image|picture|sketch|it|this|that)\\b")
        private val UNDOES = Regex("\\b(?:reminders?|alarms?|timers?|notes?)\\b.*\\b(?:cancel|delete|remove|hatao|clear|off|show|list)\\b")
        private val FINDS = Regex("^(?:(?:please|can you|could you|let me|just|now|ok|okay) )*(?:find|search|look for|get|see) (?:it|that|this|them|him|her|one)(?: (?:for me|please|now))*$")
        private val LIKES = Regex("^(?:(?:please|can you|could you|now|ok|okay) )*(?:like|love|heart|dislike) (?:this|that|the|it)(?: (?:song|track|video|reel|post|photo|picture|short|one|tweet|please|now|too|also))*$")
        private val WITHIN = Regex("(?i)^((?:(?:please|can you|could you|hey|ok|okay|tara|now)[\\s,]+)*(?:open|go to|show(?: me)?|find|take me to|see|view|check|bring up|pull up)\\s+.{2,60}?)\\s+(?:in|on|from|inside|within|under)\\s+(?:the |my )?(.{2,30}?)(?: app)?[.!?]?$")
        private val DOT = Regex("(?i)\\s*\\bdot\\s+(com|org|in|net|io|co|gov|edu|info|dev|ai|app|tv|me|ac|nic)\\b"); private val DIGITS = "zero one two three four five six seven eight nine".split(' ')
        private const val GOES = "(?i)^\\W*(?:please |can you |could you |ok(?:ay)?,? |now |hey |tara,? |just )*(?:(?:open|launch|start|use) (?:the |my )?((?:\\w+ ){0,2}?(?:chrome|browser|firefox|brave|edge|opera|internet))(?:,| and(?: then)?| then)? )?(?:go to|open|visit|browse|load|show me|take me to|navigate to|check|get on)\\s+(?:the |website |site |web ?page |page )*(?:https?://)?"
        private const val THEN = "(?:\\s*,?\\s*(?:and then|and|then|,)\\s+(.+))?$"
        private val VISITS = Regex(GOES + "((?:[a-z0-9][a-z0-9-]*\\.)+[a-z]{2,})(/\\S*)?" + THEN); private val VISITS_SAID = Regex(GOES + "((?:[a-z0-9][a-z0-9-]* ){0,3}(?:[a-z0-9][a-z0-9-]*\\.)+[a-z]{2,})(/\\S*)?" + THEN)
        private val OPENS = Regex("(?i)^(?:(?:please|can you|could you|hey|ok|okay|tara|now)[\\s,]+)*(?:open|go to|show|find|take me to|see|view|check|bring up|pull up)\\b")
        private val ROAMS = Regex("(?i)^(?:(?:please|can you|could you|will you|hey|ok|okay|tara|now|go and|go)[\\s,]+)*(?:learn|get to know|explore|study|map(?: out)?|look around(?: in)?|walk through|find your way (?:around|in|through)|learn your way (?:around|in|through)) (?:the |my )?(.{2,40}?)[.!]?$")
        private val HOWTO = Regex("(?i)^(?:(?:please|can you|could you|will you|hey|ok|okay|tara|now|just)[\\s,]+)*(?:show me (?:how (?:to|i can|i could|do i|you)|the way to)|teach me (?:how )?to|guide me (?:through (?:how to )?|to |how to |on how to )|walk me through (?:how to )?|help me learn (?:how )?to|i want to learn (?:how )?to|how (?:do|can|could|should|would) (?:i|we|you) |how to |tell me how to )(.+)$")
        private val STEPS = Regex("(?i)^(?:(?:please|can you|could you|help me|hey|tara)[\\s,]+)*(.+?) step by step[.!?]?$")
        private val SETTING = Regex("\\b(?:wi ?fi|bluetooth|hotspot|ring ?tone|wallpaper|brightness|dark (?:mode|theme)|light (?:mode|theme)|font|(?:text|letters?|screen|display|writing) (?:size|bigger|larger|smaller)|screen (?:lock|timeout|time out|saver)|finger ?print|face unlock|battery saver|power saving|notification sounds?|system language|phone language|storage|airplane mode|flight mode|mobile data|data usage|sim card|auto ?rotat\\w+|do not disturb|dnd|nfc|vpn|(?:software|system|phone) update|default (?:app|browser)|always on display|lock ?screen|home ?screen|app permissions?|permissions)\\b")
        private val PHONE = Regex("\\b(?:phone|mobile|apps?|contacts?|number|calls?|messages?|chats?|groups?|status|story|reels?|posts?|profile|accounts?|photos?|pictures?|videos?|gallery|albums?|files?|pdf|downloads?|screenshots?|alarms?|reminders?|e?mails?|attachment|block|mute|unmute|archive|backup|install|uninstall|update|share|scan|qr|widgets?|icons?|folders?|settings?|button|tab|menu|cart|order|tickets?|ride|cab)\\b")
        private val ASIDE = Regex("""(?i)[\s,;.]+(and\s+|please\s+|just\s+)?(look\s+it\s+up|check(\s+it)?|find\s+out|have\s+a\s+look)(\s+for\s+me)?(\s+in\s+(the\s+|my\s+)?settings(\s+app)?)?[.!?\s]*$""")
        private val TELL = setOf("tell me", "let me know", "notify me", "alert me", "ping me", "inform me", "warn me", "say so", "send me a notification", "beep")
        /** Verbs for things people do inside apps. */
        private val WORK = """post upload order book buy like dislike comment follow unfollow subscribe unsubscribe delete edit change turn switch enable disable block unblock archive pin star save bookmark download add remove join leave rate
            review report fill compare cancel schedule share react vote clear empty update figure mark unmark rename move sort filter create make set write count collect claim request apply invite mute unmute hide unhide shuffle queue reserve track
            return exchange tag withdraw complete finish accept reject react forward resend backup restore sync connect disconnect export import print crop merge split""".split(Regex("\\s+")).toSet()
        /** Verbs that make sense about whatever is on the screen. */
        private val ON_SCREEN = "like dislike comment follow unfollow subscribe unsubscribe archive star bookmark save skip react upvote downvote rate fill complete submit select translate expand collapse play pause accept reject dismiss close delete reply forward repost retweet".split(' ').toSet()
        private val RANKS = "cheapest best latest newest oldest first second third fourth fifth last top highest lowest nearest most least biggest smallest fastest longest shortest favourite favorite popular recent".split(' ').toSet()
        internal fun ranked(q: String) = Words.split(q).let { t -> t.size > 1 && t.take(3).any { it.low in RANKS } }
        /** "like this" before "video" is about the video on the screen. */
        internal fun isHere(q: String) = Words.split(q).let { t -> t.size > 1 && t[0].low in ON_SCREEN && t[1].low in setOf("this", "that", "the", "these") }
        /** True when [q] starts like something to do rather than something to look up. */
        internal fun isWork(q: String) = Words.split(q).let { t -> t.size > 1 && t[0].low in WORK && t[0].low !in setOf("star", "like", "review", "rate", "track", "split", "crop", "print", "report", "tag") || t.size > 2 && t[0].low in setOf("like", "rate", "track", "report", "tag", "review") && t[1].low in setOf("this", "the", "my", "that", "it") }

        private val JOINTS = setOf("and", "then", "aur", "phir", "fir", ",", ";", "plus", "also", "next")
        private val FIRM = setOf("then", "phir", "fir", ";", "next")
        /** When it is looked up whether it rains, if nobody says when. */
        private const val DAWN = "07:00"; private val IFS = setOf("if", "agar", "unless", "when", "whenever")
        private val LEADS = setOf(",", "then", "to", "tab", "toh", "please", "and", ":", "automatically", "just")
        private val MORE = setOf("more", "aur", "again", "further")
        private val VERBS = setOf(
            "open", "launch", "turn", "set", "switch", "play", "call", "text", "message", "send", "search", "navigate", "start", "remind", "wake", "mute", "unmute",
            "increase", "decrease", "lower", "raise", "take", "lock", "enable", "disable", "pause", "stop", "note", "add", "show", "read", "translate", "scroll"
        )
        private val NOUNS = setOf("volume", "brightness", "torch", "flashlight", "wifi", "bluetooth", "dnd", "timer", "alarm", "hotspot", "screenshot")
        private val FOLLOW = """
            no|nope|nahi|actually|sorry|wait|i mean|i meant|make it|make that|make this|change it to|change that to|change to|set it to|rather|and|also|what about|how about|instead|then|,|ok|okay|not that|to|another one|another|one more|for
        """.trim().split('|').map { it.split(' ') }
        private val TLDS = "com org net in io dev ai app edu gov co me tv xyz info uk us ca de fr jp au so sh gg ly be to live site online store tech cloud blog news wiki page link".split(' ').toSet()

        val languages: Map<String, String> = """
            english en|hindi hi|kannada kn|tamil ta|telugu te|malayalam ml|marathi mr|bengali bn|bangla bn|gujarati gu|punjabi pa|urdu ur|odia or|assamese as|sanskrit sa|nepali ne
            french fr|german de|spanish es|italian it|portuguese pt|japanese ja|korean ko|chinese zh-CN|mandarin zh-CN|russian ru|arabic ar|dutch nl|turkish tr|thai th|vietnamese vi
            indonesian id|malay ms|swahili sw|greek el|hebrew iw|persian fa|polish pl|swedish sv|ukrainian uk|latin la
        """.trim().split('|', '\n').associate { val (a, b) = it.trim().split(' '); a to b }

        private fun <T> table(vararg rows: Pair<String, T>): List<Pair<List<String>, T>> =
            rows.flatMap { (names, v) -> names.split('|').map { it.split(' ') to v } }.sortedByDescending { it.first.size }

        private fun <T> lookup(table: List<Pair<List<String>, T>>, t: List<Token>, i: Int): Hit<T>? =
            table.firstOrNull { (w, _) -> w.indices.all { t.getOrNull(i + it)?.low == w[it] } }?.let { Hit(it.second, i + it.first.size) }

        private val pages = table(
            "wifi|wlan" to Page.WIFI, "bluetooth|bt" to Page.BLUETOOTH, "display|screen|brightness" to Page.DISPLAY,
            "sound|sounds|volume|sound and vibration|ringtone|audio" to Page.SOUND, "battery|power" to Page.BATTERY, "storage" to Page.STORAGE,
            "apps|app|application|applications" to Page.APPS, "location|gps" to Page.LOCATION, "security|security and privacy|fingerprint|screen lock" to Page.SECURITY, "privacy" to Page.PRIVACY,
            "accessibility" to Page.ACCESSIBILITY, "language|languages|language and input" to Page.LANGUAGE, "date and time|date|time|time zone" to Page.DATE,
            "about phone|about" to Page.ABOUT, "developer|developer options|developers" to Page.DEVELOPER, "notification|notifications" to Page.NOTIFICATIONS,
            "keyboard|input" to Page.KEYBOARD, "data|data usage|mobile data|sim|sim card" to Page.DATA, "internet|network|network and internet|networks|connection|connections" to Page.INTERNET,
            "hotspot|tethering|hotspot and tethering" to Page.HOTSPOT, "nfc" to Page.NFC, "vpn" to Page.VPN, "wallpaper|wallpapers" to Page.WALLPAPER,
            "account|accounts" to Page.ACCOUNTS, "print|printing|printer|printers" to Page.PRINT, "cast|casting|screen cast" to Page.CAST, "default apps|default app" to Page.DEFAULT_APPS,
            "airplane|airplane mode|aeroplane mode|flight mode" to Page.AIRPLANE, "battery saver|power saving" to Page.BATTERY_SAVER, "do not disturb|dnd" to Page.DO_NOT_DISTURB,
            "update|updates|system update|software update" to Page.UPDATE
        )
        private val radios = table(
            "wifi|wlan" to Radio.WIFI, "bluetooth|bt" to Radio.BLUETOOTH,
            "mobile data|cellular data|cellular|data|mobile internet|mobile network" to Radio.MOBILE_DATA,
            "airplane mode|airplane|aeroplane mode|aeroplane|flight mode|plane mode|flight" to Radio.AIRPLANE,
            "hotspot|mobile hotspot|portable hotspot|tethering" to Radio.HOTSPOT, "location|gps|location services" to Radio.LOCATION,
            "battery saver|battery saver mode|battery saving mode|power saver|power saving|power saving mode|low power mode|power saver mode" to Radio.BATTERY_SAVER,
            "dark mode|dark theme|night mode|dark" to Radio.DARK_MODE, "autorotate|rotation|screen rotation|auto rotate mode|rotate screen" to Radio.AUTO_ROTATE, "nfc" to Radio.NFC,
            "night light|eye comfort|eye comfort shield|eye comfort mode|blue light filter|night shift" to Radio.NIGHT_LIGHT, "data saver|data saver mode" to Radio.DATA_SAVER
        )

        internal fun page(t: List<Token>, i: Int) = lookup(pages, t, i)
        internal fun radio(t: List<Token>, i: Int) = lookup(radios, t, i)
    }
}

/** "Torch for five minutes" means on, whatever it is now. */
private fun Act.wished(): Act = when (this) {
    is Act.Torch -> if (to == Switch.TOGGLE) copy(to = Switch.ON) else this
    is Act.Toggle -> if (to == Switch.TOGGLE) copy(to = Switch.ON) else this
    is Act.Quiet -> if (to == Switch.TOGGLE) copy(to = Switch.ON) else this
    else -> this
}

/** Acts that can be put back, so "for an hour" makes sense. */
val Act.canRevert: Boolean
    get() = this is Act.Torch || this is Act.Volume || this is Act.Mute || this is Act.Ringer || this is Act.Quiet || this is Act.Brightness ||
        this is Act.Toggle || this is Act.ScreenTimeout

/** Acts that make sense later on their own. */
val Act.canWait: Boolean
    get() = canRevert || this is Act.Media || this is Act.Play || this is Act.Open || this is Act.Press || this is Act.Run || this is Act.Search ||
        this is Act.Directions || this is Act.Link || this is Act.Briefly || this is Act.Inbox || this is Act.Weather || this is Act.Agenda || this is Act.Tell ||
        this is Act.Message || this is Act.Call || this is Act.Timer || this is Act.Wait || this is Act.Camera || this is Act.Settings || this is Act.Notes ||
        this is Act.Stopwatch || this is Act.Copy || this is Act.Note || this is Act.Remind
