package dev.tara.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.Tara
import dev.tara.app.data.Clocks
import dev.tara.app.data.Entry
import dev.tara.app.data.Status
import dev.tara.app.phone.Clockwork
import dev.tara.engine.Domain
import dev.tara.engine.Routine
import dev.tara.engine.Say
import dev.tara.engine.Trigger
import dev.tara.engine.domain
import kotlinx.coroutines.delay
import java.time.LocalTime

/** One thing on the dial. [from] and [to] are shares of the day, and [done] says whether it happened or is still to come. */
@Immutable data class Arc(val ring: Domain, val from: Float, val to: Float, val done: Boolean)

/**
 * Today as seven orbits around Tara, one for each family of actions. Noon is at the top and midnight at the
 * bottom, like the sun. A solid arc is something that happened. A pale one is still to come.
 */
fun arcs(diary: List<Entry>, clocks: Clocks, routines: List<Routine>, now: Long): List<Arc> {
    val today = Clockwork.local(now).toLocalDate()
    fun part(at: Long): Float? = Clockwork.local(at).takeIf { it.toLocalDate() == today }?.toLocalTime()?.toSecondOfDay()?.div(86_400f)
    val out = ArrayList<Arc>()
    for (e in diary.asReversed()) {
        val p = part(e.at) ?: break
        if (e.status == Status.UNDONE || e.status == Status.FAILED) continue
        e.outcomes.filter { it.status == Status.DONE || it.status == Status.SENT }.map { it.act.domain }.distinct().forEach { out += Arc(it, p, p, true) }
    }
    for (t in clocks.timers) if (!t.rang) { val end = part(t.ends.takeIf { !t.paused } ?: (now + t.left!!)) ?: 1f; val start = part(t.ends - t.total) ?: 0f; out += Arc(Domain.TIME, minOf(start, end), end, false) }
    for (t in clocks.tasks) part(t.at)?.let { p -> out += Arc(t.acts.firstOrNull()?.domain ?: Domain.TIME, p, p, false) }
    for (r in routines) (r.trigger as? Trigger.At)?.takeIf { r.on && today.dayOfWeek.value in it.days }?.let { t -> val p = LocalTime.parse(t.time).toSecondOfDay() / 86_400f; if (p > (part(now) ?: 0f)) out += Arc(r.acts.firstOrNull()?.domain ?: Domain.APPS, p, p, false) }
    return out
}

/** The current time, refreshed often enough for a dial. */
@Composable
fun minute(): Long { val now by produceState(System.currentTimeMillis()) { while (true) { delay(20_000); value = System.currentTimeMillis() } }; return now }

@Composable
fun rememberArcs(): List<Arc> {
    val diary by Tara.store.diary.flow.collectAsStateWithLifecycle()
    val clocks by Tara.clock.state.collectAsStateWithLifecycle()
    val shelf by Tara.store.routines.flow.collectAsStateWithLifecycle()
    val now = minute()
    return remember(diary, clocks, shelf, now) { arcs(diary, clocks, shelf.routines, now) }
}

/** The order of the rings, from Tara outward. */
val RINGS = listOf(Domain.ANSWERS, Domain.LIGHT, Domain.PEOPLE, Domain.APPS, Domain.SOUND, Domain.PLACES, Domain.TIME)

fun DrawScope.orbits(centre: Offset, inner: Float, outer: Float, arcs: List<Arc>, p: Paints, now: Float, shown: Float = 1f, pen: Float = 1f) {
    val gap = (outer - inner) / (RINGS.size - 1)
    // Midnight at the bottom, so a share of the day starts at 90 degrees in Android's angles.
    fun angle(part: Float) = 90f + part * 360f
    RINGS.forEachIndexed { i, d ->
        val r = inner + gap * i
        drawCircle(p.line, r * (.92f + .08f * shown), centre, alpha = shown, style = Stroke(1.2.dp.toPx()))
        val w = gap * .46f * pen
        for (a in arcs) if (a.ring == d) {
            val least = 5.dp.toPx() / r * 57.3f
            val sweep = maxOf(least, (a.to - a.from) * 360f)
            val g = p.of(d)
            val box = Size(r * 2, r * 2)
            val at = Offset(centre.x - r, centre.y - r)
            val from = angle(a.from) - if (a.to == a.from) sweep / 2 else 0f
            drawArc(if (a.done) g.solid else g.pale, from, sweep * shown, false, at, box, alpha = shown, style = Stroke(w, cap = StrokeCap.Round))
            if (!a.done) drawArc(g.deep, from, sweep * shown, false, at, box, alpha = shown * .9f, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
        }
    }
    val sun = around(centre, outer + gap * .9f, now + .5f)
    drawCircle(p.star, 6.dp.toPx() * shown, sun)
    drawCircle(p.starBack, 6.dp.toPx() * shown, sun, style = Stroke(2.dp.toPx()))
}

fun dayPart(now: Long): Float = Clockwork.local(now).toLocalTime().toSecondOfDay() / 86_400f

fun describeDay(arcs: List<Arc>): String = arcs.count { it.done }.let { n -> val next = arcs.count { !it.done }; (if (n == 0) "Nothing done yet today" else "${Say.count(n.toLong(), "thing")} done today") + if (next > 0) ", $next still to come" else "" }
