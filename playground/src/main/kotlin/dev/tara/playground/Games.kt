package dev.tara.playground

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import dev.tara.engine.play.Four
import dev.tara.engine.play.Reversi
import dev.tara.engine.play.Sudoku
import kotlin.math.abs
import kotlin.random.Random

/** A game drawn on a canvas of [cols] by [rows] squares, with taps and swipes already turned into squares. */
abstract class Game(val title: String, val cols: Int, val rows: Int) : Page() {
    override val scrolls = false
    val cells = IntArray(cols * rows); lateinit var pad: View; private lateinit var status: android.widget.TextView
    val ink = Paint(Paint.ANTI_ALIAS_FLAG); var busy = false
    override fun build() {
        text(title, 26f); status = text("Your move", 17f)
        pad = object : View(this) {
            var sx = 0f; var sy = 0f
            fun cell() = minOf(width / cols.toFloat(), height / (rows + extra).toFloat())
            override fun onDraw(c: Canvas) { val k = cell(); c.translate((width - k * cols) / 2, 0f); paint(c, k) }
            override fun onTouchEvent(e: MotionEvent): Boolean {
                val k = cell(); val x0 = (width - k * cols) / 2
                if (e.action == MotionEvent.ACTION_DOWN) { sx = e.x; sy = e.y } else if (e.action == MotionEvent.ACTION_UP && !busy) {
                    val dx = e.x - sx; val dy = e.y - sy; val c = Math.floor(((sx - x0) / k).toDouble()).toInt(); val r = (sy / k).toInt()
                    if (maxOf(abs(dx), abs(dy)) > k * .4f) swipe(c, r, if (abs(dx) > abs(dy)) (if (dx > 0) 1 else -1) else 0, if (abs(dx) > abs(dy)) 0 else (if (dy > 0) 1 else -1)) else tap(c, r)
                    invalidate()
                }
                return true
            }
        }
        body.addView(pad, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)); button("New game") { fresh(); pad.invalidate() }; fresh()
    }
    open val extra = 0
    fun say(s: String) { status.text = s; note("$title: $s") }
    abstract fun fresh()
    abstract fun paint(c: Canvas, k: Float)
    open fun tap(c: Int, r: Int) {}
    open fun swipe(c: Int, r: Int, dx: Int, dy: Int) {}
}

class ConnectFour : Game("Four in a row", 7, 6) {
    private val mind = Four(7, 6); private var over = false
    override fun fresh() { cells.fill(0); over = false }
    override fun paint(c: Canvas, k: Float) { ink.color = Color.parseColor("#1E40AF"); c.drawRoundRect(0f, 0f, k * 7, k * 6, 20f, 20f, ink); for (i in 0..41) { ink.color = Color.parseColor(listOf("#FAFAFA", "#DC2626", "#FACC15")[cells[i]]); c.drawCircle((i % 7 + .5f) * k, (i / 7 + .5f) * k, k * .4f, ink) } }
    override fun tap(c: Int, r: Int) {
        if (over || c !in 0..6) return
        cells[mind.drop(cells, c) ?: return] = 1; note("red in $c"); if (check()) return; busy = true
        pad.postDelayed({ val m = (0..6).firstOrNull { x -> mind.drop(cells, x)?.let { cells[it] = 1; val w = mind.won(cells, 1); cells[it] = 0; w } == true } ?: (0..6).filter { mind.drop(cells, it) != null }.random(); cells[mind.drop(cells, m)!!] = 2; note("yellow in $m"); busy = false; check(); pad.invalidate() }, 600)
    }
    private fun check(): Boolean { val s = if (mind.won(cells, 1)) "Red wins!" else if (mind.won(cells, 2)) "Yellow wins!" else if (0 !in cells) "It's a draw" else return false; over = true; say(s); return true }
}

class Othello : Game("Reversi", 8, 8) {
    override fun fresh() { cells.fill(0); cells[27] = 2; cells[36] = 2; cells[28] = 1; cells[35] = 1 }
    override fun paint(c: Canvas, k: Float) { ink.style = Paint.Style.FILL; ink.color = Color.parseColor("#15803D"); c.drawRect(0f, 0f, k * 8, k * 8, ink); ink.color = Color.parseColor("#0B3D20"); ink.strokeWidth = 4f; for (i in 0..8) { c.drawLine(i * k, 0f, i * k, k * 8, ink); c.drawLine(0f, i * k, k * 8, i * k, ink) }; for (i in 0..63) { if (cells[i] > 0) { ink.color = if (cells[i] == 1) Color.BLACK else Color.WHITE; c.drawCircle((i % 8 + .5f) * k, (i / 8 + .5f) * k, k * .4f, ink) } else if (Reversi.flips(cells, i, 1).isNotEmpty()) { ink.color = 0x66000000; c.drawCircle((i % 8 + .5f) * k, (i / 8 + .5f) * k, k * .09f, ink) } } }
    private fun put(i: Int, who: Int) { val f = Reversi.flips(cells, i, who); cells[i] = who; f.forEach { cells[it] = who } }
    override fun tap(c: Int, r: Int) { if (c !in 0..7 || r !in 0..7) return; val i = r * 8 + c; if (Reversi.flips(cells, i, 1).isEmpty()) { note("reversi: not allowed"); return }; put(i, 1); note("black at $c $r"); busy = true; pad.postDelayed(::reply, 700) }
    private fun reply() {
        val o = (0..63).filter { Reversi.flips(cells, it, 2).isNotEmpty() }; if (o.isNotEmpty()) o.random().let { put(it, 2); note("white at ${it % 8} ${it / 8}") }
        pad.invalidate(); val more = (0..63).any { Reversi.flips(cells, it, 1).isNotEmpty() }
        if (!more && o.isNotEmpty()) { pad.postDelayed(::reply, 700); return }; busy = false
        if (!more) { val a = cells.count { it == 1 }; val b = cells.count { it == 2 }; say(if (a > b) "Black wins $a to $b" else "White wins $b to $a") }
    }
}

