package dev.tara.engine

import kotlinx.serialization.Serializable
import kotlin.math.hypot

@Serializable enum class Role(val word: String) {
    BUTTON("button"), FIELD("field"), SWITCH("switch"), CHECK("checkbox"), TAB("tab"), ITEM("item"), SLIDER("slider"),
    IMAGE("image"), TEXT("text"), LIST("list"), OTHER("control"), OPTION("option"), DROPDOWN("dropdown")
}

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val x get() = (left + right) / 2
    val y get() = (top + bottom) / 2
    val width get() = right - left
    val height get() = bottom - top
    val area get() = width.toLong() * height
    val empty get() = width <= 0 || height <= 0
    fun holds(b: Box) = b.left >= left && b.top >= top && b.right <= right && b.bottom <= bottom
}

/** One control as Android described it at one moment. [at] is its place in the scene's list. */
data class Node(
    val at: Int,
    val parent: Int,
    val role: Role,
    val text: String = "",
    val hint: String = "",
    val id: String = "",
    val box: Box = Box(0, 0, 0, 0),
    val clickable: Boolean = false,
    val holdable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val focused: Boolean = false,
    val password: Boolean = false,
    /** How far a slider is, from 0 to 1. */
    val value: Float? = null,
    /** How many places a slider has when it moves in whole steps, such as a row of numbers. 0 for one that glides. */
    val steps: Int = 0,
    /** Where the numbers along it are drawn, when they had to be read from a picture. */
    val marks: List<Int> = emptyList(),
    /** Read from the picture of the screen. Android knows nothing of it, so only a finger on the glass can press it. */
    val painted: Boolean = false,
) {
    /** Few enough places to count them. "10%" says nothing about how many tickets that is, "place 2 of 10" does. */
    val places: Int get() = if (value == null) 0 else if (marks.isNotEmpty()) marks.size else if (steps in 3..12) steps else 0
}

/** How to find a control again tomorrow, after the app has moved things around. */
@Serializable
data class Mark(
    val text: String? = null,
    val hint: String? = null,
    val id: String? = null,
    val role: Role = Role.OTHER,
    /** Labels beside it, which tell two identical buttons apart. */
    val near: List<String> = emptyList(),
    /** Which one it was among controls with the same label or id. */
    val nth: Int = 0,
    /** Where it sat, as a share of the screen. */
    val x: Float = 0.5f,
    val y: Float = 0.5f,
)

@Serializable enum class Does { OPEN, TAP, HOLD, TYPE, SCROLL, BACK }

/** One step of something Tara was shown. */
@Serializable
data class SkillStep(
    val does: Does,
    val app: String,
    val label: String,
    val target: Mark? = null,
    val text: String? = null,
    val submit: Boolean = false,
    val way: Way? = null,
) {
    fun fill(item: String): SkillStep {
        fun String.f() = replace(ITEM, item)
        return copy(label = label.f(), text = text?.f(), target = target?.copy(text = target.text?.f(), hint = target.hint?.f()))
    }
}

/** Where a control is, or why it can't be used. */
sealed interface Found {
    data class One(val node: Node, val score: Int) : Found
    data class Several(val nodes: List<Node>) : Found
    data object None : Found
}

/** Everything on screen at one moment. Pure data, so finding things can be tested without a phone. */
class Scene(val app: String, val nodes: List<Node>, val width: Int = 1080, val height: Int = 2400, val keyboard: Boolean = false) {

    private val children: Map<Int, List<Node>> by lazy { nodes.groupBy { it.parent } }

    /** A small menu that has opened over a page: a few rows of one width below each other, and nothing else to press. The makers of the app have written what stands in it. */
    val menu: Boolean by lazy { val r = nodes.filter { visible(it) && it.clickable }; r.size in 2..14 && nodes.none { it.editable } && r[0].box.width < width * .8f && r.all { kotlin.math.abs(it.box.left - r[0].box.left) < 9 && kotlin.math.abs(it.box.width - r[0].box.width) < 9 } && r.map { it.box.top }.distinct().size == r.size }

    /** Android says next to nothing about this page, although there is one: a game, or an app that keeps its page to itself. */
    val blank: Boolean by lazy {
        val said = nodes.count { !it.painted && visible(it) && it.text.ifBlank { it.hint }.count(Char::isLetter) >= 2 }
        // A button with a name is proof enough that Android knows this page, however little there is on it. Reading its picture as well would only take time.
        val able = nodes.any { !it.painted && visible(it) && it.enabled && (it.clickable || it.editable) && name(it).count(Char::isLetter) >= 2 }
        // Unless all that is named lies in a single strip: then it is only the bar of tabs, and what is above it keeps to itself.
        val strips = nodes.filter { !it.painted && visible(it) && it.text.ifBlank { it.hint }.count(Char::isLetter) >= 2 }.map { it.box.y * 10 / height.coerceAtLeast(1) }.distinct().size
        player == null && said < 6 && (canvas != null || nodes.size < 12) && (!able || strips <= 1 || canvas != null && said < 3)
    }

    /** The same page together with what could be read in its picture. */
    fun with(lines: List<Painted>): Scene {
        val known = nodes.filter { visible(it) && it.text.ifBlank { it.hint }.isNotBlank() }.map { it.box to Names.plain(it.text.ifBlank { it.hint }) }
        val more = lines.filter { l -> val t = Names.plain(l.text); l.sure > .6f && t.isNotEmpty() && known.none { (b, w) -> l.box.x in b.left..b.right && l.box.y in b.top..b.bottom && (t in w || w in t) } }
        return Scene(app, nodes + more.mapIndexed { i, l -> val b = PRESS.matches(Names.plain(l.text)) || l.text.trim() in setOf("+", "-", "−"); Node(nodes.size + i, -1, if (b) Role.BUTTON else Role.TEXT, l.text, box = l.box, clickable = b, painted = true) }, width, height, keyboard)
    }

