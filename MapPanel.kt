package com.example.mazdamfd.launcher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ColorMatrixColorFilter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

/** Inverts map tile colors (white streets on a dark map) for the black schemes. */
private val INVERT = ColorMatrixColorFilter(floatArrayOf(
    -1f, 0f, 0f, 0f, 255f,
    0f, -1f, 0f, 0f, 255f,
    0f, 0f, -1f, 0f, 255f,
    0f, 0f, 0f, 1f, 0f,
))

/** Handle to the map so the panel's buttons can re-centre it. */
class MapHandle { var recenter: () -> Unit = {} }

private fun hasLocation(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * OpenStreetMap drawn inside the left panel (no API key). Shows and follows your position once location
 * access is allowed. [dark] inverts the map colors so it matches the black schemes.
 */
@Composable
fun OsmMap(modifier: Modifier, dark: Boolean, handle: MapHandle) {
    val ctx = LocalContext.current
    var located by remember { mutableStateOf(hasLocation(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { located = it }
    LaunchedEffect(Unit) { if (!located) ask.launch(Manifest.permission.ACCESS_FINE_LOCATION) }

    val map = remember {
        Configuration.getInstance().apply {
            load(ctx, ctx.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
            userAgentValue = ctx.packageName           // required by the OpenStreetMap tile policy
        }
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            controller.setZoom(5.0)
            controller.setCenter(GeoPoint(48.0, 10.0))      // overview until the first position fix
        }
    }
    val me = remember(located) {
        if (!located) null else MyLocationNewOverlay(GpsMyLocationProvider(ctx), map).apply {
            enableMyLocation(); enableFollowLocation()
            runOnFirstFix { map.post { map.controller.setZoom(16.0); myLocation?.let { map.controller.animateTo(it) } } }
        }
    }
    DisposableEffect(me) {
        me?.let { map.overlays.add(it) }
        handle.recenter = { me?.let { it.enableFollowLocation(); it.myLocation?.let { p -> map.controller.animateTo(p) } } }
        onDispose { me?.let { it.disableMyLocation(); map.overlays.remove(it) } }
    }
    // pause / resume with the home screen, release when it goes away
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> { map.onResume(); me?.enableMyLocation() }
                Lifecycle.Event.ON_PAUSE -> { map.onPause(); me?.disableMyLocation() }
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); map.onDetach() }
    }
    AndroidView({ map }, modifier, update = {
        it.overlayManager.tilesOverlay.setColorFilter(if (dark) INVERT else null)
        it.invalidate()
    })
}
