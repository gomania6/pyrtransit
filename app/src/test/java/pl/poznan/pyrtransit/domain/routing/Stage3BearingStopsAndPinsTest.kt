package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.ui.localization.routePinMetaLabel
import pl.poznan.pyrtransit.ui.localization.routePinStartLabel
import pl.poznan.pyrtransit.ui.localization.stringsFor
import pl.poznan.pyrtransit.ui.localization.vehicleTerminusBadge
import pl.poznan.pyrtransit.ui.localization.vehicleUpcomingStopsHeader

/**
 * Этап 3:
 * 1. Трёхуровневое определение угла движения (`bearing = 0f` -> строго север, проекция на `shape_id`,
 *    вектор смещения `>= 15 м`, иначе `null` без фиктивной стрелки).
 * 2. Выборка предстоящих остановок строго по `trip_id` (без подмешивания `route_id` / обратного направления /
 *    укороченных рейсов), отсечение пройденных остановок и применение задержек `trip_updates.pb`.
 * 3. Локализация пинов `Start` / `Meta` и секции остановок.
 */
class Stage3BearingStopsAndPinsTest {

    private fun sec(h: Int, m: Int, s: Int = 0): Int = h * 3600 + m * 60 + s

    @Test
    fun bearingZeroFromGtfsRt_isPreservedAsDueNorthNotMissing() {
        // В Wire proto2 `pos.bearing == 0f` (non-null) означает наличие поля hasBearing = true -> строго на север (0°)
        val dueNorth = VehicleBearingResolver.resolveBearingDegrees(
            gtfsBearing = 0f,
            hasExplicitBearing = true,
            speedMps = 0f,
            currentLat = 52.4064,
            currentLon = 16.9252
        )
        assertNotNull("bearing = 0f при наличии поля в GTFS-RT не должен считаться отсутствующим", dueNorth)
        assertEquals(0f, dueNorth!!, 0.01f)

        val normalized360 = VehicleBearingResolver.resolveBearingDegrees(
            gtfsBearing = 360f,
            hasExplicitBearing = true,
            currentLat = 52.4064,
            currentLon = 16.9252
        )
        assertEquals(0f, normalized360!!, 0.01f)

        // При proto3-style fallback (hasExplicitBearing = false), 0f принимается при ненулевой скорости
        val movingNorth = VehicleBearingResolver.resolveBearingDegrees(
            gtfsBearing = 0f,
            hasExplicitBearing = false,
            speedMps = 6.5f,
            currentLat = 52.4064,
            currentLon = 16.9252
        )
        assertEquals(0f, movingNorth!!, 0.01f)
    }

