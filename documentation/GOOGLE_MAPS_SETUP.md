# Optional Google Maps SDK Integration Guide

The app ships with an interactive **offline-ready GPS Coordinate Map** (`GpsMapScreen.kt`) that works out of the box without requiring a Google Maps API key, preventing blank gray map tiles or runtime crashes. Any detection can also be launched directly in the external Google Maps app.

To upgrade the map pane to embedded Google Maps Compose inside Android Studio:

1. Add your Google Maps API key in the **Secrets panel** (or `.env`) as `MAPS_API_KEY`. Never commit API keys to Git.
2. Uncomment the meta-data entry in `app/src/main/AndroidManifest.xml`:
   ```xml
   <meta-data
       android:name="com.google.android.geo.API_KEY"
       android:value="${MAPS_API_KEY}" />
   ```
3. Add the official Google Maps Compose dependencies to `gradle/libs.versions.toml` and `app/build.gradle.kts`:
   - `com.google.maps.android:maps-compose`
   - `com.google.android.gms:play-services-maps`
4. Replace the `Canvas` coordinate plot in `GpsMapScreen.kt` with a `GoogleMap` composable rendering `Marker` entries from `geotaggedDetections`.
