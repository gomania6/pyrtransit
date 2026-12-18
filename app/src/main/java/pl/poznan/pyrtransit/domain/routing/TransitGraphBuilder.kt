package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TransferEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import kotlin.math.roundToInt

/**
 * Строит компактный In-Memory [RaptorData] на базе примитивных массивов (`IntArray`)
 * из данных Room для одного календарного дня.
 */
object TransitGraphBuilder {

    const val OVERNIGHT_TRIP_PREFIX = "prev_"
    private const val SECONDS_PER_DAY = 86_400

    fun stripOvernightPrefix(tripId: String): String =
        tripId.removePrefix(OVERNIGHT_TRIP_PREFIX)

    /**
     * Объединяет рейсы текущего календарного дня с ночными рейсами вчерашнего календарного дня,
     * у которых время отправления/прибытия >= 24:00:00 (например, `25:15:00` -> `01:15`, `29:00:00` -> `05:00`).
     * Времена сдвигаются на `-86400` сек, а `tripId` получает префикс [OVERNIGHT_TRIP_PREFIX].
     */
    fun mergeYesterdayOvernightTrips(
        todayTrips: List<TripEntity>,
        todayStopTimes: List<StopTimeEntity>,
        yesterdayTrips: List<TripEntity>,
        yesterdayStopTimes: List<StopTimeEntity>
    ): Pair<List<TripEntity>, List<StopTimeEntity>> {
        if (yesterdayTrips.isEmpty() || yesterdayStopTimes.isEmpty()) {
            return todayTrips to todayStopTimes
        }

        val yestByTrip = HashMap<String, MutableList<StopTimeEntity>>(yesterdayTrips.size * 2)
        for (st in yesterdayStopTimes) {
            yestByTrip.getOrPut(st.tripId) { ArrayList(12) }.add(st)
        }

        val existingTripIds = HashSet<String>(todayTrips.size * 2)
        for (t in todayTrips) {
            existingTripIds.add(t.tripId)
        }

        val extraTrips = ArrayList<TripEntity>()
        val extraStopTimes = ArrayList<StopTimeEntity>()

        for (trip in yesterdayTrips) {
            val stList = yestByTrip[trip.tripId] ?: continue
            if (stList.size < 2) continue
            val hasAfterMidnight = stList.any {
                it.departureTimeSec >= SECONDS_PER_DAY || it.arrivalTimeSec >= SECONDS_PER_DAY
            }
            if (!hasAfterMidnight) continue

            val prefixedId = OVERNIGHT_TRIP_PREFIX + trip.tripId
            if (!existingTripIds.add(prefixedId)) continue

            extraTrips.add(trip.copy(tripId = prefixedId))
            for (st in stList) {
                extraStopTimes.add(
                    st.copy(
                        tripId = prefixedId,
                        arrivalTimeSec = st.arrivalTimeSec - SECONDS_PER_DAY,
                        departureTimeSec = st.departureTimeSec - SECONDS_PER_DAY
                    )
                )
            }
        }

        if (extraTrips.isEmpty()) {
            return todayTrips to todayStopTimes
        }
        return (todayTrips + extraTrips) to (todayStopTimes + extraStopTimes)
    }

    private data class PatternKey(
        val routeId: String,
        val stopIndices: List<Int>
    )

    private data class TripWithTimes(
        val trip: TripEntity,
        val stopTimes: List<StopTimeEntity>
    )

