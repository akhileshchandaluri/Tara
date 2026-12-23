package dev.tara.engine.play

import kotlin.math.abs

/**
 * A chess position that knows the rules. Moves are plain numbers and nothing is allocated while thinking, which is
 * what lets a phone look several moves ahead in well under a second.
 *
 * The board is 16 wide with only the left half in use, so stepping off an edge is one test: square and 0x88.
 */
class Chess private constructor() {
    internal val b = IntArray(128)
    /** Who moves next: 0 for white, 8 for black. The same bit marks black pieces. */
    var side = WHITE; private set
    internal var castle = 0
    internal var ep = NONE
    internal var half = 0
    internal var full = 1
    var key = 0L; private set
    internal val king = intArrayOf(NONE, NONE)

    /** What a move takes away, so it can be put back. */
    private var past = IntArray(1024)
    private var pastKeys = LongArray(1024)
    internal var n = 0; private set

    // ---- Reading a position ----

    fun piece(square: Int): Int = b[wide(square)]
    val whiteToMove get() = side == WHITE

    /** The pieces from a8 to h1, the way a board is printed: capitals for white, a dot for nothing. */
    fun rows(): String = buildString { for (r in 7 downTo 0) for (f in 0..7) append(LETTERS[b[r * 16 + f]]) }

    fun fen(): String = buildString {
        for (r in 7 downTo 0) {
            var gap = 0
            for (f in 0..7) { val p = b[r * 16 + f]; if (p == 0) gap++ else { if (gap > 0) append(gap); gap = 0; append(LETTERS[p]) } }
            if (gap > 0) append(gap)
            if (r > 0) append('/')
        }
        append(if (side == WHITE) " w " else " b ")
        append(buildString { if (castle and 1 != 0) append('K'); if (castle and 2 != 0) append('Q'); if (castle and 4 != 0) append('k'); if (castle and 8 != 0) append('q') }.ifEmpty { "-" })
        append(' ').append(if (ep == NONE) "-" else name(ep)).append(' ').append(half).append(' ').append(full)
    }

    fun copy(): Chess = of(fen())!!.also { c -> c.n = n; c.pastKeys = pastKeys.copyOf(); c.past = past.copyOf() }

    // ---- Moving ----

    internal fun attacked(at: Int, by: Int): Boolean {
        // Pawns look the other way: a white pawn attacks upwards, so it stands below what it attacks.
        val p = if (by == WHITE) -16 else 16
        val pawn = PAWN or by
        var s = at + p - 1; if (s and 0x88 == 0 && b[s] == pawn) return true
        s = at + p + 1; if (s and 0x88 == 0 && b[s] == pawn) return true
        for (d in KNIGHTS) { s = at + d; if (s and 0x88 == 0 && b[s] == (KNIGHT or by)) return true }
        for (d in ROUND) { s = at + d; if (s and 0x88 == 0 && b[s] == (KING or by)) return true }
        for (i in 0..7) {
            val d = ROUND[i]; val straight = i < 4
            s = at + d
            while (s and 0x88 == 0) {
                val q = b[s]
                if (q != 0) { if (q and 8 == by) { val k = q and 7; if (k == QUEEN || k == (if (straight) ROOK else BISHOP)) return true }; break }
                s += d
            }
        }
        return false
    }

    val inCheck get() = attacked(king[side shr 3], side xor 8)

