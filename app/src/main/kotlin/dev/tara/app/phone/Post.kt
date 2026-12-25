package dev.tara.app.phone

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import dev.tara.app.MainActivity
import dev.tara.app.R
import dev.tara.app.data.Countdown
import dev.tara.app.data.Task
import dev.tara.engine.Say

/** Every notification Tara shows. */
class Post(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    val allowed get() = manager.areNotificationsEnabled() && (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    init {
        val loud = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        manager.createNotificationChannels(listOf(
            NotificationChannel("timers", "Running timers", NotificationManager.IMPORTANCE_LOW).apply { description = "Shows the time left while a timer runs"; setShowBadge(false) },
            NotificationChannel("rings", "Timers and alarms going off", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rings until you stop it"; setBypassDnd(true); enableVibration(true); vibrationPattern = longArrayOf(0, 500, 350, 500, 900)
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), loud); lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_HIGH).apply { description = "What you asked to be reminded of" },
            NotificationChannel("awake", "While Tara listens", NotificationManager.IMPORTANCE_LOW).apply { description = "Shown the whole time she is awake, with a button to pause her"; setShowBadge(false) },
            NotificationChannel("updates", "New versions of Tara", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Tells you once when there is a new version"; setSound(null, null) },
            NotificationChannel("careful", "Messages that look like a trick", NotificationManager.IMPORTANCE_HIGH).apply { description = "Tara checks new messages on the phone and warns you about the usual tricks" },
            NotificationChannel("routines", "Routines", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "What a routine did, and anything it needs you for" },
        ))
    }

    private fun home(say: String? = null): PendingIntent = PendingIntent.getActivity(context, (say ?: "").hashCode(),
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).apply { say?.let { putExtra("say", it) } }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun action(label: String, what: String, id: Long, by: Long = 0, text: String? = null) = Notification.Action.Builder(null as Icon?, label, Bell.intent(context, what, id, by, text)).build()

    private fun base(channel: String) = Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_mark).setColor(0xFFF07C12.toInt()).setShowWhen(true)

    private fun show(id: Int, n: Notification) { if (allowed) runCatching { manager.notify(id, n) } }
    fun clear(id: Int) = manager.cancel(id)

    fun timer(t: Countdown) {
        val b = base("timers").setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_PROGRESS).setContentTitle(t.label ?: "${Say.span(t.total / 1000)} timer").setContentIntent(home("Show timers"))
        if (t.paused) b.setContentText("Paused with ${Say.clock((t.left!! + 999) / 1000)} left").setShowWhen(false).addAction(action("Resume", Bell.RESUME, t.id))
        else b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(t.ends).setContentText("Time left").addAction(action("Pause", Bell.PAUSE, t.id))
        show(slot(t.id), b.addAction(action("Add 1 minute", Bell.MORE, t.id)).addAction(action("Cancel", Bell.STOP, t.id)).build())
    }

    fun ring(t: Countdown) = show(slot(t.id), base("rings").setCategory(Notification.CATEGORY_ALARM).setContentTitle(t.label?.let { "$it: time's up" } ?: "Time's up").setContentText("${Say.span(t.total / 1000)} timer")
        .setContentIntent(home("Show timers")).setFullScreenIntent(home("Show timers"), true).setOngoing(true).addAction(action("Stop", Bell.STOP, t.id)).addAction(action("Add 1 minute", Bell.MORE, t.id)).build().apply { flags = flags or Notification.FLAG_INSISTENT })

    fun remind(t: Task) = show(slot(t.id), base(if (t.ring) "rings" else "reminders").setCategory(if (t.ring) Notification.CATEGORY_ALARM else Notification.CATEGORY_REMINDER).setContentTitle(t.text).setContentText(if (t.ring) "Alarm" else "Reminder")
        .setAutoCancel(true).setContentIntent(home()).addAction(action("Done", Bell.DONE, t.id)).addAction(action("In 10 minutes", Bell.SNOOZE, t.id, 600, t.text)).apply { if (t.ring) { setOngoing(true); setFullScreenIntent(home(), true) } }
        .build().apply { if (t.ring) flags = flags or Notification.FLAG_INSISTENT })

    /** Says what a routine did on its own, or offers the part Android wouldn't let it finish. */
    fun note(id: Int, title: String, text: String, tap: PendingIntent? = null, button: Pair<String, PendingIntent>? = null) = show(id, base("routines").setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
        .setAutoCancel(true).setContentIntent(tap ?: home()).apply { button?.let { addAction(Notification.Action.Builder(null as Icon?, it.first, it.second).build()) } }.build())

    /** Somebody seems to be after the owner's money or a code. */
    fun beware(from: String, kind: String, why: String) = show(slot(from.hashCode().toLong() and 0xffff) + 2_000_000, base("careful").setCategory(Notification.CATEGORY_STATUS).setContentTitle("Careful: ${kind.replaceFirstChar(Char::lowercaseChar)}").setContentText("From ${from.take(30)}. $why").setStyle(Notification.BigTextStyle().bigText("From ${from.take(30)}. $why")).setAutoCancel(true).setContentIntent(home()).build())

    /** There for as long as Tara is awake. Pausing her is one tap from anywhere. */
    fun awake(): Notification = base("awake").setOngoing(true).setShowWhen(false).setContentTitle("Tara is listening").setContentText("Just say what you need. She watches the screen too.").setContentIntent(home())
        .addAction(action("Pause", Bell.SLEEP, 0)).apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }.build()

    /** A newer Tara is there. One tap on this fetches her and puts her in place. */
    fun fresh(n: dev.tara.app.data.News) {
        val go = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("fresh", true).putExtra("pass", dev.tara.app.Tara.pass())
        val tap = PendingIntent.getActivity(context, FRESH, go, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val what = "Tap to update. It takes a few seconds, and she’s back by herself."
        show(FRESH, base("updates").setContentTitle("Tara ${n.name} is ready").setContentText(what).setStyle(Notification.BigTextStyle().bigText((listOf(what) + n.notes.take(4).map { "• $it" }).joinToString("\n")))
            .setAutoCancel(true).setContentIntent(tap).build())
    }

    fun arrived(name: String) = show(FRESH, base("updates").setContentTitle("Tara is up to date").setContentText("You have version $name now. Tap to open her.").setAutoCancel(true).setContentIntent(home()).build())

    companion object { const val AWAKE = 40; const val FRESH = 41 }

    fun slot(id: Long) = (id % 1_000_000).toInt() + 1000
}
