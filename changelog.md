# Changelog — PyrTransit

История изменений, версий и сборок приложения **PyrTransit** (`com.gomania.pyrtransit`).

> **Правило для ИИ-ассистентов:**
> После каждого значимого изменения кода или сборки:
> 1. Добавляйте новую запись вверху списка с указанием **версии (`versionName` / `versionCode`)**, **даты (`YYYY-MM-DD`)** и краткого перечня изменений (причина, изменённые компоненты, тесты/сборка).
> 2. Обновляйте `versionCode` и `versionName` в `app/build.gradle.kts` (формат `MAJOR.MINOR.PATCH.DDMMYY` или по указанию пользователя) и синхронизируйте их в `AGENT.md`.

---

## [1.0.40.181226] (`versionCode = 41`) — 2026-12-18

### Доработка таймлайна, плавность раскрытия остановок и единый стиль свёрнутой панели
- **Экран деталей маршрута (`RouteDetailsScreen.kt`):**
  - В пересадках между сегментами транспорта линии таймлайна доведены сплошным цветом предыдущего сегмента сверху до кружка пересадки и цветом следующего сегмента от кружка вниз без разрывов.
  - Исправлена анимация раскрытия/сворачивания промежуточных остановок: `IntrinsicSize.Min` заменён на кастомный `TimelineTwoColumnRow` (`Layout`), синхронно подстраивающий высоту левой линии под анимированную высоту карточки без рывков.
  - Убраны цветные точки перед номерами промежуточных остановок внутри раскрытой карточки.
  - Свёрнутая боковая полоса `CollapsedTimelineRail` приведена к стилю открытой панели: сохранены все метки времени посадки/высадки в капсулах цвета сегмента, добавлены непрерывные цветные линии и согласованы иконки пересадок.
- **Сборка:** собраны подписанные `app-release.apk` (`:app:assembleRelease`) и `app-release.aab` (`:app:bundleRelease`).

---

## [1.0.39.181226] (`versionCode = 40`) — 2026-12-18

### Карточный дизайн таймлайна в деталях маршрута
- **Экран деталей маршрута (`RouteDetailsScreen.kt` — `ExpandedTimelinePanel`, `JakdojadeWalkOrWaitRow`, `JakdojadeTransitLegBlock`, `TimelineCardContainer`, `TimelineTimeCapsule`):**
  - Пешие участки, пересадки и сегменты транспорта переведены на единый карточный стиль с тёмной/адаптивной подложкой и тонкой рамкой.
  - Капсулы времени посадки и финальной высадки выполнены в форме пилюль (`RoundedCornerShape(50)`) с акцентной обводкой цвета сегмента; статус отправления («Отправление по расписанию» / задержка) оформлен в виде компактной цветной плашки.
  - В шапке транзитной карточки используется залитый бейдж линии с иконкой транспорта внутри (`[🚌 701] → Направление`) и акцентная длительность справа; внутри карточки сохранены значки оснащения борта (`VehicleCompactEquipmentRow`: кондиционер, низкий пол, билетомат и др.), предупреждения о пробках, интервал, альтернативные линии в рамках и плавно раскрывающийся список промежуточных остановок.
  - Карточки пересадок отображают название остановки пересадки, временной интервал (`HH:mm - HH:mm`), длительность ожидания/пешего перехода и предупреждения о коротких/рискованных пересадках.
  - В строке финальной высадки добавлен правый бейдж тарифной зоны (`Зона A` и др.); верхняя панель (`TopAppBar` + `JourneyHeaderSummary`) и карточка билетов (`TicketRecommendationCard`) полностью сохранены.
- **Локализация (`RouteDetailsTimelineStrings.kt`):**
  - Добавлены строки для карточек пешего перехода, пересадок, интервалов и склонения количества остановок на всех 5 языках (`RU / UK / PL / EN / DE`).
- **Тесты и сборка:** `:app:testDebugUnitTest` PASSED, собран подписанный `app-release.apk` (`:app:assembleRelease`).

---

## [1.0.38.171226] (`versionCode = 39`) — 2026-12-17

### Обновлённый дизайн карточек результатов поиска
- **Карточка маршрута (`RouteResultsScreen.kt` — `MinimalJourneyCard`, `MinimalLineChip`):**
  - Иконка транспорта (автобус / трамвай / поезд) перенесена внутрь компактной скруглённой пилюли номера линии (при `> 2` линиях иконки скрываются, а пилюли всегда остаются в один ряд без переноса).
  - В центральной строке убраны рамки/плашки вокруг времени (`CompactTimeBadge`) — теперь отображается чистая однострочная шкала `отправление · длительность · прибытие` с зелёным отправлением и янтарным прибытием (при пешем подходе/задержках — компактный формат `🚶 16м · 04:40 · 55м · 05:35`).
  - Сокращена подпись ж/д билетов (`railTicketBadgeShort` -> `KW / PR` в `AppStrings.kt`) и выровнена высота карточек с бейджем `⚠ Пробки` и без него (`heightIn(min = 52.dp)`).
  - Укрупнена типографика левой колонки (статус + крупное время / обратный отсчёт) и правой колонки (общая длительность + жирная зелёная цена), увеличены внутренние отступы карточки (`16×14 dp`) и скругление (`18 dp`).
- **Тесты и сборка:** `:app:testDebugUnitTest` PASSED, собраны подписанные `app-release.apk` (`:app:assembleRelease`) и `app-release.aab` (`:app:bundleRelease`).

---

## [1.0.37.171226] (`versionCode = 38`) — 2026-12-17

### Блокировка перевозчиков, улучшенный UX GPS-поиска и исправления Сважендза (SPK)
- **UX поиска по GPS и выбора точки (`HomeScreen.kt`, `HomeViewModel.kt`, `CarrierFilterStrings.kt`):**
  - Поле «Откуда» по умолчанию пустое с коротким placeholder (`«Откуда...»` / `«Куда...»` на 5 языках `PL / EN / RU / UK / DE`).
  - Иконки геолокации и карты убраны изнутри текстовых полей; пункт «Выбрать на карте» перенесён в список под поиском сразу ниже пункта «Моё местоположение (GPS)».
  - Убран активный запрос `getStrictCurrentLocation()` при открытии главного экрана (`refreshDashboard()` использует только кэш `getLastKnownLocationSync()`): обращение к GPS происходит строго по действию пользователя.
- **Блокировка перевозчиков на этапе роутинга (`AppSettings.kt`, `RaptorSchedule.kt`, `MmapRaptorSchedule.kt`, `RaptorData.kt`, `TransitGraphBuilder.kt`, `RaptorEngine.kt`, `PreferencesRepository.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`):**
  - Добавлены 6 компактных групп перевозчиков (`CarrierGroup`: **ZTM / MPK**, **Поезда KW**, **Поезда Polregio**, **Swarzędz (SPK)**, **PKS Poznań**, **Пригородные ZTM**) с маппингом реальных `agency_id` и обратной совместимостью со старыми базами.
  - Фильтрация по `excludedAgencies` выполняется непосредственно в `RaptorEngine` (`prepareMasks` и все проверки линий), чтобы роутер находил альтернативные маршруты, а не скрывал готовые; список сохраняется в `DataStore Preferences` и отображается индикатором активных фильтров на кнопке «Опции».
- **Исправления Сважендза (SPK) и сборщика GTFS (`scripts/build_gtfs_db.py`):**
  - Удалены неработающие внешние URL `SKA_GTFS_URLS`; статистика `ska_stops_count` / `ska_routes_count` / `ska_trips_count` в `version.json` теперь учитывает все 18 линий SPK Swarzędz (`agency_id = "11"`), входящих в официальный GTFS ZTM Poznań.
  - В `routes_ui.agency` сохраняются реальные `agency_id` операторов ZTM вместо захардкоженного `"ZTM"`.
  - Флаги остановок по требованию (`pickup_type = 3` / `drop_off_type = 3`) из `stop_times.txt` записываются в существующий бит `1 << 4` поля `stop_flags` в `raptor_engine.bin` без нарушения обратной совместимости формата `PYRT` v1.
- **Тесты и сборка:** **272/272** unit-тестов (`:app:testDebugUnitTest`, добавлен `CarrierFilterAndGpsUxTest.kt`), `build_gtfs_db.py --self-test` PASSED, подписанные `app-release.apk` (`:app:assembleRelease`) и `app-release.aab` (`:app:bundleRelease`).

---

## [1.0.36.171226] (`versionCode = 37`) — 2026-12-17

### Обновление кода версии для релиза в Google Play
- Повышены `versionCode = 37` и `versionName = "1.0.36.171226"` в `app/build.gradle.kts` (`com.gomania.pyrtransit`, `targetSdk = 36`) и пересобран подписанный `app-release.aab`.

---

## [1.0.35.171226] (`versionCode = 36`) — 2026-12-17

### Обновление до Android 16 (API 36) для Google Play
- **Обновление SDK (`app/build.gradle.kts`, `gradle.properties`):**
  - Подняты `compileSdk = 36` и `targetSdk = 36` (Android 16) для соответствия требованиям Google Play.
  - В `gradle.properties` добавлен `android.suppressUnsupportedCompileSdk=36` для совместимости с AGP 8.7.3.

---

## [1.0.34.171226] (`versionCode = 35`) — 2026-12-17

### Подготовка к публикации в Google Play: пакет `com.gomania.pyrtransit` и политика конфиденциальности
- **Смена `applicationId` на `com.gomania.pyrtransit` (`app/build.gradle.kts`):**
  - Обновлён идентификатор пакета приложения для публикации в Google Play (`applicationId = "com.gomania.pyrtransit"`, при сохранении внутреннего Kotlin `namespace = "pl.poznan.pyrtransit"`).
- **Политика конфиденциальности на сайте и в приложении (`docs/privacy.html`, `docs/privacy-i18n.js`, `docs/index.html`, `docs/style.css`, `AppConfig.kt`, `AppStrings.kt`, `SettingsScreen.kt`):**
  - Создана страница политики конфиденциальности на 5 языках (`PL / EN / RU / UK / DE`) по стандартам Google Play и GDPR / RODO с ссылкой из футера сайта.
  - В подэкран «О приложении» (`SettingsScreen.kt`) добавлена кликабельная карточка «Политика конфиденциальности» с переходом на `https://gomania6.github.io/pyrtransit/privacy.html`.

---

## [1.0.33.161226] (`versionCode = 34`) — 2026-12-16

### Исправление проверки GPS и стабильный офлайн-захват спутников (GNSS)
- **Устранение ложного запроса «Включить GPS» при включённой геолокации (`LocationProvider.kt`, `HomeScreen.kt`, `RouteResultsScreen.kt`):**
  - В `LocationProvider.checkGpsReadiness()` системная проверка `isLocationEnabled()` (с резервной проверкой `GPS_PROVIDER` / `NETWORK_PROVIDER`) выполняется до `SettingsClient.checkLocationSettings(...)`: при включённом GPS больше не возникает ложный `ResolvableApiException` из-за отключённой «Точности геолокации Google» или отсутствия интернета.
  - В `HomeScreen.launchQuickRouteWithGps` убрана подмена `GpsReadiness.Ready -> GpsReadiness.Disabled` при таймауте поиска координат; в диалоге и на `RouteResultsScreen` при `GPS_UNAVAILABLE` теперь показывается кнопка «Повторить» вместо «Включить GPS».
