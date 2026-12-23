package dev.tara.engine

/** Corrects slips in command words only. Names, places and anything else the person typed are left alone. */
internal object Typos {
    private val known = """
        torch flashlight volume brightness bluetooth timer alarm reminder remind navigate directions screenshot calendar youtube whatsapp message settings airplane hotspot
        location vibrate silent minutes minute hours hour seconds second tomorrow morning evening tonight weather translate notifications notification battery storage camera
        selfie music video search spotify stopwatch schedule meeting routine unmute increase decrease disturb clipboard contacts password scroll
        monday tuesday wednesday thursday friday saturday sunday battery percent kitna jalao badhao lagao dikhao chalao
    """.trim().split(Regex("\\s+")).toSet()

    /** Real words that sit one letter from a command word. */
    private val real = setOf(
        "time", "tiger", "hours", "house", "ours", "four", "alarms", "touch", "porch", "message", "massage", "passage", "minute", "second", "video", "radio", "music", "mosaic",
        "settling", "setting", "location", "vacation", "volumes", "timers", "timed", "dimer", "search", "starch", "church", "march", "camera", "cameras", "remind", "remained",
        "scroll", "stroll", "videos", "photos", "whether", "leather", "feather", "weather", "translated", "minutes", "meeting", "meetings", "routine", "routines", "silence",
        "make", "made", "mate", "like", "look", "fine", "kind", "mind", "test", "sent", "hall", "ball", "fall", "tall", "wall", "cell", "calm", "came", "plan", "pray", "clay", "stay", "tune", "burn",
        "born", "torn", "shop", "step", "slow", "shoe", "snow", "shot", "nose", "vote", "time", "tame", "tale", "fake", "bake", "lake", "wake", "cute", "must", "upon", "oven", "user", "used", "best", "rest", "cake", "sake",
        "date", "move", "love", "live", "more", "some", "same", "here", "there", "where", "were", "that", "this", "than", "then", "them", "they", "what", "when", "with", "will", "want", "just", "does", "done", "gone",
        "stat", "star", "stars", "story", "store", "short", "sport", "smart", "chart", "least", "beast", "read", "road", "real", "reminders", "directions", "direction", "battery", "batteries", "storage", "torches", "increased", "decreased"
    )

    /** Short verbs are only repaired where a request can begin, because so many real words sit next to them. */
    private val openers = setOf("turn", "open", "play", "call", "text", "mute", "lock", "find", "stop", "show", "send", "take", "next", "note", "pause", "search", "start", "launch", "timer", "alarm", "torch", "remind", "navigate")
    private val slips = mapOf("onn" to "on", "oon" to "on", "offf" to "off", "oof" to "off", "trn" to "turn", "opn" to "open", "ply" to "play", "cal" to "call", "brite" to "bright", "torh" to "torch", "wfi" to "wifi", "wify" to "wifi", "wfii" to "wifi", "wiif" to "wifi", "dn" to "dnd", "vol" to "volume", "bt" to "bluetooth", "yt" to "youtube")

    fun fix(t: List<Token>): List<Token>? {
        var changed = false
        val out = t.mapIndexed { i, x ->
            val w = x.low
            slips[w]?.let { changed = true; return@mapIndexed x.copy(low = it) }
            val opens = i == 0 || t[i - 1].low in setOf("and", "then", ",", "please", "aur")
            if (opens && w.length in 3..7 && w !in openers && w !in known && w !in real) openers.firstOrNull { Names.distance(w, it, 1) <= 1 }?.let { changed = true; return@mapIndexed x.copy(low = it) }
            if (w.length < 4 || w in known || w in real || w in Words.soft || !w.all { it in 'a'..'z' }) return@mapIndexed x
            val limit = if (w.length >= 8) 2 else 1
            val hit = known.asSequence().filter { it.length >= 5 || w.length >= 5 }.map { it to Names.distance(w, it, limit) }.filter { it.second <= limit }.minByOrNull { it.second } ?: return@mapIndexed x
            changed = true
            x.copy(low = hit.first)
        }
        return if (changed) out else null
    }
}
