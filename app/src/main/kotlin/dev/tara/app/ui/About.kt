package dev.tara.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.BuildConfig
import dev.tara.app.Tara
import dev.tara.app.data.Maker
import dev.tara.engine.Domain

/** Who makes Tara, how she works, what happens to what someone says, and where her code is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutView(close: () -> Unit, fresh: () -> Unit, feedback: () -> Unit) {
    BackHandler { close() }
    val p = LocalPaints.current; val c = LocalContext.current; val g = p.of(Domain.PEOPLE); dev.tara.app.Bars(p.dark); dev.tara.app.Feet(p.dark)
    val memory by Tara.store.fresh.flow.collectAsStateWithLifecycle()
    val newer = remember(memory.news) { Tara.updater.newer(memory) }
    val font = remember { runCatching { c.assets.open("OFL.txt").bufferedReader().readText() }.getOrDefault("") }
    var letters by rememberSaveable { mutableStateOf(false) }

    @Composable fun part(title: String, text: String, more: (@Composable () -> Unit)? = null) = Column(Modifier.lane().padding(top = 26.dp)) {
        Head(title); Words(text, Modifier.padding(top = 4.dp)); more?.let { Box(Modifier.padding(top = 12.dp)) { it() } }
    }

    Column(Modifier.fillMaxSize().background(p.base).windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.lane()) {
            Row(Modifier.offset(x = (-12).dp).padding(top = 6.dp)) { Round(Glyph.CLOSE, "Close", icon = 20.dp) { close() } }
            Flex("Tara ${BuildConfig.VERSION_NAME}", Modifier.fillMaxWidth(), max = 60.sp, lines = 1, weight = 880f, title = true)
            Line(if (newer != null) "Tara ${newer.name} is ready" else "Is there a newer one?", if (newer != null) "One tap puts it in place" else "Looks on her page on GitHub", act = fresh) { Icon(if (newer != null) Glyph.DOWNLOAD else Glyph.FORWARD, color = p.soft, size = 20.dp) }
        }
        Box(Modifier.fillMaxWidth().padding(top = 8.dp).card(g.solid)) {
            Tinted(g.on) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 24.dp)) {
                    Flex("Made by ${Maker.NAME}", Modifier.fillMaxWidth(), max = 46.sp, lines = 3, weight = 880f, title = true)
                    Words(Maker.INTRO, Modifier.padding(top = 8.dp), Type.line)
                    FlowRow(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
                        Press("GitHub", glyph = Glyph.GLOBE) { c.visit(Maker.GITHUB) }
                        if (Maker.LINKEDIN.isNotEmpty()) Press("LinkedIn", glyph = Glyph.PERSON) { c.visit(Maker.LINKEDIN) }
                        Press("Send feedback", glyph = Glyph.MESSAGE) { feedback() }
                    }
                }
            }
        }
        Line("Give Tara a star", "On GitHub. It helps other people find her", Modifier.lane().padding(top = 6.dp), act = { Tara.store.prefs.change { it.copy(fond = 1) }; c.visit(Maker.HOME) }) { Icon(Glyph.STAR, color = p.soft, size = 20.dp) }
        Line("Share Tara", "Send a friend the link to download her", Modifier.lane(), act = { c.share("Tara does things on your phone when you ask her: ${Maker.DOWNLOAD}") }) { Icon(Glyph.SHARE, color = p.soft, size = 20.dp) }
        part("How she works", "Tara reads what you say on the phone itself, faster than the screen can draw it. She does it through Android’s own controls, then looks whether it really happened before she says so. What she can’t do alone goes to FreeAI, and she remembers how it was done.")
        part("What she never does", "Pay, type a password, answer Android’s permission questions, or work inside banking and password apps. Sending waits for your yes, unless you switch that off.")
        part("What happens to your data", "It stays on this phone. Tara has no server, no account, no ads and no tracking, so whoever makes her never sees what you say or do. They only read what you send on the Feedback page.")
        part("FreeAI isn’t part of Tara", "It’s a separate, free service that gives out keys. Tara has nothing to do with it and can’t answer for it. FreeAI passes what you ask on to free AI providers, and they may use it to train their models. So keep real secrets out of what you ask.") { Press("FreeAI’s privacy page", glyph = Glyph.GLOBE) { c.visit(Maker.FREEAI_PRIVACY) } }
        part("Open for everyone", "Tara’s code is free under the Apache License 2.0. You may use it, change it and build on it. Whoever passes it on keeps the note that says ${Maker.NAME} made the original.") { FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Press("See the code", glyph = Glyph.GLOBE) { c.visit(Maker.HOME) }; Press("Licence", tone = Tone.QUIET) { c.visit(Maker.LICENCE) } } }
        part("Made with", "Kotlin, kotlinx.coroutines, kotlinx.serialization, AndroidX and Jetpack Compose, OkHttp and PaddleOCR, all under the Apache License 2.0, and ONNX Runtime under the MIT License. Her ear is the community model of Kroko ASR by Banafo (CC BY-SA 4.0). Weather comes from Open-Meteo (CC BY 4.0), exchange rates from Frankfurter. The letters are a subset of Roboto Flex. The names of apps belong to their owners, and Tara isn’t connected to any of them.")
        Column(Modifier.lane().padding(top = 8.dp, bottom = 30.dp)) {
            if (font.isNotEmpty()) { Press(if (letters) "Hide the font’s licence" else "The font’s licence", Modifier.offset(x = (-12).dp), tone = Tone.QUIET) { letters = !letters }; if (letters) Words(font, Modifier.padding(top = 6.dp), Type.small, p.soft) }
        }
    }
}
