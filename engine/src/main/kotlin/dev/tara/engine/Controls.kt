package dev.tara.engine

/**
 * Reads phone controls in any word order, because "torch band karo", "turn off the torch" and
 * "torch off please" are the same request. Every word must be used up or be harmless.
 */
internal object Controls {
    private fun words(s: String) = s.trim().split('|', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { it.split(' ') }.sortedByDescending { it.size }
    private fun set(s: String) = words(s).map { it.single() }.toSet()

    val ON = set("on|enable|enabled|activate|jalao|jala|jalado|jalana|chalu|chaalu|chaloo|shuru|kholo|khol|khul|connect|engage|start")
    val OFF = set("off|disable|disabled|deactivate|band|bandh|bund|bujhao|bujha|bujhado|disconnect|kill|stop|hatao|remove")
    private val on = ON.map { listOf(it) }
    private val off = OFF.map { listOf(it) }
    private val flip = words("toggle|flip")
    private val verbs = words("turn|switch|put|set|make|change|adjust|get|keep|take|bring|move|give|rakho|rakh|lagao|laga|its|is|way|crank|dial|mode|status|level|percentage")

    private val torch = words("torch|flashlight|torchlight|flash|torch light|phone light|flash light")
    private val light = words("light|lights|batti|lamp")

    private val volume = words("volume|sound|sounds|awaaz|awaz|audio|sound level|volume level")
    private val louder = words("louder|loud|unchi|oonchi|speak up")
    private val quieter = words("quieter|softer|quiet|dheere|dheemi")
    private val tooLoud = words("too loud|so loud|very loud|bahut tez|too noisy|deafening")
    private val tooQuiet = words("too quiet|too low|too soft|cant hear|cannot hear|very low|bahut kam|bahut dheere")
    private val tooBright = words("too bright|so bright|very bright|blinding|hurting my eyes|bahut bright")
    private val tooDark = words("too dark|too dim|very dark|very dim|cant see|cannot see|bahut dark")
    private val mute = words("mute|muted|silence")
    private val unmute = words("unmute|unmuted")
    private val tune = words("music|song|songs|media|video|gaana|gaane|track|playback|youtube|it")
    private val streams = listOf(
        words("ring|ringer|ringtone|ringing|call ringtone") to Sound.RING, words("alarm|alarms") to Sound.ALARM,
        words("notification|notifications") to Sound.NOTIFICATION, words("in call|call|calls|earpiece") to Sound.CALL
    )
    private val up = words("up|increase|raise|boost|higher|high|badhao|badha|badhado|badhana|zyada|jyada|tez|more|amplify|uncha")
    private val down = words("down|decrease|reduce|lower|low|less|kam|ghatao|ghata|ghatado|dheema|halka|drop|cut")
    private val most = words("max|maximum|full|highest|loudest|brightest|fullest|poora|completely|all the way up|top")
    private val least = words("min|minimum|lowest|least|dimmest|quietest|all the way down")
    private val half = words("half|halfway|aadha|aadhi|middle|medium|50 50")
    private val little = words("little|bit|slightly|thoda|thodi|thoda sa|tad|touch")
    private val lots = words("lot|lots|much|bahut|kaafi|way")
    private val percent = words("percent|percentage|pct|points")

    private val brightness = words("brightness|screen brightness|display brightness|roshni|chamak|backlight")
    private val brighter = words("brighter|brighten|bright")
    private val dimmer = words("dimmer|dim|darker|darken|dull")
    private val auto = words("auto|automatic|automatically|adaptive")
    private val screen = words("screen|display")

    private val dnd = words("do not disturb|dnd|dont disturb|not disturb|no disturb|no disturbance|disturb mat|d n d")
    private val silent = words("silent|silence|silent mode|quiet mode")
    private val vibrate = words("vibrate|vibration|vibrating|vibrate only|vibration mode")
    private val ringing = words("ring mode|normal mode|general mode|sound mode|loud mode|ringer mode|unsilent|ring|normal|general|ringer")

    // Whatever is playing. "Okay stop playing the video" and "video band karo yaar" are the same request.
    private val pausing = words("stop playing|pause|paused|stop|stopped|stopping|halt|freeze|rok|roko|rokna|ruk|ruko|ruka|bandh|band|bund|off|kill|shut up|shut")
    private val resuming = words("start playing|keep playing|continue playing|resume|unpause|unpaused|continue|play|start|chalu|chaalu|chalao|chala|bajao|baja|shuru|on")
    private val following = words("next|skip|agla|agli|agle|change|badlo|badal|forward")
    private val former = words("previous|prev|last|pichla|pichli|pichle|earlier")
    private val piece = words("youtube video|video song|video|videos|music|song|songs|movie|film|clip|track|audio|playback|player|podcast|episode|serial|gaana|gaane|gana|gaanaa|media|sound|sounds")
    /** These could be anything, so they only count next to a word that is about playing. */
    private val loosely = words("playing|thing|it|this|that")
    private val padding = words("again|whats|what|s|is|whatever|currently|running|going|from|one|ones|move|jump|go|turn|switch|put|give|get|want|wanna|show|back")

    private fun media(t: List<Token>): Pair<List<Act>, Int>? {
        if (t.size > 11) return null
        val b = Bag(t); val stop = b.any(pausing); val next = !stop && b.any(following); val former = !stop && !next && b.any(former); val go = !stop && !next && !former && b.any(resuming)
        if (!stop && !next && !former && !go) return null
        val about = t.any { it.low in setOf("pause", "paused", "resume", "unpause", "play", "playing") }
        val named = b.any(piece) || b.any(loosely) && about; b.clear(piece); b.clear(loosely); b.clear(resuming); b.clear(padding); if (stop) b.clear(pausing)
        // One word alone keeps its own meaning, and "stop it" is for her when she is at work.
        if (!named || !b.clean() || t.count { it.low !in Words.soft } < 2 && t.none { it.low in setOf("video", "music", "song", "gaana") }) return null
        if (stop && t.none { it.low !in Words.soft && it.low !in setOf("stop", "halt", "it", "that", "this") }) return null
        return listOf(Act.Media(if (stop) MediaOp.PAUSE else if (next) MediaOp.NEXT else if (former) MediaOp.PREVIOUS else MediaOp.PLAY)) to b.score(820)
    }

    // The app that was open before: "open the same app again", "go back to that app", "phir se wahi app kholo".
    private val opens = words("open|reopen|start|launch|kholo|khol|kholna|switch|return|go|take|bring|get|show")
    private val same = words("same|last|previous|earlier|pichla|pichli|wahi|vahi|recent|before|closed|just")
    private val again = words("again|back|wapas|phir|fir|phirse|dobara|dubara|once more")
    private val appWord = words("app|apps|application|one|it|that|this")

    private fun lastApp(t: List<Token>): Pair<List<Act>, Int>? {
        if (t.size > 11 || t.isEmpty()) return null
        val b = Bag(t); val re = t.any { it.low == "reopen" }; if (!b.any(opens)) return null
        val said = b.any(same); val more = b.any(again); val app = t.any { it.low in setOf("app", "application") }; val thing = b.any(appWord)
        b.clear(appWord); b.clear(same); b.clear(again); b.clear(opens); b.clear(padding)
        if (!thing || !b.clean() || !(re || said && app || more && (app || t.any { it.low in setOf("open", "kholo", "khol", "start", "launch") }))) return null
        return listOf(Act.Press(Key.LAST_APP)) to b.score(860)
    }

    private class Bag(val t: List<Token>) {
        val used = BooleanArray(t.size)
        var hits = 0
        var spot = -1

        fun any(list: List<List<String>>): Boolean {
            for (p in list) for (i in 0..t.size - p.size) {
                if (p.indices.all { !used[i + it] && t[i + it].low == p[it] }) {
                    for (k in p.indices) used[i + k] = true
                    hits += p.size
                    spot = i
                    return true
                }
            }
            return false
        }
        fun clear(list: List<List<String>>) { while (any(list)) hits-- }
        fun number(): Pair<Double, Int>? {
            for (i in t.indices) if (!used[i]) {
                val h = Numbers.read(t, i) ?: continue
                if ((i until h.end).any { used[it] }) continue
                if (h.end < t.size && Times.unit(t[h.end].low) != null && t[h.end].low !in setOf("m", "s", "h")) return null
                for (k in i until h.end) used[k] = true
                hits++
                return h.value to i
            }
            return null
        }
        fun clean() = t.indices.all { used[it] || t[it].low in Words.soft }
        fun score(base: Int) = base + hits * 30 - t.indices.count { !used[it] } * 4
    }

    fun read(t: List<Token>): Pair<List<Act>, Int>? {
        if (t.size > 14) return null
        return listOfNotNull(torch(t), radios(t), brightness(t), quiet(t), volume(t), ringer(t), media(t), lastApp(t)).maxByOrNull { it.second }
    }

    private fun switch(b: Bag): Switch? {
        val on = b.any(on)
        val off = b.any(off)
        val flip = b.any(flip)
        return when { on && off -> null; on -> Switch.ON; off -> Switch.OFF; else -> Switch.TOGGLE.also { if (flip) b.hits++ } }
    }

    private fun torch(t: List<Token>): Pair<List<Act>, Int>? {
        val b = Bag(t)
        var base = 900
        if (!b.any(torch)) { if (!b.any(light)) return null; base = 760 }
        b.any(torch); b.any(light)
        val to = switch(b) ?: return null
        if (base == 760 && to == Switch.TOGGLE) return null
        b.clear(verbs)
        return if (b.clean()) listOf(Act.Torch(to)) to b.score(base) else null
    }

    private fun radios(t: List<Token>): Pair<List<Act>, Int>? {
        val b = Bag(t)
        // "light mode" is dark theme off
        if (b.any(words("light mode|light theme|day mode|white theme"))) {
            val to = switch(b) ?: return null
            b.clear(verbs)
            return if (b.clean()) listOf(Act.Toggle(Radio.DARK_MODE, if (to == Switch.OFF) Switch.ON else Switch.OFF)) to b.score(900) else null
        }
        val found = ArrayList<Radio>()
        var i = 0
        while (i < t.size) {
            val h = Reader.radio(t, i)
            // "dark" alone and "flight" alone only count next to a switch word
            if (h != null) { found += h.value; for (k in i until h.end) b.used[k] = true; b.hits += h.end - i; i = h.end } else i++
        }
        if (found.isEmpty()) return null
        val loose = t.any { it.low in setOf("dark", "flight", "data", "location", "rotation") } && t.size == 1
        val asked = t.first().low in setOf("is", "are", "kya") || t.any { it.low == "?" }
        val to = switch(b) ?: return null
        b.clear(verbs)
        if (!b.clean()) return null
        if (asked) return listOf(Act.Tell(Fact.RADIO, found.first())) to b.score(900)
        if (to == Switch.TOGGLE && b.t.none { it.low == "toggle" || it.low == "flip" }) {
            if (loose) return null
            // Naming a theme is a wish for it. Naming a radio only shows it.
            if (found.size == 1 && found[0] in setOf(Radio.DARK_MODE, Radio.AIRPLANE, Radio.BATTERY_SAVER, Radio.AUTO_ROTATE, Radio.NIGHT_LIGHT)) return listOf(Act.Toggle(found[0], Switch.TOGGLE)) to b.score(880)
            return if (found.size == 1) listOf(Act.Tell(Fact.RADIO, found[0])) to b.score(840) else null
        }
        return found.distinct().map { Act.Toggle(it, to) } to b.score(900)
    }

    private fun scaled(n: Double, percent: Boolean) = when {
        percent || n >= 10 || n == 0.0 -> Math.round(n).toInt()
        n == Math.floor(n) -> n.toInt() * 10
        n in 0.0..1.0 -> Math.round(n * 100).toInt()
        else -> Math.round(n * 10).toInt()
    }.coerceIn(0, 100)

    /** Reads "to 40", "by 10", "up a little", "full" and so on. Null when the words disagree. */
    private fun level(b: Bag, floor: Int): Level? {
        val u = b.any(up)
        val d = b.any(down)
        if (u && d) return null
        val max = b.any(most)
        val min = b.any(least)
        val mid = b.any(half)
        val small = b.any(little)
        val large = b.any(lots)
        val n = b.number()
        val pct = b.any(percent)
        val before = n?.second?.let { b.t.getOrNull(it - 1)?.low }
        val by = b.any(words("by"))
        val reach = b.any(words("to|at|tak")) || before == "to"
        return when {
            n != null -> {
                val v = scaled(n.first, pct)
                if ((u || d) && !reach) Level(if (d) -scaledStep(n.first, pct) else scaledStep(n.first, pct), relative = true)
                else if (by && !u && !d) Level(scaledStep(n.first, pct), relative = true)
                else Level(v)
            }
            max -> Level(100)
            min -> Level(floor)
            mid -> Level(50)
            u || d -> { val step = if (small) 7 else if (large) 30 else 15; Level(if (d) -step else step, relative = true) }
            else -> null
        }
    }

    private fun scaledStep(n: Double, percent: Boolean) = if (percent || n > 5) Math.round(n).toInt().coerceIn(1, 100) else (n * 7).toInt().coerceIn(1, 100)

    private fun volume(t: List<Token>): Pair<List<Act>, Int>? {
        val b = Bag(t)
        if (b.any(tooLoud)) { b.any(volume); b.clear(tune); b.clear(verbs); return if (b.clean()) listOf(Act.Volume(Level(-25, true))) to b.score(880) else null }
        val hush = Bag(t)
        if (hush.any(tooQuiet)) { val named = hush.any(volume); hush.clear(tune); hush.clear(verbs); if (hush.clean() && (named || t.none { it.low == "low" })) return listOf(Act.Volume(Level(25, true))) to hush.score(880) }
        val un = b.any(unmute)
        val mu = !un && b.any(mute)
        val named = b.any(volume)
        val sound = streams.firstOrNull { b.any(it.first) }?.second
        val lou = b.any(louder)
        val qui = b.any(quieter)
        val music = b.any(tune)
        b.clear(tune)
        if (un || mu) {
            // "silence my phone" is about ringing, not media
            val quiet = mu && sound == null && !named && !music
            if (quiet && t.any { it.low == "silence" }) return null
            if (quiet && t.any { it.low in setOf("phone", "mobile", "device") }) { b.any(on); b.clear(verbs); return if (b.clean()) listOf(Act.Ringer(RingMode.SILENT)) to b.score(900) else null }
            b.any(off); b.any(on); b.clear(verbs)
            return if (b.clean()) listOf(Act.Mute(if (un) Switch.OFF else Switch.ON, sound ?: Sound.MEDIA)) to b.score(900) else null
        }
        if (!named && !lou && !qui && !music && sound == null) return null
        if (lou || qui) {
            val small = b.any(little); val large = b.any(lots)
            b.any(on); b.clear(verbs)
            val n = b.number(); b.any(percent); b.any(words("by"))
            val step = n?.let { scaledStep(it.first, true) } ?: if (small) 7 else if (large) 30 else 15
            return if (b.clean() && !(lou && qui)) listOf(Act.Volume(Level(if (qui) -step else step, true), sound ?: Sound.MEDIA)) to b.score(880) else null
        }
        val mark = b.hits
        val lev = level(b, 7)
        if (lev == null) {
            if (!named) return null
            val isOn = b.any(on); val isOff = b.any(off)
            b.clear(verbs)
            if (!b.clean() || isOn && isOff) return null
            if (isOff) return listOf(Act.Mute(Switch.ON, sound ?: Sound.MEDIA)) to b.score(870)
            if (isOn) return listOf(Act.Mute(Switch.OFF, sound ?: Sound.MEDIA)) to b.score(870)
            return if (b.hits == mark) listOf(Act.Tell(Fact.VOLUME)) to b.score(820) else null
        }
        // "turn the music up" is about volume. "music 5" is not.
        if (!named && (!lev.relative || (sound == null && t.none { it.low in setOf("turn", "crank", "music", "song", "video", "gaana", "media", "youtube") }))) return null
        b.any(on); b.clear(verbs)
        return if (b.clean()) listOf(Act.Volume(lev, sound ?: Sound.MEDIA)) to b.score(900) else null
    }

    private fun brightness(t: List<Token>): Pair<List<Act>, Int>? {
        val b = Bag(t)
        if (b.any(tooBright)) { b.any(screen); b.any(brightness); b.clear(verbs); return if (b.clean()) listOf(Act.Brightness(Level(-25, true))) to b.score(880) else null }
        if (b.any(tooDark)) { b.any(screen); b.any(brightness); b.clear(verbs); return if (b.clean() && (t.any { it.low in setOf("screen", "display", "dark", "dim") })) listOf(Act.Brightness(Level(25, true))) to b.score(880) else null }
        val named = b.any(brightness)
        val scr = b.any(screen)
        val br = b.any(brighter)
        val di = b.any(dimmer)
        if (named && b.any(auto)) {
            val to = switch(b) ?: return null
            b.clear(verbs)
            return if (b.clean()) listOf(Act.Brightness(auto = to != Switch.OFF)) to b.score(900) else null
        }
        if (br || di) {
            if (br && di) return null
            val small = b.any(little); val large = b.any(lots); b.any(up); b.any(down)
            val n = b.number(); b.any(percent); b.any(words("by"))
            b.clear(verbs)
            if (!b.clean() || (!named && !scr && t.size == 1 && t[0].low !in setOf("brighter", "dimmer", "darker"))) return null
            val step = n?.let { scaledStep(it.first, true) } ?: if (small) 10 else if (large) 35 else 20
            return listOf(Act.Brightness(Level(if (di) -step else step, true))) to b.score(890)
        }
        if (!named) return null
        val lev = level(b, 1)
        b.any(on); b.clear(verbs)
        if (!b.clean()) return null
        return listOf(Act.Brightness(lev ?: Level(0, true))) to b.score(if (lev == null) 820 else 900)
    }

    private fun quiet(t: List<Token>): Pair<List<Act>, Int>? {
        val b = Bag(t)
        if (!b.any(dnd)) return null
        val to = switch(b) ?: return null
        b.clear(verbs)
        // Saying "do not disturb" is a wish for quiet, not a question about it.
        val wish = if (to == Switch.TOGGLE && t.none { it.low == "toggle" || it.low == "flip" }) Switch.ON else to
        return if (b.clean()) listOf(Act.Quiet(wish)) to b.score(910) else null
    }

    private fun ringer(t: List<Token>): Pair<List<Act>, Int>? {
        val b = Bag(t)
        val mode = when {
            b.any(vibrate) -> RingMode.VIBRATE
            b.any(silent) -> RingMode.SILENT
            b.any(ringing) -> RingMode.NORMAL
            else -> return null
        }
        val bare = t.size == 1
        val to = switch(b) ?: return null
        b.any(words("mode")); b.any(volume); b.any(words("only")); b.any(words("ringer|ring|ringtone"))
        b.clear(verbs)
        if (!b.clean()) return null
        if (mode == RingMode.NORMAL && bare && t[0].low != "unsilent") return null
        return listOf(Act.Ringer(if (to == Switch.OFF) RingMode.NORMAL else mode)) to b.score(if (mode == RingMode.NORMAL) 860 else 890)
    }
}
