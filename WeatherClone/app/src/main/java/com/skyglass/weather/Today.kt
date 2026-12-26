package com.skyglass.weather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The pages that open from the Today page. */
sealed interface Detail {
    class Day(val day: Int) : Detail
    class Of(val metric: Metric) : Detail
    data object Warnings : Detail
    data object Air : Detail
    data object Past : Detail
}

/** What was just loaded for the city on screen, besides its forecast. */
class Live(val alerts: List<WxAlert>, val alertState: AlertState, val nextHour: NextHour?, val air: JSONObject?, val source: String?, val problem: String, val blocked: Boolean, val cities: List<Place>, val cards: Set<String>)

val homeCards = listOf("winter" to "Roads now", "grid" to "Wind, rain, UV and more", "air" to "Air quality", "moon" to "Sun and moon", "history" to "Compared with last year", "extras" to "Lightning, other cities, northern lights")

private val shadow = TextStyle(shadow = Shadow(Color(0xD0061722), Offset(0f, 2f), 16f))

/** A city's page. [live] is null while it slides in: then the saved forecast is shown and nothing is loaded. */
@Composable
fun Today(w: Weather, live: Live?, mode: Int, onMode: (Int) -> Unit, scroll: ScrollState?, retry: () -> Unit, onCity: (Place) -> Unit, onFourteen: () -> Unit, onWords: (Rect) -> Unit, open: (Detail) -> Unit) {
    val body = if (scroll != null) Modifier.verticalScroll(scroll) else Modifier.clipToBounds().wrapContentHeight(Alignment.Top, unbounded = true)
    CompositionLocalProvider(LocalGlass provides glassFor(Data.theme)) {
        Column(Modifier.fillMaxSize().then(body).padding(horizontal = 16.dp)) {
            val hero: @Composable () -> Unit = { Hero(w, live?.source, live?.problem.isNullOrEmpty(), onWords, Modifier.graphicsLayer { val y = scroll?.value ?: 0; alpha = (1f - y / (190.dp.toPx())).coerceIn(0f, 1f); translationY = y * .28f }) }
            // On a wide screen the warnings stand next to the temperature, so the first cards stay in view.
            if (isWide()) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Box(Modifier.weight(1f)) { hero() }; Column(Modifier.weight(1f)) { if (live != null) Notices(w, live, retry, open) } }
            else { hero(); if (live != null) Notices(w, live, retry, open) }
            val road = remember(w) { Road(w) }; val cards = live?.cards ?: emptySet()
            // The cards below the first screen wait until a swipe has settled.
            var rest by remember(w.place) { mutableStateOf((scroll?.value ?: 0) > 0) }
            if (live != null) LaunchedEffect(w.place) { kotlinx.coroutines.delay(350); rest = true }
            val more = live?.takeIf { rest && w.hour >= 0 }
            val roads: @Composable () -> Unit = { if (road.word.isNotEmpty() && (live == null || "winter" in cards)) Roads(w, road); if (live != null && Bridge.near(w.place)) BridgeCard(w) }
            val week: @Composable () -> Unit = { if (w.daysLeft > 1) Panel("This week", action = "${min(14, w.daysLeft)} days", onAction = onFourteen) { val n = min(7, w.daysLeft); for (i in 0 until n) DayRow(w, i, n, 0, false) { open(Detail.Day(i)) } } }
            val others: @Composable () -> Unit = {
                if (more != null && "history" in cards && w.hi != null) HistoryCard(w) { open(Detail.Past) }
                if (more != null && "extras" in cards) { LightningCard(w); OtherCities(w, more.cities, onCity); if (abs(w.place.lat) >= 35) AuroraCard(w) }
            }
            val wide = isWide()
            Columns({
                live?.nextHour?.let { NextHourCard(it) }
                if (w.hoursLeft > 1) Hours(w, mode, onMode) { open(if (mode == 1) Detail.Of(Metric.Rain) else if (mode == 2) Detail.Of(Metric.Wind) else Detail.Day(0)) }
                if (!wide) roads()
                week()
                if (wide) others()
            }) {
                if (wide) roads()
                if (more != null) { Tiles(w, more, cards, open); if ("moon" in cards) SunMoon(w) }
                if (!wide) others()
            }
            if (more != null) Text("Updated ${android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date(w.updated))} · pull down to refresh", Modifier.fillMaxWidth().padding(vertical = 10.dp), fontSize = 14.sp, color = Ink.soft, textAlign = TextAlign.Center)
            if (isSideways()) Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing))
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** The big temperature over the scenery. */
@Composable
private fun Hero(w: Weather, source: String?, loading: Boolean, onWords: (Rect) -> Unit, modifier: Modifier) = Column(modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp, bottom = 18.dp)) {
    Row(Modifier.onGloballyPositioned { onWords(it.boundsInRoot()) }.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
        if (w.ready) Text(deg(w.temp), fontSize = 92.sp, lineHeight = 96.sp, letterSpacing = (-3).sp, fontWeight = FontWeight.Bold, style = shadow, maxLines = 1, softWrap = false)
        Column(Modifier.padding(start = if (w.ready) 14.dp else 0.dp, bottom = 14.dp)) {
            Text(if (w.ready) w.cond else if (loading) "Loading the weather…" else "No weather yet", fontSize = 25.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, style = shadow)
            if (w.ready) Text("Feels ${deg(w.feels)} · H ${deg(w.hi)} L ${deg(w.lo)}", style = shadow)
        }
    }
    val yesterday = w.h("temperature_2m", -24); val now = w.temp
    if (yesterday != null && now != null) (now - yesterday).roundToInt().let { if (it != 0) Text("${abs(it)}° ${if (it > 0) "warmer" else "colder"} than yesterday at this time", fontWeight = FontWeight.SemiBold, style = shadow) }
    if (source != null) Text(source, fontSize = 14.sp, lineHeight = 18.sp, color = Ink.soft, style = shadow, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

fun alertColor(a: WxAlert) = when (a.rank) { 0 -> Color(0xFF8C2335); 1 -> Ink.amber; 2 -> Color(0xFF6F560F); else -> Color(0xFF2F4A6B) }

/** A warning or message across the page. */
@Composable
fun Notice(title: String, text: String, color: Color, onClick: (() -> Unit)? = null) =
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(20.dp)).background(color).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier.semantics(mergeDescendants = true) {}).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Sign.warning, null, Modifier.size(25.dp))
        Column(Modifier.weight(1f).padding(start = 13.dp)) { Text(title, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold); if (text.isNotEmpty()) Text(text, fontSize = 15.sp, lineHeight = 19.sp) }
        if (onClick != null) Icon(Sign.next, null, Modifier.padding(start = 8.dp).size(20.dp))
    }

