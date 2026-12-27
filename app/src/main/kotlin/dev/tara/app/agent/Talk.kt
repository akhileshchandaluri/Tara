package dev.tara.app.agent

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import dev.tara.app.data.Link
import dev.tara.app.data.Store
import dev.tara.app.data.Trip
import dev.tara.app.data.Vault
import dev.tara.app.Tara
import dev.tara.engine.Brain
import dev.tara.engine.Exam
import dev.tara.engine.Line
import dev.tara.engine.Offer
import dev.tara.engine.Piece
import dev.tara.engine.Snag
import dev.tara.engine.Trouble
import dev.tara.engine.Think
import dev.tara.engine.Wire
import dev.tara.engine.Wish
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** The test phone reaches FreeAI through this PC, so the key never has to be typed into it. */
val Link.free get() = url == Wire.FREEAI || dev.tara.app.BuildConfig.DEBUG && "//10.0.2.2:" in url

/** How an exchange with the model ended. */
sealed interface Said {
    data class Words(val text: String, val cut: Boolean, val first: Int, val ms: Int) : Said
    data class Failed(val trouble: Trouble) : Said
}

/**
 * The only place Tara talks to a model. Answers are shown as they arrive. When FreeAI is slow or busy the same
 * question goes to its next route, and stopping Tara cuts the line at once.
 */
