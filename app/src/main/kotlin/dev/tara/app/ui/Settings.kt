package dev.tara.app.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.Tara
import dev.tara.app.data.Look
import dev.tara.app.data.Need
import dev.tara.app.data.Prefs
import dev.tara.app.phone.Hands
import dev.tara.engine.About
import dev.tara.engine.Domain
import dev.tara.engine.Say
import kotlinx.coroutines.launch

private val Need.look: Pair<Glyph, Domain>
    get() = when (this) {
        Need.SETTINGS -> Glyph.SUN to Domain.LIGHT; Need.QUIET -> Glyph.MOON to Domain.SOUND; Need.NOTICES -> Glyph.BELL to Domain.PEOPLE; Need.HANDS -> Glyph.TAP to Domain.APPS; Need.CONTACTS -> Glyph.PERSON to Domain.PEOPLE
        Need.CALLS -> Glyph.CALL to Domain.PEOPLE; Need.CALENDAR -> Glyph.CALENDAR to Domain.TIME; Need.MIC -> Glyph.MIC to Domain.SOUND; Need.POST -> Glyph.BELL to Domain.TIME; Need.ALARMS -> Glyph.ALARM to Domain.TIME; Need.BLUETOOTH -> Glyph.BLUETOOTH to Domain.APPS
        Need.PLACE -> Glyph.PIN to Domain.PLACES; Need.ONLINE -> Glyph.CLOUD to Domain.PLACES; Need.MODEL -> Glyph.HELP to Domain.ANSWERS; Need.STAY -> Glyph.SUN to Domain.TIME; Need.CAMERA -> Glyph.CAMERA to Domain.PLACES; Need.PHOTOS -> Glyph.BRUSH to Domain.PLACES
    }

/** The English someone speaks. She only offers English, the first one is what she starts with. */
internal val TONGUES = listOf("en-IN" to "English (India)", "en-US" to "English, US", "en-GB" to "English, UK")

