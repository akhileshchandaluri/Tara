package dev.tara.app.phone

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityWindowInfo
import android.util.Log
import dev.tara.app.Tara
import dev.tara.app.data.Outcome
import dev.tara.app.data.Row
import dev.tara.app.data.Status
import dev.tara.engine.Act
import dev.tara.engine.play.Pixels
import dev.tara.engine.Box
import dev.tara.engine.Does
import dev.tara.engine.Found
import dev.tara.engine.Guard
import dev.tara.engine.Key
import dev.tara.engine.Mark
import dev.tara.engine.Names
import dev.tara.engine.Node
import dev.tara.engine.Radio
import dev.tara.engine.Role
import dev.tara.engine.Scene
import dev.tara.engine.SkillStep
import dev.tara.engine.Way
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** One look at the screen: the engine's picture of it, and Android's own handle for each control in the same order. */
class Look(val scene: Scene, private val real: List<AccessibilityNodeInfo>) {
    fun real(n: Node) = real[n.at]
    /** The same page with more known about some of its items. */
    fun with(change: (Node) -> Node) = Look(Scene(scene.app, scene.nodes.map(change), scene.width, scene.height, scene.keyboard), real)
    /** The same page with what could be read in its picture. */
    fun with(lines: List<dev.tara.engine.Painted>): Look { if (lines.isEmpty() || real.isEmpty()) return this; val s = scene.with(lines); return Look(s, real + List(s.nodes.size - real.size) { real[0] }) }
}

/**
 * Tara's hands. Everything she does on a screen goes through here, and she keeps out of banking, payment and password
 * screens altogether.
 */
class Hands : AccessibilityService() {

    lateinit var buddy: Buddy private set
    @Volatile private var changed = 0L
    /** How long nothing has changed on the screen. */
    val quiet: Long get() = SystemClock.uptimeMillis() - changed
    private var showing: String? = null
    /** The apps that were in front, latest last, for "go back to where I was". */
    private val trail = ArrayDeque<String>()
    val recorder = Recorder(this)
    val eyes = Eyes(this)
    val gaze = Gaze(this)
    /** From when until when a touch on the screen is Tara's own. Any other touch is the person taking over. */
    private var mine = 0L
    private var since = 0L
    /** Until when a press she made without touching the glass may still be reported as a touch. On a slow phone that takes seconds. */
    private var poked = 0L; private val ECHO = 4000L
    /**
     * Whether a touch made [at] this moment was hers. The news of it can arrive much later, so its own time is what counts.
     * A finger comes from the touch screen, which has a number of its own, so it is never mistaken for hers. Her presses are
     * reported without one, and touches by other means only count as hers while she is moving.
     */
    fun hers(at: Long, device: Int) = device <= 0 && (at in since - 30..mine || device == 0 && at <= poked)
    fun why(at: Long) = "${at - since} ms after her last one began, ${at - mine} ms after it ended, now ${SystemClock.uptimeMillis() - at}"
    val locked get() = getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked || !getSystemService(android.os.PowerManager::class.java).isInteractive

    override fun onServiceConnected() {
        live = this
        listen(false)
        // Should Android have connected her twice, the one before has to go, or there would be two of her.
        if (::buddy.isInitialized) buddy.remove(); buddy = Buddy(this)
        // Android may be asking something at this very moment.
        if (buddy.inTheWay()) buddy.shy(true)
        state.value = true
        Tara.sentry.attach()
        dev.tara.app.ui.Allow.back()
        // Android restarts this service after an update or a reboot. If she was awake before, she is awake again.
        Tara.hear()
        Tara.updater.back(true)
        lost = false; Tara.scope.launch { for (t in longArrayOf(900, 2000, 5000)) { delay(t); if (live !== this@Hands) return@launch; if (cut) { blind(); return@launch } } }
    }

    /**
     * Android has taken her view away without telling her: she looks connected and sees nothing. That happens when her access goes off and on again in the
     * very moment in which the app is replaced by a newer one. Only switching it off and on once more helps, so she says that and doesn't blame an app.
     */
    val cut get() = runCatching { serviceInfo == null }.getOrDefault(false)
    fun blind() { Log.w("Tara", "Android has cut her view off"); lost = true; gone() }

    override fun onUnbind(intent: Intent?): Boolean { gone(); return super.onUnbind(intent) }
    override fun onDestroy() { gone(); super.onDestroy() }
    private fun gone() { if (live === this) { live = null; state.value = false }; if (::buddy.isInitialized) buddy.remove() }
    override fun onInterrupt() {}

