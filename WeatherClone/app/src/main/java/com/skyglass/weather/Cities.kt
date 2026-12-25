package com.skyglass.weather

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val CARD = 124

/** The saved cities. The place from GPS is always first. [version] changes when newer forecasts are saved. */
@Composable
fun Cities(gps: Place?, saved: List<String>, version: Any?, go: (Int) -> Unit, onSaved: (List<String>) -> Unit, onOpen: (Place) -> Unit, onLocate: () -> Unit, onAdd: () -> Unit) {
    val c = LocalContext.current; var order by remember(saved) { mutableStateOf(saved) }; var undo by remember { mutableStateOf<Pair<List<String>, String>?>(null) }
    var held by remember { mutableStateOf("") }; var pull by remember { mutableStateOf(Offset.Zero) }; val step = with(LocalDensity.current) { (CARD + 10).dp.toPx() }
    var wide by remember { mutableIntStateOf(0) }
    val columns = if (isWide()) 2 else 1
    var minute by remember { mutableLongStateOf(0L) }; LaunchedEffect(Unit) { while (true) { minute = System.currentTimeMillis() / 60000; delay(60000 - System.currentTimeMillis() % 60000) } }
    // The saved copy of the town where the phone is stays hidden, so rows are matched by value and never by position.
    fun visible() = order.filter { e -> Data.parseEntry(e)?.let { p -> gps == null || !Data.samePlace(p, gps) } == true }
    fun remove(e: String) { undo = order to displayCity(e.substringBefore("|")); order = order - e; onSaved(order) }
    LaunchedEffect(undo) { if (undo != null) { delay(7000); undo = null } }
    val rows = visible()
    FullScreen({ go(0) }) {
        Tabbed(3, go) {
            Box(Modifier.fillMaxSize()) {
                Middle(Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).padding(horizontal = 16.dp)) {
                    PageBar("Cities") { RoundButton(Sign.plus, "Add a city", onClick = onAdd) }
                    val across: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                    LazyVerticalGrid(GridCells.Fixed(columns), Modifier.weight(1f).onSizeChanged { wide = it.width }, contentPadding = PaddingValues(bottom = 80.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item(span = across) { Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Ink.panel).clickable(role = Role.Button, onClick = onAdd).heightIn(min = 52.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Sign.search, null, Modifier.size(21.dp), tint = Ink.soft); Text("Search a city, town or postal code", Modifier.padding(start = 11.dp), color = Ink.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } }
                        if (gps != null) item(key = "gps") { CityCard(gps, version, minute, Modifier.clickable(onClickLabel = "Open", role = Role.Button, onClick = onLocate)) }
                        else item { WideButton("Use my location", Modifier.fillMaxWidth(), Sign.pin, onClick = onLocate) }
                        itemsIndexed(rows, key = { _, e -> e }) { i, e ->
                            val p = Data.parseEntry(e)!!
                            // Gestures outlive a redraw: always call the newest code.
                            val delete by rememberUpdatedState { remove(e) }; val drop by rememberUpdatedState { if (order != saved) onSaved(order) }
                            val move by rememberUpdatedState { by: Int -> val near = visible(); val other = near.getOrNull(near.indexOf(e) + by)
                                if (other == null) false else { order = order.toMutableList().also { val a = it.indexOf(e); val b = it.indexOf(other); it[a] = other; it[b] = e }; true } }
                            val swipe = rememberSwipeToDismissBoxState(confirmValueChange = { if (it == SwipeToDismissBoxValue.EndToStart) delete(); false }) // false, or an undone city would come back swiped away
                            SwipeToDismissBox(swipe, { Box(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Color(0xFFA8323A)).padding(end = 22.dp), contentAlignment = Alignment.CenterEnd) { Text("Delete", fontWeight = FontWeight.Bold) } },
                                Modifier.zIndex(if (held == e) 1f else 0f).graphicsLayer { if (held == e) { translationX = pull.x; translationY = pull.y } }, enableDismissFromStartToEnd = false) {
                                CityCard(p, version, minute, Modifier.pointerInput(e) {
                                    detectDragGesturesAfterLongPress({ held = e; pull = Offset.Zero }, { held = ""; drop() }, { held = ""; drop() }) { change, by -> change.consume(); pull += by
                                        val side = wide / 2f; val hop = if (pull.y > step / 2) columns else if (pull.y < -step / 2) -columns else 0
                                        if (hop != 0 && move(hop)) pull -= Offset(0f, if (hop > 0) step else -step)
                                        else if (columns == 2 && pull.x > side / 2 && move(1)) pull -= Offset(side, 0f) else if (columns == 2 && pull.x < -side / 2 && move(-1)) pull += Offset(side, 0f)
                                    }
                                }.clickable(onClickLabel = "Open", role = Role.Button) { onOpen(p) }.semantics { customActions = listOfNotNull(CustomAccessibilityAction("Delete") { delete(); true },
                                    if (i > 0) CustomAccessibilityAction("Move up") { move(-1).also { drop() } } else null, if (i < rows.lastIndex) CustomAccessibilityAction("Move down") { move(1).also { drop() } } else null) })
                            }
                        }
                        item(span = across) { Text(if (rows.isEmpty()) "Your cities appear here." else "Hold and drag to change the order. Swipe left to delete.", Modifier.padding(horizontal = 6.dp), color = Ink.soft) }
                    }
                }
                undo?.let { (before, name) -> Row(Modifier.align(Alignment.BottomCenter).padding(14.dp).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFFE9F2F6)).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("$name deleted", Modifier.weight(1f), color = Ink.onAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { undo = null; order = before; onSaved(before) }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { Text("Undo", color = Color(0xFF0B5C96), fontWeight = FontWeight.Bold) }
                } }
            }
        }
    }
}

