# Google Play submission checklist — GlassSky Weather

## Prepared in the repo

- [x] Targets Android 16 (compileSdk/targetSdk 36, AGP 8.9.1)
- [x] Release build type: R8 minify + resource shrinking
- [x] Upload-key signing via env vars (see `WeatherClone/app/build.gradle.kts`);
      falls back to the fixed debug key for test bundles
- [x] Privacy policy: `PRIVACY_POLICY.md`
      URL: https://github.com/Dullma999/iweather-app./blob/main/PRIVACY_POLICY.md
- [x] Store descriptions in `fastlane/metadata/android/en-US/`
- [x] App icon 512×512 (prepared separately, upload in Play Console)

## Only the account owner can do

- [ ] Create Play Console developer account (Personal, one-time US$25,
      identity verification)
- [ ] Generate the upload keystore and back it up somewhere safe (never
      commit it). Add it to GitHub Actions secrets if CI should sign:
      `PLAY_UPLOAD_KEYSTORE` (path after decoding), `PLAY_UPLOAD_STORE_PASSWORD`,
      `PLAY_UPLOAD_KEY_ALIAS`, `PLAY_UPLOAD_KEY_PASSWORD`
- [ ] Add a `bundleRelease` step + AAB artifact to `.github/workflows/build.yml`
- [ ] Recruit 12+ closed-test testers (invite 15–20) for the mandatory
      14-day closed test on a new personal account
- [ ] Upload phone screenshots (min 2) and feature graphic (1024×500)

## Play Console declarations (answers for this app)

- **Ads:** No ads.
- **App access:** All functionality available without sign-in.
- **Content rating:** Utility/weather, no objectionable content — expect Everyone.
- **Target audience:** 18+ (or 13+; not designed for children).
- **Data safety:**
  - Location (approximate + precise): collected, and shared for app
    functionality with the services that answer for a place: Open-Meteo,
    Environment Canada, the US National Weather Service, RainViewer, OSRM,
    Nominatim, BigDataCloud and the map tile servers. Optional (a person can
    search a city instead), not used for tracking or ads, encrypted in
    transit (HTTPS). The app itself has no server.
  - No other data types collected. No data sold. No account, so no account
    deletion flow.
- **Permissions:** INTERNET, ACCESS_NETWORK_STATE, ACCESS_COARSE_LOCATION,
  ACCESS_FINE_LOCATION (location only on user request), POST_NOTIFICATIONS
  and REQUEST_IGNORE_BATTERY_OPTIMIZATIONS (only when the user turns on
  notifications).

## Listing text

- **App name:** GlassSky Weather
- **Short description:** Real weather over a living landscape, with radar, road and driving tools
- **Full description:** see `fastlane/metadata/android/en-US/full_description.txt`
- **Category:** Weather
- **Contact email:** (account owner's)
- **Privacy policy URL:** above

## 511 camera keys (maintainer, one-time)
- [ ] Add GitHub Actions secrets `ON511_KEY` and `NB511_KEY`
      (repo Settings → Secrets and variables → Actions)
- [ ] In `.github/workflows/build.yml` add to BOTH compile steps:
      `env: { ON511_KEY: "${{ secrets.ON511_KEY }}", NB511_KEY: "${{ secrets.NB511_KEY }}" }`
      (keep existing PLAY_UPLOAD_* env on the bundle step)
- Users never enter keys; a pasted key in Settings is only a fallback.

