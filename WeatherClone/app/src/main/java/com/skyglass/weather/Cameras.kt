package com.skyglass.weather

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.JavascriptInterface
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class Cam(val name: String, val lat: Double, val lon: Double, val imageUrl: String, val source: String, val videoUrl: String = "") {
    val video get() = videoUrl.isNotBlank()
    fun km(p: Place) = distKm(p.lat, p.lon, lat, lon)
}

object Cams {
    private val lists = HashMap<String, Pair<Long, List<Cam>>>()
    /** Cameras within 250 km, nearest first. A list is used again for ten minutes. */
    fun near(c: Context, p: Place): List<Cam> {
        val key = Data.placeKey(p)
        synchronized(lists) { lists[key]?.takeIf { System.currentTimeMillis() - it.first < 600000L }?.let { return it.second } }
        return fetchCameras(c, p).also { synchronized(lists) { if (lists.size > 6) lists.clear(); lists[key] = System.currentTimeMillis() to it } }
    }
    fun forget() = synchronized(lists) { lists.clear() }

    // Saved as "name|lat|lon|picture|source".
    private fun entries(c: Context) = Data.prefs(c).getStringSet("cam_favs", emptySet())!!
    fun starred(c: Context): List<Cam> = entries(c).sorted().mapNotNull { e -> val a = e.split("|"); if (a.size < 5) null else Cam(a[0], a[1].toDoubleOrNull() ?: return@mapNotNull null, a[2].toDoubleOrNull() ?: return@mapNotNull null, a[3], a[4]) }
    fun isStarred(c: Context, cam: Cam) = entries(c).any { it.split("|").getOrNull(3) == cam.imageUrl }
    fun star(c: Context, cam: Cam, on: Boolean) {
        val others = entries(c).filter { it.split("|").getOrNull(3) != cam.imageUrl }.toSet()
        Data.prefs(c).edit().putStringSet("cam_favs", if (on) others + "${cam.name.replace("|", " ")}|${cam.lat}|${cam.lon}|${cam.imageUrl}|${cam.source}" else others).apply()
    }
    val hasKeys get() = BuildConfig.ON511_KEY.isNotBlank() && BuildConfig.NB511_KEY.isNotBlank()
}

/** The newest picture of a camera, asked for again every [every] seconds while the app is on screen. The Boolean says that the last try failed. */
@Composable
private fun newest(cam: Cam, every: Int): Pair<CamFrames.Shot?, Boolean> {
    val c = LocalContext.current; var shot by remember(cam.imageUrl) { mutableStateOf<CamFrames.Shot?>(null) }; var failed by remember(cam.imageUrl) { mutableStateOf(false) }
    LaunchedEffect(cam.imageUrl) {
        while (cam.imageUrl.isNotBlank()) {
            if (c.onScreen()) withContext(Dispatchers.IO) { runCatching { CamFrames.fetch(c, cam.imageUrl) }.getOrNull() }.let { failed = it == null; if (it != null) shot = it }
            delay(every * 1000L)
        }
    }
    return shot to failed
}
private fun ago(at: Long) = ((System.currentTimeMillis() - at) / 60000).toInt().let { if (it < 1) "just now" else if (it < 60) "$it min ago" else "${it / 60} h ago" }
private fun clock(c: Context, at: Long): String = android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(at))

