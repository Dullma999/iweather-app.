package com.skyglass.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** What GPS says while the Drive page is open. */
private class Gps {
    var kmh by mutableStateOf<Double?>(null); var note by mutableStateOf("Waiting for GPS…"); var spot by mutableStateOf<Place?>(null)
    /** Direction of travel in degrees, only known while moving. */
    var heading by mutableStateOf<Float?>(null)
    private var at = 0L
    fun take(l: Location) {
        if (l.hasSpeed()) { kmh = l.speed * 3.6; at = SystemClock.elapsedRealtime(); note = "" } else if (kmh == null) note = "Speed appears once you move"
        if (l.hasBearing() && l.speed > 3) heading = l.bearing
        val old = spot; if (old == null || distKm(old.lat, old.lon, l.latitude, l.longitude) > 2) spot = Place("", l.latitude, l.longitude)
    }
    /** Without a new reading for 10 seconds the old speed is no longer true. */
    fun check() { if (kmh != null && SystemClock.elapsedRealtime() - at > 10000) { kmh = null; note = "Waiting for GPS…" } }
}
private fun allowed(c: Context) = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION).any { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

@SuppressLint("MissingPermission")
@Composable
private fun rememberGps(granted: Boolean): Gps {
    val c = LocalContext.current; val gps = remember { Gps() }
    DisposableEffect(granted) {
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val listener = object : LocationListener {
            override fun onLocationChanged(l: Location) = gps.take(l)
            // Android 8 and 9 call this one and stop the app if it is missing.
            @Deprecated("Only called before Android 10")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) { gps.note = "Waiting for GPS…" }
            override fun onProviderDisabled(provider: String) { if (provider == LocationManager.GPS_PROVIDER) gps.note = "Location is off on this phone" }
        }
        // Also when switched off now, so it starts as soon as it is switched on.
        if (granted) for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) runCatching { lm.requestLocationUpdates(p, 1000L, 0f, listener) }
        onDispose { lm.removeUpdates(listener) }
    }
    LaunchedEffect(Unit) { while (true) { delay(2000); gps.check() } }
    return gps
}

