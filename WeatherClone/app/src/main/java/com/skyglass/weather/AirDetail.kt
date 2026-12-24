package com.skyglass.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

fun aqiColor(aqi: Double) = when {
    aqi <= 50 -> Color(0xFF55C97A); aqi <= 100 -> Color(0xFFF2D046); aqi <= 150 -> Color(0xFFF59A3C)
    aqi <= 200 -> Color(0xFFE8504F); aqi <= 300 -> Color(0xFF9B59C6); else -> Color(0xFF8C2F45)
}

/** What each US AQI band means for people, following the US EPA's activity guide. */
private fun advice(aqi: Double) = when {
    aqi <= 50 -> "Air is clean. A good time to be outside."
    aqi <= 100 -> "Fine for most people. If you are unusually sensitive to air pollution, take it easier outside."
    aqi <= 150 -> "Children, older adults and anyone with asthma, lung or heart disease should cut back on long or hard activity outside."
    aqi <= 200 -> "Everyone should cut back on long or hard activity outside. Sensitive groups should avoid it. Keep windows closed and set the cab to recirculate."
    aqi <= 300 -> "Avoid hard activity outside. Sensitive groups should stay indoors with windows closed."
    else -> "Health emergency. Everyone should stay indoors and avoid any activity outside."
}

private class Pollutant(val key: String, val name: String, val about: String)

private val pollutants = listOf(
    Pollutant("pm2_5", "PM2.5", "Fine particles: smoke, exhaust"),
    Pollutant("pm10", "PM10", "Coarse particles: dust, pollen"),
    Pollutant("ozone", "Ozone", "Forms in sunlight on hot days"),
    Pollutant("nitrogen_dioxide", "Nitrogen dioxide", "Mostly traffic exhaust"),
    Pollutant("sulphur_dioxide", "Sulphur dioxide", "Burning coal and oil"),
    Pollutant("carbon_monoxide", "Carbon monoxide", "Engines and fires")
)

private fun JSONObject.value(key: String) = optDouble(key, Double.NaN).takeIf { it.isFinite() }

/** Full-screen air quality details. [seed] is whatever the caller already shows, so the page never opens empty. */
@Composable
fun AirQualityPage(place: Place, seed: JSONObject?, onClose: () -> Unit) {
    var full by remember(place.lat, place.lon) { mutableStateOf<JSONObject?>(null) }
    var failed by remember(place.lat, place.lon) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(place.lat, place.lon, attempt) {
        failed = false
        try { full = withContext(Dispatchers.IO) { Data.airQualityDetail(place) } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { failed = true }
    }
    val current = full?.optJSONObject("current") ?: seed?.optJSONObject("current")
    val aqi = current?.value("us_aqi")
    FullScreen(onClose) {
        Column(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF164E6E), Color(0xFF0B3547))))
                .systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(50)).clickable(onClickLabel = "Back", onClick = onClose), contentAlignment = Alignment.Center) {
                    Text("‹", color = Color.White, fontSize = 34.sp, lineHeight = 36.sp)
                }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text("Air quality", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(displayCity(place.name), color = Color.White.copy(alpha = .85f), fontSize = 15.sp)
                }
            }
            if (aqi != null) Panel("NOW") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${aqi.roundToInt()}", color = Color.White, fontSize = 60.sp, lineHeight = 64.sp, fontWeight = FontWeight.Light)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(Data.aqiLabel(aqi), color = Color.White, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
                        Text("US AQI", color = Color.White.copy(alpha = .75f), fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(10.dp)); Scale(aqi); Spacer(Modifier.height(12.dp))
                Text(advice(aqi), color = Color.White, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp)
                pollutants.mapNotNull { p -> current.value("us_aqi_" + p.key)?.let { p to it } }.maxByOrNull { it.second }?.let { (p, _) ->
                    Text("Main pollutant: ${p.name}", color = Color.White.copy(alpha = .85f), fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
            if (failed) Panel("DETAILS") {
                Text("Could not load the full details. Tap to retry.", color = Color(0xFFFFD5A0), fontSize = 16.sp,
                    modifier = Modifier.fillMaxWidth().clickable { attempt++ }.padding(vertical = 10.dp))
            } else if (full == null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                Text("Loading details…", color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(start = 10.dp))
            }
            full?.let { j -> Forecast(j); if (current != null) Pollutants(current) }
            Text("Estimates from the Copernicus (CAMS) air quality model through Open-Meteo, not a local sensor. Local smoke or dust can be worse.",
                color = Color.White.copy(alpha = .7f), fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
        }
    }
}

