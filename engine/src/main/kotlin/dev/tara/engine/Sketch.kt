package dev.tara.engine

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** One line of a drawing, on a page of a thousand by a thousand: the points it goes through, and its colours with alpha. */
@Serializable
class Stroke(val at: FloatArray, /** Null when only the inside is coloured. */ val ink: Int?, val wide: Float, val fill: Int?, val closed: Boolean, /** Belongs to the shape before it, such as the hole in a ring. */ val joined: Boolean = false) {
    val long: Float get() { var s = 0f; for (i in 2 until at.size step 2) s += hypot(at[i] - at[i - 2], at[i + 1] - at[i - 1]); return s }
}

/**
 * Reads the drawings models write. They know SVG well, so they write that, and everything in it that makes a line is
 * turned into plain points here. Works on a drawing that is still being written: only finished shapes come out.
 */
object Sketch {
    /** What the model is told. [here] asks for a line drawing, for someone else's canvas with a single pen. */
    fun ask(what: String, here: Boolean, before: String? = null, /** What was wrong with the last one. */ wish: String? = null): List<Line> = listOf(
        Line("system", if (here) LINES else COLOURS),
        Line("user", if (before == null) "Draw ${what.take(400)}" + (if (wish == null) "" else ". The last try wasn't good enough. They said: \"${wish.take(160)}\". Do it afresh, true to life and recognisable at first sight.") else "This is the drawing so far:\n${before.take(24_000)}\n\nChange it: ${what.take(400)}. Keep everything else as it is and reply with the whole new SVG.")
    )
    private const val COLOURS = "You draw pictures as SVG for a phone. Reply with only the SVG, nothing before or after it. Start with <svg viewBox=\"0 0 1000 1000\">. Use path, circle, ellipse, rect, line, polyline and polygon, with plain colours. No text, no gradients, no filters, no masks, no styles, no groups with transforms. Before the first shape, settle on the view that shows it best (from the side for vehicles and animals, from the front for faces and houses), its true proportions, and where its parts join, and keep to that. Draw big shapes first, from the back to the front, then the details that make it recognisable. Fill the page. Choose a few colours that go well together, and outline shapes with a darker shade where it helps. 25 to 60 shapes."
    private const val LINES = "You make line drawings as SVG, to be drawn with a finger on a phone. Reply with only the SVG, nothing before or after it. Start with <svg viewBox=\"0 0 1000 1000\">. Use only path, circle, ellipse and polyline, every one with fill=\"none\" and stroke=\"black\". No text, no groups, no shading. Few long flowing lines, 8 to 25 in all, that make it recognisable at once. Fill the page."

    fun read(raw: String): List<Stroke> {
        val s = raw.substringAfterLast("</think>").substringBefore("<think>"); val out = ArrayList<Stroke>()
        val box = Regex("""viewBox\s*=\s*["']\s*(-?[\d.]+)[\s,]+(-?[\d.]+)[\s,]+([\d.]+)[\s,]+([\d.]+)""").find(s)?.let { m -> m.groupValues.drop(1).map { it.toFloatOrNull() ?: 0f } }
        val (vx, vy, vw, vh) = box?.takeIf { it[2] > 0 && it[3] > 0 } ?: listOf(0f, 0f, 1000f, 1000f)
        val k = 1000f / max(vw, vh); val base = Turn(k, 0f, 0f, k, (1000 - vw * k) / 2 - vx * k, (1000 - vh * k) / 2 - vy * k)
        val shades = HashMap<String, Int>(); var shade: String? = null
        val groups = ArrayList<Pair<Map<String, String>, Turn>>()
        for (m in TAG.findAll(s)) {
            val (end, name, rest) = m.destructured
            if (end == "/") { if (name == "g" && groups.isNotEmpty()) groups.removeAt(groups.size - 1); if (name.endsWith("Gradient")) shade = null; continue }
            val a = attributes(rest)
            when (name) {
                "linearGradient", "radialGradient" -> shade = a["id"]
                "stop" -> shade?.let { id -> colour(a["stop-color"], shades)?.let { c -> shades.putIfAbsent(id, c) } }
                "g" -> if (!rest.trimEnd().endsWith("/")) { val up = groups.lastOrNull(); groups += ((up?.first.orEmpty()) + a.filterKeys { it != "transform" && it != "id" }) to (up?.second ?: base).then(turn(a["transform"])) }
                "path", "circle", "ellipse", "rect", "line", "polyline", "polygon" -> {
                    val up = groups.lastOrNull(); val all = up?.first.orEmpty() + a; val t = (up?.second ?: base).then(turn(a["transform"]))
                    val see = (all["opacity"]?.toFloatOrNull() ?: 1f)
                    fun tint(c: Int?, own: String): Int? = c?.let { v -> val alpha = ((v ushr 24) / 255f * see * (all[own]?.toFloatOrNull() ?: 1f)).coerceIn(0f, 1f); if (alpha < .02f) null else ((alpha * 255).toInt() shl 24) or (v and 0xffffff) }
                    val ink = tint(colour(all["stroke"] ?: "none", shades), "stroke-opacity"); val fill = tint(if (name == "line") null else colour(all["fill"] ?: "black", shades), "fill-opacity")
                    if (ink == null && fill == null) continue
                    val wide = (number(all["stroke-width"]) ?: 1f) * t.size
                    shape(name, a).filter { it.first.size >= 4 }.forEachIndexed { i, (p, closed) -> if (out.size < 400) out += Stroke(t.all(p), ink, wide.coerceIn(1f, 200f), if (p.size >= 6) fill else null, closed || name == "polygon", i > 0) }
                }
            }
        }
        return out
    }

