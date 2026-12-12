package com.example.mazdamfd.launcher

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.mazdamfd.R
import com.example.mazdamfd.Schemes
import com.example.mazdamfd.ThemeScheme

/** Theme colours, same as the HTML mockup. */
object CarTheme {
    /** Theme accent: the blue of the radio's dot-matrix display (was red; name kept). */
    val Red: Color get() = Schemes.current.accent
    val RedGlow: Color get() = Schemes.current.accent.copy(alpha = 0.55f)
    val White = Color.White
    val Muted = Color(0xFFB9B9B9)
}

/** Callbacks of the music panel. Each returns false if no music app took the command. */
class MusicActions(
    val playPause: () -> Boolean,
    val next: () -> Boolean,
    val previous: () -> Boolean,
    val openApp: () -> Unit,
    val grantAccess: () -> Unit,
)

/**
 * The 1280x720 home screen. Artwork comes from two images rendered from the mockup:
 *  - theme_bg: starfield, panels, skyline, music panel frame
 *  - theme_icons: dock + nav icons on transparent background
 * Live content and touch targets are layered on top in 1280x720 design pixels,
 * scaled to whatever the screen really is.
 *
 * @param mapsPanel Left panel (484 x 540 design px): the navigation app panel (NavPanel).
 * @param gauge The CAN bus gauge (GaugeApp), top right panel (709 x 373 design px).
 * @param music Now playing info from the music app, shown on the radio faceplate's display.
 */
