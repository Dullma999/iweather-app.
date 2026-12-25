package com.skyglass.weather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

val RainBlue = Color(0xFF4AA3FF)

/** Touching or dragging picks one of [n] hours. */
private fun Modifier.pick(n: Int, onPick: (Int) -> Unit) = pointerInput(n) {
    detectTapGestures { onPick((it.x / size.width * n).toInt().coerceIn(0, n - 1)) }
}.pointerInput(n) {
    detectHorizontalDragGestures(onDragStart = { onPick((it.x / size.width * n).toInt().coerceIn(0, n - 1)) }) { change, _ -> onPick((change.position.x / size.width * n).toInt().coerceIn(0, n - 1)) }
}

@Composable
private fun Axis(w: Weather, hours: List<Int>) {
    val marks = listOf(0, 6, 12, 18).filter { it in hours.indices }
    // Each label stands under its own hour.
    Layout({ for (k in marks) Text(hourLabel(w.hourOf(hours[k]), w.h24), fontSize = 14.sp, color = Ink.soft, maxLines = 1) }, Modifier.fillMaxWidth().padding(top = 6.dp)) { list, limits ->
        val labels = list.map { it.measure(limits.copy(minWidth = 0)) }; val wide = limits.maxWidth
        layout(wide, labels.maxOfOrNull { it.height } ?: 0) { labels.forEachIndexed { i, l -> l.place((wide * marks[i] / hours.lastIndex.coerceAtLeast(1) - l.width / 2).coerceIn(0, wide - l.width), 0) } }
    }
}

