package dev.tara.engine

/** The app someone is looking at while they ask for something. */
class Front(val label: String, val id: String)

/**
 * The same words mean something else with an app open. "The first video" is on the screen then and not the name of a song,
 * "search for shoes" in a shop means that shop, and "make it full screen" is about whatever is playing. This is where
 * a request that was understood by itself is fitted to what is in front of the person who said it.
 */
object Here {
    /** What a button may say that does what was asked for. */
    private val DEEDS = mapOf("add" to "add|+|add to cart|add to bag|add to basket|add item|add to list", "put" to "add|+|add to cart", "order" to "order|reorder|order again|add|order now", "buy" to "buy|buy now|get it", "book" to "book|book now|book tickets|book a table|reserve", "reserve" to "reserve|book",
        "follow" to "follow|follow back", "unfollow" to "following|unfollow", "install" to "install|get", "get" to "get|install|add", "download" to "download|get", "update" to "update", "remove" to "remove|delete|-|−", "delete" to "delete|remove", "call" to "call", "message" to "message|chat", "chat" to "chat|message",
        "join" to "join|join now", "subscribe" to "subscribe", "accept" to "accept|confirm", "confirm" to "confirm|accept", "decline" to "decline|ignore|reject|delete", "ignore" to "ignore|decline", "connect" to "connect", "invite" to "invite", "select" to "select|choose", "choose" to "choose|select", "track" to "track|track order|track package", "cancel" to "cancel", "enable" to "enable|turn on", "claim" to "claim|collect", "apply" to "apply|easy apply|apply now", "save" to "save", "rate" to "rate|rate now")
        .mapValues { (_, v) -> v.split('|').toSet() }
    private val FLIPS = Regex("\\b(?:turn|switch|put|flip) (?:\\w+ ){0,4}?(?:on|off)\\b|\\b(?:turn|switch) (?:on|off)\\b|\\b(?:enable|disable|activate|deactivate)\\b")
    /** Whether [goal] is only reached once something has been switched on or off. */
    fun flips(goal: String) = FLIPS.containsMatchIn(Names.plain(goal))
    private val SWITCHES = setOf(Role.SWITCH, Role.CHECK, Role.OPTION)
    fun switches(s: Scene, n: Node) = n.role in SWITCHES || n.checkable || s.touchable(n).let { it.role in SWITCHES || it.checkable }
    /** The switch in the same line as [n], if [n] is only the name of it. */
    fun switch(s: Scene, n: Node): Node? = if (switches(s, n)) null else s.nodes.filter { s.visible(it) && it.enabled && it.role == Role.SWITCH && it.box.y in n.box.top - n.box.height..n.box.bottom + n.box.height && it.box.left >= n.box.left }.minByOrNull { kotlin.math.abs(it.box.y - n.box.y) }

    /** The slider that [n] is the name of: the nearest one just below it or beside it. */
    fun slider(s: Scene, n: Node): Node? = if (n.role == Role.SLIDER) n else s.nodes.filter { s.visible(it) && it.enabled && it.role == Role.SLIDER && it.box.y in n.box.top..n.box.bottom + s.height / 10 }.minByOrNull { it.box.y - n.box.y }

    private val SMALL = ("a an the my your his her our their this that it to of on off in into for from with at by and or how do does i you me we is are be can could please now change set turn switch put make let get give " +
        "show teach tell open go use find see look up down more less enable disable start stop add remove new phone app settings setting").split(' ').toSet()
    private fun core(s: String) = Names.plain(s).split(' ').filter { it.length > 2 && it !in SMALL }.map { it.removeSuffix("s") }.distinct()
    /** How much of what was asked for stands on a button word for word, from 0 to 1. "Phone ringtone" has all of "change my ringtone", "Dial pad tones" has nothing of it. */
    fun word(goal: String, label: String): Float { val want = core(goal).ifEmpty { return 0f }; val has = core(label); return want.count { it in has }.toFloat() / want.size }

    private val QUERY = Regex("(?i)^\\W*(?:please |can you |could you |now |just |then )*(?:search|look up)(?: up)?(?: for| about)? [\"“']?(.+?)[\"”']?(?: (?:here|there|on (?:it|this (?:site|page|website|app))))?\\W*$")
    private val AFTER = Regex("(?i)\\b(?:and|then)\\s+(?:\\w+\\s+)?(?:open|play|tap|click|press|select|choose|buy|add|order|show|tell|send|share|download|read|pick|sort|filter|go|watch|book|like|save|call|scroll)\\b")
    /** What is to be typed into the search box, when that is all there is to do: "search for wings of fire". Every app and every page has such a box. */
    fun query(goal: String): String? = QUERY.find(goal.trim())?.groupValues?.get(1)?.trim()?.takeIf { q -> q.split(' ').size <= 10 && q.length > 1 && !AFTER.containsMatchIn(q) && Names.plain(q) !in setOf("it", "that", "this", "them", "something") &&
        // "Search my mail for the flight" says where, and only then what.
        (!q.contains(" for ") || Regex("(?i)\\b(?:search|look up)(?: up)? for\\b").containsMatchIn(goal)) }
    private val GLASS = Regex("(?i)^(?:open |tap to |show )?search\\b(?!.*\\b(?:voice|lens|image|camera|history|settings|clear)\\b)")
    /** The box for searching on [s], if there is one, and otherwise the magnifying glass that opens it. The address bar of a browser searches the web and not this page. */
    fun seeker(s: Scene, opened: Boolean): Pair<Node?, Node?> {
        fun bar(n: Node) = s.app in BROWSERS && (n.id.contains("url") || n.id.contains("location") || n.id.contains("omnibox") || n.box.bottom < s.height * 9 / 100)
        val boxes = s.nodes.filter { it.editable && !it.password && it.enabled && s.visible(it) && !bar(it) }
        val box = boxes.firstOrNull { GLASS.containsMatchIn(s.name(it)) || "search" in it.id || "query" in it.id || GLASS.containsMatchIn(it.hint) } ?: boxes.singleOrNull()?.takeIf { opened }
        val glass = if (box != null) null else s.nodes.filter { s.visible(it) && it.enabled && !it.editable && s.touchable(it).let { t -> t.clickable && t.enabled } && !bar(it) && s.name(it).let { n -> n.length < 40 && GLASS.containsMatchIn(n) } }.distinctBy { s.touchable(it).at }.minByOrNull { it.box.y * 4 + s.name(it).length * 10 }
        return box to glass
    }

