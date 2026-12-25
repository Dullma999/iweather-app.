package com.skyglass.weather

import android.content.Context
import android.location.Location
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The weather along a road, at the time you would pass each place. */
object Route {
    class Options(val hours: Int, val kmh: Double) { companion object { fun of(c: Context) = Data.prefs(c).let { Options(it.getInt("route_hours", 9), it.getFloat("route_speed_kmh", 90f).toDouble()) } } }
    class Saved(val entry: String, val from: Place, val to: Place)
    /** [level] 0 is good, 1 needs care, 2 is dangerous. [risk] is null on a good road. */
    class Leg(val km: Double, val at: Long, val lat: Double, val lon: Double, val name: String, val temp: Int?, val code: Int, val day: Boolean, val level: Int, val risk: String?)
    class Night(val name: String, val km: Double, val at: Long, val low: Int?, val snow: Double, val rain: Double, val gustKmh: Double)
    class Plan(val from: Place, val to: Place, val leave: Long, val km: Double, val kmh: Double, val legs: List<Leg>, val night: Night?, val better: Long?, val betterWhy: String, val lines: List<Pair<Int, List<List<Double>>>>)

    fun clock(at: Long, h24: Boolean) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).let { (if (it.toLocalDate() == java.time.LocalDate.now()) "" else it.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH) + " ") + clockLabel(it.hour * 60 + it.minute, h24) }

    // Saved as six fields with tabs between them.
    fun entry(from: Place, to: Place) = listOf(from.name, from.lat, from.lon, to.name, to.lat, to.lon).joinToString("\t")
    fun saved(c: Context): List<Saved> = Data.prefs(c).getString("saved_routes", null).orEmpty().lines().mapNotNull { e ->
        val f = e.split("\t"); if (f.size != 6) return@mapNotNull null
        Saved(e, Place(f[0], f[1].toDoubleOrNull() ?: return@mapNotNull null, f[2].toDoubleOrNull() ?: return@mapNotNull null), Place(f[3], f[4].toDoubleOrNull() ?: return@mapNotNull null, f[5].toDoubleOrNull() ?: return@mapNotNull null))
    }
    fun save(c: Context, entries: List<String>) = Data.prefs(c).edit().putString("saved_routes", entries.joinToString("\n")).apply()

    private class Spot(val lat: Double, val lon: Double, val km: Double)
    private class Look(val level: Int, val risk: String?)

    /** What the road is like in hour [i]. Everything is metric here. [bearing] is the direction of the road. */
    private fun look(h: JSONObject, i: Int, bearing: Double?): Look {
        val code = h.real("weather_code", i)?.toInt() ?: -1; val t = h.real("temperature_2m", i) ?: 9.0; val rain = h.real("precipitation", i) ?: 0.0; val snow = h.real("snowfall", i) ?: 0.0
        val gust = h.real("wind_gusts_10m", i) ?: 0.0; val sight = h.real("visibility", i) ?: 1e5; val side = h.real("wind_direction_10m", i)?.let { d -> bearing?.let { gust * abs(sin(Math.toRadians(d - it))) } } ?: 0.0
        return when {
            code in FREEZING -> Look(2, "Freezing rain")
            snow >= 1 || snow > 0 && sight < 1000 -> Look(2, "Heavy snow")
            code in 95..99 -> Look(2, "Thunderstorm")
            sight < 500 -> Look(2, "Dense fog")
            gust >= 80 -> Look(2, "Dangerous gusts")
            t <= 2 && t >= -12 && (rain > .05 || (h.real("relative_humidity_2m", i) ?: 0.0) >= 95 && t in -4.0..1.0) -> Look(1, if (snow > .05) "Snow, slippery" else "Ice possible")
            snow > .05 -> Look(1, "Snow")
            side >= 40 -> Look(1, "Crosswind")
            gust >= 60 -> Look(1, "Strong gusts")
            sight < 1500 -> Look(1, "Low visibility")
            rain > 3 -> Look(1, "Heavy rain")
            else -> Look(0, null)
        }
    }

    /** Slow: asks for the road, the forecast along it and, with [names], the towns. */
    fun plan(from: Place, to: Place, leave: Long, o: Options, imperial: Boolean, names: Boolean = true): Plan {
        val route = Web.json("https://router.project-osrm.org/route/v1/driving/${from.lon},${from.lat};${to.lon},${to.lat}?overview=full&geometries=geojson").optJSONArray("routes")?.optJSONObject(0) ?: error("There is no road between these places.")
        val shape = route.getJSONObject("geometry").getJSONArray("coordinates"); val road = mutableListOf<Spot>()
        for (i in 0 until shape.length()) { val a = shape.getJSONArray(i); val last = road.lastOrNull(); road += Spot(a.getDouble(1), a.getDouble(0), if (last == null) 0.0 else last.km + distKm(last.lat, last.lon, a.getDouble(1), a.getDouble(0))) }
        val length = road.last().km; if (length < 1) error("The two places are the same.")
        val total = route.optDouble("distance", length * 1000) / 1000
        fun spot(km: Double) = road.first { it.km >= (km / total * length).coerceIn(0.0, length) - 1e-6 }
        // About every 90 km, but never more than 24 places, and the place where the driving hours end.
        val today = o.hours * o.kmh; val steps = max(1, min(23, (total / 90).roundToInt()))
        val kms = ((0..steps).map { total * it / steps } + if (today < total - 20) listOf(today) else emptyList()).sorted().let { l -> l.filterIndexed { i, k -> i == 0 || k == today || k == total || abs(k - today) > 25 || k == 0.0 } }
        val spots = kms.map { spot(it) }
        val f = Web.list("https://api.open-meteo.com/v1/forecast?latitude=${spots.joinToString(",") { "${it.lat}" }}&longitude=${spots.joinToString(",") { "${it.lon}" }}&hourly=temperature_2m,precipitation,snowfall,wind_gusts_10m,wind_direction_10m,relative_humidity_2m,weather_code,visibility,is_day&forecast_days=5&timeformat=unixtime&timezone=auto")
        val hours = spots.indices.map { f.getJSONObject(it).getJSONObject("hourly") }
        val towns = if (!names) spots.map { "" } else Executors.newFixedThreadPool(5).let { pool -> try { pool.invokeAll(spots.mapIndexed { i, s -> Callable { if (i == 0) displayCity(from.name) else if (i == spots.lastIndex) displayCity(to.name) else Web.nearTown(s.lat, s.lon) } }).map { it.get() } } finally { pool.shutdown() } }
        fun bearing(i: Int): Double? { val a = spots[max(0, i - 1)]; val b = spots[min(spots.lastIndex, i + 1)]; val r = FloatArray(2); Location.distanceBetween(a.lat, a.lon, b.lat, b.lon, r); return if (r[0] > 500) r[1].toDouble() else null }
        fun hour(h: JSONObject, at: Long): Int { val t = h.getJSONArray("time"); val i = ((at / 1000 - t.getLong(0)) / 3600).toInt(); return if (i in 0 until t.length()) i else -1 }
        fun show(c: Double) = (if (imperial) c * 9 / 5 + 32 else c).roundToInt()
        fun legs(start: Long) = kms.indices.map { i ->
            val at = start + (kms[i] / o.kmh * 3600000).toLong(); val h = hours[i]; val k = hour(h, at); val look = if (k < 0) Look(0, null) else look(h, k, bearing(i))
            Leg(kms[i], at, spots[i].lat, spots[i].lon, towns[i].ifBlank { Units.distance(kms[i], imperial) }, if (k < 0) null else h.real("temperature_2m", k)?.let(::show), h.real("weather_code", max(k, 0))?.toInt() ?: 3, h.real("is_day", max(k, 0)) != 0.0, look.level, look.risk)
        }
        val legs = legs(leave)
        // The same road leaving up to 12 hours later. Worth saying only when it is clearly better.
        fun danger(l: List<Leg>) = l.sumOf { if (it.level == 2) 4 else it.level }
        val worst = legs.filter { it.level > 0 }.maxByOrNull { it.level }; var better: Long? = null; var why = ""
        if (worst != null && names) {
            val top = leave / 3600000 * 3600000; val tries = (1..12).map { top + it * 3600000 }.map { it to legs(it) }.filter { (_, l) -> l.none { it.temp == null } }
            val best = tries.minByOrNull { danger(it.second) }
            if (best != null && danger(best.second) + max(2, danger(legs) / 3) <= danger(legs)) {
                better = best.first; val there = best.second[legs.indexOf(worst)]
                why = "You miss ${if (there.level == 0) "the" else "most of the"} ${worst.risk!!.lowercase()} near ${worst.name}"
            }
        }
        val night = if (today >= total - 20) null else kms.indexOf(today).let { i ->
            val h = hours[i]; val k = hour(h, legs[i].at); val span = if (k < 0) emptyList() else (k until min(k + 10, h.getJSONArray("time").length())).toList()
            Night(legs[i].name, today, legs[i].at, span.mapNotNull { h.real("temperature_2m", it) }.minOrNull()?.let(::show), span.sumOf { h.real("snowfall", it) ?: 0.0 }, span.sumOf { h.real("precipitation", it) ?: 0.0 }, span.maxOfOrNull { h.real("wind_gusts_10m", it) ?: 0.0 } ?: 0.0)
        }
        // The road in pieces, each in the colour of the place where it begins. About 60 points are enough for a line.
        val lines = (0 until legs.lastIndex).map { i ->
            val part = road.filter { it.km in spots[i].km..spots[i + 1].km }; val skip = max(1, part.size / 60)
            max(legs[i].level, 0) to (part.filterIndexed { k, _ -> k % skip == 0 } + spots[i + 1]).map { listOf(it.lat, it.lon) }
        }
        return Plan(from, to, leave, total, o.kmh, legs, night, better, why, lines)
    }
}