    /** What a person would call this control: its own words, else the words inside it. */
    fun label(n: Node): String {
        if (n.password) return n.hint.ifBlank { "Password" }
        val own = n.text.ifBlank { n.hint }.said()
        if (own.isNotBlank()) return own
        val out = ArrayList<String>()
        fun walk(x: Node, depth: Int) {
            if (depth > 6 || out.size >= 4) return
            for (c in children[x.at].orEmpty()) {
                if (c.clickable && c.at != n.at) continue
                val w = c.text.ifBlank { c.hint }.said()
                if (w.isNotEmpty() && !c.password) out += w else walk(c, depth + 1)
            }
        }
        walk(n, 0)
        return out.distinct().take(4).joinToString(", ")
    }

    /** Icon fonts put pictures where letters go. Nobody can say those. */
    private fun String.said() = if (any { it in '\uE000'..'\uF8FF' }) filterNot { it in '\uE000'..'\uF8FF' }.trim() else trim()

    private val labels: Map<Int, String> by lazy { nodes.associate { it.at to label(it) } }
    fun name(n: Node) = labels[n.at].orEmpty()

    fun visible(n: Node) = !n.box.empty && n.box.right > 0 && n.box.bottom > 0 && n.box.left < width && n.box.top < height

    /** The control that would actually receive a touch on [n]. */
    fun touchable(n: Node): Node {
        var x: Node? = n
        while (x != null) {
            if (x.clickable || x.editable) return x
            x = nodes.getOrNull(x.parent)
        }
        return n
    }

    /**
     * The things on this screen that people would count as [kind], from top to bottom. Null when that can't be told for
     * sure, because pressing the wrong thing is worse than asking someone who can.
     */
    fun content(kind: String): List<Node>? {
        val able = nodes.filter { visible(it) && it.clickable && it.enabled && name(it).isNotBlank() && it.box.height > height / 40 }.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        val one = kind.removeSuffix("s")
        // "Zaalima, Song • Arijit Singh": many lists say of every row what it is, and then only those count.
        if (one in KINDS) able.filter { n -> Regex("(?i)(?:^|[,•·|\\n]\\s*)$one\\b\\s*(?:[•·,|]|$)").containsMatchIn(name(n)) && !ADVERT.containsMatchIn(name(n)) }.let { if (it.isNotEmpty()) return it }
        // On a page of search results every one of them carries its address.
        if (one in SITES) able.filter { ADDRESS.containsMatchIn(name(it)) && !ADVERT.containsMatchIn(name(it)) && it.box.width > width / 3 }.distinctBy { it.box.top / 12 }.let { l -> if (l.size >= 2) return l; if (one != "result" && one != "link") return l.ifEmpty { null } }
        fun own(l: List<Node>) = l.filterNot { ADVERT.containsMatchIn(name(it)) }
        if (one in CLIPS) return own(able.filter { CLIP.containsMatchIn(name(it)) }).ifEmpty { null }
        val role = ROLES[kind] ?: ROLES[one]
        if (role != null && role != Role.ITEM) return able.filter { it.role == role }.ifEmpty { null }
        if (one !in THINGS) return if (role != null) null else able.filter { Names.plain(name(it)).contains(kind) }.ifEmpty { null }
        // Things in a list look alike: the same width, starting at the same edge, or side by side in rows.
        val big = own(able).filter { it.role != Role.TAB && it.box.height > height / 22 && it.box.width > width / 4 && it.box.bottom <= height * 97 / 100 }
        return big.groupBy { it.box.width / (width / 12) }.values.filter { it.size >= 2 }.maxByOrNull { g -> g.sumOf { it.box.area } }?.takeIf { g -> g.sumOf { it.box.area } * 4 > big.sumOf { it.box.area } }
    }

    /** "The third video" as a number and a kind, for counting on past the edge of the screen. Null when it isn't that. */
    fun counted(said: String): Pair<Int, String>? {
        val w = Words.split(said).filter { it.low.any(Char::isLetterOrDigit) }.map { it.low }.dropWhile { it in setOf("the", "on", "a", "an", "that", "this") }
        return if (w.size < 2) null else ORDINALS[w.first()]?.takeIf { it in 1..12 }?.let { it to w.drop(1).joinToString(" ").removePrefix("of the ") }
    }

    /** Finds a control from what a person said, such as "the search button" or "third video". */
    fun find(said: String): Found {
        var words = Words.split(said).filter { it.low.any(Char::isLetterOrDigit) }.map { it.low }
        var role: Role? = null
        var nth: Int? = null
        while (words.size > 1 && words.first() in setOf("the", "on", "a", "an", "that", "this")) words = words.drop(1)
        if (words.size > 1 && words.first() in ORDINALS) { nth = ORDINALS[words.first()]; words = words.drop(1) }
        if (nth == null) while (words.size > 1 && words.last() in ROLES) { role = ROLES[words.last()]; words = words.dropLast(1) }
        val want = words.joinToString(" ")
        if (want.isEmpty()) return Found.None

        if (nth != null) {
            val list = content(want.removePrefix("of the ")) ?: return Found.None
            return list.getOrNull(if (nth < 0) list.size + nth else nth - 1)?.let { Found.One(it, 80) } ?: Found.None
        }
        // "This one" and "that video" name nothing. Guessing would press something else, so whoever can judge the screen decides.
        if (Here.points(said)) return Found.None

        val scored = nodes.asSequence().filter { visible(it) && it.enabled }.mapNotNull { n ->
            val own = Names.plain(n.text.ifBlank { n.hint })
            val full = if (own.isEmpty()) Names.plain(name(n)) else own
            if (full.isEmpty()) return@mapNotNull null
            var s = when {
                full == want -> 100
                full.replace(" ", "") == want.replace(" ", "") -> 97
                n.hint.isNotBlank() && Names.plain(n.hint) == want -> 95
                full.startsWith("$want ") -> 82
                " $full ".contains(" $want ") -> 74
                n.id.isNotEmpty() && n.id.replace('_', ' ').lowercase() == want -> 72
                full.split(' ').size <= 4 && Names.score(want, full) >= 0.8 -> 66
                want.length >= 4 && full.split(' ').any { it.startsWith(want) } -> 60
                else -> return@mapNotNull null
            }
            val target = touchable(n)
            if (!target.clickable && !target.editable) s -= 25
            if (role != null) s += if (target.role == role || n.role == role) 8 else -4
            if (full.length > want.length * 6) s -= 10
            Triple(target, s, n)
        }.groupBy { it.first.at }.map { (_, v) -> v.maxBy { it.second } }.sortedByDescending { it.second }

        val top = scored.firstOrNull() ?: return Found.None
        if (top.second < 50) return Found.None
        val rivals = scored.filter { it.second >= top.second - 2 && it.first.at != top.first.at }
            // A label inside a bigger control with the same name is one choice, not two.
            .filterNot { it.first.box.holds(top.first.box) || top.first.box.holds(it.first.box) }
        return if (rivals.isEmpty()) Found.One(top.first, top.second)
        else Found.Several((listOf(top) + rivals).map { it.first }.sortedWith(compareBy({ it.box.top }, { it.box.left })).take(9))
    }

