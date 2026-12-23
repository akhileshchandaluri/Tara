package dev.tara.engine.play

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.random.Random

class GridTest {
    private fun pixels(im: BufferedImage) = Pixels(im.width, im.height, IntArray(im.width * im.height) { im.getRGB(it % im.width, it / im.width) and 0xffffff })
    private fun page(draw: (java.awt.Graphics2D) -> Unit) = BufferedImage(540, 1200, BufferedImage.TYPE_INT_RGB).also { im -> val g = im.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); g.color = Color(0xfafafa); g.fillRect(0, 0, 540, 1200); draw(g); g.dispose() }

    /** Boards of lines, of tiles with gaps and of holes in a wall, each found from an idea that is off by as much as FreeAI's are. */
    @Test fun measuresBoardsOfEveryKind() {
        val r = Random(4); var worst = 0f
        val of = FloatArray(5); val total = FloatArray(5)
        repeat(100) { n ->
            val cols = listOf(3, 4, 7, 9, 8, 6)[n % 6]; val rows = listOf(3, 4, 6, 9, 8, 7)[n % 6]; val cell = r.nextInt(300, 500) / cols.toFloat(); val left = r.nextInt(10, 520 - (cell * cols).toInt()).toFloat(); val top = r.nextInt(120, 500).toFloat()
            val im = page { g ->
                when (n % 5) {
                    0 -> { g.color = Color(0x33475b); g.stroke = BasicStroke(5f); for (i in 1 until cols) g.drawLine((left + i * cell).toInt(), top.toInt(), (left + i * cell).toInt(), (top + rows * cell).toInt()); for (i in 1 until rows) g.drawLine(left.toInt(), (top + i * cell).toInt(), (left + cols * cell).toInt(), (top + i * cell).toInt()) }
                    1 -> for (i in 0 until rows) for (c in 0 until cols) { g.color = Color.getHSBColor(r.nextInt(5) * .17f, .4f, .9f); val gap = (cell * .05f).coerceAtLeast(2f); g.fillRoundRect((left + c * cell + gap).toInt(), (top + i * cell + gap).toInt(), (cell - 2 * gap).toInt(), (cell - 2 * gap).toInt(), 9, 9) }
                    3 -> for (i in 0 until rows) for (c in 0 until cols) { val x = left + c * cell; val y = top + i * cell; g.color = Color(0xefeeed); g.fill(java.awt.geom.RoundRectangle2D.Float(x + 2, y + 2, cell - 4, cell - 4, 8f, 8f)); val v = r.nextInt(6); g.color = Color(listOf(0xef4444, 0x3b82f6, 0x22c55e, 0xf59e0b, 0xa855f7, 0x14b8a6)[v]); val q = cell * .18f; when (v % 3) { 0 -> g.fill(java.awt.geom.Ellipse2D.Float(x + q, y + q, cell - 2 * q, cell - 2 * q)); 1 -> g.fill(java.awt.geom.Path2D.Float().apply { moveTo(x + cell / 2, y + q); lineTo(x + cell - q, y + cell / 2); lineTo(x + cell / 2, y + cell - q); lineTo(x + q, y + cell / 2); closePath() }); else -> g.fill(java.awt.geom.Rectangle2D.Float(x + q, y + q, cell - 2 * q, cell - 2 * q)) } }
                    4 -> { for (i in 0..cols) { g.color = Color(0x334155); g.stroke = BasicStroke(if (i % 3 == 0) 3f else 1f); g.draw(java.awt.geom.Line2D.Float(left + i * cell, top, left + i * cell, top + rows * cell)) }; for (i in 0..rows) { g.stroke = BasicStroke(if (i % 3 == 0) 3f else 1f); g.draw(java.awt.geom.Line2D.Float(left, top + i * cell, left + cols * cell, top + i * cell)) }; g.font = Font("SansSerif", Font.PLAIN, (cell * .6f).toInt()); for (i in 0 until rows) for (c in 0 until cols) if (r.nextInt(3) == 0) g.drawString("${1 + r.nextInt(9)}", left + c * cell + cell * .32f, top + i * cell + cell * .72f) }
                    else -> { g.color = Color(0x1d4ed8); g.fillRect(left.toInt(), top.toInt(), (cols * cell).toInt(), (rows * cell).toInt()); for (i in 0 until rows) for (c in 0 until cols) { g.color = Color(listOf(0xfafafa, 0xdc2626, 0xfacc15)[r.nextInt(3)]); val gap = cell * .1f; g.fillOval((left + c * cell + gap).toInt(), (top + i * cell + gap).toInt(), (cell - 2 * gap).toInt(), (cell - 2 * gap).toInt()) } }
                }
                g.color = Color.BLACK; g.font = Font("SansSerif", Font.BOLD, 26); g.drawString("Score 120", 20, 60)
            }
            fun off() = (r.nextFloat() - .5f) * 2 * .012f
            val rough = Lattice(left + off() * 540, top + off() * 1200, cell * (1 + off()), cols, rows, cell * (1 + off()))
            val l = GridEye.settle(pixels(im), rough)
            var w = 0f; for (c in 0 until cols) w = maxOf(w, abs(l.x(c) - (left + (c + .5f) * cell)) / cell); for (i in 0 until rows) w = maxOf(w, abs(l.y(i) - (top + (i + .5f) * cell)) / cell)
            of[n % 5] = maxOf(of[n % 5], w); total[n % 5] += w / 20; worst = maxOf(worst, w)
        }
        println("How far the worst square was off, in % of its width, and usually: " + listOf("lines", "tiles", "holes", "gems", "sudoku").mapIndexed { i, k -> "$k ${(of[i] * 100).toInt()} (${(total[i] * 100).toInt()})" }.joinToString(", "))
        assertTrue("$worst", worst < .12f)
    }

    /** Before the first move there is nothing on a board but its lines, and the words around it are the strongest thing near. */
    @Test fun findsEmptyBoardsBetweenWords() {
        val r = Random(11); var worst = 0f
        repeat(120) { n ->
            val k = listOf(3, 3, 4, 8, 9)[n % 5]; val cell = r.nextInt(380, 480) / k.toFloat(); val left = r.nextInt(20, (530 - cell * k).toInt()).toFloat(); val top = r.nextInt(170, 330).toFloat(); val gap = r.nextInt(8, 60)
            val im = page { g -> g.color = Color(0x222222); g.font = Font("SansSerif", Font.PLAIN, r.nextInt(18, 34)); g.drawString("Noughts and crosses", 26, (top - gap - 40).toInt()); g.drawString("You are X", 26, (top - gap).toInt()); g.drawString("New round", 200, (top + cell * k + gap + 24).toInt())
                g.color = Color(0x33475b); g.stroke = BasicStroke(r.nextInt(2, 7).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); val rim = n % 3 == 0
                for (i in (if (rim) 0 else 1)..(if (rim) k else k - 1)) { g.draw(java.awt.geom.Line2D.Float(left + i * cell, top, left + i * cell, top + k * cell)); g.draw(java.awt.geom.Line2D.Float(left, top + i * cell, left + k * cell, top + i * cell)) } }
            fun off() = (r.nextFloat() - .5f) * 2 * .012f
            val l = GridEye.settle(pixels(im), Lattice(left + off() * 540, top + off() * 1200, cell * (1 + off()), k, k, cell * (1 + off())))
            for (c in 0 until k) worst = maxOf(worst, abs(l.x(c) - (left + (c + .5f) * cell)) / cell, abs(l.y(c) - (top + (c + .5f) * cell)) / cell)
        }
        println("Empty boards: the worst square was off by ${(worst * 100).toInt()}% of its width"); assertTrue("$worst", worst < .12f)
    }

    /** Boards like those of minesweeper, chequered or with lines, counted from nothing but their outline. */
    @Test fun countsSquares() {
        val r = Random(8); var good = 0; val sizes = listOf(10 to 19, 9 to 9, 8 to 10, 12 to 20, 16 to 24, 7 to 9, 6 to 8, 9 to 16)
        repeat(48) { n ->
            val (cols, rows) = sizes[n % sizes.size]; val cell = (r.nextInt(400, 520) / cols.toFloat()).coerceAtMost(900f / rows); val left = r.nextInt(5, (535 - cell * cols).toInt().coerceAtLeast(6)).toFloat(); val top = 110f + r.nextInt(0, 60)
            val im = page { g -> for (y in 0 until rows) for (x in 0 until cols) { val open = r.nextInt(5) == 0
                g.color = Color(if (n % 2 == 0) (if ((x + y) % 2 == 0) (if (open) 0xe5c29f else 0xaad751) else (if (open) 0xd7b899 else 0xa2d149)) else if (open) 0xdddddd else 0xb5b5b5); val gap = if (n % 2 == 0) 0f else 1.2f
                g.fill(java.awt.geom.Rectangle2D.Float(left + x * cell + gap, top + y * cell + gap, cell - 2 * gap, cell - 2 * gap)); if (open) { g.color = Color(0x1976d2); g.font = Font("SansSerif", Font.BOLD, (cell * .7f).toInt()); g.drawString("${1 + r.nextInt(4)}", left + x * cell + cell * .3f, top + y * cell + cell * .78f) } } }
            fun off() = (r.nextFloat() - .5f) * .018f
            val w = cols * cell; val h = rows * cell; val l = GridEye.count(pixels(im), Lattice(left + off() * 540, top + off() * 1000, w * (1 + off()) / 5, 5, 5, h * (1 + off()) / 5))
            if (l != null && l.cols == cols && l.rows == rows) good++ else println("  $cols by $rows was counted as ${l?.cols} by ${l?.rows}")
        }
        assertTrue("$good of 48", good >= 46)
    }

    /** FreeAI's idea of where a big board ends is sometimes a row or two off. The rows themselves know better. */
    @Test fun addsAndDropsRowsAtTheEdges() {
        val r = Random(21); var good = 0; val wrong = ArrayList<String>()
        repeat(60) { n ->
            val (cols, rows) = listOf(10 to 19, 9 to 9, 12 to 20, 10 to 18, 8 to 10)[n % 5]; val cell = (r.nextInt(420, 500) / cols.toFloat()).coerceAtMost(860f / rows); val left = r.nextInt(8, (532 - cell * cols).toInt().coerceAtLeast(9)).toFloat(); val top = 150f + r.nextInt(0, 60)
            val im = page { g -> g.color = Color(0x568a35); g.fillRect(0, 100, 540, 1100); g.color = Color(0x4a752c); g.fillRect(0, 60, 540, 60); g.color = Color.WHITE; g.font = Font("SansSerif", Font.BOLD, 24); g.drawString("Medium    35    043", 30, 100)
                for (y in 0 until rows) for (x in 0 until cols) { val open = r.nextInt(4) == 0; g.color = Color(if ((x + y) % 2 == 0) (if (open) 0xe5c29f else 0xaad751) else (if (open) 0xd7b899 else 0xa2d149)); g.fill(java.awt.geom.Rectangle2D.Float(left + x * cell, top + y * cell, cell, cell)); if (open) { g.color = Color(0x1976d2); g.font = Font("SansSerif", Font.BOLD, (cell * .7f).toInt()); g.drawString("${r.nextInt(1, 5)}", left + x * cell + cell * .3f, top + y * cell + cell * .75f) } } }
            val up = r.nextInt(-1, 3); val down = r.nextInt(-1, 3) // rows left out at the top and at the bottom, less than none means some too many
            val box = Lattice(left, top + up * cell, cell * cols / 5, 5, 5, (rows - up - down) * cell / 5)
            val l = GridEye.count(pixels(im), box)
            if (l != null && l.cols == cols && l.rows == rows && abs(l.top - top) < cell * .15f) good++ else wrong += "$cols by $rows, $up and $down left out: $l"
        }
        assertTrue("$good of 60: ${wrong.take(4)}", good >= 57)
    }

    /** Digits are the hardest: 6, 8 and 9 differ in a few dots. Squares seldom start on a whole dot, so every size and shift is tried. */
    @Test fun tellsThingsOnABoardApart() {
        var alike = 9f; var apart = 0f; val r = Random(1)
        for (font in listOf(Font("SansSerif", Font.BOLD, 50), Font("SansSerif", Font.PLAIN, 46), Font("Serif", Font.PLAIN, 52), Font("Verdana", Font.BOLD, 40))) repeat(6) {
            val cell = 58 + r.nextFloat() * 58; val f = font.deriveFont(font.size2D * cell / 110); val x0 = 14 + r.nextFloat() * 6; val y0 = 100 + r.nextFloat() * 6
            val im = page { g -> g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE); g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
                for (i in 0 until 16) { val x = x0 + i % 4 * cell; val y = y0 + i / 4 * cell; g.color = Color(0xf5e6cc); g.fill(java.awt.geom.RoundRectangle2D.Float(x + 3, y + 3, cell - 6, cell - 6, 9f, 9f)); val v = if (i < 9) i + 1 else i - 8; g.color = Color(0x4b4038); g.font = f; val w = f.getStringBounds("$v", g.fontRenderContext).width.toFloat(); g.drawString("$v", x + (cell - w) / 2, y + cell * .66f) } }
            val t = GridEye.tiles(pixels(im), Lattice(x0, y0, cell, 4, 4))
            for (a in 0 until 16) for (b in 0 until a) { val d = t[a].unlike(t[b]); if (a % 9 == b % 9) apart = maxOf(apart, d) else alike = minOf(alike, d) }
        }
        println("Digits: the same one never differs by more than $apart, two others never by less than $alike")
        assertTrue("$apart and $alike", apart < 1f && alike > 1f)
    }

    /** Solid shapes have long edges, which fall on a different part of a dot in every square. */
    @Test fun tellsGemsApart() {
        val r = Random(6); var alike = 9f; var apart = 0f; val tints = listOf(0xef4444, 0x3b82f6, 0x22c55e, 0xf59e0b, 0xa855f7, 0x14b8a6, 0xec4899)
        repeat(12) { n ->
            val cell = 46 + r.nextFloat() * 40; val x0 = 10 + r.nextFloat() * 5; val y0 = 100 + r.nextFloat() * 5; val kinds = IntArray(30) { r.nextInt(7) }
            val im = page { g -> g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE); for (i in 0 until 30) { val x = x0 + i % 6 * cell; val y = y0 + i / 6 * cell; g.color = Color(if (n % 2 == 0) 0xe7e5e4 else 0x2b2140); g.fill(java.awt.geom.RoundRectangle2D.Float(x + 2, y + 2, cell - 4, cell - 4, 8f, 8f)); val v = kinds[i]; g.color = Color(tints[v]); val q = cell * .18f
                when (v % 3) { 0 -> g.fill(java.awt.geom.Ellipse2D.Float(x + q, y + q, cell - 2 * q, cell - 2 * q)); 1 -> g.fill(java.awt.geom.Path2D.Float().apply { moveTo(x + cell / 2, y + q); lineTo(x + cell - q, y + cell / 2); lineTo(x + cell / 2, y + cell - q); lineTo(x + q, y + cell / 2); closePath() }); else -> g.fill(java.awt.geom.RoundRectangle2D.Float(x + q, y + q, cell - 2 * q, cell - 2 * q, 9f, 9f)) } } }
            val t = GridEye.tiles(pixels(im), Lattice(x0 + r.nextFloat() - .5f, y0 + r.nextFloat() - .5f, cell, 6, 5))
            for (a in 0 until 30) for (b in 0 until a) { val d = t[a].unlike(t[b]); if (kinds[a] == kinds[b]) apart = maxOf(apart, d) else alike = minOf(alike, d) }
        }
        println("Gems: the same one never differs by more than $apart, two others never by less than $alike")
        assertTrue("$apart and $alike", apart < .8f && alike > 1.6f)
    }

    @Test fun neverLosesAtNoughts() {
        val r = Random(7); var won = 0
        repeat(200) { n -> val b = IntArray(9); var who = 1 + n % 2; while (!Noughts.over(b)) { val i = if (who == 1) Noughts.best(b)!! else b.indices.filter { b[it] == 0 }.random(r); b[i] = who; who = 3 - who }; assertTrue(!Noughts.won(b, 2)); if (Noughts.won(b, 1)) won++ }
        assertTrue("Won only $won of 200", won > 150)
        assertEquals("Takes the win", 2, Noughts.best(intArrayOf(1, 1, 0, 2, 2, 0, 0, 0, 0))); assertEquals("Stops theirs", 5, Noughts.best(intArrayOf(1, 0, 0, 2, 2, 0, 1, 0, 0)))
    }

    @Test fun playsFourInARow() {
        val f = Four(7, 6); val r = Random(3); var won = 0
        repeat(12) { n -> val b = IntArray(42); var who = 1 + n % 2; while (!f.won(b, 1) && !f.won(b, 2) && 0 in b) { val c = if (who == 1) f.best(b, 25)!! else (0..6).filter { f.drop(b, it) != null }.random(r); b[f.drop(b, c)!!] = who; who = 3 - who }; if (f.won(b, 1)) won++ }
        assertEquals("Against someone who guesses", 12, won)
        val b = IntArray(42); for (c in 1..3) b[35 + c] = 2; b[35] = 1; assertEquals("Stops three in a row", 4, f.best(b, 200))
    }

    @Test fun playsReversi() {
        val r = Random(5); var won = 0
        repeat(6) { n -> val b = IntArray(64); b[27] = 1; b[36] = 1; b[28] = 2; b[35] = 2; var who = 1 + n % 2; var passed = 0; while (passed < 2) { val i = if (who == 1) Reversi.best(b, 3) else (0..63).filter { Reversi.flips(b, it, 2).isNotEmpty() }.randomOrNull(r); if (i == null) passed++ else { passed = 0; val f = Reversi.flips(b, i, who); assertTrue(f.isNotEmpty()); b[i] = who; f.forEach { b[it] = who } }; who = 3 - who }; if (b.count { it == 1 } > b.count { it == 2 }) won++ }
        assertTrue("Won only $won of 6", won >= 5)
    }

    @Test fun reachesHighTilesIn2048() {
        val r = Random(11); val tops = ArrayList<Int>(); var moves = 0; val t0 = System.nanoTime()
        fun add(b: IntArray) { val e = b.indices.filter { b[it] == 0 }; if (e.isNotEmpty()) b[e.random(r)] = if (r.nextInt(10) == 0) 2 else 1 }
        repeat(3) { val b = IntArray(16); add(b); add(b); var n = 0; while (n++ < 1400) { val to = Merge.best(b) ?: break; Merge.slide(b, to).copyInto(b); add(b); moves++ }; tops += 1 shl b.max() }
        println("2048: highest tiles $tops in $moves moves, ${(System.nanoTime() - t0) / 1000 / moves} µs each")
        assertTrue("$tops", tops.all { it >= 1024 })
        assertArrayEquals(intArrayOf(2, 3, 0, 0), Merge.slide(intArrayOf(1, 1, 3, 0) + IntArray(12), Merge.To.LEFT).copyOf(4)); assertArrayEquals(intArrayOf(0, 0, 2, 2), Merge.slide(intArrayOf(1, 1, 1, 1) + IntArray(12), Merge.To.RIGHT).copyOf(4))
    }

    @Test fun findsTheBestSwap() {
        val b = intArrayOf(0, 1, 2, 0, 1, 0, 0, 1, 2, 1, 1, 2, 3, 3, 2, 3)
        val s = Triples.best(b, 4, 4)!!; val t = b[s.from]; b[s.from] = b[s.to]; b[s.to] = t
        assertTrue((0..3).any { r -> (0..1).any { c -> b[r * 4 + c] == b[r * 4 + c + 1] && b[r * 4 + c] == b[r * 4 + c + 2] } } || (0..3).any { c -> (0..1).any { r -> b[r * 4 + c] == b[r * 4 + 4 + c] && b[r * 4 + c] == b[r * 4 + 8 + c] } })
        assertNull(Triples.best(intArrayOf(0, 1, 2, 3), 2, 2))
    }

    @Test fun opensOnlySafeSquares() {
        // 1 1 1 along the top with the mine under the middle: both ends below are safe.
        val c = Mines.CLOSED; assertNull("The only closed square is a mine", Mines.best(intArrayOf(0, 1, c, 0, 1, 1, 0, 0, 0), 3, 3))
        val got = Mines.best(intArrayOf(0, 0, 0, 1, 1, 1, c, c, c), 3, 3)!!; assertTrue(got.second); assertTrue(got.first == 6 || got.first == 8)
        val r = Random(2); var won = 0
        repeat(40) {
            val n = 9; val mines = (0 until 81).filter { it != 40 && abs(it % 9 - 4) + abs(it / 9 - 4) > 2 }.shuffled(r).take(10).toSet(); val b = IntArray(81) { c }
            fun near(i: Int) = (-1..1).flatMap { y -> (-1..1).map { x -> x to y } }.mapNotNull { (x, y) -> val a = i % n + x; val o = i / n + y; if (a in 0 until n && o in 0 until n && (x != 0 || y != 0)) o * n + a else null }
            fun open(i: Int) { if (b[i] != c) return; b[i] = near(i).count { it in mines }; if (b[i] == 0) near(i).forEach(::open) }
            var dead = false; while (!dead && b.count { it == c } > 10) { val (i, certain) = Mines.best(b, 9, 9)!!; if (i in mines) { assertTrue("Said a mine was safe", !certain); dead = true } else open(i) }
            if (!dead) won++
        }
        println("Minesweeper: cleared $won of 40 easy boards"); assertTrue("$won", won >= 26)
    }

    @Test fun solvesSudoku() {
        val s = "530070000600195000098000060800060003400803001700020006060000280000419005000080079"
        assertEquals("534678912672195348198342567859761423426853791713924856961537284287419635345286179", Sudoku.solve(IntArray(81) { s[it] - '0' })!!.joinToString(""))
        assertNull(Sudoku.solve(IntArray(81) { if (it < 2) 5 else 0 }))
    }

    @Test fun knowsGamesByName() {
        for ((n, g) in mapOf("Noughts and crosses" to Pastime.NOUGHTS, "tic-tac-toe" to Pastime.NOUGHTS, "2048" to Pastime.MERGE, "Connect Four" to Pastime.FOUR, "Othello" to Pastime.REVERSI, "Candy Crush Saga" to Pastime.TRIPLES, "Minesweeper" to Pastime.MINES, "Sudoku.com" to Pastime.SUDOKU, "chess" to Pastime.CHESS)) assertEquals(n, g, Pastime.of(n))
        assertNull(Pastime.of("Ludo King")); assertNull(Pastime.of("Subway Surfers"))
    }
}
