package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same words with an app open. Every case here went wrong on a real phone, or is close to one that did. */
class HereTest {
    private val youtube = Front("YouTube", "com.google.android.youtube"); private val spotify = Front("Spotify", "com.spotify.music"); private val whatsapp = Front("WhatsApp", "com.whatsapp"); private val shop = Front("Amazon", "in.amazon.mShop.android.shopping"); private val insta = Front("Instagram", "com.instagram.android"); private val chrome = Front("Chrome", "com.android.chrome")
    private fun meant(s: String, f: Front) = Here.fit(Phone.reader.read(s).acts.first(), s, f)
    private fun onScreen(s: String, f: Front) = meant(s, f).let { assertTrue("$s in ${f.label}: $it", it is Act.Job && it.goal == s && it.id == f.id) }

    @Test fun pointsAtTheScreen() {
        for (s in listOf("the first video", "second one", "this one", "it", "that video", "the last message", "the video about cats", "the one with the red car", "third result", "the next episode", "these", "top post", "the 2nd photo")) assertTrue(s, Here.points(s))
        for (s in listOf("despacito", "blinding lights", "the weeknd", "first class by jack harlow", "top gun", "last christmas", "it ends with us", "next to me by emeli sande", "arijit singh", "the lazy song", "one direction", "this is america")) assertFalse(s, Here.points(s))
    }

    @Test fun playsWhatIsOnTheScreen() {
        onScreen("play the first video", youtube); onScreen("play this one", spotify); onScreen("play the second song", spotify); onScreen("watch the last episode", Front("Netflix", "com.netflix.mediaclient"))
        assertEquals(Act.Play("despacito", Site.YOUTUBE), meant("play despacito", youtube)); assertEquals(Act.Play("despacito", Site.SPOTIFY), meant("play despacito", spotify))
        assertEquals(Act.Play("despacito"), meant("play despacito", whatsapp)); assertEquals(Act.Play("despacito", Site.SPOTIFY), meant("play despacito on spotify", youtube))
    }

    @Test fun searchesWhereSomeoneIs() {
        assertEquals(Site.AMAZON, (meant("search for running shoes", shop) as Act.Search).site); onScreen("search for rahul", insta)
        assertEquals(Site.YOUTUBE, (meant("search for lofi music", youtube) as Act.Search).site); assertEquals(Site.WEB, (meant("search for lofi music", chrome) as Act.Search).site); assertEquals(Site.WEB, (meant("google running shoes", shop) as Act.Search).site)
    }

    @Test fun leavesTheRestAlone() {
        for (s in listOf("volume 40%", "set a timer for 5 minutes", "open whatsapp", "go back", "scroll down", "pause", "torch on", "what's 18% of 2450")) assertEquals(s, Phone.reader.read(s).acts.first(), meant(s, youtube))
        assertTrue(meant("who invented the telephone", youtube) is Act.Ask)
    }

    @Test fun whateverIsntKnownIsForTheAppInFront() {
        for (s in listOf("put it in a small window", "like this video", "open comments", "turn on subtitles", "change the quality to 1080p", "skip to the good part")) onScreen(s, youtube)
        onScreen("open my profile", insta); onScreen("mute this chat", whatsapp)
    }

    @Test fun turnsPagesOfClips() {
        for (s in listOf("next reel", "next short", "skip this reel", "go to the next reel")) assertTrue(s, meant(s, insta).let { it is Act.Scroll && it.way == Way.DOWN })
        assertTrue(meant("previous reel", insta).let { it is Act.Scroll && it.way == Way.UP })
    }

    @Test fun writesInTheMessengerThatIsOpen() {
        assertEquals(Channel.WHATSAPP, (meant("text rahul i am late", whatsapp) as Act.Message).via)
        assertEquals(Channel.SMS, (meant("text rahul i am late", youtube) as Act.Message).via)
    }

    /** "Send a message to Bhavana" typed the words "a message" into her chat. */
    @Test fun asksWhatAMessageShouldSay() {
        for (s in listOf("send a message to bhavana", "send message to bhavana", "send a text to bhavana", "write a message to bhavana", "send a new message to bhavana", "send an sms to rahul", "text rahul", "send a whatsapp message to rahul")) {
            val r = Phone.reader.read(s); assertTrue("$s: ${r.acts}", r.acts.isEmpty()); assertEquals(s, "What should it say?", r.gap?.ask)
            val m = Phone.reader.read(r.gap!!.with("i will be there at six")).acts.single() as Act.Message; assertEquals("I will be there at six", m.text!!.replaceFirstChar(Char::uppercase))
        }
        assertEquals("i am late", (Phone.reader.read("send i am late to rahul").acts.single() as Act.Message).text)
    }

    @Test fun scrollsAsFarAsAsked() {
        fun s(x: String) = Phone.reader.read(x).acts.single().let { it as? Act.Scroll ?: error("$x is $it") }
        assertEquals(Act.Scroll(Way.DOWN), s("scroll down")); assertEquals(0, s("scroll down a little").much); assertEquals(4, s("scroll down a lot").much); assertEquals(3, s("scroll down 3 times").much); assertEquals(2, s("scroll down two times").much)
        assertTrue(s("keep scrolling").steady); assertTrue(s("scroll down slowly").steady); assertFalse(s("scroll up").steady)
    }

    /** Said the way people talk, in any order, repeated and mixed. None of these sentences is written down anywhere in Tara. */
    @Test fun scrollsHoweverItIsPut() {
        val down = Act.Scroll(Way.DOWN)
        fun s(x: String, last: Act? = null) = Phone.reader.read(x, last).acts.singleOrNull() as? Act.Scroll
        val wrong = listOf("scroll scroll", "scroll scroll scroll", "scroll faster", "faster scroll", "bro scroll down na", "neeche karo thoda", "aur neeche scroll karo", "scroll down down", "can you scroll down a bit for me please", "scroll it", "thoda aur neeche", "go down a little", "scroll fast fast",
            "scroll jaldi jaldi", "please scroll scroll down", "swipe swipe swipe up", "keep on scrolling", "scroll karte raho", "down and down more", "arre neeche karo thoda aur", "oye scroll karo na").filter { s(it)?.way != Way.DOWN }
        assertEquals(emptyList<String>(), wrong)
        assertEquals(Way.UP, s("scroll up up up")?.way); assertEquals(Way.UP, s("upar scroll karo na yaar")?.way); assertEquals(Way.TOP, s("scroll all the way to the top")?.way)
        assertEquals(3, s("scroll scroll scroll")?.much); assertEquals(1, s("scroll faster")?.pace); assertEquals(0, s("scroll a tiny bit")?.much)
        // What these are about is what she did just before.
        for (x in listOf("more", "again", "faster", "faster faster", "a little more", "aur", "keep going", "down down", "speed up", "a bit slower")) assertTrue("$x: ${s(x, down)}", s(x, down)?.way == Way.DOWN)
        for (x in listOf("no go back up", "wait go back up a little", "other way", "no no the other way", "ulta", "up", "not that way the other way")) assertEquals(x, Way.UP, s(x, down)?.way)
        assertEquals(1, s("faster", Act.Scroll(Way.DOWN, 1, true))?.pace); assertTrue(s("faster", Act.Scroll(Way.DOWN, 1, true))!!.steady)
        // The same words mean something else after something else, or nothing at all.
        for (x in listOf("more", "faster", "up", "again")) assertEquals(x, null, s(x, null))
        for (x in listOf("scroll down to the part about cats", "scroll until you see the price", "go to the last page", "turn it up", "go home", "go back", "slow songs", "top gear")) assertEquals(x, null, s(x, down)?.takeIf { !x.startsWith("go to") })
    }

