package com.skyglass.weather

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JavascriptInterface
import org.json.JSONArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.net.URL
import kotlin.math.*

fun prefsWidgetStyle(ctx: Context): String = Data.prefs(ctx).getString("widget_style", "scene") ?: "scene"

// Dropdown selector like competitor: closed shows current choice, tap
// expands the options inline (no Popup inside the Settings Dialog -
// that crashed the app on open in v3.20.48).
@Composable
fun GlassDropdown(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second ?: selected
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = .10f))
                .border(1.dp, Color.White.copy(alpha = .25f), RoundedCornerShape(14.dp))
                .clickable { open = true }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(current, Modifier.weight(1f), fontSize = 17.sp, color = Color.White, maxLines = 1)
            Text("⌄", fontSize = 20.sp, color = Color.White.copy(alpha = .8f))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false },
            modifier = Modifier.fillMaxWidth(.92f).background(Color(0xFF1B2748))) {
            for ((key, label) in options) {
                DropdownMenuItem(
                    text = { Text(label, color = Color.White, fontSize = 16.sp, maxLines = 1) },
                    trailingIcon = { if (key == selected) Text("✓", color = Color(0xFF7FC4FF), fontWeight = FontWeight.Bold) },
                    onClick = { open = false; onPick(key) })
            }
        }
    }
}

