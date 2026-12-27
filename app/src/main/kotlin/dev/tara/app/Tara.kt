package dev.tara.app

import android.annotation.SuppressLint
import android.app.Application
import android.os.SystemClock
import android.util.Log
import dev.tara.app.agent.Talk
import dev.tara.app.data.Store
import dev.tara.app.data.Vault
import dev.tara.app.phone.Apps
import dev.tara.app.phone.Clockwork
import dev.tara.app.phone.Ear
import dev.tara.app.phone.Errands
import dev.tara.app.phone.People
import dev.tara.app.phone.Phone
import dev.tara.app.phone.Post
import dev.tara.app.phone.Sentry
import dev.tara.app.phone.Web
import dev.tara.app.run.Runner
import dev.tara.engine.Lexicon
import dev.tara.engine.Reader
import dev.tara.engine.Reading
import dev.tara.engine.Say
import dev.tara.engine.Suggest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What Tara currently knows about this phone: its apps, people and routines, ready for reading requests. */
class Mind(val lexicon: Lexicon, store: Store) {
    val reader = Reader(lexicon)
    /** Finds the steps in a sentence, with the model that lives in the app. */
    val weave = dev.tara.engine.Weave(lexicon, reader)
    /** What else a sentence could mean, for when the first idea was wrong. */
    val meanings = dev.tara.engine.Meanings(lexicon, reader, weave)
    val suggest = Suggest(lexicon, store.deeds())
}

/** The pages that can be asked for from anywhere. */
enum class Wanted { FRESH, FEEDBACK }

/** Everything that lives as long as the app does, made once and shared by the screens, the companion and the alarms. */
@SuppressLint("StaticFieldLeak") // Holds the application context only.
object Tara {
    lateinit var app: Application private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var store: Store private set
    lateinit var vault: Vault private set
    lateinit var post: Post private set
    lateinit var phone: Phone private set
    lateinit var apps: Apps private set
    lateinit var people: People private set
    lateinit var shots: dev.tara.app.phone.Shots private set
    lateinit var papers: dev.tara.app.phone.Papers private set
    lateinit var charter: dev.tara.app.phone.Charter private set
    lateinit var clock: Clockwork private set
    lateinit var web: Web private set
    lateinit var errands: Errands private set
    lateinit var sentry: Sentry private set
    lateinit var talk: Talk private set
    lateinit var runner: Runner private set
    lateinit var ear: Ear private set
    lateinit var album: dev.tara.app.phone.Album private set
    lateinit var ears: dev.tara.app.phone.Ears private set
    lateinit var updater: dev.tara.app.phone.Updater private set
    lateinit var letters: dev.tara.app.phone.Letters private set
    /** A page someone asked for from outside the app: by voice, or by tapping a notification. */
    val wanted = MutableStateFlow<Wanted?>(null)
    private lateinit var thinking: MutableStateFlow<Mind>
    val mind: StateFlow<Mind> get() = thinking

    fun start(a: Application) {
        val t = SystemClock.elapsedRealtime()
        app = a
        store = Store(a); vault = Vault(a); post = Post(a); phone = Phone(a)
        charter = dev.tara.app.phone.Charter(a, store); papers = dev.tara.app.phone.Papers(a); shots = dev.tara.app.phone.Shots(a, store); apps = Apps(a, scope); people = People(a, scope); clock = Clockwork(a, store, post); web = Web(a, store)
        errands = Errands(a, apps, phone); sentry = Sentry(a, store)
        talk = Talk(a, store, vault)
        runner = Runner(a, scope, store, phone, errands, people, clock, web, post, talk)
        album = dev.tara.app.phone.Album(a); ears = dev.tara.app.phone.Ears(a, store, scope); ear = Ear(ears)
        dev.tara.app.phone.Turns(scope, runner).start()
        thinking = MutableStateFlow(Mind(Lexicon.of(apps.list.value, people.list.value, store.routines.value.routines, plans = ::plans, browser = apps.browser), store))
        Say.indian = errands.region in setOf("IN", "PK", "BD", "NP", "LK")
        scope.launch {
            // Built away from the screen, then swapped in whole, so typing never waits for it.
            combine(apps.list, people.list, store.routines.flow.map { it.routines }.distinctUntilChanged(), store.diary.flow.map { it.size }.distinctUntilChanged()) { a, p, r, _ -> Triple(a, p, r) }.conflate()
                .collect { (a, p, r) -> thinking.value = withContext(Dispatchers.Default) { Mind(Lexicon.of(a, p, r, lately(), ::plans, apps.browser), store).also { val b = SystemClock.elapsedRealtime(); it.reader.read("open settings"); for (s in WARM) it.weave.parts(s); Log.i("Tara", "Ready to understand after ${SystemClock.elapsedRealtime() - b} ms") } } }
        }
        // The model that finds buttons is needed later than the one that understands sentences, so it is loaded once she is up.
        scope.launch(Dispatchers.Default) { kotlinx.coroutines.delay(2500); val b = SystemClock.elapsedRealtime(); runCatching { dev.tara.engine.Finger.warm() }; Log.i("Tara", "Ready to find buttons after ${SystemClock.elapsedRealtime() - b} ms") }
        scope.launch(Dispatchers.Default) { musing.collect { if (it.isNotBlank()) runCatching { mind.value.weave.parts(it) } } }
        updater = dev.tara.app.phone.Updater(a, store, web, post, scope); letters = dev.tara.app.phone.Letters(store, web)
        scope.launch { phone.watch(); clock.wake(); sentry.attach(); bringKey() }
        scope.launch { kotlinx.coroutines.delay(5000); updater.plan(); fresh() }
        // Test versions once kept what they had asked FreeAI. Nothing of that stays on anybody's phone.
        if (!BuildConfig.DEBUG) scope.launch(Dispatchers.IO) { java.io.File(a.filesDir, "tara/asked").deleteRecursively() }
        Log.i("Tara", "Started in ${SystemClock.elapsedRealtime() - t} ms")
    }