@Composable
private fun Tag(text: String, modifier: Modifier = Modifier, color: Color = Color.Black.copy(alpha = .66f)) = Text(text, modifier.background(color, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
@Composable
private fun Picture(b: Bitmap?, failed: Boolean, modifier: Modifier, whole: Boolean = false) =
    if (b != null) Image(b.asImageBitmap(), null, modifier, contentScale = if (whole) ContentScale.Fit else ContentScale.Crop)
    else Box(modifier.background(Color.White.copy(alpha = .07f)), contentAlignment = Alignment.Center) { Text(if (failed) "No picture right now" else "Loading picture…", color = Ink.soft) }

/** A camera picture with its age and a Replay button. Used in the list and on the Drive page. */
@Composable
fun CamView(cam: Cam, onOpen: (replay: Boolean) -> Unit) {
    val (shot, failed) = newest(cam, 60)
    Box(Modifier.fillMaxWidth().height(172.dp).clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Open camera", role = Role.Button) { onOpen(false) }.semantics { contentDescription = "Camera " + cam.name }) {
        Picture(shot?.picture, failed, Modifier.fillMaxSize())
        Tag(if (cam.video) (if (".mp4" in cam.videoUrl) "RECENT VIDEO" else "LIVE VIDEO") else if (shot != null) "PICTURE · " + ago(shot.at) else "PICTURE", Modifier.align(Alignment.TopStart).padding(9.dp))
        Row(Modifier.align(Alignment.BottomEnd).padding(9.dp).clip(RoundedCornerShape(24.dp)).background(Ink.accent).clickable(role = Role.Button) { onOpen(!cam.video) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Sign.play, null, Modifier.size(19.dp), tint = Ink.onAccent); Text(if (cam.video) "Play" else "Replay", Modifier.padding(start = 5.dp), fontWeight = FontWeight.Bold, color = Ink.onAccent)
        }
    }
}

@Composable
private fun CamCard(cam: Cam, from: Place, onOpen: (Boolean) -> Unit) {
    val c = LocalContext.current; var starred by remember(cam.imageUrl) { mutableStateOf(Cams.isStarred(c, cam)) }
    Panel(pad = 12) {
        CamView(cam, onOpen)
        Row(Modifier.padding(top = 8.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(cam.name, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold); Text("${Units.distance(cam.km(from), Units.imperial(c))} · ${cam.source}", color = Ink.soft) }
            if (cam.imageUrl.isNotBlank()) Box(Modifier.size(48.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button) { starred = !starred; Cams.star(c, cam, starred) }.semantics { contentDescription = if (starred) "Remove star" else "Star this camera" }, contentAlignment = Alignment.Center) {
                Icon(if (starred) Sign.starred else Sign.star, null, Modifier.size(28.dp), tint = Ink.warn)
            }
        }
    }
}

/** One below the other, or in pairs on a wide screen. */
@Composable
private fun CamCards(list: List<Cam>, from: Place, onOpen: (Cam, Boolean) -> Unit) {
    val n = if (isWide()) 2 else 1
    for (some in list.chunked(n)) key(some.first().imageUrl, some.first().videoUrl) { Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        for (cam in some) Box(Modifier.weight(1f)) { key(cam.imageUrl, cam.videoUrl) { CamCard(cam, from) { onOpen(cam, it) } } }
        if (some.size < n) Spacer(Modifier.weight(1f))
    } }
}

@Composable
fun Cameras(home: Place, onClose: () -> Unit) {
    val c = LocalContext.current; var tab by remember { mutableIntStateOf(0) }; var place by remember { mutableStateOf(home) }; var fit by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<Pair<Cam, Boolean>?>(null) }; var search by remember { mutableStateOf(false) }; var keys by remember { mutableStateOf(false) }; var again by remember { mutableIntStateOf(0) }
    val result = loaded(place, again) { Cams.near(c, place) }; val list = result?.getOrNull()
    // While new cameras load after moving the map, the old pins stay.
    var pins by remember { mutableStateOf(emptyList<Cam>()) }; LaunchedEffect(list) { if (list != null) pins = list.take(80) }
    val body: @Composable ColumnScope.() -> Unit = {
        Chips(listOf(if (place == home) "Near me" else "Near " + displayCity(place.name), "Starred", "Map"), tab, Modifier.padding(bottom = 12.dp)) { if (it == 0 && tab == 0 && place != home) { place = home; fit++ }; tab = it }
        if (tab == 1) {
            val stars = Cams.starred(c)
            if (stars.isEmpty()) Panel { Text("Tap the star on a camera to keep it here. The app then also saves its pictures in the background, so there is more to replay.") }
            CamCards(stars, home) { cam, replay -> open = cam to replay }
        } else if (tab == 0) {
            if (result == null) Panel { Text("Loading cameras…") }
            else if (list == null) { Panel { Text(result.exceptionOrNull()?.message ?: "The cameras could not be loaded.") }; WideButton("Try again", Modifier.fillMaxWidth()) { again++ } }
            else if (list.isEmpty()) Panel { Text("There are no public cameras near ${displayCity(place.name)}. The app has Ontario, New Brunswick, Toronto, British Columbia, California and London (UK).") }
            else {
                var shown by remember(place) { mutableIntStateOf(8) }
                CamCards(list.take(shown), place) { cam, replay -> open = cam to replay }
                if (list.size > shown) WideButton("Show more cameras", Modifier.fillMaxWidth()) { shown += 8 }
            }
            if (!Cams.hasKeys) WideButton("Add a 511 key", Modifier.fillMaxWidth().padding(top = 10.dp)) { keys = true }
        }
    }
    val find: @Composable RowScope.() -> Unit = { RoundButton(Sign.search, "Search a place") { search = true } }
    if (tab < 2) Page("Cameras", onClose, wide = true, trailing = find, content = body)
    else FullScreen(onClose) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Column(Modifier.padding(horizontal = 16.dp)) { PageBar("Cameras", onClose, find); body() }
            val camsNow by rememberUpdatedState(pins)
            val bridge = remember { object {
                @JavascriptInterface fun onCam(i: Int) = onMain { camsNow.getOrNull(i)?.let { open = it to false } }
                @JavascriptInterface fun onCentre(lat: Double, lon: Double) = onMain { if (distKm(place.lat, place.lon, lat, lon) > 10) place = Place("the map", lat, lon) }
            } }
            val json = remember(pins) { JSONArray(pins.map { JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon) }).toString() }
            // Zooms to the cameras once for each place that was searched, never after the map was moved by hand.
            var fitted by remember { mutableIntStateOf(-1) }
            val script = remember(json, fit) { ("setCams($json,${place.lat},${place.lon},${fitted != fit && pins.isNotEmpty()})").also { if (pins.isNotEmpty()) fitted = fit } }
            WebMap(remember { "cameras.html?lat=${place.lat}&lon=${place.lon}" }, script, Modifier.weight(1f).fillMaxWidth(), bridge)
            Text(if (result == null) "Loading cameras…" else if (list.isNullOrEmpty()) "No public cameras around here" else "Tap a blue dot to see the road", Modifier.padding(14.dp), color = Ink.soft)
        }
    }
    if (search) PlaceSearch("Find cameras", onPick = { place = it; fit++; search = false; if (tab == 1) tab = 0 }) { search = false }
    if (keys) Keys({ keys = false }) { keys = false; Cams.forget(); again++ }
    open?.let { (cam, replay) -> CamPage(cam, replay) { open = null } }
}

