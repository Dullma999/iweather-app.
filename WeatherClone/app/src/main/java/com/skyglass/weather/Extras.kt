package com.skyglass.weather

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** Something loaded from the internet: null while loading, a failure when it did not work. */
@Composable
fun <T> loaded(vararg keys: Any?, load: () -> T): Result<T>? = produceState<Result<T>?>(null, *keys) { value = null; value = withContext(Dispatchers.IO) { runCatching(load) } }.value

@Composable
private fun Lines(result: Result<List<String>>?) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    if (result == null) Text("Loading…", color = Ink.soft) else for (l in result.getOrDefault(listOf("Not available right now. Check your connection."))) Text(l)
}

// ---------- Confederation Bridge, from its official website. Never guessed: without an answer the app says so. ----------
object Bridge {
    fun near(p: Place) = p.lat in 45.95..47.15 && p.lon in -64.55..-61.85
    private fun speed(c: Context, kmh: Int) = Units.speed(kmh.toDouble(), Units.imperial(c))
    /** The last status. An old one could send someone to a closed bridge, so it counts for an hour only. */
    fun saved(c: Context): String? {
        val p = Data.prefs(c); if (System.currentTimeMillis() - p.getLong("bridge_time", 0L) !in 0..3600000L) return null
        val gust = p.getInt("bridge_gust", -1)
        return p.getString("bridge_status", null)?.let { it + if (gust >= 0) " · gusts " + speed(c, gust) else "" }
    }
    fun load(c: Context): List<String> {
        val text = Web.text("https://www.confederationbridge.com/").replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace(Regex("\\s+"), " ")
        fun find(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).find(text)?.groupValues
        val status = find("Confederation Bridge is currently ([^.]+)\\.")?.get(1)?.trim()?.replaceFirstChar { it.uppercase() }
        val wind = find("(\\d{2}/\\d{2}/\\d{4} \\d{2}:\\d{2}:\\d{2} [AP]M) (-?\\d+)°C (\\d+) km/h (\\d+) km/h ([A-Z]{1,3})")
        val gust = wind?.get(4)?.toIntOrNull() ?: -1
        if (status != null) Data.prefs(c).edit().putString("bridge_status", status).putInt("bridge_gust", gust).putLong("bridge_time", System.currentTimeMillis()).remove("bridge_summary").apply()
        return listOfNotNull(
            status, find("(Traffic is running smoothly|Traffic[^.]{0,60}(?:slow|delay|stopped)[^.]*)")?.get(1)?.trim(),
            find("Advisory to travellers (.+?) (?:Current Wind Speed|Notice:)")?.get(1)?.trim()?.takeIf { it.length in 1..219 }?.let { "Advisory: $it" },
            wind?.let { "Wind on the bridge ${speed(c, it[3].toInt())} ${it[5]}, gusts ${speed(c, gust)}" },
            if (gust >= 70) "High gusts: tall vehicles may not be allowed. Check before you cross." else null
        ).ifEmpty { listOf("The bridge website gave no status.") } + "Official: confederationbridge.com · 1-888-432-5897"
    }
}
@Composable
fun BridgeCard(w: Weather) {
    val c = LocalContext.current; val lines = loaded(w.place, w.updated) { Bridge.load(c) }
    OpenPanel("Confederation Bridge", lines?.getOrNull()?.first() ?: Bridge.saved(c) ?: if (lines == null) "Checking…" else "Not available", "bridge") { Lines(lines) }
}

// ---------- Lightning and northern lights ----------
@Composable
fun LightningCard(w: Weather) {
    val energy = (0 until 24).mapNotNull { w.h("cape", it) }.maxOrNull() ?: return
    val (word, about) = when { energy >= 2500 -> "High" to "Strong thunderstorms are possible."; energy >= 1000 -> "Moderate" to "Thunderstorms are possible."; energy >= 300 -> "Slight" to "A single storm is possible."; else -> "Low" to "Thunderstorms are unlikely." }
    OpenPanel("Lightning, next 24 hours", word, "lightning", if (energy >= 1000) Ink.warn else Ink.accent) { Text("$about Storm energy (CAPE) reaches ${energy.roundToInt()} J/kg.") }
}
@Composable
fun AuroraCard(w: Weather) = OpenPanel("Northern lights", "", "aurora") {
    Lines(loaded(w.place) {
        val list = Web.list("https://services.swpc.noaa.gov/products/noaa-planetary-k-index.json")
        val kp = (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.optDouble("Kp", Double.NaN)?.takeIf { it.isFinite() } }.lastOrNull()
        val spots = Web.json("https://services.swpc.noaa.gov/json/ovation_aurora_latest.json").optJSONArray("coordinates")
        val best = (0 until (spots?.length() ?: 0)).mapNotNull { spots!!.optJSONArray(it) }.filter { s -> abs(s.optDouble(1) - w.place.lat) < 3 && abs(s.optDouble(0).let { if (it > 180) it - 360 else it } - w.place.lon) < 5 }.maxOfOrNull { it.optDouble(2) } ?: 0.0
        listOf("Chance near ${displayCity(w.place.name)} in the next half hour: ${best.roundToInt()}%",
            "Activity (Kp index): " + (if (kp == null) "unknown" else "%.1f".format(Locale.US, kp) + if (kp >= 6) ", a strong storm. Look north from a dark place." else if (kp >= 4) ", active. Possible in northern areas." else ", quiet."), "Source: NOAA")
    })
}
@Composable
fun OtherCities(w: Weather, cities: List<Place>, onCity: (Place) -> Unit) {
    val c = LocalContext.current; val others = cities.filter { !Data.samePlace(it, w.place) }.take(6); if (others.isEmpty()) return
    OpenPanel("Your other cities", "", "cities") {
        others.forEachIndexed { i, p ->
            val x = remember(p, w) { Weather.of(c, p) }
            Row(Modifier.fillMaxWidth().tapRow("Open") { onCity(p) }, verticalAlignment = Alignment.CenterVertically) {
                Text(displayCity(p.name), Modifier.weight(1f), fontWeight = FontWeight.SemiBold); if (x.ready) WxIcon(x.code, x.day, 30)
                Text(deg(x.temp), Modifier.padding(start = 8.dp).width(48.dp), fontWeight = FontWeight.Bold, fontSize = 18.sp); Text("H ${deg(x.hi)} L ${deg(x.lo)}", color = Ink.soft)
            }
            if (i < others.lastIndex) Divide()
        }
    }
}