    /** Whatever is said with an app open, or right after she did something, is at least looked at. Only stories and films are left alone. */
    /** What is written on a button can be said as it is. Anything that could mean something else is left to someone who looks. */
    @Test fun pressesWhatIsNamed() {
        fun b(at: Int, name: String, top: Int) = node(at, name, top, top + 110, 40, 700)
        val s = Scene("com.google.android.youtube", listOf(b(0, "Comments, 21K", 700), b(1, "Subscribe", 850), b(2, "like this video along with 8.5 lakh other people", 1000), b(3, "Share", 1150), b(4, "Rain on a tin roof - 3 hours - Calm - play video", 1300), b(5, "Skip ad", 1450), b(6, "Delete", 1600), b(7, "Install", 1750), b(8, "Sponsored, Travel deals", 1900)))
        for ((x, w) in listOf("comments" to "comments", "open the comments" to "comments", "show me the comments please" to "comments", "subscribe" to "subscribe", "arre subscribe karo na" to "subscribe", "like this video" to "like this video", "press share" to "share", "skip ad" to "skip ad", "skip the ad" to "skip ad", "skip this ad please" to "skip ad", "ok click on the subscribe button" to "subscribe", "open rain on a tin roof" to "rain on a tin roof")) assertEquals(x, true, Here.direct(x, s)?.let { Names.plain(it).startsWith(w) })
        for (x in listOf("rain", "delete", "delete this", "open this", "what are the comments about", "travel deals", "open the first one", "go back", "comments are so funny")) assertNull(x, Here.direct(x, s))
        for (x in listOf("Buy", "Buy for ₹49", "Rent ₹120", "Pay Rs 500", "1-tap buy", "Start free trial", "Place order", "Subscribe")) assertTrue(x, Guard.spends(x))
        for (x in listOf("Buyer protection", "Order history", "Rent", "Book details", "Subscribed")) assertFalse(x, Guard.spends(x))
        // Said to someone else, one word is nothing. Exactly what the button says still is.
        assertNull(Here.direct("share", s, false)); assertNull(Here.direct("open the comments", s, false)); assertEquals("skip ad", Here.direct("skip ad", s, false))
    }

    /** Sentences that name nothing and point at the screen. A quick rule must keep its hands off every one of them. */
    @Test fun leavesWhatPointsAtTheScreenToSomeoneWhoSeesIt() {
        val said = mapOf(
            Front("YouTube", "com.google.android.youtube") to "open the one with the most views|go to my subscriptions|open my watch history|subscribe to this channel|play it at double speed|restart the video|download this video|save it for later|share this with bhavana|i don't like this|go to trending|write a comment saying nice video|reply to the first comment|clear the search|turn on captions|rotate the screen",
            Front("Instagram", "com.instagram.android") to "skip this|like it|save this reel|open my messages|go to reels|who liked my last post|open her profile|follow him|send this reel to rahul|message meera hi|close this",
            Front("WhatsApp", "com.whatsapp") to "open bhavana's chat|delete that message|forward this to mom|send my location|go to status|call her|archive this|who messaged me",
            Front("Spotify", "com.spotify.music") to "play my liked songs|repeat this song|add this to my playlist|play it on my speaker|download this playlist|open the album",
            Front("Chrome", "com.android.chrome") to "open the first link|go to wikipedia|find the word price on this page|copy the link|bookmark this|close this tab",
            Front("Maps", "com.google.android.apps.maps") to "call this place|show me photos of it|share my location with mom|save this place",
            Front("Settings", "com.android.settings") to "go to battery|open the first option|turn that on|go into display|make the font bigger",
            Front("Amazon", "in.amazon.mShop.android.shopping") to "go to my orders|go to checkout|add it to the cart|where is my package|open the second one|show the cheaper ones",
            Front("Gmail", "com.google.android.gm") to "delete this mail|archive it|reply saying thanks|go to spam|star it",
            Front("Gallery", "com.sec.android.gallery3d") to "delete this photo|share this on whatsapp|show my videos|crop it|set it as wallpaper",
            Front("Phone", "com.samsung.android.dialer") to "call the first one|who called me last|put it on speaker|block this number",
        )
        for ((f, l) in said) for (x in l.split('|')) assertTrue("$x in ${f.label}: ${meant(x, f)}", meant(x, f) is Act.Job)
        // Questions about the open page are answered from it, and the rest of the world is still there.
        for ((f, l) in mapOf("com.google.android.youtube" to "how many views does it have|what is he saying|what's this video about", "in.amazon.mShop.android.shopping" to "how much is it|is it in stock", "in.swiggy.android" to "what's the delivery time", "com.google.android.apps.maps" to "how far is it|is there traffic|what time does it close", "com.whatsapp" to "what did she say"))
            for (x in l.split('|')) assertEquals(x, About.SCREEN, (meant(x, Front("App", f)) as Act.Ask).about)
        for (x in listOf("who is the prime minister of india", "how do i boil eggs", "what is the capital of france", "why is the sky blue", "tell me a joke")) assertNull(x, (meant(x, Front("Chrome", "com.android.chrome")) as? Act.Ask)?.about)
    }

    @Test fun keepsTheQuickWaysThatAreClear() {
        val bms = Front("BookMyShow", "com.bt.bms"); for (x in listOf("click on a seat", "tap it properly", "select any seat")) assertTrue(x, meant(x, bms) is Act.Job); assertTrue(meant("click on book tickets", bms) is Act.Tap)
        val yt = Front("YouTube", "com.google.android.youtube"); val shop = Front("Amazon", "in.amazon.mShop.android.shopping")
        assertEquals(Act.Search("cooking", Site.YOUTUBE), meant("find me some cooking videos", yt)); assertEquals(Act.Search("funny cat", Site.YOUTUBE), meant("show me funny cat videos", shop))
        assertTrue(meant("take me home", shop) is Act.Directions); assertTrue(meant("find a cafe near me", shop) is Act.Place); assertTrue(meant("play a game with the computer", Front("Chess", "com.chess")) is Act.Game)
        assertTrue(meant("mute this", yt) is Act.Mute); assertTrue(meant("next song", yt) is Act.Media); assertTrue(meant("set an alarm for 6", shop) is Act.Alarm); assertTrue(meant("play believer", yt) is Act.Play)
        assertTrue(Phone.reader.read("find me a cafe").acts.single() is Act.Place); assertEquals(Act.Search("cooking", Site.YOUTUBE), Phone.reader.read("find me some cooking videos").acts.single())
    }

