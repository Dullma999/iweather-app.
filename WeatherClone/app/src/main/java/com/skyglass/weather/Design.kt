package com.skyglass.weather

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.abs

// One look for every page: the colours, icons and building blocks.

object Ink {
    val page = Color(0xFF0B2433)
    val panel = Color(0xFF123E4D)
    val bar = Color(0xFF0B2A3A)
    val accent = Color(0xFF8FD0FF)
    val onAccent = Color(0xFF06263B)
    val soft = Color(0xFFCFE3EC)
    val warn = Color(0xFFFFC46B)
    val good = Color(0xFF8FE3A8)
    val bad = Color(0xFFFFA8A8)
    val amber = Color(0xFF8A4A12)
    val line = Color.White.copy(alpha = .12f)
}

/** How solid the cards are. Only the Today page, which lies over the scenery, lets it show through. */
val LocalGlass = compositionLocalOf { 1f }
fun glassFor(theme: String) = when (theme) { "liquid" -> .62f; "frosted" -> .95f; else -> .80f }

@Composable
fun GlassTheme(content: @Composable () -> Unit) {
    val base = TextStyle(fontSize = 16.sp, lineHeight = 1.32.em, letterSpacing = 0.sp)
    MaterialTheme(
        colorScheme = darkColorScheme(primary = Ink.accent, onPrimary = Ink.onAccent, background = Ink.page, surface = Ink.panel, onSurface = Color.White, onSurfaceVariant = Ink.soft,
            surfaceVariant = Color(0xFF1D5264), surfaceContainerHigh = Color(0xFF14394A), surfaceContainerHighest = Color(0xFF1B4759), surfaceContainer = Color(0xFF14394A), primaryContainer = Color(0xFF235C78),
            onPrimaryContainer = Color.White, secondaryContainer = Color(0xFF2A6072), onSecondaryContainer = Color.White, tertiaryContainer = Color(0xFF235C78), onTertiaryContainer = Color.White, outline = Color(0xFF7FA3B3)),
        typography = Typography(bodyLarge = base, bodyMedium = base, labelLarge = base.copy(fontWeight = FontWeight.SemiBold), headlineSmall = base.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold))
    ) { CompositionLocalProvider(LocalContentColor provides Color.White, LocalTextStyle provides base, content = content) }
}

/** "−3°", with a real minus sign. */
fun deg(t: Int?) = if (t == null) "—" else (if (t < 0) "−" else "") + "${abs(t)}°"

