package dev.tara.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Who makes Tara. The app shows the same name on its About page. */
const val MAKER = "Akhilesh Chandaluri"

/** Questions the phone answers by itself: sums, units, money, dates and clocks around the world. */
object Answers {
    fun of(text: String, t: List<Token>, now: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): Act? {
        if (t.size > 32) return null
        talk(t)?.let { return it }
        val q = trim(t)
        if (q.isEmpty()) return null
        return money(q, t) ?: clocks(q, now, zone) ?: days(q, now) ?: shares(q) ?: units(q) ?: sum(q)
    }

    private fun phrases(s: String) = s.trim().split('|', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { it.split(' ') }.sortedByDescending { it.size }

    private val lead = phrases("""
        what is the|what is|whats the|whats|how much is|how much are|how much will|how much would|calculate|compute|evaluate|solve|work out|tell me|please|hey|ok|tara
        can you|could you|the value of|value of|so|and then|kitna hota hai|batao|answer|do
    """)
    private val tail = phrases("?|=|equals|equal to|equals to|please|kitna hota hai|kitna hai|kitna hoga|kitna|hota hai|hai|kya hai|.|is how much|is|in total|batao|bata|tara|be")

    private fun trim(t: List<Token>): List<Token> {
        var q = t
        var go = true
        while (go && q.isNotEmpty()) {
            go = false
            lead.firstOrNull { p -> q.size > p.size && p.indices.all { q[it].low == p[it] } }?.let { q = q.drop(it.size); go = true }
            tail.firstOrNull { p -> q.size > p.size && p.indices.all { q[q.size - p.size + it].low == p[it] } }?.let { q = q.dropLast(it.size); go = true }
        }
        return q
    }

    private fun List<Token>.lows() = map { it.low }
    private fun List<Token>.at(i: Int, vararg w: String) = w.indices.all { getOrNull(i + it)?.low == w[it] }

    // ---- Sums ----

    private class Value(val n: Double, val text: String, val percent: Boolean = false, val part: Boolean = false)

    /** A calculator that also knows words, percentages the way shops use them, and lakh and crore. */
    private class Sum(private val t: List<Token>) {
        private var i = 0
        private var steps = 0
        var rupees = false
        var zero = false

        private fun low(k: Int = 0) = t.getOrNull(i + k)?.low
        private fun take(vararg w: String): Boolean {
            if (!w.indices.all { low(it) == w[it] }) return false
            i += w.size
            return true
        }

        fun whole(): Value? = plus()?.takeIf { i == t.size && steps > 0 }

        private fun plus(): Value? {
            var a = times() ?: return null
            while (i < t.size) {
                val add = when {
                    take("+") || take("plus") || take("add") -> true
                    take("-") || take("−") || take("–") || take("minus") || take("less") -> false
                    else -> return a
                }
                val b = times() ?: return null
                steps++
                val by = if (b.percent && !a.percent) a.n * b.n / 100 else b.n
                a = Value(if (add) a.n + by else a.n - by, "${a.text} ${if (add) "+" else "−"} ${b.text}", a.percent && b.percent)
            }
            return a
        }

        private fun real(v: Value) = if (v.percent) v.n / 100 else v.n

        private fun times(): Value? {
            var a = power() ?: return null
            while (i < t.size) {
                val op = when {
                    take("*") || take("×") || take("x") || take("times") || take("into") || take("cross") || take("multiplied", "by") || take("multiply", "by") || take("guna") -> '×'
                    take("of") || take("ka") -> if (a.percent || a.part) 'o' else return null
                    take("/") || take("÷") || take("divided", "by") || take("divide", "by") || take("upon") || take("over") || take("by") -> '÷'
                    take("mod") || take("modulo") -> 'm'
                    low() == "(" -> '×'
                    a.percent && t[i].isNumber -> { a = Value(a.n, a.text.removeSuffix("%")); 'm' }
                    else -> return a
                }
                val b = power() ?: return null
                steps++
                if ((op == '÷' || op == 'm') && b.n == 0.0) zero = true
                val n = when (op) { '÷' -> real(a) / real(b); 'm' -> a.n % b.n; else -> real(a) * real(b) }
                a = Value(n, "${group(a)} ${when (op) { 'o' -> "of"; 'm' -> "mod"; else -> op.toString() }} ${group(b)}")
            }
            return a
        }

        /** Keeps the written sum honest: (2 + 3) × 4 must not be shown as 2 + 3 × 4. */
        private fun group(v: Value) = if (v.text.startsWith("(") || !(v.text.contains(" + ") || v.text.contains(" − "))) v.text else "(${v.text})"
        private fun tight(v: Value) = if (v.text.contains(' ')) "(${v.text})" else v.text

        private fun power(): Value? {
            var a = unary() ?: return null
            while (true) {
                val raw = t.getOrNull(i)?.raw
                a = when {
                    take("squared") || (raw == "²").also { if (it) i++ } -> Value(a.n * a.n, "${tight(a)}²")
                    take("cubed") || (raw == "³").also { if (it) i++ } -> Value(a.n * a.n * a.n, "${tight(a)}³")
                    take("!") || take("factorial") -> {
                        if (a.n < 0 || a.n > 170 || a.n != Math.floor(a.n)) return null
                        Value((1..a.n.toInt()).fold(1.0) { x, y -> x * y }, "${tight(a)}!")
                    }
                    take("^") || take("*", "*") || take("to", "the", "power", "of") || take("to", "the", "power") || take("raised", "to") || take("power") -> {
                        val b = power() ?: return null
                        steps++
                        return Value(a.n.pow(b.n), "${tight(a)}^${tight(b)}")
                    }
                    else -> return a
                }
                steps++
            }
        }

        private fun apply(name: String, f: (Double) -> Double): Value? {
            take("of")
            val v = unary() ?: return null
            steps++
            return Value(f(v.n), name + if (name.last().isLetter()) " ${tight(v)}" else tight(v)).takeIf { it.n.isFinite() }
        }

        private fun unary(): Value? {
            while (low() in setOf("the", "a") && t.size > i + 1) i++
            return when {
                take("-") || take("−") || take("–") || take("minus") || take("negative") -> unary()?.let { Value(-it.n, "−${it.text}", it.percent) }
                take("+") -> unary()
                take("square", "root") || take("sqrt") || take("under", "root") || take("root") || take("√") -> apply("√") { sqrt(it) }
                take("cube", "root") || take("cbrt") || take("∛") -> apply("∛") { cbrt(it) }
                take("square", "of") -> apply("square of") { it * it }
                take("cube", "of") -> apply("cube of") { it * it * it }
                take("double") || take("twice") -> apply("2 × ") { it * 2 }
                take("triple") || take("thrice") -> apply("3 × ") { it * 3 }
                take("sin") -> apply("sin") { sin(Math.toRadians(it)) }
                take("cos") -> apply("cos") { cos(Math.toRadians(it)) }
                take("tan") -> apply("tan") { tan(Math.toRadians(it)) }
                take("log") -> apply("log") { log10(it) }
                take("ln") -> apply("ln") { ln(it) }
                take("pi") || take("π") -> Value(Math.PI, "π")
                take("half") || take("aadha") -> Value(0.5, "½", part = true)
                take("quarter") -> Value(0.25, "¼", part = true)
                take("third") -> Value(1.0 / 3, "⅓", part = true)
                take("two", "thirds") -> Value(2.0 / 3, "⅔", part = true)
                take("three", "quarters") -> Value(0.75, "¾", part = true)
                take("(") -> plus()?.let { v -> if (take(")") || i == t.size) Value(v.n, "(${v.text})", v.percent) else null }
                else -> number()
            }
        }

        private fun number(): Value? {
            if (low() in RUPEES) { rupees = true; i++; if (low() == ".") i++ }
            val point = low() == "." && t.getOrNull(i + 1)?.isNumber == true && t[i].end == t[i + 1].start
            val h: Hit<Double> = if (point) Hit("0.${t[i + 1].low}".toDoubleOrNull() ?: return null, i + 2) else Numbers.read(t, i) ?: return null
            i = h.end
            if (low() in RUPEES) { rupees = true; i++ }
            if (take("percent")) {
                if (low() in setOf("gst", "tax", "tip", "vat")) i++
                return Value(h.value, "${Say.number(h.value)}%", percent = true)
            }
            return Value(h.value, Say.number(h.value))
        }

        private companion object { val RUPEES = setOf("₹", "rs", "rupees", "rupee", "inr") }
    }

    private fun sum(q: List<Token>): Act? {
        val s = Sum(q)
        val v = s.whole() ?: return null
        if (s.zero) return Act.Answer(v.text, "Undefined", "Nothing can be divided by zero.")
        if (!v.n.isFinite()) return Act.Answer(v.text, "Too big", "That number is beyond what a phone can write down.")
        val out = Say.number(v.n) + if (v.percent) "%" else ""
        return Act.Answer(v.text, if (s.rupees) "₹$out" else out)
    }

    // ---- Shares, discounts, tips and loans ----

    private fun shares(q: List<Token>): Act? {
        val w = q.lows()
        val text = w.joinToString(" ")
        fun nums(): List<Pair<Double, Boolean>>? {
            val out = ArrayList<Pair<Double, Boolean>>()
            var i = 0
            while (i < q.size) {
                val h = Numbers.read(q, i)
                if (h == null) { i++; continue }
                val pct = q.getOrNull(h.end)?.low == "percent"
                out += h.value to pct
                i = h.end + if (pct) 1 else 0
            }
            return out.ifEmpty { null }
        }
        val words = w.filter { x -> Numbers.read(listOf(Token(x, x, 0, x.length)), 0) == null }.toSet() - setOf(",", "?", "₹", "rs", "rupees", "a", "an", "the", "of", "on", "for", "at", "is", "in", "and")
        val n = nums() ?: return null

        // 45 is what percent of 60, what percent is 45 of 60, 45 out of 60 in percent
        if (("percent" in w || "percentage" in w) && n.size == 2 && n.none { it.second } && words.all { it in setOf("what", "percent", "percentage", "out", "as", "to") }) {
            val (a, b) = if (text.contains("percent of") && !text.contains("out of") && !text.contains("is what") && text.indexOf(" of ") < text.indexOfFirst { it.isDigit() }) n[0].first to n[1].first else n[0].first to n[1].first
            if (b == 0.0) return null
            return Act.Answer("${Say.number(a)} out of ${Say.number(b)}", "${Say.number(a / b * 100, 4)}%")
        }
        // 20% off 1499, 20 percent discount on 1499, 1499 with 20% off
        if (n.size == 2 && n.count { it.second } == 1 && ("off" in words || "discount" in words) && words.all { it in setOf("percent", "off", "discount", "with", "after", "less", "flat") }) {
            val pct = n.first { it.second }.first
            val base = n.first { !it.second }.first
            if (pct !in 0.0..100.0) return null
            val save = base * pct / 100
            return Act.Answer("${Say.number(pct)}% off ${Say.number(base)}", Say.number(base - save, 2, fixed = true), "You save ${Say.number(save, 2, fixed = true)}.")
        }
        // split 1800 between 4 [with 10% tip], 1800 split 4 ways
        if ("split" in words && words.all { it in setOf("split", "between", "among", "by", "ways", "way", "people", "friends", "persons", "with", "tip", "percent", "plus", "us", "bill", "to", "into", "equally", "including") }) {
            val plain = n.filter { !it.second }
            if (plain.size != 2) return null
            val tip = n.firstOrNull { it.second }?.first ?: 0.0
            val people = plain[1].first
            if (people < 1 || people != Math.floor(people) || people > 10_000) return null
            val total = plain[0].first * (1 + tip / 100)
            return Act.Answer("${Say.number(plain[0].first)} between ${Say.number(people)}" + if (tip > 0) " with a ${Say.number(tip)}% tip" else "",
                "${Say.number(total / people, 2, fixed = true)} each", if (tip > 0) "${Say.number(total, 2, fixed = true)} in total." else null)
        }
        // tip 10% on 1800, 18% gst on 1200
        if (n.size == 2 && n.count { it.second } == 1 && words.any { it in setOf("tip", "gst", "tax") } && words.all { it in setOf("tip", "gst", "tax", "percent", "add", "with", "to", "plus", "including") }) {
            val pct = n.first { it.second }.first
            val base = n.first { !it.second }.first
            val extra = base * pct / 100
            val name = if ("tip" in words) "tip" else if ("gst" in words) "GST" else "tax"
            return Act.Answer("${Say.number(base)} with ${Say.number(pct)}% $name", Say.number(base + extra, 2, fixed = true), "The $name is ${Say.number(extra, 2, fixed = true)}.")
        }
        // emi for 5 lakh at 9% for 3 years
        if ("emi" in words && words.all { it in setOf("emi", "loan", "percent", "interest", "rate", "years", "year", "months", "month", "yr", "yrs", "per", "annum", "with", "lakh", "lakhs", "crore") }) {
            val rate = n.firstOrNull { it.second }?.first ?: return null
            val plain = n.filter { !it.second }
            if (plain.size != 2) return null
            val months = plain[1].first * if (words.any { it.startsWith("month") }) 1 else 12
            if (months < 1 || months > 600 || rate < 0 || rate > 60) return null
            val p = plain[0].first
            val r = rate / 1200
            val emi = if (r == 0.0) p / months else p * r * (1 + r).pow(months) / ((1 + r).pow(months) - 1)
            return Act.Answer("EMI on ${Say.number(p)} at ${Say.number(rate)}% for ${Say.count(months.toLong(), "month")}", "₹${Say.number(emi, 0, fixed = true)} a month",
                "₹${Say.number(emi * months - p, 0, fixed = true)} of that is interest over the full term.")
        }
        return null
    }

    // ---- Units ----

    private class Measure(val kind: String, val symbol: String, val size: Double, val names: List<List<String>>) {
        val one = names.first().joinToString(" ")
        val many = names.getOrNull(1)?.joinToString(" ") ?: one
        fun short(n: Double) = if (symbol != one) symbol else if (abs(n) == 1.0) one else many
    }

    private val measures: List<Measure> = """
        length;km;1000;kilometre,kilometres,km,kms,kilometer,kilometers,k m
        length;m;1;metre,metres,m,meter,meters
        length;cm;0.01;centimetre,centimetres,cm,cms,centimeter,centimeters
        length;mm;0.001;millimetre,millimetres,mm,millimeter,millimeters
        length;mi;1609.344;mile,miles,mi
        length;yd;0.9144;yard,yards,yd,yds
        length;ft;0.3048;foot,feet,ft,fts,'
        length;in;0.0254;inch,inches,in,"
        length;nmi;1852;nautical mile,nautical miles
        length;ly;9.4607304725808e15;light year,light years
        mass;kg;1;kilogram,kilograms,kg,kgs,kilo,kilos
        mass;g;0.001;gram,grams,g,gm,gms
        mass;mg;0.000001;milligram,milligrams,mg
        mass;lb;0.45359237;pound,pounds,lb,lbs
        mass;oz;0.028349523125;ounce,ounces,oz
        mass;t;1000;tonne,tonnes,ton,tons,metric tons
        mass;st;6.35029318;stone,stones,st
        mass;tola;0.0116638038;tola,tolas
        mass;quintal;100;quintal,quintals
        volume;L;1;litre,litres,l,liter,liters,ltr
        volume;ml;0.001;millilitre,millilitres,ml,milliliter,milliliters
        volume;gal;3.785411784;gallon,gallons,gal
        volume;cup;0.2365882365;cup,cups
        volume;tbsp;0.01478676478125;tablespoon,tablespoons,tbsp
        volume;tsp;0.00492892159375;teaspoon,teaspoons,tsp
        volume;fl oz;0.0295735295625;fluid ounce,fluid ounces,fl oz
        volume;pt;0.473176473;pint,pints
        volume;m³;1000;cubic metre,cubic metres,cubic meter,cubic meters
        area;m²;1;square metre,square metres,sq m,square meter,square meters,sqm
        area;sq ft;0.09290304;square foot,square feet,sq ft,sqft,sq feet
        area;km²;1000000;square kilometre,square kilometres,sq km,square km
        area;acre;4046.8564224;acre,acres
        area;ha;10000;hectare,hectares,ha
        area;sq yd;0.83612736;square yard,square yards,sq yd,gaj
        area;sq mi;2589988.110336;square mile,square miles,sq mi
        area;cent;40.468564224;cent,cents
        area;guntha;101.17141056;guntha,gunthas,gunta,guntas
        speed;km/h;0.277777777777778;kilometre per hour,kilometres per hour,km / h,kmph,kph,kmh,km per hour,kilometers per hour,km / hr
        speed;mph;0.44704;mile per hour,miles per hour,mph
        speed;m/s;1;metre per second,metres per second,m / s,meters per second,mps
        speed;kn;0.514444444444444;knot,knots
        time;s;1;second,seconds,sec,secs,s
        time;min;60;minute,minutes,min,mins
        time;h;3600;hour,hours,hr,hrs,h
        time;day;86400;day,days
        time;week;604800;week,weeks
        time;month;2629746;month,months
        time;year;31556952;year,years,yr,yrs
        data;byte;1;byte,bytes
        data;KB;1000;kilobyte,kilobytes,kb
        data;MB;1000000;megabyte,megabytes,mb
        data;GB;1000000000;gigabyte,gigabytes,gb
        data;TB;1000000000000;terabyte,terabytes,tb
        data;Mbit;125000;megabit,megabits,mbit
        temp;°C;1;degree celsius,degrees celsius,celsius,c,centigrade,degree c,degrees c,° c
        temp;°F;1;degree fahrenheit,degrees fahrenheit,fahrenheit,f,degree f,degrees f,° f
        temp;K;1;kelvin,kelvins,k
        energy;kcal;4184;kilocalorie,kilocalories,kcal,calories,calorie
        energy;kJ;1000;kilojoule,kilojoules,kj
        energy;J;1;joule,joules
        energy;kWh;3600000;kilowatt hour,kilowatt hours,kwh,unit,units
        power;kW;1000;kilowatt,kilowatts,kw
        power;W;1;watt,watts,w
        power;hp;745.699871582;horsepower,horsepower,hp,bhp
        pressure;psi;6894.757293168;psi
        pressure;bar;100000;bar,bars
        pressure;atm;101325;atmosphere,atmospheres,atm
        pressure;kPa;1000;kilopascal,kilopascals,kpa
        fuel;km/L;1;kilometre per litre,kilometres per litre,kmpl,km / l,km per litre
        fuel;mpg;0.425143707430272;mile per gallon,miles per gallon,mpg
    """.trim().lines().map { row -> row.trim().split(';').let { (k, s, f, n) -> Measure(k, s, f.toDouble(), n.split(',').map { it.split(' ') }) } }

    private val measureNames = measures.flatMap { m -> m.names.map { it to m } }.sortedByDescending { it.first.size }
    private val into = setOf("to", "in", "into", "as", "=", "mein", "me", "equals", "is")

    private fun measuresAt(q: List<Token>, i: Int): List<Hit<Measure>> = measureNames.filter { (n, _) -> n.indices.all { q.getOrNull(i + it)?.low == n[it] } }.map { Hit(it.second, i + it.first.size) }

    private fun units(q0: List<Token>): Act? {
        var q = q0
        if (q.at(0, "convert") || q.at(0, "change")) q = q.drop(1)
        // how many cm in a foot, 5 kg mein kitne pounds
        if (q.at(0, "how", "many") || q.at(0, "how", "much") || q.at(0, "kitne")) {
            val skip = if (q[0].low == "how") 2 else 1
            for (target in measuresAt(q, skip)) {
                var j = target.end
                while (q.getOrNull(j)?.low in setOf("are", "is", "there")) j++
                if (q.getOrNull(j)?.low !in setOf("in", "make", "makes", "are")) continue
                amount(q, j + 1).firstOrNull { it.end == q.size && it.value.kind == target.value.kind }?.let { return convert(it.value, target.value) }
            }
        }
        for (a in amount(q, 0)) {
            var j = a.end
            if (q.getOrNull(j)?.low !in into) continue
            while (q.getOrNull(j)?.low in into || q.at(j, "how") || q.at(j, "many") || q.at(j, "kitne") || q.at(j, "kitna")) j++
            measuresAt(q, j).firstOrNull { it.end == q.size && it.value.kind == a.value.kind }?.let { return convert(a.value, it.value) }
        }
        return null
    }

    private class Amount(val kind: String, val base: Double, val text: String, val unit: Measure, val n: Double)

    /** One quantity, or several of the same kind such as 5 feet 7 inches. Every way of reading it is returned. */
    private fun amount(q: List<Token>, at: Int): List<Hit<Amount>> {
        val n = (if (q.getOrNull(at)?.low in setOf("a", "an")) Hit(1.0, at + 1) else null)
            ?: (if (q.getOrNull(at)?.low in setOf("-", "−", "minus")) Numbers.read(q, at + 1)?.let { Hit(-it.value, it.end) } else null)
            ?: Numbers.hindiFraction(q, at) ?: Numbers.read(q, at)
            ?: (if (q.at(at, "half", "a") || q.at(at, "half", "an")) Hit(0.5, at + 2) else null) ?: return emptyList()
        return measuresAt(q, n.end).flatMap { m ->
            val here = Amount(m.value.kind, n.value * m.value.size, "${Say.number(n.value)} ${m.value.short(n.value)}", m.value, n.value)
            val more = if (m.value.kind == "temp") emptyList() else amount(q, if (q.getOrNull(m.end)?.low == "and") m.end + 1 else m.end)
                .filter { it.value.kind == here.kind && it.value.unit.size < m.value.size }
                .map { Hit(Amount(here.kind, here.base + it.value.base, "${here.text} ${it.value.text}", it.value.unit, 0.0), it.end) }
            more + Hit(here, m.end)
        }
    }

    private fun convert(a: Amount, to: Measure): Act {
        if (a.kind == "temp") {
            val c = when (a.unit.symbol) { "°F" -> (a.n - 32) * 5 / 9; "K" -> a.n - 273.15; else -> a.n }
            val v = when (to.symbol) { "°F" -> c * 9 / 5 + 32; "K" -> c + 273.15; else -> c }
            return Act.Answer(a.text.replace(" °", "°"), "${Say.number(v, 1)}${if (to.symbol == "K") " K" else to.symbol}")
        }
        val v = a.base / to.size
        val name = if (abs(v) == 1.0) to.one else to.many
        // A person's height reads better as feet and inches.
        if (to.symbol == "ft" && a.base in 0.9..2.6 && a.unit.symbol != "in") {
            val inches = a.base / 0.0254
            val ft = (Math.round(inches * 10) / 10.0 / 12).toInt()
            return Act.Answer(a.text, "$ft ft ${Say.number(inches - ft * 12, 1)} in", "${Say.number(v, 3)} feet")
        }
        return Act.Answer(a.text, "${near(v)} $name")
    }

    /** Four meaningful figures, without hiding exact results such as 1,609.344. */
    private fun near(v: Double): String {
        if (v == 0.0) return "0"
        val exact = BigDecimal(v).round(MathContext(10, RoundingMode.HALF_UP)).stripTrailingZeros()
        if (exact.precision() <= 6 || exact.scale() <= 2) return Say.number(exact.toDouble(), 6)
        return Say.number(BigDecimal(v).round(MathContext(if (abs(v) >= 1000) 6 else 4, RoundingMode.HALF_UP)).toDouble(), 8)
    }

    // ---- Money ----

    private val currencies: List<Pair<List<String>, Money>> = """
        INR rupees,rupee,rs,inr,₹,indian rupees,indian rupee,rupaye,rupay
        USD dollars,dollar,usd,$,us dollars,us dollar,bucks,american dollars
        EUR euros,euro,eur,€
        GBP pounds,pound,gbp,£,british pounds,quid
        JPY yen,jpy,¥,japanese yen
        AUD aud,australian dollars,australian dollar
        CAD cad,canadian dollars,canadian dollar
        SGD sgd,singapore dollars,singapore dollar
        CHF chf,swiss francs,swiss franc,francs
        CNY cny,yuan,rmb,renminbi
        NZD nzd,new zealand dollars
        HKD hkd,hong kong dollars
        SEK sek,swedish kronor
        NOK nok,norwegian kroner
        DKK dkk,danish kroner
        KRW krw,won,korean won
        THB thb,baht,thai baht
        MYR myr,ringgit
        IDR idr,rupiah
        PHP php,philippine pesos
        ZAR zar,rand
        BRL brl,reais
        MXN mxn,mexican pesos
        TRY lira,turkish lira
        PLN pln,zloty
        ILS ils,shekels,shekel
    """.trim().lines().flatMap { row -> row.trim().split(' ', limit = 2).let { (c, n) -> n.split(',').map { it.split(' ') to Money.valueOf(c) } } }.sortedByDescending { it.first.size }

    private fun currency(q: List<Token>, i: Int): Hit<Money>? = currencies.firstOrNull { (n, _) -> n.indices.all { q.getOrNull(i + it)?.low == n[it] } }?.let { Hit(it.second, i + it.first.size) }

    private fun money(q0: List<Token>, t: List<Token>): Act? {
        var q = q0
        while (q.isNotEmpty() && q[0].low in setOf("convert", "change", "the", "exchange", "rate", "current", "of", "for", "todays")) q = q.drop(1)
        while (q.isNotEmpty() && q.last().low in setOf("rate", "exchange", "today", "now", "conversion", "rates", "price")) q = q.dropLast(1)
        if (q.isEmpty()) return null
        var i = 0
        var amount: Double? = null
        var from: Money? = null
        currency(q, 0)?.let { from = it.value; i = it.end }
        (if (q.getOrNull(i)?.low in setOf("a", "an", "one")) Hit(1.0, i + 1) else Numbers.read(q, i))?.let { amount = it.value; i = it.end }
        if (from == null) currency(q, i)?.let { from = it.value; i = it.end }
        val source = from ?: return null
        if (i == q.size) {
            // "how much is 50 dollars" and "dollar rate" mean at home
            val asked = t.at(0, "how", "much") || t.any { it.low == "rate" }
            return if (asked && source != Money.INR) Act.Convert(amount ?: 1.0, source, Money.INR) else null
        }
        while (q.getOrNull(i)?.low in into || q.getOrNull(i)?.low in setOf("how", "many", "much", "kitne", "kitna", "vs", "/", "-", "worth")) i++
        val to = currency(q, i) ?: return null
        if (to.end != q.size || to.value == source) return null
        val n = amount ?: 1.0
        return if (n > 0 && n < 1e13) Act.Convert(n, source, to.value) else null
    }

    // ---- Clocks around the world ----

    private val places: Map<String, String> = """
        Asia/Kolkata=india,ist,delhi,new delhi,mumbai,bangalore,bengaluru,chennai,kolkata,hyderabad,pune
        America/New_York=new york,nyc,est,edt,boston,washington,miami,atlanta,toronto,us east coast,eastern time,et
        America/Chicago=chicago,texas,dallas,houston,austin,cst,central time
        America/Denver=denver,mountain time
        America/Los_Angeles=los angeles,la,san francisco,sf,california,seattle,pst,pdt,silicon valley,las vegas,pacific time,pt
        Europe/London=london,uk,england,britain,united kingdom,gmt,bst,scotland,manchester,edinburgh
        Europe/Dublin=dublin,ireland
        Europe/Paris=paris,france
        Europe/Berlin=berlin,germany,munich,frankfurt,cet
        Europe/Madrid=madrid,spain,barcelona
        Europe/Rome=rome,italy,milan
        Europe/Amsterdam=amsterdam,netherlands,holland
        Europe/Zurich=zurich,switzerland,geneva
        Europe/Stockholm=stockholm,sweden
        Europe/Oslo=oslo,norway
        Europe/Copenhagen=copenhagen,denmark
        Europe/Helsinki=helsinki,finland
        Europe/Vienna=vienna,austria
        Europe/Brussels=brussels,belgium
        Europe/Warsaw=warsaw,poland
        Europe/Lisbon=lisbon,portugal
        Europe/Athens=athens,greece
        Europe/Moscow=moscow,russia
        Europe/Kiev=kyiv,ukraine
        Europe/Istanbul=istanbul,turkey
        Asia/Dubai=dubai,uae,abu dhabi
        Asia/Riyadh=riyadh,saudi arabia,saudi,jeddah
        Asia/Qatar=qatar,doha
        Asia/Kuwait=kuwait
        Asia/Muscat=muscat,oman
        Asia/Tehran=tehran,iran
        Asia/Jerusalem=jerusalem,tel aviv,israel
        Africa/Cairo=cairo,egypt
        Africa/Lagos=lagos,nigeria
        Africa/Nairobi=nairobi,kenya
        Africa/Johannesburg=johannesburg,south africa,cape town
        Asia/Karachi=karachi,pakistan,lahore,islamabad
        Asia/Dhaka=dhaka,bangladesh
        Asia/Kathmandu=kathmandu,nepal
        Asia/Colombo=colombo,sri lanka
        Asia/Bangkok=bangkok,thailand
        Asia/Ho_Chi_Minh=vietnam,ho chi minh city,hanoi
        Asia/Singapore=singapore,sgt
        Asia/Kuala_Lumpur=kuala lumpur,malaysia
        Asia/Jakarta=jakarta,indonesia
        Asia/Makassar=bali
        Asia/Manila=manila,philippines
        Asia/Hong_Kong=hong kong
        Asia/Shanghai=china,beijing,shanghai
        Asia/Taipei=taipei,taiwan
        Asia/Tokyo=tokyo,japan,jst,osaka,kyoto
        Asia/Seoul=seoul,korea,south korea
        Australia/Sydney=sydney,melbourne,canberra,aest
        Australia/Brisbane=brisbane
        Australia/Perth=perth
        Australia/Adelaide=adelaide
        Pacific/Auckland=auckland,new zealand,wellington
        America/Sao_Paulo=sao paulo,brazil,rio de janeiro,rio
        America/Argentina/Buenos_Aires=buenos aires,argentina
        America/Mexico_City=mexico city,mexico
        America/Vancouver=vancouver
        Pacific/Honolulu=hawaii,honolulu
        UTC=utc,zulu,gmt+0
    """.trim().lines().flatMap { row -> row.trim().split('=').let { (z, n) -> n.split(',').map { it to z } } }.toMap()
    private val short = setOf("ist", "est", "edt", "pst", "pdt", "cst", "gmt", "bst", "cet", "jst", "sgt", "aest", "utc", "uk", "uae", "nyc", "sf", "la", "et", "pt")

    private fun placeName(s: String) = if (s in short) s.uppercase(Locale.ROOT) else s.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

    private fun zoneAt(q: List<Token>, i: Int): Hit<String>? {
        for (n in 4 downTo 1) if (i + n <= q.size) q.subList(i, i + n).joinToString(" ") { it.low }.let { if (it in places) return Hit(it, i + n) }
        return null
    }

    private fun apart(minutes: Int): String {
        val m = abs(minutes)
        val size = listOfNotNull((m / 60).takeIf { it > 0 }?.let { "$it h" }, (m % 60).takeIf { it > 0 }?.let { "$it min" }).joinToString(" ")
        return if (minutes == 0) "Same time as you" else "$size ${if (minutes > 0) "ahead of" else "behind"} you"
    }

    private fun clocks(q: List<Token>, now: LocalDateTime, zone: ZoneId): Act? {
        val w = q.lows()
        val filler = setOf("what", "whats", "is", "it", "the", "time", "current", "local", "now", "right", "in", "at", "tell", "me", "show", "kitne", "baje", "hain", "hai", "mein", "kya", "ho", "raha", "clock", "?")
        if (w.any { it == "time" || it == "baje" }) {
            val rest = q.dropWhile { it.low in filler }.dropLastWhile { it.low in filler }
            val z = if (rest.isEmpty()) null else zoneAt(rest, 0)?.takeIf { it.end == rest.size }
            if (z != null) {
                val there = now.atZone(zone).withZoneSameInstant(ZoneId.of(places.getValue(z.value)))
                val shift = (there.offset.totalSeconds - now.atZone(zone).offset.totalSeconds) / 60
                val day = when (there.toLocalDate()) { now.toLocalDate() -> ""; now.toLocalDate().plusDays(1) -> "Tomorrow there. "; else -> "Yesterday there. " }
                return Act.Answer("${placeName(z.value)} time", Say.time(there.toLocalTime()), day + apart(shift) + ".")
            }
        }
        // 5 pm london in ist, 9 am pst to my time
        val c = Times.clock(q, 0) ?: return null
        var i = c.end
        if (q.getOrNull(i)?.low == "in") i++
        val a = zoneAt(q, i) ?: return null
        i = a.end
        if (q.getOrNull(i)?.low == "time") i++
        val b = if (i == q.size) null else {
            if (q[i].low !in into) return null
            i++
            val z = zoneAt(q, i)
            if (z != null) { i = z.end; if (q.getOrNull(i)?.low == "time") i++; if (i != q.size) return null; z.value }
            else if (q.drop(i).all { it.low in setOf("my", "time", "local", "here", "our") }) null else return null
        }
        val from = ZoneId.of(places.getValue(a.value))
        val to = b?.let { ZoneId.of(places.getValue(it)) } ?: zone
        val time = Times.settle(c.value, now, null, Purpose.DO)
        val there = now.atZone(zone).withZoneSameInstant(from).toLocalDate().atTime(time).atZone(from)
        val here = there.withZoneSameInstant(to)
        val day = when (ChronoUnit.DAYS.between(there.toLocalDate(), here.toLocalDate())) { 0L -> null; 1L -> "The next day"; else -> "The day before" }
        return Act.Answer("${Say.time(time)} in ${placeName(a.value)}", Say.time(here.toLocalTime()), listOfNotNull(day, if (b == null) "Your time" else if (b in short) "In ${placeName(b)}" else "${placeName(b)} time").joinToString(". ") + ".")
    }

    // ---- Dates ----

    private val holidays = mapOf(
        "christmas" to (12 to 25), "xmas" to (12 to 25), "christmas eve" to (12 to 24), "new year" to (1 to 1), "new years" to (1 to 1), "new years day" to (1 to 1),
        "new years eve" to (12 to 31), "valentines day" to (2 to 14), "valentines" to (2 to 14), "halloween" to (10 to 31), "independence day" to (8 to 15), "republic day" to (1 to 26),
        "gandhi jayanti" to (10 to 2), "teachers day" to (9 to 5), "childrens day" to (11 to 14), "womens day" to (3 to 8), "kannada rajyotsava" to (11 to 1)
    )

    private fun dayAt(q: List<Token>, i: Int, today: LocalDate): Hit<LocalDate>? {
        Times.date(q, i, today)?.let { return it }
        for (n in 3 downTo 1) if (i + n <= q.size) holidays[q.subList(i, i + n).joinToString(" ") { it.low }]?.let { (m, d) ->
            val here = LocalDate.of(today.year, m, d)
            return Hit(if (here.isBefore(today)) here.plusYears(1) else here, i + n)
        }
        return null
    }

    private fun days(q: List<Token>, now: LocalDateTime): Act? {
        val today = now.toLocalDate()
        val w = q.lows()
        fun end(h: Hit<LocalDate>?, vararg extra: String) = h?.takeIf { x -> q.drop(x.end).all { it.low in extra || it.low == "?" } }?.value

        // how many days until 25 december, days to new year, weeks till march 5
        val lead = when { q.at(0, "how", "many") -> 2; q.at(0, "how", "long") -> 1; q.at(0, "kitne") -> 1; else -> 0 }
        val unit = w.getOrNull(lead)
        val left = lead + 1 + w.drop(lead + 1).takeWhile { it in setOf("left", "are", "there", "is", "it", "to", "go", "more", "remaining") }.size
        if (unit in setOf("days", "weeks", "months", "sleeps", "day", "long")) {
            val at = if (w.getOrNull(left) in setOf("until", "till", "til", "before", "for", "in")) left + 1 else if (w.getOrNull(left - 1) == "to") left else -1
            if (at > 0) {
                if (q.at(at - 1, "in") || q.at(left, "in")) when (w.drop(at).filter { it != "this" && it != "the" }.joinToString(" ")) {
                    "year" -> return Act.Answer("Days left this year", Say.count(ChronoUnit.DAYS.between(today, LocalDate.of(today.year, 12, 31)), "day"))
                    "month" -> return Act.Answer("Days left this month", Say.count((today.lengthOfMonth() - today.dayOfMonth).toLong(), "day"))
                }
                end(dayAt(q, at, today))?.let { d ->
                    val n = ChronoUnit.DAYS.between(today, d)
                    if (n < 0) return null
                    val value = when {
                        n == 0L -> "Today"
                        unit == "weeks" -> if (n % 7 == 0L) Say.count(n / 7, "week") else "${Say.count(n / 7, "week")}, ${Say.count(n % 7, "day")}"
                        unit == "months" -> Period.between(today, d).let { p -> listOfNotNull((p.toTotalMonths()).takeIf { it > 0 }?.let { Say.count(it, "month") }, p.days.takeIf { it > 0 }?.let { Say.count(it.toLong(), "day") }).joinToString(", ") }
                        else -> Say.count(n, "day")
                    }
                    return Act.Answer("Until ${Say.day(d, today, full = true)}", value, d.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)))
                }
            }
        }
        // how many days between 5 march and 20 april
        if (q.at(lead, "days", "between") || q.at(lead, "days", "from") || q.at(0, "difference", "between")) {
            val a = Times.date(q, lead + 2, today) ?: return null
            if (w.getOrNull(a.end) in setOf("and", "to", "till", "until")) end(Times.date(q, a.end + 1, today))?.let { b ->
                val n = abs(ChronoUnit.DAYS.between(a.value, b))
                return Act.Answer("${Say.day(a.value, null, full = true)} to ${Say.day(b, null, full = true)}", Say.count(n, "day"), if (n >= 14) "${Say.count(n / 7, "week")}${if (n % 7 > 0) " and ${Say.count(n % 7, "day")}" else ""}" else null)
            }
        }
        // what day is 15 august, which day was 26 january 2001
        if (w.firstOrNull() in setOf("day", "what", "which") || q.at(0, "the", "day")) {
            val at = w.indexOfFirst { it in setOf("is", "was", "on", "will", "of") }.takeIf { it in 1..4 && "day" in w.take(it) }
            if (at != null) {
                var j = at + 1
                while (w.getOrNull(j) in setOf("it", "be", "on", "the") && !(w[j] == "the" && Times.date(q, j, today) != null)) j++
                end(dayAt(q, j, today), "be", "fall", "on")?.let { d ->
                    return Act.Answer(Say.day(d, null, full = true), d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH), if (d.isAfter(today)) "${Say.count(ChronoUnit.DAYS.between(today, d), "day")} from now." else null)
                }
            }
        }
        // date 90 days from now, 3 weeks from today, what date is it in 45 days
        run {
            var j = 0
            while (w.getOrNull(j) in setOf("what", "date", "day", "is", "it", "will", "be", "the", "in", "after")) j++
            val d = Times.duration(q, j) ?: return@run
            val rest = w.drop(d.end)
            val asked = j > 0 && w.take(j).any { it == "date" || it == "day" }
            val whole = d.value % 86_400 == 0L
            if (whole && (rest == listOf("from", "now") || rest == listOf("from", "today") || (asked && rest.isEmpty()))) {
                val day = today.plusDays(d.value / 86_400)
                return Act.Answer("${Say.count(d.value / 86_400, "day")} from today", day.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)), day.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)))
            }
            if (whole && (rest == listOf("ago") || rest == listOf("before", "today"))) {
                val day = today.minusDays(d.value / 86_400)
                return Act.Answer("${Say.count(d.value / 86_400, "day")} ago", day.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)), day.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)))
            }
        }
        // how old is someone born on 12 march 2005
        val born = w.indexOf("born")
        if (born >= 0 && w.take(born).all { it in setOf("how", "old", "am", "is", "i", "if", "was", "someone", "a", "person", "age", "of", "my", "he", "she", "they", "who", "were") }) {
            var j = born + 1
            while (w.getOrNull(j) in setOf("on", "in")) j++
            val d = end(Times.date(q, j, today))
            if (d != null && !d.isAfter(today) && q.drop(j).any { it.low.length == 4 && it.isNumber }) {
                val p = Period.between(d, today)
                val next = d.plusYears(p.years + 1L)
                return Act.Answer("Born ${d.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))}", "${p.years} years old", "Next birthday in ${Say.count(ChronoUnit.DAYS.between(today, next), "day")}.")
            }
        }
        if (w.joinToString(" ") in setOf("week number", "week number is it", "what week is it", "which week is it", "week is it", "what week of the year is it")) return Act.Answer("Week number", "Week ${today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}")
        if (w.lastOrNull() == "year" && "leap" in w) q.firstOrNull { it.isNumber && it.low.length == 4 }?.low?.toIntOrNull()?.let { y ->
            return Act.Answer("Is $y a leap year?", if (LocalDate.of(y, 1, 1).isLeapYear) "Yes" else "No", if (LocalDate.of(y, 1, 1).isLeapYear) "February $y has 29 days." else null)
        }
        return null
    }

    // ---- Small talk ----

    private fun talk(t: List<Token>): Act? {
        val s = t.filter { it.low.any(Char::isLetterOrDigit) && it.low != "tara" }.joinToString(" ") { it.low }
        val said = when (s) {
            "" -> if (t.any { it.low == "tara" }) "Yes?" to "Say what you need, or tap Help for ideas." else return null
            "hi", "hello", "hey", "hii", "helo", "namaste", "namaskar", "yo", "hi there", "hello there", "hey there", "good morning", "good evening", "good afternoon" -> "Hello." to "Say what you need, or tap Help for ideas."
            "thanks", "thank you", "thx", "ty", "shukriya", "dhanyavaad", "dhanyavad", "thanks a lot", "thank you so much", "great thanks", "ok thanks" -> "Any time." to null
            "who are you", "what are you", "whats your name", "what is your name", "tum kaun ho", "aap kaun ho", "kaun ho tum" -> "I'm Tara." to "I live on this phone and get things done on it."
            "who made you", "who created you", "who built you", "who developed you", "who designed you", "who is your maker", "who is your creator", "who is your developer", "whos your maker", "tumhe kisne banaya", "aapko kisne banaya" -> "$MAKER made me." to "My code is open, so everyone can read and improve it."
            "how are you", "how are you doing", "kaise ho", "kaisi ho", "kya haal hai" -> "Awake and ready." to null
            "good night", "goodnight", "shubh ratri" -> "Good night." to "Try \"wind down\" to dim the phone and silence it."
            "are you there", "you there" -> "Right here." to null
            else -> return null
        }
        return Act.Answer(t.joinToString(" ") { it.raw }.trim(), said.first, said.second)
    }
}
