package com.skyglass.weather
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.*

// ---------- Severe weather alerts (Environment Canada + NWS, real feeds) ----------
data class WxAlert(val id:String,val title:String,val area:String,val source:String,val severity:String="")
object Alerts {
 fun fetchFor(places:List<Place>):List<WxAlert>{
  val out=mutableListOf<WxAlert>()
  for(p in places.distinctBy{"${it.lat},${it.lon}"}.take(8)){
   // Environment Canada (MSC GeoMet OGC API, weather-alerts collection).
   runCatching{
    val bbox="${p.lon-0.4},${p.lat-0.4},${p.lon+0.4},${p.lat+0.4}"
    val j=Data.get("https://api.weather.gc.ca/collections/weather-alerts/items?bbox=$bbox&f=json&limit=20")
    val feats=j.optJSONArray("features")
    for(i in 0 until (feats?.length()?:0)){
     val f=feats!!.optJSONObject(i)?:continue
     val pr=f.optJSONObject("properties")?:continue
     val status=pr.optString("status_en",pr.optString("status",""))
     if(status.contains("ended",true)||status.contains("cancel",true)) continue
     val title=listOf("alert_name_en","name_en","event_en","title_en","alert_type_en","type_en").firstNotNullOfOrNull{pr.optString(it).ifBlank{null}} ?: "Weather alert"
     val area=listOf("area_name_en","area_en","region_en","location_en").firstNotNullOfOrNull{pr.optString(it).ifBlank{null}} ?: p.name.substringBefore(",")
     val id=f.optString("id").ifBlank{pr.optString("alert_id").ifBlank{"$title|$area"}}
     out+=WxAlert("ec:$id","$title — ${p.name.substringBefore(",")}",area,"Environment Canada",pr.optString("severity_en",pr.optString("severity")))
    }
   }
   // US National Weather Service (point must be in the US; errors ignored).
   runCatching{
    val j=Data.get("https://api.weather.gov/alerts/active?point=${p.lat},${p.lon}")
    val feats=j.optJSONArray("features")
    for(i in 0 until (feats?.length()?:0)){
     val pr=feats!!.optJSONObject(i)?.optJSONObject("properties")?:continue
     val event=pr.optString("event").ifBlank{"Weather alert"}
     out+=WxAlert("nws:"+pr.optString("id").ifBlank{"$event|${p.name}"},"$event — ${p.name.substringBefore(",")}",pr.optString("areaDesc"),"National Weather Service",pr.optString("severity"))
    }
   }
  }
  return out.distinctBy{(it.title.substringBefore(" —").trim()+"|"+it.area.trim()).lowercase()}
 }
 // True only if a notification was actually posted. Dedupe is recorded
 // AFTER posting, so an alert seen as an in-app banner (or while permission
 // was denied) still gets its notification later.
 fun canPost(ctx:Context):Boolean{
  if(android.os.Build.VERSION.SDK_INT>=33&&ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) return false
  val nm=ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
  return nm.areNotificationsEnabled()
 }
 @android.annotation.SuppressLint("MissingPermission")
 private fun notifyNow(ctx:Context,key:String,title:String,text:String,precip:Boolean=false):Boolean{
  if(!canPost(ctx)) return false
  val nm=ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
  nm.createNotificationChannel(NotificationChannel("weather_alerts","Weather alerts",NotificationManager.IMPORTANCE_HIGH).apply{description="Severe weather alerts"})
  // Rain/snow start+end: own channel so the small ding applies even
  // for users whose older alerts channel already exists.
  val ding=android.net.Uri.parse("android.resource://"+ctx.packageName+"/"+R.raw.ding)
  nm.createNotificationChannel(NotificationChannel("precip_alerts","Rain & snow starting/ending",NotificationManager.IMPORTANCE_HIGH).apply{
   description="Rain and snow starting and ending, with times"
   setSound(ding,android.media.AudioAttributes.Builder()
    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
   vibrationPattern=longArrayOf(0,60)
  })
  val intent=PendingIntent.getActivity(ctx,0,Intent(ctx,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
  val n=NotificationCompat.Builder(ctx,if(precip)"precip_alerts" else "weather_alerts")
   .setSmallIcon(R.drawable.ic_stat_cloud).setColor(0xFF4DA3FF.toInt())
   .setContentTitle(title).setContentText(text)
   .setStyle(NotificationCompat.BigTextStyle().bigText(text))
   .setContentIntent(intent).setAutoCancel(true).build()
  return runCatching{ nm.notify(key.hashCode(),n); true }.getOrDefault(false)
 }
 @Synchronized fun post(ctx:Context,key:String,title:String,text:String,precip:Boolean=false):Boolean{
  val prefs=Data.prefs(ctx)
  // v2 namespace: ids recorded by older builds (possibly never posted) get a fresh chance.
  val seen=prefs.getStringSet("notified_ids_v2",emptySet())!!.toMutableSet()
  if(key in seen) return false
  if(!notifyNow(ctx,key,title,text,precip)) return false
  val order=org.json.JSONArray(prefs.getString("notice_order","[]")?:"[]")
  if(order.length()==0)seen.forEach{order.put(it)}
  order.put(key);seen.add(key)
  while(order.length()>300)seen.remove(order.remove(0).toString())
  prefs.edit().putString("notice_order",order.toString()).apply()
  prefs.edit().putStringSet("notified_ids_v2",seen).apply()
  return true
 }
 fun postTest(ctx:Context):Boolean=notifyNow(ctx,"test:"+System.currentTimeMillis(),
  "GlassSky Weather test","Notifications are working — rain/snow starting and ending alerts arrive with this small ding.",precip=true)
}

// ---------- Rain starting soon (Open-Meteo minutely_15) ----------
data class HourOutlook(val first:Int?,val second:List<Double>,val kind:String,val end:Int?)
fun precipNextHour(p:Place):HourOutlook{
 val m=Data.get("https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}&timeformat=unixtime&minutely_15=precipitation,snowfall,rain,weather_code&forecast_days=2").getJSONObject("minutely_15")
 val times=m.getJSONArray("time")
 val now=System.currentTimeMillis()/60000*60
 // Each 15-minute total covers the interval ending at its timestamp.
 val slots=(0 until 60).map{minute->(0 until times.length()).first{times.getLong(it)>now+minute*60}}
 fun values(key:String)=slots.map{m.getJSONArray(key).getDouble(it)/15.0}
 val liquid=values("precipitation")
 val snow=values("snowfall")
 val icy=slots.any{m.optJSONArray("weather_code")?.optInt(it) in listOf(56,57,66,67)}
 val kind=when{icy->"Freezing precipitation";snow.sum()>0&&values("rain").sum()>0->"Mixed precipitation";snow.sum()>0->"Snow";else->"Rain"}
 val series=if(kind=="Snow")snow else liquid
 val begin=series.indexOfFirst{it>0}
 val end=if(begin>=0)(begin+1 until 60).firstOrNull{series[it]<=0} else null
 return HourOutlook(begin.takeIf{it>0},series,kind,end)
}
fun rainStartingInMinutes(p:Place):Int?=precipNextHour(p).first

// Rain AND snow, starting AND ending, with clock times (Open-Meteo
// minutely_15). Returns (dedupe key, title, text) events worth posting
// now: a start or end within the next ~45 minutes. Worker runs every
// ~30 min, so the window overlaps checks; dedupe keys stop repeats.
fun precipEvents(p:Place):List<Triple<String,String,String>>{
 val j=Data.get("https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}&timezone=auto&current=precipitation,rain,snowfall,weather_code&minutely_15=precipitation,rain,snowfall,weather_code&forecast_days=2")
 val cur=j.optJSONObject("current")?:return emptyList()
 val m=j.optJSONObject("minutely_15")?:return emptyList()
 val times=m.optJSONArray("time")?:return emptyList()
 val precip=m.optJSONArray("precipitation")?:return emptyList()
 val rain=m.optJSONArray("rain"); val snow=m.optJSONArray("snowfall"); val codes=m.optJSONArray("weather_code")
 val now=cur.optString("time")
 val start=(0 until times.length()).firstOrNull{times.optString(it)>=now}?:return emptyList()
 fun wet(i:Int)=precip.optDouble(i,0.0)>0.05||(snow?.optDouble(i,0.0)?:0.0)>0.05
 fun kind(i:Int):String{
  val code=codes?.optInt(i,-1)?:-1
  return if((snow?.optDouble(i,0.0)?:0.0)>0.05||code in 71..77||code in 85..86) "Snow" else "Rain"
 }
 fun clock(i:Int):String{
  val hhmm=times.optString(i).takeLast(5)
  val h=hhmm.substringBefore(":").toIntOrNull()?:return hhmm
  val min=hhmm.substringAfter(":")
  return "${if(h%12==0)12 else h%12}:$min ${if(h<12)"AM" else "PM"}"
 }
 val city=p.name.substringBefore(",")
 val out=mutableListOf<Triple<String,String,String>>()
 val horizon=min(start+3,times.length()-1) // starts/ends within ~45 min
 if(wet(start)){
  // Currently precipitating: warn when it is expected to end.
  val end=(start+1..min(start+16,times.length()-1)).firstOrNull{!wet(it)}
  if(end!=null&&end<=horizon+1){
   val k=kind(start)
   out+=Triple("precip-end:${p.name}:${times.optString(end)}",
    "${if(k=="Snow")"❄" else "🌧"} $k ending around ${clock(end)}",
    "$k in $city is expected to end around ${clock(end)} (Open-Meteo).")
  }
 } else {
  val begin=(start..horizon).firstOrNull{wet(it)}
  if(begin!=null){
   val k=kind(begin)
   val end=(begin+1..min(begin+16,times.length()-1)).firstOrNull{!wet(it)}
   val mins=(begin-start)*15
   out+=Triple("precip-start:${p.name}:${times.optString(begin)}",
    "${if(k=="Snow")"❄" else "🌧"} $k starting ${if(mins<=0)"now" else "in ~$mins min"} (${clock(begin)})",
    "$k expected in $city from about ${clock(begin)}"+
     (if(end!=null)" until about ${clock(end)}" else "")+" (Open-Meteo).")
  }
 }
 return out
}

// ---------- Winter extras ----------
@Composable fun WinterCard(h:JSONObject,c:JSONObject){
 val imp=Units.imperial(androidx.compose.ui.platform.LocalContext.current)
 val times=h.optJSONArray("time"); val now=c.optString("time").take(13)
 val start=(0 until (times?.length()?:0)).firstOrNull{times!!.optString(it).take(13)==now}?:0
 var snow24=0.0; var freezeHours=0; var snowHours=0
 for(i in start until min(start+24,times?.length()?:0)){
  snow24+=h.optJSONArray("snowfall")?.optDouble(i,0.0)?:0.0
  val code=h.num("weather_code",i)
  if(code in listOf(56,57,66,67)) freezeHours++
  if(code in 71..77||code in 85..86) snowHours++
 }
 InfoTile("WINTER · NEXT 24 HOURS","Snow ${Units.snowCm(snow24,imp)}"+if(freezeHours>0)" · ⚠ freezing rain" else "",defaultExpanded=snow24>0||freezeHours>0){
  if(snow24>0)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
   for(span in listOf(3,6,12,24)){
    val amounts=(start until start+span).mapNotNull{h.optJSONArray("snowfall")?.optDouble(it)?.takeIf{v->v.isFinite()}}
    Column{Text("+${span}h",fontSize=12.sp);Text(if(amounts.size==span)Units.snowCm(amounts.sum(),imp) else "—",fontSize=13.sp)}
   }
  }
  if(snow24>0)Text("Snowfall: ${Units.snowCm(snow24,imp)}${if(snowHours>0)" over ~$snowHours h" else ""}",fontSize=18.sp)
  Text(when{freezeHours>=3->"⚠ Freezing-rain risk: HIGH ($freezeHours h forecast) — icy roads likely"
            freezeHours>0->"⚠ Freezing-rain risk: possible ($freezeHours h forecast)"
            else->"Freezing-rain risk: none forecast"},fontSize=16.sp,
       color=if(freezeHours>0)LocalWx.current.warn else LocalWx.current.fg)
 }
}

// ---------- Share a weather card image ----------
fun shareWeatherCard(ctx:Context,place:String,temp:Int,cond:String,hi:Int,lo:Int){
 val bmp=Bitmap.createBitmap(1080,1080,Bitmap.Config.ARGB_8888)
 val cv=Canvas(bmp)
 val bg=Paint().apply{shader=LinearGradient(0f,0f,0f,1080f,0xFF1E5FB8.toInt(),0xFF7FB2E8.toInt(),Shader.TileMode.CLAMP)}
 cv.drawRect(0f,0f,1080f,1080f,bg)
 val white=Paint().apply{color=0xFFFFFFFF.toInt();isAntiAlias=true;textAlign=Paint.Align.CENTER}
 white.textSize=64f; cv.drawText(place,540f,220f,white)
 white.textSize=300f; white.isFakeBoldText=false; cv.drawText("$temp°",540f,560f,white)
 white.textSize=72f; cv.drawText(cond,540f,680f,white)
 white.textSize=56f; cv.drawText("H: $hi°   L: $lo°",540f,790f,white)
 white.textSize=40f; white.alpha=200; cv.drawText("GlassSky Weather",540f,990f,white)
 val dir=File(ctx.cacheDir,"shared").apply{mkdirs()}
 val file=File(dir,"glasssky-card.png")
 FileOutputStream(file).use{bmp.compress(Bitmap.CompressFormat.PNG,100,it)}
 val uri=FileProvider.getUriForFile(ctx,ctx.packageName+".fileprovider",file)
 val send=Intent(Intent.ACTION_SEND).apply{type="image/png";putExtra(Intent.EXTRA_STREAM,uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)}
 ctx.startActivity(Intent.createChooser(send,"Share weather"))
}

// ---------- Trucker route weather + sleep-stop planner ----------
private fun haversineKm(aLat:Double,aLon:Double,bLat:Double,bLon:Double):Double{
 val dLat=Math.toRadians(bLat-aLat); val dLon=Math.toRadians(bLon-aLon)
 val s=sin(dLat/2).pow(2)+cos(Math.toRadians(aLat))*cos(Math.toRadians(bLat))*sin(dLon/2).pow(2)
 return 6371.0*2*asin(sqrt(s))
}
private fun reverseCity(lat:Double,lon:Double):String=runCatching{
 val j=Data.get("https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=$lat&longitude=$lon&localityLanguage=en")
 j.optString("city").ifBlank{j.optString("locality")}.ifBlank{j.optString("principalSubdivision")}
}.getOrDefault("")

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RouteDialog(onDismiss:()->Unit){
 val ctx=LocalContext.current; val prefs=remember{Data.prefs(ctx)}
 val imperial=remember{prefs.getBoolean("imperial",false)}
 var speed by remember{mutableFloatStateOf(prefs.getFloat("route_speed_kmh",90f))}
 var startNow by remember{mutableStateOf(prefs.getBoolean("route_start_now",true))}
 var startHour by remember{mutableIntStateOf(prefs.getInt("route_start_hour",8))}
 var startMinute by remember{mutableIntStateOf(prefs.getInt("route_start_minute",0))}
 var showTimePicker by remember{mutableStateOf(false)}
 fun startEpochSec():Long{
  if(startNow) return System.currentTimeMillis()/1000
  val cal=java.util.Calendar.getInstance()
  cal.set(java.util.Calendar.HOUR_OF_DAY,startHour); cal.set(java.util.Calendar.MINUTE,startMinute); cal.set(java.util.Calendar.SECOND,0)
  if(cal.timeInMillis<=System.currentTimeMillis()) cal.add(java.util.Calendar.DAY_OF_YEAR,1)
  return cal.timeInMillis/1000
 }
 fun fmtClock(epochSec:Long):String=java.text.SimpleDateFormat("EEE h:mm a",java.util.Locale.ENGLISH).format(java.util.Date(epochSec*1000))
 var startQ by remember{mutableStateOf("")}; var destQ by remember{mutableStateOf("")}
 var start by remember{mutableStateOf<Place?>(null)}; var dest by remember{mutableStateOf<Place?>(null)}
 var startRes by remember{mutableStateOf(emptyList<Place>())}; var destRes by remember{mutableStateOf(emptyList<Place>())}
 var hours by remember{mutableFloatStateOf(9f)}
 var result by remember{mutableStateOf("")}; var busy by remember{mutableStateOf(false)}
 var savedRoutes by remember{mutableStateOf(prefs.getString("saved_routes","")!!.split("\n").filter{it.isNotBlank()})}
 fun planWith(s:Place,d:Place){
  busy=true; result="Planning route…"
  Thread{
   val txt=runCatching{ planRoute(s,d,hours.roundToInt(),speed.toDouble(),startEpochSec(),imperial) }.getOrElse{"Route failed: ${it.message}. Check connection and try again."}
   android.os.Handler(android.os.Looper.getMainLooper()).post{ result=txt; busy=false }
  }.start()
 }
 LaunchedEffect(startQ){ if(startQ.length>=2&&start==null){delay(400);startRes=runCatching{withContext(Dispatchers.IO){Data.search(startQ)}}.getOrDefault(emptyList())} }
 LaunchedEffect(destQ){ if(destQ.length>=2&&dest==null){delay(400);destRes=runCatching{withContext(Dispatchers.IO){Data.search(destQ)}}.getOrDefault(emptyList())} }
 Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
  Column(Modifier.fillMaxSize().background(Color(0xFF141B33)).systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)){
   Row(Modifier.fillMaxWidth()){Text("🚛 Route & sleep-stop planner",Modifier.weight(1f),color=Color.White,fontSize=20.sp);TextButton(onClick=onDismiss){Text("Done")}}
   Text("Weather along your highway route and where you'll likely reach to sleep. Pick your start time and average speed — estimates use those.",color=Color.White.copy(alpha=.75f),fontSize=13.sp)
   Spacer(Modifier.height(12.dp))
   OutlinedTextField(startQ,{startQ=it;start=null},label={Text("Start city")},singleLine=true,modifier=Modifier.fillMaxWidth())
   for(p in startRes.take(4)) TextButton(onClick={start=p;startQ=p.name;startRes=emptyList()}){Text(p.name,color=Color.White)}
   OutlinedTextField(destQ,{destQ=it;dest=null},label={Text("Destination city")},singleLine=true,modifier=Modifier.fillMaxWidth())
   for(p in destRes.take(4)) TextButton(onClick={dest=p;destQ=p.name;destRes=emptyList()}){Text(p.name,color=Color.White)}
   Spacer(Modifier.height(8.dp))
   Text("Driving today: ${hours.roundToInt()} hours (~${Units.distKm((hours*speed).toDouble(),imperial)})",color=Color.White,fontSize=16.sp)
   Slider(hours,{hours=it},valueRange=1f..14f,steps=12)
   Text("Average speed: ${if(imperial) "${(speed*0.621371).roundToInt()} mph" else "${speed.roundToInt()} km/h"}",color=Color.White,fontSize=16.sp)
   Slider(speed,{speed=it;prefs.edit().putFloat("route_speed_kmh",it).apply()},valueRange=60f..110f,steps=9)
   Text("Start time",color=Color.White,fontSize=16.sp)
   Row{
    FilterChip(selected=startNow,onClick={startNow=true;prefs.edit().putBoolean("route_start_now",true).apply()},label={Text("Start now")})
    Spacer(Modifier.width(8.dp))
    FilterChip(selected=!startNow,onClick={showTimePicker=true},label={Text(if(startNow)"Choose time…" else "🕐 ${fmtClock(startEpochSec())}")})
   }
   if(showTimePicker){
    val tpState=rememberTimePickerState(initialHour=startHour,initialMinute=startMinute,is24Hour=false)
    AlertDialog(onDismissRequest={showTimePicker=false},title={Text("Driving start time")},text={TimePicker(state=tpState)},confirmButton={TextButton(onClick={startHour=tpState.hour;startMinute=tpState.minute;startNow=false;prefs.edit().putBoolean("route_start_now",false).putInt("route_start_hour",startHour).putInt("route_start_minute",startMinute).apply();showTimePicker=false}){Text("Set start time")}},dismissButton={TextButton(onClick={showTimePicker=false}){Text("Cancel")}})
   }
   if(savedRoutes.isNotEmpty()){
    Spacer(Modifier.height(10.dp))
    Text("Saved routes — tap to recheck weather now",color=Color.White,fontSize=16.sp)
    for(entry in savedRoutes){
     val f=entry.split("\t")
     if(f.size==6) Row(verticalAlignment=Alignment.CenterVertically){
      TextButton(onClick={
       val s=Place(f[0],f[1].toDouble(),f[2].toDouble()); val d=Place(f[3],f[4].toDouble(),f[5].toDouble())
       start=s; dest=d; startQ=s.name; destQ=d.name; planWith(s,d)
      },modifier=Modifier.weight(1f)){Text("${f[0].substringBefore(",")} → ${f[3].substringBefore(",")}",color=Color(0xFF7FC4FF))}
      TextButton(onClick={savedRoutes=savedRoutes-entry;prefs.edit().putString("saved_routes",savedRoutes.joinToString("\n")).apply()}){Text("Remove")}
     }
    }
   }
   if(start!=null&&dest!=null){
    TextButton(onClick={
     val entry=listOf(start!!.name,start!!.lat.toString(),start!!.lon.toString(),dest!!.name,dest!!.lat.toString(),dest!!.lon.toString()).joinToString("\t")
     if(entry !in savedRoutes){savedRoutes=savedRoutes+entry;prefs.edit().putString("saved_routes",savedRoutes.joinToString("\n")).apply()}
     result="Route saved. Tap it above any time to recheck."
    }){Text("☆ Save this route")}
   }
   Button(onClick={
    val s=start; val d=dest
    if(s==null||d==null){result="Pick a start and destination from the search results first.";return@Button}
    busy=true; result="Planning route…"
    // IO work; state updated on main via withContext in a fresh scope.
    Thread{
     val txt=runCatching{ planRoute(s,d,hours.roundToInt(),speed.toDouble(),startEpochSec(),imperial) }.getOrElse{"Route failed: ${it.message}. Check connection and try again."}
     android.os.Handler(android.os.Looper.getMainLooper()).post{ result=txt; busy=false }
    }.start()
   },enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(if(busy)"Planning…" else "Plan route & tonight's stop")}
   Spacer(Modifier.height(12.dp))
   Text(result,color=Color.White,fontSize=15.sp,lineHeight=22.sp)
  }
 }
}