// ---------- Icons ----------
private fun ring(x: Float, y: Float, r: Float) = "M${x - r},${y}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"
private fun lines(vararg paths: String, filled: Boolean = false) = ImageVector.Builder("icon", 24.dp, 24.dp, 24f, 24f).apply {
    for (p in paths) addPath(addPathNodes(p), fill = if (filled) SolidColor(Color.White) else null, stroke = SolidColor(Color.White),
        strokeLineWidth = if (filled) 1f else 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
}.build()

object Sign {
    val search = lines(ring(11f, 11f, 6f), "M15.6,15.6L20.5,20.5")
    val plus = lines("M12,5v14M5,12h14")
    val close = lines("M6,6l12,12M18,6L6,18")
    val back = lines("M14.5,5l-7,7l7,7")
    val next = lines("M9.500,5l7,7l-7,7")
    val down = lines("M5,9.500l7,7l7,-7")
    val home = lines("M4,11l8,-7l8,7v9h-5v-6H9v6H4z")
    val radar = lines(ring(12f, 12f, 8.5f), ring(12f, 12f, 4f), "M12,12L18,6")
    val calendar = lines("M4,6h16v14H4zM4,10.500h16M8.500,3.500v4M15.500,3.500v4")
    val truck = lines("M2.500,6h11v11h-11zM13.500,10h4l3.500,3.500V17h-7.500", ring(7f, 18f, 1.8f), ring(17f, 18f, 1.8f))
    val pin = lines("M12,21s-6.500,-6 -6.500,-11a6.500,6.500 0 0 1 13,0c0,5 -6.500,11 -6.500,11z", ring(12f, 10f, 2.3f))
    val gear = lines(ring(12f, 12f, 3.2f), "M12,3v3M12,18v3M3,12h3M18,12h3M5.600,5.600l2.100,2.100M16.300,16.300l2.100,2.100M18.400,5.600l-2.100,2.100M7.700,16.300l-2.100,2.100")
    val bell = lines("M6,16v-5a6,6 0 0 1 12,0v5l1.500,2h-15zM10,20.500a2,2 0 0 0 4,0")
    val warning = lines("M12,4l9,16H3zM12,10v4M12,17v0.200")
    val wind = lines("M3,9h11a2.500,2.500 0 1 0 -2.500,-2.500M3,13h15a2.500,2.500 0 1 1 -2.500,2.500M3,17h7")
    val drop = lines("M12,3s6.500,7 6.500,11.500a6.500,6.500 0 0 1 -13,0C5.500,10 12,3 12,3z")
    val rain = lines("M7,14.500a3.700,3.700 0 0 1 -0.300,-7.400A5.300,5.300 0 0 1 17,6.300a4.200,4.200 0 0 1 0,8.200zM8.500,18l-0.800,2.500M12.500,18l-0.800,2.500M16.500,18l-0.800,2.500")
    val cloud = lines("M7,18a4,4 0 0 1 -0.300,-8A5.500,5.500 0 0 1 17.300,9A4.500,4.500 0 0 1 17,18z")
    val sun = lines(ring(12f, 12f, 4f), "M12,2.500v2.500M12,19v2.500M2.500,12h2.500M19,12h2.500M5.300,5.300l1.800,1.800M16.900,16.900l1.800,1.800M18.700,5.300l-1.800,1.800M7.100,16.900l-1.800,1.800")
    val gauge = lines("M4,17a8.500,8.500 0 1 1 16,0M12,14l4,-5")
    val eye = lines("M2.500,12s3.500,-6 9.500,-6s9.500,6 9.500,6s-3.500,6 -9.500,6s-9.500,-6 -9.500,-6z", ring(12f, 12f, 2.6f))
    val leaf = lines("M5,19c0,-9 5,-14 15,-14c0,10 -5,15 -13,13M5,21c1,-5 4,-8 8,-10")
    val star = lines("M12,4l2.500,5.200l5.700,0.800l-4.100,4l1,5.700L12,17l-5.100,2.700l1,-5.700l-4.100,-4l5.700,-0.800z")
    val starred = lines("M12,4l2.500,5.200l5.700,0.800l-4.100,4l1,5.700L12,17l-5.100,2.700l1,-5.700l-4.100,-4l5.700,-0.800z", filled = true)
    val play = lines("M8.500,5.500l10,6.500l-10,6.500z", filled = true)
    val pause = lines("M8,6h2.500v12H8zM13.500,6H16v12h-2.500z", filled = true)
    val camera = lines("M4,8h3l1.500,-2.500h7L17,8h3v11H4z", ring(12f, 13f, 3.4f))
    val route = lines(ring(6f, 18f, 2f), ring(18f, 6f, 2f), "M8,18h8a3,3 0 0 0 0,-6H8a3,3 0 0 1 0,-6h8")
    val target = lines(ring(12f, 12f, 6f), "M12,2v4M12,18v4M2,12h4M18,12h4")
    val share = lines("M12,15V4M8,7.500L12,4l4,3.500M6,12v8h12v-8")
}

/** The same drawn weather icon as on the widgets. */
@Composable
fun WxIcon(code: Int, day: Boolean, size: Int, modifier: Modifier = Modifier) {
    val picture = remember(code, day) { WidgetArt.icon(code, day, 216).asImageBitmap() }
    Image(picture, null, modifier.size(size.dp))
}

// ---------- Building blocks ----------
/** A card. With [action] the title row is a button; with [onClick] the whole card is one. */
@Composable
fun Panel(title: String = "", modifier: Modifier = Modifier, action: String = "", actionColor: Color = Ink.accent, onAction: (() -> Unit)? = null, onClick: (() -> Unit)? = null,
    label: String? = null, color: Color = Ink.panel, pad: Int = 16, top: Int = if (onAction != null) 3 else pad - 2, bottom: Int = pad - 2, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(22.dp)).background(color.copy(alpha = color.alpha * LocalGlass.current))
        .then(if (onClick != null) Modifier.clickable(onClickLabel = label, role = Role.Button, onClick = onClick) else Modifier)
        .padding(start = pad.dp, end = pad.dp, top = top.dp, bottom = bottom.dp)) {
        if (title.isNotEmpty() || action.isNotEmpty()) Row(Modifier.fillMaxWidth().then(if (onAction != null) Modifier.clickable(onClickLabel = label ?: action, role = Role.Button, onClick = onAction).heightIn(min = 48.dp) else Modifier.padding(bottom = 10.dp)),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (action.isNotEmpty()) Text(action, Modifier.padding(start = 10.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = actionColor)
            if (onAction != null) Icon(Sign.next, null, Modifier.padding(start = 2.dp).size(17.dp), tint = actionColor)
        }
        content()
    }
}

