package dev.tara.app.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.Tara
import dev.tara.app.data.By
import dev.tara.app.data.Need
import dev.tara.app.data.Outcome
import dev.tara.app.data.Status
import dev.tara.app.phone.Notices
import dev.tara.app.phone.Phone
import dev.tara.app.run.Live
import dev.tara.engine.Act
import dev.tara.engine.Care
import dev.tara.engine.ClockOp
import dev.tara.engine.Fact
import dev.tara.engine.Gap
import dev.tara.engine.MediaOp
import dev.tara.engine.Reading
import dev.tara.engine.RingMode
import dev.tara.engine.Say
import dev.tara.engine.Site
import dev.tara.engine.Sound
import dev.tara.engine.Switch
import dev.tara.engine.canRevert
import dev.tara.engine.care
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Inside the stage everything is drawn in one colour, which flips wherever the solid colour has risen past it. */
fun Modifier.duotone(line: () -> Float, above: () -> Color, below: () -> Color): Modifier = drawWithCache {
    val paint = Paint()
    onDrawWithContent {
        val y = line().coerceIn(0f, size.height)
        fun pass(c: Color, top: Float, bottom: Float) {
            if (bottom - top < .5f) return
            drawIntoCanvas { k ->
                paint.colorFilter = ColorFilter.tint(c)
                k.saveLayer(Rect(0f, top, size.width, bottom), paint)
                clipRect(0f, top, size.width, bottom) { this@onDrawWithContent.drawContent() }
                k.restore()
            }
        }
        pass(above(), 0f, y); pass(below(), y, size.height)
    }
}

/** Cuts its content out of whatever is behind it, so a filled button shows the stage through its words. */
private fun Modifier.knockout(): Modifier = drawWithCache { val paint = Paint().apply { blendMode = BlendMode.DstOut }; onDrawWithContent { drawIntoCanvas { k -> k.saveLayer(Rect(0f, 0f, size.width, size.height), paint); drawContent(); k.restore() } } }

@Composable
fun OnStage(content: @Composable () -> Unit) {
    val p = LocalPaints.current
    val mono = remember(p) { p.copy(ink = Color.Black, soft = Color.Black.copy(alpha = .78f), line = Color.Black.copy(alpha = .26f), sunk = Color.Black.copy(alpha = .13f), raised = Color.Black.copy(alpha = .2f)) }
    CompositionLocalProvider(LocalPaints provides mono, content = content)
}

