package dev.tara.engine.play

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Chooses a chess move by looking ahead, a little deeper each time round until the time is up. It runs entirely on the
 * phone, so a move takes well under a second and works without a connection.
 */
class ChessMind(bits: Int = 18) {
    /** [score] is in hundredths of a pawn for the side to move. [mate] is the number of moves to checkmate, if one is found. */
    class Thought(val move: Int, val score: Int, val depth: Int, val nodes: Long, val ms: Int, val line: List<Int>, val book: Boolean = false) {
        val mate: Int? get() = if (abs(score) > MATE - 200) (MATE - abs(score) + 1) / 2 * (if (score > 0) 1 else -1) else null
    }

    private val mask = (1 shl bits) - 1
    private val keys = LongArray(mask + 1)
    private val data = LongArray(mask + 1)
    private val lists = IntArray(PLIES * 256)
    private val order = IntArray(PLIES * 256)
    private val killers = IntArray(PLIES * 2)
    private val history = IntArray(16 * 128)
    private val files = IntArray(20)
    private val lows = IntArray(20)
    private var nodes = 0L
    private var end = 0L
    private var over = false
    private var cancel: () -> Boolean = { false }
    private var rootMove = 0

    /** Thinks for about [ms] and never much longer. Null when there is no legal move. */
    fun think(at: Chess, ms: Int, cancel: () -> Boolean = { false }): Thought? {
        val began = System.nanoTime()
        fun spent() = ((System.nanoTime() - began) / 1_000_000).toInt()
        val legal = at.legal(); if (legal.isEmpty()) return null
        BOOK[at.key]?.filter { it in legal }?.randomOrNull()?.let { return Thought(it, 0, 0, 0, spent(), listOf(it), true) }
        if (legal.size == 1) return Thought(legal[0], 0, 1, 1, spent(), legal)
        val p = at.copy()
        this.cancel = cancel; nodes = 0; over = false; end = began + ms * 1_000_000L
        killers.fill(0); for (i in history.indices) history[i] = history[i] shr 3
        var best = Thought(legal[0], 0, 0, 0, 0, listOf(legal[0]))
        var guess = 0
        for (depth in 1..40) {
            rootMove = 0
            var wide = if (depth < 4) INFINITE else 35
            var low = max(-INFINITE, guess - wide); var high = min(INFINITE, guess + wide)
            var v: Int
            while (true) {
                v = search(p, depth, low, high, 0, true)
                if (over) break
                if (v <= low) { wide *= 4; low = max(-INFINITE, v - wide) } else if (v >= high) { wide *= 4; high = min(INFINITE, v + wide) } else break
            }
            if (over && (rootMove == 0 || depth == 1)) break
            if (rootMove != 0 && (!over || v > best.score)) { guess = if (over) best.score else v; best = Thought(rootMove, guess, if (over) best.depth else depth, nodes, spent(), line(p, rootMove, depth)) }
            if (over) break
            // The next round takes several times as long as this one, so there is no point in starting it late.
            if (spent() * 2 > ms || abs(v) > MATE - 200 && depth > MATE - abs(v) + 2) break
        }
        return Thought(best.move, best.score, best.depth, nodes, spent(), best.line)
    }

    /** The moves both sides are expected to play, read back from what was remembered. */
    private fun line(p: Chess, first: Int, most: Int): List<Int> {
        val out = ArrayList<Int>(); var m = first
        while (out.size < min(most, 8) && m != 0 && p.legal().contains(m) && p.make(m)) { out += m; m = if (keys[(p.key and mask.toLong()).toInt()] == p.key) (data[(p.key and mask.toLong()).toInt()] and 0x7ffffff).toInt() else 0 }
        for (x in out.reversed()) p.unmake(x)
        return out
    }

    internal fun free() { end = Long.MAX_VALUE; over = false }
    private fun late(): Boolean { if (!over && nodes and 1023 == 0L && (System.nanoTime() > end || cancel())) over = true; return over }

