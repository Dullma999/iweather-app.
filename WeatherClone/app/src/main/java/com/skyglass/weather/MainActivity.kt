package com.skyglass.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color.TRANSPARENT
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    // ---------- Where the phone is ----------
    private var gps by mutableStateOf<Place?>(null)
    private var gpsNote by mutableStateOf("")
    /** The question about location was answered, or was not needed. Only then may the app ask about notifications. */
    private var answered by mutableStateOf(false)
    private var fix = 0
    private var search: CancellationSignal? = null
    /** Which questions this phone was already asked. Kept out of the backup, because a new phone has to be asked again. */
    private val asked by lazy { getSharedPreferences("asked", 0) }
    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> answered = true; asked.edit().putBoolean("location", true).apply(); if (r.values.any { it }) locate() else gpsNote = "Location is not allowed" }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { AlertWorker.runNow(this) }
    private fun mayLocate() = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun found(lat: Double, lon: Double) {
        gpsNote = ""
        if (gps?.let { pinName(it.name).isNotEmpty() && abs(it.lat - lat) < .01 && abs(it.lon - lon) < .01 } == true) return
        val version = ++fix
        gps = Data.named(this, Place("My Location", lat, lon))
        thread {
            // Android's own service works on most phones, the others need no account.
            @Suppress("DEPRECATION") val a = runCatching { Geocoder(this, Locale.ENGLISH).getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull()
            val town = (a?.locality ?: a?.subAdminArea ?: a?.adminArea).orEmpty().ifBlank { Web.townAt(lat, lon) }
            if (town.isNotBlank()) runOnUiThread { if (version == fix) { Data.prefs(this).edit().putString("gps_city", Data.entry(Place(town, lat, lon))).apply(); gps = Place("My Location ($town)", lat, lon) } }
        }
    }
    @SuppressLint("MissingPermission")
    private fun locate() {
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager; val on = lm.getProviders(true)
            val last = on.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.filter { System.currentTimeMillis() - it.time in 0..300000L }.maxByOrNull { it.time }
            if (last != null && gps == null) found(last.latitude, last.longitude)
            val exact = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val provider = listOfNotNull(LocationManager.GPS_PROVIDER.takeIf { exact }, LocationManager.NETWORK_PROVIDER).firstOrNull { it in on } ?: run { gpsNote = "Location is off on this phone"; return }
            search?.cancel(); val token = CancellationSignal(); search = token
            LocationManagerCompat.getCurrentLocation(lm, provider, token, ContextCompat.getMainExecutor(this)) { l ->
                if (token !== search || isDestroyed) return@getCurrentLocation
                if (l != null && (last == null || l.time >= last.time || l.accuracy < last.accuracy)) found(l.latitude, l.longitude) else if (last == null) gpsNote = "Your location was not found"
            }
        } catch (e: Exception) { gpsNote = "Your location was not found" }
    }
    private fun requestGps() = if (mayLocate()) locate() else askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    fun requestNotifications() { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) else AlertWorker.runNow(this) }

    // ---------- Opened by a widget, a notification or a shortcut ----------
    private var wanted by mutableStateOf<Intent?>(null)
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); wanted = intent }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) wanted = intent
        enableEdgeToEdge(SystemBarStyle.dark(TRANSPARENT), SystemBarStyle.dark(TRANSPARENT))
        window.decorView.post { AlertWorker.schedule(this); if (Data.prefs(this).getBoolean("alerts_on", false) || AlertWorker.rainOn(this)) AlertWorker.runNow(this) }
        setContent { GlassTheme { App() } }
    }
    override fun onDestroy() { search?.cancel(); fix++; super.onDestroy() }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun App() {
        val c = this; val prefs = remember { Data.prefs(c) }; val scope = rememberCoroutineScope()
        var saved by remember { mutableStateOf(Data.cities(c)) }; var follow by remember { mutableStateOf(prefs.getBoolean("gps_sync", true)) }; var imperial by remember { mutableStateOf(Units.imperial(c)) }
        var place by remember { mutableStateOf((if (follow) Data.gpsPlace(c) else null) ?: Data.place(c)) }
        // The person picked another city: a late GPS fix must not pull them off it. [seek] is set when they asked for their location.
        var picked by remember { mutableStateOf(false) }; var seek by remember { mutableStateOf(false) }
        var tab by remember { mutableIntStateOf(0) }; var detail by remember { mutableStateOf<Detail?>(null) }; var adding by remember { mutableStateOf(false) }; var listing by remember { mutableStateOf(false) }
        var cameras by remember { mutableStateOf(false) }; var camera by remember { mutableStateOf<Pair<Cam, Boolean>?>(null) }; var route by remember { mutableStateOf(false) }
        val scroll = rememberScrollState(); var mode by remember { mutableIntStateOf(0) }

        val here = if (isGpsPlace(place.name)) place else gps ?: remember(place) { Data.gpsPlace(c) }
        val cities = remember(saved, place, here) {
            val seen = mutableListOf<Place>()
            (listOfNotNull(here) + saved.mapNotNull { Data.parseEntry(it) } + place).filter { p -> if (seen.any { Data.samePlace(it, p) }) false else { seen += p; true } }
        }
        fun keep(l: List<String>) { saved = Data.tidy(l); Data.saveCities(c, saved) }
        fun show(p: Place) { if (p != place) { place = p; Data.save(c, p) } }
        /** Opens a city. A search result has slightly different coordinates than the page that is already there, so that page is used. */
        fun open(p: Place) { picked = !isGpsPlace(p.name); seek = false; show(if (isGpsPlace(p.name)) p else cities.firstOrNull { Data.samePlace(it, p) } ?: p); detail = null; listing = false; tab = 0 }
        fun add(p: Place) { val old = saved.indexOfFirst { e -> Data.parseEntry(e)?.let { Data.samePlace(it, p) } == true }; keep(if (old >= 0) saved.toMutableList().also { it[old] = Data.entry(p) } else saved + Data.entry(p)) }
        /** Shows the last known location at once, then the new one. */
        fun myPlace() { picked = false; here?.let { show(it) }; seek = true; listing = false; tab = 0; requestGps() }
        LaunchedEffect(gps) { if (follow && !picked || seek) gps?.let { show(it); seek = false } }
        LaunchedEffect(Unit) {
            // Someone who just installed the app sees the weather where they are, not a fixed city.
            if (!prefs.contains("name") && saved.isEmpty() || follow && !mayLocate() && !asked.getBoolean("location", false)) requestGps() else { answered = true; if (follow && mayLocate()) locate() }
        }
        LaunchedEffect(wanted) {
            val i = wanted ?: return@LaunchedEffect; wanted = null; val id = i.getIntExtra("widgetId", -1)
            (Data.parseEntry(i.getStringExtra("city")) ?: if (id >= 0) WeatherWidget.cityFor(c, id) else null)?.let { open(it) }
            when (i.getStringExtra("open")) { "cameras" -> cameras = true; "driving" -> tab = 3; "radar" -> tab = 1 }
            for (k in listOf("city", "widgetId", "open")) intent.removeExtra(k)
        }

        // ---------- Loading ----------
        // Counts minutes while the app is open, and one more each time it comes back to the front.
        var tick by remember { mutableIntStateOf(0) }; var version by remember { mutableIntStateOf(0) }; var refresh by remember { mutableIntStateOf(0) }; var handled by remember { mutableIntStateOf(0) }
        var refreshing by remember { mutableStateOf(false) }; var problem by remember(place) { mutableStateOf("") }
        DisposableEffect(Unit) { val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }; lifecycle.addObserver(o); onDispose { lifecycle.removeObserver(o) } }
        LaunchedEffect(Unit) { while (true) { delay(60000); tick++; if (tick % 5 == 0 && follow && !picked && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && mayLocate()) locate() } }
        // One request for every city whose forecast is older than 15 minutes, the city on screen first. A swipe then needs no network.
        LaunchedEffect(cities.map { Data.key(it) }, refresh, imperial, tick) {
            val byHand = refresh != handled; handled = refresh; refreshing = byHand; val now = System.currentTimeMillis()
            val old = withContext(Dispatchers.IO) { cities.sortedBy { if (it == place) 0 else 1 }.filter { byHand || Data.cacheAge(c, it) > 900000L } }; val have = Data.cached(c, place) != null
            // After "too many requests" the app waits, unless there is nothing to show. A pull right after another one only shows the ring for a moment.
            if (old.isEmpty() || have && (now < prefs.getLong("om_backoff_until", 0L) || byHand && now - prefs.getLong("last_batch_at", 0L) < 60000L && Data.cacheAge(c, place) < 1800000L)) { delay(800); refreshing = false; return@LaunchedEffect }
            try {
                for (some in old.chunked(20)) { withTimeoutOrNull(25000) { withContext(Dispatchers.IO) { Data.refresh(c, some, imperial) } } ?: throw IOException("timeout"); version++ }
                prefs.edit().putLong("last_batch_at", System.currentTimeMillis()).remove("om_backoff_until").apply(); problem = ""
                WeatherWidget.schedule(c); WeatherWidget.renderSoon(c)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                val busy = e.message?.contains("429") == true; if (busy) prefs.edit().putLong("om_backoff_until", System.currentTimeMillis() + 900000L).apply()
                problem = if (busy) "The weather service is busy" else "Could not refresh. Check your connection."
            } finally { refreshing = false }
        }
        val blocked = remember(tick) { Alerts.blocked(c) }
        var measured by remember { mutableIntStateOf(0) }
        val w = remember(place, version, imperial, tick, measured) { Weather.of(c, Data.named(c, place)) }
        // Station, warnings, next hour and air quality are asked for every 15 minutes.
        val quarter = remember(tick) { System.currentTimeMillis() / 900000 }; val target = place
        var source by remember(target) { mutableStateOf<String?>(null) }; var air by remember(target) { mutableStateOf(Data.savedAir(c, target)) }; var next by remember(target) { mutableStateOf<NextHour?>(null) }
        var check by remember(target) { mutableStateOf(AlertCheck(emptyList(), AlertState.LOADING)) }
        suspend fun <T> quietly(load: () -> T): T? = try { withContext(Dispatchers.IO) { load() } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        LaunchedEffect(target, refresh, quarter) { delay(1500); quietly { Data.air(c, target) }?.let { air = it } }
        LaunchedEffect(target, refresh, quarter, w.ready) {
            if (!w.ready) return@LaunchedEffect
            delay(1200); val code = w.h("weather_code")?.toInt() ?: w.code; val t = w.h("temperature_2m")?.let(w::celsius)
            // After a failure the last reading stays. It runs out by itself after an hour.
            try { val o = withContext(Dispatchers.IO) { ObservedWx.fetch(target, code, t) }; Data.saveObserved(c, target, o); source = o?.source; measured++ } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
        LaunchedEffect(target, refresh, quarter) {
            delay(500); val named = Data.named(c, target); val new = quietly { Alerts.fetchFor(listOf(named)) } ?: AlertCheck(emptyList(), AlertState.FAILED)
            // A failed check never takes away warnings that are already on screen.
            check = if (new.state == AlertState.FAILED) AlertCheck((new.alerts + check.alerts).distinctBy { it.id }, new.state) else new
            Data.saveWarning(c, target, new); if (prefs.getBoolean("alerts_on", false)) for (a in new.alerts) if (!a.nearby) Alerts.post(c, a)
            next = quietly { nextHour(target) }
        }
        // Forecasts are read ahead of time, so a swipe never waits for one.
        LaunchedEffect(cities, version) { withContext(Dispatchers.IO) { cities.take(30).forEach { Data.cached(c, it) } } }

        // ---------- City pages ----------
        val pager = rememberPagerState(cities.indexOf(place).coerceAtLeast(0)) { cities.size }
        LaunchedEffect(pager.settledPage) { cities.getOrNull(pager.settledPage)?.let { if (it != place) { picked = !isGpsPlace(it.name); seek = false; scroll.scrollTo(0); show(it) } } }
        LaunchedEffect(place, cities.size) { val i = cities.indexOf(place); if (i >= 0 && i != pager.currentPage) { scroll.scrollTo(0); pager.scrollToPage(i) } }
        var dots by remember { mutableStateOf(false) }
        LaunchedEffect(pager) { snapshotFlow { pager.currentPage to pager.isScrollInProgress }.collectLatest { (_, moving) -> dots = true; if (!moving) { delay(1800); dots = false } } }
        val go: (Int) -> Unit = { i -> if (i == 0 && tab == 0) scope.launch { scroll.animateScrollTo(0) }; tab = i; detail = null }
        val cards = homeCards.map { it.first }.filter { prefs.getBoolean("dash_$it", true) }.toSet()

        // Where the temperature stands while the page is at the top.
        var words by remember { mutableStateOf(Rect.Zero) }
        Box(Modifier.fillMaxSize().background(Ink.page)) {
            Sky(w, scroll, words)
            Tabbed(0, go) {
                val pull = rememberPullToRefreshState()
                PullToRefreshBox(refreshing, { refresh++ }, state = pull, indicator = { PullToRefreshDefaults.Indicator(pull, refreshing, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)), Ink.accent, Ink.onAccent) }) { Middle(Modifier.fillMaxHeight()) {
                    TopBar(cities.getOrNull(pager.currentPage) ?: place, w, scroll, !isGpsPlace(place.name) && saved.none { e -> Data.parseEntry(e)?.let { Data.samePlace(it, place) } == true }, { listing = true }, { add(place) }) { adding = true }
                    if (gpsNote.isNotEmpty() && tab == 0) TextButton({ myPlace() }, Modifier.padding(start = 8.dp)) { Text("$gpsNote. Try again", color = Color.White) }
                    val current = cities.indexOf(place).takeIf { it >= 0 } ?: cities.indexOfFirst { Data.samePlace(it, place) }.takeIf { it >= 0 } ?: pager.currentPage
                    HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 1, key = { i -> cities[i].let { if (isGpsPlace(it.name)) "gps" else Data.key(it) } }) { page ->
                        if (page != current) { val p = cities[page]; Today(remember(p, version, imperial) { Weather.of(c, Data.named(c, p)) }, null, mode, {}, null, {}, {}, {}, {}, {}) }
                        else Today(w, Live(check.alerts, check.state, next, air, source, problem, blocked, cities, cards), mode, { mode = it }, scroll, { refresh++ }, ::open, { tab = 2 }, { if (scroll.value == 0) words = it }) { detail = it }
                    }
                } }
            }
            val shown by animateFloatAsState(if (dots && cities.size > 1) 1f else 0f, tween(350), label = "dots")
            Row(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 72.dp).graphicsLayer { alpha = shown }) {
                val first = (pager.currentPage - 3).coerceIn(0, maxOf(0, cities.size - 7))
                for (i in first until minOf(first + 7, cities.size)) Box(Modifier.padding(horizontal = 3.5.dp).size(if (i == pager.currentPage) 8.dp else 6.dp).background(Color.White.copy(alpha = if (i == pager.currentPage) 1f else .4f), RoundedCornerShape(50)))
            }

            when (tab) {
                1 -> Radar(w, go) { seek = true; picked = false; here?.let { show(it) }; requestGps() }
                2 -> FourteenDays(w, air, go) { detail = it }
                3 -> { val road = remember(here, version, tick, measured, imperial) { here?.let { Weather.of(c, Data.named(c, it)) }?.takeIf { it.ready } }
                    Drive(road ?: w, go, { cameras = true }, { cam, replay -> camera = cam to replay }) { route = true } }
                4 -> Settings(go, imperial, saved, { imperial = it; prefs.edit().putBoolean("imperial", it).apply(); WeatherWidget.renderSoon(c) }, { follow = it; if (it) { picked = false; if (mayLocate()) locate() } }, ::myPlace,
                    { share(c, w) }, { shareText(c, w, check.alerts.firstOrNull { !it.nearby }) }, { keep(it); refresh++ }) { version++; refresh++ }
            }
            if (listing) Cities(here?.let { Data.named(c, it) }, saved, version, { listing = false }, ::keep, ::open, ::myPlace) { adding = true }
            when (val d = detail) {
                is Detail.Day -> DayDetail(w, d.day, { detail = Detail.Day(it) }) { detail = null }
                is Detail.Of -> MetricDetail(w, d.metric) { detail = null }
                Detail.Warnings -> WarningsPage(w, check.alerts) { detail = null }
                Detail.Air -> AirDetail(w, air) { detail = null }
                Detail.Past -> History(w) { detail = null }
                null -> {}
            }
            if (route) RoutePlan(w.place) { route = false }
            if (cameras) Cameras(here ?: place) { cameras = false }
            camera?.let { (cam, replay) -> CamPage(cam, replay) { camera = null } }
            if (adding) PlaceSearch("Add a city", { adding = false; open(it) }, { adding = false; add(it); open(it) }) { adding = false }
            // Android forgets its permission on a new phone or after a reinstall, while the switches come back from the backup.
            LaunchedEffect(answered, w.ready) { if (answered && w.ready && Alerts.blocked(c)) requestNotifications() }
            // One question at a time, and only once there is weather to be warned about.
            var ask by remember { mutableStateOf(!prefs.getBoolean("notices_asked", false) && !prefs.getBoolean("alerts_on", false) && !AlertWorker.rainOn(c)) }
            if (ask && answered && w.ready) {
                fun done(on: Boolean) { ask = false; prefs.edit().putBoolean("notices_asked", true).apply { if (on) putBoolean("alerts_on", true).putBoolean("rain_on", true) }.apply(); if (on) requestNotifications() }
                AlertDialog({ done(false) }, { TextButton({ done(true) }) { Text("Turn on") } }, dismissButton = { TextButton({ done(false) }) { Text("Not now") } }, title = { Text("Weather notifications?") },
                    text = { Text("Official warnings, and when rain or snow starts and ends, also when the app is closed. You can change this in Settings.") })
            }
            UpdateQuestion(quarter, answered && !ask)
        }
    }
}

