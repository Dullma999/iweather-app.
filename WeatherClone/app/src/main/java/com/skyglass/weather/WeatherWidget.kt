package com.skyglass.weather
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.work.*
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.*

// Every widget uses one renderer. It looks at the size the launcher really
// gives and picks the layout that fits, from 1x1 up to 4x4 and larger.
open class WeatherWidget : AppWidgetProvider() {
    open val mode: String = "conditions"
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        background(context); schedule(context,true)
        WorkManager.getInstance(context).enqueueUniqueWork("widget-update",ExistingWorkPolicy.KEEP,OneTimeWorkRequestBuilder<WeatherWorker>().build())
    }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) = background(context,id)
    override fun onReceive(context:Context,intent:Intent){
        if(intent.action!=REFRESH){super.onReceive(context,intent);return}
        val id=intent.getIntExtra("widgetId",-1); if(id<0)return
        val note=RemoteViews(context.packageName,R.layout.weather_widget)
        note.setTextViewText(R.id.h_time,context.getString(R.string.widget_updating))
        AppWidgetManager.getInstance(context).partiallyUpdateAppWidget(id,note)
        WorkManager.getInstance(context).enqueueUniqueWork("widget-refresh",ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<WeatherWorker>().setInputData(workDataOf("force" to true)).build())
    }
    // Drawing takes too long for the main thread; goAsync keeps the process alive meanwhile.
    private fun background(c:Context,only:Int?=null){
        val pending:PendingResult?=goAsync()
        drawing.execute{try{if(only==null)renderAll(c) else installed(c)[only]?.let{renderOne(c,AppWidgetManager.getInstance(c),only,it)}}finally{pending?.finish()}}
    }
    override fun onDisabled(context:Context)=schedule(context)
    override fun onDeleted(context:Context,ids:IntArray){
        val edit=Data.prefs(context).edit()
        for(id in ids){edit.remove("design$id").remove("widget_city_$id").remove("widgetRun$id").remove("widgetPic$id");clearPictures(context,id)}
        edit.apply()
    }
    companion object {
        const val REFRESH="com.skyglass.weather.WIDGET_REFRESH"
        private val drawing=Executors.newSingleThreadExecutor()
        fun renderSoon(c:Context){val app=c.applicationContext;drawing.execute{runCatching{renderAll(app)}}}
        /** Wakes the phone every 15 minutes, so only while there is a widget to update. */
        fun schedule(c: Context,sure:Boolean=false) {val app=c.applicationContext;drawing.execute{runCatching{plan(app,sure)}}}
        private fun plan(c: Context,sure:Boolean) {
            if(!sure&&installed(c).isEmpty()){WorkManager.getInstance(c).cancelUniqueWork("weather-widget");return}
            val req = PeriodicWorkRequestBuilder<WeatherWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("weather-widget", ExistingPeriodicWorkPolicy.UPDATE, req)
        }
        private val modes=mapOf(SnowWidget::class.java to "snow",DashboardWidget::class.java to "dashboard",WeatherWidget::class.java to "conditions",
            HourlyWidget::class.java to "hourly",DailyWidget::class.java to "daily",RadarWidget::class.java to "radar",CameraWidget::class.java to "camera",
            DrivingWidget::class.java to "driving",CompactWidget::class.java to "compact",Clock2x2Widget::class.java to "clock",Clock4x1Widget::class.java to "clock",
            Clock4x2Widget::class.java to "clock",Current2x1Widget::class.java to "current",Current2x2Widget::class.java to "current",Current4x1Widget::class.java to "current",
            Forecast4x2Widget::class.java to "forecast",BridgeWidget::class.java to "bridge",AirWidget::class.java to "air",SunMoonWidget::class.java to "sunmoon")
        fun installed(c:Context):Map<Int,String>{
            val manager=AppWidgetManager.getInstance(c)
            return modes.flatMap{(cls,mode)->manager.getAppWidgetIds(ComponentName(c,cls)).map{it to mode}}.toMap()
        }
        fun modeOf(c:Context,id:Int,original:String,design:JSONObject=widgetDesign(c,id))=design.optString("layout","default").let{if(it=="default")original else it}
        fun renderAll(c:Context){
            val manager=AppWidgetManager.getInstance(c)
            for((id,mode) in installed(c)) runCatching{renderOne(c,manager,id,mode)}
        }
        fun cityFor(c: Context, id: Int,selected:String?=null): Place {
            val entry = selected?:Data.prefs(c).getString("widget_city_$id", null)
            return (if(entry=="__GPS__")Data.gpsPlace(c) else Data.parseEntry(entry))?:Data.place(c)
        }
        /** Size in dp as the launcher shows it now: portrait = min width x max height. */
        private fun sizeOf(c:Context,manager:AppWidgetManager,id:Int):Pair<Int,Int>{
            val o=manager.getAppWidgetOptions(id); val land=c.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE
            var w=o.getInt(if(land)AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            var h=o.getInt(if(land)AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            val info=manager.getAppWidgetInfo(id); val px=c.resources.displayMetrics.density
            if(w<=0)w=info?.let{(it.minWidth/px).toInt()}?:180
            if(h<=0)h=info?.let{(it.minHeight/px).toInt()}?:110
            return w.coerceIn(40,900) to h.coerceIn(40,900)
        }
        // Android rejects a widget whose pictures exceed 1.5 screens of pixels; stay well below.
        private fun pictureScale(c:Context,w:Int,h:Int,count:Int):Float{
            val m=c.resources.displayMetrics; val budget=m.widthPixels.toDouble()*m.heightPixels*.8/count
            return min(min(m.density,2f).toDouble(),sqrt(budget/(w.toDouble()*h))).toFloat()
        }
        fun renderOne(c: Context, manager: AppWidgetManager, id: Int, original: String,preview:JSONObject?=null):RemoteViews {
            val design=preview?:widgetDesign(c,id)
            val (w,h)=if(preview!=null)design.optInt("w",300) to design.optInt("h",175) else sizeOf(c,manager,id)
            val place=cityFor(c,id,design.optString("city").takeIf{it.isNotEmpty()})
            val views=WidgetBuilder(c,id,modeOf(c,id,original,design),design,w,h,Weather.of(c,place)).build()
            if(preview==null)manager.updateAppWidget(id,views)
            return views
        }
        fun scaleFor(c:Context,w:Int,h:Int,count:Int)=pictureScale(c,w,h,count)

        // ---- Radar loop and camera pictures, saved so every redraw can use them.
        private fun picture(c:Context,id:Int,n:Int)=c.getFileStreamPath("wxmap${id}_$n")
        fun clearPictures(c:Context,id:Int){for(n in 0 until FRAMES)picture(c,id,n).delete();c.getFileStreamPath("wxmap$id").delete()}
        const val FRAMES=6
        fun pictures(c:Context,id:Int,place:Place,mode:String):List<Bitmap>{
            if(Data.prefs(c).getString("widgetPic$id","")!=pictureKey(c,place,mode))return emptyList()
            return (0 until FRAMES).mapNotNull{n->picture(c,id,n).takeIf{it.exists()}?.let{BitmapFactory.decodeFile(it.path)}}
        }
        private fun camera(c:Context)=Data.prefs(c).getStringSet("cam_favs",emptySet())!!.minOrNull()?.split("|")
        fun cameraName(c:Context)=camera(c)?.getOrNull(0)
        private fun pictureKey(c:Context,place:Place,mode:String)=if(mode=="camera")"camera|"+camera(c)?.getOrNull(3) else "radar|"+Data.key(place)
        fun refreshImages(c: Context,due:Set<Int>) {
            val manager = AppWidgetManager.getInstance(c)
            for((id,original) in installed(c)){
                val mode=modeOf(c,id,original); if(id !in due||mode!="radar"&&mode!="camera")continue
                val place=cityFor(c,id); val (w,h)=sizeOf(c,manager,id); val k=pictureScale(c,w,h,if(mode=="radar")FRAMES else 1)
                val frames=runCatching{
                    if(mode=="radar")WidgetRadar.loop(c,place,(w*k).toInt(),(h*k).toInt(),k)
                    else camera(c)?.getOrNull(3)?.let{WidgetRadar.image(it)}?.let{listOf(WidgetRadar.fill(it,(w*k).toInt(),(h*k).toInt(),k))}?:emptyList()
                }.getOrDefault(emptyList())
                if(frames.isEmpty())continue
                clearPictures(c,id)
                frames.forEachIndexed{n,b->picture(c,id,n).outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)}}
                Data.prefs(c).edit().putString("widgetPic$id",pictureKey(c,place,mode)).putLong("widgetPicAt$id",System.currentTimeMillis()).commit()
                renderOne(c,manager,id,original)
            }
        }
    }
}

