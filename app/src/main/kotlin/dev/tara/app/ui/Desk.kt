package dev.tara.app.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.tara.app.Tara
import dev.tara.app.data.By
import dev.tara.engine.Gap
import dev.tara.engine.Names
import dev.tara.engine.Reading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the person is saying to Tara right now. The rules read every keystroke at once, in the same frame it appears. What the
 * model on the phone makes of it follows a moment later from another thread, so typing is never held up.
 */
@Stable
class Desk {
    var text by mutableStateOf(TextFieldValue())
        private set
    var reading by mutableStateOf<Reading?>(null)
        private set
    var offers by mutableStateOf<List<String>>(emptyList())
        private set
    /** Goes up with every key, so the star can feel it. */
    var strokes by mutableIntStateOf(0)
        private set
    var trouble by mutableStateOf<String?>(null)
    /** Set while the last question is waiting for a typed answer, such as "Who to?". */
    var gap by mutableStateOf<Gap?>(null)

    val blank get() = text.text.isBlank()
    /** Counts what was typed, so an answer to older words is let go. */
    private var latest = 0
    private var sending = false

    fun type(v: TextFieldValue) {
        val moved = v.text != text.text
        text = v
        if (moved) { strokes++; trouble = null; think() }
    }

    fun put(s: String) = type(TextFieldValue(s, TextRange(s.length)))
    fun clear() { latest++; text = TextFieldValue(); reading = null; offers = emptyList(); gap = null; trouble = null }

    /** Reads the words again, for when an app or contact list arrived after they were typed. */
    fun think() {
        val said = text.text
        if (said.isBlank()) { reading = null; offers = emptyList(); return }
        val whole = gap?.with(said) ?: said
        val first = Tara.read(whole, deep = false); reading = first; val n = ++latest
        Tara.scope.launch {
            val r = withContext(Dispatchers.Default) { Tara.read(whole) }; if (n != latest) return@launch
            if (r != first) reading = r; if (!r.local && r.gap == null && !r.declined) Tara.talk.warm()
        }
        offers = if (gap != null) emptyList() else Tara.mind.value.suggest.complete(said, 4).filter { Names.plain(it) != Names.plain(said) }
    }

    /** The rest of the likeliest request, shown faintly after the cursor. */
    val ghost: String? get() = if (gap != null || blank) null else offers.firstOrNull { it.startsWith(text.text, ignoreCase = true) && it.length > text.text.length }?.substring(text.text.length)

    fun send(by: By = By.YOU) {
        if (reading == null || sending) return
        val said = text.text; val whole = gap?.with(said) ?: said; sending = true
        Tara.scope.launch {
            // Mostly it is known already. Whoever types quickly and sends at once waits for it here, and not on the screen.
            val r = try { withContext(Dispatchers.Default) { Tara.read(whole) } } finally { sending = false }
            if (r.gap != null && r.acts.isEmpty()) { gap = r.gap; latest++; text = TextFieldValue(); reading = null; offers = emptyList(); Tara.runner.dismiss(); return@launch }
            clear(); Tara.runner.run(r, by)
        }
    }

    fun go(said: String, by: By = By.YOU) { put(said); send(by) }

    fun listen(refused: () -> Unit) {
        val ear = Tara.ear
        if (ear.on.value) { ear.finish(); return }
        if (!ear.allowed) { refused(); return }
        trouble = null
        if (!ear.able) { trouble = "This phone has no voice typing. Install Speech Services by Google, or use the microphone on your keyboard."; return }
        if (!blank) clear()
        ear.start({ said, final -> put(said); if (final) send(By.VOICE) }) { trouble = it }
    }
}
