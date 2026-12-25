package com.skyglass.weather

import android.graphics.BitmapFactory
import android.graphics.Color
import org.json.JSONObject
import java.time.Instant
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

/** What is really happening outside, as measured by a station or seen on radar. */
class Observed(val condition: String, val code: Int, val tempC: Double?, val source: String, val distKm: Double = 0.0)

object ObservedWx {
    private fun codeFor(text: String): Int? {
        val t = text.lowercase()
        return when {
            t.isBlank() -> null
            "thunder" in t -> 95
            "freezing drizzle" in t -> 56
            "freezing rain" in t -> 66
            "snow" in t || "flurr" in t || "ice pellet" in t || "blizzard" in t -> if ("light" in t) 71 else if ("heavy" in t || "blizzard" in t) 75 else 73
            "rain" in t || "shower" in t -> if ("light" in t) 61 else if ("heavy" in t) 65 else 63
            "drizzle" in t -> 53
            "fog" in t || "mist" in t || "haze" in t || "smoke" in t -> 45
            "partly" in t || "a few clouds" in t -> 2
            "overcast" in t || "cloudy" in t -> 3
            "mainly clear" in t || "mostly clear" in t || "mainly sunny" in t -> 1
            "clear" in t || "sunny" in t -> 0
            else -> null
        }
    }

    /** The nearest Environment Canada station with a reading from the last three hours. The search widens until one is found. */
    private fun station(p: Place): Observed? {
        if (p.lat !in 41.0..84.0 || p.lon !in -142.0..-52.0) return null
        for (span in listOf(.7, 2.0, 5.0, 12.0)) {
            val box = "${p.lon - span},${p.lat - span * .7},${p.lon + span},${p.lat + span * .7}"
            val found = Web.json("https://api.weather.gc.ca/collections/citypageweather-realtime/items?f=json&bbox=$box&limit=200").optJSONArray("features") ?: continue
            var best: Observed? = null
            for (i in 0 until found.length()) best = reading(p, found.optJSONObject(i) ?: continue, best?.distKm ?: Double.MAX_VALUE) ?: best
            if (best != null) return best
        }
        return null
    }
    /** This station's reading if it is nearer than [nearest] km and complete. */
    private fun reading(p: Place, f: JSONObject, nearest: Double): Observed? {
        val at = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return null
        val km = distKm(p.lat, p.lon, at.optDouble(1), at.optDouble(0)); if (km >= nearest) return null
        val c = f.optJSONObject("properties")?.optJSONObject("currentConditions") ?: return null
        val text = c.optJSONObject("condition")?.let { it.optJSONObject("en")?.optString("value") ?: it.optString("en") } ?: ""
        val code = codeFor(text) ?: return null
        val hours = runCatching { (System.currentTimeMillis() - Instant.parse(c.optJSONObject("timestamp")!!.optString("en")).toEpochMilli()) / 3600000.0 }.getOrNull()
        if (hours != null && hours !in -1.0..3.0) return null
        val name = c.optJSONObject("station")?.optJSONObject("value")?.optString("en").orEmpty().ifBlank { "the nearest station" }
        val temp = c.optJSONObject("temperature")?.optJSONObject("value")?.optDouble("en", Double.NaN)?.takeIf { it.isFinite() }
        return Observed(text, code, temp, "Measured at $name, ${km.roundToInt()} km away · Environment Canada", km)
    }

    /** Whether the newest RainViewer radar picture shows rain or snow over the place. */
    private fun onRadar(p: Place): Boolean {
        val meta = Web.json("https://api.rainviewer.com/public/weather-maps.json")
        val past = meta.optJSONObject("radar")?.optJSONArray("past") ?: return false
        val path = past.optJSONObject(past.length() - 1)?.optString("path") ?: return false
        val n = 2.0.pow(7); val lat = Math.toRadians(p.lat)
        val x = (p.lon + 180) / 360 * n; val y = (1 - ln(tan(lat) + 1 / cos(lat)) / PI) / 2 * n
        val c = Web.open("${meta.optString("host", "https://tilecache.rainviewer.com")}$path/256/7/${floor(x).toInt()}/${floor(y).toInt()}/2/1_1.png")
        val tile = try { c.inputStream.use { BitmapFactory.decodeStream(it) } } finally { c.disconnect() } ?: return false
        val px = ((x - floor(x)) * tile.width).toInt(); val py = ((y - floor(y)) * tile.height).toInt()
        var wet = 0
        for (dy in -3..3) for (dx in -3..3) {
            if (px + dx !in 0 until tile.width || py + dy !in 0 until tile.height) continue
            val c2 = tile.getPixel(px + dx, py + dy); val rgb = listOf(Color.red(c2), Color.green(c2), Color.blue(c2))
            if (Color.alpha(c2) > 40 && rgb.max() - rgb.min() > 35) wet++ // rain is drawn in strong colours, everything else is grey or clear
        }
        tile.recycle()
        return wet >= 3
    }

    /** Throws when the station service could not be reached, so the caller can keep its last reading. */
    fun fetch(p: Place, forecastCode: Int, forecastC: Double?): Observed? {
        val station = runCatching { station(p) }; val here = station.getOrNull()
        val near = here?.takeIf { it.distKm <= 75 } // a station farther away says nothing about the weather here
        if (near != null && (rainy(near.code) || snowy(near.code))) return near
        if (!rainy(forecastCode) && !snowy(forecastCode) && runCatching { onRadar(p) }.getOrDefault(false)) {
            val snow = (near?.tempC ?: forecastC ?: 5.0) <= 1
            return Observed(if (snow) "Light snow" else "Light rain", if (snow) 71 else 61, near?.tempC, "Seen on radar just now · RainViewer")
        }
        station.exceptionOrNull()?.let { throw it }
        return here
    }
}
