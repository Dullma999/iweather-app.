package com.skyglass.weather

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.work.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min

// ---------- Official warnings: Environment Canada and the US National Weather Service ----------
data class WxAlert(val id: String, val name: String, val city: String, val area: String, val source: String, val severity: String = "", val detail: String = "", val nearby: Boolean = false, val until: Long = 0L, val place: Place? = null) {
    val title get() = if (nearby) "$name nearby" else "$name · $city"
    /** 0 is the most serious. */
    val rank get() = if (nearby) 4 else when (severity.lowercase()) { "extreme", "severe", "red" -> 0; "moderate", "orange" -> 1; "minor", "yellow" -> 2; else -> 3 }
}
/** OK: every place was really checked. FAILED: a service could not be reached, so "no warnings" must not be claimed. NOT_COVERED: there is no official service for the area. */
enum class AlertState { LOADING, OK, FAILED, NOT_COVERED }
class AlertCheck(val alerts: List<WxAlert>, val state: AlertState)

object Alerts {
    /** Android turns a missing value into the word "null". */
    private fun JSONObject.text(k: String) = if (isNull(k)) "" else optString(k)
    private fun time(s: String) = runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrDefault(0L)
    private fun capital(s: String) = s.trim().replaceFirstChar { it.uppercase() }

    private fun inside(ring: JSONArray, p: Place): Boolean {
        var hit = false; var k = ring.length() - 1
        for (i in 0 until ring.length()) {
            val a = ring.getJSONArray(i); val b = ring.getJSONArray(k); k = i
            if ((a.getDouble(1) > p.lat) != (b.getDouble(1) > p.lat) &&
                p.lon < (b.getDouble(0) - a.getDouble(0)) * (p.lat - a.getDouble(1)) / (b.getDouble(1) - a.getDouble(1)) + a.getDouble(0)) hit = !hit
        }
        return hit
    }
    private fun covers(shape: JSONObject?, p: Place): Boolean {
        val co = shape?.optJSONArray("coordinates") ?: return false
        fun area(rings: JSONArray) = rings.length() > 0 && inside(rings.getJSONArray(0), p) && (1 until rings.length()).none { inside(rings.getJSONArray(it), p) }
        return runCatching { when (shape.optString("type")) { "Polygon" -> area(co); "MultiPolygon" -> (0 until co.length()).any { area(co.getJSONArray(it)) }; else -> false } }.getOrDefault(false)
    }

