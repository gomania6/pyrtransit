package pl.poznan.pyrtransit.domain.navigation

import pl.poznan.pyrtransit.core.geo.GeoMath
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.domain.model.LegStop
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.domain.model.JourneyLeg
import kotlin.math.abs

data class ScoutCorridorPrediction(
    val extraDelaySec: Int,
    val affectedPeerCount: Int,
    val avgPeerSpeedMps: Float?,
    val congestedStopName: String?
)

/**
 * «Эффект разведчика» (Scout Effect):
 * Анализирует динамику падения скорости и роста задержек у попутных бортов других линий
 * на общих перегонах впереди по трассе за последние 5–10 минут для раннего прогноза срыва стыковок.
 */
class ScoutCorridorAnalyzer {

    private data class PeerSample(
        val vehicleId: String,
        val tripId: String?,
        val normalizedStopId: String?,
        val lat: Double,
        val lon: Double,
        val bearingDeg: Float?,
        val speedMps: Float?,
        val delaySec: Int?,
        val timestampMs: Long
    )

    private val history = ArrayDeque<PeerSample>(MAX_HISTORY_ENTRIES)

    fun reset() {
        history.clear()
    }

    fun recordSnapshot(
        vehicles: List<LiveVehicle>,
        delayLookup: (tripId: String, stopId: String?) -> Int?,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        pruneOld(nowMillis)
        for (v in vehicles) {
            val tripId = v.tripId
            val stopId = v.currentStopId
            val delaySec = if (!tripId.isNullOrBlank()) {
                delayLookup(tripId, stopId) ?: v.inferredDelaySeconds
            } else {
                v.inferredDelaySeconds
            }
            val normStop = stopId?.let { RealtimeRepository.stripSchedulePrefixes(it) }
            val obsMs = v.timestampEpochSec?.takeIf { it > 0L }?.times(1_000L) ?: nowMillis
            if ((nowMillis - obsMs) > SCOUT_WINDOW_MS) continue

            history.addLast(
                PeerSample(
                    vehicleId = v.vehicleId,
                    tripId = tripId,
                    normalizedStopId = normStop,
                    lat = v.latitude,
                    lon = v.longitude,
                    bearingDeg = v.bearing,
                    speedMps = v.speedMps,
                    delaySec = delaySec,
                    timestampMs = obsMs.coerceAtMost(nowMillis)
                )
            )
            while (history.size > MAX_HISTORY_ENTRIES) {
                history.removeFirst()
            }
        }
    }

