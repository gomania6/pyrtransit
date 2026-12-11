# Changelog — PyrTransit

История изменений, версий и сборок приложения **PyrTransit** (`pl.poznan.pyrtransit`).

> **Правило для ИИ-ассистентов:**
> После каждого значимого изменения кода или сборки:
> 1. Добавляйте новую запись вверху списка с указанием **версии (`versionName` / `versionCode`)**, **даты (`YYYY-MM-DD`)** и краткого перечня изменений (причина, изменённые компоненты, тесты/сборка).
> 2. Обновляйте `versionCode` и `versionName` в `app/build.gradle.kts` (формат `MAJOR.MINOR.PATCH.DDMMYY` или по указанию пользователя) и синхронизируйте их в `AGENT.md`.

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
