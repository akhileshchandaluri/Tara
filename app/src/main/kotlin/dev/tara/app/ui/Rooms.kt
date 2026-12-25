package dev.tara.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.Tara
import dev.tara.app.data.Lesson
import dev.tara.engine.Act
import dev.tara.engine.Domain
import dev.tara.engine.Names
import dev.tara.engine.Routine
import dev.tara.engine.Say
import dev.tara.engine.Trigger
import dev.tara.engine.domain
import kotlinx.coroutines.launch

/** A room reached from the four words at the bottom. Its name scrolls away with everything else in it. */
@Composable
fun Room(title: String, foot: @Composable (ink: Color) -> Unit, state: LazyListState = rememberLazyListState(), tail: (@Composable () -> Unit)? = null, note: (@Composable () -> Unit)? = null, /** Whether she sits on the roofs, or is already on the page. */ her: Boolean = true, content: LazyListScope.() -> Unit) {
    val p = LocalPaints.current
    val sky = LocalHeaven.current
    val d = LocalDensity.current
    val typing = WindowInsets.ime.getBottom(d) > 0
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val head = 196.dp + bar
    val star = remember { StarState() }; star.mood = Mood.IDLE; star.gaze = androidx.compose.ui.geometry.Offset(-.8f, .5f)
    /** Where the sheet of paper begins. It slides up over the town as the page is read. */
    val top = with(d) { head.toPx() }
    fun edge() = if (state.firstVisibleItemIndex == 0) top - state.firstVisibleItemScrollOffset else 0f
    val covered by remember { androidx.compose.runtime.derivedStateOf { edge() < with(d) { bar.toPx() } * .6f } }
    dev.tara.app.Bars(if (covered) p.dark else sky.dim); dev.tara.app.Feet(p.dark)
    Column(Modifier.fillMaxSize().background(p.base), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!covered) {
                Sky(sky, Modifier.fillMaxWidth().height(head + 44.dp).graphicsLayer { translationY = (edge() - top) * .45f }, ground = .46f)
                if (her) Box(Modifier.align(Alignment.TopEnd).padding(top = bar + 82.dp, end = 26.dp).graphicsLayer { translationY = (edge() - top) * .62f }) { Star(star, 78.dp) }
            }
            LazyColumn(Modifier.fillMaxSize().drawBehind { val y = edge(); val r = androidx.compose.ui.geometry.CornerRadius((34.dp.toPx()).coerceAtMost(y.coerceAtLeast(0f))); for (k in 1..4) drawRoundRect(Color.Black, androidx.compose.ui.geometry.Offset(0f, y - k * 3.dp.toPx()), size, r, alpha = .035f); drawRoundRect(p.base, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Size(size.width, size.height + 60.dp.toPx()), r) }, state, PaddingValues(bottom = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                item(key = "title") {
                    Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().height(head).padding(start = 24.dp, end = 20.dp, top = bar + 14.dp), verticalAlignment = Alignment.Top) { Flex(title, Modifier.weight(1f), color = sky.ink, max = 60.sp, lines = 1, weight = 880f, title = true); tail?.let { Spacer(Modifier.width(12.dp)); it() } }
                }
                item(key = "lip") { Spacer(Modifier.height(16.dp)) }
                content()
            }
            if (covered) Box(Modifier.fillMaxWidth().height(bar).background(p.base.copy(alpha = .95f)))
        }
        note?.invoke()
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)), horizontalAlignment = Alignment.CenterHorizontally) { if (!typing) foot(p.ink) }
    }
}

/** Keeps a line of a room to a comfortable width on tablets. */
fun Modifier.lane() = widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp)

/** A card cut from coloured paper. */
fun Modifier.card(color: Color, round: androidx.compose.ui.unit.Dp = 30.dp) = padding(horizontal = 14.dp, vertical = 6.dp).widthIn(max = 720.dp).clip(RoundedCornerShape(round)).background(color)
    .drawBehind { drawRect(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color.White.copy(alpha = .20f), Color.Transparent, Color.Black.copy(alpha = .05f)))); fibres(alpha = .16f) }

