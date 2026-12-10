package pl.poznan.pyrtransit.data.local.navigation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.domain.navigation.CompletedWalkApproach
import pl.poznan.pyrtransit.domain.navigation.GeoHash50m
import java.util.concurrent.ConcurrentHashMap

/**
 * Репозиторий локального обучения «народных троп» в Room.
 *
 * Правило: если путь от области старта (геохеш ~50 м) до `stop_id` был пройден быстрее
 * оценки OSRM минимум **2 раза**, медианное реальное время подхода сохраняется в Room
 * и подставляется в будущие расчёты Range-RAPTOR.
 */
class WalkShortcutRepository(
    private val dao: WalkShortcutDao? = null
) {
    /** Быстрый lock-free кэш `geohash -> (stopId -> medianSec)` для синхронного доступа из RAPTOR. */
    private val memoryCache = ConcurrentHashMap<String, Map<String, Int>>()

    /**
     * Фиксирует завершённый пеший подход и обновляет медиану в Room.
     * Возвращает `true`, если маршрут уже обучен (`fasterCount >= 2`).
     */
    suspend fun recordApproach(
        approach: CompletedWalkApproach,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = withContext(Dispatchers.IO) {
        if (approach.actualDurationSec <= 0 || approach.estimatedOsrmDurationSec <= 0) {
            return@withContext false
        }
        // Записываем только если реально прошли быстрее оценки OSRM (хотя бы на 5 сек)
        if (approach.actualDurationSec >= approach.estimatedOsrmDurationSec - 5) {
            return@withContext false
        }

        val geohash = GeoHash50m.encode(approach.startLat, approach.startLon)
        val existing = dao?.get(geohash, approach.stopId)

        val prevSamples = existing?.recentSamplesCsv
            ?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull() }
            .orEmpty()
        val updatedSamples = (prevSamples + approach.actualDurationSec).takeLast(MAX_STORED_SAMPLES)
        val medianSec = computeMedian(updatedSamples)
        val newFasterCount = (existing?.fasterCount ?: 0) + 1

        val entity = WalkShortcutEntity(
            startGeohash = geohash,
            stopId = approach.stopId,
            fasterCount = newFasterCount,
            medianDurationSec = medianSec,
            lastOsrmEstimateSec = approach.estimatedOsrmDurationSec,
            recentSamplesCsv = updatedSamples.joinToString(","),
            updatedAtMs = nowMs
        )
        dao?.upsert(entity)

        if (newFasterCount >= MIN_FASTER_COUNT_TO_LEARN) {
            val currentMap = memoryCache[geohash]?.toMutableMap() ?: HashMap()
            currentMap[approach.stopId] = medianSec
            memoryCache[geohash] = currentMap
            true
        } else {
            false
        }
    }

    /**
     * Загружает обученные медианные времена пешего подхода для координат `(lat, lon)`.
     * Используется перед запуском Range-RAPTOR.
     */
    suspend fun getLearnedWalkTimesForOrigin(lat: Double, lon: Double): Map<String, Int> =
        withContext(Dispatchers.IO) {
            val geohash = GeoHash50m.encode(lat, lon)
            memoryCache[geohash]?.let { return@withContext it }
            val rows = dao?.getLearnedForGeohash(geohash, MIN_FASTER_COUNT_TO_LEARN).orEmpty()
            val map = rows.associate { it.stopId to it.medianDurationSec }
            if (map.isNotEmpty()) {
                memoryCache[geohash] = map
            }
            map
        }

    /**
     * Синхронный доступ к уже прогретому кэшу обученных сокращений (для быстрого вызова из RAPTOR).
     */
    fun getCachedLearnedWalkTimes(lat: Double, lon: Double): Map<String, Int> {
        val geohash = GeoHash50m.encode(lat, lon)
        return memoryCache[geohash].orEmpty()
    }

    /**
     * Загружает все обученные сокращения (`fasterCount >= 2`) из Room в память при старте приложения,
     * чтобы Range-RAPTOR сразу учитывал их на первом же поиске.
     */
    suspend fun preloadAllLearnedToCache() = withContext(Dispatchers.IO) {
        val all = dao?.getAllLearned(MIN_FASTER_COUNT_TO_LEARN).orEmpty()
        if (all.isEmpty()) return@withContext
        val grouped = HashMap<String, MutableMap<String, Int>>(all.size)
        for (row in all) {
            grouped.getOrPut(row.startGeohash) { HashMap() }[row.stopId] = row.medianDurationSec
        }
        for ((geohash, map) in grouped) {
            memoryCache[geohash] = map
        }
    }

    companion object {
        const val MIN_FASTER_COUNT_TO_LEARN: Int = 2
        private const val MAX_STORED_SAMPLES: Int = 11

        fun computeMedian(samples: List<Int>): Int {
            if (samples.isEmpty()) return 0
            val sorted = samples.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) {
                sorted[mid]
            } else {
                (sorted[mid - 1] + sorted[mid]) / 2
            }
        }
    }
}
