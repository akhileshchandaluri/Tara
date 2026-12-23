package dev.tara.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tara.app.Tara
import dev.tara.app.data.Link
import dev.tara.engine.Domain
import dev.tara.engine.Say
import dev.tara.engine.Wire
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Everything inside is drawn in [ink], for use on a coloured ground. */
@Composable
fun Tinted(ink: androidx.compose.ui.graphics.Color, content: @Composable () -> Unit) {
    val p = LocalPaints.current
    CompositionLocalProvider(LocalPaints provides p.copy(ink = ink, soft = ink.copy(alpha = .82f), line = ink.copy(alpha = .28f), sunk = ink.copy(alpha = .13f), raised = ink.copy(alpha = .2f)), content = content)
}

/** Services that speak the same format as FreeAI. The last one is a program on someone's own computer, whose address they fill in. */
private val SERVICES = listOf("OpenRouter" to "https://openrouter.ai/api/v1", "Groq" to "https://api.groq.com/openai/v1", "Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai", "OpenAI" to "https://api.openai.com/v1", "Mistral" to "https://api.mistral.ai/v1", "DeepSeek" to "https://api.deepseek.com/v1", "My computer" to "http://192.168.1.10:11434/v1")
private const val KEYS = "https://www.freeai.com/settings/api"

