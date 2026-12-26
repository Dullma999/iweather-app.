# GlassSky Weather

**Latest: v3.21.5** (versionCode 130) · Android 8 and newer · Kotlin / Jetpack Compose · MIT license · package `com.skyglass.weather`

A free, open-source Android weather app with real data only. A painted lake shows the city's real weather, with the sun and moon where they really are.

## What changed in the latest release (v3.21.5)

- **Updates:** the app says when a new version is in the Play Store. It can be skipped, until the app is four versions behind.
- **Sun and moon:** faint while they stand behind the temperature, so the number stays readable.

## v3.21.4

- **Notifications:** the app asks again when Android does not allow them, and shows a bar on the Today page while they are blocked.
- **First start:** the app asks for location, then for notifications. It also asks after a reinstall or on a new phone.
- **Rain and snow notifications** now also come for light snow, for snow the forecast missed but a station or the radar sees, and up to an hour ahead.

## v3.21.3

- **14 Days** is back as its own tab, with the temperature curve and the air quality.

## v3.21.2

- **Radar:** always opens on the 1-hour view.
- **Cities:** opened from the city name at the top left. The extra tab is gone.
- **Warnings:** one bar on the Today page opens all of them.

## v3.21.1

- **Tablets:** the whole screen is used. Cards, cities and cameras stand in two columns, and the tabs are at the side when the tablet lies flat.
- **Pull to refresh:** the ring follows your finger, and a pull can also start on the city name.
- **Winter pictures:** no dark patches along the shore.

## v3.21.0

- **New design** on every page, with five tabs: Today, Radar, Drive, Cities and Settings. Larger text and buttons, bold temperatures, drawn icons, and names for screen readers.
- **Sun and moon** follow their real rising and setting times. The moon shows its real phase. In snow the landscape turns white.
- **Radar** has its own page and is no longer repeated on the main page.
- **Drive:** big speed, road ice, crosswind from your direction of travel, and the nearest camera ahead.
- **Plan a route:** the weather when you pass each town, a coloured map, and a better time to leave.
- **Cities:** a deleted city can be brought back with Undo.
- **Notifications:** official warnings and rain or snow each have their own switch.
- **Widgets:** new "Roads now" and "Snow next 24 h" layouts.
- **Fixed:** the hour shown from an old saved forecast, sunrise and sunset in the far north, wrong "sleep stop" on short trips, long city names cut off on shared pictures, bridge wind in mph, and two questions at once on first start.

## Features

- **Today:** current weather from the nearest station in Canada, warnings, the next hour by minute, 24 hours, roads, the week, sun and moon, air quality, and the same day in earlier years.
- **Radar:** the past hour and the next hour, a 12-hour forecast, and layers such as wind, temperature, fog and satellite.
- **Drive:** GPS speed, road conditions, highway cameras with replay, rest stops and the route planner.
- **Widgets:** 19 widgets that fit any size.
- No ads, no tracking, no account, no Google Play Services.

## Data sources

Forecast and air quality: [Open-Meteo](https://open-meteo.com/). Canadian stations, warnings and radar: Environment Canada. US warnings: National Weather Service. Radar elsewhere on the widget: RainViewer. Maps: Esri, OpenTopoMap and © OpenStreetMap contributors. Routes: OSRM. Place names: Nominatim and BigDataCloud. Northern lights: NOAA. Cameras: Ontario and New Brunswick 511, City of Toronto, DriveBC, Caltrans and Transport for London.

Privacy: [PRIVACY_POLICY.md](PRIVACY_POLICY.md)

## Building

The Android project is in `WeatherClone/`:

```
cd WeatherClone
gradle :app:assembleDebug
```

GitHub Actions builds the APK and the Play bundle at every push. The radar page has a test: `node WeatherClone/tests/radar-regression.cjs`.

## License

MIT, see [LICENSE](LICENSE). Map library: Leaflet (BSD-2-Clause), in `WeatherClone/app/src/main/assets/`.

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

# Earlier releases

## v3.20.65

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
