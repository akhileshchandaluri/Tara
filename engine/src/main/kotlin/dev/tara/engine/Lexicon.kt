package dev.tara.engine

data class AppName(val label: String, val id: String)
data class Person(val name: String, val numbers: List<String> = emptyList(), val starred: Boolean = false)

/** What this particular phone knows about: its apps, its people and the routines its owner has made. */
class Lexicon(val apps: List<AppName>, val people: List<Person>, val routines: List<Routine>, /** The apps things were last done in, newest first. */ val used: List<String> = emptyList(), /** What she does by herself at this moment, reminders included. */ val plans: () -> List<Plan> = { routines.map(Plan::of) }, /** The browser links open in, when somebody has chosen one. */ val browser: String? = null) {
    internal val appFinder = Finder(apps) { it.label }
    internal val peopleFinder = Finder(people) { it.name }
    /** Whether [name] is somebody she knows, or an app that is here. */
    fun knows(name: String): Boolean = peopleFinder.only(name) != null || appFinder.only(name) != null

    companion object {
        fun of(apps: List<AppName> = emptyList(), people: List<Person> = emptyList(), routines: List<Routine> = emptyList(), used: List<String> = emptyList(), plans: () -> List<Plan> = { routines.map(Plan::of) }, browser: String? = null) = Lexicon(apps, people, routines, used, plans, browser)
    }
}

/** Remembers name lookups, because one keystroke asks about the same few words many times. */
internal class Finder<T>(private val items: List<T>, private val name: (T) -> String) {
    private val seen = java.util.concurrent.ConcurrentHashMap<String, List<Ranked<T>>>()
    fun rank(said: String): List<Ranked<T>> {
        if (seen.size > 3000) seen.clear()
        return seen.getOrPut(said) { Names.rank(said, items, 0.76, name) }
    }
    fun only(said: String): Ranked<T>? = Names.clear(rank(said))
}

data class Ranked<T>(val item: T, val score: Double)

/** Finds an app or a person from a name that may be shortened, misspelled or misheard. */
object Names {
    /** Whether a line at the top of a conversation says who it is with. A name somewhere in a sentence says nothing. */
    fun titled(line: String, who: String): Boolean {
        val w = plain(who); if (w.isBlank()) return false
        val t = plain(line).replace(Regex("^(chat|chatting|conversation|messages?|talking) (with|to|from) |^to "), "")
        val more = t.split(' ').size - w.split(' ').size
        return t == w || t.startsWith("$w ") && more <= 2 || t.endsWith(" $w") && more <= 1
    }

    /** Other names for the same app: "insta" for Instagram. */
    fun others(said: String): Set<String> = same[plain(said)].orEmpty()

    /** What a long label is mostly called: "Rain on a tin roof – 3 hours – Calm – 8 crore views" is "Rain on a tin roof". */
    fun short(label: String, most: Int = 42): String {
        val line = label.trim().substringBefore('\n').trim()
        if (line.length <= most) return line
        val cut = Regex("\\s[-–—|•·]\\s|, |\\. |: ").findAll(line).map { it.range.first }.filter { it in 6..most }.maxOrNull()
        return if (cut != null) line.take(cut) else line.take(most).substringBeforeLast(' ').trimEnd(',', '.', '-', '–', '|', ' ') + "…"
    }

