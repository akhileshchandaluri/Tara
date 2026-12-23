package dev.tara.engine

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Tries Tara's real prompts on the real service, through the relay on this computer, which adds the key.
 * Run by hand: gradle :engine:trial -Pin=requests.txt -Pout=answers.txt -Pmodels=a,b
 * Each line of the input is a request, optionally followed by " => " and words the understood commands should contain.
 */
object Trial {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).version(HttpClient.Version.HTTP_1_1).build()
    val brain = Brain(Phone.reader)

    class Got(val text: String, val first: Int, val ms: Int, val error: String? = null)

    /** Like Tara, it doesn't count what another model said in place of the one that was asked. */
    fun ask(model: String, lines: List<Line>, most: Int = 1200, think: Think = Think.NONE): Got { var g = once(model, lines, most, think); repeat(3) { if (g.error == "other") g = once(model, lines, most, think) }; return g }
    private fun once(model: String, lines: List<Line>, most: Int, think: Think): Got {
        val start = System.nanoTime(); fun at() = ((System.nanoTime() - start) / 1_000_000).toInt()
        val r = try {
            http.send(HttpRequest.newBuilder(URI("http://127.0.0.1:8788/api/v1/chat/completions")).timeout(Duration.ofSeconds(40)).header("Content-Type", "application/json").header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(Wire.body(model, lines, most, think = think))).build(), HttpResponse.BodyHandlers.ofLines())
        } catch (e: Exception) { return Got("", 0, at(), e.javaClass.simpleName) }
        val all = StringBuilder(); var first = 0
        if (r.statusCode() != 200) return Got("", 0, at(), "${r.statusCode()} " + r.body().toList().joinToString(" ").take(200))
        for (l in r.body()) if (Wire.other(l, model)) return Got("", 0, at(), "other") else when (val p = Wire.piece(l)) { is Piece.Text -> { if (first == 0) first = at(); all.append(p.text) }; is Piece.Broken -> return Got(all.toString(), first, at(), p.trouble.toString()); else -> Unit }
        return Got(all.toString(), first, at())
    }

    fun said(g: Got): String {
        if (g.error != null) return "ERROR ${g.error}"
        val (w, t) = brain.hear(g.text, false)
        return (w.map { x -> when (x) { is Wish.Do -> "DO " + x.acts.joinToString("; "); is Wish.Odd -> "ODD ${x.line}"; else -> x.toString() } } + listOfNotNull(t.takeIf { it.isNotBlank() }?.let { "SAYS " + it.replace("\n", " / ").take(220) })).joinToString(" | ")
    }

    @JvmStatic fun main(args: Array<String>) {
        val asks = File(args[0]).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split(" => ").let { p -> p[0].trim() to p.getOrNull(1)?.trim().orEmpty() } }
        val out = File(args[1]).printWriter()
        // FreeAI allows two requests at a time, whichever models they are for.
        val pool = Executors.newFixedThreadPool(2)
        val local = asks.filter { Phone.reader.read(it.first).local }
        if (local.isNotEmpty()) println("The phone does these by itself: " + local.joinToString("; ") { it.first })
        val runs = args[2].split(',').map { m -> m to (asks - local.toSet()).map { (q, want) -> pool.submit<Triple<String, String, Got>> { Triple(q, want, ask(m, brain.ask(q, now = Phone.now, place = "India", apps = Phone.apps.map { it.label }))) } } }
        for ((m, jobs) in runs) {
            val got = jobs.map { it.get() }
            var good = 0
            out.println("==== $m")
            for ((q, want, g) in got) {
                val s = said(g); val ok = want.isEmpty() || want.split('+').all { it.trim().split('/').any { w -> s.contains(w.trim(), true) } }
                if (ok) good++
                out.println("${if (ok) "ok  " else "MISS"} ${g.first}/${g.ms} ms | $q => $s")
            }
            val t = got.map { it.third.ms }.sorted(); val f = got.map { it.third.first }.sorted()
            val sum = "$m: $good of ${got.size} right, first words median ${f[f.size / 2]} ms, whole answer median ${t[t.size / 2]} ms, slowest ${t.last()} ms"
            out.println(sum); println(sum)
        }
        pool.shutdown(); pool.awaitTermination(5, TimeUnit.SECONDS)
        out.close()
    }
}