private val levelColor = listOf(Ink.good, Ink.warn, Ink.bad)
private fun Color.web() = "#%06X".format(toArgb() and 0xFFFFFF)

@Composable
fun RoutePlan(home: Place, onClose: () -> Unit) {
    val c = LocalContext.current; val p = Data.prefs(c); val imperial = Units.imperial(c); val h24 = DateFormat.is24HourFormat(c)
    var from by remember { mutableStateOf(home) }; var to by remember { mutableStateOf<Place?>(null) }; var leave by remember { mutableLongStateOf(0L) } // 0 is now
    var hours by remember { mutableIntStateOf(p.getInt("route_hours", 9)) }; var kmh by remember { mutableFloatStateOf(p.getFloat("route_speed_kmh", 90f)) }
    var saved by remember { mutableStateOf(Route.saved(c)) }; var asking by remember { mutableIntStateOf(0) }; var map by remember { mutableStateOf(false) }
    // Changes only when a slider is let go, so the road is not asked for at every step.
    var options by remember { mutableStateOf(Route.Options.of(c)) }; var attempt by remember { mutableIntStateOf(0) }
    val goal = to; val result = loaded(from, goal, leave, options, attempt) { goal?.let { Route.plan(from, it, if (leave == 0L) System.currentTimeMillis() else leave, options, imperial) } }
    val plan = result?.getOrNull()
    fun keep(l: List<String>) { Route.save(c, l); saved = Route.saved(c) }
    Page("Plan a route", onClose) {
        Panel {
            Ask("From", displayCity(from.name)) { asking = 1 }; Divide(); Ask("To", goal?.let { displayCity(it.name) } ?: "Choose") { asking = 2 }; Divide()
            val top = System.currentTimeMillis() / 3600000 * 3600000; var list by remember { mutableStateOf(false) }
            Ask("Leave", if (leave == 0L) "Now" else Route.clock(leave, h24)) { list = !list }
            if (list) PickList(listOf("0" to "Now") + (1..36).map { top + it * 3600000 }.map { "$it" to Route.clock(it, h24) }, "$leave") { leave = it.toLong(); list = false }
        }
        if (goal == null) {
            if (saved.isEmpty()) Panel { Text("Choose where you are going. The app shows the weather at the time you pass each town, and when it is better to leave.") }
        } else if (result == null) Panel { Text("Looking at the road and the weather…") }
        else if (plan == null) { Panel { Text(result.exceptionOrNull()?.message?.takeIf { it.startsWith("The") } ?: "The route could not be loaded. Check your connection.") }; WideButton("Try again", Modifier.fillMaxWidth().padding(bottom = 10.dp)) { attempt++ } }
        else {
            if (plan.better != null) Panel(color = Color(0xFF1F5C3E), onClick = { leave = plan.better }, label = "Leave then") { Text("Better to leave at ${Route.clock(plan.better, h24)}", fontSize = 19.sp, fontWeight = FontWeight.Bold); Text(plan.betterWhy + ". Tap to use this time.") }
            val time = (plan.km / plan.kmh * 60).roundToInt()
            Panel("${Units.distance(plan.km, imperial)} · about ${time / 60} h ${"%02d".format(time % 60)}", action = "Map", onAction = { map = true }) {
                plan.legs.forEachIndexed { i, l ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(6.dp).fillMaxHeight().background(levelColor[l.level]))
                        WxIcon(l.code, l.day, 36, Modifier.padding(start = 10.dp))
                        Column(Modifier.weight(1f).padding(start = 10.dp, top = 8.dp, bottom = 8.dp)) { Text(l.name, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold); Text(Route.clock(l.at, h24) + if (l.temp == null) "" else " · " + deg(l.temp), color = Ink.soft) }
                        Text(if (l.temp == null) "Too far ahead" else l.risk ?: "Good", Modifier.padding(start = 8.dp).widthIn(max = 116.dp), fontWeight = FontWeight.Bold, color = if (l.temp == null) Ink.soft else levelColor[l.level], textAlign = TextAlign.End, lineHeight = 19.sp)
                    }
                    if (plan.night != null && l.km == plan.night.km) Text("Your ${options.hours} driving hours end here", Modifier.padding(start = 16.dp, bottom = 6.dp), color = Ink.accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    if (i < plan.legs.lastIndex) Row(Modifier.height(6.dp)) { Box(Modifier.width(6.dp).fillMaxHeight().background(levelColor[l.level])) }
                }
            }
            plan.night?.let { n -> Panel("Sleep near ${n.name}") {
                Fact("Arrive about", Route.clock(n.at, h24)); Fact("Coldest", deg(n.low)); Fact("Rain", Units.rain(n.rain)); Fact("Snow", Units.snow(n.snow)); Fact("Gusts", Units.speed(n.gustKmh, imperial), last = true)
                if (n.gustKmh >= 60) Text("Strong gusts at night. Park with the nose into the wind if you can.", Modifier.padding(top = 6.dp), color = Ink.warn)
            } }
            val check = loaded(plan) { Alerts.fetchFor(plan.legs.map { Place(it.name, it.lat, it.lon) }) }
            Panel("Official warnings on the way") {
                val real = check?.getOrNull()?.alerts?.filter { !it.nearby }.orEmpty()
                for (a in real.take(12)) Text("${a.title} (${a.source})", Modifier.padding(bottom = 6.dp), color = Ink.warn, fontWeight = FontWeight.SemiBold)
                Text(if (check == null) "Checking…" else if (check.getOrNull()?.state.let { it == null || it == AlertState.FAILED }) "Not everything could be checked. Look at official sources before you leave." else if (check.getOrNull()?.state == AlertState.NOT_COVERED) "Part of the road has no official warning service in this app." else if (real.isEmpty()) "None at the towns above." else "At the towns above.", color = Ink.soft)
            }
            val e = Route.entry(plan.from, plan.to)
            if (saved.none { it.entry == e }) WideButton("Save this route", Modifier.fillMaxWidth().padding(bottom = 10.dp), Sign.star, main = true) { keep(saved.map { it.entry } + e) }
        }
        if (saved.isNotEmpty()) Panel("Saved routes") { saved.forEachIndexed { i, r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).tapRow("Plan") { from = r.from; to = r.to; leave = 0 }, verticalAlignment = Alignment.CenterVertically) { Text("${displayCity(r.from.name)} to ${displayCity(r.to.name)}", fontWeight = FontWeight.SemiBold) }
                RoundButton(Sign.close, "Remove this route") { keep(saved.map { it.entry } - r.entry) }
            }
            if (i < saved.lastIndex) Divide()
        } }
        Panel("How you drive") {
            Text("Hours before a stop: $hours"); Slider(hours.toFloat(), { hours = it.roundToInt() }, valueRange = 1f..14f, steps = 12, onValueChangeFinished = { p.edit().putInt("route_hours", hours).apply(); options = Route.Options.of(c) })
            Text("Average speed: ${Units.speed(kmh.toDouble(), imperial)}"); Slider(kmh, { kmh = it }, valueRange = 60f..110f, steps = 9, onValueChangeFinished = { p.edit().putFloat("route_speed_kmh", kmh).apply(); options = Route.Options.of(c) })
        }
        Text("Estimates only. Road: OSRM and OpenStreetMap. Weather: Open-Meteo.", Modifier.padding(horizontal = 6.dp), fontSize = 14.sp, color = Ink.soft)
    }
    if (asking > 0) PlaceSearch(if (asking == 1) "Where do you start?" else "Where are you going?", onPick = { if (asking == 1) from = it else to = it; asking = 0 }) { asking = 0 }
    if (map && plan != null) FullScreen({ map = false }) {
        val script = remember(plan) {
            val parts = JSONArray(plan.lines.map { (level, line) -> JSONObject().put("color", levelColor[level].web()).put("line", JSONArray(line.map { JSONArray(it) })) })
            // Names only where they fit: the ends and the risky places.
            val stops = JSONArray(plan.legs.filterIndexed { i, l -> i == 0 || i == plan.legs.lastIndex || l.level > 0 && plan.legs[i - 1].risk != l.risk }.map { JSONObject().put("lat", it.lat).put("lon", it.lon).put("name", it.name + (it.risk?.let { r -> ": $r" } ?: "")).put("color", levelColor[it.level].web()) })
            "setRoute($parts,$stops)"
        }
        WebMap("route.html", script, Modifier.fillMaxSize())
        Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) { RoundButton(Sign.back, "Back") { map = false } }
    }
}

/** A question whose answer is chosen on another page. */
@Composable
fun Ask(label: String, value: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().tapRow(label, onClick), verticalAlignment = Alignment.CenterVertically) {
    Text(label); Spacer(Modifier.width(14.dp))
    Text(value, Modifier.weight(1f), color = Ink.soft, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Icon(Sign.next, null, Modifier.padding(start = 6.dp).size(18.dp), tint = Ink.soft)
}