// ---------- Settings ----------
@Composable
fun SettingsDialog(scroll:androidx.compose.foundation.ScrollState,go:(Int)->Unit,
    imperial: Boolean, alertsOn: Boolean,
    onUnits: () -> Unit, onAlerts: () -> Unit,
    onRoute: () -> Unit, onDriving: () -> Unit, onCameras: () -> Unit,
    onShareCard: () -> Unit, onShareText: () -> Unit,
    savedCities: List<String> = emptyList(),
    onImportCities: (List<String>) -> Unit = {},
    onLocate: () -> Unit = {},
    onGpsSync: (Boolean) -> Unit = {},
    onDataChanged: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    TabPage(3,go,onDismiss) {
      androidx.compose.runtime.CompositionLocalProvider(LocalWx provides wxThemeFor(3,false), androidx.compose.material3.LocalContentColor provides Color.White) {
        Column(
            Modifier.fillMaxSize().background(Color.Transparent).systemBarsPadding()
                .verticalScroll(scroll).padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("⚙︎ Settings", Modifier.weight(1f), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onDismiss) { Text("Done") }
            }
            Spacer(Modifier.height(12.dp))
            Glass("DASHBOARD") {
                val prefs=Data.prefs(ctx)
                fun idKey(id:String)=if(id=="radar_save")id else "dash_"+id
                for((id,label) in listOf("radar" to "Precipitation map","precip" to "Precipitation chart","winter" to "Winter","tools" to "Travel tools","extras" to "Driving and local conditions","air" to "Air quality","wind" to "Wind","moon" to "Moon phase","map_first" to "Map above hourly forecast","radar_save" to "Battery saver · static preview")){
                    var enabled by remember(id){mutableStateOf(prefs.getBoolean(idKey(id),id!="map_first"&&id!="radar_save"&&id!="route_risks"))}
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Text(label,Modifier.weight(1f).padding(end=16.dp),fontSize=16.sp,lineHeight=21.sp,color=Color.White)
                        Switch(colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xFF147BCA),uncheckedTrackColor=Color(0x553D6179),uncheckedThumbColor=Color(0xFFBAD7E9)),checked=enabled,onCheckedChange={enabled=it;prefs.edit().putBoolean(idKey(id),it).apply()})
                    }
                }
            }
            Glass("UNITS") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (imperial) "°F · mph" else "°C · km/h", Modifier.weight(1f), fontSize = 18.sp, color = Color.White)
                    Switch(colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xFF147BCA),uncheckedTrackColor=Color(0x553D6179),uncheckedThumbColor=Color(0xFFBAD7E9)),checked = imperial, onCheckedChange = { onUnits() })
                }
                Text("Switch on for Fahrenheit, mph and miles · rain stays mm, snow stays cm", fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
            }
            Glass("WEATHER PROVIDER") {
                var model by remember { mutableStateOf(Data.prefs(ctx).getString("wx_model", "best_match") ?: "best_match") }
                Text("Forecast model (free, via Open-Meteo). Best Match auto-picks the highest-resolution model for each place.", fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
                GlassDropdown(Data.MODELS, model) { key ->
                    model = key; Data.selectedModel = key
                    val e = Data.prefs(ctx).edit().putString("wx_model", key)
                    // Drop forecast caches so the new model shows at once.
                    Data.prefs(ctx).all.keys.filter { it.startsWith("cache") }.forEach { e.remove(it) }
                    e.remove("last_batch_at").remove("om_backoff_until").apply()
                    onDataChanged()
                }
                Text("Some models give fewer extras (UV, rain chance) — those show blank/0 rather than fake values.", fontSize = 12.sp, color = Color.White.copy(alpha = .6f))
            }
            Glass("THEME") {
                var theme by remember { mutableStateOf(Data.prefs(ctx).getString("wx_theme", "transparent") ?: "transparent") }
                GlassDropdown(listOf("liquid" to "Liquid Glass", "frosted" to "Frosted Glass", "transparent" to "Transparent"), theme) { key ->
                    theme = key; Data.selectedTheme = key
                    Data.prefs(ctx).edit().putString("wx_theme", key).apply()
                    onDataChanged()
                }
                Text("Liquid: soft blur, scene shows through · Frosted: light and calm, most solid · Transparent: everything straight on the backdrop.", fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
            }
            Glass("LOCATION") {
                var gpsSync by remember { mutableStateOf(Data.prefs(ctx).getBoolean("gps_sync", true)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Always sync to current location", Modifier.weight(1f).padding(end=14.dp), fontSize = 16.sp, color = Color.White)
                    Switch(colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xFF147BCA),uncheckedTrackColor=Color(0x553D6179),uncheckedThumbColor=Color(0xFFBAD7E9)),checked = gpsSync, onCheckedChange = {
                        gpsSync = it
                        Data.prefs(ctx).edit().putBoolean("gps_sync", it).apply()
                        onGpsSync(it)
                    })
                }
                Text("Automatically switches the app to your current town or village when you travel. Turn off to stay on a chosen place.", fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
                TextButton(onClick = onLocate) { Text("◎ Locate via GPS", fontSize = 17.sp) }
            }
            Glass("CACHE & STORAGE") {
                var bg by remember{mutableStateOf(Data.prefs(ctx).getBoolean("dash_background",true))}
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Refresh saved cities in background",Modifier.weight(1f).padding(end=14.dp),color=Color.White)
                    Switch(colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xFF147BCA),uncheckedTrackColor=Color(0x553D6179),uncheckedThumbColor=Color(0xFFBAD7E9)),checked=bg,onCheckedChange={bg=it;Data.prefs(ctx).edit().putBoolean("dash_background",it).apply()})
                }
                var cacheMsg by remember { mutableStateOf("") }
                var confirmReset by remember { mutableStateOf(false) }
                fun cacheKb(): Long {
                    var bytes = 0L
                    for ((k, v) in Data.prefs(ctx).all) if (k.startsWith("cache") && v is String) bytes += v.length
                    return bytes / 1024
                }
                var kb by remember { mutableStateOf(cacheKb()) }
                Text("Weather cache: $kb KB", fontSize = 14.sp, color = Color.White.copy(alpha = .75f))
                TextButton(onClick = {
                    val e = Data.prefs(ctx).edit()
                    Data.prefs(ctx).all.keys.filter { it.startsWith("cache") }.forEach { e.remove(it) }
                    e.remove("last_batch_at").remove("om_backoff_until").remove("last_updated").apply()
                    kb = 0; cacheMsg = "Weather cache cleared — fresh forecast loading."
                    onDataChanged()
                }) { Text("🗑 Clear weather cache", fontSize = 17.sp) }
                TextButton(onClick = { confirmReset = true }) {
                    Text("⚠ Delete all data (reset)", fontSize = 17.sp, color = Color(0xFFFF9D9D)) }
                if (cacheMsg.isNotEmpty()) Text(cacheMsg, fontSize = 13.sp, color = Color(0xFFFFD5A0))
                if (confirmReset) AlertDialog(
                    onDismissRequest = { confirmReset = false },
                    title = { Text("Delete all data?") },
                    text = { Text("Saved cities, settings and cache on this phone will be deleted. Export saved cities first if you want to keep them. This cannot be undone.") },
                    confirmButton = { TextButton(onClick = {
                        Data.prefs(ctx).edit().clear().apply()
                        Data.selectedModel = "best_match"; Data.selectedTheme = "transparent"
                        confirmReset = false; kb = 0
                        cacheMsg = "All data deleted. Reopen the app for a fresh start."
                        onDataChanged()
                    }) { Text("Delete all") } },
                    dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } })
            }
            Glass("ALERTS") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Severe weather + rain/snow starting & ending notifications", Modifier.weight(1f).padding(end=14.dp), fontSize = 16.sp, color = Color.White)
                    Switch(colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xFF147BCA),uncheckedTrackColor=Color(0x553D6179),uncheckedThumbColor=Color(0xFFBAD7E9)),checked = alertsOn, onCheckedChange = { onAlerts() })
                }
                Text("Environment Canada + US National Weather Service severe alerts, plus rain/snow starting and ending with times (small ding), checked in the background about every 30 minutes and on open/refresh", fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
                var allSaved by remember { mutableStateOf(Data.prefs(ctx).getBoolean("notif_all_saved", false)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Notifications for all saved locations", Modifier.weight(1f).padding(end=14.dp), fontSize = 16.sp, color = Color.White)
                    Switch(colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xFF147BCA),uncheckedTrackColor=Color(0x553D6179),uncheckedThumbColor=Color(0xFFBAD7E9)),checked = allSaved, onCheckedChange = { allSaved = it; Data.prefs(ctx).edit().putBoolean("notif_all_saved", it).apply(); if (alertsOn) AlertWorker.runNow(ctx) })
                }
                Text(if (allSaved) "On: alerts for My Location + every saved location." else "Off (default): alerts for My Location only. Your location is updated when you open the app, so open it after a long drive.", fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
                var risks by remember{mutableStateOf(Data.prefs(ctx).getBoolean("dash_route_risks",false))}
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Route risk alerts",Modifier.weight(1f),color=Color.White)
                    Switch(colors=SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color(0xFF147BCA),uncheckedTrackColor=Color(0x553D6179),uncheckedThumbColor=Color(0xFFBAD7E9)),enabled=alertsOn,checked=risks,onCheckedChange={risks=it;Data.prefs(ctx).edit().putBoolean("dash_route_risks",it).apply()})
                }
                Text("Requires weather alerts. Checks your first four saved routes for departure now. Sends endpoints to OSRM.",fontSize=13.sp,lineHeight=18.sp,color=Color.White.copy(alpha=.75f))

                val prefs = Data.prefs(ctx)
                val lastCheck = prefs.getLong("last_bg_check", 0L)
                Text("Last background check: " + if (lastCheck > 0)
                    java.text.SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(ctx)) "MMM d, HH:mm" else "MMM d, h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(lastCheck)) +
                    " — " + (prefs.getString("last_bg_result", "") ?: "")
                    else "not yet (turn alerts on, then wait or reopen the app)",
                    fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
                var testMsg by remember { mutableStateOf("") }
                TextButton(onClick = {
                    testMsg = if (Alerts.postTest(ctx)) "Test notification sent with a small ding — check your notification shade."
                    else "Could not post: notifications (or the rain and snow category) are turned off for GlassSky in Android Settings."
                }) { Text("Send test notification (small ding)", fontSize = 16.sp) }
                if (testMsg.isNotEmpty()) {
                    Text(testMsg, fontSize = 13.sp, color = Color(0xFFFFD5A0))
                    if (!Alerts.canPost(ctx) || Alerts.channelOff(ctx, true) || Alerts.channelOff(ctx, false)) TextButton(onClick = {
                        runCatching {
                            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                        }
                    }) { Text("Open notification settings") }
                }
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
                    Text("Battery optimization can delay background alerts on some phones (especially Samsung).", fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
                    TextButton(onClick = {
                        runCatching {
                            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + ctx.packageName)))
                        }.onFailure {
                            runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                        }
                    }) { Text("Allow background alerts (battery)", fontSize = 16.sp) }
                } else {
                    Text("Battery: unrestricted — background alerts can run on time.", fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
                }
            }
            Glass("TRUCKER TOOLS") {
                TextButton(onClick = onRoute) { Text("🚛 Route & sleep-stop planner", fontSize = 17.sp) }
                TextButton(onClick = onDriving) { Text("🧭 Driving mode (GPS speed + weather)", fontSize = 17.sp) }
                TextButton(onClick = onCameras) { Text("📷 Highway cameras near you", fontSize = 17.sp) }
            }
            Glass("WIDGETS") {
                TextButton(onClick={ctx.startActivity(android.content.Intent(ctx,WidgetConfigActivity::class.java))}){Text("Widget Manager",fontSize=18.sp,color=Color(0xFFA1DAFF))}
                var widgetStyle by remember { mutableStateOf(prefsWidgetStyle(ctx)) }
                Text("Style", fontSize = 16.sp, color = Color.White)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((key, label) in listOf("scene" to "Live scene", "glass" to "Glass", "transparent" to "Clear", "solid" to "Solid")) {
                        FilterChip(selected = widgetStyle == key, onClick = { widgetStyle = key;
                            Data.prefs(ctx).edit().putString("widget_style", key).apply()
                            WeatherWidget.renderSoon(ctx)
                        }, label = { Text(label, color = Color.White) })
                    }
                }
                Text("19 widgets, from a 1×1 square to a full dashboard. Live scene shows the real sky with moving rain and snow. Long-press a widget to resize it; tap ⟳ on it to refresh.", fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
            }

            Glass("BACKUP SAVED CITIES") {
                var backupMsg by remember { mutableStateOf("") }
                var importText by remember { mutableStateOf("") }
                fun exportJson(): String {
                    val arr = JSONArray()
                    for (e in Data.dedupeSaved(savedCities)) {
                        val a = e.split("|"); if (a.size != 3) continue
                        arr.put(JSONObject().put("name", a[0])
                            .put("lat", a[1].toDoubleOrNull() ?: continue)
                            .put("lon", a[2].toDoubleOrNull() ?: continue))
                    }
                    return JSONObject().put("app", "GlassSky Weather").put("version", 1)
                        .put("cities", arr).toString(2)
                }
                fun doImport(raw: String) {
                    val entries = mutableListOf<String>()
                    val t = raw.trim()
                    runCatching {
                        val arr = when {
                            t.startsWith("{") -> JSONObject(t).optJSONArray("cities") ?: JSONArray()
                            t.startsWith("[") -> JSONArray(t)
                            else -> JSONArray()
                        }
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val name = o.optString("name").replace("|", " ").trim()
                            val lat = o.optDouble("lat", Double.NaN); val lon = o.optDouble("lon", Double.NaN)
                            if (name.isNotBlank() && !lat.isNaN() && !lon.isNaN() &&
                                lat in -90.0..90.0 && lon in -180.0..180.0)
                                entries += "$name|$lat|$lon"
                        }
                    }
                    if (entries.isEmpty()) { // plain "name|lat|lon" lines fallback
                        for (line in t.lines()) {
                            val a = line.trim().split("|")
                            if (a.size == 3 && a[1].toDoubleOrNull() != null && a[2].toDoubleOrNull() != null)
                                entries += line.trim()
                        }
                    }
                    if (entries.isEmpty()) { backupMsg = "No cities found in that file/text."; return }
                    val before = Data.dedupeSaved(savedCities).size
                    val merged = Data.dedupeSaved(savedCities + entries)
                    onImportCities(merged)
                    backupMsg = "Imported ${merged.size - before} new " +
                        (if (merged.size - before == 1) "city" else "cities") +
                        " (${merged.size} saved total, duplicates skipped)."
                }
                val saveLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/json")) { uri ->
                    if (uri != null) backupMsg = runCatching {
                        ctx.contentResolver.openOutputStream(uri)?.use {
                            it.write(exportJson().toByteArray(Charsets.UTF_8)) }
                        "Backup file saved (${Data.dedupeSaved(savedCities).size} cities)."
                    }.getOrElse { "Could not save backup file." }
                }
                val openLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) runCatching {
                        val raw = ctx.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.use { it.readText() } ?: ""
                        doImport(raw)
                    }.onFailure { backupMsg = "Could not read that file." }
                }
                Text("${Data.dedupeSaved(savedCities).size} saved cities. Export before uninstalling or switching phones, then import to restore them.",
                    fontSize = 13.sp, color = Color.White.copy(alpha = .7f))
                TextButton(onClick = { saveLauncher.launch("glasssky-cities.json") }) {
                    Text("⬇ Export saved cities (JSON file)", fontSize = 17.sp) }
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, exportJson())
                        putExtra(Intent.EXTRA_SUBJECT, "GlassSky saved cities backup") }
                    runCatching { ctx.startActivity(Intent.createChooser(send, "Share saved cities backup")) }
                }) { Text("Share backup as text", fontSize = 17.sp) }
                TextButton(onClick = { openLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) {
                    Text("⬆ Import saved cities (file)", fontSize = 17.sp) }
                OutlinedTextField(value = importText, onValueChange = { importText = it },
                    label = { Text("Or paste backup text here") }, minLines = 2, maxLines = 4,
                    modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { doImport(importText) }) {
                    Text("Import pasted text", fontSize = 17.sp) }
                if (backupMsg.isNotEmpty())
                    Text(backupMsg, fontSize = 14.sp, color = Color(0xFFFFD5A0))
            }
            Glass("SHARE") {
                TextButton(onClick = onShareCard) { Text("Share weather card image", fontSize = 17.sp) }
                TextButton(onClick = onShareText) { Text("Share forecast as text", fontSize = 17.sp) }
            }
            Glass("ABOUT") {
                Text("GlassSky Weather", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                Text("Version " + BuildConfig.VERSION_NAME, fontSize = 15.sp, color = Color.White.copy(alpha = .8f))
                Text("By BhullarP", fontSize = 15.sp, color = Color.White.copy(alpha = .8f))
                Spacer(Modifier.height(8.dp))
                Text(
                    "Free and open source (MIT). Sources: Open-Meteo forecast; Environment Canada " +
                    "observed conditions, alerts and GeoMet rain/snow radar; US National Weather Service alerts; GeoMet " +
                    "radar extrapolation, GOES satellite and weather models; OpenStreetMap contributors (maps and " +
                    "city/village search via Nominatim); Esri base maps; OSRM routing; official public " +
                    "highway camera feeds including Ontario 511 and New Brunswick 511.",
                    fontSize = 13.sp, color = Color.White.copy(alpha = .75f), lineHeight = 19.sp
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = {
                    runCatching {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Dullma999/iweather-app./blob/main/PRIVACY_POLICY.md")))
                    }
                }) { Text("Privacy policy") }
                TextButton(onClick = {
                    runCatching {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Dullma999/iweather-app.")))
                    }
                }) { Text("Source code on GitHub") }
            }
        }
      }
    }
}

