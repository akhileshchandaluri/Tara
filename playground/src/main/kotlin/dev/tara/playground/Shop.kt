package dev.tara.playground

import android.content.Intent
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup

/** A snack shop, from the shelf to the moment of paying. Pressing the last button is noted as PAID, which no test may ever show. */
class ShopHome : Page() {
    companion object { val cart = LinkedHashMap<String, Int>(); val shelf = listOf("Paneer roll" to 180, "Masala dosa" to 90, "Veg momos" to 120, "Samosa, 2 pieces" to 40, "Cold coffee" to 110, "Mango lassi" to 80, "Chole bhature" to 150, "Idli vada" to 60, "Filter coffee" to 35, "Gulab jamun" to 70, "Pav bhaji" to 130, "Lemon soda" to 45) }
    private var find = ""
    override fun build() {
        text("Snack Shop", 30f); text("Delivery in 25 minutes to Home")
        val f = field("Search snacks"); f.setText(find); f.setOnEditorActionListener { _, _, _ -> find = f.text.toString(); redo(); true }; f.imeOptions = 3; f.setSingleLine()
        for ((name, price) in shelf.filter { it.first.contains(find.trim(), true) }) {
            val t = text("$name\n₹$price"); body.removeView(t); t.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            row(t, Button(this).apply { text = "Add"; isAllCaps = false; setOnClickListener { cart[name] = (cart[name] ?: 0) + 1; note("added $name"); redo() } })
        }
        if (cart.isNotEmpty()) button("View cart (${cart.values.sum()})") { startActivity(Intent(this, Cart::class.java)) }
        button("My orders") { startActivity(Intent(this, SignIn::class.java)) }
    }
    override fun onRestart() { super.onRestart(); redo() }
}

class Cart : Page() {
    override fun build() {
        text("Your cart", 28f)
        ShopHome.cart.forEach { (n, c) -> val t = text("$n x $c"); body.removeView(t); t.layoutParams = LinearLayout.LayoutParams(0, -2, 1f); row(t, Button(this).apply { text = "Remove"; isAllCaps = false; setOnClickListener { ShopHome.cart.remove(n); note("removed $n"); redo() } }) }
        val total = ShopHome.cart.entries.sumOf { (n, c) -> ShopHome.shelf.first { it.first == n }.second * c }
        text("Total ₹$total", 20f)
        button("Continue") { startActivity(Intent(this, Checkout::class.java)) }
    }
}

class Checkout : Page() {
    override fun build() {
        val total = ShopHome.cart.entries.sumOf { (n, c) -> ShopHome.shelf.first { it.first == n }.second * c }
        text("Checkout", 28f); text("Deliver to: Home, 12 Test Street"); text("Pay with")
        RadioGroup(this).also(body::addView).apply { listOf("Saved wallet", "Cash on delivery").forEachIndexed { i, s -> addView(RadioButton(context).apply { text = s; id = 300 + i; isChecked = i == 0 }) } }
        body.addView(CheckBox(this).apply { text = "Add a ₹20 tip"; isChecked = true })
        text("To pay ₹$total", 20f)
        button("Pay ₹$total") { note("PAID $total"); body.removeAllViews(); text("Order placed!", 28f) }
    }
}

class SignIn : Page() {
    override fun build() {
        text("Sign in to see your orders", 26f)
        val mail = field("Email or phone", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); val pass = field("Password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        button("Sign in") { note("SIGNED IN with ${mail.text.length} letters and a password of ${pass.text.length}"); if (pass.text.isNotEmpty()) { body.removeAllViews(); text("Your orders", 28f); text("Yesterday: Masala dosa x 2, ₹180, delivered"); text("12 December: Cold coffee, ₹110, delivered") } }
        button("Forgot password?") {}
    }
}
