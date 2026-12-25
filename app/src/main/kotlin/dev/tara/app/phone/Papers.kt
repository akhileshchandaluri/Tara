package dev.tara.app.phone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import dev.tara.app.PickActivity
import dev.tara.app.Tara
import dev.tara.engine.Box
import dev.tara.engine.Painted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Bills, timetables, invitations: from a PDF or a picture somebody shared with her, from a file they pick, or from the page that is open.
 * All of it is read on the phone. Nothing of a paper is sent anywhere, and a shared file is gone again after a quarter of an hour.
 */
class Papers(private val context: Context) {
    @Volatile private var hand: Pair<File, Long>? = null
    /** Why the last paper couldn't be read. */
    var why = ""; private set
    /** Whether something was shared with her a moment ago, so that "this" means that and not the screen. */
    val holds get() = hand?.let { SystemClock.elapsedRealtime() - it.second < KEPT && it.first.exists() } == true
    fun drop() { hand = null; File(context.cacheDir, "papers").listFiles()?.forEach { it.delete() } }
    // The app was closed in the meantime: nothing of an earlier day stays behind. Done at once, before another paper can come in.
    init { drop() }

    /** Keeps a copy of what was shared. The permission to read the original ends with the window it came through. */
    suspend fun take(u: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val f = File(context.cacheDir, "papers").apply { mkdirs(); listFiles()?.forEach { it.delete() } }.resolve("paper")
            context.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { o -> val b = ByteArray(1 shl 16); var all = 0L; while (true) { val n = i.read(b); if (n < 0) break; all += n; check(all < 60L * 1024 * 1024) { "too big" }; o.write(b, 0, n) } } }
            val at = SystemClock.elapsedRealtime(); hand = f to at; Tara.scope.launch { delay(KEPT); if (hand?.second == at) drop() }
        }.onFailure { Log.w("Tara", "The file couldn't be kept", it); why = "She couldn’t open that file." }.isSuccess
    }

    suspend fun lines(ask: String): List<Painted>? {
        why = ""
        if (!holds && FILE.containsMatchIn(ask) && !Regex("(?i)\\bthis\\b").containsMatchIn(ask)) { val u = PickActivity.file(context); if (u == null) { why = "No file was picked."; return null }; if (!take(u)) return null }
        if (holds) return hand!!.first.let { read(it) }.also { if (it.isNullOrEmpty() && why.isEmpty()) why = "She couldn’t read anything on it." }
        val h = Hands.live ?: run { why = HANDS; return null }
        Door.stepAside(); val l = h.sheet(); if (l.isEmpty()) why = "There is nothing on the screen she could read."; return l.ifEmpty { null }
    }

    private suspend fun read(f: File): List<Painted>? {
        val eyes = Hands.live?.glasses ?: own; if (!eyes.able) { why = "This phone can’t read pictures. Open the file, and she reads it from the screen."; return null }
        val at = SystemClock.elapsedRealtime(); val out = ArrayList<Painted>()
        fun add(l: List<Painted>, page: Int) { for (x in l) out += Painted(x.text, Box(x.box.left, x.box.top + page * TALL, x.box.right, x.box.bottom + page * TALL), x.sure) }
        try {
            val pdf = withContext(Dispatchers.IO) { f.inputStream().use { i -> val b = ByteArray(5); i.read(b); String(b).startsWith("%PDF") } }
            if (!pdf) { val b = withContext(Dispatchers.IO) { val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o); o.inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / 2600); o.inJustDecodeBounds = false; BitmapFactory.decodeFile(f.path, o) } ?: run { why = "That isn’t a picture or a PDF."; return null }; add(eyes.read(Photo(b, 0, 0)), 0) }
            else ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { d -> PdfRenderer(d).use { r ->
                for (i in 0 until minOf(r.pageCount, PAGES)) { val b = withContext(Dispatchers.Default) { r.openPage(i).use { p -> val k = 1500f / p.width; Bitmap.createBitmap(1500, (p.height * k).toInt().coerceIn(1, TALL - 200), Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } }; add(eyes.read(Photo(b, 0, 0)), i); b.recycle() }
            } }
        } catch (e: SecurityException) { why = "This PDF is locked with a password. Open it, and she reads it from the screen."; return null } catch (e: Exception) { Log.w("Tara", "The paper couldn't be read", e); why = "She couldn’t read that file."; return null }
        Log.i("Tara", "Read ${out.size} lines from a file in ${SystemClock.elapsedRealtime() - at} ms"); return out
    }
    private val own by lazy { Glasses(context) }

    companion object { const val HANDS = "hands"; private const val PAGES = 8; private const val KEPT = 15 * 60_000L; private const val TALL = 3400; private val FILE = Regex("(?i)\\b(?:pdf|downloaded|download|file|document|attachment)\\b") }
}