@Composable
private fun CityCard(p: Place, version: Any?, minute: Long, modifier: Modifier) {
    val c = LocalContext.current; val w = remember(p, version, minute) { Weather.of(c, p) }; val density = LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxWidth().height(CARD.dp).clip(RoundedCornerShape(22.dp)).background(Ink.panel).then(modifier)) {
        val wide = (maxWidth.value * density).toInt().coerceAtMost(1400); val high = (CARD * density * wide / (maxWidth.value * density)).toInt()
        // The sun moves slowly: a new picture every ten minutes is enough.
        val scene by produceState<ImageBitmap?>(null, p, version, minute / 10, wide) { value = withContext(Dispatchers.Default) { WidgetArt.live(c, wide, high, 0f, w, side = true).asImageBitmap() } }
        scene?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isGpsPlace(p.name)) Icon(Sign.pin, null, Modifier.padding(end = 6.dp).size(20.dp)); Text(displayCity(p.name), fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text((if (isGpsPlace(p.name)) "My location · " else "") + if (w.ready) clockLabel(w.minute, w.h24) else "", fontSize = 15.sp)
                }
                if (w.ready) { WxIcon(w.code, w.day, 44, Modifier.padding(top = 4.dp)); Text(deg(w.temp), Modifier.padding(start = 8.dp), fontSize = 44.sp, lineHeight = 50.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
            }
            Spacer(Modifier.weight(1f)); Text(if (w.ready) "${w.cond} · H ${deg(w.hi)} L ${deg(w.lo)}" else "Loading…", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Finds a place by name. [onAdd] shows a + next to each result, to save it as well. */
@Composable
fun PlaceSearch(title: String, onPick: (Place) -> Unit, onAdd: ((Place) -> Unit)? = null, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }; var found by remember { mutableStateOf(emptyList<Place>()) }; var note by remember { mutableStateOf("") }; val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(250); runCatching { focus.requestFocus() } }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { found = emptyList(); note = ""; return@LaunchedEffect }
        delay(450); note = "Searching…"
        try { found = withContext(Dispatchers.IO) { Web.search(query) }.distinctBy { Data.entry(it) }; note = if (found.isEmpty()) "Nothing found. Check the spelling." else "" } catch (e: CancellationException) { throw e } catch (e: Exception) { found = emptyList(); note = "The search is not available right now. Check your connection." }
    }
    Page(title, onClose) {
        Row(Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(RoundedCornerShape(27.dp)).background(Ink.accent).padding(2.dp).clip(RoundedCornerShape(25.dp)).background(Ink.panel).heightIn(min = 52.dp).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Sign.search, null, Modifier.size(21.dp), tint = Ink.soft)
            Box(Modifier.weight(1f).padding(horizontal = 11.dp)) {
                if (query.isEmpty()) Text("City, town or postal code", color = Ink.soft)
                BasicTextField(query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), textStyle = TextStyle(color = Color.White, fontSize = 17.sp), singleLine = true, cursorBrush = SolidColor(Ink.accent))
            }
            if (query.isNotEmpty()) RoundButton(Sign.close, "Clear") { query = "" }
        }
        for (p in found) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(20.dp)).background(Ink.panel).clickable(onClickLabel = "Open", role = Role.Button) { onPick(p) }.heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(p.name.substringBefore(","), fontSize = 18.sp, fontWeight = FontWeight.Bold); p.name.substringAfter(",", "").trim().let { if (it.isNotEmpty()) Text(it, color = Ink.soft) } }
            if (onAdd != null) RoundButton(Sign.plus, "Save ${p.name.substringBefore(",")}", filled = true) { onAdd(p) }
        }
        if (note.isNotEmpty()) Text(note, Modifier.padding(horizontal = 8.dp), color = Ink.soft) else if (onAdd != null && found.isNotEmpty()) Text("Tap a name to look, tap + to save it.", Modifier.padding(horizontal = 8.dp), color = Ink.soft)
    }
}
