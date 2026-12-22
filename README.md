<div align="center">
  <img src="icon/pyricon.png" alt="PyrTransit Logo" width="108" height="108" />

  <h1>PyrTransit</h1>

  <p><strong>Offline-first public transport navigator for Poznań and the Poznań agglomeration (ZTM Poznań, KW / Polregio) — powered by Range-RAPTOR, MapLibre/PMTiles, and GTFS-RT.</strong></p>

  <p>
    <img src="https://img.shields.io/badge/API-26%2B-15803D?style=flat-square&logo=android&logoColor=white" alt="Min SDK 26+" />
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
    <img src="https://img.shields.io/badge/Version-1.0.60.191226-0D3D27?style=flat-square" alt="Version 1.0.60.191226" />
    <a href="https://github.com/gomania6/pyrtransit/releases/latest">
      <img src="https://img.shields.io/github/v/release/gomania6/pyrtransit?style=flat-square&color=0284C7&label=Release" alt="Latest Release" />
    </a>
  </p>

  <p>
    <a href="https://github.com/gomania6/pyrtransit/releases/latest">
      <img src="https://img.shields.io/badge/Download%20APK-GitHub%20Releases-15803D?style=for-the-badge&logo=android&logoColor=white" alt="Download APK from GitHub Releases" />
    </a>
  </p>
</div>

---

## O projekcie (Polski skrót)

**PyrTransit** to natywna, niekomercyjna aplikacja na Androida (`pl.poznan.pyrtransit`) działająca w modelu **offline-first** i bez własnego serwera backendowego (*Zero-Backend*). Wykorzystuje prekompilowany graf binarny **Range-RAPTOR** (`raptor_engine.bin`, format CSR `PYRT` v1 ładowany przez `mmap`), wektorową mapę offline **PMTiles** (MapLibre Native) oraz lokalny graf pieszy OSM i bazę adresów FTS5.

Aplikacja obsługuje tramwaje i autobusy **ZTM Poznań** (strefy **A / B / C / D**) oraz regionalne pociągi **Koleje Wielkopolskie / Polregio** w obrębie aglomeracji. Gdy dostępne jest połączenie z siecią, PyrTransit pobiera dane na żywo **GTFS-RT** (`trip_updates.pb`, `vehicle_positions.pb`, `feeds.pb`), słownik wyposażenia pojazdów, sieć sprzedaży biletów i komunikaty ZTM. Interfejs dostępny jest w 5 językach: **PL, EN, UK, RU, DE**.

---

## Table of Contents

