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
    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> picked?.complete(u); done() }
    private val question = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> allowed?.complete(ok); done() }
    private fun done() { finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved); if (saved != null) return
        val p = intent.getStringExtra(ASK)
        if (p != null) question.launch(p) else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    override fun onDestroy() { super.onDestroy(); if (isFinishing) { picked?.complete(null); allowed?.complete(false) } }

    companion object {
        private const val ASK = "ask"
        private var picked: CompletableDeferred<Uri?>? = null; private var allowed: CompletableDeferred<Boolean>? = null
        private fun go(c: Context, f: Intent.() -> Unit) = c.startActivity(Intent(c, PickActivity::class.java).apply(f).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_CLEAR_TOP))

        suspend fun choose(c: Context): Uri? { val d = CompletableDeferred<Uri?>(); picked?.complete(null); picked = d; go(c) {}; return d.await() }
        /** Has Android ask for [permission]. Only the person can answer that. */
        suspend fun allow(c: Context, permission: String): Boolean {
            if (c.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) return true
            val d = CompletableDeferred<Boolean>(); allowed?.complete(false); allowed = d; go(c) { putExtra(ASK, permission) }; return d.await()
        }
    }
}
