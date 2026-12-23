package com.skyglass.weather

import android.annotation.SuppressLint
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Precipitation radar map: bundled Leaflet (assets/leaflet.js) in a WebView.
 *
 * The previous native osmdroid map never drew base tiles on the test device
 * even though tile URLs returned HTTP 200, so the map now runs on the
 * WebView network stack instead. Leaflet is bundled in assets (no CDN),
 * base-map sources are switchable, and official MSC GeoMet weather frames
 * are selected using the provider's advertised availability times.
 */
@SuppressLint("SetJavaScriptEnabled")
@Suppress("UNUSED_PARAMETER")
@Composable
fun RadarWebView(lat:Double, lon:Double, modifier:Modifier=Modifier, preview:Boolean=false, temp:Int?=null, symbol:String="", seedJson:String?=null, tzOffsetSec:Int?=null) {
    var loadedFor by remember { mutableStateOf<Triple<Double,Double,Boolean>?>(null) }
    AndroidView(
        factory={ ctx ->
            WebView(ctx).apply {
                if(preview){
                    var lastVisible:Boolean?=null
                    val check=android.view.ViewTreeObserver.OnScrollChangedListener {
                        val visible=isShown && getGlobalVisibleRect(android.graphics.Rect())
                        if(lastVisible!=visible){
                            lastVisible=visible
                            evaluateJavascript("window.__visible&&window.__visible($visible)",null)
                        }
                    }
                    addOnAttachStateChangeListener(object:android.view.View.OnAttachStateChangeListener{
                        override fun onViewAttachedToWindow(v:android.view.View){v.viewTreeObserver.addOnScrollChangedListener(check)}
                        override fun onViewDetachedFromWindow(v:android.view.View){if(v.viewTreeObserver.isAlive)v.viewTreeObserver.removeOnScrollChangedListener(check)}
                    })
                }
                settings.javaScriptEnabled=true
                settings.domStorageEnabled=true
                // Do NOT use wide viewport / overview mode: inside the 240dp
                // preview card they lay the page out far taller than the
                // visible card, so the map centre, marker, attribution and
                // status line all render below the clipped area and only the
                // top-left Map button shows. Lay out at the real card size.
                // Full-screen: honour the viewport meta (width=device-width) so CSS
                // px map to dp and UI text renders at real size. Without wide
                // viewport the page lays out ~3x wider and scales down, making
                // legend/bar text tiny. Preview card keeps the old behaviour.
                settings.useWideViewPort=!preview
                settings.loadWithOverviewMode=false
                settings.textZoom=100
                // Serve bundled assets from an HTTPS origin. Android's file:// origin
                // blocks cross-origin fetches by default (including GeoMet capabilities).
                settings.allowFileAccess=false
                settings.allowContentAccess=false
                settings.userAgentString="GlassSkyWeather/" + BuildConfig.VERSION_NAME + " (+https://github.com/Dullma999/iweather-app.)"
                webViewClient=object : WebViewClient() {
                    override fun shouldInterceptRequest(view:WebView, request:WebResourceRequest):WebResourceResponse? {
                        val uri=request.url
                        if(uri.scheme!="https" || uri.host!="appassets.androidplatform.net") return null
                        val asset=when(uri.path) {
                            "/radar/radar.html" -> "radar.html" to "text/html"
                            "/radar/leaflet.js" -> "leaflet.js" to "application/javascript"
                            "/radar/leaflet.css" -> "leaflet.css" to "text/css"
                            else -> return WebResourceResponse("text/plain","utf-8",404,"Not Found",emptyMap(),java.io.ByteArrayInputStream(ByteArray(0)))
                        }
                        return WebResourceResponse(asset.second,"UTF-8",ctx.assets.open(asset.first))
                    }
                    override fun onPageFinished(view:WebView, url:String) {
                        if(preview)view.evaluateJavascript("window.__visible&&window.__visible("+view.getGlobalVisibleRect(android.graphics.Rect())+")",null)
                        view.evaluateJavascript("window.__skyglassResize&&window.__skyglassResize()",null)
                    }
                    override fun onReceivedError(view:WebView, request:WebResourceRequest, error:WebResourceError) {
                        if(request.isForMainFrame) {
                            view.loadData("<body style='font-family:sans-serif;background:#dfe8f2;padding:16px'>Map page failed to load: "+error.description+"</body>","text/html","utf-8")
                        }
                    }
                }
                setBackgroundColor(0xFF0B1220.toInt())
                layoutParams=android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                // The card is inside a scrolling column, so the WebView can
                // be laid out after the page first renders. Tell Leaflet to
                // re-measure whenever our size actually changes.
                addOnLayoutChangeListener { v,left,top,right,bottom,ol,ot,or,ob ->
                    if(right-left!=or-ol || bottom-top!=ob-ot) {
                        (v as WebView).evaluateJavascript("window.__skyglassResize&&window.__skyglassResize()",null)
                    }
                }
            }
        },
        update={ view ->
            val imp=Units.imperial(view.context)
            val clock=if(android.text.format.DateFormat.is24HourFormat(view.context)) 24 else 12
            val save=if(Data.prefs(view.context).getBoolean("radar_save",false)) 1 else 0
            val last=loadedFor
            if(last==null || kotlin.math.abs(last.first-lat)>0.01 || kotlin.math.abs(last.second-lon)>0.01 || last.third!=imp) {
                loadedFor=Triple(lat,lon,imp)
                view.loadUrl("https://appassets.androidplatform.net/radar/radar.html?clock=$clock&save=$save&lat=$lat&lon=$lon&preview=${if(preview) 1 else 0}&imp=${if(imp) 1 else 0}&temp=${temp?:""}&tzoff=${tzOffsetSec?:""}&sym="+android.net.Uri.encode(symbol))
            }else if(temp!=null){
                view.evaluateJavascript("window.updateWeather&&window.updateWeather($temp,"+org.json.JSONObject.quote(symbol)+")",null)
            }
        },
        modifier=modifier,
        onRelease={ view -> view.stopLoading(); view.destroy() }
    )
}

