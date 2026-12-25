package com.skyglass.weather
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.*

@Composable fun FourteenDaysDialog(city:String,d:JSONObject,airIn:JSONObject?,todayIdx:Int,imperial:Boolean,lat:Double=0.0,lon:Double=0.0,scroll:ScrollState,go:(Int)->Unit,onDay:(Int)->Unit,onClose:()->Unit){
 val cache=Data.prefs(androidx.compose.ui.platform.LocalContext.current)
 val saved=Data.store(androidx.compose.ui.platform.LocalContext.current)
 val airKey="aqLast:$lat:$lon"
 val savedAir=remember(lat,lon){runCatching{JSONObject(saved.getString("air_cache_$lat,$lon","")!!)}.getOrNull()}
 val freshSaved=System.currentTimeMillis()-saved.getLong("air_cache_time_$lat,$lon",0L) in 0L..1799999L
 var air by remember(lat,lon){mutableStateOf(airIn?:savedAir?.takeIf{freshSaved})}
 LaunchedEffect(airIn){if(airIn!=null)air=airIn}
 val cachedAir=remember(lat,lon){runCatching{JSONObject(cache.getString(airKey,"")?:"")}.getOrNull()}
 LaunchedEffect(air){air?.optJSONObject("current")?.let{if(it.optDouble("us_aqi").isFinite()&&it.optString("time").isNotBlank())cache.edit().putString(airKey,it.toString()).apply()}}
 var aqiFailed by remember{mutableStateOf(false)}
 var aqiRetry by remember{mutableStateOf(0)}
 LaunchedEffect(city,lat,lon,airIn,aqiRetry){
  val have=air?.optJSONObject("current")?.optDouble("us_aqi",Double.NaN)?.takeIf{!it.isNaN()}
  if(have==null&&aqiRetry==0&&cachedAir!=null&&System.currentTimeMillis()-cache.getLong("aqTime:$lat:$lon",0L) in 0L..1799999L){
   air=JSONObject().put("current",cachedAir)
   return@LaunchedEffect
  }
  if(have==null){
   aqiFailed=false
   // Timeout + light retry: never spin on Loading forever.
   var a=try{withTimeoutOrNull(9000){withContext(Dispatchers.IO){Data.airQualityLight(Place(city,lat,lon))}}}catch(e:Exception){null}
   if(a?.optJSONObject("current")?.optDouble("us_aqi",Double.NaN)?.isNaN()!=false)
     a=try{withTimeoutOrNull(9000){withContext(Dispatchers.IO){Data.airQuality(Place(city,lat,lon))}}}catch(e:Exception){null}
   if(a!=null&&a.optJSONObject("current")?.optDouble("us_aqi",Double.NaN)?.isNaN()==false){
     air=a
     cache.edit().putString("aqLast:$lat:$lon",a.optJSONObject("current").toString()).putLong("aqTime:$lat:$lon",System.currentTimeMillis()).apply()
   } else aqiFailed=true
  }
 }
 var airOpen by remember{mutableStateOf(false)}
 TabPage(2,go,onClose){
  val idx=(todayIdx until minOf(todayIdx+14,d.optJSONArray("time")?.length()?:todayIdx)).toList()
  val highs=idx.map{d.num("temperature_2m_max",it)}; val lows=idx.map{d.num("temperature_2m_min",it)}
  val precip=idx.map{d.dbl("precipitation_sum",it)}
  val rain=idx.map{d.dbl("rain_sum",it)}
  val snow=idx.map{d.dbl("snowfall_sum",it)}
  val mn=(lows.minOrNull()?:0); val mx=(highs.maxOrNull()?:0); val avg=if(idx.isEmpty())0 else ((highs.sum()+lows.sum())/(2.0*idx.size)).roundToInt()
  val aqi=air?.optJSONObject("current")?.optDouble("us_aqi",Double.NaN)?.takeIf{!it.isNaN()}
  val pm25=air?.optJSONObject("current")?.optDouble("pm2_5",Double.NaN)?.takeIf{!it.isNaN()}
  val pm10=air?.optJSONObject("current")?.optDouble("pm10",Double.NaN)?.takeIf{!it.isNaN()}
  Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF164E6E),Color(0xFF0B3547)))).systemBarsPadding().verticalScroll(scroll).padding(16.dp)){
   Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
    Column(Modifier.weight(1f)){Text("${idx.size} Days",color=Color.White,fontSize=30.sp,fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif)
     Row(verticalAlignment=Alignment.CenterVertically){if(isGpsPlace(city)){PinIcon(18);Spacer(Modifier.width(6.dp))};Text(displayCity(city),color=Color.White.copy(alpha=.85f),fontSize=16.sp,fontFamily=FontFamily.SansSerif)}}
   }
   Spacer(Modifier.height(14.dp))
   // Temperature curve card
   Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha=.14f)).border(.5.dp,Color.White.copy(alpha=.18f),RoundedCornerShape(24.dp)).padding(16.dp)){
    if(idx.size<14)Text("This forecast model looks ${idx.size} days ahead.",color=Color.White.copy(alpha=.75f),fontSize=13.sp,modifier=Modifier.padding(bottom=6.dp))
    Text("TEMPERATURE · ${idx.size} DAYS",color=Color.White.copy(alpha=.75f),fontSize=13.sp,fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
     Stat("Range","$mn° – $mx°"); Stat("Average","$avg°"); Stat("Total precip",Units.precipMm(precip.sum(),imperial))
    }
    if(snow.sum()>0.05) Text("Snow total ${Units.snowCm(snow.sum(),imperial)}",color=Color(0xFFBFE6FF),fontSize=14.sp,fontFamily=FontFamily.SansSerif)
    Spacer(Modifier.height(10.dp))
    Canvas(Modifier.fillMaxWidth().height(150.dp)){
     if(idx.size>1){
      val range=(mx-mn).coerceAtLeast(1).toFloat(); val pad=18.dp.toPx()
      fun pt(i:Int,v:Int)=Offset(pad+(size.width-2*pad)*i/(idx.size-1),size.height-pad-(size.height-2*pad)*(v-mn)/range)
      for(g in 0..3){val y=pad+(size.height-2*pad)*g/3;drawLine(Color.White.copy(alpha=.14f),Offset(pad,y),Offset(size.width-pad,y),1.dp.toPx())}
      val hp=highs.mapIndexed{i,v->pt(i,v)}; val lp=lows.mapIndexed{i,v->pt(i,v)}
      val area=Path().apply{moveTo(hp[0].x,hp[0].y);hp.drop(1).forEach{lineTo(it.x,it.y)};lp.reversed().forEach{lineTo(it.x,it.y)};close()}
      drawPath(area,Brush.verticalGradient(listOf(Color(0xFFFFC46B).copy(alpha=.35f),Color(0xFF5AC8FA).copy(alpha=.25f))))
      fun curve(pts:List<Offset>,col:Color){val p=Path().apply{moveTo(pts[0].x,pts[0].y);for(i in 1 until pts.size){val prev=pts[i-1];val cur=pts[i];val cx=(prev.x+cur.x)/2;cubicTo(cx,prev.y,cx,cur.y,cur.x,cur.y)}};drawPath(p,col,style=Stroke(3.dp.toPx(),cap=StrokeCap.Round));pts.forEach{drawCircle(Color.White,3.5.dp.toPx(),it);drawCircle(col,2.2.dp.toPx(),it)}}
      curve(hp,Color(0xFFFFC46B)); curve(lp,Color(0xFF5AC8FA))
     }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
     idx.forEachIndexed{k,i->val date=d.optJSONArray("time")?.optString(i);Text(runCatching{LocalDate.parse(date?:"").let{it.dayOfWeek.getDisplayName(TextStyle.NARROW,Locale.ENGLISH)+"\n"+it.dayOfMonth}}.getOrDefault("·"),color=Color.White.copy(alpha=.7f),fontSize=11.sp,fontFamily=FontFamily.SansSerif)}
    }
    Row(Modifier.padding(top=6.dp)){Text("● High",color=Color(0xFFFFC46B),fontSize=13.sp,fontFamily=FontFamily.SansSerif);Spacer(Modifier.width(16.dp));Text("● Low",color=Color(0xFF5AC8FA),fontSize=13.sp,fontFamily=FontFamily.SansSerif)}
   }
   Spacer(Modifier.height(14.dp))
   Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha=.14f)).border(.5.dp,Color.White.copy(alpha=.18f),RoundedCornerShape(24.dp)).clickable{airOpen=true}.padding(16.dp)){
    Row{Text("AIR QUALITY",Modifier.weight(1f),color=Color.White.copy(alpha=.75f),fontSize=13.sp,fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif);Text("Details ›",color=Color.White.copy(alpha=.85f),fontSize=13.sp,fontFamily=FontFamily.SansSerif)}
    if(aqi==null&&cachedAir!=null)Text("Last saved AQI "+cachedAir.optInt("us_aqi")+" · "+cachedAir.optString("time").replace("T"," "),color=Color.White)
    if(aqi!=null){
     air?.optJSONObject("current")?.optString("time")?.takeIf{it.isNotBlank()}?.let{Text(it.replace("T"," "),color=Color.White)}
     Row(verticalAlignment=Alignment.CenterVertically){Text("${aqi.roundToInt()}",color=Color.White,fontSize=42.sp,fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif)
      Spacer(Modifier.width(12.dp));Text("AQI · "+Data.aqiLabel(aqi),color=Color.White,fontSize=17.sp,fontWeight=FontWeight.SemiBold,fontFamily=FontFamily.SansSerif)}
     Spacer(Modifier.height(8.dp))
     Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Color(0xFF75DCA3),Color(0xFFF4D96B),Color(0xFFFF7D8E),Color(0xFFB76BDE))))){
      val f=(aqi/300.0).coerceIn(0.0,1.0).toFloat()
      Canvas(Modifier.fillMaxSize()){drawCircle(Color.White,6.dp.toPx(),Offset((size.width*f).coerceIn(6.dp.toPx(),size.width-6.dp.toPx()),size.height/2))}
     }
     if(pm25!=null||pm10!=null) Text(listOfNotNull(pm25?.let{"PM2.5 ${it.roundToInt()}"},pm10?.let{"PM10 ${it.roundToInt()}"}).joinToString(" · ")+" µg/m³",color=Color.White.copy(alpha=.8f),fontSize=14.sp,fontFamily=FontFamily.SansSerif,modifier=Modifier.padding(top=8.dp))
    } else if(aqiFailed) Text("Air quality unavailable · tap to retry",color=Color.White.copy(alpha=.85f),fontSize=16.sp,fontFamily=FontFamily.SansSerif,modifier=Modifier.clickable{aqiRetry++}.padding(vertical=6.dp))
    else if(cachedAir==null) Text("Loading air quality…",color=Color.White.copy(alpha=.8f),fontSize=16.sp,fontFamily=FontFamily.SansSerif)
   }
   Spacer(Modifier.height(14.dp))
   // 14-day list
   Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha=.14f)).border(.5.dp,Color.White.copy(alpha=.18f),RoundedCornerShape(24.dp)).padding(horizontal=16.dp,vertical=8.dp)){
    idx.forEachIndexed{k,i->
     val date=d.optJSONArray("time")?.optString(i)
     val label=if(k==0)"Today" else runCatching{LocalDate.parse(date?:"").let{it.dayOfWeek.getDisplayName(TextStyle.SHORT,Locale.ENGLISH)+" "+it.dayOfMonth}}.getOrDefault("—")
     Row(Modifier.fillMaxWidth().clickable{onDay(i)}.padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically){
      Text(label,Modifier.width(72.dp),color=Color.White,fontSize=16.sp,fontWeight=if(k==0)FontWeight.Bold else FontWeight.Normal,fontFamily=FontFamily.SansSerif)
      Box(Modifier.width(34.dp)){WxIcon(Data.symbol(d.num("weather_code",i)),22)}
      Column(Modifier.weight(1f)){
       Text(d.shown("precipitation_probability_max",i,"%"),color=Color(0xFF7FC4FF),fontSize=15.sp,fontFamily=FontFamily.SansSerif)
       Text(when{snow[k]>0.05&&rain[k]>0.05->Units.precipMm(rain[k],imperial)+" · "+Units.snowCm(snow[k],imperial);snow[k]>0.05->Units.snowCm(snow[k],imperial);else->Units.precipMm(rain[k],imperial)},color=Color.White.copy(alpha=.75f),fontSize=13.sp,fontFamily=FontFamily.SansSerif)
      }
      Text("${highs[k]}°",color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif)
      Text("  /  ${lows[k]}°",color=Color.White.copy(alpha=.7f),fontSize=17.sp,fontFamily=FontFamily.SansSerif)
     }
     if(k<idx.size-1) HorizontalDivider(color=Color.White.copy(alpha=.14f))
    }
   }
   Spacer(Modifier.height(28.dp))
  }
 }
 if(airOpen)AirQualityPage(Place(city,lat,lon),air){airOpen=false}
}
@Composable private fun Stat(label:String,value:String){Column{Text(label,color=Color.White.copy(alpha=.7f),fontSize=13.sp,fontFamily=FontFamily.SansSerif);Text(value,color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif)}
}
