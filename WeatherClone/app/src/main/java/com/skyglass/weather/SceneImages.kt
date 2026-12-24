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
 @Synchronized fun load(ctx:Context):Map<String,ImageBitmap>{
  cache?.let{return it}
  val out=java.util.concurrent.ConcurrentHashMap<String,ImageBitmap>()
  // One thread each: the first screen waits for these.
  listOf("day","sunrise","sunset","night").map{name->kotlin.concurrent.thread{
   runCatching{
    val b64=ctx.assets.open("scene_$name.b64").bufferedReader().readText()
    val bytes=Base64.decode(b64,Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.let{out[name]=it.asImageBitmap()}
   }
  }}.forEach{it.join()}
  cache=out; return out
 }
}
