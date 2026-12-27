package dev.tara.engine

import java.time.LocalDateTime

/** Prints what she makes of the sentences in a file, on a phone with a handful of routines and reminders. For trying new wordings by hand. */
object Stand {
    @JvmStatic fun main(a: Array<String>) {
        fun later(id: Int, text: String, at: LocalDateTime, days: Set<Int> = emptySet(), every: Long? = null) = Plan("task:$id", text, listOf(Act.Remind(text, Moment(time = "%02d:%02d".format(at.hour, at.minute), days = days, every = every))), at = at, days = days, every = every, made = id.toLong(), task = true)
        val r = listOf(Routine("college", "College mode", listOf(Act.Ringer(RingMode.VIBRATE), Act.Open("Notion", "notion.id")), Trigger.At("08:30", Times.WORK), made = 1), Routine("dark", "Dark theme on", listOf(Act.Toggle(Radio.DARK_MODE, Switch.ON)), Trigger.At("19:00"), made = 2),
            Routine("jacket", "Take a jacket", listOf(Act.Either(Whether.Heat(15, above = false), listOf(Act.Remind("Take a jacket", Moment(inSeconds = 0))))), Trigger.At("07:00"), made = 3), Routine("saver", "Battery saver on", listOf(Act.Toggle(Radio.BATTERY_SAVER, Switch.ON)), Trigger.Battery(20), made = 4),
            Routine("sleep", "Good night", listOf(Act.Quiet(Switch.ON), Act.Torch(Switch.OFF))), Routine("shoes", "Price of running shoes", listOf(Act.Job("running shoes", among = listOf("com.flipkart.android"), below = 2000.0)), Trigger.FirstUnlock, on = false, made = 5))
        val t = listOf(later(1, "Submit the assignment", LocalDateTime.of(2026, 12, 24, 21, 0)), later(2, "Call the bank", Phone.now.plusDays(1).withHour(11).withMinute(0)), later(3, "Stretch", Phone.now.plusHours(1), every = 3600), later(4, "Water the plants", Phone.now.withHour(18).withMinute(0), setOf(1, 4)))
        val reader = Reader(Lexicon.of(Phone.apps, Phone.people, r, plans = { r.map(Plan::of) + t })) { Phone.now }
        java.io.File(a[0]).readLines().filter { it.isNotBlank() }.forEach { s -> val b = System.nanoTime(); val x = reader.read(s); println("%5.1f ms  %-66s %s".format((System.nanoTime() - b) / 1e6, s, x.acts.joinToString(" + ") { y -> if (y is Act.Plans) "${y.op} ${if (y.ids.isEmpty()) "nothing like “${y.name}”" else y.ids.joinToString(",")}${if (y.all) " all" else ""}${if (y.check) " ?" else ""}" else y.toString().take(90) } + (if (x.declined) "(declined)" else "") + (x.gap?.let { " gap: ${it.ask}" } ?: ""))) }
    }
}
