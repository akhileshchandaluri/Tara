package dev.tara.engine.play

import kotlin.math.abs

/** One look at a chess board: what stands where, before anyone knows which piece is which. Rows go from the top of the screen down. */
class BoardView(val lattice: Lattice, val cells: List<Cell>) {
    val count = cells.count { it.full }
    /** Same squares taken by things of the same colour. Enough to tell that nothing has moved. */
    fun same(o: BoardView) = cells.indices.all { i -> val a = cells[i]; val b = o.cells[i]; a.full == b.full && (!a.full || Pixels.apart(a.tone, b.tone) < 120) }

    companion object {
        fun of(p: Pixels, l: Lattice) = BoardView(l, BoardEye.cells(p, l))
    }
}

/** One piece as an app draws it: its outline, and a small picture of it on the square where it was first seen. */
@kotlinx.serialization.Serializable
class PieceSample(val kind: Int, val black: Boolean, val shape: List<Int>, private val mark: List<Int>, private val light: String, private val ground: Int) {
    @kotlinx.serialization.Transient internal val rows = shape.toIntArray()
    @kotlinx.serialization.Transient private val dots = java.util.Base64.getDecoder().decode(light)

    /** How different the piece on [c] looks from this one, dot by dot. Where this one let its square show through, the other square may show instead. */
    fun unlike(c: Cell, fit: Cell.Fit): Float {
        val n = Cell.SIZE; var sum = 0; var count = 0; val under = Pixels.light(c.ground)
        for (y in 0 until n) {
            val cy = y + fit.dy; if (cy !in 0 until n) continue
            for (x in 0 until n) {
                val cx = x + fit.dx; if (cx !in 0 until n) continue
                if (rows[y] ushr x and 1 == 0 && c.shape[cy] ushr cx and 1 == 0) continue
                val o = c.light[cy * n + cx]
                sum += if (mark[y] ushr x and 1 == 1) abs(o - (dots[y * n + x].toInt() and 255)) else minOf(abs(o - under), abs(o - ground))
                count++
            }
        }
        return if (count == 0) 255f else sum / count.toFloat()
    }

    companion object {
        fun of(kind: Int, black: Boolean, c: Cell) = PieceSample(kind, black, c.shape.toList(), c.mark.toList(), java.util.Base64.getEncoder().encodeToString(ByteArray(c.light.size) { c.light[it].toByte() }), Pixels.light(c.ground))
    }
}

/** What an app's pieces look like. Learned from the first position of a game and kept for next time. */
@kotlinx.serialization.Serializable
class PieceLook(val samples: List<PieceSample>)

/**
 * Follows a game of chess on a screen. The rules do most of the seeing: once the position is known, only a legal move
 * can explain what changed, so it is enough to see which squares are taken and by which colour.
 */
class ChessEye(look: PieceLook? = null) {
    var look: PieceLook? = look; private set
    var game: Chess? = null; private set
    /** Whether white sits at the bottom of the screen. */
    var whiteBelow = true; private set
    /** The moves seen or made since this game was first looked at, written the way players do. */
    val moves = ArrayList<String>()

    sealed interface Now {
        /** Nothing has moved. */ data object Same : Now
        /** These moves explain what is on the board now. */ data class Moved(val moves: List<Int>, val names: List<String>) : Now
        /** Pieces are still sliding, or something is in the way. */ data object Unclear : Now
    }

    /** A colour put together one channel at a time. */
    private inline fun mix(channel: (Int) -> Int) = (channel(16) shl 16) or (channel(8) shl 8) or channel(0)

    private fun square(i: Int): Int { val c = i % 8; val r = i / 8; return if (whiteBelow) (7 - r) * 8 + c else r * 8 + (7 - c) }
    /** Where a square is on the screen: the column and row from the top left. */
    fun place(square: Int): Pair<Int, Int> { val f = square % 8; val r = square / 8; return if (whiteBelow) f to 7 - r else 7 - f to r }

