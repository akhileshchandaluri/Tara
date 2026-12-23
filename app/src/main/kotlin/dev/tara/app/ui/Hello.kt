package dev.tara.app.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.Tara
import dev.tara.app.data.Need
import dev.tara.app.data.Prefs
import dev.tara.engine.Domain
import kotlin.math.sin

/** One thing Tara asks for on the first day, with what it is good for and what it is never used for. */
private class Ask(val d: Domain, val glyph: Glyph, val big: String, val why: String, val never: String?, val yes: String, val need: Need?)

private val ASKS = listOf(
    Ask(Domain.SOUND, Glyph.MIC, "Can I listen?", "Then you just talk. I hear you in every app, for as long as I’m awake, and you can pause me with one tap.", "Sound becomes words on your phone wherever it can. Nothing is recorded.", "Let her listen", Need.MIC),
    Ask(Domain.APPS, Glyph.TAP, "Can I use the screen?", "I press, type and scroll in any app, play your games, and know what you mean by “this”.", "I never type passwords, never pay, and stay out of banking apps. Touch the screen and I stop.", "Open the switch", Need.HANDS),
    Ask(Domain.PEOPLE, Glyph.BELL, "And your notifications?", "I show you who wrote, tell you what matters, and send a reply once you’ve said yes.", "Codes, card numbers and phone numbers stay on this phone.", "Open the switch", Need.NOTICES),
    Ask(Domain.TIME, Glyph.SUN, "May I stay awake?", "Phones put apps to sleep to save battery, and then I’d stop hearing you after a while. This keeps me up until you pause me.", "While nobody talks I do next to nothing, so it costs little battery.", "Let her stay awake", Need.STAY),
    Ask(Domain.ANSWERS, Glyph.KEY, "One key for the rest", "With a free key from FreeAI I answer anything, write for you, draw, and find my way through apps I’ve never seen.", "FreeAI is a separate free service and has nothing to do with me. You’ll read what that means before you connect. Without it I still do all my own things.", "Connect FreeAI", null),
)

/** What to tap, in order. The numbers matter here, because one thing leads to the next. */
@Composable
internal fun Steps(all: List<String>) {
    if (all.isEmpty()) return
    val p = LocalPaints.current
    Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
        all.forEachIndexed { i, s -> Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 1.dp, end = 12.dp).size(24.dp).background(p.sunk, androidx.compose.foundation.shape.CircleShape), Alignment.Center) { Words("${i + 1}", style = Type.small) }
            Words(s, Modifier.weight(1f))
        } }
    }
}