    private fun said(s: String) = s.trim().let { if (it in setOf("+", "-", "−")) it else Names.plain(it) }

    /**
     * "Add masala dosa": the dish is only the name. What is to be pressed is the button that belongs to it and says "Add".
     * Every such button belongs to the name that stands nearest to it. Null when [n] is the button already, or has none.
     */
    fun button(goal: String, s: Scene, n: Node): Node? {
        val w = Names.plain(goal).split(' '); val want = w.take(4).firstNotNullOfOrNull { DEEDS[it] } ?: return null
        val own = said(s.name(n)); if (own in want || want.any { it.length > 2 && own.startsWith("$it ") }) return null
        val lines = s.nodes.filter { s.visible(it) && it.text.count(Char::isLetter) >= 3 && it.text.length < 90 && said(it.text) !in want }
        fun far(b: Box, x: Box): Int { val dy = maxOf(0, maxOf(x.top - b.bottom, b.top - x.bottom)); val dx = maxOf(0, maxOf(x.left - b.right, b.left - x.right)); return kotlin.math.abs(b.y - x.y) * 2 + dy * 4 + dx / 5 }
        // A price or the number of minutes says nothing about whose button it is, only the name does.
        fun name(x: Node) = x.text.count(Char::isLetter) > x.text.count(Char::isDigit) + 2
        val heads = lines.filter(::name)
        return s.nodes.filter { b -> s.visible(b) && b.enabled && b.at != n.at && said(s.name(b)) in want && kotlin.math.abs(b.box.y - n.box.y) < s.height / 9 }.distinctBy { s.touchable(it).at }
            .filter { b -> heads.minByOrNull { far(b.box, it.box) }?.let { it.at == n.at || Names.plain(it.text) == Names.plain(n.text) } == true }.minByOrNull { far(it.box, n.box) }
    }

    private val DROPS = Regex("(?i)^(?:(?:hey|ok|okay|please|now|tara|no|wait)[\\s,]+)*(?:stop|pause|leave|forget|cancel|drop|quit)(?: doing)? (?:that|this|it|everything)(?: now| for now)?[\\s,.]+(?:(?:and|then)[\\s,]+)+(?=\\S)")
    /** "Stop that and open Spotify" while there is nothing to stop is only about Spotify. */
    fun idle(text: String): String = DROPS.find(text)?.let { text.substring(it.range.last + 1).replaceFirstChar(Char::uppercase) } ?: text

    private const val THING = "videos?|reels?|shorts?|clips?|movies?|films?|episodes?|songs?|tracks?|albums?|playlists?|posts?|photos?|pictures?|images?|pics?|stor(?:y|ies)|status(?:es)?|comments?|messages?|chats?|threads?|e?mails?|results?|links?|buttons?|icons?|tabs?|options?|items?|products?|ones?|things?|ads?|adverts?|pages?|articles?|cards?|rows?|entr(?:y|ies)|files?|folders?|contacts?|profiles?|channels?|groups?|restaurants?|dish(?:es)?|offers?|notifications?|lists?|menus?|suggestions?|cabs?|rides?|hotels?|flights?|trains?|bus(?:es)?"
    private const val POINT = "first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth|last|next|previous|top|topmost|bottom|middle|other|same|latest|newest|recent|1st|2nd|3rd|\\d+th|pehla|pehli|dusra|dusri|teesra|teesri|aakhri|agla|agli"
    private val pointing = Regex("^(?:the |a |that |this |these |those |my |your )?(?:(?:$POINT) ){1,2}(?:\\w+ )?(?:$THING)\\b.*|^(?:the |that |this )?(?:$POINT)$")
    private val shown = Regex("^(?:this|that|it|these|those|them|ye|yeh|wo|woh|isko|usko|ise|use)(?: (?:$THING))?(?: here| there| again| now)?$|^(?:this|that|these|those) (?:$THING)\\b.*|^(?:the )?ones? (?:with|about|by|from|that|on|at|called|where|of|in)\\b.*")
    private val named = Regex("^the (?:$THING) (?:with|about|by|from|that|on|at|called|where|of|in|below|above|next to)\\b.*")

    /** "The first video", "this one", "the one about cats": something that can be seen, not the name of anything. */
    fun points(q: String): Boolean { val p = Names.plain(q).replace(Regex("\\b(\\d+) (st|nd|rd|th)\\b"), "$1$2"); return pointing.matches(p) || shown.matches(p) || named.matches(p) }

    private val verb = Regex("^(?:(?:please|now|then|and|so|okay|ok|just|can you|could you|will you|i want to|i want you to|let me|lets) )*(play|watch|open|start|show(?: me)?|see|view|read|buy|order|book|put on|listen to|give me|get)\\s+(.+)$")
    private val stepping = Regex("^(?:the )?(?:next|previous|prev|last|top|bottom)(?: (?:song|track|one|video|episode))?$")
    /** Something is to be done with a thing that only the screen can tell: "play this one", "open the second result". No rule may guess here, or "one" becomes an hour. */
    fun handles(text: String): Boolean = verb.find(Names.plain(text))?.groupValues?.get(2)?.let { points(it) && !stepping.matches(it) && it !in setOf("it", "this", "that") } == true

