package dev.tara.app.agent

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.core.content.FileProvider
import dev.tara.app.phone.Hands
import dev.tara.app.phone.Photo
import dev.tara.engine.Act
import dev.tara.engine.Key
import dev.tara.engine.Names
import dev.tara.engine.Scene
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Understands pictures with what the phone brings along. FreeAI's free models only read text, so a video frame or a photo is
 * shown to Google Lens instead, with the question typed underneath, just as a person would do it. What Lens answers is read
 * from the screen, and then Tara goes back to where she was.
 */
class Sight(private val context: Context) {
    private val lens = ComponentName("com.google.android.googlequicksearchbox", "com.google.android.apps.search.lens.LensShareEntryPointActivity")
    val able: Boolean by lazy { runCatching { context.packageManager.getActivityInfo(lens, 0).exported }.getOrDefault(false) }

    /** The part of the screen someone means by "this" while a video or a picture is open. */
    fun frame(p: Photo, s: Scene?): Bitmap {
        val n = s?.nodes?.filter { s.visible(it) && (it.at == s.canvas?.at || FRAME.containsMatchIn(s.name(it)) || FRAME.containsMatchIn(it.id.replace('_', ' '))) && it.box.width > s.width / 2 && it.box.height > s.height / 7 }?.maxByOrNull { it.box.area } ?: return p.bitmap
        val x = (n.box.left - p.left).coerceIn(0, p.width - 2); val y = (n.box.top - p.top).coerceIn(0, p.height - 2)
        return Bitmap.createBitmap(p.bitmap, x, y, n.box.width.coerceAtMost(p.width - x), n.box.height.coerceAtMost(p.height - y))
    }

    /** What Google Lens says about [picture], as lines of text. Empty when it said nothing. With [stay] its page is left open for the person. */
    suspend fun ask(h: Hands, picture: Bitmap, question: String?, stay: Boolean = false): List<String> {
        val from = h.front() ?: return emptyList(); val was = dev.tara.app.Tara.phone.sounding
        val file = File(File(context.cacheDir, "look").apply { mkdirs() }, "look.jpg")
        withContext(Dispatchers.IO) { file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) } }
        try {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".look", file)
            h.startActivity(Intent(Intent.ACTION_SEND).setComponent(lens).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION).apply { clipData = android.content.ClipData.newRawUri(null, uri) })
            if (!h.comes(GOOGLE, 7000)) { Log.i("Tara", "Google Lens didn't open"); return emptyList() }
            var said = read(h, 11_000)
            if (question != null) {
                val look = h.see(); val s = look?.scene
                val box = s?.nodes?.firstOrNull { s.visible(it) && (it.editable || it.clickable && ASK.containsMatchIn(s.name(it))) }
                if (box != null) {
                    if (!box.editable) { h.tap(Act.Tap("Ask"), look, box); h.settle(150, 1200) }
                    val before = said.toSet()
                    if (h.type(Act.Type(question, submit = true), question, null, true, null).status != dev.tara.app.data.Status.FAILED) { delay(900); said = read(h, 12_000).filter { it !in before || it.length > 60 }.ifEmpty { said } }
                }
            }
            Log.i("Tara", "Google Lens said ${said.size} lines")
            return said
        } finally {
            withContext(Dispatchers.IO) { file.delete() }
            if (!stay) {
                // One step back, and then a look before anything else. A step too many would close what they were watching.
                if (h.front() != from) { h.does(Act.Press(Key.BACK)); if (!h.comes(from, 1800)) dev.tara.app.Tara.apps.launcher(from)?.let { h.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); h.comes(from, 4000) } }
                // Leaving a video pauses it. It goes on where it was.
                if (was) { delay(400); if (!dev.tara.app.Tara.phone.sounding) dev.tara.app.Tara.phone.media(Act.Media(dev.tara.engine.MediaOp.PLAY)) }
            }
        }
    }

    /** Reads the page once it has stopped growing. */
    private suspend fun read(h: Hands, most: Long): List<String> {
        val end = SystemClock.elapsedRealtime() + most; var last = emptyList<String>(); var same = 0
        while (SystemClock.elapsedRealtime() < end) {
            h.fresh(); val all = h.see()?.scene?.takeIf { it.app == GOOGLE }?.let { h.lines(it, 120) }.orEmpty()
            val l = all.filter { it.length > 2 && Names.plain(it) !in CHROME && !BUSY.containsMatchIn(it) }
            // While it is still searching, or shows nothing but its own buttons, there is nothing to read yet.
            if (l.size >= 2 && l == last && all.none(BUSY::containsMatchIn)) { if (++same >= 3) return l } else same = 0
            last = l; delay(320)
        }
        return last.takeIf { it.size >= 2 }.orEmpty()
    }

    private companion object {
        const val GOOGLE = "com.google.android.googlequicksearchbox"
        val FRAME = Regex("(?i)\\b(video player|player view|video surface|reel player|reel|photo|image|picture)\\b")
        val ASK = Regex("(?i)^(add to (your )?search|ask (about|anything)|add a question|search)")
        val CHROME = setOf("back", "more options", "share", "all", "products", "visual matches", "exact matches", "homework", "about this image", "translate", "google lens", "search", "home", "saved", "activity", "sign in", "feedback", "close", "clear", "camera", "gallery", "voice search", "add to your search", "add a text query to your search", "google search", "ai mode", "learn more", "see more", "show more", "images", "shopping", "tools")
        val BUSY = Regex("(?i)^(?:looking for results|searching|loading|one moment|thinking)")
    }
}
