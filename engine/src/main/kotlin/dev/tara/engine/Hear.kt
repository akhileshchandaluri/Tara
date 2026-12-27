package dev.tara.engine

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Tells speech from silence, twenty milliseconds at a time, so the phone only has to understand words while someone is
 * talking. It learns how loud the room is and keeps the last half second, so the first syllable is never lost.
 */
class SpeechGate(private val rate: Int = 16_000) {
    val frame = rate / 50
    enum class Heard { QUIET, /** Speech has begun. [before] holds what came just before it. */ STARTS, GOES_ON, /** A short breath: the sentence may be over. */ PAUSES, ENDS }

    private val past = ArrayDeque<ShortArray>()
    /** The last half second, oldest first. */
    val before: ShortArray get() = ShortArray(past.sumOf { it.size }).also { out -> var i = 0; for (f in past) { f.copyInto(out, i); i += f.size } }
    private var floor = -52.0
    private var loud = 0; private var still = 0; private var length = 0
    private var talking = false; private var paused = false
    private var lastIn = 0.0; private var lastOut = 0.0
    /** How loud it is right now compared with the room, from 0 to 1. */
    var level = 0f; private set
    /** How much silence ends the sentence, in milliseconds. It starts out the same for everyone, and then the words decide. See [Turn]. */
    @Volatile var patience = END * 20

    /** [above] is how far the sound is above what the phone itself is playing, while it plays something. Then only that counts, however loud it gets. */
    fun hear(s: ShortArray, above: Double? = null): Heard {
        // Rumble from a fan, a car or a hand on the phone sits below the voice, so it is taken out first.
        var sum = 0.0; var flips = 0; var was = 0.0
        for (v in s) { val x = v / 32768.0; val y = .94 * (lastOut + x - lastIn); lastIn = x; lastOut = y; sum += y * y; if (y * was < 0) flips++; was = y }
        val db = 20 * log10(max(1e-6, sqrt(sum / max(1, s.size))))
        val over = db - floor
        // Hiss changes sign all the time, a voice far less often.
        // Once someone is talking, the soft ends of their words count as well.
        val voiced = if (above != null) above > (if (talking) 2.8 else 4.2) else over > (if (talking) 5.0 else 9.0) && db > (if (talking) -56 else -50) && flips < s.size * .42
        level = (if (above != null) (above - 2) / 14 else (over - 4) / 28).coerceIn(0.0, 1.0).toFloat()
        if (above == null) floor += if (db < floor) (db - floor) * .25 else if (!talking) min(.35, (db - floor) * .02) else min(.02, (db - floor) * .0015)
        floor = floor.coerceIn(-72.0, -28.0)
        if (voiced) { loud++; still = 0 } else { still++; if (still > 3) loud = 0 }

        if (!talking) {
            past += s.copyOf(); while (past.size > 26) past.removeFirst()
            if (loud >= 5) { talking = true; paused = false; length = 0; patience = END * 20; return Heard.STARTS }
            return Heard.QUIET
        }
        length++
        if (voiced) { paused = false; return Heard.GOES_ON }
        if (still == PAUSE) { paused = true; return Heard.PAUSES }
        // A long thought gets a little more time between its parts than a two-word command.
        if (still * 20 >= patience + (if (length > 170 && patience >= END * 20) 200 else 0) || length > 28 * 50) { talking = false; loud = 0; past.clear(); return Heard.ENDS }
        return Heard.GOES_ON
    }

    /** How long nobody has said anything, in milliseconds. */
    val silence get() = still * 20

    fun reset() { talking = false; loud = 0; still = 0; past.clear() }

    companion object {
        /** 160 and 640 milliseconds. Between two words of one sentence hardly anybody is quiet for as long as the first. */
        const val PAUSE = 8; const val END = 32
    }
}

/** What to make of words that were said near the phone, when nobody pressed anything first. */
object Overheard {
    sealed interface For {
        /** Meant for Tara. [text] is the request without her name, and [named] says she was called. */
        data class Her(val text: String, val named: Boolean) : For
        /** Could be for her. A model decides, and may say that it wasn't. */
        data class Perhaps(val text: String) : For
        data object Others : For
    }

