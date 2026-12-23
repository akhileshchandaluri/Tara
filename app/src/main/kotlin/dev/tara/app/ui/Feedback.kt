package dev.tara.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.Tara
import dev.tara.app.data.Letter
import dev.tara.app.data.Maker
import dev.tara.app.phone.Clockwork
import dev.tara.engine.Domain
import kotlinx.coroutines.launch
import java.time.LocalDate

private enum class Kind(val label: String, val ask: String) {
    IDEA("An idea", "What should Tara be able to do?"),
    WRONG("Something’s wrong", "What did you say or tap, and what happened?"),
    BETTER("Could be better", "What’s slow, confusing or ugly?"),
}

/** Ideas, problems and wishes, straight to whoever makes Tara. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Feedback(foot: @Composable (ink: Color) -> Unit) {
    val p = LocalPaints.current; val c = LocalContext.current; val focus = LocalFocusManager.current; val scope = rememberCoroutineScope()
    val maker = Maker.NAME.substringBefore(' ')
    val letters by Tara.store.letters.flow.collectAsStateWithLifecycle()
    val fresh by Tara.store.fresh.flow.collectAsStateWithLifecycle()
    val direct = remember(fresh.news) { Tara.letters.form != null }
    var kind by rememberSaveable { mutableStateOf(Kind.IDEA) }
    var text by rememberSaveable { mutableStateOf("") }
    var reply by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    val model = if (phone) Tara.letters.phone else ""

    fun send() {
        if (text.isBlank()) { said = "Write a few words first."; return }
        focus.clearFocus()
        if (!direct) { c.visit(Tara.letters.issue(kind.label, text.trim(), model)); return }
        busy = true; said = null
        scope.launch {
            val ok = Tara.letters.send(Letter(System.currentTimeMillis(), kind.label, text.trim(), reply.trim(), model))
            busy = false; text = ""
            said = if (ok) "Thank you. $maker has it now." else "It’s kept here and leaves by itself once you’re online."
        }
    }

    Room("Feedback", foot) {
        item(key = "write") {
            Column(Modifier.lane().padding(top = 14.dp)) {
                Words("Tell $maker what’s wrong, what’s missing or what you’d love.", style = Type.line)
                Choice(Kind.entries.map { it to it.label }, kind) { kind = it; said = null }
                Field(text, kind.ask, Modifier.padding(top = 14.dp), action = ImeAction.Default, lines = 12, tall = 150.dp) { text = it.take(4000); said = null }
                if (direct) Field(reply, "Email or username, if you want an answer", Modifier.padding(top = 10.dp)) { reply = it.take(120) }
                Line("Add which phone it is", if (phone) model else "Only your words are sent", tail = { Lever(phone, "Add which phone it is") { phone = it } })
                FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) {
                    Press(if (busy) "Sending" else if (direct) "Send" else "Send on GitHub", glyph = Glyph.UP, tone = Tone.MAIN, enabled = !busy) { send() }
                    if (direct) Press("Open as a GitHub issue", tone = Tone.QUIET) { c.visit(Tara.letters.issue(kind.label, text.trim(), model)) }
                }
                said?.let { Words(it, Modifier.padding(top = 12.dp), Type.strong) }
                Words(
                    if (direct) "Only $maker can read it. Nothing is sent before you tap Send, and nothing goes along but what you see here."
                    else "This opens a new issue with your words filled in. You need a GitHub account, and everyone can read it there.",
                    Modifier.padding(top = 12.dp), Type.small, p.soft
                )
            }
        }
        if (letters.isNotEmpty()) {
            item(key = "head") { Head("What you sent", Modifier.lane().padding(top = 30.dp, bottom = 4.dp)) }
            items(letters.sortedByDescending { it.id }, key = { it.id }) { l ->
                val at = Clockwork.local(l.id)
                Line(l.text, "${day(at.toLocalDate(), LocalDate.now())}, ${if (l.sent > 0) "arrived" else "waits for the internet"}", Modifier.lane(), lead = { Chit(if (l.sent > 0) Glyph.CHECK else Glyph.WAIT, p.of(Domain.PEOPLE), l.sent > 0) })
            }
        }
    }
}