    /** The feed is searched about 40 km around the place, so every warning is matched to its own area. One for a neighbouring area is kept, but always named as that. */
    private fun canada(j: JSONObject, p: Place, city: String): List<WxAlert> {
        val here = mutableListOf<WxAlert>(); val near = linkedMapOf<String, MutableList<WxAlert>>()
        val found = j.optJSONArray("features")
        for (i in 0 until (found?.length() ?: 0)) {
            val f = found!!.optJSONObject(i) ?: continue; val x = f.optJSONObject("properties") ?: continue
            if (listOf("ended", "cancel").any { x.text("status_en").contains(it, true) }) continue
            val name = capital(x.text("alert_name_en").ifBlank { "Weather warning" }); val area = x.text("feature_name_en")
            val a = WxAlert("ec:" + f.optString("id").ifBlank { "$name|$area" }, name, city, area, "Environment Canada", x.text("risk_colour_en"), x.text("alert_text_en"), until = time(x.text("event_end_datetime")), place = p)
            if (covers(f.optJSONObject("geometry"), p)) here += a else near.getOrPut(name) { mutableListOf() } += a.copy(nearby = true)
        }
        // One line for each kind of nearby warning, and only when the same kind is not already active here.
        return here + near.filterKeys { n -> here.none { it.name == n } }.values.map { l -> l.first().copy(area = l.map { it.area }.distinct().joinToString(", ")) }
    }
    private fun states(j: JSONObject, p: Place, city: String): List<WxAlert> {
        val found = j.optJSONArray("features")
        return (0 until (found?.length() ?: 0)).mapNotNull { i ->
            val x = found!!.optJSONObject(i)?.optJSONObject("properties") ?: return@mapNotNull null
            val name = capital(x.text("event").ifBlank { "Weather warning" })
            // Every update arrives under a new number: the kind, place and start say whether it is the same warning.
            WxAlert("nws:$name|$city|" + x.text("onset").ifBlank { x.text("effective") }, name, city, x.text("areaDesc"), "National Weather Service", x.text("severity"), x.text("description"),
                until = time(x.text("ends").ifBlank { x.text("expires") }), place = p)
        }
    }
    private fun check(p: Place): AlertCheck {
        val city = displayCity(p.name); val out = mutableListOf<WxAlert>(); var failed = false; var covered = false
        if (p.lat in 41.0..84.0 && p.lon in -142.0..-52.0) {
            covered = true
            runCatching { canada(Web.json("https://api.weather.gc.ca/collections/weather-alerts/items?bbox=${p.lon - .4},${p.lat - .4},${p.lon + .4},${p.lat + .4}&f=json&limit=100"), p, city) }
                .onSuccess { out += it }.onFailure { failed = true }
        }
        if (p.lat in 13.0..72.0 && (p.lon in -180.0..-64.0 || p.lon > 144)) runCatching { states(Web.json("https://api.weather.gov/alerts/active?point=" + "%.4f,%.4f".format(Locale.US, p.lat, p.lon)), p, city) }
            .onSuccess { covered = true; out += it }
            .onFailure { if (it.message != "HTTP 400" && it.message != "HTTP 404") { covered = true; failed = true } } // those two mean "not in the US"
        return AlertCheck(out, if (failed) AlertState.FAILED else if (covered) AlertState.OK else AlertState.NOT_COVERED)
    }
    fun fetchFor(places: List<Place>): AlertCheck {
        val all = places.distinctBy { Data.key(it) }; if (all.isEmpty()) return AlertCheck(emptyList(), AlertState.OK)
        val pool = Executors.newFixedThreadPool(min(4, all.size))
        val checks = try { pool.invokeAll(all.map { Callable { check(it) } }).map { it.get() } } finally { pool.shutdown() }
        return AlertCheck(
            // Real warnings first, so that a neighbour's note never hides the warning itself.
            checks.flatMap { it.alerts }.sortedBy { it.rank }.distinctBy { (it.name + "|" + it.area).lowercase() },
            if (checks.any { it.state == AlertState.FAILED }) AlertState.FAILED else if (checks.any { it.state == AlertState.NOT_COVERED }) AlertState.NOT_COVERED else AlertState.OK)
    }

