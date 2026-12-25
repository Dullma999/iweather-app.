package com.skyglass.weather

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun longDate(w: Weather, day: Int): String = w.date(day).format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.ENGLISH))

/** The days along the top of a detail page, from yesterday on. */
@Composable
fun DayChips(w: Weather, day: Int, onDay: (Int) -> Unit) {
    val from = if (w.today > 0) -1 else 0; val days = (from until w.daysLeft).toList(); val scroll = rememberScrollState()
    LaunchedEffect(day, days.size) {
        withFrameNanos { } // its width is known after the first frame
        if (days.size > 1 && scroll.maxValue < 100000) scroll.animateScrollTo(scroll.maxValue * ((day - from - 1).coerceAtLeast(0)) / (days.size - 1))
    }
    Chips(days.map { if (it == 0) "Today" else w.dayName(it) + " " + w.date(it).dayOfMonth }, day - from, Modifier.padding(bottom = 14.dp), scroll = scroll) { onDay(days[it]) }
}

/** One day in the week list. [mode] 0 shows temperatures, 1 rain and snow, 2 wind. */
@Composable
fun DayRow(w: Weather, day: Int, days: Int, mode: Int, dated: Boolean, onClick: () -> Unit) {
    val all = 0 until days; val hi = w.d("temperature_2m_max", day); val lo = w.d("temperature_2m_min", day)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Open the day", role = Role.Button, onClick = onClick).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(w.dayName(day) + if (dated && day != 0) " ${w.date(day).dayOfMonth}" else "", Modifier.width(if (dated) 66.dp else 54.dp), fontWeight = FontWeight.Bold, maxLines = 1)
        WxIcon(w.d("weather_code", day)?.toInt() ?: 3, true, 32)
        Text(w.d("precipitation_probability_max", day).shown("%"), Modifier.padding(start = 5.dp).width(38.dp), fontSize = 15.sp, color = Ink.accent, maxLines = 1)
        when (mode) {
            1 -> {
                val rain = w.d("rain_sum", day) ?: 0.0; val snow = w.d("snowfall_sum", day) ?: 0.0
                val top = all.maxOf { (w.d("rain_sum", it) ?: 0.0) + (w.d("snowfall_sum", it) ?: 0.0) }
                LevelBar((rain + snow) / top.coerceAtLeast(1.0), if (snow > rain) Color.White else RainBlue, Modifier.weight(1f))
                Text(if (rain > .05 && snow > .05) Units.rain(rain) + "\n" + Units.snow(snow) else if (snow > .05) Units.snow(snow) else Units.rain(rain), Modifier.padding(start = 10.dp).width(70.dp), fontWeight = FontWeight.Bold, fontSize = 15.sp, textAlign = TextAlign.End)
            }
            2 -> {
                val gust = w.d("wind_gusts_10m_max", day)
                LevelBar((gust ?: 0.0) / all.maxOf { w.d("wind_gusts_10m_max", it) ?: 0.0 }.coerceAtLeast(20.0), Ink.good, Modifier.weight(1f))
                Text("${w.d("wind_speed_10m_max", day).shown()} · gusts ${gust.shown()}", Modifier.padding(start = 10.dp).width(104.dp), fontWeight = FontWeight.Bold, fontSize = 15.sp, textAlign = TextAlign.End, maxLines = 1)
            }
            else -> {
                Text(deg(lo?.roundToInt()), Modifier.width(40.dp), color = Ink.soft, textAlign = TextAlign.End, maxLines = 1)
                if (lo != null && hi != null) RangeBar(lo, hi, all.mapNotNull { w.d("temperature_2m_min", it) }.min(), all.mapNotNull { w.d("temperature_2m_max", it) }.max(), Modifier.padding(horizontal = 9.dp).weight(1f), if (day == 0) w.temp?.toDouble() else null)
                else Spacer(Modifier.weight(1f))
                Text(deg(hi?.roundToInt()), Modifier.width(38.dp), fontWeight = FontWeight.Bold, textAlign = TextAlign.End, maxLines = 1)
            }
        }
    }
    if (day < days - 1) Divide()
}

/** The coming two weeks: temperatures as a curve, the air, and a row for each day. */
@Composable
fun FourteenDays(w: Weather, air: JSONObject?, go: (Int) -> Unit, open: (Detail) -> Unit) {
    var mode by remember { mutableIntStateOf(0) }
    val n = min(14, w.daysLeft); val days = 0 until n
    Page((if (n > 0) "$n days" else "14 days") + " · " + displayCity(w.place.name), onClose = { go(0) }, tab = 2, go = go, wide = true) {
        if (n == 0) { Panel { Text("The forecast is not loaded yet. Open Today and pull down to refresh.") }; return@Page }
        Columns({
            Panel { Cells {
                Cell("Coldest", deg(days.mapNotNull { w.d("temperature_2m_min", it) }.minOrNull()?.roundToInt()), big = true); Cell("Warmest", deg(days.mapNotNull { w.d("temperature_2m_max", it) }.maxOrNull()?.roundToInt()), big = true)
                Cell("Rain", "${days.sumOf { w.d("rain_sum", it) ?: 0.0 }.roundToInt()} mm", big = true); Cell("Snow", "${days.sumOf { w.d("snowfall_sum", it) ?: 0.0 }.roundToInt()} cm", big = true)
            } }
            DaysCurve(w, days)
            AirCard(air) { open(Detail.Air) }
        }) {
            Chips(listOf("Weather", "Rain", "Wind"), mode, Modifier.padding(bottom = 10.dp), fill = true) { mode = it }
            Panel { for (i in days) DayRow(w, i, n, mode, true) { open(Detail.Day(i)) } }
            if (n < 14) Text("This forecast model looks $n days ahead.", Modifier.padding(horizontal = 6.dp), color = Ink.soft)
        }
    }
}

