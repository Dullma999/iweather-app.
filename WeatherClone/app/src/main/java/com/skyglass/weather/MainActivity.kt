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
import androidx.compose.ui.input.pointer.pointerInput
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
import java.time.LocalDateTime
import java.time.ZoneOffset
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
 // blue-teal cards, white text, translucent glass so the scene shows through subtly
 // while white text stays readable (Prem 2026-12-19).
 val (cardA,chipA,borderA)=when(Data.selectedTheme){
  "liquid"->Triple(.50f,.42f,.48f)
  "frosted"->Triple(.90f,.86f,.34f)
  else->Triple(.76f,.58f,.22f) // transparent: scene straight through
 }
 return WxDark.copy(
  card=Color(0xFF123E4D).copy(alpha=cardA),
  border=Color.White.copy(alpha=borderA),
  chip=Color(0xFF16485A).copy(alpha=chipA),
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
fun displayCity(name:String)=pinName(name).ifBlank{"Current location"}
fun isGpsPlace(name:String):Boolean{val n=name.substringBefore(",");return n=="My Location"||n.startsWith("My Location (")}
// White outline location pin (vector), like the reference - not red emoji.
@Composable fun PinIcon(sizeDp:Int=24){Canvas(Modifier.size(sizeDp.dp)){val w=size.width;val h=size.height;val cx=w/2f;val cy=h*.38f;val r=w*.34f;val p=Path().apply{moveTo(cx,h*.96f);cubicTo(cx-r*1.15f,h*.62f,cx-r,cy+r*.55f,cx-r,cy);arcTo(androidx.compose.ui.geometry.Rect(cx-r,cy-r,cx+r,cy+r),180f,180f,false);cubicTo(cx+r,cy+r*.55f,cx+r*1.15f,h*.62f,cx,h*.96f);close()};drawPath(p,Color.White,style=androidx.compose.ui.graphics.drawscope.Stroke(width=(sizeDp*.09f).dp.toPx(),cap=StrokeCap.Round,join=androidx.compose.ui.graphics.StrokeJoin.Round));drawCircle(Color.White,r*.36f,Offset(cx,cy),style=androidx.compose.ui.graphics.drawscope.Stroke(width=(sizeDp*.09f).dp.toPx()))}}
// Masonry tile grid: collapsed tiles pack into whichever of the two
// columns is currently shorter, so a tall tile never leaves a hole beside
// it; an expanded (full-width) tile starts below both columns.
@Composable fun TileGrid(content:@Composable ()->Unit){
 CompositionLocalProvider(LocalInGrid provides true){
  Layout(content=content,modifier=Modifier.fillMaxWidth()){measurables,constraints->
   val gap=10.dp.roundToPx(); val width=constraints.maxWidth
   val placeables=measurables.map{it.measure(constraints.copy(minWidth=0,minHeight=0))}
   val colW=(width-gap)/2; val colY=intArrayOf(0,0)
   val xs=IntArray(placeables.size); val ys=IntArray(placeables.size)
   placeables.forEachIndexed{i,p->
    if(p.width>width*3/5){ val y=max(colY[0],colY[1]); xs[i]=0; ys[i]=y; colY[0]=y+p.height+gap/3; colY[1]=colY[0] }
    else{ val col=if(colY[0]<=colY[1])0 else 1; xs[i]=col*(colW+gap); ys[i]=colY[col]; colY[col]+=p.height+gap/3 }
   }
   layout(width,max(colY[0],colY[1])){ placeables.forEachIndexed{i,p->p.place(xs[i],ys[i])} }
  }
 }
}

class MainActivity:ComponentActivity(){
 private var gps by mutableStateOf<Place?>(null)
 private var gpsMessage by mutableStateOf("")
 private val permission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){ if(it.values.any{v->v}) locate() else gpsMessage="Location permission denied" }
 private var fixVersion=0
 private var gpsCancel:androidx.core.os.CancellationSignal?=null
 private fun setGps(lat:Double,lon:Double){
   gpsMessage=""
   if(gps?.let{isGpsPlace(it.name)&&pinName(it.name).isNotEmpty()&&kotlin.math.abs(it.lat-lat)<0.001&&kotlin.math.abs(it.lon-lon)<0.001}==true)return
   val version=++fixVersion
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
       runOnUiThread{if(version!=fixVersion)return@runOnUiThread
       Data.prefs(this).edit().putString("gps_city","$city|$lat|$lon").apply()
       gps=Place("My Location (${city!!})",lat,lon) }
     }
   }.start()
 }
 @android.annotation.SuppressLint("MissingPermission")
 private fun locate(){
  try{
   val lm=getSystemService(Context.LOCATION_SERVICE) as LocationManager
   val enabled=lm.getProviders(true)
   val last=enabled.mapNotNull{runCatching{lm.getLastKnownLocation(it)}.getOrNull()}.filter{System.currentTimeMillis()-it.time in 0..300000L}.maxByOrNull{it.time}
   if(last!=null&&gps==null)setGps(last.latitude,last.longitude)
   val provider=(if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER) else listOf(LocationManager.NETWORK_PROVIDER)).firstOrNull{it in enabled}?:run{gpsMessage="Enable location services";return}
   gpsCancel?.cancel()
   val token=androidx.core.os.CancellationSignal()
   gpsCancel=token
   androidx.core.location.LocationManagerCompat.getCurrentLocation(lm,provider,token,androidx.core.content.ContextCompat.getMainExecutor(this)){loc->
    if(token===gpsCancel&&!isDestroyed){
     if(loc!=null&&(last==null||loc.time>=last.time||loc.accuracy<last.accuracy))setGps(loc.latitude,loc.longitude)
     else if(last==null)gpsMessage="GPS unavailable · tap to retry"
    }
   }
  }catch(e:Exception){gpsMessage="Location unavailable"}
 }
 override fun onDestroy(){gpsCancel?.cancel();fixVersion++;super.onDestroy()}
 private val notifPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){ }
 fun requestNotifications(){ if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
 private fun requestGps(){ if(checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED) locate() else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)) }
 private var requestedWidget by mutableIntStateOf(-1)
 private var openTarget by mutableStateOf("")
 override fun onNewIntent(intent:android.content.Intent){super.onNewIntent(intent); setIntent(intent); requestedWidget=intent.getIntExtra("widgetId",-1);openTarget=intent.getStringExtra("open")?:""}
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState); requestedWidget=intent.getIntExtra("widgetId",-1);openTarget=intent.getStringExtra("open")?:""; androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window,false); window.statusBarColor=android.graphics.Color.TRANSPARENT; window.navigationBarColor=android.graphics.Color.TRANSPARENT; androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply{isAppearanceLightStatusBars=false; isAppearanceLightNavigationBars=false}; window.decorView.post{AlertWorker.schedule(this);if(Data.prefs(this).getBoolean("alerts_on",false))AlertWorker.runNow(this)}; setContent{ MaterialTheme(colorScheme=darkColorScheme()){ Screen() } } }
 @OptIn(ExperimentalMaterial3Api::class)
  @Composable fun Screen(){
 // v3.20.6: edge-to-edge full-screen sky restored. Header buttons
 // are hoisted OUTSIDE the pager/pull-refresh (which consume insets), and
 // top padding = max(statusBars, displayCutout) inset + 8dp, read here at
 // the Screen root where nothing has consumed it.
 val topInset=WindowInsets.statusBars.union(WindowInsets.displayCutout).asPaddingValues().calculateTopPadding()
 var place by remember{mutableStateOf(run{
   val prefs=Data.prefs(this);val gps=prefs.getString("gps_city","")?.split("|")
   if(prefs.getBoolean("gps_sync",true)&&gps!=null&&gps.size==3&&gps[0].isNotBlank()) gps[1].toDoubleOrNull()?.let{la->gps[2].toDoubleOrNull()?.let{lo->Place("My Location (${gps[0]})",la,lo)}} ?: Data.place(this) else Data.place(this)})};
  var data by remember{mutableStateOf(Data.cached(this,place))};
 var dataKey by remember{mutableStateOf(if(data!=null)"${place.lat},${place.lon}" else "")};
 var observedKey by remember{mutableStateOf("")}; var airKey by remember{mutableStateOf("")}; var error by remember{mutableStateOf("")}; var refresh by remember{mutableIntStateOf(0)}; var search by remember{mutableStateOf(false)}; var searchDirect by remember{mutableStateOf(false)}; var query by remember{mutableStateOf("")}; var results by remember{mutableStateOf(emptyList<Place>())}; var saved by remember{mutableStateOf(Data.dedupeSaved(Data.prefs(this).getString("cities_ordered",null)?.split("\n")?.filter{it.isNotBlank()} ?: Data.prefs(this).getStringSet("cities",emptySet())!!.toList().sorted()))}; var searchError by remember{mutableStateOf("")}; var air by remember{mutableStateOf<JSONObject?>(null)}; var showRadar by remember{mutableStateOf(false)}; var show14 by remember{mutableStateOf(false)}; var selectedDay by remember{mutableStateOf<Int?>(null)}; var selectedMetric by remember{mutableStateOf<String?>(null)}; var metricDay by remember{mutableIntStateOf(0)}; var hourlyMode by remember{mutableIntStateOf(0)}
 var imperial by remember{mutableStateOf(Data.prefs(this).getBoolean("imperial",false))}
 var gpsSync by remember{mutableStateOf(Data.prefs(this).getBoolean("gps_sync",true))}
 remember{val pr=Data.prefs(this);var mdl=pr.getString("wx_model","best_match")?:"best_match";if(Data.MODELS.none{it.first==mdl})mdl="best_match";if(!pr.getBoolean("model_safe_v49",false)){if(mdl!="best_match"){mdl="best_match";val e=pr.edit().putString("wx_model","best_match").putBoolean("model_safe_v49",true);pr.all.keys.filter{it.startsWith("cache")}.forEach{e.remove(it)};e.remove("last_batch_at").remove("om_backoff_until").apply()}else pr.edit().putBoolean("model_safe_v49",true).apply()};Data.selectedModel=mdl;Data.selectedTheme=pr.getString("wx_theme","transparent")?:"transparent";true}
 var alertsOn by remember{mutableStateOf(Data.prefs(this).getBoolean("alerts_on",false))}
 var wxAlerts by remember{mutableStateOf(emptyList<WxAlert>())}
 var alertState by remember{mutableStateOf(AlertState.LOADING)}
 var outlook by remember(place){mutableStateOf<HourOutlook?>(null)}; var rainSoon by remember{mutableStateOf<Int?>(null)}; var minuteVals by remember{mutableStateOf(emptyList<Double>())}; var observed by remember{mutableStateOf<Observed?>(null)}
 val homeScroll=rememberScrollState(); val navScope=rememberCoroutineScope()
 var dashboardRevision by remember{mutableIntStateOf(0)}
 var showAlertPrompt by remember{mutableStateOf(!Data.prefs(this).getBoolean("alerts_prompted",false)&&!alertsOn)}; var showRoute by remember{mutableStateOf(false)}; var showSettings by remember{mutableStateOf(false)}; var showDriving by remember{mutableStateOf(false)}; var showCameras by remember{mutableStateOf(false)}; var refreshing by remember{mutableStateOf(false)}; var lastUpdated by remember{mutableLongStateOf(Data.prefs(this).getLong("last_updated",0L))}
LaunchedEffect(Unit){val clean=Data.dedupeSaved(saved);if(clean!=saved)saved=clean;Data.prefs(this@MainActivity).edit().putString("cities_ordered",clean.joinToString("\n")).apply()}
LaunchedEffect(openTarget){when(openTarget){ "cameras"->showCameras=true; "driving"->showDriving=true; "radar"->showRadar=true }; if(openTarget.isNotEmpty()) openTarget=""};
 val speedUnit=if(imperial)"mph" else "km/h"
 val gpsPlace:Place? = when{
    isGpsPlace(place.name) -> place
    gps!=null -> gps
    else -> Data.prefs(this).getString("gps_city","")?.split("|")?.takeIf{it.size==3&&it[0].isNotBlank()}
      ?.let{runCatching{Place("My Location (${it[0]})",it[1].toDouble(),it[2].toDouble())}.getOrNull()}
 }
 val cityList = remember(saved,place,gpsPlace) {
    val savedPlaces=Data.dedupeSaved(saved).mapNotNull { entry ->
      val parts=entry.split("|")
      if(parts.size==3) runCatching { Place(parts[0],parts[1].toDouble(),parts[2].toDouble()) }.getOrNull() else null
    }.filter{sp->gpsPlace==null||kotlin.math.abs(sp.lat-gpsPlace.lat)>0.05||kotlin.math.abs(sp.lon-gpsPlace.lon)>0.05}
    // My Location always pinned first; then saved in stable order;
    // current searched city last only if not already present.
    val all=listOfNotNull(gpsPlace)+savedPlaces+listOf(place)
    val seen=mutableListOf<Place>()
    all.filter{pl->if(seen.any{Data.samePlace(it,pl)}) false else{seen+=pl;true}}
 }
 fun switchTo(target:Place){
   // Never mix cities: drop every other city's state before switching.
   refreshing=false;observed=null; observedKey=""; air=null; airKey=""; wxAlerts=emptyList(); alertState=AlertState.LOADING
   rainSoon=null; minuteVals=emptyList(); error=""
   data=Data.cached(this@MainActivity,target)
   dataKey=if(data!=null)"${target.lat},${target.lon}" else ""
   Data.save(this@MainActivity,target); place=target
 }
 val pagerState=rememberPagerState(initialPage=cityList.indexOfFirst { it.lat==place.lat && it.lon==place.lon }.coerceAtLeast(0),pageCount={cityList.size})
 var dotsVisible by remember{mutableStateOf(false)}
 LaunchedEffect(pagerState.currentPage,pagerState.isScrollInProgress){dotsVisible=true;if(!pagerState.isScrollInProgress){delay(1800);dotsVisible=false}}
 val dotsAlpha by animateFloatAsState(if(dotsVisible)1f else 0f,tween(350),label="dots")
 LaunchedEffect(pagerState.settledPage) {
   cityList.getOrNull(pagerState.settledPage)?.let { target ->
     if(target.lat!=place.lat || target.lon!=place.lon) switchTo(target)
   }
 }
 LaunchedEffect(place.lat,place.lon,cityList.size) {
   val target=cityList.indexOfFirst{it.lat==place.lat && it.lon==place.lon}
   if(target>=0 && target!=pagerState.currentPage) pagerState.scrollToPage(target)
 }
 fun choose(p:Place,saveIt:Boolean=true){
   val entry="${p.name}|${p.lat}|${p.lon}"
   if(saveIt&&!isGpsPlace(p.name)){
     val clean=Data.dedupeSaved(saved)
     val existing=clean.indexOfFirst{e->Data.parseEntry(e)?.let{Data.samePlace(it,p)}==true}
     // Replace in place (stable order) instead of appending a duplicate.
     saved=Data.dedupeSaved(if(existing>=0) clean.toMutableList().also{it[existing]=entry} else clean+entry)
     Data.prefs(this@MainActivity).edit().putString("cities_ordered",saved.joinToString("\n")).apply()
   } else if(isGpsPlace(p.name)){
     val clean=Data.dedupeSaved(saved)
     if(clean!=saved){saved=clean;Data.prefs(this@MainActivity).edit().putString("cities_ordered",clean.joinToString("\n")).apply()}
   }
   if(p.lat!=place.lat||p.lon!=place.lon) switchTo(p) else if(isGpsPlace(p.name)&&p.name!=place.name){place=p;Data.save(this@MainActivity,p)}
   search=false
 }
 var widgetCity by remember{mutableStateOf(false)}
 LaunchedEffect(requestedWidget){
  val id=requestedWidget
  if(id>=0){
   requestedWidget=-1
   intent.removeExtra("widgetId")
   val target=WeatherWidget.cityFor(this@MainActivity,id)
   widgetCity=!isGpsPlace(target.name)
   choose(target,false)
  }
 }
 var radarLocate by remember{mutableStateOf(false)}
 LaunchedEffect(gps){if((gpsSync&&!widgetCity)||radarLocate)gps?.let{choose(it,false);radarLocate=false}}
 // Fresh install (nothing saved yet): ask for location so new users see
 // their own city, not the Brantford default. Existing users untouched.
 LaunchedEffect(Unit){
   val prefs=Data.prefs(this@MainActivity)
   val fresh=!prefs.contains("name") && prefs.getString("cities_ordered",null).isNullOrBlank()
   // Reopen reverts to My Location (Prem): refresh GPS silently when
   // permission is already granted; only prompt on fresh install.
   if(fresh) requestGps()
   else if(gpsSync&&checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED) locate()
 }
 var busy by remember{mutableStateOf(false)}
 var retryError by remember(place){mutableStateOf("")}
 LaunchedEffect(show14,showSettings,showRadar,place){refreshing=false}
 var lastManualRefresh by remember{mutableIntStateOf(0)}
 // Refresh indicator watchdog: if a refresh is cancelled mid-flight
 // (auto-tick, city swipe) the spinner must still clear. Hard timeout.
 LaunchedEffect(refreshing){ if(refreshing){ delay(3_500); refreshing=false } }
 var autoTick by remember{mutableIntStateOf(0)}
 DisposableEffect(Unit){
  val observer=androidx.lifecycle.LifecycleEventObserver{_,event->if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME)autoTick++}
  lifecycle.addObserver(observer)
  onDispose{lifecycle.removeObserver(observer)}
 }
 // Stale-cache watchdog: while the app stays open, re-check every minute
 // so a >30-min cache (or an expired 429 backoff) actually refreshes
 // instead of sitting at e.g. "Updated 12:04 PM" all afternoon.
 LaunchedEffect(Unit){while(true){delay(60_000);autoTick++
  if(autoTick%5==0&&gpsSync&&isGpsPlace(place.name)&&lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)&&checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED)locate()}}
 // BATCH architecture (v3.20.36): ONE multi-location Open-Meteo request
 // for every stale/missing saved city on launch; swipe = instant cache,
 // zero network. Refresh at most every 30 min (manual pull throttled
 // 60 s); HTTP 429 = silent 15-min backoff, cache stays on screen.
 LaunchedEffect(cityList.map{"${it.lat},${it.lon}"},refresh,imperial,autoTick){
  val prefs=Data.prefs(this@MainActivity)
  val manual=refresh!=lastManualRefresh; if(manual)lastManualRefresh=refresh
  // Current city from cache instantly (never "Unknown" if cache exists).
  Data.cached(this@MainActivity,place)?.let{data=it;dataKey=Data.key(place);error=""}
  val now=System.currentTimeMillis()
  val targets=cityList.sortedBy{if(Data.key(it)==Data.key(place))0 else 1}.filter{manual||Data.cacheAgeMs(this@MainActivity,it)>15*60*1000L}
  if(targets.isEmpty()){refreshing=false;return@LaunchedEffect}
  // 429 backoff only when weather is already on screen; with no cache
  // for the shown city we must still try, never Unknown + spinner.
  if(now<prefs.getLong("om_backoff_until",0L)&&data!=null&&dataKey==Data.key(place)){refreshing=false;return@LaunchedEffect}
  if(manual&&now-prefs.getLong("last_batch_at",0L)<60_000L&&data!=null&&Data.cacheAgeMs(this@MainActivity,place)<=30*60*1000L){refreshing=false;return@LaunchedEffect}
  busy=true;refreshing=manual;retryError=""
  try{
   for(chunk in targets.chunked(20)){
    val results=withTimeoutOrNull(25_000L){withContext(Dispatchers.IO){Data.forecastAll(chunk,imperial)}}
     ?: throw java.io.IOException("Forecast timed out")
    chunk.forEachIndexed{i,target->
     val j=results.getOrNull(i)?:return@forEachIndexed
     val rLat=j.optDouble("latitude",Double.NaN); val rLon=j.optDouble("longitude",Double.NaN)
     if(rLat.isNaN()||kotlin.math.abs(rLat-target.lat)>0.6||kotlin.math.abs(rLon-target.lon)>0.6) return@forEachIndexed
     Data.storeCache(this@MainActivity,target,j,imperial)
     if(Data.key(place)==Data.key(target)){data=j;dataKey=Data.key(target);error=""}
    }
   }
   if(data==null||dataKey!=Data.key(place)){
    val fb=Data.cached(this@MainActivity,place)
    if(fb!=null){data=fb;dataKey=Data.key(place);error=""}
    else error="Could not refresh. Check your connection."
   }
   prefs.edit().putLong("last_batch_at",System.currentTimeMillis()).remove("om_backoff_until").apply()
   lastUpdated=System.currentTimeMillis()
   WeatherWidget.schedule(this@MainActivity); WeatherWidget.renderSoon(this@MainActivity)
  }catch(e:CancellationException){ refreshing=false; throw e }
  catch(e:Exception){
   if(e.message?.contains("429")==true)
     prefs.edit().putLong("om_backoff_until",System.currentTimeMillis()+15*60*1000L).apply()
   // Silent when any cache (exact, legacy or nearest within 25 km)
   // for the shown city exists; otherwise a real error, no spinner.
   val fb=if(data==null||dataKey!=Data.key(place)) Data.cached(this@MainActivity,place) else null
   if(fb!=null){data=fb;dataKey=Data.key(place);error=""}
   else if(data==null||dataKey!=Data.key(place)) error="Could not refresh. Check your connection." else error=""
   retryError=if(e.message?.contains("429")==true)"Provider busy · try again later" else "Refresh failed"
  }finally{refreshing=false;busy=false}
 }
 LaunchedEffect(place,refresh){
  val target=place; val key="${target.lat},${target.lon}"; delay(1500)
  val ap=Data.prefs(this@MainActivity)
  val cachedAir=runCatching{JSONObject(ap.getString("air_cache_$key","")!!)}.getOrNull()
  if(cachedAir!=null&&System.currentTimeMillis()-ap.getLong("air_cache_time_$key",0L)<30*60*1000L){
    if("${place.lat},${place.lon}"==key){air=cachedAir;airKey=key}; return@LaunchedEffect }
  val a=try{withContext(Dispatchers.IO){Data.airQuality(target)}}
    catch(e:CancellationException){throw e}catch(e:Exception){null}
  if(a!=null){ap.edit().putString("air_cache_$key",a.toString()).putLong("air_cache_time_$key",System.currentTimeMillis()).apply(); if("${place.lat},${place.lon}"==key){air=a;airKey=key}}
 }
 LaunchedEffect(place,refresh,dataKey){
  val target=place; val key="${target.lat},${target.lon}"
  if(dataKey!=key) return@LaunchedEffect
  delay(1800)
  val cc=data?.optJSONObject("current")
  val o=try{withContext(Dispatchers.IO){ObservedWx.fetch(target,cc?.optInt("weather_code",-1)?:-1,cc?.optDouble("temperature_2m")?.let{if(imperial)(it-32)*5/9 else it})}}
    catch(e:CancellationException){throw e}catch(e:Exception){null}
  Data.saveObserved(this@MainActivity,target,o)
  if("${place.lat},${place.lon}"==key){observed=o;observedKey=key}
 }
 LaunchedEffect(place,refresh,remember(autoTick){System.currentTimeMillis()/900000}){
   val target=place; val key="${target.lat},${target.lon}"; delay(500)
   val places=listOf(Data.displayPlace(this@MainActivity,target)) // banners: current city only, never other saved cities
   val check=try{withContext(Dispatchers.IO){Alerts.fetchFor(places)}}
     catch(e:CancellationException){throw e}catch(e:Exception){AlertCheck(emptyList(),AlertState.FAILED)}
   if("${place.lat},${place.lon}"!=key) return@LaunchedEffect
   alertState=check.state
   // A failed check never clears alerts that are already on screen.
   wxAlerts=if(check.state==AlertState.FAILED)(check.alerts+wxAlerts).distinctBy{it.id} else check.alerts
   Data.saveWarning(this@MainActivity,target,check)
   if(alertsOn) wxAlerts.filter{!it.nearby}.forEach{Alerts.postAlert(this@MainActivity,it)}
   val ph=try{withContext(Dispatchers.IO){precipNextHour(target)}}
     catch(e:CancellationException){throw e}catch(e:Exception){null}
   if("${place.lat},${place.lon}"!=key) return@LaunchedEffect
   outlook=ph; rainSoon=ph?.first; minuteVals=ph?.second?:emptyList()
 }
 LaunchedEffect(query){results=emptyList();searchError=""; if(query.length>=2){delay(450);try{results=withContext(Dispatchers.IO){Data.search(query)}}catch(e:CancellationException){throw e}catch(e:Exception){searchError="Search unavailable"}}}
 val placeKey="${place.lat},${place.lon}"
 val shownData=if(dataKey==placeKey)data else null
 val shownUpdated=Data.cacheTime(this@MainActivity,place).takeIf{it>0} ?: 0L
 val shownObserved=if(observedKey==placeKey)observed else null
 val blendObserved=shownObserved?.takeIf{it.distKm<=75.0} // far station: label only, model condition/temp
 val radarTemp=(blendObserved?.tempC?.let{if(imperial)it*9/5+32 else it}?:shownData?.optJSONObject("current")?.optDouble("temperature_2m"))?.takeIf{it.isFinite()}?.roundToInt()
 val cityLabel=Data.displayPlace(this@MainActivity,place).name
 val shownAir=if(airKey==placeKey)air else null
 val c=shownData?.optJSONObject("current"); val d=shownData?.optJSONObject("daily"); val h=shownData?.optJSONObject("hourly"); val modelCode=c?.optInt("weather_code",-1)?:-1; val code=blendObserved?.code?:modelCode
 // City-local now from the forecast UTC offset — never the device clock
 // or a stale cached current.time (that gave night scene + 1 AM hourly
 // at 9:56 AM).
 val cityNow=run{
   val off=shownData?.optInt("utc_offset_seconds",Int.MIN_VALUE)?:Int.MIN_VALUE
   if(off!=Int.MIN_VALUE) LocalDateTime.ofEpochSecond(System.currentTimeMillis()/1000+off,0,ZoneOffset.UTC)
   else runCatching{LocalDateTime.parse(c?.optString("time"))}.getOrNull() ?: LocalDateTime.now()
 }
 val todayIdx=run{ val dates=d?.optJSONArray("time"); val today=cityNow.toLocalDate().toString(); val found=(0 until (dates?.length()?:0)).firstOrNull{dates!!.optString(it)==today}; found ?: (if((dates?.length()?:0)>1)1 else 0) }
 fun minsOf(iso:String?):Int{val t=iso?.takeLast(5)?:"";val p=t.split(":");return if(p.size==2)(p[0].toIntOrNull()?:12)*60+(p[1].toIntOrNull()?:0) else 720}
 val cityMins=cityNow.hour*60+cityNow.minute
 val sunriseMins=minsOf(d?.optJSONArray("sunrise")?.optString(todayIdx))
 val sunsetMins=minsOf(d?.optJSONArray("sunset")?.optString(todayIdx))
 val day=if(d!=null&&sunsetMins>sunriseMins) cityMins in sunriseMins..sunsetMins else c?.optInt("is_day",1)==1
 Box(Modifier.fillMaxSize()){Sky(code,day,c?.optInt("cloud_cover",50)?:50,c?.optDouble("wind_speed_10m",0.0)?:0.0,cityMins,sunriseMins,sunsetMins,scrollState=homeScroll);
 Box(Modifier.fillMaxWidth().height(topInset+68.dp).align(Alignment.TopCenter)
  .graphicsLayer{alpha=(homeScroll.value/900f).coerceIn(0f,1f)}
  .background(Brush.verticalGradient(listOf(Color(0xFF0B3547).copy(alpha=.84f),Color(0xFF0B3547).copy(alpha=.78f))))
  .border(.5.dp,Color.White.copy(alpha=.14f)))
 Column(Modifier.fillMaxSize()){
 CompositionLocalProvider(LocalWx provides wxThemeFor(code,day),LocalContentColor provides wxThemeFor(code,day).fg) {
  Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,top=topInset+10.dp)){
   Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
    Row(Modifier.weight(1f).clickable{searchDirect=false;search=true}.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
     if(isGpsPlace(place.name)){PinIcon(24);Spacer(Modifier.width(7.dp))}
     Text(pinName(Data.displayPlace(this@MainActivity,place).name).ifBlank{"My Location"},Modifier.weight(1f),color=Color.White,fontSize=if(place.name.length>18)16.sp else 20.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif,maxLines=3,overflow=TextOverflow.Ellipsis)
     if(c!=null&&homeScroll.value>200&&displayCity(place.name).length<24) Text("  ${(blendObserved?.tempC?.let{if(imperial)it*9/5+32 else it}?:c.optDouble("temperature_2m")).roundToInt()}° ${blendObserved?.condition?:Data.condition(code)}",
      color=Color.White,fontSize=15.sp,fontWeight=FontWeight.SemiBold,maxLines=1,softWrap=false,fontFamily=FontFamily.SansSerif,
      modifier=Modifier.padding(end=12.dp).graphicsLayer{alpha=((homeScroll.value-200)/260f).coerceIn(0f,1f);translationY=(1f-alpha)*10f})
    }
    Row(horizontalArrangement=Arrangement.spacedBy(9.dp)){
     if(!isGpsPlace(place.name)&&saved.none{e->Data.parseEntry(e)?.let{Data.samePlace(it,place)}==true})CircleBtn("+"){choose(place,true)}
     CircleBtn("⌕"){searchDirect=true;search=true}
    }
   }
  }
 }
 Box(Modifier.weight(1f).fillMaxWidth()){
 // The loaded city keeps its own page until the swipe settles; following
 // currentPage put the old city's weather on the new page halfway through.
 val placePage=cityList.indexOfFirst{it.lat==place.lat&&it.lon==place.lon}.takeIf{it>=0}?:cityList.indexOfFirst{Data.samePlace(it,place)}.takeIf{it>=0}?:pagerState.currentPage
 HorizontalPager(state=pagerState,beyondViewportPageCount=1,modifier=Modifier.fillMaxSize(),key={ i -> cityList[i].let { "${it.lat},${it.lon}" } }) { page ->
 if(page != placePage) {
   // Same position as the real header, so the page doesn't jump when it settles.
   val np=cityList[page]; val nc=remember(np.lat,np.lon,data){Data.cached(this@MainActivity,np)?.optJSONObject("current")}
   val soft=androidx.compose.ui.text.TextStyle(shadow=androidx.compose.ui.graphics.Shadow(Color(0xFF102A3A).copy(alpha=.60f),Offset(0f,2f),7f))
   Column(Modifier.fillMaxSize().padding(start=16.dp,end=16.dp,top=18.dp)){
     Text(nc?.optDouble("temperature_2m")?.takeIf{it.isFinite()}?.let{"${it.roundToInt()}\u00B0"}?:"\u2014",fontSize=96.sp,fontWeight=FontWeight.Light,color=Color.White,style=soft,lineHeight=100.sp,letterSpacing=(-3).sp,fontFamily=FontFamily.SansSerif)
     Text(displayCity(np.name),color=Color.White,fontSize=28.sp,lineHeight=32.sp,fontWeight=FontWeight.SemiBold,style=soft,fontFamily=FontFamily.SansSerif,maxLines=2,overflow=TextOverflow.Ellipsis)
     if(nc!=null) Text(Data.condition(nc.optInt("weather_code",-1)),color=Color.White.copy(alpha=.94f),fontSize=20.sp,style=soft,fontFamily=FontFamily.SansSerif)
   }
 } else {
  CompositionLocalProvider(LocalWx provides wxThemeFor(code,day),LocalContentColor provides wxThemeFor(code,day).fg) { androidx.compose.material3.pulltorefresh.PullToRefreshBox(isRefreshing=refreshing,onRefresh={if(!busy){refresh++}},indicator={if(refreshing)CircularProgressIndicator(Modifier.align(Alignment.TopCenter).padding(8.dp).size(24.dp),color=Color.White)},modifier=Modifier.fillMaxSize()){ Column(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom=114.dp).verticalScroll(homeScroll).padding(start=16.dp,end=16.dp,top=4.dp,bottom=18.dp),horizontalAlignment=Alignment.Start){
Spacer(Modifier.height(14.dp)); if(gpsMessage.isNotEmpty()){ TextButton(onClick={requestGps()}){Text("\u27A4\uFE0E Showing ${pinName(place.name)} \u2014 tap to use your location",color=Color.White,fontSize=13.sp)} }
 val hdrShadow=androidx.compose.ui.text.TextStyle(shadow=androidx.compose.ui.graphics.Shadow(Color(0xFF102A3A).copy(alpha=.60f),Offset(0f,2f),7f))
 Column(Modifier.fillMaxWidth().graphicsLayer{
   val f=(homeScroll.value/780f).coerceIn(0f,1f)
   alpha=(1f-homeScroll.value/460f).coerceIn(0f,1f); scaleX=1f-f*.30f; scaleY=1f-f*.30f
   translationY=-homeScroll.value*.34f
   transformOrigin=androidx.compose.ui.graphics.TransformOrigin(0f,0f)
  },horizontalAlignment=Alignment.Start){
  val shownTemp by key(place.lat,place.lon){animateIntAsState((blendObserved?.tempC?.let{if(imperial)it*9/5+32 else it}?:c?.optDouble("temperature_2m"))?.roundToInt()?:0,spring(dampingRatio=.9f,stiffness=120f),label="temp")}
  Text(if(c!=null)"$shownTemp\u00B0" else "\u2014",fontSize=96.sp,fontWeight=FontWeight.Light,color=Color.White,style=hdrShadow,lineHeight=100.sp,letterSpacing=(-3).sp,fontFamily=FontFamily.SansSerif)
  if(c!=null&&d!=null){
   Text("H: ${d.num("temperature_2m_max",todayIdx)}\u00B0   L: ${d.num("temperature_2m_min",todayIdx)}\u00B0",fontSize=17.sp,fontWeight=FontWeight.SemiBold,color=Color.White.copy(alpha=.96f),style=hdrShadow,fontFamily=FontFamily.SansSerif)
   val yIdx=run{val ht=h?.optJSONArray("time");val yKey=cityNow.minusHours(24).toString().take(13);(0 until (ht?.length()?:0)).firstOrNull{ht!!.optString(it).take(13)==yKey}}
   if(yIdx!=null&&h!=null){val diff=(c.optDouble("temperature_2m")-(h.optJSONArray("temperature_2m")?.optDouble(yIdx,Double.NaN)?:Double.NaN));if(!diff.isNaN()&&abs(diff)>=0.5)Text((if(diff<0)"\u25BC ${abs(diff).roundToInt()}\u00B0 cooler than yesterday" else "\u25B2 ${diff.roundToInt()}\u00B0 warmer than yesterday"),fontSize=14.sp,color=Color(0xFFBFE3FF),style=hdrShadow,fontFamily=FontFamily.SansSerif)}
  }
  Text(blendObserved?.condition?:Data.condition(code),fontSize=28.sp,lineHeight=32.sp,fontWeight=FontWeight.SemiBold,color=Color.White,style=hdrShadow,fontFamily=FontFamily.SansSerif)
  if(c!=null&&d!=null){
   val h24=android.text.format.DateFormat.is24HourFormat(LocalContext.current)
   fun fmtMins(m:Int):String{if(h24)return "%02d:%02d".format(m/60%24,m%60);val hh=(m/60)%24;val mm=m%60;val ap=if(hh<12)"AM" else "PM";val h12=if(hh%12==0)12 else hh%12;return "$h12:${mm.toString().padStart(2,'0')} $ap"}
   val det=androidx.compose.ui.text.TextStyle(color=Color.White.copy(alpha=.94f),fontSize=15.sp,shadow=androidx.compose.ui.graphics.Shadow(Color(0xFF102A3A).copy(alpha=.60f),Offset(0f,2f),7f),fontFamily=FontFamily.SansSerif)
   // Tablet landscape: details stay together on the left (capped
   // width), never split across the wide scene.
   Column(Modifier.widthIn(max=430.dp).fillMaxWidth()){
    Row(Modifier.fillMaxWidth().padding(top=2.dp)){Text("\uD83C\uDF21 Feels like ${c.optDouble("apparent_temperature").roundToInt()}\u00B0",Modifier.weight(1f),style=det);Text("\u224B Wind ${c.optDouble("wind_speed_10m").roundToInt()} $speedUnit",Modifier.weight(1f),style=det)}
    Row(Modifier.fillMaxWidth().padding(top=3.dp)){Text("\uD83D\uDCA7 Humidity ${c.optInt("relative_humidity_2m")}%",Modifier.weight(1f),style=det);Text("\u2191 Sunrise ${fmtMins(sunriseMins)}",Modifier.weight(1f),style=det)}
    Text("\u2193 Sunset ${fmtMins(sunsetMins)}",Modifier.padding(top=3.dp),style=det)
   }
  }
  if(shownObserved!=null) Text(shownObserved!!.source,fontSize=11.sp,lineHeight=14.sp,color=Color.White.copy(alpha=.78f),style=hdrShadow,maxLines=2,overflow=TextOverflow.Ellipsis,modifier=Modifier.fillMaxWidth().padding(top=4.dp,end=10.dp))
 }
 if(error.isNotEmpty()||retryError.isNotEmpty())TextButton(enabled=!busy,onClick={refresh++}){Text(retryError.ifBlank{error}+" · Retry",color=Color.White)}
 if(shownUpdated>0&&System.currentTimeMillis()-shownUpdated>1800000L)Text("Saved forecast · "+android.text.format.DateUtils.getRelativeTimeSpanString(shownUpdated).toString()+" · pull to retry",color=Color.White)
 // Compact alert strips, worst first: title + source only so a long
 // county/area list never covers the home screen. Tap expands the
 // full area list.
 if(alertState==AlertState.FAILED)Text("⚠︎ Weather alerts could not be checked. Will retry.",color=Color(0xFFFFD5A0),fontSize=13.sp,modifier=Modifier.padding(start=4.dp,bottom=2.dp))
 val sortedAlerts=wxAlerts.sortedBy{if(it.nearby)4 else when(it.severity.lowercase()){"extreme","severe","red"->0;"moderate","orange"->1;"minor","yellow"->2;else->3}}
 for(a in sortedAlerts.take(3)){ key(a.id){ var alertExpanded by remember{mutableStateOf(false)}
  Box(Modifier.fillMaxWidth().padding(vertical=3.dp).background(when(a.severity.lowercase()){"extreme","severe","red"->Color(0xFF872337);"moderate","orange"->Color(0xFF94430D);"minor","yellow"->Color(0xFF77580B);else->Color(0xFF41466E)}.copy(alpha=.94f),RoundedCornerShape(12.dp)).clickable{alertExpanded=!alertExpanded}.padding(horizontal=12.dp,vertical=9.dp)){Column{
   Row(verticalAlignment=Alignment.CenterVertically){Text("⚠︎ "+a.title,color=Color.White,fontWeight=FontWeight.Bold,fontSize=15.sp,modifier=Modifier.weight(1f));Text(if(alertExpanded)"▾" else "▸",color=Color.White.copy(alpha=.85f),fontSize=15.sp)}
   Text((if(a.nearby)a.area+" · " else "")+a.source+(if(alertExpanded)"" else " · tap for details"),color=Color.White.copy(alpha=.85f),fontSize=12.sp)
   if(alertExpanded)Text(listOf(if(a.nearby)"" else a.area,a.detail).filter{it.isNotBlank()}.joinToString("\n\n"),color=Color.White.copy(alpha=.92f),fontSize=13.sp,lineHeight=18.sp,modifier=Modifier.padding(top=6.dp))
  }} } }
 if(sortedAlerts.size>3)Text("+"+(sortedAlerts.size-3)+" more alert"+(if(sortedAlerts.size-3==1)"" else "s"),color=Color.White.copy(alpha=.85f),fontSize=12.sp,modifier=Modifier.padding(start=4.dp,top=2.dp))
 // Snow squall/whiteout + empty-trailer gust warnings from real hourly
 // forecast (next 12 h): heavy snow rate, snow + low visibility + gusts,
 // and strong gusts that push a high/empty trailer.
 if(h!=null){val wTimes=h.optJSONArray("time");val wStart=(0 until (wTimes?.length()?:0)).firstOrNull{wTimes!!.optString(it).take(13)>=cityNow.toString().take(13)}?:0
  var squallAt=-1;var whiteout=false;var maxGustKmh=0.0;var gustAt=-1
  for(i in wStart until minOf(wStart+12,wTimes?.length()?:0)){
   val snow=h.optJSONArray("snowfall")?.optDouble(i,0.0)?:0.0
   val vis=(h.optJSONArray("visibility")?.optDouble(i,Double.NaN)?:Double.NaN)/1000.0
   val wcode=h.optJSONArray("weather_code")?.optInt(i,-1)?:-1
   val gustRaw=h.optJSONArray("wind_gusts_10m")?.optDouble(i,0.0)?:0.0
   val gustKmh=if(imperial)gustRaw/0.621371 else gustRaw
   if(gustKmh>maxGustKmh){maxGustKmh=gustKmh;gustAt=i}
   val snowing=snow>=0.3||wcode in 71..77||wcode==85||wcode==86
   if(squallAt<0&&(snow>=1.0||(snowing&&!vis.isNaN()&&vis<1.0&&gustKmh>=40))){squallAt=i;whiteout=!vis.isNaN()&&vis<0.4}
  }
  fun wTime(i:Int)=wTimes?.optString(i)?.takeLast(5)?:""
  if(squallAt>=0) Box(Modifier.fillMaxWidth().padding(vertical=4.dp).background(Color(0xFF7A4A1F).copy(alpha=.82f),RoundedCornerShape(12.dp)).padding(12.dp)){Column{Text(if(whiteout)"⚠︎ Whiteout / snow squall warning" else "⚠︎ Snow squall warning",color=Color.White,fontWeight=FontWeight.Bold,fontSize=16.sp);Text("Heavy snow and near-zero visibility possible around "+wTime(squallAt)+" near "+displayCity(place.name)+". Slow down, increase following distance, consider waiting it out.",color=Color.White.copy(alpha=.9f),fontSize=13.sp)}}
  if(maxGustKmh>=60) Box(Modifier.fillMaxWidth().padding(vertical=4.dp).background(Color(0xFF7A4A1F).copy(alpha=.82f),RoundedCornerShape(12.dp)).padding(12.dp)){Column{Text("⚠︎ Wind gust warning — empty trailer",color=Color.White,fontWeight=FontWeight.Bold,fontSize=16.sp);Text("Gusts to "+Units.speedKmh(maxGustKmh,imperial)+" around "+wTime(gustAt)+" near "+displayCity(place.name)+". Strong push on an empty/high trailer — slow down, both hands on the wheel"+(if(maxGustKmh>=80)", consider parking until gusts drop." else "."),color=Color.White.copy(alpha=.9f),fontSize=13.sp)}}
 }
 if(rainSoon!=null) Text("${outlook?.kind?:"Precipitation"} starting in ~$rainSoon min",color=LocalWx.current.accent,fontSize=16.sp,fontWeight=FontWeight.Medium); if(shownData==null&&error.isEmpty()) CircularProgressIndicator(Modifier.padding(24.dp)); if(gpsMessage.isNotEmpty()) Text(gpsMessage)
 // Cards start below the dedicated scene band (365dp phone, 470dp+
 // tablet) so lake/greenery are fully visible under the header.
 val cfg=LocalConfiguration.current
 val sceneDp=when{cfg.screenHeightDp<480->330;cfg.screenWidthDp>=840->520;cfg.screenWidthDp>=600->470;else->365}
 val sceneCap=(cfg.screenHeightDp*.58f).toInt().coerceAtLeast(330)
 Spacer(Modifier.height((minOf(sceneDp,sceneCap)-330).coerceAtLeast(22).dp))
 val dashPrefs=Data.prefs(this@MainActivity)
 fun dash(id:String)=dashPrefs.getBoolean("dash_"+id,true)
 val mapFirst=remember(dashboardRevision){dashPrefs.getBoolean("dash_map_first",false)}
 if(c!=null&&dash("radar")&&mapFirst)key(dashboardRevision){  Glass("PRECIPITATION MAP",onClick={showRadar=true}) { Text("Forecast near ${displayCity(cityLabel)}",fontSize=14.sp,color=LocalWx.current.dim); Spacer(Modifier.height(8.dp)); PrecipitationMap(place.lat,place.lon,radarTemp,Data.symbol(code,day),shownData?.optInt("utc_offset_seconds",Int.MIN_VALUE)?.takeIf{it!=Int.MIN_VALUE}){showRadar=true} }}
 if(h!=null&&c!=null){val times=h.optJSONArray("time"); val nowHour=cityNow.toString().take(13); val start=(0 until (times?.length()?:0)).firstOrNull{times!!.optString(it).take(13)>=nowHour}?:((times?.length()?:24)-24).coerceAtLeast(0)
  outlook?.let{MinutePrecipCard(it,minuteVals,imperial)}
  HourlyCard(h,start,times,hourlyMode,{hourlyMode=it},imperial,speedUnit){
   if(hourlyMode==1){selectedMetric="precipitation";metricDay=todayIdx}
   else if(hourlyMode==2){selectedMetric="wind";metricDay=todayIdx}
   else selectedDay=todayIdx
  }
 if(d!=null){val dayEnd=minOf(todayIdx+14,d.optJSONArray("time")?.length()?:0).coerceAtLeast(todayIdx+1);Glass(when(hourlyMode){1->"14-DAY PRECIPITATION";2->"14-DAY WIND";else->"14-DAY FORECAST"},trailing=if(shownUpdated>0)"Updated "+android.text.format.DateFormat.getTimeFormat(this@MainActivity).format(java.util.Date(shownUpdated)) else ""){val lows=(todayIdx until dayEnd).map{d.num("temperature_2m_min",it)};val highs=(todayIdx until dayEnd).map{d.num("temperature_2m_max",it)};val low=lows.min();val range=(highs.max()-low).coerceAtLeast(1);val precipVals=(todayIdx until dayEnd).map{d.optJSONArray("precipitation_sum")?.optDouble(it)?:0.0};val rainVals=(todayIdx until dayEnd).map{d.optJSONArray("rain_sum")?.optDouble(it)?:0.0};val snowVals=(todayIdx until dayEnd).map{d.optJSONArray("snowfall_sum")?.optDouble(it)?:0.0};val precipMax=(precipVals.maxOrNull()?:0.0).coerceAtLeast(1.0);val gustVals=(todayIdx until dayEnd).map{d.num("wind_gusts_10m_max",it)};val gustMax=(gustVals.maxOrNull()?:0).coerceAtLeast(1);for(i in todayIdx until dayEnd){val date=d.optJSONArray("time")?.optString(i);val k=i-todayIdx;Row(Modifier.fillMaxWidth().clickable{selectedDay=i}.padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically){Text(if(i==todayIdx)"Today" else runCatching{LocalDate.parse(date ?: "").dayOfWeek.getDisplayName(TextStyle.SHORT,Locale.ENGLISH)}.getOrDefault("—"),Modifier.width(54.dp));Row(Modifier.width(86.dp),verticalAlignment=Alignment.CenterVertically){WxIcon(Data.symbol(d.num("weather_code",i)),23);Spacer(Modifier.width(7.dp));Text("${d.num("precipitation_probability_max",i)}%",color=Color(0xFF7FC4FF),fontSize=14.sp,fontFamily=FontFamily.SansSerif)};when(hourlyMode){1->{Canvas(Modifier.weight(1f).height(10.dp)){val mid=size.height/2;drawLine(Color.Black.copy(alpha=.28f),Offset(0f,mid),Offset(size.width,mid),6.dp.toPx(),StrokeCap.Round);val frac=(precipVals[k]/precipMax).toFloat().coerceIn(0f,1f);if(frac>0f)drawLine(Color(0xFF4DA3FF),Offset(0f,mid),Offset(size.width*frac,mid),6.dp.toPx(),StrokeCap.Round)};Text(when{snowVals[k]>0.05&&rainVals[k]>0.05->Units.precipMm(rainVals[k],imperial)+" · "+Units.snowCm(snowVals[k],imperial);snowVals[k]>0.05->Units.snowCm(snowVals[k],imperial);else->Units.precipMm(rainVals[k],imperial)},Modifier.padding(start=10.dp).width(112.dp),fontSize=13.sp,maxLines=1,softWrap=false)};2->{Canvas(Modifier.weight(1f).height(10.dp)){val mid=size.height/2;drawLine(Color.Black.copy(alpha=.28f),Offset(0f,mid),Offset(size.width,mid),6.dp.toPx(),StrokeCap.Round);val frac=gustVals[k].toFloat()/gustMax;drawLine(Color(0xFF7ED6A5),Offset(0f,mid),Offset(size.width*frac,mid),6.dp.toPx(),StrokeCap.Round)};Text("Wind ${d.num("wind_speed_10m_max",i)}\nGust ${gustVals[k]} $speedUnit",Modifier.padding(start=10.dp).width(104.dp),fontSize=13.sp)};else->{Text("${lows[k]}°",Modifier.width(40.dp),color=LocalWx.current.dim);Canvas(Modifier.weight(1f).height(8.dp)){val mid=size.height/2;drawLine(Color.Black.copy(alpha=.28f),Offset(0f,mid),Offset(size.width,mid),5.dp.toPx(),StrokeCap.Round);drawLine(Brush.horizontalGradient(listOf(Color(0xFF1E6FE8),Color(0xFF5AC8FA),Color(0xFFBFE6D8),Color(0xFFF2D8A0))),Offset(size.width*(lows[k]-low)/range,mid),Offset(size.width*(highs[k]-low)/range,mid),5.dp.toPx(),StrokeCap.Round);if(i==todayIdx&&c!=null){val cur=c.optDouble("temperature_2m").roundToInt();val fx=size.width*(cur-low).toFloat()/range;drawCircle(Color.White,4.5.dp.toPx(),Offset(fx.coerceIn(5f,size.width-5f),mid))}};Text("${highs[k]}°",Modifier.padding(start=10.dp).width(40.dp))}}};if(i<dayEnd-1) HorizontalDivider(color=LocalWx.current.border)}}}
 if(d!=null) HistoryCompareCard(place,d,todayIdx,imperial)
 if(c!=null){
  if(dash("radar")&&!mapFirst)key(dashboardRevision){  Glass("PRECIPITATION MAP",onClick={showRadar=true}) { Text("Forecast near ${displayCity(cityLabel)}",fontSize=14.sp,color=LocalWx.current.dim); Spacer(Modifier.height(8.dp)); PrecipitationMap(place.lat,place.lon,radarTemp,Data.symbol(code,day),shownData?.optInt("utc_offset_seconds",Int.MIN_VALUE)?.takeIf{it!=Int.MIN_VALUE}){showRadar=true} }}
  if(h!=null&&dash("precip")) PrecipitationTile(c,h,imperial)
  val aqi=shownAir?.optJSONObject("current")?.optDouble("us_aqi",Double.NaN)?.takeIf{!it.isNaN()} ?: shownAir?.optJSONObject("hourly")?.let{hh->val tt=hh.optJSONArray("time");val nowH=cityNow.toString().take(13);val ai=(0 until (tt?.length()?:0)).firstOrNull{tt!!.optString(it).take(13)==nowH};if(ai!=null)hh.optJSONArray("us_aqi")?.optDouble(ai,Double.NaN)?.takeIf{!it.isNaN()} else null}
  TileGrid{
  if(h!=null&&dash("winter")) WinterCard(h,c)
  if(dash("tools")) QueueCards(place,c,h,d,shownAir,imperial,speedUnit,todayIdx,{showCameras=true},{showDriving=true})
  if(dash("extras")) V319Cards(place,c,h,d,shownAir,imperial,speedUnit,todayIdx){showCameras=true}
  if(dash("air")&&aqi!=null&&!aqi.isNaN()) InfoTile("AIR QUALITY","AQI ${aqi.roundToInt()}") {if(true){Text("${aqi.roundToInt()}",fontSize=36.sp);Text(Data.aqiLabel(aqi),fontSize=19.sp,fontWeight=FontWeight.SemiBold);Spacer(Modifier.height(8.dp));Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(5.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF75DCA3),Color(0xFFF4D96B),Color(0xFFFF7D8E),Color(0xFFB76BDE)))) )}}
  if(dash("wind")) InfoTile("WIND","${c.optDouble("wind_speed_10m").roundToInt()} $speedUnit · gusts ${c.optDouble("wind_gusts_10m").roundToInt()}") {Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Wind      ${c.optDouble("wind_speed_10m").roundToInt()} $speedUnit",fontSize=17.sp);HorizontalDivider(color=LocalWx.current.border);Text("Gusts     ${c.optDouble("wind_gusts_10m").roundToInt()} $speedUnit",fontSize=17.sp);HorizontalDivider(color=LocalWx.current.border);Text("Direction   ${c.optDouble("wind_direction_10m").roundToInt()}°",fontSize=17.sp)};WindCompass(c.optDouble("wind_direction_10m").toFloat())}}
  if(dash("moon")) InfoTile("MOON PHASE","Tap for phase and illumination") { MoonCard() }
  }
 }
 if(c!=null&&d!=null){val idx=(0 until (h?.optJSONArray("time")?.length()?:0)).firstOrNull{h!!.optJSONArray("time").optString(it).take(13)>=cityNow.toString().take(13)}?:0
  val metricRows=listOf(
   listOf(
    listOf("≋︎","Wind","${c.optDouble("wind_speed_10m").roundToInt()} $speedUnit","Gusts ${c.optDouble("wind_gusts_10m").roundToInt()} $speedUnit","wind"),
    listOf("💧︎","Humidity","${c.optInt("relative_humidity_2m")}%","Dew point ${h?.num("dew_point_2m",idx)?:0}°","humidity"),
    listOf("◉︎","Visibility",Units.visKm((h?.num("visibility",idx)?:0)/1000.0,imperial),"Horizontal range","visibility"),
    listOf("◔︎","Pressure",Units.pressureHpa(c.optDouble("surface_pressure"),imperial),"Surface pressure","pressure")),
   listOf(
    listOf("☀︎","UV Index","${h?.num("uv_index",idx)?:0}","Daily max ${d.num("uv_index_max",todayIdx)}","uv"),
    listOf("☁︎","Cloud Cover","${c.optInt("cloud_cover")}%","Model estimate","cloud"),
    listOf("🌡︎","Dew Point","${h?.num("dew_point_2m",idx)?:0}°","Now","dew"),
    listOf("☂︎","Precipitation Chance","${d.num("precipitation_probability_max",todayIdx)}%","Today","chance")))
  // Premium glass metric boxes like the approved preview: deep teal
  // gradient, cyan edge, soft top-left glow, gauge/graph per metric.
  // NO scene, snow, rain or weather effects inside the boxes (Prem).
  val humidityF=(c.optInt("relative_humidity_2m")/100f).coerceIn(0f,1f)
  val cloudF=(c.optInt("cloud_cover")/100f).coerceIn(0f,1f)
  val uvF=((h?.num("uv_index",idx)?:0)/11f).coerceIn(0f,1f)
  val dewF=(((h?.num("dew_point_2m",idx)?:0)+10)/35f).coerceIn(0f,1f)
  val windDir=c.optDouble("wind_direction_10m")
  val pressureSeries=(max(0,idx-11)..idx).map{h?.optJSONArray("surface_pressure")?.optDouble(it)?:c.optDouble("surface_pressure")}
  val chanceSeries=(idx until min(idx+5,h?.optJSONArray("time")?.length()?:idx)).map{h?.num("precipitation_probability",it)?:0}
  for(row in metricRows){
   for(pair in row.chunked(2)){
   Row(Modifier.fillMaxWidth().padding(bottom=10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
    for(item in pair){
     Box(Modifier.weight(1f).height(168.dp).clip(RoundedCornerShape(22.dp))
      .background(Brush.linearGradient(listOf(Color(0xFF0E4A5E),Color(0xFF0A3550),Color(0xFF071E38))))
      .border(.8.dp,Color(0xFF67D7E8).copy(alpha=.38f),RoundedCornerShape(22.dp))
      .clickable{selectedMetric=item[4];metricDay=todayIdx}){
      Canvas(Modifier.fillMaxSize()){
       // Soft glass glow + top highlight, no weather/scene.
       drawCircle(Brush.radialGradient(listOf(Color(0xFF2DD4BF).copy(alpha=.30f),Color.Transparent),Offset(size.width*.16f,size.height*.08f),size.width*.75f),size.width*.75f,Offset(size.width*.16f,size.height*.08f))
       drawCircle(Brush.radialGradient(listOf(Color(0xFF38BDF8).copy(alpha=.18f),Color.Transparent),Offset(size.width*.92f,size.height*.96f),size.width*.70f),size.width*.70f,Offset(size.width*.92f,size.height*.96f))
       drawLine(Color.White.copy(alpha=.28f),Offset(18.dp.toPx(),1.dp.toPx()),Offset(size.width-18.dp.toPx(),1.dp.toPx()),1.dp.toPx(),StrokeCap.Round)
      }
      Column(Modifier.fillMaxSize().padding(15.dp)){
       Text("${item[0]}  ${item[1]}",fontSize=14.sp,fontWeight=FontWeight.Medium,color=Color(0xFFE6F6FA),fontFamily=FontFamily.SansSerif,maxLines=2,overflow=TextOverflow.Ellipsis)
       Spacer(Modifier.height(10.dp))
       Text(item[2],fontSize=32.sp,lineHeight=34.sp,fontWeight=FontWeight.SemiBold,color=Color.White,fontFamily=FontFamily.SansSerif,maxLines=1,overflow=TextOverflow.Ellipsis)
       Text(item[3],fontSize=13.sp,color=Color(0xFFA9D8E8),fontFamily=FontFamily.SansSerif,maxLines=1,overflow=TextOverflow.Ellipsis)
       Spacer(Modifier.weight(1f))
       Canvas(Modifier.fillMaxWidth().height(42.dp)){
        val teal=Color(0xFF2DD4BF); val cyan=Color(0xFF38BDF8); val track=Color.White.copy(alpha=.16f)
        when(item[4]){
         "wind"->{val ctr=Offset(size.width/2,size.height/2);val r=size.minDimension*.46f
          drawCircle(track,r,ctr,style=androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx()))
          for(a in 0..11){val rad=a*Math.PI/6;drawLine(Color.White.copy(alpha=.35f),Offset(ctr.x+(r*.82f*cos(rad)).toFloat(),ctr.y+(r*.82f*sin(rad)).toFloat()),Offset(ctr.x+(r*cos(rad)).toFloat(),ctr.y+(r*sin(rad)).toFloat()),1.dp.toPx(),StrokeCap.Round)}
          val rad=(windDir-90)*Math.PI/180
          drawLine(cyan,ctr,Offset(ctr.x+(r*.78f*cos(rad)).toFloat(),ctr.y+(r*.78f*sin(rad)).toFloat()),3.dp.toPx(),StrokeCap.Round)
          drawCircle(Color.White,3.dp.toPx(),ctr)}
         "humidity"->{val arcSize=androidx.compose.ui.geometry.Size(size.width*.72f,size.height*1.55f);val top=Offset(size.width*.14f,size.height*.12f)
          drawArc(track,180f,180f,false,top,arcSize,style=androidx.compose.ui.graphics.drawscope.Stroke(7.dp.toPx(),cap=StrokeCap.Round))
          drawArc(Brush.horizontalGradient(listOf(teal,cyan)),180f,180f*humidityF,false,top,arcSize,style=androidx.compose.ui.graphics.drawscope.Stroke(7.dp.toPx(),cap=StrokeCap.Round))}
         "visibility"->{val base=size.height*.78f;drawLine(track,Offset(0f,base),Offset(size.width,base),2.dp.toPx(),StrokeCap.Round)
          for(i in 0..5){val x=size.width*i/5f;val y=base-size.height*(.12f+.10f*i);drawCircle(if(i<4)cyan else Color.White.copy(alpha=.45f),3.dp.toPx(),Offset(x,y));
           if(i>0)drawLine(cyan.copy(alpha=.55f),Offset(size.width*(i-1)/5f,base-size.height*(.12f+.10f*(i-1))),Offset(x,y),2.dp.toPx(),StrokeCap.Round)}}
         "pressure"->{val mn=pressureSeries.minOrNull()?:0.0;val mx=pressureSeries.maxOrNull()?:1.0;val rg=max(mx-mn,1.0)
          val pts=pressureSeries.mapIndexed{i,v->Offset(if(pressureSeries.size<=1)0f else size.width*i/(pressureSeries.size-1),size.height*.82f-(size.height*.62f*((v-mn)/rg)).toFloat())}
          for(i in 1 until pts.size)drawLine(cyan,pts[i-1],pts[i],2.2.dp.toPx(),StrokeCap.Round)
          pts.forEach{drawCircle(Color.White,2.4.dp.toPx(),it)}}
         "uv"->{val y=size.height*.42f;val hgt=7.dp.toPx()
          drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFF4ADE80),Color(0xFFFACC15),Color(0xFFFB923C),Color(0xFFEF4444))),Offset(0f,y),androidx.compose.ui.geometry.Size(size.width,hgt),androidx.compose.ui.geometry.CornerRadius(hgt/2,hgt/2))
          drawCircle(Color.White,6.dp.toPx(),Offset((size.width*uvF).coerceIn(6.dp.toPx(),size.width-6.dp.toPx()),y+hgt/2))
          drawCircle(Color(0xFF0A3550),2.4.dp.toPx(),Offset((size.width*uvF).coerceIn(6.dp.toPx(),size.width-6.dp.toPx()),y+hgt/2))}
         "cloud"->{val ctr=Offset(size.width/2,size.height/2);val r=size.minDimension*.44f
          drawCircle(track,r,ctr,style=androidx.compose.ui.graphics.drawscope.Stroke(7.dp.toPx(),cap=StrokeCap.Round))
          drawArc(teal,-90f,360f*cloudF,false,Offset(ctr.x-r,ctr.y-r),androidx.compose.ui.geometry.Size(r*2,r*2),style=androidx.compose.ui.graphics.drawscope.Stroke(7.dp.toPx(),cap=StrokeCap.Round))}
         "dew"->{val y=size.height*.42f;val seg=size.width/3f;val cols=listOf(cyan,teal,Color.White.copy(alpha=.18f))
          for(i in 0..2)drawRoundRect(cols[i],Offset(i*seg+3.dp.toPx(),y),androidx.compose.ui.geometry.Size(seg-6.dp.toPx(),7.dp.toPx()),androidx.compose.ui.geometry.CornerRadius(4.dp.toPx(),4.dp.toPx()))
          drawCircle(Color.White,5.dp.toPx(),Offset((size.width*dewF).coerceIn(5.dp.toPx(),size.width-5.dp.toPx()),y+3.5.dp.toPx()))}
         else->{val n=max(chanceSeries.size,1);val bw=size.width/n
          chanceSeries.forEachIndexed{i,v->val bh=max(4.dp.toPx(),size.height*.86f*v/100f)
           drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF67E8F9),Color(0xFF0E7490))),Offset(i*bw+bw*.24f,size.height-bh),androidx.compose.ui.geometry.Size(bw*.52f,bh),androidx.compose.ui.geometry.CornerRadius(4.dp.toPx(),4.dp.toPx()))}}
        }
       }
      }
     }
    }
   }
   }
  }
 }
 Spacer(Modifier.height(24.dp))
 if(shownUpdated>0) Text("Last updated "+android.text.format.DateFormat.getTimeFormat(this@MainActivity).format(java.util.Date(shownUpdated))+" · pull down to refresh",fontSize=12.sp,color=LocalWx.current.dim)
 } } } } }
 }
 }
 }
 val daysScroll=rememberScrollState()
 val settingsScroll=rememberScrollState()
 val goTab:(Int)->Unit={next->
  if(next==0&&!show14&&!showRadar&&!showSettings)navScope.launch{homeScroll.animateScrollTo(0)}
  if(showSettings&&next!=3)dashboardRevision++
  showRadar=next==1
  show14=next==2
  showSettings=next==3
 }
 // Page dots pinned to the very bottom as an overlay (Prem: "put that
 // down") - no black bar behind the city title.
 Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()){
  val curIdx=cityList.indexOfFirst{it.lat==place.lat&&it.lon==place.lon}.coerceAtLeast(0)
  val dotStart=(curIdx-1).coerceIn(0,max(0,cityList.size-3))
  Row(Modifier.fillMaxWidth().height(20.dp).graphicsLayer{alpha=dotsAlpha},horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){cityList.drop(dotStart).take(3).forEach{city->Box(Modifier.padding(horizontal=3.5.dp).size(if(city.lat==place.lat&&city.lon==place.lon)8.dp else 6.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha=if(city.lat==place.lat&&city.lon==place.lon)1f else .35f)).clickable{choose(city)})}}
  BottomTabs(0,goTab)
 }
 if(selectedMetric!=null&&d!=null&&h!=null&&c!=null) MetricDetailDialog(selectedMetric!!,displayCity(place.name),d,h,c,shownAir,metricDay,todayIdx,{metricDay=it},{selectedMetric=null})
 if(selectedDay!=null&&d!=null&&h!=null&&c!=null) DayDetailDialog(displayCity(place.name),d,h,c,selectedDay!!,todayIdx,{selectedDay=it},{selectedDay=null})
 if(show14&&d==null)TabPage(2,goTab,{show14=false}){Text("Forecast unavailable · refresh Dashboard",Modifier.systemBarsPadding().padding(20.dp),color=Color.White)}
 if(show14&&d!=null) FourteenDaysDialog(cityLabel,d,shownAir,todayIdx,imperial,place.lat,place.lon,daysScroll,goTab,{show14=false;selectedDay=it}){show14=false}
 if(showRadar) TabPage(1,goTab,{showRadar=false}){ Column(Modifier.fillMaxSize().background(Color(0xFF11162E)).systemBarsPadding()){Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically){if(isGpsPlace(cityLabel)){PinIcon(20);Spacer(Modifier.width(6.dp))};Text(displayCity(cityLabel),Modifier.weight(1f),color=Color.White,fontSize=17.sp,maxLines=2);TextButton(onClick={widgetCity=false;radarLocate=true;gps?.let{choose(it,false)};requestGps()}){Text("GPS",color=Color.White)}};RadarWebView(place.lat,place.lon,Modifier.weight(1f).fillMaxWidth(),temp=radarTemp,symbol=Data.symbol(code,day),tzOffsetSec=shownData?.optInt("utc_offset_seconds",Int.MIN_VALUE)?.takeIf{it!=Int.MIN_VALUE})} }
 if(showRoute) RouteDialog{showRoute=false}
  if(showCameras) CamerasDialog(place){showCameras=false}
  if(showDriving) DrivingModeDialog(place,c?.optDouble("temperature_2m")?.roundToInt(),Data.condition(code),c?.optDouble("wind_speed_10m")?.roundToInt(),c?.optDouble("wind_gusts_10m")?.roundToInt(),speedUnit,imperial,wxAlerts,alertState,{showDriving=false;showCameras=true}){showDriving=false}
  if(showSettings) SettingsDialog(settingsScroll,goTab,imperial,alertsOn,{imperial=!imperial;Data.prefs(this@MainActivity).edit().putBoolean("imperial",imperial).apply()},{alertsOn=!alertsOn;Data.prefs(this@MainActivity).edit().putBoolean("alerts_on",alertsOn).putBoolean("alerts_prompted",true).apply();if(alertsOn){requestNotifications();AlertWorker.schedule(this@MainActivity);AlertWorker.runNow(this@MainActivity)}},{showSettings=false;showRoute=true},{showSettings=false;showDriving=true},{showSettings=false;showCameras=true},{val cc=c;val dd=d;if(cc!=null&&dd!=null)runCatching{shareWeatherCard(this@MainActivity,displayCity(place.name),cc.optDouble("temperature_2m").roundToInt(),Data.condition(code),dd.num("temperature_2m_max",todayIdx),dd.num("temperature_2m_min",todayIdx))}},{val cc=c;val dd=d;if(cc!=null&&dd!=null)runCatching{shareForecastText(this@MainActivity,displayCity(place.name),cc.optDouble("temperature_2m").roundToInt(),Data.condition(code),dd.num("temperature_2m_max",todayIdx),dd.num("temperature_2m_min",todayIdx),if(wxAlerts.isNotEmpty())" ⚠ "+wxAlerts.first().title else "")}},saved,{list->val clean=Data.dedupeSaved(list);saved=clean;Data.prefs(this@MainActivity).edit().putString("cities_ordered",clean.joinToString("\n")).apply();refresh++},onLocate={showSettings=false;widgetCity=false;gpsSync=true;Data.prefs(this@MainActivity).edit().putBoolean("gps_sync",true).apply();requestGps()},onGpsSync={gpsSync=it},onDataChanged={refresh++}){showSettings=false;dashboardRevision++}
 if(showAlertPrompt) AlertDialog(onDismissRequest={showAlertPrompt=false;Data.prefs(this@MainActivity).edit().putBoolean("alerts_prompted",true).apply()},title={Text("Weather alert notifications?")},text={Text("Get severe weather (Environment Canada / NWS) and rain/snow starting & ending notifications with times (small ding) in the background, checked about every 30 minutes — even when the app is closed. You can change this anytime in Settings.")},confirmButton={TextButton(onClick={showAlertPrompt=false;alertsOn=true;Data.prefs(this@MainActivity).edit().putBoolean("alerts_on",true).putBoolean("alerts_prompted",true).apply();requestNotifications();AlertWorker.schedule(this@MainActivity);AlertWorker.runNow(this@MainActivity)}){Text("Turn on alerts")}},dismissButton={TextButton(onClick={showAlertPrompt=false;Data.prefs(this@MainActivity).edit().putBoolean("alerts_prompted",true).apply()}){Text("Not now")}})
 if(search) LocationsScreen(saved,place,imperial,{search=false},{p,saveIt->choose(p,saveIt)},{list->val clean=Data.dedupeSaved(list);saved=clean;Data.prefs(this@MainActivity).edit().putString("cities_ordered",clean.joinToString("\n")).apply()},{search=false;requestGps()},startSearch=searchDirect,gpsPlace=gpsPlace,go={search=false;goTab(it)})
 }
}
}
fun JSONObject.num(key:String,i:Int)=optJSONArray(key)?.optDouble(i,0.0)?.roundToInt()?:0
@Composable fun WxIcon(symbol:String,size:Int){Text(symbol,fontSize=size.sp,color=LocalWx.current.fg.copy(alpha=.95f),fontFamily=FontFamily.SansSerif)}
@Composable fun CircleBtn(label:String,onClick:()->Unit){val wx=LocalWx.current;Box(Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(wx.chip).border(.5.dp,wx.border,RoundedCornerShape(50)).clickable{onClick()},contentAlignment=Alignment.Center){Text(label,color=wx.fg,fontSize=19.sp,fontFamily=FontFamily.SansSerif,maxLines=1,softWrap=false)}}
@Composable fun PillBtn(label:String,onClick:()->Unit){val wx=LocalWx.current;Box(Modifier.clip(RoundedCornerShape(50)).background(wx.chip).border(.5.dp,wx.border,RoundedCornerShape(50)).clickable{onClick()}.padding(horizontal=13.dp,vertical=6.dp)){Text(label,color=wx.fg.copy(alpha=.92f),fontSize=13.sp,fontFamily=FontFamily.SansSerif,maxLines=1,softWrap=false)}}
// iOS-Weather-style hourly card (original implementation): segmented pill
// top-right with a sliding highlight, title/subtitle crossfade-slide, and
// hourly columns that morph between Conditions / Precipitation / Wind.
@Composable fun HourlyCard(h:JSONObject,start:Int,times:org.json.JSONArray?,mode:Int,onMode:(Int)->Unit,imperial:Boolean,speedUnit:String,onTap:()->Unit){
 val wx=LocalWx.current
 val count=min(24,(times?.length()?:0)-start).coerceAtLeast(0)
 val titles=listOf("Conditions" to "Temperature (°${if(imperial)"F" else "C"})",
  "Precipitation" to "Intensity & Chance","Wind" to "Speed & Gusts · $speedUnit")
 val glyphs=listOf("☁︎","❄︎","≋︎")
 Column(Modifier.fillMaxWidth().padding(bottom=12.dp).background(Brush.verticalGradient(listOf(Color(0xFF174A5B).copy(alpha=when(Data.selectedTheme){"liquid"->.48f;"frosted"->.92f;else->.72f}),Color(0xFF0B3245).copy(alpha=when(Data.selectedTheme){"liquid"->.58f;"frosted"->.95f;else->.80f}))),RoundedCornerShape(24.dp))
  .border(.7.dp,Color(0xFF9FD8E8).copy(alpha=.28f),RoundedCornerShape(24.dp)).clickable{onTap()}.padding(horizontal=18.dp,vertical=16.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top){
   key(mode){val titleIn=remember{Animatable(0f)};LaunchedEffect(mode){titleIn.snapTo(0f);titleIn.animateTo(1f,tween(340,easing=FastOutSlowInEasing))}
    Column(Modifier.weight(1f).graphicsLayer{alpha=titleIn.value;translationX=(1f-titleIn.value)*36f}){
     Text(if(mode==0)"HOURLY FORECAST" else titles[mode].first.uppercase(),fontSize=13.sp,letterSpacing=1.1.sp,fontWeight=FontWeight.Medium,color=Color(0xFFB9DDE8),fontFamily=FontFamily.SansSerif)
     Text(if(mode==0)"Next 24 hours" else titles[mode].second,fontSize=13.sp,color=wx.dim,fontFamily=FontFamily.SansSerif)}}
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
  Spacer(Modifier.height(12.dp));HorizontalDivider(color=Color.White.copy(alpha=.14f));Spacer(Modifier.height(12.dp))
  key(mode){val m=mode
   // Grow-in progress so bars / gust line animate on every switch.
   val growAnim=remember{Animatable(0f)}; val grow=growAnim.value
   LaunchedEffect(m){growAnim.snapTo(0f);growAnim.animateTo(1f,tween(650,easing=FastOutSlowInEasing))}
   val use24=android.text.format.DateFormat.is24HourFormat(LocalContext.current)
   val available=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.coerceAtMost(760)-68
   val colW=(available.toFloat()/(available/(if(mode==2)86 else 58)).coerceAtLeast(1)).dp
   Column(Modifier.horizontalScroll(rememberScrollState()).graphicsLayer{alpha=.25f+.75f*grow;translationX=(1f-grow)*48f}){
    Row{for(k in 0 until count){val i=start+k
     Box(Modifier.width(colW).clip(RoundedCornerShape(10.dp)).background(if(k==0)Color.White.copy(alpha=.18f) else Color.Transparent).padding(vertical=4.dp),contentAlignment=Alignment.Center){
      val hr=times!!.optString(i).takeLast(5).substringBefore(":").toIntOrNull()?:0
      Text(if(k==0)"Now" else if(use24)"%02d:00".format(hr) else "${if(hr%12==0)12 else hr%12} ${if(hr<12)"AM" else "PM"}",
       fontSize=14.sp,color=wx.fg,fontFamily=FontFamily.SansSerif)}}}
    Spacer(Modifier.height(8.dp))
    when(m){
     1->{ // Precipitation: blue intensity bars + chance + amount.
      val amounts=(0 until count).map{h.optJSONArray("precipitation")?.optDouble(start+it,0.0)?:0.0}
      val rainAmounts=(0 until count).map{h.optJSONArray("rain")?.optDouble(start+it,0.0)?:0.0}
      val snowAmounts=(0 until count).map{h.optJSONArray("snowfall")?.optDouble(start+it,0.0)?:0.0}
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
        Text(if(snowAmounts[k]>0.05&&rainAmounts[k]<=0.05)Units.snowCm(snowAmounts[k],imperial) else Units.precipMm(rainAmounts[k],imperial),fontSize=11.sp,color=wx.dim,maxLines=1,softWrap=false,
         fontFamily=FontFamily.SansSerif)}}}
     }
     2->{ // Wind: green gust line over the columns + speed/gust values.
      val gusts=(0 until count).map{h.optJSONArray("wind_gusts_10m")?.optDouble(start+it,0.0)?:0.0}
      val maxG=max(gusts.maxOrNull()?:0.0,10.0)
      val green=Color(0xFF4ADE80)
      Canvas(Modifier.width(colW*count).height(62.dp)){
       if(count>1){
        val pts=(0 until count).map{k->
         Offset((colW*(k+.5f)).toPx(),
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
        Text("Gust ${h.num("wind_gusts_10m",i)}",fontSize=10.sp,color=wx.dim,
         fontFamily=FontFamily.SansSerif,maxLines=1)}}}
     }
     else->{ // Conditions: icon + chance + temperature.
      Row{for(k in 0 until count){val i=start+k
       Column(Modifier.width(colW).height(62.dp),horizontalAlignment=Alignment.CenterHorizontally){
        WxIcon(Data.symbol(h.num("weather_code",i),h.num("is_day",i)==1),26)
        val ch=h.num("precipitation_probability",i)
        Text(if(ch>0)(if(h.num("weather_code",i).let{it in 71..77||it==85||it==86})"❄︎" else "☂︎")+" $ch%" else " ",fontSize=12.sp,color=Color(0xFF6EC6FF),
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
@Composable fun MinutePrecipCard(outlook:HourOutlook,vals:List<Double>,imperial:Boolean){
 if(vals.isEmpty()||vals.sum()<=0) return
 val wx=LocalWx.current
 val snow=outlook.kind=="Snow"
 val total=vals.sum()
 Column(Modifier.fillMaxWidth().padding(bottom=12.dp).background(Brush.verticalGradient(listOf(Color(0xFF174A5B).copy(alpha=when(Data.selectedTheme){"liquid"->.48f;"frosted"->.92f;else->.72f}),Color(0xFF0B3245).copy(alpha=when(Data.selectedTheme){"liquid"->.58f;"frosted"->.95f;else->.80f}))),RoundedCornerShape(24.dp))
  .border(.7.dp,Color(0xFF9FD8E8).copy(alpha=.28f),RoundedCornerShape(24.dp)).padding(horizontal=18.dp,vertical=16.dp)){
  Text(outlook.kind+" · next hour",fontSize=17.sp,
   fontWeight=FontWeight.SemiBold,color=wx.fg,fontFamily=FontFamily.SansSerif)
  Text("${if(snow)Units.snowCm(total,imperial) else Units.precipMm(total,imperial)} expected in the next 60 minutes",
   fontSize=13.sp,color=wx.dim,fontFamily=FontFamily.SansSerif)
  Spacer(Modifier.height(12.dp))
  Text("15-minute data · estimated by minute"+(outlook.end?.let{" · ends in ~$it min"}?:""),fontSize=12.sp,color=wx.dim)
  val growAnim=remember(vals){Animatable(0f)}; val grow=growAnim.value
  LaunchedEffect(vals){growAnim.snapTo(0f);growAnim.animateTo(1f,tween(700,easing=FastOutSlowInEasing))}
  Canvas(Modifier.fillMaxWidth().height(64.dp)){
   val maxV=max(vals.maxOrNull()?:0.0,0.001)
   val bars=60; val bw=size.width/bars
   for(b in 0 until bars){
    val t=b/(bars-1f)*(vals.size-1)
    val lo=t.toInt().coerceIn(0,vals.size-1); val hi=min(lo+1,vals.size-1)
    val v=vals[lo]+(vals[hi]-vals[lo])*(t-lo)
    val bh=if(v==0.0)0f else (3f+(size.height-8f)*(v/maxV).toFloat()*grow)
    drawRoundRect(Brush.verticalGradient(if(snow)listOf(Color.White,Color(0xFF98DFFF)) else listOf(Color(0xFF6EC6FF),Color(0xFF2E7CF6))),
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
@Composable fun Glass(title:String,onClick:(()->Unit)?=null,modifier:Modifier=Modifier.fillMaxWidth(),trailing:String="",content:@Composable ColumnScope.()->Unit){
 val interaction=remember{MutableInteractionSource()}; val pressed by interaction.collectIsPressedAsState()
 val scale by animateFloatAsState(if(pressed&&onClick!=null).975f else 1f,spring(dampingRatio=.75f,stiffness=380f),label="press")
 val wx=LocalWx.current
 Column(modifier.padding(bottom=10.dp).graphicsLayer{scaleX=scale;scaleY=scale;alpha=if(pressed&&onClick!=null).92f else 1f}.then(if(onClick!=null)Modifier.clickable(interactionSource=interaction,indication=null){onClick()} else Modifier).background(Brush.verticalGradient(listOf(Color(0xFF174A5B).copy(alpha=when(Data.selectedTheme){"liquid"->.48f;"frosted"->.92f;else->.72f}),Color(0xFF0B3245).copy(alpha=when(Data.selectedTheme){"liquid"->.58f;"frosted"->.95f;else->.80f}))),RoundedCornerShape(24.dp)).border(.7.dp,Color(0xFF9FD8E8).copy(alpha=.28f),RoundedCornerShape(24.dp)).padding(horizontal=18.dp,vertical=16.dp)){Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(title,Modifier.weight(1f),fontSize=13.sp,letterSpacing=1.1.sp,fontWeight=FontWeight.Medium,color=Color(0xFFB9DDE8),fontFamily=FontFamily.SansSerif);if(trailing.isNotEmpty())Text(trailing,fontSize=13.sp,color=Color.White.copy(alpha=.82f),fontFamily=FontFamily.SansSerif)};Spacer(Modifier.height(10.dp));content()}}
@Composable fun InfoTile(title:String,summary:String,defaultExpanded:Boolean=false,content:@Composable ColumnScope.()->Unit){
 val ctx=LocalContext.current; val key="tile_"+title.lowercase().replace(Regex("[^a-z0-9]+"),"_")
 var expanded by remember(key){val pr=Data.prefs(ctx)
  // One-time reset (v3.20.6): only Precipitation, Winter and Winter
  // Winter Driving small tap-expand tile, closed by default (Prem).
  // (Prem's choice), so collapse it and everything else once, then
  // remember the user's own taps from then on.
  if(!pr.getBoolean("tile_defaults_v5",false)){
   val keep=setOf("tile_precipitation_next_24_hours","tile_winter_next_24_hours")
   val e=pr.edit(); pr.all.keys.filter{it.startsWith("tile_")&&it !in keep}.forEach{e.remove(it)}
   keep.forEach{e.putBoolean(it,true)}; e.putBoolean("tile_defaults_v5",true).apply()
  }
  mutableStateOf(pr.getBoolean(key,defaultExpanded))}
 val wx=LocalWx.current; val inGrid=LocalInGrid.current
 Column(Modifier.fillMaxWidth(if(expanded||!inGrid)1f else .485f).padding(bottom=8.dp).heightIn(min=if(expanded)0.dp else 76.dp).background(Brush.verticalGradient(listOf(Color(0xFF174A5B).copy(alpha=when(Data.selectedTheme){"liquid"->.48f;"frosted"->.92f;else->.72f}),Color(0xFF0B3245).copy(alpha=when(Data.selectedTheme){"liquid"->.58f;"frosted"->.95f;else->.80f}))),RoundedCornerShape(20.dp)).border(.7.dp,Color(0xFF9FD8E8).copy(alpha=.25f),RoundedCornerShape(20.dp)).clickable{expanded=!expanded;Data.prefs(ctx).edit().putBoolean(key,expanded).apply()}.padding(horizontal=14.dp,vertical=11.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(title,fontSize=11.sp,lineHeight=14.sp,letterSpacing=.7.sp,fontWeight=FontWeight.Medium,color=wx.faint,fontFamily=FontFamily.SansSerif);Text(summary,fontSize=13.5.sp,lineHeight=17.sp,color=wx.fg.copy(alpha=.94f),fontFamily=FontFamily.SansSerif,maxLines=3,overflow=TextOverflow.Ellipsis)};Text(if(expanded)"▾" else "▸",color=wx.dim,fontSize=18.sp,modifier=Modifier.padding(start=6.dp))}
  if(expanded){Spacer(Modifier.height(10.dp));content()}
 }
}
@Composable fun PrecipitationMap(lat:Double,lon:Double,temp:Int?=null,symbol:String="",tzOffsetSec:Int?=null,onOpen:()->Unit){
 Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(14.dp))){
   RadarWebView(lat,lon,Modifier.fillMaxSize(),preview=true,temp=temp,symbol=symbol,tzOffsetSec=tzOffsetSec)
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
@Composable fun Sky(code:Int,day:Boolean,cloudCover:Int=50,windKmh:Double=0.0,nowMin:Int=720,sunriseMin:Int=420,sunsetMin:Int=1140,scrollState:ScrollState?=null){
 val sceneCtx=LocalContext.current; val sceneImgs=remember{SceneImages.load(sceneCtx)}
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
  // Swipe-up parallax: scene drifts up slower than cards scrolling over it.
  val parallaxY=-(scrollState?.value?.toFloat()?:0f)*.38f
  drawContext.canvas.save()
  drawContext.canvas.translate(0f,parallaxY.coerceAtLeast(-sceneBottom*.55f))
  // Original painterly scene images crossfaded by real sunrise/sunset:
  // sunrise/sunset weights peak at those times, day between, night else.
  val wSunrise=maxOf(0f,1f-abs(nowMin-sunriseMin)/80f)
  val wSunset=maxOf(0f,1f-abs(nowMin-sunsetMin)/80f)
  val isDayTime=nowMin in sunriseMin..sunsetMin
  val wDay=if(isDayTime)(1f-maxOf(wSunrise,wSunset)).coerceAtLeast(0f) else 0f
  val wNight=if(isDayTime)0f else (1f-maxOf(wSunrise,wSunset)).coerceAtLeast(0f)
  fun DrawScope.drawScene(name:String,alpha:Float){
   if(alpha<=.01f)return
   val img=sceneImgs[name]?:return
   val iw=img.width.toFloat();val ih=img.height.toFloat()
   val scale=maxOf(W/iw,sceneBottom/ih)
   val sw=(W/scale).toInt().coerceAtMost(img.width);val sh=(sceneBottom/scale).toInt().coerceAtMost(img.height)
   val sx=((img.width-sw)/2).coerceAtLeast(0)
   // Bias crop downward so lake + grassy shore stay in frame
   val sy=((img.height-sh)*.72f).toInt().coerceAtLeast(0)
   drawImage(img,srcOffset=androidx.compose.ui.unit.IntOffset(sx,sy),srcSize=androidx.compose.ui.unit.IntSize(sw,sh),
     dstOffset=androidx.compose.ui.unit.IntOffset(0,0),dstSize=androidx.compose.ui.unit.IntSize(W.toInt(),sceneBottom.toInt()),alpha=alpha.coerceIn(0f,1f))
  }
  // Base phase opaque, warm phase blended over it
  if(isDayTime){drawScene("day",1f)}else{drawScene("night",1f)}
  drawScene("sunrise",wSunrise);drawScene("sunset",wSunset)
  if(sceneImgs.isEmpty())drawRect(Brush.verticalGradient(listOf(Color(0xFF33507F),Color(0xFF1E6FA8),Color(0xFF14573F)),0f,sceneBottom),size=androidx.compose.ui.geometry.Size(W,sceneBottom))
  // Condition grade over the painted scene (Prem: weather must read
  // in the scene itself): snow whitens ground, rain/thunder wet-dark,
  // fog pales, heavy cloud greys the sky.
  val coverF=cloudCover.coerceIn(0,100)/100f
  if(snow){
   drawRect(Color(0xFFDCEBF5).copy(alpha=.20f),size=androidx.compose.ui.geometry.Size(W,sceneBottom))
   drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.White.copy(alpha=.62f)),sceneBottom*.62f,sceneBottom),topLeft=Offset(0f,sceneBottom*.62f),size=androidx.compose.ui.geometry.Size(W,sceneBottom*.38f))
  }
  if(rain)drawRect(Color(0xFF1C2E3E).copy(alpha=.30f),size=androidx.compose.ui.geometry.Size(W,sceneBottom))
  if(thunder)drawRect(Color(0xFF101A28).copy(alpha=.44f),size=androidx.compose.ui.geometry.Size(W,sceneBottom))
  if(fog)drawRect(Color(0xFFE8EEF2).copy(alpha=.34f),size=androidx.compose.ui.geometry.Size(W,sceneBottom))
  if(!snow&&!rain&&!thunder&&!fog&&(code>=3||coverF>.55f))
   drawRect(Brush.verticalGradient(listOf(Color(0xFF5E7488).copy(alpha=.22f+.34f*coverF),Color.Transparent),0f,sceneBottom*.62f),size=androidx.compose.ui.geometry.Size(W,sceneBottom*.62f))
  // Visible sun disc by real time of day (Prem: no sun even daytime).
  // Drawn before clouds so cloud cover covers it when cloudy.
  if(isDayTime&&sunProg in 0f..1f){
   val sunX=W*(.14f+.72f*sunProgA.coerceIn(0f,1f))
   val sunY=sceneBottom*(.44f-.30f*elev.coerceIn(0f,1f))
   val clearF=when{rain||thunder||snow||fog->.05f;code==0->1f;code==1->.8f;code==2->.5f;else->.14f}
   val cloudF=(1f-cloudCover.coerceIn(0,100)/130f).coerceIn(.08f,1f)
   val sunA=(clearF*cloudF).coerceIn(0f,1f)
   if(sunA>.03f){
    // Proper glare: wide halo, rotating rays, bright core, and a
    // shimmering reflection column on the lake below the sun.
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE9A8).copy(alpha=.80f*sunA),Color(0xFFFFC95E).copy(alpha=.28f*sunA),Color.Transparent),Offset(sunX,sunY),150.dp.toPx()),150.dp.toPx(),Offset(sunX,sunY))
    for(k in 0..11){
     val a=phase*6.283f*.25f+k*3.14159f/6f
     val r1=34.dp.toPx();val r2=(58f+(k%2)*26f).dp.toPx()
     drawLine(Color(0xFFFFE9A8).copy(alpha=.34f*sunA),Offset(sunX+cos(a)*r1,sunY+sin(a)*r1),Offset(sunX+cos(a)*r2,sunY+sin(a)*r2),3.dp.toPx(),StrokeCap.Round)
    }
    drawCircle(Color(0xFFFFF6D8).copy(alpha=.98f*sunA),27.dp.toPx(),Offset(sunX,sunY))
    drawCircle(Color(0xFFFFD76B).copy(alpha=.65f*sunA),27.dp.toPx(),Offset(sunX,sunY),style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    val lakeTop=sceneBottom*.56f
    for(k in 0..26){
     val yy=lakeTop+(sceneBottom*.24f)*(k/26f)
     val wob=sin(phase*6.283f*3f+k*1.9f)*7.dp.toPx()
     val half=(9f+k*1.15f).dp.toPx()
     drawLine(Color(0xFFFFE9A8).copy(alpha=(.42f-k*.011f)*sunA),Offset(sunX-half+wob,yy),Offset(sunX+half+wob,yy),2.2.dp.toPx(),StrokeCap.Round)
    }
   }
  }
  // Animated drifting clouds over the painted sky
  val cloudCol=mix(Color(0xFF7E97BE),Color(0xFFEAF3FA),Color(0xFFF6C9A8))
  val cloudDark=mix(Color(0xFF46618C),Color(0xFF7FA6C2),Color(0xFF9A7E96))
  // Visible cloud layer: density/alpha follow real cloud cover;
  // overcast/rain/snow/thunder clouds are grey and cover the sky,
  // clear skies keep only a few wisps (sun stays visible).
  val greyCloud=code>=3||rain||thunder||snow||fog
  val cloudCount=when{
   code==0&&coverF<.2f->2
   greyCloud->(10+coverF*22f).toInt()
   else->(3+coverF*14f).toInt()}
  val cloudAlpha=when{greyCloud->.34f+.40f*coverF;code==2->.26f+.22f*coverF;else->.16f}
  for(i in 0 until cloudCount){
   val x=((i*.173f+phase*(.030f+(i%3)*.022f))%1.35f-.15f)*W
   val y=(.05f+(i%7)*.070f)*sceneBottom
   val r=W*(.24f+(i%3)*.07f)
   val base=if(greyCloud)mix(Color(0xFF3E5064),Color(0xFF66798C),Color(0xFF6E5E6E)) else if(i%2==0)cloudCol else cloudDark
   // layered puffs so clouds read as clouds, not one soft oval
   for(k in 0..3){
    val px=x+(k-1.5f)*r*.42f;val py=y+((k%2)*2-1)*r*.07f;val pr=r*(.62f-(k%2)*.14f)
    drawOval(Brush.radialGradient(listOf(base.copy(alpha=cloudAlpha),Color.Transparent),Offset(px,py),pr),topLeft=Offset(px-pr,py-pr*.30f),size=androidx.compose.ui.geometry.Size(pr*2,pr*.60f))
   }
  }
  // Water shimmer sparkle over the painted lake
  for(i in 0..34){
   var hh=(i+1)*374761393+41*668265263;hh=(hh xor (hh ushr 13))*1274126177;hh=hh xor (hh ushr 16)
   val sx=(hh and 0xFFFF)/65535f*W
   val yy=sceneBottom*(.56f+((i*37)%17)/17f*.16f)
   val tw=.4f+.6f*abs(sin(phase*6.283f*2f+i*2.1f))
   drawLine(Color.White.copy(alpha=.16f*tw),Offset(sx,yy),Offset(sx+W*.018f*(1f+tw),yy),1.3f,StrokeCap.Round)
  }
  // Grass/bush sway overlay along the shore, driven by real wind
  val windF=(windKmh/55.0).toFloat().coerceIn(0f,1.4f)
  fun hash2(i:Int,salt:Int):Float{var h=(i+1)*374761393+salt*668265263;h=(h xor (h ushr 13))*1274126177;h=h xor (h ushr 16);return (h and 0xFFFFFF)/16777216f}
  val bladeCols=listOf(Color(0xFF57C49A),Color(0xFF2A9A72),Color(0xFFA8D97E),Color(0xFF1E7A5E))
  for(i in 0..899){
   val xf=hash2(i,71);val depth=hash2(i,72)
   val gy=sceneBottom*(.86f+depth*.135f);val gx=xf*W
   val bh=(3f+depth*depth*13f)*(.55f+hash2(i,73)*.9f)
   val gust=sin(phase*6.283f*(2f+windF*3f)-xf*9f+depth*3f)
   val lean=(windF*9f+gust*(1.5f+windF*5.5f))*(.35f+depth)
   val sway=sin(phase*6.283f*2f+i*.37f)*(.6f+windF*2f)
   drawLine(bladeCols[i%4].copy(alpha=.35f+depth*.45f),Offset(gx,gy),Offset(gx+lean+sway,gy-bh.dp.toPx()),.8f+depth*1.2f,StrokeCap.Round)
  }
  val bushDark=mix(Color(0xFF0E4D3A),Color(0xFF3E7A44),Color(0xFF4E6E3E))
  val bushLite=mix(Color(0xFF2A8A6E),Color(0xFF74B45E),Color(0xFF93A257))
  fun DrawScope.swayBush(cx:Float,baseY:Float,r:Float,seed:Int){
   val sway=sin(phase*6.283f*(1.5f+windF*2.5f)+seed*1.7f)*(1.5f+windF*7f)
   for(k in 0..8){
    val ang=hash2(seed*10+k,91)*6.283f;val dist=hash2(seed*10+k,92)*r*.62f
    val bx=cx+cos(ang)*dist+sway*(.4f+hash2(seed*10+k,93)*.6f)
    val by=baseY-r*.55f+sin(ang)*dist*.55f
    val br=r*(.34f+hash2(seed*10+k,94)*.34f)
    drawCircle(Brush.radialGradient(listOf(bushLite.copy(alpha=.55f),bushDark.copy(alpha=.55f)),Offset(bx-br*.3f,by-br*.35f),br*1.4f),br,Offset(bx,by))
   }
  }
  // Fade scene into deep blue cards area + header readability scrim
  drawRect(Brush.verticalGradient(listOf(Color.Transparent,deepBlue),sceneBottom-40.dp.toPx(),sceneBottom),topLeft=Offset(0f,sceneBottom-40.dp.toPx()),size=androidx.compose.ui.geometry.Size(W,40.dp.toPx()))
  drawRect(Brush.horizontalGradient(listOf(Color(0xFF10263A).copy(alpha=.34f),Color.Transparent),0f,W*.62f),size=androidx.compose.ui.geometry.Size(W,sceneBottom))
  drawRect(Brush.verticalGradient(listOf(Color(0xFF10263A).copy(alpha=.16f+.14f*dayF),Color.Transparent)),size=androidx.compose.ui.geometry.Size(W,sceneBottom))
  drawContext.canvas.restore()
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
 if(snow)for(i in 0 until when(code){71,85->85;75,86->265;else->160}){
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
 if(rain||thunder)for(i in 0 until when(code){51,53,61,80->110;65,82,95,96,99->450;else->240}){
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


@Composable fun BottomTabs(current:Int,go:(Int)->Unit){
  Row(Modifier.widthIn(max=760.dp).fillMaxWidth().navigationBarsPadding().padding(horizontal=12.dp).padding(bottom=8.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF0B3547).copy(alpha=.82f)).border(.5.dp,Color.White.copy(alpha=.18f),RoundedCornerShape(28.dp)).padding(horizontal=6.dp,vertical=6.dp),horizontalArrangement=Arrangement.SpaceBetween){
   listOf(Triple("⌂︎","Dashboard",current==0),Triple("◎︎","Radar",current==1),Triple("▦︎","14 Days",current==2),Triple("⚙︎","Settings",current==3)).forEach{(icon,label,active)->
    Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if(active)Color.White.copy(alpha=.16f) else Color.Transparent).clickable{go(when(label){"Radar"->1;"14 Days"->2;"Settings"->3;else->0})}.padding(vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally){
     Text(icon,color=if(active)Color.White else Color.White.copy(alpha=.72f),fontSize=23.sp,lineHeight=25.sp)
     Text(label,color=if(active)Color.White else Color.White.copy(alpha=.72f),fontSize=12.sp,fontFamily=FontFamily.SansSerif,maxLines=1,softWrap=false)
     if(active)Box(Modifier.padding(top=3.dp).width(34.dp).height(4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha=.55f)))
    }
   }
  }
}
/** Pages open on top of the dashboard currently showing them. */
var openPages by mutableIntStateOf(0)
// A page drawn inside the main window. Separate dialog windows are shifted down
// by the status bar on some phones, which pushed the bottom tabs off screen.
@Composable fun FullScreen(onClose:()->Unit,content:@Composable ()->Unit){
 androidx.activity.compose.BackHandler(onBack=onClose)
 DisposableEffect(Unit){openPages++;onDispose{openPages--}}
 // The empty pointerInput keeps touches from reaching the dashboard below.
 Box(Modifier.fillMaxSize().pointerInput(Unit){}){content()}
}
@Composable fun TabPage(tab:Int,go:(Int)->Unit,close:()->Unit,content:@Composable ()->Unit){
 FullScreen(close){
  Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF164E6E),Color(0xFF0B3547)))).windowInsetsPadding(WindowInsets.safeDrawing),horizontalAlignment=Alignment.CenterHorizontally){
   val fade=remember{Animatable(0.65f)}
   LaunchedEffect(Unit){fade.animateTo(1f,tween(145))}
   Box(Modifier.fillMaxWidth().weight(1f).graphicsLayer{alpha=fade.value}){content()}
   BottomTabs(tab,go)
  }
 }
}
