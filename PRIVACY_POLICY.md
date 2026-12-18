# GlassSky Weather — Privacy Policy

_Last updated: December 18, 2026_

GlassSky Weather is a free, open-source Android weather app. It has no
accounts, no ads, and no tracking or analytics of any kind.

## Background checks

If you turn on alert notifications, the app checks Environment Canada /
NWS alerts, rain-starting and your saved routes in the background about
every two hours and posts a notification for new alerts. Saved cities,
stops, routes, camera favourites and diary entries stay on your device.

## What data the app uses

- **Location (optional).** If you tap "Use my location" and grant the
  location permission, the app reads your device's location to show
  weather for where you are. In Driving mode the app also reads your GPS
  speed on the device while that screen is open; speed is displayed only
  and is not stored or sent anywhere. Coordinates are sent to the
  Open-Meteo weather service to fetch the forecast. Your location is not
  stored by the app beyond the place you choose to save, and it is never
  sold or shared for advertising.
- **Saved places and routes.** Cities and routes you save, your settings
  and any 511 key you paste are stored only on your device.
- **Weather requests.** To show forecasts, radar and air quality, the app
  sends the coordinates of the place you are viewing to these services:
  - Open-Meteo (weather and air quality) — https://open-meteo.com
  - RainViewer (precipitation radar and satellite) — https://www.rainviewer.com
  - NASA GIBS (cloud imagery) — https://www.earthdata.nasa.gov
  - BigDataCloud (only to look up the city name for your location if the
    device geocoder is unavailable) — https://www.bigdatacloud.com
  - OpenStreetMap / OpenTopoMap / Esri (base map tiles)
  - OSRM (route planning for the trucker route/sleep-stop feature;
    start/destination coordinates only) — https://project-osrm.org
  - Environment Canada (severe weather alerts for saved places) —
    https://www.canada.ca/en/environment-climate-change.html
  - US National Weather Service (alerts for US places) —
    https://www.weather.gov
  - Public highway/traffic camera feeds (only when you open the Cameras
    section; your place's coordinates are used on-device to sort nearest
    first): City of Toronto Open Data, DriveBC (BC), Caltrans (California)
    and Transport for London (TfL) load without a key. Ontario 511 / New
    Brunswick 511 camera images and incident/road-condition data load with
    the developer key built into the app (or a key you paste, stored only
    on your device) — https://511on.ca · https://511.gnb.ca
  - NOAA Space Weather (aurora forecast) — https://www.swpc.noaa.gov
  - USGS (earthquakes near the place you view) — https://www.usgs.gov
  - Canadian Hydrographic Service IWLS (tide predictions) —
    https://www.dfo-mpo.gc.ca
  - Open-Meteo archive/marine models (historical day, waves)

  These services receive the coordinates in the request and your IP address,
  as with any internet request. Their own privacy policies apply to that
  data.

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


## "Explain my day"

The "Explain my day" explanation is generated on your device from
forecast, alert and road data already shown in the app. Nothing is
sent to any AI service.
