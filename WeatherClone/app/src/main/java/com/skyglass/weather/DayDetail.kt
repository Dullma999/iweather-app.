package com.skyglass.weather

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun JSONObject.dbl(key: String, i: Int): Double = optJSONArray(key)?.optDouble(i, 0.0) ?: 0.0
fun JSONObject.str(key: String, i: Int): String = optJSONArray(key)?.optString(i, "") ?: ""

/** The days along the top of a detail page. Scrolls sideways so every forecast day can be reached. */
@Composable
fun DayStrip(daily: JSONObject, dayIdx: Int, todayIdx: Int, onSelectDay: (Int) -> Unit) {
    val scroll = rememberScrollState()
    val first = max(0, todayIdx - 1); val count = (daily.optJSONArray("time")?.length() ?: 0) - first
    LaunchedEffect(dayIdx, count) {
        withFrameNanos { } // the strip's width is known after the first frame
        if (count > 1 && scroll.maxValue < 100000) scroll.animateScrollTo(scroll.maxValue * (dayIdx - first).coerceIn(0, count - 1) / (count - 1))
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in first until first + count) {
            val d = runCatching { LocalDate.parse(daily.str("time", i)) }.getOrNull() ?: continue
            val selected = i == dayIdx
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(38.dp).clip(RoundedCornerShape(12.dp))
                    .background(animateColorAsState(if (selected) Color(0xFF3E9BE9) else Color.Transparent, tween(280), label = "day").value)
                    .clickable { onSelectDay(i) }.padding(vertical = 5.dp)
            ) {
                Text(d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
                Text("${d.dayOfMonth}", color = Color.White, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

/** Full-screen day detail, opened by tapping a day in the 10-day forecast. */
@Composable
fun DayDetailDialog(
    placeName: String,
    daily: JSONObject,
    hourly: JSONObject,
    current: JSONObject,
    dayIdx: Int,
    todayIdx: Int,
    onSelectDay: (Int) -> Unit,
    onClose: () -> Unit
) {
    val h24 = android.text.format.DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current)
    fun icon(i: Int) = Data.symbol(hourly.num("weather_code", i), hourly.real("is_day", i) != 0.0)
    var feelsLike by remember(dayIdx) { mutableStateOf(false) }
    val dateStr = daily.str("time", dayIdx)
    val date = runCatching { LocalDate.parse(dateStr) }.getOrNull()
    val code = daily.num("weather_code", dayIdx)
    val high = daily.num("temperature_2m_max", dayIdx)
    val low = daily.num("temperature_2m_min", dayIdx)
    val feelsHigh = daily.num("apparent_temperature_max", dayIdx)
    val feelsLow = daily.num("apparent_temperature_min", dayIdx)

    // Hourly rows belonging to the selected date.
    val times = hourly.optJSONArray("time")
    val hours = (0 until (times?.length() ?: 0)).filter { times!!.optString(it).startsWith(dateStr) }
    val temps = hours.map { hourly.dbl(if (feelsLike) "apparent_temperature" else "temperature_2m", it) }
    val chanceHours = hours.filter { hourly.real("precipitation_probability", it) != null }
    val chances = chanceHours.map { hourly.dbl("precipitation_probability", it) }

    FullScreen(onClose) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val enter by animateFloatAsState(
            if (shown) 1f else 0f,
            spring(dampingRatio = 0.86f, stiffness = 210f), label = "sheet"
        )
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = enter
                translationY = (1f - enter) * 140f
                scaleX = 0.985f + 0.015f * enter
                scaleY = 0.985f + 0.015f * enter
            }
        ) {
            Sky(code, true, 70)
            Column(
                Modifier.fillMaxSize().background(Color(0xFF10131F).copy(alpha = .82f))
                    .systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClose) { Text("✕", color = Color.White, fontSize = 22.sp) }
                    Text(
                        "${Data.symbol(code)}  Conditions",
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(placeName, color = Color.White.copy(alpha = .7f), fontSize = 14.sp)
                }

                // Date strip: tap another day to switch the detail view.
                DayStrip(daily, dayIdx, todayIdx, onSelectDay)
                Spacer(Modifier.height(8.dp))
                Text(
                    date?.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH)) ?: dateStr,
                    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium
                )
                if (dayIdx == todayIdx) {
                    Text(
                        "${current.optDouble("temperature_2m").roundToInt()}°  ${Data.symbol(code, current.optInt("is_day", 1) == 1)}",
                        color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Light
                    )
                }
                Text("H:$high°  L:$low°   ·   ${Data.condition(code)}", color = Color.White, fontSize = 17.sp)
                Text(
                    "Feels like $feelsLow° to $feelsHigh°",
                    color = Color.White.copy(alpha = .75f), fontSize = 14.sp
                )
                Spacer(Modifier.height(14.dp))

                // Hourly temperature graph with Actual / Feels Like toggle.
                if (temps.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        hours.filterIndexed { idx, _ -> idx % 3 == 0 }.forEach { hIdx ->
                            Text(icon(hIdx), fontSize = 16.sp, color = Color.White)
                        }
                    }
                    LineChart(
                        values = temps,
                        minV = min(low.toDouble(), temps.min()) - 3,
                        maxV = max(high.toDouble(), temps.max()) + 3,
                        unit = "°",
                        labels = hours.map { clockText(hourly.str("time", it), h24) + "  " + icon(it) },
                        secondary = if (feelsLike) hours.map { hourly.dbl("temperature_2m", it) } else null,
                        secondaryLabel = "Actual"
                    )
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = .14f)).padding(4.dp)
                    ) {
                        listOf(false to "Actual", true to "Feels Like").forEach { (value, label) ->
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                                    .background(if (feelsLike == value) Color(0xFFB9A8E8) else Color.Transparent)
                                    .clickable { feelsLike = value }.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label, fontSize = 14.sp,
                                    color = if (feelsLike == value) Color(0xFF1B1B2E) else Color.White
                                )
                            }
                        }
                    }
                    Text(
                        if (feelsLike) "How warm or cold it feels, with wind and humidity."
                        else "The actual temperature.",
                        color = Color.White.copy(alpha = .75f), fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                }

                // Chance of precipitation graph.
                Text(
                    "Chance of Precipitation", color = Color.White, fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp)
                )
                Text(
                    "Daily chance: ${daily.shown("precipitation_probability_max", dayIdx, "%")}",
                    color = Color.White.copy(alpha = .8f), fontSize = 14.sp
                )
                if (chances.isNotEmpty()) {
                    LineChart(values = chances, minV = 0.0, maxV = 100.0, unit = "%", labels = chanceHours.map { clockText(hourly.str("time", it), h24) })
                    Text(
                        "The daily chance of precipitation tends to be higher than the chance for each hour.",
                        color = Color.White.copy(alpha = .75f), fontSize = 13.sp
                    )
                }
                val speedUnit=if(Units.imperial(androidx.compose.ui.platform.LocalContext.current))" mph" else " km/h"
                for((key,label,unit) in listOf(Triple("wind_speed_10m","Wind",speedUnit),Triple("relative_humidity_2m","Humidity","%"),Triple("uv_index","UV index",""))){
                    val valid=hours.filter{hourly.real(key,it)!=null}
                    if(valid.size>1){
                        val series=valid.map{hourly.dbl(key,it)}
                        Text(label,color=Color.White,fontSize=20.sp,modifier=Modifier.padding(top=14.dp))
                        LineChart(values=series,minV=0.0,maxV=if(unit=="%")100.0 else maxOf(1.0,series.maxOrNull()?:1.0),unit=unit,labels=valid.map{clockText(hourly.str("time",it),h24)})
                    }
                }


                // Precipitation totals.
                Text(
                    "Precipitation Totals", color = Color.White, fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                )
                DetailCard {
                    DetailRow("Rain", Units.precipMm(daily.dbl("rain_sum", dayIdx), Units.imperial(androidx.compose.ui.platform.LocalContext.current)))
                    HorizontalDivider(color = Color.White.copy(alpha = .15f))
                    DetailRow("Snowfall", Units.snowCm(daily.dbl("snowfall_sum", dayIdx), Units.imperial(androidx.compose.ui.platform.LocalContext.current)))
                    HorizontalDivider(color = Color.White.copy(alpha = .15f))
                    DetailRow("Hours with precipitation", "${daily.num("precipitation_hours", dayIdx)} h")
                }

                // Plain-language forecast summary for the day.
                Text(
                    "Forecast", color = Color.White, fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                )
                DetailCard {
                    Text(daySummary(daily, hourly, hours, dayIdx, todayIdx, current, h24), color = Color.White, fontSize = 16.sp)
                }

                // Comparison with the previous day.
                if (dayIdx > 0) {
                    val prevHigh = daily.num("temperature_2m_max", dayIdx - 1)
                    val prevLow = daily.num("temperature_2m_min", dayIdx - 1)
                    val diff = high - prevHigh
                    val wording = when {
                        diff >= 3 -> "The high temperature is warmer than the day before."
                        diff <= -3 -> "The high temperature is cooler than the day before."
                        else -> "The high temperature is similar to the day before."
                    }
                    Text(
                        "Daily Comparison", color = Color.White, fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                    )
                    DetailCard {
                        Text(wording, color = Color.White, fontSize = 15.sp)
                        Spacer(Modifier.height(8.dp))
                        CompareRow(if (dayIdx == todayIdx) "Today" else date?.dayOfWeek?.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) ?: "", low, high, min(low, prevLow), max(high, prevHigh))
                        CompareRow(if (dayIdx - 1 == todayIdx) "Today" else if (dayIdx - 1 == todayIdx - 1) "Yesterday" else "Previous", prevLow, prevHigh, min(low, prevLow), max(high, prevHigh))
                    }
                }

                // Wind / sun / UV facts for the day.
                Text(
                    "Details", color = Color.White, fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                )
                DetailCard {
                    DetailRow("Sunrise", clockText(daily.str("sunrise", dayIdx), h24))
                    HorizontalDivider(color = Color.White.copy(alpha = .15f))
                    DetailRow("Sunset", clockText(daily.str("sunset", dayIdx), h24))
                    HorizontalDivider(color = Color.White.copy(alpha = .15f))
                    DetailRow("UV index max", daily.shown("uv_index_max", dayIdx))
                    HorizontalDivider(color = Color.White.copy(alpha = .15f))
                    DetailRow("Wind max", "${daily.num("wind_speed_10m_max", dayIdx)} ${if(Units.imperial(androidx.compose.ui.platform.LocalContext.current))"mph" else "km/h"}")
                    HorizontalDivider(color = Color.White.copy(alpha = .15f))
                    DetailRow("Gusts max", "${daily.num("wind_gusts_10m_max", dayIdx)} ${if(Units.imperial(androidx.compose.ui.platform.LocalContext.current))"mph" else "km/h"}")
                }

                Text(
                    "About Feels Like Temperature", color = Color.White, fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                )
                DetailCard {
                    Text(
                        "Feels Like conveys how warm or cold it feels and can be different from the actual temperature. It is affected by humidity, sunlight, and wind.",
                        color = Color.White, fontSize = 15.sp
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun DetailCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF4A4470).copy(alpha = .55f), RoundedCornerShape(16.dp))
            .border(1.dp, Color.White.copy(alpha = .10f), RoundedCornerShape(16.dp)).padding(14.dp),
        content = content
    )
}

