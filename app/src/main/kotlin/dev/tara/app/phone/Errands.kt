package dev.tara.app.phone

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import dev.tara.app.data.Need
import dev.tara.app.data.Outcome
import dev.tara.app.data.Row
import dev.tara.app.data.Status
import dev.tara.app.data.Undo
import dev.tara.engine.Act
import dev.tara.engine.Channel
import dev.tara.engine.ClockOp
import dev.tara.engine.Moment
import dev.tara.engine.Page
import dev.tara.engine.Say
import dev.tara.engine.Shot
import dev.tara.engine.Site
import dev.tara.engine.Travel
import dev.tara.engine.next
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale

/** Work that finishes in another app. Tara fills everything in, and the last tap stays with the person. */
class Errands(private val context: Context, private val apps: Apps, private val phone: Phone) {
    private val pm = context.packageManager
    private fun can(p: String) = context.checkSelfPermission(p) == PERMISSION_GRANTED
    private fun works(i: Intent) = i.resolveActivity(pm) != null
    /** Opens the results for [query] right inside app [id], if it knows its own addresses. */
    suspend fun inside(id: String, site: dev.tara.engine.Site, query: String): Boolean {
        val i = view(site.link(query)).setPackage(id); if (!apps.installed(id) || !works(i)) return false
        return Door.open(i, site.label) == Door.Went.OPENED
    }

