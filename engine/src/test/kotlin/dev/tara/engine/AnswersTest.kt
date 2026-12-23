package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class AnswersTest {
    private val india = ZoneId.of("Asia/Kolkata")
    private fun ask(s: String, now: LocalDateTime = Phone.now) = Answers.of(s, Words.split(s), now, india)
    private fun value(s: String) = (ask(s) as? Act.Answer)?.value

    @Test fun sums() {
        for ((s, want) in listOf(
            "2+2" to "4", "2 + 3 * 4" to "14", "(2+3)*4" to "20", "10-2-3" to "5", "2^3^2" to "512", "-5 + 3" to "−2", "5 - -3" to "8", "0.1 + 0.2" to "0.3", ".5 * 4" to "2", "1/3" to "0.3333333333", "7 mod 3" to "1", "10 % 3" to "1",
            "50% of 80" to "40", "200 + 10%" to "220", "200 - 10%" to "180", "10% + 5%" to "15%", "five plus six" to "11", "two hundred and five plus one" to "206", "9 squared" to "81", "3 cubed" to "27", "cube root of 27" to "3", "sin 30" to "0.5", "tan 45" to "1",
            "log 1000" to "3", "2 * pi" to "6.2831853072", "20!" to "2.4329 × 10^18", "1e" to null, "5 lakh / 2" to "2,50,000", "12,50,000 + 1" to "12,50,001", "double 45" to "90", "quarter of 80" to "20", "₹1200 + 18%" to "₹1,416", "2(3+4)" to "14", "what is 12 into 12" to "144",
            "how much is 15 percent of 640" to "96", "100 ÷ 8" to "12.5", "5 * (2 + 3" to "25", "3 × 3 = ?" to "9"
        )) assertEquals(s, want, value(s))
    }

    @Test fun notSums() {
        for (s in listOf("5", "five", "2 +", "* 3", "5 apples + 3", "square root of -4", "1.2.3 + 4", "a + b", "10 of 5", "3 4", "()", "hello + world")) assertNull(s, ask(s))
    }

    @Test fun units() {
        for ((s, want) in listOf(
            "10 km to miles" to "6.214 miles", "1 mile in km" to "1.609 kilometres", "6 feet in cm" to "182.88 centimetres", "5'7\" in cm" to "170.18 centimetres", "0 c in f" to "32°F", "-40 c to f" to "−40°F", "98.6 f to c" to "37°C", "300 k in c" to "26.9°C",
            "1 tola in grams" to "11.66 grams", "1 acre in sq ft" to "43,560 square feet", "2.5 hours in minutes" to "150 minutes", "a foot in inches" to "12 inches", "1 inch in cm" to "2.54 centimetres", "500 g in kg" to "0.5 kilograms", "how many ounces in a pound" to "16 ounces",
            "30 mpg in kmpl" to "12.75 kilometres per litre", "1 kwh in kcal" to "860.4 kilocalories", "2 kg 500 g in grams" to "2,500 grams"
        )) assertEquals(s, want, value(s))
        for (s in listOf("5 km in kg", "5 in in", "10 bananas in kg", "km in miles")) assertNull(s, ask(s))
    }

    @Test fun moneyNeedsTwoCurrencies() {
        assertEquals(Act.Convert(50.0, Money.USD, Money.INR), ask("50 dollars in rupees"))
        assertEquals(Act.Convert(1.0, Money.EUR, Money.INR), ask("euro rate"))
        assertEquals(Act.Convert(200_000.0, Money.INR, Money.USD), ask("2 lakh rupees in dollars"))
        assertEquals(Act.Convert(5.0, Money.GBP, Money.USD), ask("5 pounds to dollars"))
        assertNull(ask("50 dollars in dollars"))
        assertEquals("2.268 kilograms", value("5 pounds in kg"))
    }

    @Test fun clocksAroundTheWorld() {
        assertEquals(Act.Answer("New York time", "4:00 am", "10 h 30 min behind you."), ask("time in new york"))
        assertEquals("6:00 pm", value("what time is it in tokyo"))
        // Daylight saving is the zone's business, not a fixed offset.
        assertEquals("10:00 am", (ask("time in london", LocalDateTime.of(2026, 7, 1, 14, 30)) as Act.Answer).value)
        assertEquals("Yesterday there. 13 h 30 min behind you.", (ask("time in los angeles", LocalDateTime.of(2026, 12, 22, 9, 0)) as Act.Answer).detail)
        assertEquals("10:30 pm", value("5 pm london time"))
        assertEquals("12:00 pm", value("5 pm london time in new york"))
        assertNull(ask("time in atlantis"))
        assertNull(ask("time in a bottle"))
    }

    @Test fun dates() {
        for ((s, want) in listOf(
            "days until christmas" to "3 days", "how many days till 22 december" to "Today", "weeks until 5 january" to "2 weeks", "how many months until 22 march 2027" to "3 months", "what day is 29 february 2028" to "Tuesday", "what day was 15 august 1947" to "Friday",
            "100 days from today" to "1 April 2027", "what date is it in 2 weeks" to "5 January 2027", "how many days between 1 january and 1 february" to "31 days", "how old is someone born on 29 february 2004" to "22 years old", "is 2100 a leap year" to "No", "is 2000 a leap year" to "Yes"
        )) assertEquals(s, want, value(s))
        assertNull(ask("days until pigs fly"))
        assertNull(ask("born in the usa"))
    }

    @Test fun shopping() {
        for ((s, want) in listOf("30% off 2000" to "1,400", "15% tip on 850" to "977.50", "split 1000 between 3" to "333.33 each", "1000 split 4 ways" to "250 each", "45 is what percent of 60" to "75%", "emi for 10 lakh at 8.5% for 20 years" to "₹8,678 a month")) assertEquals(s, want, value(s))
    }
}
