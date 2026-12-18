package com.skyglass.weather

import android.speech.tts.TextToSpeech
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import kotlin.math.*

// ---------- "Explain my day" one-click ----------
// Free built-in explanation generated on-device from the real forecast,
// alerts and road data. No API key, no external AI call, works offline
// with the last cached forecast.

private fun hv2(h: JSONObject?, key: String, i: Int): Double =
    h?.optJSONArray(key)?.optDouble(i, Double.NaN) ?: Double.NaN

private fun daySummary(
    place: Place, c: JSONObject, h: JSONObject?, d: JSONObject?,
    alerts: List<WxAlert>, rainSoon: Int?, imperial: Boolean,
    speedUnit: String, todayIdx: Int, road: List<String>
): String {
    val deg = if (imperial) "°F" else "°C"
    val sb = StringBuilder()
    sb.append("Place: ${place.name.substringBefore(",")}. ")
    sb.append("Now: ${c.optDouble("temperature_2m").roundToInt()}$deg, ${Data.condition(c.optInt("weather_code", -1))}, ")
    sb.append("feels ${c.optDouble("apparent_temperature").roundToInt()}$deg, ")
    sb.append("wind ${c.optDouble("wind_speed_10m").roundToInt()} $speedUnit gusting ${c.optDouble("wind_gusts_10m").roundToInt()} $speedUnit, ")
    sb.append("humidity ${c.optInt("relative_humidity_2m")}%, cloud ${c.optInt("cloud_cover")}%. ")
    if (d != null) {
        sb.append("Today: high ${d.num("temperature_2m_max", todayIdx)}$deg, low ${d.num("temperature_2m_min", todayIdx)}$deg, ")
        sb.append("${Data.condition(d.num("weather_code", todayIdx))}, ")
        sb.append("precipitation ${Units.precipMm(d.optJSONArray("precipitation_sum")?.optDouble(todayIdx, 0.0) ?: 0.0, imperial)}, ")
        sb.append("snow ${Units.snowCm(d.optJSONArray("snowfall_sum")?.optDouble(todayIdx, 0.0) ?: 0.0, imperial)}, ")
        sb.append("precip chance ${d.num("precipitation_probability_max", todayIdx)}%, ")
        sb.append("max gusts ${d.num("wind_gusts_10m_max", todayIdx)} $speedUnit, ")
        sb.append("sunrise ${d.optJSONArray("sunrise")?.optString(todayIdx)?.takeLast(5)}, ")
        sb.append("sunset ${d.optJSONArray("sunset")?.optString(todayIdx)?.takeLast(5)}. ")
        sb.append("Tomorrow: high ${d.num("temperature_2m_max", todayIdx + 1)}$deg, low ${d.num("temperature_2m_min", todayIdx + 1)}$deg, ")
        sb.append("${Data.condition(d.num("weather_code", todayIdx + 1))}, precip chance ${d.num("precipitation_probability_max", todayIdx + 1)}%. ")
    }
    if (h != null) {
        val times = h.optJSONArray("time")
        val now = c.optString("time").take(13)
        val start = (0 until (times?.length() ?: 0)).firstOrNull { times!!.optString(it).take(13) == now } ?: 0
        sb.append("Next hours: ")
        for (i in start until min(start + 12, times?.length() ?: 0) step 3) {
            sb.append("${times?.optString(i)?.takeLast(5)} ${hv2(h, "temperature_2m", i).roundToInt()}$deg ")
            sb.append("${Data.condition(h.num("weather_code", i))} precip ${Units.precipMm(hv2(h, "precipitation", i), imperial)} ")
            sb.append("snow ${Units.snowCm(hv2(h, "snowfall", i), imperial)} gusts ${hv2(h, "wind_gusts_10m", i).roundToInt()} $speedUnit; ")
        }
        // Freezing rain / visibility flags from real hourly values.
        var freeze = 0; var minVis = Double.MAX_VALUE
        for (i in start until min(start + 24, times?.length() ?: 0)) {
            if (h.num("weather_code", i) in listOf(56, 57, 66, 67)) freeze++
            val v = hv2(h, "visibility", i); if (!v.isNaN() && v < minVis) minVis = v
        }
        if (freeze > 0) sb.append("Freezing rain forecast in $freeze of the next 24 hours. ")
        if (minVis != Double.MAX_VALUE) sb.append("Lowest visibility next 24h: ${Units.visKm(minVis / 1000, imperial)}. ")
    }
    if (rainSoon != null) sb.append("Rain starting in about $rainSoon minutes. ")
    if (alerts.isNotEmpty()) sb.append("Active alerts: " + alerts.joinToString("; ") { "${it.title} (${it.area}, ${it.source})" } + ". ")
    else sb.append("No active severe weather alerts. ")
    if (road.isNotEmpty()) sb.append("Nearby road incidents (511): " + road.joinToString("; ") + ". ")
    return sb.toString()
}