    private val YOUTUBE = "com.google.android.youtube"
    private val musical = mapOf("com.spotify.music" to Site.SPOTIFY, "com.google.android.apps.youtube.music" to Site.YT_MUSIC)
    /** Shops whose own address for a search was seen to open right inside their app. */
    private val shops = mapOf("in.swiggy.android" to Site.SWIGGY, "in.amazon.mShop.android.shopping" to Site.AMAZON, "com.flipkart.android" to Site.FLIPKART, "com.myntra.android" to Site.MYNTRA)
    private val finders = musical + shops + mapOf(YOUTUBE to Site.YOUTUBE, "com.google.android.apps.maps" to Site.MAPS, "com.android.vending" to Site.PLAY_STORE)
    /** Apps with things of their own to play. "Play the news" in one of these is for that app. */
    private val plays = Regex("netflix|hotstar|jio(cinema|\\.media|play)|saavn|gaana|wynk|primevideo|avod|zee5|sonyliv|mxtech|twitch|audible|podcast|pocketcasts|hungama|soundcloud|apple.*music|disney|kukufm|pocketfm|instagram|facebook|vlc|gallery")
    private val browser = Regex("chrome|browser|firefox|opera|brave|edge|duckduckgo|sbrowser")
    /** Messengers Tara opens by name, and the ones where she works on the screen instead. */
    private val channels = mapOf("com.whatsapp" to Channel.WHATSAPP, "com.whatsapp.w4b" to Channel.WHATSAPP, "org.telegram.messenger" to Channel.TELEGRAM, "org.thoughtcrime.securesms" to Channel.SIGNAL)
    private val talks = Regex("instagram|messenger|orca|snapchat|discord|slack|teams|linkedin|twitter|bumble|tinder|hinge")
    private val clips = Regex("(?i)\\b(reels?|shorts?|story|stories|status)\\b")

    /** A question about something that is on the screen. "What is he saying" can't be answered without it. */
    private val seen = Regex("\\b(this|these|here|he|she|him|they|the (?:video|page|article|post|chat|screen|song|product|comments?|message|picture|photo|person|guy|girl|man|woman|price)|ye|yeh|isme|yahan|iska|iski)\\b")

    private fun names(text: String, s: Site) = Names.plain(text).let { t -> s.names.any { " $it " in " $t " } }

    /** Words that point at something instead of naming it: "it", "this with Rahul", "the first one", "my liked songs". */
    private val pointer = Regex("^(?:(?:the|a|an|some|to|at|in|on|for) )*(?:it|its|this|that|these|those|them|they|he|she|him|her|his|hers|their|here|there|one|ones|my|mine|same|other|$POINT|ye|yeh|wo|woh|isko|usko|ise|use|iska|uska|iss|uss|mera|meri|mere)\\b|\\b(?:of|in|on|from|with|about|to|ko|ka|ki) (?:it|this|that|them|him|her|these|those)$")
    private val pointed = Regex("\\b(?:this|that|these|those|it|them|him|her|his|their|the (?:$POINT)|ye|yeh|isko|usko|ise|iska|iski|uska|uski)\\b")
    private fun loose(s: String?) = s != null && pointer.containsMatchIn(Names.plain(s))
    private val thing = Regex("^(?:the |this |that )?(?:$THING|text|number|address|code|url|name|caption|title|word|words|lyrics|whole .*)$")

    private val travel = Regex("\\b(navigat\\w*|directions?|route|drive|driving|walk|walking|cycle|cycling|bicycle|bike|bus|metro|train|transit|cab|auto|ride|take me|get me|drop me|bring me|way to|reach|le chalo|le jao|jana|jaana|kaise|chalo|how far|how long|distance)\\b")
    private val nearby = Regex("\\b(near|nearby|nearest|closest|around|map|maps|located|kahan|kidhar|where)\\b")
    private val maps = Regex("maps|waze|mappls|mapmyindia|uber|olacabs|rapido|here\\.app")
    private val mails = Regex("\\bgm$|mail|outlook|inbox|proton")
    private val swiped = Regex("instagram|musically|trill|snapchat|katana|sharechat|moj\\b|josh|roposo")
    private val goes = Regex("^(?:(?:please|now|then|and|so|okay|ok|just|can you|could you|will you|i want to|let me|lets|arre|hey) )*(?:go|open|click|tap|press|select|enter|get into|get in|take me|show me the|scroll|find)\\b")
    private val match = Regex("^(?:(?:a|the|one|another|this|new) )*(?:game|match|round)\\b")
    /** Things someone has inside an app, which takes some looking around there: "where is my package", "who liked my last post". */
    private val theirs = Regex("\\b(my|mine|mera|meri|mere)\\b|^who (?:\\w+ )?(?:called|messaged|texted|liked|commented|sent|followed|viewed|saw|replied|wrote)\\b")
    /** "The delivery time", "is there parking": said about whatever is open. "The capital of France" isn't. */
    private val definite = Regex("^(?:what|whats|when|where|how|how much|how long|how good|which)(?: s)?(?: (?:is|are|was))? the \\w+(?: \\w+)?$|^(?:is|are|was|were) there\\b|^(?:any|how much|how many|how long|what time|when does|where am i|which one)\\b|\\b(?:it|here|there)\\b")

