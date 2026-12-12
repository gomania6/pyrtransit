package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.TripSettings
import pl.poznan.pyrtransit.domain.model.WalkingPace
import java.util.Random
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Стресс-бенчмарк `RaptorEngine` на синтетическом графе масштаба Познани:
 * - 3 500 остановок (сгруппированных по платформам, с предрассчитанными footpaths <= 400 м)
 * - 120 маршрутов (240 направленных паттернов: трамваи + автобусы + поезда)
 * - 40 000 рейсов в сутки
 * - активные фильтры и пеший радиус 10–15 мин (833–1250 м)
 */
class PoznanScaleRaptorBenchmarkTest {

    companion object {
        private const val STOP_COUNT = 3_500
        private const val ROUTE_COUNT = 120
        private const val PATTERN_COUNT = ROUTE_COUNT * 2 // 240 направленных паттернов
        private const val TARGET_TRIP_COUNT = 40_000
        private const val STOPS_PER_PATTERN = 18

        // Координатная сетка Познани (~14 км x 14 км)
        private const val MIN_LAT = 52.345
        private const val MAX_LAT = 52.465
        private const val MIN_LON = 16.820
        private const val MAX_LON = 17.010

        val poznanGraph: RaptorData by lazy { buildSyntheticPoznanGraph() }

        private fun buildSyntheticPoznanGraph(): RaptorData {
            val rnd = Random(20261212L)
            val stopIds = Array(STOP_COUNT) { "" }
            val stopNames = Array(STOP_COUNT) { "" }
            val stopLats = DoubleArray(STOP_COUNT)
            val stopLons = DoubleArray(STOP_COUNT)
            val stopZones = Array(STOP_COUNT) { "A" }
            val stopPlatforms = Array(STOP_COUNT) { "1" }
            val stopIdToIndex = HashMap<String, Int>(STOP_COUNT * 2)

            // 1 750 остановочных узлов по 2 платформы (~40 м друг от друга) = 3 500 остановок
            val groupCount = STOP_COUNT / 2
            val gridSide = 42 // 42 * 42 = 1764 узлов равномерно по городу
            val latStep = (MAX_LAT - MIN_LAT) / gridSide
            val lonStep = (MAX_LON - MIN_LON) / gridSide

            for (g in 0 until groupCount) {
                val gx = g % gridSide
                val gy = g / gridSide
                val baseLat = MIN_LAT + (gy + 0.15 + rnd.nextDouble() * 0.7) * latStep
                val baseLon = MIN_LON + (gx + 0.15 + rnd.nextDouble() * 0.7) * lonStep
                val distFromCenter = GeoUtils.fastFlatDistanceMeters(52.4064, 16.9252, baseLat, baseLon)
                val zone = if (distFromCenter > 6_500.0) "B" else "A"
                val name = "Przystanek_$g"

                for (p in 0 until 2) {
                    val idx = g * 2 + p
                    val id = "S_${g}_$p"
                    stopIds[idx] = id
                    stopNames[idx] = name
                    stopLats[idx] = baseLat + p * 0.00025
                    stopLons[idx] = baseLon + p * 0.00035
                    stopZones[idx] = zone
                    stopPlatforms[idx] = (p + 1).toString()
                    stopIdToIndex[id] = idx
                }
            }

            // Паттерны: 120 маршрутов * 2 направления = 240 паттернов по 18 остановок
            // Создаём горизонтальные, вертикальные и диагональные коридоры через центр, чтобы пересадки были реалистичными
            val patternStopOffsets = IntArray(PATTERN_COUNT + 1)
            val patternStops = IntArray(PATTERN_COUNT * STOPS_PER_PATTERN)
            val patternRouteShortName = Array(PATTERN_COUNT) { "" }
            val patternRouteType = IntArray(PATTERN_COUNT)
            val patternRouteColor = Array<String?>(PATTERN_COUNT) { null }
            val patternHeadsign = Array(PATTERN_COUNT) { "" }

            val stopPatternLists = Array(STOP_COUNT) { ArrayList<Int>(4) }
            val stopPatternPosLists = Array(STOP_COUNT) { ArrayList<Int>(4) }

            for (r in 0 until ROUTE_COUNT) {
                val isTram = r < 20
                val isRail = r >= 115
                val routeType = when {
                    isTram -> 0
                    isRail -> 2
                    else -> 3
                }
                val shortName = when {
                    isTram -> "${r + 1}"
                    isRail -> "KW${r - 114}"
                    else -> "${140 + (r - 20)}"
                }
                val color = if (isTram) "008844" else if (isRail) "CC2222" else "0066CC"

                // Генерируем коридор из 18 остановок через город
                val corridor = IntArray(STOPS_PER_PATTERN)
                val mode = r % 4
                val startRow = (r * 3) % (gridSide - 4)
                val startCol = (r * 5) % (gridSide - 4)
                val usedInCorridor = HashSet<Int>(STOPS_PER_PATTERN * 2)
                for (step in 0 until STOPS_PER_PATTERN) {
                    val frac = step.toDouble() / (STOPS_PER_PATTERN - 1)
                    val gy = when (mode) {
                        0 -> (startRow + (rnd.nextInt(3) - 1)).coerceIn(0, gridSide - 1)
                        1 -> (frac * (gridSide - 1)).roundToInt().coerceIn(0, gridSide - 1)
                        2 -> (frac * (gridSide - 1)).roundToInt().coerceIn(0, gridSide - 1)
                        else -> ((1.0 - frac) * (gridSide - 1)).roundToInt().coerceIn(0, gridSide - 1)
                    }
                    val gx = when (mode) {
                        0 -> (frac * (gridSide - 1)).roundToInt().coerceIn(0, gridSide - 1)
                        1 -> (startCol + (rnd.nextInt(3) - 1)).coerceIn(0, gridSide - 1)
                        2 -> (frac * (gridSide - 1)).roundToInt().coerceIn(0, gridSide - 1)
                        else -> (frac * (gridSide - 1)).roundToInt().coerceIn(0, gridSide - 1)
                    }
                    var gIdx = (gy * gridSide + gx).coerceIn(0, groupCount - 1)
                    while (!usedInCorridor.add(gIdx)) {
                        gIdx = (gIdx + 1) % groupCount
                    }
                    corridor[step] = gIdx * 2 // платформа 0 для прямого направления
                }

                for (dir in 0 until 2) {
                    val pIdx = r * 2 + dir
                    patternStopOffsets[pIdx] = pIdx * STOPS_PER_PATTERN
                    patternRouteShortName[pIdx] = shortName
                    patternRouteType[pIdx] = routeType
                    patternRouteColor[pIdx] = color
                    patternHeadsign[pIdx] = "Kierunek_${shortName}_$dir"

                    val baseOff = pIdx * STOPS_PER_PATTERN
                    for (pos in 0 until STOPS_PER_PATTERN) {
                        val sIdx = if (dir == 0) {
                            corridor[pos]
                        } else {
                            corridor[STOPS_PER_PATTERN - 1 - pos] + 1 // встречная платформа
                        }
                        patternStops[baseOff + pos] = sIdx
                        stopPatternLists[sIdx].add(pIdx)
                        stopPatternPosLists[sIdx].add(pos)
                    }
                }
            }
            patternStopOffsets[PATTERN_COUNT] = PATTERN_COUNT * STOPS_PER_PATTERN

            // 40 000 рейсов равномерно по 240 паттернам (~166-167 рейсов на паттерн, 04:30..23:30)
            val patternTripOffsets = IntArray(PATTERN_COUNT + 1)
            val baseTripsPerPattern = TARGET_TRIP_COUNT / PATTERN_COUNT
            val remainder = TARGET_TRIP_COUNT % PATTERN_COUNT
            var totalTrips = 0
            for (p in 0 until PATTERN_COUNT) {
                patternTripOffsets[p] = totalTrips
                totalTrips += baseTripsPerPattern + if (p < remainder) 1 else 0
            }
            patternTripOffsets[PATTERN_COUNT] = totalTrips

            val tripIds = Array(totalTrips) { "T_$it" }
            val tripShapeIds = Array(totalTrips) { "" }
            val tripPatternIndex = IntArray(totalTrips)
            val tripWheelchair = IntArray(totalTrips) { 1 }
            val tripStopTimeOffsets = IntArray(totalTrips + 1)
            val totalStopTimes = totalTrips * STOPS_PER_PATTERN
            val arrivalTimesSec = IntArray(totalStopTimes)
            val departureTimesSec = IntArray(totalStopTimes)

            val dayStartSec = 4 * 3600 + 30 * 60
            val daySpanSec = 19 * 3600 // 04:30 .. 23:30

            var stCursor = 0
            for (p in 0 until PATTERN_COUNT) {
                val tStart = patternTripOffsets[p]
                val tEnd = patternTripOffsets[p + 1]
                val count = tEnd - tStart
                val headway = daySpanSec.toDouble() / count.coerceAtLeast(1)
                val phaseOffset = (p % 11) * 45
                val hopSec = if (patternRouteType[p] == 0) 105 else if (patternRouteType[p] == 2) 150 else 120

                for (i in 0 until count) {
                    val tIdx = tStart + i
                    tripPatternIndex[tIdx] = p
                    tripStopTimeOffsets[tIdx] = stCursor
                    val dep0 = dayStartSec + phaseOffset + (i * headway).roundToInt()
                    for (pos in 0 until STOPS_PER_PATTERN) {
                        val t = dep0 + pos * hopSec
                        arrivalTimesSec[stCursor] = t
                        departureTimesSec[stCursor] = t
                        stCursor++
                    }
                }
            }
            tripStopTimeOffsets[totalTrips] = stCursor

            // Обратный индекс stop -> patterns
            val stopToPatternOffsets = IntArray(STOP_COUNT + 1)
            var totalSp = 0
            for (s in 0 until STOP_COUNT) {
                stopToPatternOffsets[s] = totalSp
                totalSp += stopPatternLists[s].size
            }
            stopToPatternOffsets[STOP_COUNT] = totalSp
            val stopToPatterns = IntArray(totalSp)
            val stopToPatternPos = IntArray(totalSp)
            var spCur = 0
            for (s in 0 until STOP_COUNT) {
                val ps = stopPatternLists[s]
                val pps = stopPatternPosLists[s]
                for (i in ps.indices) {
                    stopToPatterns[spCur] = ps[i]
                    stopToPatternPos[spCur] = pps[i]
                    spCur++
                }
            }

            // Предрасчитанные footpaths <= 400 м по пространственной сетке (O(N))
            val cellLat = 0.0040
            val cellLon = 0.0065
            val grid = HashMap<Long, ArrayList<Int>>(STOP_COUNT)
            fun cellKey(latC: Int, lonC: Int): Long = (latC.toLong() shl 32) or (lonC.toLong() and 0xFFFF_FFFFL)
            for (s in 0 until STOP_COUNT) {
                val key = cellKey(floor(stopLats[s] / cellLat).toInt(), floor(stopLons[s] / cellLon).toInt())
                grid.getOrPut(key) { ArrayList(6) }.add(s)
            }

            val fpOffsets = IntArray(STOP_COUNT + 1)
            val fpToList = ArrayList<Int>(STOP_COUNT * 6)
            val fpWalkList = ArrayList<Int>(STOP_COUNT * 6)
            val fpDistList = ArrayList<Int>(STOP_COUNT * 6)
            for (s in 0 until STOP_COUNT) {
                fpOffsets[s] = fpToList.size
                val lc = floor(stopLats[s] / cellLat).toInt()
                val nc = floor(stopLons[s] / cellLon).toInt()
                for (dl in -1..1) {
                    for (dn in -1..1) {
                        val bucket = grid[cellKey(lc + dl, nc + dn)] ?: continue
                        for (to in bucket) {
                            if (to == s) continue
                            val d = GeoUtils.fastFlatDistanceMeters(stopLats[s], stopLons[s], stopLats[to], stopLons[to])
                            if (d <= 400.0) {
                                val distInt = d.roundToInt().coerceAtLeast(1)
                                fpToList.add(to)
                                fpWalkList.add(GeoUtils.walkingTimeSeconds(d, 1.15))
                                fpDistList.add(distInt)
                            }
                        }
                    }
                }
            }
            fpOffsets[STOP_COUNT] = fpToList.size

            return RaptorData(
                serviceDateYyyymmdd = 20261212,
                stopCount = STOP_COUNT,
                stopIds = stopIds,
                stopNames = stopNames,
                stopLats = stopLats,
                stopLons = stopLons,
                stopZones = stopZones,
                stopPlatforms = stopPlatforms,
                stopIdToIndex = stopIdToIndex,
                patternCount = PATTERN_COUNT,
                patternStopOffsets = patternStopOffsets,
                patternStops = patternStops,
                patternTripOffsets = patternTripOffsets,
                patternRouteShortName = patternRouteShortName,
                patternRouteType = patternRouteType,
                patternRouteColor = patternRouteColor,
                patternHeadsign = patternHeadsign,
                tripCount = totalTrips,
                tripIds = tripIds,
                tripShapeIds = tripShapeIds,
                tripPatternIndex = tripPatternIndex,
                tripWheelchairAccessible = tripWheelchair,
                tripStopTimeOffsets = tripStopTimeOffsets,
                arrivalTimesSec = arrivalTimesSec,
                departureTimesSec = departureTimesSec,
                stopToPatternOffsets = stopToPatternOffsets,
                stopToPatterns = stopToPatterns,
                stopToPatternPos = stopToPatternPos,
                footpathOffsets = fpOffsets,
                footpathToStop = fpToList.toIntArray(),
                footpathWalkSec = fpWalkList.toIntArray(),
                footpathDistanceMeters = fpDistList.toIntArray()
            )
        }
    }

