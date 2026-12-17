package com.skyglass.weather
import android.Manifest
import android.os.Bundle
import android.location.LocationManager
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.*
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.*

class MainActivity:ComponentActivity(){
 private var gps by mutableStateOf<Place?>(null)
 private var gpsMessage by mutableStateOf("")
 private val permission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){ if(it.values.any{v->v}) locate() else gpsMessage="Location permission denied" }
 private fun locate(){ try { val lm=getSystemService(Context.LOCATION_SERVICE) as LocationManager; val providers=lm.getProviders(true); val last=providers.mapNotNull{runCatching{lm.getLastKnownLocation(it)}.getOrNull()}.maxByOrNull{it.time}; if(last!=null) gps=Place("My Location",last.latitude,last.longitude); else if(android.os.Build.VERSION.SDK_INT>=30){ val provider=providers.firstOrNull{it==LocationManager.NETWORK_PROVIDER} ?: providers.firstOrNull{it==LocationManager.GPS_PROVIDER}; if(provider!=null) lm.getCurrentLocation(provider,null,mainExecutor){ l->if(l!=null) gps=Place("My Location",l.latitude,l.longitude) else gpsMessage="Location unavailable" } else gpsMessage="Enable location services" } else gpsMessage="No recent location; search for your city" }catch(e:Exception){gpsMessage="Location unavailable"} }
 private fun requestGps(){ if(checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED) locate() else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)) }
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState); window.statusBarColor=android.graphics.Color.TRANSPARENT; setContent{ MaterialTheme(colorScheme=darkColorScheme()){ Screen() } } }
 @Composable fun Screen(){
 var place by remember{mutableStateOf(Data.place(this))}; var data by remember{mutableStateOf(runCatching{JSONObject(Data.prefs(this).getString("cache","")!!)}.getOrNull())}; var error by remember{mutableStateOf("")}; var refresh by remember{mutableIntStateOf(0)}; var search by remember{mutableStateOf(false)}; var query by remember{mutableStateOf("")}; var results by remember{mutableStateOf(emptyList<Place>())}; var saved by remember{mutableStateOf(Data.prefs(this).getString("cities_ordered",null)?.split("\n")?.filter{it.isNotBlank()} ?: Data.prefs(this).getStringSet("cities",emptySet())!!.toList().sorted())}; var searchError by remember{mutableStateOf("")}; var air by remember{mutableStateOf<JSONObject?>(null)}; var showRadar by remember{mutableStateOf(false)}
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
       data=null; Data.save(this@MainActivity,target); place=target
     }
   }
 }
 LaunchedEffect(place.lat,place.lon,cityList.size) {
   val target=cityList.indexOfFirst{it.lat==place.lat && it.lon==place.lon}
   if(target>=0 && target!=pagerState.currentPage) pagerState.scrollToPage(target)
 }
 fun choose(p:Place){
   val entry="${p.name}|${p.lat}|${p.lon}"
   if(saved.none { it.split("|").let { a -> a.size==3 && a[1]==p.lat.toString() && a[2]==p.lon.toString() } }){
     saved=(saved+entry).distinct()
     Data.prefs(this@MainActivity).edit().putString("cities_ordered",saved.joinToString("\n")).apply()
   }
   if(p!=place){data=null; Data.save(this,p); place=p}
   search=false
 }
 LaunchedEffect(gps){gps?.let{choose(it)}}
 LaunchedEffect(place,refresh){error=""; try{val j=withContext(Dispatchers.IO){Data.forecast(place)}; data=j; Data.prefs(this@MainActivity).edit().putString("cache",j.toString()).apply(); WeatherWidget.schedule(this@MainActivity); WeatherWidget.renderAll(this@MainActivity)}catch(e:CancellationException){throw e}catch(e:Exception){error="Could not refresh. Check your connection."}}
 LaunchedEffect(place,refresh){air=runCatching{withContext(Dispatchers.IO){Data.airQuality(place)}}.getOrNull()}
 LaunchedEffect(query){results=emptyList();searchError=""; if(query.length>=2){delay(450);try{results=withContext(Dispatchers.IO){Data.search(query)}}catch(e:CancellationException){throw e}catch(e:Exception){searchError="Search unavailable"}}}
 val c=data?.optJSONObject("current"); val d=data?.optJSONObject("daily"); val h=data?.optJSONObject("hourly"); val code=c?.optInt("weather_code",-1)?:-1; val day=c?.optInt("is_day",1)==1
 Box(Modifier.fillMaxSize()){Sky(code,day);
 HorizontalPager(state=pagerState,modifier=Modifier.fillMaxSize(),key={ i -> cityList[i].let { "${it.lat},${it.lon}" } }) { page ->
 if(page != pagerState.currentPage) {
   Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){ Text(cityList[page].name,color=Color.White,fontSize=30.sp) }
 } else {
  CompositionLocalProvider(LocalContentColor provides Color.White) { Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal=16.dp),horizontalAlignment=Alignment.CenterHorizontally){
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){TextButton(onClick={search=true}){Text("☷",color=Color.White,fontSize=25.sp)};TextButton(onClick={refresh++}){Text("↻",color=Color.White,fontSize=25.sp)}}
 Spacer(Modifier.height(45.dp));Text(place.name.substringBefore(","),fontSize=33.sp,fontWeight=FontWeight.Medium); Text(c?.let{"${it.optDouble("temperature_2m").roundToInt()}°"}?:"—",fontSize=96.sp,fontWeight=FontWeight.Thin,lineHeight=105.sp); Text(Data.condition(code),fontSize=22.sp,fontWeight=FontWeight.Medium); if(d!=null) Text("H: ${d.num("temperature_2m_max",0)}°   L: ${d.num("temperature_2m_min",0)}°",fontSize=19.sp)
 if(error.isNotEmpty()) Text(error,color=Color(0xFFFFD5A0)); if(data==null&&error.isEmpty()) CircularProgressIndicator(Modifier.padding(24.dp)); if(gpsMessage.isNotEmpty()) Text(gpsMessage)
 Spacer(Modifier.height(42.dp))
 if(h!=null&&c!=null){val times=h.optJSONArray("time"); val now=c.optString("time").take(13); val start=(0 until (times?.length()?:0)).firstOrNull{times!!.optString(it).take(13)==now}?:0; Glass("CONDITIONS   ·   TEMPERATURE (°C)"){Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(22.dp)){for(i in start until min(start+24,times?.length()?:0)){Column(horizontalAlignment=Alignment.CenterHorizontally){Text(if(i==start)"Now" else times!!.optString(i).takeLast(5));Text(Data.symbol(h.num("weather_code",i)),fontSize=28.sp);Text("${h.num("precipitation_probability",i)}%",color=Color(0xFF9DDFFF),fontSize=12.sp);Text("${h.num("temperature_2m",i)}°",fontSize=20.sp)}}}}}
 if(d!=null){Glass("10-DAY FORECAST"){val lows=(0..9).map{d.num("temperature_2m_min",it)};val highs=(0..9).map{d.num("temperature_2m_max",it)};val low=lows.min();val range=(highs.max()-low).coerceAtLeast(1);for(i in 0..9){val date=d.optJSONArray("time")?.optString(i);Row(Modifier.fillMaxWidth().padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically){Text(if(i==0)"Today" else runCatching{LocalDate.parse(date ?: "").dayOfWeek.getDisplayName(TextStyle.SHORT,Locale.ENGLISH)}.getOrDefault("—"),Modifier.width(62.dp));Text(Data.symbol(d.num("weather_code",i)),Modifier.width(35.dp),fontSize=23.sp);Text("${lows[i]}°",Modifier.width(40.dp),color=Color.White.copy(alpha=.65f));Canvas(Modifier.weight(1f).height(6.dp)){drawLine(Color.Black.copy(alpha=.25f),Offset(0f,3f),Offset(size.width,3f),6.dp.toPx(),StrokeCap.Round);drawLine(Brush.horizontalGradient(listOf(Color(0xFF7DDCFF),Color(0xFFFFD16B))),Offset(size.width*(lows[i]-low)/range,3f),Offset(size.width*(highs[i]-low)/range,3f),6.dp.toPx(),StrokeCap.Round)};Text("${highs[i]}°",Modifier.padding(start=10.dp).width(40.dp))};if(i<9) HorizontalDivider(color=Color.White.copy(alpha=.15f))}}}
 if(c!=null){
  Glass("PRECIPITATION MAP") { Text("Forecast precipitation near ${place.name.substringBefore(",")}",fontSize=14.sp,color=Color.White.copy(alpha=.82f)); Spacer(Modifier.height(8.dp)); PrecipitationMap(place.lat,place.lon){showRadar=true}; Text("Observed radar · Tap Expand for timeline and full-screen map · v3.7.2",fontSize=12.sp,color=Color.White.copy(alpha=.8f)) }
  val aqi=air?.optJSONObject("current")?.optDouble("us_aqi",Double.NaN)
  Glass("AIR QUALITY") {if(aqi!=null&&!aqi.isNaN()){Text("${aqi.roundToInt()}",fontSize=36.sp);Text(when{aqi<=50->"Good";aqi<=100->"Moderate";aqi<=150->"Unhealthy for sensitive groups";else->"Unhealthy"},fontSize=19.sp,fontWeight=FontWeight.SemiBold);Spacer(Modifier.height(8.dp));Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(5.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF75DCA3),Color(0xFFF4D96B),Color(0xFFFF7D8E),Color(0xFFB76BDE)))))}else Text("Air quality currently unavailable")}
  Glass("WIND") {Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Wind      ${c.optDouble("wind_speed_10m").roundToInt()} km/h",fontSize=17.sp);HorizontalDivider(color=Color.White.copy(alpha=.15f));Text("Gusts     ${c.optDouble("wind_gusts_10m").roundToInt()} km/h",fontSize=17.sp);HorizontalDivider(color=Color.White.copy(alpha=.15f));Text("Direction   ${c.optDouble("wind_direction_10m").roundToInt()}°",fontSize=17.sp)};WindCompass(c.optDouble("wind_direction_10m").toFloat())}}
  Glass("MOON PHASE") { MoonCard() }
 }
 if(c!=null&&d!=null){val idx=(0 until (h?.optJSONArray("time")?.length()?:0)).firstOrNull{h!!.optJSONArray("time").optString(it).take(13)==c.optString("time").take(13)}?:0; val cards=listOf("FEELS LIKE" to "${c.optDouble("apparent_temperature").roundToInt()}°","HUMIDITY" to "${c.optInt("relative_humidity_2m")}%","WIND" to "${c.optInt("wind_speed_10m")} km/h\nGusts ${c.optInt("wind_gusts_10m")} km/h · ${c.optInt("wind_direction_10m")}°","UV INDEX" to "${h?.num("uv_index",idx)?:0}\nDaily max ${d.num("uv_index_max",0)}","SUNRISE" to (d.optJSONArray("sunrise")?.optString(0)?.takeLast(5)?:"—"),"SUNSET" to (d.optJSONArray("sunset")?.optString(0)?.takeLast(5)?:"—"),"PRECIPITATION" to "${d.optJSONArray("precipitation_sum")?.optDouble(0)} mm today","VISIBILITY" to "${(h?.num("visibility",idx)?:0)/1000.0} km","PRESSURE" to "${c.optInt("surface_pressure")} hPa","CLOUD COVER" to "${c.optInt("cloud_cover")}%","DEW POINT" to "${h?.num("dew_point_2m",idx)?:0}°","RAIN CHANCE" to "${d.num("precipitation_probability_max",0)}% today"); for(pair in cards.chunked(2)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){for(item in pair){Box(Modifier.weight(1f)){Glass(item.first){Text(item.second,fontSize=22.sp,modifier=Modifier.heightIn(min=65.dp))}}}}}}
 Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
   TextButton(onClick={search=true}) { Text("☷  Cities",color=Color.White) }
   Row(horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically){
     cityList.forEach { city ->
       Box(Modifier.size(if(city.lat==place.lat && city.lon==place.lon) 9.dp else 6.dp)
         .clip(RoundedCornerShape(50))
         .background(Color.White.copy(alpha=if(city.lat==place.lat && city.lon==place.lon) 1f else .35f))
         .clickable { choose(city) })
     }
   }
   TextButton(onClick={search=true}) { Text("＋",fontSize=25.sp,color=Color.White) }
 }
 Text("Swipe left or right to change city",color=Color.White.copy(alpha=.7f),fontSize=12.sp)
 Text("Weather data: Open-Meteo · Model forecasts",fontSize=12.sp,color=Color.White.copy(alpha=.7f),modifier=Modifier.padding(12.dp))
 } } } }
 if(showRadar) androidx.compose.ui.window.Dialog(onDismissRequest={showRadar=false},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){ Column(Modifier.fillMaxSize().background(Color(0xFF11162E)).systemBarsPadding()){Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically){Text("Precipitation radar",Modifier.weight(1f),color=Color.White,fontSize=21.sp);TextButton(onClick={showRadar=false}){Text("Done")}};RadarWebView(place.lat,place.lon,Modifier.fillMaxSize())} }
 if(search) AlertDialog(onDismissRequest={search=false},title={Text("Weather locations")},text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState())){OutlinedTextField(query,{query=it},label={Text("Search city")},singleLine=true);TextButton(onClick={requestGps();search=false}){Text("Use my location")};TextButton(onClick={val s="${place.name}|${place.lat}|${place.lon}";saved=(saved+s).distinct();Data.prefs(this@MainActivity).edit().putString("cities_ordered",saved.joinToString("\n")).apply()}){Text("Save current city")};Text(searchError);for(p in results){TextButton(onClick={choose(p)}){Text(p.name)}};for(s in saved){val a=s.split("|");if(a.size==3)Row(verticalAlignment=Alignment.CenterVertically){TextButton(onClick={choose(Place(a[0],a[1].toDouble(),a[2].toDouble()))},modifier=Modifier.weight(1f)){Text(a[0])};TextButton(onClick={saved=saved-s;Data.prefs(this@MainActivity).edit().putString("cities_ordered",saved.joinToString("\n")).apply()}){Text("Remove")}}}}},confirmButton={TextButton(onClick={search=false}){Text("Done")}})
 }
}
}
fun JSONObject.num(key:String,i:Int)=optJSONArray(key)?.optDouble(i,0.0)?.roundToInt()?:0
@Composable fun Glass(title:String,content:@Composable ColumnScope.()->Unit){Column(Modifier.fillMaxWidth().padding(bottom=10.dp).background(Color(0xFF8C52C2).copy(alpha=.26f),RoundedCornerShape(18.dp)).border(1.dp,Color.White.copy(alpha=.10f),RoundedCornerShape(18.dp)).padding(15.dp)){Text(title,fontSize=12.sp,fontWeight=FontWeight.Medium,color=Color.White.copy(alpha=.7f));Spacer(Modifier.height(10.dp));content()}}
@Composable fun PrecipitationMap(lat:Double,lon:Double,onOpen:()->Unit){
 Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(14.dp))){
   RadarWebView(lat,lon,Modifier.fillMaxSize(),preview=true)
   // Dedicated action opens the larger interactive view without stealing map gestures.
   TextButton(onClick=onOpen,modifier=Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color(0xDD183A66),RoundedCornerShape(9.dp))){Text("Expand ↗",color=Color.White)}
 }
}
@Composable fun MoonCard(){
 val date=java.time.LocalDate.now(); val knownNew=java.time.LocalDate.of(2000,1,6); val days=java.time.temporal.ChronoUnit.DAYS.between(knownNew,date).toDouble();val age=((days%29.530588853)+29.530588853)%29.530588853; val illumination=((1-kotlin.math.cos(2*Math.PI*age/29.530588853))/2*100).roundToInt(); val name=when{age<1.85->"New Moon";age<5.54->"Waxing Crescent";age<9.23->"First Quarter";age<12.92->"Waxing Gibbous";age<16.61->"Full Moon";age<20.30->"Waning Gibbous";age<23.99->"Last Quarter";else->"Waning Crescent"}
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(name,fontSize=23.sp);Text("Approx. $illumination% illuminated",fontSize=15.sp);Text("Next full moon in ~${((14.765-age+29.530588853)%29.530588853).roundToInt()} days",fontSize=13.sp,color=Color.White.copy(alpha=.7f))};Text(if(age<14.76)"◐" else "◑",fontSize=60.sp,color=Color.White)}
 Text("Astronomical estimate; moonrise requires a separate data source.",fontSize=11.sp,color=Color.White.copy(alpha=.65f))
}
@Composable fun WindCompass(direction:Float){Canvas(Modifier.size(112.dp)){val center=Offset(size.width/2,size.height/2);drawCircle(Color.White.copy(alpha=.09f),size.minDimension*.47f);drawCircle(Color.White.copy(alpha=.45f),size.minDimension*.44f,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()));for(i in 0..35){val a=i*Math.PI/18;val r=size.minDimension*.41f;val outer=size.minDimension*.46f;drawLine(Color.White.copy(alpha=.35f),Offset(center.x+(r*cos(a)).toFloat(),center.y+(r*sin(a)).toFloat()),Offset(center.x+(outer*cos(a)).toFloat(),center.y+(outer*sin(a)).toFloat()),1f)};val rad=(direction-90)*Math.PI/180;drawLine(Color.White,center,Offset(center.x+(size.minDimension*.35*cos(rad)).toFloat(),center.y+(size.minDimension*.35*sin(rad)).toFloat()),5.dp.toPx(),StrokeCap.Round)} }
@Composable fun Sky(code:Int,day:Boolean){
 val phase by rememberInfiniteTransition(label="sky").animateFloat(0f,1f,infiniteRepeatable(tween(16000,easing=LinearEasing)),label="motion")
 val rain=code in 51..67||code in 80..82||code in 95..99;val snow=code in 71..77||code in 85..86
 Canvas(Modifier.fillMaxSize()){
  val colors=if(!day)listOf(Color(0xFF111B4D),Color(0xFF413C91),Color(0xFF8C4B9D)) else if(rain||snow)listOf(Color(0xFF263D70),Color(0xFF6B5EA8),Color(0xFFC56D9C)) else listOf(Color(0xFF273C88),Color(0xFF6654B9),Color(0xFFBA6BC0),Color(0xFFDC7EAB))
  drawRect(Brush.verticalGradient(colors))
  for(i in 0..22){val x=((i*.173f+phase*.08f)%1.35f-.15f)*size.width;val y=(.03f+(i%7)*.045f)*size.height;val r=size.width*(.20f+(i%3)*.065f);drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha=if(day).14f else .10f),Color.Transparent),Offset(x,y),r),topLeft=Offset(x-r,y-r*.25f),size=androidx.compose.ui.geometry.Size(r*2,r*.5f))}
  if(rain||snow)for(i in 0..130){val x=((i*.618033f+phase*.15f)%1f)*size.width;val y=((i*.371f+phase*(if(snow)1 else 5))%1f)*size.height;if(snow)drawCircle(Color.White.copy(alpha=.65f),2f+(i%4),Offset(x,y)) else drawLine(Color(0xFFDBE9FF).copy(alpha=.45f),Offset(x,y),Offset(x-8,y+32),1.5f)}
 }
}
