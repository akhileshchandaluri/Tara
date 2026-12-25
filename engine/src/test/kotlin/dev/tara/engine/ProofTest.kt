package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ProofTest {
    private fun page(vararg t: String) = Scene("in.app", t.mapIndexed { i, x -> Node(i, -1, Role.TEXT, x, box = Box(40, 200 + i * 100, 900, 280 + i * 100)) })
    private fun dark(on: Boolean) = Scene("com.android.settings", listOf(Node(0, -1, Role.TEXT, "Dark theme", box = Box(40, 400, 600, 460)), Node(1, -1, Role.SWITCH, "", box = Box(880, 390, 1020, 470), clickable = true, checkable = true, checked = on), Node(2, -1, Role.TEXT, "Brightness level", box = Box(40, 200, 600, 260))))
    private fun check(v: Proof.Verdict, goal: String, claim: String, s: Scene, seen: List<String> = emptyList()) = assertEquals("$goal / $claim", v, Proof.of(goal, claim, s, seen).verdict)

    /** "Dark mode is now on" is easily said. The switch knows better. */
    @Test fun believesTheSwitch() {
        check(Proof.Verdict.SEEN, "turn on dark theme", "Dark mode is now on.", dark(true)); check(Proof.Verdict.DENIED, "turn on dark theme", "Dark mode is now on.", dark(false)); check(Proof.Verdict.SEEN, "turn off dark theme", "It is off.", dark(false))
    }
    /** Some switches are named after what they take away. */
    @Test fun knowsSwitchesThatTakeSomethingAway() {
        fun page(on: Boolean) = Scene("com.android.settings", listOf(Node(0, -1, Role.ITEM, "Remove animations, Reduce movement on the screen", box = Box(0, 1400, 1080, 1560), clickable = true), Node(1, 0, Role.SWITCH, "", id = "switchWidget", box = Box(890, 1440, 1030, 1520), checkable = true, checked = on), Node(2, -1, Role.ITEM, "Color correction, Off", box = Box(0, 1200, 1080, 1360), clickable = true)))
        check(Proof.Verdict.SEEN, "turn on remove animations", "", page(true)); check(Proof.Verdict.DENIED, "turn on remove animations", "", page(false))
        check(Proof.Verdict.SEEN, "turn off the animations", "", page(true)); check(Proof.Verdict.DENIED, "turn off the animations", "", page(false)); check(Proof.Verdict.SEEN, "turn on animations", "", page(false))
    }

    @Test fun aNumberThatStoodNowhereIsMadeUp() {
        val p = page("Uber Go", "₹249", "5 min away"); check(Proof.Verdict.DENIED, "how much is an uber to the airport", "Uber Go costs ₹310.", p); check(Proof.Verdict.SEEN, "how much is an uber to the airport", "Uber Go costs ₹249.", p)
        check(Proof.Verdict.SEEN, "compare", "Uber Go is ₹249 and Ola Mini ₹262.", p, seen = listOf("Ola Mini", "₹262"))
    }
    @Test fun looksIntoTheCart() {
        check(Proof.Verdict.SEEN, "add a masala dosa to my cart", "Masala dosa is in your cart.", page("Masala Dosa", "1 added", "View cart")); check(Proof.Verdict.OPEN, "add a masala dosa to my cart", "Masala dosa was added.", page("Masala Dosa", "ADD"))
    }
    @Test fun whatWentOutHasToShow() {
        check(Proof.Verdict.OPEN, "post my picture", "It was posted.", page("New post", "Caption")); check(Proof.Verdict.SEEN, "post my picture", "It was posted.", page("Your post was shared", "Feed"))
    }
}
