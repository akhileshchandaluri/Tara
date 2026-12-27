package dev.tara.app.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import dev.tara.engine.Act
import dev.tara.engine.Deed
import dev.tara.engine.Legacy
import dev.tara.engine.Names
import dev.tara.engine.Routine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import dev.tara.engine.play.PieceLook
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * One small file that lives in memory. Reading is free, changes show at once, and the newest value is written
 * to disk a moment later without holding anything up. A half-written file can never replace a good one.
 */
class Shelf<T>(file: File, private val codec: KSerializer<T>, empty: T, private val tidy: (T) -> T = { it }) {
    private val disk = AtomicFile(file)
    private val state = MutableStateFlow(load() ?: empty)
    private val turn = Mutex()
    @Volatile private var written: T? = state.value
    val flow: StateFlow<T> get() = state
    val value: T get() = state.value

    fun change(f: (T) -> T): T {
        state.update { tidy(f(it)) }
        io.launch { write() }
        return state.value
    }

    fun flush() = runBlocking { write() }

    private suspend fun write() = turn.withLock {
        val now = state.value
        if (now === written) return@withLock
        val bytes = json.encodeToString(codec, now).toByteArray()
        val out = disk.startWrite()
        try { out.write(bytes); disk.finishWrite(out); written = now } catch (e: Exception) { disk.failWrite(out); Log.w("Tara", "Could not save ${disk.baseFile.name}", e) }
    }

    private fun load(): T? = try {
        if (disk.baseFile.exists()) json.decodeFromString(codec, disk.readFully().decodeToString().replace(OLD, NEW)) else null
    } catch (e: Exception) {
        // Keep the unreadable file beside the new one, so nothing the person saved is thrown away.
        Log.w("Tara", "Could not read ${disk.baseFile.name}", e)
        disk.baseFile.copyTo(File(disk.baseFile.path + ".unreadable"), overwrite = true)
        null
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false; classDiscriminator = "is" }
        private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        /** Until 1.1 she could read a page aloud. Now she shows its words, also in what was saved back then. */
        private const val OLD = "{\"is\":\"aloud\"}"
        private const val NEW = "{\"is\":\"read\"}"
    }
}

/** Everything Tara remembers. All of it is on this phone, readable in Settings and erasable there. */
class Store(private val context: Context) {
    private val dir = File(context.filesDir, "tara").apply { mkdirs() }
    private val firstDay = !File(dir, "routines.json").exists()

    val prefs = Shelf(File(dir, "prefs.json"), Prefs.serializer(), Prefs())
    val routines = Shelf(File(dir, "routines.json"), Shelved.serializer(), Shelved())
    val memos = Shelf(File(dir, "memos.json"), ListSerializer(Memo.serializer()), emptyList())
    val clocks = Shelf(File(dir, "clocks.json"), Clocks.serializer(), Clocks())
    val diary = Shelf(File(dir, "diary.json"), ListSerializer(Entry.serializer()), emptyList()) { it.takeLast(800) }
    val ledger = Shelf(File(dir, "ledger.json"), ListSerializer(Trip.serializer()), emptyList()) { it.takeLast(400) }

    /** The last sixty conversations. */
    val chats = Shelf(File(dir, "chats.json"), ListSerializer(Chat.serializer()), emptyList()) { l -> l.sortedBy { it.at }.takeLast(60) }

    /** What FreeAI taught Tara. */
    val lessons = Shelf(File(dir, "lessons.json"), ListSerializer(Lesson.serializer()), emptyList()) { it.takeLast(120) }