    @Test
    fun benchmarkPoznanScale_withActiveFiltersAnd15MinWalkRadius() {
        val graph = poznanGraph
        val engine = RaptorEngine()
        val activeFilterSettings = TripSettings(
            routePreference = RoutePreference.BEST,
            maxAccessWalkMinutes = 15, // 15 мин (~1250 м)
            minTransferMinutes = 3,
            excludedLines = setOf("141", "145"),
            preferredLines = setOf("1", "5"),
            walkingPace = WalkingPace.NORMAL
        )
        assertTrue(activeFilterSettings.hasActiveFilters)

        val originLat = 52.4320
        val originLon = 16.8650
        val targetLat = 52.3750
        val targetLon = 16.9680
        val depSec = 10 * 3600 + 15 * 60 // 10:15

        // JIT warmup
        engine.searchUpcomingJourneys(
            data = graph,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = null,
            departureTimeSec = depSec,
            tripSettings = activeFilterSettings,
            limit = 4,
            originName = "GPS",
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = "Target"
        )

        // Pass 1 (fast first paint: 2–3 slices, no Stage 2)
        val tPass1Start = System.nanoTime()
        val pass1Results = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = null,
            departureTimeSec = depSec,
            tripSettings = activeFilterSettings,
            limit = 4,
            originName = "GPS",
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = "Target",
            fastFirstPass = true
        )
        val pass1Ms = (System.nanoTime() - tPass1Start) / 1_000_000.0
        val pass1Profile = engine.lastSearchProfile

