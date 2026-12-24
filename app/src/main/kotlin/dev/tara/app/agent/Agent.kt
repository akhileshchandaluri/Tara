package dev.tara.app.agent

import android.os.SystemClock
import dev.tara.app.Tara
import dev.tara.app.data.By
import dev.tara.app.data.Need
import dev.tara.app.data.Outcome
import dev.tara.app.data.Row
import dev.tara.app.data.Pick
import dev.tara.app.data.Status
import dev.tara.app.data.Store
import dev.tara.app.data.Undo
import dev.tara.app.data.Chat
import dev.tara.app.data.Turn
import dev.tara.app.phone.Door
import dev.tara.app.phone.Hands
import dev.tara.app.phone.Notices
import dev.tara.app.phone.done
import dev.tara.app.phone.needs
import dev.tara.app.phone.no
import dev.tara.app.run.Check
import dev.tara.app.run.Runner
import dev.tara.engine.About
import dev.tara.engine.Act
import dev.tara.engine.Brain
import dev.tara.engine.Gap
import dev.tara.engine.Line
import dev.tara.engine.Say
import dev.tara.engine.Shield
import dev.tara.engine.Sketch
import dev.tara.engine.Wire
import dev.tara.engine.Wish
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What came of asking the model. */
sealed interface Reply {
    /** It chose things the phone can do. They run like any others, with the same checks and the same undo. */
    data class Do(val acts: List<Act>) : Reply
    /** It is finished. [lesson] holds the steps it took in an app, so they can be repeated without it. */
    data class Ends(val outcome: Outcome, val lesson: List<Act> = emptyList()) : Reply
    data class Asks(val gap: Gap) : Reply
    /** The words weren't meant for Tara. */
    data object Nothing : Reply
}

/**
 * FreeAI, at work for Tara. It answers, writes, and finds its way around apps, but it never touches the phone
 * itself: it writes short commands, and everything it asks for goes through the same doors as a typed request.
 */
class Agent(private val runner: Runner, private val store: Store, private val talk: Talk) {
    private val past = ArrayList<Line>()
    private var pastAt = 0L
    private val talked = MutableStateFlow<Chat?>(null)
    /** The conversation that is going on. A question within ten minutes of the last one belongs to it. */
    val chat: StateFlow<Chat?> get() = talked
    /** While this is on, nothing that is said is kept. */
    val secret = MutableStateFlow(false)

    /** Leaves the conversation so far. What was kept of it stays in Activity. */
    fun fresh() { past.clear(); talked.value = null; if (secret.value) runner.unveil(); secret.value = false }
    /** Long after the last question, a new one has nothing to do with it. Whether anything is kept stays as it was. */
    private fun turnOver() { past.clear(); talked.value = null }
    /** Picks up an old conversation where it ended. */
    fun open(c: Chat) { past.clear(); c.turns.takeLast(10).forEach { past += Line(if (it.mine) "user" else "assistant", it.text.take(1500)) }; pastAt = SystemClock.elapsedRealtime(); talked.value = c; if (secret.value) runner.unveil(); secret.value = false }
    private fun keep(q: String, said: String) {
        val now = System.currentTimeMillis(); val c = talked.value ?: Chat(now, now, emptyList())
        val new = c.copy(at = now, turns = (c.turns + Turn(true, q.take(2000)) + Turn(false, said.take(6000))).takeLast(80)); talked.value = new
        if (!secret.value) store.chats.change { l -> l.filter { it.id != new.id } + new }
    }

    /** Who does her thinking, by name. */
    val helper get() = talk.name.replace("Your own", "your own")
    private fun brain() = Brain(Tara.mind.value.reader)
    private fun time(ms: Int) = if (ms < 1000) "$ms ms" else "${Say.number(ms / 1000.0, 1)} s"
    private fun missing(a: Act) = a.needs(Need.MODEL, "Connect FreeAI once and Tara can do this")
    fun forget() = fresh()

    // ---- Questions ----

