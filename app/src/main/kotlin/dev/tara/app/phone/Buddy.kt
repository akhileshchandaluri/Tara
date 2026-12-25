package dev.tara.app.phone

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.onClick
import dev.tara.app.ui.fibres
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.tara.app.AskActivity
import dev.tara.app.MainActivity
import dev.tara.app.Shell
import dev.tara.app.Tara
import dev.tara.app.data.Pick
import dev.tara.app.data.Status
import dev.tara.app.run.Check
import dev.tara.app.run.Live
import dev.tara.app.ui.Allow
import dev.tara.app.ui.Glide
import dev.tara.app.ui.Glyph
import dev.tara.app.ui.Icon
import dev.tara.app.ui.Line
import dev.tara.app.ui.LocalPaints
import dev.tara.app.ui.Mood
import dev.tara.app.ui.Press
import dev.tara.app.ui.Round
import dev.tara.app.ui.Rush
import dev.tara.app.ui.Star
import dev.tara.app.ui.StarState
import dev.tara.app.ui.Tinted
import dev.tara.app.ui.Tone
import dev.tara.app.ui.Type
import dev.tara.app.ui.Words
import dev.tara.app.ui.out
import dev.tara.app.ui.pictures
import dev.tara.app.ui.glyph
import dev.tara.app.ui.hit
import dev.tara.engine.Act
import dev.tara.engine.Box as Area
import dev.tara.engine.Domain
import dev.tara.engine.Routine
import dev.tara.engine.Say
import dev.tara.engine.domain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/**
 * Tara outside her own app. She waits at the edge of the screen, flies to whatever she is about to press so it is
 * always clear what is happening, and says in a bubble what she did, with a way to take it back.
 */
class Buddy(private val h: Hands) : LifecycleOwner, SavedStateRegistryOwner {
    private val life = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = life
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    private val wm = h.getSystemService(WindowManager::class.java)
    private val d = h.resources.displayMetrics.density
    private val box = (SIZE * d).toInt()

    private var dock: ComposeView? = null
    private var sky: ComposeView? = null
    private val at = Animatable(Offset.Zero, Offset.VectorConverter)
    private var rings by mutableStateOf(0)
    private var ringAt = Offset.Zero
    private var away by mutableStateOf(false)
    private var teaching by mutableStateOf(false)
    /** The result whose bubble has been read or has had its time. */
    private var told by mutableStateOf(0L)
    private var hidden = false
    private var home: Job? = null
    /** What is drawn over the screen: numbers to say, something circled, a move to make. None of it can be touched. */
    private var badges by mutableStateOf<List<Area>>(emptyList())
    private var ringed by mutableStateOf<Area?>(null)
    private var arrow by mutableStateOf<IntArray?>(null)
    private var fade: Job? = null
    /** Rows of the screen she keeps clear of, such as a game board. */
    private var keep: IntRange? = null
    private val marking get() = badges.isNotEmpty() || ringed != null || arrow != null