    /** One step of a request, as it is meant with [f] in front. [words] is all that was said when this is its only step. */
    fun fit(a: Act, words: String, f: Front): Act {
        fun screen(or: Act? = a) = Act.Job(words, f.label, f.id, or)
        val w = Names.plain(words)
        return when (a) {
            is Act.Play -> when {
                match.containsMatchIn(Names.plain(a.query)) -> Act.Game(f.label, f.id)
                points(a.query) || loose(a.query) -> screen(null)
                a.site != null -> a
                f.id == YOUTUBE -> a.copy(site = Site.YOUTUBE)
                f.id in musical -> a.copy(site = musical[f.id])
                plays.containsMatchIn(f.id) -> screen()
                // "Put it on speaker" during a call has nothing to do with music.
                else -> if (pointed.containsMatchIn(w)) screen(null) else a
            }
            is Act.Search -> when {
                loose(a.query) || "on this page" in w || "in this" in w -> screen(null)
                a.site != Site.WEB || names(words, Site.WEB) || browser.containsMatchIn(f.id) -> a
                f.id in finders -> a.copy(site = finders.getValue(f.id))
                else -> screen()
            }
            // "Go to my orders" in a shop is a page there. Only when the way somewhere is meant does the map come up.
            is Act.Directions -> if (loose(a.to)) (if (Brain.asking(words)) Act.Ask(words, About.SCREEN) else screen(null)) else if (travel.containsMatchIn(w) || maps.containsMatchIn(f.id)) a else screen(null)
            is Act.Place -> if (loose(a.query)) screen(null) else if (nearby.containsMatchIn(w) || maps.containsMatchIn(f.id)) a else fit(Act.Search(a.query), words, f)
            // Nothing on the phone has that name, so it must be something in the app.
            is Act.Open -> if (a.id == null) screen() else if (loose(w.substringAfter(' ')) && Names.plain(a.app) != w.substringAfter(' ')) screen(null) else a
            is Act.Media -> when {
                a.op == MediaOp.NEXT && clips.containsMatchIn(words) -> Act.Scroll(Way.DOWN)
                a.op == MediaOp.PREVIOUS && clips.containsMatchIn(words) -> Act.Scroll(Way.UP)
                (a.op == MediaOp.NEXT || a.op == MediaOp.PREVIOUS) && swiped.containsMatchIn(f.id) -> screen(null)
                else -> a
            }
            is Act.Message -> when {
                loose(a.who) -> screen(null)
                a.via != Channel.SMS || Regex("(?i)\\b(sms|text message)\\b").containsMatchIn(words) -> a
                f.id in channels -> a.copy(via = channels.getValue(f.id))
                talks.containsMatchIn(f.id) -> screen()
                // "Send this to Rahul" is about what is open, and not a message that says "this".
                loose(a.text) -> screen(null)
                else -> a
            }
            is Act.Call -> if (loose(a.who) || pointed.containsMatchIn(w) || Regex("\\bthe (?:shop|store|restaurant|place|driver|hotel|hospital|number|seller|owner|office)\\b").containsMatchIn(w)) screen(null) else a
            // "Click on a seat" means any of them, and "tap it properly" the one from before. Neither is written on a button.
            is Act.Tap -> if (Regex("^(?:on |in )?(?:(?:a|an|any|some|one of) .+|it|it .+|them|him|her)$").matches(Names.plain(a.label))) screen(null) else a
            is Act.Share -> if (loose(a.text) || thing.matches(Names.plain(a.text))) screen(null) else a
            is Act.Copy -> if (loose(a.text) || thing.matches(Names.plain(a.text))) screen(null) else a
            is Act.Reply -> if (loose(a.who) || mails.containsMatchIn(f.id)) screen(null) else a
            is Act.Inbox -> if (a.op == InboxOp.FROM && loose(a.who)) Act.Ask(words, About.SCREEN) else a
            // "Delete this mail" is about one mail. Nobody means the whole app without saying so.
            is Act.Uninstall -> if (Regex("\\b(uninstall|app)\\b").containsMatchIn(w)) a else screen(null)
            // In the phone's own settings "go to battery" is a page and no question.
            is Act.Tell -> if (goes.containsMatchIn(w) && f.id.contains("settings")) screen(null) else a
            // Already in that app, a tab at the bottom is quicker than an address.
            is Act.Link -> if (Inside.owner(a.url) == f.id) screen() else a
            is Act.Press -> if (a.key == Key.LAST_APP && !Regex("\\b(?:apps?|application|switch|reopen)\\b").containsMatchIn(w)) screen(null) else a
            is Act.Note, is Act.Forget -> if (pointed.containsMatchIn(w) && w.split(' ').size <= 4) screen(null) else a
            is Act.Job -> if (a.app == null) a.copy(app = f.label, id = f.id) else a
            // Whoever wants something done with an app open means that app. Questions are answered in words, from the screen if they are about it.
            is Act.Ask -> when {
                a.about != null -> a
                !Brain.asking(a.text) -> screen(null)
                theirs.containsMatchIn(w) -> screen(null)
                seen.containsMatchIn(w) || definite.containsMatchIn(w) -> a.copy(about = About.SCREEN)
                else -> a
            }
            else -> a
        }
    }