    suspend fun answer(a: Act.Ask): Reply {
        if (talk.link == null) return a.or?.let { Reply.Do(listOf(it)) } ?: Reply.Ends(missing(a))
        val about = a.about
        if (about != null) { further = false; val o = quote(a, about); return if (further) job(Act.Job(a.text, runner.front()?.label, runner.front()?.id)) else Reply.Ends(o) }
        if (SystemClock.elapsedRealtime() - pastAt > 10 * 60_000) turnOver()
        val shield = Shield(); val brain = brain()
        val question = Line("user", shield.hide(a.text))
        // Which apps there are and which one is in front, so "order a pizza" and "do this one too" mean something.
        val front = (Hands.live?.gaze?.now?.value ?: Hands.live?.gaze?.last?.takeIf { dev.tara.app.phone.Door.activity is dev.tara.app.AskActivity && android.os.SystemClock.uptimeMillis() - it.second < 5 * 60_000 }?.first)?.app?.takeIf { it != Tara.app.packageName && Hands.live?.home(it) == false }?.let(Tara.apps::label)
        var lines = brain.ask(question.text, past.map { it.copy(text = shield.hide(it.text)) }, place = Tara.errands.country, apps = Tara.apps.list.value.map { it.label }, front = front, know = store.prefs.value.know + runner.lately(runner.live.value?.id ?: 0).map { "just before this, " + shield.hide(it) }, overheard = runner.live.value?.faint == true)
        repeat(2) { round ->
            val said = talk.ask(lines, 4000, a.text, "Your question", work = !Brain.asking(a.text)) { raw -> brain.showable(raw)?.let { runner.words(shield.reveal(it)) } }
            if (said is Said.Failed) return Reply.Ends(a.no(talk.explain(said.trouble)))
            val raw = shield.reveal((said as Said.Words).text)
            if (runner.live.value?.faint == true) { if (Regex("(?i)^\\W*ignore\\b").containsMatchIn(Brain.clean(raw))) return Reply.Nothing; runner.clear() }
            val (wishes, text) = brain.hear(raw, false)
            val odd = wishes.filterIsInstance<Wish.Odd>()
            val work = wishes.firstNotNullOfOrNull { it as? Wish.Work }
            val asks = wishes.firstNotNullOfOrNull { it as? Wish.Ask }
            val acts = wishes.filterIsInstance<Wish.Do>().flatMap { it.acts }
            if (odd.isNotEmpty() && round == 0 && work == null && asks == null) {
                // One chance to put it in words Tara knows.
                lines = lines + Line("assistant", said.text.take(1500)) + Line("user", "There is no such command: ${odd.joinToString("; ") { it.line.take(120) }}. If an app can do it, reply app: APP NAME | what to do there. Otherwise use only the commands listed, or answer in words.")
                return@repeat
            }
            remember(question, said.text)
            return when {
                work != null -> {
                    if (dev.tara.engine.Guard.further(work.goal, a.text) && !runner.confirm(Check(a, work.goal.trim().trimEnd('.').replaceFirstChar(Char::uppercase).take(120) + "?", "That's how $helper understood “${a.text}”" + (work.app?.let { ", in $it" } ?: "") + ".", "Yes"))) return Reply.Ends(left(a))
                    val game = work.app?.let { app -> Tara.apps.list.value.firstOrNull { it.label.equals(app, true) } }
                    if (Regex("(?i)^play\\b.*\\b(game|until|over|chess)\\b").containsMatchIn(work.goal) || work.app?.contains("chess", true) == true && work.goal.startsWith("play", true)) game(Act.Game(work.app, game?.id))
                    else work(a, work.goal.takeIf { it.length > a.text.length / 2 }?.let { g -> if (g.length < a.text.length) "$g. (They said: ${a.text})" else g } ?: a.text, work.app, null, shield)
                }
                asks != null -> Reply.Asks(Gap(asks.question.ifBlank { "What should Tara know?" }, lead = "${a.text.trimEnd('.', '?', '!')}. …"))
                acts.isNotEmpty() -> Reply.Do(acts.take(12))
                text.isNotBlank() -> { keep(a.text, text); Reply.Ends(a.done(text, "${talk.name}, ${time(said.ms)}" + if (said.cut) ". The end was cut off" else "")) }
                else -> Reply.Ends(a.no("${talk.name} suggested something Tara can't do."))
            }
        }
        return Reply.Ends(a.no("${talk.name} suggested something Tara can't do."))
    }

    private fun remember(q: Line, said: String) { past += q; past += Line("assistant", Brain.clean(said).trim().take(1500)); while (past.size > 12) past.removeAt(0); pastAt = SystemClock.elapsedRealtime() }

    /** Asked once for each part of the phone, with what will be sent and what is taken out first. Can be taken back in Settings. */
    private suspend fun allowed(a: Act, about: About, what: String): Boolean {
        if (about in store.prefs.value.shares) return true
        if (runner.unattended()) return false
        val warn = if (about == About.LENS) " The picture goes to Google, just as when you use Lens yourself." else if (talk.link?.url == Wire.FREEAI) " Some of the free models behind FreeAI may learn from what they're sent." else ""
        val yes = runner.confirm(Check(a, "Show ${if (about == About.LENS) "Google Lens" else helper} ${about.what}?", if (about == About.LENS) "$what.$warn" else "$what. Codes, card numbers, phone numbers and email addresses are taken out first.$warn", "Show it"))
        if (yes) store.prefs.change { it.copy(shares = it.shares + about) }
        return yes
    }

