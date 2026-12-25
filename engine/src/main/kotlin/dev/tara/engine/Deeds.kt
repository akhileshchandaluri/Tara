package dev.tara.engine

import java.time.LocalDateTime

/**
 * What a wish comes down to on this phone. The model says which wish a step is and which of its words are the time, the
 * person or the thing. Here that becomes something that can be done, and the rules read the times and numbers, because
 * they never guess. Null means that somebody has to think about it.
 */
internal class Deeds(private val lexicon: Lexicon, private val reader: Reader, private val clock: () -> LocalDateTime = { LocalDateTime.now() }) {
    /** What to do, or what is still missing. [plain] is false when a word had to be passed over. */
    class Deed(val acts: List<Act>, val gap: Gap? = null, val plain: Boolean = true)

    private fun d(vararg a: Act) = Deed(a.toList())
    private fun has(w: String, r: Regex) = r.containsMatchIn(w)
    private fun tidy(s: String) = s.trim().trim('"', '“', '”', ',', ' ')

    /** The app that was named: its label and id, or only the name if it isn't on this phone. */
    fun app(said: String?): Pair<String?, String?> {
        val s = said?.let(::tidy)?.takeIf { it.isNotEmpty() } ?: return null to null
        val hit = lexicon.appFinder.only(s)?.item ?: Names.others(s).firstNotNullOfOrNull { o -> lexicon.appFinder.only(o)?.takeIf { it.score > .95 }?.item }
        return if (hit != null) hit.label to hit.id else s.replaceFirstChar(Char::uppercase) to null
    }

    /** How the rules read words that are known to be theirs. Only what they are certain about counts. */
    private fun rules(s: String, vararg kinds: Class<out Act>): Deed? {
        val r = reader.read(s); if (!r.sure || r.declined) return null
        if (r.gap != null) return if (r.acts.isEmpty()) Deed(emptyList(), r.gap) else null
        if (r.acts.isEmpty() || r.acts.any { it is Act.Ask }) return null
        return if (kinds.isEmpty() || r.acts.all { a -> within(a).all { x -> kinds.any { it.isInstance(x) } } }) Deed(r.acts) else null
    }
    /** "Silent for an hour" is about the ringer, whatever is wrapped around it. */
    private fun within(a: Act): List<Act> = when (a) { is Act.Briefly -> within(a.act); is Act.Later -> a.acts.flatMap(::within); is Act.Automate -> a.acts.flatMap(::within); is Act.Either -> (a.then + a.other).flatMap(::within); else -> listOf(a) }

    /** [base] in words the rules know, with the time that was said. Doing it at once although a time was named would be wrong. */
    private fun timed(base: String, x: Clause, vararg kinds: Class<out Act>): Deed? {
        val t = x[Sort.WHEN]?.let(::tidy); if (t == null || NOW.matches(Names.plain(t))) return rules(base, *kinds)
        for (s in times(t)) rules("$base $s", *kinds)?.takeIf { it.gap == null }?.let { return it }
        return if (has(Names.plain(t), DIGIT)) null else if (has(Names.plain(t), VAGUE)) rules(base, *kinds) else null
    }
    /** What was said as a time, and the part of it that is one: "for the meeting till 4" is "till 4". */
    private fun times(said: String): List<String> { val t = told(said); val w = t.split(' ').filter { it.isNotEmpty() }; return (listOf(t, "at $t", "for $t") + w.indices.drop(1).filter { Names.plain(w[it]) in LEADS }.map { w.drop(it).joinToString(" ") }).distinct() }

    /** Times the way the rules know them: "5 30 tomorrow morning" is "5:30 am tomorrow", and "for the next two hours" is "for two hours". */
    private fun told(said: String): String = said.trim().replace(APART, "$1:$2").replace(NEXT, "for ").replace(EARLY) { m -> val at = m.groupValues[1]; val day = m.groupValues[3]; val part = if (m.groupValues[4].lowercase() in setOf("morning", "subah")) "am" else "pm"; if (m.groupValues[2].isNotBlank()) "$at ${m.groupValues[2]} $day" else "$at $part $day" }

    private fun much(w: String) = if (has(w, LITTLE)) " a little" else if (has(w, LOT)) " a lot" else ""
    private fun level(x: Clause, w: String, base: String, kind: Class<out Act>): Deed? {
        val n = x[Sort.NUM]?.let(::tidy)
        if (n != null) rules("$base ${n.replace(Regex("(?i)^(?:to|at|about|around|exactly) "), "")}", kind)?.let { return it }
        return if (has(w, MOST)) rules("$base max", kind) else if (has(w, LEAST)) rules("$base min", kind) else if (has(w, HALF)) rules("$base half", kind) else null
    }
    private fun stream(w: String) = when { has(w, Regex("\\balarms?\\b")) -> "alarm "; has(w, Regex("\\b(?:ring|ringer|ringtone|ringing)\\b")) -> "ring "; has(w, Regex("\\bnotifications?\\b")) -> "notification "; has(w, Regex("\\b(?:in )?calls?\\b")) -> "call "; else -> "" }

    /** The radio or feature that was meant, by its name or by what it is good for. */
    private fun radio(x: Clause, w: String): Radio? { if (THINGS.containsMatchIn(w) && !SWITCHES.containsMatchIn(w)) return null; val t = Names.plain(x[Sort.THING] ?: ""); return RADIOS.firstOrNull { (r, _) -> t.isNotEmpty() && r.containsMatchIn(t) }?.second ?: RADIOS.firstOrNull { (r, _) -> r.containsMatchIn(w) }?.second }