    // ---- Attributes ----

    private val TAG = Regex("""<(/?)([a-zA-Z]+)((?:\s+[\w:-]+\s*=\s*(?:"[^"]*"|'[^']*'))*\s*/?)>""")
    private val PAIR = Regex("""([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private fun attributes(s: String): Map<String, String> {
        val all = PAIR.findAll(s).associate { it.groupValues[1] to it.groupValues[2].ifEmpty { it.groupValues[3] } }
        // Some models put colours into a style after all.
        return all["style"]?.let { st -> all + st.split(';').mapNotNull { p -> p.split(':', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } } } ?: all
    }
    private fun number(s: String?): Float? = s?.trim()?.removeSuffix("px")?.toFloatOrNull()

    private fun colour(s: String?, shades: Map<String, Int>): Int? {
        val c = s?.trim()?.lowercase() ?: return null
        if (c == "none" || c == "transparent" || c.isEmpty()) return null
        Regex("""url\(\s*["']?#([^)"']+)""").find(c)?.let { m -> return shades.entries.firstOrNull { it.key.equals(m.groupValues[1], true) }?.value }
        if (c.startsWith("#")) { val h = c.drop(1); val v = h.toLongOrNull(16) ?: return null; return when (h.length) { 3 -> { val r = (v shr 8) and 15; val g = (v shr 4) and 15; val b = v and 15; (0xff000000 or (r * 17 shl 16) or (g * 17 shl 8) or (b * 17)).toInt() }; 6 -> (0xff000000 or v).toInt(); 8 -> (((v and 255) shl 24) or (v shr 8)).toInt(); else -> null } }
        Regex("""rgba?\(\s*([\d.]+)%?[\s,]+([\d.]+)%?[\s,]+([\d.]+)%?(?:[\s,/]+([\d.]+))?""").find(c)?.let { m -> val v = m.groupValues.drop(1).map { it.toFloatOrNull() }; val b = { i: Int -> v[i]!!.toInt().coerceIn(0, 255) }; return ((((v[3] ?: 1f) * 255).toInt().coerceIn(0, 255)) shl 24) or (b(0) shl 16) or (b(1) shl 8) or b(2) }
        return NAMES[c]?.let { 0xff000000.toInt() or it }
    }
    private val NAMES = ("black 000000 white ffffff red ff0000 green 008000 blue 0000ff yellow ffff00 orange ffa500 purple 800080 pink ffc0cb brown a52a2a gray 808080 grey 808080 lightgray d3d3d3 lightgrey d3d3d3 darkgray a9a9a9 darkgrey a9a9a9 navy 000080 teal 008080 cyan 00ffff aqua 00ffff magenta ff00ff lime 00ff00 gold ffd700 silver c0c0c0 maroon 800000 olive 808000 beige f5f5dc ivory fffff0 coral ff7f50 salmon fa8072 tomato ff6347 crimson dc143c indigo 4b0082 violet ee82ee " +
        "skyblue 87ceeb lightblue add8e6 darkblue 00008b steelblue 4682b4 royalblue 4169e1 dodgerblue 1e90ff turquoise 40e0d0 lightgreen 90ee90 darkgreen 006400 forestgreen 228b22 limegreen 32cd32 seagreen 2e8b57 darkorange ff8c00 peachpuff ffdab9 wheat f5deb3 tan d2b48c sienna a0522d saddlebrown 8b4513 chocolate d2691e khaki f0e68c lavender e6e6fa plum dda0dd orchid da70d6 hotpink ff69b4 deeppink ff1493 lightyellow ffffe0 lightpink ffb6c1 slategray 708090 dimgray 696969 whitesmoke f5f5f5 snow fffafa linen faf0e6 burlywood deb887 sandybrown f4a460 firebrick b22222 darkred 8b0000 midnightblue 191970 aliceblue f0f8ff").split(' ').chunked(2).associate { it[0] to it[1].toInt(16) }

    // ---- Shapes ----

    private fun shape(name: String, a: Map<String, String>): List<Pair<FloatArray, Boolean>> {
        fun n(k: String, or: Float = 0f): Float { return number(a[k]) ?: or }
        return when (name) {
            "path" -> path(a["d"].orEmpty())
            "circle" -> listOf(oval(n("cx"), n("cy"), n("r"), n("r")) to true)
            "ellipse" -> listOf(oval(n("cx"), n("cy"), n("rx"), n("ry")) to true)
            "line" -> listOf(floatArrayOf(n("x1"), n("y1"), n("x2"), n("y2")) to false)
            "rect" -> {
                val x = n("x"); val y = n("y"); val w = n("width").let { if (a["width"]?.endsWith("%") == true) 1000f else it }; val h = n("height").let { if (a["height"]?.endsWith("%") == true) 1000f else it }
                val rx = min(number(a["rx"]) ?: number(a["ry"]) ?: 0f, w / 2); val ry = min(number(a["ry"]) ?: number(a["rx"]) ?: 0f, h / 2)
                if (w <= 0 || h <= 0) emptyList() else if (rx <= 0) listOf(floatArrayOf(x, y, x + w, y, x + w, y + h, x, y + h, x, y) to true)
                else { val p = Points(); for ((i, c) in listOf(x + w - rx to y + ry, x + w - rx to y + h - ry, x + rx to y + h - ry, x + rx to y + ry).withIndex()) for (j in 0..6) { val t = (-90 + i * 90 + j * 15) * PI / 180; p.add(c.first + rx * cos(t).toFloat(), c.second + ry * sin(t).toFloat()) }; p.close(); listOf(p.array() to true) }
            }
            "polyline", "polygon" -> { val v = NUMBER.findAll(a["points"].orEmpty()).map { it.value.toFloat() }.toList(); if (v.size < 4) emptyList() else listOf((v.take(v.size / 2 * 2) + if (name == "polygon") v.take(2) else emptyList()).toFloatArray() to (name == "polygon")) }
            else -> emptyList()
        }
    }
    private fun oval(cx: Float, cy: Float, rx: Float, ry: Float): FloatArray { if (rx <= 0 || ry <= 0) return FloatArray(0); val n = (12 + max(rx, ry) / 6).toInt().coerceIn(12, 64); return FloatArray((n + 1) * 2) { i -> val t = i / 2 * 2 * PI / n - PI / 2; if (i % 2 == 0) cx + rx * cos(t).toFloat() else cy + ry * sin(t).toFloat() } }

    private class Points { var v = FloatArray(64); var n = 0; fun add(x: Float, y: Float) { if (n + 2 > v.size) v = v.copyOf(v.size * 2); v[n++] = x; v[n++] = y }; fun close() { if (n >= 2) add(v[0], v[1]) }; fun array() = v.copyOf(n) }
    private val NUMBER = Regex("""[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?""")
    private val STEP = Regex("""([MmLlHhVvCcSsQqTtAaZz])([^MmLlHhVvCcSsQqTtAaZz]*)""")

    private fun path(d: String): List<Pair<FloatArray, Boolean>> {
        val out = ArrayList<Pair<FloatArray, Boolean>>(); var p = Points(); var x = 0f; var y = 0f; var sx = 0f; var sy = 0f; var cx = 0f; var cy = 0f; var was = ' '
        fun end(closed: Boolean) { if (p.n >= 4) out += p.array() to closed; p = Points() }
        fun curve(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) { val far = hypot(x1 - x, y1 - y) + hypot(x2 - x1, y2 - y1) + hypot(x3 - x2, y3 - y2); val n = (far / 14).toInt().coerceIn(6, 40); val x0 = x; val y0 = y; for (i in 1..n) { val t = i / n.toFloat(); val u = 1 - t; p.add(u * u * u * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x3, u * u * u * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y3) }; x = x3; y = y3 }
        for (m in STEP.findAll(d)) {
            val c = m.groupValues[1][0]; val up = c.uppercaseChar(); val rel = c.isLowerCase()
            val v = if (up == 'A') arc(m.groupValues[2]) else NUMBER.findAll(m.groupValues[2]).map { it.value.toFloat() }.toList()
            if (up == 'Z') { if (p.n >= 2) p.add(sx, sy); end(true); x = sx; y = sy; was = 'Z'; continue }
            val per = when (up) { 'M', 'L', 'T' -> 2; 'H', 'V' -> 1; 'C' -> 6; 'S', 'Q' -> 4; else -> 7 }
            for ((i, q) in v.chunked(per).withIndex()) {
                if (q.size < per) break
                val ox = if (rel) x else 0f; val oy = if (rel) y else 0f
                if (p.n == 0 && up != 'M') { p.add(x, y) }
                when (up) {
                    'M' -> if (i == 0) { end(false); x = ox + q[0]; y = oy + q[1]; sx = x; sy = y; p.add(x, y) } else { x = ox + q[0]; y = oy + q[1]; p.add(x, y) }
                    'L' -> { x = ox + q[0]; y = oy + q[1]; p.add(x, y) }
                    'H' -> { x = ox + q[0]; p.add(x, y) }
                    'V' -> { y = oy + q[0]; p.add(x, y) }
                    'C' -> { cx = ox + q[2]; cy = oy + q[3]; curve(ox + q[0], oy + q[1], cx, cy, ox + q[4], oy + q[5]) }
                    'S' -> { val ax = if (was in "CS") 2 * x - cx else x; val ay = if (was in "CS") 2 * y - cy else y; cx = ox + q[0]; cy = oy + q[1]; curve(ax, ay, cx, cy, ox + q[2], oy + q[3]) }
                    'Q', 'T' -> { val qx: Float; val qy: Float; if (up == 'Q') { qx = ox + q[0]; qy = oy + q[1] } else { qx = if (was in "QT") 2 * x - cx else x; qy = if (was in "QT") 2 * y - cy else y }; val ex = ox + q[per - 2]; val ey = oy + q[per - 1]; cx = qx; cy = qy; curve(x + 2 / 3f * (qx - x), y + 2 / 3f * (qy - y), ex + 2 / 3f * (qx - ex), ey + 2 / 3f * (qy - ey), ex, ey) }
                    'A' -> { val ex = ox + q[5]; val ey = oy + q[6]; bend(x, y, q[0], q[1], q[2], q[3] != 0f, q[4] != 0f, ex, ey, p); x = ex; y = ey }
                }
                was = up
            }
        }
        end(false); return out
    }
    /** The two flags of an arc may be written without anything between them. */
    private fun arc(s: String): List<Float> { val out = ArrayList<Float>(); var i = 0; while (i < s.length) { if (s[i].isWhitespace() || s[i] == ',') { i++; continue }; if (out.size % 7 in 3..4) { if (s[i] != '0' && s[i] != '1') return out; out += (s[i] - '0').toFloat(); i++ } else { val m = NUMBER.find(s, i)?.takeIf { it.range.first == i } ?: return out; out += m.value.toFloat(); i = m.range.last + 1 } }; return out }
    private fun bend(x0: Float, y0: Float, rx0: Float, ry0: Float, turn: Float, large: Boolean, sweep: Boolean, x: Float, y: Float, p: Points) {
        var rx = abs(rx0); var ry = abs(ry0); if (rx == 0f || ry == 0f) { p.add(x, y); return }
        val f = turn * PI.toFloat() / 180; val c = cos(f); val s = sin(f); val dx = (x0 - x) / 2; val dy = (y0 - y) / 2; val a = c * dx + s * dy; val b = -s * dx + c * dy
        val far = a * a / (rx * rx) + b * b / (ry * ry); if (far > 1) { rx *= sqrt(far); ry *= sqrt(far) }
        val q = max(0f, (rx * rx * ry * ry - rx * rx * b * b - ry * ry * a * a) / (rx * rx * b * b + ry * ry * a * a)); val k = sqrt(q) * if (large == sweep) -1 else 1
        val u = k * rx * b / ry; val v = -k * ry * a / rx; val cx = c * u - s * v + (x0 + x) / 2; val cy = s * u + c * v + (y0 + y) / 2
        fun angle(ax: Float, ay: Float, bx: Float, by: Float): Float { val d = (ax * bx + ay * by) / (hypot(ax, ay) * hypot(bx, by)); return acos(d.coerceIn(-1f, 1f)) * if (ax * by - ay * bx < 0) -1 else 1 }
        val from = angle(1f, 0f, (a - u) / rx, (b - v) / ry); var all = angle((a - u) / rx, (b - v) / ry, (-a - u) / rx, (-b - v) / ry)
        if (!sweep && all > 0) all -= 2 * PI.toFloat() else if (sweep && all < 0) all += 2 * PI.toFloat()
        val n = ceil(abs(all) / .18f).toInt().coerceIn(2, 48); for (i in 1..n) { val t = from + all * i / n; p.add(cx + rx * cos(t) * c - ry * sin(t) * s, cy + rx * cos(t) * s + ry * sin(t) * c) }
    }

    // ---- Moving and turning ----

    private class Turn(val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float) {
        fun then(o: Turn) = Turn(a * o.a + c * o.b, b * o.a + d * o.b, a * o.c + c * o.d, b * o.c + d * o.d, a * o.e + c * o.f + e, b * o.e + d * o.f + f)
        fun all(p: FloatArray) = FloatArray(p.size) { i -> val x = p[i / 2 * 2]; val y = p[i / 2 * 2 + 1]; if (i % 2 == 0) a * x + c * y + e else b * x + d * y + f }
        val size get() = sqrt(abs(a * d - b * c))
    }
    private val STILL = Turn(1f, 0f, 0f, 1f, 0f, 0f)
    private fun turn(s: String?): Turn {
        if (s.isNullOrBlank()) return STILL
        var t = STILL
        for (m in Regex("""(\w+)\s*\(([^)]*)\)""").findAll(s)) {
            val v = NUMBER.findAll(m.groupValues[2]).map { it.value.toFloat() }.toList(); fun n(i: Int, or: Float = 0f): Float { return v.getOrElse(i) { or } }
            t = t.then(when (m.groupValues[1]) {
                "translate" -> Turn(1f, 0f, 0f, 1f, n(0), n(1)); "scale" -> Turn(n(0, 1f), 0f, 0f, n(1, n(0, 1f)), 0f, 0f)
                "rotate" -> { val r = n(0) * PI.toFloat() / 180; val c = cos(r); val i = sin(r); val x = n(1); val y = n(2); Turn(c, i, -i, c, x - c * x + i * y, y - i * x - c * y) }
                "matrix" -> if (v.size == 6) Turn(v[0], v[1], v[2], v[3], v[4], v[5]) else STILL
                "skewX" -> Turn(1f, 0f, tan(n(0) * PI.toFloat() / 180), 1f, 0f, 0f); "skewY" -> Turn(1f, tan(n(0) * PI.toFloat() / 180), 0f, 1f, 0f, 0f); else -> STILL
            })
        }
        return t
    }

    /**
     * Lines for one pen without colours: outlines only, the longest first within what [most] allows, with points thinned
     * out so a finger can follow them. The page itself, drawn as a big rectangle, is left out.
     */
    fun lines(all: List<Stroke>, most: Int = 60): List<FloatArray> = all.filter { s -> s.at.size >= 4 && s.long > 12 && !(s.closed && s.at.filterIndexed { i, _ -> i % 2 == 0 }.let { it.max() - it.min() } > 960 && s.at.filterIndexed { i, _ -> i % 2 == 1 }.let { it.max() - it.min() } > 960) }.take(most).map { thin(it.at) }
    private fun thin(p: FloatArray): FloatArray { val out = Points(); out.add(p[0], p[1]); var long = 0f; for (i in 2 until p.size step 2) long += hypot(p[i] - p[i - 2], p[i + 1] - p[i - 1]); val gap = min(9f, long / 28); for (i in 2 until p.size - 2 step 2) if (hypot(p[i] - out.v[out.n - 2], p[i + 1] - out.v[out.n - 1]) > gap) out.add(p[i], p[i + 1]); out.add(p[p.size - 2], p[p.size - 1]); return out.array() }
}
