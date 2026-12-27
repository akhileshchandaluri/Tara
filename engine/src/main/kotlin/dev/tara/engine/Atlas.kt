package dev.tara.engine

import kotlinx.serialization.Serializable

/** Something on a page that can be pressed, known by the unchanging part of its name. [to] is the page behind it, or -1 as long as nobody has gone through. */
@Serializable
data class Door(val stem: String, val id: String = "", val role: Role = Role.OTHER, val to: Int = -1, /** How often it led there, and how often it didn't. */ val went: Int = 0, val lost: Int = 0) {
    /** The thing itself on the screen as it is now, if it is there exactly once. */
    fun find(s: Scene): Node? {
        val hit = s.nodes.filter { s.visible(it) && it.enabled && s.touchable(it).let { t -> t.clickable || t.editable } && Atlas.stem(s.name(it)) == stem }.distinctBy { s.touchable(it).at }
        return (if (hit.size > 1 && id.isNotEmpty()) hit.filter { it.id == id } else hit).singleOrNull()
    }
}

/** One page of an app. [marks] are its controls as numbers, so that it is recognised whatever it says today. */
@Serializable
data class Room(val n: Int, val marks: Set<Int>, val doors: List<Door>, val at: Long = 0, /** The first page, where the app begins. */ val front: Boolean = false)

/**
 * The map of one app. It draws itself while Tara or her owner walks through it, and stays on the phone. With it she can see the
 * whole app at once and not only the page in front: "my orders" may be two pages away, and she still knows the button and the way.
 */
@Serializable
data class Atlas(val app: String, val rooms: List<Room> = emptyList(), val at: Long = 0) {
    val doors: Int get() = rooms.sumOf { it.doors.size }

    fun where(s: Scene): Room? { if (s.app != app) return null; val m = marks(s); if (m.size < 2) return null; return rooms.map { it to alike(it.marks, m) }.filter { it.second >= .62f }.maxByOrNull { it.second }?.first }

    /** Puts the page [s] on the map, or brings it up to date. Returns the map and the page on it. */
    fun meet(s: Scene, now: Long, person: (String) -> Boolean = { false }, /** [person] knows every word that the app itself has, so rows of a list can be told from what is in them today. */ proven: Boolean = false): Pair<Atlas, Room>? {
        if (s.app != app || s.offLimits() != null || s.nodes.any { it.painted }) return null
        val m = marks(s); if (m.size < 2) return null; val new = things(s, person, proven); val old = where(s)
        val room = if (old == null) Room((rooms.maxOfOrNull { it.n } ?: -1) + 1, m, new, now, s.front) else {
            val had = old.doors.associateBy { it.stem to it.id }
            // What has been seen before keeps what is known about it. What isn't there now may only be further down the page.
            old.copy(marks = if (m.size >= old.marks.size) m else old.marks, doors = (new.map { had[it.stem to it.id] ?: it } + old.doors.filter { o -> new.none { it.stem == o.stem && it.id == o.id } }).sortedByDescending { it.went }.take(MANY), at = now, front = old.front || s.front)
        }
        return copy(rooms = (rooms.filter { it.n != room.n } + room).let { r -> if (r.size <= PAGES) r else r.sortedByDescending { it.at }.take(PAGES) }, at = now) to room
    }

    /** [n] was pressed on [before], and [after] is what came of it. */
    fun walk(before: Scene, n: Node, after: Scene, now: Long, person: (String) -> Boolean = { false }, proven: Boolean = false): Atlas {
        val (one, from) = meet(before, now, person, proven) ?: return this; if (after.app != app) return one
        val (two, to) = one.meet(after, now, person, proven) ?: return one; val stem = stem(before.name(n)); if (stem.isEmpty() || person(stem)) return two
        if (from.n == to.n) return two
        fun went(d: Door) = if (d.to == to.n || d.to < 0) d.copy(to = to.n, went = d.went + 1) else if (d.lost >= d.went) d.copy(to = to.n, went = 1, lost = 0) else d.copy(lost = d.lost + 1)
        return two.copy(rooms = two.rooms.map { r -> if (r.n != from.n) r else if (r.doors.any { it.stem == stem }) r.copy(doors = r.doors.map { if (it.stem == stem) went(it) else it }) else if (!proven && content(before, n)) r else r.copy(doors = (listOf(Door(stem, n.id, n.role, to.n, 1)) + r.doors).take(MANY)) })
    }

    /** That button didn't lead where the map says. */
    fun lost(room: Int, stem: String) = copy(rooms = rooms.map { r -> if (r.n != room) r else r.copy(doors = r.doors.mapNotNull { d -> if (d.stem != stem) d else if (d.lost + 1 > d.went + 1) d.copy(to = -1, went = 0, lost = 0) else d.copy(lost = d.lost + 1) }) })

    /** A thing somewhere in the app, and the buttons that lead to its page. */
    class Way(val steps: List<Door>, val thing: Door, val sure: Float, /** Where the way begins: the page in front, or the front door of the app. */ val from: Room)

