package com.skyglass.weather
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
class WeatherWidget:AppWidgetProvider(){
 override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){renderAll(context);schedule(context);WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<WeatherWorker>().build())}
 companion object{
 fun schedule(c:Context){val req=PeriodicWorkRequestBuilder<WeatherWorker>(30,TimeUnit.MINUTES).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build();WorkManager.getInstance(c).enqueueUniquePeriodicWork("weather-widget",ExistingPeriodicWorkPolicy.KEEP,req)}
 fun renderAll(c:Context){val manager=AppWidgetManager.getInstance(c);val ids=manager.getAppWidgetIds(ComponentName(c,WeatherWidget::class.java));val data=runCatching{JSONObject(Data.prefs(c).getString("cache","")!!)}.getOrNull();val current=data?.optJSONObject("current");val daily=data?.optJSONObject("daily");val hi=daily?.optJSONArray("temperature_2m_max")?.optDouble(0,Double.NaN);val lo=daily?.optJSONArray("temperature_2m_min")?.optDouble(0,Double.NaN);val views=RemoteViews(c.packageName,R.layout.weather_widget);views.setTextViewText(R.id.widget_city,Data.place(c).name.substringBefore(","));views.setTextViewText(R.id.widget_temp,current?.let{"${it.optDouble("temperature_2m").roundToInt()}°"}?:"—");views.setTextViewText(R.id.widget_detail,current?.let{Data.condition(it.optInt("weather_code"))+(if(hi!=null&&!hi.isNaN()&&lo!=null&&!lo.isNaN())" · H:${hi.roundToInt()}° L:${lo.roundToInt()}°" else "")}?:"Open app to refresh");views.setOnClickPendingIntent(R.id.widget_root,PendingIntent.getActivity(c,0,Intent(c,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT));manager.updateAppWidget(ids,views)}
 }
}
class WeatherWorker(c:Context,p:WorkerParameters):Worker(c,p){override fun doWork():Result=try{val place=Data.place(applicationContext);val data=Data.forecast(place);if(place==Data.place(applicationContext)){Data.prefs(applicationContext).edit().putString("cache",data.toString()).apply();WeatherWidget.renderAll(applicationContext)};Result.success()}catch(e:Exception){Result.retry()}}