@Composable
fun LauncherScreen(
    onExit: () -> Unit,
    onDock: (DockSlot) -> Unit,
    onDockLongPress: (DockSlot) -> Unit,
    mapsPanel: @Composable () -> Unit,
    gauge: @Composable () -> Unit,
    music: NowPlaying,
    musicActions: MusicActions,
    radio: RadioEngine,
) {
    val ctx = LocalContext.current
    val scheme = Schemes.current
    // The theme is designed at 1280 x 720. It scales to fill any screen with the same 16:9 ratio, and on
    // other ratios it scales to fit without stretching, centred, with the scheme background on the sides.
    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.bg), contentAlignment = Alignment.Center) {
      val s = minOf(maxWidth.value / 1280f, maxHeight.value / 720f)   // design px -> dp
      Box(Modifier.size((1280 * s).dp, (720 * s).dp).clipToBounds()) {
        fun px(v: Int): Dp = (v * s).dp
        fun fs(v: Int): TextUnit = (v * s).sp

        Image(painterResource(scheme.bgRes), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)

        // ---- status bar clock ----
        var now by remember { mutableStateOf(Date()) }
        LaunchedEffect(Unit) { while (true) { now = Date(); delay(1000) } }
        // right-aligned in its own box, clear of the Bluetooth and location icons (x 1046-1108)
        Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(now), Modifier.offset(px(1126), px(10)).width(px(140)),
            textAlign = TextAlign.End,
            style = TextStyle(color = CarTheme.Red, fontSize = fs(30), shadow = Shadow(CarTheme.RedGlow, blurRadius = 16f * s)))

        // ---- left panel: navigation app (opens in a window over this panel) ----
        Box(Modifier.offset(px(23), px(78)).size(px(484), px(540)).clipToBounds()) {
            mapsPanel()
        }

        // ---- gauge slot (top right panel) ----
        // The gauge always lays out as if it had 709 x 373 dp, then is scaled to the real panel size,
        // so its rows and text keep their proportions on any head unit density.
        BoxWithConstraints(Modifier.offset(px(532), px(78)).size(px(709), px(373)).clipToBounds()) {
            val slotDensity = Density(constraints.maxWidth / GAUGE_W, fontScale = 1f)
            CompositionLocalProvider(LocalDensity provides slotDensity) { gauge() }
        }

        // ---- music panel: radio faceplate image (in theme_bg) with working buttons ----
        // faceplate image is 2134 x 586, drawn left aligned at x 538, y 474, 524 x 144 design px
        val k = 144f / 586f
        val am = remember { ctx.getSystemService(AudioManager::class.java) }
        fun vol(dir: Int) = am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
        val openMusic = { if (music.hasAccess) musicActions.openApp() else musicActions.grantAccess() }
        val toast = { m: String? -> m?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_SHORT).show() }; Unit }
        // music files: ask once, then load the folders (LIST)
        var listOpen by remember { mutableStateOf(false) }
        val askMusic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) { radio.rescan(); listOpen = true } else toast("Music needs access to audio files")
        }
        LaunchedEffect(Unit) { if (radio.hasMusicPermission()) radio.restore() }
        val openList = {
            if (radio.mode == RadioMode.MUSIC) {
                if (radio.hasMusicPermission()) { radio.rescan(); listOpen = true } else askMusic.launch(MusicLibrary.permission)
            }
        }
        // (face coordinates of each button in the 2134 x 586 image) -> action
        val buttons: List<Pair<IntArray, () -> Unit>> = listOf(
            intArrayOf(121, 65, 251, 190) to { onDock(DockSlot.RADIO) },          // DAB: head unit radio app
            intArrayOf(313, 65, 443, 190) to { onDock(DockSlot.PHONE) },          // phone: Bluetooth phone app
            intArrayOf(544, 15, 698, 210) to { radio.toggleBand() },              // BAND / DIM: AM <-> FM (radio mode)
            intArrayOf(704, 15, 866, 210) to { radio.toggleSource() },            // SRC: aerial radio <-> music
            intArrayOf(46, 260, 321, 398) to { vol(AudioManager.ADJUST_RAISE) },  // VOL knob, upper half: louder
            intArrayOf(46, 398, 321, 535) to { vol(AudioManager.ADJUST_LOWER) },  // VOL knob, lower half: quieter
            intArrayOf(892, 273, 1931, 512) to openList,                          // the main display (music: folder list)
            intArrayOf(1972, 275, 2128, 357) to openMusic,                        // DISP: the head unit's music app
            intArrayOf(1972, 379, 2128, 461) to openList,                         // LIST: folders with MP3s (music mode)
            intArrayOf(1973, 495, 2126, 578) to { radio.eject() },                // EJECT: pause music / radio off, again = on
        )
        // upper LCD: live equalizer (face 906..1752 x 15..205). First tap asks for audio access.
        var audioOk by remember { mutableStateOf(hasAudioPermission(ctx)) }
        val askAudio = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { audioOk = it }
        val lcdColor = scheme.accent.takeIf { scheme != ThemeScheme.YELLOW } ?: scheme.bg
        val eqX = 538 + 918 * k; val eqY = 474 + 30 * k
        val musicOn = radio.mode == RadioMode.MUSIC && radio.playing
        SquareEqualizer(Modifier.offset((eqX * s).dp, (eqY * s).dp).size((822 * k * s).dp, (162 * k * s).dp),
            color = lcdColor, playing = musicOn || (radio.mode == RadioMode.RADIO && radio.on) || music.playing,
            permissionGranted = audioOk, sessionId = if (musicOn) radio.audioSession else 0)
        Hit((eqX * s).dp, (eqY * s).dp, (822 * k * s).dp, (162 * k * s).dp) {
            if (!audioOk) askAudio.launch(android.Manifest.permission.RECORD_AUDIO)
        }
        // lower LCD line: frequency + station name (radio) or song title (music); the clock above stays
        DotMatrixText(radio.lcdText, lcdColor,
            Modifier.offset(((538 + 905 * k) * s).dp, ((474 + 388 * k) * s).dp).size((1005 * k * s).dp, (90 * k * s).dp))
        for ((r, action) in buttons) {
            Hit(px(538 + (r[0] * k).toInt()), px(474 + (r[1] * k).toInt()),
                px(((r[2] - r[0]) * k).toInt()), px(((r[3] - r[1]) * k).toInt())) { action() }
        }
        // |<< >>|: one step per tap; holding keeps stepping faster (radio mode)
        listOf(intArrayOf(1794, 8, 1954, 210) to -1, intArrayOf(1958, 8, 2118, 210) to +1).forEach { (r, dir) ->
            Box(Modifier.offset(px(538 + (r[0] * k).toInt()), px(474 + (r[1] * k).toInt()))
                .size(px(((r[2] - r[0]) * k).toInt()), px(((r[3] - r[1]) * k).toInt()))
                .pointerInput(dir) {
                    detectTapGestures(onPress = {
                        radio.step(dir)
                        if (radio.mode == RadioMode.RADIO) coroutineScope {
                            val repeat = launch { delay(500); var d = 120L; while (true) { radio.step(dir); delay(d); if (d > 40) d -= 10 } }
                            tryAwaitRelease(); repeat.cancel()
                        }
                    })
                })
        }
        // preset stations 1-6 (radio mode): tap = tune, hold 2 s = save the current station
        listOf(intArrayOf(374, 288, 524, 390), intArrayOf(541, 288, 689, 390), intArrayOf(706, 288, 854, 390),
               intArrayOf(374, 405, 524, 505), intArrayOf(541, 405, 689, 505), intArrayOf(706, 405, 854, 505))
            .forEachIndexed { n, r ->
                Box(Modifier.offset(px(538 + (r[0] * k).toInt()), px(474 + (r[1] * k).toInt()))
                    .size(px(((r[2] - r[0]) * k).toInt()), px(((r[3] - r[1]) * k).toInt()))
                    .pointerInput(n) {
                        var held = false
                        detectTapGestures(
                            onPress = { held = false; if (withTimeoutOrNull(2000) { tryAwaitRelease() } == null) { held = true; toast(radio.save(n + 1)) } },
                            onTap = { if (!held) toast(radio.recall(n + 1)) },
                        )
                    })
            }
        if (listOpen) MusicListDialog(radio, scheme, onClose = { listOpen = false })

        // ---- COLOR SCHEME panel (frame and title in theme_bg): one swatch per scheme, only one active ----
        // swatch = background color (top left half) + accent color (bottom right half)
        // two rows of three (30 px swatches), evenly spaced in the 148 x 144 panel under the title
        ThemeScheme.entries.forEachIndexed { i, sc ->
            val x = 1107 + (i % 3) * 45
            val y = 508 + (i / 3) * 50
            val on = sc == scheme
            Box(Modifier.offset(px(x - 4), px(y - 4)).size(px(38))
                .then(if (on) Modifier.border(px(3), scheme.ink) else Modifier)
                .clickable(remember { MutableInteractionSource() }, indication = null) { Schemes.select(ctx, sc) })
            Canvas(Modifier.offset(px(x), px(y)).size(px(30))) {
                val tl = Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(0f, size.height); close() }
                val br = Path().apply { moveTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                drawPath(tl, sc.bg); drawPath(br, sc.accent)
                drawRect(Color(0xFFD8D8D8), style = Stroke(width = 2f * s))
            }
            Text(sc.label, Modifier.offset(px(x - 10), px(y + 34)).width(px(50)), textAlign = TextAlign.Center,
                style = TextStyle(color = if (on) scheme.ink else CarTheme.Muted, fontSize = fs(9), fontWeight = FontWeight.Bold))
        }

        // ---- icon layer + dock touch targets ----
        Image(painterResource(scheme.iconsRes), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        val dockY = px(632); val dock = px(76)
        // left to right: EXIT THEME, Google Maps, all apps, theme app, radio
        // (long-press an app icon to pick a different app for it)
        Hit(px(50), dockY, dock, dock) { onExit() }
        listOf(266 to DockSlot.MAPS, 484 to DockSlot.ALL_APPS, 702 to DockSlot.THEME, 919 to DockSlot.RADIO).forEach { (x, slot) ->
            Hit(px(x), dockY, dock, dock, onLongClick = { onDockLongPress(slot) }) { onDock(slot) }
        }
        Hit(px(1136), dockY, dock, dock) { ctx.startSafe(Intent(Settings.ACTION_SETTINGS)) }             // Cube: settings
      }
    }
}

/** Virtual width (dp) the gauge is laid out at inside the panel. */
private const val GAUGE_W = 709f

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Hit(x: Dp, y: Dp, w: Dp, h: Dp, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) = Box(
    Modifier.offset(x, y).size(w, h)
        .combinedClickable(remember { MutableInteractionSource() }, indication = null,
            onLongClick = onLongClick, onClick = onClick)
)

private fun Context.startSafe(i: Intent) = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

private fun Context.mediaKey(code: Int) {
    val am = getSystemService(AudioManager::class.java)
    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
}
