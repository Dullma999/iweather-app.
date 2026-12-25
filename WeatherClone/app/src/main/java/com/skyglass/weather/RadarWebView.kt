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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
private val warmed=HashMap<String,Long>()
/** The dashboard fetches the full radar page's pictures in advance (about 1.5 MB):
 *  only on a connection without a data limit, and once per place per half hour. */
private fun mayWarm(c:android.content.Context,lat:Double,lon:Double):Boolean {
    val cm=c.getSystemService(android.net.ConnectivityManager::class.java)
    if(cm==null || cm.isActiveNetworkMetered) return false
    val key=Data.placeKey(lat,lon); val now=System.currentTimeMillis()
    if(now-(warmed[key]?:0L)<1800000L) return false
    warmed[key]=now; return true
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RadarWebView(lat:Double, lon:Double, modifier:Modifier=Modifier, preview:Boolean=false, temp:Int?=null, symbol:String="", tzOffsetSec:Int?=null) {
    // Bumped when Android kills the map's renderer, which rebuilds the WebView.
    var renderer by remember { mutableIntStateOf(0) }
    key(renderer) {
    var loadedFor by remember { mutableStateOf<Triple<Double,Double,Boolean>?>(null) }
    // The page may open before the forecast has loaded: temperature and the
    // city's timezone are sent again on every change and after each page load.
    val latest=remember { arrayOf("") }
    val covered=preview && openPages>0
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
                    override fun onRenderProcessGone(view:WebView, detail:android.webkit.RenderProcessGoneDetail):Boolean {
                        renderer++
                        return true
                    }
                    override fun onPageFinished(view:WebView, url:String) {
                        view.evaluateJavascript(latest[0],null)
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
                val warm=if(preview && mayWarm(view.context,lat,lon)) 1 else 0
                view.loadUrl("https://appassets.androidplatform.net/radar/radar.html?clock=$clock&save=$save&lat=$lat&lon=$lon&preview=${if(preview) 1 else 0}&warm=$warm&imp=${if(imp) 1 else 0}&temp=${temp?:""}&tzoff=${tzOffsetSec?:""}&sym="+android.net.Uri.encode(symbol))
            }
            latest[0]="window.updateWeather&&window.updateWeather(${temp?:"null"},"+org.json.JSONObject.quote(symbol)+",${tzOffsetSec?:"null"})"+
                (if(preview) ";window.__covered&&window.__covered($covered)" else "")
            view.evaluateJavascript(latest[0],null)
        },
        modifier=modifier,
        onRelease={ view -> view.stopLoading(); view.destroy() }
    )
    }
}
