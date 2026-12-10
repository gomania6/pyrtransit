# Changelog — PyrTransit

История изменений, версий и сборок приложения **PyrTransit** (`pl.poznan.pyrtransit`).

> **Правило для ИИ-ассистентов:**
> После каждого значимого изменения кода или сборки:
> 1. Добавляйте новую запись вверху списка с указанием **версии (`versionName` / `versionCode`)**, **даты (`YYYY-MM-DD`)** и краткого перечня изменений (причина, изменённые компоненты, тесты/сборка).
> 2. Обновляйте `versionCode` и `versionName` в `app/build.gradle.kts` (формат `MAJOR.MINOR.PATCH.DDMMYY` или по указанию пользователя) и синхронизируйте их в `AGENT.md`.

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
