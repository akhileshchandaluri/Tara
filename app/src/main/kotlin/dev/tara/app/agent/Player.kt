package dev.tara.app.agent

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import dev.tara.app.Tara
import dev.tara.app.data.Outcome
import dev.tara.app.data.Pick
import dev.tara.app.data.Row
import dev.tara.app.data.Status
import dev.tara.app.data.Store
import dev.tara.app.phone.Door
import dev.tara.app.phone.Hands
import dev.tara.app.phone.Photo
import dev.tara.app.phone.done
import dev.tara.app.phone.no
import dev.tara.app.run.Runner
import dev.tara.engine.About
import dev.tara.engine.Act
import dev.tara.engine.Line
import dev.tara.engine.Names
import dev.tara.engine.Scene
import dev.tara.engine.Shield
import dev.tara.engine.play.BoardEye
import dev.tara.engine.play.BoardView
import dev.tara.engine.play.Chess
import dev.tara.engine.play.ChessEye
import dev.tara.engine.play.ChessMind
import dev.tara.engine.play.Lattice
import dev.tara.engine.play.PieceSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** What the way into a game means, whatever its buttons are called. */
private val WAY = listOf("play against the computer", "start the game")
private const val SURE = .7f
private val PEOPLE = Regex("(?i)\\b(?:online|friends?|live|rated|ranked|tournament|arena|multiplayer|world|opponents?|two players|2 players|nearby)\\b")

/**
 * Plays the game on the screen. Chess is played by Tara herself, on the phone: she finds the board in the picture, knows
 * the rules, thinks ahead and moves the pieces. Any other game she works out with FreeAI, one picture at a time.
 */
class Player(private val runner: Runner, private val store: Store, private val talk: Talk, private val worker: Worker) {
    private var mind: ChessMind? = null
    private val boards = Boards(runner, talk)

    /** A board that was found: where it is, and what stood on it. */
    private class Table(val photo: Photo, val lattice: Lattice, val view: BoardView) {
        fun x(col: Int) = photo.left + (lattice.x(col) * STEP).toInt()
        fun y(row: Int) = photo.top + (lattice.y(row) * STEP).toInt()
        val rows get() = photo.top + (lattice.top * STEP).toInt()..photo.top + (lattice.bottom * STEP).toInt()
    }

    private suspend fun table(h: Hands, near: Lattice? = null): Table? {
        val p = h.eyes.photo() ?: return null
        return withContext(Dispatchers.Default) {
            val px = p.pixels(STEP)
            val l = near?.takeIf { BoardEye.turns(px, it) > .8f } ?: BoardEye.checkered(px) ?: return@withContext null
            Table(p, l, BoardView.of(px, l))
        }
    }

    /** A quick look, for words that could be about a game. */
    suspend fun board(): Boolean { val h = Hands.ready() ?: return false; if (!h.eyes.able || h.front()?.let(h::home) != false) return false; return table(h)?.let { ChessEye.plausible(it.view) } == true }

    fun chessy(): Boolean { val h = Hands.live ?: return false; return h.front()?.let(h::home) == false && Regex("\\bchess\\b|lichess").containsMatchIn(about(h)) }

    private suspend fun seen(h: Hands): Table? = table(h)?.takeIf { ChessEye.plausible(it.view) }
    /** On a small screen the board is often just above or below what can be seen. */
    private suspend fun around(h: Hands, ways: List<dev.tara.engine.Way>): Table? {
        for (w in ways) { val moved = nudge(h, w == dev.tara.engine.Way.UP) ?: (h.scroll(Act.Scroll(w), w).status == Status.DONE); if (moved) seen(h)?.let { Log.i("Tara", "The board was further ${w.name.lowercase()}"); return it } }
        return null
    }