class Talk(private val context: Context, private val store: Store, private val vault: Vault) {
    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(35, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    /** Settings a service turned down. Remembered until the app restarts, so the refusal costs time only once. */
    private val refused = HashSet<String>()
    private var warmed = 0L

    val link: Link? get() = store.prefs.value.link
    val name: String get() = link?.provider ?: "FreeAI"

    private fun form(model: String, work: Boolean) = store.forms.value[(if (work) "w " else "q ") + model]
    private fun felt(model: String, work: Boolean, ok: Boolean, ms: Int) = store.forms.change { m -> val k = (if (work) "w " else "q ") + model; (m + (k to (m[k] ?: dev.tara.engine.Form()).after(ok, ms, System.currentTimeMillis()))).let { if (it.size > 40) it.entries.sortedByDescending { e -> e.value.at }.take(30).associate { e -> e.key to e.value } else it } }
    /** Ordered by how they have been doing lately on this very phone. */
    private fun routes(l: Link) = dev.tara.engine.Form.order(named(l), named(l).mapNotNull { r -> form(r, false)?.let { r to it } }.toMap(), System.currentTimeMillis())
    private fun named(l: Link) = (listOf(l.model) + l.spare + if (l.url == Wire.FREEAI) listOf(Wire.QUICK, Wire.CLEVER, Wire.CAREFUL) else emptyList()).distinct().take(4).let { if (it.size == 1) it + it else it }

    /** Whether pictures can go to the service itself. */
    val sees get() = link?.let { it.eyes != null || it.sight } == true

    fun online(): Boolean = context.getSystemService(ConnectivityManager::class.java).let { m -> m.getNetworkCapabilities(m.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true }

    /** Whether the internet really answers. A phone can be connected and still get nothing. */
    fun reaches(): Boolean = context.getSystemService(ConnectivityManager::class.java).let { m -> m.getNetworkCapabilities(m.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true }

    /** Gets the connection ready while someone is still typing. Nothing they typed is in it, not even the key. */
    fun warm() {
        val l = link ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - warmed < 60_000 || !online()) return
        warmed = now
        runCatching { http.newCall(Request.Builder().url(l.url + "/models").head().build()).enqueue(object : okhttp3.Callback { override fun onFailure(call: Call, e: IOException) { warmed = 0 }; override fun onResponse(call: Call, response: okhttp3.Response) = response.close() }) }
    }

    /**
     * Asks the model and hands over the answer as it grows. [why] and [what] go into the list of what left the phone.
     * [work] is for finding the way inside an app, where the model that judges best counts more than the quickest one.
     */
    suspend fun ask(lines: List<Line>, most: Int, why: String, what: String, work: Boolean = false, heat: Double? = .2, grow: (String) -> Unit = {}): Said {
        val l = link ?: return Said.Failed(Trouble(Snag.KEY))
        if (!online()) return Said.Failed(Trouble(Snag.OFFLINE))
        // Only a model that sees may get a picture. Any other turns the whole question down.
        val look = lines.any { it.image != null }
        if (look && l.eyes == null && !l.sight) return Said.Failed(Trouble(Snag.BLIND))
        // With FreeAI it is known from long trials which model finds its way around apps. A short test on a bad connection once
        // put a much weaker one in its place, and then nothing worked. So that one always goes first.
        val routes = if (look) listOfNotNull(l.eyes, l.model.takeIf { l.sight }).distinct().let { if (it.size == 1) it + it else it } else routes(l).let { r -> if (work) (listOfNotNull(Wire.STEADY.takeIf { l.free }, l.work) + r).distinct().take(4) else r }
        var last = Trouble(Snag.DOWN); var others = 0
        var i = 0; var tries = 0; var stay = work
        while (tries < 4) {
            val route = routes[i.coerceAtMost(routes.size - 1)]
            val spare = routes.getOrNull(i + 1).takeIf { it != route }
            val said = race(l, route, spare, Errand(lines, most, heat, why, what, work), grow)
            when (said) {
                is Said.Words -> return said
                is Said.Failed -> {
                    last = said.trouble
                    if (last.snag == Snag.OTHER && others++ < 3) continue
                    if (last.snag == Snag.EXTRA) { if (refused.add("${l.url} reasoning_effort")) continue; if (refused.add("${l.url} temperature")) continue; return said }
                    if (last.snag == Snag.ODD && lines.any { it.role == "assistant" } && refused.add("${l.url} $route turns")) continue
                    if (last.snag == Snag.GONE && i + 1 < routes.size) { i++; continue }
                    if (!last.again || !online()) return if (!online()) Said.Failed(Trouble(Snag.OFFLINE)) else said
                    // The one that understands best gets a second chance after a hiccup. A weaker one would guess.
                    tries++; if (stay) stay = false else i++
                    if (tries < 4) delay(if (last.wait > 0) last.wait * 1000L else (500L shl (tries - 1)) + Random.nextLong(250))
                }
            }
        }
        return Said.Failed(last)
    }

    /** Sends to one route, and to a second as well if the first hasn't said a word in time. The first to speak wins. */
    private suspend fun race(l: Link, first: String, second: String?, e: Errand, grow: (String) -> Unit): Said = coroutineScope {
        val end = CompletableDeferred<Said>()
        val jobs = ArrayList<Job>()
        var winner = 0
        var failed = 0
        fun start(route: String) {
            val me = jobs.size + 1
            jobs += launch {
                val s = once(l, route, e) { text -> if (winner == 0) { winner = me; jobs.forEachIndexed { i, j -> if (i + 1 != me) j.cancel() } }; if (winner == me) grow(text) }
                if (s is Said.Words && (winner == 0 || winner == me)) end.complete(s)
                else if (s is Said.Failed) { failed++; if (winner == me || failed == jobs.size) end.complete(s) }
            }
        }
        start(first)
        val patience = if (e.lines.any { it.image != null }) PATIENCE * 2 else if (e.work) PATIENCE * 3 / 2 else dev.tara.engine.Form.patience(form(first, false), PATIENCE)
        val hedge = second?.let { launch {
            // Finding the way in an app takes judgement, so the good one is asked once more before a weaker one gets a turn.
            // It is never the other way round: a weaker one that presses the wrong things does more harm than a moment of waiting.
            if (e.work) { delay(dev.tara.engine.Form.patience(form(first, true), AGAIN, 1100)); if (winner == 0 && !e.begun && !end.isCompleted) { Log.i("Tara", "$first is quiet, asking it again"); start(first) }; return@launch }
            delay(patience)
            if (winner == 0 && !end.isCompleted) { Log.i("Tara", "$first is quiet, also asking $it"); start(it) }
        } }
        try { end.await() } finally { hedge?.cancel(); jobs.forEach { it.cancel() } }
    }

    private class Errand(val lines: List<Line>, val most: Int, val heat: Double?, val why: String, val what: String, val work: Boolean = false) {
        /** One of the requests has a place at the service and is being thought about. */
        @Volatile var begun = false
    }

    private suspend fun once(l: Link, model: String, e: Errand, grow: (String) -> Unit): Said {
        var said: Said? = null; val at = SystemClock.elapsedRealtime()
        try { return send(l, model, e, grow).also { said = it } } finally {
            note(l, e, said is Said.Words); val s = said; val ms = (SystemClock.elapsedRealtime() - at).toInt()
            if (e.lines.none { it.image != null }) when {
                s is Said.Words -> felt(model, e.work, true, s.first)
                // Another one was quicker, or somebody pressed stop. All that is known is how long it had been silent by then.
                s == null -> if (!e.begun && ms > 1200 && ms > (form(model, e.work)?.first ?: 0f)) felt(model, e.work, true, ms)
                s is Said.Failed && s.trouble.snag in setOf(Snag.BUSY, Snag.DOWN, Snag.SLOW, Snag.EMPTY, Snag.OTHER) && online() -> felt(model, e.work, false, 0)
            }
        }
    }

    private suspend fun send(l: Link, model: String, e: Errand, grow: (String) -> Unit, key: String? = vault.get()): Said = coroutineScope {
        val body = Wire.body(model, if (model == Wire.STEADY || "${l.url} $model turns" in refused) Wire.flat(e.lines) else e.lines, /* This one thinks before it says anything, and a long screen gives it more to think about. */ if (model == Wire.STEADY) maxOf(e.most, 2400) else e.most, true, e.heat.takeIf { "${l.url} temperature" !in refused }, Think.NONE.takeIf { "${l.url} reasoning_effort" !in refused })
        if (dev.tara.app.BuildConfig.DEBUG && e.work) runCatching { java.io.File(context.filesDir, "tara/asked").apply { mkdirs(); listFiles()?.sorted()?.dropLast(60)?.forEach { it.delete() } }.resolve("${System.currentTimeMillis()}.txt").writeText(e.lines.joinToString("\n-----\n") { it.text }) }
        val b = Request.Builder().url(l.url + "/chat/completions").header("Accept", "text/event-stream").post(body.toByteArray().toRequestBody("application/json".toMediaType()))
        if (!key.isNullOrBlank()) b.header("Authorization", "Bearer ${key.trim()}")
        val call = http.newCall(b.build())
        val start = SystemClock.elapsedRealtime()
        // Pressing stop cancels this, which hangs up at once instead of waiting for the next word.
        val watch = launch(Dispatchers.Unconfined) { try { awaitCancellation() } finally { call.cancel() } }
        try {
            withContext(Dispatchers.IO) {
                call.execute().use { r ->
                    val type = r.header("Content-Type").orEmpty()
                    if (r.code != 200) return@use Said.Failed(Wire.trouble(r.code, r.peekBody(16_384).string(), r.header("Retry-After")))
                    val source = r.body!!.source()
                    val all = StringBuilder(); var firstAt = 0; var cut = false; var ended = false
                    if ("event-stream" !in type) {
                        val whole = r.peekBody(600_000).string()
                        Wire.whole(whole)?.let { all.append(it) } ?: return@use Said.Failed(Wire.trouble(200, whole))
                        firstAt = (SystemClock.elapsedRealtime() - start).toInt()
                        withContext(Dispatchers.Main.immediate) { grow(all.toString()) }
                    } else while (!ended) {
                        val line = source.readUtf8Line() ?: break
                        ensureActive()
                        if (all.isEmpty() && line.startsWith("data:")) {
                            // Nobody was free, and a weaker one took over. What it says about a screen is wrong more often than right.
                            if (e.work && Wire.other(line, model)) { Log.i("Tara", "Another model answered after ${SystemClock.elapsedRealtime() - start} ms, so she asks again"); return@use Said.Failed(Trouble(Snag.OTHER)) }
                            e.begun = true
                        }
                        when (val p = Wire.piece(line)) {
                            is Piece.Text -> {
                                if (all.isEmpty()) firstAt = (SystemClock.elapsedRealtime() - start).toInt()
                                all.append(p.text)
                                // Take everything that has already arrived before drawing, so a fast model isn't slowed by the screen.
                                if (source.buffer.size < 32) { val now = all.toString(); withContext(Dispatchers.Main.immediate) { grow(now) } }
                                if (all.length > 60_000) { cut = true; ended = true }
                            }
                            is Piece.Broken -> if (all.isEmpty()) return@use Said.Failed(p.trouble) else { cut = true; ended = true }
                            is Piece.End -> { cut = cut || p.cut; ended = !p.cut }
                            Piece.Thinking, Piece.Nothing -> Unit
                        }
                    }
                    if (all.isBlank()) Said.Failed(Trouble(Snag.EMPTY)) else Said.Words(all.toString(), cut, firstAt, (SystemClock.elapsedRealtime() - start).toInt()).also { Log.i("Tara", "$model answered: first words ${it.first} ms, all of it ${it.ms} ms") }
                }
            }
        } catch (x: IOException) {
            ensureActive()
            Said.Failed(Trouble(when (x) { is UnknownHostException -> if (online()) Snag.DOWN else Snag.OFFLINE; is InterruptedIOException -> Snag.SLOW; else -> Snag.DOWN }))
        } finally { watch.cancel() }
    }

    private fun provider(url: String) = if (Link("", url, "").free) "FreeAI" else if (url.startsWith("http://")) "Your own model" else url.substringAfter("://").substringBefore('/').substringBefore(':').removePrefix("api.").removePrefix("www.")

    /** The routes worth a try, the likeliest first. */
    private fun routes(url: String, offers: List<Offer>): Pair<List<String>, List<String>> {
        val free = Link("", url, "").free; val small = Regex("flash|mini|lite|instant|small|nano|turbo|fast|haiku|8b|7b|4b|3b", RegexOption.IGNORE_CASE)
        val talks = offers.filterNot { Regex("embed|whisper|tts|image|audio|rerank|moderation|guard|vision-only|toolcall", RegexOption.IGNORE_CASE).containsMatchIn(it.id) }
        val quick = (if (free) listOf(Wire.QUICK, Wire.CLEVER, Wire.CAREFUL) + talks.filter { (it.free == true || it.id.endsWith(":free")) && !it.id.startsWith("auto/") && small.containsMatchIn(it.id) }.map { it.id }.take(3) else talks.sortedByDescending { small.containsMatchIn(it.id) }.map { it.id }.take(5)).distinct()
        return quick to talks.filter { !free || it.free == true || it.id.endsWith(":free") }.map { it.id }.filter { !it.startsWith("auto/") && it !in quick }
    }

    /** Gives one route a made-up request. It passes when it answers in commands Tara can read. */
    private suspend fun trial(l: Link, m: String, key: String?, most: Long, any: Boolean): Said? {
        val brain = Brain(Tara.mind.value.reader); val e = Errand(brain.ask("it's too bright in here"), 1200, .2, "Finding the quickest route", "A made-up sentence")
        var said = withTimeoutOrNull(most) { send(l, m, e, {}, key) }
        // A service that rejects an optional setting gets one more try without it.
        if (said is Said.Failed && said.trouble.snag == Snag.EXTRA) { refused.add("${l.url} reasoning_effort"); said = withTimeoutOrNull(most) { send(l, m, e, {}, key) } }
        note(l, e, said is Said.Words)
        return if (said is Said.Words && !any && brain.hear(said.text, false).first.none { it is Wish.Do }) Said.Failed(Trouble(Snag.EMPTY)) else said
    }

    /** Connects with the first route that understands her, so nobody waits for the others. [settle] compares those afterwards. */
    suspend fun tune(url: String, key: String?, offers: List<Offer>, chosen: String?, tell: (Int, Int) -> Unit): Pair<Link?, Trouble?> {
        val names = if (!chosen.isNullOrBlank()) listOf(chosen.trim()) else routes(url, offers).first
        if (names.isEmpty()) return null to Trouble(Snag.GONE)
        val l = Link(provider(url), url, ""); var last: Trouble? = null
        for ((i, m) in names.withIndex()) {
            tell(i + 1, names.size)
            when (val said = trial(l, m, key, 20_000, !chosen.isNullOrBlank())) {
                is Said.Words -> return Link(l.provider, url, m, offers.firstOrNull { it.id == m }?.sight == true, names.drop(i + 1).take(2), said.first, if (l.free) Wire.STEADY.takeIf { w -> offers.any { it.id == w } } else m) to null
                is Said.Failed -> { last = said.trouble; if (said.trouble.snag == Snag.KEY || said.trouble.snag == Snag.OFFLINE) return null to last }
                null -> Unit
            }
        }
        return null to (last ?: Trouble(Snag.SLOW))
    }

    /**
     * Finds out, while the person already gets going, which route is quickest and which one knows its way around apps.
     * Each only gets as long as the best so far needed.
     */
    suspend fun settle(link: Link, key: String?, offers: List<Offer>, tell: (Int, Int) -> Unit = { _, _ -> }): Link {
        val (names, others) = routes(link.url, offers); val good = ArrayList<Pair<String, Said.Words>>()
        for ((i, m) in names.withIndex()) {
            tell(i + 1, names.size)
            val most = good.minOfOrNull { it.second.ms }?.let { it * 13L / 10 + 250 } ?: 20_000L
            (trial(link, m, key, most, false) as? Said.Words)?.let { good += m to it }
        }
        if (good.isEmpty()) return link
        good.sortBy { it.second.ms }; val best = good[0].first
        val worker = if (link.free && offers.any { it.id == Wire.STEADY }) Wire.STEADY else examine(link, (listOfNotNull(Wire.STEADY.takeIf { link.free }, best) + others + good.map { it.first }).distinct().take(6), key, tell) ?: link.work ?: best
        return link.copy(model = best, sight = offers.firstOrNull { it.id == best }?.sight == true, spare = good.drop(1).map { it.first }.take(2), first = good[0].second.first, work = worker, eyes = offers.firstOrNull { it.sight == true && (!link.free || it.free != false) }?.id)
    }

    /**
     * Finds the model that knows its way around apps, by giving each the same few made-up moments. What counts is the
     * time to the end of a job: a slow answer costs seconds, but a wrong step costs the step and the way back.
     */
    private suspend fun examine(l: Link, names: List<String>, key: String?, tell: (Int, Int) -> Unit): String? {
        val brain = Brain(Tara.mind.value.reader); var best: Pair<String, Double>? = null
        for ((i, m) in names.withIndex()) {
            tell(i + 1, names.size)
            val got = coroutineScope {
                val turn = kotlinx.coroutines.sync.Semaphore(2)
                Exam.papers.map { p -> async {
                    turn.acquire()
                    try { val e = Errand(brain.work(p.turn), 300, .1, "Finding a route for work in apps", "A made-up screen"); val s = withTimeoutOrNull(7000) { send(l, m, e, {}, key) }; note(l, e, s is Said.Words); (s as? Said.Words)?.let { p.right(brain.hear(it.text, true).first.filter { w -> w !is Wish.Plan }) to it.ms } } finally { turn.release() }
                } }.map { it.await() }
            }
            val right = got.count { it?.first == true }; val ms = got.mapNotNull { it?.second }.sorted().let { if (it.isEmpty()) 99_999 else it[it.size / 2] }
            val cost = Exam.cost(right, ms.toInt(), l.free && m == Wire.STEADY)
            Log.i("Tara", "$m got $right of ${Exam.papers.size} right, usually in $ms ms, which makes ${cost.toInt()}")
            if (right * 2 >= Exam.papers.size && (best == null || cost < best.second)) best = m to cost
            // All of them right at a good speed is as good as it gets.
            if (right == Exam.papers.size && ms < 3000) break
        }
        return best?.first
    }

    /** Checks a key by asking for the list of models, which costs nothing and sends nothing else. */
    suspend fun check(url: String, key: String?): Pair<List<Offer>, Trouble?> = withContext(Dispatchers.IO) {
        try {
            val b = Request.Builder().url("$url/models"); key?.takeIf { it.isNotBlank() }?.let { b.header("Authorization", "Bearer ${it.trim()}") }
            http.newCall(b.build()).execute().use { r -> val body = r.peekBody(3_000_000).string(); if (r.code == 200) Wire.offers(body) to null else emptyList<Offer>() to Wire.trouble(r.code, body, r.header("Retry-After")) }
        } catch (e: IOException) { emptyList<Offer>() to Trouble(if (!online()) Snag.OFFLINE else if (e is InterruptedIOException) Snag.SLOW else Snag.DOWN) }
        catch (e: IllegalArgumentException) { emptyList<Offer>() to Trouble(Snag.KEY) }
    }

    /** Every single request is written down, repeats and second tries included. */
    private fun note(l: Link, e: Errand, ok: Boolean) { dev.tara.app.Tara.runner.went(); store.ledger.change { it + Trip(System.currentTimeMillis(), l.provider, if (dev.tara.app.Tara.runner.agent.secret.value) "Something private" else e.why.take(80), e.lines.sumOf { x -> x.text.toByteArray().size + (x.image?.length ?: 0) }, e.what, ok) } }

    fun explain(t: Trouble): String = when (t.snag) {
        Snag.KEY -> "$name didn't accept the key. Paste a new one in Settings."
        Snag.BLOCKED, Snag.ODD -> "$name turned this request down."
        Snag.BUSY, Snag.OTHER -> "$name is busy right now. Try again in a moment."
        Snag.LONG -> "That's too much text to send at once."
        Snag.BLIND -> "This model can't look at pictures."
        Snag.EXTRA, Snag.GONE -> "$name doesn't offer that model any more. Pick another in Settings."
        Snag.DOWN -> "$name can't be reached right now. Everything on the phone still works."
        Snag.SLOW -> "$name took too long. Try again, or ask for less at once."
        Snag.OFFLINE -> "You're offline. Everything on the phone still works."
        Snag.EMPTY -> "$name sent back an empty answer. Try again."
    }

    private companion object { /** How long the first route may stay silent before a second one is asked as well. */ const val PATIENCE = 4500L; const val AGAIN = 1800L }
}
