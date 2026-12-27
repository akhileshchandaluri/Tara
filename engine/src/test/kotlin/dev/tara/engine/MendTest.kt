package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whoever says something twice wasn't understood the first time. In whatever app, and whatever it was about. */
class MendTest {
    private val r = Phone.reader; private val m = Meanings(Phone.lexicon, r, Weave(Phone.lexicon, r))
    private fun of(before: String, now: String, ms: Long = 2000, others: List<String> = emptyList(), asked: Boolean = false) = Mend.of(listOf(now), Mend.Wish(before, others, listOf(r.read(before).acts)), ms, { r.read(it) }, null, asked, Phone.lexicon::knows, typed = true)
    private fun text(before: String, now: String, ms: Long = 2000, others: List<String> = emptyList()) = (of(before, now, ms, others) as? Mend.Said.Again)?.text?.lowercase()

    @Test fun putsAWordWhereItBelongs() {
        val bad = """
            open chrome and play just | chess | open chrome and play chess
            order a veg burga from swiggy | burger | order a veg burger from swiggy
            navigate to cormangala | koramangala | navigate to koramangala
            open snapchat and scent a snap | send a snap | open snapchat and send a snap
            search for red choose on amazon | red shoes | search for red shoes on amazon
            turn on blue truth | bluetooth | turn on bluetooth
            play casaria on spotify | kesariya | play kesariya on spotify
            translate good morning to canada | kannada | translate good morning to kannada
            tell priya i will be laid | late | tell priya i will be late
            open you tuber | no, I said YouTube | open youtube
            call mom | no, I said papa | call papa
            set the volume to fifteen | no fifty | set the volume to fifty
            play some jazz | no i meant rock | play rock
            find a hotel in goa | I said hostel | find a hostel in goa
            translate this to hindi | to telugu | translate this to telugu
            search for funny cats | no, on youtube | search for funny cats on youtube
            remind me at seven to call papa | eight | remind me at eight to call papa
            remind me at seven to call papa | at eight | remind me at eight to call papa
            set an alarm for six fifteen | no, seven fifteen | set an alarm for seven fifteen
            order a pizza from zomato | from swiggy | order a pizza from swiggy
            search for both irrephones on flipkart | both earphones on flipkart | search for both earphones on flipkart
        """.trimIndent().lines().mapNotNull { l -> val (a, b, want) = l.split('|').map { it.trim() }; val got = text(a, b); if (got?.replace(" ", "") == want.lowercase().replace(" ", "")) null else "$a + $b -> $got, wanted $want" }
        assertTrue(bad.joinToString("\n", "\n"), bad.isEmpty())
    }

    @Test fun noticesThatTheMeaningWasWrong() {
        // She had the words. So it is what she did with them, and doing it again would be the same mistake.
        for ((a, b) in listOf("open instagram and search for cats" to "search for cats", "play believer" to "believer", "find my resume" to "find my resume", "open files and find my resume" to "my resume", "play believer" to "no, play believer", "take me to the library" to "I said the library", "open snapchat and send a snap" to "send a snap", "show me the news" to "the news")) {
            val s = of(a, b) as? Mend.Said.Again; assertTrue("$a + $b -> $s", s != null && s.heard && s.text.equals(a, true))
        }
        for (s in listOf("no", "wrong", "not that", "that's not what I said", "you got it wrong", "that is wrong", "no no no", "not what i wanted", "wrong app", "you misunderstood me", "i didn't ask for that", "nahi")) assertEquals(s, Mend.Said.Wrong, of("open chrome and play believer", s))
    }