    /** Which piece this is, and how sure that is: 0 for certain, more for less alike. */
    private fun read(c: Cell): Pair<Int, Float> {
        val fits = look!!.samples.map { it to c.match(it.rows) }
        val near = fits.minOf { it.second.off } + .06f
        // The outline narrows it down to a kind or two. The picture inside decides, and says whose piece it is.
        val kinds = fits.filter { it.second.off <= near }.map { it.first.kind }.toSet()
        val (best, off) = fits.filter { it.first.kind in kinds }.map { (s, f) -> Triple(s, f.off, s.unlike(c, f) / 255f) }.minBy { it.second * 1.5f + it.third }.let { it.first to it.second + it.third }
        return (if (best.black) best.kind or Chess.BLACK else best.kind) to off
    }

    /** The piece on a square as it looks, or 0 for none. */
    fun seen(c: Cell): Int = if (!c.full || look == null) 0 else read(c).first

    /** Starts over with pieces that were named some other way. */
    fun learn(samples: List<PieceSample>) { look = PieceLook(samples) }

    /** Starts from the first position of a game, learning the pieces on the way, because there every piece is where the rules put it. */
    fun begin(v: BoardView): Boolean = first(v) || opened(v)

    /** With the black pieces, white has mostly moved before she gets to look. Put back, that one piece makes it the first position again. */
    private fun opened(v: BoardView): Boolean {
        if (v.count != 32) return false
        val from = (0 until 64).filter { it / 8 !in 2..5 && !v.cells[it].full }.singleOrNull() ?: return false; val to = (16 until 48).filter { v.cells[it].full }.singleOrNull() ?: return false
        val was = v.cells.toMutableList(); was[from] = v.cells[to]; was[to] = v.cells[from]; if (!first(BoardView(v.lattice, was))) return false
        val g = game!!; val m = g.legal().firstOrNull { Chess.source(it) == square(from) && Chess.target(it) == square(to) } ?: return false.also { game = null }
        val name = g.san(m); g.play(m); moves += name; return true
    }

    private fun first(v: BoardView): Boolean {
        val rows = List(8) { r -> v.cells.subList(r * 8, r * 8 + 8) }
        if (!listOf(0, 1, 6, 7).all { r -> rows[r].all { it.full } } || (2..5).any { r -> rows[r].any { it.full } }) return false
        // The same outlines on both sides, so the lighter side is white, whatever the lines and shadows are like.
        fun glow(cs: List<Cell>): Float { var sum = 0; var n = 0; for (c in cs) for (y in 0 until Cell.SIZE) for (x in 0 until Cell.SIZE) if (c.shape[y] ushr x and 1 == 1) { sum += c.light[y * Cell.SIZE + x]; n++ }; return sum / maxOf(1, n).toFloat() }
        // Each piece also has its own colour to go by, compared with the same kind on the other side. Small ones are half lines, big ones hardly.
        val own = (0..7).sumOf { c -> listOf(rows[7][c] to rows[0][c], rows[6][c] to rows[1][c]).sumOf { (b, a) -> (Pixels.light(b.tone) - Pixels.light(a.tone)).coerceIn(-120, 120) } } / 16f
        val lean = own + (glow(rows[6] + rows[7]) - glow(rows[0] + rows[1])) * 1.5f
        if (abs(lean) < 14) return false
        whiteBelow = lean > 0
        val home = intArrayOf(Chess.ROOK, Chess.KNIGHT, Chess.BISHOP, Chess.QUEEN, Chess.KING, Chess.BISHOP, Chess.KNIGHT, Chess.ROOK)
        val seen = ArrayList<PieceSample>()
        for (i in 0 until 64) {
            val c = v.cells[i]; if (!c.full) continue
            val s = square(i); val k = if (s / 8 == 1 || s / 8 == 6) Chess.PAWN else home[s % 8]; val black = s >= 32
            // The same piece on a light and on a dark square are both worth knowing. A third copy adds nothing.
            if (seen.none { it.kind == k && it.black == black && c.match(it.rows).let { f -> f.off < .06f && it.unlike(c, f) < 9f } }) seen += PieceSample.of(k, black, c)
        }
        // Real pieces of one kind look alike, and pawns don't look like rooks. Counters on a draughts board fail this.
        val pawn = v.cells[48].shape
        if (rows[6].any { it.unlike(pawn) > .16f } || rows[0][0].unlike(pawn) < .07f || rows[0][3].unlike(pawn) < .07f || seen.size > 40) return false
        look = PieceLook(seen)
        game = Chess.start(); moves.clear()
        return true
    }

