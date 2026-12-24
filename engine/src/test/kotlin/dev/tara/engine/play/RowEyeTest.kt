package dev.tara.engine.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage

class RowEyeTest {
    private fun row(from: Int, to: Int, chosen: Int, dark: Boolean, round: Int = 42): Pair<Pixels, List<Int>> {
        val im = BufferedImage(1080, 400, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = if (dark) Color(20, 20, 24) else Color.WHITE; g.fillRect(0, 0, 1080, 400); g.font = Font("SansSerif", Font.PLAIN, 46)
        val n = to - from + 1; val at = (0 until n).map { 60 + 960 * (2 * it + 1) / (2 * n) }
        for (i in 0 until n) {
            if (from + i == chosen) { g.color = Color(235, 78, 98); g.fillOval(at[i] - round, 200 - round, round * 2, round * 2) }
            g.color = if (from + i == chosen) Color.WHITE else if (dark) Color(220, 220, 225) else Color(30, 30, 34)
            val s = (from + i).toString(); g.drawString(s, at[i] - g.fontMetrics.stringWidth(s) / 2, 216)
        }
        return Paint.pixels(im) to at
    }

    @Test fun countsTheNumbersAlongASlider() {
        for ((from, to, chosen) in listOf(Triple(1, 10, 2), Triple(1, 6, 6), Triple(0, 9, 0), Triple(1, 4, 1))) for (dark in listOf(false, true)) {
            val (p, at) = row(from, to, chosen, dark); val got = RowEye.marks(p, 40, 120, 1040, 280)
            assertEquals("$from to $to", at.size, got.size); assertTrue(got.zip(at).all { (a, b) -> kotlin.math.abs(a - b) < 12 })
        }
    }

    /** Tara's star lies over two of them. A wrong count would book the wrong number of seats. */
    @Test fun countsWhatIsCovered() {
        for (from in listOf(60, 330, 800)) for (dark in listOf(false, true)) {
            val (p, at) = row(1, 10, 2, dark); for (y in 130 until 270) for (x in from until from + 170) p.at[y * p.w + x] = if ((x + y) % 7 < 5) 0xFFB020 else 0xF07C12
            val got = RowEye.marks(p, 40, 120, 1040, 280); assertEquals("covered from $from: $got", 10, got.size); assertTrue("$got", got.zip(at).all { (a, b) -> kotlin.math.abs(a - b) < 20 })
        }
        // The round behind the chosen one may be as wide as its place.
        for (chosen in listOf(1, 2, 6, 10)) { val (q, on) = row(1, 10, chosen, true, 48); assertEquals("chosen $chosen", 10, RowEye.marks(q, 40, 120, 1040, 280).size); assertTrue(RowEye.marks(q, 40, 120, 1040, 280).zip(on).all { (a, b) -> kotlin.math.abs(a - b) < 14 }) }
        // Only a part of the row was drawn yet.
        val (p, at) = row(1, 10, 2, true); for (y in 0 until 400) for (x in 40 until 235) p.at[y * p.w + x] = p.at[0]
        assertTrue(RowEye.marks(p, 40, 120, 1040, 280).let { it.size == 10 && it.zip(at).all { (a, b) -> kotlin.math.abs(a - b) < 20 } })
    }

    @Test fun aPlainSliderHasNone() {
        val im = BufferedImage(1080, 400, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics(); g.color = Color.WHITE; g.fillRect(0, 0, 1080, 400)
        g.color = Color(180, 180, 185); g.fillRect(60, 196, 960, 8); g.color = Color(90, 60, 200); g.fillOval(400, 170, 60, 60)
        assertEquals(emptyList<Int>(), RowEye.marks(Paint.pixels(im), 40, 120, 1040, 280))
        assertTrue(RowEye.counts("How many seats? seat_quantity_selector_seeker")); assertTrue(!RowEye.counts("Media volume"))
    }
}

/** Looks at a real picture: file left top right bottom. */
object PeekRow { @JvmStatic fun main(a: Array<String>) { val n = a.drop(1).map(String::toInt); println(RowEye.marks(Paint.load(a[0]), n[0], n[1], n[2], n[3])) } }
