package pl.poznan.pyrtransit.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.navigation.LiveRerouteEngine
import pl.poznan.pyrtransit.domain.navigation.NavigationState
import pl.poznan.pyrtransit.domain.navigation.PowerTrackingMode
import pl.poznan.pyrtransit.domain.navigation.RerouteOption
import pl.poznan.pyrtransit.domain.navigation.RerouteProposal
import pl.poznan.pyrtransit.domain.navigation.RerouteTriggerReason
import pl.poznan.pyrtransit.domain.navigation.TripNavigationStateMachine
import pl.poznan.pyrtransit.domain.routing.ShapeSlicer
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import pl.poznan.pyrtransit.ui.details.RouteLegColors
import pl.poznan.pyrtransit.ui.details.RouteShapePolyline
import java.io.File
import java.time.LocalTime
import java.time.ZoneId

enum class RerouteSheetError {
    SCHEDULE_NOT_LOADED,
    NO_ALTERNATIVES
}

data class LiveNavigationMapData(
    val journeyId: String? = null,
    val transitPolylines: List<RouteShapePolyline> = emptyList(),
    val walkPolylines: List<List<Pair<Double, Double>>> = emptyList(),
    val localMapFile: File? = null
)

data class RerouteSheetState(
    val isVisible: Boolean = false,
    val isLoading: Boolean = false,
    val proposal: RerouteProposal? = null,
    val error: RerouteSheetError? = null
)