    /** Writes every move that obeys how pieces move into [out] from [from] on. Some may leave the king in check. */
    internal fun moves(out: IntArray, from: Int, takesOnly: Boolean): Int {
        var c = from
        val me = side; val up = if (me == WHITE) 16 else -16
        for (r in 0..7) for (f in 0..7) {
            val at = r * 16 + f; val p = b[at]
            if (p == 0 || p and 8 != me) continue
            when (p and 7) {
                PAWN -> {
                    val last = if (me == WHITE) 7 else 0
                    for (d in PAWN_TAKES) {
                        val to = at + up + d
                        if (to and 0x88 != 0) continue
                        val q = b[to]
                        if (q != 0 && q and 8 != me) { if (to shr 4 == last) { for (k in PROMOTE) out[c++] = move(at, to, p, q, k, 0) } else out[c++] = move(at, to, p, q, 0, 0) }
                        else if (to == ep) out[c++] = move(at, to, p, PAWN or (me xor 8), 0, PASSING)
                    }
                    val to = at + up
                    if (to and 0x88 == 0 && b[to] == 0) {
                        if (to shr 4 == last) { if (takesOnly) out[c++] = move(at, to, p, 0, QUEEN, 0) else for (k in PROMOTE) out[c++] = move(at, to, p, 0, k, 0) }
                        else if (!takesOnly) {
                            out[c++] = move(at, to, p, 0, 0, 0)
                            val two = to + up
                            if (at shr 4 == (if (me == WHITE) 1 else 6) && b[two] == 0) out[c++] = move(at, two, p, 0, 0, DOUBLE)
                        }
                    }
                }
                KNIGHT -> for (d in KNIGHTS) { val to = at + d; if (to and 0x88 != 0) continue; val q = b[to]; if (q == 0) { if (!takesOnly) out[c++] = move(at, to, p, 0, 0, 0) } else if (q and 8 != me) out[c++] = move(at, to, p, q, 0, 0) }
                KING -> {
                    for (d in ROUND) { val to = at + d; if (to and 0x88 != 0) continue; val q = b[to]; if (q == 0) { if (!takesOnly) out[c++] = move(at, to, p, 0, 0, 0) } else if (q and 8 != me) out[c++] = move(at, to, p, q, 0, 0) }
                    if (!takesOnly && castle and (if (me == WHITE) 3 else 12) != 0) {
                        val home = if (me == WHITE) 4 else 0x74; val foe = me xor 8
                        if (at == home && !attacked(home, foe)) {
                            if (castle and (if (me == WHITE) 1 else 4) != 0 && b[home + 1] == 0 && b[home + 2] == 0 && b[home + 3] == (ROOK or me) && !attacked(home + 1, foe) && !attacked(home + 2, foe)) out[c++] = move(at, home + 2, p, 0, 0, CASTLE)
                            if (castle and (if (me == WHITE) 2 else 8) != 0 && b[home - 1] == 0 && b[home - 2] == 0 && b[home - 3] == 0 && b[home - 4] == (ROOK or me) && !attacked(home - 1, foe) && !attacked(home - 2, foe)) out[c++] = move(at, home - 2, p, 0, 0, CASTLE)
                        }
                    }
                }
                else -> {
                    val a = if (p and 7 == BISHOP) 4 else 0; val z = if (p and 7 == ROOK) 4 else 8
                    for (i in a until z) {
                        val d = ROUND[i]; var to = at + d
                        while (to and 0x88 == 0) {
                            val q = b[to]
                            if (q == 0) { if (!takesOnly) out[c++] = move(at, to, p, 0, 0, 0) } else { if (q and 8 != me) out[c++] = move(at, to, p, q, 0, 0); break }
                            to += d
                        }
                    }
                }
            }
        }
        return c
    }

    private fun room() { if (n >= past.size) { past = past.copyOf(past.size * 2); pastKeys = pastKeys.copyOf(pastKeys.size * 2) } }
    private fun put(at: Int, p: Int) { b[at] = p; key = key xor Z[p * 128 + at] }
    private fun lift(at: Int) { key = key xor Z[b[at] * 128 + at]; b[at] = 0 }

