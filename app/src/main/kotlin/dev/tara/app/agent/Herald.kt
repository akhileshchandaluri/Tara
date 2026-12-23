package dev.tara.app.agent

import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import dev.tara.app.Tara
import dev.tara.app.data.Outcome
import dev.tara.app.data.Pick
import dev.tara.app.data.Row
import dev.tara.app.data.Status
import dev.tara.app.data.Store
import dev.tara.app.phone.Door
import dev.tara.app.phone.Hands
import dev.tara.app.phone.Look
import dev.tara.app.phone.done
import dev.tara.app.phone.no
import dev.tara.app.run.Check
import dev.tara.app.run.Runner
import dev.tara.engine.Act
import dev.tara.engine.AppName
import dev.tara.engine.Guard
import dev.tara.engine.Names
import dev.tara.engine.Node
import dev.tara.engine.Scene
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/**
 * Carries the picture at hand into another app and sees it through to the last button. Every app that takes pictures from
 * others can be reached this way, whichever it is: Android hands the picture over, and from there it is always the same few
 * things, a place for the words, somebody to pick, "Next", and "Post". The last one is pressed only after a yes, and that is
 * asked for while the app is still opening, so nobody waits twice.
 */
class Herald(private val runner: Runner, private val store: Store) {
    private val h get() = Hands.live
    /** An unfinished post of hers is still open in that app, with the picture as it was before. */
    @Volatile private var open: String? = null
    /** How large the picture is that was handed over last, for the list of what left the phone. */
    private var size = 0

