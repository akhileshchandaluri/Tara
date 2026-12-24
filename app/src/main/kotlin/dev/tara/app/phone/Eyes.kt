package dev.tara.app.phone

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import android.view.Display
import dev.tara.engine.Scene
import dev.tara.engine.Shield
import dev.tara.engine.play.Pixels
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream

/** A picture of the screen and where it sits on it, for turning a spot on the picture into a spot to touch. */
class Photo(val bitmap: Bitmap, val left: Int, val top: Int) {
    val width get() = bitmap.width
    val height get() = bitmap.height

    /** The picture as numbers, [by] times smaller. */
    fun pixels(by: Int = 2): Pixels {
        val b = if (by <= 1) bitmap else Bitmap.createScaledBitmap(bitmap, width / by, height / by, true)
        val a = IntArray(b.width * b.height); b.getPixels(a, 0, b.width, 0, 0, b.width, b.height)
        for (i in a.indices) a[i] = a[i] and 0xffffff
        return Pixels(b.width, b.height, a)
    }
}

/**
 * Looks at the screen itself, for everything Android has no words for: games, drawings, maps, videos. Pictures are
 * looked at and thrown away. None is ever stored.
 */
class Eyes(private val h: Hands) {
    private val turn = Mutex()
    private var last = 0L
    /** Android only allows a few pictures a second. How long it wants in between is found out by asking. */
    private var gap = 340L
    /** Set when the app in front doesn't allow pictures of itself. */
    var sealed = false; private set

    val able get() = Build.VERSION.SDK_INT >= 30

    /** Takes a picture of the app in front, without Tara in it. */
    suspend fun photo(): Photo? = turn.withLock {
        if (Build.VERSION.SDK_INT < 30) return@withLock null
        sealed = false
        repeat(9) {
            val wait = gap - (SystemClock.uptimeMillis() - last); if (wait > 0) delay(wait)
            last = SystemClock.uptimeMillis()
            val w = if (Build.VERSION.SDK_INT >= 34) h.window() else null
            val box = Rect().also { r -> w?.getBoundsInScreen(r) }
            val alone = w != null && box.width() > 0
            // Newer Androids can picture one window by itself. Older ones picture everything, so Tara steps out for a moment.
            if (!alone) { withContext(Dispatchers.Main) { h.buddy.hide(420) }; delay(48) }
            val out = CompletableDeferred<Any>()
            val done = object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                    val b = runCatching { Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                    r.hardwareBuffer.close(); out.complete(b ?: -1)
                }
                override fun onFailure(code: Int) { out.complete(code) }
            }
            val worker = Dispatchers.Default.asExecutor()
            try { if (alone && Build.VERSION.SDK_INT >= 34) h.takeScreenshotOfWindow(w!!.id, worker, done) else h.takeScreenshot(Display.DEFAULT_DISPLAY, worker, done) } catch (e: Exception) { return@withLock null }
            when (val got = withTimeoutOrNull(2500) { out.await() }) {
                is Bitmap -> {
                    // A page that lies above another one is pictured with room for its shadow, the same on every side.
                    val dx = if (alone) (got.width - box.width()) / 2 else 0; val dy = if (alone) (got.height - box.height()) / 2 else 0
                    if (dx != 0 || dy != 0) android.util.Log.i("Tara", "Picture ${got.width}x${got.height} of a window at $box")
                    return@withLock Photo(got, if (alone) box.left - dx.coerceAtLeast(0) else 0, if (alone) box.top - dy.coerceAtLeast(0) else 0)
                }
                AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> gap = (gap + 90).coerceAtMost(1050)
                6 /* the window doesn't allow it */ -> { sealed = true; return@withLock null }
                else -> delay(60)
            }
        }
        null
    }

    /** Waits until two pictures in a row look the same, for screens that never say that something changed. */
    suspend fun still(most: Long = 2600): Photo? {
        val end = SystemClock.uptimeMillis() + most
        var before = photo() ?: return null; var seen = withContext(Dispatchers.Default) { before.pixels(4).digest() }
        while (SystemClock.uptimeMillis() < end) {
            val now = photo() ?: return before; val d = withContext(Dispatchers.Default) { now.pixels(4).digest() }
            if (Pixels.changed(seen, d) < .012f) return now
            before = now; seen = d
        }
        return before
    }

    /** The picture small enough to send, with everything private painted over. */
    fun small(p: Photo, scene: Scene?, wide: Int = 400): String {
        val k = wide / p.width.toFloat()
        val b = Bitmap.createScaledBitmap(p.bitmap, wide, (p.height * k).toInt(), true).let { if (it.isMutable) it else it.copy(Bitmap.Config.ARGB_8888, true) }
        val shield = Shield(); val ink = Paint().apply { color = Color.BLACK }; val c = Canvas(b)
        scene?.nodes?.forEach { n -> if (scene.visible(n) && (n.password || n.text.isNotBlank() && n.box.area < scene.width.toLong() * scene.height / 3 && shield.hide(n.text) != n.text)) c.drawRect((n.box.left - p.left) * k, (n.box.top - p.top) * k, (n.box.right - p.left) * k, (n.box.bottom - p.top) * k, ink) }
        val out = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 72, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
