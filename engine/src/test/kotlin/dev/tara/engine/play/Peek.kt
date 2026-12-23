package dev.tara.engine.play

/** Prints what the chess mind thinks at each length of time. For trying things by hand. */
object Peek {
    @JvmStatic fun main(args: Array<String>) {
        if (args.size > 1) {
            val p = Chess.of(args[0])!!; val mind = ChessMind()
            // Every move at the top, each looked at with a wide-open window.
            for (d in 1..args[2].toInt()) println("depth $d: " + args[1].split(',').joinToString("  ") { s -> val m = p.find(s)!!; p.make(m); mind.free(); val v = -mind.search(p, d - 1, -31000, 31000, 1, true); p.unmake(m); "$s $v" })
            return
        }
        val p = Chess.of(args[0])!!
        for (ms in listOf(5, 20, 80, 300, 1000)) ChessMind().think(p, ms)!!.let { t -> println("$ms ms: ${p.san(t.move)} score ${t.score} mate ${t.mate} depth ${t.depth} nodes ${t.nodes} took ${t.ms}") }
    }
}
