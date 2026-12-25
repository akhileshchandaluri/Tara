package dev.tara.engine

import java.time.LocalDateTime
import kotlin.math.abs

/** "Order my usual breakfast": nobody should have to say again what they say every other day. It is looked up in what was asked for before, on the phone. */
object Usually {
    private val usual = Regex("\\b(?:(?:my|the) )?(?:usual|regular|favou?rite|same as (?:always|usual|every day|last time)|like (?:always|every day|last time))\\b"); private val wants = Regex("\\b(?:order|get|buy|book|call|reorder|bring|want)\\b")
    private val set = Regex("(?i)^(?:(?:please|tara|hey|ok|okay)[,\\s]+)*(?:remember (?:that )?)?my (usual|regular|favou?rite) (.{2,40}?) (?:is|are|means) (.{3,120}?)[.!]?$")
    private val meals = listOf("breakfast" to 5..11, "lunch" to 11..16, "snack" to 15..19, "snacks" to 15..19, "tea" to 15..19, "dinner" to 18..23)
    private val fillers = "please tara hey ok okay now can could you i my the a an some for me to want order get buy book call reorder bring usual regular favourite favorite same as always every day last time like again food something meal".split(' ').toSet()
    private val errands = Regex("\\b(?:order|get me|buy|book|reorder|cab|ride|uber|ticket|tickets)\\b")

    /** "My usual breakfast is masala dosa from Udupi Garden on Swiggy": what to call it, and what it is. */
    fun told(text: String): Pair<String, String>? { val m = set.find(text.trim()) ?: return null; val what = m.groupValues[3].trim(); if (Regex("(?i)^(?:what|who|which|good|nice|ready|late|here)\\b").containsMatchIn(what)) return null
        return "my ${m.groupValues[1].lowercase()} ${m.groupValues[2].trim().lowercase()}" to what }

    /** Whether somebody asks for what they always have. */
    fun asked(text: String): Boolean { val p = Names.plain(text); return p.split(' ').size <= 12 && usual.containsMatchIn(p) && wants.containsMatchIn(p) && set.find(text.trim()) == null }

    /** The sentence they would otherwise have to say, out of [log]. The hour counts as well: at eight in the morning it isn't the biryani. */
    fun find(text: String, log: List<Deed>, now: LocalDateTime): String? {
        val p = Names.plain(text); val kind = p.split(' ').filter { it !in fillers }; val meal = meals.firstOrNull { (m, _) -> m in kind }; val rest = kind.filter { k -> meals.none { it.first == k } }
        val old = log.filter { d -> d.at.isAfter(now.minusDays(120)) && d.acts.any { it is Act.Job || it is Act.Ask || it is Act.Touch || it is Act.Run } && Names.plain(d.text).let { t -> errands.containsMatchIn(t) && !usual.containsMatchIn(t) && t.split(' ').size >= 3 && rest.all { r -> r in t } } }
        val ride = Regex("\\b(?:cab|ride|uber|ola|auto|taxi)\\b"); val same = old.filter { d -> val t = Names.plain(d.text); if (ride.containsMatchIn(p)) ride.containsMatchIn(t) else if (Regex("\\b(?:tickets?|seats?)\\b").containsMatchIn(p)) "ticket" in t || "seat" in t else !ride.containsMatchIn(t) && "ticket" !in t }
        return same.groupBy { Names.plain(it.text) }.values.map { l ->
            val near = l.maxOf { d -> if (meal != null) (if (d.at.hour in meal.second || meal.first in Names.plain(d.text)) 1.0 else 0.0) else 1.0 - minOf(12, abs(d.at.hour - now.hour)) / 14.0 }; l.maxBy { it.at }.text to near * (1 + ln(l.size)) }
            .filter { it.second > 0 }.maxByOrNull { it.second }?.first
    }
    private fun ln(n: Int) = kotlin.math.ln(n.toDouble()) * 1.4
}