/** Connecting FreeAI: get a key, paste it, done. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectView(close: () -> Unit, ready: () -> Unit) {
    val c = LocalContext.current
    val still = LocalStill.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    var other by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var doing by remember { mutableStateOf<String?>(null) }
    var part by remember { mutableStateOf(0f) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var made by remember { mutableStateOf<Link?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val star = remember { StarState() }
    star.mood = when { trouble != null -> Mood.SORRY; made != null -> Mood.HAPPY; doing != null -> Mood.WORKING; else -> Mood.IDLE }
    BackHandler { job?.cancel(); close() }

    fun connect() {
        val url = if (other) Wire.base(address) else Wire.FREEAI
        trouble = when {
            url == null -> "That address doesn’t look right. It usually ends in /v1, and has to start with https unless it’s a computer on your own Wi-Fi."
            !other && key.isBlank() -> "Paste your key first."
            else -> null
        }
        if (trouble != null || url == null) return
        focus.clearFocus()
        doing = "Checking the key"; part = .12f
        job = scope.launch {
            val (offers, bad) = Tara.talk.check(url, key)
            if (bad != null && !(other && model.isNotBlank())) { doing = null; part = 0f; trouble = said(bad, other); return@launch }
            val (link, worse) = Tara.talk.tune(url, key, offers, model.takeIf { other }) { i, n -> doing = if (i > 1) "Trying route $i of $n" else "Saying hello"; part = .45f + .5f * (i - 1) / n }
            doing = null
            if (link == null) { part = 0f; trouble = said(worse!!, other); return@launch }
            val own = key; Tara.vault.put(own)
            Tara.store.prefs.change { it.copy(link = link) }
            key = ""; part = 1f; made = link
            // The other routes are compared while the person already uses this one.
            if (!other || model.isBlank()) Tara.scope.launch { val better = Tara.talk.settle(link, own, offers); Tara.store.prefs.change { if (it.link?.url == link.url) it.copy(link = better) else it } }
        }
    }

    val sky = LocalHeaven.current; val p = LocalPaints.current
    dev.tara.app.Bars(sky.dim); dev.tara.app.Feet(p.dark)
    val rise by animateFloatAsState(if (made != null) 1f else part, if (still) snap() else spring(dampingRatio = .7f, stiffness = 90f), label = "rise")
    star.gaze = Offset(.8f, -.15f - .7f * part)
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Box(Modifier.fillMaxSize()) {
        Sky(sky, Modifier.fillMaxSize(), still, .22f)
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val most = if (typing) maxHeight else maxHeight * .70f
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Flight(star, rise, made != null, Modifier.weight(1f).fillMaxWidth())
                Sheet(Modifier.widthIn(max = 640.dp).heightIn(max = most).padding(bottom = 12.dp)) {
                    Column((if (still) Modifier else Modifier.animateContentSize(spring(dampingRatio = .85f, stiffness = 500f))).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 8.dp)) {
                        val done = made
                        when {
                            done != null -> {
                                Flex("Connected", Modifier.fillMaxWidth(), max = 60.sp, lines = 1, weight = 900f, title = true)
                                Words("The first words came back in ${Say.number((done.first / 1000.0).coerceAtLeast(.1), 1)}\u00a0seconds.", Modifier.padding(top = 8.dp), Type.line)
                                Words("Ask me anything now. I’ll try a few other routes on the side and keep the best. What I already knew still happens on the phone, at once.", Modifier.padding(top = 6.dp), color = p.soft)
                                Row(Modifier.padding(top = 18.dp)) { Press("Start", tone = Tone.MAIN) { ready() } }
                            }
                            doing != null -> {
                                Flex(doing!!, Modifier.fillMaxWidth(), max = 46.sp, lines = 2, weight = 860f, title = true)
                                Words("I send a made-up sentence and see whether what comes back makes sense to me.", Modifier.padding(top = 8.dp), color = p.soft)
                                Row(Modifier.padding(top = 16.dp)) { Press("Stop") { job?.cancel(); doing = null; part = 0f } }
                            }
                            else -> {
                                Flex(if (other) "Another service" else "Connect FreeAI", Modifier.fillMaxWidth(), max = 46.sp, lines = 1, weight = 880f, title = true)
                                Words(if (other) "Any service that speaks the usual chat format works, and so does a model on your own computer." else "It’s free. I use it to answer questions, write, draw, and find my way through apps.", Modifier.padding(top = 8.dp), Type.line)
                                Gap(18.dp)
                                if (!other) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f).padding(end = 12.dp)) { Words("First, get a key", style = Type.strong); Words("Sign in, choose Create token and copy it.", Modifier.padding(top = 2.dp), Type.small, p.soft) }
                                        Press("Open FreeAI", glyph = Glyph.GLOBE) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KEYS))) } }
                                    }
                                    Gap(16.dp); Words("Then paste it here", style = Type.strong)
                                } else {
                                    FlowRow(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { SERVICES.forEach { (n, u) -> Press(n) { address = u; trouble = null } } }
                                    Words("Address", style = Type.strong); Gap(8.dp)
                                    Field(address, "https://example.com/v1", action = ImeAction.Next, type = KeyboardType.Uri) { address = it }
                                    Gap(14.dp); Words("Model, if you know its name", style = Type.strong); Gap(8.dp)
                                    Field(model, "Tara picks the quickest", action = ImeAction.Next, type = KeyboardType.Ascii) { model = it }
                                    Gap(14.dp); Words("Key, if it needs one", style = Type.strong)
                                }
                                Gap(8.dp)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Field(key, if (other) "Key" else "fai_…", Modifier.weight(1f), type = KeyboardType.Password, mask = if (shown) VisualTransformation.None else PasswordVisualTransformation(), done = ::connect) { key = it.trim() }
                                    // Whoever has just copied a key has nothing to type.
                                    if (key.isEmpty()) Press("Paste", Modifier.padding(start = 8.dp), Glyph.COPY) { copied(c)?.let { key = it; trouble = null } }
                                    else Round(Glyph.EYE, if (shown) "Hide the key" else "Show the key") { shown = !shown }
                                }
                                if (!other) Notice()
                                trouble?.let { Row(Modifier.padding(top = 12.dp)) { Icon(Glyph.CLOSE, Modifier.padding(top = 3.dp, end = 8.dp), size = 18.dp, pen = 2.6f); Words(it, style = Type.strong) } }
                                FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(10.dp)) {
                                    Press("Connect", tone = Tone.MAIN) { connect() }
                                    Press(if (other) "Use FreeAI instead" else "Use another service", tone = Tone.QUIET) { other = !other; trouble = null }
                                }
                                Gap(18.dp)
                                Words("What leaves this phone", style = Type.strong)
                                Words("Only what you ask about. Codes, card numbers, phone numbers and email addresses are taken out on this phone first. Your key is sealed by the phone’s own security chip and is never backed up.", Modifier.padding(top = 4.dp), Type.small, p.soft)
                                Gap(8.dp)
                            }
                        }
                    }
                }
            }
            if (!typing) Tinted(sky.ink) { Round(Glyph.CLOSE, "Close", Modifier.padding(start = 10.dp, top = 6.dp), size = 52.dp, icon = 20.dp) { job?.cancel(); close() } }
        }
    }
}

/** What everyone should know before a key goes in: whose service this is, what it may do with their words, and that Tara takes nothing. */
@Composable
private fun Notice() {
    val p = LocalPaints.current; val c = LocalContext.current
    @Composable fun fact(glyph: Glyph, title: String, text: String) = Row(Modifier.padding(bottom = 12.dp)) {
        Icon(glyph, Modifier.padding(top = 2.dp, end = 12.dp), size = 20.dp)
        Column { Words(title, style = Type.strong); Words(text, Modifier.padding(top = 1.dp), Type.small, p.soft) }
    }
    Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.sunk).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
        fact(Glyph.PLUG, "FreeAI isn’t part of Tara", "It’s a separate, free service that gives out keys. Tara has nothing to do with it and can’t answer for it.")
        fact(Glyph.CLOUD, "It may learn from what you ask", "FreeAI passes your words on to free AI providers, and they may use them to train their models. Keep real secrets out.")
        fact(Glyph.SHIELD, "Tara takes nothing from you", "She has no server, no account and no tracking. What you say and do is never sent to us.")
        Press("Read FreeAI’s privacy page", Modifier.offset(x = (-12).dp), tone = Tone.QUIET) { c.visit(dev.tara.app.data.Maker.FREEAI_PRIVACY) }
    }
}

