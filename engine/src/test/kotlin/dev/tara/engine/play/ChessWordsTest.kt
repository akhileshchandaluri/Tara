package dev.tara.engine.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessWordsTest {
    private fun got(g: Chess, s: String) = ChessWords.fits(g, s)?.map { Chess.coded(it) }?.sorted()

    @Test fun findsTheMoveThatIsMeant() {
        val g = Chess.start()
        assertEquals(listOf("e2e4"), got(g, "e2 to e4")); assertEquals(listOf("e2e4"), got(g, "pawn to e4")); assertEquals(listOf("e2e4"), got(g, "e four")); assertEquals(listOf("g1f3"), got(g, "knight to f 3")); assertEquals(listOf("g1f3"), got(g, "move the horse to f3")); assertEquals(listOf("d2d3", "d2d4"), got(g, "move d2"))
        assertEquals(4, got(g, "move the knight")!!.size); assertEquals(16, got(g, "move a pawn")!!.size); assertEquals(emptyList<String>(), got(g, "queen to h5"))
        for (s in listOf("make a move", "move any of the chess item", "your turn")) assertNull(s, got(g, s))
    }

    @Test fun takesAndCastles() {
        val g = Chess.of("r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/3P1N2/PPP2PPP/RNBQK2R w KQkq - 1 5")!!
        assertEquals(listOf("e1g1"), got(g, "castle")); assertEquals(listOf("f3e5"), got(g, "knight takes the pawn")); assertTrue(got(g, "take something")!!.isNotEmpty())
    }
}
