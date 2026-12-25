package dev.tara.app.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import dev.tara.engine.Act
import dev.tara.engine.Domain
import dev.tara.engine.Switch
import dev.tara.engine.domain
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** The picture behind a result. Each one moves with the thing it shows: the sun stands as high as the screen is bright. */
enum class Motif { CELL, SUN, BEAM, WAVES, MOON, DIAL, PEOPLE, ROUTE, SKYLINE, SWITCH, BOARD, INK, LOOK, CHART }

val Act.motif: Motif get() = when (this) {
    is Act.Brightness, is Act.ScreenTimeout -> Motif.SUN
    is Act.Torch -> Motif.BEAM
    is Act.Quiet -> Motif.MOON
    is Act.Ringer, is Act.Volume, is Act.Mute, is Act.Media, is Act.Play -> Motif.WAVES
    is Act.Toggle -> Motif.SWITCH
    is Act.Game -> Motif.BOARD
    is Act.Draw, is Act.Snap, is Act.Fetch, is Act.Edit, is Act.Post, is Act.Give, Act.Keep -> Motif.INK
    is Act.Watch, is Act.Point, Act.ReadScreen, Act.Letters, Act.Trust, is Act.Numbers -> Motif.LOOK
    is Act.Weather -> Motif.SKYLINE
    is Act.Tell -> if (fact == dev.tara.engine.Fact.BATTERY) Motif.CELL else if (fact == dev.tara.engine.Fact.TIME || fact == dev.tara.engine.Fact.DATE || fact == dev.tara.engine.Fact.NEXT_ALARM) Motif.DIAL else if (fact == dev.tara.engine.Fact.VOLUME || fact == dev.tara.engine.Fact.NOW_PLAYING) Motif.WAVES else Motif.CHART
    is Act.Briefly -> act.motif
    is Act.Later -> acts.firstOrNull()?.motif ?: Motif.DIAL
    is Act.Automate -> Motif.DIAL
    else -> when (domain) { Domain.TIME -> Motif.DIAL; Domain.PEOPLE -> Motif.PEOPLE; Domain.PLACES -> Motif.ROUTE; Domain.LIGHT -> Motif.SUN; Domain.SOUND -> Motif.WAVES; Domain.APPS -> Motif.CHART; Domain.ANSWERS -> Motif.CHART }
}

/**
 * Draws [m] in the space above and around the level [line], in the colours of [g]. [level] is what the phone reports,
 * [t] is time for things that sway, and [shown] brings it in. [seed] makes every answer's constellation its own.
 */