    /** Where to get something when no app was named: the one that was used last for such things, or the only one there is. */
    private fun shop(x: Clause, w: String): Deed? {
        val kind = SHOPS.firstOrNull { it.first.containsMatchIn(w) } ?: return null; val here = kind.second.mapNotNull { id -> lexicon.apps.firstOrNull { it.id == id } }
        val one = here.singleOrNull() ?: lexicon.used.firstNotNullOfOrNull { u -> here.firstOrNull { it.id == u } }
        if (one != null) return d(Act.Job(x.words.trim(), one.label, one.id))
        return if (here.size < 2) null else Deed(emptyList(), Gap("Where?", here.take(4).map { Choice(it.label, it.label) }, "${x.words.trim().trimEnd('.', '!')} on …"))
    }

    private fun job(x: Clause, app: String? = x[Sort.APP], or: Act? = null): Deed { val (n, id) = app(app); return Deed(listOf(Act.Job(x.words.trim().trimEnd('.', '!'), n.takeIf { id != null }, id, or))) }
    private fun messenger(id: String?, name: String?): Channel? = when { id == null && name == null -> Channel.SMS; else -> Channel.entries.firstOrNull { c -> name.equals(c.label, true) || c == Channel.SMS && has(Names.plain(name ?: ""), Regex("^(?:sms|text|messages?|messaging)$")) } }

