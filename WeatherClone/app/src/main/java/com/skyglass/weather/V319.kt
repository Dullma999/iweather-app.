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
        val result = check()
        // Camera pictures come last, so a slow camera never delays a warning.
        if (!inputData.getBoolean("fromApp", false)) runCatching { CamFrames.recordStarred(applicationContext) }
        return result
    }
    private fun check(): Result {
        val ctx = applicationContext
        val prefs = Data.prefs(ctx)
        prefs.edit().putLong("last_bg_check", System.currentTimeMillis()).apply()
        // With the app open, the app itself loads the forecasts.
        if(!inputData.getBoolean("fromApp",false)&&prefs.getBoolean("dash_background",true)&&System.currentTimeMillis()>prefs.getLong("om_backoff_until",0L)){
            val cities=prefs.getString("cities_ordered","").orEmpty().lines().mapNotNull{
                val a=it.split("|")
                if(a.size==3)runCatching{Place(a[0],a[1].toDouble(),a[2].toDouble())}.getOrNull() else null
            }
            val imp=Units.imperial(ctx)
            val stale=(listOf(Data.place(ctx))+cities).distinctBy{Data.key(it)}.filter{Data.cacheAgeMs(ctx,it)>3600000L}
            runCatching{
                for(batch in stale.chunked(15)){
                    val results=Data.forecastAll(batch,imp)
                    batch.zip(results).forEach{(city,j)->
                        if(kotlin.math.abs(j.optDouble("latitude")-city.lat)<0.6&&kotlin.math.abs(j.optDouble("longitude")-city.lon)<0.6&&j.has("hourly"))Data.storeCache(ctx,city,j,imp)
                    }
                }
            }
        }
        if (!prefs.getBoolean("alerts_on", false)) {
            prefs.edit().putString("last_bg_result", "Alerts are off").apply()
            return Result.success()
        }
        var posted = 0
        return try {
            val saved = prefs.getString("cities_ordered", null)?.split("\n")?.filter { it.isNotBlank() }
                ?.mapNotNull { val a = it.split("|"); if (a.size == 3) runCatching { Place(a[0], a[1].toDouble(), a[2].toDouble()) }.getOrNull() else null }
                ?: emptyList()
            // Default: My Location only (Prem: 30 saved incl. other
            // countries). All saved only if Settings toggle is on.
            val allSaved = prefs.getBoolean("notif_all_saved", false)
            val gps = prefs.getString("gps_city", "")?.split("|")?.takeIf { it.size == 3 }
                ?.let { runCatching { Place("My Location (${it[0]})", it[1].toDouble(), it[2].toDouble()) }.getOrNull() }
            val myLoc = gps ?: Data.displayPlace(ctx, Data.place(ctx))
            val places = if (allSaved) (listOf(myLoc) + saved).map { Data.displayPlace(ctx, it) }.distinctBy { "${it.lat},${it.lon}" }
                else listOf(myLoc)
            val check = Alerts.fetchFor(places)
            check.alerts.filter { !it.nearby }.forEach {
                if (Alerts.postAlert(ctx, it)) posted++
            }
            val rainPlaces = places.take(12)
            // Rain + snow, starting + ending, with times and a small ding.
            var rainFailed = false
            for (place in rainPlaces) runCatching { precipEvents(place, android.text.format.DateFormat.is24HourFormat(ctx)) }
                .onFailure { rainFailed = true }.getOrDefault(emptyList()).forEach { if (Alerts.postPrecip(ctx, it)) posted++ }
            // Saved-route weather: alerts at both ends of each saved route.
            val routes = prefs.getString("saved_routes", "")!!.split("\n").filter { it.isNotBlank() }
            for (entry in if (allSaved || prefs.getBoolean("dash_route_risks", false)) routes.take(4) else emptyList()) {
                val f = entry.split("\t")
                if (f.size != 6) continue
                val pts = listOf(
                    Place(f[0], f[1].toDouble(), f[2].toDouble()),
                    Place(f[3], f[4].toDouble(), f[5].toDouble())
                )
                if(prefs.getBoolean("dash_route_risks",false))runCatching{
                    var risk:String?=null
                    val now=System.currentTimeMillis()
                    planRoute(pts[0],pts[1],9,prefs.getFloat("route_speed_kmh",90f).toDouble(),now/1000,Units.imperial(ctx)){if(risk==null)risk=it}
                    risk?.let{if(Alerts.post(ctx,"risk:${entry.hashCode()}:${now/10800000}","Route estimate · departing now",f[0].substringBefore(",")+" → "+f[3].substringBefore(",")+" · "+it))posted++}
                }
                Alerts.fetchFor(pts).alerts.filter { !it.nearby }.forEach {
                    if (Alerts.post(ctx, it.id, "🚛 Route alert: " + it.title,
                        "${f[0].substringBefore(",")} → ${f[3].substringBefore(",")} · " + it.area, until = it.until, place = it.place)) posted++
                }
            }
            prefs.edit().putString("last_bg_result",
                if (!Alerts.canPost(ctx)) "Notification permission not granted"
                else if (Alerts.channelOff(ctx, false) || Alerts.channelOff(ctx, true)) "A GlassSky notification category is turned off in Android settings"
                else if (posted > 0) "$posted notification(s) posted"
                else if (check.state == AlertState.FAILED) "Alert service unreachable — will retry"
                else if (rainFailed) "Rain/snow timing unavailable — will retry" else "Checked — nothing new").apply()
            Result.success()
        } catch (e: Exception) {
            prefs.edit().putString("last_bg_result", "Check failed — will retry").apply()
            Result.retry()
        }
    }
    companion object {
        fun schedule(c: Context) {
            // Every 30 min: rain/snow events are announced up to 45 min ahead. UPDATE (not
            // KEEP) so interval changes actually replace the old schedule.
            val req = PeriodicWorkRequestBuilder<AlertWorker>(30, TimeUnit.MINUTES, 10, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork(
                "weather-alerts-bg", ExistingPeriodicWorkPolicy.UPDATE, req)
        }
        fun runNow(c: Context) {
            val req = OneTimeWorkRequestBuilder<AlertWorker>().setInputData(workDataOf("fromApp" to true))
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

/** One card for everything about the road: ice, snow, freezing rain and the driving score. */
@Composable
fun RoadTile(c: JSONObject, h: JSONObject, imperial: Boolean, speedUnit: String) {
    val idx = hourIndex(h, c)
    val times = h.optJSONArray("time")
    val h24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    fun tLabel(i: Int) = times?.optString(i)?.takeLast(5)?.let { if (h24) it else clockLabel(isoMinutes(it), false).replace(":00", "") } ?: ""

    // Hourly driving score from real forecast values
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
        val risk = 100 - scores.take(6).average().roundToInt()
        val ice = iceRisk(c, h, imperial); val winter = winterAhead(h, c)
        val summary = listOfNotNull(
            when (ice) { 2 -> "⚠ Black ice likely"; 1 -> "⚠ Black ice possible"; else -> null },
            if (winter.freezeHours > 0) "⚠ Freezing rain" else null,
            if (winter.snow24 > 0.05) "Snow ${Units.snowCm(winter.snow24, imperial)}" else null
        ).ifEmpty { listOf(when { risk >= 55 -> "Poor"; risk >= 30 -> "Take care"; risk >= 12 -> "Fair"; else -> "Good" }) }.joinToString(" · ")
        InfoTile("ROAD CONDITIONS", "$summary · score ${scores.first()}/100", defaultExpanded = ice > 0 || winter.freezeHours > 0 || winter.snow24 > 0.05) {
            Text(when (ice) {
                2 -> "Black ice risk is HIGH: near freezing, moist air and recent precipitation. Bridges and shaded spots freeze first."
                1 -> "Black ice or road frost possible: near freezing with moist air."
                else -> "Black ice risk is low right now."
            }, fontSize = 16.sp, lineHeight = 22.sp, color = if (ice > 0) LocalWx.current.warn else LocalWx.current.fg)
            WinterLines(h, winter, imperial)
            val upcoming = next12.take(6)
            listOfNotNull(
                upcoming.map { hv(h, "visibility", it) }.filter { it.isFinite() }.minOrNull()?.let { "lowest visibility " + Units.visKm(it / 1000.0, imperial) },
                upcoming.map { hv(h, "wind_gusts_10m", it) }.filter { it.isFinite() }.maxOrNull()?.let { "peak gust ${it.roundToInt()} $speedUnit" }
            ).takeIf { it.isNotEmpty() }?.let { Text("Next 6 hours: " + it.joinToString(" · "), fontSize = 15.sp, lineHeight = 21.sp) }
            Spacer(Modifier.height(8.dp))
            Text("Driving score by hour", fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(if (scores.max() == scores.min()) "About the same all day" else "Best ${tLabel(best)} (${scores.max()}/100) · Worst ${tLabel(worst)} (${scores.min()}/100)", fontSize = 14.sp, color = LocalWx.current.dim)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (k in next12.indices step 2) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tLabel(next12[k]), fontSize = 11.sp, color = LocalWx.current.dim)
                    Text("${scores[k]}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        color = when { scores[k] >= 80 -> LocalWx.current.good; scores[k] >= 55 -> LocalWx.current.warn; else -> LocalWx.current.bad })
                }
            }
            Text("Estimated from the forecast. Always judge the road yourself.", fontSize = 12.sp, color = LocalWx.current.dim)
        }
    }
}

// ---------- v3.19 cards ----------
@Composable
fun V319Cards(place: Place, c: JSONObject, h: JSONObject?, d: JSONObject?, imperial: Boolean, speedUnit: String) {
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
            mutableStateOf(prefs.getString("bridge_summary", null) ?: "Tap for live bridge status")
        }
        // An old status could send someone to a closed bridge: show it for an hour at most.
        val bridgeLine = if (System.currentTimeMillis() - prefs.getLong("bridge_time", 0L) < 3600000L) bridgeSummary else "Tap for live bridge status"
        AsyncLines("CONFEDERATION BRIDGE · PEI", place.lat to place.lon, bridgeLine, defaultExpanded = true) {
            val out = mutableListOf<String>()
            try {
                val text = bridgePage()
                val status = bridgeOpen(text)
                val traffic = Regex("(Traffic is running smoothly|Traffic[^.]{0,60}(?:slow|delay|stopped)[^.]*\\.)", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.get(1)?.trim()
                val advisory = Regex("Advisory to travellers (.+?) (?:Current Wind Speed|Notice:)").find(text)?.groupValues?.get(1)?.trim()
                val wind = bridgeWind(text)
                if (status != null) {
                    out.add("🌉 Bridge " + status.replaceFirstChar { it.uppercase() })
                    bridgeSummary = saveBridge(ctx, status, wind)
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

    // Lightning risk from CAPE
    val capeVals = (idx until min(idx + 24, times?.length() ?: 0)).map { hv(h, "cape", it) }.filter { !it.isNaN() }
    if (capeVals.isNotEmpty()) {
        val capeMax = capeVals.max()
        InfoTile("LIGHTNING · 24 HOURS", when { capeMax >= 2500 -> "⚠ High"; capeMax >= 1000 -> "Moderate"; capeMax >= 300 -> "Slight"; else -> "Low" }) {
            Text(when {
                capeMax >= 2500 -> "⚠ High instability (CAPE ${capeMax.roundToInt()} J/kg) — strong thunderstorms possible."
                capeMax >= 1000 -> "Moderate instability (CAPE ${capeMax.roundToInt()} J/kg) — thunderstorms possible."
                capeMax >= 300 -> "Slight instability (CAPE ${capeMax.roundToInt()} J/kg) — isolated showers/storms possible."
                else -> "Low instability (CAPE ${capeMax.roundToInt()} J/kg) — thunderstorms unlikely."
            }, fontSize = 15.sp, lineHeight = 22.sp)
        }
    }

    val savedCities = remember {
        (prefs.getString("cities_ordered", null)?.split("\n")?.filter { it.isNotBlank() }
            ?.mapNotNull { val a = it.split("|"); if (a.size == 3) runCatching { Place(a[0], a[1].toDouble(), a[2].toDouble()) }.getOrNull() else null }
            ?: emptyList()).distinctBy { "${it.lat},${it.lon}" }
    }
    if (savedCities.size >= 2) AsyncLines("COMPARE CITIES", savedCities.joinToString { it.name } + imperial, "Saved cities side by side") {
        savedCities.take(6).map { p ->
            runCatching {
                val j = Data.get("https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}&current=temperature_2m,weather_code,wind_speed_10m&daily=temperature_2m_max,temperature_2m_min&forecast_days=1${Data.modelParam()}")
                val cur = j.optJSONObject("current"); val dy = j.optJSONObject("daily")
                "${p.name.substringBefore(",")}: ${cur?.optDouble("temperature_2m")?.roundToInt()}° ${Data.condition(cur?.optInt("weather_code") ?: -1)} · H:${dy?.num("temperature_2m_max", 0)}° L:${dy?.num("temperature_2m_min", 0)}° · wind ${cur?.optDouble("wind_speed_10m")?.roundToInt()} $speedUnit"
            }.getOrDefault("${p.name.substringBefore(",")}: unavailable")
        }
    }

    // Saved stops (rest / fuel) weather
    var stops by remember { mutableStateOf(prefs.getString("saved_stops", "")!!.split("\n").filter { it.isNotBlank() }) }
    InfoTile("REST / FUEL STOPS", if(stops.isEmpty())"Save your regular stops" else "Next 12 hours at ${stops.size} saved " + if (stops.size == 1) "stop" else "stops") {
        if (stops.isNotEmpty()) AsyncLinesBody(stops.joinToString() + imperial) {
            stops.take(6).mapNotNull { entry ->
                val a = entry.split("|"); if (a.size != 3) return@mapNotNull null
                runCatching {
                    val j = Data.get("https://api.open-meteo.com/v1/forecast?latitude=${a[1]}&longitude=${a[2]}&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}&current=temperature_2m,weather_code&hourly=temperature_2m,snowfall,wind_gusts_10m&forecast_hours=12${Data.modelParam()}")
                    // The daily low is usually this morning's: use the coming hours instead.
                    val cur = j.optJSONObject("current"); val hr = j.getJSONObject("hourly")
                    fun next(key: String) = hr.optJSONArray(key).let { v -> (0 until (v?.length() ?: 0)).map { v!!.optDouble(it, Double.NaN) }.filter { it.isFinite() } }
                    "${a[0].substringBefore(",")}: now ${cur?.optDouble("temperature_2m")?.roundToInt()}° ${Data.condition(cur?.optInt("weather_code") ?: -1)} · next 12 h: low ${next("temperature_2m").minOrNull()?.roundToInt() ?: "—"}° · snow ${Units.snowCm(next("snowfall").sum(), imperial)} · gusts ${next("wind_gusts_10m").maxOrNull()?.roundToInt() ?: "—"} $speedUnit"
                }.getOrDefault("${a[0].substringBefore(",")}: unavailable")
            }
        }
        if (stops.isEmpty()) Text("Save places you stop at to see the next 12 hours there.", fontSize = 15.sp)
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
        }) { Text("☆ Save ${displayCity(place.name)} as a stop") }
    }
    // Aurora (NOAA OVATION) + Kp. Nearer the equator it is never in view.
    if (abs(place.lat) >= 35) AsyncLines("AURORA FORECAST · NOAA", place.lat to place.lon, "Northern lights chance + Kp") {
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
            "Aurora probability near ${displayCity(place.name)}: ${best.roundToInt()}% (NOAA OVATION, next ~30 min)",
            "Planetary Kp index: ${if (kp.isNaN()) "—" else "%.1f".format(kp)}" + when {
                kp >= 6 -> " — geomagnetic storm; aurora possible well south, dark sky needed."
                kp >= 4 -> " — active; aurora possible in northern areas."
                else -> " — quiet."
            }
        )
    }

}

// Official bridge status, shared by the home card and the widget.
private val bridgeWindRow = Regex("(\\d{2}/\\d{2}/\\d{4} \\d{2}:\\d{2}:\\d{2} [AP]M) (-?\\d+)°C (\\d+) km/h (\\d+) km/h ([A-Z]{1,3})")
internal fun bridgePage() = Data.getText("https://www.confederationbridge.com/").replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace(Regex("\\s+"), " ")
internal fun bridgeOpen(text: String) = Regex("Confederation Bridge is currently ([^.]+)\\.").find(text)?.groupValues?.get(1)?.trim()
internal fun bridgeWind(text: String) = bridgeWindRow.find(text)
internal fun saveBridge(ctx: Context, status: String, wind: MatchResult?): String {
    val summary = "🌉 " + status.replaceFirstChar { it.uppercase() } +
        (wind?.let { " · wind ${it.groupValues[3]} km/h, gusts ${it.groupValues[4]}" } ?: "")
    Data.prefs(ctx).edit().putString("bridge_summary", summary).putLong("bridge_time", System.currentTimeMillis()).apply()
    return summary
}
fun refreshBridge(ctx: Context) { val text = bridgePage(); bridgeOpen(text)?.let { saveBridge(ctx, it, bridgeWind(text)) } }