    /** What is going on when the words are heard. */
    class Scene(
        /** She has just answered or asked something, so the next words are most likely for her. */ val talking: Boolean = false,
        /** Music, a video or a call is making the phone itself speak. */ val noisy: Boolean = false,
        /** She only answers to her name. */ val strict: Boolean = false,
        /** She is carrying something out right now. */ val busy: Boolean = false,
        /** The words are plainly a job for a phone, or about the one she is at. */ val meant: Boolean = false,
        /** An app is open, so an order that fits nothing else is about what is on the screen. */ val app: Boolean = false,
        /** Everything on the screen has a number on it, waiting to be said. */ val numbers: Boolean = false,
        /** Something is playing, but its sound was taken out before it became words. What is left was said in the room. */ val clean: Boolean = false,
        /** The words name something that is on the screen right now. */ val about: Boolean = false,
        /** The model in the app is certain that this was said to somebody in the room. */ val others: Boolean = false,
    )

    // Speech recognisers hear an uncommon name in many ways.
    private const val NAME = "tara|taara|thara|tarah|terra|tera|dara|tyra|tala|taura|तारा"
    private val lead = Regex("(?i)^\\s*(?:(?:hey|hi|hello|ok|okay|oye|arre|are|sun|suno|yo|so|and)[,\\s]+)?(?:$NAME)\\b[,.!?:\\s]*")
    private val tail = Regex("(?i)[,\\s]+(?:$NAME)\\s*[.!?]*\\s*$")
    /** "Tera naam" is Hindi for "your name", so the odd spellings only count when a request follows. */
    private val real = Regex("(?i)^\\s*(?:(?:hey|hi|hello|ok|okay|oye|arre|sun|suno)[,\\s]+)?(?:tara|taara|thara|तारा)\\b")

    private val ASKING = """what whats who whos where wheres when why how which is are am do does did can could will would should shall tell show find open close play pause stop start turn switch set make put take call text message send reply read search look go
        order book buy get give help add remove delete create write draft translate remind wake note save increase decrease raise lower mute unmute skip next lock check scroll tap click type draw watch explain summarise summarize define calculate convert navigate
        kya kaun kab kahan kaise kitna kitne kholo chalao bajao band chalu lagao dikhao batao karo sunao bhejo""".split(Regex("\\s+")).toSet()
    /** Short words that steer something already going on. */
    private val STEER = setOf("stop", "pause", "wait", "next", "previous", "play", "resume", "continue", "louder", "quieter", "mute", "unmute", "skip", "volume up", "volume down", "stop it", "next song", "pause it", "bas", "ruko", "band karo", "cancel", "never mind", "stop listening", "go on")

    /** How people ask without giving an order. */
    private val WISHES = Regex("\\b(?:please|pls|i want|i need|i d like|i would like|give me|get me|let me|lets|let s|can you|could you|will you|mujhe|muje|chahiye|naaku|naku|kavali|kaavali|cheyyi|cheyi|pettu)\\b")
    /** Whether [text] names something that can be read on the screen. Little words that are everywhere don't count. */
    fun about(text: String, screen: List<String>): Boolean {
        fun stem(w: String) = if (w.length > 4) w.removeSuffix("s") else w
        val all = Names.plain(text).split(' ').filter { it.length > 3 }.map(::stem); val said = all.filter { it !in COMMON }.toSet()
        // "Like" is in half of all sentences, but when a button is called just that, it counts.
        return screen.any { l -> Names.plain(l.take(200)).split(' ').let { w -> w.any { stem(it) in said } || w.size == 1 && stem(w[0]) in all } }
    }
    private val COMMON = "that this with from have your what when they them there here some very just like about more than then will would could should also only even much many were been into over time home back open close".split(' ').toSet()

    private val LEADS = "and so ok okay hey hi hello well yeah yes yep no now then but um uh oh please pls just also actually btw by the way i want to know wanna need like know do you bro da ra arre oye yaar bhai let me lets".split(' ').toSet() - setOf("do", "to", "the")
    private val PLAINLY = "word phone open find tips docs files clock camera gallery messages message photos notes contacts x district toing classroom claude google maps calendar settings store shop imo health recorder drive".split(' ').toSet()

    private val NUMBERED = Regex("^(?:(?:tap|press|click|hit|open|select|choose|number|on|the) )*([a-z]+|\\d{1,2})$")
    private val SMALL = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty".split(' ')

