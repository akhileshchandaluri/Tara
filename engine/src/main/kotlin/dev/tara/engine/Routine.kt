package dev.tara.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What can start a routine without anyone asking. All of these are noticed on the phone itself. */
@Serializable
sealed interface Trigger {
    @Serializable @SerialName("at") data class At(val time: String, val days: Set<Int> = Times.ALL) : Trigger
    @Serializable @SerialName("charging") data class Charging(val plugged: Boolean = true) : Trigger
    @Serializable @SerialName("battery") data class Battery(val percent: Int, val below: Boolean = true) : Trigger
    @Serializable @SerialName("headphones") data class Headphones(val connected: Boolean = true) : Trigger
    @Serializable @SerialName("app") data class AppOpened(val app: String, val id: String) : Trigger
    @Serializable @SerialName("notified") data class Notified(val from: String, val id: String? = null) : Trigger
    @Serializable @SerialName("unlocked") data object FirstUnlock : Trigger
    @Serializable @SerialName("wifi") data class Wifi(val connected: Boolean = true) : Trigger
    /** Something shows up on the screen, in one app or in any. */
    @Serializable @SerialName("seen") data class Seen(val text: String, val app: String? = null, val id: String? = null) : Trigger
}

/** A named set of acts. Runs on the phone with no model, by name, by trigger or from the home screen. */
@Serializable
data class Routine(
    val id: String,
    val name: String,
    val acts: List<Act>,
    val trigger: Trigger? = null,
    val on: Boolean = true,
    val made: Long = 0,
    val runs: Int = 0,
    val last: Long = 0,
    /** The example the routine was made from, offered as the first suggestion when it needs an item. */
    val sample: String? = null,
) {
    val takesItem: Boolean get() = acts.any { it.hasGap() }

    /** Every step with [item] filled in. Null when an item is needed and [item] will not do. */
    fun with(item: String?): List<Act>? {
        if (!takesItem) return acts
        val clean = item?.trim().orEmpty()
        if (!usable(clean)) return null
        return acts.map { it.fill(clean) }
    }

    companion object {
        /** Refuses empty, huge or invisible text. Verbs inside an item are harmless: they only ever fill a blank. */
        fun usable(item: String) = item.isNotBlank() && item.length <= 200 && item.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }

        /** Steps that may not run unattended. A trigger must never call, reply or remove something by itself. */
        fun safeAlone(acts: List<Act>) = acts.none { it.care == Care.ASK } && acts.none { it.hasGap() }

        /** Turns an example into a routine by replacing every use of [example] with a gap. */
        fun generalize(acts: List<Act>, example: String): List<Act> {
            if (example.isBlank()) return acts
            val find = Regex(Regex.escape(example.trim()), RegexOption.IGNORE_CASE)
            fun String.g() = find.replace(this, Regex.escapeReplacement(ITEM))
            return acts.map { a ->
                when (a) {
                    is Act.Search -> a.copy(query = a.query.g())
                    is Act.Play -> a.copy(query = a.query.g())
                    is Act.Directions -> a.copy(to = a.to.g())
                    is Act.Place -> a.copy(query = a.query.g())
                    is Act.Weather -> a.copy(place = a.place?.g())
                    is Act.Message -> a.copy(who = a.who?.g(), text = a.text?.g())
                    is Act.Mail -> a.copy(who = a.who?.g(), subject = a.subject?.g(), body = a.body?.g())
                    is Act.Call -> a.copy(who = a.who.g())
                    is Act.Note -> a.copy(text = a.text.g())
                    is Act.Remind -> a.copy(text = a.text.g())
                    is Act.Event -> a.copy(title = a.title.g())
                    is Act.Type -> a.copy(text = a.text.g())
                    is Act.Tap -> a.copy(label = a.label.g())
                    is Act.Translate -> a.copy(text = a.text.g())
                    is Act.Touch -> a.copy(step = a.step.copy(text = a.step.text?.g(), label = a.step.label.g(),
                        target = a.step.target?.let { m -> m.copy(text = m.text?.g(), hint = m.hint?.g()) }))
                    else -> a
                }
            }
        }

        /** Phrases in [acts] that could be the part that changes each time. */
        fun candidates(acts: List<Act>): List<String> = acts.mapNotNull { a ->
            when (a) {
                is Act.Search -> a.query
                is Act.Play -> a.query
                is Act.Directions -> a.to
                is Act.Place -> a.query
                is Act.Weather -> a.place
                is Act.Message -> a.text
                is Act.Call -> a.who
                is Act.Note -> a.text
                is Act.Type -> a.text
                is Act.Touch -> a.step.text ?: a.step.target?.text?.takeIf { a.step.does == Does.TAP }
                else -> null
            }?.takeIf { usable(it) && !it.contains(ITEM) }
        }.distinctBy { it.lowercase() }

        /** Ready-made routines, so the shelf is never empty. */
        val starters = listOf(
            Routine("starter-study", "Study", listOf(
                Act.Search("$ITEM explained", Site.YOUTUBE), Act.Search("$ITEM notes"), Act.Quiet(Switch.ON), Act.Timer(25 * 60, "Study")), sample = "Astronomy"),
            Routine("starter-explore", "Explore", listOf(
                Act.Place(ITEM), Act.Search("$ITEM opening hours"), Act.Directions(ITEM)), sample = "Hampi"),
            Routine("starter-night", "Wind down", listOf(
                Act.Quiet(Switch.ON), Act.Toggle(Radio.DARK_MODE, Switch.ON), Act.Brightness(Level(15)), Act.Volume(Level(20)))),
        )
    }
}

/** Reads the shortcuts saved by Tara 0.4, one command per line, so an update keeps them. */
object Legacy {
    private val item = Regex("""\{item\}""", RegexOption.IGNORE_CASE)

    fun routine(name: String, spec: String, id: String, now: Long): Routine? {
        val acts = spec.split('\n').map { line(it.trim()) ?: return null }
        if (name.isBlank() || acts.isEmpty()) return null
        return Routine(id, name.trim().replaceFirstChar(Char::uppercase), acts, made = now)
    }

    private fun line(s: String): Act? {
        val verb = s.substringBefore(' ').lowercase()
        val rest = item.replace(s.substringAfter(' ', "").trim(), ITEM)
        if (rest.isEmpty()) return null
        return when (verb) {
            "search" -> Act.Search(rest)
            "youtube" -> Act.Search(rest, Site.YOUTUBE)
            "map" -> Act.Place(rest)
            "navigate" -> Act.Directions(rest)
            "open" -> Act.Open(rest)
            "timer" -> rest.toLongOrNull()?.takeIf { it in 1..999 }?.let { Act.Timer(it * 60) }
            "settings" -> when (rest.lowercase().replace("-", "")) {
                "wifi" -> Act.Settings(Page.WIFI)
                "bluetooth" -> Act.Settings(Page.BLUETOOTH)
                "display" -> Act.Settings(Page.DISPLAY)
                "sound" -> Act.Settings(Page.SOUND)
                else -> null
            }
            else -> null
        }
    }
}
