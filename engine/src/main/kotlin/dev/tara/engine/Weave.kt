package dev.tara.engine

/** What words said in the middle of a job mean for it. */
sealed interface Aside {
    /** The picture, or where it goes, is to be different. These take the place of what they change. */
    data class Change(val acts: List<Act>, /** Instead of what was meant before, and not as well. */ val swap: Boolean = false) : Aside
    /** The job waits while [then] is done. With [back] it goes on by itself afterwards, because they said "first". */
    data class Pause(val then: Reading?, val back: Boolean) : Aside
    data object Resume : Aside
    data object Stop : Aside
}

/**
 * Makes one job out of a sentence with several steps, even when they happen in different apps: what the first step makes,
 * a picture for example, is what "it" means in the next. The rules read each step they know. The model that lives in the
 * app finds the steps, and stands in where nobody has written a rule for a wording.
 */
class Weave(private val lexicon: Lexicon, private val reader: Reader, private val sense: Sense? = Sense.own) {
    private val deeds = Deeds(lexicon, reader)
    private val apps: Set<String> by lazy { lexicon.apps.flatMap { a -> val p = Names.plain(a.label); Names.others(p) + p }.filter { it.length > 1 || it == "x" }.toSet() + SAID }
    private val people: Set<String> by lazy { lexicon.people.flatMap { Names.plain(it.name).split(' ') }.filter { it.length > 2 }.toSet() }

    fun parts(text: String): List<Clause> = sense?.read(text, apps, people).orEmpty().map { c ->
        // Nobody hangs up without saying so. "Call Rahal" is somebody she doesn't know.
        if (c.kind != Kind.HANGUP || HANGS.containsMatchIn(c.words)) c else CALLS.find(c.words)?.let { m -> Clause(Kind.CALL, .9f, c.words, mapOf(Sort.WHO to m.groupValues[1])) } ?: c
    }
    private val HANGS = Regex("(?i)\\b(?:hang|end|cut|disconnect|reject|decline|drop|finish|off|over|done|stop|close|ignore|leave|terminate|silence|dismiss|quit|bye|not|don'?t|kaat\\w*|kato|kat|band|rakh\\w*|pett\\w*)\\b")
    private val CALLS = Regex("(?i)^(?:(?:please|can you|could you|now|just|hey|ok|okay|tara) )*(?:call|phone|dial|ring)(?: up)? (?!(?:me|him|her|them|back|it|this|that)\\b)(.+?)(?: now| please)?$")

    /**
     * [r] is how the rules read [text]. A better reading if there is one, otherwise null. [hand] says that the picture she
     * holds was the last thing anybody talked about, so "it" is that. If she only still has it ([held]), it has to be called
     * a picture: "make it bigger" in front of a video is about the video.
     */
    fun read(text: String, r: Reading, hand: Boolean = false, held: Boolean = hand): Reading? {
        if (r.declined) return null
        // An address and what is to be done there belong together, and so do an app and what is to be seen in it.
        if (r.acts.size == 2 && r.acts[0] is Act.Link && r.acts[1] is Act.Job) return null
        val p = joined(parts(text)); if (p.isEmpty()) return null
        if ((r.acts.singleOrNull() as? Act.Job)?.id != null && p.size == 2 && p[0].kind == Kind.OPEN && p[1].kind == Kind.FETCH) return null
        val w = Names.plain(text)
        if (r.gap != null) return wishes(text, r, p)
        // "Share my latest screenshot with Priya" is two steps in one breath, so the model wavers between them. What it is about is plain all the same.
        val both = p.singleOrNull()?.takeIf { it.kind == Kind.GIVE || it.kind == Kind.POST || it.kind == Kind.FETCH || it.kind == Kind.MESSAGE && it[Sort.TEXT] == null }?.let { x -> fresh(x.words) != null && (x[Sort.WHO] != null || x[Sort.APP] != null) } == true
        if (both) p.single().let { x -> picture(listOf(Clause(if (x[Sort.WHO] != null) Kind.GIVE else Kind.POST, 1f, x.words, x.slots)), hand) }?.let { return Reading(text, it) }
        val mine = hand || held && SHOWN.containsMatchIn(w) && !LATEST.containsMatchIn(w)
        if (pictorial(p, w, mine)) return if (p.minOf { it.sure } < .5) null else picture(p, mine)?.let { Reading(text, it, sure = p.minOf { x -> x.sure } > .7f) }
        // "Take a selfie" means that she takes it. Only "open the camera" leaves that to the person.
        if (r.acts.any { it is Act.Camera } && TAKES.containsMatchIn(w)) return Reading(text, r.acts.map { a -> if (a is Act.Camera && (a.shot == Shot.SELFIE || a.shot == Shot.PHOTO)) Act.Snap(a.shot == Shot.SELFIE) else a })
        return wishes(text, r, p)
    }

