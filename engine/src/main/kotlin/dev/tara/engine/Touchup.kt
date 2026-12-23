package dev.tara.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Where on a picture something goes. The first ones are on a face, and move with it. */
@Serializable enum class Place { HEAD, ABOVE, EYES, NOSE, LIP, CHIN, NECK, EAR, CHEEK, CHEEKS, SHOULDER, SHOULDERS, FACE, AROUND, SPEECH, SKY, SIDES, SNOW, TOP, BOTTOM, LEFT, RIGHT, MIDDLE, CORNER, LOW_CORNER }

@Serializable enum class Tone { GREY, SEPIA, WARM, COOL, BRIGHT, DARK, FADED, VIVID, DULL, STRONG, SOFT, SHARP, NEGATIVE, BLUR, GLOW, EDGES, OLD, SMOOTH }

/** One thing done to a picture. The picture itself is never touched, so everything can be moved, changed and taken off again. */
@Serializable
sealed interface Dab {
    /** Something stuck on: a sticker of her own, an emoji, or a drawing somebody made for it. */
    @Serializable @SerialName("stick") data class Stick(val what: String, val at: Place, val wide: Float, val many: Int = 1, val x: Float = 0f, val y: Float = 0f, val grow: Float = 1f, val ink: Int? = null, /** Only the lines, as if drawn on with a white pen. */ val pen: Boolean = false, val art: String? = null) : Dab
    @Serializable @SerialName("words") data class Words(val text: String, val at: Place, val ink: Int? = null, val grow: Float = 1f, val x: Float = 0f, val y: Float = 0f) : Dab
    @Serializable @SerialName("tone") data class Tint(val tone: Tone, val much: Float = 1f) : Dab
    @Serializable @SerialName("frame") data class Frame(val ink: Int, val wide: Float = 1f) : Dab
    @Serializable @SerialName("turn") data class Turn(val by: Int) : Dab
    @Serializable @SerialName("flip") data class Flip(val down: Boolean = false) : Dab
    /** What is left of the picture, as shares of its sides. */
    @Serializable @SerialName("crop") data class Crop(val left: Float, val top: Float, val right: Float, val bottom: Float, val square: Boolean = false) : Dab
}

/** A face on a picture: the point between the eyes, how far apart they are, and how much the head leans, in degrees. */
class Face(val x: Float, val y: Float, val eyes: Float, val lean: Float = 0f)
/** Where one sticker is painted: its middle, its width, and how it is turned. */
class Spot(val x: Float, val y: Float, val wide: Float, val turn: Float = 0f)

/** Understands what someone wants done to a picture, and works out where it goes. Knows nothing about Android. */
object Touchup {
    /** [dabs] is all that is on the picture now, [said] what was done, to tell. */
    class Result(val dabs: List<Dab>, val said: String)
    class Sticker(val name: String, val at: Place, val wide: Float, val art: String)

    private val rows = (Touchup::class.java.getResource("/stickers.txt")?.readText().orEmpty()).lines().filter { '|' in it && !it.startsWith("#") }.map { it.split('|') }
    val stickers: Map<String, Sticker> = rows.associate { r -> r[0] to Sticker(r[0], Place.valueOf(r[2]), r[3].toFloat(), "<svg viewBox=\"0 0 200 200\">${r[4]}</svg>") }
    private val names: Map<String, String> = rows.flatMap { r -> (r[1].split('/') + r[0]).filter { it.isNotBlank() }.map { it to r[0] } }.toMap()
    private val longest = names.keys.maxOf { it.count { c -> c == ' ' } + 1 }

    private val colours = mapOf("red" to 0xFFE8344A, "lal" to 0xFFE8344A, "blue" to 0xFF2E7BFF, "neela" to 0xFF2E7BFF, "green" to 0xFF2FA35A, "hara" to 0xFF2FA35A, "yellow" to 0xFFFFD23F, "peela" to 0xFFFFD23F, "gold" to 0xFFE8A91C, "golden" to 0xFFE8A91C, "pink" to 0xFFFF6FA5, "gulabi" to 0xFFFF6FA5,
        "purple" to 0xFF7B4DFF, "violet" to 0xFF7B4DFF, "orange" to 0xFFFF8A1F, "black" to 0xFF17181F, "kaala" to 0xFF17181F, "white" to 0xFFFFFFFF, "safed" to 0xFFFFFFFF, "brown" to 0xFF7A4B24, "grey" to 0xFF8A8D9B, "gray" to 0xFF8A8D9B, "silver" to 0xFFC3C8D6, "teal" to 0xFF12A5A0).mapValues { it.value.toInt() }
    private fun colour(w: List<String>) = w.firstNotNullOfOrNull { colours[it] }