    private suspend fun left(a: Act) = if (runner.unattended()) a.no("Ask Tara for this once yourself, so you can allow it.") else Outcome(a, Status.STOPPED, "Left as it was", null)

    /** Settles the question of what may be shown before something is left to run by itself. */
    suspend fun permit(a: Act.Ask): Boolean = when (a.about) {
        null, About.CLIP -> true
        else -> allowed(a, a.about!!, if (a.about == About.INBOX) "The notifications you have at that moment" else "The text on the screen at that moment")
    }

    /** The answer isn't on the page that is open, but it could be somewhere in the app. */
    private var further = false

    private suspend fun quote(a: Act.Ask, about: About): Outcome {
        val body: String; val what: String
        when (about) {
            About.INBOX -> {
                if (!Notices.on) return a.needs(Need.NOTICES, "Tara has to see your notifications for this")
                val n = Notices.all().filter { !it.title.isBlank() || !it.text.isBlank() }.take(40)
                if (n.isEmpty()) return a.done("All clear", "You have no notifications")
                body = n.joinToString("\n") { "${it.app} | ${it.title}: ${it.text.take(500)}" }; what = "${n.size} notification${if (n.size == 1) "" else "s"}"
            }
            About.CLIP -> { body = Tara.phone.clip()?.takeIf { it.isNotBlank() } ?: return a.no("Nothing is copied right now."); what = "The ${body.length} characters you copied" }
            About.EARLIER -> {
                val h = Hands.ready() ?: return a.needs(Need.HANDS, "Tara has to see the screen for this")
                val g = h.gaze.past.takeLast(8)
                if (g.isEmpty()) return a.no(if (store.prefs.value.awake) "Tara hasn't seen anything yet." else "Tara only remembers what she saw while she is awake. Wake her with the button on the home screen.")
                val now = System.currentTimeMillis()
                body = g.reversed().joinToString("\n\n") { x -> "${Say.span(((now - x.at) / 1000).coerceAtLeast(1))} ago, in ${x.app}:\n" + x.lines.take(40).joinToString("\n") }; what = "The last ${g.size} screens Tara saw"
            }
            About.PICTURE, About.LENS -> return a.no("Ask about this screen instead.")
            About.SCREEN -> {
                val h = Hands.ready() ?: return a.needs(Need.HANDS, "Tara has to see the screen for this")
                if (Door.activity !is dev.tara.app.AskActivity) Door.stepAside()
                h.patient(); val p = h.page() ?: return a.no("There's nothing on screen to read.")
                p.no?.let { return a.no(it) }
                // A photo, a video or a game has no words. FreeAI looks at a picture of it instead.
                if (p.lines.size < 3 && h.eyes.able && (talk.sees || sight.able)) return picture(a, h, p.app)
                if (p.lines.isEmpty()) return a.no("${p.app} doesn't share any text Tara can read.")
                body = "App: ${p.app}\n" + p.lines.joinToString("\n"); what = "The text on this ${p.app} screen"
            }
        }
        if (!allowed(a, about, what)) return left(a)
        val shield = Shield(); val brain = brain()
        val hidden = shield.hide(body)
        val here = if (about == About.SCREEN) runner.front()?.label else null
        val able = here != null && Hands.live?.eyes?.able == true && (talk.sees || sight.able)
        val lines = if (here != null) brain.here(shield.hide(a.text), here, hidden, place = Tara.errands.country, before = runner.lately(runner.live.value?.id ?: 0).map(shield::hide), sees = able) else brain.about(shield.hide(a.text), about.what, hidden, place = Tara.errands.country)
        val said = talk.ask(lines, 4000, a.text, what, work = able && Brain.visual(a.text)) { raw -> val t = Brain.clean(raw, open = true); if (here == null || t.trim().length > Brain.ELSEWHERE.length + 2 && !Brain.elsewhere(t) && !Brain.seen(t)) runner.words(shield.reveal(Brain.tidy(t))) }
        if (said !is Said.Words) return a.no(talk.explain((said as Said.Failed).trouble))
        if (able && Brain.seen(said.text)) return picture(a, Hands.ready() ?: return a.no("Tara has no screen access."), here!!)
        if (here != null && Brain.elsewhere(said.text)) { android.util.Log.i("Tara", "Not on this page, looking further in $here"); further = true; return a.done("", null) }
        val text = shield.reveal(Brain.tidy(Brain.clean(said.text)))
        if (about != About.CLIP) { fresh(); remember(Line("user", shield.hide(a.text)), said.text); keep(a.text, text) }
        return a.done(text, "${talk.name}, ${time(said.ms)}" + if (shield.hidden > 0) ". ${shield.hidden} private ${if (shield.hidden == 1) "number was" else "numbers were"} left out" else "")
    }

