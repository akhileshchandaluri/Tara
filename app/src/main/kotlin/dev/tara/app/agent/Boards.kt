package dev.tara.app.agent

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import dev.tara.app.data.Outcome
import dev.tara.app.data.Pick
import dev.tara.app.data.Row
import dev.tara.app.phone.Hands
import dev.tara.app.phone.Photo
import dev.tara.app.phone.done
import dev.tara.app.phone.no
import dev.tara.app.run.Runner
import dev.tara.engine.Act
import dev.tara.engine.Line
import dev.tara.engine.Say
import dev.tara.engine.play.Four
import dev.tara.engine.play.GridEye
import dev.tara.engine.play.Lattice
import dev.tara.engine.play.Merge
import dev.tara.engine.play.Mines
import dev.tara.engine.play.Noughts
import dev.tara.engine.play.Pastime
import dev.tara.engine.play.Reversi
import dev.tara.engine.play.Sorts
import dev.tara.engine.play.Sudoku
import dev.tara.engine.play.Triples
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/**
 * Every board game but chess. FreeAI says once what the game is and where its board is. From then on Tara measures the
 * board, reads the squares and works out the moves by herself, on the phone, about one a second.
 */
class Boards(private val runner: Runner, private val talk: Talk) {

    /** A game that was recognised, and its board as it lies on the pictures of the screen. */
    class Found(val name: String, val kind: Pastime?, val grid: Lattice?, /** What the owner plays with, as far as the picture shows. */ val mine: String?)

    /** What things look like in each app, kept while Tara runs, so a second game starts at once. */
    private val known = HashMap<String, Sorts>()

    /** [name] is what the game is called, when that is known already. */
    suspend fun find(h: Hands, name: String? = null): Found? {
        val sure = name?.let(Pastime::of)
        // Now and then the answer comes without the board. Asking once more costs three seconds and usually brings it.
        return look(h, sure)?.let { f -> if (f.grid == null && (f.kind ?: sure) != null) look(h, sure ?: f.kind) ?: f else f }
    }