/** Everything about one day. */
@Composable
fun DayDetail(w: Weather, day: Int, onDay: (Int) -> Unit, onClose: () -> Unit) {
    var feels by remember { mutableStateOf(false) }
    val hours = remember(w, day) { w.hoursOf(day) }
    fun d(key: String) = w.d(key, day)
    fun series(key: String) = hours.mapNotNull { i -> w.h(key, i)?.let { i to it } }
    val hi = d("temperature_2m_max")?.roundToInt(); val lo = d("temperature_2m_min")?.roundToInt()
    Page(longDate(w, day), onClose, wide = true) {
        DayChips(w, day, onDay)
        Row(Modifier.padding(start = 6.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            WxIcon(d("weather_code")?.toInt() ?: 3, true, 66)
            Column(Modifier.padding(start = 14.dp)) {
                Text("${deg(hi)} / ${deg(lo)}", fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
                Text(w.story(day), color = Ink.soft)
            }
        }
        Columns({
        val temps = series("temperature_2m"); val felt = series("apparent_temperature")
        val shown = if (feels && felt.size == temps.size) felt else temps
        Curve(if (feels) "Feels like" else "Temperature", w, shown.map { it.first }, shown.map { it.second }, { deg(it.roundToInt()) }, second = (if (feels) temps else null)?.map { it.second }) {
            Spacer(Modifier.height(10.dp)); Chips(listOf("Real", "Feels like"), if (feels) 1 else 0, fill = true, idle = Color.Black.copy(alpha = .22f)) { feels = it == 1 }
        }
        RainBars(w, hours)
        }) {
        val chance = series("precipitation_probability")
        Curve("Chance of rain or snow", w, chance.map { it.first }, chance.map { it.second }, { it.shown("%") }, RainBlue, 0.0, 100.0)
        val gust = series("wind_gusts_10m"); val wind = series("wind_speed_10m")
        Curve("Gusts", w, gust.map { it.first }, gust.map { it.second }, { it.shown(" " + w.speed) }, Ink.good, 0.0, second = wind.map { it.second }.takeIf { it.size == gust.size })
        Panel {
            Fact("Wind", "${d("wind_speed_10m_max").shown(" " + w.speed)}, gusts ${d("wind_gusts_10m_max").shown()}")
            Fact("Feels like", "${deg(d("apparent_temperature_max")?.roundToInt())} / ${deg(d("apparent_temperature_min")?.roundToInt())}")
            Fact("Rain", Units.rain(d("rain_sum") ?: 0.0)); Fact("Snow", Units.snow(d("snowfall_sum") ?: 0.0))
            val rise = w.sunriseOn(day); val set = w.sunsetOn(day)
            Fact("Sunrise and sunset", if (rise == null || set == null) w.sunNote.ifEmpty { "—" } else clockLabel(rise, w.h24) + " · " + clockLabel(set, w.h24))
            Fact("Humidity", series("relative_humidity_2m").map { it.second }.let { v -> if (v.isEmpty()) "—" else "${v.min().roundToInt()} to ${v.max().roundToInt()}%" })
            Fact("UV", d("uv_index_max")?.let { "${it.roundToInt()} · ${uvName(it)}" } ?: "—", last = true)
        }
        val before = w.d("temperature_2m_max", day - 1); val beforeLow = w.d("temperature_2m_min", day - 1); val high = d("temperature_2m_max"); val low = d("temperature_2m_min")
        if (before != null && beforeLow != null && high != null && low != null) Panel("Compared with the day before") {
            val diff = (high - before).roundToInt()
            Text(if (diff >= 1) "$diff° warmer" else if (diff <= -1) "${-diff}° colder" else "About the same", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            for ((name, a, b) in listOf(Triple("This day", low, high), Triple("Day before", beforeLow, before))) Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.width(88.dp), color = Ink.soft); Text(deg(a.roundToInt()), Modifier.width(42.dp), textAlign = TextAlign.End)
                RangeBar(a, b, min(low, beforeLow), max(high, before), Modifier.padding(horizontal = 9.dp).weight(1f)); Text(deg(b.roundToInt()), Modifier.width(42.dp), fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
            }
        }
        }
    }
}