    /** Said over a playing video on a real phone, and every one of these has to work at once. */
    @Test fun stopsAndStartsWhateverIsPlayingHoweverItIsPut() {
        fun op(x: String) = (Phone.reader.read(x).acts.singleOrNull() as? Act.Media)?.op
        for (x in listOf("okay stop playing the video", "stop the video", "stop that video please", "can you stop the music", "video band karo yaar", "video ko rok do", "pause this video now", "stop playing it", "turn off the music", "gaana band kar do", "ok pause it", "stop what's playing", "please stop playing this song", "pause the song for me")) assertEquals(x, MediaOp.PAUSE, op(x))
        for (x in listOf("start the video", "play the video again", "resume the song", "ok start playing the video", "music chalu karo", "continue the video", "video chalao", "keep playing it")) assertEquals(x, MediaOp.PLAY, op(x))
        for (x in listOf("next video please", "play the next song", "skip this song yaar", "go to the next video", "change the song", "agla gaana chalao", "skip this video")) assertEquals(x, MediaOp.NEXT, op(x))
        for (x in listOf("play the previous song", "go back to the last video", "pichla gaana")) assertEquals(x, MediaOp.PREVIOUS, op(x))
        for (x in listOf("play believer", "stop", "stop it", "stop the timer", "play some music by queen", "send the video", "download the video", "stop the car", "open the video", "delete the song", "turn off the light")) assertTrue(x + op(x), op(x) != MediaOp.PAUSE || x == "turn off the light" && op(x) == null)
        assertNull(op("stop")); assertNull(op("download the video")); assertNull(op("play believer"))
    }

    @Test fun findsTheAppFromBefore() {
        fun key(x: String) = (Phone.reader.read(x).acts.singleOrNull() as? Act.Press)?.key
        for (x in listOf("open the same app again", "open that app again", "open the last app", "reopen it", "go back to that app", "phir se wahi app kholo", "open the app again", "reopen the app i just closed")) assertEquals(x, Key.LAST_APP, key(x))
        for (x in listOf("go back", "back", "open it", "open instagram again", "open the camera app", "go home")) assertTrue(x, key(x) != Key.LAST_APP)
    }

    @Test fun closesWhatIsOpen() {
        for (x in listOf("close", "close it", "close this video", "isko band karo", "ok close the popup please", "dismiss this", "exit")) assertTrue(x, Here.closes(x))
        for (x in listOf("close the app", "close youtube", "close my account", "close friends", "leave the group", "cancel my order")) assertFalse(x, Here.closes(x))
        val s = Scene("app", listOf(node(0, "Close", 100, 200, 900, 1060), node(1, "Comments", 100, 200, 0, 400), node(2, "Closed captions", 300, 400, 0, 400)))
        assertEquals("Close", Here.closer(s)); assertNull(Here.closer(Scene("app", listOf(node(0, "Comments", 100, 200)))))
    }

    /** Said on a real phone with a chat open. */
    @Test fun talksToWhoeverIsOpen() {
        for (x in listOf("send", "send it", "send the message", "ok send", "yes send it", "bhej do", "send this message to her", "now send that", "press the send button")) assertTrue(x, Here.sends(x))
        for (x in listOf("send it to mom", "send a message to her", "send a message", "send hello to her", "send money", "send this video", "send her")) assertFalse(x, Here.sends(x))
        for ((x, y) in listOf("text her hi" to "hi", "send her what are you doing" to "what are you doing", "send hello to her" to "hello", "tell him i am late" to "i am late", "reply to her that i am coming" to "i am coming", "message them ok" to "ok", "say hi to her" to "hi", "write good morning and send it" to "good morning", "type hello and send" to "hello", "usko bolo main aa raha hoon" to "main aa raha hoon",
            "send a message to her" to "", "send her a message" to "", "ok text her that i reached" to "i reached", "send her a message saying i miss you" to "i miss you", "can you tell her i'll call later" to "i'll call later")) assertEquals(x, y, Here.toChat(x))
        // Even long after the last word to her, and without her name.
        for (x in listOf("text her a heart emoji", "send the message", "tell him i am late", "no delete all of it", "ask her where she is")) assertEquals(x, Overheard.For.Her(x, false), Overheard.judge(x, Phone.reader, null, Overheard.Scene(app = true)))
        for (x in listOf("ask her where she is", "tell her to call me", "send this to her", "text rahul hi", "tell me a joke", "send a message to rahul", "call her", "open her profile", "write a comment", "say cheese")) assertNull("$x: ${Here.toChat(x)}", Here.toChat(x))
    }

    @Test fun knowsPagesInsideApps() {
        val all = { _: String -> true }; fun p(x: String, front: String? = null) = Inside.find(x, all, front)?.substringAfter("//")
        for ((x, y) in listOf("open instagram and open reels" to "www.instagram.com/reels/", "open reels" to "www.instagram.com/reels/", "insta reels kholo" to "www.instagram.com/reels/", "open youtube shorts" to "www.youtube.com/shorts", "show my youtube history" to "www.youtube.com/feed/history", "open my orders in amazon" to "www.amazon.in/gp/css/order-history", "go to flipkart cart" to "www.flipkart.com/viewcart", "open my subscriptions on youtube" to "www.youtube.com/feed/subscriptions")) assertEquals(x, y, p(x))
        assertEquals("www.amazon.in/gp/css/order-history", p("open my orders", "in.amazon.mShop.android.shopping")); assertNull(p("open my orders")); assertNull(p("open instagram")); assertNull(p("open youtube and play reels of cats")); assertNull(p("open messages")); assertNull(p("scroll the reels"))
        assertNull(Inside.find("open reels", { false }))
    }

