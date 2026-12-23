package dev.tara.engine

/** What someone wants to have, taken out of how they asked for it: "swiggy se ek chicken biryani order karo" is about chicken biryani. */
object Errand {
    private fun w(s: String) = s.split(' ').filter { it.isNotEmpty() }.toSet()
    private val lead = w("please pls can could would will you u i we want wanna need like to let lets me us just now hey ok okay so and tara mujhe muje mere naaku naku maaku bhai bro yaar da ra also quickly jaldi go ahead")
    private val verb = w("order buy get find search look book purchase add bring fetch show mangwa mangwao mangao manga khareedo kharido kharid lo de do dila dilado chahiye chaiye kavali kaavali karo kar kardo karna karwa kijiye pettu pettandi chey cheyyi cheyyandi cheppu for up from on in at via using through it's its")
    private val small = w("a an the some one ek oka okka me my us any few couple two do rendu 1 2")
    private val praise = w("cheap cheapest best good nice great top rated popular famous tasty latest new fresh sasta acha accha")
    private val join = w("from on in at via using through inside with se pe par mein me lo nunchi app ka ki")
    /** From here on it is a condition, and those are for whoever looks at the results. */
    private val then = w("under below above less more within without with which that who whose if near nearby around delivered before after by until so but except not only priced costing rated having because when where worth upto up till for")
    private val pointing = w("this that these those it same again previous last first second third usual before earlier cart item items order orders everything anything something")

    /** The words to search for in [app], or null when it takes more than a name to know what is wanted. */
    fun thing(goal: String, app: String): String? {
        var p = Names.plain(goal).split(' ').filter { it.isNotEmpty() }
        val name = Names.plain(app).split(' ')
        // The app itself, and the little word that hangs on it on either side.
        val at = (0..p.size - name.size).firstOrNull { i -> name.indices.all { p[i + it] == name[it] } }
        if (at != null) {
            val before = if (at > 0 && p[at - 1] in join) at - 1 else at; var end = at + name.size; while (end < p.size && p[end] in join && end < at + name.size + 2) end++
            p = p.take(before) + p.drop(end)
        }
        if (p.any { it in w("track tracking reorder cancel return refund status history wishlist cart checkout bill recharge complaint support") }) return null
        if (p.any { it == "and" || it == "or" || it == "aur" || it == "compare" }) return null
        while (p.isNotEmpty() && (p[0] in lead || p[0] in verb || p[0] in small)) p = p.drop(1)
        while (p.isNotEmpty() && p[0] in praise) p = p.drop(1)
        val cut = p.indexOfFirst { it in then }; if (cut == 0) return null; if (cut > 0) p = p.take(cut)
        while (p.isNotEmpty() && (p.last() in lead || p.last() in verb || p.last() in small)) p = p.dropLast(1)
        // "Chicken biryani from Paradise": the place helps to find it.
        p = p.filter { it !in w("from at") }
        if (p.isEmpty() || p.size > 6 || p.any { it in pointing } || p.none { it.length > 2 && it.any(Char::isLetter) }) return null
        return p.joinToString(" ")
    }
}