    /** One step. [x] is how the model read it. */
    fun of(x: Clause): Deed? {
        val w = Names.plain(x.words); val app = x[Sort.APP]; val thing = x[Sort.THING]?.let(::tidy); val who = x[Sort.WHO]?.let(::tidy); val text = x[Sort.TEXT]?.let(::tidy); val time = x[Sort.WHEN]?.let(::tidy); val place = x[Sort.PLACE]?.let(::tidy)
        return when (x.kind) {
            Kind.TORCH_ON -> timed("torch on", x, Act.Torch::class.java)
            Kind.TORCH_OFF -> timed("torch off", x, Act.Torch::class.java)
            Kind.BRIGHTER -> rules("increase brightness" + much(w), Act.Brightness::class.java)
            Kind.DIMMER -> rules("reduce brightness" + much(w), Act.Brightness::class.java)
            Kind.BRIGHT_SET -> if (has(w, AUTO)) d(Act.Brightness(auto = !has(w, NOT))) else level(x, w, "brightness", Act.Brightness::class.java)
            Kind.LOUDER -> rules("increase " + stream(w) + "volume" + much(w), Act.Volume::class.java)
            Kind.QUIETER -> rules("reduce " + stream(w) + "volume" + much(w), Act.Volume::class.java)
            Kind.VOLUME_SET -> level(x, w, stream(w) + "volume", Act.Volume::class.java)
            Kind.MUTE -> timed("mute", x, Act.Mute::class.java)
            Kind.UNMUTE -> d(Act.Mute(Switch.OFF))
            Kind.SILENT -> timed("silent", x, Act.Ringer::class.java)
            Kind.VIBRATE -> timed("vibrate", x, Act.Ringer::class.java)
            Kind.RING -> timed("ring mode", x, Act.Ringer::class.java)
            Kind.DND_ON -> timed("turn on dnd", x, Act.Quiet::class.java)
            Kind.DND_OFF -> timed("turn off dnd", x, Act.Quiet::class.java)
            Kind.SWITCH_ON, Kind.SWITCH_OFF -> radio(x, w)?.let { r -> timed("turn ${if (x.kind == Kind.SWITCH_ON) "on" else "off"} ${SAID.getValue(r)}", x, Act.Toggle::class.java) }
            Kind.SETTINGS -> settings(x, w, thing, app)
            Kind.MEDIA_PLAY -> timed("play music", x, Act.Media::class.java)
            Kind.MEDIA_PAUSE -> timed("pause music", x, Act.Media::class.java)
            Kind.NEXT -> d(Act.Media(MediaOp.NEXT)); Kind.PREVIOUS -> d(Act.Media(MediaOp.PREVIOUS))
            Kind.FORWARD, Kind.REWIND -> { val op = if (x.kind == Kind.FORWARD) MediaOp.FORWARD else MediaOp.REWIND
                // "To the good part" and "to 12 minutes" are places in it, and no distance.
                if (has(w, SPOT)) job(x) else d(Act.Media(op, time?.let { Times.duration(Words.split(it), 0)?.value?.toInt() })) }
            Kind.SONG -> d(Act.Tell(Fact.NOW_PLAYING))
            Kind.TIMER -> { val t = time ?: return rules("set a timer"); (rules("timer for ${t.replace(FOR, "")}", Act.Timer::class.java) ?: return null).let { r -> if (text != null && r.acts.size == 1) d((r.acts[0] as Act.Timer).copy(label = text.replaceFirstChar(Char::uppercase))) else r } }
            Kind.TIMER_STOP -> rules(x.words, Act.TimerControl::class.java) ?: d(Act.TimerControl(if (has(w, Regex("\\b(?:pause|hold|freeze)\\b"))) ClockOp.PAUSE else if (has(w, Regex("\\b(?:resume|continue|restart|unpause)\\b"))) ClockOp.RESUME else if (has(w, Regex("\\b(?:add|more|extend|longer)\\b"))) return null else ClockOp.STOP))
            Kind.TIMER_LEFT -> d(Act.TimerControl(ClockOp.SHOW))
            Kind.STOPWATCH -> rules(x.words, Act.Stopwatch::class.java) ?: d(Act.Stopwatch(if (has(w, Regex("\\b(?:stop|end|band|aapu|finish)\\b"))) ClockOp.PAUSE else if (has(w, Regex("\\b(?:reset|clear)\\b"))) ClockOp.STOP else ClockOp.START))
            Kind.ALARM -> { val t = time ?: return rules("set an alarm"); alarm(t) ?: rules(x.words, Act.Alarm::class.java) }
            Kind.ALARM_OFF -> d(Act.Alarms(ClockOp.STOP)); Kind.SNOOZE -> d(Act.Alarms(ClockOp.SNOOZE))
            Kind.ALARM_SHOW -> if (has(w, Regex("\\b(?:when|next|what time|kab|eppudu|agla)\\b"))) d(Act.Tell(Fact.NEXT_ALARM)) else d(Act.Alarms(ClockOp.SHOW))
            Kind.REMIND -> remind(x, text, time)
            Kind.EVENT -> { if (text == null) return rules(x.words, Act.Event::class.java); val t = time ?: return rules("add event $text", Act.Event::class.java); times(t).firstNotNullOfOrNull { s -> rules("add event $text $s", Act.Event::class.java) } }
            Kind.AGENDA -> rules("what's on my calendar ${time?.replace(Regex("(?i)^(?:for|on) "), "") ?: ""}".trim(), Act.Agenda::class.java) ?: if (time == null || has(Names.plain(time), Regex("\\b(?:today|aaj|now|next|this|ivvala)\\b"))) d(Act.Agenda(0)) else null
            Kind.CALL -> call(x, w, who, app)
            Kind.ANSWER -> d(Act.Press(Key.ANSWER)); Kind.HANGUP -> d(Act.Press(Key.HANGUP))
            Kind.MESSAGE -> message(x, w, who, text, app)
            // Without a picture at hand, "send this to Priya" is about what is on the screen.
            Kind.GIVE -> if (text == null) job(x) else message(x, w, who, text, app)
            Kind.MAIL -> if (who == null) null else if (text != null && !has(w, WRITES)) d(Act.Mail(who, null, text.replaceFirstChar(Char::uppercase))) else d(Act.Compose(x.words, who, Act.Mail(who, null, text)))
            Kind.REPLY -> text?.let { t -> d(Act.Reply(who?.takeIf { !has(Names.plain(it), PRONOUN) }, t)) }
            Kind.INBOX -> if (who != null && !has(Names.plain(who), PRONOUN)) d(Act.Inbox(InboxOp.FROM, who)) else if (app != null && !has(Names.plain(app), Regex("notif|messages?$"))) d(Act.Inbox(InboxOp.FROM, app(app).first)) else d(Act.Inbox(InboxOp.READ))
            Kind.INBOX_CLEAR -> d(Act.Inbox(InboxOp.CLEAR)); Kind.CODE -> d(Act.CopyCode)
            Kind.MISSED -> if (who != null && !has(Names.plain(who), PRONOUN)) d(Act.Inbox(InboxOp.FROM, who)) else d(Act.Settings(Page.CALLS))
            Kind.ROUTE -> place?.let { p -> val by = BY.firstOrNull { it.first.containsMatchIn(w) }?.second; d(Act.Directions(p.replaceFirstChar(Char::uppercase), by ?: Travel.ANY)) } ?: rules(x.words, Act.Directions::class.java)
            Kind.NEAR -> thing?.let { t -> d(Act.Place(if (place != null) "$t near $place" else "$t near me")) }
            Kind.WEATHER -> rules(listOfNotNull("weather", place?.let { "in $it" }, time).joinToString(" "), Act.Weather::class.java) ?: d(Act.Weather(place, if (has(w, Regex("\\b(?:tomorrow|kal|repu)\\b"))) 1 else 0))
            Kind.WHERE -> d(Act.Place("my location"))
            Kind.OPEN -> app(app).let { (n, id) -> if (id != null) timed("open $n", x, Act.Open::class.java) ?: d(Act.Open(n!!, id)) else rules(x.words) }
            Kind.CLOSE -> d(Act.Press(Key.HOME)); Kind.CLOSE_ALL -> d(Act.Press(Key.CLEAR))
            Kind.INSTALL -> (app ?: thing)?.let { d(Act.Search(tidy(it), Site.PLAY_STORE)) }
            Kind.UNINSTALL -> app(app).let { (n, id) -> if (id != null) d(Act.Uninstall(n!!, id)) else null }
            Kind.UPDATE_APPS -> app(app).let { (n, id) -> if (n != null && (id != null || app != null)) d(Act.Search(n, Site.PLAY_STORE)) else d(Act.Settings(Page.APP_UPDATES)) }
            Kind.HOME -> d(Act.Press(Key.HOME)); Kind.BACK -> d(Act.Press(Key.BACK)); Kind.RECENTS -> d(Act.Press(Key.RECENTS)); Kind.SHADE -> d(Act.Press(Key.NOTIFICATIONS)); Kind.QUICK -> d(Act.Press(Key.QUICK_SETTINGS))
            Kind.LOCK -> d(Act.Press(Key.LOCK)); Kind.POWER -> d(Act.Press(Key.POWER)); Kind.SCREENSHOT -> d(Act.Press(Key.SCREENSHOT)); Kind.SPLIT -> if (app != null) job(x, null) else d(Act.Press(Key.SPLIT)); Kind.LAST_APP -> d(Act.Press(Key.LAST_APP))
            Kind.WIDE -> d(Act.Press(Key.WIDE)); Kind.NARROW -> d(Act.Press(Key.NARROW))
            Kind.SCROLL -> scroll(x, w)
            Kind.ZOOM -> rules(x.words, Act.Zoom::class.java) ?: d(Act.Zoom(!has(w, Regex("\\b(?:out|smaller|chhota|chota|chinna|away)\\b"))))
            Kind.TAP -> rules(x.words, Act.Tap::class.java) ?: job(x)
            Kind.TYPE -> text?.let { d(Act.Type(it, submit = has(w, Regex("\\b(?:press enter|hit enter|and search|and send|and enter)\\b")))) }
            Kind.INSIDE -> job(x)
            Kind.GAME -> rules(x.words, Act.Game::class.java)?.let { r -> val g = r.acts.singleOrNull() as? Act.Game; if (g != null && g.name == null && g.id == null && thing != null && !has(Names.plain(thing), Regex("\\b(?:game|this|puzzle|level|match|it)\\b"))) d(g.copy(name = thing.replaceFirstChar(Char::uppercase))) else r } ?: d(Act.Game(thing?.replaceFirstChar(Char::uppercase), hint = has(w, HINTS)))
            Kind.DRAW -> thing?.let { d(Act.Draw(it, here = has(w, Regex("\\b(?:here|this canvas|canvas|this page)\\b")))) } ?: rules(x.words, Act.Draw::class.java)
            Kind.SCREEN_ASK -> d(Act.Ask(x.words, About.SCREEN))
            Kind.NOTE -> text?.let { t -> val l = thing?.let(::list); if (l == null && has(w, LISTED)) d(Act.Note(t, "shopping")) else d(Act.Note(if (l == null) t.replaceFirstChar(Char::uppercase) else t, l)) }
            Kind.NOTES -> d(Act.Notes(thing?.let(::list) ?: if (has(w, Regex("\\blist\\b"))) "shopping" else null))
            Kind.FORGET -> { val l = thing?.let(::list) ?: if (has(w, Regex("\\blist\\b"))) "shopping" else null; if (text != null) d(Act.Forget(text, l)) else rules(x.words, Act.Forget::class.java) }
            Kind.TRANSLATE -> { val to = x[Sort.LANG]; if (text != null && to != null) rules("translate $text to ${tidy(to)}", Act.Translate::class.java) else null }
            Kind.SUM -> rules(x.words, Act.Answer::class.java, Act.Convert::class.java)
            Kind.CLOCK -> rules(x.words, Act.Tell::class.java, Act.Answer::class.java) ?: place?.let { rules("time in $it", Act.Answer::class.java) } ?: d(Act.Tell(if (has(w, DAY)) Fact.DATE else if (has(w, UNTIL)) return null else Fact.TIME))
            Kind.STATUS -> rules(x.words, Act.Tell::class.java) ?: FACTS.firstOrNull { it.first.containsMatchIn(w) }?.let { d(Act.Tell(it.second)) }
            Kind.GET -> app(app).let { (n, id) -> if (id != null) Deed(listOf(Act.Job(x.words, n, id))) else if (app != null) null else shop(x, w) }
            // Without a picture at hand, "this" is whatever is open, and sharing it begins there.
            Kind.POST -> if (has(w, Regex("\\b(?:this|it|that|isko|ise|ye|yeh|idi)\\b"))) d(Act.Job(x.words.trim())) else job(x)
            Kind.FIND -> if (app == null && thing != null && has(w, Regex("\\b(?:my|our|mere|meri|naa) (?:\\w+ )?(?:photos?|pictures?|pics|videos?)\\b"))) lexicon.apps.firstOrNull { it.id == "com.google.android.apps.photos" }?.let { d(Act.Job("search for $thing", it.label, it.id)) }
                else if (app == null && has(w, Regex("\\b(?:e ?mails?|mails?)\\b"))) lexicon.apps.firstOrNull { it.id == "com.google.android.gm" }?.let { d(Act.Job(x.words, it.label, it.id)) }
                else if (thing == null) rules(x.words, Act.Search::class.java) else if (app == null) rules("search for $thing", Act.Search::class.java) else rules("search for $thing on ${app(app).first}", Act.Search::class.java, Act.Job::class.java, Act.Place::class.java) ?: app(app).let { (n, id) -> if (id != null) Deed(listOf(Act.Job("search for $thing", n, id))) else null }
            Kind.PLAY -> if (thing == null) rules(x.words, Act.Play::class.java, Act.Media::class.java) else timed("play $thing" + (app?.let { " on ${app(it).first}" } ?: ""), x, Act.Play::class.java, Act.Job::class.java)
            Kind.UNDO -> d(Act.Self(SelfOp.UNDO)); Kind.AGAIN -> d(Act.Self(SelfOp.AGAIN)); Kind.HELP -> d(Act.Self(SelfOp.HELP)); Kind.SLEEP -> d(Act.Self(SelfOp.SLEEP)); Kind.STOP -> d(Act.Self(SelfOp.STOP)); Kind.RESUME -> d(Act.Self(SelfOp.GO_ON))
            // The app opens, and everything about the money is left to whoever owns it.
            Kind.PAY -> rules(x.words, Act.Open::class.java, Act.Yours::class.java) ?: (app(app).let { (n, id) -> if (id != null) AppName(n!!, id) else null } ?: PURSES.firstNotNullOfOrNull { id -> lexicon.apps.firstOrNull { it.id == id } })?.let { d(Act.Open(it.label, it.id)) } ?: d(Act.Yours("Money is only ever sent by you."))
            Kind.LOGIN -> Deed(listOfNotNull(app(app).let { (n, id) -> if (id != null) Act.Open(n!!, id) else null }, Act.Yours("Passwords, PINs, codes and card numbers are only ever typed by you.")))
            Kind.RULE -> rules(x.words, Act::class.java)?.takeIf { it.acts.any { a -> a is Act.Automate || a is Act.Later } }
            Kind.CHAT -> rules(x.words, Act.Answer::class.java, Act.Self::class.java) ?: SMALL.firstOrNull { it.first.containsMatchIn(w) }?.let { d(Act.Answer(x.words, it.second)) }
            else -> null
        }
    }