- **Надёжное определение местоположения без интернета (`LocationProvider.kt`, `TripTrackingService.kt`):**
  - В `requestFreshLocation()` добавлен параллельный опрос Google `FusedLocationProviderClient` (`CurrentLocationRequest` + активный одноразовый `requestLocationUpdates` для пробуждения GPS при холодном старте) и нативного `LocationManager` (`GPS_PROVIDER`, `FUSED_PROVIDER` на Android 12+, `NETWORK_PROVIDER`); первый валидный fix отменяет остальные запросы.
  - На `RouteResultsScreen` добавлен автоповтор поиска по `ON_RESUME` после возврата из системных настроек геолокации.
  - При выключенном интернете автоматически включается `PRIORITY_HIGH_ACCURACY` (вместо `BALANCED_POWER_ACCURACY`, который не запускает GPS-чип) и увеличен таймаут захвата спутников до `12 с` (`OFFLINE_GPS_TIMEOUT_MS = 12_000L`; `6 с` для холодного старта без кэша в онлайне).
  - В `getBestLastKnownLocation()` добавлен опрос последних координат из `LocationManager` (`GPS_PROVIDER`, `FUSED_PROVIDER`, `NETWORK_PROVIDER`, `PASSIVE_PROVIDER`), а в `observeLocationUpdates()` и `TripTrackingService.syncGpsWithState()` — резервный слушатель аппаратного `GPS_PROVIDER` для офлайн-навигации.
- **Тесты и сборка:** **268/268** unit-тестов (`:app:testDebugUnitTest`, добавлен `LocationProviderPolicyTest.kt`), подписанные `app-release.apk` (`:app:assembleRelease`) и `app-release.aab` (`:app:bundleRelease`).

---

## [1.0.32.151226] (`versionCode = 33`) — 2026-12-15

### Сквозной аудит и стабилизация live-обновлений GTFS-RT в онлайне
- **Стабильность GTFS-RT при сетевых сбоях и конкурентном опросе (`RealtimeRepository.kt`):**
  - Добавлена single-flight блокировка `refreshMutex` в `refreshOnce()` — исключены гонки между `MainActivity.pollLoop` и локальными обновлениями экранов.
  - Заменены `clear() + putAll()` на атомарное обновление (`putAll` + удаление устаревших ключей), чтобы UI никогда не читал пустую карту задержек во время парсинга пакета.
  - Разовая ошибка сети при свежем последнем пакете (`<= 90 с`) больше не вызывает `clearStaleDelays()` и не сбрасывает статус в `Offline`.
- **Отсутствие вспышек Offline при переключении экранов (`RouteResultsViewModel.kt`, `RouteDetailsViewModel.kt`, `LiveMapViewModel.kt`, `HomeViewModel.kt`):**
  - Горячие `StateFlow` (`status`, `vehicles`, `lastUpdatedTimestamp`) проброшены напрямую без `.stateIn(..., Offline / 0L / emptyList())`, а `liveTripDelays` инициализируется актуальным снимком.
- **Устойчивый Spatial Lock и мёртвая зона GPS-шума (`DepartureStatusResolver.kt`):**
  - Для серверного `LiveVehicle.timestampEpochSec` (который у ZTM Poznań часто отстаёт на 30–120 с) введён отдельный порог `MAX_VEHICLE_TELEMETRY_AGE_MS = 3 мин`, без ложного мигания Spatial Lock в онлайне.
  - Добавлена мёртвая зона `DELAY_NOISE_DEADBAND_SEC = 60 с` для мелких колебаний задержки (`-2 с` больше не перескакивает `10:08 ↔ 10:07`).
- **Оптимизация рекомпозиций карты и списка (`LiveMapScreen.kt`, `RouteResultsScreen.kt`, `RouteDetailsScreen.kt`):**
  - Убран 15-секундный тикер `mapNowMs` в `LiveMapScreen` (таймер спит до границы 4 мин и обновляет `Boolean` только при реальной смене состояния), мемоизированы списки маркеров и убран `liveNowMs` из ключей `displayedJourneys`.
- **Тесты и сборка:** **264/264** unit-тестов (`:app:testDebugUnitTest`), подписанный `app-release.apk` (`:app:assembleRelease`).

---

## [1.0.31.151226] (`versionCode = 32`) — 2026-12-15

### Онлайн-only Spatial Lock с предохранителями и скрытие устаревших маркеров на офлайн-карте
- **Онлайн Spatial Lock (`RouteResultsScreen.kt`, `RouteDetailsScreen.kt`, `DepartureStatusResolver.kt`):**
  - Восстановлена передача сопоставленного `LiveVehicle` в `DepartureStatusResolver.resolve(...)` исключительно при `isRealtimeFresh == true`; в офлайне и при устаревшем RT (> 90 с) `matchedVehicle` принудительно `null` и игнорируется.
  - Введён жёсткий лимит удержания `MAX_SPATIAL_LOCK_HOLD_SEC = 360` (6 мин после эффективного времени отправления) и проверка свежести `LiveVehicle.timestampEpochSec <= 90 с`, после чего рейс гарантированно переходит в `Departed`.
- **Офлайн-карта (`RealtimeRepository.kt`, `RouteDetailsScreen.kt`, `LiveMapScreen.kt`):**
  - Добавлен `RealtimeRepository.shouldShowMapVehicles(...)` с порогом `OFFLINE_MAP_VEHICLE_HIDE_TIMEOUT_MS = 4 мин`: в офлайне маркеры транспорта автоматически скрываются через 4 минуты после последнего обновления.
- **Тесты и сборка:** **264/264** unit-тестов (`:app:testDebugUnitTest`, расширен `TransferRetentionAndTimeRoundingTest.kt`), подписанный `app-release.apk` (`:app:assembleRelease`).

---

## [1.0.30.151226] (`versionCode = 31`) — 2026-12-15

### Жёсткий offline-fallback GTFS-RT, автоперенос ушедших рейсов и единая длительность маршрута
- **Офлайн и устаревший GTFS-RT (`RealtimeRepository.kt`, `DepartureStatusResolver.kt`, `RouteResultsViewModel.kt`, `RouteResultsScreen.kt`, `RouteDetailsScreen.kt`):**
  - Добавлена проверка свежести RT (`RealtimeRepository.isRealtimeFresh`, порог `REALTIME_STALE_TIMEOUT_MS = 90 с`) и принудительная очистка устаревших задержек (`clearStaleDelays`) при переходе в `Offline` / устаревании пакета.
  - В `DepartureStatusResolver.resolve` при `isRealtimeActive = false` принудительно сбрасываются `delay = 0`, `hasRealtimeSignal = false` (выключается зелёная иконка `((•))`) и статус вычисляется строго по статическому расписанию относительно системных часов.
  - Статус отправления в списке маршрутов и шапке деталей развязан от замороженной позиции маркера `VehiclePosition` на карте (при этом последняя точка транспорта остаётся на офлайн-карте); устаревшие маркеры (> 90 с) больше не блокируют переход в `Departed`.
  - В режиме «Сейчас» на `RouteResultsScreen` рейсы, ушедшие более 59 с назад, автоматически скрываются из актуального списка (переносятся в `Pokaż wcześniejsze (już odjechały)`) по системному таймеру без зажимания отрицательной разницы в `<1 min`.
- **Единая длительность маршрута (`JourneyModels.kt`, `RouteResultsScreen.kt`, `RouteDetailsScreen.kt`, `LiveNavigationScreen.kt`):**
  - Введены канонические свойства `TransitJourney.displayedInitialWalkMinutes`, `displayedTransitSpanMinutes` и `displayedTotalDurationMinutes`, подключённые во всех карточках, шапке деталей и навигации — исключены расхождения на ±1 мин (`1h 1m` vs `1 h 2 min`, `1 h 14 min` vs `1 h 15 min`).
- **Тесты и сборка:** **264/264** unit-тестов (`:app:testDebugUnitTest`), подписанный `app-release.apk` (`:app:assembleRelease`).

---

## [1.0.29.151226] (`versionCode = 30`) — 2026-12-15

### Сохранение трамвайных пересадок рядом с прямым автобусом и единое округление времени
- **Маршрутизация и фильтрация пересадок (`RaptorEngine.kt`, `GeneralizedCostRanker.kt`):**
  - В `applyDirectRoutePreferenceRaw` и `GeneralizedCostRanker.applyDirectRoutePreference` убрано симметричное окно `abs(candDep - directDep) <= 10 мин`, из-за которого ушедший раньше прямой автобус (`182` раз в 15 мин) вырезал все последующие трамвайные маршруты с 1 пересадкой (`5 → 11`, `14 → 11`); теперь прямой рейс может конкурировать с пересадочным только если отправляется одновременно или позже (`directDep >= candDep`).
  - Для чисто трамвайных маршрутов с 1 пересадкой против прямого автобуса снижен порог обязательного выигрыша по прибытию до `60 с`, чтобы более ранние трамвайные связки (`17 → 11`) не отсекались прямым автобусом.
  - В `collectRangeDepartureProbes` введена трёхзонная стратифицированная выборка (плотное покрытие первых 30 мин — ~45% квоты проб, шаг 2–3 мин), чтобы пересадочные волны сразу после прямого автобуса не пропускались при пробировании.
- **Единое округление задержек, обратного отсчёта и длительности (`DepartureStatusResolver.kt`, `TransitComponents.kt`, `JourneyModels.kt`, `RouteResultsScreen.kt`, `RouteDetailsScreen.kt`, `StopBoardBottomSheet.kt`, `LiveMapScreen.kt`, `LiveNavigationScreen.kt`):**
  - Во всех экранах с отображением расписания и фактического времени (`RouteDetailsScreen`, `StopBoardBottomSheet`, `LiveNavigationScreen`) бейдж задержки/опережения переведён на `TimeFormatUtils.displayedDelayMinutes(scheduled, effective)`, а при отсутствии расписания (`formatDelayBadge`, поп-апы на карте) — на `TimeFormatUtils.roundDelayMinutes` (`Math.round`), что исключает расхождение `10:08 → 10:06` с подписью `-1 min`.
  - Обратный отсчёт `Za X min` переведён на `DepartureStatusResolver.clockAlignedMinutesUntil` / `clockAlignedMinutesUntilMillis` (`floorDiv(departure, 60) - floorDiv(now, 60)` с порогом `< 30 с → < 1 мин`), чтобы в `07:01` рейс на `07:07` стабильно показывал `6 min`.
  - `TransitJourney.totalDurationMinutes` приведён к half-up округлению `((totalDurationSeconds + 30) / 60).coerceAtLeast(1)`, синхронному с округлением сегментов в деталях маршрута (`5 min + 14 min = 19 min` вместо `20 min`).
- **Тесты и сборка:** **262/262** unit-тестов (`:app:testDebugUnitTest`, добавлен `TransferRetentionAndTimeRoundingTest.kt`), подписанный `app-release.apk` (`:app:assembleRelease`).

---

## [1.0.28.141226] (`versionCode = 29`) — 2026-12-14

