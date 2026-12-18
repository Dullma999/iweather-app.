package com.skyglass.weather
import android.content.Context
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.net.URLEncoder

data class Place(val name:String,val lat:Double,val lon:Double)
object Data {
 fun get(url:String):JSONObject { val c=URL(url).openConnection() as HttpURLConnection; c.connectTimeout=12000; c.readTimeout=12000; c.setRequestProperty("User-Agent","GlassSkyWeather/3.19.2 (+https://github.com/Dullma999/iweather-app.)"); c.setRequestProperty("Accept","application/geo+json,application/json"); try { return JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() } }
 fun getArray(url:String):org.json.JSONArray { val c=URL(url).openConnection() as HttpURLConnection; c.connectTimeout=15000; c.readTimeout=15000; c.setRequestProperty("User-Agent","GlassSkyWeather/3.19.2"); try { val t=c.inputStream.bufferedReader().use { it.readText() }; return if(t.trimStart().startsWith("[")) org.json.JSONArray(t) else org.json.JSONArray().put(JSONObject(t)) } finally { c.disconnect() } }
 fun forecast(p:Place,imperial:Boolean=false)=get("https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}&forecast_days=10&past_days=1&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m&hourly=temperature_2m,apparent_temperature,weather_code,precipitation_probability,precipitation,rain,snowfall,relative_humidity_2m,wind_speed_10m,wind_gusts_10m,cloud_cover,surface_pressure,visibility,dew_point_2m,uv_index,cape&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min,sunrise,sunset,uv_index_max,precipitation_sum,rain_sum,snowfall_sum,precipitation_hours,precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant")
 fun airQuality(p:Place)=get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${p.lat}&longitude=${p.lon}&current=us_aqi,pm2_5,pm10&hourly=us_aqi,uv_index,grass_pollen,birch_pollen,ragweed_pollen&past_days=1&forecast_days=10&timezone=auto")
 fun search(q:String):List<Place> { val a=get("https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(q,"UTF-8")}&count=10&language=en").optJSONArray("results") ?: return emptyList(); return (0 until a.length()).map { val x=a.getJSONObject(it); Place(listOf(x.optString("name"),x.optString("admin1"),x.optString("country")).filter { it.isNotBlank() }.distinct().joinToString(", "),x.getDouble("latitude"),x.getDouble("longitude")) } }
 fun getText(url:String):String { val c=URL(url).openConnection() as HttpURLConnection; c.connectTimeout=15000; c.readTimeout=15000; c.setRequestProperty("User-Agent","GlassSkyWeather/3.19.2"); try { return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() } }
 fun prefs(c:Context)=c.getSharedPreferences("weather",0)
 fun place(c:Context):Place { val p=prefs(c); var name=p.getString("name","Brampton")!!; if(name=="My Location"){ val cached=p.getString("gps_city","")?.split("|"); if(cached!=null&&cached.size==3&&cached[0].isNotBlank()) name="My Location (${cached[0]})" }; return Place(name,p.getString("lat","43.7315")!!.toDouble(),p.getString("lon","-79.7624")!!.toDouble()) }
 fun save(c:Context,p:Place){ prefs(c).edit().putString("name",p.name).putString("lat",p.lat.toString()).putString("lon",p.lon.toString()).remove("cache").apply() }
 fun condition(code:Int)=when(code){0->"Clear";1->"Mostly clear";2->"Partly cloudy";3->"Overcast";45,48->"Fog";in 51..57->"Drizzle";in 61..67,in 80..82->"Rain";in 71..77,85,86->"Snow";in 95..99->"Thunderstorms";else->"Unknown"}
 fun symbol(code:Int,day:Boolean=true)=when(code){0,1->if(day) "☀︎" else "☾︎";2->"⛅︎";3,45,48->"☁︎";in 71..77,85,86->"❄︎";in 95..99->"ϟ︎";else->"☂︎"}
}
