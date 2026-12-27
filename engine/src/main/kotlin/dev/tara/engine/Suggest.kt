package dev.tara.engine

import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** One thing that was done and when. The log never leaves the phone. */
data class Deed(val text: String, val acts: List<Act>, val at: LocalDateTime)

/** Finishes a request while it is being typed, from what this phone knows and what its owner usually does. */
class Suggest(private val lexicon: Lexicon, private val log: List<Deed> = emptyList()) {

    private val past: List<Pair<String, Int>> by lazy {
        log.filter { d -> d.acts.isNotEmpty() && d.acts.none { it is Act.Ask || it is Act.Self } && d.text.length in 3..60 }
            .groupBy { Names.plain(it.text) }.map { (_, v) -> v.maxBy { it.at }.text.trim() to v.size }.sortedByDescending { it.second }.take(200)
    }

    /** What someone may want on the screen they are looking at. Everything here can be sent as it is. */
    fun about(s: Scene, app: String): List<String> {
        val words = s.nodes.filter { s.visible(it) && it.text.isNotBlank() }; val said = (app + " " + words.joinToString(" ") { it.text }.take(3000)).lowercase()
        val out = LinkedHashSet<String>()
        if (Regex("\\b(chess|checkers|draughts|sudoku|ludo|2048|solitaire|tic.?tac|minesweeper|connect 4|puzzle|your turn|new game|play again)\\b").containsMatchIn(said)) { out += "play this game for me"; out += "what's the best move" }
        // A conversation: somewhere to write, something to send it with, and what the other side said.
        if (s.nodes.any { it.editable && s.visible(it) && Regex("message|reply|chat|comment").containsMatchIn((it.hint + " " + it.text + " " + it.id).lowercase()) } && words.size >= 4) { out += "draft a reply"; out += "summarise this chat" }
        if (s.nodes.any { it.editable && it.focused && it.text.length > 12 && !it.password }) { out += "fix my grammar"; out += "make it polite" }
        if (Regex("youtube").containsMatchIn(app.lowercase())) { out += "skip ads on YouTube"; out += "like this video" }
        if (words.sumOf { it.text.length } > 600) { out += "summarise this"; out += "read this out loud" }
        if (Regex("\\b(downloading|uploading|installing|loading|\\d{1,2}%)").containsMatchIn(said)) out += "tell me when it's done"
        if (words.size >= 3 && "summarise this chat" !in out) out += "explain this screen"
        out += "show numbers"
        return out.take(3)
    }

    fun complete(typed: String, limit: Int = 4): List<String> {
        val lead = typed.trimStart()
        if (lead.isBlank()) return emptyList()
        val said = Words.split(lead)
        val folded = said.map { it.low }
        val out = LinkedHashMap<String, Int>()
        fun offer(text: String, base: Int) {
            val fit = fit(folded, text) ?: return
            val key = text.trim()
            if (Names.plain(key) == folded.joinToString(" ")) return
            val s = base + fit
            if (s > (out[key] ?: 0)) out[key] = s
        }
        for ((text, times) in past) offer(text, 60 + minOf(times, 10) * 4)
        for (r in lexicon.routines) offer(if (r.takesItem && r.sample != null) "${r.name} ${r.sample}" else r.name, 62)

        // "call pri" should offer people, "open spo" should offer apps
        val verb = folded.first()
        val rest = if (folded.size > 1 || lead.endsWith(" ")) Words.slice(lead, said, 1, said.size) else null
        if (rest != null) {
            val shown = lead.substring(0, said[0].end)
            if (verb in setOf("call", "text", "message", "whatsapp", "phone", "ring", "msg", "email"))
                people(rest).forEachIndexed { i, p -> out["$shown ${p.name}"] = 96 - i }
            if (verb in setOf("open", "launch", "start", "uninstall"))
                apps(rest).forEachIndexed { i, a -> out["$shown ${a.label}"] = 94 - i }
        } else if (verb.length >= 2) {
            apps(verb).take(2).forEachIndexed { i, a -> out["Open ${a.label}"] = 66 - i }
            people(verb).take(1).forEach { p -> out["Call ${p.name}"] = 58 }
        }
        IDEAS.forEachIndexed { i, idea -> offer(idea, 40 - i / 12) }
        return out.entries.sortedByDescending { it.value }.map { it.key }.distinctBy { Names.plain(it) }.take(limit)
    }

    /** Every typed word has to start a word of [text], in order. Starting at the beginning counts for more. */
    private fun fit(typed: List<String>, text: String): Int? {
        val w = Words.split(text).map { it.low }
        for (s in 0..w.size - typed.size) {
            if (typed.indices.all { i -> if (i == typed.lastIndex) w[s + i].startsWith(typed[i]) else w[s + i] == typed[i] }) return if (s == 0) 30 else if (typed.last().length >= 3) 8 else null
        }
        return null
    }