/**
 * Build the 12h forecast-grid seed from forecasts ALREADY loaded/cached
 * in the app (the multi-location batch for saved cities + My Location).
 * Opening the radar must not fire another Open-Meteo request — that is
 * what produced HTTP 429 on the 12h grid. Only cities sharing the centre
 * city's UTC offset are included so hourly indices line up in absolute
 * time; values are normalised to metric (the page converts for display).
 */
fun buildRadarSeed(ctx:Context, center:Place, cities:List<Place>):String? {
    val centerData=Data.cached(ctx,center) ?: return null
    val ch=centerData.optJSONObject("hourly") ?: return null
    val timesArr=ch.optJSONArray("time") ?: return null
    val offset=centerData.optLong("utc_offset_seconds",0L)
    val nowHour=centerData.optJSONObject("current")?.optString("time")?.take(13) ?: return null
    var start=-1
    for(i in 0 until timesArr.length()){ if(timesArr.optString(i).take(13)>=nowHour){ start=i; break } }
    if(start<1) start=1
    val from=start-1; val to=minOf(timesArr.length(),start+15)
    if(to-from<4) return null
    val imp=Units.imperial(ctx)
    fun epoch(iso:String):Long = runCatching{
        java.time.LocalDateTime.parse(iso.take(16)).toEpochSecond(java.time.ZoneOffset.UTC)-offset
    }.getOrDefault(0L)
    val times=JSONArray(); for(i in from until to) times.put(epoch(timesArr.optString(i)))
    val points=JSONArray()
    val vars=JSONObject()
    val series=mapOf("temp" to "temperature_2m","precip" to "precipitation",
        "snow" to "snowfall","wind" to "wind_speed_10m","gust" to "wind_gusts_10m")
    val varArrays=series.keys.associateWith{ JSONArray() }
    val ordered=(listOf(center)+cities).distinctBy{ "${it.lat},${it.lon}" }
    var count=0
    for(city in ordered){
        if(count>=30) break
        if(kotlin.math.abs(city.lat-center.lat)>4.0||kotlin.math.abs(city.lon-center.lon)>5.0) continue
        val d=if(city.lat==center.lat&&city.lon==center.lon) centerData else Data.cached(ctx,city) ?: continue
        if(d.optLong("utc_offset_seconds",Long.MIN_VALUE)!=offset) continue
        val h=d.optJSONObject("hourly") ?: continue
        if((h.optJSONArray("time")?.length()?:0)<to) continue
        points.put(JSONObject().put("lat",city.lat).put("lon",city.lon))
        for((name,key) in series){
            val a=h.optJSONArray(key); val out=JSONArray()
            for(i in from until to){
                var v=a?.optDouble(i,Double.NaN) ?: Double.NaN
                if(!v.isNaN()&&imp){ v=when(name){ "temp"->(v-32)*5/9; "wind","gust"->v/0.621371; else->v } }
                out.put(if(v.isNaN()) JSONObject.NULL else v)
            }
            varArrays.getValue(name).put(out)
        }
        count++
    }
    if(count==0) return null
    for((name,arr) in varArrays) vars.put(name,arr)
    vars.put("aqi",JSONArray())
    return JSONObject().put("points",points).put("times",times)
        .put("startIdx",1).put("vars",vars).put("source","loaded forecast").toString()
}