@Composable
private fun Keys(onClose: () -> Unit, onSaved: () -> Unit) {
    val p = Data.prefs(LocalContext.current); var on by remember { mutableStateOf(p.getString("key_511on", null).orEmpty()) }; var nb by remember { mutableStateOf(p.getString("key_511nb", null).orEmpty()) }
    Page("511 keys", onClose) {
        Panel { Text("This copy of the app has no key for the highway cameras. You can get a free one at 511on.ca and 511.gnb.ca and enter it here.") }
        Field(on, { on = it }, "Ontario 511 key"); Field(nb, { nb = it }, "New Brunswick 511 key")
        WideButton("Save", Modifier.fillMaxWidth(), main = true) { p.edit().putString("key_511on", on.trim()).putString("key_511nb", nb.trim()).apply(); onSaved() }
    }
}

/** One camera: its newest picture or video, and the pictures saved during the day as a replay. */
@Composable
fun CamPage(cam: Cam, replay: Boolean, onClose: () -> Unit) {
    val c = LocalContext.current; val (shot, failed) = newest(cam, 10)
    var saved by remember { mutableStateOf(emptyList<Pair<Long, File>>()) }
    LaunchedEffect(shot) { saved = withContext(Dispatchers.IO) { CamFrames.list(c, cam.imageUrl) } }
    var playing by remember { mutableStateOf(replay) }; var at by remember { mutableIntStateOf(-1) } // -1 is the newest picture
    var frame by remember { mutableStateOf<Bitmap?>(null) }; var broken by remember { mutableStateOf(false) }
    LaunchedEffect(at, saved.size) { frame = if (at < 0) null else saved.getOrNull(at)?.let { withContext(Dispatchers.IO) { CamFrames.load(it.second) } } ?: frame }
    LaunchedEffect(playing, saved.size > 1) {
        if (playing && saved.size > 1) { if (at < 0) at = 0; while (true) { delay(if (at >= saved.lastIndex) 1200 else 380); at = if (at >= saved.lastIndex) 0 else at + 1 } }
    }
    Page(cam.name, onClose) {
        if (cam.video && !broken) {
            Player(cam.videoUrl) { broken = true }
            Text(if (".mp4" in cam.videoUrl) "A short video, replaced every few minutes." else "Live video.", Modifier.padding(vertical = 10.dp), color = Ink.soft)
        } else {
            if (broken) Text("The video is not available right now.", Modifier.padding(bottom = 8.dp), color = Ink.warn)
            val old = at in saved.indices
            Box { Picture(if (old) frame ?: shot?.picture else shot?.picture, failed, Modifier.fillMaxWidth().heightIn(min = 210.dp).clip(RoundedCornerShape(16.dp)), whole = true)
                Tag(if (old) "REPLAY · " + clock(c, saved[at].first) else "PICTURE" + (shot?.let { " · " + ago(it.at) } ?: ""), Modifier.align(Alignment.TopStart).padding(10.dp), if (old) Color(0xFFB26A00) else Color.Black.copy(alpha = .66f)) }
        }
        if (cam.imageUrl.isNotBlank()) {
            if (saved.size > 1) {
                Slider((if (at in saved.indices) at else saved.size).toFloat(), { playing = false; at = it.toInt().let { i -> if (i >= saved.size) -1 else i } }, Modifier.padding(top = 10.dp).semantics { contentDescription = "Time of the picture" }, valueRange = 0f..saved.size.toFloat(), colors = SliderDefaults.colors(thumbColor = Color.White))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(clock(c, saved.first().first), color = Ink.soft); Text("Now", color = Ink.soft) }
                RoundButton(if (playing) Sign.pause else Sign.play, if (playing) "Pause the replay" else "Play the replay", Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 18.dp), 72, true) { playing = !playing; if (!playing) at = -1 }
            } else Text("The replay starts once this camera has sent a second picture.", Modifier.padding(vertical = 14.dp), color = Ink.soft)
            Panel { Fact("Newest picture", shot?.let { clock(c, it.at) } ?: "—"); Fact("Saved, last 24 hours", if (saved.size == 1) "1 picture" else "${saved.size} pictures"); Fact("Source", cam.source, last = true) }
            if (!cam.video) { var starred by remember { mutableStateOf(Cams.isStarred(c, cam)) }
                WideButton(if (starred) "Starred" else "Star this camera", Modifier.fillMaxWidth(), if (starred) Sign.starred else Sign.star) { starred = !starred; Cams.star(c, cam, starred) }
                Text("${cam.source} publishes pictures, not video. Star this camera to keep saving pictures in the background.", Modifier.padding(horizontal = 6.dp, vertical = 14.dp), color = Ink.soft) }
        }
    }
}