    private fun people(q: String): List<Person> =
        if (q.isBlank()) lexicon.people.filter { it.starred }.take(4)
        else lexicon.people.filter { p -> Names.plain(p.name).let { n -> val f = Names.plain(q); n.startsWith(f) || n.contains(" $f") } }.sortedByDescending { it.starred }.take(4)
            .ifEmpty { Names.rank(q, lexicon.people, 0.8) { it.name }.take(2).map { it.item } }

    private fun apps(q: String): List<AppName> =
        if (q.isBlank()) emptyList()
        else lexicon.apps.filter { a -> Names.plain(a.label).let { n -> val f = Names.plain(q); n.startsWith(f) || n.contains(" $f") } }.sortedBy { it.label.length }.take(3)

    /** What to offer before anything is typed: what this person tends to do at this hour, then the rest of the day. */
    fun likely(now: LocalDateTime, limit: Int = 4): List<String> {
        // "Play this game" only makes sense while the game is on the screen, and once isn't a habit yet.
        val recent = log.filter { it.at.isAfter(now.minusDays(30)) && it.acts.isNotEmpty() && it.acts.none { a -> a is Act.Self || a is Act.Teach || a is Act.Job && a.roam || a is Act.Ask || a is Act.Answer || a is Act.Tell && a.fact == Fact.DEEDS || a is Act.Watch || a is Act.Draw || a.needsScreen && !(a is Act.Game && a.name != null) && !(a is Act.Job && a.app != null) } && it.text.length in 3..48 && !HERE.containsMatchIn(it.text) }
        val mine = recent.groupBy { Names.plain(it.text) }.filter { (_, v) -> v.size >= 3 || v.map { it.at.toLocalDate() }.distinct().size >= 2 }.map { (_, v) ->
            val near = v.count { minutesApart(it.at.toLocalTime(), now.toLocalTime()) <= 75 }
            val fresh = 1.0 / (1 + ChronoUnit.DAYS.between(v.maxOf { it.at }, now))
            v.maxBy { it.at }.text.trim() to near * 3 + v.size + fresh
        }.filter { it.second > 2.5 }.sortedByDescending { it.second }.map { it.first }
        val hour = now.hour
        val fallback = when (hour) {
            in 5..10 -> listOf("What's on my calendar", "Weather today", "Play music", "Read my notifications")
            in 11..16 -> listOf("Timer for 25 minutes", "Silent for 1 hour", "Battery level", "Remind me to drink water in 1 hour")
            in 17..20 -> listOf("Play music", "Weather tomorrow", "Navigate home", "Add milk to my shopping list")
            else -> listOf("Alarm for 7 am", "Turn on Do Not Disturb", "Brightness 10%", "Turn off Wi-Fi in 30 minutes")
        }
        return (mine + fallback).distinctBy { Names.plain(it) }.take(limit)
    }

    companion object {
        private val HERE = Regex("""(?i)\b(this|that|these|those|here|it)\b""")
        /** What people don't expect a phone to do for them, one or two a day among the everyday things. */
        val SHOW = listOf("Show me how to make the text bigger", "Draw a sailing boat", "Take a selfie, put a crown on me", "Play chess for me", "Write a birthday wish for a friend", "Tell me a story in five lines", "Draw a cat on a windowsill", "Give me three ideas for dinner", "Explain black holes simply", "Draw a mountain at sunset", "Write an email asking for a day off", "Quiz me on capitals")
        fun minutesApart(a: LocalTime, b: LocalTime): Int = abs(ChronoUnit.MINUTES.between(a, b).toInt()).let { minOf(it, 1440 - it) }

        val IDEAS = """
            Turn on the torch|Timer for 10 minutes|Alarm for 7 am|Brightness 50%|Volume 40%|Turn off Wi-Fi|Turn on Bluetooth|Turn on Do Not Disturb|Silent for 1 hour|Vibrate mode|Mute|Pause music
            Next song|Play music|Play lofi on Spotify|Play Arijit Singh on YouTube|Take a screenshot|Lock the phone|Read my notifications|Copy the code|Battery level|How much storage is left
            Remind me to drink water in 1 hour|Remind me tomorrow at 9 am to pay rent|What's on my calendar|Add event lunch tomorrow at 1 pm|Weather tomorrow|Navigate home|Coffee near me|Directions to the airport
            Add milk to my shopping list|Show my shopping list|Note|Show my notes|Translate good morning to Kannada|100 USD in INR|15% of 2400|5 km in miles|Time in New York|Days until 1 January
            Dark mode on|Airplane mode on|Turn on hotspot|Turn on battery saver|Auto rotate off|Open settings|Open display settings|Recent apps|Go home|Go back|Scroll down|Read this screen
            Search|Search YouTube for|Take a selfie|Record a video|Scan QR code|Start the stopwatch|Snooze|Stop the alarm|Show timers|Cancel the timer|Add 5 minutes to the timer|Undo
            When I plug in headphones play music|When battery is below 20% turn on battery saver|Every weekday at 7 am turn off Do Not Disturb|Show my routines|Show my reminders|Turn off Wi-Fi in 30 minutes|Flip a coin|Roll a dice
            Show me how to turn on dark mode|Show me how to change my ringtone|Show me how to change the wallpaper|Copy the text from this picture
            Teach you something|What can you do|Split 1800 between 4|Louder|Quieter|Brighter|Dimmer|Mute notifications|Reply|Call|Text|WhatsApp
        """.trim().split('|', '\n').map { it.trim() }
    }
}

