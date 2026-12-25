package dev.tara.app.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.Tara
import dev.tara.app.data.By
import dev.tara.app.data.Entry
import dev.tara.app.data.Status
import dev.tara.engine.Act
import dev.tara.engine.Domain
import dev.tara.engine.Say
import dev.tara.engine.Tally
import dev.tara.engine.domain

/** Whether something outside the phone had a part in it. */
internal fun Entry.out(): Boolean = away ?: (by == By.MODEL || acts.any { it is Act.Ask || it is Act.Rewrite || it is Act.Draft || it is Act.Job || it is Act.Draw || it is Act.Game || it is Act.Compose || it is Act.Watch })

/** What the diary says about her work since [from]. What somebody stopped or put back counts as not done, because most of the time it was wrong. */
internal fun tally(diary: List<Entry>, from: Long, to: Long = Long.MAX_VALUE): Tally = Tally.of(diary.filter { it.at in from..to }.map { e ->
    val bad = e.outcomes.lastOrNull { it.status != Status.DONE && it.status != Status.SENT }; val job = e.acts.firstNotNullOfOrNull { it as? Act.Job }
    Tally.Row(e.at, e.status == Status.DONE || e.status == Status.SENT, e.status == Status.NEEDS, e.ms, e.out(), e.by == By.VOICE, job?.let { it.app ?: "The app that was open" }, e.steps.count { !it.startsWith("!") },
        when (e.status) { Status.STOPPED -> "Stopped before it was done"; Status.UNDONE -> "Put back afterwards"; else -> bad?.let { it.small ?: it.big } }, e.by == By.YOU || e.by == By.VOICE)
})

private fun long(ms: Int) = if (ms < 1000) "${Say.number(ms / 1000.0, 2)}\u00a0s" else "${Say.number(ms / 1000.0, 1)}\u00a0s"

/** How well she really does, counted on this phone from what she wrote down. The bad days are in it as well. */
@Composable
fun NumbersView(close: () -> Unit) {
    BackHandler { close() }
    val p = LocalPaints.current; dev.tara.app.Bars(p.dark); dev.tara.app.Feet(p.dark); val context = LocalContext.current
    val diary by Tara.store.diary.flow.collectAsStateWithLifecycle()
    val now = remember { System.currentTimeMillis() }; val day = 86_400_000L
    val t = remember(diary) { tally(diary, now - 30 * day) }; val week = remember(diary) { tally(diary, now - 7 * day) }; val before = remember(diary) { tally(diary, now - 14 * day, now - 7 * day) }
    Column(Modifier.fillMaxSize().background(p.base).windowInsetsPadding(WindowInsets.safeDrawing)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item { Column(Modifier.lane()) {
                Row(Modifier.offset(x = (-12).dp).padding(top = 6.dp)) { Round(Glyph.CLOSE, "Close", icon = 20.dp) { close() } }
                Flex(if (t.all == 0) "Nothing to count yet" else "${t.share} of 100 things worked", Modifier.fillMaxWidth(), max = 60.sp, lines = 3, weight = 880f, title = true)
                Words(if (t.all == 0) "Ask her for something, and it shows up here." else "${Say.count(t.all.toLong(), "thing")} you asked for in the last 30 days, counted from her diary on this phone. What you stopped or put back counts as not done.", Modifier.padding(top = 6.dp), Type.line)
            } }
            if (t.all > 0) {
                item { Column(Modifier.lane().padding(top = 22.dp)) {
                    Head("How quick she is")
                    t.quick?.let { Line("What the phone does itself", "Torch, alarms, opening apps", tail = { Words(long(it), style = Type.strong) }) }
                    t.inside?.let { Line("Work inside apps", "From your last word to the end, over all steps", tail = { Words(long(it), style = Type.strong) }) }
                    if (t.quick == null && t.inside == null) Words("After a few more things there is a time to show.", color = p.soft)
                    val a = before.inside; val b = week.inside; if (a != null && b != null && kotlin.math.abs(a - b) > a / 10) Words(if (b < a) "Inside apps she was ${(a - b) * 100 / a}% quicker this week than the week before." else "Inside apps she was ${(b - a) * 100 / a}% slower this week than the week before.", Modifier.padding(top = 6.dp), Type.small, p.soft)
                } }
                item { Column(Modifier.lane().padding(top = 22.dp)) {
                    Head("How she did it")
                    Bar("On this phone alone", t.alone, t.all); Bar("Spoken and not typed", t.spoken, t.all)
                    if (t.taps > 0) Words("That is about ${Say.count(t.taps.toLong(), "tap")} you didn’t have to make.", Modifier.padding(top = 8.dp), Type.small, p.soft)
                } }
                if (t.apps.isNotEmpty()) { item { Head("In your apps", Modifier.lane().padding(top = 24.dp)) }; items(t.apps, key = { "a" + it.name }) { x -> Column(Modifier.lane()) { Bar(x.name + (x.ms?.let { ", usually " + long(it) } ?: ""), x.worked, x.all) } } }
                if (t.trouble.isNotEmpty()) { item { Head("What didn’t work", Modifier.lane().padding(top = 24.dp)) }; items(t.trouble, key = { "t" + it.first }) { (why, n) -> Line(why, if (n > 1) "$n times" else null, Modifier.lane()) } }
                if (t.waited > 0) item { Words("${Say.count(t.waited.toLong(), "thing")} only waited for a permission, and ${if (t.waited == 1) "isn’t" else "aren’t"} counted as failed.", Modifier.lane().padding(top = 14.dp), Type.small, p.soft) }
                item { Column(Modifier.lane().padding(top = 24.dp)) {
                    Words("These numbers stay on this phone, unless you share them. Then only the totals go along, and nothing you asked for.", style = Type.small, color = p.soft)
                    Press("Share the totals", Modifier.padding(top = 12.dp), Glyph.SHARE) {
                        val text = listOfNotNull("My last 30 days with Tara: ${Say.count(t.all.toLong(), "thing")} asked for, ${t.share} of 100 worked.", t.quick?.let { "What the phone does itself takes ${long(it)}" + (t.inside?.let { i -> ", work inside apps ${long(i)}." } ?: ".") }, "About ${Say.count(t.taps.toLong(), "tap")} saved.", "Free and open: https://github.com/akhileshchandaluri/Tara").joinToString("\n")
                        runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share the totals")) }
                    }
                } }
            }
        }
    }
}

/** So many out of so many, as a line that is filled as far as it goes. */
@Composable
private fun Bar(name: String, part: Int, all: Int) {
    val p = LocalPaints.current; val g = p.of(Domain.ANSWERS); val share = if (all == 0) 0f else part.toFloat() / all
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).clearAndSetSemantics { contentDescription = "$name: $part of $all" }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Words(name, Modifier.weight(1f).padding(end = 10.dp), lines = 1); Words("$part of $all", style = Type.strong) }
        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(g.pale)) { if (share > 0f) Box(Modifier.fillMaxWidth(share).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(g.solid)) }
    }
}
