package com.skyglass.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt

private data class MetricDef(
    val title: String,
    val icon: String,
    val field: String,
    val unit: String,
    val scale: Double = 1.0,
    val decimals: Int = 0
)

private val METRICS = mapOf(
    "feels" to MetricDef("Feels Like", "🌡", "apparent_temperature", "°"),
    "humidity" to MetricDef("Humidity", "≋", "relative_humidity_2m", "%"),
    "wind" to MetricDef("Wind", "≋", "wind_speed_10m", " km/h"),
    "uv" to MetricDef("UV Index", "☀", "uv_index", "", decimals = 1),
    "precipitation" to MetricDef("Precipitation", "💧", "precipitation", " mm", decimals = 1),
    "visibility" to MetricDef("Visibility", "👁", "visibility", " km", scale = 0.001),
    "pressure" to MetricDef("Pressure", "◎", "surface_pressure", " hPa"),
    "cloud" to MetricDef("Cloud Cover", "☁", "cloud_cover", "%"),
    "dew" to MetricDef("Dew Point", "💧", "dew_point_2m", "°"),
    "chance" to MetricDef("Chance of Precipitation", "☂", "precipitation_probability", "%")
)

/** Detail sheet opened by tapping any card on the main screen. */
@Composable
fun MetricDetailDialog(
    metric: String,
    placeName: String,
    daily: JSONObject,
    hourly: JSONObject,
    current: JSONObject,
    air: JSONObject?,
    dayIdx: Int,
    todayIdx: Int,
    onSelectDay: (Int) -> Unit,
    onClose: () -> Unit
) {
    val def = METRICS[metric]
    val title = def?.title ?: when (metric) {
        "sun" -> "Sunrise & Sunset"
        "moon" -> "Moon Phase"
        "air" -> "Air Quality"
        else -> "Details"
    }
    val icon = def?.icon ?: when (metric) {
        "sun" -> "☀"
        "moon" -> "☾"
        "air" -> "≋"
        else -> "☁"
    }
    val dateStr = daily.str("time", dayIdx)
    val date = runCatching { LocalDate.parse(dateStr) }.getOrNull()
    val dayLabel = when (dayIdx) {
        todayIdx -> "Today"
        todayIdx - 1 -> "Yesterday"
        else -> date?.dayOfWeek?.getDisplayName(TextStyle.FULL, Locale.ENGLISH) ?: dateStr
    }
    val times = hourly.optJSONArray("time")
    val hours = (0 until (times?.length() ?: 0)).filter { times!!.optString(it).startsWith(dateStr) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val enter by animateFloatAsState(
            if (shown) 1f else 0f,
            spring(dampingRatio = 0.86f, stiffness = 210f), label = "sheet"
        )
        Column(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = enter
                translationY = (1f - enter) * 140f
                scaleX = 0.985f + 0.015f * enter
                scaleY = 0.985f + 0.015f * enter
            }.background(Color(0xFF10131F).copy(alpha = .96f))
                .systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("✕", color = Color.White, fontSize = 22.sp) }
                Text(
                    "$icon  $title", color = Color.White, fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                )
                Text(placeName, color = Color.White.copy(alpha = .7f), fontSize = 14.sp)
            }

            // Date strip, same as the Conditions detail.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (i in todayIdx - 1 until todayIdx + 9) {
                    if (i < 0) continue
                    val d = runCatching { LocalDate.parse(daily.str("time", i)) }.getOrNull() ?: continue
                    val selected = i == dayIdx
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp))
                            .background(animateColorAsState(if (selected) Color(0xFF3E9BE9) else Color.Transparent, tween(280), label = "day").value)
                            .clickable { onSelectDay(i) }.padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Text(
                            d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH),
                            color = Color.White.copy(alpha = .75f), fontSize = 12.sp
                        )
                        Text(
                            "${d.dayOfMonth}", color = Color.White, fontSize = 16.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                date?.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH)) ?: dateStr,
                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(10.dp))

            when {
                metric == "sun" -> SunSection(daily, dayIdx, dayLabel)
                metric == "moon" -> MoonSection(date)
                metric == "air" -> AirSection(air, dateStr, dayLabel)
                def != null -> MetricSection(def, metric, daily, hourly, current, hours, dayIdx, todayIdx, dayLabel)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun MetricSection(
    def: MetricDef,
    metric: String,
    daily: JSONObject,
    hourly: JSONObject,
    current: JSONObject,
    hours: List<Int>,
    dayIdx: Int,
    todayIdx: Int,
    dayLabel: String
) {
    val imp = Units.imperial(androidx.compose.ui.platform.LocalContext.current)
    // Raw data: precip mm, visibility m, pressure hPa (wind/temp already in chosen units from API).
    val conv = when {
        !imp -> 1.0
        metric == "visibility" -> 0.621371
        metric == "pressure" -> 0.02953
        else -> 1.0
    }
    val snowChart = metric=="precipitation" && daily.dbl("snowfall_sum",dayIdx)>0 && daily.dbl("rain_sum",dayIdx)<=0.0
    val chartField=if(snowChart) "snowfall" else def.field
    val unit = when {
        snowChart -> " cm"
        !imp -> def.unit
        metric == "visibility" -> " mi"
        metric == "pressure" -> " inHg"
        metric == "wind" -> " mph"
        else -> def.unit
    }
    val values = hours.map { hourly.dbl(chartField, it) * def.scale * conv }
    fun fmt(v: Double) = when {
        imp && metric == "pressure" -> "%.2f%s".format(v, unit)
        imp && metric == "visibility" -> "%.1f%s".format(v, unit)
        def.decimals == 0 -> "${v.roundToInt()}$unit"
        else -> "%.1f%s".format(v, unit)
    }

    if (values.isEmpty()) {
        Text("No hourly data for this day.", color = Color.White)
        return
    }
    val minV = values.min()
    val maxV = values.max()
    val avg = values.average()
    val minHour = hourly.str("time", hours[values.indexOf(minV)]).takeLast(5)
    val maxHour = hourly.str("time", hours[values.indexOf(maxV)]).takeLast(5)

    // Headline value: current reading for today, otherwise the day's range.
    val headline = when {
        metric == "precipitation" -> listOfNotNull(
                daily.dbl("rain_sum", dayIdx).takeIf{it>0.05}?.let{Units.precipMm(it, imp)+" rain"},
                daily.dbl("snowfall_sum", dayIdx).takeIf{it>0.05}?.let{Units.snowCm(it, imp)+" snow"}
            ).joinToString(" · ").ifBlank{Units.precipMm(0.0, imp)}
        metric == "chance" -> "${daily.num("precipitation_probability_max", dayIdx)}%"
        dayIdx == todayIdx && metric == "humidity" -> "${current.optInt("relative_humidity_2m")}%"
        dayIdx == todayIdx && metric == "pressure" -> Units.pressureHpa(current.optDouble("surface_pressure"), imp)
        dayIdx == todayIdx && metric == "wind" -> "${current.optDouble("wind_speed_10m").roundToInt()}${unit}"
        dayIdx == todayIdx && metric == "feels" -> "${current.optDouble("apparent_temperature").roundToInt()}°"
        dayIdx == todayIdx && metric == "cloud" -> "${current.optInt("cloud_cover")}%"
        else -> "${fmt(minV)} – ${fmt(maxV)}"
    }
    val sub = when (metric) {
        "precipitation" -> "Total precipitation for the day" +
            if (daily.dbl("snowfall_sum", dayIdx) > 0) " · ${Units.snowCm(daily.dbl("snowfall_sum", dayIdx), imp)} snow" else ""
        "chance" -> "$dayLabel's chance of precipitation"
        "wind" -> "Gusts up to ${daily.num("wind_gusts_10m_max", dayIdx)}${unit}"
        "uv" -> "Daily max ${daily.num("uv_index_max", dayIdx)}"
        "humidity" -> "Dew point ${fmt(values.first())} range ${fmt(minV)}–${fmt(maxV)}"
        else -> "Range ${fmt(minV)} to ${fmt(maxV)}"
    }
    Text(headline, color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Light)
    Text(sub, color = Color.White.copy(alpha = .8f), fontSize = 15.sp)
    Spacer(Modifier.height(10.dp))

    if(metric=="precipitation") Text(if(snowChart)"Hourly snowfall (cm)" else "Hourly precipitation · water equivalent (mm)",color=Color.White,fontSize=14.sp)
    val pad = ((maxV - minV) * 0.15).coerceAtLeast(1.0)
    LineChart(
        values = values,
        minV = if (metric in listOf("humidity", "cloud", "chance", "precipitation")) 0.0 else minV - pad,
        maxV = if (metric in listOf("humidity", "cloud", "chance")) 100.0 else maxV + pad,
        unit = unit.trim(),
        labels = hours.map { hourly.str("time", it).takeLast(5) }
    )

    if (metric == "precipitation") {
        val chances = hours.map { hourly.dbl("precipitation_probability", it) }
        Text(
            "Chance of Precipitation", color = Color.White, fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp)
        )
        Text(
            "$dayLabel's chance: ${daily.num("precipitation_probability_max", dayIdx)}%",
            color = Color.White.copy(alpha = .8f), fontSize = 14.sp
        )
        LineChart(values = chances, minV = 0.0, maxV = 100.0, unit = "%", labels = hours.map { hourly.str("time", it).takeLast(5) })
        Text(
            "The daily chance of precipitation tends to be higher than the chance for each hour.",
            color = Color.White.copy(alpha = .75f), fontSize = 13.sp
        )
    }

    Text(
        "Daily Summary", color = Color.White, fontSize = 22.sp,
        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
    )
    DetailCard {
        Text(
            "$dayLabel, ${def.title.lowercase()} ranges from ${fmt(minV)} at $minHour to ${fmt(maxV)} at $maxHour, averaging ${fmt(avg)}." +
                when (metric) {
                    "pressure" -> " Pressure is ${if (values.last() >= values.first()) "rising" else "falling"} through the day."
                    "wind" -> " Gusts reach up to ${daily.num("wind_gusts_10m_max", dayIdx)}${unit}."
                    "visibility" -> if (minV >= if (imp) 6.2 else 10.0) " Visibility stays clear all day." else " Visibility drops at its lowest around $minHour."
                    "uv" -> if (maxV < 3) " UV stays low for the rest of the day." else " UV peaks around $maxHour."
                    else -> ""
                },
            color = Color.White, fontSize = 16.sp
        )
    }

    // Comparison with the previous day's average.
    if (dayIdx > 0) {
        val prevDate = daily.str("time", dayIdx - 1)
        val times = hourly.optJSONArray("time")
        val prevHours = (0 until (times?.length() ?: 0)).filter { times!!.optString(it).startsWith(prevDate) }
        val prevValues = prevHours.map { hourly.dbl(chartField, it) * def.scale }
        if (prevValues.isNotEmpty()) {
            val prevAvg = prevValues.average()
            val diff = avg - prevAvg
            Text(
                "Daily Comparison", color = Color.White, fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
            )
            DetailCard {
                DetailRow(dayLabel, "avg ${fmt(avg)}")
                HorizontalDivider(color = Color.White.copy(alpha = .15f))
                DetailRow(if (dayIdx - 1 == todayIdx) "Today" else "Previous day", "avg ${fmt(prevAvg)}")
                HorizontalDivider(color = Color.White.copy(alpha = .15f))
                Text(
                    when {
                        kotlin.math.abs(diff) < 0.5 -> "About the same as the day before."
                        diff > 0 -> "Higher than the day before by ${fmt(diff)} on average."
                        else -> "Lower than the day before by ${fmt(-diff)} on average."
                    },
                    color = Color.White.copy(alpha = .85f), fontSize = 14.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun SunSection(daily: JSONObject, dayIdx: Int, dayLabel: String) {
    Text(
        daily.str("sunrise", dayIdx).takeLast(5), color = Color.White,
        fontSize = 44.sp, fontWeight = FontWeight.Light
    )
    Text("Sunrise $dayLabel", color = Color.White.copy(alpha = .8f), fontSize = 15.sp)
    Spacer(Modifier.height(12.dp))
    DetailCard {
        DetailRow("Sunrise", daily.str("sunrise", dayIdx).takeLast(5))
        HorizontalDivider(color = Color.White.copy(alpha = .15f))
        DetailRow("Sunset", daily.str("sunset", dayIdx).takeLast(5))
        if (dayIdx > 0) {
            HorizontalDivider(color = Color.White.copy(alpha = .15f))
            DetailRow("Previous sunrise", daily.str("sunrise", dayIdx - 1).takeLast(5))
            HorizontalDivider(color = Color.White.copy(alpha = .15f))
            DetailRow("Previous sunset", daily.str("sunset", dayIdx - 1).takeLast(5))
        }
    }
}

@Composable
private fun MoonSection(date: LocalDate?) {
    val d = date ?: LocalDate.now()
    val knownNew = LocalDate.of(2000, 1, 6)
    val days = java.time.temporal.ChronoUnit.DAYS.between(knownNew, d).toDouble()
    val age = ((days % 29.530588853) + 29.530588853) % 29.530588853
    val illumination = ((1 - cos(2 * Math.PI * age / 29.530588853)) / 2 * 100).roundToInt()
    val name = when {
        age < 1.85 -> "New Moon"; age < 5.54 -> "Waxing Crescent"; age < 9.23 -> "First Quarter"
        age < 12.92 -> "Waxing Gibbous"; age < 16.61 -> "Full Moon"; age < 20.30 -> "Waning Gibbous"
        age < 23.99 -> "Last Quarter"; else -> "Waning Crescent"
    }
    Text(if (age < 14.76) "◐" else "◑", color = Color.White, fontSize = 72.sp)
    Text(name, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Light)
    Text(
        "Illumination $illumination%", color = Color.White.copy(alpha = .8f), fontSize = 15.sp
    )
    Spacer(Modifier.height(12.dp))
    DetailCard {
        DetailRow("Moon age", "%.1f days".format(age))
        HorizontalDivider(color = Color.White.copy(alpha = .15f))
        DetailRow("Next full moon", "in ~${((14.765 - age + 29.530588853) % 29.530588853).roundToInt()} days")
        HorizontalDivider(color = Color.White.copy(alpha = .15f))
        DetailRow("Next new moon", "in ~${((29.530588853 - age) % 29.530588853).roundToInt()} days")
    }
    Text(
        "Astronomical estimate; moonrise requires a separate data source.",
        color = Color.White.copy(alpha = .65f), fontSize = 12.sp,
        modifier = Modifier.padding(top = 10.dp)
    )
}

@Composable
private fun AirSection(air: JSONObject?, dateStr: String, dayLabel: String) {
    val cur = air?.optJSONObject("current")
    val aqi = cur?.optDouble("us_aqi", Double.NaN) ?: Double.NaN
    if (aqi.isNaN()) {
        Text("Air quality currently unavailable.", color = Color.White)
        return
    }
    Text("${aqi.roundToInt()}", color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Light)
    Text(
        when {
            aqi <= 50 -> "Good"; aqi <= 100 -> "Moderate"
            aqi <= 150 -> "Unhealthy for sensitive groups"; else -> "Unhealthy"
        },
        color = Color.White.copy(alpha = .85f), fontSize = 16.sp
    )
    Spacer(Modifier.height(10.dp))
    val hourlyAir = air?.optJSONObject("hourly")
    val times = hourlyAir?.optJSONArray("time")
    val hours = (0 until (times?.length() ?: 0)).filter { times!!.optString(it).startsWith(dateStr) }
    val values = hours.map { hourlyAir!!.dbl("us_aqi", it) }
    if (values.isNotEmpty()) {
        LineChart(values = values, minV = 0.0, maxV = maxOf(100.0, values.max() * 1.2), unit = " AQI", labels = hours.map { hourlyAir!!.str("time", it).takeLast(5) })
    }
    Spacer(Modifier.height(8.dp))
    DetailCard {
        DetailRow("US AQI now", "${aqi.roundToInt()}")
        val pm25 = cur?.optDouble("pm2_5", Double.NaN) ?: Double.NaN
        val pm10 = cur?.optDouble("pm10", Double.NaN) ?: Double.NaN
        if (!pm25.isNaN()) {
            HorizontalDivider(color = Color.White.copy(alpha = .15f))
            DetailRow("PM2.5", "%.1f µg/m³".format(pm25))
        }
        if (!pm10.isNaN()) {
            HorizontalDivider(color = Color.White.copy(alpha = .15f))
            DetailRow("PM10", "%.1f µg/m³".format(pm10))
        }
        if (values.isNotEmpty()) {
            HorizontalDivider(color = Color.White.copy(alpha = .15f))
            DetailRow("$dayLabel range", "${values.min().roundToInt()} – ${values.max().roundToInt()}")
        }
    }
}

