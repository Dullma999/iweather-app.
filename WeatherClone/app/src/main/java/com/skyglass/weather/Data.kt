package com.skyglass.weather

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class Place(val name: String, val lat: Double, val lon: Double)

/** Great-circle distance. */
fun distKm(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
    val dLat = Math.toRadians(bLat - aLat); val dLon = Math.toRadians(bLon - aLon)
    val x = sin(dLat / 2).pow(2) + cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLon / 2).pow(2)
    return 2 * 6371.0 * asin(sqrt(x).coerceAtMost(1.0))
}

// The place from GPS is saved as "My Location (Brampton)". On screen it is a pin and the town.
fun isGpsPlace(name: String) = name.substringBefore(",").let { it == "My Location" || it.startsWith("My Location (") }
fun pinName(name: String): String {
    val n = name.substringBefore(",")
    return if (n == "My Location") "" else if (isGpsPlace(n)) n.removePrefix("My Location (").removeSuffix(")") else n
}
fun displayCity(name: String) = pinName(name).ifBlank { "My location" }

/** Text for amounts. Temperature and wind arrive in the chosen units; everything else is metric in the data.
 *  Rain is always shown in mm and snow in cm. */
object Units {
    fun imperial(c: Context) = Data.prefs(c).getBoolean("imperial", false)
    fun rain(mm: Double) = if (mm >= 20) "${mm.roundToInt()} mm" else "%.1f mm".format(Locale.US, mm)
    fun snow(cm: Double) = if (cm >= 20) "${cm.roundToInt()} cm" else "%.1f cm".format(Locale.US, cm)
    fun distance(km: Double, imperial: Boolean) = if (imperial) "${(km * .621371).roundToInt()} mi" else "${km.roundToInt()} km"
    fun sight(km: Double, imperial: Boolean) = (if (imperial) km * .621371 else km).let { if (it < 10) "%.1f".format(Locale.US, it) else "${it.roundToInt()}" } + if (imperial) " mi" else " km"
    fun pressure(hpa: Double, imperial: Boolean) = if (imperial) "%.2f inHg".format(Locale.US, hpa * .02953) else "${hpa.roundToInt()} hPa"
    fun speed(kmh: Double, imperial: Boolean) = if (imperial) "${(kmh * .621371).roundToInt()} mph" else "${kmh.roundToInt()} km/h"
}

/** What the app keeps on the phone: settings, cities and the last forecast of each city. */
object Data {
    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("weather", 0)
    /** Saved forecasts and air quality. A file of their own, because every change rewrites a whole file. */
    fun store(c: Context): SharedPreferences = c.getSharedPreferences("weather_cache", 0)

    /** The card style. Being Compose state, a new choice shows at once. */
    var theme by mutableStateOf("transparent")

    /** Runs when the app or its background work starts. */
    fun start(c: Context) {
        val p = prefs(c); val e = p.edit()
        // Older versions kept forecasts among the settings.
        if (!p.getBoolean("cache_moved", false)) {
            val s = store(c).edit()
            for ((k, v) in p.all) if (k.startsWith("cache") || k.startsWith("air_cache_")) { when (v) { is String -> s.putString(k, v); is Long -> s.putLong(k, v) }; e.remove(k) }
            s.apply(); e.putBoolean("cache_moved", true)
        }
        var model = p.getString("wx_model", null) ?: "best_match"
        if (model == "ecmwf_aifs025") model = "ecmwf_aifs025_single" // renamed by the provider
        if (Web.MODELS.none { it.first == model }) model = "best_match"
        if (model != p.getString("wx_model", null)) e.putString("wx_model", model)
        e.apply()
        Web.model = model; theme = p.getString("wx_theme", null) ?: "transparent"
    }

