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
import dev.tara.engine.Guess
import dev.tara.engine.Hush
import dev.tara.engine.Likely
import dev.tara.engine.Names
import dev.tara.engine.OwnSound
import dev.tara.engine.Overheard
import dev.tara.engine.Slip
import dev.tara.engine.Slips
import dev.tara.engine.SpeechGate
import dev.tara.engine.Turn
import dev.tara.engine.dictated
import dev.tara.engine.freeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Tara's ears while she is awake. The microphone stays open until someone pauses her, but sound only becomes words while
 * someone is talking, and only on the phone. She has an ear of her own, see [Inner], that works the same everywhere. Where
 * Android can understand speech on the phone as well, it listens along, and the two help each other out.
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
    @Volatile private var line: Line? = null
    /** How far the sentence rose above what is playing, for the log. */
    @Volatile private var peak = 0.0
    private val queue = ArrayDeque<Line>()
    private var simple: Job? = null
    /** Until when the next words are most likely a reply to her. */
    private var attentive = 0L

    val allowed get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private val near get() = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    private val able0 get() = near || SpeechRecognizer.isRecognitionAvailable(context)
    val able get() = inner != null || !tried && Inner.fits || near || SpeechRecognizer.isRecognitionAvailable(context)
    /** True when sound becomes words on this phone, without anyone's servers. */
    val local get() = inner != null || !tried && Inner.fits || near && !far
    /** Newer Androids understand a recording. On older ones the recogniser has to hold the microphone itself. */
    private val fed = Build.VERSION.SDK_INT >= 33
    /** Set once the language turned out to be missing on the phone. */
    private var far = false
    /** Whether Android's recogniser listens along. What is said never goes to a server when her own ear can hear it. */
    private val along get() = fed && (near && !far || inner == null)

    // ---- Her own ear ----

    @Volatile private var inner: Inner? = null
    private var tried = false
    /** The one thread the speech model works on. */
    private val crew = Executors.newSingleThreadExecutor { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY); r.run() }, "tara-inner") }.asCoroutineDispatcher()
    private suspend fun inward() {
        if (tried) return; tried = true
        // It takes some 200 MB while she is awake. A phone with little memory listens with Android's recogniser alone, if it has one.
        val m = android.app.ActivityManager.MemoryInfo().also { context.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it) }
        if (m.totalMem < 2_600_000_000 && able0) { Log.i("Tara", "Too little memory for her own ear"); return }
        val i = withContext(crew) { Inner.open(context) }
        // On a very slow phone she would answer long after the last word.
        if (i != null && i.cost > 1300 && near) { Log.i("Tara", "Her own ear is too slow here"); withContext(crew) { i.close() }; return }
        inner = i
    }

    private var known: Pair<Any, Likely>? = null
    /** What is likely to be said right now: first of all what stands on the screen, then her owner's apps and people. */
    private fun names(): Likely {
        val m = Tara.mind.value
        val base = known?.takeIf { it.first === m }?.second ?: Likely(dev.tara.engine.Places.known.associateWith { .35f } + Tara.apps.list.value.associate { it.label to .7f } + Tara.people.list.value.flatMap { p -> listOf(p.name to .7f, p.name.substringBefore(' ') to .65f) }.toMap() + store.heard.value.associate { it.meant to .9f }).also { known = m to it }
        return base + shown().associateWith { 1f }
    }

    // ---- Opening and closing ----

    fun open(): Boolean {
        if (open) return true
        wrong.value = null
        if (!allowed) { wrong.value = "Tara needs the microphone to hear you."; return false }
        if (!able) { wrong.value = "This phone has no speech recognition. Install Speech Services by Google."; return false }
        open = true; show(State.QUIET); resting?.cancel()
        if (fed) { pack(); begin() }
        scope.launch { inward(); if (open && thread == null && simple == null) { if (inner != null || fed) begin() else loop() } }
        return true
    }
    private fun begin() { thread = Thread(::listen, "tara-ears").also { it.priority = Thread.MAX_PRIORITY; it.start() } }

    private var resting: Job? = null
    fun close() {
        open = false; thread = null; simple?.cancel(); simple = null; guest = false; once = null; asking.value = false
        queue.toList().forEach { it.drop() }; queue.clear(); line?.drop(); line = null; stub = null; held?.let { o -> held = null; scope.launch(crew) { o.close() } }
        mic?.let { it.cancel(); it.destroy() }; mic = null
        mode.value = State.OFF; said.value = ""; loud.value = 0f
        // Paused for longer, she gives the memory back.
        resting?.cancel(); resting = scope.launch { delay(60_000); if (!open) { val i = inner; inner = null; tried = false; withContext(crew) { i?.close() } } }
    }
    private fun show(s: State) { if (!guest) mode.value = s; now = s }
    private var now = State.OFF

    /** She has just said or asked something. For a few seconds a reply needs no name. */
    fun attend(ms: Long = 30_000) { attentive = SystemClock.elapsedRealtime() + ms }

    // ---- One sentence for the page in front ----

    private class Once(val heard: (String, Boolean) -> Unit, val failed: (String) -> Unit)
    private var once: Once? = null
    /** She was asleep, and is only awake for this one sentence. */
    private var guest = false
    private val asking = MutableStateFlow(false)
    /** Somebody has pressed the microphone in the app and is expected to speak. */
    val asked: StateFlow<Boolean> get() = asking
    fun once(heard: (String, Boolean) -> Unit, failed: (String) -> Unit, /** Waits for as long as it takes. */ patient: Boolean = false) {
        guest = !open || guest; once = null; if (!open() ) { val w = wrong.value; guest = false; failed(w ?: "Tara can't hear on this phone."); return }
        val o = Once(heard, failed); once = o; asking.value = true
        if (!patient) scope.launch { delay(9000); if (once === o && line == null && queue.isEmpty()) { failed("Tara didn't hear anything."); forget() } }
    }
    /** The person says that this was all. */
    fun done() { if (once == null) return; val l = line; if (l == null) forget() else cut = true }
    @Volatile private var cut = false
    fun forget() { once = null; asking.value = false; if (guest) close() }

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

    @Volatile private var gated: SpeechGate? = null
    @SuppressLint("MissingPermission")
    private fun listen() {
        val gate = SpeechGate().also { gated = it }; val f = ShortArray(gate.frame); val mine = Thread.currentThread()
        var rec: AudioRecord? = null; var fails = 0; var at = 0; var tick = 0; var off = 0
        val strips = Bands(RATE, 512); val last = DoubleArray(512)
        // A sentence that is cut off here has to be let go, or it would keep the recogniser busy and nothing after it would be heard.
        fun forget() { line?.let { it.drop(); line = null; scope.launch { show(State.QUIET); said.value = ""; next() } }; gate.reset(); loud.value = 0f }
        try {
            while (open && (thread === mine || thread == null)) {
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
                    SpeechGate.Heard.STARTS -> { peak = 0.0; cut = false; val l = Line(film.on && own.blind && still()); line = l; l.write(gate.before, true); scope.launch { show(State.HEARING); if (!guest) said.value = ""; queue += l; next() } }
                    SpeechGate.Heard.GOES_ON -> line?.let { l -> l.write(f, gate.silence == 0); if (cut) { cut = false; line = null; gate.reset(); l.end(); scope.launch { l.over() } } else if (l.due() || l.stops(gate.silence)) scope.launch { l.look() } }
                    SpeechGate.Heard.PAUSES -> line?.let { l -> l.write(f, false); scope.launch { l.pause() } }
                    SpeechGate.Heard.ENDS -> { val l = line; line = null; l?.write(f, false); l?.end(); scope.launch { show(State.SETTLING); l?.over() } }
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
    /** The English that Android's recogniser has on this phone. Without the right one, another English still hears better than none. */
    @Volatile private var tongue: String? = null
    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, tongue ?: store.prefs.value.tongue)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5).also { i ->
            // The names of her owner's apps and people are hard to guess from sound alone.
            if (Build.VERSION.SDK_INT >= 33) i.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList((listOf("Tara", "scroll down", "scroll up", "go back", "close the app") + shown().take(70) + Tara.apps.list.value.take(60).map { it.label } + Tara.people.list.value.sortedByDescending { it.starred }.take(50).map { it.name }).distinct()))
        }

    private var packed = 0L
    private val offer = MutableStateFlow(false)
    /** Android could listen along on this phone, but its pack for the owner's English was never fetched. */
    val second: StateFlow<Boolean> get() = offer
    /**
     * Looks whether Android has the pack of her owner's English, and takes another English until it is there. With [get] it is
     * asked for. Android shows a window of its own for that, so it only happens when somebody has just tapped for it.
     */
    fun pack(get: Boolean = false) {
        if (Build.VERSION.SDK_INT < 33 || !near || !get && SystemClock.elapsedRealtime() - packed < 600_000 && packed > 0) return; packed = SystemClock.elapsedRealtime()
        val want = store.prefs.value.tongue; val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, want); val r = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull() ?: return
        runCatching {
            r.checkRecognitionSupport(i, context.mainExecutor, object : android.speech.RecognitionSupportCallback {
                override fun onSupportResult(s: android.speech.RecognitionSupport) {
                    val here = s.installedOnDeviceLanguages.map { it.replace('_', '-') }; tongue = if (here.any { it.equals(want, true) }) null else here.firstOrNull { it.startsWith("en", true) }
                    Log.i("Tara", "Android can hear $here on this phone, she would like $want")
                    offer.value = here.none { it.equals(want, true) } && s.supportedOnDeviceLanguages.any { it.replace('_', '-').equals(want, true) }
                    if (offer.value && get) { runCatching { r.triggerModelDownload(i) }; packed = 0 }
                    r.destroy()
                }
                override fun onError(e: Int) { r.destroy() }
            })
        }.onFailure { r.destroy() }
    }

    /**
     * One go of Android's recogniser, fed from her recording. It stops by itself after a longer breath, whoever may still be
     * talking, and then the next one takes over from there.
     */
    private inner class Go(before: List<ShortArray>, private val news: (List<String>, Boolean) -> Unit) {
        private val pipe = ParcelFileDescriptor.createPipe(); private val sound = Channel<ByteArray>(Channel.UNLIMITED); private var over = false; private var some = ""
        init {
            scope.launch(Dispatchers.IO) { val out = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]); try { for (b in sound) out.write(b) } catch (_: IOException) { } finally { runCatching { out.close() } } }
            before.forEach(::write)
        }
        fun write(s: ShortArray) { val b = ByteArray(s.size * 2); for (i in s.indices) { b[i * 2] = s[i].toByte(); b[i * 2 + 1] = (s[i].toInt() shr 8).toByte() }; sound.trySend(b) }
        fun end() { sound.close() }
        fun drop() { if (over) return; over = true; sound.close(); runCatching { pipe[0].close() }; runCatching { mic?.cancel() } }
        private fun done(l: List<String>) { if (over) return; over = true; sound.close(); runCatching { pipe[0].close() }; news(l, true) }

        fun start() {
            val r = recogniser()
            r.setRecognitionListener(object : RecognitionListener {
                private fun all(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                override fun onPartialResults(b: Bundle?) { if (over) return; all(b).firstOrNull()?.let { if (it != some) { some = it; news(listOf(it), false) } } }
                override fun onResults(b: Bundle?) { done(all(b).ifEmpty { listOf(some).filter { it.isNotEmpty() } }) }
                override fun onError(code: Int) {
                    if (over) return
                    if (code != SpeechRecognizer.ERROR_NO_MATCH && code != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) Log.i("Tara", "The recogniser stopped with $code, had “$some”")
                    if (!far && code in setOf(12, 13, 14)) { far = true; r.destroy(); mic = null; if (inner == null) wrong.value = "Speech in this language isn't on the phone yet, so Android's own service is used." }
                    else if (code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || code == SpeechRecognizer.ERROR_CLIENT || code == 11) { r.destroy(); mic = null }
                    done(listOf(some).filter { it.isNotEmpty() })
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
            runCatching { r.startListening(i) }.onFailure { done(emptyList()) }
        }
    }

    /** What each ear made of the last sentence, for the practice page: hers first, then Android's. Only kept until the next one. */
    @Volatile var made = ""; private set
    /** The beginning of a sentence that was cut off by a long breath, and when that was. */
    private var stub: Pair<String, Long>? = null

    /** One sentence, from the first sound to what becomes of it. */
    private inner class Line(/** The speaker was silent and so was the room, so this can only be someone who is there. */ private val alone: Boolean = false) {
        private val own: Inner.Line? = inner?.let { it.Line(::names) }
        private var heard = ""; private var since = 0L
        /** What has been acted on already, before the last word on it was in. */
        private var used: String? = null
        @Volatile private var dead = false; private var final = false
        val began = SystemClock.elapsedRealtime(); private var stopped = 0L
        val gone get() = dead || final

        // What the microphone has given so far, in samples, and up to where somebody was talking.
        @Volatile private var length = 0; @Volatile private var voice = 0; @Volatile private var asked = 0
        private val lately = ArrayDeque<ShortArray>()
        fun write(s: ShortArray, talking: Boolean) {
            length += s.size; if (talking) voice = length
            val c = s.copyOf(); own?.add(c)
            synchronized(lately) { go?.write(c); lately += c; while (lately.size > (if (go == null) 1600 else 22)) lately.removeFirst() }
        }
        /** While someone is talking she listens to it again and again, as often as the phone can without getting warm. */
        fun due(): Boolean { val i = inner ?: return false; if (own == null || i.cost > 340 || voice - asked < maxOf(5600, (i.cost * 48).toInt())) return false; asked = length; return true }
        private var rests = 0
        /** The voice has just stopped. Whether that was the last word shows in a moment, and until then she can work out what it was. */
        fun stops(silence: Int): Boolean { if (own == null || silence == 0) return false; if (rests == voice || length - voice < RATE / 18) return false; rests = voice; return true }
        fun end() { stopped = SystemClock.elapsedRealtime(); ended = true; synchronized(lately) { go?.end() } }
        fun drop() { dead = true; scope.launch { synchronized(lately) { go?.drop(); go = null }; queue.remove(this@Line) }; own?.let { o -> scope.launch(crew) { o.close() } } }
        @Volatile private var ended = false

        // ---- Android's recogniser ----

        @Volatile private var go: Go? = null; private var theirs = emptyList<String>(); private var before = ""; private var quiet = !along
        var started = false
        fun start() { started = true; if (along) again() }
        /** How often it was started for this sentence, and when. One that gives up at once isn't asked over and over. */
        private var goes = 0; private var went = 0L
        private fun again() { goes++; went = SystemClock.elapsedRealtime(); val g = synchronized(lately) { Go(lately.toList(), ::news).also { go = it; while (lately.size > 22) lately.removeFirst(); if (ended) it.end() } }; g.start() }
        private fun news(l: List<String>, last: Boolean) {
            if (gone) return
            theirs = if (before.isEmpty()) l else l.ifEmpty { listOf("") }.map { "$before $it".trim() }
            if (!last) { if (guesses.isEmpty()) theirs.firstOrNull()?.let(::part); return }
            synchronized(lately) { go = null }
            // It has stopped at a breath, but the sentence goes on.
            if (!ended && !quiet) { before = theirs.firstOrNull().orEmpty(); if (fed && !far && goes < 7 && SystemClock.elapsedRealtime() - went > 900) { again(); return } }
            quiet = true; if (ended) settle()
        }

        // ---- Her own ear ----

        private var guesses = emptyList<Guess>(); private var busy = false; private var more = false; private var seen = 0; private var paused = false; private var covers = 0
        /** What she is just working out has the last word in it already, so there is no need to listen to it once more. */
        private val soon: Boolean get() = busy && covers >= voice + RATE / 24
        fun look() {
            val o = own ?: return; if (gone) return; if (busy) { more = true; return }
            busy = true; val upto = length; covers = upto
            scope.launch {
                val last = Tara.runner.lastAct(); val at = SystemClock.elapsedRealtime()
                val (g, t) = withContext(crew) { if (dead) emptyList<Guess>() to "" else runCatching { o.look().let { g -> g to Overheard.best(g, Tara.mind.value.reader, last, shown()) } }.onFailure { Log.w("Tara", "Her own ear stumbled: $it") }.getOrDefault(emptyList<Guess>() to "") }
                busy = false; if (gone) return@launch
                seen = upto; guesses = g; took = SystemClock.elapsedRealtime() - at; if (t.isNotBlank()) part(t)
                if (more) { more = false; look() } else if (ended) settle() else if (paused) breath()
            }
        }
        private var took = 0L

        /** What is understood so far, from whichever ear. */
        private fun part(t: String) {
            if (t == heard) return; heard = t; since = SystemClock.elapsedRealtime(); Tara.muse(t)
            once?.let { it.heard(t, false) } ?: run { if (clean || !noisy) { said.value = t; if (used == null && !store.prefs.value.byName) Tara.runner.eager(t) } }
            // How long she waits after the last word depends on what was said.
            scope.launch { val e = withContext(Dispatchers.Default) { Turn.end(t, Tara.read(t, deep = false)) }; if (line === this@Line && heard == t) gated?.patience = e.wait }
        }

        /** A breath. If what was said is already a complete, certain request, there is nothing to wait for. */
        fun pause() { if (gone) return; paused = true; if (own != null) { if (!busy && seen >= voice + RATE / 24) breath() else if (!soon) look() } else if (SystemClock.elapsedRealtime() - since > 180) breath() }
        private fun breath() {
            paused = false; if (gone || used != null || heard.isEmpty() || once != null || length - voice < RATE / 7) return
            early(false); if (used != null || !open) return
            val l = Tara.runner.live.value; if (l?.check != null || l?.pick != null || l?.asks != null || l?.gap != null && !l.busy) return
            when (val f = Overheard.judge(heard, Tara.mind.value.reader, Tara.runner.lastAct(), scene())) { is Overheard.For.Her -> if (f.text.isNotBlank()) Tara.runner.ahead(f.text, false); is Overheard.For.Perhaps -> Tara.runner.ahead(f.text, true); else -> {} }
        }

        /** The sentence is over, and nothing more will come. */
        fun over() {
            if (gone) return
            // Nothing but silence came since she listened last, so she knows it already.
            if (own != null) { if (!busy && seen >= voice + RATE / 24) settle() else if (!soon) look() } else { if (used == null && heard.isNotEmpty() && once == null) early(true); if (quiet) settle() }
            scope.launch { delay(if (own != null) 6000 else 3200); if (!gone) { Log.i("Tara", "It never became words, so “$heard” counts"); mic?.destroy(); mic = null; finish(heard) } }
        }

        private var asking = false
        /** Decides what was said. Where her own ear isn't sure, Android's gets a moment to say what it heard. */
        private fun settle() {
            if (gone || asking || busy) return
            if (own == null) { finish(if (theirs.isEmpty()) heard else Overheard.best(theirs, Tara.mind.value.reader, Tara.runner.lastAct(), shown())); return }
            asking = true
            scope.launch {
                val last = Tara.runner.lastAct(); val r = Tara.mind.value.reader
                if (!quiet && !withContext(Dispatchers.Default) { plain(guesses) }) { val by = SystemClock.elapsedRealtime() + 700; while (!quiet && !gone && SystemClock.elapsedRealtime() < by) delay(20) }
                if (gone) return@launch
                val g = guesses; val x = theirs.filter { it.isNotBlank() }.take(3)
                made = g.take(3).joinToString(" / ") { it.text } + if (along) " | Android: " + x.joinToString(" / ").ifEmpty { "nothing" } else ""
                val t = withContext(crew) {
                    val new = x.filter { a -> g.none { Names.plain(it.text) == Names.plain(a) } }
                    val all = if (new.isEmpty() || dead) g else (g + runCatching { own.check(new) }.getOrDefault(emptyList())).sortedByDescending { it.score }
                    Overheard.best(all, r, last, shown(), x)
                }
                if (!gone) { if (x.isNotEmpty() && Names.plain(x[0]) != Names.plain(t)) Log.i("Tara", "Android heard “${x[0]}”, she heard “${g.firstOrNull()?.text}”, so it is “$t”"); finish(t) }
            }
        }
        /** One reading is clearly ahead, and it is something a phone can do. */
        private fun plain(g: List<Guess>): Boolean = g.isNotEmpty() && (g.size == 1 || g[0].score - g[1].score > 1.2f) && Tara.read(g[0].text, deep = false).let { it.known && it.sure && it.gap == null }

        private fun early(whole: Boolean) {
            val t = Tara.read(heard)
            // Numbers and messages change with every further word, so those wait for the end.
            // So does anything with words of its own: "can you search" is only the beginning of what is to be searched for.
            Hands.live?.rehearse = null
            if (t.local && t.gap == null && !Turn.open(heard) && (whole || t.sure && heard.none(Char::isDigit)) && t.acts.none { it.dictated || it.freeText != null } && (whole || Turn.closed(t.acts))) if (take(heard, clear = alone && peak > 9)) used = heard
        }

        private fun finish(text: String) {
            if (final) return
            final = true; synchronized(lately) { go?.drop(); go = null }; if (dead || used != null || text.isBlank() || once != null) own?.let { o -> scope.launch(crew) { o.close() } }
            if (!dead) {
                val ms = if (stopped > 0) SystemClock.elapsedRealtime() - stopped else 0
                if (text.isNotBlank()) Log.i("Tara", "Heard “$text”, $ms ms after the sentence" + (if (own != null) ", listening took $took ms" else "") + (if (film.on) ", %.0f dB above what is playing".format(peak) else "") + if (used != null) ", already acted on “$used”" else "")
                val o = once
                if (o != null) { once = null; asking_(); if (text.isNotBlank()) o.heard(text, true) else o.failed("Tara didn't catch that. Try again a little closer."); if (guest) close() }
                else if (text.isNotBlank()) act(text)
            }
            queue.remove(this); if (now == State.SETTLING) show(State.QUIET)
            scope.launch { delay(900); if (now == State.QUIET && stub == null) said.value = "" }
            next()
        }

        private fun act(text: String) {
            val done = used; Hands.live?.rehearse = null
            if (done != null) { Overheard.more(done, text, Tara.mind.value.reader)?.let { take(it, clear = alone && peak > 9) }; return }
            // The last wish once more, or a word of it: then she got it wrong. The sound of it is still there, and says where the word belongs.
            // While a film is talking, or when she only answers to her name, one word alone says nothing.
            val hers = stub == null && (!noisy || clean || alone && peak > 9) && (!store.prefs.value.byName || CALLED.containsMatchIn(text))
            scope.launch {
                val again = if (!hers) null else withContext(crew) { val h = held; val n = own; runCatching { Tara.runner.mended((listOf(text) + guesses.map { it.text }).distinctBy { Names.plain(it) }.take(4), if (h == null || n == null) null else dev.tara.engine.Mend.Sound({ fit(h, it) }, { fit(n, it) })) }.onFailure { Log.w("Tara", "Couldn’t hold it against the last sentence: $it") }.getOrNull() }
                if (again != null && open) { stub = null; prior = ((again as? dev.tara.engine.Mend.Said.Again)?.text ?: prior?.first ?: text) to SystemClock.elapsedRealtime(); attend(); own?.let { o -> withContext(crew) { o.close() } }; said.value = (again as? dev.tara.engine.Mend.Said.Again)?.text ?: text; Tara.runner.again(again, By.VOICE) }
                else { Tara.runner.others = (guesses.map { it.text } + theirs).filter { it.isNotBlank() && Names.plain(it) != Names.plain(text) }.distinctBy { Names.plain(it) }.take(8); val used = onward(text); keep(if (used) own else null); if (!used) own?.let { o -> withContext(crew) { o.close() } } }
            }
        }
        /** What is done with a sentence of its own. Returns whether it was for her. */
        private fun onward(text: String): Boolean {
            val s = stub; stub = null; val t = Slips.mend(s?.takeIf { SystemClock.elapsedRealtime() - it.second < 7000 }?.let { Turn.joined(it.first, text) }?.also { Log.i("Tara", "Together with what came before: “$it”") } ?: text, store.heard.value)
            // "Send a message to" and then nothing. She keeps it for a few seconds, because the rest is most likely on its way.
            val l = Tara.runner.live.value
            // "In Hyderabad", a moment after "what's the weather".
            prior?.takeIf { SystemClock.elapsedRealtime() - it.second < 6000 + stopped - began && l?.asks == null && l?.check == null && l?.pick == null }?.let { Turn.goesOn(it.first, t, Tara.mind.value.reader) }?.let { Log.i("Tara", "That goes on: “$it”"); return take(it, clear = alone && peak > 9) }
            if (Turn.open(t) && t.contains(' ') && l?.asks == null && l?.check == null && l?.pick == null) {
                val x = t to SystemClock.elapsedRealtime(); stub = x; said.value = "$t …"
                scope.launch { delay(4500); while (stub === x && line != null) delay(200); if (stub === x) { stub = null; said.value = ""; if (open) take(t, clear = alone && peak > 9) } }
                return true
            }
            return take(t, clear = alone && peak > 9)
        }
    }
    private fun asking_() { asking.value = false }

    /** How well each of these fits a sound that is still there. Null where it can't have been that. */
    private fun fit(o: Inner.Line, l: List<String>): List<Float?> { val g = o.check(l).associate { Names.plain(it.text) to it.score }; return l.map { g[Names.plain(it)] } }

    /** The sound of the last thing somebody wanted, for half a minute. It stays on the phone, in memory, and is never written down. */
    @Volatile private var held: Inner.Line? = null
    private fun keep(o: Inner.Line?) { if (o == null) return; val old = held; held = o; scope.launch(crew) { old?.close(); o.rest() }; scope.launch { delay(32_000); if (held === o) { held = null; withContext(crew) { o.close() } } } }

    /** Starts on the next sentence. One that has been open for longer than anyone talks is given up. */
    private fun next() {
        queue.firstOrNull()?.takeIf { it.started && !it.gone && SystemClock.elapsedRealtime() - it.began > 34_000 }?.let { Log.i("Tara", "A sentence got stuck and was let go"); it.drop(); mic?.destroy(); mic = null; queue.remove(it) }
        while (queue.firstOrNull()?.gone == true) queue.removeFirst()
        queue.firstOrNull()?.takeIf { !it.started }?.start()
    }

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
                    override fun onBeginningOfSpeech() { show(State.HEARING) }
                    override fun onRmsChanged(db: Float) { loud.value = ((db + 2) / 12).coerceIn(0f, 1f) }
                    override fun onPartialResults(b: Bundle?) { best(b)?.let { last = it; said.value = it } }
                    override fun onResults(b: Bundle?) { end.complete(best(b) ?: last) }
                    override fun onError(code: Int) { if (code in setOf(12, 13, 14)) { far = true; r.destroy(); mic = null } else if (code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || code == 11) { r.destroy(); mic = null }; end.complete(last) }
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() { show(State.SETTLING) }
                    override fun onEvent(t: Int, b: Bundle?) {}
                })
                runCatching { r.startListening(intent()) }.onFailure { end.complete("") }
                val t = end.await(); show(State.QUIET); loud.value = 0f; said.value = ""
                if (t.isNotBlank()) take(t) else delay(120)
            }
        }
    }

    // ---- What to do with it ----

    /** What was heard last and when, and whether nothing came of it. */
    private var prior: Pair<String, Long>? = null; private var missed = false
    fun learn(s: Slip?) {
        if (s == null || s.heard.isBlank() || s.meant.isBlank()) return
        store.heard.change { l -> val o = l.firstOrNull { Names.plain(it.heard) == Names.plain(s.heard) && Names.plain(it.meant) == Names.plain(s.meant) && it.after == s.after }; l.filter { it !== o && !(Names.plain(it.heard) == Names.plain(s.meant)) } + Slip(s.heard, s.meant, (o?.times ?: 0) + 1, System.currentTimeMillis(), s.after) }
        known = null; Log.i("Tara", "Learned that “${s.heard}” means “${s.meant}”")
    }

    /** Whether the words name something that lies on another page of the app in front. She has been there, so she knows. */
    private fun charted(text: String): Boolean { val f = Tara.runner.front()?.id ?: return false; val m = Tara.store.map(f).takeIf { it.rooms.size > 1 } ?: return false; return Overheard.about(text, m.rooms.flatMap { r -> r.doors.map { it.stem } }.distinct()) }

    /** What is going on around the words. */
    private fun scene(text: String = "", clear: Boolean = false) = Overheard.Scene(about = text.isNotEmpty() && (Hands.live?.gaze?.now?.value?.let { s -> Overheard.about(text, s.nodes.filter(s::visible).map { it.text.ifBlank { it.hint } }) } == true || charted(text)), talking = SystemClock.elapsedRealtime() < attentive, noisy = noisy, strict = store.prefs.value.byName, busy = Tara.runner.live.value?.busy == true, meant = text.isNotEmpty() && Tara.meant(text, noisy && !clear), numbers = Hands.live?.numbering == true, app = Tara.runner.front() != null, others = text.isNotEmpty() && Tara.elsewhere(text), clean = clean || clear)

    /** Decides who the words were for and passes them on. Returns whether they were used. */
    fun take(said: String, /** It is known that nothing but these words was heard. */ clear: Boolean = false): Boolean {
        val text = Turn.loose(said)
        // Paused means paused, also for words that were already on their way.
        if (!open) return false
        val run = Tara.runner; val l = run.live.value
        // "No, I said Bhavana." Then that is what she does, and next time she knows. It is more than a "no" to what she has just asked.
        val before = prior?.takeIf { SystemClock.elapsedRealtime() - it.second < 90_000 }?.first
        if (before != null && l?.asks == null) Slips.told(text, before, Tara.mind.value.weave.parts(before).flatMap { c -> c.slots.values })?.let { meant ->
            Log.i("Tara", "Heard “$before”, but “$meant” was meant"); learn(Slips.between(before, meant)); prior = meant to SystemClock.elapsedRealtime(); this.said.value = meant; attend()
            if (l?.check != null || l?.pick != null) run.stop(); run.run(Tara.read(meant), By.VOICE); return true
        }
        if (before != null && l?.asks == null && Regex("(?i)^(?:(?:no|nope|nah|wrong|sorry)[\\s,.]+)+(?:i|we) (?:meant?|was talking about) ").containsMatchIn(text)) { attend(); run.run(Tara.read(text), By.VOICE); return true }
        // An answer to something she asked comes before everything else.
        if (run.answered(text)) return true
        // The same thing said again, because the first time went wrong.
        if (before != null && l?.busy != true && (missed || l?.last?.status.let { it == dev.tara.app.data.Status.FAILED || it == dev.tara.app.data.Status.STOPPED || it == dev.tara.app.data.Status.UNDONE })) Slips.between(before, text)?.let { if (Tara.read(text, deep = false).let { r -> r.known && r.gap == null }) learn(it) }
        prior = text to SystemClock.elapsedRealtime(); missed = false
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
            Overheard.For.Others -> { missed = true; Log.i("Tara", "Not for her${if (at.noisy) ", something is playing" else ""}: “${text.take(40)}”"); false }
        }
    }

    private companion object { const val RATE = 16_000; val CALLED = Regex("(?i)\\b(?:tara|taara|thara|tarah|terra|tera|tala)\\b") }
}