    fun build(
        serviceDateYyyymmdd: Int,
        stops: List<StopEntity>,
        routes: List<RouteEntity>,
        trips: List<TripEntity>,
        stopTimes: List<StopTimeEntity>,
        transfers: List<TransferEntity>
    ): RaptorData {
        val stopCount = stops.size
        val stopIds = Array(stopCount) { stops[it].stopId }
        val stopNames = Array(stopCount) { stops[it].stopName }
        val stopLats = DoubleArray(stopCount) { stops[it].stopLat }
        val stopLons = DoubleArray(stopCount) { stops[it].stopLon }
        val stopZones = Array(stopCount) { stops[it].zoneId.ifBlank { "A" } }
        val stopPlatforms = Array(stopCount) { stops[it].platformCode }
        val stopIdToIndex = HashMap<String, Int>(stopCount * 2)
        for (i in 0 until stopCount) {
            stopIdToIndex[stopIds[i]] = i
        }

        val routeById = routes.associateBy { it.routeId }
        val tripById = trips.associateBy { it.tripId }

        // Группируем stop_times по trip_id (они уже отсортированы по trip_id, stop_sequence)
        val stopTimesByTrip = HashMap<String, MutableList<StopTimeEntity>>(trips.size * 2)
        for (st in stopTimes) {
            if (st.tripId !in tripById || st.stopId !in stopIdToIndex) continue
            stopTimesByTrip.getOrPut(st.tripId) { ArrayList(16) }.add(st)
        }

        // Группируем рейсы в паттерны с идентичной последовательностью остановок
        val patternMap = LinkedHashMap<PatternKey, MutableList<TripWithTimes>>()
        for ((tripId, stList) in stopTimesByTrip) {
            if (stList.size < 2) continue
            stList.sortBy { it.stopSequence }
            val trip = tripById[tripId] ?: continue
            val stopSeq = ArrayList<Int>(stList.size)
            for (st in stList) {
                val idx = stopIdToIndex[st.stopId] ?: continue
                stopSeq.add(idx)
            }
            if (stopSeq.size < 2) continue
            val key = PatternKey(trip.routeId, stopSeq)
            patternMap.getOrPut(key) { ArrayList() }.add(TripWithTimes(trip, stList))
        }

        val patternCount = patternMap.size
        val patternStopOffsets = IntArray(patternCount + 1)
        val patternTripOffsets = IntArray(patternCount + 1)
        val patternRouteShortName = Array(patternCount) { "" }
        val patternRouteType = IntArray(patternCount)
        val patternRouteColor = arrayOfNulls<String>(patternCount)
        val patternHeadsign = Array(patternCount) { "" }
        val patternAgency = Array(patternCount) { "ZTM" }

        var totalPatternStops = 0
        var totalTrips = 0
        var totalStopTimeEntries = 0

        val entries = patternMap.entries.toList()
        for (p in entries.indices) {
            val (key, pTrips) = entries[p]
            // Сортируем рейсы внутри паттерна по времени отправления с первой остановки
            pTrips.sortBy { it.stopTimes.first().departureTimeSec }

            patternStopOffsets[p] = totalPatternStops
            patternTripOffsets[p] = totalTrips
            totalPatternStops += key.stopIndices.size
            totalTrips += pTrips.size
            totalStopTimeEntries += pTrips.size * key.stopIndices.size

            val route = routeById[key.routeId]
            patternRouteShortName[p] = route?.shortName ?: key.routeId
            patternRouteType[p] = route?.routeType ?: 3
            patternRouteColor[p] = route?.routeColor
            patternHeadsign[p] = pTrips.firstOrNull()?.trip?.tripHeadsign
                ?.ifBlank { route?.longName.orEmpty() }
                .orEmpty()
            patternAgency[p] = route?.agencyId?.trim()?.ifEmpty { "ZTM" } ?: "ZTM"
        }
        patternStopOffsets[patternCount] = totalPatternStops
        patternTripOffsets[patternCount] = totalTrips

        val patternStops = IntArray(totalPatternStops)
        val tripIds = Array(totalTrips) { "" }
        val tripShapeIds = Array(totalTrips) { "" }
        val tripPatternIndex = IntArray(totalTrips)
        val tripWheelchairAccessible = IntArray(totalTrips)
        val tripStopTimeOffsets = IntArray(totalTrips + 1)
        val arrivalTimesSec = IntArray(totalStopTimeEntries)
        val departureTimesSec = IntArray(totalStopTimeEntries)
        val stopTimeOnDemand = ByteArray(totalStopTimeEntries)

        // Для обратного индекса stop -> (pattern, pos)
        val stopPatternCounts = IntArray(stopCount)

        var psCursor = 0
        var tripCursor = 0
        var stCursor = 0

        for (p in entries.indices) {
            val (key, pTrips) = entries[p]
            for (sIdx in key.stopIndices) {
                patternStops[psCursor++] = sIdx
                stopPatternCounts[sIdx]++
            }
            for (twt in pTrips) {
                tripIds[tripCursor] = twt.trip.tripId
                tripShapeIds[tripCursor] = twt.trip.shapeId
                tripPatternIndex[tripCursor] = p
                tripWheelchairAccessible[tripCursor] = twt.trip.wheelchairAccessible
                tripStopTimeOffsets[tripCursor] = stCursor
                for (st in twt.stopTimes) {
                    arrivalTimesSec[stCursor] = st.arrivalTimeSec
                    departureTimesSec[stCursor] = st.departureTimeSec
                    stopTimeOnDemand[stCursor] = (st.isOnDemand and 0x07).toByte()
                    stCursor++
                }
                tripCursor++
            }
        }
        tripStopTimeOffsets[totalTrips] = stCursor

        // Строим CSR-массивы обратного индекса stop -> patterns
        val stopToPatternOffsets = IntArray(stopCount + 1)
        var totalStopPatterns = 0
        for (s in 0 until stopCount) {
            stopToPatternOffsets[s] = totalStopPatterns
            totalStopPatterns += stopPatternCounts[s]
        }
        stopToPatternOffsets[stopCount] = totalStopPatterns

        val stopToPatterns = IntArray(totalStopPatterns)
        val stopToPatternPos = IntArray(totalStopPatterns)
        val stopFillCursor = stopToPatternOffsets.copyOf()

        for (p in entries.indices) {
            val pStart = patternStopOffsets[p]
            val pEnd = patternStopOffsets[p + 1]
            for (pos in 0 until (pEnd - pStart)) {
                val sIdx = patternStops[pStart + pos]
                val writeIdx = stopFillCursor[sIdx]++
                stopToPatterns[writeIdx] = p
                stopToPatternPos[writeIdx] = pos
            }
        }

        // Строим CSR-массивы пеших пересадок (Footpaths) + связываем ж/д станции с узлами ZTM (350 м)
        // и применяем матрицу реального времени пересадок Познани.
        val fpByStop = Array<MutableList<TransferEntity>?>(stopCount) { null }
        val seenPairs = HashSet<Long>(transfers.size * 2 + 64)
        var totalFootpaths = 0

        fun edgePairKey(fromIdx: Int, toIdx: Int): Long =
            (fromIdx.toLong() shl 32) or (toIdx.toLong() and 0xFFFF_FFFFL)

        fun addFootpath(fromIdx: Int, toIdx: Int, tr: TransferEntity) {
            if (fromIdx == toIdx) return
            val key = edgePairKey(fromIdx, toIdx)
            if (!seenPairs.add(key)) return
            val list = fpByStop[fromIdx] ?: ArrayList<TransferEntity>(4).also { fpByStop[fromIdx] = it }
            list.add(tr)
            totalFootpaths++
        }

        for (tr in transfers) {
            val fromIdx = stopIdToIndex[tr.fromStopId] ?: continue
            val toIdx = stopIdToIndex[tr.toStopId] ?: continue
            addFootpath(fromIdx, toIdx, tr)
        }

        // Гарантируем двустороннее связывание ж/д станций (Poznań Główny, Górczyn, Garbary, Wschód, Starołęka и др.)
        // со всеми остановками ZTM в радиусе 350 м, даже если эти рёбра отсутствовали в transfers.txt
        val railIndices = ArrayList<Int>(64)
        for (i in 0 until stopCount) {
            if (PoznanHubTransferMatrix.isRailStationStop(stopIds[i], stopNames[i])) {
                railIndices.add(i)
            }
        }
        if (railIndices.isNotEmpty()) {
            val radius = PoznanHubTransferMatrix.RAIL_LINK_RADIUS_METERS
            val latDelta = radius / 111_132.0
            val lonDelta = radius / 65_000.0
            for (rIdx in railIndices) {
                val rLat = stopLats[rIdx]
                val rLon = stopLons[rIdx]
                for (zIdx in 0 until stopCount) {
                    if (zIdx == rIdx) continue
                    if (kotlin.math.abs(stopLats[zIdx] - rLat) > latDelta) continue
                    if (kotlin.math.abs(stopLons[zIdx] - rLon) > lonDelta) continue
                    val dist = GeoUtils.haversineMeters(rLat, rLon, stopLats[zIdx], stopLons[zIdx])
                    if (dist <= radius) {
                        val distInt = dist.roundToInt().coerceAtLeast(10)
                        val rawWalk = GeoUtils.walkingTimeSeconds(dist)
                        addFootpath(
                            rIdx,
                            zIdx,
                            TransferEntity(
                                fromStopId = stopIds[rIdx],
                                toStopId = stopIds[zIdx],
                                transferType = 2,
                                minTransferTimeSec = rawWalk,
                                distanceMeters = distInt
                            )
                        )
                        addFootpath(
                            zIdx,
                            rIdx,
                            TransferEntity(
                                fromStopId = stopIds[zIdx],
                                toStopId = stopIds[rIdx],
                                transferType = 2,
                                minTransferTimeSec = rawWalk,
                                distanceMeters = distInt
                            )
                        )
                    }
                }
            }
        }

        val footpathOffsets = IntArray(stopCount + 1)
        val footpathToStop = IntArray(totalFootpaths)
        val footpathWalkSec = IntArray(totalFootpaths)
        val footpathDistanceMeters = IntArray(totalFootpaths)
        var fpCursor = 0
        for (s in 0 until stopCount) {
            footpathOffsets[s] = fpCursor
            val list = fpByStop[s]
            if (list != null) {
                for (tr in list) {
                    val toIdx = stopIdToIndex[tr.toStopId] ?: continue
                    val distInt = tr.distanceMeters.coerceAtLeast(10)
                    val effectiveWalk = PoznanHubTransferMatrix.effectiveTransferWalkSeconds(
                        fromStopId = stopIds[s],
                        fromStopName = stopNames[s],
                        fromLat = stopLats[s],
                        fromLon = stopLons[s],
                        toStopId = stopIds[toIdx],
                        toStopName = stopNames[toIdx],
                        toLat = stopLats[toIdx],
                        toLon = stopLons[toIdx],
                        baseWalkSeconds = tr.minTransferTimeSec,
                        distanceMeters = distInt
                    ).coerceAtLeast(30)
                    footpathToStop[fpCursor] = toIdx
                    footpathWalkSec[fpCursor] = effectiveWalk
                    footpathDistanceMeters[fpCursor] = distInt
                    fpCursor++
                }
            }
        }
        footpathOffsets[stopCount] = fpCursor

        return RaptorData(
            serviceDateYyyymmdd = serviceDateYyyymmdd,
            stopCount = stopCount,
            stopIds = stopIds,
            stopNames = stopNames,
            stopLats = stopLats,
            stopLons = stopLons,
            stopZones = stopZones,
            stopPlatforms = stopPlatforms,
            stopIdToIndex = stopIdToIndex,
            patternCount = patternCount,
            patternStopOffsets = patternStopOffsets,
            patternStops = patternStops,
            patternTripOffsets = patternTripOffsets,
            patternRouteShortName = patternRouteShortName,
            patternRouteType = patternRouteType,
            patternRouteColor = patternRouteColor,
            patternHeadsign = patternHeadsign,
            patternAgency = patternAgency,
            tripCount = totalTrips,
            tripIds = tripIds,
            tripShapeIds = tripShapeIds,
            tripPatternIndex = tripPatternIndex,
            tripWheelchairAccessible = tripWheelchairAccessible,
            tripStopTimeOffsets = tripStopTimeOffsets,
            arrivalTimesSec = arrivalTimesSec,
            departureTimesSec = departureTimesSec,
            stopTimeOnDemand = stopTimeOnDemand,
            stopToPatternOffsets = stopToPatternOffsets,
            stopToPatterns = stopToPatterns,
            stopToPatternPos = stopToPatternPos,
            footpathOffsets = footpathOffsets,
            footpathToStop = footpathToStop,
            footpathWalkSec = footpathWalkSec,
            footpathDistanceMeters = footpathDistanceMeters
        )
    }
}
