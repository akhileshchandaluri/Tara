package dev.tara.app.ui

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.Tara
import dev.tara.app.data.Need
import dev.tara.engine.Domain
import dev.tara.engine.Names
import dev.tara.engine.Slip
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A minute in which she gets used to a voice. There are eight sentences to read out, with the names from this phone in them.
 * Words that came through turn green, and what she got wrong but could be the same sounds is learned.
 */
@Composable
fun VoicePractice() {
    val p = LocalPaints.current; val c = LocalContext.current; val scope = rememberCoroutineScope()
    val known by Tara.store.heard.flow.collectAsStateWithLifecycle()
    var at by remember { mutableIntStateOf(-1) }; var lines by remember { mutableStateOf(emptyList<String>()) }
    var got by remember { mutableStateOf("") }; var marks by remember { mutableStateOf<List<Boolean>?>(null) }; var trouble by remember { mutableStateOf<String?>(null) }
    var right by remember { mutableIntStateOf(0) }; var all by remember { mutableIntStateOf(0) }; val learned = remember { mutableStateListOf<Slip>() }; val notes = remember { mutableStateListOf<String>() }; var copied by remember { mutableStateOf(false) }; var open by remember { mutableStateOf(false) }

    fun ask(i: Int) {
        at = i; got = ""; marks = null; trouble = null; if (i >= lines.size) return
        Tara.ears.once({ said, whole ->
            if (at == i) { got = said
                if (whole) { val r = dev.tara.engine.Practice.compare(lines[i], said); marks = r.right; notes += "${lines[i]}\n  → $said\n    (${Tara.ears.made})"; right += r.right.count { it }; all += r.right.size; for (s in r.slips) { learned += s; Tara.ears.learn(s) }; scope.launch { delay(1300); if (at == i) ask(i + 1) } } }
        }, { why -> if (at == i) trouble = why }, patient = true)
    }
    fun begin() {
        if (!Tara.ears.allowed) { (c as? Activity)?.let { Allow.ask(it, Need.MIC) }; return }
        // The names somebody says most are the ones worth practising.
        val used = Tara.store.diary.value.asReversed().flatMap { e -> e.acts.mapNotNull { (it as? dev.tara.engine.Act.Open)?.app } }.distinct(); val apps = Tara.apps.list.value.map { it.label }
        lines = dev.tara.engine.Practice.lines((used + listOf("BookMyShow", "Swiggy", "Zomato", "Instagram", "YouTube", "WhatsApp").filter { it in apps } + apps.shuffled()).distinct(), Tara.people.list.value.sortedByDescending { it.starred }.map { it.name })
        right = 0; all = 0; learned.clear(); notes.clear(); copied = false; ask(0)
    }
    DisposableEffect(Unit) { onDispose { if (at in lines.indices) Tara.ears.forget() } }

    if (at in lines.indices) Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(p.sunk).padding(20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (i in lines.indices) { val w by animateFloatAsState(if (i == at) 26f else 10f, label = "dot"); Box(Modifier.width(w.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(if (i < at) p.of(Domain.PEOPLE).solid else if (i == at) p.star else p.line)) } }
        val good = if (p.dark) p.of(Domain.PEOPLE).pale else p.of(Domain.PEOPLE).solid; val bad = if (p.dark) p.of(Domain.TIME).pale else p.of(Domain.TIME).solid; val m = marks
        BasicText(buildAnnotatedString { lines[at].split(' ').forEachIndexed { i, w -> if (i > 0) append(" "); withStyle(SpanStyle(if (m == null) p.ink else if (m.getOrElse(i) { false }) good else bad)) { append(w) } } }, Modifier.padding(top = 18.dp), Type.line.copy(fontSize = 27.sp, lineHeight = 34.sp))
        val soft by animateColorAsState(if (got.isBlank()) p.soft else p.ink, label = "heard")
        Words(trouble ?: if (got.isBlank()) "Read it out loud, the way you always talk." else "She hears “$got”", Modifier.padding(top = 14.dp), color = soft)
        Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) { if (trouble != null) Press("Try again", glyph = Glyph.MIC, tone = Tone.MAIN) { ask(at) }; Press("Skip", tone = Tone.QUIET) { Tara.ears.forget(); ask(at + 1) }; Press("Stop", tone = Tone.QUIET) { at = -1; Tara.ears.forget() } }
    }
    else if (at >= 0 && at == lines.size) Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(p.sunk).padding(20.dp)) {
        Flex(if (all == 0) "Nothing read" else "$right of $all words", Modifier.fillMaxWidth(), max = 44.sp, lines = 1, weight = 870f, title = true)
        val share = if (all == 0) 0 else right * 100 / all
        Words(when { all == 0 -> "Start again whenever you like."; share >= 95 -> "She hears you very well."; share >= 80 -> "She hears you well" + (if (learned.isEmpty()) "." else ", and from now on a little better."); else -> "That wasn’t easy for her. Do it once more somewhere quieter. And when she gets a word wrong, just say “no, I said …”. She remembers it." }, Modifier.padding(top = 8.dp), Type.line)
        learned.distinctBy { Names.plain(it.heard) }.take(6).forEach { s -> Words("“${s.heard}” is ${s.meant}", Modifier.padding(top = 8.dp), color = p.soft) }
        Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) { Press("Done", tone = Tone.MAIN) { at = -1 }; Press("Once more", tone = Tone.QUIET) { begin() } }
        // For whoever wants to tell the makers how she hears them. It is only text, and it goes nowhere by itself.
        if (notes.isNotEmpty()) { Press(if (copied) "Copied" else "Copy the result", Modifier.padding(top = 4.dp), tone = Tone.QUIET) { Tara.phone.copy("Tara ${dev.tara.app.BuildConfig.VERSION_NAME} on ${android.os.Build.MODEL}, $right of $all words\n\n" + notes.joinToString("\n")); copied = true }
            Words("Only text: what stood there and what she heard. It helps us make her hear you better, if you paste it on the Feedback page.", Modifier.padding(top = 2.dp), Type.small, p.soft) }
    }
    else {
        Line("Let her get used to your voice", if (known.isEmpty()) "Read eight short sentences. It takes a minute, and it stays on this phone." else "She has learned ${known.size} ${if (known.size == 1) "word" else "words"} from you so far.", tail = { Press("Start", glyph = Glyph.MIC) { begin() } })
        if (known.isNotEmpty()) Press(if (open) "Hide what she has learned" else "What she has learned", Modifier.padding(top = 2.dp), tone = Tone.QUIET) { open = !open }
        if (open) known.asReversed().forEach { s -> Line("“${s.heard}”", "means ${s.meant}") { Round(Glyph.CLOSE, "Forget that “${s.heard}” means ${s.meant}", icon = 18.dp) { Tara.store.heard.change { l -> l - s } } } }
    }
}
