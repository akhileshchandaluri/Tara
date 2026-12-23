package dev.tara.engine

import java.io.File

/** Shows when the speech detector thinks someone talks in a recording, with some room noise around it. */
object PeekSpeech {
    @JvmStatic fun main(a: Array<String>) {
        val r = java.util.Random(1)
        for (f in a.drop(1)) {
            val b = File(f).readBytes().let { it.copyOfRange(44, it.size) }; val loud = a[0].toDouble()
            val s = ShortArray(16000 + b.size / 2 + 16000) { i -> val v = if (i in 16000 until 16000 + b.size / 2) { val n = i - 16000; (b[n * 2].toInt() and 255) or (b[n * 2 + 1].toInt() shl 8) } else 0; (v * loud + r.nextGaussian() * 60).toInt().coerceIn(-32768, 32767).toShort() }
            val g = SpeechGate(); val e = (0 until s.size / g.frame).map { i -> i * 20 - 1000 to g.hear(s.copyOfRange(i * g.frame, (i + 1) * g.frame)) }.filter { it.second != SpeechGate.Heard.QUIET && it.second != SpeechGate.Heard.GOES_ON }
            println("${File(f).name} ${b.size / 32} ms at $loud: " + e.joinToString(" ") { "${it.second}@${it.first}" })
        }
    }
}
