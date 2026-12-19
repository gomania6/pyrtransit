package pl.poznan.pyrtransit.ui.home

import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.time.TransitTime
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.local.QuickDestination
import pl.poznan.pyrtransit.data.local.QuickDestinationSlot
import pl.poznan.pyrtransit.data.local.RecentPlace
import pl.poznan.pyrtransit.data.local.RecentPlaceType
import pl.poznan.pyrtransit.data.local.RecentStopEntry
import pl.poznan.pyrtransit.data.local.SavedPlace
import pl.poznan.pyrtransit.data.local.TripHistoryEntry
import pl.poznan.pyrtransit.data.location.AddressSearchProvider
import pl.poznan.pyrtransit.data.location.CoordinateParser
import pl.poznan.pyrtransit.data.location.GpsReadiness
import pl.poznan.pyrtransit.data.location.LocationProvider
import pl.poznan.pyrtransit.data.location.ReverseGeocoder
import pl.poznan.pyrtransit.data.location.StrictLocationResult
import pl.poznan.pyrtransit.data.location.UserLocation
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import java.io.File
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.domain.model.AddressResult
import pl.poznan.pyrtransit.domain.model.NearbyStopBoard
import pl.poznan.pyrtransit.domain.model.PlannedTime
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.RouteSearchRequest
import pl.poznan.pyrtransit.domain.model.StopGroup
import pl.poznan.pyrtransit.domain.model.TimeQueryMode
import pl.poznan.pyrtransit.domain.navigation.NavigationState
import pl.poznan.pyrtransit.domain.navigation.TripNavigationStateMachine
import pl.poznan.pyrtransit.domain.routing.RaptorData
import pl.poznan.pyrtransit.domain.routing.RaptorEngine
import pl.poznan.pyrtransit.domain.routing.RecentPlaceRanker
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import java.time.LocalTime
import java.time.ZoneId

enum class ActiveStopField {
    FROM,
    VIA,
    TO
}

@Immutable
data class HomeUiState(
    /** Выбранный Пункт А (`null` = текущее GPS-местоположение) */
    val fromEndpoint: RouteEndpoint? = null,
    val fromQuery: String = "",
    /** Показано ли поле промежуточной точки («Через» / `Via`) */
    val isViaVisible: Boolean = false,
    val viaEndpoint: RouteEndpoint? = null,
    val viaQuery: String = "",
    /** Выбранный Пункт Б (остановка или адрес) */
    val toEndpoint: RouteEndpoint? = null,
    val toQuery: String = "",
    val activeField: ActiveStopField? = null,
    val focusViaFieldNonce: Long = 0L,
    val focusToFieldNonce: Long = 0L,
    val matchedFrequentPlaces: List<RecentPlace> = emptyList(),
    val searchResults: List<StopGroup> = emptyList(),
    val addressResults: List<AddressResult> = emptyList(),
    val isSearchingAddresses: Boolean = false,
    val plannedTime: PlannedTime = PlannedTime(),
    val hasActiveFilters: Boolean = false,
    val excludedAgencies: Set<String> = emptySet(),

    val nearbyBoards: List<NearbyStopBoard> = emptyList(),
    val userLocation: UserLocation? = null,
    val isResolvingGpsFrom: Boolean = false,
    val isRefreshing: Boolean = false,
    val graphReady: Boolean = false,
    val scheduleCheckCompleted: Boolean = false,

    val editingSlot: QuickDestinationSlot? = null,
    val slotSearchQuery: String = "",
    val slotSearchResults: List<StopGroup> = emptyList(),
    val slotAddressResults: List<AddressResult> = emptyList(),
    val isSearchingSlotAddresses: Boolean = false
)

