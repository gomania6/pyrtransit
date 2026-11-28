# AGENT.md — PyrTransit (ZTM Poznań Offline-First Navigator)

Контекстный файл для продолжения работы над проектом в новом чате (`e:\dojade`).

## 1. Обзор проекта
**PyrTransit** — нативное Android-приложение на **Kotlin 2.0.21 + Jetpack Compose (Material 3)** — сверхбыстрый офлайн-навигатор общественного транспорта для Познани и агломерации (**ZTM Poznań**, зоны **A / B / C / D**) без рекламы и собственного бэкенд-сервера.

- **Репозиторий GitHub:** `https://github.com/gomania6/pyrtransit`
- **Package / Application ID:** `pl.poznan.pyrtransit` (отображаемое имя — **PyrTransit**)
- **SDK:** `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`
- **Сборка и среда (ВАЖНО):**
  - На машине по умолчанию стоит Java 25, но **Gradle 8.9 + AGP 8.7.3 требуют JDK 21**.
  - Всегда запускайте Gradle с:
    ```powershell
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.10"
    .\gradlew.bat testDebugUnitTest assembleRelease
    ```
  - Android SDK: `C:\Users\goman\AppData\Local\Android\Sdk` (в `local.properties`).
  - **Релизная подпись:** настроен постоянный PKCS12 keystore `pyrtransit-release.jks` + `keystore.properties` (оба в `.gitignore`, также поддерживаются env-переменные `KEYSTORE_PATH` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD` для CI).
  - **Оптимизация релизного APK:** R8 (`isMinifyEnabled = true`, `isShrinkResources = true`), 5 локалей (`ru, uk, pl, en, de`), ABI `arm64-v8a` + `armeabi-v7a` (~24 МБ).
  - **Стек:** Koin 4.0.0, Room 2.6.1 (KSP, **v4**), DataStore Preferences, OkHttp 4.12, Square Wire 5.1.0 (`gtfs-realtime.proto`), MapLibre Native Android 11.6.1 (`pmtiles://file://...`), WorkManager, Play Services Location.

---

## 2. Реализованная архитектура

### A. Конфигурация и тарифы (`config/`, `domain/tariff/`)
- `AppConfig.kt`:
  - Прямой GTFS ZTM Poznań + GTFS-RT (`trip_updates.pb`, `vehicle_positions.pb`).
  - GitHub Releases (`gomania6/pyrtransit`): `schedule-latest/version.json`, `schedule-latest/poznan_schedule.db.gz`, `map-v1/poznan.pmtiles`.
- `ZtmTariffConfig.kt` + `ZtmTicketCalculator.kt`:
  - Временные билеты ZTM (15 / 45 / 90 мин / 24 ч, Normalny и Ulgowy, буфер +5 мин и опоздания).
  - PEKA tPortmonetka с учётом правила продолжения тарифа при пересадке `≤ 20 мин` (`pekaStopGroups`).
  - Автоматическое скрытие цены на маршрутах с линиями **PKS** (`hasNonZtmPksLeg`).

### B. Сетевая безопасность TLS (`res/raw/ztm_certum_ca.pem`, `res/xml/network_security_config.xml`)
- Вшита цепочка УЦ **Certum** строго для `ztm.poznan.pl` (исправляет `CertPathValidatorException` на Android).

### C. Слой данных (`data/`) и GitHub Actions
- **Room v4 (`GtfsDatabase.kt`):** миграции `MIGRATION_1_2` + `MIGRATION_2_3` + `MIGRATION_3_4` (удалены 4 избыточных индекса `stop_times`/`shapes`/`transfers`, экономия ~75–85 МБ в БД), поля `isOnDemand`, identityHash `dc4426e9d6a7b832b5461a17d983f804` синхронизирован с `scripts/build_gtfs_db.py`.
- **Ускорение первой загрузки расписания и предсобранные графы RAPTOR:**
  - `scripts/build_gtfs_db.py`: `PRAGMA page_size = 8192`, без лишних индексов, обрезка неиспользуемых `shapes` + округление координат (5 знаков) + упрощение Дугласа–Пекера (`SHAPE_SIMPLIFY_METERS = 8.0`), 21-дневное скользящее окно для ж/д сервисов (`RAIL_WINDOW_DAYS = 21`).
  - **Предсобранный бинарный бандл графов (`raptor_graphs.bundle.gz`, формат `ODRB` v1):** `scripts/build_gtfs_db.py` заранее собирает и дедуплицирует бинарные графы `RaptorData` (`ODRC` v1) на ближайшие 7 дней прямо в GitHub Actions и публикует в релиз `schedule-latest` вместе с `poznan_schedule.db.gz` и `version.json`.
  - `PrebuiltDbDownloader.kt` + `RaptorDataCache.installPrebuiltBundle(...)`: после подмены БД распаковывает готовый бандл в `cacheDir` (патча `dbFingerprint` и `serviceDate` в заголовке), поэтому `TransitGraphRepository.reloadForToday(preferDiskCache = true)` поднимает граф за **~50–120 мс** вместо 4–6 сек сборки из SQLite.
  - `OnboardingViewModel.kt` + `OnboardingScreen.kt`: офлайн-карта `poznan.pmtiles` скачивается сразу **вместе с расписанием** (параллельно при первом запуске и при нажатии «Обновить расписание», если карта ещё не загружена).
  - `PrebuiltDbDownloader.kt`: буферизованная распаковка GZIP (буферы 256 КБ / 128 КБ); `TransitGraphRepository.kt`: прямое чтение `stop_times` через `SupportSQLiteDatabase` (`loadStopTimesForServicesFast`) и асинхронное сохранение кэша при fallback.
- **Пригородные электрички (Koleje Wielkopolskie + Polregio):** `scripts/build_gtfs_db.py` автоматически объединяет GTFS ZTM Poznań с региональными поездами (`https://mkuran.pl/gtfs/polish_trains.zip`, резерв `http://ws.kolejewlkp.pl:83/gtfs_kw.zip`, агентства `KW` и `PR` в bbox Познаньской агломерации, префикс `rail_`, радиус пересадок ZTM↔ж/д до 450 м).
- **Раздельный календарь ZTM и ж/д (`TransitGraphRepository.resolveActiveServicesForDate`):** активные `service_id` для ZTM и `rail_*` определяются независимо с отдельными фолбэками (включая глобальный поиск ближайшей даты в `calendar_dates` для ж/д через `GtfsDao.getDistinctRailCalendarDates`), чтобы электрички никогда не пропадали; в статических расписаниях ж/д линии группируются по направлениям (`headsign`), а не по общему `direction_id`.
- **Защита данных с поездами при обновлении:** удалён дубликат workflow `.github/workflows/main.yml` (оставлен один `update-ztm-schedule.yml` с `concurrency`-локом), `PrebuiltDbDownloader` проверяет `room_version <= GtfsDatabase.SCHEMA_VERSION`, `MainActivity` / `GtfsSyncWorker` / `OnboardingViewModel` не затирают существующую базу ZTM+ж/д через ZTM-only `GtfsImporter` при временном сбое GitHub; `DatabaseHolder` хранит стабильный `raptor_db_fingerprint.txt` после WAL-инициализации, а `RaptorDataCache.installPrebuiltBundle` распаковывает графы потоково (~3.5 МБ пик ОЗУ).
- **Бинарный дисковый кэш графа (`RaptorDataCache.kt`):** сохраняет собранный граф в `cacheDir/raptor_graph_v1_YYYYMMDD.bin`, `OffDojadeApp.onCreate` заранее прогревает сегодня и завтра (~50–120 мс).
- **GTFS-RT (`RealtimeRepository.kt`, `GtfsRtClient.kt`, `DepartureStatusResolver.kt`):** настраиваемый интервал опроса (`15/20/30/60 с` или выкл `0`), привязка цикла к `Lifecycle.State.STARTED` через `repeatOnLifecycle`, поддержка `ETag`/`If-None-Match`, `Last-Modified`/`If-Modified-Since` (`304 Not Modified` без повторного парсинга Protobuf) и `Accept-Encoding: gzip`, точечный поиск `StopTimeUpdate` по `stop_id`/`stop_sequence`, сброс `lastUpdatedTimestamp` при каждом новом пакете, расчёт от `predictedDepartureTime` и Spatial/Sequence Lock (блокировка ложного «Отъехал» по GPS до 7 мин при погрешности 35 м).
- **Офлайн-данные OSM (`scripts/build_osm_offline_data.py` + `.github/workflows/build-poznan-map.yml`):** из Wielkopolskie PBF в границах Познани и агломерации (Коморники, Любонь, Сважендз и др.) собирает и публикует в релиз `map-v1`:
  - `map_version.json` (`map_version`, `build_date`, SHA-256 контрольные суммы `poznan.pmtiles`, `pedestrian_graph.bin.gz` и `poznan_addresses.db.gz`);
  - `pedestrian_graph.bin.gz` (формат `PTWG` v1: CSR-граф тротуаров/дорожек/переходов с упрощением 3.5 м и пространственным индексом ячеек для офлайн A* < 5 мс);
  - `poznan_addresses.db.gz` (SQLite **FTS5** по улицам, домам `addr:street`/`addr:place`+`addr:housenumber` и ключевым POI с нормализацией польских диакритиков и B-tree индексом `(lat, lon)` для офлайн обратного геокодинга).
- **Автообновление строго по Wi-Fi (`GtfsSyncWorker.kt`, `MapDownloader.kt`, `MainActivity.kt`):** единый `PeriodicWorkRequest` (`NetworkType.UNMETERED` + `setRequiresBatteryNotLow(true)`) и фоновая проверка при старте на нелимитированном Wi-Fi автоматически обновляют и базу расписаний GTFS, и офлайн-карту `.pmtiles` / OSM-паки с проверкой SHA-256 и атомарной заменой файлов.
- **Единый пеший маршрутизатор и офлайн-геокодер (`data/location/`):**
  - `PedestrianGraph.kt` + `PedestrianRouter.kt` — единый источник истины для RAPTOR, `RouteResultsViewModel` и `RouteDetailsViewModel` (офлайн A* по `pedestrian_graph.bin` -> общий кэш -> резерв OSRM/1.25×, ~4.5 км/ч = 75 м/мин = 1.25 м/с), полностью устраняет расхождение времени ходьбы между списком маршрутов и экраном деталей и строит реальные пунктирные полилинии по тротуарам и переходам; предрасчёт footpaths в радиусе 350 м выполняется в `scripts/build_gtfs_db.py` (`--pedestrian-graph`).
  - `OfflineAddressDatabase.kt` + `ReverseGeocoder.kt` + `AddressSearchProvider.kt` — мгновенный офлайн-поиск по улицам/домам/POI через SQLite FTS5 (с откатом на индексированный `LIKE` на старых ROM) и офлайн обратный геокодинг при выборе точки на карте (`MapLocationPickerDialog`: `ul. Fabianowska 144, Komorniki` / ближайшая улица / остановка).
- **Уведомления и сопровождение (`data/notifications/`):**
  - `OffDojadeNotifications.kt` — тихое фоновое уведомление обновления расписания в `GtfsSyncWorker` (только когда приложение не на переднем плане).
  - `TripNotificationManager.kt` + `TripTrackingService.kt` — Foreground-сервис (`location|dataSync`) с двумя каналами (`IMPORTANCE_LOW` активная поездка с кнопкой «Завершить» + `IMPORTANCE_HIGH` однократный Heads-Up сигнал перед выходом/пересадкой с двойной вибрацией `0,300,150,300`), совместимостью со смарт-часами (`CATEGORY_NAVIGATION`, `VISIBILITY_PUBLIC`, `setLocalOnly` из настроек, без `RemoteViews`), адаптивным GPS (`> 1.5 км` `PRIORITY_BALANCED_POWER_ACCURACY` раз в 13 с / `<= 1.5 км` `PRIORITY_HIGH_ACCURACY` раз в 4 с) и монохромной векторной иконкой `ic_stat_pyrtransit.xml`.

### D. Движок маршрутизации RAPTOR (`domain/routing/RaptorEngine.kt`)
- Плоские примитивные массивы (`RaptorData` + `FlatLabelArena` без объектных аллокаций в раундах), кэширование активных `trip_id` на текущие календарные сутки, трёхкритериальная Парето-оптимальность `(время прибытия + пересадки + суммарное время пешком)` на каждой остановке и 45-минутное окно Range-RAPTOR `[T, T + 45 мин]` для поиска полной сетки стыковок через пересадочные узлы.
- Режимы:
  - **Быстрый (`FASTEST`):** минимальное прибытие, пересадки пешком до 300 м.
  - **Лучший (`BEST`):** пересадки `3–20 мин` (для трамвай → трамвай на одной остановке в городе разрешены `2 мин`), разрешены 2 пересадки вида «автобус → трамвай → трамвай» при въезде в город (`isBusIntoCityTramToTram`).
  - **Удобный (`CONVENIENT`):** минимум пересадок и пеших переходов; при выбранной остановке отправления не заставляет идти пешком на соседнюю.
- Оптимизация пересадок: штраф `+6–8 мин` за пересадку (`420 с` в `BEST`, `360 с` в `FASTEST`), безопасный буфер `≥ 3 мин` (и `ходьба + 60 с` при переходе между остановками, если выключены «Рискованные пересадки»), пенализация и отсев «микро-подскоков» (1–2 остановки `< 5 мин`), подавление 3-пересадочных цепочек при наличии адекватного маршрута с 0–2 пересадками в пределах `+15 мин`.
- Исправлены: обрезка коротких перегонов в раунде 0 (`isTargetStop`), скачок утренних рейсов на ночные (`MAX_MODAL_ALT_DELAY_SEC = 90 мин`), недобор маршрутов после Парето-фильтрации (изначально показывается **8 маршрутов**), сохранение списка при просмотре деталей и сброс кэша при повторном поиске, запрет абсурдных поездок (переезд между платформами одного узла `stopGroupIds`, пешая часть ≥ прямой дистанции, отсутствие приближения к цели `isAbsurdJourney`), обход `CONVENIENT` через footpaths в раунде 0.

### E. UI (`ui/`) — 5 языков (`PL / EN / RU / UK / DE` в `AppStrings.kt`) + режим «Системный (по умолчанию)»
- **Язык интерфейса (`AppLanguage.SYSTEM`):** выбран по умолчанию при первом запуске и первым пунктом в «Язык и оформление»; динамически считывает системную локаль Android (`LocalConfiguration.current` -> `PL / RU / UK / EN / DE`, фолбэк на `PL` для неподдерживаемых языков) и перестраивает UI при смене языка смартфона; при ручном выборе конкретного языка он жёстко фиксируется.
- **Иконки:** адаптивная иконка лаунчера из `E:\dojade\icon\pyricon.png` (`#0D3D27`) и внутренний логотип `drawable-nodpi/ic_pyrtransit_logo.png` из `pyriconnogreen.png`.
- **`HomeScreen`:** поиск остановок/адресов, выбор точки/остановки на оффлайн-карте (`MapLocationPickerDialog` с «примагничиванием» прицела к остановкам в радиусе 20 м через `ReverseGeocoder.findNearestStopWithin`, тактильным откликом `HapticFeedbackType.TextHandleMove`, подсветкой нижней карточки, иконкой транспорта, зоной и линиями), 3-барабанный выбор даты и времени в стиле Jakdojade (`ModalBottomSheet` с `rememberSnapFlingBehavior`), быстрые карточки и история.
- **`RouteResultsScreen`:** 8 маршрутов по умолчанию, свайпы вверх/вниз без кругового спиннера, разделители дней с учётом выбранной локали, закрываемая плашка оффлайн-режима, компактные карточки с высококонтрастными бейджами времени, статус `Отъезжает` и отображение `<1 мин` вместо `0 мин`, пульсирующая анимация и живые значки (зелёный/красный).
- **`RouteDetailsScreen`:** адаптивная контрастная палитра сегментов (`#34D399`/`#FBBF24`/`#38BDF8` в тёмной теме, `#15803D`/`#D97706`/`#0284C7` в светлой), точная нарезка геометрии маршрута в `ShapeSlicer` (проекция на сегменты со вставкой точек разреза и монотонным двунаправленным сопоставлением всех остановок: 100% сплошной активный участок от посадки до высадки поверх полупрозрачных хвостов `alpha = 0.35`), оффлайн-карта `OfflineMapStyleHelper` с лимитом FPS (`LocalMapMaxFps`: 30/60 FPS), строго 1 точный трамвай/автобус на сегмент, автообновление живых задержек при входе, статус `Отъезжает` + `<1 мин`, предупреждение о короткой пересадке и кнопка динамического сопровождения в TopAppBar.
- **`TimetablesScreen`:** статичные расписания линий с вкладками **«Трамваи | Автобусы | Поезда»**, переключателем **«Список | Карта»** (`TimetableStopsMapView`), компактным рядом быстрых чипов **до 4 недавних линий** (`PreferencesRepository.recentTimetableLines`) и кнопкой-плашкой объявлений **ZTM (*Komunikaty*)** в шапке со счётчиком, нижней шторкой (`ZtmAlertsBottomSheet`), кликабельными ссылками (`https://...` и `<a href="...">` через `LocalUriHandler`) и кликабельными плашками затронутых линий для мгновенного перехода к расписанию линии.
- **`LiveMapScreen` (вкладка «Карта» в нижней панели):** живая оффлайн-карта со всеми активными трамваями и автобусами из GTFS-RT, фильтром по виду транспорта и поиском по номеру линии; при нажатии на транспорт рисуется полупрозрачная линия маршрута с остановками и всплывает карточка с направлением (`→ headsign`), текущей/следующей остановкой и задержкой.
- **`HomeScreen` / `RecentPlaceRanker`:**
  - Главный экран в режиме покоя: поля «Откуда» / «Куда», «Быстрые маршруты» и история поездок (объявления ZTM перенесены в `TimetablesScreen`, без блока «Частые места» на главном экране).
  - Режим поиска: чистый плоский список с тонкими разделителями с первой позиции, иконка выбора на карте (`Icons.Outlined.Map`) справа внутри активного поля ввода, автоматический перевод фокуса с «Откуда» на «Куда» при пустом пункте назначения, хронологические `RecentPlaces` до 2 символов, приоритет популярных совпадений при вводе `>= 2` букв, зона и номера линий для остановок (`Зона A • линии: 703, 707`), иконка узла/вида транспорта и стрелка автоподстановки (`↖`) для адресов.
- **`RouteResultsScreen`:** быстрый реверс маршрута (`⇅` `SwapVert`) прямо в шапке «Откуда → Куда» без возврата на главный экран — корректно меняет местами остановки, точные адреса и исходную GPS-точку (с офлайн-геокодированием через `ReverseGeocoder`) и сразу перезапускает RAPTOR.
- **Прогнозирование и предупреждения о пробках (`CorridorTrafficAnalyzer` + `RushHourTrafficProfile` + `JourneyTrafficEvaluator`):** без сторонних API — анализ живых заторов по медианной задержке попутных автобусов из `GTFS-RT TripUpdate` (`>= 4 мин`), офлайн-профиль утренних (`06:45–09:15`) и вечерних (`15:00–17:45`) часов пик Пн–Пт для пригородных и магистральных автобусных коридоров без выделенных полос (без влияния на трамваи), тумблер в настройках поездок, короткий янтарный бейдж `⚠ Пробки` в `RouteResultsScreen`, плашка `⚠ Возможны пробки на участке` в `RouteDetailsScreen` и предупреждение о высоком риске опоздания на стыковочный рейс при запасе `< 6 мин`. 4-й сегмент маршрута — фиолетовый (`#C084FC` с тёмными глифами в тёмной теме / `#7E22CE` с белыми глифами в светлой).
- **`SettingsScreen`:** двухуровневая группировка (`AnimatedContent` + `BackHandler`): на верхнем уровне — только **Настройки поездок и маршрутов** (тариф/льгота PEKA, приоритет маршрута и пересадок, учёт утренних/вечерних пробок, скорость и радиус пеших подходов, фильтры транспорта/линий/зон), а ниже — компактные карточки-переходы на подэкраны **«Уведомления и смарт-часы»**, **«Карта и геолокация»** (лимит 30/60 FPS, точность GPS, интервал GTFS-RT, ориентиры), **«База расписаний и данные»** (дата/версия GTFS, автообновление, проверка обновлений, пересборка кэша), **«Язык и оформление»** и **«О приложении»** (версия, лицензии ZTM Poznań и OpenStreetMap, нейтральный дисклеймер).

---

## 3. Текущий статус
- Юнит-тесты: **62/62 passed** (`testDebugUnitTest`, включая `AppImprovementsTest`, `TrafficAnalyzerTest`, `RecentPlaceRankerTest`, `PedestrianAndTransferOptimizationTest`, `ShapeSlicerTest`, `DepartureStatusAndParetoTest` и `RaptorDataCacheBundleTest`) + локальный самотест `scripts/build_osm_offline_data.py --self-test` + `py_compile` обоих Python-сборщиков.
- Релизная сборка: подписанный `app/build/outputs/apk/release/app-release.apk` (`BUILD SUCCESSFUL`, `lintVitalRelease` + R8).