    /**
     * Moves the page a little, with a finger that starts on plain words: a board keeps every touch for itself, so a push that begins there moves nothing.
     * The first bit is tiny. If the page doesn't follow, it ends here, and pulling on would make a browser load it again and lose the game. Null without such words.
     */
    private suspend fun nudge(h: Hands, up: Boolean): Boolean? {
        val s = h.see()?.scene ?: return null; val d = if (up) 1 else -1
        val spot = s.nodes.filter { n -> s.visible(n) && !n.clickable && !n.editable && n.text.length in 3..70 && n.box.y in s.height * 16 / 100..s.height * 80 / 100 && !s.touchable(n).clickable }.minByOrNull { kotlin.math.abs(it.box.y - s.height * (if (up) 30 else 70) / 100) } ?: return null
        fun now() = h.fresh().let { h.look()?.scene?.let { x -> x.nodes.firstOrNull { it.text == spot.text && it.box.width == spot.box.width && x.visible(it) } }?.box?.y }
        h.glide(spot.box.x, spot.box.y, spot.box.x, spot.box.y + d * 80, 170); h.settle(120, 600); val y = now() ?: return true
        if (kotlin.math.abs(y - spot.box.y) < 24) return false
        val to = (y + d * s.height * 26 / 100).coerceIn(s.height * 10 / 100, s.height * 88 / 100); h.glide(spot.box.x, y, spot.box.x, to, 260); h.settle(150, 900); return true
    }

    /** Past the menu by herself: against the computer, and then start. Never against people, who didn't agree to play against her. */
    private suspend fun through(h: Hands, a: Act): Boolean {
        val used = HashMap<String, Int>()
        // A window can have a button with the name of the one that opened it. Those are two. And a page that has only just come sleeps through the first touch.
        fun spot(p: dev.tara.engine.Finger.Pick) = "${p.label} ${p.node.box.x / 40} ${p.node.box.y / 40}"
        fun next(s: dev.tara.engine.Scene) = WAY.firstNotNullOfOrNull { w -> dev.tara.engine.Finger.own?.pick(w, s)?.takeIf { it.sure > SURE && (used[spot(it)] ?: 0) < 2 && !PEOPLE.containsMatchIn(it.label) && !dev.tara.engine.Guard.spends(it.label, s.app) } }
        // A page in a browser comes in pieces, and its buttons come last.
        if ((a as? Act.Game)?.id in dev.tara.engine.BROWSERS) { val end = android.os.SystemClock.elapsedRealtime() + 9000; while (android.os.SystemClock.elapsedRealtime() < end && h.see()?.scene?.let(::next) == null && seen(h) == null) delay(200) }
        for (n in 0..4) {
            val end = android.os.SystemClock.elapsedRealtime() + (if (n == 0) 0 else 1200); do { if (seen(h) != null) return true } while (android.os.SystemClock.elapsedRealtime() < end && h.see()?.scene?.let { s -> WAY.any { w -> dev.tara.engine.Finger.own?.pick(w, s)?.let { it.sure > SURE && (used[spot(it)] ?: 0) < 2 } == true } } != true)
            val l = h.see() ?: return false; val s = l.scene; if (s.offLimits() != null) return false
            val p = next(s) ?: return false
            used.merge(spot(p), 1, Int::plus); Log.i("Tara", "On the way to the board: ${p.label}, ${(p.sure * 100).toInt()}%"); runner.saying("Tapping ${p.label.take(30)}")
            if (h.closely { h.tap(a, l, p.node) }.status == Status.FAILED) return false
            runner.step("Tapped ${p.label.take(30)}", true); h.settle(200, 2000)
        }
        return seen(h) != null
    }