### Редизайн шторки выбора даты и времени (`PlannedTimePickerBottomSheet`)
- **Новый компонент (`PlannedTimePickerBottomSheet.kt`, `TimePickerStrings.kt`, `HomeScreen.kt`):**
  - Верхняя панель в тёмно-изумрудной палитре (`#0C1813`) с сегментированным переключателем `Odjazd` / `Przyjazd` (иконка `Icons.Rounded.DepartureBoard`, активный изумрудно-зелёный таб `#1E7E4C`) и кнопкой `Resetuj` (`#12D865`), сбрасывающей запрос в `isNow = true` с плавным снаппингом всех 3 барабанов на текущие дату и время.
  - Трёхколоночный барабан (`Dzień | Godzina | Minuta`) с локализованными заголовками (5 языков), 5 видимыми строками с затуханием, единой скруглённой рамкой выделения, разделителем `:` между часами и минутами и `rememberSnapFlingBehavior`.
  - Широкая кнопка `Zapisz` (`#12D865`) с тёмным жирным текстом и текстовая кнопка `Anuluj` по центру.
- **Тесты и сборка:** **258/258** unit-тестов (`:app:testDebugUnitTest`), подписанный `app-release.apk` (`:app:assembleRelease`).

---

## [1.0.27.141226] (`versionCode = 28`) — 2026-12-14

### Исправления маршрутизации, UI ранних отправлений и расширенная диагностика поиска
- **Симметричное авторасширение редкого финиша (`RaptorEngine.kt`):**
  - `isSparseOriginAccess` переименован в `isSparseStopAccess(..., isEgress)` и применён к адресным/GPS-финишам в `resolveGeneralQuery` (до `1600 м` / `20 мин` при `<= 2` линиях или `<= 3` рейсах/час и лимите `>= 10 мин`).
- **Ближайшие отправления в Pass 1 и `isNow` (`RoutingConfig.kt`, `RouteResultsViewModel.kt`, `RaptorEngine.kt`):**
  - Окно допуска назад в режиме `isNow` расширено до `NOW_MODE_LOOKBACK_SEC = 120` с для подхвата опаздывающих рейсов до прихода GTFS-RT.
  - `fastFirstPass` переведён на сбор до `4` реальных ранних волн отправлений (`preferEarliest = true`) в ближайшем 15-минутном окне, чтобы трамваи, отъезжающие прямо сейчас, не пропадали на первом кадре.
- **Компактный бейдж опережения и округление (`RouteResultsScreen.kt`, `TransitComponents.kt`):**
  - На карточке маршрута длинный `EarlyDepartureBadge` заменён на компактный `-X` в едином стиле с `+X` (вся строка времени в одну линию).
  - Добавлен `TimeFormatUtils.displayedDelayMinutes` через `floorDiv(60)`, согласованный с `formatClock` (`13:41 -> 13:39` = `-2`).
- **Диагностика поиска, DEV-панель и «Zgłoś problem z trasą» (`RouteSearchDiagnostics.kt`, `RouteTimeline.kt`, `RaptorEngine.kt`, `GeneralizedCostRanker.kt`, `RouteResultsViewModel.kt`, `RouteResultsScreen.kt`, `DeveloperModeStrings.kt`):**
  - Сбор параметров запроса, календаря, флагов `sparseOriginExpanded`/`sparseEgressExpanded`, кластеров остановок, воронки `Raw -> Final -> Shown`, таблицы показанных маршрутов с `generalizedCost`, топ-8 отброшенных маршрутов с причинами и метаданных GTFS/GTFS-RT.
  - В раскрытой DEV-панели добавлена компактная сводка воронки/Sparse/RT; `Kopiuj log` копирует полный отчёт.
  - В overflow-меню экрана результатов добавлен пункт **«Zgłoś problem z trasą»** (5 локалей), копирующий и шарящий полный диагностический отчёт.
- **Тесты и сборка:** **258/258** unit-тестов (`:app:testDebugUnitTest`), подписанный `app-release.apk` (`:app:assembleRelease`).

---

## [1.0.26.131226] (`versionCode = 27`) — 2026-12-13

### Упрощение и компактность плиток тарифов в «Rekomendacja biletu»
- **Плитки тарифов (`TransitComponents.kt`):**
  - Полностью убран бейдж `⚡ TANIEJ` — акцент выгодного варианта сохраняется через зелёную рамку, фон и цвет цены.
  - Убраны нижние подписи под ценами в обеих плитках (`Opłata z tPortmonetki • oszczędzasz ...` и `Standardowy bilet czasowy`).
  - Сокращены вертикальные отступы (`vertical = 10.dp`, `Spacer(8.dp)` перед ценой) при сохранении равной высоты и выравнивания цен по нижнему краю.

---

## [1.0.25.131226] (`versionCode = 26`) — 2026-12-13

### Полировка типографики и иерархии карточки «Rekomendacja biletu»
- **Шапка (`TransitComponents.kt`):** бейдж зоны заменён с `Strefa: A` на `• Strefa A` с зелёной точкой-индикатором без двоеточия.
- **Плитки тарифов (`TransitComponents.kt`, `SalesPointStrings.kt`, `AppStrings.kt`):**
  - Выровнены цены обеих карточек на одном горизонтальном уровне за счёт единой высоты и двухстрочной нижней подписи (`minLines = 2`).
  - Бейдж `TANIEJ` получил иконку молнии (`Icons.Rounded.Bolt`), полупрозрачный тёмно-зелёный фон, зелёный текст и тонкую рамку.
  - В карточке PEKA добавлена подпись с динамической экономией (`Opłata z tPortmonetki • oszczędzasz X,XX zł`), в карточке временного билета — `Czas jazdy: ~X min` и подпись `Standardowy bilet czasowy`.
- **Единое форматирование и жёлтый баннер (`TransitComponents.kt`, `AppStrings.kt`):**
  - Все цены (плитки, экономия, жёлтый баннер буфера) приведены к единому формату с запятой (`9,00 zł`).
  - Сокращён текст жёлтого баннера буфера до 2–3 строк (`Czas jazdy X min (+5 min bufora). Bilet Y min jest na styk — zalecamy Z min (W zł).`), иконка выровнена по вертикальному центру.
- **Плашка билетомата (`SalesPointStrings.kt`, `TransitComponents.kt`):**
  - Добавлен неразрывный пробел (`\u00A0`) внутри скобок расстояния `({distance}\u00A0m)`, уменьшены горизонтальные отступы и шрифт (`13.5.sp`) для аккуратного отображения в одну строку.
  - Вторая строка оформлена как `• płatność kartą i gotówką` (с локализацией для всех 5 языков).

---

## [1.0.24.131226] (`versionCode = 25`) — 2026-12-13

### Обновление UI списка маршрутов и карточки рекомендаций билета
- **Список маршрутов (`RouteResultsScreen.kt`):**
  - Убран бейдж «Bezpośrednio» / «Прямой» (`directAlternativeTag`) с карточек прямых рейсов.
  - Кнопки «Показать более ранние (уже ушли)» и «Показать более поздние» переведены из `OutlinedButton` в компактный кликабельный серый текст с маленькой стрелкой и минимальным вертикальным отступом (`4.dp`), в едином стиле с подписью «нет других рейсов».
- **Карточка рекомендаций билета (`TransitComponents.kt`, `SalesPointStrings.kt`, `AppStrings.kt`):**
  - Переключатель `Normalny / Ulgowy -50%` оформлен как единый скруглённый pill-переключатель (`TariffSegmentedPill`) с активной зелёной капсулой.
  - В плитках сравнения `PEKA tPortmonetka` и временного билета бейдж «TANIEJ / ВЫГОДНЕЕ» оформлен залитой зелёной капсулой, увеличены акценты заголовков и цен (формат с запятой `5,48 zł`), добавлено склонение количества остановок (`28 przystanków` и т.д.) и подпись времени `Czas ~XX min`.
  - Нижняя строка ближайшего билетомата / пункта продаж (`TicketSalesPointRow`) оформлена как нейтральная тёмная плашка с иконкой билета, двухстрочным текстом (`Biletomat przy przystanku (177 m)` + `• karta, gotówka`) и шевроном `>`.
- **Тесты и релизная сборка:** `testDebugUnitTest` + подписанный релизный `app-release.apk`.

---

## [1.0.23.131226] (`versionCode = 24`) — 2026-12-13

### Исправление поиска пригородных связок (`716 + 727`) и устранение 4-часовых прыжков в `Full` поиске
- **Разнообразие маршрутов в стартовом веере (`RaptorEngine.kt`, `RoutingConfig.kt`):**
  - В `findNearbyAccesses` (этапы `boundedInRadius` и `topGroups`) введён двухпроходный отбор: сначала выбирается ближайшая платформа (и её остановочная группа) для каждой уникальной разрешённой линии в радиусе ходьбы (`default = 10 мин / ~833 м`), а затем оставшийся лимит добивается ближайшими остановками.
  - В `resolveGeneralQuery` расширен радиус кластера явно выбранной стартовой остановки (`STOP_ORIGIN_MAX_WALK_RADIUS_METERS = 900.0 м`, до ~10 мин пешком) для подхвата пригородных линий на соседних остановках (например, `716` в 9 мин от `Komorniki/Centrum`).
- **Ограничение шага времени в `searchUpcomingJourneys` (`RaptorEngine.kt`, `RoutingConfig.kt`):**
  - Добавлен лимит `MAX_UPCOMING_JUMP_MINUTES = 25`: при переходе от Этапа 1 (Range-RAPTOR) к Этапу 2 и внутри цикла Этапа 2 курсор не перепрыгивает через 3–4 часа, сохраняя промежуточные утренние/дневные рейсы (`10:00`, `10:35`, `11:10`).
- **Документация (`README.md`):**
  - Обновлены разделы `Data Sources and Updates`, `Building and Running` и `Limitations and Roadmap` по итогам финального аудита сборки (офлайн SQLite FTS5 + `Android Geocoder`, `OpenSourceLicensesScreen` на 122 зависимости, требование JDK 21 / несовместимость Gradle 8.9 с JDK 25+, команды `:app:generateThirdPartyLicenses` / `:app:verifyThirdPartyLicenses`, ограничение по `libmaplibre.so`).
- **Тесты и релизная сборка:** добавлен регрессионный тест `komornikiCentrumToSkorzewoKosciol_finds716Plus727FirstAndKeepsMorningDeparturesWithout4HourGap` (`Stage1RangeRaptorEnhancementsTest`), **253/253 passed** (39 тестовых классов), собран подписанный релизный `app-release.apk` (R8 + `lintVitalRelease`).

---

## [1.0.22.121226] (`versionCode = 23`) — 2026-12-12

### Устранение 3.9-секундной задержки на ночных/пригородных маршрутах (`DualSlot` после 22:00)
- **Оптимизация `findCrossMidnightBridgedJourneys` и `searchUpcomingDualSlot` (`RaptorEngine.kt`):**
  - В `findCrossMidnightBridgedJourneys` лимит пересадочных узлов через полночь снижен с `10` до `3` (с ранним выходом при `>= 2` стыковках), а оба этапа (`stage1` / `stage2`) переведены на 1-пробный `fastFirstPass = true, maxRangeProbesOverride = 1` (вместо 20 полных многопроходных поисков).
  - Для сегодняшнего плеча `searchUpcomingDualSlot` после 22:00 ограничено число проб (`maxRangeProbesOverride = 6`, `maxStage2IterationsOverride = 2`), чтобы не тратить десятки прогонов на тупиковые вечерние подвозы.
