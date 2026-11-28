# PyrTransit — Offline-First Transit Navigator for ZTM Poznań

**PyrTransit** is a fast, local-first Android public transit navigator for **ZTM Poznań** (trams, city buses, suburban buses, night lines, and regional trains **Koleje Wielkopolskie / Polregio** across tariff zones **A, B, C, D**).

Built with **Kotlin 2.0**, **Jetpack Compose (Material 3)** with an adaptive high-contrast light/dark palette (**emerald `#15803D`/`#34D399`**, **amber `#D97706`/`#FBBF24`**, and **sky blue `#0284C7`/`#38BDF8`**), an in-memory 3-criteria **Range-RAPTOR** routing engine, **MapLibre Native** with offline **PMTiles** vector maps, and **GTFS-RT** real-time tracking.

---

## Features

- **Instant Offline Routing (3-Criteria Pareto Range-RAPTOR)**
  - Flat primitive array (`IntArray`) in-memory RAPTOR engine (~1–20 ms per query) with prebuilt binary graph bundles (`raptor_graphs.bundle.gz`) and cold-start pre-warming.
  - 3-criteria Pareto optimality **(arrival time + transfer count + total walking time)** preserves convenient hub transfers (e.g., *Górczyn PKM*, *Rondo Kaponiera*) without dropping lower-walk alternatives.
  - 45-minute **Range-RAPTOR** departure window (`[T, T + 45 min]`) finds the full grid of hub connections in a single search.
  - Strict GPS check on *"My location"* searches with system location resolution (`SettingsClient` / `ResolvableApiException`) and manual stop input fallback (no silent fallback to *Rondo Kaponiera*).
  - Flexible trip planning: **Now**, **Depart at**, **Arrive by**, arbitrary future dates, and swipe-up/down pagination.

- **Real-Time Tracking & Smart Trip Alerts (GTFS-RT)**
  - Live `trip_updates.pb` and `vehicle_positions.pb` polling via Square Wire protobufs with `ETag` / `Last-Modified` (`304 Not Modified`) caching, GZIP compression, and `repeatOnLifecycle(STARTED)` battery protection.
  - Stop-level `StopTimeUpdate` delay matching (`stop_id` / `stop_sequence`), `predictedDepartureTime`-based countdowns, freshness timer reset, and GPS **Spatial / Sequence Lock** preventing false *"Departed"* status while a vehicle is still approaching.
  - **Trip Companion (`TripTrackingService` & `TripNotificationManager`)**:
    - Ongoing active trip notification (`IMPORTANCE_LOW`) with line, direction, remaining stops, progress bar, and **Finish** action.
    - One-shot Heads-Up exit alert (`IMPORTANCE_HIGH`) with double vibration (`0, 300, 150, 300 ms`) firing 1 or 2 stops before (or `< 400 m` from) a transfer or destination.
    - Full **smartwatch compatibility** (Wear OS, Mi Band, Zepp, Garmin) using standard `NotificationCompat.Builder`, `CATEGORY_NAVIGATION`, `VISIBILITY_PUBLIC`, and configurable mirroring in Settings.
    - Adaptive GPS polling (`PRIORITY_BALANCED_POWER_ACCURACY` every 12–15 s when `> 1.5 km` away; `PRIORITY_HIGH_ACCURACY` every 3–5 s on the final stretch).

- **Offline Vector Maps (MapLibre + PMTiles)**
  - Full Poznań & agglomeration offline map (`poznan.pmtiles`, Protomaps v4) with automatic **Light & AMOLED Dark** themes, dynamic 60/30 FPS capping, and zoom-simplified vector layers for low GPU/battery impact.
  - Live map tab showing all active ZTM trams and buses, route overlays, and interactive stop timetables (`List | Map`).

- **ZTM Poznań Tariff Calculator**
  - Automatic comparison of **PEKA tPortmonetka** (including `≤ 20 min` transfer continuation rules) vs **time-based tickets** (15 / 45 / 90 min, 24h) for both **Normalny** and **Ulgowy** fares across zones **A / B / C / D**.

- **5-Language Interface**
  - Built-in support for **Polish (PL)**, **English (EN)**, **Russian (RU)**, **Ukrainian (UK)**, and **German (DE)**.

---

## Automated Schedule & Map Releases

GitHub Actions automatically checks ZTM Poznań daily, writes a Markdown summary report to `$GITHUB_STEP_SUMMARY`, supports manual `force_rebuild`, commits `version.json` on updates, and includes `keepalive-workflow` protection against the 60-day cron inactivity timeout:

- Schedule metadata: `https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/version.json`
- Prebuilt Room v4 SQLite DB (gzipped): `https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/poznan_schedule.db.gz`
- Prebuilt 7-day RAPTOR binary graph bundle: `https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/raptor_graphs.bundle.gz`
- Offline vector map (Protomaps v4 PMTiles): `https://github.com/gomania6/pyrtransit/releases/download/map-v1/poznan.pmtiles`

Workflows:
- [`.github/workflows/update-ztm-schedule.yml`](.github/workflows/update-ztm-schedule.yml) — nightly GTFS fetch, SHA-256 change detection, SQLite + RAPTOR bundle build (`scripts/build_gtfs_db.py`), GitHub Release upload, and keepalive.
- [`.github/workflows/build-poznan-map.yml`](.github/workflows/build-poznan-map.yml) — Poznań & agglomeration PMTiles vector map extractor.

---

## Building Locally

### Requirements
- **JDK 21**
- **Android SDK** (`compileSdk 35`, `minSdk 26`)

### Commands

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build optimized release APK (R8 minification + resource shrinking)
./gradlew assembleRelease
```

The release APK is generated at `app/build/outputs/apk/release/app-release.apk`.

---

## Data Sources, Licenses & Attribution

- **Schedules & real-time transit data:** **ZTM Poznań (Otwarte Dane)** (`ztm.poznan.pl`), **Koleje Wielkopolskie**, and **Polregio** (via aggregator **mkuran.pl**).
- **Maps & geodata:** **© OpenStreetMap contributors (ODbL)**, **Protomaps** (PMTiles), and **MapLibre** (MapLibre Native).
- **Walking geometry & geocoding:** **OSRM** / **Photon** / **Nominatim**.
- **Application License:** [MIT License](LICENSE).

### Disclaimer / Дисклеймер

> **PyrTransit — независимый некоммерческий проект с открытым исходным кодом, не связанный с ZTM Poznań или какой-либо другой компанией.**
>
> *PyrTransit is an independent, non-commercial open-source project not affiliated with ZTM Poznań or any other company.*