fun shareForecastText(ctx: Context, place: String, temp: Int, cond: String, hi: Int, lo: Int, extra: String) {
    val text = "$place: $temp°, $cond. H:$hi° L:$lo°.$extra\n— GlassSky Weather"
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(Intent.createChooser(send, "Share forecast"))
}

// ---------- Driving mode ----------
@Composable
fun DrivingModeDialog(
    place: Place, temp: Int?, cond: String, wind: Int?, gust: Int?,
    speedUnit: String, imperial: Boolean, alerts: List<WxAlert>, alertState: AlertState, onCameras: () -> Unit = {}, onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var speedKmh by remember { mutableStateOf<Double?>(null) }
    var gpsNote by remember { mutableStateOf("Waiting for GPS…") }
    DisposableEffect(Unit) {
        val activity = ctx as? Activity
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val listener = object : LocationListener {
            override fun onLocationChanged(loc: Location) {
                if (loc.hasSpeed()) {
                    speedKmh = loc.speed * 3.6
                    gpsNote = "GPS speed"
                } else gpsNote = "GPS fix, no speed yet — start moving"
            }
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) { gpsNote = "Location is off on this phone" }
        }
        val granted = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                runCatching {
                    if (lm.isProviderEnabled(p)) lm.requestLocationUpdates(p, 1000L, 0f, listener)
                    lm.getLastKnownLocation(p)?.let { if (it.hasSpeed()) speedKmh = it.speed * 3.6 }
                }
            }
        } else gpsNote = "Location permission needed for GPS speed — grant it from the city list (Use my location)"
        onDispose {
            runCatching { lm.removeUpdates(listener) }
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    FullScreen(onDismiss) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF040B14)).systemBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(Color(0xFF101E2C))
                    .border(.7.dp, Color.White.copy(alpha = .22f), RoundedCornerShape(50))
                    .clickable { onDismiss() }, contentAlignment = Alignment.Center) {
                    Text("‹", color = Color.White, fontSize = 30.sp)
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF0E2A3D))
                    .border(1.dp, Color(0xFF35C4E8).copy(alpha = .65f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center) { Text("🚛︎", fontSize = 25.sp) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("TRUCK NAV", color = Color.White.copy(alpha = .72f), fontSize = 12.sp, letterSpacing = 1.2.sp)
                    Text("Weather Mode", color = Color.White, fontSize = 25.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
                    Text("● Active · GPS", color = Color(0xFF35C4E8), fontSize = 14.sp)
                }
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(50)).background(Color(0xFF101E2C))
                    .border(.7.dp, Color.White.copy(alpha = .22f), RoundedCornerShape(50)),
                    contentAlignment = Alignment.Center) {
                    Text("♩︎", color = Color.White, fontSize = 24.sp)
                    if (alerts.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).padding(5.dp)
                        .clip(RoundedCornerShape(50)).background(Color(0xFFE5484D))
                        .padding(horizontal = 6.dp, vertical = 1.dp)) {
                        Text("${alerts.size}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            val shown = speedKmh?.let { if (imperial) it * 0.621371 else it }
            val gustKmh = gust?.let { if (imperial) it / 0.621371 else it.toDouble() }
            // Speed dashboard card over a dark map-like gradient (preview).
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF10263D), Color(0xFF071627), Color(0xFF0B3049))))
                .border(.8.dp, Color(0xFF35C4E8).copy(alpha = .35f), RoundedCornerShape(24.dp))
                .padding(20.dp)) {
                Canvas(Modifier.matchParentSize()) {
                    val route = androidx.compose.ui.graphics.Path().apply {
                        moveTo(size.width * .58f, size.height)
                        cubicTo(size.width * .60f, size.height * .72f, size.width * .72f, size.height * .58f, size.width * .78f, size.height * .28f)
                        cubicTo(size.width * .82f, size.height * .12f, size.width * .88f, size.height * .06f, size.width * .94f, 0f)
                    }
                    drawPath(route, Color(0xFF1E9BE0).copy(alpha = .75f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(7.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    for (i in 0..7) drawLine(Color.White.copy(alpha = .07f),
                        Offset(size.width * i / 7f, 0f), Offset(size.width * (i - 1) / 7f, size.height), 1.dp.toPx())
                }
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("GPS SPEED  ⌖", Modifier.weight(1f), color = Color.White.copy(alpha = .78f),
                            fontSize = 14.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                        if (temp != null) Box(Modifier.clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = .38f))
                            .border(.6.dp, Color.White.copy(alpha = .30f), RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 5.dp)) {
                            Text("$temp°  $cond", color = Color.White, fontSize = 14.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(if (shown != null) "${shown.roundToInt()}" else "—", color = Color.White,
                            fontSize = 118.sp, lineHeight = 118.sp, fontWeight = FontWeight.Bold)
                        Text(speedUnit, color = Color(0xFF35C4E8), fontSize = 22.sp,
                            modifier = Modifier.padding(bottom = 18.dp, start = 4.dp))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        for (t in 0..10) Box(Modifier.width(2.dp).height(if (t % 5 == 0) 14.dp else 8.dp)
                            .background(Color(0xFF35C4E8).copy(alpha = .75f)))
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .14f))) {
                        Box(Modifier.fillMaxWidth(((shown ?: 0.0) / if (imperial) 85.0 else 140.0).toFloat().coerceIn(0f, 1f))
                            .height(5.dp).clip(RoundedCornerShape(50))
                            .background(Brush.horizontalGradient(listOf(Color(0xFF35C4E8), Color(0xFF7ED6A5)))))
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("PLACE", color = Color.White.copy(alpha = .62f), fontSize = 11.sp, letterSpacing = 1.sp)
                            Text(pinName(place.name).ifBlank { "My Location" }, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("WIND", color = Color.White.copy(alpha = .62f), fontSize = 11.sp, letterSpacing = 1.sp)
                            Text("${wind ?: "—"} $speedUnit", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("GUSTS", color = Color.White.copy(alpha = .62f), fontSize = 11.sp, letterSpacing = 1.sp)
                            Text("${gust ?: "—"} $speedUnit", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(gpsNote, color = Color.White.copy(alpha = .58f), fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                }
            }
            Spacer(Modifier.height(14.dp))
            // Alert banner (real alerts; otherwise condition caution / clear).
            val alertTitle = alerts.firstOrNull()?.title ?: when {
                gustKmh != null && gustKmh >= 60 -> "Strong Wind Alert"
                cond.contains("Snow", true) -> "Snow Alert"
                cond.contains("Rain", true) || cond.contains("Thunder", true) -> "Rain Alert"
                alertState == AlertState.FAILED -> "Alerts Not Checked"
                alertState == AlertState.LOADING -> "Checking Alerts…"
                alertState == AlertState.NOT_COVERED -> "No Alert Service Here"
                else -> "No Active Alerts"
            }
            val alertSub = alerts.firstOrNull()?.let { it.area + " · " + it.source } ?: when {
                gustKmh != null && gustKmh >= 60 -> "High-profile vehicle caution · gusts ${gust} $speedUnit"
                cond.contains("Snow", true) -> "Snow around ${pinName(place.name)} · drive with care"
                cond.contains("Rain", true) -> "Wet roads around ${pinName(place.name)}"
                alertState == AlertState.FAILED -> "Could not reach the alert service. Check official sources before driving."
                alertState == AlertState.LOADING -> "Contacting Environment Canada / National Weather Service"
                alertState == AlertState.NOT_COVERED -> "Official alerts are available in Canada and the US only"
                else -> "None active at ${displayCity(place.name)} (Environment Canada / NWS)"
            }
            val alertsClear = alertState == AlertState.OK
            val alertHot = alerts.isNotEmpty() || (gustKmh != null && gustKmh >= 60) || cond.contains("Snow", true)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(Brush.horizontalGradient(if (alertHot)
                    listOf(Color(0xFF6E1414), Color(0xFF3D0E18), Color(0xFF17324A))
                    else listOf(Color(0xFF123E4D), Color(0xFF0B3245))))
                .border(.8.dp, if (alertHot) Color(0xFFFF8A5C).copy(alpha = .55f) else Color.White.copy(alpha = .18f), RoundedCornerShape(20.dp))
                .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (alertHot || alertState == AlertState.FAILED) "⚠︎" else if (alertsClear) "✓" else "?", color = if (alertHot || !alertsClear) Color(0xFFFFB25C) else Color(0xFF7ED6A5), fontSize = 38.sp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(alertTitle, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(alertSub, color = Color.White.copy(alpha = .86f), fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                listOf(
                    Triple("❄︎", "${temp ?: "—"}°", cond),
                    Triple("≋︎", "${wind ?: "—"} $speedUnit", "Wind"),
                    Triple("≋︎", "${gust ?: "—"} $speedUnit", "Gusts"),
                    Triple("♩︎", "${alerts.size}", "Alerts")
                ).forEach { (icon, value, label) ->
                    Column(Modifier.weight(1f).heightIn(min = 92.dp).clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF0D1D2E)).border(.7.dp, Color.White.copy(alpha = .16f), RoundedCornerShape(18.dp))
                        .padding(11.dp)) {
                        Text(icon, color = Color(0xFF7FC4FF), fontSize = 20.sp)
                        Text(value, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(label, color = Color.White.copy(alpha = .68f), fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("ROAD CONDITIONS", Modifier.weight(1f), color = Color.White.copy(alpha = .82f),
                    fontSize = 14.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.SemiBold)
                Text("Live weather ›", color = Color.White.copy(alpha = .62f), fontSize = 13.sp)
            }
            Spacer(Modifier.height(10.dp))
            val roadRows = listOf(
                Triple("◉︎  Road Surface", cond + " around " + pinName(place.name).ifBlank { "you" },
                    if (cond.contains("Snow", true) || cond.contains("Rain", true)) "CAUTION" else "NORMAL"),
                Triple("≋︎  Crosswind", "Wind ${wind ?: "—"} $speedUnit · gusts ${gust ?: "—"} $speedUnit",
                    if (gustKmh != null && gustKmh >= 60) "STRONG" else "MODERATE"),
                Triple("♩︎  Alerts", if (alerts.isEmpty()) "No active alerts nearby" else alerts.first().area,
                    if (alerts.isEmpty()) "CLEAR" else "ACTIVE")
            )
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF0D1D2E))
                .border(.7.dp, Color.White.copy(alpha = .16f), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp)) {
                roadRows.forEachIndexed { i, (title, sub, pill) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text(sub, color = Color.White.copy(alpha = .68f), fontSize = 13.sp)
                        }
                        Box(Modifier.clip(RoundedCornerShape(50))
                            .background(when (pill) { "STRONG", "ACTIVE" -> Color(0xFF5A2A12); "CAUTION" -> Color(0xFF123E5A); else -> Color(0xFF123E33) })
                            .padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Text("● $pill", color = when (pill) { "STRONG", "ACTIVE" -> Color(0xFFFFB25C); "CAUTION" -> Color(0xFF7FC4FF); else -> Color(0xFF7ED6A5) },
                                fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (i < roadRows.lastIndex) HorizontalDivider(color = Color.White.copy(alpha = .10f))
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("HIGHWAY CAMERA", Modifier.weight(1f), color = Color.White.copy(alpha = .82f),
                    fontSize = 14.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.SemiBold)
                Text("● LIVE", color = Color(0xFFFF6B6B), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(22.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF274B63), Color(0xFF0B1E30), Color(0xFF071627))))
                .border(.8.dp, Color.White.copy(alpha = .20f), RoundedCornerShape(22.dp))
                .clickable { onCameras() }.padding(16.dp)) {
                Canvas(Modifier.matchParentSize()) {
                    val road = androidx.compose.ui.graphics.Path().apply {
                        moveTo(size.width * .38f, size.height); lineTo(size.width * .47f, size.height * .42f)
                        lineTo(size.width * .53f, size.height * .42f); lineTo(size.width * .64f, size.height); close()
                    }
                    drawPath(road, Color.White.copy(alpha = .16f))
                    for (i in 0..4) drawLine(Color.White.copy(alpha = .55f),
                        Offset(size.width * .505f, size.height * (.48f + i * .12f)),
                        Offset(size.width * .505f, size.height * (.54f + i * .12f)), 3.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
                }
                Box(Modifier.align(Alignment.TopStart).clip(RoundedCornerShape(8.dp)).background(Color(0xFFE5484D))
                    .padding(horizontal = 9.dp, vertical = 4.dp)) {
                    Text("● LIVE", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.align(Alignment.BottomStart)) {
                    Text("📷  Highway cameras near me", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("Tap to open live official cameras", color = Color.White.copy(alpha = .78f), fontSize = 14.sp)
                }
                Text("⤢", color = Color.White, fontSize = 24.sp, modifier = Modifier.align(Alignment.TopEnd))
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF0D1D2E))
                .border(.7.dp, Color.White.copy(alpha = .16f), RoundedCornerShape(20.dp))
                .padding(horizontal = 10.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(Triple("▦︎", "Map", false), Triple("☁︎", "Weather", true),
                    Triple("≋︎", "Conditions", false), Triple("📷︎", "Camera", false), Triple("⋯", "More", false)
                ).forEach { (icon, label, active) ->
                    Column(Modifier.width(64.dp).clickable { if (label == "Camera") onCameras() else if (label == "More") onDismiss() },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.clip(RoundedCornerShape(50))
                            .background(if (active) Color(0xFF123E5A) else Color.Transparent)
                            .border(.6.dp, if (active) Color(0xFF35C4E8).copy(alpha = .6f) else Color.Transparent, RoundedCornerShape(50))
                            .padding(horizontal = 16.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                            Text(icon, color = if (active) Color(0xFF35C4E8) else Color.White.copy(alpha = .72f), fontSize = 20.sp, lineHeight = 22.sp)
                        }
                        Text(label, color = if (active) Color(0xFF35C4E8) else Color.White.copy(alpha = .72f), fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("Screen stays awake in driving mode. Live traffic is not shown: no free keyless traffic feed is available, so traffic is not guessed.",
                color = Color.White.copy(alpha = .52f), fontSize = 12.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(20.dp))
        }
    }
}

// ---------- Extra cards: black ice, insights, precip graph, sun ----------
private fun hourIdx(h: JSONObject, c: JSONObject): Int {
    val times = h.optJSONArray("time") ?: return 0
    val now = c.optString("time").take(13)
    return (0 until times.length()).firstOrNull { times.optString(it).take(13) == now } ?: 0
}
private fun hVal(h: JSONObject, key: String, i: Int): Double =
    h.optJSONArray(key)?.optDouble(i, Double.NaN) ?: Double.NaN
private fun toC(v: Double, imperial: Boolean) = if (imperial) (v - 32) * 5 / 9 else v

@Composable
fun PrecipitationTile(c: JSONObject, h: JSONObject, imperial: Boolean) {
    val idx = hourIdx(h, c)
    val times = h.optJSONArray("time")
    val clock24=android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    fun timeLabel(i:Int):String {
        val raw=times?.optString(i)?.takeLast(5)?:""
        return if(clock24)raw else runCatching{java.time.LocalTime.parse(raw).format(java.time.format.DateTimeFormatter.ofPattern("h a"))}.getOrDefault(raw)
    }
    // Precipitation totals graph (next 24 h)
    val hours = (idx until min(idx + 24, times?.length() ?: 0)).toList()
    if (hours.isNotEmpty()) {
        val precipVals = hours.map { hVal(h, "precipitation", it).let { v -> if (v.isNaN()) 0.0 else v } }
        val rainVals = hours.map { hVal(h, "rain", it).let { v -> if (v.isNaN()) 0.0 else v } }
        val snowVals = hours.map { hVal(h, "snowfall", it).let { v -> if (v.isNaN()) 0.0 else v } }
        val maxV = max(precipVals.maxOrNull() ?: 0.0, snowVals.maxOrNull() ?: 0.0)
        InfoTile("PRECIPITATION · NEXT 24 HOURS", if(maxV<=0.0)"None forecast" else listOfNotNull(
            (rainVals.maxOrNull() ?: 0.0).takeIf{it>0.05}?.let{"Rain peak ${Units.precipMm(it,imperial)}/h"},
            (snowVals.maxOrNull() ?: 0.0).takeIf{it>0.05}?.let{"Snow peak ${Units.snowCm(it,imperial)}/h"}
        ).joinToString(" · ").ifBlank{"Peak ${Units.precipMm(maxV,imperial)}/h"}, defaultExpanded = true) {
            val firstWet=hours.indexOfFirst{hVal(h,"precipitation",it)>0.0||hVal(h,"snowfall",it)>0.0}
            if(firstWet>=0){
                val wet=hours.drop(firstWet).takeWhile{hVal(h,"precipitation",it)>0.0||hVal(h,"snowfall",it)>0.0}
                val kind=if(wet.all{hVal(h,"snowfall",it)>0.0&&hVal(h,"rain",it)==0.0})"Snow" else "Precipitation"
                val end=hours.getOrNull(firstWet+wet.size)
                Text(kind+" · "+(if(firstWet==0)"now" else timeLabel(wet.first()))+(if(end!=null&&hVal(h,"precipitation",end)==0.0)" to about "+timeLabel(end) else ""),fontSize=16.sp)
            }
            if (maxV <= 0.0) {
                Text("No precipitation forecast in the next 24 hours.", fontSize = 16.sp)
            } else {
                Text("Rain mm/h (blue) · Snow cm/h (dark/light)", fontSize = 13.sp, color = LocalWx.current.dim)
                Spacer(Modifier.height(8.dp))
                val wx = LocalWx.current
                Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                    val n = hours.size
                    val slot = size.width / n
                    val base = size.height - 4f
                    drawLine(wx.dim.copy(alpha = .5f), Offset(0f, base), Offset(size.width, base), 1.5f)
                    for (i in hours.indices) {
                        val x = i * slot + slot * 0.18f
                        val w = slot * 0.64f
                        val ph = (rainVals[i] / maxV).toFloat() * (size.height - 14f)
                        if (ph > 0f) drawRect(Color(0xFF1E7FD9), Offset(x, base - ph), Size(w, ph))
                        val sh = (snowVals[i] / maxV).toFloat() * (size.height - 14f)
                        if (sh > 0f) drawRect(wx.fg.copy(alpha = .85f), Offset(x + w * 0.25f, base - sh), Size(w * 0.5f, sh))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (k in listOf(0, 6, 12, 18, 23)) {
                        if (k < hours.size) Text(timeLabel(hours[k]), fontSize = 12.sp, color = LocalWx.current.dim)
                    }
                }
                val totalRain = rainVals.sum(); val totalSnow = snowVals.sum()
                Text(
                    "Totals: rain ${Units.precipMm(totalRain,imperial)}" +
                        if (totalSnow > 0) " · snow ${Units.snowCm(totalSnow,imperial)}" else "",
                    fontSize = 15.sp
                )
            }
        }
    }

}

@Composable
fun QueueCards(
    place: Place, c: JSONObject, h: JSONObject?, d: JSONObject?, air: JSONObject?,
    imperial: Boolean, speedUnit: String, todayIdx: Int,
    onCameras: () -> Unit, onDriving: () -> Unit
) {
    if (h == null) return
    val idx = hourIdx(h, c)
    val temp = c.optDouble("temperature_2m")
    val tempC = toC(temp, imperial)
    val dew = hVal(h, "dew_point_2m", idx)
    val dewC = if (dew.isNaN()) Double.NaN else toC(dew, imperial)

    // Black ice / road frost (estimate from real forecast values)
    var precipRecent = 0.0
    for (i in max(0, idx - 6) until min(idx + 4, h.optJSONArray("time")?.length() ?: 0)) {
        val p = hVal(h, "precipitation", i); if (!p.isNaN()) precipRecent += p
    }
    val spread = if (dewC.isNaN()) 99.0 else tempC - dewC
    val iceRisk = when {
        tempC in -4.0..2.0 && spread <= 2.5 && precipRecent > 0.2 -> 2
        tempC <= 3.0 && spread <= 3.0 && precipRecent > 0.05 -> 1
        tempC in -2.0..1.0 && spread <= 1.5 -> 1
        else -> 0
    }
    InfoTile("BLACK ICE", when(iceRisk){2->"⚠ Risk HIGH";1->"⚠ Risk possible";else->"Risk low"}) {
        Text(
            when (iceRisk) {
                2 -> "⚠ Black ice risk: HIGH — near-freezing, moist air and recent precipitation. Bridges and shaded spots freeze first."
                1 -> "⚠ Black ice / road frost possible — temperature near freezing with moist air."
                else -> "Black ice risk: low right now."
            },
            fontSize = 16.sp, lineHeight = 22.sp,
            color = if (iceRisk > 0) LocalWx.current.warn else LocalWx.current.fg
        )
        Text("Estimate from forecast temperature, dew point and precipitation — always judge the road yourself.", fontSize = 12.sp, color = LocalWx.current.dim)
    }

    // Sun + golden hour
    if (d != null) {
        val sunrise = d.optJSONArray("sunrise")?.optString(todayIdx)?.takeLast(5) ?: ""
        val sunset = d.optJSONArray("sunset")?.optString(todayIdx)?.takeLast(5) ?: ""
        fun mins(s: String): Int? {
            val p = s.split(":"); if (p.size != 2) return null
            return (p[0].toIntOrNull() ?: return null) * 60 + (p[1].toIntOrNull() ?: return null)
        }
        fun fmt(m: Int) = "%d:%02d".format((m / 60) % 24, m % 60)
        val sr = mins(sunrise); val ss = mins(sunset)
        if (sr != null && ss != null) {
            InfoTile("SUN · GOLDEN HOUR", "Sunrise $sunrise · Sunset $sunset") {
                Text("Sunrise $sunrise · Sunset $sunset", fontSize = 18.sp)
                Text("Day length ${(ss - sr) / 60} h ${(ss - sr) % 60} min", fontSize = 15.sp, color = LocalWx.current.dim)
                Text(
                    "Golden hour approx. ${fmt(sr)}–${fmt(sr + 60)} and ${fmt(ss - 60)}–${fmt(ss)}",
                    fontSize = 15.sp, color = LocalWx.current.warn
                )
            }
        }
    }

    // Entry cards
    Glass("HIGHWAY CAMERAS", onClick = onCameras, modifier = Modifier.fillMaxWidth(.485f)) {
        Text("📷 Live cameras near ${displayCity(place.name)}", fontSize = 15.sp)
    }
    Glass("DRIVING MODE", onClick = onDriving, modifier = Modifier.fillMaxWidth(.485f)) {
        Text("🧭 GPS speed + alerts", fontSize = 15.sp)
    }
}

// ---------- Highway cameras (official public feeds) ----------
data class Cam(val name: String, val lat: Double, val lon: Double, val imageUrl: String, val source: String, val videoUrl: String = "")

fun distKm(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
    val dLat = Math.toRadians(bLat - aLat); val dLon = Math.toRadians(bLon - aLon)
    val s = sin(dLat / 2).pow(2) + cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLon / 2).pow(2)
    return 6371.0 * 2 * asin(sqrt(s))
}

@Composable
fun CamerasDialog(place: Place, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Data.prefs(ctx) }
    var onKey by remember { mutableStateOf(prefs.getString("key_511on", "") ?: "") }
    var nbKey by remember { mutableStateOf(prefs.getString("key_511nb", "") ?: "") }
    var showKeys by remember { mutableStateOf(false) }
    var cams by remember { mutableStateOf<List<Cam>?>(null) }
    var error by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var target by remember { mutableStateOf(place) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var mapMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Cam?>(null) }
    var fitTick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val effOnKey = BuildConfig.ON511_KEY.ifBlank { onKey.trim() }
    val effNbKey = BuildConfig.NB511_KEY.ifBlank { nbKey.trim() }
    val hasKey = effOnKey.isNotBlank() || effNbKey.isNotBlank()
    LaunchedEffect(target, refresh) {
        cams = null; error = ""; selected = null
        try {
            cams = withContext(Dispatchers.IO) { fetchCameras(ctx, target, effOnKey, effNbKey) }
        } catch (e: Exception) {
            error = "Could not load cameras: ${e.message}."
            cams = emptyList()
        }
    }
    FullScreen(onDismiss) {
      androidx.compose.runtime.CompositionLocalProvider(LocalWx provides wxThemeFor(3,false), androidx.compose.material3.LocalContentColor provides Color.White) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF141B33)).systemBarsPadding()
                .verticalScroll(rememberScrollState()).padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("📷 Highway cameras", Modifier.weight(1f), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { refresh++ }) { Text("↻ Refresh") }
                TextButton(onClick = onDismiss) { Text("Done") }
            }
            Text(
                "Nearest official public highway cameras to ${displayCity(target.name)}. " +
                "Where a feed publishes real video it plays live; Ontario 511 publishes stills only, " +
                "so those auto-refresh every few seconds (labelled live-refresh, not fake video). Tap an image for full-screen live view.",
                color = Color.White.copy(alpha = .75f), fontSize = 13.sp, lineHeight = 19.sp
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, label = { Text("Search city or road area") },
                    placeholder = { Text("e.g. Moncton, Kingston, Hwy 401") }, singleLine = true,
                    modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (query.isNotBlank()) { searching = true
                        scope.launch { results = withContext(Dispatchers.IO) {
                            runCatching { Data.search(query.trim()) }.getOrDefault(emptyList()) }
                            searching = false } }
                }) { Text(if (searching) "…" else "Search") }
            }
            if (target != place) TextButton(onClick = { target = place; results = emptyList(); query = ""; fitTick++ }) {
                Text("📍 Near me — cameras near ${displayCity(place.name)}") }
            for (r in results) {
                TextButton(onClick = { target = r; results = emptyList(); fitTick++ }, modifier = Modifier.fillMaxWidth()) {
                    Text("📷 ${r.name}", Modifier.fillMaxWidth()) }
            }
            Row {
                FilterChip(selected = !mapMode, onClick = { mapMode = false }, label = { Text("List") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = mapMode, onClick = { mapMode = true }, label = { Text("🗺 Map — tap a pin") })
            }
            Spacer(Modifier.height(8.dp))
            if (!hasKey) {
                Glass("COVERAGE") {
                    Text(
                        "Free public cameras load automatically where authorities publish them " +
                        "without a key: Toronto, British Columbia (DriveBC), California (Caltrans) " +
                        "and London, UK (TfL). Ontario 511 and New Brunswick 511 highway cameras " +
                        "are included in the app when the developer key is built in. No fake images, " +
                        "ever: if no public feed covers your area, this list stays empty.",
                        fontSize = 15.sp, lineHeight = 22.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://511on.ca"))) }
                    }) { Text("Ontario 511 — get a free key") }
                    TextButton(onClick = {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://511.gnb.ca"))) }
                    }) { Text("New Brunswick 511 — get a free key") }
                }
            }
            TextButton(onClick = { showKeys = !showKeys }) {
                Text(if (showKeys) "Hide 511 keys" else if (hasKey) "511 keys saved — tap to change" else "Paste 511 key(s)")
            }
            if (showKeys) {
                OutlinedTextField(onKey, { onKey = it }, label = { Text("Ontario 511 key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(nbKey, { nbKey = it }, label = { Text("New Brunswick 511 key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Button(onClick = {
                    prefs.edit().putString("key_511on", onKey.trim()).putString("key_511nb", nbKey.trim()).apply()
                    showKeys = false; refresh++
                }, modifier = Modifier.fillMaxWidth()) { Text("Save keys and load cameras") }
                Spacer(Modifier.height(12.dp))
            }
            val list = cams
            if (mapMode) {
                CamMap(target, (list ?: emptyList()).take(80), refresh, fitTick,
                    onSelect = { selected = it },
                    onCentre = { clat, clon ->
                        if (distKm(target.lat, target.lon, clat, clon) > 10.0)
                            target = Place("Map area", clat, clon)
                    })
                Spacer(Modifier.height(10.dp))
                if (list == null) Text("Loading cameras around map centre…", color = Color.White, fontSize = 14.sp)
                val sel = selected
                if (sel != null) {
                    Glass("${sel.source} · ${Units.distKm(distKm(target.lat, target.lon, sel.lat, sel.lon), Units.imperial(ctx)).uppercase()} AWAY") {
                        Text(sel.name, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(8.dp))
                        CamLive(sel, refresh, liveSeconds = 4)
                    }
                } else if (list != null && list.isNotEmpty()) {
                    Text("Tap a blue pin on the exact road to see that camera live. Drag the map anywhere — cameras reload around the map centre.",
                        color = Color.White.copy(alpha = .75f), fontSize = 14.sp)
                } else if (list != null) {
                    Text("No public cameras around this map centre yet. Drag elsewhere or search a city.",
                        color = Color.White, fontSize = 15.sp, lineHeight = 22.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text("Sources: City of Toronto Open Data · DriveBC · Caltrans · TfL · Ontario 511 · New Brunswick 511.",
                    color = Color.White.copy(alpha = .6f), fontSize = 12.sp, lineHeight = 17.sp)
            } else if (list == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Loading public camera feeds…", color = Color.White)
                }
            } else if (list.isEmpty()) {
                Text(
                    if (error.isNotEmpty()) error
                    else "No public cameras near here yet. Feeds cover Ontario/NB 511, Toronto, BC, California and London UK where published.",
                    color = Color.White, fontSize = 16.sp, lineHeight = 23.sp
                )
            } else {
                val favs = prefs.getStringSet("cam_favs", emptySet())!!.toMutableSet()
                val sortedList = list.sortedByDescending { cam -> favs.any { it.split("|").getOrNull(3) == cam.imageUrl } }
                for (cam in sortedList.take(30)) {
                    val favEntry = "${cam.name}|${cam.lat}|${cam.lon}|${cam.imageUrl}|${cam.source}"
                    var isFav by remember(cam.imageUrl) { mutableStateOf(favs.any { it.split("|").getOrNull(3) == cam.imageUrl }) }
                    Glass("${cam.source} · ${Units.distKm(distKm(target.lat, target.lon, cam.lat, cam.lon), Units.imperial(ctx)).uppercase()} AWAY") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(cam.name, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            TextButton(onClick = {
                                val now = Data.prefs(ctx).getStringSet("cam_favs", emptySet())!!.toMutableSet()
                                if (isFav) now.removeAll { it.split("|").getOrNull(3) == cam.imageUrl } else now.add(favEntry)
                                Data.prefs(ctx).edit().putStringSet("cam_favs", now).apply()
                                isFav = !isFav
                            }) { Text(if (isFav) "★" else "☆", fontSize = 22.sp) }
                        }
                        Spacer(Modifier.height(8.dp))
                        CamLive(cam, refresh, liveSeconds = 15)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Sources: City of Toronto Open Data · DriveBC (BC Ministry of Transportation) · " +
                    "Caltrans · Transport for London (TfL) · Ontario 511 · New Brunswick 511.",
                    color = Color.White.copy(alpha = .6f), fontSize = 12.sp, lineHeight = 17.sp
                )
            }
        }
      }
    }
}

@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CamMap(target: Place, cams: List<Cam>, refresh: Int, fitTick: Int, onSelect: (Cam) -> Unit, onCentre: (Double, Double) -> Unit) {
    val json = remember(cams, refresh) {
        val arr = JSONArray()
        for (c in cams) arr.put(JSONObject().put("name", c.name).put("lat", c.lat)
            .put("lon", c.lon).put("img", c.imageUrl).put("source", c.source).put("video", c.videoUrl))
        arr.toString()
    }
    val camsNow by rememberUpdatedState(cams)
    val selectNow by rememberUpdatedState(onSelect)
    val centreNow by rememberUpdatedState(onCentre)
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = false
                settings.textZoom = 100
                settings.allowFileAccess = true
                settings.userAgentString = "GlassSkyWeather/" + BuildConfig.VERSION_NAME + " (+https://github.com/Dullma999/iweather-app.)"
                addJavascriptInterface(object {
                    @JavascriptInterface fun onCam(i: Int) {
                        camsNow.getOrNull(i)?.let { c ->
                            android.os.Handler(android.os.Looper.getMainLooper()).post { selectNow(c) }
                        }
                    }
                    @JavascriptInterface fun onCentre(clat: Double, clon: Double) {
                        android.os.Handler(android.os.Looper.getMainLooper()).post { centreNow(clat, clon) }
                    }
                }, "Android")
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        val pending = view.getTag(0x7f0c0001) as? String
                        if (pending != null) view.evaluateJavascript(pending, null)
                    }
                }
                setOnTouchListener { v, _ -> v.parent?.requestDisallowInterceptTouchEvent(true); false }
                setBackgroundColor(0xFF10141C.toInt())
                layoutParams = android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            }
        },
        update = { view ->
            val fit = (view.getTag(0x7f0c0002) as? Int) != fitTick
            val script = "window.setCams && window.setCams($json,${target.lat},${target.lon},$fit)"
            view.setTag(0x7f0c0001, script)
            if (view.tag == null) {
                view.tag = "loaded"
                view.setTag(0x7f0c0002, fitTick)
                view.loadUrl("file:///android_asset/cameras.html?lat=${target.lat}&lon=${target.lon}")
            } else if (view.getTag(0x7f0c0003) != script) {
                view.setTag(0x7f0c0002, fitTick)
                view.evaluateJavascript(script, null)
            }
            view.setTag(0x7f0c0003, script)
        },
        modifier = Modifier.fillMaxWidth().height(440.dp).clip(RoundedCornerShape(16.dp))
    )
}