/** The second line of a warning: who says so, and until when. */
fun alertLine(w: Weather, a: WxAlert) = (if (a.nearby) a.area + " · " else "") + a.source + if (a.until > w.ms) " · until\u00A0" + w.clock(a.until).replace(' ', '\u00A0') else ""

@Composable
private fun Notices(w: Weather, live: Live, retry: () -> Unit, open: (Detail) -> Unit) {
    if (live.problem.isNotEmpty()) Notice(live.problem, "Tap to try again", Color(0xFF2F4A6B), retry)
    else if (w.ready && w.updated > 0 && w.ms - w.updated > 5400000L) Notice("Saved forecast", "From ${android.text.format.DateUtils.getRelativeTimeSpanString(w.updated)}. Tap to refresh.", Color(0xFF2F4A6B), retry)
    val c = LocalContext.current; if (live.blocked) Notice("Notifications are blocked", "Tap to allow them in Android", Color(0xFF2F4A6B)) { Alerts.openSettings(c) }
    if (live.alertState == AlertState.FAILED) Text("Weather warnings could not be checked. The app will try again.", Modifier.padding(start = 6.dp, bottom = 8.dp), color = Ink.warn, style = shadow)
    // One bar for everything. It names the first warning and opens them all.
    val all = warnings(w, live.alerts); val first = all.firstOrNull() ?: return
    val others = all.drop(1).map { it.title }.distinct().joinToString(" · ")
    Notice(first.title, if (others.isEmpty()) first.line else "Also: $others", first.color) { open(Detail.Warnings) }
}

