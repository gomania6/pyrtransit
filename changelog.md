# Changelog — PyrTransit

История изменений, версий и сборок приложения **PyrTransit** (`pl.poznan.pyrtransit`).

> **Правило для ИИ-ассистентов:**
> После каждого значимого изменения кода или сборки:
> 1. Добавляйте новую запись вверху списка с указанием **версии (`versionName` / `versionCode`)**, **даты (`YYYY-MM-DD`)** и краткого перечня изменений (причина, изменённые компоненты, тесты/сборка).
> 2. Обновляйте `versionCode` и `versionName` в `app/build.gradle.kts` (формат `MAJOR.MINOR.PATCH.DDMMYY` или по указанию пользователя) и синхронизируйте их в `AGENT.md`.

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