    internal fun search(p: Chess, depth: Int, alpha: Int, beta: Int, ply: Int, mayPass: Boolean): Int {
        var a = alpha; var d = depth
        nodes++
        if (late()) return 0
        if (ply > 0) {
            if (p.half >= 100 || p.repeated()) return 0
            // A mate already found closer to the top can't be beaten from here.
            a = max(a, -MATE + ply); val b = min(beta, MATE - ply - 1); if (a >= b) return a
        }
        val check = p.inCheck
        if (check) d++
        if (d <= 0 || ply >= PLIES - 4) return quiet(p, a, beta, ply, 0)

        val slot = (p.key and mask.toLong()).toInt()
        var known = 0
        if (keys[slot] == p.key) {
            val e = data[slot]
            known = (e and 0x7ffffff).toInt()
            if (ply > 0 && ((e ushr 43) and 0xff).toInt() >= d && beta - alpha == 1) {
                var s = ((e ushr 27) and 0xffff).toInt() - 32768
                if (s > MATE - 200) s -= ply else if (s < -MATE + 200) s += ply
                when (((e ushr 51) and 3).toInt()) { EXACT -> return s; LOWER -> if (s >= beta) return s; UPPER -> if (s <= a) return s }
            }
        }

        val still = if (check) -INFINITE else judge(p)
        if (!check && beta - alpha == 1 && ply > 0) {
            // So far ahead that a quiet move or two won't change it.
            if (d <= 3 && still - 95 * d >= beta && abs(beta) < MATE - 200) return still
            if (mayPass && d >= 3 && still >= beta && pieces(p)) {
                p.pass(); val s = -search(p, d - 3 - d / 6, -beta, -beta + 1, ply + 1, false); p.unpass()
                if (over) return 0
                if (s >= beta) return if (s > MATE - 200) beta else s
            }
        }

        val at = ply * 256
        val count = p.moves(lists, at, false) - at
        rank(p, at, count, known, ply)
        var best = -INFINITE; var move = 0; var tried = 0
        for (i in 0 until count) {
            next(at, i, count)
            val m = lists[at + i]
            val calm = Chess.took(m) == 0 && Chess.promo(m) == 0
            if (calm && !check && d <= 2 && tried > 0 && best > -MATE + 200 && a < MATE - 200 && still + 110 * d + 60 <= a) continue
            if (!p.make(m)) continue
            tried++
            var s: Int
            if (tried == 1) s = -search(p, d - 1, -beta, -a, ply + 1, true)
            else {
                var less = 0
                if (d >= 3 && tried > 3 && calm && !check && !p.inCheck) { less = 1 + (if (tried > 8) 1 else 0) + (if (d > 6) 1 else 0); if (m == killers[ply * 2] || m == killers[ply * 2 + 1]) less-- }
                s = -search(p, d - 1 - less, -a - 1, -a, ply + 1, true)
                if (s > a && less > 0) s = -search(p, d - 1, -a - 1, -a, ply + 1, true)
                if (s > a && s < beta) s = -search(p, d - 1, -beta, -a, ply + 1, true)
            }
            p.unmake(m)
            if (over) return 0
            if (s > best) {
                best = s; move = m
                if (ply == 0) rootMove = m
                if (s > a) {
                    a = s
                    if (s >= beta) {
                        if (calm) { if (killers[ply * 2] != m) { killers[ply * 2 + 1] = killers[ply * 2]; killers[ply * 2] = m }; val h = Chess.moved(m) * 128 + Chess.dst(m); history[h] = min(1 shl 20, history[h] + d * d) }
                        break
                    }
                }
            }
        }
        if (tried == 0) return if (check) -MATE + ply else 0
        val kind = if (best >= beta) LOWER else if (best > alpha) EXACT else UPPER
        val s = if (best > MATE - 200) best + ply else if (best < -MATE + 200) best - ply else best
        keys[slot] = p.key
        data[slot] = move.toLong() or ((s + 32768).toLong() shl 27) or (min(255, d).toLong() shl 43) or (kind.toLong() shl 51)
        return best
    }

    /** Follows captures until the position is calm, so a piece is never counted while it is about to be taken. */
    private fun quiet(p: Chess, alpha: Int, beta: Int, ply: Int, deep: Int): Int {
        nodes++
        if (late()) return 0
        val still = judge(p)
        if (still >= beta || ply >= PLIES - 2) return still
        var a = max(alpha, still)
        val at = ply * 256
        val count = p.moves(lists, at, true) - at
        rank(p, at, count, 0, ply)
        for (i in 0 until count) {
            next(at, i, count)
            val m = lists[at + i]
            val worth = WORTH[Chess.took(m) and 7]
            if (still + worth + 180 < a && Chess.promo(m) == 0) continue
            if (deep > 0 && poor(p, m)) continue
            if (!p.make(m)) continue
            val s = -quiet(p, -beta, -a, ply + 1, deep + 1)
            p.unmake(m)
            if (over) return 0
            if (s >= beta) return s
            if (s > a) a = s
        }
        return a
    }