/** A card that opens in place. [key] remembers whether it is open. */
@Composable
fun OpenPanel(title: String, value: String, key: String, valueColor: Color = Ink.accent, summary: (@Composable ColumnScope.() -> Unit)? = null, details: @Composable ColumnScope.() -> Unit) {
    val prefs = Data.prefs(LocalContext.current)
    var open by remember(key) { mutableStateOf(prefs.getBoolean("open_$key", false)) }
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(220), label = "turn")
    Panel(top = 4, bottom = if (open || summary != null) 14 else 4) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close" else "Open", role = Role.Button) { open = !open; prefs.edit().putBoolean("open_$key", open).apply() }
            .semantics { stateDescription = if (open) "Open" else "Closed" }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(value, Modifier.padding(start = 10.dp).widthIn(max = 160.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = valueColor, textAlign = TextAlign.End)
            Icon(Sign.down, null, Modifier.padding(start = 6.dp).size(18.dp).graphicsLayer { rotationZ = turn }, tint = Ink.soft)
        }
        summary?.invoke(this)
        if (open) { if (summary != null) Spacer(Modifier.height(12.dp)); details() }
    }
}

/** A label with its value on the right. */
@Composable
fun Fact(label: String, value: String, last: Boolean = false, color: Color = Color.White) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = 40.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 14.dp), color = Ink.soft)
        Text(value, Modifier.widthIn(max = 230.dp), fontWeight = FontWeight.SemiBold, color = color, textAlign = TextAlign.End)
    }
    if (!last) Divide()
}
/** A row that can be tapped, tall enough for a finger. */
fun Modifier.tapRow(label: String? = null, onClick: () -> Unit) = clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).heightIn(min = 52.dp)

@Composable
fun Divide() = Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.line))

/** A small heading with a value under it. */
@Composable
fun Cell(label: String, value: String, modifier: Modifier = Modifier, color: Color = Color.White, big: Boolean = false) = Column(modifier.semantics(mergeDescendants = true) {}) {
    Text(label, fontSize = 14.sp, color = Ink.soft)
    Text(value, fontSize = if (big) 20.sp else 18.sp, fontWeight = FontWeight.Bold, color = color)
}

/** Cells side by side, on a second line when the text is large. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Cells(content: @Composable () -> Unit) = FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** A round button. [label] is what a screen reader says. */
@Composable
fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Int = 48, filled: Boolean = false, tint: Color = if (filled) Ink.onAccent else Color.White, onClick: () -> Unit) =
    Box(modifier.size(size.dp).clip(RoundedCornerShape(50)).background(if (filled) Ink.accent else Ink.panel.copy(alpha = .92f)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size((size * .46f).dp), tint = tint) }

@Composable
fun WideButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, main: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = if (main) Ink.onAccent else Color.White
    Row(modifier.heightIn(min = 54.dp).clip(RoundedCornerShape(18.dp)).background((if (main) Ink.accent else Ink.panel).copy(alpha = if (enabled) 1f else .45f)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(23.dp), tint = ink); Spacer(Modifier.width(9.dp)) }
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = ink)
    }
}