/** Something the person keeps doing by hand that Tara could do for them. */
sealed interface Habit {
    val acts: List<Act>
    val seen: Int
    /** The same acts at about the same time on most days. */
    data class AtTime(override val acts: List<Act>, val time: String, val days: Set<Int>, override val seen: Int) : Habit
    /** The same few acts, one after another, again and again. */
    data class Together(override val acts: List<Act>, override val seen: Int) : Habit
}

/** Notices routines worth automating. Runs entirely on the phone, on a log the owner can read and erase. */
object Habits {
    private fun plain(a: Act) = !a.hasGap() && a.care != Care.ASK && when (a) {
        is Act.Self, is Act.Ask, is Act.Rewrite, is Act.Draft, is Act.Answer, is Act.Convert, is Act.Tell, is Act.Chance, is Act.Automate, is Act.Teach, is Act.Notes, is Act.Copy, is Act.Tap, is Act.Type,
        is Act.Scroll, is Act.Zoom, Act.Letters, is Act.Touch, is Act.Press, is Act.Reply, is Act.Remind, is Act.Event, is Act.Later, is Act.Alarms, is Act.TimerControl, is Act.Translate, is Act.ReadScreen -> false
        else -> true
    }

    fun find(log: List<Deed>, now: LocalDateTime, known: List<Routine> = emptyList()): List<Habit> {
        val recent = log.filter { it.at.isAfter(now.minusDays(21)) && it.at.isBefore(now.plusMinutes(1)) && it.acts.isNotEmpty() && it.acts.all(::plain) }.sortedBy { it.at }
        val out = ArrayList<Habit>()

        for ((acts, deeds) in recent.groupBy { it.acts }) {
            // Slide over the times of day and keep the tightest crowd.
            val times = deeds.map { it.at.toLocalTime() }
            val centre = times.maxByOrNull { c -> deeds.filter { Suggest.minutesApart(it.at.toLocalTime(), c) <= 25 }.map { it.at.toLocalDate() }.distinct().size } ?: continue
            val close = deeds.filter { Suggest.minutesApart(it.at.toLocalTime(), centre) <= 25 }
            val dates = close.map { it.at.toLocalDate() }.distinct()
            if (dates.size < 4) continue
            val on = dates.map { it.dayOfWeek.value }.toSet()
            val days = when { on.all { it in Times.WORK } -> Times.WORK; on.all { it in Times.REST } -> Times.REST; else -> Times.ALL }
            val mean = close.map { it.at.toLocalTime().toSecondOfDay().let { s -> if (centre.toSecondOfDay() - s > 43_200) s + 86_400 else if (s - centre.toSecondOfDay() > 43_200) s - 86_400 else s } }.average()
            val at = LocalTime.ofSecondOfDay(((Math.round(mean / 300) * 300) % 86_400 + 86_400) % 86_400)
            val time = "%02d:%02d".format(at.hour, at.minute)
            if (known.any { r -> (r.trigger as? Trigger.At)?.let { Suggest.minutesApart(LocalTime.parse(it.time), at) <= 45 } == true && r.acts.containsAll(acts) }) continue
            out += Habit.AtTime(acts, time, days, dates.size)
        }

        // Runs of two to four acts, each within three minutes of the last.
        val runs = HashMap<List<Act>, MutableSet<Long>>()
        for (i in recent.indices) {
            val acts = ArrayList(recent[i].acts)
            for (j in i + 1 until minOf(recent.size, i + 4)) {
                if (ChronoUnit.SECONDS.between(recent[j - 1].at, recent[j].at) > 180) break
                acts += recent[j].acts
                if (acts.distinct().size == acts.size) runs.getOrPut(acts.toList()) { HashSet() } += recent[i].at.toLocalDate().toEpochDay()
            }
        }
        runs.filter { it.value.size >= 3 }.entries.sortedWith(compareByDescending<Map.Entry<List<Act>, Set<Long>>> { it.key.size }.thenByDescending { it.value.size }).forEach { (acts, seen) ->
            if (out.none { it is Habit.Together && it.acts.containsAll(acts) } && known.none { it.acts == acts }) out += Habit.Together(acts, seen.size)
        }
        return out.sortedByDescending { it.seen }
    }
}
