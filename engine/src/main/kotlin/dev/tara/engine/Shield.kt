package dev.tara.engine

/**
 * What a model may see. Everything that leaves the phone goes through here first.
 *
 * Secrets are blacked out for good. Phone numbers, email addresses and the like are swapped for names such as
 * [phone-1], and swapped back on the phone when the answer returns, so a model can write "call [phone-1]"
 * without ever learning the number.
 */
class Shield {
    private val real = LinkedHashMap<String, String>()
    private val alias = HashMap<String, String>()
    var hidden = 0; private set

    fun hide(text: String): String {
        var s = text
        for ((find, word) in secrets) s = find.replace(s) { m -> if (word == CARD && !luhn(m.value.filter(Char::isDigit))) m.value else { hidden++; keep(m, word) } }
        for ((find, kind) in swaps) s = find.replace(s) { m -> if (kind == "phone" && m.value.count(Char::isDigit) !in 10..15) m.value else swap(m.value, kind) }
        return s
    }

    /** Puts the real numbers and addresses back into something a model wrote. */
    fun reveal(text: String): String = if (real.isEmpty()) text else NAME.replace(text) { m -> real[m.value.lowercase()] ?: m.value }

    private fun swap(value: String, kind: String): String {
        val key = if (kind == "phone") value.filter { it.isDigit() }.takeLast(10) else value.lowercase()
        return alias.getOrPut("$kind:$key") { "[$kind-${real.keys.count { it.startsWith("[$kind-") } + 1}]".also { real[it] = value } }
    }

    /** Leaves the words around a secret in place, so "Your OTP is 481920" still reads as a sentence. */
    private fun keep(m: MatchResult, word: String): String {
        val g = m.groups["secret"] ?: return word
        val from = g.range.first - m.range.first
        return m.value.substring(0, from) + word + m.value.substring(from + g.value.length)
    }

    companion object {
        private const val CODE = "[hidden code]"
        private const val CARD = "[hidden card]"
        private const val PASS = "[hidden password]"
        private const val KEY = "[hidden key]"
        private const val IDENTITY = "[hidden ID number]"
        private const val ACCOUNT = "[hidden account]"
        private val NAME = Regex("""\[(?:phone|email|upi)-\d{1,3}\]""", RegexOption.IGNORE_CASE)

        private const val ABOUT_CODE = """(?:otp|one[- ]?time (?:password|passcode|pin|code)|verification code|security code|login code|sign[- ]?in code|passcode|auth(?:entication)? code|2fa|\bpin\b|\bcvv\b|\bcvc\b|\bcode\b)"""

        private val secrets: List<Pair<Regex, String>> = listOf(
            Regex("""(?i)(?:password|passwd|pwd|passphrase)\s*(?:is|:|=|-)\s*(?<secret>\S{3,64})""") to PASS,
            Regex("""(?<secret>\b(?:sk|pk|rk|fai|ghp|gho|github_pat|xox[abp]|AIza|AKIA|glpat|hf)[-_]?[A-Za-z0-9_-]{16,})""") to KEY,
            Regex("""(?<secret>\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{5,})""") to KEY,
            Regex("""(?<!\d)(?<secret>\d(?:[ -]?\d){12,18})(?!\d)""") to CARD,
            // The code can sit after the words or before them: "OTP is 481920", "481920 is your OTP".
            Regex("""(?i)$ABOUT_CODE[^\d\n]{0,40}?(?<!\d)(?<secret>\d{3}[ -]\d{3}|\d{3,8})(?!\d)""") to CODE,
            Regex("""(?i)(?<![\d.,])(?<secret>\d{3}[ -]\d{3}|\d{4,8})(?![\d.,]?\d)(?=[^\d\n]{0,40}?$ABOUT_CODE)""") to CODE,
            Regex("""(?i)\bG-(?<secret>\d{6})\b""") to CODE,
            Regex("""(?i)(?:a/?c|account|acct)\s*(?:no\.?|number|num)?\s*[:.-]?\s*(?<secret>[xX*]*\d{4,18})""") to ACCOUNT,
            Regex("""(?i)(?:aadhaar|aadhar|uidai|uid)[^\d\n]{0,20}(?<secret>\d{4}[ -]?\d{4}[ -]?\d{4})(?!\d)""") to IDENTITY,
            Regex("""(?<secret>\b[A-Z]{5}\d{4}[A-Z]\b)""") to IDENTITY,
            Regex("""(?i)(?:passport|ssn|social security)[^\d\n]{0,20}(?<secret>[A-Z]?\d[\d -]{6,10}\d)""") to IDENTITY,
        )

        private val swaps: List<Pair<Regex, String>> = listOf(
            Regex("""(?i)\b[a-z0-9][a-z0-9._%+-]*@[a-z0-9-]+(?:\.[a-z0-9-]+)*\.[a-z]{2,}\b""") to "email",
            Regex("""(?i)\b[a-z0-9][a-z0-9._-]{1,}@(?:ok[a-z]+|ybl|ibl|axl|upi|paytm|apl|sbi|hdfcbank|icici|axisbank|kotak|yapl|waicici|pthdfc|ptsbi|ptaxis|ptyes)\b""") to "upi",
            Regex("""(?<![\w.])\+?\d(?:[ ()-]{0,2}\d){9,14}(?![\w])""") to "phone",
        )

        /** The check digit every payment card carries, so order numbers and phone numbers aren't mistaken for one. */
        fun luhn(d: String): Boolean {
            if (d.length !in 13..19) return false
            var sum = 0
            for (i in d.indices) { var v = d[d.length - 1 - i] - '0'; if (i % 2 == 1) { v *= 2; if (v > 9) v -= 9 }; sum += v }
            return sum % 10 == 0
        }
    }
}