/** The city on top. After scrolling it also shows the temperature. It does not scroll itself, but a pull may start on it. */
@Composable
private fun TopBar(p: Place, w: Weather, scroll: ScrollState, unsaved: Boolean, onCities: () -> Unit, onSave: () -> Unit, onSearch: () -> Unit) {
    val c = LocalContext.current; val name = remember(p, w) { displayCity(Data.named(c, p).name) }; val past by remember { derivedStateOf { scroll.value > 260 } }; val shade by animateFloatAsState(if (past) 1f else 0f, tween(220), label = "bar")
    Row(Modifier.fillMaxWidth().scrollable(rememberScrollableState { 0f }, Orientation.Vertical).drawBehind { drawRect(Ink.page, Offset(-size.width, 0f), Size(size.width * 3, size.height), alpha = shade * .88f) }.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).tapRow("All cities", onCities), verticalAlignment = Alignment.CenterVertically) {
            if (isGpsPlace(p.name)) Icon(Sign.pin, "My location", Modifier.padding(end = 7.dp).size(24.dp))
            Text(name, Modifier.weight(1f, fill = false), fontSize = 23.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(Sign.down, null, Modifier.padding(start = 6.dp).size(18.dp))
        }
        if (past && w.ready) Text(if (LocalDensity.current.fontScale > 1.25f) deg(w.temp) else "${deg(w.temp)} ${w.cond}", Modifier.padding(horizontal = 10.dp).widthIn(max = 150.dp).graphicsLayer { alpha = shade }, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        if (unsaved) { RoundButton(Sign.plus, "Save this city", onClick = onSave); Spacer(Modifier.width(9.dp)) }
        RoundButton(Sign.search, "Search a city", onClick = onSearch)
    }
}