    @Test fun leavesNewWishesAlone() {
        val wrong = listOf("open whatsapp" to "open youtube", "play believer" to "next", "play believer" to "louder", "open instagram" to "scroll down", "text rahul i am late" to "call amma", "what's the weather" to "what time is it", "turn on the torch" to "turn on the torch", "set an alarm for seven" to "set an alarm for eight",
            "open chrome" to "search for red shoes", "remind me to call mom" to "remind me to drink water", "open spotify" to "play something calm", "take a screenshot" to "share it with rahul", "open swiggy" to "order a dosa", "navigate to the airport" to "how long does it take", "open the camera" to "stop", "play believer" to "no thanks", "play believer" to "no problem", "add milk to my shopping list" to "add eggs to my shopping list", "volume up" to "volume up")
            .mapNotNull { (a, b) -> of(a, b)?.let { "$a + $b -> $it" } }
        assertTrue(wrong.joinToString("\n", "\n"), wrong.isEmpty())
        // A minute later the same word belongs to something new, unless they say "no" to it.
        assertNull(of("open chrome and play believer", "believer", 60_000)); assertNotEquals(null, of("open chrome and play believer", "no, I said believer", 60_000)); assertNull(of("open chrome and play believer", "no, I said believer", 200_000))
    }

    @Test fun knowsWhatExplainsWhat() {
        for ((a, b) in listOf("louder" to "make the music louder", "play some calm piano music" to "play calm piano music on youtube", "open the portal" to "open the college portal")) assertTrue("$a, $b", Mend.about(a, b))
        for ((a, b) in listOf("louder" to "turn off the torch", "play some calm piano music" to "open files and find my resume", "call mom" to "call papa", "open whatsapp" to "open youtube")) assertTrue("$a, $b", !Mend.about(a, b))
    }

    @Test fun hearsTheNo() {
        fun said(before: String, now: String) = Mend.of(listOf(now), Mend.Wish(before, emptyList(), listOf(r.read(before).acts)), 2000, { r.read(it) }, null, false, Phone.lexicon::knows)
        assertEquals("Open the calculator", (said("open the calendar", "Note the calculator") as? Mend.Said.Again)?.text); assertNull(said("open the calendar", "note that the rent is due on friday")); assertNull(said("play believer", "now play"))
    }

    @Test fun answersHerQuestion() { assertEquals("Open spotify and play rock", (of("open spotify and play rocket", "rock", asked = true) as Mend.Said.Again).text) }

    @Test fun neverDoesTheSameTwice() {
        for (s in listOf("open chrome and play kesariya", "play believer", "open instagram and search for cats", "find a good pizza place", "open files and find my resume", "open spotify and play something calm", "navigate to the airport", "open the college portal", "watch the india match", "play ludo", "search for shoes on amazon", "open chess")) {
            val tried = ArrayList<List<Act>>(); tried += r.read(s).acts; val seen = HashSet<String>(); seen += Mend.key(tried[0].last())
            repeat(3) { val next = m.of(s, tried).firstOrNull() ?: return@repeat; assertTrue("$s: ${next.acts} again", seen.add(Mend.key(next.acts.last()))); tried += next.acts }
            assertTrue("$s has only one meaning", tried.size > 1)
        }
    }

    @Test fun doesThingsInTheAppThatWasNamed() {
        fun job(s: String) = r.read(s).acts.singleOrNull() as? Act.Job
        for ((s, id) in listOf("open files and find my resume" to "com.google.android.documentsui", "open snapchat and send a snap" to "com.snapchat.android", "open calculator and add five and seven" to "com.google.android.calculator", "open duolingo and start my lesson" to "com.duolingo", "open truecaller and find this number" to "com.truecaller", "open notion and make a new page" to "notion.id")) assertEquals("$s: ${r.read(s).acts}", id, job(s)?.id)
        assertEquals(Act.Game("Chess", "com.android.chrome"), r.read("open chrome and play chess").acts.single()); assertEquals(Act.Game("Ludo", "com.android.chrome"), r.read("play ludo in chrome").acts.single()); assertEquals("com.android.chrome", job("open chrome and play kesariya")?.id)
        // What was right stays as it was.
        assertEquals(Act.Search("red shoes", Site.WEB), r.read("open chrome and search for red shoes").acts.last()); assertEquals(Act.Play("lofi", Site.YOUTUBE), r.read("open youtube and play lofi").acts.single()); assertEquals("com.spotify.music", (r.read("open spotify at 6 pm").acts.single() as Act.Later).acts.filterIsInstance<Act.Open>().single().id)
    }
}