private class Warning(val title: String, val line: String, val color: Color, val area: String = "", val detail: String = "")

/** Official warnings for this place with the worst first, then the app's own estimate, then what is nearby. */
private fun warnings(w: Weather, official: List<WxAlert>): List<Warning> {
    val (near, here) = official.partition { it.nearby }; val own = ownWarning(w, official)?.let { (title, text) -> Warning(title, "$text · estimate from the forecast", Ink.amber) }
    fun full(a: WxAlert) = Warning(a.title, alertLine(w, a), alertColor(a), a.area, a.detail.trim())
    return here.map(::full) + listOfNotNull(own) + near.map(::full)
}

/** The app's own warning for the road, unless the official service already warns about the same thing. */
fun ownWarning(w: Weather, official: List<WxAlert>): Pair<String, String>? = Road(w).caution()?.takeIf { (title, _) ->
    val word = mapOf("Freezing" to "freez", "Heavy" to "snow", "Dense" to "fog", "Strong" to "wind").getValue(title.substringBefore(" "))
    official.none { !it.nearby && it.name.contains(word, true) }
}

/** Every warning in full, one below the other. */
@Composable
fun WarningsPage(w: Weather, official: List<WxAlert>, onClose: () -> Unit) = Page("Weather warnings", onClose) {
    val all = warnings(w, official)
    if (all.isEmpty()) Text("There are no warnings now.", color = Ink.soft)
    for (a in all) { Notice(a.title, a.line, a.color); if (a.detail.isNotEmpty()) Panel(a.area) { Text(a.detail) } }
}

/** Rain or snow in the coming hour, minute by minute. */
@Composable
private fun NextHourCard(o: NextHour) {
    // Minutes already gone are dropped, so the card stays true while the page is open.
    val gone = ((System.currentTimeMillis() - o.at) / 60000).coerceIn(0, 60).toInt(); val left = o.amounts.drop(gone); val total = left.sum()
    if (total <= .02) return
    val first = o.first?.minus(gone)?.takeIf { it > 0 }; val end = o.end?.minus(gone)?.takeIf { it > 0 }; val snow = o.kind == "Snow"
    Panel(o.kind + if (first != null) " starting in $first min" else if (end != null) " ending in $end min" else " for the next hour", action = if (snow) Units.snow(total) else Units.rain(total)) {
        Canvas(Modifier.fillMaxWidth().height(54.dp).semantics { contentDescription = "Amount for each of the next ${left.size} minutes" }) {
            val slot = size.width / left.size; val top = left.max().coerceAtLeast(.02)
            left.forEachIndexed { i, v -> if (v > 0) { val high = 3.dp.toPx() + (size.height - 3.dp.toPx()) * (v / top).toFloat(); drawRoundRect(if (snow) Color.White else RainBlue, Offset(i * slot + slot * .2f, size.height - high), Size(slot * .6f, high), CornerRadius(slot * .3f)) } }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) { for (m in 0..3) Text(if (m == 0) "Now" else "${left.size * m / 3} min", fontSize = 14.sp, color = Ink.soft) }
    }
}

