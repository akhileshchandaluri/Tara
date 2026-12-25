package dev.tara.app.phone

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import dev.tara.app.BuildConfig
import dev.tara.app.MainActivity
import dev.tara.app.Tara
import dev.tara.app.data.Fresh
import dev.tara.app.data.Maker
import dev.tara.app.data.News
import dev.tara.app.data.Shelf
import dev.tara.app.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Keeps Tara up to date without a store. When somebody opens her, and about once a day otherwise, she reads one small file on her project's page. If it names a newer
 * version she says so, and one tap fetches it, checks it and puts it in place. Then she is running again by herself.
 */
class Updater(private val context: Context, private val store: Store, private val web: Web, private val post: Post, private val scope: CoroutineScope) {
    enum class Step { REST, LOOKING, LOADING, ASKING, INSTALLING }

    /** @property part how much of the file has arrived, from 0 to 1. */
    data class State(val step: Step = Step.REST, val part: Float = 0f, val trouble: String? = null)

    private val now = MutableStateFlow(State())
    val state: StateFlow<State> get() = now

    private val dir = File(context.cacheDir, "fresh")
    private var job: Job? = null
    /** Another address for the news, while testing. The finished app has only one. */
    var test: String? = null
        set(value) { if (BuildConfig.DEBUG) field = value }

    /** The certificates this copy is signed with. Android only replaces an app with one that shares them. */
    private val signers: Set<String> by lazy {
        runCatching {
            val s = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!
            (if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory).map { hex(sha().digest(it.toByteArray())) }.toSet()
        }.getOrDefault(emptySet())
    }

    /** The newer version, if there is one that this phone can run and that really comes from the project. */
    fun newer(f: Fresh = store.fresh.value): News? = f.news?.takeIf { n ->
        n.code > BuildConfig.VERSION_CODE && n.minSdk <= Build.VERSION.SDK_INT && n.sha256.length == 64 &&
            (n.apk.startsWith(Maker.FILES) || test != null) && n.signer.lowercase() in signers
    }

    /** Asks the project's page, unless it was asked less than [every] milliseconds ago. Returns whether it answered. */
    suspend fun look(every: Long = 0): Boolean {
        val at = System.currentTimeMillis()
        if (every > 0 && (at - store.fresh.value.looked in 0 until every || !store.prefs.value.fresh)) return true
        if (now.value.step == Step.REST) now.value = State(Step.LOOKING)
        val said = web.plain(test ?: Maker.NEWS, "Is there a new version?", "Nothing about you. Tara only read a file on her project’s page.")
        val news = said?.let { runCatching { Shelf.json.decodeFromString(News.serializer(), it) }.getOrNull() }
        if (now.value.step == Step.LOOKING) now.value = State()
        if (news == null) return false
        store.fresh.change { it.copy(news = news, looked = at) }
        if (store.prefs.value.fresh) scope.launch { count() }
        val n = newer() ?: return true
        Log.i("Tara", "Version ${n.name} is out")
        if (!Door.showing.value && store.fresh.value.told < n.code) { store.fresh.change { it.copy(told = n.code) }; post.fresh(n) }
        // On Wi-Fi it is fetched ahead, so the tap has nothing left to wait for.
        if (every > 0 && !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) runCatching { load(n) {} }
        return true
    }

    /**
     * One more phone uses her. She fetches a tiny file, once ever and once a month, and GitHub counts how often it was fetched. Nothing
     * goes along, not even whether it is the phone from last month. Whoever switches off looking for new versions isn't counted.
     */
    private suspend fun count() {
        if (BuildConfig.DEBUG && test == null) return
        val month = LocalDate.now().toString().take(7); val f = store.fresh.value
        suspend fun fetch(name: String) = web.plain(Maker.COUNT + name, "One more phone uses Tara", "Nothing about you. GitHub only counts that a small file was fetched.") != null
        if (!f.counted && fetch("phones.txt")) store.fresh.change { it.copy(counted = true) }
        if (f.month != month && fetch("$month.txt")) store.fresh.change { it.copy(month = month) }
    }

