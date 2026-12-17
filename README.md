# SkyGlass Weather

A free and open-source Android weather app with a glassy, colourful design.

## Features

- Current conditions, hourly and 7-day forecast (Open-Meteo)
- Precipitation radar map with animated timeline (RainViewer) and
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

CI builds are produced by GitHub Actions (`.github/workflows/build.yml`);
release APKs are attached to GitHub Releases.

## License

MIT — see [LICENSE](LICENSE). Map library: Leaflet (BSD-2-Clause),
bundled in `WeatherClone/app/src/main/assets/`.
