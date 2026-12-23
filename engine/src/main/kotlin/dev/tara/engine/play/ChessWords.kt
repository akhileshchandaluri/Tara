package dev.tara.engine.play

import dev.tara.engine.Names

/** Finds the move someone means: "knight to f3", "pawn e4", "take the queen", "e2 e4", "castle", "ghoda aage karo". */
object ChessWords {
    private val pieces = mapOf(1 to "pawn pawns soldier sipahi pyada bantu", 2 to "knight night horse ghoda gurram", 3 to "bishop camel oont", 4 to "rook elephant castle hathi enugu", 5 to "queen wazir rani mantri", 6 to "king raja raju")
        .flatMap { (k, v) -> v.split(' ').map { it to k } }.toMap()
    private val files = mapOf("ay" to 'a', "bee" to 'b', "be" to 'b', "see" to 'c', "sea" to 'c', "dee" to 'd', "ee" to 'e', "ef" to 'f', "gee" to 'g', "ji" to 'g', "aitch" to 'h', "age" to 'h')
    private val ranks = mapOf("one" to 1, "two" to 2, "to" to 2, "three" to 3, "four" to 4, "for" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "ate" to 8)

    /** Every square that is named, in order, also when it was heard as "e four" or "knight f 3". */
    fun squares(words: String): List<Int> {
        val t = Names.plain(words).split(' '); val out = ArrayList<Int>(); var i = 0
        while (i < t.size) {
            val w = t[i]
            if (w.length == 2 && w[0] in 'a'..'h' && w[1] in '1'..'8') { out += (w[1] - '1') * 8 + (w[0] - 'a'); i++; continue }
            val f = if (w.length == 1 && w[0] in 'a'..'h') w[0] else files[w]; val r = t.getOrNull(i + 1)?.let { n -> n.singleOrNull()?.takeIf { it in '1'..'8' }?.let { it - '0' } ?: ranks[n] }
            if (f != null && r != null) { out += (r - 1) * 8 + (f - 'a'); i += 2 } else i++
        }
        return out
    }

    /** The legal moves that fit [words]. Null when they name no piece, no square and no way of moving, so any good move will do. */
    fun fits(g: Chess, words: String): List<Int>? {
        val t = Names.plain(words).split(' '); val at = squares(words); val all = g.legal()
        if (Regex("\\bcastl(?:e|ing)\\b").containsMatchIn(Names.plain(words)) && at.isEmpty()) all.filter { Chess.coded(it).let { c -> c in setOf("e1g1", "e8g8", "e1c1", "e8c8") } && g.piece(Chess.source(it)) and 7 == 6 }.let { if (it.isNotEmpty()) return it }
        val named = t.mapNotNull { pieces[it] }.distinct(); val takes = t.any { it in setOf("take", "takes", "capture", "captures", "kill", "eat", "maro", "champu") }
        if (at.isEmpty() && named.isEmpty() && !takes) return null
        return all.filter { m ->
            val from = Chess.source(m); val to = Chess.target(m); val kind = g.piece(from) and 7; val hit = g.piece(to) and 7
            when {
                at.size >= 2 -> from == at[0] && to == at[1]
                at.size == 1 -> (to == at[0] || from == at[0] && named.isEmpty()) && (named.isEmpty() || kind == named[0])
                takes && named.isNotEmpty() -> hit == named.last() && (named.size < 2 || kind == named[0])
                takes -> hit != 0
                else -> kind == named[0]
            }
        }
    }
}
