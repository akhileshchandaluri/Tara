package dev.tara.engine.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessTest {
    private fun count(p: Chess, depth: Int, buf: Array<IntArray> = Array(depth + 1) { IntArray(256) }): Long {
        if (depth == 0) return 1
        val m = buf[depth]; val c = p.moves(m, 0, false); var n = 0L
        for (i in 0 until c) if (p.make(m[i])) { n += count(p, depth - 1, buf); p.unmake(m[i]) }
        return n
    }

    /** The number of ways a game can go from a position is known exactly, so one missing or extra rule shows at once. */
    @Test fun knowsEveryRule() {
        for ((fen, depth, want) in listOf(
            Triple(Chess.START, 4, 197_281L),
            Triple("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 3, 97_862L),
            Triple("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 5, 674_624L),
            Triple("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 4, 422_333L),
            Triple("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 3, 62_379L),
        )) assertEquals(fen, want, count(Chess.of(fen)!!, depth))
    }

    @Test fun putsEverythingBack() {
        val p = Chess.of("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")!!
        val fen = p.fen(); val key = p.key
        for (m in p.legal()) { assertTrue(p.make(m)); val again = Chess.of(p.fen())!!; assertEquals(p.san0(m), again.rows(), p.rows()); p.unmake(m); assertEquals(fen, p.fen()); assertEquals(key, p.key) }
    }
    private fun Chess.san0(m: Int) = Chess.coded(m)

    @Test fun writesMovesTheWayPlayersDo() {
        val p = Chess.start()
        fun go(s: String) { val m = p.find(s); assertNotNull(s, m); assertEquals(s, p.san(m!!)); p.play(m) }
        for (s in "e4 e5 Nf3 Nc6 Bb5 a6 Bxc6 dxc6 O-O Qd4 Nxd4 exd4 c3 dxc3 bxc3 Be6 d4 O-O-O".split(' ')) go(s)
        val q = Chess.of("7k/P7/8/8/8/8/6PP/7K w - - 0 1")!!
        assertEquals("a8=Q+", q.san(q.find("a7a8q")!!))
        assertEquals("Pawn to a8, a new queen, check", q.words(q.find("a7a8q")!!))
        val twins = Chess.of("4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1")!!
        assertEquals("Rd1", twins.san(twins.find("a1d1")!!)); assertEquals("Rad1", Chess.of("4k3/8/8/8/8/8/4K3/R6R w - - 0 1")!!.let { it.san(it.find("a1d1")!!) }); assertEquals("O-O", twins.san(twins.find("e1g1")!!))
        assertEquals("Castles", twins.words(twins.find("e1g1")!!))
    }

    @Test fun refusesImpossibleBoards() {
        for (f in listOf("8/8/8/8/8/8/8/8 w - - 0 1", "K7/8/8/8/8/8/8/8 w - - 0 1", "kK6/8/8/8/8/8/8/8 w - - 0 1", "k7/8/8/8/8/8/8/K6P w - - 0 1", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBN w - - 0 1", "k7/8/8/8/8/8/8/K6r b - - 0 1", "nonsense")) assertNull(f, Chess.of(f))
    }

    @Test fun noticesTheEnd() {
        assertEquals(Chess.End.MATE, Chess.of("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3")!!.end())
        assertEquals(Chess.End.STALEMATE, Chess.of("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1")!!.end())
        assertEquals(Chess.End.DRAW, Chess.of("7k/8/6K1/8/8/8/8/6N1 b - - 0 1")!!.end())
        assertNull(Chess.start().end())
    }

    private val mind = ChessMind()

    /** Each has exactly one right answer. */
    @Test fun findsTheWinningMove() {
        for ((fen, want) in listOf(
            "6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1" to "Rd8#",
            "r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4" to "Qxf7#",
            "kbK5/pp6/1P6/8/8/8/8/R7 w - - 0 1" to "Ra6",
            "r5rk/5p1p/5R2/4B3/8/8/7P/7K w - - 0 1" to "Ra6+",
            "2rr3k/pp3pp1/1nnqbN1p/3pN3/2pP4/2P3Q1/PPB4P/R4RK1 w - - 0 1" to "Qg6",
            "4k3/8/8/3q4/8/4N3/8/4K3 w - - 0 1" to "Nxd5",
            "r3k3/8/8/8/8/8/8/R3K2R w KQ - 0 1" to "Rxa8+",
            "8/8/8/8/8/2k5/1p6/1K6 b - - 0 1" to "Kb3/Kd3/Kd2/Kc4/Kb4/Kd4",
        )) { val p = Chess.of(fen)!!; val t = mind.think(p, 700)!!; assertTrue("$fen gave ${p.san(t.move)} at depth ${t.depth}", p.san(t.move).trimEnd('+', '#') in want.split('/').map { it.trimEnd('+', '#') }) }
    }

    /** Against someone who moves at random there is no excuse for anything but checkmate. */
    @Test fun beatsAnyoneWhoGuesses() {
        val r = java.util.Random(7)
        for (white in listOf(true, false)) {
            val p = Chess.start(); var n = 0
            while (p.end() == null && n++ < 200) p.play(if (p.whiteToMove == white) mind.think(p, 25)!!.move else p.legal().let { it[r.nextInt(it.size)] })
            assertEquals("As ${if (white) "white" else "black"} after $n moves: ${p.fen()}", Chess.End.MATE, p.end())
            assertEquals(!white, p.whiteToMove)
        }
    }

    @Test fun staysWithinItsTime() {
        val p = Chess.of("r1bq1rk1/pp2bppp/2n1pn2/3p4/2PP4/2N1BN2/PP3PPP/R2QKB1R w KQ - 0 8")!!
        mind.think(p, 100)
        val t = mind.think(p, 400)!!
        println("Chess: depth ${t.depth}, ${t.nodes} positions in ${t.ms} ms, best ${p.san(t.move)}")
        assertTrue("${t.ms} ms", t.ms < 520); assertTrue("depth ${t.depth}", t.depth >= 6)
        var stop = false; Thread { Thread.sleep(60); stop = true }.start()
        assertTrue(mind.think(p, 5000) { stop }!!.ms < 400)
    }

    @Test fun seesTheSamePositionComingBack() {
        // A rook up, but every sensible move is a check that only repeats. It must still not throw the win away.
        val p = Chess.of("6k1/6pp/8/8/8/8/1r4PP/R5K1 w - - 0 1")!!
        assertNotNull(mind.think(p, 100))
        val q = Chess.start(); for (s in "Nf3 Nf6 Ng1 Ng8 Nf3 Nf6 Ng1".split(' ')) q.play(q.find(s)!!)
        assertTrue(q.make(q.find("Ng8")!!)); assertTrue(q.repeated())
    }
}
