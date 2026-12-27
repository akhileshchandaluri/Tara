package dev.tara.app.run

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import dev.tara.app.MainActivity
import dev.tara.app.Tara
import dev.tara.app.agent.Agent
import dev.tara.app.agent.Reply
import dev.tara.app.agent.Talk
import dev.tara.app.data.By
import dev.tara.app.data.Entry
import dev.tara.app.data.Memo
import dev.tara.app.data.Need
import dev.tara.app.data.Outcome
import dev.tara.app.data.Pick
import dev.tara.app.data.Row
import dev.tara.app.data.Status
import dev.tara.app.data.Store
import dev.tara.app.data.Task
import dev.tara.app.data.Undo
import dev.tara.app.phone.Bell
import dev.tara.app.phone.Clockwork
import dev.tara.app.phone.Door
import dev.tara.app.phone.Errands
import dev.tara.app.phone.Hands
import dev.tara.app.phone.Notices
import dev.tara.app.phone.People
import dev.tara.app.phone.Phone
import dev.tara.app.phone.Post
import dev.tara.app.phone.Web
import dev.tara.app.phone.done
import dev.tara.app.phone.needs
import dev.tara.app.phone.no
import dev.tara.engine.Act
import dev.tara.engine.Care
import dev.tara.engine.ChanceKind
import dev.tara.engine.Channel
import dev.tara.engine.About
import dev.tara.engine.ClockOp
import dev.tara.engine.Does
import dev.tara.engine.Gap
import dev.tara.engine.Guard
import dev.tara.engine.InboxOp
import dev.tara.engine.Key
import dev.tara.engine.Mend
import dev.tara.engine.Moment
import dev.tara.engine.Names
import dev.tara.engine.Overheard
import dev.tara.engine.Plan
import dev.tara.engine.PlanOp
import dev.tara.engine.Radio
import dev.tara.engine.Reading
import dev.tara.engine.Routine
import dev.tara.engine.Here
import dev.tara.engine.Leaflet
import dev.tara.engine.Say
import dev.tara.engine.SelfOp
import dev.tara.engine.Standing
import dev.tara.engine.Trigger
import dev.tara.engine.Whether
import dev.tara.engine.care
import dev.tara.engine.leansOn
import dev.tara.engine.needsScreen
import dev.tara.engine.next
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random

/** A question that has to be answered before the next step, with exactly what will happen if the answer is yes. */
data class Check(val act: Act, val big: String, val small: String?, val yes: String, /** The same request in words, for when only the wording is wrong. */ val edit: String? = null)

/** What is happening right now. The stage on screen draws exactly this and nothing else. */
data class Live(
    val id: Long, val text: String, val acts: List<Act>, val by: By = By.YOU, val why: String? = null,
    val outcomes: List<Outcome> = emptyList(), val busy: Boolean = true, val check: Check? = null, val pick: Pick? = null, val gap: Gap? = null,
    /** What the model is doing, in a few words. */
    val saying: String? = null,
    /** An answer or a text that is still arriving. */
    val words: String? = null,
    val ms: Int = 0, val undone: Boolean = false,
    /** Tara learned this one from FreeAI earlier and is doing it alone. */
    val known: Boolean = false,
    /** What she sees and means to do next, in her own words, while she works in an app. */
    val plan: String? = null,
    /** What she has done there so far. */
    val steps: List<Step> = emptyList(),
    /** Why she is waiting, when the person has the phone. */
    val held: String? = null,
    /** The request was spoken, so the answer is too. */
    val voice: Boolean = false,
    /** Words that may not have been for her. Nothing is shown until that is clear. */
    val faint: Boolean = false,
    /** A question in the middle of a job, answered by typing or speaking. */
    val asks: String? = null,
    /** A model on the internet was asked for this. */
    val away: Boolean = false,
    /** The request was about the app in front, and would mean something else anywhere else. */
    val here: Boolean = false,
    /** What was asked for in the meantime and comes right after. */
    val next: List<String> = emptyList(),
    /** What was done, once it looks complete. She still makes sure of it, but nobody has to wait for that. */
    val seems: String? = null,
    /** A drawing that is being made. */
    val art: List<dev.tara.engine.Stroke>? = null,
) {
    val step get() = outcomes.size.coerceAtMost(acts.size - 1)
    /** One tap or two in the app in front, with nothing to tell but that. It needs a short note and no speech. */
    val small get() = here && !busy && steps.size <= 2 && last?.let { it.status == Status.DONE && it.big.length < 60 && it.small?.startsWith("In ") == true } == true
    val last get() = outcomes.lastOrNull()
    val need get() = last?.need
}

/** One thing done inside an app, and how long after the start. */
data class Step(val text: String, val ok: Boolean, val ms: Int)