    private val tones: List<Pair<Regex, List<Dab.Tint>>> = listOf(
        "black (?:and )?white|b w|bw|greyscale|grayscale|monochrome|\\bgr[ea]y\\b|colou?rless" to listOf(Dab.Tint(Tone.GREY)),
        "sepia|vintage|retro|old school|old look|old photo|antique|nostalgic|classic look" to listOf(Dab.Tint(Tone.OLD)),
        "warm\\w*|golden hour|cosy|cozy" to listOf(Dab.Tint(Tone.WARM)), "cooler|cool tone|cold\\w*|cool filter|bluish" to listOf(Dab.Tint(Tone.COOL)),
        "bright\\w*|lighte\\w*|too dark|raise the exposure|ujala|roshni" to listOf(Dab.Tint(Tone.BRIGHT)), "dark\\w*|too bright|dim\\w*" to listOf(Dab.Tint(Tone.DARK)),
        "faded|dreamy|matte|pastel" to listOf(Dab.Tint(Tone.FADED)), "vivid|colou?rful|vibrant|saturat\\w*|pop\\b|punchy|rangeen" to listOf(Dab.Tint(Tone.VIVID)), "dull\\b|less colou?rful|desaturat\\w*" to listOf(Dab.Tint(Tone.DULL)),
        "contrast" to listOf(Dab.Tint(Tone.STRONG)), "cinematic|movie look|film look|dramatic" to listOf(Dab.Tint(Tone.STRONG, .7f), Dab.Tint(Tone.COOL, .5f), Dab.Tint(Tone.EDGES)),
        "sharp\\w*|clearer|crisp\\w*" to listOf(Dab.Tint(Tone.SHARP)), "negative|invert\\w*" to listOf(Dab.Tint(Tone.NEGATIVE)), "blur\\w*|bokeh|portrait mode" to listOf(Dab.Tint(Tone.BLUR)),
        "glow\\w*" to listOf(Dab.Tint(Tone.GLOW)), "vignette|dark edges" to listOf(Dab.Tint(Tone.EDGES)), "smooth\\w*|clear skin|beautify|beauty|retouch|touch up|soften|softer|skin" to listOf(Dab.Tint(Tone.SMOOTH), Dab.Tint(Tone.BRIGHT, .3f)),
        "filter|effect|enhance|improve|better|prettier|nicer|fix it|instagram look|insta look|achha|acha|sundar" to listOf(Dab.Tint(Tone.VIVID, .5f), Dab.Tint(Tone.WARM, .4f), Dab.Tint(Tone.STRONG, .3f)),
    ).map { Regex("\\b(?:${it.first})") to it.second }

    private val REMOVE = Regex("\\b(?:remove|delete|erase|take (?:it |that |the \\w+(?: \\w+)? )?off|take away|get rid of|drop|undo|without|hata|hatao|nikalo|nikal|no more|put (?:it |that |the \\w+ )?(?:away|back)|dont (?:like|want)|theeseyi|clear)\\b")
    private val ALL = Regex("\\b(?:everything|all (?:of )?(?:it|them|that|the \\w+)|all|original|normal|sab|start over|from scratch)\\b")
    private val BIGGER = Regex("\\b(?:bigger|larger|wider|big|large|huge|bada|badi|pedda|more visible|increase the size)\\b"); private val SMALLER = Regex("\\b(?:smaller|tiny|small|shrink|chhota|chhoti|chinna|narrower|reduce the size|less big)\\b")
    private val MOVE = Regex("\\b(?:move|shift|push|drag|bring|slide|pull|place it|put it|higher|lower|upar|neeche|up|down)\\b")
    private val WRITE = Regex("(?i)^(?:.*?\\b)??(?:write|type|add the (?:text|words?|line|caption)|put the (?:text|words?|line|caption)|add (?:a )?text(?: saying| that says)?|with the (?:text|words)|text|likho|likh do)\\s+(.+?)(?:\\s+(?:on|in|at|over|across|under|below|above|onto) (?:it|the|this|my|top|there|a|big|red|white|black|blue|yellow)\\b.*)?$")
    private val LIKHO = Regex("(?i)^(?:(?:uspe|us pe|ispe|is pe|photo pe|usme|isme|picture pe|upar|neeche|us par|is par)\\s+)?(.+?)\\s+(?:likho|likh do|likh de|likhna|likh ke|likh kar|likh)\\b.*$")
    private val SOMETHING = Regex("\\b(?:drawings?|doodles?|art|designs?|decorat\\w*|stickers?|emojis?|scribbles?|sketch|something|anything|stuff|draw on|kuch)\\b")
    private val IN = "(?:at|in|on|to|into) (?:the )?"

    /** Reads [how] with [now] already on the picture. Null when it needs someone who can think, or draw. [text] is what the model found to be words to write. */
    fun read(how: String, now: List<Dab> = emptyList(), text: String? = null): Result? {
        val p = Names.plain(how); if (p.isEmpty()) return null
        var dabs = now; val told = ArrayList<String>()
        // "Remove the hat and give me sunglasses" is two things, "a hat and sunglasses" as well.
        for (part in pieces(how, text)) { val r = one(part, dabs, text) ?: return if (told.isEmpty()) null else Result(dabs, told.joinToString(", ")); dabs = r.dabs; told += r.said }
        return if (told.isEmpty()) null else Result(dabs, told.joinToString(", "))
    }

