package com.skyglass.weather
import android.content.Context
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.net.URLEncoder

data class Place(val name:String,val lat:Double,val lon:Double)

/** Display-unit conversions. Forecast temp/wind come pre-converted from
 *  Open-Meteo when imperial; precip (mm), snow (cm), visibility (m),
 *  pressure (hPa) and distances (km) are always metric in the data, so
 *  every display site formats through here. */
object Units {
 fun imperial(c:Context)=Data.prefs(c).getBoolean("imperial",false)
 fun precipMm(v:Double,imp:Boolean)="%.1f mm".format(java.util.Locale.US,v) // rain always mm (Prem)
 fun snowCm(v:Double,imp:Boolean)="%.1f cm".format(java.util.Locale.US,v) // snow always cm (Prem)
 fun distKm(v:Double,imp:Boolean)=if(imp)"${kotlin.math.round(v*0.621371).toInt()} mi" else "${kotlin.math.round(v).toInt()} km"
 fun visKm(v:Double,imp:Boolean)=if(imp)"%.1f mi".format(java.util.Locale.US,v*0.621371) else if(v<10)"%.1f km".format(java.util.Locale.US,v) else "${kotlin.math.round(v).toInt()} km"
 fun pressureHpa(v:Double,imp:Boolean)=if(imp)"%.2f inHg".format(java.util.Locale.US,v*0.02953) else "${kotlin.math.round(v).toInt()} hPa"
 fun speedKmh(v:Double,imp:Boolean)=if(imp)"${kotlin.math.round(v*0.621371).toInt()} mph" else "${kotlin.math.round(v).toInt()} km/h"
 fun waveM(v:Double,imp:Boolean)=if(imp)"%.1f ft".format(java.util.Locale.US,v*3.28084) else "%.1f m".format(java.util.Locale.US,v)
 fun tempC(v:Double,imp:Boolean)="${kotlin.math.round(if(imp)v*9/5+32 else v).toInt()}°"
}
object Data {
 // Weather provider model (Open-Meteo models param, real free models).
 // Set from prefs on launch / in Settings; best_match = auto best.
 @Volatile var selectedModel:String="best_match"
 @Volatile var selectedTheme:String="transparent"
 val MODELS=listOf(
  "best_match" to "Open-Meteo Best Match (auto)",
  "gem_seamless" to "Environment Canada GEM (Canada)",
  "gfs_seamless" to "NOAA GFS Global (USA)",
  "ecmwf_ifs025" to "ECMWF IFS 0.25° (Europe)",
  "ecmwf_aifs025" to "ECMWF AIFS (AI model)",
  "icon_seamless" to "DWD ICON (Germany)",
  "ukmo_seamless" to "UK Met Office",
  "meteofrance_seamless" to "Météo-France",
  "jma_seamless" to "JMA (Japan)")
 fun modelParam()=if(selectedModel=="best_match")"" else "&models="+selectedModel

 fun get(url:String):JSONObject { val c=URL(url).openConnection() as HttpURLConnection; c.connectTimeout=12000; c.readTimeout=12000; c.setRequestProperty("User-Agent","GlassSkyWeather/" + BuildConfig.VERSION_NAME + " (+https://github.com/Dullma999/iweather-app.)"); c.setRequestProperty("Accept","application/geo+json,application/json"); try { val code=c.responseCode; if(code>=400) throw java.io.IOException("HTTP $code"); return JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() } }
 fun getArray(url:String):org.json.JSONArray { val c=URL(url).openConnection() as HttpURLConnection; c.connectTimeout=15000; c.readTimeout=15000; c.setRequestProperty("User-Agent","GlassSkyWeather/" + BuildConfig.VERSION_NAME); try { val code=c.responseCode; if(code>=400) throw java.io.IOException("HTTP $code"); val t=c.inputStream.bufferedReader().use { it.readText() }; return if(t.trimStart().startsWith("[")) org.json.JSONArray(t) else org.json.JSONArray().put(JSONObject(t)) } finally { c.disconnect() } }