    /** Plays [m]. Returns false, with nothing changed, if that would leave the king in check. */
    internal fun make(m: Int): Boolean {
        room()
        past[n] = castle or ((ep and 0xff) shl 4) or (half shl 12); pastKeys[n] = key; n++
        val from = src(m); val to = dst(m); val p = b[from]; val me = side
        if (ep != NONE) key = key xor Z_EP[ep and 7]
        ep = NONE
        half = if (p and 7 == PAWN || took(m) != 0) 0 else half + 1
        if (flag(m) == PASSING) lift(to - (if (me == WHITE) 16 else -16)) else if (b[to] != 0) lift(to)
        lift(from)
        put(to, if (promo(m) != 0) promo(m) or me else p)
        when (flag(m)) {
            DOUBLE -> {
                // Worth remembering only when an enemy pawn can really take it, so equal positions count as equal.
                val foe = PAWN or (me xor 8)
                if ((to + 1) and 0x88 == 0 && b[to + 1] == foe || (to - 1) and 0x88 == 0 && b[to - 1] == foe) { ep = (from + to) / 2; key = key xor Z_EP[ep and 7] }
            }
            CASTLE -> { val r = ROOK or me; if (to > from) { lift(to + 1); put(to - 1, r) } else { lift(to - 2); put(to + 1, r) } }
        }
        if (p and 7 == KING) king[me shr 3] = to
        val was = castle
        castle = castle and KEEPS[from] and KEEPS[to]
        if (castle != was) key = key xor Z_CASTLE[was] xor Z_CASTLE[castle]
        side = me xor 8; key = key xor Z_SIDE
        if (me == BLACK) full++
        if (attacked(king[me shr 3], side)) { unmake(m); return false }
        return true
    }

    internal fun unmake(m: Int) {
        side = side xor 8
        val me = side; val from = src(m); val to = dst(m)
        if (me == BLACK) full--
        b[from] = if (promo(m) != 0) PAWN or me else b[to]
        b[to] = 0
        if (flag(m) == PASSING) b[to - (if (me == WHITE) 16 else -16)] = took(m) else if (took(m) != 0) b[to] = took(m)
        if (flag(m) == CASTLE) { if (to > from) { b[to + 1] = b[to - 1]; b[to - 1] = 0 } else { b[to - 2] = b[to + 1]; b[to + 1] = 0 } }
        if (b[from] and 7 == KING) king[me shr 3] = from
        n--
        val u = past[n]; castle = u and 15; ep = (u shr 4) and 0xff; half = u ushr 12; key = pastKeys[n]
    }

    /** Lets the other side move twice. Only used while thinking, to notice quickly that a position is winning. */
    internal fun pass() { room(); past[n] = castle or ((ep and 0xff) shl 4) or (half shl 12); pastKeys[n] = key; n++; if (ep != NONE) key = key xor Z_EP[ep and 7]; ep = NONE; side = side xor 8; key = key xor Z_SIDE }
    internal fun unpass() { n--; side = side xor 8; val u = past[n]; castle = u and 15; ep = (u shr 4) and 0xff; half = u ushr 12; key = pastKeys[n] }

    /** Whether this exact position has been on the board before, since the last move that can't be taken back. */
    internal fun repeated(): Boolean { var i = n - 2; val end = n - half; while (i >= end && i >= 0) { if (pastKeys[i] == key) return true; i -= 2 }; return false }

    fun legal(): List<Int> { val m = IntArray(256); val c = moves(m, 0, false); return (0 until c).map { m[it] }.filter { x -> make(x).also { if (it) unmake(x) } } }

    /** Plays [m] for good. */
    fun play(m: Int) { check(make(m)) { "That move isn't allowed here" } }

    enum class End { MATE, STALEMATE, DRAW }
    fun end(): End? {
        if (legal().isEmpty()) return if (inCheck) End.MATE else End.STALEMATE
        val left = b.filterIndexed { i, p -> i and 0x88 == 0 && p != 0 && p and 7 != KING }
        if (half >= 100 || left.isEmpty() || left.size == 1 && (left[0] and 7 == KNIGHT || left[0] and 7 == BISHOP)) return End.DRAW
        return null
    }

    // ---- Saying it ----

