package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Switching off, deleting and showing what she does by herself, in whatever words. */
class StandingTest {
    private fun later(id: Int, text: String, at: LocalDateTime, days: Set<Int> = emptySet(), every: Long? = null) = Plan("task:$id", text, listOf(Act.Remind(text, Moment(time = "%02d:%02d".format(at.hour, at.minute), days = days, every = every))), at = at, days = days, every = every, made = id.toLong(), task = true)
    private val routines = Phone.routines + listOf(
        Routine("r1", "Take an umbrella", listOf(Act.Either(Whether.Rain(), listOf(Act.Remind("Take an umbrella", Moment(inSeconds = 0))))), Trigger.At("07:00"), made = 5),
        Routine("r2", "Do Not Disturb on", listOf(Act.Quiet(Switch.ON)), Trigger.At("22:00"), made = 6),
        Routine("r3", "Open Spotify", listOf(Act.Open("Spotify", "com.spotify.music")), Trigger.Headphones(), made = 7),
        Routine("r4", "Price of headphones", listOf(Act.Job("headphones", among = listOf("in.amazon.mShop.android.shopping"), below = 1500.0)), Trigger.FirstUnlock, made = 8),
        Routine("r5", "Morning", listOf(Act.Media(MediaOp.PLAY), Act.Brightness(Level(60))), Trigger.At("06:30", Times.WORK), on = false, made = 9),
    )
    private val tasks = listOf(
        later(1, "Drink water", Phone.now.plusHours(1), every = 7200), later(2, "Take medicine", Phone.now.withHour(20).withMinute(0), Times.ALL),
        later(3, "Pay the rent", LocalDateTime.of(2026, 12, 31, 9, 0)), later(4, "Call mom", Phone.now.plusDays(1).withHour(17).withMinute(0)),
    )
    private val all = routines.map(Plan::of) + tasks
    private val reader = Reader(Lexicon.of(Phone.apps, Phone.people, routines, plans = { all })) { Phone.now }
    private fun plans(s: String, last: Act? = null) = reader.read(s, last).acts.singleOrNull() as? Act.Plans

    private fun check(op: PlanOp, table: String) {
        val bad = table.trimIndent().lines().filter { it.isNotBlank() }.mapNotNull { l ->
            val (s, want) = l.split(" -> ").map { it.trim() }; val a = plans(s); val ask = want.endsWith("?"); val ids = want.removeSuffix("?").split(' ').toSet()
            if (a != null && a.op == op && a.ids.toSet() == ids && a.check == ask && (ids.size == 1 || a.all)) null else "$s -> ${a ?: reader.read(s).acts}, wanted $want"
        }
        assertTrue(bad.joinToString("\n", "\n"), bad.isEmpty())
    }

    @Test fun deletes() = check(PlanOp.DROP, """
        delete the umbrella rule -> r1
        delete my study routine -> r-study
        get rid of the wind down routine -> r-night
        cancel my medicine reminder -> task:2
        cancel the reminder to call mom -> task:4
        cancel the reminder to call my mother -> task:4
        remove the rent reminder -> task:3
        delete the 10 pm routine -> r2
        delete the reminder for tomorrow -> task:4
        please delete the pill reminder -> task:2?
        remove the reminder about paying the rent -> task:3
        forget the reminder about water -> task:1
        hey tara can you delete the routine that opens spotify -> r3
        delete the rule with the headphones price -> r4
        i want you to delete my morning routine -> r5
        clear all my reminders -> r1 task:1 task:2 task:3 task:4
        delete all my reminders -> r1 task:1 task:2 task:3 task:4
        delete the umbrella and the water reminder -> r1 task:1
        medicine reminder hatao -> task:2
    """)

    @Test fun switchesOff() = check(PlanOp.OFF, """
        switch off the umbrella rule -> r1
        turn off my umbrella reminder -> r1
        turn the umbrella reminder off -> r1
        stop reminding me to drink water -> task:1
        don't remind me about the umbrella any more -> r1
        you don't need to remind me about the rent -> task:3
        stop telling me to take my medicine -> task:2
        stop reminding me about my pills -> task:2?
        stop reminding me when it rains -> r1
        stop opening Spotify when I plug in my headphones -> r3
        don't turn on do not disturb at 10 pm any more -> r2
        stop turning on do not disturb every night at 10 -> r2
        pause the water reminder -> task:1
        switch off wind down -> r-night
        stop watching the price of headphones -> r4
        stop looking for headphones -> r4
        disable the do not disturb routine -> r2
        no more water reminders please -> task:1
        i don't need the water reminder any more -> task:1
        umbrella rule off karo -> r1
        water wala reminder band karo -> task:1
        quit reminding me about the rent -> task:3
        can you please stop the reminder for my medicine -> task:2
        turn off all my reminders -> r1 task:1 task:2 task:3 task:4
    """)

