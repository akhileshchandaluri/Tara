package dev.tara.app

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tara.app.data.Look
import dev.tara.app.data.Need
import dev.tara.app.phone.Door
import dev.tara.app.phone.Hands
import dev.tara.app.ui.AboutView
import dev.tara.app.ui.Allow
import dev.tara.app.ui.ConnectView
import dev.tara.app.ui.Desk
import dev.tara.app.ui.DeskView
import dev.tara.app.ui.Diary
import dev.tara.app.ui.Editor
import dev.tara.app.ui.HelpView
import dev.tara.app.ui.HelloView
import dev.tara.app.ui.Ledger
import dev.tara.app.ui.LocalStill
import dev.tara.app.ui.Routines
import dev.tara.app.ui.Settings as SettingsRoom
import dev.tara.app.ui.Tab
import dev.tara.app.ui.Tabs
import dev.tara.app.ui.Feedback
import dev.tara.app.ui.FreshView
import dev.tara.app.ui.TaraTheme
import dev.tara.engine.Routine

/** What both of Tara's windows share: knowing they are in front, and finishing a request once permission arrives. */
abstract class Front : ComponentActivity() {
    val desk = Desk()

    override fun onResume() {
        super.onResume()
        Door.arrived(this)
        Tara.people.refresh()
        Hands.live?.buddy?.refresh()
        Tara.phone.tick(); Tara.hear(); Tara.fresh(dev.tara.app.phone.Updater.SOON); dev.tara.app.phone.Widget.refresh(this)
        // Coming back from Android's settings with the switch now on: carry on without being asked again.
        Tara.runner.live.value?.takeIf { !it.busy }?.need?.let { if (it != Need.MODEL && it != Need.POST && Allow.has(this, it)) Tara.runner.resume() }
    }

    override fun onPause() { super.onPause(); Door.left(this); Hands.live?.buddy?.refresh() }

    override fun onRequestPermissionsResult(code: Int, asked: Array<out String>, given: IntArray, device: Int) {
        super.onRequestPermissionsResult(code, asked, given, device)
        Tara.people.refresh()
        val need = Need.entries.getOrNull(code - 70) ?: return
        if (Allow.has(this, need) && need == Need.MIC) desk.listen {}
    }
}

class MainActivity : Front() {
    private var said by mutableStateOf<String?>(null)
    private var link by mutableStateOf(false)

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        enableEdgeToEdge()
        if (saved == null) hear(intent)
        setContent { Shell { App(desk, said, link, { link = false }) { said = null } } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); hear(intent) }

    /** Words that came from one of Tara's own notifications. They are filled in, never run unseen. */
    private fun hear(i: Intent?) { i?.getStringExtra("say")?.takeIf { it.length < 400 }?.let { said = it }; i?.removeExtra("say"); if (i?.getBooleanExtra("connect", false) == true) { link = true; i.removeExtra("connect") }
        if (i?.getBooleanExtra("fresh", false) == true) { Tara.wanted.value = Wanted.FRESH; if (i.getStringExtra("pass") == Tara.pass()) Tara.updater.update(); i.removeExtra("fresh") }
        // Only shortcuts Tara made herself know the pass.
        i?.getStringExtra("run")?.let { r -> if (i.getStringExtra("pass") == Tara.store.prefs.value.pass && Tara.store.prefs.value.pass.isNotEmpty()) Tara.store.routine(r)?.let { Tara.runner.begin(it.name, listOf(dev.tara.engine.Act.Run(it.id))) }; i.removeExtra("run") } }
}

/** Keeps Android's clock and battery readable on whatever colour is behind them right now. */
@Composable
fun Bars(dark: Boolean) {
    val window = (LocalContext.current as? android.app.Activity)?.window ?: return
    SideEffect { WindowCompat.getInsetsController(window, window.decorView).let { it.isAppearanceLightStatusBars = !dark } }
}
@Composable
fun Feet(dark: Boolean) {
    val window = (LocalContext.current as? android.app.Activity)?.window ?: return
    SideEffect { WindowCompat.getInsetsController(window, window.decorView).let { it.isAppearanceLightNavigationBars = !dark } }
}