    suspend fun play(a: Act.Game, allow: suspend (About, String) -> Boolean): Reply {
        val h = Hands.ready() ?: return Reply.Ends(a.no("Tara has no screen access."))
        if (!h.eyes.able) return Reply.Ends(a.no("Android 11 or newer is needed for Tara to see a game."))
        runner.saying("Looking at the board")
        var t = table(h)?.takeIf { ChessEye.plausible(it.view) }
        val chess = a.name == null || a.id != null && a.id == h.front() && t != null || Names.plain(a.name!!).contains("chess")
        if (t == null || !chess) {
            val said = a.name?.let(Names::plain)
            // "Open Chrome and play chess": in a browser a game is a page, and that has to be found first.
            if (a.id in dev.tara.engine.BROWSERS && said != null && (h.front() != a.id || said !in Names.plain(about(h)))) {
                runner.saying("Finding ${a.name} in ${Tara.apps.label(a.id!!)}")
                val o = Tara.errands.link(Act.Link(if (chess) "https://lichess.org/?any#ai" else dev.tara.engine.Site.WEB.link("play ${a.name} online free")), a.id); if (o.status != Status.SENT && o.status != Status.DONE) return Reply.Ends(o.copy(act = a))
                // The first start of a browser takes some phones ten seconds. Opening it a second time would only lose the page.
                if (!h.comes(a.id!!, 15_000)) return Reply.Ends(a.no("${Tara.apps.label(a.id!!)} didn't open."))
                h.settle(400, 7000); t = seen(h)
            }
            val here = h.front()
            // Asked for by name, and nothing in front has anything to do with it. A page in a browser counts too.
            if (said != null && here != a.id && a.id !in dev.tara.engine.BROWSERS && (here == null || h.home(here) || said !in Names.plain(about(h)))) {
                if (a.id == null) return missing(a, h)
                val o = open(h, a); if (o != null) return Reply.Ends(o)
                h.settle(200, 3000)
                t = table(h)?.takeIf { ChessEye.plausible(it.view) }
            }
            // A game that is under way has words for it on the page, so then the board can't be far.
            var looked = 0
            fun underWay() = Regex("\\b(?:starting position|resign|takeback|take back|your turn|white to move|black to move|offer draw|new game)\\b").containsMatchIn(about(h))
            if (chess && t == null && underWay()) t = around(h, listOf(dev.tara.engine.Way.UP, dev.tara.engine.Way.UP, dev.tara.engine.Way.DOWN, dev.tara.engine.Way.DOWN, dev.tara.engine.Way.DOWN))
            if (chess && t == null && (a.name != null || underWay() || about(h).let { "chess" in it })) {
                // A menu comes first in most apps. She knows its buttons. If hers don't lead there, getting past it is ordinary work, finished as soon as there is a board.
                val past = through(h, a); if (past) t = table(h)?.takeIf { ChessEye.plausible(it.view) }
                // The game has begun, but its board is still loading, or only a part of it can be seen.
                if (t == null) { val end = android.os.SystemClock.elapsedRealtime() + 2500; while (t == null && android.os.SystemClock.elapsedRealtime() < end) { delay(250); t = seen(h) } }
                if (t == null && underWay()) t = around(h, listOf(dev.tara.engine.Way.UP, dev.tara.engine.Way.UP, dev.tara.engine.Way.UP, dev.tara.engine.Way.DOWN, dev.tara.engine.Way.DOWN, dev.tara.engine.Way.DOWN))
                if (t == null) {
                if (a.id in dev.tara.engine.BROWSERS && !talk.reaches()) return Reply.Ends(a.no("The page doesn't load. Check your internet connection."))
                if (talk.link == null) return Reply.Ends(a.no("Open the board and ask again. With FreeAI connected, Tara finds her own way there."))
                val r = worker.reach(a, "Start a new game of chess against the computer on this phone, and get to the board. If a choice has to be made, take the easiest level and the white pieces.", allow) { seen(h) != null || underWay() && looked++ < 3 && around(h, listOf(dev.tara.engine.Way.UP)) != null }
                if (r != null) return r
                t = table(h)?.takeIf { ChessEye.plausible(it.view) }
                }
            }
        }
        if (t != null && chess) return chess(h, a, t, allow)
        return other(h, a, allow)
    }

    /** The words on the screen, for telling what kind of game this is. */
    private fun about(h: Hands): String = h.look()?.scene?.let { s -> Tara.apps.label(s.app).lowercase() + " " + s.nodes.filter { s.visible(it) }.joinToString(" ") { it.text.lowercase() }.take(4000) }.orEmpty()

    private suspend fun open(h: Hands, a: Act.Game): Outcome? {
        val i = a.id?.let(Tara.apps::launcher) ?: return a.no("${a.name} isn't on this phone.")
        runner.saying("Opening ${a.name}")
        return if (Door.open(i, a.name!!) == Door.Went.OPENED) null else a.no("${a.name} didn't open.")
    }

    private suspend fun missing(a: Act.Game, h: Hands): Reply {
        val chess = Names.plain(a.name!!).contains("chess")
        val options = (if (chess) listOf(Row("On lichess.org", "In the browser, against the computer")) else emptyList()) + Row("Find a ${a.name!!.lowercase()} app", "Opens the Play Store")
        val i = runner.ask(p = Pick("There's no ${a.name!!.lowercase()} app here", options)) as? Int ?: return Reply.Ends(Outcome(a, Status.STOPPED, "Left it there", null))
        if (!chess || i == 1) return Reply.Ends(Tara.errands.search(Act.Search(a.name!!, dev.tara.engine.Site.PLAY_STORE)).copy(act = a))
        Tara.errands.link(Act.Link("https://lichess.org/?any#ai"))
        h.settle(400, 6000)
        return Reply.Ends(a.done("Lichess is open", "Choose your side there, then ask Tara to play"))
    }

