package dev.tara.engine

/**
 * What is certain before a sentence is over. "In BookMyShow, can you book me a ..." needs BookMyShow whatever comes next, so
 * it can open while the rest is still being said.
 */
object Early {
    private fun w(s: String) = s.split(' ').filter { it.isNotEmpty() }.toSet()
    private val courtesy = w("please pls hey hi hello ok okay so now and then can could will would you u just tara thara arre oye bro da ra i want to wanna need lets let me us s go ahead yaar bhai kindly quickly for")
    private val inside = w("in on inside from using through via with"); private val opens = w("open launch start goto kholo")
    private val wants = w("can could will would please pls book order buy play search find show open check get give look go start watch listen read make track reserve add put i let kindly see scroll reply plan call pay sort filter turn set change") - w("i")
    /** With one of these, what is on the screen goes somewhere, and that is no time to leave it. */
    private val carries = w("share send forward post message text tell reply copy paste this that it these those him her them same here")
    private val never = w("close exit quit uninstall delete remove update dont not stop never without when if after before until notification notifications saw seen heard was were about why who what how where which is are did does because said says told like login password")
    private val after = w("kholo khol khole kholna mein mai me pe par se lo la app open nunchi ki")
    /** Names of apps that are ordinary words as well say nothing in the middle of a sentence. */
    private val common = w("phone message messages clock files file gallery camera note notes calendar store music map maps photo photos setting settings contacts video videos news weather x game games browser internet health wallet mail email reminder reminders calculator calc home office people drive books music radio recorder my the a an link tips").toSet()

    private fun squeeze(s: String) = Names.plain(s).replace(" ", "")

    /** The one app that is named anywhere in [said], for something that is to be done: "book me an uber to the airport". Null when there is none, or more than one. */
    fun mentioned(said: String, apps: List<AppName>): AppName? {
        val p = Names.plain(said).split(' ').filter { it.isNotEmpty() }; val names = apps.associateBy { squeeze(it.label) }; val hits = LinkedHashSet<AppName>(); var i = 0
        while (i < p.size) {
            if (p[i] in never && p[i] !in w("what how which where when if")) return null
            val hit = (3 downTo 1).firstNotNullOfOrNull { n -> if (i + n > p.size) null else p.subList(i, i + n).let { w -> if (w.all { it in common } || w.joinToString("").length < 4) null else (names[w.joinToString("")] ?: Names.others(w.joinToString(" ")).firstNotNullOfOrNull { names[squeeze(it)] })?.let { it to n } } }
            if (hit != null && p.getOrNull(i - 1) !in w("about called named by like than")) { hits += hit.first; i += hit.second } else i++
        }
        return hits.singleOrNull()
    }

    /** The app [said] is about, once that can't change any more. The last word may still be growing, so a name that begins a longer one has to wait. */
    fun app(said: String, apps: List<AppName>): AppName? {
        val p = Names.plain(said).split(' ').filter { it.isNotEmpty() }; if (p.size < 2) return null
        val from = p.indexOfFirst { it !in courtesy }.takeIf { it >= 0 } ?: return null
        // "Book me an uber to ...": with these, the app that is named is where it is going to happen.
        if (p[from] in w("book order buy get call") && p.size > from + 2 && p.none { it in never || it in carries }) mentioned(p.dropLast(1).joinToString(" "), apps)?.let { return it }
        val names = apps.associateBy { squeeze(it.label) }
        fun named(a: Int, n: Int): AppName? {
            if (a + n > p.size) return null; val words = p.subList(a, a + n); if (n == 1 && words[0] in common || words.all { it in common }) return null
            val s = words.joinToString(""); if (s.length < 3 && s !in w("yt fb ig")) return null
            val hit = names[s] ?: Names.others(words.joinToString(" ")).firstNotNullOfOrNull { names[squeeze(it)] } ?: return null
            // "YouTube" may become "YouTube Music" with the next word.
            if (a + n == p.size && names.keys.any { it.length > s.length && it.startsWith(s) }) return null
            return hit
        }
        for (at in from until p.size) {
            if (p[at] in never) return null
            // "Swiggy se biryani order karo", "YouTube kholo": the name comes first.
            if (at == from) for (n in 3 downTo 1) if (p.getOrNull(at + n) in after) named(at, n)?.let { return it }
            val open = p[at] in opens; if (!open && p[at] !in inside) continue
            for (n in 3 downTo 1) {
                val hit = named(at + 1, n) ?: continue; val next = p.getOrNull(at + 1 + n)
                if (open) return if (p.subList(from, at).none { it in carries }) hit else null
                // "On Instagram they said ..." is a story. "On Instagram show me ..." is a request.
                return if (at == from) hit.takeIf { next in wants } else hit.takeIf { p[from] in wants && p.subList(from, at).none { it in carries } && (next == null || next !in carries) }
            }
        }
        return null
    }
}