    private var close = false
    /** During a job every change counts at once. While Tara is only watching, changes come in batches, and paused she hears nothing but which app is in front. */
    fun listen(closely: Boolean) {
        close = closely
        val watch = gaze.wanted
        serviceInfo = (serviceInfo ?: return).apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or (if (closely || watch) AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED or AccessibilityEvent.TYPE_VIEW_CLICKED else 0) or
                (if (closely) AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED or AccessibilityEvent.TYPE_VIEW_CLICKED or AccessibilityEvent.TYPE_VIEW_LONG_CLICKED or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED else 0)
            notificationTimeout = if (closely) 0 else if (watch) 120 else 60
        }
        if (!watch) gaze.forget()
    }

    /** What an app has just said in one of those little windows that go away by themselves, and when: "Added to cart", "Not available in your region". */
    @Volatile private var word: Pair<String, Long>? = null
    fun told(since: Long): String? = word?.takeIf { it.second >= since }?.first

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val app = e.packageName?.toString()
        // Notifications come this way too. They are none of her business here, and nothing has changed on the screen.
        if (e.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            if (app != packageName && e.className?.contains("Toast") == true) e.text.joinToString(" ").trim().removeSuffix(app?.let(Tara.apps::label).orEmpty()).trim().take(160).takeIf { it.isNotEmpty() }?.let { word = it to SystemClock.uptimeMillis(); Log.i("Tara", "The app says: “$it”") }
            return
        }
        // Her own bubble changes with every step. Waiting for that to calm down would only slow her.
        if (app != packageName) changed = SystemClock.uptimeMillis()
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && app != null) { arrived = app to changed; if (buddy.inTheWay(app)) buddy.shy(true) }
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && app != null && app != packageName && app != "com.android.systemui" && app != "android" && !isKeyboard(app)) {
            if (app != showing) {
                if (Tara.apps.launcher(app) != null || home(app)) { trail -= app; trail += app; while (trail.size > 12) trail.removeFirst() }
                showing = app; Tara.sentry.opened(app)
            }
        }
        recorder.hear(e)
        if (near.get() == 0 && e.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && app != null && app != packageName) Tara.charter.pressed(app, (e.contentDescription ?: e.text.joinToString(", ")).toString())
        if (leading && e.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && app != packageName) e.source?.let { s -> pressed = Rect().also(s::getBoundsInScreen) }
        if (app != packageName) gaze.stir()
    }

    /** Android's settings can stand in for a home screen while a phone starts. They still are no home screen. */
    private val homes: Set<String> by lazy { packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).filterNot { it.activityInfo.name.endsWith("FallbackHome") || it.activityInfo.packageName == "com.android.settings" }.map { it.activityInfo.packageName }.toSet() }
    fun home(app: String) = app in homes

    private fun isKeyboard(app: String) = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$app/") == true

    // ---- Looking ----

    fun screen(): Rect = if (Build.VERSION.SDK_INT >= 30) getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds else Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)

    private fun fronts(): List<AccessibilityWindowInfo> {
        val size = screen()
        val r = Rect()
        return runCatching { windows }.getOrNull().orEmpty().filter { w ->
            w.getBoundsInScreen(r)
            w.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && w.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD && w.type != AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER && r.height() > size.height() / 7
        }.sortedWith(compareByDescending<AccessibilityWindowInfo> { it.isActive || it.isFocused }.thenByDescending { it.layer })
    }

    /** The window someone is looking at, if it fills most of the screen. A small dialog is better pictured with what is around it. */
    fun window(): AccessibilityWindowInfo? = fronts().firstOrNull()?.takeIf { w -> val r = Rect().also(w::getBoundsInScreen); r.height() > screen().height() * 3 / 5 && r.width() > screen().width() / 2 && w.type == AccessibilityWindowInfo.TYPE_APPLICATION }

    private fun top(): AccessibilityNodeInfo? {
        for (w in fronts()) w.root?.let { if (it.packageName != packageName) return it }
        return rootInActiveWindow?.takeIf { it.packageName != packageName }
    }

    fun front(): String? = top()?.packageName?.toString()

    /** Android remembers what was on the screen until it hears that something changed, and on a busy phone that news can take seconds. This makes it look again. */
    fun fresh() { kept = null; if (Build.VERSION.SDK_INT >= 33) runCatching { clearCache() } }

    /** The app that showed a new page last, and when. */
    @Volatile var arrived: Pair<String, Long> = "" to 0L; private set
    /** Waits until [app] shows a page that wasn't there at [since]. For handing something to an app that is open already. */
    suspend fun turns(app: String, since: Long, most: Long): Boolean { val end = SystemClock.uptimeMillis() + most; while (!(arrived.first == app && arrived.second >= since)) { if (SystemClock.uptimeMillis() > end) return false; delay(24) }; return true }

    /** Waits until [app] is in front, or [most] is over. */
    suspend fun comes(app: String, most: Long): Boolean {
        val end = SystemClock.uptimeMillis() + most; var n = 0
        while (front() != app) {
            if (SystemClock.uptimeMillis() > end) { android.util.Log.i("Tara", "$app didn't come up. In front is ${front()}, windows ${runCatching { windows.map { "${it.type} ${it.root?.packageName} ${it.isActive}" } }.getOrNull()}"); return false }
            delay(40); if (++n % 12 == 0) fresh()
        }
        return true
    }

    /**
     * Opens [app] the way a tap on its icon does, and waits until it is there. A page of another app may still lie on top of it, such as
     * a picker for ringtones or photos. When the way is to go [through] to the app itself, that page is closed first, as a person would do it.
     * Some icons lead to a different app altogether, the one of Lens for example, and then that is where they were meant to lead.
     */
    suspend fun bring(app: String, label: String, through: Boolean = true): Boolean {
        val was = front(); if (was == app) return true
        val i = Tara.apps.launcher(app) ?: return false; if (Door.open(i, label) != Door.Went.OPENED) return false
        val end = SystemClock.uptimeMillis() + 6_000; var other: String? = null; var since = 0L; var backs = 0; var n = 0
        while (SystemClock.uptimeMillis() < end) {
            val f = front(); val now = SystemClock.uptimeMillis(); if (f == app) return true
            // It wants to know something first, such as a permission. That is the app, too.
            if (f != null && f != was && dev.tara.app.agent.Worker.asks(f)) return true
            val calls = getSystemService(android.media.AudioManager::class.java).mode != android.media.AudioManager.MODE_NORMAL
            // What was in front before may only be slow to go, unless it is a page that has no icon of its own.
            if (f == null || calls || home(f) || f == was && Tara.apps.launcher(f) != null) other = null
            else if (f != other) { other = f; since = now }
            else if (now - since > 600) {
                if (!through) return true
                if (++backs > 3) break
                Log.i("Tara", "$f lies on top of $app"); performGlobalAction(GLOBAL_ACTION_BACK)
                val till = now + 1500; while (front() == f && SystemClock.uptimeMillis() < till) { delay(40); fresh() }
                val g = front(); if (g == app) return true
                // There was nothing below it, so that is where the icon leads.
                if (g != null && f != was && (home(g) || g == was)) { Door.open(Tara.apps.launcher(app)!!, label); val t = SystemClock.uptimeMillis() + 3000; while (front().let { it != f && it != app } && SystemClock.uptimeMillis() < t) delay(40); return front().let { it == f || it == app } }
                other = null
            }
            delay(40); if (++n % 12 == 0) fresh()
        }
        // Once more, and this time from its first page, where nothing can lie on top of it.
        Tara.apps.launcher(app)?.component?.let { c -> Door.open(Intent.makeRestartActivityTask(c), label) }
        return comes(app, 8_000)
    }

    fun look(): Look? {
        val root = top() ?: return null
        val nodes = ArrayList<Node>(256); val real = ArrayList<AccessibilityNodeInfo>(256)
        val r = Rect(); val whole = screen(); var veiled = 0
        fun child(n: AccessibilityNodeInfo, i: Int) = if (Build.VERSION.SDK_INT >= 33) n.getChild(i, AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID) else n.getChild(i)
        fun add(n: AccessibilityNodeInfo, parent: Int, deep: Int = 0) {
            if (nodes.size >= 1400) return
            n.getBoundsInScreen(r)
            // Some apps wrap a text that everyone can see in a layer that calls itself hidden. Only a few layers are looked behind, and only on the screen.
            if (!n.isVisibleToUser) { if (deep < 3 && veiled < 260 && !r.isEmpty && Rect.intersects(r, whole)) for (i in 0 until n.childCount) { veiled++; child(n, i)?.let { add(it, parent, deep + 1) } }; return }
            val at = nodes.size
            nodes += Node(at, parent, n.role(), n.text?.toString()?.trim().orEmpty().take(400), (n.contentDescription ?: if (Build.VERSION.SDK_INT >= 26) n.hintText else null)?.toString()?.trim().orEmpty().take(200),
                n.viewIdResourceName?.substringAfter('/').orEmpty(), Box(r.left, r.top, r.right, r.bottom), n.isClickable, n.isLongClickable, n.isEditable, n.isScrollable, n.isCheckable, n.isChecked, n.isSelected, n.isEnabled, n.isFocused, n.isPassword, n.rangeInfo?.takeIf { "SeekBar" in (n.className ?: "") || n.actionList.any { a -> a.id == AccessibilityAction.ACTION_SET_PROGRESS.id } }?.let { if (it.max > it.min) ((it.current - it.min) / (it.max - it.min)).coerceIn(0f, 1f) else null },
                n.rangeInfo?.let { if (it.type == AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT && it.max - it.min in 1f..60f) (it.max - it.min).toInt() + 1 else 0 } ?: 0)
            real += n
            for (i in 0 until n.childCount) child(n, i)?.let { add(it, at) }
        }
        add(root, -1)
        val s = screen()
        return Look(Scene(root.packageName?.toString().orEmpty(), nodes, s.width(), s.height(), runCatching { windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }.getOrDefault(false)), real)
    }

    private fun AccessibilityNodeInfo.role(): Role {
        val c = className?.toString()?.substringAfterLast('.').orEmpty()
        val said = extras?.getCharSequence("AccessibilityNodeInfo.roleDescription")?.toString()?.lowercase().orEmpty()
        return when {
            isEditable -> Role.FIELD
            "Switch" in c || "ToggleButton" in c || said == "switch" -> Role.SWITCH
            "Spinner" in c || said == "dropdown menu" || said == "drop down menu" -> Role.DROPDOWN
            "RadioButton" in c || "CheckedTextView" in c -> Role.OPTION
            "CheckBox" in c -> Role.CHECK
            "Tab" in c || said == "tab" -> Role.TAB
            "SeekBar" in c || rangeInfo != null -> Role.SLIDER
            "Button" in c || said == "button" -> Role.BUTTON
            isScrollable -> Role.LIST
            "Image" in c -> if (isClickable) Role.BUTTON else Role.IMAGE
            isClickable && childCount == 0 -> Role.BUTTON
            isClickable -> Role.ITEM
            text != null -> Role.TEXT
            else -> Role.OTHER
        }
    }

    /** Waits until the screen has been still for a moment, and never longer than [most]. */
    suspend fun settle(still: Long = 110, most: Long = 1600) {
        val start = SystemClock.uptimeMillis()
        delay(40)
        while (true) {
            val now = SystemClock.uptimeMillis()
            if (now - changed >= still || now - start >= most) return
            delay(16)
        }
    }

    private val near = java.util.concurrent.atomic.AtomicInteger()
    /** Hears of every change while [f] is at work. Telling Android so takes time itself, so a job says it once and not with every press. */
    suspend fun <T> closely(f: suspend () -> T): T { if (near.getAndIncrement() == 0) listen(true); try { return f() } finally { if (near.decrementAndGet() == 0 && !recorder.on) listen(false) } }

    /** Waits until nothing has changed for [still]. Comes back at once if that is so already, which [settle] can't know after a press. */
    suspend fun calm(still: Long, most: Long) { val end = SystemClock.uptimeMillis() + most; while (quiet < still && SystemClock.uptimeMillis() < end) delay(minOf(16, still)) }

    /** The last look and when it began. As long as nothing has changed since, nobody has to look again. */
    @Volatile private var kept: Pair<Look, Long>? = null
    /**
     * Waits for what a press brings: the first look in which something is different, and that is still the same a moment later. The animation
     * goes on meanwhile, and nobody has to wait for its end: Android knows a button wherever it is sliding to.
     */
    private suspend fun brings(before: Int, since: Long, most: Long, /** The page is known from its picture only. */ painted: Boolean = false): Look? {
        var last: Look? = null; var print = before; var looked = 0L
        while (true) {
            val now = SystemClock.uptimeMillis()
            // Something was reported, or it is time to look anyway, because some pages never say a word.
            if (changed >= looked || now - looked > 150) {
                looked = now; val l = if (painted) glance() else bare(); val p = l?.scene?.print()
                if (l != null && p != null) { last = l; if (p != before && p == print) return l; print = p }
            } else if (print != before) return last
            if (SystemClock.uptimeMillis() - since > most || (word?.second ?: 0) >= since && now - since > 150) return last
            delay(if (print != before) 48 else 14)
        }
    }

    /** What Android says about the screen, and nothing else. Whether something has changed shows without a picture. */
    private suspend fun bare(): Look? = withContext(Dispatchers.Default) { val t = SystemClock.uptimeMillis(); look()?.also { if (!it.scene.blank) kept = it to t } }

    private suspend fun glance() = withContext(Dispatchers.Default) {
        val t = SystemClock.uptimeMillis(); val l = look() ?: return@withContext null; if (!l.scene.blank) { kept = l to t; return@withContext l }
        // A page that is only just opening has no words yet either. Those are worth a moment, and need no picture.
        if (SystemClock.uptimeMillis() - changed < 500) { settle(260, 900); look()?.let { if (!it.scene.blank) return@withContext it } }
        wear(look() ?: l)
    }

    val glasses = Glasses(this)
    private class Read(val app: String, val at: Long, val lines: List<dev.tara.engine.Painted>, /** What the picture looked like. */ val look: Int)
    private var read: Read? = null
    /**
     * Some apps keep their page to themselves, and games never say a word. Then she reads the picture of the screen, on the
     * phone and nowhere else. Never in apps that are none of her business. Without [anew] only what she has read before counts.
     */
    suspend fun wear(l: Look, anew: Boolean = true): Look {
        val s = l.scene; if (!s.blank || home(s.app) || s.app == packageName || locked || !eyes.able || !glasses.able || s.offLimits() != null) return l
        // In a game every moment counts, and there is nothing to read on a board.
        if (Tara.runner.live.value?.let { it.busy && it.acts.any { a -> a is Act.Game } } == true) return l
        val t = SystemClock.uptimeMillis(); read?.takeIf { it.app == s.app && changed <= it.at && t - it.at < (if (anew) 260 else 20_000) }?.let { return l.with(it.lines) }
        if (!anew) return l
        // Such a page never says that it has changed, so every time a new picture tells. It is only read again if it looks different.
        val p = eyes.photo() ?: return l; val look = p.pixels(6).at.contentHashCode()
        val lines = read?.takeIf { it.app == s.app && it.look == look }?.lines ?: glasses.read(p)
        read = Read(s.app, SystemClock.uptimeMillis(), lines, look)
        // What the picture says can be private as well.
        return l.with(lines).takeIf { it.scene.offLimits() == null } ?: l
    }
    /** The screen, or what it becomes within a moment. An app that is only just opening shows nothing at first. */
    suspend fun patient(): Look? {
        val end = SystemClock.uptimeMillis() + 2600
        while (true) { glance()?.takeIf { it.scene.nodes.size > 1 }?.let { return it }; if (SystemClock.uptimeMillis() > end) return glance(); fresh(); delay(160) }
    }
    private fun blocked(l: Look): String? = l.scene.offLimits()

    // ---- Doing ----

    suspend fun does(a: Act): Outcome = closely {
        when (a) {
            is Act.Press -> press(a)
            is Act.Tap -> {
                val l = patient() ?: return@closely a.no("There's nothing on screen to tap.")
                blocked(l)?.let { return@closely a.no(it) }
                Regex("""(?:number |#|no\.? )?(\d{1,3})""", RegexOption.IGNORE_CASE).matchEntire(a.label.trim())?.let { m ->
                    numbered.getOrNull(m.groupValues[1].toInt() - 1)?.let { mark ->
                        buddy.badges(emptyList())
                        val n = (l.scene.locate(mark) as? Found.One)?.node ?: return@closely a.no("Number ${m.groupValues[1]} isn't there any more. Say “show numbers” again.")
                        return@closely tap(a, l, n, a.hold)
                    }
                }
                when (val f = l.scene.find(a.label)) {
                    Found.None -> further(a, l) ?: a.no("“${a.label}” isn't on this screen.")
                    is Found.Several -> Outcome(a, Status.NEEDS, "Which ${a.label}?", "There are ${f.nodes.size} on this screen. Try “tap the first ${a.label}”.", rows = f.nodes.map { Row(l.scene.name(it)) })
                    is Found.One -> tap(a, l, f.node, a.hold)
                }
            }
            is Act.Type -> type(a, a.text, a.into, a.submit, null)
            is Act.Scroll -> scroll(a, a.way, a.much, a.pace).let { o ->
                // Some people swipe right to go right and some to pull the left page in. When one of them leads nowhere, it was the other.
                val other = when (a.way) { Way.LEFT -> Way.RIGHT; Way.RIGHT -> Way.LEFT; else -> null }
                if (o.status == Status.DONE || other == null ) o else scroll(a, other, a.much, a.pace).takeIf { it.status == Status.DONE } ?: o
            }
            is Act.Zoom -> zoom(a, a.into, a.much)
            Act.ReadScreen -> read(a)
            Act.Letters -> letters(a)
            is Act.Touch -> touch(a).first
            is Act.Drag -> drag(a)
            is Act.Seek -> seek(a)
            is Act.Point -> point(a)
            is Act.Numbers -> numbers(a)
            else -> a.no("That isn't something to do on a screen.")
        }
    }

    suspend fun tap(a: Act, l: Look, n: Node, hold: Boolean = false): Outcome {
        val name = l.scene.name(n).ifBlank { "it" }
        if (Guard.spends(name, l.scene.app)) return a.no("“$name” spends money, so that tap is yours.")
        if (rehearse?.let { r -> r.containsMatchIn(name) || l.scene.name(n).isBlank() && r.containsMatchIn(n.id.replace('_', ' ')) } == true) { buddy.fly(n.box.x, n.box.y); Log.i("Tara", "Rehearsal: would press “${name.take(70)}”"); return a.done("Would press ${Names.short(name)}", Tara.apps.label(l.scene.app)) }
        val before = l.scene.print(); val at = SystemClock.uptimeMillis(); val painted = n.painted || l.scene.nodes.any { it.painted }
        if (!press(l, n, hold)) return a.no("“$name” went away just before the tap.")
        // A switch that is slow to answer must not be flipped back by a second press. What counts is how it really stands, and it gets time for that.
        val lever = if (painted) null else (listOf(n, l.scene.touchable(n)) + l.scene.nodes.filter { x -> x.checkable && l.scene.touchable(n).box.holds(x.box) }).firstOrNull { it.checkable }?.let { x -> l.real(x) to x.checked }
        fun flipped() = lever?.let { (x, was) -> runCatching { x.refresh() && x.isChecked != was }.getOrDefault(false) } == true
        var after = brings(before, at, if (lever != null) 1700 else 850, painted)
        if (lever != null && flipped()) { calm(60, 500); return a.done("Tapped ${Names.short(name)}", Tara.apps.label(l.scene.app)) }
        // The app has answered. Pressing it again wouldn't make the answer any better.
        told(at)?.let { w -> return if (Guard.refuses(w)) a.no("${Tara.apps.label(l.scene.app)} says: “$w”") else a.done("Tapped ${Names.short(name)}", "“$w”") }
        // Some buttons only listen to one of the two ways of pressing. If nothing at all has come of the first, the other one is tried once,
        // but never with something that would be undone or done twice.
        if (after != null && !hold && after.scene.print() == before && !Guard.isFinal(name) && !TWICE.containsMatchIn(name)) {
            val same = after.scene.still(n)
            if (same != null) { Log.i("Tara", "Nothing came of pressing “${name.take(40)}”, so she presses it the other way"); press(after, same, false, other = true); after = brings(before, SystemClock.uptimeMillis(), 500, painted) }
        }
        // Pages that load over the network show nothing at first. A little patience now saves pressing it twice.
        if (after != null && after.scene.print() == before) after = brings(before, SystemClock.uptimeMillis(), 1800, painted)
        val moved = after == null || after.scene.print() != before
        val short = Names.short(name)
        return if (moved) a.done("${if (hold) "Held" else "Tapped"} $short", Tara.apps.label(l.scene.app)) else Outcome(a, Status.SENT, "Tapped $short", "Nothing on the screen changed")
    }

    /** Presses [n] only to see what is behind it, and doesn't wait long for something that isn't coming. */
    suspend fun peek(l: Look, n: Node): Look? { val at = SystemClock.uptimeMillis(); if (!press(l, n, false)) return null; return brings(l.scene.print(), at, 700) }

    /** "The second video", when only one fits on the screen: a little further down and counting on, instead of giving up. */
    private suspend fun further(a: Act.Tap, l: Look): Outcome? {
        val (n, kind) = l.scene.counted(a.label) ?: return null
        val seen = LinkedHashSet<String>(); var look = l
        repeat(5) {
            for (x in look.scene.content(kind).orEmpty()) if (seen.add(look.scene.name(x)) && seen.size == n) { settle(60, 400); return tap(a, look, x, a.hold) }
            // With none of them in sight there is nothing to count, and whoever can judge the screen should.
            if (seen.isEmpty() || !look.scene.scrolls) return null
            if (scroll(a, Way.DOWN).status != Status.DONE) return null
            settle(120, 900); look = see() ?: return null
        }
        return null
    }

    /** For trying things out in someone's real accounts: whatever goes by such a name is found and pointed at, but not pressed. */
    @Volatile var rehearse: Regex? = null

    /** Presses [n], if it is still what it was. A screen can change in the time it takes to decide. */
    private suspend fun press(l: Look, n: Node, hold: Boolean, other: Boolean = false): Boolean {
        val t = l.scene.touchable(n)
        buddy.fly(n.box.x, n.box.y)
        if (n.painted) { poked = SystemClock.uptimeMillis() + ECHO; read = null; finger(n.box.x, n.box.y, if (hold) 650 else 60); return true }
        val real = l.real(t); val own = l.real(n)
        if (!real.refresh() || !own.refresh()) return false
        val r = Rect().also(own::getBoundsInScreen)
        val said = (own.text ?: own.contentDescription)?.toString()?.trim().orEmpty()
        if (r.isEmpty || n.text.isNotBlank() && said.isNotBlank() && Names.plain(said.take(60)) != Names.plain(n.text.take(60))) return false
        // On web pages whole sections call themselves clickable. Pressing one of those does nothing, so only a control about the size of its label counts.
        val far = t.at != n.at && (t.box.area > n.box.area * 14 || t.box.height > l.scene.height / 4)
        // Android tells every window about a press made this way as if a finger had touched the screen.
        poked = SystemClock.uptimeMillis() + ECHO
        // Many web pages only answer to a finger on the glass, because that is all they ever expected.
        val touch = web(real) != other
        val ok = if (far || touch && !hold) false else if (hold) real.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) else real.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (!ok) finger(r.centerX(), r.centerY(), if (hold) 650 else 60)
        return true
    }

    /** Whether [x] is part of a web page. */
    private fun web(x: AccessibilityNodeInfo): Boolean { var p: AccessibilityNodeInfo? = x; for (i in 0..24) { val q = p ?: return false; if (q.className?.contains("WebView") == true) return true; p = runCatching { q.parent }.getOrNull() }; return false }

    private fun path(vararg at: Int): Path {
        val s = screen()
        fun x(v: Int) = v.coerceIn(1, s.width() - 2).toFloat()
        fun y(v: Int) = v.coerceIn(1, s.height() - 2).toFloat()
        return Path().apply { moveTo(x(at[0]), y(at[1])); for (i in 2 until at.size step 2) lineTo(x(at[i]), y(at[i + 1])) }
    }

    /** Touches the glass the way a finger does. Tara makes herself see-through first, so she never presses herself. */
    private suspend fun gesture(d: GestureDescription, ms: Long, vararg at: Int): Boolean {
        buddy.letThrough(at)
        since = SystemClock.uptimeMillis(); mine = since + ms + 1600
        val end = CompletableDeferred<Boolean>()
        dispatchGesture(d, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { end.complete(true) }
            override fun onCancelled(d: GestureDescription?) { end.complete(false) }
        }, null)
        return (withTimeoutOrNull(ms + 1500) { end.await() } ?: false).also { mine = SystemClock.uptimeMillis() + 220 }
    }

    suspend fun finger(x: Int, y: Int, ms: Long = 60, x2: Int = x, y2: Int = y): Boolean = gesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(if (x2 != x || y2 != y) path(x, y, x2, y2) else path(x, y), 0, ms)).build(), ms, x, y, x2, y2)

    /** Two taps in one go: a piece, then where it should stand. */
    suspend fun taps(x: Int, y: Int, x2: Int, y2: Int, apart: Long = 110): Boolean = gesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path(x, y), 0, 45)).addStroke(GestureDescription.StrokeDescription(path(x2, y2), 45 + apart, 45)).build(), 90 + apart, x, y, x2, y2)

    /** Holds something, carries it over and lets go. */
    suspend fun carry(x: Int, y: Int, x2: Int, y2: Int, hold: Long = 0, ms: Long = 380): Boolean {
        if (hold == 0L) return finger(x, y, ms, x2, y2)
        buddy.letThrough(intArrayOf(x, y, x2, y2))
        since = SystemClock.uptimeMillis(); mine = since + hold + ms + 1600
        val pick = GestureDescription.StrokeDescription(path(x, y, x + 1, y), 0, hold, true)
        suspend fun part(s: GestureDescription.StrokeDescription, t: Long): Boolean {
            val end = CompletableDeferred<Boolean>()
            dispatchGesture(GestureDescription.Builder().addStroke(s).build(), object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { end.complete(true) }
                override fun onCancelled(d: GestureDescription?) { end.complete(false) }
            }, null)
            return withTimeoutOrNull(t + 1500) { end.await() } ?: false
        }
        if (!part(pick, hold)) return false
        return part(pick.continueStroke(path(x + 1, y, x2, y2), 0, ms, false), ms).also { mine = SystemClock.uptimeMillis() + 220 }
    }

    /** Draws one line with a finger. [at] is x, y, x, y and so on. */
    suspend fun stroke(at: IntArray, ms: Long): Boolean = gesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path(*at), 0, ms)).build(), ms, at[0], at[1], at[at.size - 2], at[at.size - 1])

    suspend fun type(a: Act, text: String, into: String?, submit: Boolean, mark: Mark?): Outcome {
        val l = glance() ?: return a.no("There's nowhere to type on this screen.")
        blocked(l)?.let { return a.no(it) }
        val fields = l.scene.nodes.filter { it.editable && it.enabled && l.scene.visible(it) }
        val f = mark?.let { (l.scene.locate(it) as? Found.One)?.node?.takeIf { n -> n.editable } }
            ?: into?.let { w -> (l.scene.find(w) as? Found.One)?.node?.takeIf { it.editable } ?: fields.maxByOrNull { Names.score(w, l.scene.name(it)) } }
            ?: fields.firstOrNull { it.focused } ?: fields.firstOrNull()
        if (f == null) {
            byKeys(a, text, submit)?.let { return it }
            // Many apps show a search button first and the real field only after it is pressed.
            val s = l.scene.nodes.firstOrNull { l.scene.visible(it) && it.clickable && (it.id.contains("search") || Names.plain(l.scene.name(it)).startsWith("search")) } ?: return a.no("There's nowhere to type on this screen.")
            press(l, s, false); settle()
            val again = glance() ?: return a.no("There's nowhere to type on this screen.")
            val g = again.scene.nodes.firstOrNull { it.editable && again.scene.visible(it) } ?: return a.no("There's nowhere to type on this screen.")
            return put(a, again, g, text, submit)
        }
        return put(a, l, f, text, submit)
    }

    /** What came of typing the way a keyboard does. */
    private enum class Keys { TYPED, SECRET, NONE }

    /**
     * Types into whatever has the cursor, the way a keyboard does. For boxes that apps draw themselves, which Android has no
     * handle on. Needs Android 13. Boxes for passwords say what they are, and are left alone.
     */
    private fun keys(text: String, submit: Boolean): Keys {
        if (Build.VERSION.SDK_INT < 33) return Keys.NONE
        val m = inputMethod ?: return Keys.NONE
        if (!m.currentInputStarted) return Keys.NONE
        val e = m.currentInputEditorInfo; val c = m.currentInputConnection ?: return Keys.NONE
        val kind = e?.inputType ?: 0; val look = kind and android.text.InputType.TYPE_MASK_VARIATION
        val words = kind and android.text.InputType.TYPE_MASK_CLASS == android.text.InputType.TYPE_CLASS_TEXT; val digits = kind and android.text.InputType.TYPE_MASK_CLASS == android.text.InputType.TYPE_CLASS_NUMBER
        if (words && look in setOf(android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD, android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) || digits && look == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD) return Keys.SECRET
        c.performContextMenuAction(android.R.id.selectAll); c.commitText(text, 1, null)
        if (submit) c.performEditorAction((e?.imeOptions ?: 0) and android.view.inputmethod.EditorInfo.IME_MASK_ACTION)
        return Keys.TYPED
    }
    /** True when some text box has the cursor, even one Android shows no handle for. */
    val writing: Boolean get() = Build.VERSION.SDK_INT >= 33 && inputMethod?.currentInputStarted == true && (inputMethod?.currentInputEditorInfo?.inputType ?: 0) != 0
    private suspend fun byKeys(a: Act, text: String, submit: Boolean): Outcome? = when (keys(text, submit)) {
        Keys.TYPED -> { settle(140, 1600); a.done("Typed “${text.take(60)}”", front()?.let(Tara.apps::label)) }
        Keys.SECRET -> a.no("That's a password box. Tara never types in those.")
        Keys.NONE -> null
    }

    /** Types into a box at this place that Android shows no trace of, instead of whatever is in it. */
    suspend fun write(a: Act, x: Int, y: Int, text: String): Outcome {
        if (Build.VERSION.SDK_INT < 33) return a.no("This app hides its text box, and Tara can only type there from Android 13 on.")
        if (!writing) { buddy.fly(x, y); finger(x, y, 60); withTimeoutOrNull(2000) { while (!writing) delay(50) }; settle(120, 900) }
        return byKeys(a, text, false) ?: a.no("This app doesn't let anyone else type into it.")
    }

    /** Whether the text box of the app in front holds exactly [text]. Looks for a moment, because apps take one to open. Null when nobody can tell. */
    suspend fun holds(text: String): Boolean? {
        val want = text.trim(); val end = SystemClock.uptimeMillis() + 2400; var last: Boolean? = null
        while (SystemClock.uptimeMillis() < end) {
            val boxes = glance()?.scene?.let { s -> s.nodes.filter { it.editable && s.visible(it) } }.orEmpty()
            if (boxes.any { it.text.trim() == want }) return true
            if (boxes.any { it.text.isNotBlank() && it.text != it.hint }) last = false
            if (Build.VERSION.SDK_INT >= 33 && writing) withContext(Dispatchers.IO) { runCatching { inputMethod?.currentInputConnection?.getSurroundingText(2000, 2000, 0)?.text?.toString() }.getOrNull() }?.let { got -> if (got.trim() == want) return true; last = false }
            delay(150)
        }
        return last
    }
    /** Replaces what is in the box with the cursor. */
    suspend fun rewrite(a: Act, text: String) = byKeys(a, text, false)?.status == Status.DONE

    /** Presses keys one after another, as fast as an app takes them, and says what stands in the display then. */
    suspend fun keys(a: Act, l: Look, all: List<Node>): Outcome = closely {
        blocked(l)?.let { return@closely a.no(it) }
        for (n in all) { buddy.fly(n.box.x, n.box.y); if (!l.real(l.scene.touchable(n)).performAction(AccessibilityNodeInfo.ACTION_CLICK)) finger(n.box.x, n.box.y, 40); delay(55) }
        settle(120, 700); fresh()
        val s = glance()?.scene; val shown = s?.nodes?.filter { s.visible(it) && it.box.y < s.height / 2 && !it.clickable || s.visible(it) && it.editable }?.map { it.text.trim() }?.firstOrNull { t -> t.any(Char::isDigit) && t.length < 40 }
        a.done(shown?.let { Regex("-?[\\d.,]+").findAll(it).lastOrNull()?.value } ?: "Done", "In ${Tara.apps.label(l.scene.app)}")
    }

    /** Searches in whatever app is open, the way a thumb does it: the box, or the magnifier and then the box, the words, and enter. */
    /** Waits until something came of a search: a few new words, or a page that has changed and stands still. */
    private suspend fun answers(was: Set<String>, words: String) {
        val start = SystemClock.uptimeMillis(); while (SystemClock.uptimeMillis() - start < 2600) { val s = glance()?.scene ?: break; val new = s.words.count { it !in was && it != words.trim() }; if (new >= 3 || (new > 0 || SystemClock.uptimeMillis() - start > 900) && quiet > 260) break; delay(50) }
    }

    suspend fun lookUp(a: Act, words: String, /** Without it she goes on at once and lets the app search by itself. */ wait: Boolean = true): Outcome = closely {
        var l = patient() ?: return@closely a.no("There's nothing here to search in."); blocked(l)?.let { return@closely a.no(it) }
        val start = SystemClock.uptimeMillis(); var last: String? = null; var box = l.scene.searchBox
        for (k in 0..1) {
            if (box != null) break
            val g = l.scene.glass(last) ?: break; last = l.scene.name(g).trim().ifBlank { g.id.replace('_', ' ') }; press(l, g, false)
            val end = SystemClock.uptimeMillis() + 2200
            while (SystemClock.uptimeMillis() < end) { delay(40); fresh(); val now = look() ?: continue; l = now; box = now.scene.searchBox ?: now.scene.nodes.filter { now.scene.visible(it) && it.editable && it.enabled && !it.password }.singleOrNull(); if (box != null || writing && now.scene.nodes.none { it.editable }) break }
            if (box == null && writing) break
        }
        // Some apps draw the box themselves. Android doesn't list it then, but the keyboard writes into it all the same.
        if (box == null && writing && last != null) {
            settle(80, 500); val was = l.scene.words.toSet(); val o = byKeys(a, words, true) ?: return@closely a.no("The search box doesn't take words."); if (o.status != Status.DONE) return@closely o
            if (wait) answers(was, words)
            Log.i("Tara", "Searched in ${front()} by keys within ${SystemClock.uptimeMillis() - start} ms"); return@closely a.done("“${words.take(60)}”", "Searched ${front()?.let(Tara.apps::label) ?: "here"}")
        }
        val b = box ?: return@closely a.no("This page has no search.").also { Log.i("Tara", "No search box in ${front()}, pressed ${last ?: "nothing"}") }
        calm(40, 400); l = glance() ?: l; val f = l.scene.still(b) ?: l.scene.searchBox ?: l.scene.nodes.firstOrNull { it.editable && l.scene.visible(it) } ?: return@closely a.no("The search box went away.")
        val was = l.scene.words.toSet(); val o = put(a, l, f, words, true)
        if (o.status == Status.FAILED) return@closely o
        // The keyboard's search key doesn't reach every app. Then the suggestion that says the same thing does.
        if (o.status == Status.SENT) { val now = glance() ?: return@closely o; val hit = now.scene.nodes.firstOrNull { now.scene.visible(it) && !it.editable && Names.plain(now.scene.name(it)) == Names.plain(words) && now.scene.touchable(it).clickable } ?: return@closely a.no("The search didn't start."); press(now, hit, false) }
        if (wait) answers(was, words)
        Log.i("Tara", "Searched in ${front()} within ${SystemClock.uptimeMillis() - start} ms")
        a.done("“${words.take(60)}”", "Searched ${front()?.let(Tara.apps::label) ?: "here"}")
    }

    private suspend fun put(a: Act, l: Look, f: Node, text: String, submit: Boolean): Outcome {
        if (f.password) return a.no("That's a password box. Tara never types in those.")
        val real = l.real(f)
        buddy.fly(f.box.x, f.box.y)
        real.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val ok = real.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
        if (!ok) { delay(160); return byKeys(a, text, submit) ?: a.no("This app doesn't let anyone else type into it.") }
        settle(80, 700)
        real.refresh()
        val there = real.text?.toString().orEmpty()
        if (text.isNotBlank() && there.trim() != text.trim() && !there.contains(text.trim().take(24))) return byKeys(a, text, submit) ?: a.no("The text didn't arrive.")
        if (submit) {
            val sent = if (Build.VERSION.SDK_INT >= 30) real.performAction(AccessibilityAction.ACTION_IME_ENTER.id) else false
            if (!sent) {
                val now = glance()
                val go = now?.scene?.nodes?.firstOrNull { now.scene.visible(it) && it.clickable && Names.plain(now.scene.name(it)) in setOf("search", "go", "submit query", "search button") }
                if (now != null && go != null) press(now, go, false) else return Outcome(a, Status.SENT, "Typed it", "Press search on the keyboard to go")
            }
            settle(140, 2200)
        }
        return a.done("Typed “${text.take(60)}”", Tara.apps.label(l.scene.app))
    }

    /**
     * Moves the page the way a finger does. Android's own command for this moves some apps by a sliver, and that looks as
     * if nothing had happened. [much] is in screens, 0 is only a little, and a quick one is let go so that it flies on.
     */
    suspend fun scroll(a: Act, way: Way, much: Int = 1, pace: Int = 0, /** Only inside this part of the page. */ on: Box? = null): Outcome {
        val l = patient() ?: return a.no("There's nothing here to scroll.")
        val s = screen(); val side = way == Way.LEFT || way == Way.RIGHT; val back = way == Way.UP || way == Way.LEFT || way == Way.TOP
        val pane = on ?: l.scene.nodes.filter { it.scrollable && l.scene.visible(it) && it.box.height > s.height() / 12 && it.box.width > s.width() / 3 }.maxByOrNull { if (side) -abs(it.box.height - it.box.width / 2L) else it.box.area }?.box
        val top = maxOf(pane?.top ?: 0, s.height() * 11 / 100); val low = minOf(pane?.bottom ?: s.height(), s.height() * 88 / 100)
        val high = (low - top).takeIf { it > s.height() / 5 } ?: (s.height() * 6 / 10); val mid = if (low - top > s.height() / 5) (top + low) / 2 else s.height() / 2
        val x = s.width() * 46 / 100
        /** One push. Unless it is meant to fly, the finger rests for a moment at the end, so nothing is skipped. */
        suspend fun push(share: Float, fly: Boolean, ms: Long): Boolean {
            val d = ((if (side) s.width() * 7 / 10 else high) * share / 2).toInt(); val y = if (side) (pane?.let { (it.top + it.bottom) / 2 } ?: mid).coerceIn(s.height() / 9, s.height() * 8 / 9) else mid
            val from = if (side) (if (back) s.width() / 2 - d else s.width() / 2 + d) else if (back) mid - d else mid + d; val to = if (side) s.width() - from else 2 * mid - from
            return if (side) finger(from, y, ms, to, y) else if (fly) finger(x, from, ms, x, to) else glide(x, from, x, to, ms)
        }
        val before = l.scene.print()
        val far = way == Way.TOP || way == Way.BOTTOM
        /** At the very top a page pulled further down loads itself anew, and whatever was chosen on it is gone. The list says itself whether anything is above. */
        fun starts(x: Look?): Boolean {
            if (!back || side || x == null) return false
            val p = x.scene.nodes.filter { n -> n.scrollable && x.scene.visible(n) && n.box.height > s.height() / 5 && n.box.width > s.width() / 2 }; if (p.isEmpty()) return false
            return p.all { n -> val r = x.real(n); r.refresh(); val can = r.actionList.map { it.id }; can.any { it in DOWNWARD } && can.none { it in UPWARD } }
        }
        if (starts(l)) return Outcome(a, Status.SENT, if (way == Way.TOP) "Already there" else "Nothing moved", "This page starts here")
        if (far) {
            // To the very end, but never for long: many feeds have none.
            val end = SystemClock.uptimeMillis() + 9000; var was = before; var same = 0
            while (SystemClock.uptimeMillis() < end && same < 2) { push(.8f, true, 90); settle(60, 420); val x = glance() ?: break; val now = x.scene.print(); if (now == was) same++ else same = 0; was = now; if (starts(x)) break }
        } else for (i in 0 until much.coerceIn(1, 30)) { if (i > 0 && starts(glance())) break; push(if (much == 0) .34f else .74f, pace > 0 || side, if (pace > 0) 120 else if (pace < 0) 620 else if (side) 190 else 280); if (i + 1 < much) settle(40, if (pace > 0) 260 else 520) }
        settle(90, 1100)
        var moved = glance()?.scene?.print() != before
        if (!moved && !far) {
            // Some lists only listen to Android itself.
            val again = glance(); val p = again?.scene?.nodes?.firstOrNull { it.scrollable && again.scene.visible(it) }
            if (p != null && again.real(p).performAction(if (back) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) { settle(90, 900); moved = glance()?.scene?.print() != before }
        }
        val big = when (way) { Way.UP -> "Scrolled up"; Way.DOWN -> "Scrolled down"; Way.TOP -> "Back at the top"; Way.BOTTOM -> "Far down"; Way.LEFT -> "To the left"; Way.RIGHT -> "To the right" }
        return if (moved) a.done(big, null) else Outcome(a, Status.SENT, if (far) "Already there" else "Nothing moved", if (far) null else if (back) "This page starts here" else "This page ends here")
    }

    /** Two fingers on the middle of the page or of [on], apart to come closer and together to step back. */
    suspend fun zoom(a: Act, into: Boolean, much: Int = 1, on: Box? = null): Outcome {
        val l = patient(); val s = screen(); val b = on ?: l?.scene?.canvas?.box
        val x = b?.x ?: (s.width() / 2); val y = (b?.y ?: (s.height() * 46 / 100)).coerceIn(s.height() / 5, s.height() * 4 / 5)
        val near = s.width() * 7 / 100; val far = s.width() * (if (much == 0) 17 else 31) / 100
        val was = eyes.photo()?.let { p -> withContext(Dispatchers.Default) { p.pixels(4).digest() } }
        val from = if (into) near else far; val to = if (into) far else near
        repeat(much.coerceIn(1, 4)) {
            // Slanted, the way a thumb and a finger lie on the glass.
            val one = path(x - from, y + from, x - to, y + to); val two = path(x + from, y - from, x + to, y - to)
            gesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(one, 0, 330)).addStroke(GestureDescription.StrokeDescription(two, 0, 330)).build(), 330, x - far, y + far, x + far, y - far, x - near, y + near, x + near, y - near)
            settle(60, 500)
        }
        val now = eyes.photo()?.let { p -> withContext(Dispatchers.Default) { p.pixels(4).digest() } }
        val moved = was == null || now == null || Pixels.changed(was, now) >= .01f
        return if (moved) a.done(if (into) "Zoomed in" else "Zoomed out", null) else Outcome(a, Status.SENT, "Nothing changed", "This page can't be zoomed" + if (into) "" else " out any further")
    }

    /** Pushes one row sideways, the way a notification or an email is put away. */
    suspend fun flick(a: Act, l: Look, n: Node, way: Way): Outcome {
        val row = l.scene.touchable(n).takeIf { it.box.height < l.scene.height / 3 } ?: n; val b = row.box; val name = l.scene.name(n).ifBlank { "it" }; val was = l.scene.print()
        val edge = b.width / 9; val left = b.left + edge; val right = b.right - edge
        if (!(if (way == Way.LEFT) finger(right, b.y, 170, left / 2, b.y) else finger(left, b.y, 170, right, b.y))) return a.no("“$name” went away just before that.")
        settle(120, 1200)
        return if (glance()?.scene?.print() != was) a.done("Swiped ${name.take(40)}", null) else Outcome(a, Status.SENT, "Nothing moved", "“${name.take(40)}” stays where it is")
    }

    /** Two quick taps on the same thing. */
    suspend fun twice(a: Act, l: Look, n: Node): Outcome {
        val name = l.scene.name(n).ifBlank { "it" }; if (Guard.spends(name, l.scene.app)) return a.no("“$name” spends money, so that tap is yours.")
        buddy.fly(n.box.x, n.box.y); taps(n.box.x, n.box.y, n.box.x, n.box.y, 80); settle(120, 900)
        return a.done("Tapped $name twice", Tara.apps.label(l.scene.app))
    }

    /** A finger that comes to rest before it lets go, so the page stops where it is. */
    suspend fun glide(x: Int, y: Int, x2: Int, y2: Int, ms: Long): Boolean {
        buddy.letThrough(intArrayOf(x, y, x2, y2))
        since = SystemClock.uptimeMillis(); mine = since + ms + 1700
        suspend fun part(k: GestureDescription.StrokeDescription, t: Long): Boolean {
            val end = CompletableDeferred<Boolean>()
            dispatchGesture(GestureDescription.Builder().addStroke(k).build(), object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { end.complete(true) }
                override fun onCancelled(d: GestureDescription?) { end.complete(false) }
            }, null)
            return withTimeoutOrNull(t + 1500) { end.await() } ?: false
        }
        val go = GestureDescription.StrokeDescription(path(x, y, x2, y2), 0, ms, true)
        if (!part(go, ms)) return false
        return part(go.continueStroke(path(x2, y2, x2, y2 + (if (y2 > y) 1 else -1)), 0, 90, false), 90).also { mine = SystemClock.uptimeMillis() + 220 }
    }

    // ---- Showing, seeking, carrying ----

    /** What the numbers on the screen stand for, while they are shown. */
    private var numbered: List<Mark> = emptyList()
    val numbering get() = numbered.isNotEmpty()

    private suspend fun numbers(a: Act.Numbers): Outcome {
        if (a.to == dev.tara.engine.Switch.OFF) { numbered = emptyList(); buddy.badges(emptyList()); return a.done("Numbers hidden", null) }
        val l = patient() ?: return a.no("There's nothing on screen to number.")
        blocked(l)?.let { return a.no(it) }
        val s = l.scene
        val all = s.nodes.filter { n -> s.visible(n) && n.enabled && (n.clickable || n.editable || n.checkable) && n.box.width > 20 && n.box.height > 20 && n.box.area < s.width.toLong() * s.height / 2 }
            // A row that can be pressed and holds nothing but its own button needs one number, not two.
            .let { c -> c.filter { n -> c.none { o -> o.at != n.at && n.box.holds(o.box) && o.box.area * 10 > n.box.area * 7 } } }.sortedWith(compareBy({ it.box.top / 40 }, { it.box.left })).take(99)
        if (all.isEmpty()) return a.no("There's nothing to press on this screen.")
        numbered = all.map(s::mark); buddy.badges(all.map { it.box })
        return a.done("${all.size} numbers", if (all.size == 1) "Say “tap 1”" else "Say “tap ${minOf(all.size, 7)}”, or whichever you want")
    }

    /** Every line that went by while looking for something, for when it wasn't there under that name. */
    var sought: List<String> = emptyList(); private set
    /** What a page said from top to bottom when it was last gone through. [whole] when both of its ends were reached. */
    private class Walk(val app: String, val lines: List<String>, val whole: Boolean, val at: Long)
    @Volatile private var walk: Walk? = null

    /** Scrolls down, then back up from where it started, until something with these words shows. */
    suspend fun seek(a: Act.Seek, most: Int = 14, /** Becomes true when something else matters more, such as new words from the owner. */ enough: () -> Boolean = { false }): Outcome {
        val all = LinkedHashSet<String>(); val above = ArrayList<String>(); sought = emptyList()
        val start = SystemClock.elapsedRealtime(); var ends = 0; var steps = 0; var app = ""
        // This page may have been gone through a moment ago. Then it is known whether the words are above, below or not there at all.
        val seen = glance()?.scene?.let { s -> app = s.app; val now = lines(s, 200); walk?.takeIf { t -> t.app == s.app && start - t.at < 120_000 && now.isNotEmpty() && now.count { it in t.lines } * 10 >= now.size * 6 }?.let { t -> t to t.lines.indexOfFirst { it == now.first { x -> x in t.lines } } } }
        val telling = Names.plain(a.label).split(' ').filter { it.length > 2 }.ifEmpty { listOf(Names.plain(a.label)) }
        val known = seen?.first?.lines?.indexOfFirst { x -> Names.plain(x).let { p -> telling.all { it in p } } } ?: -1
        if (seen != null && seen.first.whole && known < 0 && seen.first.lines.none { x -> Names.plain(x).let { p -> telling.any { it in p } } }) { sought = seen.first.lines; return a.no("“${a.label}” isn't on this page.") }
        fun keep() { val lines = above + all.filter { it !in above }; if (lines.size > 3) walk = Walk(app, lines, ends >= 2, SystemClock.elapsedRealtime()) }
        for (way in if (known >= 0 && known < seen!!.second) listOf(Way.UP, Way.DOWN) else listOf(Way.DOWN, Way.UP)) {
            for (i in 0..(if (way == Way.UP) most * 2 else most)) {
                if (enough()) { keep(); return a.no("Stopped looking.") }
                val l = glance() ?: return a.no("Tara lost sight of the screen.")
                blocked(l)?.let { return a.no(it) }
                lines(l.scene, 200).let { now -> if (way == Way.UP) above.addAll(0, now.filter { it !in all && it !in above }) else all += now }
                // The words in a search box are only what was looked for, not something that was found.
                val hit = when (val f = l.scene.find(a.label)) { is Found.One -> f.node; is Found.Several -> f.nodes.firstOrNull { !it.editable }; Found.None -> null }?.takeIf { !it.editable }
                    ?: l.scene.nodes.firstOrNull { n -> !n.editable && l.scene.visible(n) && n.text.isNotBlank() && Names.plain(n.text).let { t -> val w = Names.plain(a.label); w.isNotEmpty() && (t == w || t.startsWith("$w ")) } }?.let(l.scene::touchable)
                if (hit != null && hit.box.y in l.scene.height / 20..l.scene.height * 23 / 24) { android.util.Log.i("Tara", "Found it after $steps pushes, ${SystemClock.elapsedRealtime() - start} ms"); keep(); buddy.ring(hit.box); return a.done(l.scene.name(hit).take(80), "Found it in ${Tara.apps.label(l.scene.app)}") }
                val before = l.scene.print()
                scroll(Act.Scroll(way), way); steps++
                if (glance()?.scene?.print() == before) { ends++; break }
                // A page without an end is no place to look for something this long.
                if (SystemClock.elapsedRealtime() - start > 24_000) break
            }
            if (SystemClock.elapsedRealtime() - start > 24_000) break
        }
        keep(); sought = above + all.filter { it !in above }
        android.util.Log.i("Tara", "Not there after $steps pushes, ${SystemClock.elapsedRealtime() - start} ms")
        return a.no("“${a.label}” isn't on this page.")
    }

    private suspend fun point(a: Act.Point): Outcome {
        val said = a.label.replace(Regex("(?i)\\s+(button|icon|option|tab|link|field|switch|menu)$"), "")
        val l = patient() ?: return a.no("There's nothing on screen to point at.")
        blocked(l)?.let { return a.no(it) }
        val hit = when (val f = l.scene.find(a.label).let { if (it == Found.None) l.scene.find(said) else it }) { is Found.One -> f.node; is Found.Several -> f.nodes.first(); Found.None -> null }
        if (hit == null) return seek(Act.Seek(said)).let { it.copy(act = a, small = if (it.status == Status.DONE) "Here. Tara left it for you to press" else it.small) }
        buddy.ring(hit.box)
        return a.done(l.scene.name(hit).take(80).ifBlank { a.label }, "Here. Tara left it for you to press")
    }

    /** Where the person has just pressed, while she is showing them something. */
    @Volatile private var pressed: Rect? = null; /** She is showing somebody what to press, so their touch is what she waits for. */ @Volatile var leading = false; private set
    /**
     * Shows where the next press goes and waits for the person's own finger. If they press something else, that counts as
     * well, and she goes on from wherever that has led.
     */
    suspend fun lead(a: Act, from: Look, what: Node, short: String, enough: () -> Boolean): Outcome {
        // A page that is still sliding in would look as if something had been pressed.
        settle(180, 1600); fresh(); val l = glance() ?: from; val name = from.scene.name(what); val s0 = l.scene
        fun same(s: Scene): Node? = s.still(what) ?: s.nodes.filter { s.visible(it) && it.role == what.role && s.name(it) == name }.minByOrNull { kotlin.math.abs(it.box.y - what.box.y) }
        val n = same(s0) ?: what; val before = s0.print(); var box = n.box; val here = Tara.apps.label(s0.app)
        pressed = null; leading = true; buddy.lead(box); Log.i("Tara", "Shows “$short” at ${box.x}, ${box.y}")
        try {
            val end = SystemClock.uptimeMillis() + 120_000; var looked = SystemClock.uptimeMillis(); var shown = looked
            while (SystemClock.uptimeMillis() < end) {
                delay(80); if (enough()) return a.done("Showing you $short", here)
                pressed?.let { r -> buddy.lead(null); settle(220, 2600); return a.done(if (Rect.intersects(r, Rect(box.left, box.top, box.right, box.bottom))) "You tapped $short" else "You pressed something else", here) }
                val t = SystemClock.uptimeMillis(); if (changed <= looked && t - looked < (if (n.painted) 1300 else if (n.role == Role.SLIDER) 1000 else 4000)) continue; looked = t
                var s = glance()?.scene ?: continue
                if (s.app != s0.app) { settle(200, 2000); return a.done("You tapped $short", here) }
                if (s.print() == before) continue
                var m = same(s)
                // Gone? Only if it still is once everything has come to rest.
                if (m == null) { settle(260, 2000); s = glance()?.scene ?: continue; m = if (s.app == s0.app) same(s) else null }
                if (n.role == Role.SLIDER) { settle(500, 3000); return a.done("You tapped $short", here) }
                if (m == null || m.checked != n.checked || m.selected && !n.selected || m.text != n.text && n.role == Role.BUTTON) { settle(220, 2000); return a.done("You tapped $short", here) }
                // The page was pushed a little, or only the clock has ticked.
                if (m.box != box || t - shown > 15_000) { box = m.box; shown = t; buddy.lead(box) }
            }
            return a.no("Nobody pressed “$short”. Ask her again whenever you like.")
            // Also when the lesson was stopped in the middle: a ring that stays would point at nothing.
        } finally { leading = false; withContext(kotlinx.coroutines.NonCancellable) { buddy.lead(null) } }
    }

    /** Presses the first video of a list in a video app. Returns what it is called, or null when none showed up in time. */
    suspend fun first(app: String): String? = closely {
        val end = SystemClock.uptimeMillis() + 9000
        while (SystemClock.uptimeMillis() < end) {
            val l = if (front() == app) glance() else null; val s = l?.scene
            // Videos say how long they are and end in "play video". Adverts and channels don't.
            val v = s?.nodes?.filter { n -> s.visible(n) && n.box.y > s.height / 9 && Regex("(?i)(- play video$|\\b\\d+ (minutes?|hours?|seconds?)\\b)").containsMatchIn(n.hint) && !Regex("(?i)\\b(ad|sponsored|short)\\b").containsMatchIn(n.hint.take(40)) }?.minByOrNull { it.box.top }
            if (l != null && v != null) { val name = v.hint.substringBefore(" - ").replace(Regex(",? \\d+ (minutes?|hours?|seconds?).*$"), "").trim().take(80); press(l, v, false); settle(200, 2500); return@closely name }
            delay(250)
        }
        null
    }

    /** Sets a slider, the way Android offers it to people who can't drag. */
    suspend fun slide(a: Act, l: Look, n: Node, percent: Int, /** Counted from 1, for a slider that has places. */ place: Int? = null): Outcome {
        val real = l.real(n); buddy.fly(n.box.x, n.box.y)
        val r = real.rangeInfo ?: return a.no("That isn't a slider.")
        // Where the numbers were read from a picture, the finger goes right onto the one that is meant.
        if (place != null && n.marks.isNotEmpty()) { finger(n.marks[place - 1], n.box.y); settle(120, 900); return a.done("Set to place $place of ${n.places}", l.scene.name(n).take(40).ifBlank { null }) }
        real.performAction(AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, r.min + (r.max - r.min) * percent / 100f) })
        settle(120, 1200); real.refresh()
        val now = real.rangeInfo?.let { if (it.max > it.min) ((it.current - it.min) / (it.max - it.min) * 100).toInt() else null }
        // Many draw their numbers themselves and only listen to a finger. A place is in the middle of its share of the width.
        if (now != null && abs(now - percent) > (if (place != null) 40 / n.places else 12)) { val x = if (place != null) n.box.left + n.box.width * (2 * place - 1) / (2 * n.places) else n.box.left + n.box.width * percent / 100; finger(x, n.box.y); settle(120, 900) }
        return a.done(if (place != null) "Set to place $place of ${n.places}" else "Set to $percent%", l.scene.name(n).take(40).ifBlank { null })
    }

    private suspend fun drag(a: Act.Drag): Outcome {
        val l = patient() ?: return a.no("There's nothing on screen to drag.")
        blocked(l)?.let { return a.no(it) }
        fun at(w: String) = when (val f = l.scene.find(w)) { is Found.One -> f.node; is Found.Several -> f.nodes.first(); Found.None -> null }
        val from = at(a.from) ?: return a.no("“${a.from}” isn't on this screen."); val to = at(a.to) ?: return a.no("“${a.to}” isn't on this screen.")
        return drag(a, l, from, to)
    }

    suspend fun drag(a: Act, l: Look, from: Node, to: Node): Outcome {
        buddy.fly(from.box.x, from.box.y)
        val before = l.scene.print()
        carry(from.box.x, from.box.y, to.box.x, to.box.y, hold = 620, ms = 520)
        settle(140, 1600)
        return if (glance()?.scene?.print() != before) a.done("Dragged ${l.scene.name(from).take(40)}", "Onto ${l.scene.name(to).take(40)}") else Outcome(a, Status.SENT, "Dragged ${l.scene.name(from).take(40)}", "Nothing on the screen changed")
    }

    /** The text of a whole page, read by scrolling through it. Stops where the page does. */
    suspend fun pages(most: Int = 8): String {
        val all = LinkedHashSet<String>()
        for (i in 0 until most) {
            val l = glance() ?: break
            all += lines(l.scene, 200)
            val before = l.scene.print()
            scroll(Act.Scroll(Way.DOWN), Way.DOWN)
            if (glance()?.scene?.print() == before) break
        }
        return all.joinToString("\n")
    }

    /** Whatever was in front before the app that is in front now. */
    private suspend fun last(a: Act.Press): Outcome {
        val here = front()
        val to = trail.lastOrNull { it != here && !home(it) && Tara.apps.launcher(it) != null } ?: return a.no("Tara hasn't seen another app yet.")
        // Without clearing its task, so it opens on the page it was left on.
        val up = bring(to, Tara.apps.label(to), through = false)
        return if (up) a.done(Tara.apps.label(to), "Back where you were") else a.no("${Tara.apps.label(to)} didn't open.")
    }

    /** What the screen says, top to bottom, the way a person would read it. */
    fun lines(s: Scene, most: Int) = s.nodes.filter { s.visible(it) && !it.password && it.text.isNotBlank() && it.text.any(Char::isLetterOrDigit) }.sortedWith(compareBy({ it.box.top / 30 }, { it.box.left })).map { it.text.replace(Regex("\\s+"), " ").trim() }.distinct().take(most)

    class Page(val app: String, val lines: List<String>, /** Why Tara won't read it, when she won't. */ val no: String?)
    suspend fun page(): Page? = closely { glance()?.let { l -> Page(Tara.apps.label(l.scene.app), lines(l.scene, 400), blocked(l)) } }

    /** The text box someone is writing in, whatever app it belongs to. */
    class Pad(val app: String, val text: String, val no: String?, internal val look: Look, internal val node: Node)
    suspend fun pad(): Pad? = closely {
        val l = glance() ?: return@closely null
        val fields = l.scene.nodes.filter { it.editable && it.enabled && !it.password && l.scene.visible(it) }
        // A focused box wins. Otherwise the one that already has words in it.
        val f = fields.firstOrNull { it.focused } ?: fields.maxByOrNull { real(l, it).length } ?: return@closely null
        Pad(l.scene.app, real(l, f), blocked(l), l, f)
    }
    /** An empty box reports its hint as if it were text. */
    private fun real(l: Look, n: Node): String = l.real(n).let { r -> if (Build.VERSION.SDK_INT >= 26 && r.isShowingHintText) "" else r.text?.toString().orEmpty() }

    suspend fun write(a: Act, p: Pad, text: String): Outcome = closely { put(a, p.look, p.node, text, false) }

    /** Puts old words back, but only if nobody has changed the box since. */
    suspend fun unwrite(u: dev.tara.app.data.Undo.Text): Boolean { val p = pad() ?: return false; return p.app == u.app && p.text.trim() == u.now.trim() && write(Act.Type(u.was), p, u.was).status == Status.DONE }

    suspend fun see(): Look? { val k = kept; if (k != null && near.get() > 0 && changed < k.second && SystemClock.uptimeMillis() - k.second < 260 && front() == k.first.scene.app) return k.first; return glance() }

    private suspend fun read(a: Act): Outcome {
        val l = patient() ?: return a.no("There's nothing on screen to read.")
        blocked(l)?.let { return a.no(it) }
        val s = l.scene
        val lines = lines(s, 60)
        return if (lines.isEmpty()) a.no("This screen has no readable text.") else a.done(Tara.apps.label(s.app), "${lines.size} pieces of text").copy(rows = lines.map { Row(it) })
    }

    /** The words in a picture, as text. A photo of a page, a poster or a business card, and even a screen that can't be marked. */
    /** Everything on the page that is open, with its place, also what is further down. Pictures and PDFs she reads with her own eyes. */
    suspend fun sheet(most: Int = 5): List<dev.tara.engine.Painted> = closely {
        val out = ArrayList<dev.tara.engine.Painted>(); var was = emptyList<dev.tara.engine.Painted>(); var down = 0; var end = 0
        for (k in 0..most) {
            val l = patient() ?: break; val s = l.scene; if (blocked(l) != null) break
            val said = s.nodes.filter { s.visible(it) && !it.password && !it.editable && !it.painted && it.text.isNotBlank() }
            val now = if ((s.canvas != null || said.sumOf { it.text.length } < 80) && eyes.able && glasses.able) eyes.still(1200)?.let { p -> glasses.read(p).filter { it.sure > .6f && it.box.y > s.height * 35 / 1000 } }.orEmpty()
                else said.flatMap { n -> val t = n.text.lines().filter { it.isNotBlank() }; val high = n.box.height / maxOf(1, t.size); t.mapIndexed { i, x -> dev.tara.engine.Painted(x.trim(), dev.tara.engine.Box(n.box.left, n.box.top + i * high, n.box.right, n.box.top + (i + 1) * high), 1f) } }
            val by = if (k == 0) 0 else dev.tara.engine.Leaflet.moved(was, now, s.height); if (k > 0 && by == 0) break; down += by
            val new = now.map { dev.tara.engine.Painted(it.text, dev.tara.engine.Box(it.box.left, it.box.top + down, it.box.right, it.box.bottom + down), it.sure) }.filter { k == 0 || it.box.y > end }
            if (k > 0 && new.isEmpty()) break; out += new; end = maxOf(end, now.maxOfOrNull { it.box.bottom + down } ?: end); was = now
            if (scroll(Act.Scroll(Way.DOWN), Way.DOWN).status != Status.DONE) break
        }
        Log.i("Tara", "Read ${out.size} lines from the page"); out
    }

    private suspend fun letters(a: Act): Outcome {
        val l = patient(); l?.let { blocked(it) }?.let { return a.no(it) }
        if (!eyes.able || !glasses.able) return a.no("Reading pictures needs Android 11 or newer.")
        val p = eyes.photo() ?: return a.no(if (eyes.sealed) "This app doesn't allow pictures of its page." else "She couldn't get a picture of the screen.")
        val s = l?.scene; val h = p.height.toFloat()
        // The app's own buttons are no part of the picture. Without a picture of its own, the whole page counts.
        val frame = s?.nodes?.filter { s.visible(it) && it.box.width > s.width / 2 && it.box.height > s.height / 5 && (it.role == Role.IMAGE || Regex("(?i)photo|image|picture").containsMatchIn(it.hint + " " + it.id.replace('_', ' '))) }?.maxByOrNull { it.box.area }?.box
        val all = glasses.read(p).filter { it.sure > .6f && it.box.y > h * .035f && (frame == null || it.box.y in frame.top..frame.bottom) }.filter { x -> s == null || s.nodes.none { n -> s.visible(n) && n.clickable && n.box.height < s.height / 9 && n.box.holds(x.box) && s.name(n).let { t -> t.isNotBlank() && (frame != null || Names.plain(x.text) in Names.plain(t)) } } }
        if (all.isEmpty()) return a.no("There are no words in this picture.")
        val text = dev.tara.engine.Painting.page(all); if (dev.tara.engine.Guard.words(sequenceOf(text)) != null) return a.no("This looks private, so she leaves it alone.")
        Tara.phone.copy(text); return a.done("Copied", "${text.lines().size} lines from the picture. Paste them wherever you like.").copy(rows = text.lines().map { Row(it) })
    }

    private fun typing() = runCatching { windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }.getOrDefault(false)

    /** Brings up the buttons that lie on a video. They hide themselves, and a touch on the video shows them again. */
    suspend fun dials(): Look? {
        val l = glance() ?: return null; val p = l.scene.player ?: return l; if (l.scene.dials) return l
        for (k in 0..1) { finger(p.box.x, p.box.top + p.box.height * 4 / 10, 45); val end = SystemClock.uptimeMillis() + 1300; while (SystemClock.uptimeMillis() < end) { delay(80); fresh(); look()?.takeIf { it.scene.dials }?.let { return it } } }
        return glance()
    }

    private val enters = Regex("(?i)^(?:(?:enter|go|open|switch to|view in|view|toggle|expand to|watch in) )?full[ -]?screen(?: mode| button| view| video)?$|^maximi[sz]e(?: video| player)?$|^expand(?: video| player)$")
    private val leaves = Regex("(?i)^(?:exit|leave|close|end|quit) full[ -]?screen.*|^minimi[sz]e(?: video| full ?screen)$")
    /** Full screen and back, the way a person does it: the button is only there for a moment after the video was touched. */
    private suspend fun wide(a: Act, on: Boolean): Outcome {
        fun big(): Boolean { val r = Rect().also { getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.bounds.let(it::set) }; return r.width() > r.height() || look()?.let { l -> l.scene.nodes.any { l.scene.visible(it) && leaves.matches(l.scene.name(it).trim()) } } == true }
        suspend fun becomes(want: Boolean, most: Long): Boolean { val end = SystemClock.uptimeMillis() + most; while (SystemClock.uptimeMillis() < end) { delay(90); fresh(); if (big() == want) return true }; return false }
        val first = patient() ?: return a.no("There's no video here.")
        if (big() == on) return a.done(if (on) "Already in full screen" else "It isn't in full screen", null)
        if (!on) { performGlobalAction(GLOBAL_ACTION_BACK); return if (becomes(false, 1800)) a.done("Left full screen", null) else a.no("It stayed in full screen.") }
        fun button(l: Look?) = l?.scene?.nodes?.firstOrNull { l.scene.visible(it) && it.enabled && enters.matches(l.scene.name(it).trim()) }
        var l: Look? = first; var b = button(l)
        if (b == null) { l = dials(); b = button(l) }
        if (b != null) { press(l!!, b, false); if (becomes(true, 2200)) return a.done("Full screen", null) }
        // Many players also grow when they are pushed upwards.
        (glance()?.scene?.player ?: first.scene.player)?.box?.let { p -> finger(p.x, p.bottom - p.height / 6, 170, p.x, (p.top - p.height / 3).coerceAtLeast(10)); if (becomes(true, 1800)) return a.done("Full screen", null) }
        return a.no("There's no button for full screen here.")
    }

    private val clears = Regex("(?i)^(?:close all|clear all|dismiss all|clear|kill all)(?: apps| button)?$")
    /** Closes everything in the list of recent apps, with the button every maker puts somewhere on it. */
    private suspend fun clearAll(a: Act): Outcome {
        if (!performGlobalAction(GLOBAL_ACTION_RECENTS)) return a.no("Android didn't allow that here."); delay(350)
        fun button(l: Look?) = l?.scene?.nodes?.firstOrNull { l.scene.visible(it) && it.enabled && clears.matches(l.scene.name(it).trim()) }
        for (k in 0..4) {
            val end = SystemClock.uptimeMillis() + (if (k == 0) 1500 else 500)
            while (SystemClock.uptimeMillis() < end) { fresh(); val l = look(); val b = button(l); if (b != null) { press(l!!, b, false); settle(200, 1500); return a.done("Closed all apps", null) }
                if (l != null && l.scene.nodes.any { l.scene.visible(it) && Regex("(?i)^no recent (?:items|apps)").containsMatchIn(it.text) }) { performGlobalAction(GLOBAL_ACTION_HOME); return a.done("Nothing was open", null) }; delay(90) }
            // On some phones the button waits behind the oldest app.
            val s = screen(); finger(s.width() / 5, s.height() / 2, 120, s.width() * 9 / 10, s.height() / 2)
        }
        performGlobalAction(GLOBAL_ACTION_HOME); return a.no("There's no button here that closes all apps.")
    }

    /** Picks up a call or ends it, with the buttons that are on the screen, wherever the phone shows them, or the way a headset does it. */
    private suspend fun ringing(a: Act.Press, up: Boolean): Outcome {
        val mode = getSystemService(android.media.AudioManager::class.java).mode; val rings = mode == android.media.AudioManager.MODE_RINGTONE
        val talks = mode == android.media.AudioManager.MODE_IN_CALL || mode == android.media.AudioManager.MODE_IN_COMMUNICATION
        if (up && !rings) return a.no("There’s no call coming in."); if (!up && !rings && !talks) return a.no("There’s no call right now.")
        val name = Regex(if (up) "(?i)^(?:answer|accept|pick up|receive)(?: (?:call|video call|voice call|audio call|as voice call|button|the call))?$|^(?:उत्तर दें|స్వీకరించు)$" else "(?i)^(?:decline|reject|end|end call|hang up|leave|leave call|cut|cut call|dismiss|disconnect)(?: (?:call|button|the call))?$|^(?:अस्वीकारें|కాల్‌ను ముగించు)$")
        for (w in runCatching { windows }.getOrNull().orEmpty()) { val root = w.root ?: continue; val q = ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>(); q += root; var n = 0
            while (q.isNotEmpty() && n++ < 900) { val x = q.removeFirst(); val said = (x.text ?: x.contentDescription)?.toString()?.trim().orEmpty()
                if (said.length in 2..40 && name.matches(said) && x.isVisibleToUser) { var t: android.view.accessibility.AccessibilityNodeInfo? = x; while (t != null && !t.isClickable) t = t.parent; if (t?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true) return a.done(if (up) "Picked up" else if (rings) "Declined" else "Call ended", null) }
                for (i in 0 until x.childCount) x.getChild(i)?.let { q += it } } }
        // One press on a headset answers a call that rings and ends one that is going on. It can't turn one down.
        if (Build.VERSION.SDK_INT >= 31 && (up || !rings) && performGlobalAction(GLOBAL_ACTION_KEYCODE_HEADSETHOOK)) return a.done(if (up) "Picked up" else "Call ended", null)
        return a.no(if (up) "The phone doesn’t let her pick up here." else "There’s no button on the screen that ends the call.")
    }

    private suspend fun press(a: Act.Press): Outcome {
        if (a.key == Key.LAST_APP) return last(a)
        if (a.key == Key.WIDE || a.key == Key.NARROW) return wide(a, a.key == Key.WIDE)
        if (a.key == Key.CLEAR) return clearAll(a)
        if (a.key == Key.ANSWER || a.key == Key.HANGUP) return ringing(a, a.key == Key.ANSWER)
        if (a.key == Key.KEYBOARD) {
            if (!typing()) return a.done("No keyboard is open", null)
            performGlobalAction(GLOBAL_ACTION_BACK); settle(80, 900)
            return if (typing()) a.no("The keyboard wouldn't close.") else a.done("Keyboard hidden", "What you typed is still there")
        }
        val code = when (a.key) {
            Key.ALL_APPS -> if (Build.VERSION.SDK_INT >= 31) GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS else GLOBAL_ACTION_HOME; Key.LAST_APP, Key.KEYBOARD, Key.WIDE, Key.NARROW, Key.CLEAR, Key.ANSWER, Key.HANGUP -> 0
            Key.HOME -> GLOBAL_ACTION_HOME; Key.BACK -> GLOBAL_ACTION_BACK; Key.RECENTS -> GLOBAL_ACTION_RECENTS; Key.NOTIFICATIONS -> GLOBAL_ACTION_NOTIFICATIONS; Key.QUICK_SETTINGS -> GLOBAL_ACTION_QUICK_SETTINGS
            Key.POWER -> GLOBAL_ACTION_POWER_DIALOG; Key.LOCK -> GLOBAL_ACTION_LOCK_SCREEN; Key.SCREENSHOT -> GLOBAL_ACTION_TAKE_SCREENSHOT; Key.SPLIT -> GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN
        }
        if (a.key == Key.SCREENSHOT) { buddy.hide(700); delay(60) }
        if (!performGlobalAction(code)) return a.no("Android didn't allow that here.")
        settle(80, 700)
        return a.done(when (a.key) { Key.HOME -> "Home screen"; Key.BACK -> "Went back"; Key.LOCK -> "Locked"; Key.SCREENSHOT -> "Screenshot taken"; else -> a.key.label }, null)
    }

    // ---- Things she was shown ----

    /** Repeats one recorded step. Returns the step as it looks today when the app has changed since. */
    suspend fun touch(a: Act.Touch): Pair<Outcome, SkillStep?> = closely {
        val s = a.step
        when (s.does) {
            Does.OPEN -> {
                if (front() == s.app) return@closely a.done("Open ${s.label}", null) to null
                val i = Tara.apps.launcher(s.app) ?: return@closely a.no("${s.label} isn't on this phone any more.") to null
                // Start from its first screen, the way the demonstration did.
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK); startActivity(i)
                // A phone that is busy with something else can swallow the first try.
                val up = comes(s.app, 6_000) || run { startActivity(i); comes(s.app, 8_000) }
                calm(60, 2500)
                (if (up) a.done("Open ${s.label}", null) else a.no("${s.label} didn't open.")) to null
            }
            Does.BACK -> { performGlobalAction(GLOBAL_ACTION_BACK); settle(); a.done("Go back", null) to null }
            Does.SCROLL -> scroll(a, s.way ?: Way.DOWN) to null
            Does.TAP, Does.HOLD -> {
                val m = s.target ?: return@closely a.no("Tara wasn't shown where “${s.label}” is.") to null
                val (l, n) = await(m) ?: return@closely a.no("“${s.label}” isn't there any more. Show Tara this step again.") to null
                blocked(l)?.let { return@closely a.no(it) to null }
                val now = l.scene.mark(n)
                tap(a, l, n, s.does == Does.HOLD).let { if (it.status == Status.SENT) it.copy(status = Status.DONE, small = null) else it } to s.copy(target = now).takeIf { now.id != m.id || now.text != m.text }
            }
            Does.TYPE -> { s.target?.let { await(it) }; type(a, s.text.orEmpty(), null, s.submit, s.target) to null }
        }
    }

    /** Looks for a remembered control while the app loads, then a little further down the page. */
    private suspend fun await(m: Mark): Pair<Look, Node>? {
        val end = SystemClock.uptimeMillis() + 5000
        var scrolls = 0
        while (true) {
            val l = glance()
            val f = l?.scene?.locate(m)
            if (f is Found.One) return l to f.node
            if (SystemClock.uptimeMillis() > end || (l != null && SystemClock.uptimeMillis() - changed > 1200)) {
                if (scrolls++ >= 6 || l == null) return null
                val before = l.scene.print()
                scroll(Act.Scroll(Way.DOWN), Way.DOWN)
                if (glance()?.scene?.print() == before) return null
            } else delay(70)
        }
    }

    // ---- Switches Android keeps from apps ----

    private val tiles = mapOf(
        Radio.WIFI to listOf("wi-fi", "wifi", "internet", "wlan"), Radio.BLUETOOTH to listOf("bluetooth"), Radio.MOBILE_DATA to listOf("mobile data", "internet", "cellular data"), Radio.AIRPLANE to listOf("airplane mode", "aeroplane mode", "flight mode"),
        Radio.HOTSPOT to listOf("hotspot", "personal hotspot", "mobile hotspot"), Radio.LOCATION to listOf("location"), Radio.BATTERY_SAVER to listOf("battery saver", "power saving", "power saving mode", "low power mode"), Radio.DARK_MODE to listOf("dark theme", "dark mode"),
        Radio.NFC to listOf("nfc"), Radio.NIGHT_LIGHT to listOf("night light", "eye comfort shield", "reading mode", "eye comfort"), Radio.DATA_SAVER to listOf("data saver"), Radio.AUTO_ROTATE to listOf("auto-rotate", "auto rotate")
    )

    private val pages = mapOf(
        Radio.WIFI to listOf(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIFI_SETTINGS), Radio.BLUETOOTH to listOf(Settings.ACTION_BLUETOOTH_SETTINGS), Radio.MOBILE_DATA to listOf(Settings.ACTION_DATA_ROAMING_SETTINGS),
        Radio.AIRPLANE to listOf(Settings.ACTION_AIRPLANE_MODE_SETTINGS), Radio.HOTSPOT to listOf("android.settings.WIFI_TETHER_SETTINGS", "android.settings.TETHER_SETTINGS"), Radio.LOCATION to listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS), Radio.BATTERY_SAVER to listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS),
        Radio.DARK_MODE to listOf("android.settings.DARK_THEME_SETTINGS", Settings.ACTION_DISPLAY_SETTINGS), Radio.NFC to listOf(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_NFC else Settings.ACTION_NFC_SETTINGS, Settings.ACTION_NFC_SETTINGS), Radio.NIGHT_LIGHT to listOf("android.settings.NIGHT_DISPLAY_SETTINGS"),
        Radio.DATA_SAVER to listOf("android.settings.DATA_SAVER_SETTINGS"), Radio.AUTO_ROTATE to listOf("android.settings.AUTO_ROTATE_SETTINGS")
    )

    /** Flips a switch the way a person would, then asks the phone itself whether it worked. */
    suspend fun flip(a: Act.Toggle): Outcome = closely {
        val was = Tara.phone.radio(a.what)
        val to = a.to.from(was ?: (a.to != dev.tara.engine.Switch.ON))
        val name = a.what.label
        val big = "$name ${if (to) "on" else "off"}"
        if (was == to) return@closely a.done(big, "It already was")
        suspend fun ok(most: Long = 2600) = withTimeoutOrNull(most) { while (Tara.phone.radio(a.what) != to) delay(40); true } != null
        fun undo() = if (was != null) a.back(was) else null

        if (tile(a.what, to) && ok()) { performGlobalAction(if (Build.VERSION.SDK_INT >= 31) GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE else GLOBAL_ACTION_BACK); return@closely a.done(big, "Checked with Android", undo()) }
        performGlobalAction(if (Build.VERSION.SDK_INT >= 31) GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE else GLOBAL_ACTION_BACK)
        settle(80, 700)
        for (p in pages[a.what].orEmpty()) {
            val i = Intent(p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            if (i.resolveActivity(packageManager) == null) continue
            startActivity(i)
            withTimeoutOrNull(2500) { while (front()?.contains("settings") != true) delay(30) }
            settle(130, 1800)
            if (row(a.what, to) && ok()) { performGlobalAction(GLOBAL_ACTION_BACK); return@closely a.done(big, "Checked with Android", undo()) }
        }
        if (Tara.phone.radio(a.what) == null) Outcome(a, Status.SENT, big, "Android doesn't report this one, so have a look") else if (a.what == Radio.BATTERY_SAVER && to && (registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0) a.no("Android doesn’t allow battery saver while the phone is charging.") else a.no("This phone hides that switch somewhere Tara doesn't know. Its settings are open.")
    }

    private suspend fun tile(r: Radio, to: Boolean): Boolean {
        if (!performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)) return false
        withTimeoutOrNull(1500) { while (front() != "com.android.systemui") delay(24) } ?: return false
        settle(90, 900)
        for (page in 0 until 5) {
            val l = glance() ?: return false
            val names = tiles.getValue(r)
            val hit = l.scene.nodes.filter { n -> l.scene.visible(n) && (n.clickable || n.checkable) && n.box.height > 60 }.mapNotNull { n ->
                val said = l.scene.name(n).lowercase()
                val rank = names.indexOfFirst { said == it || said.startsWith("$it,") || said.startsWith("$it.") || said.startsWith("$it ") || said.startsWith("$it\n") }
                if (rank < 0) null else Triple(n, rank, said)
            }.minByOrNull { it.second }
            if (hit != null) {
                val internet = hit.third.startsWith("internet")
                press(l, hit.first, false)
                if (internet || r == Radio.BLUETOOTH || r == Radio.HOTSPOT) {
                    // Newer Androids open a small panel with the real switch in it.
                    settle(140, 1500)
                    if (Tara.phone.radio(r) != to) return row(r, to)
                }
                return true
            }
            val pager = l.scene.nodes.filter { it.scrollable && l.scene.visible(it) }.maxByOrNull { it.box.width } ?: return false
            if (!l.real(pager).performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return false
            settle(110, 900)
        }
        return false
    }

    /** Finds the switch that belongs to [r] on a settings page or panel, and sets it. */
    private suspend fun row(r: Radio, to: Boolean): Boolean {
        val l = glance() ?: return false
        val s = l.scene
        val names = tiles.getValue(r).filter { it != "internet" } + when (r) { Radio.WIFI -> listOf("use wi-fi"); Radio.BLUETOOTH -> listOf("use bluetooth"); Radio.LOCATION -> listOf("use location"); Radio.HOTSPOT -> listOf("use wi-fi hotspot", "wi-fi hotspot"); Radio.BATTERY_SAVER -> listOf("use battery saver"); Radio.DARK_MODE -> listOf("use dark theme"); Radio.NIGHT_LIGHT -> listOf("use night light"); Radio.DATA_SAVER -> listOf("use data saver"); Radio.NFC -> listOf("use nfc"); else -> emptyList() }
        val switches = s.nodes.filter { s.visible(it) && it.checkable }
        val near = switches.mapNotNull { w ->
            val own = s.name(w).lowercase()
            val beside = s.nodes.filter { it.text.isNotBlank() && s.visible(it) && abs(it.box.y - w.box.y) < maxOf(70, w.box.height) }.map { it.text.trim().lowercase() } + own
            val rank = beside.minOfOrNull { b -> names.indexOfFirst { b == it || b.startsWith("$it,") }.let { if (it < 0) 99 else it } } ?: 99
            if (rank == 99) null else w to rank
        }.minByOrNull { it.second }?.first ?: switches.singleOrNull() ?: return false
        if (near.checked != to) press(l, near, false)
        settle(120, 1200)
        return true
    }

    companion object {
        /** Buttons that would take back what they did if they were pressed a second time. */
        private val TWICE = Regex("(?i)\\b(?:like|unlike|love|follow|unfollow|subscribe|save|bookmark|mute|unmute|play|pause|shuffle|repeat|favou?rite|add|remove|plus|minus|increase|decrease|vote|join|toggle|switch|heart|wishlist)\\b|^[+\\-−–]$")
        /** How a list says that there is more below, and more above. */
        private val DOWNWARD = setOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id); private val UPWARD = setOf(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id)
        @Volatile var live: Hands? = null; private set
        /** Her access is switched on, and still Android gives her no view. */
        @Volatile var lost = false; private set
        private val state = MutableStateFlow(false)
        val on: StateFlow<Boolean> get() = state
        /** The service, or a short wait for it when it is allowed but Android hasn't started it yet, such as right after an update. */
        suspend fun ready(): Hands? = live ?: if (!allowed(Tara.app)) null else withTimeoutOrNull(if (SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime() < 25_000) 16_000 else 5000) { while (live == null) delay(50); live }
        fun allowed(c: Context) = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.split(':')?.any { ComponentName.unflattenFromString(it) == ComponentName(c, Hands::class.java) } == true
    }
}
