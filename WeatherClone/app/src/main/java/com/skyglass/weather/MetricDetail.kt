package com.skyglass.weather

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** What the small boxes on the Today page open. [say] writes a value with its unit. */
enum class Metric(val title: String, val field: String) {
    Wind("Wind", "wind_speed_10m"), Rain("Rain and snow", "precipitation"), Uv("UV", "uv_index"), Humidity("Humidity", "relative_humidity_2m"),
    Pressure("Pressure", "surface_pressure"), Visibility("Visibility", "visibility"), Cloud("Cloud cover", "cloud_cover");

    fun say(v: Double, w: Weather) = when (this) {
        Wind -> v.shown(" " + w.speed); Rain -> Units.rain(v); Uv -> v.shown(); Humidity, Cloud -> v.shown("%")
        Pressure -> Units.pressure(v, w.imperial); Visibility -> Units.sight(v / 1000, w.imperial)
    }
}

@Composable
fun MetricDetail(w: Weather, metric: Metric, onClose: () -> Unit) {
    var day by remember { mutableIntStateOf(0) }
    val hours = remember(w, day) { w.hoursOf(day) }
    fun series(key: String, d: Int = day) = (if (d == day) hours else w.hoursOf(d)).mapNotNull { i -> w.h(key, i)?.let { i to it } }
    val points = series(metric.field); val v = points.map { it.second }
    fun say(x: Double) = metric.say(x, w)
    Page(metric.title, onClose) {
        DayChips(w, day) { day = it }
        if (v.isEmpty()) { Panel { Text("This forecast model has no values for this day.") }; return@Page }
        val now = if (day == 0) when (metric) { Metric.Wind -> w.wind?.toDouble(); Metric.Humidity -> w.humidity?.toDouble(); Metric.Pressure -> w.pressure; Metric.Cloud -> w.cloud.toDouble(); Metric.Rain -> null; else -> w.h(metric.field) } else null
        val rain = w.d("rain_sum", day) ?: 0.0; val snow = w.d("snowfall_sum", day) ?: 0.0
        Column(Modifier.padding(start = 6.dp, bottom = 14.dp)) {
            Text(if (metric == Metric.Rain) listOfNotNull(Units.rain(rain).takeIf { rain > .05 || snow <= .05 }, Units.snow(snow).takeIf { snow > .05 }).joinToString(" · ") else if (now != null) say(now) else "${say(v.min())} to ${say(v.max())}",
                fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
            Text(when (metric) {
                Metric.Wind -> "Gusts up to ${w.d("wind_gusts_10m_max", day).shown(" " + w.speed)}" + (w.windFrom?.takeIf { day == 0 }?.let { ", now from the ${windName(it)}" } ?: "")
                Metric.Rain -> w.story(day)
                Metric.Uv -> (w.d("uv_index_max", day) ?: v.max()).let { "Highest ${it.shown()} · ${uvName(it)}. " + if (it < 3) "No protection needed." else "Wear sunscreen and a hat around midday." }
                Metric.Pressure -> if (abs(v.last() - v.first()) < 1.5) "Steady through the day" else if (v.last() > v.first()) "Rising through the day, usually calmer weather" else "Falling through the day, often a sign of rain, snow or wind"
                Metric.Visibility -> if (v.min() >= 10000) "Clear all day" else "Lowest around ${hourLabel(w.hourOf(points[v.indexOf(v.min())].first), w.h24)}"
                else -> "From ${say(v.min())} to ${say(v.max())}"
            }, color = Ink.soft)
        }
        val at = points.map { it.first }
        when (metric) {
            Metric.Rain -> {
                RainBars(w, hours)
                val chance = series("precipitation_probability"); Curve("Chance of rain or snow", w, chance.map { it.first }, chance.map { it.second }, { it.shown("%") }, RainBlue, 0.0, 100.0)
            }
            Metric.Wind -> {
                val gust = series("wind_gusts_10m"); Curve("Gusts", w, gust.map { it.first }, gust.map { it.second }, ::say, Ink.good, 0.0, second = v.takeIf { it.size == gust.size })
                Text("The thin line is the steady wind.", Modifier.padding(start = 6.dp, bottom = 12.dp), color = Ink.soft)
            }
            Metric.Humidity -> {
                Curve(metric.title, w, at, v, ::say, low = 0.0, high = 100.0)
                val dew = series("dew_point_2m"); Curve("Dew point", w, dew.map { it.first }, dew.map { it.second }, { it.shown("°").replace('-', '−') })
            }
            Metric.Cloud -> Curve(metric.title, w, at, v, ::say, low = 0.0, high = 100.0)
            Metric.Uv, Metric.Visibility -> Curve(metric.title, w, at, v, ::say, if (metric == Metric.Uv) Ink.warn else Ink.accent, 0.0)
            Metric.Pressure -> Curve(metric.title, w, at, v, ::say)
        }
        Panel {
            fun hour(x: Double) = hourLabel(w.hourOf(points[v.indexOf(x)].first), w.h24)
            Fact("Highest", "${say(v.max())} at ${hour(v.max())}")
            if (metric != Metric.Uv && metric != Metric.Rain) Fact("Lowest", "${say(v.min())} at ${hour(v.min())}")
            val before = series(metric.field, day - 1).map { it.second }
            if (metric == Metric.Rain) Fact("Day before", if (before.isEmpty()) "—" else listOf(Units.rain(w.d("rain_sum", day - 1) ?: 0.0), Units.snow(w.d("snowfall_sum", day - 1) ?: 0.0)).joinToString(" · "), last = true)
            else { Fact("Average", say(v.average()), last = before.isEmpty()); if (before.isNotEmpty()) Fact("Average the day before", say(before.average()), last = true) }
        }
    }
}
