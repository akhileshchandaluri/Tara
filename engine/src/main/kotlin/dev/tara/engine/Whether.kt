package dev.tara.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalTime
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Something that is so at a moment, or isn't. "If it rains tell me to take an umbrella, otherwise tell me to go for a run." */
@Serializable
sealed interface Whether {
    @Serializable @SerialName("battery") data class Battery(val percent: Int, val below: Boolean = true) : Whether
    @Serializable @SerialName("charging") data class Charging(val on: Boolean = true) : Whether
    @Serializable @SerialName("wifi") data class Wifi(val on: Boolean = true) : Whether
    @Serializable @SerialName("headphones") data class Headphones(val on: Boolean = true) : Whether
    /** Later than [time], or earlier. */
    @Serializable @SerialName("clock") data class Clock(val time: String, val after: Boolean = true) : Whether
    @Serializable @SerialName("days") data class Days(val days: Set<Int>) : Whether
    /** Rain, from the forecast for today, or for the day that is [day] days away. */
    @Serializable @SerialName("rain") data class Rain(val on: Boolean = true, val day: Int = 0) : Whether
    /** Warmer than so many degrees, or colder. */
    @Serializable @SerialName("heat") data class Heat(val degrees: Int, val above: Boolean = true, val day: Int = 0) : Whether

