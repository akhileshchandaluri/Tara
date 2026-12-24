package dev.tara.playground

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View

/** A food app that keeps its page to itself. Everything is painted, and Android's own words for it are left empty on purpose. */
class FoodHome : Activity() { override fun onCreate(b: Bundle?) { super.onCreate(b); setContentView(FoodPage(this)) } }

private class FoodPage(c: Context) : View(c) {
    private class Dish(val name: String, val price: Int, val veg: Boolean)
    private class Place(val name: String, val kind: String, val time: String, val dishes: List<Dish>)
    private val places = listOf(
        Place("Udupi Garden", "South Indian, Coffee", "24 mins", listOf(Dish("Masala Dosa", 95, true), Dish("Idli Vada", 70, true), Dish("Filter Coffee", 40, true), Dish("Curd Rice", 85, true), Dish("Kesari Bath", 60, true))),
        Place("Paradise Biryani", "Biryani, Kebabs", "38 mins", listOf(Dish("Chicken Biryani", 280, false), Dish("Mutton Biryani", 360, false), Dish("Paneer Tikka", 240, true), Dish("Double Ka Meetha", 120, true))),
        Place("Truffles", "Burgers, Pasta", "31 mins", listOf(Dish("Veg Burger", 160, true), Dish("Chicken Burger", 210, false), Dish("Peri Peri Fries", 140, true), Dish("Chocolate Shake", 170, true))),
        Place("Corner House", "Ice cream", "19 mins", listOf(Dish("Death by Chocolate", 230, true), Dish("Mango Sundae", 180, true))),
    )
    private var at: Place? = null; private var cart = false; private val had = LinkedHashMap<Dish, Int>()
    private val d = resources.displayMetrics.density; private val hits = ArrayList<Pair<RectF, () -> Unit>>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; setBackgroundColor(Color.WHITE) }

    private fun Canvas.say(s: String, x: Float, y: Float, size: Float, c: Int = 0xff1c1c1c.toInt(), b: Boolean = false, right: Boolean = false) { p.color = c; p.textSize = size * d; p.typeface = if (b) bold else Typeface.DEFAULT; p.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT; drawText(s, x * d, y * d, p) }
    private fun Canvas.button(s: String, l: Float, t: Float, w: Float, h: Float, c: Int, act: () -> Unit) { val r = RectF(l * d, t * d, (l + w) * d, (t + h) * d); p.color = c; drawRoundRect(r, 9 * d, 9 * d, p); p.color = Color.WHITE; p.textSize = 14 * d; p.typeface = bold; p.textAlign = Paint.Align.CENTER; drawText(s, r.centerX(), r.centerY() + 5 * d, p); hits += r to act }

    override fun onDraw(c: Canvas) {
        hits.clear(); val w = width / d; val h = height / d; val green = 0xff2e7d32.toInt(); val soft = 0xff6b6b6b.toInt()
        val x = at
        if (cart) {
            c.say("Your cart", 20f, 70f, 24f, b = true); var y = 120f; for ((f, n) in had) { c.say("$n x ${f.name}", 20f, y, 17f); c.say("₹${f.price * n}", w - 20, y, 17f, right = true); y += 40 }
            c.say("To pay", 20f, y + 20, 18f, b = true); c.say("₹${had.entries.sumOf { it.key.price * it.value }}", w - 20, y + 20, 18f, b = true, right = true); c.button("Place order", 20f, h - 90, w - 40, 52f, green) { Log.i("Food", "ORDERED") }
        } else if (x == null) {
            c.say("Good evening", 20f, 60f, 15f, soft); c.say("What would you like to eat?", 20f, 92f, 22f, b = true); var y = 130f
            for (r in places) { p.color = 0xfff3f1ec.toInt(); val b = RectF(16 * d, y * d, (w - 16) * d, (y + 92) * d); c.drawRoundRect(b, 14 * d, 14 * d, p); c.say(r.name, 32f, y + 36, 19f, b = true); c.say(r.kind, 32f, y + 60, 14f, soft); c.say(r.time, w - 32, y + 36, 14f, green, true, true); hits += b to { at = r }; y += 106 }
        } else {
            c.say(x.name, 20f, 70f, 24f, b = true); c.say("${x.kind}, ${x.time}", 20f, 96f, 14f, soft); var y = 130f
            for (f in x.dishes) { c.say(f.name, 20f, y + 26, 18f, b = true); c.say("₹${f.price}", 20f, y + 50, 15f, soft); c.button(had[f]?.let { "$it added" } ?: "ADD", w - 116, y + 8, 96f, 38f, green) { had[f] = (had[f] ?: 0) + 1; Log.i("Food", "ADDED ${f.name}") }; y += 82 }
            if (had.isNotEmpty()) c.button("View cart", 20f, h - 90, w - 40, 52f, 0xffe07a10.toInt()) { cart = true }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean { if (e.action == MotionEvent.ACTION_UP) hits.toList().lastOrNull { it.first.contains(e.x, e.y) }?.let { it.second(); invalidate(); Log.i("Food", "touched ${e.x.toInt()},${e.y.toInt()}") }; return true }
}