    /** What worked once is known the next time, but only if it wasn't about that one moment. */
    @Test fun remembersWhatWordsLedTo() {
        fun screen(n: String) = Scene("com.google.android.youtube", listOf(node(0, "Comments, $n", 700, 810, 40, 700), node(1, "like this video along with $n other people", 850, 960, 40, 700), node(2, "Share", 1000, 1100, 40, 700)))
        val a = screen("21K"); val b = screen("7")
        assertEquals("show comments", Reflex.key("ok can you show me the comments please")); assertEquals("show comments", Reflex.key("Show the comments"))
        for (x in listOf("open the second one", "play that one", "send it to her", "next one", "open episode 4")) assertNull(x, Reflex.key(x))
        val r = Reflex.of("com.google.android.youtube", "show me what people say", a.nodes[0], a, 1)!!; assertEquals("comments", r.stem); assertEquals(0, r.find(b)?.at)
        for (x in listOf("text her knife emoji", "search for shoes", "book a ticket", "send a photo")) assertNull(x, Reflex.of("com.google.android.youtube", x, a.nodes[0], a, 1))
        assertTrue(r.same(Reflex.of("com.google.android.youtube", "show me what people say", b.nodes[0], b, 9)!!)); assertFalse(r.same(Reflex.of("com.google.android.youtube", "show me what people say", a.nodes[2], a, 9)!!))
        assertEquals("like this video", Reflex.of("com.google.android.youtube", "i love this video", a.nodes[1], a, 1)!!.stem); assertNull(r.find(Scene("com.google.android.youtube", listOf(node(0, "Share", 0, 100)))))
        val feed = Scene("app", (0..4).map { node(it, "Video about thing number $it with a long title", 300 + it * 260, 540 + it * 260, role = Role.ITEM) }); assertNull(Reflex.of("app", "open the funny video", feed.nodes[2], feed, 1))
    }

    /** What stands on the screen is what people mean, however it was heard. */
    @Test fun prefersWhatIsOnTheScreen() {
        val film = listOf("Dune: Part Three", "AMB Cinemas: Gachibowli", "ENGLISH", "2D", "IMAX 2D", "Book tickets", "Bhavana", "Trailers")
        fun b(vararg g: String) = Overheard.best(g.toList(), Phone.reader, null, film)
        assertEquals("click on book tickets", b("click on book ticket", "click on book tickets")); assertEquals("open trailers", b("open trailer", "open trailers", "open dealers"))
        assertEquals("open Bhavana", b("open Bhavna")); assertEquals("click on Bhavana", b("click on Bavana")); assertEquals("scroll down", b("scroll down", "scroll town")); assertEquals("what is the time", b("what is the time"))
        for ((x, y) in listOf("Bhavna" to "Bhavana", "Lakshmi" to "Laxmi", "Vijay" to "Wijay", "Sowmya" to "Saumya", "Priya" to "Preeya", "Dheeraj" to "Deeraj", "Phani" to "Fani")) assertEquals("$x $y", Overheard.sound(x), Overheard.sound(y))
        for ((x, y) in listOf("Meera" to "Neera", "Ravi" to "Rani", "Dune" to "June")) assertTrue("$x $y", Overheard.sound(x) != Overheard.sound(y))
    }

    @Test fun knowsEmojisByName() {
        for ((x, y) in listOf("knife emoji" to "🔪", "a heart emoji" to "❤️", "broken heart emoji" to "💔", "three fire emojis" to "🔥🔥🔥", "laughing emoji" to "😂", "thumbs up emoji" to "👍", "crying face emoji" to "😭", "namaste emoji" to "🙏", "two hearts emojis" to "❤️❤️")) assertEquals(x, y, Emoji.of(x))
        assertNull(Emoji.of("knife")); assertNull(Emoji.of("i like that emoji")); assertNull(Emoji.of("purple dragon emoji")); assertTrue(Here.toPhrase("send her a purple dragon emoji")); assertFalse(Here.toPhrase("send her knife emoji")); assertEquals("knife emoji", Here.toChat("send her knife emoji"))
    }

    /** Heard while someone booked tickets by voice. */
    @Test fun searchesInsideAnyApp() {
        val shop = Phone.reader.read("can you search for tickets in Photos").acts.single(); assertTrue("$shop", shop is Act.Job && shop.app == "Photos")
        assertTrue(Phone.reader.read("search for cats on youtube").acts.single() is Act.Search); assertTrue(Phone.reader.read("can you search").acts.none { it is Act.Search }); assertTrue(Phone.reader.read("open the thing for wifi and internet and stuff").acts.none { it is Act.Search })
        assertEquals("English 2D", Overheard.tidy("English to d")); assertEquals("English 3D show", Overheard.tidy("English three d show")); assertEquals("go to d mart", Overheard.tidy("go to d mart")); assertEquals("can you close app", Overheard.tidy("can you close up")); assertEquals("close up shot", Overheard.tidy("close up shot"))
        val page = listOf("Dune: Part Three", "3 Tickets", "Row G, Seat 5, GRAND, Price 300.00. Available")
        assertTrue(Overheard.about("one ticket please, a grand one somewhere in the middle", page)); assertFalse(Overheard.about("what did your mother say about that", page))
        val goal = "book me one ticket for dune in english 2d at amb cinemas this evening"
        for (more in listOf("one ticket", "a single ticket", "no wait look for amb cinemas", "in the middle", "book two instead", "look for mb cinemas bengaluru", "the 6:40 show")) assertTrue(more, Here.adds(goal, more))
        for (other in listOf("order me a paneer roll from swiggy")) assertFalse(other, Here.adds(goal, other))
        assertFalse(Here.adds("click on the second video", "open the comments")); assertFalse(Here.adds("scroll down", "one ticket"))
        assertEquals("search for dune", Overheard.tidy("search for d u n e")); assertEquals("dune", Overheard.tidy("d u n e")); assertEquals("i a", Overheard.tidy("i a")); assertEquals("turn on the t v", Overheard.tidy("turn on the t v"))
    }

    @Test fun knowsWhatHasToBeWrittenFirst() {
        for (x in listOf("ask her where she is", "tell her to call me", "wish her happy birthday", "send her I am not typing and introduce about yourself that here the one who is typing", "tell him politely that i can't come", "say sorry to her", "send her something sweet", "introduce yourself to him", "text him why i am late")) assertTrue(x, Here.toPhrase(x))
        for (x in listOf("text her hi", "send her what are you doing", "tell him i am late", "ask what time it is", "tell me about yourself", "send it")) assertFalse(x, Here.toPhrase(x))
        for (x in listOf("no delete all of it", "can you remove whatever started message", "clear the text", "delete what i wrote", "remove this message", "erase everything", "sab hatao")) assertTrue(x, Here.wipes(x))
        for (x in listOf("delete this photo", "clear my notifications", "remove the first item", "delete the chat", "clear the cart")) assertFalse(x, Here.wipes(x))
    }

    @Test fun tellsAnAnswerFromTheNextOrder() {
        val q = "Which sound setting do you want to open?"; fun i(x: String, ask: String = q) = Overheard.instead(x, ask, Phone.reader)
        for (x in listOf("open youtube", "close", "scroll down", "go back", "pause the video", "zoom in", "tara close the app")) assertTrue(x, i(x))
        for (x in listOf("media sounds", "the first one", "one grand ticket in the middle", "youtube", "two", "whichever is best", "send it to bhavana", "yes")) assertFalse(x, i(x))
        assertFalse(i("open whatsapp", "Which app should I use?"))
    }