/** One of a few choices on a line, the chosen one in ink. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choice(options: List<Pair<T, String>>, now: T, pick: (T) -> Unit) = FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
    val p = LocalPaints.current
    options.forEach { (v, label) ->
        val on = v == now
        Box(Modifier.hit(label, Role.RadioButton, round = 16.dp) { pick(v) }.clip(RoundedCornerShape(16.dp)).background(if (on) p.ink else p.sunk).padding(horizontal = 18.dp, vertical = 14.dp).semantics { selected = on }, Alignment.Center) { Words(label, style = Type.strong, color = if (on) p.base else p.ink) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Settings(connect: () -> Unit, ledger: () -> Unit, about: () -> Unit, foot: @Composable (ink: Color) -> Unit) {
    val p = LocalPaints.current
    val c = LocalContext.current
    val prefs by Tara.store.prefs.flow.collectAsStateWithLifecycle()
    val trips by Tara.store.ledger.flow.collectAsStateWithLifecycle()
    val hands by Hands.on.collectAsStateWithLifecycle()
    var beat by remember { mutableIntStateOf(0) }
    // Android's own pages change these, so they are read again on every return.
    LifecycleResumeEffect(Unit) { beat++; onPauseOrDispose { } }
    val needs = remember(beat, hands, prefs.online) { listOf(Need.HANDS, Need.NOTICES, Need.STAY, Need.SETTINGS, Need.QUIET, Need.MIC, Need.CAMERA, Need.PHOTOS, Need.CONTACTS, Need.CALENDAR, Need.POST, Need.ALARMS, Need.CALLS, Need.ONLINE, Need.PLACE).map { it to Allow.has(c, it) } }
    fun set(f: (Prefs) -> Prefs) { Tara.store.prefs.change(f) }

    Room("Settings", foot) {
        item(key = "ai") { Brain(prefs, connect) }
        item(key = "awake") {
            Column(Modifier.lane().padding(top = 30.dp)) {
                Head("While she is awake")
                Line("Listen and watch until I pause her", if (prefs.awake) "She hears you in every app and knows what is on the screen." else "She only hears and sees when you ask her something.", tail = { Lever(prefs.awake, "Listen and watch until I pause her") { on -> Tara.wake(on); if (on && !Tara.ears.allowed) (c as? Activity)?.let { Allow.ask(it, Need.MIC) } } })
                if (prefs.awake) Words((if (Tara.ears.local) "Sound never leaves the phone. " else "Sound becomes words through Android’s own speech service, which may use the internet. ") + "What was on the screen is kept for 15 minutes, in memory only." + if (prefs.link != null) " When she can’t tell whether a sentence was meant for her, its words go to ${prefs.link!!.provider}." else "", Modifier.padding(bottom = 10.dp), Type.small, p.soft)
                Line("Only answer to her name", "For noisy places. Say “Tara” first, every time.", tail = { Lever(prefs.byName, "Only answer to her name") { on -> set { it.copy(byName = on) } } })
            }
        }

        val missing = needs.filter { !it.second }
        if (missing.isNotEmpty()) {
            item(key = "want") { Column(Modifier.lane().padding(top = 30.dp, bottom = 4.dp)) { Head("Tara could also use"); Words("Each is asked for the first time it’s needed, so there’s no hurry.", Modifier.padding(top = 2.dp), color = p.soft) } }
            items(missing, key = { "n" + it.first }) { (n, _) -> Line(Allow.name(n), Allow.use(n), Modifier.lane(), lead = { Chit(n.look.first, p.of(n.look.second), false) }, tail = { Press("Allow") { (c as? Activity)?.let { Allow.ask(it, n) }; beat++ } }) }
            if (Allow.restricted(c) && missing.any { it.first == Need.HANDS || it.first == Need.NOTICES }) item(key = "restricted") {
                Column(Modifier.lane().padding(top = 6.dp)) { Words("If Android greys out a switch: open Tara’s app info, tap the three dots, choose Allow restricted settings, then try again.", style = Type.small, color = p.soft); Press("Open app info", Modifier.padding(top = 10.dp)) { (c as? Activity)?.let(Allow::appPage) } }
            }
        }
        val given = needs.filter { it.second }
        if (given.isNotEmpty()) {
            item(key = "have") { Head("Tara can use", Modifier.lane().padding(top = 30.dp, bottom = 4.dp)) }
            items(given, key = { "g" + it.first }) { (n, _) -> Line(Allow.name(n), Allow.use(n), Modifier.lane(), lead = { Chit(n.look.first, p.of(n.look.second), true) }, act = { if (n == Need.ONLINE) set { it.copy(online = false) } else (c as? Activity)?.let { if (n == Need.HANDS || n == Need.NOTICES || n == Need.SETTINGS || n == Need.QUIET) Allow.ask(it, n) else Allow.appPage(it) } }) { Words(if (n == Need.ONLINE) "Turn off" else "Change", style = Type.smallStrong, color = p.soft) } }
        }

        item(key = "sending") { Line("Ask before sending a message", "She shows who it goes to and what it says, and one yes sends it. Without this she sends at once.", Modifier.lane(), tail = { Lever(prefs.sendAsk, "Ask before sending a message") { on -> set { it.copy(sendAsk = on) } } }) }
        item(key = "careful") { Line("Ask before every press", "In other apps Tara shows each tap and waits for your yes. Posting and deleting always wait, whatever this says.", Modifier.lane(), tail = { Lever(prefs.careful, "Ask before every press") { on -> set { it.copy(careful = on) } } }) }
        item(key = "know") {
            var add by remember { mutableStateOf("") }
            Column(Modifier.lane().padding(top = 26.dp)) {
                Head("What she keeps in mind")
                Words("She follows these whenever FreeAI helps. You can also just tell her: “from now on, use Blinkit for groceries”.", Modifier.padding(top = 2.dp, bottom = 8.dp), color = p.soft)
                prefs.know.forEach { k -> Line(k, lead = { Chit(Glyph.NOTE, p.of(Domain.ANSWERS), true) }) { Round(Glyph.CLOSE, "Forget this", icon = 18.dp) { set { it.copy(know = it.know - k) } } } }
                Row(verticalAlignment = Alignment.CenterVertically) { val put = { if (add.isNotBlank()) { val t = add.trim(); set { it.copy(know = (it.know - t + t).takeLast(30)) }; add = "" } }; Field(add, "Something about you or how you like things", Modifier.weight(1f), done = put) { add = it }; if (add.isNotBlank()) Round(Glyph.PLUS, "Add", Modifier.padding(start = 8.dp), back = p.star, ink = p.onStar, size = 52.dp) { put() } }
            }
        }
        item(key = "star") {
            Column(Modifier.lane().padding(top = 30.dp)) {
                Head("The floating star")
                Line("Keep Tara on screen", if (hands) "Tap her in any app to ask. Hold her to pause or wake her. Drag her anywhere." else "She needs screen access to float over other apps.", tail = { Lever(prefs.companion, "Keep Tara on screen") { on -> set { it.copy(companion = on) }; Hands.live?.buddy?.refresh() } })
                if (dev.tara.app.phone.Widget.canPin(c)) Line("On the home screen", "A widget to talk or type to her, with two ideas for right now", tail = { Press("Add") { dev.tara.app.phone.Widget.pin(c) } })
            }
        }
        item(key = "voice") {
            Column(Modifier.lane().padding(top = 26.dp)) {
                Head("The English you speak")
                Choice(TONGUES, prefs.tongue) { v -> set { it.copy(language = v) } }
                VoicePractice()
                // Read again on every return, because Android fetches the pack in its own time.
                LaunchedEffect(beat, prefs.tongue) { Tara.ears.pack() }; val more by Tara.ears.second.collectAsStateWithLifecycle()
                if (more) Line("A second ear", "Android can listen along, without internet, and the two help each other out. It needs its own language pack for that, about 110 MB.", tail = { Press("Get it") { Tara.ears.pack(true) } })
            }
        }
        item(key = "look") {
            Column(Modifier.lane().padding(top = 30.dp)) {
                Head("Look")
                Choice(listOf(Look.SYSTEM to "Like the phone", Look.LIGHT to "Light", Look.DARK to "Dark"), prefs.look) { v -> set { it.copy(look = v) } }
                Line("Less movement", "Things change without sliding or bouncing", Modifier.padding(top = 6.dp), tail = { Lever(prefs.calm, "Less movement") { on -> set { it.copy(calm = on) } } })
            }
        }
        item(key = "private") {
            Column(Modifier.lane().padding(top = 26.dp)) {
                Head("Private things")
                val week = trips.filter { System.currentTimeMillis() - it.at < 7 * 86_400_000L }
                Line("What left this phone", if (week.isEmpty()) "Nothing this week" else "${Say.count(week.size.toLong(), "request")} this week", act = ledger) { Icon(Glyph.FORWARD, color = p.soft, size = 20.dp) }
                if (prefs.link != null) {
                    val who = prefs.link!!.provider.let { if (it == "Your own model") "your own model" else it }
                    listOf(About.INBOX to "Let $who read notifications", About.SCREEN to "Let $who read the screen", About.PICTURE to "Let $who see pictures of the screen", About.LENS to "Let Google Lens see the picture on the screen").forEach { (a, title) -> Line(title, if (a == About.LENS) "Only when you ask about a video or a photo" else if (a == About.PICTURE) "Only for games, drawings and photos, with private text painted over" else "Only when you ask, without codes or numbers", tail = { Lever(a in prefs.shares, title) { on -> set { it.copy(shares = if (on) it.shares + a else it.shares - a) } } }) }
                }
                val known by Tara.store.reflexes.flow.collectAsStateWithLifecycle(); val told by Tara.store.answers.flow.collectAsStateWithLifecycle(); val maps by Tara.store.maps.flow.collectAsStateWithLifecycle()
                val here = androidx.compose.ui.platform.LocalContext.current; val slides = remember { runCatching { android.provider.Settings.Global.getFloat(here.contentResolver, "transition_animation_scale", 1f) }.getOrDefault(1f) > 0f }
                if (slides) Line("Make everything faster", "Every page slides in, and that takes a third of a second each time. Tara can turn these animations off in Android's accessibility settings, for all apps. You find them there if you want them back.", tail = { Press("Turn off") { Tara.runner.begin("Turn off the animations", listOf(dev.tara.engine.Act.Job("Turn on remove animations", "Settings", "com.android.settings"))) } })
                Line("Get to know my apps", "While you use them she notes which button leads where. Only words the makers of an app have written on it, and only on this phone.", tail = { Lever(prefs.maps, "Get to know my apps") { on -> set { it.copy(maps = on) } } })
                val shots by Tara.store.shots.flow.collectAsStateWithLifecycle()
                if (shots.isNotEmpty()) Line("What stands on your screenshots", "She has read ${Say.count(shots.size.toLong(), "screenshot")}, so you can ask for one by its words. They stay on this phone.", tail = { Press("Forget") { Tara.store.shots.change { emptyList() } } })
                if (maps.isNotEmpty()) Line("Her maps", "She knows her way around ${maps.sortedByDescending { it.doors }.take(3).joinToString(", ") { Tara.apps.label(it.app) }}${if (maps.size > 3) " and ${Say.count(maps.size - 3L, "more app")}" else ""}: ${Say.count(maps.sumOf { it.rooms.size }.toLong(), "page")}, ${Say.count(maps.sumOf { it.doors }.toLong(), "button")}. Only what is written on buttons, and only on this phone.", tail = { Press("Forget") { Tara.store.maps.change { emptyList() } } })
                if (known.isNotEmpty() || told.isNotEmpty()) Line("What she knows by heart", "${Say.count(known.size.toLong(), "shortcut")} in your apps and ${Say.count(told.size.toLong(), "answer")} you gave. It makes her faster and stays on this phone.", tail = { Press("Forget") { Tara.store.reflexes.change { emptyList() }; Tara.store.answers.change { emptyList() } } })
                Line("Warn me about tricks", "New messages, and the ones you open, are checked on this phone for the usual scams: blocked accounts, stuck parcels, false police, PINs to receive money. Nothing is sent anywhere.", tail = { Lever(prefs.wary, "Warn me about tricks") { on -> set { it.copy(wary = on) } } })
                var sure by remember { mutableStateOf(false) }
                if (!sure) Line("Erase everything", "Routines, notes, activity, what she learned and your key", act = { sure = true }) { Icon(Glyph.TRASH, color = p.soft, size = 20.dp) }
                else Column(Modifier.padding(vertical = 12.dp)) { Words("This can’t be undone. Erase it all?", style = Type.line); Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(12.dp)) { Press("Erase", tone = Tone.STOP) { Tara.erase(); sure = false }; Press("Keep it") { sure = false } } }
            }
        }
        item(key = "fresh") {
            Line("Look for new versions", "When you open her and about once a day, on her page on GitHub. Nothing about you goes along.", Modifier.lane().padding(top = 26.dp), tail = { Lever(prefs.fresh, "Look for new versions") { on -> set { it.copy(fresh = on) }; Tara.updater.plan() } })
        }
        item(key = "about") { Line("About Tara", "Version ${dev.tara.app.BuildConfig.VERSION_NAME}, who makes her, and your data", Modifier.lane().padding(top = 14.dp), act = about) { Icon(Glyph.FORWARD, color = p.soft, size = 20.dp) } }
    }
}

/** FreeAI's place in the settings: pale until it is connected, solid once words have come back from it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Brain(prefs: Prefs, connect: () -> Unit) {
    val p = LocalPaints.current
    val g = p.of(Domain.ANSWERS)
    val scope = rememberCoroutineScope()
    val link = prefs.link
    var doing by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxWidth().card(if (link != null) g.solid else g.pale), Alignment.Center) {
        Tinted(if (link != null) g.on else g.deep) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 22.dp)) {
                Flex(if (link != null) "${link.provider} is connected" else "Connect FreeAI", Modifier.fillMaxWidth(), max = 46.sp, lines = 2, weight = 860f, title = true)
                Words(
                    doing ?: if (link != null) "Its quickest route starts answering in ${if (link.first < 1000) "${link.first}\u00a0ms" else "${Say.number(link.first / 1000.0, 1)}\u00a0s"}. It gets only what Tara can’t do alone." else "For questions, writing, summaries and jobs inside apps. Free, with no daily limit. Everything else already works without it.",
                    Modifier.padding(top = 6.dp)
                )
                FlowRow(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
                    if (link == null) Press("Connect", tone = Tone.MAIN) { connect() }
                    else {
                        Press("Find the quickest again", glyph = Glyph.BOLT, enabled = doing == null) {
                            doing = "Trying routes"
                            scope.launch {
                                val key = Tara.vault.get()
                                val (offers, _) = Tara.talk.check(link.url, key)
                                val (best, bad) = if (offers.isNotEmpty()) Tara.talk.settle(link, key, offers) { i, n -> doing = "Trying route $i of $n" } to null else Tara.talk.tune(link.url, key, offers, link.model) { _, _ -> }
                                if (best != null) { Tara.store.prefs.change { it.copy(link = best) }; doing = null } else doing = bad?.let(Tara.talk::explain)
                            }
                        }
                        Press("New key") { connect() }
                        Press("Disconnect") { Tara.vault.put(null); Tara.store.prefs.change { it.copy(link = null, shares = emptySet()) }; Tara.runner.agent.forget() }
                    }
                }
            }
        }
    }
}