    /** Taking something cheap with something dear, where a pawn takes back. */
    private fun poor(p: Chess, m: Int): Boolean {
        if (WORTH[Chess.took(m) and 7] >= WORTH[Chess.moved(m) and 7]) return false
        val to = Chess.dst(m); val foe = p.side xor 8; val up = if (foe == Chess.WHITE) -16 else 16
        val l = to + up - 1; val r = to + up + 1
        return l and 0x88 == 0 && p.b[l] == (Chess.PAWN or foe) || r and 0x88 == 0 && p.b[r] == (Chess.PAWN or foe)
    }

    /** With a single piece left, having to move can be what loses, so skipping a turn proves nothing. */
    private fun pieces(p: Chess): Boolean { var c = 0; for (r in 0..7) for (f in 0..7) { val q = p.b[r * 16 + f]; if (q != 0 && q and 8 == p.side && q and 7 != Chess.PAWN && q and 7 != Chess.KING && ++c > 1) return true }; return false }

    private fun rank(p: Chess, at: Int, count: Int, known: Int, ply: Int) {
        for (i in 0 until count) {
            val m = lists[at + i]; val t = Chess.took(m) and 7
            order[at + i] = when {
                m == known -> 1 shl 30
                t != 0 -> (1 shl 26) + WORTH[t] * 16 - WORTH[Chess.moved(m) and 7] - (if (poor(p, m)) 1 shl 25 else 0) + (if (Chess.promo(m) != 0) 4000 else 0)
                Chess.promo(m) == Chess.QUEEN -> (1 shl 26) + 9000
                m == killers[ply * 2] -> (1 shl 24) + 1
                m == killers[ply * 2 + 1] -> 1 shl 24
                else -> history[Chess.moved(m) * 128 + Chess.dst(m)]
            }
        }
    }

    private fun next(at: Int, i: Int, count: Int) {
        var top = i
        for (j in i + 1 until count) if (order[at + j] > order[at + top]) top = j
        if (top != i) { val m = lists[at + i]; lists[at + i] = lists[at + top]; lists[at + top] = m; val o = order[at + i]; order[at + i] = order[at + top]; order[at + top] = o }
    }

    // ---- Judging a position ----

    /** How good the position looks for the side to move, without looking ahead. */
    internal fun judge(p: Chess): Int {
        val b = p.b
        var mg = 0; var eg = 0; var phase = 0
        files.fill(0); lows.fill(9, 0, 10); lows.fill(-1, 10, 20)
        // Pawns first: how many on each file, and how far back the last one stands.
        for (r in 1..6) for (f in 0..7) { val q = b[r * 16 + f]; if (q == Chess.PAWN) { files[f + 1]++; if (r < lows[f + 1]) lows[f + 1] = r } else if (q == (Chess.PAWN or 8)) { files[f + 11]++; if (r > lows[f + 11]) lows[f + 11] = r } }
        var whiteBishops = 0; var blackBishops = 0
        for (r in 0..7) for (f in 0..7) {
            val at = r * 16 + f; val q = b[at]; if (q == 0) continue
            val k = q and 7; val white = q and 8 == 0
            val rr = if (white) r else 7 - r
            val i = k * 64 + rr * 8 + f
            var m = MG[i]; var e = EG[i]
            phase += PHASE[k]
            when (k) {
                Chess.PAWN -> {
                    val own = if (white) 0 else 10; val foe = 10 - own
                    if (files[own + f + 1] > 1) { m -= 6; e -= 13 }
                    if (files[own + f] == 0 && files[own + f + 2] == 0) { m -= 12; e -= 10 }
                    val free = if (white) (lows[foe + f] <= r && lows[foe + f + 1] <= r && lows[foe + f + 2] <= r) else (lows[foe + f] >= r && lows[foe + f + 1] >= r && lows[foe + f + 2] >= r)
                    if (free) { m += PASSED[rr] / 2; e += PASSED[rr]; val ahead = at + if (white) 16 else -16; if (b[ahead] == 0) e += PASSED[rr] / 3 }
                }
                Chess.KNIGHT -> { var c = 0; for (d in Chess.KNIGHTS) { val to = at + d; if (to and 0x88 == 0 && (b[to] == 0 || b[to] and 8 != q and 8)) c++ }; m += (c - 4) * 4; e += (c - 4) * 4 }
                Chess.BISHOP -> { if (white) whiteBishops++ else blackBishops++; val c = reach(b, at, 4, 8, q and 8); m += (c - 6) * 4; e += (c - 6) * 4 }
                Chess.ROOK -> {
                    val c = reach(b, at, 0, 4, q and 8); m += (c - 6) * 2; e += (c - 6) * 4
                    val own = if (white) 0 else 10
                    if (files[own + f + 1] == 0) { m += if (files[11 - own + f] == 0) 26 else 13; e += 8 }
                }
                Chess.QUEEN -> { val c = reach(b, at, 0, 8, q and 8); m += c - 12; e += (c - 12) * 2 }
                Chess.KING -> if (rr <= 1) {
                    val own = if (white) 0 else 10
                    // A king behind its own pawns is safe. An open file beside it is not.
                    for (x in max(0, f - 1)..min(7, f + 1)) { val near = b[(if (white) r + 1 else r - 1) * 16 + x]; if (near == (Chess.PAWN or (q and 8))) m += 11 else if (files[own + x + 1] == 0) m -= 17 }
                }
            }
            if (white) { mg += m; eg += e } else { mg -= m; eg -= e }
        }
        if (whiteBishops > 1) { mg += 24; eg += 42 }
        if (blackBishops > 1) { mg -= 24; eg -= 42 }
        val t = min(24, phase)
        val s = (mg * t + eg * (24 - t)) / 24
        return (if (p.side == Chess.WHITE) s else -s) + 9
    }

