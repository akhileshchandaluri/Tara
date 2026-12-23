package dev.tara.engine

import java.text.Normalizer
import java.util.Locale

/** One word of a request. [low] is folded for matching. [start] and [end] point into the text as typed. */
data class Token(val raw: String, val low: String, val start: Int, val end: Int) {
    val isNumber get() = low.isNotEmpty() && low[0] in '0'..'9' && low.all { it in '0'..'9' || it == '.' || it == ',' || it == ':' }
}

/** A parsed value and the token index just after it. */
data class Hit<out T>(val value: T, val end: Int)

/** Splits and folds a request. Knows English, Hinglish and the Devanagari spelling of the same everyday words. */
object Words {
    private val cutter = Regex("""\d+(?:[.,:]\d+)*|[\p{L}\p{M}]+(?:['’][\p{L}\p{M}]+)*|[^\s\p{L}\p{M}\d]""")
    private val marks = Regex("""\p{M}+""")
    private val contractions = setOf("whats", "whos", "wheres", "its", "lets", "thats", "hows", "whens", "theres", "heres", "todays")

    val fractions = mapOf("½" to "0.5", "¼" to "0.25", "¾" to "0.75")

    /** Words people split in two, or that a keyboard splits for them. */
    private val joins: Map<Pair<String, String>, String> = listOf(
        "wi fi wifi", "e mail email", "you tube youtube", "flash light flashlight", "torch light torch", "blue tooth bluetooth",
        "stop watch stopwatch", "head phones headphones", "head phone headphones", "ear phones earphones", "ear buds earbuds",
        "screen shot screenshot", "whats app whatsapp", "hot spot hotspot", "count down countdown", "aero plane airplane",
        "air plane airplane", "snap chat snapchat", "insta gram instagram", "face book facebook", "no tification notification",
        "auto rotate autorotate", "auto rotation autorotate", "o clock oclock", "play back playback", "play store playstore",
        "un mute unmute", "un silent unsilent", "wall paper wallpaper", "re dial redial", "tele gram telegram", "g mail gmail",
        "g pay gpay", "phone pe phonepe", "pay tm paytm", "linked in linkedin", "git hub github", "note pad notepad", "sound track soundtrack"
    ).associate { val (a, b, c) = it.split(' '); (a to b) to c }

