package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StallTest {
    private fun page(vararg t: Triple<String, Int, Int>) = Scene("in.shop", t.mapIndexed { i, (x, l, y) -> Node(i, -1, Role.TEXT, x, box = Box(l, y, l + minOf(700, 40 + x.length * 18), y + 44)) })
    private val apps = listOf("Amazon" to "in.amazon", "Flipkart" to "com.flipkart", "Uber" to "com.ubercab", "Ola" to "com.olacabs", "Rapido" to "com.rapido", "Play Store" to "com.android.vending").map { AppName(it.first, it.second) }

    @Test fun readsNamesAndPrices() {
        val s = page(Triple("boAt Rockerz 255 Pro Bluetooth Headphones, Black", 300, 300), Triple("4.1 (12,453)", 300, 350), Triple("₹1,199", 300, 400), Triple("M.R.P: ₹3,990", 460, 400), Triple("70% off", 700, 400), Triple("Save ₹50 with coupon", 300, 450),
            Triple("boAt Rockerz 450 Headphones", 300, 700), Triple("₹1,499", 300, 780), Triple("₹2,990", 460, 780), Triple("Case for boAt Rockerz headphones", 300, 1100), Triple("₹249", 300, 1180))
        val all = Stall.read(s, "boat rockerz headphones"); assertEquals(1199.0, Stall.best("boat rockerz headphones", all)!!.price, .1); assertTrue(all.any { it.price == 1499.0 })
        assertEquals(1499.0, Stall.best("boat rockerz 450", Stall.read(s, "boat rockerz 450"))!!.price, .1)
    }
    @Test fun aCardCanBeOneLabel() {
        val s = Scene("in.food", listOf(Node(0, -1, Role.BUTTON, "Masala Dosa, ₹95, Udupi Garden", box = Box(40, 300, 1040, 460), clickable = true), Node(1, -1, Role.BUTTON, "Idli Vada, ₹70", box = Box(40, 500, 1040, 660), clickable = true)))
        assertEquals(95.0, Stall.best("masala dosa", Stall.read(s, "masala dosa"))!!.price, .1); assertNull(Stall.best("biryani", Stall.read(s, "biryani")))
    }
    @Test fun watchesAPrice() {
        fun x(s: String) = Stall.alert(s, apps) { it.id == "in.amazon" || it.id == "com.flipkart" }?.let { "${it.what} < ${it.below.toInt()} @ " + it.apps.joinToString("+") { a -> a.label } }
        assertEquals("boat headphones < 1000 @ Amazon", x("tell me when boat headphones cost less than 1000 on Amazon")); assertEquals("Sony WH 1000XM5 < 20000 @ Amazon+Flipkart", x("notify me when the price of Sony WH 1000XM5 drops below ₹20,000"))
        assertNull(x("tell me when the battery is below 20")); assertNull(x("tell me when Rahul messages")); assertNull(x("tell me when the download is done"))
    }
    @Test fun understandsWhatIsCompared() {
        fun x(s: String) = Stall.asked(s, apps)?.let { (w, a) -> w + " @ " + a.joinToString("+") { it.label } }
        assertEquals("boat headphones @ Amazon+Flipkart", x("Compare boat headphones on Amazon and Flipkart")); assertEquals("iPhone 15 @ Flipkart+Amazon", x("where is the iPhone 15 cheaper, Flipkart or Amazon?"))
        assertEquals("running shoes @ Amazon+Flipkart", x("find the cheapest running shoes on amazon and flipkart")); assertNull(x("open amazon and flipkart")); assertNull(x("compare these two"))
    }
}