    /** Writes the message someone described. Null when that didn't work out. */
    suspend fun phrase(words: String, to: String): String? {
        if (talk.link == null) return null
        val shield = Shield(); runner.saying("Writing it")
        val said = talk.ask(brain().phrase(shield.hide(words), to), 1500, words, "What you want to say", work = true, heat = .5) as? Said.Words ?: return null
        return shield.reveal(Brain.tidy(Brain.clean(said.text))).trim().removeSurrounding("\"").removeSurrounding("“", "”").trim().takeIf { it.isNotBlank() && it.length < 1200 && !Regex("""\[[A-Za-z' ]+]""").containsMatchIn(it) }
    }

    /** Answers a question about something only a picture can show. */
    val sight = Sight(Tara.app)

    private suspend fun picture(a: Act.Ask, h: Hands, app: String): Outcome {
        if (!talk.sees) return throughLens(a, h, app)
        if (!allowed(a, About.PICTURE, "A small picture of this $app screen")) return left(a)
        val p = h.eyes.photo() ?: return a.no(if (h.eyes.sealed) "$app doesn't allow pictures of its screen." else "Tara couldn't take a picture of the screen.")
        val image = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { h.eyes.small(p, h.see()?.scene, 480) }
        val said = talk.ask(brain().look(a.text, app, image), 1500, a.text, "A picture of this $app screen") { raw -> runner.words(Brain.tidy(Brain.clean(raw, open = true))) }
        return if (said is Said.Words) a.done(Brain.tidy(Brain.clean(said.text)), "${talk.name}, ${time(said.ms)}, from a picture") else a.no(talk.explain((said as Said.Failed).trouble))
    }

    /** Google Lens looks, and FreeAI puts what it found into an answer. */
    private suspend fun throughLens(a: Act.Ask, h: Hands, app: String): Outcome {
        val (lines, why) = lens(a, h, a.text) ?: return left(a)
        if (lines.isEmpty()) return a.no(why)
        val shield = Shield(); val said = talk.ask(brain().about(shield.hide(a.text), "what Google Lens says about the picture they are looking at in $app", shield.hide(lines.joinToString("\n")), place = Tara.errands.country), 1500, a.text, "What Google Lens found") { raw -> runner.words(shield.reveal(Brain.tidy(Brain.clean(raw, open = true)))) }
        return if (said is Said.Words) a.done(shield.reveal(Brain.tidy(Brain.clean(said.text))), "Seen by Google Lens") else a.done(lines.take(4).joinToString("\n"), "Seen by Google Lens")
    }

    /** Shows the picture on the screen to Google Lens. The lines it answered, or why there are none. Null when that isn't wanted. */
    suspend fun lens(a: Act, h: Hands, question: String): Pair<List<String>, String>? {
        if (!allowed(a, About.LENS, "What you see in the video or photo right now")) return null
        runner.saying("Looking at the picture")
        val p = h.eyes.photo() ?: return emptyList<String>() to (if (h.eyes.sealed) "This app doesn't allow pictures of its screen." else "Tara couldn't take a picture of the screen.")
        val lines = sight.ask(h, sight.frame(p, h.see()?.scene), question)
        return lines to "Google Lens didn't recognise anything."
    }

    /** Works out the steps of a routine from a description. Nothing is carried out. */
    suspend fun plan(text: String): Pair<List<Act>, String> {
        val shield = Shield(); val brain = brain()
        val said = talk.ask(brain.ask(shield.hide(text), place = Tara.errands.country), 1500, text, "What you typed")
        if (said !is Said.Words) return emptyList<Act>() to talk.explain((said as Said.Failed).trouble)
        val acts = brain.hear(shield.reveal(said.text), false).first.filterIsInstance<Wish.Do>().flatMap { it.acts }
        return acts to "${talk.name} couldn’t turn that into steps. Say what should happen, such as “silent mode and open Kindle”."
    }

    // ---- Writing ----

