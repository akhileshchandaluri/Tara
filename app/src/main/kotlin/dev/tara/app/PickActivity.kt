package dev.tara.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CompletableDeferred

/** Has nothing to show of its own. It only opens Android's photo picker or one of its questions, right where somebody is, and passes the answer on. */
class PickActivity : ComponentActivity() {
    /** Whoever waits for this very window. The next one may be open before this one is quite gone, and has its own. */
    private val pick = picked; private val ask = allowed
    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> pick?.complete(u); done() }
    private val files = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> pick?.complete(u); done() }
    private val question = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> ask?.complete(ok); done() }
    /** Android wants the exact place and the rough one asked for together. Either of them will do. */
    private val questions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> ask?.complete(r.values.any { it }); done() }
    private fun done() { finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (intent.getStringExtra(ASK) == STAY) { window.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE); if (saved != null || stays?.isActive != true) done() else stay = this; return }
        top = this; dev.tara.app.phone.Hands.live?.buddy?.shy(true); if (saved != null) return
        val p = intent.getStringExtra(ASK)
        if (p == EXACT) questions.launch(arrayOf(EXACT, android.Manifest.permission.ACCESS_COARSE_LOCATION)) else if (p == FILE) files.launch(arrayOf("application/pdf", "image/*")) else if (p != null) question.launch(p) else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    override fun onResume() { super.onResume(); if (stay === this) stays?.complete(Unit) }
    override fun onDestroy() { super.onDestroy(); if (stay === this) stay = null; if (intent.getStringExtra(ASK) == STAY) return; if (top === this) top = null; if (isFinishing) { if (intent.hasExtra(ASK) && intent.getStringExtra(ASK) != FILE) ask?.complete(false) else pick?.complete(null) } }

    companion object {
        private const val ASK = "ask"; private const val FILE = "file"; private const val STAY = "stay"; private const val EXACT = android.Manifest.permission.ACCESS_FINE_LOCATION
        /** While this is so, something of Android's lies on top, and nothing of Tara may cover it. */
        val open get() = top != null
        @Volatile private var top: PickActivity? = null
        private var picked: CompletableDeferred<Uri?>? = null; private var allowed: CompletableDeferred<Boolean>? = null
        private fun go(c: Context, f: Intent.() -> Unit) = c.startActivity(Intent(c, PickActivity::class.java).apply(f).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_CLEAR_TOP))

        @Volatile private var stay: PickActivity? = null; private var stays: CompletableDeferred<Unit>? = null
        /** Does [work] while a window of hers that nobody sees or feels is in front. Android tells an app where the phone is only while a page of it is open. */
        suspend fun <T> during(c: Context, work: suspend () -> T): T {
            val d = CompletableDeferred<Unit>(); stays = d; runCatching { go(c) { putExtra(ASK, STAY) } }; kotlinx.coroutines.withTimeoutOrNull(1500) { d.await() }
            return try { work() } finally { d.cancel(); stay?.done() }
        }

        suspend fun choose(c: Context): Uri? { val d = CompletableDeferred<Uri?>(); picked?.complete(null); picked = d; go(c) {}; return d.await() }
        /** Lets somebody pick a PDF or a picture of a paper. */
        suspend fun file(c: Context): Uri? { val d = CompletableDeferred<Uri?>(); picked?.complete(null); picked = d; go(c) { putExtra(ASK, FILE) }; return d.await() }
        /** Has Android ask for [permission]. Only the person can answer that. */
        suspend fun allow(c: Context, permission: String): Boolean {
            if (c.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) return true
            val d = CompletableDeferred<Boolean>(); allowed?.complete(false); allowed = d; go(c) { putExtra(ASK, permission) }; return d.await()
        }
    }
}
