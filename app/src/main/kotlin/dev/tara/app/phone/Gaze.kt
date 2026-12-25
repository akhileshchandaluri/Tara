package dev.tara.app.phone

import android.os.SystemClock
import android.util.Log
import dev.tara.app.Tara
import dev.tara.engine.Act
import dev.tara.engine.Found
import dev.tara.engine.Names
import dev.tara.engine.Scene
import dev.tara.engine.Trigger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Something Tara was asked to look out for: words that should come up, or words that should go away. */
class Lookout(val what: String, val come: List<String>, val go: List<String>, val app: String?, val acts: List<Act>, /** Words that were there when it started, so only something new counts. */ val had: Set<String>, /** How often it looked as if it had happened, and hadn't. */ val tries: Int = 0)

/**
 * Keeps an eye on the screen while Tara is awake, so she already knows what someone means by "this", can say what was
 * there a minute ago, and notices what she was asked to look out for. All of it stays in memory on the phone: nothing is
 * written down or sent, private screens are skipped, and pausing her forgets everything. The one exception is the map of an app, see [Charter].
 */
class Gaze(private val h: Hands) {
    /** One screen that was seen, in the words that were on it. */
    class Glimpse(val at: Long, val app: String, val id: String, val lines: List<String>, val print: Int)

    private val sight = MutableStateFlow<Scene?>(null)
    /** The screen as it is now. Null while she isn't watching, or when it is none of her business. */
    val now: StateFlow<Scene?> get() = sight
    /** The last screen that was seen, for when Tara's own panel lies over it. */
    var last: Pair<Scene, Long>? = null; private set
    private val seen = ArrayDeque<Glimpse>()
    val past: List<Glimpse> get() = synchronized(seen) { seen.toList() }
    private val posts = ArrayList<Lookout>()
    private var job: Job? = null
    private var stirred = 0L
    private var looked = 0L; private var pictured = 0L
    private val tried = HashMap<String, Long>()

    private fun rules() = Tara.store.routines.value.routines.filter { it.on && it.trigger is Trigger.Seen }
    val wanted get() = Tara.store.prefs.value.awake || posts.isNotEmpty() || rules().isNotEmpty()

    /** Something on the screen changed. Looks once it has settled, or every so often while it keeps changing. */
    fun stir() {
        if (!wanted) return
        val t = SystemClock.uptimeMillis(); stirred = t
        if (job?.isActive == true) return
        job = Tara.scope.launch {
            // Something can change while she is still reading. Then she looks again, or the last change of all would be missed.
            do {
                while (SystemClock.uptimeMillis() - stirred < QUIET && SystemClock.uptimeMillis() - maxOf(looked, t) < BUSY) delay(40)
                look()
            } while (stirred > looked)
        }
    }

    private suspend fun look() {
        looked = SystemClock.uptimeMillis()
        if (Door.showing.value || h.locked) { sight.value = null; return }
        // A page that is only a picture is read now and then, so she knows the names on it when somebody says one.
        val anew = android.os.Build.VERSION.SDK_INT >= 34 && SystemClock.uptimeMillis() - pictured > 5000
        val s = withContext(Dispatchers.Default) { h.look()?.let { l -> if (l.scene.blank && Tara.store.prefs.value.awake) h.wear(l, anew).also { if (anew) pictured = SystemClock.uptimeMillis() } else l }?.scene?.let { s -> if (s.offLimits() != null) null else s } }
        if (s?.app == h.packageName) return
        sight.value = s ?: return; last = s to SystemClock.uptimeMillis()
        withContext(Dispatchers.Default) { remember(s); if (Tara.store.prefs.value.awake && !h.home(s.app)) runCatching { Tara.charter.saw(s) }.onFailure { Log.w("Tara", "The map: $it") } }
        notice(s); withContext(Dispatchers.Default) { runCatching { suspicious(s) }.getOrNull() }?.let { Tara.runner.warn(it) }
    }

