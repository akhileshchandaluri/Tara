package dev.tara.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.tara.app.data.By
import dev.tara.app.phone.Hands
import dev.tara.app.run.Live
import dev.tara.engine.Say
import kotlinx.coroutines.launch

/** Writes down what becomes of each request, so a test can wait for the end of it. */
private object Watch {
    private var on = false
    fun start() {
        if (on) return; on = true
        Tara.scope.launch {
            var was: Live? = null
            Tara.runner.live.collect { l ->
                fun new(f: (Live) -> Any?) = l != null && f(l) != null && (was?.id != l.id || was?.let(f) == null)
                if (new { it.check }) Log.i("Remote", "CHECK ${l!!.check!!.big} / ${l.check.small?.replace("\n", " / ")}")
                if (new { it.pick }) Log.i("Remote", "PICK ${l!!.pick!!.ask} ${l.pick.options.map { it.title }}")
                if (new { it.asks }) Log.i("Remote", "ASKS ${l!!.asks}")
                if (new { it.held }) Log.i("Remote", "HELD ${l!!.held}")
                if (new { it.gap }) Log.i("Remote", "GAP ${l!!.gap!!.ask}")
                if (l != null && !l.busy && (was?.id != l.id || was?.busy == true)) Log.i("Remote", "END ${l.ms} ms, ${l.steps.size} steps, ${l.outcomes.joinToString(" | ") { "${it.status} ${it.big.replace("\n", " / ").take(600)} // ${it.small.orEmpty().take(200)}" }}")
                was = l
            }
        }
    }
}

/** For testing from a computer. This file is only part of the debug build. */
class Remote : BroadcastReceiver() {
    /** Only for sentences that come from the PC. Whoever speaks to her means it. */
    private companion object { var names: Regex? = null }

