package dev.tara.engine

/** What a shop's page offers. Read from any page with names and prices on it, whoever made the app. */
object Stall {
    class Offer(val name: String, val price: Double, val node: Node)

    private val money = Regex("(?i)(?:₹|\\brs\\.?|\\binr)\\s?([\\d][\\d,]*(?:\\.\\d{1,2})?)")
    /** Money that isn't the price: what it cost before, what is saved, what the delivery takes. */
    private val aside = Regex("(?i)m\\.?r\\.?p|\\b(?:off|save|saving|emi|month|mo\\b|cash ?back|coupon|deliver\\w*|shipping|fee|was|list price|extra|exchange|upto|up to|above|under|below|orders? (?:of|over)|min\\b|minimum|bank|per (?:unit|100|kg|g|ml|l))")
    /** Things that are sold along with what was asked for, and have its name in theirs. */
    private val extras = Regex("\\b(?:cover|case|covers|cases|charger|cable|glass|protector|skin|strap|stand|holder|adapter|adaptor|pouch|sleeve|sticker|tempered|guard|bumper|refill|spare|compatible|replacement|manual|toy)\\b")
    private fun words(x: String) = Names.plain(x).split(' ').filter { it.length > 1 || it.any(Char::isDigit) }.map { it.removeSuffix("s") }

    /** How much of [query] is in [name], from 0 to 1. */
    fun fits(query: String, name: String): Float {
        val q = words(query).distinct().ifEmpty { return 0f }; val n = words(name).toSet(); val run = Names.plain(name).replace(" ", "")
        val share = q.count { w -> w in n || w.length > 3 && (w in run || n.any { it.length > 4 && Names.distance(it, w, 1) <= 1 }) }.toFloat() / q.size
        return if (extras.containsMatchIn(Names.plain(name)) && !extras.containsMatchIn(Names.plain(query))) share * .4f else share
    }

    /** Everything on [s] that could be [query], with its price. */
    fun read(s: Scene, query: String): List<Offer> {
        val all = s.nodes.filter { s.visible(it) && !it.editable && it.text.isNotBlank() }
        class Price(val v: Double, val n: Node)
        fun price(t: String): Double? { for (m in money.findAll(t)) { val before = t.substring(maxOf(0, m.range.first - 14), m.range.first); val after = t.substring(m.range.last + 1).take(10); if (!aside.containsMatchIn(before) && !Regex("(?i)^\\s*(?:off|/|per|x|cash|saved)").containsMatchIn(after)) return m.groupValues[1].replace(",", "").toDoubleOrNull()?.takeIf { it > 0 } }; return null }
        val prices = all.filter { it.text.length < 60 || money.containsMatchIn(it.text.take(300)) }.mapNotNull { n -> price(n.text)?.let { Price(it, n) } }
        val names = all.filter { it.text.length in 3..260 && fits(query, it.text) >= .6f }.sortedBy { it.box.top }; val out = ArrayList<Offer>()
        for ((i, n) in names.withIndex()) {
            // A whole card can be one single label with everything in it.
            val own = price(n.text); if (own != null) { out += Offer(name(n.text), own, n); continue }
            val end = names.drop(i + 1).firstOrNull { it.box.top > n.box.bottom && kotlin.math.abs(it.box.x - n.box.x) < s.width / 3 }?.box?.top ?: s.height
            // The price stands below the name or beside it, before the next name begins. The first one is what it costs, the ones after it are what it used to cost.
            val mine = prices.filter { p -> p.n.box.top >= n.box.top - n.box.height && p.n.box.top < minOf(end, n.box.bottom + s.height / 3) && (kotlin.math.abs(p.n.box.x - n.box.x) < s.width * 45 / 100 || p.n.box.y in n.box.top..n.box.bottom) }
            val p = mine.minWithOrNull(compareBy({ it.n.box.top / 24 }, { it.n.box.left })) ?: continue; out += Offer(name(n.text), p.v, n)
        }
        return out.distinctBy { it.name to it.price }
    }
    private fun name(t: String) = t.replace('\n', ' ').replace(Regex("\\s+"), " ").trim().let { if (it.length <= 70) it else it.take(70).substringBeforeLast(' ') + "…" }

    /** The cheapest that really is what was asked for. Something far cheaper than all the others is usually something else. */
    fun best(query: String, all: List<Offer>): Offer? {
        val top = all.maxOfOrNull { fits(query, it.name) }?.takeIf { it >= .6f } ?: return null; val same = all.filter { fits(query, it.name) >= top - .01f }
        val mid = same.map { it.price }.sorted()[same.size / 2]; return same.filter { same.size < 3 || it.price >= mid * .35 }.minByOrNull { it.price }
    }

