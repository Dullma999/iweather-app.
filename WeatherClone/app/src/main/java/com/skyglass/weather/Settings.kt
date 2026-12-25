package com.skyglass.weather

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as Phone
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun Toggle(title: String, about: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange).heightIn(min = 60.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title, color = Color.White.copy(alpha = if (enabled) 1f else .5f)); if (about.isNotEmpty()) Text(about, fontSize = 15.sp, lineHeight = 19.sp, color = Ink.soft.copy(alpha = if (enabled) 1f else .5f)) }
    Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF2A93E0), uncheckedThumbColor = Ink.soft, uncheckedTrackColor = Color.Black.copy(alpha = .4f), uncheckedBorderColor = Color.Transparent))
}
/** One of several choices; the chosen one has a tick. */
@Composable
private fun Choices(options: List<Pair<String, String>>, selected: String, about: Map<String, String> = emptyMap(), onPick: (String) -> Unit) = Panel {
    options.forEachIndexed { i, (key, label) ->
        Row(Modifier.fillMaxWidth().selectable(key == selected, role = Role.RadioButton) { onPick(key) }.heightIn(min = 54.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(label, fontWeight = if (key == selected) FontWeight.Bold else FontWeight.Normal, color = if (key == selected) Ink.accent else Color.White); about[key]?.let { Text(it, fontSize = 15.sp, color = Ink.soft) } }
            if (key == selected) Text("✓", Modifier.padding(start = 10.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink.accent)
        }
        if (i < options.lastIndex) Divide()
    }
}
@Composable
private fun Small(text: String) { if (text.isNotEmpty()) Text(text, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 14.dp), fontSize = 15.sp, lineHeight = 20.sp, color = Ink.soft) }

private val themes = listOf("liquid" to "Liquid glass", "transparent" to "Glass", "frosted" to "Frosted")
val widgetStyles = listOf("scene" to "Live scene", "glass" to "Glass", "transparent" to "Clear", "solid" to "Solid")
fun widgetStyle(c: Context) = Data.prefs(c).getString("widget_style", null) ?: "scene"
private fun name(list: List<Pair<String, String>>, key: String) = list.firstOrNull { it.first == key }?.second.orEmpty()

private fun forgetForecasts(c: Context) { Data.store(c).edit().clear().apply(); Data.prefs(c).edit().remove("last_batch_at").remove("om_backoff_until").apply() }

