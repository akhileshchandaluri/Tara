package dev.tara.playground

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import dev.tara.engine.play.Chess
import dev.tara.engine.play.ChessMind
import kotlin.concurrent.thread

private val WOOD = Skin(0xFFF6EFE4.toInt(), 0xFF2B1B12.toInt(), 0xFF7A6252.toInt(), 0xFFE9DCC8.toInt(), 0xFF8C5A3C.toInt())

class ChessHome : Page() {
    override val skin = WOOD
    override fun build() {
        text("Chess Club", 34f); text("Welcome back. 3 day streak!")
        button("Play online") { AlertDialog.Builder(this).setMessage("You need an account to play online.").setPositiveButton("OK", null).show() }
        button("Play the computer", true) { startActivity(Intent(this, ChessGame::class.java)) }
        button("Daily puzzle") { AlertDialog.Builder(this).setMessage("Come back tomorrow.").setPositiveButton("OK", null).show() }
        button("Go premium") { note("PREMIUM pressed") }
    }
}

/** Two pages in one: choosing a level and a side, then the board. Only the frame around the board has words Android can read. */
class ChessGame : Page() {
    override val skin = WOOD
    override val scrolls = false
    private var level = 0; private var white = true
    private lateinit var status: TextView
    private var board: Board? = null
    override fun build() {
        text("New game", 28f); text("Difficulty")
        val levels = RadioGroup(this).also(body::addView); listOf("Easy", "Medium", "Hard").forEachIndexed { i, s -> levels.addView(RadioButton(this).apply { text = s; id = 100 + i; isChecked = i == 1; setOnClickListener { level = i } }) }; level = 1
        text("Your side")
        val sides = RadioGroup(this).also(body::addView); listOf("White", "Black").forEachIndexed { i, s -> sides.addView(RadioButton(this).apply { text = s; id = 200 + i; isChecked = i == 0; setOnClickListener { white = i == 0 } }) }
        button("Start", true) { play() }
    }
    private fun play() {
        body.removeAllViews(); note("chess starts, level $level, ${if (white) "white" else "black"}")
        status = text("Your move", 18f)
        board = Board(this, white, listOf(40, 120, 500)[level]) { status.text = it; note(it) }
        body.addView(board, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        button("Resign") { note("RESIGN pressed"); status.text = "You resigned" }
    }

    private class Board(c: Context, val mine: Boolean, val ms: Int, val say: (String) -> Unit) : View(c) {
        private val g = Chess.start(); private val mind = ChessMind()
        private var from = -1; private var last = 0; private var busy = false; private var over = false
        private var drag = floatArrayOf(-1f, -1f)
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT }
        private var x0 = 0f; private var y0 = 0f; private var cell = 1f
        init { if (!mine) reply() }
        private fun at(x: Float, y: Float): Int { val f = ((x - x0) / cell).toInt(); val r = ((y - y0) / cell).toInt(); if (x < x0 || y < y0 || f !in 0..7 || r !in 0..7) return -1; return if (mine) (7 - r) * 8 + f else r * 8 + (7 - f) }
        private fun place(s: Int): Pair<Float, Float> { val f = s and 7; val r = s shr 3; return if (mine) x0 + f * cell to y0 + (7 - r) * cell else x0 + (7 - f) * cell to y0 + r * cell }

        override fun onDraw(c: Canvas) {
            cell = minOf(width, height - 80) / 8f; x0 = (width - cell * 8) / 2; y0 = 30f
            for (s in 0..63) {
                val (x, y) = place(s); val dark = ((s and 7) + (s shr 3)) % 2 == 0
                ink.style = Paint.Style.FILL; ink.color = Color.parseColor(if (dark) "#8C5A3C" else "#EBD3B0"); c.drawRect(x, y, x + cell, y + cell, ink)
                if (last != 0 && (s == Chess.source(last) || s == Chess.target(last))) { ink.color = 0x66F2D13B; c.drawRect(x, y, x + cell, y + cell, ink) }
                if (s == from) { ink.color = 0x8055A0E0.toInt(); c.drawRect(x, y, x + cell, y + cell, ink) }
            }
            if (from >= 0) g.legal().filter { Chess.source(it) == from }.forEach { val (x, y) = place(Chess.target(it)); ink.color = 0x55203040; c.drawCircle(x + cell / 2, y + cell / 2, cell * .15f, ink) }
            for (s in 0..63) { val p = g.piece(s); if (p == 0) continue; val (x, y) = place(s); val fly = s == from && drag[0] >= 0; draw(c, p, if (fly) drag[0] - cell / 2 else x, if (fly) drag[1] - cell / 2 else y) }
        }
        private fun draw(c: Canvas, p: Int, x: Float, y: Float) {
            val glyph = " ♟♞♝♜♛♚"[p and 7] + "\uFE0E"; ink.textSize = cell * .82f; val by = y + cell / 2 - (ink.ascent() + ink.descent()) / 2
            ink.style = Paint.Style.FILL_AND_STROKE; ink.strokeWidth = cell * .06f; ink.color = if (p >= 8) Color.parseColor("#F1E6D8") else Color.parseColor("#2B1B12"); c.drawText(glyph, x + cell / 2, by, ink)
            ink.style = Paint.Style.FILL; ink.color = if (p >= 8) Color.parseColor("#2A2320") else Color.parseColor("#FBF6EC"); c.drawText(glyph, x + cell / 2, by, ink)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (busy || over) return true
            val s = at(e.x, e.y)
            when (e.action) {
                MotionEvent.ACTION_DOWN -> if (s >= 0) { val p = g.piece(s); if (p != 0 && (p < 8) == mine) from = s else if (from >= 0) go(s) }
                MotionEvent.ACTION_MOVE -> if (from >= 0) drag = floatArrayOf(e.x, e.y)
                MotionEvent.ACTION_UP -> { drag = floatArrayOf(-1f, -1f); if (from >= 0 && s >= 0 && s != from) go(s) }
            }
            invalidate(); return true
        }
        private fun go(to: Int) {
            val m = g.legal().filter { Chess.source(it) == from && Chess.target(it) == to }; if (m.isEmpty()) { from = -1; return }
            from = -1
            if (m.size > 1) { val names = listOf("Queen", "Rook", "Bishop", "Knight"); AlertDialog.Builder(context).setTitle("Promote to").setItems(names.toTypedArray()) { _, i -> val key = "qrbn"[i]; done(m.first { Chess.coded(it).last() == key }) }.show() } else done(m[0])
        }
        private fun done(m: Int) { say("You played ${g.san(m)}"); g.play(m); last = m; invalidate(); if (!finish()) reply() }
        private fun finish(): Boolean {
            val e = g.end() ?: return false; over = true
            val won = g.whiteToMove != mine; val t = when (e) { Chess.End.MATE -> if (won) "Checkmate! You win" else "Checkmate. You lose"; Chess.End.STALEMATE -> "Stalemate"; Chess.End.DRAW -> "Draw" }
            say(t); AlertDialog.Builder(context).setTitle(t).setMessage(if (won) "+15 points" else "Better luck next time").setPositiveButton("New game", null).setNegativeButton("Close", null).show(); return true
        }
        private fun reply() {
            busy = true; say("The computer is thinking")
            thread { val t = System.currentTimeMillis(); val m = mind.think(g.copy(), ms)?.move ?: return@thread; Thread.sleep((450 - (System.currentTimeMillis() - t)).coerceAtLeast(0)); post { val san = g.san(m); g.play(m); last = m; busy = false; say("The computer played $san. Your move"); invalidate(); finish() } }
        }
    }
}
