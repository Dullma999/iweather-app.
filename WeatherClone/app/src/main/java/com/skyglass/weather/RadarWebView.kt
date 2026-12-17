package com.skyglass.weather

import android.content.Intent
import android.net.Uri
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.util.GeoPoint
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.util.Date

private data class RadarFrame(val path:String, val timestamp:Long)
private data class RadarManifest(val host:String, val frames:List<RadarFrame>)

/**
 * Base map tiles over HTTPS.
 *
 * Do NOT use TileSourceFactory.MAPNIK here: in osmdroid 6.1.x that source
 * still points at http://a/b/c.tile.openstreetmap.org/. Android blocks
 * cleartext HTTP by default, and the tile server's http -> https redirect
 * is not followed by osmdroid's downloader, so every base tile fails
 * silently and the map renders as the blank grey loading grid.
 */
private class BaseSource(
    val label:String,
    val attribution:String,
    val tileSource:OnlineTileSourceBase,
    val sampleUrl:(Int,Int,Int)->String
)

/**
 * Switchable base-map sources, all HTTPS and key-free. OpenTopoMap is the
 * default because tile.openstreetmap.org tiles were still not loading on
 * the test device in v3.6.3. Tap the "Map:" button on the map to cycle
 * through the others; the status line under the attribution reports the
 * HTTP result of one sample tile from the selected source, so a blank map
 * screenshot shows whether tiles are being blocked or just not drawn.
 */
