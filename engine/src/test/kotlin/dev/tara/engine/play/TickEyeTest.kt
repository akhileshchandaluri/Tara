package dev.tara.engine.play

import dev.tara.engine.Box
import dev.tara.engine.Node
import dev.tara.engine.Role
import dev.tara.engine.Scene
import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage

class TickEyeTest {
    @Test fun tellsAFilledCircleFromARing() {
        for (dark in listOf(true, false)) for (round in listOf(true, false)) {
            val im = BufferedImage(1080, 800, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = if (dark) Color(30, 30, 30) else Color.WHITE; g.fillRect(0, 0, 1080, 800)
            for (i in 0..3) { val y = 100 + i * 180; val on = i % 2 == 0; val x = 975
                g.color = if (on) Color(30, 215, 96) else Color(150, 150, 150); g.stroke = BasicStroke(5f)
                if (round) { if (on) g.fillOval(x, y, 62, 62) else g.drawOval(x, y, 62, 62) } else if (on) g.fillRoundRect(x, y, 62, 62, 12, 12) else g.drawRoundRect(x, y, 62, 62, 12, 12)
                if (on) { g.color = Color.WHITE; g.drawLine(x + 16, y + 32, x + 27, y + 44); g.drawLine(x + 27, y + 44, x + 46, y + 20) } else if (round) { g.drawLine(x + 31, y + 16, x + 31, y + 46); g.drawLine(x + 16, y + 31, x + 46, y + 31) } }
            val nodes = ArrayList<Node>(); for (i in 0..3) { val y = 64 + i * 180; nodes += Node(nodes.size, -1, Role.ITEM, "Playlist $i", box = Box(0, y, 1080, y + 135), clickable = true); nodes += Node(nodes.size, nodes.size - 1, Role.OTHER, box = Box(945, y, 1080, y + 135)) }
            nodes += Node(nodes.size, -1, Role.BUTTON, "Done", box = Box(400, 760, 600, 800), clickable = true)
            val rows = TickEye.rows(Scene("a", nodes, 1080, 800 * 3)); assertEquals(setOf(0, 2, 4, 6), rows.keys)
            assertEquals("dark $dark round $round", mapOf(0 to true, 2 to false, 4 to true, 6 to false), TickEye.read(Paint.pixels(im), rows).toSortedMap().toMap())
        }
        assertEquals(emptyMap<Int, Box>(), TickEye.rows(Scene("a", listOf(Node(0, -1, Role.ITEM, "Rahul", box = Box(0, 0, 1080, 135), clickable = true)))))
    }
}

/** Looks at real pictures: file, then left top right bottom for every spot. */
object PeekTick { @JvmStatic fun main(a: Array<String>) { val n = a.drop(1).map(String::toInt); println(n.chunked(4).map { TickEye.filled(Paint.load(a[0]), Box(it[0], it[1], it[2], it[3])) }) } }
