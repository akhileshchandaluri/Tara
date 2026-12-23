package dev.tara.app.phone

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import dev.tara.app.Tara
import dev.tara.app.run.Live
import dev.tara.app.run.Runner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Keeps Tara awake while other apps are open, and says so in a notification with a button to pause her. */
class Awake : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val n = Tara.post.awake()
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(Post.AWAKE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(Post.AWAKE, n)
        } catch (e: Exception) { Log.w("Tara", "Android didn't let Tara stay awake: ${e.message}"); stopSelf(); return START_NOT_STICKY }
        return START_NOT_STICKY
    }

    companion object {
        fun start(c: Context) { runCatching { c.startForegroundService(Intent(c, Awake::class.java)) }.onFailure { Log.w("Tara", "Couldn't start listening in the background: ${it.message}") } }
        fun stop(c: Context) { c.stopService(Intent(c, Awake::class.java)) }
    }
}

/** Knows whose turn it is. Once she has asked something or finished, the next words need no name to be meant for her. */
class Turns(private val scope: CoroutineScope, private val runner: Runner) {
    private var asked: Any? = null
    private var told = 0L

    fun start() { scope.launch { runner.live.collect { l -> if (l == null) asked = null else look(l) } } }

    private fun look(l: Live) {
        val q = l.check ?: l.pick ?: l.asks ?: l.gap?.takeIf { !l.busy } ?: l.held?.takeIf { it.length > 24 }
        if (q != null) { if (q != asked) { asked = q; Tara.ears.attend(15_000) }; return }
        asked = null
        if (l.busy || l.id == told || l.last == null) return
        told = l.id; Tara.ears.attend()
    }
}