- **Мгновенный `Pass 1` с фоллбэком на завтрашнее утро (`RouteResultsViewModel.kt`):**
  - Если после 22:00 на сегодня рейсов уже нет (`quickRaw.isEmpty()`), `Pass 1` сразу выполняет 1-пробный `fastFirstPass` по `tomorrowGraphForMidnight` (с `00:00`) и немедленно отдаёт первые утренние карточки в UI (~120 мс вместо ожидания полного `DualSlot`).
- **Тесты и релизная сборка:** добавлен тест `dualSlotLateEvening_suburbanNoNightRoutes_runsUnder450Ms` (`PoznanScaleRaptorBenchmarkTest`), **249/249 passed**, собран подписанный релизный `app-release.apk` (R8 + `lintVitalRelease`).

---

## [1.0.21.121226] (`versionCode = 22`) — 2026-12-12

### Немедленный `emit` после `RAPTOR Pass 1` (~115–145 мс) и ускорение `Full` поиска
- **Устранение отложенного `emit` на пригородных маршрутах (`RaptorEngine.kt`, `RouteResultsViewModel.kt`):**
  - В `fastFirstPass = true` снят жёсткий дневной лимит ожидания пересадки 20 мин (`relaxBestTransferWait = true`), увеличен шаг стартовых срезов до 15 мин (`t0`, `t0 + 15 мин`) и добавлена 1 резервная проба `t0 + 45 мин` для редких пригородных линий.
  - В `RouteResultsViewModel` добавлен 1-пробный быстрый фоллбэк по пешему радиусу прямо в `Pass 1` (`relaxed15Settings` / `allowExtendedAccessWalkFallback = true`) с передачей результата в `Full` (исключает повторный пустой прогон), добавлен `yield()` после публикации первых карточек и разрешён `firstPaintEligible` после 22:00.
- **Ускорение `Full` поиска (`RoutingConfig.kt`, `RaptorEngine.kt`):**
  - `MAX_RANGE_PROBES` оптимизирован до `14`, `MAX_TIMELINE_ITERATIONS` до `10` (вечером `12`), добавлен ранний выход из Stage 2 при 3 подряд стагнирующих итерациях.
- **Тесты и релизная сборка:** добавлен регрессионный тест `fastFirstPass_findsSuburbanRouteWithLongTransferWait_withoutDeferringToFull` (`PoznanScaleRaptorBenchmarkTest`), **248/248 passed**, собран подписанный релизный `app-release.apk` (R8 + `lintVitalRelease`).

---

## [1.0.20.121226] (`versionCode = 21`) — 2026-12-12

### Оптимизация `RaptorEngine` (устранение 10-секундной задержки), чистая шапка результатов и скрытый «Режим разработчика»
- **Устранение CPU-ботлнека в `RaptorEngine` (`StopSpatialGrid.kt`, `RaptorData.kt`, `MmapRaptorSchedule.kt`, `RoutingConfig.kt`, `RaptorEngine.kt`, `RouteResultsViewModel.kt`):**
  - Добавлена 2D CSR пространственная сетка `StopSpatialGrid` (~500 м ячейки) для `forEachStopWithinRadius` без аллокаций на запросе.
  - Введён настоящий быстрый первый проход `fastFirstPass = true` (строго 2 стартовых среза `t0` и `t0 + 10 мин`, `maxStage2Iterations = 0`, лимит `FAST_PASS_MAX_ACCESS_STOP_GROUPS = 12`), чтобы первые карточки мгновенно улетали в UI даже при активных фильтрах и 15-мин пешем радиусе.
  - В полном поиске `MAX_TIMELINE_ITERATIONS` снижен с 48 до 16 (вечером 20) с ускоренным шагом (+15 мин) при стагнации, а в `collectRangeDepartureProbes` / `RaptorScratch.prepareMasks` устранены повторные строковые аллокации.
  - На стресс-бенчмарке масштаба Познани (3 500 остановок, 120 маршрутов, 40 000 рейсов, 15 мин ходьбы + активные фильтры): `Pass 1` ускорен с `34.7 ms` до **`7.5 ms`** (`< 120 ms`), `Full` — **`65.7 ms`** (`< 600 ms`).
- **Очистка шапки `RouteResultsScreen` (`AppStrings.kt`, `DeveloperModeStrings.kt`, `RouteResultsScreen.kt`):**
  - Полностью убраны упоминания `RAPTOR` и миллисекунд из пользовательского заголовка во всех 5 языках (`PL / EN / RU / UK / DE`), оставлено чистое количество найденных вариантов и компактный индикатор `Live` / `Offline`.
- **Скрытый «Режим разработчика» и телеметрия `RouteTimeline` (`AppSettings.kt`, `PreferencesRepository.kt`, `RouteTimeline.kt`, `SettingsScreen.kt`, `SettingsViewModel.kt`, `RouteResultsScreen.kt`, `AppModule.kt`):**
  - Активация по 7 нажатиям на версию в «О приложении» (обратный отсчёт с 4-го нажатия в `PyrToastBanner`), хранение в DataStore (`isDeveloperModeEnabled = false` по умолчанию).
  - Раздел «Режим разработчика» в Настройках: тумблер `PyrSwitchRow`, очистка сессионного кэша (`routeCache.invalidateAll()`), сводка офлайн-баз (GTFS, остановки, борта ZTM, точки продаж) и журнал последних 5 замеров `RouteTimeline` с копированием отчёта.
  - На экране результатов при включённом режиме разработчика отображается сворачиваемая моноширинная плашка `PyrCard` с полной разбивкой `Total / Prep / Pass 1 / Full / Post / OSRM / GTFS-RT / Cache / Filters` и кнопкой копирования лога.
- **Тесты и релизная сборка:** добавлены `PoznanScaleRaptorBenchmarkTest` и `DeveloperModeAndHeaderTest`; **247/247 passed** (37 классов), собран подписанный релизный `app-release.apk` (R8 + `lintVitalRelease`).

---

## 1.0.19.121226 (versionCode 20) — 2026-12-12
- Профилирование поиска маршрутов: новый `RouteTimeline` (logcat-тег `RouteTimeline`), метки этапов, Time to First Routes / First Render.
- `RouteResultsViewModel`: быстрая первая отрисовка (limit=4) с последующей заменой полным результатом без спиннера; GPS-старт не ждёт новый fix при известной позиции; защита от устаревших фоновых ответов OSRM.
- `RaptorRouteCache`: лимит 10 записей, single-flight для одинаковых запросов.
- `TransitGraphRepository.buildGraphForDate`: быстрый путь без mutex.
- Тесты: 241/241 passed (+11 в `Stage5RouteLatencyTest`).
- Не подтверждено на устройстве: реальное время до первых карточек.

## [1.0.18.121226] (`versionCode = 19`) — 2026-12-12

### Сессионный In-Memory LRU-кэш маршрутов (Stale-While-Revalidate), локальный кэш геокодера и мгновенная Offline-First выдача (< 150 мс)
- **Сессионный In-Memory LRU-кэш с Stale-While-Revalidate (`RaptorRouteCache.kt`, `TransitGraphRepository.kt`, `RouteResultsViewModel.kt`, `RouteResultsScreen.kt`):**
  - В `RouteCacheKey` введено округление координат до ~15 м (`LAT_QUANT_PER_DEG = 7_400.0`, `LON_QUANT_PER_DEG = 4_500.0`) и стабильный sentinel-бакет `TIME_BUCKET_NOW = -1` для режима «Сейчас», исключающий промахи кэша при переходе через границу минуты.
  - Добавлен `RaptorRouteCache.lookupSession(...)` (`Fresh` < 2 мин -> 0 мс без пересчёта RAPTOR/OSRM; `Stale` >= 2 мин или принудительное обновление -> мгновенный показ кэшированных карточек с фоновой ревалидацией и тонким `LinearProgressIndicator` без сброса экрана в `Loading`; полная очистка при обновлении версии GTFS).
  - Убрана принудительная очистка `cachedRouteResults` в `TransitGraphRepository.setActiveSearchRequest`, а `RouteResultsViewModel` теперь синхронно подхватывает кэшированные GPS-координаты (`LocationProvider.getLastKnownLocationSync()`), обеспечивая 0 мс восстановление маршрута при «Назад» → повторном выборе плитки.
- **Прямая передача локальных координат и БД-кэш геокодера (`HomeViewModel.kt`, `HomeScreen.kt`, `AddressSearchProvider.kt`, `UserNavigationDatabase.kt`, `AppModule.kt`):**
  - В `HomeViewModel` добавлен O(1) резолвинг координат остановок из графа для быстрых плиток, истории и остановочных маршрутов; в `HomeScreen` устранён лишний асинхронный IPC-вызов `checkLocationSettings()` при уже активном GPS и выданном разрешении.
  - В `UserNavigationDatabase` добавлена таблица `geocoded_address_cache` (`MIGRATION_1_2` без сброса `walk_shortcuts`); в `AddressSearchProvider` онлайн-цепочка (`Photon` -> `Nominatim` -> `Android Geocoder`) обёрнута в единый жёсткий таймаут `1500 мс` с отменой HTTP-вызовов и сохранением найденных координат в локальную БД.
- **Неблокирующий двухэтапный конвейер и прогрев графа тротуаров (`OfflineFirstRouteSearchPipeline.kt`, `WalkingRouteProvider.kt`, `PedestrianRouter.kt`, `PedestrianGraph.kt`, `OffDojadeApp.kt`):**
  - Выделен чистый тестируемый `OfflineFirstRouteSearchPipeline` (Session LRU Cache + SWR + Stage 0 локальные подходы 0 мс сети + Stage 1 фоновый OSRM с таймаутом `2000 мс` + неблокирующий GTFS-RT).
  - `WalkingRouteProvider` переведён на отменяемый `enqueue` (`call.cancel()` при таймауте), в `OffDojadeApp` добавлен фоновый прогрев `pedestrian_graph.bin` и `edgeCellIndex`, в `PedestrianRouter` ограничено число A*-ретраев (`MAX_ASTAR_FALLBACK_RETRIES = 4`) для пригородных адресов.
- **Тесты и сборка:** добавлен `OfflineFirstRouteSearchTest.kt` (5 тестов: 5000 мс задержка OSRM/геокодера/RT не блокирует Stage 0 emit < 150 мс, фоновое уточнение OSRM без очистки списка, сессионный LRU-кэш < 2 мин + SWR > 2 мин + инвалидация по GTFS, ~15 м округление и LRU-вытеснение, жёсткий таймаут геокодера 1500 мс), **230/230 passed** (35 классов), собраны debug APK и подписанный релизный `app-release.apk` (~25.24 МБ, R8 + `lintVitalRelease`).

---

## [1.0.17.121226] (`versionCode = 18`) — 2026-12-12