@Composable
private fun Player(url: String, onBroken: () -> Unit) {
    var ready by remember { mutableStateOf(false) }; val broken by rememberUpdatedState(onBroken)
    LaunchedEffect(Unit) { delay(25000); if (!ready) broken() }
    Box(contentAlignment = Alignment.Center) {
        AndroidView({ c -> VideoView(c).apply {
            setOnPreparedListener { ready = true; it.isLooping = true; it.setVolume(0f, 0f); start() }; setOnErrorListener { _, _, _ -> broken(); true }; setVideoURI(Uri.parse(url))
        } }, Modifier.fillMaxWidth().height(230.dp).background(Color.Black), onRelease = { it.stopPlayback() })
        if (!ready) Text("Loading video…")
    }
}

/**
 * Official public camera feeds, nearest first. The 511 keys are built into the app; without them a person can add their own.
 * The 511 list stays on the phone for 30 minutes, because all users share one limit.
 */
private fun fetchCameras(c: Context, place: Place): List<Cam> {
    val onKey = BuildConfig.ON511_KEY.ifBlank { Data.prefs(c).getString("key_511on", null).orEmpty() }; val nbKey = BuildConfig.NB511_KEY.ifBlank { Data.prefs(c).getString("key_511nb", null).orEmpty() }
    val out = mutableListOf<Cam>()
    var failures = 0
    fun feed(load: () -> Unit) { runCatching(load).onFailure { failures++ } }
    fun load511(cacheName: String, url: String, source: String) {
        val prefs = Data.prefs(c)
        val file = File(c.filesDir, cacheName)
        val age = System.currentTimeMillis() - prefs.getLong(cacheName + "_ts", 0L)
        val saved = if (file.exists() && age in 0 until 30 * 60 * 1000L) runCatching { JSONArray(file.readText()) }.getOrNull() else null
        // Anything but a list is an error message: never keep it as the camera list.
        val arr = saved ?: Web.text(url).let { text ->
            JSONArray(text).also {
                runCatching { file.writeText(text) }
                prefs.edit().putLong(cacheName + "_ts", System.currentTimeMillis()).apply()
            }
        }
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
    if (onKey.isNotBlank()) feed { load511("cam511_on.json", "https://511on.ca/api/v2/get/cameras?key=$onKey&format=json", "Ontario 511") }
    if (nbKey.isNotBlank()) feed { load511("cam511_nb.json", "https://511.gnb.ca/api/v2/get/cameras?key=$nbKey&format=json", "New Brunswick 511") }
    // The other feeds need no key. Only the ones near the place are asked.
    // Toronto (City of Toronto Open Data, 336 cameras)
    if (distKm(place.lat, place.lon, 43.70, -79.40) < 250) feed {
        val feats = Web.json("https://ckan0.cf.opendata.inter.prod-toronto.ca/dataset/a3309088-5fd4-4d34-8297-77c8301840ac/resource/4a568300-c7f8-496d-b150-dff6f5dc6d4f/download/traffic-camera-list-4326.geojson").optJSONArray("features")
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
    if (place.lat in 47.0..61.0 && place.lon in -141.0..-113.0) feed {
        val arr = Web.list("https://www.drivebc.ca/api/webcams/?format=json")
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
        for (d in 1..12) feed {
            val data = Web.json("https://cwwp2.dot.ca.gov/data/d$d/cctv/cctvStatusD${d.toString().padStart(2, '0')}.json").optJSONArray("data")
            for (i in 0 until (data?.length() ?: 0)) {
                val cam = data!!.optJSONObject(i)?.optJSONObject("cctv") ?: continue
                if (cam.optString("inService") != "true") continue
                val loc = cam.optJSONObject("location") ?: continue
                val img = cam.optJSONObject("imageData")?.optJSONObject("static")?.optString("currentImageURL") ?: ""
                val video = cam.optJSONObject("imageData")?.optString("streamingVideoURL") ?: ""
                if (img.isBlank() && video.isBlank()) continue
                out += Cam(loc.optString("locationName").ifBlank { "Caltrans camera" },
                    loc.optString("latitude").toDoubleOrNull() ?: continue,
                    loc.optString("longitude").toDoubleOrNull() ?: continue, img, "Caltrans", video)
            }
        }
    }
    // London, UK (TfL JamCams, 889 cameras)
    if (distKm(place.lat, place.lon, 51.51, -0.13) < 250) feed {
        val arr = Web.list("https://api.tfl.gov.uk/Place/Type/JamCam")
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
    // "Near" means near: a camera hundreds of kilometres away is no help.
    val near = out.filter { (it.lat != 0.0 || it.lon != 0.0) && distKm(place.lat, place.lon, it.lat, it.lon) <= 250.0 }
    if (near.isEmpty() && failures > 0) throw IOException("Could not reach the camera service. Check your connection.")
    return near.sortedBy { distKm(place.lat, place.lon, it.lat, it.lon) }
}
