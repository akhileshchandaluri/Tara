package dev.tara.engine

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All papers here are made up. */
class LeafletTest {
    private val now = LocalDateTime.of(2026, 12, 25, 16, 0)
    private fun read(t: String) = Leaflet.read(Leaflet.lines(t.trimIndent()), now)
    private fun ask(s: String) = Leaflet.asked(s, now)!!
    private val bill = read("""
        NAMMA POWER COMPANY LIMITED
        Electricity Bill                          Bill No: 8841207
        Consumer No: 4417729                      Bill Date: 20/12/2026
        Units consumed: 212
        Energy charges                 1,010.40
        Tax                              229.60
        Total Amount Payable                      Due Date
        ₹ 1,240.00                                08/01/2027
        Please pay before the due date. Late fee after that: Rs 50
    """)

    @Test fun findsTheLastDayOfABill() {
        assertEquals(Leaflet.Kind.BILL, bill.kind); assertEquals(LocalDate.of(2027, 1, 8), bill.items.single().date); assertEquals(1240.0, bill.amount!!, .01); assertEquals("electricity bill", bill.items.single().what); assertEquals("Namma Power Company Limited", bill.from)
        val r = Leaflet.plan(bill, ask("read this electricity bill and remind me two days before its due date"), now).single() as Act.Remind
        assertEquals("Pay the electricity bill, ₹1,240, due 8 January", r.text); assertEquals("2027-01-06", r.at.date); assertEquals("09:00", r.at.time); assertTrue(!r.ring)
    }
    @Test fun readsBillsOfAllKinds() {
        for ((t, d, a) in listOf(Triple("SwiftNet Broadband\nInvoice\nAmount due: Rs. 799\nPay by 3 Jan 2027", LocalDate.of(2027, 1, 3), 799.0), Triple("City Water Board\nWater bill\nBill date 10-12-2026\nLast date for payment 31-12-2026\nNet payable 312.50", LocalDate.of(2026, 12, 31), 312.5),
            Triple("Statement of your card\nTotal amount due  12,480.75\nMinimum amount due  624.00\nPayment due date  January 5, 2027", LocalDate.of(2027, 1, 5), 12480.75))) { val s = read(t); assertEquals(t, Leaflet.Kind.BILL, s.kind); assertEquals(t, d, s.items.single().date); assertEquals(t, a, s.amount!!, .01) }
    }