    /** What she got wrong before she got used to her owner's voice, and what was meant. */
    val heard = Shelf(File(dir, "heard.json"), ListSerializer(dev.tara.engine.Slip.serializer()), emptyList()) { it.sortedBy { s -> s.at }.takeLast(200) }
    /** What words led to in which app, so the same words need no thinking the next time. Never leaves the phone. */
    val reflexes = Shelf(File(dir, "reflexes.json"), ListSerializer(dev.tara.engine.Reflex.serializer()), emptyList()) { it.takeLast(400) }
    /** How the models have been doing lately, by what they were asked for. */
    val forms = Shelf(File(dir, "forms.json"), kotlinx.serialization.builtins.MapSerializer(String.serializer(), dev.tara.engine.Form.serializer()), emptyMap())
    /** The words on somebody's screenshots, read on the phone. */
    val shots = Shelf(File(dir, "shots.json"), ListSerializer(dev.tara.engine.Snapped.serializer()), emptyList())
    /** The maps of the apps she has walked through: which button is on which page, and where it leads. Never what is written there. */
    val maps = Shelf(File(dir, "maps.json"), ListSerializer(dev.tara.engine.Atlas.serializer()), emptyList()) { l -> l.sortedBy { it.at }.takeLast(40) }
    fun map(app: String) = maps.value.firstOrNull { it.app == app } ?: dev.tara.engine.Atlas(app)
    fun draw(l: Collection<dev.tara.engine.Atlas>) { val new = l.filter { it.rooms.isNotEmpty() }; if (new.isNotEmpty()) maps.change { old -> old.filterNot { o -> new.any { it.app == o.app } } + new } }

    /** What her owner answered when she had to ask something in an app. */
    val answers = Shelf(File(dir, "answers.json"), ListSerializer(dev.tara.engine.Answer.serializer()), emptyList()) { it.takeLast(80) }

    /** What the pieces look like in each chess app Tara has played in. */
    val looks = Shelf(File(dir, "looks.json"), MapSerializer(String.serializer(), PieceLook.serializer()), emptyMap())

    /** Which version is the newest, and what became of the last update. */
    val fresh = Shelf(File(dir, "fresh.json"), Fresh.serializer(), Fresh())
    /** Feedback that was sent, and what still waits for the internet. */
    val letters = Shelf(File(dir, "letters.json"), ListSerializer(Letter.serializer()), emptyList()) { l -> l.filter { it.sent == 0L } + l.filter { it.sent > 0 }.takeLast(20) }

    // ---- Drawings ----

    private val easel = File(dir, "art")
    /** Keeps a drawing, and lets go of the oldest once there are many. */
    fun keep(svg: String, hidden: Boolean = false): String { val n = "a" + System.currentTimeMillis().toString(36) + ".svg"; if (hidden) { veiled[n] = svg; return n }; easel.mkdirs(); File(easel, n).writeText(svg); easel.listFiles().orEmpty().sortedBy { it.lastModified() }.dropLast(60).forEach { it.delete() }; return n }
    /** Drawings from a private conversation. They are never written to the phone. */
    private val veiled = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun dropArt(name: String) { veiled.remove(name) }
    fun art(name: String): String? = veiled[name] ?: File(easel, name).takeIf { it.isFile && it.parentFile == easel }?.runCatching { readText() }?.getOrNull()

    init { if (firstDay) settleIn() }

    /** First start. Brings over anything saved by Tara 0.4 and leaves its old file alone. */
    private fun settleIn() {
        val now = System.currentTimeMillis()
        val old = context.getSharedPreferences("shortcuts", Context.MODE_PRIVATE).all
        val mine = old.entries.mapIndexedNotNull { i, (name, spec) -> (spec as? String)?.let { runCatching { Legacy.routine(name, it, "old-$i", now) }.getOrNull() } }
        val names = mine.map { it.name.lowercase() }.toSet()
        routines.change { Shelved(mine + Routine.starters.filter { it.name.lowercase() !in names }.map { it.copy(made = now) }) }
        if (mine.isNotEmpty()) Log.i("Tara", "Brought over ${mine.size} saved shortcuts")
    }

    fun routine(id: String) = routines.value.routines.firstOrNull { it.id == id }
    fun put(r: Routine) = routines.change { s -> if (s.routines.any { it.id == r.id }) Shelved(s.routines.map { if (it.id == r.id) r else it }) else Shelved(listOf(r) + s.routines) }
    fun drop(id: String) = routines.change { s -> Shelved(s.routines.filter { it.id != id }) }