    private val judged = LinkedHashSet<Int>()
    /**
     * Somebody has opened a conversation, and a message in it looks like one of the usual tricks. It is pointed out once. Android 15 and newer hide
     * such messages from her while they are only notifications. Once one is open, she can read it as well as the person can.
     */
    private fun suspicious(s: Scene): dev.tara.engine.Bait.Verdict? {
        val p = Tara.store.prefs.value; if (!p.wary || !p.awake || Tara.runner.live.value?.busy == true) return null
        // A place to write an answer in the lower half makes it a conversation, in whatever app. A page that only tells about scams has none.
        val box = s.nodes.firstOrNull { s.visible(it) && it.editable && !it.password && it.box.top > s.height * 45 / 100 } ?: return null
        val top = s.nodes.filter { s.visible(it) && it.text.isNotBlank() && it.box.bottom < s.height * 14 / 100 }.map { Names.plain(it.text) }; val known = Tara.people.list.value.any { Names.plain(it.name) in top }
        for (n in s.nodes.asReversed()) {
            if (n.text.length < 24 || !s.visible(n) || n.box.top > box.box.top || !judged.add(n.text.hashCode())) continue
            while (judged.size > 600) judged.remove(judged.first())
            dev.tara.engine.Bait.look(n.text, known)?.let { v -> Log.i("Tara", "An open message looks like a trick: ${v.kind}"); return v }
        }
        return null
    }

    private fun remember(s: Scene) {
        if (!Tara.store.prefs.value.awake || h.home(s.app)) return
        val p = s.print()
        val lines = s.nodes.filter { s.visible(it) && !it.password && it.text.isNotBlank() && it.text.any(Char::isLetterOrDigit) }.sortedWith(compareBy({ it.box.top / 30 }, { it.box.left })).map { it.text.replace(Regex("\\s+"), " ").trim().take(300) }.distinct().take(60)
        if (lines.isEmpty()) return
        synchronized(seen) {
            // Scrolling or typing changes a few words of the same screen. Only the fullest version is worth keeping.
            val last = seen.lastOrNull()
            if (last?.print == p) return
            if (last != null && last.id == s.app && last.lines.count { it in lines } > maxOf(last.lines.size, lines.size) * 4 / 5) seen.removeLast()
            seen += Glimpse(System.currentTimeMillis(), Tara.apps.label(s.app), s.app, lines, p)
            while (seen.size > KEEP || seen.isNotEmpty() && System.currentTimeMillis() - seen.first().at > 15 * 60_000) seen.removeFirst()
        }
    }

    // ---- Looking out ----

    fun post(l: Lookout) { posts += l; h.listen(false); stir() }
    val lookouts: List<Lookout> get() = posts.toList()
    fun drop(l: Lookout) { posts -= l; h.listen(false) }

    private fun words(s: Scene): List<String> = s.nodes.filter { s.visible(it) && !it.password }.flatMap { listOf(it.text, it.hint) }.filter { it.isNotBlank() }
    private fun has(words: List<String>, cue: String): Boolean { val c = Names.plain(cue); return c.isNotEmpty() && words.any { w -> Names.plain(w).let { it == c || it.length < 400 && " $it ".contains(" $c ") } } }

    private val asking = HashSet<Lookout>()
    private fun found(l: Lookout) { posts -= l; h.listen(false); Log.i("Tara", "Seen: ${l.what}"); Tara.runner.spotted(l) }

    private fun notice(s: Scene) {
        if (posts.isEmpty() && rules().isEmpty()) return
        val w = words(s)
        for (l in posts.toList()) {
            if (l.app != null && l.app != s.app) continue
            if (l.come.any { has(w, it) && it !in l.had }) { found(l); continue }
            // Words that went away can mean many things: the next stage has begun, or someone turned the page. FreeAI looks once whether that was it.
            if (l.go.isEmpty() || l.go.any { has(w, it) } || l in asking) continue
            asking += l
            Tara.scope.launch { val next = try { Tara.runner.agent.happened(l, s) } finally { asking -= l }; if (l !in posts) return@launch; if (next == null) found(l) else { posts -= l; posts += next; stir() } }
        }
        val t = SystemClock.elapsedRealtime()
        for (r in rules()) {
            val c = r.trigger as Trigger.Seen
            if (c.id != null && c.id != s.app || !has(w, c.text) && s.find(c.text) == Found.None) continue
            // Often enough to press the same button on the next video, rarely enough not to hammer it.
            if (t - (tried[r.id] ?: -9_000) < 2_500) continue
            tried[r.id] = t; Tara.scope.launch { Tara.runner.triggered(r.id) }
        }
    }

    fun forget() { synchronized(seen) { seen.clear() }; sight.value = null; last = null }

    private companion object {
        /** How long the screen has to be still before it is worth reading, and how often it is read while it never is. */
        const val QUIET = 170L; const val BUSY = 900L
        const val KEEP = 40
    }
}