@Composable
fun Settings(go: (Int) -> Unit, imperial: Boolean, saved: List<String>, onUnits: (Boolean) -> Unit, onFollow: (Boolean) -> Unit, onLocate: () -> Unit, onPicture: () -> Unit, onText: () -> Unit, onCities: (List<String>) -> Unit, onChanged: () -> Unit) {
    val c = LocalContext.current; val p = Data.prefs(c); var page by remember { mutableStateOf("") }; val back = { page = "" }
    Page("Settings", onClose = { go(0) }, tab = 3, go = go) {
        // Read again whenever a page of its own is closed.
        key(page) {
            Chips(listOf("°C · km/h", "°F · mph"), if (imperial) 1 else 0, Modifier.padding(bottom = 14.dp), fill = true) { onUnits(it == 1) }
            Panel {
                val on = p.getBoolean("alerts_on", false) || AlertWorker.rainOn(c)
                Ask("Notifications", if (!on) "Off" else if (!Alerts.canPost(c)) "Blocked" else if (p.getBoolean("notif_all_saved", false)) "All cities" else "My location") { page = "alerts" }; Divide()
                Ask("Location", if (p.getBoolean("gps_sync", true)) "Follows GPS" else "Chosen city") { page = "location" }; Divide()
                Ask("Forecast model", name(Web.MODELS, Web.model).substringBefore(" (").removePrefix("Open-Meteo ")) { page = "model" }
            }
            Panel {
                Ask("Home screen cards", "${homeCards.count { p.getBoolean("dash_" + it.first, true) }} of ${homeCards.size}") { page = "cards" }; Divide()
                Ask("Card style", name(themes, Data.theme)) { page = "style" }; Divide()
                Ask("Widgets", name(widgetStyles, widgetStyle(c))) { page = "widgets" }
            }
            Panel {
                Ask("Share the weather", "") { page = "share" }; Divide()
                Ask("Back up cities", "${saved.size} saved") { page = "backup" }; Divide()
                Ask("Storage", "") { page = "storage" }; Divide()
                Ask("About", BuildConfig.VERSION_NAME) { page = "about" }
            }
        }
    }
    when (page) {
        "alerts" -> Notifications(back)
        "location" -> Page("Location", back) {
            var on by remember { mutableStateOf(p.getBoolean("gps_sync", true)) }
            Panel { Toggle("Follow my location", if (on) "The app switches to the town you are in" else "The app stays on the city you choose", on) { on = it; p.edit().putBoolean("gps_sync", it).apply(); onFollow(it) } }
            WideButton("Find me now", Modifier.fillMaxWidth(), Sign.target, onClick = onLocate)
        }
        "model" -> Page("Forecast model", back) {
            var model by remember { mutableStateOf(Web.model) }
            Choices(Web.MODELS, model) { if (it != model) { model = it; Web.model = it; p.edit().putString("wx_model", it).apply(); forgetForecasts(c); onChanged() } }
            Small("Best Match picks the most detailed model for each place. Other models may leave some values empty, such as UV or the chance of rain.")
        }
        "cards" -> Page("Home screen cards", back) { Panel { homeCards.forEachIndexed { i, (key, label) ->
            var on by remember { mutableStateOf(p.getBoolean("dash_$key", true)) }; Toggle(label, "", on) { on = it; p.edit().putBoolean("dash_$key", it).apply(); onChanged() }; if (i < homeCards.lastIndex) Divide()
        } } }
        "style" -> Page("Card style", back) { Choices(themes, Data.theme, mapOf("liquid" to "The scenery shows through clearly", "transparent" to "A little of the scenery shows through", "frosted" to "Calm, and the easiest to read")) { Data.theme = it; p.edit().putString("wx_theme", it).apply() } }
        "widgets" -> Page("Widgets", back) {
            var style by remember { mutableStateOf(widgetStyle(c)) }
            Choices(widgetStyles, style, mapOf("scene" to "The real sky, with moving rain and snow")) { style = it; p.edit().putString("widget_style", it).apply(); WeatherWidget.renderSoon(c) }
            Small("Used by every widget you have not styled yourself.")
            WideButton("Edit my widgets", Modifier.fillMaxWidth().padding(bottom = 14.dp)) { c.startActivity(Intent(c, WidgetConfigActivity::class.java)) }
            Small("To add one, hold your phone's home screen and choose Widgets. Hold a widget to change its size.")
        }
        "share" -> Page("Share the weather", back) { WideButton("As a picture", Modifier.fillMaxWidth().padding(bottom = 10.dp), Sign.share, main = true, onClick = onPicture); WideButton("As text", Modifier.fillMaxWidth(), Sign.share, onClick = onText) }
        "backup" -> Backup(saved, onCities, back)
        "storage" -> Storage(onChanged, back)
        "about" -> About(back)
    }
}