    fun judge(raw: String, reader: Reader, last: Act?, at: Scene): For {
        var text = raw.trim(); if (text.none(Char::isLetterOrDigit)) return For.Others
        val led = lead.find(text)
        val rest = led?.let { text.substring(it.range.last + 1).trim() }
        val named = led != null && (real.containsMatchIn(text) || rest!!.isNotEmpty() && reader.read(rest).let { it.known || it.gap != null }) || tail.containsMatchIn(text)
        if (named) text = (if (led != null) rest!! else tail.replace(text, "")).trim().replaceFirstChar(Char::uppercase)
        if (named) return For.Her(text, true)
        val t = Words.split(text).filter { it.low.any(Char::isLetterOrDigit) }
        val plain = Names.plain(text)
        if (plain in STEER) return For.Her(text, false)
        if (at.numbers) NUMBERED.find(plain)?.let { m -> val w = m.groupValues[1]; (w.toIntOrNull() ?: (SMALL.indexOf(w) + 1).takeIf { it > 0 })?.let { return For.Her("Tap $it", false) } }
        // "In BookMyShow can you book me a ticket": nobody but a phone can do something in an app.
        if (!at.strict && (!at.noisy || at.clean) && (reader.early(text) != null || reader.placed(text))) return For.Her(text, false)
        // Courtesies are for whoever was spoken to last.
        if (Regex("^(thanks|thank you|thank u|hello|hi|hey|good (morning|night|evening|afternoon)|how are you|bye|ok|okay|sorry|well done|good job|nice)\\b.{0,18}$").matches(plain)) return if (at.talking) For.Her(text, false) else For.Others
        if (at.strict) return For.Others
        // The model in the app is sure of it: this is a job for a phone, or about the one she is at.
        if (at.meant) return For.Her(text, false)
        val r = reader.read(text, last)
        // "Show me how to turn on dark mode" is no talk between people, and nobody in a film says it either.
        if ((r.acts.singleOrNull() as? Act.Job)?.let { it.show || it.roam || it.among.isNotEmpty() } == true) return For.Her(text, false)
        // "Stop reminding me about the umbrella", and there is such a reminder: that is hers.
        if ((r.acts.firstOrNull() as? Act.Plans)?.let { it.ids.isNotEmpty() && !it.check } == true) return For.Her(text, false)
        if (at.others && !at.about) return For.Others
        // "Word", "phone" and "open" are the names of apps, too, but nobody means those by saying one common word.
        val bare = r.acts.singleOrNull() is Act.Open && plain in PLAINLY
        val sure = !bare && r.known && r.sure && r.gap == null && r.acts.none { it is Act.Open && it.id == null || it is Act.Type || it is Act.Tap && it.label.length < 2 }
        // A plain order that a phone can follow can hardly be meant for anyone else, not even while a film is talking.
        // "Click the link below" is what people say in videos, so as long as those can be heard it takes more than that.
        if (at.noisy && !at.clean) return if (sure && t.size <= 12 && r.acts.none { it is Act.Tap || it.freeText != null || it.care != Care.FREE }) For.Her(text, false) else For.Others
        // From here on it is certain that someone in the room said it, whatever else is playing.
        if (sure || r.gap != null && t.size <= 5) return For.Her(text, false)
        // "Text her hi" and "send it" with an app open can only be about the chat in front. Nothing leaves without a yes or a draft that is there to see.
        if (at.app && t.size <= 30 && (Here.sends(text) || Here.toChat(text) != null || Here.toPhrase(text) || Here.wipes(text))) return For.Her(text, false)
        // "Like it" and "open the comments", with those very words on a button, can't be for anyone else.
        if (at.app && at.about && t.size <= 12 && Here.orders(text)) return For.Her(text, false)
        // For a while after she did something, whatever is said is taken to be about that. How it is put doesn't matter:
        // what the rules don't know is judged together with the screen, and may still turn out to be for someone else.
        if (at.talking || at.busy) return if (at.app && Here.orders(text)) For.Her(text, false) else if (t.size <= 45) For.Perhaps(text) else For.Others
        // With an app open, a few words or an order are worth asking about. A story, or a film, isn't.
        if (at.app && (Here.orders(text) && t.size <= 40 || t.size in 2..5 || t.size <= 25 && (at.about || WISHES.containsMatchIn(plain) || Here.plays(text)))) return For.Perhaps(text)
        // "Open the door" is about a door.
        if (r.acts.any { it is Act.Open && it.id == null }) return For.Others
        // "And that is why it collapsed" has a question word in it and asks nothing.
        val first = t.map { it.low }.dropWhile { it in LEADS }.firstOrNull() ?: t.first().low
        return if (t.size >= 3 && (first in ASKING || t[0].low in ASKING || raw.trim().endsWith("?"))) For.Perhaps(text) else For.Others
    }