    /**
     * The item a model means by a number and its words. When the two disagree the words win, because small models miscount
     * more often than they misread. Null when nothing on the screen goes by those words.
     */
    fun pick(at: Int?, words: String?): Node? {
        val n = at?.let(nodes::getOrNull)?.takeIf(::visible)
        val want = words?.let(Names::plain).orEmpty().take(70)
        // The keys of a calculator are one sign each, and there a wrong number is a wrong sum. What is written on the key counts.
        val sign = words?.trim().orEmpty()
        if (want.length < 2) {
            if (sign.isEmpty() || sign.length > 3 || n != null && name(n).trim().equals(sign, true)) return n
            return nodes.filter { visible(it) && it.clickable && it.enabled && name(it).trim().equals(sign, true) }.singleOrNull() ?: n
        }
        fun fits(x: Node): Boolean { val have = Names.plain(name(x)).ifEmpty { Names.plain(x.id.replace('_', ' ')) }.take(120); return have.isEmpty() || have.contains(want) || want.contains(have) || Names.score(want, have) >= .6 || want.split(' ').filter { it.length > 2 }.let { w -> w.isNotEmpty() && w.count { it in have } * 3 >= w.size * 2 } }
        if (n != null && fits(n)) return n
        return when (val f = find(words!!)) { is Found.One -> f.node.takeIf { f.score >= 60 }; is Found.Several -> f.nodes.first(); Found.None -> null }
    }

    /**
     * Whether an app is at its front door. In the middle of something there is a way back at the top, or a small page lies over
     * another one. At the front there are tabs or a search, and nothing leads back.
     */
    val front: Boolean get() {
        val able = nodes.filter { visible(it) && it.enabled && (it.clickable || it.editable) }
        val back = able.any { n -> n.box.y < height / 8 && n.box.x < width / 4 && Regex("(?i)^(?:back|go back|navigate up|up|close|cancel|dismiss)\\b.{0,24}$").matches(named(n).trim()) || n.id.contains("back", true) && n.box.y < height / 8 && n.box.x < width / 4 }
        val tabs = able.count { n -> n.box.y > height * 85 / 100 && n.box.width in width / 9..width / 2 && name(n).isNotBlank() } >= 3
        return !back && (tabs || searchBox != null || glass() != null)
    }

    private fun named(n: Node) = name(n).trim().ifBlank { n.id.replace('_', ' ') }
    /** The box to search this app with, and never the one a message is written in. */
    val searchBox: Node? get() = nodes.filter { visible(it) && it.editable && it.enabled && !it.password && FINDS.containsMatchIn(name(it) + " " + it.hint + " " + it.id.replace('_', ' ')) }
        // A cab app has two of them, and only one is for where to go. The other says where somebody stands.
        .minByOrNull { n -> (if (START.containsMatchIn(n.hint + " " + n.id.replace('_', ' '))) 4 else 0) + (if (n.focused) 0 else 1) }
    /** The magnifier, or whatever else leads to the box: a tab, a line that says "Search". Not the microphone and not the camera beside it. */
    fun glass(not: String? = null): Node? = nodes.filter { n -> visible(n) && n.enabled && !n.editable && touchable(n).clickable && named(n).let { w -> w.length < 60 && w != not && GLASS.containsMatchIn(w) && !ASIDE.containsMatchIn(w) } }.minByOrNull { n -> (if (Names.plain(named(n)).startsWith("search")) 0 else 40) + (if (n.box.y < height / 4) 0 else 10) + minOf(named(n).length, 30) / 3 }

    /** The very same thing as [old] from an earlier look, if it is still where it was. Whatever else has moved on the page doesn't matter then. */
    fun still(old: Node): Node? = nodes.firstOrNull { n -> n.role == old.role && n.enabled == old.enabled && n.id == old.id && n.text == old.text && n.hint == old.hint && visible(n) && kotlin.math.abs(n.box.left - old.box.left) <= 12 && kotlin.math.abs(n.box.top - old.box.top) <= 12 && kotlin.math.abs(n.box.right - old.box.right) <= 12 && kotlin.math.abs(n.box.bottom - old.box.bottom) <= 12 }

    /** What a button that exists many times belongs to: the dish beside "ADD", the person beside "Follow". */
    private fun owner(n: Node): String? = beside(n).map { it.said().replace(Regex("""\s+"""), " ") }.filter { t -> t.count(Char::isLetter) >= 4 && Names.plain(t) != Names.plain(name(n)) && !Regex("(?i)^(?:rs|inr|off|save|only|new|ad|add|follow|like|buy|book|from|sponsored)\\b.{0,8}$").matches(t) }.maxByOrNull { minOf(it.length, 40) - (if (it.length > 60) 30 else 0) }?.take(44)

    /** The three labels closest to [n], favouring its own row. */
    private fun beside(n: Node): List<String> = nodes.filter { it.at != n.at && visible(it) && it.text.isNotBlank() && it.text.length <= 40 && !it.password && !n.box.holds(it.box) && it.text.trim() != name(n) }
        .sortedBy { hypot((it.box.x - n.box.x).toDouble(), (it.box.y - n.box.y) * 2.0) }.map { it.text.trim() }.distinct().take(3)

    /** Describes [n] well enough to find it again. */
    fun mark(n: Node): Mark {
        val label = name(n)
        val twins = nodes.filter { visible(it) && it.role == n.role && it.id == n.id && name(it) == label }.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        val near = beside(n)
        return Mark(
            text = label.take(120).ifBlank { null }, hint = n.hint.take(120).ifBlank { null }, id = n.id.ifBlank { null }, role = n.role, near = near,
            nth = twins.indexOfFirst { it.at == n.at }.coerceAtLeast(0), x = n.box.x.toFloat() / width, y = n.box.y.toFloat() / height
        )
    }

