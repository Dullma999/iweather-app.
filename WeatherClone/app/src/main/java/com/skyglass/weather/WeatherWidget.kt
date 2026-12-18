package com.skyglass.weather
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.work.*
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.math.*

// Widgets: responsive sizes, transparency styles, per-widget city,
// plus hourly / 10-day / radar / camera / driving / compact variants.
open class WeatherWidget : AppWidgetProvider() {
    open val mode: String = "conditions"
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        renderAll(context); schedule(context)
        WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<WeatherWorker>().build())
    }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        renderAll(context)
    }
    companion object {
        fun schedule(c: Context) {
            val req = PeriodicWorkRequestBuilder<WeatherWorker>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("weather-widget", ExistingPeriodicWorkPolicy.KEEP, req)
        }
        fun renderAll(c: Context) {
            val manager = AppWidgetManager.getInstance(c)
            for (cls in listOf(WeatherWidget::class.java, HourlyWidget::class.java, DailyWidget::class.java,
                RadarWidget::class.java, CameraWidget::class.java, DrivingWidget::class.java, CompactWidget::class.java)) {
                val ids = manager.getAppWidgetIds(ComponentName(c, cls))
                val mode = when (cls) {
                    HourlyWidget::class.java -> "hourly"; DailyWidget::class.java -> "daily"
                    RadarWidget::class.java -> "radar"; CameraWidget::class.java -> "camera"
                    DrivingWidget::class.java -> "driving"; CompactWidget::class.java -> "compact"
                    else -> "conditions"
                }
                for (id in ids) renderOne(c, manager, id, mode)
            }
        }
        fun cityFor(c: Context, id: Int): Place {
            val prefs = Data.prefs(c)
            val entry = prefs.getString("widget_city_$id", null)
            if (entry != null) {
                val a = entry.split("|")
                if (a.size == 3) runCatching { return Place(a[0], a[1].toDouble(), a[2].toDouble()) }
            }
            val place = Data.place(c)
            if (place.name == "My Location") {
                val cached = prefs.getString("gps_city", "")?.split("|")
                if (cached != null && cached.size == 3 && cached[0].isNotBlank()) return Place("My Location (${cached[0]})", place.lat, place.lon)
            }
            return place
        }
        fun renderOne(c: Context, manager: AppWidgetManager, id: Int, mode: String) {
            val prefs = Data.prefs(c)
            val place = cityFor(c, id)
            val cacheKey = if (place.lat == Data.place(c).lat && place.lon == Data.place(c).lon) "cache"
                else "cache_${place.lat},${place.lon}"
            val data = runCatching { JSONObject(prefs.getString(cacheKey, "")!!) }.getOrNull()
            val current = data?.optJSONObject("current"); val daily = data?.optJSONObject("daily")
            val hourly = data?.optJSONObject("hourly")
            val hi = daily?.optJSONArray("temperature_2m_max")?.optDouble(1, Double.NaN)
                ?: daily?.optJSONArray("temperature_2m_max")?.optDouble(0, Double.NaN)
            val lo = daily?.optJSONArray("temperature_2m_min")?.optDouble(1, Double.NaN)
                ?: daily?.optJSONArray("temperature_2m_min")?.optDouble(0, Double.NaN)
            val options = manager.getAppWidgetOptions(id)
            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
            val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
            val large = minW >= 260 || minH >= 220
            val medium = minW >= 200 || minH >= 150
            val style = prefs.getString("widget_style", "glass") ?: "glass"
            val views = RemoteViews(c.packageName, R.layout.weather_widget)
            views.setInt(R.id.widget_root, "setBackgroundResource", when (style) {
                "transparent" -> R.drawable.widget_bg_transparent
                "solid" -> R.drawable.widget_bg_solid
                else -> R.drawable.widget_bg_glass
            })
            views.setTextViewText(R.id.widget_city, place.name.substringBefore(","))
            views.setTextViewText(R.id.widget_temp, current?.let { "${it.optDouble("temperature_2m").roundToInt()}°" } ?: "—")
            val cond = current?.let { Data.condition(it.optInt("weather_code")) } ?: "Open app to refresh"
            views.setTextViewText(R.id.widget_detail, cond +
                if (hi != null && !hi.isNaN() && lo != null && !lo.isNaN()) " · H:${hi.roundToInt()}° L:${lo.roundToInt()}°" else "")
            // Extra lines fill bigger sizes / specific modes.
            var extra = ""
            val times = hourly?.optJSONArray("time")
            val nowH = current?.optString("time")?.take(13) ?: ""
            val start = (0 until (times?.length() ?: 0)).firstOrNull { times!!.optString(it).take(13) == nowH } ?: 0
            when (mode) {
                "hourly" -> extra = (start until min(start + 6, times?.length() ?: 0)).joinToString("   ") { i ->
                    "${times!!.optString(i).takeLast(5)} ${hourly!!.num("temperature_2m", i)}° ${Data.symbol(hourly.num("weather_code", i))}"
                }
                "daily" -> {
                    val days = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
                    extra = (1..5).joinToString("\n") { k ->
                        val date = daily?.optJSONArray("time")?.optString(k) ?: ""
                        val dow = runCatching { java.time.LocalDate.parse(date).dayOfWeek.name.take(3) }.getOrDefault("")
                        "$dow  ${Data.symbol(daily?.num("weather_code", k) ?: 3)}  ${daily?.num("temperature_2m_min", k)}° / ${daily?.num("temperature_2m_max", k)}°"
                    }
                }
                "driving" -> {
                    val alerts = prefs.getStringSet("notified_ids_v2", emptySet())!!.size
                    val su = if (prefs.getBoolean("imperial", false)) "mph" else "km/h"
                    extra = "Wind ${current?.optDouble("wind_speed_10m")?.roundToInt() ?: "—"} $su · gusts ${current?.optDouble("wind_gusts_10m")?.roundToInt() ?: "—"} $su\nTap for driving mode, cameras & alerts"
                }
                "compact" -> extra = ""
                "radar" -> extra = "Live precipitation radar — tap to open map"
                "camera" -> {
                    val fav = prefs.getStringSet("cam_favs", emptySet())!!.firstOrNull()
                    extra = if (fav != null) "★ " + (fav.split("|").getOrNull(0) ?: "Favourite camera")
                        else "Star a camera in the app to show it here"
                }
                else -> if (large || medium) {
                    extra = (start until min(start + 6, times?.length() ?: 0)).joinToString("   ") { i ->
                        "${times!!.optString(i).takeLast(5)} ${hourly!!.num("temperature_2m", i)}°"
                    }
                    if (large && daily != null) extra += "\n" + (1..4).joinToString("   ") { k ->
                        val date = daily.optJSONArray("time")?.optString(k) ?: ""
                        val dow = runCatching { java.time.LocalDate.parse(date).dayOfWeek.name.take(3) }.getOrDefault("")
                        "$dow ${daily.num("temperature_2m_min", k)}°/${daily.num("temperature_2m_max", k)}°"
                    }
                }
            }
            views.setTextViewText(R.id.widget_extra, extra)
            views.setViewVisibility(R.id.widget_extra, if (extra.isBlank()) android.view.View.GONE else android.view.View.VISIBLE)
            views.setViewVisibility(R.id.widget_image,
                if (mode == "radar" || mode == "camera") android.view.View.VISIBLE else android.view.View.GONE)
            val open = when (mode) {
                "camera" -> "cameras"; "driving" -> "driving"; "radar" -> "radar"; else -> ""
            }
            val intent = Intent(c, MainActivity::class.java).putExtra("open", open)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            views.setOnClickPendingIntent(R.id.widget_root,
                PendingIntent.getActivity(c, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            manager.updateAppWidget(id, views)
        }
        // Download radar tile / favourite camera image for image widgets.
        fun refreshImages(c: Context) {
            val manager = AppWidgetManager.getInstance(c)
            val prefs = Data.prefs(c)
            for (id in manager.getAppWidgetIds(ComponentName(c, RadarWidget::class.java))) {
                val place = cityFor(c, id)
                val bmp = runCatching {
                    val api = Data.get("https://api.rainviewer.com/public/weather-maps.json")
                    val path = api.optJSONObject("radar")?.optJSONArray("past")
                        ?.let { it.optJSONObject(it.length() - 1)?.optString("path") } ?: return@runCatching null
                    val z = 7
                    val x = floor((place.lon + 180) / 360 * (1 shl z)).toInt()
                    val latRad = Math.toRadians(place.lat)
                    val y = floor((1 - ln(tan(latRad) + 1 / cos(latRad)) / PI) / 2 * (1 shl z)).toInt()
                    URL("https://tilecache.rainviewer.com$path/512/$z/$x/$y/2/1_1.png")
                        .openStream().use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                if (bmp != null) {
                    val views = RemoteViews(c.packageName, R.layout.weather_widget)
                    views.setImageViewBitmap(R.id.widget_image, bmp)
                    manager.partiallyUpdateAppWidget(id, views)
                }
            }
            val fav = prefs.getStringSet("cam_favs", emptySet())!!.firstOrNull()
            val imgUrl = fav?.split("|")?.getOrNull(3)
            if (imgUrl != null) for (id in manager.getAppWidgetIds(ComponentName(c, CameraWidget::class.java))) {
                val bmp = runCatching {
                    URL(imgUrl).openStream().use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                if (bmp != null) {
                    val views = RemoteViews(c.packageName, R.layout.weather_widget)
                    views.setImageViewBitmap(R.id.widget_image, bmp)
                    manager.partiallyUpdateAppWidget(id, views)
                }
            }
        }
    }
}
class HourlyWidget : WeatherWidget() { override val mode = "hourly" }
class DailyWidget : WeatherWidget() { override val mode = "daily" }
class RadarWidget : WeatherWidget() { override val mode = "radar" }
class CameraWidget : WeatherWidget() { override val mode = "camera" }
class DrivingWidget : WeatherWidget() { override val mode = "driving" }
class CompactWidget : WeatherWidget() { override val mode = "compact" }

class WeatherWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result = try {
        val place = Data.place(applicationContext)
        val data = Data.forecast(place, Units.imperial(applicationContext))
        if (place == Data.place(applicationContext)) {
            Data.prefs(applicationContext).edit().putString("cache", data.toString())
                .putString("cache_${place.lat},${place.lon}", data.toString()).apply()
            WeatherWidget.renderAll(applicationContext)
            runCatching { WeatherWidget.refreshImages(applicationContext) }
        }
        Result.success()
    } catch (e: Exception) { Result.retry() }
}
