package dev.tara.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.Tara
import dev.tara.app.data.By
import dev.tara.app.data.Entry
import dev.tara.app.data.Status
import dev.tara.app.data.Trip
import dev.tara.app.phone.Clockwork
import dev.tara.engine.Act
import dev.tara.engine.Domain
import dev.tara.engine.Say
import dev.tara.engine.Trigger
import dev.tara.engine.domain
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

private fun nameOf(id: String) = Tara.store.routine(id)?.name ?: "Routine"
private fun time(at: Long) = Say.time(Clockwork.local(at).toLocalTime())
internal fun day(d: LocalDate, today: LocalDate): String = when (d) {
    today -> "Today"; today.minusDays(1) -> "Yesterday"
    else -> (if (d.isAfter(today.minusDays(6))) d.dayOfWeek.name.lowercase().replaceFirstChar(Char::uppercase) else "${d.dayOfMonth} ${d.month.name.lowercase().replaceFirstChar(Char::uppercase)}")
}

/** Something that will happen later without anyone asking again. */
private class Soon(val at: Long, val title: String, val sub: String, val act: Act?, val drop: (() -> Unit)?)

private fun soon(now: Long): List<Soon> {
    val here = Clockwork.local(now)
    val tasks = Tara.clock.state.value.tasks.map { t -> Soon(t.at, if (t.restore.isNotEmpty()) "${t.text} ends" else t.text, Say.moment(t.moment, here).replaceFirstChar(Char::uppercase).takeIf { t.repeats } ?: later(t.at, here), t.acts.firstOrNull(), { Tara.clock.drop(t.id) }) }
    val routines = Tara.store.routines.value.routines.filter { it.on }.mapNotNull { r -> (r.trigger as? Trigger.At)?.let { t ->
        val clock = LocalTime.parse(t.time)
        val next = (0L..7L).map { here.toLocalDate().plusDays(it).atTime(clock) }.firstOrNull { it.isAfter(here) && it.dayOfWeek.value in t.days } ?: return@let null
        Soon(next.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), r.name, Say.trigger(t), r.acts.firstOrNull(), null)
    } }
    return (tasks + routines).sortedBy { it.at }
}

private fun later(at: Long, here: LocalDateTime): String = Clockwork.local(at).let { t -> val d = t.toLocalDate(); (when (d) { here.toLocalDate() -> "Today"; here.toLocalDate().plusDays(1) -> "Tomorrow"; else -> day(d, here.toLocalDate()) }) + " at " + Say.time(t.toLocalTime()) }

/** What Tara did and what she will do. The dial is the same one she lives in on the home screen, seen up close. */
@Composable
fun Diary(desk: Desk, go: () -> Unit, foot: @Composable (ink: Color) -> Unit) {
    val p = LocalPaints.current
    val diary by Tara.store.diary.flow.collectAsStateWithLifecycle()
    val clocks by Tara.clock.state.collectAsStateWithLifecycle()
    val shelf by Tara.store.routines.flow.collectAsStateWithLifecycle()
    val now = minute()
    val arcs = rememberArcs()
    val ahead = remember(clocks, shelf, now) { soon(now) }
    val today = Clockwork.local(now).toLocalDate()
    val days = remember(diary, today) { diary.asReversed().groupBy { Clockwork.local(it.at).toLocalDate() }.toList() }
    var open by remember { mutableStateOf<Long?>(null) }
    val star = remember { StarState() }
    star.mood = Mood.IDLE
    val chats by Tara.store.chats.flow.collectAsStateWithLifecycle()
    var gone by remember { mutableStateOf<dev.tara.app.data.Chat?>(null) }
    Room("Activity", foot, her = false, note = { gone?.let { c -> Gone("Deleted “${c.title.take(40)}”") { Tara.store.chats.change { it + c }; gone = null } } }) {
        item(key = "dial") {
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics { contentDescription = describeDay(arcs) }, Alignment.Center) {
                Box(Modifier.size(340.dp).drawBehind { orbits(Offset(size.width / 2, size.height / 2), 62.dp.toPx(), 150.dp.toPx(), arcs, p, dayPart(now), pen = 1.25f) }, Alignment.Center) { Star(star, 92.dp) }
            }
        }
        item(key = "sum") { Words(summary(diary, now), Modifier.lane().padding(bottom = 8.dp), Type.line) }
        if (chats.isNotEmpty()) item(key = "chats") {
            Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                Head("Conversations", Modifier.lane())
                LazyRow(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) { items(chats.asReversed(), key = { it.id }) { c -> Talk(c, today, { Tara.runner.open(c); go() }) { Tara.store.chats.change { l -> l.filter { it.id != c.id } }; gone = c } } }
            }
        }
        if (ahead.isNotEmpty()) {
            item(key = "ahead") { Head("Coming up", Modifier.lane().padding(top = 18.dp, bottom = 2.dp)) }
            items(ahead.take(8), key = { "s${it.at}${it.title}" }) { s -> Line(s.title, s.sub, Modifier.lane(), lead = { Chit(s.act?.glyph ?: Glyph.BELL, p.of(s.act?.domain ?: Domain.TIME), false) }) { s.drop?.let { Round(Glyph.CLOSE, "Cancel ${s.title}", icon = 18.dp, act = it) } } }
        }
        days.forEach { (d, list) ->
            item(key = "d$d") { Head(day(d, today), Modifier.lane().padding(top = 26.dp, bottom = 2.dp)) }
            items(list, key = { it.id }) { e -> Deed(e, open == e.id, { open = if (open == e.id) null else e.id }, go) }
        }
    }
}

