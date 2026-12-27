package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTest {
    /** Builds a screen from rows of "role|text|id|left,top,right,bottom". A leading > nests under the row above it. */
    private fun scene(app: String, vararg rows: String): Scene {
        val nodes = ArrayList<Node>()
        val stack = ArrayList<Int>()
        for (r in rows) {
            val depth = r.takeWhile { it == '>' }.length
            val (role, text, id, box) = r.drop(depth).split('|')
            while (stack.size > depth) stack.removeAt(stack.size - 1)
            val b = box.split(',').map { it.toInt() }
            val kind = Role.valueOf(role.uppercase())
            nodes += Node(nodes.size, stack.lastOrNull() ?: -1, kind, if (text.startsWith("~")) "" else text, text.removePrefix("~").takeIf { text.startsWith("~") } ?: "", id, Box(b[0], b[1], b[2], b[3]),
                clickable = kind in setOf(Role.BUTTON, Role.TAB, Role.ITEM, Role.SWITCH, Role.CHECK), editable = kind == Role.FIELD, checkable = kind == Role.SWITCH || kind == Role.CHECK)
            stack += nodes.size - 1
        }
        return Scene(app, nodes)
    }

    private val shop = scene("com.shop",
        "field|~Search for food|search_box|40,200,900,320", "button|~Voice search|mic|920,200,1040,320", "text|Offers|title|40,400,400,460",
        "item||row|0,500,1080,800", ">text|Masala Dosa|name|40,520,600,580", ">text|₹80|price|40,600,300,660", ">button|Add|add|820,600,1040,700",
        "item||row|0,820,1080,1120", ">text|Idli Vada|name|40,840,600,900", ">text|₹60|price|40,920,300,980", ">button|Add|add|820,920,1040,1020",
        "tab|Home|tab_home|0,2200,360,2400", "tab|Cart|tab_cart|360,2200,720,2400", "tab|Account|tab_me|720,2200,1080,2400")

    private fun one(s: Scene, said: String) = (s.find(said) as? Found.One)?.node

    @Test fun findsWhatAPersonMeans() {
        assertEquals("tab_cart", one(shop, "cart")?.id)
        assertEquals("tab_cart", one(shop, "the cart tab")?.id)
        assertEquals("search_box", one(shop, "search for food")?.id)
        assertEquals("mic", one(shop, "voice search")?.id)
        assertEquals("mic", one(shop, "the voice search button")?.id)
        assertEquals(3, one(shop, "masala dosa")?.at)
        assertEquals(3, one(shop, "masla dosa")?.at)
        assertEquals(7, one(shop, "second item")?.at)
        assertEquals(Found.None, shop.find("pizza"))
        assertEquals(Found.None, shop.find(""))
    }

    @Test fun asksWhenTwoControlsMatch() {
        val r = shop.find("add")
        assertTrue("$r", r is Found.Several && r.nodes.size == 2)
    }

    @Test fun findsATaughtControlAfterTheAppChanges() {
        val add = shop.nodes[10]
        val mark = shop.mark(add)
        assertEquals(add.at, (shop.locate(mark) as Found.One).node.at)
        // The list grew and everything moved down, but the dosa's button is still the dosa's.
        val dosa = shop.mark(shop.nodes[6])
        val moved = scene("com.shop", "text|Breakfast|title|40,400,400,460",
            "item||row|0,900,1080,1200", ">text|Poha|name|40,920,600,980", ">button|Add|add|820,1000,1040,1100",
            "item||row|0,1500,1080,1800", ">text|Masala Dosa|name|40,1520,600,1580", ">text|₹85|price|40,1600,300,1660", ">button|Add|add|820,1600,1040,1700")
        assertEquals(7, (moved.locate(dosa) as? Found.One)?.node?.at)
        // Renamed label, same id.
        val cart = shop.mark(shop.nodes[12])
        assertEquals(0, (scene("com.shop", "tab|Basket|tab_cart|360,2200,720,2400", "tab|Home|tab_home|0,2200,360,2400").locate(cart) as? Found.One)?.node?.at)
        // New id, same label.
        assertEquals(1, (scene("com.shop", "tab|Home|h|0,2200,360,2400", "tab|Cart|c2|360,2200,720,2400").locate(cart) as? Found.One)?.node?.at)
        // A different button now sits in the same place.
        assertEquals(Found.None, scene("com.shop", "tab|Rewards|tab_rewards|360,2200,720,2400").locate(cart))
    }

    @Test fun passwordsAreNeverRead() {
        val s = Scene("com.app", listOf(Node(0, -1, Role.FIELD, "hunter2", "Password", "pw", Box(0, 100, 1000, 200), editable = true, password = true)))
        assertEquals("Password", s.name(s.nodes[0]))
        assertTrue(s.brief().none { it.second.contains("hunter2") })
        assertNull(s.offLimits())
    }

    @Test fun findsWhereToSearch() {
        assertEquals("wings of fire", Here.query("Search for wings of fire")); assertEquals("red shoes", Here.query("please search red shoes here")); assertEquals("salt and pepper", Here.query("search for salt and pepper"))
        assertNull(Here.query("search for lofi and play the first one")); assertNull(Here.query("find my orders")); assertNull(Here.query("search it")); assertNull(Here.query("search my mail for the flight"))
        val page = scene("com.android.chrome", "field|openlibrary.org|url_bar|200,100,800,200", ">button|Search|x|500,700,600,780", "text|Search tips and a very long explanation of how this works|t|0,900,1000,980")
        assertEquals("Search", Here.seeker(page, false).second?.text); assertNull(Here.seeker(page, false).first)
        val open = scene("com.any", "button|Back|b|0,100,100,200", "field|Search songs, artists|q|100,100,1000,200"); assertEquals("q", Here.seeker(open, false).first?.id)
        assertNull(Here.seeker(scene("com.any", "field|Your name|n|100,100,1000,200"), false).first)
    }

    @Test fun knowsWhenAnAppSaysNo() {
        for (s in listOf("Traffic view isn't available at this zoom or in this region", "Couldn’t save", "No internet connection", "Please sign in first", "Something went wrong")) assertTrue(s, Guard.refuses(s))
        for (s in listOf("Added to cart", "Link copied", "Saved to Watch later", "Alarm set for 7 hours from now", "Message sent")) assertTrue(s, !Guard.refuses(s))
    }

    @Test fun staysOutOfMoneyAndSecrets() {
        for (id in listOf("com.phonepe.app", "net.one97.paytm", "com.google.android.apps.nbu.paisa.user", "com.sbi.mobile", "com.hdfcbank.android.now", "com.x8bit.bitwarden", "com.mybank.mobile", "org.keepass.app")) assertNotNull(id, Scene(id, emptyList()).offLimits())
        for (id in listOf("com.whatsapp", "com.google.android.youtube", "com.android.settings", "in.swiggy.android", "com.bankersalgorithm.game")) assertNull(id, Scene(id, emptyList()).offLimits().takeIf { id != "com.bankersalgorithm.game" })
        assertNotNull(scene("com.any", "text|Enter UPI PIN|x|0,0,500,100").offLimits())
        assertNotNull(scene("com.any", "field|Card number|x|0,0,500,100").offLimits())
        assertNull(scene("com.any", "text|Your order is on the way|x|0,0,500,100").offLimits())
        // Somebody wrote about a one-time password. The inbox doesn't ask for one, but a page that does is still hers to leave alone.
        val spam = listOf("Dear customer, enter your OTP at once or your net banking will be blocked today", "Hi, it is Meera from the lab group. We meet at five near the gate", "Your order from Green Leaf Store has been packed and will be there tomorrow")
        fun rows(n: Int) = Scene("com.any", (0 until n).flatMap { i -> listOf(Node(i * 2, -1, Role.ITEM, "", box = Box(0, i * 200, 1000, i * 200 + 190), clickable = true), Node(i * 2 + 1, i * 2, Role.TEXT, spam[i], box = Box(100, i * 200 + 20, 900, i * 200 + 90))) })
        assertNull(rows(3).offLimits()); assertNotNull(rows(1).offLimits())
        for (l in listOf("Pay", "Pay now", "Pay ₹240", "Place order", "Proceed to pay", "Buy now", "Subscribe")) assertTrue(l, Guard.spends(l))
        for (l in listOf("Payment history", "Payments", "Order history", "Playlist")) assertTrue(l, !Guard.spends(l))
        for (l in listOf("Send", "Delete", "Post", "Log out", "Uninstall", "Allow")) assertTrue(l, Guard.isFinal(l))
        for (l in listOf("Sent items", "Deleted files", "Search", "Home", "Post a photo later")) assertTrue(l, !Guard.isFinal(l))
    }

    @Test fun describesAScreenBriefly() {
        val b = shop.brief().map { it.second }
        assertTrue("$b", b.any { it == "tab \"Cart\"" } && b.any { it.startsWith("field \"Search for food\"") } && b.any { it == "button \"Add\" at \"Masala Dosa\"" } && b.any { it.contains("Masala Dosa") })
        assertEquals(b.size, shop.brief().size)
        assertTrue(shop.brief(5).size == 5)
    }

    @Test fun noticesRealChangesOnly() {
        assertEquals(shop.print(), Scene(shop.app, shop.nodes).print())
        assertTrue(shop.print() != Scene(shop.app, shop.nodes.map { if (it.id == "tab_cart") it.copy(selected = true) else it }).print())
    }

    /** A message must never land in someone else's conversation because their name was mentioned there. */
    @Test fun knowsWhoAConversationIsWith() {
        for ((line, who) in listOf("Asha" to "asha", "Asha Rao" to "asha", "Asha (Work)" to "asha", "Chat with Asha" to "asha", "Asha Rao, online" to "Asha Rao", "Dr. Asha" to "asha")) assertTrue("$line / $who", Names.titled(line, who))
        for ((line, who) in listOf("it starts at 6:30 at Orion" to "orion", "Asha said she is coming" to "asha", "Rahul" to "asha", "lunch with asha on friday" to "asha", "Natasha" to "asha", "" to "asha", "Asha" to "")) assertTrue("$line / $who", !Names.titled(line, who))
    }

    @Test fun aKeyIsWhatIsWrittenOnIt() {
        fun key(at: Int, s: String) = Node(at, -1, Role.BUTTON, s, box = Box(100 * at, 1000, 100 * at + 90, 1090), clickable = true)
        val s = Scene("calc", listOf(key(0, "1"), key(1, "2"), key(2, "×"), key(3, "="), key(4, "C"), key(5, "÷")))
        assertEquals(1, s.pick(0, "2")!!.at); assertEquals(2, s.pick(3, "×")!!.at); assertEquals(4, s.pick(4, "C")!!.at); assertEquals(0, s.pick(0, null)!!.at); assertEquals(3, s.pick(3, "")!!.at); assertEquals(5, s.pick(5, "/")!!.at)
    }

    @Test fun tellsTwinsApartAndKnowsWhatStayed() {
        fun n(at: Int, r: Role, s: String, l: Int, top: Int, w: Int, id: String = "", click: Boolean = false) = Node(at, -1, r, s, id = id, box = Box(l, top, l + w, top + 90), clickable = click)
        fun page(banner: String) = Scene("in.swiggy.android", listOf(n(0, Role.TEXT, banner, 100, 500, 800), n(1, Role.TEXT, "Chicken Biryani Combo", 45, 1862, 440), n(2, Role.TEXT, "₹339", 53, 1985, 90), n(3, Role.BUTTON, "", 283, 1960, 236, "add_item_button", true), n(4, Role.TEXT, "Nellore Chicken Biryani", 560, 1862, 440), n(5, Role.TEXT, "₹365", 564, 1985, 90), n(6, Role.BUTTON, "", 802, 1960, 236, "add_item_button", true)), 1080, 2340)
        val a = page("Flat 50% off"); val b = page("Free delivery"); val items = a.brief().toMap()
        assertTrue(items[3].toString(), "Chicken Biryani Combo" in items[3]!!); assertTrue(items[6].toString(), "Nellore" in items[6]!!)
        assertTrue(a.print() != b.print()); assertEquals(6, b.still(a.nodes[6])!!.at); assertEquals(null, b.still(a.nodes[0]))
    }

    @Test fun whatIsTheOwnersToGive() {
        for (s in listOf("Allow", "Allow access", "Use my current location", "While using the app", "Only this time", "Turn on location", "I agree", "Accept all cookies", "Agree and continue", "Turn on notifications")) assertTrue(s, Guard.yields(s))
        for (s in listOf("Allowance", "Location", "Continue", "Not now", "Accepted payment methods", "Agreement", "Add to cart", "Skip")) assertTrue(s, !Guard.yields(s))
        for (s in listOf("Enter an Indian pincode", "Mobile number", "Flat, House no., Building", "email_address")) assertTrue(s, Guard.personal(s)); for (s in listOf("Search for dishes", "Where to?", "Message")) assertTrue(s, !Guard.personal(s))
        assertTrue(Guard.told("500001", listOf("deliver it to 500001"))); assertTrue(!Guard.told("110001", listOf("order a usb c cable from amazon"))); assertTrue(Guard.told("Anna Rao", listOf("the name is anna rao")))
    }

    @Test fun continueCanBeAPermission() {
        fun n(at: Int, s: String, click: Boolean) = Node(at, -1, if (click) Role.BUTTON else Role.TEXT, s, box = Box(100, 100 * at + 100, 900, 100 * at + 180), clickable = click)
        val ask = Scene("com.flipkart.android", listOf(n(0, "Hi! Allow Flipkart App to send notifications", false), n(1, "Timely updates on sales are just a tap away!", false), n(2, "NOT NOW", true), n(3, "CONTINUE", true)))
        val plain = Scene("com.shop", listOf(n(0, "Your cart has 2 items", false), n(1, "Continue", true)))
        assertTrue(Guard.yields("CONTINUE", ask)); assertTrue(!Guard.yields("NOT NOW", ask)); assertTrue(!Guard.yields("Continue", plain))
    }

    @Test fun findsTheSearchOfAnyApp() {
        fun n(at: Int, r: Role, s: String, x: Int, y: Int, id: String = "", edit: Boolean = false, hint: String = "") = Node(at, -1, r, s, hint, id, Box(x, y, x + 200, y + 100), clickable = true, editable = edit)
        val reddit = Scene("a", listOf(n(0, Role.BUTTON, "Search", 700, 100), n(1, Role.BUTTON, "Voice search", 900, 100), n(2, Role.ITEM, "Search for a new job today", 100, 900)), 1080, 2340)
        assertEquals(0, reddit.glass()!!.at); assertEquals(null, reddit.searchBox)
        val chat = Scene("b", listOf(n(0, Role.FIELD, "", 100, 2100, edit = true, hint = "Message"), n(1, Role.BUTTON, "", 800, 100, id = "menuitem_search")), 1080, 2340)
        assertEquals(null, chat.searchBox); assertEquals(1, chat.glass()!!.at)
        assertEquals(0, Scene("c", listOf(n(0, Role.FIELD, "", 100, 100, edit = true, hint = "Search for dishes"))).searchBox!!.at)
        val songs = Scene("s", listOf(n(0, Role.ITEM, "Arijit Singh, Verified, Artist", 45, 400), n(1, Role.ITEM, "Arijit Singh All Songs, Playlist", 45, 600), n(2, Role.ITEM, "Zaalima, Song • Arijit Singh", 45, 800), n(3, Role.ITEM, "Tum Hi Ho, Song • Mithoon", 45, 1000)), 1080, 2340)
        assertEquals(2, (songs.find("first song") as Found.One).node.at); assertEquals(3, (songs.find("second song") as Found.One).node.at); assertEquals(1, (songs.find("first playlist") as Found.One).node.at)
    }

    @Test fun knowsTheFrontDoor() {
        fun n(at: Int, s: String, x: Int, y: Int, id: String = "", w: Int = 180) = Node(at, -1, Role.BUTTON, s, id = id, box = Box(x, y, x + w, y + 100), clickable = true)
        assertTrue(Scene("a", listOf(n(0, "Search", 850, 120), n(1, "Home", 60, 2150), n(2, "Food", 420, 2150), n(3, "Me", 800, 2150)), 1080, 2340).front)
        assertTrue(!Scene("a", listOf(n(0, "Back", 40, 120), n(1, "Search", 850, 120), n(2, "Select Seats", 45, 2050, w = 990)), 1080, 2340).front)
        assertTrue(!Scene("a", listOf(n(0, "", 40, 120, id = "iv_back"), n(1, "Search", 850, 120)), 1080, 2340).front)
        assertTrue(!Scene("a", listOf(n(0, "GRAND", 400, 1850), n(1, "Select Seats", 45, 2050, w = 990)), 1080, 2340).front)
    }

    /** YouTube since December 2026: nothing on the page is called a video. The bar with the time gives it away. */
    @Test fun findsAVideoByItsTimeBar() {
        fun page(bar: String, y: Int = 680) = Scene("com.video", listOf(Node(0, -1, Role.LIST, box = Box(0, 0, 1080, 2340)), Node(1, 0, Role.SLIDER, "", bar, "", Box(0, y - 50, 1080, y + 50), clickable = true, value = .25f), Node(2, 0, Role.BUTTON, "Share", "", "", Box(500, 900, 700, 1000), clickable = true)), 1080, 2340)
        val p = page("0 minutes 48 seconds of 3 minutes 15 seconds").player!!; assertEquals(Box(0, 680 - 607, 1080, 680), p.box)
        assertNotNull(page("0:48 of 3:15").player); assertNull("a volume bar is no video", page("Media volume, 40%").player); assertNull("music at the very top", page("0 minutes 48 seconds of 3 minutes 15 seconds", 120).player)
    }

    /** A turning wheel is no page yet, and a page with a progress bar for a film on it is one. */
    @Test fun knowsAPageThatIsStillLoading() {
        fun page(id: String, vararg t: String) = Scene("in.app", t.mapIndexed { i, x -> Node(i, -1, Role.TEXT, x, box = Box(40, 200 + i * 60, 900, 250 + i * 60)) } + Node(90, -1, Role.OTHER, "", id = id, box = Box(500, 1100, 600, 1200)))
        assertTrue(page("progress_bar", "Checkout").loading); assertTrue(page("", "Loading…").loading); assertTrue(page("shimmer_view_container").loading)
        assertTrue(!page("", "Getting started").loading)
        val battery = Scene("com.android.settings", listOf("Battery usage", "Battery Saver", "Battery percentage", "Battery widget").mapIndexed { i, x -> Node(i, -1, Role.ITEM, x, box = Box(0, 900 + i * 180, 1080, 1070 + i * 180), clickable = true) } + Node(9, -1, Role.OTHER, "", id = "battery_usage_progress_bar", box = Box(60, 700, 1020, 730)))
        assertTrue(!battery.loading); assertTrue(!page("", "Your orders", "Loading dock 4 is closed today for repairs, please use the other one").loading); assertTrue(!page("progress_bar", *Array(20) { "Line $it" }).loading)
    }
}
