package com.skyglass.weather
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
 // Compose state, so a new card style shows at once without loading anything.
 var selectedTheme by mutableStateOf("transparent")
 val MODELS=listOf(
  "best_match" to "Open-Meteo Best Match (auto)",
  "gem_seamless" to "Environment Canada GEM (Canada)",
  "gfs_seamless" to "NOAA GFS Global (USA)",
  "ecmwf_ifs025" to "ECMWF IFS 0.25° (Europe)",
  "ecmwf_aifs025_single" to "ECMWF AIFS (AI model)",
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
   // "rain" from the provider leaves out showers: add them once, then drop the extra field.
   addShowers(j.optJSONObject("hourly"),"rain","showers"); addShowers(j.optJSONObject("daily"),"rain_sum","showers_sum")
   // Some models stop after a few days and send blanks: cut those off, never show them as 0.
   cutBlank(j.optJSONObject("hourly"),"temperature_2m"); cutBlank(j.optJSONObject("daily"),"temperature_2m_max")
   val h=j.optJSONObject("hourly")
   var c=j.optJSONObject("current")
   if(c==null){ c=JSONObject(); j.put("current",c) }
   val times=h?.optJSONArray("time"); val n=times?.length()?:0
   if(c.optString("time").isBlank()&&n>0)
     c.put("time",java.time.LocalDateTime.ofEpochSecond(System.currentTimeMillis()/1000+j.optLong("utc_offset_seconds",0L),0,java.time.ZoneOffset.UTC).toString().take(16))
   // Hourly data starts yesterday (past_days=1): fill from the hour of the
   // current reading, or the closest hour to it that has a value.
   val hour=c.optString("time").take(13)
   val nowIdx=(0 until n).firstOrNull{times!!.optString(it).take(13)>=hour}?:0
   fun hourlyNow(key:String):Double{
     val a=h?.optJSONArray(key)?:return Double.NaN
     return (0 until a.length()).filter{!a.optDouble(it,Double.NaN).isNaN()}.minByOrNull{kotlin.math.abs(it-nowIdx)}?.let{a.optDouble(it)}?:Double.NaN
   }
   val defaults=mapOf("temperature_2m" to 0.0,"relative_humidity_2m" to 50.0,
     "apparent_temperature" to Double.NaN,"is_day" to 1.0,"precipitation" to 0.0,
     "weather_code" to 0.0,"cloud_cover" to 50.0,"surface_pressure" to 1013.0,
     "wind_speed_10m" to 0.0,"wind_direction_10m" to 0.0,"wind_gusts_10m" to 0.0)
   for((k,def) in defaults){
     if(c.optDouble(k,Double.NaN).isNaN()){
       var v=hourlyNow(k)
       if(v.isNaN()&&k=="apparent_temperature") v=c.optDouble("temperature_2m",0.0)
       c.put(k,if(v.isNaN())def else v)
     }
   }
  }
  return j
 }
 private fun addShowers(o:JSONObject?,rain:String,showers:String){
  val s=o?.optJSONArray(showers)?:return; val r=o.optJSONArray(rain)
  if(r!=null) for(i in 0 until minOf(r.length(),s.length())){
   val more=s.optDouble(i,Double.NaN); if(more.isNaN()) continue
   r.put(i,kotlin.math.round((r.optDouble(i,0.0)+more)*100)/100)
  }
  o.remove(showers)
 }
 private fun cutBlank(o:JSONObject?,key:String){
  val ref=o?.optJSONArray(key)?:return
  var n=ref.length(); while(n>0&&ref.optDouble(n-1,Double.NaN).isNaN()) n--
  if(n==ref.length()) return
  for(k in o.keys().asSequence().toList()) o.optJSONArray(k)?.let{a->while(a.length()>n) a.remove(a.length()-1)}
 }
 fun forecast(p:Place,imperial:Boolean=false)=sanitize(get("https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}&forecast_days=14&past_days=1&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m&hourly=temperature_2m,apparent_temperature,weather_code,is_day,precipitation_probability,precipitation,rain,showers,snowfall,relative_humidity_2m,wind_speed_10m,wind_gusts_10m,cloud_cover,surface_pressure,visibility,dew_point_2m,uv_index,cape${modelParam()}&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min,sunrise,sunset,uv_index_max,precipitation_sum,rain_sum,showers_sum,snowfall_sum,precipitation_hours,precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant"))
 // ONE multi-location request for many cities (comma-separated lat/lon).
 // Fast swiping must never fire a request per city (Open-Meteo 429s).
 fun forecastAll(places:List<Place>,imperial:Boolean=false):List<JSONObject>{
  if(places.isEmpty()) return emptyList()
  val lats=places.joinToString(","){it.lat.toString()}; val lons=places.joinToString(","){it.lon.toString()}
  val a=getArray("https://api.open-meteo.com/v1/forecast?latitude=$lats&longitude=$lons&timezone=auto${if(imperial)"&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""}&forecast_days=14&past_days=1&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m&hourly=temperature_2m,apparent_temperature,weather_code,is_day,precipitation_probability,precipitation,rain,showers,snowfall,relative_humidity_2m,wind_speed_10m,wind_gusts_10m,cloud_cover,surface_pressure,visibility,dew_point_2m,uv_index,cape${modelParam()}&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min,sunrise,sunset,uv_index_max,precipitation_sum,rain_sum,showers_sum,snowfall_sum,precipitation_hours,precipitation_probability_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant")
  val out=(0 until a.length()).map{sanitize(a.getJSONObject(it))}
  if(out.isNotEmpty()&&out.all{(it.optJSONObject("daily")?.optJSONArray("time")?.length()?:0)==0}) throw java.io.IOException("This forecast model has no data right now")
  return out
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
 /** Converts a saved forecast between metric and imperial in place (temperatures
  *  and wind only: everything else is always stored metric). */
 private fun convertUnits(j:JSONObject,toImp:Boolean):JSONObject{
  fun conv(key:String,v:Double)=when{
   "temperature" in key||"dew_point" in key->if(toImp)v*9/5+32 else (v-32)*5/9
   "wind_speed" in key||"wind_gusts" in key->if(toImp)v*0.621371 else v/0.621371
   else->v }
  fun r(v:Double)=kotlin.math.round(v*10)/10
  for(block in listOf("current","hourly","daily")){
   val o=j.optJSONObject(block)?:continue
   for(k in o.keys().asSequence().toList()){
    if("temperature" !in k&&"dew_point" !in k&&"wind_speed" !in k&&"wind_gusts" !in k) continue
    val arr=o.optJSONArray(k)
    if(arr!=null) for(i in 0 until arr.length()){ val v=arr.optDouble(i,Double.NaN); if(!v.isNaN()) arr.put(i,r(conv(k,v))) }
    else { val v=o.optDouble(k,Double.NaN); if(!v.isNaN()) o.put(k,r(conv(k,v))) }
   }
  }
  return j
 }
 private class Hit(val key:String,val unit:String,val time:Long)
 // Cache lookup: this place in either unit (newest wins), otherwise the
 // NEAREST saved place within 25 km, because GPS coordinates move slightly
 // on every fix. Keys: cache_<lat>,<lon>_<met|imp>; older builds also wrote
 // an unsuffixed metric copy, which is still readable.
 private fun find(c:Context,p:Place,maxKm:Double=25.0):Hit?{
  val pr=store(c)
  fun at(coords:String):Hit?=listOf("_met" to "met","_imp" to "imp","" to "met").mapNotNull{(suffix,unit)->
    if(pr.getString("cache_$coords$suffix","").isNullOrBlank()) null
    else Hit("cache_$coords$suffix",unit,pr.getLong("cache_time_$coords$suffix",0L)) }.maxByOrNull{it.time}
  at(key(p))?.let{return it}
  var best:String?=null; var bestDist=maxKm
  for(k in pr.all.keys){
   if(!k.startsWith("cache_")||k.startsWith("cache_time_")) continue
   val coords=k.removePrefix("cache_").removeSuffix("_met").removeSuffix("_imp"); val a=coords.split(",")
   val la=a.getOrNull(0)?.toDoubleOrNull()?:continue; val lo=a.getOrNull(1)?.toDoubleOrNull()?:continue
   val dist=distKm(p.lat,p.lon,la,lo)
   if(dist<=bestDist){best=coords;bestDist=dist}
  }
  return best?.let{at(it)}
 }
 fun cached(c:Context,p:Place):JSONObject?{
  val hit=find(c,p)?:return null
  val text=store(c).getString(hit.key,"")!!; val want=unit(c)
  // Parsing a forecast takes several milliseconds, which is a dropped frame in
  // the middle of a swipe, so keep each parsed until its saved text changes.
  synchronized(parsed){parsed[hit.key]}?.let{if(it.text===text&&it.unit==want)return it.json}
  val j=runCatching{JSONObject(text)}.getOrNull()?.takeIf{it.has("current")}?:return null
  val out=sanitize(if(hit.unit==want) j else convertUnits(j,want=="imp"))
  synchronized(parsed){parsed[hit.key]=Parsed(text,want,out)}
  return out
 }
 private class Parsed(val text:String,val unit:String,val json:JSONObject)
 private val parsed=object:LinkedHashMap<String,Parsed>(16,.75f,true){
  override fun removeEldestEntry(e:MutableMap.MutableEntry<String,Parsed>)=size>40
 }
 fun cacheTime(c:Context,p:Place):Long=find(c,p)?.time?:0L
 fun cacheAgeMs(c:Context,p:Place):Long{
  // A neighbouring town may fill the screen for a moment, but it never counts as
  // this town's own fresh forecast. 3 km still allows for GPS moving a little.
  val t=find(c,p,3.0)?.time?:0L
  return if(t>0) System.currentTimeMillis()-t else Long.MAX_VALUE
 }
 /** Slow (writes the whole forecast): never call it on the main thread. */
 fun storeCache(c:Context,p:Place,j:JSONObject,imp:Boolean,tidy:Boolean=true){
  val u=unit(c,imp); val other=if(u=="imp")"met" else "imp"; val now=System.currentTimeMillis(); val k=key(p)
  val text=j.toString()
  synchronized(parsed){parsed["cache_${k}_$u"]=Parsed(text,u,j)}
  prefs(c).edit().putLong("last_updated",now).apply()
  store(c).edit().putString("cache_${k}_$u",text).putLong("cache_time_${k}_$u",now)
   .remove("cache_${k}_$other").remove("cache_time_${k}_$other")
   .remove("cache_$k").remove("cache_time_$k").remove("cache").apply()
  if(tidy)prune(c,k)
 }
 // Every GPS move creates a new place. Keep saved cities, widget cities and
 // the current place; of the rest keep only the few newest.
 private const val KEEP_OTHER=6
 @Synchronized fun prune(c:Context,justStored:String=""){
  val pr=prefs(c); val all=pr.all
  fun coords(entry:Any?)=(entry as? String)?.split("|")?.takeIf{it.size==3}?.let{a->a[1].toDoubleOrNull()?.let{la->a[2].toDoubleOrNull()?.let{lo->"$la,$lo"}}}
  val keep=mutableSetOf(justStored,key(place(c)))
  (all["cities_ordered"] as? String)?.lines()?.forEach{coords(it)?.let(keep::add)}
  for((k,v) in all) if(k=="gps_city"||k.startsWith("widget_city_")) coords(v)?.let(keep::add)
  val newest=mutableMapOf<String,Long>(); val owned=mutableMapOf<String,MutableList<String>>()
  val prefixes=listOf("cache_time_","cache_","air_cache_time_","air_cache_","wxWarningTime:","wxWarning:","aqLast:","aqTime:","obs:")
  for((k,v) in all+store(c).all){
   val pre=prefixes.firstOrNull{k.startsWith(it)}?:continue
   var at=k.removePrefix(pre).removeSuffix("_met").removeSuffix("_imp")
   if(pre.startsWith("aq")) at=at.replace(':',',')
   if(at.split(",").let{it.size!=2||it.any{n->n.toDoubleOrNull()==null}}) continue
   owned.getOrPut(at){mutableListOf()}+=k
   if(v is Long) newest[at]=maxOf(newest[at]?:0L,v)
  }
  val drop=owned.keys.filter{it !in keep}.sortedByDescending{newest[it]?:0L}.drop(KEEP_OTHER)
  if(drop.isEmpty()) return
  val e=pr.edit(); val s=store(c).edit(); for(d in drop) owned.getValue(d).forEach{e.remove(it);s.remove(it)}; e.apply(); s.apply()
 }
 fun airQualityLight(p:Place)=get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${p.lat}&longitude=${p.lon}&current=us_aqi,pm2_5,pm10&hourly=us_aqi&forecast_days=2&timezone=auto")
 /** Everything the air quality page shows: each pollutant, its own AQI and five days ahead. */
 fun airQualityDetail(p:Place)=get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${p.lat}&longitude=${p.lon}&current=us_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,sulphur_dioxide,carbon_monoxide,us_aqi_pm2_5,us_aqi_pm10,us_aqi_ozone,us_aqi_nitrogen_dioxide,us_aqi_sulphur_dioxide,us_aqi_carbon_monoxide&hourly=us_aqi&forecast_days=5&timezone=auto")
 fun airQuality(p:Place)=get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${p.lat}&longitude=${p.lon}&current=us_aqi,pm2_5,pm10&hourly=us_aqi,uv_index,grass_pollen,birch_pollen,ragweed_pollen&past_days=1&forecast_days=7&timezone=auto")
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
    // A district keeps its own name: Scarborough, not Toronto.
    val own=if(x.optString("category") in listOf("place","boundary"))x.optString("name") else ""
    val town=f("city","town","village","municipality")
    val name=own.ifBlank{""}.ifBlank{f("city","town","village","hamlet","municipality","suburb","neighbourhood","county")}.ifBlank{x.optString("name")}.ifBlank{x.optString("display_name").substringBefore(",")}
    val region=f("state","province","region","county"); val country=f("country")
    val label=listOf(name,town,region,country).filter{it.isNotBlank()}.distinct().joinToString(", ")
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
 /** Saved forecasts and air quality, in their own file: every settings change
  *  rewrites the settings file, which used to hold all of this too. */
 fun store(c:Context)=c.getSharedPreferences("weather_cache",0)
 /** Moves what older versions kept in the settings file. Runs once. */
 fun moveCache(c:Context){
  val pr=prefs(c); if(pr.getBoolean("cache_moved",false)) return
  val e=pr.edit(); val s=store(c).edit()
  for((k,v) in pr.all) if(k.startsWith("cache_")||k.startsWith("air_cache_")){
   when(v){is String->s.putString(k,v);is Long->s.putLong(k,v)}; e.remove(k)
  }
  s.apply(); e.putBoolean("cache_moved",true).apply()
 }
 fun place(c:Context):Place { val p=prefs(c); var name=p.getString("name","Brampton")!!; if(name=="My Location"){ val cached=p.getString("gps_city","")?.split("|"); if(cached!=null&&cached.size==3&&cached[0].isNotBlank()) name="My Location (${cached[0]})" }; return Place(name,p.getString("lat","43.7315")!!.toDouble(),p.getString("lon","-79.7624")!!.toDouble()) }
 // "My Location" -> "My Location (City)" using the cached GPS city, so
 // stale saved entries never show without the actual place name.
 fun displayPlace(c:Context,p:Place):Place{ if(p.name!="My Location") return p; val cached=prefs(c).getString("gps_city","")?.split("|"); return if(cached!=null&&cached.size==3&&cached[0].isNotBlank()&&kotlin.math.abs(cached[1].toDouble()-p.lat)<0.05&&kotlin.math.abs(cached[2].toDouble()-p.lon)<0.05) Place("My Location (${cached[0]})",p.lat,p.lon) else p }
 fun isGpsName(name:String):Boolean{val n=name.substringBefore(",").trim();return n=="My Location"||n.startsWith("My Location (")}
 fun placeKey(lat:Double,lon:Double)="%.2f,%.2f".format(java.util.Locale.US,lat,lon)
 fun nameKey(name:String)=name.substringBefore(",").lowercase().replace(Regex("[^a-z0-9]"),"")
 // Latest station reading, shared so the home screen, city list and widgets agree.
 fun saveObserved(c:Context,p:Place,o:Observed?){
  val e=prefs(c).edit(); val k="obs:"+key(p)
  if(o==null||o.distKm>75.0) e.remove(k)
  else e.putString(k,JSONObject().put("t",o.tempC?:JSONObject.NULL).put("code",o.code).put("text",o.condition).put("at",System.currentTimeMillis()).toString())
  e.apply()
 }
 class Reading(val temp:Int?,val code:Int,val text:String)
 fun observed(c:Context,p:Place):Reading?{
  val j=runCatching{JSONObject(prefs(c).getString("obs:"+key(p),"")!!)}.getOrNull()?:return null
  if(System.currentTimeMillis()-j.optLong("at") !in 0L..3600000L) return null
  val t=j.optDouble("t",Double.NaN).takeIf{it.isFinite()}?.let{if(Units.imperial(c))it*9/5+32 else it}
  return Reading(t?.let{kotlin.math.round(it).toInt()},j.optInt("code"),j.optString("text"))
 }
 // Only a completed check may say "nothing active".
 fun saveWarning(c:Context,p:Place,check:AlertCheck){
  val top=check.alerts.firstOrNull{!it.nearby}?.title?.substringBefore(" —")
  if(top==null&&check.state!=AlertState.OK) return
  prefs(c).edit().putString("wxWarning:"+key(p),top?:"").putLong("wxWarningTime:"+key(p),System.currentTimeMillis()).apply()
 }
 /** Null = not checked recently, empty = checked and clear. */
 fun warning(c:Context,p:Place):String?=prefs(c).let{pr->
  if(System.currentTimeMillis()-pr.getLong("wxWarningTime:"+key(p),0L)<5400000L)pr.getString("wxWarning:"+key(p),"") else null}
 /** Same saved city: same ~1 km spot, or same name within 25 km. London, Ontario
  *  and London, England are different places. */
 fun samePlace(a:Place,b:Place)=placeKey(a.lat,a.lon)==placeKey(b.lat,b.lon)||
  (nameKey(a.name).isNotBlank()&&nameKey(a.name)==nameKey(b.name)&&distKm(a.lat,a.lon,b.lat,b.lon)<=25.0)
 fun parseEntry(e:String):Place?{ val a=e.split("|"); if(a.size!=3) return null
  return Place(a[0],a[1].toDoubleOrNull()?:return null,a[2].toDoubleOrNull()?:return null) }
 // Drops duplicates and GPS entries (My Location is pinned separately, never
 // saved); keeps the first occurrence so the order is stable.
 fun dedupeSaved(entries:List<String>):List<String>{
  val seen=mutableListOf<Place>(); val out=mutableListOf<String>()
  for(e in entries){
   val p=parseEntry(e)?:continue
   if(isGpsName(p.name)||seen.any{samePlace(it,p)}) continue
   seen+=p; out+=e
  }
  return out
 }
 fun save(c:Context,p:Place){ prefs(c).edit().putString("name",p.name).putString("lat",p.lat.toString()).putString("lon",p.lon.toString()).apply() }
 fun aqiLabel(aqi:Double)=when{aqi<=50->"Good";aqi<=100->"Moderate";aqi<=150->"Unhealthy for sensitive groups";aqi<=200->"Unhealthy";aqi<=300->"Very unhealthy";else->"Hazardous"}
 /** Rounded value, or null when the provider sent none (NaN cannot be rounded). */
 fun whole(a:org.json.JSONArray?,i:Int):Int?=a?.optDouble(i,Double.NaN)?.takeIf{it.isFinite()}?.let{kotlin.math.round(it).toInt()}
 fun loadModel(c:Context){ var m=prefs(c).getString("wx_model","best_match"); if(m=="ecmwf_aifs025"){m="ecmwf_aifs025_single";prefs(c).edit().putString("wx_model",m).apply()}; if(MODELS.any{it.first==m}) selectedModel=m!! }
 fun condition(code:Int)=when(code){0->"Clear";1->"Mostly clear";2->"Partly cloudy";3->"Overcast";45,48->"Fog";56,57->"Freezing drizzle";66,67->"Freezing rain";in 51..57->"Drizzle";in 61..67,in 80..82->"Rain";in 71..77,85,86->"Snow";in 95..99->"Thunderstorms";else->"Unknown"}
 fun symbol(code:Int,day:Boolean=true)=when(code){0,1->if(day) "☀︎" else "☾︎";2->if(day) "⛅︎" else "☾︎";3,45,48->"☁︎";in 71..77,85,86->"❄︎";in 95..99->"ϟ︎";else->"☂︎"}
}
