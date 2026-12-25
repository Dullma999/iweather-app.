package com.skyglass.weather

import android.graphics.BitmapFactory
import java.net.URL
import kotlin.math.*

// Real observed current conditions, blended over the model forecast.
// Canada: Environment Canada MSC GeoMet citypageweather-realtime
// (keyless, verified live 2026-12-19: nearest station condition text,
// temperature, station name, timestamp). Everywhere: RainViewer latest
// radar tile sampled at the exact location — if radar shows
// precipitation over you, the header says so even when the model is dry.
data class Observed(
    val condition: String,       // display text, e.g. "Light Snow"
    val code: Int,               // weather code for scene/effects
    val tempC: Double?,          // observed temperature (Celsius)
    val source: String,          // label shown under header
    val precip: Boolean,
    val distKm: Double = 0.0   // distance to the observing station
)

object ObservedWx {
    private fun distKm(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val dLat = Math.toRadians(bLat - aLat); val dLon = Math.toRadians(bLon - aLon)
        val s = sin(dLat / 2).pow(2) + cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLon / 2).pow(2)
        return 6371.0 * 2 * asin(sqrt(s))
    }

    private fun codeFor(text: String): Int? {
        val t = text.lowercase()
        return when {
            t.isBlank() -> null
            "thunder" in t -> 95
            "freezing rain" in t || "freezing drizzle" in t -> 66
            "snow" in t || "flurr" in t || "ice pellet" in t || "blizzard" in t -> 73
            "rain" in t || "shower" in t -> 63
            "drizzle" in t -> 53
            "fog" in t || "mist" in t || "haze" in t -> 45
            "partly" in t || "a few clouds" in t -> 2
            "overcast" in t || "cloudy" in t -> 3
            "mainly clear" in t || "mostly clear" in t || "mainly sunny" in t -> 1
            "clear" in t || "sunny" in t -> 0
            else -> null
        }
    }

    // Environment Canada nearest station (Canada only). The search box
    // widens until a station is found, so the observed line always shows
    // in Canada with the station name + distance; MainActivity only
    // blends condition/temp when the station is reasonably near.
    fun ec(place: Place): Observed? {
        if (place.lat !in 41.0..84.0 || place.lon !in -142.0..-52.0) return null
        for (span in listOf(0.7, 2.0, 5.0, 12.0)) {
            val bbox = "${place.lon - span},${place.lat - span * 0.7},${place.lon + span},${place.lat + span * 0.7}"
            val j = Data.get(
                "https://api.weather.gc.ca/collections/citypageweather-realtime/items" +
                    "?f=json&bbox=$bbox&limit=200"
            )
            val feats = j.optJSONArray("features") ?: continue
            var best: Observed? = null; var bestDist = Double.MAX_VALUE
            for (i in 0 until feats.length()) {
                val f = feats.optJSONObject(i) ?: continue
                val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                val dist = distKm(place.lat, place.lon, coords.optDouble(1), coords.optDouble(0))
                if (dist >= bestDist) continue
                val cc = f.optJSONObject("properties")?.optJSONObject("currentConditions") ?: continue
                val cond = cc.optJSONObject("condition")?.optJSONObject("en")?.optString("value")
                    ?: cc.optJSONObject("condition")?.optString("en") ?: ""
                val code = codeFor(cond) ?: continue
                val temp = cc.optJSONObject("temperature")?.optJSONObject("value")?.optDouble("en", Double.NaN)
                val station = cc.optJSONObject("station")?.optJSONObject("value")?.optString("en") ?: ""
                val ts = cc.optJSONObject("timestamp")?.optString("en") ?: ""
                val ageH = runCatching {
                    (System.currentTimeMillis() -
                        java.time.Instant.parse(ts).toEpochMilli()) / 3600000.0
                }.getOrNull()
                if (ageH != null && (ageH > 3.0 || ageH < -1.0)) continue
                bestDist = dist
                best = Observed(
                    condition = cond.ifBlank { Data.condition(code) },
                    code = code,
                    tempC = temp?.takeIf { !it.isNaN() },
                    source = "Observed at ${station.ifBlank { "nearest station" }}, ${dist.roundToInt()} km · Environment Canada",
                    precip = code in 51..67 || code in 71..77 || code in 80..86 || code in 95..99,
                    distKm = dist
                )
            }
            if (best != null) return best
        }
        return null
    }

    // RainViewer latest radar frame sampled at the location. Returns
    // true when the pixel (or a near neighbour) shows precipitation.
    fun radarPrecip(place: Place): Boolean {
        val meta = Data.get("https://api.rainviewer.com/public/weather-maps.json")
        val host = meta.optString("host", "https://tilecache.rainviewer.com")
        val past = meta.optJSONObject("radar")?.optJSONArray("past") ?: return false
        if (past.length() == 0) return false
        val path = past.optJSONObject(past.length() - 1)?.optString("path") ?: return false
        val z = 7; val n = 2.0.pow(z)
        val xTile = floor((place.lon + 180.0) / 360.0 * n).toInt()
        val latRad = Math.toRadians(place.lat)
        val yTile = floor((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt()
        val url = "$host$path/256/$z/$xTile/$yTile/2/1_1.png"
        val conn = URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 10000; conn.readTimeout = 10000
        conn.setRequestProperty("User-Agent", "GlassSkyWeather/" + BuildConfig.VERSION_NAME)
        val bmp = try {
            conn.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally { conn.disconnect() } ?: return false
        val px = (((place.lon + 180.0) / 360.0 * n - xTile) * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val py = (((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n - yTile) * bmp.height)
            .toInt().coerceIn(0, bmp.height - 1)
        var hits = 0
        for (dy in -3..3) for (dx in -3..3) {
            val xx = px + dx; val yy = py + dy
            if (xx !in 0 until bmp.width || yy !in 0 until bmp.height) continue
            val pixel = bmp.getPixel(xx, yy)
            // Radar colours are saturated; transparent/grey = no precip.
            val a = android.graphics.Color.alpha(pixel)
            val r = android.graphics.Color.red(pixel)
            val g = android.graphics.Color.green(pixel)
            val b = android.graphics.Color.blue(pixel)
            val sat = maxOf(r, g, b) - minOf(r, g, b)
            if (a > 40 && sat > 35) hits++
        }
        bmp.recycle()
        return hits >= 3
    }

    fun fetch(place: Place, modelCode: Int, modelTempC: Double?): Observed? {
        val station = runCatching { ec(place) }; val ec = station.getOrNull()
        // A station farther than 75 km says nothing about the weather here.
        val near = ec?.takeIf { it.distKm <= 75.0 }
        if (near != null && near.precip) return near
        // Radar check matters most when the model/EC say dry.
        val modelDry = modelCode !in 51..67 && modelCode !in 71..77 &&
            modelCode !in 80..86 && modelCode !in 95..99
        if (modelDry) {
            val radar = runCatching { radarPrecip(place) }.getOrDefault(false)
            if (radar) {
                val tempC = near?.tempC ?: modelTempC
                val snow = (tempC ?: 5.0) <= 1.0
                return Observed(
                    condition = if (snow) "Snow" else "Rain",
                    code = if (snow) 73 else 63,
                    tempC = near?.tempC,
                    source = "Precipitation on radar now · RainViewer",
                    precip = true
                )
            }
        }
        // Not reached is not the same as "no station here": the caller keeps its last reading.
        station.exceptionOrNull()?.let { throw it }
        return ec
    }
}