@Composable
fun DetailRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Color.White, fontSize = 16.sp)
        Text(value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun CompareRow(label: String, low: Int, high: Int, scaleLow: Int, scaleHigh: Int) {
    val range = (scaleHigh - scaleLow).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 15.sp, modifier = Modifier.width(86.dp))
        Text("$low°", color = Color.White.copy(alpha = .7f), fontSize = 15.sp, modifier = Modifier.width(42.dp))
        Canvas(Modifier.weight(1f).height(6.dp)) {
            drawLine(Color.Black.copy(alpha = .3f), Offset(0f, 3f), Offset(size.width, 3f), 6.dp.toPx(), StrokeCap.Round)
            drawLine(
                Brush.horizontalGradient(listOf(Color(0xFF7DDCFF), Color(0xFFFFD16B))),
                Offset(size.width * (low - scaleLow) / range, 3f),
                Offset(size.width * (high - scaleLow) / range, 3f),
                6.dp.toPx(), StrokeCap.Round
            )
        }
        Text("$high°", color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(start = 10.dp).width(42.dp))
    }
}

/** Simple filled line chart with hour axis (00 06 12 18) and value gridlines. */
@Composable
fun LineChart(
    values: List<Double>, minV: Double, maxV: Double, unit: String,
    labels: List<String> = emptyList(),
    secondary: List<Double>? = null, secondaryLabel: String = ""
) {
    val span = (maxV - minV).coerceAtLeast(1.0)
    fun chartNum(x:Double)=if(unit.trim() in listOf("mm","cm","inHg")) "%.2f".format(x) else x.roundToInt().toString()
    var scrub by remember(values) { mutableStateOf(-1) }
    // Scrub readout, like iOS Weather: time, condition and value while dragging.
    if (scrub in values.indices) {
        val label = labels.getOrNull(scrub) ?: ""
        Text(
            "$label   ${chartNum(values[scrub])}$unit" +
                if (secondary != null && scrub in secondary.indices)
                    "   ·   $secondaryLabel: ${secondary[scrub].roundToInt()}$unit" else "",
            color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp)
        )
    } else if (labels.isNotEmpty()) {
        Text(
            "Drag on the graph to see hourly values",
            color = Color.White.copy(alpha = .55f), fontSize = 12.sp,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
    var chartShown by remember(values) { mutableStateOf(false) }
    LaunchedEffect(values) { chartShown = true }
    val drawProgress by animateFloatAsState(
        if (chartShown) 1f else 0f, tween(750), label = "chart"
    )
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Canvas(
            Modifier.weight(1f).height(150.dp)
                .pointerInput(values) {
                    fun idxAt(x: Float) = if (values.size > 1)
                        (x / size.width * (values.size - 1)).roundToInt().coerceIn(0, values.size - 1) else 0
                    detectTapGestures { scrub = idxAt(it.x) }
                }
                .pointerInput(values) {
                    fun idxAt(x: Float) = if (values.size > 1)
                        (x / size.width * (values.size - 1)).roundToInt().coerceIn(0, values.size - 1) else 0
                    detectHorizontalDragGestures(
                        onDragStart = { scrub = idxAt(it.x) },
                        onHorizontalDrag = { change, _ -> scrub = idxAt(change.position.x) }
                    )
                }
        ) {
          clipRect(right = size.width * drawProgress) {
            val stepX = if (values.size > 1) size.width / (values.size - 1) else size.width
            fun y(v: Double) = (size.height - ((v - minV) / span * size.height)).toFloat()
            // Gridlines at quarters.
            for (g in 0..4) {
                val gy = size.height * g / 4
                drawLine(Color.White.copy(alpha = .14f), Offset(0f, gy), Offset(size.width, gy), 1f)
            }
            val line = Path()
            values.forEachIndexed { idx, v ->
                val x = idx * stepX
                if (idx == 0) line.moveTo(x, y(v)) else line.lineTo(x, y(v))
            }
            val fill = Path().apply {
                addPath(line)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(Color(0xFF3E9BE9).copy(alpha = .75f), Color(0xFF3E9BE9).copy(alpha = .08f))))
            drawPath(line, Color(0xFF9FD8FF), style = Stroke(width = 2.5f, cap = StrokeCap.Round))
            // High / low markers.
            val maxIdx = values.indices.maxByOrNull { values[it] } ?: 0
            val minIdx = values.indices.minByOrNull { values[it] } ?: 0
            drawCircle(Color.White, 4f, Offset(maxIdx * stepX, y(values[maxIdx])))
            drawCircle(Color.White, 4f, Offset(minIdx * stepX, y(values[minIdx])))
          }
            // Scrub line and dot, drawn above the chart.
            if (scrub in values.indices) {
                val stepX = if (values.size > 1) size.width / (values.size - 1) else size.width
                val sx = scrub * stepX
                val sy = (size.height - ((values[scrub] - minV) / span * size.height)).toFloat()
                drawLine(Color.White.copy(alpha = .85f), Offset(sx, 0f), Offset(sx, size.height), 2f)
                drawCircle(Color.White, 7f, Offset(sx, sy))
                drawCircle(Color(0xFF3E9BE9), 4.5f, Offset(sx, sy))
            }
        }
        Column(
            Modifier.height(150.dp).padding(start = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            for (g in 4 downTo 0) {
                Text(
                    "${chartNum(minV + span * g / 4)}$unit",
                    color = Color.White.copy(alpha = .7f), fontSize = 11.sp
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(end = 34.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        val h24 = android.text.format.DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current)
        (if (h24) listOf("00", "06", "12", "18", "23") else listOf("12 AM", "6 AM", "12 PM", "6 PM", "11 PM")).forEach {
            Text(it, color = Color.White.copy(alpha = .7f), fontSize = 11.sp)
        }
    }
}

private fun daySummary(
    daily: JSONObject,
    hourly: JSONObject,
    hours: List<Int>,
    dayIdx: Int,
    todayIdx: Int,
    current: JSONObject,
    h24: Boolean
): String {
    val code = daily.num("weather_code", dayIdx)
    val high = daily.num("temperature_2m_max", dayIdx)
    val low = daily.num("temperature_2m_min", dayIdx)
    val feelsLow = daily.num("apparent_temperature_min", dayIdx)
    val feelsHigh = daily.num("apparent_temperature_max", dayIdx)
    val chance = daily.num("precipitation_probability_max", dayIdx)
    val sb = StringBuilder()
    if (dayIdx == todayIdx) {
        sb.append("${current.optDouble("temperature_2m").roundToInt()}° now and ${Data.condition(current.optInt("weather_code", code)).lowercase()}. ")
        sb.append("It feels like about ${current.optDouble("apparent_temperature").roundToInt()}°. ")
    }
    // First hour with notable precipitation chance.
    val wetHour = hours.firstOrNull { hourly.dbl("precipitation_probability", it) >= 40 }
    if (wetHour != null) {
        val wetCode = hourly.num("weather_code", wetHour)
        val kind = when {
            wetCode in 71..77 || wetCode == 85 || wetCode == 86 -> "Snowy conditions"
            wetCode in 95..99 -> "Thunderstorms"
            wetCode in 66..67 -> "Freezing rain"
            wetCode in 56..57 -> "Freezing drizzle"
            else -> "Rain"
        }
        sb.append("$kind expected around ${clockText(hourly.str("time", wetHour), h24)}. ")
    } else if (chance >= 30) {
        sb.append("A $chance% chance of precipitation. ")
    } else {
        sb.append("${Data.condition(code)} conditions through the day. ")
    }
    sb.append("Temperature range is from $low° to $high° and feels like $feelsLow° to $feelsHigh°.")
    return sb.toString()
}

