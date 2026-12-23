# AGENT.md — PyrTransit (ZTM Poznań Offline-First Navigator)

Контекстный файл для продолжения работы над проектом в новом чате (`e:\dojade`).

## 1. Обзор проекта
**PyrTransit** — нативное Android-приложение на **Kotlin 2.0.21 + Jetpack Compose (Material 3)** — сверхбыстрый офлайн-навигатор общественного транспорта для Познани и агломерации (**ZTM Poznań**, зоны **A / B / C / D**, **Swarzędz SKA**, региональные поезда **KW / Polregio**) без рекламы и собственного бэкенд-сервера.

- **Репозиторий GitHub:** `https://github.com/gomania6/pyrtransit`
- **Package / Application ID:** `com.gomania.pyrtransit` (Kotlin namespace: `pl.poznan.pyrtransit`, отображаемое имя — **PyrTransit**, `versionCode = 80`, `versionName = "1.0.79.231226"`)
- **Changelog:** история изменений по версиям и датам ведётся в [changelog.md](changelog.md) — при каждом значимом изменении или обновлении версии ИИ обязан добавлять туда запись и обновлять `versionCode`/`versionName`.
- **SDK:** `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`
- **Сборка и среда (ВАЖНО):**
  - На машине по умолчанию стоит другая версия Java, но **Gradle 8.9 + AGP 8.7.3 требуют JDK 21**.
  - Всегда запускайте Gradle с:
    ```powershell
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.10"
    .\gradlew.bat testDebugUnitTest assembleRelease
    ```
  - Android SDK: `C:\Users\goman\AppData\Local\Android\Sdk` (в `local.properties`).
  - **Релизная подпись:** настроен постоянный PKCS12 keystore `pyrtransit-release.jks` + `keystore.properties` (оба в `.gitignore`, также поддерживаются env-переменные `KEYSTORE_PATH` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD` для CI).
  - **Оптимизация релизного APK:** R8 (`isMinifyEnabled = true`, `isShrinkResources = true`), 5 локалей (`ru, uk, pl, en, de`), ABI `arm64-v8a` + `armeabi-v7a` (~26,13 МБ).
  - **Стек:** Kotlin 2.0.21, KSP 2.0.21-1.0.28, Compose BOM 2024.10.01 (Material 3, Navigation Compose 2.8.4), AppContainer + AndroidX ViewModel Factory, DataStore Preferences 1.1.1, OkHttp 4.12.0, Square Wire 5.1.0 (`gtfs-realtime.proto`), MapLibre Native Android 11.13.5 (`pmtiles://file://...`), WorkManager 2.10.0, Android LocationManager + AndroidX Core, Room 2.6.1 (fallback).

---

## 2. Реализованная архитектура

### A. Ядро, конфигурация, DI и тарифы (`core/`, `config/`, `di/`, `domain/tariff/`)
- **`core/` (общие кросс-слойные утилиты):**
  - `core/time/TransitTime.kt` (`WARSAW_ZONE`, `SECONDS_PER_DAY`, нормализация и форматирование времени).
  - `core/geo/GeoMath.kt` и `core/geo/PolylineGeometry.kt` (Haversine, быстрое плоское расстояние, азимуты, проекция и интерполяция полилиний).
  - `core/coroutines/SuspendCatching.kt` (`suspendRunCatching` с обязательным пробросом `CancellationException`).
  - `core/logging/AppLog.kt` (безопасная для JVM-тестов обёртка над `android.util.Log`).
- **`di/AppContainer.kt` + `PyrTransitApp.kt`:** единый контейнер зависимостей, AndroidX `ViewModelProvider.Factory` и `OkHttpClient` с общим `User-Agent`-перехватчиком.
- `AppConfig.kt`:
  - Прямой GTFS ZTM Poznań + GTFS-RT (`trip_updates.pb`, `vehicle_positions.pb`, `feeds.pb`) + `Komunikaty` (`rss` / `html`).
  - GitHub Releases (`gomania6/pyrtransit`):
    - `schedule-latest`: `version.json`, `raptor_engine.bin.gz`, `ui_meta.db.gz`.
    - `map-v1`: `map_version.json`, `poznan.pmtiles`, `pedestrian_graph.bin.gz`, `poznan_addresses.db.gz`.
- `RoutingConfig.kt`:
  - Централизованный конфиг движка маршрутизации: пешие радиусы (`MAX_INITIAL_WALK_METERS = 1200.0`, `MAX_FINAL_WALK_METERS = 1200.0`, `WALK_SPEED_MPS = 1.12` (~4.03 км/ч), `STOP_CLUSTER_RADIUS_METERS = 350.0`, `RAIL_ENDPOINT_CLUSTER_RADIUS_METERS = 700.0`), раунды и пересадки (`MAX_ROUNDS = 4` до 3 пересадок, `RANGE_RAPTOR_WINDOW_SEC = 45 * 60`, `MAX_RANGE_PROBES = 10`, `PARETO_BAG_CAPACITY = 3`, `MAX_RESULTS_COUNT = 8`, `MAX_MODAL_ALT_DELAY_SEC = 90 * 60`), пороги анти-объезда и веса режимов `BEST` / `CONVENIENT` / `FASTEST` / `FEWER_TRANSFERS`.
- `ZtmTariffConfig.kt` + `ZtmTicketCalculator.kt`:
  - Временные билеты ZTM (15 / 45 / 90 мин / 24 ч, Normalny и Ulgowy, буфер +5 мин и опоздания).
  - PEKA tPortmonetka с учётом правила продолжения тарифа при пересадке `≤ 20 мин` (`pekaStopGroups`).
  - Автоматическое скрытие цены на маршрутах с линиями **PKS** (`hasNonZtmPksLeg`).

### B. Сетевая безопасность TLS (`res/raw/ztm_certum_ca.pem`, `res/xml/network_security_config.xml`)
- Вшита цепочка УЦ **Certum** строго для `ztm.poznan.pl` (исправляет `CertPathValidatorException` на Android).

### C. Гибридный слой данных (`data/`) и GitHub Actions (`format_version = 2`)
- **Основной путь — Zero-copy `mmap` (`RaptorBinaryStore.kt` + `MmapRaptorSchedule.kt` + `UiMetaDatabase.kt`):**
  - `scripts/build_gtfs_db.py` собирает два компактных артефакта:
    1. `raptor_engine.bin.gz` (формат CSR `PYRT` v1, расширение `RFL1` после индекса RT для ограничений посадки, высадки и пересадок, доступности рейсов, расстояний и минимального времени перехода, Little-Endian, выравнивание секций по 8 байт, CRC32, дельта-упакованные `stop_times`, 64-битные битовые маски календаря на окно **60 дней** `[today .. today + 60]`, предрасчитанные footpaths с учётом `pedestrian_graph.bin.gz`, отсортированная таблица FNV-1a хэшей `gtfs_trip_id` для O(log N) привязки GTFS-RT).
    2. `ui_meta.db.gz` (лёгкая SQLite-база только для UI: `stops_ui`, `stops_fts` (FTS5 с безопасным fallback на `LIKE`), `routes_ui` и `shapes_ui` с упрощением Дугласа–Пекера 4.0 м и Google Polyline).
  - Объединяет ZTM Poznań, открытый фид **Swarzędz SKA** (серия `400–499`, префикс `ska_`, дедупликация с ZTM) и региональные поезда **Koleje Wielkopolskie / Polregio** (`KW` / `PR` в радиусе 40 км от Познани, префикс `rail_`).
  - `PrebuiltDbDownloader.kt` скачивает `version.json`, `raptor_engine.bin.gz` и `ui_meta.db.gz` во временные `.tmp`-файлы, проверяет SHA-256, заголовок `PYRT` + `CRC32` и целостность `ui_meta.db`, закрывает старый `MappedByteBuffer` (`TransitGraphRepository.closeBinaryStoreForAtomicReplace`), атомарно подменяет файлы и удаляет устаревшую Room-базу / legacy-кэши (`DatabaseHolder.cleanupTemporaryAndJunkFiles`).
  - `TransitGraphRepository.kt` открывает `raptor_engine.bin` через `mmap` (**< 5 мс**) и поднимает `MmapRaptorSchedule` поверх `UiMetaCache` (модели вынесены в `TransitScheduleModels.kt`, парсер заголовка — в `PyrtBinaryHeader.kt`). `PyrTransitApp.onCreate` при старте очищает старые `.tmp`/мусор и прогревает граф на сегодня и завтра.
- **Общие утилиты слоя данных (`data/common/`):** `AppJson`, `AtomicFiles`, `Sha256Utils`, `NetworkUtils`, `HttpUtils`, `StreamingFileDownloader`, `ReadOnlySqliteHelper`. Модели настроек вынесены в `PreferencesModels.kt`, примитивные коллекции графа — в `PrimitiveCollections.kt`, модели RT — в `RealtimeModels.kt`.
- **Общий модуль Python (`scripts/common.py`):** общие stdlib-хелперы (`haversine_meters`, `sha256_file`, детерминированный `gzip_file`, `get_warsaw_today`) для `build_gtfs_db.py` и `build_osm_offline_data.py`.
- **Резервный путь (Fallback):** Room v4 (`GtfsDatabase.kt`, `MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`) + `GtfsImporter.kt` (прямой ZTM GTFS ZIP) + `RaptorDataCache.kt` (`ODRC` v1 / `ODRB` v1) используются только при отсутствии `raptor_engine.bin`, без затирания актуального гибридного графа при временном сбое сети.
- **Расписание CI/CD:**
  - `.github/workflows/update-ztm-schedule.yml`: запускается **3 раза в сутки (UTC)**: `0 2 * * *`, `30 9 * * *` и `30 13 * * *` (плюс `workflow_dispatch`) с `concurrency`-локом; подтягивает `pedestrian_graph.bin.gz` из `map-v1`, запускает `scripts/build_gtfs_db.py`, публикует `raptor_engine.bin.gz`, `ui_meta.db.gz` и `version.json` в `schedule-latest`, коммитит `version.json` в репозиторий и делает keepalive-коммит каждые 50 дней неактивности.
  - `.github/workflows/build-poznan-map.yml` (`workflow_dispatch`): извлекает `poznan.pmtiles` из Protomaps (`--bbox=16.65,52.28,17.15,52.53 --maxzoom=15`), запускает `scripts/build_osm_offline_data.py` и публикует в `map-v1`: `map_version.json` (с SHA-256), `poznan.pmtiles`, `pedestrian_graph.bin.gz` (`PTWG` v1, CSR-граф тротуаров для офлайн A* < 5 мс) и `poznan_addresses.db.gz` (SQLite FTS5 по улицам/домам/POI с нормализацией польских диакритиков и B-tree `(lat, lon)` для обратного геокодинга).
- **Автообновление с выбором сети Wi-Fi / мобильные данные (`GtfsSyncWorker.kt`, `MapDownloader.kt`, `MainActivity.kt`):**
  - `PeriodicWorkRequest` каждые **6 часов** (`SYNC_INTERVAL_HOURS = 6L`, `setRequiresBatteryNotLow(true)`) и фоновая проверка при старте обновляют гибридное расписание и офлайн-карту / OSM-паки с проверкой SHA-256 и атомарной заменой. По умолчанию включён режим «Автообновление только по Wi-Fi» (`autoUpdateWifiOnly = true`, `NetworkType.UNMETERED`), а при его выключении в настройках разрешается обновление через мобильные данные (`NetworkType.CONNECTED`).
- **Единый пеший маршрутизатор и офлайн-геокодер (`data/location/`):**
  - `PedestrianGraph.kt` + `PedestrianRouter.kt` — единый источник истины для RAPTOR (multi-source Дейкстра `computeWalkDistancesToTargets` / `computeMultiSourceWalks`), `RouteResultsViewModel` и `RouteDetailsViewModel` (офлайн A* по `pedestrian_graph.bin` -> кэш -> резерв OSRM / 1.25×, базовая скорость `1.35 м/с` с масштабированием по `WalkingPace`).
  - `OfflineAddressDatabase.kt` + `ReverseGeocoder.kt` + `AddressSearchProvider.kt` + `TextSearchUtils.kt` — офлайн-поиск по улицам/домам/POI через FTS5 (с fallback на `LIKE`), нормализация польских диакритиков и сокращений (`św. ↔ święty`, `al. ↔ aleja`, `os. ↔ osiedle`, `pl. ↔ plac`), а также офлайн обратный геокодинг при выборе точки на карте.
- **GTFS-RT и объявления (`data/realtime/`):**
  - `RealtimeRepository.kt` + `GtfsRtClient.kt` + `DepartureStatusResolver.kt` + `RealTimeTransferValidator.kt`: настраиваемый интервал (`15/20/30/60 с` или выкл `0`), привязка к `Lifecycle.State.STARTED`, `ETag`/`Last-Modified` (`304 Not Modified`), `Accept-Encoding: gzip`, биндинг задержек к `RaptorBinaryStore.liveDelaysSec` по FNV-1a хэшу, Spatial/Sequence Lock и живая валидация пересадок.
  - `ZtmAlertsRepository.kt`: `GTFS-RT ServiceAlerts` (`feeds.pb`) -> RSS/HTML лента *Komunikaty ZTM Poznań* (лимит 256 КБ, кэш 15 мин, локальный JSON-кэш `ztm_alerts_cache.json`).
  - `SalesPointsRepository.kt` + `SalesPointFinder.kt`: офлайн-база активных билетоматов и пунктов продаж ZTM Poznań (`ztm_sales_points.json`, атомарная подмена, синхронизация раз в 7 дней, парсер часов работы, приоритетный поиск `Biletomat 24h -> POK/BOK -> PS`, контекстная строка в «Bejmy • Rekomendacja biletu», кликабельный значок билета у остановок по маршруту и MapLibre-слой `sales-points-layer` с `minZoom = 15.5f`).
  - `VehicleDictionaryRepository.kt` + `VehicleEquipmentMask.kt`: офлайн-словарь бортов ZTM Poznań (`vehicle_dictionary.csv`, синхронизация раз в 5 дней, Zero-Allocation `ShortArray(10_000)` O(1) битовая маска оснащения, привязка к GTFS-RT `vehicle_positions.pb` / `trip_updates.pb`, компактные значки в деталях/навигации, подсказка билетомата в салоне в *Bejmy* и чипы удобств в карточке борта на карте).
- **Уведомления и сопровождение (`data/notifications/`):**
  - `PyrTransitNotifications.kt`, `TripNotificationManager.kt` + `TripTrackingService.kt` (Foreground-сервис `location|dataSync`, каналы `IMPORTANCE_LOW` + `IMPORTANCE_HIGH` Heads-Up с двойной вибрацией, совместимость со смарт-часами `CATEGORY_NAVIGATION` / `VISIBILITY_PUBLIC`, адаптивный GPS и иконка `ic_stat_pyrtransit.xml`).

### D. Движок маршрутизации RAPTOR (`domain/routing/` и `domain/traffic/`)
- Единый интерфейс `RaptorSchedule` (`MmapRaptorSchedule` в продакшене, `RaptorData` в тестах/fallback), `RaptorEngine.kt` + вынесенный zero-allocation буфер `RaptorScratch.kt` (`FlatLabelArena`, `RaptorScratch`), 3-критериальная Парето-оптимальность `(время прибытия + пересадки + суммарное время пешком)`, 45-минутное окно Range-RAPTOR, ночные рейсы `24:00+` вчерашних суток (`prev_`).
- **Stop Cluster & `PoznanHubTransferMatrix`:** кластеры 350 м / 700 м для ж/д станций, настраиваемое время подхода от адреса/карты 5–30 мин по `PedestrianGraph`, буферы узлов Познани (`Rondo Kaponiera`, `Poznań Główny` / `Dworzec Zachodni`, `Rondo Rataje`, `Rondo Śródka`, `Górczyn PKM`, `Głogowska/Hetmańska`, `Most Teatralny`, `Ogrody`).
- **Обобщённая стоимость и очистка выдачи (`GeneralizedCostRanker`):** режимы `BEST` / `CONVENIENT` / `FASTEST` / `FEWER_TRANSFERS`, защита прямых рейсов, отсечение ушедших рейсов старше `-5 мин`, подавление микро-подскоков (`< 5 мин`) и лишних пересадок, анти-объезд, дедупликация цепочек, выдача по умолчанию **8 маршрутов**.
- **Прогнозирование пробок (`TrafficAnalyzer.kt`):** `CorridorTrafficAnalyzer` (медианная задержка попутных автобусов из GTFS-RT `>= 4 мин`) + `RushHourTrafficProfile` (утренние/вечерние часы пик Пн–Пт для пригородных/магистральных автобусных коридоров) + `JourneyTrafficEvaluator` (предупреждения на карточках и в деталях).

### E. UI (`ui/`) — 5 языков (`PL / EN / RU / UK / DE` в `AppStrings.kt`) + `AppLanguage.SYSTEM`
- **Локализация:** `AppLanguage.SYSTEM` по умолчанию (считывает системную локаль Android с fallback на `PL`).
- **Иконки:** адаптивная иконка лаунчера из `icon/pyricon.png` (`#0D3D27`) и логотип `ic_pyrtransit_logo.png` из `icon/pyriconnogreen.png`.
- **`OnboardingScreen` / `OnboardingViewModel`:** на первом запуске расписание и карта загружаются параллельно. В одной карточке показан общий прогресс трёх этапов с равными весами. Третий этап учитывает два отдельных файла (адреса и пешеходный граф). Скорость и оценка времени относятся к PMTiles. По умолчанию карта ждёт безлимитную сеть, можно разово разрешить мобильную. После готовности расписания можно продолжить в фоне. Уведомления о ходе и результате используют канал offline_map_download. Скорость и оценку остатка считает MapDownloadMeter. Закрытый BroadcastReceiver MapDownloadControl обрабатывает паузу и возобновление с проверкой ID задачи и сохранением ограничения сети. Уникальная задача WorkManager `MapDownloadWorker` поддерживает докачку PMTiles и обновляет OSM-паки. При отсутствии `map_version.json` SHA-256 берётся из метаданных файлов релиза GitHub.
- **`HomeScreen` / `HomeViewModel` / `RecentPlaceRanker`:** чистый режим поиска с разделителями, кнопка выбора на карте внутри поля ввода (`MapLocationPickerDialog` с примагничиванием к остановкам в радиусе 20 м и тактильным откликом), 3-барабанный выбор даты/времени, быстрые маршруты и история.
- **`RouteResultsScreen` / `RouteResultsViewModel`:** 8 маршрутов, реверс маршрута (`⇅`) в шапке без возврата на главный экран, свайпы «ранее/позже», бейджи `Отъезжает` / `<1 мин`, `⚠ Пробки`, живые задержки.
- **`RouteDetailsScreen` / `RouteDetailsViewModel`:** таймлайн на 90% ширины с видимой полоской карты слева, с переключением на карту и сохранением прокрутки, пересадка без отдельной карточки с пунктиром между временем прибытия и отправления, разбивка времени пересадки на переход и ожидание (`TransferTiming`), контрастная палитра сегментов (в т.ч. фиолетовый 4-й сегмент), `ShapeSlicer` (сплошной активный участок поверх полупрозрачных хвостов `alpha = 0.35`), оффлайн-карта `OfflineMapStyleHelper` (лимит 30/60 FPS), строго 1 маркер транспорта на сегмент, кнопка сопровождения в TopAppBar.
- **`TimetablesScreen` / `TimetablesViewModel`:** вкладки «Трамваи | Автобусы | Поезда», «Список | Карта», *kursy wariantowe* (индексы `ᵃ`, `ᵇ` и легенда), до 4 недавних линий, шторка объявлений ZTM (*Komunikaty*) с кликабельными ссылками и линиями.
- **`LiveMapScreen` / `LiveMapViewModel` / `StopBoardBottomSheet`:** живая оффлайн-карта транспорта из GTFS-RT с фильтрами, умным поиском линии (точное совпадение в приоритете, префиксный fallback и ряд кликабельных чипов-подсказок), слоем объединённых остановок (1 кружок на одно название в радиусе 650 м) и живым виртуальным табло с 15-секундным автообновлением, 30-секундным отсечением ушедших рейсов, кнопкой обновления, фильтром по линиям, значком зоны и отображением задержек / опережения (`-X min (przed czasem)`).
- **`SettingsScreen` / `SettingsViewModel`:** двухуровневая структура (`AnimatedContent` + `BackHandler`): отдельный экран поездок, тарифов и фильтров доступен из «Опций», результатов и настроек. Другие подэкраны для уведомлений и смарт-часов, карты и геолокации, базы расписаний и данных, языка и оформления, информации о приложении.

---

## 3. Текущий статус (2026-12-23)
- **Расписание ZTM:** `scripts/ztm_source.py` проверяет каталог `https://www.ztm.poznan.pl/otwarte-dane/gtfsfiles/` и при необходимости ищет его в меню, разделе открытых данных и карте сайта ZTM. Загрузка ZIP разрешена по HTTPS только с `www.ztm.poznan.pl` и `ztm.poznan.pl`. Сборщик выбирает для каждой даты архив с наиболее поздним началом. При разрыве между периодами или сокращении срока покрытия относительно имён ZIP в предыдущем `feed_version` публикация блокируется. Повторные `trip_id` в RT-индексе различаются по календарным маскам.
- **Юнит-тесты:** **317/317 passed** (`.\gradlew.bat :app:testDebugUnitTest`).
- **Android Lint (2026-12-19):** 0 ошибок (`lintDebug`).
- **Python-сборщики (2026-12-19):** `python -m py_compile scripts/*.py` + `python scripts/build_gtfs_db.py --self-test` + `python scripts/build_osm_offline_data.py --self-test` + `python -m unittest discover -s scripts -p "test_*.py"` прошли.
- **Релизная сборка:** для версии `1.0.77.221226` (`versionCode = 78`) собран `app/build/outputs/apk/release/app-release.apk`, подпись v2 проверена через apksigner.
- **Google Play:** для того же релиза собран `app/build/outputs/bundle/release/PyrTransit-1.0.77.221226-v78.aab`. Подпись проверена через jarsigner, сертификат совпадает с AAB v74.
- **Предыдущий AAB:** для версии `1.0.73.221226` (`versionCode = 74`) собран `app/build/outputs/bundle/release/PyrTransit-1.0.73.221226-v74.aab` (`:app:bundleRelease`, R8, подпись проверена через jarsigner).

---

## 4. Обязательные правила кода и стандарты разработки

1. **Переиспользование утилит (без дублей):**
   - Для времени, геометрии, корутин и логирования использовать `core/`: `TransitTime`, `GeoMath`, `PolylineGeometry`, `SuspendCatching` (`suspendRunCatching`), `AppLog`.
   - Для JSON, файлов, хэшей, сети, HTTP и read-only SQLite использовать `data/common/`: `AppJson`, `AtomicFiles`, `Sha256Utils`, `NetworkUtils`, `HttpUtils`, `StreamingFileDownloader`, `ReadOnlySqliteHelper`.
   - В Python-скриптах общие утилиты (Haversine, SHA-256, gzip, дата Варшавы) брать из `scripts/common.py`.
2. **Корутины и обработка ошибок:**
   - Внутри `suspend`-функций и корутин использовать **только** `suspendRunCatching` (запрещено оборачивать suspend-вызовы в голый `runCatching`, который проглатывает `CancellationException`).
3. **Стиль, форматирование и комментарии:**
   - Соблюдать `.editorconfig` (UTF-8, `LF`, 4 пробела, `kotlin.code.style=official`, мягкий лимит строки 120 символов).
   - Комментарии и KDoc писать на **русском языке** с сохранением польских доменных терминов (`Strefa A`, `pętla`, `Komunikaty`). Не добавлять очевидные комментарии-пересказы кода — пояснять только неочевидные инварианты (*почему* сделано так).
4. **Именование и персистентные идентификаторы:**
   - Не использовать легаси-имена `OffDojade*` и `Jakdojade*` в новых классах, функциях, ID слоёв карты и комментариях.
   - **Не менять** персистентные идентификаторы, от которых зависит обратная совместимость данных и форматов: имя DataStore `offdojade_prefs`, ID канала уведомлений `offdojade_bg_sync`, сигнатуры кэша `ODRC`/`ODRB` и бинарные заголовки `PYRT`/`RFL1`/`PTWG`.
