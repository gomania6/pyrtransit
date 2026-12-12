package pl.poznan.pyrtransit.domain.routing

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.gtfs.ServiceCalendarResolver
import pl.poznan.pyrtransit.data.local.DatabaseHolder
import pl.poznan.pyrtransit.data.local.UiMetaDatabase
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.ShapePointEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.domain.model.PlatformLineDirection
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.StopGroup
import pl.poznan.pyrtransit.domain.model.StopPlatformInfo
import pl.poznan.pyrtransit.domain.model.TransitJourney
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Управляет графом RAPTOR.
 * Основной путь: zero-copy `mmap` (`raptor_engine.bin` + `ui_meta.db`) с холодным стартом **< 5 мс**.
 * Fallback: Room SQLite + `RaptorDataCache` (при отсутствии бинарного файла).
 */
class TransitGraphRepository(
    private val databaseHolder: DatabaseHolder,
    private val uiMetaDatabase: UiMetaDatabase? = null,
    private val realtimeRepository: RealtimeRepository? = null
) {
    private val dao get() = databaseHolder.dao
    private val mutex = Mutex()
    private val cacheIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _graph = MutableStateFlow<RaptorSchedule?>(null)
    val graph: StateFlow<RaptorSchedule?> = _graph.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    @Volatile
    var lastLoadError: String? = null
        private set

    @Volatile
    var todayUncoveredByHybrid: Boolean = false
        private set

    @Volatile
    private var primaryBinaryStore: RaptorBinaryStore? = null

    @Volatile
    private var primaryUiCache: UiMetaCache? = null

    @Volatile
    private var prevBinaryStore: RaptorBinaryStore? = null

    @Volatile
    private var prevUiCache: UiMetaCache? = null

    @Volatile
    private var activeTodaySlotKind: ScheduleSlotKind? = null

    private val prevUiMetaDatabase: UiMetaDatabase? = uiMetaDatabase?.let {
        UiMetaDatabase(databaseHolder.appContext, AppConfig.LOCAL_UI_META_PREV_FILENAME)
    }

    private fun resolveActiveSlotKind(): ScheduleSlotKind? {
        val g = _graph.value as? MmapRaptorSchedule
        if (g != null) {
            if (prevBinaryStore != null && g.store === prevBinaryStore) return ScheduleSlotKind.PREVIOUS
            if (primaryBinaryStore != null && g.store === primaryBinaryStore) return ScheduleSlotKind.CURRENT
        }
        return activeTodaySlotKind
    }

    private val uiCache: UiMetaCache?
        get() = (_graph.value as? MmapRaptorSchedule)?.uiCache
            ?: if (resolveActiveSlotKind() == ScheduleSlotKind.PREVIOUS) {
                prevUiCache ?: primaryUiCache
            } else {
                primaryUiCache ?: prevUiCache
            }

    private fun activeUiMetaDatabase(): UiMetaDatabase? {
        val preferPrev = resolveActiveSlotKind() == ScheduleSlotKind.PREVIOUS
        return if (preferPrev) {
            prevUiMetaDatabase?.takeIf { it.isAvailable() } ?: uiMetaDatabase?.takeIf { it.isAvailable() }
        } else {
            uiMetaDatabase?.takeIf { it.isAvailable() } ?: prevUiMetaDatabase?.takeIf { it.isAvailable() }
        }
    }

    private fun fallbackUiMetaDatabase(primary: UiMetaDatabase?): UiMetaDatabase? =
        if (primary === prevUiMetaDatabase) {
            uiMetaDatabase?.takeIf { it.isAvailable() }
        } else {
            prevUiMetaDatabase?.takeIf { it.isAvailable() }
        }

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _localScheduleStatus = MutableStateFlow<LocalScheduleStatus?>(null)
    val localScheduleStatus: StateFlow<LocalScheduleStatus?> = _localScheduleStatus.asStateFlow()

    /** Кэш последнего выбранного маршрута для мгновенного перехода на экран деталей и карты */
    private val _selectedJourney = MutableStateFlow<TransitJourney?>(null)
    val selectedJourney: StateFlow<TransitJourney?> = _selectedJourney.asStateFlow()

    /** Активный запрос маршрута (поддерживает и остановки, и адреса) */
    private val _activeSearchRequest = MutableStateFlow<RouteSearchRequest?>(null)
    val activeSearchRequest: StateFlow<RouteSearchRequest?> = _activeSearchRequest.asStateFlow()

    @Volatile
    private var cachedStopGroups: List<StopGroup>? = null

    @Volatile
    private var cachedStopPlatforms: List<StopPlatformInfo>? = null

    @Volatile
    private var cachedAlternateDayGraph: Pair<Int, RaptorSchedule>? = null

    /** Кэш активных `trip_id` на текущие календарные сутки (пересчитывается один раз при старте и смене суток) */
    @Volatile
    private var cachedActiveTripIdsForDate: Pair<Int, Set<String>>? = null

    /** Лёгкий in-memory кэш геометрий `shape_id -> List<(lat, lon)>` для мгновенного расчёта азимута движения */
    private val shapeCoordsCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Double, Double>>>()

    @Volatile
    var cachedRouteResults: CachedRouteResults? = null

    /** Структурированный LRU-кэш маршрутов Range-RAPTOR с учётом версии GTFS и TTL для GTFS-RT. */
    val routeCache: RaptorRouteCache = RaptorRouteCache()

    /**
     * Возвращает кэшированный набор активных `trip_id` на текущие календарные сутки.
     */
    suspend fun getActiveTripIdsForToday(): Set<String> {
        val today = LocalDate.now(WARSAW_ZONE)
        val todayInt = ServiceCalendarResolver.toYyyymmdd(today)
        cachedActiveTripIdsForDate?.let { (cachedDate, trips) ->
            if (cachedDate == todayInt && trips.isNotEmpty()) return trips
        }
        val graph = ensureLoadedForToday() ?: return emptySet()
        val tripSet = if (graph is RaptorData) graph.tripIdToIndex.keys else emptySet()
        cachedActiveTripIdsForDate = todayInt to tripSet
        return tripSet
    }

    fun selectJourney(journey: TransitJourney) {
        _selectedJourney.value = journey
    }

    fun setActiveSearchRequest(request: RouteSearchRequest) {
        // Не удаляем сессионный LRU-кэш (`routeCache` / `cachedRouteResults`) при возврате и повторном
        // выборе маршрута: актуальность и Stale-While-Revalidate управляются по TTL в `RaptorRouteCache`.
        _activeSearchRequest.value = request
    }

    private fun isHybridFilesPresent(): Boolean {
        val binFile = databaseHolder.getRaptorBinFile()
        val uiFile = databaseHolder.getUiMetaDbFile()
        val primaryPresent = binFile.exists() && binFile.length() > RaptorBinaryStore.HEADER_SIZE_BYTES &&
            uiFile.exists() && uiFile.length() > 0L
        if (primaryPresent) return true
        val prevBin = databaseHolder.getRaptorPrevBinFile()
        val prevUi = databaseHolder.getUiMetaPrevDbFile()
        return prevBin.exists() && prevBin.length() > RaptorBinaryStore.HEADER_SIZE_BYTES &&
            ((prevUi.exists() && prevUi.length() > 0L) || (uiFile.exists() && uiFile.length() > 0L))
    }

    private fun updateGraphState(schedule: RaptorSchedule?) {
        if (schedule == null) {
            routeCache.invalidateAll()
        } else {
            routeCache.invalidateIfGraphVersionChanged(schedule.graphVersionHash)
        }
        _graph.value = schedule
        _isReady.value = schedule != null && schedule.stopCount > 0
    }

    @Synchronized
    fun closeBinaryStoreForAtomicReplace() {
        realtimeRepository?.bindBinaryStore(null)
        runCatching { primaryBinaryStore?.close() }
        runCatching { prevBinaryStore?.close() }
        primaryBinaryStore = null
        primaryUiCache = null
        prevBinaryStore = null
        prevUiCache = null
        activeTodaySlotKind = null
        uiMetaDatabase?.close()
        prevUiMetaDatabase?.close()
        cachedStopGroups = null
        cachedStopPlatforms = null
        cachedAlternateDayGraph = null
        cachedActiveTripIdsForDate = null
        shapeCoordsCache.clear()
        cachedRouteResults = null
        routeCache.invalidateAll()
        _graph.value = null
        _isReady.value = false
        _localScheduleStatus.value = null
    }

    @Synchronized
    private fun ensurePrimarySlotBundle(todayEpochDay: Long): ScheduleSlotBundle? {
        val existingStore = primaryBinaryStore
        val existingUi = primaryUiCache
        if (existingStore != null && existingUi != null && !existingStore.isExpired(todayEpochDay)) {
            return ScheduleSlotBundle(ScheduleSlotKind.CURRENT, existingStore, existingUi)
        }
        val binFile = databaseHolder.getRaptorBinFile()
        val uiDb = uiMetaDatabase ?: run {
            lastLoadError = "UiMetaDatabase не инициализирована"
            return null
        }
        if (!binFile.exists() || binFile.length() <= RaptorBinaryStore.HEADER_SIZE_BYTES || !uiDb.isAvailable()) {
            return null
        }
        uiDb.reload()
        val validation = RaptorBinaryStore.validateFile(
            file = binFile,
            verifyCrc = true,
            todayEpochDay = todayEpochDay,
            allowFutureStart = true
        )
        if (!validation.isValid || validation.numStops <= 0 || validation.numTrips <= 0) {
            lastLoadError = "Ошибка валидации raptor_engine.bin: ${validation.error ?: "stops=${validation.numStops}, trips=${validation.numTrips}"}"
            runCatching { primaryBinaryStore?.close() }
            primaryBinaryStore = null
            primaryUiCache = null
            uiDb.close()
            databaseHolder.deleteHybridFilesAtomically(includePrev = false)
            return null
        }
        if (!uiDb.validateIntegrity(expectedStopsCount = validation.numStops)) {
            lastLoadError = uiDb.lastValidationError ?: "Ошибка целостности ui_meta.db"
            runCatching { primaryBinaryStore?.close() }
            primaryBinaryStore = null
            primaryUiCache = null
            uiDb.close()
            databaseHolder.deleteHybridFilesAtomically(includePrev = false)
            return null
        }
        return runCatching {
            val store = RaptorBinaryStore.open(
                file = binFile,
                verifyCrc = false,
                todayEpochDay = todayEpochDay,
                allowFutureStart = true
            )
            val stops = uiDb.getAllStops()
            val routesUi = uiDb.getAllRoutesUi()
            if (stops.size != store.numStops || routesUi.isEmpty()) {
                lastLoadError = "Несовпадение метаданных UI (stops=${stops.size}/${store.numStops}, routes=${routesUi.size})"
                runCatching { store.close() }
                uiDb.close()
                databaseHolder.deleteHybridFilesAtomically(includePrev = false)
                return null
            }
            val cache = UiMetaCache(stops = stops, routesUi = routesUi)
            primaryBinaryStore = store
            primaryUiCache = cache
            ScheduleSlotBundle(ScheduleSlotKind.CURRENT, store, cache)
        }.getOrElse { e ->
            lastLoadError = "Ошибка открытия raptor_engine.bin: ${e.message ?: e.javaClass.simpleName}"
            runCatching { primaryBinaryStore?.close() }
            primaryBinaryStore = null
            primaryUiCache = null
            uiDb.close()
            databaseHolder.deleteHybridFilesAtomically(includePrev = false)
            null
        }
    }

    @Synchronized
    private fun ensurePreviousSlotBundle(
        todayEpochDay: Long,
        fallbackPrimaryUi: UiMetaCache?
    ): ScheduleSlotBundle? {
        val existingStore = prevBinaryStore
        val existingUi = prevUiCache
        if (existingStore != null && existingUi != null && !existingStore.isExpired(todayEpochDay)) {
            return ScheduleSlotBundle(ScheduleSlotKind.PREVIOUS, existingStore, existingUi)
        }
        val prevBinFile = databaseHolder.getRaptorPrevBinFile()
        if (!prevBinFile.exists() || prevBinFile.length() <= RaptorBinaryStore.HEADER_SIZE_BYTES) {
            return null
        }
        val validation = RaptorBinaryStore.validateFile(
            file = prevBinFile,
            verifyCrc = true,
            todayEpochDay = todayEpochDay,
            allowFutureStart = false
        )
        if (!validation.isValid || validation.numStops <= 0 || validation.numTrips <= 0) {
            runCatching { prevBinaryStore?.close() }
            prevBinaryStore = null
            prevUiCache = null
            prevUiMetaDatabase?.close()
            databaseHolder.deletePrevHybridFilesAtomically()
            return null
        }
        val prevUiDb = prevUiMetaDatabase
        val resolvedCache: UiMetaCache? = if (prevUiDb != null && prevUiDb.isAvailable()) {
            prevUiDb.reload()
            if (prevUiDb.validateIntegrity(expectedStopsCount = validation.numStops)) {
                val stops = prevUiDb.getAllStops()
                val routesUi = prevUiDb.getAllRoutesUi()
                if (stops.size == validation.numStops && routesUi.isNotEmpty()) {
                    UiMetaCache(stops = stops, routesUi = routesUi)
                } else {
                    null
                }
            } else {
                null
            }
        } else {
            fallbackPrimaryUi?.takeIf { it.stops.size == validation.numStops && it.routesUi.isNotEmpty() }
        }
        if (resolvedCache == null) {
            runCatching { prevBinaryStore?.close() }
            prevBinaryStore = null
            prevUiCache = null
            prevUiMetaDatabase?.close()
            databaseHolder.deletePrevHybridFilesAtomically()
            return null
        }
        return runCatching {
            val store = RaptorBinaryStore.open(
                file = prevBinFile,
                verifyCrc = false,
                todayEpochDay = todayEpochDay,
                allowFutureStart = false
            )
            prevBinaryStore = store
            prevUiCache = resolvedCache
            ScheduleSlotBundle(ScheduleSlotKind.PREVIOUS, store, resolvedCache)
        }.getOrElse {
            runCatching { prevBinaryStore?.close() }
            prevBinaryStore = null
            prevUiCache = null
            prevUiMetaDatabase?.close()
            databaseHolder.deletePrevHybridFilesAtomically()
            null
        }
    }

    @Synchronized
    private fun ensureDualSlotBundles(
        todayEpochDay: Long = LocalDate.now(WARSAW_ZONE).toEpochDay()
    ): Pair<ScheduleSlotBundle?, ScheduleSlotBundle?> {
        val primary = ensurePrimarySlotBundle(todayEpochDay)
        val previous = ensurePreviousSlotBundle(todayEpochDay, fallbackPrimaryUi = primary?.uiCache)
        if (primary != null || previous != null) {
            lastLoadError = null
            databaseHolder.cleanupTemporaryAndJunkFiles(hybridIsValid = true, includeTmpFiles = false)
        }
        return primary to previous
    }

    private fun selectScheduleForDate(
        date: LocalDate,
        timeOfDaySec: Int? = null
    ): SelectedScheduleForDate? {
        val (primary, previous) = ensureDualSlotBundles(LocalDate.now(WARSAW_ZONE).toEpochDay())
        return DualSlotScheduleSelector.selectSchedule(
            current = primary,
            previous = previous,
            searchDate = date,
            timeOfDaySec = timeOfDaySec
        )
    }

    /**
     * Возвращает опциональный дополнительный граф из `raptor_engine_prev.bin` для ночного окна `00:00–04:00`
     * переходного дня (когда `raptor_engine.bin` начинается с [date], а вчерашние `24:00+` ночные рейсы
     * находятся в резервном слоте `prev`).
     */
    suspend fun buildPrevOvernightGraphForDate(date: LocalDate): MmapRaptorSchedule? =
        withContext(Dispatchers.Default) {
            selectScheduleForDate(date = date, timeOfDaySec = 0)?.overnightComplementSchedule
        }

    suspend fun hasDatabaseData(): Boolean = withContext(Dispatchers.IO) {
        val today = LocalDate.now(WARSAW_ZONE)
        val nowTimeSec = LocalTime.now(WARSAW_ZONE).toSecondOfDay()
        val (primary, previous) = ensureDualSlotBundles(today.toEpochDay())
        if (primary != null || previous != null) {
            val selected = DualSlotScheduleSelector.selectSlot(primary, previous, today, nowTimeSec)
            if (selected != null) {
                todayUncoveredByHybrid = false
                return@withContext true
            }
            // Основной файл валиден (например, начинается с завтрашнего дня), но сегодняшний день не покрыт
            todayUncoveredByHybrid = true
        }
        databaseHolder.hasNonEmptyDatabaseFile() && dao.getStopCount() > 0 && dao.getTripCount() > 0
    }

    fun hasNonEmptyDatabaseFileSync(): Boolean =
        isHybridFilesPresent() || databaseHolder.hasNonEmptyDatabaseFile()

    fun getDatabaseLastModifiedMs(): Long {
        val bin = databaseHolder.getRaptorBinFile()
        if (bin.exists() && bin.length() > 0L) return bin.lastModified()
        val prevBin = databaseHolder.getRaptorPrevBinFile()
        if (prevBin.exists() && prevBin.length() > 0L) return prevBin.lastModified()
        val f = databaseHolder.getDatabaseFile()
        return if (f.exists()) f.lastModified() else 0L
    }

    /**
     * Проверяет наличие валидного двухслотового гибридного расписания (`raptor_engine.bin` + `raptor_engine_prev.bin`)
     * с покрытием сегодняшней даты (с fallback на Room), немедленно скрывая баннер отсутствующего расписания.
     */
    suspend fun verifyLocalScheduleStatus(
        today: LocalDate = LocalDate.now(WARSAW_ZONE)
    ): LocalScheduleStatus = withContext(Dispatchers.IO) {
        val nowTimeSec = LocalTime.now(WARSAW_ZONE).toSecondOfDay()
        val (primary, previous) = ensureDualSlotBundles(today.toEpochDay())
        if (primary != null || previous != null) {
            val selectedToday = DualSlotScheduleSelector.selectSlot(primary, previous, today, nowTimeSec)
            if (selectedToday != null) {
                todayUncoveredByHybrid = false
                val maxBaseEpoch = listOfNotNull(primary?.store?.baseEpochDay, previous?.store?.baseEpochDay).maxOrNull()
                    ?: selectedToday.store.baseEpochDay
                val maxValidDate = LocalDate.ofEpochDay(maxBaseEpoch.toLong() + RaptorBinaryStore.VALIDITY_WINDOW_DAYS)
                val maxYyyymmdd = ServiceCalendarResolver.toYyyymmdd(maxValidDate)
                val totalBinBytes = (primary?.store?.file?.length() ?: 0L) + (previous?.store?.file?.length() ?: 0L)
                return@withContext evaluateScheduleValidity(
                    fileExists = true,
                    fileSizeBytes = totalBinBytes.coerceAtLeast(selectedToday.store.file.length()),
                    stopsCount = selectedToday.store.numStops,
                    tripsCount = selectedToday.store.numTrips,
                    maxCalendarEndDateYyyymmdd = maxYyyymmdd,
                    todayYyyymmdd = ServiceCalendarResolver.toYyyymmdd(today)
                ).also { status ->
                    _localScheduleStatus.value = status
                    if (!status.isReady) _isReady.value = false
                }
            }
            // Валидный файл начинается в будущем, а резервного prev на сегодня нет — не удаляем файл,
            // но сигнализируем о необходимости подкачки резервного/аварийного расписания на сегодня
            todayUncoveredByHybrid = true
        }

        val dbFile = databaseHolder.getDatabaseFile()
        val exists = dbFile.exists()
        val sizeBytes = if (exists) dbFile.length() else 0L
        if (!exists || sizeBytes <= 0L) {
            return@withContext evaluateScheduleValidity(
                fileExists = exists,
                fileSizeBytes = sizeBytes,
                stopsCount = 0,
                tripsCount = 0,
                maxCalendarEndDateYyyymmdd = null,
                todayYyyymmdd = ServiceCalendarResolver.toYyyymmdd(today)
            ).also { status ->
                _localScheduleStatus.value = status
                _isReady.value = false
            }
        }
        val stopsCount = runCatching { dao.getStopCount() }.getOrDefault(0)
        val tripsCount = runCatching { dao.getTripCount() }.getOrDefault(0)
        val maxCalEnd = runCatching { dao.getMaxCalendarEndDate() }.getOrNull()
        val maxCalDate = runCatching { dao.getMaxCalendarDate() }.getOrNull()
        val maxEnd = listOfNotNull(maxCalEnd, maxCalDate).maxOrNull()
        evaluateScheduleValidity(
            fileExists = true,
            fileSizeBytes = sizeBytes,
            stopsCount = stopsCount,
            tripsCount = tripsCount,
            maxCalendarEndDateYyyymmdd = maxEnd,
            todayYyyymmdd = ServiceCalendarResolver.toYyyymmdd(today)
        ).also { status ->
            _localScheduleStatus.value = status
            if (!status.isReady) _isReady.value = false
        }
    }

    suspend fun hasRailData(): Boolean = withContext(Dispatchers.IO) {
        val (primary, previous) = ensureDualSlotBundles()
        listOfNotNull(primary, previous).forEach { bundle ->
            if (bundle.uiCache.routesUi.any { it.routeType == 2 || it.routeType == 100 || it.routeType == 109 }) {
                return@withContext true
            }
        }
        if (primary != null || previous != null) return@withContext false
        dao.getRailRouteCount() > 0 && dao.getRailTripCount() > 0
    }

    /**
     * Возвращает прозрачный статус обоих слотов (`current` и `prev`) с фактическими диапазонами
     * дат действия (по эффективной маске не-ж/д рейсов ZTM/SKA) и указанием, какой слот обслуживает сегодня.
     */
    suspend fun getDualSlotStatus(
        today: LocalDate = LocalDate.now(WARSAW_ZONE),
        nowTimeSec: Int = LocalTime.now(WARSAW_ZONE).toSecondOfDay()
    ): DualSlotStatusInfo = withContext(Dispatchers.IO) {
        val todayEpochDay = today.toEpochDay()
        val (primary, previous) = ensureDualSlotBundles(todayEpochDay)

        fun inspectSlot(
            bundle: ScheduleSlotBundle?,
            file: java.io.File,
            allowFutureStart: Boolean
        ): ScheduleSlotStatus {
            if (bundle != null) {
                val range = bundle.store.activeDateRange()
                return ScheduleSlotStatus(
                    isPresent = true,
                    isValid = true,
                    startDate = range?.first,
                    endDate = range?.second,
                    coversToday = bundle.store.hasServiceForDate(today)
                )
            }
            if (!file.exists() || file.length() <= RaptorBinaryStore.HEADER_SIZE_BYTES) {
                return ScheduleSlotStatus(isPresent = false, isValid = false)
            }
            val summary = RaptorBinaryStore.inspectDateCoverage(
                file = file,
                todayEpochDay = todayEpochDay,
                allowFutureStart = allowFutureStart
            )
            if (!summary.isValid) {
                return ScheduleSlotStatus(isPresent = true, isValid = false)
            }
            val range = summary.activeDateRange()
            return ScheduleSlotStatus(
                isPresent = true,
                isValid = true,
                startDate = range?.first,
                endDate = range?.second,
                coversToday = summary.hasServiceForDate(today)
            )
        }

        val currentStatus = inspectSlot(primary, databaseHolder.getRaptorBinFile(), allowFutureStart = true)
        val prevStatus = inspectSlot(previous, databaseHolder.getRaptorPrevBinFile(), allowFutureStart = false)
        val selected = DualSlotScheduleSelector.selectSlot(primary, previous, today, nowTimeSec)
        val activeSlot = selected?.kind ?: when {
            currentStatus.coversToday -> ScheduleSlotKind.CURRENT
            prevStatus.coversToday -> ScheduleSlotKind.PREVIOUS
            else -> null
        }

        DualSlotStatusInfo(
            currentSlot = currentStatus,
            prevSlot = prevStatus,
            activeSlotForToday = activeSlot
        )
    }

    suspend fun ensureLoadedForToday(): RaptorSchedule? {
        val today = LocalDate.now(WARSAW_ZONE)
        val todayInt = ServiceCalendarResolver.toYyyymmdd(today)
        val nowTimeSec = LocalTime.now(WARSAW_ZONE).toSecondOfDay()
        val existing = _graph.value
        if (existing != null && existing.serviceDateYyyymmdd == todayInt && existing.stopCount > 0) {
            val coversNow = existing !is MmapRaptorSchedule || existing.hasServiceForDate(today, nowTimeSec)
            if (coversNow) {
                _isReady.value = true
                return existing
            }
        }
        return loadOrRebuildForDate(date = today, forceRebuild = false)
    }

    suspend fun reloadForToday(preferDiskCache: Boolean = false): RaptorSchedule? {
        cachedStopGroups = null
        cachedStopPlatforms = null
        cachedAlternateDayGraph = null
        cachedActiveTripIdsForDate = null
        shapeCoordsCache.clear()
        cachedRouteResults = null
        routeCache.invalidateAll()
        _graph.value = null
        _isReady.value = false
        val today = LocalDate.now(WARSAW_ZONE)
        val reloaded = loadOrRebuildForDate(date = today, forceRebuild = !preferDiskCache)
        verifyLocalScheduleStatus(today)
        return reloaded
    }

    /**
     * Строит (или мгновенно оборачивает `mmap`-граф из нужного слота `current`/`previous`)
     * RAPTOR на произвольную дату [date] и опциональное время суток [timeOfDaySec].
     */
    /**
     * Быстрый путь без mutex: если граф на нужную дату уже в памяти, поиск маршрута не должен ждать,
     * пока фоновая задача (прогрев «завтра», GTFS-синк, ребилд) держит мьютекс.
     */
    private fun peekCachedGraphForDate(date: LocalDate, timeOfDaySec: Int?): RaptorSchedule? {
        val dateInt = ServiceCalendarResolver.toYyyymmdd(date)
        val candidates = listOfNotNull(
            _graph.value?.takeIf { it.serviceDateYyyymmdd == dateInt },
            cachedAlternateDayGraph?.takeIf { it.first == dateInt }?.second
        )
        return candidates.firstOrNull { g ->
            g.stopCount > 0 && (g !is MmapRaptorSchedule || timeOfDaySec == null || g.hasServiceForDate(date, timeOfDaySec))
        }
    }

    suspend fun buildGraphForDate(
        date: LocalDate,
        timeOfDaySec: Int? = null
    ): RaptorSchedule? {
        peekCachedGraphForDate(date, timeOfDaySec)?.let { return it }
        return buildGraphForDateLocked(date, timeOfDaySec)
    }

    private suspend fun buildGraphForDateLocked(
        date: LocalDate,
        timeOfDaySec: Int?
    ): RaptorSchedule? = mutex.withLock {
        val dateInt = ServiceCalendarResolver.toYyyymmdd(date)
        val todayGraph = _graph.value
        if (todayGraph != null && todayGraph.serviceDateYyyymmdd == dateInt) {
            val matchesTime = todayGraph !is MmapRaptorSchedule ||
                timeOfDaySec == null ||
                todayGraph.hasServiceForDate(date, timeOfDaySec)
            if (matchesTime) return@withLock todayGraph
        }
        cachedAlternateDayGraph?.let { (cachedDate, cachedGraph) ->
            if (cachedDate == dateInt) {
                val matchesTime = cachedGraph !is MmapRaptorSchedule ||
                    timeOfDaySec == null ||
                    cachedGraph.hasServiceForDate(date, timeOfDaySec)
                if (matchesTime) return@withLock cachedGraph
            }
        }
        withContext(Dispatchers.Default) {
            selectScheduleForDate(date = date, timeOfDaySec = timeOfDaySec)?.let { selected ->
                val mmapSchedule = selected.primarySchedule
                cachedAlternateDayGraph = dateInt to mmapSchedule
                return@withContext mmapSchedule
            }
            // 1. Быстрая загрузка из бинарного кэша на диске (~50–120 мс)
            val dbFingerprint = databaseHolder.getDatabaseFingerprint()
            val cacheFile = databaseHolder.graphCacheFileForDate(dateInt)
            if (dbFingerprint != 0L) {
                val cached = RaptorDataCache.load(
                    file = cacheFile,
                    expectedDateYyyymmdd = dateInt,
                    expectedDbFingerprint = dbFingerprint
                )
                if (cached != null && cached.stopCount > 0) {
                    val staleWithoutOvernight = !cached.hasOvernightTrips && hasAnyOvernightStopTimeFast()
                    if (!staleWithoutOvernight) {
                        cached.warmUpInMemoryIndexes()
                        cachedAlternateDayGraph = dateInt to cached
                        return@withContext cached
                    }
                    runCatching { cacheFile.delete() }
                }
            }

            // 2. Быстрая сборка из Room SQLite (с раздельным fallback ZTM + ж/д, ночными 24:00+ вчерашних суток и прямым чтением курсора)
            val stops = dao.getAllStops()
            if (stops.isEmpty()) return@withContext null
            val serviceIdsToLoad = resolveActiveServicesForDate(date)
            val yesterdayServiceIds = resolveActiveServicesForDate(date.minusDays(1))
            val routes = dao.getAllRoutes()
            val transfers = dao.getAllTransfers()
            val todayTrips = serviceIdsToLoad.chunked(500).flatMap { chunk ->
                dao.getTripsForServices(chunk)
            }
            val todayStopTimes = loadStopTimesForServicesFast(serviceIdsToLoad)
            val (yestTrips, yestStopTimes) = loadOvernightTripsAndStopTimesForServices(yesterdayServiceIds)
            val (trips, stopTimes) = TransitGraphBuilder.mergeYesterdayOvernightTrips(
                todayTrips = todayTrips,
                todayStopTimes = todayStopTimes,
                yesterdayTrips = yestTrips,
                yesterdayStopTimes = yestStopTimes
            )
            val built = TransitGraphBuilder.build(
                serviceDateYyyymmdd = dateInt,
                stops = stops,
                routes = routes,
                trips = trips,
                stopTimes = stopTimes,
                transfers = transfers
            ).also { it.warmUpInMemoryIndexes() }
            cachedAlternateDayGraph = dateInt to built
            if (dbFingerprint != 0L && built.stopCount > 0) {
                cacheIoScope.launch {
                    RaptorDataCache.save(cacheFile, dbFingerprint, built)
                }
            }
            built
        }
    }

    suspend fun reloadForDate(date: LocalDate): RaptorSchedule? =
        loadOrRebuildForDate(date = date, forceRebuild = true)

    private suspend fun loadOrRebuildForDate(date: LocalDate, forceRebuild: Boolean): RaptorSchedule? = mutex.withLock {
        val dateInt = ServiceCalendarResolver.toYyyymmdd(date)
        // Повторная проверка ВНУТРИ mutex: если другой поток (App / Activity / HomeVM) уже загрузил граф,
        // не пересобираем его повторно!
        if (!forceRebuild) {
            val existing = _graph.value
            if (existing != null && existing.serviceDateYyyymmdd == dateInt && existing.stopCount > 0) {
                return@withLock existing
            }
        }

        withContext(Dispatchers.Default) {
            _isLoading.value = true
            try {
                // 0. Мгновенный zero-copy старт через двухслотовый mmap (`raptor_engine.bin` + `raptor_engine_prev.bin`, < 5 мс)
                if (forceRebuild) {
                    runCatching { primaryBinaryStore?.close() }
                    runCatching { prevBinaryStore?.close() }
                    primaryBinaryStore = null
                    primaryUiCache = null
                    prevBinaryStore = null
                    prevUiCache = null
                    uiMetaDatabase?.reload()
                    prevUiMetaDatabase?.reload()
                }
                val today = LocalDate.now(WARSAW_ZONE)
                val timeOfDaySec = if (date == today) LocalTime.now(WARSAW_ZONE).toSecondOfDay() else null
                val (primaryBundle, prevBundle) = ensureDualSlotBundles(today.toEpochDay())
                val selected = DualSlotScheduleSelector.selectSchedule(
                    current = primaryBundle,
                    previous = prevBundle,
                    searchDate = date,
                    timeOfDaySec = timeOfDaySec
                )
                if (selected != null) {
                    val mmapSchedule = selected.primarySchedule
                    if (date == today) {
                        activeTodaySlotKind = selected.slotKind
                        realtimeRepository?.bindBinaryStore(mmapSchedule.store)
                    }
                    cachedStopGroups = groupStopsFromRaptorData(mmapSchedule)
                    cachedAlternateDayGraph = null
                    cachedRouteResults = null
                    routeCache.invalidateIfGraphVersionChanged(mmapSchedule.graphVersionHash)
                    todayUncoveredByHybrid = false
                    updateGraphState(mmapSchedule)
                    return@withContext mmapSchedule
                } else if (primaryBundle != null || prevBundle != null) {
                    if (date == today) {
                        activeTodaySlotKind = null
                        todayUncoveredByHybrid = true
                    }
                    lastLoadError = "База расписания не покрывает выбранную дату ($date)"
                }
                // 1. Сверхбыстрый путь: бинарный кэш графа на диске (~50–120 мс вместо 4–6 сек из SQLite)
                val dbFingerprint = databaseHolder.getDatabaseFingerprint()
                val cacheFile = databaseHolder.graphCacheFileForDate(dateInt)
                if (!forceRebuild && dbFingerprint != 0L) {
                    val cached = RaptorDataCache.load(
                        file = cacheFile,
                        expectedDateYyyymmdd = dateInt,
                        expectedDbFingerprint = dbFingerprint
                    )
                    if (cached != null && cached.stopCount > 0) {
                        val staleWithoutOvernight = !cached.hasOvernightTrips && hasAnyOvernightStopTimeFast()
                        if (!staleWithoutOvernight) {
                            cached.warmUpInMemoryIndexes()
                            cachedStopGroups = groupStopsFromRaptorData(cached)
                            cachedActiveTripIdsForDate = dateInt to cached.tripIdToIndex.keys
                            updateGraphState(cached)
                            databaseHolder.pruneOldGraphCaches(dateInt)
                            return@withContext cached
                        }
                        runCatching { cacheFile.delete() }
                    }
                }

                // 2. Быстрая сборка из Room SQLite (с раздельным fallback ZTM + ж/д, ночными 24:00+ вчерашних суток и асинхронным сохранением кэша)
                val stops = dao.getAllStops()
                if (stops.isEmpty()) {
                    cachedStopGroups = null
                    updateGraphState(null)
                    return@withContext null
                }
                val serviceIdsToLoad = resolveActiveServicesForDate(date)
                val yesterdayServiceIds = resolveActiveServicesForDate(date.minusDays(1))
                val routes = dao.getAllRoutes()
                val transfers = dao.getAllTransfers()

                // SQLite имеет лимит на кол-во bind-параметров (999) -> грузим чанками по 500
                val todayTrips = serviceIdsToLoad.chunked(500).flatMap { chunk ->
                    dao.getTripsForServices(chunk)
                }
                val todayStopTimes = loadStopTimesForServicesFast(serviceIdsToLoad)
                val (yestTrips, yestStopTimes) = loadOvernightTripsAndStopTimesForServices(yesterdayServiceIds)
                val (trips, stopTimes) = TransitGraphBuilder.mergeYesterdayOvernightTrips(
                    todayTrips = todayTrips,
                    todayStopTimes = todayStopTimes,
                    yesterdayTrips = yestTrips,
                    yesterdayStopTimes = yestStopTimes
                )

                val built = TransitGraphBuilder.build(
                    serviceDateYyyymmdd = dateInt,
                    stops = stops,
                    routes = routes,
                    trips = trips,
                    stopTimes = stopTimes,
                    transfers = transfers
                ).also { it.warmUpInMemoryIndexes() }
                cachedStopGroups = groupStopsByName(stops)
                cachedAlternateDayGraph = null
                cachedActiveTripIdsForDate = dateInt to built.tripIdToIndex.keys
                updateGraphState(built)

                // Сохраняем бинарный кэш на диск асинхронно в фоне, не задерживая пользователя!
                if (dbFingerprint != 0L && built.stopCount > 0) {
                    cacheIoScope.launch {
                        RaptorDataCache.save(cacheFile, dbFingerprint, built)
                        databaseHolder.pruneOldGraphCaches(dateInt)
                    }
                }
                built
            } finally {
                _isLoading.value = false
            }
        }
    }

    private fun groupStopsFromRaptorData(data: RaptorSchedule): List<StopGroup> {
        val byName = LinkedHashMap<String, MutableList<Int>>(data.stopCount / 2 + 1)
        for (i in 0 until data.stopCount) {
            val key = RaptorData.normalizeStopName(data.stopNames[i])
            byName.getOrPut(key) { ArrayList(2) }.add(i)
        }
        return byName.values.map { indices ->
            val first = indices.first()
            var sumLat = 0.0
            var sumLon = 0.0
            val zones = LinkedHashSet<String>(2)
            val ids = ArrayList<String>(indices.size)
            val tramLines = LinkedHashSet<String>()
            val busLines = LinkedHashSet<String>()
            val railLines = LinkedHashSet<String>()
            for (idx in indices) {
                sumLat += data.stopLats[idx]
                sumLon += data.stopLons[idx]
                val z = data.stopZones[idx].trim().uppercase()
                if (z.isNotEmpty()) zones.add(z)
                ids.add(data.stopIds[idx])

                val pStart = data.stopPatternStart(idx)
                val pEnd = data.stopPatternEnd(idx)
                for (k in pStart until pEnd) {
                    val pIdx = data.stopPatternAt(k)
                    val line = data.patternRouteShortName[pIdx].trim()
                    if (line.isEmpty()) continue
                    when (data.patternRouteType[pIdx]) {
                        0, 900 -> tramLines.add(line)
                        2, 100, 109 -> railLines.add(line)
                        else -> busLines.add(line)
                    }
                }
            }
            fun sortLineNames(set: Set<String>): List<String> = set.sortedWith(
                compareBy<String>({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it })
            )
            val combinedLines = (sortLineNames(tramLines) + sortLineNames(busLines) + sortLineNames(railLines))
                .distinct()
            StopGroup(
                displayName = data.stopNames[first],
                primaryStopId = data.stopIds[first],
                stopIds = ids,
                zones = zones.sorted().ifEmpty { listOf("A") },
                platformCount = indices.size,
                latitude = sumLat / indices.size,
                longitude = sumLon / indices.size,
                lines = combinedLines,
                hasTram = tramLines.isNotEmpty(),
                hasBus = busLines.isNotEmpty(),
                hasRail = railLines.isNotEmpty()
            )
        }.sortedBy { it.displayName }
    }

    suspend fun searchStops(query: String, limit: Int = 25): List<StopEntity> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            val uiDb = activeUiMetaDatabase()
            if (uiDb != null && uiDb.isAvailable()) {
                return@withContext if (trimmed.isEmpty()) {
                    (uiCache?.stops ?: uiDb.getAllStops()).take(limit)
                } else {
                    uiDb.searchStopsFts(trimmed, limit)
                }
            }
            val allStops = dao.getAllStops()
            if (trimmed.isEmpty()) {
                allStops.take(limit)
            } else {
                allStops.asSequence()
                    .mapNotNull { stop ->
                        val score = TextSearchUtils.matchScore(trimmed, stop.stopName, stop.stopCode)
                        if (score > 0) stop to score else null
                    }
                    .sortedWith(compareByDescending<Pair<StopEntity, Int>> { it.second }.thenBy { it.first.stopName })
                    .take(limit)
                    .map { it.first }
                    .toList()
            }
        }

    suspend fun getAllStopGroups(): List<StopGroup> =
        cachedStopGroups?.takeIf { it.isNotEmpty() } ?: withContext(Dispatchers.IO) {
            val activeSchedule = _graph.value
            if (activeSchedule != null && activeSchedule.stopCount > 0) {
                return@withContext groupStopsFromRaptorData(activeSchedule).also { loaded ->
                    if (loaded.isNotEmpty()) cachedStopGroups = loaded
                }
            }
            val today = LocalDate.now(WARSAW_ZONE)
            val nowSec = LocalTime.now(WARSAW_ZONE).toSecondOfDay()
            val (primary, previous) = ensureDualSlotBundles(today.toEpochDay())
            val selectedSlot = DualSlotScheduleSelector.selectSlot(primary, previous, today, nowSec)
            if (selectedSlot != null) {
                activeTodaySlotKind = selectedSlot.kind
            }
            val uiStops = selectedSlot?.uiCache?.stops
                ?: uiCache?.stops
                ?: activeUiMetaDatabase()?.getAllStops()
            val stops = uiStops ?: dao.getAllStops()
            groupStopsByName(stops).also { loaded ->
                if (loaded.isNotEmpty()) cachedStopGroups = loaded
            }
        }

    /**
     * Возвращает список всех отдельных платформ (`stop_id`) с точными координатами,
     * кодом платформы, расчётным азимутом движения и списком пар `линия → направление`
     * для интерактивного конструктора «Любимых пересадок» на офлайн-карте.
     */
    suspend fun getAllStopPlatforms(): List<StopPlatformInfo> {
        cachedStopPlatforms?.takeIf { it.isNotEmpty() }?.let { return it }
        val schedule = ensureLoadedForToday() ?: return emptyList()
        return withContext(Dispatchers.Default) {
            val stopCodeById: Map<String, String> = withContext(Dispatchers.IO) {
                val rawStops = (schedule as? MmapRaptorSchedule)?.uiCache?.stops
                    ?: uiCache?.stops
                    ?: activeUiMetaDatabase()?.getAllStops()
                    ?: runCatching { dao.getAllStops() }.getOrDefault(emptyList())
                rawStops.associate { it.stopId to it.stopCode }
            }

            val result = ArrayList<StopPlatformInfo>(schedule.stopCount)
            val dirComparator = compareBy<PlatformLineDirection>(
                { it.routeShortName.toIntOrNull() ?: Int.MAX_VALUE },
                { it.routeShortName },
                { it.headsign }
            )

            for (sIdx in 0 until schedule.stopCount) {
                val lat = schedule.stopLats[sIdx]
                val lon = schedule.stopLons[sIdx]
                if (lat == 0.0 && lon == 0.0) continue

                val alightingMap = LinkedHashMap<String, PlatformLineDirection>()
                val boardingMap = LinkedHashMap<String, PlatformLineDirection>()
                var hasTram = false
                var hasBus = false
                var hasRail = false
                var sinSum = 0.0
                var cosSum = 0.0
                var bearingCount = 0
                var fallbackSin = 0.0
                var fallbackCos = 0.0
                var fallbackCount = 0

                val pStart = schedule.stopPatternStart(sIdx)
                val pEnd = schedule.stopPatternEnd(sIdx)
                for (k in pStart until pEnd) {
                    val pIdx = schedule.stopPatternAt(k)
                    val pos = schedule.stopPatternPosAt(k)
                    val pCount = schedule.patternStopCount(pIdx)
                    val line = schedule.patternRouteShortName[pIdx].trim()
                    if (line.isEmpty()) continue
                    val rType = schedule.patternRouteType[pIdx]
                    val headsign = schedule.patternHeadsign[pIdx].trim()
                    val color = schedule.patternRouteColor[pIdx]

                    when (rType) {
                        0, 900 -> hasTram = true
                        2, 100, 109 -> hasRail = true
                        else -> hasBus = true
                    }

                    val key = "${line.uppercase()}|${headsign.lowercase()}"
                    val dir = PlatformLineDirection(
                        routeShortName = line,
                        routeType = rType,
                        headsign = headsign,
                        routeColorHex = color
                    )
                    if (pos > 0) {
                        alightingMap.putIfAbsent(key, dir)
                    }
                    if (pos < pCount - 1) {
                        boardingMap.putIfAbsent(key, dir)
                        val nextStopIdx = schedule.patternStopAt(pIdx, pos + 1)
                        val bRad = computeBearingRadians(
                            lat, lon,
                            schedule.stopLats[nextStopIdx], schedule.stopLons[nextStopIdx]
                        )
                        if (bRad != null) {
                            sinSum += kotlin.math.sin(bRad)
                            cosSum += kotlin.math.cos(bRad)
                            bearingCount++
                        }
                    } else if (pos > 0) {
                        val prevStopIdx = schedule.patternStopAt(pIdx, pos - 1)
                        val bRad = computeBearingRadians(
                            schedule.stopLats[prevStopIdx], schedule.stopLons[prevStopIdx],
                            lat, lon
                        )
                        if (bRad != null) {
                            fallbackSin += kotlin.math.sin(bRad)
                            fallbackCos += kotlin.math.cos(bRad)
                            fallbackCount++
                        }
                    }
                }

                val bearingDeg: Float? = when {
                    bearingCount > 0 -> {
                        val deg = Math.toDegrees(kotlin.math.atan2(sinSum, cosSum))
                        (((deg % 360.0) + 360.0) % 360.0).toFloat()
                    }
                    fallbackCount > 0 -> {
                        val deg = Math.toDegrees(kotlin.math.atan2(fallbackSin, fallbackCos))
                        (((deg % 360.0) + 360.0) % 360.0).toFloat()
                    }
                    else -> null
                }

                val alighting = alightingMap.values.sortedWith(dirComparator)
                val boarding = boardingMap.values.sortedWith(dirComparator)
                val stopId = schedule.stopIds[sIdx]
                result.add(
                    StopPlatformInfo(
                        stopId = stopId,
                        stopName = schedule.stopNames[sIdx],
                        stopCode = stopCodeById[stopId]?.takeIf { it.isNotBlank() },
                        platformCode = schedule.stopPlatforms[sIdx],
                        latitude = lat,
                        longitude = lon,
                        zoneId = schedule.stopZones[sIdx].ifBlank { "A" },
                        hasTram = hasTram,
                        hasBus = hasBus,
                        hasRail = hasRail,
                        bearingDegrees = bearingDeg,
                        alightingDirections = alighting.ifEmpty { boarding },
                        boardingDirections = boarding.ifEmpty { alighting }
                    )
                )
            }
            cachedStopPlatforms = result
            result
        }
    }

    private fun computeBearingRadians(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double? {
        if (kotlin.math.abs(lat1 - lat2) < 1e-6 && kotlin.math.abs(lon1 - lon2) < 1e-6) return null
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = kotlin.math.sin(dLon) * kotlin.math.cos(phi2)
        val x = kotlin.math.cos(phi1) * kotlin.math.sin(phi2) -
            kotlin.math.sin(phi1) * kotlin.math.cos(phi2) * kotlin.math.cos(dLon)
        return kotlin.math.atan2(y, x)
    }

    /**
     * Поиск остановок с автоматическим объединением одинаковых по названию платформ в одну [StopGroup],
     * поддержкой польских диакритических знаков (`ó→o`, `ź/ż→z`, `ł→l`, `ą→a`, `ę→e`, `ś→s`, `ć→c`, `ń→n`)
     * и нечётким/пословным совпадением.
     */
    suspend fun searchStopGroups(query: String, limit: Int = 25): List<StopGroup> =
        withContext(Dispatchers.Default) {
            val allGroups = getAllStopGroups()
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                return@withContext allGroups
                    .sortedBy { it.displayName }
                    .take(limit)
            }
            allGroups.asSequence()
                .mapNotNull { group ->
                    val score = TextSearchUtils.matchScore(trimmed, group.displayName)
                    if (score > 0) group to score else null
                }
                .sortedWith(
                    compareByDescending<Pair<StopGroup, Int>> { it.second }
                        .thenBy { it.first.displayName }
                )
                .take(limit)
                .map { it.first }
                .toList()
        }

    companion object {
        private val WARSAW_ZONE: ZoneId = ZoneId.of("Europe/Warsaw")
        private const val RAIL_SERVICE_PREFIX = "rail_"
        private const val SKA_SERVICE_PREFIX = "ska_"

        fun evaluateScheduleValidity(
            fileExists: Boolean,
            fileSizeBytes: Long,
            stopsCount: Int,
            tripsCount: Int,
            maxCalendarEndDateYyyymmdd: Int?,
            todayYyyymmdd: Int
        ): LocalScheduleStatus {
            val hasRows = stopsCount > 0 && tripsCount > 0
            val isCurrent = maxCalendarEndDateYyyymmdd != null && maxCalendarEndDateYyyymmdd >= todayYyyymmdd
            val isReady = fileExists && fileSizeBytes > 0L && hasRows && isCurrent
            return LocalScheduleStatus(
                dbFileExists = fileExists,
                dbFileSizeBytes = fileSizeBytes,
                hasRows = hasRows,
                maxValidDateYyyymmdd = maxCalendarEndDateYyyymmdd,
                isCalendarCurrent = isCurrent,
                isReady = isReady
            )
        }

        /**
         * Строит расписание одного направления линии с полной поддержкой вариантных рейсов (*kursy wariantowe*):
         * 1. Объединяет трассы всех рейсов направления, чтобы опциональные остановки не терялись.
         * 2. Помечает опциональные остановки (`isOptionalDetour = true`), через которые проходят не все рейсы.
         * 3. Маркирует отправления с заездом или нестандартным направлением буквенным индексом (`a`, `b`, ...)
         *    и формирует легенду расшифровки для таблицы расписания остановки.
         */
        fun buildDirectionTimetable(
            dirId: Int,
            dirTrips: List<pl.poznan.pyrtransit.data.local.entity.TripEntity>,
            stByTrip: Map<String, List<StopTimeEntity>>,
            stopById: Map<String, StopEntity>,
            shapeLoader: ((String) -> List<ShapePointEntity>)? = null
        ): StaticDirectionTimetable? {
            if (dirTrips.isEmpty()) return null

            val validTripPairs = dirTrips.mapNotNull { trip ->
                val ordered = stByTrip[trip.tripId]
                    .orEmpty()
                    .filter { it.stopId in stopById }
                    .sortedBy { it.stopSequence }
                if (ordered.size < 2) null else trip to ordered
            }
            if (validTripPairs.isEmpty()) return null

            val seqFrequency = LinkedHashMap<List<String>, Int>()
            val uniqueSequences = LinkedHashMap<List<String>, List<String>>()
            val stopTripCount = HashMap<String, Int>()
            for ((_, ordered) in validTripPairs) {
                val ids = ordered.map { it.stopId }
                seqFrequency[ids] = (seqFrequency[ids] ?: 0) + 1
                uniqueSequences[ids] = ids
                for (id in ids.distinct()) {
                    stopTripCount[id] = (stopTripCount[id] ?: 0) + 1
                }
            }

            // Основной маршрут направления — самая частая последовательность остановок
            val mainStopIds = seqFrequency.entries
                .maxWithOrNull(compareBy<Map.Entry<List<String>, Int>> { it.value }.thenBy { it.key.size })
                ?.key
                ?: return null
            val mainStopSet = mainStopIds.toHashSet()
            val mergedStopIds = mainStopIds.distinct().toMutableList()

            // Встраиваем опциональные/вариантные остановки в топологически корректные позиции
            for (variantSeq in uniqueSequences.keys) {
                if (variantSeq == mainStopIds) continue
                var lastAnchorIdx = -1
                var offset = 0
                while (offset < variantSeq.size) {
                    val stopId = variantSeq[offset]
                    val existingIdx = mergedStopIds.indexOf(stopId)
                    if (existingIdx >= 0) {
                        lastAnchorIdx = existingIdx
                        offset++
                        continue
                    }
                    val insertPos = if (lastAnchorIdx >= 0) {
                        (lastAnchorIdx + 1).coerceAtMost(mergedStopIds.size)
                    } else {
                        var nextAnchorIdx = -1
                        for (j in (offset + 1) until variantSeq.size) {
                            val cand = mergedStopIds.indexOf(variantSeq[j])
                            if (cand >= 0) {
                                nextAnchorIdx = cand
                                break
                            }
                        }
                        if (nextAnchorIdx >= 0) nextAnchorIdx else mergedStopIds.size
                    }
                    mergedStopIds.add(insertPos, stopId)
                    lastAnchorIdx = insertPos
                    offset++
                }
            }

            val totalTrips = validTripPairs.size
            val mainFirstId = mainStopIds.firstOrNull()
            val mainLastId = mainStopIds.lastOrNull()
            val optionalStopIds = if (totalTrips >= 2) {
                mergedStopIds.filter { sId ->
                    val cnt = stopTripCount[sId] ?: 0
                    cnt < totalTrips && (
                        sId !in mainStopSet ||
                            (cnt * 100 < totalTrips * 85 && sId != mainFirstId && sId != mainLastId)
                        )
                }.toHashSet()
            } else {
                emptySet()
            }

            val mainHeadsign = validTripPairs
                .map { it.first.tripHeadsign.trim() }
                .filter { it.isNotEmpty() }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
                ?: stopById[mainLastId]?.stopName.orEmpty()

            val variantCodeByKey = LinkedHashMap<Pair<StaticVariantKind, String>, StaticTimetableVariantNote>()
            fun resolveVariantCode(
                kind: StaticVariantKind,
                targetLabel: String
            ): String {
                val key = kind to targetLabel
                variantCodeByKey[key]?.let { return it.code }
                val idx = variantCodeByKey.size
                val code = if (idx < 26) ('a' + idx).toString() else "v${idx + 1}"
                variantCodeByKey[key] = StaticTimetableVariantNote(code = code, kind = kind, targetLabel = targetLabel)
                return code
            }

            val departuresByStopId = HashMap<String, MutableList<StaticDepartureEntry>>()
            for ((trip, tripStops) in validTripPairs) {
                val effectiveHeadsign = trip.tripHeadsign.trim().ifEmpty {
                    stopById[tripStops.last().stopId]?.stopName ?: mainHeadsign
                }
                val optStopNames = tripStops
                    .mapNotNull { st ->
                        if (st.stopId in optionalStopIds) stopById[st.stopId]?.stopName else null
                    }
                    .distinct()

                val variantCode = when {
                    optStopNames.isNotEmpty() -> resolveVariantCode(
                        kind = StaticVariantKind.DETOUR_VIA,
                        targetLabel = optStopNames.take(2).joinToString(", ")
                    )
                    effectiveHeadsign.isNotEmpty() && !effectiveHeadsign.equals(mainHeadsign, ignoreCase = true) ->
                        resolveVariantCode(
                            kind = StaticVariantKind.VARIANT_DESTINATION,
                            targetLabel = effectiveHeadsign
                        )
                    else -> null
                }

                // Исключаем последнюю остановку рейса (только высадка)
                for (i in 0 until tripStops.lastIndex) {
                    val st = tripStops[i]
                    departuresByStopId.getOrPut(st.stopId) { ArrayList() }.add(
                        StaticDepartureEntry(
                            departureTimeSec = st.departureTimeSec,
                            isLowFloor = trip.wheelchairAccessible == 1,
                            headsign = effectiveHeadsign,
                            variantCode = variantCode
                        )
                    )
                }
            }

            val allVariantNotes = variantCodeByKey.values.toList()
            val stopTimetables = mergedStopIds.mapIndexedNotNull { index, stopId ->
                val stop = stopById[stopId] ?: return@mapIndexedNotNull null
                val deps = departuresByStopId[stopId]
                    .orEmpty()
                    .distinctBy { it.departureTimeSec }
                    .sortedBy { it.departureTimeSec }
                val usedCodes = deps.mapNotNullTo(HashSet()) { it.variantCode }
                val legendForStop = allVariantNotes.filter { it.code in usedCodes }
                StaticStopTimetable(
                    stopId = stop.stopId,
                    stopName = stop.stopName,
                    zoneId = stop.zoneId.ifBlank { "A" },
                    platformCode = stop.platformCode,
                    isTerminal = index == mergedStopIds.lastIndex && deps.isEmpty(),
                    departures = deps,
                    latitude = stop.stopLat,
                    longitude = stop.stopLon,
                    isOptionalDetour = stopId in optionalStopIds,
                    variantLegend = legendForStop
                )
            }
            if (stopTimetables.isEmpty()) return null

            val fullestWithShape = validTripPairs
                .filter { it.first.shapeId.isNotBlank() }
                .maxByOrNull { it.second.size }
            val fullestOverall = validTripPairs.maxByOrNull { it.second.size }
            val refPair = fullestWithShape ?: fullestOverall
            val shapePts = fullestWithShape?.first?.shapeId?.let { sid ->
                shapeLoader?.invoke(sid)?.map { it.lat to it.lon }
            }?.takeIf { it.size >= 2 }.orEmpty()
            val refStopCoords = refPair?.second?.mapNotNull { st ->
                val stop = stopById[st.stopId] ?: return@mapNotNull null
                if (stop.stopLat == 0.0 && stop.stopLon == 0.0) null else (stop.stopLat to stop.stopLon)
            }.orEmpty()

            return StaticDirectionTimetable(
                directionId = dirId,
                headsign = mainHeadsign,
                stops = stopTimetables,
                routeShapePoints = shapePts,
                referenceStopPoints = refStopCoords
            )
        }

        fun groupStopsByName(stops: List<StopEntity>): List<StopGroup> {
            val grouped = LinkedHashMap<String, MutableList<StopEntity>>()
            for (stop in stops) {
                val key = RaptorData.normalizeStopName(stop.stopName)
                grouped.getOrPut(key) { ArrayList(2) }.add(stop)
            }
            return grouped.values.map { list ->
                val first = list.first()
                StopGroup(
                    displayName = first.stopName.trim(),
                    primaryStopId = first.stopId,
                    stopIds = list.map { it.stopId },
                    zones = list.map { it.zoneId.trim().uppercase() }.filter { it.isNotEmpty() }.distinct().sorted(),
                    platformCount = list.size,
                    latitude = list.map { it.stopLat }.average(),
                    longitude = list.map { it.stopLon }.average()
                )
            }
        }
    }

    suspend fun getStopById(stopId: String): StopEntity? =
        withContext(Dispatchers.IO) {
            val orderedCaches = if (resolveActiveSlotKind() == ScheduleSlotKind.PREVIOUS) {
                listOfNotNull(prevUiCache, primaryUiCache)
            } else {
                listOfNotNull(primaryUiCache, prevUiCache)
            }
            orderedCaches.forEach { cache ->
                val idx = cache.stopIdToIndex[stopId]
                if (idx != null) return@withContext cache.stops[idx]
            }
            dao.getStopById(stopId)
        }

    suspend fun getShapePoints(shapeId: String): List<ShapePointEntity> =
        withContext(Dispatchers.IO) {
            if (shapeId.isBlank()) return@withContext emptyList()
            val firstDb = activeUiMetaDatabase()
            if (firstDb != null && firstDb.isAvailable()) {
                val pts = firstDb.getShapePoints(shapeId)
                if (pts.isNotEmpty()) return@withContext pts
            }
            val secondDb = fallbackUiMetaDatabase(firstDb)
            if (secondDb != null && secondDb.isAvailable()) {
                val pts = secondDb.getShapePoints(shapeId)
                if (pts.isNotEmpty()) return@withContext pts
            }
            dao.getShapePoints(shapeId)
        }

    /**
     * Возвращает координаты 1 остановки непосредственно ДО [boardingStopId] и 1 остановки
     * непосредственно ПОСЛЕ [alightingStopId] на рейсе [tripId] (для полупрозрачного контекста на карте).
     */
    suspend fun getAdjacentStopsForTrip(
        tripId: String,
        boardingStopId: String,
        alightingStopId: String
    ): Pair<Pair<Double, Double>?, Pair<Double, Double>?> {
        val candidateGraphs = listOfNotNull(_graph.value, cachedAlternateDayGraph?.second)
        for (g in candidateGraphs) {
            val tripIdx = g.findTripIndex(tripId)
            if (tripIdx < 0) continue
            val patternIdx = g.tripPatternIndex(tripIdx)
            val stopCount = g.patternStopCount(patternIdx)
            var boardPos = -1
            var alightPos = -1
            for (pos in 0 until stopCount) {
                val sIdx = g.patternStopAt(patternIdx, pos)
                val sId = g.stopIds[sIdx]
                if (boardPos == -1 && sId == boardingStopId) boardPos = pos
                if (boardPos != -1 && sId == alightingStopId) {
                    alightPos = pos
                    break
                }
            }
            val prev = if (boardPos > 0) {
                val pIdx = g.patternStopAt(patternIdx, boardPos - 1)
                g.stopLats[pIdx] to g.stopLons[pIdx]
            } else null
            val next = if (alightPos in 0 until stopCount - 1) {
                val nIdx = g.patternStopAt(patternIdx, alightPos + 1)
                g.stopLats[nIdx] to g.stopLons[nIdx]
            } else null
            return prev to next
        }
        return null to null
    }

    private fun matchesDayOfWeek(
        cal: pl.poznan.pyrtransit.data.local.entity.CalendarEntity,
        dayOfWeek: DayOfWeek
    ): Boolean = when (dayOfWeek) {
        DayOfWeek.MONDAY -> cal.monday
        DayOfWeek.TUESDAY -> cal.tuesday
        DayOfWeek.WEDNESDAY -> cal.wednesday
        DayOfWeek.THURSDAY -> cal.thursday
        DayOfWeek.FRIDAY -> cal.friday
        DayOfWeek.SATURDAY -> cal.saturday
        DayOfWeek.SUNDAY -> cal.sunday
    }

    suspend fun clearGraphCachesAndReload(): RaptorSchedule? {
        val hybridValid = isHybridFilesPresent() && (
            RaptorBinaryStore.validateFile(
                databaseHolder.getRaptorBinFile(),
                verifyCrc = false,
                allowFutureStart = true
            ).isValid ||
                RaptorBinaryStore.validateFile(
                    databaseHolder.getRaptorPrevBinFile(),
                    verifyCrc = false,
                    allowFutureStart = false
                ).isValid
            )
        databaseHolder.cleanupTemporaryAndJunkFiles(hybridIsValid = hybridValid)
        databaseHolder.clearGraphCaches()
        cachedAlternateDayGraph = null
        cachedRouteResults = null
        routeCache.invalidateAll()
        return reloadForToday()
    }

    fun getStorageBreakdown(): DatabaseHolder.StorageBreakdown =
        databaseHolder.computeStorageBreakdown()

    suspend fun getDatabaseCounts(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val today = LocalDate.now(WARSAW_ZONE)
        val (primary, previous) = ensureDualSlotBundles(today.toEpochDay())
        val activeSlot = DualSlotScheduleSelector.selectSlot(
            current = primary,
            previous = previous,
            searchDate = today,
            timeOfDaySec = LocalTime.now(WARSAW_ZONE).toSecondOfDay()
        ) ?: primary ?: previous
        if (activeSlot != null) {
            return@withContext activeSlot.store.numStops to activeSlot.store.numTrips
        }
        dao.getStopCount() to dao.getTripCount()
    }

    /**
     * Прямая потоковая выборка `stop_times` по активным `service_id` без `ORDER BY` temp B-tree в SQLite
     * (ускоряет первичную сборку графа RAPTOR в несколько раз — сортировка по `stopSequence` идёт на уровне рейса в памяти).
     */
    private suspend fun loadStopTimesForServicesFast(serviceIds: List<String>): List<StopTimeEntity> =
        withContext(Dispatchers.IO) {
            if (serviceIds.isEmpty()) return@withContext emptyList()
            val db = databaseHolder.database.openHelper.readableDatabase
            val result = ArrayList<StopTimeEntity>(250_000)
            for (chunk in serviceIds.chunked(500)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val sql = "SELECT st.trip_id, st.stop_sequence, st.stop_id, st.arrival_time_sec, st.departure_time_sec, st.is_on_demand " +
                    "FROM stop_times st INNER JOIN trips t ON st.trip_id = t.trip_id " +
                    "WHERE t.service_id IN ($placeholders)"
                db.query(sql, chunk.toTypedArray()).use { c ->
                    while (c.moveToNext()) {
                        result.add(
                            StopTimeEntity(
                                tripId = c.getString(0),
                                stopSequence = c.getInt(1),
                                stopId = c.getString(2),
                                arrivalTimeSec = c.getInt(3),
                                departureTimeSec = c.getInt(4),
                                isOnDemand = c.getInt(5)
                            )
                        )
                    }
                }
            }
            result
        }

    /**
     * Быстро (< 1 мс) проверяет наличие ночных отправлений `>= 24:00:00` в локальной БД SQLite,
     * чтобы автоматически отбросить устаревший бинарный кэш графа без `prev_`-рейсов.
     */
    private suspend fun hasAnyOvernightStopTimeFast(): Boolean = withContext(Dispatchers.IO) {
        val db = databaseHolder.database.openHelper.readableDatabase
        val nightSql = "SELECT 1 FROM routes r " +
            "INNER JOIN trips t ON t.route_id = r.route_id " +
            "INNER JOIN stop_times st ON st.trip_id = t.trip_id " +
            "WHERE (r.short_name BETWEEN '200' AND '299') " +
            "AND (st.departure_time_sec >= 86400 OR st.arrival_time_sec >= 86400) LIMIT 1"
        db.query(nightSql).use { c ->
            if (c.moveToFirst()) return@withContext true
        }
        val fallbackSql = "SELECT 1 FROM stop_times WHERE departure_time_sec >= 86400 OR arrival_time_sec >= 86400 LIMIT 1"
        db.query(fallbackSql).use { c ->
            c.moveToFirst()
        }
    }

    /**
     * Загружает из вчерашних активных `service_id` все ночные рейсы, имеющие остановки `>= 24:00:00` (`>= 86400 сек`).
     */
    private suspend fun loadOvernightTripsAndStopTimesForServices(
        yesterdayServiceIds: List<String>
    ): Pair<List<pl.poznan.pyrtransit.data.local.entity.TripEntity>, List<StopTimeEntity>> =
        withContext(Dispatchers.IO) {
            if (yesterdayServiceIds.isEmpty()) return@withContext emptyList<pl.poznan.pyrtransit.data.local.entity.TripEntity>() to emptyList()
            val db = databaseHolder.database.openHelper.readableDatabase
            val overnightTripIds = ArrayList<String>(256)
            for (chunk in yesterdayServiceIds.chunked(500)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val sql = "SELECT DISTINCT t.trip_id " +
                    "FROM trips t " +
                    "INNER JOIN stop_times st ON st.trip_id = t.trip_id " +
                    "WHERE t.service_id IN ($placeholders) " +
                    "AND (st.departure_time_sec >= 86400 OR st.arrival_time_sec >= 86400)"
                db.query(sql, chunk.toTypedArray()).use { c ->
                    while (c.moveToNext()) {
                        overnightTripIds.add(c.getString(0))
                    }
                }
            }
            if (overnightTripIds.isEmpty()) {
                return@withContext emptyList<pl.poznan.pyrtransit.data.local.entity.TripEntity>() to emptyList()
            }
            val trips = overnightTripIds.chunked(500).flatMap { dao.getTripsByIds(it) }
            val stopTimes = ArrayList<StopTimeEntity>(overnightTripIds.size * 30)
            for (chunk in overnightTripIds.chunked(500)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val stSql = "SELECT trip_id, stop_sequence, stop_id, arrival_time_sec, departure_time_sec, is_on_demand " +
                    "FROM stop_times WHERE trip_id IN ($placeholders)"
                db.query(stSql, chunk.toTypedArray()).use { c ->
                    while (c.moveToNext()) {
                        stopTimes.add(
                            StopTimeEntity(
                                tripId = c.getString(0),
                                stopSequence = c.getInt(1),
                                stopId = c.getString(2),
                                arrivalTimeSec = c.getInt(3),
                                departureTimeSec = c.getInt(4),
                                isOnDemand = c.getInt(5)
                            )
                        )
                    }
                }
            }
            trips to stopTimes
        }

    /**
     * Разрешает активные `service_id` на дату [date] НЕЗАВИСИМО для ZTM (автобусы/трамваи)
     * и для электричек (`rail_*`). Если у одного из источников календарь начинается завтра
     * или устарел, его fallback срабатывает независимо и не глушится вторым источником!
     */
    private suspend fun resolveActiveServicesForDate(
        date: LocalDate,
        dayTypeOverride: TimetableDayType? = null
    ): List<String> {
        val dateInt = ServiceCalendarResolver.toYyyymmdd(date)
        val calendars = dao.getAllCalendars()
        val calendarDates = dao.getCalendarDatesForDate(dateInt)
        val exactActive = ServiceCalendarResolver.resolveActiveServiceIds(
            date = date,
            calendars = calendars,
            calendarDatesForDate = calendarDates
        )

        val ztmActive = exactActive.filterNot {
            it.startsWith(RAIL_SERVICE_PREFIX) || it.startsWith(SKA_SERVICE_PREFIX)
        }.toMutableSet()
        val railActive = exactActive.filter { it.startsWith(RAIL_SERVICE_PREFIX) }.toMutableSet()
        val skaActive = exactActive.filter { it.startsWith(SKA_SERVICE_PREFIX) }.toMutableSet()

        if (ztmActive.isEmpty()) {
            val ztmCalendars = calendars.filterNot {
                it.serviceId.startsWith(RAIL_SERVICE_PREFIX) || it.serviceId.startsWith(SKA_SERVICE_PREFIX)
            }
            val byDay = ztmCalendars.filter { cal ->
                when (dayTypeOverride) {
                    TimetableDayType.WEEKDAY -> cal.monday || cal.tuesday || cal.wednesday || cal.thursday || cal.friday
                    TimetableDayType.SATURDAY -> cal.saturday
                    TimetableDayType.SUNDAY -> cal.sunday
                    else -> matchesDayOfWeek(cal, date.dayOfWeek)
                }
            }.map { it.serviceId }
            ztmActive.addAll(byDay.ifEmpty { ztmCalendars.map { it.serviceId } })
        }

        if (skaActive.isEmpty()) {
            val skaCalendars = calendars.filter { it.serviceId.startsWith(SKA_SERVICE_PREFIX) }
            if (skaCalendars.isNotEmpty()) {
                val byDay = skaCalendars.filter { cal ->
                    when (dayTypeOverride) {
                        TimetableDayType.WEEKDAY -> cal.monday || cal.tuesday || cal.wednesday || cal.thursday || cal.friday
                        TimetableDayType.SATURDAY -> cal.saturday
                        TimetableDayType.SUNDAY -> cal.sunday
                        else -> matchesDayOfWeek(cal, date.dayOfWeek)
                    }
                }.map { it.serviceId }
                skaActive.addAll(byDay.ifEmpty { skaCalendars.map { it.serviceId } })
            }
        }

        if (railActive.isEmpty()) {
            val railCalendars = calendars.filter { it.serviceId.startsWith(RAIL_SERVICE_PREFIX) }
            val byCal = railCalendars.filter { cal ->
                when (dayTypeOverride) {
                    TimetableDayType.WEEKDAY -> cal.monday || cal.tuesday || cal.wednesday || cal.thursday || cal.friday
                    TimetableDayType.SATURDAY -> cal.saturday
                    TimetableDayType.SUNDAY -> cal.sunday
                    else -> matchesDayOfWeek(cal, date.dayOfWeek)
                }
            }.map { it.serviceId }
            railActive.addAll(byCal)
            if (railActive.isEmpty()) {
                for (delta in listOf(7L, -7L, 1L, -1L)) {
                    val probeDate = date.plusDays(delta)
                    val probeDates = dao.getCalendarDatesForDate(ServiceCalendarResolver.toYyyymmdd(probeDate))
                    val probeRail = probeDates
                        .filter { it.serviceId.startsWith(RAIL_SERVICE_PREFIX) && it.exceptionType == ServiceCalendarResolver.EXCEPTION_ADDED }
                        .map { it.serviceId }
                    if (probeRail.isNotEmpty()) {
                        railActive.addAll(probeRail)
                        break
                    }
                }
            }
            // Надёжный глобальный fallback для электричек (если устройство офлайн > 7 дней или даты сдвинулись):
            // выбираем ближайшую доступную дату в calendar_dates (с приоритетом того же дня недели)
            if (railActive.isEmpty()) {
                val availableDates = dao.getDistinctRailCalendarDates()
                    .mapNotNull { ymd ->
                        runCatching { LocalDate.of(ymd / 10_000, (ymd / 100) % 100, ymd % 100) to ymd }.getOrNull()
                    }
                if (availableDates.isNotEmpty()) {
                    val matchingDow = availableDates.filter { (d, _) ->
                        when (dayTypeOverride) {
                            TimetableDayType.WEEKDAY -> d.dayOfWeek.value in 1..5
                            TimetableDayType.SATURDAY -> d.dayOfWeek == DayOfWeek.SATURDAY
                            TimetableDayType.SUNDAY -> d.dayOfWeek == DayOfWeek.SUNDAY
                            else -> d.dayOfWeek == date.dayOfWeek
                        }
                    }
                    val pool = matchingDow.ifEmpty { availableDates }
                    val nearestYmd = pool.minByOrNull { (d, _) ->
                        kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(date, d))
                    }?.second
                    if (nearestYmd != null) {
                        val fallbackRail = dao.getCalendarDatesForDate(nearestYmd)
                            .filter { it.serviceId.startsWith(RAIL_SERVICE_PREFIX) && it.exceptionType == ServiceCalendarResolver.EXCEPTION_ADDED }
                            .map { it.serviceId }
                        railActive.addAll(fallbackRail)
                    }
                }
            }
            if (railActive.isEmpty() && railCalendars.isNotEmpty()) {
                railActive.addAll(railCalendars.map { it.serviceId })
            }
        }

        return (ztmActive + railActive + skaActive).toList()
    }

    /**
     * Возвращает маршруты, курсирующие в указанный день [date].
     * Для пригородных поездов (`routeType` 2/100/109 или `rail_*`) линии сохраняются в списке
     * даже если конкретная ветка ходит только по будням, чтобы вкладка «Поезда» не пустела.
     */
    suspend fun getAllRoutesSorted(date: LocalDate = LocalDate.now(WARSAW_ZONE)): List<RouteEntity> = withContext(Dispatchers.IO) {
        val today = LocalDate.now(WARSAW_ZONE)
        val timeOfDaySec = if (date == today) LocalTime.now(WARSAW_ZONE).toSecondOfDay() else null
        val (primary, previous) = ensureDualSlotBundles(today.toEpochDay())
        val chosen = DualSlotScheduleSelector.selectSlot(primary, previous, date, timeOfDaySec)
        chosen?.let { slot ->
            val store = slot.store
            val cache = slot.uiCache
            val dayOffset = store.dayOffsetFor(date).coerceIn(0, 63)
            val activeRouteIds = HashSet<String>(cache.routesUi.size)
            for (p in 0 until store.numPatterns) {
                val tStart = store.patternTripStart(p)
                val tEnd = store.patternTripEnd(p)
                var hasActive = false
                for (t in tStart until tEnd) {
                    if (store.isTripActiveOnDayOffset(t, dayOffset)) {
                        hasActive = true
                        break
                    }
                }
                if (hasActive) {
                    cache.routeUiByIdx.getOrNull(store.patternRouteUiIdx(p))?.let { rui ->
                        activeRouteIds.add(rui.routeId)
                    }
                }
            }
            val uiDbForSlot = if (slot.kind == ScheduleSlotKind.PREVIOUS && prevUiMetaDatabase?.isAvailable() == true) {
                prevUiMetaDatabase
            } else {
                uiMetaDatabase
            }
            val distinct = uiDbForSlot?.getDistinctRoutes()?.takeIf { it.isNotEmpty() }
                ?: cache.routesUi
                    .distinctBy { it.routeId }
                    .map { rui ->
                        RouteEntity(
                            routeId = rui.routeId,
                            agencyId = rui.agency,
                            shortName = rui.shortName,
                            longName = rui.longName,
                            routeType = rui.routeType,
                            routeColor = rui.color,
                            routeTextColor = rui.textColor
                        )
                    }
            val filtered = if (activeRouteIds.isNotEmpty()) {
                distinct.filter { route ->
                    val isRail = route.routeType == 2 || route.routeType == 100 || route.routeType == 109 || route.routeId.startsWith(RAIL_SERVICE_PREFIX)
                    route.routeId in activeRouteIds || isRail
                }
            } else {
                distinct
            }
            return@withContext deduplicateAndSortRoutes(filtered)
        }

        val activeServices = resolveActiveServicesForDate(date)

        val activeRouteIds = if (activeServices.isNotEmpty()) {
            activeServices.chunked(500).flatMap { chunk ->
                dao.getActiveRouteIdsForServices(chunk)
            }.toHashSet()
        } else {
            emptySet()
        }

        val allRoutes = dao.getAllRoutes()
        val filtered = if (activeRouteIds.isNotEmpty()) {
            allRoutes.filter { route ->
                val isRail = route.routeType == 2 ||
                    route.routeType == 100 ||
                    route.routeType == 109 ||
                    route.routeId.startsWith(RAIL_SERVICE_PREFIX)
                route.routeId in activeRouteIds || isRail
            }
        } else {
            allRoutes
        }

        deduplicateAndSortRoutes(filtered)
    }

    private fun deduplicateAndSortRoutes(filtered: List<RouteEntity>): List<RouteEntity> {
        val deduped = LinkedHashMap<String, RouteEntity>(filtered.size)
        val orderedCandidates = filtered.sortedWith(
            compareBy<RouteEntity>(
                { if (it.routeId.startsWith(SKA_SERVICE_PREFIX)) 1 else 0 },
                { it.routeType },
                { it.shortName.toIntOrNull() ?: Int.MAX_VALUE },
                { it.shortName }
            )
        )
        for (route in orderedCandidates) {
            val isRail = route.routeType == 2 ||
                route.routeType == 100 ||
                route.routeType == 109 ||
                route.routeId.startsWith(RAIL_SERVICE_PREFIX)
            val categoryKey = when {
                route.routeType == 0 || route.routeType == 900 -> "TRAM"
                isRail -> "RAIL"
                else -> "BUS"
            }
            val key = "$categoryKey|${route.shortName.trim().uppercase()}"
            if (key !in deduped) {
                deduped[key] = route
            }
        }

        return deduped.values.sortedWith(
            compareBy<RouteEntity>(
                { it.routeType },
                { it.shortName.toIntOrNull() ?: Int.MAX_VALUE },
                { it.shortName }
            )
        )
    }

    suspend fun loadStaticTimetableForRoute(
        route: RouteEntity,
        dayType: TimetableDayType
    ): List<StaticDirectionTimetable> = withContext(Dispatchers.IO) {
        val today = LocalDate.now(WARSAW_ZONE)
        val targetDate = when (dayType) {
            TimetableDayType.TODAY -> today
            TimetableDayType.WEEKDAY -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.WEDNESDAY))
            TimetableDayType.SATURDAY -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
            TimetableDayType.SUNDAY -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        }

        val timeOfDaySec = if (dayType == TimetableDayType.TODAY) LocalTime.now(WARSAW_ZONE).toSecondOfDay() else null
        val (primary, previous) = ensureDualSlotBundles(today.toEpochDay())
        val chosen = DualSlotScheduleSelector.selectSlot(primary, previous, targetDate, timeOfDaySec)
        chosen?.let { slot ->
            val uiDbForSlot = if (slot.kind == ScheduleSlotKind.PREVIOUS && prevUiMetaDatabase?.isAvailable() == true) {
                prevUiMetaDatabase
            } else {
                uiMetaDatabase
            }
            return@withContext loadStaticTimetableFromBinaryStore(
                store = slot.store,
                cache = slot.uiCache,
                route = route,
                targetDate = targetDate,
                uiDb = uiDbForSlot
            )
        }
        val activeServices = resolveActiveServicesForDate(targetDate, dayTypeOverride = dayType)

        if (activeServices.isEmpty()) return@withContext emptyList()

        val trips = activeServices.chunked(500).flatMap { chunk ->
            dao.getTripsForRouteAndServices(route.routeId, chunk)
        }
        if (trips.isEmpty()) return@withContext emptyList()

        val stopTimes = trips.map { it.tripId }.chunked(500).flatMap { chunk ->
            dao.getStopTimesForTrips(chunk)
        }
        val stopById = dao.getAllStops().associateBy { it.stopId }
        val stByTrip = stopTimes.groupBy { it.tripId }

        val isRailRoute = route.routeType == 2 ||
            route.routeType == 100 ||
            route.routeType == 109 ||
            route.routeId.startsWith(RAIL_SERVICE_PREFIX)

        // Для ж/д линий (REG, KW, PKM1..5) один direction_id часто объединяет десятки разных веток —
        // группируем их по конечному направлению (headsign), чтобы не терялись станции и рейсы
        val groupedDirections: List<Pair<Int, List<pl.poznan.pyrtransit.data.local.entity.TripEntity>>> =
            if (isRailRoute) {
                trips.groupBy { trip ->
                    val hs = trip.tripHeadsign.trim()
                    if (hs.isNotEmpty()) {
                        hs
                    } else {
                        val lastStopId = stByTrip[trip.tripId]?.maxByOrNull { it.stopSequence }?.stopId
                        stopById[lastStopId]?.stopName ?: "→"
                    }
                }
                    .entries
                    .sortedWith(
                        compareByDescending<Map.Entry<String, List<pl.poznan.pyrtransit.data.local.entity.TripEntity>>> { it.value.size }
                            .thenBy { it.key }
                    )
                    .mapIndexed { idx, entry -> idx to entry.value }
            } else {
                trips.groupBy { it.directionId }
                    .entries
                    .sortedBy { it.key }
                    .map { it.key to it.value }
            }

        val neededShapeIds = groupedDirections.mapNotNull { (_, dirTrips) ->
            dirTrips
                .filter { it.shapeId.isNotBlank() }
                .maxByOrNull { stByTrip[it.tripId]?.size ?: 0 }
                ?.shapeId
        }.distinct()
        val shapePointsByShapeId = HashMap<String, List<ShapePointEntity>>(neededShapeIds.size)
        for (sid in neededShapeIds) {
            val uiDb = uiMetaDatabase
            val pts = if (uiDb != null && uiDb.isAvailable()) {
                uiDb.getShapePoints(sid).ifEmpty { dao.getShapePoints(sid) }
            } else {
                dao.getShapePoints(sid)
            }
            if (pts.isNotEmpty()) {
                shapePointsByShapeId[sid] = pts
            }
        }

        groupedDirections.mapNotNull { (dirId, dirTrips) ->
            buildDirectionTimetable(
                dirId = dirId,
                dirTrips = dirTrips,
                stByTrip = stByTrip,
                stopById = stopById,
                shapeLoader = { sid -> shapePointsByShapeId[sid].orEmpty() }
            )
        }
    }

    /**
     * Читает статическое расписание линии напрямую из CSR-секций `raptor_engine.bin`
     * (`patternTripOffsets`, `tripServiceMasks`, `stopTimesDelta`), выделяя *kursy wariantowe*
     * для рейсов, чей `patternIdx` отличается от основного паттерна направления.
     */
    private fun loadStaticTimetableFromBinaryStore(
        store: RaptorBinaryStore,
        cache: UiMetaCache,
        route: RouteEntity,
        targetDate: LocalDate,
        uiDb: UiMetaDatabase? = uiMetaDatabase
    ): List<StaticDirectionTimetable> {
        val dayOffset = store.dayOffsetFor(targetDate).coerceIn(0, 63)
        data class PatternTrips(val patternIdx: Int, val headsign: String, val trips: List<Int>)

        fun routeCategory(routeType: Int, routeId: String): Int = when {
            routeType == 0 || routeType == 900 -> 0
            routeType == 2 || routeType == 100 || routeType == 109 || routeId.startsWith(RAIL_SERVICE_PREFIX) -> 2
            else -> 3
        }

        val targetShortNorm = route.shortName.trim()
        val targetCat = routeCategory(route.routeType, route.routeId)

        fun collectPatterns(matchByShortName: Boolean): ArrayList<PatternTrips> {
            val out = ArrayList<PatternTrips>()
            for (p in 0 until store.numPatterns) {
                val rui = cache.routeUiByIdx.getOrNull(store.patternRouteUiIdx(p)) ?: continue
                val matches = if (!matchByShortName) {
                    rui.routeId == route.routeId
                } else {
                    targetShortNorm.isNotEmpty() &&
                        rui.shortName.trim().equals(targetShortNorm, ignoreCase = true) &&
                        routeCategory(rui.routeType, rui.routeId) == targetCat
                }
                if (!matches) continue
                val tStart = store.patternTripStart(p)
                val tEnd = store.patternTripEnd(p)
                val activeTrips = ArrayList<Int>()
                for (t in tStart until tEnd) {
                    if (store.isTripActiveOnDayOffset(t, dayOffset)) {
                        activeTrips.add(t)
                    }
                }
                if (activeTrips.isEmpty()) continue
                val hs = rui.headsign.ifBlank {
                    val pCount = store.patternStopCount(p)
                    if (pCount > 0) cache.stopNames[store.patternStopAt(p, pCount - 1)] else "→"
                }
                out.add(PatternTrips(p, hs, activeTrips))
            }
            return out
        }

        val matchingPatterns = collectPatterns(matchByShortName = false)
            .ifEmpty { collectPatterns(matchByShortName = true) }
        if (matchingPatterns.isEmpty()) return emptyList()

        // Группируем по конечному направлению (или по 2 главным направлениям для городских линий)
        val byHeadsign = matchingPatterns.groupBy { RaptorData.normalizeStopName(it.headsign) }
            .values
            .sortedByDescending { grp -> grp.sumOf { it.trips.size } }

        return byHeadsign.mapIndexedNotNull { dirIdx, group ->
            val mainPattern = group.maxByOrNull { it.trips.size } ?: return@mapIndexedNotNull null
            val mainStopsCount = store.patternStopCount(mainPattern.patternIdx)
            val mainStopIds = List(mainStopsCount) { pos -> store.patternStopAt(mainPattern.patternIdx, pos) }
            val mainStopSet = mainStopIds.toHashSet()

            // Назначаем буквенные коды вариантным паттернам (kursy wariantowe)
            val variantCodes = HashMap<Int, String>()
            var codeIdx = 0
            for (pt in group) {
                if (pt.patternIdx != mainPattern.patternIdx) {
                    val code = ('a' + (codeIdx % 26)).toString()
                    variantCodes[pt.patternIdx] = code
                    codeIdx++
                }
            }

            // Собираем объединённый список остановок направления (основная трасса + вариантные заезды топологически)
            val orderedStopIndices = ArrayList<Int>(mainStopIds)
            val optionalStopIndices = HashSet<Int>()
            for (pt in group) {
                if (pt.patternIdx == mainPattern.patternIdx) continue
                val pCount = store.patternStopCount(pt.patternIdx)
                var lastAnchorIdx = -1
                for (pos in 0 until pCount) {
                    val sIdx = store.patternStopAt(pt.patternIdx, pos)
                    val existingIdx = orderedStopIndices.indexOf(sIdx)
                    if (existingIdx >= 0) {
                        lastAnchorIdx = existingIdx
                        continue
                    }
                    val insertPos = if (lastAnchorIdx >= 0) {
                        (lastAnchorIdx + 1).coerceAtMost(orderedStopIndices.size)
                    } else {
                        var nextAnchorIdx = -1
                        for (j in (pos + 1) until pCount) {
                            val cand = orderedStopIndices.indexOf(store.patternStopAt(pt.patternIdx, j))
                            if (cand >= 0) {
                                nextAnchorIdx = cand
                                break
                            }
                        }
                        if (nextAnchorIdx >= 0) nextAnchorIdx else orderedStopIndices.size
                    }
                    orderedStopIndices.add(insertPos, sIdx)
                    optionalStopIndices.add(sIdx)
                    lastAnchorIdx = insertPos
                }
            }

            // Собираем отправления для каждой остановки из stopTimesDelta
            val stopEntriesMap = HashMap<Int, MutableList<StaticDepartureEntry>>(orderedStopIndices.size)
            for (pt in group) {
                val p = pt.patternIdx
                val vCode = variantCodes[p]
                val pCount = store.patternStopCount(p)
                for (pos in 0 until pCount - 1) {
                    val sIdx = store.patternStopAt(p, pos)
                    val list = stopEntriesMap.getOrPut(sIdx) { ArrayList() }
                    for (t in pt.trips) {
                        val depSec = store.tripDepartureSec(t, pos)
                        list.add(
                            StaticDepartureEntry(
                                departureTimeSec = depSec,
                                isLowFloor = true,
                                headsign = pt.headsign,
                                variantCode = vCode
                            )
                        )
                    }
                }
            }

            val variantNotes = group.mapNotNull { pt ->
                val code = variantCodes[pt.patternIdx] ?: return@mapNotNull null
                val pCount = store.patternStopCount(pt.patternIdx)
                val firstStop = if (pCount > 0) cache.stopNames[store.patternStopAt(pt.patternIdx, 0)] else ""
                val lastStop = if (pCount > 0) cache.stopNames[store.patternStopAt(pt.patternIdx, pCount - 1)] else pt.headsign
                val isDestVariant = RaptorData.normalizeStopName(lastStop) != RaptorData.normalizeStopName(mainPattern.headsign)
                StaticTimetableVariantNote(
                    code = code,
                    kind = if (isDestVariant) StaticVariantKind.VARIANT_DESTINATION else StaticVariantKind.DETOUR_VIA,
                    targetLabel = if (isDestVariant) lastStop else firstStop
                )
            }

            val mainLastStopIdx = mainStopIds.lastOrNull()
            val stopTimetables = orderedStopIndices.mapIndexed { idx, sIdx ->
                val st = cache.stops[sIdx]
                val deps = (stopEntriesMap[sIdx] ?: emptyList())
                    .distinctBy { it.departureTimeSec }
                    .sortedBy { it.departureTimeSec }
                val usedCodes = deps.mapNotNull { it.variantCode }.toHashSet()
                StaticStopTimetable(
                    stopId = st.stopId,
                    stopName = st.stopName,
                    zoneId = st.zoneId,
                    platformCode = st.platformCode,
                    isTerminal = (sIdx == mainLastStopIdx || idx == orderedStopIndices.lastIndex) && deps.isEmpty(),
                    departures = deps,
                    latitude = st.stopLat,
                    longitude = st.stopLon,
                    isOptionalDetour = sIdx in optionalStopIndices,
                    variantLegend = variantNotes.filter { it.code in usedCodes }
                )
            }

            // Выбираем эталонный активный рейс направления: с наибольшим числом остановок (без склейки веток)
            val patternsWithMeta = group.map { pt ->
                val sCount = store.patternStopCount(pt.patternIdx)
                val sId = cache.routeUiByIdx.getOrNull(store.patternRouteUiIdx(pt.patternIdx))?.shapeId?.trim().orEmpty()
                Triple(pt, sCount, sId)
            }
            val fullestWithShape = patternsWithMeta
                .filter { it.third.isNotEmpty() }
                .maxWithOrNull(compareBy<Triple<PatternTrips, Int, String>> { it.second }.thenBy { it.first.trips.size })
            val fullestOverall = patternsWithMeta
                .maxWithOrNull(compareBy<Triple<PatternTrips, Int, String>> { it.second }.thenBy { it.first.trips.size })!!
            val shapePts = fullestWithShape?.let { (_, _, sid) ->
                (uiDb?.getShapePoints(sid)?.takeIf { it.isNotEmpty() }
                    ?: fallbackUiMetaDatabase(uiDb)?.getShapePoints(sid))
                    ?.map { it.lat to it.lon }
            }?.takeIf { it.size >= 2 }.orEmpty()
            val refPattern = fullestWithShape?.first ?: fullestOverall.first
            val refStopCoords = List(store.patternStopCount(refPattern.patternIdx)) { pos ->
                val st = cache.stops[store.patternStopAt(refPattern.patternIdx, pos)]
                st.stopLat to st.stopLon
            }.filter { it.first != 0.0 && it.second != 0.0 }

            StaticDirectionTimetable(
                directionId = dirIdx,
                headsign = mainPattern.headsign,
                stops = stopTimetables,
                routeShapePoints = shapePts,
                referenceStopPoints = refStopCoords
            )
        }
    }

    /**
     * Вычисляет для конкретного сегмента поездки:
     * 1. Альтернативные линии, которые также напрямую связывают остановку посадки и остановку высадки.
     * 2. Примерный интервал отправлений (в минутах) на этом участке в окне ±45 минут.
     */
    fun computeLegInsight(
        boardingStopId: String,
        alightingStopId: String,
        routeShortName: String,
        departureTimeSec: Int,
        tripId: String? = null,
        dayOffset: Int = 0
    ): TransitLegInsight {
        val altGraph = cachedAlternateDayGraph?.second
        val g = when {
            dayOffset > 0 && altGraph != null -> altGraph
            tripId != null && altGraph != null && altGraph.findTripIndex(tripId) >= 0 -> altGraph
            else -> _graph.value ?: altGraph
        } ?: return TransitLegInsight()
        val localDepSec = if (dayOffset > 0) (departureTimeSec - dayOffset * 86_400).coerceAtLeast(0) else departureTimeSec
        val boardSiblings = g.findSiblingStopIndices(boardingStopId)
        val alightSiblings = g.findSiblingStopIndices(alightingStopId).toHashSet()
        if (boardSiblings.isEmpty() || alightSiblings.isEmpty()) return TransitLegInsight()

        val windowStart = localDepSec - 30 * 60
        val windowEnd = localDepSec + 60 * 60

        val altLines = LinkedHashSet<String>()
        val corridorDepartures = ArrayList<Int>(32)
        val visitedPatterns = HashSet<Int>()

        for (bStopIdx in boardSiblings) {
            val pStart = g.stopPatternStart(bStopIdx)
            val pEnd = g.stopPatternEnd(bStopIdx)
            for (idx in pStart until pEnd) {
                val p = g.stopPatternAt(idx)
                if (!visitedPatterns.add(p)) continue
                val bPos = g.stopPatternPosAt(idx)
                val pStopCount = g.patternStopCount(p)

                var reachesTarget = false
                for (pos in (bPos + 1) until pStopCount) {
                    if (g.patternStopAt(p, pos) in alightSiblings) {
                        reachesTarget = true
                        break
                    }
                }
                if (!reachesTarget) continue

                val lineName = g.patternRouteShortName[p]
                val tStart = g.patternTripStart(p)
                val tEnd = g.patternTripEnd(p)
                var hasDepInWindow = false
                for (t in tStart until tEnd) {
                    if (!g.isTripActiveOnTargetDay(t)) continue
                    val dep = g.tripDepartureAt(t, bPos)
                    if (dep in windowStart..windowEnd) {
                        corridorDepartures.add(dep)
                        hasDepInWindow = true
                    }
                }
                if (hasDepInWindow && !lineName.equals(routeShortName, ignoreCase = true)) {
                    altLines.add(lineName)
                }
            }
        }

        val sortedDeps = corridorDepartures.distinct().sorted()
        val headwayMin = if (sortedDeps.size >= 2) {
            val totalSpanSec = sortedDeps.last() - sortedDeps.first()
            val avgSec = totalSpanSec / (sortedDeps.size - 1)
            ((avgSec + 30) / 60).coerceAtLeast(1)
        } else {
            null
        }

        val sortedAlts = altLines.sortedWith(
            compareBy<String>({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it })
        ).take(6)

        return TransitLegInsight(
            alternativeLines = sortedAlts,
            approxHeadwayMinutes = headwayMin
        )
    }

    /**
     * Быстро определяет, является ли линия трамвайной по текущему графу (с fallback на нумерацию Познани 1..20).
     */
    fun isRouteTram(routeShortName: String): Boolean {
        val g = _graph.value
        val norm = routeShortName.trim()
        if (g != null && norm.isNotEmpty()) {
            for (p in 0 until g.patternCount) {
                if (g.patternRouteShortName[p].equals(norm, ignoreCase = true)) {
                    return g.patternRouteType[p] == 0 || g.patternRouteType[p] == 900
                }
            }
        }
        val num = norm.toIntOrNull()
        return num != null && (num in 1..20 || num == 98)
    }

    /**
     * Возвращает направление (`headsign`) для конкретного `tripId` из графа в памяти за O(1) (для рендера всех машин на карте).
     */
    fun resolveQuickHeadsignAndType(
        tripId: String?,
        routeId: String?,
        label: String
    ): Triple<String, Boolean, String> {
        val g = _graph.value
        val fallbackLine = routeId?.trim()?.takeIf { it.isNotEmpty() }
            ?: label.substringBefore('/').trim().ifEmpty { "?" }

        if (g != null && !tripId.isNullOrBlank()) {
            val tripIdx = findTripIdxInGraph(g, tripId)
            if (tripIdx >= 0) {
                val pIdx = g.tripPatternIndex(tripIdx)
                val line = g.patternRouteShortName[pIdx].ifBlank { fallbackLine }
                val isTram = g.patternRouteType[pIdx] == 0 || g.patternRouteType[pIdx] == 900
                val headsign = g.patternHeadsign[pIdx].ifBlank {
                    val lastIdx = g.patternStopAt(pIdx, (g.patternStopCount(pIdx) - 1).coerceAtLeast(0))
                    g.stopNames[lastIdx]
                }
                return Triple(line, isTram, headsign)
            }
        }
        return Triple(fallbackLine, isRouteTram(fallbackLine), "")
    }

    /**
     * Полная информация о выбранном живом транспорте на карте:
     * линия, направление (куда едет), `shapeId` для полупрозрачной линии маршрута,
     * список остановок на трассе и текущая/следующая остановка.
     */
    fun resolveVehicleRouteSnapshot(
        tripId: String?,
        routeId: String?,
        label: String,
        currentStopId: String?,
        vehicleLat: Double,
        vehicleLon: Double,
        bearing: Float?
    ): VehicleRouteSnapshot? {
        val g = _graph.value ?: return null
        val fallbackLine = routeId?.trim()?.takeIf { it.isNotEmpty() }
            ?: label.substringBefore('/').trim().ifEmpty { "?" }

        var tripIdx = if (!tripId.isNullOrBlank()) findTripIdxInGraph(g, tripId) else -1
        var patternIdx = if (tripIdx >= 0) g.tripPatternIndex(tripIdx) else -1

        // Fallback: если tripId отсутствует в текущем графе, подбираем наиболее подходящий паттерн той же линии
        // по ближайшей остановке и совпадению азимута движения
        if (patternIdx < 0 && fallbackLine != "?") {
            var bestP = -1
            var bestScore = Double.MAX_VALUE
            for (p in 0 until g.patternCount) {
                if (!g.patternRouteShortName[p].equals(fallbackLine, ignoreCase = true)) continue
                val pStopCount = g.patternStopCount(p)
                if (pStopCount < 2) continue
                var nearestPos = 0
                var nearestDist = Double.MAX_VALUE
                for (pos in 0 until pStopCount) {
                    val sIdx = g.patternStopAt(p, pos)
                    val d = pl.poznan.pyrtransit.data.gtfs.GeoUtils.haversineMeters(
                        vehicleLat, vehicleLon, g.stopLats[sIdx], g.stopLons[sIdx]
                    )
                    if (d < nearestDist) {
                        nearestDist = d
                        nearestPos = pos
                    }
                }
                var penalty = nearestDist
                if (bearing != null && bearing.isFinite() && bearing in 0f..360f) {
                    val aIdx = g.patternStopAt(p, nearestPos.coerceAtMost(pStopCount - 2))
                    val bIdx = g.patternStopAt(p, (nearestPos + 1).coerceAtMost(pStopCount - 1))
                    val segBearing = computeBearing(g.stopLats[aIdx], g.stopLons[aIdx], g.stopLats[bIdx], g.stopLons[bIdx])
                    val diff = kotlin.math.abs(bearing.toDouble() - segBearing) % 360.0
                    val ang = if (diff > 180.0) 360.0 - diff else diff
                    if (ang > 100.0) penalty += 5_000.0
                }
                if (penalty < bestScore) {
                    bestScore = penalty
                    bestP = p
                }
            }
            if (bestP >= 0) {
                patternIdx = bestP
                val tStart = g.patternTripStart(bestP)
                if (tStart < g.patternTripEnd(bestP)) {
                    tripIdx = tStart
                }
            }
        }

        if (patternIdx < 0) return null

        val pStopCount = g.patternStopCount(patternIdx)
        val stops = ArrayList<LiveRouteStopPoint>(pStopCount)
        var currentStopPos = -1
        var nearestPos = 0
        var nearestDist = Double.MAX_VALUE

        for (pos in 0 until pStopCount) {
            val sIdx = g.patternStopAt(patternIdx, pos)
            val sId = g.stopIds[sIdx]
            val sName = g.stopNames[sIdx]
            val lat = g.stopLats[sIdx]
            val lon = g.stopLons[sIdx]
            stops.add(LiveRouteStopPoint(stopId = sId, stopName = sName, latitude = lat, longitude = lon))
            if (currentStopId != null && sId == currentStopId) {
                currentStopPos = pos
            }
            val d = pl.poznan.pyrtransit.data.gtfs.GeoUtils.haversineMeters(vehicleLat, vehicleLon, lat, lon)
            if (d < nearestDist) {
                nearestDist = d
                nearestPos = pos
            }
        }

        val resolvedCurrentPos = if (currentStopPos >= 0) currentStopPos else nearestPos
        val currentStopName = stops.getOrNull(resolvedCurrentPos)?.stopName
        val nextStopName = stops.getOrNull(resolvedCurrentPos + 1)?.stopName
        val line = g.patternRouteShortName[patternIdx].ifBlank { fallbackLine }
        val isTram = g.patternRouteType[patternIdx] == 0 || g.patternRouteType[patternIdx] == 900
        val headsign = g.patternHeadsign[patternIdx].ifBlank { stops.lastOrNull()?.stopName.orEmpty() }
        val shapeId = if (tripIdx >= 0) g.tripShapeId(tripIdx) else g.patternShapeId(patternIdx)

        return VehicleRouteSnapshot(
            routeShortName = line,
            isTram = isTram,
            headsign = headsign,
            shapeId = shapeId,
            stops = stops,
            currentStopName = currentStopName,
            nextStopName = nextStopName
        )
    }

    /**
     * Возвращает кэшированную геометрию трассы (`shape_pt_sequence`) для конкретного `trip_id`
     * (используется для вычисления направления движения, если GTFS-RT не передаёт `bearing`).
     */
    suspend fun resolveShapePointsForTrip(tripId: String?): List<Pair<Double, Double>> {
        if (tripId.isNullOrBlank()) return emptyList()
        val g = _graph.value ?: return emptyList()
        val tripIdx = VehicleUpcomingStopsResolver.findExactTripIndex(g, tripId)
        if (tripIdx < 0) return emptyList()
        val shapeId = g.tripShapeId(tripIdx)
        if (shapeId.isNotBlank()) {
            shapeCoordsCache[shapeId]?.let { cached ->
                if (cached.size >= 2) return cached
            }
            val loaded = getShapePoints(shapeId).map { it.lat to it.lon }
            if (loaded.size >= 2) {
                if (shapeCoordsCache.size > 512) shapeCoordsCache.clear()
                shapeCoordsCache[shapeId] = loaded
                return loaded
            }
        }
        val patternIdx = g.tripPatternIndex(tripIdx)
        if (patternIdx !in 0 until g.patternCount) return emptyList()
        val count = g.patternStopCount(patternIdx)
        if (count < 2) return emptyList()
        return List(count) { pos ->
            val sIdx = g.patternStopAt(patternIdx, pos)
            g.stopLats[sIdx] to g.stopLons[sIdx]
        }
    }

    /**
     * Возвращает список предстоящих остановок СТРОГО для конкретного [tripId] (без fallback на `route_id`),
     * с отсечением уже пройденных остановок и применением задержки/опережения из `trip_updates.pb`.
     * Если [tripId] не сопоставлен с офлайн-расписанием — возвращает пустой список.
     */
    fun resolveUpcomingStopsForTrip(
        tripId: String?,
        currentStopId: String?,
        currentStopSequence: Int?,
        vehicleLat: Double,
        vehicleLon: Double,
        nowTimeSec: Int = LocalTime.now(WARSAW_ZONE).toSecondOfDay()
    ): List<VehicleUpcomingStop> {
        if (tripId.isNullOrBlank()) return emptyList()
        val g = _graph.value ?: return emptyList()
        val rt = realtimeRepository
        val fallbackTripDelay = rt?.getDelayForStop(tripId = tripId, stopId = null, stopSequence = null)
        return VehicleUpcomingStopsResolver.resolveForTrip(
            schedule = g,
            tripId = tripId,
            currentStopId = currentStopId,
            currentStopSequence = currentStopSequence,
            vehicleLat = vehicleLat,
            vehicleLon = vehicleLon,
            nowTimeSec = nowTimeSec,
            delayForStop = { stopId, stopSeq ->
                rt?.getDelayForStop(tripId = tripId, stopId = stopId, stopSequence = stopSeq)
            },
            fallbackTripDelaySec = fallbackTripDelay
        )
    }

    private fun findTripIdxInGraph(g: RaptorSchedule, tripId: String): Int {
        val direct = g.findTripIndex(tripId)
        if (direct >= 0) return direct
        if (g is RaptorData) {
            val core = tripId.substringAfter('_', "")
            if (core.isNotEmpty()) {
                for (i in 0 until g.tripCount) {
                    if (g.tripIds[i].substringAfter('_', "") == core) return i
                }
            }
        }
        return -1
    }

    /**
     * Строит табло остановки (список обслуживающих маршрутов + виртуальное табло ближайших отправлений с GTFS-RT)
     * для объединённого кластера платформ остановки (или конкретного списка [targetStopIdsOverride]).
     */
    suspend fun loadStopVirtualBoard(
        stopId: String,
        includeAllSiblingPlatforms: Boolean = true,
        targetStopIdsOverride: List<String>? = null,
        windowMinutes: Int = StopVirtualBoardBuilder.DEFAULT_WINDOW_MINUTES,
        maxDepartures: Int = StopVirtualBoardBuilder.DEFAULT_MAX_DEPARTURES,
        routeShortNameFilter: String? = null
    ): StopVirtualBoard? = withContext(Dispatchers.Default) {
        val schedule = ensureLoadedForToday() ?: return@withContext null
        val allPlatforms = getAllStopPlatforms()
        val primary = allPlatforms.firstOrNull { it.stopId == stopId } ?: return@withContext null

        val targetPlatforms = if (!targetStopIdsOverride.isNullOrEmpty()) {
            val wanted = targetStopIdsOverride.toHashSet()
            allPlatforms.filter { it.stopId in wanted }.ifEmpty { listOf(primary) }
        } else if (includeAllSiblingPlatforms) {
            val normTargetName = RaptorData.normalizeStopName(primary.stopName)
            allPlatforms.filter { cand ->
                RaptorData.normalizeStopName(cand.stopName) == normTargetName &&
                    pl.poznan.pyrtransit.data.gtfs.GeoUtils.haversineMeters(
                        primary.latitude, primary.longitude,
                        cand.latitude, cand.longitude
                    ) <= StopVirtualBoardBuilder.SAME_NAME_CLUSTER_RADIUS_METERS
            }.ifEmpty { listOf(primary) }
        } else {
            listOf(primary)
        }
        val platformLabelsByStopId = targetPlatforms.associate { p ->
            p.stopId to (p.stopCode?.takeIf { it.isNotBlank() } ?: p.platformCode)
        }
        val mergedZones = targetPlatforms
            .map { it.zoneId.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .ifEmpty { listOf("A") }

        val today = LocalDate.now(WARSAW_ZONE)
        val nowTimeSec = LocalTime.now(WARSAW_ZONE).toSecondOfDay()
        val overnightComplement = if (nowTimeSec < 5 * 3600) {
            buildPrevOvernightGraphForDate(today)
        } else {
            null
        }
        val rt = realtimeRepository
        val liveVehicles = rt?.vehicles?.value.orEmpty()

        StopVirtualBoardBuilder.build(
            schedule = schedule,
            primaryPlatform = primary,
            targetStopIds = targetPlatforms.map { it.stopId },
            platformLabelsByStopId = platformLabelsByStopId,
            siblingPlatformCount = targetPlatforms.size.coerceAtLeast(1),
            includeAllSiblingPlatforms = targetPlatforms.size > 1,
            nowTimeSec = nowTimeSec,
            delayProvider = { tripId, sId, stopSeq ->
                rt?.getDelayForStop(tripId = tripId, stopId = sId, stopSequence = stopSeq)
            },
            vehicles = liveVehicles,
            overnightSchedule = overnightComplement,
            windowMinutes = windowMinutes,
            maxDepartures = maxDepartures,
            zonesOverride = mergedZones,
            routeShortNameFilter = routeShortNameFilter
        )
    }

    private fun computeBearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = kotlin.math.sin(dLon) * kotlin.math.cos(phi2)
        val x = kotlin.math.cos(phi1) * kotlin.math.sin(phi2) -
            kotlin.math.sin(phi1) * kotlin.math.cos(phi2) * kotlin.math.cos(dLon)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }
}