/** What was copied last, if it could be a key: one word, not too long. */
private fun copied(c: android.content.Context): String? = runCatching { c.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(c)?.toString()?.trim() }.getOrNull()?.takeIf { it.length in 8..400 && it.none(Char::isWhitespace) }

/** Small kites that join in once the string holds: where they fly, how wide they are, and what they stand for. */
private val FRIENDS = listOf(Triple(Offset(.93f, .62f), 30f, Domain.TIME), Triple(Offset(.50f, .13f), 36f, Domain.SOUND), Triple(Offset(.17f, .22f), 30f, Domain.PLACES), Triple(Offset(.60f, .74f), 24f, Domain.PEOPLE), Triple(Offset(.95f, .16f), 26f, Domain.APPS))

/**
 * Her string to FreeAI’s kite. It lies low and pale until there is a key, climbs with every step of the check, and flies
 * high and in full colour once words have really come back.
 */
@Composable
private fun Flight(star: StarState, rise: Float, joined: Boolean, modifier: Modifier) = BoxWithConstraints(modifier) {
    if (maxHeight < 120.dp) return@BoxWithConstraints
    val still = LocalStill.current; val wind = sway(still); val p = LocalPaints.current; val g = p.of(Domain.ANSWERS); val sky = LocalHeaven.current
    val joy by animateFloatAsState(if (joined) 1f else 0f, if (still) snap() else androidx.compose.animation.core.tween(1500), label = "joy")
    val big = minOf(maxHeight * .50f, 138.dp)
    Canvas(Modifier.fillMaxSize()) {
        val t = wind(); val her = Offset(size.width * .28f, size.height * .64f)
        val kite = Offset(size.width * (.76f + .02f * kotlin.math.sin(t * .7f)), size.height * (.64f - .38f * rise) + kotlin.math.sin(t * 1.1f) * 5 * density)
        FRIENDS.forEachIndexed { i, (at, w, d) -> val k = (joy * 1.8f - i * .16f).coerceIn(0f, 1f); if (k > 0f) patang(Offset(size.width * at.x, size.height * (at.y + (1 - k) * .5f) + kotlin.math.sin(t * 1.3f + i * 2) * 4 * density), w * density * (.5f + .5f * k), p.of(d), d.glyph, 1f, kotlin.math.sin(t * 3 + i)) }
        val slack = size.height * .30f * (1 - rise)
        val string = androidx.compose.ui.graphics.Path().apply { moveTo(her.x, her.y); quadraticTo((her.x + kite.x) / 2, maxOf(her.y, kite.y) * .72f + minOf(her.y, kite.y) * .28f + slack, kite.x, kite.y) }
        drawPath(string, sky.ink, if (joined) .95f else .6f, androidx.compose.ui.graphics.drawscope.Stroke((if (joined) 2.2f else 1.5f) * density, cap = androidx.compose.ui.graphics.StrokeCap.Round, pathEffect = if (joined) null else androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7 * density, 7 * density))))
        rotate(kotlin.math.sin(t * .9f) * 5 + 14 - 10 * rise, kite) { patang(kite, (74 + 30 * rise) * density, if (joined) g else Pigment(g.pale, g.pale, g.deep, g.deep), if (joined) Glyph.CHECK else Glyph.KEY, 1f, kotlin.math.sin(t * 3)) }
    }
    Box(Modifier.offset(maxWidth * .28f - big / 2, maxHeight * .64f - big / 2).graphicsLayer { translationY = kotlin.math.sin(wind() * 1.3f) * 5 * density }) { Star(star, big) }
}

private fun said(t: dev.tara.engine.Trouble, other: Boolean): String = when (t.snag) {
    dev.tara.engine.Snag.KEY, dev.tara.engine.Snag.BLOCKED -> if (other) "That service didn’t accept the key." else "FreeAI didn’t accept that key. Copy the whole token, starting with fai_, and paste it again."
    dev.tara.engine.Snag.OFFLINE -> "You’re offline. Connect to the internet and try again."
    dev.tara.engine.Snag.GONE -> "No model answered there. Type a model’s name and try again."
    dev.tara.engine.Snag.DOWN -> if (other) "Nothing answered at that address." else "FreeAI can’t be reached right now. Try again in a minute."
    else -> "The key works, but no route answered in time. Try again in a minute."
}