    // ---- Chess ----

    private suspend fun chess(h: Hands, a: Act.Game, first: Table, allow: suspend (About, String) -> Boolean): Reply {
        val app = h.front().orEmpty()
        val s = h.look()?.scene
        if (s != null && !a.hint) rated(s)?.let { return Reply.Ends(a.no(it)) }
        val eye = ChessEye(store.looks.value[app])
        var t = first
        if (!eye.begin(t.view) && !eye.join(t.view)) {
            // A game under way with pieces she has never seen. FreeAI names each kind once, and from then on she knows them.
            if (talk.link == null || !allow(About.PICTURE, "A small picture of the pieces")) return Reply.Ends(a.no("Tara doesn't know these pieces yet. Start a new game and she learns them at once."))
            runner.saying("Learning these pieces")
            val names = name(t) ?: return Reply.Ends(a.no("Tara couldn't make out these pieces. Start a new game and she learns them at once."))
            eye.learn(names)
            if (!eye.join(t.view)) return Reply.Ends(a.no("Tara couldn't make out this position. Start a new game and ask again."))
        }
        eye.look?.let { l -> store.looks.change { m -> (m - app + (app to l)).entries.toList().takeLast(8).associate { it.toPair() } } }
        Log.i("Tara", "Chess in $app, ${if (eye.whiteBelow) "white" else "black"} below: ${eye.game!!.fen()}")
        val mind = mind ?: ChessMind().also { mind = it }
        h.buddy.avoid(t.rows)
        runner.handsOn = true
        try {
            if (a.hint) return Reply.Ends(hint(h, a, eye, t, mind))
            if (a.move != null) return Reply.Ends(single(h, a, eye, t, mind, a.move!!))
            // On an analysis board nobody answers, so both sides are hers.
            var alone = nobody(h)
            if (alone) runner.step("Nobody plays against you on this board, so I move both sides", true)
            // How this app likes its pieces moved. Most take two taps, some only a drag.
            var carry = app in store.prefs.value.drags
            var refused = 0; var unclear = 0; var moved = SystemClock.elapsedRealtime(); var made = 0
            /** What she would play next, worked out while making sure of their move. */
            var ready: ChessMind.Thought? = null
            while (true) {
                runner.breathe()
                val g = eye.game!!
                g.end()?.let { return Reply.Ends(over(a, eye, it, made)) }
                if (g.whiteToMove == eye.whiteBelow || alone) {
                    val best = ready ?: think(mind, g, made) ?: continue
                    ready = null
                    val m = best.move; val words = g.words(m)
                    val (fc, fr) = eye.place(Chess.source(m)); val (tc, tr) = eye.place(Chess.target(m))
                    runner.saying(words); runner.plan(lead(best))
                    h.buddy.arrow(intArrayOf(t.x(fc), t.y(fr), t.x(tc), t.y(tr)))
                    runner.breathe()
                    if (carry) h.carry(t.x(fc), t.y(fr), t.x(tc), t.y(tr)) else h.taps(t.x(fc), t.y(fr), t.x(tc), t.y(tr), if (refused > 1) 320 else 110)
                    h.buddy.arrow(null)
                    if (Chess.promotes(m)) crown(h, eye, t, tc, tr)
                    when (val s = took(h, eye, t, m)) {
                        is Took.Yes -> { t = s.now; made++; refused = 0; unclear = 0; moved = SystemClock.elapsedRealtime(); runner.step(words, true); if (carry && app !in store.prefs.value.drags) store.prefs.change { it.copy(drags = it.drags + app) } }
                        // The board shows something else than expected. It is right and she is wrong, so she reads it again.
                        is Took.Lost -> { Log.i("Tara", "Lost track after ${eye.moves.takeLast(4)}: ${eye.puzzled(eye.game!!, s.now.view)}"); if (!eye.begin(s.now.view) && !eye.join(s.now.view)) unclear += 6 else { t = s.now; Log.i("Tara", "Read the board afresh: ${eye.game!!.fen()}") }; refused++ }
                        Took.No -> {
                            refused++
                            ended(h)?.let { return Reply.Ends(a.done(it, tally(eye, made))) }
                            Log.i("Tara", "The app didn't take ${g.san(m)} (${if (carry) "drag" else "taps"}), try $refused")
                            // A piece left picked up by a half-taken move would swallow the next tap.
                            if (refused % 2 == 0) carry = !carry
                            delay(250)
                        }
                    }
                    if (refused >= 6) return Reply.Ends(a.no("${Tara.apps.label(app)} doesn't take Tara's moves. She wanted ${words.replaceFirstChar(Char::lowercase)}."))
                    continue
                }
                runner.saying("Waiting for their move")
                val now = table(h, t.lattice)
                if (now == null) {
                    if (h.front() != app && h.front() != h.packageName) { runner.saying("Waiting for the board to come back"); if (SystemClock.elapsedRealtime() - moved > 90_000) return Reply.Ends(a.done("Stopped playing", "The board is gone. ${tally(eye, made)}")) }
                    else if (unclear++ > 12) ended(h)?.let { return Reply.Ends(a.done(it, tally(eye, made))) } ?: if (unclear > 40) return Reply.Ends(a.no("Tara can't see the board any more. ${tally(eye, made)}")) else Unit
                    delay(300); continue
                }
                when (val w = withContext(Dispatchers.Default) { eye.peek(now.view) }) {
                    is ChessEye.Now.Moved -> {
                        // It counts once the board has held still. Meanwhile she already thinks about her answer.
                        val (sure, next) = coroutineScope {
                            val ahead = async(Dispatchers.Default) { val c = g.copy(); for (x in w.moves) c.play(x); if (c.end() == null && c.whiteToMove == eye.whiteBelow) think(mind, c, made) else null }
                            val again = table(h, t.lattice)
                            val ok = again != null && withContext(Dispatchers.Default) { again.view.same(now.view) && eye.peek(again.view) == w }
                            if (!ok) ahead.cancel()
                            ok to if (ok) ahead.await() else null
                        }
                        if (sure) { eye.accept(w); ready = next; t = now; unclear = 0; moved = SystemClock.elapsedRealtime(); runner.step("They played ${w.names.last()}", true) }
                    }
                    ChessEye.Now.Same -> {
                        t = now; unclear = 0
                        val quiet = SystemClock.elapsedRealtime() - moved
                        if (quiet > 9000 && !alone && nobody(h)) { alone = true; runner.step("Nobody plays against you on this board, so I move both sides", true); continue }
                        if (quiet > 12_000) { ended(h)?.let { return Reply.Ends(a.done(it, tally(eye, made))) } }
                        if (quiet > 6 * 60_000) return Reply.Ends(a.done("Stopped waiting", "The other side hasn't moved for six minutes. ${tally(eye, made)}"))
                        if (quiet > 20_000) delay(500)
                    }
                    ChessEye.Now.Unclear -> {
                        unclear++
                        // Someone started again, went back a move, or the pieces changed. The board itself says where things stand.
                        if (unclear > 4) { val fresh = table(h) ?: continue; if (fresh.view.same(now.view)) { if (eye.begin(fresh.view) || eye.join(fresh.view)) { Log.i("Tara", "Read the board afresh: ${eye.game!!.fen()}"); t = fresh; unclear = 0; moved = SystemClock.elapsedRealtime() } else if (unclear > 30) return Reply.Ends(ended(h)?.let { a.done(it, tally(eye, made)) } ?: a.no("Tara lost track of the game. ${tally(eye, made)}")) } }
                    }
                }
            }
        } finally { h.buddy.arrow(null); h.buddy.avoid(null) }
    }