    private val watch = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { refresh(); if (i.action == Intent.ACTION_USER_PRESENT) Tara.fresh() }
    }

    init {
        saved.performRestore(null)
        life.currentState = Lifecycle.State.RESUMED
        val f = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON) }
        if (Build.VERSION.SDK_INT >= 33) h.registerReceiver(watch, f, Context.RECEIVER_NOT_EXPORTED) else h.registerReceiver(watch, f)
        // What was read inside the app isn't told again over the next one.
        scope.launch { Door.showing.collect { on -> if (!on) Tara.runner.live.value?.let { l -> if (!l.busy && l.check == null && l.pick == null && l.outcomes.isNotEmpty() && l.last?.status != Status.NEEDS) { told = l.id; refresh() } } } }
        scope.launch { combine(Door.showing, Tara.runner.live, Tara.store.prefs.flow, Tara.ears.state) { _, _, _, _ -> }.collect { refresh() } }
    }

    private fun size() = h.resources.displayMetrics.let { m -> if (Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds.let { it.width() to it.height() } else m.widthPixels to m.heightPixels }
    private val still get() = Tara.store.prefs.value.calm || !ValueAnimator.areAnimatorsEnabled()

    // ---- Where she sits ----

    /** Where she sits while something is being shown, so that neither she nor her bubble lies on it. */
    private var dodge: Float? = null
    private fun seat(): Offset {
        val (w, t) = size(); val p = Tara.store.prefs.value
        keep?.let { k -> return Offset(if (p.left) box / 2f + 4 * d else w - box / 2f - 4 * d, if (above(k)) (k.first - box * .62f).coerceAtLeast(box * 1f) else (k.last + box * .62f).coerceAtMost(t - box * 1f)) }
        return Offset(if (p.left) box / 2f - 6 * d else w - box / 2f + 6 * d, (t * (dodge ?: p.seat)).coerceIn(box * 1.2f, t - box * 1.2f))
    }
    private fun above(k: IntRange) = k.first > size().second - k.last
    /** In the lower half her bubble opens upwards, so it never runs off the screen. Beside a board it opens away from it. */
    private fun low() = keep?.let(::above) ?: ((dodge ?: Tara.store.prefs.value.seat) > .5f)

    /** Moves her off some rows of the screen, or back to her usual seat. */
    fun avoid(rows: IntRange?) { if (rows == keep) return; keep = rows; scope.launch { refresh() } }

    private fun place(p: WindowManager.LayoutParams, c: Offset = seat()) = p.apply {
        val (w, t) = size()
        val left = Tara.store.prefs.value.left
        gravity = (if (low()) Gravity.BOTTOM else Gravity.TOP) or (if (left) Gravity.LEFT else Gravity.RIGHT)
        x = (if (left) c.x - box / 2 else w - c.x - box / 2).toInt()
        y = (if (low()) t - c.y - box / 2 else c.y - box / 2).toInt()
    }

    private fun params(w: Int, t: Int, flags: Int) = WindowManager.LayoutParams(w, t, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT).apply {
        title = "Tara"
        if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    private fun view(content: @Composable () -> Unit) = ComposeView(h).apply {
        setViewTreeLifecycleOwner(this@Buddy); setViewTreeSavedStateRegistryOwner(this@Buddy)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        setContent { Shell(content) }
    }

    /** Set once she has been taken away for good. */
    private var over = false
    /** Shows or hides her for the moment the phone is in. She never sits over Tara's own screens or the lock screen. */
    fun refresh() {
        if (over) return
        val l = Tara.runner.live.value
        val locked = h.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val want = !locked && !shy && (teaching || !Door.showing.value && (Tara.store.prefs.value.companion || note != null || Tara.ears.state.value == Ears.State.HEARING || l != null && !l.faint && l.id != told && (l.busy || l.check != null || l.pick != null || l.outcomes.isNotEmpty())))
        if (want && dock == null) runCatching {
            dock = view { Dock() }.also { v ->
                // A touch anywhere else while she works means the person wants the phone back.
                @Suppress("ClickableViewAccessibility") v.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { if (h.leading || h.hers(e.eventTime, e.deviceId)) Unit else { android.util.Log.i("Tara", "Touched from outside: ${h.why(e.eventTime)}, device ${e.deviceId}, source ${e.source}, flags ${e.flags}, at ${e.rawX} ${e.rawY}"); Tara.runner.touched() } }; false }
                wm.addView(v, place(params(WRAP, WRAP, WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)))
            }
        }.onFailure { dock = null }
        else if (!want) dock?.let { v -> dock = null; runCatching { wm.removeView(v) } }
        else dock?.let { v -> runCatching { wm.updateViewLayout(v, place(v.layoutParams as WindowManager.LayoutParams)) } }
    }

    fun remove() {
        over = true
        runCatching { h.unregisterReceiver(watch) }
        scope.cancel()
        dock?.let { runCatching { wm.removeView(it) } }; dock = null
        ground()
        life.currentState = Lifecycle.State.DESTROYED
    }

    /**
     * Android is asking something, or a photo is being chosen. Android's buttons take no touch that has to go through another
     * window, not even beside it, so she is gone until that is over. The same goes for the phone's settings, unless she is at
     * work there herself.
     */
    private var shy = false
    fun shy(on: Boolean) {
        if (shy == on) return; shy = on; ground(); refresh()
        if (on) scope.launch { do delay(280) while (inTheWay()); shy(false) }
    }

    /** Whether something is open right now that she must not lie on. */
    fun inTheWay(app: String? = h.front()): Boolean = dev.tara.app.PickActivity.open || app != null && (dev.tara.app.agent.Worker.asks(app) || dev.tara.app.agent.Worker.settings(app) && Tara.runner.live.value?.let { it.busy || it.check != null || it.pick != null } != true)

    /** Out of the picture for a moment, so she isn't in anyone's screenshot. */
    fun hide(ms: Long) { hidden = true; show(false); scope.launch { delay(ms); hidden = false; show(true) } }
    private fun show(on: Boolean) { val v = if (on) View.VISIBLE else View.INVISIBLE; dock?.visibility = v; sky?.visibility = v }

    // ---- Flying ----

    private fun ground() { away = false; if (!marking) sky?.let { v -> sky = null; runCatching { wm.removeView(v) } } }
    private fun rise(): Boolean {
        if (sky == null) runCatching { sky = view { Sky() }.also { wm.addView(it, params(MATCH, MATCH, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)) } }.onFailure { sky = null }
        return sky != null
    }

    private var clearUntil = 0L
    /** Lets a touch pass through her if she happens to sit where it lands. */
    suspend fun letThrough(at: IntArray) = withContext(AndroidUiDispatcher.Main) {
        val v = dock ?: return@withContext
        val o = IntArray(2); v.getLocationOnScreen(o)
        val hit = (at.indices step 2).any { i -> at[i] in o[0] - 6..o[0] + v.width + 6 && at[i + 1] in o[1] - 6..o[1] + v.height + 6 }
        if (!hit) return@withContext
        val p = v.layoutParams as WindowManager.LayoutParams
        p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(v, p) }
        withFrameNanos { }; withFrameNanos { }; delay(24)
        // Touches can follow one another quickly. She becomes solid again only after the last of them.
        clearUntil = android.os.SystemClock.uptimeMillis() + 900
        scope.launch { while (true) { val left = clearUntil - android.os.SystemClock.uptimeMillis(); if (left <= 0) break; delay(left) }; p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv(); if (dock === v) runCatching { wm.updateViewLayout(v, p) } }
    }

    fun badges(all: List<Area>) { scope.launch { badges = all; if (all.isNotEmpty()) rise() else ground() } }
    /** Circles something for a moment, and flies there so it is found at once. */
    suspend fun ring(b: Area, ms: Long = 3200) {
        withContext(AndroidUiDispatcher.Main) { ringed = b; rise(); fade?.cancel(); fade = scope.launch { delay(ms); ringed = null; ground() } }
        fly(b.x, b.bottom)
    }
    /** Circles what the person is to press, until they have. Null takes the circle away. */
    suspend fun lead(b: Area?) {
        withContext(AndroidUiDispatcher.Main) { fade?.cancel(); dodge = b?.let { if (it.y > size().second / 2) .15f else .82f }; ringed = b; if (b != null) rise() else ground(); refresh() }
        if (b != null) fly(b.x, b.bottom)
    }
    /** Shows a move on a board, from one square to another. Stays until it is taken away. */
    fun arrow(at: IntArray?) { scope.launch { arrow = at; if (at != null) rise() else ground() } }

    private var flight: kotlinx.coroutines.Job? = null
    /** Flies to what is being pressed. Only for the eye: the press doesn't wait for her to arrive. */
    fun fly(x: Int, y: Int) {
        if (still || dock == null || hidden || shy) return
        val to = Offset(x.toFloat(), y.toFloat()); val before = flight
        flight = scope.launch(AndroidUiDispatcher.Main) {
            before?.cancel(); home?.cancel()
            // Whatever happens to the job on the way, she comes home again.
            try {
                if (!away) {
                    at.snapTo(seat())
                    if (!rise()) return@launch
                    withFrameNanos { }
                    away = true
                }
                val far = hypot(to.x - at.value.x, to.y - at.value.y) / size().second
                at.animateTo(to, tween((80 + far * 80).toInt().coerceIn(80, 150), easing = Rush))
                ringAt = to; rings++
                home = scope.launch { delay(850); at.animateTo(seat(), tween(220, easing = Glide)); ground() }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        }
    }

    @Composable
    private fun Sky() {
        val star = remember { StarState() }
        star.mood = Mood.WORKING
        val p = LocalPaints.current
        val ring = remember { Animatable(1f) }
        LaunchedEffect(rings) { if (rings > 0) { ring.snapTo(0f); ring.animateTo(1f, tween(360)) } }
        val pulse = remember { Animatable(0f) }
        LaunchedEffect(ringed, arrow) { if ((ringed != null || arrow != null) && !still) { pulse.snapTo(0f); pulse.animateTo(1f, spring(dampingRatio = .55f, stiffness = 260f)) } else pulse.snapTo(1f) }
        val ink = remember(p) { android.graphics.Paint().apply { isAntiAlias = true; color = p.onStar.toArgb(); textSize = 12.5f * d; textAlign = android.graphics.Paint.Align.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD } }
        Box(Modifier.fillMaxSize().drawBehind {
            ringed?.let { b ->
                val g = (8 + 26 * (1 - pulse.value)) * d
                drawRoundRect(p.star, Offset(b.left - g, b.top - g), androidx.compose.ui.geometry.Size(b.width + 2 * g, b.height + 2 * g), androidx.compose.ui.geometry.CornerRadius(minOf(b.height / 2f + g, 26 * d)), Stroke(5 * d), pulse.value.coerceIn(0f, 1f))
            }
            arrow?.let { a ->
                val from = Offset(a[0].toFloat(), a[1].toFloat()); val to = Offset(a[2].toFloat(), a[3].toFloat()); val v = to - from; val long = v.getDistance().coerceAtLeast(1f); val u = v / long; val n = Offset(-u.y, u.x)
                val head = 24 * d; val end = from + v * pulse.value.coerceIn(0f, 1f)
                drawCircle(p.star, 15 * d, from, .9f, Stroke(5 * d)); drawLine(p.star, from + u * (15 * d), end - u * (head * .8f), 9 * d, androidx.compose.ui.graphics.StrokeCap.Round, alpha = .9f)
                drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(end.x, end.y); (end - u * head + n * (head * .62f)).let { lineTo(it.x, it.y) }; (end - u * head - n * (head * .62f)).let { lineTo(it.x, it.y) }; close() }, p.star)
            }
            if (badges.isNotEmpty()) drawIntoCanvas { c -> badges.forEachIndexed { i, b ->
                val w = (if (i < 9) 22 else 29) * d; val t = 20 * d; val x = (b.left + 3 * d).coerceIn(2f, size.width - w - 2); val y = (b.top + 3 * d).coerceIn(2f, size.height - t - 2)
                drawRoundRect(p.star, Offset(x, y), androidx.compose.ui.geometry.Size(w, t), androidx.compose.ui.geometry.CornerRadius(8 * d)); c.nativeCanvas.drawText("${i + 1}", x + w / 2, y + t / 2 + 4.6f * d, ink)
            } }
            if (ring.value < 1f) drawCircle(p.star, (18 + 40 * ring.value) * d, ringAt, alpha = 1 - ring.value, style = Stroke(5 * d * (1 - ring.value) + 1)) }) {
            // She lands just below and beside the spot, so what she presses stays visible.
            if (away) Box(Modifier.graphicsLayer { translationX = at.value.x - box / 2 + 14 * d; translationY = at.value.y - box / 2 + 16 * d }) { Star(star, SIZE.dp) }
        }
    }

    // ---- Talking ----

    /** Something needs a yes. [refresh] brings her out even if she is usually hidden, and [Dock] shows the question. */
    fun ask(c: Check?, p: Pick?) { refresh() }
    fun asked() = refresh()

    fun teach() { teaching = true; refresh() }

    private fun learned(keep: Boolean) {
        val name = h.recorder.name
        val steps = h.recorder.finished()
        h.recorder.stop(); teaching = false
        if (keep && steps.isNotEmpty()) {
            Tara.runner.made.value = Routine.taught(Routine("r" + System.currentTimeMillis().toString(36), name.orEmpty(), steps.map { Act.Touch(it) }, made = System.currentTimeMillis()))
            h.startActivity(Intent(h, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        Tara.runner.dismiss(); refresh()
    }

    private fun open() { told = Tara.runner.live.value?.id ?: 0; h.startActivity(Intent(h, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }

    /** A few words on the edge of the screen, for a moment, about herself. */
    private var note by mutableStateOf<String?>(null)
    fun say(text: String) { scope.launch { note = text; refresh(); delay(2600); note = null; refresh() } }

    @Composable
    private fun Dock() {
        val live by Tara.runner.live.collectAsState()
        val prefs by Tara.store.prefs.flow.collectAsState()
        val ears by Tara.ears.state.collectAsState()
        val heard by Tara.ears.words.collectAsState()
        val loud by Tara.ears.level.collectAsState()
        val star = remember { StarState() }
        val l = live?.takeIf { it.id != told && !it.faint }
        val hearing = (ears == Ears.State.HEARING || ears == Ears.State.SETTLING) && heard.isNotBlank()
        val waits = l != null && (l.check != null || l.pick != null || l.asks != null || l.gap != null && !l.busy)
        val talking = teaching || hearing || note != null || l != null && (l.busy || waits || l.outcomes.isNotEmpty())
        star.mood = when { teaching || ears == Ears.State.HEARING -> Mood.LISTENING; l == null -> Mood.IDLE; waits || l.held != null -> Mood.ASKING; l.busy -> Mood.WORKING; l.last?.status == Status.FAILED -> Mood.SORRY; l.last?.status == Status.NEEDS -> Mood.ASKING; else -> Mood.HAPPY }
        star.gaze = Offset(if (prefs.left) .7f else -.7f, .1f)
        LaunchedEffect(loud) { if (ears == Ears.State.HEARING) star.hear(loud) }
        // Short news goes away by itself. Anything to read stays until it is closed.
        LaunchedEffect(l?.id, l?.busy, l?.outcomes?.size) { val o = l?.last; if (l != null && !l.busy && o != null && o.status != Status.NEEDS && o.big.length < 90 && o.mail == null) { delay(when { /* A warning wants to be read by somebody who is in no hurry. */ o.warns -> 20_000L; l.pictures && !l.out -> 15_000L; l.outcomes.any { it.undo != null } || o.status == Status.FAILED || o.status == Status.STOPPED && o.small != null -> 7500L; o.status == Status.DONE && (o.act is Act.Scroll || o.act is Act.Zoom || o.act is Act.Press) -> 700L; l.small || o.status == Status.DONE && (o.act is Act.Tap || o.act is Act.Media || o.act is Act.Open || o.act is Act.Type) -> 1900L; l.steps.isNotEmpty() -> 9000L; else -> 3500L }); told = l.id; refresh() } }

        val tuck by animateFloatAsState(if (talking) 0f else 1f, spring(stiffness = 300f), label = "tuck")
        var moving by remember { mutableStateOf(false) }
        val face = @Composable {
            Box(Modifier.size(SIZE.dp).graphicsLayer { alpha = if (away) 0f else 1f; translationX = tuck * 10 * d * if (prefs.left) -1 else 1 }
                .drawBehind {
                    drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color(0x55040F18), androidx.compose.ui.graphics.Color.Transparent), center + Offset(0f, 5 * d), size.width * .56f), size.width * .56f, center + Offset(0f, 5 * d))
                    // While she listens a ring moves with the voice, so it is plain that the microphone is open.
                    if (ears != Ears.State.OFF) drawCircle(LocalRing, size.width * (.47f + .05f * loud), style = Stroke((1.6f + 3.4f * loud) * d), alpha = .85f)
                }
                .pointerInput(Unit) {
                    var c = Offset.Zero
                    detectDragGestures({ c = seat(); moving = true }, {
                        moving = false
                        val (w, t) = size()
                        Tara.store.prefs.change { it.copy(left = c.x < w / 2, seat = (c.y / t).coerceIn(.08f, .9f)) }
                        refresh()
                    }, { moving = false; refresh() }) { e, by ->
                        e.consume(); c += by
                        dock?.let { v -> runCatching { wm.updateViewLayout(v, place(v.layoutParams as WindowManager.LayoutParams, c)) } }
                    }
                }
                // One tap opens her or stops her. Holding her pauses the listening and watching, or wakes her again.
                .pointerInput(Unit) { detectTapGestures(onLongPress = { val on = !Tara.store.prefs.value.awake; Tara.wake(on); Tara.phone.buzz(); say(if (on) (if (Tara.ears.state.value == Ears.State.OFF) "Awake, but Tara can’t hear yet. Open her to allow the microphone." else "Listening until you pause her") else "Paused. Hold her to wake her") }, onTap = { if (Tara.runner.live.value?.busy == true) Tara.runner.stop() else open() }) }
                .semantics { contentDescription = if (l?.busy == true) "Tara is working. Tap to stop." else "Ask Tara. Hold to ${if (prefs.awake) "pause" else "wake"} her."; onClick("Ask Tara") { if (Tara.runner.live.value?.busy == true) Tara.runner.stop() else open(); true } }) { Star(star, SIZE.dp) }
        }
        val bubble = @Composable { if (!moving) { when { teaching -> Teaching(); hearing && !waits -> Heard(heard); l != null && (l.busy || waits || l.outcomes.isNotEmpty()) -> Bubble(l); note != null -> Frame(LocalPaints.current.raised, LocalPaints.current.ink) { Words(note!!, Modifier.padding(horizontal = 18.dp, vertical = 14.dp), Type.strong) } } } }
        Column(horizontalAlignment = if (prefs.left) Alignment.Start else Alignment.End) { if (low()) { bubble(); face() } else { face(); bubble() } }
    }

    @Composable
    private fun Frame(back: androidx.compose.ui.graphics.Color, ink: androidx.compose.ui.graphics.Color, content: @Composable () -> Unit) {
        val left = Tara.store.prefs.value.left; val low = low()
        // The corner nearest to her stays sharp, which is what makes it hers.
        val shape = RoundedCornerShape(if (left && !low) 6.dp else 26.dp, if (!left && !low) 6.dp else 26.dp, if (!left && low) 6.dp else 26.dp, if (left && low) 6.dp else 26.dp)
        Box(Modifier.padding(horizontal = 14.dp, vertical = 11.dp).widthIn(max = 324.dp).shadow(8.dp, shape, ambientColor = androidx.compose.ui.graphics.Color(0x6604121F), spotColor = androidx.compose.ui.graphics.Color(0x8804121F)).clip(shape).background(back)
            .drawBehind { drawRect(androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = .22f), androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color.Black.copy(alpha = .07f)))); fibres(alpha = .22f) }.semantics { liveRegion = LiveRegionMode.Polite }) { Tinted(ink, content) }
    }

    @Composable
    private fun Heard(words: String) = Frame(LocalPaints.current.raised, LocalPaints.current.ink) { Words(words.replaceFirstChar(Char::uppercase), Modifier.padding(horizontal = 18.dp, vertical = 14.dp), Type.line, lines = 5) }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Bubble(l: Live) {
        val p = LocalPaints.current
        val run = Tara.runner
        val name = { id: String -> Tara.store.routine(id)?.name ?: "Routine" }
        val o = l.last
        val g = p.of(l.acts.getOrNull(if (l.busy) l.step else 0)?.domain ?: Domain.APPS)
        val done = !l.busy && o != null && (o.status == Status.DONE || l.undone) || l.words != null
        val close = { told = l.id; refresh() }
        val art = l.art ?: o?.art?.let { n -> remember(n) { Tara.store.art(n)?.let(dev.tara.engine.Sketch::read) } }
        val waiting by run.aside.collectAsState()
        Frame(if (done) g.solid else g.pale, if (done) g.on else g.deep) {
            when {
                // The picture and what happens with it, side by side, down to the question whether it may go out.
                l.pictures && l.pick == null && l.asks == null && l.held == null && o?.need == null -> Column(Modifier.padding(start = 13.dp, end = 8.dp, top = 13.dp, bottom = 13.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        dev.tara.app.ui.Print(104.dp, 138.dp, edge = 3.dp); Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f, false).padding(top = 2.dp)) {
                            Words(l.check?.big ?: if (l.busy) l.saying ?: Say.plan(l.acts[l.step], name = name).big else o?.big.orEmpty(), style = if (l.check != null) Type.line else Type.strong, lines = 4)
                            (l.check?.small ?: if (!l.busy) o?.small else null)?.let { Words(it, Modifier.padding(top = 3.dp), Type.small, lines = 4) }
                            if (l.busy && l.check == null) l.acts.forEachIndexed { i, a -> if (i > l.step - 2 && i != l.step && i < l.step + 3) Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (i < l.step) Glyph.CHECK else a.glyph, size = 14.dp, pen = 2.4f); Spacer(Modifier.width(6.dp)); Words(l.outcomes.getOrNull(i)?.big ?: Say.plan(a, name = name).big, style = Type.small, lines = 2) } }
                        }
                        if (l.busy && l.check == null) Round(Glyph.STOP, "Stop", icon = 18.dp) { run.stop() } else if (!l.busy) Round(Glyph.CLOSE, "Close", icon = 16.dp, act = close)
                    }
                    if (l.check != null) FlowRow(Modifier.padding(top = 13.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { Press(l.check.yes, tone = Tone.MAIN) { run.say(true) }; Press("Not now") { run.say(false) } }
                    else if (!l.busy && o != null) FlowRow(Modifier.padding(top = 13.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { dev.tara.app.ui.Shown(l, o, stage = false); if (!l.out && l.outcomes.any { it.undo != null && it.status == Status.DONE }) Press("Undo", glyph = Glyph.UNDO) { run.undo(l.id) } }
                }
                art != null && l.check == null && l.pick == null -> Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Words(if (l.busy) l.saying ?: "Drawing" else o?.big ?: "", Modifier.weight(1f).padding(start = 6.dp), Type.strong, lines = 2); if (l.busy) Round(Glyph.STOP, "Stop", icon = 16.dp) { run.stop() } else Round(Glyph.CLOSE, "Close", icon = 16.dp, act = close) }
                    dev.tara.app.ui.Easel(art, 262.dp, ready = l.art == null)
                    if (!l.busy && o?.art != null) { var kept by remember(l.id) { mutableStateOf(false) }; Press(if (kept) "Saved to Photos" else "Save", Modifier.padding(top = 12.dp), if (kept) Glyph.CHECK else Glyph.DOWNLOAD) { scope.launch { kept = Tara.phone.savePicture(dev.tara.app.ui.Art(art), o.big) != null } } }
                }
                l.check != null -> Column(Modifier.padding(18.dp)) {
                    Words(l.check.big, style = Type.line)
                    l.check.small?.let { Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) { Words(it, Modifier.padding(top = 4.dp)) } }
                    FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { Press(l.check.yes, tone = Tone.MAIN) { run.say(true) }; Press("Not now") { run.say(false) } }
                }
                l.pick != null -> Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                    Words(l.pick.ask, style = Type.line)
                    Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) { l.pick.options.forEachIndexed { i, r -> Line(r.title, r.sub, act = { run.say(i) }) } }
                    Press(l.pick.none, Modifier.padding(top = 4.dp)) { run.say(-1) }
                }
                l.asks != null -> Column(Modifier.padding(18.dp)) {
                    Words(l.asks, style = Type.line); Words(if (Tara.ears.state.value != Ears.State.OFF) "Just say it, or type it." else "Type the answer, or hold her to talk.", Modifier.padding(top = 4.dp), Type.small)
                    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) { Press("Type it", glyph = Glyph.KEYBOARD, tone = Tone.MAIN) { h.startActivity(Intent(h, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }; Press("Stop") { run.stop() } }
                }
                // One thing is still missing: who, when, or which of two. A tap or a word is enough.
                l.gap != null && !l.busy -> Column(Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Words(l.gap.ask, Modifier.weight(1f).padding(top = 8.dp), Type.line, lines = 3); Round(Glyph.CLOSE, "Close", icon = 16.dp, act = { run.dismiss(); close() }) }
                    if (Tara.ears.state.value != Ears.State.OFF) Words(if (l.gap.choices.isEmpty()) "Just say it, or type it." else "Say it or tap it.", Modifier.padding(top = 2.dp), Type.small)
                    FlowRow(Modifier.padding(top = 12.dp, end = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                        if (l.gap.choices.isEmpty()) Press("Type it", glyph = Glyph.KEYBOARD, tone = Tone.MAIN) { h.startActivity(Intent(h, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
                        l.gap.choices.take(5).forEach { c -> Press(c.label) { val said = l.gap.with(c.say); scope.launch { val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Tara.read(said) }; run.run(r) } } }
                    }
                }
                l.held != null -> Column(Modifier.padding(18.dp)) {
                    Words(if (l.held.length < 24) l.held else "Your turn", style = Type.line); Words(if (l.held.length < 24) "Tara waits. Go on when you’re ready." else l.held, Modifier.padding(top = 4.dp))
                    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) { Press("Go on", glyph = Glyph.PLAY, tone = Tone.MAIN) { run.goOn() }; Press("Stop") { run.stop() } }
                }
                !l.busy && !l.small && o != null && o.status == Status.DONE && l.steps.isNotEmpty() && o.big.length < 220 -> Column(Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Words(o.big, Modifier.weight(1f).padding(top = 8.dp), if (o.big.length > 90) Type.strong else Type.line, lines = 12); Round(Glyph.CLOSE, "Close", icon = 16.dp, act = close) }
                    o.small?.let { Words(it, Modifier.padding(top = 2.dp, end = 10.dp), Type.small) }
                }
                // Done, as far as anyone can see. That she still makes sure is her own business.
                l.busy && l.seems != null -> Row(Modifier.padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) { Words(l.seems, style = Type.strong, lines = 2) }
                l.words != null || !l.busy && o != null && o.big.length >= 90 -> Column(Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Words(l.text, Modifier.weight(1f), Type.small, lines = 1); if (l.busy) Round(Glyph.STOP, "Stop", icon = 16.dp) { run.stop() } else Round(Glyph.CLOSE, "Close", icon = 16.dp, act = close) }
                    Column(Modifier.padding(end = 10.dp).heightIn(max = 320.dp).verticalScroll(rememberScrollState())) { Words(l.words ?: o!!.big, style = Type.body) }
                    if (!l.busy) FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { o!!.mail?.let { m -> Press("Open in mail", glyph = Glyph.MAIL, tone = Tone.MAIN) { run.begin(l.text, listOf(Act.Mail(m.who, m.subject, m.body))) } }; Press("Copy", glyph = Glyph.COPY) { Tara.phone.copy(o.big); close() }; if (l.outcomes.any { it.undo != null }) Press("Undo", glyph = Glyph.UNDO) { run.undo(l.id) } }
                }
                l.busy -> Column(Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = if (l.plan != null) 12.dp else 6.dp)) {
                    val a = l.acts.getOrNull(l.step)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (a != null) { Icon(a.glyph, size = 22.dp); Spacer(Modifier.width(11.dp)) }
                        Column(Modifier.weight(1f, false)) { Words(l.saying ?: a?.let { Say.plan(it, name = name).big } ?: "Working", style = Type.strong, lines = 2); if (l.acts.size > 1) Words("${l.step + 1} of ${l.acts.size}", style = Type.small) }
                        if (run.handsOn) Round(Glyph.PAUSE, "Pause", icon = 18.dp) { run.hold("Paused") }
                        Round(Glyph.STOP, "Stop", icon = 18.dp) { run.stop() }
                    }
                    l.plan?.let { Words(it, Modifier.padding(end = 12.dp, top = 2.dp), Type.small, lines = 3) }
                    if (l.next.isNotEmpty()) Words("Then: " + l.next.joinToString(", then "), Modifier.padding(end = 12.dp, top = 3.dp), Type.small, lines = 2)
                    if (l.steps.isNotEmpty()) Row(Modifier.padding(top = 9.dp, end = 12.dp), Arrangement.spacedBy(4.dp)) { l.steps.takeLast(16).forEach { s -> Box(Modifier.size(if (s.ok) 9.dp else 6.dp).clip(RoundedCornerShape(3.dp)).background(if (s.ok) g.solid else g.deep.copy(alpha = .4f))) } }
                }
                o?.status == Status.NEEDS && o.need != null -> Column(Modifier.padding(18.dp)) {
                    Words(Allow.title(o.need), style = Type.line); o.small?.let { Words(it, Modifier.padding(top = 4.dp)) }
                    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
                        // This one is only a yes, and nobody has to leave their app for it.
                        if (o.need == dev.tara.app.data.Need.ONLINE) Press("Allow lookups", tone = Tone.MAIN) { run.lookUp() } else Press("Open Tara", tone = Tone.MAIN) { h.startActivity(Intent(h, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        Press("Not now", act = close)
                    }
                }
                o != null -> Column {
                Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (l.undone) Glyph.UNDO else if (o.warns) Glyph.CARE else if (o.status == Status.STOPPED) Glyph.STOP else if (o.status == Status.FAILED) Glyph.CLOSE else if (o.status == Status.SENT) Glyph.FORWARD else Glyph.CHECK, size = 20.dp, pen = 2.6f); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f, false).padding(vertical = 6.dp)) {
                        Words(if (l.undone) "Put back" else if (l.acts.size > 1 && o.status == Status.DONE) l.why ?: if (l.acts.size == 2) "Both done" else "All ${l.acts.size} done" else if (o.status == Status.FAILED) Say.plan(o.act, name = name).big else o.big, style = Type.strong, lines = 3)
                        (if (l.undone || l.small) null else o.small)?.let { Words(it, style = Type.small, lines = 6) }
                    }
                    if (!l.undone && l.outcomes.any { it.undo != null && it.status == Status.DONE }) Round(Glyph.UNDO, "Undo", icon = 20.dp) { run.undo(l.id) } else Round(Glyph.CLOSE, "Close", icon = 16.dp, act = close)
                }
                    if (waiting != null) dev.tara.app.ui.Waiting(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp))
                }
            }
        }
    }

    @Composable
    private fun Teaching() {
        val steps by h.recorder.steps.collectAsState()
        val g = LocalPaints.current.of(Domain.APPS)
        Frame(g.pale, g.deep) {
            Column(Modifier.padding(18.dp)) {
                Words(if (steps.isEmpty()) "Do it once, slowly" else "${Say.count(steps.size.toLong(), "step")} so far", style = Type.line)
                Words(steps.lastOrNull()?.let { "Last: ${Say.plan(Act.Touch(it)).big}" } ?: "Open the app and do what Tara should learn. Leave out passwords.", Modifier.padding(top = 2.dp), Type.small, lines = 3)
                Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) { if (steps.isNotEmpty()) Press("Done", glyph = Glyph.CHECK, tone = Tone.MAIN) { learned(true) }; Press("Cancel") { learned(false) } }
            }
        }
    }

    private companion object { val LocalRing = androidx.compose.ui.graphics.Color(0xFFFFB020); const val SIZE = 64; const val WRAP = WindowManager.LayoutParams.WRAP_CONTENT; const val MATCH = WindowManager.LayoutParams.MATCH_PARENT }
}
