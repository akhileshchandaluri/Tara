package dev.tara.app.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.tara.app.Tara
import dev.tara.app.data.Store
import dev.tara.engine.Names
import dev.tara.engine.Trigger
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Notices the moments that start routines: a charger, headphones, an app, a message. It listens only while a
 * routine needs it, and nothing it hears is stored.
 */
class Sentry(private val context: Context, private val store: Store) {
    private val main = Handler(Looper.getMainLooper())
    private var hearing = false
    private var percent = -1
    private var plugged: Boolean? = null
    private var ears: Boolean? = null
    private var wifi: Boolean? = null
    private val lately = HashMap<String, Long>()

    private fun wanted() = store.routines.value.routines.filter { it.on && it.trigger != null && it.trigger !is Trigger.At }

    /** Fires every routine whose trigger fits, at most once a minute each, so a loose cable can't start a storm. */
    private fun fire(what: (Trigger) -> Boolean) {
        val now = SystemClock.elapsedRealtime()
        for (r in wanted()) if (what(r.trigger!!) && now - (lately[r.id] ?: -60_000L) >= 60_000) { lately[r.id] = now; Tara.scope.launch { Tara.runner.triggered(r.id) } }
    }

    private val power = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_USER_PRESENT -> {
                    val today = LocalDate.now().toString()
                    if (store.prefs.value.firstUnlock != today) { store.prefs.change { it.copy(firstUnlock = today) }; fire { it == Trigger.FirstUnlock } }
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val now = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / maxOf(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100))
                    val on = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                    val was = percent; val before = plugged
                    percent = now; plugged = on
                    if (before != null && before != on) fire { it is Trigger.Charging && it.plugged == on }
                    // Only a crossing counts, so staying below 20% fires once and not at every percent.
                    if (was >= 0 && was != now) fire { it is Trigger.Battery && (if (it.below) was > it.percent && now <= it.percent else was < it.percent && now >= it.percent) }
                }
            }
        }
    }

    private val sound = object : AudioDeviceCallback() {
        private fun check() {
            val on = context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in WORN }
            val was = ears; ears = on
            if (was != null && was != on) fire { it is Trigger.Headphones && it.connected == on }
        }
        override fun onAudioDevicesAdded(d: Array<out AudioDeviceInfo>?) = check()
        override fun onAudioDevicesRemoved(d: Array<out AudioDeviceInfo>?) = check()
    }

    private val air = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) = seen(true)
        override fun onLost(n: Network) = seen(false)
        private fun seen(on: Boolean) { main.post { val was = wifi; wifi = on; if (was != null && was != on) fire { it is Trigger.Wifi && it.connected == on } } }
    }

    /** Starts or stops listening to match the routines that are switched on. Safe to call at any time. */
    fun attach() {
        val need = wanted().any { it.trigger !is Trigger.AppOpened && it.trigger !is Trigger.Notified } && (Hands.live != null || Notices.on)
        if (need == hearing) return
        hearing = need
        val audio = context.getSystemService(AudioManager::class.java)
        val net = context.getSystemService(ConnectivityManager::class.java)
        if (need) {
            val f = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply { addAction(Intent.ACTION_USER_PRESENT) }
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(power, f, Context.RECEIVER_EXPORTED) else context.registerReceiver(power, f)
            audio.registerAudioDeviceCallback(sound, main)
            wifi = net.activeNetwork?.let(net::getNetworkCapabilities)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ?: false
            net.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), air)
        } else {
            runCatching { context.unregisterReceiver(power) }
            audio.unregisterAudioDeviceCallback(sound)
            runCatching { net.unregisterNetworkCallback(air) }
            percent = -1; plugged = null; ears = null; wifi = null
        }
    }

    fun opened(id: String) = fire { it is Trigger.AppOpened && it.id == id }
    fun noticed(id: String, title: String) = fire { it is Trigger.Notified && (if (it.id != null) it.id == id else Names.score(it.from, title) >= .8 || Names.plain(title).contains(Names.plain(it.from))) }

    private companion object {
        val WORN = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET, 26 /* BLE headset */)
    }
}
