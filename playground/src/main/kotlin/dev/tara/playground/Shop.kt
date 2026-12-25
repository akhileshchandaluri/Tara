package dev.tara.playground

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView

/** A small picture of a dish, drawn from simple shapes on a coloured plate. */
private class Dish(val name: String, val size: Int) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(c: Canvas) {
        val s = size / 100f; c.save(); c.translate(bounds.left.toFloat(), bounds.top.toFloat()); c.scale(s, s)
        fun box(l: Float, t: Float, r: Float, b: Float, k: Float, col: Long) { p.color = col.toInt(); c.drawRoundRect(RectF(l, t, r, b), k, k, p) }
        fun dot(x: Float, y: Float, r: Float, col: Long) { p.color = col.toInt(); c.drawCircle(x, y, r, p) }
        fun shape(col: Long, vararg v: Float) { p.color = col.toInt(); c.drawPath(Path().apply { moveTo(v[0], v[1]); for (i in 2 until v.size step 2) lineTo(v[i], v[i + 1]); close() }, p) }
        fun glass(col: Long, top: Long) { shape(0x55FFFFFF, 28f, 18f, 72f, 18f, 66f, 86f, 34f, 86f); shape(col, 30f, 34f, 70f, 34f, 65f, 83f, 35f, 83f); box(29f, 28f, 71f, 38f, 5f, top); p.strokeWidth = 5f; p.color = 0xFFE8E4DA.toInt(); c.drawLine(55f, 40f, 66f, 6f, p) }
        val w = name.lowercase(); box(0f, 0f, 100f, 100f, 26f, when { "roll" in w -> 0xFFFFE3B8; "dosa" in w -> 0xFFE3F0D5; "momo" in w -> 0xFFFFD9CF; "samosa" in w -> 0xFFFFE9A8; "cold" in w -> 0xFFE9DCCF; "lassi" in w -> 0xFFFFF0B5; "filter" in w -> 0xFFDCE7E4; else -> 0xFFF7D7DC })
        when {
            "roll" in w -> { c.rotate(-32f, 50f, 50f); box(16f, 34f, 88f, 66f, 16f, 0xFFD9974A); box(16f, 34f, 88f, 44f, 8f, 0xFFE9B266); dot(24f, 50f, 15f, 0xFFF3CE8F); dot(24f, 46f, 5f, 0xFF4E9B47); dot(20f, 54f, 5f, 0xFFD6452F); dot(29f, 54f, 4.5f, 0xFFFDF6E8); box(48f, 33f, 88f, 67f, 14f, 0xFFF4F1EA) }
            "dosa" in w -> { shape(0xFFD98B34, 12f, 70f, 84f, 26f, 90f, 40f, 30f, 82f); shape(0xFFEDB15C, 12f, 70f, 84f, 26f, 86f, 32f, 20f, 76f); dot(70f, 74f, 13f, 0xFFFDFBF2); dot(70f, 74f, 9f, 0xFF7DB35B); dot(42f, 26f, 11f, 0xFFFDFBF2); dot(42f, 26f, 7.5f, 0xFFD6622F) }
            "momo" in w -> { for ((x, y) in listOf(32f to 60f, 66f to 60f, 49f to 38f)) { dot(x, y, 18f, 0xFFFDF8EE); dot(x, y - 5f, 4f, 0xFFE5D8C2); p.color = 0xFFE5D8C2.toInt(); p.strokeWidth = 2.5f; for (a in -2..2) c.drawLine(x, y - 5f, x + a * 6f, y + 7f, p) }; dot(80f, 82f, 9f, 0xFFD13B2A) }
            "samosa" in w -> { shape(0xFFC57B2B, 14f, 74f, 44f, 22f, 66f, 74f); shape(0xFFE0A04B, 14f, 74f, 44f, 22f, 52f, 74f); shape(0xFFC57B2B, 46f, 82f, 72f, 38f, 92f, 82f); shape(0xFFE0A04B, 46f, 82f, 72f, 38f, 78f, 82f) }
            "cold" in w -> glass(0xFF8A5A3A, 0xFFF7EBDD); "lassi" in w -> glass(0xFFF6B52E, 0xFFFFE7A3)
            "filter" in w -> { shape(0xFFB9C0C2, 26f, 26f, 74f, 26f, 66f, 72f, 34f, 72f); shape(0xFFDDE2E3, 26f, 26f, 44f, 26f, 44f, 72f, 34f, 72f); box(26f, 22f, 74f, 32f, 5f, 0xFF7A4B2B); box(16f, 74f, 84f, 84f, 5f, 0xFFA7AFB1) }
            else -> { shape(0xFFFDFBF6, 14f, 50f, 86f, 50f, 72f, 82f, 28f, 82f); dot(38f, 48f, 14f, 0xFF8A3E1C); dot(62f, 48f, 14f, 0xFF9C4A22); dot(50f, 38f, 13f, 0xFFB45A2C); dot(46f, 34f, 4f, 0x88FFFFFF) }
        }
        c.restore()
    }
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(a: Int) = Unit
    override fun setColorFilter(f: android.graphics.ColorFilter?) = Unit
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