    /**
     * Finds a remembered control. Several weak signs together beat one strong sign, so a button that was
     * renamed, moved or given a new id is still found, and a different button in the old place is not.
     */
    fun locate(m: Mark): Found {
        val wantText = m.text?.let(Names::plain)
        val wantHint = m.hint?.let(Names::plain)
        val idCount = if (m.id == null) 0 else nodes.count { it.id == m.id && visible(it) }
        val list = nodes.filter { visible(it) && it.enabled && (it.clickable || it.editable || it.checkable || it.holdable || it.scrollable || it.role == m.role) }
        val scored = list.map { n ->
            val text = Names.plain(name(n))
            var s = 0
            if (m.id != null && n.id == m.id) s += if (idCount == 1) 55 else 28
            if (!wantText.isNullOrEmpty()) s += when {
                text == wantText -> 45
                text.isEmpty() -> 0
                text.startsWith(wantText) || wantText.startsWith(text) -> 26
                Names.distance(text.take(40), wantText.take(40), 2) <= 2 && wantText.length > 5 -> 24
                m.id != null && n.id == m.id && idCount == 1 -> -6
                else -> -22
            }
            if (!wantHint.isNullOrEmpty() && wantHint != wantText && Names.plain(n.hint) == wantHint) s += 24
            s += if (n.role == m.role) 8 else -12
            if (m.near.isNotEmpty() && s > 20) {
                // The label closest to it says which of several identical buttons this one is.
                val mine = beside(n)
                s += if (mine.firstOrNull() == m.near[0]) 22 else if (m.near[0] in mine) 8 else 0
                s += 3 * m.near.drop(1).count { it in mine }
            }
            val away = hypot(n.box.x.toDouble() / width - m.x, n.box.y.toDouble() / height - m.y)
            s += ((1 - away * 2).coerceIn(0.0, 1.0) * 10).toInt()
            n to s
        }.filter { it.second >= 45 }.sortedByDescending { it.second }
        val top = scored.firstOrNull() ?: return Found.None
        val close = scored.filter { it.second >= top.second - 5 }
        if (close.size == 1) return Found.One(top.first, top.second)
        // Identical rows: trust the order they had when Tara was shown.
        val twins = close.map { it.first }.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        val same = twins.map { Names.plain(name(it)) }.distinct().size == 1
        if (same && twins.size > m.nth && twins.map { it.id }.distinct().size == 1) return Found.One(twins[m.nth], top.second)
        return Found.Several(twins)
    }

    /** Why Tara should keep her hands off this screen, or null. */
    fun offLimits(): String? = Guard.app(app) ?: Guard.words(nodes.asSequence().filter { visible(it) && !written(it) }.map { if (it.password) "" else it.text })
    /** A long text in one of several rows that look alike, such as a message in the inbox. Somebody wrote it, and it says nothing about what the page itself wants. */
    private fun written(n: Node): Boolean {
        if (n.text.length <= 45 || n.editable) return false; val t = touchable(n); if (!t.clickable || t.editable) return false
        return nodes.count { it.at != t.at && it.clickable && visible(it) && it.box.left == t.box.left && it.box.width == t.box.width && name(it).length > 20 } >= 2
    }

    /** A large part of the screen Android knows nothing about: a game, a drawing, a map, a video. */
    val canvas: Node? by lazy { nodes.filter { visible(it) && children[it.at].isNullOrEmpty() && it.box.area > width.toLong() * height / 4 && name(it).isBlank() && !it.password }.maxByOrNull { it.box.area } }

    /** The tallest stretch of the screen without a word or a control in it. Drawing apps often don't tell Android about their canvas at all. */
    val clearing: Box? by lazy {
        val taken = nodes.filter { visible(it) && (it.text.isNotBlank() || it.hint.isNotBlank() || it.clickable || it.editable || it.checkable) && it.box.area < width.toLong() * height / 4 }.map { it.box.top to it.box.bottom }.sortedBy { it.first }
        var at = height / 28; var best: Box? = null
        for ((t, b) in taken + (height * 24 / 25 to height)) { if (t - at > (best?.height ?: (height / 4))) best = Box(width / 40, at + height / 120, width - width / 40, t - height / 120); at = maxOf(at, b) }
        best
    }

    /** True when the words on the screen say too little to work with, so a picture is needed. A page with nothing but a search box to fill says enough. */
    val thin: Boolean by lazy { val said = nodes.count { visible(it) && (it.clickable || it.editable || it.checkable) && name(it).isNotBlank() }; said < 3 && words.size < 5 && nodes.none { it.editable && visible(it) } || said < 9 && words.size < 9 && canvas?.let { it.box.area > width.toLong() * height * 2 / 5 } == true }

    /** The page is still being fetched: a wheel turns, or grey boxes stand where the words will be. Nobody can do anything with it yet. */
    val loading: Boolean by lazy { words.size < 14 &&
        // With more on it than the way back and a search, a page is there, and the bar shows how full the battery is.
        nodes.filter { visible(it) && it.enabled && (it.clickable || it.editable) && name(it).count(Char::isLetter) >= 2 }.distinctBy { name(it) }.size <= 3 && nodes.any { visible(it) && !it.editable && (LOADS.containsMatchIn(it.id.replace('_', ' ')) || WAITS.matches(it.text.ifBlank { it.hint }.trim())) } }

    /** The words on the screen, each line once. */
    val words: List<String> by lazy { nodes.filter { visible(it) && !it.password && it.text.isNotBlank() && it.text.any(Char::isLetterOrDigit) }.map { it.text.trim().replace(Regex("""\s+"""), " ").take(60) }.distinct() }