    /** A move the way players write it: Nf3, exd5, O-O, e8=Q+. */
    fun san(m: Int): String {
        val p = b[src(m)] and 7
        val s = if (flag(m) == CASTLE) (if (dst(m) > src(m)) "O-O" else "O-O-O") else buildString {
            if (p == PAWN) { if (took(m) != 0) append('a' + (src(m) and 7)) } else {
                append(LETTERS[p])
                val twins = legal().filter { it != m && dst(it) == dst(m) && b[src(it)] == b[src(m)] && src(it) != src(m) }
                if (twins.isNotEmpty()) {
                    val file = twins.none { src(it) and 7 == src(m) and 7 }; val rank = twins.none { src(it) shr 4 == src(m) shr 4 }
                    if (file) append('a' + (src(m) and 7)) else if (rank) append('1' + (src(m) shr 4)) else append(name(src(m)))
                }
            }
            if (took(m) != 0) append('x')
            append(name(dst(m)))
            if (promo(m) != 0) append('=').append(LETTERS[promo(m)])
        }
        make(m); val e = if (inCheck) (if (legal().isEmpty()) "#" else "+") else ""; unmake(m)
        return s + e
    }

    /** The same move in words, for a bubble or a voice. */
    fun words(m: Int): String {
        val p = NAMES[b[src(m)] and 7]
        make(m); val check = inCheck; val mate = check && legal().isEmpty(); unmake(m)
        val s = when {
            flag(m) == CASTLE -> "Castles"
            took(m) != 0 -> "$p takes ${NAMES[took(m) and 7].lowercase()} on ${name(dst(m))}"
            else -> "$p to ${name(dst(m))}"
        }
        return s + (if (promo(m) != 0) ", a new ${NAMES[promo(m)].lowercase()}" else "") + if (mate) ", checkmate" else if (check) ", check" else ""
    }

    /** The legal move written as [s], such as e2e4 or Nf3. */
    fun find(s: String): Int? {
        val t = s.trim().trimEnd('+', '#', '!', '?')
        return legal().firstOrNull { m -> coded(m) == t.lowercase() } ?: legal().firstOrNull { m -> san(m).trimEnd('+', '#') == t || san(m).trimEnd('+', '#').replace("=", "") == t }
    }