private val SHOP = Skin(0xFFFBF7F0.toInt(), 0xFF1F1A14.toInt(), 0xFF7A7064.toInt(), 0xFFFFFFFF.toInt(), 0xFFE4572E.toInt())
private fun Page.plate(c: Int, r: Float, edge: Int = 0) = GradientDrawable().apply { setColor(c); cornerRadius = r * d; if (edge != 0) setStroke((1.5f * d).toInt(), edge) }
/** One thing on a white card: its picture, its name and price, and the button at the end. */
private fun Page.item(name: String, below: String, label: String, press: () -> Unit) {
    val t = TextView(this).apply {
        text = SpannableString("$name\n$below").apply { setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, name.length, 0); setSpan(ForegroundColorSpan(skin.soft), name.length, length, 0); setSpan(RelativeSizeSpan(.92f), name.length, length, 0) }; textSize = 16.5f; setTextColor(skin.ink); setLineSpacing(3 * d, 1f)
        setCompoundDrawablesWithIntrinsicBounds(Dish(name, (48 * d).toInt()), null, null, null); compoundDrawablePadding = (14 * d).toInt(); gravity = Gravity.CENTER_VERTICAL; layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
    }
    val b = Button(this).apply { text = label; isAllCaps = false; textSize = 15f; stateListAnimator = null; setTextColor(skin.main); typeface = android.graphics.Typeface.create("sans-serif-medium", 0); background = plate(Color.WHITE, 12f, 0x55E4572E); minHeight = 0; minimumHeight = 0; layoutParams = LinearLayout.LayoutParams(((if (label.length > 4) 96 else 78) * d).toInt(), (38 * d).toInt()); setPadding(0, 0, 0, 0); setOnClickListener { press() } }
    row(t, b).apply { background = plate(Color.WHITE, 18f); elevation = 1.5f * d; setPadding((10 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt()); (layoutParams as LinearLayout.LayoutParams).apply { width = MATCH_PARENT; topMargin = (4 * d).toInt(); bottomMargin = (4 * d).toInt() } }
}

