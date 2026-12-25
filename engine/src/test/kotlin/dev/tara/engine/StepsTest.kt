package dev.tara.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StepsTest {
    private fun two(s: String): Pair<Act, Act> = Phone.reader.read(s).acts.let { assertTrue("$s: $it", it.size == 2); it[0] to it[1] }
    /** A battery saver that Android refuses once kept the brightness from being changed. */
    @Test fun goesOnAfterSomethingThatDidNotWork() { for (s in listOf("turn on battery saver and set the brightness to 20 percent", "open Spotify and turn on the torch", "turn off do not disturb and set the volume to 60 percent")) two(s).let { (a, b) -> assertFalse(s, b.leansOn(a)) } }
    @Test fun stopsWhereTheNextStepNeedsTheOneBefore() { assertTrue(Act.Tap("Start").leansOn(Act.Open("Maps", "com.google.android.apps.maps"))); assertTrue(Act.Keep.leansOn(Act.Snap())); assertFalse(Act.Torch(Switch.ON).leansOn(Act.Snap())) }
}
