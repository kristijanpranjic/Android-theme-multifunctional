package com.example.mazdamfd.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** A place found by the search bar. */
data class Place(val name: String, val detail: String, val point: GeoPoint)

/** A driving route: the line to draw, its length (m) and time (s). */
data class Route(val points: List<GeoPoint>, val meters: Double, val seconds: Double) {
    val summary: String get() {
        val km = if (meters >= 10000) "%.0f km".format(Locale.US, meters / 1000) else "%.1f km".format(Locale.US, meters / 1000)
        val min = (seconds / 60).toInt()
        return if (min >= 60) "$km · ${min / 60} h ${min % 60} min" else "$km · $min min"
    }
}

/**
 * Street search and routing for the map panel. Offline .map files only hold the drawing, not an address
 * index or a road graph, so both use free OpenStreetMap services and need mobile data:
 *  - search: Nominatim (nominatim.openstreetmap.org), one request per search, results near you first
 *  - route: OSRM (router.project-osrm.org), fastest driving route as a line drawn on the map
 */
object MapSearch {
    private const val AGENT = "MazdaMFDHome/1.0 (Android car head unit theme)"

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", AGENT)
        c.setRequestProperty("Accept-Language", Locale.getDefault().language + ",en")
        c.connectTimeout = 8000; c.readTimeout = 12000
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Up to 6 places for [query]; [near] (your position) puts nearby results first. */
    suspend fun search(query: String, near: GeoPoint?): List<Place> = withContext(Dispatchers.IO) {
        var url = "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=0&limit=6&q=${enc(query)}"
        if (near != null) {
            val d = 0.6   // about 60 km around you, preferred but not exclusive
            url += "&viewbox=${near.longitude - d},${near.latitude + d},${near.longitude + d},${near.latitude - d}"
        }
        val a = JSONArray(get(url))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val full = o.optString("display_name")
            val parts = full.split(", ")
            Place(parts.firstOrNull().orEmpty(), parts.drop(1).take(3).joinToString(", "),
                GeoPoint(o.getString("lat").toDouble(), o.getString("lon").toDouble()))
        }
    }

    /** Fastest driving route from [from] to [to]. */
    suspend fun route(from: GeoPoint, to: GeoPoint): Route = withContext(Dispatchers.IO) {
        val url = "https://router.project-osrm.org/route/v1/driving/" +
            "${from.longitude},${from.latitude};${to.longitude},${to.latitude}?overview=full&geometries=geojson"
        val r = JSONObject(get(url)).getJSONArray("routes").getJSONObject(0)
        val c = r.getJSONObject("geometry").getJSONArray("coordinates")
        Route((0 until c.length()).map { i -> c.getJSONArray(i).let { GeoPoint(it.getDouble(1), it.getDouble(0)) } },
            r.getDouble("distance"), r.getDouble("duration"))
    }

    /** Your-position icons in [color]: a navigation arrow (when moving) and a dot (when standing). */
    fun arrowIcons(color: Int, outline: Int, sizePx: Int): Pair<Bitmap, Bitmap> {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = outline; style = Paint.Style.STROKE; strokeWidth = sizePx / 16f
            strokeJoin = Paint.Join.ROUND }
        val s = sizePx.toFloat()
        val arrow = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).also { b ->
            val p = Path().apply { moveTo(s / 2, s * 0.08f); lineTo(s * 0.86f, s * 0.9f); lineTo(s / 2, s * 0.7f); lineTo(s * 0.14f, s * 0.9f); close() }
            Canvas(b).apply { drawPath(p, fill); drawPath(p, edge) }
        }
        val dot = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).apply { drawCircle(s / 2, s / 2, s * 0.3f, fill); drawCircle(s / 2, s / 2, s * 0.3f, edge) }
        }
        return dot to arrow
    }
}
