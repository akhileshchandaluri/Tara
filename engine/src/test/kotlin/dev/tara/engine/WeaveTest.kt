package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The model that lives in the app, and what is made of its reading. */
class WeaveTest {
    private fun lines(f: String) = javaClass.getResource("/$f")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
    private val names = lines("appnames.txt").toSet()
    private val weave = Weave(Phone.lexicon, Phone.reader)
    private fun acts(s: String, hand: Boolean = false) = Phone.reader.read(s).let { r -> (weave.read(s, r, hand) ?: r).acts }

    /** The numbers were worked out on a computer when the model was trained. The phone's own arithmetic has to come to the same. */
    @Test fun countsLikeTheTraining() {
        val sense = Sense.own!!
        for (l in lines("same.txt")) {
            val (say, want) = l.split('\t'); val got = sense.read(say, names); val all = want.split(" ; ")
            assertEquals("$say: $got", all.map { it.substringBefore(' ') }, got.map { it.kind.name })
            for ((g, w) in got.zip(all)) assertTrue("$say: $got instead of $want", abs(g.sure - w.substringAfterLast(' ').toFloat()) < .02f)
        }
    }

    /** Things that are called like a switch and aren't one. A boarding pass once turned the network off. */
    @Test fun flipsNoSwitchForAThing() {
        for (s in listOf("show me my boarding pass screenshot", "show me my boarding pass", "find my flight ticket", "look for a wifi router", "show the wifi password photo", "what's my flight number", "find the location Ravi sent", "search for bluetooth headphones", "find a phone with a good battery")) assertTrue("$s: ${acts(s)}", acts(s).none { it is Act.Toggle })
        assertTrue(acts("I'm boarding now").single() is Act.Toggle); assertTrue(acts("kill the wifi").single() is Act.Toggle)
    }

    /** Sentences written before there was any text to train on. */
    @Test fun understandsWhatItNeverSaw() {
        val rows = lines("held.txt").map { l -> l.substringBefore(" => ") to l.substringAfter(" => ").split(" ; ").map { it.substringBefore(' ').uppercase() } }
        val people = "rahul priya neha kiran vikram arjun divya ravi ananya sneha".split(' ').toSet()
        // The sentences are older than the finer wishes she knows today, so an old name stands for all that came out of it.
        val same = mapOf("GIVE" to "MESSAGE MAIL REPLY", "FIND" to "NEAR INSIDE", "PLAY" to "MEDIA_PLAY", "FETCH" to "SCREENSHOT", "GET" to "INSIDE", "OPEN" to "SETTINGS", "PAUSE" to "MEDIA_PAUSE", "STOP" to "SLEEP", "RESUME" to "MEDIA_PLAY").mapValues { it.value.split(' ') }
        fun fits(w: String, k: String) = w == k || k in same[w].orEmpty() || (w == "DO" || w == "ASK") && k !in setOf("NONE", "STOP", "PAUSE", "RESUME")
        val wrong = rows.filter { (s, want) -> val got = Sense.own!!.read(s, names, people).map { it.kind.name }; got.size != want.size || !want.zip(got).all { (w, k) -> fits(w, k) } }
        println("Right: ${rows.size - wrong.size} of ${rows.size}"); assertTrue("${wrong.size} wrong: ${wrong.map { it.first }}", wrong.size <= rows.size / 6)
    }

    /** Sentences by another model that was only told the wish, in its own words. */
    @Test fun understandsStrangers() {
        val rows = lines("strangers.txt").map { it.substringBefore(" | ") to it.substringAfter(" | ") }; val people = "rahul priya neha kiran vikram arjun divya ravi ananya sneha".split(' ').toSet()
        // Asking for a wish in a roundabout way often brings a few more words along, and those may make a part of their own.
        val wrong = rows.filter { (k, s) -> Sense.own!!.read(s, names, people).let { p -> p.none { it.kind.name == k } } }
        println("Strangers: ${rows.size - wrong.size} of ${rows.size}"); assertTrue("${wrong.size} wrong: $wrong", wrong.size <= rows.size / 12)
    }

    /** What comes of the things people really say, from the first word to what is done. */
    @Test fun doesWhatPeopleMean() {
        val rows = lines("everyday.txt").map { it.substringBefore(" => ") to it.substringAfter(" => ") }
        val wrong = rows.mapNotNull { (s, want) -> val r = Phone.reader.read(s); val x = weave.read(s, r) ?: r; val got = x.gap?.let { "ASKS ${it.ask}" } ?: x.acts.joinToString(", "); if (got == want) null else "$s: $got instead of $want" }
        println("Everyday sentences: ${rows.size - wrong.size} of ${rows.size}\n${wrong.joinToString("\n")}"); assertTrue("${wrong.size} wrong: $wrong", wrong.size <= rows.size / 20)
    }