/** The next 24 hours as weather, rain or wind. */
@Composable
private fun Hours(w: Weather, mode: Int, onMode: (Int) -> Unit, onOpen: () -> Unit) = Panel(pad = 12) {
    Row(Modifier.fillMaxWidth().offset(y = (-4).dp), verticalAlignment = Alignment.CenterVertically) {
        Text(listOf("Next hours", "Rain and snow", "Wind and gusts")[mode], Modifier.weight(1f).padding(start = 4.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = .22f)).selectableGroup()) {
            listOf(Sign.cloud to "Weather", Sign.rain to "Rain and snow", Sign.wind to "Wind").forEachIndexed { i, (icon, label) ->
                Box(Modifier.size(width = 48.dp, height = 40.dp).clip(RoundedCornerShape(24.dp)).background(if (i == mode) Ink.accent else Color.Transparent).selectable(i == mode, role = Role.RadioButton) { onMode(i) }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(20.dp), tint = if (i == mode) Ink.onAccent else Ink.soft)
                }
            }
        }
    }
    val n = min(24, w.hoursLeft); val amounts = (0 until n).map { (w.h("rain", it) ?: 0.0) + (w.h("snowfall", it) ?: 0.0) }; val top = amounts.max().coerceAtLeast(.5)
    Row(Modifier.horizontalScroll(rememberScrollState()).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Open the day", onClick = onOpen)) {
        for (i in 0 until n) Column(Modifier.width(if (mode == 2) 66.dp else 58.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(w.hourName(i), fontSize = 15.sp, color = Ink.soft, maxLines = 1)
            val code = if (i == 0) w.code else w.h("weather_code", i)?.toInt() ?: 3; val chance = w.h("precipitation_probability", i)
            when (mode) {
                1 -> {
                    val snow = (w.h("snowfall", i) ?: 0.0) > (w.h("rain", i) ?: 0.0)
                    Box(Modifier.padding(vertical = 5.dp).height(40.dp), contentAlignment = Alignment.BottomCenter) { Box(Modifier.width(22.dp).height((3 + 37 * amounts[i] / top).dp).background(if (amounts[i] <= .05) Color.White.copy(alpha = .18f) else if (snow) Color.White else RainBlue, RoundedCornerShape(5.dp))) }
                    Text(if (amounts[i] <= .05) "0" else if (snow) Units.snow(w.h("snowfall", i)!!) else Units.rain(w.h("rain", i)!!), fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                    Text(chance.shown("%"), fontSize = 15.sp, color = Ink.accent)
                }
                2 -> {
                    val from = w.h("wind_gusts_10m", i) ?: 0.0
                    Icon(Sign.wind, null, Modifier.padding(vertical = 9.dp).size(32.dp), tint = if (from >= if (w.imperial) 37 else 60) Ink.warn else Ink.good)
                    Text(w.h("wind_speed_10m", i).shown(), fontWeight = FontWeight.Bold, fontSize = 18.sp); Text("gusts ${from.roundToInt()}", fontSize = 14.sp, color = Ink.soft, maxLines = 1)
                }
                else -> {
                    WxIcon(code, w.dayAt(i), 38, Modifier.padding(vertical = 4.dp))
                    Text(deg(if (i == 0) w.temp else w.h("temperature_2m", i)?.roundToInt()), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(if (chance != null && chance >= 5) chance.shown("%") else " ", fontSize = 15.sp, color = Ink.accent)
                }
            }
        }
    }
}

@Composable
private fun Roads(w: Weather, road: Road) = OpenPanel("Roads now", road.word, "roads", road.color, summary = {
    Cells { Cell("Ice", road.iceWord, color = road.iceColor); Cell("Visibility", w.visibility?.let { Units.sight(it / 1000, w.imperial) } ?: "—"); Cell("Gusts", w.gust?.let { "$it ${w.speed}" } ?: "—") }
}) {
    Text(when (road.ice) { 2 -> "Near freezing, moist air and recent rain or snow. Bridges and shaded spots freeze first."; 1 -> "Near freezing with moist air. Black ice or frost can form."; else -> "Black ice is unlikely right now." })
    if (road.freezing.isNotEmpty()) Text("Freezing rain expected from ${w.hourName(road.freezing.first()).replace("Now", "now")}, for ${road.freezing.size} h.", Modifier.padding(top = 6.dp), color = Ink.warn, fontWeight = FontWeight.SemiBold)
    if (road.snow24 > .05) {
        Text("Snow", Modifier.padding(top = 12.dp, bottom = 4.dp), fontWeight = FontWeight.Bold)
        Cells { for (n in listOf(3, 6, 12, 24)) Cell("Next $n h", w.sum("snowfall", n)?.let { Units.snow(it) } ?: "—") }
    }
    if (road.scores.size > 1) {
        val (best, high) = road.scores.maxBy { it.second }; val (worst, low) = road.scores.minBy { it.second }
        Text("Driving by hour, 100 is best", Modifier.padding(top = 12.dp), fontWeight = FontWeight.Bold)
        Text(if (high == low) "About the same all the time" else "Best ${w.hourName(best).replace("Now", "now")}, worst ${w.hourName(worst).replace("Now", "now")}", color = Ink.soft)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for ((i, s) in road.scores.filterIndexed { k, _ -> k % 2 == 0 }) Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(w.hourName(i), fontSize = 14.sp, color = Ink.soft, maxLines = 1); Text("$s", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (s >= 80) Ink.good else if (s >= 55) Ink.warn else Ink.bad) }
        }
    }
    Text("Estimated from the forecast. Always judge the road yourself.", Modifier.padding(top = 10.dp), fontSize = 14.sp, color = Ink.soft)
}

