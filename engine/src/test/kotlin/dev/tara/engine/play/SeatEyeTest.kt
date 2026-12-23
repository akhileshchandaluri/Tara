package dev.tara.engine.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.random.Random

class SeatEyeTest {
    private class Map(val picture: Pixels, val seats: List<Triple<Int, Int, Boolean>>)

    /** A cinema the way ticket apps draw it: rows with letters, an aisle, green rims, grey ones that are sold, and words around it. */
    private fun cinema(size: Int, dark: Boolean, seed: Int, chosen: Int = -1): Map {
        val im = BufferedImage(1080, 1500, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics(); val r = Random(seed); val out = ArrayList<Triple<Int, Int, Boolean>>()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = if (dark) Color(18, 18, 22) else Color.WHITE; g.fillRect(0, 0, 1080, 1500)
        val ink = if (dark) Color(200, 200, 205) else Color(90, 90, 95); val step = (size * 1.35).toInt(); val cols = (900 / step) - 1; var y = 170
        g.font = Font("SansSerif", Font.PLAIN, 30); g.color = ink; g.drawString("Rs 300 GRAND", 420, 90)
        for (row in 0 until 13) {
            g.font = Font("SansSerif", Font.PLAIN, size * 4 / 9); g.color = ink; g.drawString(('A' + row).toString(), 40, y + size * 2 / 3); var x = 110
            for (c in 0 until cols) {
                if (c == cols / 2) x += step / 2
                val free = r.nextInt(3) > 0; val mine = out.size == chosen
                if (mine) { g.color = Color(40, 170, 90); g.fillRoundRect(x, y, size, size, size / 5, size / 5) }
                else if (free) { g.color = Color(60, 175, 95); g.stroke = BasicStroke(maxOf(2f, size / 18f)); g.drawRoundRect(x, y, size - 1, size - 1, size / 5, size / 5) }
                else { g.color = if (dark) Color(58, 58, 62) else Color(224, 224, 226); g.fillRoundRect(x, y, size, size, size / 5, size / 5) }
                g.color = if (mine) Color.WHITE else if (free) Color(60, 175, 95) else if (dark) Color(110, 110, 114) else Color.WHITE; g.font = Font("SansSerif", Font.PLAIN, size * 4 / 10); g.drawString("${c + 1}", x + size / 5, y + size * 2 / 3)
                out += Triple(x + size / 2, y + size / 2, free && !mine); x += step
            }
            y += step
        }
        g.color = ink; g.drawString("All eyes this way please", 400, minOf(1460, y + 90))
        return Map(Pixels(1080, 1500, IntArray(1080 * 1500) { im.getRGB(it % 1080, it / 1080) and 0xffffff }), out)
    }

    @Test fun findsEverySeatAndWhichAreFree() {
        for (size in listOf(34, 48, 70)) for (dark in listOf(false, true)) {
            val m = cinema(size, dark, size); val found = SeatEye.look(m.picture)
            assertEquals("size $size dark $dark", m.seats.size, found.size)
            for ((x, y, free) in m.seats) { val s = found.minBy { (it.x - x) * (it.x - x) + (it.y - y) * (it.y - y) }; assertTrue(kotlin.math.abs(s.x - x) < size / 4 && kotlin.math.abs(s.y - y) < size / 4); assertEquals("seat at $x $y, size $size dark $dark", free, s.free) }
        }
    }

    @Test fun choosesWhereSomeoneWantsToSit() {
        val m = cinema(48, false, 7); val all = SeatEye.look(m.picture); val left = all.minOf { it.x }; val right = all.maxOf { it.x }; val mid = (left + right) / 2; val bottom = all.maxOf { it.y }; val top = all.minOf { it.y }
        val one = SeatEye.pick(all, 1, "one seat somewhere in the middle").single(); assertTrue(one.free); assertTrue(kotlin.math.abs(one.x - mid) < 150 && kotlin.math.abs(one.y - (top + bottom) / 2) < 130)
        val pair = SeatEye.pick(all, 2, "two in the back"); assertEquals(2, pair.size); assertTrue(pair.all { it.free && it.row <= 2 }); assertEquals(pair[0].row, pair[1].row); assertTrue(pair[1].x - pair[0].x < 48 * 1.9)
        assertTrue(SeatEye.pick(all, 1, "front row").single().row >= 10); assertTrue(SeatEye.pick(all, 1, "left corner at the back").single().x < mid); assertTrue(SeatEye.pick(all, 40, "").isEmpty())
    }

    @Test fun seesWhatWasChosen() { val m = cinema(48, false, 3, chosen = 40); val s = SeatEye.look(m.picture).single { it.mine }; assertEquals(m.seats[40].first.toFloat(), s.x.toFloat(), 8f) }

    @Test fun isNotFooledByOrdinaryPages() {
        val im = BufferedImage(1080, 1500, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics(); g.color = Color.WHITE; g.fillRect(0, 0, 1080, 1500); g.color = Color.BLACK; g.font = Font("SansSerif", Font.PLAIN, 36)
        for (i in 0 until 20) g.drawString("An ordinary line of words number $i on a page", 60, 100 + i * 64)
        assertTrue(SeatEye.look(Pixels(1080, 1500, IntArray(1080 * 1500) { im.getRGB(it % 1080, it / 1080) and 0xffffff })).none { it.free })
    }
}
