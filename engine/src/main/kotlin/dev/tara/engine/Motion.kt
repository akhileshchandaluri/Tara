package dev.tara.engine

/**
 * Moving about on a page, said in any way at all: "scroll scroll", "faster", "thoda aur neeche", "down down a bit more".
 * There is no list of sentences here, only what each word adds. As soon as one word has nothing to do with moving, this
 * steps back, and whoever can judge the whole sentence and the screen decides.
 */
object Motion {
    private fun w(s: String) = s.split(' ').toSet()
    private val scroll = w("scroll scrol scroling scrolling scrolls skroll scroller swipe swiping slide")
    private val down = w("down downward downwards downside neeche niche neche nichey below lower"); private val up = w("up upward upwards upside upar uper oopar upper above higher")
    private val left = w("left baaye baye bayen baen"); private val right = w("right daaye daye dayen daen")
    private val top = w("top start beginning shuru"); private val end = w("bottom end aakhir akhir last")
    private val fast = w("fast faster fastly quick quicker quickly speed jaldi tez tezi speedup rapid rapidly"); private val slow = w("slow slower slowly dheere dhire dheeme aaram gently slowdown")
    private val little = w("little bit slightly thoda thodi thodasa zara jara small tiny half"); private val lots = w("lot lots much bahut bohot zyada jyada far long way deep")
    private val more = w("more again aur phir fir further continue another once ek baar repeat still"); private val steady = w("keep keeps continuously automatically auto autoscroll nonstop lagatar itself forever")
    private val back = w("other opposite reverse ulta wrong"); private val times = w("times time baar bar pages page screens screen videos reels shorts posts")
    private val filler = w("the a an to please pls plz bro yaar yar na ji tara now abhi this it and can you for me just okay ok hey some bhai do of by in on all i want need said not no don so oh hmm uh um arre arey are abe oye acha accha ab haan yes wait ohh nahi nahin mat back with that then up. karo kar kro kijiye karna karte jao ja chalo chal raho rehna go going move moving direction side per hai le lo rahe raha se ki ko")
    private val numbers = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "do" to 2, "teen" to 3, "char" to 4, "paanch" to 5, "twice" to 2, "thrice" to 3)
    private val all = scroll + down + up + left + right + top + end + fast + slow + little + lots + more + steady + back + times + filler + numbers.keys

    private val zoom = w("zoom zooming zum zoomed"); private val closer = w("in into closer andar bigger larger bada badi"); private val away = w("out outside away bahar smaller chota choti normal")

    /** Coming closer and stepping back, in the same loose way: "zoom", "thoda zoom karo", and after that "more" or "out again". */
    fun zoom(text: String, last: Act?): Act.Zoom? {
        val t = Names.plain(text).split(' ').filter { it.isNotEmpty() }; if (t.isEmpty() || t.size > 12) return null
        val still = all - scroll - down - up - left - right - top - end + zoom + closer + away
        if (t.any { it !in still && it.toIntOrNull() == null }) return null
        fun has(s: Set<String>) = t.any { it in s }
        val was = last as? Act.Zoom
        if (!has(zoom) && (was == null || t.size > 6 || !(has(more) || has(little) || has(lots) || has(back) || has(away) || t.any { it in closer }))) return null
        val into = when { has(away) -> false; t.any { it in closer } -> true; was != null && has(back) -> !was.into; else -> was?.into ?: true }
        return Act.Zoom(into, if (has(little)) 0 else if (has(lots)) 3 else t.count { it in zoom }.coerceIn(1, 3))
    }

    private val wideWords = w("full screen fullscreen whole entire big bigger make it this the video movie clip in to on go open watch see play show put please pls now mode view turn can you me karo kar do dikhao chey cheyyi landscape horizontal horizontally sideways maximise maximize expand phone rotate a want i and tara as of size exit leave close out from come back get small smaller normal minimise minimize portrait vertical remove off stop no not quit undo its again player into")
    /** "Make it full screen" is true, "come out of full screen" false, and anything with other words in it null. */
    fun wide(text: String): Boolean? {
        val p = Names.plain(text).replace("full size", "full screen"); val t = p.split(' ').filter { it.isNotEmpty() }; if (t.isEmpty() || t.size > 11 || t.any { it !in wideWords }) return null
        val full = "full screen" in p || "fullscreen" in t || "whole screen" in p || "entire screen" in p; val tall = t.any { it == "portrait" || it == "vertical" }
        if (!full && !tall && t.none { it in w("landscape horizontal horizontally sideways maximise maximize") }) return null
        return !(tall || t.any { it in w("exit leave close out small smaller normal minimise minimize remove off stop no not quit undo") } || "come back" in p || "back from" in p || "get back" in p)
    }

    private val ahead = w("ahead forward forwards aage skip jump munduku"); private val behind = w("back backward backwards rewind peeche piche venakki behind")
    private val span = mapOf("second" to 1, "seconds" to 1, "sec" to 1, "secs" to 1, "minute" to 60, "minutes" to 60, "min" to 60, "mins" to 60)
    private val hopWords = ahead + behind + span.keys + w("a an bit little few some the this that video song it by for of go move to please pls now and me can you thoda thodi zara jara kar karo do play take bring clip movie podcast more again fast tara seek just another half") 
    /** "Skip ahead a bit", "30 seconds forward", "go back 10 seconds" in whatever is playing. "Go back" by itself is another matter. */
    fun hop(text: String): Act.Media? {
        val t = Names.plain(text).replace("fast forward", "forward").split(' ').filter { it.isNotEmpty() }; if (t.size !in 1..11 || t.any { it !in hopWords && it !in numbers && it !in tens && it.toIntOrNull() == null }) return null
        val unit = t.firstOrNull { it in span }; val back = t.any { it in behind }; val on = !back && t.any { it in ahead }; if (!back && !on) return null
        val n = t.firstNotNullOfOrNull { x -> x.toIntOrNull() ?: tens[x] ?: numbers[x]?.takeIf { x != "do" && x != "teen" || unit != null } }
        if (unit == null && (n != null || !(t.any { it in w("rewind ahead forward forwards") } && !(t.size <= 2 && "go" in t)))) return null
        val far = (n ?: if (unit == null) 10 else if (t.any { it == "few" || it == "some" }) 5 * (if (span[unit] == 60) 1 else 3) else 1) * (unit?.let { span[it] } ?: 1)
        return Act.Media(if (back) MediaOp.REWIND else MediaOp.FORWARD, if (far == 10) null else far.coerceIn(1, 3600))
    }
    private val tens = mapOf("fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "ninety" to 90)

    /** [last] is what she did just before, which "faster", "more" or "other way" are about. */
    fun read(text: String, last: Act?): Act.Scroll? {
        // "Speed up" and "slow down" say nothing about up and down.
        val t = Names.plain(text).replace(Regex("\\b(?:speed|hurry|pick) (?:it )?up\\b"), "faster").replace(Regex("\\bslow (?:it )?down\\b"), "slower").split(' ').filter { it.isNotEmpty() }; if (t.isEmpty() || t.size > 14 || t.any { it !in all && it.toIntOrNull() == null }) return null
        fun has(s: Set<String>) = t.any { it in s }
        // "Go back" leaves the page. Only "back up" and "back to the top" are about moving on it.
        if ("back" in t && !has(up) && !has(down) && !has(top)) return null
        val was = last as? Act.Scroll; val said = has(scroll)
        // Without the word itself it only counts right after she has scrolled, or for a plain direction.
        val aims = has(down) || has(up) || t.any { it == "left" || it == "right" }
        if (!said && was == null && !(aims && (has(more) || has(little) || has(lots) || t.any { it in w("go move neeche niche upar") }))) return null
        if (!said && was != null && !aims && !has(more) && !has(fast) && !has(slow) && !has(back) && !has(little) && !has(lots) && !has(steady)) return null
        val way = when {
            has(back) && was != null -> when (was.way) { Way.UP, Way.TOP -> Way.DOWN; Way.DOWN, Way.BOTTOM -> Way.UP; Way.LEFT -> Way.RIGHT; Way.RIGHT -> Way.LEFT }
            has(top) && !has(down) -> Way.TOP
            has(end) && !has(up) -> Way.BOTTOM
            // The finger goes one way and the page the other. "Swipe up" shows what is further down.
            has(down) && !has(up) -> if (t.any { it.startsWith("swip") }) Way.UP else Way.DOWN
            has(up) && !has(down) -> if (t.any { it.startsWith("swip") }) Way.DOWN else Way.UP
            has(left) -> if (t.any { it.startsWith("swip") }) Way.RIGHT else Way.LEFT
            has(right) -> if (t.any { it.startsWith("swip") }) Way.LEFT else Way.RIGHT
            else -> was?.way?.takeIf { it != Way.TOP && it != Way.BOTTOM } ?: Way.DOWN
        }
        val count = t.withIndex().firstNotNullOfOrNull { (i, x) -> (x.toIntOrNull() ?: numbers[x]?.takeIf { x != "do" || t.getOrNull(i + 1) in times })?.takeIf { x in setOf("twice", "thrice") || t.getOrNull(i + 1) in times || said } }
        val said2 = t.count { it in scroll }.coerceAtMost(6)
        val much = count?.coerceIn(1, 30) ?: if (has(little)) 0 else if (has(lots)) 4 else maxOf(said2, 1)
        val pace = if (has(fast)) 1 else if (has(slow)) -1 else was?.pace?.takeIf { !said } ?: 0
        // "Faster" while the page is moving by itself changes that. After a single push it means a longer one.
        val on = has(steady) || was?.steady == true && !said && !has(back) || has(slow) && said
        return Act.Scroll(way, if (pace > 0 && !on && count == null) maxOf(much, 3) else much, on, pace)
    }
}