/** Something was just removed. Says so, and offers it back. */
@Composable
fun Gone(text: String, back: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(24.dp)).background(LocalPaints.current.ink).padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    val p = LocalPaints.current
    Words(text, Modifier.weight(1f).padding(vertical = 14.dp), Type.strong, p.base, lines = 2)
    Tinted(p.base) { Press("Undo", glyph = Glyph.UNDO, tone = Tone.QUIET) { back() } }
}

private fun nameOf(id: String) = Tara.store.routine(id)?.name ?: "Routine"
private fun ground(acts: List<Act>) = acts.firstOrNull()?.domain ?: Domain.APPS

/**
 * Every routine is a band of its own colour, pale because it is only a plan. Its steps are joined up like a
 * small constellation, so two routines never look the same and one glance says how long each is.
 */
@Composable
fun Routines(edit: (Routine) -> Unit, go: () -> Unit, foot: @Composable (ink: Color) -> Unit) {
    val p = LocalPaints.current
    val shelf by Tara.store.routines.flow.collectAsStateWithLifecycle()
    val lessons by Tara.store.lessons.flow.collectAsStateWithLifecycle()
    var gone by remember { mutableStateOf<Lesson?>(null) }
    val dropped by Tara.runner.dropped.collectAsStateWithLifecycle()
    fun fresh() = edit(Routine("r" + System.currentTimeMillis().toString(36), "", emptyList(), made = System.currentTimeMillis()))
    Room("Routines", foot, tail = { Round(Glyph.PLUS, "New routine", back = p.star, ink = p.onStar, size = 56.dp, icon = 24.dp) { fresh() } }, note = { dropped?.let { r -> Gone("Deleted ${r.name}") { Tara.runner.unforget() } } ?: gone?.let { l -> Gone("Forgot “${l.text}”") { Tara.store.lessons.change { it + l }; gone = null } } }) {
        if (shelf.routines.isEmpty()) item {
            Column(Modifier.lane().padding(top = 10.dp)) {
                Words("Several things under one name. Say the name anywhere and they all happen.", style = Type.line)
                Press("Make one", Modifier.padding(top = 18.dp), Glyph.PLUS, Tone.MAIN) { fresh() }
            }
        }
        items(shelf.routines, key = { it.id }) { r -> Band(r, { edit(r) }) { Tara.runner.begin(r.name, listOf(Act.Run(r.id))); go() } }
        if (lessons.isNotEmpty()) {
            item { Column(Modifier.lane().padding(top = 34.dp, bottom = 6.dp)) { Head("Learned from ${Tara.talk.name}"); Words("Worked out once. Tara does these alone now, at once and offline.", Modifier.padding(top = 2.dp), color = p.soft) } }
            items(lessons.asReversed(), key = { "l" + it.text }) { l ->
                Line(l.text.replaceFirstChar(Char::uppercase), if (l.inside) Say.count(l.acts.size.toLong(), "step") + " inside an app" else Say.several(l.acts, name = ::nameOf), Modifier.lane(), lead = { Chit(l.acts.first().glyph, p.of(ground(l.acts)), true) },
                    act = { Tara.runner.begin(l.text, l.acts, known = true); go() }) { Round(Glyph.TRASH, "Forget ${l.text}") { Tara.store.unlearn(l.text); gone = l } }
            }
        }
    }
}

@Composable
private fun Band(r: Routine, open: () -> Unit, play: () -> Unit) {
    val g = LocalPaints.current.of(ground(r.acts))
    Box(Modifier.fillMaxWidth().hit("Open ${r.name}", round = 30.dp, give = .98f, act = open).card(g.pale), Alignment.Center) {
        Tinted(g.deep) {
            Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 18.dp, top = 16.dp, bottom = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Flex(r.name, Modifier.fillMaxWidth(), max = 40.sp, min = 20.sp, lines = 2, weight = 840f)
                        val whenever = r.trigger?.let { Say.trigger(it) }
                        val word = if (r.takesItem) "Say “${r.name.lowercase()} ${r.sample?.lowercase() ?: "something"}”" else null
                        (listOfNotNull(whenever?.let { if (r.on) it else "$it, off for now" }, word).joinToString(". ")).takeIf { it.isNotEmpty() }?.let { Words(it, Modifier.padding(top = 3.dp), Type.small, lines = 2) }
                    }
                    Spacer(Modifier.width(14.dp))
                    if (!r.takesItem) Round(Glyph.PLAY, "Run ${r.name}", back = g.solid, ink = g.on, size = 56.dp, icon = 24.dp) { play() }
                }
                Joined(r.acts, Modifier.padding(top = 12.dp))
            }
        }
    }
}