// ---------- The same day in other years ----------
private val past = ConcurrentHashMap<String, JSONObject>()
private fun pastDay(w: Weather, year: Int): JSONObject {
    val date = w.date(0).let { runCatching { it.withYear(year) }.getOrElse { LocalDate.of(year, 2, 28) } }
    // A past day never changes, so each is asked for once only.
    return past.getOrPut("${Data.key(w.place)},$date,${w.imperial}") { Web.pastDay(w.place, date.toString(), w.imperial).getJSONObject("daily") }.also { it.real("temperature_2m_max", 0) ?: error("no data") }
}
private fun versus(w: Weather, then: JSONObject): String {
    val diff = (w.d("temperature_2m_max") ?: return "—").roundToInt() - (then.real("temperature_2m_max", 0) ?: return "—").roundToInt()
    return if (diff > 0) "$diff° warmer" else if (diff < 0) "${-diff}° colder" else "The same"
}
@Composable
fun HistoryCard(w: Weather, onOpen: () -> Unit) {
    val then = loaded(w.place, w.date(0), w.imperial) { pastDay(w, w.now.year - 1) }?.getOrNull()
    Panel("Compared with last year", action = if (then == null) "Open" else versus(w, then), onAction = onOpen) {
        Text(if (then == null) "See the same day in earlier years, back to 1940." else "Last year ${deg(then.real("temperature_2m_max", 0)?.roundToInt())} / ${deg(then.real("temperature_2m_min", 0)?.roundToInt())} · ${Data.condition(then.real("weather_code", 0)?.toInt() ?: -1).lowercase()}", color = Ink.soft)
    }
}
@Composable
fun History(w: Weather, onClose: () -> Unit) {
    val now = w.now.year; val steps = listOf(1, 5, 10); var pick by remember { mutableIntStateOf(0) }; var own by remember { mutableIntStateOf(now - 20) }
    val year = if (pick < 3) now - steps[pick] else own
    val result = loaded(w.place, year, w.imperial) { pastDay(w, year) }
    Page("Same day, other years", onClose) {
        Chips(steps.map { if (it == 1) "1 year ago" else "$it years ago" } + "Choose", pick, Modifier.padding(bottom = 12.dp)) { pick = it }
        if (pick == 3) PickList((now - 1 downTo 1940).map { "$it" to "$it" }, "$own") { own = it.toInt() }
        Panel("Today, $now") { Text("${deg(w.hi)} / ${deg(w.lo)}", fontSize = 32.sp, fontWeight = FontWeight.Bold); Text(Data.condition(w.d("weather_code")?.toInt() ?: w.code), color = Ink.soft) }
        val then = result?.getOrNull()
        Panel("Same day, $year", action = then?.let { versus(w, it) }.orEmpty()) {
            if (then == null) Text(if (result == null) "Loading…" else "There is no record for $year, or no connection.", color = Ink.soft) else {
                Text("${deg(then.real("temperature_2m_max", 0)?.roundToInt())} / ${deg(then.real("temperature_2m_min", 0)?.roundToInt())}", fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text(Data.condition(then.real("weather_code", 0)?.toInt() ?: -1), Modifier.padding(bottom = 6.dp), color = Ink.soft)
                Fact("Rain", Units.rain(then.real("rain_sum", 0) ?: 0.0)); Fact("Snow", Units.snow(then.real("snowfall_sum", 0) ?: 0.0)); Fact("Strongest wind", then.real("wind_speed_10m_max", 0).shown(" " + w.speed), last = true)
            }
        }
        Text("From the Open-Meteo weather archive (ERA5) for ${displayCity(w.place.name)}.", Modifier.padding(horizontal = 6.dp), fontSize = 14.sp, color = Ink.soft)
    }
}
