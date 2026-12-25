package dev.tara.app.phone

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import dev.tara.app.PickActivity
import dev.tara.app.data.Outcome
import dev.tara.app.data.Row
import dev.tara.app.data.Store
import dev.tara.engine.Act
import dev.tara.engine.Guard
import dev.tara.engine.Painting
import dev.tara.engine.Shoebox
import dev.tara.engine.Snapped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Finds a screenshot by what is written on it. Each one is read once, with her own eyes on the phone, and only its words are kept, in her
 * own folder. The newest come first, so the first question is answered long before all of them have been read.
 */
class Shots(private val context: Context, private val store: Store) {
    private val turn = Mutex(); private val eyes by lazy { Hands.live?.glasses ?: Glasses(context) }
    private class Found(val id: Long, val at: Long)

    private val may get() = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES else android.Manifest.permission.READ_EXTERNAL_STORAGE
    val allowed get() = context.checkSelfPermission(may) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun all(): List<Found> = runCatching {
        val path = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA; val out = ArrayList<Found>()
        context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED), "$path LIKE ? OR ${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?", arrayOf("%creenshot%", "Screenshot%"), "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c -> while (c.moveToNext() && out.size < MOST) out += Found(c.getLong(0), c.getLong(1) * 1000) }
        out
    }.getOrElse { Log.w("Tara", "The pictures can't be listed", it); emptyList() }
    private fun uri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

    /** Reads what is new, the newest first, until [enough] says so. Returns how many are still unread. */
    suspend fun learn(enough: (done: Int, left: Int) -> Boolean): Int = turn.withLock {
        if (!eyes.able) return 0; val here = withContext(Dispatchers.IO) { all() }; val had = store.shots.value.associateBy { it.id }; val ids = here.map { it.id }.toSet(); val new = here.filter { it.id !in had }; var done = 0; val fresh = ArrayList<Snapped>()
        // What was deleted from the gallery is forgotten as well.
        fun keep() { if (fresh.isEmpty() && had.keys.all { it in ids }) return; val add = fresh.toList(); store.shots.change { old -> (old.filter { it.id in ids } + add).distinctBy { it.id }.sortedByDescending { it.at }.take(MOST) }; fresh.clear() }
        for (f in new) {
            if (enough(done, new.size - done)) break
            val b = withContext(Dispatchers.IO) { runCatching { val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; context.contentResolver.openInputStream(uri(f.id))?.use { BitmapFactory.decodeStream(it, null, o) }; o.inSampleSize = if (maxOf(o.outWidth, o.outHeight) > 5200) 4 else if (maxOf(o.outWidth, o.outHeight) > 2600) 2 else 1; o.inJustDecodeBounds = false; o.inPreferredConfig = Bitmap.Config.ARGB_8888; context.contentResolver.openInputStream(uri(f.id))?.use { BitmapFactory.decodeStream(it, null, o) } }.getOrNull() }
            val text = if (b == null) "" else Painting.page(eyes.read(Photo(b, 0, 0)).filter { it.sure > .55f }).also { b.recycle() }
            // A page of a bank stays unread, on a picture as well as on the screen.
            fresh += Snapped(f.id, f.at, if (Guard.words(sequenceOf(text)) != null) "" else text.replace(CARD, "…").take(1400)); done++
            if (fresh.size >= 12) keep()
        }
        keep(); new.size - done
    }

    suspend fun find(a: Act.Shots, saying: (String) -> Unit): Outcome {
        val q = Shoebox.asked(a.ask, LocalDateTime.now()) ?: return a.no("She didn’t get what should stand on it.")
        if (!allowed && !PickActivity.allow(context, may)) return a.no("Without your pictures she can’t look. You can allow it any time.")
        if (!eyes.able) return a.no("This phone can’t read pictures.")
        val start = SystemClock.elapsedRealtime(); fun hits() = Shoebox.rank(q, store.shots.value.filter { it.text.isNotEmpty() || q.words.isEmpty() })
        var best = hits(); var left = 0
        // A clear hit among those she knows already is an answer. Otherwise she reads on, and looks again every few pictures.
        if ((best.firstOrNull()?.second ?: 0f) < .8f || q.nth > best.size) left = learn { done, more -> if (done > 0 && done % 6 == 0) { best = hits(); saying("Read $done, $more to go") }; (best.firstOrNull()?.second ?: 0f) >= .8f && best.size >= q.nth || SystemClock.elapsedRealtime() - start > 45_000 }.also { best = hits() }
        val hit = best.getOrNull(q.nth - 1)?.first ?: return if (left > 0) a.no("Not among the newest ones. $left are still unread, ask again and she goes on.") else a.no("None of your ${store.shots.value.size} screenshots says that.")
        val zone = ZoneId.systemDefault(); fun day(s: Snapped) = Instant.ofEpochMilli(s.at).atZone(zone).toLocalDate().let { d -> val t = LocalDate.now(); if (d == t) "Today" else if (d == t.minusDays(1)) "Yesterday" else "${d.dayOfMonth} ${d.month.name.lowercase().replaceFirstChar(Char::uppercase)}${if (d.year != t.year) " ${d.year}" else ""}" }
        // A photo app that is still open would only come to the front, with the last picture in it. So it begins anew with this one.
        val open = Intent(Intent.ACTION_VIEW).setDataAndType(uri(hit.id), "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (Door.open(open, "the picture") != Door.Went.OPENED) return a.no("There is no app to show pictures with.")
        Log.i("Tara", "Found a screenshot among ${store.shots.value.size} in ${SystemClock.elapsedRealtime() - start} ms, ${(best[q.nth - 1].second * 100).toInt()}%")
        val base = a.ask.replace(Regex("(?i)\\s*\\b(?:number|no) \\d+\\b"), ""); val more = best.withIndex().filter { it.index != q.nth - 1 }.take(4)
        return a.done(Shoebox.piece(q, hit).ifBlank { "Here it is" }, day(hit) + if (left > 0) ". $left older ones are still unread" else "").copy(rows = more.map { (i, x) -> Row(Shoebox.piece(q, x.first).ifBlank { "Another one" }, day(x.first), say = base.replaceFirst(Regex("(?i)\\bscreen ?shots?\\b"), "screenshot number ${i + 1}")) })
    }

    companion object { private const val MOST = 1500; private val CARD = Regex("(?<!\\d)\\d(?:[ -]?\\d){12,18}(?!\\d)") }
}