    /** What a phone hears instead of "open" when it is said quickly before the name of an app. */
    private val opened = Regex("(?i)^(?:h?[aeou]+[mpbvf]+[aeiou]*n[sd]?|on|opening|hoping|over|often|a pen|oh when|oh pen|hope in|up in|of an)\\s+(?=\\S)")

    /** What sounds like something else: "English to d" is the film in 2D, and "close up" the app. */
    fun tidy(s: String): String = Regex("(?i)(?<![\\p{L}'’])(?:\\p{L} ){2,}\\p{L}(?![\\p{L}'’])").replace(s) { it.value.replace(" ", "") }.replace(Regex("(?i)\\b(?:to|two|too) d\\b(?=$| (?:show|movie|film|version|format|ticket|please|one|at|in))"), "2D").replace(Regex("(?i)\\b(?:three|tree|free) d\\b(?=$| (?:show|movie|film|version|format|ticket|please|one|at|in|model|view))"), "3D").replace(Regex("(?i)^((?:can you |please |ok |okay )*close) up( please| now)?$"), "$1 app$2")

    /**
     * A recogniser has several guesses, the likeliest first, and it knows nothing of what a phone can do. The first guess
     * counts unless it means nothing here while one of the others is a plain request: "Amen YouTube" is "open YouTube".
     */
    fun best(guesses: List<String>, reader: Reader, last: Act?, /** What can be read on the screen right now. */ screen: List<String> = emptyList()): String {
        val first = tidy(guesses.firstOrNull { it.isNotBlank() } ?: return "")
        // Words that stand on the screen are far more likely to have been said than words that only sound like them.
        if (screen.isNotEmpty() && Words.split(first).size <= 9) {
            val labels = screen.map(Names::plain).filter { it.length > 2 }
            fun shown(s: String): Int { val t = " " + Names.plain(s) + " "; return labels.filter { it.length > 4 || t.trim() == it || t.trim().endsWith(" $it") }.filter { " $it " in t }.maxOfOrNull { it.length } ?: 0 }
            val had = shown(first); guesses.drop(1).map(::tidy).filter { kotlin.math.abs(it.split(' ').size - first.split(' ').size) <= 2 }.maxByOrNull(::shown)?.let { g -> if (shown(g) > had && shown(g) > 3) return g }
        }
        fun plain(s: String): Boolean { val r = reader.read(lead.replace(s, "").ifBlank { s }, last); return r.local && r.sure && r.gap == null && r.acts.none { it is Act.Open && it.id == null || it is Act.Tap || it.dictated || it.care == Care.ASK } }
        val name = lead.find(first) != null
        if (plain(first) || Words.split(first).size > 9) return first
        for (g in guesses.drop(1)) if (kotlin.math.abs(g.split(' ').size - first.split(' ').size) <= 2 && (lead.find(g) != null) == name && plain(g)) return g
        snap(first, screen)?.let { return it }
        // Only the name of an app after it makes this safe.
        val bare = lead.replace(first, ""); opened.find(bare)?.let { m -> val fixed = "open " + bare.substring(m.range.last + 1); if ((reader.read(fixed, last).acts.singleOrNull() as? Act.Open)?.id != null && Words.split(fixed).size <= 4) return if (name) first.substring(0, first.length - bare.length) + fixed else fixed }
        return first
    }

