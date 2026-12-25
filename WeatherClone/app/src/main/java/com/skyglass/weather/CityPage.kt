package com.skyglass.weather

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.roundToInt

private val headerShadow = Shadow(Color(0xFF102A3A).copy(alpha = .60f), Offset(0f, 2f), 7f)

fun isoMinutes(iso: String?): Int {
    val p = (iso?.takeLast(5) ?: "").split(":")
    return if (p.size == 2) (p[0].toIntOrNull() ?: 12) * 60 + (p[1].toIntOrNull() ?: 0) else 720
}

fun clockLabel(m: Int, h24: Boolean): String {
    val hour = (m / 60) % 24; val min = "%02d".format(m % 60)
    return if (h24) "%02d:%s".format(hour, min) else "${if (hour % 12 == 0) 12 else hour % 12}:$min ${if (hour < 12) "AM" else "PM"}"
}

/** Space that keeps the first card below the painted scene. */
@Composable
fun SceneGap() {
    val cfg = LocalConfiguration.current
    val scene = when { cfg.screenHeightDp < 480 -> 330; cfg.screenWidthDp >= 840 -> 520; cfg.screenWidthDp >= 600 -> 470; else -> 365 }
    val cap = (cfg.screenHeightDp * .58f).toInt().coerceAtLeast(330)
    Spacer(Modifier.height((minOf(scene, cap) - 330).coerceAtLeast(22).dp))
}

// Its own function, so counting to a new value redraws only this text.
@Composable
private fun BigTemperature(target: Int?) {
    val shown by animateIntAsState(target ?: 0, spring(dampingRatio = .9f, stiffness = 120f), label = "temp")
    Text(if (target != null) "$shown°" else "—", fontSize = 96.sp, fontWeight = FontWeight.Light, color = Color.White,
        style = TextStyle(shadow = headerShadow), lineHeight = 100.sp, letterSpacing = (-3).sp, fontFamily = FontFamily.SansSerif)
}

/** The big temperature block. The loaded city and the city being swiped in both use it, so they line up exactly. */
@Composable
fun CityHeader(c: JSONObject?, h: JSONObject?, d: JSONObject?, todayIdx: Int, cityNow: LocalDateTime,
    temp: Int?, condition: String, speedUnit: String, source: String?, modifier: Modifier = Modifier) {
    val style = TextStyle(shadow = headerShadow)
    Column(modifier.fillMaxWidth()) {
        BigTemperature(temp)
        if (c != null && d != null) {
            Text("H: ${d.num("temperature_2m_max", todayIdx)}°   L: ${d.num("temperature_2m_min", todayIdx)}°", fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = .96f), style = style, fontFamily = FontFamily.SansSerif)
            val times = h?.optJSONArray("time"); val dayAgo = cityNow.minusHours(24).toString().take(13)
            val y = (0 until (times?.length() ?: 0)).firstOrNull { times!!.optString(it).take(13) == dayAgo }
            val diff = if (y == null) Double.NaN else c.optDouble("temperature_2m") - (h?.optJSONArray("temperature_2m")?.optDouble(y, Double.NaN) ?: Double.NaN)
            if (!diff.isNaN() && abs(diff) >= 0.5) Text(
                if (diff < 0) "▼ ${abs(diff).roundToInt()}° cooler than yesterday" else "▲ ${diff.roundToInt()}° warmer than yesterday",
                fontSize = 14.sp, color = Color(0xFFBFE3FF), style = style, fontFamily = FontFamily.SansSerif)
        }
        Text(condition, fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, color = Color.White, style = style, fontFamily = FontFamily.SansSerif)
        if (c != null && d != null) {
            val h24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
            val det = TextStyle(color = Color.White.copy(alpha = .94f), fontSize = 15.sp, shadow = headerShadow, fontFamily = FontFamily.SansSerif)
            // Tablet landscape: details stay together on the left (capped
            // width), never split across the wide scene.
            Column(Modifier.widthIn(max = 430.dp).fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                    Text("\uD83C\uDF21 Feels like ${c.optDouble("apparent_temperature").roundToInt()}°", Modifier.weight(1f), style = det)
                    Text("≋ Wind ${c.optDouble("wind_speed_10m").roundToInt()} $speedUnit", Modifier.weight(1f), style = det)
                }
                Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
                    Text("\uD83D\uDCA7 Humidity ${c.optInt("relative_humidity_2m")}%", Modifier.weight(1f), style = det)
                    Text("↑ Sunrise ${clockLabel(isoMinutes(d.optJSONArray("sunrise")?.optString(todayIdx)), h24)}", Modifier.weight(1f), style = det)
                }
                Text("↓ Sunset ${clockLabel(isoMinutes(d.optJSONArray("sunset")?.optString(todayIdx)), h24)}", Modifier.padding(top = 3.dp), style = det)
            }
        }
        if (source != null) Text(source, fontSize = 11.sp, lineHeight = 14.sp, color = Color.White.copy(alpha = .78f), style = style, maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = 10.dp))
    }
}

/** A saved city while it slides in: its real header and hourly card from the saved forecast. */
@Composable
fun CityPeek(place: Place, j: JSONObject?, mode: Int, imperial: Boolean, speedUnit: String) {
    val c = j?.optJSONObject("current"); val d = j?.optJSONObject("daily"); val h = j?.optJSONObject("hourly")
    val now = remember(j) { LocalDateTime.ofEpochSecond(System.currentTimeMillis() / 1000 + (j?.optInt("utc_offset_seconds") ?: 0), 0, ZoneOffset.UTC) }
    val dates = d?.optJSONArray("time"); val today = now.toLocalDate().toString()
    val idx = (0 until (dates?.length() ?: 0)).firstOrNull { dates!!.optString(it) == today } ?: if ((dates?.length() ?: 0) > 1) 1 else 0
    val code = c?.optInt("weather_code", -1) ?: -1
    val theme = wxThemeFor(code, c?.optInt("is_day", 1) == 1)
    CompositionLocalProvider(LocalWx provides theme, LocalContentColor provides theme.fg) {
        // Same bottom edge as the loaded page, so nothing shows behind the tabs.
        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 114.dp).clipToBounds().wrapContentHeight(androidx.compose.ui.Alignment.Top, unbounded = true).padding(start = 16.dp, end = 16.dp, top = 18.dp)) {
            CityHeader(c, h, d, idx, now, c?.optDouble("temperature_2m")?.takeIf { it.isFinite() }?.roundToInt(),
                if (c == null) displayCity(place.name) else Data.condition(code), speedUnit, null)
            SceneGap()
            val times = h?.optJSONArray("time")
            if (h != null && times != null) {
                val start = (0 until times.length()).firstOrNull { times.optString(it).take(13) >= now.toString().take(13) } ?: (times.length() - 24).coerceAtLeast(0)
                HourlyCard(h, start, times, mode, {}, imperial, speedUnit) {}
                Glass("${((dates?.length() ?: 15) - idx).coerceIn(1, 14)}-DAY FORECAST") { Spacer(Modifier.height(420.dp)) }
            }
        }
    }
}