    /** What makes this the page it is, whatever it says today: its controls, without the numbers in their names. */
    private val frame: Set<String> by lazy { nodes.filter { visible(it) && (it.clickable || it.editable || it.checkable || it.role == Role.TAB) }.map { n -> n.id.ifBlank { "" } + "|" + Names.plain(name(n)).filterNot(Char::isDigit).trim().take(40) }.toSet() }
    /** Whether [o] is the same page, perhaps with something new on it. */
    fun same(o: Scene): Boolean { if (app != o.app) return false; if (frame.isEmpty() || o.frame.isEmpty()) return words == o.words; val both = frame.count { it in o.frame }; return both * 10 >= maxOf(frame.size, o.frame.size) * 7 }
    /** Lines that are here now and weren't on [was]. Times of day don't count, they change by themselves. */
    fun since(was: Scene): List<String> { val old = was.words.toSet(); return words.filter { it !in old && !CLOCK.matches(it) } }

    /** What a person would say changed between this screen and [now], in a few words. */
    fun news(now: Scene, label: (String) -> String = { it }): String {
        if (now.app != app) return "now in ${label(now.app)}"
        val was = words.toSet(); val fresh = now.words.filter { it !in was }
        fun states(s: Scene) = s.nodes.filter { it.checkable && s.visible(it) }.groupBy { s.name(it) }.filter { it.value.size == 1 && it.key.isNotBlank() }.mapValues { it.value[0].checked }
        val before = states(this); val flips = states(now).filter { (k, v) -> before[k] != null && before[k] != v }.map { (k, v) -> "\"${k.take(40)}\" is now ${if (v) "on" else "off"}" }
        return when {
            flips.isNotEmpty() -> flips.take(2).joinToString(", ")
            fresh.size >= 4 && fresh.size > was.size / 2 -> "a new screen opened: " + fresh.take(3).joinToString(", ") { "\"$it\"" }
            fresh.isNotEmpty() -> "now shows " + fresh.take(3).joinToString(", ") { "\"$it\"" }
            now.print() != print() -> "something moved"
            else -> "nothing changed"
        }
    }

    /** A short, numbered description for a model. Password contents never appear. Words from [goal] are kept when there is too much to tell. */
    fun brief(limit: Int = 90, goal: String = ""): List<Pair<Int, String>> {
        val all = describe(400)
        if (all.size <= limit) return all
        val want = Names.plain(goal).split(' ').filter { it.length > 3 }.toSet()
        val keep = all.withIndex().sortedByDescending { (i, x) -> (if (want.any { it in Names.plain(x.second) }) 1000 else 0) + (if (nodes[x.first].let { it.clickable || it.editable || it.checkable }) 300 else 0) - i }.take(limit).map { it.index }.toSet()
        return all.filterIndexed { i, _ -> i in keep }
    }

    /** The control that [n] is only a part of. */
    private fun holder(n: Node): Node? { var x = nodes.getOrNull(n.parent); while (x != null) { if (x.clickable || x.editable) return x; x = nodes.getOrNull(x.parent) }; return null }

    /** Whether there is more to see further down or up. */
    /** Where a video plays, when it has a place of its own on the page. */
    val player: Node? by lazy { nodes.filter { visible(it) && it.box.width > width * 8 / 10 && it.box.height in height / 8..height * 7 / 10 && (PLAYER.containsMatchIn(it.id) || Names.plain(it.hint).startsWith("video player")) }.minWithOrNull(compareBy({ it.box.top }, { -it.box.area })) ?: played }
    /** Some apps don't name the video at all. But the bar that says "48 seconds of 3 minutes 15 seconds" runs along its lower edge, and the picture above it is about half as high as it is wide. */
    private val played: Node? by lazy {
        nodes.firstOrNull { visible(it) && it.box.width > width * 7 / 10 && it.box.height < height / 8 && LASTS.containsMatchIn(it.hint.ifBlank { it.text }) }?.let { bar ->
            val h = minOf(bar.box.width * 9 / 16, bar.box.y); if (h < height / 9) null else bar.copy(text = "", hint = "", value = null, clickable = false, box = Box(bar.box.left, bar.box.y - h, bar.box.right, bar.box.y))
        }
    }
    /** Whether the buttons that lie on the video can be seen right now. */
    val dials: Boolean get() { val p = player ?: return false; return nodes.count { n -> visible(n) && n.clickable && n !== p && n.box.area * 4 < p.box.area && n.box.x in p.box.left..p.box.right && n.box.y in p.box.top..p.box.bottom && name(n).isNotBlank() } >= 2 }

    /** Reels, Shorts and their like: one video fills the page, with hearts and speech bubbles in a column on the right. */
    val clips: Boolean by lazy {
        val side = nodes.filter { visible(it) && it.clickable && it.box.x > width * 77 / 100 && it.box.y > height / 5 }.map { it to Names.plain(name(it)) }
        val heart = side.firstOrNull { (_, n) -> n.startsWith("like") || n.startsWith("unlike") || n == "love" }?.first
        heart != null && side.any { (n, w) -> "comment" in w && n.box.y > heart.box.y && kotlin.math.abs(n.box.x - heart.box.x) < width / 9 }
    }

    val scrolls: Boolean by lazy { nodes.any { it.scrollable && visible(it) && it.box.height > height / 4 } }