    /** Different words for the same app or the same person. */
    private val same: Map<String, Set<String>> = listOf(
        "yt|youtube", "insta|ig|instagram", "fb|facebook", "wa|whatsapp|whatsapp messenger", "gpay|google pay|tez",
        "calc|calculator", "messages|messaging|sms|google messages", "phone|dialer|dialler", "gallery|photos|google photos",
        "files|file manager|my files|files by google|filemanager", "playstore|google play store|google play|play store",
        "mail|gmail|email", "maps|google maps", "notes|keep|keep notes|google keep", "clock|google clock", "music|yt music|youtube music",
        "browser|chrome|google chrome", "contacts|people|google contacts", "camera|google camera", "calendar|google calendar", "x|twitter",
        "mom|mum|mummy|mommy|maa|ma|mother|amma|ammi|aai|mamma", "dad|papa|daddy|father|appa|abba|baba|pitaji|paa|nanna|naanna",
        "brother|bro|bhai|bhaiya|anna", "sister|sis|didi|akka|behen", "grandma|nani|dadi|grandmother|ajji", "grandpa|nana|dada|grandfather|ajja|thatha",
        "home|ghar", "office|work"
    ).flatMap { row -> row.split('|').let { all -> all.map { it to all.toSet() } } }
        .groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.flatten().toSet() }

    private val folded = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun plain(s: String): String {
        if (s.length > 48) return fold(s)
        if (folded.size > 6000) folded.clear()
        return folded.getOrPut(s) { fold(s) }
    }

    private fun fold(s: String): String = Words.split(s).filter { t -> t.low.any(Char::isLetterOrDigit) }.joinToString(" ") { latin(it.low) }

    private val letters: Map<Char, String> = "कk खkh गg घgh ङn चch छchh जj झjh ञn टt ठth डd ढdh णn तt थth दd धdh नn पp फph बb भbh मm यy रr लl वv शsh षsh सs हh ळl".split(' ').associate { it[0] to it.drop(1) }
    private val vowels: Map<Char, String> = "अa आa इi ईi उu ऊu ऋri एe ऐai ओo औau ाa िi ीi ुu ूu ृri ेe ैai ोo ौau ंn ःh".split(' ').associate { it[0] to it.drop(1) }

    /** Spells a Devanagari name in Latin letters, so अम्मा finds a contact saved as Amma. */
    fun latin(s: String): String {
        if (s.none { it in '\u0900'..'\u097F' }) return s
        val out = StringBuilder()
        for ((i, c) in s.withIndex()) {
            val l = letters[c]
            if (l == null) { out.append(vowels[c] ?: if (c == '\u094D') "" else c.toString()); continue }
            out.append(l)
            // Every consonant carries an "a" unless something follows that replaces it.
            val next = s.getOrNull(i + 1)
            if (next != null && next in letters) out.append('a')
        }
        return out.toString()
    }

    /** Folds spellings that sound alike, so Karthik finds Kartik and Preeya finds Priya. */
    fun sound(s: String): String {
        var x = s.replace(" ", "")
        for ((a, b) in SOUNDS) x = x.replace(a, b)
        val out = StringBuilder()
        for (c in x) if (out.isEmpty() || out.last() != c) out.append(c)
        return out.toString().trimEnd('h', 'a', 'e')
    }

    private val SOUNDS = listOf(
        "ksh" to "x", "chh" to "c", "ph" to "f", "kh" to "k", "gh" to "g", "th" to "t", "dh" to "d", "bh" to "b", "sh" to "s", "jh" to "j",
        "ck" to "k", "ee" to "i", "oo" to "u", "aa" to "a", "ey" to "i", "iy" to "i", "ay" to "ai", "y" to "i", "w" to "v", "z" to "s", "q" to "k", "ou" to "u"
    )

    /** Edits between two words, counting a swap of neighbours as one. Gives up past [limit]. */
    fun distance(a: String, b: String, limit: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        var prev2 = IntArray(b.length + 1)
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var low = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 1)
                cur[j] = v
                if (v < low) low = v
            }
            if (low > limit) return limit + 1
            val spare = prev2; prev2 = prev; prev = cur; cur = spare
        }
        return prev[b.length]
    }

    fun score(query: String, name: String): Double {
        val q = plain(query)
        val n = plain(name)
        if (q.isEmpty() || n.isEmpty()) return 0.0
        if (q == n) return 1.0
        val qs = q.replace(" ", "")
        val ns = n.replace(" ", "")
        if (qs == ns) return 0.98
        if (same[q]?.contains(n) == true) return 0.97
        val nw = n.split(' ')
        val qw = q.split(' ')
        // "Priya" for Priya Sharma, "chrome" for Google Chrome
        if (qw.all { it in nw }) return if (nw.first() == qw.first()) 0.94 else 0.9
        same[q]?.let { alt -> if (nw.any { it in alt }) return 0.88 }
        if (q.length >= 3 && nw.size >= qw.size && qw.indices.all { nw[it].startsWith(qw[it]) }) return 0.86
        if (qs.length >= 4 && sound(q) == sound(n)) return 0.87
        if (qw.size == 1 && q.length >= 4 && nw.any { it.length >= 4 && sound(it) == sound(q) }) return 0.84
        val limit = when { qs.length >= 9 -> 2; qs.length >= 4 -> 1; else -> 0 }
        if (limit > 0) {
            if (distance(qs, ns, limit) <= limit) return 0.82
            if (qw.size == 1 && nw.any { it.length >= 4 && distance(q, it, limit) <= limit }) return 0.76
        }
        return 0.0
    }

    fun <T> rank(query: String, items: List<T>, atLeast: Double = 0.75, name: (T) -> String): List<Ranked<T>> =
        items.mapNotNull { x -> score(query, name(x)).takeIf { it >= atLeast }?.let { Ranked(x, it) } }
            .sortedWith(compareByDescending<Ranked<T>> { it.score }.thenBy { name(it.item).length })

    /** The one clear winner, or null when two different things match equally well. */
    fun <T> only(query: String, items: List<T>, atLeast: Double = 0.75, name: (T) -> String): Ranked<T>? {
        return clear(rank(query, items, atLeast, name))
    }

    fun <T> clear(r: List<Ranked<T>>): Ranked<T>? {
        val top = r.firstOrNull() ?: return null
        val rival = r.getOrNull(1)
        return if (rival != null && top.score < 0.97 && rival.score > top.score - 0.03) null else top
    }
}
