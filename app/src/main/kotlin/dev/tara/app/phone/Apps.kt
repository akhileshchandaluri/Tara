package dev.tara.app.phone

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import dev.tara.engine.AppName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Every app with an icon on this phone. Yesterday's list is read from disk first, so "open spo…" works
 * from the first frame, and the real list replaces it a moment later.
 */
class Apps(private val context: Context, private val scope: CoroutineScope) {
    private val pm: PackageManager = context.packageManager
    private val cache = File(context.cacheDir, "apps.txt")
    private val state = MutableStateFlow(remembered())
    val list: StateFlow<List<AppName>> get() = state
    /** The browser that opens links here. Null when Android would ask which one. */
    val browser: String? get() = runCatching { pm.resolveActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.takeIf { it != "android" } }.getOrNull()
    private val icons = LruCache<String, ImageBitmap>(160)
    private var job: Job? = null

    init {
        refresh(0)
        context.getSystemService(LauncherApps::class.java)?.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageAdded(p: String, u: UserHandle) = refresh()
            override fun onPackageRemoved(p: String, u: UserHandle) = refresh()
            override fun onPackageChanged(p: String, u: UserHandle) { icons.remove(p); refresh() }
            override fun onPackagesAvailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = refresh()
            override fun onPackagesUnavailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = refresh()
        }, Handler(Looper.getMainLooper()))
    }

    private fun refresh(wait: Long = 400) {
        job?.cancel()
        job = scope.launch {
            delay(wait)
            val now = withContext(Dispatchers.IO) { read().also { l -> if (l.isNotEmpty()) runCatching { cache.writeText(l.joinToString("\n") { "${it.id}\t${it.label}" }) } } }
            if (now.isNotEmpty()) state.value = now
        }
    }

    private fun remembered(): List<AppName> = runCatching { cache.readLines().mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { AppName(it[1], it[0]) } } }.getOrDefault(emptyList())

    private fun read(): List<AppName> = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .asSequence().filter { it.activityInfo.packageName != context.packageName }
        .map { AppName(it.loadLabel(pm).toString().replace(Regex("\\s+"), " ").trim(), it.activityInfo.packageName) }
        .filter { it.label.isNotEmpty() }.distinctBy { it.id }.sortedBy { it.label.lowercase() }.toList()

    fun label(id: String): String = state.value.firstOrNull { it.id == id }?.label ?: runCatching { pm.getApplicationInfo(id, 0).loadLabel(pm).toString() }.getOrDefault(id.substringAfterLast('.'))
    fun installed(id: String) = runCatching { pm.getPackageInfo(id, 0) }.isSuccess
    fun launcher(id: String): Intent? = pm.getLaunchIntentForPackage(id)

    fun ready(id: String): ImageBitmap? = icons[id]
    suspend fun icon(id: String): ImageBitmap? = icons[id] ?: withContext(Dispatchers.IO) {
        runCatching { pm.getApplicationIcon(id).toBitmap(132, 132, Bitmap.Config.ARGB_8888).asImageBitmap() }.getOrNull()?.also { icons.put(id, it) }
    }
}