    private suspend fun think(mind: ChessMind, g: Chess, made: Int): ChessMind.Thought? { val on = currentCoroutineContext(); return withContext(Dispatchers.Default) { mind.think(g, if (made < 3) 350 else 650) { !on.isActive } } }

    private sealed interface Took { class Yes(val now: Table) : Took; class Lost(val now: Table) : Took; data object No : Took }

    /** Waits for the app to show move [m]. A quick answer that is already on the board is left for the next look. */
    private suspend fun took(h: Hands, eye: ChessEye, t: Table, m: Int): Took {
        val end = SystemClock.elapsedRealtime() + 3400; var same = 0; var last: Table? = null; var odd = 0
        while (SystemClock.elapsedRealtime() < end) {
            val now = table(h, t.lattice) ?: continue
            when (val w = withContext(Dispatchers.Default) { eye.peek(now.view) }) {
                is ChessEye.Now.Moved -> {
                    if (w.moves[0] == m) { eye.accept(ChessEye.Now.Moved(listOf(m), w.names.take(1))); return Took.Yes(now) }
                    // Another move than hers. Real only if it stays, not if it is her own piece halfway.
                    if (last?.view?.same(now.view) == true) { eye.accept(w); return Took.Yes(now) }
                }
                ChessEye.Now.Same -> if (++same >= 3) return Took.No
                ChessEye.Now.Unclear -> { same = 0; if (last?.view?.same(now.view) == true && ++odd >= 2) return Took.Lost(now) }
            }
            last = now
        }
        return last?.takeIf { eye.peek(it.view) == ChessEye.Now.Unclear }?.let { Took.Lost(it) } ?: Took.No
    }