/** A conversation that can be picked up again, on a card of its own. */
@Composable
private fun Talk(c: dev.tara.app.data.Chat, today: LocalDate, open: () -> Unit, drop: () -> Unit) {
    val g = LocalPaints.current.of(Domain.ANSWERS)
    Tinted(g.deep) {
        Column(Modifier.width(236.dp).hit("Open ${c.title}", round = 26.dp, give = .97f, act = open).card(g.pale, 26.dp).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Words(day(Clockwork.local(c.at).toLocalDate(), today) + ", " + Say.count(c.turns.size / 2L, "question"), Modifier.weight(1f), Type.small, lines = 1); Round(Glyph.CLOSE, "Delete ${c.title}", icon = 15.dp, act = drop) }
            Words(c.title.replaceFirstChar(Char::uppercase), Modifier.padding(end = 10.dp), Type.strong, lines = 2)
            Words(c.turns.lastOrNull { !it.mine }?.text.orEmpty().replace("\n", " "), Modifier.padding(top = 3.dp, end = 10.dp), Type.small, lines = 2)
        }
    }
}

/** One honest sentence about the past week, counted from the diary itself. */
private fun summary(diary: List<Entry>, now: Long): String {
    val week = diary.filter { now - it.at < 7 * 86_400_000L && (it.status == Status.DONE || it.status == Status.SENT) }
    if (week.isEmpty()) return "Everything Tara does shows up here, with a way to take it back."
    fun out(e: Entry) = e.away ?: (e.by == By.MODEL || e.acts.any { it is Act.Ask || it is Act.Rewrite || it is Act.Draft || it is Act.Job || it is Act.Draw || it is Act.Game || it is Act.Compose || it is Act.Watch })
    val away = week.count(::out)
    // How quick the phone itself is, without what waits for a person, another app or a whole game.
    val quick = week.filter { !out(it) && it.acts.none { a -> a is Act.Wait || a is Act.Game || a is Act.Job || a is Act.Reply || a is Act.Message || a is Act.Call } && it.ms > 0 }.map { it.ms }.sorted()
    val typical = quick.getOrNull(quick.size / 2)
    val first = "${Say.count(week.size.toLong(), "thing")} done this week" + when { away == 0 -> ", all on this phone"; away == week.size -> ", with ${Tara.talk.name}"; else -> ", ${week.size - away} of them on this phone alone" }
    return "$first." + if (typical != null && quick.size >= 3) " On the phone it usually takes ${if (typical < 1000) "$typical\u00a0ms" else "${Say.number(typical / 1000.0, 1)}\u00a0s"}." else ""
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Deed(e: Entry, open: Boolean, toggle: () -> Unit, go: () -> Unit) {
    val p = LocalPaints.current
    val run = Tara.runner
    val o = e.outcomes.lastOrNull { it.status != Status.DONE } ?: e.outcomes.lastOrNull() ?: return
    val a = e.acts.firstOrNull() ?: return
    val failed = e.status == Status.FAILED || e.status == Status.STOPPED || e.status == Status.NEEDS
    val title = when { e.acts.size > 1 -> e.why ?: e.text.replaceFirstChar(Char::uppercase); failed -> Say.plan(a, name = ::nameOf).big; else -> o.big.lineSequence().first().take(120) }
    val sub = when { e.status == Status.UNDONE -> "Put back"; failed -> o.small ?: o.big; e.acts.size > 1 -> Say.count(e.acts.size.toLong(), "step"); e.text.equals(title, true) -> null; e.by == By.TRIGGER -> e.why ?: "By itself"; else -> "“${e.text}”" }
    Column(Modifier.lane()) {
        Line(title, listOfNotNull(time(e.at), sub).joinToString(", "), lead = { Chit(if (e.status == Status.UNDONE) Glyph.UNDO else if (failed) Glyph.CLOSE else a.glyph, p.of(a.domain), !failed && e.status != Status.UNDONE) }, act = toggle) { if (e.canUndo) Round(Glyph.UNDO, "Undo $title", back = p.sunk) { run.undo(e.id); go() } }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 54.dp, bottom = 12.dp)) {
                if (o.big.length > 120 || '\n' in o.big) Words(o.big.take(1200), Modifier.padding(bottom = 8.dp))
                if (e.acts.size > 1) e.outcomes.forEach { x -> Words((if (x.status == Status.DONE || x.status == Status.SENT) "" else "Not done: ") + x.big, style = Type.small, color = p.soft) }
                if (e.steps.isNotEmpty()) e.steps.takeLast(14).forEach { s -> Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (s.startsWith("!")) Glyph.CLOSE else Glyph.CHECK, color = p.soft, size = 15.dp, pen = 2.6f); Words(s.removePrefix("!"), Modifier.padding(start = 9.dp), Type.small, lines = 1) } }
                val how = listOfNotNull(when (e.by) { By.MODEL -> "${Tara.talk.name} chose this"; By.TRIGGER -> "Ran by itself"; By.VOICE -> "You said it"; else -> null }, if (e.ms > 0) "Took ${if (e.ms < 1000) "${e.ms} ms" else "${Say.number(e.ms / 1000.0, 1)}\u00a0s"}" else null).joinToString(". ")
                if (how.isNotEmpty()) Words(how, Modifier.padding(top = 2.dp), Type.small, p.soft)
                FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) {
                    Press("Do it again", glyph = Glyph.ROTATE) { run.begin(e.text, e.acts, By.YOU, e.why); go() }
                    if (e.why == null && !failed && e.acts.none { it is Act.Ask }) Press("Save as a routine", glyph = Glyph.PLUS) { run.keep(e.acts, e.text) }
                }
            }
        }
    }
}

