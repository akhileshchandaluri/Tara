package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class WhetherTest {
    private fun one(s: String) = Phone.reader.read(s).acts.singleOrNull()
    @Test fun choosesBetweenTwoThings() {
        val a = one("if the battery is below 30 percent turn on battery saver, otherwise play music") as Act.Either; assertEquals(Whether.Battery(30), a.whether); assertTrue(a.then.single().toString(), a.then.isNotEmpty()); assertTrue(a.other.single() is Act.Media || a.other.single() is Act.Play)
        assertEquals(Whether.Wifi(true), (one("if I'm on wifi open YouTube else open Spotify") as Act.Either).whether); assertEquals(Whether.Clock("22:00"), (one("if it's after 10 pm set the brightness to 10 percent otherwise set it to 70 percent") as? Act.Either)?.whether)
        assertEquals(Whether.Days(setOf(1, 2, 3, 4, 5)), (one("if it's a weekday set an alarm for 7 am, otherwise set an alarm for 9 am") as Act.Either).whether)
    }
    @Test fun saysWhatIsSoInstead() { assertEquals("the battery is above 30%", Whether.say(Whether.not(Whether.Battery(30)))); assertEquals("the phone isn’t charging", Whether.say(Whether.not(Whether.Charging()))); assertEquals("it’s before 10:00 pm", Whether.say(Whether.not(Whether.Clock("22:00")))); assertEquals("it’s the weekend", Whether.say(Whether.not(Whether.Days(setOf(1, 2, 3, 4, 5))))) }
    @Test fun worksInsideARoutine() {
        val a = one("every day at 7 am, if it is raining remind me to take an umbrella, otherwise remind me to go for a run") as Act.Automate; assertEquals("07:00", (a.trigger as Trigger.At).time); val e = a.acts.single() as Act.Either
        assertEquals(Whether.Rain(), e.whether); assertEquals("Take an umbrella", (e.then.single() as Act.Remind).text); assertEquals("Go for a run", (e.other.single() as Act.Remind).text)
        val p = one("when I plug in my headphones, if it's a weekend play music, else open the calculator") as Act.Automate; assertTrue(p.trigger is Trigger.Headphones); assertTrue(p.acts.single() is Act.Either)
        // Without another way it is still a rule for whenever it happens.
        assertTrue(one("if battery is below 20% turn on battery saver") is Act.Automate)
    }
    @Test fun nothingHappensWhenItIsntSo() {
        val now = LocalDateTime.of(2026, 12, 25, 21, 0); val r = Reader(Phone.lexicon) { now }; fun one(s: String) = r.read(s).acts.singleOrNull()
        /** The trigger or the moment, the condition, and what is reminded of. */
        fun rule(s: String): Triple<Any?, Whether?, String?> { val a = one(s); val e = ((a as? Act.Automate)?.acts ?: (a as? Act.Later)?.acts ?: listOfNotNull(a)).singleOrNull() as? Act.Either; assertTrue(s, e?.other?.isEmpty() ?: false); return Triple((a as? Act.Automate)?.trigger ?: (a as? Act.Later)?.at, e?.whether, (e?.then?.singleOrNull() as? Act.Remind)?.text) }
        val dawn = Trigger.At("07:00"); val tomorrow = Moment(date = "2026-12-26", time = "07:00"); val umbrella = "Take an umbrella"
        // The time first, the condition first, or the condition last: it is the same wish.
        for (s in listOf("every morning at 7 if it rains remind me to take an umbrella", "every morning if it rains, remind me to take an umbrella", "if it rains remind me to take an umbrella", "remind me to take an umbrella if it rains", "every day at 7 am remind me to take an umbrella if it's going to rain", "when it rains remind me to take an umbrella", "remind me if it rains to take an umbrella")) assertEquals(s, Triple(dawn, Whether.Rain(), umbrella), rule(s))
        for (s in listOf("if it rains tomorrow remind me to take an umbrella", "remind me to take an umbrella if it rains tomorrow", "tomorrow morning if it rains remind me to take an umbrella")) assertEquals(s, Triple(tomorrow, Whether.Rain(), umbrella), rule(s))
        assertEquals(Triple(dawn, Whether.Rain(false), "Go for a run"), rule("every day at 7 am remind me to go for a run unless it rains")); assertEquals(Triple(Trigger.At("09:00", setOf(7)), Whether.Rain(false), "Go for a run"), rule("every sunday at 9 am if it's dry remind me to go for a run"))
        assertEquals(Triple(tomorrow, Whether.Heat(35), "Drink water"), rule("if it's hotter than 35 degrees tomorrow remind me to drink water")); assertEquals(Triple(dawn, Whether.Rain(), "It rains today"), rule("tell me when it rains"))
        // Tonight it is looked up for tomorrow, because the alarm has to be there before it rings.
        for (s in listOf("wake me at 6 if it rains", "if it rains tomorrow wake me at 6")) { val e = one(s) as Act.Either; assertEquals(s, Whether.Rain(day = 1), e.whether); assertEquals(6, (e.then.single() as Act.Alarm).hour) }
        assertEquals("it rains tomorrow", Whether.say(Whether.Rain(day = 1)))
        // At that time, and only if it is so then.
        for (s in listOf("every day at 10 pm if the battery is below 30 turn on battery saver", "every day at 10 pm turn on battery saver if the battery is below 30")) { val a = one(s) as Act.Automate; assertEquals(s, Trigger.At("22:00"), a.trigger); assertEquals(s, Whether.Battery(30), (a.acts.single() as Act.Either).whether) }
        for (s in listOf("turn on battery saver at 10 pm if the battery is below 30", "at 10 pm turn on battery saver if the battery is below 30")) assertEquals(s, Whether.Battery(30), ((one(s) as Act.Later).acts.single() as Act.Either).whether)
        // How it is at this moment.
        assertEquals(Whether.Days(setOf(6, 7)), (one("if it's a weekend play music") as Act.Either).whether); assertEquals(Whether.Wifi(), (one("open youtube if I'm on wifi") as Act.Either).whether); assertTrue((one("when I plug in my headphones, if it's a weekend play music") as Act.Automate).acts.single() is Act.Either)
        // These stay what they were: rules, questions, and words somebody wants to send.
        for (s in listOf("if the battery is below 30 turn on battery saver", "turn on battery saver if the battery is below 30", "when I plug in turn off battery saver")) assertTrue(s, (one(s) as Act.Automate).acts.single() is Act.Toggle)
        for (s in listOf("tell me if it rains tomorrow", "will it rain tomorrow", "do I need an umbrella tomorrow")) assertEquals(s, Act.Weather(inDays = 1), one(s))
        assertEquals("i will come if it doesn't rain", (one("text rahul i will come if it doesn't rain") as Act.Message).text); for (s in listOf("what should I wear if it rains", "is it bad if it rains", "why does it rain")) assertTrue(s, one(s).let { it is Act.Ask || it == null })
    }
    @Test fun travelsInAMessage() {
        val r = Routine("r9", "Umbrella or run", listOf((one("every day at 7 am, if it is raining remind me to take an umbrella, otherwise remind me to go for a run") as Act.Automate).acts.single(), Act.Torch(Switch.ON)), Trigger.At("07:00"), runs = 12)
        val m = Parcel.letter(r); val b = Parcel.open("Look at this!\n$m\nSent from my phone")!!; assertEquals(r.name, b.name); assertEquals(r.acts, b.acts); assertEquals(r.trigger, b.trigger); assertTrue(!b.on && b.runs == 0 && b.id.isEmpty())
        assertNull(Parcel.open("tara-routine:notreallyaroutineatallbutlong")); assertNull(Parcel.open("hello")); assertTrue(m, "Tara" in m)
    }
}