fun DrawScope.motif(m: Motif, g: Pigment, level: Float, line: Float, top: Float, t: Float, shown: Float, seed: Int, act: Act?, left: Float = 1f) {
    val w = size.width; val u = 1.dp.toPx(); val faint = g.deep.copy(alpha = .16f * shown); val bold = g.deep.copy(alpha = .34f * shown)
    val floor = line.coerceIn(top, size.height); val free = floor - top
    when (m) {
        Motif.SUN -> {
            val r = 74 * u; val c = Offset(w * .34f, (floor).coerceAtLeast(top + r * .9f)); val warm = Color(0xFFF07C12)
            // Rays turn slowly and grow with the light.
            rotate(t * 5f, c) { for (i in 0 until 16) rotate(i * 22.5f, c) { val from = r * 1.22f; val to = r * (1.45f + .55f * level + if (i % 2 == 0) .16f else 0f); drawLine(warm.copy(alpha = .55f * shown), c - Offset(0f, from), c - Offset(0f, to), (5 + 3 * level) * u, StrokeCap.Round) } }
            drawCircle(Brush.radialGradient(listOf(warm.copy(alpha = .30f * shown), Color.Transparent), c, r * 2.6f), r * 2.6f, c)
            drawCircle(Brush.linearGradient(listOf(Color(0xFFFFD75A), warm), c - Offset(r, r), c + Offset(r, r)), r * (.8f + .2f * shown), c, alpha = shown)
        }
        Motif.CELL -> {
            // A battery that is really as full as the phone's, with a surface that rocks.
            val ww = 104 * u; val hh = (free * .74f).coerceIn(90 * u, 176 * u); val at = Offset(w * .13f, top + (free - hh) / 2); val box = androidx.compose.ui.geometry.RoundRect(at.x, at.y, at.x + ww, at.y + hh, CornerRadius(24 * u))
            drawRoundRect(g.deep.copy(alpha = .16f * shown), at, Size(ww, hh), CornerRadius(24 * u)); drawRoundRect(g.deep.copy(alpha = .5f * shown), at + Offset(ww * .32f, -13 * u), Size(ww * .36f, 11 * u), CornerRadius(5 * u))
            clipPath(Path().apply { addRoundRect(box) }) { val y = at.y + hh * (1 - level * shown); for (i in 0..1) { val p = Path(); for (k in 0..24) { val x = at.x + ww * k / 24; val v = y + sin(k * .42f + t * (1.6f + i) + i * 2) * 5 * u + i * 4 * u; if (k == 0) p.moveTo(x, v) else p.lineTo(x, v) }; p.lineTo(at.x + ww, at.y + hh); p.lineTo(at.x, at.y + hh); p.close(); drawPath(p, g.solid, if (i == 0) .45f else .9f) } }
            drawRoundRect(g.deep.copy(alpha = .55f * shown), at, Size(ww, hh), CornerRadius(24 * u), style = Stroke(3 * u)); drawRoundRect(Color.White.copy(alpha = .28f * shown), at + Offset(11 * u, 15 * u), Size(8 * u, hh - 48 * u), CornerRadius(4 * u))
        }
        Motif.BEAM -> { val c = Offset(w * .30f, floor + 40 * u); val p = Path().apply { moveTo(c.x - 34 * u, c.y); lineTo(c.x + 34 * u, c.y); lineTo(w * 1.12f, top - 40 * u); lineTo(w * .20f, top - 90 * u); close() }; drawPath(p, Brush.linearGradient(listOf(Color(0xFFFFE38A).copy(alpha = (.25f + .65f * level) * shown), Color(0xFFFFF6D2).copy(alpha = .04f)), c, Offset(w * .7f, top))) }
        Motif.MOON -> {
            val r = 62 * u; val c = Offset(w * .32f, top + free * .42f); drawCircle(g.deep.copy(alpha = .14f * shown), r * 1.9f, c); drawCircle(g.deep.copy(alpha = .10f * shown), r * 1.45f, c)
            val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }; val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c + Offset(r * .52f, -r * .22f), r * .86f)) }
            drawPath(Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, disc, bite), g.solid, .95f * shown)
            val s = Random(3); repeat(16) { val at = Offset(s.nextFloat() * w, top + s.nextFloat() * free); val z = (1.5f + s.nextFloat() * 2.5f) * u * (.8f + .2f * sin(t * 1.4f + it)); drawLine(bold, at - Offset(z * 2, 0f), at + Offset(z * 2, 0f), 1.4f * u, StrokeCap.Round); drawLine(bold, at - Offset(0f, z * 2), at + Offset(0f, z * 2), 1.4f * u, StrokeCap.Round) }
        }
        Motif.WAVES -> for (i in 3 downTo 0) {
            // As tall as it is loud. Muted, they lie flat.
            val amp = (4 + 30 * level) * u * (1 - i * .12f); val y = floor - (10 + i * 25) * u; val p = Path(); val n = 48
            for (k in 0..n) { val x = w * k / n; val a = x / w * 2 * PI.toFloat(); val v = y + (sin(a * (1.2f + i * .4f) + t * (1.1f + i * .25f) + i) * .6f + sin(a * (2.6f + i * .3f) - t * .8f) * .4f) * amp; if (k == 0) p.moveTo(x, v) else p.lineTo(x, v) }
            p.lineTo(w, floor + 60 * u); p.lineTo(0f, floor + 60 * u); p.close(); drawPath(p, g.solid, (.10f + .11f * (3 - i)) * shown)
        }
        Motif.DIAL -> {
            val r = (free * .34f).coerceIn(56 * u, 118 * u); val c = Offset(w * .36f, top + free * .48f); val now = (System.currentTimeMillis() / 1000.0 / 60 % 60).toFloat()
            for (i in 0 until 60) { val a = (i * 6 - 90) * PI.toFloat() / 180; val big = i % 5 == 0; val out = Offset(c.x + r * cos(a), c.y + r * sin(a)); val inn = Offset(c.x + (r - (if (big) 13 else 6) * u) * cos(a), c.y + (r - (if (big) 13 else 6) * u) * sin(a)); drawLine(if (i / 60f <= level) g.solid.copy(alpha = shown) else bold, inn, out, (if (big) 3.4f else 1.8f) * u, StrokeCap.Round) }
            drawArc(g.solid, -90f, 360f * level * shown, false, c - Offset(r * .76f, r * .76f), Size(r * 1.52f, r * 1.52f), .22f * shown, Stroke(r * .24f))
            fun hand(turn: Float, long: Float, pen: Float) { val a = (turn * 360 - 90) * PI.toFloat() / 180; drawLine(g.deep, c, Offset(c.x + cos(a) * long, c.y + sin(a) * long), pen, StrokeCap.Round, alpha = .8f * shown) }
            hand(now / 60f, r * .58f, 3.4f * u); hand((t / 60f) % 1f, r * .66f, 1.6f * u); drawCircle(g.deep, 5 * u, c, .9f * shown)
        }
        Motif.PEOPLE -> {
            val a = Offset(w * .20f, top + free * .62f); val b = Offset(w * .66f, top + free * .26f); val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2 + free * .20f)
            drawPath(Path().apply { moveTo(a.x, a.y); quadraticTo(mid.x, mid.y, b.x, b.y) }, bold, style = Stroke(2.2f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * u, 9 * u), -t * 26 * u), cap = StrokeCap.Round))
            val k = (t * .28f) % 1f; val q = Offset((1 - k) * (1 - k) * a.x + 2 * (1 - k) * k * mid.x + k * k * b.x, (1 - k) * (1 - k) * a.y + 2 * (1 - k) * k * mid.y + k * k * b.y)
            for ((c, r) in listOf(a to 30 * u, b to 44 * u)) { drawCircle(g.solid, r, c, .20f * shown); drawCircle(g.solid, r * .72f, c, .9f * shown); Glyph.PERSON.draw(this, g.on.copy(alpha = shown), r * .82f, c.x - r * .41f, c.y - r * .41f, 2.2f) }
            rotate(-24f, q) { drawRoundRect(g.deep, q - Offset(11 * u, 8 * u), Size(22 * u, 16 * u), CornerRadius(4 * u), alpha = .85f * shown); drawLine(g.pale, q + Offset(-7 * u, -3 * u), q + Offset(0f, 2 * u), 1.6f * u); drawLine(g.pale, q + Offset(7 * u, -3 * u), q + Offset(0f, 2 * u), 1.6f * u) }
        }
        Motif.ROUTE -> {
            // Height lines of some hills, and a way through them.
            for (i in 0..8) { val p = Path(); for (k in 0..40) { val x = w * k / 40; val y = top + free * (.10f + i * .11f) + sin(k * .23f + i * .5f) * 15 * u + sin(k * .11f + i * 1.1f) * 21 * u; if (k == 0) p.moveTo(x, y) else p.lineTo(x, y) }; drawPath(p, faint, style = Stroke(1.5f * u)) }
            val way = Path().apply { moveTo(w * .08f, top + free * .92f); cubicTo(w * .40f, top + free * .96f, w * .12f, top + free * .48f, w * .46f, top + free * .52f); cubicTo(w * .66f, top + free * .54f, w * .52f, top + free * .24f, w * .64f, top + free * .22f) }
            drawPath(way, g.solid, .95f * shown, Stroke(5 * u, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(13 * u, 11 * u), -t * 30 * u)))
            val c = Offset(w * .64f, top + free * .22f); val hop = abs(sin(t * 2.2f)) * 5 * u; Glyph.PIN.draw(this, g.deep.copy(alpha = shown), 46 * u, c.x - 23 * u, c.y - 42 * u - hop, 2.4f)
        }
        Motif.SKYLINE -> { val r = Random(seed); val rain = act is Act.Weather; for (i in 0 until 46) { val x = r.nextFloat() * w * 1.1f; val v = (.5f + r.nextFloat()) * 210 * u; val y = top + ((r.nextFloat() * free + t * v) % free.coerceAtLeast(1f)); if (rain) drawLine(faint, Offset(x, y), Offset(x - 4 * u, y + 15 * u), 2 * u, StrokeCap.Round) }; Glyph.CLOUD.draw(this, bold, 150 * u, w * .10f, top + free * .14f + sin(t * .5f) * 5 * u, 1.3f); Glyph.CLOUD.draw(this, faint, 96 * u, w * .44f + sin(t * .4f) * 8 * u, top + free * .40f, 1.5f) }
        Motif.SWITCH -> {
            val on = level > .5f || (act as? Act.Toggle)?.to == Switch.ON && level > .02f; val long = 168 * u; val thick = 88 * u; val c = Offset(w * .36f, top + free * .46f); val at = c - Offset(long / 2, thick / 2)
            drawRoundRect(if (on) g.solid else g.deep.copy(alpha = .22f), at, Size(long, thick), CornerRadius(thick * .42f), alpha = shown); drawRoundRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .20f), Color.Transparent), at.y, at.y + thick * .4f), at, Size(long, thick), CornerRadius(thick * .42f), alpha = shown)
            val k = if (level in .02f.. .98f) level else if (on) 1f else 0f; val s = thick * .78f; val x = at.x + thick * .11f + (long - thick) * k; val y = at.y + thick * .11f
            drawRoundRect(Color.Black.copy(alpha = .18f * shown), Offset(x + 2 * u, y + 5 * u), Size(s, s), CornerRadius(s * .36f)); drawRoundRect(Brush.linearGradient(listOf(Color.White, Color(0xFFE6EEE4)), Offset(x, y), Offset(x + s, y + s)), Offset(x, y), Size(s, s), CornerRadius(s * .36f), alpha = shown)
            act?.glyph?.draw(this, g.deep.let { if (it.dim()) it else Color(0xFF12241B) }.copy(alpha = shown), s * .52f, x + s * .24f, y + s * .24f, 2.3f)
        }
        Motif.BOARD -> { val s = 38 * u; val o = Offset(w * .08f, top + free * .10f); val cols = ((w * .62f) / s).toInt(); val rows = ((free * .78f) / s).toInt().coerceAtLeast(2); for (r in 0 until rows) for (c in 0 until cols) { val k = (shown * (cols + rows) - (r + c)).coerceIn(0f, 1f); if ((r + c) % 2 == 0) drawRoundRect(g.solid, o + Offset(c * s + s * (1 - k) / 2, r * s + s * (1 - k) / 2), Size(s * k, s * k), CornerRadius(5 * u), alpha = .26f) }
            val hop = ((t * .5f) % 1f); val a = Offset(o.x + s * 1.5f, o.y + s * (rows - .5f)); val b = Offset(o.x + s * 3.5f, o.y + s * (rows - 1.5f).coerceAtLeast(.5f)); val k = (hop * 3 - 1).coerceIn(0f, 1f); val at = a + (b - a) * (k * k * (3 - 2 * k)) - Offset(0f, sin(k * PI.toFloat()) * s * .6f); Glyph.PAWN.draw(this, g.deep.copy(alpha = shown), s * 1.5f, at.x - s * .75f, at.y - s * .95f, 2f) }
        Motif.INK -> { val p = Path(); val n = 90; val end = (n * shown).toInt(); for (k in 0..end) { val a = k / n.toFloat(); val x = w * (.10f + .60f * a); val y = top + free * (.5f + .24f * sin(a * 9f) * (1 - a * .4f)); if (k == 0) p.moveTo(x, y) else p.lineTo(x, y) }; drawPath(p, g.solid, .85f, Stroke(13 * u, cap = StrokeCap.Round, join = StrokeJoin.Round)); val x = w * .70f; val y = top + free * (.5f + .24f * sin(9f) * .6f); Glyph.BRUSH.draw(this, g.deep.copy(alpha = shown), 60 * u, x - 14 * u, y - 52 * u, 2f) }
        Motif.LOOK -> { val c = Offset(w * .36f, top + free * .46f); for (i in 0..3) { val k = ((t * .22f + i / 4f) % 1f); drawCircle(g.solid, (40 + 120 * k) * u, c, (1 - k) * .34f * shown, Stroke((5 - 3 * k) * u)) }; Glyph.EYE.draw(this, g.deep.copy(alpha = shown), 92 * u, c.x - 46 * u, c.y - 46 * u, 1.9f) }
        Motif.CHART -> {
            // A constellation of its own for every request, joined up the way sailors did.
            val r = Random(seed); val n = 7 + abs(seed % 4); val at = List(n) { i -> Offset(w * (.07f + .66f * (i + r.nextFloat() * .7f) / n), top + free * (.12f + r.nextFloat() * .70f)) }
            for (i in 1 until n) { val k = (shown * n - i).coerceIn(0f, 1f); drawLine(bold, at[i - 1], at[i - 1] + (at[i] - at[i - 1]) * k, 1.5f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * u, 6 * u))) }
            at.forEachIndexed { i, c -> val s = (5f + (abs(seed) shr i and 3) * 2.4f) * u * (.86f + .14f * sin(t * 1.6f + i)) * shown; for (q in 0..1) rotate(q * 45f, c) { drawRoundRect(if (q == 0) g.solid else lerp(g.solid, g.deep, .4f), c - Offset(s, s), Size(s * 2, s * 2), CornerRadius(s * .55f), alpha = .9f * shown) } }
        }
    }
}
