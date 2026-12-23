package dev.tara.engine.play

/** One square of a drawn board, as the eye sees it: theme, font or drawn, position, column and row from the top left. */
object PeekCell {
    @JvmStatic fun main(a: Array<String>) {
        val k = Paint.Look(theme = Paint.themes.getValue(a[0]), font = a[1] != "drawn"); val p = Paint.pixels(Paint.board(a[2], k)); val l = BoardEye.checkered(p)!!
        val c = BoardEye.cell(p, l, a[3].toInt(), a[4].toInt()); println("$l full ${c.full} cover ${c.cover} tone ${"%06x".format(c.tone)} ground ${"%06x".format(c.ground)}")
        for (y in 0 until 32) println((0 until 32).joinToString("") { x -> if (c.shape[y] shr x and 1 == 1) "#" else "." } + "   " + (0 until 32).joinToString("") { x -> if (!c.full) "" else if (c.mark[y] shr x and 1 == 1) "%x".format(c.light[y * 32 + x] / 16) else "." })
    }
}
