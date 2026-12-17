package com.skyglass.weather
import android.content.Context
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.net.URLEncoder

data class Place(val name:String,val lat:Double,val lon:Double)
object Data {
 fun get(url:String):JSONObject { val c=URL(url).openConnection() as HttpURLConnection; c.connectTimeout=12000; c.readTimeout=12000; try { return JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() } }
 fun forecast(p:Place)=get("https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}&timezone=auto&forecast_days=10&past_days=1&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m&hourly=temperature_2m,apparent_temperature,weather_code,precipitation_probability,precipitation,rain,snowfall,relative_humidity_2m,wind_speed_10m,wind_gusts_10m,cloud_cover,surface_pressure,visibility,dew_point_2m,uv_index&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min,sunrise,sunset,uv_index_max,precipitation_sum,rain_sum,snowfall_sum,precipitation_hours,precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant")
 fun airQuality(p:Place)=get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${p.lat}&longitude=${p.lon}&current=us_aqi,pm2_5,pm10&hourly=us_aqi&past_days=1&forecast_days=10&timezone=auto")
 fun search(q:String):List<Place> { val a=get("https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(q,"UTF-8")}&count=10&language=en").optJSONArray("results") ?: return emptyList(); return (0 until a.length()).map { val x=a.getJSONObject(it); Place(listOf(x.optString("name"),x.optString("admin1"),x.optString("country")).filter { it.isNotBlank() }.distinct().joinToString(", "),x.getDouble("latitude"),x.getDouble("longitude")) } }
 fun prefs(c:Context)=c.getSharedPreferences("weather",0)
 fun place(c:Context):Place { val p=prefs(c); return Place(p.getString("name","Brantford")!!,p.getString("lat","43.1394")!!.toDouble(),p.getString("lon","-80.2644")!!.toDouble()) }
 fun save(c:Context,p:Place){ prefs(c).edit().putString("name",p.name).putString("lat",p.lat.toString()).putString("lon",p.lon.toString()).remove("cache").apply() }
 fun condition(code:Int)=when(code){0->"Clear";1->"Mostly clear";2->"Partly cloudy";3->"Overcast";45,48->"Fog";in 51..57->"Drizzle";in 61..67,in 80..82->"Rain";in 71..77,85,86->"Snow";in 95..99->"Thunderstorms";else->"Unknown"}
 fun symbol(code:Int,day:Boolean=true)=when(code){0,1->if(day) "☀" else "☾";2->"⛅";3,45,48->"☁";in 71..77,85,86->"❄";in 95..99->"ϟ";else->"☂"}
}