 // Some provider models return no "current" block or null fields.
 // optDouble() then gives NaN and NaN.roundToInt() crashes composition
 // (v3.20.48: picking another provider bricked the app on open).
 // Fill current from hourly / safe defaults before anything renders.
 fun sanitize(j:JSONObject):JSONObject{
  runCatching{
   val h=j.optJSONObject("hourly")
   var c=j.optJSONObject("current")
   if(c==null){ c=JSONObject(); j.put("current",c) }
   fun hourlyFirst(key:String):Double{
     val a=h?.optJSONArray(key)?:return Double.NaN
     for(i in 0 until a.length()){ val v=a.optDouble(i,Double.NaN); if(!v.isNaN()) return v }
     return Double.NaN
   }
   val defaults=mapOf("temperature_2m" to 0.0,"relative_humidity_2m" to 50.0,
     "apparent_temperature" to Double.NaN,"is_day" to 1.0,"precipitation" to 0.0,
     "weather_code" to 0.0,"cloud_cover" to 50.0,"surface_pressure" to 1013.0,
     "wind_speed_10m" to 0.0,"wind_direction_10m" to 0.0,"wind_gusts_10m" to 0.0)
   for((k,def) in defaults){
     if(c.optDouble(k,Double.NaN).isNaN()){
       var v=hourlyFirst(k)
       if(v.isNaN()&&k=="apparent_temperature") v=c.optDouble("temperature_2m",0.0)
       c.put(k,if(v.isNaN())def else v)
     }
   }
   if(c.optString("time").isBlank()) c.put("time",h?.optJSONArray("time")?.optString(0)?:"")
  }
  return j
 }
 fun forecast(p:Place,imperial:Boolean=false)=sanitize(get("https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}&forecast_days=14&past_days=1&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m&hourly=temperature_2m,apparent_temperature,weather_code,is_day,precipitation_probability,precipitation,rain,snowfall,relative_humidity_2m,wind_speed_10m,wind_gusts_10m,cloud_cover,surface_pressure,visibility,dew_point_2m,uv_index,cape${modelParam()}&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min,sunrise,sunset,uv_index_max,precipitation_sum,rain_sum,snowfall_sum,precipitation_hours,precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant"))
 // ONE multi-location request for many cities (comma-separated lat/lon).
 // Fast swiping must never fire a request per city (Open-Meteo 429s).
 fun forecastAll(places:List<Place>,imperial:Boolean=false):List<JSONObject>{
  if(places.isEmpty()) return emptyList()
  val lats=places.joinToString(","){it.lat.toString()}; val lons=places.joinToString(","){it.lon.toString()}
  val a=getArray("https://api.open-meteo.com/v1/forecast?latitude=$lats&longitude=$lons&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}&forecast_days=14&past_days=1&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m&hourly=temperature_2m,apparent_temperature,weather_code,is_day,precipitation_probability,precipitation,rain,snowfall,relative_humidity_2m,wind_speed_10m,wind_gusts_10m,cloud_cover,surface_pressure,visibility,dew_point_2m,uv_index,cape${modelParam()}&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min,sunrise,sunset,uv_index_max,precipitation_sum,rain_sum,snowfall_sum,precipitation_hours,precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant")
  return (0 until a.length()).map{sanitize(a.getJSONObject(it))}
 }
 // Real historical day (Open-Meteo archive, ERA5) for Today-vs-history.
 fun archiveDay(p:Place,date:String,imperial:Boolean=false)=get("https://archive-api.open-meteo.com/v1/archive?latitude=${p.lat}&longitude=${p.lon}&start_date=$date&end_date=$date&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}&daily=temperature_2m_max,temperature_2m_min,temperature_2m_mean,precipitation_sum,rain_sum,snowfall_sum,wind_speed_10m_max,weather_code")
 // Persistent per-city cache (unit-aware, legacy key as fallback).
 fun key(p:Place)="${p.lat},${p.lon}"
 private fun unit(c:Context,imp:Boolean?=null)=if(imp?:prefs(c).getBoolean("imperial",false))"imp" else "met"
 private fun distKm(aLat:Double,aLon:Double,bLat:Double,bLon:Double):Double{
  val r=6371.0; val dLat=Math.toRadians(bLat-aLat); val dLon=Math.toRadians(bLon-aLon)
  val x=kotlin.math.sin(dLat/2)*kotlin.math.sin(dLat/2)+
   kotlin.math.cos(Math.toRadians(aLat))*kotlin.math.cos(Math.toRadians(bLat))*
   kotlin.math.sin(dLon/2)*kotlin.math.sin(dLon/2)
  return 2*r*kotlin.math.asin(kotlin.math.sqrt(x).coerceAtMost(1.0))
 }
 // Cache lookup: exact key first, then legacy keys, then the NEAREST
 // cached city within 25 km. GPS coords move slightly every fix and
 // dedupe removed the saved copy of the GPS city, so exact-key lookup
 // missed the Brantford cache and home showed Unknown + spinner.
 fun cached(c:Context,p:Place):JSONObject?{
  val pr=prefs(c); val u=unit(c)
  val exact=runCatching{JSONObject(pr.getString("cache_${key(p)}_$u","")!!)}.getOrNull()
    ?: if(u=="met") runCatching{JSONObject(pr.getString("cache_${key(p)}","")!!)}.getOrNull() else null
  exact?.takeIf{it.has("current")}?.let{return sanitize(it)}
  var best:JSONObject?=null; var bestDist=25.0
  for((k,v) in pr.all){
   if(v !is String||v.isBlank()) continue
   when{
    k=="cache"->runCatching{JSONObject(v)}.getOrNull()?.also{
      val la=it.optDouble("latitude",Double.NaN); val lo=it.optDouble("longitude",Double.NaN)
      if(la.isNaN()||lo.isNaN()||distKm(p.lat,p.lon,la,lo)>bestDist) return@also
      best=it; bestDist=distKm(p.lat,p.lon,la,lo) }
    k.startsWith("cache_")->{
      val rest0=k.removePrefix("cache_")
      val coords:String?=when{
       rest0.endsWith("_$u")->rest0.removeSuffix("_$u")
       rest0.endsWith("_met")||rest0.endsWith("_imp")->null
       u!="met"->null
       else->rest0
      }
      coords?.let{coords->
       val a=coords.split(",")
       val la=a.getOrNull(0)?.toDoubleOrNull(); val lo=a.getOrNull(1)?.toDoubleOrNull()
       if(la!=null&&lo!=null){
        val dist=distKm(p.lat,p.lon,la,lo)
        if(dist<=bestDist) runCatching{JSONObject(v)}.getOrNull()?.takeIf{it.has("current")}
         ?.let{best=it;bestDist=dist}
       }
       null }
    }
    else->null
   }
  }
  return best?.takeIf{it.has("current")}?.let{sanitize(it)}
 }
 fun cacheTime(c:Context,p:Place):Long{
  val pr=prefs(c); val u=unit(c)
  val exact=pr.getLong("cache_time_${key(p)}_$u",0L)
    .takeIf{it>0} ?: pr.getLong("cache_time_${key(p)}",0L)
  if(exact>0) return exact
  var best=0L; var bestDist=25.0
  for((k,v) in pr.all){
   if(v !is Long||v<=0||!k.startsWith("cache_time_")) continue
   var rest=k.removePrefix("cache_time_")
   when{
    rest.endsWith("_$u")->rest=rest.removeSuffix("_$u")
    rest.endsWith("_met")||rest.endsWith("_imp")->continue
    u!="met"->continue
   }
   val a=rest.split(",")
   val la=a.getOrNull(0)?.toDoubleOrNull()?:continue
   val lo=a.getOrNull(1)?.toDoubleOrNull()?:continue
   val dist=distKm(p.lat,p.lon,la,lo)
   if(dist<=bestDist){best=v;bestDist=dist}
  }
  if(best>0) return best
  // Plain legacy "cache" (widget) has no own timestamp.
  return if(cached(c,p)!=null) pr.getLong("last_updated",0L) else 0L
 }
 fun cacheAgeMs(c:Context,p:Place):Long{
  val t=cacheTime(c,p)
  return if(t>0) System.currentTimeMillis()-t else Long.MAX_VALUE
 }
 fun storeCache(c:Context,p:Place,j:JSONObject,imp:Boolean){
  val u=unit(c,imp); val now=System.currentTimeMillis()
  val e=prefs(c).edit().putString("cache_${key(p)}_$u",j.toString())
    .putLong("cache_time_${key(p)}_$u",now).putLong("last_updated",now)
  if(u=="met") e.putString("cache_${key(p)}",j.toString())
    .putLong("cache_time_${key(p)}",now)
  if(isGpsName(p.name)) e.putString("cache",j.toString())
  e.apply()
 }
 fun airQualityLight(p:Place)=get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${p.lat}&longitude=${p.lon}&current=us_aqi,pm2_5,pm10&hourly=us_aqi&forecast_days=2&timezone=auto")
 fun airQuality(p:Place)=get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${p.lat}&longitude=${p.lon}&current=us_aqi,pm2_5,pm10&hourly=us_aqi,uv_index,grass_pollen,birch_pollen,ragweed_pollen&past_days=1&forecast_days=14&timezone=auto")
 fun search(q:String):List<Place> {
  val query=q.trim(); if(query.length<2) return emptyList()
  val enc=URLEncoder.encode(query,"UTF-8")
  // Open-Meteo (cities) merged with Nominatim/OpenStreetMap (towns and
  // villages worldwide, e.g. Malerkotla and Punjab villages).
  val meteo=runCatching{
   val a=get("https://geocoding-api.open-meteo.com/v1/search?name=$enc&count=20&language=en").optJSONArray("results")
   if(a==null) emptyList() else (0 until a.length()).map { val x=a.getJSONObject(it); Place(listOf(x.optString("name"),x.optString("admin1"),x.optString("country")).filter { it.isNotBlank() }.distinct().joinToString(", "),x.getDouble("latitude"),x.getDouble("longitude")) }
  }.getOrDefault(emptyList())
  val osm=runCatching{
   val a=getArray("https://nominatim.openstreetmap.org/search?q=$enc&format=jsonv2&limit=20&addressdetails=1&accept-language=en")
   (0 until a.length()).mapNotNull { val x=a.optJSONObject(it)?:return@mapNotNull null
    val addr=x.optJSONObject("address")
    fun f(vararg keys:String):String{ for(k in keys){ val v=addr?.optString(k)?:""; if(v.isNotBlank()) return v }; return "" }
    val name=f("city","town","village","hamlet","municipality","suburb","neighbourhood","county").ifBlank{x.optString("name")}.ifBlank{x.optString("display_name").substringBefore(",")}
    val region=f("state","province","region","county"); val country=f("country")
    val label=listOf(name,region,country).filter{it.isNotBlank()}.distinct().joinToString(", ")
    val lat=x.optString("lat").toDoubleOrNull(); val lon=x.optString("lon").toDoubleOrNull()
    if(label.isBlank()||lat==null||lon==null) null else Place(label,lat,lon) }
  }.getOrDefault(emptyList())
  if(meteo.isEmpty()&&osm.isEmpty()) throw java.io.IOException("Search unavailable")
  val seen=mutableSetOf<String>(); val merged=mutableListOf<Place>()
  for(pl in meteo+osm){
   val key=pl.name.substringBefore(",").lowercase()+"|"+"%.2f".format(java.util.Locale.US,pl.lat)+"|"+"%.2f".format(java.util.Locale.US,pl.lon)
   if(seen.add(key)) merged+=pl
  }
  val ql=query.lowercase()
  return merged.sortedBy{ val n=it.name.substringBefore(",").lowercase(); when{ n==ql->0; n.startsWith(ql)->1; ql in n->2; else->3 } }.take(25)
 }
 fun getText(url:String):String { val c=URL(url).openConnection() as HttpURLConnection; c.connectTimeout=15000; c.readTimeout=15000; c.setRequestProperty("User-Agent","GlassSkyWeather/" + BuildConfig.VERSION_NAME); try { val code=c.responseCode; if(code>=400) throw java.io.IOException("HTTP $code"); return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() } }
 fun prefs(c:Context)=c.getSharedPreferences("weather",0)
 fun place(c:Context):Place { val p=prefs(c); var name=p.getString("name","Brampton")!!; if(name=="My Location"){ val cached=p.getString("gps_city","")?.split("|"); if(cached!=null&&cached.size==3&&cached[0].isNotBlank()) name="My Location (${cached[0]})" }; return Place(name,p.getString("lat","43.7315")!!.toDouble(),p.getString("lon","-79.7624")!!.toDouble()) }
 // "My Location" -> "My Location (City)" using the cached GPS city, so
 // stale saved entries never show without the actual place name.
 fun displayPlace(c:Context,p:Place):Place{ if(p.name!="My Location") return p; val cached=prefs(c).getString("gps_city","")?.split("|"); return if(cached!=null&&cached.size==3&&cached[0].isNotBlank()&&kotlin.math.abs(cached[1].toDouble()-p.lat)<0.05&&kotlin.math.abs(cached[2].toDouble()-p.lon)<0.05) Place("My Location (${cached[0]})",p.lat,p.lon) else p }
 fun isGpsName(name:String):Boolean{val n=name.substringBefore(",").trim();return n=="My Location"||n.startsWith("My Location (")}
 fun placeKey(lat:Double,lon:Double)="%.2f,%.2f".format(java.util.Locale.US,lat,lon)
 fun nameKey(name:String)=name.substringBefore(",").lowercase().replace(Regex("[^a-z0-9]"),"")
 // Dedupe saved cities by rounded coords (~1 km) OR city name, drop GPS
 // entries (My Location is pinned separately, never saved), keep the
 // first occurrence so order is stable.
 fun dedupeSaved(entries:List<String>):List<String>{
  val seenCoords=mutableSetOf<String>(); val seenNames=mutableSetOf<String>(); val out=mutableListOf<String>()
  for(e in entries){
   val a=e.split("|"); if(a.size!=3) continue
   val lat=a[1].toDoubleOrNull()?:continue; val lon=a[2].toDoubleOrNull()?:continue
   if(isGpsName(a[0])) continue
   val ck=placeKey(lat,lon); val nk=nameKey(a[0])
   if(ck in seenCoords||(nk.isNotBlank()&&nk in seenNames)) continue
   seenCoords+=ck; if(nk.isNotBlank())seenNames+=nk; out+=e
  }
  return out
 }
 fun save(c:Context,p:Place){ prefs(c).edit().putString("name",p.name).putString("lat",p.lat.toString()).putString("lon",p.lon.toString()).remove("cache").apply() }
 fun condition(code:Int)=when(code){0->"Clear";1->"Mostly clear";2->"Partly cloudy";3->"Overcast";45,48->"Fog";in 51..57->"Drizzle";in 61..67,in 80..82->"Rain";in 71..77,85,86->"Snow";in 95..99->"Thunderstorms";else->"Unknown"}
 fun symbol(code:Int,day:Boolean=true)=when(code){0,1->if(day) "☀︎" else "☾︎";2->if(day) "⛅︎" else "☾︎";3,45,48->"☁︎";in 71..77,85,86->"❄︎";in 95..99->"ϟ︎";else->"☂︎"}
}
