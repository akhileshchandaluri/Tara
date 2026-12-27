package dev.tara.app.agent

import android.os.SystemClock
import android.util.Log
import dev.tara.app.Tara
import dev.tara.app.data.By
import dev.tara.app.data.Outcome
import dev.tara.app.data.Status
import dev.tara.app.data.Store
import dev.tara.app.phone.Door
import dev.tara.app.phone.Hands
import dev.tara.app.phone.Look
import dev.tara.app.phone.Photo
import dev.tara.app.phone.done
import dev.tara.app.phone.needs
import dev.tara.app.phone.no
import dev.tara.app.run.Check
import dev.tara.app.run.Runner
import dev.tara.engine.About
import dev.tara.engine.Act
import dev.tara.engine.Brain
import dev.tara.engine.Care
import dev.tara.engine.Does
import dev.tara.engine.Found
import dev.tara.engine.Guard
import dev.tara.engine.Key
import dev.tara.engine.Mark
import dev.tara.engine.Names
import dev.tara.engine.Node
import dev.tara.engine.Scene
import dev.tara.engine.Say
import dev.tara.engine.Shield
import dev.tara.engine.SkillStep
import dev.tara.engine.Trail
import dev.tara.engine.Wish
import dev.tara.engine.care
import dev.tara.engine.freeText
import dev.tara.engine.needsScreen
import dev.tara.engine.play.Pixels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Works inside any app, one look at a time: see the screen, ask FreeAI for the next commands, carry them out, see what
 * changed. It works from the names Android gives, and from a picture where there are none. Whatever the model asks for
 * goes through the same doors as a typed request, and money, passwords and private screens stay with the person.
 */
class Worker(private val runner: Runner, private val store: Store, private val talk: Talk) {
    private val h get() = Hands.live

    /** What one step came to: whether to look again before the next one, or how the whole job ended. */
    private class Visit(val scene: Scene, val did: ArrayList<String> = ArrayList())
    private sealed interface Next { data object More : Next; data object Again : Next; data class Over(val reply: Reply) : Next }

    private inner class Job(val a: Act, val goal: String, val shield: Shield, val brain: Brain) {
        val lesson = ArrayList<Act>(); val at = SystemClock.elapsedRealtime()
        /** She only points, and the person presses. */
        val show = (a as? Act.Job)?.show == true
        /** How many screens of this page she has looked through for the way on. */
        var scans = 0
        /** In a lesson: something that fits has been pressed already. */
        var near = false
        /** In a lesson: the person pressed something else than what was shown. */
        var stray = false; var strays = 0
        /** In a lesson: what fitted best on this page so far, how far down that was, and whether the whole page has been looked at. */
        var best: Pair<String, Float>? = null; var depth = 0; var all = false
        /** How often she has pressed the switch this is about. */
        var levers = 0
        /** The pages of this job, one after the other. */
        val path = ArrayList<Scene>()
        /** She has looked behind the buttons of this app once, and behind how many. */
        var hunted = false; var behind = 0
        /** How far she is with a search: nothing yet, the glass was pressed, or the words are in. */
        var sought = 0
        /** How often a page has come up while she was asking about the one before. */
        var anew = 0
        /** When somebody last went back in it. */
        var back = 0L
        /** Since when a page has only been loading. */
        var spins = 0L
        /** How often a "done" wasn't true. */
        var denied = 0
        /** How often she has gone a way from her map. */
        var ways = 0
        /** How often in a row she had to give a page more time. */
        var hurried = 0
        /** How often she has waited for a page to stand still. Some never do. */
        var calm = 0
        /** What the person was shown, one after the other. */
        val trail = ArrayList<String>()
        /** What the errand is about, also for whatever is said about it afterwards. */
        var wants: dev.tara.engine.Wants? = null
        val log = ArrayList<String>()
        val facts = ArrayList<String>()
        /** What the person said while she was at it. */
        val added = ArrayList<String>()
        /** A job that needed the picture can't be repeated from remembered names. */
        var blind = false
        var steps = 0
        var page: String? = null
        var picture = false
        var hint: String? = null
        var kept = 0
        /** What it last saw, in its own words. */
        var state = ""
        var pressed = false
        /** The apps it opened on the way, so going back from one to the other is allowed. */
        val opened = ArrayList<String>()
        /** What to remember if this one command turns out to be all it took. */
        var reflex: dev.tara.engine.Reflex? = null
        /** Whether something came of the last command, and what it was. */
        var worked = false
        var told = ""
        /** What it wrote into a message box and hasn't sent. */
        var draft: String? = null
        /** Where it tapped on pictures, one after another. */
        val spots = ArrayList<Pair<Float, Float>>()
        /** How often it pressed each thing. */
        val tries = HashMap<String, Int>()
        /** How often it wanted to do again, in the same place, what had led nowhere. */
        var circles = 0
        /** What is still to be done of a sentence with several steps, each in its own words. */
        val parts = ArrayDeque<String>(); var waited = 0
        /** What the model on the phone did for this, and the words that are to be written once a box for them is open. */
        var byHand = 0; val pressed0 = HashSet<String>(wrong); var write: String? = null; var lost = false
        /** Whether they agreed that the text of the screen goes to FreeAI for this. */
        var may = false
        /** Takes the steps nobody has to think about. */
        var pilot: dev.tara.engine.Pilot? = null
        /** The app it was in last, for coming back to it. */
        var where: String? = null
        /** The screens it has been on, and what it did there, so it notices when it goes round in circles. */
        val visits = ArrayList<Visit>()
        fun ends(o: Outcome) = Reply.Ends(o, if (o.status == Status.DONE && !blind) lesson.toList() else emptyList())
    }

    /** Works towards something the phone itself can recognise. Null once [there] says so, otherwise how it ended instead. */
    suspend fun reach(a: Act, goal: String, allow: suspend (About, String) -> Boolean, there: suspend () -> Boolean): Reply? {
        val r = work(a, goal, null, null, Shield(), allow, turns = 16, there = there)
        return if ((r as? Reply.Ends)?.outcome?.status == Status.DONE) null else r
    }

    // ---- Put aside and taken up again ----

    /** Everything she knows about the job she is at. */
    @Volatile private var mine: Job? = null
    @Volatile private var back: Job? = null
    fun leave(): Any? = mine
    /** The last job is taken up once more, with everything she found out while she was at it. */
    /** What she took for the thing itself, and which of those were wrong. When somebody says so, she never presses the same again for the same wish. */
    private val aimed = java.util.Collections.synchronizedSet(HashSet<String>()); @Volatile private var wrong: Set<String> = emptySet()
    fun avoid(): Boolean { val a = synchronized(aimed) { aimed.toSet() }; wrong = wrong + a; aimed.clear(); return a.isNotEmpty() }
    /** Another wish begins, and every button is as good as any other again. */
    fun forgive() { wrong = emptySet(); aimed.clear() }
    fun again(goal: String) { back = mine?.takeIf { it.goal == goal && SystemClock.elapsedRealtime() - it.at < 20 * 60_000 }?.also { it.lost = false; it.byHand = 0; it.pressed0.clear(); it.circles = 0; it.tries.clear(); it.visits.clear() } }
    /** The next time this job starts, it goes on from where it was. */
    fun recall(m: Any?) { back = m as? Job }

    // ---- A head start ----

    /** The first question about a request, sent off in the little pause before it is certain that nothing more will be said. */
    private class Ahead(val goal: String, val print: Int, val faint: Boolean, val shield: Shield, val said: kotlinx.coroutines.Deferred<Said>, val at: Long)
    @Volatile private var ahead: Ahead? = null

    /** Begins to think about [goal] on the screen as it is. If it turns out to be what was said, and the screen hasn't changed, that is half a second won. */
    fun early(goal: String, faint: Boolean, scope: kotlinx.coroutines.CoroutineScope) {
        val h = h ?: return; ahead?.said?.cancel(); ahead = null
        scope.launch {
            val l = h.see() ?: return@launch; val s = l.scene
            if (s.nodes.size < 2 || s.thin || s.keyboard && s.offLimits() != null || aside(h, l) != null) return@launch
            val shield = Shield(); val lines = opening(goal, s, h, shield, Brain(Tara.mind.value.reader), faint)
            ahead = Ahead(Names.plain(goal), s.print(), faint, shield, scope.async { talk.ask(lines, 700, goal, "What ${Tara.apps.label(s.app)} showed", work = true, heat = .1) }, SystemClock.elapsedRealtime())
        }
    }

    /** What FreeAI is told at the start of a request. */
    private fun opening(goal: String, s: Scene, h: Hands, shield: Shield, brain: Brain, faint: Boolean): List<dev.tara.engine.Line> = brain.work(Brain.Turn(shield.hide(goal), Tara.apps.label(s.app), s.brief(goal = goal).map { (n, t) -> n to shield.hide(t) }, emptyList(), emptyList(), s.keyboard, null, null, known(s, shield), null, null, s.scrolls,
        cursor = h.writing && s.nodes.none { it.editable && s.visible(it) }, far = dev.tara.engine.Here.errand(goal), now = java.time.LocalDateTime.now(), apps = Tara.apps.list.value.map { it.label }, overheard = faint, sight = seeing(), seats = SELLS.containsMatchIn(s.app) && h.eyes.able && (s.words.size < 60 || dev.tara.engine.play.SeatList.read(s).isNotEmpty()), spoken = runner.live.value?.voice != false, before = runner.lately(runner.live.value?.takeIf { it.busy }?.id ?: 0).map(shield::hide)))

    private fun seeing() = if (h?.eyes?.able != true) Brain.Sight.NONE else if (talk.sees) Brain.Sight.MODEL else if (runner.agent.sight.able) Brain.Sight.LENS else Brain.Sight.NONE

    /** What the owner wants kept in mind, and what was answered here before. */
    private fun known(s: Scene, shield: Shield) = store.prefs.value.know + store.answers.value.filter { it.app == s.app && !it.ask.startsWith("may:") }.takeLast(4).map { "in ${Tara.apps.label(s.app)}, asked \"${it.ask}\", they once said \"${shield.hide(it.said)}\"" }

    suspend fun work(a: Act, goal: String, app: String?, id: String?, fresh: Shield, allow: suspend (About, String) -> Boolean, /** Always send a picture along. */ eyes: Boolean = false, turns: Int = TURNS, there: (suspend () -> Boolean)? = null): Reply {
        val h = h ?: return Reply.Ends(a.no("Tara has no screen access."))
        try { return h.closely { (a as? Act.Job)?.back?.let { rewind(h, a, it) } ?: (a as? Act.Job)?.takeIf { it.among.size > 1 || it.below != null }?.among?.let { compare(h, a, goal, it, fresh, allow) } ?: work(h, a, goal, app, id, fresh, allow, eyes, turns, there) } } finally { if (drawn.isNotEmpty()) { store.draw(drawn.values.toList()); drawn.clear() } }
    }

    // ---- Back to an earlier step ----

    /** Whether there is a job that somebody could go back in. */
    fun canGoBack(what: String): Pair<String, String>? = mine?.takeIf { j -> SystemClock.elapsedRealtime() - j.at < 40 * 60_000 && j.path.size > 1 && Trail.find(what, j.path, null) != null }?.path?.last()?.app?.let { Tara.apps.label(it) to it }

    /** Walks back page by page until the one is open again where [what] was chosen. What was chosen after it can then be chosen anew. */
    private suspend fun rewind(h: Hands, a: Act, what: String): Reply {
        val j = mine ?: return Reply.Ends(a.no("There’s nothing to go back in.")); val app = j.path.lastOrNull()?.app ?: return Reply.Ends(a.no("There’s nothing to go back in.")); val start = SystemClock.elapsedRealtime()
        if (h.front() != app && !h.bring(app, Tara.apps.label(app))) return Reply.Ends(a.no("${Tara.apps.label(app)} didn’t open.")); h.calm(60, 1500)
        val at = Trail.find(what, j.path, h.see()?.scene) ?: return Reply.Ends(a.no("She doesn’t remember a step like that.")); val to = j.path[at]; runner.handsOn = true; runner.saying("Back to the $what")
        for (i in 0..(j.path.size - at + 3)) {
            runner.breathe(); val s = h.see()?.scene ?: break
            if (s.app == app && (s.same(to) || Trail.fits(what, s) >= .8f && i > 0)) {
                while (j.path.size > at + 1) j.path.removeAt(j.path.size - 1); j.back = SystemClock.elapsedRealtime(); Log.i("Tara", "Back at the $what after $i pages, ${SystemClock.elapsedRealtime() - start} ms")
                return Reply.Ends(a.done("Back at the $what", "Say what you want instead, and she goes on from here"))
            }
            if (s.app != app) break
            h.does(Act.Press(Key.BACK)); h.calm(70, 1200)
        }
        return Reply.Ends(a.no("The way back is closed in ${Tara.apps.label(app)}. Say it as a new wish, and she starts again."))
    }

    // ---- The same thing in several apps ----

