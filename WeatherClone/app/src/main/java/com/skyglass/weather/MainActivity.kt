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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
 val snow=code in 71..77||code in 85..86; val fog=code==45||code==48
 if(day&&(snow||fog)){
  val ink=Color(0xFF12263F)
  return WxTheme(true,ink,ink.copy(alpha=.80f),ink.copy(alpha=.66f),
   Color.White.copy(alpha=.44f),ink.copy(alpha=.22f),ink.copy(alpha=.10f),
   Color(0xFF0B5FA5),Color(0xFF8A5200),Color(0xFF146C2E),Color(0xFFB3261E))
 }
 if(day) return WxDark.copy(card=Color.Black.copy(alpha=.20f),border=Color.White.copy(alpha=.20f))
 return WxDark
}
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
 // v3.20.5: edge-to-edge full-screen sky restored. Header + driving bar
 // are hoisted OUTSIDE the pager/pull-refresh (which consume insets), and
 // top padding = max(statusBars, displayCutout) inset + 8dp, read here at
 // the Screen root where nothing has consumed it.
 val topInset=WindowInsets.statusBars.union(WindowInsets.displayCutout).asPaddingValues().calculateTopPadding()
 var place by remember{mutableStateOf(Data.place(this))}; var data by remember{mutableStateOf(runCatching{JSONObject(Data.prefs(this).getString("cache","")!!)}.getOrNull())}; var error by remember{mutableStateOf("")}; var refresh by remember{mutableIntStateOf(0)}; var search by remember{mutableStateOf(false)}; var query by remember{mutableStateOf("")}; var results by remember{mutableStateOf(emptyList<Place>())}; var saved by remember{mutableStateOf(Data.prefs(this).getString("cities_ordered",null)?.split("\n")?.filter{it.isNotBlank()} ?: Data.prefs(this).getStringSet("cities",emptySet())!!.toList().sorted())}; var searchError by remember{mutableStateOf("")}; var air by remember{mutableStateOf<JSONObject?>(null)}; var showRadar by remember{mutableStateOf(false)}; var selectedDay by remember{mutableStateOf<Int?>(null)}; var selectedMetric by remember{mutableStateOf<String?>(null)}; var metricDay by remember{mutableIntStateOf(0)}; var hourlyMode by remember{mutableIntStateOf(0)}
 var imperial by remember{mutableStateOf(Data.prefs(this).getBoolean("imperial",false))}
 var alertsOn by remember{mutableStateOf(Data.prefs(this).getBoolean("alerts_on",false))}
 var wxAlerts by remember{mutableStateOf(emptyList<WxAlert>())}
 var rainSoon by remember{mutableStateOf<Int?>(null)}; var minuteVals by remember{mutableStateOf(emptyList<Double>())}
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
 fun choose(p:Place){
   val entry="${p.name}|${p.lat}|${p.lon}"
   if(true){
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
 LaunchedEffect(place,refresh){air=runCatching{withContext(Dispatchers.IO){Data.airQuality(place)}}.getOrNull()}
 LaunchedEffect(place,refresh){
   val places=(listOf(place)+saved.mapNotNull{val a=it.split("|");if(a.size==3)runCatching{Place(a[0],a[1].toDouble(),a[2].toDouble())}.getOrNull() else null}).map{Data.displayPlace(this@MainActivity,it)}
   wxAlerts=runCatching{withContext(Dispatchers.IO){Alerts.fetchFor(places)}}.getOrDefault(emptyList())
   if(alertsOn) wxAlerts.forEach{Alerts.post(this@MainActivity,it.id,"⚠ "+it.title,it.area+" · "+it.source)}
   val ph=runCatching{withContext(Dispatchers.IO){precipNextHour(place)}}.getOrNull(); rainSoon=ph?.first; minuteVals=ph?.second?:emptyList()
   val rs=rainSoon
   if(alertsOn&&rs!=null) Alerts.post(this@MainActivity,"rain:${place.name}:${System.currentTimeMillis()/3600000}","🌧 Rain starting in ~$rs min","Precipitation expected soon in ${place.name.substringBefore(",")} (Open-Meteo).")
 }
 LaunchedEffect(query){results=emptyList();searchError=""; if(query.length>=2){delay(450);try{results=withContext(Dispatchers.IO){Data.search(query)}}catch(e:CancellationException){throw e}catch(e:Exception){searchError="Search unavailable"}}}
 val c=data?.optJSONObject("current"); val d=data?.optJSONObject("daily"); val h=data?.optJSONObject("hourly"); val code=c?.optInt("weather_code",-1)?:-1; val day=c?.optInt("is_day",1)==1
 val todayIdx=run{ val dates=d?.optJSONArray("time"); val today=c?.optString("time")?.take(10); val found=(0 until (dates?.length()?:0)).firstOrNull{dates!!.optString(it)==today}; found ?: 0 }
 Box(Modifier.fillMaxSize()){Sky(code,day,c?.optInt("cloud_cover",50)?:50,c?.optDouble("wind_speed_10m",0.0)?:0.0);
 Column(Modifier.fillMaxSize()){
 CompositionLocalProvider(LocalWx provides wxThemeFor(code,day),LocalContentColor provides wxThemeFor(code,day).fg) {
  Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,top=topInset+8.dp)){
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){CircleBtn("☷︎"){search=true};Spacer(Modifier.weight(1f));Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){CircleBtn("↻︎"){refresh++};CircleBtn("⚙︎"){showSettings=true}}}
   Spacer(Modifier.height(10.dp)); DrivingBar(Data.displayPlace(this@MainActivity,place).name.substringBefore(","),c?.optDouble("temperature_2m")?.roundToInt(),Data.condition(code),c?.optDouble("wind_speed_10m")?.roundToInt(),speedUnit,wxAlerts.size){showDriving=true}
  }
 }
 Box(Modifier.weight(1f).fillMaxWidth()){
 HorizontalPager(state=pagerState,modifier=Modifier.fillMaxSize(),key={ i -> cityList[i].let { "${it.lat},${it.lon}" } }) { page ->
 if(page != pagerState.currentPage) {
   Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){ Text(cityList[page].name,color=wxThemeFor(code,day).fg,fontSize=30.sp) }
 } else {
  CompositionLocalProvider(LocalWx provides wxThemeFor(code,day),LocalContentColor provides wxThemeFor(code,day).fg) { androidx.compose.material3.pulltorefresh.PullToRefreshBox(isRefreshing=refreshing,onRefresh={refresh++},modifier=Modifier.fillMaxSize()){ Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,top=4.dp,bottom=64.dp),horizontalAlignment=Alignment.CenterHorizontally){
Spacer(Modifier.height(6.dp)); if(gpsMessage.isNotEmpty()){ TextButton(onClick={requestGps()}){Text("➤︎ Showing ${place.name.substringBefore(",")} — tap to use your location",color=LocalWx.current.dim,fontSize=13.sp)} }
 if(gps!=null&&place.lat==gps!!.lat&&place.lon==gps!!.lon) Text("➤︎ HOME",fontSize=12.sp,letterSpacing=1.2.sp,color=LocalWx.current.dim,fontFamily=FontFamily.SansSerif)
 Text(Data.displayPlace(this@MainActivity,place).name.substringBefore(","),fontSize=if(Data.displayPlace(this@MainActivity,place).name.length>20)26.sp else 34.sp,fontWeight=FontWeight.Normal,fontFamily=FontFamily.SansSerif); val shownTemp by animateIntAsState(c?.optDouble("temperature_2m")?.roundToInt()?:0,spring(dampingRatio=.9f,stiffness=120f),label="temp"); Text(if(c!=null)"$shownTemp°" else "—",fontSize=96.sp,fontWeight=FontWeight.Thin,lineHeight=100.sp,letterSpacing=(-2).sp,fontFamily=FontFamily.SansSerif); Text(Data.condition(code),fontSize=20.sp,fontWeight=FontWeight.Normal,fontFamily=FontFamily.SansSerif); if(d!=null) Text("H:${d.num("temperature_2m_max",todayIdx)}°  L:${d.num("temperature_2m_min",todayIdx)}°",fontSize=17.sp,fontFamily=FontFamily.SansSerif)
 if(error.isNotEmpty()) Text(error,color=LocalWx.current.warn);
 for(a in wxAlerts.take(3)){ Box(Modifier.fillMaxWidth().padding(vertical=4.dp).background(Color(0xFF7A1F1F).copy(alpha=.75f),RoundedCornerShape(12.dp)).padding(12.dp)){Column{Text("⚠︎ "+a.title,color=Color.White,fontWeight=FontWeight.Bold,fontSize=16.sp);Text(a.area+" · "+a.source,color=Color.White.copy(alpha=.85f),fontSize=13.sp)}} }
 if(rainSoon!=null) Text("Rain starting in ~$rainSoon min",color=LocalWx.current.accent,fontSize=16.sp,fontWeight=FontWeight.Medium); if(c!=null) ExplainDayButton(place,c,h,d,wxAlerts,rainSoon,imperial,speedUnit,todayIdx); if(data==null&&error.isEmpty()) CircularProgressIndicator(Modifier.padding(24.dp)); if(gpsMessage.isNotEmpty()) Text(gpsMessage)
 Spacer(Modifier.height(30.dp))
 if(h!=null&&c!=null){val times=h.optJSONArray("time"); val now=c.optString("time").take(13); val start=(0 until (times?.length()?:0)).firstOrNull{times!!.optString(it).take(13)==now}?:0
  MinutePrecipCard(code,minuteVals,imperial)
  HourlyCard(h,start,times,hourlyMode,{hourlyMode=it},imperial,speedUnit){
   if(hourlyMode==1){selectedMetric="precipitation";metricDay=todayIdx}
   else if(hourlyMode==2){selectedMetric="wind";metricDay=todayIdx}
   else selectedDay=todayIdx
  }
 if(d!=null){Glass("10-DAY FORECAST · TAP A DAY FOR DETAILS"){val lows=(todayIdx until todayIdx+10).map{d.num("temperature_2m_min",it)};val highs=(todayIdx until todayIdx+10).map{d.num("temperature_2m_max",it)};val low=lows.min();val range=(highs.max()-low).coerceAtLeast(1);for(i in todayIdx until todayIdx+10){val date=d.optJSONArray("time")?.optString(i);Row(Modifier.fillMaxWidth().clickable{selectedDay=i}.padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically){Text(if(i==todayIdx)"Today" else runCatching{LocalDate.parse(date ?: "").dayOfWeek.getDisplayName(TextStyle.SHORT,Locale.ENGLISH)}.getOrDefault("—"),Modifier.width(62.dp));Column(Modifier.width(42.dp),horizontalAlignment=Alignment.CenterHorizontally){WxIcon(Data.symbol(d.num("weather_code",i)),21);val ch=d.num("precipitation_probability_max",i);if(ch>=20)Text("$ch%",color=LocalWx.current.accent,fontSize=11.sp)};Text("${lows[i-todayIdx]}°",Modifier.width(40.dp),color=LocalWx.current.dim);Canvas(Modifier.weight(1f).height(8.dp)){val mid=size.height/2;drawLine(Color.Black.copy(alpha=.28f),Offset(0f,mid),Offset(size.width,mid),5.dp.toPx(),StrokeCap.Round);drawLine(Brush.horizontalGradient(listOf(Color(0xFF5AC8FA),Color(0xFF7ED6A5),Color(0xFFFFD60A))),Offset(size.width*(lows[i-todayIdx]-low)/range,mid),Offset(size.width*(highs[i-todayIdx]-low)/range,mid),5.dp.toPx(),StrokeCap.Round);if(i==todayIdx&&c!=null){val cur=c.optDouble("temperature_2m").roundToInt();val fx=size.width*(cur-low).toFloat()/range;drawCircle(Color.White,4.5.dp.toPx(),Offset(fx.coerceIn(5f,size.width-5f),mid));drawCircle(Color.Black.copy(alpha=.35f),4.5.dp.toPx(),Offset(fx.coerceIn(5f,size.width-5f),mid),style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))}};Text("${highs[i-todayIdx]}°",Modifier.padding(start=10.dp).width(40.dp));Text("›",color=LocalWx.current.faint,fontSize=20.sp)};if(i<todayIdx+9) HorizontalDivider(color=LocalWx.current.border)}}}
 if(c!=null){
  Glass("PRECIPITATION MAP") { Text("Forecast precipitation near ${place.name.substringBefore(",")}",fontSize=14.sp,color=LocalWx.current.dim); Spacer(Modifier.height(8.dp)); PrecipitationMap(place.lat,place.lon,c.optDouble("temperature_2m").roundToInt(),Data.symbol(code,day)){showRadar=true}; Text("Tap Expand: Precipitation/Temperature/Air Quality/Wind/Snow layers + 12h forecast · v3.20.5",fontSize=12.sp,color=LocalWx.current.dim) }
  val aqi=air?.optJSONObject("current")?.optDouble("us_aqi",Double.NaN)
  TileGrid{
  if(h!=null) WinterCard(h,c)
  QueueCards(place,c,h,d,air,imperial,speedUnit,todayIdx,{showCameras=true},{showDriving=true})
  V319Cards(place,c,h,d,air,imperial,speedUnit,todayIdx){showCameras=true}
  InfoTile("AIR QUALITY",if(aqi!=null&&!aqi.isNaN())"AQI ${aqi.roundToInt()}" else "Unavailable") {if(aqi!=null&&!aqi.isNaN()){Text("${aqi.roundToInt()}",fontSize=36.sp);Text(when{aqi<=50->"Good";aqi<=100->"Moderate";aqi<=150->"Unhealthy for sensitive groups";else->"Unhealthy"},fontSize=19.sp,fontWeight=FontWeight.SemiBold);Spacer(Modifier.height(8.dp));Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(5.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF75DCA3),Color(0xFFF4D96B),Color(0xFFFF7D8E),Color(0xFFB76BDE)))))}else Text("Air quality currently unavailable")}
  InfoTile("WIND","${c.optDouble("wind_speed_10m").roundToInt()} $speedUnit · gusts ${c.optDouble("wind_gusts_10m").roundToInt()}") {Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Wind      ${c.optDouble("wind_speed_10m").roundToInt()} $speedUnit",fontSize=17.sp);HorizontalDivider(color=LocalWx.current.border);Text("Gusts     ${c.optDouble("wind_gusts_10m").roundToInt()} $speedUnit",fontSize=17.sp);HorizontalDivider(color=LocalWx.current.border);Text("Direction   ${c.optDouble("wind_direction_10m").roundToInt()}°",fontSize=17.sp)};WindCompass(c.optDouble("wind_direction_10m").toFloat())}}
  InfoTile("MOON PHASE","Tap for phase and illumination") { MoonCard() }
  }
 }
 if(c!=null&&d!=null){val idx=(0 until (h?.optJSONArray("time")?.length()?:0)).firstOrNull{h!!.optJSONArray("time").optString(it).take(13)==c.optString("time").take(13)}?:0; val cards=listOf("FEELS LIKE" to "${c.optDouble("apparent_temperature").roundToInt()}°","HUMIDITY" to "${c.optInt("relative_humidity_2m")}%","WIND" to "${c.optInt("wind_speed_10m")} $speedUnit\nGusts ${c.optInt("wind_gusts_10m")} $speedUnit · ${c.optInt("wind_direction_10m")}°","UV INDEX" to "${h?.num("uv_index",idx)?:0}\nDaily max ${d.num("uv_index_max",todayIdx)}","SUNRISE" to (d.optJSONArray("sunrise")?.optString(todayIdx)?.takeLast(5)?:"—"),"SUNSET" to (d.optJSONArray("sunset")?.optString(todayIdx)?.takeLast(5)?:"—"),"PRECIPITATION" to "${Units.precipMm(d.optJSONArray("precipitation_sum")?.optDouble(todayIdx)?:0.0,imperial)} today","VISIBILITY" to Units.visKm((h?.num("visibility",idx)?:0)/1000.0,imperial),"PRESSURE" to Units.pressureHpa(c.optDouble("surface_pressure"),imperial),"CLOUD COVER" to "${c.optInt("cloud_cover")}%","DEW POINT" to "${h?.num("dew_point_2m",idx)?:0}°","RAIN CHANCE" to "${d.num("precipitation_probability_max",todayIdx)}% today"); TileGrid{for(item in cards){Glass(item.first,onClick={selectedMetric=when(item.first){"FEELS LIKE"->"feels";"HUMIDITY"->"humidity";"WIND"->"wind";"UV INDEX"->"uv";"SUNRISE","SUNSET"->"sun";"PRECIPITATION"->"precipitation";"VISIBILITY"->"visibility";"PRESSURE"->"pressure";"CLOUD COVER"->"cloud";"DEW POINT"->"dew";"RAIN CHANCE"->"chance";else->null};metricDay=todayIdx},modifier=Modifier.fillMaxWidth(.485f)){Text(item.second,fontSize=22.sp,modifier=Modifier.heightIn(min=48.dp))}}}}
 Spacer(Modifier.height(24.dp))
 if(lastUpdated>0) Text("Last updated "+java.text.SimpleDateFormat("h:mm a",Locale.ENGLISH).format(java.util.Date(lastUpdated))+" · pull down to refresh",fontSize=12.sp,color=LocalWx.current.dim)
 Text("Weather data: Open-Meteo · Model forecasts · v3.20.5",fontSize=12.sp,color=LocalWx.current.dim,modifier=Modifier.padding(12.dp))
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
 if(search) AlertDialog(onDismissRequest={search=false},title={Text("Weather locations")},text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState())){OutlinedTextField(query,{query=it},label={Text("Search city")},singleLine=true);TextButton(onClick={requestGps();search=false}){Text("Use my location")};TextButton(onClick={val s="${place.name}|${place.lat}|${place.lon}";saved=(saved+s).distinct();Data.prefs(this@MainActivity).edit().putString("cities_ordered",saved.joinToString("\n")).apply()}){Text("Save current city")};Text(searchError);for(p in results){TextButton(onClick={choose(p)}){Text(p.name)}};for(s in saved){val a=s.split("|");if(a.size==3)Row(verticalAlignment=Alignment.CenterVertically){TextButton(onClick={choose(Place(a[0],a[1].toDouble(),a[2].toDouble()))},modifier=Modifier.weight(1f)){Text(a[0])};TextButton(onClick={saved=saved-s;Data.prefs(this@MainActivity).edit().putString("cities_ordered",saved.joinToString("\n")).apply()}){Text("Remove")}}}}},confirmButton={TextButton(onClick={search=false}){Text("Done")}})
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
   AnimatedContent(targetState=mode,modifier=Modifier.weight(1f),
    transitionSpec={(slideInHorizontally(tween(340)){if(targetState>initialState)it/3 else -it/3}+fadeIn(tween(340)))
     togetherWith (slideOutHorizontally(tween(240)){if(targetState>initialState)-it/3 else it/3}+fadeOut(tween(200)))},
    label="hourlyTitle"){m->
    Column{Text(titles[m].first,fontSize=17.sp,fontWeight=FontWeight.SemiBold,color=wx.fg,fontFamily=FontFamily.SansSerif)
     Text(titles[m].second,fontSize=13.sp,color=wx.dim,fontFamily=FontFamily.SansSerif)}}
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
  AnimatedContent(targetState=mode,
   transitionSpec={(slideInHorizontally(tween(380)){if(targetState>initialState)it/4 else -it/4}+fadeIn(tween(380)))
    togetherWith (slideOutHorizontally(tween(260)){if(targetState>initialState)-it/4 else it/4}+fadeOut(tween(220)))},
   label="hourlyBody"){m->
   // Grow-in progress so bars / gust line animate on every switch.
   var grow by remember(m){mutableFloatStateOf(0f)}
   LaunchedEffect(m){grow=0f;animate(0f,1f,tween(650,easing=FastOutSlowInEasing)){v,_ -> grow=v}}
   val colW=56.dp
   Column(Modifier.horizontalScroll(rememberScrollState())){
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
        WxIcon(Data.symbol(h.num("weather_code",i)),26)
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
  var grow by remember(vals){mutableFloatStateOf(0f)}
  LaunchedEffect(vals){grow=0f;animate(0f,1f,tween(700,easing=FastOutSlowInEasing)){v,_ -> grow=v}}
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
  // One-time reset (v3.20.5): only Precipitation, Winter and Winter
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
   // Dedicated action opens the larger interactive view without stealing map gestures.
   TextButton(onClick=onOpen,modifier=Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color(0xDD183A66),RoundedCornerShape(9.dp))){Text("Expand ↗",color=Color.White)}
 }
}
@Composable fun MoonCard(){
 val date=java.time.LocalDate.now(); val knownNew=java.time.LocalDate.of(2000,1,6); val days=java.time.temporal.ChronoUnit.DAYS.between(knownNew,date).toDouble();val age=((days%29.530588853)+29.530588853)%29.530588853; val illumination=((1-kotlin.math.cos(2*Math.PI*age/29.530588853))/2*100).roundToInt(); val name=when{age<1.85->"New Moon";age<5.54->"Waxing Crescent";age<9.23->"First Quarter";age<12.92->"Waxing Gibbous";age<16.61->"Full Moon";age<20.30->"Waning Gibbous";age<23.99->"Last Quarter";else->"Waning Crescent"}
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(name,fontSize=23.sp);Text("Approx. $illumination% illuminated",fontSize=15.sp);Text("Next full moon in ~${((14.765-age+29.530588853)%29.530588853).roundToInt()} days",fontSize=13.sp,color=LocalWx.current.dim)};Text(if(age<14.76)"◐" else "◑",fontSize=60.sp,color=LocalWx.current.fg)}
 Text("Astronomical estimate; moonrise requires a separate data source.",fontSize=11.sp,color=LocalWx.current.dim)
}
@Composable fun WindCompass(direction:Float){val fg=LocalWx.current.fg;Canvas(Modifier.size(112.dp)){val center=Offset(size.width/2,size.height/2);drawCircle(fg.copy(alpha=.09f),size.minDimension*.47f);drawCircle(fg.copy(alpha=.45f),size.minDimension*.44f,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()));for(i in 0..35){val a=i*Math.PI/18;val r=size.minDimension*.41f;val outer=size.minDimension*.46f;drawLine(fg.copy(alpha=.35f),Offset(center.x+(r*cos(a)).toFloat(),center.y+(r*sin(a)).toFloat()),Offset(center.x+(outer*cos(a)).toFloat(),center.y+(outer*sin(a)).toFloat()),1f)};val rad=(direction-90)*Math.PI/180;drawLine(fg,center,Offset(center.x+(size.minDimension*.35*cos(rad)).toFloat(),center.y+(size.minDimension*.35*sin(rad)).toFloat()),5.dp.toPx(),StrokeCap.Round)} }
@Composable fun Sky(code:Int,day:Boolean,cloudCover:Int=50,windKmh:Double=0.0){
 val phase by rememberInfiniteTransition(label="sky").animateFloat(0f,1f,infiniteRepeatable(tween(45000,easing=LinearEasing)),label="motion")
 val fast by rememberInfiniteTransition(label="fx").animateFloat(0f,1f,infiniteRepeatable(tween(24000,easing=LinearEasing)),label="particles")
 val rain=code in 51..67||code in 80..82;val thunder=code in 95..99;val snow=code in 71..77||code in 85..86;val fog=code==45||code==48
 Canvas(Modifier.fillMaxSize()){
  // Background follows the actual weather, like the reference: clear blue,
  // grey overcast/fog, dark slate rain, pale snow, deep night.
  val colors=when{
   thunder -> listOf(Color(0xFF171C2E),Color(0xFF272F4A),Color(0xFF3A4160))
   !day && (rain||snow||fog) -> listOf(Color(0xFF0E1322),Color(0xFF1A2138),Color(0xFF2C3550))
   !day && code<=1 -> listOf(Color(0xFF03081C),Color(0xFF0B1838),Color(0xFF1C2E57))
   !day -> listOf(Color(0xFF0A1229),Color(0xFF1A2748),Color(0xFF2F3D63))
   fog -> listOf(Color(0xFF7C8896),Color(0xFF9AA6B2),Color(0xFFB8C1CA))
   snow -> listOf(Color(0xFF54687F),Color(0xFF7E93A9),Color(0xFFA9BACB))
   rain -> listOf(Color(0xFF2A364E),Color(0xFF42536E),Color(0xFF5F728E))
   code==3 -> listOf(Color(0xFF31363F),Color(0xFF454D57),Color(0xFF5E6772))
   code==2 -> listOf(Color(0xFF33495F),Color(0xFF4E6A84),Color(0xFF6E8CA8))
   else -> listOf(Color(0xFF24548F),Color(0xFF3E6EA8),Color(0xFF5E8AB8))
  }
  drawRect(Brush.verticalGradient(colors)); drawRect(Brush.radialGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.28f)),Offset(size.width/2,size.height*.42f),size.height*.85f))
  // Sun or moon glow when it is actually clear/partly cloudy.
  if(code<=2&&!fog){
    val glowCenter=Offset(size.width*.84f,size.height*.34f);val glowR=size.width*(.34f+.02f*sin(phase*6.283f))
    drawCircle(Brush.radialGradient(listOf(if(day)Color(0xFFFFE9A8).copy(alpha=.55f) else Color(0xFFE8EEFF).copy(alpha=.32f),Color.Transparent),glowCenter,glowR),glowR,glowCenter)
    drawCircle(if(day)Color(0xFFFFF3C4).copy(alpha=.9f) else Color(0xFFF2F5FF).copy(alpha=.85f),size.width*.034f,glowCenter)
  }
  // Stars on clear nights.
  if(!day&&code<=1)for(i in 0..90){val x=((i*.618033f)%1f)*size.width;val y=((i*.371f)%0.75f)*size.height;drawCircle(Color.White.copy(alpha=.35f+(i%4)*.15f),1f+(i%3)*.7f,Offset(x,y))}
  // Cloud layer density follows reported cloud cover.
  val cloudCount=(cloudCover.coerceIn(0,100)/4).coerceAtLeast(if(code>=2)6 else 2)
  for(i in 0 until cloudCount){val x=((i*.173f+phase*(.035f+(i%3)*.025f))%1.35f-.15f)*size.width;val y=(.10f+(i%7)*.055f)*size.height;val r=size.width*(.24f+(i%3)*.07f);drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha=if(day).16f else .10f),Color.Transparent),Offset(x,y),r),topLeft=Offset(x-r,y-r*.25f),size=androidx.compose.ui.geometry.Size(r*2,r*.5f))}
  if(fog)for(i in 0..7){val y=size.height*(.18f+i*.1f)+sin(phase*6.283f+i)*8f;drawRect(Brush.horizontalGradient(listOf(Color.Transparent,Color.White.copy(alpha=.20f),Color.Transparent)),topLeft=Offset(0f,y),size=androidx.compose.ui.geometry.Size(size.width,size.height*.045f))}
  if(thunder&&(fast in .48f.. .52f||fast in .86f.. .89f))drawRect(Color.White.copy(alpha=.18f))
 // Layered soft particles like the reference: many blurred flakes of
 // varying size/depth drifting slowly (snow), or fine slanted streaks
 // (rain). Depth drives size, alpha, blur halo and fall speed.
 val drift=(windKmh/60.0).toFloat().coerceIn(0f,1.2f)
 if(snow)for(i in 0..239){
   val seed=(i*.618033f)%1f; val seedY=(i*.371391f)%1f
   val depth=((i*.754877f)%1f)              // 0 far .. 1 near
   val cycles=1.6f+depth*2.2f               // slow fall, near flakes faster
   val y=(((seedY+fast*cycles)%1f)*1.06f-.03f)*size.height
   val sway=sin((fast*(1.5f+depth)+(seed*6.283f)))*(6f+depth*22f)
   val x=(((seed+fast*drift*(.25f+depth*.6f))%1.1f)-.05f)*size.width+sway
   val r=(0.9f+depth*3.6f).dp.toPx()
   val a=.16f+depth*.62f
   // Soft blurred halo, then a brighter core.
   drawCircle(Brush.radialGradient(
     listOf(Color.White.copy(alpha=a*.55f),Color.Transparent),
     Offset(x,y),r*3.2f),r*3.2f,Offset(x,y))
   drawCircle(Color.White.copy(alpha=a),r,Offset(x,y))
 }
 if(rain||thunder)for(i in 0..199){
   val seed=(i*.618033f)%1f; val seedY=(i*.371391f)%1f
   val depth=((i*.754877f)%1f)
   val cycles=10f+depth*10f
   val y=(((seedY+fast*cycles)%1f)*1.08f-.04f)*size.height
   val x=(((seed+fast*drift*(.4f+depth*.8f))%1.1f)-.05f)*size.width
   val len=(14f+depth*30f).dp.toPx()
   val slant=len*(.10f+drift*.22f)
   drawLine(Color(0xFFDCEBFF).copy(alpha=.10f+depth*.34f),
     Offset(x,y),Offset(x-slant,y+len),(0.7f+depth*1.1f).dp.toPx(),StrokeCap.Round)
 }
 }
}
