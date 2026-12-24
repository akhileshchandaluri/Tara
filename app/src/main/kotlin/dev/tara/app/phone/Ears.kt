package dev.tara.app.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import dev.tara.app.Tara
import dev.tara.app.data.By
import dev.tara.app.data.Store
import dev.tara.engine.Bands
import dev.tara.engine.Hush
import dev.tara.engine.Names
import dev.tara.engine.OwnSound
import dev.tara.engine.Overheard
import dev.tara.engine.SpeechGate
import dev.tara.engine.dictated
import dev.tara.engine.freeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Tara's ears while she is awake. The microphone stays open until someone pauses her, but sound only becomes words while
 * someone is talking, and on the phone wherever it can. One sentence is one short session, fed from Tara's own recording,
 * so nothing is lost between two sentences and the phone never beeps.
 */
class Ears(private val context: Context, private val store: Store, private val scope: CoroutineScope) {
    enum class State { OFF, /** Open, and nobody is talking. */ QUIET, HEARING, /** The sentence is over and becoming words. */ SETTLING }

    private val mode = MutableStateFlow(State.OFF)
    val state: StateFlow<State> get() = mode
    private val said = MutableStateFlow("")
    /** What is being said right now, as far as it has been understood. */
    val words: StateFlow<String> get() = said
    private val loud = MutableStateFlow(0f)
    val level: StateFlow<Float> get() = loud
    private val wrong = MutableStateFlow<String?>(null)
    /** Why she can't hear, in words for the person. */
    val trouble: StateFlow<String?> get() = wrong

    private val audio = context.getSystemService(AudioManager::class.java)
    private var mic: SpeechRecognizer? = null
    private var thread: Thread? = null
    @Volatile private var open = false
    /** A recording to hear instead of the microphone, for tests. */
    @Volatile var tape: ShortArray? = null
    private var line: Line? = null
    /** How far the sentence rose above what is playing, for the log. */
    @Volatile private var peak = 0.0
    private val queue = ArrayDeque<Line>()
    private var simple: Job? = null
    /** Until when the next words are most likely a reply to her. */
    private var attentive = 0L

    val allowed get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private val near get() = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    val able get() = near || SpeechRecognizer.isRecognitionAvailable(context)
    /** True when sound becomes words on this phone, without anyone's servers. */
    val local get() = near && !far
    /** Newer Androids understand a recording. On older ones the recogniser has to hold the microphone itself. */
    private var fed = Build.VERSION.SDK_INT >= 33
    /** Set once the language turned out to be missing on the phone, so the ordinary recogniser is used. */
    private var far = false

    fun open(): Boolean {
        if (open) return true
        wrong.value = null
        if (!allowed) { wrong.value = "Tara needs the microphone to hear you."; return false }
        if (!able) { wrong.value = "This phone has no speech recognition. Install Speech Services by Google."; return false }
        open = true; mode.value = State.QUIET
        if (fed) thread = Thread(::listen, "tara-ears").also { it.priority = Thread.MAX_PRIORITY; it.start() } else loop()
        return true
    }

    fun close() {
        open = false; thread = null; simple?.cancel(); simple = null
        queue.forEach { it.drop() }; queue.clear(); line?.drop(); line = null
        mic?.let { it.cancel(); it.destroy() }; mic = null
        mode.value = State.OFF; said.value = ""; loud.value = 0f
    }

    /** She has just said or asked something. For a few seconds a reply needs no name. */
    fun attend(ms: Long = 30_000) { attentive = SystemClock.elapsedRealtime() + ms }

    /** While someone is on the phone nothing is heard. */
    private val deaf get() = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
    /** Whether the room has been still lately, in steps of 20 milliseconds. A page can keep its sound channel open and play nothing at all. */
    private val stirred = BooleanArray(150); private var step = 0
    private fun still(): Boolean { var n = 0; for (i in 20 until stirred.size) if (stirred[Math.floorMod(step - i, stirred.size)]) n++; return n < 16 }