    /** Reads a game that is already under way, from pieces learned earlier. */
    fun join(v: BoardView): Boolean {
        if (look == null || v.count < 2) return false
        val kinds = IntArray(64); val blur = ArrayList<Int>()
        for (i in 0 until 64) {
            val c = v.cells[i]; if (!c.full) continue
            val (piece, off) = read(c)
            if (off > .27f) blur += i else kinds[i] = piece
        }
        // What can't be made out is a king if one is missing. He is the piece apps like to mark.
        for (i in blur) { val k = listOf(Chess.KING, Chess.KING or Chess.BLACK).filter { it !in kinds }; if (k.size != 1 || blur.size > 1) return false; kinds[i] = k[0] }
        return set(v, kinds)
    }

    /** Takes over a position read some other way: kinds from the top left, 0 for an empty square. */
    fun set(v: BoardView, kinds: IntArray): Boolean {
        // White's pawns walk away from white. Whichever way up makes sense of the kings and pawns is the right one.
        fun low(want: (Int) -> Boolean) = kinds.indices.filter { want(kinds[it]) }.map { it / 8 }.let { if (it.isEmpty()) 3.5 else it.average() }
        val pawns = low { it == Chess.PAWN } - low { it == (Chess.PAWN or 8) }
        val kings = low { it == Chess.KING } - low { it == (Chess.KING or 8) }
        val all = low { it in 1..6 } - low { it > 8 }
        whiteBelow = pawns * 1.0 + kings * .6 + all * .8 >= 0
        val turn = turn(v, kinds)
        fun fen(s: Char) = buildString {
            for (r in 7 downTo 0) { for (f in 0..7) { val (c, y) = place(r * 8 + f); val k = kinds[y * 8 + c]; append(if (k == 0) '1' else Chess.LETTERS[k]) }; if (r > 0) append('/') }
            append(" $s KQkq - 0 1")
        }
        // The side to move is a guess unless the board marks the last move, so the other side is tried when it can't be right.
        val g = Chess.of(fen(turn)) ?: Chess.of(fen(if (turn == 'w') 'b' else 'w')) ?: return false
        game = g; moves.clear()
        return true
    }

    /** Whose turn it is. Most boards colour the last move: whoever stands on a coloured square has just moved. */
    private fun turn(v: BoardView, kinds: IntArray): Char {
        val usual = IntArray(2) { p ->
            val g = v.cells.indices.filter { (it / 8 + it % 8) and 1 == p }.map { v.cells[it].ground }
            mix { s -> g.map { (it shr s) and 255 }.sorted()[16] }
        }
        val lit = v.cells.indices.filter { Pixels.apart(v.cells[it].ground, usual[(it / 8 + it % 8) and 1]) > 40 }
        // A king in check glows too, but he hasn't moved.
        val mover = lit.map { kinds[it] }.filter { it != 0 }.let { m -> if (m.size == 2 && m.any { it and 7 == Chess.KING }) m.filter { it and 7 != Chess.KING } else m }
        if (lit.size in 2..3 && mover.size == 1) return if (mover[0] and 8 == 0) 'b' else 'w'
        return if (whiteBelow) 'w' else 'b'
    }

    /** Who stands on each square: 0 for nobody, 1 for white, 2 for black, 3 for something that can't be made out. */
    private fun sides(v: BoardView): IntArray = IntArray(64) { i -> val c = v.cells[i]; if (!c.full) 0 else { val (k, off) = read(c); if (off > .27f) 3 else if (k and 8 == 0) 1 else 2 } }
    /**
     * Whether [s] could be the position [g]. One or two squares may be unclear, because apps draw marks on them, but never
     * a square that has just been moved to: there it is a piece still on its way.
     */
    private fun fits(g: Chess, s: IntArray, vararg fresh: Int): Boolean {
        var odd = 0
        for (i in 0 until 64) { val at = square(i); val p = g.piece(at); if (s[i] == 3) { if (p == 0 || at in fresh || ++odd > 2) return false } else if (s[i] != (if (p == 0) 0 else if (p and 8 == 0) 1 else 2)) return false }
        return true
    }