    fun reflex(app: String, text: String): dev.tara.engine.Reflex? = dev.tara.engine.Reflex.key(text)?.let { k -> reflexes.value.lastOrNull { it.words == k && it.seen > 1 && (it.app == app || it.app == dev.tara.engine.Reflex.ANYWHERE) } }
    fun reflect(r: dev.tara.engine.Reflex) = reflexes.change { l -> val old = l.firstOrNull { it.app == r.app && it.words == r.words }; l.filterNot { it.app == r.app && it.words == r.words } + if (old != null && old.same(r)) old.copy(seen = old.seen + 1, at = r.at) else r }
    fun unreflect(r: dev.tara.engine.Reflex) = reflexes.change { l -> l.filterNot { it.app == r.app && it.words == r.words } }
    fun answered(app: String, ask: String, said: String) = answers.change { l -> l.filterNot { it.app == app && Names.score(it.ask, ask) > .8 } + dev.tara.engine.Answer(app, ask.take(160), said.take(160), System.currentTimeMillis()) }

    /** The same request, with or without a "please" around it. */
    fun lesson(text: String): Lesson? = Names.plain(text).let { t -> lessons.value.firstOrNull { it.text == t } } ?: dev.tara.engine.Reflex.key(text)?.let { k -> lessons.value.lastOrNull { dev.tara.engine.Reflex.key(it.text) == k } }
    fun learn(text: String, acts: List<Act>, mine: Boolean = false) { val t = Names.plain(text); if (t.isNotEmpty() && acts.isNotEmpty()) lessons.change { l -> l.filter { it.text != t } + Lesson(t, acts, System.currentTimeMillis(), mine = mine) } }
    fun unlearn(text: String) { val t = Names.plain(text); if (lessons.value.any { it.text == t }) lessons.change { l -> l.filter { it.text != t } } }

    fun log(e: Entry) = diary.change { d -> if (d.any { it.id == e.id }) d.map { if (it.id == e.id) e else it } else d + e }

    /** Whether this is a moment to ask if they like her: ten things have worked, and the last one wasn't a disappointment. */
    fun fond(now: Long = System.currentTimeMillis()): Boolean {
        val p = prefs.value; if (p.fond != 0 || p.fondSince > 0 && now - p.fondSince > 7 * 86_400_000L) return false
        fun Entry.well() = by != By.TRIGGER && (status == Status.DONE || status == Status.SENT) && acts.none { it is dev.tara.engine.Act.Self }
        val d = diary.value.filter { it.by != By.TRIGGER }; return d.count { it.well() } >= 10 && d.last().well()
    }

    /** The diary in the shape the engine learns from. */
    fun deeds(): List<Deed> = diary.value.asSequence().filter { it.by == By.YOU || it.by == By.VOICE }.filter { it.status == Status.DONE || it.status == Status.SENT }
        .map { Deed(it.text, it.acts, LocalDateTime.ofInstant(Instant.ofEpochMilli(it.at), ZoneId.systemDefault())) }.toList()

    fun erase() {
        prefs.change { Prefs(look = it.look, calm = it.calm) }; routines.change { Shelved(Routine.starters) }
        letters.change { emptyList() }; memos.change { emptyList() }; clocks.change { Clocks() }; diary.change { emptyList() }; ledger.change { emptyList() }; lessons.change { emptyList() }; reflexes.change { emptyList() }; answers.change { emptyList() }; looks.change { emptyMap() }; chats.change { emptyList() }; shots.change { emptyList() }; maps.change { emptyList() }; heard.change { emptyList() }; forms.change { emptyMap() }; easel.deleteRecursively()
    }

    fun flush() { prefs.flush(); fresh.flush(); letters.flush(); routines.flush(); memos.flush(); clocks.flush(); diary.flush(); ledger.flush(); lessons.flush(); reflexes.flush(); answers.flush(); looks.flush(); chats.flush(); shots.flush(); maps.flush(); heard.flush(); forms.flush() }
}