/** Choices side by side. They share the width when [fill] is set and scroll sideways otherwise. */
@Composable
fun Chips(options: List<String>, selected: Int, modifier: Modifier = Modifier, fill: Boolean = false, scroll: ScrollState = rememberScrollState(), idle: Color = Ink.panel, onPick: (Int) -> Unit) =
    Row(modifier.fillMaxWidth().then(if (fill) Modifier else Modifier.horizontalScroll(scroll)).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            Box(Modifier.then(if (fill) Modifier.weight(1f) else Modifier).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (i == selected) Ink.accent else idle)
                .selectable(i == selected, role = Role.RadioButton) { onPick(i) }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Text(label, fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Medium, color = if (i == selected) Ink.onAccent else Color.White, maxLines = 1)
            }
        }
    }

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, lines: Int = 1) = OutlinedTextField(value, onChange, modifier.fillMaxWidth().padding(bottom = 10.dp), label = { Text(hint) }, singleLine = lines == 1, minLines = lines, maxLines = maxOf(lines, 6), shape = RoundedCornerShape(16.dp))

/** A choice from a longer list, opened by tapping the current one. */
@Composable
fun PickList(options: List<Pair<String, String>>, selected: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.panel).clickable(role = Role.DropdownList) { open = true }.heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(options.firstOrNull { it.first == selected }?.second ?: selected, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Icon(Sign.down, null, Modifier.size(18.dp), tint = Ink.soft)
        }
        DropdownMenu(open, { open = false }, containerColor = Color(0xFF1B4759)) {
            for ((key, label) in options) DropdownMenuItem({ Text(label, fontWeight = if (key == selected) FontWeight.Bold else FontWeight.Normal, color = if (key == selected) Ink.accent else Color.White) }, { open = false; onPick(key) })
        }
    }
}

/** The day's range inside the range of all days. */
@Composable
fun RangeBar(low: Double, high: Double, min: Double, max: Double, modifier: Modifier = Modifier, now: Double? = null) = Box(modifier.height(12.dp).drawBehind {
    val span = (max - min).coerceAtLeast(1.0); val y = size.height / 2; val w = 6.dp.toPx(); val usable = size.width - w
    fun x(v: Double) = w / 2 + usable * ((v - min) / span).toFloat().coerceIn(0f, 1f)
    drawLine(Color.Black.copy(alpha = .28f), Offset(w / 2, y), Offset(size.width - w / 2, y), w, StrokeCap.Round)
    drawLine(Brush.horizontalGradient(listOf(Color(0xFF4AA3FF), Color(0xFF7FE0D0), Color(0xFFFFD76A), Color(0xFFFF9A4D))), Offset(x(low), y), Offset(x(high), y), w, StrokeCap.Round)
    if (now != null) drawCircle(Color.White, 4.5.dp.toPx(), Offset(x(now), y))
})

/** One plain bar, [part] of its full length. */
@Composable
fun LevelBar(part: Double, color: Color, modifier: Modifier = Modifier) = Box(modifier.height(12.dp).drawBehind {
    val y = size.height / 2; val w = 6.dp.toPx()
    drawLine(Color.Black.copy(alpha = .28f), Offset(w / 2, y), Offset(size.width - w / 2, y), w, StrokeCap.Round)
    if (part > .01) drawLine(color, Offset(w / 2, y), Offset(w / 2 + (size.width - w) * part.toFloat().coerceIn(0f, 1f), y), w, StrokeCap.Round)
})

// ---------- Pages ----------
/** How many pages cover the Today page. The sky stands still while there is one. */
var openPages by mutableIntStateOf(0)

/** A page drawn over the Today page. Touches never reach what is below it. */
@Composable
fun FullScreen(onClose: () -> Unit, content: @Composable () -> Unit) {
    BackHandler(onBack = onClose)
    DisposableEffect(Unit) { openPages++; onDispose { openPages-- } }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fade.animateTo(1f, tween(190, easing = FastOutSlowInEasing)) }
    Box(Modifier.fillMaxSize().pointerInput(Unit) {}.background(Ink.page)) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value; translationY = (1f - fade.value) * 14.dp.toPx() }) { content() }
    }
}