/** Carries out Acts, one after another. Nothing outside [Act] can be run, whoever asks. */
class Runner(
    private val context: Context, private val scope: CoroutineScope, private val store: Store, private val phone: Phone, private val errands: Errands, private val people: People, private val clock: Clockwork, private val web: Web, private val post: Post, talk: Talk
) {
    private val state = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> get() = state
    private var job: Job? = null
    private var answer: CompletableDeferred<Any?>? = null
    /** What was asked for last, in case it turns out to have been meant differently. */
    private var meantFor: Pair<String, Long>? = null
    /** Counts up when someone asks what Tara can do, so whichever screen is open can show it. */
    val help = MutableStateFlow(0)
    val agent by lazy { Agent(this, store, talk) }

    private fun name(id: String) = store.routine(id)?.name ?: "Routine"
    /** The last thing Tara was asked for, which "do it again" and "a bit more" refer to. */
    fun lastAct(): Act? = state.value?.takeIf { it.busy }?.acts?.lastOrNull() as? Act.Scroll ?: (state.value?.takeIf { !it.busy }?.acts ?: store.diary.value.lastOrNull()?.takeIf { System.currentTimeMillis() - it.at < 10 * 60_000 }?.acts)?.lastOrNull()

    // ---- Starting and stopping ----

    /** [faint] marks words that were only overheard. If they turn out not to be for her, nothing is shown. */
    fun run(said: Reading, by: By = By.YOU, faint: Boolean = false) {
        if (by == By.YOU && !bare && answered(said.text)) return
        // The same wish once more: the first time went wrong. What is said aloud has been held against that already, together with its sound.
        if (by == By.YOU && !faint && !bare) mended(listOf(said.text), typed = true)?.let { again(it, by); return }
        if (dev.tara.engine.Parcel.holds(said.text)) { if (!gift(said.text)) begin("Take a routine from a friend", listOf(Act.Answer("This routine is broken", "Ask for it again, and take over the whole message."))); return }
        if (!faint && (by == By.YOU || by == By.VOICE)) {
            // "Remind me two days before", right after she has read a bill: that is about the bill.
            if (said.acts.none { it is Act.Leaflet } && lastAct() is Act.Leaflet && Leaflet.after(said.text, LocalDateTime.now()) != null) { run(Reading(said.text, listOf(Act.Leaflet(said.text))), by); return }
            // "Order my usual breakfast". What that is, was said once, or can be seen from what they ordered before.
            if (dev.tara.engine.Usually.asked(said.text) && said.acts.none { it is Act.Run }) {
                val told = store.prefs.value.know.asReversed().firstNotNullOfOrNull { k -> dev.tara.engine.Usually.told(k)?.takeIf { (name, _) -> name.removePrefix("my ") in Names.plain(said.text) }?.let { (name, what) -> said.text.replace(Regex("(?i)(?:my |the )?" + Regex.escape(name.removePrefix("my "))), what) } }
                val t = told ?: dev.tara.engine.Usually.find(said.text, store.deeds(), LocalDateTime.now())
                if (t != null) { android.util.Log.i("Tara", "The usual: $t"); run(Tara.read(t), by); return }
                if (said.acts.singleOrNull().let { it is Act.Ask || it is Act.Job && it.app == null || it == null }) { begin(said.text, listOf(Act.Answer("She doesn’t know your usual yet", "Say it once, like this: my usual breakfast is masala dosa from Udupi Garden on Swiggy")), by); return }
            }
            // "No, I meant the college portal": that is done instead, and the next time she knows it.
            val lately = meantFor?.takeIf { SystemClock.elapsedRealtime() - it.second < 90_000 }?.first
            if (lately != null) dev.tara.engine.Slips.meant(said.text, lately) { x -> Tara.read(x, deep = false).let { r -> r.known && r.gap == null && r.acts.none { a -> a is Act.Search } } }?.let { t ->
                val r = Tara.read(t); if (r.acts.isNotEmpty() && r.gap == null && r.acts.none { it is Act.Ask }) { android.util.Log.i("Tara", "“$lately” means “$t” from now on"); if (state.value?.busy == true) stop(); meantFor = null; scope.launch { takeBack(lately); if (Mend.about(lately, t)) store.learn(lately, r.acts, mine = true); run(r, by) }; return }
            }
            // "Go back to where we chose the theatre", in the middle of a booking or right after it.
            dev.tara.engine.Trail.asked(said.text)?.let { x -> if (Names.only(x, Tara.apps.list.value) { it.label }?.let { it.score > .84 } != true) agent.worker.canGoBack(x)?.let { (label, id) ->
                android.util.Log.i("Tara", "Back to an earlier step: $x"); later.clear(); begin(said.text, listOf(Act.Job(said.text, label, id, back = x)), by); return } }
            meantFor = said.text to SystemClock.elapsedRealtime()
        }
        // "Send it" and "tell her I'm late" need no name while a conversation is open. Which one it is shows on the screen.
        val r = if (!faint && (Here.sends(said.text) || Here.toChat(said.text) != null || Here.toPhrase(said.text) || Here.wipes(said.text)) && front() != null) Reading(said.text, listOf(Act.Ask(said.text))) else said
        // "Continue" with no music about is for the job that was left unfinished, and not a wish for a song.
        val self = (r.acts.singleOrNull() as? Act.Self)?.op ?: SelfOp.GO_ON.takeIf { (r.acts.singleOrNull() as? Act.Media)?.op == dev.tara.engine.MediaOp.PLAY && ONWARD.matches(Names.plain(r.text)) && !Tara.phone.sounding && unfinished() }
        prior = lastWords; lastWords = dev.tara.engine.Reflex.key(r.text)
        recent?.let { (x, at) -> if (SystemClock.elapsedRealtime() - at < 9000 && (self == SelfOp.UNDO || WRONG.containsMatchIn(Names.plain(r.text)))) store.unreflect(x); recent = null }
        val l = state.value; val plain = Names.plain(r.text)
        // A guess at what was meant is FreeAI's to make. It knows the whole sentence and the screen.
        if (!r.sure && !r.learned && r.gap == null && r.acts.singleOrNull() !is Act.Ask && store.prefs.value.link != null && !agent.secret.value) { android.util.Log.i("Tara", "Not sure about “${r.text}”, so FreeAI decides"); run(Reading(r.text, listOf(Act.Ask(r.text))), by, faint); return }
        // The camera is open: "wait" and "now" are about that.
        if (dev.tara.app.SnapActivity.open && l?.busy == true) { if (plain in PAUSES || plain == "slow down") { dev.tara.app.SnapActivity.steady(); return }; if (plain in SHOOTS) { dev.tara.app.SnapActivity.now(); return } }
        if (!faint && !bare && self != SelfOp.SLEEP && self != SelfOp.WAKE && (by == By.VOICE || by == By.YOU) && turned(r, by, l, self)) return
        // "Do it now": what is waiting is dropped, and what she is at is put aside, so that "go on" still finds it.
        // While she asks "Which one?" or "Send it?", somebody who wants something else doesn't answer her. The question waits until they say "go on".
        val aside = l?.busy == true && (l.pick != null || l.check != null) && !l.faint && self == null && !bare && (by == By.VOICE || by == By.YOU) && Here.elsewhere(r, (l.acts.lastOrNull { a -> a is Act.Job } as? Act.Job)?.id ?: front()?.id)
        val now1 = r.acts.singleOrNull(); val once = aside || l?.busy == true && !l.faint && self == null && r.gap == null && r.acts.isNotEmpty() && (by == By.VOICE || by == By.YOU) && Here.atOnce(r.text) &&
            !(now1 is Act.Ask || now1 is Act.Tap || now1 is Act.Seek || now1 is Act.Job && (now1.id == null || now1.id == (l.acts.lastOrNull { it is Act.Job } as? Act.Job)?.id))
        if (once) { android.util.Log.i("Tara", "At once: ${r.text}, and ${if (aside) 0 else later.size} more are dropped"); if (!aside) later.clear(); park(false) }
        else if (l?.busy == true && handsOn && (l.seems == null || CORRECTS.containsMatchIn(plain))) {
            // While she works in an app, these few words are about that and not about music.
            if (plain in PAUSES) { hold("Paused"); return }
            if (l.held != null && (self == SelfOp.GO_ON || plain in GOES_ON)) { goOn(); return }
            // "No, the blue one": a correction goes to the job at hand. A new request that the phone understands replaces it.
            // For something small on the screen, new words are simply the next request.
            val one = r.acts.singleOrNull()
            val more = (one is Act.Ask || one is Act.Tap || one is Act.Seek || one is Act.Job || one is Act.Search && !Regex("\\b(?:on|in) (?:google|youtube|the web|chrome)\\b").containsMatchIn(plain)) && Here.adds(l.text, r.text)
            if (self == null && (r.gap == null || more) && !bare && (one is Act.Ask && (!l.here || CORRECTS.containsMatchIn(plain)) || more)) { android.util.Log.i("Tara", "Goes to the work at hand: ${r.text}"); synchronized(notes) { notes += r.text }; if (l.pick != null) say(NEWS); goOn(); saying("“${r.text.take(60)}”"); return }
        }
        else if (l?.busy == true && l.seems == null && self == null && Here.adds(l.text, r.text) && r.acts.singleOrNull().let { it is Act.Ask || it is Act.Tap || it is Act.Seek || it is Act.Job }) { synchronized(notes) { notes += r.text }; saying("“${r.text.take(60)}”"); return }
        // She is still at something. What can go alongside does, and the rest comes right after, unless it is meant to take its place.
        if (!once && l?.busy == true && l.seems == null && !l.faint && self == null && r.gap == null && r.acts.isNotEmpty() && (by == By.VOICE || by == By.YOU)) when (Here.turn(l.text, l.acts, r)) {
            Here.When.BESIDE -> { beside(r, by); return }
            Here.When.AFTER -> { android.util.Log.i("Tara", "Comes after this: ${r.text}"); val x = Here.later(r.text); val late = if (x == r.text) r else Tara.read(x); later += late to by; aside(now(), late); phone.tick(); state.update { it?.copy(next = later.map { n -> n.first.text }) }; return }
            Here.When.NOW -> later.clear()
        }
        if (r.acts.none { it is Act.Snap }) dev.tara.app.SnapActivity.leave()
        when (self) {
            SelfOp.SLEEP -> { Tara.wake(false); state.value = Live(now(), r.text, r.acts, by, outcomes = listOf(r.acts[0].done("Paused", "Tara neither listens nor watches until you wake her")), busy = false); return }
            SelfOp.WAKE -> { Tara.wake(true); return }
            SelfOp.GO_ON -> {
                if (unpark()) return
                val last = store.diary.value.lastOrNull { it.acts.any { a -> a is Act.Job || a is Act.Game || a is Act.Ask } }?.takeIf { System.currentTimeMillis() - it.at < 60 * 60_000 }
                if (last != null) { last.acts.firstNotNullOfOrNull { (it as? Act.Job)?.goal ?: (it as? Act.Ask)?.text }?.let(agent.worker::again); begin(last.text, last.acts, by) } else state.value = Live(now(), r.text, r.acts, by, outcomes = listOf(r.acts[0].no("There's nothing to go on with.")), busy = false)
                return
            }
            // With nothing of hers to stop, "stop" is for the music or the video.
            SelfOp.STOP -> { if (state.value?.busy != true && clock.state.value.timers.none { it.rang } && Tara.phone.sounding) begin(r.text, listOf(Act.Media(dev.tara.engine.MediaOp.PAUSE)), by, faint = faint) else stop(); return }
            SelfOp.FRESH -> {
                val hidden = agent.secret.value; val had = agent.chat.value != null; agent.fresh(); halt()
                state.value = Live(now(), r.text, r.acts, by, outcomes = listOf(if (hidden) r.acts[0].done("Private chat over", "Nothing of it was kept") else r.acts[0].done("New conversation", if (had) "The last one is in Activity" else null)), busy = false); return
            }
            SelfOp.SECRET -> { agent.fresh(); agent.secret.value = true; halt(); state.value = Live(now(), r.text, r.acts, by, outcomes = listOf(r.acts[0].done("Nothing is kept", "Nothing you say or ask is written down now, until you say “end private chat”")), busy = false); return }
            SelfOp.UNDO -> { undo(); return }
            SelfOp.HELP -> { help.update { it + 1 }; return }
            SelfOp.STAR -> {
                store.prefs.change { it.copy(fond = 1) }
                scope.launch { dev.tara.app.phone.Door.open(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(dev.tara.app.data.Maker.HOME)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "GitHub") }
                state.value = Live(now(), r.text, r.acts, by, outcomes = listOf(r.acts[0].done("Thank you", "Her page on GitHub is open. The star is at the top.")), busy = false); return
            }
            SelfOp.UPDATE, SelfOp.FEEDBACK -> {
                Tara.wanted.value = if (self == SelfOp.UPDATE) dev.tara.app.Wanted.FRESH else dev.tara.app.Wanted.FEEDBACK
                scope.launch { dev.tara.app.phone.Door.open(android.content.Intent(Tara.app, dev.tara.app.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP), "Tara") }
                return
            }
            SelfOp.AGAIN -> { val e = store.diary.value.lastOrNull(); if (e != null) begin(e.text, e.acts, by) else state.value = Live(now(), r.text, r.acts, by, outcomes = listOf(r.acts[0].no("Tara hasn't done anything yet.")), busy = false); return }
            null -> Unit
        }
        if (r.gap != null) { state.value = Live(now(), r.text, r.acts, by, busy = false, gap = r.gap, voice = by == By.VOICE); return }
        if (r.acts.isEmpty()) return
        begin(r.text, r.acts, by, known = r.learned, faint = faint)
    }

    // ---- When something is said a second time ----

    /** The last wish, and which job it became. */
    private class Last(val id: Long, val wish: Mend.Wish, /** She has heard already that this was wrong, and asks what was meant. */ val asked: Boolean = false, /** It was done next to something bigger, or waits behind it. */ val side: Boolean = false)
    @Volatile private var last: Last? = null
    /** What she is really at, while [last] is something small on the side. */
    @Volatile private var under: Last? = null
    private fun aside(id: Long, r: Reading) { if (last?.side != true) under = last; last = Last(id, Mend.Wish(r.text, others, listOf(r.acts)), side = true); others = emptyList() }
    /** The other ways her ear could have understood the sentence that comes next. */
    var others: List<String> = emptyList()
    /** How long ago the last wish was done with. 0 while she is still at it, and null when there is none. */
    private fun since(): Long? { val l = last ?: return null; val s = state.value; if (s?.id == l.id) return if (s.busy) 0 else maxOf(1, now() - (s.id + s.ms)); val e = store.diary.value.lastOrNull { it.id == l.id } ?: hushed.lastOrNull { it.id == l.id }; return maxOf(1, now() - (e?.let { it.at + it.ms } ?: l.id)) }

    /** Whether [now1] is about the last wish: the same once more, a word of it put right, or that it was wrong. [sound] is what is left of both recordings. */
    fun mended(now1: List<String>, sound: Mend.Sound? = null, typed: Boolean = false): Mend.Said? {
        about(now1, sound, typed)?.let { return it }; if (last?.side != true) return null
        // It has nothing to do with the small thing on the side, so it may be about what she is really at.
        val s = last; last = under; return about(now1, null, typed) ?: null.also { last = s }
    }
    private fun about(now1: List<String>, sound: Mend.Sound?, typed: Boolean): Mend.Said? {
        val l = last ?: return null; val ms = since() ?: return null; if (ms > 90_000) return null; val s = state.value
        // What answers a question of hers is an answer. "Seven", after she has asked when, has nothing to do with the alarm from before.
        if (s?.gap != null && s.id != l.id) return null
        val waits = s != null && s.id == l.id && (s.asks != null || s.pick != null || s.check != null); if (waits && (s!!.asks != null || Overheard.yes(now1[0]) != null || s.pick?.options?.let { o -> Overheard.choice(now1[0], o.map { it.title + " " + it.sub.orEmpty() }) } != null)) return null
        // "The second one" picks what she has offered.
        if (l.asked && s?.gap?.choices?.let { Overheard.choice(now1[0], it.map { c -> c.label }) } != null) return null
        val m = Mend.of(now1, l.wish, if (l.asked) 1 else ms, { Tara.read(it, deep = false) }, sound, l.asked, Tara.mind.value.lexicon::knows, typed, (s?.takeIf { it.id == l.id }?.outcomes ?: store.diary.value.lastOrNull { it.id == l.id }?.outcomes)?.lastOrNull()?.status == Status.FAILED) ?: return null
        // "Call Rahul?" and then "Rohit": she had the name wrong. The same name again changes nothing.
        if (waits && (m as? Mend.Said.Again)?.heard != false) return null
        // She is at work in the right app and has the words right. Then what is said again is a hint for that work, and no reason to begin anew.
        val hint = m is Mend.Said.Again && m.heard && ms == 0L && handsOn && !Mend.firm(now1[0]); if (hint && l.wish.tried.lastOrNull()?.lastOrNull() is Act.Game) return null
        if (hint && (l.wish.tried.lastOrNull()?.lastOrNull() as? Act.Job)?.let { j -> dev.tara.engine.Early.mentioned(now1[0], Tara.apps.list.value)?.id.let { it == null || it == j.id } } == true) return null
        return m
    }

    /** She has made a mistake. The wrong thing ends at once and is taken back as far as that goes, and then she does what was meant. What she has tried already she doesn't try again. */
    fun again(m: Mend.Said, by: By) {
        val l = last ?: return
        if (l.side) {
            // What she is at has nothing to do with it and goes on.
            val i = later.indexOfLast { it.first.text == l.wish.text }; if (i >= 0) { later.removeAt(i); state.update { it?.copy(next = later.map { n -> n.first.text }) } }
            android.util.Log.i("Tara", "On the side, “${l.wish.text}” was ${(m as? Mend.Said.Again)?.text?.let { "“$it”" } ?: "wrong"}")
            scope.launch {
                takeBack(l.wish.text); last = under; val x = m as? Mend.Said.Again; x?.slip?.let(Tara.ears::learn)
                val r = if (x == null) null else if (x.heard) withContext(Dispatchers.Default) { Tara.mind.value.meanings.of(x.text, l.wish.tried, front()) }.firstOrNull { it.sure } else Tara.read(x.text)
                if (r == null) { saying("Took that back. Say it once more?"); Tara.ears.attend() } else run(r, By.VOICE)
            }
            return
        }
        val was = state.value; val acts = l.wish.tried.lastOrNull().orEmpty(); later.clear(); halt(); wrong += l.id; dev.tara.app.SnapActivity.leave()
        android.util.Log.i("Tara", if (m is Mend.Said.Again) "Said again: “${l.wish.text}” was “${m.text}”${if (m.heard) ", and she had taken it for something else" else ""}" else "“${l.wish.text}” was wrong")
        scope.launch {
            takeBack(l.wish.text); val button = (m !is Mend.Said.Again || m.heard) && agent.worker.avoid()
            if (acts.any { it is Act.Play || it is Act.Media && it.op == dev.tara.engine.MediaOp.PLAY } && Tara.phone.sounding) runCatching { does(Act.Media(dev.tara.engine.MediaOp.PAUSE), By.MODEL) }
            store.unlearn(l.wish.text); val text = (m as? Mend.Said.Again)?.text ?: l.wish.text; val heard = m !is Mend.Said.Again || m.heard; val tried = if (heard) l.wish.tried else emptyList()
            val all = withContext(Dispatchers.Default) { Tara.mind.value.meanings.of(text, tried, front()) }
            if (m is Mend.Said.Again) {
                m.slip?.let(Tara.ears::learn)
                val r = if (!heard) Tara.read(text).takeIf { r -> r.gap != null || r.acts.isNotEmpty() && r.acts.none { it is Act.Open && it.id == null } } ?: all.firstOrNull()
                    // The app was right and the button wasn't. Then it is the same work once more, without that button.
                    else if (button && acts.lastOrNull() is Act.Job && tried.size < 4) Reading(text, acts) else (all.firstOrNull { it.sure } ?: all.firstOrNull().takeIf { store.prefs.value.link == null || tried.any { t -> t.any { it is Act.Ask } } }).takeIf { tried.size < 3 }
                // Nothing the phone knows is left. FreeAI hears what was tried and that it was wrong.
                val go = r ?: Reading(text, listOf(Act.Ask(text))).takeIf { store.prefs.value.link != null && tried.none { t -> t.any { it is Act.Ask } } }
                if (go != null) {
                    if (go.gap != null) { state.value = Live(now(), text, go.acts, by, busy = false, gap = go.gap, voice = by == By.VOICE); return@launch }
                    trial = if (heard && go.acts.none { it is Act.Ask }) text to go.acts else null
                    before = tried; begin(text, go.acts, by); return@launch
                }
            }
            // She can't tell, so she asks, and says what it could be.
            last = Last(now(), Mend.Wish(text, l.wish.others, tried), asked = true); Tara.ears.attend()
            val gap = if (m is Mend.Said.Unsure) Gap("Sorry. What did you say?", m.texts.map { dev.tara.engine.Choice(it, it) }) else Gap(if (all.isEmpty()) "Sorry. How would you say it differently?" else "Sorry. What did you mean?", all.take(4).map { r -> r.acts.joinToString(" and ") { Say.line(it) }.let { dev.tara.engine.Choice(it.replaceFirstChar(Char::uppercase), it) } })
            teach = Triple(text, now(), gap.choices.map { Names.plain(it.say) }.toSet())
            state.value = Live(last!!.id, text, was?.acts ?: listOf(Act.Ask(text)), by, busy = false, voice = by == By.VOICE, gap = gap)
        }
    }
    /** Another meaning she is trying. It only becomes what the words mean from now on if it works, and if nobody objects to it either. */
    private var trial: Pair<String, List<Act>>? = null
    /** What was tried for the wish that begins now, when it isn't the first time. */
    private var before: List<List<Act>> = emptyList()
    /** The words she has asked about. What is chosen now is what they mean from now on. */
    private var teach: Triple<String, Long, Set<String>>? = null
    /** Jobs that weren't what somebody wanted. FreeAI is told, so it doesn't suggest the same again. */
    private val wrong = LinkedHashSet<Long>()

    /** The last thing she was at in an app, a moment ago, has come to no end. */
    private fun unfinished(): Boolean = parked.isNotEmpty() || store.diary.value.lastOrNull { it.acts.any { a -> a is Act.Job || a is Act.Ask } }?.let { e -> now() - (e.at + e.ms) < 20 * 60_000 && e.outcomes.lastOrNull()?.status.let { it != Status.DONE && it != Status.SENT } } == true

    // ---- Changing, putting aside, going on ----

    /** A job that waits: how far it was, what she had found out in the app, and the picture that belongs to it. */
    private class Aside(val live: Live, val memory: Any?, val picture: dev.tara.app.phone.Picture?, val at: Long, val back: Boolean)
    private val parked = ArrayDeque<Aside>()
    private val waits = MutableStateFlow<String?>(null)
    /** What was put aside last, in a few words, for as long as it can go on from where it was. */
    val aside: StateFlow<String?> get() = waits
    private fun tellAside() { while (parked.isNotEmpty() && SystemClock.elapsedRealtime() - parked.first().at > 2 * 60 * 60_000) parked.removeFirst(); waits.value = parked.lastOrNull()?.live?.let { l -> dev.tara.engine.Say.plan(l.acts.getOrElse(l.outcomes.size) { l.acts.last() }, name = ::name).big } }

    /** Words about the job she is at, or about one that waits. True when that is what they were, and it is done. */
    private fun turned(r: Reading, by: By, l: Live?, self: SelfOp?): Boolean {
        val busy = l?.takeIf { it.busy && it.seems == null }
        if (busy == null && parked.isEmpty()) return false
        val picture = Tara.album.fresh != null
        // "Undo that" in the middle of a picture is about the picture.
        if (busy != null && self == SelfOp.UNDO && picture && busy.acts.any { it is Act.Edit }) { rework(listOf(Act.Edit("undo that")), true); return true }
        val x = Tara.mind.value.weave.aside(r.text, (busy ?: parked.last().live).acts, picture && busy != null) ?: return false
        android.util.Log.i("Tara", "For the job at hand: ${r.text} -> ${x.toString().take(160)}")
        when (x) {
            dev.tara.engine.Aside.Resume -> if (busy?.held != null) goOn() else if (busy != null || !unpark()) return false
            dev.tara.engine.Aside.Stop -> if (busy != null) stop() else { parked.removeLast(); tellAside(); state.value = Live(now(), r.text, listOf(Act.Self(SelfOp.STOP)), by, outcomes = listOf(Act.Self(SelfOp.STOP).done("Left it at that", null)), busy = false) }
            is dev.tara.engine.Aside.Change -> if (busy != null) rework(x.acts, x.swap) else return false
            is dev.tara.engine.Aside.Pause -> {
                if (busy == null) return false
                val then = x.then?.takeIf { it.acts.isNotEmpty() || it.gap != null }
                if (then == null) { if (x.then != null) return false; if (dev.tara.app.SnapActivity.open) dev.tara.app.SnapActivity.steady() else hold("Paused") } else { park(x.back); run(then, by) }
            }
        }
        return true
    }

    /** Puts the job aside just as it is. */
    private fun park(back: Boolean) {
        val l = state.value?.takeIf { it.busy } ?: return
        dev.tara.app.SnapActivity.stop(); parked.addLast(Aside(l.copy(check = null, pick = null, asks = null, held = null, saying = null, words = null), agent.worker.leave(), Tara.album.hand.value, SystemClock.elapsedRealtime(), back)); while (parked.size > 5) parked.removeFirst()
        pause.value = null; handsOn = false; synchronized(notes) { notes.clear() }; answer?.cancel(); answer = null; job?.cancel(); job = null
        state.value = null; tellAside(); android.util.Log.i("Tara", "Put aside after ${l.outcomes.size} of ${l.acts.size} steps: ${l.text}")
    }

    /** Takes up the job that was put aside last, from where it was. False when there is none. */
    fun unpark(): Boolean {
        val p = parked.removeLastOrNull() ?: return false; halt(); later.clear()
        p.picture?.let(Tara.album::hold); agent.worker.recall(p.memory); tellAside()
        state.value = p.live.copy(busy = true); val start = SystemClock.elapsedRealtimeNanos(); job = scope.launch { work(p.live.id, start) }
        android.util.Log.i("Tara", "Goes on with: ${p.live.text}"); return true
    }

    /**
     * The picture is to be different, or to go somewhere else. Only the steps that this touches are done again: a crown needs
     * no new selfie, and a new selfie keeps the crown. With [swap] a new place takes the one that was meant before.
     */
    private fun rework(new: List<Act>, swap: Boolean) {
        val l = state.value ?: return; val acts = l.acts.toMutableList(); var done = l.outcomes.size
        for (x in new) when (x) {
            is Act.Snap, is Act.Fetch -> { val i = acts.indexOfFirst { it is Act.Snap || it is Act.Fetch }; if (i >= 0) { acts[i] = x; done = minOf(done, i) } else { acts.add(0, x); done = 0 } }
            is Act.Edit -> { val i = (minOf(done, acts.size) until acts.size).firstOrNull { acts[it] is Act.Post || acts[it] is Act.Give || acts[it] is Act.Keep } ?: acts.size; acts.add(i, x); done = minOf(done, i) }
            is Act.Post, is Act.Give, Act.Keep -> { val i = acts.indexOfLast { it is Act.Post || it is Act.Give }; if (swap && i >= 0) { acts[i] = x; done = minOf(done, i) } else acts += x }
            else -> acts += x
        }
        // What is being done right now may stay as it is, unless something has to come before it.
        val same = done == l.outcomes.size && acts.getOrNull(done) == l.acts.getOrNull(done)
        if (same) { state.value = l.copy(acts = acts); return }
        pause.value = null; handsOn = false; synchronized(notes) { notes.clear() }; answer?.cancel(); answer = null; job?.cancel(); job = null
        state.value = l.copy(acts = acts, outcomes = l.outcomes.take(done), check = null, pick = null, asks = null, held = null, saying = null, words = null, busy = true)
        val start = SystemClock.elapsedRealtimeNanos(); job = scope.launch { work(l.id, start) }
    }

    /** Whoever was talked about last. "Send it to her" means that person. */
    fun someone(): String? = (state.value?.acts.orEmpty().reversed() + store.diary.value.takeLast(6).reversed().flatMap { it.acts.reversed() }).firstNotNullOfOrNull { a -> when (a) { is Act.Give -> a.who; is Act.Message -> a.who; is Act.Call -> a.who; is Act.Reply -> a.who; else -> null } }?.takeUnless { Names.plain(it) in setOf("him", "her", "them") }

    // ---- The picture at hand ----

    /** Whether "it" is the picture she holds, because that was the last thing anybody talked about. */
    val picturing: Boolean get() {
        if (Tara.album.fresh == null) return false
        fun about(acts: List<Act>) = acts.any { it is Act.Snap || it is Act.Fetch || it is Act.Edit || it is Act.Post || it is Act.Give || it is Act.Keep }
        val l = state.value; if (l != null) return about(l.acts) && (l.busy || now() - (l.id + l.ms) < 5 * 60_000)
        return store.diary.value.lastOrNull()?.let { about(it.acts) && now() - (it.at + it.ms) < 5 * 60_000 } == true
    }

    /** Whatever Android lets her open something from: her own page, or the screen access over other apps. */
    private fun at(): Context = Door.activity?.takeIf { Door.showing.value } ?: Hands.live ?: context

    private suspend fun snap(a: Act.Snap): Outcome {
        if (!dev.tara.app.PickActivity.allow(at(), android.Manifest.permission.CAMERA)) return a.needs(Need.CAMERA, "She takes the picture herself, and it stays on this phone until you say where it goes")
        saying(if (a.self) "Smile" else "Hold it steady")
        val s = dev.tara.app.SnapActivity.take(at(), a.self, a.after) ?: return Outcome(a, Status.STOPPED, "No picture taken", "The camera was closed")
        saying("Developing it")
        // A new picture keeps what was done to the one before it in the same job.
        val p = Tara.album.take(s.jpeg, s.turn, s.faces) ?: return a.no("The picture didn’t come out. Try again.")
        scope.launch { Tara.album.save(p) }
        return a.done(if (a.self) "Got your selfie" else "Got the photo", "It’s in your gallery")
    }

    private suspend fun fetch(a: Act.Fetch): Outcome {
        val may = if (android.os.Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_IMAGES" else android.Manifest.permission.READ_EXTERNAL_STORAGE
        // Whoever would rather not show her all photos picks this one themselves. The newest comes first there.
        val p = if (a.from != dev.tara.engine.Taken.CHOOSE && dev.tara.app.PickActivity.allow(at(), may)) Tara.album.last(a.from) ?: return a.no("There’s no ${if (a.from == dev.tara.engine.Taken.SCREENSHOT) "screenshot" else "photo"} on this phone yet.")
        else dev.tara.app.PickActivity.choose(at())?.let { Tara.album.open(it) } ?: return Outcome(a, Status.STOPPED, "No picture chosen", null)
        return a.done(if (a.from == dev.tara.engine.Taken.SCREENSHOT) "Your latest screenshot" else if (p.own) "Your picture" else "Your photo", null)
    }

    private suspend fun edit(a: Act.Edit): Outcome {
        val p = Tara.album.fresh ?: return a.no("There’s no picture at hand. Say “take a selfie” or “use my last photo” first.")
        val words = Tara.mind.value.weave.parts(a.how).firstNotNullOfOrNull { it[dev.tara.engine.Sort.TEXT] }
        dev.tara.engine.Touchup.read(a.how, p.dabs, words)?.let { r -> Tara.album.change(r.dabs); return a.done(r.said, null, Undo.Dabs(p.id, p.dabs)) }
        // Nothing she has in her box. FreeAI draws it, and it is stuck on like any other.
        if (store.prefs.value.link == null) return a.no("She can’t do that to a picture yet.")
        saying("Drawing it"); val art = agent.sticker(a.how) ?: return a.no("She can’t do that to a picture yet.")
        Tara.album.change(p.dabs + dev.tara.engine.Dab.Stick("drawing", dev.tara.engine.Place.RIGHT, 2.6f, art = art))
        return a.done("Drew it on", null, Undo.Dabs(p.id, p.dabs))
    }

    private suspend fun keepPicture(a: Act): Outcome { val p = Tara.album.fresh ?: return a.no("There’s no picture at hand."); if (p.own && p.dabs.isEmpty()) return a.done("Kept in your gallery", null); return if (Tara.album.save(p) != null) a.done("Saved to your gallery", "In the folder Tara") else a.no("The gallery didn’t take it.") }

    /** What was asked for while she was busy, in the order it was said. */
    private val later = ArrayDeque<Pair<Reading, By>>()
    private fun follow() { val (r, by) = later.removeFirstOrNull() ?: run {
        // What was to be done first is done, so she goes on with the rest by herself.
        if (parked.lastOrNull()?.back == true && state.value?.let { !it.busy && it.last?.status != Status.NEEDS } != false) scope.launch { delay(900); if (state.value?.busy != true && parked.lastOrNull()?.back == true) unpark() }; return }; scope.launch { delay(150); if (state.value?.busy == true) later.addFirst(r to by) else { val rest = later.map { it.first.text }; run(r, by); if (rest.isNotEmpty()) state.update { it?.copy(next = rest) } } } }

    /** Small things such as the torch or the time, without letting go of the work at hand. */
    private fun beside(r: Reading, by: By) {
        android.util.Log.i("Tara", "Alongside: ${r.text}"); val id = now(); aside(id, r)
        scope.launch {
            val outs = r.acts.map { a -> try { does(a, by) } catch (e: CancellationException) { throw e } catch (e: Exception) { a.no("That didn't work.") } }
            val o = outs.last(); step(o.big.replace('\n', ' ').take(60), o.status == Status.DONE || o.status == Status.SENT); phone.tick()
            finish(Live(id, r.text, r.acts, by, outcomes = outs, busy = false))
        }
    }

    private var early = "" to 0L
    /** Someone is still speaking, and it is clear already which app they mean. It opens while they finish the sentence. */
    fun eager(words: String) {
        val l = state.value; if (l?.busy == true || l?.check != null || l?.pick != null || l?.asks != null || l?.gap != null) return
        val t = SystemClock.elapsedRealtime()
        // "Take a selfie ...", and whatever comes after that, the camera is needed first.
        dev.tara.engine.Early.camera(words)?.let { self -> if (!dev.tara.app.SnapActivity.open && t - early.second > 5000 && context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) { early = "camera" to t; android.util.Log.i("Tara", "Opens the camera while they are still speaking: “$words”"); dev.tara.app.SnapActivity.ahead(at(), self) }; return }
        val app = Tara.mind.value.reader.early(words) ?: return
        if (early.first == app.id && t - early.second < 9000 || Hands.live?.front() == app.id) return
        early = app.id to t; android.util.Log.i("Tara", "Opens ${app.label} while they are still speaking: “$words”")
        scope.launch { runCatching { does(Act.Open(app.label, app.id), By.VOICE) } }
    }

    /** For tests: no quick rules at all inside apps, so FreeAI has to find its own way, as it would in an app nobody has ever seen. */
    @Volatile var bare = false

    fun begin(text: String, acts: List<Act>, by: By = By.YOU, why: String? = null, known: Boolean = false, faint: Boolean = false) {
        halt(); Hands.live?.let { if (it.cut) it.blind() }
        val start = SystemClock.elapsedRealtimeNanos()
        val (steps, need) = expand(acts)
        val id = now()
        if (before.isEmpty()) agent.worker.forgive()
        if ((by == By.YOU || by == By.VOICE) && why == null && !faint && acts.none { it is Act.Self }) last = Last(id, Mend.Wish(text, others, before + listOf(steps))); before = emptyList(); others = emptyList()
        // Only what she had offered, or what is about the same thing. Anything else is something new, and says nothing about those words.
        teach?.let { (t, at, offers) -> teach = null; if (now() - at < 90_000 && (Names.plain(text) in offers || Mend.about(t, text)) && (by == By.YOU || by == By.VOICE) && steps.none { it is Act.Ask || it is Act.Self } && need == null) store.learn(t, steps, mine = true) }
        if (need != null) { state.value = Live(id, text, acts, by, busy = false, gap = need, voice = by == By.VOICE); return }
        state.value = Live(id, text, steps, by, why ?: routineOf(acts), known = known, voice = by == By.VOICE, faint = faint)
        job = scope.launch { work(id, start) }
    }

    private fun routineOf(acts: List<Act>) = (acts.singleOrNull() as? Act.Run)?.let { name(it.routine) }

    /** Yes to "Look this up online?", by finger or by voice. */
    fun lookUp() { store.prefs.change { it.copy(online = true) }; resume() }
    /** Goes on from the step that needed permission, once it has been given. */
    fun resume() {
        val l = state.value ?: return
        if (l.busy || l.last?.status != Status.NEEDS) return
        halt()
        val start = SystemClock.elapsedRealtimeNanos()
        state.value = l.copy(outcomes = l.outcomes.dropLast(1), busy = true)
        job = scope.launch { work(l.id, start) }
    }

    /** Comes instead of a choice when the person says something new about the job. */
    object NEWS
    fun say(yes: Any?) { answer?.complete(yes) }
    /** Whether the words, spoken or typed, answer what she is waiting for: a yes or a no, or one of the things to choose from. */
    fun answered(text: String): Boolean {
        val l = state.value ?: return false
        if (l.check != null) Overheard.yes(text)?.let { say(it); return true }
        if (!l.busy && l.need == Need.ONLINE) when (Overheard.yes(text)) { true -> { lookUp(); return true }; false -> { dismiss(); return true }; null -> Unit }
        if (l.pick != null) { Overheard.choice(text, l.pick.options.map { it.title + " " + it.sub.orEmpty() })?.let { say(it); return true }; if (Overheard.yes(text) == false) { stop(); return true } }
        return false
    }
    fun dismiss() { later.clear(); halt(); state.value = null }

    private fun halt() {
        pause.value = null; handsOn = false; synchronized(notes) { notes.clear() }
        answer?.cancel(); answer = null
        job?.cancel(); job = null
        // Whatever was cut short is written down as stopped, with the finished part still undoable.
        state.value?.takeIf { it.busy && it.seems != null }?.let { l -> finish(l.copy(outcomes = l.outcomes + l.acts[l.step].done(l.seems!!, null), busy = false, check = null, pick = null, saying = null, words = null)); return }
        state.value?.takeIf { it.busy }?.let { l -> finish(l.copy(outcomes = l.outcomes + Outcome(l.acts[l.step], Status.STOPPED, l.words ?: "Stopped", if (l.words != null) "Stopped before the end" else null), busy = false, check = null, pick = null, saying = null, words = null)) }
    }

    fun stop() {
        // Her question "What did you mean?" is over with it, and what comes next is no answer to that.
        if (last?.asked == true) { last = null; teach = null }
        later.clear()
        if (state.value?.busy == true) { halt(); return }
        val ringing = clock.state.value.timers.firstOrNull { it.rang }
        if (ringing != null) { clock.stop(ringing.id); state.value = Live(now(), "Stop", listOf(Act.TimerControl(ClockOp.STOP)), outcomes = listOf(Act.TimerControl(ClockOp.STOP).done("Timer stopped", null)), busy = false); return }
        dismiss()
    }

    /** A routine's name becomes its steps. Quiet steps go first, so the app that opens last stays in front. */
    private fun expand(acts: List<Act>): Pair<List<Act>, Gap?> {
        val out = ArrayList<Act>()
        fun add(list: List<Act>, depth: Int): Gap? {
            for (a in list) {
                val r = (a as? Act.Run)?.let { store.routine(it.routine) }
                if (r == null || depth > 3) { out += a; continue }
                val steps = r.with(a.item) ?: return Gap("${r.name} with what?", listOfNotNull(r.sample?.let { dev.tara.engine.Choice(it, it) }), r.name)
                add(arrange(steps), depth + 1)?.let { return it }
                store.put(r.copy(runs = r.runs + 1, last = System.currentTimeMillis()))
            }
            return null
        }
        return add(acts, 0).let { out to it }
    }

    private fun arrange(acts: List<Act>): List<Act> = if (acts.any { it is Act.Wait || it.needsScreen }) acts else acts.sortedBy { if (it.care == Care.HANDOFF || it is Act.Open || it is Act.Camera || it is Act.Settings) 1 else 0 }

    // ---- The work ----

    /** [text] has most likely been said to the end. If only FreeAI can tell what to do about it, it may begin to think now. */
    fun ahead(text: String, faint: Boolean) {
        if (store.prefs.value.link == null || state.value?.busy == true || dev.tara.engine.About.SCREEN !in store.prefs.value.shares) return
        val f = front() ?: return; val r = Tara.read(text); val a = r.acts.singleOrNull()
        val s = Hands.live?.gaze?.now?.value; val fit = a?.let { Here.fit(it, text, f) }
        // "Press that search thing" names nothing that is written there, so it will end up with FreeAI as well.
        val lost = fit is Act.Tap && s != null && s.counted(fit.label) == null && s.find(fit.label) == dev.tara.engine.Found.None
        if (a == null || r.gap != null || r.learned || !lost && (fit !is Act.Job || fit.id != f.id)) return
        if (Here.closes(text) || !faint && (Here.sends(text) || Here.toChat(text) != null || Here.toPhrase(text) || Here.wipes(text)) || store.reflex(f.id, text) != null) return
        if (s != null && Here.direct(text, s, !faint) != null) return
        agent.worker.early(text, faint, scope)
    }

    /** What was said right before this. The same words twice in a row mean that the first time didn't help. */
    private var prior: String? = null
    private var lastWords: String? = null
    /** What was just learnt or used, and when. A "no, not that" right after it means it was wrong. */
    private var recent: Pair<dev.tara.engine.Reflex, Long>? = null
    fun reflect(r: dev.tara.engine.Reflex) { if (agent.secret.value) return; store.reflect(r); recent = r to SystemClock.elapsedRealtime() }

    /** The app someone is looking at, if it is one their words could be about. */
    fun front(): dev.tara.engine.Front? {
        val h = Hands.live ?: return null
        if (Door.showing.value && Door.activity is dev.tara.app.MainActivity) return null
        val id = h.front() ?: return null
        return if (h.home(id) || id == context.packageName || id == "com.android.systemui") null else dev.tara.engine.Front(Tara.apps.label(id), id)
    }

    /** The last few things that were asked and what came of them, for words like "again", "the other one" or "bigger". */
    fun lately(now: Long): List<String> = (store.diary.value + hushed).filter { it.id != now && System.currentTimeMillis() - it.at < 3 * 60_000 }.sortedBy { it.at }.takeLast(3).map { e -> "they said \"${e.text.take(80)}\" and you did: ${e.outcomes.lastOrNull()?.big?.replace('\n', ' ')?.take(80) ?: "nothing"}${if (e.id in wrong) ", which was wrong" else ""}" }

    private suspend fun work(id: Long, start: Long) {
        var asked = false
        while (true) {
            val l = state.value?.takeIf { it.id == id } ?: return
            if (l.outcomes.size >= l.acts.size) break
            val at = l.outcomes.size
            var a = l.acts[at]
            val own = (l.by == By.YOU || l.by == By.VOICE) && l.why == null && !l.known && (a as? Act.Job)?.let { it.show || it.roam || it.among.isNotEmpty() } != true
            val words = if (l.acts.size == 1) l.text else dev.tara.engine.Say.line(a)
            // With an app open, "the first video" is on the screen and not the name of a song.
            // Words for the person whose chat is open come before anything that could be pressed there.
            val talk = if (own && l.acts.size == 1 && !l.here && state.value?.here != true && state.value?.faint != true) try { conversing(Act.Ask(l.text), l.text) } catch (e: CancellationException) { throw e } catch (e: Exception) { android.util.Log.w("Tara", "Couldn't tell what is open", e); null } else null
            if (own && bare && !l.here && state.value?.here != true && a !is Act.Job) front()?.let { f -> a = Act.Job(words, f.label, f.id); mine(id) { it.copy(acts = it.acts.take(at) + a + it.acts.drop(at + 1), here = true) } }
            else if (own && !bare && talk == null) front()?.let { f ->
                var fit = Here.fit(a, words, f)
                // In a feed of short videos "next one" is a push with the finger, not a button and not a song.
                if (l.acts.size == 1 && fit !is Act.Scroll) Here.clip(words)?.let { way -> if (Hands.live?.see()?.scene?.clips == true) { fit = Act.Scroll(way); clear() } }
                // Words that are simply written on a button need nobody to think about them.
                if (fit is Act.Job && l.acts.size == 1 && !l.here && state.value?.here != true) Hands.live?.see()?.scene?.let { s -> Here.direct(words, s, state.value?.faint != true) }?.let { fit = Act.Tap(it); clear() }
                // In the phone's settings, "go to battery" is a page that Android opens directly.
                if (fit is Act.Job && f.id == "com.android.settings" && l.acts.size == 1) Regex("^(?:(?:please|now|ok|okay|can you|just) )*(?:go to|open|show|show me|take me to|find) (?:the |my )?(.{3,30}?)(?: (?:settings|page|section|option|menu|please))*$").find(Names.plain(words))?.groupValues?.get(1)?.let { q -> (Tara.read("open $q settings").takeIf { it.sure && it.gap == null }?.acts?.singleOrNull() as? Act.Settings)?.let { fit = it; clear() } }
                // With a "Home" tab in the app, "go to the home tab" is that one.
                if (fit is Act.Press && (fit as Act.Press).key == dev.tara.engine.Key.HOME && l.acts.size == 1 && Regex("\\b(?:tab|page)\\b").containsMatchIn(Names.plain(words)) && "close" !in words) Hands.live?.see()?.scene?.let { s -> s.nodes.filter { n -> s.visible(n) && s.touchable(n).clickable && Regex("(?i)^home(?:,.*)?$").matches(s.name(n).trim()) && n.box.y > s.height * 3 / 4 }.maxByOrNull { it.box.y }?.let { fit = Act.Tap(s.name(it)); clear() } }
                // Words about playing or moving, and a board in sight: she looks before she thinks of buttons.
                if (l.acts.size == 1 && !l.here && state.value?.here != true && Here.plays(words) && !(fit is Act.Game && (fit as Act.Game).hint) && (agent.board() || !Here.oneMove(words) && agent.chessy())) { android.util.Log.i("Tara", "This is a game of chess"); fit = Act.Game("Chess", f.id, move = words.takeIf { Here.oneMove(it) }); clear() }
                // "Play" with a Play button in sight is that button, and no song.
                if (fit is Act.Media && l.acts.size == 1 && !l.here && state.value?.here != true && !Here.tune(words) && !Tara.phone.sounding) Hands.live?.see()?.scene?.let { s -> Here.direct(words, s)?.let { fit = Act.Tap(it); clear() } }
                // "Play the second one" is counted on the page, whatever word it begins with.
                if (fit is Act.Job && l.acts.size == 1 && !l.here && state.value?.here != true) Here.nth(words)?.let { n -> if (Hands.live?.see()?.scene?.find(n) is dev.tara.engine.Found.One) { fit = Act.Tap(n); clear() } }
                if (fit is Act.Job && l.acts.size == 1 && !l.here && state.value?.here != true) dev.tara.engine.Inside.find(words, Tara.apps::installed, f.id)?.let { fit = Act.Link(it); clear() }
                // The same words led somewhere in this app before. If that is on the screen now, there is nothing to think about.
                if ((fit is Act.Job || fit is Act.Tap && a is Act.Tap) && l.acts.size == 1 && !l.here && state.value?.here != true) store.reflex(f.id, words)?.takeUnless { x -> (x.words == prior).also { if (it) store.unreflect(x) } }?.let { x ->
                    val hit = x.does ?: Hands.live?.see()?.scene?.let { s -> x.find(s)?.let { n -> Act.Touch(dev.tara.engine.SkillStep(dev.tara.engine.Does.TAP, f.id, Names.short(s.name(n)), s.mark(n))) } }
                    if (hit != null) { android.util.Log.i("Tara", "Known from before: ${x.words}"); fit = hit; clear(); recent = x to SystemClock.elapsedRealtime(); store.reflexes.change { l -> l.map { if (it === x) it.copy(used = it.used + 1) else it } } }
                }
                if (l.acts.size == 1 && !l.here && state.value?.here != true && Here.closes(words)) { fit = Hands.live?.see()?.scene?.let(Here::closer)?.let { Act.Tap(it) } ?: Act.Press(dev.tara.engine.Key.BACK); clear() }
                if (fit != a) { a = fit; mine(id) { it.copy(acts = it.acts.take(at) + fit + it.acts.drop(at + 1), here = true) } } }
            // Every app is searched the same way: the box or the magnifier, the words, enter. Only where that fails somebody has to think.
            val found = ((a as? Act.Job)?.or as? Act.Search)?.takeIf { own && !bare && talk == null && l.acts.size == 1 && l.outcomes.isEmpty() }?.let { s -> clear(); saying("Searching for ${s.query.take(30)}"); try { Hands.live?.lookUp(a, s.query)?.takeIf { it.status == Status.DONE } } catch (e: CancellationException) { throw e } catch (e: Exception) { null } }
            val typed = if (found == null && own && !bare && talk == null && l.acts.size == 1 && l.outcomes.isEmpty() && (a is Act.Job || a is Act.Tap || a is Act.Answer || a is Act.Ask)) Hands.live?.let { h -> h.see()?.let { look -> dev.tara.engine.Keypad.press(words, look.scene)?.let { k -> clear(); h.keys(a, look, k) } } } else null
            val r = if (talk != null) Reply.Ends(talk) else if (found != null) Reply.Ends(found) else if (typed != null) Reply.Ends(typed) else try { when (a) { is Act.Ask -> agent.answer(a); is Act.Job -> agent.job(a); is Act.Game -> agent.game(a); else -> Reply.Ends(does(a, l.by)) } } catch (e: CancellationException) { throw e } catch (e: Exception) { android.util.Log.w("Tara", "A step failed", e); Reply.Ends(a.no("Something unexpected went wrong: ${e.javaClass.simpleName}.")) }
            val o = when (r) {
                Reply.Nothing -> { state.update { if (it?.id == id) null else it }; return }
                is Reply.Asks -> { mine(id) { it.copy(busy = false, gap = r.gap, saying = null, words = null) }; return }
                is Reply.Do -> {
                    // What the model chose takes the place of the question, and runs like anything else.
                    val (steps, gap) = expand(r.acts)
                    if (gap != null) { mine(id) { it.copy(busy = false, gap = gap, saying = null, words = null) }; return }
                    val odd = steps.firstOrNull { dev.tara.engine.Guard.surprising(it, l.text) }
                    if (odd != null && !confirm(Check(odd, "${dev.tara.engine.Say.plan(odd).big}?", "That's how ${agent.helper} understood “${l.text}”.", "Yes"))) { mine(id) { x -> x.copy(outcomes = x.outcomes + stopped(a), saying = null, words = null) }; break }
                    mine(id) { it.copy(acts = it.acts.take(at) + steps + it.acts.drop(at + 1), by = By.MODEL, saying = null, words = null) }
                    continue
                }
                is Reply.Ends -> r.outcome
            }
            // What didn't work by itself gets a proper look: FreeAI sees the same words and the screen, and finds another way.
            val lost = o.status == Status.FAILED || o.status == Status.NEEDS && o.need == null && o.rows.isNotEmpty()
            // An app that isn't there was most likely meant to be something else. FreeAI knows what was said before, and what there is.
            if (own && o.status == Status.FAILED && a is Act.Open && a.id == null && !asked && front() == null && store.prefs.value.link != null) {
                asked = true; mine(id) { it.copy(acts = it.acts.take(at) + Act.Ask(words) + it.acts.drop(at + 1), saying = null) }; continue
            }
            val spot = if (own && lost && (Here.deserves(a) || a is Act.Touch) && store.prefs.value.link != null) front() else null
            if (spot != null) {
                android.util.Log.i("Tara", "${o.big} ${o.small.orEmpty()} Taking a proper look")
                mine(id) { it.copy(acts = it.acts.take(at) + Act.Job(words, spot.label, spot.id) + it.acts.drop(at + 1), here = true, saying = "Taking a closer look") }
                continue
            }
            if (l.known && a is Act.Touch && o.status == Status.FAILED && store.prefs.value.link != null) {
                // The app has changed too much for the remembered steps. FreeAI looks at it afresh.
                store.unlearn(l.text)
                mine(id) { it.copy(acts = listOf(Act.Ask(l.text)), outcomes = emptyList(), known = false, saying = "This app has changed. Working it out again") }
                continue
            }
            mine(id) { x -> x.copy(outcomes = x.outcomes + o, check = null, pick = null, saying = null, words = null) }
            if (r is Reply.Ends && r.lesson.isNotEmpty() && !agent.secret.value && !l.here && state.value?.here != true && l.acts.size == 1 && l.by != By.TRIGGER && teachable(l.text)) store.learn(l.text, r.lesson)
            if (o.status == Status.NEEDS || o.status == Status.STOPPED) break
            // One thing that doesn't work is no reason to leave out the others, unless they build on it.
            if (o.status == Status.FAILED) { val now = state.value?.takeIf { it.id == id } ?: break; val rest = now.acts.drop(now.outcomes.size); if (rest.isEmpty() || rest.any { it.leansOn(a) }) break }
            // Opening two apps in the same breath makes Android drop the first.
            if (l.outcomes.size + 1 < l.acts.size && o.status == Status.SENT) delay(650)
        }
        val ms = ((SystemClock.elapsedRealtimeNanos() - start) / 1_000_000).toInt()
        handsOn = false
        // What went wrong on the way is said at the end as well, or nobody would know.
        mine(id) { x -> val bad = x.outcomes.dropLast(1).filter { it.status == Status.FAILED }; val end = x.outcomes.lastOrNull(); if (bad.isEmpty() || end == null || end.status != Status.DONE && end.status != Status.SENT) x else x.copy(outcomes = x.outcomes.dropLast(1) + end.copy(small = listOfNotNull(end.small, bad.joinToString(" ") { "Not done: ${Say.plan(it.act, name = ::name).big}. ${it.small ?: it.big}" }).joinToString(". "))) }
        mine(id) { it.copy(busy = false, ms = ms, held = null, plan = null) }
        state.value?.takeIf { it.id == id }?.let(::finish)
        follow()
    }

    private fun mine(id: Long, f: (Live) -> Live) = state.update { if (it?.id == id) f(it) else it }

    /** A question wants a fresh answer every time. Only things to do are worth remembering. */
    private fun teachable(text: String) = !text.trim().endsWith("?") && !Regex("""^(what|whats|what's|who|when|where|which|why|how|is|are|do|does|did|can|could|find|check|tell|read|show|look|kya|kab|kaun|kitna|kaise)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text.trim())
    /** Things that mean the same whenever they are asked for, unlike "in an hour" or "tomorrow". */
    private fun timeless(a: Act): Boolean = a is Act.Torch || a is Act.Brightness || a is Act.ScreenTimeout || a is Act.Volume || a is Act.Mute || a is Act.Ringer || a is Act.Quiet || a is Act.Media || a is Act.Play || a is Act.Toggle || a is Act.Open || a is Act.Settings || a is Act.Camera

    private fun finish(l: Live) {
        state.update { if (it?.id == l.id) l else it }
        if (l.outcomes.isEmpty() || l.acts.all { it is Act.Self || it is Act.Tell && it.fact == dev.tara.engine.Fact.DEEDS }) return
        // A step that only waits for permission isn't something that happened.
        if (l.outcomes.size == 1 && l.last?.status == Status.NEEDS) return
        trial?.let { (t, a) -> if (l.text == t && l.acts == a) { trial = null; if (l.outcomes.size == a.size && l.outcomes.all { it.status == Status.DONE || it.status == Status.SENT }) scope.launch { delay(25_000); if (l.id !in wrong) store.learn(t, a, mine = true) } } }
        val e = Entry(l.id, l.id, l.text, l.acts, l.outcomes.map(::discreet), l.by, l.ms, l.why, l.away, l.steps.map { (if (it.ok) "" else "!") + it.text })
        // In a private conversation nothing is written down. It can still be undone while Tara is open.
        if (agent.secret.value) { hushed += e; while (hushed.size > 30) hushed.removeFirst(); return }
        if (l.by == By.MODEL && l.outcomes.size == l.acts.size && l.outcomes.all { it.status == Status.DONE || it.status == Status.SENT } && l.acts.all(::timeless) && !l.text.trim().endsWith("?")) store.learn(l.text, l.acts)
        store.log(e)
        dev.tara.app.phone.Widget.refresh(context)
    }

    /** What was done in a private conversation. It lives in memory only. */
    private val hushed = ArrayDeque<Entry>()
    /** The private conversation is over: its drawings go, and so does the memory of what was done. */
    fun unveil() { hushed.forEach { e -> e.outcomes.forEach { o -> o.art?.let(store::dropArt) } }; hushed.clear() }

    /** One-time codes and what was on the clipboard stay out of the diary. */
    private fun discreet(o: Outcome): Outcome = when {
        o.act == Act.CopyCode && o.status == Status.DONE -> o.copy(big = "Code copied", undo = null)
        o.undo is Undo.Clip -> o.copy(undo = null)
        else -> o
    }

    /** Marks work that runs by itself, when there is no one to ask. */
    private object Alone : AbstractCoroutineContextElement(Key) { object Key : CoroutineContext.Key<Alone> }
    suspend fun unattended() = currentCoroutineContext()[Alone.Key] != null

    suspend fun ask(c: Check? = null, p: Pick? = null): Any? {
        if (unattended()) return null
        val d = CompletableDeferred<Any?>()
        answer = d
        state.update { it?.copy(check = c, pick = p) }
        Hands.live?.takeIf { !Door.showing.value }?.buddy?.ask(c, p)
        try { return d.await() } finally { answer = null; state.update { it?.copy(check = null, pick = null) }; Hands.live?.buddy?.asked() }
    }

    /** Something went out to a model while this was being done. */
    fun went() = state.update { if (it?.busy == true && !it.away) it.copy(away = true) else it }
    /** The words were for her after all. */
    fun clear() = state.update { if (it?.faint == true) it.copy(faint = false) else it }
    /** It looks done. From here on the check is her business, and new words don't have to wait for it. */
    fun seems(text: String?) = state.update { if (it?.busy == true) it.copy(seems = text) else it }
    fun saying(text: String?) = state.update { if (it?.busy == true) it.copy(saying = text) else it }
    fun plan(text: String?) = state.update { if (it?.busy == true && !text.isNullOrBlank()) it.copy(plan = text.trim().replaceFirstChar(Char::uppercase)) else it }
    fun step(text: String, ok: Boolean) = state.update { if (it?.busy == true) it.copy(steps = (it.steps + Step(text, ok, (now() - it.id).toInt())).takeLast(80)) else it }

    // ---- Sharing the phone ----

    /** True while Tara has her hands in another app. */
    @Volatile var handsOn = false
    private val pause = MutableStateFlow<String?>(null)
    private val notes = ArrayList<String>()
    /** What the person said since the last look, such as "no, the blue one". */
    fun heard(): List<String> = synchronized(notes) { notes.toList().also { notes.clear() } }
    /** Something was said that the work at hand doesn't know yet. */
    val noted: Boolean get() = synchronized(notes) { notes.isNotEmpty() }

    /** Called between steps. Waits here for as long as the person has the phone. */
    suspend fun breathe() {
        if (pause.value == null) {
            if (!handsOn || !Door.showing.value || unattended()) return
            // They opened Tara to see how it's going, or to add something. Her own page would be in the way of the work.
            hold("Paused while you look"); var clear = 0
            while (pause.value != null) { delay(150); if (Door.showing.value) clear = 0 else if (++clear >= 3) goOn() }
        } else pause.first { it == null }
        if (handsOn) Door.stepAside()
        Hands.live?.settle(220, 2000)
    }
    fun hold(why: String) { if (state.value?.busy == true) { pause.value = why; state.update { it?.copy(held = why) } } }
    fun goOn() { pause.value = null; state.update { it?.copy(held = null) } }
    /** The person touched the screen. Their hands come first, always. */
    fun touched() { val l = state.value ?: return; if (l.busy && (l.acts.getOrNull(l.step) as? Act.Scroll)?.steady == true) { stop(); return }; if (handsOn && l.busy && pause.value == null && l.check == null && l.pick == null && l.asks == null) hold("You have the phone") }

    /** Leaves a private part to the person and goes on by itself once they are [through]. False if that never happens. */
    suspend fun handOver(why: String, through: suspend () -> Boolean): Boolean {
        if (unattended()) return false
        hold(why)
        val end = SystemClock.elapsedRealtime() + 5 * 60_000; var clear = 0
        while (pause.value != null) {
            delay(400)
            if (through()) { if (++clear >= 2) goOn() } else clear = 0
            if (SystemClock.elapsedRealtime() > end) { goOn(); return false }
        }
        return true
    }

    /** Asks something in the middle of a job and waits for the words. */
    suspend fun inquire(question: String): String? {
        if (unattended()) return null
        val d = CompletableDeferred<Any?>()
        answer = d
        state.update { it?.copy(asks = question) }
        Hands.live?.buddy?.refresh()
        try { return (d.await() as? String)?.takeIf { it.isNotBlank() } } finally { answer = null; state.update { it?.copy(asks = null) } }
    }

    /** What Tara was asked to look out for has happened. */
    /** A message that is open right now looks like a trick. The star says so at once, because the next tap may be the one on its link. */
    fun warn(v: dev.tara.engine.Bait.Verdict) {
        if (state.value?.busy == true) return; phone.buzz()
        state.value = Live(now(), "The message on the screen", listOf(Act.Trust), By.TRIGGER, outcomes = listOf(careful(Act.Trust, v)), busy = false)
    }
    private fun careful(a: Act, v: dev.tara.engine.Bait.Verdict) = a.done("Careful. ${v.kind}", v.advice).copy(rows = v.why.map { dev.tara.app.data.Row(it.replaceFirstChar(Char::uppercase), "") })

    fun spotted(l: dev.tara.app.phone.Lookout) {
        val say = l.what.trim('“', '”', ' ').replaceFirstChar(Char::uppercase)
        phone.buzz()
        if (l.acts.isNotEmpty()) { scope.launch { alone(l.acts, say) }; return }
        post.note(post.slot(now()), say, "You asked Tara to tell you.")
        if (state.value?.busy != true) state.value = Live(now(), say, listOf(Act.Watch(l.what)), outcomes = listOf(Act.Watch(l.what).done(say, "Just now")), busy = false)
    }
    /** Shows an answer while it is still being written. */
    fun words(text: String?) = state.update { if (it?.busy == true) it.copy(words = text) else it }
    fun art(s: List<dev.tara.engine.Stroke>) = state.update { if (it?.busy == true) it.copy(art = s) else it }
    /** The latest drawing, which "add a hat" is about. */
    fun lastArt(): String? = state.value?.outcomes?.lastOrNull { it.art != null }?.art ?: store.diary.value.takeLast(20).asReversed().firstNotNullOfOrNull { e -> e.outcomes.firstNotNullOfOrNull { it.art } }
    suspend fun confirm(c: Check): Boolean = ask(c) == true

    /** A bill, a timetable, an invitation: she reads it on the phone, shows what she found, and sets nothing more than one reminder without a yes. */
    private suspend fun leaflet(a: Act.Leaflet): Outcome {
        val now = LocalDateTime.now(); val wish = Leaflet.asked(a.ask, now) ?: Leaflet.after(a.ask, now) ?: Leaflet.Ask(false, false, false, null, null)
        saying("Reading it"); val lines = Tara.papers.lines(a.ask) ?: return if (Tara.papers.why == dev.tara.app.phone.Papers.HANDS) a.needs(Need.HANDS, "She has to see the page for this") else a.no(Tara.papers.why)
        val s = Leaflet.read(lines, now); val told = Leaflet.tell(s); android.util.Log.i("Tara", "A paper: ${s.kind}, ${s.items.size} things on it")
        if (s.items.isEmpty()) return a.no("She found no day on it that something happens on.")
        fun rows() = told.take(24).map { (big, small) -> Row(big, small) }
        val one = told.size == 1
        if (!wish.alarm && !wish.calendar && !wish.remind) return a.done(told[0].first + if (one) "" else " and ${told.size - 1} more", told[0].second + (s.from?.takeIf { one }?.let { ", from $it" } ?: "")).copy(rows = (if (one) emptyList() else rows()) + listOf(
            if (s.kind == Leaflet.Kind.BILL) Row("Remind me two days before", say = "remind me two days before this bill is due") else Row("Set alarms for it", say = "set alarms for this timetable"), Row("Put it in my calendar", say = "add this timetable to my calendar")))
        val plan = Leaflet.plan(s, wish, now); if (plan.isEmpty()) return a.done("Nothing left to set", "Everything on it is over already").copy(rows = rows())
        val what = if (wish.calendar) "in your calendar" else if (wish.alarm) "as alarms" else "as reminders"
        // One reminder can be taken back with one word. A whole list wants to be looked at first, because a misread date costs an exam.
        if (plan.size > 1 || wish.calendar) if (!confirm(Check(a, "${if (plan.size == 1) "Put this" else "Put these ${plan.size}"} $what?", (if (wish.calendar) told.map { "${it.first}: ${it.second}" } else plan.filterIsInstance<Act.Remind>().map { "${Say.moment(it.at, now).replaceFirstChar(Char::uppercase)}: ${it.text}" }).let { l -> l.take(9).joinToString("\n") + if (l.size > 9) "\nand ${l.size - 9} more" else "" }, "Yes, all right"))) return Outcome(a, Status.STOPPED, "Left as it was", "Nothing was set")
        if (wish.calendar) {
            if (!dev.tara.app.PickActivity.allow(context, android.Manifest.permission.WRITE_CALENDAR)) return a.needs(Need.CALENDAR, "Then she can write it down there")
            val items = s.items.filter { i -> plan.any { p -> (p as? Act.Event)?.at?.date == i.date?.toString() } }; val ids = errands.enter(items) { i -> if (s.kind == Leaflet.Kind.BILL) "Pay the ${i.what}${s.amount?.let { ", ${Leaflet.rupees(it)}" } ?: ""}" else i.what } ?: return a.no("Your calendar didn’t take it.")
            return a.done(if (ids.size == 1) "It’s in your calendar" else "${ids.size} days are in your calendar", told.first().let { "${it.first}, ${it.second}" }, Undo.DropEvents(ids)).copy(rows = if (one) emptyList() else rows())
        }
        val set = plan.filterIsInstance<Act.Remind>().map { r -> r to clock.later(r.text, r.at, ring = r.ring) }
        return a.done(if (set.size == 1) set[0].first.text else "${set.size} ${if (wish.alarm) "alarms" else "reminders"} are set", (if (wish.alarm) "Rings " else "Reminder ") + Say.moment(set[0].first.at, now), Undo.All(set.map { Undo.DropTask(it.second.id) })).copy(rows = if (set.size == 1) emptyList() else set.map { (r, _) -> Row(r.text, Say.moment(r.at, now).replaceFirstChar(Char::uppercase)) })
    }

    /** Runs one act. [by] is the model only when a model chose it, and then nothing irreversible is ever automatic. */
    suspend fun does(a: Act, by: By): Outcome = when (a) {
        is Act.Torch -> phone.torch(a)
        is Act.Brightness -> phone.brightness(a)
        is Act.ScreenTimeout -> phone.sleep(a)
        is Act.Volume -> phone.volume(a)
        is Act.Mute -> phone.mute(a)
        is Act.Ringer -> phone.ringer(a)
        is Act.Quiet -> phone.quiet(a)
        is Act.Media -> phone.media(a)
        is Act.Play -> errands.play(a)
        is Act.Tell -> if (a.fact == dev.tara.engine.Fact.DEEDS) deeds(a) else phone.tell(a)

        is Act.Timer -> clock.timer(a.seconds, a.label).let { t -> a.done(Say.span(a.seconds), "Rings at ${Say.time(Clockwork.local(t.ends).toLocalTime())}" + (if (post.allowed) "" else ". Allow notifications to hear it."), Undo.DropTimer(t.id)).let { if (post.allowed) it else it.copy(need = Need.POST) } }
        is Act.TimerControl -> timer(a)
        is Act.Stopwatch -> watch(a)
        is Act.Alarm -> errands.alarm(a)
        is Act.Alarms -> alarms(a)
        is Act.Remind -> clock.later(a.text, a.at, ring = a.ring).let { t -> a.done(a.text, (if (a.ring) "Rings " else "Reminder ") + Say.moment(a.at, LocalDateTime.now()), Undo.DropTask(t.id)).let { if (post.allowed) it else it.copy(small = it.small + ". Allow notifications to see it.", need = Need.POST) } }
        is Act.Event -> errands.event(a)
        is Act.Leaflet -> leaflet(a)
        is Act.Shots -> Tara.shots.find(a, ::saying)
        Act.Trust -> trust(a)
        is Act.Agenda -> errands.agenda(a)

        is Act.Call -> call(a)
        is Act.Message -> message(a)
        is Act.Mail -> errands.mail(a, a.who?.takeIf { "@" in it })
        is Act.Inbox -> if (a.op != InboxOp.CLEAR || !Notices.on) Notices.inbox(a) else Notices.all().size.let { n -> if (n == 0) Notices.inbox(a) else if (confirm(Check(a, "Clear $n notification${if (n == 1) "" else "s"}", "This can't be undone.", "Clear them"))) Notices.inbox(a) else stopped(a) }
        is Act.Reply -> reply(a)
        Act.CopyCode -> Notices.copyCode(a)
        is Act.Share -> errands.share(a)

        is Act.Directions -> errands.directions(a)
        is Act.Place -> errands.place(a)
        is Act.Weather -> web.weather(a)

        is Act.Open -> errands.open(a)
        is Act.AppInfo -> errands.info(a)
        is Act.Uninstall -> errands.uninstall(a)
        is Act.Search -> searched(a, errands.search(a))
        // What comes after it is done in the same browser.
        is Act.Link -> (state.value?.acts?.let { l -> l.getOrNull(l.indexOf(a) + 1) } as? Act.Job)?.id?.takeIf { it in dev.tara.engine.BROWSERS }.let { web -> errands.link(a, web).also { o -> if (web != null && o.status != Status.FAILED) lands(web, a.url) } }
        is Act.Settings -> errands.settings(a)
        is Act.Camera -> errands.camera(a)
        is Act.Snap -> snap(a)
        is Act.Fetch -> fetch(a)
        is Act.Edit -> edit(a)
        is Act.Post -> agent.herald.post(a)
        is Act.Give -> agent.herald.give(a)
        Act.Keep -> keepPicture(a)
        is Act.Toggle -> toggle(a)

        is Act.Press -> if (a.key == Key.HOME && Hands.live == null) { context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); a.done("Home screen", null) } else hands(a) { it.does(a) }
        is Act.Scroll -> hands(a) { h -> if (a.steady) roll(a, h) else h.does(a) }
        is Act.Tap, is Act.Type, is Act.Zoom, Act.ReadScreen, Act.Letters, is Act.Drag, is Act.Seek, is Act.Numbers -> hands(a) { it.does(a) }
        is Act.Point -> hands(a) { h -> agent.point(a, h) }
        is Act.Watch -> agent.lookout(a)
        is Act.Draw -> agent.draw(a)
        is Act.Job -> (agent.job(a) as? Reply.Ends)?.outcome ?: a.no("That needs you to be there.")
        is Act.Game -> (agent.game(a) as? Reply.Ends)?.outcome ?: a.no("That needs you to be there.")
        is Act.Compose -> agent.compose(a)
        is Act.Yours -> Outcome(a, Status.STOPPED, "That part is yours", a.why)
        is Act.Learn -> { val t = a.text.trim().trimEnd('.').replaceFirstChar(Char::uppercase); store.prefs.change { it.copy(know = (it.know - t + t).takeLast(30)) }; a.done("Tara keeps that in mind", t, Undo.Unknow(t)) }
        // Whoever set this up, sending, posting and deleting wait for a yes each time.
        is Act.Touch -> if ((a.step.does == Does.TAP || a.step.does == Does.HOLD) && Guard.isFinal(a.step.label) && !confirm(Check(Act.Tap(a.step.label), "Tap “${a.step.label}”?", "In ${Tara.apps.label(a.step.app)}", "Go ahead"))) stopped(a) else hands(a) { h -> val (o, healed) = h.touch(a); if (healed != null) heal(a.step.app, a, healed); o }

        is Act.Note -> note(a)
        is Act.Notes -> notes(a)
        is Act.Forget -> forget(a)
        is Act.Copy -> { val was = phone.clip(); phone.copy(a.text); a.done("Copied", a.text, Undo.Clip(was)) }
        is Act.Answer -> a.done(a.value, a.question)
        is Act.Convert -> web.convert(a)
        is Act.Translate -> errands.translate(a)
        is Act.Chance -> chance(a)

        is Act.Wait -> { delay(a.seconds * 1000); a.done("Waited ${Say.span(a.seconds)}", null) }
        is Act.Briefly -> briefly(a, by)
        is Act.Later -> if (a.acts.any { it.care == Care.ASK } && by == By.MODEL) a.no("A model can't schedule that.") else {
            foresee(a, a.acts)?.let { return it }
            val t = clock.later(Say.several(a.acts, name = ::name), a.at, a.acts)
            a.done(Say.several(a.acts, name = ::name), Say.moment(a.at, LocalDateTime.now()).replaceFirstChar(Char::uppercase) + provided(a.acts), Undo.DropTask(t.id))
        }
        is Act.Run -> a.no("That routine isn't here any more.")
        is Act.Teach -> hands(a) { h -> h.recorder.start(a.name); h.buddy.teach(); a.done("Show Tara", "Do it once, then press Done on the star") }
        is Act.Automate -> automate(a)
        is Act.Plans -> plans(a)
        is Act.Either -> either(a, by)
        is Act.Self -> { if (a.op == SelfOp.UNDO) undo(); a.done("Done", null) }
        is Act.Ask -> when (val r = agent.answer(a)) {
            is Reply.Ends -> r.outcome
            is Reply.Asks -> a.no("FreeAI needs to know something first: ${r.gap.ask}")
            Reply.Nothing -> stopped(a)
            // Nobody is watching, so only things that can be undone are carried out.
            is Reply.Do -> if (r.acts.any { it.care != Care.FREE || dev.tara.engine.Guard.surprising(it, a.text) }) a.no("That needs you to be there.") else { var o = a.no("Nothing to do."); for (x in r.acts) { o = does(x, By.MODEL); if (o.status == Status.FAILED) break }; o }
        }
        is Act.Rewrite -> agent.rewrite(a)
        is Act.Draft -> agent.draft(a)
    }

    /** An app may take the address of a search and do nothing with it. Then the words go in by hand. */
    private suspend fun searched(a: Act.Search, o: Outcome): Outcome {
        val h = Hands.live ?: return o; val id = errands.home(a.site)?.takeIf(Tara.apps::installed) ?: return o; if (o.status != Status.SENT) return o
        val want = Names.plain(a.query); val end = SystemClock.elapsedRealtime() + 3600; var since = 0L
        while (SystemClock.elapsedRealtime() < end) {
            delay(140); val s = h.see()?.scene ?: continue; if (s.app != id) { since = 0; continue }
            if (s.nodes.any { n -> s.visible(n) && Names.plain(n.text.take(200)).contains(want) }) return o.copy(status = Status.DONE)
            if (since == 0L) since = SystemClock.elapsedRealtime() else if (SystemClock.elapsedRealtime() - since > 2400) break
        }
        if (h.front() != id) return o
        android.util.Log.i("Tara", "${a.site.label} didn't search by its address, so by hand"); return h.lookUp(a, a.query).takeIf { it.status == Status.DONE } ?: o
    }

    private fun stopped(a: Act) = Outcome(a, Status.STOPPED, "Left as it was", null)

    /** Opens a conversation from before on the stage, ready to go on. */
    fun open(c: dev.tara.app.data.Chat) {
        val q = c.turns.lastOrNull { it.mine } ?: return; val said = c.turns.lastOrNull { !it.mine } ?: return
        halt(); agent.open(c); val a = Act.Ask(q.text)
        state.value = Live(now(), q.text, listOf(a), outcomes = listOf(a.done(said.text, "From ${Say.day(Clockwork.local(c.at).toLocalDate(), LocalDateTime.now().toLocalDate())}. Ask on to continue")), busy = false)
    }

    /** What Tara did lately and what made her do it. */
    private fun deeds(a: Act.Tell): Outcome {
        fun why(e: Entry) = when (e.by) { By.TRIGGER -> e.why ?: "It ran by itself"; By.MODEL -> "You asked “${e.text}”, and ${Tara.talk.name} chose this"; By.VOICE -> "You said “${e.text}”"; else -> if (e.why != null) "Part of ${e.why}" else "You asked “${e.text}”" }
        val all = store.diary.value.filter { e -> e.acts.none { it is Act.Tell || it is Act.Self } }.takeLast(10).reversed()
        val e = all.firstOrNull() ?: return a.done("Nothing yet", "Tara hasn't done anything so far")
        fun what(e: Entry): String {
            val a1 = e.acts.first(); val o = e.outcomes.lastOrNull(); val plan = if (e.acts.size > 1) Say.several(e.acts, name = ::name) else Say.plan(a1, name = ::name).big
            return when { e.status == Status.FAILED || e.status == Status.STOPPED -> "$plan, which ${if (e.status == Status.STOPPED) "was stopped" else "didn't work"}"; e.status == Status.UNDONE -> "$plan, and put it back"; a1 is Act.Ask -> "Answered a question"; e.acts.size > 1 -> plan; else -> o?.big?.lineSequence()?.first()?.takeIf { it.length < 70 } ?: plan }
        }
        return a.done(what(e), why(e)).copy(rows = all.drop(1).map { Row(what(it), "${Say.time(Clockwork.local(it.at).toLocalTime())}. ${why(it)}") })
    }

    private suspend fun hands(a: Act, f: suspend (Hands) -> Outcome): Outcome {
        val h = Hands.ready() ?: return a.needs(Need.HANDS, "Tara needs screen access to press things for you")
        if (a.needsScreen || a is Act.Teach) Door.stepAside()
        return f(h)
    }

    /** The page moves by itself, for reading along, until someone says stop or touches it. */
    private suspend fun roll(a: Act.Scroll, h: Hands): Outcome {
        handsOn = true; saying("Scrolling. Say stop, faster or slower"); val end = SystemClock.elapsedRealtime() + 10 * 60_000; var n = 0; var still = 0
        while (SystemClock.elapsedRealtime() < end && still < 2) {
            breathe(); val o = h.closely { h.scroll(a, a.way, if (a.pace < 0) 0 else 1, a.pace) }
            if (o.status == Status.DONE) { n++; still = 0 } else still++
            delay(if (a.pace > 0) 450 else if (a.pace < 0) 2600 else 1700)
        }
        return a.done(if (n == 0) "Nothing moved" else "The page ends here", null)
    }

    private suspend fun toggle(a: Act.Toggle): Outcome {
        if (a.what == Radio.AUTO_ROTATE && phone.canWrite) return phone.rotate(a)
        val h = Hands.ready() ?: return if (a.what == Radio.AUTO_ROTATE) phone.rotate(a) else a.needs(Need.HANDS, "Android has no way for apps to switch ${a.what.label} directly, so Tara presses the switch for you")
        return h.flip(a)
    }

    // ---- People ----

    /** Works out who is meant. Null means the person changed their mind. */
    private suspend fun who(a: Act, said: String): Any? {
        val digits = said.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (digits.length >= 3 && said.none { it.isLetter() }) return said to digits
        val named = said.replaceFirstChar(Char::uppercase)
        if (!people.allowed) return a.needs(Need.CONTACTS, "Tara looks $named up on this phone and nowhere else")
        people.ready()
        val hits = people.find(said)
        if (hits.isEmpty()) return a.no("No one called $named is in your contacts.")
        val options = hits.flatMap { p -> p.numbers.map { p.name to it } }
        if (options.size == 1) return options[0]
        val i = ask(p = Pick(if (hits.size > 1) "Which $named?" else "Which number?", options.map { (n, t) -> Row(n, t) })) as? Int ?: return stopped(a)
        return options.getOrNull(i) ?: stopped(a)
    }

    private suspend fun call(a: Act.Call): Outcome {
        val w = who(a, a.who); if (w is Outcome) return w
        val (n, t) = (w as Pair<*, *>).let { it.first as String to it.second as String }
        if (errands.callsDirectly && !confirm(Check(a, "Call $n", t, "Call"))) return stopped(a)
        return errands.call(a, n, t)
    }

    private suspend fun message(a: Act.Message): Outcome {
        val said = a.who ?: return errands.message(a, null, null)
        // Someone who has Asha's conversation open and says "tell Asha…" means that conversation.
        val spoken = state.value?.voice == true
        val text = a.text?.let { t -> if (t == dev.tara.engine.WHERE_I_AM) { saying("Finding out where you are"); if (!dev.tara.app.PickActivity.allow(at(), android.Manifest.permission.ACCESS_FINE_LOCATION)) return a.needs(Need.PLACE, "So she can send where you are"); "I’m here: " + (web.spot() ?: return a.no("The phone doesn’t know where it is right now. Is location switched on?")) } else if (spoken) Say.neat(t) else t }
        if (text != null && a.via == Channel.SMS && !unattended() && !(Door.showing.value && Door.activity is dev.tara.app.MainActivity))
            agent.worker.chat(said)?.let { c -> return if (!store.prefs.value.sendAsk || confirm(Check(a, "Send this to ${c.name}?", "“$text”", "Send it"))) agent.worker.send(a, c, text) else stopped(a) }
        val w = who(a, said); if (w is Outcome) return w
        val (n, t) = (w as Pair<*, *>).let { it.first as String to it.second as String }
        if (unattended() || Hands.live == null) return errands.message(a, n, t)
        val say = text ?: inquire("What should it say?")?.takeIf { it.isNotBlank() }?.let { if (spoken) Say.neat(it) else it } ?: return stopped(a)
        val whole = a.copy(who = n, text = say)
        if (store.prefs.value.sendAsk && !confirm(Check(whole, "Send this to $n?", "“$say”" + if (a.via == Channel.SMS) "" else ", on ${a.via.label}", "Send it", edit = "text $n saying $say"))) return stopped(a)
        // One yes is enough: the conversation opens, the words go in, and they are sent.
        saying("Opening the conversation"); handsOn = true
        val o = errands.message(whole, n, t); if (o.status != Status.SENT) return o
        saying("Sending"); return agent.worker.post(whole, errands.messenger(a.via), n, t, say) ?: o
    }

    /** Words for the person whose conversation is open right now. Null when this is about something else, or nothing of the kind is open. */
    private suspend fun conversing(a: Act, words: String): Outcome? {
        if (front() == null) return null
        if (Here.wipes(words)) {
            val h = Hands.live ?: return null; val p = h.pad()
            if (p != null && p.text.isNotBlank() && p.no == null) return h.write(a, p, "").let { o -> if (o.status == Status.FAILED) o else a.done("The box is empty again", Tara.apps.label(p.app), Undo.Text(p.app, p.text, "")) }
            return if (h.writing && h.rewrite(a, "")) a.done("The box is empty again", null) else null
        }
        val push = Here.sends(words); val phrase = Here.toPhrase(words); val said = if (push) null else Here.toChat(words)
        if (!push && !phrase && said == null) return null
        val c = agent.worker.chat(null) ?: return null
        val draft = c.field?.text?.trim()?.takeIf { it.isNotEmpty() && it != c.field.hint.trim() }
        // They see the words in the box and say "send", so there is nothing left to ask.
        if (push && draft != null) { saying("Sending"); handsOn = true; return agent.worker.send(a, c, draft, there = true) }
        val text = if (phrase && !push) agent.phrase(words, c.name) ?: return null else (said?.takeIf { it.isNotBlank() } ?: inquire("What should it say?")?.takeIf { it.isNotBlank() } ?: return stopped(a)).let { dev.tara.engine.Emoji.of(it) ?: if (state.value?.voice == true) Say.neat(it) else it }
        if (store.prefs.value.sendAsk && !confirm(Check(Act.Message(c.name, text), "Send this to ${c.name}?", "“$text”", "Send it"))) return stopped(a)
        saying("Sending"); handsOn = true
        return agent.worker.send(a, agent.worker.chat(null) ?: c, text)
    }

    private suspend fun reply(a: Act.Reply): Outcome {
        val n = if (Notices.on) Notices.target(a.who) else null
        // In a conversation that is open, "reply that…" is about that one, unless a notification from someone else was named.
        val c = if (unattended() || a.who != null && n != null) null else agent.worker.chat(a.who)
        if (c != null) return if (confirm(Check(a, "Reply to ${c.name}", "“${a.text}”", "Send it"))) agent.worker.send(a, c, a.text) else stopped(a)
        if (n == null) return Notices.reply(a)
        return if (confirm(Check(a, "Reply to ${n.title}", "“${a.text}”, in ${n.app}", "Send it"))) Notices.reply(a) else stopped(a)
    }

    // ---- Clocks ----

    private fun timer(a: Act.TimerControl): Outcome {
        val t = clock.current(paused = when (a.op) { ClockOp.RESUME -> true; ClockOp.PAUSE -> false; else -> null }) ?: return a.no(if (clock.state.value.timers.isEmpty()) "No timer is running." else if (a.op == ClockOp.PAUSE) "The timer is already paused." else "The timer isn't paused.")
        val was = Undo.PutTimers(clock.state.value.timers)
        fun left() = clock.find(t.id)?.let { Say.clock(it.remaining(System.currentTimeMillis()) / 1000) + " left" }
        return when (a.op) {
            ClockOp.PAUSE -> { clock.pause(t.id); a.done("Timer paused", left(), Undo.Replay(listOf(Act.TimerControl(ClockOp.RESUME)))) }
            ClockOp.RESUME, ClockOp.START -> { clock.resume(t.id); a.done("Timer running", left(), Undo.Replay(listOf(Act.TimerControl(ClockOp.PAUSE)))) }
            ClockOp.STOP -> { clock.stop(t.id); a.done(if (t.rang) "Timer stopped" else "Timer cancelled", t.label, if (t.rang) null else was) }
            ClockOp.ADD, ClockOp.SNOOZE -> { clock.add(t.id, a.seconds.takeIf { it != 0L } ?: 60); a.done("${Say.span(a.seconds.takeIf { it != 0L } ?: 60)} more", left(), was) }
            ClockOp.SHOW -> a.done(if (clock.state.value.timers.size == 1) "1 timer" else "${clock.state.value.timers.size} timers", null)
        }
    }

    private fun watch(a: Act.Stopwatch): Outcome {
        fun at() = Say.clock(clock.state.value.watch.elapsed(System.currentTimeMillis()) / 1000)
        return when (a.op) {
            ClockOp.PAUSE -> { clock.pauseWatch(); a.done(at(), "Stopwatch paused") }
            ClockOp.STOP -> { val t = at(); clock.resetWatch(); a.done(t, "Stopwatch reset") }
            ClockOp.SHOW -> a.done(at(), if (clock.state.value.watch.running) "Stopwatch running" else "Stopwatch")
            else -> { clock.startWatch(); a.done("Stopwatch", "Running") }
        }
    }

    private suspend fun alarms(a: Act.Alarms): Outcome {
        val t = clock.state.value.timers.firstOrNull { it.rang }
        if (t != null && a.op != ClockOp.SHOW) { if (a.op == ClockOp.SNOOZE) clock.add(t.id, 300) else clock.stop(t.id); return a.done(if (a.op == ClockOp.SNOOZE) "5 more minutes" else "Timer stopped", null) }
        return errands.alarms(a)
    }

    // ---- Notes ----

    private fun note(a: Act.Note): Outcome {
        val now = System.currentTimeMillis()
        // "Milk, eggs and bread" on a list is three things. In a note it is one thought.
        val parts = if (a.list == null) listOf(a.text) else a.text.split(Regex("""\s*,\s*|\s+(?:and|aur|&)\s+""")).map { it.trim() }.filter { it.isNotEmpty() }
        val made = parts.mapIndexed { i, t -> Memo(now + i, t.replaceFirstChar(Char::uppercase), a.list, now) }
        store.memos.change { it + made }
        val undo = Undo.All(made.map { Undo.DropMemo(it.id) })
        return if (a.list == null) a.done("Noted", made[0].text, undo) else a.done(made.joinToString(", ") { it.text }, "On your ${a.list} list", undo).copy(rows = rows(a.list))
    }

    private fun rows(list: String?) = store.memos.value.filter { it.list.equals(list, true) }.sortedWith(compareBy({ it.done }, { it.at })).map { Row(it.text, null, id = it.id, done = if (list == null) null else it.done) }
    private fun notes(a: Act.Notes): Outcome {
        val r = rows(a.list)
        val title = if (a.list == null) "Your notes" else "${a.list!!.replaceFirstChar(Char::uppercase)} list"
        return a.done(title, if (r.isEmpty()) (if (a.list == null) "No notes yet. Say “note” and what to remember." else "This list is empty.") else null).copy(rows = r)
    }

    private suspend fun forget(a: Act.Forget): Outcome {
        val all = store.memos.value
        val mine = all.filter { it.list.equals(a.list, true) }
        val gone = when { a.text == null -> mine; a.text == "last" -> mine.takeLast(1); else -> mine.filter { Names.plain(it.text) == Names.plain(a.text!!) }.ifEmpty { Names.rank(a.text!!, mine, .7) { it.text }.take(1).map { it.item } } }
        if (gone.isEmpty()) return a.no(if (mine.isEmpty()) "There's nothing there to delete." else "“${a.text}” isn't there.")
        if (a.text == null && !confirm(Check(a, if (a.list != null) "Empty the ${a.list} list" else "Delete all ${mine.size} notes", "You can undo this right after.", "Delete"))) return stopped(a)
        store.memos.change { m -> m.filter { it !in gone } }
        return a.done(if (gone.size == 1) "Deleted" else "Deleted ${gone.size}", gone.take(3).joinToString(", ") { it.text }, Undo.PutMemos(gone)).copy(rows = if (a.list != null) rows(a.list) else emptyList())
    }

    // ---- Luck ----

    private fun chance(a: Act.Chance): Outcome = when (a.kind) {
        ChanceKind.COIN -> a.done(if (Random.nextBoolean()) "Heads" else "Tails", null)
        ChanceKind.DICE -> List(a.times.coerceIn(1, 20)) { Random.nextInt(1, a.to.coerceAtLeast(2) + 1) }.let { d -> if (d.size == 1) a.done("${d[0]}", null) else a.done("${d.sum()}", d.joinToString(" + ")) }
        ChanceKind.NUMBER -> a.done(Say.number(Random.nextLong(minOf(a.from, a.to).toLong(), maxOf(a.from, a.to).toLong() + 1)), "Between ${Say.number(a.from.toLong())} and ${Say.number(a.to.toLong())}")
        ChanceKind.PICK -> a.done(a.options.random().replaceFirstChar(Char::uppercase), a.options.joinToString(", "))
    }

    // ---- Later and by itself ----

    private suspend fun briefly(a: Act.Briefly, by: By): Outcome {
        val o = does(a.act, by)
        if (o.status != Status.DONE) return o.copy(act = a)
        val back = o.undo ?: return o.copy(act = a, small = "It already was, so there's nothing to put back")
        val t = clock.later(Say.plan(a.act).big, a.until, restore = listOf(back))
        return a.done(o.big, "Until ${Say.time(Clockwork.local(t.at).toLocalTime())}, then back to how it was", Undo.All(listOf(Undo.DropTask(t.id), back)))
    }

    /** "Is this a scam?" Looked at on the phone: the page in front, or the newest messages when there is none. */
    private fun trust(a: Act): Outcome {
        val page = Hands.live?.look()?.scene?.takeIf { it.app != context.packageName && Hands.live?.home(it.app) != true }
        val texts = page?.let { s -> listOf(s.nodes.filter { s.visible(it) && !it.editable }.map { n -> s.name(n).ifBlank { n.text } }.filter { it.length > 1 }.distinct()).flatMap { l -> l.filter { it.length > 23 } + l.joinToString(" ").take(4000) } }.orEmpty() +
            // The message may only have popped up a moment ago, over whatever is open.
            Notices.all().filter { page == null || System.currentTimeMillis() - it.at < 5 * 60_000 }.take(6).map { it.text }
        if (texts.isEmpty()) return if (page == null && !Notices.on) a.needs(Need.NOTICES, "Open the message first, or let Tara see your notifications") else a.no("There’s no message here to check. Open it first.")
        val v = texts.mapNotNull { dev.tara.engine.Bait.look(it) }.maxByOrNull { it.score } ?: return a.done("Nothing here looks like a trick", "She knows the usual ones, not every one. Never give a code or a PIN to somebody who writes or calls you.")
        return careful(a, v)
    }

    /** Looks how it is, and does the one or the other. */
    private suspend fun either(a: Act.Either, by: By): Outcome {
        val now = LocalDateTime.now(); val w = a.whether; val sticky = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val so: Boolean? = when (w) {
            is Whether.Battery -> sticky?.let { i -> val p = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, 0) * 100 / maxOf(1, i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)); if (w.below) p <= w.percent else p >= w.percent }
            is Whether.Charging -> sticky?.let { (it.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0) == w.on }
            is Whether.Wifi -> context.getSystemService(android.net.ConnectivityManager::class.java).let { n -> (n.getNetworkCapabilities(n.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true) == w.on }
            is Whether.Headphones -> (context.getSystemService(android.media.AudioManager::class.java).getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any { it.type in dev.tara.app.phone.Sentry.WORN }) == w.on
            is Whether.Clock -> now.toLocalTime().let { t -> val at = java.time.LocalTime.parse(w.time); if (w.after) !t.isBefore(at) else t.isBefore(at) }
            is Whether.Days -> now.dayOfWeek.value in w.days
            is Whether.Rain -> web.outlook(w.day, by == By.TRIGGER || unattended())?.let { (it.second >= 50) == w.on }
            is Whether.Heat -> web.outlook(w.day, by == By.TRIGGER || unattended())?.let { if (w.above) it.first > w.degrees else it.first < w.degrees }
        }
        if (so == null) return if ((w is Whether.Rain || w is Whether.Heat) && !store.prefs.value.online) a.needs(Need.ONLINE, "The forecast comes from Open-Meteo. Tara sends it the place and nothing else.") else a.no("She couldn’t find out whether ${Whether.say(w)}.")
        val why = "Because " + Whether.say(if (so) w else Whether.not(w)); val todo = if (so) a.then else a.other; if (todo.isEmpty()) return a.done(IDLE, why)
        val all = expand(todo).first.map { does(it, by) }; val bad = all.firstOrNull { it.status != Status.DONE && it.status != Status.SENT }; val o = bad ?: all.last(); val undo = all.mapNotNull { it.undo }
        return o.copy(act = a, small = listOfNotNull(o.small, why).joinToString(". "), undo = if (undo.isEmpty()) null else undo.singleOrNull() ?: Undo.All(undo))
    }

    /** A routine somebody else has made. It opens step by step, and only its new owner can keep it. */
    fun gift(text: String): Boolean { val r = dev.tara.engine.Parcel.open(text) ?: return false; made.value = r.copy(id = "gift" + UUID.randomUUID().toString().take(8), made = System.currentTimeMillis()); return true }

    /** ", if it rains". The day goes without saying, because it is the one on which she looks. */
    private fun provided(acts: List<Act>) = acts.firstNotNullOfOrNull { it as? Act.Either }?.let { (if (it.other.isEmpty()) ", if " else ", depending on whether ") + Whether.say(it.whether).removeSuffix(" today") }.orEmpty()

    /** A rule about the weather needs the forecast and the area. Asked now, while someone is here to answer, because it will run when nobody is. */
    private suspend fun foresee(a: Act, acts: List<Act>): Outcome? {
        if (acts.none { it is Act.Either && (it.whether is Whether.Rain || it.whether is Whether.Heat) }) return null
        if (!store.prefs.value.online) return a.needs(Need.ONLINE, "The forecast comes from Open-Meteo. Tara sends it the place and nothing else.")
        if (store.prefs.value.area == null && context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return a.needs(Need.PLACE, "Tara needs your rough area to know whether it rains there")
        saying("Finding out where you are"); web.outlook()
        // A rule that can never come true is no rule.
        return if (store.prefs.value.area == null) a.no("The phone doesn’t know where it is right now. Switch location on, and say it once more.") else null
    }

    private suspend fun automate(a: Act.Automate): Outcome {
        if (!Routine.safeAlone(a.acts)) return a.no("Calls, replies and deletions always wait for your yes, so they can't run by themselves.")
        when (a.trigger) {
            is Trigger.At -> Unit
            is Trigger.Notified -> if (!Notices.on) return a.needs(Need.NOTICES, "Tara has to see notifications to notice this")
            is Trigger.AppOpened -> if (Hands.live == null) return a.needs(Need.HANDS, "Tara has to see which app is open to notice this")
            else -> if (Hands.live == null && !Notices.on) return a.needs(Need.HANDS, "Android only lets Tara notice this while she has screen access")
        }
        foresee(a, a.acts)?.let { return it }
        for (x in a.acts) if (x is Act.Ask && !agent.permit(x)) return stopped(a)
        val what = Say.several(a.acts, name = ::name)
        // Said twice, it is still one rule. Otherwise the same reminder would come twice as well.
        store.routines.value.routines.firstOrNull { it.trigger == a.trigger && it.acts == a.acts }?.let { r -> if (!r.on) { store.put(r.copy(on = true)); clock.schedule(); Tara.sentry.attach() }; return a.done(what, (if (r.on) "You have that already: " else "On again: ") + Say.trigger(a.trigger).replaceFirstChar(Char::lowercase) + provided(a.acts)) }
        val watched = (a.acts.singleOrNull() as? Act.Job)?.takeIf { it.below != null }?.goal
        val r = Routine("r" + UUID.randomUUID().toString().take(8), (if (watched != null) "Price of $watched" else what).take(48), a.acts, a.trigger, made = System.currentTimeMillis())
        store.put(r); clock.schedule(); Tara.sentry.attach()
        (a.acts.singleOrNull() as? Act.Job)?.let { j -> j.below?.let { return a.done("Watching the price of ${j.goal}", "She looks once a day, and tells you at ${Leaflet.rupees(it)} or less", Undo.DropRoutine(r.id)) } }
        return a.done(what, Say.trigger(a.trigger) + provided(a.acts), Undo.DropRoutine(r.id))
    }

    /** Shows, switches off, switches on or deletes what she does by herself. Whatever goes can be put back with one word. */
    private suspend fun plans(a: Act.Plans): Outcome {
        val now = LocalDateTime.now(); val all = Tara.plans()
        fun row(x: Plan) = Row(x.name.replaceFirstChar(Char::uppercase), Standing.line(x, now))
        fun named(x: Plan) = "“${Names.short(x.name, 40)}”"
        fun count(l: List<Plan>): String { val r = l.count { it.reminds }; val o = l.size - r; return listOfNotNull(if (o > 0) Say.count(o.toLong(), "routine") else null, if (r > 0) Say.count(r.toLong(), "reminder") else null).joinToString(" and ") }
        var some = a.ids.mapNotNull { id -> all.firstOrNull { it.id == id } }
        if (a.op == PlanOp.SHOW) return if (some.isEmpty() && a.name != null) a.done("No, nothing like “${a.name}”", if (all.isEmpty()) null else "This is what there is").copy(rows = all.map(::row)) else if (some.isEmpty()) a.done(if (all.isEmpty()) "Nothing yet" else "Nothing for that", "Say it once, like this: every morning at 8 remind me to drink water") else some.singleOrNull()?.let { x -> a.done(x.name.replaceFirstChar(Char::uppercase), Standing.line(x, now)).copy(rows = x.acts.map { s -> Say.plan(s, now, ::name).let { Row(it.big, it.small) } }) } ?: a.done(count(some), null).copy(rows = some.map(::row))
        // A reminder that was switched off is gone from the clock, but not from the diary.
        if (some.isEmpty() && a.op == PlanOp.ON) store.diary.value.takeLast(40).reversed().flatMap { e -> e.outcomes.mapNotNull { it.undo } }.flatMap { u -> if (u is Undo.All) u.each else listOf(u) }.filterIsInstance<Undo.PutTask>().firstOrNull { TASK + it.was.id in a.ids }?.let { u -> return if (clock.put(u.was)) a.done("${u.was.text.replaceFirstChar(Char::uppercase)} is on again", Say.moment(u.was.moment, now).replaceFirstChar(Char::uppercase), Undo.DropTask(u.was.id)) else a.no("Its time has passed.") }
        if (some.isEmpty()) return a.no(if (all.isEmpty()) "There’s no routine and no reminder yet." else if (a.name != null) "She has nothing like “${a.name}”. This is what there is." else "That one isn’t there any more.").copy(rows = all.map(::row))
        val verb = when (a.op) { PlanOp.DROP -> "Delete"; PlanOp.ON -> "Switch on"; PlanOp.MOVE -> "Move"; else -> "Switch off" }
        if (some.size > 1 && !a.all) { val i = ask(p = Pick("$verb which one?", some.map(::row))) as? Int ?: return stopped(a); some = listOf(some[i]) }
        else if (some.size > 1 && a.op != PlanOp.ON && !confirm(Check(a, "$verb ${count(some)}?", some.joinToString("\n") { it.name.replaceFirstChar(Char::uppercase) }, verb))) return stopped(a)
        else if (a.check && !confirm(Check(a, "$verb ${named(some[0])}?", Standing.line(some[0], now), verb))) return stopped(a)
        val one = some.singleOrNull()
        if (one != null && a.op == PlanOp.OFF && one.trigger == null && !one.task) return a.done("${one.name} is no bother", "It only runs when you ask for it. Say “delete the ${one.name} routine” if you don’t need it.")
        if (one != null && a.op == PlanOp.OFF && !one.on) return a.done("It’s off already", one.name)
        if (one != null && a.op == PlanOp.ON && one.on) return a.done("It’s on already", Standing.line(one, now))
        if (one != null && a.op == PlanOp.MOVE) return moved(a, one, now)
        val back = some.mapNotNull { x ->
            if (x.task) clock.task(x.id.removePrefix(TASK).toLong())?.let { t -> if (a.op == PlanOp.ON) null else { clock.drop(t.id); Undo.PutTask(t) } }
            else store.routine(x.id)?.let { r -> if (a.op == PlanOp.DROP) store.drop(r.id) else if (r.on != (a.op == PlanOp.ON)) store.put(r.copy(on = a.op == PlanOp.ON)) else return@mapNotNull null; Undo.PutRoutine(r) }
        }
        clock.schedule(); Tara.sentry.attach()
        val undo = if (back.isEmpty()) null else back.singleOrNull() ?: Undo.All(back)
        if (one == null) return a.done(when (a.op) { PlanOp.ON -> "${count(some)} on again"; PlanOp.DROP -> "Deleted ${count(some)}"; else -> "${count(some)} off" }, some.joinToString(", ") { it.name }.take(160), undo)
        // A reminder can't be kept switched off, so it goes. One word brings it back all the same.
        return a.done(if (a.op == PlanOp.ON) "${named(one)} is on again" else if (a.op == PlanOp.DROP || one.task) "Deleted ${named(one)}" else "${named(one)} is off", Standing.line(one, now).removeSuffix(". Switched off") + if (a.op == PlanOp.OFF && !one.task) ". Say “switch it on again” when you want it back" else "", undo)
    }

    /** The same thing at another time. The days stay as they are unless new ones were named. */
    private fun moved(a: Act.Plans, x: Plan, now: LocalDateTime): Outcome {
        val to = a.to?.takeIf { it.time != null } ?: return a.no("To what time?"); val undo: Undo; val said: String
        if (x.at == null && x.trigger !is Trigger.At || x.every != null) return a.no("It has no time of its own that could be moved: ${Standing.line(x, now).replaceFirstChar(Char::lowercase)}.")
        if (x.task) {
            val t = clock.task(x.id.removePrefix(TASK).toLong()) ?: return a.no("That one isn’t there any more.")
            // "To five" without a day means the day it was on.
            val m = if (to.days.isNotEmpty() || to.date != null) to else if (t.moment.days.isNotEmpty()) t.moment.copy(time = to.time, inSeconds = null) else Moment(date = Clockwork.local(t.at).toLocalDate().toString(), time = to.time).let { if (it.next(now).isAfter(now)) it else to }
            clock.drop(t.id); val new = clock.later(t.text, m, t.acts, ring = t.ring); undo = Undo.All(listOf(Undo.DropTask(new.id), Undo.PutTask(t))); said = Say.moment(m, now)
        } else {
            val r = store.routine(x.id) ?: return a.no("That one isn’t there any more."); val at = r.trigger as? Trigger.At ?: return a.no("${r.name} has no time.")
            val new = at.copy(time = to.time!!, days = to.days.ifEmpty { at.days }); store.put(r.copy(trigger = new)); clock.schedule(); undo = Undo.PutRoutine(r); said = Say.trigger(new)
        }
        return a.done("Moved “${Names.short(x.name, 40)}”", said.replaceFirstChar(Char::uppercase), undo)
    }

    /** A trigger or the clock started this. It runs quietly, and never anything that needs a yes. */
    suspend fun triggered(id: String) {
        val r = store.routine(id)?.takeIf { it.on } ?: return
        store.put(r.copy(runs = r.runs + 1, last = System.currentTimeMillis()))
        alone(r.acts, r.name, r.trigger?.let(Say::trigger))
    }

    suspend fun alone(acts: List<Act>, title: String, why: String? = null) = withContext(Alone) { quietly(acts, title, why) }

    private suspend fun quietly(acts: List<Act>, title: String, why: String?) {
        val start = SystemClock.elapsedRealtimeNanos()
        val id = now()
        val (steps, gap) = expand(acts)
        if (gap != null) return
        if (steps.any { it.care == Care.ASK }) {
            // Set for a time by the person, but still theirs to confirm: "call amma at 6" rings with a button.
            val go = PendingIntent.getActivity(context, id.toInt(), Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("say", steps.joinToString(" and ") { Say.line(it) }), PendingIntent.FLAG_IMMUTABLE)
            post.note(post.slot(id), title, "It's time. Tap to go ahead.", go)
            return
        }
        val done = ArrayList<Outcome>(); val lost = ArrayList<Act>()
        for (a in steps) {
            // One thing that doesn't work is no reason to leave out the others.
            if (lost.any { a.leansOn(it) }) { lost += a; done += a.no("The step before it didn’t work."); continue }
            val o = try { does(a, By.TRIGGER) } catch (e: CancellationException) { throw e } catch (e: Exception) { a.no("Something unexpected went wrong: ${e.javaClass.simpleName}.") }
            done += o
            if (o.status == Status.FAILED || o.status == Status.NEEDS) { lost += a; android.util.Log.i("Tara", "$title: ${o.big} ${o.small.orEmpty()}"); continue }
            if (o.status == Status.SENT) delay(650)
        }
        val e = Entry(id, id, title, steps, done.map(::discreet), By.TRIGGER, ((SystemClock.elapsedRealtimeNanos() - start) / 1_000_000).toInt(), why)
        store.log(e)
        val (bad, good) = done.partition { it.status == Status.FAILED || it.status == Status.NEEDS }; android.util.Log.i("Tara", "By itself: $title, ${good.size} of ${done.size} steps")
        // "If it rains", and it stays dry: nobody wants to hear that every morning. A reminder has spoken for itself, too.
        if (bad.isEmpty() && good.all { it.big == IDLE || (it.act as? Act.Either)?.let { e -> (e.then + e.other).isNotEmpty() && (e.then + e.other).all { x -> x is Act.Remind } } == true }) return
        val back = if (e.canUndo) "Undo" to Bell.intent(context, UNDO, id) else null
        val text = listOfNotNull(good.joinToString(", ") { it.big }.ifEmpty { null }, bad.joinToString(" ") { "Not done: ${Say.plan(it.act, name = ::name).big}. ${it.small ?: it.big}" }.ifEmpty { null }).joinToString(". ")
        post.note(post.slot(id), title, text, button = back)
    }

    suspend fun restoreAlone(t: Task) {
        val ok = t.restore.map { restore(it) }.all { it }
        post.note(post.slot(t.id), if (ok) "Back to how it was" else "Couldn't put it back", t.text)
    }

    // ---- Undo ----

    /** Puts back everything one request changed, last step first. */
    fun undo(id: Long? = null) {
        halt()
        val e = (store.diary.value + hushed).let { d -> if (id != null) d.firstOrNull { it.id == id } else d.filter { it.canUndo }.maxByOrNull { it.at } }
        val shown = state.value?.takeIf { it.id == e?.id }
        val outs = shown?.outcomes ?: e?.outcomes
        if (e == null || outs == null || outs.none { it.undo != null && it.status != Status.UNDONE }) {
            state.value = Live(now(), "Undo", listOf(Act.Self(SelfOp.UNDO)), outcomes = listOf(Act.Self(SelfOp.UNDO).no("There's nothing to undo.")), busy = false)
            return
        }
        scope.launch {
            val after = outs.reversed().map { o -> if (o.undo != null && o.status != Status.UNDONE && restore(o.undo)) o.copy(status = Status.UNDONE) else o }.reversed()
            val now = e.copy(outcomes = after.map(::discreet)); val at = hushed.indexOfFirst { it.id == e.id }
            if (at >= 0) hushed[at] = now else store.log(now)
            // Undoing something Tara learned means it was the wrong thing to learn.
            store.unlearn(e.text)
            val back = after.any { it.status == Status.UNDONE }
            state.value = if (back) Live(e.id, e.text, e.acts, e.by, e.why, after, busy = false, undone = true) else Live(now(), "Undo", listOf(Act.Self(SelfOp.UNDO)), outcomes = listOf(Act.Self(SelfOp.UNDO).no("It has changed since, so Tara left it alone.")), busy = false)
            phone.tick()
        }
    }

    /** What was done for [text] a moment ago was the wrong thing, so it is put back before the right one is done. */
    /** Waits until the browser [web] shows the page of [url]. Until then it shows the one from before, and whoever looks at that one looks in the wrong place. */
    private suspend fun lands(web: String, url: String) {
        val h = Hands.live ?: return; val host = android.net.Uri.parse(url).host.orEmpty().lowercase().removePrefix("www."); h.comes(web, 15_000); val end = SystemClock.elapsedRealtime() + 14_000
        while (SystemClock.elapsedRealtime() < end) {
            breathe(); h.fresh(); val s = h.see()?.scene
            // The address stands in the bar at the top, and with it alone there is no page yet.
            if (s != null && s.app == web && s.nodes.any { host in it.text.lowercase() && it.box.y < s.height / 5 } && s.nodes.count { s.visible(it) && it.text.isNotBlank() && it.box.y > s.height / 7 } > 3 && !s.loading) break
            delay(160)
        }
        h.calm(150, 2000)
    }

    private suspend fun takeBack(text: String) {
        val e = store.diary.value.lastOrNull { it.text == text && System.currentTimeMillis() - it.at < 120_000 } ?: return
        store.log(e.copy(outcomes = e.outcomes.reversed().map { o -> if (o.undo != null && o.status != Status.UNDONE && runCatching { restore(o.undo) }.getOrDefault(false)) o.copy(status = Status.UNDONE) else o.also { (it.act as? Act.Alarm)?.takeIf { _ -> it.status != Status.FAILED }?.let { x -> errands.stays = x } } }.reversed()))
    }

    private suspend fun restore(u: Undo): Boolean = when (u) {
        is Undo.Replay -> { var ok = true; for (a in u.acts) if (does(a, By.YOU).status.let { it != Status.DONE && it != Status.SENT }) ok = false; ok }
        is Undo.Text -> Hands.live?.let { h -> Door.stepAside(); h.unwrite(u) } ?: false
        is Undo.DropTimer -> { clock.stop(u.id); true }
        is Undo.PutTimers -> { clock.put(u.timers); true }
        is Undo.DropTask -> { clock.drop(u.id); true }
        is Undo.DropEvents -> errands.strike(u.ids)
        is Undo.DropAlarm -> errands.silence(u)
        is Undo.DropMemo -> { store.memos.change { m -> m.filter { it.id != u.id } }; true }
        is Undo.PutMemos -> { store.memos.change { m -> (m + u.memos).distinctBy { it.id }.sortedBy { it.id } }; true }
        is Undo.Dabs -> Tara.album.hand.value?.id == u.id && Tara.album.change(u.was)
        is Undo.Unknow -> { store.prefs.change { it.copy(know = it.know - u.text) }; true }
        is Undo.DropRoutine -> { store.drop(u.id); clock.schedule(); Tara.sentry.attach(); true }
        is Undo.PutRoutine -> { store.put(u.was); clock.schedule(); Tara.sentry.attach(); true }
        is Undo.PutTask -> clock.put(u.was)
        is Undo.All -> { var ok = true; for (x in u.each) if (!restore(x)) ok = false; ok }
        else -> phone.restore(u)
    }

    /** A control on the stage was touched. The stage stays as it is and simply shows the phone's new state. */
    fun quick(a: Act) { scope.launch { does(a, By.YOU); phone.tick() } }

    /** Shows a list again after something on it was ticked. */
    fun refresh() = state.update { l -> l?.last?.let { o ->
        val list = (o.act as? Act.Notes)?.list ?: (o.act as? Act.Note)?.list ?: (o.act as? Act.Forget)?.list
        l.copy(outcomes = l.outcomes.dropLast(1) + o.copy(rows = rows(list)))
    } ?: l }

    /** Turns what was just done into something that can be done again with one word. */
    fun keep(l: Live) = keep(l.acts, l.text)
    fun keep(acts: List<Act>, text: String) { made.value = Routine("r" + UUID.randomUUID().toString().take(8), "", (store.lesson(text)?.acts?.takeIf { acts.singleOrNull() is Act.Ask } ?: acts).filter { it !is Act.Self }, made = now()) }

    /** Takes a routine off the shelf and says so on the stage, where it can be put back. */
    fun forget(r: Routine) {
        store.drop(r.id); clock.schedule(); Tara.sentry.attach()
        dropped.value = r
    }
    /** The routine that was deleted last, until something else happens. */
    val dropped = MutableStateFlow<Routine?>(null)
    fun unforget() { dropped.value?.let { store.put(it); clock.schedule(); Tara.sentry.attach() }; dropped.value = null }
    /** A routine being made, waiting for its name. */
    val made = MutableStateFlow<Routine?>(null)

    // ---- Learning ----

    /** An app moved a button and Tara found it anyway. Remembering the new place keeps the next run just as quick. */
    private fun heal(app: String, old: Act.Touch, now: dev.tara.engine.SkillStep) {
        for (r in store.routines.value.routines) if (old in r.acts) store.put(r.copy(acts = r.acts.map { if (it == old) Act.Touch(now) else it }))
        android.util.Log.i("Tara", "Updated a taught step in $app")
    }

    private fun now() = System.currentTimeMillis()

    companion object {
        /** In front of the number of a task, where routines have a name of their own. */
        const val TASK = "task:"
        /** What stands there when a condition isn't met. */
        private const val IDLE = "Nothing to do"
        private val ONWARD = Regex("^(?:(?:ok|okay|now|please|and|just|tara) )*(?:continue|go on|carry on|resume|proceed|keep going|go ahead|aage karo|aage badho|continue karo|continue cheyyi)(?: (?:it|now|please|then|from there|with it))*$")
        const val UNDO = "undo"
        private val WRONG = Regex("^(?:no|nah|nope|not|wrong|undo|i said|i meant|that s not|thats not|nahi|nahin|galat)\\b")
        private val CORRECTS = Regex("^(?:no|nah|nope|not|wrong|i mean|i meant|actually|instead|the other|nahi|nahin|arre nahi|also|and|with|but|use|the|it is|its)\\b")
        private val PAUSES = setOf("pause", "wait", "hold on", "hold", "one moment", "ruko", "ek minute", "wait a moment", "wait a minute", "hang on")
        private val SHOOTS = setOf("now", "click", "take it", "take it now", "ok", "okay", "ready", "go", "yes", "shoot", "cheese", "snap", "click it", "done", "haan", "lo", "le lo", "i am ready", "im ready")
        private val GOES_ON = setOf("continue", "resume", "go on", "carry on", "keep going", "go ahead", "ok", "okay", "done", "haan", "yes", "chalo", "play")
    }
}
