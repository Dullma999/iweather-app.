# GlassSky Weather v3 (Android)

Location cards are a little smaller; My Location is always pinned at the top and never saved/duplicated; saved cities are deduped by rounded coordinates and name with stable order (GPS auto-locate no longer adds duplicates).

Premium glass metric boxes like the approved preview (deep teal gradient, cyan edge, gauges/graphs per metric, no scene/snow/rain inside boxes). Stale-cache watchdog refreshes >30-minute data while the app stays open and Updated shows the shown city's cache time. Radar opens on observed RainViewer precipitation (colours immediately); forecast grid is smaller, checked and retried instead of sticking on loading. Snow always cm, rain always mm in hourly/10-day/precipitation tile/details/widget. Info-tile text wraps instead of truncating.

Native Kotlin/Jetpack Compose weather app. iPhone-inspired design, not an Apple product.

## v3
- Embedded interactive precipitation radar inside the app, using Android WebView + Leaflet, OpenStreetMap base tiles and RainViewer historical radar tiles.
- Radar zoom, pan, time slider, play/pause, selected-location marker, and in-app close.
- Approximate moon phase and illumination.
- Animated sky, hourly and 10-day forecasts, location search/GPS, air quality, wind compass, forecast detail cards and Android widget retained from v2.

## Limits
- Radar requires internet and the external RainViewer, OpenStreetMap and unpkg services. Recent observed frames only; **no reliable future radar prediction** is included.
- Moon calculations are approximate, moonrise is not provided.
- Severe weather alerts and dedicated native map tiles are not implemented. The app does not duplicate Apple's proprietary assets or Apple Weather data.
- No APK is bundled; build and device runtime have not been verified in this environment.

## GitHub Actions
Upload this ZIP at repository root. In `.github/workflows/build.yml` set the extract step to `run: unzip -o GlassSky_Weather_v3.zip`. Keep `working-directory: WeatherClone`. GitHub Actions compiles with Gradle 8.9 and JDK 17.


Custom purple-blue launcher icon: app/src/main/res/mipmap-*/ic_launcher.png. AndroidManifest.xml references @mipmap/ic_launcher.

## Version 3.1 fixes
- White text across the entire weather screen (including hero and forecast cards).
- Reduced excessive blank space below the current conditions.
- Replaced fragile Leaflet/RainViewer dependency chain with an embedded Windy precipitation radar, including zoom, timeline and loading/error state.
- Retains custom launcher icon and all existing weather cards.
- Radar requires internet and is provided by Windy. Forecast availability depends on the provider.
- Not yet compiled or device-tested.

## v3.3
HorizontalPager for city navigation; persistent ordered cities. Radar browser fallback always available. Radar map is third-party and needs connection; verify in app.


## v3.4 radar
The precipitation card now renders an actual map using OpenStreetMap tiles and RainViewer's public historical radar frames. Expand opens the same map with animation controls. Internet access and availability of the public radar service are required. This is observed precipitation radar, **not** a future snow forecast or road-safety guarantee. An external Windy backup is available in expanded mode.

This source has not been compiled or tested on a physical device.
