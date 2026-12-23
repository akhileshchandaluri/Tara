package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ErrandTest {
    @Test fun knowsWhatIsWanted() {
        for ((s, a, t) in listOf(
            Triple("order a chicken biryani from swiggy", "Swiggy", "chicken biryani"), Triple("swiggy se ek chicken biryani order karo", "Swiggy", "chicken biryani"), Triple("buy me a phone charger amazon", "Amazon", "phone charger"),
            Triple("can you order one veg pizza under 300 on zomato", "Zomato", "veg pizza"), Triple("i want to buy running shoes from flipkart", "Flipkart", "running shoes"), Triple("get me the cheapest usb c cable on amazon please", "Amazon", "usb c cable"),
            Triple("order chicken biryani from paradise on swiggy", "Swiggy", "chicken biryani paradise"), Triple("swiggy lo oka masala dosa order chey", "Swiggy", "masala dosa"), Triple("order a paneer roll", "Swiggy", "paneer roll"), Triple("myntra se black jeans mangwa do", "Myntra", "black jeans"),
        )) assertEquals(s, t, Errand.thing(s, a))
        // These take somebody who looks and thinks.
        for (s in listOf("reorder my last order from swiggy", "buy it", "order the same again", "buy this one on amazon", "order a naan and a paneer butter masala from swiggy", "track my order on amazon", "order something")) assertNull(s, Errand.thing(s, if ("amazon" in s) "Amazon" else "Swiggy"))
    }
}