    @Test fun readsAnExamTimetable() {
        val s = read("""
            GREEN VALLEY COLLEGE
            Fifth semester examination time table
            Date            Day         Time                    Subject                        Code
            04-01-2027      Monday      10:00 AM - 1:00 PM      Database Systems               21CS53
            06-01-2027      Wednesday   10:00 AM - 1:00 PM      Computer Networks              21CS52
            08-01-2027      Friday      2:00 PM - 5:00 PM       Automata Theory                21CS54
        """)
        assertEquals(Leaflet.Kind.TABLE, s.kind); assertEquals(listOf("Database Systems", "Computer Networks", "Automata Theory"), s.items.map { it.what }); assertEquals(LocalTime.of(14, 0), s.items[2].time); assertEquals(LocalTime.of(17, 0), s.items[2].until)
        val a = Leaflet.plan(s, ask("read my exam timetable and set alarms an hour before each"), now).map { it as Act.Remind }; assertEquals(3, a.size); assertTrue(a.all { it.ring }); assertEquals("2027-01-04", a[0].at.date); assertEquals("09:00", a[0].at.time); assertEquals("13:00", a[2].at.time)
        val e = Leaflet.plan(s, ask("add these exams to my calendar"), now).map { it as Act.Event }; assertEquals("Computer Networks", e[1].title); assertEquals("10:00", e[1].at!!.time)
    }
    /** One time for all of them, a date only once for two papers, and a name that needs two lines. */
    @Test fun readsTablesThatArentTidy() {
        val s = read("""
            Date sheet
            Time: 9.30 to 12.30
            12 Jan 2027      Mathematics
            14 Jan 2027      Physics and
                             Chemistry
            16 Jan 2027      English
        """)
        assertEquals(listOf("Mathematics", "Physics and Chemistry", "English"), s.items.map { it.what }); assertTrue(s.items.all { it.time == LocalTime.of(9, 30) && it.until == LocalTime.of(12, 30) })
    }
    @Test fun aNoteBelowTheTableIsNoExam() {
        fun row(y: Int, vararg c: Triple<Int, Int, String>) = c.map { (l, r, t) -> Painted(t, Box(l, y, r, y + 40), .95f) }
        val head = row(100, Triple(92, 700, "End Semester Examination")) + row(300, Triple(92, 160, "Date"), Triple(330, 400, "Time"), Triple(680, 790, "Subject"), Triple(1050, 1130, "Room"))
        val rows = listOf("05 Jan 2027" to "Operating Systems", "07 Jan 2027" to "Computer Networks", "09 Jan 2027" to "Linear Algebra").flatMapIndexed { i, (d, x) -> row(400 + i * 110, Triple(92, 270, d), Triple(330, 610, "10:00 AM - 1:00 PM"), Triple(680, 960, x), Triple(1050, 1130, "A-204")) }
        val note = row(780, Triple(92, 560, "Bring your ID card and hall ticket.")) + row(840, Triple(92, 390, "Doors close at 9:45 AM."))
        assertEquals(listOf("Operating Systems", "Computer Networks", "Linear Algebra"), Leaflet.read(head + rows + note, now)!!.items.map { it.what })
        // A second exam on the same day stands in the same column, and the day isn't written again.
        val two = Leaflet.read(head + rows + row(730, Triple(330, 610, "2:30 PM - 5:30 PM"), Triple(680, 960, "Machine Learning")) + note, now)!!.items; assertEquals(4, two.size); assertEquals("Machine Learning" to rows.size.let { java.time.LocalDate.of(2027, 1, 9) }, two.last().let { it.what to it.date })
    }
    @Test fun readsAWholeWeek() {
        val s = read("""
            Class timetable
            Day         9:00 - 10:00    10:00 - 11:00   11:30 - 12:30   2:00 - 3:00
            Monday      DBMS            Networks        Break           Lab
            Tuesday     Automata        DBMS            Networks        Lunch
            Wednesday   Networks        Free            DBMS            Lab
            Thursday    DBMS            Automata        Networks        Sports
            Friday      Automata        Networks        DBMS            Lab
        """)
        assertEquals(Leaflet.Kind.WEEK, s.kind); assertEquals(17, s.items.size); val wed = s.items.filter { it.day == 3 }; assertEquals(listOf("Networks", "DBMS", "Lab"), wed.map { it.what }); assertEquals(LocalTime.of(11, 30), wed[1].time); assertEquals(LocalTime.of(14, 0), wed[2].time)
        val a = Leaflet.plan(s, ask("read this timetable and set alarms"), now).map { it as Act.Remind }; assertEquals(5, a.size); assertEquals("08:00", a[0].at.time); assertEquals(setOf(1), a[0].at.days)
        assertEquals(17, Leaflet.plan(s, ask("remind me before every class in this timetable"), now).size)
    }
    @Test fun readsAnInvitation() {
        val s = read("""
            You are invited
            Kiran and Asha's House Warming
            Sunday, 17 January 2027
            11:00 am onwards
            Venue: 14 Lake View Road, Mysuru
        """)
        val i = s.items.single(); assertEquals(Leaflet.Kind.INVITE, s.kind); assertEquals(LocalDate.of(2027, 1, 17), i.date); assertEquals(LocalTime.of(11, 0), i.time); assertEquals("14 Lake View Road, Mysuru", i.place); assertTrue(i.what, "House Warming" in i.what)
    }
    @Test fun knowsWhenAPaperIsMeant() {
        for (s in listOf("read this electricity bill and remind me two days before its due date", "when is this bill due", "add these exam dates to my calendar", "set alarms for my exam timetable", "scan this invitation", "read my downloaded pdf timetable and set alarms accordingly", "remind me before this bill is due", "put this invitation in my calendar")) assertNotNull(s, Leaflet.asked(s, now))
        for (s in listOf("remind me to pay this two days before", "remind me two days before", "add all of these to my calendar", "set alarms for them", "put it in my calendar", "set alarms", "remind me a day before each", "set an alarm an hour before every exam", "remind me to study two days before each")) assertTrue(s, Leaflet.after(s, now) != null)
        for (s in listOf("remind me to call mom tomorrow at 9", "remind me to pay this tomorrow at 9", "open my calendar", "set an alarm for 7", "remind me in ten minutes", "turn on the torch", "what is this", "every morning if it rains remind me to take an umbrella", "remind me every day to drink water", "remind me to call mom two days before diwali", "if it rains tomorrow remind me to take an umbrella", "when I plug in turn off the alarm")) assertNull(s, Leaflet.after(s, now))
        for (s in listOf("pay my electricity bill", "remind me to pay the electricity bill tomorrow at 9", "open my calendar", "what's on my calendar", "set an alarm for 7", "read this chat", "download the pdf", "remind me about the exam on monday", "read my notifications")) assertNull(s, Leaflet.asked(s, now))
        assertEquals(2880L, ask("read this bill and remind me two days before its due date").lead); assertEquals(30L, ask("set alarms for these exams 30 minutes before").lead); assertEquals(LocalDate.of(2026, 12, 26), ask("read tomorrow's exam timetable in my downloaded pdf and set alarms").only)
    }
    /** What is over needs no alarm, and a bill that is due tomorrow can't be mentioned two days before. */
    @Test fun looksAhead() {
        val s = read("Exam time table\n10-12-2026  10:00 AM  History\n28-12-2026  10:00 AM  Geography\n30-12-2026  10:00 AM  Civics"); assertEquals(listOf("Geography", "Civics"), Leaflet.plan(s, ask("set alarms for these exams"), now).map { (it as Act.Remind).text.substringBefore(',') })
        val r = Leaflet.plan(read("Gas bill\nTotal payable Rs 640\nDue date 26-12-2026"), ask("remind me before this bill is due"), now).single() as Act.Remind; assertEquals("2026-12-26", r.at.date); assertEquals("09:00", r.at.time)
    }
}