    /** A pawn that arrives becomes a queen. Apps ask in different ways: on the board, in a dialog, or not at all. */
    private suspend fun crown(h: Hands, eye: ChessEye, t: Table, col: Int, row: Int) {
        delay(420)
        val said = h.look()?.scene?.let { s -> (s.find("queen") as? dev.tara.engine.Found.One)?.node }
        if (said != null) { h.finger(said.box.x, said.box.y); return }
        val now = table(h, t.lattice) ?: return
        val want = Chess.QUEEN or (if (eye.whiteBelow) 0 else Chess.BLACK)
        val hits = now.view.cells.indices.filter { i -> eye.seen(now.view.cells[i]) == want && eye.seen(t.view.cells[i]) != want }
        val i = hits.minByOrNull { kotlin.math.abs(it % 8 - col) + kotlin.math.abs(it / 8 - row) } ?: return
        h.finger(t.x(i % 8), t.y(i / 8))
    }

    /** Boards for trying things out, where no one else is going to move. */
    private fun nobody(h: Hands) = Regex("\\b(?:analysis|pass and play|two players?|2 players?|over the board|board editor|opening explorer|explorer)\\b").containsMatchIn(about(h)) && !Regex("\\b(?:thinking|your turn|waiting for)\\b").containsMatchIn(about(h))

    /** One move, and then it is her owner's game again. */
    private suspend fun single(h: Hands, a: Act.Game, eye: ChessEye, first: Table, mind: ChessMind, words: String): Outcome {
        var t = first; val g = eye.game!!
        g.end()?.let { return over(a, eye, it, 0) }
        val fits = dev.tara.engine.play.ChessWords.fits(g, words)
        if (fits != null && fits.isEmpty()) return a.no("That move isn't possible here.")
        if (g.whiteToMove != eye.whiteBelow && !nobody(h)) return a.done("It's their move", "Ask again once they've played")
        val m = when { fits == null -> think(mind, g, 5)?.move; fits.size == 1 -> fits[0]
            // Several would fit "move the knight", so she takes the one that leaves the other side worst off.
            else -> withContext(Dispatchers.Default) { fits.take(24).minByOrNull { x -> val c = g.copy(); c.play(x); if (c.end() == Chess.End.MATE) -99_999 else mind.think(c, 900 / minOf(fits.size, 24))?.score ?: 0 } } } ?: return a.no("There's no move to make.")
        val said = g.words(m); val (fc, fr) = eye.place(Chess.source(m)); val (tc, tr) = eye.place(Chess.target(m)); val app = h.front().orEmpty()
        var carry = app in store.prefs.value.drags
        runner.saying(said); h.buddy.arrow(intArrayOf(t.x(fc), t.y(fr), t.x(tc), t.y(tr)))
        for (k in 0..3) {
            if (carry) h.carry(t.x(fc), t.y(fr), t.x(tc), t.y(tr)) else h.taps(t.x(fc), t.y(fr), t.x(tc), t.y(tr), if (k > 1) 320 else 110)
            h.buddy.arrow(null); if (Chess.promotes(m)) crown(h, eye, t, tc, tr)
            when (val s = took(h, eye, t, m)) { is Took.Yes -> { t = s.now; if (carry) store.prefs.change { it.copy(drags = it.drags + app) }; return a.done(said, "One move, as you asked") }; is Took.Lost -> return a.done(said, "The board looks different now"); Took.No -> { if (k % 2 == 0) carry = !carry; delay(250) } }
        }
        return a.no("${Tara.apps.label(app)} doesn't take that move.")
    }