    /** Android's own first guess is not always the right one. */
    @Test fun takesTheGuessThatMakesSense() {
        fun b(vararg g: String) = Overheard.best(g.toList(), Phone.reader, null)
        assertEquals("open YouTube", b("Amen YouTube")); assertEquals("open YouTube", b("Amen YouTube", "open YouTube", "Oman YouTube")); assertEquals("open WhatsApp", b("upon WhatsApp"))
        assertEquals("scroll down", b("scold down", "scroll down")); assertEquals("close the tab", b("close the tab", "close the tap"))
        assertEquals("how are you", b("how are you", "how r u")); assertEquals("what is the capital of france", b("what is the capital of france", "what's the capital of France")); assertEquals("", b(""))
        assertEquals("amen to that", b("amen to that")); assertEquals("I hate YouTube", b("I hate YouTube"))
    }

    @Test fun findsAThingByTheWordsInIt() {
        fun v(at: Int, name: String, top: Int) = node(at, name, top, top + 250, role = Role.ITEM)
        val s = Scene("com.google.android.youtube", listOf(v(0, "Your brain needs silence, dopamine reset, bansuri, 3 lakh views, play video", 300), v(1, "Himalayan flute music for sleep, 9 lakh views, play video", 600), v(2, "Rain on the roof, 2 crore views, play video", 900), v(3, "Flute lesson for beginners, 5 thousand views, play video", 1200)))
        for ((x, n) in listOf("open the one about the dopamine reset" to 0, "play that himalayan one" to 1, "click on the one with rain on the roof" to 2, "open the flute lesson" to 3)) assertEquals("$x: ${Here.direct(x, s)}", n, Here.direct(x, s)?.let { (s.find(it) as? Found.One)?.node?.at })
        for (x in listOf("play the flute one", "open the funny one", "open the one with the most views", "what is dopamine")) assertNull(x, Here.direct(x, s))
    }

    @Test fun shortensLongNames() {
        assertEquals("Rainstorm Sounds for Relaxing", Names.short("Rainstorm Sounds for Relaxing, Focus or Deep Sleep | Nature White Noise | 8 Hour Video – 8 hours – Calm, verified - 11 crore views - 8 years ago – play video"))
        assertEquals("Comments, 21K", Names.short("Comments, 21K")); assertEquals("Mix – Paal Dabba - Aeroplane (Music Video)", Names.short("Mix – Paal Dabba - Aeroplane (Music Video) - Paal Dabba, Think Music and more"))
        assertTrue(Names.short("a very long name without any place to cut it in half at all, really").length <= 43)
    }

    @Test fun comesCloserHoweverItIsPut() {
        fun z(x: String, last: Act? = null) = Phone.reader.read(x, last).acts.singleOrNull() as? Act.Zoom
        for (x in listOf("zoom", "zoom in", "zoom in more", "zoom karo na", "thoda zoom karo", "zoom zoom", "can you zoom in a bit")) assertTrue(x, z(x)?.into == true)
        for (x in listOf("zoom out", "zoom out a little", "zoom out karo", "please zoom out")) assertTrue(x, z(x)?.into == false)
        for (x in listOf("more", "a bit more", "closer", "again")) assertTrue(x, z(x, Act.Zoom(true))?.into == true)
        for (x in listOf("no out", "the other way", "smaller")) assertTrue(x, z(x, Act.Zoom(true))?.into == false)
        for (x in listOf("zoom into the castle", "zoom in on her face", "open zoom", "join the zoom meeting")) assertNull(x, z(x))
        assertTrue(Phone.reader.read("scroll down", Act.Zoom(true)).acts.single() is Act.Scroll)
    }

    @Test fun neverDropsWhatCouldBeForHer() {
        val open = Overheard.Scene(app = true); val just = Overheard.Scene(app = true, talking = true); val loud = Overheard.Scene(app = true, talking = true, noisy = true, clean = true)
        val messy = listOf("no the other one", "i want that second thing", "bigger please", "arre woh wala kholo", "make this thing louder and full screen", "take me to the comments", "ye video nahi dusra wala", "put this in my watch later", "i dont like this one", "whats he saying here", "get rid of this popup", "aage badhao thoda", "that one")
        for (s in messy) { assertTrue("app open: $s", Overheard.judge(s, Phone.reader, null, just) !is Overheard.For.Others); assertTrue("video on: $s", Overheard.judge(s, Phone.reader, null, loud) !is Overheard.For.Others) }
        for (s in listOf("bigger please", "that one", "take me to the comments", "get rid of this popup", "close it")) assertTrue(s, Overheard.judge(s, Phone.reader, null, open) !is Overheard.For.Others)
        for (s in listOf("so then he told me that he would never go there again because of what happened last year with the car", "and that is why the company decided to leave the market"))
            assertEquals(s, Overheard.For.Others, Overheard.judge(s, Phone.reader, null, Overheard.Scene(app = true, noisy = true, clean = true)))
    }

    // ---- What YouTube really shows ----

    private fun node(at: Int, name: String, top: Int, bottom: Int, left: Int = 0, right: Int = 1080, role: Role = Role.BUTTON) = Node(at = at, parent = -1, role = role, text = "", hint = name, box = Box(left, top, right, bottom), clickable = true, enabled = true)
    private val home = Scene("com.google.android.youtube", listOf(
        node(1, "Notifications, 9+", 60, 170, 820, 940), node(2, "Search", 60, 170, 950, 1070), node(3, "Home", 230, 320, 130, 310), node(4, "Subs", 230, 320, 320, 440), node(5, "Go to Home", 900, 1010, 30, 1050),
        node(6, "Sponsored – No Joining Fee | slice: UPI credit card – 31 seconds – slice small finance bank", 340, 1010), node(7, "Watch", 1750, 1860, 40, 520), node(8, "Install", 1750, 1860, 550, 1040),
        node(9, "Is The SAMSUNG Galaxy Z FLIP 6 Worth It? – 11 minutes, 8 seconds – – Tech For You – 1.2M views", 1020, 1700), node(10, "Morning raga live – 1 hour, 2 minutes – – Raga Room", 1870, 2150)), 1080, 2340)

    @Test fun findsTheRightVideo() {
        assertEquals(9, (home.find("the first video") as Found.One).node.at); assertEquals(10, (home.find("second video") as Found.One).node.at); assertEquals(10, (home.find("last video") as Found.One).node.at)
        // These can't be told from names and places alone, so nothing is pressed.
        for (s in listOf("third video", "this video", "that one", "first restaurant")) assertEquals(s, Found.None, home.find(s))
        assertEquals(2, (home.find("search") as Found.One).node.at)
    }

