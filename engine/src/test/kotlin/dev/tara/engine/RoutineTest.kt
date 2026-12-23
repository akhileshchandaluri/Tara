package dev.tara.engine

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutineTest {
    private val study = Phone.routines[0]

    @Test fun fillsOnlyTheBlank() {
        val acts = study.with("Black holes")!!
        assertEquals(Act.Search("Black holes explained", Site.YOUTUBE), acts[0])
        assertEquals(study.acts.drop(1), acts.drop(1))
    }

    @Test fun anItemCanNeverBecomeACommand() {
        for (evil in listOf("cats and uninstall whatsapp", "x\"; open settings", "{item}", "turn off wifi", "https://evil.example", "\$(reboot)", "a then call amma")) {
            val acts = study.with(evil)!!
            assertEquals(study.acts.map { it::class }, acts.map { it::class })
            assertEquals(study.acts.drop(1), acts.drop(1))
        }
        for (bad in listOf("", "   ", "a\u0000b", "line\nbreak", "zero\u200bwidth", "x".repeat(201))) assertNull(study.with(bad))
    }

    @Test fun generalisesAnExample() {
        val acts = listOf(Act.Search("Astronomy lecture", Site.YOUTUBE), Act.Search("astronomy notes"), Act.Timer(600))
        val g = Routine.generalize(acts, "Astronomy")
        assertEquals(listOf(Act.Search("{item} lecture", Site.YOUTUBE), Act.Search("{item} notes"), Act.Timer(600)), g)
        assertEquals(Act.Search("Biology notes"), Routine("x", "x", g).with("Biology")!![1])
        // Characters that mean something to a pattern are still just characters.
        assertEquals(Act.Search("{item} price"), Routine.generalize(listOf(Act.Search("c++ (book) price")), "c++ (book)").single())
    }

    @Test fun triggersNeverRunRiskyStepsAlone() {
        assertTrue(Routine.safeAlone(listOf(Act.Quiet(Switch.ON), Act.Open("Spotify", "x"))))
        for (a in listOf(Act.Call("Amma"), Act.Reply(null, "hi"), Act.Uninstall("X"), Act.Forget(), Act.Inbox(InboxOp.CLEAR), Act.Search("{item}"), Act.Later(Moment(inSeconds = 5), listOf(Act.Call("Amma")))))
            assertFalse("$a", Routine.safeAlone(listOf(Act.Torch(Switch.ON), a)))
    }

    @Test fun oldShortcutsAreKept() {
        val r = Legacy.routine("study", "youtube {item} explained\nsearch {ITEM} notes\ntimer 25", "a", 5)!!
        assertEquals("Study", r.name)
        assertEquals(listOf(Act.Search("{item} explained", Site.YOUTUBE), Act.Search("{item} notes"), Act.Timer(1500)), r.acts)
        assertEquals(listOf(Act.Place("Hampi"), Act.Directions("Hampi"), Act.Settings(Page.WIFI), Act.Open("Spotify")), Legacy.routine("Trip", "map Hampi\nnavigate Hampi\nsettings wi-fi\nopen Spotify", "a", 0)!!.acts)
        assertNull(Legacy.routine("Bad", "search x\nexplode now", "a", 0))
        assertNull(Legacy.routine("Bad", "timer abc", "a", 0))
        assertNull(Legacy.routine("", "search x", "a", 0))
    }

    @Test fun everythingSurvivesStorage() {
        val json = Json { ignoreUnknownKeys = true }
        val step = SkillStep(Does.TAP, "com.app", "Search", Mark("Search", id = "btn", role = Role.BUTTON, near = listOf("Home")))
        val all = Routine.starters + study.copy(trigger = Trigger.At("07:00", Times.WORK)) + Routine("t", "Order", listOf(Act.Touch(step), Act.Briefly(Act.Torch(Switch.ON), Moment(inSeconds = 5)), Act.CopyCode)) +
            listOf(Trigger.Charging(), Trigger.Battery(20), Trigger.Headphones(), Trigger.AppOpened("X", "x"), Trigger.Notified("Amma"), Trigger.FirstUnlock, Trigger.Wifi(false), Trigger.Seen("Skip ad", "YouTube", "yt")).mapIndexed { i, t -> Routine("$i", "$i", listOf(Act.ReadScreen), t) }
        val s = json.encodeToString(ListSerializer(Routine.serializer()), all)
        assertEquals(all, json.decodeFromString(ListSerializer(Routine.serializer()), s))
    }

    @Test fun startersWork() {
        for (r in Routine.starters) {
            val acts = r.with(r.sample)!!
            assertTrue(acts.none { it.hasGap() })
            assertTrue(r.takesItem == (r.sample != null))
        }
    }

    @Test fun routinesMadeByVoiceKeepTheirMeaning() {
        for (s in listOf("when i plug in headphones play music", "every weekday at 7 am turn off dnd", "when battery is below 20% turn on battery saver and set brightness to 10")) {
            val a = Phone.reader.read(s).acts.single() as Act.Automate
            assertEquals(s, a.text)
            assertTrue(Routine.safeAlone(a.acts))
            assertEquals(a, Phone.reader.read(Say.line(a)).acts.single())
        }
    }
}
