package com.skyglass.weather
import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

// Original painterly landscape scenes (day/sunrise/sunset/night),
// embedded as base64 WebP text assets (1600px, quality 72) because the
// repo push path is text-only. Decoded once and cached.
object SceneImages{
 private val images=mutableStateMapOf<String,ImageBitmap>()
 private var started=false
 /** Returns at once. Pictures appear in the map as soon as each is ready, so the first screen never waits. */
 fun load(ctx:Context):Map<String,ImageBitmap>{
  if(started) return images
  started=true; val app=ctx.applicationContext
  for(name in listOf("day","sunrise","sunset","night")) kotlin.concurrent.thread{
   runCatching{
    val bytes=Base64.decode(app.assets.open("scene_$name.b64").use{it.readBytes()},Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap()?.let{b->
     android.os.Handler(android.os.Looper.getMainLooper()).post{images[name]=b}}
   }
  }
  return images
 }
}