    private class Shop(val id: String, val name: String) { var open = false; var best: dev.tara.engine.Stall.Offer? = null; var price: Double? = null; var what = "" }
    /**
     * Opens the search in all of the apps right behind each other, so that they load at the same time, and then goes round once more to
     * collect what it costs. A person would have to wait for each of them.
     */
    private suspend fun compare(h: Hands, a: Act, what: String, among: List<String>, fresh: Shield, allow: suspend (About, String) -> Boolean): Reply {
        val start = SystemClock.elapsedRealtime(); val shops = among.map { Shop(it, Tara.apps.label(it)) }; val from = h.front(); runner.handsOn = true; runner.plan("Compares ${shops.joinToString(", ") { it.name }}")
        val cabs = shops.all { dev.tara.engine.Stall.cab(it.name) }
        if (cabs) for (x in shops) {
            val to = what.split(' ').filter { it !in setOf("ride", "cab", "taxi", "auto", "bike", "trip") }.joinToString(" ").ifBlank { what }
            val o = (work(h, a, "Book a ride to $to", x.name, x.id, fresh, allow, false, 30, null) as? Reply.Ends)?.outcome; x.open = o?.status == Status.DONE; x.what = o?.big.orEmpty()
            x.price = Regex("₹\\s?([\\d,]+(?:\\.\\d+)?)").findAll(x.what).mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }.minOrNull(); runner.step("${x.name}${x.price?.let { ": ₹${it.toInt()}" } ?: ""}", x.price != null)
        } else {
            for (x in shops) {
                runner.breathe(); runner.saying("Searching ${x.name}"); val site = dev.tara.engine.Here.site(x.id)
                x.open = site != null && Tara.errands.inside(x.id, site, what) && h.comes(x.id, 4500) || h.bring(x.id, x.name) && run { h.calm(90, 1800); runCatching { h.lookUp(a, what, wait = false).status == Status.DONE }.getOrDefault(false) || true }
                Log.i("Tara", "${x.name} is searching after ${SystemClock.elapsedRealtime() - start} ms")
            }
            for (x in shops) if (x.open) {
                runner.breathe(); runner.saying("Reading ${x.name}"); if (h.front() != x.id && !h.bring(x.id, x.name)) continue
                val end = SystemClock.elapsedRealtime() + 6000; var all = emptyList<dev.tara.engine.Stall.Offer>(); var last = -1; var pushed = false
                while (SystemClock.elapsedRealtime() < end) {
                    val s = h.see()?.scene; val now = s?.let { dev.tara.engine.Stall.read(it, what) }.orEmpty(); all = (all + now).distinctBy { it.name to it.price }
                    // Two looks in a row that say the same: the page is there. With little on it, the rest is a push further down.
                    if (all.isNotEmpty() && all.size == last) { if (all.size >= 3 || pushed || s?.scrolls != true) break; pushed = true; h.scroll(Act.Scroll(dev.tara.engine.Way.DOWN), dev.tara.engine.Way.DOWN); last = -1; continue }
                    last = all.size; delay(90); h.fresh()
                }
                x.best = dev.tara.engine.Stall.best(what, all); x.price = x.best?.price; x.what = x.best?.name.orEmpty()
                runner.step(x.best?.let { "${x.name}: ${money(it.price)}" } ?: "${x.name}: nothing found", x.best != null); Log.i("Tara", "${x.name}: ${all.size} offers, best ${x.best?.name?.take(50)} ${x.best?.price}, after ${SystemClock.elapsedRealtime() - start} ms")
            }
        }
        val found = shops.filter { it.price != null }.sortedBy { it.price }; val ms = SystemClock.elapsedRealtime() - start
        // Nobody asked just now, she only keeps an eye on it. Unless it is cheap enough, the phone goes back to where it was.
        (a as? Act.Job)?.below?.let { most ->
            val low = found.firstOrNull(); if (low == null || low.price!! > most) { if (from != null && from !in among) h.bring(from, Tara.apps.label(from), through = false) else h.does(Act.Press(Key.HOME)); return Reply.Ends(a.done(if (low == null) "No price for “$what” today" else "Still ${money(low.price!!)}", "She tells you at ${money(most)} or less").copy(rows = found.map { dev.tara.app.data.Row("${money(it.price!!)} · ${it.name}", it.what.take(80)) })) }
            if (h.front() != low.id) h.bring(low.id, low.name); Tara.post.note(41, "${what.replaceFirstChar(Char::uppercaseChar)}: ${money(low.price!!)}", "At ${low.name}, " + if (most - low.price!! < 1) "which is what you wanted" else "${money(most - low.price!!)} under your limit", null)
            return Reply.Ends(a.done("${what.replaceFirstChar(Char::uppercaseChar)} costs ${money(low.price!!)} now", "At ${low.name}. You wanted to know at ${money(most)} or less").copy(rows = listOf(dev.tara.app.data.Row("${money(low.price!!)} · ${low.name}", low.what.take(80)))))
        }
        if (found.isEmpty()) return Reply.Ends(a.no("She found no price for “$what” in ${shops.joinToString(" or ") { it.name }}."))
        val rows = found.map { dev.tara.app.data.Row("${money(it.price!!)} · ${it.name}", it.what.take(80)) } + shops.filter { it.price == null }.map { dev.tara.app.data.Row(it.name, "Nothing found") }
        // It ends where it is cheapest, with the page still open.
        if (h.front() != found[0].id) h.bring(found[0].id, found[0].name)
        val big = if (found.size == 1) "Only ${found[0].name} has it, for ${money(found[0].price!!)}" else if (found[0].price == found[1].price) "The same in both: ${money(found[0].price!!)}" else "${found[0].name} is cheapest: ${money(found[0].price!!)}"
        return Reply.Ends(a.done(big, (if (found.size > 1 && found[0].price != found[1].price) "${money(found[1].price!! - found[0].price!!)} less than ${found[1].name}. " else "") + "${shops.size} apps in ${"%.1f".format(ms / 1000f)} seconds. Delivery isn’t in it.").copy(rows = rows))
    }
    private fun money(v: Double) = "₹" + (if (v % 1.0 == 0.0) "%,d".format(v.toLong()) else "%,.2f".format(v))

    // ---- Knowing her way around ----

    /** What she has learned about apps during this job. It is put away when the job is over. */
    private val drawn = java.util.concurrent.ConcurrentHashMap<String, dev.tara.engine.Atlas>()
    private fun map(app: String) = drawn[app] ?: store.map(app)
    /** The names of people are no part of a map. */
    private fun person(x: String) = Tara.people.list.value.any { p -> Names.plain(p.name).let { it == x || x.length > 3 && it.startsWith("$x ") } }
    private fun drew(before: Scene, n: Node, after: Scene?) { if (after == null || runner.agent.secret.value) return; runCatching { drawn[before.app] = map(before.app).walk(before, n, after, System.currentTimeMillis(), ::person) }.onFailure { Log.w("Tara", "The map: $it") } }

    /** Goes a way she knows, as fast as the pages come. False when something isn't where the map says. */
    private suspend fun follow(h: Hands, j: Job, w: dev.tara.engine.Atlas.Way, app: String): Boolean {
        val at = SystemClock.elapsedRealtime(); var l = h.see() ?: return false; var m = map(app)
        Log.i("Tara", "She knows the way to “${w.thing.stem}”, ${(w.sure * 100).toInt()}%: ${w.steps.joinToString(" › ") { it.stem }.ifEmpty { "the first page" }}")
        if (m.where(l.scene)?.n != w.from.n) {
            val c = Tara.apps.launcher(app)?.component ?: return false; val name = Tara.apps.label(app); runner.saying("Back to the start of $name")
            if (dev.tara.app.phone.Door.open(android.content.Intent.makeRestartActivityTask(c), name) != dev.tara.app.phone.Door.Went.OPENED) return false; h.comes(app, 6000); h.calm(60, 1500)
        }
        for (d in w.steps) {
            var n: Node? = null; val end = SystemClock.elapsedRealtime() + 1800
            while (n == null && SystemClock.elapsedRealtime() < end && !runner.noted) { runner.breathe(); l = h.see() ?: return false; n = d.find(l.scene); if (n == null) { delay(40); h.fresh() } }
            val room = m.where(l.scene)?.n
            if (n != null) { j.worked = false; if (step(h, j, Wish.Tap(n.at, null), l, null, false, emptyMap(), "") is Next.Over) return false }
            if (n == null || !j.worked) { if (room != null) drawn[app] = map(app).lost(room, d.stem); Log.i("Tara", "“${d.stem}” isn't where the map says"); return false }
            m = map(app)
        }
        Log.i("Tara", "There after ${SystemClock.elapsedRealtime() - at} ms, ${w.steps.size} doors"); return true
    }

    /**
     * Nothing on this page fits, and nobody can be asked, or it would take longer than looking: she opens the harmless buttons, the likeliest
     * first, until the thing turns up. Whatever she passes goes onto her map, so the next time she walks straight to it.
     * True when she stands on the page where it can be seen.
     */
    private suspend fun hunt(h: Hands, j: Job, goal: String, app: String, most: Int, time: Long): Boolean {
        val at = SystemClock.elapsedRealtime(); val end = at + time; val alone = most > 6; val name = Tara.apps.label(app); var m = map(app); val tried = HashSet<String>(); var presses = 0; val own = dev.tara.engine.Finger.own ?: return false
        val first = h.see()?.scene ?: return false; runner.saying("Looking through $name"); runner.handsOn = true
        fun there(s: Scene) = finger(goal, s)?.takeIf { it.there && it.sure >= .8f && (s.touchable(it.node).clickable || dev.tara.engine.Here.switches(s, it.node)) }
        /** What may be behind [d], from what is written on it. */
        fun worth(s: Scene, d: dev.tara.engine.Door, way: String?): Float = (if (d.stem == way) .7f else 0f) + .6f * dev.tara.engine.Here.word(goal, d.stem) + (if (HUB.containsMatchIn(d.stem)) .45f else 0f) + (if (d.role == dev.tara.engine.Role.TAB) .1f else 0f)
        /** What sits in the top left corner of the first page is the menu, whatever the app calls it. */
        fun corner(s: Scene, d: dev.tara.engine.Door) = d.find(s)?.let { n -> s.touchable(n).box.let { it.x < s.width * 16 / 100 && it.y < s.height * 13 / 100 && it.width < s.width / 4 } } == true
        suspend fun into(depth: Int): Boolean {
            val l = h.see() ?: return false; val s = l.scene; if (s.app != app || aside(h, l) != null) return false
            val (now, room) = m.meet(s, System.currentTimeMillis(), ::person) ?: return false; m = now; drawn[app] = m
            val way = runCatching { own.pick(goal, s) }.getOrNull()?.takeIf { !it.there }?.let { dev.tara.engine.Atlas.stem(it.label) }
            // Behind a search box is only what somebody types.
            val doors = room.doors.filter { d -> (room.n.toString() + d.stem) !in tried && app + d.stem !in wrong && !SEARCHES.containsMatchIn(d.stem) && dev.tara.engine.Atlas.harmless(d, dev.tara.engine.Signpost.settings(app)) }.map { it to worth(s, it, way) + (if (depth == 0 && corner(s, it)) .5f else 0f) }.sortedByDescending { it.second }.filter { it.second > 0f || depth == 0 }.take(if (depth == 0) 6 else 4)
            Log.d("Tara", "Could look behind ${doors.joinToString { (d, w) -> "${d.stem} ${"%.1f".format(w)}" }}")
            for ((d, _) in doors) {
                if (presses >= most || SystemClock.elapsedRealtime() > end || runner.noted) return false; runner.breathe()
                tried += room.n.toString() + d.stem; val here = h.see() ?: return false; val n = d.find(here.scene) ?: continue; if (dev.tara.engine.Atlas.touchy(here.scene, n)) continue
                presses++; val was = SystemClock.elapsedRealtime(); val after = h.peek(here, n)?.scene; Log.i("Tara", "Looks behind “${d.stem}” of ${doors.size}, ${SystemClock.elapsedRealtime() - was} ms: ${if (after == null) "nothing new" else if (after.app != app) "another app" else "a page of ${after.nodes.size} things"}"); if (after == null) continue
                if (after.app == app && FLIPPED.containsMatchIn(here.scene.news(after))) { h.see()?.let { x -> d.find(x.scene)?.let { h.peek(x, it) } }; continue }
                if (after.app != app) { h.does(Act.Press(Key.BACK)); h.calm(70, 900); if (h.front() != app) { h.bring(app, name); h.calm(90, 1500) }; continue }
                if (after.same(here.scene) && after.words == here.scene.words) continue
                m = m.walk(here.scene, n, after, System.currentTimeMillis(), ::person); drawn[app] = m; j.pressed0 += app + Names.plain(here.scene.name(n)).take(60)
                if (there(after) != null) { Log.i("Tara", "Found it behind “${d.stem}”"); return true }
                // The page may go on below.
                var deep = 0; while (deep < (if (HUB.containsMatchIn(d.stem)) 2 else if (alone) 1 else 0) && !after.menu && h.see()?.scene?.let { it.scrolls && !it.keyboard } == true && SystemClock.elapsedRealtime() < end) { deep++; if (h.closely { h.does(Act.Scroll(dev.tara.engine.Way.DOWN)) }.status != Status.DONE) break; h.calm(90, 700); h.see()?.scene?.let { x -> m.meet(x, System.currentTimeMillis(), ::person)?.let { m = it.first; drawn[app] = m }; if (there(x) != null) { Log.i("Tara", "Found it further down behind “${d.stem}”"); return true } } }
                if (depth < 2 && into(depth + 1)) return true
                val back = SystemClock.elapsedRealtime()
                // Back to where this button was, or the next one would be looked for on the wrong page.
                for (i in 0..2) { val x = h.see()?.scene; if (x != null && m.where(x)?.n == room.n) break; h.does(Act.Press(Key.BACK)); h.calm(70, 900); if (h.front() != app) { h.bring(app, name); h.calm(90, 1500) } }
                Log.d("Tara", "Back from “${d.stem}” in ${SystemClock.elapsedRealtime() - back} ms, ${SystemClock.elapsedRealtime() - was} ms in all")
                if (h.see()?.scene?.let { m.where(it)?.n } != room.n) {
                    // Lost. From its first page on she can go on looking, if that is where she was.
                    if (depth > 0) return false; val c = Tara.apps.launcher(app)?.component ?: return false
                    if (dev.tara.app.phone.Door.open(android.content.Intent.makeRestartActivityTask(c), name) != dev.tara.app.phone.Door.Went.OPENED) return false; h.comes(app, 4000); h.calm(90, 1500)
                    if (h.see()?.scene?.let { m.where(it)?.n } != room.n) return false; Log.i("Tara", "Lost, and back at the first page")
                }
            }
            return false
        }
        val got = into(0); Log.i("Tara", "Looked behind $presses buttons in ${SystemClock.elapsedRealtime() - at} ms: ${if (got) "it is here" else "nothing"}"); if (got) runner.step("Found it after ${Say.count(presses.toLong(), "button")}", true)
        // What wasn't found leaves no trace: the page is the one it was before.
        if (!got) for (i in 0..3) { val x = h.see()?.scene ?: break; if (x.same(first)) break; h.does(Act.Press(Key.BACK)); h.calm(70, 800); if (h.front() != app) { h.bring(app, name); break } }
        j.behind = presses; return got
    }

    /**
     * She looks around in an app by herself: through every tab and menu a harmless button leads to, never touching one that does something.
     * Afterwards she finds things in it that aren't even on the screen.
     */
    private suspend fun wander(h: Hands, j: Job, app: String): Reply {
        val name = Tara.apps.label(app); val start = SystemClock.elapsedRealtime(); val end = start + 100_000; var m = map(app); val had = m.doors; var presses = 0; var stuck = 0; val done = HashSet<Int>(); var size = 0; var news = start
        runner.plan("Looking around"); runner.handsOn = true
        // In the settings every installed app has a page. Those are about the apps, and not about the settings.
        val names = if (dev.tara.engine.Signpost.settings(app)) Tara.apps.list.value.map { dev.tara.engine.Atlas.stem(it.label) }.toSet() else emptySet(); val skip = { x: String -> x in names || person(x) }
        suspend fun back() { h.does(Act.Press(Key.BACK)); h.calm(70, 900); if (h.front() != app) { h.bring(app, name); h.calm(90, 1800) } }
        while (SystemClock.elapsedRealtime() < end && presses < 90 && stuck < 6 && !runner.noted) {
            // For a while nothing has been new. Then she knows it.
            if (m.rooms.size + m.doors > size) { size = m.rooms.size + m.doors; news = SystemClock.elapsedRealtime() } else if (SystemClock.elapsedRealtime() - news > 16_000) break
            runner.breathe(); h.calm(80, 1500); val l = h.see(); val s = l?.scene
            if (l == null || s!!.app != app || aside(h, l) != null || s.keyboard) { stuck++; back(); continue }
            val (now, room) = m.meet(s, System.currentTimeMillis(), skip) ?: run { stuck++; back(); null } ?: continue; m = now; drawn[app] = m
            runner.saying("${Say.count(m.rooms.size.toLong(), "page")}, ${Say.count(m.doors.toLong(), "button")}")
            val door = if (m.path(m.rooms.firstOrNull { it.front }?.n ?: room.n, room.n).orEmpty().size >= 4) null else m.fresh(room).firstOrNull { it.find(s) != null }
            if (door != null) {
                val n = door.find(s)!!; if (dev.tara.engine.Atlas.touchy(s, n)) { m = m.tried(room.n, door.stem); drawn[app] = m; continue }
                presses++; val after = h.peek(l, n)?.scene
                // It has done something right here instead of leading somewhere. That is put back at once.
                if (after != null && after.app == app && FLIPPED.containsMatchIn(s.news(after))) { Log.i("Tara", "“${door.stem}” switched something, so she puts it back"); h.see()?.let { x -> door.find(x.scene)?.let { h.peek(x, it) } }; m = m.tried(room.n, door.stem); drawn[app] = m; continue }
                m = if (after == null || after.app != app || after.same(s) && after.words == s.words) m.tried(room.n, door.stem) else m.walk(s, n, after, System.currentTimeMillis(), skip).tried(room.n, door.stem); drawn[app] = m
                stuck = 0; if (after != null && after.app != app) back(); continue
            }
            // Nothing new here. On to the nearest page that still has something, or one step back towards it.
            done += room.n; val next = m.rooms.filter { it.n !in done && m.fresh(it).isNotEmpty() }.mapNotNull { r -> m.path(room.n, r.n) }.minByOrNull { it.size }
            val go = next?.firstOrNull()?.find(s)
            if (go != null) { if (h.peek(l, go)?.scene?.let { m.where(it)?.n } == room.n) stuck++ else stuck = 0 }
            else if (room.front) { if (next == null) break; stuck++ } else { back(); stuck++ }
        }
        // Back to where the app begins, so that nobody finds it somewhere deep inside.
        m.rooms.firstOrNull { it.front }?.let { f -> for (i in 0..5) { if (h.see()?.scene?.let { m.where(it)?.n } == f.n) break; h.does(Act.Press(Key.BACK)); h.calm(70, 700); if (h.front() != app) { h.bring(app, name); break } } }
        val s = (SystemClock.elapsedRealtime() - start) / 1000; Log.i("Tara", "Looked around in $name: ${m.rooms.size} pages, ${m.doors} buttons, $presses presses in $s s")
        if (m.rooms.size < 2 && m.doors <= had) return j.ends(j.a.no("$name keeps its pages to itself, so there was nothing to learn."))
        return j.ends(j.a.done("She knows her way around $name now", "${Say.count(m.rooms.size.toLong(), "page")} and ${Say.count(m.doors.toLong(), "button")}, in ${Say.count(s, "second")}. Nothing was pressed that does something."))
    }

    private suspend fun work(h: Hands, a: Act, goal: String, app: String?, id: String?, fresh: Shield, allow: suspend (About, String) -> Boolean, eyes: Boolean, turns: Int, there: (suspend () -> Boolean)?): Reply {
        val lead = ahead?.takeIf { there == null && it.goal == Names.plain(goal) && it.faint == (runner.live.value?.faint == true) && SystemClock.elapsedRealtime() - it.at < 5000 }; if (lead == null) ahead?.said?.cancel(); ahead = null
        val old = back?.takeIf { there == null && it.goal == goal }; back = null
        val shield = old?.shield ?: lead?.shield ?: fresh
        val prev = mine
        val j = old ?: Job(a, goal, shield, Brain(Tara.mind.value.reader)); if (there == null) mine = j
        val goes = if (app == null) h.front() else id ?: Names.only(app, Tara.apps.list.value) { it.label }?.item?.id
        /** The app was open already when this was asked for. */
        val was = goes != null && h.front() == goes
        // "Like this video" with nothing but the home screen in sight: there is nothing it could be about.
        if (old == null && there == null && app == null && goes != null && h.home(goes) && !dev.tara.engine.Here.errand(goal) && !HOMELY.containsMatchIn(Names.plain(goal))) return Reply.Ends(a.no("There’s no app open to do that in. Open it first, then say it there."))
        if (old != null) {
            // The app is where she left it. It only has to come to the front again.
            val to = old.where ?: goes
            // Opened the way a tap on its icon does, or its pages would be gone.
            if (to != null && h.front() != to) { val name = Tara.apps.label(to); runner.saying("Back to $name"); if (!h.bring(to, name)) return j.ends(a.no("It can’t go on, because $name didn’t open.")); h.settle(250, 2500) }
            // What is chosen already can be seen on the page. What was only half done can't.
            j.pilot = null
            j.log += "the owner had something else done in between, and now you go on with this from the screen as it is"; Log.i("Tara", "Goes on in ${to?.let(Tara.apps::label)} after ${j.steps} steps")
        }
        val thing = if (old == null && there == null && dev.tara.engine.Here.errand(goal)) dev.tara.engine.Here.site(goes)?.let { s -> dev.tara.engine.Errand.thing(goal, app ?: Tara.apps.label(goes!!))?.let { s to it } } else null
        if (thing != null && Tara.errands.inside(goes!!, thing.first, thing.second)) {
            // Straight to the results, past the front page with its banners and tours.
            runner.saying("Looking for ${thing.second}"); h.comes(goes, 7000); h.settle(250, 3500)
            j.steps++; j.log += "searched ${thing.first.label} for \"${thing.second}\""; runner.step("Searched for ${thing.second}", true); Log.i("Tara", "Straight to ${thing.first.label}'s results for ${thing.second}")
        } else if (old == null && app != null && !(h.front().let { it == id || it != null && Names.score(app, Tara.apps.label(it)) > .9 })) {
            val o = launch(h, app, id, j) ?: return j.ends(a.no("$app isn't on this phone."))
            if (o.status != Status.DONE) return j.ends(o.copy(act = a))
        }
        Log.i("Tara", "Ready to begin after ${SystemClock.elapsedRealtime() - j.at} ms")
        if ((a as? Act.Job)?.roam == true) return wander(h, j, goes ?: return j.ends(a.no("There’s no app open to look around in.")))
        // What an app still shows may be for another film or another order. Only then does she begin at its front door. Whoever says
        // "book the seven o'clock show" in the middle of a booking means the one that is open, and nothing of it may be lost.
        if (old == null && thing == null && app != null && goes != null && there == null && dev.tara.engine.Here.errand(goal) && j.steps <= 1 && (!was || Names.plain(app) in Names.plain(goal))) {
            val want = dev.tara.engine.Wants.of(goal, app, java.time.LocalDateTime.now()).thing
            // As soon as it is there, or the page has stood still without it, she knows.
            val end = SystemClock.elapsedRealtime() + 2600; var l = h.see(); while (l != null && l.scene.app == goes && (want == null || !about(l.scene, want)) && (l.scene.nodes.size < 6 || h.quiet < 360) && SystemClock.elapsedRealtime() < end) { delay(60); h.fresh(); l = h.see() }
            if (l != null && l.scene.app == goes && l.scene.nodes.size >= 6 && !l.scene.front && want != null && !about(l.scene, want)) afresh(h, j, goes, want)
        }
        Log.i("Tara", "The page is there after ${SystemClock.elapsedRealtime() - j.at} ms")
        // Words that were only overheard may turn out to be for someone else. The first look at the screen decides.
        val faint = runner.live.value?.faint == true; val lately = if (there == null) runner.lately(runner.live.value?.id ?: 0) else emptyList()
        if (faint && About.SCREEN !in store.prefs.value.shares) return Reply.Nothing
        val start = SystemClock.elapsedRealtime(); val already = j.steps == 0
        // A few words about what is on the screen. If that takes a minute, it isn't understood.
        val small = there == null && runner.live.value?.here == true && goal.split(' ').size <= 12
        // "Three tickets instead" and "the seven o'clock show" belong to the booking that is open. What it is about was said before, and so was everything that is done already.
        val on = prev?.takeIf { old == null && there == null && it.where != null && it.where == goes && SystemClock.elapsedRealtime() - maxOf(it.at, it.back) < 25 * 60_000 }
        val name = app ?: goes?.let(Tara.apps::label).orEmpty(); val mean = dev.tara.engine.Wants.of(goal, name, java.time.LocalDateTime.now())
        val more = on?.wants?.let { dev.tara.engine.Wants.change(goal, name, java.time.LocalDateTime.now(), it) }
        val far = dev.tara.engine.Here.errand(goal) || more != null
        if (there == null && !eyes && !runner.bare && j.pilot == null && far) j.pilot = dev.tara.engine.Pilot(goal, name, java.time.LocalDateTime.now(), more, on?.pilot?.takeIf { more != null }).takeIf { it.able }?.also { Log.i("Tara", "What is wanted: ${it.wants}") }
        if (far && j.pilot == null) Log.i("Tara", "Needs somebody who thinks: $mean")
        j.wants = j.pilot?.wants ?: j.wants ?: more ?: on?.wants?.takeIf { mean.thing == null } ?: mean.takeIf { far && it.thing != null }
        // Another film than the one that is open: that begins at the front door again, with the same cinema and the same number of seats.
        if (more != null && more.thing != on!!.wants!!.thing && goes != null) h.see()?.takeIf { !about(it.scene, more.thing!!) }?.let { afresh(h, j, goes, more.thing!!) }
        if (on != null && (mean.thing == null || mean.thing == on.wants?.thing)) { j.facts += on.facts.takeLast(6); if (on.log.isNotEmpty()) j.log += "before this, for \"${on.goal.take(100)}\", you already did: ${on.log.takeLast(8).joinToString("; ").take(700)}" }
        if (there == null && !eyes && !runner.bare && !far && old == null) Tara.mind.value.weave.parts(goal).let { p -> if (p.size in 2..6 && p.all { it.sure > .6f && it.kind !in THINKS }) j.parts += p.map { it.words } }
        // "Like this post" has the word for an errand in it, and is still only one button.
        val inside = there == null && goal.split(' ').size <= 14 && Tara.mind.value.weave.parts(goal).singleOrNull()?.let { it.sure > .8f && it.kind in ONE } == true
        var before = 0; var stuck = 0; var odd = 0; var turn = 0; var again = 0; var moved = false; var waited: Any? = null
        runner.handsOn = true
        while (turn++ < (if (small) minOf(turns, 14) else turns)) {
            runner.breathe()
            val turnAt = SystemClock.elapsedRealtime()
            if (there?.invoke() == true) return j.ends(a.done("Ready", null))
            if (SystemClock.elapsedRealtime() - start > (if (small) 60_000 else MOST) * (if (eyes) 5 else 1)) return j.ends(a.no("That was taking too long, so Tara stopped after ${Say.count(j.steps.toLong(), "step")}."))
            h.calm(44, 900)
            // Speed, captions and quality sit on the video itself and are hidden most of the time.
            if (already && j.steps == 0 && turn == 1 && dev.tara.engine.Here.dials(goal) && h.see()?.scene?.let { it.player != null && !it.dials } == true) h.dials()
            var l = h.see()
            if (l == null || l.scene.nodes.size < 2) {
                // Slow pages show nothing for a while. Pages for signing in never do.
                val end = SystemClock.elapsedRealtime() + if (h.front() == "com.google.android.gms") 2500 else 9000
                while ((l == null || l.scene.nodes.size < 2) && SystemClock.elapsedRealtime() < end) { h.fresh(); delay(50); l = h.see() }
                if (l != null && l.scene.nodes.size >= 2) { h.calm(70, 1500); l = h.see() ?: l }
                if (l == null || l.scene.nodes.size < 2) {
                    // Pages for signing in hide themselves from everyone but the person. When that page is all they were talking about, there is nothing to go on with afterwards.
                    if (h.front() != "com.google.android.gms" && already && j.steps == 0) return j.ends(a.no("There's nothing to read on this page. It may still be loading."))
                    if (already && j.steps == 0) return j.ends(Outcome(a, Status.STOPPED, "This page is yours", "It hides itself from apps like Tara, the way pages for signing in do. So she can't press anything here."))
                    // Android keeps its pages about locks and passwords from every helper. A lesson can still say what to look for there.
                    if (j.show && j.trail.size > 1) return j.ends(a.done("The rest is yours", dev.tara.engine.Signpost.hint(goal)?.let { "Look for “$it” on this page. Android doesn’t let her see it." } ?: "Android doesn’t let her see this page."))
                    if (!runner.handOver("This screen hides itself from Tara, as pages for signing in do. Do this part yourself and she goes on.") { h.fresh(); (h.look()?.scene?.nodes?.size ?: 0) > 3 }) return j.ends(a.no("Tara lost sight of the screen."))
                    j.log += "the owner took care of a page that hides itself"; turn--; continue
                }
            }
            if (already && j.steps == 0) aside(h, l)?.let { return j.ends(Outcome(a, Status.STOPPED, "This page is yours", if (l!!.scene.app in FORBIDDEN) "Android asks you this, so only you can answer." else "Passwords, codes and payments are only for you.")) }
            aside(h, l)?.let { why -> if (!runner.handOver(why) { !shut(h) }) return j.ends(Outcome(a, Status.STOPPED, "Stopped there", why)) else { j.log += "the owner took care of a private step"; turn-- } }?.also { l = h.see() ?: return j.ends(a.no("Tara lost sight of the screen.")) }
            l = ticked(h, numbered(h, l!!))
            val s = l.scene
            val here = Tara.apps.label(s.app)
            // Every page of the job is remembered, so that somebody can go back to it later.
            if (there == null && j.path.lastOrNull()?.same(s) != true) { j.path += s; if (j.path.size > 24) j.path.removeAt(0) }
            // A page with a turning wheel on it isn't there yet. Asking somebody about it would only cost time.
            if (s.loading && there == null) { val t = SystemClock.elapsedRealtime(); if (j.spins == 0L) j.spins = t; if (t - j.spins < 6000) { delay(80); h.fresh(); if (turn > 0) turn--; continue } } else j.spins = 0
            // "Make it three tickets for the seven o'clock show", said while she is at it: that goes into what is wanted, and the rest stays as it was.
            if (there == null && runner.noted) for (x in runner.heard()) {
                val was = j.wants; val new = was?.let { dev.tara.engine.Wants.change(x, name, java.time.LocalDateTime.now(), it) }
                j.log += "the owner just said: \"$x\""; j.added += shield.hide(x); stuck = 0; j.lost = false; j.pressed0.clear()
                if (new == null) { j.pilot = null; continue }
                j.pilot = dev.tara.engine.Pilot(x, name, java.time.LocalDateTime.now(), new, j.pilot).takeIf { it.able }; j.wants = new; Log.i("Tara", "What is wanted now: $new")
                if (new.thing != was.thing && goes != null && !about(s, new.thing!!)) { afresh(h, j, goes, new.thing!!); moved = true }
            }
            if (moved) { moved = false; continue }
            // The film that was named, the time under the right cinema, "Continue": done at once, without asking anyone.
            val m = j.pilot?.takeIf { j.hint == null && j.page == null && !j.picture && !runner.noted }?.next(s)
            // What was named is pressed at once. What merely leads on has to be the best thing on a page that has finished filling up.
            if (m != null && !m.sure && h.quiet < CALM && j.hurried++ < 3) { j.pilot?.undo(); h.calm(CALM, 1100); if (turn > 0) turn--; continue }
            if (m != null) {
                j.where = s.app; j.hurried = 0
                val w = m.wish; Log.i("Tara", "By herself in $here, looked for ${SystemClock.elapsedRealtime() - turnAt} ms: ${m.why}, ${w.toString().take(80)}")
                if (faint && turn == 1) runner.clear()
                if (w is Wish.Done) return j.ends(a.done(w.text, "Checked after ${Say.count(j.steps.toLong(), "step")} in $here"))
                runner.plan(m.why); j.worked = false; val was = j.steps
                val n = step(h, j, w, l, null, false, emptyMap(), "", w); j.pilot?.came(j.worked || w is Wish.Find && j.steps > was && j.log.last().endsWith("on the screen now") || w is Wish.Seats && j.worked)
                if (n is Next.Over) return n.reply
                stuck = 0; before = 0; if (turn > 0 && again++ < 40) turn--
                continue
            }
            // Somebody else's answer takes seconds, and a page that is only just filling up looks different a moment later. So she looks twice before she asks.
            if (j.pilot != null && there == null && j.hint == null && j.page == null && !j.picture && !runner.noted && s.print() != waited) {
                waited = s.print(); val end = SystemClock.elapsedRealtime() + 1300; var new = false; while (!new && SystemClock.elapsedRealtime() < end) { delay(170); h.fresh(); new = h.see()?.scene?.let { it.print() != waited } == true }
                if (new) { if (turn > 0 && again++ < 40) turn--; continue }
            }
            // What is asked for in one breath: she knows what such things are called, and what leads to them, without asking anyone.
            if (there == null && !eyes && !runner.bare && (!far || inside) && !j.lost && j.parts.isEmpty() && j.hint == null && j.page == null && !j.picture && !runner.noted) when (val n = hand(h, j, l, goal, faint && turn == 1)) { null -> Unit; is Next.Over -> return n.reply; else -> { before = 0; if (turn > 0 && again++ < 40) turn--; continue } }
            // It isn't on this page and not on her map either. What sits in the menus of an app she finds herself, faster than anybody could answer. Without FreeAI she looks further.
            if (there == null && !eyes && !runner.bare && !far && j.lost && !j.hunted && !j.show && j.write == null && j.parts.isEmpty() && j.hint == null && j.page == null && !j.picture && !runner.noted && !h.home(s.app) && goal.split(' ').size <= 9 && !STANDING.containsMatchIn(Names.plain(goal))) {
                val alone = talk.link == null || !talk.online(); j.hunted = true
                if (alone && !s.clips || INNER.containsMatchIn(Names.plain(goal))) if (hunt(h, j, goal, s.app, if (alone) 16 else 6, if (alone) 32_000 else 6_500)) { j.lost = false; before = 0; if (turn > 0) turn--; continue } else { h.calm(60, 900); if (turn > 0) turn--; continue }
            }
            // "Go to reels and like it": every part that is plainly written on a button is pressed at once. The rest is for FreeAI, which then knows what is done already.
            val part = j.parts.firstOrNull()?.takeIf { j.hint == null && j.page == null && !j.picture && !runner.noted }
            if (part != null) {
                val hit = dev.tara.engine.Here.direct(part, s) ?: dev.tara.engine.Here.nth(part)?.takeIf { s.find(it) is Found.One }
                val mark = if (hit != null) null else finger(part, s)?.takeIf { it.there && it.sure > .85f }
                val own = if (hit != null) null else (if (s.clips) dev.tara.engine.Here.clip(part)?.let { Act.Scroll(it) } else null) ?: Tara.mind.value.reader.read(part).let { r -> r.acts.singleOrNull()?.takeIf { r.local && r.sure && r.gap == null && (it is Act.Scroll || it is Act.Press || it is Act.Media || it is Act.Zoom) } }
                if (mark != null) { j.where = s.app; j.waited = 0; if (faint && turn == 1) runner.clear(); Log.i("Tara", "By herself in $here: $part is “${mark.label.take(40)}”, ${(mark.sure * 100).toInt()}% sure"); j.worked = false; val n = step(h, j, Wish.Tap(mark.node.at, null), l, null, false, emptyMap(), ""); if (n is Next.Over) return n.reply
                    if (j.worked) { j.parts.removeFirst(); if (j.parts.isEmpty()) return j.ends(a.done(j.told.ifBlank { "Done" }, "In $here")) } else j.parts.clear(); before = 0; if (turn > 0 && again++ < 40) turn--; continue }
                if (hit != null || own != null) {
                    j.where = s.app; j.waited = 0; if (faint && turn == 1) runner.clear(); Log.i("Tara", "By herself in $here: $part"); j.worked = false
                    if (hit != null) { val n = step(h, j, Wish.Tap(null, hit), l, null, false, emptyMap(), ""); if (n is Next.Over) return n.reply }
                    else { val o = runner.does(own!!, By.VOICE); j.steps++; j.worked = o.status == Status.DONE; j.told = o.big; j.log += "$part: ${o.big}"; runner.step(o.big.take(50), j.worked) }
                    if (j.worked) { j.parts.removeFirst(); if (j.parts.isEmpty()) return j.ends(a.done(j.told.ifBlank { "Done" }, "In $here")) } else j.parts.clear()
                    before = 0; if (turn > 0 && again++ < 40) turn--; continue
                }
                // A page that has only just opened doesn't always show everything at once.
                if (j.waited++ < 4) { delay(200); h.fresh(); turn--; continue } else j.parts.clear()
            }
            // An answer takes seconds. It should be about the whole page, and not about the half of it that was quicker.
            if (h.quiet < 240 && there == null && j.hurried++ < 4) { h.calm(240, 1200); if (turn > 0) turn--; continue }
            j.hurried = 0
            // From here on somebody else has to think. That takes a connection, and their yes to what is sent.
            if (talk.link == null) return j.ends(a.needs(dev.tara.app.data.Need.MODEL, if (j.behind > 0) "She looked behind ${Say.count(j.behind.toLong(), "button")} here and didn’t find it. With FreeAI connected she can think it through" else if (j.steps == 0) "Connect FreeAI once and Tara can do this" else "The first part is done. For the rest she needs FreeAI"))
            if (!j.may) { if (!allow(About.SCREEN, "The text of each screen while it works")) return j.ends(Outcome(a, Status.STOPPED, "Left as it was", null)); j.may = true }
            // Where Android has no words for the screen, only a picture tells what is there.
            val shot: Photo? = if ((eyes || j.picture || s.thin) && h.eyes.able && talk.sees && allow(About.PICTURE, "A small picture of the screen, with anything private painted over")) h.eyes.still(1500) else null
            j.picture = false
            val print = s.print() * 31 + (shot?.let { p -> withContext(Dispatchers.Default) { p.pixels(4).digest(18, 40).map { it / 12 }.hashCode() } } ?: 0)
            if (print == before) stuck++ else stuck = 0
            before = print
            if (stuck >= 5) return j.ends(a.no("Tara got stuck in $here after ${Say.count(j.steps.toLong(), "step")}."))
            if (stuck >= 2 && shot == null) j.hint = (j.hint ?: "Nothing has changed for $stuck turns.") + " Try something different" + (if (h.eyes.able && talk.sees) ", or look." else ".")
            val image = shot?.let { p -> withContext(Dispatchers.Default) { h.eyes.small(p, s) } }
            val page = j.page; j.page = null; val hint = j.hint; j.hint = null
            // Coming back to a page after another one: what is new on it usually says whether the goal is reached.
            val here0 = SystemClock.elapsedRealtime()
            val past = j.visits.indexOfLast { it.scene.same(s) }.takeIf { it >= 0 && j.visits.drop(it + 1).any { v -> !v.scene.same(s) } }?.let { j.visits[it] }
            val since = past?.let { s.since(it.scene) }
            j.where = s.app
            val visit = Visit(s); j.visits += visit; while (j.visits.size > 30) j.visits.removeAt(0)
            for (x in runner.heard()) { j.log += "the owner just said: \"$x\""; j.added += shield.hide(x); stuck = 0; j.pilot = null }
            val lines = j.brain.work(Brain.Turn(shield.hide(goal), here, s.brief(goal = goal).map { (n, t) -> n to shield.hide(t) }, j.log.map(shield::hide), j.facts.map(shield::hide), s.keyboard, image, page?.let(shield::hide), if (there == null) known(s, shield) else store.prefs.value.know, hint, since?.map(shield::hide), s.scrolls, cursor = h.writing && s.nodes.none { it.editable && s.visible(it) }, added = j.added, far = far, now = java.time.LocalDateTime.now(), hall = dev.tara.engine.play.SeatList.read(s).ifEmpty { null }?.let(dev.tara.engine.play.SeatList::tell),
                apps = if (turn == 1) Tara.apps.list.value.map { it.label } else emptyList(), overheard = faint && turn == 1, sight = if (there != null) Brain.Sight.NONE else seeing(), seats = SELLS.containsMatchIn(s.app) && h.eyes.able && (s.words.size < 60 || dev.tara.engine.play.SeatList.read(s).isNotEmpty()), spoken = runner.live.value?.voice != false, before = lately.map(shield::hide)))
            var told = false
            var arrived = false
            // She keeps watching while the model thinks. When something new comes up, the answer would be about a screen that is gone, so she looks again instead.
            val used = lead?.takeIf { turn == 1 && image == null && j.log.isEmpty() && it.print == s.print() }; if (turn == 1 && lead != null && used == null) lead.said.cancel()
            val said = coroutineScope { val asked = async { used?.said?.await()?.takeIf { it is Said.Words }?.also { Log.i("Tara", "Had a head start of ${SystemClock.elapsedRealtime() - lead!!.at} ms") } ?: talk.ask(lines, 700, goal, if (image != null) "What $here showed, with a picture" else "What $here showed", work = true, heat = if (stuck > 0) .5 else .1) { raw ->
                if (!told) Regex("(?i)^\\W*(?:plan|state)\\W*:\\s*(.+?)\\n").find(Brain.clean(raw, open = true))?.let { m -> told = true; runner.plan(shield.reveal(m.groupValues[1])) }
            } }
                val watch = async {
                    var new = 0; val since = SystemClock.elapsedRealtime(); var told = false
                    while (true) {
                        // FreeAI is free for everyone, and at some hours that shows. Nobody has to sit and wait for it.
                        if (!told && there == null && SystemClock.elapsedRealtime() - since > 8000) { told = true; runner.saying("${talk.name} is busy. Say what to press") }
                        delay(if (there != null) 500 else 380)
                        if (there?.invoke() == true) { arrived = true; break }
                        // An answer that doesn't know their latest words is of no use any more.
                        if (runner.noted) break
                        if (shot != null) continue
                        val n = h.see()?.scene?.let(s::news) ?: continue
                        if (n.startsWith("a new screen") || n.startsWith("now in")) { if (++new >= 2) break } else new = 0
                    }
                }
                select<Said?> { asked.onAwait { watch.cancel(); it }; watch.onAwait { asked.cancel(); null } }
            }
            if (arrived) return j.ends(a.done("Ready", null))
            if (said == null && runner.noted) { Log.i("Tara", "Turn $turn in $here: they said something new, thinking again"); turn--; continue }
            if (said == null) { Log.i("Tara", "Turn $turn in $here: a new screen came up, looking again"); j.log += "a new screen came up by itself"; stuck = 0
                // What wasn't there while the page was loading may be there now, and then nobody has to be asked.
                if (j.anew++ < 4) j.lost = false; if (turn > 0 && again++ < 12) turn--; continue }
            if (said is Said.Failed) return j.ends(a.no(talk.explain(said.trouble)))
            if (faint && turn == 1) { if (Regex("(?i)^\\W*(?:state\\W.*\\n)?\\W*ignore\\b").containsMatchIn(Brain.clean((said as Said.Words).text))) { Log.i("Tara", "Not for her after all"); return Reply.Nothing }; runner.clear() }
            val (wishes, words) = j.brain.hear(shield.reveal((said as Said.Words).text), true)
            Log.i("Tara", "Turn $turn in $here, looked for ${here0 - turnAt} ms, ${said.ms} ms${if (image != null) " with a picture" else ""}: ${said.text.replace("\n", " / ").take(260)}")
            // Something with several parts, or an errand, always gets another look, whatever the model says about it.
            val last = wishes.firstNotNullOfOrNull { it as? Wish.Then }?.takeIf { it.text.isNotBlank() || small && !dev.tara.engine.Here.errand(goal) && !PARTS.containsMatchIn(goal) }
            val does = wishes.filter { it !is Wish.Plan && it !is Wish.Then && it !is Wish.Ahead && !(it is Wish.Keep && it.fact.isBlank()) }
            wishes.firstNotNullOfOrNull { it as? Wish.Plan }?.let { runner.plan(it.text); j.state = it.text }
            if (does.isEmpty()) { odd++; j.hint = "No command came. Reply with commands from the list."; if (odd >= 4) return j.ends(if (words.length > 20 && Brain.asking(goal)) a.done(words, "$here said so") else a.no("Tara got stuck in $here.")); continue }
            // Every target is remembered by what it is before the first step can move it.
            val marks = does.flatMap { w -> when (w) { is Wish.Tap -> listOf(w.at to w.label); is Wish.Type -> listOf(w.at to null); is Wish.Slide -> listOf(w.at to null); is Wish.Drag -> listOf(w.from to null, w.to to null); else -> emptyList() } }.mapNotNull { (n, words) -> n?.let { s.pick(it, words) }?.let { n to s.mark(it) } }.toMap()
            // The screen may have moved on while the model was thinking. Then every target is looked up afresh, and one that is gone is left alone.
            var acted = h.see()?.scene?.print() != s.print()
            if (acted) Log.i("Tara", "The screen changed while thinking")
            // The same thing in the same place again, with nothing new to show for it, is a circle.
            val key = does.firstOrNull { it !is Wish.Keep }?.let { w -> when (w) { is Wish.Tap -> "tap " + (w.at?.let { n -> s.nodes.getOrNull(n)?.let(s::name) } ?: w.label); is Wish.Type -> "type ${w.text}"; is Wish.Open -> "open ${w.app}"; is Wish.Find -> "find ${w.label}"; else -> null } }
            if (key != null) {
                if (past != null && since!!.isEmpty() && j.visits.any { v -> v !== visit && v.scene.same(s) && key in v.did }) {
                    j.circles++
                    Log.i("Tara", "Going round in circles with: $key")
                    if (j.circles >= 4) return j.ends(a.no("Tara kept coming back to the same place in $here after ${Say.count(j.steps.toLong(), "step")}."))
                    j.hint = "You already did \"${key.take(60)}\" on this very screen, and it led back here with nothing new. If this screen shows that the goal is reached, reply done:. If not, do something else."
                    continue
                }
                visit.did += key
                // Pressing the same thing a third time has never helped anyone.
                val n = (j.tries[key] ?: 0) + 1; j.tries[key] = n
                if (key.startsWith("tap") && n >= 3) {
                    if (small || n >= 5) return j.ends(a.no("Tara tried ${key.removePrefix("tap ").substringBefore('\n').take(40).ifBlank { null }?.let { "“$it”" } ?: "a button without a name"} and it didn't do that."))
                    j.hint = "You pressed \"${key.removePrefix("tap ").take(50)}\" ${n - 1} times already and the goal isn't reached. Do it another way."; continue
                }
                if (since?.isNotEmpty() == true) j.circles = 0
            }
            var did = 0
            if (does.first().let { it !is Wish.Done }) runner.seems(null)
            for (w in does.take(10)) {
                runner.breathe(); j.worked = false; did++
                when (val n = step(h, j, w, l!!, shot, acted, marks, words, does.first())) {
                    Next.More -> { if (w is Wish.Odd) odd++ else odd = 0; if (w !is Wish.Keep) acted = true }
                    Next.Again -> { if (w is Wish.Odd) odd++; break }
                    is Next.Over -> return n.reply
                }
            }
            if (odd >= 5) return j.ends(a.no("${talk.name} couldn't work out what to do in $here."))
            // What had to be pressed on the next screens was clear already. As long as exactly that shows up, nobody has to be asked.
            val ahead = wishes.firstNotNullOfOrNull { it as? Wish.Ahead }?.words.orEmpty()
            if (did == does.size && j.worked) for (x in ahead) { if (runner.noted || !onward(h, j, x)) break }
            // One small thing was asked for and one thing was done. It looks finished, and whoever asked doesn't have to wait until she has made sure.
            if (small && last == null && ahead.isEmpty() && turn == 1 && did == does.size && j.worked && does.any { it is Wish.Tap || it is Wish.Type || it is Wish.Do || it is Wish.Slide } && !dev.tara.engine.Here.errand(goal) && !PARTS.containsMatchIn(goal)) runner.seems(j.told.ifBlank { null })
            // It was all they asked for, and something visibly came of it. Another look would only cost time.
            if (last != null && did == does.size && j.worked && !shut(h)) { val now = h.see()?.scene; val proof = now?.let { proof(j, last.text.ifBlank { j.told }, it) }
                if (proof?.verdict == dev.tara.engine.Proof.Verdict.DENIED && j.denied++ < 2) { Log.i("Tara", "Not believed: “${last.text.take(80)}”, because ${proof.why}"); j.log += "it isn't done: ${proof.why}"; j.hint = "It isn't done yet: ${proof.why}."; continue }
                if (small && j.steps == 1 && turn == 1) j.reflex?.let(runner::reflect); return j.ends(a.done(last.text.ifBlank { j.told }.ifBlank { "Done" }, "In $here")) }
        }
        return j.ends(a.no("Tara stopped after ${Say.count(j.steps.toLong(), "step")} without finishing."))
    }

    /** Back to the front door of an app, because what it shows is about something else. */
    private suspend fun afresh(h: Hands, j: Job, id: String, want: String) {
        val name = Tara.apps.label(id); val c = Tara.apps.launcher(id)?.component ?: return
        Log.i("Tara", "$name is in the middle of something else, so she starts it afresh for $want")
        if (Door.open(android.content.Intent.makeRestartActivityTask(c), name) == Door.Went.OPENED) { h.settle(500, 2500); h.comes(id, 6000); h.settle(300, 4000); j.log += "started $name afresh" }
    }

    /** Whether the page has to do with [want]: every telling word of it can be read there. */
    private fun about(s: Scene, want: String): Boolean {
        val said = s.nodes.filter { s.visible(it) && !it.editable }.joinToString(" ") { Names.plain(it.text.ifBlank { it.hint }) }.split(' ').toSet()
        return Names.plain(want).split(' ').filter { it.length > 2 }.ifEmpty { listOf(Names.plain(want)) }.all { w -> w in said || said.any { it.length > 4 && w.length > 4 && Names.distance(it, w, 1) <= 1 } }
    }

    // ---- By herself ----

    private fun finger(words: String, s: Scene, done: (String) -> Boolean = { false }): dev.tara.engine.Finger.Pick? {
        val t = SystemClock.elapsedRealtime(); val p = runCatching { dev.tara.engine.Finger.own?.pick(words, s)?.let { dev.tara.engine.Finger.honest(words, it, store.prefs.value.link != null && talk.online()) }
            // The tab she is on already leads nowhere. Unless it is called what was asked for, that isn't it.
            ?.takeIf { !(it.there && s.touchable(it.node).selected && dev.tara.engine.Here.word(words, it.label) == 0f) } }.onFailure { Log.w("Tara", "The model on the phone failed", it) }.getOrNull()
        // In the settings it helps to know what phones call the things people ask for.
        if (dev.tara.engine.Signpost.settings(s.app)) dev.tara.engine.Signpost.pick(words, s, done)?.let { q -> if (q.sure > .9f || p == null || p.sure < .85f) { Log.i("Tara", "Phones call it “${q.label.take(50)}”"); return q } }
        Log.i("Tara", "On the phone in ${SystemClock.elapsedRealtime() - t} ms: “${words.take(50)}” is ${p?.let { (if (it.there) "" else "on the way ") + "“${it.label.take(40)}”, ${(it.sure * 100).toInt()}%" } ?: "not here"}"); return p
    }

    /**
     * One step that the model on the phone is sure of: the thing itself, the way to it, or the words that go into the box
     * that has opened. Null when it isn't sure, and then somebody who can think has to look.
     */
    private suspend fun hand(h: Hands, j: Job, l: Look, goal: String, faint: Boolean): Next? {
        val s = l.scene; val here = Tara.apps.label(s.app); val goal = goal.replace(Regex("(?i)\\s+(?:in|on|from|inside|within)\\s+(?:the |my )?${Regex.escape(here)}(?: app)?$"), "").ifBlank { goal }; val x = Tara.mind.value.weave.parts(goal).singleOrNull(); val say = x?.get(dev.tara.engine.Sort.TEXT)
        if (goal.split(' ').size > 22) { j.lost = true; return null }
        j.write?.let { words ->
            // "Comment nice picture": the box is open now, and what is left is to write that and send it off.
            val box = s.nodes.firstOrNull { it.editable && it.focused && !it.password && s.visible(it) } ?: s.nodes.filter { it.editable && !it.password && s.visible(it) && it != s.searchBox }.maxByOrNull { it.box.bottom }
            if (box == null) { if (j.waited++ < 6) { delay(150); h.fresh(); return Next.Again }; j.write = null; j.lost = true; return null }
            j.waited = 0; j.write = null; j.worked = false; val n = step(h, j, Wish.Type(box.at, words), l, null, false, emptyMap(), ""); if (n is Next.Over) return n
            if (!j.worked) { j.lost = true; return Next.Again }
            h.calm(120, 1200); val now = h.see() ?: return Next.Again
            val send = now.scene.nodes.filter { now.scene.visible(it) && it.enabled && now.scene.touchable(it).clickable && Guard.isFinal(now.scene.name(it)) }.distinctBy { now.scene.touchable(it).at }.singleOrNull() ?: run { j.lost = true; return Next.Again }
            j.worked = false; val m = step(h, j, Wish.Tap(send.at, null), now, null, false, emptyMap(), ""); if (m is Next.Over) return m
            return Next.Over(j.ends(j.a.done(j.told.ifBlank { "Done" }, "In $here")))
        }
        // "Search for wings of fire": the box is found, the words go in, and that is it. Nobody has to think about that.
        val q = if (j.show || j.sought > 3) null else dev.tara.engine.Here.query(goal)
        if (q != null) {
            val (box, glass) = dev.tara.engine.Here.seeker(s, j.sought > 0)
            // A touch first: some boxes are only the picture of one, and only then the real one opens.
            if (box != null && !box.focused && j.sought == 0) { j.sought = 1; val m = step(h, j, Wish.Tap(box.at, null), l, null, false, emptyMap(), ""); if (m is Next.Over) return m; h.calm(120, 1200); return Next.Again }
            if (box != null) {
                j.sought += 2; Log.i("Tara", "The search box is “${s.name(box).take(40)}”"); j.worked = false; val n = step(h, j, Wish.Type(box.at, q, enter = true), l, null, false, emptyMap(), ""); if (n is Next.Over) return n
                h.calm(160, 2500); val now = h.see()?.scene
                if (j.worked && now != null && now.nodes.any { now.visible(it) && it.text.contains(q, true) }) return Next.Over(j.ends(j.a.done("Searched for “${q.take(60)}”", "In $here")))
                // Some boxes are only the picture of one, and a touch opens the real one.
                if (j.sought < 4) { val m = step(h, j, Wish.Tap(box.at, null), h.see() ?: l, null, false, emptyMap(), ""); if (m is Next.Over) return m; h.calm(140, 1500); return Next.Again }
                j.lost = true; return Next.Again
            }
            if (glass != null) { j.sought++; Log.i("Tara", "Opens the search with “${s.name(glass).take(40)}”"); val n = step(h, j, Wish.Tap(glass.at, null), l, null, false, emptyMap(), ""); if (n is Next.Over) return n; h.calm(120, 1500); return Next.Again }
            // Nothing to search with yet. The page may still be coming.
            if (j.sought == 0 && j.waited++ < 14) { delay(200); h.fresh(); return Next.Again }
        }
        // The words to be written say nothing about where to press.
        // Whoever only points has time to wait until the page stands still.
        if (j.show) { h.settle(260, 1800); h.fresh(); h.see()?.let { now -> if (now.scene.print() != s.print() && j.calm++ < 4) return Next.Again } }
        val p = finger((if (say != null) goal.replace(say, " ") else goal).trim().ifEmpty { goal }, s) { x -> s.app + Names.plain(x).take(60) in j.pressed0 }
            // It found the name, and the button for it stands beside it.
            ?.let { p -> if (!p.there) p else dev.tara.engine.Here.button(goal, s, p.node)?.let { b -> Log.i("Tara", "Its button is “${s.name(b).take(20)}”"); dev.tara.engine.Finger.Pick(b, p.sure, true, p.label, 0) }
                ?: (if (p.there && dev.tara.engine.Here.flips(goal)) dev.tara.engine.Here.switch(s, p.node) else null)?.let { b -> dev.tara.engine.Finger.Pick(b, p.sure, true, p.label.substringBefore(", "), 0) } ?: p }
            ?.let { p -> if (!j.show || !p.there || s.touchable(p.node).clickable) p else dev.tara.engine.Here.slider(s, p.node)?.let { b -> dev.tara.engine.Finger.Pick(b, p.sure, true, p.label, 0) } ?: p }
            // "Notifications, Notification history": what stands in small letters below a line of the settings is found behind it.
            ?.let { p -> val small = p.label.substringAfter(", ", ""); if (p.there && small.isNotEmpty() && dev.tara.engine.Signpost.settings(s.app) && dev.tara.engine.Here.word(goal, small) >= 1f && dev.tara.engine.Here.word(goal, p.label.substringBefore(", ")) < 1f && !dev.tara.engine.Here.switches(s, p.node)) dev.tara.engine.Finger.Pick(p.node, maxOf(p.sure, .86f), false, p.label, p.twins) else p }
            .let { p ->
                // It isn't on this page. But she knows this app, and sees the pages behind it as well.
                val own = dev.tara.engine.Finger.own; if (own == null || say != null || j.near || p != null && p.there && p.sure >= .8f) return@let p
                val w = map(s.app).takeIf { it.rooms.size > 1 }?.let { m -> runCatching { m.find(goal, s, own) }.getOrNull() } ?: return@let p
                if (!j.show) { if (j.ways++ < 2 && follow(h, j, w, s.app)) return Next.Again; return@let p }
                w.steps.firstOrNull()?.takeIf { map(s.app).where(s)?.n == w.from.n }?.find(s)?.let { n -> dev.tara.engine.Finger.Pick(n, .95f, false, s.name(n), 0) } ?: p
            }
        val key = p?.let { s.app + Names.plain(it.label).take(60) }
        // The title of a page leads nowhere, however well it fits. What does may be further down, and when nobody can be asked for the way she looks for it herself.
        val leads = p != null && (p.there && !j.near || s.touchable(p.node).clickable || p.node.painted || p.node.role == dev.tara.engine.Role.SLIDER || dev.tara.engine.Here.switches(s, p.node))
        // Whoever only points may be less certain than somebody who presses. The person sees where it says "Dark theme", and decides.
        // The title of the page is just what was asked for, and there is nothing to press on it: this is the place.
        if (j.show && p != null && p.there && p.sure >= .6f && p.node.box.y < s.height / 6 && !p.node.painted && p.node.role == dev.tara.engine.Role.TEXT && !s.touchable(p.node).clickable && !dev.tara.engine.Here.switches(s, p.node))
            return Next.Over(j.ends(j.a.done(if (j.trail.size > 1) "That’s how it’s done" else "You’re in the right place", j.trail.joinToString(" › ").ifBlank { p.label.take(60) })))
        // Nobody to ask means that a likely way is better than none. In the settings she knows what things are called.
        val alone = store.prefs.value.link == null; val sets = dev.tara.engine.Signpost.settings(s.app)
        val need = if (j.show && p?.there == true) { if (j.near && !sets) .85f else if (j.near || !alone && !sets) .6f else .38f } else .8f
        // "Ring volume" fits a little, but "Phone ringtone" may stand further down. Before she points at something half certain, she looks at the rest of the page.
        if (j.show && s.scrolls && !j.all && j.trail.size < 3) {
            val fits = p != null && leads && key !in j.pressed0 && p.sure >= (if (p.there) need else if (alone && !j.near) .55f else .84f); val worth = if (fits) p!!.sure + .2f * dev.tara.engine.Here.word(goal, p.label) else 0f
            if (worth > (j.best?.second ?: 0f)) { j.best = p!!.label to worth; j.depth = j.scans }
            if ((j.best?.second ?: 0f) < .85f && (!j.near || j.best != null || j.scans < 1)) {
                if (j.scans < (if (j.near || !sets) 2 else 6)) {
                    j.scans++; runner.saying("Looking for the way")
                    if (h.closely { h.does(Act.Scroll(dev.tara.engine.Way.DOWN)) }.status == Status.DONE) { h.settle(140, 900); return Next.Again }
                    j.scans--
                }
                j.all = true
                if (j.best != null && j.depth < j.scans) { repeat(j.scans - j.depth) { h.closely { h.does(Act.Scroll(dev.tara.engine.Way.UP)) }; h.settle(120, 700) }; return Next.Again }
            }
        }
        // The person has pressed something that fits, and a new page came up. The lesson goes on for as long as there is something on it that fits as well.
        if (j.near && (p == null || !leads || p.sure < (if (p.there) need else .84f) || key in j.pressed0)) {
            return Next.Over(j.ends(j.a.done("That’s how it’s done", j.trail.joinToString(" › "))))
        }
        if ((p == null || !leads || p.sure < need || key in j.pressed0) && (j.show && !j.all || store.prefs.value.link == null) && s.scrolls && j.scans < 6) {
            j.scans++; runner.saying("Looking for the way"); if (h.closely { h.does(Act.Scroll(dev.tara.engine.Way.DOWN)) }.status == Status.DONE) { h.settle(140, 900); return Next.Again }
        }
        if (!leads) { j.lost = true; return null }
        // Words that take no touch are only pressed when nothing else could be meant.
        if (p != null && !s.touchable(p.node).let { it.clickable || it.editable } && !j.show && p.sure < .95f) { j.lost = true; return null }
        if (p == null || p.sure < (if (p.there) need else if (j.show && alone) .55f else if (ANY.containsMatchIn(p.label)) .92f else .84f) || key in j.pressed0 || j.byHand >= 5 || !p.there && s.nodes.none { it.at == p.node.at && it.enabled }) { j.lost = true; return null }
        if (faint && p.sure < .93f) { j.lost = true; return null }
        // Three times "Add", and nobody said which: that takes someone who looks at what stands beside them.
        if (p.twins > 0 && !POINTS.containsMatchIn(Names.plain(goal))) { j.lost = true; return null }
        if (faint) runner.clear()
        // "Turn it on" while it is on already: pressing would switch it off.
        val lever = !j.show && p.there && dev.tara.engine.Here.flips(goal)
        if (lever) dev.tara.engine.Proof.of(goal, "", s).takeIf { it.verdict == dev.tara.engine.Proof.Verdict.SEEN && it.why.isNotEmpty() }?.let { return Next.Over(j.ends(j.a.done(it.why.replaceFirstChar(Char::uppercaseChar), if (j.levers == 0) "It was like that already" else "In $here"))) }
        if (p.there) aimed += key!!; j.pressed0 += key!!; j.byHand++; j.scans = 0; j.where = s.app; j.worked = false; runner.plan(if (j.show) "She points, you press" else if (p.there) p.label.take(50) else "Going there through ${p.label.take(40)}")
        val then = android.os.SystemClock.uptimeMillis(); val n = step(h, j, Wish.Tap(p.node.at, null), l, null, false, emptyMap(), ""); if (n is Next.Over) return n
        // It was the right button, and the app itself says that it can't be done.
        if (p.there && !j.show) h.told(then)?.takeIf(dev.tara.engine.Guard::refuses)?.let { w -> return Next.Over(j.ends(j.a.no("$here says: “$w”"))) }
        if (j.show) {
            j.best = null; j.depth = 0; j.all = false
            // They went another way. That isn't the lesson done: the same button may be shown again, from wherever they are now.
            if (j.stray) { j.pressed0 -= key; j.byHand--; if (++j.strays > 3) return Next.Over(j.ends(j.a.no("You went another way. Ask again whenever you like."))); h.settle(200, 1800); return Next.Again }
        }
        // It is only done when the switch says so. A slow one gets a moment, and one that didn't take the press gets another.
        if (lever && j.worked) {
            j.levers++; var seen = h.see()?.scene?.let { dev.tara.engine.Proof.of(goal, "", it) }; val until = SystemClock.elapsedRealtime() + 1500
            while (seen?.verdict == dev.tara.engine.Proof.Verdict.DENIED && SystemClock.elapsedRealtime() < until) { delay(120); h.fresh(); seen = h.see()?.scene?.let { dev.tara.engine.Proof.of(goal, "", it) } }
            if (seen?.verdict == dev.tara.engine.Proof.Verdict.SEEN && seen.why.isNotEmpty()) return Next.Over(j.ends(j.a.done(seen.why.replaceFirstChar(Char::uppercaseChar), "In $here")))
            if (seen?.verdict == dev.tara.engine.Proof.Verdict.DENIED) { Log.i("Tara", "Pressed, and ${seen.why}"); if (j.levers < 3) { j.pressed0 -= key; return Next.Again }; return Next.Over(j.ends(j.a.no("She pressed it, but ${seen.why}."))) }
        }
        // "Display" has dark mode in it, but it isn't dark until a switch was pressed.
        if (!p.there || j.worked && dev.tara.engine.Here.flips(goal) && !dev.tara.engine.Here.switches(s, p.node) && j.byHand < 5) { if (!j.worked) j.lost = true; h.calm(130, 1800); return Next.Again }
        if (j.show) { if (j.worked && !dev.tara.engine.Here.switches(s, p.node) && j.trail.size < 7) { j.near = true; h.settle(200, 1800); return Next.Again }; return Next.Over(j.ends(j.a.done("That’s how it’s done", j.trail.joinToString(" › ")))) }
        if (say != null) { j.write = say; h.calm(110, 1500); return Next.Again }
        if (!j.worked && p.node.role != dev.tara.engine.Role.SWITCH && !p.node.selected) {
            // A heart that only changes its colour says nothing about it. When it was certainly the right button, it has been pressed, and that is all anybody asked for.
            if (p.sure >= .93f && s.touchable(p.node).clickable) return Next.Over(j.ends(j.a.done(j.told.ifBlank { p.label.take(60) }, "In $here. Nothing else on the screen changed")))
            j.lost = true; return Next.Again
        }
        return Next.Over(j.ends(j.a.done(j.told.ifBlank { p.label.take(60) }, "In $here")))
    }

    /** Presses what was expected to come, as soon as exactly that can be seen and stands still. False when something else came. */
    private suspend fun onward(h: Hands, j: Job, words: String): Boolean {
        val start = SystemClock.elapsedRealtime(); val want = Names.plain(words); var at: dev.tara.engine.Box? = null
        while (SystemClock.elapsedRealtime() - start < 2400 && !runner.noted) {
            runner.breathe(); val l = h.see(); val s = l?.scene
            val hit = (s?.find(words) as? Found.One)?.node?.takeIf { n -> Names.plain(s.name(n)).let { it == want || it.startsWith("$want ") && want.length > 5 } && n.enabled && j.tries["tap " + s.name(n)] == null }
            if (hit != null && !Guard.isFinal(s.name(hit)) && !Guard.spends(s.name(hit), s.app) && !Scene.advert(s.name(hit))) {
                if (hit.box == at) {
                    if (shut(h)) return false
                    j.tries["tap " + s.name(hit)] = 1; j.worked = false
                    Log.i("Tara", "As expected after ${SystemClock.elapsedRealtime() - start} ms: ${s.name(hit).take(50)}")
                    step(h, j, Wish.Tap(hit.at, null), l, null, false, emptyMap(), "")
                    return j.worked
                }
                at = hit.box; delay(70)
            } else { at = null; delay(110) }
        }
        Log.i("Tara", "“$words” didn't come up, so she looks again"); return false
    }

    // ---- Things only the person does ----

    private fun shut(h: Hands): Boolean { val l = h.look() ?: return false; return aside(h, l) != null }
    /** Why this screen is none of Tara's business, or null. */
    private fun aside(h: Hands, l: Look): String? = if (l.scene.app in FORBIDDEN) "Android is asking you something. Answer it yourself and Tara goes on." else l.scene.offLimits()?.let { "This part is private, so it's yours. Tara goes on when you're through." }

    /** Holds what is claimed against everything that could be seen during this job. */
    private fun proof(j: Job, text: String, s: Scene) = runCatching { dev.tara.engine.Proof.of(j.goal, text, s, j.visits.takeLast(14).flatMap { it.scene.words } + j.facts + j.log.takeLast(12)) }.getOrElse { dev.tara.engine.Proof.Found(dev.tara.engine.Proof.Verdict.OPEN) }

    // ---- One step ----

    private suspend fun step(h: Hands, j: Job, w: Wish, seen: Look, shot: Photo?, moved: Boolean, marks: Map<Int, Mark>, words: String, first: Wish? = null): Next {
        val a = j.a
        val now = if (moved) h.see() ?: return Next.Again else seen
        val s = now.scene
        val here = Tara.apps.label(s.app)
        /** The item the model meant, on the screen as it is this instant. */
        fun find(at: Int?, label: String?): Node? = when {
            !moved -> s.pick(at, label)
            // A banner that turns or a clock that ticks changes the page, but not the button that was meant.
            at != null && seen.scene.app == s.app && seen.scene.pick(at, label)?.let { s.still(it) } != null -> s.still(seen.scene.pick(at, label)!!)
            at != null && at in marks -> (s.locate(marks.getValue(at)) as? Found.One)?.node
            else -> s.pick(null, label)
        }
        /** Notes what a step did, for the model and for the list of steps on the screen. */
        suspend fun note(what: String, o: Outcome, tell: String, touch: SkillStep? = null): Next {
            j.steps++
            // In a rehearsal nothing changes after a press, so there is nothing to look for.
            if (o.big.startsWith("Would press ")) return Next.Over(j.ends(o))
            val after = h.see()?.let { l -> if (o.status != Status.FAILED && dev.tara.engine.play.TickEye.rows(s).isNotEmpty()) ticked(h, l) else l }?.scene
            val news = if (o.status == Status.FAILED) o.small ?: o.big else if (after == null) "" else s.news(after) { Tara.apps.label(it) }.let { if (it == "nothing changed") "pressed, no words changed" else it }
            j.log += what + (if (news.isBlank()) "" else ": $news")
            runner.step(tell, o.status != Status.FAILED); j.told = tell
            j.worked = o.status != Status.FAILED && o.small?.startsWith("Nothing on the screen") != true && (after == null || after.print() != s.print() || touch == null)
            if (touch != null && (o.status == Status.DONE || o.status == Status.SENT)) j.lesson += Act.Touch(touch)
            // After something new opened, the rest of the list was written for a screen that is gone.
            return if (o.status == Status.FAILED || news.startsWith("a new screen") || news.startsWith("now in")) Next.Again else Next.More
        }
        /** Money is the person's. The model is told so, and gets one chance to finish without it. */
        fun yours(name: String): Next { j.kept++; j.log += "\"$name\" was left alone, because only the owner may press it"; runner.step("Left “${name.take(30)}” for you", true); return if (j.kept >= 2) Next.Over(j.ends(a.done("Ready for you", "“$name” is yours to press in $here"))) else { j.hint = "Only the owner may press \"$name\". If that is all that's left, reply done: and say what is ready."; Next.Again } }

        return when (w) {
            is Wish.Plan, is Wish.Reached -> Next.More
            is Wish.Keep -> { if (w.fact.isNotBlank()) j.facts += w.fact.take(300); Next.More }
            is Wish.Done -> {
                // Saying "done" in the same breath as a tap proves nothing. It counts after a look at what the tap did.
                if (w !== first) return Next.Again
                // Finished without a word. What was found or done is the whole point, so it is asked for once.
                if (w.text.isBlank() && words.isBlank() && !j.pressed) { j.pressed = true; j.hint = "The owner has to be told. Reply done: and then, in one sentence, what was done or found, with the numbers or names they asked for."; return Next.Again }
                val text = w.text.ifBlank { words }.ifBlank { j.state }.ifBlank { "Done" }; val proof = proof(j, text, s)
                // It says "done", and the screen says otherwise. The screen is right.
                if (proof.verdict == dev.tara.engine.Proof.Verdict.DENIED) {
                    Log.i("Tara", "Not believed: “${text.take(80)}”, because ${proof.why}"); runner.seems(null)
                    if (j.denied++ < 2) { j.log += "you said it was done, but ${proof.why}"; j.hint = "That isn't true yet: ${proof.why}. Go on until the screen shows it, or reply fail: and why it can't be done."; return Next.Again }
                    return Next.Over(j.ends(a.no("She couldn’t finish it: ${proof.why}.")))
                }
                val count = Say.count((Tara.runner.live.value?.steps?.size?.takeIf { it > 0 } ?: j.steps).toLong(), "step")
                Next.Over(j.ends(a.done(text, if (j.steps == 0) "Read from $here" else if (proof.verdict == dev.tara.engine.Proof.Verdict.SEEN) proof.why.ifBlank { "Checked after $count in $here" } else proof.why.ifBlank { null }?.let { "$it, so take a look" } ?: "After $count in $here")))
            }
            is Wish.Fail -> Next.Over(j.ends(a.no(w.text.ifBlank { "It couldn't be done in $here." })))
            is Wish.Ask -> { val said = runner.inquire(w.question.ifBlank { "What should Tara know?" }) ?: return Next.Over(j.ends(Outcome(a, Status.STOPPED, "Stopped there", w.question))); j.log += "asked the owner \"${w.question}\" and they said \"$said\""; j.facts += "The owner said: $said"; if (!runner.agent.secret.value) store.answered(s.app, w.question, said); Next.Again }
            is Wish.Look -> { j.picture = true; if (!h.eyes.able || !talk.sees) j.hint = "There is no picture. Work with the items" + (if (seeing() == Brain.Sight.LENS) ", or ask about it with look: QUESTION." else "."); Next.Again }
            is Wish.Choose -> {
                val said = runner.ask(p = dev.tara.app.data.Pick(w.ask, w.of.map { dev.tara.app.data.Row(it.second, it.third) }, "None of these")); if (said === Runner.NEWS) return Next.Again
                val i = said as? Int ?: -1; val (at, label, under) = w.of.getOrNull(i) ?: return Next.Over(j.ends(Outcome(a, Status.STOPPED, "Left it there", "Nothing was chosen, and the page in $here is still open")))
                j.pilot?.chose("time", label, under); j.log += "the owner chose \"$label\""; j.facts += "The owner wants $label"; val now2 = h.see() ?: return Next.Again
                // The page may have moved while somebody was thinking about it.
                val n = now2.scene.nodes.getOrNull(at)?.takeIf { now2.scene.name(it).replace('\n', ' ').trim() == label } ?: return Next.Again
                return step(h, j, Wish.Tap(n.at, null), now2, null, false, emptyMap(), words, first)
            }
            is Wish.Seats -> {
                runner.saying("Looking for ${if (w.n == 1) "a good seat" else "${w.n} seats together"}")
                // The map often waits behind a button on the page that asks how many.
                if (dev.tara.engine.play.SeatList.read(s).isEmpty()) s.nodes.firstOrNull { s.visible(it) && it.clickable && it.enabled && Regex("(?i)^(?:select|choose|pick|view|book) seats?$|^proceed to (?:select )?seats?$").matches(s.name(it).trim()) }?.let { b ->
                    h.closely { h.tap(a, now, b, false) }; h.settle(300, 3000); j.steps++; j.log += "tap \"${s.name(b)}\""; runner.step("Tapped ${s.name(b)}", true)
                    val end = SystemClock.elapsedRealtime() + 5000; while (SystemClock.elapsedRealtime() < end && h.see()?.scene?.let { dev.tara.engine.play.SeatList.read(it).isEmpty() } != false) { delay(200); h.fresh() }
                    val new = h.see()?.takeIf { dev.tara.engine.play.SeatList.read(it.scene).isNotEmpty() }; return if (new != null) step(h, j, w, new, null, false, emptyMap(), words, first) else Next.Again
                }
                if (dev.tara.engine.play.SeatList.read(s).isNotEmpty()) {
                    val (got, why) = h.closely { places(h, w.n, w.where) }; j.steps++; j.blind = true
                    if (got.isEmpty()) { j.log += "seats ${w.n}: ${w.where}: $why"; j.hint = why; runner.step(why.take(60), false); return Next.Again }
                    val what = got.joinToString(", ") { it.name } + listOfNotNull(got[0].kind.ifBlank { null }, got[0].price?.let { "₹$it${if (got.size > 1) " each" else ""}" }).joinToString(" ").let { if (it.isBlank()) "" else " ($it)" }
                    j.log += "chose $what" + (if (why.isBlank()) "" else ". $why"); if (why.isNotBlank()) j.hint = why; j.facts += "The seats chosen are $what"; j.pilot?.seated(got.joinToString(", ") { it.name }, !dev.tara.engine.play.SeatList.together(got)); j.worked = why.isBlank(); j.told = "Chose $what"
                    runner.step(j.told, true); return Next.Again
                }
                val got = h.closely { seats(h, w.n, w.where) }
                j.steps++; j.blind = true
                if (got == null) { j.log += "seats: there is no seat map on this screen, or nothing that suits is free"; j.hint = "No seat map was found here. If this page first asks how many seats, answer that."; runner.step("No seats found", false); return Next.Again }
                j.log += "chose ${got.size} seat${if (got.size == 1) "" else "s"} next to each other in row ${got[0].row + 1} from the top, ${if (w.where.isBlank()) "near the middle" else w.where.take(40)}"; j.worked = true; j.told = "Chose ${if (got.size == 1) "a seat" else "${got.size} seats"}"
                runner.step(j.told, true); Next.Again
            }
            is Wish.Ponder -> {
                if (talk.sees) { j.picture = true; return Next.Again }
                if (seeing() == Brain.Sight.NONE) { j.hint = "Nobody can look at pictures right now. Work with the items."; return Next.Again }
                val (lines, why) = runner.agent.lens(a, h, w.question) ?: return Next.Over(j.ends(Outcome(a, Status.STOPPED, "Left as it was", "Google Lens wasn't asked")))
                j.steps++; j.blind = true; j.log += "asked Google Lens \"${w.question.take(80)}\"" + if (lines.isEmpty()) ": $why" else ", its answer is given as the page"; if (lines.isNotEmpty()) j.page = "Google Lens about the picture on the screen:\n" + lines.joinToString("\n")
                runner.step(if (lines.isEmpty()) "Google Lens found nothing" else "Asked Google Lens", lines.isNotEmpty()); Next.Again
            }
            is Wish.Read -> { runner.saying("Reading the whole page"); j.page = h.closely { h.pages() }; j.log += "read the whole page"; runner.step("Read the page in $here", true); Next.Again }
            is Wish.Wait -> { h.settle(400, w.seconds * 1000); j.log += "waited ${w.seconds} s"; Next.Again }
            is Wish.Work, is Wish.Then, is Wish.Ahead -> Next.Again
            is Wish.Odd -> { j.hint = "\"${w.line.take(60)}\" is not a command. Use the commands exactly as shown."; Next.Again }

            is Wish.Tap -> {
                val n = find(w.at, w.label)
                // Words without a place on this screen are looked for further down the page, and pressed there.
                val said = w.label
                if (n == null && said != null && !moved && s.scrolls) {
                    runner.saying("Looking for ${said.take(40)}")
                    if (h.closely { h.seek(Act.Seek(said)) }.status == Status.DONE) return h.see()?.let { l -> if (l.scene.pick(null, said) != null) step(h, j, Wish.Tap(null, said, w.hold), l, null, false, emptyMap(), words, first) else null } ?: Next.Again
                    missed(j, h, said)
                }
                if (n == null) { j.log += "tap \"${w.label ?: w.at}\": it isn't on the screen"; return Next.Again }
                val name = s.name(n).ifBlank { n.id.replace('_', ' ') }.ifBlank { "this" }
                if (Guard.spends(name, s.app)) return yours(name)
                if (j.show) {
                    val short = Names.short(name.replace('\n', ' ').let { x -> if (x.length > 24 || dev.tara.engine.Signpost.settings(s.app)) x.substringBefore(", ") else x }.ifBlank { w.label ?: "this" }, 30)
                    // Nobody sees the words "More options". They see three dots.
                    val dots = DOTS.containsMatchIn(name) && n.text.isBlank() || DOTS.matches(name)
                    runner.saying(if (dots) "Tap the three dots" else "${if (n.role == dev.tara.engine.Role.SLIDER) "Slide" else if (w.hold) "Hold" else "Tap"} “$short”"); if (j.trail.isEmpty()) j.trail += here
                    val o = h.closely { h.lead(a, now, n, short) { runner.noted } }; if (o.status == Status.FAILED) return Next.Over(j.ends(o)); j.stray = o.big.startsWith("You pressed something"); if (o.big.startsWith("You tapped")) j.trail += if (dots) "⋮" else short
                    return note("the owner was shown \"${name.take(50)}\" and pressed it", o, o.big)
                }
                // Where someone is, a permission, an agreement: she asks once for each app, and remembers the answer.
                if (Guard.yields(name, s) && Names.plain(name) !in Names.plain(j.goal)) {
                    val had = store.answers.value.lastOrNull { it.app == s.app && it.ask == "may:$name" }?.said
                    val may = if (had != null) had == "yes" else runner.confirm(dev.tara.app.run.Check(a, "“${name.take(40)}” in $here?", "$here asks for this. Tara never decides it for you.", "Yes, press it")).also { if (!runner.agent.secret.value) store.answered(s.app, "may:$name", if (it) "yes" else "no") }
                    if (!may) { j.log += "the owner doesn't want \"$name\" pressed"; j.hint = "The owner said no to \"$name\". Take \"Not now\", \"Skip\" or another way, or reply fail: if it can't be done without."; return Next.Again }
                    j.log += "the owner agreed to \"$name\""
                }
                j.pilot?.other(name)
                if (n.editable && n.focused && !w.hold) { j.log += "tap ${w.at}: that is the field you type in, and it is ready"; j.hint = "Item ${w.at} is only the text field. Type into it, or choose something else on the screen."; return Next.Again }
                if (n.at == s.canvas?.at) { j.picture = true; j.log += "tap ${w.at}: that is a picture, point at a spot on it instead"; return Next.Again }
                if (!Guard.isFinal(name) && !fine("Tap “${name.substringBefore(',').substringBefore('\n').ifBlank { name }.let { n -> if (n.length <= 40) n else n.take(40).substringBeforeLast(' ') + "…" }}”?", here)) return Next.Over(j.ends(Outcome(a, Status.STOPPED, "Left as it was", "“$name” wasn't pressed")))
                if (Guard.isFinal(name) && !sure(j, s.nodes.firstOrNull { it.editable && it.text.isNotBlank() }?.text, name, here)) { unwrite(h, j); return Next.Over(j.ends(Outcome(a, Status.STOPPED, "Left as it was", "“$name” wasn't pressed"))) }
                runner.saying("${if (w.hold) "Holding" else "Tapping"} ${Names.short(name)}")
                val mark = s.mark(n)
                if (!w.hold && !Guard.isFinal(name)) j.reflex = dev.tara.engine.Reflex.of(s.app, j.goal, n, s, System.currentTimeMillis())
                if (w.twice) return note("double tap \"${name.take(50)}\"", h.closely { h.twice(a, now, n) }, "Tapped ${Names.short(name)} twice").also { j.blind = true }
                val o = h.closely { h.tap(a, now, n, w.hold) }; if (o.status == Status.DONE && !w.hold) drew(s, n, h.see()?.scene)
                note("${if (w.hold) "hold" else "tap"} \"${name.take(50)}\"", o, "${if (w.hold) "Held" else "Tapped"} ${Names.short(name)}", SkillStep(if (w.hold) Does.HOLD else Does.TAP, s.app, name.take(60), mark))
                    // Whether something really went out or was deleted is worth a second look.
                    .also { if (Guard.isFinal(name)) j.worked = false }
            }

            is Wish.Type -> {
                val at = w.spot
                if (at != null) {
                    val p = shot ?: run { j.picture = true; j.hint = "Look first, then point at the picture."; return Next.Again }
                    val x = p.left + (at.first / 1000 * p.width).toInt(); val y = p.top + (at.second / 1000 * p.height).toInt(); j.blind = true
                    h.closely { h.buddy.fly(x, y); h.finger(x, y, 60); h.settle(250, 1500) }
                    return step(h, j, Wish.Type(null, w.text, w.enter), h.see() ?: seen, shot, false, emptyMap(), words, first)
                }
                val field = find(w.at, null)?.takeIf { it.editable } ?: s.nodes.firstOrNull { it.editable && it.focused } ?: s.nodes.firstOrNull { it.editable && s.visible(it) }
                // Nobody's address or number is made up. What wasn't said and can't be read has to be asked for.
                if (field != null && Guard.personal(s.name(field) + " " + field.id) && !Guard.told(w.text, listOf(j.goal) + j.facts + j.added + store.prefs.value.know + store.answers.value.map { it.said } + s.nodes.filter { !it.editable }.map { it.text + " " + it.hint })) {
                    j.log += "\"${w.text.take(40)}\" wasn't typed, because nobody told you that"; j.hint = "You don't know this about the owner. ask: for it, in a few words."; Log.i("Tara", "Wouldn't make up what goes into ${s.name(field).take(40)}"); return Next.Again
                }
                if (field?.password == true) {
                    j.log += "the field wants a password, which only the owner types"
                    return signIn(h, j)
                }
                // A name typed next to a password field is part of signing in, and a model would only make one up.
                if (s.nodes.any { it.password && s.visible(it) }) { j.log += "this is a page for signing in, which only the owner does"; return signIn(h, j) }
                if (field == null && !h.writing && s.nodes.none { it.editable && s.visible(it) } && w.at?.let { s.nodes.getOrNull(it) }?.clickable == false) { j.log += "type ${w.at}: that isn't a text field"; return Next.Again }
                val text = w.text.ifBlank { field?.text.orEmpty() }
                // Enter in a chat sends the message, so it waits for a yes. In a search box it only searches.
                val search = field == null || Regex("search|find|url|address|query|look|filter|where").containsMatchIn((s.name(field) + " " + field.hint + " " + field.id).lowercase())
                if (w.enter && !search && !sure(j, text, "Send", here)) return Next.Over(j.ends(Outcome(a, Status.STOPPED, "Left as it was", "Nothing was sent")))
                if (!w.enter && !fine("Type “${text.take(60)}”?", here)) return Next.Over(j.ends(Outcome(a, Status.STOPPED, "Left as it was", "Nothing was typed")))
                // In a chat, Enter often only starts a new line. The words are out once the app's own button was pressed and they show up in the conversation.
                if (w.enter && !search) {
                    runner.saying("Sending"); val o = send(a, Chat(now, field, field?.let { it.box.x to it.box.y } ?: (h.screen().width() / 2 to h.screen().height() * 9 / 10), "them", emptyList()), text)
                    if (o.status == Status.DONE) { j.steps++; j.log += "sent \"${text.take(60)}\", it shows in the conversation"; runner.step("Sent “${text.take(30)}”", true); j.worked = true; j.told = "Sent"; return Next.Again }
                    j.log += "typed \"${text.take(60)}\", but it wasn't sent: ${o.small ?: o.big}"; runner.step("Typed “${text.take(30)}”", true); return Next.Again
                }
                runner.saying("Typing “${text.take(30)}”")
                val mark = field?.let { s.mark(it).copy(text = null) }
                val o = h.closely { h.type(Act.Type(text, submit = w.enter), text, null, w.enter, mark).also { if (search || s.nodes.count { it.editable && s.visible(it) } == 1) arrive(h, s, text) } }
                if (!search && !w.enter) j.draft = text
                note("typed \"${text.take(60)}\"" + (if (w.enter) " and pressed enter" else ""), o, "Typed “${text.take(30)}”", mark?.let { SkillStep(Does.TYPE, s.app, text, it, text, w.enter) })
            }

            is Wish.Find -> {
                // "find 45" about item 45 means that one.
                w.label.toIntOrNull()?.let { n -> if (!moved && s.nodes.getOrNull(n)?.let { s.visible(it) && s.name(it).isNotBlank() } == true) return step(h, j, Wish.Tap(n), seen, shot, false, marks + (n to s.mark(s.nodes[n])), words) }
                runner.saying("Looking for ${w.label.take(40)}")
                // The front page of a news site has no end. What isn't found soon is mostly behind a menu.
                val until = SystemClock.elapsedRealtime() + 7000; val o = h.closely { h.seek(Act.Seek(w.label), enough = { runner.noted || SystemClock.elapsedRealtime() > until }) }; val late = SystemClock.elapsedRealtime() > until
                if (o.status != Status.DONE && runner.noted) { j.log += "began to look for \"${w.label}\""; return Next.Again }
                if (o.status != Status.DONE) missed(j, h, w.label)
                j.steps++; j.log += "find \"${w.label}\": " + if (o.status == Status.DONE) "it is on the screen now" else if (late) "not in the first part of this long page, so look in the menu or the search" else "it isn't on this page under that name"; runner.step(if (o.status == Status.DONE) "Found ${w.label.take(40)}" else "Looked for ${w.label.take(40)}", o.status == Status.DONE); j.worked = o.status == Status.DONE; j.told = "Here is ${w.label.take(40)}"
                Next.Again
            }
            is Wish.Slide -> {
                val n = find(w.at, null)
                if (n?.value == null) { j.log += "slide ${w.at}: that isn't a slider"; return Next.Again }
                val name = s.name(n).ifBlank { "the slider" }
                val place = if (n.places > 0 && !w.share) w.to.coerceIn(1, n.places) else null; val to = if (place != null) "place $place" else "${w.to}%"
                runner.saying("Setting ${name.take(30)} to $to"); j.blind = true
                note("slide \"${name.take(40)}\" to $to", h.closely { h.slide(a, now, n, if (place != null) (place - 1) * 100 / (n.places - 1) else w.to, place) }, "Set ${name.take(30)} to $to")
            }
            is Wish.Zoom -> { runner.saying(if (w.into) "Zooming in" else "Zooming out"); j.blind = true; val o = h.closely { h.zoom(a, w.into, 1, w.at?.let { find(it, null) }?.box) }; j.steps++; j.worked = o.status == Status.DONE; j.told = o.big; j.log += (if (w.into) "zoom in" else "zoom out") + if (j.worked) "" else ": nothing changed"; runner.step(o.big, j.worked); Next.Again }
            is Wish.Flick -> {
                val n = find(w.at, null) ?: run { j.log += "swipe ${w.at}: it isn't on the screen"; return Next.Again }; val name = s.name(n).ifBlank { "the row" }
                if (!fine("Swipe “${name.take(40)}” away?", here)) return Next.Over(j.ends(Outcome(a, Status.STOPPED, "Left as it was", "“${name.take(40)}” wasn't moved")))
                runner.saying("Swiping ${name.take(40)}"); j.blind = true
                note("swipe \"${name.take(50)}\" ${w.way.name.lowercase()}", h.closely { h.flick(a, now, n, w.way) }, "Swiped ${name.take(40)}")
            }
            is Wish.Scroll -> { runner.saying("Scrolling ${w.way.name.lowercase()}"); val o = h.closely { h.scroll(Act.Scroll(w.way), w.way, on = w.at?.let { find(it, null) }?.box) }; j.steps++; j.worked = o.status == Status.DONE; j.told = o.big; j.log += "scroll ${w.way.name.lowercase()}" + if (o.status != Status.DONE) ": nothing moved, ${(o.small ?: "the page ends here").replaceFirstChar(Char::lowercase)}" else ""; j.lesson += Act.Touch(SkillStep(Does.SCROLL, s.app, "", way = w.way)); Next.Again }
            is Wish.Drag -> {
                val from = find(w.from, null); val to = find(w.to, null)
                if (from == null || to == null) { j.log += "drag: one of them isn't on the screen"; return Next.Again }
                runner.saying("Dragging ${s.name(from).take(30)}"); j.blind = true
                note("drag \"${s.name(from).take(40)}\" to \"${s.name(to).take(40)}\"", h.closely { h.drag(a, now, from, to) }, "Dragged ${s.name(from).take(30)}")
            }

            is Wish.Spot -> {
                val p = shot ?: run { j.picture = true; j.hint = "Look first, then point at the picture."; return Next.Again }
                val x = p.left + (w.x / 1000 * p.width).toInt(); val y = p.top + (w.y / 1000 * p.height).toInt()
                // Where Android does know what is there, its name counts as much as the model's.
                val under = s.nodes.filter { s.visible(it) && it.clickable && x in it.box.left..it.box.right && y in it.box.top..it.box.bottom }.minByOrNull { it.box.area }?.let(s::name).orEmpty()
                val name = w.label.ifBlank { under }.ifBlank { "a spot" }
                for (t in listOf(w.label, under)) { if (Guard.spends(t.replace(Regex("(?i)\\s+(button|icon|link)$"), ""))) return yours(t) }
                if (listOf(w.label, under).any { Guard.isFinal(it.replace(Regex("(?i)\\s+(button|icon|link)$"), "")) } && !sure(j, null, name, here)) return Next.Over(j.ends(Outcome(a, Status.STOPPED, "Left as it was", "“$name” wasn't pressed")))
                // A model that points at the same dead spot again and again needs to be told.
                val again = j.spots.takeLast(6).count { (sx, sy) -> abs(sx - w.x) < 18 && abs(sy - w.y) < 18 }
                if (again >= 5) return Next.Over(j.ends(a.no("Tara kept tapping the same place in $here and nothing came of it.")))
                if (again >= 2 && j.spots.takeLast(2).all { (sx, sy) -> abs(sx - w.x) < 18 && abs(sy - w.y) < 18 }) { j.spots += w.x to w.y; j.hint = "You tapped ${w.x.toInt()} ${w.y.toInt()} $again times and nothing came of it. Point somewhere else, or do something else."; j.picture = true; return Next.Again }
                j.spots += w.x to w.y
                runner.saying("Tapping ${name.take(40)}"); j.blind = true
                spot(h, j, p, "${if (w.hold) "hold" else "tap"} ${w.x.toInt()} ${w.y.toInt()} ($name)", "Tapped ${name.take(40)}") { h.buddy.fly(x, y); if (w.twice) h.taps(x, y, x, y, 80) else h.finger(x, y, if (w.hold) 650 else 60) }
            }
            is Wish.Swipe -> {
                val p = shot
                val b = h.screen(); val (ox, oy) = (p?.left ?: 0) to (p?.top ?: 0); val pw = p?.width ?: b.width(); val ph = p?.height ?: b.height()
                fun x(v: Float) = ox + (v / 1000 * pw).toInt()
                fun y(v: Float) = oy + (v / 1000 * ph).toInt()
                runner.saying("Swiping"); j.blind = true
                spot(h, j, p, "swipe ${w.x.toInt()} ${w.y.toInt()} to ${w.toX.toInt()} ${w.toY.toInt()}", "Swiped") { h.finger(x(w.x), y(w.y), 220, x(w.toX), y(w.toY)) }
            }

            is Wish.Press -> {
                runner.saying(if (w.key == Key.BACK) "Going back" else "Going home"); val o = h.does(Act.Press(w.key)); h.settle(120, 1200)
                // One step too many leaves the app. Coming straight back keeps the rest of the job where it belongs.
                val out = h.front(); val i = Tara.apps.launcher(s.app)
                if (w.key == Key.BACK && out != null && out != s.app && !h.home(s.app) && i != null && s.app !in j.opened.drop(1)) {
                    h.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); h.comes(s.app, 6000); h.settle(180, 2500)
                    j.steps++; j.log += "back: that left $here, so it was opened again. Don't use back there"; runner.step("Came back to $here", true)
                    return Next.Again
                }
                note(if (w.key == Key.BACK) "back" else "home", o, o.big, if (w.key == Key.BACK) SkillStep(Does.BACK, s.app, "") else null).let { j.worked = o.status != Status.FAILED && h.front() != null; Next.Again }
            }
            is Wish.Open -> { val o = launch(h, w.app, null, j); if (o == null) { val near = Names.rank(w.app, Tara.apps.list.value, .45) { it.label }.take(4).joinToString { it.item.label }; j.log += "open ${w.app}: it isn't installed" + if (near.isNotEmpty()) ". Similar here: $near" else ". A browser may do" }; Next.Again }
            is Wish.Do -> {
                if (w.acts.any { it.care != Care.FREE || it.needsScreen && it !is Act.Scroll && it !is Act.Press }) { j.hint = "\"${w.line.take(60)}\" can't be done while working in an app."; return Next.Again }
                var o = a.no("nothing"); for (x in w.acts) o = runner.does(x, By.MODEL)
                j.steps++; j.log += "${w.line}: ${if (o.status == Status.DONE) "done" else "it didn't work"}"; runner.step(o.big, o.status == Status.DONE); j.worked = o.status == Status.DONE; j.told = o.big
                w.acts.singleOrNull()?.takeIf { it.freeText == null }?.let { x -> j.reflex = dev.tara.engine.Reflex.of(j.goal, x, System.currentTimeMillis()) }
                Next.More
            }
        }
    }

    /** Rows that show only by a small circle whether they are chosen. Android isn't told, so the picture is asked. */
    private suspend fun ticked(h: Hands, l: Look): Look {
        if (!h.eyes.able) return l
        val rows = dev.tara.engine.play.TickEye.rows(l.scene).ifEmpty { return l }; val p = h.eyes.still(900) ?: return l
        val on = withContext(Dispatchers.Default) { val px = p.pixels(1); dev.tara.engine.play.TickEye.read(px, rows.mapValues { (_, b) -> dev.tara.engine.Box(b.left - p.left, b.top - p.top, b.right - p.left, b.bottom - p.top) }) }
        if (on.isEmpty()) return l
        Log.i("Tara", "Chosen in this list: ${on.filterValues { it }.keys.joinToString { l.scene.name(l.scene.nodes[it]).take(24) }.ifBlank { "nothing" }}, of ${on.size}")
        return l.with { n -> on[n.at]?.let { n.copy(checkable = true, checked = it) } ?: n }
    }

    /** Where the numbers along a slider sit, by app and slider. They stay the same as long as the slider does. */
    private val rows = HashMap<String, List<Int>>()

    /** A slider that stands for a number of something, but only says how far it is, gets its numbers counted on a picture. */
    private suspend fun numbered(h: Hands, l: Look): Look {
        val s = l.scene; if (!h.eyes.able) return l
        val all = s.nodes.filter { it.value != null && it.places == 0 && s.visible(it) && it.box.width > it.box.height * 2 && dev.tara.engine.play.RowEye.counts(it.id + " " + it.hint + " " + s.name(it)) }.ifEmpty { return l }
        var now = l
        for (n in all) for (round in 0..1) {
            val key = "${s.app}/${n.id}/${n.box}"; if (key in rows) break
            // Such pages like to slide in. Only when the picture stands still and the slider is where it was a moment ago do the two fit together.
            val p = h.eyes.still(1500) ?: return l; h.fresh(); val again = h.look() ?: return l
            val m = again.scene.nodes.firstOrNull { it.value != null && it.id == n.id && it.hint == n.hint } ?: return again; now = again
            val got = withContext(Dispatchers.Default) { dev.tara.engine.play.RowEye.marks(p.pixels(1), m.box.left - p.left, m.box.top - p.top, m.box.right - p.left, m.box.bottom - p.top).map { it + p.left } }
            Log.i("Tara", "Numbers along ${s.name(n)}: $got")
            if (got.isNotEmpty() || round == 1) { rows["${s.app}/${m.id}/${m.box}"] = got; break }
        }
        return now.with { n -> rows["${s.app}/${n.id}/${n.box}"]?.takeIf { n.value != null && it.isNotEmpty() }?.let { n.copy(marks = it) } ?: n }
    }

    /** Chooses seats on a map whose seats have words. The hall may be wider than the screen, so it is moved until all of it was seen. Says why when it isn't what was wanted. */
    private suspend fun places(h: Hands, n: Int, where: String, second: Boolean = false): Pair<List<dev.tara.engine.play.Place>, String> {
        val list = dev.tara.engine.play.SeatList; val start = SystemClock.elapsedRealtime()
        fun now() = h.fresh().let { h.look()?.scene?.let(list::read).orEmpty() }
        val first = now().ifEmpty { return emptyList<dev.tara.engine.play.Place>() to "The seat map went away." }; var all = first; var cur = first
        val wide = h.screen().width(); val y = first.map { it.box.y }.sorted()[first.size / 2]
        /** Moves the map by [d] pixels to the left, and gives back how far it really went. */
        suspend fun move(d: Int): Int { val by = d.coerceIn(-wide * 6 / 10, wide * 6 / 10); h.glide(wide / 2 + by / 2, y, wide / 2 - by / 2, y, 170); h.settle(56, 600); val new = now().ifEmpty { return 0 }; val went = list.shift(cur, new)?.first ?: 0; cur = new; all = list.join(all, new); return went }
        for (way in listOf(1, -1)) for (i in 0..3) { val edge = if (way > 0) cur.any { it.box.right > wide - 70 } else cur.any { it.box.left < 70 }; if (!edge || kotlin.math.abs(move(way * wide * 55 / 100)) < 24) break }
        Log.i("Tara", "Hall: ${all.size} seats, ${all.count { it.free }} free, seen in ${SystemClock.elapsedRealtime() - start} ms")
        var got = list.pick(all, n, where).ifEmpty { return emptyList<dev.tara.engine.play.Place>() to "No ${if (n == 1) "such seat is" else "$n such seats side by side are"} free. Free now: ${list.tell(all).take(400)}" }
        /** Every seat known to be chosen. Those that are out of sight keep what was last seen. */
        val mine = LinkedHashSet<String>(); fun note() { for (p in cur) if (p.mine) mine += p.key else mine -= p.key }
        note(); val done = HashSet<String>(); var missed = 0
        while (mine.size < n && missed < 3 && done.size < n + 6) {
            // Many halls fill up by themselves from the first seat that is touched. What they took counts, and the rest is found around it.
            if (mine.isNotEmpty() && mine.any { k -> got.none { it.key == k } }) got = list.near(all, all.filter { it.key in mine }, n, where)
            val want = got.firstOrNull { it.key !in mine && (it.key !in done || mine.isNotEmpty()) } ?: break
            var seat = cur.firstOrNull { it.key == want.key }
            for (k in 0..3) { val x = seat?.box?.x ?: (want.box.x - (list.shift(first, cur)?.first ?: 0)); if (seat != null && x in wide / 12..wide * 10 / 12) break; move(x - wide / 2); note(); seat = cur.firstOrNull { it.key == want.key } }
            if (seat == null) { missed++; if (!done.add(want.key)) break; continue }
            if (seat.mine) continue
            val was = mine.toSet(); h.buddy.fly(seat.box.x, seat.box.y); h.finger(seat.box.x, seat.box.y, 45); h.settle(56, 600); cur = now().ifEmpty { cur }; note()
            if (mine == was) { h.settle(200, 700); cur = now().ifEmpty { cur }; note() }
            if (mine == was) missed++ else missed = 0; done += want.key
        }
        val chosen = all.filter { it.key in mine }.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        Log.i("Tara", "Wanted ${got.joinToString(" ") { it.name }}, chosen are ${chosen.joinToString(" ") { it.name }}")
        // Nothing was taken: right after another show was chosen, the hall may not have been ready for a touch. Once more, and then a hall that never says what is chosen has to be believed.
        if (chosen.isEmpty()) { if (second) return got to ""; h.settle(500, 1500); Log.i("Tara", "No seat was taken, so she tries once more"); return places(h, n, where, true) }
        return chosen to if (chosen.size == n) "" else if (chosen.size > n) "The app is set to more tickets than wanted, so it chose ${chosen.size} seats. Change the number of tickets first." else "Only ${chosen.size} of $n seats could be chosen: ${chosen.joinToString(", ") { it.name }}."
    }

    /** Finds free seats on the map in front and taps them. Coming closer first when the seats are too small to hit. Null when there is no map or nothing suits. */
    private suspend fun seats(h: Hands, n: Int, where: String): List<dev.tara.engine.play.Seat>? {
        for (round in 0..2) {
            val p = h.eyes.still(1800) ?: return null
            val all = withContext(Dispatchers.Default) { dev.tara.engine.play.SeatEye.look(p.pixels(1)) }
            Log.i("Tara", "Seat map: ${all.size} seats, ${all.count { it.free }} free, ${all.firstOrNull()?.size ?: 0} pixels each")
            if (all.isEmpty()) return null
            if (all[0].size < h.screen().width() / 40 && round < 2) { h.zoom(Act.Zoom(true), true); continue }
            val got = dev.tara.engine.play.SeatEye.pick(all, n, where).ifEmpty { return null }
            for (s in got) { h.buddy.fly(p.left + s.x, p.top + s.y); h.finger(p.left + s.x, p.top + s.y, 55); h.settle(120, 700) }
            // Some maps come closer at the first touch and only choose at the second.
            val now = h.eyes.still(1500)?.let { q -> withContext(Dispatchers.Default) { dev.tara.engine.play.SeatEye.look(q.pixels(1)) } }.orEmpty()
            if (now.any { it.mine } || now.isEmpty()) return got
        }
        return null
    }

    /** A no to sending means the words shouldn't stay behind in the box either. */
    private suspend fun unwrite(h: Hands, j: Job) { val d = j.draft ?: return; h.pad()?.takeIf { it.text.trim() == d.trim() }?.let { h.write(Act.Type(""), it, "") }; j.draft = null }

    private suspend fun signIn(h: Hands, j: Job): Next = if (runner.handOver("Signing in is yours. Tara goes on when you're in.") { h.look()?.scene?.nodes?.none { it.password } == true }) { j.log += "the owner signed in"; Next.Again } else Next.Over(j.ends(Outcome(j.a, Status.STOPPED, "Stopped there", "Signing in is yours")))

    /** Nothing goes by these words here. The model gets everything the page does say, so it can recognise what the app calls it. */
    private fun missed(j: Job, h: Hands, words: String) {
        if (h.sought.size > 3) j.page = h.sought.joinToString("\n")
        j.hint = "\"${words.take(60)}\" isn't on this page under that name, so don't look for it again." + if (h.sought.size > 3) " The whole page is given above: use the words it really has for the same thing, or go to another page." else ""
    }

    /** Suggestions and results come a moment after the typing. Looking too soon shows an empty list. */
    private suspend fun arrive(h: Hands, was: Scene, typed: String) {
        val end = SystemClock.elapsedRealtime() + 1600; val old = was.words.toSet()
        while (SystemClock.elapsedRealtime() < end) { val s = h.see()?.scene ?: return; if (s.words.any { it !in old && it != typed.trim() }) { h.settle(200, 1200); return }; delay(140) }
    }

    /** Touches a spot no name is known for, then compares pictures to see whether anything came of it. */
    private suspend fun spot(h: Hands, j: Job, before: Photo?, what: String, tell: String, touch: suspend () -> Unit): Next {
        val was = before?.let { p -> withContext(Dispatchers.Default) { p.pixels(4).digest() } }
        h.closely { touch(); h.settle(120, 900) }
        j.steps++
        val after = h.eyes.photo()
        val part = if (was == null || after == null) null else withContext(Dispatchers.Default) { Pixels.changed(was, after.pixels(4).digest()) }
        j.log += what + when { part == null -> ""; part < .004f -> ": nothing changed"; part > .4f -> ": the screen changed"; else -> ": something changed" }
        runner.step(tell, part == null || part >= .004f)
        j.picture = true
        return Next.Again
    }

    /** Sending, posting and deleting are asked about, with exactly what is about to go out. */
    private suspend fun sure(j: Job, typed: String?, name: String, here: String): Boolean =
        runner.confirm(Check(Act.Tap(name), if (Regex("(?i)^(send|reply|post|publish|share now|tweet)").containsMatchIn(name)) "${name.take(20).replaceFirstChar(Char::uppercase)} this?" else "Tap “${name.take(40)}”?", listOfNotNull(typed?.takeIf { it.isNotBlank() }?.let { "“${it.take(300)}”" }, "In $here").joinToString("\n"), if (name.length < 14) name.replaceFirstChar(Char::uppercase) else "Go ahead"))

    /** For people who want to see every press before it happens. */
    private suspend fun fine(what: String, here: String): Boolean = !store.prefs.value.careful || runner.confirm(Check(Act.Tap(what), what, "In $here", "Yes"))

    // ---- Conversations ----

    /** A conversation that is open on the screen: where to write, who it is with, and what was said last. */
    class Chat(val look: Look, /** Null when the app draws its text box itself and Android shows no trace of it. Then it is at [spot]. */ val field: Node?, val spot: Pair<Int, Int>, val name: String, val lines: List<String>)

    /** The conversation in front, if there is one, and if it is with [who] when a name was given. */
    suspend fun chat(who: String?): Chat? {
        val h = Hands.ready() ?: return null
        dev.tara.app.phone.Door.stepAside(); h.settle()
        val l = h.see() ?: return null; val s = l.scene
        if (h.home(s.app) || s.offLimits() != null || s.nodes.any { it.password && s.visible(it) }) return null
        // Whose conversation it is stands at the top. The same name inside a message means nothing, and would send it to the wrong person.
        val title = if (who == null) null else s.nodes.filter { n -> s.visible(n) && n.box.bottom < s.height * .24f && s.name(n).isNotBlank() }.sortedBy { it.box.top }.map { s.name(it) }.distinct().take(6).firstOrNull { Names.titled(it, who) } ?: return null
        fun about(n: Node) = (n.hint + " " + n.id + " " + s.name(n)).lowercase()
        val sends = s.nodes.any { s.visible(it) && it.clickable && SEND.containsMatchIn(s.name(it)) }
        val f = s.nodes.filter { it.editable && s.visible(it) && !Regex("search|find|url|address|subject|\\bto\\b|email").containsMatchIn(about(it)) }.filter { sends || Regex("message|chat|reply|comment|write|say|type|text").containsMatchIn(about(it)) }.maxByOrNull { it.box.y }
        val spot = f?.let { it.box.x to it.box.y } ?: (if (s.nodes.none { it.editable && s.visible(it) }) gap(s) else null) ?: return null
        val above = s.nodes.filter { s.visible(it) && it.text.isNotBlank() && it.box.bottom <= (f?.box?.top ?: (spot.second - 60)) + 10 }.sortedBy { it.box.top }.map { it.text.trim() }.distinct()
        return Chat(l, f, spot, title?.substringBefore('\n')?.takeIf { it.length <= 40 } ?: who?.replaceFirstChar(Char::uppercase) ?: above.firstOrNull { it.length < 40 && it.any(Char::isLetter) } ?: Tara.apps.label(s.app), above.takeLast(14))
    }

    /** Where a text box must be that nobody can see: the widest gap between the buttons for attaching, smileys and sending. */
    private fun gap(s: dev.tara.engine.Scene): Pair<Int, Int>? {
        val key = s.nodes.filter { s.visible(it) && it.box.y > s.height * .4f && it.box.width < s.width * .4f && BESIDE.containsMatchIn(s.name(it)) }.maxByOrNull { it.box.y } ?: return null
        val row = s.nodes.filter { s.visible(it) && it.box.width < s.width * .4f && kotlin.math.abs(it.box.y - key.box.y) < s.height / 28 && s.name(it).isNotBlank() }.sortedBy { it.box.left }
        var at = 0; var best = 0 to 0
        for (n in row) { if (n.box.left - at > best.second - best.first) best = at to n.box.left; at = maxOf(at, n.box.right) }
        if (s.width - at > best.second - best.first) best = at to s.width
        return if (row.size < 2 || best.second - best.first < s.width * .28f) null else (best.first + best.second) / 2 to key.box.y
    }

    /**
     * The conversation with [name] has just been opened. Waits for it, makes sure it is theirs, puts the words in and sends
     * them. Null when any of that can't be told, and then the last step is left to the person.
     */
    suspend fun post(a: Act, app: String?, name: String, number: String, text: String): Outcome? {
        val h = Hands.ready() ?: return null
        if (app != null && !h.comes(app, 9000)) return null
        val end = SystemClock.elapsedRealtime() + 7000; var c: Chat? = null
        while (SystemClock.elapsedRealtime() < end) { c = chat(null); if (c != null) break; h.fresh(); delay(180) }
        val open = c ?: return null
        val s = open.look.scene; val first = Names.plain(name).split(' ').first(); val tail = number.filter(Char::isDigit).takeLast(5)
        val tops = s.nodes.filter { s.visible(it) && it.box.bottom < s.height * .26f && s.name(it).isNotBlank() }.map { s.name(it) }.distinct().take(12)
        val theirs = tops.any { t -> Names.titled(t, name) || first in Names.plain(t).split(' ') || tail.length == 5 && tail in t.filter(Char::isDigit) }
        if (!theirs) { Log.i("Tara", "This conversation doesn't say whose it is"); return null }
        return send(a, Chat(open.look, open.field, open.spot, name, open.lines), text)
    }

    /** Puts [text] into the conversation and presses its send button. Only ever called after a yes. */
    suspend fun send(a: Act, c: Chat, text: String, /** The words are in the box already. */ there: Boolean = false): Outcome {
        val h = Hands.live ?: return a.no("Tara has no screen access.")
        return h.closely {
            val typed = if (there) a.done("", null) else if (c.field != null) h.type(Act.Type(text), text, null, false, c.look.scene.mark(c.field).copy(text = null)) else h.write(a, c.spot.first, c.spot.second, text)
            if (typed.status == Status.FAILED) return@closely typed.copy(act = a)
            // The button often only appears once something is written.
            val end = SystemClock.elapsedRealtime() + 1800
            while (true) {
                val l = h.see()
                val b = l?.scene?.let { s -> s.nodes.filter { n -> s.visible(n) && n.enabled && (n.clickable || s.touchable(n).clickable) && SEND.containsMatchIn(s.name(n).ifBlank { n.id.replace('_', ' ') }) }.minByOrNull { n -> s.name(n).length } }
                if (l != null && b != null) {
                    val o = h.tap(a, l, b); if (o.status == Status.FAILED) return@closely o
                    // Pressing isn't proof. The box has to let go of the words, and they should turn up in the conversation.
                    val till = SystemClock.elapsedRealtime() + 3200; var stays = true; var there = false; val want = Names.plain(text).take(50); var bad: String? = null
                    while (!there && SystemClock.elapsedRealtime() < till) {
                        val n = h.see()?.scene
                        if (n != null) {
                            stays = n.nodes.any { it.editable && n.visible(it) && it.text.trim() == text.trim() }
                            there = !stays && want.isNotEmpty() && n.nodes.any { !it.editable && n.visible(it) && want in Names.plain(n.name(it)) }
                            bad = n.nodes.firstOrNull { !it.editable && n.visible(it) && UNSENT.containsMatchIn(n.name(it)) }?.let(n::name)
                            if (bad != null) break
                        }
                        if (!there) delay(140)
                    }
                    return@closely if (bad != null) a.no("${Tara.apps.label(l.scene.app)} says: ${Names.short(bad!!)}") else if (stays) Outcome(a, Status.SENT, "Press send once more", "The words are in the box, but they didn't go out") else a.done("Sent to ${c.name}", "“$text”")
                }
                if (SystemClock.elapsedRealtime() > end) return@closely Outcome(a, Status.SENT, "It's written", "There is no send button Tara knows, so press it yourself")
                delay(120)
            }
            @Suppress("UNREACHABLE_CODE") typed
        }
    }

    // ---- Opening apps ----

    private suspend fun launch(h: Hands, app: String, id: String?, j: Job): Outcome? {
        val all = Tara.apps.list.value
        val hit = all.firstOrNull { it.id == id } ?: Names.only(app, all) { it.label }?.item ?: Names.rank(app, all, .72) { it.label }.firstOrNull()?.item ?: return null
        runner.saying("Opening ${hit.label}")
        val t = Act.Touch(SkillStep(Does.OPEN, hit.id, hit.label))
        // The way a tap on its icon does it: whatever was open in the app is still open afterwards.
        val up = h.bring(hit.id, hit.label)
        Log.i("Tara", "${hit.label} is in front after ${SystemClock.elapsedRealtime() - j.at} ms"); if (up) h.calm(60, 2500); val o = if (up) t.done("Open ${hit.label}", null) else t.no("${hit.label} didn't open.")
        j.steps++; j.log += "opened ${hit.label}" + if (o.status == Status.DONE) "" else ": it didn't open"; runner.step("Opened ${hit.label}", o.status == Status.DONE)
        if (o.status == Status.DONE) { j.lesson += t; j.opened += hit.id }
        return o
    }

    companion object {
        /** Wishes for something in the app that is open. */
        private val ONE = setOf(dev.tara.engine.Kind.INSIDE, dev.tara.engine.Kind.TAP, dev.tara.engine.Kind.CLOSE, dev.tara.engine.Kind.SETTINGS, dev.tara.engine.Kind.SHADE)
        private val POINTS = Regex("\\b(?:this|it|that|isko|ise|ye|yeh|idi|deenni)\\b")
        /** Menus that hold a bit of everything. Whether something is in there is a guess, so it takes more to open them. */
        private val ANY = Regex("(?i)\\b(?:more options|more|options|menu|overflow|three dots)\\b")
        private val HOMELY = Regex("\\b(?:home screen|folder|widget|icon|icons|app|apps|wallpaper|page)\\b")
        /** Parts of a sentence that somebody has to think about. */
        private val THINKS = setOf(dev.tara.engine.Kind.GET, dev.tara.engine.Kind.KNOW, dev.tara.engine.Kind.SCREEN_ASK, dev.tara.engine.Kind.CHAT, dev.tara.engine.Kind.WRITE, dev.tara.engine.Kind.NONE)
        const val TURNS = 45
        private val BESIDE = Regex("(?i)\\b(send|attach|emoji|sticker|gif|voice message|smiley)")
        /** Apps that sell seats in cinemas, halls and buses. */
        private val PARTS = Regex("(?i)\\b(?:and|then|after that|aur|phir|taruvata)\\b|,")
        private val SELLS = Regex("(?i)bt\\.bms|district|insider|pvr|inox|cinepolis|carnival|redbus|abhibus|ticketnew|paytm\\.insider|movie|ticket|irctc|makemytrip|goibibo|playground")
        private val UNSENT = Regex("(?i)^(?:not (?:sent|delivered)|(?:couldn't|could not|can't|failed to) send|message (?:not|failed)|tap to (?:retry|resend)|sending failed)")
        private val SEND = Regex("(?i)^(send|send message|send sms|send encrypted message|reply|post|send now)\\b")
        const val MOST = 8 * 60_000L
        /** Android's own questions about permissions and installing. A model never answers those. */
        /** Buttons that have the rest of an app behind them. */
        private val HUB = Regex("\\b(?:menu|more|roots|drawer|sidebar|account|profile|settings|preferences|options|library|help|support|general|categories|all|manage|you|me|my \\w+|navigation drawer|overflow)\\b")
        /** What nearly every app keeps in a menu, and hardly any on its first page. */
        /** A rule for later is nothing that could be behind a button. */
        private val STANDING = Regex("^(?:every|each|if|when|whenever|unless|daily|tomorrow|tonight)\\b|\\b(?:every (?:day|morning|evening|night|week)|(?:if|unless|when) (?:it|the|i|my)\\b)")
        private val INNER = Regex("\\b(?:settings?|language|dark (?:mode|theme)|theme|notifications?|orders?|history|saved|bookmarks?|downloads?|profile|account|address(?:es)?|help|support|contact|about|version|privacy|preferences?|subscriptions?|coupons?|vouchers?|rewards?|wish ?list|favou?rites?|blocked|storage|backup|appearance|font|quality|autoplay|tickets|bookings|trips|statements?|invoices?|certificates?|attendance|time ?table|results?|marks|fees?)\\b")
        private val SEARCHES = Regex("\\b(?:search|find|voice)\\b"); private val FLIPPED = Regex("\\bis now (?:on|off)\\b")
        private val DOTS = Regex("(?i)\\bmore options\\b|\\boverflow menu\\b")
        /** So long a page has to stand still before she believes that nothing better is about to come. */
        private const val CALM = 170L
        val FORBIDDEN = setOf("com.google.android.permissioncontroller", "com.android.permissioncontroller", "com.google.android.packageinstaller", "com.android.packageinstaller")
        /** The phone's own settings. Many of their switches, the ones that matter most, take no touch while anything lies over the page. */
        fun settings(app: String) = app == "com.android.settings" || app.startsWith("com.samsung.accessibility") || app.endsWith(".settings") || app == "com.miui.securitycenter" || app == "com.coloros.safecenter" || app == "com.oplus.safecenter" || app == "com.iqoo.secure"
        /** Whether [app] is the part of a phone that asks for permissions or installs things. Makers have names of their own for it. */
        fun asks(app: String) = app in FORBIDDEN || "permissioncontroller" in app || "packageinstaller" in app || app == "com.lbe.security.miui" || "securitypermission" in app || app == "com.vivo.permissionmanager"
    }
}
