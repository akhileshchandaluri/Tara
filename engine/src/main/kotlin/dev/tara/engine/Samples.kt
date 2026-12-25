package dev.tara.engine

/** Routines somebody can take over with one tap. Each is a sentence that could be said just like that, and a test reads every one of them. */
object Samples {
    class Sample(val name: String, val say: String)
    val all = listOf(
        Sample("Good night", "every day at 10:30 pm turn on do not disturb and set the brightness to 10 percent and set the volume to 20 percent"),
        Sample("Good morning", "every weekday at 7 am turn off do not disturb and set the volume to 60 percent and what's the weather"),
        Sample("Headphones in", "when I connect my headphones set the volume to 40 percent and play music"),
        Sample("Save the battery", "when the battery drops below 20 percent turn on battery saver and set the brightness to 20 percent"),
        Sample("Umbrella or run", "every day at 7:30 am if it rains today remind me to take an umbrella otherwise remind me to go for a run"),
        Sample("Cinema", "turn on do not disturb and set the brightness to 20 percent"),
        Sample("Deep work", "turn on do not disturb and start a timer for 45 minutes"),
        Sample("Charged", "when the battery is full tell me")
    )
    /** What [s] is once she has read it, or null when this phone understands it differently. */
    fun make(s: Sample, reader: Reader): Routine? {
        val a = reader.read(s.say); if (a.gap != null || a.acts.isEmpty() || a.acts.any { it is Act.Ask }) return null
        val x = a.acts.singleOrNull() as? Act.Automate; return if (x != null) Routine("", s.name, x.acts, x.trigger) else if (Routine.safeAlone(a.acts)) Routine("", s.name, a.acts) else null
    }
}