    private val cabs = Regex("\\b(?:uber|ola|rapido|namma yatri|cab|cabs|taxi|auto|rickshaw|blusmart|indrive)\\b")
    /** An app that brings people somewhere has no shelf. What a ride costs shows once it knows where to. */
    fun cab(app: String) = cabs.containsMatchIn(Names.plain(app))

    private val asks = Regex("\\b(?:compare|cheaper|cheapest|lowest price|best price|better price|less expensive|prices?|costs? less|which (?:one )?is (?:cheap\\w*|better))\\b")
    private val padding = "compare check find show tell me please can you could the a an price prices of for on in at from and or between which where who what is are has have it its cheaper cheapest cheap lowest best better less more expensive costs cost than one see get look up search with tara hey now both all apps app shops shop stores store online buy to do does sells selling i want should vs versus including delivery option then tell lowest also my".split(' ').toSet()

    /** The words of [text] that [plain] was made of: "WH-1000XM5" and not "wh 1000 xm 5". */
    private fun said(text: String, plain: String): String { val w = text.split(Regex("\\s+")).map { it.trim(',', '.', '?', '!', '"', '“', '”') }.filter { it.isNotEmpty() }; val want = plain.replace(" ", "")
        for (i in w.indices) for (j in i until minOf(w.size, i + 10)) if (Names.plain(w.subList(i, j + 1).joinToString(" ")).replace(" ", "") == want) return w.subList(i, j + 1).joinToString(" "); return plain }
    private val drops = Regex("^(?:(?:please|tara|hey|ok) )*(?:tell|notify|alert|inform|ping|let) me (?:know )?(?:when|if|once|as soon as) (?:the price of |the )?(.+?) (?:(?:is|are|gets?|go(?:es)?|drops?|falls?|comes?|costs?|sells?|becomes?|reach(?:es)?|hits?)(?: down| available)? )+(?:to |for |at |is )?(?:below|under|less than|cheaper than|lower than|only)(?: rs| rupees| inr)? (\\d+)(?: rs| rupees| rupee| inr)?(?: (?:on|in|at|from) (.+))?$")
    class Alert(val what: String, val below: Double, val apps: List<AppName>)
    /** "Tell me when boat headphones cost less than 1000 on Amazon". Without the name of a shop it is every shop that is installed. */
    fun alert(text: String, apps: List<AppName>, shop: (AppName) -> Boolean): Alert? {
        val m = drops.find(Names.plain(text.replace(Regex("(?<=\\d),(?=\\d)"), "").replace("₹", " "))) ?: return null; val what = m.groupValues[1].split(' ').filter { it !in setOf("a", "an", "my", "some", "price", "of") }.joinToString(" "); if (what.isEmpty() || Regex("\\b(?:battery|volume|temperature|brightness|phone)\\b").containsMatchIn(what)) return null
        val said = m.groupValues[3]; val at = (if (said.isEmpty()) apps.filter(shop) else apps.filter { a -> Names.plain(a.label).let { l -> l.length > 2 && Regex("\\b${Regex.escape(l)}\\b").containsMatchIn(said) } }).distinctBy { it.id }.take(3); return if (at.isEmpty()) null else Alert(said(text, what), m.groupValues[2].toDouble(), at)
    }

    /** "Compare boat headphones on Amazon and Flipkart": the thing, and where to look. Null when it is about something else. */
    fun asked(text: String, apps: List<AppName>): Pair<String, List<AppName>>? {
        val p = Names.plain(text); if (!asks.containsMatchIn(p) || p.split(' ').size > 24) return null
        val at = apps.filter { a -> Names.plain(a.label).let { l -> l.length > 2 && Regex("\\b${Regex.escape(l)}\\b").containsMatchIn(p) } }.sortedBy { p.indexOf(Names.plain(it.label)) }.distinctBy { it.label }.take(4); if (at.size < 2) return null
        var rest = " $p "; for (a in at.sortedByDescending { it.label.length }) rest = rest.replace(" ${Names.plain(a.label)} ", " | ")
        val what = rest.replace("|", " ").split(' ').filter { it.isNotEmpty() && it !in padding }; if (what.isEmpty() || what.size > 9) return null
        return said(text, what.joinToString(" ")) to at
    }
}