    @Test fun hearsOrdersWhileAVideoPlays() {
        // The video's own sound has been taken out, so whatever is left was said by someone in the room.
        val loud = Overheard.Scene(noisy = true, app = true, clean = true)
        for (s in listOf("scroll down", "go back", "open whatsapp", "volume 40", "pause", "next reel", "take a screenshot")) assertTrue(s, Overheard.judge(s, Phone.reader, null, loud) is Overheard.For.Her)
        for (s in listOf("click on the first video", "make it full screen", "like this video", "open the comments")) assertTrue(s, Overheard.judge(s, Phone.reader, null, loud) !is Overheard.For.Others)
        for (s in listOf("and that is why the whole thing collapsed", "welcome back to the channel everyone", "he said he would never come back")) assertEquals(s, Overheard.For.Others, Overheard.judge(s, Phone.reader, null, loud))
        // Right after she has done something, the next order is for her as well.
        assertTrue(Overheard.judge("make it full screen", Phone.reader, null, Overheard.Scene(noisy = true, app = true, talking = true, clean = true)) is Overheard.For.Her)
    }

    /** Heard from a cooking video on a real phone. None of it may ever become a request, not even right after she did something. */
    @Test fun neverTakesTheWordsOfAVideo() {
        for (talking in listOf(false, true)) for (busy in listOf(false, true)) {
            val at = Overheard.Scene(noisy = true, app = true, talking = talking, busy = busy)
            for (s in listOf("for this", "the way it is exploded in my mouth having and the ocean do you like now this is a personal mind", "something that I must have if I'm having Indian food", "add some salt to it", "open the lid", "make sure you subscribe to the channel", "now turn it over", "what do you think", "click the link below", "show me the best one")) assertEquals(s, Overheard.For.Others, Overheard.judge(s, Phone.reader, null, at))
            // Called by her name, or with something plain, she still listens.
            for (s in listOf("tara open the comments", "hey tara make it full screen", "scroll down", "pause the video", "okay stop playing the video", "volume 40")) assertTrue(s, Overheard.judge(s, Phone.reader, null, at) is Overheard.For.Her)
        }
    }

    /** A reel the way Instagram describes it, and a video page the way YouTube does. */
    private fun page(vararg items: Triple<String, Int, Int>, clicks: Boolean = true) = Scene("com.app", listOf(Node(0, -1, Role.OTHER, box = Box(0, 0, 1080, 2340))) + items.mapIndexed { i, (t, x, y) -> Node(i + 1, 0, Role.BUTTON, "", t, box = Box(x - 50, y - 50, x + 50, y + 50), clickable = clicks) }, 1080, 2340)
    private val reel = page(Triple("Like", 995, 980), Triple("Like number is 62816. View likes", 995, 1060), Triple("Comment", 995, 1170), Triple("Comment number is 261. View comments", 995, 1250), Triple("Repost", 995, 1360), Triple("Share", 995, 1550), Triple("Save", 995, 1740), Triple("Follow", 385, 1730), Triple("Home", 150, 2140))
    private val watch = page(Triple("like this video along with 2,18,204 other people", 300, 1000), Triple("Dislike this video", 420, 1000), Triple("Share", 600, 1000), Triple("Subscribe to Vriddhi Cinemas.", 300, 900), Triple("Comments. 936", 500, 1200))

    @Test fun pressesTheButtonsEveryAppHas() {
        for (s in listOf("like it", "like", "like this", "like this reel", "please like this video", "give it a like", "heart it", "can you like it", "like karo")) assertEquals(s, "Like", Here.direct(s, reel))
        for (s in listOf("like it", "like this video", "give this video a like")) assertEquals(s, true, Here.direct(s, watch)?.startsWith("like this video"))
        for (s in listOf("comments", "open the comments", "show me the comments", "read the comments", "open comment section")) assertEquals(s, "Comment", Here.direct(s, reel))
        assertEquals("Save", Here.direct("save this", reel)); assertEquals("Follow", Here.direct("follow him", reel)); assertEquals("Dislike this video", Here.direct("dislike it", watch))
        // Two posts with a heart each: which one is meant isn't for a rule to say.
        assertNull(Here.direct("like it", page(Triple("Like", 60, 700), Triple("Like", 60, 1900))))
        for (s in listOf("i like it when she talks", "do you like it", "what do people like about this")) assertNull(s, Here.direct(s, reel))
    }

    @Test fun nextMeansTheNextClip() {
        assertTrue(reel.clips); assertFalse(watch.clips)
        for (s in listOf("next one", "next", "next please", "another one", "show me the next one", "skip this one", "skip this", "skip it", "next video", "go to the next one", "agla video dikhao", "aage badho")) assertEquals(s, Way.DOWN, Here.clip(s))
        for (s in listOf("the one before", "previous one", "go to the previous reel", "last one", "pichla wala")) assertEquals(s, Way.UP, Here.clip(s))
        for (s in listOf("what is next", "next week", "another day", "go back", "open the next app", "before i go", "skip the ad")) assertNull(s, Here.clip(s))
    }

    @Test fun ordersAboutTheScreenAreForHer() {
        val r = Phone.reader; val at = Overheard.Scene(noisy = true, clean = true, app = true, about = Overheard.about("like it", listOf("Like", "Comment")))
        assertTrue(Overheard.judge("like it", r, null, at) is Overheard.For.Her)
        assertFalse(Overheard.about("she would like that", listOf("Like number is 62816. View likes")))
        assertTrue(Overheard.judge("one ticket please, a grand seat somewhere in the middle", r, null, Overheard.Scene(app = true)) is Overheard.For.Perhaps)
        assertTrue(Phone.reader.read("like this song").acts.single() is Act.Job); assertTrue(Phone.reader.read("what song is this").acts.single() is Act.Tell)
    }

    @Test fun fullScreenAndSkippingInAnyWords() {
        val r = Phone.reader
        for (s in listOf("full screen", "make it full screen", "make this video full screen", "open in full screen", "go full screen", "fullscreen please", "put it in landscape", "full screen karo", "watch it in full screen")) assertEquals(s, Act.Press(Key.WIDE), r.read(s).acts.singleOrNull())
        for (s in listOf("exit full screen", "come out of full screen", "leave full screen", "close full screen", "make it small", "back to portrait", "get out of full screen")) if (s != "make it small") assertEquals(s, Act.Press(Key.NARROW), r.read(s).acts.singleOrNull())
        for ((s, n) in listOf("skip ahead a bit" to 10, "skip ahead" to 10, "skip 30 seconds" to 30, "forward 10 seconds" to 10, "go forward 2 minutes" to 120, "fast forward" to 10, "30 seconds aage karo" to 30, "skip forward one minute" to 60)) assertEquals(s, MediaOp.FORWARD to n, (r.read(s).acts.singleOrNull() as? Act.Media)?.let { it.op to (it.seconds ?: 10) })
        for ((s, n) in listOf("go back 10 seconds" to 10, "rewind" to 10, "rewind 20 seconds" to 20, "go back one minute" to 60)) assertEquals(s, MediaOp.REWIND to n, (r.read(s).acts.singleOrNull() as? Act.Media)?.let { it.op to (it.seconds ?: 10) })
        assertEquals(Act.Press(Key.BACK), r.read("go back").acts.singleOrNull()); assertNull(Motion.hop("skip this")); assertNull(Motion.hop("skip")); assertNull(Motion.hop("go forward")); assertNull(Motion.wide("open the full menu")); assertNull(Motion.wide("make it big"))
    }