private val baseSources = listOf(
    BaseSource(
        "OpenTopoMap",
        "© OpenStreetMap contributors, SRTM · © OpenTopoMap (CC-BY-SA)",
        XYTileSource(
            "OpenTopoMap",
            0, 17, 256, ".png",
            arrayOf(
                "https://a.tile.opentopomap.org/",
                "https://b.tile.opentopomap.org/",
                "https://c.tile.opentopomap.org/"
            ),
            "© OpenStreetMap contributors, SRTM · © OpenTopoMap (CC-BY-SA)"
        )
    ) { z,x,y -> "https://a.tile.opentopomap.org/$z/$x/$y.png" },
    BaseSource(
        "OSM France",
        "© OpenStreetMap contributors",
        XYTileSource(
            "OSMFrance",
            0, 19, 256, ".png",
            arrayOf(
                "https://a.tile.openstreetmap.fr/osmfr/",
                "https://b.tile.openstreetmap.fr/osmfr/",
                "https://c.tile.openstreetmap.fr/osmfr/"
            ),
            "© OpenStreetMap contributors"
        )
    ) { z,x,y -> "https://a.tile.openstreetmap.fr/osmfr/$z/$x/$y.png" },
    BaseSource(
        "Esri Street",
        "Esri, HERE, Garmin · © OpenStreetMap contributors",
        object : OnlineTileSourceBase(
            "EsriWorldStreetMap",
            0, 19, 256, ".png",
            arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/")
        ) {
            // Esri tile URLs are {z}/{y}/{x}, in that order.
            override fun getTileURLString(tileIndex:Long):String {
                val z=org.osmdroid.util.MapTileIndex.getZoom(tileIndex)
                val x=org.osmdroid.util.MapTileIndex.getX(tileIndex)
                val y=org.osmdroid.util.MapTileIndex.getY(tileIndex)
                return "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$z/$y/$x"
            }
        }
    ) { z,x,y -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$z/$y/$x" },
    BaseSource(
        "OpenStreetMap",
        "© OpenStreetMap contributors",
        XYTileSource(
            "OpenStreetMap",
            0, 19, 256, ".png",
            arrayOf("https://tile.openstreetmap.org/"),
            "© OpenStreetMap contributors"
        )
    ) { z,x,y -> "https://tile.openstreetmap.org/$z/$x/$y.png" }
)

/** One sample tile request, so the map itself can report tile HTTP status. */
private fun checkTile(source:BaseSource, lat:Double, lon:Double):String {
    val z=6
    val n=1 shl z
    val x=((lon+180.0)/360.0*n).toInt().coerceIn(0,n-1)
    val latRad=Math.toRadians(lat)
    val y=((1.0-Math.log(Math.tan(latRad)+1.0/Math.cos(latRad))/Math.PI)/2.0*n).toInt().coerceIn(0,n-1)
    val conn=(URL(source.sampleUrl(z,x,y)).openConnection() as HttpURLConnection)
    conn.connectTimeout=10000; conn.readTimeout=10000
    conn.setRequestProperty("User-Agent","SkyGlassWeather/3.6.6 (com.skyglass.weather; Android)")
    return try {
        val code=conn.responseCode
        val bytes=if(code in 200..299) conn.inputStream.use { it.readBytes().size } else 0
        "Tiles: ${source.label} HTTP $code" + if(bytes>0) " · $bytes bytes" else ""
    } catch(e:Exception) {
        "Tiles: ${source.label} failed: ${e.javaClass.simpleName} ${e.message ?: ""}".trim()
    } finally { conn.disconnect() }
}

private fun readRadar():RadarManifest {
    val conn=(URL("https://api.rainviewer.com/public/weather-maps.json").openConnection() as HttpURLConnection)
    conn.connectTimeout=10000; conn.readTimeout=10000
    conn.setRequestProperty("User-Agent","SkyGlassWeather/3.6.6 (com.skyglass.weather; Android)")
    try {
        if(conn.responseCode !in 200..299) error("Radar service HTTP ${conn.responseCode}")
        val json=JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
        val host=json.getString("host").trimEnd('/')
        val arr=json.getJSONObject("radar").getJSONArray("past")
        val frames=(0 until arr.length()).map { i ->
            val o=arr.getJSONObject(i); RadarFrame(o.getString("path"),o.getLong("time"))
        }
        if(frames.isEmpty()) error("No radar observations available")
        return RadarManifest(host,frames)
    } finally { conn.disconnect() }
}

/** Fully native map: osmdroid base tiles + RainViewer PNG radar tiles. No WebView. */
@Composable
fun RadarWebView(lat:Double, lon:Double, modifier:Modifier=Modifier, preview:Boolean=false) {
    val context=LocalContext.current
    var manifest by remember { mutableStateOf<RadarManifest?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var map by remember { mutableStateOf<MapView?>(null) }
    var radarOverlay by remember { mutableStateOf<TilesOverlay?>(null) }
    var marker by remember { mutableStateOf<Marker?>(null) }
    var sourceIndex by remember { mutableIntStateOf(0) }
    var tileStatus by remember { mutableStateOf("Tiles: checking…") }
    LaunchedEffect(Unit) {
        while(true) {
            try {
                val response=withContext(Dispatchers.IO){readRadar()}
                manifest=response; index=response.frames.lastIndex; error=null
            } catch(e:Exception) { error=e.message ?: "Radar service unavailable" }
            delay(300000)
        }
    }
    LaunchedEffect(playing,manifest) {
        while(playing && manifest!=null) {
            delay(900)
            index=(index+1)%(manifest?.frames?.size ?: 1)
        }
    }
    LaunchedEffect(map,manifest,index) {
        val view=map ?: return@LaunchedEffect
        val m=manifest ?: return@LaunchedEffect
        val frame=m.frames.getOrNull(index) ?: return@LaunchedEffect
        // Tile URL uses the current frame path supplied by the official API.
        // RainViewer free tiles stop at zoom 7, and the map is capped at 7
        // below, so the requested z/x/y are always valid as-is. (Clamping z
        // alone, as before, left x/y out of range when zoomed past 7.)
        val source=object : OnlineTileSourceBase("RainViewer-${frame.timestamp}",0,7,256,".png", arrayOf(m.host+frame.path+"/256/")) {
            override fun getTileURLString(tileIndex:Long):String {
                val z=org.osmdroid.util.MapTileIndex.getZoom(tileIndex)
                val x=org.osmdroid.util.MapTileIndex.getX(tileIndex)
                val y=org.osmdroid.util.MapTileIndex.getY(tileIndex)
                // Colour scheme 2 = Universal Blue, the scheme the free
                // RainViewer API serves.
                return m.host+frame.path+"/256/$z/$x/$y/2/1_1.png"
            }
        }
        // Remove only the radar overlay we added last time. Removing every
        // TilesOverlay risks taking the base-map tile layer with it.
        radarOverlay?.let { view.overlays.remove(it); it.onDetach(view) }
        val provider=MapTileProviderBasic(context,source)
        val overlay=TilesOverlay(provider,context).apply { loadingBackgroundColor=android.graphics.Color.TRANSPARENT; loadingLineColor=android.graphics.Color.TRANSPARENT }
        view.overlays.add(overlay)
        radarOverlay=overlay
        // Keep the location marker drawn above the radar layer.
        marker?.let { view.overlays.remove(it); view.overlays.add(it) }
        view.invalidate()
    }
    LaunchedEffect(map,sourceIndex) {
        val view=map ?: return@LaunchedEffect
        view.setTileSource(baseSources[sourceIndex].tileSource)
        view.invalidate()
    }
    LaunchedEffect(sourceIndex,lat,lon) {
        tileStatus="Tiles: checking ${baseSources[sourceIndex].label}…"
        tileStatus=withContext(Dispatchers.IO){ checkTile(baseSources[sourceIndex],lat,lon) }
    }
    // Capture the view instance: reading the `map` state inside onDispose
    // would pause/detach the LIVE map when the key changes null -> view,
    // which killed base-tile downloading while later-added radar worked.
    DisposableEffect(map) {
        val view=map
        view?.onResume()
        onDispose { view?.onPause(); view?.onDetach() }
    }
    Column(modifier) {
        Box(Modifier.weight(1f)) {
            AndroidView(factory={ ctx ->
                // Configure osmdroid before creating the MapView. Set the
                // cache to app-private storage explicitly instead of
                // Configuration.load(...) from preferences, which can restore
                // an old, unwritable cache path; with nowhere writable to
                // cache tiles, osmdroid shows the grey grid and no map.
                // The user agent must identify this app to the tile server.
                val basePath=File(ctx.filesDir,"osmdroid").apply { mkdirs() }
                Configuration.getInstance().apply {
                    userAgentValue="SkyGlassWeather/3.6.6 (com.skyglass.weather; Android)"
                    osmdroidBasePath=basePath
                    osmdroidTileCache=File(basePath,"tiles").apply { mkdirs() }
                }
                MapView(ctx).apply {
                    setTileSource(baseSources[0].tileSource)
                    // osmdroid tile drawing is unreliable with hardware
                    // acceleration on some devices; draw in software.
                    setLayerType(View.LAYER_TYPE_SOFTWARE,null)
                    setMultiTouchControls(true)
                    setUseDataConnection(true)
                    minZoomLevel=3.0
                    // RainViewer radar tiles only go to zoom 7.
                    maxZoomLevel=7.0
                    controller.setZoom(7.0)
                    controller.setCenter(GeoPoint(lat,lon))
                    // Re-apply after layout, in case the centre set before
                    // the view was measured did not stick.
                    post {
                        controller.setZoom(7.0)
                        controller.setCenter(GeoPoint(lat,lon))
                    }
                    val cityMarker=Marker(this).apply { position=GeoPoint(lat,lon); title="Selected city"; setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_BOTTOM); icon=ctx.getDrawable(android.R.drawable.ic_menu_mylocation) }
                    overlays.add(cityMarker)
                    marker=cityMarker
                    onResume()
                }.also { map=it }
            },update={ view ->
                if(kotlin.math.abs(view.mapCenter.latitude-lat)>5 || kotlin.math.abs(view.mapCenter.longitude-lon)>5) {
                    view.controller.setCenter(GeoPoint(lat,lon))
                }
            },modifier=Modifier.fillMaxSize())
            if(manifest==null || error!=null) {
                Surface(color=Color(0xE620304B),modifier=Modifier.fillMaxWidth()) {
                    Text(if(error!=null) "Radar unavailable: $error" else "Loading precipitation radar…",Modifier.padding(8.dp),color=Color.White)
                }
            }
            Text(
                baseSources[sourceIndex].attribution + " · Radar © RainViewer\n" + tileStatus,
                color=Color.White,
                fontSize=9.sp,
                modifier=Modifier.align(Alignment.BottomStart)
                    .background(Color(0xAA14274C))
                    .padding(horizontal=6.dp, vertical=2.dp)
            )
            TextButton(
                onClick={ sourceIndex=(sourceIndex+1)%baseSources.size },
                modifier=Modifier.align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(Color(0xDD183A66),androidx.compose.foundation.shape.RoundedCornerShape(9.dp))
            ) { Text("Map: " + baseSources[sourceIndex].label + " ⇄",color=Color.White,fontSize=11.sp) }
        }
        if(!preview) {
            val frames=manifest?.frames.orEmpty()
            Row(Modifier.fillMaxWidth().padding(4.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick={playing=!playing},enabled=frames.size>1){Text(if(playing) "Pause" else "Play",color=Color.White)}
                Text(frames.getOrNull(index)?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it.timestamp*1000)) } ?: "No radar frames",color=Color.White,modifier=Modifier.padding(top=14.dp))
                TextButton(onClick={
                    context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.windy.com/-Weather-radar-radar?radar,$lat,$lon,7")))
                }){Text("Backup",color=Color.White)}
            }
            if(frames.size>1) Slider(value=index.toFloat(),onValueChange={index=it.toInt()},valueRange=0f..frames.lastIndex.toFloat(),steps=(frames.size-2).coerceAtLeast(0))
            Text("Observed radar only · No future forecast",color=Color.White.copy(alpha=.8f),modifier=Modifier.padding(horizontal=6.dp, vertical=2.dp))
        }
    }
}