    companion object {
        const val WHITE = 0; const val BLACK = 8
        const val PAWN = 1; const val KNIGHT = 2; const val BISHOP = 3; const val ROOK = 4; const val QUEEN = 5; const val KING = 6
        internal const val NONE = 0x7f
        internal const val DOUBLE = 1; internal const val PASSING = 2; internal const val CASTLE = 3
        const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        const val LETTERS = ".PNBRQK..pnbrqk"
        val NAMES = arrayOf("", "Pawn", "Knight", "Bishop", "Rook", "Queen", "King")

        internal val KNIGHTS = intArrayOf(33, 31, 18, 14, -33, -31, -18, -14)
        /** Straight lines first, then diagonals. */
        internal val ROUND = intArrayOf(1, -1, 16, -16, 17, 15, -17, -15)
        private val PAWN_TAKES = intArrayOf(-1, 1)
        private val PROMOTE = intArrayOf(QUEEN, KNIGHT, ROOK, BISHOP)
        /** Which castling rights survive a move from or to each square. */
        private val KEEPS = IntArray(128) { 15 }.also { it[0] = 13; it[7] = 14; it[4] = 12; it[0x70] = 7; it[0x77] = 11; it[0x74] = 3 }

        private val random = java.util.Random(20261223L)
        private val Z = LongArray(16 * 128) { random.nextLong() }
        private val Z_EP = LongArray(8) { random.nextLong() }
        private val Z_CASTLE = LongArray(16) { random.nextLong() }
        private val Z_SIDE = random.nextLong()

        internal fun move(from: Int, to: Int, piece: Int, took: Int, promo: Int, flag: Int) = from or (to shl 7) or (piece shl 14) or (took shl 18) or (promo shl 22) or (flag shl 25)
        internal fun src(m: Int) = m and 0x7f
        internal fun dst(m: Int) = (m shr 7) and 0x7f
        internal fun moved(m: Int) = (m shr 14) and 15
        internal fun took(m: Int) = (m shr 18) and 15
        internal fun promo(m: Int) = (m shr 22) and 7
        internal fun flag(m: Int) = (m shr 25) and 3

        private fun wide(square: Int) = (square shr 3) * 16 + (square and 7)
        private fun narrow(w: Int) = (w shr 4) * 8 + (w and 7)
        private fun name(w: Int) = "${'a' + (w and 7)}${'1' + (w shr 4)}"
        /** Squares counted from a1, along each rank: b1 is 1, a2 is 8. */
        fun source(m: Int) = narrow(src(m))
        fun target(m: Int) = narrow(dst(m))
        fun promotes(m: Int) = promo(m) != 0
        fun coded(m: Int) = name(src(m)) + name(dst(m)) + (if (promo(m) != 0) LETTERS[promo(m) or 8].toString() else "")

        fun start(): Chess = of(START)!!

        /** Reads a position. Null if it couldn't be a real one. */
        fun of(fen: String): Chess? {
            val p = fen.trim().split(Regex("\\s+"))
            val c = Chess()
            val rows = p[0].split('/'); if (rows.size != 8) return null
            for ((i, row) in rows.withIndex()) {
                var f = 0
                for (ch in row) { if (ch.isDigit()) { f += ch - '0'; continue }; val k = LETTERS.indexOf(ch); if (k <= 0 || f > 7) return null; c.b[(7 - i) * 16 + f] = k; if (k and 7 == KING) { if (c.king[k shr 3] != NONE) return null; c.king[k shr 3] = (7 - i) * 16 + f }; f++ }
                if (f != 8) return null
            }
            if (c.king.any { it == NONE } || c.king[0].let { w -> c.king[1].let { b -> abs((w shr 4) - (b shr 4)) <= 1 && abs((w and 7) - (b and 7)) <= 1 } }) return null
            if ((0..7).any { c.b[it] and 7 == PAWN || c.b[0x70 + it] and 7 == PAWN }) return null
            c.side = if (p.getOrNull(1) == "b") BLACK else WHITE
            val rights = p.getOrNull(2).orEmpty()
            // A right only counts while king and rook are still at home.
            if ('K' in rights && c.b[4] == KING && c.b[7] == ROOK) c.castle = c.castle or 1
            if ('Q' in rights && c.b[4] == KING && c.b[0] == ROOK) c.castle = c.castle or 2
            if ('k' in rights && c.b[0x74] == (KING or 8) && c.b[0x77] == (ROOK or 8)) c.castle = c.castle or 4
            if ('q' in rights && c.b[0x74] == (KING or 8) && c.b[0x70] == (ROOK or 8)) c.castle = c.castle or 8
            p.getOrNull(3)?.takeIf { it.length == 2 && it[0] in 'a'..'h' && it[1] in '1'..'8' }?.let { c.ep = (it[1] - '1') * 16 + (it[0] - 'a') }
            c.half = p.getOrNull(4)?.toIntOrNull() ?: 0; c.full = p.getOrNull(5)?.toIntOrNull() ?: 1
            // The side that just moved can't have left its own king in check.
            if (c.attacked(c.king[(c.side xor 8) shr 3], c.side)) return null
            for (i in 0 until 128) if (i and 0x88 == 0 && c.b[i] != 0) c.key = c.key xor Z[c.b[i] * 128 + i]
            if (c.ep != NONE) c.key = c.key xor Z_EP[c.ep and 7]
            c.key = c.key xor Z_CASTLE[c.castle]
            if (c.side == BLACK) c.key = c.key xor Z_SIDE
            return c
        }
    }
}
