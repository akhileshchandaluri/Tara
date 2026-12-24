package dev.tara.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as Area
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.tara.app.ui.Glyph
import dev.tara.app.ui.Mood
import dev.tara.app.ui.Round
import dev.tara.app.ui.Star
import dev.tara.app.ui.StarState
import dev.tara.app.ui.Type
import dev.tara.app.ui.Words
import dev.tara.engine.Face
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.abs
import kotlin.math.max

/** What came out of the camera: the file, how far to turn it, and where the camera saw faces, as shares of the upright picture. */
class Shot(val jpeg: ByteArray, val turn: Int, val faces: List<Face>)

/**
 * Tara's own camera. It opens, counts down just long enough to smile, and is gone again. The phone's camera app would want
 * a finger on its button, and everything after that would have to wait for it.
 */
class SnapActivity : ComponentActivity() {
    private val self by lazy { intent.getBooleanExtra(SELF, true) }
    private val thread = HandlerThread("camera"); private lateinit var hand: Handler
    private var device: CameraDevice? = null; private var session: CameraCaptureSession? = null; private var reader: ImageReader? = null
    private var chars: CameraCharacteristics? = null; private var seen: Array<android.hardware.camera2.params.Face> = emptyArray(); private var shot = false
    private var ready by mutableStateOf(false); private var calm by mutableStateOf(false); private var flash by mutableStateOf(false); private var trouble by mutableStateOf<String?>(null)
    private var shape by mutableStateOf(3f / 4f)

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved); enableEdgeToEdge(); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // In a dark room the screen itself is the light for a selfie.
        if (self) window.attributes = window.attributes.apply { screenBrightness = 1f }
        thread.start(); hand = Handler(thread.looper); live = this
        setContent { View() }
    }
    override fun onResume() { super.onResume(); dev.tara.app.phone.Door.arrived(this) }
    override fun onPause() { super.onPause(); dev.tara.app.phone.Door.left(this) }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) { end(null); finish() } }
    override fun onDestroy() { super.onDestroy(); if (live === this) live = null; shut(); thread.quitSafely(); end(null) }
    private fun end(s: Shot?) { waiting?.complete(s) }
    private fun shut() { runCatching { session?.close() }; runCatching { device?.close() }; runCatching { reader?.close() }; session = null; device = null; reader = null }

    // ---- The camera ----

    @SuppressLint("MissingPermission")
    private fun open(v: TextureView, t: SurfaceTexture) {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { trouble = "Tara may not use the camera"; return }
        val m = getSystemService(CameraManager::class.java); val way = if (self) CameraMetadata.LENS_FACING_FRONT else CameraMetadata.LENS_FACING_BACK
        try {
            val all = m.cameraIdList.map { it to m.getCameraCharacteristics(it) }; val (id, c) = all.firstOrNull { it.second[CameraCharacteristics.LENS_FACING] == way } ?: all.firstOrNull() ?: run { trouble = "There is no camera"; return }
            chars = c; val map = c[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]!!
            // The full height of the sensor, and no more pixels than anyone needs: smaller files are ready sooner.
            val big = map.getOutputSizes(ImageFormat.JPEG).filter { it.width * 3 == it.height * 4 }.ifEmpty { map.getOutputSizes(ImageFormat.JPEG).toList() }.let { l -> l.filter { it.width in 1900..4100 }.minByOrNull { abs(it.width - 3200) } ?: l.maxByOrNull { it.width }!! }
            val small = map.getOutputSizes(SurfaceTexture::class.java).filter { abs(it.width.toFloat() / it.height - big.width.toFloat() / big.height) < .02f && it.width <= 1920 }.maxByOrNull { it.width } ?: Size(1280, 960)
            shape = small.height.toFloat() / small.width; t.setDefaultBufferSize(small.width, small.height); v.post { fit(v, small) }
            reader = ImageReader.newInstance(big.width, big.height, ImageFormat.JPEG, 1).apply { setOnImageAvailableListener({ r -> r.acquireLatestImage()?.use { i -> val b = i.planes[0].buffer; val a = ByteArray(b.remaining()).also(b::get); end(Shot(a, 0, faces())); runOnUiThread { finish(); @Suppress("DEPRECATION") overridePendingTransition(0, android.R.anim.fade_out) } } }, hand) }
            m.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { device = d; start(d, Surface(t)) }
                override fun onDisconnected(d: CameraDevice) { d.close(); runOnUiThread { trouble = "Another app took the camera" } }
                override fun onError(d: CameraDevice, e: Int) { d.close(); runOnUiThread { trouble = "The camera doesn’t answer" } }
            }, hand)
        } catch (e: Exception) { Log.w("Tara", "The camera didn't open", e); trouble = "The camera didn’t open" }
    }

    private fun CaptureRequest.Builder.usual() = apply {
        set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        if (chars!![CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]?.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE) == true) set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        if (chars!![CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES]?.contains(CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE) == true) set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE)
        if (!self && chars!![CameraCharacteristics.FLASH_INFO_AVAILABLE] == true) set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH)
    }

    @Suppress("DEPRECATION")
    private fun start(d: CameraDevice, s: Surface) = runCatching {
        d.createCaptureSession(listOf(s, reader!!.surface), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(c: CameraCaptureSession) {
                session = c; var n = 0
                runCatching { c.setRepeatingRequest(d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).usual().apply { addTarget(s) }.build(), object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(a: CameraCaptureSession, r: CaptureRequest, x: TotalCaptureResult) {
                        x[CaptureResult.STATISTICS_FACES]?.let { if (it.isNotEmpty() || ++n % 20 == 0) seen = it }
                        if (!ready) runOnUiThread { if (!ready) { ready = true; Log.i("Tara", "The camera shows something after ${SystemClock.elapsedRealtime() - asked} ms") } }
                        // Light and focus have settled. A picture taken before that is dark or soft.
                        if (!calm) { val e = x[CaptureResult.CONTROL_AE_STATE]; if (e == null || e == CaptureResult.CONTROL_AE_STATE_CONVERGED || e == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED || e == CaptureResult.CONTROL_AE_STATE_LOCKED) runOnUiThread { calm = true } }
                    }
                }, hand) }.onFailure { runOnUiThread { trouble = "The camera didn’t start" } }
            }
            override fun onConfigureFailed(c: CameraCaptureSession) { runOnUiThread { trouble = "The camera didn’t start" } }
        }, hand)
    }.onFailure { runOnUiThread { trouble = "The camera didn’t start" } }

    /** Whichever way the phone is held, the picture stands upright. */
    @Suppress("DEPRECATION")
    private fun upright(): Int { val turn = when (windowManager.defaultDisplay.rotation) { Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }; val own = chars!![CameraCharacteristics.SENSOR_ORIENTATION] ?: 90; return (if (chars!![CameraCharacteristics.LENS_FACING] == CameraMetadata.LENS_FACING_FRONT) own + turn else own - turn + 360) % 360 }

    /** Takes it now. */
    fun shoot() {
        val d = device ?: return; val s = session ?: return; if (shot) return; shot = true; flash = true
        runCatching { s.capture(d.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).usual().apply { addTarget(reader!!.surface); set(CaptureRequest.JPEG_ORIENTATION, 0); set(CaptureRequest.JPEG_QUALITY, 95.toByte()) }.build(), null, hand) }.onFailure { shot = false; flash = false; Log.w("Tara", "No picture came", it) }
        turned = upright()
    }
    private var turned = 0

    /** Where the camera saw faces, turned the way the picture will be. A face is about two and a half times as wide as its eyes are apart. */
    private fun faces(): List<Face> {
        val all = chars?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return emptyList(); last = turned
        return seen.map { f -> val r = f.bounds; val x = r.exactCenterX() / all.width(); val y = r.exactCenterY() / all.height(); val side = max(r.width().toFloat(), r.height().toFloat())
            val (u, v) = when (turned) { 90 -> 1 - y to x; 180 -> 1 - x to 1 - y; 270 -> y to 1 - x; else -> x to y }; val wide = if (turned % 180 == 0) all.width() else all.height(); val high = if (turned % 180 == 0) all.height() else all.width()
            Face(u, v - side * .08f / high, side * .42f / wide) }
    }

    private fun fit(v: TextureView, s: Size) {
        @Suppress("DEPRECATION") val turn = windowManager.defaultDisplay.rotation; if (turn != Surface.ROTATION_90 && turn != Surface.ROTATION_270) return
        val m = Matrix(); val a = RectF(0f, 0f, v.width.toFloat(), v.height.toFloat()); val b = RectF(0f, 0f, s.height.toFloat(), s.width.toFloat()); b.offset(a.centerX() - b.centerX(), a.centerY() - b.centerY()); m.setRectToRect(a, b, Matrix.ScaleToFit.FILL); val k = max(v.height.toFloat() / s.height, v.width.toFloat() / s.width); m.postScale(k, k, a.centerX(), a.centerY()); m.postRotate((90 * (turn - 2)).toFloat(), a.centerX(), a.centerY()); v.setTransform(m)
    }

    // ---- What one sees ----

    @androidx.compose.runtime.Composable
    private fun View() {
        val left = remember { Animatable(1f) }; val star = remember { StarState() }; star.mood = if (flash) Mood.HAPPY else Mood.WORKING; val white = remember { Animatable(0f) }
        val beat = delay ?: if (self) 1500 else 2300; val counts = delay != null
        // Opened ahead of time, it waits until it is certain that a picture is wanted.
        LaunchedEffect(wanted) { if (!wanted) { kotlinx.coroutines.delay(9000); if (!wanted) finish() } }
        LaunchedEffect(ready, held, wanted) { if (ready && !held && wanted) { left.animateTo(0f, tween((beat * left.value).toInt().coerceAtLeast(120), easing = androidx.compose.animation.core.LinearEasing)); var n = 0; while (!calm && n++ < 12) kotlinx.coroutines.delay(60); shoot() } }
        LaunchedEffect(flash) { if (flash) { white.snapTo(.95f); white.animateTo(0f, tween(420)) } }
        BackHandler { end(null); finish() }
        Box(Modifier.fillMaxSize().background(Color(0xFF0B0E16)).safeDrawingPadding()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().aspectRatio(shape).clip(RoundedCornerShape(34.dp)).background(Color(0xFF1A1E2A)).clickable(onClickLabel = "Take it now") { shoot() }) {
                    AndroidView({ c -> TextureView(c).apply { surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) = this@SnapActivity.open(this@apply, s)
                        override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) = Unit
                        override fun onSurfaceTextureDestroyed(s: SurfaceTexture) = true
                        override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
                    } } }, Modifier.fillMaxSize())
                    if (white.value > 0f) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = white.value)))
                }
                Row(Modifier.fillMaxWidth().padding(top = 18.dp, start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(84.dp).clip(CircleShape).clickable(onClickLabel = "Take it now") { shoot() }.semantics { contentDescription = "Take the picture now" }, Alignment.Center) {
                        Canvas(Modifier.fillMaxSize().padding(5.dp)) { drawArc(Color(0x33FFFFFF), 0f, 360f, false, style = Stroke(6.dp.toPx())); drawArc(Color(0xFFFFB020), -90f, 360f * left.value, false, Offset.Zero, Area(size.width, size.height), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round)) }
                        Star(star, 58.dp)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                        Words(trouble ?: if (held) "Take your time" else if (counts && left.value > .02f) "${kotlin.math.ceil(left.value * beat / 1000).toInt()}" else if (self) "Smile" else "Hold it steady", style = Type.line, color = Color.White)
                        Words(if (trouble != null) "Close this and try again." else if (held) "Say “now” or tap the star." else "Say “wait” for more time.", Modifier.padding(top = 2.dp), Type.small, Color(0xFFB9C2D6))
                    }
                    Round(Glyph.CLOSE, "Close the camera", ink = Color.White) { end(null); finish() }
                }
            }
        }
    }

    companion object {
        private const val SELF = "self"
        private var live: SnapActivity? = null; private var waiting: CompletableDeferred<Shot?>? = null; private var asked = 0L; private var last = 0
        private var held by mutableStateOf(false); private var wanted by mutableStateOf(false); /** How long somebody wants to get ready, in milliseconds. */ private var delay by mutableStateOf<Int?>(null)
        /** Whether the camera is open right now. Then "wait" and "now" are about it. */
        val open get() = live != null
        fun steady() { held = true }
        fun now() { live?.runOnUiThread { live?.shoot() } }
        fun stop() { live?.runOnUiThread { live?.finish() } }

        private fun show(c: Context, self: Boolean) { asked = SystemClock.elapsedRealtime(); held = false; last = 0; c.startActivity(Intent(c, SnapActivity::class.java).putExtra(SELF, self).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
        /** Opens the camera while somebody is still saying what they want with the picture. Nothing is taken yet. */
        fun ahead(c: Context, self: Boolean) { if (open || waiting != null) return; wanted = false; show(c, self) }
        /** It turned out that no picture was meant. */
        fun leave() { if (!wanted && waiting == null) stop() }

        /** Opens the camera, takes one picture and closes it again. Null when it was closed before that. */
        suspend fun take(c: Context, self: Boolean, after: Int? = null): Shot? {
            delay = after?.times(1000)
            val d = CompletableDeferred<Shot?>(); waiting?.complete(null); waiting = d; val there = live?.takeIf { !it.isFinishing && !it.shot && it.self == self }
            wanted = true; if (there != null) Log.i("Tara", "The camera was open already, for ${SystemClock.elapsedRealtime() - asked} ms") else { live?.let { l -> l.runOnUiThread { l.finish() }; live = null }; show(c, self) }
            return try { d.await()?.let { Shot(it.jpeg, last, it.faces) } } finally { if (waiting === d) waiting = null }
        }
    }
}