    /** The apps she was last at work in, newest first. "Order a pizza" goes to the one that was used for that before. */
    private fun lately(): List<String> = store.diary.value.asReversed().flatMap { e -> e.acts.mapNotNull { (it as? dev.tara.engine.Act.Job)?.id } }.distinct().take(12)

    /** Someone who had connected FreeAI in Tara 0.4 stays connected. Their key is sealed again, and a new route is found for it. */
    private suspend fun bringKey() {
        if (store.prefs.value.link != null) return
        val key = vault.old()?.takeIf { it.isNotBlank() } ?: return
        if (!talk.online()) return
        val (offers, bad) = talk.check(dev.tara.engine.Wire.FREEAI, key); if (bad != null) return
        val (link, _) = talk.tune(dev.tara.engine.Wire.FREEAI, key, offers, null) { _, _ -> }
        if (link == null) return
        vault.put(key); store.prefs.change { it.copy(link = link) }; Log.i("Tara", "FreeAI came along from 0.4")
        val better = talk.settle(link, key, offers); store.prefs.change { if (it.link?.url == link.url) it.copy(link = better) else it }
    }

    /** Awake, Tara listens and watches until she is paused. Paused, she does neither. */
    fun wake(on: Boolean) {
        store.prefs.change { it.copy(awake = on) }
        if (on) hear() else { ears.close(); dev.tara.app.phone.Awake.stop(app) }
        dev.tara.app.phone.Hands.live?.let { h -> h.listen(false); if (on) h.gaze.stir(); h.buddy.refresh() }
    }

    /** Opens the microphone if she is meant to be awake. Safe to call whenever something may have changed. */
    fun hear() { if (store.prefs.value.awake && ears.state.value == dev.tara.app.phone.Ears.State.OFF && ears.open()) dev.tara.app.phone.Awake.start(app) }

    /** Everything she does by herself or on a word: the routines, and what the clock holds for later. */
    fun plans(): List<dev.tara.engine.Plan> = store.routines.value.routines.map(dev.tara.engine.Plan::of) + store.clocks.value.tasks.filter { it.restore.isEmpty() }.map { t -> dev.tara.engine.Plan(Runner.TASK + t.id, t.text, t.acts.ifEmpty { listOf(dev.tara.engine.Act.Remind(t.text, t.moment, t.ring)) }, null, dev.tara.app.phone.Clockwork.local(t.at), t.moment.days, t.moment.every, true, t.made, task = true) }

    /** Now and then: is there a newer Tara, and does a letter still wait? */
    fun fresh(every: Long = dev.tara.app.phone.Updater.HALF_DAY) { scope.launch { updater.look(every); letters.post() } }

    /** Known only to her own shortcuts and notifications, so no other app can start something with them. */
    fun pass(): String = store.prefs.value.pass.ifEmpty { java.util.UUID.randomUUID().toString().also { p -> store.prefs.change { it.copy(pass = p) } } }

    /** Back to the first day. */
    fun erase() {
        runner.dismiss(); vault.put(null); papers.drop()
        store.erase(); clock.schedule(); sentry.attach(); runner.agent.forget()
    }

    /** Whether [text] can hardly be meant for anyone but her: a selfie that is to be posted, or words about the job she is at. */
    fun meant(text: String, noisy: Boolean): Boolean {
        val w = mind.value.weave; val p = w.parts(text); if (p.isEmpty() || p.any { it.sure < (if (noisy) .93f else .85f) || it.kind == dev.tara.engine.Kind.NONE }) return false
        val live = runner.live.value?.takeIf { it.busy }; val doing = live?.acts ?: runner.aside.value?.let { emptyList() }
        if (doing != null && !noisy && w.aside(text, doing, album.fresh != null).let { it != null && (it !is dev.tara.engine.Aside.Pause || it.then == null || it.then!!.local) }) return true
        val r = mind.value.reader.read(text); val x = w.read(text, r, runner.picturing, album.fresh != null)
        // "Wake me at six" can only be for a phone, however it is put. A question or a greeting could be for anyone in the room.
        if (!noisy && p.all { it.sure > .92f && it.kind !in dev.tara.engine.Weave.LOOSE } && (x ?: r).let { it.sure && it.gap == null && it.acts.isNotEmpty() && it.acts.none { a -> a is dev.tara.engine.Act.Ask } }) return true
        return p.size >= (if (noisy) 2 else 1) && x?.let { it.pictures && it.sure } == true
    }
    /** The model on the phone is certain that these words were said to somebody in the room. */
    fun elsewhere(text: String): Boolean = mind.value.weave.parts(text).let { p -> p.isNotEmpty() && p.all { it.kind == dev.tara.engine.Kind.NONE && it.sure > .8f } }