    private fun view(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url))

    private suspend fun Act.go(i: Intent, name: String, big: String, small: String, proven: Boolean = false, none: String = "No app on this phone can do that."): Outcome = when (Door.open(i, name)) {
        Door.Went.OPENED -> Outcome(this, if (proven) Status.DONE else Status.SENT, big, small)
        Door.Went.WAITING -> Outcome(this, Status.SENT, big, "Android held it back. Tap the notification to open it.")
        Door.Went.NOWHERE -> no(none)
    }

    // ---- Apps ----

    suspend fun open(a: Act.Open): Outcome {
        val id = a.id ?: apps.list.value.firstOrNull { it.label.equals(a.app, true) }?.id ?: return a.no("${a.app} isn't on this phone.")
        val i = apps.launcher(id) ?: return a.no("${a.app} can't be opened directly.")
        return a.go(i, a.app, a.app, "Opened", proven = true)
    }

    suspend fun info(a: Act.AppInfo) = a.go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.id ?: "", null)), a.app, "${a.app} info", "Opened", proven = true)
    suspend fun uninstall(a: Act.Uninstall) = a.go(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.id ?: "", null)), a.app, "Uninstall ${a.app}", "Android is asking you to confirm")

    /** The app a site belongs to, where its addresses are known to open inside it. */
    fun home(site: dev.tara.engine.Site): String? = when (site) { Site.YOUTUBE -> "com.google.android.youtube"; Site.SPOTIFY -> "com.spotify.music"; Site.YT_MUSIC -> "com.google.android.apps.youtube.music"; Site.MAPS -> "com.google.android.apps.maps"; Site.PLAY_STORE -> "com.android.vending"; Site.SWIGGY -> "in.swiggy.android"; Site.AMAZON -> "in.amazon.mShop.android.shopping"; Site.FLIPKART -> "com.flipkart.android"; Site.MYNTRA -> "com.myntra.android"; else -> null }

    suspend fun search(a: Act.Search): Outcome {
        val url = a.site.link(a.query)
        val id = home(a.site)
        val i = view(url).apply { if (id != null && apps.installed(id) && works(Intent(this).setPackage(id))) setPackage(id) }
        return a.go(i, a.site.label, a.query, "Searching ${a.site.label}", none = "This phone has no browser to search with.")
    }

    /** [within] is the browser it is to open in, when somebody has named one. */
    suspend fun link(a: Act.Link, within: String? = null): Outcome {
        val u = Uri.parse(a.url)
        if (u.scheme !in setOf("http", "https")) return a.no("Tara only opens web links.")
        return a.go(view(a.url).apply { if (within != null && apps.installed(within)) setPackage(within) }, Say.host(a.url), Say.host(a.url), "Opened in your browser")
    }

    suspend fun settings(a: Act.Settings): Outcome {
        val app = Uri.fromParts("package", context.packageName, null)
        // Two pages that belong to an app and not to the settings.
        if (a.page == Page.CALLS) return a.go(Intent(Intent.ACTION_VIEW).setType(android.provider.CallLog.Calls.CONTENT_TYPE), "Phone", "Recent calls", "Opened", none = "There's no phone app here.")
        if (a.page == Page.APP_UPDATES) return a.go(Intent("com.google.android.finsky.VIEW_MY_DOWNLOADS").setPackage("com.android.vending"), "Play Store", "App updates", "Tap “Update all” there", none = "There's no Play Store on this phone.")
        val s = when (a.page) {
            Page.MAIN -> Settings.ACTION_SETTINGS; Page.INTERNET -> Settings.ACTION_WIRELESS_SETTINGS; Page.WIFI -> Settings.ACTION_WIFI_SETTINGS; Page.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS; Page.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
            Page.SOUND -> Settings.ACTION_SOUND_SETTINGS; Page.BATTERY -> Intent.ACTION_POWER_USAGE_SUMMARY; Page.STORAGE -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS; Page.APPS -> Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS; Page.LOCATION -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            Page.SECURITY -> Settings.ACTION_SECURITY_SETTINGS; Page.PRIVACY -> Settings.ACTION_PRIVACY_SETTINGS; Page.ACCESSIBILITY -> Settings.ACTION_ACCESSIBILITY_SETTINGS; Page.LANGUAGE -> Settings.ACTION_LOCALE_SETTINGS; Page.DATE -> Settings.ACTION_DATE_SETTINGS
            Page.ABOUT -> Settings.ACTION_DEVICE_INFO_SETTINGS; Page.DEVELOPER -> Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS; Page.NOTIFICATIONS -> "android.settings.NOTIFICATION_SETTINGS"; Page.KEYBOARD -> Settings.ACTION_INPUT_METHOD_SETTINGS; Page.DATA -> Settings.ACTION_DATA_USAGE_SETTINGS
            Page.HOTSPOT -> "android.settings.TETHER_SETTINGS"; Page.NFC -> Settings.ACTION_NFC_SETTINGS; Page.VPN -> Settings.ACTION_VPN_SETTINGS; Page.WALLPAPER -> Intent.ACTION_SET_WALLPAPER; Page.ACCOUNTS -> Settings.ACTION_SYNC_SETTINGS; Page.PRINT -> Settings.ACTION_PRINT_SETTINGS
            Page.CAST -> Settings.ACTION_CAST_SETTINGS; Page.DEFAULT_APPS -> Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS; Page.AIRPLANE -> Settings.ACTION_AIRPLANE_MODE_SETTINGS; Page.BATTERY_SAVER -> Settings.ACTION_BATTERY_SAVER_SETTINGS; Page.DO_NOT_DISTURB -> "android.settings.ZEN_MODE_SETTINGS"; Page.UPDATE -> "android.settings.SYSTEM_UPDATE_SETTINGS"; Page.CALLS, Page.APP_UPDATES -> Settings.ACTION_SETTINGS
        }
        val i = Intent(s).takeIf { works(it) }
        return if (i != null) a.go(i, a.page.label, a.page.label, "Opened", proven = true) else a.go(Intent(Settings.ACTION_SETTINGS, null), "Settings", "Settings", "This phone keeps ${a.page.label.lowercase()} somewhere else")
    }

    suspend fun camera(a: Act.Camera): Outcome {
        val i = Intent(if (a.shot == Shot.VIDEO) MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            if (a.shot == Shot.SELFIE) { putExtra("android.intent.extras.CAMERA_FACING", 1); putExtra("android.intent.extras.LENS_FACING_FRONT", 1); putExtra("android.intent.extra.USE_FRONT_CAMERA", true) }
        }
        return a.go(i, "Camera", when (a.shot) { Shot.PHOTO -> "Camera"; Shot.SELFIE -> "Selfie"; Shot.VIDEO -> "Video"; Shot.SCAN -> "Scan" }, if (a.shot == Shot.SCAN) "Point the camera at the code" else "Opened", none = "There's no camera app.")
    }

    // ---- Music ----

    suspend fun play(a: Act.Play): Outcome {
        val id = when (a.site) { Site.SPOTIFY -> "com.spotify.music"; Site.YT_MUSIC -> "com.google.android.apps.youtube.music"; Site.YOUTUBE -> "com.google.android.youtube"; else -> null }
        val shown = "Play ${a.query.replace(Regex("(?i)^(a |the |some )?(video|videos|clip) (about|of|on) "), "")}"
        if (a.site == Site.YOUTUBE) {
            val o = a.go(view(Site.YOUTUBE.link(a.query)).apply { if (apps.installed(id!!)) setPackage(id) }, "YouTube", shown, "Results are open in YouTube")
            // "Play" means play. The first video in the list starts by itself, if Tara may use the screen.
            val h = Hands.live ?: return o
            if (o.status != Status.SENT || !apps.installed(id!!)) return o
            val name = h.first(id) ?: return if (h.look()?.scene?.words.orEmpty().any { Regex("(?i)update (your|the|this) app|update required|needs? an update").containsMatchIn(it) }) a.no("YouTube wants to be updated before it plays anything.") else o
            return o.copy(status = if (withTimeoutOrNull(7000) { while (!phone.sounding) delay(120); true } == true) Status.DONE else Status.SENT, big = name, small = "The first video for “${a.query}”")
        }
        val from = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*").putExtra(SearchManager.QUERY, a.query)
        val direct = listOfNotNull(id, "com.spotify.music".takeIf { id == null }, "com.google.android.apps.youtube.music".takeIf { id == null }).firstOrNull { apps.installed(it) && works(Intent(from).setPackage(it)) }
        val i = if (direct != null) Intent(from).setPackage(direct) else if (id == null && works(from)) from else null
        if (i != null) {
            val o = a.go(i, a.site?.label ?: "your music app", shown, "In ${direct?.let(apps::label) ?: "your music app"}")
            if (o.status == Status.SENT && withTimeoutOrNull(4000) { while (!phone.sounding) delay(80); true } == true) return o.copy(status = Status.DONE, small = "Playing in ${direct?.let(apps::label) ?: "your music app"}")
            return o
        }
        val site = a.site ?: Site.YT_MUSIC
        return a.go(view(site.link(a.query)), site.label, shown, "Results are open in ${site.label}")
    }

    // ---- People ----

    val region: String by lazy { context.getSystemService(TelephonyManager::class.java).let { t -> listOf(t.simCountryIso, t.networkCountryIso, Locale.getDefault().country, "IN").first { !it.isNullOrBlank() }.uppercase() } }
    /** Just the country, so answers use the right money, laws and emergency numbers. */
    val country: String? get() = java.util.Locale("", region).getDisplayCountry(java.util.Locale.ENGLISH).ifBlank { null }
    fun world(number: String) = (PhoneNumberUtils.formatNumberToE164(number, region) ?: number).filter { it.isDigit() }
    val callsDirectly get() = can(Manifest.permission.CALL_PHONE)

    suspend fun call(a: Act.Call, name: String, number: String): Outcome {
        val tel = Uri.fromParts("tel", number, null)
        if (!callsDirectly) return a.go(Intent(Intent.ACTION_DIAL, tel), "Phone", "Call $name", "Press the call button to start", none = "This device can't make calls.")
        val i = Intent(Intent.ACTION_CALL, tel).apply {
            if (a.speaker) putExtra(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
            if (a.video) putExtra(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL)
        }
        val o = a.go(i, "Phone", "Calling $name", number, none = "This device can't make calls.")
        val audio = context.getSystemService(AudioManager::class.java)
        val live = o.status == Status.SENT && withTimeoutOrNull(3500) { while (audio.mode != AudioManager.MODE_IN_CALL && audio.mode != AudioManager.MODE_IN_COMMUNICATION) delay(60); true } == true
        return if (live) o.copy(status = Status.DONE) else o
    }

    /** The app a message goes through. */
    fun messenger(via: Channel): String? = when (via) {
        Channel.SMS -> runCatching { android.provider.Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
        Channel.WHATSAPP -> listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull(apps::installed)
        Channel.TELEGRAM -> "org.telegram.messenger"; Channel.SIGNAL -> "org.thoughtcrime.securesms"
    }

    suspend fun message(a: Act.Message, name: String?, number: String?): Outcome {
        val text = a.text.orEmpty()
        val big = if (name != null) "${if (a.via == Channel.SMS) "Text" else a.via.label} $name" else a.via.label
        val end = if (text.isEmpty()) "The chat is open" else "It's typed in. Press send when you're ready."
        val q = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        return when (a.via) {
            Channel.SMS -> a.go(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number.orEmpty())}")).putExtra("sms_body", text), "Messages", big, end, none = "There's no messages app.").let { o ->
                // An older draft can still be in the box, and saying otherwise would send the wrong words.
                val h = Hands.live; if (h != null && o.status == Status.SENT) runCatching { android.provider.Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()?.let { h.comes(it, 7000) }
                if (o.status != Status.SENT || text.isEmpty() || h == null) o
                else if (h.holds(text) == true || h.closely { h.rewrite(a, text) } && h.holds(text) == true) o
                else o.copy(small = "Messages is open. Check the words, then press send.")
            }
            Channel.WHATSAPP -> {
                val id = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull(apps::installed) ?: return a.no("WhatsApp isn't on this phone.")
                val i = if (number != null) view("https://wa.me/${world(number)}?text=$q").setPackage(id) else Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(id)
                a.go(i, "WhatsApp", big, if (number == null) "Choose who gets it" else end)
            }
            Channel.TELEGRAM, Channel.SIGNAL -> {
                val id = if (a.via == Channel.TELEGRAM) "org.telegram.messenger" else "org.thoughtcrime.securesms"
                if (!apps.installed(id)) return a.no("${a.via.label} isn't on this phone.")
                // Neither app takes a phone number and a draft together, so the draft goes to the clipboard.
                if (number == null) return a.go(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(id), a.via.label, big, "Choose who gets it")
                if (text.isNotEmpty()) phone.copy(text)
                a.go(view(if (a.via == Channel.TELEGRAM) "https://t.me/+${world(number)}" else "https://signal.me/#p/+${world(number)}").setPackage(id), a.via.label, big, if (text.isEmpty()) end else "Your text is copied. Paste it and press send.")
            }
        }
    }

    suspend fun mail(a: Act.Mail, address: String?): Outcome {
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(address.orEmpty(), "@")}")).putExtra(Intent.EXTRA_SUBJECT, a.subject).putExtra(Intent.EXTRA_TEXT, a.body)
        return a.go(i, "Email", if (a.who != null) "Email ${a.who}" else "New email", "The draft is ready to send", none = "There's no email app.")
    }

    suspend fun share(a: Act.Share) = a.go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, a.text), null), "Share", "Share", "Choose where it goes")

    // ---- Places ----

    suspend fun directions(a: Act.Directions): Outcome {
        val how = when (a.by) { Travel.WALK -> "walking"; Travel.TRANSIT -> "transit"; Travel.BIKE -> "bicycling"; Travel.DRIVE -> "driving"; Travel.ANY -> null }
        val url = "https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(a.to)}" + (how?.let { "&travelmode=$it" } ?: "")
        val maps = "com.google.android.apps.maps".takeIf(apps::installed)
        val i = view(url).apply { maps?.let { setPackage(it) } }
        return if (works(i)) a.go(i, "Maps", "Go to ${a.to}", "Directions are open in Maps") else a.go(view("geo:0,0?q=${Uri.encode(a.to)}"), "Maps", "Go to ${a.to}", "Open in your maps app", none = "There's no maps app.")
    }

    suspend fun place(a: Act.Place): Outcome {
        val i = view("geo:0,0?q=${Uri.encode(a.query)}")
        return a.go(if (works(i)) i else view(Site.MAPS.link(a.query)), "Maps", a.query.replaceFirstChar(Char::uppercase), "Open in Maps", none = "There's no maps app.")
    }

    suspend fun translate(a: Act.Translate): Outcome = a.go(view("https://translate.google.com/?sl=auto&tl=${a.to}&text=${URLEncoder.encode(a.text, "UTF-8").replace("+", "%20")}&op=translate"), "Translate", a.text, "Into ${Say.language(a.to)}, in Google Translate")
    suspend fun lookUp(a: Act, query: String, big: String): Outcome = a.go(view(Site.WEB.link(query)), "Google", big, "Google has the answer open")

    // ---- Clock and calendar ----

    /** A wrong alarm that is still on, because it may have been there before. The next one says so. */
    var stays: Act.Alarm? = null
    suspend fun alarm(a: Act.Alarm): Outcome = set(a).let { o -> val s = stays; stays = null; if (s == null || s.hour == a.hour && s.minute == a.minute) o else o.copy(small = "Alarm on. The one for ${Say.time(LocalTime.of(s.hour, s.minute))} may still be on too, so have a look in your clock app.") }
    private suspend fun set(a: Act.Alarm): Outcome {
        val i = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, a.hour).putExtra(AlarmClock.EXTRA_MINUTES, a.minute).putExtra(AlarmClock.EXTRA_SKIP_UI, true).apply {
            a.label?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            if (a.days.isNotEmpty()) putExtra(AlarmClock.EXTRA_DAYS, ArrayList(a.days.map { if (it == 7) Calendar.SUNDAY else it + 1 }))
        }
        val now = LocalDateTime.now()
        val at = Moment(time = "%02d:%02d".format(a.hour, a.minute), days = a.days).next(now)
        val big = Say.time(LocalTime.of(a.hour, a.minute))
        val on = if (a.days.isEmpty()) Say.day(at.toLocalDate(), now.toLocalDate()) else Say.days(a.days)
        val before = phone.nextAlarm()
        try { (Door.activity ?: Hands.live ?: context).startActivity(if (Door.activity == null) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else i) } catch (e: Exception) { return a.no("There's no clock app that takes alarms.") }
        // Android only tells apps about the next alarm, so that is the one Tara can check.
        val seen = withTimeoutOrNull(2500) { while (phone.nextAlarm() != at) { if (before != null && before.isBefore(at)) return@withTimeoutOrNull false; delay(40) }; true } == true
        // Only an alarm that certainly wasn't there before may be switched off again. Nobody should miss their own.
        return if (seen || before == at) a.done(big, "Alarm $on" + (a.label?.let { ", $it" } ?: ""), if (seen && before != at && a.days.isEmpty()) Undo.DropAlarm(a.hour, a.minute) else null) else Outcome(a, Status.SENT, big, if (before != null) "Alarm $on, in your clock app. Your next one is still ${Say.time(before.toLocalTime())}." else "Alarm $on, sent to your clock app")
    }

    /** Switches off the alarm for this time. Returns whether it is gone. */
    suspend fun silence(u: Undo.DropAlarm): Boolean {
        val i = Intent(AlarmClock.ACTION_DISMISS_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME).putExtra(AlarmClock.EXTRA_HOUR, u.hour).putExtra(AlarmClock.EXTRA_MINUTES, u.minute).putExtra(AlarmClock.EXTRA_IS_PM, u.hour >= 12)
        try { (Door.activity ?: Hands.live ?: context).startActivity(if (Door.activity == null) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else i) } catch (e: Exception) { return false }
        return withTimeoutOrNull(2500) { while (phone.nextAlarm()?.let { it.hour == u.hour && it.minute == u.minute } == true) delay(40); true } == true
    }

    suspend fun alarms(a: Act.Alarms): Outcome {
        val i = Intent(when (a.op) { ClockOp.SNOOZE -> AlarmClock.ACTION_SNOOZE_ALARM; ClockOp.STOP -> AlarmClock.ACTION_DISMISS_ALARM; else -> AlarmClock.ACTION_SHOW_ALARMS })
        return a.go(i, "Clock", when (a.op) { ClockOp.SNOOZE -> "Snooze"; ClockOp.STOP -> "Stop the alarm"; else -> "Your alarms" }, "Sent to your clock app", none = "There's no clock app that takes alarms.")
    }

    suspend fun event(a: Act.Event): Outcome {
        val now = LocalDateTime.now()
        val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, a.title).apply {
            a.place?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
            a.at?.let { m ->
                val start = m.next(now).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                if (m.time == null && m.inSeconds == null) putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start); putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 3_600_000)
            }
        }
        return a.go(i, "Calendar", a.title, listOfNotNull(a.at?.let { Say.moment(it, now).replaceFirstChar(Char::uppercase) }, "Press save in your calendar").joinToString(". "), none = "There's no calendar app.")
    }

    /** Writes all of [l] into the calendar, after somebody has seen the list and said yes. Returns their numbers, so they can be taken back. */
    suspend fun enter(l: List<dev.tara.engine.Leaflet.Item>, title: (dev.tara.engine.Leaflet.Item) -> String): List<Long>? = withContext(Dispatchers.IO) {
        val c = context.contentResolver; val zone = ZoneId.systemDefault(); val k = CalendarContract.Calendars.CONTENT_URI
        fun mine(): Long? = runCatching { c.query(k, arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL), "${CalendarContract.Calendars.VISIBLE} = 1", null, null)?.use { q -> val all = ArrayList<Triple<Long, Int, Int>>(); while (q.moveToNext()) all += Triple(q.getLong(0), q.getInt(1), q.getInt(2)); all.filter { it.third >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR }.maxByOrNull { it.second }?.first } }.getOrNull()
        // A phone without any account has no calendar yet. Then it gets one that stays on it.
        fun local(): Long? = runCatching {
            val u = k.buildUpon().appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true").appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, "Tara").appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL).build()
            c.insert(u, android.content.ContentValues().apply { put(CalendarContract.Calendars.ACCOUNT_NAME, "Tara"); put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL); put(CalendarContract.Calendars.NAME, "Tara"); put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, "Tara"); put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFFFFB01F.toInt()); put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER); put(CalendarContract.Calendars.OWNER_ACCOUNT, "Tara"); put(CalendarContract.Calendars.VISIBLE, 1); put(CalendarContract.Calendars.SYNC_EVENTS, 1) })?.lastPathSegment?.toLong()
        }.getOrNull()
        val at = mine() ?: local() ?: return@withContext null
        l.mapNotNull { i ->
            val d = i.date ?: return@mapNotNull null; val day = i.time == null
            val from = if (day) d.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli() else d.atTime(i.time).atZone(zone).toInstant().toEpochMilli()
            val to = if (day) from + 86_400_000 else i.until?.takeIf { it.isAfter(i.time) }?.let { d.atTime(it).atZone(zone).toInstant().toEpochMilli() } ?: (from + 3_600_000)
            runCatching { c.insert(CalendarContract.Events.CONTENT_URI, android.content.ContentValues().apply { put(CalendarContract.Events.CALENDAR_ID, at); put(CalendarContract.Events.TITLE, title(i)); i.place?.let { put(CalendarContract.Events.EVENT_LOCATION, it) }; put(CalendarContract.Events.DTSTART, from); put(CalendarContract.Events.DTEND, to); put(CalendarContract.Events.ALL_DAY, if (day) 1 else 0); put(CalendarContract.Events.EVENT_TIMEZONE, if (day) "UTC" else zone.id) })?.lastPathSegment?.toLong() }.getOrNull()
        }.ifEmpty { null }
    }
    suspend fun strike(ids: List<Long>): Boolean = withContext(Dispatchers.IO) { ids.count { runCatching { context.contentResolver.delete(android.content.ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, it), null, null) }.getOrDefault(0) > 0 } == ids.size }

    suspend fun agenda(a: Act.Agenda): Outcome {
        if (!can(Manifest.permission.READ_CALENDAR)) return a.needs(Need.CALENDAR, "Tara reads your calendar on the phone and nowhere else")
        val day = LocalDate.now().plusDays(a.inDays.toLong())
        val zone = ZoneId.systemDefault()
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = withContext(Dispatchers.IO) {
            val out = ArrayList<Pair<Long, Row>>()
            CalendarContract.Instances.query(context.contentResolver, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION), from, to - 1)?.use { c ->
                while (c.moveToNext()) {
                    val all = c.getInt(3) == 1
                    val b = Clockwork.local(c.getLong(1)); val e = Clockwork.local(c.getLong(2))
                    val time = if (all) "All day" else "${Say.time(b.toLocalTime())} to ${Say.time(e.toLocalTime())}"
                    out += (if (all) 0L else c.getLong(1)) to Row(c.getString(0)?.ifBlank { null } ?: "Untitled event", listOfNotNull(time, c.getString(4)?.ifBlank { null }).joinToString(", "))
                }
            }
            out.sortedBy { it.first }.map { it.second }.distinct()
        }
        val name = Say.day(day, LocalDate.now()).replaceFirstChar(Char::uppercase)
        return a.done(if (rows.isEmpty()) "Nothing planned" else if (rows.size == 1) "1 event" else "${rows.size} events", name).copy(rows = rows)
    }
}
