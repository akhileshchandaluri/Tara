package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideTest {
    private fun job(s: String) = Phone.reader.read(s).acts.singleOrNull() as? Act.Job

    @Test fun showsInsteadOfDoing() {
        for ((s, app) in listOf("how do I keep the screen on longer" to "Settings", "show me how to make the text bigger" to "Settings", "show me how to change the language" to "Settings", "how do I put a password on my phone" to "Settings", "how can I stop an app from sending notifications" to "Settings", "show me how to turn on dark mode" to "Settings", "how do I change my ringtone" to "Settings", "teach me to connect to wifi" to "Settings", "can you show me how to send a photo in WhatsApp?" to "WhatsApp", "how can I make the text bigger" to "Settings", "guide me to book a ticket on BookMyShow step by step" to null, "walk me through changing my wallpaper" to "Settings", "show me how to block a number" to "Phone", "how do i post a story on instagram" to "Instagram")) {
            val j = job(s); assertTrue("$s -> ${Phone.reader.read(s).acts}", j?.show == true); assertEquals(s, app, j!!.app)
        }
        assertEquals("Turn on dark mode", job("show me how to turn on dark mode, please")!!.goal.trimEnd(','))
    }

    /** Nobody says "in the contacts app". */
    @Test fun knowsWhereThingsLive() {
        val apps = listOf("Contacts" to "com.samsung.android.app.contacts", "Phone" to "com.samsung.android.dialer", "Clock" to "com.sec.android.app.clockpackage", "Gallery" to "com.sec.android.gallery3d", "Messages" to "com.google.android.apps.messaging", "My Files" to "com.sec.android.app.myfiles", "Camera" to "com.sec.android.app.camera").map { AppName(it.first, it.second) }
        for ((s, app) in listOf("add a new contact" to "Contacts", "block a number" to "Phone", "set an alarm" to "Clock", "crop a photo" to "Gallery", "find my downloads" to "My Files", "take a panorama" to "Camera")) assertEquals(s, app, Signpost.home(s, apps)?.label)
        assertEquals(null, Signpost.home("tie a tie", apps))
    }

    /** Two buttons fit about as well as each other. The one with the very word on it is meant. */
    @Test fun theVeryWordCounts() {
        assertEquals(1f, Here.word("Change my ringtone", "Phone ringtone, Flutey Phone"), 0f); assertEquals(0f, Here.word("Change my ringtone", "Dial pad tones"), 0f)
        assertEquals(.5f, Here.word("Turn on dark mode", "Dark theme"), 0f); assertEquals(1f, Here.word("Change the wallpapers", "Wallpaper & style"), 0f); assertEquals(0f, Here.word("Do it for me", "Anything"), 0f)
    }

    /** People say "text bigger", phones say "Font size", and every maker has other names for the pages. */
    @Test fun knowsWhatPhonesCallIt() {
        fun first(s: String, vararg rows: String) = Signpost.pick(s, Ways.scene(listOf("Search settings") + rows))
        first("make the text bigger", "Display & touch, Dark theme, font size, touch", "Accessibility, Display, interaction")!!.let { assertTrue(it.label, it.label.startsWith("Display")); assertTrue(!it.there) }
        first("make the text bigger", "Display size, Larger", "Font size and style, Default", "Screen zoom")!!.let { assertTrue(it.label, it.label.startsWith("Font size")); assertTrue(it.there) }
        first("keep the screen on longer", "Lock screen, Show all notification content", "Screen timeout, After 30 seconds of inactivity")!!.let { assertTrue(it.label, it.label.startsWith("Screen timeout") && it.there) }
        first("find my phone number", "About phone, Pixel", "Security & privacy, Find My Device")!!.let { assertTrue(it.label, it.label.startsWith("About")) }
        first("open battery widget", "Battery usage, View usage", "Battery Saver, Off", "Battery widget, Add to home screen")!!.let { assertTrue(it.label, it.label.startsWith("Battery widget")) }
        assertEquals(null, first("book two tickets", "Display", "Sound")); assertEquals(null, first("make the text bigger", "Volume", "Storage"))
    }

    @Test fun leavesOtherQuestionsAlone() {
        for (s in listOf("how do I learn a language", "show me how to say hello in another language", "how do I make my car faster", "how do I read faster", "how to fly a plane", "how do I get to the big screen cinema", "show me how to tie a tie", "how do I make dosa", "how to get to the airport", "how are you", "how much battery is left", "how can I learn guitar", "show me my photos", "how many people live in India", "turn on dark mode", "open whatsapp", "show me the way home"))
            assertTrue("$s -> ${Phone.reader.read(s).acts}", Phone.reader.read(s).acts.none { it is Act.Job && it.show })
    }
}
