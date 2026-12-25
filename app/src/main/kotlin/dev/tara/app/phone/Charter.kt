package dev.tara.app.phone

import android.content.Context
import android.os.SystemClock
import android.util.Log
import dev.tara.app.Tara
import dev.tara.app.data.Store
import dev.tara.engine.Atlas
import dev.tara.engine.Scene

/**
 * Draws the maps of apps while their owner uses them, so that she knows the ways before anybody asks. Only words that the makers of an app
 * have written on it get onto a map. What people write, buy or are called isn't among those, so none of it can end up there.
 */
class Charter(private val context: Context, private val store: Store) {
    private val words = java.util.concurrent.ConcurrentHashMap<String, Set<Int>>()
    private val fresh = HashMap<String, Atlas>(); private var was: Scene? = null; private var saved = 0L
    @Volatile private var press: Triple<String, String, Long>? = null

    /** Somebody pressed a button of [app]. */
    fun pressed(app: String, label: String) { if (store.prefs.value.maps) press = Triple(app, Atlas.stem(label.replace('\n', ',')), SystemClock.uptimeMillis()) }

    /** A page that has come to rest. Not called for private pages, and what she does herself she draws herself. */
    @Synchronized
    fun saw(s: Scene) {
        val before = was; val p = press; was = s; press = null
        if (!store.prefs.value.maps || Tara.runner.live.value?.busy == true || Tara.runner.agent.secret.value || s.offLimits() != null) { was = null; return }
        if (words.size > 14 && !words.containsKey(s.app)) words.clear()
        val own = words.getOrPut(s.app) { written(s.app) }
        // Some apps keep their words where nobody can look them up. Those she only gets to know by working in them.
        if (own.size < 60) return
        val other = { x: String -> x.hashCode() !in own }; val m = fresh[s.app] ?: store.map(s.app); val now = System.currentTimeMillis()
        val n = if (before != null && p != null && before.app == s.app && p.first == s.app && SystemClock.uptimeMillis() - p.third < 4500 && !s.same(before)) before.nodes.firstOrNull { before.visible(it) && Atlas.stem(before.name(it)) == p.second && p.second.isNotEmpty() } else null
        fresh[s.app] = if (n != null) m.walk(before!!, n, s, now, other, true) else m.meet(s, now, other, true)?.first ?: m
        if (before?.app != s.app || SystemClock.uptimeMillis() - saved > 25_000) { saved = SystemClock.uptimeMillis(); store.draw(fresh.values.toList()); if (fresh.size > 6) fresh.clear() }
    }

    /** Every text that belongs to [app] itself, as numbers. It is read from the app as it is installed. */
    private fun written(app: String): Set<Int> {
        val at = SystemClock.uptimeMillis(); val out = HashSet<Int>()
        runCatching {
            val r = context.packageManager.getResourcesForApplication(app)
            for (type in 1..0x28) {
                val base = 0x7f000000 or (type shl 16); if (runCatching { r.getResourceTypeName(base) }.getOrNull() != "string") continue
                var i = 0; var gone = 0
                while (gone < 40 && i < 0xffff) { val t = runCatching { r.getText(base or i).toString() }.getOrNull(); if (t == null) gone++ else { gone = 0; if (t.length in 2..60) Atlas.stem(t).takeIf { it.isNotEmpty() }?.let { out += it.hashCode() } }; i++ }
            }
        }
        Log.i("Tara", "${out.size} words belong to $app itself, read in ${SystemClock.uptimeMillis() - at} ms"); return out
    }
}