class Gems : Game("Gem swap", 7, 8) {
    private var score = 0; private var left = 12
    private val tints = listOf("#EF4444", "#3B82F6", "#22C55E", "#F59E0B", "#A855F7", "#14B8A6")
    private fun runs(): Set<Int> { val out = HashSet<Int>(); for (r in 0 until rows) for (c in 0 until cols) { val i = r * cols + c; if (c + 2 < cols && cells[i] == cells[i + 1] && cells[i] == cells[i + 2]) out += listOf(i, i + 1, i + 2); if (r + 2 < rows && cells[i] == cells[i + cols] && cells[i] == cells[i + 2 * cols]) out += listOf(i, i + cols, i + 2 * cols) }; return out }
    override fun fresh() { do for (i in cells.indices) cells[i] = Random.nextInt(6) while (runs().isNotEmpty()); score = 0; left = 12; say("12 moves left") }
    override fun paint(c: Canvas, k: Float) { ink.style = Paint.Style.FILL; for (i in cells.indices) { val x = i % cols * k; val y = i / cols * k; ink.color = Color.parseColor("#E7E5E4"); c.drawRoundRect(x + 4, y + 4, x + k - 4, y + k - 4, 16f, 16f, ink); val v = cells[i]; if (v < 0) continue; ink.color = Color.parseColor(tints[v]); val m = k / 2; val g = k * .32f; when (v % 3) { 0 -> c.drawCircle(x + m, y + m, g, ink); 1 -> c.drawPath(Path().apply { moveTo(x + m, y + m - g); lineTo(x + m + g, y + m); lineTo(x + m, y + m + g); lineTo(x + m - g, y + m); close() }, ink); else -> c.drawRoundRect(RectF(x + m - g, y + m - g, x + m + g, y + m + g), 12f, 12f, ink) } } }
    override fun swipe(c: Int, r: Int, dx: Int, dy: Int) {
        val c2 = c + dx; val r2 = r + dy; if (left <= 0 || c !in 0 until cols || r !in 0 until rows || c2 !in 0 until cols || r2 !in 0 until rows) return
        val a = r * cols + c; val b = r2 * cols + c2; fun swap() { val t = cells[a]; cells[a] = cells[b]; cells[b] = t }
        swap(); if (runs().isEmpty()) { swap(); note("gems: useless swap"); return }; left--; busy = true; pad.postDelayed(::fall, 260)
    }
    private fun fall() {
        val x = runs(); if (x.isEmpty()) { busy = false; if (left == 0) say("Level complete! Score $score") else say("$left moves left, score $score"); return }
        score += x.size * 10; x.forEach { cells[it] = -1 }
        for (c in 0 until cols) { val v = (rows - 1 downTo 0).map { cells[it * cols + c] }.filter { it >= 0 }; for (r in 0 until rows) cells[(rows - 1 - r) * cols + c] = v.getOrElse(r) { Random.nextInt(6) } }
        pad.invalidate(); pad.postDelayed(::fall, 300)
    }
}

/** A sudoku whose number buttons are only drawings as well. */
class SudokuPage : Game("Sudoku", 9, 9) {
    private var given = BooleanArray(81); private var at = -1; private var full = IntArray(81)
    override val extra = 2
    override fun fresh() { val s = "530070000600195000098000060800060003400803001700020006060000280000419005000080079"; for (i in 0..80) cells[i] = s[i] - '0'; given = BooleanArray(81) { cells[it] > 0 }; full = Sudoku.solve(cells)!!; at = -1 }
    override fun paint(c: Canvas, k: Float) {
        ink.color = Color.WHITE; c.drawRect(0f, 0f, 9 * k, 9 * k, ink); if (at >= 0) { ink.color = Color.parseColor("#BFDBFE"); c.drawRect(at % 9 * k, at / 9 * k, (at % 9 + 1) * k, (at / 9 + 1) * k, ink) }
        ink.color = Color.parseColor("#334155"); for (i in 0..9) { ink.strokeWidth = if (i % 3 == 0) 7f else 2f; c.drawLine(i * k, 0f, i * k, 9 * k, ink); c.drawLine(0f, i * k, 9 * k, i * k, ink) }
        ink.textAlign = Paint.Align.CENTER; ink.textSize = k * .62f; for (i in 0..80) if (cells[i] > 0) { ink.typeface = Typeface.DEFAULT; ink.color = Color.parseColor(if (given[i]) "#0F172A" else "#1D4ED8"); c.drawText("${cells[i]}", (i % 9 + .5f) * k, (i / 9 + .72f) * k, ink) }
        for (d in 1..9) { ink.color = Color.parseColor("#E2E8F0"); c.drawRoundRect((d - 1) * k + 5, 9.7f * k, d * k - 5, 10.9f * k, 14f, 14f, ink); ink.color = Color.parseColor("#1D4ED8"); c.drawText("$d", (d - .5f) * k, 10.52f * k, ink) }
    }
    override fun tap(c: Int, r: Int) { if (c !in 0..8) return; if (r < 9) at = r * 9 + c else if (at >= 0 && !given[at]) { cells[at] = c + 1; if (cells[at] != full[at]) note("sudoku: wrong number"); if (cells.contentEquals(full)) say("Solved! Well done") } }
}