    /** Read once at the start, so the first thing somebody says isn't the one that has to wait for the model to be loaded. */
    private val WARM = listOf("take a selfie and post it", "wake me up at six tomorrow morning", "turn the volume down a bit", "send a message to my brother that i will be late")
    private val musing = MutableStateFlow("")
    /** Thinks about words while they are still being said, away from the screen, so the answer is there when the sentence is over. */
    fun muse(text: String) { musing.value = text }

    /**
     * Understands a request on the phone: from the rules she knows, from the model that lives in the app, or from what FreeAI
     * taught her before. Without [deep] only the rules are asked, which is quick enough for every key that is pressed.
     */
    fun read(text: String, deep: Boolean = true): Reading = plainly(if (runner.live.value?.busy == true) text else dev.tara.engine.Here.idle(text), deep).let { if (deep) shown(text, it) else it }

    /** "What are people saying" means the comments under the video that is open, and only without one the messages that came in. */
    private fun shown(text: String, r: Reading): Reading {
        val say = SAYING.containsMatchIn(text); if (!say && (r.acts.singleOrNull() as? dev.tara.engine.Act.Inbox)?.op != dev.tara.engine.InboxOp.READ || TOLD.containsMatchIn(text) || runner.bare) return r
        val f = runner.front() ?: return r; val s = dev.tara.app.phone.Hands.live?.gaze?.now?.value?.takeIf { it.app == f.id } ?: return r
        val p = runCatching { dev.tara.engine.Finger.own?.pick(text, s) }.getOrNull()
        // Over a video or a post it stays about that, even when the comments are further down. Nobody's messages open because of it.
        return if (say || p != null && p.there && p.sure > .8f || s.player != null || s.clips || s.nodes.any { s.visible(it) && COMMENTS.containsMatchIn(s.name(it)) }) Reading(text, listOf(dev.tara.engine.Act.Job("open the comments", f.label, f.id))) else r
    }
    private val SAYING = Regex("(?i)\\bwhat (?:are|r|do|did|does) (?:the |all )?(?:people|others|everyone|everybody|they|viewers|users|fans)\\b.{0,16}\\b(?:say|saying|think|thinking|comment|commenting|writing|wrote)\\b|\\b(?:show|open|read|see) (?:me )?(?:the |all )?comments\\b")
    private val COMMENTS = Regex("(?i)\\bcomments?\\b")
    private val TOLD = Regex("(?i)\\b(?:messages?|msgs?|texts?|notifications?|whatsapp|inbox|e?mails?|unread|chats?|missed)\\b")

    private fun plainly(text: String, deep: Boolean): Reading {
        // "No, I meant …": what its owner says it means wins over whatever she would make of it.
        store.lesson(text)?.takeIf { it.mine }?.let { return Reading(text, it.acts, learned = true) }
        val r = mind.value.reader.read(text, runner.lastAct()).let { r -> if (store.prefs.value.link != null || r.acts.none { (it as? dev.tara.engine.Act.Ask)?.or != null }) r else r.copy(acts = r.acts.map { a -> (a as? dev.tara.engine.Act.Ask)?.or ?: a }) }
        // "If it rains … otherwise …" is one thing, however many parts it has.
        if (r.firm || r.acts.singleOrNull().let { a -> a is dev.tara.engine.Act.Either || a is dev.tara.engine.Act.Automate && a.acts.any { it is dev.tara.engine.Act.Either } }) return r
        // A picture that is taken, changed and posted, and wordings nobody wrote a rule for.
        if (deep && !runner.bare) mind.value.weave.read(text, r, runner.picturing, album.fresh != null)?.let { w -> if (r.acts.singleOrNull() !is dev.tara.engine.Act.Ask || w.pictures || w.sure || w.gap != null || store.prefs.value.link == null || w.acts.all { it is dev.tara.engine.Act.Open }) return w }
        // With an app open, a guess from half-understood words is worse than asking someone who sees the screen.
        if (!r.sure && r.gap == null && store.prefs.value.link != null && r.acts.none { it is dev.tara.engine.Act.Media || it is dev.tara.engine.Act.Volume || it is dev.tara.engine.Act.Open && it.id != null } && runner.front() != null) return Reading(text, listOf(dev.tara.engine.Act.Ask(text)))
        if (r.known || r.gap != null || r.declined) return r
        val l = store.lesson(text) ?: return r
        return Reading(text, l.acts, learned = true)
    }
}

class TaraApp : Application() { override fun onCreate() { super.onCreate(); Tara.start(this) } }
