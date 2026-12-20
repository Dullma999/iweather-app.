package com.skyglass.weather
import android.Manifest
import android.os.Bundle
import android.location.LocationManager
import android.location.Geocoder
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.*


// Adaptive colours by weather/background brightness: dark text on light
// snowy/foggy daytime backgrounds, white text on dark night/storm, and a
// darker glass card on other daytime skies so small words stay readable.
data class WxTheme(val light:Boolean,val fg:Color,val dim:Color,val faint:Color,
  val card:Color,val border:Color,val chip:Color,val accent:Color,val warn:Color,
  val good:Color,val bad:Color)
val WxDark=WxTheme(false,Color.White,Color.White.copy(alpha=.78f),Color.White.copy(alpha=.62f),
  Color.White.copy(alpha=.14f),Color.White.copy(alpha=.16f),Color.White.copy(alpha=.16f),
  Color(0xFF7FC4FF),Color(0xFFFFC46B),Color(0xFF8FE3A8),Color(0xFFFF9D9D))
val LocalWx=compositionLocalOf{ WxDark }
val LocalInGrid=compositionLocalOf{ false }
fun wxThemeFor(code:Int,day:Boolean):WxTheme{
 // Fixed light-blue background always (Prem 2026-12-19): translucent
 // blue-teal cards, white text, opaque enough that snow/rain particles
 // behind the cards do not show through inside the boxes.
 return WxDark.copy(
  card=Color(0xFF1D4A52).copy(alpha=.90f),
  border=Color.White.copy(alpha=.22f),
  chip=Color(0xFF1D4A52).copy(alpha=.80f),
  accent=Color(0xFFBFE6FF))
}
// GPS place shown as pin + city, never written "My Location".
fun pinName(name:String):String{
 val n=name.substringBefore(",")
 return when{
  n.startsWith("My Location (")&&n.endsWith(")") -> n.removePrefix("My Location (").removeSuffix(")")
  n=="My Location" -> ""
  else -> n
 }
}
fun isGpsPlace(name:String):Boolean{val n=name.substringBefore(",");return n=="My Location"||n.startsWith("My Location (")}
// White outline location pin (vector), like the reference - not red emoji.
@Composable fun PinIcon(sizeDp:Int=24){Canvas(Modifier.size(sizeDp.dp)){val w=size.width;val h=size.height;val cx=w/2f;val cy=h*.38f;val r=w*.34f;val p=Path().apply{moveTo(cx,h*.96f);cubicTo(cx-r*1.15f,h*.62f,cx-r,cy+r*.55f,cx-r,cy);arcTo(androidx.compose.ui.geometry.Rect(cx-r,cy-r,cx+r,cy+r),180f,180f,false);cubicTo(cx+r,cy+r*.55f,cx+r*1.15f,h*.62f,cx,h*.96f);close()};drawPath(p,Color.White,style=androidx.compose.ui.graphics.drawscope.Stroke(width=(sizeDp*.09f).dp.toPx(),cap=StrokeCap.Round,join=androidx.compose.ui.graphics.StrokeJoin.Round));drawCircle(Color.White,r*.36f,Offset(cx,cy),style=androidx.compose.ui.graphics.drawscope.Stroke(width=(sizeDp*.09f).dp.toPx()))}}
// Masonry tile grid: collapsed tiles pack into whichever of the two
// columns is currently shorter, so a tall tile never leaves a hole beside
// it; an expanded (full-width) tile starts below both columns.
@Composable fun TileGrid(content:@Composable ()->Unit){
 CompositionLocalProvider(LocalInGrid provides true){
  Layout(content=content,modifier=Modifier.fillMaxWidth()){measurables,constraints->
   val gap=8.dp.roundToPx(); val width=constraints.maxWidth
   val placeables=measurables.map{it.measure(constraints.copy(minWidth=0,minHeight=0))}
   val colW=(width-gap)/2; val colY=intArrayOf(0,0)
   val xs=IntArray(placeables.size); val ys=IntArray(placeables.size)
   placeables.forEachIndexed{i,p->
    if(p.width>width*3/5){ val y=max(colY[0],colY[1]); xs[i]=0; ys[i]=y; colY[0]=y+p.height; colY[1]=y+p.height }
    else{ val col=if(colY[0]<=colY[1])0 else 1; xs[i]=col*(colW+gap); ys[i]=colY[col]; colY[col]+=p.height }
   }
   layout(width,max(colY[0],colY[1])){ placeables.forEachIndexed{i,p->p.place(xs[i],ys[i])} }
  }
 }
}