/** The one button on a stage that matters most. */
@Composable
fun Solid(text: String, modifier: Modifier = Modifier, glyph: Glyph? = null, act: () -> Unit) =
    Box(modifier.hit(text, round = 26.dp, act = act).clip(RoundedCornerShape(26.dp)).background(Color.Black).defaultMinSize(minHeight = 52.dp).semantics { contentDescription = text }, Alignment.Center) {
        Row(Modifier.knockout().padding(horizontal = 24.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { glyph?.let { Icon(it, color = Color.Black, size = 20.dp) }; Words(text, style = Type.strong, color = Color.Black) }
    }

// ---- What the level means ----

/** How far the colour has risen, and what moving it does. */
class Gauge(val level: Float, val big: String? = null, val slide: ((Float) -> Unit)? = null, val flip: (() -> Unit)? = null, val notches: Int = 0, val linear: Boolean = false)

private fun Boolean?.level() = if (this == true) 1f else 0f

/** Where the colour stands for something that has been done. It is read from the phone, never remembered. */
@Composable
fun gauge(l: Live, pulse: Int): Gauge {
    val phone = Tara.phone
    val now = tick(l)
    val clocks by Tara.clock.state.collectAsStateWithLifecycle()
    if (l.acts.size > 1) return Gauge(l.outcomes.count { it.status == Status.DONE || it.status == Status.SENT } / l.acts.size.toFloat())
    val a = l.acts.firstOrNull().let { if (it is Act.Briefly) it.act else it }
    val o = l.last ?: return Gauge(if (l.words != null) 1f else 0f)
    if (o.status != Status.DONE && !l.undone) return Gauge(0f)
    return remember(pulse, a, now, clocks, l) {
        when (a) {
            is Act.Volume -> phone.volume(a.sound).let { v -> Gauge(v / 100f, "${name(a.sound)} ${v.near((a.level.takeIf { !it.relative && !l.undone })?.percent, 100 / phone.steps(a.sound))}%", { phone.setVolume(a.sound, (it * 100).toInt()); phone.tick() }, notches = phone.steps(a.sound)) }
            is Act.Mute -> phone.volume(a.sound).let { v -> Gauge(v / 100f, if (v == 0) "Muted" else "${name(a.sound)} $v%", { phone.setVolume(a.sound, (it * 100).toInt()); phone.tick() }, notches = phone.steps(a.sound)) }
            is Act.Brightness -> if (!phone.canWrite || a.auto != null) Gauge(1f) else phone.brightness.let { v -> Gauge(v / 100f, "Brightness ${v.near((a.level?.takeIf { !it.relative && !l.undone })?.percent, 2)}%", { phone.setBrightness((it * 100).toInt()); phone.tick() }) }
            is Act.Torch -> (phone.torch.value == true).let { on -> Gauge(on.level(), if (on) "Torch on" else "Torch off", flip = { Tara.runner.quick(Act.Torch(if (on) Switch.OFF else Switch.ON)) }) }
            is Act.Quiet -> phone.quiet.let { on -> Gauge(on.level(), if (on) "Do Not Disturb on" else "Do Not Disturb off", flip = { Tara.runner.quick(Act.Quiet(if (on) Switch.OFF else Switch.ON)) }) }
            is Act.Ringer -> Gauge(when (phone.ringer) { RingMode.NORMAL -> 1f; RingMode.VIBRATE -> .5f; RingMode.SILENT -> 0f }, when (phone.ringer) { RingMode.NORMAL -> "Ringer on"; RingMode.VIBRATE -> "Vibrate"; RingMode.SILENT -> "Silent" }, flip = { Tara.runner.quick(Act.Ringer(when (phone.ringer) { RingMode.NORMAL -> RingMode.VIBRATE; RingMode.VIBRATE -> RingMode.SILENT; RingMode.SILENT -> RingMode.NORMAL })) })
            is Act.Toggle -> phone.radio(a.what).let { on -> Gauge((on ?: (a.to == Switch.ON)).level(), if (on == null) null else "${a.what.label} ${if (on) "on" else "off"}") }
            is Act.Timer, is Act.TimerControl -> {
                val t = (o.undo as? dev.tara.app.data.Undo.DropTimer)?.let { u -> clocks.timers.firstOrNull { it.id == u.id } } ?: clocks.timers.takeIf { a is Act.TimerControl && a.op != ClockOp.STOP }?.minByOrNull { it.remaining(now) }
                if (t == null) Gauge(0f, if (l.undone) null else if (a is Act.Timer) "Timer over" else null) else if (t.rang) Gauge(1f, "Time’s up") else Gauge((t.remaining(now).toFloat() / t.total).coerceIn(0f, 1f), Say.clock((t.remaining(now) + 999) / 1000), linear = !t.paused)
            }
            is Act.Stopwatch -> clocks.watch.elapsed(now).let { e -> Gauge((e % 60_000) / 60_000f, Say.clock(e / 1000), linear = clocks.watch.running) }
            is Act.Media, is Act.Play -> Notices.playing().let { s -> val len = s?.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0; if (s != null && len > 0) Gauge((s.position().toFloat() / len).coerceIn(.02f, 1f), s.title(), linear = true) else Gauge(if (phone.sounding) 1f else 0f) }
            is Act.Tell -> when (a.fact) {
                Fact.BATTERY -> Gauge(phone.battery().first / 100f)
                Fact.VOLUME -> Gauge(phone.volume(Sound.MEDIA) / 100f)
                Fact.STORAGE -> android.os.StatFs(android.os.Environment.getDataDirectory().path).let { Gauge(1f - it.availableBytes.toFloat() / it.totalBytes) }
                Fact.RADIO -> Gauge(a.radio?.let(phone::radio).level())
                else -> Gauge(1f)
            }
            else -> Gauge(if (l.undone) 0f else 1f)
        }
    }
}

private fun android.media.session.MediaController.position() = with(this) { playbackState?.let { s -> if (s.state == android.media.session.PlaybackState.STATE_PLAYING) s.position + ((android.os.SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong() else s.position } ?: 0L }
private fun android.media.session.MediaController.title() = metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)

/** Volume has 15 steps, so "50%" lands on 53. The number asked for is shown while it is the nearest step. */
private fun Int.near(asked: Int?, slack: Int) = if (asked != null && kotlin.math.abs(asked - this) <= slack) asked else this
private fun name(s: Sound) = if (s == Sound.MEDIA) "Volume" else s.label

/** Seconds while something on the stage is counting, and nothing at all otherwise. */
@Composable
private fun tick(l: Live): Long {
    val a = l.acts.singleOrNull()
    val counting = a is Act.Timer || a is Act.TimerControl || a is Act.Stopwatch || a is Act.Media || a is Act.Play || (a is Act.Tell && a.fact == Fact.NOW_PLAYING)
    val now by produceState(System.currentTimeMillis(), l.id, counting) { while (counting) { value = System.currentTimeMillis(); delay(200) } }
    return now
}

/** Where a plan would put the level, so the star can go and stand there while the words are still being typed. */
fun promise(a: Act?, phone: Phone): Float? = when (a) {
    is Act.Volume -> a.level.from(phone.volume(a.sound)) / 100f
    is Act.Brightness -> a.level?.from(phone.brightness)?.div(100f)
    is Act.Mute -> if (a.to == Switch.OFF) null else 0f
    is Act.Torch -> if (a.to == Switch.OFF) 0f else 1f
    is Act.Quiet -> if (a.to == Switch.OFF) 0f else 1f
    is Act.Toggle -> if (a.to == Switch.OFF) 0f else 1f
    is Act.Briefly -> promise(a.act, phone)
    else -> null
}

/** The strip on the right where the star rides. Text of ordinary size stays out of it. */
private fun Modifier.aside() = padding(end = 88.dp)

// ---- Before: what Tara understood ----

/** What pressing send will do, and how far it goes. */
fun fine(r: Reading): String {
    val a = r.acts.lastOrNull() ?: return ""
    val ai = Tara.talk.name
    r.acts.firstOrNull { it is Act.Ask || it is Act.Rewrite || it is Act.Draft }?.let { x ->
        if (Tara.store.prefs.value.link == null) return "Needs FreeAI, which takes a minute to connect"
        return when { x is Act.Rewrite -> "$ai rewrites what you typed. You can undo it."; x is Act.Draft -> "$ai writes it. You read it before it goes."; (x as Act.Ask).about != null -> "$ai reads ${x.about!!.what}, without codes or numbers"; else -> "$ai answers" }
    }
    if (r.learned) return "Tara learned this from $ai. She does it alone now."
    if (r.acts.any { it.care == Care.ASK }) return if (a is Act.Uninstall) "Android asks you to confirm" else "Tara asks you before anything happens"
    if (r.acts.any { it.care == Care.HANDOFF }) return when (a) {
        is Act.Message -> "Opens ${a.via.label.let { if (it == "SMS") "Messages" else it }} with this typed in. You press send."
        is Act.Mail -> "Opens your email with a draft"
        is Act.Event -> "Opens your calendar with this filled in"
        is Act.Search -> "Opens ${a.site.label}"
        is Act.Directions, is Act.Place -> "Opens Maps"
        is Act.Play -> "Opens ${a.site?.label ?: "your music app"}"
        else -> "Opens another app with this filled in"
    }
    if (r.acts.all { it.canRevert || it is Act.Timer || it is Act.Note || it is Act.Remind }) return "Stays on this phone. You can undo it."
    return if (a is Act.Answer) "" else "Stays on this phone"
}

@Composable
fun Plan(r: Reading, room: Dp) {
    val name = { id: String -> Tara.store.routine(id)?.name ?: "Routine" }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), Arrangement.Bottom) {
        val acts = r.acts.flatMap { a -> (a as? Act.Run)?.let { Tara.store.routine(it.routine)?.with(a.item) } ?: listOf(a) }
        when {
            r.gap != null -> Question(r.gap!!, room) {}
            acts.size == 1 -> {
                val w = remember(r) { Say.plan(acts[0], name = name) }
                if (!r.sure) Words("Closest match", Modifier.padding(bottom = 6.dp), Type.smallStrong, LocalPaints.current.soft)
                Icon(acts[0].glyph, size = 34.dp, pen = 2.2f)
                Gap(12.dp)
                Flex(w.big, Modifier.fillMaxWidth(), max = 84.sp, min = 24.sp, lines = 4, tall = room * .52f, weight = 860f)
                val aside = if (promise(acts[0], Tara.phone) != null) Modifier.aside() else Modifier
                w.small?.let { Words(it, aside.padding(top = 8.dp), Type.line) }
                Words(fine(r), aside.padding(top = 6.dp), Type.small, LocalPaints.current.soft)
            }
            else -> {
                if (r.acts.singleOrNull() is Act.Run) Flex(name((r.acts[0] as Act.Run).routine), Modifier.fillMaxWidth(), max = 60.sp, lines = 1, weight = 860f)
                Steps(acts, emptyList(), -1)
                Words(fine(r), Modifier.padding(top = 6.dp), Type.small, LocalPaints.current.soft)
            }
        }
        Gap(20.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Question(g: Gap, room: Dp, pick: (String) -> Unit) {
    Flex(g.ask, Modifier.fillMaxWidth(), max = 72.sp, min = 26.sp, lines = 3, tall = room * .5f, weight = 860f)
    if (g.choices.isNotEmpty()) FlowRow(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) { g.choices.take(8).forEach { c -> Press(c.label) { pick(c.say) } } }
}

/** Several steps in one request. Each lights up only once the phone has confirmed it. */
@Composable
fun Steps(acts: List<Act>, outs: List<Outcome>, at: Int) {
    val name = { id: String -> Tara.store.routine(id)?.name ?: "Routine" }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        acts.take(9).forEachIndexed { i, a ->
            val o = outs.getOrNull(i)
            val w = remember(a) { Say.plan(a, name = name) }
            Row(Modifier.fillMaxWidth().aside().defaultMinSize(minHeight = 46.dp).padding(vertical = 5.dp).graphicsLayer { alpha = if (at >= 0 && o == null && i != at) .55f else 1f }, verticalAlignment = Alignment.CenterVertically) {
                Icon(a.glyph, size = 24.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f, false)) {
                    Words(o?.big?.takeIf { o.status == Status.DONE } ?: w.big, style = Type.line, lines = 2)
                    val sub = if (o != null && o.status != Status.DONE) o.small else if (at < 0) w.small else null
                    sub?.let { Words(it, style = Type.small, color = LocalPaints.current.soft, lines = 2) }
                }
                if (o != null) Spacer(Modifier.width(10.dp))
                when (o?.status) { Status.DONE -> Icon(Glyph.CHECK, size = 22.dp, pen = 2.6f); Status.SENT -> Icon(Glyph.FORWARD, size = 20.dp); Status.FAILED -> Icon(Glyph.CLOSE, size = 20.dp); Status.UNDONE -> Icon(Glyph.UNDO, size = 20.dp); else -> Unit }
            }
        }
        if (acts.size > 9) Words("And ${acts.size - 9} more", Modifier.padding(start = 40.dp, top = 4.dp), Type.small, LocalPaints.current.soft)
    }
}

/** What she has done inside an app so far, newest last, each with how long after the start it was. */
@Composable
fun Trail(l: Live, most: Int = 6) = Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
    val soft = LocalPaints.current.soft
    if (l.steps.size > most) Words("${l.steps.size - most} steps before these", Modifier.padding(start = 34.dp, bottom = 4.dp), Type.small, soft)
    l.steps.takeLast(most).forEach { s ->
        Row(Modifier.fillMaxWidth().aside().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (s.ok) Glyph.CHECK else Glyph.CLOSE, size = 20.dp, pen = 2.6f); Spacer(Modifier.width(14.dp)); Words(s.text, Modifier.weight(1f), Type.strong, lines = 1); Words(took(s.ms), Modifier.padding(start = 10.dp), Type.small, soft)
        }
    }
    if (l.busy) Row(Modifier.fillMaxWidth().aside().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.FORWARD, size = 18.dp, pen = 2.4f); Spacer(Modifier.width(16.dp)); Words(l.saying ?: "Looking", Modifier.weight(1f), Type.strong, lines = 1) }
}