    private fun describe(limit: Int): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        val said = HashSet<String>(); var nameless = 0
        // A row and the switch in it are one thing to a person, so the switch is told with its row.
        val switches = HashMap<Int, Node>(); val part = HashSet<Int>()
        for (n in nodes) if (n.checkable && !n.clickable && visible(n)) holder(n)?.let { h -> if (!h.checkable) { if (h.role != Role.DROPDOWN) switches[h.at] = n; part += n.at } }
        val order = nodes.filter { visible(it) }.sortedWith(compareBy({ it.box.top / 24 }, { it.box.left })); var described = 0
        val twins = order.filter { it.clickable }.groupingBy { name(it).replace(Regex("""\s+"""), " ").take(90).ifBlank { it.id } }.eachCount()
        for (n in order) {
            if (out.size >= limit) break
            if (n.at in part) continue
            // A video hides its buttons, and only its description says so. A touch brings them back.
            if (n === player && !dials) { out += n.at to "video \"${n.hint.said().ifBlank { "player" }}\" (its buttons for full screen, speed, captions and quality are hidden, tap shows them)"; continue }
            val acts = n.clickable || n.editable || n.checkable || n.value != null
            val label = name(n).replace(Regex("""\s+"""), " ").take(90)
            // What a page only describes, such as a picture, a map or a chart, is there as well, although nothing happens on a tap.
            if (!acts && n.text.said().isBlank()) {
                val h = n.hint.said().replace(Regex("""\s+"""), " ").take(90)
                if (h.length < 4 || h in said || n.box.area * 260 < width.toLong() * height || described >= 14 || dev.tara.engine.play.SeatList.read(h, n.box) != null || holder(n)?.let { h in name(it).replace(Regex("""\s+"""), " ") } == true) continue
                described++; said += h; out += n.at to "${if (n.role == Role.IMAGE) "picture" else "part"} \"$h\""; continue
            }
            if (!acts && (label in said || holder(n)?.let { label in name(it).replace(Regex("""\s+"""), " ") } == true)) continue
            if (acts && label.isBlank() && n.id.isBlank() && n.at != canvas?.at) {
                // Many a close button is only a drawing. Where it sits is all there is to say about it, and usually enough.
                if (n.box.area < width.toLong() * height / 24 && nameless++ < 8) out += n.at to "button without a name, ${where(n.box)}"
                continue
            }
            if (n.at == canvas?.at) { out += n.at to "picture or game, look to see it"; continue }
            said += label
            val state = buildList {
                (if (n.checkable) n else switches[n.at])?.let { if (it.role == Role.OPTION) { if (it.checked) add("chosen") } else add(if (it.checked) "on" else "off") }
                n.value?.let { add(if (n.places > 0) "place ${Math.round(it * (n.places - 1)) + 1} of ${n.places}" else "${(it * 100).toInt()}%") }
                if (n.selected) add("selected")
                if (n.focused && n.editable) add("focused")
                if (!n.enabled) add("disabled")
                if (n.password) add("private")
            }
            val tail = (if (acts && n.box.area * 12 < width.toLong() * height && (twins[label.ifBlank { n.id }] ?: 0) > 1) owner(n)?.let { " at \"$it\"" }.orEmpty() else "") + if (state.isEmpty()) "" else state.joinToString(", ", " (", ")")
            val what = if (n.role == Role.OTHER && !acts || n.role == Role.LIST && !acts) Role.TEXT.word else if (n.role == Role.LIST) Role.ITEM.word else n.role.word
            out += n.at to "$what \"${label.ifBlank { n.id.replace('_', ' ') }}\"$tail"
        }
        return out
    }

    private fun where(b: Box): String { val v = if (b.y < height * 3 / 20) "top" else if (b.y > height * 17 / 20) "bottom" else "middle"; val h = if (b.x < width / 4) "left" else if (b.x > width * 3 / 4) "right" else "centre"; return "$v $h" }

    /** Changes only when something a person would notice changes. */
    fun print(): Int {
        var h = app.hashCode()
        for (n in nodes) if (visible(n)) h = h * 31 + (n.role.ordinal * 7 + n.text.hashCode() + n.hint.hashCode() + (if (n.checked) 1 else 0) + (if (n.selected) 2 else 0) + n.box.y / 40)
        return h
    }

    companion object {
        private val LOADS = Regex("(?i)\\b(?:progress ?(?:bar|wheel|indicator|circular)?|loading|loader|shimmer\\w*|skeleton\\w*|spinner|lottie loader)\\b"); private val WAITS = Regex("(?i)(?:loading|please wait|fetching|one moment|hang on|almost there)[.!]?|(?:loading|please wait|fetching|getting|searching|finding|one moment|just a (?:sec|second|moment)|hang on|almost there)\\b.{0,40}(?:…|\\.\\.\\.)")
        private val CLOCK = Regex("""(?i)\d{1,2}[:.]\d{2}([:.]\d{2})?\s*([ap]\.?m\.?)?|\d{1,3}\s?%""")
        private val ROLES = mapOf(
            "button" to Role.BUTTON, "icon" to Role.BUTTON, "btn" to Role.BUTTON, "tab" to Role.TAB, "option" to Role.ITEM, "item" to Role.ITEM,
            "link" to Role.BUTTON, "switch" to Role.SWITCH, "toggle" to Role.SWITCH, "checkbox" to Role.CHECK, "dropdown" to Role.DROPDOWN, "field" to Role.FIELD, "box" to Role.FIELD,
            "bar" to Role.FIELD, "video" to Role.ITEM, "result" to Role.ITEM, "post" to Role.ITEM, "photo" to Role.ITEM, "chat" to Role.ITEM, "row" to Role.ITEM,
            "message" to Role.ITEM, "email" to Role.ITEM, "song" to Role.ITEM, "one" to Role.ITEM, "thing" to Role.ITEM
        )
        /** What stands on buttons everywhere, for telling them from other words when there is only a picture. */
        private val PRESS = Regex("(?:add|buy|book|view|place|continue|next|ok|okay|done|skip|save|send|share|follow|like|play|start|stop|pause|resume|retry|restart|close|cancel|apply|proceed|checkout|check out|order|reorder|sign in|log in|login|sign up|search|menu|install|get|open|download|join|subscribe|accept|decline|confirm|select|choose|submit|pay|allow|deny|yes|no|more|see all|view all|edit|remove|delete|back|home|settings|profile|new game|quit|exit|try again|got it|let s go|go)(?: \\S+){0,2}")
        private val CLIPS = setOf("video", "clip", "reel", "short", "movie", "episode", "film")
        private val CLIP = Regex("(?i)\\b\\d+ (hours?|minutes?|seconds?|hr|min|sec)\\b|\\b[\\d.,]+ ?[KMBL]?n? views\\b|\\bplay (video|short|reel)\\b|\\b\\d{1,2}:\\d{2}\\b")
        fun advert(name: String) = ADVERT.containsMatchIn(name)
        private val KINDS = setOf("song", "track", "artist", "album", "playlist", "episode", "podcast", "show", "video", "movie", "film", "restaurant", "dish", "person", "group", "page", "event", "profile", "job", "company")
        private val SITES = setOf("result", "search result", "website", "web site", "site", "web page", "webpage", "link")
        private val ADDRESS = Regex("(?i)(?:https?://|www\\.)[a-z0-9-]+\\.|\\b[a-z0-9-]{2,}\\.(?:com|org|in|net|co|io|gov|edu|tv|app|dev|info)\\b")
        private val FINDS = Regex("(?i)\\b(?:search|find|look (?:for|up)|where to|looking for|discover|explore|query)\\b")
        private val GLASS = Regex("(?i)^(?:tap to |click to )?(?:search|find)\\b|\\bsearch (?:button|icon|tab|bar|box|field)\\b|\\bsearch$|\\b(?:open|go to) (?:the )?search\\b|\\bsearch page\\b|magnif|^explore\\b|^where (?:to|are you going)\\b|^(?:enter |set |choose |search )?(?:your )?(?:destination|drop(?:[ -]?off)?(?: location| point)?)$")
        private val START = Regex("(?i)\\b(?:pick ?up|source|origin|from|current location|starting point)\\b")
        private val ASIDE = Regex("(?i)\\b(?:voice|mic|microphone|camera|image|photo|scan|lens|clear|history|recent|filter|settings|friends? to)\\b")
        private val LASTS = Regex("(?i)\\d+ (?:hours?|minutes?|seconds?|mins?|secs?)\\b.{0,30}\\b(?:of|out of)\\b.{0,14}\\d+ (?:hours?|minutes?|seconds?|mins?|secs?)\\b|\\b\\d{1,2}:\\d{2} (?:of|/) \\d{1,2}:\\d{2}\\b")
        private val PLAYER = Regex("(?i)(?:^|_)(?:watch_player|(?:video_|exo_|media_)?player(?:_view|_container|_surface|_layout|_frame|_root)?|video_(?:view|surface|container|layout|frame)|exo_content_frame|surface_view|texture_view)$")
        private val ADVERT = Regex("(?i)\\b(sponsored|promoted|advertisement)\\b|^ad\\b")
        /** Words that fit whatever is in a list. "The first restaurant" has to be judged by what is really there. */
        private val THINGS = setOf("option", "item", "result", "row", "one", "thing", "card", "suggestion", "entry")
        private val ORDINALS = mapOf(
            "first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "fifth" to 5, "sixth" to 6, "seventh" to 7, "eighth" to 8, "ninth" to 9, "tenth" to 10, "1st" to 1, "2nd" to 2, "3rd" to 3, "4th" to 4, "5th" to 5, "top" to 1, "topmost" to 1, "last" to -1, "bottom" to -1,
            "pehla" to 1, "pehli" to 1, "dusra" to 2, "dusri" to 2, "teesra" to 3, "teesri" to 3, "aakhri" to -1
        )
    }
}

