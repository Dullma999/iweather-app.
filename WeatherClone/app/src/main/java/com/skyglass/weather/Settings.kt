package com.skyglass.weather

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

// ---------- Building blocks ----------
private val soft = Color.White.copy(alpha = .7f)
private val warn = Color(0xFFFFD08A)
private val link = Color(0xFF9BD8FF)

private fun glyph(path: String): ImageVector = ImageVector.Builder("glyph", 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = SolidColor(Color.White)).build()
private object Glyph {
    val bell = glyph("M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.89,2 2,2zM18,16v-5c0,-3.07 -1.64,-5.64 -4.5,-6.32V4c0,-0.83 -0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68C7.63,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2z")
    val pin = glyph("M12,2C8.13,2 5,5.13 5,9c0,5.25 7,13 7,13s7,-7.75 7,-13c0,-3.87 -3.13,-7 -7,-7zM12,11.5c-1.38,0 -2.5,-1.12 -2.5,-2.5s1.12,-2.5 2.5,-2.5 2.5,1.12 2.5,2.5 -1.12,2.5 -2.5,2.5z")
    val home = glyph("M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z")
    val cloud = glyph("M19.35,10.04C18.67,6.59 15.64,4 12,4 9.11,4 6.6,5.64 5.35,8.04 2.34,8.36 0,10.91 0,14c0,3.31 2.69,6 6,6h13c2.76,0 5,-2.24 5,-5 0,-2.64 -2.05,-4.78 -4.65,-4.96z")
    val palette = glyph("M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9c0.83,0 1.5,-0.67 1.5,-1.5 0,-0.39 -0.15,-0.74 -0.39,-1.01 -0.23,-0.26 -0.38,-0.61 -0.38,-0.99 0,-0.83 0.67,-1.5 1.5,-1.5H16c2.76,0 5,-2.24 5,-5 0,-4.42 -4.03,-8 -9,-8zM6.5,12c-0.83,0 -1.5,-0.67 -1.5,-1.5S5.67,9 6.5,9 8,9.67 8,10.5 7.33,12 6.5,12zM9.5,8C8.67,8 8,7.33 8,6.5S8.67,5 9.5,5s1.5,0.67 1.5,1.5S10.33,8 9.5,8zM14.5,8c-0.83,0 -1.5,-0.67 -1.5,-1.5S13.67,5 14.5,5s1.5,0.67 1.5,1.5S15.33,8 14.5,8zM17.5,12c-0.83,0 -1.5,-0.67 -1.5,-1.5S16.67,9 17.5,9s1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z")
    val widgets = glyph("M3,13h8V3H3v10zM3,21h8v-6H3v6zM13,21h8V11h-8v10zM13,3v6h8V3h-8z")
    val route = glyph("M21.71,11.29l-9,-9c-0.39,-0.39 -1.02,-0.39 -1.41,0l-9,9c-0.39,0.39 -0.39,1.02 0,1.41l9,9c0.39,0.39 1.02,0.39 1.41,0l9,-9c0.39,-0.38 0.39,-1.01 0,-1.41zM14,14.5V12h-4v3H8v-4c0,-0.55 0.45,-1 1,-1h5V7.5l3.5,3.5 -3.5,3.5z")
    val truck = glyph("M20,8h-3V4H3C1.9,4 1,4.9 1,6v11h2c0,1.66 1.34,3 3,3s3,-1.34 3,-3h6c0,1.66 1.34,3 3,3s3,-1.34 3,-3h2v-5l-3,-4zM6,18.5c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zM19.5,9.5l1.96,2.5H17V9.5h2.5zM18,18.5c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z")
    val camera = glyph("M9,2L7.17,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5z")
    val image = glyph("M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2zM8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z")
    val text = glyph("M14,2H6c-1.1,0 -2,0.9 -2,2v16c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V8l-6,-6zM16,18H8v-2h8v2zM16,14H8v-2h8v2zM13,9V3.5L18.5,9H13z")
    val save = glyph("M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z")
    val storage = glyph("M2,20h20v-4H2v4zM4,17h2v2H4v-2zM2,4v4h20V4H2zM6,7H4V5h2v2zM2,14h20v-4H2v4zM4,11h2v2H4v-2z")
    val info = glyph("M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM13,17h-2v-6h2v6zM13,9h-2V7h2v2z")
}