/** Builds one widget for one size. All sizes are in dp. */
class WidgetBuilder(private val c:Context,private val id:Int,private val mode:String,private val design:JSONObject,
 private val w:Int,private val h:Int,private val wx:Weather){
 private val root=RemoteViews(c.packageName,R.layout.weather_widget)
 private val style=design.optString("style",widgetStyle(c))
 private val light=style!="scene"&&style!="transparent"&&when(design.optString("theme","auto")){"light"->true;"dark"->false;else->wx.day}
 private val ink=when(design.optString("ink")){"white"->-1;"navy"->0xff092b42.toInt();"cyan"->0xff72dcff.toInt();else->if(light)0xff0c2841.toInt() else -1}
 private val soft=(ink and 0xffffff) or 0xd9000000.toInt()
 private val blue=if(light)0xff1467b8.toInt() else 0xffa8dcff.toInt()
 // Follow the phone's font size, but never so far that a small widget overflows.
 private val scale=design.optDouble("scale",1.0).toFloat()*c.resources.configuration.fontScale.coerceIn(.9f,1.12f)
 private val road by lazy{Road(wx)}
 private val icons=design.optBoolean("icons",true); private val more=design.optBoolean("metrics",true)
 private val pad=if(h<70||w<90)6 else 14
 private val room=h-2*(if(h<70)4 else if(h<130)9 else 12)
 private val media=mode=="radar"||mode=="camera"

 private fun part(layout:Int)=RemoteViews(c.packageName,layout)
 private fun RemoteViews.text(v:Int,s:CharSequence,size:Float,color:Int=ink):RemoteViews{
  setTextViewText(v,s);setTextColor(v,color);setTextViewTextSize(v,TypedValue.COMPLEX_UNIT_DIP,size*scale)
  setViewVisibility(v,if(s.isEmpty())View.GONE else View.VISIBLE);return this}
 private fun RemoteViews.icon(v:Int,code:Int,day:Boolean):RemoteViews{
  if(icons)setImageViewBitmap(v,WidgetArt.icon(code,day)) else setViewVisibility(v,View.GONE);return this}
 private fun add(v:RemoteViews)=root.addView(R.id.widget_body,v)
 private fun gap()=add(part(R.layout.w_gap))
 private fun pct(p:Double?)=p?.let{"${it.roundToInt()}%"}?:""
 private fun clock(m:Int?)=m?.let{clockLabel(it,wx.h24)}?:"—"
 private val daylight=wx.sunNote.ifEmpty{"${clock(wx.sunrise)} – ${clock(wx.sunset)}"}
 private val phase=Astro.phase(wx.ms)
 private val city=displayCity(wx.place.name)
 private val highLow=if(wx.hi!=null&&wx.lo!=null)"H ${deg(wx.hi)} L ${deg(wx.lo)}" else ""
 private val warning=Data.warning(c,wx.place).orEmpty()
 private val ice=if(road.ice==0)"" else if(road.ice==2)"Ice likely" else "Ice possible"
 private val visibility=wx.h("visibility")?.let{Units.sight(it/1000,wx.imperial)}?:"—"

 fun build():RemoteViews{
  val px=c.resources.displayMetrics.density
  root.removeAllViews(R.id.widget_body); root.removeAllViews(R.id.widget_motion)
  root.setInt(R.id.widget_motion,"setFlipInterval",86400000) // nothing moving: don't wake the screen drawing
  val pv=((if(h<70)4 else if(h<130)9 else 12)*px).toInt(); val ph=(pad*px).toInt()
  root.setViewPadding(R.id.widget_body,ph,pv,ph,pv)
  root.setInt(R.id.widget_body,"setGravity",android.view.Gravity.CENTER)
  surface()
  when{
   media->media()
   !wx.ready->add(part(R.layout.w_note).text(R.id.w_note,if(w<130)"Tap" else c.getString(R.string.widget_no_data),12f))
   w<100||h<100&&w<110->mini()
   h<100->row()
   w<200->small()
   else->large()
  }
  val open=when(mode){"camera"->"cameras";"driving"->"driving";"radar"->"radar";else->""}
  val intent=Intent(c,MainActivity::class.java).putExtra("open",open).putExtra("widgetId",id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
  root.setOnClickPendingIntent(R.id.widget_root,PendingIntent.getActivity(c,id,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
  val said=listOf(city,deg(wx.temp),wx.cond,highLow,warning).filter{it.isNotBlank()}.joinToString(", ")
  root.setContentDescription(R.id.widget_root,if(wx.ready)said else c.getString(R.string.widget_no_data))
  return root
 }
 private fun surface(){
  val moving=!media&&style=="scene"&&design.optBoolean("motion",true)&&wx.ready&&(rainy(wx.code)||snowy(wx.code))&&w>=100
  val k=WeatherWidget.scaleFor(c,w,h,if(moving)4 else 2); val bw=(w*k).toInt(); val bh=(h*k).toInt(); val r=24*k
  val back=if(style=="scene")WidgetArt.live(c,bw,bh,r,wx,design.optInt("opacity",100))
   else widgetSurface(design,style,light,bw,bh,r)
  root.setImageViewBitmap(R.id.widget_back,back)
  if(moving){
   val snow=snowy(wx.code); val q=k*.7f
   for(n in 0..3)root.addView(R.id.widget_motion,part(R.layout.w_frame).apply{setImageViewBitmap(R.id.w_frame,WidgetArt.falling((w*q).toInt(),(h*q).toInt(),24*q,q,snow,n))})
   root.setInt(R.id.widget_motion,"setFlipInterval",if(snow)320 else 150)
  }
 }

 // ---------- 1x1 ----------
 private fun mini(){ add(part(R.layout.w_mini).icon(R.id.m_icon,wx.code,wx.day).text(R.id.m_temp,deg(wx.temp),if(h<60)15f else 19f)) }

 // ---------- One row: 2x1 to 5x1 ----------
 private fun row(){
  val wide=w>=200
  if(wide&&mode=="hourly"||wide&&mode=="daily"){strip(mode=="daily",(room>=62));return}
  if(mode=="clock"){clock(if(h<70)30f else 38f,wide);return}
  val (a,b)=when(mode){
   "driving"->ice.ifEmpty{"Roads: "+road.word.lowercase()} to "Vis $visibility · Gusts ${wx.gust?:"—"} ${wx.speed}"
   "snow"->"Snow next 24 h" to listOf(6,12,24).joinToString("   "){"+${it}h ${snow(it)}"}
   "air"->{val q=air();(q?.let{"AQI $it"}?:"Air quality") to (q?.let{Data.airName(it.toDouble())}?:"Open app to load")}
   "sunmoon"->daylight to Astro.phaseName(phase)
   "bridge"->"Confederation Bridge" to bridge()
   else->city to (if(warning.isNotEmpty())warning else if(wide)wx.cond else highLow.ifEmpty{wx.cond})
  }
  // Two cells leave no room for a separate temperature column.
  val plain=mode in listOf("conditions","current","compact","forecast","dashboard","daily","hourly")
  val v=part(R.layout.w_row).icon(R.id.r_icon,wx.code,wx.day).text(R.id.r_temp,if(wide)deg(wx.temp) else "",30f)
   .text(R.id.r_a,if(wide)a else if(plain)deg(wx.temp) else deg(wx.temp)+"  "+a,if(wide)15f else if(plain)22f else 14f)
   .text(R.id.r_b,if(wide||!plain)b else if(warning.isNotEmpty())b else wx.cond,if(wide||plain)12f else 11f,soft)
  val end=w>=250&&mode in listOf("conditions","current","compact","forecast","dashboard")
  v.setViewVisibility(R.id.r_end,if(end)View.VISIBLE else View.GONE)
  v.text(R.id.r_c,highLow,13f).text(R.id.r_d,wx.chance?.let{"Rain $it%"}?:"",12f,blue)
  add(v)
 }

 // ---------- Two columns: 2x2, 2x3 ----------
 private fun small(){
  when(mode){
   "clock"->{clock(38f,false);gap();add(narrowNow(24f))}
   "air"->{val q=air();add(part(R.layout.w_dial).dial(WidgetArt.aqiDial(q,ink),q?.let{Data.airName(it.toDouble())}?:"Open app to load",city))}
   "sunmoon"->add(part(R.layout.w_dial).dial(WidgetArt.sunArc(sunAt(),ink),daylight,Astro.phaseName(phase)))
   "hourly","daily"->{
    head(false);gap()
    val n=((room-24)/25).coerceIn(2,8).coerceAtMost(if(mode=="daily")wx.daysLeft else wx.hoursLeft)
    if(mode=="daily")days(n,false) else for(i in 0 until n)add(part(R.layout.w_day).text(R.id.d_day,wx.hourName(i),11f).icon(R.id.d_icon,if(i==0)wx.code else wx.h("weather_code",i)?.toInt()?:3,wx.dayAt(i))
      .text(R.id.d_chance,if(w<150)"" else pct(wx.h("precipitation_probability",i)),11f,blue).text(R.id.d_lo,"",12f).text(R.id.d_hi,deg(if(i==0)wx.temp else wx.h("temperature_2m",i)?.roundToInt()),13f))
   }
   "snow"->add(part(R.layout.w_small).text(R.id.s_city,"Snow next 24 h",14f).text(R.id.s_temp,wx.sum("snowfall",24)?.let{Units.snow(it)}?:"—",if(w<170)30f else 34f).icon(R.id.s_icon,if(road.snow24>.05)73 else wx.code,wx.day).apply{if(w<170)setViewVisibility(R.id.s_icon,View.GONE)}
     .text(R.id.s_cond,snowPeak(),13f).text(R.id.s_line,city,12f,soft))
   "driving"->add(part(R.layout.w_small).text(R.id.s_city,"Roads now",14f).text(R.id.s_temp,deg(wx.temp),if(h<130)34f else 44f).icon(R.id.s_icon,wx.code,wx.day)
     .text(R.id.s_cond,ice.ifEmpty{road.word},15f,if(road.ice>0)road.iceColor.toArgb() else ink).text(R.id.s_line,"Visibility $visibility",12f,soft))
   else->if(w<130)add(part(R.layout.w_dial).dial(WidgetArt.icon(wx.code,wx.day),deg(wx.temp),wx.cond).text(R.id.q_a,deg(wx.temp),30f)) else {
    val line=if(mode=="bridge")bridge() else highLow; val cond=warning.ifEmpty{wx.cond}
    add(part(R.layout.w_small).text(R.id.s_city,city,14f).text(R.id.s_temp,deg(wx.temp),if(h<130)36f else 48f)
     .icon(R.id.s_icon,wx.code,wx.day).text(R.id.s_cond,cond,13f).text(R.id.s_line,line,12f,soft))
   }
  }
 }
 private fun RemoteViews.dial(b:Bitmap,a:String,sub:String)=apply{setImageViewBitmap(R.id.q_image,b)}.text(R.id.q_a,a,if(a.length>14)11f else 13f).text(R.id.q_b,sub,11f,soft)

 // ---------- Three columns and more: sections are added while they fit ----------
 private fun large(){
  var left=room
  fun fits(need:Int)=(left>=need).also{if(it)left-=need}
  head(true); left-=24
  fun hours(){if(wx.hoursLeft>3&&fits(74)){gap();strip(false,true)}}
  fun table(max:Int=7){val n=((left-4)/25).coerceAtMost(max).coerceAtMost(wx.daysLeft);if(n>=2){left-=n*25+4;gap();days(n,true)}}
  fun stats(vararg s:Pair<String,String>){if(more&&fits(40)){gap();cells(s.toList())}}
  fun basics()=stats("Feels" to deg(wx.feels),"Wind" to "${wx.wind?:"—"} ${wx.speed}","Humidity" to (wx.humidity?.let{"$it%"}?:"—"),"Visibility" to visibility)
  fun alert(){if(warning.isNotEmpty()&&fits(28)){gap();add(part(R.layout.w_note).text(R.id.w_note,warning,12f))}}
  when(mode){
   "hourly"->{if(left>=150&&fits(56)){gap();now()};alert();hours();table()}
   "daily"->{if(left<58){gap();strip(true,false)} else {if(left>=56+4*25){fits(56);gap();now()};alert();table(10)}}
   "forecast"->{if(left>=130){fits(56);gap();now()};if(left<74){gap();strip(false,false)} else hours();alert();table()}
   "clock"->{fits(60);gap();clock(46f,true);alert();hours();table()}
   "snow"->{fits(56);gap();headline(wx.sum("snowfall",24)?.let{Units.snow(it)}?:"—",snowPeak(),ink);if(fits(40)){gap();cells(listOf(3,6,12,24).map{"Next $it h" to snow(it)})};alert();table()}
   "driving"->{
    fits(50);gap();headline(ice.ifEmpty{road.word},warning.ifEmpty{if(Data.warning(c,wx.place)==null)"Warnings not checked yet" else "No official warnings here"},if(road.ice>0)road.iceColor.toArgb() else ink)
    stats("Visibility" to visibility,"Gusts" to "${wx.gust?:"—"} ${wx.speed}","Outside" to deg(wx.temp))
    hours()}
   "air"->{val q=air();fits(72);gap();add(part(R.layout.w_picture).pic(WidgetArt.aqiDial(q,ink),q?.let{Data.airName(it.toDouble())}?:"Open app to load",
     airValue("pm2_5")?.let{"PM2.5  $it µg/m³"}?:"",airValue("pm10")?.let{"PM10  $it µg/m³"}?:""));if(left>=56){fits(56);gap();now()};hours()}
   "sunmoon"->{fits(72);gap();val name=Astro.phaseName(phase); val lit=Astro.lit(phase)
    add(part(R.layout.w_picture).pic(WidgetArt.sunArc(sunAt(),ink),daylight,wx.sunrise?.let{rise->wx.sunset?.let{set->"Daylight ${(set-rise)/60} h ${(set-rise)%60} min"}}?:"",if(left>=72)"" else "$name · $lit%"))
    if(fits(72)){gap();add(part(R.layout.w_picture).pic(WidgetArt.moon(phase),name,"$lit% lit",((Astro.nextPhase(wx.ms,.5)-wx.ms)/86400000.0).roundToInt().let{if(it==0||it>=29)"" else if(it==1)"Full moon tomorrow" else "Full moon in $it days"}))}}
   "bridge"->{if(left>=96){fits(56);gap();now()};if(fits(28)){gap();add(part(R.layout.w_note).text(R.id.w_note,bridge(),12f))};hours()}
   "dashboard"->{fits(56);gap();now();alert();basics();hours();table()}
   else->{fits(56);gap();now();alert();hours();basics();table()}
  }
  gap()
 }
 private fun headline(a:String,b:String,color:Int)=add(part(R.layout.w_head_line).text(R.id.l_a,a,27f,color).text(R.id.l_b,b,13f,soft))
 private fun RemoteViews.pic(b:Bitmap,a:String,b2:String,c2:String)=apply{setImageViewBitmap(R.id.p_image,Bitmap.createScaledBitmap(b,(b.width*66*c.resources.displayMetrics.density/b.height).toInt(),(66*c.resources.displayMetrics.density).toInt(),true))}
  .text(R.id.p_a,a,if(a.length>16)14f else 16f).text(R.id.p_b,b2,13f,soft).text(R.id.p_c,c2,12f,soft)

 private fun head(full:Boolean){
  val old=wx.updated>0&&System.currentTimeMillis()-wx.updated>7200000L
  val time=if(!full||!design.optBoolean("stamp",true))"" else if(wx.updated<=0)"" else (if(old)"Old · " else "")+android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(wx.updated))
  add(part(R.layout.w_head).text(R.id.h_city,when(mode){"driving"->"Roads now · $city";"snow"->"Snow next 24 h · $city";else->city},14f).text(R.id.h_time,time,11f,soft).refresh())
 }
 private fun RemoteViews.refresh():RemoteViews{
  setInt(R.id.h_refresh,"setColorFilter",soft)
  setOnClickPendingIntent(R.id.h_refresh,PendingIntent.getBroadcast(c,id,Intent(c,WeatherWidget::class.java).setAction(WeatherWidget.REFRESH).putExtra("widgetId",id),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
  return this
 }
 private fun narrowNow(size:Float)=part(R.layout.w_row).icon(R.id.r_icon,wx.code,wx.day).text(R.id.r_temp,deg(wx.temp),size).text(R.id.r_a,if(w<200)"${deg(wx.hi)} / ${deg(wx.lo)}" else wx.cond,if(w<200)12f else 15f)
  .text(R.id.r_b,if(w>=200)highLow else if(wx.cond.length<=8)wx.cond else "",if(w<200)11f else 13f,soft).apply{setViewVisibility(R.id.r_end,View.GONE)}
 private fun now(){
  if(w<290){add(narrowNow(40f));return}
  val v=part(R.layout.w_now).icon(R.id.n_icon,wx.code,wx.day).text(R.id.n_temp,deg(wx.temp),46f)
  v.text(R.id.n_cond,wx.cond,16f).text(R.id.n_a,highLow+(wx.chance?.let{" · Rain $it%"}?:""),12f)
   .text(R.id.n_b,"Feels ${deg(wx.feels)} · Wind ${wx.wind?:"—"} ${wx.speed}",12f,soft)
  add(v)
 }
 /** Hours or days side by side; [full] adds the chance of rain. */
 private fun strip(daily:Boolean,full:Boolean){
  val v=part(R.layout.w_strip); v.removeAllViews(R.id.w_strip)
  val n=(w-2*pad)/(if(daily||!wx.h24)50 else 46)
  for(i in 0 until n.coerceIn(3,10).coerceAtMost(if(daily)wx.daysLeft else wx.hoursLeft)){
   val code=if(!daily&&i==0)wx.code else (if(daily)wx.d("weather_code",i) else wx.h("weather_code",i))?.toInt()?:3
   val chance=if(daily)wx.d("precipitation_probability_max",i) else wx.h("precipitation_probability",i)
   v.addView(R.id.w_strip,part(R.layout.w_col).text(R.id.c_a,if(daily)wx.dayName(i) else wx.hourName(i),11f,soft).icon(R.id.c_icon,code,daily||wx.dayAt(i))
    .text(R.id.c_b,if(daily)deg(wx.d("temperature_2m_max",i)?.roundToInt())+" "+deg(wx.d("temperature_2m_min",i)?.roundToInt()) else deg(if(i==0)wx.temp else wx.h("temperature_2m",i)?.roundToInt()),if(daily)12f else 13f)
    .text(R.id.c_c,if(full)pct(chance) else "",11f,blue))
  }
  add(v)
 }
 private fun cells(s:List<Pair<String,String>>){
  val v=part(R.layout.w_strip); v.removeAllViews(R.id.w_strip)
  for((label,value) in s.take(if(w<240)3 else 4))v.addView(R.id.w_strip,part(R.layout.w_col).text(R.id.c_a,label,11f,soft).apply{setViewVisibility(R.id.c_icon,View.GONE)}.text(R.id.c_b,value,13f).text(R.id.c_c,"",11f))
  add(v)
 }
 private fun days(n:Int,bar:Boolean){
  val lows=(0 until n).mapNotNull{wx.d("temperature_2m_min",it)}; val highs=(0 until n).mapNotNull{wx.d("temperature_2m_max",it)}
  for(i in 0 until n){
   val lo=wx.d("temperature_2m_min",i); val hi=wx.d("temperature_2m_max",i)
   val v=part(R.layout.w_day).text(R.id.d_day,wx.dayName(i),13f).icon(R.id.d_icon,wx.d("weather_code",i)?.toInt()?:3,true).text(R.id.d_chance,if(bar)pct(wx.d("precipitation_probability_max",i)) else "",11f,blue)
    .text(R.id.d_lo,deg(lo?.roundToInt()),13f,soft).text(R.id.d_hi,deg(hi?.roundToInt()),13f)
   if(bar){val g=(6*c.resources.displayMetrics.density).toInt();v.setViewPadding(R.id.d_bar,g,0,g,0)}
   if(bar&&lo!=null&&hi!=null)v.setImageViewBitmap(R.id.d_bar,WidgetArt.rangeBar(lo,hi,lows.min(),highs.max()))
   add(v)
  }
 }
 private fun clock(size:Float,weather:Boolean){
  val v=part(R.layout.w_clock)
  for((t,s) in listOf(R.id.k_time to size,R.id.k_date to 13f)){v.setTextColor(t,ink);v.setTextViewTextSize(t,TypedValue.COMPLEX_UNIT_DIP,s*scale)}
  v.setViewVisibility(R.id.k_wx,if(weather)View.VISIBLE else View.GONE)
  v.icon(R.id.k_icon,wx.code,wx.day).text(R.id.k_temp,deg(wx.temp),28f).text(R.id.k_line,if(h<100)highLow else wx.cond+(if(highLow.isEmpty())"" else " · ")+highLow,12f,soft)
  add(v)
 }
 private fun media(){
  val frames=WeatherWidget.pictures(c,id,wx.place,mode)
  root.setInt(R.id.widget_body,"setGravity",android.view.Gravity.TOP)
  if(frames.isEmpty()){
   if(h>=100)head(true)
   val cam=WeatherWidget.cameraName(c)
   add(part(R.layout.w_note).text(R.id.w_note,if(mode=="radar")"Loading radar…" else if(cam!=null)"Loading $cam…" else "Star a camera in the app first",12f)); return
  }
  for(b in if(design.optBoolean("motion",true))frames+listOf(frames.last(),frames.last()) else listOf(frames.last()))
   root.addView(R.id.widget_motion,part(R.layout.w_frame).apply{setImageViewBitmap(R.id.w_frame,b)})
  if(design.optBoolean("motion",true)&&frames.size>1)root.setInt(R.id.widget_motion,"setFlipInterval",650)
  if(h>=70&&w>=110){
   val at=Data.prefs(c).getLong("widgetPicAt$id",0L)
   val title=if(mode=="camera")WeatherWidget.cameraName(c)?:city else city+(if(wx.temp!=null)"  "+deg(wx.temp) else "")
   add(part(R.layout.w_head).apply{setInt(R.id.h_refresh,"setColorFilter",-1)}.text(R.id.h_city,title,14f,-1)
    .text(R.id.h_time,if(mode=="camera"&&at>0)"Picture · "+android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(at)) else "",11f,-1).refresh())
  }
 }
 private fun snow(n:Int)=wx.sum("snowfall",n)?.let{Units.snow(it)}?:"—"
 private fun snowPeak():String{
  val i=(1..23).maxByOrNull{(wx.h("snowfall",it)?:0.0)+(wx.h("snowfall",it+1)?:0.0)}?:return ""
  return if((wx.h("snowfall",i)?:0.0)+(wx.h("snowfall",i+1)?:0.0)<=.05)"No snow expected" else "Most at ${hourLabel(wx.hourOf(i-1),wx.h24).substringBefore(" ")}–${hourLabel(wx.hourOf(i+1),wx.h24)}"
 }
 private fun sunAt()=if(wx.sunrise!=null&&wx.sunset!=null)(wx.minute-wx.sunrise).toFloat()/(wx.sunset-wx.sunrise) else -1f
 // An old status could send someone to a closed bridge: show it for an hour at most.
 private fun bridge()=if(!Bridge.near(wx.place))"PEI locations only" else Bridge.saved(c)?:"Tap for the bridge status"
 private val airData by lazy{Data.savedAir(c,wx.place)?.optJSONObject("current")}
 private fun airValue(key:String)=airData?.optDouble(key,Double.NaN)?.takeIf{it.isFinite()}?.roundToInt()
 private fun air()=airValue("us_aqi")
}

class SnowWidget:WeatherWidget()
class DashboardWidget:WeatherWidget()
class HourlyWidget : WeatherWidget() { override val mode = "hourly" }
class DailyWidget : WeatherWidget() { override val mode = "daily" }
class RadarWidget : WeatherWidget() { override val mode = "radar" }
class CameraWidget : WeatherWidget() { override val mode = "camera" }
class DrivingWidget : WeatherWidget() { override val mode = "driving" }
class CompactWidget : WeatherWidget() { override val mode = "compact" }
class Clock2x2Widget : WeatherWidget() { override val mode = "clock" }
class Clock4x1Widget : WeatherWidget() { override val mode = "clock" }
class Clock4x2Widget : WeatherWidget() { override val mode = "clock" }
class Current2x1Widget : WeatherWidget() { override val mode = "current" }
class Current2x2Widget : WeatherWidget() { override val mode = "current" }
class Current4x1Widget : WeatherWidget() { override val mode = "current" }
class Forecast4x2Widget : WeatherWidget() { override val mode = "forecast" }
class BridgeWidget : WeatherWidget() { override val mode = "bridge" }
class AirWidget : WeatherWidget() { override val mode = "air" }
class SunMoonWidget : WeatherWidget() { override val mode = "sunmoon" }

class WeatherWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result = try {
        val c=applicationContext; val prefs = Data.prefs(c); val now=System.currentTimeMillis()
        val force=inputData.getBoolean("force",false)
        val widgets=WeatherWidget.installed(c)
        val due=widgets.keys.filter{force||now-prefs.getLong("widgetRun$it",0)>=widgetDesign(c,it).optInt("interval",15)*60000L-120000L}.toSet()
        if(due.isNotEmpty()){
            val imp=Units.imperial(c); val places=due.groupBy{WeatherWidget.cityFor(c,it)}
            val stale=places.keys.filter{Data.cacheAge(c,it)>(if(force)60000L else 600000L)}
            var ok=true
            if(stale.isNotEmpty()&&now>prefs.getLong("om_backoff_until",0L)) for(batch in stale.chunked(15)) runCatching{Data.refresh(c,batch,imp)}
                .onFailure{ok=false;if(it.message?.contains("429")==true)prefs.edit().putLong("om_backoff_until",now+900000L).apply()}
            for((place,ids) in places){
                // Station reading and official warnings, so the widget matches the app.
                val wx=Weather.of(c,place); fun shows(mode:String)=ids.any{WeatherWidget.modeOf(c,it,widgets.getValue(it))==mode}
                runCatching{Data.saveObserved(c,place,ObservedWx.fetch(place,wx.code,wx.temp?.let{wx.celsius(it.toDouble())}))}
                runCatching{Data.saveWarning(c,place,Alerts.fetchFor(listOf(place)))}
                if(shows("air"))runCatching{Data.air(c,place)}
                if(shows("bridge")&&Bridge.near(place))runCatching{Bridge.load(c)}
                if(ok)ids.forEach{prefs.edit().putLong("widgetRun$it",now).apply()}
            }
            WeatherWidget.renderAll(c)
            runCatching{WeatherWidget.refreshImages(c,due)}
        }
        Result.success()
    } catch (e: Exception) { Result.retry() }
}

/** Radar pictures for the widget: a real base map with the last hour of radar on it. */
object WidgetRadar {
 fun image(url:String):Bitmap?{
  val con=Web.open(url)
  return try{if(con.responseCode>=400)null else con.inputStream.use{BitmapFactory.decodeStream(it)}}finally{con.disconnect()}
 }
 private fun clip(cv:android.graphics.Canvas,w:Int,h:Int,k:Float)=cv.clipPath(android.graphics.Path().apply{addRoundRect(0f,0f,w.toFloat(),h.toFloat(),24*k,24*k,android.graphics.Path.Direction.CW)})
 private fun smooth()=android.graphics.Paint(3)
 private fun shade(cv:android.graphics.Canvas,w:Int,k:Float)=cv.drawRect(0f,0f,w.toFloat(),44*k,android.graphics.Paint().apply{shader=android.graphics.LinearGradient(0f,0f,0f,44*k,0xb3081420.toInt(),0,android.graphics.Shader.TileMode.CLAMP)})
 fun fill(b:Bitmap,w:Int,h:Int,k:Float):Bitmap{
  val out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888); val cv=android.graphics.Canvas(out); clip(cv,w,h,k)
  val s=max(w.toFloat()/b.width,h.toFloat()/b.height); val x=(w-b.width*s)/2; val y=(h-b.height*s)/2
  cv.drawBitmap(b,null,android.graphics.RectF(x,y,x+b.width*s,y+b.height*s),smooth()); shade(cv,w,k); return out
 }
 private const val Z=8
 /** Up to [WeatherWidget.FRAMES] frames, oldest first. [k] is pixels per dp. */
 fun loop(c:Context,p:Place,w:Int,h:Int,k:Float):List<Bitmap>{
  val tile=170*k // one zoom-8 tile, about 115 km wide in southern Canada
  val n=1 shl Z; val lat=Math.toRadians(p.lat)
  val cx=(p.lon+180)/360*n; val cy=(1-ln(tan(lat)+1/cos(lat))/PI)/2*n
  val x0=cx-w/2.0/tile; val y0=cy-h/2.0/tile; val x1=cx+w/2.0/tile; val y1=cy+h/2.0/tile
  fun spread(cv:android.graphics.Canvas,scale:Int,paint:android.graphics.Paint,load:(Int,Int)->Bitmap?):Int{
   var got=0; val s=scale.toDouble()
   for(ty in floor(y0/s).toInt()..floor(y1/s).toInt())for(tx in floor(x0/s).toInt()..floor(x1/s).toInt()){
    if(ty !in 0 until n/scale)continue
    val b=runCatching{load(Math.floorMod(tx,n/scale),ty)}.getOrNull()?:continue; got++
    val l=((tx*s-x0)*tile).toFloat(); val t=((ty*s-y0)*tile).toFloat(); val e=(tile*s).toFloat()
    cv.drawBitmap(b,null,android.graphics.RectF(l,t,l+e,t+e),paint)
   }
   return got
  }
  fun esri(kind:String)=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also{b->spread(android.graphics.Canvas(b),1,smooth()){x,y->
   val file=java.io.File(c.cacheDir,"map_${kind}_${Z}_${x}_$y")
   if(file.exists())BitmapFactory.decodeFile(file.path) else image("https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_$kind/MapServer/tile/$Z/$y/$x")?.also{t->file.outputStream().use{t.compress(Bitmap.CompressFormat.PNG,100,it)}}
  }}
  val base=esri("Base"); val labels=esri("Reference")
  val clear=smooth().apply{alpha=205}
  fun canada():List<Pair<Long,Bitmap>>{
   if(p.lat !in 17.0..67.0||p.lon !in -170.0..-50.0)return emptyList()
   val wx=Weather.of(c,p); val snow=(wx.temp?.let{wx.celsius(it.toDouble())}?:9.0)<=1
   val layer=if(snow)"RADAR_1KM_RSNO" else "RADAR_1KM_RRAI"; val url="https://geo.weather.gc.ca/geomet?service=WMS&version=1.3.0"
   val newest=java.time.Instant.parse(Regex("name=\"time\"[^>]*default=\"([^\"]+)\"").find(Web.text("$url&request=GetCapabilities&layer=$layer"))!!.groupValues[1])
   if(System.currentTimeMillis()-newest.toEpochMilli()>2700000L)return emptyList()
   val half=20037508.342789244
   fun mx(x:Double)=x/n*2*half-half
   fun my(y:Double)=half-y/n*2*half
   val box=listOf(mx(x0),my(y1),mx(x1),my(y0)).joinToString(",")
   return (WeatherWidget.FRAMES-1 downTo 0).mapNotNull{i->
    val t=newest.minusSeconds(i*720L)
    runCatching{image("$url&request=GetMap&layers=$layer&styles=${if(snow)"Radar-Snow_14colors" else "Radar-Rain_14colors"}&crs=EPSG:3857&bbox=$box&width=$w&height=$h&format=image/png&transparent=TRUE&time=$t")}.getOrNull()?.let{t.toEpochMilli() to it}
   }
  }
  fun world():List<Pair<Long,Bitmap>>{
   val past=Web.json("https://api.rainviewer.com/public/weather-maps.json").getJSONObject("radar").getJSONArray("past")
   return (max(0,past.length()-WeatherWidget.FRAMES) until past.length()).mapNotNull{i->
    val f=past.getJSONObject(i); val b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    // RainViewer tiles stop at zoom 7.
    val got=spread(android.graphics.Canvas(b),2,smooth()){x,y->image("https://tilecache.rainviewer.com${f.getString("path")}/512/${Z-1}/$x/$y/2/1_1.png")}
    if(got>0)f.getLong("time")*1000 to b else null
   }
  }
  val canada=runCatching{canada()}.getOrDefault(emptyList())
  val source=if(canada.isNotEmpty())"Environment Canada" else "RainViewer"
  val clock=android.text.format.DateFormat.getTimeFormat(c)
  return canada.ifEmpty{world()}.map{(at,radar)->
   val out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888); val cv=android.graphics.Canvas(out); clip(cv,w,h,k)
   cv.drawColor(0xff232629.toInt()); cv.drawBitmap(base,0f,0f,null); cv.drawBitmap(radar,null,android.graphics.RectF(0f,0f,w.toFloat(),h.toFloat()),clear); cv.drawBitmap(labels,0f,0f,null)
   shade(cv,w,k)
   val dot=smooth(); dot.color=-1; cv.drawCircle(w/2f,h/2f,6.5f*k,dot); dot.color=0xff1a73e8.toInt(); cv.drawCircle(w/2f,h/2f,4.5f*k,dot)
   val t=smooth().apply{textSize=12*k;color=-1;typeface=android.graphics.Typeface.DEFAULT_BOLD}
   val s=clock.format(java.util.Date(at)); val tw=t.measureText(s)
   if(h>=70*k){
    cv.drawRoundRect(10*k,h-30*k,26*k+tw,h-9*k,11*k,11*k,smooth().apply{color=0xcc0b2436.toInt()}); cv.drawText(s,18*k,h-15*k,t)
    val a=smooth().apply{textSize=7.5f*k;color=0xccffffff.toInt();textAlign=android.graphics.Paint.Align.RIGHT}
    if(w>=200*k)cv.drawText("$source · Esri",w-12*k,h-10*k,a)
   }
   out
  }
 }
}
