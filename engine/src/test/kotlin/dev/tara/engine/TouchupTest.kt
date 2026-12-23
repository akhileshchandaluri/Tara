package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What people say to change a picture, and what has to come of it. */
class TouchupTest {
    private fun on(vararg said: String): List<Dab> = said.fold(emptyList()) { d, s -> (Touchup.read(s, d) ?: error("Nothing came of “$s”")).dabs }
    private inline fun <reified T : Dab> only(vararg said: String): T = on(*said).single() as T

    @Test fun thingsGoWhereTheyBelong() {
        for ((say, want) in listOf(
            "put a crown on my head" to ("crown" to Place.HEAD), "add a santa hat" to ("santa hat" to Place.HEAD), "sunglasses laga do" to ("sunglasses" to Place.EYES), "chashma laga do mere ko" to ("sunglasses" to Place.EYES),
            "give me cat ears" to ("cat ears" to Place.HEAD), "a moustache would be funny" to ("moustache" to Place.LIP), "usme ek crown laga do" to ("crown" to Place.HEAD), "photo pe ek dil bana do" to ("heart" to Place.FACE),
            "put party hats on everyone" to ("party hat" to Place.HEAD), "paint a rainbow above us" to ("rainbow" to Place.SKY), "add a flower in my hair" to ("flower" to Place.EAR), "stick a heart in the corner" to ("heart" to Place.CORNER),
            "add a parrot on my shoulder" to ("🦜" to Place.SHOULDER), "draw a dragon next to me" to ("🐉" to Place.RIGHT), "put a halo over my head" to ("halo" to Place.ABOVE), "i want a cowboy hat" to ("cowboy hat" to Place.HEAD), "topi pettu" to ("hat" to Place.HEAD),
            "add an indian flag" to ("india flag" to Place.CORNER), "add a kiss mark on my cheek" to ("kiss" to Place.CHEEK), "draw snow" to ("snowflake" to Place.SNOW), "wear a graduation cap" to ("graduation cap" to Place.HEAD),
        )) { val s = on(say).filterIsInstance<Dab.Stick>().singleOrNull(); assertEquals(say, want, s?.what to s?.at) }
    }

    @Test fun severalThingsAtOnce() {
        assertEquals(listOf("crown", "sunglasses"), on("put a crown and sunglasses on me").map { (it as Dab.Stick).what })
        assertEquals(listOf("sunglasses"), on("put a hat on me", "remove the hat and give me sunglasses instead").map { (it as Dab.Stick).what })
        assertTrue(on("crop it to a square and make it vintage").let { it[0] is Dab.Crop && (it[1] as Dab.Tint).tone == Tone.OLD })
        assertEquals(6, only<Dab.Stick>("draw some hearts around my face").many)
        assertEquals(2, only<Dab.Stick>("add two stars").many)
    }

    @Test fun somethingIsAlwaysDrawn() { for (s in listOf("add some drawing to the picture", "add some drawing", "doodle something on it", "decorate it", "isme thoda sa design bana do", "put some stickers", "draw something cute on the photo", "add some art to it")) { val d = on(s); assertTrue(s, d.size >= 3 && d.all { it is Dab.Stick && it.pen }) } }

    @Test fun whatIsThereCanBeChanged() {
        assertTrue(only<Dab.Stick>("put a crown on my head", "make the crown bigger").grow > 1.2f)
        assertTrue(only<Dab.Stick>("put a crown on my head", "make it a bit smaller").grow < .95f)
        assertTrue(only<Dab.Stick>("add a hat", "move it a little to the left").x < 0)
        assertTrue(only<Dab.Stick>("add a hat", "move the hat up").y < 0)
        assertEquals(0xFFE8344A.toInt(), only<Dab.Stick>("add a hat", "make the hat red").ink)
        assertEquals("santa hat", only<Dab.Stick>("add a crown", "replace the crown with a santa hat").what)
        assertEquals("cap", only<Dab.Stick>("add a crown", "a cap instead of the crown").what)
        for (s in listOf("undo the last drawing", "remove the crown", "take it off", "i dont like the crown take it off", "no crown", "crown hata do", "get rid of the crown", "remove everything")) assertEquals(s, emptyList<Dab>(), on("put a crown on my head", s))
        assertEquals("the drawing goes as a whole", emptyList<Dab>(), on("add some drawing", "remove the drawing"))
        assertEquals(1, on("make it black and white", "add a hat", "remove the filter").size)
    }