class LiveNavigationViewModel(
    private val stateMachine: TripNavigationStateMachine,
    private val liveRerouteEngine: LiveRerouteEngine,
    private val transitGraphRepository: TransitGraphRepository,
    private val realtimeRepository: RealtimeRepository,
    private val preferencesRepository: PreferencesRepository,
    private val mapDownloader: MapDownloader
) : ViewModel() {

    val navigationState: StateFlow<NavigationState> = stateMachine.state

    val liveVehicles: StateFlow<List<LiveVehicle>> = realtimeRepository.vehicles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val appSettings: StateFlow<AppSettings> = preferencesRepository.appSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    private val _mapData = MutableStateFlow(
        LiveNavigationMapData(
            localMapFile = mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }
        )
    )
    val mapData: StateFlow<LiveNavigationMapData> = _mapData.asStateFlow()

    private val _rerouteSheet = MutableStateFlow(RerouteSheetState())
    val rerouteSheet: StateFlow<RerouteSheetState> = _rerouteSheet.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { realtimeRepository.refreshOnce() }
        }
        viewModelScope.launch {
            stateMachine.state.collect { nav ->
                val journey = nav.journey
                if (journey != null && journey.id != _mapData.value.journeyId) {
                    loadMapPolylinesForJourney(journey)
                }
            }
        }
    }

    fun ensureTripStarted() {
        val current = stateMachine.state.value
        val selected = transitGraphRepository.selectedJourney.value
        if (!current.isActive && selected != null) {
            stateMachine.startTrip(
                journey = selected,
                powerMode = appSettings.value.powerTrackingMode,
                nowMillis = System.currentTimeMillis()
            )
        }
    }

    fun setPowerMode(mode: PowerTrackingMode) {
        stateMachine.setPowerMode(mode)
        viewModelScope.launch {
            preferencesRepository.setPowerTrackingMode(mode)
        }
    }

    fun confirmOnBoardManually() {
        stateMachine.confirmOnBoardManually(System.currentTimeMillis())
    }

    fun acceptEarlyIntercept() {
        val proposal = stateMachine.state.value.earlyIntercept ?: return
        transitGraphRepository.selectJourney(proposal.updatedJourney)
        stateMachine.replaceJourneySeamlessly(proposal.updatedJourney, System.currentTimeMillis())
    }

    fun dismissEarlyIntercept() {
        stateMachine.dismissEarlyIntercept()
    }

    fun openRerouteSheet() {
        val existing = stateMachine.state.value.rerouteProposal
        if (existing != null &&
            existing.reason != RerouteTriggerReason.MANUAL_REQUEST &&
            existing.options.isNotEmpty()
        ) {
            _rerouteSheet.value = RerouteSheetState(
                isVisible = true,
                isLoading = false,
                proposal = existing
            )
            return
        }
        _rerouteSheet.value = RerouteSheetState(isVisible = true, isLoading = true)
        viewModelScope.launch {
            val nav = stateMachine.state.value
            val schedule = transitGraphRepository.ensureLoadedForToday()
            if (schedule == null) {
                _rerouteSheet.value = RerouteSheetState(
                    isVisible = true,
                    isLoading = false,
                    error = RerouteSheetError.SCHEDULE_NOT_LOADED
                )
                return@launch
            }
            val nowMs = System.currentTimeMillis()
            val nowSec = LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay()
            val delays = HashMap(realtimeRepository.tripDelaysSec)
            val proposal = withContext(Dispatchers.Default) {
                liveRerouteEngine.buildRerouteProposal(
                    state = nav,
                    schedule = schedule,
                    nowMillis = nowMs,
                    nowSec = nowSec,
                    tripDelays = delays,
                    tripSettings = appSettings.value.tripSettings,
                    reason = RerouteTriggerReason.MANUAL_REQUEST,
                    isCritical = false
                )
            }
            if (proposal != null && proposal.options.isNotEmpty()) {
                // Ручной подбор храним только в _rerouteSheet, чтобы не показывать ложный баннер срыва стыковки
                _rerouteSheet.value = RerouteSheetState(
                    isVisible = true,
                    isLoading = false,
                    proposal = proposal
                )
            } else {
                _rerouteSheet.value = RerouteSheetState(
                    isVisible = true,
                    isLoading = false,
                    error = RerouteSheetError.NO_ALTERNATIVES
                )
            }
        }
    }

    fun closeRerouteSheet() {
        _rerouteSheet.update { it.copy(isVisible = false) }
    }

    fun applyRerouteOption(option: RerouteOption) {
        transitGraphRepository.selectJourney(option.journey)
        stateMachine.replaceJourneySeamlessly(option.journey, System.currentTimeMillis())
        _rerouteSheet.value = RerouteSheetState(isVisible = false)
    }

    fun stopTrip() {
        stateMachine.stopTrip()
        _rerouteSheet.value = RerouteSheetState(isVisible = false)
    }

    fun markBatteryOptimizationPromptShown() {
        viewModelScope.launch {
            preferencesRepository.markBatteryOptimizationPromptShown()
        }
    }

    private suspend fun loadMapPolylinesForJourney(journey: TransitJourney) {
        val mapFile = mapDownloader.getLocalMapFile().takeIf { it.exists() && it.length() > 0L }
        val activeLines = ArrayList<RouteShapePolyline>()
        val walkLines = ArrayList<List<Pair<Double, Double>>>()

        withContext(Dispatchers.Default) {
            var transitIdx = 0
            for (leg in journey.legs) {
                when (leg) {
                    is JourneyLeg.WalkLeg -> {
                        val pts = leg.polyline.takeIf { it.size >= 2 }
                            ?: listOf(leg.fromLat to leg.fromLon, leg.toLat to leg.toLon)
                        walkLines.add(pts)
                    }
                    is JourneyLeg.TransitLeg -> {
                        val colorHex = RouteLegColors.hexForLeg(
                            transitLegIndex = transitIdx,
                            shortName = leg.routeShortName,
                            isTram = leg.isTram,
                            isRail = leg.isRail
                        )
                        val rawShape = runCatching {
                            transitGraphRepository.getShapePoints(leg.shapeId).map { it.lat to it.lon }
                        }.getOrDefault(emptyList())
                        val legStops = leg.stops.map { it.latitude to it.longitude }
                        val sliced = ShapeSlicer.slice(
                            shapePoints = rawShape,
                            legStops = legStops,
                            prevStop = null,
                            nextStop = null
                        )
                        if (sliced.activeCoordinates.size >= 2) {
                            activeLines.add(
                                RouteShapePolyline(
                                    legIndex = transitIdx,
                                    isTram = leg.isTram,
                                    isRail = leg.isRail,
                                    colorHex = colorHex,
                                    coordinates = sliced.activeCoordinates
                                )
                            )
                        }
                        transitIdx++
                    }
                }
            }
        }

        _mapData.value = LiveNavigationMapData(
            journeyId = journey.id,
            transitPolylines = activeLines,
            walkPolylines = walkLines,
            localMapFile = mapFile
        )
    }
}