### Мгновенный Offline-First рендер списка маршрутов (< 100 мс, устранение 11-секундной задержки) и белые индикаторы Start/Meta в шапке
- **Устранение блокирующего OSRM перед рендером маршрутов (`RouteResultsViewModel.kt`, `WalkingRouteProvider.kt`):**
  - Выявлена и устранена причина 11-секундной загрузки при `RAPTOR 25 ms`: `reconcileJourneysWithPedestrianRouter` до снятия `isLoading = true` синхронно ждал сетевые ответы OSRM (`callTimeout = 3500 ms` × очереди на хост) по всем уникальным пешим подходам.
  - Переведён на двухэтапный Offline-First конвейер: Этап 0 (0 мс сети) мгновенно считает пешие подходы локально (`PedestrianRouter.routeFastSync`: кэш -> офлайн OSM A* -> `haversine * 1.25`) и сразу рендерит карточки в UI (также для `loadEarlierJourneys`, `loadLaterJourneys`, ночного пешего маршрута и проверки близости); Этап 1 фоново и неблокирующе уточняет непокрытые участки через OSRM (`launchBackgroundOsrmRefinement`, строгий таймаут `2000 ms`, без повторного показа спиннера).
- **Неблокирующий GTFS-RT и жёсткие сетевые таймауты (`RouteResultsViewModel.kt`, `LocationProvider.kt`, `ReverseGeocoder.kt`, `AddressSearchProvider.kt`):**
  - Первичный расчёт маршрутов немедленно использует локальный кэш GTFS-RT (если моложе 3 минут / `180_000 ms`) либо статическое офлайн-расписание GTFS, а обновление `trip_updates.pb` запускается параллельно в фоне с обновлением бейджей поверх уже видимых карточек.
  - В `LocationProvider` добавлен in-memory кэш свежей GPS-позиции и таймаут `getStrictCurrentLocation` / `getFreshOrFallbackLocation` снижен до `1500 ms` с мгновенным фоллбэком на `lastLocation`; сетевые таймауты `AddressSearchProvider` и `ReverseGeocoder` ограничены `1500 ms`.
- **Точки маршрута в шапке и поиске (`RouteResultsScreen.kt`, `HomeScreen.kt`):** сохранены цветовые индикаторы начальной (зелёный `primary`), промежуточной (`secondary`) и конечной (янтарный `tertiary`) точек, при этом пины `Start` / `Meta` и остановки на картах остаются в строгом белом стиле `#FFFFFF` + `#0D1512`.
- **Тесты и релизная сборка:** добавлен тест `offlineFirstInstantWalkAndTimeouts_eliminateBlockingNetworkDelays`, **225/225 passed** (34 класса), собраны debug APK и подписанный релизный `app-release.apk`.

---

## [1.0.16.121226] (`versionCode = 17`) — 2026-12-12

### Единый UI Kit (`ui/designsystem`), унификация остановок и строгие белые пины `Start` / `Meta`
- **Токены и визуальная иерархия (`PyrTokens.kt`, `Theme.kt`):**
  - Введена единая семантическая палитра `PyrColorTokens` / `PyrTokens` для всех визуальных стилей (`ORIGINAL`, `LIQUID_GLASS`, `BIMBA_BUS`, Dark/Light): поверхности (`surfaceBase`, `surfaceCard`, `surfaceElevated`, `surfaceInput`, `borderSubtle` `1.dp`), семантические акценты (`accentPrimary`, `semanticWarning`, `semanticDanger`, `liveActive`) и строгий белый монохром для статической геометрии карты (`markerNeutralWhite = #FFFFFF`, `markerNeutralStroke = #0D1512`).
- **Унификация карты (`PyrMapMarkerHelper.kt`, `RouteDetailsScreen.kt`, `LiveMapScreen.kt`, `MapLocationPickerDialog.kt`, `MapPinPickerDialog.kt`, `LiveNavigationScreen.kt`, `FavoriteTransfersScreen.kt`):**
  - Пины `Start` и `Meta` переведены на строгий белый стиль (`#FFFFFF` заливка + контрастный контур `#0D1512` + монохромная пиктограмма старта/финиша и подпись), без зелёных и жёлтых дублей.
  - Все слои остановок на картах (`LAYER_ROUTE_STOPS`, `LAYER_ROUTE_ENDPOINTS`, `LAYER_ALL_STOPS`, `LAYER_SELECTED_STOPS`, `LAYER_SELECTED_STOP_DOT`, `LAYER_PICKER_STOPS`, `LAYER_TIMETABLE_STOPS`, `LAYER_PIN_PICKER_STOPS`, `LYR_NAV_TRANSFER_MARKERS`, `LAYER_FT_PLATFORMS_CIRCLES`) приведены к единому стилю: белые кружки `#FFFFFF` с тёмной обводкой `#0D1512`, масштабируемые по `zoom`.
- **10 базовых компонентов UI Kit (`ui/designsystem`) + единые компоненты остановок (`PyrStopComponents.kt`):**
  - Созданы: `PyrButton` / `PyrIconButton` / `PyrChipButton`, `PyrCard` / `PyrLongClickableCard`, `PyrTextField`, `PyrSwitch` / `PyrSwitchRow` / `PyrSegmentedRow`, `PyrDropdownMenu` / `PyrDropdownSelector`, `PyrDialog`, `PyrBottomSheet` / `PyrSheetCard` / `PyrDragHandle`, `PyrHintBanner` / `PyrTooltip`, `PyrLoadingIndicator` / `PyrLinearProgress` / `PyrSkeleton` / `PyrCardSkeleton`, `PyrToastBanner` / `PyrSnackbarHost`, а также `PyrStopRow` / `PyrStopBadge` / `PyrStopZoneBadge` / `PyrOnDemandBadge`.
  - Переведены ключевые экраны и общие компоненты: `HomeScreen`, `RouteResultsScreen`, `RouteDetailsScreen`, `TransitComponents` (*Bejmy*), `LiveMapScreen`, `StopBoardBottomSheet`, `SalesPointBottomCard`, `TimetablesScreen`, `SettingsScreen`, `FavoriteTransfersScreen`, `OnboardingScreen`, `LiveNavigationScreen`.
- **Экран деталей маршрута (`RouteDetailsScreen.kt`, `RouteDetailsViewModel.kt`):**
  - Из верхней шапки `JourneyHeaderSummary` убран длинный бейдж `(-X min (przed czasem))`, вызывавший перенос времени прибытия на вторую строку (янтарная капсула нового времени и зачёркнутое плановое время сохранены; полный бейдж опережения остаётся в таймлайне посадки).
  - Исправлено и ускорено живое обновление карты при просмотре маршрута: устранена ошибка сигнатуры `relevantTripIds` (сопоставление теперь идёт строго через `DepartureStatusResolver.findVehicleForRouteMap` + `fallbackFeedUpdatedMs` в реактивном `LaunchedEffect` с `MapLibrePowerHelper.requestDirtyRepaint`), добавлен lifecycle-aware автоопрос GTFS-RT каждые 15 с (`refreshRealtimeNow`) и кнопка ручного обновления на карте.
- **Тесты и сборка:** добавлен `PyrDesignSystemAndMapStyleTest.kt` (3 теста), **224/224 passed** (34 класса), debug APK (`assembleDebug`) собран без ошибок.

---

## [1.0.15.121226] (`versionCode = 16`) — 2026-12-12

### Исправление дневного поиска маршрутов (отсутствие преждевременного прыжка на завтра) и линии остановок на карте
- **Защита от преждевременного перехода на завтрашние сутки (`RaptorEngine.kt`, `RouteResultsViewModel.kt`):**
  - В `RaptorEngine.findNearbyAccesses` добавлено сохранение встречных платформ той же остановочной группы (`stopGroupId`, запас до `+120 с` / `+120 м`), если хотя бы одна сторона остановки прошла пользовательский пеший лимит — больше не теряется нужное направление при пограничных адресах (например, при лимите 5/10 мин).
  - В `RaptorEngine.searchUpcomingJourneys` исправлен переход между Этапом 1 и Этапом 2: если Этап 1 (`useRangeBestPruning = true`, где не включается ослабление `CONVENIENT` / `BEST_MAX_TRANSFER_WAIT_SEC`) вернул 0 маршрутов, Этап 2 теперь стартует с `departureTimeSec`, а не перепрыгивает `+3.5 ч` за `rangeWindowEnd`.
  - В `RouteResultsViewModel` перед переходом на завтра (`00:00`) добавлен каскад fallback-попыток на **сегодняшнем графе**: (1) ослабление пешего лимита до 15 мин в `queryTimeSec`, (2) расширенный пригородный пеший fallback (`allowExtendedAccessWalkFallback = true`) в `queryTimeSec` для адресов, где ближайшая остановка неактивна в выходные, (3) сканирование более поздних окон сегодняшнего дня (аналогично и в `loadLaterJourneys`).
- **Сплошная вертикальная линия в списке предстоящих остановок борта (`LiveMapScreen.kt`):**
  - Убраны межстрочные разрывы (`Arrangement.spacedBy(0.dp)`, убран внешний `vertical` padding у `Row`, добавлены `height(IntrinsicSize.Min)` и `fillMaxHeight()` / `fillMaxHeight(0.5f)` для верхней и нижней половинок направляющей, вертикальный padding перенесён внутрь текстовых колонок) — вертикальная линия между точками остановок в `SelectedLiveVehicleCard` теперь полностью непрерывна.
- **Тесты и релизная сборка:** добавлены 3 регрессионных теста в `Stage1RangeRaptorEnhancementsTest.kt` (встречная платформа через дорогу, пригородный адрес с неактивной ближней остановкой, восстановление дневного рейса в Этапе 2 при `CONVENIENT`), **221/221 passed**, подписанный релизный APK `app-release.apk`.

---

## [1.0.14.121226] (`versionCode = 15`) — 2026-12-12

### Этап 4: Локализация плиток быстрого доступа, офлайн-поиск остановок в расписаниях и финальная регрессия
- **Единая локализация плиток быстрого доступа (`QuickDestinationLabelResolver.kt`, `PreferencesRepository.kt`, `AppStrings.kt`, `HomeScreen.kt`, `res/values*/strings.xml`):**
  - Удалены захардкоженные русские подписи (`"Домой"`, `"В центр"`, `"На работу"`) из `PreferencesRepository`; добавлены согласованные строковые ресурсы во всех локалях (`values`, `values-pl`, `values-en`, `values-ru`, `values-uk`) и синхронизированы с `AppStrings` (`Dom / Praca / Centrum`, `Home / Work / Center`, `Дом / Работа / Центр`, `Дім / Робота / Центр`).
  - Введён `QuickDestinationLabelResolver` и поле `customLabel: String? = null` (обратная совместимость JSON сохранена): при смене языка стандартные системные плитки мгновенно обновляются на новый язык, а пользовательские места и переименованные плитки (`Uczelnia`, `Бабушка`, `Siłownia`) сохраняют своё название без изменений.