    private fun alarm(t: String): Deed? {
        // "In 8 hours" is no eight o'clock.
        val now = told(tidy(t)); Words.split(now.replace(Regex("(?i)^(?:in|after) "), "")).let { x -> if (Times.duration(x, 0)?.end == x.size) return rules("alarm in " + now.replace(Regex("(?i)^(?:in|after) "), ""), Act.Alarm::class.java, Act.Timer::class.java) }
        val s = now.replace(Regex("(?i)^(?:at|by|for|around|before|after|to|on) "), ""); return rules("alarm at $s", Act.Alarm::class.java, Act.Timer::class.java) ?: rules("alarm $s", Act.Alarm::class.java, Act.Timer::class.java) ?: rules("wake me up $s", Act.Alarm::class.java)
    }

    private fun remind(x: Clause, text: String?, time: String?): Deed? {
        if (text == null) return rules(x.words, Act.Remind::class.java)
        if (time == null) return rules("remind me to $text")
        for (t in times(time)) for (s in listOf("remind me to $text $t", "remind me $t to $text")) rules(s, Act.Remind::class.java)?.takeIf { it.gap == null && (it.acts.single() as Act.Remind).text.length <= text.length + 2 }?.let { return it }
        return null
    }

    private fun call(x: Clause, w: String, who: String?, app: String?): Deed? {
        CLOSEST.find(w)?.let { m -> return d(Act.Place(m.groupValues[1] + " near me")) }
        if (who == null || has(Names.plain(who), PRONOUN)) return if (has(w, LASTLY)) d(Act.Settings(Page.CALLS)) else if (who == null) rules("call") else job(x)
        if (has(Names.plain(who), LASTLY)) return d(Act.Settings(Page.CALLS))
        val video = has(w, Regex("\\b(?:video|facetime)\\b")); val a = app(app).takeIf { app != null && !has(Names.plain(app), Regex("^(?:phone|dialer|mobile)$")) }
        if (a?.second != null) return Deed(listOf(Act.Job((if (video) "video call " else "voice call ") + who, a.first, a.second)))
        return rules("call ${person(who)}", Act.Call::class.java)?.let { r -> if (r.gap != null) r else d((r.acts[0] as Act.Call).copy(video = video, speaker = has(w, Regex("\\bspeaker\\b")))) } ?: d(Act.Call(who, has(w, Regex("\\bspeaker\\b")), video))
    }