/** A titled card of rows, with an optional short note under it. */
@Composable
private fun Group(title: String = "", note: String = "", content: @Composable ColumnScope.() -> Unit) {
    if (title.isNotEmpty()) Text(title, Modifier.padding(start = 14.dp, bottom = 6.dp).semantics { heading() },
        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = soft)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = .10f)), content = content)
    if (note.isNotEmpty()) Text(note, Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp), fontSize = 13.sp, lineHeight = 18.sp, color = soft)
    Spacer(Modifier.height(20.dp))
}
@Composable
private fun Line(inset: Int = 14) = Box(Modifier.fillMaxWidth().padding(start = inset.dp).height(.7.dp).background(Color.White.copy(alpha = .14f)))

@Composable
private fun RowScope.Labels(title: String, sub: String, color: Color = Color.White) = Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
    Text(title, fontSize = 16.sp, lineHeight = 21.sp, color = color)
    if (sub.isNotEmpty()) Text(sub, fontSize = 13.sp, lineHeight = 18.sp, color = soft)
}
/** Opens something. [value] shows the current choice on the right. */
@Composable
private fun LinkRow(title: String, value: String = "", sub: String = "", icon: ImageVector? = null, tint: Color = Color(0xFF2B7FC4), color: Color = Color.White, chevron: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(tint), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(19.dp), tint = Color.White) }
            Spacer(Modifier.width(12.dp))
        }
        Labels(title, sub, color)
        if (value.isNotEmpty()) Text(value, Modifier.padding(start = 10.dp).widthIn(max = 150.dp), fontSize = 14.sp, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (chevron) Text("›", Modifier.padding(start = 8.dp), fontSize = 22.sp, color = Color.White.copy(alpha = .5f))
    }
}
@Composable
private fun SwitchRow(title: String, checked: Boolean, sub: String = "", enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).heightIn(min = 52.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Labels(title, sub, if (enabled) Color.White else Color.White.copy(alpha = .45f))
        Spacer(Modifier.width(14.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF2A93E0),
            uncheckedTrackColor = Color(0x553D6179), uncheckedThumbColor = Color(0xFFBAD7E9)))
    }
}
@Composable
private fun ChoiceRow(title: String, selected: Boolean, sub: String = "", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Labels(title, sub)
        if (selected) Text("✓", Modifier.padding(start = 10.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = link)
    }
}
@Composable
private fun Choices(options: List<Pair<String, String>>, selected: String, subs: Map<String, String> = emptyMap(), onPick: (String) -> Unit) = Column(Modifier.selectableGroup()) {
    options.forEachIndexed { i, (key, label) -> if (i > 0) Line(); ChoiceRow(label, key == selected, subs[key].orEmpty()) { onPick(key) } }
}
@Composable
private fun Segments(options: List<String>, selected: Int, onPick: (Int) -> Unit) = Row(Modifier.fillMaxWidth().padding(6.dp).selectableGroup()) {
    options.forEachIndexed { i, label ->
        Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(13.dp)).background(if (i == selected) Color(0xFF2A93E0) else Color.Transparent)
            .selectable(i == selected, role = Role.RadioButton) { onPick(i) }, contentAlignment = Alignment.Center) {
            Text(label, fontSize = 15.sp, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal, color = Color.White)
        }
    }
}
@Composable
private fun Message(text: String) { if (text.isNotEmpty()) Text(text, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 16.dp), fontSize = 14.sp, lineHeight = 19.sp, color = warn) }

// ---------- Settings ----------
private val themes = listOf("liquid" to "Liquid Glass", "frosted" to "Frosted Glass", "transparent" to "Transparent")
private val widgetStyles = listOf("scene" to "Live scene", "glass" to "Glass", "transparent" to "Clear", "solid" to "Solid")
private val homeCards = listOf("radar" to "Precipitation map", "precip" to "Precipitation chart", "winter" to "Road conditions", "air" to "Air quality",
    "tools" to "Cameras and driving mode", "moon" to "Sun and moon", "extras" to "Lightning, saved places and aurora")

private fun clearWeatherCache(ctx: Context) {
    val prefs = Data.prefs(ctx); val e = prefs.edit()
    Data.store(ctx).edit().clear().apply()
    e.remove("last_batch_at").remove("om_backoff_until").remove("last_updated").apply()
}