@Composable
fun Drive(w: Weather, go: (Int) -> Unit, onCameras: () -> Unit, onCamera: (Cam, Boolean) -> Unit, onRoute: () -> Unit) {
    val c = LocalContext.current; var granted by remember { mutableStateOf(allowed(c)) }; val gps = rememberGps(granted)
    DisposableEffect(Unit) {
        val window = c.activity()?.window; window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = allowed(c)
        // Android stops asking after two refusals. Its settings page is then the only way.
        if (!granted && c.activity()?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) == false)
            runCatching { c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + c.packageName))) }
    }
    val road = remember(w) { Road(w) }; val city = displayCity(w.place.name)
    val check = loaded(w.place, w.ms / 900000) { Alerts.fetchFor(listOf(w.place)) }?.getOrNull()
    Page("Driving", onClose = { go(0) }, tab = 3, go = go, wide = true, trailing = { RoundButton(Sign.close, "Close") { go(0) } }) {
        Columns({
        val speed = gps.kmh?.let { if (w.imperial) it * .621371 else it }
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
            Text(speed?.roundToInt()?.toString() ?: "– –", color = if (speed == null) Ink.soft else Color.White, fontSize = if (speed == null) 72.sp else 124.sp, lineHeight = 126.sp, letterSpacing = (-4).sp, fontWeight = FontWeight.Bold)
            Text(w.speed, Modifier.padding(start = 10.dp, bottom = 22.dp), fontSize = 25.sp, color = Ink.accent)
        }
        if (!granted) WideButton("Allow location to see your speed", Modifier.fillMaxWidth().padding(bottom = 10.dp), Sign.pin, main = true) { ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
        else if (gps.note.isNotEmpty()) Text(gps.note, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp), color = Ink.soft)

        val official = check?.alerts?.firstOrNull { !it.nearby }; val own = ownWarning(w, check?.alerts.orEmpty())
        if (official != null) Notice(official.title, alertLine(w, official), alertColor(official))
        if (own != null) Notice(own.first, "Around $city · " + own.second.replaceFirstChar { it.lowercase() }, Ink.amber)
        if (official == null && own == null) when (check?.state) {
            null -> Panel { Text("Checking for weather warnings…") }
            AlertState.OK -> Panel { Text("No weather warnings", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink.good); Text("Around $city", color = Ink.soft) }
            AlertState.NOT_COVERED -> Panel { Text("No official warnings here", fontSize = 18.sp, fontWeight = FontWeight.Bold); Text("They are available in Canada and the US only.", color = Ink.soft) }
            else -> Notice("Warnings could not be checked", "Look at official sources before you drive", Color(0xFF2F4A6B))
        }
        Panel { Cells {
            Cell("Road", if (road.ice == 0) road.word.ifEmpty { "—" } else if (road.ice == 1) "Ice possible" else "Ice likely", color = if (road.ice > 0) road.iceColor else road.color, big = true)
            val heading = gps.heading; val from = w.windFrom; val gust = w.gust
            // Only the part of the wind that pushes from the side.
            if (heading != null && from != null && gust != null) Cell("Crosswind", "${(gust * abs(sin(Math.toRadians(from - heading)))).roundToInt()} ${w.speed}", big = true) else Cell("Gusts", gust?.let { "$it ${w.speed}" } ?: "—", big = true)
            Cell("Outside", deg(w.temp), big = true)
        } }
        }) {
        val here = gps.spot ?: w.place; val area = remember(Data.placeKey(here).replace(Regex("\\d(?=,|$)"), "")) { here }
        val cams = loaded(area) { Cams.near(c, area) }
        // The nearest camera in the direction of travel, or simply the nearest one.
        val cam = cams?.getOrNull()?.filter { it.km(here) < 80 }?.let { l -> gps.heading?.let { h -> l.firstOrNull { x -> val b = FloatArray(2); Location.distanceBetween(here.lat, here.lon, x.lat, x.lon, b); abs(((b[1] - h + 540) % 360) - 180) < 50 && b[0] > 300 } } ?: l.minByOrNull { it.km(here) } }
        Panel(if (gps.heading != null) "Road ahead · cameras" else "Nearest camera", action = "All", onAction = onCameras) {
            if (cam != null) { key(cam.imageUrl, cam.videoUrl) { CamView(cam) { onCamera(cam, it) } }; Text("${cam.name} · ${Units.distance(cam.km(here), w.imperial)}", Modifier.padding(top = 8.dp)) }
            else Text(if (cams == null) "Looking for a camera…" else if (cams.isFailure) "The cameras could not be loaded." else "No public camera nearby.", color = Ink.soft)
        }
        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WideButton("Radar", Modifier.weight(1f), Sign.radar) { go(1) }; WideButton("Plan route", Modifier.weight(1f), Sign.route, onClick = onRoute)
        }
        Stops(w)
        Text("The screen stays on while this page is open.", Modifier.padding(horizontal = 6.dp), fontSize = 14.sp, color = Ink.soft)
        }
    }
}

/** The driver's own rest and fuel stops, with the coming 12 hours there. */
@Composable
private fun Stops(w: Weather) {
    val c = LocalContext.current; val p = Data.prefs(c); var stops by remember { mutableStateOf(p.getString("saved_stops", null).orEmpty().lines().mapNotNull { Data.parseEntry(it) }) }
    fun keep(l: List<Place>) { stops = l; p.edit().putString("saved_stops", l.joinToString("\n") { Data.entry(it) }).apply() }
    val ready = loaded(stops, w.imperial) { stops.filter { Data.cacheAge(c, it) > 3600000L }.let { if (it.isNotEmpty()) Data.refresh(c, it, w.imperial) } }
    OpenPanel("Rest and fuel stops", if (stops.isEmpty()) "" else "${stops.size} saved", "stops") {
        if (stops.isEmpty()) Text("Save places where you stop, to see the next 12 hours there.", Modifier.padding(bottom = 10.dp), color = Ink.soft)
        for (s in stops) {
            val x = remember(s, ready) { Weather.of(c, s) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(displayCity(s.name) + "  " + deg(x.temp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(if (x.hour < 0) (if (ready == null) "Loading…" else "No forecast") else "Low ${deg((0..12).mapNotNull { x.h("temperature_2m", it) }.minOrNull()?.roundToInt())} · snow ${Units.snow(x.sum("snowfall", 12) ?: 0.0)} · gusts ${(0..12).mapNotNull { x.h("wind_gusts_10m", it) }.maxOrNull().shown(" " + x.speed)}", color = Ink.soft)
                }
                RoundButton(Sign.close, "Remove ${displayCity(s.name)}") { keep(stops - s) }
            }
            Divide()
        }
        val here = displayCity(w.place.name)
        if (stops.none { Data.samePlace(it, w.place) }) WideButton("Save $here", Modifier.fillMaxWidth().padding(top = 10.dp), Sign.plus) { keep(stops + Place(pinName(w.place.name).ifBlank { here }, w.place.lat, w.place.lon)) }
    }
}