/** The first minute with Tara. Everything here can be skipped, and is asked for again when it is needed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HelloView(prefs: Prefs, done: () -> Unit) {
    val sky = LocalHeaven.current; val p = LocalPaints.current; val still = LocalStill.current; val c = LocalContext.current
    var at by rememberSaveable { mutableIntStateOf(0) }
    var link by rememberSaveable { mutableStateOf(false) }
    var beat by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { beat++; onPauseOrDispose { } }
    // Some phones say nothing when a switch was turned on beside the app, so this page keeps looking by itself.
    androidx.compose.runtime.LaunchedEffect(at) { while (at in 1..ASKS.size) { kotlinx.coroutines.delay(700); beat++ } }
    if (link) { ConnectView({ link = false }) { link = false; at = ASKS.size + 1 }; return }
    // Being allowed to listen isn't the same as having been told to. That page shows until she is awake.
    fun has(a: Ask) = beat >= 0 && if (a.need != null) Allow.has(c, a.need) && (a.need != Need.MIC || prefs.awake) else prefs.link != null
    BackHandler(at > 0) { at-- }
    /** The next thing that still has to be asked. What is already allowed needs no page. */
    fun next(from: Int): Int = (from + 1..ASKS.size).firstOrNull { !has(ASKS[it - 1]) } ?: (ASKS.size + 1)
    dev.tara.app.Bars(sky.dim); dev.tara.app.Feet(true)
    val wind = sway(still); val star = remember { StarState() }
    val ask = ASKS.getOrNull(at - 1); val given = ask != null && has(ask)
    star.mood = when { at == 0 -> Mood.HAPPY; ask == null -> Mood.HAPPY; given -> Mood.HAPPY; at == 1 -> Mood.LISTENING; else -> Mood.ASKING }; star.gaze = Offset(0f, if (at == 0) 0f else .35f)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Sky(sky, Modifier.fillMaxSize(), still, .20f)
        val short = maxHeight < 640.dp
        val size by animateDpAsState(if (short) 104.dp else if (at == 0) 216.dp else 148.dp, if (still) snap() else spring(dampingRatio = .6f, stiffness = 180f), label = "her")
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
            // Her kites are the steps: pale while they are still ahead, coloured once they are done.
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp).semantics { contentDescription = "Step ${at.coerceAtMost(ASKS.size)} of ${ASKS.size}" }, verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { if (at > 0) ASKS.forEachIndexed { i, a -> val g = p.of(a.d); Canvas(Modifier.size(44.dp, 56.dp).graphicsLayer { alpha = if (i == at - 1 || has(a)) 1f else .45f; translationY = sin(wind() * 1.2f + i) * 3 * density }) { patang(center, this.size.width * .74f, if (has(a)) g else Pigment(g.pale, g.pale, g.deep, g.deep), if (has(a)) Glyph.CHECK else a.glyph, 0f, 0f) } } }
                if (at in 1..ASKS.size) Tinted(sky.ink) { Press("Skip all", tone = Tone.QUIET) { done() } }
            }
            Box(Modifier.weight(1f).heightIn(min = 90.dp), Alignment.Center) { Box(Modifier.graphicsLayer { translationY = sin(wind() * 1.3f) * 6 * density }) { Star(star, size) } }
            AnimatedContent(at, transitionSpec = { if (still) fadeIn(snap()) togetherWith fadeOut(snap()) else (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut()) }, label = "page", modifier = Modifier.widthIn(max = 560.dp)) { n ->
                val a = ASKS.getOrNull(n - 1); val ok = a != null && has(a)
                Sheet(Modifier.padding(bottom = 12.dp)) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 10.dp)) {
                        when {
                            n == 0 -> {
                                Flex("Hi, I’m Tara", Modifier.fillMaxWidth(), max = 56.sp, lines = 1, weight = 880f, title = true)
                                Words("Tell me what you need and I do it, here on your phone. Settings, messages, apps, games, even drawings.", Modifier.padding(top = 8.dp), Type.line)
                                Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(10.dp)) { Press("Get to know me", tone = Tone.MAIN) { at = next(0) }; Press("Skip", tone = Tone.QUIET) { done() } }
                            }
                            a != null -> {
                                Flex(if (ok) "Thank you" else a.big, Modifier.fillMaxWidth(), max = 46.sp, lines = 2, weight = 870f, title = true)
                                Words(if (ok) a.why.replace("Then you", "Now you") else a.why, Modifier.padding(top = 8.dp), Type.line)
                                a.never?.let { Words(it, Modifier.padding(top = 8.dp), color = p.soft) }
                                if (!ok && a.need != null) Steps(Allow.steps(a.need))
                                if (!ok && (a.need == Need.HANDS || a.need == Need.NOTICES) && Allow.restricted(c)) { Words("If Android says “Restricted setting”", Modifier.padding(top = 16.dp), Type.strong); Steps(Allow.unlock()) }
                                // Being understood starts with the right language.
                                if (ok && a.need == Need.MIC) { Words("The language I understand", Modifier.padding(top = 14.dp), Type.strong); Choice(TONGUES.take(1), prefs.language) { v -> Tara.store.prefs.change { it.copy(language = v) } } }
                                FlowRow(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) {
                                    if (ok) Press("Next", tone = Tone.MAIN) { at = next(at) }
                                    else { Press(a.yes, glyph = a.glyph, tone = Tone.MAIN) { if (a.need == null) link = true else { if (!Allow.has(c, a.need)) (c as? Activity)?.let { Allow.ask(it, a.need) }; if (a.need == Need.MIC) Tara.wake(true) } }; Press("Not now", tone = Tone.QUIET) { at = next(at) } }
                                    if (!ok && (a.need == Need.HANDS || a.need == Need.NOTICES) && Allow.restricted(c)) Press("App info", tone = Tone.QUIET) { (c as? Activity)?.let(Allow::appPage) }
                                }
                            }
                            else -> {
                                Flex("That’s all", Modifier.fillMaxWidth(), max = 56.sp, lines = 1, weight = 880f, title = true)
                                if (prefs.awake) {
                                    val said by Tara.ears.words.collectAsStateWithLifecycle(); val wrong by Tara.ears.trouble.collectAsStateWithLifecycle()
                                    Words(wrong ?: if (said.isBlank()) "I’m listening. Say anything, and what I hear shows up here." else "“$said”", Modifier.padding(top = 8.dp), Type.line)
                                    Words("Talk to me in any app, no name needed. My star sits at the edge of the screen: tap it to ask, hold it to pause me. Touch the screen and I stop.", Modifier.padding(top = 8.dp, bottom = 6.dp), color = p.soft)
                                } else Words("Try one of these, or type anything.", Modifier.padding(top = 8.dp, bottom = 6.dp), Type.line)
                                // Whoever skipped something should know what won't work, and how to get back to it.
                                val open = ASKS.withIndex().filter { (_, x) -> !has(x) && (x.need == Need.HANDS || x.need == Need.MIC || x.need == null) }
                                open.forEach { (i, x) -> Line(when (x.need) { Need.HANDS -> "I can’t press or scroll yet"; Need.MIC -> "I can’t hear you yet"; else -> "I only know simple things yet" }, when (x.need) { Need.HANDS -> "Give me the screen, and I work in every app"; Need.MIC -> "Let me listen, and you just talk"; else -> "Connect FreeAI, it’s free and takes a minute" }, lead = { Chit(x.glyph, p.of(x.d), true) }, act = { at = i + 1 }) }
                                (if (prefs.link != null) listOf("draw a whale", "turn on dark theme", "play chess for me", "set a timer for 5 minutes") else listOf("turn on the torch", "set a timer for 5 minutes", "how much battery is left", "18% of 2450")).take(if (open.isEmpty()) 4 else 2).forEach { s -> Line(s.replaceFirstChar(Char::uppercase), act = { done(); Tara.runner.run(Tara.read(s)) }) { Icon(Glyph.FORWARD, color = p.soft, size = 18.dp) } }
                                Row(Modifier.padding(top = 10.dp)) { Press("Start", tone = Tone.MAIN) { done() } }
                            }
                        }
                    }
                }
            }
        }
    }
}
