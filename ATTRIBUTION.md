# Data Attribution, Licensing & Third-Party Notices — PyrTransit

This document records the primary data sources, reuse conditions, ODbL classifications, external service boundaries, and unresolved verification items for **PyrTransit** (`pl.poznan.pyrtransit`).

---

## 1. Project License (Unchanged)

- **Software license:** [PolyForm Noncommercial License 1.0.0](LICENSE) (`https://polyformproject.org/licenses/noncommercial/1.0.0`)
- **Required Notice:** `Copyright (c) 2026 Gomania (https://github.com/gomania6/PyrTransit)`
- **Classification:** Source-available for noncommercial purposes (not an OSI-approved open-source license).
- **Contributor License Agreement:** [CONTRIBUTING.md](CONTRIBUTING.md)
- **Unresolved ownership/CLA verification item:** Full git commit authorship history and contributor CLA acceptance records should be audited directly against the hosted GitHub repository before any future licensing change or commercial monetization.

---

## 2. Public Transport Data Sources

### 2.1 ZTM Poznań (Static GTFS, GTFS-RT, Vehicle Dictionary, Sales Network, Alerts)

- **Primary source (verified HTTP 200):** Zarząd Transportu Miejskiego w Poznaniu (ZTM Poznań) / Miasto Poznań — Portal deweloperski / Otwarte dane (`https://www.ztm.poznan.pl/otwarte-dane`).
- **Mandatory reuse conditions (quoted from `https://www.ztm.poznan.pl/otwarte-dane`):**
  > *"Warunkami ponownego wykorzystania są: 1. poinformowanie o źródle pozyskania informacji, 2. poinformowanie o ostatniej aktualizacji danych, 3. poinformowanie o przetworzeniu pozyskanych danych."*
  1. Identify the source of the information (**ZTM Poznań / Miasto Poznań**).
  2. State the date of the last update (`buildDate` / `feedVersion`, displayed in **Settings → About**).
  3. **Disclose that the obtained data has been processed/modified.**
- **Actual transformations performed by PyrTransit (`scripts/build_gtfs_db.py`):**
  - Restricts service calendars to a 60-day rolling window (`CALENDAR_WINDOW_DAYS = 60`).
  - Simplifies `shapes.txt` polylines using Douglas–Peucker (`4.0 m` tolerance) and Google Encoded Polyline encoding.
  - Compiles schedules into a flat CSR binary (`raptor_engine.bin`) and lightweight UI SQLite database (`ui_meta.db`).
  - Computes stop-to-stop transfer times (combining `transfers.txt`, spatial clustering, Poznań hub minimum buffers, and optional OSM pedestrian graph distances).
  - Merges ZTM schedules with filtered regional rail schedules (`KW` / `PR`) within the Poznań agglomeration.

### 2.2 Regional Rail GTFS (`mkuran.pl/gtfs/polish_trains.zip`)

- **Primary source inspected:** `https://mkuran.pl/gtfs/polish_trains.zip` (`feed_info.txt`: publisher `Mikołaj Kuranowski`, `https://mkuran.pl/gtfs`, feed version `2026-12-12T16:23:24.094147+01:00`).
- **Fallback source:** Koleje Wielkopolskie (`http://ws.kolejewlkp.pl:83/gtfs_kw.zip`).
- **Imported subset (`scripts/build_gtfs_db.py`):** Filtered strictly to `RAIL_AGENCIES = {"KW", "PR"}` (**Koleje Wielkopolskie** and **Polregio**) within a ~40 km radius of Poznań.
- **Exact `attributions.txt` entries inspected in `polish_trains.zip`:**
  - `PLK` — `Data: PKP Polskie linie Kolejowe S.A.` (`https://www.plk-sa.pl/klienci-i-kontrahenci/api-otwarte-dane`, `is_authority=1`, `is_data_source=1`) → **Applies** to imported `KW`/`PR` schedules.
  - `MK` — `GTFS: Mikołaj Kuranowski` (`https://mkuran.pl/gtfs/`, `is_producer=1`) → **Applies** to the compiled GTFS feed.
  - `KM` — `Data: Koleje Mazowieckie - KM sp. z o.o.` (`is_operator=1`, `is_data_source=1`) → **Does NOT apply** because `KM` is excluded by `RAIL_AGENCIES = {"KW", "PR"}`.