- **Нормализация диакритиков и офлайн-поиск остановок в `Rozkłady` (`TextSearchUtils.kt`, `TimetablesSearchEngine.kt`, `TimetablesViewModel.kt`, `TimetablesScreen.kt`, `StopBoardBottomSheet.kt`, `MapStopAndSyncStrings.kt`):**
  - Добавлена чистая функция `TextSearchUtils.normalizePolishQuery(text)` (`ą/ć/ę/ł/ń/ó/ś/ź/ż -> a/c/e/l/n/o/s/z/z`, `Locale.ROOT`), применяемая только для индексации и сравнения без изменения оригинального польского `displayName`.
  - Реализован `TimetablesSearchEngine`: одновременный офлайн-поиск линий (приоритет точного совпадения `"1"`, затем префиксные `"10"`, `"11"`, `"12"`...) и дедуплицированных остановочных узлов (группировка всех платформ с одинаковым `stop_name` в 1 карточку, топ-15 наиболее релевантных результатов).
  - По тапу на найденную остановку в разделе `Rozkłady` открывается живое виртуальное табло (`StopBoardBottomSheet`) с 15-секундным lifecycle-автообновлением, фильтрами по линиям и отображением `przed czasem` / задержек.
- **Чистота сборки и тесты:** устранены все предупреждения компиляции (`Icons.AutoMirrored.Filled.*` в `TransitComponents.kt`, `FavoriteTransfersScreen.kt`, `SettingsScreen.kt`, `TimetablesScreen.kt`), добавлен `Stage4LocalizationAndScheduleSearchTest.kt` (3 теста), **218/218 passed** (33 класса), финальная сборка `assembleDebug` с 0 ошибок и 0 предупреждений.

---

## [1.0.13.121226] (`versionCode = 14`) — 2026-12-12

### Этап 3: Стрелки направления (`bearing`), список следующих остановок борта и пины `Start` / `Meta`
- **Трёхуровневое определение `bearing` и стрелки направления (`VehicleBearingResolver.kt`, `TransitGraphRepository.kt`, `LiveMapViewModel.kt`, `LiveMapScreen.kt`, `RouteDetailsScreen.kt`):**
  - Исправлена обработка `bearing == 0f` (строго на север): в Wire proto2 наличие поля `pos.bearing != null` (включая `0f`) трактуется как валидный азимут `0°`.
  - Реализован `VehicleBearingResolver` + `VehiclePositionHistoryTracker`: (1) GTFS-RT `bearing` (включая `0°`), (2) проекция на направленный сегмент геометрии `shape_id` (`shape_pt_sequence`, с кэшем в `TransitGraphRepository.shapeCoordsCache`) либо вектор смещения от предыдущей позиции этого же `vehicleId` (`>= 15 м`), (3) `null` (фиктивная стрелка не рисуется).
  - На карте (`LiveMapScreen` и `RouteDetailsScreen`) добавлен отдельный `SymbolLayer` внешнего направленного указателя (`iconRotate = bearing`, `iconRotationAlignment = MAP`) под круглым значком линии, благодаря чему стрелка точно указывает по ходу движения, а номер линии всегда остаётся горизонтальным.
- **Список предстоящих остановок в карточке борта (`VehicleUpcomingStopsResolver.kt`, `TransitGraphRepository.kt`, `LiveMapViewModel.kt`, `LiveMapScreen.kt`, `MapStopAndSyncStrings.kt`):**
  - Реализована строгая выборка предстоящих остановок **исключительно по `trip_id`** (без fallback на `route_id`, исключая путаницу направлений и укороченных рейсов *kurs skrócony / zjazd do zajezdni*). При отсутствии `trip_id` в офлайн-расписании секция скрывается.
  - Отсекаются уже пройденные остановки, разделяются плановое время расписания и live-прогноз с задержкой/опережением из `trip_updates.pb`; в `SelectedLiveVehicleCard` добавлен раскрывающийся список с относительным временем (`za X min`), точным временем (`16:42`) и бейджем конечной (`Meta • Koniec trasy`).
- **Пины `Start` / `Meta` и масштабируемые остановки на маршруте (`RouteDetailsScreen.kt`, `MapStopAndSyncStrings.kt`):**
  - На экране `Szczegóły trasy` добавлены контрастные пины **`Start`** (изумрудно-зелёный) и **`Meta`** (тёплый янтарно-золотой) с привязкой `ICON_ANCHOR_BOTTOM` и плавным масштабированием радиуса промежуточных остановок по `zoom` (`11.5..17.0`).
- **Тесты и сборка:** добавлен `Stage3BearingStopsAndPinsTest.kt` (4 теста: `bearing = 0f`, расчёт по `shape_id` / смещению `>= 15 м` / `null`, строгая выборка остановок по `trip_id` с отсечением пройденных и задержками `trip_updates.pb`, локализация), **215/215 passed**, успешная сборка `assembleDebug`.

---

## [1.0.12.121226] (`versionCode = 13`) — 2026-12-12

### Этап 2: Оптимизация энергопотребления MapLibre, дедупликация GeoJSON и строгий lifecycle карты
- **Режим рендеринга по требованию (`MapLibrePowerHelper.kt`, `LiveMapScreen.kt`, `LiveNavigationScreen.kt`, `RouteDetailsScreen.kt`, `MapLocationPickerDialog.kt`, `MapPinPickerDialog.kt`, `FavoriteTransfersScreen.kt`):**
  - Подтверждено по байткоду установленного `org.maplibre.gl:android-sdk:11.13.5`: `SurfaceViewMapRenderer` нативно поддерживает `MapView.setRenderingRefreshMode(MapRenderer.RenderingRefreshMode.WHEN_DIRTY)` + `MapLibreMap.triggerRepaint()`, тогда как `TextureViewMapRenderer` (используется при `textureMode(true)` в фоновом Liquid Glass) бросает `RuntimeException`.
  - Для всех `SurfaceView`-карт включён `WHEN_DIRTY` через `MapLibrePowerHelper.enableOnDemandRendering(mapView)` с гарантированным `requestDirtyRepaint(mapView, map)` при изменении GeoJSON-источников, стиля, выделения, геометрии маршрута или камеры.
- **Фоновая подготовка и дедупликация GeoJSON (`MapLibrePowerHelper.kt`, `LiveMapScreen.kt`, `LiveNavigationScreen.kt`, `RouteDetailsScreen.kt`):**
  - Сборка `FeatureCollection` на экране живой карты перенесена на `Dispatchers.Default`, а на Main/GL-поток передаётся только готовый иммутабельный результат.
  - Введён 64-битный FNV-1a дедупликатор сигнатур (`MapGeoJsonDeduplicator` + `GeoJsonSourceTracker`) по `vehicleId`, округлённым координатам, `bearing`, фильтру, выделению и теме: повторные рекомпозиции или тики без фактических изменений полностью пропускают пересборку `FeatureCollection` и вызов `source.setGeoJson(...)`.
  - В `LiveNavigationScreen` цикл интерполяции бортов обёрнут в `repeatOnLifecycle(Lifecycle.State.STARTED)` и дедуплицирован по координатам/иконке.
- **Безопасный Viewport Culling (`MapViewportCuller`, `LiveMapScreen.kt`):**
  - При `zoom >= 13.5` маркеры транспорта фильтруются по `VisibleRegion` с запасом **+18%** по краям экрана (выбранный борт сохраняется всегда), с обновлением области по `onCameraIdle` и `onCameraMove` (debounce `120 мс`), что гарантирует возврат всех ранее скрытых маркеров при обратном сдвиге или отдалении карты.
- **Строгий контроль жизненного цикла (`MapViewLifecycleStateMachine`, `LiveMapViewModel.kt`, `MainActivity.kt`):**
  - Все `MapView` переведены на `BindMapViewLifecycle` (точный порядок `onStart`/`onResume`/`onPause`/`onStop`/`onDestroy`, отписка слушателей камеры и кликов перед `onDestroy`).
  - В `LiveMapViewModel` добавлен `setScreenActive(active)`: при `ON_PAUSE`/`ON_STOP`/закрытии экрана немедленно отменяется тикер виртуального табло и приостанавливается пересчёт маркеров; при возврате подписки мгновенно возобновляются.
  - В `MainActivity` синхронизирован флаг `realtimeRepository.isUiForeground` вместе с `isAppInForeground` внутри `repeatOnLifecycle(STARTED)` (при этом фоновый режим «Еду» / `TripTrackingService` продолжает работать независимо).
- **Тесты и сборка:** добавлен `Stage2MapPowerAndLifecycleTest.kt` (4 теста: дедупликация GeoJSON, `VisibleRegion` culling + восстановление, автомат lifecycle `MapView`, отмена корутин при `ON_PAUSE`/`ON_STOP`), **211/211 passed**, успешная сборка `assembleDebug`.

---

## [1.0.11.121226] (`versionCode = 12`) — 2026-12-12

### Этап 1: Доработка маршрутизации Range-RAPTOR (пешие лимиты, прямые рейсы, время до двери, кэш)
- **Независимые пешие лимиты `5 / 10 / 15 мин` и строгий лимит пересадок `<= 400 м` (`RoutingConfig.kt`, `AppSettings.kt`, `PreferencesRepository.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`, `RaptorEngine.kt`):**
  - В `TripSettings` и настройках приложения добавлен выбор пресета пешего подхода/отхода **5 / 10 / 15 мин** (по умолчанию `10 мин`, обратная совместимость с `maxOriginWalkMeters` сохранена).
  - Начальный (`origin → первая остановка`) и финальный (`последняя остановка → destination`) пешие участки фильтруются по расчётному времени перехода (`walkDurationSeconds`, откалиброванному под `~417 / ~833 / ~1250 м` при ~5 км/ч с учётом уличной сети) с ограничением числа предфильтруемых остановок (`MAX_ACCESS_PREFILTER_STOPS = 72`, ж/д станции сохраняются).
  - Внутренние пересадки между остановками внутри `Range-RAPTOR` жёстко ограничены `<= 400 м` (`MAX_INTERNAL_TRANSFER_WALK_METERS`) независимо от выбранного лимита подхода.
- **Сохранение прямых рейсов (`Bezpośrednio`) через постобработку (`RaptorEngine.kt`, `GeneralizedCostRanker.kt`, `AppStrings.kt`, `RouteResultsScreen.kt`):**
  - Без изменения базового правила Парето-доминирования добавлен шаг постобработки (`findBestDirectRawCandidate` + `GeneralizedCostRanker.preserveDirectAlternativePostProcess`): если существует действительно беспересадочный рейс (1 транспортный сегмент), не вошедший в Парето-набор и проигрывающий лучшему пересадочному не более **20 минут**, он добавляется без дублей с тегом `JourneyAlternativeTag.DIRECT` и отображается с бейджем **`Bezpośrednio`** в `MinimalJourneyCard`.
- **Точное время прибытия «до двери» и структурированный кэш RAPTOR (`JourneyModels.kt`, `RaptorSchedule.kt`, `MmapRaptorSchedule.kt`, `RaptorData.kt`, `RaptorRouteCache.kt`, `TransitGraphRepository.kt`, `RouteResultsViewModel.kt`, `RouteResultsScreen.kt`, `RouteDetailsScreen.kt`):**
  - Исправлено отбрасывание финального пешего участка при `targetName == null` в `RaptorEngine.reconstructRawCandidate`, введены канонические свойства `TransitJourney.doorArrivalTimeSec` / `totalDurationSeconds` (единичный учёт финальной ходьбы без двойного суммирования).
  - Реализован `RaptorRouteCache` с ключом `RouteCacheKey` (origin, destination, via, дата/время, пеший лимит `5/10/15 мин`, активные ограничения, `gtfsGraphVersionHash`), полной инвалидацией при обновлении бинарного расписания и 30-секундным TTL + проверкой метки времени GTFS-RT.