        // Full search
        val tFullStart = System.nanoTime()
        val fullResults = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = null,
            departureTimeSec = depSec,
            tripSettings = activeFilterSettings,
            limit = 10,
            originName = "GPS",
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = "Target"
        )
        val fullMs = (System.nanoTime() - tFullStart) / 1_000_000.0
        val fullProfile = engine.lastSearchProfile

        println(
            "BENCHMARK_POZNAN_SCALE | stops=${graph.stopCount} patterns=${graph.patternCount} trips=${graph.tripCount}"
        )
        println(
            "  PASS1: total=%.1f ms (geo=%.1f, core=%.1f, pareto=%.1f, ui=%.1f) routes=%d".format(
                java.util.Locale.US,
                pass1Ms,
                pass1Profile?.geoSearchMs ?: -1.0,
                pass1Profile?.raptorCoreMs ?: -1.0,
                pass1Profile?.paretoAndPekaMs ?: -1.0,
                pass1Profile?.stringPoolAndUiMs ?: -1.0,
                pass1Results.size
            )
        )
        println(
            "  FULL : total=%.1f ms (geo=%.1f, core=%.1f, pareto=%.1f, ui=%.1f) routes=%d".format(
                java.util.Locale.US,
                fullMs,
                fullProfile?.geoSearchMs ?: -1.0,
                fullProfile?.raptorCoreMs ?: -1.0,
                fullProfile?.paretoAndPekaMs ?: -1.0,
                fullProfile?.stringPoolAndUiMs ?: -1.0,
                fullResults.size
            )
        )

        assertTrue("Pass 1 should find routes on synthetic Poznań graph", pass1Results.isNotEmpty())
        assertTrue("Full search should find routes on synthetic Poznań graph", fullResults.isNotEmpty())
        assertTrue("Pass 1 must be < 120 ms (actual: $pass1Ms ms)", pass1Ms < 120.0)
        assertTrue("Full search must be < 600 ms (actual: $fullMs ms)", fullMs < 600.0)
    }

    @Test
    fun benchmarkPoznanScale_sparseFilteredWorstCase() {
        val graph = poznanGraph
        val engine = RaptorEngine()
        // Сценарий с жёсткими фильтрами (только трамваи + макс. ходьба 15 мин + мин. пересадка 4 мин),
        // где Stage 2 в старой реализации выкручивает десятки лишних итераций
        val filteredSettings = TripSettings(
            routePreference = RoutePreference.BEST,
            enabledTransportModes = setOf(pl.poznan.pyrtransit.domain.model.TransportMode.TRAM),
            maxAccessWalkMinutes = 15,
            minTransferMinutes = 4,
            avoidTransfers = true
        )
        assertTrue(filteredSettings.hasActiveFilters)

        val originLat = 52.4550
        val originLon = 16.8350
        val targetLat = 52.3550
        val targetLon = 16.9950
        val depSec = 20 * 3600 + 30 * 60 // вечерний разрежённый период

        // JIT warmup
        engine.searchUpcomingJourneys(
            data = graph,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = null,
            departureTimeSec = depSec,
            tripSettings = filteredSettings,
            limit = 4,
            originName = "GPS",
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = "Target"
        )

        val tPass1Start = System.nanoTime()
        val pass1Results = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = null,
            departureTimeSec = depSec,
            tripSettings = filteredSettings,
            limit = 4,
            originName = "GPS",
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = "Target",
            fastFirstPass = true
        )
        val pass1Ms = (System.nanoTime() - tPass1Start) / 1_000_000.0
        val pass1Profile = engine.lastSearchProfile

        val tFullStart = System.nanoTime()
        val fullResults = engine.searchUpcomingJourneys(
            data = graph,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = null,
            departureTimeSec = depSec,
            tripSettings = filteredSettings,
            limit = 10,
            originName = "GPS",
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = "Target"
        )
        val fullMs = (System.nanoTime() - tFullStart) / 1_000_000.0
        val fullProfile = engine.lastSearchProfile

        println(
            "BENCHMARK_POZNAN_FILTERED_WORST_CASE | stops=${graph.stopCount} patterns=${graph.patternCount} trips=${graph.tripCount}"
        )
        println(
            "  PASS1: total=%.1f ms (geo=%.1f, core=%.1f, pareto=%.1f, ui=%.1f) routes=%d".format(
                java.util.Locale.US,
                pass1Ms,
                pass1Profile?.geoSearchMs ?: -1.0,
                pass1Profile?.raptorCoreMs ?: -1.0,
                pass1Profile?.paretoAndPekaMs ?: -1.0,
                pass1Profile?.stringPoolAndUiMs ?: -1.0,
                pass1Results.size
            )
        )
        println(
            "  FULL : total=%.1f ms (geo=%.1f, core=%.1f, pareto=%.1f, ui=%.1f) routes=%d".format(
                java.util.Locale.US,
                fullMs,
                fullProfile?.geoSearchMs ?: -1.0,
                fullProfile?.raptorCoreMs ?: -1.0,
                fullProfile?.paretoAndPekaMs ?: -1.0,
                fullProfile?.stringPoolAndUiMs ?: -1.0,
                fullResults.size
            )
        )
        assertTrue("Filtered Pass 1 must be < 120 ms (actual: $pass1Ms ms)", pass1Ms < 120.0)
        assertTrue("Filtered Full search must be < 600 ms (actual: $fullMs ms)", fullMs < 600.0)
    }

    @Test
    fun fastFirstPass_findsSuburbanRouteWithLongTransferWait_withoutDeferringToFull() {
        val stops = listOf(
            pl.poznan.pyrtransit.data.local.entity.StopEntity("UP_1", "UP1", "Uniwersytet Przyrodniczy", 52.4262, 16.9006, "A", "1"),
            pl.poznan.pyrtransit.data.local.entity.StopEntity("HUB_1", "H1", "Górczyn PKM", 52.3820, 16.8800, "A", "1"),
            pl.poznan.pyrtransit.data.local.entity.StopEntity("FAB_1", "F1", "Fabianowska", 52.3450, 16.8220, "B", "1")
        )
        val routes = listOf(
            pl.poznan.pyrtransit.data.local.entity.RouteEntity("R_182", "ztm", "182", "Górczyn", 3, "0066CC", "FFFFFF"),
            pl.poznan.pyrtransit.data.local.entity.RouteEntity("R_703", "ztm", "703", "Komorniki", 3, "0066CC", "FFFFFF")
        )
        val trips = listOf(
            pl.poznan.pyrtransit.data.local.entity.TripEntity("T_FEED1", "R_182", "WK", "Górczyn", 0, "SH1"),
            pl.poznan.pyrtransit.data.local.entity.TripEntity("T_SUB1", "R_703", "WK", "Komorniki", 0, "SH2"),
            pl.poznan.pyrtransit.data.local.entity.TripEntity("T_SUB2", "R_703", "WK", "Komorniki", 0, "SH2")
        )
        // Feeder arrives at 10:15, suburban 703 departs at 10:42 (27 min wait > BEST_MAX_TRANSFER_WAIT_SEC = 20 min)
        val stopTimes = listOf(
            pl.poznan.pyrtransit.data.local.entity.StopTimeEntity("T_FEED1", 1, "UP_1", 10 * 3600 + 2 * 60, 10 * 3600 + 2 * 60),
            pl.poznan.pyrtransit.data.local.entity.StopTimeEntity("T_FEED1", 2, "HUB_1", 10 * 3600 + 15 * 60, 10 * 3600 + 15 * 60),
            pl.poznan.pyrtransit.data.local.entity.StopTimeEntity("T_SUB1", 1, "HUB_1", 10 * 3600 + 42 * 60, 10 * 3600 + 42 * 60),
            pl.poznan.pyrtransit.data.local.entity.StopTimeEntity("T_SUB1", 2, "FAB_1", 11 * 3600 + 2 * 60, 11 * 3600 + 2 * 60),
            pl.poznan.pyrtransit.data.local.entity.StopTimeEntity("T_SUB2", 1, "HUB_1", 11 * 3600 + 42 * 60, 11 * 3600 + 42 * 60),
            pl.poznan.pyrtransit.data.local.entity.StopTimeEntity("T_SUB2", 2, "FAB_1", 12 * 3600 + 2 * 60, 12 * 3600 + 2 * 60)
        )
        val g = TransitGraphBuilder.build(20261212, stops, routes, trips, stopTimes, emptyList())
        val engine = RaptorEngine()
        val settings = TripSettings(routePreference = RoutePreference.BEST, maxAccessWalkMinutes = 10)

        val pass1 = engine.searchUpcomingJourneys(
            data = g,
            originStopId = "UP_1",
            originLat = 52.4262,
            originLon = 16.9006,
            targetStopId = null,
            departureTimeSec = 10 * 3600,
            tripSettings = settings,
            limit = 4,
            originName = "Uniwersytet Przyrodniczy",
            targetLat = 52.3455,
            targetLon = 16.8225,
            targetName = "Fabianowska 144C",
            fastFirstPass = true
        )
        assertTrue("Pass 1 must immediately find suburban transfer route (>20 min wait)", pass1.isNotEmpty())
    }

    @Test
    fun dualSlotLateEvening_suburbanNoNightRoutes_runsUnder450Ms() {
        val graph = poznanGraph
        val engine = RaptorEngine()
        val settings = TripSettings(
            routePreference = RoutePreference.BEST,
            maxAccessWalkMinutes = 15,
            minTransferMinutes = 3
        )
        val originLat = 52.3520
        val originLon = 16.8280
        val targetLat = 52.3980
        val targetLon = 16.8320
        val searchDate = java.time.LocalDate.of(2026, 12, 12)

        // Warmup
        engine.searchUpcomingDualSlot(
            data = graph,
            searchDate = searchDate,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = null,
            departureTimeSec = 22 * 3600 + 20 * 60,
            tomorrowData = graph,
            tripSettings = settings,
            limit = 8,
            originName = "Fabianowska 144C",
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = "Skórzewo/Kościół"
        )

        val t0 = System.nanoTime()
        val res = engine.searchUpcomingDualSlot(
            data = graph,
            searchDate = searchDate,
            originStopId = null,
            originLat = originLat,
            originLon = originLon,
            targetStopId = null,
            departureTimeSec = 22 * 3600 + 20 * 60,
            tomorrowData = graph,
            tripSettings = settings,
            limit = 8,
            originName = "Fabianowska 144C",
            targetLat = targetLat,
            targetLon = targetLon,
            targetName = "Skórzewo/Kościół"
        )
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        println("BENCHMARK_DUAL_SLOT_2220: total=%.1f ms routes=%d".format(java.util.Locale.US, elapsedMs, res.size))
        assertTrue("DualSlot 22:20 must find morning/evening routes", res.isNotEmpty())
        assertTrue("DualSlot 22:20 Full search must be < 450 ms (actual: $elapsedMs ms)", elapsedMs < 450.0)
    }
}
