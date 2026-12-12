package pl.poznan.pyrtransit.domain.routing

import androidx.compose.runtime.Immutable
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.domain.model.PlatformLineDirection
import pl.poznan.pyrtransit.domain.model.StopPlatformInfo
import pl.poznan.pyrtransit.domain.model.TransportMode

/**
 * Объединённый маркер остановки на карте: группирует все платформы с одинаковым названием
 * в пределах [StopVirtualBoardBuilder.SAME_NAME_CLUSTER_RADIUS_METERS] в один кружок.
 */
@Immutable
data class MapStopCluster(
    val clusterId: String,
    val stopName: String,
    val stopIds: List<String>,
    val latitude: Double,
    val longitude: Double,
    val zones: List<String>,
    val hasTram: Boolean,
    val hasBus: Boolean,
    val hasRail: Boolean,
    val boardingDirections: List<PlatformLineDirection>
)

@Immutable
data class StopBoardRouteEntry(
    val routeShortName: String,
    val routeType: Int,
    val routeColorHex: String?,
    val isTram: Boolean,
    val isRail: Boolean,
    val isNight: Boolean,
    val headsigns: List<String>,
    val platformLabels: List<String>,
    val nextDepartureSec: Int?,
    val nextDelaySec: Int,
    val hasRealtimeSignal: Boolean
)

@Immutable
data class StopBoardDeparture(
    val tripId: String,
    val stopId: String,
    val platformLabel: String?,
    val routeShortName: String,
    val routeType: Int,
    val routeColorHex: String?,
    val isTram: Boolean,
    val isRail: Boolean,
    val isNight: Boolean,
    val headsign: String,
    val scheduledDepartureSec: Int,
    val predictedDepartureSec: Int,
    val delaySeconds: Int,
    val hasRealtimeSignal: Boolean,
    val isApproaching: Boolean,
    val isOnDemand: Boolean,
    val matchedVehicleId: String?,
    val effectiveDepartureEpochMs: Long = 0L
)

@Immutable
data class StopVirtualBoard(
    val stopId: String,
    val stopName: String,
    val platformLabel: String?,
    val zoneId: String,
    val zones: List<String> = listOf(zoneId),
    val latitude: Double,
    val longitude: Double,
    val hasTram: Boolean,
    val hasBus: Boolean,
    val hasRail: Boolean,
    val siblingPlatformCount: Int,
    val includeAllSiblingPlatforms: Boolean,
    val routes: List<StopBoardRouteEntry>,
    val departures: List<StopBoardDeparture>,
    val generatedAtEpochMs: Long,
    val referenceNowSec: Int
)

/**
 * Построитель табло остановки (список маршрутов + виртуальное табло отправлений с GTFS-RT)
 * поверх zero-copy [RaptorSchedule] без лишних SQL-запросов.
 */
object StopVirtualBoardBuilder {

    const val DEFAULT_WINDOW_MINUTES: Int = 120
    const val DEFAULT_MAX_DEPARTURES: Int = 40
    /** Порог удаления ушедших рейсов с виртуального табло остановки: 30 секунд (30_000 мс) после расчётного отправления. */
    const val DEPARTED_CUTOFF_SEC: Int = 30
    const val DEPARTED_CUTOFF_MS: Long = DEPARTED_CUTOFF_SEC * 1_000L
    /** Максимальное расстояние между платформами с одним названием для объединения в один кружок на карте. */
    const val SAME_NAME_CLUSTER_RADIUS_METERS: Double = 650.0
    private const val MAX_LOOKBACK_FOR_DELAYED_SEC: Int = 45 * 60
    private const val OVERNIGHT_CUTOFF_SEC: Int = 5 * 3600