    private const val IT = "(?: (?:it|this|that|the|him|her|them|his|their|a|one|to|on|in|for|me|please|reel|reels|video|post|photo|picture|short|song|track|clip|guy|girl|page|person|account|channel|creator|profile|section|button|now|also|too|karo|kar|do|dikhao|kholo|isko|ise|chey|cheyyi))*"
    /** What people say for the few buttons that nearly every app has, and what those buttons are called. */
    private val usual = listOf(
        Regex("^(?:(?:give|put|drop|hit|leave|press|tap|click|do) (?:it |this |that |on |the |him |her |them |video |reel |post |photo |song |short |one )*(?:a |the )?(?:like|heart)|like|heart|love)$IT$") to listOf("like", "love"),
        Regex("^dislike$IT$") to listOf("dislike"),
        Regex("^(?:save|bookmark)$IT$") to listOf("save", "bookmark", "add to saved", "add to liked songs", "save to playlist"),
        Regex("^(?:(?:open|show|see|view|read|check|go to)(?: me)?(?: the| all| its)* )?comments?(?: section| kholo| dikhao| please)*$") to listOf("comment", "comments", "view comments", "comments button"),
        Regex("^follow$IT$") to listOf("follow"), Regex("^subscribe$IT$") to listOf("subscribe"),
    )
    /** One button on the page goes by that name, and the words can't mean anything else. */
    private fun customary(said: String, s: Scene): String? {
        val names = usual.firstOrNull { it.first.matches(said) }?.second ?: return null
        val all = s.nodes.filter { s.visible(it) && it.enabled && s.touchable(it).clickable }.map { it to Names.plain(s.name(it)) }
        for (n in names) {
            // "Like this video along with 1,204 other people" is that button too, "Like number is 1204. View likes" isn't.
            val hit = all.filter { (_, p) -> p == n || p.startsWith("$n this ") || p.startsWith("$n button") }.distinctBy { it.first.box }
            if (hit.size == 1) return s.name(hit[0].first)
        }
        return null
    }

    private val onward = Regex("^(?:(?:go|skip|move|show|play|open|see|watch|scroll|swipe|me|to|the|please|ok|okay|now|and|just|can|you|a|an|one|more|give|let|us|lets) )*(?:next|another|skip|agla|agli|aage|dusra|doosra|tarvata|tarwata|tarvatha)(?: (?:one|video|reel|short|clip|this|it|please|post|wala|wali|vala|dikhao|chalao|karo|na|now|ahead|to|the|next|badho|chudu|chupinchu))*$")
    private val backward = Regex("^(?:(?:go|move|show|play|open|see|watch|back|me|to|the|please|ok|okay|now|and|just|can|you|scroll|swipe) )*(?:previous|former|earlier|pichla|pichli|pichle|mundu|last|one before|before)(?: (?:one|video|reel|short|clip|this|it|please|post|wala|wali|vala|dikhao|chalao|karo|na|that|now))*$")
    /** Where a feed of short videos has to go for "next one", "another", "skip this" or "the one before". */
    fun clip(words: String): Way? { val p = Names.plain(words); return if (p.split(' ').size > 9) null else if (onward.matches(p)) Way.DOWN else if (backward.matches(p)) Way.UP else null }

    private val lead = Regex("^(?:(?:please|pls|now|then|and|so|okay|ok|just|hey|arre|can you|could you|will you|i want to|i want you to|let me|lets) )+")
    private val pressing = Regex("^(?:(?:click|tap|press|hit|select|choose|pick|open|show|see|view|go|check|play|watch|start)(?: (?:me|on|in|into|to))*) (?:(?:the|this|that|these|those|my|a|an) )*(.+)$")
    private val tail = Regex("(?: (?:button|icon|tab|option|link|section|page|menu|wala|wali|please|yaar|na|bro|bhai|karo|kholo|dikhao|dabao|now))+$")
    private val counts = Regex("^(?: ?(?:[\\d.,]+|k|m|lakh|crore|thousand|million|new|unread|selected|tab|button))*$")

    /**
     * When the words are simply what a button on the screen says, it can be pressed at once: "skip ad", "open the comments",
     * "like this video". Null when there is any doubt, and for anything that sends, deletes or costs something.
     * [sure] is false for words that may have been said to someone else.
     */
    fun direct(text: String, s: Scene, sure: Boolean = true): String? {
        val said = lead.replace(Names.plain(text), "").trim(); if (said.length < 3 || said.split(' ').size > 14) return null
        customary(said, s)?.let { return it }
        val verb = pressing.find(said)?.groupValues?.get(1)
        for (w in listOfNotNull(tail.replace(said, ""), verb?.let { tail.replace(it, "") }, tail.replace(said.replace(Regex("\\b(?:the|this|that|a|an) "), ""), "")).distinct()) {
            if (w.length < 3 || w.split(' ').size > 7 || points(w)) continue
            val hit = s.find(w) as? Found.One ?: continue
            val name = s.name(hit.node); val full = Names.plain(name)
            if (Guard.isFinal(name) || Guard.spends(name, s.app) || Scene.advert(name)) return null
            val exact = full == w; val more = full.removePrefix(w).trim()
            // One loose word can mean anything, so without "open" or "press" the button has to say just that.
            val fine = exact || full.startsWith("$w ") && (counts.matches(more) || w.split(' ').size >= 3 || verb != null && w.length >= 5)
            if (fine && hit.score >= 72 && (sure || exact && w.contains(' '))) return w
        }
        // "Open that one about the dopamine reset": when every telling word is in one single thing on the screen, that is the one.
        if (sure && verb != null) {
            val tell = said.split(' ').filter { it !in glue && it.length > 2 }
            if (tell.isNotEmpty() && (tell.size > 1 || tell[0].length > 4)) {
                val able = s.nodes.filter { s.visible(it) && it.clickable && it.enabled && s.name(it).length > 3 && !Scene.advert(s.name(it)) }
                val hits = able.filter { n -> val have = Names.plain(s.name(n)).split(' ').toSet(); tell.all { it in have } }
                val one = hits.singleOrNull()?.let { s.name(it) }
                if (one != null && !Guard.isFinal(one) && !Guard.spends(one, s.app)) return one.take(80)
            }
        }
        return null
    }

    // ---- The conversation that is open ----

    private val sending = "send sent sending bhej bhejo bhejdo bhejna".split(' ').toSet()
    private val sendingWhat = "it this that the a message msg text now ok okay yes yeah haan ha please pls just do de dena kar karo go ahead and then to her him them usko isko unko ab button on press tap click hit bro yaar na already typed what i wrote".split(' ').toSet()
    /** "Send", "ok send the message", "bhej do": what is written already is to go out. */
    fun sends(text: String): Boolean { val w = Names.plain(text).split(' '); return w.size <= 9 && w.any { it in sending } && w.all { it in sending || it in sendingWhat } && !Regex("\\b(?:a message|send (?:her|him|them)$|send a)\\b").containsMatchIn(w.joinToString(" ")) }

