package dev.tara.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/** An act in words. [big] is set large, [small] sits under it. */
data class Phrase(val big: String, val small: String? = null)

/** Every sentence Tara writes about numbers, times and acts comes from here, so they always read the same way. */
object Say {
    /** 1,00,000 rather than 100,000. The app sets this from the phone's region. */
    @Volatile var indian = true

    // ---- Numbers and times ----

    /** Up to [places] decimals. With [fixed], a value that isn't whole keeps all of them, as prices do. */
    fun number(v: Double, places: Int = 10, fixed: Boolean = false): String {
        if (!v.isFinite()) return "—"
        val clean = BigDecimal(v).round(MathContext(14, RoundingMode.HALF_UP))
        if (abs(v) >= 1e15 || (v != 0.0 && abs(v) < 1e-9)) {
            val power = clean.precision() - clean.scale() - 1
            return "${clean.movePointLeft(power).round(MathContext(5)).stripTrailingZeros().toPlainString()} × 10^$power"
        }
        val cut = clean.setScale(places, RoundingMode.HALF_UP)
        val bare = cut.stripTrailingZeros()
        val s = (if (fixed && bare.scale() > 0) cut else bare).toPlainString()
        val minus = s.startsWith("-")
        val whole = s.removePrefix("-").substringBefore('.')
        val rest = if (s.contains('.')) "." + s.substringAfter('.') else ""
        return (if (minus && s.any { it in '1'..'9' }) "−" else "") + group(whole) + rest
    }

    fun number(n: Long) = (if (n < 0) "−" else "") + group(abs(n).toString())

    private fun group(digits: String): String {
        if (digits.length <= 3) return digits
        val tail = digits.takeLast(3)
        val head = digits.dropLast(3)
        return head.reversed().chunked(if (indian) 2 else 3).joinToString(",").reversed() + "," + tail
    }

    fun count(n: Long, unit: String) = "${number(n)} $unit${if (n == 1L) "" else "s"}"

    fun time(t: LocalTime): String {
        val h = if (t.hour % 12 == 0) 12 else t.hour % 12
        return "$h:%02d %s".format(t.minute, if (t.hour < 12) "am" else "pm")
    }

    fun day(d: LocalDate, today: LocalDate?, full: Boolean = false): String {
        if (today != null) when (ChronoUnit.DAYS.between(today, d)) {
            0L -> return "today"
            1L -> return "tomorrow"
            in 2..6 -> if (!full) return d.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
        }
        val year = today == null || d.year != today.year
        return d.format(DateTimeFormatter.ofPattern(if (year) "d MMMM yyyy" else if (full) "d MMMM" else "EEE d MMM", Locale.ENGLISH))
    }

    /** 90 becomes "1 min 30 s", 600 becomes "10 minutes". */
    fun span(seconds: Long): String {
        val d = seconds / 86_400
        val h = seconds % 86_400 / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        val parts = listOf(d to "day", h to "hour", m to "minute", s to "second").filter { it.first > 0 }
        if (parts.isEmpty()) return "0 seconds"
        if (parts.size == 1) return count(parts[0].first, parts[0].second)
        return parts.joinToString(" ") { (n, u) -> "$n " + when (u) { "day" -> if (n == 1L) "day" else "days"; "hour" -> "h"; "minute" -> "min"; else -> "s" } }
    }

