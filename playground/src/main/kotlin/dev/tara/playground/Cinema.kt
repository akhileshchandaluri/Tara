package dev.tara.playground

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.LinearLayout
import android.widget.SeekBar

private val DARK = Skin(0xFF15131F.toInt(), 0xFFF4F1FA.toInt(), 0xFFA9A3C0.toInt(), 0xFF262238.toInt(), 0xFFE8455C.toInt())

/** A picture for each made-up film: two dunes, a lighthouse, rain, or a kite. Android has no words for it, as in real apps. */
private class Poster(val film: String, val w: Int, val h: Int) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun getIntrinsicWidth() = if (w > 0) w else -1
    override fun getIntrinsicHeight() = if (h > 0) h else -1
    override fun draw(c: Canvas) {
        val b = RectF(bounds); val x = b.width(); val y = b.height(); val s = minOf(x, y)
        val (top, low) = when (film.first()) { 'D' -> 0xFFFFB45C to 0xFFC8452F; 'T' -> 0xFF274B7A to 0xFFE59A6B; 'M' -> 0xFF1F6F78 to 0xFF14323F; else -> 0xFF5AB0E8 to 0xFFFFD9B0 }
        c.save(); c.clipPath(Path().apply { addRoundRect(b, s * .12f, s * .12f, Path.Direction.CW) }); c.translate(b.left, b.top)
        p.shader = LinearGradient(0f, 0f, 0f, y, top.toInt(), low.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, x, y, p); p.shader = null; p.style = Paint.Style.FILL
        when (film.first()) {
            'D' -> { p.color = 0xFFFFE9C2.toInt(); c.drawCircle(x * .68f, y * .30f, s * .13f, p)
                p.color = 0xFF9A3324.toInt(); c.drawPath(Path().apply { moveTo(0f, y * .72f); cubicTo(x * .3f, y * .48f, x * .5f, y * .62f, x, y * .84f); lineTo(x, y); lineTo(0f, y); close() }, p)
                p.color = 0xFF5E1D1A.toInt(); c.drawPath(Path().apply { moveTo(0f, y * .95f); cubicTo(x * .35f, y * .88f, x * .6f, y * .60f, x, y * .66f); lineTo(x, y); lineTo(0f, y); close() }, p) }
            'T' -> { p.color = 0x66FFF3C4; c.drawPath(Path().apply { moveTo(x * .5f, y * .32f); lineTo(0f, y * .16f); lineTo(0f, y * .46f); close() }, p); p.color = 0xFFF7F1E6.toInt()
                c.drawPath(Path().apply { moveTo(x * .5f - s * .07f, y * .36f); lineTo(x * .5f + s * .07f, y * .36f); lineTo(x * .5f + s * .12f, y * .9f); lineTo(x * .5f - s * .12f, y * .9f); close() }, p); p.color = 0xFFE8455C.toInt(); c.drawRect(x * .5f - s * .09f, y * .54f, x * .5f + s * .09f, y * .64f, p); c.drawCircle(x * .5f, y * .32f, s * .08f, p) }
            'M' -> { p.color = 0x99CDEFF2.toInt(); p.strokeWidth = s * .03f; for (i in 0..13) { val a = x * ((i * 37 % 100) / 100f); val t = y * ((i * 53 % 80) / 100f); c.drawLine(a, t, a - s * .06f, t + s * .17f, p) }; p.color = 0xFFF4F1FA.toInt(); c.drawRect(x * .5f - s * .2f, y * .60f, x * .5f + s * .2f, y * .60f + s * .26f, p) }
            else -> { p.color = 0xFFD1105F.toInt(); c.drawPath(Path().apply { moveTo(x * .55f, y * .18f); lineTo(x * .55f + s * .22f, y * .18f + s * .26f); lineTo(x * .55f, y * .18f + s * .56f); lineTo(x * .55f - s * .22f, y * .18f + s * .26f); close() }, p); p.strokeWidth = s * .02f; c.drawLine(x * .55f, y * .18f + s * .56f, x * .2f, y, p) }
        }
        c.restore()
    }
    override fun setAlpha(a: Int) = Unit
    override fun setColorFilter(f: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * A pretend ticket app with made-up shows: films, languages, cinemas and times as text. Seats come in the two ways real apps
 * have them. Most cinemas here show one picture that Android has no words for. AMB works like the big ticket apps: how many
 * seats is a slider with numbers drawn on it, the hall is wider than the screen, and every seat is described by its name.
 */
class CinemaHome : Page() {
    override val skin = DARK
    override fun build() {
        text("Show Time", 26f); text("Hyderabad", 14f, Color.DKGRAY); field("Search for movies and events"); text("Now showing", 20f)
        for (f in listOf("The Lighthouse Keeper", "Dune: Part Three", "Monsoon Letters", "Kite Season")) button(f) { startActivity(Intent(this, FilmPage::class.java).putExtra("film", f)) }.apply {
            setCompoundDrawablesWithIntrinsicBounds(Poster(f, (46 * d).toInt(), (62 * d).toInt()), null, null, null); compoundDrawablePadding = (16 * d).toInt(); gravity = Gravity.CENTER_VERTICAL or Gravity.START; setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        }
    }
}

class FilmPage : Page() {
    private var step = 0
    override val skin = DARK
    override fun build() {
        val film = intent.getStringExtra("film") ?: "Dune: Part Three"
        if (step == 0) body.addView(View(this).apply { background = Poster(film, 0, 0); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(MATCH_PARENT, (210 * d).toInt()).apply { bottomMargin = (10 * d).toInt() })
        text(film, 24f)
        if (step == 0) { text("2h 46m, UA13+, Sci-fi, 8.9/10"); text("A family, a desert and a war that should never have begun."); button("Book tickets", true) { step = 1; redo() } }
        else { text("Select language and format", 18f); for (l in listOf("ENGLISH", "HINDI")) { text(l, 16f, Color.DKGRAY); for (k in listOf("2D", "IMAX 2D")) button(k) { note("format $l $k"); startActivity(Intent(this, TimesPage::class.java).putExtra("film", film).putExtra("format", "$l $k")) } } }
    }
}

class TimesPage : Page() {
    override val skin = DARK
    override fun build() {
        text(intent.getStringExtra("film") ?: "Dune: Part Three", 22f); text(intent.getStringExtra("format") ?: "", 14f, Color.DKGRAY); text("Wed 23 Dec")
        for ((c, t) in listOf("Prasads Multiplex: Hyderabad" to listOf("10:30 AM", "06:45 PM"), "AMB Cinemas Kapali: Bengaluru" to listOf("11:15 AM", "02:00 PM", "09:30 PM"), "PVR: Irrum Manzil" to listOf("01:20 PM", "05:10 PM"))) { text(c, 18f); for (x in t) button(x) { note("show $c $x"); startActivity(Intent(this, SeatsPage::class.java).putExtra("show", "$c, $x")) } }
    }
}

class SeatsPage : Page() {
    override val skin = DARK
    override val scrolls = false
    private var many = 0; private val mine = LinkedHashSet<Int>()
    override fun build() {
        text(intent.getStringExtra("show") ?: "", 14f, Color.DKGRAY)
        if ("AMB" in intent.getStringExtra("show").orEmpty()) { like(); return }
        if (many == 0) { text("How many seats?", 20f); for (n in 1..6) button("$n") { many = n; redo() }; return }
        body.addView(SeatMap(this) { s -> if (!mine.remove(s)) { if (mine.size >= many) mine.clear(); mine += s }; note("chosen ${mine.map { "row ${it / COLS} col ${it % COLS}" }}"); redo() }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        if (mine.size == many) button("Pay ₹${many * 300}", true) { note("PAID"); text("Paid") }
    }

    // ---- The way the big apps do it ----

    private var set = 2; private var open = true; private var hall: Hall? = null
    private fun like() {
        if (open) {
            text("How many seats?", 20f); body.addView(NumberRow(this, set) { set = it }, LinearLayout.LayoutParams(MATCH_PARENT, (68 * d).toInt()))
            row(*listOf("MAJESTIC" to 450, "GRAND" to 300, "CLASSIC" to 200).map { (k, p) -> text("$k\n₹$p\nAVAILABLE", 13f).also { body.removeView(it); it.setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt()); card(it); it.layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = (8 * d).toInt() } } }.toTypedArray())
            button("Select Seats", true) { open = false; many = set; hall = null; note("tickets $set"); redo() }; return
        }
        button("$many Ticket${if (many == 1) "" else "s"}") { open = true; redo() }
        val h = hall ?: Hall(this) { redo() }.also { hall = it }; body.addView(h, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        if (h.mine.size == many) button("Pay ₹${h.mine.sumOf { it.price }}", true) { note("PAID"); text("Paid") }
    }

    private class NumberRow(c: Context, at: Int, val now: (Int) -> Unit) : SeekBar(c) {
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        init { max = 100; contentDescription = "Seat quantity selector"; progress = (at - 1) * 100 / 9; background = null; thumb = null; progressDrawable = null
            setOnSeekBarChangeListener(object : OnSeekBarChangeListener { override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) { now(Math.round(p * 9 / 100f) + 1); invalidate() }; override fun onStartTrackingTouch(s: SeekBar) = Unit; override fun onStopTrackingTouch(s: SeekBar) { progress = Math.round(progress * 9 / 100f) * 100 / 9 } }) }
        override fun onDraw(k: Canvas) { val one = width / 10f; val on = Math.round(progress * 9 / 100f); ink.textSize = height * .26f; ink.textAlign = Paint.Align.CENTER
            for (i in 0..9) { val x = one * (i + .5f); if (i == on) { ink.color = Color.rgb(235, 78, 98); k.drawCircle(x, height / 2f, height * .27f, ink) }; ink.color = if (i == on) Color.WHITE else DARK.ink; k.drawText("${i + 1}", x, height * .59f, ink) } }
    }

    class Chair(val row: String, val no: Int, val kind: String, val price: Int, val col: Int, val line: Float, val sold: Boolean, val best: Boolean)
    private inner class Hall(c: Context, val changed: () -> Unit) : View(c) {
        val mine = ArrayList<Chair>(); private var off = 0f; private var from = 0f; private var start = 0f; private val ink = Paint(Paint.ANTI_ALIAS_FLAG); private val one get() = width / 16.6f
        val all = buildList { var y = 1.6f; for ((k, p, rows) in listOf(Triple("MAJESTIC", 450, "R"), Triple("GRAND", 300, "GFED"), Triple("CLASSIC", 200, "CBA"))) { for (r in rows) { val first = if (r in "RG") 0 else 4; for (n in 1..22 - first) add(Chair("$r", n, k, p, first + n - 1, y, (r.code * 31 + n * 17) % 10 < 3, n in 8..15 && r in "GF")); y += 1f }; y += 1.8f } }
        private val far get() = (22 * one + one * 2 - width).coerceAtLeast(0f)
        private fun box(s: Chair) = Rect((one * (1.3f + s.col) - off).toInt(), (one * s.line).toInt(), (one * (2.1f + s.col) - off).toInt(), (one * (s.line + .8f)).toInt())
        override fun onDraw(k: Canvas) { k.drawColor(DARK.paper); ink.textAlign = Paint.Align.LEFT
            for (s in all) { val b = box(s); val on = s in mine; ink.style = if (on || s.sold) Paint.Style.FILL else Paint.Style.STROKE; ink.strokeWidth = one * .05f; ink.color = if (on) DARK.main else if (s.sold) Color.rgb(44, 41, 62) else if (s.best) Color.rgb(250, 190, 60) else Color.rgb(80, 200, 130)
                k.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), one * .1f, one * .1f, ink); ink.style = Paint.Style.FILL; ink.textSize = one * .36f; ink.color = if (on) Color.WHITE else if (s.sold) Color.rgb(96, 92, 120) else DARK.soft; k.drawText("${s.no}", b.left + one * .2f, b.top + one * .54f, ink) }
            ink.color = Color.GRAY; ink.textSize = one * .5f; k.drawText("All eyes this way please!", one * 9 - off, one * 17, ink) }
        override fun onTouchEvent(e: MotionEvent): Boolean { when (e.action) {
            MotionEvent.ACTION_DOWN -> { from = e.x; start = off }
            MotionEvent.ACTION_MOVE -> { off = (start + from - e.x).coerceIn(0f, far); invalidate() }
            MotionEvent.ACTION_UP -> if (Math.abs(e.x - from) < 12 * d) all.firstOrNull { !it.sold && box(it).contains(e.x.toInt(), e.y.toInt()) }?.let { s ->
                // One touch takes as many seats beside each other as there are tickets.
                if (mine.size >= many || s in mine) mine.clear(); var c = s; while (mine.size < many) { mine += c; c = all.firstOrNull { it.row == c.row && it.no == c.no + 1 && !it.sold && it !in mine } ?: break }
                note("chosen ${mine.map { it.row + it.no }}"); invalidate(); changed() } }; return true }
        // Every seat is there for a screen reader, and nothing is ever announced when the map moves.
        private val told = object : AccessibilityNodeProvider() {
            override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo? { val at = IntArray(2); getLocationOnScreen(at)
                if (id == NO) return AccessibilityNodeInfo.obtain(this@Hall).also { onInitializeAccessibilityNodeInfo(it); it.contentDescription = "Seat Layout"; all.forEachIndexed { i, s -> val b = box(s); if (b.right > 0 && b.left < width) it.addChild(this@Hall, i) } }
                val s = all.getOrNull(id) ?: return null; val b = box(s); val r = Rect(maxOf(0, b.left), b.top, minOf(width, b.right), b.bottom); r.offset(at[0], at[1])
                return AccessibilityNodeInfo.obtain(this@Hall, id).also { it.setParent(this@Hall); it.className = "android.view.View"; it.packageName = context.packageName; it.setBoundsInScreen(r); it.isVisibleToUser = b.right > 0 && b.left < width; it.isEnabled = true
                    it.contentDescription = "Row ${s.row}, Seat ${s.no}, ${s.kind}, Price ${s.price}.00" + if (s in mine) ". Selected" else if (s.sold) ". Booked" else if (s.best) "" else ". Available" }
            }
        }
        override fun getAccessibilityNodeProvider() = told
    }

    private inner class SeatMap(c: Context, val pick: (Int) -> Unit) : View(c) {
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG); private val side get() = width / (COLS + 3.5f)
        private fun x(col: Int) = side * (1.6f + col * 1f + if (col >= COLS / 2) .8f else 0f); private fun y(row: Int) = side * (2.2f + row * 1.15f)
        private fun sold(s: Int) = (s * 7919 + 13) % 10 < 4
        override fun onDraw(k: Canvas) {
            k.drawColor(Color.WHITE); ink.textSize = side * .5f; ink.style = Paint.Style.FILL; ink.color = Color.DKGRAY; k.drawText("₹300 GRAND", width * .38f, side, ink)
            for (r in 0 until ROWS) { ink.color = Color.GRAY; ink.style = Paint.Style.FILL; ink.textSize = side * .5f; k.drawText(('A' + r).toString(), side * .4f, y(r) + side * .6f, ink)
                for (c in 0 until COLS) { val s = r * COLS + c; val l = x(c); val t = y(r); val e = side * .78f
                    val on = s in mine; ink.style = if (on || sold(s)) Paint.Style.FILL else Paint.Style.STROKE; ink.strokeWidth = side * .05f; ink.color = if (on) Color.rgb(30, 160, 80) else if (sold(s)) Color.rgb(226, 226, 228) else Color.rgb(50, 170, 90)
                    k.drawRoundRect(l, t, l + e, t + e, side * .12f, side * .12f, ink); ink.style = Paint.Style.FILL; ink.textSize = side * .34f; ink.color = if (on || sold(s)) Color.WHITE else Color.rgb(50, 170, 90); k.drawText("${c + 1}", l + side * .2f, t + side * .52f, ink) } }
            ink.color = Color.GRAY; ink.textSize = side * .5f; k.drawText("All eyes this way please", width * .3f, y(ROWS) + side, ink)
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.action != MotionEvent.ACTION_UP) return true
            for (r in 0 until ROWS) for (c in 0 until COLS) if (e.x in x(c)..x(c) + side * .78f && e.y in y(r)..y(r) + side * .78f && !sold(r * COLS + c)) { pick(r * COLS + c); return true }
            return true
        }
    }
    private companion object { const val ROWS = 11; const val COLS = 14; const val NO = AccessibilityNodeProvider.HOST_VIEW_ID }
}