/** The steps of a routine as a constellation. Each one's height comes from what it does, so the shape is its own. */
@Composable
fun Joined(acts: List<Act>, modifier: Modifier = Modifier) {
    val ink = LocalPaints.current.ink
    val show = acts.take(7)
    if (show.isEmpty()) return
    val lift = remember(acts) { show.mapIndexed { i, a -> if (show.size == 1) .5f else ((a.glyph.ordinal * 7 + i * 5) % 9) / 8f } }
    val step = 46.dp; val tile = 34.dp; val tall = 58.dp
    Row(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Steps: " + acts.joinToString(", ") { Say.plan(it, name = ::nameOf).big } }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(step * (show.size - 1) + tile, tall).drawBehind {
            fun at(i: Int) = Offset((step * i + tile / 2).toPx(), ((tall - tile) * lift[i] + tile / 2).toPx())
            for (i in 1 until show.size) drawLine(ink.copy(alpha = .4f), at(i - 1), at(i), 2.dp.toPx(), StrokeCap.Round)
        }) {
            show.forEachIndexed { i, a -> Box(Modifier.offset(step * i, (tall - tile) * lift[i]).size(tile).clip(RoundedCornerShape(11.dp)).background(LocalPaints.current.base).background(ink.copy(alpha = .16f)), Alignment.Center) { Icon(a.glyph, size = 19.dp) } }
        }
        if (acts.size > show.size) Words("and ${acts.size - show.size} more", Modifier.padding(start = 12.dp), Type.small)
    }
}

/** A step while it is being edited: the words, and what Tara makes of them. */
private data class Draft(val key: Int, val act: Act)

/** Reads "every weekday at 7 am" or "when I plug in" on its own, by seeing what it would mean in front of a command. */
fun trigger(text: String): Trigger? {
    val t = text.trim().trimEnd(',', '.')
    if (t.isEmpty()) return null
    val r = Tara.mind.value.reader
    return listOf("$t turn on torch", "$t, turn on torch", "when $t turn on torch", "every day $t turn on torch").firstNotNullOfOrNull { s -> (r.read(s).acts.singleOrNull() as? Act.Automate)?.takeIf { it.acts == listOf(Act.Torch(dev.tara.engine.Switch.ON)) }?.trigger }
}

