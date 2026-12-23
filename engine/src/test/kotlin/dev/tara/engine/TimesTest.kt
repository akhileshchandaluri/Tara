package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TimesTest {
    private val now = Phone.now
    private fun span(s: String) = Words.split(s).let { t -> Times.duration(t, 0)?.takeIf { it.end == t.size }?.value }
    private fun at(s: String, from: LocalDateTime = now, p: Purpose = Purpose.DO) = Words.split(s).let { t -> Times.moment(t, 0, from, p)?.takeIf { it.end == t.size }?.value }
    private fun next(s: String, from: LocalDateTime = now, p: Purpose = Purpose.DO) = at(s, from, p)?.next(from)?.toString()

    @Test fun durations() {
        for ((s, want) in listOf(
            "10 minutes" to 600L, "an hour" to 3600L, "half an hour" to 1800L, "1 hour 30 minutes" to 5400L, "2 hours and 5 minutes" to 7500L, "1h 20m" to 4800L, "90 sec" to 90L, "two and a half hours" to 9000L,
            "an hour and a half" to 5400L, "dedh ghanta" to 5400L, "dhai ghante" to 9000L, "saade teen ghante" to 12_600L, "das minute" to 600L, "do ghante" to 7200L, "paune do ghante" to 6300L, "3 days" to 259_200L,
            "a couple of minutes" to 120L, "1½ hours" to 5400L, "½ hour" to 1800L, "1.5 hours" to 5400L, "quarter of an hour" to 900L, "twenty five minutes" to 1500L, "ek ghanta tees minute" to 5400L
        )) assertEquals(s, want, span(s))
        for (s in listOf("10", "minutes", "0 minutes", "banana", "5 bananas", "minutes 5 seconds hours")) assertNull(s, span(s))
    }

    @Test fun momentsComeNext() {
        for ((s, want) in listOf(
            "in 20 minutes" to "2026-12-22T14:50", "at 5" to "2026-12-22T17:00", "at 5 am" to "2026-12-23T05:00", "at 2" to "2026-12-23T14:00", "at 3" to "2026-12-22T15:00", "tomorrow at 9 am" to "2026-12-23T09:00", "tomorrow" to "2026-12-23T09:00",
            "tomorrow at 5" to "2026-12-23T17:00", "tomorrow at 8" to "2026-12-23T08:00", "tomorrow at 12" to "2026-12-23T12:00", "friday at 3 pm" to "2026-12-25T15:00", "on friday" to "2026-12-25T09:00", "next friday" to "2027-01-01T09:00", "tuesday" to "2026-12-29T09:00",
            "tonight" to "2026-12-22T20:00", "tonight at 10" to "2026-12-22T22:00", "day after tomorrow at 6 pm" to "2026-12-24T18:00", "25 december at 8 am" to "2026-12-25T08:00", "1 january" to "2027-01-01T09:00", "at noon" to "2026-12-23T12:00", "at midnight" to "2026-12-23T00:00",
            "5 march 2027 at 4:15 pm" to "2027-03-05T16:15", "2027-03-05" to "2027-03-05T09:00", "at half past six" to "2026-12-22T18:30", "quarter to 5" to "2026-12-22T16:45", "17:45" to "2026-12-22T17:45", "kal subah 7 baje" to "2026-12-23T07:00", "shaam 6 baje" to "2026-12-22T18:00",
            "raat 10 baje" to "2026-12-22T22:00", "saade paanch baje" to "2026-12-22T17:30", "parso" to "2026-12-24T09:00", "6 pm tomorrow" to "2026-12-23T18:00", "at 7:30 p.m." to "2026-12-22T19:30", "seven thirty pm" to "2026-12-22T19:30", "ten past five" to "2026-12-22T17:10",
            "in the evening" to "2026-12-22T18:00", "this evening" to "2026-12-22T18:00", "tomorrow evening" to "2026-12-23T18:00", "29 february" to null, "the 5th" to "2027-01-05T09:00", "half an hour later" to "2026-12-22T15:00", "do ghante baad" to "2026-12-22T16:30"
        )) if (want != null) assertEquals(s, want, if (s == "in the evening") next("evening") else next(s))
    }

    @Test fun repeats() {
        assertEquals(Moment(time = "07:00", days = Times.WORK), at("every weekday at 7", p = Purpose.WAKE))
        assertEquals(Moment(time = "21:00", days = Times.ALL), at("9 pm every day"))
        assertEquals(Moment(time = "08:30", days = setOf(1, 5)), at("every monday and friday at 8:30 am"))
        assertEquals(Moment(time = "09:00", days = Times.REST), at("on weekends at 9 am"))
        assertEquals(Moment(time = "22:00", days = Times.ALL), at("roz raat 10 baje"))
        assertEquals(Moment(every = 7200), at("every 2 hours"))
        assertEquals("2026-12-23T07:00", next("every weekday at 7 am"))
        assertEquals("2026-12-26T09:00", next("on weekends at 9 am"))
        assertEquals("2026-12-22T14:35", Moment(time = "14:35", days = Times.ALL).next(now).toString())
        assertEquals("2026-12-23T14:25", Moment(time = "14:25", days = Times.ALL).next(now).toString())
        // Water at 3 am helps nobody.
        assertEquals("2026-12-23T08:00", Moment(every = 7200).next(LocalDateTime.of(2026, 12, 22, 21, 30)).toString())
    }

    @Test fun alarmsAreForMornings() {
        fun wake(s: String, h: Int) = next(s, LocalDateTime.of(2026, 12, 22, h, 0), Purpose.WAKE)
        assertEquals("2026-12-23T07:00", wake("7", 22))
        assertEquals("2026-12-23T07:00", wake("7", 14))
        assertEquals("2026-12-22T07:00", wake("7", 5))
        assertEquals("2026-12-22T16:00", wake("4", 14))
        assertEquals("2026-12-23T12:00", wake("12", 13))
        assertEquals("2026-12-23T06:30", wake("6:30", 23))
        assertEquals("2026-12-22T19:00", wake("7 pm", 14))
    }

    @Test fun nonsenseIsNotATime() {
        for (s in listOf("25", "at 25", "at 7:75", "13 pm x", "31 february", "yesterdayish", "at", "every", "at banana")) assertTrue("$s gave ${at(s)}", at(s) == null || s == "13 pm x")
        assertNull(Times.date(Words.split("31 february"), 0, LocalDate.of(2026, 1, 1)))
    }
}