@Composable
fun Shell(content: @Composable () -> Unit) {
    val prefs by Tara.store.prefs.flow.collectAsStateWithLifecycle()
    val c = LocalContext.current
    val still = prefs.calm || remember { Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val dark = when (prefs.look) { Look.SYSTEM -> isSystemInDarkTheme(); Look.DARK -> true; Look.LIGHT -> false }
    CompositionLocalProvider(LocalStill provides still, dev.tara.app.ui.LocalHeaven provides dev.tara.app.ui.rememberHeaven(prefs.look)) { TaraTheme(dark, content) }
}

@Composable
private fun App(desk: Desk, said: String?, link: Boolean, linked: () -> Unit, taken: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    LaunchedEffect(said) { said?.let { tab = Tab.HOME; desk.put(it); taken() } }
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    var draft by remember { mutableStateOf<Routine?>(null) }
    LaunchedEffect(link) { if (link) { page = Page.CONNECT; linked() } }
    val runner = Tara.runner
    val made by runner.made.collectAsStateWithLifecycle()
    val help by runner.help.collectAsStateWithLifecycle()
    var helped by rememberSaveable { mutableIntStateOf(help) }
    LaunchedEffect(help) { if (help != helped) { helped = help; page = Page.HELP } }
    val home = { page = null; tab = Tab.HOME }
    val wanted by Tara.wanted.collectAsStateWithLifecycle(); val fresh by Tara.store.fresh.flow.collectAsStateWithLifecycle()
    LaunchedEffect(wanted) { when (wanted) { Wanted.FRESH -> page = Page.FRESH; Wanted.FEEDBACK -> { page = null; tab = Tab.FEEDBACK }; null -> Unit }; Tara.wanted.value = null }
    // She has just been replaced by a newer version, and says so.
    LaunchedEffect(fresh.arrived) { if (fresh.arrived) page = Page.FRESH }
    val prefs by Tara.store.prefs.flow.collectAsStateWithLifecycle(); val met = prefs.met
    BackHandler(tab != Tab.HOME) { tab = Tab.HOME }

    val foot: @Composable (Color) -> Unit = { ink -> Tabs(tab, ink) { tab = it; runner.dropped.value = null } }
    val editing = draft ?: made
    when {
        !met -> HelloView(prefs) { Tara.store.prefs.change { it.copy(met = true) } }
        editing != null -> Editor(editing) { draft = null; runner.made.value = null }
        page == Page.CONNECT -> ConnectView({ page = null }) { home(); if (runner.live.value?.need == Need.MODEL) runner.resume() }
        page == Page.LEDGER -> Ledger { page = null }
        page == Page.NUMBERS -> dev.tara.app.ui.NumbersView { page = null }
        page == Page.HELP -> HelpView({ page = null }) { s -> home(); desk.put(s) }
        page == Page.ABOUT -> AboutView({ page = null }, { page = Page.FRESH }) { page = null; tab = Tab.FEEDBACK }
        page == Page.FRESH -> FreshView { page = null }
        tab == Tab.ROUTINES -> Routines({ draft = it }, home, foot)
        tab == Tab.ACTIVITY -> Diary(desk, home, { page = Page.NUMBERS }, foot)
        tab == Tab.FEEDBACK -> Feedback(foot)
        tab == Tab.SETTINGS -> SettingsRoom({ page = Page.CONNECT }, { page = Page.LEDGER }, { page = Page.ABOUT }, foot)
        else -> DeskView(desk, false, { page = Page.CONNECT }, { tab = Tab.ACTIVITY }, foot)
    }
}

private enum class Page { CONNECT, LEDGER, HELP, ABOUT, FRESH, NUMBERS }