    // ---- What the phone itself is playing ----

    private val own = OwnSound()
    private val hush = Hush()
    private val film = Playing(audio)
    /** The video gets softer for as long as someone talks to her, the way it does when a message comes in. */
    private val softer = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANT).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()).build()
    private var softened = false
    private fun soften(on: Boolean) { if (on == softened) return; softened = on; runCatching { if (on) audio.requestAudioFocus(softer) else audio.abandonAudioFocusRequest(softer) } }
    /** Something is playing and can be told from a voice, so whatever becomes a sentence was said in the room. */
    private val clean get() = film.on && own.sure && !own.blind
    /** A video is on whose sound can't be told apart. Its words must not be taken for anyone's. */
    private val noisy get() = audio.isMusicActive

    // ---- The microphone ----

    @SuppressLint("MissingPermission")
    private fun listen() {
        val gate = SpeechGate(); val f = ShortArray(gate.frame)
        var rec: AudioRecord? = null; var fails = 0; var at = 0; var tick = 0; var off = 0
        val strips = Bands(RATE, 512); val last = DoubleArray(512)
        // A sentence that is cut off here has to be let go, or it would keep the recogniser busy and nothing after it would be heard.
        fun forget() { line?.let { it.drop(); line = null; mode.value = State.QUIET; scope.launch { said.value = ""; next() } }; gate.reset(); loud.value = 0f }
        try {
            while (open) {
                if (tape == null && ++tick % 12 == 0) {
                    if (film.aloud()) { off = 0; if (!film.on && film.open()) { own.again(); hush.reset(); forget(); Log.i("Tara", "Something is playing on the speaker") } } else if (film.on && ++off >= 6) { film.close(); forget(); soften(false); Log.i("Tara", "It is quiet again") }
                }
                val t = tape
                if (t != null) {
                    // Played back at the speed it was spoken, so timing is the same as with a voice.
                    if (at + f.size > t.size) { tape = null; at = 0; continue }
                    t.copyInto(f, 0, at, at + f.size); at += f.size; Thread.sleep(19)
                } else {
                    if (rec == null) {
                        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE)
                        rec = try { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size).also { it.startRecording() } } catch (e: Exception) { null }
                        if (rec == null || rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) { rec?.release(); rec = null; if (++fails > 5) wrong.value = "Another app is using the microphone."; Thread.sleep(minOf(4000L, 300L * fails)); continue }
                        fails = 0; wrong.value = null
                    }
                    if (rec.read(f, 0, f.size) < f.size) { rec.release(); rec = null; Thread.sleep(200); continue }
                    if (film.on) {
                        System.arraycopy(last, f.size, last, 0, last.size - f.size); for (i in f.indices) last[last.size - f.size + i] = f[i] / 32768.0
                        film.look(); own.hear(strips.measure(last.copyOf()), film.few)
                        // From here on there is no video any more, only the room.
                        val rest = hush.clean(f, film.many, own.lag, own.rise); if (clean) rest.copyInto(f)
                    }
                }
                if (deaf) { forget(); continue }
                // The first second of a video is needed to learn how it sounds from here.
                if (film.on && !own.sure && !own.blind) { forget(); continue }
                stirred[step++ % stirred.size] = own.rise > 5
                val h = gate.hear(f, if (clean) own.rise else null); loud.value = gate.level; if (!clean && line != null) peak = maxOf(peak, own.rise); if (clean && line != null) { peak = maxOf(peak, own.rise); if (peak > 5) soften(true) } else if (softened && line == null) soften(false)
                when (h) {
                    SpeechGate.Heard.STARTS -> { peak = 0.0; val l = Line(film.on && own.blind && still()); line = l; l.write(gate.before); mode.value = State.HEARING; scope.launch { said.value = ""; queue += l; next() } }
                    SpeechGate.Heard.GOES_ON -> line?.write(f)
                    SpeechGate.Heard.PAUSES -> line?.let { l -> l.write(f); scope.launch { l.pause() } }
                    SpeechGate.Heard.ENDS -> { val l = line; line = null; l?.write(f); l?.end(); mode.value = State.SETTLING; scope.launch { l?.over() } }
                    SpeechGate.Heard.QUIET -> Unit
                }
            }
        } catch (e: InterruptedException) { /* closing */ } finally { rec?.runCatching { stop(); release() }; film.close(); soften(false) }
    }

    // ---- From sound to words ----

    private fun recogniser(): SpeechRecognizer = mic ?: (if (near && !far && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)).also { mic = it }
    /** What can be read on the screen, short enough to be said. People mostly talk about what they are looking at. */
    private fun shown(): List<String> {
        val h = Hands.live ?: return emptyList(); val s = h.gaze.now.value?.takeIf { !h.home(it.app) && it.offLimits() == null } ?: return emptyList()
        return s.nodes.asSequence().filter { s.visible(it) && !it.password && !it.editable }.map { Names.short(s.name(it), 38) }.filter { n -> n.length in 3..38 && n.count(Char::isLetter) >= 2 }.distinct().take(90).toList()
    }
    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, store.prefs.value.language)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5).also { i ->
            // The names of her owner's apps and people are hard to guess from sound alone.
            if (Build.VERSION.SDK_INT >= 33) i.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList((listOf("Tara", "scroll down", "scroll up", "go back", "close the app") + shown().take(70) + Tara.apps.list.value.take(60).map { it.label } + Tara.people.list.value.sortedByDescending { it.starred }.take(50).map { it.name }).distinct()))
        }

    /** One sentence. Its sound waits in a pipe until the recogniser is free, so talking quickly loses nothing. */
    private inner class Line(/** The speaker was silent and so was the room, so this can only be someone who is there. */ private val alone: Boolean = false) {
        private val pipe = ParcelFileDescriptor.createPipe()
        private val sound = Channel<ByteArray>(Channel.UNLIMITED)
        private var heard = ""; private var since = 0L
        /** What has been acted on already, before the last word on it was in. */
        private var used: String? = null
        private var dead = false; private var final = false
        val began = SystemClock.elapsedRealtime(); private var stopped = 0L

        init {
            scope.launch(Dispatchers.IO) {
                val out = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
                try { for (b in sound) out.write(b) } catch (_: IOException) { } finally { runCatching { out.close() } }
            }
        }

        fun write(s: ShortArray) { val b = ByteArray(s.size * 2); for (i in s.indices) { b[i * 2] = s[i].toByte(); b[i * 2 + 1] = (s[i].toInt() shr 8).toByte() }; sound.trySend(b) }
        fun end() { stopped = SystemClock.elapsedRealtime(); sound.close() }
        fun drop() { dead = true; sound.close(); runCatching { pipe[0].close() } }
        val gone get() = dead || final

        fun start() {
            val r = recogniser()
            r.setRecognitionListener(object : RecognitionListener {
                private fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                override fun onPartialResults(b: Bundle?) { if (dead) return; best(b)?.let { if (it != heard) { heard = it; since = SystemClock.elapsedRealtime(); Tara.muse(it); if (clean || !noisy) { said.value = it; if (used == null && !store.prefs.value.byName) Tara.runner.eager(it) } } } }
                override fun onResults(b: Bundle?) { if (!final) finish(b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }?.let { l -> Overheard.best(l, Tara.mind.value.reader, Tara.runner.lastAct(), shown()).also { if (it != l[0]) Log.i("Tara", "Heard “${l[0]}”, but “$it” makes sense") } } ?: heard) }
                override fun onError(code: Int) {
                    if (final) return
                    Log.i("Tara", "The recogniser stopped with ${code}, had “$heard”")
                    if (!far && code in setOf(12, 13, 14)) { far = true; r.destroy(); mic = null; wrong.value = "Speech in this language isn't on the phone yet, so Android's own service is used."; finish(heard); return }
                    if (code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || code == SpeechRecognizer.ERROR_CLIENT || code == 11) { r.destroy(); mic = null }
                    finish(heard)
                }
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onRmsChanged(db: Float) {}
                override fun onBeginningOfSpeech() {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(t: Int, b: Bundle?) {}
            })
            val i = intent()
            if (Build.VERSION.SDK_INT >= 33) i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0]).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT).putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
            runCatching { r.startListening(i) }.onFailure { finish("") }
        }

        /** A breath. If what was said is already a complete, certain request, there is nothing to wait for. */
        fun pause() {
            if (gone || used != null || heard.isEmpty() || SystemClock.elapsedRealtime() - since <= 180) return
            early(false); if (used != null || mode.value == State.OFF) return
            val l = Tara.runner.live.value; if (l?.check != null || l?.pick != null || l?.asks != null || l?.gap != null && !l.busy) return
            when (val f = Overheard.judge(heard, Tara.mind.value.reader, Tara.runner.lastAct(), scene())) { is Overheard.For.Her -> if (f.text.isNotBlank()) Tara.runner.ahead(f.text, false); is Overheard.For.Perhaps -> Tara.runner.ahead(f.text, true); else -> {} }
        }
        /** The sentence is over, but the recogniser may still polish it. Whatever is clear starts now. */
        fun over() {
            if (gone) return
            if (used == null && heard.isNotEmpty()) early(true)
            scope.launch { delay(3200); if (!final && !dead) { Log.i("Tara", "The recogniser never finished, so “$heard” counts"); mic?.destroy(); mic = null; finish(heard) } }
        }

        private fun early(whole: Boolean) {
            val t = Tara.read(heard)
            // Numbers and messages change with every further word, so those wait for the end.
            // So does anything with words of its own: "can you search" is only the beginning of what is to be searched for.
            Hands.live?.rehearse = null
            if (t.local && t.gap == null && (whole || t.sure && heard.none(Char::isDigit)) && t.acts.none { it.dictated || it.freeText != null }) if (take(heard, clear = alone && peak > 9)) used = heard
        }

        private fun finish(text: String) {
            final = true; runCatching { pipe[0].close() }
            if (!dead) {
                val ms = if (stopped > 0) SystemClock.elapsedRealtime() - stopped else 0
                if (text.isNotBlank()) Log.i("Tara", "Heard “$text”, $ms ms after the last word" + (if (film.on) ", %.0f dB above what is playing".format(peak) else "") + if (used != null) ", already acted on" else "")
                if (text.isNotBlank() && (used == null || Names.plain(used!!) != Names.plain(text))) { Hands.live?.rehearse = null; take(text, clear = alone && peak > 9) }
            }
            queue.remove(this); if (mode.value == State.SETTLING) mode.value = State.QUIET
            scope.launch { delay(900); if (mode.value == State.QUIET) said.value = "" }
            next()
        }
        var started = false
    }

    /** Starts on the next sentence. One that has been open for longer than anyone talks is given up. */
    private fun next() {
        queue.firstOrNull()?.takeIf { it.started && !it.gone && SystemClock.elapsedRealtime() - it.began > 32_000 }?.let { Log.i("Tara", "A sentence got stuck and was let go"); it.drop(); mic?.destroy(); mic = null; queue.remove(it) }
        val l = queue.firstOrNull() ?: return; if (l.gone) { queue.removeFirst(); next(); return }; if (!l.started) { l.started = true; l.start() } }

    /** Older phones: the recogniser listens by itself, and starts again as soon as it stops. */
    private fun loop() {
        simple = scope.launch {
            while (open) {
                if (deaf) { delay(200); continue }
                val end = kotlinx.coroutines.CompletableDeferred<String>()
                var last = ""
                val r = recogniser()
                r.setRecognitionListener(object : RecognitionListener {
                    private fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                    override fun onBeginningOfSpeech() { mode.value = State.HEARING }
                    override fun onRmsChanged(db: Float) { loud.value = ((db + 2) / 12).coerceIn(0f, 1f) }
                    override fun onPartialResults(b: Bundle?) { best(b)?.let { last = it; said.value = it } }
                    override fun onResults(b: Bundle?) { end.complete(best(b) ?: last) }
                    override fun onError(code: Int) { if (code in setOf(12, 13, 14)) { far = true; r.destroy(); mic = null } else if (code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || code == 11) { r.destroy(); mic = null }; end.complete(last) }
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() { mode.value = State.SETTLING }
                    override fun onEvent(t: Int, b: Bundle?) {}
                })
                runCatching { r.startListening(intent()) }.onFailure { end.complete("") }
                val t = end.await(); mode.value = State.QUIET; loud.value = 0f; said.value = ""
                if (t.isNotBlank()) take(t) else delay(120)
            }
        }
    }

    // ---- What to do with it ----

    /** What is going on around the words. */
    private fun scene(text: String = "", clear: Boolean = false) = Overheard.Scene(about = text.isNotEmpty() && Hands.live?.gaze?.now?.value?.let { s -> Overheard.about(text, s.nodes.filter(s::visible).map { it.text.ifBlank { it.hint } }) } == true, talking = SystemClock.elapsedRealtime() < attentive, noisy = noisy, strict = store.prefs.value.byName, busy = Tara.runner.live.value?.busy == true, meant = text.isNotEmpty() && Tara.meant(text, noisy && !clear), numbers = Hands.live?.numbering == true, app = Tara.runner.front() != null, others = text.isNotEmpty() && Tara.elsewhere(text), clean = clean || clear)

    /** Decides who the words were for and passes them on. Returns whether they were used. */
    fun take(text: String, /** It is known that nothing but these words was heard. */ clear: Boolean = false): Boolean {
        // Paused means paused, also for words that were already on their way.
        if (mode.value == State.OFF) return false
        val run = Tara.runner; val l = run.live.value
        // An answer to something she asked comes before everything else.
        if (run.answered(text)) return true
        if (l?.asks != null) { if (Names.plain(text) in setOf("stop", "cancel", "never mind")) run.stop() else if (Overheard.instead(text, l.asks, Tara.mind.value.reader)) { run.stop(); run.run(Tara.read(text), By.VOICE) } else run.say(text); return true }
        val gap = l?.gap?.takeIf { !l.busy }
        // "The first one", or one of the answers that stand there.
        if (gap != null && gap.choices.isNotEmpty()) Overheard.choice(text, gap.choices.map { it.label })?.let { i -> run.run(Tara.read(gap.with(gap.choices[i].say)), By.VOICE); return true }
        if (gap != null && Tara.read(gap.with(text)).let { it.acts.isNotEmpty() && it.gap == null }) { run.run(Tara.read(gap.with(text)), By.VOICE); return true }

        val at = scene(text, clear)
        return when (val f = Overheard.judge(text, Tara.mind.value.reader, run.lastAct(), at)) {
            is Overheard.For.Her -> {
                // Only her name: she looks up and waits for the rest.
                if (f.text.isBlank()) { attend(); Tara.phone.buzz() } else run.run(Tara.read(f.text), By.VOICE)
                true
            }
            is Overheard.For.Perhaps -> { if (store.prefs.value.link == null) false else { run.run(Tara.read(f.text), By.VOICE, faint = true); true } }
            Overheard.For.Others -> { Log.i("Tara", "Not for her${if (at.noisy) ", something is playing" else ""}: “${text.take(40)}”"); false }
        }
    }

    private companion object { const val RATE = 16_000 }
}
