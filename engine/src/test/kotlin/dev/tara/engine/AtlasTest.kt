package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AtlasTest {
    private fun page(vararg labels: String, tabs: List<String> = listOf("Home", "Categories", "You", "Cart")): Scene {
        val n = ArrayList<Node>(); for ((i, l) in labels.withIndex()) n += Node(n.size, -1, Role.BUTTON, l, box = Box(40, 200 + i * 110, 1040, 300 + i * 110), clickable = true)
        for ((i, l) in tabs.withIndex()) n += Node(n.size, -1, Role.TAB, l, box = Box(i * 270, 2200, i * 270 + 260, 2340), clickable = true); return Scene("in.shop", n)
    }
    private val home = page("Search in the shop", "Deals of the day", "Notifications, 3 new"); private val you = page("Your orders", "Buy again", "Account settings", "Your lists")
    private val account = page("Navigate up", "Login and security", "Your addresses", "Language settings", "Payment options", tabs = emptyList())
    private fun press(s: Scene, l: String) = s.nodes.first { s.name(it) == l }
    private val map = Atlas("in.shop").walk(home, press(home, "You"), you, 1).walk(you, press(you, "Account settings"), account, 2)

    @Test fun drawsItselfWhileSomebodyWalks() {
        assertEquals(3, map.rooms.size); assertEquals("you", map.path(map.where(home)!!.n, map.where(you)!!.n)!!.single().stem)
        assertEquals(listOf("you", "account settings"), map.path(map.where(home)!!.n, map.where(account)!!.n)!!.map { it.stem })
        // The same page with other numbers on it is the same page.
        assertEquals(map.where(home)!!.n, map.where(page("Search in the shop", "Deals of the day", "Notifications, 12 new"))!!.n)
    }

    /** The button isn't on the screen. She still knows which one it is and how to get there. */
    @Test fun seesTheWholeAppAtOnce() {
        val f = Finger.own!!; val w = map.find("Open my orders", home, f); assertNotNull(w); assertEquals("your orders", w!!.thing.stem); assertEquals(listOf("you"), w.steps.map { it.stem })
        val a = map.find("Show my addresses", home, f); assertNotNull(a); assertEquals(listOf("you", "account settings"), a!!.steps.map { it.stem })
        assertNull(map.find("Play some music", home, f))
    }

    @Test fun keepsQuietAboutPeopleAndContent() {
        val chats = Scene("in.chat", (0..6).map { Node(it, -1, Role.ITEM, listOf("Asha", "Ravi", "Mom", "Kiran", "Office", "Meera", "Dev")[it], box = Box(0, 200 + it * 180, 1080, 370 + it * 180), clickable = true) } + Node(7, -1, Role.BUTTON, "New chat", box = Box(900, 2000, 1040, 2140), clickable = true) + Node(8, -1, Role.BUTTON, "More options", box = Box(980, 60, 1060, 160), clickable = true))
        assertEquals(setOf("new chat", "more options"), Atlas.things(chats).map { it.stem }.toSet())
        assertTrue(Atlas.things(page("Asha Rao", "Settings"), person = { it == "asha rao" }).none { it.stem == "asha rao" })
    }

    /** A list of pages looks like a list of chats. But the makers of the app wrote only one of them. */
    @Test fun keepsWhatTheMakersWrote() {
        val own = setOf("orders", "wallet", "help centre", "about")
        fun rows(vararg t: String): Scene { val n = t.toList().mapIndexed { i, x -> Node(i, -1, Role.ITEM, x, box = Box(0, 200 + i * 180, 1080, 370 + i * 180), clickable = true) }; return Scene("in.app", n) }
        assertEquals(own, Atlas.things(rows("Orders", "Wallet", "Help centre", "About"), { it !in own }, true).map { it.stem }.toSet())
        assertTrue(Atlas.things(rows("Asha", "Ravi", "Mom", "Office"), { it !in own }, true).isEmpty())
    }

    /** While she only looks around, she touches nothing that does something. */
    @Test fun readsASmallMenu() {
        fun rows(left: Int, right: Int, vararg t: String) = Scene("app", t.flatMapIndexed { i, x -> listOf(Node(i * 2, -1, Role.OTHER, "", box = Box(left, 200 + i * 130, right, 330 + i * 130), clickable = true), Node(i * 2 + 1, i * 2, Role.TEXT, x, box = Box(left + 40, 230 + i * 130, right - 40, 300 + i * 130))) })
        val menu = rows(575, 1050, "Screen saver", "Settings", "Privacy policy", "Send feedback", "Help"); assertTrue(menu.menu); assertEquals(listOf("screen saver", "settings", "privacy policy", "send feedback", "help"), Atlas.things(menu).map { it.stem })
        // A list as wide as the page shows what is there today.
        val chats = rows(0, 1080, "Amma", "Rahul", "Cricket on Sunday", "Neha", "Work"); assertFalse(chats.menu); assertTrue(Atlas.things(chats).isEmpty())
    }
    @Test fun looksWithoutTouching() {
        for (x in listOf("open", "force stop", "uninstall", "archive", "log out", "place order", "add to cart", "follow", "delete account", "pay", "call", "send", "get started", "continue", "set up now", "screen saver", "import contacts", "mute notifications")) assertTrue(x, !Atlas.harmless(Door(x, role = Role.BUTTON)))
        for (x in listOf("your orders", "account settings", "categories", "help centre")) assertTrue(x, Atlas.harmless(Door(x, role = Role.BUTTON)))
        assertTrue(!Atlas.harmless(Door("dark theme", role = Role.SWITCH)))
        // Her first walk through the settings switched off the mobile data of a test phone. Never again.
        for (x in listOf("network internet", "t mobile data", "use data saver", "connected devices", "airplane mode", "security privacy", "system update", "reset options", "default apps")) assertTrue(x, !Atlas.harmless(Door(x, role = Role.ITEM), true))
        for (x in listOf("battery", "storage", "display touch", "sound vibration", "about phone", "notifications", "accessibility")) assertTrue(x, Atlas.harmless(Door(x, role = Role.ITEM), true))
        val s = Scene("com.android.settings", listOf(Node(0, -1, Role.ITEM, "Show previews", box = Box(0, 400, 1080, 560), clickable = true), Node(1, -1, Role.SWITCH, "", box = Box(900, 440, 1020, 520), checkable = true), Node(2, -1, Role.ITEM, "Battery usage", box = Box(0, 700, 1080, 860), clickable = true)))
        assertTrue(Atlas.touchy(s, s.nodes[0])); assertTrue(!Atlas.touchy(s, s.nodes[2]))
    }

    /** The app at the end of the sentence says where, and what is before it says what. */
    @Test fun openingSomethingInsideAnApp() {
        fun job(s: String) = Phone.reader.read(s).acts.singleOrNull() as? Act.Job
        for ((s, g) in listOf("open battery usage in settings" to "Open battery usage", "open notification history in settings" to "Open notification history")) { val j = job(s); assertEquals("$s ${Phone.reader.read(s).acts}", g, j?.goal); assertTrue(s, j?.id != null) }
        assertTrue(Phone.reader.read("open settings").acts.none { it is Act.Job }); assertTrue(Phone.reader.read("open youtube").acts.single() is Act.Open)
    }

    @Test fun knowsWhenSheIsToLookAround() {
        fun job(s: String) = Phone.reader.read(s).acts.singleOrNull() as? Act.Job
        for (s in listOf("get to know settings", "learn the settings app", "explore youtube", "get to know this app")) assertTrue("$s ${Phone.reader.read(s).acts}", job(s)?.roam == true)
        for (s in listOf("learn how I check my attendance", "learn spanish", "explore bangalore", "map to the airport", "show me how to turn on dark mode")) assertTrue(s, job(s)?.roam != true)
    }

    /** However somebody says that they want to show her something, she watches. */
    @Test fun watchesWhenSomebodyShowsHer() {
        fun name(s: String) = (Phone.reader.read(s).acts.singleOrNull() as? Act.Teach)?.name
        for (s in listOf("learn how I check my college attendance", "Tara, learn how I check my college attendance", "watch how I check my college attendance", "remember how I check my college attendance", "let me show you how I check my college attendance", "let me teach you how to check my college attendance"))
            assertEquals("$s ${Phone.reader.read(s.removePrefix("Tara, ")).acts}", "Check my college attendance", name(s.removePrefix("Tara, ")))
    }

    @Test fun forgetsAWayThatHasMoved() {
        val r = map.where(home)!!; var m = map; repeat(4) { m = m.lost(r.n, "you") }
        assertNull(m.path(r.n, map.where(you)!!.n))
    }
}