@Composable
fun SettingsDialog(scroll: ScrollState, go: (Int) -> Unit,
    imperial: Boolean, alertsOn: Boolean, onUnits: () -> Unit, onAlerts: () -> Unit,
    onRoute: () -> Unit, onDriving: () -> Unit, onCameras: () -> Unit,
    onShareCard: () -> Unit, onShareText: () -> Unit,
    savedCities: List<String> = emptyList(), onImportCities: (List<String>) -> Unit = {},
    onLocate: () -> Unit = {}, onGpsSync: (Boolean) -> Unit = {}, onDataChanged: () -> Unit = {},
    startPage: String = "", onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val prefs = Data.prefs(ctx)
    var page by remember { mutableStateOf(startPage) }
    val titles = mapOf("alerts" to "Notifications", "location" to "Location", "home" to "Home screen", "look" to "Appearance", "widgets" to "Widgets",
        "model" to "Forecast model", "backup" to "Back up cities", "storage" to "Storage", "about" to "About")
    TabPage(3, { if (it == 3) page = "" else go(it) }, onDismiss) {
        // Registered after the page's own handler, so Back leaves a sub-page first.
        BackHandler(page.isNotEmpty()) { page = "" }
        CompositionLocalProvider(LocalWx provides wxThemeFor(3, false), LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (page.isNotEmpty()) Box(Modifier.size(48.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button) { page = "" }
                        .semantics { contentDescription = "Back to Settings" }, contentAlignment = Alignment.Center) { Text("‹", fontSize = 32.sp, color = Color.White) }
                    else Spacer(Modifier.width(12.dp))
                    Text(titles[page] ?: "Settings", Modifier.weight(1f).semantics { heading() }, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = onDismiss) { Text("Done", color = link, fontSize = 16.sp) }
                }
                // Each sub-page starts at the top; the main list keeps its place.
                key(page) {
                    val s = if (page.isEmpty()) scroll else rememberScrollState()
                    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(s).padding(start = 16.dp, end = 16.dp, top = 6.dp)) {
                        when (page) {
                            "alerts" -> AlertSettings(alertsOn, onAlerts)
                            "location" -> LocationSettings(onGpsSync, onLocate)
                            "home" -> HomeSettings()
                            "look" -> {
                                var theme by remember { mutableStateOf(prefs.getString("wx_theme", "transparent") ?: "transparent") }
                                Group("Card style") {
                                    Choices(themes, theme, mapOf("liquid" to "Soft blur, the scene shows through", "frosted" to "Calm and easiest to read", "transparent" to "Everything straight on the scene")) {
                                        theme = it; Data.selectedTheme = it; prefs.edit().putString("wx_theme", it).apply()
                                    }
                                }
                            }
                            "widgets" -> {
                                var style by remember { mutableStateOf(prefsWidgetStyle(ctx)) }
                                Group("Default style", "Used by every widget you haven't styled yourself.") {
                                    Choices(widgetStyles, style, mapOf("scene" to "The real sky, with moving rain and snow")) {
                                        style = it; prefs.edit().putString("widget_style", it).apply(); WeatherWidget.renderSoon(ctx)
                                    }
                                }
                                Group(note = "To add a widget, long-press your phone's home screen and choose Widgets. Long-press a widget to resize it.") {
                                    LinkRow("Edit my widgets") { ctx.startActivity(Intent(ctx, WidgetConfigActivity::class.java)) }
                                }
                            }
                            "model" -> {
                                var model by remember { mutableStateOf(prefs.getString("wx_model", "best_match") ?: "best_match") }
                                Group(note = "Best Match picks the most detailed model for each place. Other models may leave some values blank, such as UV or rain chance.") {
                                    Choices(Data.MODELS, model) {
                                        model = it; Data.selectedModel = it; prefs.edit().putString("wx_model", it).apply()
                                        clearWeatherCache(ctx); onDataChanged()
                                    }
                                }
                            }
                            "backup" -> BackupSettings(savedCities, onImportCities)
                            "storage" -> StorageSettings(onDataChanged)
                            "about" -> AboutSettings()
                            else -> {
                                Group("Units", if (imperial) "Miles and mph. Rain stays in mm and snow in cm." else "") {
                                    Segments(listOf("°C · km/h", "°F · mph"), if (imperial) 1 else 0) { if ((it == 1) != imperial) onUnits() }
                                }
                                Group("General") {
                                    val blocked = alertsOn && !Alerts.canPost(ctx)
                                    LinkRow("Notifications", if (blocked) "Blocked" else if (!alertsOn) "Off" else if (prefs.getBoolean("notif_all_saved", false)) "All cities" else "My Location", icon = Glyph.bell, tint = Color(0xFFD9534F)) { page = "alerts" }
                                    Line(56); LinkRow("Location", if (prefs.getBoolean("gps_sync", true)) "Follows GPS" else "Chosen city", icon = Glyph.pin, tint = Color(0xFF2FA36B)) { page = "location" }
                                    Line(56); LinkRow("Forecast model", Data.MODELS.firstOrNull { it.first == prefs.getString("wx_model", "best_match") }?.second?.substringBefore(" (")?.removePrefix("Open-Meteo ").orEmpty(), icon = Glyph.cloud) { page = "model" }
                                }
                                Group("Look") {
                                    LinkRow("Home screen", "${homeCards.count { prefs.getBoolean("dash_" + it.first, true) }} of ${homeCards.size} cards", icon = Glyph.home, tint = Color(0xFFE08A2E)) { page = "home" }
                                    Line(56); LinkRow("Appearance", themes.firstOrNull { it.first == prefs.getString("wx_theme", "transparent") }?.second.orEmpty(), icon = Glyph.palette, tint = Color(0xFF8A5CD6)) { page = "look" }
                                    Line(56); LinkRow("Widgets", widgetStyles.firstOrNull { it.first == prefsWidgetStyle(ctx) }?.second.orEmpty(), icon = Glyph.widgets, tint = Color(0xFF1FA3A3)) { page = "widgets" }
                                }
                                Group("Driving tools") {
                                    LinkRow("Route and sleep-stop planner", icon = Glyph.route, onClick = onRoute)
                                    Line(56); LinkRow("Driving mode", icon = Glyph.truck, onClick = onDriving)
                                    Line(56); LinkRow("Highway cameras", icon = Glyph.camera, onClick = onCameras)
                                }
                                Group("Share the weather") {
                                    LinkRow("Share as a picture", icon = Glyph.image, tint = Color(0xFF2FA36B), onClick = onShareCard)
                                    Line(56); LinkRow("Share as text", icon = Glyph.text, tint = Color(0xFF2FA36B), onClick = onShareText)
                                }
                                Group("App") {
                                    val n = Data.dedupeSaved(savedCities).size; val grey = Color(0xFF6B7F90)
                                    LinkRow("Back up cities", "$n saved", icon = Glyph.save, tint = grey) { page = "backup" }
                                    Line(56); LinkRow("Storage", icon = Glyph.storage, tint = grey) { page = "storage" }
                                    Line(56); LinkRow("About", BuildConfig.VERSION_NAME, icon = Glyph.info, tint = grey) { page = "about" }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlertSettings(alertsOn: Boolean, onAlerts: () -> Unit) {
    val ctx = LocalContext.current; val prefs = Data.prefs(ctx)
    fun openAndroid() { runCatching { ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) } }
    if (alertsOn && (!Alerts.canPost(ctx) || Alerts.channelOff(ctx, true) || Alerts.channelOff(ctx, false)))
        Group(note = "Until this is allowed, some or all alerts can't reach you.") { LinkRow("Turned off in Android settings", sub = "Tap to allow notifications", color = warn) { openAndroid() } }
    Group(note = "Official warnings from Environment Canada and the US National Weather Service, and when rain or snow starts or ends. Checked about every 30 minutes.") {
        SwitchRow("Weather alerts", alertsOn) { onAlerts() }
    }
    var all by remember { mutableStateOf(prefs.getBoolean("notif_all_saved", false)) }
    var risks by remember { mutableStateOf(prefs.getBoolean("dash_route_risks", false)) }
    Group("Where", "My Location is updated when you open the app, so open it after a long drive.") {
        SwitchRow("All saved cities", all, if (all) "My Location and every saved city" else "My Location only", enabled = alertsOn) { all = it; prefs.edit().putBoolean("notif_all_saved", it).apply(); AlertWorker.runNow(ctx) }
        Line(); SwitchRow("Route risks", risks, "Your first four saved routes, if you left now. Their start and end points are sent to the OSRM routing service.", enabled = alertsOn) { risks = it; prefs.edit().putBoolean("dash_route_risks", it).apply() }
    }
    val last = prefs.getLong("last_bg_check", 0L)
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    val free = pm.isIgnoringBatteryOptimizations(ctx.packageName)
    var msg by remember { mutableStateOf("") }
    Group("Check that it works", if (last > 0) "Last check " + java.text.SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(ctx)) "MMM d, HH:mm" else "MMM d, h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(last)) +
        ". " + prefs.getString("last_bg_result", "").orEmpty() else "") {
        LinkRow("Send a test notification", chevron = false, color = link) {
            msg = if (Alerts.postTest(ctx)) "Sent. Check your notification shade." else "Android is blocking notifications for GlassSky."
        }
        Line()
        if (free) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { Labels("Battery use", "Unrestricted, so alerts arrive on time") }
        else LinkRow("Allow in background", sub = "Battery saving can delay alerts, mostly on Samsung phones") {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))) }
                .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }
        }
    }
    Message(msg)
}

