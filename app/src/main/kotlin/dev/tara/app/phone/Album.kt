package dev.tara.app.phone

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.ExifInterface
import android.media.FaceDetector
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import dev.tara.app.Tara
import dev.tara.app.ui.Art
import dev.tara.engine.Dab
import dev.tara.engine.Face
import dev.tara.engine.Place
import dev.tara.engine.Sketch
import dev.tara.engine.Stroke
import dev.tara.engine.Taken
import dev.tara.engine.Tone
import dev.tara.engine.Touchup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A picture she has at hand, and what was done to it so far. The file itself stays as it was taken. */
class Picture(val id: Long, val file: File, val w: Int, val h: Int, /** Looked for alongside, because only drawing needs them. */ private val found: Lazy<List<Face>>, /** Taken with her own camera just now. */ val own: Boolean, val dabs: List<Dab> = emptyList(), val at: Long = SystemClock.elapsedRealtime()) {
    val faces: List<Face> get() = found.value
    fun with(d: List<Dab>, at: Long = SystemClock.elapsedRealtime()) = Picture(id, file, w, h, found, own, d, at)
}

/**
 * Holds the picture that "it" means: taken a moment ago, or picked up from the gallery. It is changed by keeping a list of
 * what was done, so a hat can grow, move or go again at any time, and it leaves the phone only when it is given to an app.
 */
class Album(private val context: Context) {
    private val dir = File(context.filesDir, "tara/pictures")
    private val held = MutableStateFlow<Picture?>(null)
    val hand: StateFlow<Picture?> get() = held
    /** How it looks now, small enough for the island. */
    val look = MutableStateFlow<Bitmap?>(null)
    /** What she holds, unless that was long ago. "Post it" an hour later means something else. */
    val fresh: Picture? get() = held.value?.takeIf { SystemClock.elapsedRealtime() - it.at < 20 * 60_000 }

    /** Takes up a picture again that belonged to a job from before. */
    fun hold(p: Picture) { if (held.value === p) return; val n = p.with(p.dabs); held.value = n; look.value = runCatching { paint(n, SMALL) }.getOrNull() }
    fun drop() { held.value = null; look.value = null }

