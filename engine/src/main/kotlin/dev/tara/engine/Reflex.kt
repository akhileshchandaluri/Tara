package dev.tara.engine

import kotlinx.serialization.Serializable

/**
 * What some words led to in one app, kept on the phone. The next time the same words are said there, nobody has to think
 * about them again. Either one thing on the screen, known by the unchanging part of its name, or something the phone does.
 */
@Serializable
data class Reflex(val app: String, val words: String, val stem: String = "", val id: String = "", val role: Role = Role.OTHER, val does: Act? = null, val at: Long = 0, val used: Int = 0, /** How often the same words led to the same thing. Once can be a mistake, so it takes two before she relies on it. */ val seen: Int = 1) {
    fun same(o: Reflex) = app == o.app && words == o.words && stem == o.stem && id == o.id && does == o.does
    /** The thing itself on the screen as it is now, if it is there exactly once. */
    fun find(s: Scene): Node? {
        val able = s.nodes.filter { s.visible(it) && it.enabled && s.touchable(it).let { t -> t.clickable || t.editable } }
        if (stem.isNotEmpty()) { val hit = able.filter { stem(s.name(it)) == stem }.distinctBy { s.touchable(it).at }; return hit.singleOrNull()?.takeIf { id.isEmpty() || it.id.isEmpty() || it.id == id } }
        return able.filter { it.id == id }.singleOrNull()
    }

    companion object {
        private val padding = "please pls plz now then and so okay ok just hey tara arre arey abe oye yaar bro bhai na ji can could will would you u i want wanna to let me lets us the a an karo kar kardo do de dena na hai pe par ko once here there quickly fast jaldi zara thoda".split(' ').toSet()
        private val fleeting = Regex("\\b(?:this one|that one|these|those|it|its|them|him|her|his|their|first|second|third|fourth|fifth|sixth|last|next|previous|other|another|same|again|more|above|below|top|bottom|middle|one|ones|ye|yeh|wo|woh|isko|usko|agla|pichla|dusra|pehla|today|tomorrow|tonight)\\b|\\d")

        /** What is written, looked for or ordered is different every time, whatever button it began with. */
        private val fresh = Regex("^(?:text|message|msg|send|sent|type|write|tell|say|ask|reply|search|find|look for|book|order|buy|call|play|bhejo|bhej|bolo|likho|dhundo)\\b|\\b(?:emojis?|photo|picture|bhejo|bhej|dhundo)\\b")
        /** The words that matter. Null when they only mean something at this moment, like "the second one". */
        fun key(text: String): String? {
            val p = Names.plain(text); if (fleeting.containsMatchIn(p)) return null
            val w = p.split(' ').filter { it !in padding }
            return w.joinToString(" ").takeIf { w.size in 1..7 && it.length > 2 }
        }

        /** "Comments, 21K" today and "Comments, 7" tomorrow are the same button. */
        fun stem(label: String): String {
            val p = Names.plain(label.substringBefore('\n')); val cut = Regex("(?:^| )\\d").find(p)?.range?.first ?: p.length
            return p.take(cut).trim().removeSuffix(" along with").trim()
        }

        /** What to remember after [n] was pressed for [text]. Null when it belongs to what the page shows today and not to the app. */
        fun of(app: String, text: String, n: Node, s: Scene, now: Long): Reflex? {
            val k = key(text)?.takeIf { !fresh.containsMatchIn(it) } ?: return null; val stem = stem(s.name(n)).takeIf { it.length in 2..32 && it.split(' ').size <= 5 }.orEmpty()
            val id = n.id.takeIf { i -> i.isNotEmpty() && s.nodes.count { it.id == i && s.visible(it) } == 1 }.orEmpty()
            if (stem.isEmpty() && id.isEmpty()) return null
            // Rows of a list look alike and change every day. Only what stands on its own is worth keeping.
            val alike = s.nodes.count { s.visible(it) && it.clickable && it.at != n.at && it.role == n.role && kotlin.math.abs(it.box.height - n.box.height) < 6 && it.box.left == n.box.left && it.box.width == n.box.width }
            if (alike >= 2 && n.role == Role.ITEM) return null
            return Reflex(app, k, stem, id, n.role, at = now).takeIf { it.find(s) != null }
        }
        /** Something the phone does by itself, in whatever app. */
        fun of(text: String, does: Act, now: Long): Reflex? = key(text)?.takeIf { !fresh.containsMatchIn(it) }?.let { Reflex(ANYWHERE, it, does = does, at = now) }
        const val ANYWHERE = "*"
    }
}

/** A question she once had to ask in an app, and what was said. */
@Serializable
data class Answer(val app: String, val ask: String, val said: String, val at: Long)