    @Test fun looks() {
        for ((say, want) in listOf("make it black and white" to Tone.GREY, "isko black and white kar do" to Tone.GREY, "make it a bit brighter" to Tone.BRIGHT, "it is too dark" to Tone.BRIGHT, "warmer colours please" to Tone.WARM, "make it look vintage" to Tone.OLD, "blur everything behind me" to Tone.BLUR,
            "blur the background" to Tone.BLUR, "increase the contrast" to Tone.STRONG, "reduce the brightness" to Tone.DARK, "sharpen it" to Tone.SHARP, "make it more colourful" to Tone.VIVID, "smooth my skin" to Tone.SMOOTH, "thoda bright karo" to Tone.BRIGHT, "darken it a little" to Tone.DARK, "add a nice filter" to Tone.VIVID)) assertEquals(say, want, (on(say)[0] as Dab.Tint).tone)
        assertTrue(only<Dab.Tint>("make it a bit brighter").much < only<Dab.Tint>("make it much brighter").much)
    }

    @Test fun words() {
        for ((say, want) in listOf("write happy diwali on the photo" to "Happy diwali", "photo pe happy birthday likh do" to "Happy birthday", "add the text good vibes at the top" to "Good vibes", "write good morning everyone" to "Good morning everyone", "uspe good night likho" to "Good night")) assertEquals(say, want, only<Dab.Words>(say).text)
        assertEquals(Place.TOP, only<Dab.Words>("write good vibes at the top").at)
        assertEquals(Place.LOW_CORNER, only<Dab.Words>("put todays date in the corner").at)
        assertEquals("Rock and roll", (Touchup.read("write rock and roll on it", text = "rock and roll")!!.dabs.single() as Dab.Words).text)
        val both = Touchup.read("add a hat and write merry christmas on it", text = "merry christmas")!!.dabs
        assertTrue(both[0] is Dab.Stick && (both[1] as Dab.Words).text == "Merry christmas")
    }

    @Test fun thePictureAsAWhole() {
        assertTrue(only<Dab.Flip>("flip the image please") == Dab.Flip()); assertEquals(90, only<Dab.Turn>("rotate it once").by); assertEquals(0xFFFFFFFF.toInt(), only<Dab.Frame>("give the photo a white border").ink)
        assertTrue(only<Dab.Crop>("crop out the bottom").bottom < 1f)
    }

    /** Better to ask someone who can think than to do something else. */
    @Test fun whatItCantDoItSays() { for (s in listOf("remove the background", "make me look like a king", "remove the person behind me", "turn me into a cartoon", "change my shirt")) assertNull(s, Touchup.read(s)) }

    @Test fun everyStickerIsWhole() { for (s in Touchup.stickers.values) assertTrue(s.name, Sketch.read(s.art).isNotEmpty()); assertTrue(Touchup.stickers.size >= 44); assertNotNull(Sketch.read(Touchup.WHISKERS).firstOrNull()) }

    @Test fun nothingFallsOffThePicture() {
        val w = 1080f; val h = 1440f; val f = listOf(Face(540f, 520f, 150f, 6f))
        for (s in Touchup.stickers.values) for (n in listOf(1, 5)) for (faces in listOf(f, emptyList())) for (p in Touchup.spots(Dab.Stick(s.name, s.at, s.wide, n), faces, w, h)) assertTrue("${s.name} at ${p.x}, ${p.y}", p.x in 0f..w && p.y in -200f..h + 100 && p.wide > 10)
        val crown = Touchup.spots(Dab.Stick("crown", Place.HEAD, 2.5f), f, w, h).single(); assertTrue("over the eyes", crown.y < 520 - 150 && crown.wide > 300)
        assertEquals("one for everybody", 2, Touchup.spots(Dab.Stick("party hat", Place.HEAD, 1.7f), f + Face(200f, 600f, 120f), w, h).size)
    }
}