    override fun onReceive(c: Context, i: Intent) {
        val r = Tara.runner; Watch.start()
        fun out(s: String) = s.chunked(3500).forEach { Log.i("Remote", it) }
        i.getStringExtra("say")?.let { s -> val x = Tara.read(s); out("say: $s -> ${x.acts.joinToString("; ")} ${x.gap?.ask.orEmpty()}"); r.run(x, if (i.getBooleanExtra("voice", false)) By.VOICE else By.YOU) }
        // What the model on the phone would press for these words, without pressing it.
        i.getStringExtra("finger")?.let { w -> Hands.live?.let { h -> h.fresh(); h.see0() }?.let { s -> val t = System.nanoTime(); val p = dev.tara.engine.Finger.own?.pick(w, s); out("finger: $w -> ${p?.let { "${if (it.there) "" else "via "}“${it.label.take(60)}” ${(it.sure * 100).toInt()}%" } ?: "nothing"} in ${(System.nanoTime() - t) / 1_000_000} ms") } }
        i.getStringExtra("sense")?.let { w -> val m = Tara.mind.value; val t = System.nanoTime(); val p = m.weave.parts(w); val ms = (System.nanoTime() - t) / 100_000 / 10.0; out("sense: $w -> ${p.joinToString(" | ")} in $ms ms; does ${Tara.read(w).let { "${it.acts} ${it.gap?.ask.orEmpty()}" }}") }
        i.getStringExtra("tell")?.let { r.say(it) }
        i.getStringExtra("yes")?.let { r.say(it == "true") }
        i.getStringExtra("pick")?.let { r.say(it.toInt()) }
        // Plays a recording into her ears instead of the microphone: 16 kHz, mono, 16 bits, as a wav file in her own folder.
        i.getStringExtra("hear")?.let { f -> val b = java.io.File(c.filesDir, f).readBytes().drop(44).toByteArray(); Tara.ears.tape = ShortArray(b.size / 2) { n -> ((b[n * 2].toInt() and 255) or (b[n * 2 + 1].toInt() shl 8)).toShort() }; out("hear $f, ${b.size / 32} ms, ears ${Tara.ears.state.value} ${Tara.ears.trouble.value.orEmpty()}") }
        i.getStringExtra("hear64")?.let { f -> val b = android.util.Base64.decode(f, 0); Tara.ears.tape = ShortArray(b.size / 2) { n -> ((b[n * 2].toInt() and 255) or (b[n * 2 + 1].toInt() shl 8)).toShort() }; out("hear, ${b.size / 32} ms, ears ${Tara.ears.state.value}") }
        // The same words without any sound, as if the recogniser had just finished.
        i.getStringExtra("heard")?.let { Hands.live?.rehearse = names; val m = r.mended(listOf(it)); if (m != null) { out("heard: $it -> $m"); r.again(m, By.VOICE) } else out("heard: $it -> ${Tara.ears.take(it, clear = true)}") }
        // A sentence as it grows, word by word, the way the recogniser hands it over while someone speaks.
        i.getStringExtra("grows")?.let { s -> Hands.live?.rehearse = names; val w = s.split(' '); Thread { for (n in 2..w.size) { val part = w.take(n).joinToString(" "); android.os.Handler(android.os.Looper.getMainLooper()).post { r.eager(part) }; Thread.sleep(330) }; Thread.sleep(300); android.os.Handler(android.os.Looper.getMainLooper()).post { if (Tara.ears.state.value == dev.tara.app.phone.Ears.State.OFF) { out("heard: $s"); if (!r.answered(s)) r.run(Tara.read(s), By.VOICE) } else out("heard: $s -> ${Tara.ears.take(s, clear = true)}") } }.start() }
        // Takes the news about new versions from another address, such as this computer.
        i.getStringExtra("news")?.let { Tara.updater.test = it; Tara.scope.launch { out("news: answered ${Tara.updater.look()}, newer ${Tara.updater.newer()?.name}") } }
        i.getStringExtra("sky")?.let { dev.tara.app.ui.skyHour = it.toFloatOrNull() }
        i.getStringExtra("look")?.let { x -> Tara.store.prefs.change { it.copy(look = dev.tara.app.data.Look.valueOf(x)) } }
        i.getStringExtra("speech")?.let { lang ->
            if (android.os.Build.VERSION.SDK_INT >= 33) for (near in listOf(true, false)) {
                val r = if (near) android.speech.SpeechRecognizer.createOnDeviceSpeechRecognizer(c.applicationContext) else android.speech.SpeechRecognizer.createSpeechRecognizer(c.applicationContext)
                r.checkRecognitionSupport(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, lang), c.mainExecutor, object : android.speech.RecognitionSupportCallback {
                    override fun onSupportResult(s: android.speech.RecognitionSupport) = out("speech near=$near installed ${s.installedOnDeviceLanguages} pending ${s.pendingOnDeviceLanguages} can ${s.supportedOnDeviceLanguages.take(40)} online ${s.onlineLanguages.size}")
                    override fun onError(e: Int) = out("speech near=$near error $e")
                })
            }
        }
        when (i.getStringExtra("do")) {
            "ears" -> out("ears ${Tara.ears.state.value} words “${Tara.ears.words.value}” level ${Tara.ears.level.value} trouble ${Tara.ears.trouble.value}")
            "rehearse" -> { names = Regex("(?i)^(like|love|follow|subscribe|connect|repost|retweet|post|send|request|confirm|book (now|uber|ride|auto|cab)|place|add to (cart|bag|basket)|^add$|add item|save|install|join|accept|call)\\b|^like this|^double tap to like"); out("rehearsing") }
            "real" -> { names = null; out("for real") }
            "clear" -> r.dismiss()
            "bare" -> { r.bare = true; out("no quick rules") }
            "full" -> { r.bare = false; out("with quick rules") }
            // Everything Android tells about the page, unfiltered.
            "tree" -> { var n = 0; val b = StringBuilder(); fun go(x: android.view.accessibility.AccessibilityNodeInfo?, d: Int) { if (x == null || n > 900) return; n++; val r = android.graphics.Rect().also(x::getBoundsInScreen)
                    b.append(" ".repeat(d.coerceAtMost(14))).append(x.className?.toString()?.substringAfterLast('.')).append(" t=").append(x.text?.take(50)).append(" d=").append(x.contentDescription?.take(50)).append(" h=").append(x.hintText?.take(30)).append(" id=").append(x.viewIdResourceName?.substringAfter('/')).append(" ").append(r.toShortString()).append(if (x.isVisibleToUser) "" else " hidden").append(if (x.isClickable) " click" else "").append(if (x.isImportantForAccessibility) "" else " unimportant").append(" kids=").append(x.childCount).append('\n')
                    for (i in 0 until x.childCount) go(x.getChild(i), d + 1) }
                Hands.live?.let { h -> h.fresh(); h.windows.forEach { w -> b.append("WINDOW ${w.type} ${w.root?.packageName}\n"); if (w.root?.packageName != c.packageName) go(w.root, 1) } }; out("tree $n nodes\n$b") }
            "micro" -> micro(c)
            // The page as the model sees it, one thing in each line, to try requests on it later.
            "things" -> Hands.live?.let { h -> h.fresh(); h.see0() }?.let { s -> out("things ${s.app}\n" + dev.tara.engine.Finger.seen(s).joinToString("\n") { (n, l) -> listOf(n.role.name.lowercase(), "%.3f".format(java.util.Locale.ROOT, n.box.x.toFloat() / s.width), "%.3f".format(java.util.Locale.ROOT, n.box.y.toFloat() / s.height), if (n.clickable || n.editable) 1 else 0, if (n.checked) 1 else 0, if (n.selected) 1 else 0, l.replace('\n', ' ').take(120)).joinToString("\t") }) }
            "stop" -> r.stop(); "undo" -> r.undo(); "on" -> r.goOn(); "wake" -> Tara.wake(true); "sleep" -> Tara.wake(false)
            "hello" -> Tara.store.prefs.change { it.copy(met = false) }; "met" -> Tara.store.prefs.change { it.copy(met = true) }
            // Shows the widget the way a home screen would, on top of whatever is open.
            "widget" -> dev.tara.app.phone.Door.activity?.let { a -> val f = android.widget.FrameLayout(a); val d = a.resources.displayMetrics.density; for ((n, h) in listOf(150, 80).withIndex()) f.addView(dev.tara.app.phone.Widget.view(c, android.os.Bundle().apply { putInt("appWidgetMinHeight", h) }).apply(c.applicationContext, f), android.widget.FrameLayout.LayoutParams((350 * d).toInt(), (h * d).toInt()).apply { topMargin = ((300 + n * 190) * d).toInt(); leftMargin = (20 * d).toInt() }); a.addContentView(f, android.view.ViewGroup.LayoutParams(-1, -1)) }
            "icon" -> android.graphics.Picture().let { p -> val n = 432; val k = p.beginRecording(n, n)
                dev.tara.app.ui.StarPainter().draw(k, n / 2f, n / 2f, n * .285f, dev.tara.app.ui.StarPose().apply { spread = 45f; open = 1f; mood = .6f }, 0xFFFFB020.toInt(), 0xFFE07A10.toInt(), 0xFF12241B.toInt()); p.endRecording()
                android.graphics.Bitmap.createBitmap(p, n, n, android.graphics.Bitmap.Config.HARDWARE).copy(android.graphics.Bitmap.Config.ARGB_8888, false).let { b -> java.io.File(c.filesDir, "icon.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }; out("icon written") }
            "tune" -> Tara.scope.launch { val l = Tara.store.prefs.value.link; val k = Tara.vault.get(); if (l == null) { out("tune: no link"); return@launch }; val (o, bad) = Tara.talk.check(l.url, k); out("tune: ${o.size} offers, trouble $bad, " + o.joinToString(" ") { "${it.id}${if (it.free == true) "(free)" else ""}" }.take(900)); val b = Tara.talk.settle(l, k, o); out("tune: chat ${b.model} work ${b.work} spare ${b.spare} first ${b.first}") }
            "careful" -> Tara.store.prefs.change { it.copy(careful = !it.careful) }
            "row" -> Tara.scope.launch { Hands.live?.let { h -> val p = h.eyes.still(1500); h.fresh(); val n = h.look()?.scene?.nodes?.firstOrNull { it.value != null }; if (p != null) java.io.FileOutputStream(java.io.File(c.cacheDir, "row.png")).use { p.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                out("row: picture ${p?.width}x${p?.height} at ${p?.left},${p?.top}, slider ${n?.box}, numbers ${if (p != null && n != null) dev.tara.engine.play.RowEye.marks(p.pixels(1), n.box.left - p.left, n.box.top - p.top, n.box.right - p.left, n.box.bottom - p.top) else null}") } }
            "see" -> Hands.live?.see0()?.let { s -> out("see ${s.app} thin ${s.thin} canvas ${s.canvas?.box} off ${s.offLimits()}\n" + s.brief().joinToString("\n") { "${it.first} ${it.second}" }) } ?: out("see: nothing, she is ${if (Hands.live == null) "gone" else "here"}, windows ${runCatching { Hands.live?.windows?.map { "${it.type} ${it.root?.packageName}" } }.getOrElse { it.toString() }}, root ${runCatching { Hands.live?.rootInActiveWindow?.packageName }.getOrElse { it.toString() }}, info ${Hands.live?.serviceInfo != null}")
            "past" -> out("past: " + Hands.live?.gaze?.past?.joinToString("\n") { "${it.app}: ${it.lines.take(6)}" })
            "live" -> r.live.value.let { l -> out("live: " + if (l == null) "nothing" else "busy ${l.busy} by ${l.by} text “${l.text}” saying ${l.saying} plan ${l.plan} held ${l.held} asks ${l.asks} check ${l.check?.big} pick ${l.pick?.ask} words ${l.words?.length} ms ${l.ms}\nsteps ${l.steps.joinToString(" | ") { "${it.ms} ${if (it.ok) "" else "FAILED "}${it.text}" }}\noutcomes ${l.outcomes.joinToString(" | ") { "${it.status} ${it.big} / ${it.small}" }}\nacts ${l.acts.joinToString("; ") { Say.line(it) }}") }
        }
    }

    /** Only levels are measured here and nothing is kept: how closely what the microphone hears follows what the speaker plays. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun micro(c: Context): Unit = kotlin.concurrent.thread {
        fun out(s: String) { Log.i("Remote", s) }
        val am = c.getSystemService(android.media.AudioManager::class.java)
        out("volume ${am.getStreamVolume(3)} of ${am.getStreamMaxVolume(3)}, playing ${am.isMusicActive}, mode ${am.mode}")
        val before = am.getStreamVolume(3)
        for ((name, vol, scale) in listOf(Triple("10, as played", 10, 1), Triple("10, scaled with level", 10, 0), Triple("7, as played", 7, 1), Triple("7, scaled with level", 7, 0))) {
            am.setStreamVolume(3, vol, 0); Thread.sleep(350); val src = 6
            val vis = try { android.media.audiofx.Visualizer(0).apply { measurementMode = 1; captureSize = android.media.audiofx.Visualizer.getCaptureSizeRange()[1]; scalingMode = scale; enabled = true } } catch (e: Throwable) { out("visualizer: $e"); break }
            val rate = vis.samplingRate / 1000; val wave = ByteArray(vis.captureSize); val forMic = dev.tara.engine.Bands(16000, 512); val forOut = dev.tara.engine.Bands(rate, wave.size)
            val rec = android.media.AudioRecord(src, 16000, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, 6400)
            rec.startRecording(); val f = ShortArray(320); val last = DoubleArray(512); val mic = ArrayList<DoubleArray>(); val own = ArrayList<DoubleArray>(); var t = 0L; val m = android.media.audiofx.Visualizer.MeasurementPeakRms(); var rms = 0.0
            repeat(560) {
                rec.read(f, 0, f.size); System.arraycopy(last, 320, last, 0, 192); for (i in 0 until 320) last[192 + i] = f[i] / 32768.0; mic += forMic.measure(last.copyOf())
                val a = System.nanoTime(); vis.getWaveForm(wave); vis.getMeasurementPeakRms(m); rms += m.mRms / 56000.0
                val o = forOut.of { ((wave[it].toInt() and 255) - 128) / 128.0 }; if (scale == 0) { var all = 0.0; for (b in wave) { val v = ((b.toInt() and 255) - 128) / 128.0; all += v * v }; val lift = m.mRms / 100.0 - 10 * kotlin.math.log10(maxOf(1e-9, all / wave.size)); for (i in o.indices) o[i] += lift }; own += o; t += System.nanoTime() - a
            }
            rec.stop(); rec.release(); vis.release()
            fun smooth(l: List<DoubleArray>, b: Int, n: Int): DoubleArray { val p = DoubleArray(l.size) { Math.pow(10.0, l[it][b] / 10) }; return DoubleArray(l.size) { i -> var s = 0.0; val from = maxOf(0, i - n + 1); for (k in from..i) s += p[k]; 10 * kotlin.math.log10(s / (i - from + 1)) } }
            fun corr(x: DoubleArray, y: DoubleArray, lag: Int): Double { val n = x.size - 60 - lag; var mx = 0.0; var my = 0.0; for (i in 0 until n) { mx += x[60 + lag + i]; my += y[60 + i] }; mx /= n; my /= n; var p = 0.0; var q = 0.0; var r = 0.0; for (i in 0 until n) { val u = x[60 + lag + i] - mx; val v = y[60 + i] - my; p += u * v; q += u * u; r += v * v }; return if (q == 0.0 || r == 0.0) 0.0 else p / kotlin.math.sqrt(q * r) }
            val k = dev.tara.engine.Bands.COUNT
            out("$name: speaker %.0f dB, reading takes ${t / 560 / 1000} us".format(rms))
            for (w in listOf(6, 12)) {
                val a = Array(k) { smooth(mic, it, w) }; val b = Array(k) { smooth(own, it, w) }
                val lag = (0..20).maxBy { l -> (0 until k).sumOf { corr(a[it], b[it], l) } }; val n = a[0].size - 60 - lag
                val d = Array(k) { x -> DoubleArray(n) { a[x][60 + lag + it] - b[x][60 + it] } }; val mid = DoubleArray(k) { x -> d[x].sortedArray()[n / 2] }
                val e = DoubleArray(n) { i -> (0 until k).map { d[it][i] - mid[it] }.sorted().let { s -> (s[k - 1] + s[k - 2] + s[k - 3] + s[k / 2]) / 4 } }.sortedArray(); val g = DoubleArray(n) { i -> (0 until k).sumOf { d[it][i] - mid[it] } / k }.sortedArray()
                out("  smoothed ${w * 20} ms, lag ${lag * 20} ms: alike ${(0 until k).joinToString(" ") { "%.2f".format(corr(a[it], b[it], lag)) }}; mean above %.1f / %.1f / %.1f dB, upper strips above %.1f / %.1f / %.1f dB (90, 97, 99%%)".format(g[n * 9 / 10], g[n * 97 / 100], g[n * 99 / 100], e[n * 9 / 10], e[n * 97 / 100], e[n * 99 / 100]))
            }
        }
        am.setStreamVolume(3, before, 0); out("END micro")
    }.let {}
}

private fun Hands.see0() = look()?.scene