/** A curve over the hours of one day. [second] is drawn thin behind it, for comparison. */
@Composable
fun Curve(title: String, w: Weather, hours: List<Int>, values: List<Double>, say: (Double) -> String, color: Color = Ink.accent, low: Double? = null, high: Double? = null, second: List<Double>? = null, below: @Composable ColumnScope.() -> Unit = {}) {
    if (values.size < 2) return
    var at by remember(hours) { mutableIntStateOf(hours.indexOf(0).takeIf { it >= 0 } ?: (hours.size / 2)) }
    val k = at.coerceIn(values.indices); val all = values + second.orEmpty(); val span = (all.max() - all.min()).coerceAtLeast(1e-6)
    val from = low ?: (all.min() - span * .18); val to = (high ?: (all.max() + span * .18)).coerceAtLeast(from + 1e-6)
    Panel(title, action = hourLabel(w.hourOf(hours[k]), w.h24) + " · " + say(values[k])) {
        Canvas(Modifier.fillMaxWidth().height(118.dp).pick(values.size) { at = it }.semantics { contentDescription = "$title from ${say(values.min())} to ${say(values.max())}" }) {
            fun x(i: Int) = size.width * i / (values.size - 1)
            fun y(v: Double) = (size.height * (1 - (v - from) / (to - from))).toFloat()
            fun path(v: List<Double>) = Path().apply { moveTo(0f, y(v[0])); for (i in 1 until v.size) { val m = (x(i - 1) + x(i)) / 2; cubicTo(m, y(v[i - 1]), m, y(v[i]), x(i), y(v[i])) } }
            for (g in 0..2) drawLine(Ink.line, Offset(0f, size.height * g / 2), Offset(size.width, size.height * g / 2), 1.dp.toPx())
            val line = path(values)
            drawPath(Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, Brush.verticalGradient(listOf(color.copy(alpha = .42f), color.copy(alpha = .06f))))
            if (second != null) drawPath(path(second), Color.White.copy(alpha = .45f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
            drawPath(line, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            drawLine(Color.White.copy(alpha = .5f), Offset(x(k), 0f), Offset(x(k), size.height), 1.dp.toPx())
            drawCircle(Color.White, 6.5.dp.toPx(), Offset(x(k), y(values[k])))
        }
        Axis(w, hours); below()
    }
}

/** The highest and lowest temperature of each day as two curves. */
@Composable
fun DaysCurve(w: Weather, days: IntRange) {
    val known = days.mapNotNull { i -> val hi = w.d("temperature_2m_max", i); val lo = w.d("temperature_2m_min", i); if (hi != null && lo != null) Triple(i, hi, lo) else null }
    if (known.size < 2) return
    val warm = Color(0xFFFFC46B); val top = known.maxOf { it.second }; val bottom = known.minOf { it.third }; val average = known.map { (it.second + it.third) / 2 }.average().roundToInt()
    Panel("Temperature", action = "Avg ${deg(average)}") {
        Canvas(Modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = "Temperature by day, from ${deg(bottom.roundToInt())} to ${deg(top.roundToInt())}" }) {
            val slot = size.width / known.size; val edge = 6.dp.toPx(); val span = (top - bottom).coerceAtLeast(1.0)
            fun at(i: Int, v: Double) = Offset(slot * (i + .5f), (edge + (size.height - 2 * edge) * (top - v) / span).toFloat())
            fun Path.along(p: List<Offset>) { for (i in 1 until p.size) { val m = (p[i - 1].x + p[i].x) / 2; cubicTo(m, p[i - 1].y, m, p[i].y, p[i].x, p[i].y) } }
            for (k in 0..3) (edge + (size.height - 2 * edge) * k / 3).let { drawLine(Ink.line, Offset(0f, it), Offset(size.width, it), 1.dp.toPx()) }
            val highs = known.mapIndexed { i, d -> at(i, d.second) }; val lows = known.mapIndexed { i, d -> at(i, d.third) }
            val between = Path().apply { moveTo(highs[0].x, highs[0].y); along(highs); lineTo(lows.last().x, lows.last().y); along(lows.reversed()); close() }
            drawPath(between, Brush.verticalGradient(listOf(warm.copy(alpha = .35f), RainBlue.copy(alpha = .25f))))
            for ((points, color) in listOf(highs to warm, lows to RainBlue)) {
                drawPath(Path().apply { moveTo(points[0].x, points[0].y); along(points) }, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                for (p in points) { drawCircle(Color.White, 4.dp.toPx(), p); drawCircle(color, 2.5.dp.toPx(), p) }
            }
        }
        // With large text there is only room for every second day.
        val step = if (LocalDensity.current.fontScale > 1.2f) 2 else 1
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) { known.forEachIndexed { i, (day) ->
            Text(if (i % step == 0) w.date(day).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH) + "\n" + w.date(day).dayOfMonth else "", Modifier.weight(1f).wrapContentWidth(unbounded = true), fontSize = 14.sp, lineHeight = 17.sp, color = Ink.soft, textAlign = TextAlign.Center)
        } }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { Text("● High", fontSize = 14.sp, color = warm); Text("● Low", fontSize = 14.sp, color = RainBlue) }
    }
}

/** Rain in blue with snow in white on top, one bar for each hour. */
@Composable
fun RainBars(w: Weather, hours: List<Int>) {
    if (hours.size < 2) return
    val rain = hours.map { w.h("rain", it) ?: 0.0 }; val snow = hours.map { w.h("snowfall", it) ?: 0.0 }
    var at by remember(hours) { mutableIntStateOf(-1) }
    fun say(r: Double, s: Double) = listOfNotNull(Units.rain(r).takeIf { r > .05 || s <= .05 }, Units.snow(s).takeIf { s > .05 }).joinToString(" · ")
    val top = hours.indices.maxOf { rain[it] + snow[it] }
    Panel("Rain and snow", action = if (at < 0) (if (top <= .05) "None" else say(rain.sum(), snow.sum())) else hourLabel(w.hourOf(hours[at]), w.h24) + " · " + say(rain[at], snow[at])) {
        Canvas(Modifier.fillMaxWidth().height(84.dp).pick(hours.size) { at = it }.semantics { contentDescription = "Rain and snow by hour, " + say(rain.sum(), snow.sum()) }) {
            val slot = size.width / hours.size; val wide = slot * .68f; val scale = (size.height - 4.dp.toPx()) / top.coerceAtLeast(1.0).toFloat(); val round = CornerRadius(3.dp.toPx())
            for (i in hours.indices) {
                val x = slot * i + (slot - wide) / 2; val r = rain[i].toFloat() * scale; val s = snow[i].toFloat() * scale
                if (i == at) drawRoundRect(Color.White.copy(alpha = .12f), Offset(slot * i, 0f), Size(slot, size.height), round)
                if (r + s < 1f) drawRoundRect(Color.White.copy(alpha = .16f), Offset(x, size.height - 2.dp.toPx()), Size(wide, 2.dp.toPx()), round)
                if (r > 0) drawRoundRect(RainBlue, Offset(x, size.height - r), Size(wide, r), round)
                if (s > 0) drawRoundRect(Color.White, Offset(x, size.height - r - s), Size(wide, s), round)
            }
        }
        Axis(w, hours)
        if (snow.any { it > .05 }) Text("Blue is rain in mm, white is snow in cm.", Modifier.padding(top = 6.dp), fontSize = 14.sp, color = Ink.soft)
    }
}