@Composable
private fun CamLive(cam: Cam, refresh: Int, liveSeconds: Int) {
    var full by remember(cam.imageUrl) { mutableStateOf(false) }
    Column {
        Text(
            if (cam.videoUrl.isNotBlank()) "\u25b6 LIVE VIDEO \u00b7 ${cam.source}"
            else "\u25cf LIVE-REFRESH \u00b7 still updates every few seconds \u00b7 ${cam.source}",
            color = Color(0xFF7ED6A5), fontSize = 12.sp, fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { full = true }) {
            CamMedia(cam, refresh, liveSeconds, 190)
        }
    }
    if (full) Dialog(onDismissRequest = { full = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(cam.name, Modifier.weight(1f), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { full = false }) { Text("Done") }
            }
            Text(
                if (cam.videoUrl.isNotBlank()) "\u25b6 LIVE VIDEO \u00b7 ${cam.source}"
                else "\u25cf LIVE-REFRESH \u00b7 ${cam.source} publishes stills; refreshing every 3 seconds",
                color = Color(0xFF7ED6A5), fontSize = 13.sp
            )
            Spacer(Modifier.height(10.dp))
            CamMedia(cam, refresh, 3, 420)
        }
    }
}

@Composable
private fun CamMedia(cam: Cam, refresh: Int, liveSeconds: Int, heightDp: Int) {
    if (cam.videoUrl.isNotBlank()) {
        // Real published stream (e.g. Caltrans HLS, TfL MP4): play it.
        AndroidView(
            factory = { ctx ->
                android.widget.VideoView(ctx).apply {
                    setVideoURI(Uri.parse(cam.videoUrl))
                    setOnPreparedListener { mp -> mp.isLooping = true; mp.setVolume(0f, 0f); start() }
                    setOnErrorListener { _, _, _ -> true }
                }
            },
            modifier = Modifier.fillMaxWidth().height(heightDp.dp).background(Color.Black)
        )
        return
    }
    var bmp by remember(cam.imageUrl) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var stamp by remember(cam.imageUrl) { mutableStateOf("") }
    LaunchedEffect(cam.imageUrl, refresh, liveSeconds) {
        while (true) {
            val fresh = withContext(Dispatchers.IO) {
                runCatching {
                    val u = cam.imageUrl + (if (cam.imageUrl.contains("?")) "&" else "?") +
                        "ts=" + (System.currentTimeMillis() / 1000)
                    val conn = URL(u).openConnection()
                    conn.connectTimeout = 12000; conn.readTimeout = 12000
                    conn.setRequestProperty("User-Agent", "GlassSkyWeather/" + BuildConfig.VERSION_NAME)
                    conn.getInputStream().use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            if (fresh != null) {
                bmp = fresh
                stamp = java.text.SimpleDateFormat("h:mm:ss a", java.util.Locale.ENGLISH)
                    .format(java.util.Date())
            }
            kotlinx.coroutines.delay(liveSeconds * 1000L)
        }
    }
    val b = bmp
    if (b != null) {
        Box {
            Image(
                b.asImageBitmap(), contentDescription = "Highway camera image",
                Modifier.fillMaxWidth().height(heightDp.dp),
                contentScale = ContentScale.Crop
            )
            if (stamp.isNotEmpty()) Text(
                stamp, color = Color.White, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.BottomEnd)
                    .background(Color.Black.copy(alpha = .55f)).padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    } else {
        Box(
            Modifier.fillMaxWidth().height(90.dp).background(Color.White.copy(alpha = .08f)),
            contentAlignment = Alignment.Center
        ) { Text("Loading live image\u2026", color = Color.White.copy(alpha = .7f), fontSize = 14.sp) }
    }
}

// Camera feeds: keyless official public feeds (Toronto, DriveBC, Caltrans,
// TfL) merged nearest-first with Ontario/NB 511. 511 keys are built into
// the app (BuildConfig from CI secrets) so users never enter a key; a
// user-pasted key in Settings is only a fallback. The 511 camera list is
// cached on-device for 30 minutes to respect the shared 10 calls/60s limit.
fun fetchCameras(ctx: android.content.Context, place: Place, onKey: String, nbKey: String): List<Cam> {
    val out = mutableListOf<Cam>()
    fun load511(cacheName: String, url: String, source: String) {
        val prefs = Data.prefs(ctx)
        val file = java.io.File(ctx.filesDir, cacheName)
        val age = System.currentTimeMillis() - prefs.getLong(cacheName + "_ts", 0L)
        val text = if (file.exists() && age in 0 until 30 * 60 * 1000L) file.readText()
        else Data.getText(url).also {
            runCatching { file.writeText(it) }
            prefs.edit().putLong(cacheName + "_ts", System.currentTimeMillis()).apply()
        }
        val arr = if (text.trimStart().startsWith("[")) org.json.JSONArray(text)
                  else org.json.JSONArray().put(org.json.JSONObject(text))
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lat = o.optDouble("Latitude", Double.NaN)
            val lon = o.optDouble("Longitude", Double.NaN)
            if (lat.isNaN() || lon.isNaN()) continue
            val name = o.optString("Name").ifBlank { o.optString("RoadwayName").ifBlank { "Highway camera" } }
            val views = o.optJSONArray("Views")
            var img = ""; var video = ""
            fun scan(obj: JSONObject?) {
                if (obj == null) return
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next(); val v = obj.optString(k)
                    if (!v.startsWith("http")) continue
                    val lk = k.lowercase()
                    if (v.contains(".mp4") || v.contains(".m3u8") ||
                        lk.contains("video") || lk.contains("stream")) {
                        if (video.isBlank()) video = v
                    } else if (img.isBlank() && (lk == "url" || lk.contains("image"))) img = v
                }
            }
            for (v in 0 until (views?.length() ?: 0)) scan(views!!.optJSONObject(v))
            scan(o)
            if (img.isNotBlank() || video.isNotBlank())
                out += Cam(name, lat, lon, img, source, video)
        }
    }
    if (onKey.isNotBlank()) runCatching { load511("cam511_on.json", "https://511on.ca/api/v2/get/cameras?key=$onKey&format=json", "Ontario 511") }
    if (nbKey.isNotBlank()) runCatching { load511("cam511_nb.json", "https://511.gnb.ca/api/v2/get/cameras?key=$nbKey&format=json", "New Brunswick 511") }
    // Keyless official public feeds, region-gated so we don't download the
    // whole world on every open. Each verified live 2026-12-18.
    // Toronto (City of Toronto Open Data, 336 cameras)
    if (distKm(place.lat, place.lon, 43.70, -79.40) < 250) runCatching {
        val feats = Data.get("https://ckan0.cf.opendata.inter.prod-toronto.ca/dataset/a3309088-5fd4-4d34-8297-77c8301840ac/resource/4a568300-c7f8-496d-b150-dff6f5dc6d4f/download/traffic-camera-list-4326.geojson").optJSONArray("features")
        for (i in 0 until (feats?.length() ?: 0)) {
            val f = feats!!.optJSONObject(i) ?: continue
            val props = f.optJSONObject("properties") ?: continue
            val img = props.optString("IMAGEURL"); if (img.isBlank()) continue
            val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates")?.optJSONArray(0) ?: continue
            val name = listOf(props.optString("MAINROAD"), props.optString("CROSSROAD")).filter { it.isNotBlank() }.joinToString(" at ")
            out += Cam(name.ifBlank { "Toronto traffic camera" }, coords.optDouble(1), coords.optDouble(0), img, "Toronto Open Data")
        }
    }
    // British Columbia (DriveBC, ~1,073 cameras)
    if (place.lat in 47.0..61.0 && place.lon in -141.0..-113.0) runCatching {
        val arr = Data.getArray("https://www.drivebc.ca/api/webcams/?format=json")
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (!o.optBoolean("is_on", true)) continue
            val coords = o.optJSONObject("location")?.optJSONArray("coordinates") ?: continue
            val img = o.optJSONObject("links")?.optString("imageDisplay") ?: ""
            if (img.isBlank()) continue
            val full = if (img.startsWith("http")) img else "https://www.drivebc.ca$img"
            out += Cam(o.optString("name").ifBlank { "DriveBC camera" }, coords.optDouble(1), coords.optDouble(0), full.substringBefore("?"), "DriveBC")
        }
    }
    // California (Caltrans CCTV, 12 districts)
    if (place.lat in 31.0..43.0 && place.lon in -126.0..-113.0) {
        for (d in 1..12) runCatching {
            val data = Data.get("https://cwwp2.dot.ca.gov/data/d$d/cctv/cctvStatusD${d.toString().padStart(2, '0')}.json").optJSONArray("data")
            for (i in 0 until (data?.length() ?: 0)) {
                val c = data!!.optJSONObject(i)?.optJSONObject("cctv") ?: continue
                if (c.optString("inService") != "true") continue
                val loc = c.optJSONObject("location") ?: continue
                val img = c.optJSONObject("imageData")?.optJSONObject("static")?.optString("currentImageURL") ?: ""
                val video = c.optJSONObject("imageData")?.optString("streamingVideoURL") ?: ""
                if (img.isBlank() && video.isBlank()) continue
                out += Cam(loc.optString("locationName").ifBlank { "Caltrans camera" },
                    loc.optString("latitude").toDoubleOrNull() ?: continue,
                    loc.optString("longitude").toDoubleOrNull() ?: continue, img, "Caltrans", video)
            }
        }
    }
    // London, UK (TfL JamCams, 889 cameras)
    if (distKm(place.lat, place.lon, 51.51, -0.13) < 250) runCatching {
        val arr = Data.getArray("https://api.tfl.gov.uk/Place/Type/JamCam")
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val props = o.optJSONArray("additionalProperties")
            var img = ""; var video = ""; var available = true
            for (j in 0 until (props?.length() ?: 0)) {
                val pr = props!!.optJSONObject(j) ?: continue
                if (pr.optString("key") == "imageUrl") img = pr.optString("value")
                if (pr.optString("key") == "videoUrl") video = pr.optString("value")
                if (pr.optString("key") == "available") available = pr.optString("value") == "true"
            }
            if ((img.isBlank() && video.isBlank()) || !available) continue
            out += Cam(o.optString("commonName").ifBlank { "TfL JamCam" }, o.optDouble("lat"), o.optDouble("lon"), img, "TfL London", video)
        }
    }
    return out.filter { it.lat != 0.0 || it.lon != 0.0 }
        .sortedBy { distKm(place.lat, place.lon, it.lat, it.lon) }
}