// ---- After: what the phone says ----

private fun took(ms: Int) = if (ms < 1000) "$ms\u00a0ms" else "${Say.number(ms / 1000.0, 1)}\u00a0s"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Now(l: Live, g: Gauge, room: Dp, desk: Desk, /** Told how high the words are, so that a picture above them never covers them. */ high: (Int) -> Unit = {}, link: () -> Unit) {
    val o = l.last
    val a = l.acts.firstOrNull()
    val run = Tara.runner
    val c = LocalContext.current
    val name = { id: String -> Tara.store.routine(id)?.name ?: "Routine" }
    val rows = o?.rows.orEmpty()
    // On a small phone the words above a picture's buttons give way, so that the picture always has its place.
    val tight = room < 520.dp && !l.busy && l.check == null && (o?.art != null || l.pictures)
    Column(Modifier.fillMaxSize().wrapContentHeight(Alignment.Bottom).onSizeChanged { high(it.height) }.padding(horizontal = 24.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.Bottom) {
        when {
            l.check != null -> {
                val k = l.check
                if (!k.act.pictures) { Icon(k.act.glyph, size = 34.dp, pen = 2.2f); Gap(12.dp) }
                Flex(k.big, Modifier.fillMaxWidth(), max = if (k.act.pictures) 40.sp else 84.sp, min = 20.sp, lines = if (k.act.pictures) 2 else 3, tall = if (k.act.pictures) 96.dp else room * .45f, weight = 860f)
                k.small?.let { Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) { Words(it, Modifier.padding(top = 8.dp), if (it.length > 90) Type.tell else Type.line) } }
                FlowRow(Modifier.padding(top = 22.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(10.dp)) { Solid(k.yes) { run.say(true) }; k.edit?.let { e -> Press("Change it") { run.say(false); desk.put(e) } }; Press("Not now") { run.say(false) } }
            }
            l.pick != null -> {
                Flex(l.pick.ask, Modifier.fillMaxWidth(), max = 60.sp, lines = 2, tall = room * .3f, weight = 860f)
                Column(Modifier.padding(top = 8.dp).verticalScroll(rememberScrollState())) { l.pick.options.forEachIndexed { i, r -> Line(r.title, r.sub, act = { run.say(i) }) { Icon(Glyph.FORWARD, size = 20.dp) } } }
                Press(l.pick.none, Modifier.padding(top = 10.dp)) { run.say(-1) }
            }
            l.asks != null -> { Icon(Glyph.HELP, size = 34.dp, pen = 2.2f); Gap(12.dp); Flex(l.asks, Modifier.fillMaxWidth(), max = 64.sp, min = 24.sp, lines = 5, tall = room * .5f, weight = 860f); Words("Say it or type it, and Tara goes on.", Modifier.padding(top = 10.dp), Type.line) }
            l.held != null -> { Icon(Glyph.PAUSE, size = 34.dp, pen = 2.2f); Gap(12.dp); Flex(if (l.held.length < 24) l.held else "Your turn", Modifier.fillMaxWidth(), max = 72.sp, lines = 2, weight = 860f); if (l.held.length >= 24) Words(l.held, Modifier.padding(top = 8.dp), Type.line); Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(12.dp)) { Solid("Go on", glyph = Glyph.PLAY) { run.goOn() }; Press("Stop", glyph = Glyph.STOP) { run.stop() } } }
            // The page itself lies above this, in its own colours.
            a is Act.Draw && !a.here && l.busy -> { Flex(Say.plan(a, name = name).big, Modifier.fillMaxWidth(), max = 44.sp, min = 20.sp, lines = 2, tall = 90.dp, weight = 860f); Words(l.art?.let { "${Say.count(it.size.toLong(), "line")} so far" } ?: l.saying ?: "", Modifier.padding(top = 8.dp), Type.line, lines = 1) }
            l.busy && l.steps.isNotEmpty() -> { Flex(Say.plan(l.acts[l.step], name = name).big, Modifier.fillMaxWidth(), max = 52.sp, min = 22.sp, lines = 3, tall = room * .3f, weight = 860f); (l.plan ?: l.saying)?.let { Words(it, Modifier.padding(top = 8.dp, bottom = 4.dp), Type.line, lines = 3) }; Trail(l) }
            l.busy && l.words != null -> Told(l.words, Modifier.weight(1f), earlier(l))
            // The picture lies above this, so a line about what is being done with it is enough.
            l.busy && l.pictures -> { Flex(l.saying ?: Say.plan(l.acts[l.step], name = name).big, Modifier.fillMaxWidth(), max = 40.sp, min = 20.sp, lines = 2, tall = 90.dp, weight = 860f); if (l.acts.size > 1) Words("${l.step + 1} of ${l.acts.size}. " + l.acts.drop(l.step + 1).joinToString(", then ") { Say.line(it) }.let { if (it.isEmpty()) "This is the last step" else "Next: $it" }, Modifier.padding(top = 8.dp), Type.line, lines = 3) }
            l.busy -> {
                if (l.acts.size > 1) { Flex(l.why ?: "Working", Modifier.fillMaxWidth(), max = 56.sp, lines = 1, weight = 860f); Steps(l.acts, l.outcomes, l.step) }
                else a?.let {
                    Icon(it.glyph, size = 34.dp, pen = 2.2f); Gap(12.dp)
                    Flex(Say.plan(it, name = name).big, Modifier.fillMaxWidth(), max = 84.sp, min = 22.sp, lines = 4, tall = room * .5f, weight = 860f)
                    l.saying?.let { s -> Words(s, Modifier.padding(top = 10.dp), Type.line, lines = 3) }
                }
            }
            o?.status == Status.NEEDS && o.need != null -> Wanted(o, l, room, desk, link)
            l.pictures && o != null -> {
                Flex(if (l.undone) "Back to how it was" else o.big, Modifier.fillMaxWidth(), max = if (tight) 26.sp else 40.sp, min = if (tight) 16.sp else 20.sp, lines = if (tight) 1 else 2, tall = if (tight) 38.dp else 90.dp, weight = 860f)
                Proof(l, o)
                Buttons(tight) { Shown(l, o); if (canUndo(l) && !l.out) Press("Undo", glyph = Glyph.UNDO) { run.undo(l.id) }; Waiting() }
            }
            l.acts.size > 1 -> {
                Flex(if (l.undone) "Back to how it was" else if (o?.status == Status.FAILED) "Stopped partway" else l.why ?: "All done", Modifier.fillMaxWidth(), max = 60.sp, lines = 2, weight = 860f)
                Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) { Steps(l.acts, l.outcomes, l.acts.size) }
                Proof(l, o)
                Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(12.dp)) { if (canUndo(l)) Press("Undo all", glyph = Glyph.UNDO) { run.undo(l.id) }; if (l.why == null && !l.undone && o?.status != Status.FAILED) KeepAsRoutine(l) }
            }
            o != null -> {
                if (rows.isNotEmpty()) {
                    Flex(o.big, Modifier.fillMaxWidth(), max = 56.sp, lines = 2, weight = 860f)
                    o.small?.let { Words(it, Modifier.padding(top = 2.dp, bottom = 6.dp), Type.strong) }
                    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
                        rows.forEach { r ->
                            if (r.done != null) Line(r.title, act = { Tara.store.memos.change { m -> m.map { if (it.id == r.id) it.copy(done = !it.done) else it } }; run.refresh() }, lead = { Box(Modifier.size(26.dp).clip(RoundedCornerShape(9.dp)).background(if (r.done) Color.Black else LocalPaints.current.raised), Alignment.Center) { if (r.done) Box(Modifier.knockout()) { Icon(Glyph.CHECK, color = Color.Black, size = 18.dp, pen = 3f) } } }, modifier = Modifier.graphicsLayer { alpha = if (r.done) .6f else 1f })
                            else Line(r.title, r.sub)
                        }
                    }
                } else if (reads(o)) Told(o.big, Modifier.weight(1f), earlier(l))
                else {
                    val big = if (l.undone) (g.big ?: "Back to how it was") else if (o.status == Status.FAILED) a?.let { Say.plan(it, name = name).big } ?: o.big else g.big ?: o.big
                    if (o.art == null && (o.status == Status.FAILED || o.act !is Act.Ask)) { Icon(if (o.status == Status.FAILED) Glyph.CLOSE else (a ?: o.act).glyph, size = 34.dp, pen = 2.2f); Gap(12.dp) }
                    Flex(big, Modifier.fillMaxWidth(), max = if (tight) 26.sp else if (o.art != null) 44.sp else 132.sp, min = if (tight) 16.sp else 24.sp, lines = if (tight) 1 else if (o.art != null) 2 else if (big.length <= 14) 2 else 5, tall = if (tight) 38.dp else if (o.art != null) 90.dp else minOf(room * .5f, maxOf(room - 290.dp, 92.dp)), weight = 900f)
                }
                Proof(l, o)
                var open by remember(l.id) { androidx.compose.runtime.mutableStateOf(false) }; val trail = l.steps.isNotEmpty() && o.status != Status.NEEDS
                if (trail && open) Trail(l, if (room < 420.dp) 4 else 8)
                Buttons(tight) {
                    if (trail && !open) Press("See the ${Say.count(l.steps.size.toLong(), "step")}", glyph = Glyph.LIST) { open = true }
                    Actions(l, o, desk); Waiting()
                }
            }
        }
        Gap(20.dp)
    }
    if (o?.need == Need.POST) LaunchedEffect(l.id) { (c as? Activity)?.let { Allow.ask(it, Need.POST) } }
}

