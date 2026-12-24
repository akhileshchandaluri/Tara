package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideTest {
    private fun job(s: String) = Phone.reader.read(s).acts.singleOrNull() as? Act.Job

    @Test fun showsInsteadOfDoing() {
        for ((s, app) in listOf("show me how to turn on dark mode" to "Settings", "how do I change my ringtone" to "Settings", "teach me to connect to wifi" to "Settings", "can you show me how to send a photo in WhatsApp?" to "WhatsApp", "how can I make the text bigger" to "Settings", "guide me to book a ticket on BookMyShow step by step" to null, "walk me through changing my wallpaper" to "Settings", "show me how to block a number" to null, "how do i post a story on instagram" to "Instagram")) {
            val j = job(s); assertTrue("$s -> ${Phone.reader.read(s).acts}", j?.show == true); assertEquals(s, app, j!!.app)
        }
        assertEquals("Turn on dark mode", job("show me how to turn on dark mode, please")!!.goal.trimEnd(','))
    }

    @Test fun leavesOtherQuestionsAlone() {
        for (s in listOf("show me how to tie a tie", "how do I make dosa", "how to get to the airport", "how are you", "how much battery is left", "how can I learn guitar", "show me my photos", "how many people live in India", "turn on dark mode", "open whatsapp", "show me the way home"))
            assertTrue("$s -> ${Phone.reader.read(s).acts}", Phone.reader.read(s).acts.none { it is Act.Job && it.show })
    }
}