    /**
     * Фильтрует отправления табло относительно текущего системного времени [nowEpochMs]:
     * удаляет рейсы, фактическое/расчётное время отправления которых прошло более [cutoffMs] назад
     * (`effectiveDepartureEpochMs < nowEpochMs - cutoffMs`), и учитывает выбранный фильтр линии [lineFilter].
     */
    fun filterActiveDepartures(
        departures: List<StopBoardDeparture>,
        nowEpochMs: Long,
        lineFilter: String? = null,
        cutoffMs: Long = DEPARTED_CUTOFF_MS
    ): List<StopBoardDeparture> {
        val cleanLine = lineFilter?.trim()?.takeIf { it.isNotEmpty() }
        val cutoffEpochMs = nowEpochMs - cutoffMs
        return departures.filter { dep ->
            val timeOk = dep.effectiveDepartureEpochMs == 0L || dep.effectiveDepartureEpochMs >= cutoffEpochMs
            val lineOk = cleanLine == null || dep.routeShortName.equals(cleanLine, ignoreCase = true)
            timeOk && lineOk
        }
    }

    /**
     * Объединяет отдельные платформы [StopPlatformInfo] с одинаковым нормализованным названием
     * в один маркер [MapStopCluster] (с защитой по радиусу [clusterRadiusMeters], чтобы не сливать
     * одноимённые остановки в разных населённых пунктах).
     */
    fun clusterPlatformsByName(
        platforms: List<StopPlatformInfo>,
        clusterRadiusMeters: Double = SAME_NAME_CLUSTER_RADIUS_METERS
    ): List<MapStopCluster> {
        if (platforms.isEmpty()) return emptyList()
        val byName = LinkedHashMap<String, MutableList<StopPlatformInfo>>()
        for (p in platforms) {
            val key = RaptorData.normalizeStopName(p.stopName)
            byName.getOrPut(key) { ArrayList(2) }.add(p)
        }

        val clusters = ArrayList<MapStopCluster>(byName.size)
        for ((_, sameNameList) in byName) {
            val visited = BooleanArray(sameNameList.size)
            for (i in sameNameList.indices) {
                if (visited[i]) continue
                visited[i] = true
                val component = ArrayList<StopPlatformInfo>(sameNameList.size)
                val queue = ArrayDeque<Int>()
                queue.addLast(i)
                while (queue.isNotEmpty()) {
                    val curIdx = queue.removeFirst()
                    val cur = sameNameList[curIdx]
                    component.add(cur)
                    for (j in sameNameList.indices) {
                        if (visited[j]) continue
                        val cand = sameNameList[j]
                        if (GeoUtils.haversineMeters(cur.latitude, cur.longitude, cand.latitude, cand.longitude) <= clusterRadiusMeters) {
                            visited[j] = true
                            queue.addLast(j)
                        }
                    }
                }

                val first = component.first()
                val avgLat = component.map { it.latitude }.average()
                val avgLon = component.map { it.longitude }.average()
                val zones = component
                    .map { it.zoneId.trim().uppercase() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .sorted()
                    .ifEmpty { listOf("A") }
                val mergedDirs = LinkedHashMap<String, PlatformLineDirection>()
                for (p in component) {
                    for (d in p.boardingDirections) {
                        val dk = "${d.routeShortName.uppercase()}|${d.headsign.lowercase()}"
                        mergedDirs.putIfAbsent(dk, d)
                    }
                }
                clusters.add(
                    MapStopCluster(
                        clusterId = first.stopId,
                        stopName = first.stopName.trim(),
                        stopIds = component.map { it.stopId },
                        latitude = avgLat,
                        longitude = avgLon,
                        zones = zones,
                        hasTram = component.any { it.hasTram },
                        hasBus = component.any { it.hasBus },
                        hasRail = component.any { it.hasRail },
                        boardingDirections = mergedDirs.values.toList()
                    )
                )
            }
        }
        return clusters
    }

    fun build(
        schedule: RaptorSchedule,
        primaryPlatform: StopPlatformInfo,
        targetStopIds: List<String>,
        platformLabelsByStopId: Map<String, String>,
        siblingPlatformCount: Int,
        includeAllSiblingPlatforms: Boolean,
        nowTimeSec: Int,
        delayProvider: (tripId: String, stopId: String, stopSequence: Int) -> Int? = { _, _, _ -> null },
        vehicles: List<LiveVehicle> = emptyList(),
        overnightSchedule: RaptorSchedule? = null,
        windowMinutes: Int = DEFAULT_WINDOW_MINUTES,
        maxDepartures: Int = DEFAULT_MAX_DEPARTURES,
        nowEpochMs: Long = System.currentTimeMillis(),
        zonesOverride: List<String>? = null,
        routeShortNameFilter: String? = null
    ): StopVirtualBoard {
        val windowSec = windowMinutes.coerceIn(15, 360) * 60
        val vehicleByTripKey = buildVehicleLookup(vehicles)

        data class RouteAcc(
            val shortName: String,
            val routeType: Int,
            val colorHex: String?,
            val isTram: Boolean,
            val isRail: Boolean,
            val isNight: Boolean,
            val headsigns: LinkedHashSet<String> = LinkedHashSet(),
            val platforms: LinkedHashSet<String> = LinkedHashSet()
        )

        val routeAccumulators = LinkedHashMap<String, RouteAcc>()
        val departures = ArrayList<StopBoardDeparture>(64)
        val seenDepartureKeys = HashSet<String>(64)

        fun scanSchedule(
            sched: RaptorSchedule,
            overnightOnly: Boolean
        ) {
            for (sId in targetStopIds) {
                val sIdx = sched.stopIdToIndex[sId] ?: continue
                val platLabel = platformLabelsByStopId[sId]?.takeIf { it.isNotBlank() }
                val pStart = sched.stopPatternStart(sIdx)
                val pEnd = sched.stopPatternEnd(sIdx)
                for (k in pStart until pEnd) {
                    val pIdx = sched.stopPatternAt(k)
                    val pos = sched.stopPatternPosAt(k)
                    val pCount = sched.patternStopCount(pIdx)
                    // Конечная остановка только для высадки — пропускаем
                    if (pos >= pCount - 1) continue

                    val shortName = sched.patternRouteShortName[pIdx].trim()
                    if (shortName.isEmpty()) continue
                    val routeType = sched.patternRouteType[pIdx]
                    val headsign = sched.patternHeadsign[pIdx].trim()
                    val colorHex = sched.patternRouteColor[pIdx]
                    val isTram = routeType == 0 || routeType == 900
                    val isRail = routeType == 2 || routeType == 100 || routeType == 109
                    val isNight = TransportMode.isNightLine(shortName)

                    val routeKey = "${shortName.uppercase()}|$routeType"
                    val acc = routeAccumulators.getOrPut(routeKey) {
                        RouteAcc(
                            shortName = shortName,
                            routeType = routeType,
                            colorHex = colorHex,
                            isTram = isTram,
                            isRail = isRail,
                            isNight = isNight
                        )
                    }
                    if (headsign.isNotEmpty()) acc.headsigns.add(headsign)
                    if (platLabel != null) acc.platforms.add(platLabel)

                    val tStart = sched.patternTripStart(pIdx)
                    val tEnd = sched.patternTripEnd(pIdx)
                    for (tIdx in tStart until tEnd) {
                        if (!sched.tripCanBoardAt(tIdx, pos)) continue
                        val rawSchedSec = sched.tripDepartureAt(tIdx, pos)

                        fun evaluateTrip(effectiveSchedSec: Int, keySuffix: String) {
                            if (effectiveSchedSec < nowTimeSec - MAX_LOOKBACK_FOR_DELAYED_SEC) return
                            if (effectiveSchedSec > nowTimeSec + windowSec + 15 * 60) return

                            val tripId = sched.tripId(tIdx)
                            val dedupKey = "$tripId|$sId|$effectiveSchedSec|$keySuffix"
                            if (!seenDepartureKeys.add(dedupKey)) return

                            val stopSeq = pos + 1
                            val liveDelay = delayProvider(tripId, sId, stopSeq)
                            val matchedVehicle = findVehicleForTrip(tripId, vehicleByTripKey)
                            val rawDelay = liveDelay ?: matchedVehicle?.inferredDelaySeconds ?: 0
                            // На начальной конечной остановке (pos == 0) транспорт в отстое перед стартом рейса
                            // не может отправляться «przed czasem» (отрицательные задержки обнуляем).
                            val effectiveDelay = if (pos == 0 && rawDelay < 0) 0 else rawDelay
                            val hasRealtime = liveDelay != null || matchedVehicle != null
                            val predSec = effectiveSchedSec + effectiveDelay
                            val deltaSec = predSec - nowTimeSec

                            if (deltaSec > windowSec) return

                            val effectiveDepartureEpochMs = nowEpochMs + deltaSec * 1_000L
                            // Удаляем рейсы, фактическое/расчётное время отправления которых прошло более 30 секунд назад
                            if (effectiveDepartureEpochMs < nowEpochMs - DEPARTED_CUTOFF_MS) return

                            val isApproaching = deltaSec <= 59

                            departures.add(
                                StopBoardDeparture(
                                    tripId = tripId,
                                    stopId = sId,
                                    platformLabel = platLabel,
                                    routeShortName = shortName,
                                    routeType = routeType,
                                    routeColorHex = colorHex,
                                    isTram = isTram,
                                    isRail = isRail,
                                    isNight = isNight,
                                    headsign = headsign,
                                    scheduledDepartureSec = effectiveSchedSec,
                                    predictedDepartureSec = predSec,
                                    delaySeconds = effectiveDelay,
                                    hasRealtimeSignal = hasRealtime,
                                    isApproaching = isApproaching,
                                    isOnDemand = sched.tripIsOnDemandAt(tIdx, pos),
                                    matchedVehicleId = matchedVehicle?.vehicleId,
                                    effectiveDepartureEpochMs = effectiveDepartureEpochMs
                                )
                            )
                        }

                        if (!overnightOnly && sched.isTripActiveOnTargetDay(tIdx)) {
                            evaluateTrip(rawSchedSec, "d")
                        }
                        if (nowTimeSec < OVERNIGHT_CUTOFF_SEC &&
                            rawSchedSec >= 86_400 &&
                            sched.hasOvernightTrips &&
                            sched.isTripActiveOnPrevDay(tIdx)
                        ) {
                            evaluateTrip(rawSchedSec - 86_400, "p")
                        }
                    }
                }
            }
        }

        scanSchedule(schedule, overnightOnly = false)
        if (nowTimeSec < OVERNIGHT_CUTOFF_SEC && overnightSchedule != null) {
            scanSchedule(overnightSchedule, overnightOnly = true)
        }

        departures.sortWith(
            compareBy<StopBoardDeparture>(
                { it.predictedDepartureSec },
                { it.scheduledDepartureSec },
                { naturalLineOrderKey(it.routeShortName) },
                { it.routeShortName }
            )
        )

        val nextByRouteKey = HashMap<String, StopBoardDeparture>(routeAccumulators.size * 2)
        for (dep in departures) {
            val rk = "${dep.routeShortName.uppercase()}|${dep.routeType}"
            if (rk !in nextByRouteKey) {
                nextByRouteKey[rk] = dep
            }
        }

        val sortedRoutes = routeAccumulators.entries.map { (rk, acc) ->
            val nextDep = nextByRouteKey[rk]
            StopBoardRouteEntry(
                routeShortName = acc.shortName,
                routeType = acc.routeType,
                routeColorHex = acc.colorHex,
                isTram = acc.isTram,
                isRail = acc.isRail,
                isNight = acc.isNight,
                headsigns = acc.headsigns.toList(),
                platformLabels = acc.platforms.toList(),
                nextDepartureSec = nextDep?.predictedDepartureSec,
                nextDelaySec = nextDep?.delaySeconds ?: 0,
                hasRealtimeSignal = nextDep?.hasRealtimeSignal ?: false
            )
        }.sortedWith(
            compareBy<StopBoardRouteEntry>(
                { routeCategoryOrder(it) },
                { naturalLineOrderKey(it.routeShortName) },
                { it.routeShortName }
            )
        )

        val cleanLineFilter = routeShortNameFilter?.trim()?.takeIf { it.isNotEmpty() }
        val filteredForBoard = if (cleanLineFilter != null) {
            departures.filter { it.routeShortName.equals(cleanLineFilter, ignoreCase = true) }
        } else {
            departures
        }
        val limitedDepartures = if (filteredForBoard.size > maxDepartures) {
            filteredForBoard.subList(0, maxDepartures).toList()
        } else {
            filteredForBoard
        }

        val resolvedZones = (zonesOverride?.takeIf { it.isNotEmpty() } ?: listOf(primaryPlatform.zoneId))
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .ifEmpty { listOf("A") }

        return StopVirtualBoard(
            stopId = primaryPlatform.stopId,
            stopName = primaryPlatform.stopName,
            platformLabel = primaryPlatform.stopCode?.takeIf { it.isNotBlank() }
                ?: primaryPlatform.platformCode.takeIf { it.isNotBlank() },
            zoneId = resolvedZones.first(),
            zones = resolvedZones,
            latitude = primaryPlatform.latitude,
            longitude = primaryPlatform.longitude,
            hasTram = primaryPlatform.hasTram || departures.any { it.isTram } || sortedRoutes.any { it.isTram },
            hasBus = primaryPlatform.hasBus || departures.any { !it.isTram && !it.isRail } || sortedRoutes.any { !it.isTram && !it.isRail },
            hasRail = primaryPlatform.hasRail || departures.any { it.isRail } || sortedRoutes.any { it.isRail },
            siblingPlatformCount = siblingPlatformCount.coerceAtLeast(1),
            includeAllSiblingPlatforms = includeAllSiblingPlatforms,
            routes = sortedRoutes,
            departures = limitedDepartures,
            generatedAtEpochMs = nowEpochMs,
            referenceNowSec = nowTimeSec
        )
    }

    private fun buildVehicleLookup(vehicles: List<LiveVehicle>): Map<String, LiveVehicle> {
        if (vehicles.isEmpty()) return emptyMap()
        val map = HashMap<String, LiveVehicle>(vehicles.size * 3)
        for (v in vehicles) {
            v.resolvedTripIdxKey?.takeIf { it.isNotBlank() }?.let { map.putIfAbsent(it, v) }
            val raw = v.tripId?.takeIf { it.isNotBlank() } ?: continue
            map.putIfAbsent(raw, v)
            val stripped = RealtimeRepository.stripSchedulePrefixes(raw)
            if (stripped != raw) map.putIfAbsent(stripped, v)
        }
        return map
    }

    private fun findVehicleForTrip(
        tripId: String,
        lookup: Map<String, LiveVehicle>
    ): LiveVehicle? {
        if (lookup.isEmpty() || tripId.isBlank()) return null
        lookup[tripId]?.let { return it }
        val stripped = RealtimeRepository.stripSchedulePrefixes(tripId)
        return lookup[stripped]
    }

    private fun routeCategoryOrder(entry: StopBoardRouteEntry): Int = when {
        entry.isTram && !entry.isNight -> 0
        !entry.isRail && !entry.isNight -> 1
        entry.isNight -> 2
        else -> 3
    }

    private fun naturalLineOrderKey(shortName: String): Int {
        val digits = shortName.takeWhile { it.isDigit() }
        return digits.toIntOrNull() ?: Int.MAX_VALUE
    }
}
