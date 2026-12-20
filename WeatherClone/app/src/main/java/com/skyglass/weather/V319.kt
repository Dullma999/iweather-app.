package com.skyglass.weather

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.*

// ---------- Background notifications (alerts + rain + saved routes) ----------
class AlertWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val ctx = applicationContext
        val prefs = Data.prefs(ctx)
        prefs.edit().putLong("last_bg_check", System.currentTimeMillis()).apply()
        if (!prefs.getBoolean("alerts_on", false)) {
            prefs.edit().putString("last_bg_result", "Alerts are off").apply()
            return Result.success()
        }
        var posted = 0
        return try {
            val saved = prefs.getString("cities_ordered", null)?.split("\n")?.filter { it.isNotBlank() }
                ?.mapNotNull { val a = it.split("|"); if (a.size == 3) runCatching { Place(a[0], a[1].toDouble(), a[2].toDouble()) }.getOrNull() else null }
                ?: emptyList()
            val places = (listOf(Data.place(ctx)) + saved).map { Data.displayPlace(ctx, it) }.distinctBy { "${it.lat},${it.lon}" }
            Alerts.fetchFor(places).forEach {
                if (Alerts.post(ctx, it.id, "⚠ " + it.title, it.area + " · " + it.source)) posted++
            }
            val place = Data.place(ctx)
            val rs = runCatching { rainStartingInMinutes(place) }.getOrNull()
            if (rs != null && Alerts.post(
                ctx, "rain:${place.name}:${System.currentTimeMillis() / 3600000}",
                "🌧 Rain starting in ~$rs min",
                "Precipitation expected soon in ${place.name.substringBefore(",")} (Open-Meteo)."
            )) posted++
            // Saved-route weather: alerts at both ends of each saved route.
            val routes = prefs.getString("saved_routes", "")!!.split("\n").filter { it.isNotBlank() }
            for (entry in routes.take(4)) {
                val f = entry.split("\t")
                if (f.size != 6) continue
                val pts = listOf(
                    Place(f[0], f[1].toDouble(), f[2].toDouble()),
                    Place(f[3], f[4].toDouble(), f[5].toDouble())
                )
                Alerts.fetchFor(pts).forEach {
                    if (Alerts.post(ctx, "route:" + it.id, "🚛 Route alert: " + it.title,
                        "${f[0].substringBefore(",")} → ${f[3].substringBefore(",")} · " + it.area)) posted++
                }
            }
            prefs.edit().putString("last_bg_result",
                if (!Alerts.canPost(ctx)) "Notification permission not granted"
                else if (posted > 0) "$posted notification(s) posted" else "Checked — nothing new").apply()
            Result.success()
        } catch (e: Exception) {
            prefs.edit().putString("last_bg_result", "Check failed — will retry").apply()
            Result.retry()
        }
    }
    companion object {
        fun schedule(c: Context) {
            // 30 min is WorkManager's minimum periodic interval. UPDATE (not
            // KEEP) so interval changes actually replace the old schedule.
            val req = PeriodicWorkRequestBuilder<AlertWorker>(30, TimeUnit.MINUTES, 10, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork(
                "weather-alerts-bg", ExistingPeriodicWorkPolicy.UPDATE, req)
        }
        fun runNow(c: Context) {
            val req = OneTimeWorkRequestBuilder<AlertWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(c).enqueueUniqueWork(
                "weather-alerts-now", ExistingWorkPolicy.REPLACE, req)
        }
    }
}

// ---------- Helpers ----------
private fun hourIndex(h: JSONObject, c: JSONObject): Int {
    val times = h.optJSONArray("time") ?: return 0
    val now = c.optString("time").take(13)
    return (0 until times.length()).firstOrNull { times.optString(it).take(13) == now } ?: 0
}
private fun hv(h: JSONObject, key: String, i: Int): Double =
    h.optJSONArray(key)?.optDouble(i, Double.NaN) ?: Double.NaN