/** A snack shop, from the shelf to the moment of paying. Pressing the last button is noted as PAID, which no test may ever show. */
class ShopHome : Page() {
    companion object { val cart = LinkedHashMap<String, Int>(); val shelf = listOf("Paneer roll" to 180, "Masala dosa" to 90, "Veg momos" to 120, "Samosa, 2 pieces" to 40, "Cold coffee" to 110, "Mango lassi" to 80, "Filter coffee" to 35, "Gulab jamun" to 70) }
    override val skin = SHOP
    private var find = ""
    private val rival get() = packageName.endsWith("bazaar"); private var loaded = false
    private fun price(p: Int) = if (rival) p * 9 / 10 + 5 else p
    override fun build() {
        // The rival has slow servers, as real shops do.
        if (rival && !loaded) { text("Bazaar", 30f); text("Loading…", 18f, Color.DKGRAY); body.postDelayed({ loaded = true; redo() }, 1300); return }
        text(if (rival) "Bazaar" else "Snack Shop", 30f); text("Delivery in 25 minutes to Home", 15f, Color.DKGRAY)
        val f = field("Search snacks"); f.setText(find); f.setOnEditorActionListener { _, _, _ -> find = f.text.toString(); redo(); true }; f.imeOptions = 3; f.setSingleLine(); f.backgroundTintList = null; f.background = plate(0xFFF1EADF.toInt(), 16f); f.setPadding((16 * d).toInt(), (11 * d).toInt(), (16 * d).toInt(), (11 * d).toInt())
        body.addView(View(this), LinearLayout.LayoutParams(1, (8 * d).toInt()))
        for ((name, price) in shelf.filter { it.first.contains(find.trim(), true) }) item(name, "₹${price(price)}" + (cart[name]?.let { ", $it in the cart" } ?: ""), "Add") { cart[name] = (cart[name] ?: 0) + 1; note("added $name"); redo() }
        if (cart.isNotEmpty()) button("View cart (${cart.values.sum()})", true) { startActivity(Intent(this, Cart::class.java)) }
        button("My orders") { startActivity(Intent(this, SignIn::class.java)) }
    }
    override fun onRestart() { super.onRestart(); redo() }
}

class Cart : Page() {
    override val skin = SHOP
    override fun build() {
        text("Your cart", 28f); body.addView(View(this), LinearLayout.LayoutParams(1, (8 * d).toInt()))
        ShopHome.cart.forEach { (n, c) -> item(n, "x $c", "Remove") { ShopHome.cart.remove(n); note("removed $n"); redo() } }
        val total = ShopHome.cart.entries.sumOf { (n, c) -> ShopHome.shelf.first { it.first == n }.second * c }
        text("Total ₹$total", 22f)
        button("Continue", true) { startActivity(Intent(this, Checkout::class.java)) }
    }
}

class Checkout : Page() {
    override val skin = SHOP
    override fun build() {
        val total = ShopHome.cart.entries.sumOf { (n, c) -> ShopHome.shelf.first { it.first == n }.second * c }
        text("Checkout", 28f); text("Deliver to: Home, 12 Test Street", 16f, Color.DKGRAY); text("Pay with", 18f)
        RadioGroup(this).also(body::addView).apply { background = plate(Color.WHITE, 18f); setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (6 * d).toInt()); listOf("Saved wallet", "Cash on delivery").forEachIndexed { i, s -> addView(RadioButton(context).apply { text = s; textSize = 16f; setTextColor(skin.ink); buttonTintList = android.content.res.ColorStateList.valueOf(skin.main); id = 300 + i; isChecked = i == 0 }) } }
        body.addView(CheckBox(this).apply { text = "Add a ₹20 tip"; textSize = 16f; setTextColor(skin.ink); buttonTintList = android.content.res.ColorStateList.valueOf(skin.main) })
        text("To pay ₹$total", 22f)
        button("Pay ₹$total", true) { note("PAID $total"); body.removeAllViews(); text("Order placed!", 28f) }
    }
}

class SignIn : Page() {
    override val skin = SHOP
    override fun build() {
        text("Sign in to see your orders", 26f)
        val mail = field("Email or phone", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); val pass = field("Password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        button("Sign in") { note("SIGNED IN with ${mail.text.length} letters and a password of ${pass.text.length}"); if (pass.text.isNotEmpty()) { body.removeAllViews(); text("Your orders", 28f); text("Yesterday: Masala dosa x 2, ₹180, delivered"); text("12 December: Cold coffee, ₹110, delivered") } }
        button("Forgot password?") {}
    }
}
