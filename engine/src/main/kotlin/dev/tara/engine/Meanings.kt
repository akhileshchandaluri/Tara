package dev.tara.engine

/** The browsers people have. A page in one of them can be anything: a game, a film, a shop. */
val BROWSERS = setOf("com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.firefox", "com.brave.browser", "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native", "com.duckduckgo.mobile.android", "com.mi.globalbrowser", "com.vivo.browser", "com.heytap.browser", "com.UCMobile.intl")

/**
 * Everything a sentence could mean, the likeliest first. Usually only the first of them is needed. But when somebody says the
 * same thing again, the first one was wrong, and doing it once more would be wrong once more. Then the next one has its turn.
 *
 * Nothing in here knows what somebody might want. It takes the sentence apart in every way that makes sense, reads each part
 * on its own, and puts a thing that was named to every use its verb allows.
 */
class Meanings(private val lexicon: Lexicon, private val reader: Reader, private val weave: Weave? = null) {
    /** What [text] can mean apart from what was [tried] already. [front] is the app that is open. What only might be meant isn't [Reading.sure]. */
    fun of(text: String, tried: List<List<Act>> = emptyList(), front: Front? = null): List<Reading> {
        val out = LinkedHashMap<String, Reading>(); val not = tried.mapNotNull { it.lastOrNull()?.let(Mend::key) }.toSet()
        fun add(acts: List<Act>?, sure: Boolean = true) {
            if (acts.isNullOrEmpty() || acts.any { it is Act.Ask || it is Act.Open && it.id == null }) return
            // Opening Chrome first and then doing the same wrong thing there is still the same wrong thing.
            val k = Mend.key(acts.last()); if (k in not || k in out) return; out[k] = Reading(text, acts, sure = sure)
        }
        val first = reader.read(text); if (first.gap == null && !first.declined) add(first.acts)
        weave?.read(text, first)?.takeIf { it.gap == null }?.let { add(it.acts) }
        val cuts = cuts(text)
        for ((app, rest) in cuts) add(inside(app, rest))
        for (rest in lasts(text)) { val r = reader.read(rest); if (r.gap == null) add(r.acts) }
        // What didn't play in one place is most likely wanted in the next. Everything else that is named could be many things.
        var next = true; for (x in cuts.firstOrNull().let { c -> if (c == null) things(text, first, null) else things(c.second, reader.read(c.second), c.first) }) { val n = out.size; add(x, next && (x.last() is Act.Play || x.last() is Act.Game || x.last() is Act.Job)); if (out.size > n) next = false }
        // Whatever it is, it is done in the app that was named, or in the one that is open, by looking at it.
        for ((app, rest) in cuts) add(listOf(Act.Job(up(rest), app.label, app.id)))
        if (cuts.isEmpty() && front != null) add(listOf(Act.Job(up(text), front.label, front.id)), false)
        return out.values.toList()
    }