data class LiveRouteStopPoint(
    val stopId: String,
    val stopName: String,
    val latitude: Double,
    val longitude: Double
)

data class VehicleRouteSnapshot(
    val routeShortName: String,
    val isTram: Boolean,
    val headsign: String,
    val shapeId: String,
    val stops: List<LiveRouteStopPoint>,
    val currentStopName: String?,
    val nextStopName: String?
)

data class TransitLegInsight(
    val alternativeLines: List<String> = emptyList(),
    val approxHeadwayMinutes: Int? = null
)

enum class TimetableDayType {
    TODAY,
    WEEKDAY,
    SATURDAY,
    SUNDAY
}

enum class StaticVariantKind {
    DETOUR_VIA,
    VARIANT_DESTINATION
}

@Immutable
data class StaticTimetableVariantNote(
    val code: String,
    val kind: StaticVariantKind,
    val targetLabel: String
)

@Immutable
data class StaticDepartureEntry(
    val departureTimeSec: Int,
    val isLowFloor: Boolean,
    val headsign: String,
    val variantCode: String? = null
)

@Immutable
data class StaticStopTimetable(
    val stopId: String,
    val stopName: String,
    val zoneId: String,
    val platformCode: String,
    val isTerminal: Boolean,
    val departures: List<StaticDepartureEntry>,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val isOptionalDetour: Boolean = false,
    val variantLegend: List<StaticTimetableVariantNote> = emptyList()
)

