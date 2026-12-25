package dev.tara.app

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.data.Status
import dev.tara.app.ui.DeskView
import dev.tara.app.ui.Field
import dev.tara.app.ui.Glyph
import dev.tara.app.ui.LocalPaints
import dev.tara.app.ui.LocalStill
import dev.tara.app.ui.Mood
import dev.tara.app.ui.Press
import dev.tara.app.ui.Round
import dev.tara.app.ui.Star
import dev.tara.app.ui.StarState
import dev.tara.app.ui.Tinted
import dev.tara.app.ui.Tone
import dev.tara.app.ui.Type
import dev.tara.app.ui.Words
import dev.tara.engine.Act
import dev.tara.engine.Domain
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Words picked out in another app. [editable] means that app will take a new version back. */
class Quote(val text: String, val editable: Boolean)

/**
 * The panel that opens over other apps: from the floating star, the quick settings tile, a long press on home,
 * selected text and the share sheet. It is the same desk as the home screen, only smaller.
 */
open class AskActivity : Front() {
    private var quote by mutableStateOf<Quote?>(null)

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        enableEdgeToEdge()
        if (saved == null) hear(intent)
        setContent { Shell { Panel() } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); desk.clear(); hear(intent) }
    override fun finish() { super.finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) }

    private fun hear(i: Intent) {
        val text = (i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) ?: i.getStringExtra(Intent.EXTRA_TEXT))?.toString()?.trim()?.take(12_000)
        quote = text?.takeIf { it.isNotBlank() }?.let { Quote(it, i.action == Intent.ACTION_PROCESS_TEXT && !i.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)) }
        // A routine from a friend. It is laid open step by step in the app, and nothing of it has run by then.
        if (text != null && dev.tara.engine.Parcel.holds(text)) { quote = null; if (Tara.runner.gift(text)) { full(); return }; Tara.runner.begin("Take a routine from a friend", listOf(Act.Answer("This routine is broken", "Ask for it again, and share the whole message."))); return }
        // Yesterday's result has no place in a fresh panel.
        if (Tara.runner.live.value?.busy == false) Tara.runner.dismiss()
        // A bill or a timetable from another app. What stands on it is shown at once, and what to do with it comes after that.
        @Suppress("DEPRECATION") val file = if (i.action == Intent.ACTION_SEND && quote == null) i.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM) else null
        if (file != null) { Tara.scope.launch { if (Tara.papers.take(file)) Tara.runner.begin("Read this paper", listOf(Act.Leaflet("read this document"))) }; return }
        if (quote == null && (i.action == Intent.ACTION_VOICE_COMMAND || i.action == Intent.ACTION_ASSIST) && Tara.ear.allowed) window.decorView.post { desk.listen {} }
    }

    private fun full(connect: Boolean = false) { startActivity(Intent(this, MainActivity::class.java).putExtra("connect", connect)); finish() }

    @Composable
    private fun Panel() {
        val p = LocalPaints.current
        val still = LocalStill.current
        val d = LocalDensity.current
        val rise = remember { Animatable(if (still) 0f else 1f) }
        LaunchedEffect(Unit) { rise.animateTo(0f, spring(dampingRatio = .86f, stiffness = 420f)) }
        BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { finish() } }.semantics { onClick("Close Tara") { finish(); true } }, Alignment.BottomCenter) {
            val under = with(d) { maxOf(WindowInsets.ime.getBottom(d), WindowInsets.navigationBars.getBottom(d)).toDp() }
            val top = with(d) { WindowInsets.statusBars.getTop(d).toDp() }
            val live by Tara.runner.live.collectAsStateWithLifecycle()
            val tall = if (live?.words != null || (live?.last?.big?.length ?: 0) > 64 || live?.last?.rows?.isNotEmpty() == true) 560.dp else 430.dp
            Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().height(min(tall + under, maxHeight - top - 24.dp)).graphicsLayer { translationY = rise.value * size.height }
                .clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)).background(p.base).pointerInput(Unit) { detectTapGestures { } }) {
                val q = quote
                if (q != null) Quoted(q, { quote = null; desk.put(it) }) { new -> setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, new)); finish() }
                else DeskView(desk, true, { full(true) }, { full() }) { }
            }
        }
    }

    /** What to do with the words that were picked out. Suggestions fit the text, and anything else can be typed. */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Quoted(q: Quote, ask: (String) -> Unit, replace: (String) -> Unit) {
        val scope = rememberCoroutineScope()
        val prefs by Tara.store.prefs.flow.collectAsStateWithLifecycle()
        val g = LocalPaints.current.of(Domain.ANSWERS)
        var said by remember(q) { mutableStateOf<String?>(null) }
        var note by remember(q) { mutableStateOf<String?>(null) }
        var busy by remember(q) { mutableStateOf(false) }
        var wrote by remember(q) { mutableStateOf(false) }
        var typed by remember(q) { mutableStateOf("") }
        var job by remember { mutableStateOf<Job?>(null) }
        val star = remember { StarState() }
        star.mood = when { busy -> Mood.WORKING; said != null -> Mood.HAPPY; note != null -> Mood.SORRY; else -> Mood.IDLE }
        val agent = Tara.runner.agent

        fun run(change: Boolean, how: String) {
            busy = true; said = null; note = null; wrote = change
            job = scope.launch {
                val tell = { s: String -> said = s }
                val o = if (change) agent.reword(q.text, how, tell) else agent.explain(q.text, how, tell)
                busy = false
                if (o.status == Status.DONE) { said = o.big; note = o.small } else { said = null; note = o.small ?: o.big }
            }
        }
        fun free() {
            if (typed.isBlank()) return
            // "Make it funny" changes the words. "What does this mean" is about them.
            val r = Tara.read(typed).acts.singleOrNull()
            run(r is Act.Rewrite || Regex("^(make|rewrite|fix|change|turn|translate|shorten|expand|add|remove)\\b", RegexOption.IGNORE_CASE).containsMatchIn(typed.trim()), (r as? Act.Rewrite)?.how ?: typed)
            typed = ""
        }

        val answered = said != null
        Tinted(if (answered) g.on else g.deep) {
            Column(Modifier.fillMaxSize().background(if (answered) g.solid else g.pale).padding(horizontal = 22.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words(q.text.replace(Regex("\\s+"), " "), Modifier.weight(1f).padding(end = 12.dp), if (answered) Type.small else Type.line, lines = if (answered) 1 else 3)
                    Star(star, 64.dp)
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                    // "18% of 2,450" needs no model. The phone works it out as it is selected.
                    val sum = remember(q) { q.text.takeIf { it.length < 140 }?.let { t -> Tara.read(t, deep = false).acts.singleOrNull() as? Act.Answer } }
                    if (sum != null && !answered) { Words(sum.value, style = Type.tell); sum.detail?.let { Words(it, style = Type.small) }; Press("Copy", Modifier.padding(top = 10.dp), Glyph.COPY) { Tara.phone.copy(sum.value); finish() } }
                    if (said != null) Words(said!!, style = Type.tell)
                    note?.let { Words(it, Modifier.padding(top = 12.dp), Type.strong) }
                    if (!busy) FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(9.dp), Arrangement.spacedBy(9.dp)) {
                        if (answered) {
                            if (wrote && q.editable) Press("Replace it", glyph = Glyph.CHECK, tone = Tone.MAIN) { replace(said!!) }
                            Press("Copy", glyph = Glyph.COPY) { Tara.phone.copy(said!!); finish() }
                            Press("Something else") { said = null; note = null }
                        } else if (prefs.link == null) {
                            Press("Connect FreeAI", tone = Tone.MAIN) { full(true) }
                            Press("Search", glyph = Glyph.SEARCH) { Tara.runner.begin("search", listOf(Act.Search(q.text.take(300)))); finish() }
                            Press("Save as a note", glyph = Glyph.NOTE) { Tara.runner.begin("note", listOf(Act.Note(q.text))); quote = null }
                        } else {
                            Press("Explain") { run(false, "Explain this simply.") }
                            if (q.text.length > 280) Press("Summarise") { run(false, "Summarise this in a few short lines.") }
                            Press("Translate") { run(true, if (q.text.any { it.code in 0x0900..0x0DFF }) "Translate it into English" else "If it is in English translate it into Hindi, otherwise translate it into English") }
                            Press("Fix the grammar") { run(true, "Fix the spelling and grammar") }
                            Press("Politer") { run(true, "Make it sound polite") }
                            Press("Shorter") { run(true, "Make it shorter") }
                            Press("Search", glyph = Glyph.SEARCH) { Tara.runner.begin("search", listOf(Act.Search(q.text.take(300)))); finish() }
                            Press("Save as a note", glyph = Glyph.NOTE) { Tara.runner.begin("note", listOf(Act.Note(q.text))); quote = null }
                        }
                    }
                }
                Row(Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (busy) Press("Stop", Modifier.weight(1f), Glyph.STOP) { job?.cancel(); busy = false; if (said == null) note = "Stopped." }
                    else if (prefs.link != null) { Field(typed, if (answered) "Or tell her how" else "Ask or say what to change", Modifier.weight(1f), ImeAction.Send, done = ::free) { typed = it }; if (typed.isNotBlank()) Round(Glyph.UP, "Send", Modifier.padding(start = 8.dp), back = LocalPaints.current.star, ink = LocalPaints.current.onStar, size = 52.dp) { free() } }
                }
            }
        }
    }
}

/** The same panel for text selected in another app. It opens inside that app's own task, so the new words can go back to it. */
class WordsActivity : AskActivity()

/** Tara in the quick settings, one swipe away on every screen. */
class Tile : TileService() {
    override fun onStartListening() { qsTile?.apply { state = android.service.quicksettings.Tile.STATE_INACTIVE; label = getString(R.string.tile_label); updateTile() } }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val i = Intent(this, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 1, i, PendingIntent.FLAG_IMMUTABLE)) else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}
