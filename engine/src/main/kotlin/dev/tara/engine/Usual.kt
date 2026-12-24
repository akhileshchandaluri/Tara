package dev.tara.engine

import java.io.DataInputStream
import java.io.InputStream

/**
 * How people talk to a phone: after "turn on the" comes "torch" far more often than "church". It only ever speaks for words
 * that go together, never against words it doesn't know, so names and messages come through as they were said.
 */
class Usual private constructor(private val keys: IntArray, private val gains: ByteArray) {
    /** How usual [word] is after [a] and [b], from 0 for never heard to about 10 for always. */
    fun gain(a: String, b: String, word: String): Float { val u = mix(17, word); val two = mix(u, b); find(mix(two, a)).let { if (it > 0) return it }; find(two).let { if (it > 0) return it * .85f }; return find(u) * .5f }
    private fun find(k: Int): Float { val i = keys.binarySearch(k); return if (i < 0) 0f else gains[i] / 12f }

    companion object {
        const val BEGIN = "<"; const val END = ">"
        val own: Usual? by lazy { runCatching { Usual::class.java.getResourceAsStream("/usual.bin")!!.buffered(1 shl 16).use(::load) }.getOrNull() }
        /** The same sum as in tools/ear/usual.py. */
        internal fun mix(seed: Int, s: String): Int { var h = seed; for (c in s) h = (h xor c.code) * 16777619; return (h xor 31) * 16777619 }
        fun load(s: InputStream): Usual { val d = DataInputStream(s); require(d.readInt() == 0x48414231); val n = d.readInt(); val b = ByteArray(n * 4).also(d::readFully); val k = IntArray(n); java.nio.ByteBuffer.wrap(b).asIntBuffer().get(k); return Usual(k, ByteArray(n).also(d::readFully)) }
    }
}