    private suspend fun hint(h: Hands, a: Act.Game, eye: ChessEye, t: Table, mind: ChessMind): Outcome {
        val g = eye.game!!
        g.end()?.let { return over(a, eye, it, 0) }
        if (g.whiteToMove != eye.whiteBelow) return a.done("It's their move", "Ask again once they've played")
        val best = withContext(Dispatchers.Default) { mind.think(g, 1200) } ?: return a.no("There's no move to make.")
        val (fc, fr) = eye.place(Chess.source(best.move)); val (tc, tr) = eye.place(Chess.target(best.move))
        h.buddy.arrow(intArrayOf(t.x(fc), t.y(fr), t.x(tc), t.y(tr)))
        // Long enough to look and to move. The arrow leaves as soon as the board changes.
        val end = SystemClock.elapsedRealtime() + 15_000
        runner.saying(g.words(best.move)); runner.plan(lead(best)); runner.handsOn = false
        while (SystemClock.elapsedRealtime() < end) { delay(500); if (table(h, t.lattice)?.view?.let { v -> eye.watch(v) } is ChessEye.Now.Moved) break }
        return a.done(g.words(best.move).takeIf { eye.moves.isEmpty() } ?: "Played ${eye.moves.first()}", lead(best))
    }

    private fun lead(t: ChessMind.Thought): String = when {
        t.book -> "A known opening"
        t.mate != null -> if (t.mate!! > 0) "Checkmate in ${t.mate}" else "Holding on"
        t.score > 500 -> "Winning"; t.score > 150 -> "Clearly ahead"; t.score > 50 -> "A little ahead"; t.score > -50 -> "About even"; t.score > -150 -> "A little behind"; else -> "Behind, looking for a way back"
    }
    private fun tally(eye: ChessEye, made: Int) = "$made move${if (made == 1) "" else "s"} as ${if (eye.whiteBelow) "white" else "black"}"
    private fun over(a: Act, eye: ChessEye, e: Chess.End, made: Int): Outcome {
        val won = eye.game!!.whiteToMove != eye.whiteBelow
        return a.done(when (e) { Chess.End.MATE -> if (won) "Checkmate. We won" else "Checkmate. They won"; Chess.End.STALEMATE -> "Stalemate, a draw"; Chess.End.DRAW -> "A draw" }, tally(eye, made))
    }

    /** What the app itself says about how the game ended. */
    private fun ended(h: Hands): String? {
        val s = h.look()?.scene ?: return null
        return s.nodes.filter { s.visible(it) }.map { it.text.trim() }.firstOrNull { it.length in 4..80 && Regex("(?i)\\b(checkmate|stalemate|draw\\b|you (won|win|lost|lose)|game over|resign(s|ed)|time.?out|out of time|abandoned|aborted|victory|defeat|is victorious|white wins|black wins)").containsMatchIn(it) }
    }

    /** Engine moves in a rated game against a person are cheating, and get the owner's account closed. */
    private fun rated(s: Scene): String? {
        val said = s.nodes.filter { s.visible(it) && it.text.length < 120 }.joinToString(" | ") { it.text }
        val person = Regex("(?i)\\b(rated|ranked|tournament|arena)\\b").containsMatchIn(said) && !Regex("(?i)\\b(casual|unrated|computer|stockfish|bot|engine|practice|offline|level \\d|a\\.?i\\.?)\\b").containsMatchIn(said)
        return if (person) "This looks like a rated game against a person. Getting moves from a computer there is cheating, so this one is yours. Tara plays against computers and in friendly games." else null
    }