    @Test
    fun bearingFromShapeGeometry_respectsSequenceDirection_andReturnsNullWhenInsufficientData() {
        val northShape = listOf(
            52.4000 to 16.9200,
            52.4050 to 16.9200,
            52.4100 to 16.9200
        )
        val southShape = northShape.reversed()
        val eastShape = listOf(
            52.4050 to 16.9100,
            52.4050 to 16.9200,
            52.4050 to 16.9300
        )

        // Отсутствующий GTFS-RT bearing (null) -> вычисляется по проекции на shape_id
        val bNorth = VehicleBearingResolver.resolveBearingDegrees(
            gtfsBearing = null,
            currentLat = 52.4040,
            currentLon = 16.9201,
            shapePoints = northShape
        )
        assertNotNull(bNorth)
        assertTrue("Ожидается направление на север (~0°), получено $bNorth", bNorth!! < 2f || bNorth > 358f)

        val bSouth = VehicleBearingResolver.resolveBearingDegrees(
            gtfsBearing = null,
            currentLat = 52.4040,
            currentLon = 16.9201,
            shapePoints = southShape
        )
        assertNotNull(bSouth)
        assertEquals(180f, bSouth!!, 2f)

        val bEast = VehicleBearingResolver.resolveBearingDegrees(
            gtfsBearing = null,
            currentLat = 52.4051,
            currentLon = 16.9180,
            shapePoints = eastShape
        )
        assertNotNull(bEast)
        assertEquals(90f, bEast!!, 2f)

        // Если данных недостаточно (нет bearing, нет shape в радиусе 120 м, нет смещения >= 15 м) -> null (без стрелки)
        val unknownOffShape = VehicleBearingResolver.resolveBearingDegrees(
            gtfsBearing = null,
            currentLat = 52.4500,
            currentLon = 16.9900,
            shapePoints = northShape,
            previousPosition = null
        )
        assertNull("При отсутствии достоверного направления должен возвращаться null", unknownOffShape)

        // Вектор смещения < 15 м (GPS-шум ~5 м) -> null, смещение >= 15 м (~55 м на восток) -> ~90°
        val tracker = VehiclePositionHistoryTracker()
        val firstTick = tracker.resolveAndUpdate(
            vehicleId = "VEH_404",
            gtfsBearing = null,
            speedMps = null,
            lat = 52.40500,
            lon = 16.92000,
            nowEpochMs = 1_000_000L
        )
        assertNull("На первом пакете без bearing и shape стрелка не рисуется", firstTick)

        val jitterTick = tracker.resolveAndUpdate(
            vehicleId = "VEH_404",
            gtfsBearing = null,
            speedMps = null,
            lat = 52.40504, // ~4.4 м
            lon = 16.92000,
            nowEpochMs = 1_015_000L
        )
        assertNull("Микросмещение < 15 м не должно рождать фиктивную стрелку", jitterTick)

        val movedEastTick = tracker.resolveAndUpdate(
            vehicleId = "VEH_404",
            gtfsBearing = null,
            speedMps = null,
            lat = 52.40500,
            lon = 16.92080, // ~54 м на восток
            nowEpochMs = 1_030_000L
        )
        assertNotNull("После смещения >= 15 м азимут должен определяться по вектору движения", movedEastTick)
        assertEquals(90f, movedEastTick!!, 3f)
    }