    /** "WhatsApp Ananya and ask her if she's coming" is one message, and "turn it down, reduce it a bit" is one wish said twice. */
    private fun joined(p: List<Clause>): List<Clause> {
        val out = ArrayList<Clause>()
        for (x in p) {
            val q = out.lastOrNull(); val about = x[Sort.WHO]?.let { HER.containsMatchIn(Names.plain(it)) } == true
            if (q != null && q.kind == Kind.MESSAGE && x.kind == Kind.MESSAGE && q[Sort.WHO] != null && q[Sort.TEXT] == null && about && x[Sort.TEXT] != null) { out[out.size - 1] = Clause(Kind.MESSAGE, minOf(q.sure, x.sure), q.words + " " + x.words, q.slots + (Sort.TEXT to x[Sort.TEXT]!!)); continue }
            if (q != null && q.kind == x.kind && x.slots.isEmpty() && x.kind !in MANY) { out[out.size - 1] = Clause(q.kind, maxOf(q.sure, x.sure), q.words + " " + x.words, q.slots); continue }
            out += x
        }
        return out
    }

    /**
     * What the model makes of a request, next to what the rules made of it ([r]). The rules are exact where every word is
     * theirs, so they keep what they are certain of. But they take any words for a title or a name, and there the model knows
     * better: "put the phone on silent for the meeting" is no song.
     */
    private fun wishes(text: String, r: Reading, p: List<Clause>): Reading? {
        val lost = r.gap == null && r.acts.singleOrNull().let { it is Act.Ask && it.about == null }
        val loose = r.gap != null || !r.sure || r.acts.any(::loose)
        if (!lost && !loose || p.any { it.kind == Kind.NONE }) return null
        val low = p.minOf { it.sure }; if (low < (if (lost) .5f else .8f)) return if (lost) doubt(text, p) else null
        val d = p.map { deeds.of(it) ?: return null }
        // Something is still missing. The rules may know what to ask for, and what they know already is worth more than a question.
        d.firstOrNull { it.gap != null }?.let { g -> return if (p.size == 1 && lost) Reading(text, gap = g.gap) else null }
        val acts = d.flatMap { it.acts }; if (acts.isEmpty()) return null
        // What is written to somebody goes on until it is said that something else comes. "And call Rahul" may well be part of it.
        if (p.size > 1 && r.gap == null && r.acts.singleOrNull()?.dictated == true && !THEN.containsMatchIn(Names.plain(text))) return null
        if (r.gap != null && acts.any { it is Act.Message && it.text == null || it is Act.Job || it is Act.Compose }) return null
        // The rules have found the app it is to happen in, and the model has read past it.
        if (r.acts.singleOrNull().let { it is Act.Job && it.id != null } && acts.none { a -> a is Act.Job && a.id != null || a is Act.Open || a is Act.Post || a is Act.Message || a is Act.Search || a is Act.Play }) return null
        val a = r.acts.singleOrNull(); val b = acts.singleOrNull(); val w = Names.plain(text)
        if (a is Act.Mail && (b is Act.Compose || b is Act.Mail)) return null
        // Whoever says "search for" wants to search, and a shop with a thing beside it is a search there.
        if (a is Act.Search && !LEFT.containsMatchIn(Names.plain(a.query)) && (SEEKS.containsMatchIn(w) || a.site != Site.WEB && (b is Act.Play || b is Act.Search || b is Act.Job && b.app.equals(a.site.label, true)) || b is Act.Play && !PLAYS.containsMatchIn(w))) return null
        // They agree on what it is. Then the words are read better by the one who reads them exactly.
        if (!lost && r.gap == null && r.acts.map { it::class } == acts.map { it::class } && !worse(r.acts, acts)) return null
        return Reading(text, acts, sure = low >= .75f)
    }