@Composable
private fun LocationSettings(onGpsSync: (Boolean) -> Unit, onLocate: () -> Unit) {
    val prefs = Data.prefs(LocalContext.current)
    var gps by remember { mutableStateOf(prefs.getBoolean("gps_sync", true)) }
    Group(note = if (gps) "The app switches to the town you're in as you travel." else "The app stays on the city you choose.") {
        SwitchRow("Follow my location", gps) { gps = it; prefs.edit().putBoolean("gps_sync", it).apply(); onGpsSync(it) }
        Line(); LinkRow("Find me now", chevron = false, color = link, onClick = onLocate)
    }
}

@Composable
private fun HomeSettings() {
    val prefs = Data.prefs(LocalContext.current)
    @Composable fun toggle(key: String, label: String, default: Boolean, sub: String = "") {
        var on by remember(key) { mutableStateOf(prefs.getBoolean(key, default)) }
        SwitchRow(label, on, sub) { on = it; prefs.edit().putBoolean(key, it).apply() }
    }
    Group("Cards to show") { homeCards.forEachIndexed { i, (id, label) -> if (i > 0) Line(); toggle("dash_$id", label, true) } }
    Group("Map") {
        toggle("dash_map_first", "Map above hourly forecast", false)
        Line(); toggle("radar_save", "Still map", false, "Saves battery. The map plays only when you open it.")
    }
}

