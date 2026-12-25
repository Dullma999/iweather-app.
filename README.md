# GlassSky Weather

**Latest: v3.20.65** (versionCode 124) · Android · Kotlin / Jetpack Compose · MIT license · package `com.skyglass.weather`

A free, open-source, iOS-Weather-style Android app with everything real — no fake data. Animated painterly lake scene driven by each city's real sunrise/sunset and condition (sun glare + lake reflection, visible cloud layer, snow, rain, fog, thunder), transparent glass cards, and tap-anything detail sheets.

## What changed in the latest release (v3.20.65)

- **Faster:** the app opens without waiting for its scene pictures, refreshing many cities no longer stutters, the city list scrolls smoothly, and swiping between cities does less work.
- **Less battery:** the sky is drawn at a sensible rate and rests when cards cover it, and the phone is only woken for widgets if you have one.
- **Less data:** the radar page is only fetched in advance on connections without a data limit, cameras are checked less often, and nothing is downloaded twice at launch.
- **Replay** covers the whole day even while you watch a camera, and saved pictures have a size limit. Camera pictures never delay weather alerts.
- The station temperature no longer jumps when one check fails, "Rain starting in" counts down, and a district such as Scarborough keeps its own name in search.

## v3.20.64

- **Cameras:** Replay plays the pictures saved from a camera as a clip. Video plays more reliably, falls back to the picture, and each camera keeps its own player. The map no longer jumps, only cameras within 250 km are listed, and nothing downloads in the background except one picture per check of cameras you starred.
- **Rain totals:** showers are now included. Before, a day of heavy showers could show only a few millimetres.
- **Forecast models:** days and values a model does not provide are left out or shown as "—", never as 0. The ECMWF AI model works again.
- **Alerts:** a neighbouring area's alert can no longer hide the real alert for a saved city. Rain and snow notifications cover all saved cities when that is turned on. Tapping a notification opens its city.
- **Driving Mode:** never says "Clear" when alerts could not be checked, no old GPS speed, working bottom buttons, and no crash on Android 8 and 9.
- **Freezing rain and freezing drizzle** are named as such everywhere.
- **Location:** the My Location card always works, and a late GPS fix no longer pulls you off the city you chose.
- **Current conditions** refresh every 15 minutes while the app stays open.
- **Route planner:** alerts are checked along the whole route.
- Fixed dew point, day comparisons in US units, 12-hour times, night icons, all forecast days in the day page, rotation, and Delete all data.

## v3.20.63