    /** Acts for which the rules take whatever words are left. */
    private fun loose(a: Act): Boolean = when (a) {
        is Act.Type -> a.into == null
        is Act.Play, is Act.Search, is Act.Tap, is Act.Share, is Act.Copy, is Act.Place, is Act.Message, is Act.Mail, is Act.Reply, is Act.Directions, is Act.Note, is Act.Notes, is Act.Event -> true
        is Act.Open -> a.id == null; is Act.Call -> lexicon.peopleFinder.only(a.who) == null; is Act.Timer -> a.label != null; is Act.Weather -> a.place != null; is Act.Job -> true
        else -> false
    }

    /** Whether the rules swallowed words that belong to no name: "and ask her if she is coming" is no message. */
    private fun worse(r: List<Act>, m: List<Act>): Boolean = r.zip(m).any { (a, b) -> when { a is Act.Message && b is Act.Message -> Names.plain(a.text.orEmpty()).startsWith("and ") || b.text != null && a.text != null && a.who != null && b.who != null && Names.plain(a.who).split(' ').size > Names.plain(b.who).split(' ').size + 1
        a is Act.Reply && b is Act.Reply -> a.text.length > b.text.length + 3 && Names.plain(a.text).endsWith(Names.plain(b.text))
        a is Act.Weather && b is Act.Weather -> a.place != null && b.place == null; a is Act.Open && b is Act.Open -> a.id == null && b.id != null; else -> false } }

    /** Two things it could be, and no way to tell. Asking takes one tap, and doing the wrong thing costs more than that. */
    private fun doubt(text: String, p: List<Clause>): Reading? {
        val x = p.singleOrNull()?.takeIf { it.sure >= .25f && it.rival >= .12f } ?: return null
        fun say(k: Kind): Choice? { val a = deeds.of(Clause(k, 1f, x.words, x.slots))?.takeIf { it.gap == null }?.acts?.singleOrNull()?.takeIf { it !is Act.Ask && it !is Act.Job } ?: return null; val s = Say.line(a); return Choice(s.replaceFirstChar(Char::uppercase), s) }
        val c = listOfNotNull(say(x.kind), say(x.other)).distinctBy { it.say }
        return if (c.size == 2) Reading(text, gap = Gap("What did you mean?", c)) else null
    }

    private fun pictorial(p: List<Clause>, w: String, hand: Boolean): Boolean {
        val shown = SHOWN.containsMatchIn(w)
        // "What is a selfie" wants to know, and not to be photographed.
        if (p.size == 1 && ASKS.containsMatchIn(w)) return false
        return p.any { x -> when (x.kind) {
            // "Open the camera" leaves the picture to whoever said it.
            Kind.SELFIE, Kind.PHOTO -> x.sure > .5 && (p.size > 1 || TAKES.containsMatchIn(Names.plain(x.words)) || SHOWN.containsMatchIn(Names.plain(x.words)))
            Kind.FETCH -> shown
            Kind.SCREENSHOT -> p.size > 1 && p.any { it.kind == Kind.GIVE || it.kind == Kind.POST || it.kind == Kind.EDIT }
            Kind.EDIT -> hand || shown || p.size > 1 && p.any { it.kind == Kind.SELFIE || it.kind == Kind.PHOTO }
            Kind.KEEP -> hand || p.size > 1 && shown
            Kind.POST -> hand && (points(x) || x[Sort.TEXT] == null) || fresh(x.words) != null || x[Sort.TEXT] != null && !points(x)
            Kind.GIVE -> hand && points(x) && x[Sort.TEXT].let { it == null || points(x) } || fresh(x.words) != null
            else -> false
        } }
    }