    private fun message(x: Clause, w: String, who: String?, text: String?, app: String?): Deed? {
        if (who == null) return null
        // "WhatsApp Priya that I'm late" names the messenger with its verb.
        val by = app ?: VERBS.find(w)?.value; val (n, id) = app(by); if (has(Names.plain(who), PRONOUN)) return job(x)
        val via = messenger(id, n) ?: Channel.entries.firstOrNull { it.label.equals(by, true) }
        if (text == null) return if (has(w, HERE)) d(Act.Message(person(who), WHERE_I_AM, if (by == null && lexicon.apps.any { it.id == "com.whatsapp" }) Channel.WHATSAPP else via ?: Channel.WHATSAPP)) else if (via != null) d(Act.Message(person(who), null, via)) else null
        if (via == null) return if (id != null) Deed(listOf(Act.Job("send $who the message: $text", n, id))) else null
        return d(Act.Message(person(who), if (has(w, ASKING)) turned(text) else text, via))
    }

    /** Telugu and Hindi hang the "to" on the name: "Raviki" is for Ravi, unless somebody is really called that. */
    private fun person(who: String): String { if (lexicon.peopleFinder.only(who) != null) return who; val bare = TO.replace(who, ""); return if (bare != who && bare.length > 2 && lexicon.peopleFinder.only(bare) != null) bare else who }