    suspend fun rewrite(a: Act.Rewrite): Outcome {
        val h = Hands.ready() ?: return a.needs(Need.HANDS, "Tara has to reach the box you're typing in")
        if (talk.link == null) return missing(a)
        Door.stepAside()
        val p = h.pad() ?: return a.no("There's no text box here to change.")
        p.no?.let { return a.no(it) }
        if (p.text.isBlank()) return a.no("That text box is empty. Write something first.")
        if (!allowed(a, About.SCREEN, "The text you're writing, and the screen when you ask about it")) return left(a)
        val shield = Shield()
        val said = talk.ask(brain().rewrite(shield.hide(p.text), a.how), 4000, a.how, "The text you were writing", heat = .4) { raw -> runner.words(shield.reveal(plain(raw, open = true))) }
        if (said !is Said.Words) return a.no(talk.explain((said as Said.Failed).trouble))
        if (said.cut) return a.no("The new text came back unfinished, so yours was left alone.")
        val new = shield.reveal(plain(said.text))
        if (new.isBlank()) return a.no("Nothing came back, so your text was left alone.")
        if (new.trim() == p.text.trim()) return a.done(new, "It was already fine")
        // Someone may have typed on while the answer was on its way.
        val now = h.pad()
        if (now == null || now.app != p.app || now.text != p.text) return a.no("You changed the text in the meantime, so Tara left it alone. Ask again.")
        val o = h.write(a, now, new)
        return if (o.status == Status.DONE) a.done(new, "${talk.name}, ${time(said.ms)}. Read it before you send it", Undo.Text(p.app, p.text, new)) else o
    }

    private fun plain(raw: String, open: Boolean = false): String = Brain.clean(raw, open).trim().let { s -> if (s.length > 1 && (s.first() == '"' && s.last() == '"' || s.first() == '“' && s.last() == '”') && s.count { it == '"' } <= 2) s.substring(1, s.length - 1) else s }

    /** Rewrites words that were handed over directly, from the text selection menu. */
    suspend fun reword(text: String, how: String, tell: (String) -> Unit): Outcome {
        val a = Act.Rewrite(how)
        if (talk.link == null) return missing(a)
        val shield = Shield()
        val said = talk.ask(brain().rewrite(shield.hide(text), how), 4000, how, "The text you selected", heat = .4) { raw -> tell(shield.reveal(plain(raw, open = true))) }
        return if (said is Said.Words) a.done(shield.reveal(plain(said.text)), "${talk.name}, ${time(said.ms)}") else a.no(talk.explain((said as Said.Failed).trouble))
    }

    suspend fun explain(text: String, question: String, tell: (String) -> Unit): Outcome {
        val a = Act.Ask(question)
        if (talk.link == null) return missing(a)
        val shield = Shield(); val brain = brain()
        val said = talk.ask(brain.about(shield.hide(question), "some text they selected", shield.hide(text), place = Tara.errands.country), 4000, question, "The text you selected") { raw -> tell(shield.reveal(Brain.tidy(Brain.clean(raw, open = true)))) }
        return if (said is Said.Words) a.done(shield.reveal(Brain.tidy(Brain.clean(said.text))), "${talk.name}, ${time(said.ms)}") else a.no(talk.explain((said as Said.Failed).trouble))
    }

    /** Writes a reply to the latest message. It only goes out after the person has read it and said yes. */
    suspend fun draft(a: Act.Draft): Outcome {
        if (talk.link == null) return missing(a)
        // The conversation they are looking at comes first, then the latest notification.
        val chat = worker.chat(a.who); val n = if (chat == null && Notices.on) Notices.target(a.who) else null
        if (chat == null && n == null) return if (!Notices.on) a.needs(Need.NOTICES, "Tara has to see the message to answer it") else a.no(if (a.who != null) "There's no message from ${a.who} waiting for a reply." else "There's no message waiting for a reply.")
        val name = chat?.name ?: n!!.title
        if (!allowed(a, if (chat != null) About.SCREEN else About.INBOX, if (chat != null) "The last messages on this screen" else "The message from $name")) return left(a)
        val shield = Shield()
        val lines = (chat?.lines?.takeLast(8) ?: n!!.text.lines().filter { it.isNotBlank() }).map(shield::hide)
        if (a.how.isNullOrBlank()) {
            // Whether it's a yes or a no is theirs to say. Picking one is the yes to sending exactly that.
            val some = (talk.ask(brain().replies(name, lines), 1400, "Replies to $name", if (chat != null) "The last messages with $name" else "The message from $name", heat = .5, work = true) as? Said.Words)?.let { Brain.choices(it.text).map(shield::reveal) }.orEmpty()
            if (some.size > 1) {
                val text = (runner.ask(p = Pick("Send which one to $name?", some.map { Row(it) }, "Not now")) as? Int)?.let(some::getOrNull) ?: return left(a)
                val reply = Act.Reply(a.who ?: name, text)
                return if (chat != null) worker.send(reply, chat, text) else Notices.reply(reply)
            }
        }
        val said = talk.ask(brain().draft(name, lines, a.how?.let(shield::hide)), 2000, "Reply to $name", if (chat != null) "The last messages with $name" else "The message from $name", heat = .6) { raw -> runner.words(shield.reveal(plain(raw, open = true))) }
        if (said !is Said.Words) return a.no(talk.explain((said as Said.Failed).trouble))
        val text = shield.reveal(plain(said.text))
        runner.words(null)
        if (text.isBlank()) return a.no("Nothing came back. Try again.")
        val reply = Act.Reply(a.who ?: name, text)
        val go = runner.ask(Check(reply, "Reply to $name", "“$text”", "Send it", edit = "reply to $name saying $text"))
        return if (go != true) left(a) else if (chat != null) worker.send(reply, chat, text) else Notices.reply(reply)
    }