    /** "It", "this", "the photo": what she holds, and not words of their own. */
    private fun points(x: Clause): Boolean { val own = Names.plain(x.words.replace(x[Sort.TEXT] ?: "\u0000", " ")); return POINTS.containsMatchIn(own) || SHOWN.containsMatchIn(own) || own.split(' ').size <= 4 && x[Sort.TEXT] == null }

    /** The picture that has to be taken or fetched before this step makes sense: "send Asha a selfie". */
    private fun fresh(words: String): Act? { val w = Names.plain(words); return when { PICKED.containsMatchIn(w) || LATEST.containsMatchIn(w) -> Act.Fetch(taken(w)); SELF.containsMatchIn(w) -> Act.Snap(true); NEW.containsMatchIn(w) -> Act.Snap(false); else -> null } }
    private fun taken(w: String) = if ("screenshot" in w || "screen shot" in w) Taken.SCREENSHOT else if (PICKED.containsMatchIn(w) && !LATEST.containsMatchIn(w)) Taken.CHOOSE else Taken.LAST

    private fun picture(p: List<Clause>, hand: Boolean): List<Act>? {
        val out = ArrayList<Act>(); var has = hand
        for ((i, x) in p.withIndex()) when (x.kind) {
            Kind.SELFIE, Kind.PHOTO -> { val s = Act.Snap(x.kind == Kind.SELFIE, wait(x)); if (out.lastOrNull() !is Act.Snap) out += s else out[out.size - 1] = s; has = true }
            Kind.VIDEO -> out += Act.Camera(Shot.VIDEO)
            Kind.FETCH -> { out += Act.Fetch(taken(Names.plain(x.words))); has = true }
            // A new screenshot, and then that is what "it" means.
            Kind.SCREENSHOT -> { out += Act.Press(Key.SCREENSHOT); if (p.drop(i + 1).any { it.kind == Kind.GIVE || it.kind == Kind.POST || it.kind == Kind.EDIT || it.kind == Kind.MESSAGE && it[Sort.TEXT] == null }) { out += Act.Fetch(Taken.SCREENSHOT); has = true } }
            Kind.EDIT -> { if (!has) { out += Act.Fetch(); has = true }; val was = out.lastOrNull(); if (was is Act.Edit) out[out.size - 1] = Act.Edit(was.how + ", " + x.words) else out += Act.Edit(x.words) }
            Kind.KEEP -> { if (!has) return null; out += Act.Keep }
            Kind.POST -> {
                if (!has) fresh(x.words)?.let { out += it; has = true }
                if (!has && (x[Sort.TEXT] == null || points(x) && SHOWN.containsMatchIn(Names.plain(x.words)))) { if (p.size == 1) return null; out += Act.Fetch(); has = true }
                out += post(x, has)
            }
            Kind.GIVE -> {
                val made = if (!has) fresh(x.words)?.also { out += it; has = true } else null
                if (!has || made == null && x[Sort.TEXT] != null && !points(x)) out += known(x) ?: return null
                else for (who in whom(x)) out += give(x, who).let { g -> if (g.app != null) g else p.indices.firstNotNullOfOrNull { j -> at(p, j)?.takeIf { it.first == i } }?.let { (_, a) -> g.copy(app = a.first, id = a.second) } ?: g }
            }
            // "Open the camera and take a selfie" is only the selfie.
            Kind.OPEN -> if (p.getOrNull(i + 1)?.kind.let { it == Kind.SELFIE || it == Kind.PHOTO } && Regex("\\bcamera\\b").containsMatchIn(Names.plain(x.words))) Unit else if (p.getOrNull(i + 1)?.kind == Kind.POST && p[i + 1][Sort.APP] == null) Unit
                // "Open WhatsApp and send my last photo to Rahul" says where it goes.
                else if (at(p, i) != null) Unit else out += known(x) ?: return null
            Kind.CHANGE, Kind.PAUSE, Kind.RESUME, Kind.STOP -> return null
            else -> out += known(x) ?: return null
        }
        return out.ifEmpty { null }
    }

