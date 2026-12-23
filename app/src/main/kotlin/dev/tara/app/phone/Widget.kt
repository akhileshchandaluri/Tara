package dev.tara.app.phone

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Picture
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import dev.tara.app.AskActivity
import dev.tara.app.MainActivity
import dev.tara.app.R
import dev.tara.app.Tara
import dev.tara.app.ui.StarPainter
import dev.tara.app.ui.StarPose
import java.time.LocalDateTime

/** Tara on the home screen: a line to ask in, a button to talk, and two things that are likely right now. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { for (id in ids) m.updateAppWidget(id, view(c, m.getAppWidgetOptions(id))) }
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) = m.updateAppWidget(id, view(c, o))

    companion object {
        private var star: Bitmap? = null

        /** Most home screens let an app offer its own widget. Android asks the person where it should go. */
        fun canPin(c: Context) = runCatching { AppWidgetManager.getInstance(c).isRequestPinAppWidgetSupported }.getOrDefault(false)
        fun pin(c: Context) { runCatching { AppWidgetManager.getInstance(c).requestPinAppWidget(ComponentName(c, Widget::class.java), Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, view(c, null)) }, null) } }

        /** Brings what the widget and the long-press menu of the icon suggest up to date. */
        fun refresh(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return
            val ids = m.getAppWidgetIds(ComponentName(c, Widget::class.java)); for (id in ids) runCatching { m.updateAppWidget(id, view(c, m.getAppWidgetOptions(id))) }
            runCatching { shortcuts(c) }
        }

        private fun face(): Bitmap = star ?: Picture().let { p ->
            // Drawn by the graphics chip, because her clay only exists there. The copy can travel to another app.
            val n = 168; val k = p.beginRecording(n, n)
            StarPainter().draw(k, n / 2f, n / 2f, n * .40f, StarPose().apply { spread = 45f; open = 1f; mood = .5f }, 0xFFFFB020.toInt(), 0xFFE07A10.toInt(), 0xFF12211C.toInt()); p.endRecording()
            Bitmap.createBitmap(p, n, n, if (Build.VERSION.SDK_INT >= 33) Bitmap.Config.HARDWARE else Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, false)
        }.also { star = it }

        internal fun view(c: Context, o: Bundle?): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.widget); val fixed = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            runCatching { v.setImageViewBitmap(R.id.star, face()) }
            v.setOnClickPendingIntent(R.id.ask, PendingIntent.getActivity(c, 81, Intent(c, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), fixed))
            v.setOnClickPendingIntent(R.id.mic, PendingIntent.getActivity(c, 82, Intent(Intent.ACTION_VOICE_COMMAND).setClass(c, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), fixed))
            // Held upright the larger of the two heights is the real one, on its side the smaller.
            val upright = c.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val high = o?.getInt(if (upright) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)?.takeIf { it > 0 } ?: o?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)?.takeIf { it > 0 } ?: 150
            val roomy = high >= 118
            val ideas = if (roomy) runCatching { Tara.mind.value.suggest.likely(LocalDateTime.now(), 2) }.getOrDefault(emptyList()) else emptyList()
            v.setViewVisibility(R.id.ideas, if (ideas.isEmpty()) View.GONE else View.VISIBLE)
            // The same sky as in the app, near enough for a picture that changes twice an hour.
            val hour = LocalDateTime.now().hour; val dark = hour < 6 || hour >= 19
            v.setInt(R.id.sheet, "setBackgroundResource", if (dark) R.drawable.widget_sky_night else if (hour == 6 || hour >= 17) R.drawable.widget_sky_dusk else R.drawable.widget_sky)
            if (Build.VERSION.SDK_INT >= 31) { val tall = high >= 136; v.setViewVisibility(R.id.kite, if (tall) View.VISIBLE else View.GONE); v.setViewVisibility(R.id.roofs, if (tall) View.VISIBLE else View.GONE) }
            for ((i, id) in listOf(R.id.one, R.id.two).withIndex()) {
                val s = ideas.getOrNull(i); v.setViewVisibility(id, if (s == null) View.GONE else View.VISIBLE)
                // The receiver isn't open to other apps, so only this button can start it.
                if (s != null) { v.setTextViewText(id, s.replaceFirstChar(Char::uppercase)); v.setTextColor(id, if (dark) 0xFFFFFFFF.toInt() else 0xFF0B1E33.toInt()); v.setOnClickPendingIntent(id, PendingIntent.getBroadcast(c, 83 + i, Intent(c, Bell::class.java).setAction(Bell.SAY).putExtra("say", s), fixed)) }
            }
            return v
        }

        /** The routines someone uses most can be started by holding Tara's icon. */
        private fun shortcuts(c: Context) {
            val m = c.getSystemService(ShortcutManager::class.java) ?: return
            val pass = Tara.pass()
            m.dynamicShortcuts = Tara.store.routines.value.routines.filter { !it.takesItem && it.name.isNotBlank() }.sortedByDescending { it.runs }.take(2).mapIndexed { i, r ->
                ShortcutInfo.Builder(c, "r-${r.id}").setShortLabel(r.name.take(24)).setIcon(Icon.createWithResource(c, R.drawable.ic_play)).setRank(i).setIntent(Intent(Intent.ACTION_VIEW).setClass(c, MainActivity::class.java).putExtra("run", r.id).putExtra("pass", pass)).build()
            }
        }
    }
}