    // ---- Work inside apps ----

    val worker = Worker(runner, store, talk)
    /** Takes a picture to other apps. */
    val herald = Herald(runner, store)
    private val player = Player(runner, store, talk, worker)

    /** A job the person described themselves: in an app they named, or on whatever is in front of them. */
    suspend fun job(a: Act.Job): Reply {
        // What she doesn't find in the app and the phone can do another way, it does that way as long as nobody is connected who could look at the app.
        val r = work(a, a.goal, a.app, a.id, Shield()); val or = a.or
        // "The Telangana article" is no app that is missing here, but something she didn't find.
        return if (talk.link == null && or != null && !(or is Act.Open && or.id == null) && r is Reply.Ends && r.outcome.need == Need.MODEL && runner.live.value?.steps.isNullOrEmpty()) Reply.Do(listOf(or)) else r
    }

    private suspend fun work(a: Act, goal: String, app: String?, id: String?, shield: Shield): Reply {
        if (Hands.ready() == null) return Reply.Ends(a.needs(Need.HANDS, "Tara has to use the screen for this"))
        Door.stepAside()
        return worker.work(a, goal, app, id, shield, { about, what -> allowed(a, about, what) })
    }

    /** Whether a chess board can be seen right now. */
    suspend fun board(): Boolean = player.board()
    /** Whether the page in front is about chess, even if its board is out of sight. */
    fun chessy(): Boolean = player.chessy()

    suspend fun game(a: Act.Game): Reply {
        if (Hands.ready() == null) return Reply.Ends(a.needs(Need.HANDS, "Tara has to see the game and move the pieces"))
        Door.stepAside()
        return player.play(a) { about, what -> allowed(a, about, what) }
    }

    /** Shows where something is. What Android has no name for, FreeAI finds in a picture. */
    suspend fun point(a: Act.Point, h: Hands): Outcome {
        a.id?.let { id -> if (h.front() != id) { val o = h.touch(Act.Touch(dev.tara.engine.SkillStep(dev.tara.engine.Does.OPEN, id, a.app ?: id))).first; if (o.status != Status.DONE) return o.copy(act = a) } }
        val o = h.does(a)
        if (o.status != Status.FAILED || talk.link == null || !h.eyes.able) return o
        if (!allowed(a, About.PICTURE, "A small picture of this screen")) return left(a)
        val p = h.eyes.photo() ?: return o
        val image = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { h.eyes.small(p, h.see()?.scene) }
        val said = talk.ask(listOf(Line("user", "This is a phone's screen. Where is: ${a.label}? Reply with one line only, tap X Y: what it is. X runs from 0 at the left edge to 1000 at the right, Y from 0 at the top to 1000 at the bottom, for the middle of it. If it isn't there, reply: none", image)), 120, "Where is ${a.label}", "A picture of this screen") as? Said.Words ?: return o
        val spot = brain().hear(said.text, true).first.firstNotNullOfOrNull { it as? Wish.Spot } ?: return o
        val x = p.left + (spot.x / 1000 * p.width).toInt(); val y = p.top + (spot.y / 1000 * p.height).toInt(); val r = p.width / 14
        h.buddy.ring(dev.tara.engine.Box(x - r, y - r, x + r, y + r))
        return a.done(spot.label.ifBlank { a.label }.replaceFirstChar(Char::uppercase), "Here. Tara left it for you to press")
    }