/** Every time something left the phone: when, to whom, why, and how much. Nothing is missing from this list. */
@Composable
fun Ledger(close: () -> Unit) {
    BackHandler { close() }
    val p = LocalPaints.current
    val trips by Tara.store.ledger.flow.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val days = remember(trips) { trips.asReversed().groupBy { Clockwork.local(it.at).toLocalDate() }.toList() }
    fun size(b: Int) = if (b < 1024) "$b bytes" else "${Say.number(b / 1024.0, 1)} KB"
    Column(Modifier.fillMaxSize().background(p.base).windowInsetsPadding(WindowInsets.safeDrawing)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(Modifier.lane()) {
                    Row(Modifier.offset(x = (-12).dp).padding(top = 6.dp)) { Round(Glyph.CLOSE, "Close", icon = 20.dp) { close() } }
                    Flex(if (trips.isEmpty()) "Nothing has left this phone" else "What left this phone", Modifier.fillMaxWidth(), max = 60.sp, lines = 3, weight = 880f, title = true)
                    Words(if (trips.isEmpty()) "When Tara asks ${Tara.talk.name} or looks up the weather, it is written down here first." else "${Say.count(trips.size.toLong(), "request")}, ${size(trips.sumOf { it.bytes })} in all. Codes, card numbers, phone numbers and email addresses are taken out before anything goes.", Modifier.padding(top = 8.dp), color = p.soft)
                    if (trips.isNotEmpty()) Press("Clear this list", Modifier.padding(top = 14.dp), Glyph.TRASH) { Tara.store.ledger.change { emptyList() } }
                }
            }
            days.forEach { (d, list) ->
                item(key = "$d") { Head(day(d, today), Modifier.lane().padding(top = 24.dp, bottom = 2.dp)) }
                items(list) { t: Trip -> Line(t.what, "${time(t.at)}, ${size(t.bytes)} to ${t.to}" + (if (t.ok) "" else ", which didn’t answer") + (if (t.why.isNotBlank() && t.what != t.why) "\n“${t.why}”" else ""), Modifier.lane(), lead = { Chit(if (t.to == Tara.talk.name) Glyph.HELP else Glyph.CLOUD, p.of(if (t.to == Tara.talk.name) Domain.ANSWERS else Domain.PLACES), t.ok) }) }
            }
        }
    }
}
