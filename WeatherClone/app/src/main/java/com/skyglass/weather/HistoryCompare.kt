package com.skyglass.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.roundToInt

private val pastDays = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()

// Today vs history: same calendar day 1/5/10 years ago or any custom
// year, real Open-Meteo archive (ERA5) data. No fake values: a failed
// or empty archive day says so.
@Composable
fun HistoryCompareCard(place: Place, daily: JSONObject, todayIdx: Int, imperial: Boolean) {
    val todayStr = daily.optJSONArray("time")?.optString(todayIdx).orEmpty()
    val today = runCatching { LocalDate.parse(todayStr) }.getOrNull() ?: LocalDate.now()
    var mode by remember(place.lat, place.lon) { mutableStateOf("10") }
    var customYear by remember(place.lat, place.lon) { mutableStateOf((today.year - 10).toString()) }
    val year = when (mode) {
        "1" -> today.year - 1
        "5" -> today.year - 5
        "10" -> today.year - 10
        else -> customYear.toIntOrNull()?.coerceIn(1940, today.year - 1) ?: (today.year - 10)
    }
    // Feb 29 -> Feb 28 in non-leap years.
    val histDate = runCatching { today.withYear(year) }
        .getOrElse { LocalDate.of(year, today.month, 28) }
    var hist by remember(place.lat, place.lon, histDate) { mutableStateOf<JSONObject?>(null) }
    var state by remember(place.lat, place.lon, histDate) { mutableStateOf("loading") }
    LaunchedEffect(place.lat, place.lon, histDate, imperial) {
        state = "loading"; hist = null
        val j = runCatching {
            // A past day never changes: ask for each one only once.
            val key = "${place.lat},${place.lon},$histDate,$imperial"
            pastDays[key] ?: withContext(Dispatchers.IO) { Data.archiveDay(place, histDate.toString(), imperial) }.also {
                if (pastDays.size > 60) pastDays.clear()
                pastDays[key] = it
            }
        }.getOrNull()
        val d = j?.optJSONObject("daily")
        if (d != null && (d.optJSONArray("temperature_2m_max")?.length() ?: 0) > 0 &&
            !d.optJSONArray("temperature_2m_max")!!.optDouble(0, Double.NaN).isNaN()
        ) { hist = d; state = "ok" } else state = "unavailable"
    }
    Glass("TODAY VS HISTORY") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, label) in listOf("1" to "1 year", "5" to "5 years", "10" to "10 years", "custom" to "Custom")) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .background(if (mode == key) Color(0xFF147BCA) else Color.White.copy(alpha = .10f))
                        .clickable { mode = key }.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) { Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
        }
        if (mode == "custom") {
            Spacer(Modifier.height(10.dp))
            GlassDropdown(
                (today.year - 1 downTo 1940).map { it.toString() to it.toString() },
                customYear
            ) { customYear = it }
        }
        Spacer(Modifier.height(12.dp))
        val tHigh = daily.num("temperature_2m_max", todayIdx)
        val tLow = daily.num("temperature_2m_min", todayIdx)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Today · ${today.year}", color = LocalWx.current.dim, fontSize = 13.sp)
                Text("$tHigh° / $tLow°", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                Text(Data.condition(daily.num("weather_code", todayIdx)), color = LocalWx.current.dim, fontSize = 13.sp)
            }
            Text("vs", color = LocalWx.current.dim, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 8.dp))
            Column(Modifier.weight(1f)) {
                Text("Same day · $year", color = LocalWx.current.dim, fontSize = 13.sp)
                when (state) {
                    "loading" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp)); Text("Loading…", color = Color.White, fontSize = 15.sp)
                    }
                    "ok" -> {
                        val h = hist!!
                        val hHigh = h.num("temperature_2m_max", 0)
                        val hLow = h.num("temperature_2m_min", 0)
                        Text("$hHigh° / $hLow°", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                        Text(Data.condition(h.num("weather_code", 0)), color = LocalWx.current.dim, fontSize = 13.sp)
                    }
                    else -> Text("History unavailable for $year", color = Color(0xFFFFD5A0), fontSize = 14.sp)
                }
            }
        }
        if (state == "ok") {
            val h = hist!!
            val diff = tHigh - h.num("temperature_2m_max", 0)
            val rain = h.optJSONArray("rain_sum")?.optDouble(0, 0.0) ?: 0.0
            val snow = h.optJSONArray("snowfall_sum")?.optDouble(0, 0.0) ?: 0.0
            val wind = h.optJSONArray("wind_speed_10m_max")?.optDouble(0, Double.NaN) ?: Double.NaN
            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    diff > 0 -> "▲ $diff° warmer than $year"
                    diff < 0 -> "▼ ${-diff}° colder than $year"
                    else -> "Same high as $year"
                } + " · then: " + when {
                    snow > 0.05 && rain > 0.05 -> Units.precipMm(rain, imperial) + " rain · " + Units.snowCm(snow, imperial) + " snow"
                    snow > 0.05 -> Units.snowCm(snow, imperial) + " snow"
                    rain > 0.05 -> Units.precipMm(rain, imperial) + " rain"
                    else -> "no rain or snow"
                } + if (!wind.isNaN()) " · wind to ${wind.roundToInt()} ${if (imperial) "mph" else "km/h"}" else "",
                color = Color(0xFFBFE3FF), fontSize = 14.sp
            )
            Text("Archive data (Open-Meteo ERA5) for ${displayCity(place.name)}.", color = LocalWx.current.dim, fontSize = 12.sp)
        }
    }
}