/** The title line of a page, with Back when there is somewhere to go back to. */
@Composable
fun PageBar(title: String, onBack: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) { RoundButton(Sign.back, "Back", onClick = onBack); Spacer(Modifier.width(12.dp)) }
        Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        trailing()
    }

/** Room for two columns of cards, as on a tablet. */
@Composable
fun isWide() = LocalConfiguration.current.screenWidthDp >= 840

/** The tabs stand at the side when the screen is wide and low. */
@Composable
fun isSideways() = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp && it.screenWidthDp >= 600 }

/** The main tabs with a page: at the side where the screen is wide and low, else at the bottom. */
@Composable
fun Tabbed(current: Int, go: (Int) -> Unit, content: @Composable () -> Unit) {
    if (isSideways()) Row(Modifier.fillMaxSize()) {
        SideTabs(current, go)
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))) { content() }
    } else Column(Modifier.fillMaxSize()) { Box(Modifier.weight(1f).fillMaxWidth()) { content() }; BottomTabs(current, go) }
}

/** The middle of a wide screen, or the whole of a phone. */
@Composable
fun Middle(modifier: Modifier = Modifier, max: Int = if (isWide()) 1320 else 760, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().wrapContentWidth().widthIn(max = max.dp).fillMaxWidth(), content = content)

/** Two columns on a wide screen, one below the other on a phone. */
@Composable
fun Columns(left: @Composable ColumnScope.() -> Unit, right: @Composable ColumnScope.() -> Unit) =
    if (isWide()) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Column(Modifier.weight(1f), content = left); Column(Modifier.weight(1f), content = right) }
    else Column { left(); right() }

/** A whole page: title line, scrolling content, and the main tabs when [tab] is one of them. [wide] pages use all of a wide screen. */
@Composable
fun Page(title: String, onBack: (() -> Unit)? = null, onClose: () -> Unit = onBack ?: {}, tab: Int = -1, go: (Int) -> Unit = {}, scroll: ScrollState = rememberScrollState(), wide: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) = FullScreen(onClose) {
    val body: @Composable () -> Unit = {
        Middle(Modifier.fillMaxHeight(), if (wide && isWide()) 1320 else 760) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).padding(horizontal = 16.dp)) {
                PageBar(title, onBack, trailing)
                Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).verticalScroll(scroll)) {
                    content()
                    Spacer(Modifier.height(12.dp)); if (tab < 0 || isSideways()) Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing))
                }
            }
        }
    }
    if (tab >= 0) Tabbed(tab, go, body) else body()
}

private val tabs = listOf("Today" to Sign.home, "Radar" to Sign.radar, "14 Days" to Sign.calendar, "Drive" to Sign.truck, "Settings" to Sign.gear)

@Composable
private fun Tab(i: Int, current: Int, modifier: Modifier, go: (Int) -> Unit) {
    val (label, icon) = tabs[i]; val tint = if (i == current) Ink.accent else Color(0xFFB5CBD6)
    Column(modifier.selectable(i == current, role = Role.Tab) { go(i) }.padding(vertical = if (LocalConfiguration.current.screenHeightDp < 440) 4.dp else 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(24.dp), tint = tint)
        Text(label, fontSize = (13 / (LocalDensity.current.fontScale / 1.1f).coerceAtLeast(1f)).sp, fontWeight = if (i == current) FontWeight.Bold else FontWeight.Medium, color = tint, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun BottomTabs(current: Int, go: (Int) -> Unit) = Column(Modifier.fillMaxWidth().background(Ink.bar)) {
    Divide()
    Middle(max = 760) { Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 4.dp).selectableGroup()) { for (i in tabs.indices) Tab(i, current, Modifier.weight(1f), go) } }
}

@Composable
private fun SideTabs(current: Int, go: (Int) -> Unit) = Column(Modifier.fillMaxHeight().background(Ink.bar.copy(alpha = .94f)).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)).width(88.dp).selectableGroup(),
    verticalArrangement = Arrangement.spacedBy(if (LocalConfiguration.current.screenHeightDp < 440) 0.dp else 6.dp, Alignment.CenterVertically)) { for (i in tabs.indices) Tab(i, current, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)), go) }
