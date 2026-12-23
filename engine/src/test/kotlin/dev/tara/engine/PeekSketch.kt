package dev.tara.engine

import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Puts drawings side by side in one picture, to look at them. PeekSketch out.png a.svg b.svg ... */
object PeekSketch {
    @JvmStatic fun main(a: Array<String>) {
        val size = 460; val im = BufferedImage(size * (a.size - 1), size, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color.WHITE; g.fillRect(0, 0, im.width, im.height)
        a.drop(1).forEachIndexed { n, f ->
            val s = Sketch.read(File(f).readText()); println("$f: ${s.size} strokes"); g.setClip(n * size, 0, size - 4, size); val k = size / 1000f; var i = 0
            while (i < s.size) { val p = Path2D.Float(Path2D.WIND_EVEN_ODD); val first = s[i]; do { val q = s[i].at; p.moveTo(n * size + q[0] * k, q[1] * k); for (j in 2 until q.size step 2) p.lineTo(n * size + q[j] * k, q[j + 1] * k); i++ } while (i < s.size && s[i].joined); first.fill?.let { g.color = Color(it, true); g.fill(p) }; first.ink?.let { g.color = Color(it, true); g.stroke = BasicStroke(first.wide * k, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(p) } }
        }
        ImageIO.write(im, "png", File(a[0]))
    }
}