- [1. Project Overview](#1-project-overview)
- [2. Screenshots](#2-screenshots)
- [3. Features](#3-features)
- [4. Technical Architecture](#4-technical-architecture)
- [5. Route Calculation Engine](#5-route-calculation-engine)
- [6. Data Sources and Updates](#6-data-sources-and-updates)
- [7. Performance](#7-performance)
- [8. Tech Stack](#8-tech-stack)
- [9. Project Structure](#9-project-structure)
- [10. Building and Running](#10-building-and-running)
- [11. Testing and Development](#11-testing-and-development)
- [12. Limitations and Roadmap](#12-limitations-and-roadmap)
- [13. Contributing and License](#13-contributing-and-license)

---

## 1. Project Overview

**PyrTransit** is a native Android public transport navigator written in **Kotlin + Jetpack Compose (Material 3)** for Poznań and the surrounding agglomeration.

### Who is this app for?
- **Passengers** in Poznań and surrounding municipalities who want fast, ad-free route planning that works even without mobile data.
- **Android developers** looking for a real-world Kotlin, Jetpack Compose, and MapLibre codebase with Clean Architecture package separation.
- **Engineers interested in offline-first navigation** — custom binary `mmap` transit graphs, Range-RAPTOR routing, local OSM pedestrian pathfinding, FTS5 geocoding, and zero-backend GitHub Actions data pipelines.

### Core Philosophy
- **Offline-first & Zero-Backend:** Schedule routing, stop search, address search, pedestrian pathfinding, and vector map rendering run locally on the device using prebuilt static artifacts distributed via **GitHub Releases** — there is no proprietary backend server.
- **No ads, no tracking:** The app communicates directly with public open-data feeds (ZTM Poznań, GitHub Releases, and optional OpenStreetMap services).
- **Real-time when online:** Live delays, vehicle positions, service alerts, and OSRM walking refinements layer smoothly on top of the offline baseline without blocking initial route rendering.

### Supported Transport & Area
- **ZTM Poznań:** Urban trams, daytime/suburban buses, and night lines (`201–299` / `N*`) across tariff zones **A, B, C, and D**.
- **Regional rail (KW / Polregio):** Filtered to the Poznań agglomeration bounding box (~40 km radius around Poznań).
- **Swarzędz SKA *(not active in current snapshot)*:** Ingestion logic exists in `scripts/build_gtfs_db.py`, but the committed `version.json` snapshot contains **`0` stops, `0` routes, and `0` trips**. It is not currently listed as an active supported network.

### Current Project Status
- **Application ID:** `com.gomania.pyrtransit` (Kotlin namespace: `pl.poznan.pyrtransit`)
- **Version:** `1.0.60.191226` (`versionCode = 61`)
- **Latest snapshot in `version.json`:** `3,553` stops (`198` rail stops), `1,963` patterns, `52,771` trips (`1,484` rail trips), `1,214,779` stop times, `14,542` precomputed transfers.
- **Unit tests:** `288/288 passed` across 45 test classes (verified via `:app:testDebugUnitTest`).
- **Release build:** Signed `app-release.apk` and `app-release.aab` build with R8 minification, `shrinkResources`, `verifyThirdPartyLicenses`, and `lintVitalRelease` (`arm64-v8a`, `armeabi-v7a`).
- **Source availability:** Source-available for non-commercial use under [PolyForm Noncommercial 1.0.0](LICENSE) (visual branding and name reserved).

### Verification Status Summary

| Area | Implemented | Unit-Tested | Measured | Unverified on Device |
| :--- | :---: | :---: | :---: | :--- |
| **Range-RAPTOR (`Pass 1` / `Full` / `DualSlot`)** | Yes | Yes | JVM benchmark only | Low-end Android device latency variance |
| **Session LRU cache (`lookupSession`, TTL, GTFS invalidation)** | Yes | Yes | — | Repeated-search `HIT` rate (recent dev report showed consecutive `Cache: MISS`) |
| **`singleFlight()` & `OfflineFirstRouteSearchPipeline`** | Yes | Yes | — | Not wired into `RouteResultsViewModel`'s live call path |
| **Offline PMTiles map, `PTWG` graph & FTS5 addresses** | Yes | Partial (router/search) | — | Full offline UX on fresh install after first download |
| **GTFS-RT, vehicle dictionary & sales points** | Yes | Yes | — | Upstream feed uptime / schema drift over time |
| **Swarzędz SKA (`400–499`) ingestion** | Yes (`build_gtfs_db.py`) | — | — | `0` stops/routes/trips in committed `version.json` snapshot |
| **Developer Mode & `RouteTimeline` telemetry** | Yes | Yes | — | — |

---

## 2. Screenshots

Images are sourced from `docs/screenshots/`:

| Route Results (Offline RAPTOR) | Offline Vector Map (MapLibre / PMTiles) | Route Details & PKM Transfer | Transfer & PEKA tPortmonetka |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/screen1.jpg" alt="Route results screen" width="210" /> | <img src="docs/screenshots/screen2.jpg" alt="Offline vector map with route" width="210" /> | <img src="docs/screenshots/screen3.jpg" alt="Route details with PKM train" width="210" /> | <img src="docs/screenshots/screen4.jpg" alt="Transfer details and PEKA tariff" width="210" /> |

Additional screenshots available in the repository: [`home.jpg`](docs/screenshots/home.jpg), [`results.jpg`](docs/screenshots/results.jpg), [`details.jpg`](docs/screenshots/details.jpg), [`route-map.jpg`](docs/screenshots/route-map.jpg), [`live-map.jpg`](docs/screenshots/live-map.jpg), [`timetables.jpg`](docs/screenshots/timetables.jpg).

---

## 3. Features

### Implemented Features
- **Offline Route Planning (`Range-RAPTOR`):**
  - Multi-criteria routing balancing arrival time, number of transfers, and total walking time (up to 3 transfers).
  - Three routing preferences: **Best**, **Convenient**, and **Fastest**.
  - Filters for transport modes (tram, bus, night, rail), excluded/preferred lines, tariff zones, low-floor vehicles, minimum transfer time, risky transfers, transfer avoidance, walking pace, and access walk limits (`5 / 10 / 15 min`).
  - *Depart at*, *Arrive by*, and *Now* modes, plus intermediate **Via** waypoint routing.
  - Seamless overnight and cross-midnight routing using dual-slot schedules.
  - Preservation of direct routes (*Bezpośrednio*), anti-detour filtering, deduplication, quick route reversal (`⇅`), and earlier/later pagination.
- **Walking Segments & Offline Geocoding:**
  - Fast local radius lookup for nearby stops and unified pedestrian routing: learned shortcuts → offline OSM sidewalk graph → street-factor fallback → non-blocking background OSRM refinement.
  - Offline street, house number, and POI search with Polish diacritic and abbreviation normalization, plus offline reverse geocoding when picking points on the map.
- **Smart Fare Calculation (*Bejmy*) & Ticket Sales Network:**
  - Compares **ZTM time tickets** (`15 / 45 / 90 min / 24h`, *Normalny* and *Ulgowy*) against **PEKA tPortmonetka** (including `≤ 20 min` transfer continuation rules).
  - Automatically hides fare estimates for journeys with non-ZTM PKS legs.
  - Offline-cached ZTM ticket machine and sales point directory (prioritizing 24h ticket machines → POK/BOK → PS) with opening-hours parsing, contextual hints in *Bejmy*, and a toggleable map layer.
- **Live Vehicle Tracking (`GTFS-RT`) & Equipment Info:**
  - Real-time delays, GPS positions, vehicle heading (`bearing`), and service alerts with lifecycle-aware polling (`15 / 20 / 30 / 60 s` or off), `ETag`/`304`, and GZIP compression.
  - Offline ZTM vehicle equipment dictionary: low-floor / partially low-floor, ramp, A/C, bicycle space, onboard ticket machine, driver ticket sales, USB charger, and voice announcements.
  - Congestion warnings based on live GTFS-RT corridor delays and weekday rush-hour bus profiles.
- **Stops, Virtual Departure Boards, Timetables & Alerts:**
  - Interactive live vector map with merged stop markers, smart line search with suggestion chips, and auto-refreshing virtual departure boards (line filter, zone badge, early/late status).
  - Timetables for Trams / Buses / Trains with List / Map views, variant trip indices (`ᵃ`, `ᵇ`), recent lines, and ZTM *Komunikaty* alerts drawer (ServiceAlerts with RSS/HTML fallback).
- **Live Navigation Assistant & Notifications:**
  - Foreground trip tracking with persistent progress notification, one-shot Heads-Up exit/transfer alerts with vibration (1–2 stops ahead), adaptive GPS power modes, and smartwatch mirroring compatibility.
- **Favorites, History, Quick Destinations & Localization:**
  - Quick destinations (*Dom / Praca / Centrum*), custom saved places, search/trip history, favorite stops, and favorite directed transfers.
  - Full 5-language UI: **PL / EN / RU / UK / DE** plus automatic system language detection (defaults to `PL` fallback).
  - Three visual styles (*Original*, *Liquid Glass*, *Bimba & Bus*) with Light / Dark / AMOLED-friendly themes.
- **Hidden Developer Mode & `RouteTimeline` Telemetry:**
  - Disabled by default; unlocked by tapping the app version **7 times** in **Settings → About** (countdown toast starts at tap 4).
  - Adds a Settings subpage with a toggle, **Clear route cache** action, offline database summary (GTFS version/date, stops, vehicles, sales points), and the last **5** `RouteTimeline` session measurements with clipboard export.
  - Shows a collapsible telemetry card on the route results screen with `Total`, `Prep`, `Pass 1`, `Full`, `Post`, `OSRM`, `GTFS-RT`, cache status, active filter count, and **Copy log**.

### Partially Implemented / Environment-Dependent Behavior
- **Session cache (`RaptorRouteCache`):** `lookupSession`, TTL, and GTFS-version invalidation are implemented and unit-tested. In production, `RouteResultsViewModel` calls `lookupSession` and `put`, but **end-to-end repeated-search cache hits are not yet verified on device** (the latest developer report observed five consecutive searches with `Cache: MISS`).
- **Standalone helpers not wired into live ViewModel:** `RaptorRouteCache.singleFlight()` and `OfflineFirstRouteSearchPipeline` exist in `domain/routing/` and are covered by unit tests, but `RouteResultsViewModel` currently executes its own inline search pipeline rather than calling them.
- **Swarzędz SKA feed:** Parsing, prefixing (`ska_`), and deduplication exist in `scripts/build_gtfs_db.py`, but the committed `version.json` reports `0` SKA stops/routes/trips (upstream feed availability/ingestion is unverified).
- **Room GTFS fallback:** Room v4 (`GtfsDatabase` + `GtfsImporter` + `RaptorDataCache`) remains as a fallback when `raptor_engine.bin` is absent, while the primary production path is zero-copy `mmap` (`RaptorBinaryStore` + `MmapRaptorSchedule`).
- **Real-device latency verification:** End-to-end device timings are tracked via `RouteTimeline` in Developer Mode and logcat (`RouteTimeline` tag); some suburban/rare-route optimizations were recently tuned against real device logs (`1.0.21`–`1.0.22`) and should continue to be validated on lower-end hardware.

---

## 4. Technical Architecture

PyrTransit follows **Clean Architecture** package separation (`data` / `domain` / `ui`) combined with **MVVM** and reactive `StateFlow` / `Flow` streams inside a single `:app` Gradle module.

### Package Responsibilities
- **`core/`**: Cross-layer utilities (`time/TransitTime`, `geo/GeoMath`, `geo/PolylineGeometry`, `coroutines/SuspendCatching`, `logging/AppLog`).
- **`config/`**: Centralized constants and endpoints (`AppConfig`, `RoutingConfig`, `ZtmTariffConfig`).
- **`di/`**: Application-scoped dependency container (`AppContainer` in `AppContainer.kt`) with shared `User-Agent` OkHttp interceptor.
- **`domain/`**: Pure Kotlin models (`model/`), routing engine and caching (`routing/`, incl. `RaptorScratch`, `PyrtBinaryHeader`, `TransitScheduleModels`), fare calculation (`tariff/`), live navigation state machine/telemetry (`navigation/`), ticket sales finder (`sales/`), and congestion analysis (`traffic/`).
- **`data/`**: Shared IO/HTTP helpers (`common/`), binary/Room/DataStore persistence (`local/`), GTFS importers/downloaders (`gtfs/`), pedestrian graph & geocoding (`location/`), PMTiles map downloader (`map/`), GTFS-RT & alerts & vehicle dictionary (`realtime/`), sales network cache (`sales/`), foreground tracking/notifications (`notifications/`), and periodic sync worker (`worker/`).
- **`ui/`**: Jetpack Compose screens & ViewModels (`home/`, `results/`, `details/`, `map/`, `timetables/`, `navigation/`, `onboarding/`, `settings/`), shared components (`components/`), custom Material 3 design system (`designsystem/`), theming (`theme/`), and 5-language localization (`localization/`).

### Navigation Destinations (`MainActivity.kt`)
Compose Navigation (`navigation-compose:2.8.4`) defines: `ONBOARDING`, `HOME`, `LIVE_MAP`, `RESULTS`, `DETAILS`, `LIVE_NAVIGATION`, `SETTINGS_TAB`, `SETTINGS_PUSH`, and `TIMETABLES`.

### Dependency Injection
`PyrTransitApp` owns the lazy `AppContainer` defined in `di/AppContainer.kt`. AndroidX creates screen ViewModels using the container’s factory and the current ViewModelStoreOwner. Shared dependencies include `OkHttpClient`, `DatabaseHolder`, `UiMetaDatabase`, `PreferencesRepository`, `LocationProvider`, `OfflineAddressDatabase`, `ReverseGeocoder`, `AddressSearchProvider`, `WalkingRouteProvider`, `PedestrianRouter`, `MapDownloader`, `PrebuiltDbDownloader`, `GtfsImporter`, `GtfsRtClient`, `VehicleDictionaryRepository`, `RealtimeRepository`, `ZtmAlertsRepository`, `SalesPointsRepository`, `UserNavigationDatabase`, `WalkShortcutRepository`, `RaptorEngine`, `TripNavigationStateMachine`, `LiveRerouteEngine`, and `TransitGraphRepository`.

### Persistence & Storage
| Store | Technology | Purpose |
| :--- | :--- | :--- |
| `raptor_engine.bin` (+ `_prev.bin`) | Custom CSR binary (`PYRT` v1) via `mmap` | Zero-copy schedule graph (`stop_times`, 60-day calendar bitmasks, footpaths, FNV-1a RT hash table) |
| `ui_meta.db` (+ `_prev.db`) | Lightweight SQLite (FTS5 + fallback `LIKE`) | `stops_ui`, `stops_fts`, `routes_ui`, Douglas–Peucker simplified `shapes_ui` |
| `pedestrian_graph.bin` | Custom CSR binary (`PTWG` v1) | Offline OSM sidewalk graph for A* & multi-source Dijkstra |
| `poznan_addresses.db` | SQLite FTS5 + `(lat, lon)` B-tree | Offline street, house number, POI search & reverse geocoding |
| `poznan.pmtiles` | PMTiles (Protomaps v4) | Offline vector map tiles rendered by MapLibre Native |
| `ztm_poznan_gtfs.db` | Room `2.6.1` (v4) | Fallback direct GTFS ZIP storage when binary graph is absent |
| `UserNavigationDatabase` | Room `2.6.1` (v2) | Learned `walk_shortcuts` and `geocoded_address_cache` |
| `offdojade_prefs` | DataStore Preferences `1.1.1` | User settings, trip filters, quick destinations, history, sync metadata, `isDeveloperModeEnabled` |
| `ztm_vehicle_dictionary.csv` / `ztm_sales_points.json` / `ztm_alerts_cache.json` | Atomic `.tmp` → file caches in `filesDir` | Offline caches for vehicle equipment, ticket machines/sales points, and ZTM alerts |

### Networking, Background Processing & Error Handling
- **HTTP:** Shared `OkHttpClient` (`connectTimeout = 15 s`, `readTimeout = 60 s`) customized per client (`WalkingRouteProvider`: `callTimeout = 2000 ms`; `AddressSearchProvider`: `callTimeout = 1500 ms`).
- **Background sync:** `GtfsSyncWorker` (`WorkManager 2.10.0`) runs every **6 hours** with `setRequiresBatteryNotLow(true)`, respecting `autoUpdateWifiOnly` (`NetworkType.UNMETERED` by default, or `NetworkType.CONNECTED`).
- **TLS:** Bundled Certum CA chain (`res/raw/ztm_certum_ca.pem` + `res/xml/network_security_config.xml`) scoped strictly to `ztm.poznan.pl`.
- **Error handling & state:** `StateFlow` UI state classes (`RouteResultsUiState`, `StorageStatusInfo`, etc.) expose explicit typed error enums (e.g., `RouteSearchError`: `SCHEDULE_NOT_LOADED`, `NO_ROUTES_FOUND`, `TOO_CLOSE_WALK`, `GPS_PERMISSION_REQUIRED`, `GPS_DISABLED`, `GPS_UNAVAILABLE`) and `RealtimeStatus` (`Live` / `Offline`). Network failures gracefully degrade to offline data without clearing visible route cards.

### Architecture Diagram

```mermaid
flowchart TB
    subgraph UI["UI Layer (Jetpack Compose + PyrTransit UI Kit)"]
        Screens["Home / Results / Details / LiveMap / Timetables / Navigation / Settings"]
        VMs["ViewModels (AndroidX)<br/>Home, RouteResults, RouteDetails, LiveMap,<br/>LiveNavigation, Timetables, Settings, Onboarding"]
        Screens <--> VMs
    end

    subgraph Domain["Domain Layer"]
        RE["RaptorEngine<br/>(Range-RAPTOR + StopSpatialGrid)"]
        RC["RaptorRouteCache<br/>(LRU 10, TTL, Single-Flight)"]
        TGR["TransitGraphRepository<br/>(Dual-Slot Graph Manager)"]
        GCR["GeneralizedCostRanker<br/>& ViaRouteComposer"]
        RTVal["RealTimeTransferValidator<br/>& TrafficAnalyzer"]
        Tariff["ZtmTicketCalculator (Bejmy)"]
        Nav["TripNavigationStateMachine<br/>& LiveRerouteEngine"]
        TL["RouteTimeline (Telemetry)"]
    end

    subgraph Data["Data Layer"]
        Mmap["RaptorBinaryStore (mmap)<br/>+ UiMetaDatabase (FTS5)"]
        Room["Room DBs<br/>(GtfsDatabase fallback,<br/>UserNavigationDatabase)"]
        Prefs["PreferencesRepository<br/>(DataStore)"]
        Ped["PedestrianRouter<br/>(PTWG A* + WalkingRouteProvider)"]
        Geo["AddressSearchProvider<br/>(Offline SQLite FTS5 + Room cache + Android Geocoder)"]
        RT["RealtimeRepository<br/>(GtfsRtClient + Wire Protobuf)"]
        Aux["VehicleDictionaryRepository<br/>SalesPointsRepository<br/>ZtmAlertsRepository"]
        Sync["GtfsSyncWorker<br/>PrebuiltDbDownloader / MapDownloader"]
    end

    subgraph External["External Open-Data Sources"]
        ZTM["ZTM Poznań GTFS / GTFS-RT<br/>Vehicle Dict / Sales API / Alerts"]
        GHR["GitHub Releases<br/>(schedule-latest, schedule-prev, map-v1)"]
        OSM["OSM Services<br/>(Debug-only OSRM Foot / System Geocoder)"]
    end

    VMs --> RE
    VMs --> RC
    VMs --> TGR
    VMs --> Tariff
    VMs --> Nav
    VMs --> TL
    VMs --> Prefs
    VMs --> Ped
    VMs --> Geo
    VMs --> RT
    VMs --> Aux

    RE --> GCR
    RE --> Ped
    RE --> TGR
    TGR --> Mmap
    TGR --> Room
    TGR --> RT
    VMs --> RTVal
    RTVal --> RT

    Ped --> OSM
    Geo --> OSM
    RT --> ZTM
    Aux --> ZTM
    Sync --> GHR
    Sync --> Mmap
    Sync --> ZTM
```

---

## 5. Route Calculation Engine

The routing engine lives under `app/src/main/java/pl/poznan/pyrtransit/domain/routing/` and operates over a unified `RaptorSchedule` interface (`MmapRaptorSchedule` in production, `RaptorData` in unit tests and Room fallback).

### Data Representation
- **Stops, patterns, trips, stop times, and transfers** are stored in flat CSR primitive arrays (`IntArray`, `LongArray`, `DoubleArray`) for cache-friendly, low-allocation traversal.
- **`FlatLabelArena` & `RaptorScratch`** (thread-local in `RaptorEngine`) reuse primitive arrays across rounds and Range-RAPTOR probes to avoid repeated heap allocations.
- **`StopSpatialGrid`** builds a compact 2D CSR bucket index (~500 m cells, activated when `stopCount >= 64`) to answer `forEachStopWithinRadius` queries without scanning all stops.
- **Stop clustering & hub transfer buffers:** `PoznanHubTransferMatrix` defines cluster radii (`STOP_CLUSTER_RADIUS_METERS = 350.0`, `RAIL_ENDPOINT_CLUSTER_RADIUS_METERS = 700.0`) and calibrated transfer minimums for major Poznań hubs (e.g., *Rondo Kaponiera*, *Poznań Główny*, *Rondo Rataje*, *Rondo Śródka*, *Górczyn PKM*).

### Walking Segment Limits
Defined in [`RoutingConfig.kt`](app/src/main/java/pl/poznan/pyrtransit/config/RoutingConfig.kt):
- **Access / egress walk presets:** `5 / 10 / 15 min` (default `10 min`), calibrated against walking pace (`SLOW` / `NORMAL` / `FAST`) and capped for fast 0-round startup (top-12 stop groups on `Pass 1`, top-20 on `Full`).
- **Internal transfers:** Strictly bounded to `≤ 400 m` using precomputed graph footpaths.
- **Night walk window (`22:00–05:00`):** Expands access/walk-only radius to cover night transport gaps.

### Progressive Two-Pass Execution
To reduce blank loading screens on complex or filtered queries, `RouteResultsViewModel` executes a two-pass strategy:
1. **Cache lookup (`RaptorRouteCache.lookupSession`):**
   - `Fresh` → immediate render (`0 ms` engine work).
   - `Stale` (or `forceRefresh`) → immediate render of cached cards (*Stale-While-Revalidate*) with a slim top progress bar while recomputing in background.
   - *(Note: see [Session Caching](#session-caching-raptorroutecache) regarding unverified on-device `HIT` behavior.)*
2. **Pass 1 (`fastFirstPass = true`, `limit = 4`):**
   - Scans `2` start slices (`t0`, `t0 + 15 min`) with top-12 stop groups, zero Stage-2 iterations, no modal-alternative passes, and relaxed transfer-wait limits so rare suburban transfers are not dropped.
   - Falls back with a single probe (`t0 + 45 min`), a relaxed walk-radius probe for suburban endpoints, or (after `22:00`) a `00:00` probe on `tomorrowGraphForMidnight` when today has no departures.
   - Emits first cards to `_uiState` and calls `kotlinx.coroutines.yield()` so Compose can paint before `Full` starts.
3. **Full search (`limit = 10`):**
   - Runs backward Range-RAPTOR over a **3.5-hour** window (`14` probes) reusing `rangeBest*` pruning arrays, followed by bounded Stage-2 scanning (early exit on stagnation).
   - After `22:00`, `searchUpcomingDualSlot` caps today's leg and limits cross-midnight bridging to `3` hubs using 1-probe `fastFirstPass` sub-queries.
   - Runs modal alternative passes (`TRAM_ONLY`, `BUS_ONLY`) when applicable.
4. **Post-processing & Direct Route Preservation:**
   - Local walk reconciliation (`PedestrianRouter.routeFastSync`, `allowOnlineFallback = false`).
   - Live transfer validation/rebooking (`RealTimeTransferValidator.validateOrRebook`) using GTFS-RT delays.
   - Departed-trip cutoff in `Now` mode, anti-detour checks, micro-hop suppression, walk-ahead pruning, strict temporal dominance cleanup, `Bezpośrednio` (direct route) preference retention, and chronological wave sorting (`GeneralizedCostRanker`).
5. **Background OSRM refinement:**
   - `launchBackgroundOsrmRefinement` refines walk legs not covered by the local road graph asynchronously (`2000 ms` timeout), guarded by a monotonic `searchGeneration` counter so stale responses never overwrite newer searches.

### Calculation Pipeline Sequence

```mermaid
sequenceDiagram
    actor User
    participant VM as RouteResultsViewModel
    participant Cache as RaptorRouteCache
    participant Engine as RaptorEngine
    participant Walk as PedestrianRouter
    participant RT as RealtimeRepository
    participant OSRM as WalkingRouteProvider (OSRM)

    User->>VM: Open route search (origin → destination)
    VM->>Cache: lookupSession(key, now, isNowMode)
    alt Fresh HIT (< 2 min)
        Cache-->>VM: SessionCacheLookup.Fresh
        VM-->>User: Render cached cards (0 ms engine)
    else Stale HIT (>= 2 min) or MISS
        opt Stale HIT
            Cache-->>VM: SessionCacheLookup.Stale
            VM-->>User: Render cached cards (SWR spinner)
        end
        VM->>RT: refreshOnce() (non-blocking background launch)
        VM->>Engine: Pass 1 (fastFirstPass=true, limit=4, top-12 groups)
        Engine-->>VM: quickRaw (2 slices + suburban/tomorrow fallback)
        VM->>Walk: routeFastSync() (local only, 0 ms network)
        VM->>RT: validateOrRebook() with in-memory delays
        VM-->>User: Emit Pass 1 cards + yield()
        VM->>Engine: Full search (Range-RAPTOR 210 min, 14 probes / DualSlot)
        Engine-->>VM: Full ranked candidates (incl. Bezpośrednio)
        VM->>Walk: routeFastSync() + Pareto/detour cleanup
        VM->>Cache: put(key, results)
        VM-->>User: Update UI cards seamlessly
        VM->>OSRM: Background refinement (timeout 2000 ms, generation-guarded)
        OSRM-->>VM: Refined walk polylines/durations (if non-graph legs exist)
        VM-->>User: Patch cards in place
    end
```

### Session Caching (`RaptorRouteCache`)
Defined in [`RaptorRouteCache.kt`](app/src/main/java/pl/poznan/pyrtransit/domain/routing/RaptorRouteCache.kt):
- **Capacity:** LRU `LinkedHashMap` holding up to `10` entries.
- **Key quantization (`RouteCacheKey`):** Coordinates rounded to ~15 m grid cells; `Now` mode uses a fixed time bucket sentinel so minute rollovers do not change the key; also includes `via`, date, walk limits, walking pace, active constraints hash, and `gtfsGraphVersionHash`.
- **TTLs:** `2 min` fresh TTL for `Now` sessions, `5 min` for static/future queries, and `30 s` for strict `get()` realtime lookups.
- **Invalidation:** Automatic full clear when `gtfsGraphVersionHash` changes, plus manual **Clear route cache** in Developer Mode.
- **Implemented & unit-tested, but NOT wired into `RouteResultsViewModel`:** `singleFlight()` deduplication and `OfflineFirstRouteSearchPipeline` are covered by `Stage5RouteLatencyTest` / `OfflineFirstRouteSearchTest`, but the live `RouteResultsViewModel` does not invoke them yet.

> [!NOTE]
> **Audit note on cache hits:** While `RaptorRouteCache.lookupSession` passes unit tests for `Fresh`, `Stale`, and GTFS invalidation, the latest developer report showed **five consecutive route searches recording `Cache: MISS`** via `RouteTimeline`. Repeated-search `HIT` behavior on device should be treated as **unverified** until confirmed in live diagnostics.

---

## 6. Data Sources and Updates

| Data Type | Source | Update Mechanism | Offline Availability |
| :--- | :--- | :--- | :--- |
| **Static GTFS (ZTM Poznań)** | `ztm.poznan.pl/pl/dla-deweloperow/getGTFSFile` | Built by `.github/workflows/update-ztm-schedule.yml` **3× daily UTC** (`02:00`, `09:30`, `13:30`) → `raptor_engine.bin.gz`, `ui_meta.db.gz`, `version.json` published to GitHub Releases (`schedule-latest`, rotated to `schedule-prev`). App checks every **6 h** via `GtfsSyncWorker`. | **100% offline** once downloaded |
| **Regional Rail (KW / Polregio)** | `mkuran.pl/gtfs/polish_trains.zip` (fallback: `ws.kolejewlkp.pl:83/gtfs_kw.zip`) | Merged in `scripts/build_gtfs_db.py` during the same CI workflow (~40 km Poznań bbox). | **100% offline** |
| **Swarzędz SKA (400–499)** | `mkuran.pl/gtfs/swarzedz.zip` (fallback: `otwartedane.metropoliapoznan.pl/gtfs/swarzedz.zip`) | Merged with ZTM deduplication in `scripts/build_gtfs_db.py` (*0 trips in current `version.json` snapshot*). | **100% offline** when present |
| **GTFS-RT** (`trip_updates.pb`, `vehicle_positions.pb`, `feeds.pb`) | `ztm.poznan.pl/pl/dla-deweloperow/getGtfsRtFile` | Polled while UI is `STARTED` (default `20 s`, configurable `15/20/30/60 s` or off) with `ETag` / `Last-Modified` (`304`) & GZIP. | Graceful offline fallback to static schedule |
| **ZTM Alerts (*Komunikaty*)** | `feeds.pb` → RSS (`ztm.poznan.pl/pl/komunikaty/rss`) / HTML fallback | Cached locally in `ztm_alerts_cache.json` (in-memory/disk TTL managed by `ZtmAlertsRepository`). | Last cached alerts available offline |
| **Vehicle Equipment Dictionary** | `ztm.poznan.pl/.../getGtfsRtFile?file=vehicle_dictionary.csv` | Cached atomically in `ztm_vehicle_dictionary.csv`; synced every **5 days** in background. | **100% offline** from cache |
| **Ticket Sales Network** | `ztm.poznan.pl/wp-json/ztm-api/v1/getSalesNetwork` (fallback: `sprzedaz-biletow` page) | Cached atomically in `ztm_sales_points.json` (active points only); synced every **7 days** in background. | **100% offline** from cache |
| **Vector Map, Pedestrian Graph & Address DB** | Protomaps build + OpenStreetMap (via `pyosmium`) | Manual CI workflow `.github/workflows/build-poznan-map.yml` (`workflow_dispatch`, bbox `16.65,52.28,17.15,52.53`, `maxzoom=15`) → GitHub Releases (`map-v1`). Verified by SHA-256 and atomically replaced. | Offline geometry/routing/addresses once downloaded *(map text glyphs currently fetch from `protomaps.github.io` until cached)* |
| **Geocoding** | Offline SQLite FTS5 (`poznan_addresses.db`) + Room `geocoded_address_cache` with fallback to system `Android Geocoder` *(no public Photon/Nominatim demo instances in production builds)* | Used offline-first; system `Android Geocoder` is only queried when local FTS5 & Room cache have no matches (`1500 ms` timeout), and results are cached in Room. | Local FTS5 + Room cache work 100% offline |
| **Walking Route Refinement** | Offline `pedestrian_graph.bin` A* *(+ optional OSRM `routing.openstreetmap.de` in `debug` builds only; disabled in `release`)* | Non-blocking background refinement (`callTimeout = 2000 ms`) in debug builds only. | Offline A* / `haversine` estimate works offline |
| **Open-Source Licenses** | Built-in `OpenSourceLicensesScreen` backed by generated `app/src/main/assets/licenses/third_party_licenses.json` (`97` production dependencies) | Generated and verified via Gradle (`:app:generateThirdPartyLicenses` / `:app:verifyThirdPartyLicenses`). | **100% offline** (bundled in APK assets) |

*No API keys, tokens, or private endpoints are required or committed in the repository.*

---

## 7. Performance

### Key Mechanisms
- **Zero-copy `mmap` loading:** `raptor_engine.bin` is mapped directly into memory via `MappedByteBuffer` (`RaptorBinaryStore`) without SQLite deserialization.
- **Zero-allocation hot structures:** `RaptorScratch`, `FlatLabelArena`, `StopSpatialGrid`, and `VehicleEquipmentMask` (`ShortArray(10_000)`) minimize GC pressure during routing and GTFS-RT binding.
- **Two-pass progressive rendering:** `Pass 1` emits first cards immediately (with `yield()`), while `Full` completes in background without re-showing a loading spinner.
- **Non-blocking network boundaries:** Stage 0 performs **0 ms** of network I/O; OSRM and geocoder have strict cancellable timeouts (`2000 ms` / `1500 ms`).
- **MapLibre rendering optimizations (`LiveMapScreen.kt`):** Background GeoJSON batch preparation on `Dispatchers.Default`, `VisibleRegion` viewport culling, `GeoJsonSourceTracker` diffing to avoid redundant layer uploads, debounced camera updates (~120 ms), and configurable `setMaximumFps` (`30` / `60` FPS).

### `RouteTimeline` & Synthetic Benchmark Conditions
The app includes a built-in monotonic profiler (`RouteTimeline`, logcat tag `RouteTimeline`, surfaced in Developer Mode) that separates **Time to First Routes** (`FIRST_ROUTES_EMITTED`) from **Time to First Render** (`UI_FIRST_CONTENT_RENDERED`).

Synthetic JVM benchmark results from `PoznanScaleRaptorBenchmarkTest` (run on desktop JVM with JDK 21 — **not** universal guarantees on low-end Android devices; graph has `3,500` stops, `240` patterns, `40,000` trips, `15 min` walk radius, active filters, post-JIT warmup):
- Standard filtered query: `Pass 1 = 8.3 ms`, `Full = 60.4 ms`
- Sparse worst-case filtered query (trams only + `avoidTransfers`): `Pass 1 = 0.9 ms`, `Full = 2.7 ms`
- Late-evening `DualSlot` (`22:20`, suburban): `32.0 ms` (`8` routes)

---

## 8. Tech Stack

All versions below are verified directly from `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`, and `app/build.gradle.kts`.

| Category | Technology / Library | Version |
| :--- | :--- | :--- |
| **Language** | Kotlin | `2.0.21` |
| **Android SDK** | `minSdk` / `targetSdk` / `compileSdk` | `26` / `36` / `36` |
| **JVM Target** | `sourceCompatibility` / `targetCompatibility` / `jvmTarget` | `Java 17` (`17`) |
| **Build System** | Gradle Wrapper / AGP / KSP | `8.9` / `8.7.3` / `2.0.21-1.0.28` |
| **UI Framework** | Jetpack Compose BOM / Material 3 / Activity Compose | `2024.10.01` / (BOM) / `1.9.3` |
| **Navigation** | Navigation Compose | `2.8.4` |
| **Lifecycle / Core** | `core-ktx` / `lifecycle-*` | `1.15.0` / `2.8.7` |
| **Async** | `kotlinx-coroutines-android` | `1.9.0` |
| **DI** | AppContainer and AndroidX ViewModel factory | In-app |
| **Local Storage** | Room (`runtime`, `ktx`, `compiler`) / DataStore Preferences | `2.6.1` / `1.1.1` |
| **Background Work** | WorkManager (`work-runtime-ktx`) | `2.10.0` |
| **Networking** | OkHttp | `4.12.0` |
| **Serialization / Protobuf** | `kotlinx-serialization-json` / Square Wire (`wire-runtime`) | `1.7.3` / `5.1.0` |
| **Location** | Android LocationManager with AndroidX Core | Platform API |
| **Mapping** | MapLibre Native Android SDK (+ PMTiles) | `11.13.5` |
| **Testing** | JUnit / `kotlinx-coroutines-test` | `4.13.2` / `1.9.0` |
| **Data Builders (CI)** | Python + `pyosmium` + `go-pmtiles` | Python `3.12` (GitHub Actions) |

---

## 9. Project Structure

```text
pyrtransit/
├── .github/workflows/
│   ├── update-ztm-schedule.yml      # 3x daily GTFS -> raptor_engine.bin.gz + ui_meta.db.gz
│   └── build-poznan-map.yml         # Manual PMTiles + pedestrian graph + FTS5 addresses build
├── app/
│   ├── build.gradle.kts             # App config, signing, R8, dependencies
│   ├── schemas/                     # Exported Room schemas
│   └── src/
│       ├── main/
│       │   ├── java/pl/poznan/pyrtransit/
│       │   │   ├── MainActivity.kt / PyrTransitApp.kt
│       │   │   ├── core/            # TransitTime, GeoMath, PolylineGeometry, SuspendCatching, AppLog
│       │   │   ├── config/          # AppConfig, RoutingConfig, ZtmTariffConfig
│       │   │   ├── di/              # AppContainer.kt (DI container & ViewModel factory)
│       │   │   ├── data/
│       │   │   │   ├── common/      # AppJson, AtomicFiles, Sha256Utils, NetworkUtils, HttpUtils, StreamingFileDownloader, ReadOnlySqliteHelper
│       │   │   │   ├── gtfs/        # PrebuiltDbDownloader, DualSlotScheduleUpdater, GtfsImporter, FootpathGenerator, GeoUtils
│       │   │   │   ├── local/       # DatabaseHolder, GtfsDatabase, UiMetaDatabase, PreferencesRepository, PreferencesModels
│       │   │   │   │   ├── dao/ & entity/
│       │   │   │   │   └── navigation/  # UserNavigationDatabase (walk_shortcuts, geocoded_address_cache)
│       │   │   │   ├── location/    # PedestrianGraph, PrimitiveCollections, PedestrianRouter, WalkingRouteProvider, AddressSearchProvider, ReverseGeocoder
│       │   │   │   ├── map/         # MapDownloader
│       │   │   │   ├── notifications/ # TripTrackingService, TripNotificationManager, PyrTransitNotifications
│       │   │   │   ├── realtime/    # GtfsRtClient, RealtimeRepository, RealtimeModels, VehicleDictionaryRepository, ZtmAlertsRepository
│       │   │   │   ├── sales/       # SalesPointsRepository
│       │   │   │   └── worker/      # GtfsSyncWorker
│       │   │   ├── domain/
│       │   │   │   ├── model/       # AppSettings, GtfsRouteTypes, JourneyModels, PlaceModels, SalesPoint, VehicleEquipmentMask
│       │   │   │   ├── navigation/  # TripNavigationStateMachine, LiveRerouteEngine, VirtualRiderTracker, Telemetry
│       │   │   │   ├── routing/     # RaptorEngine, RaptorScratch, RaptorBinaryStore, PyrtBinaryHeader, MmapRaptorSchedule,
│       │   │   │   │                # TransitGraphRepository, TransitScheduleModels, StopSpatialGrid, RaptorRouteCache, RouteTimeline, GeneralizedCostRanker
│       │   │   │   ├── sales/       # SalesPointFinder
│       │   │   │   ├── tariff/      # ZtmTicketCalculator
│       │   │   │   └── traffic/     # TrafficAnalyzer (Corridor + RushHour + Evaluator)
│       │   │   └── ui/
│       │   │       ├── components/  # Shared UI widgets & Glass surfaces
│       │   │       ├── designsystem/# PyrTransit UI Kit (PyrTokens, PyrCard, PyrButton, PyrSnackbar, etc.)
│       │   │       ├── details/     # RouteDetailsScreen / ViewModel
│       │   │       ├── home/        # HomeScreen / ViewModel
│       │   │       ├── localization/# AppStrings + feature strings (PL/EN/RU/UK/DE)
│       │   │       ├── map/         # LiveMapScreen / ViewModel, StopBoardBottomSheet, PyrMapMarkerHelper
│       │   │       ├── navigation/  # LiveNavigationScreen / ViewModel
│       │   │       ├── onboarding/  # OnboardingScreen / ViewModel
│       │   │       ├── results/     # RouteResultsScreen / ViewModel
│       │   │       ├── settings/    # SettingsScreen / ViewModel, VisualStylePreviewSection, FavoriteTransfersScreen / ViewModel
│       │   │       ├── theme/       # PyrTransitTheme (Material 3 Light/Dark & visual styles)
│       │   │       └── timetables/  # TimetablesScreen / ViewModel
│       │   └── res/                 # Icons, TLS Certum CA (raw/ztm_certum_ca.pem), network_security_config.xml
│       └── test/java/pl/poznan/pyrtransit/  # 45 unit test classes + testsupport/
├── docs/                            # Project webpage & screenshots
├── gradle/libs.versions.toml        # Version catalog
├── scripts/
│   ├── common.py                    # Shared stdlib helpers (Haversine, SHA-256, gzip, Warsaw date)
│   ├── build_gtfs_db.py             # Hybrid GTFS -> PYRT binary + ui_meta.db builder
│   ├── build_osm_offline_data.py    # OSM -> PTWG pedestrian graph + FTS5 addresses builder
│   ├── test_rail_source.py          # Offline provenance & fallback regression tests
│   └── verify_licenses.py           # Third-party license inventory verifier
├── .editorconfig                    # UTF-8, LF, 4 spaces, Kotlin official style
├── AGENT.md                         # Developer/AI context & coding standards
├── changelog.md                     # Version history
├── CONTRIBUTING.md                  # CLA & contribution standards
├── LICENSE                          # PolyForm Noncommercial 1.0.0
└── version.json                     # Latest schedule artifact metadata
```

---

## 10. Building and Running

No Android Studio installation is required — everything runs via the Gradle Wrapper and Android SDK command-line tools.

### Prerequisites
- **JDK 21** (or **JDK 17**): Gradle `8.9` + AGP `8.7.3` compile to JVM 17 and are **incompatible with JDK 25+**. If multiple JDKs are installed on your system, explicitly set `JAVA_HOME` to **JDK 21** before invoking Gradle.
- **Android SDK** with `platforms;android-36` and `build-tools` configured in `local.properties` (`sdk.dir=...`).

### Clone the Repository
```bash
git clone https://github.com/gomania6/pyrtransit.git
cd pyrtransit
```

### Build Debug APK
**Linux / macOS:**
```bash
./gradlew :app:assembleDebug
```
**Windows PowerShell:**
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.10"
.\gradlew.bat :app:assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`.

### Build Signed Release APK
Create a gitignored `keystore.properties` in the project root (never commit real passwords or keystores):
```properties
storeFile=pyrtransit-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=YOUR_KEY_ALIAS
keyPassword=YOUR_KEY_PASSWORD
```
Alternatively, supply environment variables: `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. (If neither is present, `app/build.gradle.kts` falls back to the debug signing config.)

```bash
./gradlew :app:assembleRelease
```
Output: `app/build/outputs/apk/release/app-release.apk` (minified with R8, `shrinkResources`, ABIs `arm64-v8a` & `armeabi-v7a`).

### Run Unit Tests
Currently **288 unit tests** across **45 test classes**:
```bash
./gradlew :app:testDebugUnitTest
```

### Generate & Verify Third-Party Open-Source Licenses
Regenerates and verifies `app/src/main/assets/licenses/third_party_licenses.json` (97 production dependencies displayed in `OpenSourceLicensesScreen`):
```bash
./gradlew :app:generateThirdPartyLicenses
./gradlew :app:verifyThirdPartyLicenses
```

### Install and Launch via `adb`
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n pl.poznan.pyrtransit/.MainActivity
```

---

## 11. Testing and Development

### Test Suite Layout (`app/src/test/java/pl/poznan/pyrtransit/`)
The repository contains **45 unit test classes** (plus shared helpers in `testsupport/`) covering:
- **Routing & latency:** `PoznanScaleRaptorBenchmarkTest`, `RouteLatencyTest`, `RangeRaptorEnhancementsTest`, `RoutingOptimizationBenchmarkTest`, `OfflineFirstRouteSearchTest`, `RangeWindowAndLoadLaterStabilityTest`, `GeneralizedCostAndNightRoutingTest`, `DualSlotScheduleTest`, `ViaAndFavoriteTransfersTest`, `OriginStopSelectionRegressionTest`, `PedestrianAndTransferOptimizationTest`, `RaptorEngineTest`, `RaptorBinaryStoreTest`, `RaptorDataCacheBundleTest`, `RaptorComprehensiveUpgradeTest`.
- **Developer Mode & localization:** `DeveloperModeAndHeaderTest`, `LocalizationAndScheduleSearchTest`, `PyrDesignSystemAndMapStyleTest`, `VisualStyleTest`.
- **Realtime, navigation & map:** `DepartureStatusAndParetoTest`, `RealtimeNetworkResilienceTest`, `LiveMapSearchAndEarlyDelayTest`, `LiveNavigationAndVirtualRiderTest`, `NavigationLifecycleTest`, `TelemetryAndOffGraphTest`, `SmartBannerAndCorridorTest`, `MapPowerAndLifecycleTest`, `BearingStopsAndPinsTest`, `StopVirtualBoardAndAutoUpdateTest`.
- **Data, tariffs, traffic & sales:** `ServiceCalendarResolverAndCsvTest`, `ScheduleTransactionTest`, `AddressSearchProviderTest`, `LocationProviderPolicyTest`, `ZtmTicketCalculatorTest`, `TrafficAnalyzerTest`, `SalesPointsTest`, `VehicleDictionaryTest`, `RecentPlaceRankerTest`, `ShapeSlicerTest`, `RouteResultsDateAndWalkConfigTest`, `TransferTimingTest`.

### Running Tests Safely
- Run the full suite sequentially with heavy tasks like R8/Lint to avoid skewing latency assertions:
  ```bash
  ./gradlew :app:testDebugUnitTest
  ./gradlew :app:lintDebug
  ```
- Run a single test class:
  ```bash
  ./gradlew :app:testDebugUnitTest --tests "pl.poznan.pyrtransit.domain.routing.PoznanScaleRaptorBenchmarkTest"
  ```
- Verify Python offline builders and license inventory:
  ```bash
  python -m py_compile scripts/common.py scripts/build_gtfs_db.py scripts/build_osm_offline_data.py scripts/test_rail_source.py scripts/verify_licenses.py
  python scripts/build_gtfs_db.py --self-test
  python scripts/build_osm_offline_data.py --self-test
  python -m unittest discover -s scripts -p "test_*.py"
  python scripts/verify_licenses.py
  ```

### High-Risk Areas Requiring Regression Testing
- `RaptorEngine` Pareto pruning, direct-route (`Bezpośrednio`) retention, and `Pass 1` / `DualSlot` fallbacks.
- `RaptorRouteCache` key quantization, TTLs, single-flight cancellation, and GTFS version hash invalidation.
- GTFS-RT FNV-1a trip binding, bearing calculation, and early/late delay rendering.
- Polish diacritic/abbreviation normalization in offline FTS5 search.

### Contribution Conventions
See [`AGENT.md`](AGENT.md) and [`changelog.md`](changelog.md): when making meaningful changes, keep Clean Architecture boundaries intact, update `changelog.md`, and bump `versionCode` / `versionName` in `app/build.gradle.kts` (plus keep `AGENT.md` synchronized).

---

## 12. Limitations and Roadmap

### Known Limitations (Verified in Repo)
- **Geographic scope:** Tailored specifically to Poznań and its agglomeration (ZTM zones A–D, KW/Polregio ~40 km bbox, hardcoded hub transfer matrix in `PoznanHubTransferMatrix`).
- **Swarzędz SKA snapshot gap:** Although supported by `scripts/build_gtfs_db.py`, the current `version.json` snapshot contains `0` SKA stops/trips.
- **Unverified on-device cache hits:** Unit tests pass for `RaptorRouteCache`, but a recent developer report showed five consecutive searches recording `Cache: MISS`; `singleFlight()` and `OfflineFirstRouteSearchPipeline` are also not yet wired into `RouteResultsViewModel`.
- **No automated CI build/test workflow for Android APK:** `.github/workflows/` currently automates schedule and map data releases, not Android Gradle builds/tests.
- **Manual map rebuilds:** `build-poznan-map.yml` is triggered manually (`workflow_dispatch`) rather than on a schedule.
- **Real-device performance variance:** Synthetic JVM benchmarks do not fully represent low-end Android storage/CPU variance during cold `Full` searches on sparse suburban routes.
- **Upstream MapLibre native license notices:** The upstream AAR `org.maplibre.gl:android-sdk:11.13.5` does not bundle nested `LICENSE`/`NOTICE` files for statically linked native C/C++ dependencies inside `libmaplibre.so` (`third_party_licenses.json` displays the root `BSD-2-Clause` license declared in its POM).

### Suggested Future Roadmap *(Planned / Ideas — Not Currently Implemented)*
- Wire `RaptorRouteCache.singleFlight()` and diagnose why consecutive device searches reported `Cache: MISS` in `RouteTimeline`.
- Automated GitHub Actions workflow running `:app:testDebugUnitTest` and `:app:assembleDebug` on pull requests.
- Periodic scheduled refresh for `map-v1` (`poznan.pmtiles`, `pedestrian_graph.bin.gz`, `poznan_addresses.db.gz`).
- Android instrumentation / macrobenchmark tests measuring cold-start Compose frame times (`UI_FIRST_CONTENT_RENDERED`) on physical devices.
- Investigation and restoration of Swarzędz SKA GTFS feed ingestion when upstream data is available.
- Optional export/import of user favorites, quick destinations, and custom transfers.

---

## 13. Contributing and License

- **Contributing:** Please read [`CONTRIBUTING.md`](CONTRIBUTING.md) before submitting a Pull Request (includes the Contributor License Agreement).
- **Source Code License:** Licensed for non-commercial use under [PolyForm Noncommercial 1.0.0](LICENSE).
- **Branding & Visual Assets (All Rights Reserved):** The **PyrTransit** name, logo, app icon (`icon/pyricon.png`), and related visual identity are owned by `Gomania` (`Copyright (c) 2026 Gomania`) and may not be used in forks or derivative projects without prior written permission.
- **Data Attribution:** ZTM Poznań Open Data, Koleje Wielkopolskie & Polregio (via `mkuran.pl`), © OpenStreetMap contributors (ODbL), Protomaps (PMTiles), MapLibre Native, OSRM, Photon, Nominatim.

> **Disclaimer:** PyrTransit is an independent, non-commercial, source-available project and is not affiliated with ZTM Poznań or any other transport operator.