    /**
     * Her own ear says how well every guess fits the sound. A guess that means something to a phone may be a little behind and
     * still be the right one, and one the phone's own recogniser heard as well has two ears speaking for it.
     */
    fun best(guesses: List<Guess>, reader: Reader, last: Act?, screen: List<String> = emptyList(), /** What the phone's recogniser made of the same sound, the likeliest first. */ others: List<String> = emptyList()): String {
        if (guesses.isEmpty()) return best(others, reader, last, screen)
        val too = others.map { squeeze(tidy(it)) }; val top = guesses[0].score
        val pick = guesses.filter { it.score > top - 7 }.maxBy { g ->
            val t = tidy(g.text); val r = reader.read(lead.replace(t, "").ifBlank { t }, last); val i = too.indexOf(squeeze(t))
            g.score + (if (r.acts.isNotEmpty() && r.known && r.gap == null && r.acts.none { it is Act.Open && it.id == null }) (if (r.sure && r.local) MEANS else MEANS / 2) else 0f) + when { i == 0 -> AGREES; i > 0 -> AGREES / 2; else -> 0f }
        }
        val t = tidy(pick.text); return snap(t, screen) ?: t
    }
    private val joins = Regex("(?i)^[\\s,.]*(?:(?:and|then|also|aur|phir)[\\s,]+)+"); private val polite = "please pls now tara thanks thank you okay ok yeah yes right quickly for me bro yaar".split(' ').toSet()
    /**
     * She has already done [done], and the whole sentence turned out to be [all]. Returns what is still to do: nothing when
     * only a "please" came after it, and only the rest of "open YouTube and search for cats".
     */
    fun more(done: String, all: String, reader: Reader): String? {
        val a = Names.plain(done); val b = Names.plain(all); if (a == b) return null
        if (b.startsWith("$a ")) { val rest = b.removePrefix("$a ").split(' '); if (rest.all { it in polite }) return null
            // "Scroll down a bit more" is no second wish, so only what starts with a joint, or is a request by itself, comes on top.
            val n = a.split(' ').size; val t = Words.split(all).filter { it.low.any(Char::isLetterOrDigit) }; val tail = all.substring((t.getOrNull(n) ?: return all).start); val c = joins.replace(tail, ""); if (c != tail) return c.replaceFirstChar(Char::uppercase)
            return if (reader.read(tail).let { it.known && it.sure && it.gap == null }) tail else all }
        // Heard a little differently in the end, and it comes to the same.
        return if (reader.read(done).acts == reader.read(all).acts) null else all
    }

    private fun squeeze(s: String) = Names.plain(s).replace(" ", "")
    private const val MEANS = 1.6f; private const val AGREES = 4f

    private val points = Regex("(?i)^((?:.*?\\b)?(?:click|tap|press|open|select|choose|play|search for|go to|show me|book|call|on)\\s+(?:on |the |to )*)(.+)$")
    /** "Open Bhavna" with "Bhavana" on the screen: a name that only sounds like one thing there is that thing. */
    private fun snap(said: String, screen: List<String>): String? {
        if (screen.isEmpty()) return null
        val m = points.find(said) ?: return null; val name = m.groupValues[2].trim(); val want = sound(name); if (want.length < 3 || name.split(' ').size > 4) return null
        if (screen.any { Names.plain(it) == Names.plain(name) }) return null
        val hits = screen.filter { it.length in 3..40 }.distinctBy(Names::plain).filter { l -> val s = sound(l); s == want || want.length > 4 && s.length > 4 && Names.distance(s, want, 1) <= 1 }
        return hits.singleOrNull()?.let { m.groupValues[1] + it }
    }

    /** What is left of a word when only its sound counts, and not the way English happens to write it. Written for how names from India are spelled in many ways. */
    fun sound(s: String): String {
        var t = Names.plain(s).replace(" ", "")
        for ((a, b) in listOf("tch" to "c", "ph" to "f", "bh" to "b", "dh" to "d", "th" to "t", "kh" to "k", "gh" to "g", "chh" to "c", "ch" to "c", "sh" to "s", "ck" to "k", "qu" to "k", "x" to "ks", "ow" to "u", "aw" to "u", "w" to "v", "z" to "j", "y" to "i", "ee" to "i", "oo" to "u", "ou" to "u")) t = t.replace(a, b)
        val out = StringBuilder(); for ((i, c) in t.withIndex()) if ((i == 0 || c !in "aeiouh") && out.lastOrNull() != c) out.append(if (i == 0 && c in "aeiou") 'a' else c)
        return out.toString()
    }

    // ---- Answers ----

    private val YES = setOf("yes", "yeah", "yep", "yup", "sure", "ok", "okay", "do it", "go ahead", "send", "send it", "please do", "right", "correct", "confirm", "of course", "absolutely", "yes please", "go", "haan", "ha", "haan karo", "ji", "ji haan", "theek hai", "thik hai", "kar do", "bhej do", "karo", "हाँ", "हां", "जी", "howdu", "avunu", "aama", "sari")
    private val NO = setOf("no", "nope", "nah", "dont", "do not", "stop", "cancel", "not now", "no thanks", "no thank you", "leave it", "never mind", "nevermind", "wait", "nahi", "nahin", "na", "mat karo", "rehne do", "ruko", "नहीं", "beda", "vaddu", "vendam", "wrong", "skip", "later")