    /** Every sentence is another one, because what was read a moment ago is remembered. */
    @Test fun quickEnoughForAnyPhone() {
        val s = Sense.own!!; val rows = (lines("held.txt") + lines("phrases.txt")).map { it.substringBefore(" => ") }.filter { it.split(' ').size in 4..20 }.distinct()
        rows.take(200).forEach { s.read(it, names) }; val some = rows.drop(200).take(200); val t = System.nanoTime(); some.forEach { s.read(it, names) }; val ms = (System.nanoTime() - t) / 1e6 / some.size
        println("One sentence takes ${"%.1f".format(ms)} ms here"); assertTrue("$ms ms", ms < 120)
    }

    @Test fun oneSentenceSeveralApps() {
        val linkedin = "com.linkedin.android"; val insta = "com.instagram.android"; val wa = "com.whatsapp"
        assertEquals(listOf(Act.Snap(true), Act.Post("LinkedIn", linkedin)), acts("take a selfie of mine and post it on linkdin"))
        assertEquals(listOf(Act.Snap(true), Act.Post("LinkedIn", linkedin)), acts("Take a selfie and post it on LinkedIn"))
        assertEquals(listOf(Act.Snap(true), Act.Post("LinkedIn", linkedin)), acts("ek selfie le aur linkedin pe post kar de"))
        assertEquals(listOf(Act.Snap(true), Act.Post("Instagram", insta, spot = "story")), acts("click a selfie and put it on my instagram story"))
        assertEquals(listOf(Act.Snap(false), Act.Give("Rahul", "WhatsApp", wa)).toString().lowercase(), acts("take a photo of this and send it to rahul on whatsapp").toString().lowercase())
        assertEquals(listOf(Act.Snap(true), Act.Edit("draw a crown on it"), Act.Post("X", "com.twitter.android", "good morning")), acts("take a selfie, draw a crown on it and post it on x saying good morning"))
        assertEquals(listOf(Act.Snap(true), Act.Edit("make it black and white"), Act.Post("X", "com.twitter.android", "monday mood")), acts("take a selfie then make it black and white then post it on x saying monday mood"))
        assertEquals(listOf(Act.Fetch(Taken.SCREENSHOT), Act.Give("priya", "Telegram", "org.telegram.messenger")), acts("share my latest screenshot with priya on telegram"))
        assertEquals(listOf(Act.Fetch(), Act.Post("Instagram", insta)), acts("get the last photo i took and put it up on instagram"))
        assertEquals(listOf(Act.Fetch(Taken.CHOOSE), Act.Give("amma", "WhatsApp", wa)), acts("choose a photo from my gallery and send it to amma on whatsapp"))
        assertEquals(Act.Fetch(Taken.CHOOSE), acts("pick a photo from my gallery and post it on instagram").first())
        assertEquals(Act.Fetch(Taken.CHOOSE), acts("send a photo from my gallery to priya on whatsapp").first())
        assertEquals(Act.Fetch(Taken.LAST), acts("use my last photo and send it to amma on whatsapp").first())
        assertEquals(2, acts("take a selfie and send it to priya and rahul on whatsapp").count { it is Act.Give })
        assertEquals("the app is named, but it isn't here", Act.Post("Pinterest", null), acts("take a selfie and post it on pinterest").last())
    }

    @Test fun aSelfieIsTakenAndNotOnlyTheCameraOpened() {
        for (s in listOf("take a selfie", "Take a selfie of me", "click my photo", "ek selfie lo", "one selfie please")) assertEquals(s, listOf(Act.Snap(true)), acts(s))
        for (s in listOf("take a photo", "take a picture of this", "photo khicho")) assertEquals(s, listOf(Act.Snap(false)), acts(s))
        assertEquals("only the camera", "Camera", acts("open camera").single()::class.simpleName)
    }

    @Test fun withAPictureAtHand() {
        assertEquals(listOf(Act.Edit("add some drawing to the picture")), acts("add some drawing to the picture", true))
        assertEquals(listOf(Act.Post("LinkedIn", "com.linkedin.android")), acts("post it on linkedin", true))
        assertTrue(acts("send it to priya", true).single() is Act.Give)
        assertEquals("without one, the newest is meant", listOf(Act.Fetch(), Act.Edit("add some drawing to the picture")), acts("add some drawing to the picture"))
    }

