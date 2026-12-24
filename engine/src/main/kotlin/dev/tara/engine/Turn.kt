package dev.tara.engine

/**
 * When somebody is done talking. A clock can't know that: "turn on the torch" is over with its last word, and "send a
 * message to" isn't, however long the breath after it. So the words decide how long she waits.
 */
object Turn {
    enum class End(/** How much silence ends the sentence, in milliseconds. */ val wait: Int) {
        /** Nothing is missing, and nothing that follows would change it. */ DONE(440),
        /** Could be all of it. */ MAYBE(640),
        /** Words of their own, such as a message. People stop to think in the middle of those. */ WORDS(960),
        /** Something is missing that she would have to ask for. */ GAP(1500),
        /** Nobody ends a sentence like this. */ OPEN(2000)
    }

    private fun w(s: String) = s.split(' ').toSet()
    /** Something always follows these. */
    private val leads = w("and or but nor because if the a an my your our their every each very than then maybe im ill lets gonna wanna called named titled saying says")
    /** The same, except at the end of a question: "who is it from", "what is this about". */
    private val towards = w("to for from with without of at by about into onto between via through")
    /** "Turn it on" is over, "post it on" isn't. */
    private val inside = w("in on"); private val particles = w("turn switch zoom log sign put come hold keep leave bring going whats tune light lights torch flashlight wifi bluetooth data hotspot mode sound screen hang carry move scroll drag volume tv fan ac location check type fill coming")
    private val asks = w("what whats who whos whom which where wheres when how why"); private val verbs = w("is are was were am will would can could should")
    /** "Tell her that" goes on. "What is that" and "send that" don't. */
    private val telling = w("tell say saying says said remind reply write know so")
    /** Doing words that need to know what: "can you open", "I want to order". Alone they can be the name of a button. */
    private val needs = w("open book order buy call text message tell ask write type find add remind translate show give make draw set change put turn switch watch play search send")
    private val courtesy = w("hey hi hello ok okay so now just tara please pls can could will would you u i want need to bro yaar quickly kindly also actually well yeah yes no and then let lets me us thanks") + leads
    private val rests = w("hey hi hello ok okay now tara please pls yeah yes no bro yaar quickly well thanks")
    /** Sounds of somebody who is still thinking. */
    private val sounds = w("um umm uh uhh uhm hmm hmmm mm er erm ah aah")

    /** Whether the end of [said] says by itself that more has to come. */
    fun open(said: String): Boolean {
        val w = Names.plain(said).split(' ').filter { it.isNotEmpty() }; val last = w.lastOrNull() ?: return false; val before = w.getOrNull(w.size - 2); val question = w.any { it in asks }
        return when {
            last in sounds -> w.size > 1
            // "Hey Tara, can you" is a beginning. Her name alone is a call, and she answers to that.
            w.all { it in courtesy } -> last !in rests
            last == "that" -> !question && w.dropLast(1).any { it in telling }
            last in towards -> if (last == "to") w.first() !in asks else !question
            // "The last app I was in" is over as well.
            last in inside -> !question && w.none { it in particles } && before !in verbs
            last in leads -> true
            last in verbs -> before != null && (before in asks || !question) && before.none(Char::isDigit) && before !in numbers
            else -> last in needs && w.size > 1 && w.dropLast(1).all { it in courtesy }
        }
    }

    private val numbers = w("one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty thirty forty fifty sixty seventy eighty ninety hundred")
    /** How the sentence stands, with [r] as what she makes of [said] so far. */
    fun end(said: String, r: Reading?): End = when {
        open(said) -> End.OPEN
        r == null -> End.MAYBE
        r.gap != null -> End.GAP
        r.acts.any { it.dictated || it.freeText != null || it is Act.Message || it is Act.Mail || it is Act.Compose || it is Act.Draft || it is Act.Remind || it is Act.Search } -> End.WORDS
        // "Set it to twenty" may still become twenty five.
        r.local && r.sure && Names.plain(said).substringAfterLast(' ').let { l -> l.none(Char::isDigit) && l !in numbers } -> End.DONE
        else -> End.MAYBE
    }

    /**
     * "Open BookMyShow and", a long breath, "book me two tickets": the second half only makes sense together with the
     * first. Returns the whole sentence, or null when they are two.
     */
    fun joined(before: String, now: String): String? {
        val a = before.trim().trimEnd('.', ',', '?', '!', '…'); val b = now.trim(); if (a.isEmpty() || b.isEmpty() || !open(a)) return null
        // Said again from the start: "Send a message to", and then "send a message to Asha".
        val x = Names.plain(a).split(' '); val y = Names.plain(b).split(' '); val n = minOf(2, x.size)
        if (y.size >= n && y.take(n) == x.take(n)) return null
        return a + " " + if (y.first() in setOf("i", "im", "ill")) b else b.replaceFirstChar(Char::lowercaseChar)
    }

    /** Whether nothing that could still be said would change these. "What's the weather" may go on with "in Hyderabad", "scroll down" is all there is to it. */
    fun closed(acts: List<Act>): Boolean = acts.isNotEmpty() && acts.all { it is Act.Torch || it is Act.Volume || it is Act.Mute || it is Act.Ringer || it is Act.Quiet || it is Act.Media || it is Act.Press || it is Act.Scroll || it is Act.Zoom || it is Act.Brightness || it is Act.Toggle || it is Act.TimerControl || it is Act.Tell || it is Act.Self || it is Act.Settings || it is Act.Open && it.id != null }

    private val goes = w("in on at to for from with by of near around under called named about tomorrow today tonight yesterday until till after before every each instead also as using via through into")
    private val joins = Regex("(?i)^(?:(?:and|then|also)[\\s,]+)+(?=\\S)")
    /** "And open the calculator" is a request like any other. */
    fun loose(s: String): String = joins.find(s)?.let { s.substring(it.range.last + 1).replaceFirstChar(Char::uppercase) } ?: s

    /**
     * She has just acted on [before], and what comes now is no sentence of its own: "in Hyderabad", right after "what's
     * the weather". Returns the two together if that is something she understands, and something else than before.
     */
    fun goesOn(before: String, now: String, reader: Reader): String? {
        val n = Names.plain(now).split(' '); if (n.isEmpty() || n.size > 8 || n[0] !in goes) return null
        val alone = reader.read(now); if (alone.known && alone.sure && alone.gap == null && alone.acts.none { it is Act.Search || it is Act.Ask }) return null
        val whole = before.trim().trimEnd('.', '?', '!', ',') + " " + now.replaceFirstChar(Char::lowercaseChar); val r = reader.read(whole)
        return whole.takeIf { r.known && r.gap == null && r.acts != reader.read(before).acts }
    }
}
