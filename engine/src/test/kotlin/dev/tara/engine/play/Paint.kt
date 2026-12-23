package dev.tara.engine.play

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.font.TextLayout
import java.awt.geom.AffineTransform
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Draws the kind of screens chess apps show, in many looks, so the eye can be tested without any of them. */
object Paint {
    class Theme(val light: Int, val dark: Int, val white: Int = 0xffffff, val black: Int = 0x1a1a1a, val lineWhite: Int = 0x101010, val lineBlack: Int = 0xe8e8e8)
    val themes = mapOf(
        "brown" to Theme(0xf0d9b5, 0xb58863), "green" to Theme(0xeeeed2, 0x769656), "blue" to Theme(0xdee3e6, 0x8ca2ad), "grey" to Theme(0xd8d8d8, 0xa9a9a9), "night" to Theme(0x5a6472, 0x39424e, 0xf2f2f2, 0x0a0a0a, 0x222222, 0x9aa4b0),
        "pale" to Theme(0xf7f3ea, 0xdcd3c0), "candy" to Theme(0xffe3ee, 0xf49ac1, 0xfffdf5, 0x5b2a86, 0x7a3f63, 0xffffff), "walnut" to Theme(0xc89b6c, 0x6e4a2f, 0xf5e6c8, 0x2b1a10, 0x3a2515, 0xc9a27a),
    )
    private const val GLYPHS = "\u265f\u265e\u265d\u265c\u265b\u265a"
    /**
     * The typeface for the looks whose pieces come from a font. It comes with Windows; elsewhere those looks are left out.
     * -Pfont=some.ttf tries another one. Still to be solved: with DejaVu Sans "tablet" and "walnut font" are misread, and
     * so are drawn white pieces on an almost white board.
     */
    val symbols: Font? = System.getProperty("tara.font")?.let { Font.createFont(Font.TRUETYPE_FONT, java.io.File(it)).deriveFont(100f) }
        ?: Font("Segoe UI Symbol", Font.PLAIN, 100).takeIf { it.getFamily(java.util.Locale.ROOT) != Font.DIALOG }

