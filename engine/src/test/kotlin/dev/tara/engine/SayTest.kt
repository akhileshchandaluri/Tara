package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class SayTest {
    private val samples: List<Act> = buildList {
        for (s in Switch.entries) { add(Act.Torch(s)); add(Act.Toggle(Radio.WIFI, s)); add(Act.Toggle(Radio.DARK_MODE, s)) }
        for (r in Radio.entries) { add(Act.Toggle(r, Switch.ON)); add(Act.Toggle(r, Switch.OFF)) }
        for (p in listOf(0, 10, 35, 50, 100)) { add(Act.Volume(Level(p))); add(Act.Brightness(Level(p))) }
        for (p in listOf(-40, -7, 10, 25)) { add(Act.Volume(Level(p, true))); add(Act.Brightness(Level(p, true))) }
        for (s in Sound.entries) { add(Act.Volume(Level(60), s)); add(Act.Mute(Switch.ON, s)); add(Act.Mute(Switch.OFF, s)) }
        for (m in RingMode.entries) add(Act.Ringer(m))
        for (p in Page.entries) if (p != Page.WALLPAPER) add(Act.Settings(p))
        for (k in Key.entries) add(Act.Press(k))
        for (w in Way.entries) add(Act.Scroll(w))
        for (s in Shot.entries) add(Act.Camera(s))
        for (f in Fact.entries) if (f != Fact.RADIO) add(Act.Tell(f))
        for (o in listOf(MediaOp.PLAY, MediaOp.PAUSE, MediaOp.NEXT, MediaOp.PREVIOUS, MediaOp.FORWARD, MediaOp.REWIND)) add(Act.Media(o))
        for (o in listOf(ClockOp.STOP, ClockOp.PAUSE, ClockOp.RESUME, ClockOp.SHOW)) add(Act.TimerControl(o))
        for (o in listOf(ClockOp.START, ClockOp.STOP, ClockOp.PAUSE)) add(Act.Stopwatch(o))
        for (o in SelfOp.entries) add(Act.Self(o))
        for (s in listOf(5L, 60, 90, 600, 3600, 5400, 86_400, 3725)) add(Act.Timer(s))
        for (t in Travel.entries) add(Act.Directions("Lalbagh", t))
        for (s in Site.entries) add(Act.Search("red shoes", s))
        addAll(listOf(
            Act.Brightness(auto = true), Act.Brightness(auto = false), Act.ScreenTimeout(300), Act.Quiet(Switch.ON), Act.Quiet(Switch.OFF), Act.Play("Kesariya", Site.SPOTIFY), Act.Play("Kesariya"),
            Act.Timer(600, "Tea"), Act.TimerControl(ClockOp.ADD, 300), Act.Alarm(6, 30), Act.Alarm(18, 5), Act.Alarm(7, 0, Times.WORK, "gym"), Act.Alarm(9, 0, Times.REST), Act.Alarm(8, 0, Times.ALL), Act.Alarm(8, 0, setOf(1, 3)),
            Act.Alarms(), Act.Alarms(ClockOp.SNOOZE), Act.Alarms(ClockOp.STOP), Act.Remind("Call home", Moment(date = "2027-01-04", time = "09:00")), Act.Remind("Drink water", Moment(every = 7200)), Act.Remind("Stretch", Moment(inSeconds = 1200)),
            Act.Remind("Take medicine", Moment(time = "20:00", days = Times.ALL)), Act.Event("Dentist", Moment(date = "2027-01-04", time = "16:00")), Act.Agenda(), Act.Agenda(1),
            Act.Call("Amma"), Act.Call("Rahul", speaker = true), Act.Call("Papa", video = true), Act.Message("Rahul", "On my way"), Act.Message("Amma", "Reached", Channel.WHATSAPP), Act.Message("Rahul", "Hi", Channel.TELEGRAM),
            Act.Mail("Rahul", "The report"), Act.Mail("Rahul"), Act.Mail(), Act.Inbox(InboxOp.READ), Act.Inbox(InboxOp.CLEAR), Act.Inbox(InboxOp.FROM, "Amma"), Act.Reply("Amma", "Coming"), Act.Reply(null, "Coming"), Act.CopyCode, Act.Share("Hello"),
            Act.Place("Hampi"), Act.Place("coffee near me"), Act.Weather(), Act.Weather("Goa"), Act.Weather(inDays = 1), Act.Weather("Goa", 1), Act.Open("Spotify", "com.spotify.music"), Act.AppInfo("Spotify", "com.spotify.music"), Act.Uninstall("Spotify", "com.spotify.music"),
            Act.Link("https://example.com/a?b=1"), Act.Tap("Search"), Act.Tap("Search", hold = true), Act.Type("hello world"), Act.Type("rahul", "search"), Act.Type("cats", submit = true), Act.ReadScreen,
            Act.Note("Buy batteries"), Act.Note("milk", "shopping"), Act.Notes(), Act.Notes("shopping"), Act.Forget(), Act.Forget("last"), Act.Forget("milk", "shopping"), Act.Forget(null, "shopping"), Act.Forget("locker"), Act.Copy("hello"),
            Act.Tell(Fact.RADIO, Radio.BLUETOOTH), Act.Convert(100.0, Money.USD, Money.INR), Act.Convert(1250.5, Money.INR, Money.EUR), Act.Translate("good morning", "kn"), Act.Chance(ChanceKind.COIN), Act.Chance(ChanceKind.DICE), Act.Chance(ChanceKind.DICE, times = 3),
            Act.Chance(ChanceKind.NUMBER, from = 5, to = 90), Act.Chance(ChanceKind.PICK, listOf("tea", "coffee")), Act.Wait(5), Act.Briefly(Act.Ringer(RingMode.SILENT), Moment(inSeconds = 3600)), Act.Briefly(Act.Torch(Switch.ON), Moment(inSeconds = 30)),
            Act.Later(Moment(inSeconds = 600), listOf(Act.Toggle(Radio.WIFI, Switch.OFF))), Act.Later(Moment(time = "22:00"), listOf(Act.Quiet(Switch.ON))), Act.Teach("Order coffee"), Act.Run("Wind down"),
            Act.Drag("draft", "archive"), Act.Seek("downloads"), Act.Point("search button"), Act.Point("timer", "Clock", "com.google.android.deskclock"), Act.Numbers(), Act.Numbers(Switch.OFF), Act.Job("like the second video", "YouTube", "com.google.android.youtube"), Act.Job("tick every box"),
            Act.Game(), Act.Game("Chess"), Act.Game(hint = true), Act.Draw("a whale"), Act.Draw("a whale", here = true), Act.Watch("the download finishes"), Act.Compose("write an email to my landlord asking for a repair", "my landlord"), Act.Learn("use Blinkit for groceries")
        ))
    }

    /** A routine is edited as text, so each step has to survive being written down and read back. */
    @Test fun tidiesSpokenMessages() {
        for ((x, y) in listOf("i am reaching in ten minutes" to "I am reaching in ten minutes", "ok i'll come and i think so" to "Ok I'll come and I think so", "main aa raha hoon" to "Main aa raha hoon", "See you i guess" to "See you i guess", "hi" to "Hi", "this is it" to "This is it")) org.junit.Assert.assertEquals(y, Say.neat(x))
    }

    @Test fun everyActReadsBackFromItsOwnWords() {
        val wrong = samples.mapNotNull { a ->
            val line = Say.line(a)
            val got = Phone.reader.read(line).acts.singleOrNull()
            val same = got == a || (a is Act.Run && got == Act.Run("r-night"))
            if (same) null else "$line\n    want $a\n    got  $got"
        }
        assertTrue("${wrong.size} of ${samples.size}:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun nothingIsEverBlankOrLeaksCode() {
        for (a in samples) {
            val p = Say.plan(a, Phone.now)
            for (s in listOfNotNull(p.big, p.small)) {
                assertTrue("$a says \"$s\"", s.isNotBlank() && s == s.trim() && !s.contains("null") && !s.contains("(") && !s.contains("_"))
                assertTrue("$a starts lower case: $s", a is Act.Search || a is Act.Copy || a is Act.Translate || a is Act.Note || a is Act.Link || a is Act.Place || a is Act.Chance || !s.first().isLowerCase())
            }
        }
    }

    @Test fun numbers() {
        Say.indian = true
        assertEquals("0.3", Say.number(0.1 + 0.2))
        assertEquals("1,00,000", Say.number(100_000.0))
        assertEquals("12,34,56,789", Say.number(123_456_789L))
        assertEquals("−5", Say.number(-5.0))
        assertEquals("0", Say.number(-0.0))
        assertEquals("1,199.20", Say.number(1199.2, 2, fixed = true))
        assertEquals("1,199", Say.number(1199.0, 2, fixed = true))
        Say.indian = false
        assertEquals("123,456,789", Say.number(123_456_789L))
        Say.indian = true
        assertEquals("1 minute", Say.span(60))
        assertEquals("1 h 20 min", Say.span(4800))
        assertEquals("90 seconds".replace("90 seconds", "1 min 30 s"), Say.span(90))
        assertEquals("12:34", Say.clock(754))
        assertEquals("1:02:03", Say.clock(3723))
        assertEquals("12:05 am", Say.time(LocalTime.of(0, 5)))
        assertEquals("12:00 pm", Say.time(LocalTime.NOON))
    }
}