/** What can be done next. On a small phone it is one row that moves sideways. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(tight: Boolean, content: @Composable () -> Unit) {
    if (tight) Row(Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { content() }
    else FlowRow(Modifier.aside().padding(top = 18.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(10.dp)) { content() }
}

private fun canUndo(l: Live) = !l.undone && l.outcomes.any { it.undo != null && it.status == Status.DONE }

/** Long enough to be read rather than glanced at. */
private fun reads(o: Outcome) = o.status != Status.FAILED && o.rows.isEmpty() && (o.act is Act.Ask || o.act is Act.Rewrite || o.act is Act.Reply || o.act is Act.Compose || o.act is Act.Job) && (o.big.length > 64 || '\n' in o.big)

/** Words to read. They start at the top and grow downwards, so nothing moves under the eye while more arrives. */
@Composable
private fun Told(text: String, modifier: Modifier, before: List<dev.tara.app.data.Turn> = emptyList()) {
    val scroll = rememberScrollState(); var above by remember { androidx.compose.runtime.mutableIntStateOf(0) }; val peek = with(androidx.compose.ui.platform.LocalDensity.current) { 30.dp.roundToPx() }
    // What was said earlier lies above. A little of it shows, so it's plain that there is more.
    LaunchedEffect(above, before.size) { if (above > 0) scroll.scrollTo((above - peek).coerceAtLeast(0)) }
    Column(modifier.fillMaxWidth().padding(top = 44.dp).verticalScroll(scroll)) {
        if (before.isNotEmpty()) Column(Modifier.onSizeChanged { above = it.height }.graphicsLayer { alpha = .72f }) { before.forEach { t -> Words(t.text, if (t.mine) Modifier.padding(top = 18.dp, bottom = 3.dp) else Modifier, if (t.mine) Type.strong else Type.body) }; Gap(20.dp) }
        androidx.compose.foundation.text.selection.SelectionContainer { Words(text, style = Type.tell) }; Gap(12.dp)
    }
}