@Composable
private fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = .14f)).border(.5.dp, Color.White.copy(alpha = .18f), shape).padding(16.dp)) {
        Text(title, color = Color.White.copy(alpha = .75f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp)); content()
    }
}

/** The six AQI bands with a marker at the current value. */
@Composable
private fun Scale(aqi: Double) {
    val edges = listOf(0.0, 50.0, 100.0, 150.0, 200.0, 300.0, 500.0)
    val v = aqi.coerceIn(0.0, 500.0); val band = (0..5).first { v <= edges[it + 1] }
    val at = ((band + (v - edges[band]) / (edges[band + 1] - edges[band])) / 6).toFloat()
    BoxWithConstraints(Modifier.fillMaxWidth().height(16.dp), contentAlignment = Alignment.CenterStart) {
        Row(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (b in 0..5) Box(Modifier.weight(1f).fillMaxHeight().background(aqiColor(edges[b + 1])))
        }
        Box(Modifier.offset(x = (maxWidth - 16.dp) * at).size(16.dp).background(Color.White, RoundedCornerShape(50)).padding(3.dp).background(aqiColor(aqi), RoundedCornerShape(50)))
    }
}

@Composable
private fun Forecast(j: JSONObject) {
    val hourly = j.optJSONObject("hourly") ?: return
    val times = hourly.optJSONArray("time") ?: return
    val values = hourly.optJSONArray("us_aqi") ?: return
    val now = LocalDateTime.ofEpochSecond(System.currentTimeMillis() / 1000 + j.optLong("utc_offset_seconds"), 0, ZoneOffset.UTC)
    val points = (0 until times.length()).mapNotNull { i -> values.optDouble(i, Double.NaN).takeIf { it.isFinite() }?.let { times.optString(i) to it } }
    val next = points.filter { it.first.take(13) >= now.toString().take(13) }.take(24)
    if (next.isNotEmpty()) Panel("NEXT 24 HOURS") {
        val h24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
        val top = next.maxOf { it.second }.coerceAtLeast(60.0)
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.Bottom) {
            next.forEachIndexed { k, (time, v) ->
                val hour = time.substring(11, 13).toInt()
                Column(Modifier.width(50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${v.roundToInt()}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(18.dp).height((6 + 64 * v / top).dp).background(aqiColor(v), RoundedCornerShape(6.dp)))
                    Spacer(Modifier.height(6.dp))
                    Text(if (k == 0) "Now" else if (h24) "%02d:00".format(hour) else "${if (hour % 12 == 0) 12 else hour % 12} ${if (hour < 12) "AM" else "PM"}",
                        color = Color.White.copy(alpha = .8f), fontSize = 12.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
    val today = now.toLocalDate().toString()
    // A day needs most of its hours before its highest value means anything.
    val days = points.filter { it.first.take(10) > today }.groupBy { it.first.take(10) }.filter { it.value.size >= 18 }.toSortedMap()
    if (days.isNotEmpty()) Panel("COMING DAYS · HIGHEST") {
        days.entries.forEachIndexed { k, (date, hours) ->
            if (k > 0) HorizontalDivider(color = Color.White.copy(alpha = .14f))
            val worst = hours.maxOf { it.second }
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(LocalDate.parse(date).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH), Modifier.weight(1f), color = Color.White, fontSize = 16.sp)
                Box(Modifier.size(10.dp).background(aqiColor(worst), RoundedCornerShape(50)))
                Text("${worst.roundToInt()} · ${Data.aqiLabel(worst)}", color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun Pollutants(c: JSONObject) {
    val rows = pollutants.mapNotNull { p -> c.value(p.key)?.let { p to it } }
    if (rows.isNotEmpty()) Panel("POLLUTANTS") {
        rows.forEachIndexed { k, (p, v) ->
            if (k > 0) HorizontalDivider(color = Color.White.copy(alpha = .14f))
            Row(Modifier.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                val sub = c.value("us_aqi_" + p.key)
                Box(Modifier.width(5.dp).height(34.dp).background(sub?.let { aqiColor(it) } ?: Color.White.copy(alpha = .3f), RoundedCornerShape(50)))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(p.name, color = Color.White, fontSize = 16.sp, lineHeight = 20.sp)
                    Text(p.about, color = Color.White.copy(alpha = .72f), fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${if (v < 10) "%.1f".format(v) else v.roundToInt().toString()} µg/m³", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    if (sub != null) Text("AQI ${sub.roundToInt()}", color = Color.White.copy(alpha = .72f), fontSize = 13.sp)
                }
            }
        }
    }
}