    /** A set of pieces made of simple shapes, as many apps draw them. */
    private fun drawn(kind: Int): Area {
        fun oval(x: Double, y: Double, w: Double, h: Double) = Area(Ellipse2D.Double(x, y, w, h))
        fun box(x: Double, y: Double, w: Double, h: Double) = Area(Rectangle2D.Double(x, y, w, h))
        fun poly(vararg p: Double) = Area(Path2D.Double().apply { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]); closePath() })
        val base = box(.24, .8, .52, .1)
        return when (kind) {
            1 -> oval(.38, .26, .24, .24).apply { add(poly(.42, .45, .58, .45, .66, .82, .34, .82)); add(box(.3, .8, .4, .1)) }
            2 -> poly(.3, .82, .36, .55, .2, .52, .24, .38, .44, .16, .5, .1, .54, .18, .7, .3, .74, .82).apply { add(base) }
            3 -> oval(.36, .2, .28, .42).apply { add(oval(.45, .1, .1, .1)); add(poly(.42, .55, .58, .55, .66, .82, .34, .82)); add(base) }
            4 -> box(.32, .3, .36, .52).apply { add(box(.26, .16, .1, .16)); add(box(.45, .16, .1, .16)); add(box(.64, .16, .1, .16)); add(box(.26, .26, .48, .08)); add(base) }
            5 -> poly(.18, .2, .32, .5, .34, .14, .44, .46, .5, .1, .56, .46, .66, .14, .68, .5, .82, .2, .7, .82, .3, .82).apply { add(base) }
            else -> poly(.24, .36, .5, .44, .76, .36, .68, .82, .32, .82).apply { add(box(.46, .08, .08, .36)); add(box(.38, .15, .24, .08)); add(oval(.2, .3, .3, .28)); add(oval(.5, .3, .3, .28)); add(base) }
        }
    }

    class Look(val w: Int = 1080, val h: Int = 2400, val left: Int = 0, val top: Int = 640, val size: Int = 1080, val theme: Theme = themes.getValue("brown"), val font: Boolean = true, val scale: Double = .88, val labels: Boolean = false,
        val whiteBelow: Boolean = true, val lit: List<Int> = emptyList(), val dots: List<Int> = emptyList(), val noise: Int = 0, val shadow: Boolean = false, val page: Int = 0x20242b, /** A piece on its way: letter, column and row, with fractions. */ val sliding: Triple<Char, Double, Double>? = null, /** A square with the red glow of a check. */ val glow: Int = -1)

    fun board(fen: String, k: Look): BufferedImage {
        val im = BufferedImage(k.w, k.h, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.color = Color(k.page); g.fillRect(0, 0, k.w, k.h)
        // What usually sits around a board: a title, two names, a row of buttons.
        g.color = Color(0x3a4150); g.fillRoundRect(40, k.top - 170, k.w - 80, 120, 40, 40); g.fillRoundRect(40, k.top + k.size + 40, k.w - 80, 120, 40, 40)
        g.color = Color(0xe6e6e6); g.font = Font("SansSerif", Font.PLAIN, 44); g.drawString("Computer, level 3", 180, k.top - 95); g.drawString("You", 180, k.top + k.size + 115)
        for (i in 0..3) { g.color = Color(if (i == 1) 0x4a90d9 else 0x2f3540); g.fillRoundRect(40 + i * (k.w - 80) / 4, k.h - 260, (k.w - 80) / 4 - 20, 130, 30, 30) }
        val s = k.size / 8.0; val rows = fen.substringBefore(' ').split('/').map { r -> buildString { for (c in r) if (c.isDigit()) repeat(c - '0') { append('.') } else append(c) } }
        for (r in 0..7) for (c in 0..7) {
            val x = k.left + c * s; val y = k.top + r * s; val sq = if (k.whiteBelow) (7 - r) * 8 + c else r * 8 + 7 - c
            g.color = Color(if ((r + c) % 2 == 0) k.theme.light else k.theme.dark); g.fill(Rectangle2D.Double(x, y, s, s))
            if (sq in k.lit) { g.color = Color(255, 235, 60, 110); g.fill(Rectangle2D.Double(x, y, s, s)) }
            if (sq == k.glow) { g.paint = java.awt.RadialGradientPaint((x + s / 2).toFloat(), (y + s / 2).toFloat(), (s * .7).toFloat(), floatArrayOf(0f, .25f, .89f), arrayOf(Color(255, 0, 0, 255), Color(231, 0, 0, 255), Color(169, 0, 0, 0))); g.fill(Rectangle2D.Double(x, y, s, s)) }
            if (sq in k.dots) { g.color = Color(20, 60, 20, 110); g.fill(Ellipse2D.Double(x + s * .34, y + s * .34, s * .32, s * .32)) }
            if (k.labels) { g.font = Font("SansSerif", Font.BOLD, (s * .2).toInt()); g.color = Color(if ((r + c) % 2 == 0) k.theme.dark else k.theme.light); if (c == 0) g.drawString("${if (k.whiteBelow) 8 - r else r + 1}", (x + s * .04).toFloat(), (y + s * .2).toFloat()); if (r == 7) g.drawString("${'a' + if (k.whiteBelow) c else 7 - c}", (x + s * .84).toFloat(), (y + s * .95).toFloat()) }
        }
        if (k.noise > 0) { val rnd = java.util.Random(3); for (y in k.top until minOf(k.h, k.top + k.size)) { val line = rnd.nextInt(k.noise * 2 + 1) - k.noise; for (x in k.left until minOf(k.w, k.left + k.size)) { val v = Color(im.getRGB(x, y)); val n = line + rnd.nextInt(k.noise + 1) - k.noise / 2; val f = { c: Int -> (c + n).coerceIn(0, 255) }; im.setRGB(x, y, Color(f(v.red), f(v.green), f(v.blue)).rgb) } } }
        for (at in 0..64) {
            if (at == 64 && k.sliding == null) continue
            val r = if (at == 64) k.sliding!!.third else (at / 8).toDouble(); val c = if (at == 64) k.sliding!!.second else (at % 8).toDouble()
            val ch = if (at == 64) k.sliding!!.first else rows[if (k.whiteBelow) at / 8 else 7 - at / 8][if (k.whiteBelow) at % 8 else 7 - at % 8]; if (ch == '.') continue
            val kind = "PNBRQK".indexOf(ch.uppercaseChar()) + 1; val white = ch.isUpperCase()
            val shape: Area = if (k.font && symbols != null) Area(TextLayout(GLYPHS[kind - 1].toString(), symbols, g.fontRenderContext).getOutline(null)).let { a -> val b = a.bounds2D; val f = s * k.scale / 100 / .92; Area(AffineTransform().apply { translate(k.left + (c + .5) * s, k.top + (r + .5) * s); scale(f, f); translate(-b.centerX, -(if (kind == 1) b.centerY - 4 else b.centerY)) }.createTransformedShape(a)) }
            else Area(AffineTransform().apply { translate(k.left + (c + (1 - k.scale) / 2) * s, k.top + (r + (1 - k.scale) / 2) * s); scale(s * k.scale, s * k.scale) }.createTransformedShape(drawn(kind)))
            if (k.shadow) { g.color = Color(0, 0, 0, 70); g.fill(AffineTransform.getTranslateInstance(s * .02, s * .04).createTransformedShape(shape)) }
            g.color = Color(if (white) k.theme.white else k.theme.black); g.fill(shape)
            g.color = Color(if (white) k.theme.lineWhite else k.theme.lineBlack); g.stroke = BasicStroke((s * .018).toFloat()); g.draw(shape)
        }
        g.dispose(); return im
    }

    fun pixels(im: BufferedImage) = Pixels(im.width, im.height, im.getRGB(0, 0, im.width, im.height, null, 0, im.width).also { a -> for (i in a.indices) a[i] = a[i] and 0xffffff })
    fun save(im: BufferedImage, name: String) { ImageIO.write(im, "png", File(name)) }
    fun load(name: String) = pixels(ImageIO.read(File(name)).let { i -> if (i.type == BufferedImage.TYPE_INT_RGB) i else BufferedImage(i.width, i.height, BufferedImage.TYPE_INT_RGB).also { o -> o.createGraphics().drawImage(i, 0, 0, null) } })
}
