package dev.tara.engine

/** Reads numbers written as digits, English words or Hindi words. */
object Numbers {
    private val ones = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen"
        .split(' ').withIndex().associate { it.value to it.index }
    private val tens = "twenty thirty forty fifty sixty seventy eighty ninety".split(' ').withIndex().associate { it.value to (it.index + 2) * 10 } +
        mapOf("fourty" to 40)

    private val hindi: Map<String, Int> = """
        ek 1|teen 3|chaar 4|char 4|paanch 5|panch 5|paach 5|chhe 6|chhah 6|chah 6|saat 7|aath 8|nau 9|das 10|dus 10|gyarah 11|gyara 11|barah 12|baarah 12
        terah 13|chaudah 14|pandrah 15|pandra 15|solah 16|satrah 17|atharah 18|athara 18|unnis 19|bees 20|ikkis 21|bais 22|teis 23|chaubis 24|pachees 25|pachis 25|pacchis 25
        chhabbis 26|sattais 27|atthais 28|untis 29|tees 30|iktis 31|battis 32|paintis 35|chhattis 36|chalis 40|chalees 40|bayalis 42|paintalis 45|pachas 50|pachaas 50
        pachpan 55|painsath 65|sattar 70|pachattar 75|pachhattar 75|assi 80|pachasi 85|nabbe 90|pachanve 95|sau 100
    """.trim().split('|', '\n').associate { val (w, n) = it.trim().split(' '); w to n.toInt() }

    /** Hindi numbers that are also common words. Only read as numbers when a unit follows. */
    private val shy = mapOf("do" to 2, "saath" to 60, "sath" to 60, "tera" to 13, "tis" to 30, "bis" to 20, "che" to 6, "a" to 1, "an" to 1, "couple" to 2)

    private val scales = mapOf(
        "hundred" to 100.0, "thousand" to 1e3, "hazaar" to 1e3, "hazar" to 1e3, "k" to 1e3, "lakh" to 1e5, "lakhs" to 1e5, "lac" to 1e5,
        "crore" to 1e7, "crores" to 1e7, "million" to 1e6, "billion" to 1e9
    )

    /** Digits with thousands separators in either the Indian or the western grouping. */
    private val grouped = Regex("""\d{1,3}(?:,\d{2,3})*,\d{3}(?:\.\d+)?""")

    fun digits(s: String): Double? = when {
        s.contains(':') -> null
        s.contains(',') -> if (grouped.matches(s)) s.replace(",", "").toDoubleOrNull() else null
        s.count { it == '.' } > 1 -> null
        else -> s.toDoubleOrNull()
    }

    /** [loose] also accepts words such as "do", for callers that see a unit next. */
    fun read(t: List<Token>, at: Int, loose: Boolean = false): Hit<Double>? {
        if (at >= t.size) return null
        var i = at
        val first = t[i]
        if (first.isNumber) {
            var v = digits(first.low) ?: return null
            i++
            if (i < t.size && t[i].raw in Words.fractions && first.raw !in Words.fractions) v += t[i++].low.toDouble()
            while (i < t.size && t[i].low in scales && !(t[i].low == "k" && t[i].start != t[i - 1].end)) v *= scales.getValue(t[i++].low)
            return half(t, i, v)
        }
        var total = 0.0
        var part = 0.0
        var seen = false
        var last = 0 // 1 after a unit, 2 after a ten, 3 after a scale
        while (i < t.size) {
            val w = t[i].low
            val one = ones[w]
            val ten = tens[w]
            val hin = hindi[w] ?: if (loose && !seen) shy[w] else null
            when {
                one != null && (last == 0 || last == 3 || (last == 2 && one in 1..9)) -> { part += one; last = 1 }
                ten != null && (last == 0 || last == 3) -> { part += ten; last = 2 }
                hin != null && (last == 0 || last == 3) -> { part += hin; last = 1 }
                w in scales && w != "k" && (seen || w != "hundred") -> {
                    val s = scales.getValue(w)
                    if (s == 100.0) part = maxOf(1.0, part) * 100 else { total += maxOf(1.0, part) * s; part = 0.0 }
                    last = 3
                }
                w == "and" && last == 3 && i + 1 < t.size && (t[i + 1].low in ones || t[i + 1].low in tens) -> { i++; continue }
                else -> break
            }
            seen = true
            i++
            if (hin != null && w != "sau") last = 1
            if (w == "sau") last = 3
        }
        if (!seen) return null
        var v = total + part
        if (i + 1 < t.size && t[i].low == "point") {
            val frac = StringBuilder()
            var j = i + 1
            while (j < t.size) {
                val d = ones[t[j].low]?.takeIf { it < 10 } ?: t[j].low.toIntOrNull()?.takeIf { it < 10 } ?: break
                frac.append(d); j++
            }
            if (frac.isNotEmpty()) { v += "0.$frac".toDouble(); i = j }
        }
        return half(t, i, v)
    }

    /** "two and a half", "two and a quarter". */
    private fun half(t: List<Token>, i: Int, v: Double): Hit<Double> {
        if (i + 2 < t.size && t[i].low == "and" && t[i + 1].low in setOf("a", "one")) {
            if (t[i + 2].low == "half") return Hit(v + 0.5, i + 3)
            if (t[i + 2].low == "quarter") return Hit(v + 0.25, i + 3)
        }
        if (i + 1 < t.size && t[i].low == "and" && t[i + 1].low == "half") return Hit(v + 0.5, i + 2)
        return Hit(v, i)
    }

    /** Hindi fractions said before a number: saade teen is 3.5, paune aath is 7.75, dedh is 1.5. */
    fun hindiFraction(t: List<Token>, at: Int): Hit<Double>? {
        val w = t.getOrNull(at)?.low ?: return null
        when (w) {
            "aadha", "aadhe", "adha", "adhe" -> return Hit(0.5, at + 1)
            "dedh", "dhed", "derh" -> return Hit(1.5, at + 1)
            "dhai", "adhai", "dhaai" -> return Hit(2.5, at + 1)
        }
        val shift = when (w) {
            "saade", "sadhe", "saadhe", "sade" -> 0.5
            "sava", "sawa" -> 0.25
            "paune", "pone", "pauna" -> -0.25
            else -> return null
        }
        val n = read(t, at + 1, loose = true) ?: return null
        return Hit(n.value + shift, n.end)
    }
}