/** Places and moments where Tara stops and hands the phone back. */
object Guard {
    private val apps = setOf(
        "com.google.android.apps.nbu.paisa.user", "com.phonepe.app", "net.one97.paytm", "in.org.npci.upiapp", "com.dreamplug.androidapp",
        "com.mobikwik_new", "com.freecharge.android", "com.paypal.android.p2pmobile", "com.google.android.apps.walletnfcrel", "com.samsung.android.spay",
        "com.x8bit.bitwarden", "com.agilebits.onepassword", "com.onepassword.android", "com.lastpass.lpandroid", "com.dashlane", "keepass2android.keepass2android",
        "com.google.android.apps.authenticator2", "com.azure.authenticator", "com.authy.authy", "com.zerodha.kite3", "com.nextbillion.groww", "com.upstox.pro",
        "com.coinbase.android", "com.binance.dev", "com.wazirx", "in.gov.uidai.mAadhaarPlus", "com.digilocker.android"
    )
    private val appWords = Regex("""bank(ing|s)?([._]|$)|(^|[._])(netbanking|upi|wallet|authenticator|keepass|passwordmanager)|(^|[._])(sbi|hdfc|icici|axis|kotak|pnb|canara|idfc|yono)[a-z]*([._]|$)""")
    private val privateWords = Regex("""(?i)\b(upi pin|enter (your )?(m?pin|cvv|otp|one[- ]time password)|card number|cvv|net ?banking|security code|expiry date|enter passcode|seed phrase|recovery phrase)\b""")
    private val money = Regex("""(?i)^(pay|pay now|pay ₹.*|pay rs.*|proceed to pay|make payment|send money|transfer( now)?|confirm payment|buy now|place (your )?order|place order|order now|checkout|proceed to checkout|complete purchase|purchase|subscribe( now)?|add money|withdraw|invest|sell|book now|confirm booking|confirm order|buy|1-?tap buy|start (your )?(free )?trial|(buy|rent|get|order|book|pay|subscribe|donate|tip|gift|join)\b.*(₹|\brs\.?|\$|€|£) ?\d.*)$""")
    private val final = Regex("""(?i)^(send|send \d+ .{1,24}|send to .{1,40}|send (?:photo|video|media|sticker|location|your current location|file|document|contact|voice message|payment)s?|share live location|post|publish|tweet|share now|submit|delete|delete forever|remove|discard|erase.*|reset.*|factory.*|uninstall|sign out|log ?out|unfollow|block|report|accept|agree|i agree|allow|allow all.*|install|deactivate|unsubscribe|call|confirm|clear all|empty (trash|bin)|send message|send now|reply)$""")

    fun app(id: String): String? = if (id in apps || appWords.containsMatchIn(id.lowercase())) "Tara stays out of banking, payment and password apps." else null

    fun words(texts: Sequence<String>): String? =
        if (texts.any { it.length < 200 && privateWords.containsMatchIn(it) }) "This screen asks for something private, so Tara stopped." else null

    private val yields = Regex("""(?i)^(?:allow(?: (?:access|once|all|location|notifications?|contacts|permission|tracking|cookies|while using|only).*)?|always allow|grant(?: .*)?|give (?:access|permission).*|enable (?:location|gps|notifications?).*|turn on (?:location|gps|notifications?).*|(?:use|detect|share) (?:my )?(?:current |precise |exact |live )?location.*|while using the app|only this time|sync contacts|(?:i )?agree(?: .*)?|(?:i )?accept(?: .*)?|yes, i agree.*)$""")
    /** Pressing this gives something away that isn't Tara's to give: a permission, where someone is, their agreement. */
    fun yields(label: String) = label.length < 60 && yields.matches(label.trim())
    private val goesOn = Regex("(?i)^(?:continue|ok|okay|yes|sure|enable|turn on|next|got it|proceed|let's go)$")
    private val asks = Regex("(?i)\\b(?:allow|let|give|enable|turn on|permission|access)\\b.{0,60}\\b(?:notifications?|location|contacts|camera|microphone|photos|tracking|phone calls|sms|storage)\\b")
    /** "Continue" is harmless, unless the little window it stands in asks for a permission. */
    fun yields(label: String, s: Scene): Boolean = yields(label) || goesOn.matches(label.trim()) && s.nodes.filter { s.visible(it) && it.text.isNotBlank() }.let { t -> t.size <= 14 && asks.containsMatchIn(t.joinToString(" ") { it.text }) }