- **Тесты и сборка:** добавлен `Stage1RangeRaptorEnhancementsTest.kt` (6 тестов + бенчмарк `median = 5.973 ms`, `p95 = 7.822 ms` на графе 2500 остановок / 300 паттернов / 15 000 рейсов), **207/207 passed**, успешная сборка `assembleDebug`.

---

## [1.0.10.121226] (`versionCode = 11`) — 2026-12-12

### Фикс ложного «przed czasem» у транспорта, стоящего на конечной (pętla)
- **Подавление отрицательных задержек на конечной (`RealtimeRepository.kt`, `StopVirtualBoard.kt`, `LiveMapViewModel.kt`, `DepartureStatusResolver.kt`):**
  - Исправлен баг, при котором автобусы и трамваи, заранее залогиненные на следующий рейс в отстое на конечной (напр. *Górczyn PKM* в `15:49` для рейса `16:02`/`16:15` или трамвай на кольце перед стартом), отображались с ложным бейджем `-12 min / -15 min / -2 min (przed czasem)`.
  - Добавлена проверка `isBeforeScheduledTripStart(firstDepartureSec, nowSec)` (по `RaptorBinaryStore.tripFirstDepartureSec`), подавление отрицательных задержек на начальной остановке (`pos == 0` / `stop_sequence == 1` / совпадение текущей остановки борта с первой остановкой маршрута `sanitizeVehicleDelayAtTerminus`).
  - Аномальные отрицательные выбросы GTFS-RT (`< -5 мин`, характерные для стоянки на конечной) сбрасываются в `0` вместо обрезки в `-15 мин`, при этом реальное опережение на линии (`-1..-5 мин` после старта рейса) сохраняется.
- **Тесты и сборка:** расширен `LiveMapSearchAndEarlyDelayTest.kt` (5 тестов, **201/201 passed**), подписанный `assembleRelease`.

---

## [1.0.9.121226] (`versionCode = 10`) — 2026-12-12

### Умный поиск линии на карте, живое автообновление виртуального табло и отображение опережения («przed czasem»)
- **Умный поиск маршрутов на карте и чипы-подсказки (`LiveMapViewModel.kt`, `LiveMapScreen.kt`):**
  - Исправлена фильтрация транспорта и остановок по строке поиска `query`: сначала проверяется **точное совпадение** (`routeShortName.equals(query.trim(), ignoreCase = true)`) — при вводе `"1"` или `"11"` на карте показывается строго выбранная линия, а не `10`, `11`, `163`, `190`; при отсутствии точного маршрута (напр. `"16"` или `"N2"`) применяется **префиксный поиск** (`startsWith`), без `contains`.
  - Под строкой поиска (при непустом `query`) добавлен горизонтальный ряд кликабельных чипов-подсказок (первым — точное совпадение, далее по префиксу в естественном числовом порядке `1`, `10`, `11`, `12`, `13`...) со счётчиком активных бортов и обновлением счётчика на чипе «Все».
- **Живое автообновление виртуального табло остановки (`StopVirtualBoard.kt`, `TransitGraphRepository.kt`, `LiveMapViewModel.kt`, `StopBoardBottomSheet.kt`):**
  - В `LiveMapViewModel` запущен 15-секундный тикер автообновления (пока открыт BottomSheet остановки) + подписка на свежие пакеты `trip_updates.pb` / `vehicle_positions.pb`.
  - Устранено зависание ушедших рейсов со статусом `< 1 min`: на каждом тике оставшееся время пересчитывается относительно `System.currentTimeMillis()`, а рейсы с `effectiveDepartureEpochMs < now - 30_000L` (включая ушедшие с живым бортом и ушедшие раньше расписания) автоматически удаляются из списка.
  - В шапку табло остановки добавлена кнопка принудительного обновления с индикатором загрузки, а выбранный чип линии (`1`, `3`, `5`, `6`...) сохраняется и учитывается при каждом обновлении (до 40 ближайших рейсов выбранной линии).
- **Знаковые задержки GTFS-RT и опережение графика «przed czasem» (`RealtimeRepository.kt`, `DepartureStatusResolver.kt`, `LiveRerouteEngine.kt`, `TransitComponents.kt`, `MapStopAndSyncStrings.kt`, `StopBoardBottomSheet.kt`, `RouteResultsScreen.kt`, `RouteDetailsScreen.kt`, `LiveNavigationScreen.kt`, `LiveMapScreen.kt`):**
  - В парсере `trip_updates.pb` убрана обрезка `coerceAtLeast(0)`: `TripUpdate.delay` и `StopTimeEvent.delay` (и вычисленная по GPS задержка) считываются как знаковые целые `Int` с сохранением отрицательных значений (`delay <= -60` с).
  - При опережении на 1 минуту и более (`delaySeconds <= -60`) в виртуальном табло остановки, списке маршрутов, деталях поездки, карточке борта и режиме «Еду» отображаются перечёркнутое плановое время, фактическое раннее время и янтарный предупреждающий бейдж `-X min (przed czasem)` (локализация на 5 языков: `PL / EN / RU / UK / DE`), а также янтарная индикация живого сигнала.
  - Фактическое раннее время (`scheduled + delay`) используется при отсечении ушедших рейсов (`StopVirtualBoardBuilder`, `GeneralizedCostRanker`, `DepartureStatusResolver`) и при расчёте темпа ходьбы (`TripNavigationStateMachine` в режиме «Еду» / `Jadę`).

### Тесты и сборка
- Добавлен набор тестов `LiveMapSearchAndEarlyDelayTest.kt` (4 теста: точный/префиксный поиск и чипы-подсказки, 30-секундное отсечение и фильтр линии на табло, парсинг отрицательных задержек `TripUpdate` и локализация бейджа, фильтрация ушедших ранних рейсов и темп ходьбы в режиме «Еду»).
- Проверено: `testDebugUnitTest` — **200/200 passed** (29 классов), подписанный `assembleRelease` (`app/build/outputs/apk/release/app-release.apk`).

---

## [1.0.8.111226] (`versionCode = 9`) — 2026-12-11

### Словарь транспортных средств ZTM Poznań (Vehicle Dictionary) и значки оснащения борта
- **Офлайн-кэш и Zero-Allocation битовая маска (`VehicleEquipmentMask.kt`, `VehicleDictionaryRepository.kt`, `AppConfig.kt`, `DatabaseHolder.kt`, `GtfsSyncWorker.kt`, `MainActivity.kt`, `OffDojadeApp.kt`):**
  - Добавлена фоновая загрузка `vehicle_dictionary.csv` ZTM Poznań раз в **5 дней** с атомарной заменой в `filesDir/ztm_vehicle_dictionary.csv` и офлайн-кэшем.
  - Хранение характеристик бортов `0–9999` в плоском `ShortArray(10_000)` (~20 КБ RAM, O(1) без аллокаций) с битами `0..8` (`hf_lf_le == 1/2`, `ramp`, `air_conditioner`, `place_for_transp_bicycles`, `ticket_machine`, `ticket_sales_by_the_driver`, `usb_charger`, `voice_announcement_sys`) и различением неизвестных бортов (`0`).
- **Связка с GTFS-RT (`RealtimeRepository.kt`, `NavigationModels.kt`, `TripNavigationStateMachine.kt`):**
  - При обработке `vehicle_positions.pb` и `trip_updates.pb` извлекается числовой бортовой номер (`0..9999`), вычисляется битовая маска за O(1) и прикрепляется к `LiveVehicle`, `TripRealtimeUpdate`, `VehicleTelemetry` и `NavigationState`.
- **Контекстные значки оснащения и BottomSheet (`VehicleEquipmentComponents.kt`, `VehicleEquipmentStrings.kt`, `TransitComponents.kt`, `RouteDetailsScreen.kt`, `LiveNavigationScreen.kt`, `LiveMapScreen.kt`):**
  - В деталях поездки (`Szczegóły trasy`) и в режиме ведения («Еду» / `Jadę`) выводится компактный ряд максимум из 3 ключевых иконок (низкий пол/рампа или мягкая пометка «Высокий пол» для трамвая, кондиционер, билетомат в салоне) без перегруза карточек общего списка маршрутов.
  - В калькуляторе «Bejmy • Rekomendacja biletu» при отсутствии стационарного билетомата у стартовой остановки, но наличии `ticket_machine == 1` на борту, отображается подсказка `Biletomat w pojeździe (nr taborowy XXXX)`.
  - При тапе на движущийся транспорт на карте открывается компактный BottomSheet с бортовым номером (`#XXXX`) и полным списком удобств в виде аккуратных чипов (локализация на 5 языков: `PL / EN / RU / UK / DE`).

### Билетоматы на остановках по пути и обновлённые стрелки UI
- **Значок билетомата напротив остановок по маршруту (`SalesPointFinder.kt`, `RouteDetailsViewModel.kt`, `RouteDetailsScreen.kt`):**
  - Напротив остановок вдоль маршрута (посадка, промежуточные, пересадки, высадка), рядом с которыми есть активный билетомат или открытый пункт продаж, отображается компактный кликабельный зелёный значок билета — нажатие сразу фокусирует карту на этом билетомате и рисует пешеходный пунктир от данной остановки.
- **Обновлённые векторные стрелки (`VehicleEquipmentComponents.kt`, `RouteDetailsScreen.kt`, `RouteResultsScreen.kt`, `LiveMapScreen.kt`, `TimetablesScreen.kt`, `LiveNavigationScreen.kt`, `AppStrings.kt`):**
  - Текстовые стрелки `→` перед направлениями заменены на аккуратную скруглённую векторную иконку `DirectionArrowIcon` (`Icons.AutoMirrored.Rounded.TrendingFlat`).
  - В кнопках «Показать ранее» / «Показать позже» (`RouteResultsScreen`) и раскрытия списков заменены текстовые `↑`/`↓` и угловатые иконки на `Icons.Rounded.KeyboardDoubleArrowUp` / `KeyboardDoubleArrowDown` / `KeyboardArrowDown` / `KeyboardArrowUp`.

### Тесты и сборка
- Добавлен набор тестов `VehicleDictionaryTest.kt` (4 теста) и расширен `SalesPointsTest.kt` (проверка `findByStopsForJourney`).
- Проверено: `testDebugUnitTest` — **196/196 passed** (28 классов), подписанный `assembleRelease` (`app/build/outputs/apk/release/app-release.apk`).

---

## [1.0.7.111226] (`versionCode = 8`) — 2026-12-11

### Офлайн-база пунктов продаж билетов и билетоматов ZTM Poznań
- **Слой данных и офлайн-кэширование (`SalesPoint.kt`, `SalesPointsRepository.kt`, `AppConfig.kt`, `DatabaseHolder.kt`, `GtfsSyncWorker.kt`, `MainActivity.kt`, `OffDojadeApp.kt`):**
  - Добавлена компактная сущность `SalesPoint` и типы `SalesPointType` (`B`, `POK`, `BOK`, `PS`).
  - Реализован парсер официального REST API `GET https://www.ztm.poznan.pl/wp-json/ztm-api/v1/getSalesNetwork` (с автоматическим резервным фоллбеком на `pointsData` официальной страницы `sprzedaz-biletow` ZTM при HTTP 404/сбое маршрута), с защитой от пробелов и невалидных координат и фильтрацией строго активных точек (`point_active == true` и пустой `point_off_info`).
  - Добавлено атомарное сохранение в `filesDir/ztm_sales_points.json` и фоновая синхронизация раз в **7 дней** через `GtfsSyncWorker` и фоновый запуск (при отсутствии сети используется сохранённая локальная копия).
