# OpenStreetMap (OSMDroid) Configuration Guide

MyTrafficLight AI uses **OpenStreetMap** via **OSMDroid** (`org.osmdroid:osmdroid-android:6.1.20`) for all in-app mapping — **no API key or Google Play billing account is required**.

## Features Configured
- **Tiles**: Standard OpenStreetMap `MAPNIK` tiles with a toggleable **Night/Day Cockpit filter** (dark inverted tint by default to minimize driver glare).
- **Private Cache**: Tile caching is stored inside `cacheDir/osmdroid/tiles` and configuration inside `filesDir/osmdroid`, requiring **zero storage permissions**.
- **User Agent**: Set automatically in `MyTrafficLightApp.onCreate()` to `$packageName/${BuildConfig.VERSION_NAME}` to comply with the OpenStreetMap tile usage policy.
- **Attribution**: Visible `© OpenStreetMap contributors` badge displayed on the map canvas.
- **External Launch**: Opens selected detections via `geo:` intent with a direct `https://www.openstreetmap.org/` web fallback.
