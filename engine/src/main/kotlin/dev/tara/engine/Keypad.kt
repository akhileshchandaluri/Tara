package dev.tara.engine

/** Sums said aloud, pressed on whatever calculator is open: "three cross 9", "add 40 to the current answer", "clear all of the numbers". */
object Keypad {
    private val signs = mapOf(
        "+" to setOf("+", "plus", "add", "addition"), "-" to setOf("−", "-", "–", "minus", "subtract", "subtraction"), "*" to setOf("×", "x", "*", "✕", "multiply", "times", "multiplication", "multiplied by"),
        "/" to setOf("÷", "/", "divide", "division", "divided by"), "=" to setOf("=", "equals", "equal", "calculate", "calculation"), "%" to setOf("%", "percent", "percentage"), "." to setOf(".", ",", "point", "decimal", "decimal point", "dot"),
        "C" to setOf("c", "ac", "ca", "clear", "all clear", "clear all", "reset"), "<" to setOf("⌫", "backspace", "delete", "del", "erase"),
    )
    private val ops = mapOf("plus" to "+", "add" to "+", "added" to "+", "at" to "+", "minus" to "-", "subtract" to "-", "less" to "-", "times" to "*", "cross" to "*", "into" to "*", "multiply" to "*", "multiplied" to "*", "x" to "*", "star" to "*", "guna" to "*",
        "divide" to "/", "divided" to "/", "over" to "/", "slash" to "/", "percent" to "%", "percentage" to "%", "point" to ".", "dot" to ".", "equals" to "=", "equal" to "=")
    private val small = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' ').withIndex().associate { it.value to it.index } +
        "twenty thirty forty fifty sixty seventy eighty ninety".split(' ').withIndex().associate { it.value to (it.index + 2) * 10 }
    private val filler = "click tap press hit type enter put write on in the a an calculator calculate calculation and then please now to of it that this what is whats s how much give me show final current previous last answer result number numbers value by from with buttons button keys key all everything do kar karo me can you just ok okay yeah so get find out tell sum total i want".split(' ').toSet()
    private val clears = "clear reset wipe cancel remove delete erase".split(' ').toSet()

    /** The keys to press one after another, or null when this isn't a calculator or the words are about something else. */
    fun press(words: String, s: Scene): List<Node>? {
        val keys = s.nodes.filter { s.visible(it) && s.touchable(it).clickable && it.enabled && s.name(it).trim().length in 1..16 }.associateBy { s.name(it).trim().lowercase() }
        if ((0..9).any { "$it" !in keys } || s.offLimits() != null) return null
        fun key(k: String): Node? = keys[k] ?: signs[k]?.firstNotNullOfOrNull { keys[it] }
        if (key("=") == null || key("+") == null) return null
        // Names.plain would swallow the signs, and "3.5" has to stay one number.
        val t = Regex("\\d+(?:\\.\\d+)?|[a-z']+|[+\\-−×*x÷/=%]").findAll(words.lowercase().replace(",", "")).map { it.value }.toList(); if (t.isEmpty() || t.size > 24) return null
        if (t.any { it in clears } && t.none { it.first().isDigit() || it in small }) return if (t.all { it in clears || it in filler || it in setOf("digit", "digits", "one", "input", "screen") }) (if (t.any { it == "last" || it == "one" || it == "digit" }) key("<") ?: key("C") else key("C"))?.let(::listOf) else null
        val out = ArrayList<String>(); var n: Int? = null
        fun flush() { n?.let { v -> v.toString().forEach { out += "$it" } }; n = null }
        for (w in t) {
            val v = small[w]; val sign = ops[w] ?: signs.entries.firstOrNull { w.length == 1 && w in it.value }?.key
            when {
                w.first().isDigit() -> { flush(); w.forEach { out += "$it" } }
                v != null -> n = if (n == null) v else if (n!! > 0 && (n!! % 100 == 0 && v < 100 || n!! % 10 == 0 && v < 10)) n!! + v else { flush(); v }
                w == "hundred" -> n = (n ?: 1) * 100
                w == "thousand" -> n = (n ?: 1) * 1000
                w == "lakh" -> n = (n ?: 1) * 100_000
                // "Divided by" and "multiplied by" are one sign.
                sign != null -> { flush(); if (out.lastOrNull() !in setOf("+", "-", "*", "/") || sign !in setOf("+", "-", "*", "/")) out += sign }
                w in filler -> flush()
                else -> return null
            }
        }
        flush()
        if (out.none { it[0].isDigit() }) return null
        val sum = out.any { it in setOf("+", "-", "*", "/", "%") }
        if (!sum && t.none { it in setOf("tap", "press", "click", "type", "enter", "put", "write", "hit") }) return null
        if (sum && out.last() != "=" && out.last()[0].let { it.isDigit() || it == '%' }) out += "="
        return out.map { key(it) ?: return null }
    }
}