private fun builtInExplanation(summary: String): String {
    val advice = mutableListOf<String>()
    if (summary.contains("Freezing rain")) advice += "Freezing rain is in the forecast — bridges and overpasses ice first; slow down and leave extra following distance."
    if (summary.contains("Snow") || summary.contains("snow")) advice += "Snow is expected — check the Winter card for accumulation and give yourself extra time."
    if (summary.contains("alerts:", true) && !summary.contains("No active severe")) advice += "There is an active weather alert — read it before you roll and plan around the worst hours."
    if (summary.contains("Rain starting")) advice += "Rain is starting soon — roads get slickest in the first minutes."
    if (advice.isEmpty()) advice += "No major hazards stand out in the forecast — still drive to the conditions and check Road Conditions before a long run."
    return "Here is your day, from the live forecast:\n\n" + summary.replace(". ", ".\n") +
        "\n\nDriving notes:\n" + advice.joinToString("\n") { "• $it" }
}

// Nearest 511 incidents for the summary (same built-in keys as road card).
private fun roadLines(ctx: android.content.Context, place: Place): List<String> {
    val prefs = Data.prefs(ctx)
    val out = mutableListOf<Pair<Double, String>>()
    fun load(host: String, key: String, label: String) {
        if (key.isBlank()) return
        val arr = Data.getArray("https://$host/api/v2/get/event?key=$key&format=json&lang=en")
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val lat = e.optDouble("Latitude", Double.NaN); val lon = e.optDouble("Longitude", Double.NaN)
            if (lat.isNaN() || lon.isNaN()) continue
            val dLat = Math.toRadians(lat - place.lat); val dLon = Math.toRadians(lon - place.lon)
            val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(place.lat)) * cos(Math.toRadians(lat)) * sin(dLon / 2).pow(2)
            val dist = 6371 * 2 * atan2(sqrt(a), sqrt(1 - a))
            if (dist > 150) continue
            val road = e.optString("RoadwayName").ifBlank { e.optString("roadwayName") }
            val type = e.optString("EventType").ifBlank { e.optString("eventType") }
            out += dist to "${Units.distKm(dist, Units.imperial(ctx))} $label ${listOf(road, type).filter { it.isNotBlank() }.joinToString(" ")}"
        }
    }
    runCatching { load("511on.ca", BuildConfig.ON511_KEY.ifBlank { prefs.getString("key_511on", "") ?: "" }, "Ontario 511") }
    runCatching { load("511.gnb.ca", BuildConfig.NB511_KEY.ifBlank { prefs.getString("key_511nb", "") ?: "" }, "NB 511") }
    return out.sortedBy { it.first }.take(4).map { it.second }
}

@Composable
fun ExplainDayButton(
    place: Place, c: JSONObject, h: JSONObject?, d: JSONObject?,
    alerts: List<WxAlert>, rainSoon: Int?, imperial: Boolean,
    speedUnit: String, todayIdx: Int
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var show by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) { onDispose { tts?.stop(); tts?.shutdown() } }

    Box(
        Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50))
            .background(Color(0xFF0A84FF).copy(alpha = .85f))
            .clickable {
                show = true; loading = true; text = ""; source = ""
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        val road = runCatching { roadLines(ctx, place) }.getOrDefault(emptyList())
                        val summary = daySummary(place, c, h, d, alerts, rainSoon, imperial, speedUnit, todayIdx, road)
builtInExplanation(summary) to "Generated on your device from your live forecast, alerts and road data — free, no key needed."
                    }
                    text = result.first; source = result.second; loading = false
                }
            }
            .padding(horizontal = 18.dp, vertical = 9.dp)
    ) {
        Text("✨ Explain my day", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }

    if (show) AlertDialog(
        onDismissRequest = { show = false },
        title = { Text("Your day in ${place.name.substringBefore(",")}") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (loading) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
                    Text("Preparing your day…")
                } else {
                    Text(text, fontSize = 16.sp, lineHeight = 23.sp)
                    if (source.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(source, fontSize = 12.sp, color = Color.Gray)
                    }
                }
            }
        },
        confirmButton = {
            if (!loading && text.isNotBlank()) TextButton(onClick = {
                val speak = { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "glasssky-day") }
                if (tts == null) tts = TextToSpeech(ctx) { status ->
                    if (status == TextToSpeech.SUCCESS) { tts?.language = Locale.US; speak() }
                } else speak()
            }) { Text("🔊 Listen") }
        },
        dismissButton = { TextButton(onClick = { tts?.stop(); show = false }) { Text("Close") } }
    )
}
