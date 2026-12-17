# Radar blank-map fix — v3.6.3

## Symptom (v3.6.2, screenshot 2026-12-17)
Precipitation card showed only osmdroid's blank grey loading grid near
Brantford: no streets, no radar colours, no error banner. The missing
error banner means the RainViewer manifest loaded fine — the failure was
the base map tiles, and radar tiles are mostly transparent where there is
no precipitation, so the whole card looked empty.

## Root cause
`TileSourceFactory.MAPNIK` in osmdroid 6.1.x still points at
`http://a/b/c.tile.openstreetmap.org/`. Android blocks cleartext HTTP by
default (targetSdk 35), and the tile server's http -> https redirect is
not followed by osmdroid's tile downloader. Every base tile failed
silently, leaving the grey grid. Setting MAPNIK explicitly in 3.6.2
therefore could not fix it.

## Changes in RadarWebView.kt
1. Base tiles now use a custom `XYTileSource` over
   `https://tile.openstreetmap.org/` with OpenStreetMap attribution shown
   on the map.
2. osmdroid cache is set explicitly to app-private storage
   (`filesDir/osmdroid/tiles`) before the MapView is created, instead of
   `Configuration.load(...)` from preferences, which can restore an old
   unwritable cache path — another cause of the grey grid.
3. User agent identifies the app:
   `SkyGlassWeather/3.6.3 (com.skyglass.weather; Android)`.
4. Only the previous radar overlay is removed when the frame changes,
   instead of every `TilesOverlay`; the city marker is re-added on top.
5. Map zoom is capped at 7, RainViewer's maximum tile zoom. The old code
   clamped the tile z to 7 but left x/y at the higher zoom, producing
   out-of-range tile URLs when zoomed in past 7.
6. Centre/zoom are re-applied after layout (`post { ... }`), attribution
   is a small overlay on the map instead of a footer eating preview
   height, and the MapView gets `onResume()`/`onPause()`.

RainViewer settings were checked against the live API on 2026-12-17:
manifest at `https://api.rainviewer.com/public/weather-maps.json` returns
frames, maximum tile zoom is 7, and colour scheme `2` is Universal Blue,
the scheme the free API serves. Those parts were already correct.

## Not yet verified
This source was not compiled or device-tested in the environment where
the fix was prepared (no Android SDK there). Build with the existing
GitHub Actions workflow (`gradle :app:assembleDebug`), install, and check
the precipitation card. If it is still blank, capture logcat filtered for
`OsmDroid` — tile HTTP errors there will say whether the tile server is
rejecting requests (403, user-agent/policy) or something else is failing.
Also uninstall the old build first, or clear app data, so no stale tile
cache from the http source is reused.

## v3.6.4 — other tile sources + on-map diagnostic
v3.6.3 was built and installed on 2026-12-17; the precipitation card was
still the blank grey grid (new attribution bar visible, so the new build
was running). Added switchable key-free HTTPS base sources, defaulting to
OpenTopoMap, then OSM France, Esri World Street Map, and OpenStreetMap
standard. Tap "Map: <source>" at the top-left of the map to cycle. The
status line under the attribution fetches one sample tile from the
selected source and reports its HTTP code and byte count, so a screenshot
shows whether tiles are blocked or downloaded-but-not-drawn. MapView now
also uses a software layer type, and the city marker has an explicit icon.
CARTO basemaps were not used: they now require an API key.
