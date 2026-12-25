package com.skyglass.weather

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

// ---------- Reading the forecast ----------
/** The value, or null when the provider sent none. */
fun JSONObject.real(key: String, i: Int): Double? = optJSONArray(key)?.optDouble(i, Double.NaN)?.takeIf { it.isFinite() }
private fun JSONObject.real(key: String): Double? = optDouble(key, Double.NaN).takeIf { it.isFinite() }
fun JSONObject.str(key: String, i: Int): String = optJSONArray(key)?.optString(i, "") ?: ""
/** Rounded for display, "—" when there is no value: a blank must never look like 0. */
fun Double?.shown(unit: String = "") = if (this == null) "—" else "${roundToInt()}$unit"

// ---------- Times ----------
/** Minutes since midnight of an ISO time, or null. */
fun isoMinutes(iso: String?): Int? {
    val p = (iso?.takeLast(5) ?: "").split(":")
    return if (p.size == 2) (p[0].toIntOrNull() ?: return null) * 60 + (p[1].toIntOrNull() ?: return null) else null
}
fun clockLabel(minute: Int, h24: Boolean): String {
    val m = Math.floorMod(minute, 1440); val h = m / 60
    return if (h24) "%02d:%02d".format(Locale.US, h, m % 60) else "${if (h % 12 == 0) 12 else h % 12}:${"%02d".format(Locale.US, m % 60)} ${if (h < 12) "AM" else "PM"}"
}
/** "6 PM", or "18:00" on a 24-hour phone. */
fun hourLabel(hour: Int, h24: Boolean) = if (h24) "%02d:00".format(Locale.US, hour) else "${if (hour % 12 == 0) 12 else hour % 12} ${if (hour < 12) "AM" else "PM"}"

/**
 * Everything shown about one place, worked out from its saved forecast for the hour it is now.
 * The pages, the city list and the widgets all read it from here, so they always agree.
 */
class Weather(val place: Place, json: JSONObject?, reading: Data.Reading?, val imperial: Boolean, val h24: Boolean, val updated: Long = 0L, val ms: Long = System.currentTimeMillis()) {
    private val current = json?.optJSONObject("current")
    val hourly: JSONObject? = json?.optJSONObject("hourly")
    val daily: JSONObject? = json?.optJSONObject("daily")
    val ready = current != null
    /** The city's own clock, never the phone's. */
    val offset = json?.optLong("utc_offset_seconds") ?: (java.util.TimeZone.getDefault().getOffset(ms) / 1000L)
    val now: LocalDateTime = LocalDateTime.ofEpochSecond(ms / 1000 + offset, 0, ZoneOffset.UTC)
    val minute = now.hour * 60 + now.minute
    private val hours = hourly?.optJSONArray("time")
    private val dates = daily?.optJSONArray("time")
    /** Places of this hour and this day in the forecast; -1 when it is too old to hold them. */
    val hour = now.toString().take(13).let { h -> (0 until (hours?.length() ?: 0)).firstOrNull { hours!!.optString(it).take(13) == h } ?: -1 }
    val today = now.toLocalDate().toString().let { d -> (0 until (dates?.length() ?: 0)).firstOrNull { dates!!.optString(it) == d } ?: -1 }
    val hoursLeft = if (hour < 0) 0 else hours!!.length() - hour
    val daysLeft = if (today < 0) 0 else dates!!.length() - today

    fun h(key: String, ahead: Int = 0): Double? = if (hour < 0 || hour + ahead < 0) null else hourly?.real(key, hour + ahead)
    fun d(key: String, ahead: Int = 0): Double? = if (today < 0 || today + ahead < 0) null else daily?.real(key, today + ahead)

    // The provider's reading of this moment holds for an hour and a half. After that the hourly forecast is nearer the truth.
    private val fresh = runCatching { abs(Duration.between(LocalDateTime.parse(current!!.optString("time")), now).toMinutes()) < 90 }.getOrDefault(false)
    private fun live(key: String) = (if (fresh) current?.real(key) else null) ?: h(key) ?: current?.real(key)

    val temp: Int? = reading?.temp ?: live("temperature_2m")?.roundToInt()
    val code: Int = reading?.code ?: live("weather_code")?.toInt() ?: 3
    val cond: String = if (!ready) "" else reading?.text?.ifBlank { null }?.lowercase()?.replaceFirstChar { it.uppercase() } ?: Data.condition(code)
    val feels = live("apparent_temperature")?.roundToInt()
    val wind = live("wind_speed_10m")?.roundToInt()
    val gust = live("wind_gusts_10m")?.roundToInt()
    val windFrom = live("wind_direction_10m")
    val humidity = live("relative_humidity_2m")?.roundToInt()
    val cloud = live("cloud_cover")?.roundToInt() ?: 50
    val pressure = live("surface_pressure")
    val visibility = h("visibility")
    val speed = if (imperial) "mph" else "km/h"
    val hi = d("temperature_2m_max")?.roundToInt()
    val lo = d("temperature_2m_min")?.roundToInt()
    val chance = d("precipitation_probability_max")?.roundToInt()
    val windKmh = (wind ?: 0) * (if (imperial) 1 / .621371 else 1.0)
    val gustKmh = gust?.let { if (imperial) it / .621371 else it.toDouble() }