    /** The one tap: fetch it, check it, put it in place. */
    fun update() {
        if (job?.isActive == true) return
        val n = newer() ?: return
        post.clear(Post.FRESH)
        // Asked before the download, so nobody waits for a file that Android won't take yet.
        if (!context.packageManager.canRequestPackageInstalls()) { now.value = State(Step.ASKING); return }
        job = scope.launch {
            try {
                now.value = State(Step.LOADING)
                val apk = load(n) { now.value = State(Step.LOADING, it) }
                now.value = State(Step.INSTALLING, 1f)
                withContext(Dispatchers.IO) { install(apk) }
            } catch (e: CancellationException) {
                now.value = State(); throw e
            } catch (e: Damaged) {
                trouble("The file didn’t arrive in one piece. Try again.")
            } catch (e: IOException) {
                Log.w("Tara", "The update stopped", e); trouble("The download stopped. Check your internet connection and try again.")
            } catch (e: Exception) {
                Log.w("Tara", "The update failed", e); trouble("Android didn’t take the new version. You can also get it from the download page.")
            }
        }
    }

    fun stop() { job?.cancel(); job = null; now.value = State() }

    private fun trouble(t: String) { store.fresh.change { it.copy(from = 0) }; now.value = State(trouble = t) }

    // ---- Fetching ----

    private class Damaged : Exception()

    /** Brings the file here, unless it is here already. What doesn't match its fingerprint is thrown away. */
    private suspend fun load(n: News, tell: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val whole = File(dir, "tara-${n.code}.apk"); val part = File(dir, "tara-${n.code}.part")
        dir.listFiles()?.forEach { if (it != whole && it != part) it.delete() }
        if (whole.exists()) { if (finger(whole) == n.sha256.lowercase()) return@withContext whole else whole.delete() }
        val client = web.client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
        var sum = sha(); val b = ByteArray(64 * 1024)
        // What came before the connection broke isn't fetched again.
        var got = if (n.size > 0 && part.length() in 1 until n.size) part.length() else 0L
        if (got > 0) part.inputStream().use { i -> while (true) { val c = i.read(b); if (c < 0) break; sum.update(b, 0, c) } }
        client.newCall(Request.Builder().url(n.apk).header("User-Agent", "Tara").apply { if (got > 0) header("Range", "bytes=$got-") }.build()).execute().use { r ->
            if (!r.isSuccessful) { if (r.code == 416) part.delete(); throw IOException("The page answered ${r.code}") }
            val body = r.body ?: throw IOException("Nothing came")
            // Not every server can go on in the middle. Then it begins again.
            if (got > 0 && r.code != 206) { got = 0; sum = sha() }
            val all = (if (n.size > 0) n.size else got + body.contentLength()).coerceAtLeast(1); var shown = 0f
            body.byteStream().use { i -> java.io.FileOutputStream(part, got > 0).use { o ->
                while (true) {
                    ensureActive()
                    val c = i.read(b); if (c < 0) break
                    got += c; if (got > MOST) throw Damaged()
                    o.write(b, 0, c); sum.update(b, 0, c)
                    val p = (got.toFloat() / all).coerceAtMost(1f); if (p - shown > .01f) { shown = p; tell(p) }
                }
            } }
        }
        web.note(Uri.parse(n.apk).host ?: "github.com", "Tara ${n.name}", n.apk.length, "Nothing about you. Tara fetched her new version.")
        if (hex(sum.digest()) != n.sha256.lowercase()) { part.delete(); throw Damaged() }
        part.renameTo(whole); whole
    }

