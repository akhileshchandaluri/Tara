package dev.tara.app.phone

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import dev.tara.app.Tara
import dev.tara.engine.Does
import dev.tara.engine.Mark
import dev.tara.engine.Role
import dev.tara.engine.SkillStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Watches one demonstration. It starts when someone says "teach", shows a counter the whole time, and forgets everything if they cancel. */
class Recorder(private val hands: Hands) {
    private val list = MutableStateFlow<List<SkillStep>>(emptyList())
    val steps: StateFlow<List<SkillStep>> get() = list
    var on = false; private set
    var name: String? = null; private set
    /** The screen just before the latest touch. Afterwards the control may already be gone. */
    private var last: Look? = null
    private var job: Job? = null
    private var app: String? = null
    private var tapped = 0L

    fun start(called: String?) { name = called; list.value = emptyList(); app = null; on = true; hands.listen(true); peek(0) }
    fun stop(): List<SkillStep> { on = false; job?.cancel(); last = null; hands.listen(false); return list.value }

    private fun peek(wait: Long = 90) { job?.cancel(); job = Tara.scope.launch { delay(wait); last = withContext(Dispatchers.Default) { hands.look() } } }
    private fun add(s: SkillStep) { list.value += s }

    fun hear(e: AccessibilityEvent) {
        if (!on) return
        val from = e.packageName?.toString() ?: return
        if (from == hands.packageName || from == "com.android.systemui") return
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> { arrive(from); peek() }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, AccessibilityEvent.TYPE_WINDOWS_CHANGED, AccessibilityEvent.TYPE_VIEW_SCROLLED -> peek()
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                val home = isHome(from)
                if (!home) { arrive(from); press(e, from, e.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) }
                peek()
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> if (!e.isPassword && !isHome(from)) typed(e, from)
        }
    }

    private fun isHome(p: String) = p == homeApp
    private val homeApp: String? by lazy { hands.packageManager.resolveActivity(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName }

    private fun arrive(p: String) {
        if (p == app || isHome(p) || Tara.apps.launcher(p) == null) return
        // Moving on by itself, right after a tap, belongs to that tap.
        val led = app != null && SystemClock.uptimeMillis() - tapped < 2500
        app = p
        if (!led) add(SkillStep(Does.OPEN, p, Tara.apps.label(p)))
    }

    private fun press(e: AccessibilityEvent, from: String, hold: Boolean) {
        tapped = SystemClock.uptimeMillis()
        val said = (e.contentDescription?.toString() ?: e.text.joinToString(", ")).trim()
        val src = runCatching { e.source }.getOrNull()
        val box = Rect().also { src?.getBoundsInScreen(it) }
        val id = src?.viewIdResourceName?.substringAfter('/').orEmpty()
        val look = last?.takeIf { it.scene.app == from }
        val node = look?.scene?.nodes?.filter { it.clickable || it.checkable || it.holdable }?.let { all ->
            all.firstOrNull { src != null && it.box.left == box.left && it.box.top == box.top && it.box.right == box.right && it.box.bottom == box.bottom && it.id == id }
                ?: all.filter { id.isNotEmpty() && it.id == id && (said.isEmpty() || look.scene.name(it).startsWith(said.take(24))) }.singleOrNull() ?: all.filter { said.isNotEmpty() && look.scene.name(it) == said }.singleOrNull()
        }
        val mark = if (node != null) look.scene.mark(node) else {
            if (said.isEmpty() && id.isEmpty()) return
            val m = hands.resources.displayMetrics
            Mark(said.take(120).ifBlank { null }, null, id.ifBlank { null }, Role.BUTTON, x = if (box.isEmpty) .5f else box.exactCenterX() / m.widthPixels, y = if (box.isEmpty) .5f else box.exactCenterY() / m.heightPixels)
        }
        val label = (mark.text ?: mark.hint ?: mark.id?.replace('_', ' ') ?: "a button").take(60)
        add(SkillStep(if (hold) Does.HOLD else Does.TAP, from, label, mark))
    }

    private fun typed(e: AccessibilityEvent, from: String) {
        val text = e.text.joinToString(" ").trim()
        if (text.isEmpty()) return
        val src = runCatching { e.source }.getOrNull()
        if (src?.isPassword == true) return
        val prev = list.value.lastOrNull()
        val look = last?.takeIf { it.scene.app == from }
        val node = look?.scene?.nodes?.firstOrNull { it.editable && (it.focused || it.id.isNotEmpty() && it.id == src?.viewIdResourceName?.substringAfter('/')) }
        // Typing arrives one letter at a time. Only the finished text is a step.
        if (prev?.does == Does.TYPE && prev.app == from) { list.value = list.value.dropLast(1) + prev.copy(text = text, label = text); return }
        add(SkillStep(Does.TYPE, from, text, node?.let { n -> look.scene.mark(n).copy(text = null) }, text))
    }

    /** The tap that opened a keyboard, followed by typing, was only there to start the typing. */
    fun finished(): List<SkillStep> {
        val out = ArrayList<SkillStep>()
        for (s in list.value) {
            val p = out.lastOrNull()
            if (s.does == Does.TYPE && p?.does == Does.TAP && p.target?.role == Role.FIELD) out.removeAt(out.lastIndex)
            out += s
        }
        // A search that was typed and led somewhere new was submitted from the keyboard, which Android doesn't report.
        return out.mapIndexed { i, s -> if (s.does == Does.TYPE && (i == out.lastIndex || out[i + 1].does != Does.TAP) ) s.copy(submit = true) else s }
    }
}