    /** 754 becomes "12:34", for clocks that tick. */
    fun clock(seconds: Long): String {
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val dayFull = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    fun days(d: Set<Int>): String = when {
        d.isEmpty() -> ""
        d.size == 7 -> "every day"
        d == Times.WORK -> "weekdays"
        d == Times.REST -> "weekends"
        d.size == 1 -> "every ${dayFull[d.first() - 1]}"
        else -> d.sorted().joinToString(", ") { dayNames[it - 1] }
    }

    fun moment(m: Moment, now: LocalDateTime): String {
        m.inSeconds?.let { return if (it == 0L) "right then" else "in ${span(it)}" }
        m.every?.let { return "every ${if (it == 3600L) "hour" else span(it)}, 8 am to 10 pm" }
        val at = m.next(now)
        if (m.days.isNotEmpty()) return "${days(m.days)}, ${time(at.toLocalTime())}"
        return "${day(at.toLocalDate(), now.toLocalDate())}, ${time(at.toLocalTime())}"
    }

    fun trigger(t: Trigger): String = when (t) {
        is Trigger.At -> "At ${time(LocalTime.parse(t.time))}, ${days(t.days)}"
        is Trigger.Charging -> if (t.plugged) "When you plug in" else "When you unplug"
        is Trigger.Battery -> if (t.below) "When the battery drops to ${t.percent}%" else if (t.percent >= 100) "When the battery is full" else "When the battery reaches ${t.percent}%"
        is Trigger.Headphones -> if (t.connected) "When headphones connect" else "When headphones disconnect"
        is Trigger.AppOpened -> "When you open ${t.app}"
        is Trigger.Notified -> "When ${t.from} messages you"
        Trigger.FirstUnlock -> "At your first unlock of the day"
        is Trigger.Wifi -> if (t.connected) "When Wi-Fi connects" else "When Wi-Fi drops"
        is Trigger.Seen -> "When “${t.text}” shows up${t.app?.let { " in $it" } ?: ""}"
    }

    /** What to say once a trigger has gone off. */
    fun happened(t: Trigger): String = when (t) {
        is Trigger.At -> "It's ${time(LocalTime.parse(t.time))}"
        is Trigger.Charging -> if (t.plugged) "Charging" else "Unplugged"
        is Trigger.Battery -> if (!t.below && t.percent >= 100) "The battery is full" else "The battery is at ${t.percent}%"
        is Trigger.Headphones -> if (t.connected) "Headphones connected" else "Headphones disconnected"
        is Trigger.AppOpened -> "${t.app} is open"
        is Trigger.Notified -> "Something from ${t.from}"
        Trigger.FirstUnlock -> "Good morning"
        is Trigger.Wifi -> if (t.connected) "Wi-Fi connected" else "Wi-Fi dropped"
        is Trigger.Seen -> "“${t.text}” is on the screen"
    }

    private fun up(s: String) = s.replaceFirstChar(Char::uppercase)
    private fun onOff(s: Switch, name: String) = when (s) { Switch.ON -> "$name on"; Switch.OFF -> "$name off"; Switch.TOGGLE -> "Switch ${if (name == "Do Not Disturb") name else name.replaceFirstChar { c -> if (name.getOrNull(1)?.isUpperCase() == true || name.contains("-")) c else c.lowercaseChar() }}" }
    private fun quote(s: String) = "“$s”"
    private val soundName = mapOf(Sound.MEDIA to "volume", Sound.RING to "ring volume", Sound.ALARM to "alarm volume", Sound.NOTIFICATION to "notification volume", Sound.CALL to "call volume")

    fun fact(f: Fact, radio: Radio? = null) = when (f) {
        Fact.BATTERY -> "Battery"; Fact.STORAGE -> "Free space"; Fact.MEMORY -> "Memory"; Fact.NETWORK -> "Connection"; Fact.TIME -> "Time"; Fact.DATE -> "Date"
        Fact.DEVICE -> "This phone"; Fact.UPTIME -> "Time since restart"; Fact.NEXT_ALARM -> "Next alarm"; Fact.VOLUME -> "Volume"; Fact.NOW_PLAYING -> "Now playing"; Fact.RADIO -> radio?.label ?: "Status"; Fact.DEEDS -> "What Tara did"
    }

    fun language(code: String) = Reader.languages.entries.firstOrNull { it.value == code }?.key?.let(::up) ?: code

    fun host(url: String) = url.substringAfter("://").removePrefix("www.").substringBefore('/').substringBefore('?')

    /** What an act is about to do. [name] turns a routine's id into its name. */
    /** Spoken words often arrive without any capitals. Whoever reads the message shouldn't notice that. */
    fun neat(s: String): String = s.trim().let { t -> if (t.any(Char::isUpperCase)) t else t.replace(Regex("(?<![\\p{L}'’])i(?=$|[\\s,.!?]|['’](?:m|ll|ve|d)\\b)"), "I").replaceFirstChar(Char::uppercase) }

    fun plan(a: Act, now: LocalDateTime = LocalDateTime.now(), name: (String) -> String = { it }): Phrase = when (a) {
        is Act.Torch -> Phrase(onOff(a.to, "Torch"))
        is Act.Brightness -> when {
            a.auto != null -> Phrase(if (a.auto) "Auto brightness on" else "Auto brightness off")
            a.level == null || a.level == Level(0, true) -> Phrase("Brightness")
            a.level.relative -> Phrase(if (a.level.percent > 0) "Brighter" else "Dimmer", "${if (a.level.percent > 0) "Up" else "Down"} ${abs(a.level.percent)}%")
            else -> Phrase("Brightness ${a.level.percent}%")
        }
        is Act.ScreenTimeout -> Phrase("Screen off after ${span(a.seconds)}")
        is Act.Volume -> if (a.level.relative) Phrase(if (a.level.percent > 0) "Louder" else "Quieter", "${up(soundName.getValue(a.sound))} ${if (a.level.percent > 0) "up" else "down"} ${abs(a.level.percent)}%")
            else Phrase("${up(soundName.getValue(a.sound))} ${a.level.percent}%")
        is Act.Mute -> Phrase(if (a.to == Switch.OFF) "Unmute" else "Mute", if (a.sound == Sound.MEDIA) null else a.sound.label)
        is Act.Ringer -> Phrase(when (a.mode) { RingMode.SILENT -> "Silent"; RingMode.VIBRATE -> "Vibrate"; RingMode.NORMAL -> "Ringer on" })
        is Act.Quiet -> Phrase(onOff(a.to, "Do Not Disturb"))
        is Act.Media -> Phrase(when (a.op) {
            MediaOp.PLAY -> "Play"; MediaOp.PAUSE -> "Pause"; MediaOp.TOGGLE -> "Play or pause"; MediaOp.NEXT -> "Next track"; MediaOp.PREVIOUS -> "Previous track"; MediaOp.FORWARD -> "Skip ahead"; MediaOp.REWIND -> "Skip back" })
        is Act.Play -> Phrase("Play ${a.query}", "On ${a.site?.label ?: "your music app"}")
        is Act.Timer -> Phrase(span(a.seconds), "Timer" + (a.label?.let { ", $it" } ?: ""))
        is Act.TimerControl -> when (a.op) {
            ClockOp.ADD -> Phrase("${span(a.seconds)} more", "Added to your timer"); ClockOp.STOP -> Phrase("Stop the timer"); ClockOp.PAUSE -> Phrase("Pause the timer"); ClockOp.RESUME -> Phrase("Resume the timer"); else -> Phrase("Your timers") }
        is Act.Stopwatch -> Phrase(when (a.op) { ClockOp.PAUSE -> "Pause the stopwatch"; ClockOp.STOP -> "Reset the stopwatch"; ClockOp.SHOW -> "Stopwatch"; else -> "Start the stopwatch" })
        is Act.Alarm -> {
            val at = LocalTime.of(a.hour, a.minute)
            val next = Moment(time = "%02d:%02d".format(a.hour, a.minute), days = a.days).next(now)
            Phrase(time(at), "Alarm " + (if (a.days.isEmpty()) day(next.toLocalDate(), now.toLocalDate()) else days(a.days)) + (a.label?.let { ", $it" } ?: ""))
        }
        is Act.Alarms -> Phrase(when (a.op) { ClockOp.SNOOZE -> "Snooze"; ClockOp.STOP -> "Stop the alarm"; else -> "Your alarms" })
        is Act.Remind -> Phrase(a.text, "Reminder ${moment(a.at, now)}")
        is Act.Event -> Phrase(a.title, listOfNotNull(a.at?.let { up(moment(it, now)) }, a.place).joinToString(", ").ifEmpty { "New calendar event" })
        is Act.Agenda -> Phrase("Your calendar", up(day(now.toLocalDate().plusDays(a.inDays.toLong()), now.toLocalDate())))
        is Act.Call -> Phrase("${if (a.video) "Video call" else "Call"} ${a.who}", if (a.speaker) "On speaker" else null)
        is Act.Message -> Phrase("${if (a.via == Channel.SMS) "Text" else a.via.label} ${a.who ?: ""}".trim(), a.text?.let(::quote))
        is Act.Mail -> Phrase(if (a.who != null) "Email ${a.who}" else "New email", a.subject ?: a.body?.let(::quote))
        is Act.Inbox -> Phrase(when (a.op) { InboxOp.READ -> "Read notifications"; InboxOp.CLEAR -> "Clear notifications"; InboxOp.FROM -> "Messages from ${a.who}" })
        is Act.Reply -> Phrase(if (a.who != null) "Reply to ${a.who}" else "Reply", quote(a.text))
        Act.CopyCode -> Phrase("Copy the code", "From your latest notification")
        is Act.Share -> Phrase("Share", quote(a.text))
        is Act.Directions -> Phrase("Go to ${a.to}", when (a.by) { Travel.ANY -> "Directions"; Travel.DRIVE -> "By car"; Travel.WALK -> "On foot"; Travel.TRANSIT -> "By public transport"; Travel.BIKE -> "By bike" })
        is Act.Place -> Phrase(up(a.query), "Find on the map")
        is Act.Weather -> Phrase(if (a.place != null) "Weather in ${a.place}" else "Weather", up(day(now.toLocalDate().plusDays(a.inDays.toLong()), now.toLocalDate())))
        is Act.Open -> Phrase("Open ${a.app}")
        is Act.AppInfo -> Phrase("${a.app} info", "Permissions, storage and more")
        is Act.Uninstall -> Phrase("Uninstall ${a.app}", "Android asks you to confirm")
        is Act.Search -> Phrase(a.query, "Search ${a.site.label}")
        is Act.Link -> Phrase(host(a.url), "Open link")
        is Act.Settings -> Phrase(a.page.label)
        is Act.Toggle -> Phrase(onOff(a.to, a.what.label))
        is Act.Press -> Phrase(a.key.label)
        is Act.Camera -> Phrase(when (a.shot) { Shot.PHOTO -> "Take a photo"; Shot.SELFIE -> "Take a selfie"; Shot.VIDEO -> "Record a video"; Shot.SCAN -> "Scan a code" }, "Opens the camera")
        is Act.Tap -> Phrase("${if (a.hold) "Hold" else "Tap"} ${a.label}")
        is Act.Type -> Phrase("Type ${quote(a.text)}", a.into?.let { "Into $it" } ?: if (a.submit) "Then search" else null)
        is Act.Scroll -> Phrase(when (a.way) { Way.UP -> "Scroll up"; Way.DOWN -> "Scroll down"; Way.LEFT -> "Go left"; Way.RIGHT -> "Go right"; Way.TOP -> "Go to the top"; Way.BOTTOM -> "Go to the bottom" })
        is Act.Zoom -> Phrase(if (a.into) "Zoom in" else "Zoom out")
        Act.ReadScreen -> Phrase("Read this screen")
        Act.Trust -> Phrase("Check this message for tricks", "On the phone, and nowhere else")
        Act.Letters -> Phrase("Copy the words", "Out of the picture that is open")
        is Act.Shots -> Phrase("Look through your screenshots", "By what is written on them, and only on the phone")
        is Act.Leaflet -> Phrase("Read the paper", "On the phone, and nowhere else")
        is Act.Drag -> Phrase("Drag ${a.from}", "Onto ${a.to}")
        is Act.Seek -> Phrase("Scroll to ${a.label}")
        is Act.Point -> Phrase("Show me ${a.label}", a.app?.let { "In $it" })
        is Act.Numbers -> Phrase(if (a.to == Switch.OFF) "Hide the numbers" else "Number everything", if (a.to == Switch.OFF) null else "Then say “tap 7”")
        is Act.Job -> if (a.below != null) Phrase("Look what ${a.goal} costs", "And tell you at ${Leaflet.rupees(a.below)} or less") else if (a.back != null) Phrase("Back to ${a.back}", "Without starting again") else if (a.among.isNotEmpty()) Phrase("Compare ${a.goal}", "In ${Say.count(a.among.size.toLong(), "app")} at once") else if (a.roam) Phrase(a.goal, "She looks around and presses nothing that does something") else if (a.show) Phrase("Show you how to ${a.goal.replaceFirstChar(Char::lowercaseChar)}", "She points, you press") else Phrase(up(a.goal), a.app?.let { "In $it" } ?: "On this screen")
        is Act.Game -> if (a.hint) Phrase("Find the best move", "You make it yourself") else Phrase("Play ${a.name ?: "this game"}", "Tap her to stop")
        is Act.Draw -> Phrase("Draw ${a.what}", if (a.here) "On this canvas" else null)
        is Act.Snap -> Phrase(if (a.self) "Take a selfie" else "Take a photo", a.after?.let { "In ${span(it.toLong())}" })
        is Act.Fetch -> Phrase(when (a.from) { Taken.LAST -> "Your latest photo"; Taken.SCREENSHOT -> "Your latest screenshot"; Taken.CHOOSE -> "Choose a photo" }, null)
        is Act.Edit -> Phrase(up(a.how), "On the picture")
        is Act.Post -> Phrase("Post ${if (a.spot == "story") "a story " else ""}${a.app?.let { "on $it" } ?: "it"}", a.words?.let(::quote))
        is Act.Give -> Phrase("Send it to ${a.who ?: "someone"}", listOfNotNull(a.app?.let { "On $it" }, a.words?.let(::quote)).joinToString(", ").ifEmpty { null })
        Act.Keep -> Phrase("Keep the picture", "In your gallery")
        is Act.Watch -> Phrase(if (a.acts.isEmpty()) "Tell you when ${a.what}" else several(a.acts, now, name), if (a.acts.isEmpty()) "Tara keeps an eye on the screen" else "When ${a.what}")
        is Act.Touch -> Phrase(step(a.step), a.step.app)
        is Act.Note -> Phrase(a.text, if (a.list == null) "Save a note" else "Add to ${a.list} list")
        is Act.Notes -> Phrase(if (a.list == null) "Your notes" else "${up(a.list)} list")
        is Act.Forget -> when {
            a.list != null && a.text == null -> Phrase("Empty the ${a.list} list")
            a.list != null -> Phrase("Remove ${a.text}", "From the ${a.list} list")
            a.text == null -> Phrase("Delete all notes")
            a.text == "last" -> Phrase("Delete the last note")
            else -> Phrase("Delete note", quote(a.text))
        }
        is Act.Copy -> Phrase(a.text, "Copy")
        is Act.Tell -> Phrase(fact(a.fact, a.radio))
        is Act.Answer -> Phrase(a.value, a.question)
        is Act.Convert -> Phrase("${number(a.amount)} ${a.from} in ${a.to}", "At today's rate")
        is Act.Translate -> Phrase(a.text, "Into ${language(a.to)}")
        is Act.Chance -> Phrase(when (a.kind) { ChanceKind.COIN -> "Flip a coin"; ChanceKind.DICE -> if (a.times == 1) "Roll a die" else "Roll ${a.times} dice"; ChanceKind.NUMBER -> "Random number"; ChanceKind.PICK -> "Pick one" },
            when (a.kind) { ChanceKind.NUMBER -> "${number(a.from.toLong())} to ${number(a.to.toLong())}"; ChanceKind.PICK -> a.options.joinToString(", "); else -> null })
        is Act.Wait -> Phrase("Wait ${span(a.seconds)}")
        is Act.Briefly -> Phrase(plan(a.act, now, name).big, "${if (a.until.inSeconds != null) "For ${span(a.until.inSeconds)}" else "Until ${moment(a.until, now)}"}, then back")
        is Act.Later -> Phrase(several(a.acts, now, name), up(moment(a.at, now)))
        is Act.Run -> Phrase(name(a.routine), if (a.item != null) "Routine with ${a.item}" else "Routine")
        is Act.Teach -> Phrase(a.name ?: "Teach Tara", "Show it once. Tara repeats it.")
        is Act.Either -> Phrase(several(a.then, now, name).ifBlank { "Nothing" } + (if (a.other.isEmpty()) "" else ", or ${several(a.other, now, name).replaceFirstChar(Char::lowercaseChar)}"), (if (a.other.isEmpty()) "If " else "Depending on whether ") + Whether.say(a.whether))
        is Act.Automate -> Phrase(several(a.acts, now, name), trigger(a.trigger))
        is Act.Self -> Phrase(when (a.op) { SelfOp.UNDO -> "Undo"; SelfOp.AGAIN -> "Do it again"; SelfOp.STOP -> "Stop"; SelfOp.HELP -> "What Tara can do"; SelfOp.SLEEP -> "Stop listening"; SelfOp.WAKE -> "Start listening"; SelfOp.GO_ON -> "Go on"; SelfOp.FRESH -> "Start a new conversation"; SelfOp.SECRET -> "Talk without keeping anything"; SelfOp.UPDATE -> "Look for a new version"; SelfOp.FEEDBACK -> "Send feedback"; SelfOp.STAR -> "Give Tara a star" })
        is Act.Ask -> Phrase(a.text, a.about?.let { "About ${it.what}" })
        is Act.Rewrite -> Phrase(up(a.how), "The text you're writing")
        is Act.Draft -> Phrase(if (a.who != null) "Draft a reply to ${a.who}" else "Draft a reply", a.how?.let(::quote) ?: "You read it before it's sent")
        is Act.Compose -> Phrase(if (a.who != null) "Write to ${a.who}" else "Write an email", up(a.how))
        is Act.Learn -> Phrase(up(a.text), "Keep in mind")
        is Act.Plans -> { val what = if (a.ids.isEmpty()) a.name?.let(::quote) ?: "your routines" else if (a.ids.size == 1) quote(a.name ?: name(a.ids[0])) else if (a.all) "all ${a.ids.size}" else "one of ${a.ids.size}"
            when (a.op) { PlanOp.SHOW -> Phrase(if (a.ids.size == 1) what else "What she does by herself", "Routines and reminders"); PlanOp.OFF -> Phrase("Switch off $what", "You can undo it"); PlanOp.ON -> Phrase("Switch on $what", "Again"); PlanOp.DROP -> Phrase("Delete $what", "You can undo it"); PlanOp.MOVE -> Phrase("Move $what", a.to?.let { "To ${moment(it, now)}" }) } }
        is Act.Yours -> Phrase("That part is yours", a.why)
    }

    /** "Torch off and Do Not Disturb on", or the first few and a count. */
    fun several(acts: List<Act>, now: LocalDateTime = LocalDateTime.now(), name: (String) -> String = { it }): String {
        val w = acts.map { a -> plan(a, now, name).let { p -> when (a) { is Act.Timer -> "${p.big} timer"; is Act.Alarm -> "${p.big} alarm"; is Act.Search -> "Search ${p.big}"; is Act.Note -> "Note ${p.big}"; else -> p.big } } }
        return when {
            w.isEmpty() -> "Nothing"
            w.size == 1 -> w[0]
            w.size == 2 -> "${w[0]} and ${soften(w[1])}"
            w.size == 3 -> "${w[0]}, ${soften(w[1])} and ${soften(w[2])}"
            else -> "${w[0]}, ${soften(w[1])} and ${w.size - 2} more"
        }
    }

    private fun soften(s: String) = if (s.startsWith("Do Not") || s.startsWith("Wi-Fi") || s.startsWith("NFC") || s.startsWith("WhatsApp") || s.startsWith("Bluetooth") || s.getOrNull(1)?.isUpperCase() == true) s else s.replaceFirstChar(Char::lowercase)

    fun step(s: SkillStep): String = when (s.does) {
        Does.OPEN -> "Open ${s.label}"
        Does.TAP -> "Tap ${s.label}"
        Does.HOLD -> "Hold ${s.label}"
        Does.TYPE -> "Type ${quote(s.text.orEmpty())}"
        Does.SCROLL -> "Scroll ${(s.way ?: Way.DOWN).name.lowercase()}"
        Does.BACK -> "Go back"
    }

    // ---- Commands ----

    /** The act as a command. Reading it back gives the same act, which is what makes routines editable as plain text. */
    fun line(a: Act): String = when (a) {
        is Act.Torch -> "${turn(a.to)} torch"
        is Act.Brightness -> when {
            a.auto != null -> "turn ${if (a.auto) "on" else "off"} auto brightness"
            a.level == null || a.level == Level(0, true) -> "brightness"
            a.level.relative -> "${if (a.level.percent > 0) "increase" else "decrease"} brightness by ${abs(a.level.percent)}%"
            else -> "set brightness to ${a.level.percent}%"
        }
        is Act.ScreenTimeout -> "screen off after ${spell(a.seconds)}"
        is Act.Volume -> if (a.level.relative) "${if (a.level.percent > 0) "increase" else "decrease"} ${soundName[a.sound]} by ${abs(a.level.percent)}%" else "set ${soundName[a.sound]} to ${a.level.percent}%"
        is Act.Mute -> "${if (a.to == Switch.OFF) "unmute" else "mute"} ${when (a.sound) { Sound.MEDIA -> "media"; Sound.RING -> "ringer"; Sound.ALARM -> "alarms"; Sound.NOTIFICATION -> "notifications"; Sound.CALL -> "calls" }}"
        is Act.Ringer -> when (a.mode) { RingMode.SILENT -> "silent mode"; RingMode.VIBRATE -> "vibrate mode"; RingMode.NORMAL -> "ring mode" }
        is Act.Quiet -> "${turn(a.to)} do not disturb"
        is Act.Media -> when (a.op) { MediaOp.PLAY, MediaOp.TOGGLE -> "play music"; MediaOp.PAUSE -> "pause music"; MediaOp.NEXT -> "next song"; MediaOp.PREVIOUS -> "previous song"; MediaOp.FORWARD -> "fast forward"; MediaOp.REWIND -> "rewind" }
        is Act.Play -> "play ${a.query}" + (a.site?.let { " on ${it.label}" } ?: "")
        is Act.Timer -> "timer for ${spell(a.seconds)}" + (a.label?.let { " called $it" } ?: "")
        is Act.TimerControl -> when (a.op) { ClockOp.ADD -> "add ${spell(a.seconds)} to the timer"; ClockOp.STOP -> "stop the timer"; ClockOp.PAUSE -> "pause the timer"; ClockOp.RESUME -> "resume the timer"; else -> "show timers" }
        is Act.Stopwatch -> when (a.op) { ClockOp.PAUSE -> "stop the stopwatch"; ClockOp.STOP -> "reset the stopwatch"; else -> "start the stopwatch" }
        is Act.Alarm -> "alarm for ${time(LocalTime.of(a.hour, a.minute))}" + (if (a.days.isEmpty()) "" else " ${every(a.days)}") + (a.label?.let { " called $it" } ?: "")
        is Act.Alarms -> when (a.op) { ClockOp.SNOOZE -> "snooze"; ClockOp.STOP -> "stop the alarm"; else -> "show alarms" }
        is Act.Remind -> "remind me ${at(a.at)} to ${a.text}"
        is Act.Event -> "add event ${a.title}" + (a.at?.let { " ${at(it)}" } ?: "") + (a.place?.let { " at $it" } ?: "")
        is Act.Agenda -> "show my calendar" + when (a.inDays) { 0 -> ""; 1 -> " for tomorrow"; else -> " for ${day(LocalDate.now().plusDays(a.inDays.toLong()), null)}" }
        is Act.Call -> "${if (a.video) "video call" else "call"} ${a.who}" + if (a.speaker) " on speaker" else ""
        is Act.Message -> (if (a.via == Channel.SMS) "text" else a.via.label) + " ${a.who.orEmpty()} ${a.text.orEmpty()}".trimEnd()
        is Act.Mail -> (if (a.who == null) "write an email" else "email ${a.who}") + (a.subject?.let { " about $it" } ?: a.body?.let { " saying $it" } ?: "")
        is Act.Inbox -> when (a.op) { InboxOp.READ -> "read my notifications"; InboxOp.CLEAR -> "clear notifications"; InboxOp.FROM -> "messages from ${a.who}" }
        is Act.Reply -> if (a.who != null) "reply to ${a.who} saying ${a.text}" else "reply ${a.text}"
        Act.CopyCode -> "copy the code"
        is Act.Share -> "share ${a.text}"
        is Act.Directions -> when (a.by) { Travel.ANY -> "navigate to ${a.to}"; Travel.DRIVE -> "drive to ${a.to}"; Travel.WALK -> "walk to ${a.to}"; Travel.TRANSIT -> "directions to ${a.to} by bus"; Travel.BIKE -> "bike to ${a.to}" }
        is Act.Place -> if (a.query.endsWith(" near me")) "find ${a.query}" else "show ${a.query} on the map"
        is Act.Weather -> "weather" + (a.place?.let { " in $it" } ?: "") + if (a.inDays == 1) " tomorrow" else if (a.inDays > 1) " ${day(LocalDate.now().plusDays(a.inDays.toLong()), null)}" else ""
        is Act.Open -> "open ${a.app}"
        is Act.AppInfo -> "app info for ${a.app}"
        is Act.Uninstall -> "uninstall ${a.app}"
        is Act.Search -> if (a.site == Site.WEB) "search ${a.query}" else "search ${a.query} on ${siteWord(a.site)}"
        is Act.Link -> "open ${a.url}"
        is Act.Settings -> when (a.page) { Page.MAIN -> "open settings"; Page.ABOUT -> "about phone"; Page.UPDATE -> "system update"; Page.CALLS -> "recent calls"; Page.APP_UPDATES -> "update my apps"; else -> "open ${pageWord(a.page)} settings" }
        is Act.Toggle -> "${turn(a.to)} ${a.what.label}"
        is Act.Press -> when (a.key) { Key.HOME -> "go home"; Key.BACK -> "go back"; Key.ANSWER -> "pick up the call"; Key.HANGUP -> "end the call"; Key.WIDE -> "full screen"; Key.NARROW -> "exit full screen"; Key.CLEAR -> "close all apps"; Key.RECENTS -> "recent apps"; Key.NOTIFICATIONS -> "open the notification panel"; Key.QUICK_SETTINGS -> "open quick settings"; Key.POWER -> "power menu"; Key.LOCK -> "lock the phone"; Key.SCREENSHOT -> "take a screenshot"; Key.SPLIT -> "split screen"; Key.LAST_APP -> "go to the last app"; Key.KEYBOARD -> "hide the keyboard"; Key.ALL_APPS -> "show all apps" }
        is Act.Camera -> when (a.shot) { Shot.PHOTO -> "take a photo"; Shot.SELFIE -> "take a selfie"; Shot.VIDEO -> "record a video"; Shot.SCAN -> "scan a qr code" }
        is Act.Tap -> "${if (a.hold) "long press" else "tap"} ${a.label}"
        is Act.Type -> "type ${a.text}" + (a.into?.let { " into the $it field" } ?: if (a.submit) " and submit" else "")
        is Act.Zoom -> if (a.into) "zoom in" else "zoom out"
        is Act.Scroll -> when (a.way) { Way.TOP -> "scroll to the top"; Way.BOTTOM -> "scroll to the bottom"; else -> "scroll ${a.way.name.lowercase()}" }
        Act.ReadScreen -> "read this screen"
        Act.Trust -> "is this a scam"
        Act.Letters -> "copy the text from this picture"
        is Act.Leaflet -> a.ask
        is Act.Shots -> a.ask
        is Act.Drag -> "drag ${a.from} to ${a.to}"
        is Act.Seek -> "scroll until ${a.label}"
        is Act.Point -> if (a.app != null) "where is ${a.label} in ${a.app}" else "point to ${a.label}"
        is Act.Numbers -> if (a.to == Switch.OFF) "hide the numbers" else "show numbers"
        is Act.Job -> if (a.back != null) "go back to ${a.back}" else if (a.among.isNotEmpty()) "compare the prices of ${a.goal}" else if (a.roam) a.goal.replaceFirstChar(Char::lowercaseChar) else if (a.show) "show me how to ${a.goal}" else if (a.app != null) "in ${a.app}, ${a.goal}" else "on this screen, ${a.goal}"
        is Act.Game -> if (a.hint) "what is the best move" else "play ${a.name ?: "this game"}"
        is Act.Draw -> "draw ${a.what}" + if (a.here) " on this canvas" else ""
        is Act.Snap -> (if (a.self) "take a selfie" else "take a photo") + (a.after?.let { " in ${span(it.toLong())}" } ?: "")
        is Act.Fetch -> when (a.from) { Taken.LAST -> "use my last photo"; Taken.SCREENSHOT -> "use my last screenshot"; Taken.CHOOSE -> "choose a photo from my gallery" }
        is Act.Edit -> a.how
        is Act.Post -> "post " + (if (a.picture) "the photo" else a.words.orEmpty()) + (a.app?.let { " on $it" } ?: "") + (a.spot?.let { " $it" } ?: "") + if (a.picture && a.words != null) " saying ${a.words}" else ""
        is Act.Give -> "send the photo to ${a.who ?: "someone"}" + (a.app?.let { " on $it" } ?: "") + (a.words?.let { " saying $it" } ?: "")
        Act.Keep -> "keep the photo in my gallery"
        is Act.Watch -> "tell me when ${a.what}"
        is Act.Touch -> step(a.step)
        is Act.Note -> if (a.list == null) "note ${a.text}" else "add ${a.text} to my ${a.list} list"
        is Act.Notes -> if (a.list == null) "show my notes" else "show my ${a.list} list"
        is Act.Forget -> when { a.list != null && a.text == null -> "clear my ${a.list} list"; a.list != null -> "remove ${a.text} from my ${a.list} list"; a.text == null -> "delete all my notes"; a.text == "last" -> "delete the last note"; else -> "delete the note about ${a.text}" }
        is Act.Copy -> "copy ${a.text}"
        is Act.Tell -> when (a.fact) {
            Fact.BATTERY -> "battery level"; Fact.STORAGE -> "how much storage is left"; Fact.MEMORY -> "free memory"; Fact.NETWORK -> "network status"; Fact.TIME -> "what time is it"; Fact.DATE -> "what is the date"; Fact.DEVICE -> "device info"
            Fact.UPTIME -> "uptime"; Fact.NEXT_ALARM -> "next alarm"; Fact.VOLUME -> "volume level"; Fact.NOW_PLAYING -> "what song is this"; Fact.RADIO -> "is ${a.radio?.label} on"; Fact.DEEDS -> "what did you do" }
        is Act.Answer -> a.question
        is Act.Convert -> "${number(a.amount)} ${a.from.name.lowercase()} in ${a.to.name.lowercase()}"
        is Act.Translate -> "translate ${a.text} to ${language(a.to)}"
        is Act.Chance -> when (a.kind) { ChanceKind.COIN -> "flip a coin"; ChanceKind.DICE -> if (a.times == 1) "roll a dice" else "roll ${a.times} dice"; ChanceKind.NUMBER -> "random number between ${a.from} and ${a.to}"; ChanceKind.PICK -> "pick between ${a.options.joinToString(", ")}" }
        is Act.Wait -> "wait ${spell(a.seconds)}"
        is Act.Briefly -> "${line(a.act)} ${if (a.until.inSeconds != null) "for ${spell(a.until.inSeconds)}" else "until ${at(a.until).removePrefix("at ")}"}"
        is Act.Later -> "${a.acts.joinToString(" and ") { line(it) }} ${at(a.at)}"
        is Act.Run -> "run ${a.routine}" + (a.item?.let { " $it" } ?: "")
        is Act.Teach -> "teach you to ${a.name.orEmpty()}"
        is Act.Automate -> a.text
        is Act.Either -> "if ${Whether.say(a.whether).replace("’", "'")} ${a.then.joinToString(" and ") { line(it) }}" + if (a.other.isEmpty()) "" else " otherwise ${a.other.joinToString(" and ") { line(it) }}"
        is Act.Self -> when (a.op) { SelfOp.UNDO -> "undo"; SelfOp.AGAIN -> "again"; SelfOp.STOP -> "stop"; SelfOp.HELP -> "help"; SelfOp.SLEEP -> "stop listening"; SelfOp.WAKE -> "start listening"; SelfOp.GO_ON -> "go on"; SelfOp.FRESH -> "new conversation"; SelfOp.SECRET -> "private conversation"; SelfOp.UPDATE -> "update yourself"; SelfOp.FEEDBACK -> "send feedback about you"; SelfOp.STAR -> "give tara a star" }
        is Act.Ask -> a.text
        is Act.Rewrite -> a.how
        is Act.Draft -> "draft a reply" + (a.who?.let { " to $it" } ?: "") + (a.how?.let { " saying $it" } ?: "")
        is Act.Compose -> a.how
        is Act.Learn -> "from now on, ${a.text}"
        is Act.Plans -> when (a.op) { PlanOp.SHOW -> "show my routines and reminders"; PlanOp.OFF -> "switch off the routine ${a.name ?: ""}"; PlanOp.ON -> "switch on the routine ${a.name ?: ""}"; PlanOp.DROP -> "delete the routine ${a.name ?: ""}"; PlanOp.MOVE -> "move the routine ${a.name ?: ""} to ${a.to?.time?.let { time(LocalTime.parse(it)) } ?: ""}" }.trim()
        is Act.Yours -> a.why
    }

    private fun siteWord(s: Site) = if (s == Site.X) "Twitter" else s.label
    private fun turn(s: Switch) = when (s) { Switch.ON -> "turn on"; Switch.OFF -> "turn off"; Switch.TOGGLE -> "toggle" }
    private fun pageWord(p: Page) = when (p) { Page.DATE -> "date and time"; Page.DATA -> "data usage"; Page.PRINT -> "printing"; else -> p.label.removeSuffix(" settings").removeSuffix(" options").lowercase() }

    /** A duration written out in full, for text that is read back. */
    fun spell(seconds: Long): String {
        val parts = listOf(seconds / 86_400 to "day", seconds % 86_400 / 3600 to "hour", seconds % 3600 / 60 to "minute", seconds % 60 to "second").filter { it.first > 0 }
        return parts.joinToString(" ") { (n, u) -> "$n $u${if (n == 1L) "" else "s"}" }.ifEmpty { "0 seconds" }
    }

    private fun every(d: Set<Int>) = when { d.size == 7 -> "every day"; d == Times.WORK -> "every weekday"; d == Times.REST -> "every weekend"; else -> "every " + d.sorted().joinToString(" and ") { dayFull[it - 1] } }

    private fun at(m: Moment): String {
        m.inSeconds?.let { return "in ${spell(it)}" }
        m.every?.let { return "every ${spell(it)}" }
        val t = m.time?.let { "at ${time(LocalTime.parse(it))}" }
        val d = when { m.days.isNotEmpty() -> every(m.days); m.date != null -> "on " + LocalDate.parse(m.date).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)); else -> null }
        return listOfNotNull(d, t).joinToString(" ")
    }
}