@Composable
private fun Notifications(onClose: () -> Unit) {
    val c = LocalContext.current; val p = Data.prefs(c); var warnings by remember { mutableStateOf(p.getBoolean("alerts_on", false)) }; var rain by remember { mutableStateOf(AlertWorker.rainOn(c)) }
    var all by remember { mutableStateOf(p.getBoolean("notif_all_saved", false)) }; var risks by remember { mutableStateOf(p.getBoolean("dash_route_risks", false)) }; var note by remember { mutableStateOf("") }
    // The rain switch is written down first, or it would follow the warnings switch as in older versions.
    fun save(key: String, on: Boolean) { p.edit().putBoolean("rain_on", rain).putBoolean(key, on).putBoolean("alerts_prompted", true).apply(); if (on) (c.activity() as? MainActivity)?.requestNotifications(); AlertWorker.schedule(c) }
    Page("Notifications", onClose) {
        if ((warnings || rain) && (!Alerts.canPost(c) || warnings && Alerts.channelOff(c, false) || rain && Alerts.channelOff(c, true)))
            Notice("Turned off in Android", "Tap to allow notifications", Ink.amber) { runCatching { c.startActivity(Intent(Phone.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Phone.EXTRA_APP_PACKAGE, c.packageName)) } }
        Panel {
            Toggle("Official warnings", "Environment Canada and US service", warnings) { warnings = it; save("alerts_on", it) }; Divide()
            Toggle("Rain and snow", "When it starts and ends", rain) { rain = it; save("rain_on", it) }; Divide()
            Toggle("All saved cities", "Not only my location", all, warnings || rain) { all = it; save("notif_all_saved", it) }; Divide()
            Toggle("Route risks", "Your first four saved routes", risks, warnings || rain) { risks = it; save("dash_route_risks", it) }
        }
        val last = p.getLong("last_bg_check", 0L); val free = (c.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(c.packageName)
        Panel {
            Fact("Last check", if (last == 0L) "Not yet" else SimpleDateFormat(if (DateFormat.is24HourFormat(c)) "HH:mm" else "h:mm a", Locale.ENGLISH).format(Date(last)) + " · " + p.getString("last_bg_result", null).orEmpty().ifEmpty { "running" }.replaceFirstChar { it.lowercase() })
            if (free) Fact("Battery", "Unrestricted", last = true) else Ask("Battery", "Restricted") {
                runCatching { c.startActivity(Intent(Phone.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + c.packageName))) }.onFailure { runCatching { c.startActivity(Intent(Phone.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }
            }
        }
        if (!free) Small("Battery saving can delay warnings, mostly on Samsung phones. Tap Battery to allow the app in the background.")
        WideButton("Send a test", Modifier.fillMaxWidth().padding(bottom = 12.dp), Sign.bell) { note = if (Alerts.test(c)) "Sent. Look at the top of your phone." else "Android is blocking notifications for GlassSky." }
        Small(note)
        Small("The app checks about every 30 minutes. My location is updated when you open the app, so open it after a long drive. For route risks, the start and end of the route are sent to the OSRM routing service.")
    }
}

@Composable
private fun Storage(onChanged: () -> Unit, onClose: () -> Unit) {
    val c = LocalContext.current; val p = Data.prefs(c); var background by remember { mutableStateOf(p.getBoolean("dash_background", true)) }; var sure by remember { mutableStateOf(false) }
    var size by remember { mutableIntStateOf(Data.store(c).all.values.sumOf { (it as? String)?.length ?: 0 } / 1024) }
    Page("Storage", onClose) {
        Panel { Toggle("Refresh cities in the background", "Keeps the weather ready for when you open the app", background) { background = it; p.edit().putBoolean("dash_background", it).apply() } }
        WideButton("Clear saved weather · $size KB", Modifier.fillMaxWidth().padding(bottom = 10.dp)) { forgetForecasts(c); size = 0; onChanged() }
        WideButton("Delete all data", Modifier.fillMaxWidth().padding(bottom = 10.dp)) { sure = true }
        Small("Delete all data removes saved cities, camera pictures and all settings from this phone.")
    }
    if (sure) AlertDialog({ sure = false }, title = { Text("Delete all data?") }, text = { Text("Your cities and settings on this phone will be deleted. This cannot be undone. Back up your cities first if you want to keep them.") }, dismissButton = { TextButton({ sure = false }) { Text("Cancel") } }, confirmButton = { TextButton({
        sure = false
        p.edit().clear().putBoolean("cache_moved", true).commit(); Data.store(c).edit().clear().commit(); Data.start(c)
        c.filesDir.listFiles()?.filter { it.name.startsWith("wxmap") || it.name.startsWith("cam511") }?.forEach { it.delete() }
        c.cacheDir.listFiles()?.filter { it.name == "cams" || it.name == "shared" || it.name.startsWith("map_") }?.forEach { it.deleteRecursively() }
        android.webkit.WebStorage.getInstance().deleteAllData(); WeatherWidget.renderSoon(c)
        // Starts from nothing, so that no city kept in memory is written back.
        c.activity()?.recreate()
    }) { Text("Delete all", color = Ink.bad) } })
}

internal fun exportCities(saved: List<String>): String = JSONObject().put("app", "GlassSky Weather").put("version", 1)
    .put("cities", JSONArray(saved.mapNotNull { Data.parseEntry(it) }.map { JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon) })).toString(2)
/** Reads a backup file, or plain "name|lat|lon" lines. */
internal fun readCities(raw: String): List<String> {
    val t = raw.trim()
    val list = runCatching { if (t.startsWith("{")) JSONObject(t).optJSONArray("cities") else if (t.startsWith("[")) JSONArray(t) else null }.getOrNull()
    val found = if (list != null) (0 until list.length()).mapNotNull { list.optJSONObject(it) }.map { Place(it.optString("name").replace("|", " ").trim(), it.optDouble("lat"), it.optDouble("lon")) } else t.lines().mapNotNull { Data.parseEntry(it.trim()) }
    return found.filter { it.name.isNotBlank() && it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }.map { Data.entry(it) }
}

@Composable
private fun Backup(saved: List<String>, onCities: (List<String>) -> Unit, onClose: () -> Unit) {
    val c = LocalContext.current; var note by remember { mutableStateOf("") }; var pasting by remember { mutableStateOf(false) }; var pasted by remember { mutableStateOf("") }
    fun cities(n: Int) = if (n == 1) "1 city" else "$n cities"
    fun restore(raw: String) {
        val found = readCities(raw); if (found.isEmpty()) { note = "There are no cities in that backup."; return }
        val all = Data.tidy(saved + found); note = if (all.size <= saved.size) "You already have all of these cities." else "Added ${cities(all.size - saved.size)}."; onCities(all)
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) note = runCatching { c.contentResolver.openOutputStream(u)!!.use { it.write(exportCities(saved).toByteArray()) }; "Backup saved." }.getOrDefault("The backup could not be saved.") }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) runCatching { restore(c.contentResolver.openInputStream(u)!!.bufferedReader().use { it.readText() }) }.onFailure { note = "That file could not be read." } }
    Page("Back up cities", onClose) {
        if (note.isNotEmpty()) Panel { Text(note, fontWeight = FontWeight.SemiBold) }
        Panel("Back up ${cities(saved.size)}") { Text("Do this before you remove the app or change phones.", Modifier.padding(bottom = 12.dp), color = Ink.soft)
            WideButton("Save to a file", Modifier.fillMaxWidth().padding(bottom = 10.dp), main = true) { save.launch("glasssky-cities.json") }
            WideButton("Send as text", Modifier.fillMaxWidth()) { runCatching { c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, exportCities(saved)).putExtra(Intent.EXTRA_SUBJECT, "GlassSky cities"), "Send backup")) } } }
        Panel("Restore") { Text("Adds the cities to your list. Nothing is removed.", Modifier.padding(bottom = 12.dp), color = Ink.soft)
            WideButton("Choose a file", Modifier.fillMaxWidth().padding(bottom = 10.dp)) { open.launch(arrayOf("application/json", "text/plain", "*/*")) }
            if (!pasting) WideButton("Paste text", Modifier.fillMaxWidth()) { pasting = true }
            else { Field(pasted, { pasted = it }, "Backup text", lines = 3); WideButton("Restore", Modifier.fillMaxWidth(), main = true, enabled = pasted.isNotBlank()) { restore(pasted); pasted = ""; pasting = false } } }
    }
}

@Composable
private fun About(onClose: () -> Unit) {
    val c = LocalContext.current; fun web(url: String) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    Page("About", onClose) {
        Panel { Fact("GlassSky Weather", BuildConfig.VERSION_NAME); Fact("Made by", "BhullarP"); Ask("Privacy policy", "") { web("https://github.com/Dullma999/iweather-app./blob/main/PRIVACY_POLICY.md") }; Divide(); Ask("Source code", "MIT license") { web("https://github.com/Dullma999/iweather-app.") } }
        Panel("Where the data comes from") {
            val s = listOf("Forecast and air quality" to "Open-Meteo", "Canada: stations, warnings, radar" to "Environment Canada", "US warnings" to "National Weather Service", "Radar elsewhere" to "RainViewer", "Northern lights" to "NOAA", "Maps" to "Esri, OpenStreetMap", "City search" to "Open-Meteo, Nominatim",
                "Town names" to "Nominatim, BigDataCloud", "Routes" to "OSRM", "Cameras" to "511, Toronto, DriveBC, Caltrans, TfL")
            s.forEachIndexed { i, (what, who) -> Fact(what, who, i == s.lastIndex) }
        }
    }
}