    private fun reach(b: IntArray, at: Int, from: Int, until: Int, me: Int): Int {
        var c = 0
        for (i in from until until) { val d = Chess.ROUND[i]; var to = at + d; while (to and 0x88 == 0) { val q = b[to]; if (q != 0) { if (q and 8 != me) c++; break }; c++; to += d } }
        return c
    }

    companion object {
        const val MATE = 30000
        private const val INFINITE = 31000
        private const val PLIES = 96
        private const val EXACT = 1; private const val LOWER = 2; private const val UPPER = 3
        private val WORTH = intArrayOf(0, 100, 325, 335, 500, 975, 20000, 0)
        private val PHASE = intArrayOf(0, 0, 1, 1, 2, 4, 0, 0)
        private val PASSED = intArrayOf(0, 8, 14, 26, 48, 84, 130, 0)

        /** Where each piece likes to stand, for the opening and for the end, seen from its own side of the board. */
        private val MG = IntArray(7 * 64)
        private val EG = IntArray(7 * 64)
        init {
            fun mid(x: Int) = min(x, 7 - x)
            for (r in 0..7) for (f in 0..7) {
                val c = mid(f) + mid(r); val i = r * 8 + f
                fun put(k: Int, m: Int, e: Int) { MG[k * 64 + i] = m; EG[k * 64 + i] = e }
                put(Chess.PAWN, 88 + when { r == 1 && f in 3..4 -> -22; r == 3 && f in 3..4 -> 26; r == 2 && f in 3..4 -> 8; r == 3 && (f == 2 || f == 5) -> if (f == 2) 14 else 3; r == 4 -> 8 + mid(f) * 5; r == 5 -> 16 + mid(f) * 6; r == 6 -> 45; r == 2 && (f == 6 || f == 1) -> 4; r == 1 && f in 5..7 -> 5; else -> 0 }, 104 + (r - 1) * 6 + (if (r == 6) 30 else 0))
                put(Chess.KNIGHT, 326 + c * 9 - 32 + (if (r in 3..5) 6 else 0) - (if (r == 0) 6 else 0), 298 + c * 7 - 24)
                put(Chess.BISHOP, 338 + c * 4 - 13 + (if (r == 1 && (f == 1 || f == 6)) 12 else 0) - (if (r == 0) 9 else 0), 312 + c * 4 - 12)
                put(Chess.ROOK, 488 + mid(f) * 3 - 4 + (if (r == 6) 20 else 0), 530 + (if (r == 6) 14 else 0) + (if (r >= 4) 4 else 0))
                put(Chess.QUEEN, 992 + c * 2 - 6 - (if (r in 2..4) 4 else 0), 962 + c * 6 - 16)
                put(Chess.KING, when { r == 0 -> intArrayOf(18, 30, 12, -12, 0, -10, 34, 20)[f]; r == 1 -> if (f <= 1 || f >= 6) 4 else -22; else -> -28 - r * 12 }, c * 11 - 32)
            }
        }

        /** Well-known openings. They make the first moves instant, and different from game to game. */
        private val BOOK: Map<Long, List<Int>> by lazy {
            val map = HashMap<Long, MutableList<Int>>()
            for (l in OPENINGS.trim().lines()) {
                val p = Chess.start()
                for (s in l.trim().split(' ')) { val m = p.find(s) ?: error("Opening move $s in $l"); map.getOrPut(p.key) { ArrayList() }.add(m); p.play(m) }
            }
            map
        }
        internal const val OPENINGS = """
            e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Be7 Re1 b5 Bb3 d6 c3 O-O
            e4 e5 Nf3 Nc6 Bc4 Bc5 c3 Nf6 d3 d6 O-O O-O
            e4 e5 Nf3 Nc6 Bc4 Nf6 d3 Be7 O-O O-O Re1 d6
            e4 e5 Nf3 Nf6 Nxe5 d6 Nf3 Nxe4 d4 d5 Bd3 Be7 O-O O-O
            e4 e5 Nf3 Nc6 d4 exd4 Nxd4 Nf6 Nxc6 bxc6 Bd3 d5
            e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 a6 Be2 e5 Nb3 Be7 O-O O-O
            e4 c5 Nf3 Nc6 d4 cxd4 Nxd4 Nf6 Nc3 d6 Be2 e5
            e4 c5 Nf3 e6 d4 cxd4 Nxd4 a6 Bd3 Nf6 O-O d6
            e4 c5 c3 d5 exd5 Qxd5 d4 Nf6 Nf3 e6 Be2 Nc6 O-O Be7
            e4 e6 d4 d5 Nc3 Nf6 e5 Nfd7 f4 c5 Nf3 Nc6 Be3 cxd4 Nxd4
            e4 e6 d4 d5 e5 c5 c3 Nc6 Nf3 Qb6 a3 c4
            e4 c6 d4 d5 e5 Bf5 Nf3 e6 Be2 Nd7 O-O Ne7
            e4 c6 d4 d5 Nc3 dxe4 Nxe4 Bf5 Ng3 Bg6 h4 h6 Nf3 Nd7
            e4 d5 exd5 Qxd5 Nc3 Qa5 d4 Nf6 Nf3 c6 Bc4 Bf5
            e4 d6 d4 Nf6 Nc3 g6 Nf3 Bg7 Be2 O-O O-O
            d4 d5 c4 e6 Nc3 Nf6 Bg5 Be7 e3 O-O Nf3 h6 Bh4 b6
            d4 d5 c4 c6 Nf3 Nf6 Nc3 dxc4 a4 Bf5 e3 e6 Bxc4 Bb4 O-O O-O
            d4 d5 c4 dxc4 Nf3 Nf6 e3 e6 Bxc4 c5 O-O a6
            d4 d5 Nf3 Nf6 Bf4 e6 e3 Bd6 Bg3 O-O Bd3 c5 c3 Nc6 Nbd2
            d4 Nf6 c4 e6 Nc3 Bb4 e3 O-O Bd3 d5 Nf3 c5 O-O
            d4 Nf6 c4 e6 Nf3 b6 g3 Ba6 b3 Bb4 Bd2 Be7 Bg2 c6
            d4 Nf6 c4 g6 Nc3 Bg7 e4 d6 Nf3 O-O Be2 e5 O-O Nc6
            d4 Nf6 c4 g6 Nc3 d5 cxd5 Nxd5 e4 Nxc3 bxc3 Bg7 Nf3 c5
            d4 Nf6 Bf4 d5 e3 c5 c3 Nc6 Nd2 e6 Ngf3 Bd6 Bg3 O-O
            d4 f5 g3 Nf6 Bg2 e6 Nf3 Be7 O-O O-O c4 d6
            c4 e5 Nc3 Nf6 Nf3 Nc6 g3 d5 cxd5 Nxd5 Bg2 Nb6 O-O Be7
            c4 c5 Nf3 Nf6 Nc3 Nc6 g3 d5 cxd5 Nxd5 Bg2 Nc7 O-O e5
            Nf3 d5 g3 Nf6 Bg2 e6 O-O Be7 d3 O-O Nbd2 c5 e4 Nc6
            Nf3 d5 d4 Nf6 c4 e6 Nc3 Be7 Bf4 O-O e3 c5
        """
    }
}
