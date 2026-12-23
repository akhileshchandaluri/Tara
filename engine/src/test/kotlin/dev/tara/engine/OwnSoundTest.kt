package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class OwnSoundTest {
    /** Something like talking: a few tones that move, in syllables of changing loudness, with pauses. */
    private class Talk(seed: Int, private val rate: Int, private val loud: Double) {
        private val r = Random(seed); private val syl = List(4000) { Triple(if (r.nextInt(6) == 0) 0.0 else .25 + r.nextDouble() * .75, 500 + r.nextDouble() * 500, 1200 + r.nextDouble() * 1800) }; private val pitch = 95 + r.nextDouble() * 120
        fun at(t: Double): Double { if (t < 0) return 0.0; val i = (t / .17).toInt() % syl.size; val (a, f1, f2) = syl[i]; val x = t / .17 - (t / .17).toInt(); val e = a * sin(PI * x).coerceAtLeast(0.0); var v = 0.0; for (h in 1..34) { val f = h * pitch; val g = 1 / (1 + ((f - f1) / 160).let { it * it }) + .7 / (1 + ((f - f2) / 220).let { it * it }) + .02; v += g * sin(2 * PI * f * t + h) }; return loud * e * v }
        val every = rate
    }

    /** The speaker plays [film], the room holds [voice] from [from] to [to] seconds. Returns for every 20 ms how far the microphone is above the film. */
    private fun run(film: Talk, voice: Talk?, from: Double, to: Double, secs: Int, late: Double = .083, loudness: Double = 1.0): Pair<List<Double>, OwnSound> {
        val r = Random(5); val own = OwnSound(); val mic = Bands(16000, 512); val out = Bands(48000, 1024); val rises = ArrayList<Double>()
        for (step in 0 until secs * 50) {
            val now = (step + 1) * .02
            val m = mic.of { val t = now - (511 - it) / 16000.0; 2.2 * film.at(t - late) + .5 * film.at(t - late - .021) + (if (voice != null && t in from..to) voice.at(t) else 0.0) + (r.nextDouble() - .5) * .002 }
            // Android hands out what is playing in 256 steps only.
            val o = out.of { val t = now - (1023 - it) / 48000.0; Math.round(film.at(t) * loudness * 128) / 128.0 }
            own.hear(m, o); rises += own.rise
        }
        return rises to own
    }

    @Test fun explainsAFilmAndNoticesAVoice() {
        val film = Talk(1, 48000, .05); val (quiet, a) = run(film, null, 0.0, 0.0, 12)
        assertTrue(a.sure); assertTrue("lag ${a.lag}", a.lag in 3..5)
        val calm = quiet.drop(200).sorted(); assertTrue("the film alone rises to ${calm[calm.size * 98 / 100]}", calm[calm.size * 98 / 100] < 3.0)
        val (talk, _) = run(film, Talk(9, 16000, .22), 8.0, 9.6, 12)
        val said = talk.subList(410, 478).sorted(); assertTrue("a voice only rises to ${said[said.size / 2]}", said[said.size / 2] > 4.2)
        assertTrue(talk.subList(500, 590).average() < 2.5)
    }

    @Test fun startsNoSentenceForAFilm() {
        val film = Talk(3, 48000, .05); val voice = Talk(8, 16000, .22); val r = Random(6)
        for (someone in listOf(false, true)) {
            val own = OwnSound(); val mic = Bands(16000, 512); val out = Bands(48000, 1024); val gate = SpeechGate(); var starts = 0; var at = 0.0; val last = DoubleArray(512)
            for (step in 0 until 14 * 50) {
                val s = DoubleArray(320) { val t = step * .02 + it / 16000.0; 2.2 * film.at(t - .083) + (if (someone && t in 10.0..11.5) voice.at(t) else 0.0) + (r.nextDouble() - .5) * .002 }
                System.arraycopy(last, 320, last, 0, 192); s.copyInto(last, 192); val now = (step + 1) * .02
                own.hear(mic.measure(last.copyOf()), out.of { Math.round(film.at(now - (1023 - it) / 48000.0) * 128) / 128.0 })
                if (own.sure && gate.hear(ShortArray(320) { (s[it].coerceIn(-1.0, 1.0) * 32767).toInt().toShort() }, own.rise) == SpeechGate.Heard.STARTS) { starts++; at = now }
            }
            assertEquals(if (someone) "a voice" else "the film alone", if (someone) 1 else 0, starts); if (someone) assertTrue("noticed at $at", at in 10.0..10.6)
        }
    }

    private fun alike(a: List<Double>, b: List<Double>): Double { var p = 0.0; var q = 1e-12; var r = 1e-12; for (i in a.indices) { p += a[i] * b[i]; q += a[i] * a[i]; r += b[i] * b[i] }; return p / kotlin.math.sqrt(q * r) }

    /** What is left of a film, and what is left of a voice that talks over it. */
    @Test fun leavesOnlyTheVoice() {
        var worst = 99.0
        for ((name, strength) in listOf("louder than the film" to .2, "as loud" to .11, "softer than the film" to .07)) {
            val film = Talk(4, 48000, .05); val voice = Talk(12, 16000, strength); val r = Random(7); val own = OwnSound(); val hush = Hush(); val mic = Bands(16000, 512); val few = Bands(48000, 1024); val many = Bands(48000, 1024, Bands.MANY)
            val last = DoubleArray(512); val into = ArrayList<Double>(); val out = ArrayList<Double>(); val said = ArrayList<Double>()
            for (step in 0 until 14 * 50) {
                val v = DoubleArray(320) { val t = step * .02 + it / 16000.0; if (t in 10.0..12.5) voice.at(t) else 0.0 }
                val s = DoubleArray(320) { val t = step * .02 + it / 16000.0; 2.2 * film.at(t - .083) + .5 * film.at(t - .104) + v[it] + (r.nextDouble() - .5) * .002 }
                System.arraycopy(last, 320, last, 0, 192); s.copyInto(last, 192); val now = (step + 1) * .02; val wave = DoubleArray(1024) { Math.round(film.at(now - (1023 - it) / 48000.0) * 128) / 128.0 }
                own.hear(mic.measure(last.copyOf()), few.measure(wave)); val c = hush.clean(ShortArray(320) { (s[it].coerceIn(-1.0, 1.0) * 32767).toInt().toShort() }, many.measure(wave), own.lag, own.rise)
                for (i in 0 until 320) { into += s[i]; out += c[i] / 32768.0; said += v[i] }
            }
            fun power(l: List<Double>) = 10 * kotlin.math.log10(l.sumOf { it * it } / l.size + 1e-12)
            val quiet = 5 * 16000 until 10 * 16000; val less = power(into.slice(quiet)) - power(out.slice(quiet))
            val a = (10.1 * 16000).toInt(); val b = (12.4 * 16000).toInt(); val before = alike(into.subList(a, b), said.subList(a, b)); val after = alike(out.subList(a + 1920, b + 1920), said.subList(a, b)); val kept = power(out.subList(a + 1920, b + 1920)) - power(said.subList(a, b))
            println("A voice $name: the film gets %.0f dB softer, likeness to the voice %.2f before and %.2f after, the voice's loudness %.0f dB".format(less, before, after, kept))
            worst = minOf(worst, less); if (strength > .1) assertTrue("$name: $before to $after", after >= before)
        }
        assertTrue("only $worst dB", worst > 18)
    }

    @Test fun givesBackWhatItGets() { val h = Hush(); val r = Random(1); val x = List(40) { ShortArray(320) { (r.nextDouble() * 8000 - 4000).toInt().toShort() } }; val none = DoubleArray(Bands.MANY.size - 1) { -120.0 }; val y = x.map { h.clean(it, none, 4, 9.0) }; for (i in 12 until 40) for (k in 0 until 320) assertTrue(abs(y[i][k] - x[i - 6][k]) <= 4) }

    @Test fun noticesWhenItCantSeeWhatPlays() { val own = OwnSound(); repeat(200) { own.hear(DoubleArray(Bands.COUNT) { -40.0 }, DoubleArray(Bands.COUNT) { -120.0 }) }; assertTrue(own.blind); assertTrue(!own.sure) }

    @Test fun measuresStrips() { val b = Bands(16000, 512); val x = b.of { .5 * sin(2 * PI * 1000 * it / 16000.0) }; val top = x.indices.maxBy { x[it] }; assertEquals(2, top); assertTrue(abs(x[2] - 10 * kotlin.math.log10(.125 / 2 * 1.0)) < 12); assertTrue(x[2] - x[6] > 30) }
}
