package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.poznan.pyrtransit.data.gtfs.GeoUtils

class ShapeSlicerTest {

    @Test
    fun simplifiedStraightRoad_splitsExactlyAtMidSegmentStopsWithoutOverlap() {
        // Упрощённая полилиния всего из 2 вершин (как после Douglas-Peucker 8 м) длиной ~4.4 км
        val shape = listOf(
            52.380 to 16.900,
            52.420 to 16.900
        )
        val prevStop = 52.388 to 16.900
        val boarding = 52.395 to 16.900
        val midStop = 52.402 to 16.900
        val alighting = 52.410 to 16.900
        val nextStop = 52.416 to 16.900

        val sliced = ShapeSlicer.slice(
            shapePoints = shape,
            legStops = listOf(boarding, midStop, alighting),
            prevStop = prevStop,
            nextStop = nextStop
        )

        // Активный участок строго от boarding (52.395) до alighting (52.410)
        assertTrue(sliced.activeCoordinates.size >= 2)
        assertEquals(boarding.first, sliced.activeCoordinates.first().first, 1e-4)
        assertEquals(alighting.first, sliced.activeCoordinates.last().first, 1e-4)

        // Полупрозрачные хвосты строго [prevStop..boarding] и [alighting..nextStop]
        assertEquals(2, sliced.outsideSegments.size)
        val beforeTail = sliced.outsideSegments[0]
        val afterTail = sliced.outsideSegments[1]

        assertEquals(prevStop.first, beforeTail.first().first, 1e-4)
        assertEquals(boarding.first, beforeTail.last().first, 1e-4)
        assertTrue(
            "Хвост ДО посадки не должен заходить за остановку посадки",
            beforeTail.all { it.first <= boarding.first + 1e-4 }
        )

        assertEquals(alighting.first, afterTail.first().first, 1e-4)
        assertEquals(nextStop.first, afterTail.last().first, 1e-4)
        assertTrue(
            "Хвост ПОСЛЕ высадки не должен заходить раньше остановки высадки",
            afterTail.all { it.first >= alighting.first - 1e-4 }
        )
    }

    @Test
    fun reversedShapeOrientation_slicesActiveAndTailsInTravelDirection() {
        // Геометрия в shapes.txt записана в обратном порядке (с севера на юг), а поездка идёт с юга на север
        val reversedShape = listOf(
            52.420 to 16.900,
            52.410 to 16.900,
            52.400 to 16.900,
            52.390 to 16.900,
            52.380 to 16.900
        )
        val prevStop = 52.385 to 16.900
        val boarding = 52.392 to 16.900
        val alighting = 52.408 to 16.900
        val nextStop = 52.415 to 16.900

        val sliced = ShapeSlicer.slice(
            shapePoints = reversedShape,
            legStops = listOf(boarding, 52.400 to 16.900, alighting),
            prevStop = prevStop,
            nextStop = nextStop
        )

        assertEquals(boarding.first, sliced.activeCoordinates.first().first, 1e-4)
        assertEquals(alighting.first, sliced.activeCoordinates.last().first, 1e-4)
        assertEquals(2, sliced.outsideSegments.size)
        // Перед посадкой: южнее boarding (52.385 -> 52.392)
        assertEquals(prevStop.first, sliced.outsideSegments[0].first().first, 1e-4)
        assertEquals(boarding.first, sliced.outsideSegments[0].last().first, 1e-4)
        // После высадки: севернее alighting (52.408 -> 52.415)
        assertEquals(alighting.first, sliced.outsideSegments[1].first().first, 1e-4)
        assertEquals(nextStop.first, sliced.outsideSegments[1].last().first, 1e-4)
    }

    @Test
    fun loopedBidirectionalCorridor_picksMatchingPassWithoutInvertingSegments() {
        // Маршрут-петля: едет вверх (52.380 -> 52.410), разворачивается и едет вниз по той же улице (52.410 -> 52.380)
        val loopShape = listOf(
            52.380 to 16.900,
            52.390 to 16.900,
            52.400 to 16.900,
            52.410 to 16.900,
            52.411 to 16.902, // разворотное кольцо
            52.410 to 16.9005,
            52.400 to 16.9005,
            52.390 to 16.9005,
            52.380 to 16.9005
        )

        // Пассажир едет на ОБРАТНОЙ ветке петли (с севера на юг): 52.400 -> 52.390
        val prevStop = 52.410 to 16.9005
        val boarding = 52.400 to 16.9005
        val alighting = 52.390 to 16.9005
        val nextStop = 52.380 to 16.9005

        val sliced = ShapeSlicer.slice(
            shapePoints = loopShape,
            legStops = listOf(boarding, alighting),
            prevStop = prevStop,
            nextStop = nextStop
        )

        // Активный участок идёт с севера на юг и короче ~1.5 км (не огибает всё кольцо!)
        val activeLen = polylineLengthMeters(sliced.activeCoordinates)
        assertTrue("Активный участок не должен огибать лишнее кольцо: $activeLen м", activeLen in 900.0..1_400.0)
        assertEquals(boarding.first, sliced.activeCoordinates.first().first, 1e-4)
        assertEquals(alighting.first, sliced.activeCoordinates.last().first, 1e-4)

        assertEquals(2, sliced.outsideSegments.size)
        // Хвост до посадки идёт от prevStop (52.410) к boarding (52.400)
        assertEquals(prevStop.first, sliced.outsideSegments[0].first().first, 1e-4)
        assertEquals(boarding.first, sliced.outsideSegments[0].last().first, 1e-4)
        // Хвост после высадки идёт от alighting (52.390) к nextStop (52.380)
        assertEquals(alighting.first, sliced.outsideSegments[1].first().first, 1e-4)
        assertEquals(nextStop.first, sliced.outsideSegments[1].last().first, 1e-4)
    }

    private fun polylineLengthMeters(pts: List<Pair<Double, Double>>): Double {
        var sum = 0.0
        for (i in 1 until pts.size) {
            sum += GeoUtils.haversineMeters(
                pts[i - 1].first, pts[i - 1].second,
                pts[i].first, pts[i].second
            )
        }
        return sum
    }
}