    /** Something to stick on a photo that she has no sticker for. Null when nothing came of it. */
    suspend fun sticker(what: String): String? {
        val said = talk.ask(Sketch.ask("only this one thing, big and by itself on an empty transparent page, as a sticker for a photo, without any background or frame: ${what.take(200)}", false), 5000, "Draw ${what.take(60)}", "What to draw", work = true, heat = .5) { }
        val svg = (said as? Said.Words)?.text?.substringAfterLast("</think>")?.let { t -> t.substring(t.indexOf("<svg").coerceAtLeast(0)) } ?: return null
        return svg.takeIf { Sketch.read(it).size >= 2 }
    }

    /** Draws a picture on Tara's own page, line by line as FreeAI thinks of them. */
    suspend fun draw(a: Act.Draw): Outcome {
        if (talk.link == null) return missing(a)
        if (a.here) return drawHere(a)
        val before = if (a.again) runner.lastArt()?.let(store::art) else null
        runner.saying("Thinking of the picture")
        val said = talk.ask(Sketch.ask(a.what, false, before, a.wish), 7000, "Draw ${a.what}", if (before != null) "The drawing and what to change" else "What to draw", work = true, heat = .6) { raw -> if (raw.endsWith(">") || raw.length % 7 == 0) Sketch.read(raw).takeIf { it.isNotEmpty() }?.let(runner::art) }
        if (said !is Said.Words) return a.no(talk.explain((said as Said.Failed).trouble))
        val all = Sketch.read(said.text)
        if (all.size < 3) return a.no("Nothing came of that drawing. Try again, or say it another way.")
        runner.art(all)
        val title = (if (a.again) a.what else a.what.replace(Regex("(?i)^(me |a picture of |a drawing of )+"), "")).trimEnd('.', '!').replaceFirstChar(Char::uppercase)
        return a.done(title, "${talk.name}, ${Say.count(all.size.toLong(), "line")} in ${time(said.ms)}").copy(art = store.keep(said.text.substringAfterLast("</think>").let { t -> t.substring(t.indexOf("<svg").coerceAtLeast(0)) }, secret.value))
    }

    /** Draws with a finger on the canvas that is open. The first lines go down while the rest are still being thought of. */
    private suspend fun drawHere(a: Act.Draw): Outcome {
        val h = Hands.ready() ?: return a.needs(Need.HANDS, "Tara draws with her finger, so she has to touch the screen")
        Door.stepAside(); h.settle()
        val s = h.patient()?.scene ?: return a.no("There's nothing on screen to draw on.")
        s.offLimits()?.let { return a.no(it) }
        val c = s.canvas?.box ?: s.clearing ?: return a.no("There's no empty canvas on this screen. Open a drawing app first.")
        val was = h.eyes.photo()?.pixels(4)?.digest()
        runner.saying("Thinking of the picture"); runner.handsOn = true
        val side = minOf(c.width, c.height) * .88f; val x0 = c.left + (c.width - side) / 2; val y0 = c.top + (c.height - side) / 2
        var made = 0; var failed: Said.Failed? = null
        h.buddy.avoid(c.top..c.bottom)
        try {
            coroutineScope {
                val lines = Channel<FloatArray>(Channel.UNLIMITED)
                launch {
                    var sent = 0
                    fun more(raw: String) { val l = Sketch.lines(Sketch.read(raw)); while (sent < l.size) lines.trySend(l[sent++]) }
                    val said = talk.ask(Sketch.ask(a.what, true), 5000, "Draw ${a.what}", "What to draw", work = true, heat = .6) { raw -> if (raw.endsWith(">")) more(raw) }
                    if (said is Said.Words) more(said.text) else failed = said as Said.Failed
                    lines.close()
                }
                for (l in lines) {
                    runner.breathe(); runner.saying("Drawing")
                    val at = IntArray(l.size) { i -> if (i % 2 == 0) (x0 + l[i] / 1000 * side).toInt().coerceIn(c.left + 6, c.right - 6) else (y0 + l[i] / 1000 * side).toInt().coerceIn(c.top + 6, c.bottom - 6) }
                    var long = 0.0; for (i in 2 until at.size step 2) long += kotlin.math.hypot((at[i] - at[i - 2]).toDouble(), (at[i + 1] - at[i - 1]).toDouble())
                    h.stroke(at, (long / 2.6).toLong().coerceIn(110, 1100)); made++
                    if (made % 6 == 0) runner.step(Say.count(made.toLong(), "line"), true)
                }
            }
        } finally { h.buddy.avoid(null) }
        failed?.let { if (made == 0) return a.no(talk.explain(it.trouble)) }
        if (made == 0) return a.no("Nothing came of that drawing. Try again, or say it another way.")
        val now = h.eyes.photo()?.pixels(4)?.digest()
        if (was != null && now != null && dev.tara.engine.play.Pixels.changed(was, now) < .002f) return a.no("This app didn't take Tara's lines. Choose a pen there first.")
        return a.done("Drew ${a.what}", "${Say.count(made.toLong(), "line")} with one finger")
    }

