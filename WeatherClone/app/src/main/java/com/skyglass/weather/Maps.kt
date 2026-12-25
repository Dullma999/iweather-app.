package com.skyglass.weather

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** The app's pages are served from this address: from a file address the maps may not load weather data. */
private const val HOME = "https://appassets.androidplatform.net/"
private val files = mapOf("/radar.html" to "text/html", "/cameras.html" to "text/html", "/route.html" to "text/html", "/leaflet.js" to "application/javascript", "/leaflet.css" to "text/css")

/** One of the app's own map pages. [script] runs once the page is loaded and again whenever it changes. The page reaches [bridge] as "Android". */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebMap(page: String, script: String, modifier: Modifier = Modifier, bridge: Any? = null) {
    // Raised when Android stops the map's own process, which builds the map again.
    var life by remember { mutableIntStateOf(0) }
    key(life) {
        val latest = remember { arrayOf("", "") } // page and script shown now
        AndroidView(factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.useWideViewPort = true; settings.textZoom = 100
                settings.allowFileAccess = false; settings.allowContentAccess = false; settings.userAgentString = Web.AGENT
                if (bridge != null) addJavascriptInterface(bridge, "Android")
                setBackgroundColor(0xFF10141C.toInt())
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        if (!request.url.toString().startsWith(HOME)) return null
                        val path = request.url.path.orEmpty(); val type = files[path] ?: return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                        return WebResourceResponse(type, "UTF-8", c.assets.open(path.drop(1)))
                    }
                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { life++; return true }
                    override fun onPageFinished(view: WebView, url: String) = view.evaluateJavascript(latest[1], null)
                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) view.loadData("<body style='font-family:sans-serif;background:#0b2433;color:#fff;padding:24px'>The map could not be opened.</body>", "text/html", "utf-8")
                    }
                }
            }
        }, modifier = modifier, onRelease = { it.stopLoading(); it.destroy() }, update = { v ->
            val changed = latest[0] != page; val say = latest[1] != script
            latest[0] = page; latest[1] = script
            if (changed) v.loadUrl(HOME + page) else if (say) v.evaluateJavascript(script, null)
        })
    }
}
/** Runs [block] on the main thread: map pages call from their own. */
fun onMain(block: () -> Unit) { Handler(Looper.getMainLooper()).post(block) }

private fun dataUrl(b: Bitmap) = "data:image/png;base64," + Base64.encodeToString(ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), Base64.NO_WRAP)

/** The whole screen as a radar map. */
@Composable
fun Radar(w: Weather, go: (Int) -> Unit, onLocate: () -> Unit) = FullScreen({ go(0) }) {
    val top = with(LocalDensity.current) { WindowInsets.safeDrawing.getTop(this).toDp().value.toInt() }
    val locate by rememberUpdatedState(onLocate)
    val bridge = remember { object { @JavascriptInterface fun locate() = onMain { locate() } } }
    val snow = remember(w.place) { if (snowy(w.code)) 1 else 0 }
    val script = remember(w) { if (w.ready) "updateWeather(${JSONObject.quote(deg(w.temp))},'${dataUrl(WidgetArt.icon(w.code, w.day))}',${w.offset})" else "" }
    Tabbed(1, go) {
        Box(Modifier.fillMaxSize().then(if (isSideways()) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier)) {
            WebMap("radar.html?lat=${w.place.lat}&lon=${w.place.lon}&clock=${if (w.h24) 24 else 12}&imp=${if (w.imperial) 1 else 0}&snow=$snow&top=$top", script, Modifier.fillMaxSize(), bridge)
            Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 16.dp, top = (top + 10).dp, end = 80.dp).clip(RoundedCornerShape(24.dp)).background(Ink.panel.copy(alpha = .94f)).clickable(onClickLabel = "Choose a city", role = Role.Button) { go(3) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isGpsPlace(w.place.name)) Icon(Sign.pin, "My location", Modifier.padding(end = 6.dp).size(20.dp))
                Text(displayCity(w.place.name), fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