    // Far north and south the sun can stay up or down all day. The provider then sends midnight for both times.
    private fun sunTime(key: String, ahead: Int): Int? {
        val i = today + ahead; if (today < 0 || i < 0) return null
        val rise = daily?.str("sunrise", i).orEmpty(); val set = daily?.str("sunset", i).orEmpty()
        if (rise == set) return null
        val iso = if (key == "sunrise") rise else set
        return isoMinutes(iso)?.let { if (iso.take(10) > daily!!.str("time", i)) it + 1440 else it }
    }
    fun sunriseOn(ahead: Int) = sunTime("sunrise", ahead)
    fun sunsetOn(ahead: Int) = sunTime("sunset", ahead)
    val sunrise = sunriseOn(0)
    val sunset = sunsetOn(0)
    /** What to say when there is no sunrise or sunset today; empty on a normal day. */
    val sunNote = if (!ready || today < 0 || sunrise != null && sunset != null) "" else
        if (Astro.noonHeight(ms, place.lat) > 0) "The sun stays up all day" else "The sun stays down all day"
    val day = if (sunrise != null && sunset != null) minute in sunrise..sunset else (current?.optInt("is_day", 1) ?: 1) != 0
    /** Which of the four pictures fits this moment. */
    val part = if (sunrise == null || sunset == null) (if (day) "day" else "night") else if (abs(minute - sunrise) <= 45) "sunrise" else if (abs(minute - sunset) <= 45) "sunset" else if (day) "day" else "night"
    /** The winter pictures: while it snows, and as long as snow lies on the ground. */
    val white = snowy(code) || (h("snow_depth") ?: 0.0) >= .03
    fun heaven() = heavenAt(ms, place.lat, place.lon, minute, sunrise, sunset)

    fun dayAt(ahead: Int) = if (ahead == 0) day else h("is_day", ahead) != 0.0
    fun hourOf(ahead: Int) = now.plusHours(ahead.toLong()).hour
    /** The hours of one day, counted from now. */
    fun hoursOf(day: Int): List<Int> = if (hour < 0) emptyList() else date(day).toString().let { d -> (0 until hours!!.length()).filter { hours.optString(it).take(10) == d }.map { it - hour } }
    fun hourName(ahead: Int) = if (ahead == 0) "Now" else hourLabel(hourOf(ahead), h24)
    fun date(ahead: Int): LocalDate = now.toLocalDate().plusDays(ahead.toLong())
    fun dayName(ahead: Int, full: Boolean = false): String = if (ahead == 0) "Today" else if (ahead == -1 && full) "Yesterday" else date(ahead).dayOfWeek.getDisplayName(if (full) java.time.format.TextStyle.FULL else java.time.format.TextStyle.SHORT, Locale.ENGLISH)
    /** A moment as the city's clock shows it. */
    fun clock(at: Long) = clockLabel(LocalDateTime.ofEpochSecond(at / 1000 + offset, 0, ZoneOffset.UTC).let { it.hour * 60 + it.minute }, h24)
    fun celsius(v: Double) = if (imperial) (v - 32) * 5 / 9 else v

    /** The day in a few words: "Rain, then snow after 7 PM". For today only the hours still to come. */
    fun story(day: Int): String {
        val hours = hoursOf(day).filter { it >= 0 || day != 0 }; if (hours.isEmpty()) return d("weather_code", day)?.let { Data.condition(it.toInt()) }.orEmpty()
        fun kind(i: Int) = (h("weather_code", i)?.toInt() ?: -1).let { if (it in FREEZING) "Freezing rain" else if (it in 95..99) "Thunderstorms" else if (snowy(it)) "Snow" else if (rainy(it)) "Rain" else "" }
        val kinds = hours.map { kind(it) }; val first = kinds.indexOfFirst { it.isNotEmpty() }
        fun at(k: Int) = hourLabel(hourOf(hours[k]), h24)
        if (first < 0) return when (hours.groupingBy { h("weather_code", it)?.toInt() ?: 3 }.eachCount().maxBy { it.value }.key) { 0, 1 -> if (day == 0 && !this.day) "Clear night" else "Mostly clear"; 2 -> "Partly cloudy"; 45, 48 -> "Foggy"; else -> "Cloudy" } + ", no rain or snow"
        val next = (first + 1 until kinds.size).firstOrNull { kinds[it].isNotEmpty() && kinds[it] != kinds[first] }
        if (next != null) return "${kinds[first]}${if (first > 0) " from ${at(first)}" else ""}, then ${kinds[next].lowercase()} after ${at(next)}"
        val end = (first until kinds.size).last { kinds[it].isNotEmpty() } + 1
        return kinds[first] + if (first == 0 && end >= kinds.size) (if (day == 0) " for the rest of the day" else " all day") else if (first == 0) " until ${at(end)}" else if (end >= kinds.size) " from ${at(first)}" else " from ${at(first)} to ${at(end)}"
    }