    /** Devanagari to the spelling the rest of the engine matches on. Number words go straight to digits. */
    private val devanagari: Map<String, String> = """
        टॉर्च torch|टार्च torch|फ्लैशलाइट flashlight|लाइट light|बत्ती light|जलाओ jalao|जला jala|जलाना jalao|बुझाओ bujhao|बुझा bujha|बंद band|बन्द band
        चालू chalu|ऑन on|ऑफ off|ऑफ़ off|करो karo|कर kar|करना karna|करें karo|दो do|दे de|दीजिए dijiye|कीजिए kijiye|है hai|हैं hain|हो ho
        खोलो kholo|खोल khol|खोलना kholna|दिखाओ dikhao|दिखा dikha|बताओ batao|बता bata|चलाओ chalao|चला chala|बजाओ bajao|बजा baja|सुनाओ sunao
        रोको roko|रुको ruko|आवाज़ awaaz|आवाज awaaz|वॉल्यूम volume|वॉल्युम volume|साउंड sound|म्यूट mute|साइलेंट silent|बढ़ाओ badhao|बढ़ा badha|बढाओ badhao
        घटाओ ghatao|घटा ghata|कम kam|ज़्यादा zyada|ज्यादा zyada|तेज़ tez|तेज tez|धीमा dheema|धीमी dheema|फुल full|पूरा poora|पूरी poora|आधा aadha|आधी aadha|आधे aadha
        चमक brightness|ब्राइटनेस brightness|स्क्रीन screen|मिनट minute|मिनिट minute|सेकंड second|सेकेंड second|घंटा hour|घंटे hour|घण्टा hour|घण्टे hour|दिन din|हफ्ते week
        टाइमर timer|अलार्म alarm|लगाओ lagao|लगा laga|लगाना lagao|सेट set|बजे baje|सुबह subah|शाम shaam|रात raat|दोपहर dopahar|आज aaj|कल kal|परसों parso|रोज़ roz|रोज roz|हर har
        सोमवार monday|मंगलवार tuesday|बुधवार wednesday|गुरुवार thursday|शुक्रवार friday|शनिवार saturday|रविवार sunday
        फोन phone|फ़ोन phone|कॉल call|काल call|मिलाओ milao|मैसेज message|संदेश message|भेजो bhejo|भेज bhej|बोलो bolo|लिखो likho|व्हाट्सएप whatsapp|व्हाट्सऐप whatsapp|वॉट्सऐप whatsapp
        को ko|का ka|की ki|के ke|पर par|पे par|में mein|से se|और aur|फिर phir|उसके uske|बाद baad|जब jab|तब tab|कि ki
        चलो chalo|जाना jana|ले le|रास्ता rasta|मैप map|नक्शा map|कहाँ kahan|कहां kahan|पास paas|घर ghar|दफ्तर office|ऑफिस office
        गाना gaana|गाने gaana|गीत gaana|म्यूजिक music|म्यूज़िक music|संगीत music|अगला agla|अगली agla|पिछला pichhla|पिछली pichhla|यूट्यूब youtube|स्पॉटिफाई spotify
        वाईफाई wifi|वाई-फाई wifi|वाइफाइ wifi|वाईफ़ाई wifi|ब्लूटूथ bluetooth|हॉटस्पॉट hotspot|डेटा data|डाटा data|लोकेशन location|इंटरनेट internet|सेटिंग settings|सेटिंग्स settings
        मौसम weather|याद yaad|दिलाना dilana|दिलाओ dilana|दिला dila|मुझे mujhe|मेरा mera|मेरी mera|मेरे mera|समय time|टाइम time|बैटरी battery|कितना kitna|कितनी kitna|कितने kitna|क्या kya
        नोटिफिकेशन notifications|पढ़ो padho|पढो padho|नोट note|लिस्ट list|जोड़ो jodo|हटाओ hatao|कैमरा camera|फोटो photo|फ़ोटो photo|सेल्फी selfie|वीडियो video|खींचो khicho|लो lo
        स्क्रीनशॉट screenshot|लॉक lock|वापस wapas|पीछे peeche|ऊपर upar|नीचे neeche|होम home|खोजो khojo|ढूंढो dhundo|ढूँढो dhundo|सर्च search|थोड़ा thoda|थोड़ी thoda|और_ज़्यादा zyada|मत mat|नहीं nahi
        एक 1|तीन 3|चार 4|पांच 5|पाँच 5|छह 6|छः 6|छे 6|सात 7|आठ 8|नौ 9|दस 10|ग्यारह 11|बारह 12|पंद्रह 15|पन्द्रह 15|बीस 20|पच्चीस 25|तीस 30|पैंतालीस 45|चालीस 40|पचास 50|साठ 60|सत्तर 70|अस्सी 80|नब्बे 90|सौ 100
        डेढ़ dedh|ढाई dhai|सवा sava|साढ़े saade|पौने paune|प्लीज please|ज़रा zara|जरा zara|अभी abhi|मम्मी mummy|माँ maa|मां maa|पापा papa|भाई bhai|दीदी didi
    """.trim().split('|', '\n').associate {
        val (from, to) = it.trim().split(' ')
        plain(from) to to
    }