    /** Has FreeAI name each different piece once, from a numbered sheet of cut-out squares. */
    private suspend fun name(t: Table): List<PieceSample>? {
        class Kind(val cell: dev.tara.engine.play.Cell, val at: Int, val sample: PieceSample)
        val kinds = ArrayList<Kind>()
        for ((i, c) in t.view.cells.withIndex()) if (c.full && kinds.none { k -> c.match(k.cell.shape).let { f -> f.off < .07f && k.sample.unlike(c, f) < 16f } }) kinds += Kind(c, i, PieceSample.of(1, false, c))
        if (kinds.size !in 2..26) return null
        val size = 96; val cols = 6; val sheet = Bitmap.createBitmap(cols * size, ((kinds.size + cols - 1) / cols) * (size + 26), Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet); c.drawColor(Color.WHITE); val ink = Paint().apply { color = Color.BLACK; textSize = 22f; isAntiAlias = true; isFakeBoldText = true }; val cell = (t.lattice.cell * STEP).toInt()
        kinds.forEachIndexed { n, k -> val x = (t.lattice.left * STEP + (k.at % 8) * cell).toInt(); val y = (t.lattice.top * STEP + (k.at / 8) * cell).toInt(); val ox = (n % cols) * size; val oy = (n / cols) * (size + 26); c.drawText("${n + 1}", ox + 6f, oy + 21f, ink); c.drawBitmap(t.photo.bitmap, Rect(x, y, x + cell, y + cell), Rect(ox + 3, oy + 26, ox + size - 3, oy + 20 + size), Paint(Paint.FILTER_BITMAP_FLAG)) }
        val out = ByteArrayOutputStream(); sheet.compress(Bitmap.CompressFormat.JPEG, 85, out)
        val q = "These are ${kinds.size} squares cut from one chess board, numbered above each. Say which piece stands on each, one per line, like: 1: white knight. Use only white or black, and pawn, knight, bishop, rook, queen or king. Each kind looks different, so no two numbers have the same answer unless only the square behind differs."
        val said = talk.ask(listOf(Line("user", q, "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))), 500, "Naming chess pieces", "A picture of the pieces") as? Said.Words ?: return null
        val got = Regex("(?i)(\\d+)\\s*[:.)-]\\s*(white|black)\\s+(pawn|knight|bishop|rook|queen|king)").findAll(said.text).associate { m -> m.groupValues[1].toInt() to ((listOf("pawn", "knight", "bishop", "rook", "queen", "king").indexOf(m.groupValues[3].lowercase()) + 1) to m.groupValues[2].equals("black", true)) }
        Log.i("Tara", "Pieces named: $got")
        if (got.size < kinds.size) return null
        return kinds.mapIndexed { n, k -> got.getValue(n + 1).let { (kind, black) -> PieceSample.of(kind, black, k.cell) } }
    }

    // ---- Every other game ----

    private suspend fun other(h: Hands, a: Act.Game, allow: suspend (About, String) -> Boolean): Reply {
        if (talk.link == null) return Reply.Ends(a.no("Tara plays chess by herself. For other games she needs FreeAI connected."))
        if (!allow(About.PICTURE, "A small picture of the game after each move")) return Reply.Ends(Outcome(a, Status.STOPPED, "Left as it was", null))
        runner.saying("Looking at the game")
        // First the games she can think through herself. For the rest FreeAI plays, and knows where the squares are.
        fun known() = a.name ?: h.look()?.scene?.words?.firstOrNull { dev.tara.engine.play.Pastime.of(it) != null && it.length < 40 }
        var f = boards.find(h, known())
        // A menu, a tip or an advert may still be in front of the board.
        if (!a.hint && (f == null || f.grid == null && (f.kind ?: known()?.let(dev.tara.engine.play.Pastime::of)) != null)) {
            val r = worker.work(a, "Get to the board of this game (${f?.name ?: known() ?: "the one on the screen"}) so that it can be played. Close adverts, tips and dialogs, and start a new game if there is only a menu. Don't make a move yet. The goal is reached as soon as the board itself is in plain sight.", null, null, Shield(), allow, eyes = true, turns = 9)
            if ((r as? Reply.Ends)?.outcome?.status == Status.DONE) f = boards.find(h, known())
        }
        if (f != null) boards.play(h, a, f)?.let { return it }
        val what = f?.name ?: a.name ?: Tara.apps.label(h.front().orEmpty())
        val goal = if (a.hint) "This is a game ($what). Work out the best next move from the picture. Don't touch anything. Reply done: with the move in a few plain words, and why."
        else "Play this game for the owner: $what. Work out the rules from the picture. Make one good move at a time, then look at the result. If it is the other side's turn, wait 2. Close adverts. Keep playing until the game is over or can't go on, then reply done: with how it ended. Never buy anything or spend coins or gems."
        runner.handsOn = !a.hint
        return worker.work(a, goal, null, null, Shield(), allow, eyes = true, turns = 160)
    }

    private companion object { /** Pictures are read at half size: plenty for a board, and four times less to look at. */ const val STEP = 2 }
}