/** Making or changing a routine. Every step is typed the way it would be said, and read at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Editor(r: Routine, close: () -> Unit) {
    val p = LocalPaints.current
    val scope = rememberCoroutineScope()
    val known = remember(r.id) { Tara.store.routine(r.id) != null }
    var name by remember(r.id) { mutableStateOf(r.name) }
    var count by remember { mutableIntStateOf(r.acts.size) }
    var steps by remember(r.id) { mutableStateOf(r.acts.mapIndexed(::Draft)) }
    var sample by remember(r.id) { mutableStateOf(r.sample) }
    var cue by remember(r.id) { mutableStateOf(r.trigger) }
    var on by remember(r.id) { mutableStateOf(r.on) }
    var add by remember { mutableStateOf("") }
    var whenText by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var thinking by remember { mutableStateOf(false) }
    var warned by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val acts = steps.map { it.act }
    val g = p.of(ground(acts))
    BackHandler { close() }
    dev.tara.app.Bars(g.pale.dim()); dev.tara.app.Feet(p.dark)

    fun put(more: List<Act>) { steps = steps + more.map { Draft(count++, it) }; add = ""; trouble = null }
    fun addTyped() {
        if (add.isBlank()) return
        val read = Tara.read(add)
        when {
            read.gap != null -> trouble = "${read.gap!!.ask} Put it in the same line."
            read.known -> put(read.acts)
            Tara.store.prefs.value.link == null -> trouble = "Tara doesn’t know how to do that yet. With FreeAI connected, she can work it out."
            else -> { thinking = true; trouble = null; scope.launch { val (made, bad) = Tara.runner.agent.plan(add); thinking = false; if (made.isNotEmpty()) put(made) else trouble = bad } }
        }
    }
    fun save() {
        trouble = when { name.isBlank() -> "Give it a name you can say."; steps.isEmpty() -> "Add at least one step."
            Tara.store.routines.value.routines.any { it.id != r.id && Names.plain(it.name) == Names.plain(name) } -> "There’s already a routine called ${name.trim()}."
            cue != null && !Routine.safeAlone(acts) -> "Calls, replies and deletions always wait for your yes, so this can’t run by itself."
            // "Check my attendance" could be a box to tick on some page. Whoever shows her what it means knows better than such a guess.
            Tara.mind.value.reader.read(name).let { it.local && it.acts.none { a -> a is Act.Run || a is Act.Tap || a is Act.Seek || a is Act.Type || a is Act.Search || a is Act.Open && a.id == null } } -> "“${name.trim()}” already means something to Tara. Pick another name."
            else -> null }
        if (trouble != null) return
        val done = r.copy(name = name.trim(), acts = acts, trigger = cue, on = on, sample = sample.takeIf { acts.any { a -> Routine("", "", listOf(a)).takesItem } })
        Tara.store.put(done); Tara.clock.schedule(); Tara.sentry.attach(); Tara.runner.made.value = null
        close()
    }

    Column(Modifier.fillMaxSize().background(p.base), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().background(g.pale).windowInsetsPadding(WindowInsets.statusBars), Alignment.Center) {
            Tinted(g.deep) {
                Column(Modifier.lane().padding(bottom = 20.dp)) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp).offset(x = (-12).dp), verticalAlignment = Alignment.CenterVertically) {
                        Round(Glyph.CLOSE, "Close without saving", icon = 20.dp) { close() }
                        Spacer(Modifier.weight(1f))
                        if (known && acts.isNotEmpty()) Round(Glyph.SHARE, "Share this routine") { val all = acts.flatMap { if (it is Act.Either) it.then + it.other else listOf(it) }
                            // Names and messages in it go to whoever gets it, so nobody sends them by accident.
                            if (!warned && all.any { it is Act.Message || it is Act.Call || it is Act.Mail || it is Act.Type || it is Act.Note || it is Act.Remind || it is Act.Job || it is Act.Touch }) { warned = true; trouble = "Names, messages and notes in these steps go along with it. Press share once more if that’s all right." }
                            else { trouble = null; val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, dev.tara.engine.Parcel.letter(r.copy(name = name.trim().ifBlank { r.name }, acts = acts, trigger = cue, sample = sample))); runCatching { context.startActivity(android.content.Intent.createChooser(i, "Share ${name.trim()}").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } } }
                        if (known) Round(Glyph.TRASH, "Delete this routine") { Tara.runner.forget(r); close() }
                    }
                    Flex(name.ifBlank { "New routine" }, Modifier.fillMaxWidth(), max = 64.sp, min = 26.sp, lines = 2, weight = 860f, title = true)
                    if (acts.isNotEmpty()) Joined(acts, Modifier.padding(top = 12.dp))
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).lane()) {
            if (r.id.startsWith("gift") && !known) { Gap(18.dp); Words("Somebody shared this routine with you. Look at every step first. Nothing in it has run, and nothing will until you save it.", style = Type.line) }
            Gap(20.dp)
            Words("Name", style = Type.strong); Gap(8.dp)
            Field(name, "Bedtime, Gym, Exam mode", action = ImeAction.Next) { name = it.take(40); trouble = null }

            Gap(26.dp); Head("Steps"); Gap(4.dp)
            steps.forEachIndexed { i, d ->
                val w = Say.plan(d.act, name = ::nameOf)
                if (editing == d.key) {
                    var text by remember(d.key) { mutableStateOf(Say.line(d.act)) }
                    fun done() { val x = Tara.read(text); if (x.known && x.gap == null) { steps = steps.take(i) + x.acts.map { Draft(count++, it) } + steps.drop(i + 1); editing = null; trouble = null } else trouble = x.gap?.ask ?: "Tara can’t read that step. Try it the way you’d say it." }
                    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Field(text, "", Modifier.weight(1f), done = ::done, lines = 3) { text = it }; Round(Glyph.CHECK, "Keep this step") { done() } }
                } else Line(w.big, w.small, lead = { Chit(d.act.glyph, p.of(d.act.domain), false) }, act = if (d.act is Act.Touch) null else ({ editing = d.key })) {
                    Row { if (i > 0) Round(Glyph.UP, "Move up", icon = 18.dp) { steps = steps.toMutableList().apply { add(i - 1, removeAt(i)) } }; Round(Glyph.CLOSE, "Remove this step", icon = 18.dp) { steps = steps.filter { it.key != d.key } } }
                }
            }
            Gap(6.dp)
            Row(verticalAlignment = Alignment.CenterVertically) { Field(add, if (steps.isEmpty()) "Volume 20%, open Spotify, anything" else "And then", Modifier.weight(1f), done = ::addTyped, lines = 3) { add = it; trouble = null }; if (add.isNotBlank()) Round(Glyph.PLUS, "Add this step", back = p.star, ink = p.onStar, size = 50.dp, modifier = Modifier.padding(start = 8.dp)) { addTyped() } }
            if (thinking) Words("${Tara.talk.name} is working it out", Modifier.padding(top = 8.dp), Type.small, p.soft)
            else if (add.isNotBlank()) Tara.read(add, deep = false).takeIf { it.known }?.let { x -> Words("Tara reads this as: " + Say.several(x.acts, name = ::nameOf), Modifier.padding(top = 8.dp), Type.small, p.soft) }
            Press("Show Tara inside an app", Modifier.padding(top = 10.dp), Glyph.TAP, Tone.QUIET) { close(); Tara.runner.begin("Show Tara", listOf(Act.Teach(name.trim().ifBlank { null }))) }

            val changes = remember(acts) { Routine.candidates(acts) }
            if (acts.any { Routine("", "", listOf(it)).takesItem }) { Gap(18.dp); Line("Asks what to use each time", sample?.let { "“$it” is the first suggestion" }) }
            else if (changes.isNotEmpty()) { Gap(18.dp); Words("Should something change each time?", style = Type.strong); FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) { changes.take(4).forEach { w -> Press("Ask instead of “${w.take(24)}”") { steps = Routine.generalize(acts, w).mapIndexed { i, a -> Draft(steps[i].key, a) }; sample = w } } } }

            Gap(28.dp); Head("When"); Gap(8.dp)
            if (cue != null) {
                Line(Say.trigger(cue!!), "Runs by itself, and tells you what it did", lead = { Chit(if (cue is Trigger.At) Glyph.ALARM else Glyph.BOLT, p.of(Domain.TIME), on) }) { Row(verticalAlignment = Alignment.CenterVertically) { Lever(on, "Runs by itself") { on = it }; Round(Glyph.CLOSE, "Only run it when I ask", icon = 18.dp) { cue = null; whenText = null } } }
            } else {
                Words("Only when you ask, unless you say when.", color = p.soft); Gap(10.dp)
                fun take() { val t = trigger(whenText.orEmpty()); if (t != null) { cue = t; on = true; trouble = null } else trouble = "Tara can’t tell when that is. Try “every weekday at 7 am” or “when I plug in”." }
                Row(verticalAlignment = Alignment.CenterVertically) { Field(whenText.orEmpty(), "Every weekday at 7 am", Modifier.weight(1f), done = ::take) { whenText = it; trouble = null }; if (!whenText.isNullOrBlank()) Round(Glyph.CHECK, "Use this time", back = p.star, ink = p.onStar, size = 50.dp, modifier = Modifier.padding(start = 8.dp)) { take() } }
                FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) { listOf("Every day at 10 pm", "When I plug in", "When I connect headphones", "When battery drops below 20%", "The first time I unlock each day").forEach { s -> if (trigger(s) != null) Press(s) { cue = trigger(s); on = true } } }
            }
            Gap(28.dp)
        }
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.lane().padding(vertical = 10.dp)) {
                trouble?.let { Words(it, Modifier.padding(bottom = 10.dp), Type.strong) }
                Press(if (known) "Save changes" else "Save", Modifier.fillMaxWidth(), tone = Tone.MAIN) { save() }
            }
        }
    }
}

/** Everything Tara can do, by family, in words that work as they are. A test reads every one of them. */
@Composable
fun HelpView(close: () -> Unit, pick: (String) -> Unit) {
    BackHandler { close() }
    val p = LocalPaints.current
    val rooms = remember {
        listOf(
            Triple(Domain.LIGHT, "Light", "Light"), Triple(Domain.SOUND, "Sound", "Sound"), Triple(Domain.TIME, "Time", "Time"), Triple(Domain.PEOPLE, "People", "People"),
            Triple(Domain.PLACES, "Places", "Places"), Triple(Domain.APPS, "Apps and switches", "Phone"), Triple(Domain.ANSWERS, "Notes and lists", "Memory")
        ).map { (d, title, key) -> Triple(d, title, dev.tara.engine.Brain.COMMANDS.first { it.first == key }.third) }
    }
    Column(Modifier.fillMaxSize().background(p.base).windowInsetsPadding(WindowInsets.safeDrawing)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item { Column(Modifier.lane()) { Row(Modifier.offset(x = (-12).dp).padding(top = 6.dp)) { Round(Glyph.CLOSE, "Close", icon = 20.dp) { close() } }; Flex("Say it your way", Modifier.fillMaxWidth(), max = 60.sp, lines = 2, weight = 880f, title = true); Words("These all work as written, and so do hundreds of ways to say them, in English or Hinglish.", Modifier.padding(top = 8.dp, bottom = 16.dp), Type.line) } }
            rooms.forEach { (d, title, lines) -> item(key = title) { Family(d, title, lines, pick) } }
            item { Family(Domain.TIME, "By itself", listOf("turn on do not disturb for 1 hour", "when I plug in turn off battery saver", "every weekday at 7 am turn off do not disturb", "when battery drops below 20% turn on battery saver", "every morning at 8 summarise my notifications"), pick) }
            item { Family(Domain.APPS, "In any app", listOf("play this game for me", "what's the best move", "like this video", "turn on dark theme in Settings", "find the cheapest headphones on Amazon", "read this out loud", "show numbers", "scroll until Downloads", "go back to where I was", "skip ads on YouTube"), pick) }
            item { Family(Domain.PLACES, "Watch and draw", listOf("tell me when the download finishes", "what did that popup say", "what was I reading", "circle the search button", "where is the timer in Clock", "draw a whale", "sketch a mountain on this canvas"), pick) }
            item { Family(Domain.ANSWERS, "With ${Tara.talk.name}", listOf("why is the sky blue", "summarise my notifications", "explain this screen", "fix my grammar", "draft a reply", "write an email to my landlord asking for a repair", "from now on, answer me in Kannada"), pick) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Family(d: Domain, title: String, lines: List<String>, pick: (String) -> Unit) {
    val g = LocalPaints.current.of(d)
    Box(Modifier.fillMaxWidth().card(g.pale), Alignment.Center) {
        Tinted(g.deep) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp)) {
                Flex(title, Modifier.fillMaxWidth(), max = 38.sp, lines = 1, weight = 840f, title = true)
                FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    lines.forEach { s -> Box(Modifier.hit("Try $s", round = 16.dp) { pick(s) }.clip(RoundedCornerShape(16.dp)).background(LocalPaints.current.base.copy(alpha = .72f)).defaultMinSize(minHeight = 48.dp).padding(horizontal = 15.dp, vertical = 12.dp), Alignment.Center) { Words(s, style = Type.strong) } }
                }
            }
        }
    }
}