    /** She has asked [question], and what comes back is no answer but the next order: "open google maps", "close it", "scroll down". */
    fun instead(raw: String, question: String, reader: Reader): Boolean {
        val said = lead.replace(raw, "").ifBlank { raw }; if (Here.closes(said)) return true
        val r = reader.read(said); if (!r.known || !r.sure || r.gap != null || r.acts.isEmpty()) return false
        // "Which app?" can well be answered with "open WhatsApp".
        if (r.acts.any { it is Act.Open } && Regex("(?i)\\bapps?\\b").containsMatchIn(question)) return false
        return r.acts.all { it is Act.Press || it is Act.Scroll || it is Act.Zoom || it is Act.Media || it is Act.Volume || it is Act.Mute || it is Act.Brightness || it is Act.Torch || it is Act.Link || it is Act.Game || it is Act.Open && it.id != null && Names.plain(said) != Names.plain(it.app) || it is Act.Self && it.op != SelfOp.STOP }
    }

    /** A spoken yes or no, or null if it was something else. */
    fun yes(raw: String): Boolean? {
        val said = Names.plain(lead.replace(raw, "").ifBlank { raw }).removeSuffix(" please").removeSuffix(" tara").trim()
        if (said in YES) return true
        if (said in NO) return false
        val w = said.split(' ')
        if (w.size in 2..7) { if (w[0] in NO && w[0] != "wait" || said.startsWith("dont")) return false; if (w[0] in setOf("yes", "yeah", "yep", "haan", "sure", "okay", "ok") && w.none { it in setOf("but", "wait", "no", "dont", "change", "nahi") }) return true }
        return null
    }

    private val PLACES = listOf(listOf("first", "one", "1", "pehla", "pehli", "ek", "1st"), listOf("second", "two", "2", "dusra", "dusri", "do", "2nd"), listOf("third", "three", "3", "teesra", "teesri", "teen", "3rd"), listOf("fourth", "four", "4", "chautha", "char", "4th"), listOf("fifth", "five", "5", "panch", "5th"), listOf("sixth", "six", "6"), listOf("seventh", "seven", "7"), listOf("eighth", "eight", "8"))

    private val HOUR = Regex("\\b(\\d{1,2})(?:[ :.](\\d{2}))?(?: ?([ap]) ?m)?\\b"); private val HALF = Regex("\\bhalf past (\\d{1,2})\\b")
    /** "The 9 30 one", "at 2" and "the evening show", when there are times to choose from. */
    private fun hour(raw: String, options: List<String>): Int? {
        val times = options.map { Wants.clock(it.trim()) ?: return null }; val said = HALF.replace(Names.plain(raw), "$1 30")
        if (Regex("\\b(?:late|latest|later)\\b").containsMatchIn(said)) return times.indices.maxByOrNull { times[it] }
        if (Regex("\\b(?:early|earlier|earliest)\\b").containsMatchIn(said)) return times.indices.minByOrNull { times[it] }
        said.split(' ').firstNotNullOfOrNull { Wants.PARTS[it] }?.let { p -> return times.indices.filter { times[it] in p }.singleOrNull() }
        val m = HOUR.find(said) ?: return null; val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toIntOrNull(); val half = m.groupValues[3]; if (h > 23) return null
        val same = times.indices.filter { val t = times[it]; (if (h > 12) t.hour == h else t.hour % 12 == h % 12) && (half.isEmpty() || (t.hour >= 12) == (half == "p")) }
        return same.filter { times[it].minute == (min ?: 0) }.ifEmpty { if (min == null) same else emptyList() }.singleOrNull()
    }

    /** Which of [options] was meant: by its place, "the second one", by its words, or by its time. */
    fun choice(raw: String, options: List<String>): Int? {
        hour(raw, options)?.let { return it }
        val said = Names.plain(raw); val w = said.split(' ').filter { it !in setOf("the", "one", "option", "number", "please", "wala", "wali", "a") }
        if (said.split(' ').any { it == "last" }) return options.lastIndex
        val place = PLACES.indexOfFirst { p -> w.any { it in p } || said in p }
        if (place in options.indices && w.size <= 2) return place
        // Half past nine in the morning is not almost half past nine at night.
        if (said.any(Char::isDigit) && options.all { Wants.clock(it.trim()) != null }) return null
        return Names.rank(raw, options.indices.toList(), .6) { options[it] }.let { r -> if (r.isEmpty()) null else if (r.size > 1 && r[0].score - r[1].score < .05) null else r[0].item }
    }
}