    /** The apps here that take a picture, the ones for sharing it with people first. */
    fun places(): List<AppName> {
        val pm = Tara.app.packageManager; val all = pm.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("image/jpeg"), 0).map { it.activityInfo.packageName }.distinct().filter { it != Tara.app.packageName && Guard.app(it) == null }
        val last = store.prefs.value.places.values.toList()
        return all.map { AppName(Tara.apps.label(it), it) }.sortedBy { a -> if (a.id in last) last.indexOf(a.id) else SOCIAL.indexOfFirst { it in a.id }.let { if (it < 0) 90 else 10 + it } }.filter { a -> a.id in last || SOCIAL.any { it in a.id } }.ifEmpty { all.map { AppName(Tara.apps.label(it), it) } }
    }

    private suspend fun where(what: String, ask: String): AppName? {
        val l = places().take(8); store.prefs.value.places[what]?.let { id -> if (l.any { it.id == id }) return l.first { it.id == id } }
        if (l.size == 1) return l[0]
        return l.getOrNull(runner.ask(p = Pick(ask, l.map { Row(it.label) })) as? Int ?: return null)?.also { a -> store.prefs.change { it.copy(places = it.places + (what to a.id)) } }
    }

    suspend fun post(a: Act.Post): Outcome {
        val p = if (a.picture) Tara.album.fresh ?: return a.no("There’s no picture at hand. Say “take a selfie” or “use my last photo” first.") else null
        if (a.app != null && a.id == null) return a.no("${a.app} isn’t on this phone.")
        val to = a.id?.let { AppName(a.app ?: Tara.apps.label(it), it) } ?: where(a.spot ?: "post", if (a.spot == "story") "Whose story?" else "Where should it go?") ?: return left(a)
        val status = a.spot == "story" && "whatsapp" in to.id; val words = a.words?.let(dev.tara.engine.Say::neat)
        val o = open(a, to, p?.let { Tara.album.out(it) }, words, if (status) "chat" else a.spot, null) ?: return a.no("${to.label} doesn’t take ${if (p != null) "pictures" else "words"} from other apps.")
        if (o.status != Status.DONE) return o
        val place = if (status) "your WhatsApp status" else if (a.spot == "story") "your ${to.label} story" else if (a.spot == "profile") "your ${to.label} profile" else to.label
        return through(a, to, words, if (status) "My status" else null, a.spot, Check(a, "Post this ${if (place.startsWith("your")) "to" else "on"} $place?", words?.let { "“$it”" }, "Post it"), "Posted ${if (place.startsWith("your")) "to" else "on"} $place", true)
    }

    suspend fun give(a: Act.Give): Outcome {
        val p = Tara.album.fresh ?: return a.no("There’s no picture at hand. Say “take a selfie” or “use my last photo” first.")
        if (a.app != null && a.id == null) return a.no("${a.app} isn’t on this phone.")
        val said = a.who?.takeUnless { Names.plain(it) in HIM } ?: runner.someone() ?: runner.inquire("Who should get it?") ?: return left(a)
        val to = a.id?.let { AppName(a.app ?: Tara.apps.label(it), it) } ?: store.prefs.value.places["give"]?.takeIf(Tara.apps::installed)?.let { AppName(Tara.apps.label(it), it) } ?: listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull(Tara.apps::installed)?.let { AppName("WhatsApp", it) } ?: where("give", "Send it with what?") ?: return left(a)
        // Somebody in the contacts goes by the name that is written there, and with a number there is nobody to look for at all.
        val known = if (Tara.people.allowed) { Tara.people.ready(); Tara.people.find(said) } else emptyList()
        val who = if (known.size > 1) known[(runner.ask(p = Pick("Which ${said.replaceFirstChar(Char::uppercase)}?", known.map { Row(it.name, it.numbers.firstOrNull()) })) as? Int)?.takeIf { it in known.indices } ?: return left(a)] else known.singleOrNull()
        val name = who?.name ?: said.replaceFirstChar(Char::uppercase); val number = who?.numbers?.distinct()?.singleOrNull(); val words = a.words?.let(dev.tara.engine.Say::neat)
        val o = open(a, to, Tara.album.out(p), words, "chat", number) ?: return a.no("${to.label} doesn’t take pictures from other apps.")
        if (o.status != Status.DONE) return o
        val check = Check(a.copy(who = name), "Send this to $name?", "On ${to.label}" + (words?.let { ": “$it”" } ?: ""), "Send it")
        return through(a, to, words, name, null, check.takeIf { store.prefs.value.sendAsk }, "Sent to $name", false)
    }

    private fun left(a: Act) = Outcome(a, Status.STOPPED, "Left as it was", null)

    /** Hands it over. Null when that app takes nothing from others. */
    private suspend fun open(a: Act, to: AppName, u: Uri?, words: String?, spot: String?, number: String?): Outcome? {
        val i = Intent(Intent.ACTION_SEND).setType(if (u != null) "image/jpeg" else "text/plain").setPackage(to.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (u != null) { i.putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); i.clipData = ClipData.newRawUri(null, u); runCatching { Tara.app.grantUriPermission(to.id, u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        if (words != null) i.putExtra(Intent.EXTRA_TEXT, words)
        // With a number both of these go straight to the right conversation. Whoever doesn't understand it shows the list.
        if (number != null) { val n = Tara.errands.world(number); if ("whatsapp" in to.id) i.putExtra("jid", "$n@s.whatsapp.net") else i.putExtra("address", number) }
        door(i, spot)?.let { i.component = it }
        // Her own unfinished post from a moment ago has the old picture in it, so it goes. Nobody else's draft is ever thrown away.
        if (open == to.id) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        runner.saying("Taking it to ${to.label}"); val t = SystemClock.elapsedRealtime(); val since = SystemClock.uptimeMillis()
        if (Door.open(i, to.label) == Door.Went.NOWHERE) return null
        open = to.id; size = if (u == null) words.orEmpty().toByteArray().size else runCatching { Tara.app.contentResolver.openAssetFileDescriptor(u, "r")!!.use { it.length.toInt() } }.getOrDefault(0)
        if (h == null) return Outcome(a, Status.SENT, to.label, "Your picture is there. Press post when you’re ready.")
        if (!h!!.comes(to.id, 16_000)) return a.no("${to.label} didn’t open.")
        // It may have been open already. What it shows then is its old page, and not the one with the picture.
        h!!.turns(to.id, since, 2500)
        Log.i("Tara", "${to.label} has it after ${SystemClock.elapsedRealtime() - t} ms"); return a.done(to.label, null)
    }

    /** One app often has several ways in, "Feed" and "Stories" for example. Their own names say which is which. */
    private fun door(i: Intent, spot: String?): ComponentName? {
        val pm = Tara.app.packageManager; val all = pm.queryIntentActivities(i, 0); if (all.size < 2) return null
        fun name(r: android.content.pm.ResolveInfo) = Names.plain(r.loadLabel(pm).toString()) + " " + r.activityInfo.name.substringAfterLast('.').replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").lowercase()
        val want = when (spot) { "story" -> Regex("stor(?:y|ies)|status"); "reel" -> Regex("reels?|shorts?"); "chat" -> Regex("direct|chats?|message|send to|contact"); "profile" -> Regex("profile|dp\\b"); else -> Regex("\\bfeed\\b|\\bpost\\b|compos|news|timeline|share handler") }
        val not = if (spot == null) Regex("stor(?:y|ies)|reel|direct|chat|messag|group|page|profile|status|note|draft|save|bookmark") else Regex("^\\b$")
        val best = all.maxByOrNull { r -> val n = name(r); (if (want.containsMatchIn(n)) 2 else 0) - (if (not.containsMatchIn(n)) 3 else 0) } ?: return null
        return ComponentName(best.activityInfo.packageName, best.activityInfo.name).takeIf { spot == null || want.containsMatchIn(name(best)) }
    }

    /**
     * From the moment the app has the picture until it is out: writes the words, picks who gets it, goes on to the next page,
     * and presses the last button once the answer to [check] is yes.
     */
    private suspend fun through(a: Act, app: AppName, words: String?, who: String?, spot: String?, check: Check?, told: String, public: Boolean): Outcome = coroutineScope {
        val h = h ?: return@coroutineScope a.no("Tara has no screen access.")
        var yes = async { if (check == null) true else runner.confirm(check) }
        // Whatever way this ends, an open question ends with it.
        try {
        runner.handsOn = true; val start = SystemClock.elapsedRealtime(); var end = start + 40_000
        var wrote = words == null; var chosen = who == null; var looked = false; var walked = false; var pressed: String? = null; var gone = 0; var idle = 0; var there = false; var byHand = 0; val tried = HashMap<String, Int>(); var at: dev.tara.engine.Box? = null
        while (SystemClock.elapsedRealtime() < end) {
            if (yes.isCompleted && !yes.await()) return@coroutineScope left(a)
            if (yes.isCompleted || check == null) runner.breathe()
            h.settle(90, 1200); val l = h.see(); val s = l?.scene
            if (s == null || s.nodes.size < 2) { delay(120); h.fresh(); continue }
            if (s.app in Worker.FORBIDDEN || s.offLimits() != null) { val asked = yes.isCompleted; if (!asked) yes.cancel(); if (!runner.handOver(if (s.app in Worker.FORBIDDEN) "Android is asking you something. Answer it yourself and Tara goes on." else "This part is private, so it’s yours. Tara goes on when you’re through.") { h.look()?.scene?.let { it.app !in Worker.FORBIDDEN && it.offLimits() == null } == true }) return@coroutineScope a.no("Tara couldn’t go on in ${app.label}."); if (!asked) yes = async { if (check == null) true else runner.confirm(check) }; end = SystemClock.elapsedRealtime() + 30_000; continue }
            if (s.app != app.id) { if (pressed != null) return@coroutineScope out(a, told, start); delay(120); h.fresh(); if (++idle > 60) return@coroutineScope a.no("${app.label} went away before it was done."); continue }
            val able = s.nodes.filter { s.visible(it) && it.enabled && !it.editable && s.touchable(it).clickable }

            // Who gets it.
            if (!chosen && pressed == null) {
                val rows = able.filter { n -> n.box.height > s.height / 40 && Names.titled(s.name(n).substringBefore('\n').substringBefore(','), who!!) || Names.plain(s.name(n)) == Names.plain(who!!) }.distinctBy { s.touchable(it).at }
                // A page with words to write and nobody to choose is already the right conversation.
                if (rows.isEmpty() && caption(s) != null && last(s, able, spot) != null && s.searchBox == null && s.glass() == null) { chosen = true; continue }
                val hit = rows.firstOrNull { Names.plain(s.name(it).substringBefore('\n').substringBefore(',')) == Names.plain(who!!) } ?: rows.firstOrNull()
                if (hit != null) { runner.saying("Choosing $who"); val o = h.closely { h.tap(a, l, hit) }; if (o.status != Status.FAILED) { runner.step("Chose $who", true); chosen = true; idle = 0 }; continue }
                if (!looked && (s.searchBox != null || s.glass() != null)) { looked = true; runner.saying("Looking for $who"); h.closely { h.lookUp(a, who!!) }; runner.step("Looked for $who", true); continue }
                // No way to search. Then the list is gone through, the way a thumb does it.
                if (!walked && idle > 2 && s.scrolls) { walked = true; runner.saying("Looking for $who"); h.closely { h.seek(Act.Seek(who!!), 12) }; continue }
                if (++idle > 22) break
                delay(130); h.fresh(); continue
            }
            // What is to be said with it. Many apps have taken the words along already.
            val field = caption(s)
            if (!wrote && field != null) {
                if (Names.plain(field.text).contains(Names.plain(words!!))) { wrote = true; continue }
                runner.saying("Writing the words"); val o = h.closely { h.type(a, words, null, false, s.mark(field)) }; wrote = true
                runner.step(if (o.status == Status.FAILED) "The words didn’t go in" else "Wrote “${Names.short(words, 24)}”", o.status != Status.FAILED); continue
            }
            val final = last(s, able, spot)
            if (final != null) {
                gone = 0; idle = 0; there = true; byHand = 0
                // The page has to stand still for a moment, or the finger lands beside it.
                if (final.box != at) { at = final.box; delay(70); continue }
                val label = s.name(final).ifBlank { "Post" }; val key = label + s.print()
                if (pressed == key) { if (SystemClock.elapsedRealtime() > end - 22_000) return@coroutineScope a.no("“${Names.short(label, 20)}” was pressed in ${app.label}, but it is still there. Have a look."); delay(200); h.fresh(); continue }
                runner.saying(if (yes.isCompleted) "Pressing ${Names.short(label, 20)}" else "Ready. Waiting for your yes")
                if (!yes.await()) return@coroutineScope left(a)
                if (h.see()?.scene?.let { now -> now.still(final) == null } != false) { at = null; continue }
                runner.saying(if (public) "Posting" else "Sending"); val o = h.closely { h.tap(a, l, final) }
                if (o.big.startsWith("Would press ")) return@coroutineScope o
                if (o.status == Status.FAILED) { at = null; continue }
                runner.step("Pressed ${Names.short(label, 20)}", true); 
                if (pressed == null) Tara.web.note(app.label, if (runner.agent.secret.value) "" else runner.live.value?.text.orEmpty(), size, if ((a as? Act.Post)?.picture == false) "Words you posted" else if (public) "A picture you posted" else "A picture for $who")
                pressed = key; end = SystemClock.elapsedRealtime() + 26_000; continue
            }
            // It lay there ready, and now the whole page is gone while the question is still open: they pressed it themselves.
            if (there && pressed == null && !yes.isCompleted && field == null && ++byHand > 8) { yes.cancel(); open = null; Log.i("Tara", "They pressed it themselves"); return@coroutineScope a.done("You did it yourself", "In ${app.label}") }
            // Nothing left to press after the last button: it is on its way.
            if (pressed != null) { if (++gone >= 3) return@coroutineScope out(a, told, start); delay(160); h.fresh(); continue }
            val next = able.firstOrNull { n -> Names.plain(s.name(n)) in NEXT && (tried[Names.plain(s.name(n)) + s.words.hashCode()] ?: 0) < 2 } ?: able.firstOrNull { n -> Names.plain(s.name(n)) in AWAY && s.nodes.count { s.visible(it) } < 60 && (tried[Names.plain(s.name(n)) + s.words.hashCode()] ?: 0) < 1 }
            if (next != null) { val n = Names.plain(s.name(next)) + s.words.hashCode(); tried[n] = (tried[n] ?: 0) + 1; h.closely { h.tap(a, l, next) }; runner.step("Tapped ${Names.short(s.name(next), 20)}", true); idle = 0; continue }
            if (++idle > 26) break
            delay(140); h.fresh()
        }
        // This page is unlike the others. Whoever can judge it takes over from here, with everything done so far on the screen.
        if (!yes.await()) return@coroutineScope left(a)
        Log.i("Tara", "The page in ${app.label} isn't clear, so FreeAI looks at it")
        val goal = "The picture is already in this app, ready to be shared" + (if (who != null) ". Send it to $who" else ". ${if (spot != null) "Share it as a $spot" else "Post it"}") + (words?.let { " with the text \"$it\"" } ?: "") + ". The owner has agreed to that."
        (runner.agent.job(Act.Job(goal)) as? Reply.Ends)?.outcome?.copy(act = a) ?: a.no("${app.label} has it. The last step is yours.")
        } finally { yes.cancel() }
    }

    private fun out(a: Act, told: String, start: Long): Outcome { open = null; Log.i("Tara", "$told after ${SystemClock.elapsedRealtime() - start} ms in the app"); return a.done(told, "Checked on the screen") }

    /** Where the words go: a box that asks for them, and never the one for looking somebody up. */
    private fun caption(s: Scene): Node? { val all = s.nodes.filter { s.visible(it) && it.editable && it.enabled && !it.password && it.at != s.searchBox?.at }; return all.firstOrNull { CAPTION.containsMatchIn(s.name(it) + " " + it.hint + " " + it.id.replace('_', ' ')) } ?: all.singleOrNull() }

    /** The button after which it is out of anyone's hands. */
    private fun last(s: Scene, able: List<Node>, spot: String?): Node? {
        val order = if (spot == "story") STORY + LAST else LAST
        return able.mapNotNull { n -> val w = Names.plain(s.name(n).ifBlank { n.id.replace('_', ' ') }).removeSuffix(" button"); order.indexOf(w).takeIf { it >= 0 }?.let { n to it } }
            // A small "Share" below somebody else's post isn't it. This one stands at the top or the bottom of the page.
            .filter { (n, _) -> n.box.y < s.height * 17 / 100 || n.box.y > s.height * 55 / 100 || s.nodes.count { it.clickable && s.visible(it) } < 14 }.minByOrNull { it.second }?.first
    }

    private companion object {
        val SOCIAL = listOf("whatsapp", "instagram", "linkedin", "facebook.katana", "snapchat", "twitter", "telegram", "threads", "barcelona", "messenger", "orca", "discord", "pinterest", "reddit", "tumblr", "sharechat", "slack", "teams", "signal", "securesms", "messaging", "android.gm")
        val HIM = setOf("him", "her", "them", "he", "she", "they")
        val LAST = listOf("post", "publish", "tweet", "upload", "post now", "share now", "send now", "share to feed", "post to feed", "share post", "post photo", "share photo", "send photo", "share", "send", "post all", "send message", "send to 1 chat")
        val STORY = listOf("your story", "your stories", "share to story", "add to story", "share to your story", "add to your story", "my story", "share story", "post story", "share now")
        val NEXT = setOf("share in a post", "share in post", "share as a post", "share as post", "create a post", "create post", "new post", "start a post", "add to post", "photo post", "next", "continue", "proceed", "done", "next step", "go to next", "next button", "ok", "okay", "tap to continue")
        val AWAY = setOf("not now", "skip", "maybe later", "no thanks", "later", "dismiss", "got it", "close", "skip for now", "i understand")
        val CAPTION = Regex("(?i)\\b(?:caption|what'?s|what do you|say|write|talk about|share|text|description|message|comment|post|thoughts|mind|happening|add a|tell)\\b")
    }
}
