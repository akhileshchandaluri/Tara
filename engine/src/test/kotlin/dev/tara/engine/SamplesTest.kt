package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SamplesTest {
    @Test fun everyReadyMadeRoutineIsUnderstood() {
        for (s in Samples.all) { val r = Samples.make(s, Phone.reader); assertNotNull(s.name, r); assertTrue("${s.name}: ${r!!.acts}", r.acts.isNotEmpty() && Routine.safeAlone(r.acts)); assertEquals("${s.name}: ${r.trigger}", s.say.startsWith("every") || s.say.startsWith("when"), r.trigger != null) }
        val night = Samples.make(Samples.all[0], Phone.reader)!!; assertEquals(3, night.acts.size); assertEquals("22:30", (night.trigger as Trigger.At).time); assertTrue(Samples.make(Samples.all[4], Phone.reader)!!.acts.single() is Act.Either)
    }
    /** Whatever somebody calls a routine, saying that name runs it. "Good night" and "music" mean something to her otherwise. */
    @Test fun itsNameWins() {
        for (n in listOf("Good night", "Music", "Check my attendance", "Timer", "Settings", "Study time", "Camera")) { val r = Reader(Lexicon.of(Phone.lexicon.apps, Phone.people, listOf(Routine("x1", n, listOf(Act.Torch(Switch.ON))))), { Phone.now }); assertEquals(n, Act.Run("x1"), r.read(n).acts.singleOrNull()); assertEquals("run $n", Act.Run("x1"), r.read("run ${n.lowercase()}").acts.singleOrNull()) }
    }
}
