package dev.tara.engine.play

/** Lines a board up in a picture file, to see where the squares end up. usage: picture.png scale cols rows left top right bottom, edges in thousandths */
object PeekGrid {
    @JvmStatic fun main(a: Array<String>) {
        val im = javax.imageio.ImageIO.read(java.io.File(a[0])); val by = a[1].toInt()
        val w = im.width / by; val h = im.height / by
        val small = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB); val g = small.createGraphics(); g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(im, 0, 0, w, h, null); g.dispose()
        val p = Pixels(w, h, IntArray(w * h) { small.getRGB(it % w, it / w) and 0xffffff })
        val (cols, rows) = a[2].toInt() to a[3].toInt(); val e = (4..7).map { a[it].toFloat() / 1000 }
        val rough = Lattice(e[0] * w, e[1] * h, (e[2] - e[0]) * w / cols, cols, rows, (e[3] - e[1]) * h / rows)
        println("rough $rough"); val l = GridEye.settle(p, rough); println("settled $l"); println("in the picture: ${l.left * by}, ${l.top * by}, squares ${l.cell * by} by ${l.tall * by}")
        println(GridEye.tiles(p, l).joinToString(" ") { if (it.blank) "." else "X" })
    }
}