class MainActivity:ComponentActivity(){
 private var gps by mutableStateOf<Place?>(null)
 private var gpsMessage by mutableStateOf("")
 private val permission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){ if(it.values.any{v->v}) locate() else gpsMessage="Location permission denied" }
 private fun setGps(lat:Double,lon:Double){
   val cached=Data.prefs(this).getString("gps_city","")?.split("|")
   val cachedName=if(cached!=null&&cached.size==3&&kotlin.math.abs(cached[1].toDouble()-lat)<0.05&&kotlin.math.abs(cached[2].toDouble()-lon)<0.05) cached[0] else null
   gps=Place(if(cachedName!=null)"My Location ($cachedName)" else "My Location",lat,lon)
   Thread{
     var city:String?=null
     // 1) Android Geocoder (works on most phones).
     try{ @Suppress("DEPRECATION") val a=Geocoder(this,Locale.ENGLISH).getFromLocation(lat,lon,1)?.firstOrNull(); city=a?.locality ?: a?.subAdminArea ?: a?.adminArea }catch(e:Exception){}
     // 2) Keyless fallback for phones without a geocoder backend.
     if(city.isNullOrBlank()){ try{
       val j=Data.get("https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$lat&lon=$lon&zoom=10&addressdetails=1")
       val a=j.optJSONObject("address"); city=listOf("city","town","village","municipality","county").firstNotNullOfOrNull{a?.optString(it)?.ifBlank{null}} ?: j.optString("name").ifBlank{null}
     }catch(e:Exception){} }
     if(city.isNullOrBlank()){ try{
       val j=Data.get("https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=$lat&longitude=$lon&localityLanguage=en")
       city=j.optString("city").ifBlank{ j.optString("locality") }.ifBlank{ j.optString("principalSubdivision") }
     }catch(e:Exception){} }
     if(!city.isNullOrBlank()){
       Data.prefs(this).edit().putString("gps_city","$city|$lat|$lon").apply()
       runOnUiThread{ gps=Place("My Location (${city!!})",lat,lon) }
     }
   }.start()
 }
 private fun locate(){ try { val lm=getSystemService(Context.LOCATION_SERVICE) as LocationManager; val providers=lm.getProviders(true); val last=providers.mapNotNull{runCatching{lm.getLastKnownLocation(it)}.getOrNull()}.maxByOrNull{it.time}; if(last!=null) setGps(last.latitude,last.longitude); else if(android.os.Build.VERSION.SDK_INT>=30){ val provider=providers.firstOrNull{it==LocationManager.NETWORK_PROVIDER} ?: providers.firstOrNull{it==LocationManager.GPS_PROVIDER}; if(provider!=null) lm.getCurrentLocation(provider,null,mainExecutor){ l->if(l!=null) setGps(l.latitude,l.longitude) else gpsMessage="Location unavailable" } else gpsMessage="Enable location services" } else gpsMessage="No recent location; search for your city" }catch(e:Exception){gpsMessage="Location unavailable"} }
 private val notifPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){ }
 fun requestNotifications(){ if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
 private fun requestGps(){ if(checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED) locate() else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)) }
 private var openTarget by mutableStateOf("")
 override fun onNewIntent(intent:android.content.Intent){super.onNewIntent(intent); setIntent(intent); openTarget=intent.getStringExtra("open")?:""}
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState); openTarget=intent.getStringExtra("open")?:""; androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window,false); window.statusBarColor=android.graphics.Color.TRANSPARENT; window.navigationBarColor=android.graphics.Color.TRANSPARENT; androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply{isAppearanceLightStatusBars=false; isAppearanceLightNavigationBars=false}; AlertWorker.schedule(this); if(Data.prefs(this).getBoolean("alerts_on",false)) AlertWorker.runNow(this); setContent{ MaterialTheme(colorScheme=darkColorScheme()){ Screen() } } }
 @OptIn(ExperimentalMaterial3Api::class)
  @Composable fun Screen(){
 // v3.20.6: edge-to-edge full-screen sky restored. Header buttons
 // are hoisted OUTSIDE the pager/pull-refresh (which consume insets), and
 // top padding = max(statusBars, displayCutout) inset + 8dp, read here at
 // the Screen root where nothing has consumed it.
 val topInset=WindowInsets.statusBars.union(WindowInsets.displayCutout).asPaddingValues().calculateTopPadding()
 var place by remember{mutableStateOf(Data.place(this))}; var data by remember{mutableStateOf(runCatching{JSONObject(Data.prefs(this).getString("cache","")!!)}.getOrNull())}; var error by remember{mutableStateOf("")}; var refresh by remember{mutableIntStateOf(0)}; var search by remember{mutableStateOf(false)}; var query by remember{mutableStateOf("")}; var results by remember{mutableStateOf(emptyList<Place>())}; var saved by remember{mutableStateOf(Data.prefs(this).getString("cities_ordered",null)?.split("\n")?.filter{it.isNotBlank()} ?: Data.prefs(this).getStringSet("cities",emptySet())!!.toList().sorted())}; var searchError by remember{mutableStateOf("")}; var air by remember{mutableStateOf<JSONObject?>(null)}; var showRadar by remember{mutableStateOf(false)}; var selectedDay by remember{mutableStateOf<Int?>(null)}; var selectedMetric by remember{mutableStateOf<String?>(null)}; var metricDay by remember{mutableIntStateOf(0)}; var hourlyMode by remember{mutableIntStateOf(0)}
 var imperial by remember{mutableStateOf(Data.prefs(this).getBoolean("imperial",false))}
 var alertsOn by remember{mutableStateOf(Data.prefs(this).getBoolean("alerts_on",false))}
 var wxAlerts by remember{mutableStateOf(emptyList<WxAlert>())}
 var rainSoon by remember{mutableStateOf<Int?>(null)}; var minuteVals by remember{mutableStateOf(emptyList<Double>())}; var observed by remember{mutableStateOf<Observed?>(null)}
 var showAlertPrompt by remember{mutableStateOf(!Data.prefs(this).getBoolean("alerts_prompted",false)&&!alertsOn)}; var showRoute by remember{mutableStateOf(false)}; var showSettings by remember{mutableStateOf(false)}; var showDriving by remember{mutableStateOf(false)}; var showCameras by remember{mutableStateOf(false)}; var refreshing by remember{mutableStateOf(false)}; var lastUpdated by remember{mutableLongStateOf(Data.prefs(this).getLong("last_updated",0L))}
LaunchedEffect(openTarget){when(openTarget){ "cameras"->showCameras=true; "driving"->showDriving=true; "radar"->showRadar=true }; if(openTarget.isNotEmpty()) openTarget=""};
 val speedUnit=if(imperial)"mph" else "km/h"
 val cityList = remember(saved,place) {
    (saved.mapNotNull { entry ->
      val parts=entry.split("|")
      if(parts.size==3) runCatching { Place(parts[0],parts[1].toDouble(),parts[2].toDouble()) }.getOrNull() else null
    } + listOf(place)).distinctBy { "${it.lat},${it.lon}" }
 }
 val pagerState=rememberPagerState(initialPage=cityList.indexOfFirst { it.lat==place.lat && it.lon==place.lon }.coerceAtLeast(0),pageCount={cityList.size})
 LaunchedEffect(pagerState.currentPage,cityList) {
   cityList.getOrNull(pagerState.currentPage)?.let { target ->
     if(target.lat!=place.lat || target.lon!=place.lon) {
       data=runCatching{JSONObject(Data.prefs(this@MainActivity).getString("cache_${target.lat},${target.lon}","")!!)}.getOrNull(); Data.save(this@MainActivity,target); place=target
     }
   }
 }
 LaunchedEffect(place.lat,place.lon,cityList.size) {
   val target=cityList.indexOfFirst{it.lat==place.lat && it.lon==place.lon}
   if(target>=0 && target!=pagerState.currentPage) pagerState.scrollToPage(target)
 }
 fun choose(p:Place,saveIt:Boolean=true){
   val entry="${p.name}|${p.lat}|${p.lon}"
   if(saveIt){
     val existing=saved.indexOfFirst { it.split("|").let { a -> a.size==3 && a[1]==p.lat.toString() && a[2]==p.lon.toString() } }
     saved=if(existing>=0) saved.toMutableList().also{it[existing]=entry} else (saved+entry).distinct()
     Data.prefs(this@MainActivity).edit().putString("cities_ordered",saved.joinToString("\n")).apply()
   }
   if(p!=place){data=runCatching{JSONObject(Data.prefs(this).getString("cache_${p.lat},${p.lon}","")!!)}.getOrNull(); Data.save(this,p); place=p}
   search=false
 }
 LaunchedEffect(gps){gps?.let{choose(it)}}
 // Fresh install (nothing saved yet): ask for location so new users see
 // their own city, not the Brantford default. Existing users untouched.
 LaunchedEffect(Unit){
   val prefs=Data.prefs(this@MainActivity)
   val fresh=!prefs.contains("name") && prefs.getString("cities_ordered",null).isNullOrBlank()
   if(fresh || (place.name=="My Location" && prefs.getString("gps_city","").isNullOrBlank())) requestGps()
 }
 LaunchedEffect(place,refresh,imperial){error=""; refreshing=true; try{val j=withContext(Dispatchers.IO){Data.forecast(place,imperial)}; data=j; lastUpdated=System.currentTimeMillis(); Data.prefs(this@MainActivity).edit().putString("cache",j.toString()).putString("cache_${place.lat},${place.lon}",j.toString()).putLong("last_updated",lastUpdated).apply(); WeatherWidget.schedule(this@MainActivity); WeatherWidget.renderAll(this@MainActivity)}catch(e:CancellationException){throw e}catch(e:Exception){error=if(data!=null)"Offline — showing last forecast" else "Could not refresh. Check your connection."}; refreshing=false}
 LaunchedEffect(place,refresh){air=runCatching{withContext(Dispatchers.IO){Data.airQuality(place)}}.getOrNull(); if(air==null) air=runCatching{withContext(Dispatchers.IO){Data.airQuality(place)}}.getOrNull()}
 LaunchedEffect(place,refresh,data?.optJSONObject("current")?.optInt("weather_code")){val cc=data?.optJSONObject("current"); observed=runCatching{withContext(Dispatchers.IO){ObservedWx.fetch(place,cc?.optInt("weather_code",-1)?:-1,cc?.optDouble("temperature_2m")?.let{if(imperial)(it-32)*5/9 else it})}}.getOrNull()}
 LaunchedEffect(place,refresh){
   val places=(listOf(place)+saved.mapNotNull{val a=it.split("|");if(a.size==3)runCatching{Place(a[0],a[1].toDouble(),a[2].toDouble())}.getOrNull() else null}).map{Data.displayPlace(this@MainActivity,it)}
   wxAlerts=runCatching{withContext(Dispatchers.IO){Alerts.fetchFor(places)}}.getOrDefault(emptyList())
   if(alertsOn) wxAlerts.forEach{Alerts.post(this@MainActivity,it.id,"⚠ "+it.title,it.area+" · "+it.source)}
   val ph=runCatching{withContext(Dispatchers.IO){precipNextHour(place)}}.getOrNull(); rainSoon=ph?.first; minuteVals=ph?.second?:emptyList()
   val rs=rainSoon
   if(alertsOn&&rs!=null) Alerts.post(this@MainActivity,"rain:${place.name}:${System.currentTimeMillis()/3600000}","🌧 Rain starting in ~$rs min","Precipitation expected soon in ${place.name.substringBefore(",")} (Open-Meteo).")
 }
 LaunchedEffect(query){results=emptyList();searchError=""; if(query.length>=2){delay(450);try{results=withContext(Dispatchers.IO){Data.search(query)}}catch(e:CancellationException){throw e}catch(e:Exception){searchError="Search unavailable"}}}
 val c=data?.optJSONObject("current"); val d=data?.optJSONObject("daily"); val h=data?.optJSONObject("hourly"); val modelCode=c?.optInt("weather_code",-1)?:-1; val code=observed?.code?:modelCode; val day=c?.optInt("is_day",1)==1
 val todayIdx=run{ val dates=d?.optJSONArray("time"); val today=c?.optString("time")?.take(10); val found=(0 until (dates?.length()?:0)).firstOrNull{dates!!.optString(it)==today}; found ?: 0 }
 fun minsOf(iso:String?):Int{val t=iso?.takeLast(5)?:"";val p=t.split(":");return if(p.size==2)(p[0].toIntOrNull()?:12)*60+(p[1].toIntOrNull()?:0) else 720}
 Box(Modifier.fillMaxSize()){Sky(code,day,c?.optInt("cloud_cover",50)?:50,c?.optDouble("wind_speed_10m",0.0)?:0.0,minsOf(c?.optString("time")),minsOf(d?.optJSONArray("sunrise")?.optString(todayIdx)),minsOf(d?.optJSONArray("sunset")?.optString(todayIdx)));
 Column(Modifier.fillMaxSize()){
 CompositionLocalProvider(LocalWx provides wxThemeFor(code,day),LocalContentColor provides wxThemeFor(code,day).fg) {
  Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,top=topInset+8.dp)){
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){CircleBtn("☷︎"){search=true};Spacer(Modifier.weight(1f));Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){if(saved.none{it.split("|").let{a->a.size==3&&a[1]==place.lat.toString()&&a[2]==place.lon.toString()}})CircleBtn("+"){choose(place,true)};CircleBtn("⚙︎"){showSettings=true}}}
  }
 }
 Box(Modifier.weight(1f).fillMaxWidth()){
 HorizontalPager(state=pagerState,modifier=Modifier.fillMaxSize(),key={ i -> cityList[i].let { "${it.lat},${it.lon}" } }) { page ->
 if(page != pagerState.currentPage) {
   Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){ Text(cityList[page].name,color=wxThemeFor(code,day).fg,fontSize=30.sp) }
 } else {
  CompositionLocalProvider(LocalWx provides wxThemeFor(code,day),LocalContentColor provides wxThemeFor(code,day).fg) { androidx.compose.material3.pulltorefresh.PullToRefreshBox(isRefreshing=refreshing,onRefresh={refresh++},modifier=Modifier.fillMaxSize()){ Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,top=4.dp,bottom=64.dp),horizontalAlignment=Alignment.Start){
Spacer(Modifier.height(6.dp)); if(gpsMessage.isNotEmpty()){ TextButton(onClick={requestGps()}){Text("\u27A4\uFE0E Showing ${pinName(place.name)} \u2014 tap to use your location",color=Color.White,fontSize=13.sp)} }
 val hdrName=pinName(Data.displayPlace(this@MainActivity,place).name); val hdrShadow=androidx.compose.ui.text.TextStyle(shadow=androidx.compose.ui.graphics.Shadow(Color(0xFF1E3A4A).copy(alpha=.55f),Offset(0f,2f),6f))
 Row(verticalAlignment=Alignment.CenterVertically){if(isGpsPlace(Data.displayPlace(this@MainActivity,place).name)){PinIcon(27);Spacer(Modifier.width(7.dp))};Text(hdrName,fontSize=if(hdrName.length>20)26.sp else 32.sp,fontWeight=FontWeight.Bold,color=Color.White,style=hdrShadow,fontFamily=FontFamily.SansSerif)}; val shownTemp by animateIntAsState((observed?.tempC?.let{if(imperial)it*9/5+32 else it}?:c?.optDouble("temperature_2m"))?.roundToInt()?:0,spring(dampingRatio=.9f,stiffness=120f),label="temp"); Text(if(c!=null)"$shownTemp\u00B0" else "\u2014",fontSize=96.sp,fontWeight=FontWeight.Bold,color=Color.White,style=hdrShadow,lineHeight=100.sp,letterSpacing=(-2).sp,fontFamily=FontFamily.SansSerif); Text(observed?.condition?:Data.condition(code),fontSize=26.sp,fontWeight=FontWeight.Bold,color=Color.White,style=hdrShadow,fontFamily=FontFamily.SansSerif); if(observed!=null) Text(observed!!.source,fontSize=12.sp,color=Color.White.copy(alpha=.85f),style=hdrShadow,fontFamily=FontFamily.SansSerif); if(d!=null) Text("\u2191${d.num("temperature_2m_max",todayIdx)}\u00B0 / \u2193${d.num("temperature_2m_min",todayIdx)}\u00B0",fontSize=17.sp,fontWeight=FontWeight.Bold,color=Color.White,style=hdrShadow,fontFamily=FontFamily.SansSerif); if(c!=null) Text("Feels like ${c.optDouble("apparent_temperature").roundToInt()}\u00B0",fontSize=15.sp,fontWeight=FontWeight.Bold,color=Color.White,style=hdrShadow,fontFamily=FontFamily.SansSerif)
 if(error.isNotEmpty()) Text(error,color=LocalWx.current.warn);
 for(a in wxAlerts.take(3)){ Box(Modifier.fillMaxWidth().padding(vertical=4.dp).background(Color(0xFF7A1F1F).copy(alpha=.75f),RoundedCornerShape(12.dp)).padding(12.dp)){Column{Text("⚠︎ "+a.title,color=Color.White,fontWeight=FontWeight.Bold,fontSize=16.sp);Text(a.area+" · "+a.source,color=Color.White.copy(alpha=.85f),fontSize=13.sp)}} }
 if(rainSoon!=null) Text("Rain starting in ~$rainSoon min",color=LocalWx.current.accent,fontSize=16.sp,fontWeight=FontWeight.Medium); if(data==null&&error.isEmpty()) CircularProgressIndicator(Modifier.padding(24.dp)); if(gpsMessage.isNotEmpty()) Text(gpsMessage)
 // Cards start below the dedicated scene band (365dp phone, 470dp+
 // tablet) so lake/greenery are fully visible under the header.
 val cfg=LocalConfiguration.current
 val sceneDp=when{cfg.screenWidthDp>=840->520;cfg.screenWidthDp>=600->470;else->365}
 val sceneCap=(cfg.screenHeightDp*.58f).toInt().coerceAtLeast(330)
 Spacer(Modifier.height((minOf(sceneDp,sceneCap)-292).coerceAtLeast(36).dp))
 if(h!=null&&c!=null){val times=h.optJSONArray("time"); val now=c.optString("time").take(13); val start=(0 until (times?.length()?:0)).firstOrNull{times!!.optString(it).take(13)==now}?:0
  MinutePrecipCard(code,minuteVals,imperial)
  HourlyCard(h,start,times,hourlyMode,{hourlyMode=it},imperial,speedUnit){
   if(hourlyMode==1){selectedMetric="precipitation";metricDay=todayIdx}
   else if(hourlyMode==2){selectedMetric="wind";metricDay=todayIdx}
   else selectedDay=todayIdx
  }
 if(d!=null){Glass(when(hourlyMode){1->"10-DAY PRECIPITATION · TAP A DAY";2->"10-DAY WIND · TAP A DAY";else->"10-DAY FORECAST · TAP A DAY FOR DETAILS"}){val lows=(todayIdx until todayIdx+10).map{d.num("temperature_2m_min",it)};val highs=(todayIdx until todayIdx+10).map{d.num("temperature_2m_max",it)};val low=lows.min();val range=(highs.max()-low).coerceAtLeast(1);val precipVals=(todayIdx until todayIdx+10).map{d.optJSONArray("precipitation_sum")?.optDouble(it)?:0.0};val precipMax=(precipVals.maxOrNull()?:0.0).coerceAtLeast(1.0);val gustVals=(todayIdx until todayIdx+10).map{d.num("wind_gusts_10m_max",it)};val gustMax=(gustVals.maxOrNull()?:0).coerceAtLeast(1);for(i in todayIdx until todayIdx+10){val date=d.optJSONArray("time")?.optString(i);val k=i-todayIdx;Row(Modifier.fillMaxWidth().clickable{selectedDay=i}.padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically){Text(if(i==todayIdx)"Today" else runCatching{LocalDate.parse(date ?: "").dayOfWeek.getDisplayName(TextStyle.SHORT,Locale.ENGLISH)}.getOrDefault("—"),Modifier.width(62.dp));Column(Modifier.width(42.dp),horizontalAlignment=Alignment.CenterHorizontally){WxIcon(Data.symbol(d.num("weather_code",i)),21);val ch=d.num("precipitation_probability_max",i);if(ch>=20)Text("$ch%",color=LocalWx.current.accent,fontSize=11.sp)};when(hourlyMode){1->{Canvas(Modifier.weight(1f).height(10.dp)){val mid=size.height/2;drawLine(Color.Black.copy(alpha=.28f),Offset(0f,mid),Offset(size.width,mid),6.dp.toPx(),StrokeCap.Round);val frac=(precipVals[k]/precipMax).toFloat().coerceIn(0f,1f);if(frac>0f)drawLine(Color(0xFF4DA3FF),Offset(0f,mid),Offset(size.width*frac,mid),6.dp.toPx(),StrokeCap.Round)};Text(Units.precipMm(precipVals[k],imperial),Modifier.padding(start=10.dp).width(74.dp),fontSize=14.sp)};2->{Canvas(Modifier.weight(1f).height(10.dp)){val mid=size.height/2;drawLine(Color.Black.copy(alpha=.28f),Offset(0f,mid),Offset(size.width,mid),6.dp.toPx(),StrokeCap.Round);val frac=gustVals[k].toFloat()/gustMax;drawLine(Color(0xFF7ED6A5),Offset(0f,mid),Offset(size.width*frac,mid),6.dp.toPx(),StrokeCap.Round)};Text("${d.num("wind_speed_10m_max",i)}/${gustVals[k]} $speedUnit",Modifier.padding(start=10.dp).width(104.dp),fontSize=13.sp)};else->{Text("${lows[k]}°",Modifier.width(40.dp),color=LocalWx.current.dim);Canvas(Modifier.weight(1f).height(8.dp)){val mid=size.height/2;drawLine(Color.Black.copy(alpha=.28f),Offset(0f,mid),Offset(size.width,mid),5.dp.toPx(),StrokeCap.Round);drawLine(Brush.horizontalGradient(listOf(Color(0xFF5AC8FA),Color(0xFF7ED6A5),Color(0xFFFFD60A))),Offset(size.width*(lows[k]-low)/range,mid),Offset(size.width*(highs[k]-low)/range,mid),5.dp.toPx(),StrokeCap.Round);if(i==todayIdx&&c!=null){val cur=c.optDouble("temperature_2m").roundToInt();val fx=size.width*(cur-low).toFloat()/range;drawCircle(Color.White,4.5.dp.toPx(),Offset(fx.coerceIn(5f,size.width-5f),mid))}};Text("${highs[k]}°",Modifier.padding(start=10.dp).width(40.dp))}};Text("›",color=LocalWx.current.faint,fontSize=20.sp)};if(i<todayIdx+9) HorizontalDivider(color=LocalWx.current.border)}}}
 if(c!=null){
  Glass("PRECIPITATION MAP",onClick={showRadar=true}) { Text("Forecast precipitation near ${place.name.substringBefore(",")}",fontSize=14.sp,color=LocalWx.current.dim); Spacer(Modifier.height(8.dp)); PrecipitationMap(place.lat,place.lon,c.optDouble("temperature_2m").roundToInt(),Data.symbol(code,day)){showRadar=true}; Text("Tap map to open: Precipitation/Temperature/Air Quality/Wind/Snow layers + 12h forecast · v3.20.18",fontSize=12.sp,color=LocalWx.current.dim) }
  val aqi=air?.optJSONObject("current")?.optDouble("us_aqi",Double.NaN)?.takeIf{!it.isNaN()} ?: air?.optJSONObject("hourly")?.let{hh->val tt=hh.optJSONArray("time");val nowH=c.optString("time").take(13);val ai=(0 until (tt?.length()?:0)).firstOrNull{tt!!.optString(it).take(13)==nowH};if(ai!=null)hh.optJSONArray("us_aqi")?.optDouble(ai,Double.NaN)?.takeIf{!it.isNaN()} else null}
  TileGrid{
  if(h!=null) WinterCard(h,c)
  QueueCards(place,c,h,d,air,imperial,speedUnit,todayIdx,{showCameras=true},{showDriving=true})
  V319Cards(place,c,h,d,air,imperial,speedUnit,todayIdx){showCameras=true}
  if(aqi!=null&&!aqi.isNaN()) InfoTile("AIR QUALITY","AQI ${aqi.roundToInt()}") {if(true){Text("${aqi.roundToInt()}",fontSize=36.sp);Text(when{aqi<=50->"Good";aqi<=100->"Moderate";aqi<=150->"Unhealthy for sensitive groups";else->"Unhealthy"},fontSize=19.sp,fontWeight=FontWeight.SemiBold);Spacer(Modifier.height(8.dp));Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(5.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF75DCA3),Color(0xFFF4D96B),Color(0xFFFF7D8E),Color(0xFFB76BDE)))) )}}
  InfoTile("WIND","${c.optDouble("wind_speed_10m").roundToInt()} $speedUnit · gusts ${c.optDouble("wind_gusts_10m").roundToInt()}") {Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Wind      ${c.optDouble("wind_speed_10m").roundToInt()} $speedUnit",fontSize=17.sp);HorizontalDivider(color=LocalWx.current.border);Text("Gusts     ${c.optDouble("wind_gusts_10m").roundToInt()} $speedUnit",fontSize=17.sp);HorizontalDivider(color=LocalWx.current.border);Text("Direction   ${c.optDouble("wind_direction_10m").roundToInt()}°",fontSize=17.sp)};WindCompass(c.optDouble("wind_direction_10m").toFloat())}}
  InfoTile("MOON PHASE","Tap for phase and illumination") { MoonCard() }
  }
 }
 if(c!=null&&d!=null){val idx=(0 until (h?.optJSONArray("time")?.length()?:0)).firstOrNull{h!!.optJSONArray("time").optString(it).take(13)==c.optString("time").take(13)}?:0; val cards=listOf("HUMIDITY" to "${c.optInt("relative_humidity_2m")}%","UV INDEX" to "${h?.num("uv_index",idx)?:0}\nDaily max ${d.num("uv_index_max",todayIdx)}","VISIBILITY" to Units.visKm((h?.num("visibility",idx)?:0)/1000.0,imperial),"PRESSURE" to Units.pressureHpa(c.optDouble("surface_pressure"),imperial),"CLOUD COVER" to "${c.optInt("cloud_cover")}%","DEW POINT" to "${h?.num("dew_point_2m",idx)?:0}°","RAIN CHANCE" to "${d.num("precipitation_probability_max",todayIdx)}% today"); TileGrid{for(item in cards){Glass(item.first,onClick={selectedMetric=when(item.first){"FEELS LIKE"->"feels";"HUMIDITY"->"humidity";"WIND"->"wind";"UV INDEX"->"uv";"SUNRISE","SUNSET"->"sun";"PRECIPITATION"->"precipitation";"VISIBILITY"->"visibility";"PRESSURE"->"pressure";"CLOUD COVER"->"cloud";"DEW POINT"->"dew";"RAIN CHANCE"->"chance";else->null};metricDay=todayIdx},modifier=Modifier.fillMaxWidth(.485f)){Text(item.second,fontSize=22.sp,modifier=Modifier.heightIn(min=48.dp))}}}}
 Spacer(Modifier.height(24.dp))
 if(lastUpdated>0) Text("Last updated "+java.text.SimpleDateFormat("h:mm a",Locale.ENGLISH).format(java.util.Date(lastUpdated))+" · pull down to refresh",fontSize=12.sp,color=LocalWx.current.dim)
 Text("Weather: Open-Meteo forecast · Environment Canada observed · RainViewer radar · v3.20.18",fontSize=12.sp,color=LocalWx.current.dim,modifier=Modifier.padding(12.dp))
 } } } } }
 }
 }
 }
 // Page dots pinned to the very bottom as an overlay (Prem: "put that
 // down") - no black bar behind the city title.
 Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom=10.dp),horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically){cityList.forEach{city->Box(Modifier.size(if(city.lat==place.lat&&city.lon==place.lon)8.dp else 6.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha=if(city.lat==place.lat&&city.lon==place.lon)1f else .35f)).clickable{choose(city)})}}
 if(selectedMetric!=null&&d!=null&&h!=null&&c!=null) MetricDetailDialog(selectedMetric!!,place.name.substringBefore(","),d,h,c,air,metricDay,todayIdx,{metricDay=it},{selectedMetric=null})
 if(selectedDay!=null&&d!=null&&h!=null&&c!=null) DayDetailDialog(place.name.substringBefore(","),d,h,c,selectedDay!!,todayIdx,{selectedDay=it},{selectedDay=null})
 if(showRadar) androidx.compose.ui.window.Dialog(onDismissRequest={showRadar=false},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){ Column(Modifier.fillMaxSize().background(Color(0xFF11162E)).systemBarsPadding()){Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically){Text("Weather map",Modifier.weight(1f),color=Color.White,fontSize=21.sp);TextButton(onClick={showRadar=false}){Text("Done")}};RadarWebView(place.lat,place.lon,Modifier.weight(1f).fillMaxWidth(),temp=c?.optDouble("temperature_2m")?.roundToInt(),symbol=Data.symbol(code,day))} }
 if(showRoute) RouteDialog{showRoute=false}
  if(showCameras) CamerasDialog(place){showCameras=false}
  if(showDriving) DrivingModeDialog(place,c?.optDouble("temperature_2m")?.roundToInt(),Data.condition(code),c?.optDouble("wind_speed_10m")?.roundToInt(),c?.optDouble("wind_gusts_10m")?.roundToInt(),speedUnit,imperial,wxAlerts){showDriving=false}
  if(showSettings) SettingsDialog(imperial,alertsOn,{imperial=!imperial;Data.prefs(this@MainActivity).edit().putBoolean("imperial",imperial).apply()},{alertsOn=!alertsOn;Data.prefs(this@MainActivity).edit().putBoolean("alerts_on",alertsOn).putBoolean("alerts_prompted",true).apply();if(alertsOn){requestNotifications();AlertWorker.schedule(this@MainActivity);AlertWorker.runNow(this@MainActivity)}},{showSettings=false;showRoute=true},{showSettings=false;showDriving=true},{showSettings=false;showCameras=true},{val cc=c;val dd=d;if(cc!=null&&dd!=null)runCatching{shareWeatherCard(this@MainActivity,place.name.substringBefore(","),cc.optDouble("temperature_2m").roundToInt(),Data.condition(code),dd.num("temperature_2m_max",todayIdx),dd.num("temperature_2m_min",todayIdx))}},{val cc=c;val dd=d;if(cc!=null&&dd!=null)runCatching{shareForecastText(this@MainActivity,place.name.substringBefore(","),cc.optDouble("temperature_2m").roundToInt(),Data.condition(code),dd.num("temperature_2m_max",todayIdx),dd.num("temperature_2m_min",todayIdx),if(wxAlerts.isNotEmpty())" ⚠ "+wxAlerts.first().title else "")}}){showSettings=false}
 if(showAlertPrompt) AlertDialog(onDismissRequest={showAlertPrompt=false;Data.prefs(this@MainActivity).edit().putBoolean("alerts_prompted",true).apply()},title={Text("Weather alert notifications?")},text={Text("Get severe weather (Environment Canada / NWS) and rain-starting notifications in the background, checked about every 30 minutes — even when the app is closed. You can change this anytime in Settings.")},confirmButton={TextButton(onClick={showAlertPrompt=false;alertsOn=true;Data.prefs(this@MainActivity).edit().putBoolean("alerts_on",true).putBoolean("alerts_prompted",true).apply();requestNotifications();AlertWorker.schedule(this@MainActivity);AlertWorker.runNow(this@MainActivity)}){Text("Turn on alerts")}},dismissButton={TextButton(onClick={showAlertPrompt=false;Data.prefs(this@MainActivity).edit().putBoolean("alerts_prompted",true).apply()}){Text("Not now")}})
 if(search) LocationsScreen(saved,place,imperial,{search=false},{p,saveIt->choose(p,saveIt)},{list->saved=list;Data.prefs(this@MainActivity).edit().putString("cities_ordered",list.joinToString("\n")).apply()},{search=false;requestGps()})
 }
}
}
fun JSONObject.num(key:String,i:Int)=optJSONArray(key)?.optDouble(i,0.0)?.roundToInt()?:0
@Composable fun WxIcon(symbol:String,size:Int){Text(symbol,fontSize=size.sp,color=LocalWx.current.fg.copy(alpha=.95f),fontFamily=FontFamily.SansSerif)}
@Composable fun CircleBtn(label:String,onClick:()->Unit){val wx=LocalWx.current;Box(Modifier.size(38.dp).clip(RoundedCornerShape(50)).background(wx.chip).border(.5.dp,wx.border,RoundedCornerShape(50)).clickable{onClick()},contentAlignment=Alignment.Center){Text(label,color=wx.fg,fontSize=17.sp,fontFamily=FontFamily.SansSerif,maxLines=1,softWrap=false)}}
@Composable fun PillBtn(label:String,onClick:()->Unit){val wx=LocalWx.current;Box(Modifier.clip(RoundedCornerShape(50)).background(wx.chip).border(.5.dp,wx.border,RoundedCornerShape(50)).clickable{onClick()}.padding(horizontal=13.dp,vertical=6.dp)){Text(label,color=wx.fg.copy(alpha=.92f),fontSize=13.sp,fontFamily=FontFamily.SansSerif,maxLines=1,softWrap=false)}}
// iOS-Weather-style hourly card (original implementation): segmented pill
// top-right with a sliding highlight, title/subtitle crossfade-slide, and
// hourly columns that morph between Conditions / Precipitation / Wind.
@Composable fun HourlyCard(h:JSONObject,start:Int,times:org.json.JSONArray?,mode:Int,onMode:(Int)->Unit,imperial:Boolean,speedUnit:String,onTap:()->Unit){
 val wx=LocalWx.current
 val count=min(24,(times?.length()?:0)-start).coerceAtLeast(0)
 val titles=listOf("Conditions" to "Temperature (°${if(imperial)"F" else "C"})",
  "Precipitation" to "Intensity & Chance","Wind" to "Speed & Gusts")
 val glyphs=listOf("☁︎","❄︎","≋︎")
 Column(Modifier.fillMaxWidth().padding(bottom=10.dp).background(wx.card,RoundedCornerShape(20.dp))
  .border(.5.dp,wx.border,RoundedCornerShape(20.dp)).clickable{onTap()}.padding(16.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top){
   key(mode){val titleIn=remember{Animatable(0f)};LaunchedEffect(mode){titleIn.snapTo(0f);titleIn.animateTo(1f,tween(340,easing=FastOutSlowInEasing))}
    Column(Modifier.weight(1f).graphicsLayer{alpha=titleIn.value;translationX=(1f-titleIn.value)*36f}){
     Text(titles[mode].first,fontSize=17.sp,fontWeight=FontWeight.SemiBold,color=wx.fg,fontFamily=FontFamily.SansSerif)
     Text(titles[mode].second,fontSize=13.sp,color=wx.dim,fontFamily=FontFamily.SansSerif)}}
   // Segmented pill with sliding highlight.
   val segW=44.dp
   val slideX by animateDpAsState(segW*mode,spring(dampingRatio=.82f,stiffness=420f),label="segSlide")
   Box(Modifier.width(segW*3).height(34.dp).clip(RoundedCornerShape(50)).background(wx.chip)
    .border(.5.dp,wx.border,RoundedCornerShape(50))){
    Box(Modifier.offset(x=slideX).width(segW).height(34.dp).clip(RoundedCornerShape(50))
     .background(wx.fg.copy(alpha=.30f)))
    Row{for(mi in 0..2){Box(Modifier.width(segW).height(34.dp).clickable{onMode(mi)},
     contentAlignment=Alignment.Center){
     Text(glyphs[mi],fontSize=16.sp,fontFamily=FontFamily.SansSerif,
      color=if(mode==mi)wx.fg else wx.dim)}}}
   }
  }
  Spacer(Modifier.height(12.dp))
  key(mode){val m=mode
   // Grow-in progress so bars / gust line animate on every switch.
   val growAnim=remember{Animatable(0f)}; val grow=growAnim.value
   LaunchedEffect(m){growAnim.snapTo(0f);growAnim.animateTo(1f,tween(650,easing=FastOutSlowInEasing))}
   val colW=56.dp
   Column(Modifier.horizontalScroll(rememberScrollState()).graphicsLayer{alpha=.25f+.75f*grow;translationX=(1f-grow)*48f}){
    Row{for(k in 0 until count){val i=start+k
     Box(Modifier.width(colW),contentAlignment=Alignment.Center){
      Text(if(k==0)"Now" else times!!.optString(i).takeLast(5),
       fontSize=14.sp,color=wx.fg,fontFamily=FontFamily.SansSerif)}}}
    Spacer(Modifier.height(8.dp))
    when(m){
     1->{ // Precipitation: blue intensity bars + chance + amount.
      val amounts=(0 until count).map{h.optJSONArray("precipitation")?.optDouble(start+it,0.0)?:0.0}
      val maxA=max(amounts.maxOrNull()?:0.0,0.4)
      Row(verticalAlignment=Alignment.Bottom){for(k in 0 until count){
       Box(Modifier.width(colW).height(62.dp),contentAlignment=Alignment.BottomCenter){
        val frac=(amounts[k]/maxA).toFloat().coerceIn(0f,1f)
        Box(Modifier.width(20.dp).height((4f+58f*frac*grow).dp)
         .clip(RoundedCornerShape(topStart=5.dp,topEnd=5.dp))
         .background(Brush.verticalGradient(listOf(Color(0xFF6EC6FF),Color(0xFF2E7CF6)))))}}}
      Spacer(Modifier.height(6.dp))
      Row{for(k in 0 until count){val i=start+k
       Column(Modifier.width(colW),horizontalAlignment=Alignment.CenterHorizontally){
        Text("${h.num("precipitation_probability",i)}%",fontSize=14.sp,
         color=Color(0xFF6EC6FF),fontFamily=FontFamily.SansSerif)
        Text(Units.precipMm(amounts[k],imperial),fontSize=11.sp,color=wx.dim,
         fontFamily=FontFamily.SansSerif)}}}
     }
     2->{ // Wind: green gust line over the columns + speed/gust values.
      val gusts=(0 until count).map{h.optJSONArray("wind_gusts_10m")?.optDouble(start+it,0.0)?:0.0}
      val maxG=max(gusts.maxOrNull()?:0.0,10.0)
      val green=Color(0xFF4ADE80)
      Canvas(Modifier.width(colW*count).height(62.dp)){
       if(count>1){
        val pts=(0 until count).map{k->
         Offset((k*56+28).dp.toPx(),
          size.height-(6f+(size.height-16f)*(gusts[k]/maxG).toFloat()*grow))}
        val path=androidx.compose.ui.graphics.Path().apply{
         moveTo(pts[0].x,pts[0].y);pts.drop(1).forEach{lineTo(it.x,it.y)}}
        val fill=androidx.compose.ui.graphics.Path().apply{
         moveTo(pts[0].x,size.height);pts.forEach{lineTo(it.x,it.y)}
         lineTo(pts.last().x,size.height);close()}
        drawPath(fill,green.copy(alpha=.16f))
        drawPath(path,green,style=androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx(),cap=StrokeCap.Round))
        pts.forEach{drawCircle(green,3.dp.toPx(),it)}
       }
      }
      Spacer(Modifier.height(6.dp))
      Row{for(k in 0 until count){val i=start+k
       Column(Modifier.width(colW),horizontalAlignment=Alignment.CenterHorizontally){
        Text("${h.num("wind_speed_10m",i)}",fontSize=17.sp,color=wx.fg,fontFamily=FontFamily.SansSerif)
        Text("gust ${h.num("wind_gusts_10m",i)} $speedUnit",fontSize=10.sp,color=wx.dim,
         fontFamily=FontFamily.SansSerif,maxLines=1)}}}
     }
     else->{ // Conditions: icon + chance + temperature.
      Row{for(k in 0 until count){val i=start+k
       Column(Modifier.width(colW).height(62.dp),horizontalAlignment=Alignment.CenterHorizontally){
        WxIcon(Data.symbol(h.num("weather_code",i),h.num("is_day",i)==1),26)
        val ch=h.num("precipitation_probability",i)
        Text(if(ch>0)"$ch%" else " ",fontSize=12.sp,color=Color(0xFF6EC6FF),
         fontFamily=FontFamily.SansSerif)}}}
      Spacer(Modifier.height(6.dp))
      Row{for(k in 0 until count){val i=start+k
       Box(Modifier.width(colW),contentAlignment=Alignment.Center){
        Text("${h.num("temperature_2m",i)}°",fontSize=20.sp,color=wx.fg,
         fontFamily=FontFamily.SansSerif)}}}
     }
    }
   }
  }
 }
}
// Next-hour precipitation minute bars (blue), iOS-style. Real Open-Meteo
// minutely_15 values interpolated across 60 minutes; hidden when dry.
@Composable fun MinutePrecipCard(code:Int,vals:List<Double>,imperial:Boolean){
 if(vals.isEmpty()||(vals.maxOrNull()?:0.0)<=0.02) return
 val wx=LocalWx.current
 val snow=code in 71..77||code in 85..86
 val total=vals.sum()
 Column(Modifier.fillMaxWidth().padding(bottom=10.dp).background(wx.card,RoundedCornerShape(20.dp))
  .border(.5.dp,wx.border,RoundedCornerShape(20.dp)).padding(16.dp)){
  Text(if(snow)"Snow — next hour" else "Rain — next hour",fontSize=17.sp,
   fontWeight=FontWeight.SemiBold,color=wx.fg,fontFamily=FontFamily.SansSerif)
  Text("${Units.precipMm(total,imperial)} expected in the next 60 minutes",
   fontSize=13.sp,color=wx.dim,fontFamily=FontFamily.SansSerif)
  Spacer(Modifier.height(12.dp))
  val growAnim=remember(vals){Animatable(0f)}; val grow=growAnim.value
  LaunchedEffect(vals){growAnim.snapTo(0f);growAnim.animateTo(1f,tween(700,easing=FastOutSlowInEasing))}
  Canvas(Modifier.fillMaxWidth().height(64.dp)){
   val maxV=max(vals.maxOrNull()?:0.0,0.2)
   val bars=60; val bw=size.width/bars
   for(b in 0 until bars){
    val t=b/(bars-1f)*(vals.size-1)
    val lo=t.toInt().coerceIn(0,vals.size-1); val hi=min(lo+1,vals.size-1)
    val v=vals[lo]+(vals[hi]-vals[lo])*(t-lo)
    val bh=(3f+(size.height-8f)*(v/maxV).toFloat()*grow)
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF6EC6FF),Color(0xFF2E7CF6))),
     topLeft=Offset(b*bw+bw*.22f,size.height-bh),
     size=androidx.compose.ui.geometry.Size(bw*.56f,bh),
     cornerRadius=androidx.compose.ui.geometry.CornerRadius(bw*.28f,bw*.28f))
   }
  }
  Spacer(Modifier.height(6.dp))
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
   listOf("Now","15m","30m","45m","60m").forEach{
    Text(it,fontSize=11.sp,color=wx.dim,fontFamily=FontFamily.SansSerif)}}
 }
}
@Composable fun Glass(title:String,onClick:(()->Unit)?=null,modifier:Modifier=Modifier.fillMaxWidth(),content:@Composable ColumnScope.()->Unit){
 val interaction=remember{MutableInteractionSource()}; val pressed by interaction.collectIsPressedAsState()
 val scale by animateFloatAsState(if(pressed&&onClick!=null).975f else 1f,spring(dampingRatio=.75f,stiffness=380f),label="press")
 val wx=LocalWx.current
 Column(modifier.padding(bottom=10.dp).graphicsLayer{scaleX=scale;scaleY=scale;alpha=if(pressed&&onClick!=null).92f else 1f}.then(if(onClick!=null)Modifier.clickable(interactionSource=interaction,indication=null){onClick()} else Modifier).background(wx.card,RoundedCornerShape(20.dp)).border(.5.dp,wx.border,RoundedCornerShape(20.dp)).padding(16.dp)){Text(title,fontSize=13.sp,letterSpacing=.8.sp,fontWeight=FontWeight.Medium,color=wx.faint,fontFamily=FontFamily.SansSerif);Spacer(Modifier.height(10.dp));content()}}