    /** "In ten seconds", "with a timer of 5 seconds": time to get into the picture. */
    private fun wait(x: Clause): Int? = x[Sort.WHEN]?.let { t -> val w = Words.split(t); w.indices.firstNotNullOfOrNull { Times.duration(w, it) }?.value?.toInt()?.takeIf { it in 1..60 } }

    /** The step that takes place in the app that step [i] opens, when it names none itself. */
    private fun at(p: List<Clause>, i: Int): Pair<Int, Pair<String?, String?>>? {
        if (p[i].kind != Kind.OPEN) return null; val a = app(p[i][Sort.APP]); if (a.second == null) return null
        val k = (i + 1 until p.size).firstOrNull { p[it].kind == Kind.GIVE || p[it].kind == Kind.POST || p[it].kind == Kind.OPEN } ?: return null
        return if (p[k].kind == Kind.GIVE && p[k][Sort.APP] == null) k to a else null
    }

    private fun post(x: Clause, picture: Boolean): Act.Post {
        val (name, id) = app(x[Sort.APP]); val w = Names.plain(x.words.replace(x[Sort.TEXT] ?: "\u0000", " "))
        val spot = when { Regex("\\b(?:story|stories|status)\\b").containsMatchIn(w) -> "story"; Regex("\\breels?\\b").containsMatchIn(w) -> "reel"; Regex("\\b(?:dp|profile (?:picture|photo|pic)|display picture)\\b").containsMatchIn(w) -> "profile"; else -> null }
        // Only one messenger calls it a status.
        val at = if (name == null && Regex("\\bstatus\\b").containsMatchIn(w)) app("WhatsApp") else name to id
        return Act.Post(at.first, at.second, x[Sort.TEXT]?.let(::tidy), spot, picture)
    }
    private fun give(x: Clause, who: String?): Act.Give { val (name, id) = app(x[Sort.APP]); return Act.Give(who, name, id, x[Sort.TEXT]?.let(::tidy)) }
    private fun whom(x: Clause): List<String?> = x[Sort.WHO]?.split(Regex("(?i)\\s+(?:and|aur|&)\\s+|\\s*,\\s*"))?.map { it.trim().removePrefix("my ").removePrefix("the ") }?.filter { it.isNotEmpty() }?.ifEmpty { null } ?: listOf(null)
    private fun tidy(s: String) = s.trim().trim('"', '“', '”', ',', ' ')

    /** The app that was named: its label and id, or only the name if it isn't on this phone. */
    private fun app(said: String?): Pair<String?, String?> = deeds.app(said)

    /** One step as the rules read it, or put into words they know. Null when only somebody who thinks can tell. */
    private fun known(x: Clause): List<Act>? = reader.read(x.words).takeIf { it.local && it.gap == null && it.sure && it.acts.none(::loose) }?.acts ?: deeds.of(x)?.takeIf { it.gap == null }?.acts

    // ---- In the middle of a job ----

