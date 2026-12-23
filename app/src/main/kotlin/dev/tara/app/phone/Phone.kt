package dev.tara.app.phone

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.NotificationManager.INTERRUPTION_FILTER_ALL
import android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
import android.app.UiModeManager
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.KeyEvent
import dev.tara.app.data.Need
import dev.tara.app.data.Outcome
import dev.tara.app.data.Status
import dev.tara.app.data.Undo
import dev.tara.engine.Act
import dev.tara.engine.Fact
import dev.tara.engine.Level
import dev.tara.engine.MediaOp
import dev.tara.engine.Radio
import dev.tara.engine.RingMode
import dev.tara.engine.Say
import dev.tara.engine.Sound
import dev.tara.engine.Switch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The phone's own controls. Every change is read back before it is called done, and every change that can be
 * put back carries the exact value it had before.
 */
class Phone(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val quietly = context.getSystemService(NotificationManager::class.java)
    private val cameras = context.getSystemService(CameraManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val clips = context.getSystemService(ClipboardManager::class.java)
    private val net = context.getSystemService(ConnectivityManager::class.java)
    private val cr = context.contentResolver
    private val main = Handler(Looper.getMainLooper())

    /** Goes up whenever a setting changes, by Tara or by anyone else, so controls on screen never lie. */
    private val beat = MutableStateFlow(0)
    val pulse: StateFlow<Int> get() = beat

    private val light = MutableStateFlow<Boolean?>(null)
    val torch: StateFlow<Boolean?> get() = light
    private val lamp: String? by lazy {
        runCatching { cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).let { c -> c[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true && c[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK } } ?: cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it)[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true } }.getOrNull()
    }

    fun watch() {
        cr.registerContentObserver(Settings.System.CONTENT_URI, true, object : ContentObserver(main) { override fun onChange(self: Boolean) = tick() })
        val f = IntentFilter().apply {
            addAction("android.media.VOLUME_CHANGED_ACTION"); addAction("android.media.STREAM_MUTE_CHANGED_ACTION"); addAction(AudioManager.RINGER_MODE_CHANGED_ACTION); addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED); addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED); addAction(WifiManager.WIFI_STATE_CHANGED_ACTION); addAction("android.bluetooth.adapter.action.STATE_CHANGED"); addAction(LocationManager.MODE_CHANGED_ACTION)
        }
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = tick() }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(r, f, Context.RECEIVER_EXPORTED) else context.registerReceiver(r, f)
        runCatching { cameras.registerTorchCallback(object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(id: String, on: Boolean) { if (id == lamp) { light.value = on; tick() } }
            override fun onTorchModeUnavailable(id: String) { if (id == lamp) light.value = null }
        }, main) }
    }

    fun tick() { beat.update { it + 1 } }

    /** Puts a drawing into the photos, in an album of its own. Null when that didn't work. */
    suspend fun savePicture(art: dev.tara.app.ui.Art, title: String): android.net.Uri? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 29) return@withContext null
        val r = context.contentResolver
        val v = android.content.ContentValues().apply { put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, title.replace(Regex("[^\\p{L}\\p{N} ]"), "").trim().take(40).ifBlank { "Drawing" } + ".png"); put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png"); put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Tara"); put(android.provider.MediaStore.Images.Media.IS_PENDING, 1) }
        runCatching {
            val u = r.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return@runCatching null
            r.openOutputStream(u)!!.use { art.picture().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            r.update(u, android.content.ContentValues().apply { put(android.provider.MediaStore.Images.Media.IS_PENDING, 0) }, null, null); u
        }.getOrNull()
    }

    /** Two short taps in the hand, for news that shouldn't be missed. */
    fun buzz() { runCatching { context.getSystemService(android.os.Vibrator::class.java).vibrate(if (Build.VERSION.SDK_INT >= 29) android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_DOUBLE_CLICK) else android.os.VibrationEffect.createOneShot(60, 160)) } }

    // ---- Light ----

    suspend fun torch(a: Act.Torch): Outcome {
        val id = lamp ?: return a.no("This phone has no torch.")
        val was = light.value ?: withTimeoutOrNull(300) { light.first { it != null } } ?: false
        val to = a.to.from(was)
        try { cameras.setTorchMode(id, to) } catch (e: Exception) { return a.no("The camera is in use, so the torch can't turn on.") }
        val seen = withTimeoutOrNull(1200) { light.first { it == to } } != null
        return if (seen) a.done(if (to) "Torch on" else "Torch off", if (was == to) "It already was" else null, if (was == to) null else Undo.Replay(listOf(Act.Torch(if (was) Switch.ON else Switch.OFF)))) else a.no("The torch did not respond.")
    }

    val canWrite get() = Settings.System.canWrite(context)
    private val brightRaw get() = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
    val brightAuto get() = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1

    /** The same curve Android's own slider uses, so "50%" lands where the slider's middle is. */
    val brightness: Int get() { val l = ((brightRaw - 1) / 254f).coerceIn(0f, 1f) * 12; return ((if (l <= 1) sqrt(l) * .5f else A * ln(l - B) + C) * 100).roundToInt().coerceIn(0, 100) }
    private fun raw(percent: Int): Int { val p = percent / 100f; val l = if (p <= .5f) (p / .5f).let { it * it } else exp((p - C) / A) + B; return (1 + (l / 12f).coerceIn(0f, 1f) * 254).roundToInt() }

    fun brightness(a: Act.Brightness): Outcome {
        if (a.auto == null && (a.level == null || a.level == Level(0, true))) return a.done("Brightness $brightness%", if (brightAuto) "Automatic brightness is on" else null)
        if (!canWrite) return a.needs(Need.SETTINGS, "Android asks you to allow this once")
        val undo = Undo.Bright(brightRaw, brightAuto)
        val auto = a.auto
        if (auto != null) {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, if (auto) 1 else 0)
            return if (brightAuto == auto) a.done(if (auto) "Auto brightness on" else "Auto brightness off", null, undo) else a.no("Android kept its own setting.")
        }
        val want = a.level!!.from(brightness)
        setBrightness(want)
        return if (kotlin.math.abs(brightness - want) <= 2) a.done("Brightness $want%", if (undo.auto) "Automatic brightness is now off" else null, undo) else a.no("Brightness stayed at $brightness%.")
    }

    fun setBrightness(percent: Int) {
        if (!canWrite) return
        if (brightAuto) Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, raw(percent))
    }

    fun sleep(a: Act.ScreenTimeout): Outcome {
        if (!canWrite) return a.needs(Need.SETTINGS, "Android asks you to allow this once")
        val was = Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 30_000)
        val want = (a.seconds * 1000).coerceIn(15_000, 1_800_000).toInt()
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, want)
        val now = Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 0)
        return if (now == want) a.done("Screen off after ${Say.span(want / 1000L)}", "It was ${Say.span(was / 1000L)}", Undo.Sleep(was)) else a.no("Android kept ${Say.span(now / 1000L)}.")
    }

    // ---- Sound ----

    private val Sound.stream get() = when (this) { Sound.MEDIA -> AudioManager.STREAM_MUSIC; Sound.RING -> AudioManager.STREAM_RING; Sound.ALARM -> AudioManager.STREAM_ALARM; Sound.NOTIFICATION -> AudioManager.STREAM_NOTIFICATION; Sound.CALL -> AudioManager.STREAM_VOICE_CALL }
    private fun least(s: Sound) = audio.getStreamMinVolume(s.stream)
    fun steps(s: Sound) = max(1, audio.getStreamMaxVolume(s.stream) - least(s))
    private fun index(s: Sound) = audio.getStreamVolume(s.stream)
    fun volume(s: Sound) = if (audio.isStreamMute(s.stream)) 0 else ((index(s) - least(s)) * 100f / steps(s)).roundToInt().coerceIn(0, 100)
    fun muted(s: Sound) = audio.isStreamMute(s.stream) || volume(s) == 0

    fun setVolume(s: Sound, percent: Int) = runCatching {
        if (percent > 0 && audio.isStreamMute(s.stream)) audio.adjustStreamVolume(s.stream, AudioManager.ADJUST_UNMUTE, 0)
        audio.setStreamVolume(s.stream, least(s) + (steps(s) * percent / 100f).roundToInt(), 0)
    }.isSuccess

    fun volume(a: Act.Volume): Outcome {
        if (audio.isVolumeFixed) return a.no("This device has a fixed volume.")
        val s = a.sound
        val undo = Undo.Stream(s, index(s), audio.isStreamMute(s.stream))
        val from = volume(s)
        // One step is the least a person can hear, so "louder" always moves at least that far.
        val step = 100f / steps(s)
        val want = a.level.from(from).let { if (!a.level.relative || kotlin.math.abs(it - from) >= step) it else if (a.level.percent > 0) minOf(100, (from + step).roundToInt()) else max(0, (from - step).roundToInt()) }
        if (!setVolume(s, want)) return a.needs(Need.QUIET, "Do Not Disturb is protecting this sound")
        val now = volume(s)
        if (kotlin.math.abs(now - want) > step) return if (quiet) a.needs(Need.QUIET, "Do Not Disturb is protecting this sound") else a.no("Android kept it at $now%.")
        val name = if (s == Sound.MEDIA) "Volume" else "${s.label} volume"
        val big = if (a.level.relative) "$name $now%" else "$name $want%"
        return a.done(big, if (from == now) "It already was" else "It was $from%", undo)
    }

    fun mute(a: Act.Mute): Outcome {
        val s = a.sound
        val was = muted(s)
        val undo = Undo.Stream(s, index(s), audio.isStreamMute(s.stream))
        val to = a.to.from(was)
        try {
            audio.adjustStreamVolume(s.stream, if (to) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
            if (!to && volume(s) == 0) setVolume(s, 30)
        } catch (e: SecurityException) { return a.needs(Need.QUIET, "Android protects the ringer") }
        return if (muted(s) == to) a.done(if (to) "Muted" else "Sound on, ${volume(s)}%", if (s == Sound.MEDIA) null else s.label, undo) else a.no("Android kept the sound as it was.")
    }

    val ringer get() = when (audio.ringerMode) { AudioManager.RINGER_MODE_SILENT -> RingMode.SILENT; AudioManager.RINGER_MODE_VIBRATE -> RingMode.VIBRATE; else -> RingMode.NORMAL }

    fun ringer(a: Act.Ringer): Outcome {
        val was = ringer
        if (was != a.mode && !quietly.isNotificationPolicyAccessGranted && (a.mode == RingMode.SILENT || was == RingMode.SILENT)) return a.needs(Need.QUIET, "Android protects silent mode")
        try { audio.ringerMode = when (a.mode) { RingMode.SILENT -> AudioManager.RINGER_MODE_SILENT; RingMode.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE; RingMode.NORMAL -> AudioManager.RINGER_MODE_NORMAL } }
        catch (e: SecurityException) { return a.needs(Need.QUIET, "Android protects silent mode") }
        val big = when (a.mode) { RingMode.SILENT -> "Silent"; RingMode.VIBRATE -> "Vibrate"; RingMode.NORMAL -> "Ringer on" }
        return if (ringer == a.mode) a.done(big, if (was == a.mode) "It already was" else null, if (was == a.mode) null else Undo.Ringer(was)) else a.no("The phone stayed on ${ringer.name.lowercase()}.")
    }

    val quiet get() = quietly.currentInterruptionFilter.let { it != INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }
    val canQuiet get() = quietly.isNotificationPolicyAccessGranted

    suspend fun quiet(a: Act.Quiet): Outcome {
        val was = quiet
        val to = a.to.from(was)
        if (!canQuiet) return a.needs(Need.QUIET, "Android asks you to allow this once")
        if (was != to) runCatching { quietly.setInterruptionFilter(if (to) INTERRUPTION_FILTER_PRIORITY else INTERRUPTION_FILTER_ALL) }
        repeat(20) { if (quiet == to) return@repeat; delay(25) }
        if (quiet == to) return a.done(if (to) "Do Not Disturb on" else "Do Not Disturb off", if (was == to) "It already was" else if (to) "Alarms still ring" else null, if (was == to) null else Undo.Replay(listOf(Act.Quiet(if (was) Switch.ON else Switch.OFF))))
        // Since Android 15 an app can only end the Do Not Disturb it started.
        return a.no("Do Not Disturb was turned on by you or a schedule, and Android only lets you turn that off.")
    }

    // ---- Music ----

    private fun key(code: Int) { val t = SystemClock.uptimeMillis(); audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0)); audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0)) }
    val sounding get() = audio.isMusicActive

    suspend fun media(a: Act.Media): Outcome {
        val now = Notices.playing()
        val was = now?.playbackState?.state == PlaybackState.STATE_PLAYING || (now == null && sounding)
        val op = if (a.op == MediaOp.TOGGLE) (if (was) MediaOp.PAUSE else MediaOp.PLAY) else a.op
        if (op == MediaOp.PAUSE && !was) return a.done("Nothing is playing", null)
        val title = now?.title()
        if (now != null) now.transportControls.run { when (op) { MediaOp.PLAY -> play(); MediaOp.PAUSE -> pause(); MediaOp.NEXT -> skipToNext(); MediaOp.PREVIOUS -> skipToPrevious(); MediaOp.FORWARD -> seekTo((now.position() + (a.seconds ?: 10) * 1000L)); else -> seekTo(max(0, now.position() - (a.seconds ?: 10) * 1000L)) } }
        else key(when (op) { MediaOp.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY; MediaOp.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE; MediaOp.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT; MediaOp.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS; MediaOp.FORWARD -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD; else -> KeyEvent.KEYCODE_MEDIA_REWIND })
        val worked = withTimeoutOrNull(2200) {
            while (true) {
                val s = Notices.playing()
                val on = s?.playbackState?.state == PlaybackState.STATE_PLAYING || (s == null && sounding)
                when (op) {
                    MediaOp.PLAY -> if (on) return@withTimeoutOrNull true
                    MediaOp.PAUSE -> if (!on) return@withTimeoutOrNull true
                    MediaOp.NEXT, MediaOp.PREVIOUS -> if (s != null && s.title() != title) return@withTimeoutOrNull true else if (s == null) return@withTimeoutOrNull false
                    else -> return@withTimeoutOrNull now != null
                }
                delay(40)
            }
            @Suppress("UNREACHABLE_CODE") false
        } ?: false
        tick()
        val song = Notices.playing()?.let { listOfNotNull(it.title(), it.artist()).joinToString(", ").ifEmpty { null } }
        val undo = when (op) { MediaOp.PLAY -> Undo.Replay(listOf(Act.Media(MediaOp.PAUSE))); MediaOp.PAUSE -> Undo.Replay(listOf(Act.Media(MediaOp.PLAY))); else -> null }
        return when {
            worked && op == MediaOp.PLAY -> a.done("Playing", song, undo)
            worked && op == MediaOp.PAUSE -> a.done("Paused", song, undo)
            worked -> a.done(song ?: "Done", if (song != null) "Now playing" else null)
            op == MediaOp.PLAY -> a.no("No music app picked it up. Open one and press play there once.")
            now == null && !Notices.on -> Outcome(a, Status.SENT, if (op == MediaOp.NEXT) "Next track" else if (op == MediaOp.PREVIOUS) "Previous track" else "Done", "Sent to your music app")
            else -> a.no("The music app did not respond.")
        }
    }

    // ---- Radios and modes ----

    /** Null when Android won't say. */
    fun radio(r: Radio): Boolean? = runCatching {
        when (r) {
            Radio.WIFI -> context.getSystemService(WifiManager::class.java).isWifiEnabled
            Radio.BLUETOOTH -> context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled
            Radio.MOBILE_DATA -> context.getSystemService(TelephonyManager::class.java).isDataEnabled
            Radio.AIRPLANE -> Settings.Global.getInt(cr, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            Radio.HOTSPOT -> context.registerReceiver(null, IntentFilter("android.net.wifi.WIFI_AP_STATE_CHANGED"))?.getIntExtra("wifi_state", 11)?.let { it == 13 || it == 12 }
            Radio.LOCATION -> context.getSystemService(LocationManager::class.java).isLocationEnabled
            Radio.BATTERY_SAVER -> power.isPowerSaveMode
            Radio.DARK_MODE -> context.getSystemService(UiModeManager::class.java).let { if (it.nightMode == UiModeManager.MODE_NIGHT_YES) true else if (it.nightMode == UiModeManager.MODE_NIGHT_NO) false else android.content.res.Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES }
            Radio.AUTO_ROTATE -> Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
            Radio.NFC -> NfcAdapter.getDefaultAdapter(context)?.isEnabled
            Radio.NIGHT_LIGHT -> Settings.Secure.getInt(cr, "night_display_activated") == 1
            Radio.DATA_SAVER -> net.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        }
    }.getOrNull()

    /** The one switch in this family that Android lets an app flip directly. */
    fun rotate(a: Act.Toggle): Outcome {
        val was = radio(Radio.AUTO_ROTATE) == true
        val to = a.to.from(was)
        if (!canWrite) return a.needs(Need.SETTINGS, "Android asks you to allow this once")
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, if (to) 1 else 0)
        return if (radio(Radio.AUTO_ROTATE) == to) a.done(if (to) "Auto-rotate on" else "Auto-rotate off", if (was == to) "It already was" else null, if (was == to) null else a.back(was)) else a.no("Android kept its own setting.")
    }

    // ---- Clipboard ----

    fun copy(text: String, private: Boolean = false) {
        clips.setPrimaryClip(ClipData.newPlainText("Tara", text).apply { if (private) description.extras = PersistableBundle().apply { putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) } })
    }
    /** Only answers while Tara is in front, which is Android's rule. */
    fun clip(): String? = runCatching { clips.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()

    // ---- Facts ----

    fun battery(): Triple<Int, Boolean, Long?> {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val percent = i?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / max(1, it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)) } ?: 0
        val plugged = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val left = context.getSystemService(BatteryManager::class.java).computeChargeTimeRemaining().takeIf { it > 0 }?.div(1000)
        return Triple(percent, plugged, left)
    }

    fun nextAlarm(): LocalDateTime? = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.takeIf { it.showIntent?.creatorPackage != context.packageName }?.let { Clockwork.local(it.triggerTime) }

    fun tell(a: Act.Tell): Outcome {
        fun size(b: Long) = if (b >= 1_000_000_000L) "${Say.number(b / 1e9, 1)} GB" else "${Say.number(b / 1e6, 0)} MB"
        val now = LocalDateTime.now()
        return when (a.fact) {
            Fact.BATTERY -> battery().let { (p, plugged, left) -> a.done("$p%", if (p >= 100) "Battery full" else if (plugged) "Charging" + (left?.let { ", full in ${Say.span(it / 60 * 60)}" } ?: "") else if (power.isPowerSaveMode) "Battery saver is on" else "Not charging") }
            Fact.STORAGE -> StatFs(Environment.getDataDirectory().path).let { s -> a.done("${size(s.availableBytes)} free", "Of ${size(s.totalBytes)}") }
            Fact.MEMORY -> android.app.ActivityManager.MemoryInfo().also { context.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it) }.let { a.done("${size(it.availMem)} free", "Of ${size(it.totalMem)} memory") }
            Fact.NETWORK -> {
                val c = net.activeNetwork?.let(net::getNetworkCapabilities)
                val kind = when { c == null -> null; c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"; c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"; c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"; else -> "Connected" }
                if (kind == null) a.done("Offline", if (radio(Radio.AIRPLANE) == true) "Airplane mode is on" else "No Wi-Fi or mobile data") else a.done(kind, if (c!!.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "Internet is working" + (if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) ", through a VPN" else "") else "Connected, but no internet")
            }
            // Told from the diary, which the phone itself knows nothing about.
            Fact.DEEDS -> a.no("Ask Tara what she did.")
            Fact.TIME -> a.done(Say.time(now.toLocalTime()), Say.day(LocalDate.now(), null, full = true))
            Fact.DATE -> a.done(Say.day(LocalDate.now(), null, full = true), Say.time(now.toLocalTime()))
            Fact.DEVICE -> a.done(if (Build.MODEL.startsWith(Build.MANUFACTURER, true)) Build.MODEL else "${Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} ${Build.MODEL}", "Android ${Build.VERSION.RELEASE}, security update ${Build.VERSION.SECURITY_PATCH}")
            Fact.UPTIME -> a.done(Say.span(SystemClock.elapsedRealtime() / 60_000 * 60), "Since the last restart")
            Fact.NEXT_ALARM -> nextAlarm().let { if (it == null) a.done("No alarm set", null) else a.done(Say.time(it.toLocalTime()), Say.day(it.toLocalDate(), LocalDate.now()).replaceFirstChar(Char::uppercase)) }
            Fact.VOLUME -> a.done("${volume(Sound.MEDIA)}%", "Media. Ring ${volume(Sound.RING)}%, alarm ${volume(Sound.ALARM)}%")
            Fact.NOW_PLAYING -> {
                val s = Notices.playing()
                if (s?.title() != null) a.done(s.title()!!, s.artist())
                else if (!Notices.on) a.needs(Need.NOTICES, "Android shares song names with apps that can see notifications") else a.done("Nothing is playing", null)
            }
            Fact.RADIO -> a.radio?.let { r -> radio(r)?.let { a.done("${r.label} is ${if (it) "on" else "off"}", null) } } ?: a.no("Android doesn't tell apps about ${a.radio?.label ?: "that"}.")
        }
    }

    // ---- Putting things back ----

    fun restore(u: Undo): Boolean = when (u) {
        is Undo.Stream -> runCatching {
            audio.setStreamVolume(u.sound.stream, u.index, 0)
            audio.adjustStreamVolume(u.sound.stream, if (u.muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
            u.muted || index(u.sound) == u.index
        }.getOrDefault(false)
        is Undo.Bright -> runCatching { Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, u.raw); Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, if (u.auto) 1 else 0); brightRaw == u.raw || u.auto }.getOrDefault(false)
        is Undo.Sleep -> runCatching { Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, u.millis) }.getOrDefault(false)
        is Undo.Ringer -> ringer(Act.Ringer(u.mode)).status == Status.DONE
        is Undo.Clip -> { copy(u.text.orEmpty()); true }
        else -> false
    }.also { tick() }

    private companion object { const val A = .17883277f; const val B = .28466892f; const val C = .55991073f }
}

fun Switch.from(now: Boolean) = when (this) { Switch.ON -> true; Switch.OFF -> false; Switch.TOGGLE -> !now }

fun Act.done(big: String, small: String?, undo: Undo? = null) = Outcome(this, Status.DONE, big, small, undo)
fun Act.no(why: String) = Outcome(this, Status.FAILED, "That didn't work", why)
fun Act.needs(n: Need, why: String) = Outcome(this, Status.NEEDS, "One thing first", why, need = n)
fun Act.Toggle.back(was: Boolean) = Undo.Replay(listOf(Act.Toggle(what, if (was) Switch.ON else Switch.OFF)))