    /** The shortest way from [from] to the page [to]. */
    fun path(from: Int, to: Int): List<Door>? {
        if (from == to) return emptyList(); val came = HashMap<Int, Pair<Int, Door>>(); val queue = ArrayDeque(listOf(from)); val by = rooms.associateBy { it.n }
        while (queue.isNotEmpty()) {
            val r = by[queue.removeFirst()] ?: continue
            for (d in r.doors.sortedByDescending { it.went - 2 * it.lost }) if (d.to >= 0 && d.to != from && d.to !in came && d.lost <= d.went) {
                came[d.to] = r.n to d
                if (d.to == to) { val out = ArrayList<Door>(); var x = to; while (x != from) { val (p, door) = came.getValue(x); out.add(0, door); x = p }; return out.takeIf { it.size <= 6 } }
                queue += d.to
            }
        }
        return null
    }

    /**
     * Where in this app [goal] is. Everything that is known of it is laid out as if it were one single page, and she looks for the
     * button on that. What is on the screen already isn't her business here.
     */
    fun find(goal: String, s: Scene, finger: Finger): Way? {
        val here = where(s); val front = rooms.firstOrNull { it.front }; val seen = here?.doors.orEmpty().map { it.stem }.toSet() + things(s).map { it.stem }
        val all = rooms.filter { it.n != here?.n }.flatMap { r -> r.doors.map { r to it } }.filter { (_, d) -> d.stem !in seen }.distinctBy { (_, d) -> d.stem }; if (all.isEmpty()) return null
        var best: Triple<Room, Door, Float>? = null
        // Exactly these words stand on one of them. There is nothing to think about.
        val exact = all.filter { (_, d) -> Here.word(goal, d.stem) >= 1f && d.stem.split(' ').size <= 5 }.minByOrNull { (_, d) -> d.stem.length }?.takeIf { (_, d) -> Here.word(d.stem, goal) >= 1f }
        if (exact != null) best = Triple(exact.first, exact.second, .97f) else
        for (part in all.chunked(LOOK)) {
            val page = Scene(app, part.mapIndexed { i, (_, d) -> Node(i, -1, d.role, d.stem.replaceFirstChar(Char::uppercaseChar), box = Box(40, 40 + i * 2000 / part.size, 1040, 60 + (i + 1) * 2000 / part.size), clickable = true) })
            val p = finger.pick(goal, page)?.takeIf { it.there } ?: continue; val (r, d) = part[p.node.at]
            // On a page that is a whole app there is more to mix up, so the very word has to count as well.
            val sure = p.sure * (if (Here.word(goal, d.stem) > 0f) 1f else .82f); if (sure > (best?.third ?: 0f)) best = Triple(r, d, sure)
        }
        val (_, d, sure) = best ?: return null; if (sure < .72f) return null
        val rooms = rooms.filter { r -> r.doors.any { it.stem == d.stem } }
        here?.let { h -> rooms.mapNotNull { r -> path(h.n, r.n) }.minByOrNull { it.size }?.let { return Way(it, d, sure, h) } }
        return front?.let { f -> rooms.mapNotNull { r -> if (r.n == f.n) emptyList() else path(f.n, r.n) }.minByOrNull { it.size }?.let { Way(it, d, sure, f) } }
    }

    /** [s] with everything on it that is known to be on the other pages. Whoever says one of those names means this app, although it can't be seen. */
    fun beyond(s: Scene): Scene {
        if (s.app != app || rooms.size < 2) return s; val have = things(s).map { it.stem }.toSet(); var at = (s.nodes.maxOfOrNull { it.at } ?: 0) + 1
        val more = rooms.flatMap { it.doors }.distinctBy { it.stem }.filter { it.stem !in have }.take(160).map { Node(at++, -1, it.role, it.stem.replaceFirstChar(Char::uppercaseChar), box = Box(1, 1, 2, 2), clickable = true) }
        return Scene(s.app, s.nodes + more, s.width, s.height, s.keyboard)
    }

    /** What she may press to get to know the app: something that leads somewhere, does nothing by itself and hasn't been tried. */
    fun fresh(room: Room): List<Door> = room.doors.filter { it.to < 0 && it.lost == 0 && harmless(it, Signpost.settings(app)) }.sortedBy { if (it.role == Role.TAB) 0 else if (MENU.containsMatchIn(it.stem)) 1 else 2 }
    /** She tried it, and it led nowhere new. */
    fun tried(room: Int, stem: String) = copy(rooms = rooms.map { r -> if (r.n != room) r else r.copy(doors = r.doors.map { if (it.stem == stem && it.to < 0) it.copy(lost = 1) else it }) })