    /**
     * Whoever says "open Files and find my resume" wants it found in Files. When [r] has lost the app that was named, or opens it and then goes
     * somewhere else for the rest, this is what was meant. Null when [r] is fine as it is.
     */
    fun placed(text: String, r: Reading): Reading? {
        if (r.declined || r.gap != null) return null; val (app, rest) = cuts(text).firstOrNull() ?: return null; val web = app.id in BROWSERS
        fun there(a: Act): Boolean = when (a) { is Act.Open -> a.id == app.id; is Act.Job -> a.id == app.id; is Act.Game -> a.id == app.id; is Act.Search -> a.site != Site.WEB || web; is Act.Fetch, is Act.Shots -> false; is Act.AppInfo -> !OWN.containsMatchIn(Names.plain(rest)); is Act.Uninstall, is Act.Point -> true; is Act.Play -> a.site != null && PLACES[app.id] == a.site; is Act.Message -> a.via.label.equals(app.label, true); is Act.Post -> a.id == app.id; is Act.Give -> a.id == app.id
            is Act.Link -> !web; is Act.Settings, is Act.Toggle, is Act.Quiet, is Act.Brightness, is Act.Volume, is Act.ScreenTimeout -> app.id == "com.android.settings"; is Act.Compose, is Act.Mail, is Act.Draft -> true; is Act.Alarm, is Act.Alarms, is Act.Timer, is Act.TimerControl, is Act.Stopwatch, is Act.Agenda, is Act.Event, is Act.Note, is Act.Notes, is Act.Call, is Act.Directions, is Act.Place, is Act.Weather, is Act.Camera, is Act.Snap -> true; else -> false }
        // "Play" in a browser is no search. A page has to be found there, and then it has to be started.
        val plays = web && r.acts.singleOrNull() is Act.Search && PLAY.containsMatchIn(Names.plain(rest)) && !FIND.containsMatchIn(Names.plain(rest)); val loose = r.acts.size > 1 && r.acts.drop(1).any { a -> !there(a) && (a is Act.Search || a is Act.Play || a is Act.Open && a.id == null || a is Act.Ask || a is Act.Game || a is Act.Job || a is Act.Fetch || a is Act.Shots) }
        if (!plays && !loose && r.acts.any(::there)) return null; if (!plays && !loose && r.acts.singleOrNull().let { it is Act.Ask || it is Act.Later || it is Act.Automate } && Words.split(rest).size < 2) return null
        // Something for later, or for whenever it happens, is no visit to an app.
        if (r.acts.any { it is Act.Automate } || r.acts.singleOrNull() is Act.Later && LATER.containsMatchIn(Names.plain(text))) return null
        return inside(app, rest)?.takeIf { x -> x.map(Mend::key) != r.acts.map(Mend::key) }?.let { Reading(text, it) }
    }

    private fun up(s: String) = s.trim().trimEnd('.', '!', '?', ',').replaceFirstChar(Char::uppercase)
    private fun app(said: String): AppName? = lexicon.appFinder.only(said)?.item?.takeIf { a -> Names.score(said, a.label) >= .86 || Names.others(said).any { Names.plain(it) == Names.plain(a.label) } }
        // "The browser" is whichever there is.
        ?: if (Names.plain(said) in setOf("browser", "web", "internet", "web browser", "google", "chrome")) lexicon.apps.firstOrNull { it.id in BROWSERS } else null

    /** The app that is named as the place, and what is to be done there: "open Chrome and play chess", "play chess in Chrome". */
    private fun cuts(text: String): List<Pair<AppName, String>> {
        val t = Words.split(text).filter { it.low.any(Char::isLetterOrDigit) }; val out = ArrayList<Pair<AppName, String>>(); if (t.size < 3) return out
        fun words(a: Int, b: Int) = if (a >= b) "" else text.substring(t[a].start, t[b - 1].end)
        val go = t.indexOfFirst { it.low !in LEADS }.coerceAtLeast(0)
        val from = when (t[go].low) { "open", "launch", "start", "use", "in", "on", "using" -> go + 1; "go" -> if (t.getOrNull(go + 1)?.low in setOf("to", "into")) go + 2 else null; else -> null }?.let { if (t.getOrNull(it)?.low in setOf("the", "my")) it + 1 else it }
        if (from != null) for (n in 3 downTo 1) {
            if (from + n >= t.size) continue
            val a = app(words(from, from + n)) ?: continue; var k = from + n; while (k < t.size && t[k].low in JOINTS) k++
            // Without an "and" it has to go on with something to do. "Open Clock settings" and "open Spotify info" are names.
            if (k < t.size && (k > from + n || t[k].low in DOES)) { out += a to words(k, t.size); break }
        }
        for (i in t.size - 2 downTo go + 1) if (t[i].low in setOf("in", "on", "using", "with", "from", "through")) { val k = if (t[i + 1].low in setOf("the", "my")) i + 2 else i + 1; if (k < t.size) app(words(k, t.size))?.let { a -> out += a to words(go, i) }; break }
        return out.distinctBy { it.first.id to Names.plain(it.second) }
    }
    /** The last thing in a sentence with several. */
    private fun lasts(text: String): List<String> { val t = Words.split(text); val at = t.indexOfLast { it.low in setOf("and", "then", "aur", "phir") }; return if (at in 1 until t.size - 1) listOf(text.substring(t[at + 1].start)) else emptyList() }

