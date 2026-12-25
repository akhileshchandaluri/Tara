package dev.tara.engine

/** A minute of reading out loud, so she gets used to how somebody says the names on their own phone. */
object Practice {
    private val ONES = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' '); private val TENS = ". . twenty thirty forty fifty sixty seventy eighty ninety".split(' ')
    private fun words(s: String): List<String> = Names.plain(s.replace("'", "").replace("’", "").replace(Regex("(\\d):(\\d)"), "$1 $2")).split(' ').filter { it.isNotEmpty() }.flatMap { w -> val n = w.toIntOrNull(); if (n == null || n > 99) listOf(w) else if (n < 20) listOf(ONES[n]) else listOfNotNull(TENS[n / 10], ONES[n % 10].takeIf { n % 10 > 0 }) }

    /** Eight short things to say, with the apps and people of this phone in them. */
    fun lines(apps: List<String>, people: List<String>): List<String> {
        val own = apps.filter { a -> a.count(Char::isLetter) in 4..16 && a.length < 18 }; val a = own.getOrElse(0) { "YouTube" }; val b = own.getOrElse(1) { "WhatsApp" }
        val who = people.map { it.substringBefore(' ') }.filter { n -> n.length > 2 && n.all(Char::isLetter) }.distinct(); val x = who.getOrElse(0) { if (Say.indian) "Karthik" else "Emma" }; val y = who.getOrElse(1) { if (Say.indian) "Priyanka" else "Oliver" }
        return listOf("Open $a and scroll down a little", "Send a message to $x saying I’m on my way", "Set an alarm for six thirty tomorrow morning", if (Say.indian) "Search for masala dosa near Koramangala" else "Search for a pizza place near the station", "Turn the brightness down and play some music", "Call $y on speaker", "Remind me to water the plants on Friday evening", "Take a selfie and send it to $x on $b")
    }

    class Heard(/** For every word that was to be read, whether it came through. */ val right: List<Boolean>, val slips: List<Slip>)

    /** Holds what she heard against what stood there. What she got wrong but could be the same sounds is something to learn. */
    fun compare(want: String, heard: String, /** A name may be learned although somebody else is called that. It only has to be no word that people say to a phone. */ common: (String) -> Boolean = { w -> Sense.own?.common(w) == true && (Usual.own?.gain("", "", w) ?: 1f) > 0f }): Heard {
        val shown = want.split(' ').filter { it.isNotBlank() }; val w = shown.flatMapIndexed { i, s -> words(s).map { it to i } }; val h = words(heard); val n = w.size; val m = h.size
        val d = Array(n + 1) { i -> IntArray(m + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..n) for (j in 1..m) d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (w[i - 1].first == h[j - 1]) 0 else 1)
        val hit = BooleanArray(n); var i = n; var j = m; val slips = ArrayList<Slip>(); var to = n; var upto = m
        fun settle(a: Int, b: Int) {
            if (a < to && b < upto && to - a <= 4 && upto - b <= 4) {
                val said = h.subList(b, upto); val meant = w.subList(a, to).map { it.second }.distinct().joinToString(" ") { shown[it].trim(',', '.', '?', '!') }
                if (Slips.alike(said.joinToString(""), w.subList(a, to).joinToString("") { it.first }) || said.joinToString("") == w.subList(a, to).joinToString("") { it.first }) {
                    // "BookMyShow" heard as three words is heard right.
                    if (said.joinToString("") == w.subList(a, to).joinToString("") { it.first }) for (k in a until to) hit[k] = true
                    // "Town" for "down" is a slip of the moment. Only names are worth learning.
                    else if (w.subList(a, to).map { it.second }.distinct().none { k -> k > 0 && shown[k][0].isUpperCase() && shown[k].length > 2 || Sense.own?.common(Names.plain(shown[k])) == false }) Unit
                    else if (!(said.size == 1 && common(said[0]) && said[0].length < 6)) slips += Slip(said.joinToString(" "), meant)
                }
            }
        }
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && w[i - 1].first == h[j - 1] && d[i][j] == d[i - 1][j - 1]) { settle(i, j); hit[i - 1] = true; i--; j--; to = i; upto = j }
            else if (i > 0 && j > 0 && d[i][j] == d[i - 1][j - 1] + 1) { i--; j-- } else if (i > 0 && d[i][j] == d[i - 1][j] + 1) i-- else j--
        }
        settle(0, 0)
        return Heard(shown.indices.map { k -> w.indices.filter { w[it].second == k }.all { hit[it] } }, slips.asReversed())
    }
}