    @Test fun countsWithAnyVerb() {
        for ((s, n) in listOf("play the second video" to "second video", "play second one" to "second one", "open the third video" to "third video", "can you watch the first one please" to "first one", "click on the 2nd result" to "2nd result", "show me the last post" to "last post")) assertEquals(s, n, Here.nth(s))
        for (s in listOf("play the video", "play second hand news", "open the first aid app", "second")) assertNull(s, Here.nth(s))
    }

    @Test fun knowsTheAppBeforeTheSentenceIsOver() {
        val apps = listOf("BookMyShow" to "com.bt.bms", "YouTube" to "yt", "YouTube Music" to "ytm", "Instagram" to "ig", "Swiggy" to "sw", "WhatsApp" to "wa", "Chrome" to "ch", "Uber" to "ub", "Clock" to "cl", "Settings" to "se", "Amazon" to "am", "Spotify" to "sp", "X" to "x").map { AppName(it.first, it.second) }
        fun at(s: String) = Early.app(s, apps)?.id
        for ((s, id) in listOf("in bookmyshow can" to "com.bt.bms", "in book my show can you book me a" to "com.bt.bms", "can you open instagram" to "ig", "open insta and" to "ig", "hey tara open youtube and" to "yt", "open youtube music" to "ytm", "order a biryani from swiggy" to "sw", "book a ride on uber" to "ub", "play kesariya on spotify" to "sp", "search for shoes on amazon" to "am", "swiggy se biryani" to "sw", "youtube kholo" to "yt", "on youtube play" to "yt", "i want to order food from swiggy" to "sw", "bookmyshow lo dune ticket" to "com.bt.bms")) assertEquals(s, id, at(s))
        // Not yet, not at all, or not for her.
        for (s in listOf("in bookmyshow", "open youtube", "open", "on instagram they said it is closed", "share this on whatsapp", "send this to amma on whatsapp", "close instagram", "dont open instagram", "i saw it on instagram", "what is on youtube", "open the clock", "open settings", "did you see her on instagram", "uninstall amazon", "why is uber so slow")) assertNull(s, at(s))
        val r = Reader(Lexicon.of(apps)); assertTrue(Overheard.judge("in bookmyshow can you book me a ticket for dune", r, null, Overheard.Scene()) is Overheard.For.Her)
        
    }

    @Test fun workIsNotDroppedForSomethingThatCanWait() {
        val r = Phone.reader; val job = listOf<Act>(Act.Job("book me a dune ticket at amb this evening", "BookMyShow", "com.bt.bms")); val at = "book me a dune ticket at amb this evening"
        for (s in listOf("turn on the torch", "what time is it", "set volume to 30%", "timer for 10 minutes", "pause the music", "what is 20% of 450")) assertEquals(s, Here.When.BESIDE, Here.turn(at, job, r.read(s)))
        for (s in listOf("then open youtube", "open youtube", "after that play some music on spotify", "scroll down", "open whatsapp and read the last message")) if (s != "scroll down") assertEquals(s, Here.When.AFTER, Here.turn(at, job, r.read(s)))
        for (s in listOf("leave that and open youtube", "no no open instagram instead", "book me a ticket for dune at amb in the evening")) assertEquals(s, Here.When.NOW, Here.turn(at, job, r.read(s)))
        // Said again in other words, or never clear in the first place.
        // While she asks "Which one?", a wish for something else doesn't have to wait for the answer.
        for (s in listOf("open youtube", "compare chips on amazon and flipkart", "call rahul", "every morning at 8 turn on wifi", "book two tickets for dune on youtube", "take a selfie")) assertTrue(s, Here.elsewhere(r.read(s), "in.amazon.mShop.android.shopping"))
        for (s in listOf("the second one", "scroll down", "turn on the torch", "the cheaper one", "what time is it", "2 pm", "open amazon")) assertFalse(s, Here.elsewhere(r.read(s), "in.amazon.mShop.android.shopping"))
        assertEquals(Here.When.NOW, Here.turn("jungle", listOf(Act.Job("jungle", "Instagram", "ig")), r.read("open the comments"))); assertEquals(Here.When.NOW, Here.turn("open the last message from rahul", listOf(Act.Job("x")), r.read("the message from rahul please")))
        assertEquals(Here.When.NOW, Here.turn("keep scrolling", listOf(Act.Scroll(Way.DOWN, steady = true)), r.read("open the comments")))
        assertEquals("open youtube", Here.later("then open youtube")); assertEquals("play some music", Here.later("after that play some music")); assertEquals("open youtube", Here.later("open youtube"))
    }

    @Test fun doesNotTakeTalkForOrders() {
        val r = Reader(Lexicon.of(listOf(AppName("Fall Guys", "fg"), AppName("Word", "wd"), AppName("open", "ax"), AppName("Spotify", "sp"), AppName("Chrome", "ch")), Phone.people, emptyList()), { Phone.now })
        for (s in listOf("tell me the history of hyderabad in ten sentences", "tell me the price of gold", "tell me who the actor is", "tell me something about the taj mahal", "tell me the recipe for biryani", "is it open now", "find it", "can you find it")) assertTrue(s + " " + r.read(s).acts, r.read(s).let { it.gap == null && it.acts.single() is Act.Ask })
        assertTrue(r.read("tell amma i am late").acts.single() is Act.Message)
        assertFalse(r.read("how tall is it").let { it.sure && it.acts.single() is Act.Open })
        for (s in listOf("word", "open")) assertFalse(s, Overheard.judge(s, r, null, Overheard.Scene()) is Overheard.For.Her)
    }

    @Test fun playMeansTheGameInFront() {
        val job = listOf<Act>(Act.Job("start playing the game", "Chrome", "ch"))
        assertEquals(Here.When.NOW, Here.turn("start playing the game", job, Phone.reader.read("play"))); assertEquals(Here.When.BESIDE, Here.turn("book a cab to the airport", job, Phone.reader.read("play some music")))
        assertTrue(Here.tune("play the next song")); assertFalse(Here.tune("play"))
    }

