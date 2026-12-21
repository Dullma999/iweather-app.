package com.skyglass.weather
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class CityWx(val temp:Int,val code:Int,val day:Boolean,val hi:Int,val lo:Int,val time:String,val chance:Int=0,val cloud:Int=50,val sunrise:String="",val sunset:String="",val zone:String="")

// One multi-location Open-Meteo request for every saved city (real data).
fun fetchCityWx(places:List<Place>,imperial:Boolean):Map<String,CityWx>{
 if(places.isEmpty()) return emptyMap()
 val lats=places.joinToString(","){it.lat.toString()}
 val lons=places.joinToString(","){it.lon.toString()}
 val url="https://api.open-meteo.com/v1/forecast?latitude=$lats&longitude=$lons&timezone=auto"+
  (if(imperial)"&temperature_unit=fahrenheit" else "")+
  "&forecast_days=1&current=temperature_2m,weather_code,is_day,cloud_cover&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset"
 val arr=Data.getArray(url)
 val out=mutableMapOf<String,CityWx>()
 for(i in 0 until minOf(arr.length(),places.size)){
  val j=arr.optJSONObject(i)?:continue
  val c=j.optJSONObject("current")?:continue
  val d=j.optJSONObject("daily")
  out["${places[i].lat},${places[i].lon}"]=CityWx(
   c.optDouble("temperature_2m").roundToInt(),c.optInt("weather_code",3),
   c.optInt("is_day",1)==1,
   d?.optJSONArray("temperature_2m_max")?.optDouble(0)?.roundToInt()?:0,
   d?.optJSONArray("temperature_2m_min")?.optDouble(0)?.roundToInt()?:0,
   c.optString("time"),d?.optJSONArray("precipitation_probability_max")?.optDouble(0)?.roundToInt()?:0,c.optInt("cloud_cover",50),d?.optJSONArray("sunrise")?.optString(0)?:"",d?.optJSONArray("sunset")?.optString(0)?:"",j.optString("timezone"))
 }
 return out
}

// Seed location cards instantly from the persistent full cache
// (exact/legacy/nearest within 25 km) so GPS never shows Loading/—.
fun cityWxFromCache(ctx:android.content.Context,places:List<Place>):Map<String,CityWx>{
 val out=mutableMapOf<String,CityWx>()
 for(pl in places){
  val j=Data.cached(ctx,pl)?:continue
  val c=j.optJSONObject("current")?:continue
  val d=j.optJSONObject("daily")
  // daily arrays start yesterday (past_days=1): today is index 1 if present
  val di=if((d?.optJSONArray("time")?.length()?:0)>1)1 else 0
  out["${pl.lat},${pl.lon}"]=CityWx(
   c.optDouble("temperature_2m").roundToInt(),c.optInt("weather_code",3),
   c.optInt("is_day",1)==1,
   d?.optJSONArray("temperature_2m_max")?.optDouble(di)?.roundToInt()?:0,
   d?.optJSONArray("temperature_2m_min")?.optDouble(di)?.roundToInt()?:0,
   c.optString("time"),d?.optJSONArray("precipitation_probability_max")?.optDouble(di)?.roundToInt()?:0,
   c.optInt("cloud_cover",50),d?.optJSONArray("sunrise")?.optString(di)?:"",d?.optJSONArray("sunset")?.optString(di)?:"",j.optString("timezone"))
 }
 return out
}