    companion object {
        private val rain = Regex("^(?:it|there)(?: (?:s|is|will|going|gonna|might|may|be|to|a chance of|chance of))* (?:rain|rains|raining|rainy)(?: (?:today|tonight|now|outside|later))?$|^(?:rain|rains|raining)(?: today)?$")
        private val dry = Regex("^it(?: (?:s|is|will|isn t|won t|doesn t|not|going|to|be))* (?:not|isn t|won t|doesn t)(?: \\w+)? (?:rain|raining|rainy)(?: today| tonight)?$|^(?:it|the weather)(?: (?:s|is|stays|will|be))* (?:dry|sunny)(?: today| outside)?$"); private val heat = Regex("^it(?: (?:s|is|gets|will|be))* (?:(hotter|warmer|above|over|more) (?:than )?|(colder|cooler|below|under|less) (?:than )?)(\\d{1,2})(?: degrees?)?(?: today| outside)?$")
        private val net = Regex("^(?:i am|i m|im|the phone is|we are|my phone is)(?: (not))? (?:on|connected to) (?:the |my )?(wi ?fi|mobile data|data)$"); private val power = Regex("^(?:the phone is|my phone is|it is|it s|its|i am|i m|im)(?: (not))? (?:charging|plugged in|on charge)$"); private val ears = Regex("^(?:my |the )?(?:headphones?|earphones?|earbuds) (?:are|is)(?: (not))? (?:connected|plugged in|in|on)$")
        private val time = Regex("^it (?:s|is)(?: already)? (after|past|later than|before|earlier than) (.+)$"); private val day = Regex("^(?:it|today)(?: (?:s|is))? (?:a |an |the )?(.+)$")

        private val isnt = Regex("\\b(is|are|am)n t\\b"); private val tomorrow = Regex("^tomorrow | tomorrow$")

        /** What [t] says about the moment, or null when it is no such thing. */
        internal fun read(t: List<Token>, now: java.time.LocalDateTime): Whether? {
            val w = t.dropLastWhile { it.low in setOf(",", "then") }.dropWhile { it.low == "," }; if (w.isEmpty() || w.size > 12) return null; val p = Names.plain(w.joinToString(" ") { it.low }.replace(Regex("(?<=\\w)['’](?=\\w)"), " ")).replace(Regex("^its\\b"), "it s")
            // "It rains tomorrow", "tomorrow it's hotter than 35 degrees"
            val q = p.replace(tomorrow, "").trim(); val off = if (q != p) 1 else 0
            if (dry.matches(q)) return Rain(false, off); if (rain.matches(q)) return Rain(day = off)
            heat.find(q)?.let { return Heat(it.groupValues[3].toInt(), it.groupValues[1].isNotEmpty(), off) }
            val n = p.replace(isnt) { "${it.groupValues[1]} not" }
            net.find(n)?.let { val on = it.groupValues[1].isEmpty(); return Wifi(if ("data" in it.groupValues[2]) !on else on) }
            power.find(n)?.let { return Charging(it.groupValues[1].isEmpty()) }; ears.find(n)?.let { return Headphones(it.groupValues[1].isEmpty()) }
            time.find(p)?.let { m -> val k = w.indexOfFirst { it.low in setOf("after", "past", "than", "before") }; if (k >= 0) Times.clock(w, k + 1)?.takeIf { it.end == w.size }?.let { c -> return Clock(Times.settle(c.value, now.withHour(0).withMinute(0), null, Purpose.DO).let { x -> "%02d:%02d".format(x.hour, x.minute) }, m.groupValues[1] in setOf("after", "past", "later than")) } }
            day.find(p)?.let { m -> when (val d = m.groupValues[1]) { "weekday", "working day", "work day" -> return Days(setOf(1, 2, 3, 4, 5)); "weekend", "holiday" -> return Days(setOf(6, 7)); else -> { val n = d.split(" or ", " and ").map { x -> listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday").indexOf(x) + 1 }; if (n.isNotEmpty() && n.none { it == 0 }) return Days(n.toSet()) } } }
            return null
        }
        /** What starts a routine can also be asked about. */
        fun of(t: Trigger): Whether? = when (t) { is Trigger.Battery -> Battery(t.percent, t.below); is Trigger.Charging -> Charging(t.plugged); is Trigger.Headphones -> Headphones(t.connected); is Trigger.Wifi -> Wifi(t.connected); else -> null }

        /** What is so when [w] isn't. */
        fun not(w: Whether): Whether = when (w) { is Battery -> w.copy(below = !w.below); is Charging -> w.copy(on = !w.on); is Wifi -> w.copy(on = !w.on); is Headphones -> w.copy(on = !w.on); is Clock -> w.copy(after = !w.after); is Days -> Days((1..7).toSet() - w.days); is Rain -> w.copy(on = !w.on); is Heat -> w.copy(above = !w.above) }

        fun say(w: Whether): String = when (w) {
            is Battery -> "the battery is ${if (w.below) "below" else "above"} ${w.percent}%"; is Charging -> if (w.on) "the phone is charging" else "the phone isn’t charging"; is Wifi -> if (w.on) "there is Wi-Fi" else "there is no Wi-Fi"
            is Headphones -> if (w.on) "headphones are connected" else "no headphones are connected"; is Clock -> "it’s ${if (w.after) "after" else "before"} ${Say.time(LocalTime.parse(w.time))}"; is Days -> "it’s ${if (w.days == setOf(1, 2, 3, 4, 5)) "a weekday" else if (w.days == setOf(6, 7)) "the weekend" else w.days.sorted().joinToString(" or ") { java.time.DayOfWeek.of(it).name.lowercase().replaceFirstChar(Char::uppercase) }}"
            is Rain -> (if (w.on) "it rains " else "it stays dry ") + if (w.day > 0) "tomorrow" else "today"; is Heat -> "it gets ${if (w.above) "warmer" else "colder"} than ${w.degrees}°" + if (w.day > 0) " tomorrow" else ""
        }
    }
}

/** A routine as a few letters that fit into a message. Whoever gets it looks at every step before it is kept, and nothing runs before that. */
object Parcel {
    private const val MARK = "tara-routine:"; private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; classDiscriminator = "is" }
    private val find = Regex("tara-routine:([A-Za-z0-9_-]{20,24000})")

    fun wrap(r: Routine): String {
        val clean = r.copy(id = "", on = false, made = 0, runs = 0, last = 0); val out = ByteArrayOutputStream(); DeflaterOutputStream(out).use { it.write(json.encodeToString(Routine.serializer(), clean).encodeToByteArray()) }
        return MARK + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }
    fun holds(text: String) = MARK in text
    /** Null when there is none in [text], or it is broken. A page of steps is a routine, a book of them is an attack. */
    fun open(text: String): Routine? = find.find(text.replace(Regex("(?<=[A-Za-z0-9_-])\\n(?=[A-Za-z0-9_-])"), ""))?.let { m -> runCatching {
        val raw = java.util.Base64.getUrlDecoder().decode(m.groupValues[1]); val out = ByteArrayOutputStream(); InflaterInputStream(ByteArrayInputStream(raw)).use { i -> val b = ByteArray(4096); while (true) { val n = i.read(b); if (n < 0) break; out.write(b, 0, n); check(out.size() < 200_000) } }
        json.decodeFromString(Routine.serializer(), out.toString("UTF-8")).takeIf { it.acts.size in 1..40 && it.name.length <= 80 }?.copy(id = "", on = false)
    }.getOrNull() }
    /** The message that goes to a friend. */
    fun letter(r: Routine): String = "My routine “${r.name}” for Tara:\n${r.acts.take(6).joinToString("\n") { "• " + Say.plan(it).big }}${if (r.acts.size > 6) "\n• …" else ""}\n\nTo use it, share this whole message to Tara (free: github.com/akhileshchandaluri/Tara).\n\n${wrap(r)}"
}