/** What was said in this conversation before the question on the stage. */
@Composable
private fun earlier(l: Live): List<dev.tara.app.data.Turn> {
    if (l.acts.firstOrNull() !is Act.Ask) return emptyList()
    val c by Tara.runner.agent.chat.collectAsStateWithLifecycle(); val t = c?.turns.orEmpty()
    return if (t.size >= 2 && t[t.size - 2].text == l.text.take(2000)) t.dropLast(2) else if (l.busy) t else emptyList()
}

/** The line that says how Tara knows. */
@Composable
private fun Proof(l: Live, o: Outcome?) {
    if (o == null) return
    val answer = o.act is Act.Answer || o.act is Act.Chance
    val quiet = answer || o.status == Status.DONE && o.act is Act.Ask
    val parts = when {
        l.undone -> "Put back"
        o.status == Status.FAILED || o.status == Status.STOPPED -> o.small
        o.status == Status.SENT -> o.small
        o.rows.isNotEmpty() || l.acts.size > 1 -> "Checked in ${took(l.ms)}"
        answer || reads(o) || o.act is Act.Ask || o.art != null || o.act is Act.Job || o.act is Act.Game || o.act is Act.Self -> o.small
        l.by == By.MODEL -> listOfNotNull("${Tara.talk.name} chose this", o.small?.trimEnd('.'), if (Tara.store.lesson(l.text) != null) "Tara can do it alone next time" else took(l.ms)).joinToString(". ")
        l.known -> "Done on the phone in ${took(l.ms)}, the way ${Tara.talk.name} showed Tara"
        else -> listOfNotNull(o.small?.trimEnd('.'), "Checked in ${took(l.ms)}").joinToString(". ")
    } ?: return
    Row(Modifier.aside().padding(top = 10.dp), verticalAlignment = Alignment.Top) {
        if (o.status != Status.FAILED && !quiet) { Icon(if (l.undone) Glyph.UNDO else if (o.warns) Glyph.CARE else if (o.status == Status.SENT) Glyph.FORWARD else Glyph.CHECK, Modifier.padding(top = 2.dp), size = 20.dp, pen = 2.6f); Spacer(Modifier.width(8.dp)) }
        Words(parts, style = Type.strong, lines = 5)
    }
}