    /**
     * Turns "when the download finishes" into words to look out for on the screen, so the watching itself needs nobody.
     * What can't be told by words alone is judged by FreeAI each time the screen changes.
     */
    suspend fun lookout(a: Act.Watch): Outcome {
        val h = Hands.ready() ?: return a.needs(Need.HANDS, "Tara has to see the screen to notice this")
        Door.stepAside(); h.settle()
        val s = h.patient()?.scene ?: return a.no("There's nothing on screen to watch.")
        s.offLimits()?.let { return a.no(it) }
        val there = h.lines(s, 60)
        val said = Regex("[“\"]([^”\"]{2,60})[”\"]").find(a.what)?.groupValues?.get(1)
        val post = if (said != null) dev.tara.app.phone.Lookout(a.what, listOf(said), emptyList(), null, a.acts, there.toSet())
        else {
            if (talk.link == null) return missing(a)
            if (!allowed(a, About.SCREEN, "The text on this screen, to know what to look for")) return left(a)
            val c = cues(a.what, s, there) ?: return a.no("${talk.name} didn't answer. Ask again in a moment, or say which words will show up.")
            if (c.now) return a.done(a.what.replaceFirstChar(Char::uppercase), "It already says so")
            if (c.come.isEmpty() && c.go.isEmpty()) return a.no("Tara can't tell from this screen when that has happened. Say which words will show up.")
            lookout(a.what, a.acts, s, there, c.come, c.go)
        }
        h.gaze.post(post)
        return a.done("Watching", "Tara tells you when ${a.what}" + if (post.come.isNotEmpty()) ". She looks for “${post.come.first()}”" else "")
    }

    /** Nobody waits for something on their home screen, so from there every app counts. */
    private fun lookout(what: String, acts: List<Act>, s: dev.tara.engine.Scene, there: List<String>, come: List<String>, go: List<String>, tries: Int = 0) = dev.tara.app.phone.Lookout(what, come, go.filter { g -> there.any { it.contains(g, true) } },
        s.app.takeIf { Hands.live?.home(it) != true }, acts, there.filter { t -> come.any { t.contains(it, true) } }.toSet(), tries)
    private suspend fun cues(what: String, s: dev.tara.engine.Scene, there: List<String>): Brain.Cues? {
        val shield = Shield(); val app = Tara.apps.label(s.app)
        val r = talk.ask(brain().lookout(shield.hide(what), app, there.map(shield::hide)), 900, what, "The text on this $app screen", work = true) as? Said.Words ?: return null
        return brain().cues(shield.reveal(r.text))
    }
    /** Something she kept an eye on is gone. Whether that was it, the page itself has to say. Null when it was, otherwise what to look out for next. */
    suspend fun happened(l: dev.tara.app.phone.Lookout, s: dev.tara.engine.Scene): dev.tara.app.phone.Lookout? {
        val h = Hands.live ?: return l; val there = h.lines(s, 60)
        val c = cues(l.what, s, there) ?: return lookout(l.what, l.acts, s, there, l.come, emptyList(), l.tries + 1)
        return if (c.now) null else lookout(l.what, l.acts, s, there, (l.come + c.come).distinct().take(10), if (l.tries > 12) emptyList() else c.go, l.tries + 1)
    }

    /** Writes a new email or letter. Sending it is left to the person, in their own mail app. */
    suspend fun compose(a: Act.Compose): Outcome {
        if (talk.link == null) return a.or?.let { runner.does(it, dev.tara.app.data.By.YOU) } ?: missing(a)
        val shield = Shield()
        val said = talk.ask(brain().compose(shield.hide(a.how), store.prefs.value.know), 1500, a.how, "What you asked it to write", heat = .5) { raw -> runner.words(shield.reveal(plain(raw, open = true))) }
        if (said !is Said.Words) return a.no(talk.explain((said as Said.Failed).trouble))
        val text = shield.reveal(plain(said.text)).trim(); if (text.isBlank()) return a.no("Nothing came back. Try again.")
        val m = Regex("(?i)^\\s*subject\\s*:\\s*(.+?)\\s*\\n+([\\s\\S]+)$").find(text)
        return a.done(text, "${talk.name}, ${time(said.ms)}. Read it before you send it").copy(mail = dev.tara.app.data.Mail(a.who, m?.groupValues?.get(1), m?.groupValues?.get(2) ?: text))
    }
}