    @Test fun switchesOn() = check(PlanOp.ON, """
        switch my morning routine on again -> r5
        turn the morning routine back on -> r5
        enable the morning routine -> r5
        resume my morning routine -> r5
        turn on the morning routine -> r5
    """)

    @Test fun shows() {
        for (s in listOf("what routines do i have", "show my routines", "list my rules", "what do you do by yourself", "which rules are on")) { val a = plans(s); assertTrue("$s: $a", a?.op == PlanOp.SHOW && a.ids.size > 4) }
        for (s in listOf("show me all my reminders", "which reminders are set", "do i have any reminders", "what reminders do i have", "are there any reminders for tomorrow")) { val a = plans(s); assertTrue("$s: $a", a?.op == PlanOp.SHOW && a.ids.all { it == "r1" || it.startsWith("task") }) }
        assertEquals(listOf("r-night"), plans("what does my wind down routine do")?.ids)
    }

    @Test fun asksOrSaysSo() {
        for (s in listOf("delete the reminder", "cancel a reminder")) { val a = plans(s)!!; assertTrue("$s: $a", a.op == PlanOp.DROP && a.ids.size == 5 && !a.all) }
        // "Stop reminding me" may well have been said to somebody else, so nothing happens without a question.
        assertTrue(plans("stop reminding me")!!.let { it.ids.size > 1 && !it.all })
        val none = plans("delete my gym routine")!!; assertTrue(none.ids.isEmpty()); assertEquals("gym", none.name)
        for (s in listOf("don't delete my study routine", "do not switch off the umbrella rule", "please don't cancel the rent reminder")) assertTrue(s, reader.read(s).declined)
    }

    @Test fun leavesEverythingElseAlone() {
        val wrong = listOf("turn off do not disturb", "stop", "stop it", "stop the music", "stop the timer", "turn off the torch", "delete this photo", "cancel the alarm", "delete my last note", "remove milk from my shopping list", "stop playing",
            "turn off wifi", "don't turn on the torch", "show me a good morning routine for dry skin", "search for a workout routine on youtube", "what is a good night routine", "remind me to drink water at 5", "every morning at 8 remind me to drink water",
            "remind me tomorrow to delete the old photos", "uninstall spotify", "open spotify", "play morning raga", "what's the rule for offside in football", "don't tell me what to do", "send a message to priya saying don't forget the umbrella",
            "turn off notifications", "cancel my order", "switch off the phone", "cancel my uber", "note delete the old files", "turn off the lights", "stop the video", "don't open spotify", "turn on do not disturb", "i don't want to go there any more",
            "take medicine", "how do i drink more water", "cancel", "delete the message", "stop recording", "never mind", "no", "turn the brightness down", "what is the price of headphones", "is it going to rain", "delete the second photo").mapNotNull { s -> reader.read(s).takeIf { r -> r.acts.any { it is Act.Plans } }?.let { "$s -> ${it.acts}" } }
        assertTrue(wrong.joinToString("\n", "\n"), wrong.isEmpty())
        assertEquals(Act.Run("r-study", "physics"), reader.read("study physics").acts.single()); assertEquals(Act.Run("r-night"), reader.read("run wind down").acts.single())
        for (s in listOf("start my wind down routine", "turn on wind down")) assertEquals(s, Act.Run("r-night"), reader.read(s).acts.singleOrNull())
    }

    /** Reminders are talked about as well. Only a wish to her may change one. */
    @Test fun neverTakesTalkForAWish() {
        val wrong = listOf("text rahul please cancel the reminder", "message priya saying delete the umbrella rule", "tell rahul to stop reminding me", "tell priya to switch off the water reminder", "send amma don't delete the medicine reminder", "note remove the rule about the umbrella",
            "remind me to delete the old reminders tomorrow", "remind me tomorrow at 5 to cancel my gym routine", "remind me to stop drinking coffee", "don't let me forget to cancel the rent reminder", "i don't want to forget it so remind me to call mom at 5", "every sunday remind me to check my routine",
            "why is my umbrella reminder not working", "my water reminder did not come today", "the medicine reminder is not on time", "what happens if i delete the routine", "should i delete the umbrella rule", "is the water reminder not on", "did you delete the umbrella rule",
            "don't tell mom about the surprise", "stop telling mom about the rent", "stop reminding priya", "don't eat", "don't drink the water", "stop drinking water", "stop the medicine", "search how to delete a reminder", "translate delete the reminder to hindi", "type cancel the reminder",
            "when i plug in my headphones stop the reminder", "i drink a lot of water", "i took my medicine", "never mind the umbrella", "the rules are not clear to me", "that is against the rules", "i always forget my reminders", "i keep forgetting the rent", "the routine is clear now").mapNotNull { t -> reader.read(t).takeIf { r -> r.acts.any { it is Act.Plans && it.op != PlanOp.SHOW } }?.let { "$t -> ${it.acts}" } }
        assertTrue(wrong.joinToString("\n", "\n"), wrong.isEmpty())
        // The music is one thing, and the water another.
        assertTrue(reader.read("stop the music and remind me to drink water").acts.none { it is Act.Plans }); val two = reader.read("stop the music and delete the umbrella rule").acts
        assertEquals(Act.Media(MediaOp.PAUSE), two[0]); assertEquals(listOf("r1"), (two[1] as Act.Plans).ids); assertTrue(reader.read("how do i delete a reminder").acts.single() is Act.Answer)
    }