    // ---------- Notifications ----------
    private fun manager(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    fun canPost(c: Context) = (Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) && manager(c).areNotificationsEnabled()
    /** Someone switched notifications on, but Android does not let them through. */
    fun blocked(c: Context): Boolean { val warnings = Data.prefs(c).getBoolean("alerts_on", false); val rain = AlertWorker.rainOn(c)
        return (warnings || rain) && (!canPost(c) || warnings && channelOff(c, false) || rain && channelOff(c, true)) }
    fun openSettings(c: Context) { runCatching { c.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)) } }
    /** A channel switched off in Android's settings drops its notifications without a word. */
    fun channelOff(c: Context, rain: Boolean) = manager(c).getNotificationChannel(if (rain) RAIN else WARNINGS)?.importance == NotificationManager.IMPORTANCE_NONE
    private const val WARNINGS = "weather_alerts"
    private const val RAIN = "precip_alerts"

    @SuppressLint("MissingPermission")
    private fun show(c: Context, key: String, title: String, text: String, rain: Boolean, code: Int?, until: Long, place: Place?): Boolean {
        if (!canPost(c) || channelOff(c, rain)) return false
        val m = manager(c)
        m.createNotificationChannel(NotificationChannel(WARNINGS, "Weather warnings", NotificationManager.IMPORTANCE_HIGH).apply { description = "Official warnings and risks on your saved routes" })
        m.createNotificationChannel(NotificationChannel(RAIN, "Rain and snow", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When rain or snow starts and ends"
            setSound(Uri.parse("android.resource://${c.packageName}/${R.raw.ding}"), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            vibrationPattern = longArrayOf(0, 60)
        })
        // Opens the city the notification is about, in the app window that is already there.
        val open = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (place != null) open.putExtra("city", Data.entry(place))
        val n = NotificationCompat.Builder(c, if (rain) RAIN else WARNINGS).setSmallIcon(R.drawable.ic_stat_cloud).setColor(0xFF1F6FA8.toInt())
            .setContentTitle(title).setContentText(text.lineSequence().first()).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(c, key.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_EVENT)
        if (code != null) n.setLargeIcon(WidgetArt.icon(code, true))
        val left = until - System.currentTimeMillis(); if (left > 0) n.setTimeoutAfter(left) // gone by itself once the weather is over
        return runCatching { m.notify(key.hashCode(), n.build()); true }.getOrDefault(false)
    }

    /** Shows each warning once. It only counts as shown when Android really accepted it. */
    @Synchronized
    fun post(c: Context, key: String, title: String, text: String, until: Long = 0L, place: Place? = null): Boolean {
        val p = Data.prefs(c); val seen = JSONArray(p.getString("notice_order", null) ?: "[]").let { a -> (0 until a.length()).map { a.getString(it) } }.toMutableList()
        if (key in seen || !show(c, key, title, text, false, null, until, place)) return false
        p.edit().putString("notice_order", JSONArray((seen + key).takeLast(300)).toString()).remove("notified_ids_v2").apply()
        return true
    }
    fun post(c: Context, a: WxAlert, prefix: String = ""): Boolean {
        val until = if (a.until > 0 && a.place != null) "Until " + Weather.of(c, a.place).clock(a.until) + ". " else ""
        return post(c, a.id, a.title, listOf(prefix + until + a.source, a.area, a.detail.trim().take(700)).filter { it.isNotBlank() }.joinToString("\n\n"), a.until, a.place)
    }
    /** The expected minute shifts a little at every check, so the same kind of event within 90 minutes is one event. */
    @Synchronized
    fun post(c: Context, e: PrecipEvent): Boolean {
        val p = Data.prefs(c); val slot = "precipSent:" + e.key
        if (abs(e.at - p.getLong(slot, 0L)) < 90 * 60000L) return false
        if (!show(c, slot, e.title, e.text, true, e.code, maxOf(e.at, System.currentTimeMillis()) + 3600000L, e.place)) return false
        p.edit().putLong(slot, e.at).apply()
        return true
    }
    fun test(c: Context) = show(c, "test", "Notifications work", "Warnings, and rain or snow starting and ending, will look like this.", true, 61, 0L, null)
}

// ---------- Rain and snow in the coming hour ----------
private const val QUARTERS = "&timezone=auto&timeformat=unixtime&minutely_15=precipitation,snowfall,weather_code&forecast_days=2"

/** The next hour minute by minute. [first] is the minute it starts, null when it is already falling or stays dry; [end] the minute it stops. */
class NextHour(val kind: String, val amounts: List<Double>, val first: Int?, val end: Int?, val at: Long = System.currentTimeMillis())
fun nextHour(p: Place): NextHour {
    val m = Web.json("https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}$QUARTERS").getJSONObject("minutely_15")
    val times = m.getJSONArray("time"); val now = System.currentTimeMillis() / 60000 * 60
    // Each total covers the quarter of an hour that ends at its time.
    val slots = (0 until 60).map { minute -> (0 until times.length()).first { times.getLong(it) > now + minute * 60 } }
    fun values(key: String) = slots.map { (m.optJSONArray(key)?.optDouble(it, 0.0) ?: 0.0) / 15 }
    val all = values("precipitation"); val snow = values("snowfall") // cm of snow, of which 1 cm is about 0.7 mm of water
    val kind = if (slots.any { m.optJSONArray("weather_code")?.optInt(it) in FREEZING }) "Freezing rain" else if (snow.sum() <= 0) "Rain" else if (all.sum() - snow.sum() / .7 * .5 > .2) "Rain and snow" else "Snow"
    val series = if (kind == "Snow") snow else all
    val begin = series.indexOfFirst { it > 0 }
    return NextHour(kind, series, begin.takeIf { it > 0 }, if (begin < 0) null else (begin + 1 until 60).firstOrNull { series[it] <= 0 })
}

fun fallName(code: Int) = if (code in FREEZING) "Freezing rain" else if (snowy(code)) "Snow" else "Rain"