    /** Takes a finished shot into her hand. [turn] is how far it has to be turned to stand upright. */
    suspend fun take(jpeg: ByteArray, turn: Int, seen: List<Face>): Picture? = withContext(Dispatchers.IO) {
        val b = shrink(BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, it) }) { o -> BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o) } ?: return@withContext null
        hold(upright(b, turn), seen, true)
    }

    /** The newest photo or screenshot on this phone. */
    suspend fun last(which: Taken): Picture? = withContext(Dispatchers.IO) {
        val where = if (which == Taken.SCREENSHOT) "${MediaStore.Images.Media.DATA} LIKE '%screenshot%'" else "${MediaStore.Images.Media.DATA} NOT LIKE '%screenshot%' AND ${MediaStore.Images.Media.DATA} LIKE '%/DCIM/%'"
        fun first(w: String?): Uri? = runCatching { context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID), w, null, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c -> if (c.moveToFirst()) ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0)) else null } }.getOrNull()
        (first(where) ?: if (which == Taken.LAST) first(null) else null)?.let { open(it) }
    }

    suspend fun open(u: Uri): Picture? = withContext(Dispatchers.IO) {
        runCatching {
            val r = context.contentResolver
            val turn = runCatching { r.openInputStream(u)!!.use { when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 3 -> 180; 6 -> 90; 8 -> 270; else -> 0 } } }.getOrDefault(0)
            val b = shrink(BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { o -> r.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) } }) { o -> r.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) } } ?: return@runCatching null
            hold(upright(b, turn), emptyList(), false)
        }.onFailure { Log.w("Tara", "Couldn't open that picture", it) }.getOrNull()
    }

    private fun shrink(size: BitmapFactory.Options, read: (BitmapFactory.Options) -> Bitmap?): Bitmap? { var n = 1; while (max(size.outWidth, size.outHeight) / (n * 2) >= MOST * 3 / 4) n *= 2; return read(BitmapFactory.Options().apply { inSampleSize = n; inMutable = true }) }
    private fun upright(b: Bitmap, turn: Int): Bitmap { val k = min(1f, MOST.toFloat() / max(b.width, b.height)); if (turn % 360 == 0 && k == 1f) return b; return Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(k, k); postRotate(turn.toFloat()) }, true) }

    private fun hold(b: Bitmap, seen: List<Face>, own: Boolean): Picture {
        dir.mkdirs(); val id = System.currentTimeMillis(); val f = File(dir, "p$id.jpg"); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 94, it) }
        // Only a few are kept. They are in the gallery as well, if she took them.
        dir.listFiles()?.sortedByDescending { it.name }?.drop(6)?.forEach(File::delete)
        val found = lazy { val t = SystemClock.elapsedRealtime(); faces(b).ifEmpty { seen.map { Face(it.x * b.width, it.y * b.height, it.eyes * b.width) } }.also { l -> Log.i("Tara", "Found ${l.size} faces in ${SystemClock.elapsedRealtime() - t} ms") } }
        Log.i("Tara", "Holds a picture of ${b.width} by ${b.height}"); Tara.scope.launch(Dispatchers.Default) { found.value }
        return Picture(id, f, b.width, b.height, found, own).also { p -> held.value = p; look.value = paint(p, SMALL) }
    }

    /** Eyes are what Android's own little detector looks for, and everything else on a head is measured from them. */
    private fun faces(b: Bitmap): List<Face> = runCatching {
        val k = min(1f, 560f / max(b.width, b.height)); val w = (b.width * k).toInt() / 2 * 2; val h = (b.height * k).toInt()
        val s = Bitmap.createScaledBitmap(b, w, h, true).copy(Bitmap.Config.RGB_565, false); val out = arrayOfNulls<FaceDetector.Face>(8); val n = FaceDetector(w, h, 8).findFaces(s, out); val m = android.graphics.PointF()
        out.take(n).filterNotNull().filter { it.confidence() > .4f }.map { it.getMidPoint(m); Face(m.x / k, m.y / k, it.eyesDistance() / k) }
    }.getOrDefault(emptyList())

    /** Changes the picture in her hand. False when there is none. */
    suspend fun change(d: List<Dab>): Boolean { val p = held.value ?: return false; val n = p.with(d); held.value = n; look.value = withContext(Dispatchers.Default) { paint(n, SMALL) }; return true }

    // ---- Out into the world ----

    /** The finished picture as a file that one other app may read. */
    suspend fun out(p: Picture): Uri = withContext(Dispatchers.IO) {
        val d = File(context.cacheDir, "look").apply { mkdirs() }; d.listFiles()?.filter { it.name.startsWith("Tara") }?.forEach(File::delete)
        val f = File(d, "Tara ${p.id % 100000}-${p.dabs.size}.jpg"); if (p.dabs.isEmpty()) p.file.copyTo(f, true) else paint(p, MOST).let { b -> f.outputStream().use { o -> b.compress(Bitmap.CompressFormat.JPEG, 94, o) } }
        FileProvider.getUriForFile(context, "${context.packageName}.look", f)
    }

    /** Puts it into the gallery, in a folder of its own. */
    suspend fun save(p: Picture): Uri? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 29) return@withContext null
        val r = context.contentResolver
        runCatching {
            val v = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, "Tara_${p.id}${if (p.dabs.isEmpty()) "" else "_${p.dabs.size}"}.jpg"); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg"); put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Tara"); put(MediaStore.Images.Media.IS_PENDING, 1) }
            val u = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return@runCatching null
            r.openOutputStream(u)!!.use { o -> if (p.dabs.isEmpty()) p.file.inputStream().use { it.copyTo(o) } else paint(p, MOST).compress(Bitmap.CompressFormat.JPEG, 94, o) }
            r.update(u, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null); u
        }.onFailure { Log.w("Tara", "Couldn't save the picture", it) }.getOrNull()
    }

    // ---- The brush ----

    /** The picture with everything on it, no side longer than [most]. Each change works on what the ones before it left. */
    fun paint(p: Picture, most: Int): Bitmap {
        val raw = BitmapFactory.decodeFile(p.file.path, BitmapFactory.Options().apply { var n = 1; while (max(p.w, p.h) / (n * 2) >= most) n *= 2; inSampleSize = n; inMutable = true })
        val k = min(1f, most.toFloat() / max(raw.width, raw.height))
        var b = (if (k < 1f) Bitmap.createScaledBitmap(raw, (raw.width * k).toInt(), (raw.height * k).toInt(), true) else raw).let { if (it.isMutable && it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, true) }
        val s = b.width.toFloat() / p.w; var faces = if (p.dabs.isEmpty()) emptyList() else p.faces.map { Face(it.x * s, it.y * s, it.eyes * s, it.lean) }
        for (d in p.dabs) when (d) {
            is Dab.Stick -> stick(Canvas(b), d, faces, b.width.toFloat(), b.height.toFloat())
            is Dab.Words -> words(Canvas(b), d, b.width.toFloat(), b.height.toFloat())
            is Dab.Tint -> b = tint(b, d, faces)
            is Dab.Frame -> { val e = min(b.width, b.height) * .035f * d.wide; Canvas(b).drawRect(e / 2, e / 2, b.width - e / 2, b.height - e / 2, Paint().apply { style = Paint.Style.STROKE; strokeWidth = e; color = d.ink }) }
            is Dab.Turn -> { val w = b.width; val h = b.height; b = Bitmap.createBitmap(b, 0, 0, w, h, Matrix().apply { postRotate(d.by.toFloat()) }, true).own(); faces = faces.map { f -> when (d.by) { 90 -> Face(h - f.y, f.x, f.eyes, f.lean + 90); 180 -> Face(w - f.x, h - f.y, f.eyes, f.lean + 180); else -> Face(f.y, w - f.x, f.eyes, f.lean + 270) } } }
            is Dab.Flip -> { val w = b.width; val h = b.height; b = Bitmap.createBitmap(b, 0, 0, w, h, Matrix().apply { if (d.down) postScale(1f, -1f) else postScale(-1f, 1f) }, true).own(); faces = faces.map { f -> if (d.down) Face(f.x, h - f.y, f.eyes, 180 - f.lean) else Face(w - f.x, f.y, f.eyes, -f.lean) } }
            is Dab.Crop -> {
                val c = if (d.square) { val n = min(b.width, b.height); val f = faces.maxByOrNull { it.eyes }; val x = ((f?.x ?: (b.width / 2f)) - n / 2f).toInt().coerceIn(0, b.width - n); val y = ((f?.let { it.y + it.eyes * .8f } ?: (b.height / 2f)) - n / 2f).toInt().coerceIn(0, b.height - n); Rect(x, y, x + n, y + n) } else Rect((d.left * b.width).toInt(), (d.top * b.height).toInt(), (d.right * b.width).toInt(), (d.bottom * b.height).toInt())
                b = Bitmap.createBitmap(b, c.left, c.top, c.width(), c.height()).own(); faces = faces.map { Face(it.x - c.left, it.y - c.top, it.eyes, it.lean) }
            }
        }
        return b
    }
    private fun Bitmap.own() = if (isMutable) this else copy(Bitmap.Config.ARGB_8888, true)

    private val drawn = HashMap<String, List<Stroke>>()
    private fun lines(d: Dab.Stick): List<Stroke>? = d.art?.let { a -> synchronized(drawn) { drawn.getOrPut(a) { Sketch.read(a) } } } ?: (if (d.what == "whiskers") Touchup.WHISKERS else Touchup.stickers[d.what]?.art)?.let { a -> synchronized(drawn) { drawn.getOrPut(d.what) { Sketch.read(a) } } }

    private fun stick(c: Canvas, d: Dab.Stick, faces: List<Face>, w: Float, h: Float) {
        val all = lines(d)
        for (s in Touchup.spots(d, faces, w, h)) {
            c.save(); c.translate(s.x, s.y); c.rotate(s.turn)
            if (all == null) {
                // Every other thing in the world has an emoji.
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = s.wide * .86f; textAlign = Paint.Align.CENTER }; val m = p.fontMetrics; c.drawText(d.what, 0f, -(m.ascent + m.descent) / 2, p)
            } else {
                c.translate(-s.wide / 2, -s.wide / 2)
                if (d.pen) { val pen = pen(all, d.ink ?: Color.WHITE); c.save(); c.translate(s.wide * .012f, s.wide * .018f); Art(pen.map { Stroke(it.at, 0x66000000, it.wide + 5, null, it.closed, it.joined) }).paint(c, s.wide); c.restore(); Art(pen).paint(c, s.wide) }
                else {
                    // A thin white edge, like that of a real sticker, keeps it apart from whatever is behind it.
                    if (d.what !in BARE) Art(all.map { Stroke(it.at, Color.WHITE, (it.ink?.let { _ -> it.wide } ?: 0f) + 30f, it.fill?.let { Color.WHITE }, it.closed, it.joined) }).paint(c, s.wide)
                    Art(d.ink?.let { dye(all, it) } ?: all).paint(c, s.wide)
                }
            }
            c.restore()
        }
    }
    /** Only its outlines, in one colour. Lines that are there for the shading are left out. */
    private fun pen(all: List<Stroke>, ink: Int): List<Stroke> = all.filter { it.ink != null && it.wide >= 18f }.ifEmpty { all }.map { Stroke(it.at, ink, 24f, null, it.closed, it.joined) }
    /** The same thing in another colour: what makes up most of it changes, the small parts stay. */
    private fun dye(all: List<Stroke>, ink: Int): List<Stroke> {
        fun size(s: Stroke): Float { var a = 0f; val p = s.at; for (i in 0 until p.size - 2 step 2) a += p[i] * p[i + 3] - p[i + 2] * p[i + 1]; return abs(a) }
        val main = all.filter { it.fill != null }.groupBy { it.fill }.maxByOrNull { (_, l) -> l.sumOf { size(it).toDouble() } }?.key
        return all.map { if (it.fill != null && it.fill == main) Stroke(it.at, it.ink, it.wide, ink, it.closed, it.joined) else if (main == null && it.ink != null) Stroke(it.at, ink, it.wide, it.fill, it.closed, it.joined) else it }
    }

    private fun words(c: Canvas, d: Dab.Words, w: Float, h: Float) {
        val corner = d.at == Place.LOW_CORNER; val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.DEFAULT, 800, false).takeIf { Build.VERSION.SDK_INT >= 28 } ?: Typeface.DEFAULT_BOLD; textAlign = if (corner) Paint.Align.RIGHT else Paint.Align.CENTER; strokeJoin = Paint.Join.ROUND; letterSpacing = -.01f }
        val room = w * .88f; var size = min(w, h) * (if (corner) .042f else .092f) * d.grow; val lines = ArrayList<String>()
        // As large as fits: long lines break, and only then get smaller.
        while (true) {
            p.textSize = size; lines.clear(); var line = ""
            for (x in d.text.split(' ')) { val more = if (line.isEmpty()) x else "$line $x"; if (p.measureText(more) <= room || line.isEmpty()) line = more else { lines += line; line = x } }
            if (line.isNotEmpty()) lines += line
            if (lines.size <= 3 && lines.all { p.measureText(it) <= room } || size < 14) break; size *= .92f
        }
        val step = size * 1.14f; val x = (if (corner) w * .955f else w / 2) + d.x * w * .2f
        val y0 = when (d.at) { Place.TOP -> h * .06f + size; Place.MIDDLE -> h / 2 - step * (lines.size - 1) / 2 + size * .34f; else -> h * (if (corner) .965f else .94f) - step * (lines.size - 1) } + d.y * h * .2f
        val ink = d.ink ?: Color.WHITE; val light = (Color.red(ink) * 3 + Color.green(ink) * 6 + Color.blue(ink)) / 10 > 110
        for ((i, l) in lines.withIndex()) { val y = y0 + i * step; p.style = Paint.Style.STROKE; p.strokeWidth = size * .16f; p.color = if (light) 0xE6101426.toInt() else 0xF2FFFFFF.toInt(); c.drawText(l, x, y, p); p.style = Paint.Style.FILL; p.color = ink; c.drawText(l, x, y, p) }
    }

    private fun tint(b: Bitmap, d: Dab.Tint, faces: List<Face>): Bitmap {
        val t = d.much
        fun m(vararg v: Float) = ColorMatrix(v)
        fun sat(s: Float) = ColorMatrix().apply { setSaturation(s) }
        fun light(k: Float, add: Float) = m(k, 0f, 0f, 0f, add, 0f, k, 0f, 0f, add, 0f, 0f, k, 0f, add, 0f, 0f, 0f, 1f, 0f)
        val by: ColorMatrix? = when (d.tone) {
            Tone.GREY -> sat(0f).apply { postConcat(light(1.08f, -8f)) }
            Tone.SEPIA, Tone.OLD -> sat(.35f).apply { postConcat(m(1.06f, .04f, 0f, 0f, 16f, 0f, .98f, 0f, 0f, 8f, 0f, 0f, .78f, 0f, 14f, 0f, 0f, 0f, 1f, 0f)) }
            Tone.WARM -> m(1 + .10f * t, 0f, 0f, 0f, 6 * t, 0f, 1 + .02f * t, 0f, 0f, 2 * t, 0f, 0f, 1 - .14f * t, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
            Tone.COOL -> m(1 - .12f * t, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 2 * t, 0f, 0f, 1 + .12f * t, 0f, 8 * t, 0f, 0f, 0f, 1f, 0f)
            Tone.BRIGHT -> light(1 + .16f * t, 16 * t); Tone.DARK -> light(1 - .20f * t, -6 * t); Tone.FADED -> sat(1 - .3f * t).apply { postConcat(light(1 - .2f * t, 42 * t)) }
            Tone.VIVID -> sat(1 + .55f * t); Tone.DULL -> sat((1 - .5f * t).coerceAtLeast(0f)); Tone.STRONG -> light(1 + .3f * t, -38 * t); Tone.NEGATIVE -> m(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)
            else -> null
        }
        if (by != null) { val o = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); Canvas(o).drawBitmap(b, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(by) }); if (d.tone == Tone.OLD) edges(o, .5f); return o }
        when (d.tone) {
            Tone.EDGES -> edges(b, .8f * t)
            Tone.GLOW -> Canvas(b).drawBitmap(misty(b, 26), null, Rect(0, 0, b.width, b.height), Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (90 * t).toInt().coerceIn(0, 200); xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN) })
            Tone.SOFT -> Canvas(b).drawBitmap(misty(b, 60), null, Rect(0, 0, b.width, b.height), Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (110 * t).toInt().coerceIn(0, 220) })
            Tone.BLUR -> behind(b, faces, t)
            Tone.SHARP -> pixels(b, Rect(0, 0, b.width, b.height), max(b.width, b.height) / 3) { p, q -> (p + (p - q) * .9f * t).toInt() }
            // Small unevenness goes, edges stay.
            Tone.SMOOTH -> for (f in faces.ifEmpty { listOf(Face(b.width / 2f, b.height * .4f, min(b.width, b.height) * .16f)) }) { val r = Rect((f.x - f.eyes * 1.5f).toInt(), (f.y - f.eyes * 1.5f).toInt(), (f.x + f.eyes * 1.5f).toInt(), (f.y + f.eyes * 2.2f).toInt()); if (r.intersect(0, 0, b.width, b.height)) pixels(b, r, 90) { p, q -> val gap = abs(p - q); if (gap > 26) p else (p + (q - p) * .62f * t.coerceAtMost(1.3f) * (1 - gap / 26f * .6f)).toInt() } }
            else -> Unit
        }
        return b
    }

    private fun edges(b: Bitmap, much: Float) { val w = b.width.toFloat(); val h = b.height.toFloat(); Canvas(b).drawRect(0f, 0f, w, h, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(w / 2, h / 2, hypot(w, h) / 2, intArrayOf(0, 0, Color.argb((170 * much).toInt().coerceIn(0, 255), 0, 0, 0)), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP) }) }
    /** A blurred copy: made small and softened there, which looks the same and takes a hundredth of the time. */
    private fun misty(b: Bitmap, side: Int): Bitmap { val k = side.toFloat() / max(b.width, b.height); var s = b; while (s.width * .5f > b.width * k) s = Bitmap.createScaledBitmap(s, max(1, s.width / 2), max(1, s.height / 2), true); s = Bitmap.createScaledBitmap(s, max(2, (b.width * k).toInt()), max(2, (b.height * k).toInt()), true); var up = s; while (up.width * 2 < b.width) up = Bitmap.createScaledBitmap(up, up.width * 2, up.height * 2, true); return up }

    /** Blurs what is behind someone. Where they end isn't known exactly, so head and shoulders stay sharp and it fades from there. */
    private fun behind(b: Bitmap, faces: List<Face>, t: Float) {
        val w = b.width; val h = b.height; val soft = misty(b, (52 / t.coerceIn(.6f, 1.6f)).toInt()); val k = max(1, max(w, h) / 420); val mask = Bitmap.createBitmap(w / k + 1, h / k + 1, Bitmap.Config.ARGB_8888); val c = Canvas(mask); c.drawColor(Color.BLACK)
        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
        for (f in faces.ifEmpty { listOf(Face(w / 2f, h * .42f, min(w, h) * .15f)) }) { val x = f.x / k; val y = f.y / k; val e = f.eyes / k; c.drawOval(RectF(x - e * 1.75f, y - e * 2.3f, x + e * 1.75f, y + e * 2.4f), hole); c.drawRoundRect(RectF(x - e * 1.1f, y + e * 1.4f, x + e * 1.1f, y + e * 3.4f), e, e, hole); c.drawRoundRect(RectF(x - e * 3.1f, y + e * 2.7f, x + e * 3.1f, h.toFloat() / k + e * 4), e * 1.5f, e * 1.5f, hole) }
        val fade = misty(mask, 74); val over = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val o = Canvas(over); val all = Rect(0, 0, w, h); o.drawBitmap(soft, null, all, Paint(Paint.FILTER_BITMAP_FLAG)); o.drawBitmap(fade, null, all, Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }); Canvas(b).drawBitmap(over, 0f, 0f, null)
    }

    /** Works out every colour in [r] anew from what it is and what it is on average around there. */
    private inline fun pixels(b: Bitmap, r: Rect, side: Int, f: (Int, Int) -> Int) {
        val soft = Bitmap.createScaledBitmap(misty(b, side), b.width, b.height, true); val n = r.width(); val p = IntArray(n); val q = IntArray(n)
        for (y in r.top until r.bottom) {
            b.getPixels(p, 0, n, r.left, y, n, 1); soft.getPixels(q, 0, n, r.left, y, n, 1)
            for (i in 0 until n) { val a = p[i]; val s = q[i]; p[i] = (0xff shl 24) or (f((a shr 16) and 255, (s shr 16) and 255).coerceIn(0, 255) shl 16) or (f((a shr 8) and 255, (s shr 8) and 255).coerceIn(0, 255) shl 8) or f(a and 255, s and 255).coerceIn(0, 255) }
            b.setPixels(p, 0, n, r.left, y, n, 1)
        }
    }

    private companion object { const val MOST = 2560; const val SMALL = 900; val BARE = setOf("snowflake", "circle", "blush", "tear", "arrow", "wings") }
}