    companion object {
        const val PAGES = 40; private const val MANY = 36; private const val LOOK = 56
        private val MENU = Regex("\\b(?:menu|more|account|profile|settings|you|me|options|orders|home|library|help|category|categories|all)\\b")
        /** Whatever does something the moment it is touched stays untouched while she only looks around. */
        private val DOES = Regex("^open$|\\b(?:select all|deselect|unselect|mark (?:all|as)|archive|unarchive|hide|unhide|pin|unpin|move|copy|paste|go live|write|compose|ask|get the|open app|watch|listen|chat with|contact us|vote|bid|log ?(?:out|in)|sign ?(?:out|in|up)|register|delete|remove|clear|reset|erase|call|dial|video call|record|camera|scan|mic|microphone|voice|share|invite|refer|post|publish|upload|send|reply|comment|buy|pay|payment|wallet|recharge|donate|order now|place order|" +
            "book|checkout|proceed|add|create|new|edit|save|apply|submit|confirm|done|ok|okay|yes|no|follow|unfollow|like|dislike|love|react|subscribe|join|leave|install|uninstall|update|upgrade|download|open in|allow|accept|agree|decline|deny|enable|disable|turn|switch|block|report|rate|review|refresh|retry|play|pause|start|started|stop|begin|skip|continue|next|set ?up|try|import|export|transfer|restore|link (?:a|your)|unlink|connect|pair|mute|unmute|snooze|screen ?saver|" +
            "permissions?|premium|sponsored|advert|ads?|offer|win|spin|claim|redeem|back|navigate up|close|cancel|dismiss|undo|sos|emergency|factory|developer|incognito|torch|lock)\\b")
        /** In the settings whole pages are about things that act the moment they are touched: the name of a network disconnects it, and nothing about it says so. */
        private val RISKY = Regex("\\b(?:use|internet|wi ?fi|networks?|mobile|sims?|data|bluetooth|connect\\w*|connection\\w*|pair\\w*|hotspot|tether\\w*|vpn|nfc|cast|airplane|aeroplane|flight|roaming|modes?|disturb|location|reset|back ?up|updates?|languages?|sync|accounts?|" +
            "passwords?|passkeys?|security|privacy|emergency|safety|saver|default|assistant|wallpaper|shortcuts?|usb|unlock|fingerprints?|face|pin|date|time|timeout|rotat\\w*|theme|select|choose|set|optimi[sz]\\w*|sleep|google|payments?|parental|family|users?|guest|work profile|adaptive|developer|build)\\b")
        fun harmless(d: Door, settings: Boolean = false) = !(settings && RISKY.containsMatchIn(d.stem)) && d.role !in setOf(Role.SWITCH, Role.CHECK, Role.OPTION, Role.SLIDER, Role.FIELD, Role.DROPDOWN) && !DOES.containsMatchIn(d.stem) && !Guard.isFinal(d.stem)

        fun stem(label: String): String = Reflex.stem(label.substringBefore(", ").ifBlank { label }).takeIf { it.length in 2..32 && it.split(' ').size <= 5 }.orEmpty()
        private fun marks(s: Scene): Set<Int> = s.nodes.filter { s.visible(it) && (it.clickable || it.editable || it.role == Role.TAB) && !content(s, it) }.map { n -> (n.id + "|" + stem(s.name(n))).hashCode() }.toSet()
        private fun alike(a: Set<Int>, b: Set<Int>): Float { val both = a.count { it in b }; return both.toFloat() / minOf(maxOf(a.size, b.size), maxOf(1, minOf(a.size, b.size) + 4)) }

        /** Rows that look alike show what is there today: chats, films, dishes. Only in the settings they are the same every day. */
        private fun content(s: Scene, n: Node): Boolean { if (n.role != Role.ITEM && n.role != Role.IMAGE && n.role != Role.OTHER || Signpost.settings(s.app) || s.menu) return false
            return s.nodes.count { s.visible(it) && it.clickable && it.at != n.at && it.role == n.role && kotlin.math.abs(it.box.height - n.box.height) < 6 && it.box.width == n.box.width } >= 2 }

        /** Something that would switch or choose instead of leading somewhere: it is a switch, or there is one in its row. */
        fun touchy(s: Scene, n: Node): Boolean { val t = s.touchable(n); return Here.switches(s, n) || s.nodes.any { x -> s.visible(x) && (x.checkable || x.role == Role.SWITCH || x.role == Role.CHECK || x.role == Role.OPTION || x.role == Role.SLIDER) && (t.box.holds(x.box) || x.box.y in t.box.top..t.box.bottom) } }

        /** What on [s] belongs to the app and not to today, and isn't the name of somebody. */
        fun things(s: Scene, person: (String) -> Boolean = { false }, proven: Boolean = false): List<Door> {
            val taken = HashSet<Int>(); val out = ArrayList<Door>()
            for (n in s.nodes) {
                if (!s.visible(n) || n.password || n.editable) continue; val t = s.touchable(n); if (!t.enabled || !t.clickable || !taken.add(t.at)) continue
                val label = s.name(t).ifBlank { s.name(n) }; if (label.isBlank() || Scene.advert(label) || !proven && content(s, t)) continue
                val stem = stem(label.replace('\n', ',')); if (stem.isEmpty() || person(stem)) continue; out += Door(stem, t.id, t.role)
            }
            // The same name several times is a button of a list, such as "Add" beside every dish.
            return out.groupBy { it.stem }.values.filter { it.size == 1 }.map { it[0] }.take(MANY)
        }
    }
}