fun fmtCityTime(iso:String):String{
 return try{
  val t=LocalDateTime.parse(iso)
  t.format(DateTimeFormatter.ofPattern("h:mm a",Locale.ENGLISH))
 }catch(e:Exception){
  LocalDateTime.now().format(DateTimeFormatter.ofPattern("h:mm a",Locale.ENGLISH))
 }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun LocationsScreen(
 saved:List<String>,place:Place,imperial:Boolean,
 onClose:()->Unit,onChoose:(Place,Boolean)->Unit,
 onSavedChange:(List<String>)->Unit,onUseLocation:()->Unit,startSearch:Boolean=false,gpsPlace:Place?=null
){
 var searchMode by remember{mutableStateOf(startSearch)}
 val searchFocus=remember{FocusRequester()}
 val keyboard=LocalSoftwareKeyboardController.current
 LaunchedEffect(searchMode){ if(searchMode){ delay(120); runCatching{searchFocus.requestFocus()}; keyboard?.show() } }
 var query by remember{mutableStateOf("")}
 var results by remember{mutableStateOf(emptyList<Place>())}
 var searchError by remember{mutableStateOf("")}
 var order by remember(saved){mutableStateOf(Data.dedupeSaved(saved))}
 var wx by remember{mutableStateOf<Map<String,CityWx>>(emptyMap())}
 var dragIndex by remember{mutableIntStateOf(-1)}
 var dragOffset by remember{mutableFloatStateOf(0f)}
 val density=LocalDensity.current
 val cardStepPx=with(density){160.dp.toPx()}
 val listState=rememberLazyListState()
 // Upper bar collapses on scroll like the main screen hero.
 val collapse=if(listState.firstVisibleItemIndex>0)1f
  else (listState.firstVisibleItemScrollOffset/240f).coerceIn(0f,1f)

 val places=Data.dedupeSaved(order).mapNotNull{entry->
  val a=entry.split("|")
  if(a.size==3) runCatching{Place(a[0],a[1].toDouble(),a[2].toDouble())}.getOrNull() else null
 }.filter{sp->gpsPlace==null||kotlin.math.abs(sp.lat-gpsPlace.lat)>0.05||kotlin.math.abs(sp.lon-gpsPlace.lon)>0.05}
 // My Location always pinned at the top, never in the saved list.
 val displayPlaces=listOfNotNull(gpsPlace)+places
 val locCtx=LocalContext.current
 var instant by remember{mutableStateOf(java.time.Instant.now())}
 var fetched by remember{mutableStateOf<Long?>(null)}
 LaunchedEffect(Unit){while(true){instant=java.time.Instant.now();delay(60000L-System.currentTimeMillis()%60000L)}}
 val timeFormat=DateTimeFormatter.ofPattern(if(android.text.format.DateFormat.is24HourFormat(locCtx))"HH:mm" else "h:mm a",Locale.ENGLISH)
 fun clock(zone:String?)=instant.atZone(runCatching{java.time.ZoneId.of(zone?:"")}.getOrDefault(java.time.ZoneId.systemDefault())).format(timeFormat)
 LaunchedEffect(order,imperial,gpsPlace?.lat,gpsPlace?.lon){
  // Instant seed from cache, then one multi-location refresh; also
  // seed the FULL cache (incl. GPS/My Location) from that same batch
  // so home never opens Unknown after dedupe removed the saved copy.
  val seed=cityWxFromCache(locCtx,displayPlaces)
  if(seed.isNotEmpty()) wx=seed
  val fresh=runCatching{withContext(Dispatchers.IO){fetchCityWx(displayPlaces,imperial)}}.getOrDefault(emptyMap())
  if(fresh.isNotEmpty()){wx=seed+fresh;fetched=System.currentTimeMillis()}
  val missing=displayPlaces.filter{Data.cached(locCtx,it)==null}
  if(missing.isNotEmpty()){
   runCatching{
    val full=withTimeoutOrNull(25_000L){withContext(Dispatchers.IO){Data.forecastAll(missing,imperial)}}
    if(full!=null) missing.forEachIndexed{i,target->
     full.getOrNull(i)?.let{j->Data.storeCache(locCtx,target,j,imperial)} }
   }
   val seeded=cityWxFromCache(locCtx,displayPlaces)
   if(seeded.isNotEmpty()&&fresh.isEmpty()) wx=seeded
  }
 }
 LaunchedEffect(query){
  results=emptyList();searchError=""
  if(query.length>=2){delay(450)
   try{results=withContext(Dispatchers.IO){Data.search(query)}}
   catch(e:CancellationException){throw e}
   catch(e:Exception){searchError="Search unavailable"}}
 }
 fun persist(list:List<String>){val clean=Data.dedupeSaved(list);order=clean;onSavedChange(clean)}
 LaunchedEffect(Unit){val clean=Data.dedupeSaved(order);if(clean!=order)persist(clean)}

 androidx.compose.ui.window.Dialog(
  onDismissRequest=onClose,
  properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)
 ){
  Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()
   .padding(horizontal=16.dp)){
   Row(Modifier.fillMaxWidth().padding(top=(14-6*collapse).dp,bottom=4.dp),
    verticalAlignment=Alignment.CenterVertically){
    Column(Modifier.weight(1f).graphicsLayer{
      scaleX=1f-collapse*.38f; scaleY=1f-collapse*.38f
      transformOrigin=androidx.compose.ui.graphics.TransformOrigin(0f,.5f)
    }){
     Text("Weather",color=Color.White,fontSize=44.sp,lineHeight=48.sp,fontWeight=FontWeight.Bold,
      fontFamily=FontFamily.SansSerif,maxLines=1)
     if(collapse<.85f) Text("${displayPlaces.size} Locations  ·  ${fetched?.let{"Checked "+android.text.format.DateFormat.getTimeFormat(locCtx).format(java.util.Date(it))}?:"Saved forecasts"}",
      color=Color(0xFFB8C0C4).copy(alpha=1f-collapse),fontSize=15.sp,fontFamily=FontFamily.SansSerif,maxLines=1)
    }
    Box(Modifier.size(52.dp).clip(RoundedCornerShape(50)).background(Color(0xFF1B1D20))
     .clickable{searchMode=!searchMode},contentAlignment=Alignment.Center){
     Text("⌕",color=Color.White,fontSize=27.sp)}
   }
   if(searchMode){
    OutlinedTextField(query,{query=it},label={Text("Search city or village")},singleLine=true,
     modifier=Modifier.fillMaxWidth().focusRequester(searchFocus),
     colors=OutlinedTextFieldDefaults.colors(
      focusedTextColor=Color.White,unfocusedTextColor=Color.White,
      focusedBorderColor=Color(0xFF5AC8FA),unfocusedBorderColor=Color.Gray,
      focusedLabelColor=Color(0xFF5AC8FA),unfocusedLabelColor=Color.Gray))
    if(searchError.isNotEmpty()) Text(searchError,color=Color(0xFFFF9D9D),
     modifier=Modifier.padding(top=8.dp))
    Spacer(Modifier.height(10.dp))
    LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(bottom=40.dp)){
     itemsIndexed(results.distinctBy{Data.placeKey(it.lat,it.lon)+"|"+Data.nameKey(it.name)},key={_,p->Data.placeKey(p.lat,p.lon)+"|"+Data.nameKey(p.name)}){_,p->
      Row(Modifier.fillMaxWidth().padding(bottom=10.dp)
       .background(Brush.horizontalGradient(listOf(Color(0xFF24343E),Color(0xFF16262E))),RoundedCornerShape(22.dp)).border(1.dp,Color(0xFF3A5566),RoundedCornerShape(22.dp))
       .clickable{onChoose(p,false)}.padding(horizontal=18.dp,vertical=16.dp),
       verticalAlignment=Alignment.CenterVertically){
       Column(Modifier.weight(1f)){
        Text(p.name.substringBefore(","),color=Color.White,fontSize=20.sp,
         fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif)
        val region=p.name.substringAfter(",","").trim()
        if(region.isNotEmpty()) Text(region,color=Color(0xFFB8C0C4),fontSize=14.sp)
       }
       Box(Modifier.size(40.dp).clip(RoundedCornerShape(50))
        .background(Color(0xFF2E7CF6)).clickable{onChoose(p,true)},
        contentAlignment=Alignment.Center){
        Text("+",color=Color.White,fontSize=26.sp,fontWeight=FontWeight.Bold)}
      }
     }
    }
   }else{
    Text("Long-press drag to reorder · swipe left to delete",
     color=Color(0xFF8A9499),fontSize=12.sp,modifier=Modifier.padding(top=6.dp,bottom=10.dp))
    LazyColumn(state=listState,modifier=Modifier.weight(1f),contentPadding=PaddingValues(bottom=40.dp)){
     itemsIndexed(displayPlaces,key={_,p->Data.placeKey(p.lat,p.lon)+"|"+Data.nameKey(p.name)}){index,p->
      val pinned=gpsPlace!=null&&index==0
      val savedIndex=if(gpsPlace!=null)index-1 else index
      val entry=if(pinned)"" else order.getOrNull(savedIndex)?:""
      val w=wx["${p.lat},${p.lon}"]
      val dismissState=rememberSwipeToDismissBoxState(
       confirmValueChange={v->
        if(v==SwipeToDismissBoxValue.EndToStart&&!pinned){
         persist(order-entry);true
        }else false
       })
      SwipeToDismissBox(state=dismissState,
       enableDismissFromStartToEnd=false,enableDismissFromEndToStart=!pinned,
       backgroundContent={
        Box(Modifier.fillMaxSize().padding(bottom=10.dp)
         .background(Color(0xFFB3261E),RoundedCornerShape(24.dp))
         .padding(end=22.dp),contentAlignment=Alignment.CenterEnd){
         Text("Delete",color=Color.White,fontWeight=FontWeight.Bold,fontSize=16.sp)}
       }){
       Box(Modifier.fillMaxWidth().padding(bottom=10.dp).height(148.dp)
        .zIndex(if(!pinned&&dragIndex==savedIndex)1f else 0f)
        .graphicsLayer{translationY=if(!pinned&&dragIndex==savedIndex)dragOffset else 0f}
        .clip(RoundedCornerShape(26.dp))
        .background(Brush.verticalGradient(listOf(Color(0xFF1A2B3D),Color(0xFF0A1420))))
        .border(1.dp,Color.White.copy(alpha=.18f),RoundedCornerShape(26.dp))
        .pointerInput(entry,pinned){
         if(!pinned) detectDragGesturesAfterLongPress(
          onDragStart={dragIndex=savedIndex;dragOffset=0f},
          onDragEnd={dragIndex=-1;dragOffset=0f;persist(order)},
          onDragCancel={dragIndex=-1;dragOffset=0f},
          onDrag={change,amount->
           change.consume();dragOffset+=amount.y
           val cur=dragIndex
           if(cur>=0){
            if(dragOffset>cardStepPx/2&&cur<order.lastIndex){
             val m=order.toMutableList();val tmp=m[cur];m[cur]=m[cur+1];m[cur+1]=tmp
             order=m;dragIndex=cur+1;dragOffset-=cardStepPx
            }else if(dragOffset<-cardStepPx/2&&cur>0){
             val m=order.toMutableList();val tmp=m[cur];m[cur]=m[cur-1];m[cur-1]=tmp
             order=m;dragIndex=cur-1;dragOffset+=cardStepPx
            }
           }
          })
        }
        .clickable{if(pinned)onUseLocation() else onChoose(p,true)}){
        val sceneCtx=LocalContext.current
        val sceneImgs=remember{SceneImages.load(sceneCtx)}
        fun mins(iso:String?):Int{val t=iso?.takeLast(5)?:"";val a=t.split(":");return if(a.size==2)(a[0].toIntOrNull()?:12)*60+(a[1].toIntOrNull()?:0) else 720}
        val nowM=mins(instant.atZone(runCatching{java.time.ZoneId.of(w?.zone?:"")}.getOrDefault(java.time.ZoneId.systemDefault())).toLocalDateTime().toString().take(16));val srM=mins(w?.sunrise);val ssM=mins(w?.sunset)
        val sceneKey=when{
         w!=null&&kotlin.math.abs(nowM-srM)<=80->"sunrise"
         w!=null&&kotlin.math.abs(nowM-ssM)<=80->"sunset"
         w?.day==false->"night";else->"day"}
        val scene=sceneImgs[sceneKey]?:sceneImgs["day"]
        if(scene!=null) Image(scene,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,alpha=.78f)
        // Realistic condition overlay per city: snow/rain/fog/cloud/sun.
        Canvas(Modifier.fillMaxSize()){
         val code=w?.code?:3;val cloud=(w?.cloud?:50).coerceIn(0,100)
         fun rnd(i:Int,salt:Int):Float{var h=(i+1)*374761393+salt*668265263;h=(h xor (h ushr 13))*1274126177;h=h xor (h ushr 16);return (h and 0xFFFFFF)/16777216f}
         if(code in 71..77||code==85||code==86){
          drawRect(Color(0xFFDCEBF5).copy(alpha=.22f))
          drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.White.copy(alpha=.60f)),size.height*.58f,size.height),topLeft=Offset(0f,size.height*.58f),size=androidx.compose.ui.geometry.Size(size.width,size.height*.42f))
          for(i in 0..130){val x=rnd(i,11)*size.width;val y=rnd(i,23)*size.height;val r=.8f+rnd(i,37)*2.4f
           drawCircle(Color.White.copy(alpha=.28f+rnd(i,41)*.5f),r.dp.toPx(),Offset(x,y))}}
         if(code in 51..67||code in 80..82||code in 95..99){
          drawRect(Color(if(code in 95..99)0xFF101A28 else 0xFF24384A).copy(alpha=if(code in 95..99).42f else .30f))
          for(i in 0..150){val x=rnd(i,211)*size.width;val y=rnd(i,223)*size.height;val len=(9f+rnd(i,227)*13f).dp.toPx()
           drawLine(Color(0xFFCFE6F7).copy(alpha=.16f+rnd(i,233)*.24f),Offset(x,y),Offset(x-len*.14f,y+len),1.1f,androidx.compose.ui.graphics.StrokeCap.Round)}}
         if(code==45||code==48)for(i in 0..5){val y=size.height*(.16f+i*.15f)
          drawRect(Brush.horizontalGradient(listOf(Color.Transparent,Color.White.copy(alpha=.30f),Color.Transparent)),topLeft=Offset(0f,y),size=androidx.compose.ui.geometry.Size(size.width,size.height*.09f))}
         if(cloud>=20||code>=2){
          val grey=code>=3||code in 51..99
          if(grey)drawRect(Brush.verticalGradient(listOf(Color(0xFF5E7488).copy(alpha=.30f+.36f*cloud/100f),Color.Transparent),0f,size.height*.66f),size=androidx.compose.ui.geometry.Size(size.width,size.height*.66f))
          val n=if(grey)(8+cloud/5).coerceIn(8,28) else (3+cloud/8).coerceIn(3,12)
          for(i in 0 until n){val x=(rnd(i,311)*1.15f-.07f)*size.width;val y=(.04f+rnd(i,313)*.38f)*size.height;val r=size.width*(.20f+rnd(i,317)*.14f)
           val cc=if(grey)Color(0xFF5E7488) else Color.White
           val ca=if(grey).38f+.36f*cloud/100f else .24f
           for(k in 0..2){val px=x+(k-1)*r*.45f;val pr=r*(.66f-(k%2)*.15f)
            drawOval(Brush.radialGradient(listOf(cc.copy(alpha=ca),Color.Transparent),Offset(px,y),pr),topLeft=Offset(px-pr,y-pr*.28f),size=androidx.compose.ui.geometry.Size(pr*2,pr*.56f))}}}
         if(w?.day!=false&&(code==0||code==1)&&cloud<45){
          val prog=if(ssM>srM)((nowM-srM).toFloat()/(ssM-srM)).coerceIn(0f,1f) else .5f
          val sx=size.width*(.16f+.68f*prog);val sy=size.height*(.40f-.26f*kotlin.math.sin(prog*3.14159f))
          drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE9A8).copy(alpha=.85f),Color(0xFFFFC95E).copy(alpha=.30f),Color.Transparent),Offset(sx,sy),86.dp.toPx()),86.dp.toPx(),Offset(sx,sy))
          for(k in 0..11){val a=k*3.14159f/6f;val r1=22.dp.toPx();val r2=(36f+(k%2)*16f).dp.toPx()
           drawLine(Color(0xFFFFE9A8).copy(alpha=.38f),Offset(sx+kotlin.math.cos(a)*r1,sy+kotlin.math.sin(a)*r1),Offset(sx+kotlin.math.cos(a)*r2,sy+kotlin.math.sin(a)*r2),2.4.dp.toPx(),androidx.compose.ui.graphics.StrokeCap.Round)}
          drawCircle(Color(0xFFFFF3C4),17.dp.toPx(),Offset(sx,sy))
          for(k in 0..14){val yy=size.height*(.58f+.30f*k/14f);val half=(6f+k*1.1f).dp.toPx()
           drawLine(Color(0xFFFFE9A8).copy(alpha=.40f-k*.02f),Offset(sx-half,yy),Offset(sx+half,yy),2.dp.toPx(),androidx.compose.ui.graphics.StrokeCap.Round)}}
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha=.38f),Color.Black.copy(alpha=.10f),Color.Black.copy(alpha=.58f)))))
        if(!pinned) Text("⠿",color=Color.White.copy(alpha=.75f),fontSize=18.sp,
         modifier=Modifier.align(Alignment.TopEnd).padding(top=12.dp,end=14.dp))
        Column(Modifier.fillMaxSize().padding(horizontal=18.dp,vertical=14.dp)){
         Row(verticalAlignment=Alignment.CenterVertically){
          if(isGpsPlace(p.name)){PinIcon(22);Spacer(Modifier.width(7.dp))}
          Text(pinName(p.name).ifBlank{"My Location"},color=Color.White,
           fontSize=26.sp,lineHeight=30.sp,fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif,
           maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,false))
          if(isGpsPlace(p.name)){
           Spacer(Modifier.width(9.dp))
           Box(Modifier.clip(RoundedCornerShape(50)).border(.7.dp,Color.White.copy(alpha=.55f),RoundedCornerShape(50))
            .background(Color.Black.copy(alpha=.28f)).padding(horizontal=10.dp,vertical=4.dp)){
            Text("⌖ Current Location",color=Color.White,fontSize=12.sp,fontFamily=FontFamily.SansSerif,maxLines=1)}
          }
         }
         Spacer(Modifier.weight(1f))
         Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom){
          Column(Modifier.weight(1f)){
           Text(clock(w?.zone),color=Color.White.copy(alpha=.82f),fontSize=14.sp,fontFamily=FontFamily.SansSerif)
           Text(if(w!=null)Data.condition(w.code) else "Loading…",color=Color.White,fontSize=18.sp,fontFamily=FontFamily.SansSerif,maxLines=1)
           if(w!=null) Text("${Data.symbol(w.code,w.day)}  ${w.chance}%",color=Color(0xFF8FCBFF),fontSize=13.sp,fontFamily=FontFamily.SansSerif)
          }
          Column(horizontalAlignment=Alignment.End){
           Row(verticalAlignment=Alignment.CenterVertically){
            Text(if(w!=null)Data.symbol(w.code,w.day) else "☁︎",color=Color.White,fontSize=30.sp)
            Spacer(Modifier.width(9.dp))
            Text(if(w!=null)"${w.temp}°" else "—",color=Color.White,fontSize=50.sp,lineHeight=50.sp,
             fontWeight=FontWeight.Light,fontFamily=FontFamily.SansSerif)
           }
           if(w!=null) Text("▲ H: ${w.hi}°    ▼ L: ${w.lo}°",color=Color.White,fontSize=13.sp,fontFamily=FontFamily.SansSerif)
          }
         }
        }
       }
      }
     }
     item{
      Row(Modifier.fillMaxWidth().padding(bottom=12.dp)
       .border(1.dp,Color.White.copy(alpha=.35f),RoundedCornerShape(24.dp))
       .clickable{searchMode=true}.padding(horizontal=18.dp,vertical=18.dp),
       verticalAlignment=Alignment.CenterVertically){
       Box(Modifier.size(46.dp).clip(RoundedCornerShape(50)).background(Color(0xFF24272B)),
        contentAlignment=Alignment.Center){Text("+",color=Color.White,fontSize=28.sp)}
       Spacer(Modifier.width(16.dp))
       Column{
        Text("Add Location",color=Color.White,fontSize=19.sp,fontWeight=FontWeight.SemiBold,fontFamily=FontFamily.SansSerif)
        Text("Search for a city or postal code",color=Color(0xFF9AA3A8),fontSize=14.sp,fontFamily=FontFamily.SansSerif)
       }
      }
     }
    }
    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.SpaceBetween){
     listOf(Triple("⌖","Locations",true),Triple("▦︎","Hourly",false),Triple("☁︎","10-Day",false),Triple("⚙︎","Settings",false)).forEach{(icon,label,active)->
      Column(Modifier.width(78.dp).clickable{onClose()},horizontalAlignment=Alignment.CenterHorizontally){
       Box(Modifier.clip(RoundedCornerShape(50)).background(if(active)Color.White else Color.Transparent)
        .padding(horizontal=20.dp,vertical=5.dp),contentAlignment=Alignment.Center){
        Text(icon,color=if(active)Color.Black else Color.White.copy(alpha=.78f),fontSize=21.sp,lineHeight=23.sp)}
       Text(label,color=if(active)Color.White else Color.White.copy(alpha=.78f),fontSize=12.sp,fontFamily=FontFamily.SansSerif)
      }
     }
    }
   }
  }
 }
}

