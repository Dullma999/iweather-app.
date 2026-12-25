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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