class PrecipEvent(val key: String, val at: Long, val title: String, val text: String, val code: Int, val place: Place)
/** Rain or snow that starts or ends within the hour, or that began since the last check. The background check runs about every 30 minutes, later when the phone sleeps. */
fun precipEvent(p: Place, h24: Boolean): PrecipEvent? = precipEvent(p, h24, System.currentTimeMillis(), Web.json("https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}$QUARTERS"))
internal fun precipEvent(p: Place, h24: Boolean, now: Long, j: JSONObject): PrecipEvent? {
    val m = j.optJSONObject("minutely_15") ?: return null; val times = m.optJSONArray("time") ?: return null
    val last = times.length() - 1; val quarter = 15 * 60000L
    fun from(i: Int) = times.optLong(i) * 1000 - quarter
    fun amount(key: String, i: Int) = m.optJSONArray(key)?.optDouble(i, 0.0) ?: 0.0
    // Light snow is often less than .05 in a quarter of an hour: then the weather code decides.
    fun wet(i: Int) = maxOf(amount("precipitation", i), amount("snowfall", i)).let { it > .05 || it > 0 && (m.optJSONArray("weather_code")?.optInt(i) ?: 0) >= 51 }
    fun code(i: Int) = (m.optJSONArray("weather_code")?.optInt(i, -1) ?: -1).let { if (it in FREEZING) 66 else if (amount("snowfall", i) > .05 || snowy(it)) 73 else 61 }
    fun clock(at: Long) = LocalDateTime.ofEpochSecond(at / 1000 + j.optInt("utc_offset_seconds"), 0, ZoneOffset.UTC).let { clockLabel(it.hour * 60 + it.minute, h24) }
    // One dry quarter of an hour inside a wet spell is not the end of it.
    fun dryFrom(i: Int) = (i..min(i + 16, last)).firstOrNull { !wet(it) && (it == last || !wet(it + 1)) }?.let { from(it) }
    fun away(at: Long) = ((at - now) / 60000).toInt().let { if (it <= 2) "now" else "in $it min" }
    val city = displayCity(p.name); val soon = now + 60 * 60000L
    val start = (0..last).firstOrNull { times.optLong(it) * 1000 > now } ?: return null
    if (wet(start)) {
        val end = dryFrom(start + 1); val k = code(start)
        if (end != null && end <= soon) return PrecipEvent("end:${fallName(k)}:$city", end, "${fallName(k)} ending ${away(end)}", "$city, about ${clock(end)}", k, p)
        val began = from((start downTo 0).takeWhile { wet(it) }.last())
        return if (now - began > 45 * 60000L) null else PrecipEvent("start:${fallName(k)}:$city", began, "${fallName(k)} now", "$city, since about ${clock(began)}" + if (end != null) " until ${clock(end)}" else "", k, p)
    }
    val i = (start..min(start + 4, last)).firstOrNull { wet(it) } ?: return null
    val begin = from(i).takeIf { it <= soon } ?: return null; val k = code(i); val end = dryFrom(i + 1)
    return PrecipEvent("start:${fallName(k)}:$city", begin, "${fallName(k)} starting ${away(begin)}", "$city, about ${clock(begin)}" + if (end != null) " until ${clock(end)}" else "", k, p)
}

