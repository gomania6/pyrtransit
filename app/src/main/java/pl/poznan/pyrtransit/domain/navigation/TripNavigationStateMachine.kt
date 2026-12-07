package pl.poznan.pyrtransit.domain.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import pl.poznan.pyrtransit.domain.model.TransitJourney

/**
 * Конечный автомат активного ведения по маршруту («Еду» / Live Navigation).
 *
 * Жизненный цикл поездки:
 * `WALKING_TO_STOP -> WAITING_AT_STOP -> ON_BOARD -> (TRANSFER_WALK -> WAITING_AT_STOP -> ON_BOARD)* -> FINAL_WALK -> COMPLETED`.
 *
 * Трасса **никогда не сбрасывается автоматически** по таймеру или опозданию — завершение происходит
 * только при достижении конечной точки (`radius < 45 м` непрерывно в течение 15 сек) либо при явном
 * вызове [stopTrip] пользователем.
 */
class TripNavigationStateMachine(
    private val virtualRiderTracker: VirtualRiderTracker = VirtualRiderTracker(),
    private val offGraphWalker: OffGraphWalker = OffGraphWalker()
) {
    private val _state = MutableStateFlow(NavigationState())
    val state: StateFlow<NavigationState> = _state.asStateFlow()

    private val alertedLegIndices = HashSet<Int>()
    private var destinationEnteredAtMs: Long? = null
    private var walkApproachStartLat: Double? = null
    private var walkApproachStartLon: Double? = null
    private var walkApproachStartMs: Long? = null
    private var walkApproachStopId: String? = null
    private var walkApproachEstimatedSec: Int = 0
    private var lastCompletedWalkApproach: CompletedWalkApproach? = null

    fun consumeCompletedWalkApproach(): CompletedWalkApproach? {
        val result = lastCompletedWalkApproach
        lastCompletedWalkApproach = null
        return result
    }

    fun startTrip(
        journey: TransitJourney,
        powerMode: PowerTrackingMode = PowerTrackingMode.BALANCED,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        virtualRiderTracker.reset()
        offGraphWalker.reset()
        alertedLegIndices.clear()
        destinationEnteredAtMs = null
        lastCompletedWalkApproach = null

        val firstWalk = journey.legs.firstOrNull() as? JourneyLeg.WalkLeg
        val hasTransit = journey.transitLegs.isNotEmpty()
        val initialPhase = when {
            !hasTransit -> TripPhase.FINAL_WALK
            firstWalk != null && firstWalk.distanceMeters >= 20 -> TripPhase.WALKING_TO_STOP
            else -> TripPhase.WAITING_AT_STOP
        }

        if (initialPhase == TripPhase.WALKING_TO_STOP && firstWalk != null) {
            walkApproachStartLat = firstWalk.fromLat
            walkApproachStartLon = firstWalk.fromLon
            walkApproachStartMs = nowMillis
            walkApproachStopId = journey.transitLegs.firstOrNull()?.boardingStop?.stopId
            walkApproachEstimatedSec = firstWalk.durationSec
        } else {
            clearWalkApproachTracking()
        }

        val firstTransit = journey.transitLegs.firstOrNull()
        _state.value = NavigationState(
            isActive = true,
            journey = journey,
            phase = initialPhase,
            currentTransitLegIndex = 0,
            currentStopIndex = 0,
            stopsRemaining = firstTransit?.stopsPassed ?: 0,
            totalStopsInCurrentLeg = firstTransit?.stopsPassed ?: 0,
            powerMode = powerMode,
            positionSource = PositionSource.DEVICE_GPS,
            gpsRequired = true,
            gpsHighAccuracy = true
        )
    }

    fun stopTrip() {
        virtualRiderTracker.reset()
        offGraphWalker.reset()
        alertedLegIndices.clear()
        destinationEnteredAtMs = null
        clearWalkApproachTracking()
        _state.value = NavigationState(
            isActive = false,
            powerMode = _state.value.powerMode
        )
    }

    fun setPowerMode(mode: PowerTrackingMode) {
        val cur = _state.value
        if (cur.powerMode == mode) return
        val (gpsReq, gpsHigh, woken) = computeGpsRequirement(
            phase = cur.phase,
            powerMode = mode,
            distanceToAlightMeters = cur.distanceToTargetMeters,
            etaToAlightSec = ((cur.etaMillis - System.currentTimeMillis()) / 1_000L).toInt(),
            hasFollowingWalk = hasFollowingWalkAfterCurrentLeg(cur.journey, cur.currentTransitLegIndex)
        )
        _state.value = cur.copy(
            powerMode = mode,
            gpsRequired = gpsReq,
            gpsHighAccuracy = gpsHigh,
            gpsWokenForExit = woken
        )
    }

    /**
     * Ручное подтверждение посадки кнопкой «Я в салоне».
     */
    fun confirmOnBoardManually(nowMillis: Long = System.currentTimeMillis()) {
        val cur = _state.value
        val journey = cur.journey ?: return
        if (!cur.isActive || journey.transitLegs.isEmpty()) return
        if (cur.phase == TripPhase.WALKING_TO_STOP) {
            finalizeWalkApproach(nowMillis)
        }
        if (cur.phase == TripPhase.WAITING_AT_STOP || cur.phase == TripPhase.WALKING_TO_STOP || cur.phase == TripPhase.TRANSFER_WALK) {
            offGraphWalker.reset()
            virtualRiderTracker.reset()
            val leg = journey.transitLegs.getOrNull(cur.currentTransitLegIndex) ?: return
            val (gpsReq, gpsHigh, woken) = computeGpsRequirement(
                phase = TripPhase.ON_BOARD,
                powerMode = cur.powerMode,
                distanceToAlightMeters = cur.distanceToTargetMeters ?: 2_000.0,
                etaToAlightSec = (leg.endTimeSec - leg.startTimeSec).coerceAtLeast(120),
                hasFollowingWalk = hasFollowingWalkAfterCurrentLeg(journey, cur.currentTransitLegIndex)
            )
            _state.value = cur.copy(
                phase = TripPhase.ON_BOARD,
                currentStopIndex = 0,
                stopsRemaining = leg.stopsPassed,
                totalStopsInCurrentLeg = leg.stopsPassed,
                offGraphWalk = OffGraphWalkState(),
                earlyIntercept = null,
                gpsRequired = gpsReq,
                gpsHighAccuracy = gpsHigh,
                gpsWokenForExit = woken
            )
        }
    }

    /**
     * Бесшовно заменяет активный маршрут в текущей сессии (при перестроении или раннем перехвате).
     */
    fun replaceJourneySeamlessly(
        newJourney: TransitJourney,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val cur = _state.value
        if (!cur.isActive) {
            startTrip(newJourney, cur.powerMode, nowMillis)
            return
        }
        virtualRiderTracker.reset()
        offGraphWalker.reset()
        alertedLegIndices.clear()
        destinationEnteredAtMs = null

        val firstWalk = newJourney.legs.firstOrNull() as? JourneyLeg.WalkLeg
        val nextPhase = when {
            newJourney.transitLegs.isEmpty() -> TripPhase.FINAL_WALK
            firstWalk != null && firstWalk.distanceMeters >= 20 -> TripPhase.WALKING_TO_STOP
            else -> TripPhase.WAITING_AT_STOP
        }
        val firstTransit = newJourney.transitLegs.firstOrNull()
        _state.value = cur.copy(
            journey = newJourney,
            phase = nextPhase,
            currentTransitLegIndex = 0,
            currentStopIndex = 0,
            stopsRemaining = firstTransit?.stopsPassed ?: 0,
            totalStopsInCurrentLeg = firstTransit?.stopsPassed ?: 0,
            offGraphWalk = OffGraphWalkState(),
            earlyIntercept = null,
            rerouteProposal = null,
            exitAlertLegIndex = null,
            destinationHoldSeconds = 0,
            gpsRequired = true,
            gpsHighAccuracy = true,
            gpsWokenForExit = false
        )
    }

    fun setRerouteProposal(proposal: RerouteProposal?) {
        val cur = _state.value
        if (!cur.isActive) return
        _state.value = cur.copy(rerouteProposal = proposal)
    }

    fun dismissRerouteProposal() {
        _state.value = _state.value.copy(rerouteProposal = null)
    }

    fun setEarlyIntercept(proposal: EarlyInterceptProposal?) {
        val cur = _state.value
        if (!cur.isActive) return
        _state.value = cur.copy(earlyIntercept = proposal)
    }

    fun dismissEarlyIntercept() {
        _state.value = _state.value.copy(earlyIntercept = null)
    }

    /**
     * Основной шаг обновления конечного автомата.
     */
    fun onTick(
        nowMillis: Long,
        nowSec: Int,
        deviceLocation: DeviceLocationSample?,
        matchedVehicle: LiveVehicle?,
        shapePoints: List<Pair<Double, Double>>,
        tripDelaySec: Int?,
        isNetworkAvailable: Boolean,
        alertStopsBefore: Int = 1
    ): NavigationState {
        val cur = _state.value
        val journey = cur.journey
        if (!cur.isActive || journey == null) return cur
        if (cur.phase == TripPhase.COMPLETED) return cur

        val transitLegs = journey.transitLegs
        val currentLeg = transitLegs.getOrNull(cur.currentTransitLegIndex)
        val totalSpan = (journey.arrivalTimeSec - journey.departureTimeSec).coerceAtLeast(60)
        val progressPct = (((nowSec - journey.departureTimeSec).toFloat() / totalSpan.toFloat()) * 100f)
            .toInt()
            .coerceIn(0, 100)

        val updated = when (cur.phase) {
            TripPhase.WALKING_TO_STOP -> handleWalkingToStop(
                cur = cur,
                journey = journey,
                currentLeg = currentLeg,
                nowMillis = nowMillis,
                nowSec = nowSec,
                deviceLocation = deviceLocation,
                shapePoints = shapePoints,
                tripDelaySec = tripDelaySec,
                progressPct = progressPct
            )

            TripPhase.WAITING_AT_STOP -> handleWaitingAtStop(
                cur = cur,
                currentLeg = currentLeg,
                nowMillis = nowMillis,
                nowSec = nowSec,
                deviceLocation = deviceLocation,
                matchedVehicle = matchedVehicle,
                shapePoints = shapePoints,
                tripDelaySec = tripDelaySec,
                progressPct = progressPct
            )

            TripPhase.ON_BOARD -> handleOnBoard(
                cur = cur,
                journey = journey,
                currentLeg = currentLeg,
                nowMillis = nowMillis,
                nowSec = nowSec,
                deviceLocation = deviceLocation,
                matchedVehicle = matchedVehicle,
                shapePoints = shapePoints,
                tripDelaySec = tripDelaySec,
                isNetworkAvailable = isNetworkAvailable,
                alertStopsBefore = alertStopsBefore,
                progressPct = progressPct
            )

            TripPhase.TRANSFER_WALK -> handleTransferWalk(
                cur = cur,
                journey = journey,
                currentLeg = currentLeg,
                nowMillis = nowMillis,
                nowSec = nowSec,
                deviceLocation = deviceLocation,
                shapePoints = shapePoints,
                tripDelaySec = tripDelaySec,
                progressPct = progressPct
            )

            TripPhase.FINAL_WALK -> handleFinalWalk(
                cur = cur,
                journey = journey,
                nowMillis = nowMillis,
                nowSec = nowSec,
                deviceLocation = deviceLocation,
                progressPct = progressPct
            )

            TripPhase.COMPLETED -> cur
        }

        _state.value = updated
        return updated
    }

    private fun handleWalkingToStop(
        cur: NavigationState,
        journey: TransitJourney,
        currentLeg: JourneyLeg.TransitLeg?,
        nowMillis: Long,
        nowSec: Int,
        deviceLocation: DeviceLocationSample?,
        shapePoints: List<Pair<Double, Double>>,
        tripDelaySec: Int?,
        progressPct: Int
    ): NavigationState {
        if (currentLeg == null) {
            return cur.copy(phase = TripPhase.FINAL_WALK, progressPct = progressPct)
        }
        val firstWalk = journey.legs.firstOrNull() as? JourneyLeg.WalkLeg
        val targetLat = currentLeg.boardingStop.latitude
        val targetLon = currentLeg.boardingStop.longitude

        val offGraph = if (deviceLocation != null) {
            if (walkApproachStartMs == null) {
                walkApproachStartLat = deviceLocation.latitude
                walkApproachStartLon = deviceLocation.longitude
                walkApproachStartMs = nowMillis
                walkApproachStopId = currentLeg.boardingStop.stopId
                walkApproachEstimatedSec = firstWalk?.durationSec ?: 180
            }
            offGraphWalker.update(
                sample = deviceLocation,
                plannedPolyline = firstWalk?.polyline.orEmpty(),
                targetLat = targetLat,
                targetLon = targetLon
            )
        } else {
            cur.offGraphWalk
        }

        val distToStop = deviceLocation?.let {
            GeoUtils.haversineMeters(it.latitude, it.longitude, targetLat, targetLon)
        } ?: firstWalk?.distanceMeters?.toDouble()

        val etaMillis = if (deviceLocation != null) {
            nowMillis + offGraph.estimatedRemainingSec * 1_000L
        } else {
            val depEff = currentLeg.boardingStop.scheduledTimeSec + (tripDelaySec ?: currentLeg.delaySeconds)
            NavigationTimeUtils.secondsToEtaMillis(nowMillis, nowSec, depEff)
        }

        // Автопереход: уже едем в транспорте (> 15 км/ч вдоль shape)
        if (deviceLocation != null && VirtualRiderTracker.isMovementAlignedWithShape(deviceLocation, shapePoints)) {
            finalizeWalkApproach(nowMillis)
            offGraphWalker.reset()
            return cur.copy(
                phase = TripPhase.ON_BOARD,
                estimatedPosition = GeoPoint(deviceLocation.latitude, deviceLocation.longitude),
                bearingDeg = deviceLocation.bearingDeg,
                positionSource = PositionSource.DEVICE_GPS,
                isScheduleFallback = false,
                offGraphWalk = OffGraphWalkState(),
                earlyIntercept = null,
                progressPct = progressPct
            )
        }

        // Переход на платформу ожидания при входе в радиус остановки
        if (distToStop != null && distToStop <= STOP_ARRIVAL_RADIUS_METERS) {
            finalizeWalkApproach(nowMillis)
            offGraphWalker.reset()
            val depEff = currentLeg.boardingStop.scheduledTimeSec + (tripDelaySec ?: currentLeg.delaySeconds)
            val waitEta = NavigationTimeUtils.secondsToEtaMillis(nowMillis, nowSec, depEff)
            return cur.copy(
                phase = TripPhase.WAITING_AT_STOP,
                estimatedPosition = deviceLocation?.let { GeoPoint(it.latitude, it.longitude) } ?: cur.estimatedPosition,
                bearingDeg = deviceLocation?.bearingDeg,
                positionSource = PositionSource.DEVICE_GPS,
                isScheduleFallback = false,
                distanceToTargetMeters = distToStop,
                etaMillis = waitEta,
                countdownMinutes = NavigationTimeUtils.roundCountdownMinutes(waitEta, nowMillis),
                offGraphWalk = OffGraphWalkState(),
                earlyIntercept = null,
                gpsRequired = true,
                gpsHighAccuracy = true,
                progressPct = progressPct,
                currentLegDelaySec = tripDelaySec ?: currentLeg.delaySeconds
            )
        }

        return cur.copy(
            estimatedPosition = deviceLocation?.let { GeoPoint(it.latitude, it.longitude) } ?: cur.estimatedPosition,
            bearingDeg = deviceLocation?.bearingDeg ?: cur.bearingDeg,
            positionSource = PositionSource.DEVICE_GPS,
            isScheduleFallback = false,
            distanceToTargetMeters = distToStop,
            etaMillis = etaMillis,
            countdownMinutes = NavigationTimeUtils.roundCountdownMinutes(etaMillis, nowMillis),
            offGraphWalk = offGraph,
            gpsRequired = true,
            gpsHighAccuracy = true,
            progressPct = progressPct,
            currentLegDelaySec = tripDelaySec ?: currentLeg.delaySeconds
        )
    }

    private fun handleWaitingAtStop(
        cur: NavigationState,
        currentLeg: JourneyLeg.TransitLeg?,
        nowMillis: Long,
        nowSec: Int,
        deviceLocation: DeviceLocationSample?,
        matchedVehicle: LiveVehicle?,
        shapePoints: List<Pair<Double, Double>>,
        tripDelaySec: Int?,
        progressPct: Int
    ): NavigationState {
        if (currentLeg == null) {
            return cur.copy(phase = TripPhase.FINAL_WALK, progressPct = progressPct)
        }

        val delay = tripDelaySec ?: currentLeg.delaySeconds
        val depEff = currentLeg.boardingStop.scheduledTimeSec + delay
        val etaMillis = NavigationTimeUtils.secondsToEtaMillis(nowMillis, nowSec, depEff)

        val vehicleDist = matchedVehicle?.let {
            GeoUtils.haversineMeters(
                it.latitude, it.longitude,
                currentLeg.boardingStop.latitude, currentLeg.boardingStop.longitude
            )
        }

        // Автоматическое определение посадки: скорость > 15 км/ч + совпадение вектора с shape_id
        if (deviceLocation != null && VirtualRiderTracker.isMovementAlignedWithShape(deviceLocation, shapePoints)) {
            virtualRiderTracker.reset()
            val (gpsReq, gpsHigh, woken) = computeGpsRequirement(
                phase = TripPhase.ON_BOARD,
                powerMode = cur.powerMode,
                distanceToAlightMeters = GeoUtils.haversineMeters(
                    deviceLocation.latitude, deviceLocation.longitude,
                    currentLeg.alightingStop.latitude, currentLeg.alightingStop.longitude
                ),
                etaToAlightSec = (currentLeg.alightingStop.scheduledTimeSec + delay - nowSec).coerceAtLeast(0),
                hasFollowingWalk = hasFollowingWalkAfterCurrentLeg(cur.journey, cur.currentTransitLegIndex)
            )
            return cur.copy(
                phase = TripPhase.ON_BOARD,
                currentStopIndex = 0,
                stopsRemaining = currentLeg.stopsPassed,
                totalStopsInCurrentLeg = currentLeg.stopsPassed,
                estimatedPosition = GeoPoint(deviceLocation.latitude, deviceLocation.longitude),
                bearingDeg = deviceLocation.bearingDeg,
                trackedVehicleId = matchedVehicle?.vehicleId,
                waitingVehicleDistanceMeters = null,
                earlyIntercept = null,
                gpsRequired = gpsReq,
                gpsHighAccuracy = gpsHigh,
                gpsWokenForExit = woken,
                progressPct = progressPct,
                currentLegDelaySec = delay
            )
        }

        val pos = deviceLocation?.let { GeoPoint(it.latitude, it.longitude) }
            ?: GeoPoint(currentLeg.boardingStop.latitude, currentLeg.boardingStop.longitude)

        return cur.copy(
            estimatedPosition = pos,
            bearingDeg = deviceLocation?.bearingDeg ?: cur.bearingDeg,
            positionSource = PositionSource.DEVICE_GPS,
            isScheduleFallback = false,
            trackedVehicleId = matchedVehicle?.vehicleId,
            waitingVehicleDistanceMeters = vehicleDist,
            distanceToTargetMeters = vehicleDist,
            etaMillis = etaMillis,
            countdownMinutes = NavigationTimeUtils.roundCountdownMinutes(etaMillis, nowMillis),
            gpsRequired = true,
            gpsHighAccuracy = cur.powerMode == PowerTrackingMode.PRECISE || cur.powerMode == PowerTrackingMode.BALANCED,
            progressPct = progressPct,
            currentLegDelaySec = delay
        )
    }

    private fun handleOnBoard(
        cur: NavigationState,
        journey: TransitJourney,
        currentLeg: JourneyLeg.TransitLeg?,
        nowMillis: Long,
        nowSec: Int,
        deviceLocation: DeviceLocationSample?,
        matchedVehicle: LiveVehicle?,
        shapePoints: List<Pair<Double, Double>>,
        tripDelaySec: Int?,
        isNetworkAvailable: Boolean,
        alertStopsBefore: Int,
        progressPct: Int
    ): NavigationState {
        if (currentLeg == null) {
            return cur.copy(phase = TripPhase.FINAL_WALK, progressPct = progressPct)
        }

        val delay = tripDelaySec ?: currentLeg.delaySeconds
        val alightEff = currentLeg.alightingStop.scheduledTimeSec + delay
        val etaToAlightSec = (alightEff - nowSec).coerceAtLeast(0)
        val etaMillis = NavigationTimeUtils.secondsToEtaMillis(nowMillis, nowSec, alightEff)

        val virtualEstimate = virtualRiderTracker.estimatePosition(
            leg = currentLeg,
            shapePoints = shapePoints,
            vehicle = matchedVehicle,
            nowMillis = nowMillis,
            nowSec = nowSec,
            tripDelaySec = delay,
            isNetworkAvailable = isNetworkAvailable
        )

        val hasFollowingWalk = hasFollowingWalkAfterCurrentLeg(journey, cur.currentTransitLegIndex)

        // Определяем, нужно ли держать GPS активным в текущем профиле энергопотребления
        val provisionalDistToAlight = when {
            cur.powerMode == PowerTrackingMode.PRECISE && deviceLocation != null ->
                GeoUtils.haversineMeters(
                    deviceLocation.latitude, deviceLocation.longitude,
                    currentLeg.alightingStop.latitude, currentLeg.alightingStop.longitude
                )
            cur.powerMode == PowerTrackingMode.BALANCED && deviceLocation != null &&
                virtualEstimate.distanceToAlightMeters <= BALANCED_WAKEUP_RADIUS_METERS ->
                GeoUtils.haversineMeters(
                    deviceLocation.latitude, deviceLocation.longitude,
                    currentLeg.alightingStop.latitude, currentLeg.alightingStop.longitude
                )
            else -> virtualEstimate.distanceToAlightMeters
        }

        val (gpsReq, gpsHigh, wokenForExit) = computeGpsRequirement(
            phase = TripPhase.ON_BOARD,
            powerMode = cur.powerMode,
            distanceToAlightMeters = provisionalDistToAlight,
            etaToAlightSec = etaToAlightSec,
            hasFollowingWalk = hasFollowingWalk
        )

        val useDeviceGpsPosition = gpsReq && deviceLocation != null && (
            cur.powerMode == PowerTrackingMode.PRECISE ||
                (cur.powerMode == PowerTrackingMode.BALANCED && provisionalDistToAlight <= BALANCED_WAKEUP_RADIUS_METERS)
            )

        val activePos: GeoPoint
        val activeBearing: Float?
        val activeSource: PositionSource
        val isFallback: Boolean
        if (useDeviceGpsPosition && deviceLocation != null) {
            activePos = GeoPoint(deviceLocation.latitude, deviceLocation.longitude)
            activeBearing = deviceLocation.bearingDeg ?: virtualEstimate.bearingDeg
            activeSource = PositionSource.DEVICE_GPS
            isFallback = false
        } else {
            activePos = virtualEstimate.position
            activeBearing = virtualEstimate.bearingDeg
            activeSource = virtualEstimate.source
            isFallback = virtualEstimate.isScheduleFallback
        }

        val distToAlight = GeoUtils.haversineMeters(
            activePos.latitude, activePos.longitude,
            currentLeg.alightingStop.latitude, currentLeg.alightingStop.longitude
        )

        val stopIdx = resolveCurrentStopIndex(
            leg = currentLeg,
            pos = activePos,
            vehicle = matchedVehicle,
            nowSec = nowSec,
            delaySec = delay,
            minIdx = cur.currentStopIndex
        )
        val stopsRemaining = (currentLeg.stops.lastIndex - stopIdx).coerceAtLeast(0)

        // Триггер Heads-Up оповещения перед выходом (за 1–2 остановки или < 350 м)
        val shouldAlertExit = (stopsRemaining in 1..alertStopsBefore.coerceIn(1, 2) ||
            distToAlight <= EXIT_ALERT_DISTANCE_METERS) &&
            alertedLegIndices.add(cur.currentTransitLegIndex)

        // Проверяем выход на остановке высадки
        val isSlowOrStopped = deviceLocation?.speedMps == null || deviceLocation.speedMps < EXIT_SPEED_THRESHOLD_MPS
        val arrivedAtAlightStop = (distToAlight <= ALIGHT_ARRIVAL_RADIUS_METERS && isSlowOrStopped) ||
            (stopsRemaining == 0 && nowSec >= alightEff + 15 && distToAlight <= 150.0)

        if (arrivedAtAlightStop) {
            val nextTransitIdx = cur.currentTransitLegIndex + 1
            val nextTransit = journey.transitLegs.getOrNull(nextTransitIdx)
            virtualRiderTracker.reset()
            offGraphWalker.reset()

            if (nextTransit != null) {
                val transferDist = GeoUtils.haversineMeters(
                    currentLeg.alightingStop.latitude, currentLeg.alightingStop.longitude,
                    nextTransit.boardingStop.latitude, nextTransit.boardingStop.longitude
                )
                val nextPhase = if (transferDist > 30.0 || findTransferWalkLeg(journey, cur.currentTransitLegIndex) != null) {
                    TripPhase.TRANSFER_WALK
                } else {
                    TripPhase.WAITING_AT_STOP
                }
                val nextEta = NavigationTimeUtils.secondsToEtaMillis(
                    nowMillis, nowSec, nextTransit.boardingStop.effectiveTimeSec
                )
                return cur.copy(
                    phase = nextPhase,
                    currentTransitLegIndex = nextTransitIdx,
                    currentStopIndex = 0,
                    stopsRemaining = nextTransit.stopsPassed,
                    totalStopsInCurrentLeg = nextTransit.stopsPassed,
                    estimatedPosition = activePos,
                    bearingDeg = activeBearing,
                    positionSource = PositionSource.DEVICE_GPS,
                    isScheduleFallback = false,
                    distanceToTargetMeters = transferDist,
                    etaMillis = nextEta,
                    countdownMinutes = NavigationTimeUtils.roundCountdownMinutes(nextEta, nowMillis),
                    gpsRequired = true,
                    gpsHighAccuracy = true,
                    gpsWokenForExit = false,
                    exitAlertLegIndex = null,
                    progressPct = progressPct
                )
            } else {
                // Последний транспортный сегмент завершён -> FINAL_WALK (где проверится удержание < 45 м / 15 с)
                val dest = resolveFinalDestination(journey)
                val distToDest = GeoUtils.haversineMeters(activePos.latitude, activePos.longitude, dest.latitude, dest.longitude)
                val finalEta = NavigationTimeUtils.secondsToEtaMillis(nowMillis, nowSec, journey.arrivalTimeSec)
                return cur.copy(
                    phase = TripPhase.FINAL_WALK,
                    currentStopIndex = currentLeg.stops.lastIndex,
                    stopsRemaining = 0,
                    estimatedPosition = activePos,
                    bearingDeg = activeBearing,
                    positionSource = PositionSource.DEVICE_GPS,
                    isScheduleFallback = false,
                    distanceToTargetMeters = distToDest,
                    etaMillis = finalEta,
                    countdownMinutes = NavigationTimeUtils.roundCountdownMinutes(finalEta, nowMillis),
                    gpsRequired = true,
                    gpsHighAccuracy = true,
                    gpsWokenForExit = false,
                    exitAlertLegIndex = null,
                    progressPct = progressPct
                )
            }
        }

        return cur.copy(
            currentStopIndex = stopIdx,
            stopsRemaining = stopsRemaining,
            totalStopsInCurrentLeg = currentLeg.stopsPassed,
            estimatedPosition = activePos,
            bearingDeg = activeBearing,
            positionSource = activeSource,
            isScheduleFallback = isFallback,
            trackedVehicleId = matchedVehicle?.vehicleId ?: cur.trackedVehicleId,
            distanceToTargetMeters = distToAlight,
            waitingVehicleDistanceMeters = null,
            etaMillis = etaMillis,
            countdownMinutes = NavigationTimeUtils.roundCountdownMinutes(etaMillis, nowMillis),
            gpsRequired = gpsReq,
            gpsHighAccuracy = gpsHigh,
            gpsWokenForExit = wokenForExit,
            exitAlertLegIndex = if (shouldAlertExit) cur.currentTransitLegIndex else null,
            progressPct = progressPct,
            currentLegDelaySec = delay
        )
    }

    private fun handleTransferWalk(
        cur: NavigationState,
        journey: TransitJourney,
        currentLeg: JourneyLeg.TransitLeg?,
        nowMillis: Long,
        nowSec: Int,
        deviceLocation: DeviceLocationSample?,
        shapePoints: List<Pair<Double, Double>>,
        tripDelaySec: Int?,
        progressPct: Int
    ): NavigationState {
        if (currentLeg == null) {
            return cur.copy(phase = TripPhase.FINAL_WALK, progressPct = progressPct)
        }
        val transferWalk = findTransferWalkLeg(journey, cur.currentTransitLegIndex - 1)
        val targetLat = currentLeg.boardingStop.latitude
        val targetLon = currentLeg.boardingStop.longitude

        val offGraph = if (deviceLocation != null) {
            offGraphWalker.update(
                sample = deviceLocation,
                plannedPolyline = transferWalk?.polyline.orEmpty(),
                targetLat = targetLat,
                targetLon = targetLon
            )
        } else {
            cur.offGraphWalk
        }

        val distToNextStop = deviceLocation?.let {
            GeoUtils.haversineMeters(it.latitude, it.longitude, targetLat, targetLon)
        } ?: transferWalk?.distanceMeters?.toDouble()

        // Автопереход в ON_BOARD, если уже сели и поехали > 15 км/ч
        if (deviceLocation != null && VirtualRiderTracker.isMovementAlignedWithShape(deviceLocation, shapePoints)) {
            offGraphWalker.reset()
            return cur.copy(
                phase = TripPhase.ON_BOARD,
                estimatedPosition = GeoPoint(deviceLocation.latitude, deviceLocation.longitude),
                bearingDeg = deviceLocation.bearingDeg,
                positionSource = PositionSource.DEVICE_GPS,
                isScheduleFallback = false,
                offGraphWalk = OffGraphWalkState(),
                progressPct = progressPct
            )
        }

        // Прибытие на платформу пересадки
        if (distToNextStop != null && distToNextStop <= STOP_ARRIVAL_RADIUS_METERS) {
            offGraphWalker.reset()
            val delay = tripDelaySec ?: currentLeg.delaySeconds
            val depEff = currentLeg.boardingStop.scheduledTimeSec + delay
            val waitEta = NavigationTimeUtils.secondsToEtaMillis(nowMillis, nowSec, depEff)
            return cur.copy(
                phase = TripPhase.WAITING_AT_STOP,
                estimatedPosition = deviceLocation?.let { GeoPoint(it.latitude, it.longitude) } ?: cur.estimatedPosition,
                bearingDeg = deviceLocation?.bearingDeg,
                positionSource = PositionSource.DEVICE_GPS,
                isScheduleFallback = false,
                distanceToTargetMeters = distToNextStop,
                etaMillis = waitEta,
                countdownMinutes = NavigationTimeUtils.roundCountdownMinutes(waitEta, nowMillis),
                offGraphWalk = OffGraphWalkState(),
                gpsRequired = true,
                gpsHighAccuracy = true,
                progressPct = progressPct,
                currentLegDelaySec = delay
            )
        }

        val etaMillis = if (deviceLocation != null) {
            nowMillis + offGraph.estimatedRemainingSec * 1_000L
        } else {
            val depEff = currentLeg.boardingStop.scheduledTimeSec + (tripDelaySec ?: currentLeg.delaySeconds)
            NavigationTimeUtils.secondsToEtaMillis(nowMillis, nowSec, depEff)
        }

        return cur.copy(
            estimatedPosition = deviceLocation?.let { GeoPoint(it.latitude, it.longitude) } ?: cur.estimatedPosition,
            bearingDeg = deviceLocation?.bearingDeg ?: cur.bearingDeg,
            positionSource = PositionSource.DEVICE_GPS,
            isScheduleFallback = false,
            distanceToTargetMeters = distToNextStop,
            etaMillis = etaMillis,
            countdownMinutes = NavigationTimeUtils.roundCountdownMinutes(etaMillis, nowMillis),
            offGraphWalk = offGraph,
            gpsRequired = true,
            gpsHighAccuracy = true,
            progressPct = progressPct
        )
    }

    private fun handleFinalWalk(
        cur: NavigationState,
        journey: TransitJourney,
        nowMillis: Long,
        nowSec: Int,
        deviceLocation: DeviceLocationSample?,
        progressPct: Int
    ): NavigationState {
        val lastWalk = journey.legs.lastOrNull() as? JourneyLeg.WalkLeg
        val dest = resolveFinalDestination(journey)

        val offGraph = if (deviceLocation != null) {
            offGraphWalker.update(
                sample = deviceLocation,
                plannedPolyline = lastWalk?.polyline.orEmpty(),
                targetLat = dest.latitude,
                targetLon = dest.longitude
            )
        } else {
            cur.offGraphWalk
        }

        val distToDest = deviceLocation?.let {
            GeoUtils.haversineMeters(it.latitude, it.longitude, dest.latitude, dest.longitude)
        } ?: lastWalk?.distanceMeters?.toDouble()

        // Проверка завершения поездки: radius < 45 м непрерывно в течение 15 сек
        var holdSec = 0
        if (distToDest != null && distToDest < DESTINATION_ARRIVAL_RADIUS_METERS) {
            val enteredAt = destinationEnteredAtMs ?: nowMillis.also { destinationEnteredAtMs = it }
            val heldMs = (nowMillis - enteredAt).coerceAtLeast(0L)
            holdSec = (heldMs / 1_000L).toInt()
            if (heldMs >= DESTINATION_HOLD_DURATION_MS) {
                offGraphWalker.reset()
                return cur.copy(
                    phase = TripPhase.COMPLETED,
                    estimatedPosition = deviceLocation?.let { GeoPoint(it.latitude, it.longitude) } ?: dest,
                    positionSource = PositionSource.DEVICE_GPS,
                    isScheduleFallback = false,
                    distanceToTargetMeters = distToDest,
                    etaMillis = nowMillis,
                    countdownMinutes = 0,
                    offGraphWalk = OffGraphWalkState(),
                    gpsRequired = false,
                    gpsHighAccuracy = false,
                    destinationHoldSeconds = holdSec,
                    progressPct = 100
                )
            }
        } else {
            destinationEnteredAtMs = null
        }

        val etaMillis = if (deviceLocation != null) {
            nowMillis + offGraph.estimatedRemainingSec * 1_000L
        } else {
            NavigationTimeUtils.secondsToEtaMillis(nowMillis, nowSec, journey.arrivalTimeSec)
        }

        return cur.copy(
            estimatedPosition = deviceLocation?.let { GeoPoint(it.latitude, it.longitude) } ?: cur.estimatedPosition,
            bearingDeg = deviceLocation?.bearingDeg ?: cur.bearingDeg,
            positionSource = PositionSource.DEVICE_GPS,
            isScheduleFallback = false,
            distanceToTargetMeters = distToDest,
            etaMillis = etaMillis,
            countdownMinutes = NavigationTimeUtils.roundCountdownMinutes(etaMillis, nowMillis),
            offGraphWalk = offGraph,
            gpsRequired = true,
            gpsHighAccuracy = true,
            destinationHoldSeconds = holdSec,
            progressPct = progressPct
        )
    }

    private fun finalizeWalkApproach(nowMillis: Long) {
        val startLat = walkApproachStartLat
        val startLon = walkApproachStartLon
        val startMs = walkApproachStartMs
        val stopId = walkApproachStopId
        if (startLat != null && startLon != null && startMs != null && !stopId.isNullOrBlank()) {
            val actualSec = ((nowMillis - startMs) / 1_000L).toInt()
            if (actualSec in 15..3600 && walkApproachEstimatedSec > 0) {
                lastCompletedWalkApproach = CompletedWalkApproach(
                    startLat = startLat,
                    startLon = startLon,
                    stopId = stopId,
                    actualDurationSec = actualSec,
                    estimatedOsrmDurationSec = walkApproachEstimatedSec
                )
            }
        }
        clearWalkApproachTracking()
    }

    private fun clearWalkApproachTracking() {
        walkApproachStartLat = null
        walkApproachStartLon = null
        walkApproachStartMs = null
        walkApproachStopId = null
        walkApproachEstimatedSec = 0
    }

    private fun resolveCurrentStopIndex(
        leg: JourneyLeg.TransitLeg,
        pos: GeoPoint,
        vehicle: LiveVehicle?,
        nowSec: Int,
        delaySec: Int,
        minIdx: Int
    ): Int {
        if (leg.stops.isEmpty()) return 0
        if (vehicle?.currentStopId != null) {
            val byId = leg.stops.indexOfFirst { it.stopId == vehicle.currentStopId }
            if (byId >= minIdx) return byId
        }
        var bestIdx = minIdx.coerceIn(0, leg.stops.lastIndex)
        var bestDist = Double.MAX_VALUE
        for (i in bestIdx..leg.stops.lastIndex) {
            val s = leg.stops[i]
            val d = GeoUtils.haversineMeters(pos.latitude, pos.longitude, s.latitude, s.longitude)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        if (bestDist <= 1_200.0) return bestIdx

        var timeIdx = minIdx.coerceIn(0, leg.stops.lastIndex)
        for (i in timeIdx..leg.stops.lastIndex) {
            if (nowSec >= leg.stops[i].scheduledTimeSec + delaySec) timeIdx = i else break
        }
        return timeIdx
    }

    private fun hasFollowingWalkAfterCurrentLeg(journey: TransitJourney?, transitLegIndex: Int): Boolean {
        if (journey == null) return false
        val transitLegs = journey.transitLegs
        if (transitLegIndex < transitLegs.lastIndex) {
            return true // Пересадка (TRANSFER_WALK или переход к другой платформе)
        }
        val lastLeg = journey.legs.lastOrNull()
        return lastLeg is JourneyLeg.WalkLeg && lastLeg.distanceMeters >= 15
    }

    private fun findTransferWalkLeg(journey: TransitJourney, beforeTransitLegIndex: Int): JourneyLeg.WalkLeg? {
        var seenTransit = 0
        for (i in journey.legs.indices) {
            val leg = journey.legs[i]
            if (leg is JourneyLeg.TransitLeg) {
                if (seenTransit == beforeTransitLegIndex) {
                    return journey.legs.getOrNull(i + 1) as? JourneyLeg.WalkLeg
                }
                seenTransit++
            }
        }
        return null
    }

    private fun resolveFinalDestination(journey: TransitJourney): GeoPoint {
        val lastLeg = journey.legs.lastOrNull()
        return when (lastLeg) {
            is JourneyLeg.WalkLeg -> GeoPoint(lastLeg.toLat, lastLeg.toLon)
            is JourneyLeg.TransitLeg -> GeoPoint(lastLeg.alightingStop.latitude, lastLeg.alightingStop.longitude)
            null -> GeoPoint(0.0, 0.0)
        }
    }

    companion object {
        const val DESTINATION_ARRIVAL_RADIUS_METERS: Double = 45.0
        const val DESTINATION_HOLD_DURATION_MS: Long = 15_000L
        const val STOP_ARRIVAL_RADIUS_METERS: Double = 60.0
        const val ALIGHT_ARRIVAL_RADIUS_METERS: Double = 75.0
        const val EXIT_SPEED_THRESHOLD_MPS: Float = 2.8f
        const val EXIT_ALERT_DISTANCE_METERS: Double = 350.0
        const val BALANCED_WAKEUP_RADIUS_METERS: Double = 900.0
        const val ECO_PRE_EXIT_WAKEUP_SEC: Int = 90

        /**
         * Вычисляет требования к GPS телефона для текущего этапа и профиля энергопотребления.
         * Возвращает `(gpsRequired, gpsHighAccuracy, gpsWokenForExit)`.
         */
        fun computeGpsRequirement(
            phase: TripPhase,
            powerMode: PowerTrackingMode,
            distanceToAlightMeters: Double?,
            etaToAlightSec: Int,
            hasFollowingWalk: Boolean
        ): Triple<Boolean, Boolean, Boolean> {
            return when (phase) {
                TripPhase.WALKING_TO_STOP,
                TripPhase.TRANSFER_WALK,
                TripPhase.FINAL_WALK -> Triple(true, true, false)

                TripPhase.WAITING_AT_STOP -> Triple(true, powerMode != PowerTrackingMode.ECO, false)

                TripPhase.COMPLETED -> Triple(false, false, false)

                TripPhase.ON_BOARD -> when (powerMode) {
                    PowerTrackingMode.ECO -> {
                        val wakeSoon = hasFollowingWalk && etaToAlightSec in 0..ECO_PRE_EXIT_WAKEUP_SEC
                        Triple(wakeSoon, wakeSoon, wakeSoon)
                    }
                    PowerTrackingMode.BALANCED -> {
                        val nearExit = distanceToAlightMeters != null && distanceToAlightMeters <= BALANCED_WAKEUP_RADIUS_METERS
                        Triple(nearExit, nearExit, nearExit)
                    }
                    PowerTrackingMode.PRECISE -> Triple(true, true, false)
                }
            }
        }
    }
}