private class Tile(val icon: ImageVector, val label: String, val value: String, val about: String, val open: Detail)

@Composable
private fun Tiles(w: Weather, live: Live, cards: Set<String>, open: (Detail) -> Unit) {
    val uv = w.h("uv_index"); val uvMax = w.d("uv_index_max"); val snow = w.d("snowfall_sum") ?: 0.0; val aqi = live.air?.optJSONObject("current")?.optDouble("us_aqi", Double.NaN)?.takeIf { it.isFinite() }
    val change = (w.h("surface_pressure", 3) ?: 0.0) - (w.h("surface_pressure") ?: 0.0)
    val grid = "grid" in cards
    val tiles = listOfNotNull(
        if (grid) Tile(Sign.wind, "Wind", "${w.wind ?: "—"} ${w.speed}", "Gusts ${w.gust ?: "—"}" + (w.windFrom?.let { ", from the ${windName(it)}" } ?: ""), Detail.Of(Metric.Wind)) else null,
        if (grid) Tile(Sign.rain, "Rain today", w.d("rain_sum")?.let { Units.rain(it) } ?: "—", if (snow > .05) "Snow ${Units.snow(snow)}" else "Chance ${w.chance ?: "—"}%", Detail.Of(Metric.Rain)) else null,
        if (grid) Tile(Sign.sun, "UV", uv?.let { "${it.roundToInt()} · ${uvName(it)}" } ?: "—", if (uvMax == null) "No value from this model" else if (uvMax < 3) "No protection needed" else "Up to ${uvMax.roundToInt()} today", Detail.Of(Metric.Uv)) else null,
        if ("air" in cards) Tile(Sign.leaf, "Air quality", aqi?.let { "${it.roundToInt()}" } ?: "—", aqi?.let { Data.airName(it) } ?: "Tap to load", Detail.Air) else null,
        if (grid) Tile(Sign.drop, "Humidity", w.humidity?.let { "$it%" } ?: "—", "Dew point ${deg(w.h("dew_point_2m")?.roundToInt())}", Detail.Of(Metric.Humidity)) else null,
        if (grid) Tile(Sign.gauge, "Pressure", w.pressure?.let { Units.pressure(it, w.imperial) } ?: "—", if (change > .8) "Rising" else if (change < -.8) "Falling" else "Steady", Detail.Of(Metric.Pressure)) else null,
        if (grid) Tile(Sign.eye, "Visibility", w.visibility?.let { Units.sight(it / 1000, w.imperial) } ?: "—", w.visibility?.let { if (it < 1000) "Very poor" else if (it < 5000) "Poor" else if (it < 10000) "Fair" else "Clear" } ?: "", Detail.Of(Metric.Visibility)) else null,
        if (grid) Tile(Sign.cloud, "Cloud cover", "${w.cloud}%", if (w.cloud < 20) "Clear sky" else if (w.cloud < 70) "Some clouds" else "Mostly cloudy", Detail.Of(Metric.Cloud)) else null)
    for (pair in tiles.chunked(2)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (t in pair) Panel(modifier = Modifier.weight(1f).fillMaxHeight(), onClick = { open(t.open) }, label = "Open", pad = 14) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(t.icon, null, Modifier.size(19.dp), tint = Ink.accent); Text(t.label, Modifier.padding(start = 7.dp), color = Ink.soft, fontSize = 15.sp, maxLines = 1) }
            Text(t.value, Modifier.padding(top = 5.dp), fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold); Text(t.about, fontSize = 15.sp, lineHeight = 19.sp, color = Ink.soft)
        }
    }
}