    private val who = "(?:her|him|them|this person|this guy|this girl|usko|isko|unko|inko)"
    private val tells = listOf(
        // "Tell her to call me" and "ask him where he is" have to be put in other words first, so they are left to someone who can.
        Regex("(?i)^(?:text|message|msg|send|write|reply|tell)(?: back)?(?: to)? $who(?: back)?(?: a (?:message|text))?(?: that| saying| to say| ki|,|:)? (?!to\\b)(.+)$"),
        Regex("(?i)^(?:send|say|text|write|type|message) (.+?) to $who$"),
        Regex("(?i)^$who (?:ko )?(?:bolo|bol do|bol de|likho|likh do|message karo|msg karo|text karo|bhejo|bhej do|batao|bata do)(?: ki| that)? (.+)$"),
        Regex("(?i)^(?:type|write|likho|say) (.+?),? (?:and|aur|then)(?: then)? (?:send|bhej|bhejo|bhej do)(?: it)?$"),
        Regex("(?i)^(?:send|write|text)(?: $who)? (?:a )?(?:message|msg|text)(?: to $who)?(?: that| saying| to say| ki|:) (.+)$"),
    )
    private val nothing = setOf("a message", "message", "a text", "text", "a msg", "msg", "something", "one message", "another message", "a message please")

    /** What is to be said to the person whose conversation is open: "tell her I'm late" is "I'm late". Empty when that is still missing, null when it is about something else. */
    fun toChat(text: String): String? {
        val t = Regex("(?i)^(?:(?:please|pls|now|then|and|so|okay|ok|just|hey|arre|can you|could you|will you|yes|no) )+").replace(text.trim().trimEnd('.', '!'), "")
        if (Regex("(?i)^(?:send|write|text|type)(?: $who)? (?:a |another )?(?:message|msg|text)(?: to $who)?$").matches(t)) return if (Regex("(?i)\\b$who\\b").containsMatchIn(t)) "" else null
        for (r in tells) r.find(t)?.groupValues?.get(1)?.trim()?.let { m -> val p = Names.plain(m); return if (p in nothing) "" else if (points(m) || p in setOf("it", "this", "that", "this message", "the message")) null else m }
        return null
    }

    private val wording = Regex("(?i)\\b(?:introduce|yourself|explain|politely|nicely|in (?:hindi|telugu|english|tamil|kannada|malayalam|marathi|bengali|urdu)|something (?:nice|funny|sweet|romantic|cute|good)|an? (?:joke|poem|wish|greeting|birthday|apology|nice|funny|sweet|cute|romantic|short|long)|invite|apologi[sz]e|congratulate|reminder|the one who is typing)\\b")
    private val asked = Regex("(?i)^(?:(?:please|pls|now|then|and|so|okay|ok|just|hey|arre|can you|could you|will you|yes|no) )*(?:(?:ask|remind|invite|thank|congratulate|wish|warn|convince|greet|introduce (?:yourself|me) to|apologi[sz]e to|say (?:sorry|thanks|thank you|bye|happy .+) to) $who\\b|(?:tell|text|message|send|write|reply)(?: to)? $who (?:to|about|if|whether|not to|(?:why|what|when|where|how)(?! (?:are|is|am|do|does|did|will|can|could|have|has|were|was|about|s|re)\\b))\\b)")
    /** "Ask her where she is", "introduce yourself to him": the words describe a message, and somebody has to write it first. */
    fun toPhrase(text: String): Boolean = asked.containsMatchIn(text.trim()) || toChat(text)?.let { it.isNotEmpty() && (wording.containsMatchIn(it) || Emoji.named(it) && Emoji.of(it) == null) } == true

    private val wiping = "clear delete remove erase empty wipe hatao hata mita mitao nikalo backspace".split(' ').toSet()
    private val wipingWhat = "all of it the text message msg whatever what i is was this that box field everything draft started start whole thing please pls now ok no okay yaar bro na and typed written wrote typing you have we just can could from in out karo kar do de sab kuch entire words word sentence line up me for star".split(' ').toSet()
    /** "Delete all of it", "remove whatever is typed": the box someone is writing in is to be empty again. */
    fun wipes(text: String): Boolean { val w = Names.plain(text).split(' '); return w.size <= 10 && w.any { it in wiping } && w.all { it in wiping || it in wipingWhat } }

    private val shut = "close closed closing exit quit dismiss leave cancel hatao hata band bandh".split(' ').toSet()
    private val shutWhat = "it this that these them those the a an video page window popup pop up menu dialog box screen player panel sheet comments comment ad now please plz yaar bro bhai na ji ok okay arre and just karo kar kardo do de isko ise ko tab card message notice reel story photo picture image out of".split(' ').toSet()
    /** "Close", "close this video", "isko band karo". Closing an app is something else. */
    fun closes(text: String): Boolean { val w = Names.plain(text).split(' '); return w.size <= 7 && w.any { it in shut } && w.all { it in shut || it in shutWhat } }
    private val cross = Regex("(?i)^(?:close|dismiss|exit|collapse|x|\u2715|\u00d7)(?: (?:button|panel|sheet|comments?|player|mini ?player|dialog|popup|window|video|ad|full ?screen|preview|search|menu))?$")
    /** The one thing on the screen that closes something, if there is exactly one. */
    fun closer(s: Scene): String? = s.nodes.filter { s.visible(it) && it.enabled && s.touchable(it).clickable && cross.matches(s.name(it).trim()) }.map { s.name(it).trim() }.distinct().singleOrNull()