    private suspend fun look(h: Hands, sure: Pastime?): Found? {
        val p = h.eyes.still(1200) ?: return null
        val image = withContext(Dispatchers.Default) { h.eyes.small(p, h.see()?.scene, 480) }
        val q = "This is a phone screen with a game on it. Reply with exactly these four lines and nothing else:\ngame: what the game is called in general, such as chess or solitaire\ngrid: ROWS x COLUMNS of the squares it is played on, or none\nedges: LEFT TOP RIGHT BOTTOM of that grid alone, without anything around it, on a scale where the left edge of the picture is 0, the right edge 1000, the top 0 and the bottom 1000\nmine: what the player holding this phone plays with, such as X or red or white, or unknown" + if (sure == null) "" else "\nThis one is ${sure.name.lowercase().let { if (it == "merge") "2048" else if (it == "mines") "minesweeper" else if (it == "triples") "a match three game" else if (it == "four") "four in a row" else it }}, which is played on a grid. The grid may be large, with small squares."
        val said = talk.ask(listOf(Line("user", q, image)), 200, "Which game is this", "A picture of the game", heat = .1) as? Said.Words ?: return null
        Log.i("Tara", "The game: ${said.text.replace("\n", " / ").take(240)}, ${said.ms} ms")
        fun line(k: String) = Regex("(?im)^\\W*$k\\W*:\\s*(.+)$").find(said.text)?.groupValues?.get(1)?.trim()
        val name = line("game") ?: return null
        val size = line("grid")?.let { Regex("(\\d+)\\s*[x×by]+\\s*(\\d+)").find(it) }?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }?.takeIf { it.first in 2..30 && it.second in 2..30 }
        val e = line("edges")?.let { Regex("\\d+(?:\\.\\d+)?").findAll(it).map { m -> m.value.toFloat() / 1000 }.toList() }?.takeIf { it.size == 4 && it[2] > it[0] + .1f && it[3] > it[1] + .05f }
        val kind = Pastime.of(name) ?: sure; val fixed = kind?.size
        val grid = if (size == null && fixed == null || e == null) null else withContext(Dispatchers.Default) {
            val cols = fixed?.first ?: size!!.second; val rows = fixed?.second ?: size!!.first
            var l = Lattice(e[0] * p.width, e[1] * p.height, (e[2] - e[0]) * p.width / cols, cols, rows, (e[3] - e[1]) * p.height / rows)
            val px = p.pixels(2)
            if (kind == Pastime.MINES || kind == Pastime.TRIPLES && abs(l.tall / l.cell - 1) > .07f) GridEye.count(px, l.times(.5f))?.let { return@withContext it.times(2f) }
            // Squares are square. When they don't come out that way, the width is the side to trust, because pictures of screens are narrow.
            if (l.tall < l.cell * .8f || l.tall > l.cell * 1.25f) l = Lattice(l.left, if (l.tall < l.cell) (l.bottom - l.cell * l.rows).coerceAtLeast(0f) else l.top, l.cell, l.cols, l.rows, l.cell)
            GridEye.settle(px, l.times(.5f)).times(2f)
        }
        if (grid != null) Log.i("Tara", "Its board: ${grid.cols} by ${grid.rows}, from ${grid.left.toInt()}, ${grid.top.toInt()}, squares ${grid.cell.toInt()} by ${grid.tall.toInt()}")
        return Found(name, kind, grid, line("mine")?.lowercase()?.takeIf { it != "unknown" && it != "none" })
    }

    // ---- Seeing the board ----

    private inner class Board(val h: Hands, val a: Act, val grid: Lattice, val sorts: Sorts) {
        var photo: Photo? = null; val half = grid.times(.5f); val app = h.front()
        fun x(at: Int) = (photo?.left ?: 0) + grid.x(at % grid.cols).toInt()
        fun y(at: Int) = (photo?.top ?: 0) + grid.y(at / grid.cols).toInt()
        val rows get() = (photo?.top ?: 0) + grid.top.toInt()..(photo?.top ?: 0) + grid.bottom.toInt()

        suspend fun look(): IntArray? { val p = h.eyes.photo() ?: return null; photo = p; return withContext(Dispatchers.Default) { GridEye.tiles(p.pixels(2), half).map { sorts.of(it, add = false).let { i -> if (i >= 0) i else -1 } }.toIntArray() } }
        /** Reads until two pictures in a row agree, so nothing that is still moving is taken for real. New things are added only then. */
        suspend fun still(most: Long = 2600, not: IntArray? = null): IntArray? {
            val end = SystemClock.elapsedRealtime() + most; var last: Sorts? = null; var before: IntArray? = null
            while (true) {
                val p = h.eyes.photo() ?: return null; photo = p
                val tiles = withContext(Dispatchers.Default) { GridEye.tiles(p.pixels(2), half) }
                val own = Sorts(); val now = tiles.map { own.of(it) }.toIntArray()
                val same = before != null && now.contentEquals(before) && own.all.indices.all { i -> own.all[i].tile.unlike(last!!.all[i].tile) < 1f }
                if (same) { val r = tiles.map { sorts.of(it) }.toIntArray(); if (not == null || !r.contentEquals(not) || SystemClock.elapsedRealtime() > end) return r }
                else if (SystemClock.elapsedRealtime() > end) return if (not != null) tiles.map { sorts.of(it) }.toIntArray() else null
                last = own; before = now
            }
        }
        /** Reads without learning anything new. What Tara doesn't know is -1. */
        suspend fun steady(most: Long): IntArray? { val end = SystemClock.elapsedRealtime() + most; var last: IntArray? = null; while (true) { val r = look() ?: return null; if (last != null && r.contentEquals(last) || SystemClock.elapsedRealtime() > end) return r; last = r } }
        suspend fun tap(at: Int) { h.buddy.fly(x(at), y(at)); h.finger(x(at), y(at), 50) }
        fun gone() = h.front() != app && h.front() != h.packageName
    }

    /** What the app itself says about how it ended. */
    private fun ended(h: Hands): String? { val s = h.look()?.scene ?: return null; return s.nodes.filter { s.visible(it) }.map { it.text.trim() }.firstOrNull { it.length in 3..70 && Regex("(?i)\\b(you (won|win|lost|lose|did it|solved)|game over|level (complete|failed|cleared)|it['’]?s a (draw|tie)|draw|tie game|no (more )?moves|out of moves|congratulations|solved|well done|try again|time['’]?s up|x wins|o wins|(red|yellow|black|white) wins)\\b").containsMatchIn(it) } }

    /** Asks FreeAI what each different thing on the board is, from a numbered sheet of cut-out squares. */
    private suspend fun name(b: Board, seen: IntArray, words: String, game: String): Boolean {
        val p = b.photo ?: return false
        val new = seen.distinct().filter { it >= 0 && b.sorts.all[it].name == null }; if (new.isEmpty()) return true
        if (new.size > 24) return false
        runner.saying("Learning these pieces")
        val size = 104; val cols = 6; val sheet = Bitmap.createBitmap(cols * size, ((new.size + cols - 1) / cols) * (size + 28), Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet); c.drawColor(Color.WHITE); val ink = Paint().apply { color = Color.BLACK; textSize = 23f; isAntiAlias = true; isFakeBoldText = true }
        new.forEachIndexed { n, k -> val at = seen.indexOf(k); val x = (b.grid.left + at % b.grid.cols * b.grid.cell).toInt(); val y = (b.grid.top + at / b.grid.cols * b.grid.tall).toInt(); val ox = n % cols * size; val oy = n / cols * (size + 28); c.drawText("${n + 1}", ox + 6f, oy + 22f, ink); c.drawBitmap(p.bitmap, Rect(x, y, (x + b.grid.cell).toInt(), (y + b.grid.tall).toInt()), Rect(ox + 3, oy + 28, ox + size - 3, oy + 22 + size), Paint(Paint.FILTER_BITMAP_FLAG)) }
        val out = ByteArrayOutputStream(); sheet.compress(Bitmap.CompressFormat.JPEG, 88, out)
        val q = "These are ${new.size} squares cut from one $game board, numbered above each. Say what is on each, one per line, like: 1: ${words.substringBefore(',')}. Use only these words: $words."
        val said = talk.ask(listOf(Line("user", q, "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))), 400, "Naming the pieces", "A picture of the pieces", heat = .0) as? Said.Words ?: return false
        val got = Regex("(?m)^\\W*(\\d+)\\s*[:.)-]\\s*(.+?)\\s*$").findAll(said.text).associate { it.groupValues[1].toInt() to it.groupValues[2].lowercase().trim(' ', '.', '"') }
        Log.i("Tara", "On the board: $got")
        new.forEachIndexed { n, k -> b.sorts.all[k].name = got[n + 1] }
        return new.all { b.sorts.all[it].name != null }
    }

    // ---- Playing ----

    /** Plays [f] to its end. Null when Tara has no mind of her own for this game, or can't read its board. */
    suspend fun play(h: Hands, a: Act.Game, f: Found): Reply? {
        val grid = f.grid ?: return null; val kind = f.kind ?: return null
        val b = Board(h, a, grid, known.getOrPut("${h.front()} $kind") { Sorts() })
        runner.handsOn = true
        h.buddy.avoid(grid.top.toInt()..grid.bottom.toInt())
        try {
            return when (kind) {
                Pastime.MERGE -> if (grid.cols == 4 && grid.rows == 4) merge(b, a) else null
                Pastime.NOUGHTS -> if (grid.cols == 3 && grid.rows == 3) duel(b, a, f, "empty, X, O", { it.clone().let(Noughts::best) }, { _, m -> m }, { Noughts.over(it) }, { it, w -> Noughts.won(it, w) }) else null
                Pastime.FOUR -> Four(grid.cols, grid.rows).let { g -> if (grid.cols !in 4..9) null else duel(b, a, f, "empty, red, yellow, blue, green, black, white", { g.best(it.clone(), 700) }, { s, m -> g.drop(s, m) ?: m }, { g.won(it, 1) || g.won(it, 2) || 0 !in it }, { it, w -> g.won(it, w) }) }
                Pastime.REVERSI -> if (grid.cols == 8 && grid.rows == 8) duel(b, a, f, "empty, black disc, white disc, small dot", { Reversi.best(it.clone(), 5) }, { _, m -> m }, { x -> 0 !in x || (0..63).none { Reversi.flips(x, it, 1).isNotEmpty() || Reversi.flips(x, it, 2).isNotEmpty() } }, { x, w -> x.count { it == w } * 2 > x.count { it > 0 } }, passes = true) else null
                Pastime.TRIPLES -> triples(b, a)
                Pastime.MINES -> mines(b, a)
                Pastime.SUDOKU -> if (grid.cols == 9 && grid.rows == 9) sudoku(b, a) else null
                Pastime.CHESS -> null
            }
        } finally { h.buddy.avoid(null); h.buddy.arrow(null) }
    }

    private fun ends(o: Outcome) = Reply.Ends(o)
    private fun way(t: Merge.To) = when (t) { Merge.To.LEFT -> "left"; Merge.To.RIGHT -> "right"; Merge.To.UP -> "up"; Merge.To.DOWN -> "down" }

    /** 2048. After the first tiles are named every other one follows from the rules: two that merge make the next. */
    private suspend fun merge(b: Board, a: Act.Game): Reply? {
        val worth = HashMap<Int, Int>()
        suspend fun names(s: IntArray): Boolean { if (s.any { it !in worth && b.sorts.all[it].name == null } && !name(b, s, "empty, 2, 4, 8, 16, 32, 64, 128, 256, 512, 1024, 2048", "2048")) return false; for (i in s.distinct()) if (i !in worth) { val n = b.sorts.all[i].name ?: return false; worth[i] = if ("empty" in n) 0 else n.filter(Char::isDigit).toIntOrNull()?.takeIf { it > 1 && Integer.bitCount(it) == 1 }?.let { 31 - Integer.numberOfLeadingZeros(it) } ?: return false }; return true }
        var s = b.still() ?: return null
        if (!names(s)) return null
        val barred = HashSet<Merge.To>(); var made = 0; val start = SystemClock.elapsedRealtime()
        fun big(v: IntArray) = Say.number(1L shl v.max())
        while (true) {
            runner.breathe()
            val v = IntArray(16) { worth.getValue(s[it]) }
            if (a.hint) { val t = Merge.best(v) ?: return ends(a.done("No moves left", null)); return ends(a.done("Swipe ${way(t)}", "Highest tile ${big(v)}")) }
            val best = Merge.best(v)?.takeIf { it !in barred } ?: Merge.To.entries.firstOrNull { it !in barred && !Merge.slide(v, it).contentEquals(v) }
            if (best == null) return ends(a.done(if (v.max() >= 11) "Made ${big(v)}" else "No moves left", "Highest tile ${big(v)}, ${Say.count(made.toLong(), "move")}"))
            if (v.max() >= 11 && made > 0 && ended(b.h) != null) return ends(a.done("Made ${big(v)}", Say.count(made.toLong(), "move")))
            if (SystemClock.elapsedRealtime() - start > MOST) return ends(a.done("Reached ${big(v)}", "${Say.count(made.toLong(), "move")} so far. Say “play” to go on"))
            runner.saying("Swiping ${way(best)}"); runner.plan("Highest tile ${big(v)}")
            val cx = b.x(0) + (b.grid.cell * 1.5f).toInt(); val cy = b.y(0) + (b.grid.tall * 1.5f).toInt(); val d = (b.grid.cell * 1.25f).toInt()
            when (best) { Merge.To.LEFT -> b.h.finger(cx + d, cy, 90, cx - d, cy); Merge.To.RIGHT -> b.h.finger(cx - d, cy, 90, cx + d, cy); Merge.To.UP -> b.h.finger(cx, cy + d, 90, cx, cy - d); Merge.To.DOWN -> b.h.finger(cx, cy - d, 90, cx, cy + d) }
            // One look is enough when it shows exactly what the rules say: everything merged as it should, and one new tile.
            delay(130)
            val want = Merge.slide(v, best)
            val quick = b.look()?.takeIf { q -> q.all { it >= 0 && it in worth } && (0..15).count { worth[q[it]] != want[it] } == 1 && (0..15).all { worth[q[it]] == want[it] || want[it] == 0 && worth.getValue(q[it]) in 1..2 } }
            val now = quick ?: b.still(2400, not = s)
            if (now == null || now.contentEquals(s)) { barred += best; if (b.gone()) return ends(a.done("Stopped playing", "The board is gone. Highest tile ${big(v)}")); continue }
            barred.clear(); made++
            // What a new tile is worth follows from what went into it.
            for (i in 0..15) if (now[i] !in worth) { if (want[i] > 0) worth[now[i]] = want[i] else worth[now[i]] = if (worth.containsValue(1)) 2 else 1 }
            val wrong = (0..15).count { want[it] > 0 && worth[now[it]] != want[it] }
            if (wrong > 2) Log.i("Tara", "2048: $wrong squares are not as expected")
            if (made % 25 == 0) runner.step("${Say.count(made.toLong(), "move")}, highest tile ${big(IntArray(16) { worth.getValue(now[it]) })}", true)
            s = now
        }
    }

    /**
     * A game of two sides on a board: noughts and crosses, four in a row, reversi. Which pieces are ours shows as soon as
     * the first one of them lands where Tara put it.
     */
    private suspend fun duel(b: Board, a: Act.Game, f: Found, words: String, best: (IntArray) -> Int?, lands: (IntArray, Int) -> Int, over: (IntArray) -> Boolean, won: (IntArray, Int) -> Boolean, passes: Boolean = false): Reply? {
        var s = b.still() ?: return null
        val role = HashMap<Int, Int>()
        if (s.distinct().size == 1) role[s[0]] = 0
        else {
            if (!name(b, s, words, f.name)) return null
            val kinds = s.distinct().associateWith { b.sorts.all[it].name!! }
            val sides = kinds.values.filter { "empty" !in it && "dot" !in it }.distinct()
            for ((k, n) in kinds) if ("empty" in n || "dot" in n) role[k] = 0
            if (sides.size > 2) return null
            // Reversi marks the squares where the owner may play. Which colour can play exactly there is theirs.
            val dots = s.indices.filter { "dot" in kinds.getValue(s[it]) }
            val shown = if (!passes || sides.size < 2) null else sides.firstOrNull { side -> val v = IntArray(s.size) { i -> kinds.getValue(s[i]).let { n -> if (n == side) 1 else if (n in sides) 2 else 0 } }; val may = v.indices.filter { Reversi.flips(v, it, 1).isNotEmpty() }; if (dots.isEmpty()) "black" in side && v.count { it > 0 } == 4 else may == dots }
            val mine = if (sides.isEmpty()) null else shown ?: f.mine?.let { m -> sides.firstOrNull { it.substringBefore(' ') in m || m in it } } ?: when {
                sides.size == 1 -> null
                else -> (runner.ask(p = Pick("Which are yours?", sides.map { Row(it.replaceFirstChar(Char::uppercase), null) })) as? Int)?.let(sides::getOrNull) ?: return ends(Outcome(a, dev.tara.app.data.Status.STOPPED, "Left it there", null))
            }
            for ((k, n) in kinds) if (n in sides) role[k] = if (mine == null) 2 else if (n == mine) 1 else 2
        }
        /** The other colour turned out to be ours. */
        fun swap() { for (k in role.keys.toList()) role[k] = when (role[k]) { 1 -> 2; 2 -> 1; else -> 0 }; Log.i("Tara", "The other colour is ours") }
        var swapped = false
        var made = 0; var refused = 0; var waiting = 0; var first: Boolean? = null; var expect = -1; var quiet = SystemClock.elapsedRealtime()
        while (true) {
            runner.breathe()
            // A look nobody has seen before: ours if it stands where we just put one, theirs otherwise.
            for (i in s.indices) if (s[i] !in role) {
                val blank = b.sorts.all[s[i]].tile.blank
                role[s[i]] = if (i == expect && !role.containsValue(1)) 1 else if (blank && !passes) 0 else if (!role.containsValue(2)) 2 else { val t = b.sorts.all[s[i]].tile; role.keys.filter { it != s[i] }.minByOrNull { k -> b.sorts.all[k].tile.unlike(t) }?.let(role::get) ?: 0 }
            }
            val v = IntArray(s.size) { role.getValue(s[it]) }; val us = v.count { it == 1 }; val them = v.count { it == 2 }
            if (over(v) || (made > 0 && refused > 1 && ended(b.h) != null)) {
                val said = ended(b.h); val w = won(v, 1); val l = won(v, 2)
                return ends(a.done(if (w && !l) "We won" else if (l) "They won" else if (over(v)) "A draw" else said ?: "The game is over", listOfNotNull(said?.takeIf { w || l }?.let { "“$it”" }, "$made ${if (made == 1) "move" else "moves"}").joinToString(", ")))
            }
            val ours = if (passes) waiting == 0 else when (first) { true -> us <= them; false -> us < them; null -> us <= them }
            if (ours) {
                val m = best(v)
                if (m != null) {
                    val at = lands(v, m); expect = at
                    if (a.hint) { b.h.buddy.ring(dev.tara.engine.Box(b.x(at) - b.grid.cell.toInt() / 2, b.y(at) - b.grid.tall.toInt() / 2, b.x(at) + b.grid.cell.toInt() / 2, b.y(at) + b.grid.tall.toInt() / 2)); return ends(a.done("Here", "Row ${at / b.grid.cols + 1}, column ${at % b.grid.cols + 1}")) }
                    runner.saying("Row ${at / b.grid.cols + 1}, column ${at % b.grid.cols + 1}")
                    b.tap(at)
                    val now = b.still(1700, not = s)
                    if (now != null && now[at] != s[at]) { if (role[now[at]] == 2 && !passes) swap(); if (first == null) first = us == them; made++; refused = 0; waiting = 1; quiet = SystemClock.elapsedRealtime(); runner.step("Played row ${at / b.grid.cols + 1}, column ${at % b.grid.cols + 1}", true); s = now; continue }
                    // Nothing happened. Either it is their turn, or the game is over.
                    if (now != null && !now.contentEquals(s)) { s = now; first = first ?: false; waiting = 0; continue }
                    if (passes && made == 0 && !swapped && role.containsValue(2)) { swapped = true; swap(); continue }
                    if (++refused > 3) return ends(ended(b.h)?.let { a.done(it, Say.count(made.toLong(), "move")) } ?: a.no("The game doesn't take Tara's moves."))
                    if (first == null) first = false
                }
            }
            runner.saying("Waiting for their move")
            val now = b.still(3000, not = s)
            if (now == null || now.contentEquals(s)) {
                if (b.gone()) return ends(a.done("Stopped playing", "The board is gone"))
                if (passes) waiting = 0 else if (made > 0) ended(b.h)?.let { return ends(a.done(it, Say.count(made.toLong(), "move"))) }
                if (SystemClock.elapsedRealtime() - quiet > 3 * 60_000) return ends(a.done("Stopped waiting", "The other side hasn't moved for three minutes"))
                delay(200)
            } else { s = now; waiting = 0; refused = 0; quiet = SystemClock.elapsedRealtime(); expect = -1 }
        }
    }

    /** Three of a kind. What the things are called doesn't matter, only which look the same. */
    private suspend fun triples(b: Board, a: Act.Game): Reply? {
        var s = b.still(5000) ?: return null; var made = 0; var stuck = 0; val barred = HashSet<Long>(); val start = SystemClock.elapsedRealtime()
        while (true) {
            runner.breathe()
            // A finished level takes no more swaps, so waiting for one to work would only waste time.
            if (made > 0) ended(b.h)?.let { return ends(a.done(it, Say.count(made.toLong(), "swap"))) }
            val v = IntArray(s.size) { i -> if (b.sorts.all[s[i]].tile.blank) -1 else s[i] }
            val m = Triples.best(v, b.grid.cols, b.grid.rows, barred)
            if (a.hint && m != null) { b.h.buddy.arrow(intArrayOf(b.x(m.from), b.y(m.from), b.x(m.to), b.y(m.to))); delay(6000); return ends(a.done("Swap these two", null)) }
            if (m == null) {
                Log.i("Tara", "No swap in " + v.toList().chunked(b.grid.cols).joinToString(" / ") { r -> r.joinToString("") { if (it < 0) "." else ('a' + it).toString() } })
                val now = b.still(4000, not = s)
                if (now != null && !now.contentEquals(s)) { s = now; barred.clear(); continue }
                ended(b.h)?.let { return ends(a.done(it, Say.count(made.toLong(), "swap"))) }
                return if (made == 0) null else ends(a.done("No swaps left", Say.count(made.toLong(), "swap")))
            }
            runner.saying("Making ${if (m.worth >= 160) "four" else "three"} of a kind")
            b.h.buddy.fly(b.x(m.from), b.y(m.from)); b.h.finger(b.x(m.from), b.y(m.from), 170, b.x(m.to), b.y(m.to))
            val now = b.still(6000, not = s)
            if (now == null || now.contentEquals(s)) { barred += m.from.toLong() * 1000 + m.to; if (++stuck > 6) return if (made == 0) null else ends(ended(b.h)?.let { a.done(it, Say.count(made.toLong(), "swap")) } ?: a.done("Stopped playing", Say.count(made.toLong(), "swap"))); if (now == null) b.still(4000)?.let { s = it } }
            else { made++; stuck = 0; barred.clear(); s = now; if (made % 5 == 0) { runner.step(Say.count(made.toLong(), "swap"), true); ended(b.h)?.let { return ends(a.done(it, Say.count(made.toLong(), "swap"))) } } }
            if (SystemClock.elapsedRealtime() - start > MOST) return ends(a.done("Took a break", "${Say.count(made.toLong(), "swap")} so far. Say “play” to go on"))
        }
    }

    /** A little menu some games open over a square, such as dig or flag: where the right button is, seen from that square, and what it looks like. */
    private class Menu(val dx: Float, val dy: Float, val face: IntArray)

    /** The colours around a spot, five by five, for recognising a button again. */
    private fun face(p: Photo, x: Float, y: Float, r: Float): IntArray = IntArray(25) { i -> val px = (x + (i % 5 - 2) * r / 2.6f).toInt().coerceIn(0, p.width - 1); val py = (y + (i / 5 - 2) * r / 2.6f).toInt().coerceIn(0, p.height - 1); p.bitmap.getPixel(px, py) and 0xffffff }
    private fun unlike(a: IntArray, b: IntArray) = a.indices.sumOf { dev.tara.engine.play.Pixels.apart(a[it], b[it]) } / a.size

    /**
     * Presses "open" in the menu over square [at]. The first time FreeAI shows where that is. After that Tara knows the
     * button by its look, wherever around the square the game puts it.
     */
    private suspend fun choose(b: Board, at: Int, known: Menu?): Menu? {
        var p = b.h.eyes.photo() ?: return known; b.photo = p; val g = b.grid; val cx = g.x(at % g.cols); val cy = g.y(at / g.cols); val r = g.cell * .4f
        if (known != null) {
            val spots = listOf(known.dx to known.dy, known.dx to -known.dy, -known.dx to known.dy, -known.dx to -known.dy, known.dy to known.dx, -known.dy to known.dx, known.dy to -known.dx, -known.dy to -known.dx).distinct()
            // The flag beside it looks much the same from afar, so only a very good match counts. The menu may still be unfolding on the first look.
            repeat(2) { turn ->
                var best: Triple<Float, Float, Int>? = null
                fun near(x0: Float, y0: Float, step: Float, n: Int) { for (j in -n..n) for (i in -n..n) { val x = x0 + i * step * g.cell; val y = y0 + j * step * g.tall; if (x < 0 || y < 0 || x >= p.width || y >= p.height) continue; val u = unlike(known.face, face(p, x, y, r)); if (best == null || u < best!!.third) best = Triple(x, y, u) } }
                for ((dx, dy) in spots) near(cx + dx * g.cell, cy + dy * g.tall, .1f, 3)
                best?.let { near(it.first, it.second, .03f, 3) }
                best?.takeIf { it.third < 48 }?.let { b.h.finger(p.left + it.first.toInt(), p.top + it.second.toInt(), 50); return known }
                if (turn == 0) p = b.h.eyes.photo() ?: return known
            }
            return known
        }
        runner.saying("Working out this menu")
        // Enlarged and by itself, so the small buttons are plain to see.
        val x0 = (cx - g.cell * 3.2f).toInt().coerceIn(0, p.width - 2); val y0 = (cy - g.tall * 3.2f).toInt().coerceIn(0, p.height - 2); val w = (g.cell * 6.4f).toInt().coerceAtMost(p.width - x0); val t = (g.tall * 6.4f).toInt().coerceAtMost(p.height - y0)
        val out = ByteArrayOutputStream(); Bitmap.createScaledBitmap(Bitmap.createBitmap(p.bitmap, x0, y0, w, t), 560, 560 * t / w, true).compress(Bitmap.CompressFormat.JPEG, 86, out)
        val said = talk.ask(listOf(Line("user", "This is a part of a Minesweeper board. A square was tapped, and small round buttons came up beside it: one with a shovel, one with a flag, one with a cross. Give the middle of the button with the shovel, as X Y on a scale where the left edge of this picture is 0, the right edge 1000, the top 0 and the bottom 1000. Reply with the two numbers only. If you see no shovel, reply: none", "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))), 60, "Finding the button that digs", "A part of the game", heat = .0) as? Said.Words ?: return null
        val m = Regex("(\\d{1,4})[ ,]+(\\d{1,4})").find(said.text) ?: return null
        val x = x0 + m.groupValues[1].toInt() * w / 1000f; val y = y0 + m.groupValues[2].toInt() * t / 1000f
        if (abs(x - cx) > g.cell * 4 || abs(y - cy) > g.tall * 4 || abs(x - cx) < g.cell * .6f && abs(y - cy) < g.tall * .6f) { Log.i("Tara", "No button found: ${said.text}"); return null }
        Log.i("Tara", "The button that digs is ${"%.1f".format((x - cx) / g.cell)}, ${"%.1f".format((y - cy) / g.tall)} squares away")
        b.h.finger(p.left + x.toInt(), p.top + y.toInt(), 50)
        return Menu((x - cx) / g.cell, (y - cy) / g.tall, face(p, x, y, r))
    }

    private suspend fun mines(b: Board, a: Act.Game): Reply? {
        val all = b.sorts.all; var menu: Menu? = null; var made = 0; var same = 0; var strange = 0
        // Squares that are certain to be safe can't lose a game. If it ends after those, it was won.
        var certain = false; fun over() = if (certain && made > 3) a.done("We won", "${Say.count(made.toLong(), "square")} opened") else ended(b.h)?.let { a.done(it, "${Say.count(made.toLong(), "square")} opened") } ?: a.no("Tara lost track of this board after ${Say.count(made.toLong(), "square")}.")
        fun closed(i: Int) = i >= 0 && all[i].name == "closed"
        var s = b.still() ?: return null
        if (s.none { all[it].name == "closed" }) {
            // Before the first tap everything is closed. Many boards are chequered, so that is two looks, and a tip may cover a part.
            val often = s.toList().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(2).filter { it.value * 5 > s.size }
            val shut = often.sumOf { it.value }; val untouched = shut * 100 > s.size * 90
            if (shut * 10 > s.size * 6) {
                // On an untouched board whatever else there is must be a frame, or a tip that goes away. On one that somebody has begun, it is what they opened.
                all.forEachIndexed { i, k -> k.name = if (often.any { it.key == i }) "closed" else if (untouched) "outside" else null }
                if (untouched) { b.tap(s.size / 2 + b.grid.cols / 2); made++; delay(1700); s = b.still(5000) ?: return null }
            }
        }
        var knew = all.count { it.name != null }
        while (true) {
            runner.breathe()
            if (made > 0) ended(b.h)?.let { return ends(a.done(it, Say.count(made.toLong(), "square"))) }
            // Whatever is blank and wasn't there before the first tap has been opened. No model has to be asked about that, and on a cut-out they get it wrong.
            if (all.any { it.name == "closed" }) s.distinct().map { all[it] }.filter { it.name == null && it.tile.blank }.forEach { it.name = "open and empty" }
            val new = s.distinct().filter { all[it].name == null }
            if (!name(b, s, "closed, open and empty, 1, 2, 3, 4, 5, 6, 7, 8, flag, mine", "Minesweeper")) return if (made == 0) null else ends(a.no("Tara couldn't make out the numbers."))
            // Tara put no flags and knows what closed looks like. Anything of that sort is still in motion, or the game is over.
            if (made > 0 && new.any { n -> all[n].name!!.let { it == "closed" || "flag" in it || "mine" in it } }) {
                // A flag that is still there after a second look is a real one, set by whoever played before.
                if (strange >= 2 && new.all { n -> all[n].name!!.let { "flag" in it || it.any(Char::isDigit) } }) { strange = 0; knew = all.size; continue }
                while (all.size > knew) all.removeAt(all.size - 1)
                if (++strange > 3) return ends(over())
                delay(900); s = b.still(5000) ?: return ends(over()); continue
            }
            strange = 0; knew = all.size
            val v = IntArray(s.size) { i -> val n = all[s[i]].name!!; when { n == "closed" -> Mines.CLOSED; "flag" in n -> Mines.FLAG; "mine" in n -> return ends(a.done("Hit a mine", Say.count(made.toLong(), "square"))); n == "outside" || "open" in n || "empty" in n -> 0; else -> n.filter(Char::isDigit).toIntOrNull() ?: 0 } }
            val (safe, sure) = Mines.pick(v, b.grid.cols, b.grid.rows) ?: return ends(a.done("We won", "${Say.count(made.toLong(), "square")} opened")); val at = safe[0]
            if (a.hint) { b.h.buddy.ring(dev.tara.engine.Box(b.x(at) - 40, b.y(at) - 40, b.x(at) + 40, b.y(at) + 40)); return ends(a.done(if (sure) "This one is safe" else "This is the best guess", null)) }
            certain = sure
            runner.saying(if (sure) "Opening ${Say.count(safe.size.toLong(), "safe square")}" else "Taking the best guess"); runner.plan("${v.count { it == Mines.CLOSED }} squares are still closed")
            b.tap(at)
            // The square is still closed, but something came up beside it: a menu that wants to know what to do with it.
            // Nothing on the board is learned from while that is in the way.
            val quick = if (menu != null) null else b.steady(1500)
            if (menu != null) { delay(170); menu = choose(b, at, menu) ?: menu }
            else if (quick != null && closed(quick[at])) {
                if (!quick.contentEquals(s)) menu = choose(b, at, null)
                val after = b.steady(1800)
                if (after != null && closed(after[at])) { if (++same > 4) return ends(ended(b.h)?.let { a.done(it, null) } ?: a.no("Tara can't work out how this game opens a square.")); continue }
            }
            made++
            // The others are just as safe, so they need no look in between.
            for (i in safe.drop(1).take(11)) { runner.breathe(); delay(130); b.tap(i); if (menu != null) { delay(170); choose(b, i, menu) }; made++ }
            delay(500); val was = s; s = b.still(5000) ?: return ends(over())
            if (s.contentEquals(was)) { if (++same > 4) return ends(ended(b.h)?.let { a.done(it, null) } ?: a.no("The game doesn't take Tara's moves.")) } else same = 0
            runner.step("${Say.count(made.toLong(), "square")} opened", true)
        }
    }

    private suspend fun sudoku(b: Board, a: Act.Game): Reply? {
        val s = b.still() ?: return null
        if (!name(b, s, "empty, 1, 2, 3, 4, 5, 6, 7, 8, 9", "sudoku")) return null
        val v = IntArray(81) { i -> b.sorts.all[s[i]].name!!.filter(Char::isDigit).take(1).toIntOrNull() ?: 0 }
        if (v.count { it > 0 } < 16) return null
        val g = withContext(Dispatchers.Default) { Sudoku.solve(v) } ?: return ends(a.no("This sudoku has no solution the way Tara read it. A number may already be wrong."))
        val open = v.indices.filter { v[it] == 0 }; if (open.isEmpty()) return ends(a.done("It's already full", null))
        if (a.hint) { val i = open.minBy { k -> (0..80).count { o -> v[o] == 0 && (o / 9 == k / 9 || o % 9 == k % 9) } }; b.h.buddy.ring(dev.tara.engine.Box(b.x(i) - 50, b.y(i) - 50, b.x(i) + 50, b.y(i) + 50)); return ends(a.done("${g[i]} goes here", "Row ${i / 9 + 1}, column ${i % 9 + 1}")) }
        val keys = keys(b) ?: return ends(a.no("Tara solved it, but can't find the number buttons."))
        // She keeps clear of those too, or she would press herself.
        b.h.buddy.avoid(minOf(b.grid.top.toInt(), keys.minOf { it.second } - 90)..maxOf(b.grid.bottom.toInt(), keys.maxOf { it.second } + 90)); delay(120)
        for ((n, i) in open.withIndex()) {
            runner.breathe(); runner.saying("${g[i]} in row ${i / 9 + 1}, column ${i % 9 + 1}"); runner.plan("${open.size - n} squares to go")
            b.h.finger(b.x(i), b.y(i), 45); delay(90); val (x, y) = keys[g[i] - 1]; b.h.finger(x, y, 45); delay(90)
            // One look after the first number tells whether this app works the way Tara thinks.
            if (n == 0) { delay(250); val now = b.still(1500, not = s); if (now == null || now[i] == s[i]) return ends(a.no("Tara solved it, but this app takes numbers in a way she doesn't know.")) }
            if (n % 9 == 8) runner.step("${n + 1} of ${open.size} filled in", true)
        }
        b.h.settle(300, 2000)
        return ends(a.done("Solved", "${open.size} numbers filled in"))
    }

    /** Where the buttons 1 to 9 are, from their names, or from the picture where they have none. */
    private suspend fun keys(b: Board): List<Pair<Int, Int>>? {
        val s = b.h.see()?.scene ?: return null; val floor = b.rows.last
        val named = (1..9).map { d -> s.nodes.filter { s.visible(it) && it.box.y > floor && s.name(it).trim().let { n -> n == "$d" || n.startsWith("$d,") || n.startsWith("$d ") } }.minByOrNull { it.box.area }?.let { it.box.x to it.box.y } }
        if (named.none { it == null }) return named.filterNotNull()
        val p = b.photo ?: return null
        val said = talk.ask(listOf(Line("user", "This is a sudoku on a phone. Below the board are buttons for the numbers 1 to 9. Give the middle of the button for each number, on a scale where the left edge of the picture is 0, the right edge 1000, the top 0 and the bottom 1000. Nine lines, like: 1: X Y", withContext(Dispatchers.Default) { b.h.eyes.small(p, s, 480) })), 200, "Finding the number buttons", "A picture of the game", heat = .0) as? Said.Words ?: return null
        val got = Regex("(?m)^\\W*([1-9])\\s*[:.)-]\\s*(\\d+)[ ,]+(\\d+)").findAll(said.text).associate { it.groupValues[1].toInt() to (p.left + it.groupValues[2].toInt() * p.width / 1000 to p.top + it.groupValues[3].toInt() * p.height / 1000) }
        return if (got.size == 9) (1..9).map(got::getValue) else null
    }

    private companion object { const val MOST = 25 * 60_000L }
}