    // ---------- Places ----------
    fun entry(p: Place) = "${p.name}|${p.lat}|${p.lon}"
    fun parseEntry(e: String?): Place? {
        val a = e.orEmpty().split("|"); if (a.size != 3) return null
        return Place(a[0], a[1].toDoubleOrNull() ?: return null, a[2].toDoubleOrNull() ?: return null)
    }
    /** The last place GPS found, if its town is known. */
    fun gpsPlace(c: Context) = parseEntry(prefs(c).getString("gps_city", null))?.takeIf { it.name.isNotBlank() }?.let { Place("My Location (${it.name})", it.lat, it.lon) }
    /** The place shown last. */
    fun place(c: Context): Place {
        val p = prefs(c)
        return named(c, Place(p.getString("name", null) ?: "Brampton", p.getString("lat", null)?.toDoubleOrNull() ?: 43.7315, p.getString("lon", null)?.toDoubleOrNull() ?: -79.7624))
    }
    /** Adds the town to a bare "My Location" when it is known. */
    fun named(c: Context, p: Place): Place {
        if (p.name != "My Location") return p
        val gps = gpsPlace(c) ?: return p
        return if (abs(gps.lat - p.lat) < .05 && abs(gps.lon - p.lon) < .05) Place(gps.name, p.lat, p.lon) else p
    }
    fun save(c: Context, p: Place) = prefs(c).edit().putString("name", p.name).putString("lat", "${p.lat}").putString("lon", "${p.lon}").apply()

    fun cities(c: Context) = tidy(prefs(c).getString("cities_ordered", null)?.lines() ?: prefs(c).getStringSet("cities", emptySet())!!.sorted())
    fun saveCities(c: Context, l: List<String>) = prefs(c).edit().putString("cities_ordered", l.joinToString("\n")).apply()
    /** Without doubles and without the GPS place, which is always listed first and never saved. */
    fun tidy(entries: List<String>): List<String> {
        val seen = mutableListOf<Place>()
        return entries.filter { e -> val p = parseEntry(e); if (p == null || isGpsPlace(p.name) || seen.any { samePlace(it, p) }) false else { seen += p; true } }
    }
    fun key(p: Place) = "${p.lat},${p.lon}"
    fun placeKey(p: Place) = "%.2f,%.2f".format(Locale.US, p.lat, p.lon)
    fun nameKey(p: Place) = p.name.substringBefore(",").lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
    /** The same spot to about a kilometre, or the same name within 25 km. London in Ontario is not London in England. */
    fun samePlace(a: Place, b: Place) = placeKey(a) == placeKey(b) || (nameKey(a) == nameKey(b) && distKm(a.lat, a.lon, b.lat, b.lon) <= 25)