    /** Words that say how to point and not at what: "the one about", "that video called". */
    private val glue = "the a an one ones video videos thing item that this those these which is are was with about called named says saying where of on in at to for from by and or it its open play click tap press select choose show me see watch start go view check please pls yaar bro bhai na ji ok okay arre wala wali vala kholo chalao dikhao karo do now can you i want song songs reel short post result link button first page".split(' ').toSet()

    /** Whether something that didn't work by itself is worth a proper look at the screen. */
    private val picks = Regex("^(?:(?:please|now|then|can you|could you|will you|ok|okay|just|i want you to|i want to|lets) )*(?:play|open|click|tap|press|select|choose|pick|watch|start|show|see|view|go|put|give|want)(?: (?:me|on|in|into|to|with))* (?:the |that )?((?:first|second|third|fourth|fifth|sixth|seventh|eighth|last|\\d{1,2} ?(?:st|nd|rd|th)) (?:one|video|result|search result|website|web site|site|web page|webpage|song|track|link|item|post|reel|photo|picture|product|option|movie|film|show|episode|article|story|restaurant|hotel|dish|playlist|album|channel|answer|row|thing|app|place)s?)(?: (?:please|now|on|in|from|of|the|this|list|page|screen|top|results|results page|here|there|for me|yaar|bro))*$")
    /** "Play the second one": which of the things on the page that is, in the words [Scene.find] counts by. */
    fun nth(words: String): String? = picks.find(Names.plain(words))?.groupValues?.get(1)?.replace(Regex("(\\d) (st|nd|rd|th)"), "$1$2")

    /** What is only on a video's own controls, and those hide themselves after a moment. */
    private val dials = Regex("(?i)\\b(?:captions?|subtitles?|cc|playback speed|speed|quality|\\d{3,4} ?p|hd|4k|cast|autoplay|auto play|loop|settings|gear|chapters?|audio track|sleep timer|stable volume|\\d(?:\\.\\d+)? ?x|faster|slower)\\b")
    fun dials(words: String) = dials.containsMatchIn(words)

    /** The shop or service behind an app, when its search has an address of its own. */
    fun site(id: String?): Site? = id?.let { shops[it] }

    fun deserves(a: Act): Boolean = a is Act.Press && (a.key == Key.WIDE || a.key == Key.NARROW) || a is Act.Tap || a is Act.Type || a is Act.Drag || a is Act.Seek || a is Act.Point || a is Act.Media || a is Act.Play || a is Act.Open || a is Act.Search

    private val DO = "tap|click|press|open|play|pause|stop|start|like|dislike|share|save|download|subscribe|unsubscribe|follow|unfollow|reply|comment|write|type|enter|send|scroll|swipe|zoom|select|choose|pick|close|skip|show|hide|go|turn|make|put|add|remove|sort|filter|search|find|change|set|switch|move|copy|cut|paste|edit|read|expand|collapse|refresh|reload|mute|unmute|forward|rewind|replay|watch|view|check|clear|cancel|accept|allow|confirm|submit|login|exit|leave|join|answer|hang|record|take|book|order|buy|kholo|chalao|dikhao|bajao|karo|dabao|likho"
    private val order = Regex("^(?:please |now |then |and |so |okay |ok |just |yeah |yes |yep |yup |ya |haan |ha |alright |right |well |hey |no |um |uh |go ahead |go on |can you |could you |will you |would you |i want you to |you |let us |lets |let s )*(?:$DO)\\b")
    /** Something to be done with what is on the screen, going by the words alone. With an app open there is nobody else it could be for. */
    private val playful = Regex("\\b(?:play|playing|plays|played|game|games|match|move|moves|moving|turn|chess|pieces?|pawns?|knight|horse|bishop|rook|queen|king|checkmate|castle|board|win|beat|khel|khelo|khelna|aadu|aadandi|aata|solve|coins?)\\b|\\b[a-h] ?[1-8]\\b")
    private val listens = Regex("\\b(?:songs?|music|videos?|reels?|trailer|movie|film|episode|playlist|podcast|gaana|gana|paata|previous|pause|store|spotify|youtube|to (?:the )?(?:cart|bag|trash|folder|playlist))\\b")
    private val single = Regex("\\b(?:one|a|any|next|my|the|this) (?:\\w+ )?(?:move|piece|pawn|knight|horse|bishop|rook|queen|king|chess|coin)\\b|\\b(?:move|take|capture|castle)\\b|\\b[a-h] ?[1-8]\\b")
    private val whole = Regex("\\b(?:game|yourself|by yourself|for me|on your own|automatically|complete|completely|full|win|beat|match|until|playing|all)\\b")
    /** Words that could be about a game board, if there is one to be seen. Only a look at the screen can tell, and that is quick. */
    fun plays(words: String): Boolean = Names.plain(words).let { p -> p.split(' ').size <= 16 && playful.containsMatchIn(p) && !listens.containsMatchIn(p) }
    /** Whether just one move is meant, such as "move any of the pieces" or "knight to f3", and not the rest of the game. */
    fun oneMove(words: String): Boolean = Names.plain(words).let { p -> single.containsMatchIn(p) && !whole.containsMatchIn(p) }