- **Metadata preservation:** `scripts/build_gtfs_db.py` preserves applicable `attributions.txt` records in `version.json` (`attributions` array) without altering `raptor_engine.bin` (`PYRT` v1) or `ui_meta.db` formats.

---

For newly generated schedules, `rail_source` records the successful download URL, acquisition time in UTC and the publisher and version reported by the feed, when present. Local archives do not establish acquisition time. The feed version is not a verified PKP production timestamp. Confirm applicable [PKP PLK reuse conditions](https://bip.plk-sa.pl/ponowne-wykorzystywanie), processing notification and permission for fallback redistribution separately. The app still lists the usual providers in its general About text. Use the per-release metadata to identify the actual archive.

## 3. OpenStreetMap & ODbL Classification of Generated Artifacts

All OSM-derived map and routing artifacts are built transparently by public CI workflows in this repository (`.github/workflows/build-poznan-map.yml`, `scripts/build_osm_offline_data.py`, `scripts/build_gtfs_db.py`) and attributed to **© OpenStreetMap contributors** under the **Open Database License (ODbL 1.0)** (`https://www.openstreetmap.org/copyright`).

| Generated Artifact | Source | Source License | ODbL Classification | Redistributed? | Attribution & Share-Alike Requirements | Unresolved Legal Questions |
| :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| **`poznan.pmtiles`** | Protomaps daily build (`build.protomaps.com`), bbox `16.65,52.28,17.15,52.53`, `maxzoom=15` | ODbL 1.0 (OSM) + Protomaps basemap schema | [Upstream Produced Work](https://docs.protomaps.com/basemaps/downloads), regional extract status under review | Yes (GitHub Releases `map-v1`) | Compact interactive map credit, linked attribution and About links. Distribution includes MAP-NOTICE.txt | Check the regional extract and verify map controls on devices |
| **`pedestrian_graph.bin.gz`** | Geofabrik `wielkopolskie-latest.osm.pbf` via `scripts/build_osm_offline_data.py` | ODbL 1.0 (OSM) | **Derivative Database** (CSR `PTWG` v1 pedestrian routing graph) | Yes (GitHub Releases `map-v1`) | ODbL attribution and Share-Alike (§4.3, §4.4); both the binary and Python builder script are publicly available | None blocking |
| **`poznan_addresses.db.gz`** | Geofabrik `wielkopolskie-latest.osm.pbf` via `scripts/build_osm_offline_data.py` | ODbL 1.0 (OSM) | **Derivative Database** (SQLite FTS5 address & POI database) | Yes (GitHub Releases `map-v1`) | ODbL attribution and Share-Alike (§4.3, §4.4); both the database and Python builder script are publicly available | None blocking |
| **`raptor_engine.bin.gz`** | ZTM Poznań GTFS + `polish_trains.zip` (`KW`, `PR`) + **optional** scalar transfer durations (`walk_sec`) computed using `pedestrian_graph.bin.gz` | Independent GTFS provider terms (ZTM / PKP PLK / mkuran.pl); optional transfer durations derived from ODbL `pedestrian_graph.bin.gz` | **Collective Database** (independent GTFS schedule layers) + **optional OSM-derived scalar `walk_sec` transfer layer** | Yes (GitHub Releases `schedule-latest` / `schedule-prev`) | Preserve independent GTFS attributions and ZTM modification disclosure. Do **not** relicense independent GTFS schedules under ODbL. Document optional OSM-derived transfer durations separately; the input `pedestrian_graph.bin.gz` and generator script are already public | Whether scalar stop-to-stop `walk_sec` integers computed from `pedestrian_graph.bin.gz` constitute a "substantial" OSM extraction under ODbL §1.0 / EU Database Directive if distributed without the source graph (mitigated because `pedestrian_graph.bin.gz` and `build_gtfs_db.py` are publicly distributed) |

---

## 4. Third-Party Software Licenses (Release APK)

- Gradle `packaging.resources.excludes` strips duplicate `META-INF/LICENSE*` and `META-INF/NOTICE*` files to prevent APK merge collisions.
- To satisfy Apache License 2.0 (§4(a), §4(d)) and MapLibre Native's BSD-2-Clause binary redistribution conditions, PyrTransit provides an in-app **Settings → About → Open-Source Licenses** screen backed by `app/src/main/assets/licenses/third_party_licenses.json`.
- **Reproducible generation & verification procedure** (run on a build machine / CI with JDK 17/21 and Android SDK before assembling a release APK):
  ```bash
  ./gradlew :app:generateThirdPartyLicenses
  ./gradlew :app:verifyThirdPartyLicenses
  ./gradlew :app:assembleRelease
  python3 scripts/verify_licenses.py --apk app/build/outputs/apk/release/app-release.apk
  ```
- The release build verifies coordinates against Gradle, license metadata and pinned supplemental files before merging assets. Keep the following files with the software when redistributing it.
  - MapLibre Native Android 11.13.5 — [base license](https://github.com/maplibre/maplibre-native/blob/android-v11.13.5/LICENSE.md), [Android notices](https://github.com/maplibre/maplibre-native/blob/android-v11.13.5/platform/android/LICENSE.md), [core notices](https://github.com/maplibre/maplibre-native/blob/android-v11.13.5/LICENSES.core.md).
  - [MapLibre Gestures 0.0.4](https://github.com/maplibre/maplibre-gestures-android/blob/0.0.4/LICENSE.md).
  - [Apache 2.0](licenses/Apache-2.0.txt) for the reduced [GTFS-RT schema](https://github.com/google/transit/blob/master/gtfs-realtime/proto/gtfs-realtime.proto), Gradle wrapper scripts, [Gson 2.10.1](https://github.com/google/gson/blob/gson-parent-2.10.1/LICENSE), [ListenableFuture 1.0](https://central.sonatype.com/artifact/com.google.guava/listenablefuture/1.0) and [JetBrains Annotations 23.0.0](https://github.com/JetBrains/java-annotations/blob/23.0.0/LICENSE.txt).
- Recheck upstream notices when updating dependencies. Metadata validation alone cannot establish completeness of all third-party notices.

---

## 5. External Endpoints & Fair-Use / Reliability Boundaries

| Endpoint | Role | Dev (`debug`) | Prod (`release`) | Policy / Reliability Notes |
| :--- | :--- | :---: | :---: | :--- |
| `nominatim.openstreetmap.org` | Public Nominatim geocoder | **Removed** | **Removed** | Removed from automatic address search to comply with OSMF Nominatim Usage Policy (forbids client-side autocomplete; 1 req/s global cap). |
| `photon.komoot.io/api/` | Optional online address fallback | Enabled (`ENABLE_PUBLIC_DEMO_PHOTON = true`) | **Disabled** (`ENABLE_PUBLIC_DEMO_PHOTON = false`) | Community demo server; fair-use throttling, no SLA. Production relies on offline FTS5 DB, local Room cache, and Android `Geocoder`. |
| `routing.openstreetmap.de/routed-foot` | Optional background walking polyline refinement | Enabled (`ENABLE_PUBLIC_DEMO_OSRM = true`) | **Disabled** (`ENABLE_PUBLIC_DEMO_OSRM = false`) | FOSSGIS demo server (1 req/s, no SLA, not for production apps). Production relies on offline `pedestrian_graph.bin` (A*) and deterministic fallback. |
| `protomaps.github.io/basemaps-assets/fonts/...` | Map label `.pbf` font glyphs | Enabled | Enabled (cached after first load) | GitHub Pages hosting (not a production CDN). **Impact on offline rendering:** Map geometry (`poznan.pmtiles`) renders offline, but street/place text labels require initial network access until cached or until `.pbf` glyphs are bundled locally. |
| `github.com/gomania6/pyrtransit/releases/...` | Static schedule & map artifact downloads | Enabled | Enabled | Direct release downloads bypass the 60 req/hr REST API limit; `api.github.com` is used only as a cold-start fallback if `schedule-prev` direct fetch fails. Subject to GitHub AUP at high CDN scale. |