    private fun pieces(how: String, text: String?): List<String> {
        if (text != null && how.contains(text)) { val i = how.indexOf(text); val head = how.take(i); val cut = Regex("(?i)(?:,|\\band\\b|\\baur\\b|\\bthen\\b)(?!.*(?:,|\\band\\b|\\baur\\b|\\bthen\\b))").find(head); val tail = how.drop(i + text.length)
            val rest = Regex("(?i)^(.*?)(?:,|\\band\\b|\\baur\\b|\\bthen\\b)(.*)$").find(tail)
            return listOfNotNull(cut?.let { head.take(it.range.first) }, (cut?.let { head.drop(it.range.last + 1) } ?: head) + text + (rest?.groupValues?.get(1) ?: tail), rest?.groupValues?.get(2)).flatMap { if (text in it) listOf(it) else pieces(it, null) }.filter { it.isNotBlank() } }
        if (WRITE.matches(how.trim()) || LIKHO.matches(how.trim())) return listOf(how)
        return Regex("(?i)\\s*(?:,|\\band then\\b|\\band also\\b|\\band\\b|\\baur\\b|\\bthen\\b|\\bphir\\b|&)\\s*").split(how.replace(Regex("(?i)black (?:and|&) white"), "black white")).filter { it.isNotBlank() }
    }

