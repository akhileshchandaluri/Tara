package dev.tara.app.phone

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import dev.tara.engine.Box
import dev.tara.engine.Painted
import dev.tara.engine.Painting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer

/**
 * Reads the writing in a picture, on the phone: one small model finds the lines, another one reads them. Both are the
 * English ones of PaddleOCR. Nothing of a picture is kept, and nothing of it leaves the phone.
 */
class Glasses(private val context: Context) {
    private class Pair2(val find: OrtSession, val read: OrtSession, val letters: List<String>) { fun close() { find.close(); read.close() } }
    private val turn = Mutex()
    private val had = object : LinkedHashMap<Int, Pair<String, Float>>(256, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, Pair<String, Float>>) = size > 600 }
    private var on: Pair2? = null; private var failed = false; private var used = 0L
    val able get() = Inner.fits && !failed

    private fun open(): Pair2? = on ?: try {
        val env = OrtEnvironment.getEnvironment(); val o = OrtSession.SessionOptions().apply { setIntraOpNumThreads(if (Runtime.getRuntime().availableProcessors() >= 6) 4 else 2) }
        fun model(f: String) = env.createSession(Unpacked.model(context, f), o)
        Pair2(model("lines.onnx"), model("letters.onnx"), context.assets.open("letters.txt").bufferedReader().readLines().filter { it.isNotEmpty() } + " ").also { on = it }
    } catch (e: Throwable) { failed = true; Log.w("Tara", "She can't read pictures on this phone: $e"); null }

    /** Every line in [p], with its place on the screen. */
    suspend fun read(p: Photo): List<Painted> = withContext(Dispatchers.Default) {
        turn.withLock {
            val at = SystemClock.elapsedRealtime(); used = at; val m = open() ?: return@withLock emptyList()
            runCatching {
                val k = minOf(1f, MOST / maxOf(p.width, p.height).toFloat()); val w = step(p.width * k); val h = step(p.height * k)
                val small = Bitmap.createScaledBitmap(p.bitmap, w, h, true); val spots = run(m.find, colours(small, w, h, true), longArrayOf(1, 3, h.toLong(), w.toLong())); if (small !== p.bitmap) small.recycle()
                val fx = p.width / w.toFloat(); val fy = p.height / h.toFloat()
                val boxes = Painting.lines(spots, w, h).take(90).map { Box((it.left * fx).toInt(), (it.top * fy).toInt(), (it.right * fx).toInt().coerceAtMost(p.width), (it.bottom * fy).toInt().coerceAtMost(p.height)) }.filter { it.width > 3 && it.height > 3 }
                val out = arrayOfNulls<Painted>(boxes.size)
                val wide = boxes.map { (it.width * TALL / it.height).coerceIn(16, 1400) }
                val looks = boxes.indices.map { i -> val b = boxes[i]; val c = Bitmap.createBitmap(p.bitmap, b.left, b.top, b.width, b.height); val s = Bitmap.createScaledBitmap(c, wide[i], TALL, true); colours(s, wide[i], TALL, false) }
                // Most of a page stays the same from one look to the next. A line that has been read once isn't read again.
                val keys = looks.map { it.contentHashCode() }; fun put(i: Int, r: Pair<String, Float>) { val b = boxes[i]; out[i] = Painted(r.first, Box(b.left + p.left, b.top + p.top, b.right + p.left, b.bottom + p.top), r.second) }
                for (i in boxes.indices) had[keys[i]]?.let { put(i, it) }
                // Lines of about the same length are read together, so little is wasted on empty paper.
                for (g in boxes.indices.filter { out[it] == null }.sortedBy { wide[it] }.chunked(6)) {
                    val most = g.maxOf { wide[it] }; val x = FloatArray(g.size * 3 * TALL * most)
                    for ((j, i) in g.withIndex()) {
                        val v = looks[i]
                        for (z in 0 until 3) for (y in 0 until TALL) System.arraycopy(v, (z * TALL + y) * wide[i], x, ((j * 3 + z) * TALL + y) * most, wide[i])
                    }
                    val y = run(m.read, x, longArrayOf(g.size.toLong(), 3, TALL.toLong(), most.toLong())); val kinds = m.letters.size + 1; val moments = y.size / g.size / kinds
                    for ((j, i) in g.withIndex()) {
                        val at = ArrayList<Int>(); val (t, sure) = Painting.words(y, j * moments * kinds, moments, kinds, m.letters, at); val each = most.toFloat() / moments
                        val r = dev.tara.engine.Rupee.mend(t, IntArray(at.size) { ((at[it] + .5f) * each).toInt() }, looks[i], wide[i], TALL) to sure; had[keys[i]] = r; put(i, r)
                    }
                }
                out.filterNotNull().filter { it.text.isNotBlank() }.also { Log.i("Tara", "Read ${it.size} lines from the picture in ${SystemClock.elapsedRealtime() - at} ms") }
            }.onFailure { Log.w("Tara", "Reading the picture failed: $it") }.getOrDefault(emptyList())
        }
    }.also { rest() }

    private fun step(v: Float) = maxOf(32, Math.round(v / 32) * 32)
    /** The picture the way the models know it: colour by colour, blue first. */
    private fun colours(b: Bitmap, w: Int, h: Int, find: Boolean): FloatArray {
        val a = IntArray(w * h); b.getPixels(a, 0, w, 0, 0, w, h); val n = w * h; val x = FloatArray(n * 3)
        if (find) for (i in 0 until n) { val c = a[i]; x[i] = ((c and 255) / 255f - .485f) / .229f; x[n + i] = ((c shr 8 and 255) / 255f - .456f) / .224f; x[2 * n + i] = ((c shr 16 and 255) / 255f - .406f) / .225f }
        else for (i in 0 until n) { val c = a[i]; x[i] = (c and 255) / 127.5f - 1; x[n + i] = (c shr 8 and 255) / 127.5f - 1; x[2 * n + i] = (c shr 16 and 255) / 127.5f - 1 }
        return x
    }
    private fun run(s: OrtSession, x: FloatArray, shape: LongArray): FloatArray = OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), FloatBuffer.wrap(x), shape).use { t -> s.run(mapOf(s.inputNames.first() to t)).use { r -> (r.get(0) as OnnxTensor).floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } } } }

    private var resting = false
    /** The models are only kept while they are needed. */
    private fun rest() { if (resting || on == null) return; resting = true; dev.tara.app.Tara.scope.launch { while (SystemClock.elapsedRealtime() - used < 90_000) delay(15_000); turn.withLock { on?.close(); on = null; had.clear() }; resting = false } }

    private companion object { const val MOST = 960; const val TALL = 48 }
}