/** "today", "tomorrow" or "in 5 days". */
fun inDays(n: Int) = if (n <= 0) "today" else if (n == 1) "tomorrow" else "in $n days"

/** Where the sun and the moon are now, with their times today. */
@Composable
private fun SunMoon(w: Weather) {
    val sky = remember(w) { w.heaven() }; val midnight = w.ms - (w.minute * 60L + w.now.second) * 1000
    val moon = remember(w) { Astro.riseSet(midnight, w.place.lat, w.place.lon, true) }; val full = remember(w) { Astro.nextPhase(w.ms, .5) }
    Panel("Sun and moon") {
        val picture = remember(sky) { WidgetArt.moon(sky.phase).asImageBitmap() }
        Canvas(Modifier.fillMaxWidth().height(126.dp).semantics { contentDescription = "The sun is ${if (sky.sunAlt > 0) "up" else "down"}, the moon is ${if (sky.moonAlt > 0) "up" else "down"}" }) {
            val ground = size.height - 14.dp.toPx(); val mid = size.width / 2
            fun arc(rx: Float, ry: Float, color: Color) = drawArc(color, 180f, 180f, false, Offset(mid - rx, ground - ry), Size(rx * 2, ry * 2), style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 9f))))
            fun spot(at: Float, rx: Float, ry: Float): Offset { val a = PI * (1 - if (sky.south) 1 - at else at); return Offset(mid + rx * cos(a).toFloat(), ground - ry * sin(a).toFloat()) }
            val sx = size.width * .43f; val sy = ground - 16.dp.toPx(); val mx = size.width * .29f; val my = sy * .58f
            arc(sx, sy, Color(0xFFFFC64D).copy(alpha = .6f)); arc(mx, my, Color(0xFFCFE0FF).copy(alpha = .5f))
            drawLine(Color.White.copy(alpha = .4f), Offset(0f, ground), Offset(size.width, ground), 1.5.dp.toPx(), StrokeCap.Round)
            if (sky.sunAlt > 0) spot(sky.sunAt, sx, sy).let { drawCircle(Color(0x55FFC64D), 19.dp.toPx(), it); drawCircle(Color(0xFFFFD75E), 11.dp.toPx(), it) }
            if (sky.moonAlt > 0) spot(sky.moonAt, mx, my).let { val r = 12.dp.toPx(); drawImage(picture, dstOffset = IntOffset((it.x - r).toInt(), (it.y - r).toInt()), dstSize = IntSize((2 * r).toInt(), (2 * r).toInt())) }
        }
        if (w.sunNote.isNotEmpty()) Fact("Sun", w.sunNote) else {
            val rise = w.sunrise; val set = w.sunset
            Fact("Sunrise", rise?.let { clockLabel(it, w.h24) } ?: "—"); Fact("Sunset", set?.let { clockLabel(it, w.h24) } ?: "—")
            if (rise != null && set != null) { Fact("Daylight", "${(set - rise) / 60} h ${(set - rise) % 60} min"); Fact("Golden hour", "${clockLabel(set - 60, w.h24)} to ${clockLabel(set, w.h24)}") }
        }
        Fact("Moonrise", moon.first?.let { w.clock(it) } ?: "Not today"); Fact("Moonset", moon.second?.let { w.clock(it) } ?: "Not today")
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(picture, null, Modifier.size(40.dp).graphicsLayer { rotationZ = if (sky.south) 180f else 0f })
            Column(Modifier.padding(start = 12.dp)) { Text(Astro.phaseName(sky.phase), fontWeight = FontWeight.Bold); Text("${Astro.lit(sky.phase)}% lit · full moon ${inDays((java.time.Duration.ofMillis(full - midnight).toDays()).toInt())}", color = Ink.soft) }
        }
    }
}
