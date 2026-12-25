package dev.tara.engine

/**
 * Whether the screen bears out what is claimed. A model can say "done" about anything. What counts is what can be seen: the switch
 * that is on, the price that was really there, the dish that is in the cart.
 */
object Proof {
    enum class Verdict { /** It can be seen. */ SEEN, /** Nothing speaks against it, and nothing for it. */ OPEN, /** The screen says otherwise. */ DENIED }
    class Found(val verdict: Verdict, /** What was seen or missed, in a few words. */ val why: String = "")

    private val AGAINST = setOf("remove", "disable", "block", "hide", "mute", "reduce", "pause", "stop", "prevent", "no")
    private val on = Regex("\\b(?:on|enable|enabled|activate|start)\\b"); private val off = Regex("\\b(?:off|disable|disabled|deactivate|stop)\\b")
    private val cart = Regex("\\b(?:cart|basket|bag|order|buy)\\b"); private val sent = Regex("\\b(?:sent|posted|shared|uploaded|published|replied|commented)\\b")
    private val inCart = Regex("(?i)\\b(?:\\d+ (?:added|items?)|added(?: to (?:the |your )?(?:cart|bag|basket))?|(?:view|go to|open|your) (?:cart|bag|basket)|in (?:the |your )?(?:cart|bag|basket)|remove|proceed|check ?out)\\b")
    private val went = Regex("(?i)^(?:sent|delivered|posted|shared|uploaded|just now|now|sending…?|your (?:post|story|reel|comment).*|message sent.*|read)$|\\b(?:post|story|comment|message|reel) (?:is |was |has been )?(?:sent|posted|shared|uploaded|live)\\b")
    private val number = Regex("\\d[\\d,]*(?:[.:]\\d+)?"); private val quote = Regex("[“\"]([^”\"]{3,60})[”\"]")

    /** [goal] is what was asked for, [claim] what is said to have come of it, [s] the page as it is now, [seen] all that stood on the pages before. */
    fun of(goal: String, claim: String, s: Scene, seen: List<String> = emptyList()): Found {
        val g = Names.plain(goal); val c = Names.plain(claim)
        if (Here.flips(goal)) switch(goal, s)?.let { (name, checked) ->
            // "Turn off the animations" is done once "Remove animations" is on.
            val against = Names.plain(name).substringBefore(' ').let { w -> w in AGAINST && !Regex("\\b$w\\b").containsMatchIn(g) }
            val want = (if (off.containsMatchIn(g)) false else if (on.containsMatchIn(g)) true else null)?.let { it != against }
            if (want != null) return if (checked == want) Found(Verdict.SEEN, "“$name” is ${if (checked) "on" else "off"}") else Found(Verdict.DENIED, "“$name” is still ${if (checked) "on" else "off"}")
        }
        val now = s.nodes.filter { s.visible(it) && !it.password }.flatMap { listOf(it.text, it.hint) }.filter { it.isNotBlank() }; val all = now + seen + goal
        // A number that stood nowhere was made up.
        val digits = all.flatMap { number.findAll(it).map { m -> m.value.replace(",", "").trimEnd('.') } }.toSet()
        number.findAll(claim).map { it.value.replace(",", "").trimEnd('.') }.firstOrNull { n -> n.count(Char::isDigit) >= 2 && n !in digits && n.removeSuffix(".00") !in digits && digits.none { it.removeSuffix(".00") == n } }?.let { return Found(Verdict.DENIED, "“$it” stood nowhere on the screen") }
        val said = all.map(Names::plain); quote.findAll(claim).map { Names.plain(it.groupValues[1]) }.firstOrNull { q -> q.isNotEmpty() && said.none { q in it } }?.let { return Found(Verdict.OPEN, "“$it” can’t be seen") }
        if (sent.containsMatchIn(c)) return if (now.any { went.containsMatchIn(it.trim()) } || s.nodes.any { n -> !n.editable && s.visible(n) && n.text.length > 2 && Names.plain(n.text).let { it.isNotEmpty() && it.length > 5 && it in g } }) Found(Verdict.SEEN, "The app says so") else Found(Verdict.OPEN, "The app doesn’t say so")
        if (cart.containsMatchIn(g) && Regex("\\b(?:added|cart|basket|bag)\\b").containsMatchIn(c)) return if (now.any { inCart.containsMatchIn(it) }) Found(Verdict.SEEN, "It’s in the cart") else Found(Verdict.OPEN, "The cart can’t be seen")
        return Found(if (Here.word(claim, all.joinToString(" ").take(6000)) >= .5f) Verdict.SEEN else Verdict.OPEN)
    }

    /** The switch that [goal] is about, and how it stands. */
    private fun switch(goal: String, s: Scene): Pair<String, Boolean>? {
        val named = Signpost.pick(goal, s)?.takeIf { it.there }?.node ?: s.nodes.filter { s.visible(it) && s.name(it).isNotBlank() }.map { it to Here.word(goal, s.name(it)) }.filter { it.second >= .5f }.maxByOrNull { it.second }?.first ?: return null
        val t = s.touchable(named); val sw = listOf(named, t).firstOrNull { it.checkable || it.role == Role.SWITCH } ?: Here.switch(s, named) ?: return null
        return s.name(named).substringBefore(", ").replace('\n', ' ').take(40) to sw.checked
    }
}
