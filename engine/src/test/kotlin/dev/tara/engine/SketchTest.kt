package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class SketchTest {
    private fun svg(s: String, box: String = "0 0 1000 1000") = Sketch.read("<svg viewBox=\"$box\">$s</svg>")
    private fun box(s: Stroke) = s.at.toList().chunked(2).let { p -> listOf(p.minOf { it[0] }, p.minOf { it[1] }, p.maxOf { it[0] }, p.maxOf { it[1] }).map { Math.round(it) } }

    @Test fun readsEveryShape() {
        assertEquals(listOf(400, 400, 600, 600), box(svg("""<circle cx="500" cy="500" r="100" fill="red"/>""")[0]))
        assertEquals(listOf(300, 450, 700, 550), box(svg("""<ellipse cx='500' cy='500' rx='200' ry='50' fill='#0f0'/>""")[0]))
        assertEquals(listOf(10, 20, 110, 70), box(svg("""<rect x="10" y="20" width="100" height="50"/>""")[0]))
        assertEquals(listOf(10, 20, 110, 70), box(svg("""<rect x="10" y="20" width="100" height="50" rx="12"/>""")[0]))
        assertEquals(listOf(0, 0, 100, 100), box(svg("""<polygon points="0,0 100,0 100,100" fill="blue"/>""")[0]))
        assertNull(svg("""<line x1="0" y1="0" x2="100" y2="50" stroke="black" stroke-width="4"/>""")[0].fill)
        val s = svg("""<path d="M100 100 h100 v100 H100 Z M130,130 l40,0 0,40 -40,0z" fill="navy" stroke="#fff" stroke-width="3"/>"""); assertEquals(2, s.size); assertTrue(s[1].joined && s[0].closed); assertEquals(0xff000080.toInt(), s[0].fill); assertEquals(0xffffffff.toInt(), s[0].ink); assertEquals(listOf(100, 100, 200, 200), box(s[0]))
    }

    @Test fun bendsTheWayItShould() {
        // Half a circle drawn as an arc, as four curves, and with its flags run together.
        for (d in listOf("M400 500 A100 100 0 0 1 600 500", "M400 500a100 100 0 01200 0")) { val p = svg("""<path d="$d" fill="none" stroke="black"/>""")[0].at; assertTrue(d, (0 until p.size step 2).all { abs(hypot(p[it] - 500, p[it + 1] - 500) - 100) < .6 && p[it + 1] < 500.5 }) }
        val c = svg("""<path d="M100,500 C100,300 300,300 300,500 S500,700 500,500" fill="none" stroke="black"/>""")[0]; assertEquals(500, Math.round(c.at[c.at.size - 2])); assertTrue(box(c)[3] in 640..660 && box(c)[1] in 340..360)
        assertEquals(listOf(100, 200, 500, 300), box(svg("""<path d="M100 200 Q200 400 300 200 T500 200" fill="none" stroke="red"/>""")[0]).let { listOf(it[0], 200, it[2], it[3]) })
    }

    @Test fun placesGroupsAndOtherPages() {
        assertEquals(listOf(200, 300, 220, 320), box(svg("""<g transform="translate(200 300) scale(2)" fill="green"><rect width="10" height="10"/></g>""")[0]))
        assertEquals("A wide page sits in the middle", listOf(0, 250, 1000, 750), box(svg("""<rect width="200" height="100"/>""", "0 0 200 100")[0]))
        assertEquals(listOf(0, 0, 100, 10), box(svg("""<rect x="0" y="0" width="10" height="100" transform="rotate(90 50 50)"/>""")[0]).let { listOf(it[0], it[1], it[2], it[3]) })
    }

    @Test fun readsWhatModelsReallyWrite() {
        val half = "Here you go!\n```svg\n<svg viewBox=\"0 0 1000 1000\"><rect width=\"1000\" height=\"1000\" fill=\"skyblue\"/><circle cx=\"5\" cy=\"5\" r=\"5\" style=\"fill:#fff;stroke:none\"/><path d=\"M1 1 L"
        assertEquals("Only finished shapes", 2, Sketch.read(half).size); assertEquals(0xffffffff.toInt(), Sketch.read(half)[1].fill)
        assertEquals(0xffff8800.toInt(), svg("""<defs><linearGradient id="Sun"><stop offset="0" stop-color="#f80"/><stop offset="1" stop-color="red"/></linearGradient></defs><circle cx="1" cy="1" r="1" fill="url(#Sun)"/>""")[0].fill)
        assertEquals(0x7e, svg("""<circle cx="9" cy="9" r="9" fill="black" opacity="0.5"/>""")[0].fill!! ushr 24 and 0xfe)
        assertTrue(svg("""<circle cx="9" cy="9" r="9" fill="none"/>""").isEmpty()); assertTrue(Sketch.read("I can't draw that.").isEmpty()); assertTrue(svg("""<path d="M nonsense" fill="red"/>""").isEmpty())
    }

    @Test fun turnsPicturesIntoLinesForAFinger() {
        val l = Sketch.lines(svg("""<rect width="1000" height="1000" fill="white"/><circle cx="500" cy="500" r="300" fill="none" stroke="black"/><path d="M1 1l2 0" stroke="black"/>"""))
        assertEquals("The page and a speck are left out", 1, l.size); assertTrue(l[0].size in 20..140)
    }
}