@Composable fun InfoTile(title:String,summary:String,defaultExpanded:Boolean=false,content:@Composable ColumnScope.()->Unit){
 val ctx=LocalContext.current; val key="tile_"+title.lowercase().replace(Regex("[^a-z0-9]+"),"_")
 var expanded by remember(key){val pr=Data.prefs(ctx)
  // One-time reset (v3.20.6): only Precipitation, Winter and Winter
  // Driving Index open by default. Road Conditions is a small tile now
  // (Prem's choice), so collapse it and everything else once, then
  // remember the user's own taps from then on.
  if(!pr.getBoolean("tile_defaults_v4",false)){
   val keep=setOf("tile_precipitation_next_24_hours","tile_winter_next_24_hours","tile_winter_driving_index_driving_score")
   val e=pr.edit(); pr.all.keys.filter{it.startsWith("tile_")&&it !in keep}.forEach{e.remove(it)}
   keep.forEach{e.putBoolean(it,true)}; e.putBoolean("tile_defaults_v4",true).apply()
  }
  mutableStateOf(pr.getBoolean(key,defaultExpanded))}
 val wx=LocalWx.current; val inGrid=LocalInGrid.current
 Column(Modifier.fillMaxWidth(if(expanded||!inGrid)1f else .485f).padding(bottom=8.dp).heightIn(min=if(expanded)0.dp else 76.dp).background(wx.card,RoundedCornerShape(16.dp)).border(.5.dp,wx.border,RoundedCornerShape(16.dp)).clickable{expanded=!expanded;Data.prefs(ctx).edit().putBoolean(key,expanded).apply()}.padding(horizontal=14.dp,vertical=11.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(title,fontSize=11.sp,letterSpacing=.8.sp,fontWeight=FontWeight.Medium,color=wx.faint,fontFamily=FontFamily.SansSerif,maxLines=if(expanded)1 else 2,overflow=TextOverflow.Ellipsis);Text(summary,fontSize=14.sp,color=wx.fg.copy(alpha=.94f),fontFamily=FontFamily.SansSerif,maxLines=if(expanded)1 else 2,overflow=TextOverflow.Ellipsis)};Text(if(expanded)"▾" else "▸",color=wx.dim,fontSize=18.sp)}
  if(expanded){Spacer(Modifier.height(10.dp));content()}
 }
}
@Composable fun PrecipitationMap(lat:Double,lon:Double,temp:Int?=null,symbol:String="",onOpen:()->Unit){
 Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(14.dp))){
   RadarWebView(lat,lon,Modifier.fillMaxSize(),preview=true,temp=temp,symbol=symbol)
   // Tap anywhere on the preview opens full-screen (Prem: expand was a hassle).
   Box(Modifier.fillMaxSize().clickable{onOpen()})
   Text("Tap to open ↗",color=Color.White,fontSize=12.sp,modifier=Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color(0xDD183A66),RoundedCornerShape(9.dp)).padding(horizontal=8.dp,vertical=4.dp))
 }
}
@Composable fun MoonCard(){
 val date=java.time.LocalDate.now(); val knownNew=java.time.LocalDate.of(2000,1,6); val days=java.time.temporal.ChronoUnit.DAYS.between(knownNew,date).toDouble();val age=((days%29.530588853)+29.530588853)%29.530588853; val illumination=((1-kotlin.math.cos(2*Math.PI*age/29.530588853))/2*100).roundToInt(); val name=when{age<1.85->"New Moon";age<5.54->"Waxing Crescent";age<9.23->"First Quarter";age<12.92->"Waxing Gibbous";age<16.61->"Full Moon";age<20.30->"Waning Gibbous";age<23.99->"Last Quarter";else->"Waning Crescent"}
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(name,fontSize=23.sp);Text("Approx. $illumination% illuminated",fontSize=15.sp);Text("Next full moon in ~${((14.765-age+29.530588853)%29.530588853).roundToInt()} days",fontSize=13.sp,color=LocalWx.current.dim)};Text(if(age<14.76)"◐" else "◑",fontSize=60.sp,color=LocalWx.current.fg)}
 Text("Astronomical estimate; moonrise requires a separate data source.",fontSize=11.sp,color=LocalWx.current.dim)
}
@Composable fun WindCompass(direction:Float){val fg=LocalWx.current.fg;Canvas(Modifier.size(112.dp)){val center=Offset(size.width/2,size.height/2);drawCircle(fg.copy(alpha=.09f),size.minDimension*.47f);drawCircle(fg.copy(alpha=.45f),size.minDimension*.44f,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()));for(i in 0..35){val a=i*Math.PI/18;val r=size.minDimension*.41f;val outer=size.minDimension*.46f;drawLine(fg.copy(alpha=.35f),Offset(center.x+(r*cos(a)).toFloat(),center.y+(r*sin(a)).toFloat()),Offset(center.x+(outer*cos(a)).toFloat(),center.y+(outer*sin(a)).toFloat()),1f)};val rad=(direction-90)*Math.PI/180;drawLine(fg,center,Offset(center.x+(size.minDimension*.35*cos(rad)).toFloat(),center.y+(size.minDimension*.35*sin(rad)).toFloat()),5.dp.toPx(),StrokeCap.Round)} }
@Composable fun Sky(code:Int,day:Boolean,cloudCover:Int=50,windKmh:Double=0.0,nowMin:Int=720,sunriseMin:Int=420,sunsetMin:Int=1140){
 val phase by rememberInfiniteTransition(label="sky").animateFloat(0f,1f,infiniteRepeatable(tween(45000,easing=LinearEasing)),label="motion")
 val fast by rememberInfiniteTransition(label="fx").animateFloat(0f,1f,infiniteRepeatable(tween(24000,easing=LinearEasing)),label="particles")
 val rain=code in 51..67||code in 80..82;val thunder=code in 95..99;val snow=code in 71..77||code in 85..86;val fog=code==45||code==48
 // Same lake/hills/greenery place at every hour; light follows the
 // city's real sunrise/sunset. dayF 0=night 1=full day, warmF peaks
 // at sunrise/sunset. Animated so changing city crossfades smoothly.
 val span=(sunsetMin-sunriseMin).coerceAtLeast(60)
 val sunProg=((nowMin-sunriseMin).toFloat()/span)
 val elev=if(sunProg in 0f..1f)sin(sunProg*3.14159f) else -0.25f
 val dayTarget=((elev+0.12f)/0.55f).coerceIn(0f,1f)
 val warmTarget=maxOf(0f,1f-abs(nowMin-sunriseMin)/95f,1f-abs(nowMin-sunsetMin)/95f)
 val dayF by animateFloatAsState(dayTarget,tween(2200),label="dayF")
 val warmF by animateFloatAsState(warmTarget,tween(2200),label="warmF")
 val sunProgA by animateFloatAsState(sunProg.coerceIn(-0.25f,1.25f),tween(2200),label="sunProg")
 Canvas(Modifier.fillMaxSize()){
  fun mix(night:Color,dayC:Color,warm:Color?=null):Color{
   var c=lerp(night,dayC,dayF)
   if(warm!=null)c=lerp(c,warm,warmF*.65f)
   return c
  }
  val W=size.width;val H=size.height
  // Scene band compressed under the header (Samsung-style placement):
  // sky + hills/lake/greenery end just above the first card on phone
  // and tablet portrait/landscape; deep blue fills the cards area.
  // Dedicated tall scene band: ~365dp phone, 470-520dp tablet.
  val widthDp=W/1.dp.toPx()
  val targetDp=when{widthDp>=840f->520f;widthDp>=600f->470f;else->365f}
  val sceneBottom=minOf(targetDp.dp.toPx(),maxOf(330.dp.toPx(),H*.58f))
  val lakeH=sceneBottom*.20f
  val grassH=sceneBottom*.18f
  val horizon=sceneBottom-lakeH-grassH
  val deepBlue=mix(Color(0xFF16305E),Color(0xFF1E4E9E),Color(0xFF3A3E7E))
  drawRect(deepBlue)
  // Sky
  val skyTop=mix(Color(0xFF1B2E5E),Color(0xFF5E9CCB),Color(0xFF7E7FB4))
  val skyMid=mix(Color(0xFF33507F),Color(0xFF93BDD9),Color(0xFFE8A37C))
  val skyLow=mix(Color(0xFF4A6FA0),Color(0xFFC4DCEA),Color(0xFFF7C489))
  drawRect(Brush.verticalGradient(listOf(skyTop,skyMid,skyLow),0f,horizon*1.05f),size=androidx.compose.ui.geometry.Size(W,horizon*1.05f))
  // Stars at night, gentle twinkle
  if(dayF<.55f)for(i in 0..89){
   var hh=(i+1)*374761393+17*668265263;hh=(hh xor (hh ushr 13))*1274126177;hh=hh xor (hh ushr 16)
   val sx=(hh and 0xFFFF)/65535f*W
   var h2=(i+1)*2246822519.toInt()+31*668265263;h2=(h2 xor (h2 ushr 13))*1274126177;h2=h2 xor (h2 ushr 16)
   val sy=(h2 and 0xFFFF)/65535f*horizon*.85f
   val tw=.35f+.65f*abs(sin(phase*6.283f+i*1.7f))
   drawCircle(Color.White.copy(alpha=(.55f-dayF)*tw),(.7f+(i%3)*.45f).dp.toPx(),Offset(sx,sy))
  }
  // Sun arc (day) / moon arc (night)
  val sunX=W*(.20f+.60f*sunProgA.coerceIn(0f,1f))
  val sunY=maxOf(64.dp.toPx(),horizon-horizon*.68f*sin(sunProgA.coerceIn(0f,1f)*3.14159f)-horizon*.06f)
  if(dayF>.03f||warmF>.05f){
   val glowR=W*(.30f+.16f*warmF+.015f*sin(phase*6.283f))
   val sunCol=lerp(Color(0xFFFFF0B8),Color(0xFFFF9E57),warmF)
   drawCircle(Brush.radialGradient(listOf(sunCol.copy(alpha=.50f*maxOf(dayF,warmF)),Color.Transparent),Offset(sunX,sunY),glowR),glowR,Offset(sunX,sunY))
   if(cloudCover<85)drawCircle(sunCol.copy(alpha=.95f),minOf(W*.042f,34.dp.toPx()),Offset(sunX,sunY))
  }
  if(dayF<.6f){
   val nightProg=if(nowMin>sunsetMin)(nowMin-sunsetMin).toFloat()/((1440-sunsetMin+sunriseMin).coerceAtLeast(60))
     else (nowMin+1440-sunsetMin).toFloat()/((1440-sunsetMin+sunriseMin).coerceAtLeast(60))
   val moonR=minOf(W*.046f,38.dp.toPx())
   val moonX=W*(.72f+.12f*nightProg.coerceIn(0f,1f))
   val moonY=maxOf(moonR+54.dp.toPx(),horizon*.42f)
   val ma=(.6f-dayF).coerceIn(0f,.6f)/.6f
   drawCircle(Brush.radialGradient(listOf(Color(0xFFDCE9F7).copy(alpha=.38f*ma),Color.Transparent),Offset(moonX,moonY),moonR*3.2f),moonR*3.2f,Offset(moonX,moonY))
   drawCircle(Color(0xFFF6F9FF).copy(alpha=.96f*ma),moonR,Offset(moonX,moonY))
   drawCircle(skyMid.copy(alpha=.88f*ma),moonR*.84f,Offset(moonX+moonR*.46f,moonY-moonR*.18f))
  }
  // Soft drifting clouds, tinted by phase
  val cloudCol=mix(Color(0xFF7E97BE),Color(0xFFEAF3FA),Color(0xFFF6C9A8))
  val cloudDark=mix(Color(0xFF46618C),Color(0xFF7FA6C2),Color(0xFF9A7E96))
  for(i in 0..13){val x=((i*.173f+phase*(.012f+(i%3)*.007f))%1.4f-.2f)*W;val y=(.04f+(i%6)*.11f)*horizon;val r=W*(.36f+(i%3)*.10f);val cc=(if(i%2==0)cloudCol else cloudDark).copy(alpha=.30f);drawOval(Brush.radialGradient(listOf(cc,Color.Transparent),Offset(x,y),r),topLeft=Offset(x-r,y-r*.26f),size=androidx.compose.ui.geometry.Size(r*2,r*.52f))}
  val cloudCount=(cloudCover.coerceIn(0,100)/4).coerceAtLeast(if(code>=2)6 else 2)
  for(i in 0 until cloudCount){val x=((i*.173f+phase*(.035f+(i%3)*.025f))%1.35f-.15f)*W;val y=(.16f+(i%7)*.11f)*horizon;val r=W*(.24f+(i%3)*.07f);drawOval(Brush.radialGradient(listOf(cloudCol.copy(alpha=.22f),Color.Transparent),Offset(x,y),r),topLeft=Offset(x-r,y-r*.28f),size=androidx.compose.ui.geometry.Size(r*2,r*.56f))}
  // Distant hills silhouette
  val hillCol=mix(Color(0xFF16365E),Color(0xFF5E8CA3),Color(0xFF6E6A8E))
  val hills=Path().apply{moveTo(0f,horizon);cubicTo(W*.18f,horizon-horizon*.075f,W*.30f,horizon-horizon*.015f,W*.46f,horizon-horizon*.040f);cubicTo(W*.62f,horizon-horizon*.065f,W*.74f,horizon-horizon*.010f,W*.86f,horizon-horizon*.050f);cubicTo(W*.94f,horizon-horizon*.075f,W,horizon-horizon*.045f,W,horizon);close()}
  drawPath(hills,hillCol.copy(alpha=.85f))
  // Lake with shimmer + sun/moon reflection
  val lakeTop=mix(Color(0xFF1E6FA8),Color(0xFF7FB6CF),Color(0xFFE9A87E))
  val lakeBot=mix(Color(0xFF0F4E86),Color(0xFF4E93B4),Color(0xFFB87E8E))
  drawRect(Brush.verticalGradient(listOf(lakeTop,lakeBot)),topLeft=Offset(0f,horizon),size=androidx.compose.ui.geometry.Size(W,lakeH))
  for(i in 0..26){
   val yy=horizon+lakeH*.06f+i*(lakeH*.035f)
   val wob=sin(phase*6.283f*2f+i*2.3f)*W*.012f
   val segW=W*(.05f+((i*37)%10)*.012f)
   val xx=((i*.618f)%1f)*W+wob
   drawLine(Color.White.copy(alpha=.14f+.10f*dayF+.12f*warmF),Offset(xx,yy),Offset(xx+segW,yy),1.4f,StrokeCap.Round)
  }
  if(dayF>.05f||warmF>.05f)for(i in 0..15){
   val yy=horizon+lakeH*.05f+i*(lakeH*.058f)
   val spread=W*(.012f+i*.004f)
   val wob=sin(phase*6.283f*3f+i*1.9f)*spread*.5f
   drawLine(lerp(Color(0xFFFFF0B8),Color(0xFFFF9E57),warmF).copy(alpha=.30f*maxOf(dayF,warmF)),Offset(sunX-spread+wob,yy),Offset(sunX+spread+wob,yy),2f,StrokeCap.Round)
  }
  if(dayF<.6f)for(i in 0..15){
   val yy=horizon+lakeH*.06f+i*(lakeH*.056f)
   val spread=W*(.010f+i*.0035f)
   val wob=sin(phase*6.283f*3f+i*1.9f)*spread*.5f
   drawLine(Color(0xFFDCE9F7).copy(alpha=.34f),Offset(W*.78f-spread+wob,yy),Offset(W*.78f+spread+wob,yy),2f,StrokeCap.Round)
  }
  // Realistic layered foreground (original drawn): rolling grass in
  // far/mid/near depth layers, texture patches, winding path, rocks,
  // bushes/trees at the edges, sandy foam shoreline. Grass blades and
  // bushes bend/sway with the real wind speed; gentle waves lap shore.
  val shoreY=horizon+lakeH
  val grassH2=sceneBottom-shoreY
  val windF=(windKmh/55.0).toFloat().coerceIn(0f,1.4f) // 0 calm .. 1+ strong
  fun hash(i:Int,salt:Int):Float{var h=(i+1)*374761393+salt*668265263;h=(h xor (h ushr 13))*1274126177;h=h xor (h ushr 16);return (h and 0xFFFFFF)/16777216f}
  // Shore curve height at x (matches the cubic shore path below)
  fun shoreAt(xf:Float):Float=shoreY+grassH2*(.16f-.20f*sin(xf*3.14159f*1.15f+.35f)+.05f*sin(xf*6.283f*2.3f))
  val farTop=mix(Color(0xFF2A8A6E),Color(0xFF8FBE6E),Color(0xFFA8A45E))
  val farBot=mix(Color(0xFF1B6B54),Color(0xFF6FA85C),Color(0xFF7E8A4E))
  val midTop=mix(Color(0xFF1E7A5E),Color(0xFF74B45E),Color(0xFF93A257))
  val midBot=mix(Color(0xFF14573F),Color(0xFF4E8A48),Color(0xFF5E7A42))
  val nearTop=mix(Color(0xFF17684E),Color(0xFF5CA653),Color(0xFF7E944E))
  val nearBot=mix(Color(0xFF0B3D2C),Color(0xFF356B38),Color(0xFF445E32))
  // Three rolling layers, each lower/darker = nearer
  val layerCols=listOf(farTop to farBot,midTop to midBot,nearTop to nearBot)
  for(layer in 0..2){
   val topBase=shoreY+grassH2*(layer*.30f)
   val amp=grassH2*(.16f-layer*.03f)
   val path=Path().apply{
    moveTo(0f,sceneBottom)
    for(seg in 0..24){val xf=seg/24f;val y=if(layer==0)shoreAt(xf) else topBase+amp*sin(xf*6.283f*(1.1f+layer*.45f)+layer*1.9f)+amp*.45f*sin(xf*6.283f*2.7f+layer*4.1f);lineTo(xf*W,y)}
    lineTo(W,sceneBottom);close()}
   drawPath(path,Brush.verticalGradient(listOf(layerCols[layer].first,layerCols[layer].second),topBase,sceneBottom))
  }
  // Soft texture patches: varied green/teal/warm blotches, depth-scaled
  val patchCols=listOf(
   mix(Color(0xFF2E9A74),Color(0xFF9CCB72),Color(0xFFB5AC62)),
   mix(Color(0xFF12604A),Color(0xFF4E9448),Color(0xFF677F3E)),
   mix(Color(0xFF1E7A6E),Color(0xFF7AB86A),Color(0xFF9A9A58)),
   mix(Color(0xFF0E4D3A),Color(0xFF3E7A44),Color(0xFF556E38)))
  for(i in 0..139){
   val xf=hash(i,61);val depth=hash(i,62)
   val py=shoreY+grassH2*(.06f+depth*.90f)
   if(py<shoreAt(xf)+2f)continue
   val pr=W*(.018f+depth*.075f)*(0.6f+hash(i,63))
   val pc=patchCols[i%4].copy(alpha=.16f+hash(i,64)*.20f)
   drawOval(Brush.radialGradient(listOf(pc,Color.Transparent),Offset(xf*W,py),pr),topLeft=Offset(xf*W-pr,py-pr*.30f),size=androidx.compose.ui.geometry.Size(pr*2,pr*.60f))
  }
  // Winding light path from bottom centre up to the shore
  val pathCol=mix(Color(0xFF9AA48E),Color(0xFFE4D9B4),Color(0xFFE8C49A))
  for(pass in 0..1){
   val trail=Path().apply{
    for(seg in 0..28){val t=seg/28f;val y=sceneBottom-t*grassH2*.94f;val x=W*(.54f-.16f*sin(t*3.4f)+.05f*sin(t*7.1f));if(seg==0)moveTo(x,y)else lineTo(x,y)}}
   drawPath(trail,pathCol.copy(alpha=if(pass==0).20f else .34f),style=androidx.compose.ui.graphics.drawscope.Stroke(width=(if(pass==0)W*.030f else W*.016f).coerceAtLeast(3f),cap=StrokeCap.Round))
  }
  // Sandy shoreline + animated foam where grass meets lake
  val sandCol=mix(Color(0xFF8E9684),Color(0xFFE8DCB2),Color(0xFFF0CDA0))
  val shorePath=Path().apply{for(seg in 0..36){val xf=seg/36f;val y=shoreAt(xf);if(seg==0)moveTo(xf*W,y)else lineTo(xf*W,y)}}
  drawPath(shorePath,sandCol.copy(alpha=.55f),style=androidx.compose.ui.graphics.drawscope.Stroke(width=grassH2*.10f,cap=StrokeCap.Round))
  for(wave in 0..2){
   val wob=sin(phase*6.283f*2f+wave*2.1f)*grassH2*.035f
   val foam=Path().apply{for(seg in 0..36){val xf=seg/36f;val y=shoreAt(xf)-grassH2*(.045f+wave*.05f)+wob+sin(xf*25f+phase*12.566f+wave*2f)*1.6f;if(seg==0)moveTo(xf*W,y)else lineTo(xf*W,y)}}
   drawPath(foam,Color.White.copy(alpha=.34f-wave*.09f),style=androidx.compose.ui.graphics.drawscope.Stroke(width=(2.6f-wave*.6f).dp.toPx(),cap=StrokeCap.Round))
  }
  // Thousands of tiny grass blades/tufts: varied height/colour/depth,
  // bending with real wind (lean + travelling gust waves)
  val bladeCols=listOf(
   mix(Color(0xFF3DB389),Color(0xFFA8D97E),Color(0xFFC2B96E)),
   mix(Color(0xFF2A9A72),Color(0xFF86C464),Color(0xFFA8AC5E)),
   mix(Color(0xFF1E7A5E),Color(0xFF64AC54),Color(0xFF8A9A52)),
   mix(Color(0xFF57C49A),Color(0xFFC4E894),Color(0xFFD8C67E)),
   mix(Color(0xFF14604A),Color(0xFF4E9448),Color(0xFF6E8444)))
  val bladeCount=2400
  for(i in 0 until bladeCount){
   val xf=hash(i,71);val depth=hash(i,72)
   val gy=shoreY+grassH2*(.05f+depth*.94f)
   if(gy<shoreAt(xf)+1f)continue
   val gx=xf*W
   val bh=(2.2f+depth*depth*9.5f)*(0.55f+hash(i,73)*0.9f)
   val gust=sin(phase*6.283f*(2f+windF*3f)-xf*9f+depth*3f)
   val lean=(windF*7.5f+gust*(1.2f+windF*4.5f))*(0.35f+depth)
   val sway=sin(phase*6.283f*2f+i*.37f)*(0.5f+windF*1.6f)
   val bc=bladeCols[i%5].copy(alpha=.55f+depth*.45f)
   drawLine(bc,Offset(gx,gy),Offset(gx+lean+sway,gy-bh.dp.toPx()),(0.7f+depth*1.1f),StrokeCap.Round)
   if(i%3==0)drawLine(bc.copy(alpha=.7f),Offset(gx,gy),Offset(gx+lean*.7f-2.2f+sway,gy-bh*.72f.dp.toPx()),0.7f,StrokeCap.Round)
  }
  // Scattered rocks with highlight + shadow
  val rockCol=mix(Color(0xFF5E6E72),Color(0xFF9AA4A2),Color(0xFFA89A8E))
  for(i in 0..17){
   val xf=.04f+hash(i,81)*.92f;val depth=hash(i,82)
   val ry=shoreY+grassH2*(.22f+depth*.72f);if(ry<shoreAt(xf)+4f)continue
   val rr=(3f+depth*11f)*(0.6f+hash(i,83)*0.8f)
   drawOval(Color.Black.copy(alpha=.22f),topLeft=Offset(xf*W-rr,ry+rr*.28f),size=androidx.compose.ui.geometry.Size(rr*2.1f,rr*.55f))
   drawOval(Brush.radialGradient(listOf(rockCol.copy(alpha=.95f),rockCol.copy(alpha=.55f)),Offset(xf*W-rr*.3f,ry-rr*.35f),rr*1.5f),topLeft=Offset(xf*W-rr,ry-rr*.62f),size=androidx.compose.ui.geometry.Size(rr*2,rr*1.24f))
  }
  // Bushes + small trees at the edges, swaying with wind
  val bushDark=mix(Color(0xFF0E4D3A),Color(0xFF3E7A44),Color(0xFF4E6E3E))
  val bushLite=mix(Color(0xFF2A8A6E),Color(0xFF74B45E),Color(0xFF93A257))
  val trunkCol=mix(Color(0xFF3A2E28),Color(0xFF6B4A34),Color(0xFF7A5138))
  fun DrawScope.bush(cx:Float,baseY:Float,r:Float,seed:Int){
   val sway=sin(phase*6.283f*(1.5f+windF*2.5f)+seed*1.7f)*(1.5f+windF*6f)
   drawOval(Color.Black.copy(alpha=.20f),topLeft=Offset(cx-r*1.15f,baseY-r*.18f),size=androidx.compose.ui.geometry.Size(r*2.3f,r*.42f))
   for(k in 0..8){
    val ang=hash(seed*10+k,91)*6.283f;val dist=hash(seed*10+k,92)*r*.62f
    val bx=cx+cos(ang)*dist+sway*(0.4f+hash(seed*10+k,93)*.6f)
    val by=baseY-r*.55f+sin(ang)*dist*.55f
    val br=r*(.34f+hash(seed*10+k,94)*.34f)
    drawCircle(Brush.radialGradient(listOf(bushLite.copy(alpha=.92f),bushDark.copy(alpha=.92f)),Offset(bx-br*.3f,by-br*.35f),br*1.4f),br,Offset(bx,by))
   }
  }
  fun DrawScope.tree(cx:Float,baseY:Float,h:Float,seed:Int){
   val sway=sin(phase*6.283f*(1.5f+windF*2.5f)+seed*2.3f)*(2f+windF*9f)
   drawLine(trunkCol,Offset(cx,baseY),Offset(cx+sway*.35f,baseY-h*.52f),h*.055f,StrokeCap.Round)
   drawLine(trunkCol,Offset(cx+sway*.2f,baseY-h*.34f),Offset(cx-h*.20f+sway*.6f,baseY-h*.58f),h*.032f,StrokeCap.Round)
   drawLine(trunkCol,Offset(cx+sway*.2f,baseY-h*.38f),Offset(cx+h*.20f+sway*.6f,baseY-h*.62f),h*.032f,StrokeCap.Round)
   bush(cx+sway,baseY-h*.52f,h*.42f,seed+40)
  }
  tree(W*.045f,shoreY+grassH2*.52f,grassH2*.95f,3)
  tree(W*.955f,shoreY+grassH2*.48f,grassH2*1.05f,7)
  tree(W*.115f,shoreY+grassH2*.34f,grassH2*.62f,11)
  bush(W*.07f,sceneBottom-grassH2*.06f,grassH2*.30f,13)
  bush(W*.93f,sceneBottom-grassH2*.04f,grassH2*.34f,17)
  bush(W*.20f,shoreY+grassH2*.30f,grassH2*.16f,19)
  bush(W*.84f,shoreY+grassH2*.26f,grassH2*.15f,23)
  // Warm sunlit / moonlit sheen over the foreground
  drawOval(Brush.radialGradient(listOf(Color(0xFFFFF3C4).copy(alpha=.18f*dayF+.16f*warmF),Color.Transparent),Offset(W*.62f,shoreY+grassH2*.4f),W*.42f),topLeft=Offset(W*.20f,shoreY-grassH2*.3f),size=androidx.compose.ui.geometry.Size(W*.84f,grassH2*1.3f))
  if(dayF<.6f)drawOval(Brush.radialGradient(listOf(Color(0xFFDCE9F7).copy(alpha=.13f),Color.Transparent),Offset(W*.78f,shoreY+grassH2*.35f),W*.30f),topLeft=Offset(W*.48f,shoreY-grassH2*.2f),size=androidx.compose.ui.geometry.Size(W*.60f,grassH2*1.1f))
  drawRect(Brush.verticalGradient(listOf(Color.Transparent,deepBlue),sceneBottom-34.dp.toPx(),sceneBottom),topLeft=Offset(0f,sceneBottom-34.dp.toPx()),size=androidx.compose.ui.geometry.Size(W,34.dp.toPx()))
  // Readability scrim behind header text, stronger in bright day
  drawRect(Brush.verticalGradient(listOf(Color(0xFF10263A).copy(alpha=.08f+.12f*dayF),Color.Transparent)),size=androidx.compose.ui.geometry.Size(W,sceneBottom))
  if(fog)for(i in 0..7){val y=size.height*(.18f+i*.1f)+sin(phase*6.283f+i)*8f;drawRect(Brush.horizontalGradient(listOf(Color.Transparent,Color.White.copy(alpha=.20f),Color.Transparent)),topLeft=Offset(0f,y),size=androidx.compose.ui.geometry.Size(size.width,size.height*.045f))}
  if(thunder&&(fast in .48f.. .52f||fast in .86f.. .89f))drawRect(Color.White.copy(alpha=.18f))
 // Layered soft particles like the reference: many blurred flakes of
 // varying size/depth drifting slowly (snow), or fine slanted streaks
 // (rain). Depth drives size, alpha, blur halo and fall speed.
 val drift=(windKmh/60.0).toFloat().coerceIn(0f,1.2f)
 // Per-particle hash randomization: x, y phase, depth, speed, sway and
 // size each come from an independent integer hash of the index, so no
 // rows, columns, diagonals or lines form (the old i*irrational seeds
 // were correlated and drew a visible lattice). Fall cycles and sway
 // frequencies are whole numbers so the 24s loop is seamless.
 fun rnd(i:Int,salt:Int):Float{
   var h=(i+1)*374761393+salt*668265263
   h=(h xor (h ushr 13))*1274126177
   h=h xor (h ushr 16)
   return (h and 0xFFFFFF)/16777216f
 }
 if(snow)for(i in 0..229){
   val seedX=rnd(i,11); val seedY=rnd(i,23); val depth=rnd(i,37)
   val tier=rnd(i,41); val sizeJ=rnd(i,53); val alphaJ=rnd(i,67)
   val swayPhase=rnd(i,71)*6.283f; val swayAmp=(2f+rnd(i,83)*(4f+depth*11f))
   val swayCycles=1+(rnd(i,97)*3f).toInt()          // 1..3 whole cycles
   val cycles=if(rnd(i,101)<.45f+depth*.35f)2f else 1f  // whole falls/loop
   val y=(((seedY+fast*cycles)%1f)*1.06f-.03f)*size.height
   val sway=sin(fast*swayCycles*6.283f+swayPhase)*swayAmp
   val x=seedX*size.width+sway+drift*(3f+depth*9f)
   // Premium subtle: mostly tiny flakes, few medium soft, very few
   // large faint (tier is random, not index bands).
   val r=when{ tier<.72f -> (.5f+depth*.75f); tier<.92f -> (1.25f+depth*.75f); else -> (2.4f+depth*1.1f) }*(0.8f+sizeJ*.45f)
   val a=(when{ tier<.72f -> .15f+depth*.28f; tier<.92f -> .18f+depth*.20f; else -> .07f+depth*.08f })*(0.75f+alphaJ*.5f)
   val rPx=r.dp.toPx()
   if(tier>=.72f)drawCircle(Brush.radialGradient(
     listOf(Color(0xFFEDF4FA).copy(alpha=a*.5f),Color.Transparent),
     Offset(x,y),rPx*2.6f),rPx*2.6f,Offset(x,y))
   drawCircle(Color(0xFFEDF4FA).copy(alpha=a.coerceAtMost(.5f)),rPx,Offset(x,y))
 }
 // Realistic rain: many short, thin, faint drops, hash-randomized like
 // the snow so no lines/columns form. Whole fall cycles = seamless.
 if(rain||thunder)for(i in 0..449){
   val seedX=rnd(i,211); val seedY=rnd(i,223); val depth=rnd(i,227)
   val jitter=rnd(i,229); val alphaJ=rnd(i,233)
   val cycles=(15f+depth*13f+jitter*4f).toInt().toFloat()  // whole falls/loop
   val y=(((seedY+fast*cycles)%1f)*1.06f-.03f)*size.height
   val x=seedX*size.width+drift*(2f+depth*6f)
   val len=(8f+depth*10f)*(0.75f+jitter*.5f)
   val lenPx=len.dp.toPx()
   val slant=lenPx*(.06f+drift*.16f)
   drawLine(Color(0xFFBFD4EA).copy(alpha=((.08f+depth*.17f)*(0.7f+alphaJ*.6f)).coerceAtMost(.3f)),
     Offset(x,y),Offset(x-slant,y+lenPx),(0.55f+depth*.5f).dp.toPx(),StrokeCap.Round)
 }
 }
}
