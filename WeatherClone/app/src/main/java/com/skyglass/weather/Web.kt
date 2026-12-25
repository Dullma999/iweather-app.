package com.skyglass.weather

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.round

/** Every question the app asks the weather services. All of these wait for the answer: never call them on the main thread. */
object Web {
    val AGENT = "GlassSkyWeather/" + BuildConfig.VERSION_NAME + " (+https://github.com/Dullma999/iweather-app.)"

    fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 12000; readTimeout = 15000; setRequestProperty("User-Agent", AGENT)
    }
    fun text(url: String): String {
        val c = open(url)
        try {
            c.setRequestProperty("Accept", "application/geo+json,application/json,text/html;q=0.9,*/*;q=0.8")
            if (c.responseCode >= 400) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
    fun json(url: String) = JSONObject(text(url))
    /** Services answer with a single object instead of a list when only one place was asked for. */
    fun list(url: String): JSONArray = text(url).let { if (it.trimStart().startsWith("[")) JSONArray(it) else JSONArray().put(JSONObject(it)) }

    // ---------- Forecast (Open-Meteo) ----------
    val MODELS = listOf(
        "best_match" to "Open-Meteo Best Match (auto)",
        "gem_seamless" to "Environment Canada GEM (Canada)",
        "gfs_seamless" to "NOAA GFS Global (USA)",
        "ecmwf_ifs025" to "ECMWF IFS 0.25° (Europe)",
        "ecmwf_aifs025_single" to "ECMWF AIFS (AI model)",
        "icon_seamless" to "DWD ICON (Germany)",
        "ukmo_seamless" to "UK Met Office",
        "meteofrance_seamless" to "Météo-France",
        "jma_seamless" to "JMA (Japan)")
    /** The model chosen in Settings. Best Match picks one for each place. */
    @Volatile var model = "best_match"
    fun modelPart() = if (model == "best_match") "" else "&models=$model"
    private fun unitPart(imperial: Boolean) = if (imperial) "&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""

    private const val CURRENT = "temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m"
    private const val HOURLY = "temperature_2m,apparent_temperature,weather_code,is_day,precipitation_probability,precipitation,rain,showers,snowfall,relative_humidity_2m,wind_speed_10m,wind_gusts_10m,cloud_cover,surface_pressure,visibility,dew_point_2m,uv_index,cape,snow_depth"
    private const val DAILY = "weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min,sunrise,sunset,uv_index_max,precipitation_sum,rain_sum,showers_sum,snowfall_sum,precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max"

    /** One request for many cities: asking for each city on its own would soon hit the provider's limit. */
    fun forecasts(places: List<Place>, imperial: Boolean): List<JSONObject> {
        if (places.isEmpty()) return emptyList()
        val a = list("https://api.open-meteo.com/v1/forecast?latitude=${places.joinToString(",") { "${it.lat}" }}&longitude=${places.joinToString(",") { "${it.lon}" }}" +
            "&timezone=auto&forecast_days=14&past_days=1${unitPart(imperial)}${modelPart()}&current=$CURRENT&hourly=$HOURLY&daily=$DAILY")
        val out = (0 until a.length()).map { clean(a.getJSONObject(it)) }
        if (out.all { (it.optJSONObject("daily")?.optJSONArray("time")?.length() ?: 0) == 0 }) throw IOException("This forecast model has no data right now")
        return out
    }

    /** Some models leave out the current reading or stop after a few days. Fills in the first, cuts off the second. */
    fun clean(j: JSONObject): JSONObject {
        val hourly = j.optJSONObject("hourly"); val daily = j.optJSONObject("daily")
        addShowers(hourly, "rain", "showers"); addShowers(daily, "rain_sum", "showers_sum")
        cutBlank(hourly, "temperature_2m"); cutBlank(daily, "temperature_2m_max")
        val c = j.optJSONObject("current") ?: JSONObject().also { j.put("current", it) }
        val times = hourly?.optJSONArray("time"); val n = times?.length() ?: 0
        if (c.optString("time").isBlank() && n > 0)
            c.put("time", LocalDateTime.ofEpochSecond(System.currentTimeMillis() / 1000 + j.optLong("utc_offset_seconds"), 0, ZoneOffset.UTC).toString().take(16))
        val hour = c.optString("time").take(13)
        val now = (0 until n).firstOrNull { times!!.optString(it).take(13) >= hour } ?: 0
        for (key in CURRENT.split(",")) if (c.optDouble(key, Double.NaN).isNaN()) {
            // The nearest hour that has a value.
            val near = hourly?.optJSONArray(key)?.let { v -> (0 until v.length()).filter { !v.optDouble(it, Double.NaN).isNaN() }.minByOrNull { abs(it - now) }?.let { v.optDouble(it) } }
            if (near != null) c.put(key, near) else c.remove(key)
        }
        return j
    }
    /** The provider's "rain" leaves out showers: add them once, then drop the extra field. */
    private fun addShowers(o: JSONObject?, rain: String, showers: String) {
        val s = o?.optJSONArray(showers) ?: return; val r = o.optJSONArray(rain)
        if (r != null) for (i in 0 until minOf(r.length(), s.length())) {
            val more = s.optDouble(i, Double.NaN)
            if (!more.isNaN()) r.put(i, round((r.optDouble(i, 0.0) + more) * 100) / 100)
        }
        o.remove(showers)
    }
    private fun cutBlank(o: JSONObject?, key: String) {
        val ref = o?.optJSONArray(key) ?: return
        var n = ref.length(); while (n > 0 && ref.optDouble(n - 1, Double.NaN).isNaN()) n--
        if (n < ref.length()) for (k in o.keys().asSequence().toList()) o.optJSONArray(k)?.let { a -> while (a.length() > n) a.remove(a.length() - 1) }
    }

    /** One past day from the weather archive. */
    fun pastDay(p: Place, date: String, imperial: Boolean): JSONObject =
        json("https://archive-api.open-meteo.com/v1/archive?latitude=${p.lat}&longitude=${p.lon}&start_date=$date&end_date=$date&timezone=auto${unitPart(imperial)}" +
            "&daily=temperature_2m_max,temperature_2m_min,rain_sum,snowfall_sum,wind_speed_10m_max,weather_code")

    /** Air quality now and for five days, with the part each pollutant plays. */
    fun air(p: Place): JSONObject {
        val kinds = listOf("pm2_5", "pm10", "ozone", "nitrogen_dioxide", "sulphur_dioxide", "carbon_monoxide")
        return json("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${p.lat}&longitude=${p.lon}&current=us_aqi,${kinds.joinToString(",")},${kinds.joinToString(",") { "us_aqi_$it" }}&hourly=us_aqi&forecast_days=5&timezone=auto")
    }

    // ---------- Places ----------
    /** Cities from Open-Meteo together with towns, villages and districts from OpenStreetMap. */
    fun search(q: String): List<Place> {
        val query = q.trim(); if (query.length < 2) return emptyList()
        val enc = URLEncoder.encode(query, "UTF-8")
        val cities = runCatching {
            val a = json("https://geocoding-api.open-meteo.com/v1/search?name=$enc&count=20&language=en").optJSONArray("results") ?: JSONArray()
            (0 until a.length()).map { val x = a.getJSONObject(it); Place(label(x.optString("name"), x.optString("admin1"), x.optString("country")), x.getDouble("latitude"), x.getDouble("longitude")) }
        }
        val towns = runCatching {
            val a = list("https://nominatim.openstreetmap.org/search?q=$enc&format=jsonv2&limit=20&addressdetails=1&accept-language=en")
            (0 until a.length()).mapNotNull { town(a.optJSONObject(it) ?: return@mapNotNull null) }
        }
        if (cities.isFailure && towns.isFailure) throw IOException("Search unavailable")
        val out = mutableListOf<Place>()
        // Both services know most cities, at slightly different spots.
        for (p in cities.getOrDefault(emptyList()) + towns.getOrDefault(emptyList()))
            if (out.none { it.name.substringBefore(",").equals(p.name.substringBefore(","), true) && distKm(it.lat, it.lon, p.lat, p.lon) < 12 }) out += p
        val want = query.lowercase()
        return out.sortedBy { val n = it.name.substringBefore(",").lowercase(); if (n == want) 0 else if (n.startsWith(want)) 1 else if (want in n) 2 else 3 }.take(25)
    }
    private fun label(vararg parts: String) = parts.filter { it.isNotBlank() }.distinct().joinToString(", ")
    private fun town(x: JSONObject): Place? {
        val address = x.optJSONObject("address")
        fun first(vararg keys: String) = keys.firstNotNullOfOrNull { address?.optString(it)?.ifBlank { null } } ?: ""
        // A district keeps its own name: Scarborough, not Toronto.
        val name = (if (x.optString("category") in listOf("place", "boundary")) x.optString("name") else "")
            .ifBlank { first("city", "town", "village", "hamlet", "municipality", "suburb", "neighbourhood", "county") }.ifBlank { x.optString("name") }
        if (name.isBlank()) return null
        return Place(label(name, first("city", "town", "village", "municipality"), first("state", "province", "region", "county"), first("country")),
            x.optString("lat").toDoubleOrNull() ?: return null, x.optString("lon").toDoubleOrNull() ?: return null)
    }
    /** The town at a spot, or empty when it cannot be found. */
    fun townAt(lat: Double, lon: Double): String {
        runCatching {
            val a = json("https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$lat&lon=$lon&zoom=10&addressdetails=1").optJSONObject("address")
            for (k in listOf("city", "town", "village", "municipality", "county")) a?.optString(k)?.ifBlank { null }?.let { return it }
        }
        return nearTown(lat, lon)
    }
    fun nearTown(lat: Double, lon: Double) = runCatching {
        val j = json("https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=$lat&longitude=$lon&localityLanguage=en")
        j.optString("city").ifBlank { j.optString("locality") }.ifBlank { j.optString("principalSubdivision") }
    }.getOrDefault("")
}