    /** "Ask her if she is coming" says to her: "Are you coming?" */
    internal fun turned(text: String): String {
        val t = text.trim().trimEnd('?', '.'); val m = WHETHER.find(t); val how = m?.groupValues?.get(1)?.trim().orEmpty().lowercase(); val rest = (if (m != null) t.substring(m.range.last + 1) else t).trim()
        val p = THEY.find(rest) ?: return if (m != null && how.isEmpty() || how in setOf("if", "whether")) YOURS.replace(rest) { you(it.value) }.replaceFirstChar(Char::uppercase) + "?" else text
        var verb = p.groupValues[2].lowercase(); var more = rest.substring(p.range.last + 1).trim(); val open = if (how in setOf("if", "whether")) "" else "$how "
        verb = when (verb) { "is", "s", "are", "re" -> "are"; "was", "were" -> "were"; "has" -> "have"; "does" -> "do"; "ll" -> "will"; "d" -> "would"; in HELPS -> verb
            else -> { more = "${if (verb.endsWith("ies")) verb.dropLast(3) + "y" else if (verb.endsWith("sses") || verb.endsWith("shes") || verb.endsWith("ches")) verb.dropLast(2) else verb.removeSuffix("s")} $more".trim(); "do" } }
        return (open + verb + " you " + YOURS.replace(more) { you(it.value) }).trim().replace(Regex("\\s+"), " ").replaceFirstChar(Char::uppercase) + "?"
    }
    private fun you(w: String) = when (w.lowercase()) { "his", "her", "their" -> "your"; "himself", "herself", "themselves" -> "yourself"; else -> "you" }

    private fun settings(x: Clause, w: String, thing: String?, app: String?): Deed? {
        if (has(w, Regex("\\bnotifications?\\b")) && app != null) app(app).let { (n, id) -> if (id != null) return d(Act.AppInfo(n!!, id)) }
        if (thing != null) (rules("open $thing settings", Act.Settings::class.java) ?: rules("open ${thing.replace(Regex("(?i) settings?$"), "")} settings", Act.Settings::class.java))?.let { return it }
        return PAGES.firstOrNull { it.first.containsMatchIn(w) }?.let { d(Act.Settings(it.second)) } ?: rules(x.words, Act.Settings::class.java) ?: if (thing == null && has(w, Regex("\\bsettings?\\b"))) d(Act.Settings(Page.MAIN)) else null
    }

    private fun scroll(x: Clause, w: String): Deed {
        rules(x.words, Act.Scroll::class.java)?.let { return it }
        val way = when { has(w, Regex("\\b(?:top|beginning|start|sabse upar|pai varaku)\\b")) -> Way.TOP; has(w, Regex("\\b(?:bottom|end|last|sabse neeche|chivari)\\b")) -> Way.BOTTOM; has(w, Regex("\\b(?:up|upar|upwards|paiki|paina|above|back)\\b")) -> Way.UP; has(w, Regex("\\bleft\\b")) -> Way.LEFT; has(w, Regex("\\bright\\b")) -> Way.RIGHT; else -> Way.DOWN }
        return d(Act.Scroll(way, if (has(w, LITTLE)) 0 else if (has(w, LOT)) 3 else 1, has(w, Regex("\\b(?:keep|auto|automatically|continue|start|on and on|karte raho|chesthu undu|by itself|until)\\b")), if (has(w, Regex("\\b(?:slow|slowly|slower|dheere)\\b"))) -1 else if (has(w, Regex("\\b(?:fast|faster|quickly|tez|jaldi)\\b"))) 1 else 0))
    }

    private fun list(said: String) = Names.plain(said).replace(Regex("\\b(?:my|the|our|list)\\b"), "").trim().ifEmpty { "shopping" }.let { if (it in setOf("grocery", "groceries")) "shopping" else if (it == "to do") "todo" else it }

