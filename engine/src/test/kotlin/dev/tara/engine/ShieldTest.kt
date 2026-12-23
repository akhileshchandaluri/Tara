package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShieldTest {
    private fun h(s: String) = Shield().hide(s)

    @Test fun secretsNeverLeave() {
        val secret = mapOf(
            "Your OTP is 481920. Do not share it." to "481920", "481920 is your verification code" to "481920", "Use 4821 as your login code" to "4821", "G-583920 is your Google verification code" to "583920",
            "Your one-time password: 993 201" to "993 201", "UPI PIN 4821" to "4821", "Card 4111 1111 1111 1111 was charged" to "4111", "card 5500-0000-0000-0004" to "0004", "password: hunter2!" to "hunter2",
            "my pwd is Tr0ub4dor" to "Tr0ub4dor", "key fai_abcdefghijklmnop1234567890" to "abcdefghijklmnop", "sk-proj-abcdefghijklmnopqrstuvwx" to "abcdefghijkl", "A/c XX4821 credited" to "4821", "Account no. 123456789012 debited" to "123456789012",
            "Aadhaar 1234 5678 9012" to "5678", "PAN ABCDE1234F verified" to "ABCDE1234F", "cvv 123" to "123")
        for ((text, bad) in secret) { val out = h(text); assertFalse("$text -> $out", bad in out); assertTrue("$text -> $out", "[hidden" in out) }
    }

    @Test fun ordinaryTextIsLeftAlone() {
        for (s in listOf("Meeting at 4:30 in room 204", "Order #40291 arrives on 24 December 2026", "Rs 1,24,500 for 3 nights", "Flight 6E 2045 at gate 17", "The year 2026 was long", "Call me at 5", "IIT 1950 to 2020", "Total is 48192 rupees", "Version 12.4.1", "Pay ₹2499"))
            assertEquals(s, h(s))
    }

    @Test fun numbersAndAddressesGoOutAsNamesAndComeBack() {
        val s = Shield()
        val out = s.hide("Call Ravi on +91 98000 00001 or 98000 00002, mail ravi@example.com, pay ravi@okaxis")
        assertFalse(out, "98000" in out); assertFalse(out, "example.com" in out); assertFalse(out, "okaxis" in out)
        assertTrue(out, "[phone-1]" in out && "[phone-2]" in out && "[email-1]" in out && "[upi-1]" in out)
        assertEquals("call +91 98000 00001", s.reveal("call [phone-1]"))
        assertEquals("ravi@example.com", s.reveal("[Email-1]"))
        // The same number written another way is the same person.
        assertTrue("[phone-1]" in s.hide("his number is 9800000001"))
        assertEquals("[phone-9]", s.reveal("[phone-9]"))
    }

    @Test fun cardsAreCheckedBeforeTheyAreCalledCards() {
        assertTrue(Shield.luhn("4111111111111111")); assertFalse(Shield.luhn("4111111111111112"))
        assertFalse("hidden card" in h("Tracking 4111 1111 1111 1112"))
    }

    @Test fun staysQuickOnAWholeScreen() {
        val page = (1..400).joinToString("\n") { "Row $it: some ordinary text about a thing that costs ${it * 37} rupees and ships on ${it % 28 + 1} January" }
        h(page)
        val t = System.nanoTime(); repeat(20) { h(page) }
        val ms = (System.nanoTime() - t) / 20 / 1e6
        println("Hiding secrets on a full page: %.1f ms for %d characters".format(ms, page.length))
        assertTrue("$ms ms", ms < 80)
    }
}

/** What a model chooses only runs by itself when it could have been meant, or can do no harm. */
class SurpriseTest {
    @Test fun asksBeforeCuttingSomeoneOff() {
        val plane = Act.Toggle(Radio.AIRPLANE, Switch.ON); val wifi = Act.Toggle(Radio.WIFI, Switch.OFF); val quiet = Act.Quiet(Switch.ON); val silent = Act.Ringer(RingMode.SILENT)
        for ((a, s) in listOf(plane to "end private chat", plane to "close the door", wifi to "stop that nonsense", quiet to "open the red one", silent to "make it nicer", Act.Press(Key.LOCK) to "finish the story", Act.Forget("milk") to "tell me about milk", Act.Later(Moment(inSeconds = 60), listOf(plane)) to "in a minute we eat")) assertTrue("$a / $s", Guard.surprising(a, s))
        for ((a, s) in listOf(plane to "I'm about to board my flight", plane to "make me unreachable for an hour", wifi to "stop using the internet", wifi to "save some battery", quiet to "I'm in a meeting", silent to "the baby is sleeping", Act.Press(Key.LOCK) to "lock it", Act.Forget("milk") to "I bought the milk", Act.Toggle(Radio.WIFI, Switch.ON) to "whatever", Act.Torch(Switch.ON) to "it's too dark", Act.Brightness(Level(20)) to "my eyes hurt")) assertFalse("$a / $s", Guard.surprising(a, s))
    }

    @Test fun noticesPlansThatGoFurtherThanAsked() {
        for ((p, s) in listOf("delete all files in the Downloads folder" to "clean this up please", "leave the family group" to "stop the messages", "cancel the order" to "check my order", "find the photo and remove it" to "find that photo")) assertTrue("$p / $s", Guard.further(p, s))
        for ((p, s) in listOf("delete the last photo" to "get rid of my last photo", "clear the cart" to "empty my cart", "leave the group" to "leave this group", "find a sandwich, add it to the cart, stop before paying" to "order a sandwich", "cancel my 9 am alarm" to "cancel the alarm at nine")) assertFalse("$p / $s", Guard.further(p, s))
    }

    @Test fun tellsQuestionsFromRequests() {
        for (s in listOf("who wrote Emma", "and when was that written", "what's the capital of Peru", "is it going to rain", "how do magnets work", "tell me a joke", "explain recursion", "kya aaj chutti hai", "aur kab", "how far is the moon?", "can cats swim", "why")) assertTrue(s, Brain.asking(s))
        for (s in listOf("clean this up please", "make my screen warmer", "can you order a pizza?", "could you book a cab", "order a pizza", "do my laundry list", "end the meeting", "go away", "mujhe ghar le chalo", "would you hide this")) assertFalse(s, Brain.asking(s))
    }
}
