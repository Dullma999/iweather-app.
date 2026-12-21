package com.skyglass.weather

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import org.json.JSONObject
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.work.WorkManager
import androidx.work.OneTimeWorkRequestBuilder

fun widgetDesign(c:Context,id:Int)=runCatching{JSONObject(Data.prefs(c).getString("design$id","{}")!!)}.getOrElse{JSONObject()}

fun widgetSurface(d:JSONObject,style:String,light:Boolean):Bitmap{
 val bmp=Bitmap.createBitmap(360,200,Bitmap.Config.ARGB_8888)
 if(style=="transparent")return bmp
 val canvas=android.graphics.Canvas(bmp)
 val paint=android.graphics.Paint(1)
 val base=if(light)0xffd8efff.toInt() else 0xff0b304a.toInt()
 val alpha=(d.optInt("opacity",if(style=="solid")100 else 82)*2.55).toInt().coerceIn(0,255)
 paint.color=base
 paint.alpha=alpha
 canvas.drawRoundRect(0f,0f,360f,200f,24f,24f,paint)
 if(style=="glass"){
  canvas.clipPath(android.graphics.Path().apply{addRoundRect(0f,0f,360f,200f,24f,24f,android.graphics.Path.Direction.CW)})
  paint.color=if(light)0xffffffff.toInt() else 0xff448fd9.toInt()
  paint.alpha=alpha/2
  val blur=d.optInt("blur",32)
  if(blur>0)paint.maskFilter=android.graphics.BlurMaskFilter(blur.toFloat(),android.graphics.BlurMaskFilter.Blur.NORMAL)
  canvas.drawCircle(65f,0f,125f,paint)
 }
 return bmp
}

class WidgetConfigActivity:ComponentActivity(){
 override fun onCreate(state:Bundle?){
  super.onCreate(state)
  setResult(Activity.RESULT_CANCELED)
  val id=intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,-1)
  setContent{MaterialTheme(colorScheme=darkColorScheme()){
    WidgetEditor(id){saved->
      if(saved)setResult(Activity.RESULT_OK,Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id))
      finish()
    }
  }}
 }
}

@Composable fun WidgetEditor(initial:Int,close:(Boolean)->Unit){
 val ctx=LocalContext.current
 val prefs=Data.prefs(ctx)
 val manager=AppWidgetManager.getInstance(ctx)
 val installed=remember{WeatherWidget.installed(ctx)}
 var id by remember{mutableIntStateOf(if(initial>0)initial else installed.keys.firstOrNull()?:-1)}
 val cities=remember{listOf("__GPS__" to "⌖ GPS location")+prefs.getString("cities_ordered","").orEmpty().lines().filter{it.split("|").size==3}.map{it to it.substringBefore("|")}}
 Column(Modifier.fillMaxSize().background(Color(0xff0c3049)).systemBarsPadding().padding(horizontal=16.dp)){
  Row(verticalAlignment=Alignment.CenterVertically){
   Text("Widget Manager",Modifier.weight(1f),fontSize=21.sp)
   TextButton(onClick={close(false)}){Text("Cancel")}
  }
  if(id<=0){
   Text("Long-press your home screen, choose Widgets and add a GlassSky widget. Return here to edit it.")
   return@Column
  }
  if(initial<=0)GlassDropdown(installed.map{(key,type)->key.toString() to "$type · #$key · "+displayCity(WeatherWidget.cityFor(ctx,key).name)},id.toString()){id=it.toInt()}
  key(id){
   val type=installed[id]?:"conditions"
   var draft by remember{mutableStateOf(widgetDesign(ctx,id).apply{put("city",prefs.getString("widget_city_$id","__GPS__"))})}
   fun change(k:String,v:Any){draft=JSONObject(draft.toString()).put(k,v)}
   val size=draft.optString("size",when(type){"hourly"->"4×1";"current"->"2×2";"dashboard"->"4×4";"radar"->"4×3";else->"4×2"})
   val w=size.first().digitToInt()*74
   val h=size.last().digitToInt()*64
   val model=remember(draft){WeatherWidget.renderOne(ctx,manager,id,type,JSONObject(draft.toString()).put("w",w).put("h",h))}
   Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
    Text("Preview · $size",Modifier.padding(top=10.dp))
    AndroidView(factory={android.widget.FrameLayout(it)},modifier=Modifier.size(w.dp,h.dp).align(Alignment.CenterHorizontally).background(Color(0xff537390)),update={host->
     host.removeAllViews()
     host.addView(model.apply(ctx,host))
    })
    Text("Preview size only. Long-press the widget on your home screen to resize it.",fontSize=13.sp)
    val layouts=listOf("default" to "Original · $type","current" to "Current conditions","hourly" to "Hourly","forecast" to "Current + hourly","dashboard" to "Dashboard","snow" to "Snow totals","driving" to "Driving","radar" to "Radar")
    Text("Layout")
    GlassDropdown(layouts,draft.optString("layout","default")){change("layout",it)}
    GlassDropdown(listOf("2×1","2×2","4×1","4×2","4×3","4×4").map{it to it},size){change("size",it)}
    Text("Location")
    GlassDropdown(cities,draft.optString("city","__GPS__")){change("city",it)}
    Text("Appearance")
    val style=draft.optString("style",prefsWidgetStyle(ctx))
    GlassDropdown(listOf("glass" to "Glass","solid" to "Solid","transparent" to "Transparent"),style){change("style",it)}
    GlassDropdown(listOf("auto" to "Day and night","light" to "Light","dark" to "Dark"),draft.optString("theme","auto")){change("theme",it)}
    GlassDropdown(listOf("auto" to "Automatic text colour","white" to "White","navy" to "Navy","cyan" to "Ice blue"),draft.optString("ink","auto")){change("ink",it)}
    if(style!="transparent"){
     val opacity=draft.optInt("opacity",if(style=="solid")100 else 82)
     Text("Opacity · $opacity%")
     Slider(opacity.toFloat(),{change("opacity",it.toInt())},valueRange=0f..100f)
    }
    if(style=="glass"){
     Text("Glass highlight blur")
     Slider(draft.optInt("blur",32).toFloat(),{change("blur",it.toInt())},valueRange=0f..75f)
    }
    Text("Text size")
    Slider(draft.optDouble("scale",1.0).toFloat(),{change("scale",it.toDouble())},valueRange=.8f..1.25f)
    for((field,label) in listOf("icons" to "Weather icons","stamp" to "Update time","metrics" to "Extra readings on large widgets")){
      Row(verticalAlignment=Alignment.CenterVertically){Text(label,Modifier.weight(1f));Switch(checked=draft.optBoolean(field,true),onCheckedChange={change(field,it)})}
    }
    Text("Background refresh · Android may delay updates")
    GlassDropdown(listOf(15,30,60,120).map{it.toString() to "Every $it minutes"},draft.optInt("interval",30).toString()){change("interval",it.toInt())}
    TextButton(onClick={draft=JSONObject().put("city","__GPS__")}){Text("Reset to defaults")}
   }
   Button(modifier=Modifier.fillMaxWidth(),onClick={
    val city=draft.optString("city","__GPS__")
    if(city!=prefs.getString("widget_city_$id",null))ctx.getFileStreamPath("wxmap$id").delete()
    prefs.edit().putString("design$id",draft.toString()).putString("widget_city_$id",city).remove("widgetRun$id").apply()
    WeatherWidget.renderOne(ctx,manager,id,type)
    WeatherWidget.schedule(ctx)
    WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<WeatherWorker>().build())
    close(true)
   }){Text(if(initial>0)"Add widget" else "Save widget")}
  }
 }
}
