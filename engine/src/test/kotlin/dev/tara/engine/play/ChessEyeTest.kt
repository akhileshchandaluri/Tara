package dev.tara.engine.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ChessEyeTest {
    private val start = Chess.START
    private val looks = buildList {
        for ((n, t) in Paint.themes) { add("$n font" to Paint.Look(theme = t)); add("$n drawn" to Paint.Look(theme = t, font = false, labels = true)) }
        add("inset" to Paint.Look(left = 43, top = 517, size = 994, labels = true)); add("small phone" to Paint.Look(w = 720, h = 1520, left = 0, top = 300, size = 720)); add("odd size" to Paint.Look(left = 27, top = 701, size = 1021, font = false))
        add("wood" to Paint.Look(theme = Paint.themes.getValue("walnut"), noise = 9)); add("shadows" to Paint.Look(shadow = true, theme = Paint.themes.getValue("green"))); add("black below" to Paint.Look(whiteBelow = false, labels = true)); add("marked" to Paint.Look(lit = listOf(12, 28)))
        add("tablet" to Paint.Look(w = 2000, h = 1200, left = 60, top = 170, size = 860)); add("on white" to Paint.Look(page = 0xffffff, theme = Paint.themes.getValue("pale"), left = 20, size = 1040)); add("big pieces" to Paint.Look(scale = .98)); add("small pieces" to Paint.Look(scale = .72))
    }.filter { (_, k) -> !k.font || Paint.symbols != null }

    @Test fun findsTheBoardInAnyLook() {
        val wrong = ArrayList<String>(); val ms = ArrayList<Long>()
        for ((n, k) in looks) for (fen in listOf(start, "r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4", "8/5pk1/3r2p1/1p1P3p/1P2R2P/5NP1/5P1K/2q5 w - - 0 1")) {
            val p = Paint.pixels(Paint.board(fen, k)); val t = System.nanoTime(); val l = BoardEye.checkered(p); ms += (System.nanoTime() - t) / 1_000_000
            if (l == null) wrong += "$n: not found" else if (abs(l.left - k.left) > k.size / 90f || abs(l.top - k.top) > k.size / 90f || abs(l.cell * 8 - k.size) > k.size / 80f) wrong += "$n: found $l, wanted ${k.left} ${k.top} ${k.size / 8f}"
        }
        println("Board finder: ${ms.sorted()[ms.size / 2]} ms, slowest ${ms.max()} ms, over ${ms.size} pictures")
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun findsNoBoardWhereThereIsNone() {
        val r = java.util.Random(4)
        for (i in 0..5) {
            val im = java.awt.image.BufferedImage(1080, 2400, java.awt.image.BufferedImage.TYPE_INT_RGB); val g = im.createGraphics()
            repeat(60) { g.color = java.awt.Color(r.nextInt(0xffffff)); if (i % 2 == 0) g.fillRect(r.nextInt(900), r.nextInt(2200), 60 + r.nextInt(500), 40 + r.nextInt(300)) else g.fillOval(r.nextInt(900), r.nextInt(2200), 60 + r.nextInt(300), 60 + r.nextInt(300)) }
            // A list of rows and a grid of equal tiles in one colour, both common in apps.
            if (i == 2) { g.color = java.awt.Color.WHITE; g.fillRect(0, 0, 1080, 2400); for (y in 0..11) { g.color = java.awt.Color(if (y % 2 == 0) 0xeeeeee else 0xffffff); g.fillRect(0, y * 200, 1080, 200) } }
            if (i == 4) { g.color = java.awt.Color.WHITE; g.fillRect(0, 0, 1080, 2400); g.color = java.awt.Color(0x3366cc); for (y in 0..7) for (x in 0..7) g.fillRoundRect(x * 135 + 8, 500 + y * 135 + 8, 119, 119, 20, 20) }
            assertNull("$i", BoardEye.checkered(Paint.pixels(im)))
        }
    }

    /** Plays whole games on drawn boards. The eye sees only pictures and has to name every move. */
    @Test fun followsAWholeGame() {
        val r = java.util.Random(11); val wrong = ArrayList<String>(); var seen = 0; val ms = ArrayList<Long>()
        for ((n, k) in looks) {
            val real = Chess.start(); val eye = ChessEye()
            val first = Paint.pixels(Paint.board(real.fen(), k)); val l = BoardEye.checkered(first) ?: continue
            if (!eye.begin(BoardView.of(first, l))) { wrong += "$n: didn't know the first position"; continue }
            if (eye.whiteBelow != k.whiteBelow) { wrong += "$n: upside down"; continue }
            for (i in 0 until 14) {
                val made = ArrayList<String>()
                // Sometimes a whole turn goes by between two looks.
                repeat(if (i % 3 == 2) 2 else 1) { val ms2 = real.legal(); if (ms2.isNotEmpty()) { val m = ms2.sortedByDescending { x -> if (Chess.took(x) != 0 || Chess.promotes(x)) 1 else 0 }.let { if (r.nextInt(3) == 0) it[0] else it[r.nextInt(it.size)] }; made += real.san(m); real.play(m) } }
                val lit = listOf(Chess.source(0), 0).let { emptyList<Int>() }
                val p = Paint.pixels(Paint.board(real.fen(), Paint.Look(k.w, k.h, k.left, k.top, k.size, k.theme, k.font, k.scale, k.labels, k.whiteBelow, lit, k.dots, k.noise, k.shadow, k.page)))
                val t = System.nanoTime(); val now = eye.watch(BoardView.of(p, l)); ms += (System.nanoTime() - t) / 1000; seen++
                // Two ways to reach the same squares are both right as long as the position is.
                if (eye.game!!.rows() != real.rows()) { wrong += "$n: after ${made.joinToString(" ")} saw $now\n  ${real.rows()}\n  ${eye.game!!.rows()}" + eye.puzzled(real, BoardView.of(p, l)); break }
            }
        }
        println("Chess reader: $seen looks, ${ms.sorted()[ms.size / 2] / 1000.0} ms each")
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** Someone may ask for help halfway through a game. Pieces learned once are enough to read any position. */
    @Test fun beginsAfterTheFirstMove() {
        val wrong = ArrayList<String>()
        for ((n, k) in looks) for ((fen, move) in listOf("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1" to "e4", "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1" to "Nf3")) {
            val p = Paint.pixels(Paint.board(fen, k)); val l = BoardEye.checkered(p) ?: continue; val e = ChessEye()
            if (!e.begin(BoardView.of(p, l))) wrong += "$n: didn't begin after $move" else if (e.whiteBelow != k.whiteBelow) wrong += "$n: upside down after $move" else if (e.moves != listOf(move) || e.game!!.whiteToMove) wrong += "$n: ${e.moves} for $move"
        }
        assertTrue(wrong.joinToString("\n", "\n"), wrong.isEmpty())
        // Black hasn't moved first. Such a board is no beginning.
        val k = Paint.Look(); val p = Paint.pixels(Paint.board("rnbqkbnr/pppp1ppp/8/4p3/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", k)); assertEquals(false, ChessEye().begin(BoardView.of(p, BoardEye.checkered(p)!!)))
    }

    @Test fun joinsAGameHalfway() {
        val wrong = ArrayList<String>()
        for ((n, k) in looks) {
            val first = Paint.pixels(Paint.board(start, k)); val l = BoardEye.checkered(first)!!; val a = ChessEye(); assertTrue(n, a.begin(BoardView.of(first, l)))
            for (fen in listOf("r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4", "2kr3r/ppp2ppp/2n1b3/2b1q3/4P3/2N2B2/PPP2PPP/R1BQ1RK1 w - - 0 14", "8/5pk1/3r2p1/1p1P3p/1P2R2P/5NP1/5P1K/2q5 w - - 0 1")) {
                val b = ChessEye(a.look); val v = BoardView.of(Paint.pixels(Paint.board(fen, k)), l); val ok = b.join(v)
                if (!ok) wrong += "$n: couldn't read $fen${b.raw(v)}" else if (b.game!!.rows() != Chess.of(fen)!!.rows()) wrong += "$n: read ${b.game!!.fen()} for $fen" else if (b.whiteBelow != k.whiteBelow) wrong += "$n: upside down in $fen"
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun knowsWhoseTurnItIsFromTheLastMove() {
        val k = Paint.Look(labels = true); val first = Paint.pixels(Paint.board(start, k)); val l = BoardEye.checkered(first)!!; val a = ChessEye(); a.begin(BoardView.of(first, l))
        // White has just moved a knight from g1 (6) to f3 (21), so black is to move.
        val fen = "rnbqkbnr/pppp1ppp/8/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2"
        val b = ChessEye(a.look); assertTrue(b.join(BoardView.of(Paint.pixels(Paint.board(fen, Paint.Look(labels = true, lit = listOf(6, 21)))), l)))
        assertEquals(false, b.game!!.whiteToMove)
        val c = ChessEye(a.look); assertTrue(c.join(BoardView.of(Paint.pixels(Paint.board("rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2", Paint.Look(labels = true, lit = listOf(52, 36)))), l)))
        assertEquals(true, c.game!!.whiteToMove)
    }

    @Test fun waitsWhilePiecesMove() {
        val k = Paint.Look(); val first = Paint.pixels(Paint.board(start, k)); val l = BoardEye.checkered(first)!!; val e = ChessEye(); e.begin(BoardView.of(first, l))
        assertEquals(ChessEye.Now.Same, e.watch(BoardView.of(first, l)))
        // The pawn has left e2 and isn't on e4 yet.
        assertEquals(ChessEye.Now.Unclear, e.watch(BoardView.of(Paint.pixels(Paint.board("rnbqkbnr/pppppppp/8/8/8/8/PPPP1PPP/RNBQKBNR w KQkq - 0 1", k)), l)))
        // Dots that show where a piece may go are not pieces.
        assertEquals(ChessEye.Now.Same, e.watch(BoardView.of(Paint.pixels(Paint.board(start, Paint.Look(dots = listOf(20, 28)))), l)))
        val m = e.watch(BoardView.of(Paint.pixels(Paint.board("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1", k)), l))
        assertNotNull(m as? ChessEye.Now.Moved); assertEquals(listOf("e4"), (m as ChessEye.Now.Moved).names)
    }

    /** A pawn that slides from e7 to e5 passes e6. Hardly any picture of that may look like a finished move. */
    @Test fun isNotFooledBySlidingPieces() {
        val k = Paint.Look(); val first = Paint.pixels(Paint.board(start, k)); val l = BoardEye.checkered(first)!!; val e = ChessEye(); e.begin(BoardView.of(first, l))
        e.watch(BoardView.of(Paint.pixels(Paint.board("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1", k)), l))
        var fooled = 0
        for (i in 1..23) {
            val v = BoardView.of(Paint.pixels(Paint.board("rnbqkbnr/pppp1ppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1", Paint.Look(sliding = Triple('p', 4.0, 1 + i / 12.0)))), l)
            if (e.peek(v) is ChessEye.Now.Moved) fooled++
        }
        assertTrue("$fooled of 23", fooled <= 3)
        val now = e.peek(BoardView.of(Paint.pixels(Paint.board("rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2", k)), l))
        assertEquals(listOf("e5"), (now as ChessEye.Now.Moved).names)
        // Looking changes nothing until it is accepted.
        assertEquals(listOf("e4"), e.moves); e.accept(now); assertEquals(listOf("e4", "e5"), e.moves)
    }

    /** Apps paint a red glow under a king in check. He must still be seen, in either colour and on either square. */
    @Test fun seesThroughTheGlowOfACheck() {
        for ((n, t) in Paint.themes) for (font in listOf(true, false)) {
            val k = Paint.Look(theme = t, font = font); val first = Paint.pixels(Paint.board(start, k)); val l = BoardEye.checkered(first)!!; val a = ChessEye(); a.begin(BoardView.of(first, l))
            // The position from a real game: Bh5 is check, and black takes the bishop.
            val before = "rnbqkb1r/p2p2p1/1p1Ppn1p/4Pp2/1P1N4/2N1B3/2P1BPPP/R2Q1RK1 w kq - 0 15"
            val e = ChessEye(a.look); assertTrue(n, e.join(BoardView.of(Paint.pixels(Paint.board(before, k)), l)))
            fun see(fen: String, glow: Int) = BoardView.of(Paint.pixels(Paint.board(fen, Paint.Look(theme = t, font = font, glow = glow))), l)
            assertEquals("$n $font", listOf("Bh5+"), (e.watch(see("rnbqkb1r/p2p2p1/1p1Ppn1p/4Pp1B/1P1N4/2N1B3/2P2PPP/R2Q1RK1 b kq - 0 15", 60)) as? ChessEye.Now.Moved)?.names)
            assertEquals("$n $font", listOf("Nxh5"), (e.watch(see("rnbqkb1r/p2p2p1/1p1Pp2p/4Pp1n/1P1N4/2N1B3/2P2PPP/R2Q1RK1 w kq - 0 16", -1)) as? ChessEye.Now.Moved)?.names)
            val f = ChessEye(a.look); val v = see("4k3/8/8/8/8/8/3q4/4K3 w - - 0 1", 4); assertTrue("$n $font joins ${f.raw(v)}", f.join(v)); assertEquals("$n $font", "4k3/8/8/8/8/8/3q4/4K3", f.game!!.fen().substringBefore(' '))
        }
    }

    @Test fun isNotFooledByDraughts() {
        val k = Paint.Look(); val empty = Paint.board("8/8/8/8/8/8/8/8 w - - 0 1", k); val g = empty.createGraphics(); val s = k.size / 8
        for (r in 0..7) for (c in 0..7) if ((r + c) % 2 == 1 && (r < 3 || r > 4)) { g.color = java.awt.Color(if (r < 3) 0x222222 else 0xf4f4f4); g.fillOval(c * s + s / 8, k.top + r * s + s / 8, s * 3 / 4, s * 3 / 4) }
        val p = Paint.pixels(empty); val l = BoardEye.checkered(p)!!; val v = BoardView.of(p, l)
        assertEquals(24, v.count); assertTrue(!ChessEye().begin(v)); assertTrue(!ChessEye.plausible(v))
        val f = Paint.pixels(Paint.board(start, k)); assertTrue(ChessEye.plausible(BoardView.of(f, l)))
    }
}