    /**
     * What [text] means for the job she is at, whose steps are [doing]. Null when it isn't about that job, or when whoever
     * works in the app has to judge it.
     */
    fun aside(text: String, doing: List<Act>, hand: Boolean): Aside? {
        val p = parts(text).ifEmpty { return null }; val w = Names.plain(text); val first = p[0]
        val picture = hand && doing.any { it is Act.Snap || it is Act.Fetch || it is Act.Edit || it is Act.Post || it is Act.Give }
        if (first.kind == Kind.PAUSE && first.sure > .6) {
            val rest = p.drop(1); if (rest.isEmpty()) return Aside.Pause(null, false)
            val words = text.substring(text.indexOf(rest[0].words).coerceAtLeast(0)); val r = reader.read(words)
            return Aside.Pause(read(words, r, false, hand) ?: r, FIRST.containsMatchIn(w))
        }
        if (p.size == 1 && first.sure > .75) when (first.kind) { Kind.RESUME -> return Aside.Resume; Kind.STOP -> return Aside.Stop; else -> Unit }
        // "No, not LinkedIn, put it on Instagram": two places, and the first of them is the wrong one. That can't mean anything else.
        val last0 = doing.lastOrNull { it is Act.Post || it is Act.Give }
        if (picture && last0 != null) RATHER.find(text)?.let { m -> val to = app(m.groupValues[2]); val from = app(m.groupValues[1]); if (to.second != null && from.second != to.second && (from.second != null || Names.plain(m.groupValues[1]) in SAID)) return Aside.Change(listOf(if (last0 is Act.Post) last0.copy(app = to.first, id = to.second) else (last0 as Act.Give).copy(app = to.first, id = to.second)), true) }
        if (!picture || p.minOf { it.sure } < .5) return null
        val out = ArrayList<Act>()
        for (x in p) when (x.kind) {
            Kind.EDIT -> out += Act.Edit(x.words)
            Kind.SELFIE, Kind.PHOTO -> out += Act.Snap(x.kind == Kind.SELFIE)
            Kind.POST -> out += post(x, true)
            Kind.GIVE -> if (points(x) || x[Sort.TEXT] == null) whom(x).forEach { out += give(x, it) } else return null
            Kind.KEEP -> out += Act.Keep
            Kind.CHANGE -> {
                val t = x[Sort.TEXT]; val camera = Regex("\\b(back|rear|main|front|selfie) camera\\b").find(Names.plain(x.words))?.groupValues?.get(1)
                val last = doing.lastOrNull { it is Act.Post || it is Act.Give }
                val to = Regex("(?i)\\b(?:not|no)\\s+\\S+(?:\\s+but|\\s*,)?\\s+(?:on |put it on |use |to )?(.+?)(?:\\s+instead)?$").find(x.words)?.groupValues?.get(1)?.let { app(it) }?.takeIf { it.second != null } ?: app(x[Sort.APP]).takeIf { it.second != null }
                val away = Regex("\\b(?:not|no|nahi|dont)\\b").containsMatchIn(Names.plain(x.words)) && p.size > 1
                when {
                    // "Not LinkedIn, put it on Instagram" says the same thing twice.
                    away && camera == null && t == null -> Unit
                    camera != null -> out += Act.Snap(camera == "front" || camera == "selfie")
                    t != null -> out += when (last) { is Act.Post -> last.copy(words = tidy(t)); is Act.Give -> last.copy(words = tidy(t)); else -> return null }
                    to != null -> out += when (last) { is Act.Post -> last.copy(app = to.first, id = to.second); is Act.Give -> last.copy(app = to.first, id = to.second); else -> return null }
                    RETAKE.containsMatchIn(w) -> out += Act.Snap(doing.filterIsInstance<Act.Snap>().lastOrNull()?.self ?: true)
                    else -> return null
                }
            }
            else -> return null
        }
        // A picture of its own and a place of its own: that is another job, and not a change to this one.
        if (out.any { it is Act.Snap || it is Act.Fetch } && out.any { it is Act.Post || it is Act.Give }) return null
        return if (out.isEmpty()) null else Aside.Change(out, p.any { it.kind == Kind.CHANGE } || INSTEAD.containsMatchIn(w) || doing.none { it is Act.Post || it is Act.Give })
    }