    /** What [rest] means in [app]. A song is played by a music app, a game in a browser is a page, and what an app can do by itself needs nobody to look at it. */
    fun inside(app: AppName, rest: String): List<Act>? {
        val r = reader.read(rest); val a = r.acts.singleOrNull(); val web = app.id in BROWSERS; val site = PLACES[app.id]
        return when {
            // Its own settings are somewhere in the app itself, and not on the page Android keeps about it.
            OWN.containsMatchIn(Names.plain(rest)) && app.id != "com.android.settings" -> listOf(Act.Job(up(rest), app.label, app.id))
            r.gap != null || r.acts.isEmpty() || a is Act.Ask || a is Act.Open && a.id == null -> listOf(Act.Job(up(rest), app.label, app.id))
            // In a browser it is the game that counts, and not an app of a similar name that happens to be here.
            a is Act.Game -> listOf(if (web) a.copy(name = OBJECT.find(Names.plain(rest))?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let(::up) ?: a.name, id = app.id) else a.copy(name = app.label, id = app.id))
            a is Act.Play -> if (site?.plays == true) listOf(a.copy(site = site)) else listOf(Act.Job(up(rest), app.label, app.id, or = if (web) Act.Play(a.query, Site.YOUTUBE) else null))
            a is Act.Search -> if (site != null) listOf(a.copy(site = site)) else if (web) listOf(a.copy(site = Site.WEB)) else listOf(Act.Job(up(rest), app.label, app.id))
            a is Act.Message -> Channel.entries.firstOrNull { it.label.equals(app.label, true) }?.let { listOf(a.copy(via = it)) } ?: listOf(Act.Job(up(rest), app.label, app.id))
            a is Act.Job -> listOf(a.copy(app = app.label, id = app.id))
            // "Open Photos and show me the screenshots": they are to be seen there, and not only the last of them.
            a is Act.Fetch || a is Act.Shots -> listOf(Act.Job(up(rest), app.label, app.id))
            else -> listOf(Act.Open(app.label, app.id)) + r.acts
        }
    }