    /** Total of the coming [n] hours, or null when some hours are missing. Each hour holds what fell in the hour before it. */
    fun sum(key: String, n: Int): Double? = (1..n).map { h(key, it) ?: return null }.sum()

    companion object {
        fun of(c: Context, p: Place) = Weather(p, Data.cached(c, p), Data.observed(c, p), Units.imperial(c), DateFormat.is24HourFormat(c), Data.cacheTime(c, p))
    }
}

fun windName(degrees: Double) = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")[Math.floorMod((degrees / 45).roundToInt(), 8)]
fun uvName(uv: Double) = when { uv < 3 -> "Low"; uv < 6 -> "Moderate"; uv < 8 -> "High"; uv < 11 -> "Very high"; else -> "Extreme" }
val FREEZING = listOf(56, 57, 66, 67)
fun snowy(code: Int) = code in 71..77 || code == 85 || code == 86
fun rainy(code: Int) = code in 51..67 || code in 80..82 || code in 95..99

/** The road, estimated from the forecast. Shown on Today, on the Drive page and on the widget. */
class Road(private val w: Weather) {
    private val ahead = (0 until 24).filter { w.h("temperature_2m", it) != null }
    private fun code(i: Int) = w.h("weather_code", i)?.toInt() ?: -1
    /** Hours with freezing rain in the coming day, and when it starts. */
    val freezing = ahead.filter { code(it) in FREEZING }
    val snow24 = w.sum("snowfall", 24) ?: 0.0

    /** Black ice: 0 unlikely, 1 possible, 2 likely. */
    val ice: Int = run {
        val t = w.temp?.let { w.celsius(it.toDouble()) } ?: return@run 0
        val spread = w.h("dew_point_2m")?.let { w.celsius(w.h("temperature_2m") ?: return@let 99.0) - w.celsius(it) } ?: 99.0
        val wet = (-6..3).sumOf { w.h("precipitation", it) ?: 0.0 }
        when {
            freezing.any { it <= 2 } || w.code in FREEZING -> 2
            t in -4.0..2.0 && spread <= 2.5 && wet > .2 -> 2
            t in -12.0..3.0 && spread <= 3.0 && wet > .05 -> 1
            t in -2.0..1.0 && spread <= 1.5 -> 1
            freezing.any { it <= 6 } -> 1
            else -> 0
        }
    }

    /** 100 is a perfect road. */
    fun score(i: Int): Int {
        var s = 100.0; val gust = (w.h("wind_gusts_10m", i) ?: 0.0) * (if (w.imperial) 1 / .621371 else 1.0)
        val rain = w.h("precipitation", i) ?: 0.0; val snow = w.h("snowfall", i) ?: 0.0; val sight = (w.h("visibility", i) ?: 10000.0) / 1000
        s -= max(0.0, gust - 40) * .8 + rain * 9 + snow * 25
        if (sight < 5) s -= (5 - sight) * 8
        if (code(i) in FREEZING) s -= 45
        if (code(i) in 95..99) s -= 25
        if ((w.h("temperature_2m", i)?.let(w::celsius) ?: 9.0) in -3.0..1.0 && rain > 0) s -= 15
        return s.roundToInt().coerceIn(0, 100)
    }
    val scores = ahead.take(12).map { it to score(it) }
    private val risk = if (scores.isEmpty()) 0 else 100 - scores.take(4).map { it.second }.average().roundToInt()
    val word = if (scores.isEmpty()) "" else if (ice == 2 || risk >= 50) "Take great care" else if (ice == 1 || risk >= 25) "Take care" else if (risk >= 12) "Fair" else "Good"
    val color: Color = when (word) { "Take great care" -> Ink.bad; "Take care" -> Ink.warn; else -> Ink.good }
    val iceWord = listOf("Unlikely", "Possible", "Likely")[ice]
    val iceColor: Color = listOf(Color.White, Ink.warn, Ink.bad)[ice]

    /** The app's own warning for drivers when there is no official one: title and when. */
    fun caution(): Pair<String, String>? {
        fun from(i: Int) = if (i == 0) "Now" else "From about " + w.hourName(i)
        freezing.firstOrNull { it <= 9 }?.let { return "Freezing rain likely" to from(it) }
        ahead.firstOrNull { it <= 9 && ((w.h("snowfall", it) ?: 0.0) >= 1.0 || snowy(code(it)) && (w.h("visibility", it) ?: 9e9) < 1000) }?.let { return "Heavy snow, poor visibility" to from(it) }
        ahead.firstOrNull { it <= 6 && (w.h("visibility", it) ?: 9e9) < 500 }?.let { return "Dense fog" to from(it) }
        val g = ahead.take(10).maxByOrNull { w.h("wind_gusts_10m", it) ?: 0.0 }; val gust = g?.let { w.h("wind_gusts_10m", it) } ?: 0.0
        if (gust * (if (w.imperial) 1 / .621371 else 1.0) >= 60) return "Strong gusts, up to ${gust.roundToInt()} ${w.speed}" to from(g!!) + ". Take care with a high or empty trailer"
        return null
    }
}
