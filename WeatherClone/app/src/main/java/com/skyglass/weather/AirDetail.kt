package com.skyglass.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** The top of each official band. */
private val bands = listOf(50.0, 100.0, 150.0, 200.0, 300.0, 500.0)
private val colors = listOf(0xFF55C97A, 0xFFF2D046, 0xFFF59A3C, 0xFFE8504F, 0xFF9B59C6, 0xFF8C2F45).map { Color(it) }
private fun band(aqi: Double) = bands.indexOfFirst { aqi <= it }.let { if (it < 0) 5 else it }

/** What each band means for people, following the US EPA's activity guide. */
private fun advice(aqi: Double) = when (band(aqi)) {
    0 -> "Air is clean. A good time to be outside."
    1 -> "Fine for most people. If you are unusually sensitive to air pollution, take it easier outside."
    2 -> "Children, older adults and anyone with asthma, lung or heart disease should cut back on long or hard activity outside."
    3 -> "Everyone should cut back on long or hard activity outside. Sensitive groups should avoid it. Keep windows closed and set the cab to recirculate."
    4 -> "Avoid hard activity outside. Sensitive groups should stay indoors with windows closed."
    else -> "Health emergency. Everyone should stay indoors and avoid any activity outside."
}
private val pollutants = listOf("pm2_5" to "Fine particles (PM2.5)", "pm10" to "Coarse particles (PM10)", "ozone" to "Ozone", "nitrogen_dioxide" to "Nitrogen dioxide", "sulphur_dioxide" to "Sulphur dioxide", "carbon_monoxide" to "Carbon monoxide")
private fun JSONObject.value(key: String) = optDouble(key, Double.NaN).takeIf { it.isFinite() }

@Composable
fun AirDetail(w: Weather, seed: JSONObject?, onClose: () -> Unit) {
    val c = LocalContext.current; val place = w.place
    var air by remember(place) { mutableStateOf(seed) }; var failed by remember { mutableStateOf(false) }; var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(place, attempt) {
        failed = false
        try { air = withContext(Dispatchers.IO) { Data.air(c, place) } } catch (e: CancellationException) { throw e } catch (e: Exception) { failed = true }
    }
    val now = air?.optJSONObject("current"); val aqi = now?.value("us_aqi")
    val hourly = air?.optJSONObject("hourly"); val times = hourly?.optJSONArray("time")
    val points = (0 until (times?.length() ?: 0)).mapNotNull { i -> hourly?.real("us_aqi", i)?.let { times!!.optString(i) to it } }
    Page("Air quality", onClose, wide = true) {
        Columns({
        if (aqi != null) Panel {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${aqi.roundToInt()}", fontSize = 76.sp, lineHeight = 80.sp, fontWeight = FontWeight.Bold)
                Text(Data.airName(aqi), fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = colors[band(aqi)], textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp)); Scale(aqi); Spacer(Modifier.height(12.dp))
                Text(advice(aqi), textAlign = TextAlign.Center)
            }
        }
        if (failed) { Panel { Text(if (aqi == null) "The air quality could not be loaded." else "Could not refresh. These are the last saved values.", color = Ink.warn) }; WideButton("Try again", Modifier.fillMaxWidth().padding(bottom = 10.dp)) { attempt++ } }
        else if (aqi == null) Panel { Text("Loading air quality…") }
        val next = points.filter { it.first.take(13) >= w.now.toString().take(13) }.take(24)
        if (next.isNotEmpty()) Panel("Next hours") {
            val top = next.maxOf { it.second }.coerceAtLeast(60.0)
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.Bottom) {
                next.forEachIndexed { k, (time, v) -> Column(Modifier.width(57.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${v.roundToInt()}", fontWeight = FontWeight.Bold)
                    Box(Modifier.padding(vertical = 6.dp).width(22.dp).height((8 + 62 * v / top).dp).background(colors[band(v)], RoundedCornerShape(6.dp)))
                    Text(if (k == 0) "Now" else hourLabel(time.substring(11, 13).toInt(), w.h24), fontSize = 14.sp, color = Ink.soft, maxLines = 1)
                } }
            }
        }
        }) {
        if (now != null) {
            val rows = pollutants.mapNotNull { (key, name) -> now.value(key)?.let { Triple(name, it, now.value("us_aqi_$key")) } }
            if (rows.isNotEmpty()) Panel("Main pollutants") { rows.forEachIndexed { i, (name, v, part) -> Fact(name, (if (v < 10) "%.1f".format(Locale.US, v) else "${v.roundToInt()}") + " µg/m³", i == rows.lastIndex, if (part != null && part > 100) colors[band(part)] else Color.White) } }
        }
        // A day needs most of its hours before its highest value means anything.
        val days = points.filter { it.first.take(10) > w.date(0).toString() }.groupBy { it.first.take(10) }.filter { it.value.size >= 18 }.toSortedMap().entries.toList()
        if (days.isNotEmpty()) Panel("Highest on the coming days") { days.forEachIndexed { i, (date, list) ->
            val worst = list.maxOf { it.second }
            Fact(LocalDate.parse(date).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH), "${worst.roundToInt()} · ${Data.airName(worst)}", i == days.lastIndex, colors[band(worst)])
        } }
        }
        Text("US air quality index. An estimate by the Copernicus (CAMS) model through Open-Meteo, not a local sensor. Local smoke or dust can be worse.", Modifier.padding(horizontal = 6.dp), fontSize = 14.sp, color = Ink.soft)
    }
}

/** The air now, in short. Opens the whole page. */
@Composable
fun AirCard(air: JSONObject?, onOpen: () -> Unit) = Panel("Air quality", action = "Details", onAction = onOpen) {
    val now = air?.optJSONObject("current"); val aqi = now?.value("us_aqi") ?: return@Panel Text("Loading air quality…")
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text("${aqi.roundToInt()}", fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold)
        Text("AQI · " + Data.airName(aqi), Modifier.padding(start = 12.dp), fontWeight = FontWeight.Bold, color = colors[band(aqi)])
    }
    Spacer(Modifier.height(6.dp)); Scale(aqi)
    val dust = listOf("pm2_5" to "PM2.5", "pm10" to "PM10").mapNotNull { (key, name) -> now.value(key)?.let { "$name ${it.roundToInt()}" } }
    if (dust.isNotEmpty()) Text(dust.joinToString(" · ") + " µg/m³", Modifier.padding(top = 6.dp), fontSize = 15.sp, color = Ink.soft)
}

/** The six bands with a marker at the current value. */
@Composable
private fun Scale(aqi: Double) {
    val b = band(aqi); val from = if (b == 0) 0.0 else bands[b - 1]; val at = ((b + (aqi.coerceIn(0.0, 500.0) - from) / (bands[b] - from)) / 6).toFloat()
    BoxWithConstraints(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.CenterStart) {
        Row(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(50))) { for (x in colors) Box(Modifier.weight(1f).fillMaxHeight().background(x)) }
        Box(Modifier.offset(x = (maxWidth - 20.dp) * at).size(20.dp).background(Color.White, RoundedCornerShape(50)))
    }
}