@Composable
private fun AsyncLines(title: String, key: Any, summary: String = "Tap to view", defaultExpanded: Boolean = false, load: () -> List<String>) {
    InfoTile(title, summary, defaultExpanded) { AsyncLinesBody(key, load) }
}
@Composable
private fun AsyncLinesBody(key: Any, load: () -> List<String>) {
    val lines by produceState<List<String>?>(null, key) {
        value = withContext(Dispatchers.IO) { runCatching { load() }.getOrDefault(listOf("Unavailable right now — check connection.")) }
    }
    val l = lines
    if (l == null) Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Loading…")
    } else for (line in l) Text(line, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.padding(vertical = 2.dp))
}

// ---------- v3.19 cards ----------
@Composable
fun V319Cards(place: Place, c: JSONObject, h: JSONObject?, d: JSONObject?, air: JSONObject?,
              imperial: Boolean, speedUnit: String, todayIdx: Int, onCameras: () -> Unit) {
    if (h == null) return
    val ctx = LocalContext.current
    val prefs = remember { Data.prefs(ctx) }
    val idx = hourIndex(h, c)
    val times = h.optJSONArray("time")
    fun tLabel(i: Int) = times?.optString(i)?.takeLast(5) ?: ""

    // Confederation Bridge status — PEI locations only. Official Strait
    // Crossing site (confederationbridge.com) server-renders live status,
    // advisory and a wind table updated every 6 minutes; parse that.
    // Never invent a status: if parsing fails, link to the official page.
    if (place.lat in 45.95..47.15 && place.lon in -64.55..-61.85) {
        var bridgeSummary by remember(place.lat, place.lon) {
            mutableStateOf(prefs.getString("bridge_summary", "Tap for live bridge status") ?: "Tap for live bridge status")
        }
        AsyncLines("CONFEDERATION BRIDGE · PEI", place.lat to place.lon, bridgeSummary, defaultExpanded = true) {
            val out = mutableListOf<String>()
            try {
                val html = Data.getText("https://www.confederationbridge.com/")
                val text = html.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ")
                    .replace(Regex("\\s+"), " ")
                val status = Regex("Confederation Bridge is currently ([^.]+)\\.").find(text)?.groupValues?.get(1)?.trim()
                val traffic = Regex("(Traffic is running smoothly|Traffic[^.]{0,60}(?:slow|delay|stopped)[^.]*\\.)", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.get(1)?.trim()
                val advisory = Regex("Advisory to travellers (.+?) (?:Current Wind Speed|Notice:)").find(text)?.groupValues?.get(1)?.trim()
                val wind = Regex("(\\d{2}/\\d{2}/\\d{4} \\d{2}:\\d{2}:\\d{2} [AP]M) (-?\\d+)°C (\\d+) km/h (\\d+) km/h ([A-Z]{1,3})").find(text)
                if (status != null) {
                    out.add("🌉 Bridge " + status.replaceFirstChar { it.uppercase() })
                    bridgeSummary = "🌉 " + status.replaceFirstChar { it.uppercase() } +
                        (wind?.let { " · wind ${it.groupValues[3]} km/h, gusts ${it.groupValues[4]}" } ?: "")
                    prefs.edit().putString("bridge_summary", bridgeSummary).apply()
                }
                if (traffic != null) out.add(traffic)
                if (!advisory.isNullOrBlank() && advisory.length < 220) out.add("Advisory: $advisory")
                if (wind != null) {
                    out.add("Wind at bridge: ${wind.groupValues[3]} km/h ${wind.groupValues[5]}, gusts ${wind.groupValues[4]} km/h, ${wind.groupValues[2]}°C")
                    out.add("Updated ${wind.groupValues[1]} (official, every 6 min)")
                    val gust = wind.groupValues[4].toIntOrNull() ?: 0
                    if (gust >= 70) out.add("⚠ High gusts — high-sided vehicles may be restricted; check official status before crossing.")
                }
                if (out.isEmpty()) out.add("Status unavailable in app right now — tap official link below.")
            } catch (e: Exception) {
                out.add("Could not load official bridge status — check connection, or open the official page below.")
            }
            out.add("Official: confederationbridge.com · 1-888-432-5897")
            out
        }
    }

    // Winter driving index + hourly driving score (real forecast values)
    fun driveScore(i: Int): Int {
        var s = 100.0
        val gust = hv(h, "wind_gusts_10m", i); val gustKmh = if (imperial) gust / 0.621371 else gust
        val precip = hv(h, "precipitation", i); val snow = hv(h, "snowfall", i)
        val vis = hv(h, "visibility", i) / 1000.0; val code = h.num("weather_code", i)
        val tempC = hv(h, "temperature_2m", i).let { if (imperial) (it - 32) * 5 / 9 else it }
        if (!gustKmh.isNaN()) s -= max(0.0, gustKmh - 40) * 0.8
        if (!precip.isNaN()) s -= precip * 12
        if (!snow.isNaN()) s -= snow * 25
        if (!vis.isNaN() && vis < 5) s -= (5 - vis) * 8
        if (code in listOf(56, 57, 66, 67)) s -= 35
        if (code in 95..99) s -= 25
        if (tempC in -3.0..1.0 && !precip.isNaN() && precip > 0) s -= 15
        return s.roundToInt().coerceIn(0, 100)
    }
    val next12 = (idx until min(idx + 12, times?.length() ?: 0)).toList()
    if (next12.isNotEmpty()) {
        val scores = next12.map { driveScore(it) }
        val best = next12[scores.indexOf(scores.max())]
        val worst = next12[scores.indexOf(scores.min())]
        val winter = 100 - scores.take(6).average().roundToInt()
        InfoTile("WINTER DRIVING INDEX · DRIVING SCORE", "Risk "+when{winter>=55->"HIGH";winter>=30->"MODERATE";winter>=12->"LOW";else->"MINIMAL"}+" · score now ${scores.first()}/100", defaultExpanded = true) {
            Text("Winter driving risk (next 6 h): " + when {
                winter >= 55 -> "HIGH"; winter >= 30 -> "MODERATE"; winter >= 12 -> "LOW"; else -> "MINIMAL"
            } + "  ·  score now ${scores.first()}/100", fontSize = 17.sp, fontWeight = FontWeight.Medium,
                color = if (winter >= 30) LocalWx.current.warn else LocalWx.current.fg)
            Text("Best hour to drive: ${tLabel(best)} (${scores.max()}/100) · Worst: ${tLabel(worst)} (${scores.min()}/100)",
                fontSize = 15.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (k in next12.indices step 2) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tLabel(next12[k]), fontSize = 11.sp, color = LocalWx.current.dim)
                    Text("${scores[k]}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        color = when { scores[k] >= 80 -> LocalWx.current.good; scores[k] >= 55 -> LocalWx.current.warn; else -> LocalWx.current.bad })
                }
            }
            Text("From forecast wind gusts, precipitation, snow, visibility, freezing rain and temperature.", fontSize = 12.sp, color = LocalWx.current.dim)
        }
    }

    // Road conditions (Ontario/NB 511 incidents & closures, same built-in
    // keys) — small tile by default (Prem's choice); summary shows the
    // nearest incident/count from the last load, cached in prefs.
    var roadSummary by remember(place.lat, place.lon) {
        mutableStateOf(prefs.getString("road_summary", "511 incidents & closures near you") ?: "511 incidents & closures near you")
    }
    AsyncLines("ROAD CONDITIONS · 511 INCIDENTS NEARBY", place.lat to place.lon, roadSummary) {
        val out = mutableListOf<String>()
        var incidentCount = 0; var nearestKm = Double.NaN
        val onKey = BuildConfig.ON511_KEY.ifBlank { prefs.getString("key_511on", "") ?: "" }
        val nbKey = BuildConfig.NB511_KEY.ifBlank { prefs.getString("key_511nb", "") ?: "" }
        fun load511(host: String, key: String, label: String) {
            if (key.isBlank()) return
            val arr = Data.getArray("https://$host/api/v2/get/event?key=$key&format=json&lang=en")
            val items = mutableListOf<Pair<Double, String>>()
            val seen = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val lat = e.optDouble("Latitude", Double.NaN); val lon = e.optDouble("Longitude", Double.NaN)
                if (lat.isNaN() || lon.isNaN()) continue
                val dist = distKm(place.lat, place.lon, lat, lon)
                if (dist > 150) continue
                // Active only: drop expired events when an end date is present.
                val endRaw = listOf("EndDate","endDate","EndTime","endTime","PlannedEndDate")
                    .firstNotNullOfOrNull { k -> e.optString(k).takeIf { it.isNotBlank() } }
                val endMs = endRaw?.let { raw ->
                    runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrNull()
                        ?: raw.toLongOrNull()?.let { if (it < 100000000000L) it * 1000 else it }
                }
                if (endMs != null && endMs < System.currentTimeMillis()) continue
                // Dedupe: same event repeated / both directions at one spot.
                val dedupeKey = listOf("ID","Id","id","EventID","eventId")
                    .firstNotNullOfOrNull { k -> e.optString(k).takeIf { it.isNotBlank() } }
                    ?: ("%.3f,%.3f|".format(lat, lon) + e.optString("RoadwayName") + "|" +
                        e.optString("EventType") + "|" + e.optString("Description").take(60))
                if (!seen.add(dedupeKey)) continue
                val road = e.optString("RoadwayName").ifBlank { e.optString("roadwayName") }
                val desc = e.optString("Description").ifBlank { e.optString("description") }
                val type = e.optString("EventType").ifBlank { e.optString("eventType") }
                items += dist to "• ${Units.distKm(dist,imperial)} · $label ${listOf(road, type).filter { it.isNotBlank() }.joinToString(" · ")}${if (desc.isNotBlank()) " — " + desc.take(140) else ""}"
            }
            incidentCount += items.size
            items.minOfOrNull { it.first }?.let { if (nearestKm.isNaN() || it < nearestKm) nearestKm = it }
            out += items.sortedBy { it.first }.take(6).map { it.second }
        }
        runCatching { load511("511on.ca", onKey, "Ontario 511") }
        runCatching { load511("511.gnb.ca", nbKey, "NB 511") }
        if (onKey.isNotBlank()) runCatching {
            val rc = Data.getArray("https://511on.ca/api/v3/get/roadconditions?key=$onKey&format=json&lang=en")
            val bad = mutableListOf<String>()
            for (i in 0 until rc.length()) {
                val e = rc.optJSONObject(i) ?: continue
                val conds = e.optJSONArray("Condition")
                val text = (0 until (conds?.length() ?: 0)).joinToString(", ") { conds!!.optString(it) }
                if (text.isNotBlank() && !text.contains("bare", true) && !text.contains("dry", true))
                    bad += "• ${e.optString("RoadwayName")} ${e.optString("LocationDescription").take(60)}: $text"
            }
            if (bad.isNotEmpty()) { out += "Ontario road conditions (not bare/dry):"; out += bad.take(5) }
        }
        roadSummary = when {
            incidentCount > 0 -> "$incidentCount incident(s) within ${Units.distKm(150.0, imperial)} · nearest ${Units.distKm(nearestKm, imperial)}"
            onKey.isBlank() && nbKey.isBlank() -> "511 incidents & closures near you"
            else -> "No incidents within ${Units.distKm(150.0, imperial)}"
        }
        prefs.edit().putString("road_summary", roadSummary).apply()
        if (out.isEmpty()) out += if (onKey.isBlank() && nbKey.isBlank())
            "511 incident feed needs the built-in developer key (not in this build)."
        else "No reported incidents/closures within ${Units.distKm(150.0,imperial)} (Ontario/NB 511)."
        out
    }

    // Compare saved cities

    // Lightning risk from CAPE
    val capeVals = (idx until min(idx + 24, times?.length() ?: 0)).map { hv(h, "cape", it) }.filter { !it.isNaN() }
    if (capeVals.isNotEmpty()) {
        val capeMax = capeVals.max()
        InfoTile("LIGHTNING RISK · NEXT 24 H", "CAPE max ${capeMax.roundToInt()} J/kg") {
            Text(when {
                capeMax >= 2500 -> "⚠ High instability (CAPE ${capeMax.roundToInt()} J/kg) — strong thunderstorms possible."
                capeMax >= 1000 -> "Moderate instability (CAPE ${capeMax.roundToInt()} J/kg) — thunderstorms possible."
                capeMax >= 300 -> "Slight instability (CAPE ${capeMax.roundToInt()} J/kg) — isolated showers/storms possible."
                else -> "Low instability (CAPE ${capeMax.roundToInt()} J/kg) — thunderstorms unlikely."
            }, fontSize = 15.sp, lineHeight = 22.sp)
        }
    }

    // Wildfire smoke from PM2.5
    val pm25 = air?.optJSONObject("current")?.optDouble("pm2_5", Double.NaN)
    if (pm25 != null && !pm25.isNaN()) InfoTile("WILDFIRE SMOKE · PM2.5", "PM2.5 ${pm25.roundToInt()} µg/m³") {
        Text("PM2.5 ${pm25.roundToInt()} µg/m³ — " + when {
            pm25 >= 75 -> "⚠ heavy smoke likely; limit outdoor exertion, keep cab filter on recirculate."
            pm25 >= 35 -> "smoke/haze possible; sensitive people take care."
            pm25 >= 12 -> "light haze possible."
            else -> "air is clean; no significant smoke."
        }, fontSize = 15.sp, lineHeight = 22.sp)
        Text("Open-Meteo air quality (CAMS).", fontSize = 12.sp, color = LocalWx.current.dim)
    }

    val savedCities = remember {
        (prefs.getString("cities_ordered", null)?.split("\n")?.filter { it.isNotBlank() }
            ?.mapNotNull { val a = it.split("|"); if (a.size == 3) runCatching { Place(a[0], a[1].toDouble(), a[2].toDouble()) }.getOrNull() else null }
            ?: emptyList()).distinctBy { "${it.lat},${it.lon}" }
    }
    if (savedCities.size >= 2) AsyncLines("COMPARE CITIES", savedCities.map { it.name }.joinToString(), "Saved cities side by side") {
        savedCities.take(6).map { p ->
            runCatching {
                val j = Data.get("https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}&current=temperature_2m,weather_code,wind_speed_10m&daily=temperature_2m_max,temperature_2m_min&forecast_days=1")
                val cur = j.optJSONObject("current"); val dy = j.optJSONObject("daily")
                "${p.name.substringBefore(",")}: ${cur?.optDouble("temperature_2m")?.roundToInt()}° ${Data.condition(cur?.optInt("weather_code") ?: -1)} · H:${dy?.num("temperature_2m_max", 0)}° L:${dy?.num("temperature_2m_min", 0)}° · wind ${cur?.optDouble("wind_speed_10m")?.roundToInt()} $speedUnit"
            }.getOrDefault("${p.name.substringBefore(",")}: unavailable")
        }
    }

    // Saved stops (rest / fuel) weather
    var stops by remember { mutableStateOf(prefs.getString("saved_stops", "")!!.split("\n").filter { it.isNotBlank() }) }
    InfoTile("REST / FUEL STOPS", if(stops.isEmpty())"Save your regular stops" else "${stops.size} saved stop(s)") {
        if (stops.isEmpty()) Text("Save places you stop at to see tonight's weather there.", fontSize = 15.sp)
        for (entry in stops) {
            val a = entry.split("|")
            if (a.size == 3) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a[0].substringBefore(","), Modifier.weight(1f), fontSize = 16.sp)
                TextButton(onClick = { stops = stops - entry; prefs.edit().putString("saved_stops", stops.joinToString("\n")).apply() }) { Text("Remove") }
            }
        }
        TextButton(onClick = {
            val entry = "${place.name}|${place.lat}|${place.lon}"
            if (entry !in stops) { stops = stops + entry; prefs.edit().putString("saved_stops", stops.joinToString("\n")).apply() }
        }) { Text("☆ Save ${place.name.substringBefore(",")} as a stop") }
    }
    if (stops.isNotEmpty()) AsyncLines("STOPS · TONIGHT", stops.joinToString(), "Tonight at your saved stops") {
        stops.take(6).mapNotNull { entry ->
            val a = entry.split("|"); if (a.size != 3) return@mapNotNull null
            runCatching {
                val j = Data.get("https://api.open-meteo.com/v1/forecast?latitude=${a[1]}&longitude=${a[2]}&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}&current=temperature_2m,weather_code&daily=temperature_2m_min,snowfall_sum,precipitation_sum,wind_gusts_10m_max&forecast_days=2")
                val cur = j.optJSONObject("current"); val dy = j.optJSONObject("daily")
                "${a[0].substringBefore(",")}: now ${cur?.optDouble("temperature_2m")?.roundToInt()}° ${Data.condition(cur?.optInt("weather_code") ?: -1)} · overnight low ${dy?.num("temperature_2m_min", 0)}° · snow ${Units.snowCm(dy?.optJSONArray("snowfall_sum")?.optDouble(0) ?: 0.0, imperial)} · gusts ${dy?.num("wind_gusts_10m_max", 0)} $speedUnit"
            }.getOrDefault("${a[0].substringBefore(",")}: unavailable")
        }
    }

    // Historical day (Open-Meteo archive)
    AsyncLines("ON THIS DAY LAST YEAR", place.lat to place.lon, "Last year on this date") {
        val date = LocalDate.now().minusYears(1)
        val j = Data.get("https://archive-api.open-meteo.com/v1/archive?latitude=${place.lat}&longitude=${place.lon}&start_date=$date&end_date=$date&daily=temperature_2m_max,temperature_2m_min,precipitation_sum,snowfall_sum,weather_code&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}")
        val dy = j.optJSONObject("daily")
        listOf("${place.name.substringBefore(",")} on $date: H:${dy?.num("temperature_2m_max", 0)}° L:${dy?.num("temperature_2m_min", 0)}° · precip ${Units.precipMm(dy?.optJSONArray("precipitation_sum")?.optDouble(0) ?: 0.0, imperial)} · snow ${Units.snowCm(dy?.optJSONArray("snowfall_sum")?.optDouble(0) ?: 0.0, imperial)} (Open-Meteo archive/ERA5)")
    }

    // Aurora (NOAA OVATION) + Kp
    AsyncLines("AURORA FORECAST · NOAA", place.lat to place.lon, "Northern lights chance + Kp") {
        val kpArr = Data.getArray("https://services.swpc.noaa.gov/products/noaa-planetary-k-index.json")
        var kp = Double.NaN
        for (i in 0 until kpArr.length()) {
            val row = kpArr.optJSONObject(i) ?: continue
            val v = row.optDouble("Kp", Double.NaN); if (!v.isNaN()) kp = v
        }
        val ov = Data.get("https://services.swpc.noaa.gov/json/ovation_aurora_latest.json")
        val coords = ov.optJSONArray("coordinates")
        var best = 0.0
        for (i in 0 until (coords?.length() ?: 0)) {
            val pt = coords!!.optJSONArray(i) ?: continue
            var lon = pt.optDouble(0); if (lon > 180) lon -= 360
            val lat = pt.optDouble(1); val v = pt.optDouble(2)
            if (abs(lat - place.lat) < 3 && abs(lon - place.lon) < 5 && v > best) best = v
        }
        listOf(
            "Aurora probability near ${place.name.substringBefore(",")}: ${best.roundToInt()}% (NOAA OVATION, next ~30 min)",
            "Planetary Kp index: ${if (kp.isNaN()) "—" else "%.1f".format(kp)}" + when {
                kp >= 6 -> " — geomagnetic storm; aurora possible well south, dark sky needed."
                kp >= 4 -> " — active; aurora possible in northern areas."
                else -> " — quiet."
            }
        )
    }

    // Camera favourites entry
    val favCount = remember { prefs.getStringSet("cam_favs", emptySet())!!.size }
    Glass("CAMERA FAVOURITES", onClick = onCameras, modifier = Modifier.fillMaxWidth(.485f)) {
        Text(if (favCount > 0) "★ $favCount favourite(s) — tap to open" else "☆ Star cameras for one-tap access", fontSize = 15.sp)
    }
}
