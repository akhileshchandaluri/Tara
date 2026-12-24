package dev.tara.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.BuildConfig
import dev.tara.app.Tara
import dev.tara.app.data.Maker
import dev.tara.app.phone.Updater.Step
import dev.tara.engine.Say
import kotlinx.coroutines.launch
import kotlin.math.sin

/** Opens a page in the browser. */
internal fun Context.visit(address: String) { visit(Uri.parse(address)) }
internal fun Context.visit(address: Uri) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, address).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

/** Lets someone choose where these words go. */
internal fun Context.share(text: String) { runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

/** A newer Tara: what is new, one button, and how far it is. She climbs while it arrives and is happy once it is in place. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FreshView(close: () -> Unit) {
    val u = Tara.updater
    val c = LocalContext.current; val sky = LocalHeaven.current; val p = LocalPaints.current; val still = LocalStill.current
    val scope = rememberCoroutineScope()
    val s by u.state.collectAsStateWithLifecycle()
    val memory by Tara.store.fresh.flow.collectAsStateWithLifecycle()
    val newer = remember(memory.news) { u.newer(memory) }
    val arrived = remember { memory.arrived }
    var asked by remember { mutableStateOf(false) }
    var silent by remember { mutableStateOf(false) }
    val busy = s.step == Step.LOADING || s.step == Step.INSTALLING
    BackHandler { if (busy) u.stop(); close() }
    DisposableEffect(Unit) { onDispose { if (arrived) Tara.store.fresh.change { it.copy(arrived = false) } } }
    // Back from Android's switch: she goes on without being asked a second time.
    // Whoever opens this page wants to know now, and not after one more tap.
    LaunchedEffect(Unit) { if (newer == null && !arrived && !busy) { val ok = u.look(); silent = !ok; asked = ok } }
    LifecycleResumeEffect(s.step) { if (s.step == Step.ASKING && u.permitted()) u.update(); onPauseOrDispose { } }

    dev.tara.app.Bars(sky.dim); dev.tara.app.Feet(p.dark)
    val wind = sway(still); val star = remember { StarState() }
    star.mood = when { s.trouble != null || silent -> Mood.SORRY; busy -> Mood.WORKING; s.step == Step.ASKING -> Mood.ASKING; arrived || newer != null -> Mood.HAPPY; else -> Mood.IDLE }
    val rise by animateFloatAsState(when { arrived -> 1f; s.step == Step.INSTALLING -> 1f; s.step == Step.LOADING -> s.part; else -> 0f }, if (still) snap() else spring(dampingRatio = .75f, stiffness = 60f), label = "rise")
    star.gaze = Offset(0f, .35f - .9f * rise)

    Box(Modifier.fillMaxSize()) {
        Sky(sky, Modifier.fillMaxSize(), still, .22f)
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val most = maxHeight * .66f
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                    val way = maxHeight * .17f
                    Box(Modifier.graphicsLayer { translationY = way.toPx() * (1 - 2 * rise) + sin(wind() * 1.3f) * 6 * density }) { Star(star, 148.dp) }
                }
                Sheet(Modifier.widthIn(max = 640.dp).heightIn(max = most).padding(bottom = 12.dp)) {
                    Column((if (still) Modifier else Modifier.animateContentSize(spring(dampingRatio = .85f, stiffness = 500f))).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 10.dp)) {
                        @Composable fun big(t: String) = Flex(t, Modifier.fillMaxWidth(), max = 50.sp, lines = 2, weight = 880f, title = true)
                        // However long the list is, the button below it stays in sight.
                        @Composable fun news(l: List<String>) = Column(Modifier.padding(top = 4.dp).heightIn(max = most * .42f).verticalScroll(rememberScrollState())) { l.forEach { Row(Modifier.padding(top = 10.dp)) { Icon(Glyph.CHECK, Modifier.padding(top = 3.dp, end = 10.dp), size = 18.dp, pen = 2.6f); Words(it) } } }
                        when {
                            s.step == Step.LOADING -> {
                                big("Fetching ${Say.number(s.part * 100.0, 0)}%")
                                Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(p.sunk).semantics { progressBarRangeInfo = ProgressBarRangeInfo(s.part, 0f..1f) }) {
                                    Box(Modifier.fillMaxWidth(s.part.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(p.star))
                                }
                                Words("Then I check that it really comes from my own page.", Modifier.padding(top = 12.dp), color = p.soft)
                                Row(Modifier.padding(top = 14.dp)) { Press("Stop") { u.stop() } }
                            }
                            s.step == Step.INSTALLING -> { big("Back in a moment"); Words("Android is putting the new version in place. I’m running again by myself in a few seconds, and everything you saved stays.", Modifier.padding(top = 8.dp), Type.line) }
                            s.step == Step.ASKING -> {
                                big("Android asks once")
                                Words("Because I don’t come from a store, you decide whether I may update myself. It’s only used for that.", Modifier.padding(top = 8.dp), Type.line)
                                Steps(listOf("Tap Open the switch", "Turn on Allow from this source", "Come back here, and I go on by myself"))
                                FlowRow(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) { Press("Open the switch", tone = Tone.MAIN) { u.permit(c) }; Press("Not now", tone = Tone.QUIET) { u.stop(); close() } }
                            }
                            arrived -> {
                                big("Tara ${BuildConfig.VERSION_NAME} is here")
                                Words("I’m running again, and everything you saved is still there.", Modifier.padding(top = 8.dp), Type.line)
                                memory.news?.takeIf { it.code == BuildConfig.VERSION_CODE }?.let { news(it.notes) }
                                Row(Modifier.padding(top = 18.dp)) { Press("Good", tone = Tone.MAIN) { close() } }
                            }
                            newer != null -> {
                                big("Tara ${newer.name} is ready")
                                s.trouble?.let { Words(it, Modifier.padding(top = 8.dp), Type.strong) }
                                news(newer.notes)
                                FlowRow(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) {
                                    Press(if (s.trouble == null) "Update now" else "Try again", glyph = Glyph.DOWNLOAD, tone = Tone.MAIN) { u.update() }
                                    if (s.trouble == null) Press("Later", tone = Tone.QUIET) { close() } else Press("Download page", tone = Tone.QUIET) { c.visit(Maker.DOWNLOAD) }
                                }
                                if (newer.size > 0) Words("${Say.number(newer.size / 1_048_576.0, 1)} MB. Everything you saved stays.", Modifier.padding(top = 10.dp), Type.small, p.soft)
                            }
                            else -> {
                                big(when { s.step == Step.LOOKING -> "Looking"; silent -> "No answer"; asked -> "This is the newest"; else -> "Tara ${BuildConfig.VERSION_NAME}" })
                                Words(if (silent) "My page can’t be reached. Check your internet connection and try again." else "New versions come from my own page on GitHub. I look there whenever you open me, and tell you when there is one.", Modifier.padding(top = 8.dp), Type.line)
                                FlowRow(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) {
                                    Press("Look now", tone = Tone.MAIN, enabled = s.step == Step.REST) { scope.launch { val ok = u.look(); silent = !ok; asked = ok } }
                                    Press("What’s new", tone = Tone.QUIET) { c.visit(Maker.HOME + "/releases") }
                                }
                            }
                        }
                    }
                }
            }
            if (!busy) Tinted(sky.ink) { Round(Glyph.CLOSE, "Close", Modifier.padding(start = 10.dp, top = 6.dp), size = 52.dp, icon = 20.dp) { close() } }
        }
    }
}