@Composable
private fun Actions(l: Live, o: Outcome, desk: Desk) {
    val run = Tara.runner
    val a = l.acts.first()
    val clocks by Tara.clock.state.collectAsStateWithLifecycle()
    when {
        o.status == Status.FAILED -> {
            if (a is Act.Open) Press("Find it in Play Store", glyph = Glyph.SEARCH) { run.begin(l.text, listOf(Act.Search(a.app, Site.PLAY_STORE))) }
            else if (a is Act.Quiet) Press("Open the settings") { run.begin(l.text, listOf(Act.Settings(dev.tara.engine.Page.DO_NOT_DISTURB))) }
            else if (a !is Act.Self) Press("Try again", glyph = Glyph.ROTATE) { run.begin(l.text, l.acts, l.by) }
        }
        l.undone -> Press("Do it again", glyph = Glyph.ROTATE) { run.begin(l.text, l.acts, l.by) }
        a is Act.Timer || a is Act.TimerControl -> {
            val t = clocks.timers.firstOrNull { it.id == (o.undo as? dev.tara.app.data.Undo.DropTimer)?.id } ?: clocks.timers.minByOrNull { it.remaining(System.currentTimeMillis()) }
            if (t == null) { if (canUndo(l)) Press("Undo", glyph = Glyph.UNDO) { run.undo(l.id) } }
            else if (t.rang) { Solid("Stop") { Tara.clock.stop(t.id) }; Press("Add 1 minute") { Tara.clock.add(t.id, 60) } }
            else { Press(if (t.paused) "Resume" else "Pause", glyph = if (t.paused) Glyph.PLAY else Glyph.PAUSE) { if (t.paused) Tara.clock.resume(t.id) else Tara.clock.pause(t.id) }; Press("Add 1 minute") { Tara.clock.add(t.id, 60) }; Press("Cancel") { Tara.clock.stop(t.id); run.dismiss() } }
        }
        a is Act.Stopwatch -> { val on = clocks.watch.running; Press(if (on) "Pause" else "Start", glyph = if (on) Glyph.PAUSE else Glyph.PLAY) { if (on) Tara.clock.pauseWatch() else Tara.clock.startWatch() }; Press("Reset") { Tara.clock.resetWatch() } }
        a is Act.Media || (a is Act.Tell && a.fact == Fact.NOW_PLAYING) -> { Round(Glyph.PREVIOUS, "Previous track", size = 56.dp, back = LocalPaints.current.sunk) { run.quick(Act.Media(MediaOp.PREVIOUS)) }; Round(if (Tara.phone.sounding) Glyph.PAUSE else Glyph.PLAY, "Play or pause", size = 56.dp, back = LocalPaints.current.sunk) { run.quick(Act.Media(MediaOp.TOGGLE)) }; Round(Glyph.NEXT, "Next track", size = 56.dp, back = LocalPaints.current.sunk) { run.quick(Act.Media(MediaOp.NEXT)) } }
        o.art != null -> {
            var kept by remember(l.id) { androidx.compose.runtime.mutableStateOf<android.net.Uri?>(null) }; val scope = androidx.compose.runtime.rememberCoroutineScope(); val c = LocalContext.current
            suspend fun put(): android.net.Uri? = kept ?: Tara.store.art(o.art)?.let { Tara.phone.savePicture(Art(dev.tara.engine.Sketch.read(it)), o.big) }.also { kept = it }
            Press(if (kept != null) "Saved to Photos" else "Save", glyph = if (kept != null) Glyph.CHECK else Glyph.DOWNLOAD) { scope.launch { put() } }
            Press("Share", glyph = Glyph.SHARE) { scope.launch { put()?.let { u -> runCatching { c.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/png").putExtra(android.content.Intent.EXTRA_STREAM, u).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) } } } }
            Press("Another", glyph = Glyph.ROTATE) { run.begin(l.text, l.acts, l.by) }
        }
        o.mail != null -> { val m = o.mail; Press("Open in mail", glyph = Glyph.MAIL) { run.begin(l.text, listOf(Act.Mail(m.who, m.subject, m.body))) }; Press("Copy", glyph = Glyph.COPY) { Tara.phone.copy(o.big) }; Press("Shorter") { run.begin("${l.text}, shorter", listOf(Act.Compose((a as Act.Compose).how + ". Make it shorter than usual.", a.who))) } }
        o.act is Act.Ask || o.act is Act.Rewrite -> {
            val secret by run.agent.secret.collectAsStateWithLifecycle(); val c by run.agent.chat.collectAsStateWithLifecycle()
            if ((c?.turns?.size ?: 0) >= 4 || secret) Press("New conversation", glyph = Glyph.PLUS) { run.agent.fresh(); run.dismiss() }
            if (secret) Press("Nothing is kept", glyph = Glyph.LOCK) { desk.put("new conversation") }
            Press("Copy", glyph = Glyph.COPY) { Tara.phone.copy(o.big) }; if (canUndo(l)) Press("Undo", glyph = Glyph.UNDO) { run.undo(l.id) } else if (o.big.length > 220 && (o.act as? Act.Ask)?.about == null) Press("Shorter") { desk.go("make it shorter") } }
        a is Act.Answer || a is Act.Convert -> Press("Copy", glyph = Glyph.COPY) { Tara.phone.copy(o.big) }
        a is Act.Note && a.list != null || a is Act.Notes -> { val list = (a as? Act.Note)?.list ?: (a as? Act.Notes)?.list; Press("Add", glyph = Glyph.PLUS) { desk.gap = Gap(if (list == null) "What should Tara note?" else "Add what?", emptyList(), if (list == null) "note" else "add … to my $list list"); run.dismiss() }; if (canUndo(l)) Press("Undo", glyph = Glyph.UNDO) { run.undo(l.id) } }
        a is Act.Alarm -> Press("Your alarms", glyph = Glyph.ALARM) { run.begin("Show alarms", listOf(Act.Alarms())) }
        l.pictures -> Shown(l, o)
        a is Act.Chance -> Press("Again", glyph = Glyph.ROTATE) { run.begin(l.text, l.acts, l.by) }
        canUndo(l) -> Press("Undo", glyph = Glyph.UNDO) { run.undo(l.id) }
    }
}

/** What can be done next with the picture that is there. */
@Composable
fun Shown(l: Live, o: Outcome, /** On her own page, where the most important button looks different. */ stage: Boolean = true) {
    val run = Tara.runner; if (o.status == Status.FAILED || o.status == Status.NEEDS || Tara.album.fresh == null || l.outcomes.none { it.status == Status.DONE }) return
    if (!l.out) { val draw = { run.begin("Add some drawing", listOf(Act.Edit("add some drawing"))) }; if (stage) Solid("Draw on it") { draw() } else Press("Draw on it", glyph = Glyph.BRUSH, tone = Tone.MAIN) { draw() }; Press("Post it", glyph = Glyph.SHARE) { run.begin("Post it", listOf(Act.Post())) } }
}

/** A job that was put aside, and the way back to it. */
@Composable
fun Waiting(modifier: Modifier = Modifier) {
    val w by Tara.runner.aside.collectAsStateWithLifecycle(); val what = w ?: return
    Press("Go on: ${what.replaceFirstChar(Char::lowercase)}", modifier, Glyph.PLAY) { Tara.runner.unpark() }
}

@Composable
private fun KeepAsRoutine(l: Live) = Press("Save as a routine", glyph = Glyph.PLUS) { Tara.runner.keep(l) }

/** Tara can't go on yet. Says what is missing and why, and carries on by herself once she has it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Wanted(o: Outcome, l: Live, room: Dp, desk: Desk, link: () -> Unit) {
    val c = LocalContext.current
    val need = o.need!!
    val run = Tara.runner
    val asked = (l.acts.firstOrNull() as? Act.Ask)?.text
    Flex(if (need == Need.MODEL) asked ?: Allow.title(need) else Allow.title(need), Modifier.fillMaxWidth(), max = 60.sp, min = 26.sp, lines = 4, tall = room * .42f, weight = 860f)
    Words(if (need == Need.MODEL) "Tara has no answer of her own for this. FreeAI does. Connecting it is free, takes about a minute, and there is no daily limit." else listOfNotNull(o.small?.trimEnd('.'), Allow.how(need)).joinToString(". "), Modifier.padding(top = 10.dp), Type.body)
    if ((need == Need.HANDS || need == Need.NOTICES) && Allow.restricted(c)) Words("If the switch is greyed out: open Tara's app info, tap the three dots, then Allow restricted settings.", Modifier.padding(top = 8.dp), Type.small, LocalPaints.current.soft)
    FlowRow(Modifier.padding(top = 20.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(10.dp)) {
        when (need) {
            Need.MODEL -> { Solid("Connect FreeAI") { link() }; if (asked != null) Press("Search the web", glyph = Glyph.SEARCH) { run.begin(asked, listOf(Act.Search(asked))) } }
            Need.ONLINE -> { Solid("Allow lookups") { Allow.ask(c as Activity, need); run.resume() }; Press("Open Google") { val a = o.act; run.begin(l.text, listOf(Act.Search(if (a is Act.Convert) "${Say.number(a.amount)} ${a.from} in ${a.to}" else l.text))) } }
            else -> { Solid(Allow.button(need)) { (c as? Activity)?.let { Allow.ask(it, need) } }; if ((need == Need.HANDS || need == Need.NOTICES) && Allow.restricted(c)) Press("App info") { (c as? Activity)?.let(Allow::appPage) }; Press("Not now") { run.dismiss() } }
        }
    }
}