- Radar no longer stops to buffer before every frame. The whole loop loads together, then plays from memory.
- Radar opens faster: the Dashboard fetches your radar loop in advance (not in the radar's data-saving mode).
- The Dashboard radar card loads before you scroll to it, and the Radar page opens already playing until you pause it.
- An hour the provider can't deliver is skipped instead of stopping playback.

## v3.20.62

- Removed the unneeded Done button from 14 Days and Radar.
- Swiping between cities no longer shows the old city's weather on the new page.
- Driving Mode: wind and gust tiles no longer cut off "km/h".
- Smoother: the animated sky takes less work to draw, saved cities open without a pause, and a swipe shows the next city's real page as it slides in.
- Tap Air Quality on 14 Days or the Dashboard for details: main pollutant, each pollutant's level, health advice and the forecast.
- Weather alerts are slim rows, worst first. Tap one to read it.
- Dashboard: cards that repeated each other are merged (road conditions, sun and moon, cameras, stops, air quality).
- The big temperature fades out under the city name instead of being cut off.

## v3.20.61

- **Settings:** rebuilt as a short grouped page that shows your current choices, with one page per topic and a clear warning when Android blocks notifications.
- **Widgets:** no animation timer when nothing is moving, which saves battery.

## v3.20.60

- **Widgets:** all 19 widgets redesigned. They resize from 1×1 to a full dashboard, with real scenes, moving rain and snow, a moving radar loop and a refresh button on most larger sizes.
- **Radar:** the past hour of observed radar plus the next hour, hourly layers that always play, and sharper images.
- **Notifications:** rain and snow start/end times are correct, the same event is not repeated, alerts show their details and clear themselves when they end, and alerts for neighbouring areas are marked "nearby" in the app.
- **Air quality:** the home screen request works again.
- **Fixes:** bottom tabs no longer cut off, AQI above 300 labelled Hazardous, 24-hour sunrise and sunset times, correct rain and snow icons, and weather saved separately for each city.

## v3.20.56

Since v3.20.35, this release rolls up the v3.20.36-v3.20.56 work:

- **Widgets:** the 4x2 widget now shows the real city name and live condition text, uses a frosted-glass look with a live scene, and refreshes after installs and app updates; widget preview images were added and the selected widget city is retained.
- **Notifications and alerts:** real Environment Canada alerts are used for Canadian locations, alert notifications are clearer and open the app, the daily notification is back, and the notification-permission callback was restored.
- **Forecast and data:** daily rows show the real Environment Canada forecast text, alerts have real detail, the precipitation map is back, provider data no longer falls back to a default city, and failed loads retry automatically.
- **Polish and reliability:** cleaner icons, an aurora scene behind the city list, steadier weather scenes, fewer jitters and crashes, and an updated-x-min-ago label so freshness is visible.
- **Radar, GPS and widget manager:** precipitation radar with Canadian, US and global sources, GPS location fixes, new snow and dashboard widgets with a widget manager, and provider-accuracy and crash fixes.

## Features

- **Home:** left hero (pin + city, big temp, condition, H/L, feels-like), swipe-up parallax into a compact top bar, hourly Conditions/Precipitation/Wind switch that also changes the 10-day forecast, graph scrubbing, premium glass metric boxes (wind compass, humidity, visibility, pressure, UV, cloud, dew point, rain chance) with no weather effects inside.
- **Real observed conditions:** Environment Canada nearest station always shown in Canada with station name + distance (condition/temp blended within 75 km), RainViewer radar-nowcast check, EC + NWS alerts, background alert notifications every 30 min.
- **Radar map:** dark basemap with city labels, 1 h of observed Environment Canada radar plus the next hour, 12 h forecast, and rain/snow/ice, temperature, fog and other layers with legends.
- **Locations:** scene-backed cards with live temp/H-L, My Location pinned on top (never duplicated), swipe delete, drag reorder, worldwide city/village search, instant cache-first city swipe (one multi-location request for all cities, no rate-limit storms).
- **Trucker tools:** driving mode, highway cameras (Ontario 511 + keyless feeds), winter driving index, black-ice, snow squall/whiteout and empty-trailer wind-gust warnings, Confederation Bridge live status for PEI locations, route + sleep-stop planner, border weather.
- **Widgets:** 19 live widgets that fit any size from 1×1 to a full dashboard (current, hourly, daily, clock, radar loop, camera, driving, snow, bridge, air quality, sun/moon), with per-widget city or **My Location (follows GPS)** and Live scene, Glass, Solid or Clear style.
- **Settings:** units (snow always cm, rain always mm), **backup/import saved cities** (JSON file or shareable text), alerts, sources/About.
- **Data:** Open-Meteo, Environment Canada, RainViewer, NASA GIBS, Ontario/NB 511, NOAA aurora — all real, credited in Settings → About.

## What's new

v3.20.35: clean home — page dots max 3, show on swipe then fade, no bottom-menu overlap; search/compact-header spacing and observed-line wrapping fixed; bottom labels and card padding fixed; Precipitation box directly below radar; radar source strip removed (sources in Settings → About); Winter Driving small tap-to-expand tile closed by default; Insights and Road Conditions 511 boxes removed. Widgets: Weather + Clock (2×2, 4×1, 4×2), Current weather (2×1, 2×2, 4×1), Current + forecast (4×2), plus hourly, radar, driving, Confederation Bridge (PEI), air quality and sun/moon options — My Location (follows GPS) default for every widget. v3.20.34: radar fix — heat canvas moved into its own pane below city labels (was covering the map, burying labels and washing colours grey), dark basemap filter, small legend, temp pill offset above the point, capped/interpolated coloured 12h precip blobs (snow counts toward precip colour), smoother playback; widget config My Location (follows GPS) first with GPS refresh in worker; Environment Canada observed station always shown in Canada with distance (condition/temp blended only within 75 km). v3.20.33: Settings backup — export saved cities as a JSON file or shareable text, import from file or pasted text with dedupe (backup before uninstall/switching phones); widget picker previews now show the real glass design for all 7 widgets instead of blank white; snow squall/whiteout warning and empty-trailer wind-gust warning banners from the real hourly forecast (next 12 h). v3.20.32: upper ⋮ button and Alerts bottom-menu item removed (alerts stay in Settings, banners and notifications); full-screen radar dark map with city labels above the radar, strong precipitation colours, and the 12h forecast reuses the already-loaded forecast / cached grid with no extra Open-Meteo request (no 429). v3.20.31: Confederation Bridge live status card for PEI locations only (official confederationbridge.com status, advisory, bridge wind/gusts updated every 6 min). v3.20.30: My Location Unknown/spinner fix — GPS cache lookup falls back to legacy keys and the nearest cached city within 25 km (GPS coords move and dedupe removed the saved GPS copy), the locations multi-location batch seeds the full GPS cache, and 429 backoff/timeouts never blank home when any cache exists.

Location cards are a little smaller; My Location is always pinned at the top and never saved/duplicated; saved cities are deduped by rounded coordinates and name with stable order (GPS auto-locate no longer adds duplicates).

Premium glass metric boxes like the approved preview (deep teal gradient, cyan edge, gauges/graphs per metric, no scene/snow/rain inside boxes). Stale-cache watchdog refreshes >30-minute data while the app stays open and Updated shows the shown city's cache time. Radar opens on observed RainViewer precipitation (colours immediately); forecast grid is smaller, checked and retried instead of sticking on loading. Snow always cm, rain always mm in hourly/10-day/precipitation tile/details/widget. Info-tile text wraps instead of truncating.

A free and open-source Android weather app. The background matches the actual weather, and tapping any card or forecast day opens its full details.

Scene condition effects: sun with proper glare (halo, rays, shimmering lake reflection) positioned by time when clear/partly; visible grey cloud layer covering the sky when cloudy/overcast (density by real cloud cover, no sun); falling snow with white ground; rain streaks with wet dark scene; fog bands; thunder dark with subtle flash — on home and location cards.

Fast-swipe architecture fix: one multi-location Open-Meteo request refreshes every saved city at once (max every 30 minutes), swiping between cities is instant from the persistent per-city cache with zero network, and rate limits back off silently with cached weather on screen — never Unknown when a cache exists. Secondary data (air quality, observed, alerts) is lazy and debounced.

Fast city-swipe loading fix: per-city state keyed by coordinates (forecast/observed/air/alerts never mix between cities), only the settled page loads, stale requests cancelled, cache shown instantly with no false saved/offline message and no retry storm on rate limits. Scene, hourly start and today use each city's local time (UTC offset + sunrise/sunset), so daytime cities no longer show night. Observed station name + distance always shown in Canada (blended only within 75 km). Locations upper bar collapses on scroll like the main screen.

Realistic weather in location cards (scene + snow/rain/fog/cloud/sun per city condition and sunrise/sunset) and bigger 2-across premium glass metric boxes (no weather effects inside). Snow always cm, rain always mm. Fast city swiping uses settled-page loading, debounce, 20-minute cache and retry so it no longer falsely says offline. Search icon opens search + keyboard directly; worldwide city/village search merges Open-Meteo with Nominatim/OpenStreetMap (Malerkotla and villages included). Reopening reverts to My Location. Long source text removed from home/radar (now in Settings → About); observed-at message kept. Visible sun disc in daytime by time, covered by clouds when cloudy. Location pin only on My Location. Transparent glass home cards/tiles/bottom bar (scene shows through subtly, text readable). Preview-matched redesign with classic left-side hero: pin + city,
big temperature, condition, H/L and feels-like on the left, deep-teal gradient cards, hourly forecast with
Now highlight and 12-hour times, 10-day rows with chance/low/gradient bar/
high, bigger metric cards, and a Home/Map/Settings bottom bar.
Locations: large Weather header, tall scene-backed city cards with current
pill, chance, huge thin temperature and H/L, Add Location card and bottom
nav. Widgets: glass grid with wind/humidity/visibility/precipitation and
hourly strip. Driving: Truck Nav dashboard with map-style speed card, alert
banner, metric tiles, road-condition status rows, live camera panel and
bottom nav. Swipe-up animation: scene parallax, hero shrinks/fades into compact city/temp top bar as cards scroll over the scene. Backup branch backup-v3.20.19 preserved untouched. Painterly lake scene: original day, sunrise, sunset and night landscape images (cloudy sky, distant hills, reflective lake, detailed grassy shore with tufts/rocks/path) crossfading by each city\'s real sunrise/sunset, with animated drifting clouds, water shimmer, snow/rain/fog effects, and grass/bushes swaying with the real wind speed. Header text stays readable on the left; scene crop-fills the band on phone and tablet.

Animated same-place lake scene: distant hills, shimmering lake and
green foreground that follow each city's real sunrise/sunset —
warm sunrise, bright day with sun and greenery, orange-pink sunset,
dark night with moon and stars — with smooth transitions, drifting
clouds and snow/rain/fog effects behind the cards. Locations cards
fixed so the date line and last city are never cropped. White outline
location pin + city header, feels-like.
v3.20.11: snow/rain particles fully hash-randomized (no lines/pattern),
Explain my day button removed.

## v3.20.7

Realistic rain: 450 short, thin, faint drops with depth layers and
per-drop jitter (no bright white streaks), slant following real wind.
Snow effect unchanged. Snow/rain particles fall on the sky behind
the cards; cards are opaque dark navy so particles don't show through
inside the boxes, like the reference.

## v3.20.6

Snow/rain effect like the reference: many soft blurred flakes of varying
size and depth drifting slowly over a muted blue-grey sky (fine slanted
streaks for rain), driven by the real weather code and wind. Hourly card
redesigned: segmented pill top-right with sliding highlight switching
Conditions / Precipitation / Wind with title crossfade-slide and morphing
columns (icons+chance+temp, blue precip bars, green gust line). Next-hour
precipitation minute bars (blue, Now–60m) from real minutely data.

## v3.20.4

Page dots pinned to the very bottom as an overlay — the black toolbar
bar that sat behind the city title is gone, title clean on the sky.
Driving bar shows "My Location (city)" with shortened text so nothing
truncates into "Driving ›".

## v3.20.0

Status bar overlap workaround: edge-to-edge disabled (superseded by
v3.20.1, which restores full screen and fixes the icons instead).

## v3.19.8

Header/status-bar fix: the top circle buttons and driving bar now sit
fully below the status bar on every device (status-bar inset is read at
the screen root instead of inside the pager/pull-to-refresh, where it was
consumed and read as zero). Alert banners/notifications now show
"My Location (City)" instead of plain "My Location". Road Conditions is
now a small tile too (nearest incident/count in its summary); only
Precipitation, Winter and Winter Driving Index open by default.

## v3.19.7

Imperial units fully converted (tester feedback): with °F/mph on, snow and
precipitation show in inches, distances and visibility in miles, pressure
in inHg, waves/tides in feet — across cards, tiles, detail sheets, route
planner, cameras, road conditions, compare/border/rest-stop cards,
Explain my day, widgets and the map legend. Header buttons/pills no longer
overlap at large font scales or narrow widths.

Tile defaults (v3.19.6): only Precipitation, Winter, Road Conditions and
Winter Driving Index open by default; a one-time reset collapses the rest.

Masonry tile layout (v3.19.5): info tiles pack into whichever column is
shorter, so tall tiles no longer leave empty gaps beside them, and all tile
groups share one grid. Highway Cameras / Driving Mode / Camera Favourites
entry cards are compact one-liners.

Readable in snow and fog (v3.19.4): on light snowy/foggy daytime backgrounds the app
now switches to dark text with darker glass borders (white text stays on
dark night/storm skies, and other daytime cards get a darker glass so small
words stay readable). Info tiles now sit two side by side in a grid instead
of one long stack — tap a tile and it expands to full width. Precipitation,
Winter, Road Conditions and Winter Driving Index stay open full width.

Notification fix (v3.19.3): background alert checks now run about every 30 minutes
(was 2 hours, and the old schedule could stick), an immediate check runs
when alerts are turned on and on app launch, first launch asks to enable
alerts, and Settings gains a "Send test notification" button, a
last-background-check readout, and a battery-optimization exemption button
so Samsung battery saving does not delay alerts. Alerts are only marked as
notified after a notification actually posts.


Precipitation, Winter, Road Conditions and Winter Driving Index cards are
open by default again (collapse is remembered). New one-tap "Explain my
day" button: a free built-in explanation of the full day generated
on-device from live forecast/alerts/road data — no key, nothing sent
anywhere.

Background alert notifications, responsive transparent widgets (hourly,
10-day, radar, camera, driving, compact; per-widget city), road conditions
from 511 incidents, camera favourites, driving score/winter index, sun
glare, lightning and smoke cards, compare cities, rest/fuel stops, border
crossings, historical day, aurora (NOAA), earthquakes (USGS), marine,
tides (CHS), weather diary, voice forecast and app shortcuts.

- Settings screen (⚙): units °C/°F, alerts, route planner, driving mode,
  highway cameras, share card/text, and About — header and bottom bar cleaned up
- Driving bar at the top (live weather + alerts) and Driving mode: big GPS
  speed, weather, alerts, screen stays awake. Live traffic is not shown:
  no free keyless traffic feed is available (Ontario/New Brunswick 511 need
  a free developer key)
- Black ice / road frost warning card (estimate from temperature, dew
  point and precipitation)
- Insights card: feels-like explanation, vs yesterday, precipitation
  start/end time, visibility/fog, gust caution for high-profile vehicles,
  UV, pressure trend, dew-point comfort (pollen shown only where
  Open-Meteo publishes it — mainly Europe)
- Precipitation totals graph (next 24 h rain mm / snow cm)
- Sun card: sunrise, sunset, day length, golden hour; moon phase card
- Highway cameras section: nearest official public cameras, nearest first.
  Free keyless feeds load automatically: Toronto (City of Toronto Open
  Data), British Columbia (DriveBC), California (Caltrans) and London UK
  (TfL JamCams). Ontario 511 / New Brunswick 511 keys are built into
  the app (CI secrets, never committed) — users never enter a key.
  No fake images where no feed covers you.
- Route planner: saved routes with one-tap weather recheck, and severe
  alerts along the route (Environment Canada / NWS)
- Pull to refresh, last-updated time, offline cache kept per saved city
- Home-screen widget now shows condition plus today's high/low


- Visual overhaul toward a calmer, more polished look: muted weather
  gradients with vignette, lighter glass cards, monochrome weather glyphs
  (no colour emoji), iOS-style bottom toolbar with page dots
- Header: HOME label for GPS place, thin large temperature
- 10-day temperature bars thinner with a current-temperature dot on Today

- Map restyled like iOS Weather radar: dark basemap, translucent panels,
  iOS-blue accents, opens at ~50 km zoom (preview card and full screen)
- Radar map opens zoomed in closer, UI sized to fit without overlap,
  and the 1h/12h toggle fixed (1h = next 60 minutes in 5-minute steps)

- Trucker planner: choose start time (now or any time) and average
  speed (60–110 km/h); arrival weather, sleep-stop ETA and distance
  use your choices, remembered for next time
- Map fix: forecast bar fully visible, much larger legend/layer/bar text
- Animated rain, snow, clouds and fog on the main screen background
- Bigger, clearer map controls: legend, layer picker and 1h/12h forecast bar
- Moon/sun moved clear of the top buttons

- Full-screen weather map: Precipitation, Temperature, Air Quality, Wind
  and Snow layers (plus Satellite/Clouds), intensity legend, temperature
  bubble, and a Forecast bar with play/pause, 1h/12h toggle and a
  Now-to-+12h timeline scrubber. Observed radar/nowcast from RainViewer;
  forecast layers are real Open-Meteo hourly values sampled on a grid
- Severe weather alerts from Environment Canada and the US National
  Weather Service for your saved places, with optional notifications
- "Rain starting in ~X minutes" banner/notification (Open-Meteo
  15-minute precipitation)
- Trucker route weather + sleep-stop planner: start, destination and
  driving hours give highway conditions along the route (OSRM routing),
  wind-gust warnings for high-profile vehicles, and tonight's weather at
  your estimated sleep stop
- Winter card: snowfall accumulation next 24h and freezing-rain risk
- °C/°F and km/h/mph unit toggle, share-a-weather-card image, and an
  offline note when showing the last cached forecast

- Drag (scrub) on any hourly graph — temperature, chance of precipitation,
  and every card detail — to see the hour, condition and value, with a
  vertical line and dot on the curve; Feels Like mode also shows the actual
  temperature underneath
- Targets Android 16 (API 36); CI builds both the APK and the Play bundle
- Privacy policy: [PRIVACY_POLICY.md](PRIVACY_POLICY.md)

## Features

- Current conditions, hourly and 10-day forecast (Open-Meteo)
- Background that matches the actual weather, day and night: clear sky and
  sun, grey overcast and fog, rain, snow, storms, starry clear nights
- Tap any day in the 10-day forecast for a Conditions view: hourly
  temperature graph with Actual/Feels Like toggle, precipitation chance and
  totals, written forecast summary and daily comparison
- Tap any card (feels like, humidity, wind, UV, precipitation, visibility,
  pressure, cloud cover, dew point, rain chance, air quality, moon phase,
  sunrise/sunset) for its hourly graph, daily summary and comparison
- Hourly card with Conditions / Precipitation / Wind modes
- Smooth, spring-based animation: detail sheets, press feedback, chart draw-in
- Drag on hourly graphs to scrub hour-by-hour values with a readout
- Precipitation radar map with animated timeline (RainViewer), satellite
  and NASA cloud layers, and
  switchable base-map sources (OpenTopoMap, OSM France, Esri Street,
  OpenStreetMap)
- Air quality, wind, humidity, UV, sunrise/sunset and moon phase cards
- Multiple saved cities with swipe navigation and city search
- No ads, no tracking, no Google Play Services

## Data sources

- Weather and air quality: [Open-Meteo](https://open-meteo.com/)
- Radar: [RainViewer](https://www.rainviewer.com/)
- Base maps: © OpenStreetMap contributors, OpenTopoMap, Esri

## Building

The Android project lives in `WeatherClone/`. Open it in Android Studio or
build from the command line:

```
cd WeatherClone
gradle :app:assembleDebug
```

CI builds are produced by GitHub Actions (`.github/workflows/build.yml`)
with Android 36 SDK and Gradle 8.11.1, producing both a debug APK and a
release AAB bundle; release APKs are attached to GitHub Releases.

## License

MIT — see [LICENSE](LICENSE). Map library: Leaflet (BSD-2-Clause),
bundled in `WeatherClone/app/src/main/assets/`.

## 511 camera keys (maintainer)

Ontario/NB 511 keys live only in GitHub Actions secrets (`ON511_KEY`,
`NB511_KEY`), passed to Gradle as env vars and compiled into
`BuildConfig`. Add secrets: repo → Settings → Secrets and variables →
Actions → New repository secret. In `.github/workflows/build.yml`, add
to BOTH the "Compile APK" and "Compile Play bundle" steps:

```yaml
        env:
          ON511_KEY: ${{ secrets.ON511_KEY }}
          NB511_KEY: ${{ secrets.NB511_KEY }}
```

(plus the existing PLAY_UPLOAD_* env on the bundle step). Without the
secrets the app still builds; 511 cameras just stay off and keyless
feeds keep working. The 511 camera list is cached on-device for
30 minutes (shared limit: 10 calls/60 s per key).