    companion object {
        /** Names people use for apps, so the model knows them for apps even where they aren't installed. */
        private val SAID = "instagram|insta|linkedin|whatsapp|facebook|twitter|snapchat|telegram|youtube|spotify|gmail|threads|pinterest|reddit|swiggy|zomato|amazon|flipkart|uber|ola|bookmyshow|book my show|netflix|signal|messenger|discord|slack".split('|').toSet()
        private val SHOWN = Regex("\\b(?:photos?|pictures?|pics?|selfies?|images?|snaps?|screenshots?|foto|tasveer|dp)\\b")
        /** What people also say to each other, or what means nothing without knowing what is going on. */
        val LOOSE = setOf(Kind.NONE, Kind.CHAT, Kind.KNOW, Kind.WRITE, Kind.HELP, Kind.STOP, Kind.PAUSE, Kind.RESUME, Kind.CHANGE, Kind.AGAIN, Kind.UNDO, Kind.TAP, Kind.INSIDE, Kind.SCREEN_ASK, Kind.REPLY, Kind.TYPE, Kind.GIVE, Kind.EDIT, Kind.KEEP, Kind.BACK, Kind.CLOSE, Kind.HOME, Kind.LOGIN, Kind.PAY, Kind.WHERE, Kind.CLOCK, Kind.GET, Kind.ANSWER, Kind.GAME, Kind.DRAW, Kind.NOTE, Kind.MESSAGE)
        /** What is left standing at the front when a rule has cut "Swiggy" off "Swiggy se pizza mangwao". */
        private val LEFT = Regex("^(?:se|pe|par|mein|me|ko|ka|ki|lo|nunchi|la) ")
        private val THEN = Regex("\\b(?:then|after that|phir|uske baad)\\b")
        private val ASKS = Regex("^(?:what|whats|who|why|when|where|which|how|is|are|does|do i|did|kya|kaun|enti)\\b")
        private val RATHER = Regex("(?i)\\b(?:not|nahi|vaddu) (?:on |to |in )?([\\w ]{1,20}?)[ ,]+(?:but |rather )?(?:(?:put|post|share|upload|send) (?:it |this |that )?)?(?:on|to|in|use) (?:my )?([\\w ]{1,20}?)(?: instead| please| story)*[.!]?$")
        private val SEEKS = Regex("^(?:(?:please|can you|just) )*(?:search|google|look up)\\b"); private val PLAYS = Regex("\\b(?:play|watch|listen|hear|put on|start|chal\\w+|baj\\w+|sun\\w+|laga\\w*|pettu|veyyi|songs?|music|gaan\\w+|paata\\w*|video|movie)\\b")
        /** Wishes that make sense twice in one sentence. */
        private val MANY = setOf(Kind.EDIT, Kind.POST, Kind.GIVE, Kind.OPEN, Kind.PLAY, Kind.GET, Kind.FIND, Kind.MESSAGE, Kind.CALL, Kind.TAP, Kind.TYPE, Kind.INSIDE, Kind.SWITCH_ON, Kind.SWITCH_OFF, Kind.NOTE, Kind.REMIND, Kind.ALARM)
        private val HER = Regex("^(?:him|her|them|usko|unko|isko)\\b")
        private val POINTS = Regex("\\b(?:it|this|that|them|these|those|isko|ise|usko|uspe|ispe|yeh?|deenni|idi|daani)\\b")
        private val TAKES = Regex("\\b(?:take|click|snap|capture|shoot|get|grab|khicho|kheecho|khich|lo|le|lelo|nikalo|teesko|teeyi)\\b")
        private val LATEST = Regex("\\b(?:last|latest|newest|recent|most recent|previous|just took|just clicked|already|yesterday)\\b.{0,20}\\b(?:photo|picture|pic|selfie|image|screenshot|one)\\b|\\b(?:photo|picture|pic|selfie|image|screenshot)\\b.{0,12}\\b(?:just|already|took|clicked|from (?:today|yesterday))\\b|\\bscreenshot\\b")
        private val PICKED = Regex("\\b(?:pick|choose|select)\\b.*\\b(?:photos?|pictures?|pics?|images?|gallery|album)\\b|\\bfrom (?:my |the )?(?:gallery|photos|album|camera roll|downloads)\\b")
        private val SELF = Regex("\\b(?:selfie|(?:photo|picture|pic|snap) of (?:me|myself|us)|my (?:photo|picture|pic) now)\\b")
        private val NEW = Regex("\\b(?:photo|picture|pic|snap) of (?!it\\b)")
        private val FIRST = Regex("\\b(?:first|before (?:that|this)|pehle|usse pehle|mundu|for a (?:second|minute|moment)|quickly|one (?:second|minute)|ek minute)\\b")
        private val INSTEAD = Regex("\\b(?:instead|not|rather|only|change|nahi|no)\\b")
        private val RETAKE = Regex("\\b(?:again|retake|another|one more|new one|phir se|dobara)\\b")
    }
}
