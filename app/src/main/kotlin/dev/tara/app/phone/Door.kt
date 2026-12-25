package dev.tara.app.phone

import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import dev.tara.app.Tara
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference

/**
 * Opens other apps. Android only allows that while Tara is in front or has screen access, so every opening is
 * checked, and one that Android held back becomes a notification to tap instead of silently going missing.
 */
object Door {
    enum class Went { OPENED, WAITING, NOWHERE }

    private var face: WeakReference<Activity>? = null
    /** True while one of Tara's own screens is in front. */
    val showing = MutableStateFlow(false)
    val activity: Activity? get() = face?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    fun arrived(a: Activity) { face = WeakReference(a); showing.value = true }
    fun left(a: Activity) { if (face?.get() === a) showing.value = false }

    suspend fun open(i: Intent, name: String): Went {
        val from: Context = activity?.takeIf { showing.value } ?: Hands.live ?: activity ?: Tara.app
        val was = showing.value
        if (from !is Activity || i.flags and Intent.FLAG_ACTIVITY_NEW_TASK == 0) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Nobody has asked for the show. Without it an app is there a third of a second earlier.
        val quick = runCatching { android.app.ActivityOptions.makeCustomAnimation(from, 0, 0).toBundle() }.getOrNull()
        try { from.startActivity(i, quick) } catch (e: ActivityNotFoundException) { return Went.NOWHERE } catch (e: SecurityException) { return Went.NOWHERE }
        val target = i.`package` ?: i.component?.packageName
        val seen = withTimeoutOrNull(1600) {
            if (was) { showing.first { !it }; true }
            else if (Hands.live != null) { while (target != null && Hands.live?.front() != target) delay(30); true }
            else { delay(1700); false }
        } ?: false
        if (seen || (was && !showing.value)) return Went.OPENED
        if (was || Hands.live != null) return Went.OPENED // Something came up without covering Tara, such as a chooser.
        // Nothing in front and no screen access: Android has most likely held it back.
        Tara.post.note(7, "Open $name", "Android needs you to tap this one.", PendingIntent.getActivity(Tara.app, i.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        return Went.WAITING
    }

    /** Steps out of the way, so Tara can work on whatever the person was looking at. */
    suspend fun stepAside() {
        val a = activity
        if (a != null && showing.value) {
            if (a is dev.tara.app.AskActivity) a.finish() else a.moveTaskToBack(true)
            withTimeoutOrNull(900) { showing.first { !it } }
            withTimeoutOrNull(900) { while (Hands.live?.front().let { it == null || it == Tara.app.packageName }) delay(24) }
            delay(60)
        }
    }

    fun settings(action: String): Intent = Intent(action)
}
