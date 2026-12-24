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
        val lesson = ArrayList<Act>()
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
        val lead = ahead?.takeIf { there == null && it.goal == Names.plain(goal) && it.faint == (runner.live.value?.faint == true) && SystemClock.elapsedRealtime() - it.at < 5000 }; if (lead == null) ahead?.said?.cancel(); ahead = null
        val old = back?.takeIf { there == null && it.goal == goal }; back = null
        val shield = old?.shield ?: lead?.shield ?: fresh
        val j = old ?: Job(a, goal, shield, Brain(Tara.mind.value.reader)); if (there == null) mine = j
        val goes = if (app == null) h.front() else id ?: Names.only(app, Tara.apps.list.value) { it.label }?.item?.id
        if (old != null) {
            // The app is where she left it. It only has to come to the front again.
            val to = old.where ?: goes
            // Opened the way a tap on its icon does, or its pages would be gone.
            if (to != null && h.front() != to) { val name = Tara.apps.label(to); runner.saying("Back to $name"); val i = Tara.apps.launcher(to); if (i == null || Door.open(i, name) != Door.Went.OPENED || !h.comes(to, 9000)) return j.ends(a.no("It can’t go on, because $name didn’t open.")); h.settle(250, 2500) }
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
        // An app that was named for an errand starts at its front door. What it still shows may be for another day, another film, another order.
        if (old == null && thing == null && app != null && goes != null && there == null && dev.tara.engine.Here.errand(goal) && j.steps <= 1) {
            val end = SystemClock.elapsedRealtime() + 2600; var l = h.see(); while (l != null && l.scene.app == goes && l.scene.nodes.size < 12 && SystemClock.elapsedRealtime() < end) { delay(150); h.fresh(); l = h.see() }
            if (l != null && l.scene.app == goes && l.scene.nodes.size >= 6 && !l.scene.front) {
                Log.i("Tara", "$app is still in the middle of something, so she starts it afresh")
                Tara.apps.launcher(goes)?.component?.let { c -> if (Door.open(android.content.Intent.makeRestartActivityTask(c), app) == Door.Went.OPENED) { h.settle(500, 2500); h.comes(goes, 6000); h.settle(300, 4000); j.log += "started $app afresh" } }
            }
        }
        // Words that were only overheard may turn out to be for someone else. The first look at the screen decides.
        val faint = runner.live.value?.faint == true; val lately = if (there == null) runner.lately(runner.live.value?.id ?: 0) else emptyList()
        if (faint && About.SCREEN !in store.prefs.value.shares) return Reply.Nothing
        val start = SystemClock.elapsedRealtime(); val already = j.steps == 0
        // A few words about what is on the screen. If that takes a minute, it isn't understood.
        val small = there == null && runner.live.value?.here == true && goal.split(' ').size <= 12
        val far = dev.tara.engine.Here.errand(goal)
        if (there == null && !eyes && !runner.bare && j.pilot == null && far) j.pilot = dev.tara.engine.Pilot(goal, app ?: goes?.let(Tara.apps::label).orEmpty(), java.time.LocalDateTime.now()).takeIf { it.able }?.also { Log.i("Tara", "What is wanted: ${it.wants}") }
        if (there == null && !eyes && !runner.bare && !far && old == null) Tara.mind.value.weave.parts(goal).let { p -> if (p.size in 2..6 && p.all { it.sure > .6f && it.kind != dev.tara.engine.Kind.GET && it.kind != dev.tara.engine.Kind.ASK }) j.parts += p.map { it.words } }
        var before = 0; var stuck = 0; var odd = 0; var turn = 0; var again = 0
        runner.handsOn = true
        while (turn++ < (if (small) minOf(turns, 14) else turns)) {
            runner.breathe()
            val turnAt = SystemClock.elapsedRealtime()
            if (there?.invoke() == true) return j.ends(a.done("Ready", null))
            if (SystemClock.elapsedRealtime() - start > (if (small) 60_000 else MOST) * (if (eyes) 5 else 1)) return j.ends(a.no("That was taking too long, so Tara stopped after ${Say.count(j.steps.toLong(), "step")}."))
            h.settle()
            // Speed, captions and quality sit on the video itself and are hidden most of the time.
            if (already && j.steps == 0 && turn == 1 && dev.tara.engine.Here.dials(goal) && h.see()?.scene?.let { it.player != null && !it.dials } == true) h.dials()
            var l = h.see()
            if (l == null || l.scene.nodes.size < 2) {
                // Slow pages show nothing for a while. Pages for signing in never do.
                val end = SystemClock.elapsedRealtime() + if (h.front() == "com.google.android.gms") 2500 else 9000
                while ((l == null || l.scene.nodes.size < 2) && SystemClock.elapsedRealtime() < end) { h.fresh(); delay(350); l = h.see() }
                if (l != null && l.scene.nodes.size >= 2) { h.settle(200, 2500); l = h.see() ?: l }
                if (l == null || l.scene.nodes.size < 2) {
                    // Pages for signing in hide themselves from everyone but the person. When that page is all they were talking about, there is nothing to go on with afterwards.
                    if (h.front() != "com.google.android.gms" && already && j.steps == 0) return j.ends(a.no("There's nothing to read on this page. It may still be loading."))
                    if (already && j.steps == 0) return j.ends(Outcome(a, Status.STOPPED, "This page is yours", "It hides itself from apps like Tara, the way pages for signing in do. So she can't press anything here."))
                    if (!runner.handOver("This screen hides itself from Tara, as pages for signing in do. Do this part yourself and she goes on.") { h.fresh(); (h.look()?.scene?.nodes?.size ?: 0) > 3 }) return j.ends(a.no("Tara lost sight of the screen."))
                    j.log += "the owner took care of a page that hides itself"; turn--; continue
                }
            }
            if (already && j.steps == 0) aside(h, l)?.let { return j.ends(Outcome(a, Status.STOPPED, "This page is yours", if (l!!.scene.app in FORBIDDEN) "Android asks you this, so only you can answer." else "Passwords, codes and payments are only for you.")) }
            aside(h, l)?.let { why -> if (!runner.handOver(why) { !shut(h) }) return j.ends(Outcome(a, Status.STOPPED, "Stopped there", why)) else { j.log += "the owner took care of a private step"; turn-- } }?.also { l = h.see() ?: return j.ends(a.no("Tara lost sight of the screen.")) }
            l = ticked(h, numbered(h, l!!))
            val s = l.scene
            val here = Tara.apps.label(s.app)
            // The film that was named, the time under the right cinema, "Continue": done at once, without asking anyone.
            val m = j.pilot?.takeIf { j.hint == null && j.page == null && !j.picture && !runner.noted }?.next(s)
            if (m != null) {
                j.where = s.app
                val w = m.wish; Log.i("Tara", "By herself in $here, looked for ${SystemClock.elapsedRealtime() - turnAt} ms: ${m.why}, ${w.toString().take(80)}")
                if (faint && turn == 1) runner.clear()
                if (w is Wish.Done) return j.ends(a.done(w.text, "Checked after ${Say.count(j.steps.toLong(), "step")} in $here"))
                runner.plan(m.why); j.worked = false; val was = j.steps
                val n = step(h, j, w, l, null, false, emptyMap(), "", w); j.pilot?.came(j.worked || w is Wish.Find && j.steps > was && j.log.last().endsWith("on the screen now") || w is Wish.Seats && j.worked)
                if (n is Next.Over) return n.reply
                stuck = 0; before = 0; if (turn > 0 && again++ < 40) turn--
                continue
            }
            // "Go to reels and like it": every part that is plainly written on a button is pressed at once. The rest is for FreeAI, which then knows what is done already.
            val part = j.parts.firstOrNull()?.takeIf { j.hint == null && j.page == null && !j.picture && !runner.noted }
            if (part != null) {
                val hit = dev.tara.engine.Here.direct(part, s) ?: dev.tara.engine.Here.nth(part)?.takeIf { s.find(it) is Found.One }
                val own = if (hit != null) null else (if (s.clips) dev.tara.engine.Here.clip(part)?.let { Act.Scroll(it) } else null) ?: Tara.mind.value.reader.read(part).let { r -> r.acts.singleOrNull()?.takeIf { r.local && r.sure && r.gap == null && (it is Act.Scroll || it is Act.Press || it is Act.Media || it is Act.Zoom) } }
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
            if (said == null) { Log.i("Tara", "Turn $turn in $here: a new screen came up, looking again"); j.log += "a new screen came up by itself"; stuck = 0; if (turn > 0 && again++ < 12) turn--; continue }
            if (said is Said.Failed) return j.ends(a.no(talk.explain(said.trouble)))
            if (faint && turn == 1) { if (Regex("(?i)^\\W*(?:state\\W.*\\n)?\\W*ignore\\b").containsMatchIn(Brain.clean((said as Said.Words).text))) { Log.i("Tara", "Not for her after all"); return Reply.Nothing }; runner.clear() }
            val (wishes, words) = j.brain.hear(shield.reveal((said as Said.Words).text), true)
            Log.i("Tara", "Turn $turn in $here, looked for ${here0 - turnAt} ms, ${said.ms} ms${if (image != null) " with a picture" else ""}: ${said.text.replace("\n", " / ").take(260)}")
            // Something with several parts, or an errand, always gets another look, whatever the model says about it.
            val last = wishes.firstNotNullOfOrNull { it as? Wish.Then }?.takeIf { it.text.isNotBlank() || small && !dev.tara.engine.Here.errand(goal) && !PARTS.containsMatchIn(goal) }
            val does = wishes.filter { it !is Wish.Plan && it !is Wish.Then && it !is Wish.Ahead && !(it is Wish.Keep && it.fact.isBlank()) }
            wishes.firstNotNullOfOrNull { it as? Wish.Plan }?.let { runner.plan(it.text); j.state = it.text }
            if (does.isEmpty()) { odd++; j.hint = "No command came. Reply with commands from the list."; if (odd >= 4) return j.ends(if (words.length > 20) a.done(words, here) else a.no("Tara got stuck in $here.")); continue }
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
            if (last != null && did == does.size && j.worked && !shut(h)) { if (small && j.steps == 1 && turn == 1) j.reflex?.let(runner::reflect); return j.ends(a.done(last.text.ifBlank { j.told }.ifBlank { "Done" }, "In $here")) }
        }
        return j.ends(a.no("Tara stopped after ${Say.count(j.steps.toLong(), "step")} without finishing."))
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
                Next.Over(j.ends(a.done(w.text.ifBlank { words }.ifBlank { j.state }.ifBlank { "Done" }, if (j.steps == 0) "Read from $here" else "Checked after ${Say.count((Tara.runner.live.value?.steps?.size?.takeIf { it > 0 } ?: j.steps).toLong(), "step")} in $here")))
            }
            is Wish.Fail -> Next.Over(j.ends(a.no(w.text.ifBlank { "It couldn't be done in $here." })))
            is Wish.Ask -> { val said = runner.inquire(w.question.ifBlank { "What should Tara know?" }) ?: return Next.Over(j.ends(Outcome(a, Status.STOPPED, "Stopped there", w.question))); j.log += "asked the owner \"${w.question}\" and they said \"$said\""; j.facts += "The owner said: $said"; if (!runner.agent.secret.value) store.answered(s.app, w.question, said); Next.Again }
            is Wish.Look -> { j.picture = true; if (!h.eyes.able || !talk.sees) j.hint = "There is no picture. Work with the items" + (if (seeing() == Brain.Sight.LENS) ", or ask about it with look: QUESTION." else "."); Next.Again }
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
                    j.log += "chose $what" + (if (why.isBlank()) "" else ". $why"); if (why.isNotBlank()) j.hint = why; j.facts += "The seats chosen are $what"; j.pilot?.seated(got.joinToString(", ") { it.name }); j.worked = why.isBlank(); j.told = "Chose $what"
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
                val o = h.closely { h.tap(a, now, n, w.hold) }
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
                val o = h.closely { h.seek(Act.Seek(w.label), enough = { runner.noted }) }
                if (o.status != Status.DONE && runner.noted) { j.log += "began to look for \"${w.label}\""; return Next.Again }
                if (o.status != Status.DONE) missed(j, h, w.label)
                j.steps++; j.log += "find \"${w.label}\": " + if (o.status == Status.DONE) "it is on the screen now" else "it isn't on this page under that name"; runner.step(if (o.status == Status.DONE) "Found ${w.label.take(40)}" else "Looked for ${w.label.take(40)}", o.status == Status.DONE); j.worked = o.status == Status.DONE; j.told = "Here is ${w.label.take(40)}"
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
    private suspend fun places(h: Hands, n: Int, where: String): Pair<List<dev.tara.engine.play.Place>, String> {
        val list = dev.tara.engine.play.SeatList; val start = SystemClock.elapsedRealtime()
        fun now() = h.fresh().let { h.look()?.scene?.let(list::read).orEmpty() }
        val first = now().ifEmpty { return emptyList<dev.tara.engine.play.Place>() to "The seat map went away." }; var all = first; var cur = first
        val wide = h.screen().width(); val y = first.map { it.box.y }.sorted()[first.size / 2]
        /** Moves the map by [d] pixels to the left, and gives back how far it really went. */
        suspend fun move(d: Int): Int { val by = d.coerceIn(-wide * 6 / 10, wide * 6 / 10); h.glide(wide / 2 + by / 2, y, wide / 2 - by / 2, y, 260); h.settle(120, 700); val new = now().ifEmpty { return 0 }; val went = list.shift(cur, new)?.first ?: 0; cur = new; all = list.join(all, new); return went }
        for (way in listOf(1, -1)) for (i in 0..3) { val edge = if (way > 0) cur.any { it.box.right > wide - 70 } else cur.any { it.box.left < 70 }; if (!edge || kotlin.math.abs(move(way * wide * 55 / 100)) < 24) break }
        Log.i("Tara", "Hall: ${all.size} seats, ${all.count { it.free }} free, seen in ${SystemClock.elapsedRealtime() - start} ms")
        val got = list.pick(all, n, where).ifEmpty { return emptyList<dev.tara.engine.play.Place>() to "No ${if (n == 1) "such seat is" else "$n such seats side by side are"} free. Free now: ${list.tell(all).take(400)}" }
        for (want in got) {
            var tries = 0
            while (tries++ < 3) {
                var seat = cur.firstOrNull { it.name == want.name && it.kind == want.kind }
                for (k in 0..3) { val x = seat?.box?.x ?: (want.box.x - (list.shift(first, cur)?.first ?: 0)); if (seat != null && x in wide / 12..wide * 10 / 12) break; move(x - wide / 2); seat = cur.firstOrNull { it.name == want.name && it.kind == want.kind } }
                if (seat == null) break
                if (seat.mine) break
                h.buddy.fly(seat.box.x, seat.box.y); h.finger(seat.box.x, seat.box.y, 55); h.settle(160, 900); cur = now().ifEmpty { cur }
                if (cur.any { it.name == want.name && it.kind == want.kind && it.mine }) break
            }
        }
        val mine = cur.filter { it.mine }
        Log.i("Tara", "Wanted ${got.joinToString(" ") { it.name }}, chosen are ${mine.joinToString(" ") { it.name }}")
        return if (mine.map { it.name }.toSet() == got.map { it.name }.toSet() || mine.isEmpty()) got to "" else mine to if (mine.size > n) "The app is set to more tickets than wanted, so it chose ${mine.size} seats. Change the number of tickets first." else if (mine.size < n) "Only ${mine.size} of $n were taken." else ""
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
        val o = h.touch(t).first
        j.steps++; j.log += "opened ${hit.label}" + if (o.status == Status.DONE) "" else ": it didn't open"; runner.step("Opened ${hit.label}", o.status == Status.DONE)
        if (o.status == Status.DONE) { j.lesson += t; j.opened += hit.id }
        return o
    }

    companion object {
        const val TURNS = 45
        private val BESIDE = Regex("(?i)\\b(send|attach|emoji|sticker|gif|voice message|smiley)")
        /** Apps that sell seats in cinemas, halls and buses. */
        private val PARTS = Regex("(?i)\\b(?:and|then|after that|aur|phir|taruvata)\\b|,")
        private val SELLS = Regex("(?i)bt\\.bms|district|insider|pvr|inox|cinepolis|carnival|redbus|abhibus|ticketnew|paytm\\.insider|movie|ticket|irctc|makemytrip|goibibo|playground")
        private val UNSENT = Regex("(?i)^(?:not (?:sent|delivered)|(?:couldn't|could not|can't|failed to) send|message (?:not|failed)|tap to (?:retry|resend)|sending failed)")
        private val SEND = Regex("(?i)^(send|send message|send sms|send encrypted message|reply|post|send now)\\b")
        const val MOST = 8 * 60_000L
        /** Android's own questions about permissions and installing. A model never answers those. */
        val FORBIDDEN = setOf("com.google.android.permissioncontroller", "com.android.permissioncontroller", "com.google.android.packageinstaller", "com.android.packageinstaller")
        /** The phone's own settings. Many of their switches, the ones that matter most, take no touch while anything lies over the page. */
        fun settings(app: String) = app == "com.android.settings" || app.startsWith("com.samsung.accessibility") || app.endsWith(".settings") || app == "com.miui.securitycenter" || app == "com.coloros.safecenter" || app == "com.oplus.safecenter" || app == "com.iqoo.secure"
        /** Whether [app] is the part of a phone that asks for permissions or installs things. Makers have names of their own for it. */
        fun asks(app: String) = app in FORBIDDEN || "permissioncontroller" in app || "packageinstaller" in app || app == "com.lbe.security.miui" || "securitypermission" in app || app == "com.vivo.permissionmanager"
    }
}