    @Test
    fun upcomingStopsResolver_matchesStrictlyByTripId_filtersPassedStops_andAppliesTripUpdateDelay() {
        val stops = listOf(
            StopEntity("S1", "1", "Staroleka PKM", 52.3700, 16.9350, "A", "1"),
            StopEntity("S2", "2", "Rondo Staroleka", 52.3820, 16.9350, "A", "1"),
            StopEntity("S3", "3", "Rondo Rataje", 52.3958, 16.9506, "A", "1"),
            StopEntity("S4", "4", "Most Teatralny", 52.4110, 16.9130, "A", "1"),
            StopEntity("S5", "5", "Os. Sobieskiego", 52.4600, 16.9150, "A", "1")
        )
        val routes = listOf(
            RouteEntity("R12", "ztm", "12", "Tram 12", 0, "00AA00", "FFFFFF")
        )
        val trips = listOf(
            // Полный рейс 12 -> Os. Sobieskiego
            TripEntity("T_12_FULL", "R12", "WK", "Os. Sobieskiego", 0, "SH_12_FULL"),
            // Укороченный рейс (kurs skrócony) 12 -> Rondo Staroleka
            TripEntity("T_12_SHORT", "R12", "WK", "Rondo Staroleka", 0, "SH_12_SHORT"),
            // Обратное направление 12 -> Staroleka PKM
            TripEntity("T_12_REV", "R12", "WK", "Staroleka PKM", 1, "SH_12_REV")
        )
        val stopTimes = listOf(
            StopTimeEntity("T_12_FULL", 1, "S1", sec(16, 30), sec(16, 30)),
            StopTimeEntity("T_12_FULL", 2, "S2", sec(16, 35), sec(16, 35)),
            StopTimeEntity("T_12_FULL", 3, "S3", sec(16, 40), sec(16, 40)),
            StopTimeEntity("T_12_FULL", 4, "S4", sec(16, 46), sec(16, 46)),
            StopTimeEntity("T_12_FULL", 5, "S5", sec(16, 58), sec(16, 58)),

            StopTimeEntity("T_12_SHORT", 1, "S1", sec(16, 32), sec(16, 32)),
            StopTimeEntity("T_12_SHORT", 2, "S2", sec(16, 38), sec(16, 38)),

            StopTimeEntity("T_12_REV", 1, "S5", sec(16, 30), sec(16, 30)),
            StopTimeEntity("T_12_REV", 2, "S4", sec(16, 42), sec(16, 42)),
            StopTimeEntity("T_12_REV", 3, "S3", sec(16, 48), sec(16, 48)),
            StopTimeEntity("T_12_REV", 4, "S2", sec(16, 53), sec(16, 53)),
            StopTimeEntity("T_12_REV", 5, "S1", sec(16, 58), sec(16, 58))
        )
        val schedule = TransitGraphBuilder.build(
            serviceDateYyyymmdd = 20261212,
            stops = stops,
            routes = routes,
            trips = trips,
            stopTimes = stopTimes,
            transfers = emptyList()
        )

        // 1. Полный рейс T_12_FULL: борт на остановке sequence=3 (S3), задержка +3 мин (+180 с) из trip_updates.pb
        val upcomingFull = VehicleUpcomingStopsResolver.resolveForTrip(
            schedule = schedule,
            tripId = "T_12_FULL",
            currentStopId = "S3",
            currentStopSequence = 3,
            vehicleLat = 52.3950,
            vehicleLon = 16.9500,
            nowTimeSec = sec(16, 42),
            delayForStop = { stopId, _ -> if (stopId == "S5") 240 else 180 },
            fallbackTripDelaySec = 180
        )
        assertEquals(listOf("S3", "S4", "S5"), upcomingFull.map { it.stopId })
        assertTrue("Первая предстоящая остановка должна иметь флаг isNextStop", upcomingFull.first().isNextStop)
        assertFalse(upcomingFull.first().isTerminus)
        assertTrue("Конечная рейса должна иметь флаг isTerminus", upcomingFull.last().isTerminus)
        assertEquals("Плановое время S3 не должно перезаписываться задержкой", sec(16, 40), upcomingFull[0].scheduledArrivalSec)
        assertEquals("Прогнозное время S3 должно учитывать +180 с", sec(16, 43), upcomingFull[0].predictedArrivalSec)
        assertTrue(upcomingFull[0].isRealtimePrediction)
        assertEquals(sec(16, 58), upcomingFull[2].scheduledArrivalSec)
        assertEquals(sec(17, 2), upcomingFull[2].predictedArrivalSec)

        // 2. Укороченный рейс T_12_SHORT: НЕ должен подмешивать S3/S4/S5 полного маршрута!
        val upcomingShort = VehicleUpcomingStopsResolver.resolveForTrip(
            schedule = schedule,
            tripId = "T_12_SHORT",
            currentStopId = "S2",
            currentStopSequence = 2,
            vehicleLat = 52.3810,
            vehicleLon = 16.9350,
            nowTimeSec = sec(16, 36),
            delayForStop = { _, _ -> -120 }, // опережение -2 мин
            fallbackTripDelaySec = null
        )
        assertEquals(listOf("S2"), upcomingShort.map { it.stopId })
        assertTrue("На укороченном рейсе S2 является конечной (Meta)", upcomingShort.first().isTerminus)
        assertEquals(sec(16, 38), upcomingShort.first().scheduledArrivalSec)
        assertEquals(sec(16, 36), upcomingShort.first().predictedArrivalSec)
        assertEquals(-120, upcomingShort.first().delaySeconds)

        // 3. Неизвестный trip_id -> пустой список (карточка скрывает секцию остановок вместо ошибочного списка)
        val unmatched = VehicleUpcomingStopsResolver.resolveForTrip(
            schedule = schedule,
            tripId = "UNKNOWN_TRIP_999",
            currentStopId = "S3",
            currentStopSequence = 3,
            vehicleLat = 52.3958,
            vehicleLon = 16.9506,
            nowTimeSec = sec(16, 40),
            delayForStop = { _, _ -> 0 }
        )
        assertTrue("При отсутствии trip_id в расписании список остановок должен быть пустым", unmatched.isEmpty())
    }

    @Test
    fun stage3LocalizationStrings_matchPolishLabels() {
        val pl = stringsFor(AppLanguage.PL)
        assertEquals("Start", pl.routePinStartLabel)
        assertEquals("Meta", pl.routePinMetaLabel)
        assertEquals("Następne przystanki (4)", pl.vehicleUpcomingStopsHeader(4))
        assertTrue(pl.vehicleTerminusBadge.contains("Meta"))
    }
}