class HomeViewModel(
    private val transitGraphRepository: TransitGraphRepository,
    private val raptorEngine: RaptorEngine,
    private val realtimeRepository: RealtimeRepository,
    private val locationProvider: LocationProvider,
    private val preferencesRepository: PreferencesRepository,
    private val addressSearchProvider: AddressSearchProvider,
    private val reverseGeocoder: ReverseGeocoder,
    private val mapDownloader: MapDownloader,
    tripNavigationStateMachine: TripNavigationStateMachine = TripNavigationStateMachine()
) : ViewModel() {

    val activeNavigationState: StateFlow<NavigationState> = tripNavigationStateMachine.state

    fun getLocalMapFile(): File? =
        mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }

    suspend fun getAllStopGroupsForMap(): List<StopGroup> =
        transitGraphRepository.searchStopGroups("", limit = 5_000)

    suspend fun reverseGeocodeLocation(
        lat: Double,
        lon: Double,
        nearbyStops: List<StopGroup>
    ): AddressResult = reverseGeocoder.reverseGeocode(lat, lon, nearbyStops)

    suspend fun searchStopsForMapPicker(query: String): List<StopGroup> =
        transitGraphRepository.searchStopGroups(query, limit = 8)

    suspend fun searchAddressesForMapPicker(query: String): List<AddressResult> =
        addressSearchProvider.searchAddresses(query, limit = 8)

    suspend fun fetchCurrentGpsPair(): Pair<Double, Double>? {
        val fresh = (locationProvider.getStrictCurrentLocation() as? StrictLocationResult.Success)?.location
        if (fresh != null) {
            _uiState.update { it.copy(userLocation = fresh) }
            return fresh.latitude to fresh.longitude
        }
        return _uiState.value.userLocation?.let { it.latitude to it.longitude }
    }

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val realtimeStatus: StateFlow<RealtimeStatus> = realtimeRepository.status

    val quickDestinations: StateFlow<List<QuickDestination>> = preferencesRepository.quickDestinations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val customSavedPlaces: StateFlow<List<SavedPlace>> = preferencesRepository.customSavedPlaces
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favoriteStopIds: StateFlow<Set<String>> = preferencesRepository.favoriteStopIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val tripHistory: StateFlow<List<TripHistoryEntry>> = preferencesRepository.tripHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentStops: StateFlow<List<RecentStopEntry>> = preferencesRepository.recentStops
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentPlaces: StateFlow<List<RecentPlace>> = preferencesRepository.recentPlaces
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val frequentPlaces: StateFlow<List<RecentPlace>> = preferencesRepository.recentPlaces
        .map { places ->
            val nowMs = System.currentTimeMillis()
            val hour = LocalTime.now(TransitTime.WARSAW_ZONE).hour
            RecentPlaceRanker.rankFrequentPlaces(places, nowMs = nowMs, hourOfDay = hour, limit = 5)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var searchJob: Job? = null
    private var addressSearchJob: Job? = null
    private var slotSearchJob: Job? = null

    init {
        val initialReady = transitGraphRepository.isReady.value
        _uiState.update { it.copy(graphReady = initialReady) }

        // Восстанавливаем последний активный маршрут (чтобы при возврате с результатов можно было сразу его изменить)
        transitGraphRepository.activeSearchRequest.value?.let { req ->
            _uiState.update {
                it.copy(
                    fromEndpoint = req.from,
                    fromQuery = req.from?.displayName.orEmpty(),
                    isViaVisible = req.via != null,
                    viaEndpoint = req.via,
                    viaQuery = req.via?.displayName.orEmpty(),
                    toEndpoint = req.to,
                    toQuery = req.to.displayName,
                    plannedTime = req.plannedTime
                )
            }
        }
        viewModelScope.launch {
            transitGraphRepository.isReady.collect { ready ->
                _uiState.update {
                    it.copy(
                        graphReady = ready,
                        scheduleCheckCompleted = it.scheduleCheckCompleted || ready
                    )
                }
            }
        }
        viewModelScope.launch {
            transitGraphRepository.localScheduleStatus.collect { status ->
                if (status != null) {
                    val ready = status.isReady && transitGraphRepository.isReady.value
                    _uiState.update {
                        it.copy(
                            graphReady = ready,
                            scheduleCheckCompleted = true
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            transitGraphRepository.graph.collect { graph ->
                if (graph != null) {
                    val status = transitGraphRepository.verifyLocalScheduleStatus()
                    if (status.isReady) {
                        preferencesRepository.syncLocalSchedulePresenceIfNeeded(
                            dbLastModifiedMs = transitGraphRepository.getDatabaseLastModifiedMs()
                        )
                    }
                    _uiState.update {
                        it.copy(
                            graphReady = status.isReady,
                            scheduleCheckCompleted = true
                        )
                    }
                }
            }
        }
        refreshDashboard()
        viewModelScope.launch {
            preferencesRepository.appSettings.collect { settings ->
                _uiState.update {
                    it.copy(
                        hasActiveFilters = settings.tripSettings.hasActiveFilters,
                        excludedAgencies = settings.tripSettings.excludedAgencies
                    )
                }
            }
        }
    }

    fun setPlannedTime(plannedTime: PlannedTime) {
        _uiState.update { it.copy(plannedTime = plannedTime) }
    }

    fun resetPlannedTimeToNow() {
        _uiState.update { it.copy(plannedTime = PlannedTime(TimeQueryMode.DEPART_AT, null)) }
    }

    fun clearExcludedAgencies() {
        viewModelScope.launch { preferencesRepository.clearExcludedAgencies() }
    }

    fun refreshDashboard() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            // Проверяем фактическое наличие локальной базы GTFS на диске и её календарный диапазон (end_date >= today)
            val status = transitGraphRepository.verifyLocalScheduleStatus()
            val graph = transitGraphRepository.ensureLoadedForToday()
            val ready = transitGraphRepository.isReady.value && (status.isReady || (graph != null && status.isCalendarCurrent))
            if (ready) {
                preferencesRepository.syncLocalSchedulePresenceIfNeeded(
                    dbLastModifiedMs = transitGraphRepository.getDatabaseLastModifiedMs()
                )
            } else {
                preferencesRepository.clearScheduleSyncMetadata()
            }
            _uiState.update {
                it.copy(
                    graphReady = ready,
                    scheduleCheckCompleted = true
                )
            }

            // При загрузке экрана не инициируем активный GPS-запрос — используем только кэшированную позицию.
            // Активный запрос геолокации выполняется строго по действию пользователя (иконка GPS или «Построить маршрут»).
            val loc = locationProvider.getLastKnownLocationSync()
            _uiState.update {
                it.copy(
                    userLocation = loc,
                    isRefreshing = false
                )
            }
            recomputeNearbyBoards()
            // Фоновое обновление GTFS-RT без блокировки стартового экрана
            viewModelScope.launch {
                suspendRunCatching { realtimeRepository.refreshOnce() }
            }
        }
    }

    /**
     * Вызывается при нажатии / фокусе на поле поиска «Откуда» или «Куда» —
     * сразу открывает подсказки (избранные, ближайшие и подходящие остановки).
     */
    fun onFieldFocused(field: ActiveStopField) {
        val currentQuery = when (field) {
            ActiveStopField.FROM -> _uiState.value.fromQuery
            ActiveStopField.VIA -> _uiState.value.viaQuery
            ActiveStopField.TO -> _uiState.value.toQuery
        }
        _uiState.update { it.copy(activeField = field) }
        triggerSearch(currentQuery, immediate = true)
    }

    fun showViaField() {
        _uiState.update {
            it.copy(
                isViaVisible = true,
                activeField = ActiveStopField.VIA,
                focusViaFieldNonce = it.focusViaFieldNonce + 1L
            )
        }
        triggerSearch(_uiState.value.viaQuery, immediate = true)
    }

    fun hideAndClearViaField() {
        val wasViaActive = _uiState.value.activeField == ActiveStopField.VIA
        if (wasViaActive) {
            searchJob?.cancel()
            addressSearchJob?.cancel()
        }
        _uiState.update {
            it.copy(
                isViaVisible = false,
                viaEndpoint = null,
                viaQuery = "",
                activeField = if (wasViaActive) null else it.activeField,
                matchedFrequentPlaces = if (wasViaActive) emptyList() else it.matchedFrequentPlaces,
                searchResults = if (wasViaActive) emptyList() else it.searchResults,
                addressResults = if (wasViaActive) emptyList() else it.addressResults
            )
        }
    }

    fun onViaQueryChange(query: String) {
        _uiState.update {
            val matchesSelected = it.viaEndpoint?.displayName.equals(query.trim(), ignoreCase = true)
            it.copy(
                viaQuery = query,
                viaEndpoint = if (query.isBlank() || !matchesSelected) null else it.viaEndpoint,
                activeField = ActiveStopField.VIA
            )
        }
        triggerSearch(query, immediate = false)
    }

    fun clearViaStop() {
        _uiState.update {
            it.copy(
                viaEndpoint = null,
                viaQuery = "",
                matchedFrequentPlaces = emptyList(),
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
    }

    fun dismissSuggestions() {
        searchJob?.cancel()
        addressSearchJob?.cancel()
        _uiState.update {
            it.copy(
                activeField = null,
                isSearchingAddresses = false,
                matchedFrequentPlaces = emptyList(),
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
    }

    /**
     * Подставляет название улицы или остановки в активное поле ввода (стрелка ↖),
     * чтобы пользователь мог сразу дописать номер дома и уточнить поиск.
     */
    fun fillActiveQuery(text: String) {
        val clean = text.trim()
        val withTrailingSpace = if (clean.isEmpty()) "" else "$clean "
        when (_uiState.value.activeField) {
            ActiveStopField.FROM -> onFromQueryChange(withTrailingSpace)
            ActiveStopField.VIA -> onViaQueryChange(withTrailingSpace)
            ActiveStopField.TO -> onToQueryChange(withTrailingSpace)
            null -> Unit
        }
    }

    fun onFromQueryChange(query: String) {
        _uiState.update {
            val matchesSelected = it.fromEndpoint?.displayName.equals(query.trim(), ignoreCase = true)
            it.copy(
                fromQuery = query,
                fromEndpoint = if (query.isBlank() || !matchesSelected) null else it.fromEndpoint,
                activeField = ActiveStopField.FROM
            )
        }
        triggerSearch(query, immediate = false)
    }

    fun onToQueryChange(query: String) {
        _uiState.update {
            val matchesSelected = it.toEndpoint?.displayName.equals(query.trim(), ignoreCase = true)
            it.copy(
                toQuery = query,
                toEndpoint = if (query.isBlank() || !matchesSelected) null else it.toEndpoint,
                activeField = ActiveStopField.TO
            )
        }
        triggerSearch(query, immediate = false)
    }

    private fun excludedOppositeStopNames(field: ActiveStopField?): Set<String> {
        val state = _uiState.value
        val others = when (field) {
            ActiveStopField.FROM -> listOfNotNull(state.viaEndpoint, state.toEndpoint)
            ActiveStopField.VIA -> listOfNotNull(state.fromEndpoint, state.toEndpoint)
            ActiveStopField.TO -> listOfNotNull(state.fromEndpoint, state.viaEndpoint)
            null -> emptyList()
        }
        return others.mapTo(HashSet()) { RaptorData.normalizeStopName(it.displayName) }
    }

    private fun triggerSearch(query: String, immediate: Boolean) {
        searchJob?.cancel()
        addressSearchJob?.cancel()

        val trimmed = query.trim()
        val excludedNames = excludedOppositeStopNames(_uiState.value.activeField)
        val excludedName = excludedNames.firstOrNull()

        // При вводе >= 2 символов сразу поднимаем совпавшие популярные/частые остановки и адреса наверх
        val matchedFrequent = if (trimmed.length >= 2) {
            val nowMs = System.currentTimeMillis()
            val hour = LocalTime.now(TransitTime.WARSAW_ZONE).hour
            RecentPlaceRanker.matchFrequentPlaces(
                places = recentPlaces.value,
                query = trimmed,
                nowMs = nowMs,
                hourOfDay = hour,
                limit = 4
            ).let { list ->
                if (excludedNames.isNotEmpty()) {
                    list.filterNot { RaptorData.normalizeStopName(it.title) in excludedNames }
                } else {
                    list
                }
            }
        } else {
            emptyList()
        }
        val frequentNormTitles = matchedFrequent
            .map { RaptorData.normalizeStopName(it.title) }
            .toSet()

        _uiState.update { it.copy(matchedFrequentPlaces = matchedFrequent) }

        searchJob = viewModelScope.launch {
            if (!immediate && trimmed.length >= 2) {
                delay(40L)
            }
            val rawMatches = if (trimmed.length < 2) {
                emptyList()
            } else {
                transitGraphRepository.searchStopGroups(trimmed, limit = 20)
            }
            val filtered = rawMatches.filterNot { group ->
                val norm = RaptorData.normalizeStopName(group.displayName)
                norm in excludedNames || norm in frequentNormTitles
            }
            _uiState.update { it.copy(searchResults = filtered) }
        }

        if (trimmed.length >= 2) {
            _uiState.update { it.copy(isSearchingAddresses = true) }
            addressSearchJob = viewModelScope.launch {
                val parsedCoord = CoordinateParser.parse(trimmed)
                val savedMatches = buildSavedPlaceMatches(trimmed, excludedName)
                    .filterNot { RaptorData.normalizeStopName(it.displayName) in excludedNames }
                if (parsedCoord != null) {
                    val coordAddr = AddressResult(
                        id = "coord_${parsedCoord.latitude}_${parsedCoord.longitude}",
                        displayName = parsedCoord.format(),
                        subtitle = "GPS",
                        latitude = parsedCoord.latitude,
                        longitude = parsedCoord.longitude,
                        isPoi = true
                    )
                    _uiState.update {
                        it.copy(
                            addressResults = listOf(coordAddr) + savedMatches,
                            isSearchingAddresses = false
                        )
                    }
                    return@launch
                }
                delay(90L)
                val addresses = addressSearchProvider.searchAddresses(trimmed, limit = 8)
                    .filterNot { addr ->
                        val norm = RaptorData.normalizeStopName(addr.displayName)
                        norm in excludedNames || norm in frequentNormTitles
                    }
                val merged = (savedMatches + addresses).distinctBy {
                    RaptorData.normalizeStopName(it.displayName)
                }
                _uiState.update {
                    it.copy(
                        addressResults = merged,
                        isSearchingAddresses = false
                    )
                }
            }
        } else {
            val savedDefaults = buildSavedPlaceMatches("", excludedName)
                .filterNot { RaptorData.normalizeStopName(it.displayName) in excludedNames }
            _uiState.update {
                it.copy(
                    addressResults = savedDefaults,
                    isSearchingAddresses = false
                )
            }
        }
    }

    private suspend fun buildDefaultSuggestions(): List<StopGroup> {
        val all = transitGraphRepository.searchStopGroups("", limit = 120)
        if (all.isEmpty()) return emptyList()

        val favIds = favoriteStopIds.value
        val nearbyNames = _uiState.value.nearbyBoards.map { it.stopName.lowercase() }.toSet()

        val favorites = all.filter { it.primaryStopId in favIds }
        val nearby = all.filter { it.displayName.lowercase() in nearbyNames && it.primaryStopId !in favIds }
        val rest = all.filter { it.primaryStopId !in favIds && it.displayName.lowercase() !in nearbyNames }

        return (favorites + nearby + rest).distinctBy { it.primaryStopId }.take(12)
    }

    fun selectFromStop(group: StopGroup) {
        val excluded = excludedOppositeStopNames(ActiveStopField.FROM)
        if (RaptorData.normalizeStopName(group.displayName) in excluded) return
        recordRecentStop(group)
        val cur = _uiState.value
        val shouldFocusVia = cur.isViaVisible && cur.viaEndpoint == null
        val shouldFocusTo = !shouldFocusVia && cur.toEndpoint == null
        _uiState.update {
            it.copy(
                fromEndpoint = RouteEndpoint.Stop(group),
                fromQuery = group.displayName,
                toQuery = if (shouldFocusTo) "" else it.toQuery,
                activeField = when {
                    shouldFocusVia -> ActiveStopField.VIA
                    shouldFocusTo -> ActiveStopField.TO
                    else -> null
                },
                focusViaFieldNonce = if (shouldFocusVia) it.focusViaFieldNonce + 1L else it.focusViaFieldNonce,
                focusToFieldNonce = if (shouldFocusTo) it.focusToFieldNonce + 1L else it.focusToFieldNonce,
                matchedFrequentPlaces = emptyList(),
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
    }

    fun selectFromAddress(address: AddressResult) {
        recordRecentAddress(address)
        val cur = _uiState.value
        val shouldFocusVia = cur.isViaVisible && cur.viaEndpoint == null
        val shouldFocusTo = !shouldFocusVia && cur.toEndpoint == null
        _uiState.update {
            it.copy(
                fromEndpoint = RouteEndpoint.Address(address),
                fromQuery = address.displayName,
                toQuery = if (shouldFocusTo) "" else it.toQuery,
                activeField = when {
                    shouldFocusVia -> ActiveStopField.VIA
                    shouldFocusTo -> ActiveStopField.TO
                    else -> null
                },
                focusViaFieldNonce = if (shouldFocusVia) it.focusViaFieldNonce + 1L else it.focusViaFieldNonce,
                focusToFieldNonce = if (shouldFocusTo) it.focusToFieldNonce + 1L else it.focusToFieldNonce,
                matchedFrequentPlaces = emptyList(),
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
    }

    /** Выбор «Моё местоположение (GPS)» для поля «Откуда» с автопереходом фокуса на «Через» или «Куда». */
    fun selectFromGps() {
        val cur = _uiState.value
        val shouldFocusVia = cur.isViaVisible && cur.viaEndpoint == null
        val shouldFocusTo = !shouldFocusVia && cur.toEndpoint == null
        _uiState.update {
            it.copy(
                fromEndpoint = null,
                fromQuery = "",
                toQuery = if (shouldFocusTo) "" else it.toQuery,
                activeField = when {
                    shouldFocusVia -> ActiveStopField.VIA
                    shouldFocusTo -> ActiveStopField.TO
                    else -> null
                },
                focusViaFieldNonce = if (shouldFocusVia) it.focusViaFieldNonce + 1L else it.focusViaFieldNonce,
                focusToFieldNonce = if (shouldFocusTo) it.focusToFieldNonce + 1L else it.focusToFieldNonce,
                matchedFrequentPlaces = emptyList(),
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
    }

    fun selectViaStop(group: StopGroup): Boolean {
        val excluded = excludedOppositeStopNames(ActiveStopField.VIA)
        if (RaptorData.normalizeStopName(group.displayName) in excluded) return false
        recordRecentStop(group)
        val shouldFocusTo = _uiState.value.toEndpoint == null
        _uiState.update {
            it.copy(
                isViaVisible = true,
                viaEndpoint = RouteEndpoint.Stop(group),
                viaQuery = group.displayName,
                toQuery = if (shouldFocusTo) "" else it.toQuery,
                activeField = if (shouldFocusTo) ActiveStopField.TO else null,
                focusToFieldNonce = if (shouldFocusTo) it.focusToFieldNonce + 1L else it.focusToFieldNonce,
                matchedFrequentPlaces = emptyList(),
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
        return true
    }

    fun selectViaAddress(address: AddressResult) {
        recordRecentAddress(address)
        val shouldFocusTo = _uiState.value.toEndpoint == null
        _uiState.update {
            it.copy(
                isViaVisible = true,
                viaEndpoint = RouteEndpoint.Address(address),
                viaQuery = address.displayName,
                toQuery = if (shouldFocusTo) "" else it.toQuery,
                activeField = if (shouldFocusTo) ActiveStopField.TO else null,
                focusToFieldNonce = if (shouldFocusTo) it.focusToFieldNonce + 1L else it.focusToFieldNonce,
                matchedFrequentPlaces = emptyList(),
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
    }

    fun resetFromToGps() {
        _uiState.update {
            it.copy(
                fromEndpoint = null,
                fromQuery = "",
                isResolvingGpsFrom = false,
                matchedFrequentPlaces = emptyList(),
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
    }

    /**
     * Явный выбор текущей GPS-геолокации в поле «Откуда» по клику на иконку GPS.
     * Вызывается только после пользовательского действия и проверки [GpsReadiness].
     */
    fun resolveCurrentGpsAsFrom(fallbackLabel: String) {
        if (_uiState.value.isResolvingGpsFrom) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isResolvingGpsFrom = true,
                    activeField = null,
                    matchedFrequentPlaces = emptyList(),
                    searchResults = emptyList(),
                    addressResults = emptyList()
                )
            }
            val gpsPair = fetchCurrentGpsPair()
            if (gpsPair == null) {
                _uiState.update {
                    it.copy(
                        fromEndpoint = null,
                        fromQuery = "",
                        isResolvingGpsFrom = false
                    )
                }
                return@launch
            }
            val (lat, lon) = gpsPair
            val nearbyStops = suspendRunCatching { transitGraphRepository.searchStopGroups("", limit = 100) }
                .getOrDefault(emptyList())
            val resolvedAddress = suspendRunCatching {
                reverseGeocoder.reverseGeocode(lat, lon, nearbyStops)
            }.getOrNull() ?: AddressResult(
                id = "gps_${lat}_${lon}",
                displayName = fallbackLabel,
                subtitle = "",
                latitude = lat,
                longitude = lon
            )
            _uiState.update {
                it.copy(
                    fromEndpoint = RouteEndpoint.Address(resolvedAddress),
                    fromQuery = resolvedAddress.displayName,
                    isResolvingGpsFrom = false,
                    activeField = null
                )
            }
        }
    }

    fun selectToStop(group: StopGroup): Boolean {
        val excluded = excludedOppositeStopNames(ActiveStopField.TO)
        if (RaptorData.normalizeStopName(group.displayName) in excluded) return false
        recordRecentStop(group)
        _uiState.update {
            it.copy(
                toEndpoint = RouteEndpoint.Stop(group),
                toQuery = group.displayName,
                activeField = null,
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
        return true
    }

    fun selectToAddress(address: AddressResult) {
        recordRecentAddress(address)
        _uiState.update {
            it.copy(
                toEndpoint = RouteEndpoint.Address(address),
                toQuery = address.displayName,
                activeField = null,
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
    }

    fun clearToStop() {
        _uiState.update {
            it.copy(
                toEndpoint = null,
                toQuery = "",
                activeField = null,
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
    }

    fun swapFromAndTo() {
        _uiState.update { state ->
            val oldFrom = state.fromEndpoint
            val oldTo = state.toEndpoint
            state.copy(
                fromEndpoint = oldTo,
                fromQuery = oldTo?.displayName.orEmpty(),
                toEndpoint = oldFrom,
                toQuery = oldFrom?.displayName.orEmpty(),
                activeField = null,
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
    }

    fun prepareRouteSearch(to: RouteEndpoint) {
        val cur = _uiState.value
        val from = cur.fromEndpoint
        val via = if (cur.isViaVisible) cur.viaEndpoint else null
        _uiState.update {
            it.copy(
                fromEndpoint = from,
                fromQuery = from?.displayName.orEmpty(),
                toEndpoint = to,
                toQuery = to.displayName,
                activeField = null,
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
        transitGraphRepository.setActiveSearchRequest(
            RouteSearchRequest(
                from = from,
                to = to,
                plannedTime = cur.plannedTime,
                via = via
            )
        )
        recordTripHistory(from, to, via)
    }

    private fun resolveLocalStopCoords(
        stopId: String?,
        stopName: String?,
        fallbackLat: Double,
        fallbackLon: Double
    ): Pair<Double, Double> {
        if (fallbackLat != 0.0 || fallbackLon != 0.0) {
            return fallbackLat to fallbackLon
        }
        val graph = transitGraphRepository.graph.value ?: return fallbackLat to fallbackLon
        if (!stopId.isNullOrBlank()) {
            graph.stopIdToIndex[stopId]?.let { idx ->
                return graph.stopLats[idx] to graph.stopLons[idx]
            }
        }
        if (!stopName.isNullOrBlank()) {
            val norm = RaptorData.normalizeStopName(stopName)
            graph.stopIndicesByNormalizedName[norm]?.firstOrNull()?.let { idx ->
                return graph.stopLats[idx] to graph.stopLons[idx]
            }
        }
        return fallbackLat to fallbackLon
    }

    fun prepareRouteFromHistory(entry: TripHistoryEntry) {
        val from: RouteEndpoint? = when {
            !entry.fromStopId.isNullOrBlank() && !entry.fromName.isNullOrBlank() -> {
                val (lat, lon) = resolveLocalStopCoords(
                    stopId = entry.fromStopId,
                    stopName = entry.fromName,
                    fallbackLat = entry.fromLat ?: 0.0,
                    fallbackLon = entry.fromLon ?: 0.0
                )
                RouteEndpoint.Stop(
                    StopGroup(
                        displayName = entry.fromName,
                        primaryStopId = entry.fromStopId,
                        stopIds = listOf(entry.fromStopId),
                        zones = listOf("A"),
                        platformCount = 1,
                        latitude = lat,
                        longitude = lon
                    )
                )
            }
            !entry.fromName.isNullOrBlank() && entry.fromLat != null && entry.fromLon != null ->
                RouteEndpoint.Address(
                    AddressResult(
                        id = "hist_from_${entry.id}",
                        displayName = entry.fromName,
                        subtitle = "Poznań",
                        latitude = entry.fromLat,
                        longitude = entry.fromLon
                    )
                )
            else -> null
        }

        val via: RouteEndpoint? = when {
            !entry.viaStopId.isNullOrBlank() && !entry.viaName.isNullOrBlank() -> {
                val (lat, lon) = resolveLocalStopCoords(
                    stopId = entry.viaStopId,
                    stopName = entry.viaName,
                    fallbackLat = entry.viaLat ?: 0.0,
                    fallbackLon = entry.viaLon ?: 0.0
                )
                RouteEndpoint.Stop(
                    StopGroup(
                        displayName = entry.viaName,
                        primaryStopId = entry.viaStopId,
                        stopIds = listOf(entry.viaStopId),
                        zones = listOf("A"),
                        platformCount = 1,
                        latitude = lat,
                        longitude = lon
                    )
                )
            }
            !entry.viaName.isNullOrBlank() && entry.viaLat != null && entry.viaLon != null ->
                RouteEndpoint.Address(
                    AddressResult(
                        id = "hist_via_${entry.id}",
                        displayName = entry.viaName,
                        subtitle = "Poznań",
                        latitude = entry.viaLat,
                        longitude = entry.viaLon
                    )
                )
            else -> null
        }

        val to: RouteEndpoint = if (!entry.toStopId.isNullOrBlank()) {
            val (lat, lon) = resolveLocalStopCoords(
                stopId = entry.toStopId,
                stopName = entry.toName,
                fallbackLat = entry.toLat,
                fallbackLon = entry.toLon
            )
            RouteEndpoint.Stop(
                StopGroup(
                    displayName = entry.toName,
                    primaryStopId = entry.toStopId,
                    stopIds = listOf(entry.toStopId),
                    zones = listOf("A"),
                    platformCount = 1,
                    latitude = lat,
                    longitude = lon
                )
            )
        } else {
            RouteEndpoint.Address(
                AddressResult(
                    id = "hist_to_${entry.id}",
                    displayName = entry.toName,
                    subtitle = "Poznań",
                    latitude = entry.toLat,
                    longitude = entry.toLon
                )
            )
        }

        _uiState.update {
            it.copy(
                fromEndpoint = from,
                fromQuery = from?.displayName.orEmpty(),
                isViaVisible = via != null,
                viaEndpoint = via,
                viaQuery = via?.displayName.orEmpty(),
                toEndpoint = to,
                toQuery = to.displayName,
                activeField = null,
                searchResults = emptyList(),
                addressResults = emptyList()
            )
        }
        transitGraphRepository.setActiveSearchRequest(
            RouteSearchRequest(
                from = from,
                to = to,
                plannedTime = _uiState.value.plannedTime,
                via = via
            )
        )
        recordTripHistory(from, to, via)
    }

    fun removeTripHistory(id: String) {
        viewModelScope.launch { preferencesRepository.removeTripHistory(id) }
    }

    fun clearTripHistory() {
        viewModelScope.launch { preferencesRepository.clearTripHistory() }
    }

    fun clearRecentStops() {
        viewModelScope.launch { preferencesRepository.clearRecentPlaces() }
    }

    fun removeRecentPlace(id: String) {
        viewModelScope.launch { preferencesRepository.removeRecentPlace(id) }
    }

    private fun recordRecentStop(group: StopGroup) {
        viewModelScope.launch {
            preferencesRepository.recordRecentPlace(
                RecentPlace(
                    id = "stop_${group.primaryStopId}",
                    type = RecentPlaceType.STOP,
                    title = group.displayName,
                    subtitle = group.zones.joinToString("/").ifEmpty { "A" },
                    latitude = group.latitude,
                    longitude = group.longitude,
                    stopId = group.primaryStopId,
                    zones = group.zones,
                    platformCount = group.platformCount
                )
            )
        }
    }

    private fun recordRecentAddress(address: AddressResult) {
        if (address.displayName.isBlank()) return
        viewModelScope.launch {
            val safeKey = "${address.displayName.trim().lowercase()}_${address.subtitle.trim().lowercase()}"
            preferencesRepository.recordRecentPlace(
                RecentPlace(
                    id = "addr_${safeKey.hashCode()}",
                    type = RecentPlaceType.ADDRESS,
                    title = address.displayName,
                    subtitle = address.subtitle.ifBlank { "Poznań" },
                    latitude = address.latitude,
                    longitude = address.longitude,
                    stopId = null,
                    isPoi = address.isPoi
                )
            )
        }
    }

    private fun recordTripHistory(from: RouteEndpoint?, to: RouteEndpoint, via: RouteEndpoint? = null) {
        val fromStopId = (from as? RouteEndpoint.Stop)?.group?.primaryStopId
        val viaStopId = (via as? RouteEndpoint.Stop)?.group?.primaryStopId
        val toStopId = (to as? RouteEndpoint.Stop)?.group?.primaryStopId
        val viaPart = if (via != null) "->${viaStopId ?: via.displayName}" else ""
        val key = "${fromStopId ?: from?.displayName ?: "GPS"}$viaPart->${toStopId ?: to.displayName}"
        viewModelScope.launch {
            preferencesRepository.addTripHistory(
                TripHistoryEntry(
                    id = key,
                    fromStopId = fromStopId,
                    fromName = from?.displayName,
                    fromLat = from?.latitude,
                    fromLon = from?.longitude,
                    viaStopId = viaStopId,
                    viaName = via?.displayName,
                    viaLat = via?.latitude,
                    viaLon = via?.longitude,
                    toStopId = toStopId,
                    toName = to.displayName,
                    toLat = to.latitude,
                    toLon = to.longitude,
                    timestampMs = System.currentTimeMillis()
                )
            )
        }
    }

    fun hasLocationPermission(): Boolean = locationProvider.hasLocationPermission()

    fun checkGpsReadiness(): GpsReadiness = locationProvider.checkGpsReadiness()

    /**
     * Быстрый маршрут: строит маршрут от текущего GPS-местоположения до сохранённой точки
     * (остановки или точного адреса/дома) только после строгой проверки доступности GPS.
     */
    suspend fun prepareQuickRouteToEndpointFromGps(target: RouteEndpoint): Boolean {
        val resolvedLoc = locationProvider.getLastKnownLocationSync()
            ?: (locationProvider.getStrictCurrentLocation() as? StrictLocationResult.Success)?.location
            ?: return false
        _uiState.update {
            it.copy(
                userLocation = resolvedLoc,
                fromEndpoint = null,
                fromQuery = "",
                toEndpoint = target,
                toQuery = target.displayName,
                activeField = null
            )
        }
        transitGraphRepository.setActiveSearchRequest(
            RouteSearchRequest(
                from = null,
                to = target,
                plannedTime = _uiState.value.plannedTime
            )
        )
        when (target) {
            is RouteEndpoint.Stop -> recordRecentStop(target.group)
            is RouteEndpoint.Address -> recordRecentAddress(target.address)
        }
        recordTripHistory(null, target)
        return true
    }

    suspend fun prepareQuickRouteFromGps(stopId: String, stopName: String): Boolean {
        val (lat, lon) = resolveLocalStopCoords(stopId, stopName, 0.0, 0.0)
        val group = StopGroup(
            displayName = stopName,
            primaryStopId = stopId,
            stopIds = listOf(stopId),
            zones = listOf("A"),
            platformCount = 1,
            latitude = lat,
            longitude = lon
        )
        return prepareQuickRouteToEndpointFromGps(RouteEndpoint.Stop(group))
    }

    fun prepareRouteSearchToStopId(stopId: String, stopName: String) {
        val (lat, lon) = resolveLocalStopCoords(stopId, stopName, 0.0, 0.0)
        val group = StopGroup(
            displayName = stopName,
            primaryStopId = stopId,
            stopIds = listOf(stopId),
            zones = listOf("A"),
            platformCount = 1,
            latitude = lat,
            longitude = lon
        )
        val target = RouteEndpoint.Stop(group)
        _uiState.update {
            it.copy(
                toEndpoint = target,
                toQuery = stopName,
                activeField = null
            )
        }
        prepareRouteSearch(target)
    }

    fun toggleFavoriteStop(stopId: String) {
        viewModelScope.launch {
            preferencesRepository.toggleFavoriteStop(stopId)
        }
    }

    fun openQuickDestinationEditor(slot: QuickDestinationSlot) {
        _uiState.update {
            it.copy(
                editingSlot = slot,
                slotSearchQuery = "",
                slotSearchResults = emptyList(),
                slotAddressResults = emptyList(),
                isSearchingSlotAddresses = false
            )
        }
        viewModelScope.launch {
            val initial = transitGraphRepository.searchStopGroups("", limit = 16)
            _uiState.update { it.copy(slotSearchResults = initial) }
        }
    }

    fun closeQuickDestinationEditor() {
        slotSearchJob?.cancel()
        _uiState.update {
            it.copy(
                editingSlot = null,
                slotSearchQuery = "",
                slotSearchResults = emptyList(),
                slotAddressResults = emptyList(),
                isSearchingSlotAddresses = false
            )
        }
    }

    fun onSlotSearchQueryChange(query: String) {
        val trimmed = query.trim()
        _uiState.update {
            it.copy(
                slotSearchQuery = query,
                isSearchingSlotAddresses = trimmed.length >= 2
            )
        }
        slotSearchJob?.cancel()
        slotSearchJob = viewModelScope.launch {
            delay(80L)
            val stops = transitGraphRepository.searchStopGroups(trimmed, limit = 12)
            _uiState.update { it.copy(slotSearchResults = stops) }
            val addresses = if (trimmed.length >= 2) {
                addressSearchProvider.searchAddresses(trimmed, limit = 8)
            } else {
                emptyList()
            }
            _uiState.update {
                it.copy(
                    slotAddressResults = addresses,
                    isSearchingSlotAddresses = false
                )
            }
        }
    }

    fun assignQuickDestination(slot: QuickDestinationSlot, group: StopGroup) {
        viewModelScope.launch {
            preferencesRepository.setQuickDestinationPlace(
                slot = slot,
                place = SavedPlace(
                    title = group.displayName,
                    subtitle = group.zones.joinToString("/").ifEmpty { "A" },
                    latitude = group.latitude,
                    longitude = group.longitude,
                    stopId = group.primaryStopId
                )
            )
            closeQuickDestinationEditor()
        }
    }

    fun assignQuickDestinationAddress(slot: QuickDestinationSlot, address: AddressResult) {
        viewModelScope.launch {
            preferencesRepository.setQuickDestinationPlace(
                slot = slot,
                place = SavedPlace(
                    title = address.displayName,
                    subtitle = address.subtitle,
                    latitude = address.latitude,
                    longitude = address.longitude,
                    stopId = null
                )
            )
            closeQuickDestinationEditor()
        }
    }

    fun assignQuickDestinationCoordinates(
        slot: QuickDestinationSlot,
        customTitle: String,
        latitude: Double,
        longitude: Double,
        subtitle: String = ""
    ) {
        val formatted = CoordinateParser.parse("$latitude, $longitude")?.format()
            ?: "$latitude, $longitude"
        val title = customTitle.trim().ifEmpty { formatted }
        val resolvedSub = subtitle.trim().ifEmpty { formatted }
        viewModelScope.launch {
            preferencesRepository.setQuickDestinationPlace(
                slot = slot,
                place = SavedPlace(
                    title = title,
                    subtitle = resolvedSub,
                    latitude = latitude,
                    longitude = longitude,
                    stopId = null
                )
            )
            closeQuickDestinationEditor()
        }
    }

    fun saveCustomSavedPlace(
        title: String,
        latitude: Double,
        longitude: Double,
        subtitle: String = "",
        previousTitle: String? = null
    ) {
        val formatted = CoordinateParser.parse("$latitude, $longitude")?.format()
            ?: "$latitude, $longitude"
        val resolvedTitle = title.trim().ifEmpty { formatted }
        val resolvedSub = subtitle.trim().ifEmpty { formatted }
        viewModelScope.launch {
            preferencesRepository.saveCustomPlace(
                place = SavedPlace(
                    title = resolvedTitle,
                    subtitle = resolvedSub,
                    latitude = latitude,
                    longitude = longitude,
                    stopId = null
                ),
                previousTitle = previousTitle
            )
        }
    }

    fun deleteCustomSavedPlace(title: String) {
        viewModelScope.launch {
            preferencesRepository.deleteCustomPlace(title)
        }
    }

    fun resolveSavedPlaceEndpoint(place: SavedPlace): RouteEndpoint.Address =
        RouteEndpoint.Address(
            AddressResult(
                id = "custom_${place.title.lowercase()}_${place.latitude}_${place.longitude}",
                displayName = place.title,
                subtitle = place.subtitle.ifBlank {
                    CoordinateParser.parse("${place.latitude}, ${place.longitude}")?.format().orEmpty()
                },
                latitude = place.latitude,
                longitude = place.longitude,
                isPoi = true
            )
        )

    private fun buildSavedPlaceMatches(query: String, excludedName: String?): List<AddressResult> {
        val normQuery = RaptorData.normalizeStopName(query)
        val allSaved = buildList {
            for (p in customSavedPlaces.value) {
                if (p.isAddress) add(p)
            }
            for (qd in quickDestinations.value) {
                val sp = qd.savedPlace
                if (sp != null && sp.isAddress) add(sp)
            }
        }
        return allSaved.mapNotNull { place ->
            val normTitle = RaptorData.normalizeStopName(place.title)
            if (excludedName != null && normTitle == excludedName) return@mapNotNull null
            if (normQuery.isNotEmpty() && !normTitle.contains(normQuery)) return@mapNotNull null
            AddressResult(
                id = "saved_${normTitle}_${place.latitude}_${place.longitude}",
                displayName = place.title,
                subtitle = place.subtitle.ifBlank {
                    CoordinateParser.parse("${place.latitude}, ${place.longitude}")?.format().orEmpty()
                },
                latitude = place.latitude,
                longitude = place.longitude,
                isPoi = true
            )
        }.distinctBy { RaptorData.normalizeStopName(it.displayName) }.take(5)
    }

    suspend fun resolveQuickDestinationEndpoint(dest: QuickDestination): RouteEndpoint? {
        val saved = dest.savedPlace
        if (saved != null && saved.isAddress) {
            return RouteEndpoint.Address(
                AddressResult(
                    id = "saved_${dest.slot.name.lowercase()}",
                    displayName = saved.title,
                    subtitle = saved.subtitle.ifBlank { "Poznań" },
                    latitude = saved.latitude,
                    longitude = saved.longitude
                )
            )
        }
        val stopPair = resolveQuickDestinationStop(dest) ?: return null
        val (lat, lon) = resolveLocalStopCoords(
            stopId = stopPair.first,
            stopName = stopPair.second,
            fallbackLat = saved?.latitude ?: 0.0,
            fallbackLon = saved?.longitude ?: 0.0
        )
        val group = StopGroup(
            displayName = stopPair.second,
            primaryStopId = stopPair.first,
            stopIds = listOf(stopPair.first),
            zones = listOf("A"),
            platformCount = 1,
            latitude = lat,
            longitude = lon
        )
        return RouteEndpoint.Stop(group)
    }

    suspend fun resolveQuickDestinationStop(dest: QuickDestination): Pair<String, String>? {
        if (!dest.stopId.isNullOrBlank()) {
            return dest.stopId to (dest.stopName ?: dest.stopId)
        }
        if (!dest.stopName.isNullOrBlank()) {
            val match = transitGraphRepository.searchStopGroups(dest.stopName, limit = 1).firstOrNull()
            if (match != null) {
                preferencesRepository.setQuickDestination(dest.slot, match.primaryStopId, match.displayName)
                return match.primaryStopId to match.displayName
            }
        }
        return null
    }

    private suspend fun recomputeNearbyBoards() {
        val graph = transitGraphRepository.graph.value ?: return
        val loc = _uiState.value.userLocation ?: return
        val nowSec = LocalTime.now(TransitTime.WARSAW_ZONE).toSecondOfDay()
        val boards = withContext(Dispatchers.Default) {
            raptorEngine.findNearbyStopBoards(
                data = graph,
                userLat = loc.latitude,
                userLon = loc.longitude,
                currentTimeSec = nowSec,
                tripDelays = realtimeRepository.tripDelaysSec,
                maxStops = 3,
                departuresPerStop = 4
            )
        }
        _uiState.update { it.copy(nearbyBoards = boards) }
    }
}