@Composable
private fun StorageSettings(onDataChanged: () -> Unit) {
    val ctx = LocalContext.current; val prefs = Data.prefs(ctx)
    var bg by remember { mutableStateOf(prefs.getBoolean("dash_background", true)) }
    var msg by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    fun size() = Data.store(ctx).all.entries.sumOf { (k, v) -> if (k.startsWith("cache") && v is String) v.length else 0 } / 1024
    var kb by remember { mutableIntStateOf(size()) }
    Group(note = "Keeps the weather ready for all saved cities when you open the app.") {
        SwitchRow("Refresh cities in background", bg) { bg = it; prefs.edit().putBoolean("dash_background", it).apply() }
    }
    Group { LinkRow("Clear saved weather", "$kb KB", chevron = false, color = link) { clearWeatherCache(ctx); kb = 0; msg = "Cleared. Loading a fresh forecast."; onDataChanged() } }
    Group(note = "Removes saved cities, camera pictures and all settings from this phone. The app then starts fresh.") { LinkRow("Delete all data", chevron = false, color = Color(0xFFFF9D9D)) { confirm = true } }
    Message(msg)
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Delete all data?") },
        text = { Text("Saved cities and settings on this phone will be deleted. Back up your cities first if you want to keep them. This can't be undone.") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            prefs.edit().clear().putBoolean("cache_moved", true).commit(); Data.store(ctx).edit().clear().commit(); Data.selectedModel = "best_match"; Data.selectedTheme = "transparent"
            ctx.filesDir.listFiles()?.filter { it.name.startsWith("wxmap") || it.name.startsWith("cam511") }?.forEach { it.delete() }
            ctx.cacheDir.listFiles()?.filter { it.name == "cams" || it.name == "shared" || it.name.startsWith("map_") }?.forEach { it.deleteRecursively() }
            android.webkit.WebStorage.getInstance().deleteAllData()
            WeatherWidget.renderSoon(ctx)
            // Start again from nothing, so no city kept in memory is written back.
            ctx.activity()?.recreate()
        }) { Text("Delete all", color = Color(0xFFFF9D9D)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}

internal fun exportCities(saved: List<String>): String {
    val arr = JSONArray()
    for (e in Data.dedupeSaved(saved)) {
        val a = e.split("|"); if (a.size != 3) continue
        arr.put(JSONObject().put("name", a[0]).put("lat", a[1].toDoubleOrNull() ?: continue).put("lon", a[2].toDoubleOrNull() ?: continue))
    }
    return JSONObject().put("app", "GlassSky Weather").put("version", 1).put("cities", arr).toString(2)
}
/** Reads a backup file, or plain "name|lat|lon" lines. */
internal fun readCities(raw: String): List<String> {
    val t = raw.trim(); val out = mutableListOf<String>()
    fun add(name: String, lat: Double?, lon: Double?) {
        if (name.isNotBlank() && lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) out += "$name|$lat|$lon"
    }
    runCatching {
        val arr = if (t.startsWith("{")) JSONObject(t).optJSONArray("cities") else if (t.startsWith("[")) JSONArray(t) else null
        for (i in 0 until (arr?.length() ?: 0)) arr!!.optJSONObject(i)?.let { add(it.optString("name").replace("|", " ").trim(), it.optDouble("lat"), it.optDouble("lon")) }
    }
    if (out.isEmpty()) for (l in t.lines()) { val a = l.trim().split("|"); if (a.size == 3) add(a[0].trim(), a[1].toDoubleOrNull(), a[2].toDoubleOrNull()) }
    return out
}

@Composable
private fun BackupSettings(saved: List<String>, onImport: (List<String>) -> Unit) {
    val ctx = LocalContext.current
    var msg by remember { mutableStateOf("") }
    var pasting by remember { mutableStateOf(false) }
    var pasted by remember { mutableStateOf("") }
    val count = Data.dedupeSaved(saved).size
    fun restore(raw: String): Boolean {
        val found = readCities(raw)
        if (found.isEmpty()) { msg = "No cities found in that backup."; return false }
        val merged = Data.dedupeSaved(saved + found); val new = merged.size - count
        onImport(merged)
        msg = if (new <= 0) "You already have all of these cities." else "Added $new ${if (new == 1) "city" else "cities"}."
        return true
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) msg = runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(exportCities(saved).toByteArray()) }; "Backup saved." }.getOrElse { "Could not save the backup." }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { restore(ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }) }.onFailure { msg = "Could not read that file." }
    }
    Message(msg)
    Group("Back up", "Do this before you uninstall the app or change phones.") {
        LinkRow("Save to a file", "$count ${if (count == 1) "city" else "cities"}", chevron = false, color = link) { save.launch("glasssky-cities.json") }
        Line(); LinkRow("Send as text", chevron = false, color = link) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, exportCities(saved)).putExtra(Intent.EXTRA_SUBJECT, "GlassSky saved cities backup")
            runCatching { ctx.startActivity(Intent.createChooser(send, "Send backup")) }
        }
    }
    Group("Restore", "Adds the cities to your list. Nothing is removed.") {
        LinkRow("Choose a file", chevron = false, color = link) { open.launch(arrayOf("application/json", "text/plain", "*/*")) }
        Line(); LinkRow("Paste text", chevron = false, color = link) { pasting = true }
    }
    if (pasting) AlertDialog(onDismissRequest = { pasting = false }, title = { Text("Paste your backup") },
        text = { OutlinedTextField(pasted, { pasted = it }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 6, label = { Text("Backup text") }) },
        confirmButton = { TextButton(enabled = pasted.isNotBlank(), onClick = { if (restore(pasted)) pasted = ""; pasting = false }) { Text("Restore") } },
        dismissButton = { TextButton(onClick = { pasting = false }) { Text("Cancel") } })
}

@Composable
private fun AboutSettings() {
    val ctx = LocalContext.current
    fun web(url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    Group(note = "Free and open source (MIT license).") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { Labels("GlassSky Weather", "Version ${BuildConfig.VERSION_NAME} · by BhullarP") }
        Line(); LinkRow("Privacy policy") { web("https://github.com/Dullma999/iweather-app./blob/main/PRIVACY_POLICY.md") }
        Line(); LinkRow("Source code") { web("https://github.com/Dullma999/iweather-app.") }
    }
    Group("Where the data comes from") {
        val s = listOf("Forecast" to "Open-Meteo", "Canada: conditions, alerts, radar, satellite" to "Environment Canada", "US alerts" to "National Weather Service", "Radar elsewhere" to "RainViewer",
            "Maps" to "Esri and OpenStreetMap contributors", "City search" to "Open-Meteo and Nominatim", "Routes" to "OSRM", "Highway cameras" to "Official public feeds, including Ontario 511 and New Brunswick 511")
        s.forEachIndexed { i, (what, who) -> if (i > 0) Line(); Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { Labels(who, what) } }
    }
}
