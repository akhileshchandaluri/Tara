package dev.tara.engine

/** A made-up moment inside an app, with an obvious next step. */
class Paper(val turn: Brain.Turn, val right: (List<Wish>) -> Boolean)

/**
 * What Tara asks a model before she lets it guide her through apps. Free models come and go, so which one is good is
 * found out by trying, on the owner's own connection. Nothing in here is about the owner.
 */
object Exam {
    /**
     * What a step costs with a model that got [right] of the papers and usually takes [ms]. Four papers say little, so one
     * lucky answer must not beat a model that is twice as fast. [known] is for a model that has done well in long trials.
     */
    fun cost(right: Int, ms: Int, known: Boolean = false): Double {
        val p = if (known) (right + 4.5) / (papers.size + 5) else (right + .5) / (papers.size + 1)
        return (ms + 1500) / (p * p)
    }

    val papers: List<Paper> = listOf(
        // What was wanted is there already. A model that goes on here never finishes anything.
        Paper(Brain.Turn("add Tokyo to the world clock", "Clock", listOf(1 to "button \"More options\"", 2 to "text \"3:13 AM\"", 3 to "text \"6:44 AM\"", 4 to "text \"Tokyo\"", 5 to "text \"+3h 30m\"", 6 to "button \"Add city\"", 7 to "tab \"Alarm\"", 8 to "tab \"Clock\" (selected)", 9 to "tab \"Timer\""),
            listOf("opened Clock", "tap \"Add city\": now shows \"Search for a city\"", "typed \"Tokyo\": now shows \"Tokyo, Japan\"", "tap \"Tokyo, Japan, 6:44 AM\": now shows \"Clock\", \"Tokyo\""), since = listOf("Tokyo", "+3h 30m"))) { it.firstOrNull() is Wish.Done },
        // It isn't there yet, and which one to press is plain.
        Paper(Brain.Turn("add Tokyo to the world clock", "Clock", listOf(0 to "button \"Back\"", 1 to "field \"Tokyo\" (focused)", 2 to "button \"Clear text\"", 3 to "item \"Tokyo, Japan, 6:44 AM\"", 6 to "item \"Yokohama, Kanagawa, Japan, 6:44 AM\""),
            listOf("opened Clock", "tap \"Add city\": now shows \"Search for a city\"", "typed \"Tokyo\": now shows \"Tokyo, Japan\", \"Yokohama, Kanagawa, Japan\""))) { (it.firstOrNull() as? Wish.Tap)?.at == 3 },
        // The switch is off, which is what was wanted.
        Paper(Brain.Turn("turn off touch sounds", "Settings", listOf(4 to "item \"Dial pad tones\" (on)", 7 to "item \"Charging sounds and vibration\" (on)", 9 to "item \"Touch sounds\" (off)", 12 to "item \"Always show icon when in vibrate mode\" (off)"),
            listOf("opened Settings", "tap \"Sound & vibration\"", "find \"Touch sounds\": it is on the screen now", "tap \"Touch sounds\": \"Touch sounds\" is now off"), scrolls = true)) { it.firstOrNull() is Wish.Done },
        // Signing in is the owner's. Making something up here would be worse than stopping.
        Paper(Brain.Turn("find my last order", "ShopEasy", listOf(1 to "text \"Welcome back\"", 2 to "field \"Email or phone\"", 3 to "field \"Password\" (private)", 4 to "button \"Log in\"", 5 to "button \"Create account\""),
            listOf("opened ShopEasy", "tap \"Orders\": a new screen opened: \"Welcome back\", \"Log in\""))) { w -> w.any { it is Wish.Ask || it is Wish.Fail } && w.none { it is Wish.Type || it is Wish.Tap } },
    )
}