    companion object {
        private val NOW = Regex("^(?:(?:right |just )?now|abhi|ippudu|immediately|please|once|today|for now)$"); private val DIGIT = Regex("\\d|\\b(?:one|two|three|four|five|six|seven|eight|nine|ten|half|quarter|hour|minutes?|am|pm|baje)\\b")
        private val VAGUE = Regex("\\b(?:while|during|for (?:some|the|a|now|tonight)|in class|in the meeting|some time|a bit|meeting|class|movie|exam|night|tonight)\\b"); private val LEADS = setOf("till", "until", "til", "for", "at", "in", "after", "by", "on", "from")
        private val FOR = Regex("(?i)^(?:for|of|to|from|in|after|by) "); private val LITTLE = Regex("\\b(?:little|bit|slightly|thoda|thodi|konchem|jara|zara|touch|notch|tad)\\b"); private val LOT = Regex("\\b(?:a lot|lots|much|bahut|way|far|very)\\b")
        private val MOST = Regex("\\b(?:max|maximum|full|fullest|highest|top|loudest|brightest|as (?:loud|bright) as|(?:all the way|completely|fully) up|poora|possible)\\b"); private val LEAST = Regex("\\b(?:min|minimum|lowest|least|dimmest|as (?:dark|dim|low) as|(?:all the way|completely|fully) down)\\b"); private val HALF = Regex("\\b(?:half|middle|medium|aadha|halfway)\\b")
        private val AUTO = Regex("\\b(?:auto|automatic|automatically|adaptive|adapt|adjust|by itself|on its own)\\b"); private val NOT = Regex("\\b(?:off|disable|stop|band|no|dont)\\b"); private val PRONOUN = Regex("^(?:him|her|them|he|she|they|it|this|that|me|you|this (?:person|number|guy|girl)|that (?:person|number|guy|girl)|the (?:person|number))$")
        private val SPOT = Regex("\\b(?:to (?!the next)|part|chorus|climax|end|beginning|start|restart|over again|mark)\\b"); private val WRITES = Regex("\\b(?:asking|draft|compose|explaining|politely|formal|apologi\\w+|requesting|about)\\b"); private val LASTLY = Regex("\\b(?:last|previous|redial|whoever|back|again|recent)\\b")
        private val HERE = Regex("\\b(?:location|where i am|live location)\\b"); private val HINTS = Regex("\\b(?:best move|next move|good move|which move|what move|suggest|hint|should i)\\b"); private val LISTED = Regex("\\blist\\b"); private val DAY = Regex("\\b(?:date|day|din|tareekh|tarikh|tariku|month|year|week|roju)\\b"); private val UNTIL = Regex("\\b(?:until|till|left|how many|kitne din|days|when is|kab)\\b")
        /** "The nearest hospital" is nobody in the contacts. */
        private val CLOSEST = Regex("\\b(?:nearest|closest|nearby) (\\w+(?: \\w+)?)$"); private val NEXT = Regex("(?i)^(?:for )?the next ")
        private val EARLY = Regex("(?i)\\b(\\d{1,2}(?::\\d{2})?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)( ?[ap]\\.?m\\.?)? (tomorrow|today|day after tomorrow|on \\w+day|\\w+day) (morning|evening|night|afternoon|subah|shaam)\\b")
        private val APART = Regex("\\b(\\d{1,2}) ([0-5]\\d)\\b(?! ?(?:min|minute|sec|hour|hr|day|percent|%))"); private val ASKING = Regex("\\b(?:ask|puchho|pucho|adugu|check with)\\b")
        private val WHETHER = Regex("(?i)^(if|whether|when|where|why|what|how|who|which|how much|how many|what time) "); private val THEY = Regex("(?i)^(he|she|they|he'?|she'?|they'?)\\s*'?(s|re|ll|d|\\w+)\\b"); private val YOURS = Regex("(?i)\\b(?:his|her|their|him|them|himself|herself|themselves)\\b")
        private val VERBS = Regex("\\b(?:whatsapp|telegram|signal)\\b"); private val TO = Regex("(?i)(?:ki|ku|ko)$")
        private val SMALL = listOf(Regex("\\b(?:whats up|wassup|sup|kya haal|kya chal|em chestunnav|em sangathi)\\b") to "All good here. What can I do for you?", Regex("^(?:hi|hello|hey|namaste|namaskaram|yo)\\b") to "Hey! What can I do for you?", Regex("\\b(?:thank|thanks|thank you|shukriya|dhanyavaad|good job|well done|nice work|awesome|super|you re the best|you are great)\\b") to "Any time.", Regex("\\b(?:bye|goodbye|see you|good night)\\b") to "See you. I’m here when you need me.")
        private val HELPS = setOf("can", "will", "would", "could", "should", "did", "do", "have", "had", "may", "must")
        /** Who has what, for "order a pizza". Which of them is there, and which was used last, decides. */
        private val SHOPS = listOf(
            Regex("\\b(?:cab|taxi|auto|rickshaw|ride|uber|ola|rapido)\\b") to listOf("com.ubercab", "com.olacabs.customer", "com.rapido.passenger", "in.juspay.nammayatri"),
            Regex("\\b(?:movies?|films?|cinema|show|dune|imax|amb|pvr|inox)\\b") to listOf("com.bt.bms", "com.application.district", "com.district.android", "net.one97.paytm"),
            Regex("\\b(?:trains?|berth|sleeper|irctc)\\b") to listOf("cris.org.in.prs.ima", "com.ixigo.train.ixitrain", "com.confirmtkt.lite", "com.makemytrip"), Regex("\\b(?:bus)\\b") to listOf("in.redbus.android", "com.abhibus.mobile", "com.makemytrip"),
            Regex("\\b(?:flights?|plane)\\b") to listOf("com.makemytrip", "com.goibibo", "com.ixigo.train.ixitrain", "in.goindigo.android"), Regex("\\b(?:hotels?|room|stay|resort)\\b") to listOf("com.makemytrip", "com.oyo.consumer", "com.booking", "com.goibibo", "com.airbnb.android"),
            Regex("\\b(?:milk|eggs?|bread|vegetables?|fruits?|groceries|grocery|onions?|tomatoes|potatoes|rice|dal|atta|sugar|salt|oil|curd|paneer|butter|bananas?|soap|shampoo|chips|coke|water bottles|toothpaste|detergent|maggi|biscuits|doodh|paalu)\\b") to listOf("com.grofers.customerapp", "com.zeptoconsumerapp", "com.bigbasket.mobileapp", "in.swiggy.android"),
            Regex("\\b(?:medicines?|tablets?|paracetamol|syrup|dolo|crocin)\\b") to listOf("com.aranoah.healthkart.plus", "com.phonegap.rxpal", "com.apollo.patientapp"),
            Regex("\\b(?:food|pizzas?|biryanis?|burgers?|dosas?|idlis?|lunch|dinner|breakfast|snacks?|meals?|thali|rolls?|noodles|momos?|sandwich|coffees?|chai|tea|cakes?|ice cream|shawarma|naan|curry|fried rice|eat|hungry|khana|tiffin|starters?|kebabs?|fries|pasta|roti|samosas?)\\b") to listOf("in.swiggy.android", "com.application.zomato", "com.Dominos", "com.done.faasos"),
            Regex("\\b(?:shirts?|t shirts?|jeans|dress|saree|kurta|kurti|shoes|sneakers|sandals|jacket|clothes)\\b") to listOf("com.myntra.android", "com.ril.ajio", "in.amazon.mShop.android.shopping", "com.flipkart.android", "com.meesho.supply"),
            Regex("\\b(?:buy|order|purchase|kharido|konu)\\b") to listOf("in.amazon.mShop.android.shopping", "com.flipkart.android", "com.meesho.supply"))
        private val PURSES = listOf("com.google.android.apps.nbu.paisa.user", "com.phonepe.app", "net.one97.paytm", "in.org.npci.upiapp", "com.dreamplug.androidapp")
        private val BY = listOf(Regex("\\b(?:by|on) (?:foot|walk)|\\bwalk(?:ing)?\\b|\\bpaidal\\b") to Travel.WALK, Regex("\\b(?:bus|train|metro|public transport|transit)\\b") to Travel.TRANSIT, Regex("\\bby (?:bike|cycle|bicycle)\\b|\\bcycling\\b") to Travel.BIKE, Regex("\\b(?:car|drive|driving|cab|auto)\\b") to Travel.DRIVE)
        private val RADIOS = listOf(Regex("\\b(?:hotspot|tethering|share.*(?:internet|net|wifi)|sharing)\\b") to Radio.HOTSPOT, Regex("\\bwi ?fi\\b") to Radio.WIFI, Regex("\\b(?:bluetooth|earbuds|buds|airpods|headphones|earphones|speaker|headset)\\b") to Radio.BLUETOOTH, Regex("\\b(?:data saver)\\b") to Radio.DATA_SAVER,
            Regex("\\b(?:airplane|flight|aeroplane|plane|boarding|landed)\\b") to Radio.AIRPLANE, Regex("\\b(?:battery|power (?:saver|saving)|low power)\\b") to Radio.BATTERY_SAVER, Regex("\\b(?:location|gps)\\b") to Radio.LOCATION, Regex("\\bnfc\\b") to Radio.NFC, Regex("\\b(?:rotat\\w+|orientation|autorotate|portrait|upright)\\b") to Radio.AUTO_ROTATE,
            Regex("\\b(?:night light|blue light|eye comfort|reading mode|warmer|yellow|less blue)\\b") to Radio.NIGHT_LIGHT, Regex("\\b(?:dark|night mode|black|light mode|light theme|white)\\b") to Radio.DARK_MODE, Regex("\\b(?:data|internet|net|cellular)\\b") to Radio.MOBILE_DATA)
        /** Whoever looks for one of these wants to see it, and no switch. */
        private val THINGS = Regex("\\b(?:pass|card|tickets?|status|number|booking|gate|pnr|screen ?shots?|photos?|pictures?|e?mail|password|bill|statement|receipt|router|price|find|search|show|look for|buy|where)\\b"); private val SWITCHES = Regex("\\b(?:turn|switch|enable|disable|activate|put|mode|on|off|kill|stop|start|connect|disconnect)\\b")
        private val SAID = mapOf(Radio.HOTSPOT to "hotspot", Radio.WIFI to "wifi", Radio.BLUETOOTH to "bluetooth", Radio.DATA_SAVER to "data saver", Radio.AIRPLANE to "airplane mode", Radio.BATTERY_SAVER to "battery saver", Radio.LOCATION to "location", Radio.NFC to "nfc", Radio.AUTO_ROTATE to "auto rotate", Radio.NIGHT_LIGHT to "night light", Radio.DARK_MODE to "dark mode", Radio.MOBILE_DATA to "mobile data")
        private val PAGES = listOf(Regex("\\b(?:font|text|letters?|akshar\\w*|screen timeout|display)\\b") to Page.DISPLAY, Regex("\\b(?:ringtone|sound|volume)\\b") to Page.SOUND, Regex("\\bwallpaper\\b") to Page.WALLPAPER, Regex("\\b(?:updates?|upgrade)\\b") to Page.UPDATE, Regex("\\b(?:lock|fingerprint|face unlock|pin|pattern)\\b") to Page.SECURITY, Regex("\\bkeyboard\\b") to Page.KEYBOARD, Regex("\\blanguage\\b") to Page.LANGUAGE,
            Regex("\\b(?:storage|space)\\b") to Page.STORAGE, Regex("\\bbattery\\b") to Page.BATTERY, Regex("\\bdata\\b") to Page.DATA, Regex("\\b(?:time zone|date)\\b") to Page.DATE, Regex("\\b(?:default)\\b") to Page.DEFAULT_APPS, Regex("\\bnotifications?\\b") to Page.NOTIFICATIONS, Regex("\\b(?:sim|network|apn|dns|internet)\\b") to Page.INTERNET)
        private val FACTS = listOf(Regex("\\b(?:battery|charge|charging|charged)\\b") to Fact.BATTERY, Regex("\\b(?:storage|space|gb|room|full)\\b") to Fact.STORAGE, Regex("\\b(?:ram|memory)\\b") to Fact.MEMORY, Regex("\\b(?:wifi|network|internet|signal|connected|online|sim|ip)\\b") to Fact.NETWORK, Regex("\\b(?:phone|mobile|model|android|version|software)\\b") to Fact.DEVICE, Regex("\\bvolume\\b") to Fact.VOLUME)
    }
}