    private fun finger(f: File): String = sha().also { s -> f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val c = i.read(b); if (c < 0) break; s.update(b, 0, c) } } }.let { hex(it.digest()) }
    private fun sha() = MessageDigest.getInstance("SHA-256")
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    // ---- Putting it in place ----

    /** Android compares the signature itself and keeps everything she remembers. From Android 12 on it needs no second yes. */
    private fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        // Her old sessions that never ended would only take up room.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName); setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        store.fresh.change { it.copy(from = BuildConfig.VERSION_CODE, began = System.currentTimeMillis(), open = Door.showing.value) }
        store.fresh.flush(); store.prefs.flush()
        val id = installer.createSession(p)
        installer.openSession(id).use { s ->
            s.openWrite("tara", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val answer = PendingIntent.getBroadcast(context, id, Intent(context, Installed::class.java), PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
            s.commit(answer.intentSender)
        }
    }

    /** Android's answer, unless it is a yes: by then this copy has already been replaced. */
    internal fun answer(status: Int, why: String?, ask: Intent?) {
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) { ask?.let { runCatching { (Hands.live ?: context).startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }; return }
        if (status == PackageInstaller.STATUS_SUCCESS) return
        Log.w("Tara", "Not installed: $status $why")
        if (status == PackageInstaller.STATUS_FAILURE_ABORTED) { store.fresh.change { it.copy(from = 0) }; now.value = State(); return }
        trouble(when (status) {
            PackageInstaller.STATUS_FAILURE_STORAGE -> "There isn’t enough room on this phone. Free some up and try again."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "This phone blocks apps from outside a store. On a Samsung phone that is Auto Blocker, in Settings under Security and privacy."
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "This copy was signed by someone else, so Android won’t replace it. Get Tara from her download page."
            else -> "Android didn’t take the new version. You can also get it from the download page."
        })
    }

    /** Where someone allows her to install her own updates. Android asks for that once. */
    fun permit(c: Context) = runCatching { c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", c.packageName, null))) }
    fun permitted() = context.packageManager.canRequestPackageInstalls()

    /** After a new version was put in place: she cleans up, says so, and is open again if she was open before. */
    fun back(ready: Boolean) {
        val f = store.fresh.value
        if (f.from == 0) return
        val since = System.currentTimeMillis() - f.began
        if (BuildConfig.VERSION_CODE <= f.from) { if (since > 600_000) store.fresh.change { it.copy(from = 0) }; return }
        if (!ready && Hands.allowed(context) && since < 60_000) { scope.launch { delay(9000); back(true) }; return }
        dir.deleteRecursively(); post.clear(Post.FRESH)
        store.fresh.change { it.copy(from = 0, open = false, arrived = true) }
        Log.i("Tara", "Now ${BuildConfig.VERSION_NAME}, after $since ms")
        val home = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (f.open && since < 180_000) Hands.live?.let { h -> if (runCatching { h.startActivity(home) }.isSuccess) return }
        post.arrived(BuildConfig.VERSION_NAME)
    }

    /** Once a day, also when she isn't running. */
    fun plan() {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (!store.prefs.value.fresh) { jobs.cancel(DAILY); return }
        if (jobs.getPendingJob(DAILY) != null) return
        val day = TimeUnit.DAYS.toMillis(1)
        jobs.schedule(JobInfo.Builder(DAILY, ComponentName(context, Daily::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(day, day / 4).setPersisted(true).build())
    }

    companion object {
        private const val DAILY = 77
        /** No version of Tara is anywhere near this big, so something else is being sent. */
        private const val MOST = 400L * 1024 * 1024
        val HALF_DAY = TimeUnit.HOURS.toMillis(12)
        /** Whoever opens her wants to know now, so what she heard may only be this old. */
        val SOON = TimeUnit.MINUTES.toMillis(10)
    }
}

/** The daily look for a new version. */
class Daily : JobService() {
    private var job: Job? = null
    override fun onStartJob(p: JobParameters): Boolean { job = Tara.scope.launch { Tara.updater.look(Updater.HALF_DAY); Tara.letters.post(); if (Tara.store.shots.value.isNotEmpty() && Tara.shots.allowed) { val end = android.os.SystemClock.elapsedRealtime() + 150_000; runCatching { Tara.shots.learn { _, _ -> android.os.SystemClock.elapsedRealtime() > end } } }; jobFinished(p, false) }; return true }
    override fun onStopJob(p: JobParameters): Boolean { job?.cancel(); return true }
}

/** Hears from Android what became of the installation. */
class Installed : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) =
        Tara.updater.answer(i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE), i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), i.getParcelableExtra(Intent.EXTRA_INTENT))
}
