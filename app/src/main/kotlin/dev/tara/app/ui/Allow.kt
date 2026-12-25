package dev.tara.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import dev.tara.app.Tara
import dev.tara.app.data.Need
import kotlinx.coroutines.launch
import dev.tara.app.phone.Hands
import dev.tara.app.phone.Notices

/** Everything Android guards. For each one: what to call it, why Tara wants it, whether she has it, and how to give it. */
object Allow {
    fun title(n: Need) = when (n) {
        Need.SETTINGS -> "Let Tara change settings"; Need.QUIET -> "Let Tara manage Do Not Disturb"; Need.NOTICES -> "Let Tara see notifications"; Need.HANDS -> if (Hands.lost) "Android has cut Tara’s view off" else "Let Tara use the screen"; Need.CONTACTS -> "Let Tara look up names"
        Need.CALLS -> "Let Tara place calls"; Need.CALENDAR -> "Let Tara read your calendar"; Need.MIC -> "Let Tara hear you"; Need.POST -> "Let Tara notify you"; Need.ALARMS -> "Let Tara be on time"; Need.BLUETOOTH -> "Let Tara see Bluetooth"
        Need.PLACE -> "Let Tara know roughly where you are"; Need.ONLINE -> "Look this up online?"; Need.MODEL -> "This one needs FreeAI"; Need.CAMERA -> "Let Tara take the picture"; Need.PHOTOS -> "Let Tara find your photo"; Need.STAY -> "Let Tara stay awake"
    }

    fun name(n: Need) = when (n) {
        Need.SETTINGS -> "Change settings"; Need.QUIET -> "Do Not Disturb"; Need.NOTICES -> "Notifications"; Need.HANDS -> "Screen access"; Need.CONTACTS -> "Contacts"; Need.CALLS -> "Phone calls"; Need.CALENDAR -> "Calendar"; Need.MIC -> "Microphone"
        Need.POST -> "Send notifications"; Need.ALARMS -> "Exact alarms"; Need.BLUETOOTH -> "Bluetooth"; Need.PLACE -> "Rough location"; Need.ONLINE -> "Online lookups"; Need.MODEL -> "FreeAI"; Need.CAMERA -> "Camera"; Need.PHOTOS -> "Photos"; Need.STAY -> "Stay awake"
    }

    fun use(n: Need) = when (n) {
        Need.SETTINGS -> "Brightness, screen timeout and auto-rotate"; Need.QUIET -> "Do Not Disturb and silent mode"; Need.NOTICES -> "Showing your messages, replying, copying codes, song names"; Need.HANDS -> "Wi-Fi and Bluetooth switches, tapping and typing in apps, the floating star"
        Need.CONTACTS -> "Calling and messaging people by name"; Need.CALLS -> "Starting calls without the dialler, always after your yes"; Need.CALENDAR -> "Telling you what's planned"; Need.MIC -> "Talking instead of typing"; Need.POST -> "Timers, reminders and what routines did"
        Need.ALARMS -> "Timers and reminders to the second"; Need.BLUETOOTH -> "Checking Bluetooth"; Need.PLACE -> "Weather where you are"; Need.ONLINE -> "Weather and exchange rates"; Need.MODEL -> "Answers, writing, summaries and jobs inside apps"; Need.CAMERA -> "Taking your selfies and photos herself"; Need.PHOTOS -> "Finding your newest photo or screenshot"; Need.STAY -> "Listening for hours without the phone switching her off"
    }

    fun button(n: Need) = when (n) { Need.ONLINE -> "Allow lookups"; Need.MODEL -> "Connect FreeAI"; Need.SETTINGS, Need.QUIET, Need.NOTICES, Need.HANDS, Need.ALARMS -> "Open settings"; else -> "Allow" }

    /** The exact words to look for on the page Android opens, because that is where people get lost. */
    fun how(n: Need): String? = when (n) {
        Need.HANDS -> if (Hands.lost) "Choose Tara, switch Use Tara off, and on again." else "Choose Tara, then switch on Use Tara."
        Need.NOTICES -> "Switch on Allow notification access."
        Need.QUIET -> "Find Tara and switch on Allow Do Not Disturb."
        Need.SETTINGS -> "Switch on Allow modifying system settings."
        else -> null
    }

    /**
     * Where to tap on this very phone, one step after another. Every maker calls these pages something else, and that is where
     * most people give up.
     */
    fun steps(n: Need): List<String> {
        val m = (Build.MANUFACTURER + " " + Build.BRAND).lowercase(); fun by(vararg b: String) = b.any { it in m }
        return when (n) {
            Need.HANDS -> when {
                by("samsung") -> listOf("Tap Open the switch", "Tap Installed apps, then Tara", "Turn the switch on and tap Allow")
                by("xiaomi", "redmi", "poco") -> listOf("Tap Open the switch", "Tap Downloaded apps, then Tara", "Turn on Use Tara, wait ten seconds and tap OK")
                by("vivo", "iqoo") -> listOf("Tap Open the switch", "Tap Installed services or Downloaded apps, then Tara", "Turn the switch on and tap OK")
                by("oppo", "realme", "oneplus") -> listOf("Tap Open the switch", "Scroll down to Downloaded apps and tap Tara", "Turn on Use Tara and tap Allow")
                else -> listOf("Tap Open the switch", "Tap Tara under Downloaded apps", "Turn on Use Tara and tap Allow")
            } + "You come back here by yourself"
            Need.NOTICES -> listOf("Tap Open the switch", if (Build.VERSION.SDK_INT >= 30) "Turn on Allow notification access" else "Find Tara and turn her on", "Tap Allow, and you come back here")
            Need.STAY -> listOf("Tap Let her stay awake", "Tap Allow") + when {
                by("samsung") -> listOf("If she still falls asleep later: Settings, Battery, Background usage limits, Never sleeping apps, add Tara")
                by("xiaomi", "redmi", "poco") -> listOf("If she still falls asleep later: hold her icon, App info, turn on Autostart and set Battery saver to No restrictions")
                by("vivo", "iqoo") -> listOf("If she still falls asleep later: Settings, Battery, Background power consumption, allow Tara")
                by("oppo", "realme", "oneplus") -> listOf("If she still falls asleep later: App info, Battery usage, Allow background activity and Auto launch")
                else -> emptyList()
            }
            else -> emptyList()
        }
    }