    private val personal = Regex("""(?i)\b(?:pin ?codes?|postal|zip ?code|address|house|flat|door|street|landmark|phone|mobile|contact number|e-?mail|birth|dob|aadhaar|passport|pan (?:card|number)|first name|last name|full name|your name|surname|age|gender|college|company|salary|income)\b""")
    /** A box for something about the owner. */
    fun personal(label: String) = personal.containsMatchIn(label.take(120).replace('_', ' '))
    /** Whether everything in [text] was said by someone or can be read somewhere, and nothing was made up. */
    fun told(text: String, known: List<String>): Boolean {
        val have = known.joinToString(" ") { Names.plain(it) }.let { " $it " }; val run = have.replace(" ", "")
        return Names.plain(text).split(' ').filter { it.length > 1 }.all { w -> " $w " in have || w.length > 3 && w in run }
    }

    private val refusal = Regex("(?i)\\b(?:not|isn['’]t|aren['’]t|wasn['’]t|can['’]?t|cannot|couldn['’]t|doesn['’]t|didn['’]t|don['’]t|won['’]t|unable|unavailable|failed|failure|error|invalid|denied|no (?:internet|connection|network|results?|such)|offline|try again|went wrong|required|must|first)\\b")
    /** Whether an app says no in [words], rather than that something is done. */
    fun refuses(words: String) = refusal.containsMatchIn(words)

    /** Pressing this spends money. Only the person does that. */
    fun spends(label: String, app: String = "") = money.matches(label.trim()) && !(app == "com.google.android.youtube" && label.trim().equals("subscribe", true))

    /**
     * A model sometimes picks a command that has nothing to do with what was said. Most of them do no harm, but one that
     * leaves someone cut off, silent or without something needs their yes, unless their own words are plainly about it.
     */
    fun surprising(a: Act, said: String): Boolean {
        fun about(words: String) = Regex("(?i)(?<![a-z])($words)").containsMatchIn(said)
        val net = "wi-? ?fi|internet|network|net\\b|data|connect|disconnect|offline|online|signal|unreachable"; val hush = "quiet|silen|mute|unmute|sound|nois|loud|disturb|dnd|sleep|meeting|class|movie|film|theat|exam|test|lecture|ring|notif|call|peace|focus|concentrat|nap|bed|night|volume|hush|shh|pray|temple|mosque|church|library|doctor|interview|study|work|rest\\b|chup|shant"
        return when (a) {
            is Act.Toggle -> when {
                a.what == Radio.AIRPLANE && a.to != Switch.OFF -> !about("air|aero|plane|flight|fly|takeoff|take off|$net")
                a.to == Switch.ON -> false
                a.what == Radio.WIFI || a.what == Radio.MOBILE_DATA -> !about("$net|batter|sim|4g|5g|lte")
                a.what == Radio.BLUETOOTH -> !about("bluetooth|bt\\b|headphone|earphone|earbud|buds|speaker|watch|car\\b|batter|disconnect|pair")
                a.what == Radio.LOCATION -> !about("location|gps|track|where|batter|privacy|map")
                else -> false
            }
            is Act.Quiet -> a.to != Switch.OFF && !about(hush)
            is Act.Plans -> a.op != PlanOp.SHOW && !about("routine|rule|remind|delete|remove|cancel|stop|quit|off\\b|on\\b|again|don'?t|do not|no more|no longer|any ?more|enough")
            is Act.Ringer -> a.mode == RingMode.SILENT && !about(hush)
            is Act.Press -> (a.key == Key.LOCK || a.key == Key.POWER) && !about("lock|screen|power|restart|reboot|shut|switch off|turn off|sleep|off\\b|bandh|band")
            is Act.Forget -> !about("forget|delet|remov|clear|eras|cross|done|bought|got|tick|check|finish|complet|scrap|drop|hata|mita")
            is Act.Alarms -> a.op == ClockOp.STOP && !about("alarm|wake|clear|cancel|delet|remov")
            is Act.TimerControl -> a.op == ClockOp.STOP && !about("timer|cancel|stop|end|clear|countdown|clock|alarm|ring|off")
            is Act.Briefly -> surprising(a.act, said)
            is Act.Later -> a.acts.any { surprising(it, said) }
            is Act.Automate -> a.acts.any { surprising(it, said) }
            is Act.Either -> (a.then + a.other).any { surprising(it, said) }
            else -> false
        }
    }

    private val drastic = Regex("(?i)\\b(delet|remov|eras|clear|wip|leav|exit|quit|unsubscrib|cancel|block|unfollow|unfriend|uninstall|reset|sign out|log ?out|deactivat|discard|empty|trash|archiv|report|resign|return|refund|unregister|disconnect)\\w*")
    /** Whether a plan does away with something although nobody said so. "Clean this up" is no order to delete files. */
    fun further(plan: String, said: String): Boolean {
        val own = said.lowercase()
        return drastic.findAll(plan).any { m -> val w = m.groupValues[1].lowercase().replace(" ", ""); w !in own.replace(" ", "") && !(w in setOf("delet", "remov", "eras", "clear", "wip", "discard", "trash", "empty") && Regex("delet|remov|eras|clear|wip|get rid|throw|trash|discard|empty|hata|mita|saaf").containsMatchIn(own)) && !(w in setOf("leav", "exit", "quit") && Regex("leav|exit|quit|get out|nikal").containsMatchIn(own)) }
    }

    /** Pressing this can't be taken back, so Tara asks first. */
    fun isFinal(label: String) = final.matches(label.trim())
}