    /** What each square seems to hold and how sure that is. For tests and the log. */
    fun raw(v: BoardView): String = (0 until 64).joinToString("") { i -> val c = v.cells[i]; (if (i % 8 == 0) "\n    " else " ") + if (!c.full) "." else read(c).let { (k, off) -> Chess.LETTERS[k] + "%.2f".format(off) } }

    /** Which squares look different from what [g] says. For tests and for the log when a board can't be followed. */
    fun puzzled(g: Chess, v: BoardView): String = (0 until 64).mapNotNull { i ->
        val c = v.cells[i]; val p = g.piece(square(i)); val (k, off) = if (c.full) read(c) else 0 to 0f
        if ((p != 0) == c.full && (p == 0 || k and 8 == p and 8)) null else " [${'a' + square(i) % 8}${square(i) / 8 + 1}: expected ${Chess.LETTERS[p]}, saw ${Chess.LETTERS[k]} off by $off, on ${"%06x".format(c.ground)}]"
    }.joinToString("")

    /**
     * Works out what has happened since the last look: nothing, one move, or one move by each side. The game itself stays
     * as it is until [accept], because a pawn sliding two squares looks for a moment as if it had moved one.
     */
    fun peek(v: BoardView): Now {
        val g = game ?: return Now.Unclear
        val s = sides(v)
        if (fits(g, s)) return Now.Same
        val one = g.legal()
        val hits = one.filter { m -> g.make(m); val ok = fits(g, s, Chess.target(m)); g.unmake(m); ok }
        if (hits.isNotEmpty()) return named(g, listOf(best(v, hits)))
        for (m in one) { g.make(m); val then = g.legal().filter { n -> g.make(n); val ok = fits(g, s, Chess.target(m), Chess.target(n)); g.unmake(n); ok }; val pick = if (then.isEmpty()) 0 else best(v, then); g.unmake(m); if (then.isNotEmpty()) return named(g, listOf(m, pick)) }
        return Now.Unclear
    }
    fun accept(n: Now.Moved) { val g = game ?: return; for (m in n.moves) g.play(m); moves += n.names }
    /** Looks and takes over what it sees at once. */
    fun watch(v: BoardView): Now = peek(v).also { if (it is Now.Moved) accept(it) }

    /** A new piece could be any of four. How it looks says which. */
    private fun best(v: BoardView, twins: List<Int>): Int {
        if (twins.size == 1) return twins[0]
        val (c, r) = place(Chess.target(twins[0])); val piece = read(v.cells[r * 8 + c]).first and 7
        return twins.firstOrNull { Chess.promo(it) == piece } ?: twins[0]
    }

    private fun named(g: Chess, ms: List<Int>): Now { val c = g.copy(); return Now.Moved(ms, ms.map { m -> c.san(m).also { c.play(m) } }) }

    /** Tells the game about a move Tara has just made, once the screen shows it. */
    fun mine(m: Int) { val g = game ?: return; moves += g.san(m); g.play(m) }

    /** Whether the board on screen is a new game rather than the one being followed. */
    fun fresh(v: BoardView): Boolean = v.count == 32 && (game?.fen()?.substringBefore(' ') != Chess.START.substringBefore(' ')) && (2..5).all { r -> (0..7).none { v.cells[r * 8 + it].full } }

    companion object {
        /** Whether what stands on the squares could be chess at all: enough different outlines, two colours. */
        fun plausible(v: BoardView): Boolean {
            val full = v.cells.filter { it.full }; if (full.size !in 2..32) return false
            val kinds = ArrayList<IntArray>()
            for (c in full) if (kinds.none { c.unlike(it) < .1f }) kinds += c.shape
            val tones = full.map { Pixels.light(it.tone) }
            return kinds.size >= (if (full.size > 20) 4 else 2) && kinds.size <= 14 && abs(tones.max() - tones.min()) > 40
        }
    }
}