    /** What was named, put to every use its verb allows: something to play can be a song, a video or a game, and a name that nobody has may only sound like one that somebody does. */
    private fun things(text: String, first: Reading, at: AppName?): List<List<Act>> {
        val p = Names.plain(text); val out = ArrayList<List<Act>>(); fun has(r: Regex) = r.containsMatchIn(p)
        val a = first.acts.lastOrNull(); val said = when (a) { is Act.Later, is Act.Automate, is Act.Ask -> null; is Act.Open -> a.app; is Act.Call -> a.who; is Act.Message -> a.who; is Act.Game -> a.name; is Act.Job -> null; else -> a?.freeText } ?: OBJECT.find(p)?.groupValues?.get(1); val q = said?.trim()?.takeIf { it.isNotEmpty() } ?: return out
        if (has(PLAY)) { reader.read("play $q").acts.filterIsInstance<Act.Game>().firstOrNull()?.let { out += listOf(it) }; out += listOf(Act.Play(q)); out += listOf(Act.Play(q, Site.YOUTUBE)); near(q, lexicon.apps, .3f) { it.label }.take(1).forEach { out += listOf(Act.Open(it.label, it.id)) } }
        if (has(OPEN)) { near(q, lexicon.apps) { it.label }.take(3).forEach { out += listOf(Act.Open(it.label, it.id)) }; if (at == null) out += listOf(Act.Search(q)) }
        // "My resume" is somebody's own, and lies on the phone.
        if (has(FIND) && at == null && MINE.containsMatchIn(p)) lexicon.appFinder.only("files")?.item?.let { out += listOf(Act.Job(up(text), it.label, it.id)) }
        if (has(FIND)) { PLACES[at?.id]?.let { out += listOf(Act.Search(q, it)) }; out += listOf(Act.Search(q)); out += listOf(Act.Search(q, Site.YOUTUBE)) }
        if (has(GO)) { out += listOf(Act.Directions(q)); out += listOf(Act.Place(q)) }
        if (a is Act.Call) near(a.who, lexicon.people) { it.name }.take(3).forEach { out += listOf(a.copy(who = it.name)) }
        if (a is Act.Message && a.who != null) near(a.who, lexicon.people) { it.name }.take(3).forEach { out += listOf(a.copy(who = it.name)) }
        return out
    }
    /** The ones whose name sounds most like [said]. */
    private fun <T> near(said: String, all: List<T>, most: Float = .4f, name: (T) -> String): List<T> = all.map { x -> x to minOf(Sounds.far(said.replace(" ", ""), Names.plain(name(x)).replace(" ", "")), Names.plain(name(x)).split(' ').first().let { if (it.length > 3) Sounds.far(said.replace(" ", ""), it) + .05f else 1f }) }.filter { it.second < most }.sortedBy { it.second }.map { it.first }

    companion object {
        private val LEADS = setOf("please", "can", "could", "will", "would", "you", "hey", "ok", "okay", "tara", "now", "just", "then", "and", "so", "actually", "i", "want", "to", "let", "s", "me")
        private val DOES = "play search find show watch listen look go like comment follow order book buy add check read send message post upload download skip pause scroll tap click press type write create make turn switch delete remove share save start stop sort filter track call".split(' ').toSet()
        private val JOINTS = setOf("and", "then", "to", "aur", "phir", "app", ",", "for", "me")
        private val PLAY = Regex("\\b(?:play|khel\\w*|watch|listen|put on|start|chal\\w+|baj\\w+)\\b"); private val OPEN = Regex("\\b(?:open|launch|start|go to|kholo|khol)\\b"); private val FIND = Regex("\\b(?:find|search|look|show|get|dhund\\w*|google)\\b"); private val GO = Regex("\\b(?:navigate|directions?|take me|route|go to|way to|reach|drive)\\b")
        private val LATER = Regex("\\b(?:at|in|after|by|tomorrow|tonight|morning|evening|afternoon|night|am|pm|every|minutes?|hours?|seconds?|oclock)\\b")
        private val OWN = Regex("^(?:(?:go|get) (?:in ?)?to|open|show(?: me)?|find) (?:the |its |your )?(?:app )?(?:settings|preferences|options)$"); private val MINE = Regex("\\bmy\\b"); private val OBJECT = Regex("\\b(?:play|open|find|search(?: for)?|watch|start|launch|show(?: me)?|call|text|message|get|listen to|put on|look (?:for|up)|navigate to|go to|take me to)\\s+(?:the |a |an |my |some )?(\\S.*)$")
        /** Apps that can be searched, or told what to play, without looking at them. */
        val PLACES = mapOf("com.google.android.youtube" to Site.YOUTUBE, "com.spotify.music" to Site.SPOTIFY, "com.google.android.apps.youtube.music" to Site.YT_MUSIC, "com.google.android.apps.maps" to Site.MAPS, "com.android.vending" to Site.PLAY_STORE, "in.amazon.mShop.android.shopping" to Site.AMAZON, "com.flipkart.android" to Site.FLIPKART, "com.myntra.android" to Site.MYNTRA, "in.swiggy.android" to Site.SWIGGY, "com.application.zomato" to Site.ZOMATO)
    }
}