    /** Lower case, no accents, no apostrophes. Devanagari vowel signs stay because they carry meaning. */
    fun plain(word: String): String {
        fractions[word]?.let { return it }
        val s = Normalizer.normalize(word, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        if (s.any { it in '\u0900'..'\u097F' }) {
            val out = StringBuilder(s.length)
            for (c in s) when (c) {
                '\u093C' -> Unit
                '\u0901' -> out.append('\u0902')
                in '\u0966'..'\u096F' -> out.append('0' + (c - '\u0966'))
                in '\u0958'..'\u095F' -> out.append("कखगजडढफय"[c - '\u0958'])
                else -> out.append(c)
            }
            return out.toString()
        }
        return marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").replace("'", "").replace("’", "")
    }

    fun split(text: String): List<Token> {
        val found = cutter.findAll(text).map { m ->
            val raw = m.value
            var low = plain(raw)
            if ((raw.endsWith("'s") || raw.endsWith("’s") || raw.endsWith("'S")) && low !in contractions) low = low.dropLast(1)
            low = devanagari[low] ?: when (low) {
                "&" -> "and"
                "%" -> "percent"
                "@" -> "at"
                "" -> if (raw == "’") "'" else raw
                else -> low
            }
            Token(raw, low, m.range.first, m.range.last + 1)
        }.toList()
        return join(found, text)
    }

    private fun join(t: List<Token>, text: String): List<Token> {
        val out = ArrayList<Token>(t.size)
        var i = 0
        while (i < t.size) {
            val a = t[i]
            // a.m. and p.m., with or without dots
            if (a.low in AM_PM_LETTERS && i + 2 < t.size && t[i + 1].low == "." && t[i + 2].low == "m") {
                val end = if (i + 3 < t.size && t[i + 3].low == ".") i + 3 else i + 2
                out += Token(text.substring(a.start, t[end].end), a.low + "m", a.start, t[end].end)
                i = end + 1
                continue
            }
            val dash = i + 2 < t.size && t[i + 1].low == "-"
            val next = if (dash) i + 2 else i + 1
            val joined = if (next < t.size) joins[a.low to t[next].low] else null
            if (joined != null) {
                out += Token(text.substring(a.start, t[next].end), joined, a.start, t[next].end)
                i = next + 1
            } else {
                out += a
                i++
            }
        }
        return out
    }

    private val AM_PM_LETTERS = setOf("a", "p")

    /** The original text behind tokens [from] until [to], without stray punctuation at either end. */
    fun slice(text: String, t: List<Token>, from: Int, to: Int): String {
        if (from >= to || from >= t.size) return ""
        var a = from
        var b = minOf(to, t.size) - 1
        while (a <= b && t[a].low in EDGE) a++
        while (b >= a && t[b].low in EDGE && !(t[b].low == "." && b > a && t[b].start == t[b - 1].end && t[b - 1].low.length == 1)) b--
        if (a > b) return ""
        // Keep a closing question mark or full stop only when it belongs to the text the person dictated.
        return text.substring(t[a].start, t[b].end).trim()
    }

    private val EDGE = setOf(",", ".", ":", ";", "-", "–", "—", "\"", "“", "”", "'", "‘", "’", "!", "|")

    /** Politeness and grammar that never change what a device command means. */
    val soft: Set<String> = """
        the a an please plz pls kindly hey hi hello ok okay tara dear just now quickly quick fast for me my mine our this that it
        can could would will you u i want wanna need to like lets let us go ahead so um uh hmm actually basically phone mobile device here there
        of on? is are be do does and then also again? right away some bit little up? thing
        arre arey abe oye bro dude acha accha haan zara jara yaar bhai na ji abhi jaldi se karo kar kardo karna karde karke karein do dena de dijiye dijie kijiye kijie hai hain ho jao
        mera meri mere apna apni ka ki ke ko par pe mein me main hi bhi wala wali toh to na aur
        , . ! ? ' " “ ” ‘ ’ ; : - – — … ( )
    """.trim().split(Regex("\\s+")).filterNot { it.length > 1 && it.endsWith("?") }.toSet()

    val negation = setOf("dont", "never", "mat", "nahi", "nahin", "wont", "cant", "shouldnt", "without", "except", "unless")
}