    enum class When { /** In place of what she is doing. */ NOW, /** At the same time, because it needs neither her hands nor the screen. */ BESIDE, /** As soon as she is through. */ AFTER }
    private val rather = Regex("\\b(?:instead|leave (?:it|that|this)|forget (?:it|that|this|about)|never mind|rather|not that|cancel (?:it|that|this)|stop (?:it|that|this)|no no|nahi|nahin|vaddu|voddu|first|right now|immediately)\\b")
    private val then = Regex("^(?:(?:and|ok|okay|so|please|now) )*(?:then|after that|after this|afterwards|next|later|once (?:you re|youre|its|it s|that s|thats) done|when (?:you re|youre|its|it s|that s|thats) done|uske baad|iske baad|taruvata|tarvata)\\b ?")
    fun beside(a: Act) = a is Act.Torch || a is Act.Brightness || a is Act.Volume || a is Act.Mute || a is Act.Ringer || a is Act.Quiet || a is Act.Timer || a is Act.TimerControl || a is Act.Stopwatch || a is Act.Alarm || a is Act.Remind || a is Act.Note || a is Act.Answer || a is Act.Convert || a is Act.Chance || a is Act.ScreenTimeout || a is Act.Tell && a.fact != Fact.DEEDS
    /** While she asks "Which one?", this can't be the answer: it names something else to do. [app] is where the question comes from. */
    fun elsewhere(said: Reading, app: String?): Boolean = said.gap == null && said.acts.any { when (it) {
        is Act.Open -> it.id != app
        is Act.Job -> it.among.isNotEmpty() || it.roam || it.id != null && it.id != app
        is Act.Search -> web.containsMatchIn(Names.plain(said.text))
        // These can be about the page with the question on it.
        is Act.Ask, is Act.Tap, is Act.Seek, is Act.Type, is Act.Scroll, is Act.Zoom, is Act.Drag, is Act.Point, is Act.Numbers, is Act.Press, is Act.ReadScreen, is Act.Touch, is Act.Media, is Act.Self, is Act.Wait, is Act.Tell, is Act.Copy -> false
        else -> !beside(it)
    } }
    private val web = Regex("\\b(?:on|in) (?:google|youtube|the web|chrome)\\b")
    private val tunes = Regex("\\b(?:music|songs?|gaan[ae]|gana|pata|paata|track|playlist|spotify|podcast|audio|sound)\\b")
    /** "Play", "pause" and "next" with an app open are about that app, unless something to listen to is named. */
    fun tune(words: String) = tunes.containsMatchIn(Names.plain(words))
    /** The same wish again in other words: whoever says it twice wasn't understood the first time. */
    private fun alike(a: String, b: String): Boolean {
        fun telling(s: String): Set<String> = s.split(' ').filter { it.length > 2 && it !in glue }.toSet()
        val x = telling(a); val y = telling(b); if (x.isEmpty() || y.isEmpty()) return a == b
        return x.intersect(y).size * 5 >= minOf(x.size, y.size) * 3
    }
    /** She is at [now], and [said] comes in. Work isn't dropped for something that can wait, and nobody has to wait for something small. */
    fun turn(now: String, acts: List<Act>, said: Reading): When {
        val p = Names.plain(said.text); val n = Names.plain(now)
        if (said.acts.isNotEmpty() && said.acts.all { beside(it) || it is Act.Media && tune(said.text) }) return When.BESIDE
        // "Open Maps now" waits for nothing, and neither does anybody who says so.
        if (atOnce(said.text)) return When.NOW
        // A single word like "play" or "start" is the next button of what she is at.
        if (said.acts.singleOrNull() is Act.Media) return When.NOW
        // A game, a page that moves by itself and a look-out have no end to wait for.
        if (acts.any { it is Act.Scroll && it.steady || it is Act.Game || it is Act.Watch }) return When.NOW
        if (then.containsMatchIn(p)) return When.AFTER
        if (rather.containsMatchIn(p) || alike(n, p)) return When.NOW
        val loose = acts.all { it is Act.Ask || it is Act.Job }
        // Nobody was sure what the first one meant, or this is no order either: then it is another try at the same thing.
        if (loose && !orders(now) && !errand(now) || said.acts.singleOrNull() is Act.Ask && !orders(said.text) && !errand(said.text) && !Brain.asking(said.text)) return When.NOW
        return When.AFTER
    }
    private val once = Regex("\\b(?:now|right away|straight away|immediately|at once|asap|abhi|turant|ippude|ippudu|ventane|eegale|eega|ippo|ippove|udane)\\b"); private val asks = Regex("^(?:what|whats|who|whos|how|when|where|which|why|is|are|am|do|does|now)\\b|\\bnow playing\\b")
    /** Somebody wants it at once, and everything else can go. "What time is it now" only asks, and "now add a hat" is about what she is at. */
    fun atOnce(text: String): Boolean = Names.plain(text).let { once.containsMatchIn(it) && !asks.containsMatchIn(it) }

    /** Without the "after that" in front, once it is its turn. */
    fun later(said: String): String = said.trim().split(' ').let { w -> val cut = then.find(Names.plain(said))?.value?.trim()?.split(' ')?.size ?: 0; if (cut in 1 until w.size) w.drop(cut).joinToString(" ") else said }

    private val errands = Regex("\\b(?:book|booking|order|buy|purchase|reserve|get me|find me|shop|compare|apply|fill|upload|plan|schedule|register|recharge|send|write|post|play the|mangwa|mangao|book karo|order karo)\\b")
    /** Something with many steps, such as booking a ticket. What is said while it goes on usually belongs to it. */
    fun errand(text: String): Boolean = Names.plain(text).let { p -> val n = p.split(' ').size; n >= 9 || n >= 3 && errands.containsMatchIn(p) }
    /** Whether [more], said in the middle of [errand], adds to it. A second errand of another kind is a new request. */
    fun adds(errand: String, more: String): Boolean {
        if (!errand(errand)) return false
        val new = errands.findAll(Names.plain(more)).map { it.value }.toSet()
        return !errand(more) || new.isEmpty() || new.any { it in Names.plain(errand) }
    }

    fun orders(text: String): Boolean = Names.plain(text).let { p -> p.split(' ').size <= 16 && order.containsMatchIn(p) }
}
