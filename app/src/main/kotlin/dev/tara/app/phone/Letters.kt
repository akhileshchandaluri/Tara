package dev.tara.app.phone

import android.net.Uri
import android.os.Build
import android.util.Log
import dev.tara.app.BuildConfig
import dev.tara.app.data.Form
import dev.tara.app.data.Letter
import dev.tara.app.data.Maker
import dev.tara.app.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request

/**
 * What people write to whoever makes Tara. It goes to a form that only its owner can read, so the app holds no password
 * and no key. Without internet a letter waits on the phone and leaves later.
 */
class Letters(private val store: Store, private val web: Web) {
    private val turn = Mutex()

    /** The form, as the project's page names it. Only a Google Form is accepted, so nobody can point it somewhere else. */
    val form: Form? get() = store.fresh.value.news?.form?.takeIf { it.url.startsWith("https://docs.google.com/forms/d/e/") && it.url.endsWith("/formResponse") && it.text.startsWith("entry.") }

    /** What a letter says about the phone, if its writer allows it. */
    val phone: String get() = "Tara ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} ${Build.MODEL}"

    /** Returns whether it has arrived. If not, it is kept and tried again. */
    suspend fun send(l: Letter): Boolean { store.letters.change { it + l }; post(); return store.letters.value.any { it.id == l.id && it.sent > 0 } }

    /** Sends everything that is still waiting. */
    suspend fun post() = turn.withLock {
        val f = form ?: return@withLock
        for (l in store.letters.value.filter { it.sent == 0L }) {
            val ok = withContext(Dispatchers.IO) { runCatching { put(f, l) }.onFailure { Log.w("Tara", "A letter has to wait", it) }.getOrDefault(false) }
            web.note("docs.google.com", l.text.take(80), l.text.length + l.reply.length + l.phone.length, "Your feedback", ok)
            if (!ok) return@withLock
            store.letters.change { all -> all.map { if (it.id == l.id) it.copy(sent = System.currentTimeMillis()) else it } }
        }
    }

    private fun put(f: Form, l: Letter): Boolean {
        val b = FormBody.Builder()
        fun add(field: String, v: String) { if (field.startsWith("entry.") && v.isNotBlank()) b.add(field, v) }
        add(f.kind, l.kind); add(f.text, l.text); add(f.reply, l.reply); add(f.phone, l.phone)
        return web.client.newCall(Request.Builder().url(f.url).header("User-Agent", "Tara").post(b.build()).build()).execute().use { r -> r.isSuccessful && r.request.url.encodedPath.endsWith("formResponse") }
    }

    /** The same words as a public issue on the project's page, for whoever has an account there. */
    fun issue(kind: String, text: String, phone: String): Uri = Uri.parse(Maker.HOME + "/issues/new").buildUpon()
        .appendQueryParameter("title", text.lineSequence().first().take(70)).appendQueryParameter("body", listOf(text, "", "_${kind}_", phone).filterIndexed { i, s -> i == 1 || s.isNotBlank() }.joinToString("\n")).build()
}