// ---------- The background check ----------
class AlertWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    private val c = applicationContext
    private val prefs = Data.prefs(c)

    override fun doWork(): Result {
        val fromApp = inputData.getBoolean("fromApp", false)
        prefs.edit().putLong("last_bg_check", System.currentTimeMillis()).apply()
        if (!fromApp) refreshCities() // with the app open, the app itself loads the forecasts
        val result = check()
        // Camera pictures come last, so a slow camera never delays a warning.
        if (!fromApp) runCatching { CamFrames.recordStarred(c) }
        return result
    }

    private fun refreshCities() {
        if (!prefs.getBoolean("dash_background", true) || System.currentTimeMillis() < prefs.getLong("om_backoff_until", 0L)) return
        val old = (listOf(Data.place(c)) + Data.cities(c).mapNotNull { Data.parseEntry(it) }).distinctBy { Data.key(it) }.filter { Data.cacheAge(c, it) > 3600000L }
        runCatching { for (some in old.chunked(15)) Data.refresh(c, some, Units.imperial(c)) }
    }

    private fun check(): Result {
        val warnings = prefs.getBoolean("alerts_on", false); val rain = rainOn(c); val risks = prefs.getBoolean("dash_route_risks", false)
        if (!warnings && !rain) { say("Notifications are off"); return Result.success() }
        var posted = 0; var failed = false
        return try {
            val here = Data.gpsPlace(c) ?: Data.place(c)
            val places = if (prefs.getBoolean("notif_all_saved", false)) (listOf(here) + Data.cities(c).mapNotNull { Data.parseEntry(it) }).distinctBy { Data.key(it) } else listOf(here)
            if (warnings) {
                val check = Alerts.fetchFor(places); failed = check.state == AlertState.FAILED
                for (a in check.alerts) if (!a.nearby && Alerts.post(c, a)) posted++
            }
            if (rain) for (p in places.take(12)) {
                val seen = if (p == here) runCatching { fallingNow(p) }.getOrNull() else null
                val expected = runCatching { precipEvent(p, android.text.format.DateFormat.is24HourFormat(c)) }.onFailure { failed = true }.getOrNull()
                if ((expected ?: seen)?.let { Alerts.post(c, it) } == true) posted++
            }
            if (risks) for (r in Route.saved(c).take(4)) posted += routeRisk(r)
            say(if (Alerts.blocked(c)) "Notifications are blocked in Android"
                else if (posted > 0) (if (posted == 1) "1 notification sent" else "$posted notifications sent") else if (failed) "A service could not be reached" else "Nothing new")
            Result.success()
        } catch (e: Exception) { say("The check failed and will be tried again"); Result.retry() }
    }
    private fun say(s: String) = prefs.edit().putString("last_bg_result", s).apply()

    /** Rain or snow that a station or the radar sees and the last check did not. The forecast can miss it. */
    private fun fallingNow(p: Place): PrecipEvent? {
        val o = ObservedWx.fetch(p, 0, null)?.takeIf { it.distKm <= 40 && (rainy(it.code) || snowy(it.code)) }
        val kind = o?.let { fallName(it.code) }.orEmpty(); val slot = "falling:" + Data.key(p); val before = prefs.getString(slot, "")
        prefs.edit().putString(slot, kind).apply(); if (o == null || kind == before) return null
        val city = displayCity(p.name); return PrecipEvent("start:$kind:$city", System.currentTimeMillis(), "$kind now", "$city. ${o.source}", o.code, p)
    }

    /** The first risk on a saved route if you left now, and official warnings at both ends. */
    private fun routeRisk(r: Route.Saved): Int {
        var n = 0; val name = "${displayCity(r.from.name)} to ${displayCity(r.to.name)}"; val now = System.currentTimeMillis()
        runCatching { Route.plan(r.from, r.to, now, Route.Options.of(c), Units.imperial(c), names = false) }.getOrNull()?.legs?.firstOrNull { it.risk != null }?.let { leg ->
            if (Alerts.post(c, "risk:${r.entry.hashCode()}:${now / 10800000}", "${leg.risk} on your route", "$name, if you leave now. About ${Route.clock(leg.at, android.text.format.DateFormat.is24HourFormat(c))}, ${Units.distance(leg.km, Units.imperial(c))} from the start.")) n++
        }
        for (a in Alerts.fetchFor(listOf(r.from, r.to)).alerts) if (!a.nearby && Alerts.post(c, a, "On your route $name. ")) n++
        return n
    }

    companion object {
        /** Rain and snow notifications were part of the warnings switch before they got their own. */
        fun rainOn(c: Context) = Data.prefs(c).let { it.getBoolean("rain_on", it.getBoolean("alerts_on", false)) }
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        fun schedule(c: Context) {
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("weather-alerts-bg", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<AlertWorker>(30, TimeUnit.MINUTES, 10, TimeUnit.MINUTES).setConstraints(online).build())
        }
        fun runNow(c: Context) {
            WorkManager.getInstance(c).enqueueUniqueWork("weather-alerts-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<AlertWorker>().setInputData(workDataOf("fromApp" to true)).setConstraints(online).build())
        }
    }
}