fun planRoute(start:Place,dest:Place,driveHours:Int,speedKmh:Double,startSec:Long,imperial:Boolean=false,onRisk:((String)->Unit)?=null):String{
 val route=Data.get("https://router.project-osrm.org/route/v1/driving/${start.lon},${start.lat};${dest.lon},${dest.lat}?overview=full&geometries=geojson")
 val r0=route.optJSONArray("routes")?.optJSONObject(0) ?: throw Exception("no route found")
 val totalKm=r0.optDouble("distance")/1000.0
 val coords=r0.optJSONObject("geometry")?.optJSONArray("coordinates") ?: throw Exception("no route geometry")
 // Cumulative distance along the route.
 val pts=mutableListOf<Triple<Double,Double,Double>>() // lat, lon, km from start
 var acc=0.0; var pLat=start.lat; var pLon=start.lon
 for(i in 0 until coords.length()){
  val c=coords.optJSONArray(i)?:continue
  val lon=c.optDouble(0); val lat=c.optDouble(1)
  if(i>0) acc+=haversineKm(pLat,pLon,lat,lon)
  pts+=Triple(lat,lon,acc); pLat=lat; pLon=lon
 }
 fun pointAt(km:Double):Pair<Double,Double>{
  val t=km.coerceIn(0.0,acc)
  val idx=pts.indexOfFirst{it.third>=t}.let{if(it<0)pts.lastIndex else it}
  return pts[idx].first to pts[idx].second
 }
 val sleepKm=min(driveHours*speedKmh,totalKm)
 val sampleKms=(mutableListOf(0.0).apply{
  var k=100.0; while(k<totalKm){add(k);k+=100.0}
  add(sleepKm); add(totalKm)
 }).distinct().sorted()
 val lats=sampleKms.joinToString(","){pointAt(it).first.toString()}
 val lons=sampleKms.joinToString(","){pointAt(it).second.toString()}
 val fc=Data.getArray("https://api.open-meteo.com/v1/forecast?latitude=$lats&longitude=$lons&hourly=temperature_2m,precipitation,snowfall,wind_gusts_10m,wind_direction_10m,relative_humidity_2m,weather_code,visibility&forecast_days=3&timeformat=unixtime&timezone=auto")
 val nowSec=startSec
 val sb=StringBuilder()
 sb.appendLine("${start.name.substringBefore(",")} → ${dest.name.substringBefore(",")}: ${Units.distKm(totalKm,imperial)}, ~${"%.1f".format(totalKm/speedKmh)} h driving at ${Units.speedKmh(speedKmh,imperial)} average")
 sb.appendLine("Depart ${java.text.SimpleDateFormat("EEE h:mm a",java.util.Locale.ENGLISH).format(java.util.Date(startSec*1000))} · Sleep-stop ETA ${java.text.SimpleDateFormat("EEE h:mm a",java.util.Locale.ENGLISH).format(java.util.Date((startSec+(sleepKm/speedKmh*3600).toLong())*1000))}")
 sb.appendLine()
 sampleKms.forEachIndexed{idx,km->
  val loc=fc.optJSONObject(idx)?:return@forEachIndexed
  val h=loc.optJSONObject("hourly")?:return@forEachIndexed
  val times=h.optJSONArray("time")?:return@forEachIndexed
  val arrive=nowSec+(km/speedKmh*3600).toLong()
  if(times.length()==0||arrive<times.optLong(0)||arrive>=times.optLong(times.length()-1)+3600L){
   sb.appendLine(Units.distKm(km,imperial)+" · ETA outside forecast coverage")
   return@forEachIndexed
  }
  var ti=0; for(i in 0 until times.length()) if(times.optLong(i)<=arrive) ti=i
  val temp=h.optJSONArray("temperature_2m")?.optDouble(ti,0.0)?:0.0
  val precip=h.optJSONArray("precipitation")?.optDouble(ti,0.0)?:0.0
  val snow=h.optJSONArray("snowfall")?.optDouble(ti,0.0)?:0.0
  val gust=h.optJSONArray("wind_gusts_10m")?.optDouble(ti,0.0)?:0.0
  val code=h.optJSONArray("weather_code")?.optInt(ti,-1)?:-1
  val whenStr=java.text.SimpleDateFormat("EEE h:mm a",java.util.Locale.ENGLISH).format(java.util.Date(arrive*1000))
  val flags=mutableListOf<String>()
  val before=pointAt(km-2.0)
  val after=pointAt(km+2.0)
  val bearing=FloatArray(2)
  android.location.Location.distanceBetween(before.first,before.second,after.first,after.second,bearing)
  val direction=h.optJSONArray("wind_direction_10m")?.optDouble(ti)?:Double.NaN
  val cross=gust*kotlin.math.abs(kotlin.math.sin(Math.toRadians(direction-bearing[1])))
  if(bearing[0]>0&&cross>=40)flags+="⚠ Estimated crosswind gust "+Units.speedKmh(cross,imperial)
  if(h.optJSONArray("temperature_2m")?.optDouble(ti)?.isFinite()==true&&temp<=2&&(precip>0||(h.optJSONArray("relative_humidity_2m")?.optDouble(ti)?:0.0)>=95))flags+="⚠ Possible icy surface · air temperature and moisture estimate"
  if(gust>=60) flags+="⚠ gusts ${Units.speedKmh(gust,imperial)} — high-profile vehicle caution"
  if(code in listOf(56,57,66,67)) flags+="⚠ freezing rain"
  if(snow>0.2) flags+="❄ snow ${Units.snowCm(snow,imperial)}/h"
  h.optJSONArray("visibility")?.optDouble(ti)?.takeIf{it.isFinite()}?.let{flags+=(if(it<1000)"⚠ Low visibility " else "Visibility ")+Units.visKm(it/1000.0,imperial)}
  if(precip>2.5&&snow==0.0&&code in listOf(61,63,65,80,81,82)) flags+="🌧 heavy rain"
  val tag=when{km==sleepKm->"🛏 SLEEP STOP";km==0.0->"Start";km==totalKm->"Destination";else->Units.distKm(km,imperial)}
  if(onRisk!=null)flags.firstOrNull{it.contains("⚠")}?.let{onRisk("$tag · $whenStr · $it")}
  sb.appendLine("$tag · $whenStr · ${Units.tempC(temp,imperial)} ${Data.condition(code)} · gust ${Units.speedKmh(gust,imperial)}${if(flags.isEmpty())"" else "\n   "+flags.joinToString(" · ")}")
 }
 if(onRisk!=null)return sb.toString()
 // Tonight at the sleep stop.
 val sleepIdx=sampleKms.indexOf(sleepKm)
 val (sLat,sLon)=pointAt(sleepKm)
 val city=reverseCity(sLat,sLon)
 val loc=fc.optJSONObject(sleepIdx); val h=loc?.optJSONObject("hourly")
 if(h!=null){
  val times=h.optJSONArray("time")
  val arrive=nowSec+(sleepKm/speedKmh*3600).toLong()
  if(times==null||times.length()==0||arrive<times.optLong(0)||arrive>=times.optLong(times.length()-1)+3600L){
   sb.appendLine("Sleep stop outside forecast coverage")
  }else{
  var ti=0; for(i in 0 until times.length()) if(times.optLong(i)<=arrive) ti=i
  var minT=Double.MAX_VALUE; var precipSum=0.0; var snowSum=0.0; var maxGust=0.0
  for(i in ti until min(ti+10,times?.length()?:0)){
   minT=min(minT,h.optJSONArray("temperature_2m")?.optDouble(i,0.0)?:0.0)
   precipSum+=h.optJSONArray("precipitation")?.optDouble(i,0.0)?:0.0
   snowSum+=h.optJSONArray("snowfall")?.optDouble(i,0.0)?:0.0
   maxGust=max(maxGust,h.optJSONArray("wind_gusts_10m")?.optDouble(i,0.0)?:0.0)
  }
  sb.appendLine()
  sb.appendLine("🛏 Tonight near ${city.ifBlank{"your stop point"}} (~${Units.distKm(sleepKm,imperial)} in): low ${Units.tempC(minT,imperial)}, total precipitation ${Units.precipMm(precipSum,imperial)}, snow ${Units.snowCm(snowSum,imperial)}, gusts to ${Units.speedKmh(maxGust,imperial)} overnight.")
  if(maxGust>=60) sb.appendLine("⚠ Strong gusts overnight — park nose into the wind if you can.")
 }
 }
 // Severe alerts along the route (sampled points, EC + NWS).
 runCatching{
  val alertPts=sampleKms.filterIndexed{i,_->i%2==0}.take(6).map{km->val pt=pointAt(km);Place(Units.distKm(km,imperial),pt.first,pt.second)}
  val routeAlerts=Alerts.fetchFor(alertPts)
  sb.appendLine()
  if(routeAlerts.isEmpty()) sb.appendLine("Alerts along route: none active at sampled points (Environment Canada / NWS).")
  else{
   sb.appendLine("⚠ Alerts along route:")
   for(a in routeAlerts.take(6)) sb.appendLine("  • ${a.title} — ${a.area} (${a.source})")
  }
 }
 sb.appendLine()
 sb.appendLine("Estimate at ${Units.speedKmh(speedKmh,imperial)} average from your chosen start time · Routing: OSRM/OpenStreetMap · Weather: Open-Meteo")
 return sb.toString()
}