    /** Android 13 and later answer "Restricted setting" the first time, unless an app came from a store. */
    fun unlock(): List<String> = listOf("Tap App info below", if ((Build.MANUFACTURER).lowercase() in setOf("xiaomi", "redmi", "poco")) "Scroll to the end, or tap the three dots at the top" else "Tap the three dots at the top right", "Tap Allow restricted settings and confirm", "Come back and tap Open the switch again")

    private fun runtime(n: Need): String? = when (n) {
        Need.CONTACTS -> Manifest.permission.READ_CONTACTS; Need.CALLS -> Manifest.permission.CALL_PHONE; Need.CALENDAR -> Manifest.permission.READ_CALENDAR; Need.MIC -> Manifest.permission.RECORD_AUDIO; Need.CAMERA -> Manifest.permission.CAMERA; Need.PHOTOS -> if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_IMAGES" else Manifest.permission.READ_EXTERNAL_STORAGE; Need.PLACE -> Manifest.permission.ACCESS_COARSE_LOCATION
        Need.POST -> if (Build.VERSION.SDK_INT >= 33) "android.permission.POST_NOTIFICATIONS" else null; else -> null
    }

    fun has(c: Context, n: Need): Boolean = when (n) {
        Need.SETTINGS -> Settings.System.canWrite(c); Need.QUIET -> c.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted; Need.NOTICES -> Notices.allowed(c); Need.HANDS -> Hands.allowed(c) && !Hands.lost
        Need.POST -> Tara.post.allowed; Need.ALARMS -> Tara.clock.exact; Need.ONLINE -> Tara.store.prefs.value.online; Need.MODEL -> Tara.store.prefs.value.link != null; Need.BLUETOOTH -> true; Need.STAY -> c.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
        else -> runtime(n)?.let { c.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED } ?: true
    }

    /** Android asks about a runtime permission twice at most. After that only its settings page can help. */
    @SuppressLint("BatteryLife")
    fun ask(a: Activity, n: Need) {
        val me = Uri.fromParts("package", a.packageName, null)
        val p = runtime(n)
        if (p != null) {
            val memory = a.getSharedPreferences("asked", Context.MODE_PRIVATE)
            if (memory.getInt(p, 0) >= 1 && !a.shouldShowRequestPermissionRationale(p)) { go(a, if (n == Need.POST) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName) else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me)); return }
            memory.edit().putInt(p, memory.getInt(p, 0) + 1).apply()
            a.requestPermissions(arrayOf(p), 70 + n.ordinal)
            return
        }
        when (n) {
            Need.SETTINGS -> go(a, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, me))
            Need.QUIET -> go(a, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            Need.NOTICES -> { left = android.os.SystemClock.uptimeMillis(); if (Build.VERSION.SDK_INT >= 30) go(a, Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, Notices.name(a).flattenToString())) else go(a, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            Need.HANDS -> {
                left = android.os.SystemClock.uptimeMillis()
                val me2 = ComponentName(a, Hands::class.java).flattenToString()
                // Scrolls Android's long list straight to Tara.
                go(a, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", me2).putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", me2) }))
            }
            Need.ALARMS -> if (Build.VERSION.SDK_INT >= 31) go(a, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, me))
            Need.POST -> go(a, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName))
            Need.ONLINE -> Tara.store.prefs.change { it.copy(online = true) }
            Need.STAY -> go(a, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, me))
            else -> Unit
        }
    }

    /** When she last sent someone to one of Android's switches. */
    private var left = -600_000L
    /** The switch was turned on, so nobody has to find the way back alone. */
    fun back() {
        if (android.os.SystemClock.uptimeMillis() - left > 180_000 || dev.tara.app.phone.Door.showing.value) return
        left = -600_000L
        Tara.scope.launch(kotlinx.coroutines.Dispatchers.Main) { kotlinx.coroutines.delay(450); runCatching { (Hands.live ?: return@launch).startActivity(Intent(Tara.app, dev.tara.app.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) } }
    }

    private fun go(a: Activity, i: Intent) { runCatching { a.startActivity(i) }.onFailure { runCatching { a.startActivity(Intent(Settings.ACTION_SETTINGS)) } } }

    /** Android 13 and later grey out some switches for apps that didn't come from a store, until this is done once. */
    fun restricted(c: Context) = Build.VERSION.SDK_INT >= 33 && runCatching { c.packageManager.getInstallSourceInfo(c.packageName).let { if (Build.VERSION.SDK_INT >= 33) it.packageSource == android.content.pm.PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE || it.packageSource == android.content.pm.PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE else false } }.getOrDefault(false)
    fun appPage(a: Activity) = go(a, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null)))
}