    @Test fun worksOnFromThere() {
        val shown = Act.Plans(PlanOp.SHOW, listOf("r1", "r2", "r3"), all = true)
        assertEquals(listOf("r2"), plans("delete the second one", shown)?.ids); assertEquals(PlanOp.OFF, plans("switch off the last one", shown)?.op); assertEquals(listOf("r3"), plans("switch off the last one", shown)?.ids)
        val off = Act.Plans(PlanOp.OFF, listOf("r1"), "Take an umbrella")
        for (s in listOf("switch it on again", "turn it back on", "turn that on again")) assertEquals(s, PlanOp.ON, plans(s, off)?.op); assertEquals(PlanOp.DROP, plans("delete it", off)?.op)
        // What follows is a wish of its own.
        val two = reader.read("delete the umbrella rule and set a timer for 5 minutes").acts; assertEquals(listOf("r1"), (two[0] as Act.Plans).ids); assertEquals(Act.Timer(300), two[1])
    }

    @Test fun movesToAnotherTime() {
        for ((s, id, time) in listOf(Triple("move the medicine reminder to 9 pm", "task:2", "21:00"), Triple("change my morning routine to 7 am", "r5", "07:00"), Triple("set the umbrella rule for 8 am", "r1", "08:00"), Triple("can you move the rent reminder to tomorrow at 10 am", "task:3", "10:00"))) {
            val a = plans(s)!!; assertEquals(s, PlanOp.MOVE, a.op); assertEquals(s, listOf(id), a.ids); assertEquals(s, time, a.to!!.time)
        }
        // Appointments are in the calendar, and a rule for headphones has no time.
        for (s in listOf("move my appointment to 5 pm", "set the volume to 5", "change the brightness to 40", "set an alarm for 7", "remind me at 7 to call mom")) assertNull(s, plans(s))
        assertEquals(listOf("task:1"), plans("move the water reminder to 5 pm")?.ids)
    }

    @Test fun findsWhatIsThere() {
        assertEquals(listOf("task:4"), plans("is there a reminder for mom")?.ids); assertEquals(listOf("task:2"), plans("when do you remind me about the medicine")?.ids)
        val none = plans("do i have a reminder for the dentist")!!; assertTrue(none.ids.isEmpty() && none.op == PlanOp.SHOW)
        assertTrue("task:4" in plans("show me my reminders for tomorrow")!!.ids && "task:3" !in plans("show me my reminders for tomorrow")!!.ids)
        assertNull(plans("is there a rule for offside in football"))
    }

    /** Words that mean nearly the same, out of the table she reads with, and none of it written down anywhere. */
    @Test fun knowsRelatedWords() {
        val s = Sense.own!!
        for ((a, b) in listOf("pill" to "medicine", "raining" to "rain", "umbrella" to "rain", "gym" to "workout", "night" to "evening", "cost" to "price")) assertTrue("$a and $b: ${s.near(a, b)}", s.near(a, b) > .27f)
        for ((a, b) in listOf("pill" to "rent", "umbrella" to "medicine", "torch" to "water", "music" to "bank", "mother" to "exam")) assertTrue("$a and $b: ${s.near(a, b)}", s.near(a, b) < .2f)
        assertEquals(0f, s.near("qxzv", "water"))
    }

    @Test fun knowsItsOwnWords() {
        for (a in listOf(Act.Plans(PlanOp.DROP, listOf("r-night"), "Wind down"), Act.Plans(PlanOp.OFF, listOf("r-night"), "Wind down"))) assertEquals(a, reader.read(Say.line(a)).acts.single())
        assertEquals("Every 2 hours, 8 am to 10 pm", Standing.line(tasks[0], Phone.now)); assertEquals("When headphones connect", Standing.line(Plan.of(routines[4]), Phone.now)); assertEquals("Only when you ask for it", Standing.line(Plan.of(routines[1]), Phone.now))
        assertTrue(Standing.line(tasks[3], Phone.now).startsWith("Tomorrow")); assertTrue(Standing.line(Plan.of(routines.last()), Phone.now).endsWith("Switched off"))
        assertNull(reader.read("what's the weather").acts.firstOrNull { it is Act.Plans })
    }
}