    // ---------- Saved forecasts, as "cache_<lat>,<lon>_<met or imp>" ----------
    private class Hit(val key: String, val unit: String, val time: Long)
    private class Parsed(val text: String, val unit: String, val json: JSONObject)
    private val parsed = object : LinkedHashMap<String, Parsed>(16, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Parsed>) = size > 40 }

    /** This place in either unit, or else the nearest saved place within [maxKm]: GPS gives a slightly different spot every time. */
    private fun find(c: Context, p: Place, maxKm: Double = 25.0): Hit? {
        val s = store(c)
        fun at(coords: String) = listOf("_met" to "met", "_imp" to "imp", "" to "met").mapNotNull { (end, unit) ->
            if (s.getString("cache_$coords$end", null).isNullOrBlank()) null else Hit("cache_$coords$end", unit, s.getLong("cache_time_$coords$end", 0L)) }.maxByOrNull { it.time }
        at(key(p))?.let { return it }
        var best: String? = null; var bestKm = maxKm
        for (k in s.all.keys) {
            if (!k.startsWith("cache_") || k.startsWith("cache_time_")) continue
            val coords = k.removePrefix("cache_").removeSuffix("_met").removeSuffix("_imp")
            val (la, lo) = coords.split(",").map { it.toDoubleOrNull() }.takeIf { it.size == 2 } ?: continue
            val km = distKm(p.lat, p.lon, la ?: continue, lo ?: continue)
            if (km <= bestKm) { best = coords; bestKm = km }
        }
        return best?.let { at(it) }
    }
    fun cached(c: Context, p: Place): JSONObject? {
        val hit = find(c, p) ?: return null
        val text = store(c).getString(hit.key, null) ?: return null; val want = if (Units.imperial(c)) "imp" else "met"
        // Reading a forecast takes several milliseconds, enough to disturb a swipe, so each stays read until its text changes.
        synchronized(parsed) { parsed[hit.key] }?.let { if (it.text === text && it.unit == want) return it.json }
        val j = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.has("current") } ?: return null
        val out = Web.clean(if (hit.unit == want) j else convert(j, want == "imp"))
        synchronized(parsed) { parsed[hit.key] = Parsed(text, want, out) }
        return out
    }
    /** Changes a saved forecast between °C with km/h and °F with mph. */
    private fun convert(j: JSONObject, imperial: Boolean): JSONObject {
        fun change(k: String, v: Double) = round(10 * if ("wind" in k) (if (imperial) v * .621371 else v / .621371) else if (imperial) v * 9 / 5 + 32 else (v - 32) * 5 / 9) / 10
        for (part in listOf("current", "hourly", "daily")) {
            val o = j.optJSONObject(part) ?: continue
            for (k in o.keys().asSequence().toList()) {
                if (listOf("temperature", "dew_point", "wind_speed", "wind_gusts").none { it in k }) continue
                val a = o.optJSONArray(k)
                if (a != null) for (i in 0 until a.length()) { val v = a.optDouble(i, Double.NaN); if (!v.isNaN()) a.put(i, change(k, v)) }
                else { val v = o.optDouble(k, Double.NaN); if (!v.isNaN()) o.put(k, change(k, v)) }
            }
        }
        return j
    }
    fun cacheTime(c: Context, p: Place) = find(c, p)?.time ?: 0L
    /** A neighbouring town may fill the screen for a moment, but never counts as this town's own fresh forecast. */
    fun cacheAge(c: Context, p: Place) = find(c, p, 3.0)?.let { System.currentTimeMillis() - it.time } ?: Long.MAX_VALUE

    /** Loads and saves the forecasts of these places. Slow: never on the main thread. */
    fun refresh(c: Context, places: List<Place>, imperial: Boolean): List<Pair<Place, JSONObject>> {
        // A provider that mixes up the order must not give one city another city's weather.
        val good = places.zip(Web.forecasts(places, imperial)).filter { (p, j) -> abs(j.optDouble("latitude") - p.lat) <= .6 && abs(j.optDouble("longitude") - p.lon) <= .6 }
        val unit = if (imperial) "imp" else "met"; val other = if (imperial) "met" else "imp"; val now = System.currentTimeMillis()
        for ((p, j) in good) {
            val k = key(p); val text = j.toString()
            synchronized(parsed) { parsed["cache_${k}_$unit"] = Parsed(text, unit, j) }
            store(c).edit().putString("cache_${k}_$unit", text).putLong("cache_time_${k}_$unit", now)
                .remove("cache_${k}_$other").remove("cache_time_${k}_$other").remove("cache_$k").remove("cache_time_$k").apply()
        }
        prune(c)
        return good
    }
    /** Every move of the phone makes a new place. Keeps the saved cities and stops, the widgets' cities, the current place and the six newest others. */
    @Synchronized
    private fun prune(c: Context) {
        val p = prefs(c); val settings = p.all
        val keep = (cities(c) + settings.filterKeys { it == "gps_city" || it == "saved_stops" || it.startsWith("widget_city_") }.values.flatMap { "$it".lines() }).mapNotNull { parseEntry(it) }.map(::key).toSet() + key(place(c))
        val kinds = listOf("cache_time_", "cache_", "air_cache_time_", "air_cache_", "wxWarningTime:", "wxWarning:", "obs:")
        val newest = mutableMapOf<String, Long>(); val owned = mutableMapOf<String, MutableList<String>>()
        for ((k, v) in settings + store(c).all) {
            val at = k.removePrefix(kinds.firstOrNull { k.startsWith(it) } ?: continue).removeSuffix("_met").removeSuffix("_imp")
            owned.getOrPut(at) { mutableListOf() } += k
            if (v is Long) newest[at] = maxOf(newest[at] ?: 0L, v)
        }
        val drop = owned.keys.filter { it !in keep }.sortedByDescending { newest[it] ?: 0L }.drop(6)
        if (drop.isEmpty()) return
        val e = p.edit(); val s = store(c).edit()
        for (d in drop) owned.getValue(d).forEach { e.remove(it); s.remove(it) }
        e.apply(); s.apply()
    }

    // ---------- Air quality ----------
    fun savedAir(c: Context, p: Place) = runCatching { JSONObject(store(c).getString("air_cache_" + key(p), null)!!) }.getOrNull()
    /** Saved air quality while it is fresh, or a new answer. Slow: never on the main thread. */
    fun air(c: Context, p: Place): JSONObject {
        val s = store(c); val k = key(p)
        if (System.currentTimeMillis() - s.getLong("air_cache_time_$k", 0L) in 0..1800000L) savedAir(c, p)?.takeIf { it.optJSONObject("current")?.has("ozone") == true }?.let { return it }
        return Web.air(p).also { s.edit().putString("air_cache_$k", it.toString()).putLong("air_cache_time_$k", System.currentTimeMillis()).apply() }
    }
    fun airName(aqi: Double) = when { aqi <= 50 -> "Good"; aqi <= 100 -> "Moderate"; aqi <= 150 -> "Unhealthy for sensitive groups"; aqi <= 200 -> "Unhealthy"; aqi <= 300 -> "Very unhealthy"; else -> "Hazardous" }

    // ---------- The nearest weather station and official warnings ----------
    class Reading(val temp: Int?, val code: Int, val text: String)
    fun saveObserved(c: Context, p: Place, o: Observed?) {
        val e = prefs(c).edit(); val k = "obs:" + key(p)
        if (o == null || o.distKm > 75) e.remove(k)
        else e.putString(k, JSONObject().put("t", o.tempC ?: JSONObject.NULL).put("code", o.code).put("text", o.condition).put("at", System.currentTimeMillis()).toString())
        e.apply()
    }
    /** What the station measured in the last hour. */
    fun observed(c: Context, p: Place): Reading? {
        val j = runCatching { JSONObject(prefs(c).getString("obs:" + key(p), null)!!) }.getOrNull() ?: return null
        if (System.currentTimeMillis() - j.optLong("at") !in 0..3600000L) return null
        val t = j.optDouble("t", Double.NaN).takeIf { it.isFinite() }?.let { if (Units.imperial(c)) it * 9 / 5 + 32 else it }
        return Reading(t?.roundToInt(), j.optInt("code"), j.optString("text"))
    }
    fun saveWarning(c: Context, p: Place, check: AlertCheck) {
        val top = check.alerts.firstOrNull { !it.nearby }?.name
        if (top == null && check.state != AlertState.OK) return // only a completed check may say "nothing active"
        prefs(c).edit().putString("wxWarning:" + key(p), top ?: "").putLong("wxWarningTime:" + key(p), System.currentTimeMillis()).apply()
    }
    /** Null when not checked recently, empty when checked and clear. */
    fun warning(c: Context, p: Place): String? = prefs(c).let { if (System.currentTimeMillis() - it.getLong("wxWarningTime:" + key(p), 0L) < 5400000L) it.getString("wxWarning:" + key(p), "") else null }

    fun condition(code: Int) = when (code) {
        0 -> "Clear"; 1 -> "Mostly clear"; 2 -> "Partly cloudy"; 3 -> "Overcast"; 45, 48 -> "Fog"
        51 -> "Light drizzle"; 53, 55 -> "Drizzle"; 56, 57 -> "Freezing drizzle"; 61 -> "Light rain"; 63 -> "Rain"; 65 -> "Heavy rain"; 66, 67 -> "Freezing rain"
        71 -> "Light snow"; 73 -> "Snow"; 75 -> "Heavy snow"; 77 -> "Snow grains"; 80 -> "Light showers"; 81 -> "Showers"; 82 -> "Heavy showers"
        85 -> "Snow showers"; 86 -> "Heavy snow showers"; 95 -> "Thunderstorm"; 96, 99 -> "Thunderstorm with hail"; else -> "Unknown"
    }
}
