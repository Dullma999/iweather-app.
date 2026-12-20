package com.skyglass.weather
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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

data class CityWx(val temp:Int,val code:Int,val day:Boolean,val hi:Int,val lo:Int,val time:String,val chance:Int=0)

// One multi-location Open-Meteo request for every saved city (real data).
fun fetchCityWx(places:List<Place>,imperial:Boolean):Map<String,CityWx>{
 if(places.isEmpty()) return emptyMap()
 val lats=places.joinToString(","){it.lat.toString()}
 val lons=places.joinToString(","){it.lon.toString()}
 val url="https://api.open-meteo.com/v1/forecast?latitude=$lats&longitude=$lons&timezone=auto"+
  (if(imperial)"&temperature_unit=fahrenheit" else "")+
  "&forecast_days=1&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max"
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
   c.optString("time"),d?.optJSONArray("precipitation_probability_max")?.optDouble(0)?.roundToInt()?:0)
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
 onSavedChange:(List<String>)->Unit,onUseLocation:()->Unit
){
 var searchMode by remember{mutableStateOf(false)}
 var query by remember{mutableStateOf("")}
 var results by remember{mutableStateOf(emptyList<Place>())}
 var searchError by remember{mutableStateOf("")}
 var order by remember(saved){mutableStateOf(saved)}
 var wx by remember{mutableStateOf<Map<String,CityWx>>(emptyMap())}
 var dragIndex by remember{mutableIntStateOf(-1)}
 var dragOffset by remember{mutableFloatStateOf(0f)}
 val density=LocalDensity.current
 val cardStepPx=with(density){192.dp.toPx()}

 val places=order.mapNotNull{entry->
  val a=entry.split("|")
  if(a.size==3) runCatching{Place(a[0],a[1].toDouble(),a[2].toDouble())}.getOrNull() else null
 }
 LaunchedEffect(order,imperial){
  wx=runCatching{withContext(Dispatchers.IO){fetchCityWx(places,imperial)}}.getOrDefault(emptyMap())
 }
 LaunchedEffect(query){
  results=emptyList();searchError=""
  if(query.length>=2){delay(450)
   try{results=withContext(Dispatchers.IO){Data.search(query)}}
   catch(e:CancellationException){throw e}
   catch(e:Exception){searchError="Search unavailable"}}
 }
 fun persist(list:List<String>){order=list;onSavedChange(list)}

 androidx.compose.ui.window.Dialog(
  onDismissRequest=onClose,
  properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)
 ){
  Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()
   .padding(horizontal=16.dp)){
   Row(Modifier.fillMaxWidth().padding(top=14.dp,bottom=4.dp),
    verticalAlignment=Alignment.CenterVertically){
    Column(Modifier.weight(1f)){
     Text("Weather",color=Color.White,fontSize=44.sp,lineHeight=48.sp,fontWeight=FontWeight.Bold,
      fontFamily=FontFamily.SansSerif)
     Text("${places.size} Locations  ·  Updated ${fmtCityTime("")}",
      color=Color(0xFFB8C0C4),fontSize=15.sp,fontFamily=FontFamily.SansSerif)
    }
    Box(Modifier.size(52.dp).clip(RoundedCornerShape(50)).background(Color(0xFF1B1D20))
     .clickable{searchMode=!searchMode},contentAlignment=Alignment.Center){
     Text("⌕",color=Color.White,fontSize=27.sp)}
   }
   if(searchMode){
    OutlinedTextField(query,{query=it},label={Text("Search city")},singleLine=true,
     modifier=Modifier.fillMaxWidth(),
     colors=OutlinedTextFieldDefaults.colors(
      focusedTextColor=Color.White,unfocusedTextColor=Color.White,
      focusedBorderColor=Color(0xFF5AC8FA),unfocusedBorderColor=Color.Gray,
      focusedLabelColor=Color(0xFF5AC8FA),unfocusedLabelColor=Color.Gray))
    if(searchError.isNotEmpty()) Text(searchError,color=Color(0xFFFF9D9D),
     modifier=Modifier.padding(top=8.dp))
    Spacer(Modifier.height(10.dp))
    LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(bottom=40.dp)){
     itemsIndexed(results,key={_,p->"${p.lat},${p.lon}"}){_,p->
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
    LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(bottom=40.dp)){
     item{
      Row(Modifier.fillMaxWidth().padding(bottom=12.dp)
       .background(Brush.horizontalGradient(listOf(Color(0xFF24343E),Color(0xFF16262E))),RoundedCornerShape(26.dp)).border(1.dp,Color(0xFF3A5566),RoundedCornerShape(26.dp))
       .clickable{onUseLocation()}.padding(horizontal=18.dp,vertical=16.dp),
       verticalAlignment=Alignment.CenterVertically){
       PinIcon(22);Spacer(Modifier.width(10.dp))
       Column(Modifier.weight(1f)){
        Text("Use my location",color=Color.White,fontSize=20.sp,
         fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif)
        Text("GPS city",color=Color(0xFFB8C0C4),fontSize=14.sp)
       }
       Text("›",color=Color(0xFFB8C0C4),fontSize=26.sp)
      }
     }
     itemsIndexed(places,key={_,p->"${p.lat},${p.lon}"}){index,p->
      val entry=order[index]
      val w=wx["${p.lat},${p.lon}"]
      val dismissState=rememberSwipeToDismissBoxState(
       confirmValueChange={v->
        if(v==SwipeToDismissBoxValue.EndToStart){
         persist(order-entry);true
        }else false
       })
      SwipeToDismissBox(state=dismissState,
       enableDismissFromStartToEnd=false,
       backgroundContent={
        Box(Modifier.fillMaxSize().padding(bottom=12.dp)
         .background(Color(0xFFB3261E),RoundedCornerShape(26.dp))
         .padding(end=22.dp),contentAlignment=Alignment.CenterEnd){
         Text("Delete",color=Color.White,fontWeight=FontWeight.Bold,fontSize=16.sp)}
       }){
       Box(Modifier.fillMaxWidth().padding(bottom=14.dp).height(178.dp)
        .zIndex(if(dragIndex==index)1f else 0f)
        .graphicsLayer{translationY=if(dragIndex==index)dragOffset else 0f}
        .clip(RoundedCornerShape(26.dp))
        .background(Brush.verticalGradient(listOf(Color(0xFF1A2B3D),Color(0xFF0A1420))))
        .border(1.dp,Color.White.copy(alpha=.18f),RoundedCornerShape(26.dp))
        .pointerInput(entry){
         detectDragGesturesAfterLongPress(
          onDragStart={dragIndex=index;dragOffset=0f},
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
        .clickable{onChoose(p,true)}){
        val sceneCtx=LocalContext.current
        val scene=remember{SceneImages.load(sceneCtx)}[if(w?.day==false)"night" else "day"]
        if(scene!=null) Image(scene,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,alpha=.62f)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha=.42f),Color.Black.copy(alpha=.18f),Color.Black.copy(alpha=.62f)))))
        Text("⠿",color=Color.White.copy(alpha=.75f),fontSize=20.sp,
         modifier=Modifier.align(Alignment.TopEnd).padding(top=14.dp,end=16.dp))
        Column(Modifier.fillMaxSize().padding(horizontal=20.dp,vertical=17.dp)){
         Row(verticalAlignment=Alignment.CenterVertically){
          if(isGpsPlace(p.name)){PinIcon(22);Spacer(Modifier.width(7.dp))}
          Text(pinName(p.name).ifBlank{"My Location"},color=Color.White,
           fontSize=31.sp,lineHeight=35.sp,fontWeight=FontWeight.Bold,fontFamily=FontFamily.SansSerif,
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
           Text(fmtCityTime(w?.time?:""),color=Color.White.copy(alpha=.82f),fontSize=16.sp,fontFamily=FontFamily.SansSerif)
           Text(if(w!=null)Data.condition(w.code) else "Loading…",color=Color.White,fontSize=21.sp,fontFamily=FontFamily.SansSerif,maxLines=1)
           if(w!=null) Text("${Data.symbol(w.code,w.day)}  ${w.chance}%",color=Color(0xFF8FCBFF),fontSize=17.sp,fontFamily=FontFamily.SansSerif)
          }
          Column(horizontalAlignment=Alignment.End){
           Row(verticalAlignment=Alignment.CenterVertically){
            Text(if(w!=null)Data.symbol(w.code,w.day) else "☁︎",color=Color.White,fontSize=38.sp)
            Spacer(Modifier.width(9.dp))
            Text(if(w!=null)"${w.temp}°" else "—",color=Color.White,fontSize=62.sp,lineHeight=62.sp,
             fontWeight=FontWeight.Light,fontFamily=FontFamily.SansSerif)
           }
           if(w!=null) Text("▲ H: ${w.hi}°    ▼ L: ${w.lo}°",color=Color.White,fontSize=15.sp,fontFamily=FontFamily.SansSerif)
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