    private fun one(how: String, now: List<Dab>, text: String?): Result? {
        val none = Regex("^(?:(?:please|and|also|now|then|tara|ok|okay|so) )*no (?!a |an |the |not |make |put |add |it |more |i )").containsMatchIn(Names.plain(how)); val p = Names.plain(how).replace(Regex("^(?:(?:please|and|also|can you|could you|now|then|just|tara|hey|ok|okay|so|actually|no) )+"), ""); val w = p.split(' ')
        val named = things(w); val last = now.indexOfLast { it is Dab.Stick || it is Dab.Words }
        fun of(name: String?): Int = if (name == null) last else now.indexOfLast { it is Dab.Stick && it.what == name || name == "text" && it is Dab.Words }
        val noun = named.firstOrNull()?.name ?: if (Regex("\\b(?:text|words|writing|caption|line|date|name)\\b").containsMatchIn(p)) "text" else null

        // Taking off. "No crown" and "undo that" too.
        if (REMOVE.containsMatchIn(p) || none && noun != null) {
            if (ALL.containsMatchIn(p) && now.isNotEmpty()) return Result(emptyList(), "The picture is as it was")
            val tone = tones.firstOrNull { it.first.containsMatchIn(p) && !Regex("filter|effect").containsMatchIn(p) }?.second?.first()?.tone
            val i = when { noun != null -> of(noun); tone != null -> now.indexOfLast { it is Dab.Tint && it.tone == tone }; Regex("\\b(?:filter|effect|colou?rs?)\\b").containsMatchIn(p) -> now.indexOfLast { it is Dab.Tint }; Regex("\\b(?:frame|border)\\b").containsMatchIn(p) -> now.indexOfLast { it is Dab.Frame }; else -> now.size - 1 }
            if (i < 0) return if (noun == null || Regex("\\b(?:background|people|person|guy|man|woman|object|pimple|spot)\\b").containsMatchIn(p)) null else Result(now, "There was no ${noun} on it")
            // What a drawing by her brought along goes in one go.
            val gone = now[i]; val left = if (gone is Dab.Stick && gone.pen) now.filterNot { it is Dab.Stick && it.pen } else now.filterIndexed { k, _ -> k != i }
            return Result(left, "Took off ${name(gone)}")
        }
        // Changing what is there.
        val at = of(noun); val old = now.getOrNull(at); val own = Regex("\\b(?:it|that|this|the|isko|ise|usko)\\b").containsMatchIn(p) || w.size <= 3
        if (old != null && own && !Regex("^(?:add|draw|give|put a|put some|put an|stick|make me)\\b").containsMatchIn(p) || old != null && Regex("^(?:move|shift|push|drag|bring|slide)\\b").containsMatchIn(p)) {
            fun with(d: Dab, said: String) = Result(now.mapIndexed { i, x -> if (i == at) d else x }, said)
            val little = if (Regex("\\b(?:bit|little|slightly|thoda|konchem|tad)\\b").containsMatchIn(p)) .55f else if (Regex("\\b(?:much|lot|way|very|far)\\b").containsMatchIn(p)) 1.8f else 1f
            val picture = Regex("\\b(?:photo|picture|pic|image|selfie)\\b").containsMatchIn(p)
            if (!picture && (BIGGER.containsMatchIn(p) || SMALLER.containsMatchIn(p))) { val g = if (BIGGER.containsMatchIn(p)) 1 + .4f * little else 1 / (1 + .4f * little); return with(when (old) { is Dab.Stick -> old.copy(grow = (old.grow * g).coerceIn(.2f, 5f)); is Dab.Words -> old.copy(grow = (old.grow * g).coerceIn(.3f, 4f)); else -> old }, "Made ${name(old)} ${if (g > 1) "bigger" else "smaller"}") }
            if (MOVE.containsMatchIn(p)) {
                val dx = (if (Regex("\\b(?:left|baaye|edama)\\b").containsMatchIn(p)) -1f else if (Regex("\\b(?:right|daaye|kudi)\\b").containsMatchIn(p)) 1f else 0f) * .5f * little; val dy = (if (Regex("\\b(?:up|higher|upar|top|paiki)\\b").containsMatchIn(p)) -1f else if (Regex("\\b(?:down|lower|neeche|bottom|kindaki)\\b").containsMatchIn(p)) 1f else 0f) * .45f * little
                if (dx != 0f || dy != 0f) return with(when (old) { is Dab.Stick -> old.copy(x = old.x + dx, y = old.y + dy); is Dab.Words -> old.copy(x = old.x + dx, y = old.y + dy); else -> old }, "Moved ${name(old)}")
            }
            val c = colour(w); if (c != null && !picture && Regex("^(?:make|change|turn|colou?r|paint|isko|ise)\\b|\\b(?:banao|karo|kar do)$").containsMatchIn(p) && !Regex("\\bblack (?:and )?white\\b").containsMatchIn(p)) return with(when (old) { is Dab.Stick -> old.copy(ink = c); is Dab.Words -> old.copy(ink = c); else -> old }, "Changed the colour of ${name(old)}")
        }
        // "A hat instead of the crown", "replace the crown with a hat".
        Regex("^(.*?) (?:instead of|in place of|rather than) (?:the |that |a )?(.*)$").find(p)?.let { m -> val gone = things(m.groupValues[2].split(' ')).firstOrNull(); val k = of(gone?.name); val new = things(m.groupValues[1].split(' ')); if (new.isNotEmpty()) return Result((if (k >= 0) now.filterIndexed { i, _ -> i != k } else now) + new.map { it.dab(p, w) }, "Swapped it for ${new[0].say}") }
        Regex("^(?:replace|swap|change) (?:the |that )?(.*?) (?:with|for|to|into) (.*)$").find(p)?.let { m -> val new = things(m.groupValues[2].split(' ')); val k = of(things(m.groupValues[1].split(' ')).firstOrNull()?.name); if (new.isNotEmpty() && k >= 0) return Result(now.filterIndexed { i, _ -> i != k } + new.map { it.dab(p, w) }, "Swapped it for ${new[0].say}") }

        // Words to write on it.
        val date = Regex("\\b(?:date|time|today s date|todays date)\\b").containsMatchIn(p) && Regex("\\b(?:add|put|write|show|with)\\b").containsMatchIn(p)
        val line = if (date) java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.ENGLISH)) else (text?.takeIf { it.isNotBlank() && how.contains(it) } ?: (WRITE.find(how.trim()) ?: LIKHO.find(how.trim()))?.groupValues?.get(1))?.trim()?.trim('"', '“', '”', '\'', ',')
        if (!line.isNullOrBlank() && (date || text != null || WRITE.containsMatchIn(how.trim()) || LIKHO.containsMatchIn(how.trim())) && !(text == null && things(Names.plain(line).split(' ')).isNotEmpty() && !Regex("(?i)\\b(?:write|type|likh)").containsMatchIn(how))) {
            val where = Names.plain(how.replace(line, " ")); val corner = Regex("\\bcorner\\b").containsMatchIn(where) || date
            return Result(now + Dab.Words(line.replaceFirstChar(Char::uppercase), if (corner) Place.LOW_CORNER else if (Regex("\\b(?:top|above|upar)\\b").containsMatchIn(where)) Place.TOP else if (Regex("\\b(?:middle|centre|center|across|beech)\\b").containsMatchIn(where)) Place.MIDDLE else Place.BOTTOM, colour(where.split(' ')), if (Regex("\\bbig\\b|\\blarge\\b").containsMatchIn(where)) 1.4f else if (Regex("\\bsmall\\b|\\btiny\\b").containsMatchIn(where)) .7f else 1f), "Wrote “${Names.short(line, 28)}”")
        }
        // The picture as a whole.
        if (Regex("\\b(?:border|frame|polaroid)\\b").containsMatchIn(p)) return Result(now.filterNot { it is Dab.Frame } + Dab.Frame(colour(w) ?: 0xFFFFFFFF.toInt(), if (Regex("\\bthick|\\bbig|polaroid").containsMatchIn(p)) 1.8f else if (Regex("\\bthin|\\bsmall").containsMatchIn(p)) .5f else 1f), "Put a frame around it")
        if (Regex("\\b(?:rotat\\w*|turn it (?:to the )?(?:left|right|around)|upside down|sideways|ghumao|ghuma do|tippu)\\b").containsMatchIn(p)) { val by = if (Regex("\\b(?:180|upside down|around|twice)\\b").containsMatchIn(p)) 180 else if (Regex("\\b(?:left|anti ?clockwise|counter ?clockwise)\\b").containsMatchIn(p)) 270 else 90; return Result(now + Dab.Turn(by), "Turned it") }
        if (Regex("\\b(?:flip|mirror)\\w*\\b").containsMatchIn(p)) return Result(now + Dab.Flip(Regex("\\bvertical|upside|down\\b").containsMatchIn(p)), "Mirrored it")
        if (Regex("\\b(?:crop|trim)\\w*\\b|\\bcut (?:it|out|off|the)\\b|\\bsquare\\b").containsMatchIn(p)) {
            val c = when { Regex("\\bbottom\\b|\\bneeche\\b").containsMatchIn(p) -> Dab.Crop(0f, 0f, 1f, .8f); Regex("\\btop\\b|\\bupar\\b").containsMatchIn(p) -> Dab.Crop(0f, .2f, 1f, 1f); Regex("\\bleft\\b").containsMatchIn(p) -> Dab.Crop(.2f, 0f, 1f, 1f); Regex("\\bright\\b").containsMatchIn(p) -> Dab.Crop(0f, 0f, .8f, 1f); Regex("\\bsquare\\b").containsMatchIn(p) -> Dab.Crop(0f, 0f, 1f, 1f, true); else -> Dab.Crop(.08f, .08f, .92f, .92f) }
            return Result(now + c, if (c.square) "Made it square" else "Cropped it")
        }
        // Things to stick on.
        if (named.isNotEmpty() && !(named.all { it.emoji } && tones.any { it.first.containsMatchIn(p) } && !Regex("\\b(?:add|put|draw|give|paint|stick|laga|bana)\\b").containsMatchIn(p))) return Result(now + named.map { it.dab(p, w) }, "Added ${named.joinToString(" and ") { it.say }}")
        val tone = tones.filter { it.first.containsMatchIn(p) }.let { l -> if (l.size > 1) l.filterNot { "filter" in it.first.pattern } else l }
        if (tone.isNotEmpty()) {
            val much = if (Regex("\\b(?:bit|little|slightly|thoda|konchem|tad|touch)\\b").containsMatchIn(p)) .55f else if (Regex("\\b(?:much|lot|very|really|full|bahut|more and more)\\b").containsMatchIn(p)) 1.6f else 1f
            val new = tone[0].second.map { it.copy(much = it.much * much) }.let { l -> if (Regex("\\b(?:reduce|decrease|lower|less|turn down|kam)\\b").containsMatchIn(p)) l.map { t -> OPPOSITE[t.tone]?.let { o -> t.copy(tone = o) } ?: t } else l }
            val whole = new.first().tone.let { it == Tone.GREY || it == Tone.OLD }
            return Result(now.filterNot { d -> d is Dab.Tint && (whole && (d.tone == Tone.GREY || d.tone == Tone.OLD) || d.tone == OPPOSITE[new[0].tone]) } + new, TOLD[new[0].tone] ?: "Changed the look")
        }
        if (SOMETHING.containsMatchIn(p)) return Result(now.filterNot { it is Dab.Stick && it.pen } + doodles((how.hashCode() * 31 + now.size).let { it xor (it ushr 9) }), "Drew on it")
        return null
    }

    private fun name(d: Dab) = when (d) { is Dab.Stick -> if (d.pen) "the drawing" else "the ${d.what}"; is Dab.Words -> "the text"; is Dab.Tint -> "the filter"; is Dab.Frame -> "the frame"; else -> "the last change" }

    /** A thing that was named, and how it is told afterwards. */
    private class Thing(val name: String, val many: Int, val emoji: Boolean, val said: String, val ink: Int?) {
        val say get() = if (many > 1) (if (said.endsWith("s")) said else said + "s") else if (said.endsWith("s") || Regex("^(?:rain|snow|fire|glitter|confetti|music|water)").containsMatchIn(said)) said else (if (said[0] in "aeiou") "an " else "a ") + said
        fun dab(p: String, w: List<String>): Dab.Stick {
            val s = stickers[name]; val at = place(p, w, s); val big = if (Regex("\\b(?:big|huge|large|bada|badi|giant)\\b").containsMatchIn(p)) 1.45f else if (Regex("\\b(?:small|tiny|little|chhota|chhoti|mini)\\b").containsMatchIn(p)) .65f else 1f
            return Dab.Stick(name, at, s?.wide ?: if (at == Place.HEAD) 2f else 1.5f, many, grow = big, ink = ink)
        }
        private fun place(p: String, w: List<String>, s: Sticker?): Place {
            val own = s?.at ?: Place.CORNER; val worn = own in setOf(Place.HEAD, Place.EYES, Place.NOSE, Place.LIP, Place.CHIN, Place.NECK, Place.CHEEKS)
            return when {
                worn && !Regex("\\b(?:corner|shoulder|${IN}(?:top|bottom|left|right|side))\\b").containsMatchIn(p) -> own
                Regex("\\bshoulders?\\b").containsMatchIn(p) -> Place.SHOULDER
                Regex("\\b(?:around|surrounding|aas paas|charo)\\b").containsMatchIn(p) && many > 1 -> Place.FACE
                Regex("\\b(?:above|over (?:me|us|my head|our heads)|on top of (?:my|our|his|her) head)\\b").containsMatchIn(p) -> if (own == Place.SKY) own else Place.ABOVE
                Regex("\\bcheeks?\\b").containsMatchIn(p) -> Place.CHEEK
                Regex("\\b(?:head|sar|sir|tala|hair|baal|forehead)\\b").containsMatchIn(p) && own !in setOf(Place.EAR, Place.SKY) -> Place.HEAD
                Regex("\\b(?:nose|naak|mukku)\\b").containsMatchIn(p) -> Place.NOSE
                Regex("\\b(?:eyes?|aankh)\\b").containsMatchIn(p) -> Place.EYES
                Regex("\\b(?:ear|kaan)\\b").containsMatchIn(p) -> Place.EAR
                Regex("${IN}bottom (?:left|right|corner)|bottom corner|lower corner").containsMatchIn(p) -> Place.LOW_CORNER
                Regex("\\bcorner\\b").containsMatchIn(p) -> Place.CORNER
                Regex("\\b(?:beside|next to|side|left|right|paas|behind|with me)\\b").containsMatchIn(p) -> if ("left" in w) Place.LEFT else Place.RIGHT
                Regex("${IN}top\\b").containsMatchIn(p) -> Place.TOP; Regex("${IN}bottom\\b").containsMatchIn(p) -> Place.BOTTOM
                Regex("${IN}(?:middle|centre|center)\\b").containsMatchIn(p) -> Place.MIDDLE
                Regex("\\b(?:face|me|us)\\b").containsMatchIn(p) && s == null && many == 1 -> Place.RIGHT
                else -> own
            }
        }
    }

    private val MANY = mapOf("two" to 2, "do" to 2, "2" to 2, "three" to 3, "teen" to 3, "3" to 3, "four" to 4, "4" to 4, "five" to 5, "5" to 5, "six" to 6, "some" to 6, "few" to 4, "many" to 10, "lots" to 12, "more" to 5, "couple" to 2, "bunch" to 8)
    private val WHOLE = setOf("sunglasses", "glasses", "heart glasses", "cat ears", "dog ears", "bunny ears", "horns", "wings", "blush", "snowflake", "goggles")

    private fun things(w: List<String>): List<Thing> {
        val out = ArrayList<Thing>(); var i = 0
        while (i < w.size) {
            var n = minOf(longest, w.size - i); var hit: String? = null; var plural = false
            while (n > 0) { val q = w.subList(i, i + n).joinToString(" "); hit = names[q] ?: names[q.removeSuffix("s")]?.also { plural = q.endsWith("s") } ?: names[q.removeSuffix("es")]?.also { plural = true }; if (hit != null) break; n-- }
            // "Love" and "ring" are ordinary words as well. Only where something is being drawn do they mean a thing.
            if (hit != null && n == 1 && w[i] in setOf("love", "ring", "tie", "shine", "do", "tara", "santa", "crying", "circle") && w.none { it in DRAWS }) hit = null
            var emoji = false; var name = hit; var said = hit
            if (name == null) { n = minOf(3, w.size - i); while (n > 0) { val q = w.subList(i, i + n).joinToString(" "); val s = Emoji.sign(q); if (s != null) { name = s.first; plural = s.second; said = q.removeSuffix("s"); emoji = true; break }; n-- } }
            if (name == null) { i++; continue }
            if (emoji && (w.none { it in DRAWS } && w.size > 2 || n == 1 && w[i] in BLAND && w.none { it.startsWith("emoji") || it.startsWith("sticker") || it == "sign" })) { i += n; continue }
            val before = w.subList(maxOf(0, i - 3), i); val count = before.lastOrNull { it in MANY }?.let(MANY::getValue)
            val many = if (name in WHOLE) 1 else (count ?: if (plural) (if (name == "tear") 2 else 6) else 1).let { if (name == "balloon" && plural && count == null) 4 else it }
            out += Thing(name, many, emoji, said!!, before.lastOrNull { it in colours }?.let(colours::getValue)); i += n
        }
        return out.distinctBy { it.name }
    }
    /** Names of emojis that are ordinary words first. "Make me look like a king" has no thumb in it. */
    private val BLAND = "like love ok okay hot cold party crying cry sleep sleeping thanks please wow new strong dead sick angry laugh laughing perfect hello hi bye idea music song hug kiss sad happy smile smiling shy crazy mad cool lit fire book phone mobile home house car bike train plane light time first one good yes no face eyes looking wrong right cross question warning number street sign up down left movie game deal win wave peace clock alarm".split(' ').toSet()
    private val DRAWS = "add put draw paint stick place give paste doodle sketch make want wear laga lagao bana banao dalo daal veyyi pettu geeyi with emoji sticker another".split(' ').toSet()

    /** Something nice when nobody said what: a few lines with a white pen, never quite the same twice. */
    private fun doodles(seed: Int): List<Dab.Stick> {
        fun pen(what: String, at: Place, wide: Float, many: Int = 1, ink: Int? = null) = Dab.Stick(what, at, wide, many, pen = true, ink = ink)
        val gold = 0xFFFFD84A.toInt(); val pink = 0xFFFF8FBB.toInt()
        return when (Math.floorMod(seed, 4)) {
            0 -> listOf(pen("crown", Place.HEAD, 2.5f, ink = gold), pen("heart", Place.FACE, .75f, 5, pink), pen("sparkle", Place.CORNER, .9f, 3))
            1 -> listOf(pen("cat ears", Place.HEAD, 2.8f), pen("whiskers", Place.NOSE, 3f), pen("heart", Place.CHEEK, .5f, 1, pink), pen("star", Place.FACE, .6f, 5, gold))
            2 -> listOf(pen("halo", Place.ABOVE, 2.3f, ink = gold), pen("wings", Place.SHOULDERS, 7f), pen("sparkle", Place.FACE, .6f, 6))
            else -> listOf(pen("flower crown", Place.HEAD, 3f), pen("butterfly", Place.RIGHT, 1.3f, ink = gold), pen("heart", Place.FACE, .7f, 5, pink), pen("sparkle", Place.CORNER, .8f, 2))
        }
    }
    /** Only ever drawn with the pen, so it isn't among the stickers. */
    val WHISKERS = "<svg viewBox=\"0 0 200 200\"><path d=\"M4 78L62 92M0 104L60 104M6 130L62 116M196 78L138 92M200 104L140 104M194 130L138 116\" fill=\"none\" stroke=\"#fff\" stroke-width=\"5\"/><path d=\"M88 92Q100 86 112 92Q108 106 100 108Q92 106 88 92Z\" fill=\"none\" stroke=\"#fff\" stroke-width=\"5\"/></svg>"

    private val OPPOSITE = mapOf(Tone.BRIGHT to Tone.DARK, Tone.DARK to Tone.BRIGHT, Tone.WARM to Tone.COOL, Tone.COOL to Tone.WARM, Tone.VIVID to Tone.DULL, Tone.DULL to Tone.VIVID, Tone.STRONG to Tone.FADED, Tone.FADED to Tone.STRONG, Tone.SHARP to Tone.SOFT)
    private val TOLD = mapOf(Tone.GREY to "Made it black and white", Tone.OLD to "Gave it a vintage look", Tone.WARM to "Made it warmer", Tone.COOL to "Made it cooler", Tone.BRIGHT to "Made it brighter", Tone.DARK to "Made it darker", Tone.VIVID to "Made the colours stronger", Tone.BLUR to "Blurred the background", Tone.SHARP to "Made it sharper", Tone.SMOOTH to "Touched it up")

    // ---- Where it goes ----

    private val WORN = setOf(Place.HEAD, Place.ABOVE, Place.EYES, Place.NOSE, Place.LIP, Place.CHIN, Place.NECK, Place.CHEEKS, Place.EAR, Place.CHEEK, Place.SHOULDERS)

    /** The places for [d] on a picture of [w] by [h] with these [faces]. What is worn goes on every face, everything else once. */
    fun spots(d: Dab.Stick, faces: List<Face>, w: Float, h: Float): List<Spot> {
        val side = min(w, h); val big = faces.maxByOrNull { it.eyes }
        // Without a face, the middle of the upper half is the best guess for a head.
        val all = if (faces.isEmpty()) listOf(Face(w / 2, h * .36f, side * .13f)) else if (d.at in WORN) faces.filter { it.eyes > (big!!.eyes * .35f) } else listOf(big!!)
        return all.flatMap { f -> on(d, f, w, h) }
    }

    private fun on(d: Dab.Stick, f: Face, w: Float, h: Float): List<Spot> {
        val e = f.eyes; val wide = d.wide * e * d.grow; val r = Math.toRadians(f.lean.toDouble())
        /** A point on the head: [right] and [down] in times the distance between the eyes, leaning with it. */
        fun at(right: Float, down: Float, size: Float = wide, turn: Float = 0f): Spot { val x = right + d.x; val y = down + d.y; return Spot(f.x + e * (x * cos(r) - y * sin(r)).toFloat(), f.y + e * (x * sin(r) + y * cos(r)).toFloat(), size, f.lean + turn) }
        fun fixed(x: Float, y: Float, size: Float = wide, turn: Float = 0f) = Spot(x + d.x * e, y + d.y * e, size, turn)
        val half = wide / e / 2
        return when (d.at) {
            // A hat sits on the hair: its lower edge a little above the forehead, whatever its size.
            Place.HEAD -> listOf(at(0f, -1.12f - half * .8f)); Place.ABOVE -> List(d.many.coerceIn(1, 3)) { i -> at((i - (d.many.coerceIn(1, 3) - 1) / 2f) * half * 2.1f, -2.75f - half * .3f).let { s -> Spot(s.x.coerceIn(0f, w), s.y.coerceAtLeast(-h * .02f), s.wide, s.turn) } }
            Place.EYES -> listOf(at(0f, .04f)); Place.NOSE -> listOf(at(0f, .62f)); Place.LIP -> listOf(at(0f, .9f)); Place.CHIN -> listOf(at(0f, 1.18f)); Place.NECK -> listOf(at(0f, 2.75f))
            Place.EAR -> listOf(at(1.22f, -.85f, turn = 14f)); Place.CHEEK -> (if (d.many > 1 || d.what == "tear") listOf(at(-.62f, .72f), at(.62f, .72f)) else listOf(at(.95f, .85f, turn = 12f))); Place.CHEEKS -> listOf(at(-.95f, .82f), at(.95f, .82f))
            Place.SHOULDERS -> listOf(at(0f, 2.9f)); Place.SHOULDER -> listOf(at(2.3f, 1.7f))
            Place.AROUND -> listOf(at(0f, .2f)); Place.SPEECH -> { val left = f.x > w / 2; val x = if (left) f.x - e * 3.1f else f.x + e * 3.1f; listOf(fixed(x.coerceIn(wide / 2, w - wide / 2), (f.y - e * 2.1f).coerceAtLeast(wide / 2))) }
            Place.FACE -> if (d.many <= 1) listOf(at(1.95f, -1.35f, turn = 12f)) else List(d.many.coerceAtMost(14)) { i ->
                // Round the head like a wreath, open where the chin is, and not all of one size.
                val a = Math.toRadians(-205.0 + 230.0 * i / (d.many.coerceAtMost(14) - 1)); val far = 2.35f + (i % 3) * .34f; val s = wide * (.75f + (i * 37 % 50) / 100f)
                Spot((f.x + e * (far * cos(a)).toFloat() + d.x * e).coerceIn(s / 2, w - s / 2), (f.y + e * (far * sin(a) - .25).toFloat() + d.y * e).coerceIn(s / 2, h - s / 2), s, (i * 53 % 50) - 25f)
            }
            Place.SKY -> if (d.many > 1) List(d.many.coerceAtMost(6)) { i -> fixed(w * (.14f + .72f * i / (d.many.coerceAtMost(6) - 1)), h * (.09f + .07f * (i % 2)), wide * (.8f + .2f * (i % 2))) } else { val s = min(wide, w * .92f); fixed((f.x).coerceIn(s / 2, w - s / 2), max(s * .3f, f.y - e * 3f - s * .14f), s).let(::listOf) }
            Place.SIDES -> List(max(1, d.many.coerceAtMost(8))) { i -> val left = i % 2 == 0; val s = min(wide, w * .24f) * (1f - .1f * (i / 2)); fixed(if (left) s * .62f + (i / 2) * s * .32f else w - s * .62f - (i / 2) * s * .32f, h * .18f + (i / 2) * s * .85f, s, if (left) -8f else 8f) }
            Place.SNOW -> { val n = if (d.many > 1) 26 else 20; List(n) { i -> val s = min(w, h) * (.028f + (i * 41 % 40) / 1000f) * d.grow; Spot(w * ((i * 61 + 13) % 100) / 100f, h * ((i * 37 + 7) % 100) / 100f, s * 1.6f, (i * 47 % 60).toFloat()) } }
            else -> {
                val s = min(wide.takeIf { it > min(w, h) * .12f } ?: (min(w, h) * .2f * d.grow), min(w, h) * .6f); val m = min(w, h) * .05f; val n = d.many.coerceIn(1, 8)
                List(n) { i -> val off = i * s * .82f; when (d.at) {
                    Place.TOP -> fixed(w / 2 + (i - (n - 1) / 2f) * s * 1.05f, m + s / 2, s); Place.BOTTOM -> fixed(w / 2 + (i - (n - 1) / 2f) * s * 1.05f, h - m - s / 2, s)
                    Place.LEFT -> fixed(m + s / 2, (f.y + e * .6f + off).coerceAtMost(h - s / 2), s, -6f); Place.RIGHT -> fixed(w - m - s / 2, (f.y + e * .6f + off).coerceAtMost(h - s / 2), s, 6f)
                    Place.LOW_CORNER -> fixed(w - m - s / 2 - off, h - m - s / 2, s); Place.CORNER -> fixed(w - m - s / 2 - (if (n > 1) (i * 41 % 60) / 100f * s else 0f) - off * .6f, m + s / 2 + (if (n > 1) (i * 73 % 90) / 100f * s else 0f), s * (1f - .18f * (i % 3)), 6f)
                    else -> fixed(w / 2 + (i - (n - 1) / 2f) * s * 1.05f, h / 2, s)
                }.let { p -> Spot(p.x.coerceIn(s * .3f, w - s * .3f), p.y.coerceIn(s * .3f, h - s * .3f), p.wide, p.turn) } }
            }
        }
    }
}