    /** Long after a selfie, "it" is something else again. Only what is called a picture still is one. */
    @Test fun itIsOnlyThePictureWhileThatIsWhatPeopleTalkAbout() {
        fun later(s: String) = weave.read(s, Phone.reader.read(s), hand = false, held = true)
        for (s in listOf("make it bigger", "make it brighter", "delete it", "send it to priya", "make it full screen", "put it on speaker", "turn it up", "move it down")) assertTrue("$s became ${later(s)?.acts}", later(s)?.pictures != true)
        assertEquals(listOf(Act.Post("Instagram", "com.instagram.android")), later("post the picture on instagram")?.acts)
        assertEquals(listOf(Act.Edit("put a hat on the photo")), later("put a hat on the photo")?.acts)
    }

    /** What worked before has to stay as it was. */
    @Test fun everythingElseStaysAsTheRulesReadIt() {
        val rows = lines("phrases.txt").filter { " => " in it }.map { it.substringBefore(" => ") }
        val new = rows.mapNotNull { s -> val r = Phone.reader.read(s); weave.read(s, r)?.takeIf { w -> w.acts.none { it is Act.Snap } && w.acts != r.acts && r.acts.singleOrNull() !is Act.Ask }?.let { "$s: ${r.acts} became ${it.acts}" } }
        assertEquals(new.joinToString("\n"), 0, new.size)
        for (s in listOf("post a letter tomorrow", "send money to amma", "text priya i'm late", "draw a cat", "take me home", "take a screenshot", "play some music", "share my location with rahul", "what is a selfie")) { val r = Phone.reader.read(s); val w = weave.read(s, r); assertTrue("$s became ${w?.acts}", w == null || !w.pictures) }
    }

    @Test fun wordsInTheMiddleOfAJob() {
        val job = listOf(Act.Snap(true), Act.Post("LinkedIn", "com.linkedin.android"))
        fun aside(s: String, doing: List<Act> = job, hand: Boolean = true) = weave.aside(s, doing, hand)
        assertEquals(Aside.Change(listOf(Act.Edit("add some drawing to the picture"))), aside("add some drawing to the picture"))
        assertEquals(Aside.Change(listOf(Act.Edit("put a hat on me"))), aside("put a hat on me"))
        (aside("stop and open spotify") as Aside.Pause).let { assertEquals("Spotify", (it.then!!.acts.single() as Act.Open).app); assertTrue(!it.back) }
        (aside("wait first call amma") as Aside.Pause).let { assertTrue(it.then!!.acts.single() is Act.Call && it.back) }
        assertEquals(Aside.Pause(null, false), aside("hold on a second"))
        assertEquals(Aside.Resume, aside("continue with the post")); assertEquals(Aside.Stop, aside("cancel the whole thing"))
        (aside("no not linkedin put it on instagram") as Aside.Change).let { assertTrue(it.swap); assertEquals("Instagram", (it.acts.single() as Act.Post).app) }
        (aside("also send it to priya") as Aside.Change).let { assertTrue(!it.swap && it.acts.single() is Act.Give) }
        (aside("change the caption to feeling blessed") as Aside.Change).let { assertEquals("feeling blessed", (it.acts.single() as Act.Post).words) }
        (aside("use the back camera instead") as Aside.Change).let { assertEquals(Act.Snap(false), it.acts.single()) }
        assertNull("that is for whoever works in the app", aside("make it three tickets", listOf(Act.Job("book two tickets", "BookMyShow")), false))
        assertNotNull(aside("stop this and play some music", listOf(Act.Job("book two tickets", "BookMyShow")), false))
    }
}

class CameraAheadTest {
    /** The camera may open before the sentence is over, but only once it is certain which one. */
    @Test fun opensWhileSomebodyIsStillSpeaking() {
        for (s in listOf("take a selfie", "take a selfie and post", "please click a quick selfie", "click my photo", "take a picture of me", "ek selfie lo", "meri photo khicho", "can you take my picture and")) assertEquals(s, true, Early.camera(s))
        for (s in listOf("take a photo of this", "take a picture of the board", "take a photo and send", "click a pic of my dog")) assertEquals(s, false, Early.camera(s))
        for (s in listOf("take", "take a", "take a photo", "take a photo of", "take a photo of m", "take me home", "take a screenshot", "selfies are fun", "she took a selfie", "open the camera", "send a selfie to mom")) assertNull(s, Early.camera(s))
    }

    /** A name she has never heard must not end somebody's call. */
    @Test fun hangsUpOnlyWhenAskedTo() {
        val w = Weave(Phone.lexicon, Phone.reader)
        for (s in listOf("Call Rahal", "call Roht", "please call Bhuvan", "phone Zubin")) assertTrue("$s ${w.parts(s)}", w.parts(s).none { it.kind == Kind.HANGUP })
        for (s in listOf("hang up", "end the call", "cut the call", "disconnect this call")) assertTrue("$s ${w.parts(s)}", w.parts(s).any { it.kind == Kind.HANGUP })
    }
}
