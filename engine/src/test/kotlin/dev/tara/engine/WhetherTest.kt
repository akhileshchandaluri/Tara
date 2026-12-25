package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
    @Test fun travelsInAMessage() {
        val r = Routine("r9", "Umbrella or run", listOf((one("every day at 7 am, if it is raining remind me to take an umbrella, otherwise remind me to go for a run") as Act.Automate).acts.single(), Act.Torch(Switch.ON)), Trigger.At("07:00"), runs = 12)
        val m = Parcel.letter(r); val b = Parcel.open("Look at this!\n$m\nSent from my phone")!!; assertEquals(r.name, b.name); assertEquals(r.acts, b.acts); assertEquals(r.trigger, b.trigger); assertTrue(!b.on && b.runs == 0 && b.id.isEmpty())
        assertNull(Parcel.open("tara-routine:notreallyaroutineatallbutlong")); assertNull(Parcel.open("hello")); assertTrue(m, "Tara" in m)
    }
}
