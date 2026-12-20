package com.skyglass.weather
import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

// Original painterly landscape scenes (day/sunrise/sunset/night),
// embedded as base64 WebP text assets (1600px, quality 72) because the
// repo push path is text-only. Decoded once and cached.
object SceneImages{
 private var cache:Map<String,ImageBitmap>?=null
 fun load(ctx:Context):Map<String,ImageBitmap>{
  cache?.let{return it}
  val out=mutableMapOf<String,ImageBitmap>()
  for(name in listOf("day","sunrise","sunset","night")){
   runCatching{
    val b64=ctx.assets.open("scene_$name.b64").bufferedReader().readText()
    val bytes=Base64.decode(b64,Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.let{out[name]=it.asImageBitmap()}
   }
  }
  cache=out; return out
 }
}