    fun predictExtraDelayForLeg(
        leg: JourneyLeg.TransitLeg,
        currentStopIndex: Int,
        currentTripDelaySec: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): ScoutCorridorPrediction? {
        pruneOld(nowMillis)
        if (history.isEmpty() || leg.stops.size < 2) return null

        val nextStartIdx = (currentStopIndex + 1).coerceAtMost(leg.stops.lastIndex)
        if (nextStartIdx >= leg.stops.lastIndex) return null

        val upcomingStops = leg.stops.subList(nextStartIdx, leg.stops.size)
        val upcomingNormIds = upcomingStops.mapTo(HashSet(upcomingStops.size * 2)) {
            RealtimeRepository.stripSchedulePrefixes(it.stopId)
        }
        val normalizedSelfTrip = RealtimeRepository.stripSchedulePrefixes(leg.tripId)
        val cutoffMs = nowMillis - SCOUT_WINDOW_MS

        val matchingPeers = ArrayList<PeerSample>()
        for (sample in history) {
            if (sample.timestampMs < cutoffMs) continue
            val peerTrip = sample.tripId?.let { RealtimeRepository.stripSchedulePrefixes(it) }
            if (peerTrip != null && peerTrip == normalizedSelfTrip) continue

            val matchesStopId = sample.normalizedStopId != null && sample.normalizedStopId in upcomingNormIds
            val matchesCorridorGeo = if (matchesStopId) {
                true
            } else {
                isOnUpcomingCorridorSegment(sample, upcomingStops)
            }
            if (matchesCorridorGeo) {
                matchingPeers.add(sample)
            }
        }
        if (matchingPeers.isEmpty()) return null

        val distinctVehicles = matchingPeers.mapTo(HashSet()) { it.vehicleId }.size
        val lowSpeedSamples = matchingPeers.mapNotNull { it.speedMps }.filter { it in 0f..LOW_SPEED_THRESHOLD_MPS }
        val avgLowSpeed = if (lowSpeedSamples.isNotEmpty()) lowSpeedSamples.average().toFloat() else null

        // Оцениваем рост задержек по истории каждого попутного борта/остановки за окно 5–10 минут
        var maxDelayGrowthSec = 0
        val byVehicle = matchingPeers.groupBy { it.vehicleId }
        for (samples in byVehicle.values) {
            val withDelay = samples.mapNotNull { s -> s.delaySec?.let { s.timestampMs to it } }.sortedBy { it.first }
            if (withDelay.size >= 2) {
                val growth = withDelay.last().second - withDelay.first().second
                if (growth > maxDelayGrowthSec) maxDelayGrowthSec = growth
            }
        }

        val latestDelays = byVehicle.values
            .mapNotNull { list -> list.maxByOrNull { it.timestampMs }?.delaySec }
            .sorted()
        val medianPeerDelay = if (latestDelays.isNotEmpty()) latestDelays[latestDelays.size / 2] else 0
        val peerExcessOverSelf = (medianPeerDelay - currentTripDelaySec).coerceAtLeast(0)

        var extraDelaySec = 0
        if (lowSpeedSamples.size >= 2 && avgLowSpeed != null && avgLowSpeed < LOW_SPEED_THRESHOLD_MPS) {
            extraDelaySec += 120
        }
        if (maxDelayGrowthSec >= MIN_DELAY_GROWTH_SEC) {
            extraDelaySec = maxOf(extraDelaySec, maxDelayGrowthSec.coerceIn(90, 300))
        }
        if (peerExcessOverSelf >= MIN_PEER_EXCESS_DELAY_SEC) {
            extraDelaySec = maxOf(extraDelaySec, peerExcessOverSelf.coerceIn(120, 360))
        }
        if (extraDelaySec < MIN_REPORTED_EXTRA_DELAY_SEC) return null

        val congestedStopName = matchingPeers.firstOrNull { peer ->
            peer.normalizedStopId != null
        }?.let { peer ->
            upcomingStops.firstOrNull {
                RealtimeRepository.stripSchedulePrefixes(it.stopId) == peer.normalizedStopId
            }?.stopName
        }

        return ScoutCorridorPrediction(
            extraDelaySec = extraDelaySec,
            affectedPeerCount = distinctVehicles,
            avgPeerSpeedMps = avgLowSpeed,
            congestedStopName = congestedStopName
        )
    }

    private fun isOnUpcomingCorridorSegment(
        sample: PeerSample,
        upcomingStops: List<LegStop>
    ): Boolean {
        for (i in 0 until upcomingStops.lastIndex) {
            val a = upcomingStops[i]
            val b = upcomingStops[i + 1]
            val minLat = minOf(a.latitude, b.latitude) - 0.0012
            val maxLat = maxOf(a.latitude, b.latitude) + 0.0012
            val minLon = minOf(a.longitude, b.longitude) - 0.0018
            val maxLon = maxOf(a.longitude, b.longitude) + 0.0018
            if (sample.lat !in minLat..maxLat || sample.lon !in minLon..maxLon) continue

            val d = GeoUtils.fastFlatDistanceMeters(sample.lat, sample.lon, a.latitude, a.longitude)
            if (d <= CORRIDOR_PROXIMITY_METERS) {
                val peerBearing = sample.bearingDeg ?: return true
                val segBearing = VirtualRiderTracker.computeBearingDegrees(
                    a.latitude, a.longitude, b.latitude, b.longitude
                ) ?: return true
                val diff = GeoMath.angularDiffDegrees(peerBearing, segBearing)
                if (diff <= MAX_SAME_DIR_BEARING_DIFF_DEG) return true
            }
        }
        return false
    }

    private fun pruneOld(nowMillis: Long) {
        val cutoff = nowMillis - SCOUT_WINDOW_MS
        while (history.isNotEmpty() && history.first().timestampMs < cutoff) {
            history.removeFirst()
        }
    }

    companion object {
        const val SCOUT_WINDOW_MS: Long = 8 * 60_000L
        const val LOW_SPEED_THRESHOLD_MPS: Float = 2.5f // 9 km/h
        const val MIN_DELAY_GROWTH_SEC: Int = 90
        const val MIN_PEER_EXCESS_DELAY_SEC: Int = 120
        const val MIN_REPORTED_EXTRA_DELAY_SEC: Int = 90
        private const val CORRIDOR_PROXIMITY_METERS: Double = 120.0
        private const val MAX_SAME_DIR_BEARING_DIFF_DEG: Float = 55f
        private const val MAX_HISTORY_ENTRIES: Int = 600
    }
}
