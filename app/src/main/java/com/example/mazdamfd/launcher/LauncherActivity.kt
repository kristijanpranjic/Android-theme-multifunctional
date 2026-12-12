package com.example.mazdamfd.launcher

import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Rect
import android.content.Intent
import android.widget.Toast
import android.content.pm.ResolveInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mazdamfd.GaugeApp
import com.example.mazdamfd.MfdViewModel
import com.example.mazdamfd.Schemes

/**
 * Black / red / white car home screen with the Mazda MFD gauge in the top right panel.
 * Registered with the HOME category: after install, press Home and pick "Mazda MFD Home", then "Always".
 */
class LauncherActivity : ComponentActivity() {
    private val vm: MfdViewModel by viewModels()
    private lateinit var nav: NavApps
    private lateinit var media: MediaWatcher
    private lateinit var dock: DockApps
    /** Screen position of the left panel, measured by the panel itself. */
    private var navBounds: Rect? = null
    private var lastNavOpen = 0L

    override fun onResume() {
        super.onResume()
        media.start()                     // re-checks Notification access after Settings
        // With freeform windows on, put the navigation app back into the left panel whenever Home shows
        window.decorView.postDelayed({ reopenNav() }, 400)
    }
    override fun onDestroy() { super.onDestroy(); media.stop() }