- **Поиск ближайшей точки и парсер часов работы (`SalesPointFinder.kt`):**
  - Реализован парсер расписания (`07:00-17:00`, `06.00-23.00`, `24h`, `nieczynne`, будние правила по дням недели и торговые/неторговые воскресенья).
  - Реализован быстрый поиск ближайшей активной открытой точки в радиусе до **350 м** с приоритетом: круглосуточные билетоматы `B` → открытые `B` → открытые `POK`/`BOK` → открытые `PS`, а также контекстный подбор для маршрута (посадка ≤ 300 м, пересадка ≤ 200 м).
- **Контекстная интеграция в UI без перегруза (`TransitComponents.kt`, `RouteDetailsViewModel.kt`, `RouteDetailsScreen.kt`, `LiveMapViewModel.kt`, `LiveMapScreen.kt`, `SalesPointsMapLayerHelper.kt`, `SalesPointBottomCard.kt`, `SalesPointStrings.kt`):**
  - В карточке «Bejmy • Rekomendacja biletu» отображается одна компактная кликабельная строка при наличии билетомата/пункта продаж рядом с посадкой (≤ 300 м) или пересадкой (≤ 200 м); при отсутствии точек строка не рендерится. Нажатие сворачивает панель, центрирует карту на билетомате, строит короткий зелёный пешеходный пунктир от остановки и открывает карточку точки.
  - На офлайн-картах MapLibre (`LiveMapScreen`, `RouteDetailsScreen`) добавлен отдельный GeoJSON-слой `sales-points-layer` (`minZoom = 15.5f`) с минималистичной зелёной иконкой билета и компактной нижней карточкой (тип, статус, адрес, часы работы, способы оплаты) с локализацией на все 5 языков (`PL / EN / RU / UK / DE`).

### Тесты и сборка
- Добавлен набор тестов `SalesPointsTest.kt` (7 тестов: парсинг API и HTML-фоллбека, фильтрация, атомарный кэш и 7-дневная устареваемость, парсер часов работы, приоритетный поиск, радиусы посадки/пересадки, локализованная строка).
- Проверено: `testDebugUnitTest` — **192/192 passed** (27 классов), подписанный `assembleRelease` (`app/build/outputs/apk/release/app-release.apk`).

---

## [1.0.6.111226] (`versionCode = 7`) — 2026-12-11

### Карта остановок и упрощение виртуального табло
- **Объединение одноимённых остановок в один маркер на карте (`StopVirtualBoard.kt`, `TransitGraphRepository.kt`, `LiveMapViewModel.kt`, `LiveMapScreen.kt`):**
  - Добавлена пространственная кластеризация `StopVirtualBoardBuilder.clusterPlatformsByName` (радиус 650 м): все платформы одной остановки отображаются одним увеличенным кружком на карте, а нажатие сразу открывает объединённое виртуальное табло по всем платформам остановки.
- **Упрощён интерфейс виртуального табло (`StopBoardBottomSheet.kt`):**
  - Убраны перегружающие элементы: бейдж `Live • ZTM`, подписи `Słupek`, текст `Strefa`, дублирующая вкладка `Linie`, переключатель платформ и кнопки обновления/закрытия.
  - Зона отображается компактным кружком: серый кружок для зоны `A` и зелёный для остальных зон (`B`, `C`, `D`).

### Тесты и сборка
- Добавлен тест кластеризации одноимённых остановок в `StopVirtualBoardAndAutoUpdateTest.kt`.
- Проверено: `testDebugUnitTest` — **185/185 passed** (26 классов), подписанный `assembleRelease` (`app/build/outputs/apk/release/app-release.apk`).

---

## [1.0.5.101226] (`versionCode = 6`) — 2026-12-10

### Настройки автообновления (Wi-Fi / мобильные данные)
- **Добавлена настройка «Автообновление только по Wi-Fi» (`autoUpdateWifiOnly`, по умолчанию `true`):**
  - `AppSettings.kt`, `PreferencesRepository.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`, `MapStopAndSyncStrings.kt`: добавлен переключатель в разделе «База расписаний и данные» с локализацией на все 5 языков (`RU / UK / PL / EN / DE`) и динамической подсказкой о текущем режиме сети.
  - `GtfsSyncWorker.kt`, `OffDojadeApp.kt`, `MainActivity.kt`: при выключенной опции WorkManager (`NetworkType.CONNECTED`) и фоновые проверки расписания и карты при запуске разрешают использование мобильных данных; при включённой — строго нелимитированный Wi-Fi (`NetworkType.UNMETERED`).

### Остановки на карте и виртуальное табло
- **Добавлен интерактивный слой остановок на живой карте (`LiveMapScreen.kt`, `LiveMapViewModel.kt`):**
  - Все платформы остановок отображаются на карте с цветовым кодированием по типу транспорта (трамвай / автобус / ж/д), подписями при приближении и выделением выбранной платформы; при нажатии выбирается ближайшая к точке касания платформа.
- **Добавлено табло остановки с маршрутами и виртуальным табло (`StopVirtualBoard.kt`, `TransitGraphRepository.kt`, `StopBoardBottomSheet.kt`):**
  - По нажатию на остановку открывается шторка с двумя разделами: **«Виртуальное табло»** (ближайшие отправления на 2 часа вперёд с живыми задержками GTFS-RT, обратным отсчётом в реальном времени, поддержкой ночных рейсов `24:00+`, фильтром по линии и переходом к живому вагону на карте) и **«Маршруты»** (список всех линий остановки с направлениями и временем ближайшего рейса).
  - Для остановок с несколькими платформами добавлен переключатель «Эта платформа / Вся остановка».

### Исправление зависания карты при повторном нажатии на вкладку
- **Исправлено застревание карты (`MainActivity.kt`, `LiveMapScreen.kt`, `MapLocationPickerDialog.kt`, `LiquidGlassComponents.kt`):**
  - В `navigateToTab` добавлена защита от повторной навигации на уже активную вкладку (исключает цикл `popUpTo(saveState)` + `restoreState`, меняющий `NavBackStackEntry`).
  - Жизненный цикл `MapView` разделён на два независимых `DisposableEffect`: `onDestroy()` вызывается только при удалении самого `MapView` из композиции, а не при смене `LocalLifecycleOwner`, с защитой от повторных `onStart`/`onResume`/`onPause`/`onStop`.

### Тесты и сборка
- Добавлены юнит-тесты в `StopVirtualBoardAndAutoUpdateTest.kt` (3 теста).
- Проверено: `testDebugUnitTest` — **184/184 passed** (26 классов), подписанный `assembleRelease` (`app/build/outputs/apk/release/app-release.apk`).

---

## [1.0.4.101226] (`versionCode = 5`) — 2026-12-10

### Маршрутизация и выбор начальной остановки
- **Исправлен выбор стартовой остановки (1200 м vs 1600 м дальше по ходу движения):**
  - `PedestrianRouter.kt`: добавлены `WalkDistanceSource` и `WalkAccessEstimate`, метод `computeMultiSourceWalkEstimates` с согласованным с `routeAStar` лимитом графа (до 4000 м), точечным дорасчётом `routeAStar` для неразрешённых целей и калибровкой fallback-коэффициента по наблюдаемому коэффициенту окрестности (чтобы недоступные в графе остановки не занижали дистанцию ниже графовых).
  - `RaptorEngine.kt`: расширение прямого радиуса `findNearbyAccesses` до минимальной найденной дорожной дистанции при пограничной потере ближайшей по дороге остановки; увеличен `RANGE_WALK_BUCKETS` с `6` до `24`; исправлены `acceptUpcomingRaw`, порядок `pruneWalkAheadSameTripRaw` перед `pruneStrictlyDominatedRaw` и расчёт дистанции в `collapseConsecutiveWalksRaw` / `collapseConsecutiveWalkLegs`.
  - `GeneralizedCostRanker.kt`: добавлена проверка `isWalkAcceptableForTemporalDominance` в `pruneStrictTemporalDominance` и `pruneStrictlyDominated`, чтобы более дальний подход (+400 м) не удалял ближнюю остановку.
- **Диагностика стартовых кандидатов:**
  - `RaptorEngine.kt`: добавлены `OriginStopCandidateDiagnostic`, `OriginSelectionDiagnostics` и флаг `collectOriginDiagnostics` (по умолчанию `false`, без накладных расходов в production).

### Окно Range-RAPTOR и стабильность «Pokaż późniejsze»
- **Расширено начальное окно поиска:**
  - `RoutingConfig.kt`: `RANGE_RAPTOR_WINDOW_SEC` увеличен с 45 мин до **210 мин (3.5 часа)**, `MAX_RANGE_PROBES` до **18**.
  - `RaptorEngine.kt`: двухзонная стратифицированная выборка проб в `collectRangeDepartureProbes` (плотное покрытие первых ~75 мин + равномерный хвост до 210 мин) и учёт `distinctLastTrips` на 2-м этапе, чтобы при частых городских подвозах к более редким пригородным рейсам сразу выдавалось 8–10 вариантов.
- **Мягкое правило Парето для дублей прибытия и append-only «Pokaż późniejsze»:**
  - `RoutingConfig.kt`, `GeneralizedCostRanker.kt`, `RaptorEngine.kt`: добавлено `shouldPreserveSameArrivalAlternative` (`SOFT_PARETO_SAME_ARRIVAL_MAX_DURATION_DIFF_SEC = 15 * 60`) — при совпадении минуты прибытия сохраняются альтернативные маршруты с разными первыми линиями/цепочками пересадок и не большим числом пересадок при разнице длительности `<= 15 мин`.
  - `RouteResultsViewModel.kt`: `loadLaterJourneys` переведён в режим **append-only** (`computeLastShownAnchor`, `appendLaterJourneys`) — дозагрузка стартует строго от `lastShown + 1 мин` и добавляет новые уникальные варианты в конец без пересчёта и вытеснения уже показанных карточек.

### Тесты и сборка
- Добавлены регрессионные тесты: `OriginStopSelectionRegressionTest.kt` (8 тестов) и `RangeWindowAndLoadLaterStabilityTest.kt` (4 теста).
- Проверено: `testDebugUnitTest` — **181/181 passed** (25 классов), `assembleDebug` и подписанный `assembleRelease` (`app/build/outputs/apk/release/app-release.apk`).

---

## [1.0.4] (`versionCode = 4`) — 2026-12-01
- Базовая зафиксированная версия из `AGENT.md`: гибридный слой `mmap` (`raptor_engine.bin` + `ui_meta.db`), офлайн-карта и пешеходный граф (`pedestrian_graph.bin`), GTFS-RT, тарифы ZTM/PEKA, 94/94 unit-теста, релизная сборка `app-release.apk`.
