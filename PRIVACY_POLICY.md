# GlassSky Weather — Privacy Policy

_Last updated: December 25, 2026_

GlassSky Weather is a free, open-source Android weather app. It has no
accounts, no ads, and no tracking or analytics of any kind.

## Background checks

If you turn on notifications for official warnings, for rain and snow, or
both, the app checks them in the background about every 30 minutes and
posts a notification for anything new. If you turn on
"All saved cities" this covers your saved cities too, and with
"Route risks" your first four saved routes. The background check also
refreshes saved forecasts (you can turn this off in Settings, Storage) and
saves one picture from up to six cameras you starred, for Replay.

## Backups

Saved cities, stops, routes, camera favourites, your last known town, your
settings and any 511 key you paste are stored on your device. If Android
backup is turned on in your phone's settings, Android also keeps a copy of
this app data in your Google account and can move it to a new phone. You can
turn that off in your phone's backup settings. Camera pictures are kept for
about a day and are not backed up.

## What data the app uses

- **Location (optional).** If you tap "Use my location" and grant the
  location permission, the app reads your device's location to show
  weather for where you are. On the Drive page the app also reads your GPS
  speed on the device while that screen is open; speed is displayed only
  and is not stored or sent anywhere. Your position there is used to find
  the nearest camera on the device. Coordinates are sent to the
  Open-Meteo weather service to fetch the forecast, and to the other
  services listed below. The app keeps your last known town and its
  coordinates on your device so it can open quickly and check alerts for
  you. Your location is never sold or shared for advertising.
- **Saved places and routes.** Cities and routes you save, your settings
  and any 511 key you paste are stored on your device (see Backups).
- **Weather requests.** To show forecasts, radar and air quality, the app
  sends the coordinates of the place you are viewing to these services:
  - Open-Meteo (weather and air quality) — https://open-meteo.com
  - RainViewer (radar on the widget outside Canada, and a check for rain near you) — https://www.rainviewer.com
  - BigDataCloud (names of towns along a planned route, and your town if
    the device cannot find it) — https://www.bigdatacloud.com
  - OpenStreetMap / OpenTopoMap / Esri (base map tiles)
  - OSRM (route planning and route risks;
    start/destination coordinates only) — https://project-osrm.org
  - Environment Canada (radar, satellite, severe weather alerts and nearest-station observed current conditions) —
    https://www.canada.ca/en/environment-climate-change.html
  - US National Weather Service (alerts for US places) —
    https://www.weather.gov
  - Public highway/traffic camera feeds (only when you open the Cameras
    section; your place's coordinates are used on-device to sort nearest
    first): City of Toronto Open Data, DriveBC (BC), Caltrans (California)
    and Transport for London (TfL) load without a key. Ontario 511 / New
    Brunswick 511 camera images and incident/road-condition data load with
    the developer key built into the app (or a key you paste, stored
    on your device) — https://511on.ca · https://511.gnb.ca
  - NOAA Space Weather (aurora forecast) — https://www.swpc.noaa.gov
  - Open-Meteo archive model (historical day)
  - Confederation Bridge website (bridge status, for places near PEI) — https://www.confederationbridge.com
  - Nominatim / OpenStreetMap (city and village search text you type, and the city name for your location if the device cannot find it) — https://nominatim.openstreetmap.org

  These services receive the coordinates in the request and your IP address,
  as with any internet request. Their own privacy policies apply to that
  data.

- **Updates.** The app asks the Google Play Store on your phone whether a
  newer version is available. Your location is not part of this.

## What the app does not do

- No user accounts or sign-in.
- No advertising, analytics, or tracking SDKs.
- No collection of contacts, messages, photos, or device identifiers.
- No sale or sharing of personal data.

## Permissions

- **Internet / network state** — to fetch weather, radar and map tiles.
- **Notifications (optional)** — only if you turn on weather alerts.
- **Coarse and fine location** — only used when you ask for weather at your
  current location. The app works fully without it by searching for a city.

## Contact

Questions about this policy: open an issue at
https://github.com/Dullma999/iweather-app./issues

## Changes

If this policy changes, the updated version will be published at this same
address with a new "last updated" date.
