package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeypadTest {
    private fun pad(vararg names: String) = Scene("calc", names.mapIndexed { i, n -> Node(i, -1, Role.BUTTON, n, box = Box(100 * (i % 4), 1000 + 100 * (i / 4), 100 * (i % 4) + 90, 1090 + 100 * (i / 4)), clickable = true) }, 1080, 2340)
    private val samsung = pad("C", "( )", "%", "÷", "7", "8", "9", "×", "4", "5", "6", "−", "1", "2", "3", "+", "+/−", "0", ".", "=", "Backspace", "History")
    private val google = pad("clear", "percent", "divide", "7", "8", "9", "multiply", "4", "5", "6", "minus", "1", "2", "3", "plus", "0", "point", "equals", "delete")

    @Test fun pressesSums() {
        for (s in listOf(samsung, google)) {
            fun got(w: String) = Keypad.press(w, s)?.joinToString(" ") { s.name(it) }?.replace("divide", "÷")?.replace("multiply", "×")?.replace("minus", "−")?.replace("plus", "+")?.replace("equals", "=")?.replace("percent", "%")?.replace("point", ".")?.replace("clear", "C")?.replace("delete", "Backspace")
            assertEquals("3 × 9 =", got("click on three cross 9 in calculator")); assertEquals("+ 4 0 =", got("at 40 to the current answer")); assertEquals("+ 4 0 =", got("add forty to it")); assertEquals("C", got("clear all of the numbers")); assertEquals("C", got("clear it"))
            assertEquals("1 1 3 ÷ 1 2 0 × 1 0 0 =", got("113 divided by 120 into 100")); assertEquals("2 5 0 − 3 . 5 =", got("two hundred fifty minus 3.5")); assertEquals("× 3 =", got("multiply that by three")); assertEquals("4 5", got("type forty five")); assertEquals("Backspace", got("delete the last digit"))
            for (w in listOf("open the history", "tap the numbers and then give the final answer", "what is the capital of france", "scroll down", "close the app", "convert 5 dollars to rupees")) assertNull(w, got(w))
        }
        assertNull(Keypad.press("3 plus 4", pad("Play", "Pause", "Next")))
    }
}