@Immutable
data class StaticDirectionTimetable(
    val directionId: Int,
    val headsign: String,
    val stops: List<StaticStopTimetable>,
    val routeShapePoints: List<Pair<Double, Double>> = emptyList(),
    val referenceStopPoints: List<Pair<Double, Double>> = emptyList()
)

data class ScheduleSlotStatus(
    val isPresent: Boolean,
    val isValid: Boolean,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val coversToday: Boolean = false
)

data class DualSlotStatusInfo(
    val currentSlot: ScheduleSlotStatus,
    val prevSlot: ScheduleSlotStatus,
    val activeSlotForToday: ScheduleSlotKind?
)

data class LocalScheduleStatus(
    val dbFileExists: Boolean,
    val dbFileSizeBytes: Long,
    val hasRows: Boolean,
    val maxValidDateYyyymmdd: Int?,
    val isCalendarCurrent: Boolean,
    val isReady: Boolean
)

data class CachedRouteResults(
    val request: RouteSearchRequest,
    val tripSettings: pl.poznan.pyrtransit.domain.model.TripSettings,
    val journeys: List<TransitJourney>,
    val searchDurationMs: Long,
    val referenceNowSec: Int,
    val loadedDayOffset: Int,
    val maxDayOffset: Int,
    val noMoreEarlier: Boolean,
    val noMoreLater: Boolean,
    val originLat: Double,
    val originLon: Double,
    val gtfsGraphVersionHash: Long = 0L,
    val cachedAtEpochMs: Long = System.currentTimeMillis(),
    val realtimeFeedTimestampMs: Long = 0L,
    val containsRealtimeData: Boolean = false
)
