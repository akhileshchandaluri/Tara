package dev.tara.app.phone

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxValue
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.SystemClock
import android.util.Log
import dev.tara.engine.Guess
import dev.tara.engine.Joint
import dev.tara.engine.Likely
import dev.tara.engine.Mel
import dev.tara.engine.Spell
import dev.tara.engine.Usual
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.nio.channels.FileChannel

/**
 * Her own ear: a speech model that lives in the app. It works on every phone in the same way, needs no internet, and sends
 * nothing anywhere. The big part runs here, piece by piece while someone is talking. Finding the words is up to [Spell].
 */
class Inner private constructor(private val env: OrtEnvironment, private val net: OrtSession, private val joint: Joint) : AutoCloseable {
    private val first = net.outputNames.first(); private val names = net.outputNames.drop(1)
    /** How long one piece takes on this phone, in milliseconds. */
    @Volatile var cost = 400L; private set

    /** What the model remembers of a sentence. */
    private class Memory(val all: Map<String, OnnxTensor>, private val held: AutoCloseable?) : AutoCloseable { override fun close() { held?.close() ?: all.values.forEach { it.close() } } }
    private fun fresh() = Memory(net.inputInfo.filterKeys { it != "x" }.mapValues { (_, i) ->
        val t = i.info as ai.onnxruntime.TensorInfo; val s = LongArray(t.shape.size) { if (t.shape[it] < 0) 1 else t.shape[it] }; val n = s.fold(1L) { a, b -> a * b }.toInt()
        if (t.type == ai.onnxruntime.OnnxJavaType.INT64) OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(n)), s) else OnnxTensor.createTensor(env, FloatBuffer.wrap(FloatArray(n)), s)
    }, null)

    /** One piece of sound, 1.4 seconds of it. Returns what it means as rows of numbers, and what to remember. */
    private fun hear(x: FloatArray, m: Memory): Pair<FloatArray, Memory> {
        val at = SystemClock.elapsedRealtime()
        val r = OnnxTensor.createTensor(env, FloatBuffer.wrap(x), longArrayOf(1, WIDE.toLong(), 80)).use { t -> net.run(m.all + ("x" to t)) }
        val b = (r.get(first).get() as OnnxTensor).floatBuffer; val out = FloatArray(b.remaining()).also { b.get(it) }
        cost = (cost * 3 + (SystemClock.elapsedRealtime() - at)) / 4
        return out to Memory(names.associate { "${it.removePrefix("new_")}" to (r.get(it).get() as OnnxValue as OnnxTensor) }, r)
    }

    /** One sentence, from its first sound on. [add] may be called while [look] is at work, everything else from one thread. */
    inner class Line(names: () -> Likely) : AutoCloseable {
        private val mel = Mel(); private var memory = NOTHING; private var at = 0; private val spell by lazy(LazyThreadSafetyMode.NONE) { memory = fresh(); Spell(joint, names(), Usual.own) }
        private var rows = FloatArray(0); private var waiting = ArrayList<ShortArray>(); private var gone = false

        fun add(s: ShortArray) { synchronized(waiting) { waiting.add(s) } }
        private fun take() { val all = synchronized(waiting) { ArrayList(waiting).also { waiting.clear() } }; for (s in all) mel.add(s) }

        /** What has been said so far. After what was heard comes silence, so a word that has just ended is understood as well. */
        fun look(): List<Guess> {
            if (gone) return emptyList(); take(); spell
            while (mel.ready >= at + WIDE) { val (o, m) = hear(mel.picture(at, at + WIDE), memory); memory.close(); memory = m; spell.hear(o, o.size / joint.wide); rows += o; at += STEP }
            val rest = mel.ready - at; if (rest <= 0) return spell.guesses()
            val ahead = spell.fork(); var m = memory; var p = at; tail = FloatArray(0)
            while (p < mel.ready + 14) { val (o, n) = hear(mel.picture(p, p + WIDE), m); if (m !== memory) m.close(); m = n; ahead.hear(o, o.size / joint.wide); tail += o; p += STEP }
            if (m !== memory) m.close(); last = ahead; return ahead.guesses()
        }
        private var tail = FloatArray(0); private var last: Spell? = null
        /** Holds what the phone's own recogniser heard against the sound. */
        fun check(texts: List<String>): List<Guess> { if (gone) return emptyList(); val all = rows + tail; return last?.check(all, all.size / joint.wide, texts).orEmpty() }
        override fun close() { if (!gone) { gone = true; memory.close() } }
    }

    override fun close() { net.close() }

    companion object {
        private val NOTHING = Memory(emptyMap(), null)
        /** Whether it is worth a try: a phone with a 32-bit system has no room for it. */
        val fits = android.os.Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
        /** So many columns of sound go in at once, and so many of them are new each time. */
        private const val WIDE = 141; private const val STEP = 128

        /** Null where the phone can't run it, and then Android's recogniser listens alone. */
        fun open(context: Context): Inner? = try {
            val at = SystemClock.elapsedRealtime(); val env = OrtEnvironment.getEnvironment()
            val o = OrtSession.SessionOptions().apply { setIntraOpNumThreads(if (Runtime.getRuntime().availableProcessors() >= 6) 3 else 2); setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT) }
            // Mapped, not read: it stays where it is, in the APK.
            val net = context.assets.openFd("ear.onnx").use { f -> f.createInputStream().channel.use { c -> env.createSession(c.map(FileChannel.MapMode.READ_ONLY, f.startOffset, f.length), o) } }
            Inner(env, net, Joint.own!!).also { i -> Usual.own; i.Line { Likely.NOTHING }.use { l -> l.add(ShortArray(8000)); l.look(); l.look() }; Log.i("Tara", "Her own ear is open after ${SystemClock.elapsedRealtime() - at} ms, ${i.cost} ms for one piece") }
        } catch (e: Throwable) { Log.w("Tara", "Her own ear doesn't work on this phone: $e"); null }
    }
}
