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
    private val apps: Set<String> by lazy { lexicon.apps.flatMap { a -> val p = Names.plain(a.label); Names.others(p) + p }.filter { it.length > 1 || it == "x" }.toSet() + SAID }
    private val people: Set<String> by lazy { lexicon.people.flatMap { Names.plain(it.name).split(' ') }.filter { it.length > 2 }.toSet() }

    fun parts(text: String): List<Clause> = sense?.read(text, apps, people).orEmpty()

    /**
     * [r] is how the rules read [text]. A better reading if there is one, otherwise null. [hand] says that the picture she
     * holds was the last thing anybody talked about, so "it" is that. If she only still has it ([held]), it has to be called
     * a picture: "make it bigger" in front of a video is about the video.
     */
    fun read(text: String, r: Reading, hand: Boolean = false, held: Boolean = hand): Reading? {
        if (r.gap != null || r.declined) return null
        val p = parts(text); if (p.isEmpty()) return null
        val w = Names.plain(text)
        // "Share my latest screenshot with Priya" is two steps in one breath, so the model wavers between them. What it is about is plain all the same.
        val both = p.singleOrNull()?.takeIf { it.kind == Kind.GIVE || it.kind == Kind.POST || it.kind == Kind.FETCH }?.let { x -> fresh(x.words) != null && (x[Sort.WHO] != null || x[Sort.APP] != null) } == true
        if (both) p.single().let { x -> picture(listOf(Clause(if (x[Sort.WHO] != null) Kind.GIVE else Kind.POST, 1f, x.words, x.slots)), hand) }?.let { return Reading(text, it) }
        val mine = hand || held && SHOWN.containsMatchIn(w) && !LATEST.containsMatchIn(w)
        if (pictorial(p, w, mine)) return if (p.minOf { it.sure } < .5) null else picture(p, mine)?.let { Reading(text, it, sure = p.minOf { x -> x.sure } > .7f) }
        // "Take a selfie" means that she takes it. Only "open the camera" leaves that to the person.
        if (r.acts.any { it is Act.Camera } && TAKES.containsMatchIn(w)) return Reading(text, r.acts.map { a -> if (a is Act.Camera && (a.shot == Shot.SELFIE || a.shot == Shot.PHOTO)) Act.Snap(a.shot == Shot.SELFIE) else a })
        if (r.acts.singleOrNull() !is Act.Ask || p.any { it.sure < .85 }) return null
        val acts = p.flatMap { known(it) ?: return null }
        return Reading(text, acts, sure = p.all { it.sure > .93 }).takeIf { acts.isNotEmpty() }
    }

    private fun pictorial(p: List<Clause>, w: String, hand: Boolean): Boolean {
        val shown = SHOWN.containsMatchIn(w)
        return p.any { x -> when (x.kind) {
            // "Open the camera" leaves the picture to whoever said it.
            Kind.SELFIE, Kind.PHOTO -> x.sure > .5 && (p.size > 1 || TAKES.containsMatchIn(Names.plain(x.words)) || SHOWN.containsMatchIn(Names.plain(x.words)))
            Kind.FETCH -> shown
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
            Kind.SELFIE, Kind.PHOTO -> { val s = Act.Snap(x.kind == Kind.SELFIE); if (out.lastOrNull() !is Act.Snap) out += s else out[out.size - 1] = s; has = true }
            Kind.VIDEO -> out += Act.Camera(Shot.VIDEO)
            Kind.FETCH -> { out += Act.Fetch(taken(Names.plain(x.words))); has = true }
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
                else for (who in whom(x)) out += give(x, who)
            }
            // "Open the camera and take a selfie" is only the selfie.
            Kind.OPEN -> if (p.getOrNull(i + 1)?.kind.let { it == Kind.SELFIE || it == Kind.PHOTO } && Regex("\\bcamera\\b").containsMatchIn(Names.plain(x.words))) Unit else if (p.getOrNull(i + 1)?.kind == Kind.POST && p[i + 1][Sort.APP] == null) Unit else out += known(x) ?: return null
            Kind.CHANGE, Kind.PAUSE, Kind.RESUME, Kind.STOP -> return null
            else -> out += known(x) ?: return null
        }
        return out.ifEmpty { null }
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
    private fun app(said: String?): Pair<String?, String?> {
        val s = said?.let(::tidy)?.takeIf { it.isNotEmpty() } ?: return null to null
        val hit = lexicon.appFinder.only(s)?.item ?: Names.others(s).firstNotNullOfOrNull { o -> lexicon.appFinder.only(o)?.takeIf { it.score > .95 }?.item }
        return if (hit != null) hit.label to hit.id else s.replaceFirstChar(Char::uppercase) to null
    }

    /** One step as the rules read it, or put into words they know. Null when only somebody who thinks can tell. */
    private fun known(x: Clause): List<Act>? {
        fun rules(s: String) = reader.read(s).takeIf { it.local && it.gap == null && it.sure }?.acts
        val app = x[Sort.APP]; val thing = x[Sort.THING]; val on = app?.let { " on ${app(it).first}" }.orEmpty()
        rules(x.words)?.let { return it }
        return when (x.kind) {
            Kind.OPEN -> app(app).let { (n, id) -> if (id != null) listOf(Act.Open(n!!, id)) else null }
            Kind.FIND -> if (thing != null) rules("search $thing$on") else null
            Kind.PLAY -> if (thing != null) rules("play $thing$on") else null
            Kind.CALL -> x[Sort.WHO]?.let { rules("call $it") }
            Kind.GIVE -> x[Sort.WHO]?.let { who -> x[Sort.TEXT]?.let { t -> val via = app?.let { a -> Channel.entries.firstOrNull { it.label == app(a).first } }; if (app != null && via == null) null else listOf(Act.Message(who, tidy(t), via ?: Channel.SMS)) } }
            Kind.GET -> app(app).let { (n, id) -> if (id != null) listOf(Act.Job(x.words, n, id)) else null }
            else -> null
        }
    }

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

    private companion object {
        /** Names people use for apps, so the model knows them for apps even where they aren't installed. */
        val SAID = "instagram|insta|linkedin|whatsapp|facebook|twitter|snapchat|telegram|youtube|spotify|gmail|threads|pinterest|reddit|swiggy|zomato|amazon|flipkart|uber|ola|bookmyshow|book my show|netflix|signal|messenger|discord|slack".split('|').toSet()
        val SHOWN = Regex("\\b(?:photos?|pictures?|pics?|selfies?|images?|snaps?|screenshots?|foto|tasveer|dp)\\b")
        val POINTS = Regex("\\b(?:it|this|that|them|these|those|isko|ise|usko|uspe|ispe|yeh?|deenni|idi|daani)\\b")
        val TAKES = Regex("\\b(?:take|click|snap|capture|shoot|get|grab|khicho|kheecho|khich|lo|le|lelo|nikalo|teesko|teeyi)\\b")
        val LATEST = Regex("\\b(?:last|latest|newest|recent|most recent|previous|just took|just clicked|already|yesterday)\\b.{0,20}\\b(?:photo|picture|pic|selfie|image|screenshot|one)\\b|\\b(?:photo|picture|pic|selfie|image|screenshot)\\b.{0,12}\\b(?:just|already|took|clicked|from (?:today|yesterday))\\b|\\bscreenshot\\b")
        val PICKED = Regex("\\b(?:pick|choose|select)\\b.*\\b(?:photos?|pictures?|pics?|images?|gallery|album)\\b|\\bfrom (?:my |the )?(?:gallery|photos|album|camera roll|downloads)\\b")
        val SELF = Regex("\\b(?:selfie|(?:photo|picture|pic|snap) of (?:me|myself|us)|my (?:photo|picture|pic) now)\\b")
        val NEW = Regex("\\b(?:photo|picture|pic|snap) of (?!it\\b)")
        val FIRST = Regex("\\b(?:first|before (?:that|this)|pehle|usse pehle|mundu|for a (?:second|minute|moment)|quickly|one (?:second|minute)|ek minute)\\b")
        val INSTEAD = Regex("\\b(?:instead|not|rather|only|change|nahi|no)\\b")
        val RETAKE = Regex("\\b(?:again|retake|another|one more|new one|phir se|dobara)\\b")
    }
}
