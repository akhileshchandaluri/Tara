package dev.tara.engine.play

/** Prints a board the way the eye sees it. For trying things by hand: a theme name with "font" or "drawn", or a picture file. */
object PeekBoard {
    @JvmStatic fun main(a: Array<String>) {
        val p = if (a[0].endsWith(".png")) Paint.load(a[0]) else Paint.pixels(Paint.board(Chess.START, Paint.Look(theme = Paint.themes.getValue(a[0]), font = a.getOrNull(1) != "drawn", scale = a.getOrNull(3)?.toDouble() ?: .88)))
        a.getOrNull(2)?.let { f -> Paint.save(Paint.board("r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4", Paint.Look(theme = Paint.themes.getValue(a[0]), font = a.getOrNull(1) != "drawn", labels = true)), f) }
        val t = System.nanoTime(); val l = BoardEye.checkered(p); println("board $l in ${(System.nanoTime() - t) / 1_000_000} ms"); if (l == null) return
        val v = BoardView.of(p, l)
        for (r in 0..7) println((0..7).joinToString(" ") { c -> v.cells[r * 8 + c].let { x -> if (x.full) "%06x/%02d".format(x.tone and 0xffffff, (x.cover * 100).toInt()) else "......   " } })
        if (v.cells[48].full && v.cells[0].full) {
            println("pawns in row 7 against the first: " + (0..7).joinToString(" ") { "%.3f".format(v.cells[48 + it].unlike(v.cells[48].shape)) }); println("pawns in row 2 against it: " + (0..7).joinToString(" ") { "%.3f".format(v.cells[8 + it].unlike(v.cells[48].shape)) })
            println("back row against a pawn: " + (0..7).joinToString(" ") { "%.3f".format(v.cells[it].unlike(v.cells[48].shape)) }); println("bottom row against a pawn: " + (0..7).joinToString(" ") { "%.3f".format(v.cells[56 + it].unlike(v.cells[48].shape)) })
        }
        for (row in listOf(0, 6, 7)) { println("row $row"); for (y in 0 until 32 step 2) println((0..5).joinToString("  ") { c -> (0 until 32).joinToString("") { x -> if (v.cells[row * 8 + c].shape[y] shr x and 1 == 1) "#" else "." } }) }
    }
}
