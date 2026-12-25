package dev.tara.app.phone

import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.tara.app.Tara
import dev.tara.app.data.Need
import dev.tara.app.data.Outcome
import dev.tara.app.data.Row
import dev.tara.app.data.Undo
import dev.tara.engine.Act
import dev.tara.engine.InboxOp
import dev.tara.engine.Names
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** One message or alert, in words. Lives in memory only and is never saved or sent anywhere. */
data class Notice(val key: String, val app: String, val id: String, val title: String, val text: String, val at: Long, val chat: Boolean, val canReply: Boolean)

/** Reads notifications on the phone, answers them when asked, and knows what music is playing. */
class Notices : NotificationListenerService() {

    override fun onListenerConnected() { live = this; beat.update { it + 1 }; Tara.sentry.attach(); dev.tara.app.ui.Allow.back() }
    override fun onListenerDisconnected() { if (live === this) live = null; beat.update { it + 1 } }
    override fun onDestroy() { if (live === this) live = null; super.onDestroy() }
    override fun onNotificationRemoved(n: StatusBarNotification?) { beat.update { it + 1 } }
    override fun onNotificationPosted(n: StatusBarNotification?) {
        beat.update { it + 1 }
        val s = n ?: return
        if (s.packageName == packageName || s.isOngoing || s.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        // An app re-posting an old message must not set off a routine again.
        if (System.currentTimeMillis() - s.postTime > 15_000 || s.key == lastKey && text(s) == lastText) { if (dev.tara.app.BuildConfig.DEBUG) android.util.Log.i("Tara", "Passed over a message, ${System.currentTimeMillis() - s.postTime} ms old"); return }
        lastKey = s.key; lastText = text(s)
        Tara.sentry.noticed(s.packageName, title(s))
        if (Tara.store.prefs.value.wary && (s.notification.category in LETTERS || s.notification.extras.containsKey(Notification.EXTRA_MESSAGES) || s.packageName == android.provider.Telephony.Sms.getDefaultSmsPackage(this))) beware(title(s), text(s))
    }

    private val warned = HashMap<String, Long>()
    /** A message that looks like a trick. Judged here on the phone, and said once for every sender and day. */
    private fun beware(from: String, words: String) {
        val now = System.currentTimeMillis(); if (words.length < 24 || now - (warned[from] ?: 0L) < 86_400_000L) return
        val v = dev.tara.engine.Bait.look(words, known = Tara.people.list.value.any { Names.plain(it.name) == Names.plain(from) }); android.util.Log.i("Tara", "A message of ${words.length} letters: ${v?.kind ?: "fine"}"); if (v == null) return
        warned[from] = now; val why = v.why.take(3); Tara.post.beware(from, v.kind, (if (why.size > 1) why.dropLast(1).joinToString(", ") + " and " + why.last() else why.single()).replaceFirstChar(Char::uppercase) + ". " + v.advice)
    }

    private var lastKey = ""
    private var lastText = ""

    companion object {
        private val LETTERS = setOf(Notification.CATEGORY_MESSAGE, Notification.CATEGORY_EMAIL, "sms")
        @Volatile private var live: Notices? = null
        private val beat = MutableStateFlow(0)
        val pulse: StateFlow<Int> get() = beat
        val on get() = live != null

        fun name(c: Context) = ComponentName(c, Notices::class.java)
        fun allowed(c: Context) = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners")?.split(':')?.any { ComponentName.unflattenFromString(it) == name(c) } == true

        /** The session people mean by "the music": whatever is playing, else whatever was last. */
        fun playing(): MediaController? = live?.let { l ->
            runCatching { l.getSystemService(MediaSessionManager::class.java).getActiveSessions(name(l)) }.getOrNull()?.let { s -> s.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: s.firstOrNull { it.metadata != null } }
        }

        private fun title(s: StatusBarNotification) = s.notification.extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString() ?: s.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        private fun text(s: StatusBarNotification) = (s.notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: s.notification.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        private fun answer(s: StatusBarNotification) = s.notification.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }

        private fun raw(): List<StatusBarNotification> = runCatching { live?.activeNotifications?.toList() }.getOrNull().orEmpty().filter { it.packageName != live?.packageName && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }

        fun all(): List<Notice> = raw().filter { !it.isOngoing || it.notification.category == Notification.CATEGORY_MESSAGE }.map { s ->
            Notice(s.key, Tara.apps.label(s.packageName), s.packageName, title(s), text(s), s.postTime, s.notification.category == Notification.CATEGORY_MESSAGE || s.notification.extras.containsKey(Notification.EXTRA_MESSAGES), answer(s) != null)
        }.filter { it.title.isNotBlank() || it.text.isNotBlank() }.sortedByDescending { it.at }.distinctBy { Triple(it.id, it.title, it.text) }

        private fun by(who: String) = all().filter { n -> Names.score(who, n.title) >= .8 || Names.plain(n.title).contains(Names.plain(who)) || Names.score(who, n.app) >= .9 }

        private fun Act.locked() = Outcome(this, dev.tara.app.data.Status.NEEDS, "One thing first", "Tara needs to see your notifications for this", need = Need.NOTICES)

        fun inbox(a: Act.Inbox): Outcome {
            val l = live ?: return a.locked()
            val list = if (a.op == InboxOp.FROM) by(a.who.orEmpty()) else all()
            if (a.op == InboxOp.CLEAR) {
                val n = list.size
                l.cancelAllNotifications()
                return a.done(if (n == 0) "Nothing to clear" else "Cleared $n", if (n == 0) null else if (n == 1) "Notification" else "Notifications")
            }
            val rows = list.take(20).map { n -> Row(n.title.ifBlank { n.app }, n.text.ifBlank { n.app }.take(240), say = null, id = n.at) }
            val from = list.map { it.app }.distinct()
            return when {
                list.isEmpty() -> a.done(if (a.op == InboxOp.FROM) "Nothing from ${a.who}" else "All clear", if (a.op == InboxOp.FROM) "In your current notifications" else "No notifications")
                else -> a.done(if (list.size == 1) "1 notification" else "${list.size} notifications", from.take(3).joinToString(", ") + if (from.size > 3) " and ${from.size - 3} more" else "").copy(rows = rows)
            }
        }

        /** Who a reply would go to, so the person can check before it is sent. */
        fun target(who: String?): Notice? = (if (who == null) all().filter { it.canReply && it.chat }.ifEmpty { all().filter { it.canReply } } else by(who).filter { it.canReply }).firstOrNull()

        suspend fun reply(a: Act.Reply): Outcome {
            val l = live ?: return a.locked()
            val n = target(a.who) ?: return a.no(if (a.who != null) "There's no message from ${a.who} to reply to." else "There's no message to reply to.")
            val s = raw().firstOrNull { it.key == n.key } ?: return a.no("That message is gone.")
            val act = answer(s) ?: return a.no("${n.app} doesn't allow replies from notifications.")
            val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            RemoteInput.addResultsToIntent(act.remoteInputs, fill, Bundle().apply { act.remoteInputs.forEach { putCharSequence(it.resultKey, a.text) } })
            val before = text(s)
            try { act.actionIntent.send(l, 0, fill) } catch (e: Exception) { return a.no("${n.app} did not take the reply.") }
            // A sent reply makes the app update or remove its notification. That is the only proof there is.
            var seen = false
            for (i in 0 until 60) { delay(50); val now = raw().firstOrNull { it.key == n.key }; if (now == null || text(now) != before || now.postTime != s.postTime) { seen = true; break } }
            return if (seen) a.done("Replied to ${n.title}", "“${a.text}”, in ${n.app}") else Outcome(a, dev.tara.app.data.Status.SENT, "Reply sent to ${n.app}", "It hasn't confirmed delivery")
        }

        private val code = Regex("""(?<![\d.,₹$/-])(\d[\d -]{2,8}\d)(?![\d.,/-]*\d)""")
        private val about = Regex("""(?i)\b(otp|code|pin|password|passcode|verification|verify|one[- ]time|कोड|ओटीपी)\b""")

        /** The newest one-time code, looked for only when asked and never kept. */
        fun code(): Pair<String, Notice>? = all().asSequence().mapNotNull { n ->
            val t = "${n.title} ${n.text}"
            if (!about.containsMatchIn(t)) return@mapNotNull null
            val near = about.findAll(t).map { it.range.first }.toList()
            code.findAll(t).filter { m -> m.value.count(Char::isDigit) in 4..8 }.minByOrNull { m -> near.minOf { kotlin.math.abs(it - m.range.first) } }?.let { it.value.filter(Char::isDigit) to n }
        }.firstOrNull()

        fun copyCode(a: Act): Outcome {
            if (!on) return a.locked()
            val (c, n) = code() ?: return a.no("There's no code in your notifications.")
            val was = Tara.phone.clip()
            Tara.phone.copy(c, private = true)
            return a.done(c, "Copied from ${n.title.ifBlank { n.app }}", Undo.Clip(was))
        }
    }
}

fun MediaController.title(): String? = metadata?.let { it.getString(MediaMetadata.METADATA_KEY_TITLE) ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) }?.takeIf { it.isNotBlank() }
fun MediaController.artist(): String? = metadata?.let { it.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) }?.takeIf { it.isNotBlank() }
fun MediaController.position(): Long = playbackState?.let { s -> if (s.state == PlaybackState.STATE_PLAYING) s.position + ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong() else s.position } ?: 0