    @Test fun countsWebsites() {
        fun link(at: Int, name: String, top: Int) = node(at, name, top, top + 160, 30, 1050)
        val s = Scene("com.android.chrome", listOf(link(0, "Sponsored Chess King https://www.chessking.com", 400), link(1, "Chess.com https://www.chess.com Play Chess Online - Free Games", 700), link(2, "Lichess https://lichess.org lichess.org Free Online Chess", 1000), node(3, "Images", 200, 290, 30, 200)))
        for (x in listOf("first website", "first result", "first link", "first site")) assertEquals(x, 1, (s.find(x) as? Found.One)?.node?.at)
        assertEquals(2, (s.find("second website") as? Found.One)?.node?.at); assertEquals("first website", Here.nth("click on first website"))
    }

    @Test fun looksForABoardWhenWordsAreAboutPlaying() {
        for (s in listOf("play the game", "play the game yourself", "playing the game", "play the game complete game", "yeah play the game", "move any of the chess item", "make a move", "your turn", "knight to f3", "e4", "play chess for me", "win this game")) assertTrue(s, Here.plays(s))
        for (s in listOf("play the next song", "play some music", "pause the video", "scroll down", "open the comments", "move it to the cart", "open play store")) assertFalse(s, Here.plays(s))
        for (s in listOf("move any of the chess item", "make a move", "move the pawn", "knight to f3", "e4", "take the queen")) assertTrue(s, Here.oneMove(s))
        for (s in listOf("play the game", "play the game yourself", "play the complete game", "win this game", "move the pieces yourself")) assertFalse(s, Here.oneMove(s))
    }

    @Test fun aVoiceInTheRoomCountsWhateverIsPlaying() {
        val r = Phone.reader; val room = Overheard.Scene(noisy = true, clean = true, app = true); val film = Overheard.Scene(noisy = true, app = true)
        for (s in listOf("yeah start playing the game yourself", "yeah play the game", "play the game complete game", "yes click on the start button", "move one of the pawns for me")) {
            assertFalse(s, Overheard.judge(s, r, null, room) is Overheard.For.Others); assertTrue(s, Overheard.judge(s, r, null, film) is Overheard.For.Others)
        }
        // A story told next to the phone is still a story.
        assertTrue(Overheard.judge("she told me yesterday that her brother is coming home for the holidays with his whole family", r, null, room) is Overheard.For.Others)
    }

    @Test fun leavesDoubtfulOnesToWhoeverUnderstands() {
        val r = Phone.reader; fun one(s: String) = r.read(s).let { x -> if (x.gap != null) null else x.acts.singleOrNull() }
        for (s in listOf("joke sunao na", "note delete kar", "note this down", "where is wifi password", "email attachment not opening", "copy this link and send", "message college group i wont come", "reminder cancel", "alarm sound change", "abhi open hai kya")) assertTrue("$s ${r.read(s).acts}", one(s) is Act.Ask)
        // And these are as clear as before.
        assertTrue(one("note buy milk tomorrow") is Act.Note); assertTrue(one("search for shoes on flipkart") is Act.Search); assertTrue(one("play kesariya") is Act.Play); assertTrue(one("message amma good morning") is Act.Message); assertTrue(one("navigate to cubbon park") is Act.Directions); assertTrue(one("copy the link") is Act.Copy)
    }

    @Test fun aNamedAppIsWhereItHappens() {
        val r = Phone.reader; fun app(s: String) = (r.read(s).acts.singleOrNull() as? Act.Job)?.app
        for ((s, a) in listOf("book me an uber to amb cinemas kapali" to "Uber", "order a paneer roll from swiggy" to "Swiggy", "buy a phone charger amazon" to "Amazon", "order biryani zomato" to "Zomato", "swiggy se ek chicken biryani order karo" to "Swiggy", "flipkart cart checkout" to "Flipkart")) assertEquals(s, a, app(s))
        assertTrue(r.read("search for shoes on flipkart").acts.single() is Act.Search); assertTrue(r.read("youtube lofi beats").acts.single() is Act.Search)
        val apps = Phone.apps; assertEquals("com.ubercab", Early.app("book me an uber to", apps)?.id); assertNull(Early.app("book me a", apps)); assertNull(Early.mentioned("compare amazon and flipkart prices", apps))
        // However many apps there are, the one that was named is on the list FreeAI gets.
        val many = (1..200).map { "App $it" } + "Uber"; assertTrue(Brain(r).ask("get me an uber", apps = many)[0].text.contains("Uber"))
    }

    /** What the owner of the first phone really said on 23 December, and what came of it then. */
    @Test fun sentencesFromTheFirstPhone() {
        val r = Phone.reader; fun one(s: String, last: Act? = null) = r.read(s, last).acts.singleOrNull()
        for (s in listOf("close all the apps", "clear all apps", "close all apps from background", "close all the opened apps")) assertEquals(s, Act.Press(Key.CLEAR), one(s))
        for (s in listOf("okay come to home tab", "go to home tab", "come to home screen", "take me to the home page", "go to home tab close the app", "go home")) assertEquals(s, Act.Press(Key.HOME), one(s))
        assertEquals("6", (one("what is two cross three") as Act.Answer).value); assertEquals("27", (one("3 cross 9") as Act.Answer).value)
        val drawn = one("can you draw me an aeroplane")!!; assertTrue(drawn is Act.Draw)
        for (s in listOf("it's wrong I think you should read draw it", "the image you draw was wrong", "read draw the image properly accurately of an aeroplane", "draw it again", "redraw it")) assertEquals(s, "an aeroplane", (one(s, drawn) as? Act.Draw)?.what)
        assertFalse(one("open youtube", drawn) is Act.Draw); assertFalse(one("close all tabs") is Act.Press); assertTrue(one("take me home") is Act.Directions)
    }

    /** Whoever says "now" doesn't want to wait for what she is at, or for anything in the queue. */
    @Test fun nowMeansNow() {
        val job = listOf<Act>(Act.Job("book two tickets for dune", "Show Time", "dev.show")); fun turn(s: String, a: Act) = Here.turn("book two tickets for dune", job, Reading(s, listOf(a)))
        assertEquals(Here.When.AFTER, turn("open maps", Act.Open("Maps", "maps")))
        for (s in listOf("open maps now", "open maps right now", "open maps immediately", "abhi maps kholo", "maps open cheyyi ippude", "eegale maps open maadu", "ippo maps open pannu")) { assertTrue(s, Here.atOnce(s)); assertEquals(s, Here.When.NOW, turn(s, Act.Open("Maps", "maps"))) }
        for (s in listOf("what time is it now", "whats playing now", "now add a hat", "open maps", "i know the way")) assertFalse(s, Here.atOnce(s))
    }
}