    /**
     * EXIT THEME: switches this home screen off, stops the gauge connection and goes back to the head
     * unit's normal home screen. Pressing Home no longer returns here. To turn the theme back on, open
     * "Car Theme ON" from the app list (ThemeOnActivity).
     */
    private fun exitTheme() {
        vm.disconnect()
        media.stop()
        packageManager.setComponentEnabledSetting(
            ComponentName(this, LauncherActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP,
        )
        // open another home app directly (the head unit's own launcher), else let Android choose
        val other = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .firstOrNull { it.activityInfo.packageName != packageName }
        val home = if (other != null)
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setClassName(other.activityInfo.packageName, other.activityInfo.name)
        else Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        runCatching { startActivity(home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        Toast.makeText(this, "Theme off. Open \"Car Theme ON\" to turn it back on.", Toast.LENGTH_LONG).show()
        finishAndRemoveTask()
    }

    private fun reopenNav() {
        val pkg = nav.chosen ?: return
        val bounds = navBounds ?: return
        if (!nav.freeformEnabled() || System.currentTimeMillis() - lastNavOpen < 3000) return
        lastNavOpen = System.currentTimeMillis()
        nav.openInPanel(pkg, bounds)
    }

    private fun openNav(pkg: String) {
        lastNavOpen = System.currentTimeMillis()
        if (!nav.openInPanel(pkg, navBounds) && !nav.freeformEnabled()) {
            Toast.makeText(this, "Opened full screen. Turn on freeform windows to keep it in the panel (see README).", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Schemes.load(this)
        nav = NavApps(this)
        media = MediaWatcher(applicationContext)
        dock = DockApps(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())          // the theme draws its own status bar
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent {
            val nowPlaying by media.state.collectAsStateWithLifecycle()
            var drawer by remember { mutableStateOf(false) }
            var pickFor by remember { mutableStateOf<DockSlot?>(null) }   // choosing the app for a dock icon

            LauncherScreen(
                onExit = { exitTheme() },
                onDock = { slot ->
                    when {
                        slot == DockSlot.ALL_APPS -> drawer = true
                        !dock.open(slot) -> {          // app not found on this head unit yet: let the user pick it
                            Toast.makeText(this, "Pick your ${slot.label} app (long-press the icon to change it later)", Toast.LENGTH_LONG).show()
                            pickFor = slot
                        }
                    }
                    Unit
                },
                onDockLongPress = { slot -> if (slot != DockSlot.ALL_APPS) pickFor = slot },
                mapsPanel = {
                    NavPanel(nav, onBounds = { navBounds = it; reopenNav() }, onOpen = { openNav(it) })
                },
                gauge = { GaugeApp(vm) },
                music = nowPlaying,
                musicActions = MusicActions(
                    playPause = media::playPause, next = media::next, previous = media::previous,
                    openApp = media::openApp, grantAccess = media::openAccessSettings,
                ),
            )
            if (drawer) {
                BackHandler { drawer = false }
                AppDrawer(title = null, onPick = null, onClose = { drawer = false })
            }
            pickFor?.let { slot ->
                BackHandler { pickFor = null }
                AppDrawer(
                    title = "Choose the app for the ${slot.label} icon",
                    onPick = { pkg -> dock.choose(slot, pkg); pickFor = null; dock.open(slot) },
                    onClose = { pickFor = null },
                )
            }
        }
    }
}

/** The "all apps" menu. With [onPick] set, tapping an app chooses it (for a dock icon) instead of opening it. */
@Composable
private fun AppDrawer(title: String?, onPick: ((String) -> Unit)?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val apps = remember {
        val pm = ctx.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .sortedBy { it.loadLabel(pm).toString().lowercase() }
    }
    LazyVerticalGrid(
        GridCells.Fixed(8),
        Modifier.fillMaxSize().background(Schemes.current.bg.copy(alpha = 0.95f)).clickable(onClick = onClose),
        contentPadding = PaddingValues(32.dp),
    ) {
        if (title != null) item(span = { GridItemSpan(maxLineSpan) }) {
            Text(title, color = CarTheme.Red, fontSize = 20.sp, modifier = Modifier.padding(12.dp))
        }
        items(apps) { app: ResolveInfo ->
            val pm = ctx.packageManager
            Column(
                Modifier.padding(12.dp).clickable {
                    if (onPick != null) { onPick(app.activityInfo.packageName); return@clickable }
                    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(app.activityInfo.packageName, app.activityInfo.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { ctx.startActivity(i) }
                    onClose()
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(app.loadIcon(pm).toBitmap(96, 96).asImageBitmap(), null, Modifier.size(64.dp))
                Text(app.loadLabel(pm).toString(), color = Schemes.current.ink, fontSize = 13.sp,
                    textAlign = TextAlign.Center, maxLines = 2)
            }
        }
    }
}

/**
 * Left panel: the navigation app. Tap to choose Google Maps, Waze or another installed navigation app
 * (remembered); after that a tap opens it inside this panel. Long-press to choose a different app.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NavPanel(nav: NavApps, onBounds: (Rect) -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var version by remember { mutableStateOf(0) }
    val app = remember(version) { nav.chosenApp() }
    var choices by remember { mutableStateOf<List<NavApp>?>(null) }

    fun choose() {
        val list = nav.installed()
        if (list.isEmpty()) Toast.makeText(ctx, "No navigation app found. Install Google Maps or Waze.", Toast.LENGTH_LONG).show()
        else choices = list
    }

    // The app window covers the upper part (the "app area"); the bar at the bottom stays ours, so a
    // 2 second hold there can always change the app, even while the app is showing.
    Column(Modifier.fillMaxSize().background(Schemes.current.bg)) {
        Column(
            Modifier.weight(1f).fillMaxWidth()
                .onGloballyPositioned { c ->
                    val b = c.boundsInWindow()
                    onBounds(Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()))
                }
                .holdToChange(onTap = { val a = app; if (a == null) choose() else onOpen(a.packageName) }, onHold = { choose() }),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (app == null) {
                Text("NAVIGATION", color = Schemes.current.ink, fontSize = 19.sp)
                Text("Tap to choose Google Maps, Waze or another app", color = CarTheme.Muted, fontSize = 13.sp)
            } else {
                val icon = remember(app.packageName) { app.icon.toBitmap(192, 192).asImageBitmap() }
                Image(icon, null, Modifier.size(96.dp))
                Text(app.label, color = Schemes.current.ink, fontSize = 19.sp, modifier = Modifier.padding(top = 10.dp))
                Text(
                    if (nav.freeformEnabled()) "Tap to open it in this panel" else "Tap to open (full screen until freeform windows are on)",
                    color = CarTheme.Muted, fontSize = 13.sp, textAlign = TextAlign.Center,
                )
            }
        }
        // bottom bar: app name + hold hint
        Row(
            Modifier.fillMaxWidth().height(30.dp).background(Schemes.current.bg)
                .holdToChange(onTap = { app?.let { onOpen(it.packageName) } ?: choose() }, onHold = { choose() })
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(app?.label ?: "Navigation", color = Schemes.current.ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text("Hold 2 s to change app", color = CarTheme.Red, fontSize = 12.sp)
        }
    }

    choices?.let { list ->
        Dialog(onDismissRequest = { choices = null }) {
            Column(Modifier.background(Schemes.current.bg).padding(16.dp)) {
                Text("Choose your navigation app", color = Schemes.current.ink, fontSize = 16.sp,
                    modifier = Modifier.padding(bottom = 8.dp))
                for (a in list) {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            choices = null
                            nav.chosen = a.packageName
                            version++
                            onOpen(a.packageName)
                        }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(remember(a.packageName) { a.icon.toBitmap(96, 96).asImageBitmap() }, null, Modifier.size(40.dp))
                        Text(a.label, color = Schemes.current.ink, fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp))
                    }
                }
            }
        }
    }
}

/** Tap, or hold for 2 seconds (a normal long-press is too short for a moving car). */
private fun Modifier.holdToChange(onTap: () -> Unit, onHold: () -> Unit): Modifier = pointerInput(Unit) {
    var held = false
    detectTapGestures(
        onPress = {
            held = false
            if (withTimeoutOrNull(2000) { tryAwaitRelease() } == null) { held = true; onHold() }
        },
        onTap = { if (!held) onTap() },
    )
}

