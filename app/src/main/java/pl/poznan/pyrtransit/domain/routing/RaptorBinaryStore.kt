package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.core.time.TransitTime
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.CRC32

/**
 * Zero-copy движок хранения расписаний на базе `mmap` (`raptor_engine.bin`, формат CSR `PYRT` v1).
 *
 * Открывает файл за **< 5 мс** без парсинга и без копирования таблиц в Java Heap:
 * - Все массивы (`stopPatterns`, `patternStops`, `tripServiceMasks`, `stopTimesDelta`, `transfers`, `rtTripHashSorted`)
 *   читаются напрямую из `MappedByteBuffer` в `ByteOrder.LITTLE_ENDIAN`.
 * - Живые задержки GTFS-RT хранятся в компактном `liveDelaysSec: IntArray(numTrips)` и обновляются через
 *   бинарный поиск по 64-битному FNV-1a хэшу `gtfs_trip_id`.
 */
class RaptorBinaryStore private constructor(
    val file: File,
    private val raf: RandomAccessFile,
    private val mappedBuffer: MappedByteBuffer,
    private val rulesOffset: Int,
    val baseEpochDay: Int,
    val crc32: Long,
    val numStops: Int,
    val numPatterns: Int,
    val numTrips: Int,
    val numStopTimes: Int,
    val numTransfers: Int,
    val totalStopPatterns: Int,
    val totalPatternStops: Int,
    private val stopPatternOffsets: IntBuffer,
    private val stopPatterns: IntBuffer,
    private val stopFlags: IntBuffer,
    private val patternStopOffsets: IntBuffer,
    private val patternStops: IntBuffer,
    private val patternTripOffsets: IntBuffer,
    private val patternRouteUiIdx: IntBuffer,
    private val tripServiceMasks: LongBuffer,
    private val tripFirstDepartureSec: IntBuffer,
    private val tripStopTimeOffsets: IntBuffer,
    private val tripPatternIdx: IntBuffer,
    private val stopTimesDelta: IntBuffer,
    private val transferData: LongBuffer,
    private val transferOffsets: IntBuffer,
    private val rtTripHashSorted: LongBuffer,
    private val rtTripIdx: IntBuffer
) : Closeable {

    /** Массив живых задержек GTFS-RT (в секундах) для каждого `tripIdx in 0 until numTrips`. */
    val liveDelaysSec: IntArray = IntArray(numTrips)

    /** Алиас для O(1)-доступа из Range-RAPTOR без HashMap. */
    val rtDelaysSec: IntArray
        get() = liveDelaysSec

    @Volatile
    var maxLiveDelaySec: Int = 0
        private set

    @Volatile
    var maxLiveEarlySec: Int = 0
        private set

    private var bgMaxDelayAcc: Int = 0
    private var bgMaxEarlyAcc: Int = 0

    private val liveDelaysLock = Any()
    @Volatile
    private var boundBackgroundMapRef: Map<String, Int>? = null
    @Volatile
    private var lastAppliedDelaysRef: Map<String, Int>? = null
    @Volatile
    private var lastAppliedDelaysSize: Int = -1

    @Volatile
    private var closed = false

    fun isExpired(todayEpochDay: Long = LocalDate.now(WARSAW_ZONE).toEpochDay()): Boolean =
        todayEpochDay > baseEpochDay.toLong() + VALIDITY_WINDOW_DAYS

    fun dayOffsetFor(date: LocalDate): Int = (date.toEpochDay() - baseEpochDay.toLong()).toInt()

    /**
     * Объединённая 64-битная битовая маска всех дней окна `[0..63]`,
     * в которые в файле присутствует хотя бы один активный рейс.
     * Вычисляется один раз за ~0.2 мс, после чего проверки покрытия работают за O(1).
     */
    val activeDaysMask: Long by lazy {
        if (closed || numTrips <= 0) {
            0L
        } else {
            var mask = 0L
            for (t in 0 until numTrips) {
                mask = mask or tripServiceMasks.get(t)
            }
            mask
        }
    }

    /**
     * 64-битная маска дней `[0..63]`, в которые активен хотя бы один не-ж/д рейс (ZTM/SKA).
     * Защищает двухслотовый выбор от «ложного покрытия», когда новый фид ZTM начинается только
     * с завтрашнего дня, но `base_epoch_day == today` и внутри файла уже лежат ж/д рейсы KW/PR на сегодня.
     */
    val nonRailActiveDaysMask: Long by lazy {
        if (closed || numTrips <= 0 || numPatterns <= 0 || numStops <= 0) {
            0L
        } else {
            val patternIsNonRail = BooleanArray(numPatterns)
            for (p in 0 until numPatterns) {
                val sStart = patternStopOffsets.get(p)
                val sEnd = patternStopOffsets.get(p + 1)
                for (k in sStart until sEnd) {
                    val sIdx = patternStops.get(k)
                    if (sIdx in 0 until numStops && !stopIsRail(sIdx)) {
                        patternIsNonRail[p] = true
                        break
                    }
                }
            }
            var mask = 0L
            for (t in 0 until numTrips) {
                val p = tripPatternIdx.get(t)
                if (p in 0 until numPatterns && patternIsNonRail[p]) {
                    mask = mask or tripServiceMasks.get(t)
                }
            }
            mask
        }
    }

    /**
     * Эффективная маска покрытия дат: если файл содержит городские/пригородные рейсы ZTM/SKA,
     * ориентируемся строго на их календарь (чтобы 1–2% ж/д рейсов не маскировали отсутствие ZTM на сегодня).
     * Для чисто железнодорожных/тестовых графов без не-ж/д рейсов используется общая [activeDaysMask].
     */
    val effectiveActiveDaysMask: Long
        get() = if (nonRailActiveDaysMask != 0L) nonRailActiveDaysMask else activeDaysMask

    /**
     * 64-битная маска дней `[0..63]`, в которые есть активные ночные рейсы,
     * выходящие за полночь (`>= 24:00:00`, т.е. `prev_`-рейсы для окна `00:00–04:00` следующего дня).
     */
    val overnightActiveDaysMask: Long by lazy {
        if (closed || numTrips <= 0) {
            0L
        } else {
            var allMask = 0L
            var nonRailMask = 0L
            val useNonRail = nonRailActiveDaysMask != 0L
            val patternIsNonRail = if (useNonRail && numPatterns > 0 && numStops > 0) {
                BooleanArray(numPatterns).also { arr ->
                    for (p in 0 until numPatterns) {
                        val sStart = patternStopOffsets.get(p)
                        val sEnd = patternStopOffsets.get(p + 1)
                        for (k in sStart until sEnd) {
                            val sIdx = patternStops.get(k)
                            if (sIdx in 0 until numStops && !stopIsRail(sIdx)) {
                                arr[p] = true
                                break
                            }
                        }
                    }
                }
            } else {
                null
            }
            for (t in 0 until numTrips) {
                val stStart = tripStopTimeOffsets.get(t)
                val stEnd = tripStopTimeOffsets.get(t + 1)
                if (stEnd > stStart) {
                    val lastPos = stEnd - stStart - 1
                    if (tripDepartureSec(t, lastPos) >= 86_400 || tripArrivalSec(t, lastPos) >= 86_400) {
                        val m = tripServiceMasks.get(t)
                        allMask = allMask or m
                        if (patternIsNonRail != null) {
                            val p = tripPatternIdx.get(t)
                            if (p in 0 until numPatterns && patternIsNonRail[p]) {
                                nonRailMask = nonRailMask or m
                            }
                        }
                    }
                }
            }
            if (nonRailMask != 0L) nonRailMask else allMask
        }
    }

    /**
     * Быстрая проверка (O(1)) покрытия конкретной календарной даты [targetDate] активными рейсами.
     */
    fun hasServiceForDate(targetDate: LocalDate): Boolean {
        if (closed || numTrips <= 0) return false
        val offset = dayOffsetFor(targetDate)
        if (offset !in 0..VALIDITY_WINDOW_DAYS.toInt().coerceAtMost(63)) return false
        return (effectiveActiveDaysMask and (1L shl offset)) != 0L
    }

    /**
     * Возвращает фактический диапазон дат `(firstActiveDate, lastActiveDate)` действия слота
     * по эффективной битовой маске календаря (в окне `[0..VALIDITY_WINDOW_DAYS]`).
     */
    fun activeDateRange(): Pair<LocalDate, LocalDate>? =
        computeDateRangeFromMask(baseEpochDay, effectiveActiveDaysMask)

    /**
     * Проверяет, содержит ли файл активные ночные рейсы (`>= 24:00:00`) за дату [targetDate]
     * (которые обслуживают окно `00:00–04:00` следующего календарного дня).
     */
    fun hasOvernightServiceForDate(targetDate: LocalDate): Boolean {
        if (closed || numTrips <= 0) return false
        val offset = dayOffsetFor(targetDate)
        if (offset !in 0..VALIDITY_WINDOW_DAYS.toInt().coerceAtMost(63)) return false
        return (overnightActiveDaysMask and (1L shl offset)) != 0L
    }

    /**
     * Проверяет покрытие даты [targetDate] с учётом ночного окна `00:00–04:00`:
     * - В дневные часы (`requirePrevDayForNight == false`) достаточно активных рейсов на [targetDate].
     * - В ночные часы (`00:00–04:00`, `requirePrevDayForNight == true`) дополнительно проверяется
     *   покрытие [targetDate.minusDays(1)] для ночных `prev_`-рейсов.
     */
    fun coversDate(
        targetDate: LocalDate,
        requirePrevDayForNight: Boolean = false
    ): Boolean {
        if (!hasServiceForDate(targetDate)) return false
        if (requirePrevDayForNight && !hasServiceForDate(targetDate.minusDays(1))) return false
        return true
    }

    // --- Stops CSR ---
    fun stopPatternStart(stopIdx: Int): Int = stopPatternOffsets.get(stopIdx)
    fun stopPatternEnd(stopIdx: Int): Int = stopPatternOffsets.get(stopIdx + 1)
    fun stopPatternPacked(k: Int): Int = stopPatterns.get(k)
    fun stopFlagsAt(stopIdx: Int): Int = stopFlags.get(stopIdx)

    fun stopZone(stopIdx: Int): String = when (stopFlagsAt(stopIdx) and 0x7) {
        1 -> "B"
        2 -> "C"
        3 -> "D"
        else -> "A"
    }

    fun stopIsRail(stopIdx: Int): Boolean = (stopFlagsAt(stopIdx) and (1 shl 3)) != 0
    fun stopIsOnDemand(stopIdx: Int): Boolean = (stopFlagsAt(stopIdx) and (1 shl 4)) != 0
    fun stopGroupId(stopIdx: Int): Int = (stopFlagsAt(stopIdx) ushr 16) and 0xFFFF

    // --- Patterns CSR ---
    fun patternStopStart(patternIdx: Int): Int = patternStopOffsets.get(patternIdx)
    fun patternStopEnd(patternIdx: Int): Int = patternStopOffsets.get(patternIdx + 1)
    fun patternStopCount(patternIdx: Int): Int = patternStopEnd(patternIdx) - patternStopStart(patternIdx)
    fun patternStopAt(patternIdx: Int, pos: Int): Int = patternStops.get(patternStopStart(patternIdx) + pos)
    fun patternTripStart(patternIdx: Int): Int = patternTripOffsets.get(patternIdx)
    fun patternTripEnd(patternIdx: Int): Int = patternTripOffsets.get(patternIdx + 1)
    fun patternRouteUiIdx(patternIdx: Int): Int = patternRouteUiIdx.get(patternIdx)

    // --- Trips & 64-bit Calendar Masks ---
    fun tripServiceMask(tripIdx: Int): Long = tripServiceMasks.get(tripIdx)
    fun tripFirstDepartureSec(tripIdx: Int): Int = tripFirstDepartureSec.get(tripIdx)
    fun tripStopTimeStart(tripIdx: Int): Int = tripStopTimeOffsets.get(tripIdx)
    fun tripStopTimeEnd(tripIdx: Int): Int = tripStopTimeOffsets.get(tripIdx + 1)
    fun tripPatternIdx(tripIdx: Int): Int = tripPatternIdx.get(tripIdx)

    fun isTripActiveOnDayOffset(tripIdx: Int, dayOffset: Int): Boolean {
        if (dayOffset !in 0..63) return false
        return (tripServiceMasks.get(tripIdx) and (1L shl dayOffset)) != 0L
    }

    // --- Delta-packed StopTimes (UInt16 arrDelta | UInt16 depDelta) ---
    fun tripArrivalSec(tripIdx: Int, pos: Int): Int {
        val packed = stopTimesDelta.get(tripStopTimeOffsets.get(tripIdx) + pos)
        val arrDelta = packed and 0xFFFF
        return tripFirstDepartureSec.get(tripIdx) + arrDelta
    }

    fun tripDepartureSec(tripIdx: Int, pos: Int): Int {
        val packed = stopTimesDelta.get(tripStopTimeOffsets.get(tripIdx) + pos)
        val depDelta = (packed ushr 16) and 0xFFFF
        return tripFirstDepartureSec.get(tripIdx) + depDelta
    }

    // --- Transfers CSR ---
    fun transferStart(stopIdx: Int): Int = transferOffsets.get(stopIdx)
    fun transferEnd(stopIdx: Int): Int = transferOffsets.get(stopIdx + 1)
    fun transferTargetStop(k: Int): Int = (transferData.get(k) ushr 32).toInt()
    val hasRoutingRules: Boolean get() = rulesOffset != 0

    fun accessibility(trip: Int): Int =
        if (rulesOffset == 0) 0 else mappedBuffer.get(rulesOffset + trip).toInt()

    fun timeFlags(trip: Int, pos: Int): Int =
        if (rulesOffset == 0) 0 else mappedBuffer.get(rulesOffset + numTrips + tripStopTimeStart(trip) + pos).toInt()

    private val transferDetailsOffset get() = rulesOffset + numTrips + numStopTimes
    fun transferMeters(k: Int): Int = if (rulesOffset == 0) (transferWalkSec(k) * 1.25).toInt()
        else mappedBuffer.getInt(transferDetailsOffset + 8 * k)
    fun transferMinimum(k: Int): Int = if (rulesOffset == 0) 0
        else mappedBuffer.getInt(transferDetailsOffset + 8 * k + 4)

    fun transferForbidden(from: Int, to: Int): Boolean {
        if (rulesOffset == 0) return false
        val base = transferDetailsOffset + 8 * numTransfers
        var lo = 0
        var hi = mappedBuffer.getInt(base) - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val offset = base + 4 + 8 * mid
            val cmp = mappedBuffer.getInt(offset).compareTo(from).takeIf { it != 0 }
                ?: mappedBuffer.getInt(offset + 4).compareTo(to)
            if (cmp == 0) return true
            if (cmp < 0) lo = mid + 1 else hi = mid - 1
        }
        return false
    }

    fun transferWalkSec(k: Int): Int = transferData.get(k).toInt()

    // --- GTFS-RT Fast Hash Lookup ---
    fun findTripIndexByGtfsId(gtfsTripId: String, serviceDayOffset: Int? = null): Int {
        if (closed || numTrips == 0 || gtfsTripId.isBlank()) return -1
        val exact = findTripIndexByExactHash(fnv1a64(gtfsTripId), serviceDayOffset)
        if (exact >= 0) return exact
        // Поддержка склеенного расписания переходных дней (префиксы cur_ / next_ в build_gtfs_db.py)
        if (!gtfsTripId.startsWith("cur_") && !gtfsTripId.startsWith("next_")) {
            val curIdx = findTripIndexByExactHash(fnv1a64("cur_$gtfsTripId"))
            if (curIdx >= 0) return curIdx
            val nextIdx = findTripIndexByExactHash(fnv1a64("next_$gtfsTripId"))
            if (nextIdx >= 0) return nextIdx
        } else {
            val stripped = gtfsTripId.removePrefix("cur_").removePrefix("next_")
            if (stripped.isNotEmpty() && stripped != gtfsTripId) {
                val strippedIdx = findTripIndexByExactHash(fnv1a64(stripped))
                if (strippedIdx >= 0) return strippedIdx
            }
        }
        return -1
    }

    private fun findTripIndexByExactHash(targetHash: Long, serviceDayOffset: Int? = null): Int {
        var lo = 0
        var hi = numTrips - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val midVal = rtTripHashSorted.get(mid)
            when {
                midVal < targetHash -> lo = mid + 1
                midVal > targetHash -> hi = mid - 1
                else -> {
                    // ZTM повторно использует trip_id в разных выпусках с непересекающимися календарями.
                    var first = mid
                    while (first > 0 && rtTripHashSorted.get(first - 1) == targetHash) first--
                    var last = mid
                    while (last + 1 < numTrips && rtTripHashSorted.get(last + 1) == targetHash) last++
                    if (first == last) return rtTripIdx.get(mid)
                    val day = serviceDayOffset ?: dayOffsetFor(LocalDate.now(WARSAW_ZONE))
                    var overnight = -1
                    for (i in first..last) {
                        val idx = rtTripIdx.get(i)
                        if (isTripActiveOnDayOffset(idx, day)) return idx
                        if (isTripActiveOnDayOffset(idx, day - 1)) overnight = idx
                    }
                    return overnight
                }
            }
        }
        return -1
    }

    fun isBoundToBackgroundMap(tripDelaysByGtfsId: Map<String, Int>): Boolean =
        tripDelaysByGtfsId === boundBackgroundMapRef

    fun beginBackgroundDelayUpdate() {
        synchronized(liveDelaysLock) {
            liveDelaysSec.fill(0)
            bgMaxDelayAcc = 0
            bgMaxEarlyAcc = 0
            lastAppliedDelaysRef = null
            lastAppliedDelaysSize = -1
        }
    }

    fun setBackgroundLiveDelay(tripIdx: Int, delaySec: Int) {
        if (closed || tripIdx !in liveDelaysSec.indices) return
        liveDelaysSec[tripIdx] = delaySec
        if (delaySec > bgMaxDelayAcc) bgMaxDelayAcc = delaySec
        else if (-delaySec > bgMaxEarlyAcc) bgMaxEarlyAcc = -delaySec
    }

    fun commitBackgroundDelayUpdate(sourceMap: Map<String, Int>) {
        synchronized(liveDelaysLock) {
            maxLiveDelaySec = bgMaxDelayAcc.coerceIn(0, pl.poznan.pyrtransit.config.RoutingConfig.MAX_EXPECTED_DELAY_SEC)
            maxLiveEarlySec = bgMaxEarlyAcc.coerceIn(0, pl.poznan.pyrtransit.config.RoutingConfig.EARLY_DEPARTURE_ALLOWANCE_SEC)
            boundBackgroundMapRef = sourceMap
            lastAppliedDelaysRef = null
            lastAppliedDelaysSize = -1
        }
    }

    fun clearLiveDelays() {
        synchronized(liveDelaysLock) {
            liveDelaysSec.fill(0)
            bgMaxDelayAcc = 0
            bgMaxEarlyAcc = 0
            maxLiveDelaySec = 0
            maxLiveEarlySec = 0
            boundBackgroundMapRef = null
            lastAppliedDelaysRef = null
            lastAppliedDelaysSize = 0
        }
    }

    fun applyLiveDelays(tripDelaysByGtfsId: Map<String, Int>) {
        if (closed) return
        if (tripDelaysByGtfsId === boundBackgroundMapRef) return
        // Быстрый путь O(1), если передан тот же неизменяемый снимок задержек
        if (tripDelaysByGtfsId === lastAppliedDelaysRef && tripDelaysByGtfsId.size == lastAppliedDelaysSize) {
            return
        }
        synchronized(liveDelaysLock) {
            if (closed) return
            if (tripDelaysByGtfsId === boundBackgroundMapRef) return
            if (tripDelaysByGtfsId === lastAppliedDelaysRef && tripDelaysByGtfsId.size == lastAppliedDelaysSize) {
                return
            }
            liveDelaysSec.fill(0)
            var maxD = 0
            var maxE = 0
            if (tripDelaysByGtfsId.isNotEmpty()) {
                for ((tripId, delaySec) in tripDelaysByGtfsId) {
                    if (delaySec == 0) continue
                    val idx = findTripIndexByGtfsId(tripId)
                    if (idx >= 0) {
                        liveDelaysSec[idx] = delaySec
                        if (delaySec > maxD) maxD = delaySec
                        else if (-delaySec > maxE) maxE = -delaySec
                    }
                }
            }
            maxLiveDelaySec = maxD.coerceIn(0, pl.poznan.pyrtransit.config.RoutingConfig.MAX_EXPECTED_DELAY_SEC)
            maxLiveEarlySec = maxE.coerceIn(0, pl.poznan.pyrtransit.config.RoutingConfig.EARLY_DEPARTURE_ALLOWANCE_SEC)
            boundBackgroundMapRef = null
            lastAppliedDelaysRef = tripDelaysByGtfsId
            lastAppliedDelaysSize = tripDelaysByGtfsId.size
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { unmapBuffer(mappedBuffer) }
        runCatching { raf.close() }
    }

    companion object {
        const val MAGIC_PYRT = 0x54525950 // "PYRT" little-endian
        const val FORMAT_VERSION = 1
        const val HEADER_SIZE_BYTES = 64
        const val VALIDITY_WINDOW_DAYS = 60L
        /** Верхняя граница ночного окна (`00:00–04:00`), в котором требуются вчерашние `prev_`-рейсы. */
        const val NIGHT_WINDOW_END_SEC = 4 * 3600
        private val WARSAW_ZONE: ZoneId = TransitTime.WARSAW_ZONE

        fun isNightWindowSec(timeOfDaySec: Int): Boolean =
            timeOfDaySec in 0 until NIGHT_WINDOW_END_SEC

        fun fnv1a64(text: String): Long {
            var h = -0x340d631b7bdddcdbL // 0xCBF29CE484222325L signed
            val prime = 0x100000001B3L
            val len = text.length
            var i = 0
            while (i < len) {
                val c = text[i].code
                if (c < 0x80) {
                    h = (h xor c.toLong()) * prime
                } else if (c < 0x800) {
                    h = (h xor (0xC0L or (c ushr 6).toLong())) * prime
                    h = (h xor (0x80L or (c and 0x3F).toLong())) * prime
                } else if (c in 0xD800..0xDBFF && i + 1 < len && text[i + 1].code in 0xDC00..0xDFFF) {
                    val cp = 0x10000 + ((c - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
                    h = (h xor (0xF0L or (cp ushr 18).toLong())) * prime
                    h = (h xor (0x80L or ((cp ushr 12) and 0x3F).toLong())) * prime
                    h = (h xor (0x80L or ((cp ushr 6) and 0x3F).toLong())) * prime
                    h = (h xor (0x80L or (cp and 0x3F).toLong())) * prime
                    i++
                } else {
                    h = (h xor (0xE0L or (c ushr 12).toLong())) * prime
                    h = (h xor (0x80L or ((c ushr 6) and 0x3F).toLong())) * prime
                    h = (h xor (0x80L or (c and 0x3F).toLong())) * prime
                }
                i++
            }
            return h
        }

        fun unpackPatternIdx(packedStopPattern: Int): Int = packedStopPattern ushr 12
        fun unpackStopSeq(packedStopPattern: Int): Int = packedStopPattern and 0xFFF

        data class DateCoverageSummary(
            val isValid: Boolean,
            val baseEpochDay: Int = 0,
            val activeDaysMask: Long = 0L,
            val nonRailActiveDaysMask: Long = 0L,
            val numStops: Int = 0,
            val numTrips: Int = 0
        ) {
            val effectiveActiveDaysMask: Long
                get() = if (nonRailActiveDaysMask != 0L) nonRailActiveDaysMask else activeDaysMask

            fun hasServiceForDate(targetDate: LocalDate): Boolean {
                if (!isValid) return false
                val offset = (targetDate.toEpochDay() - baseEpochDay.toLong()).toInt()
                if (offset !in 0..VALIDITY_WINDOW_DAYS.toInt().coerceAtMost(63)) return false
                return (effectiveActiveDaysMask and (1L shl offset)) != 0L
            }

            fun activeDateRange(): Pair<LocalDate, LocalDate>? {
                if (!isValid) return null
                return computeDateRangeFromMask(baseEpochDay, effectiveActiveDaysMask)
            }
        }

        fun computeDateRangeFromMask(baseEpochDay: Int, mask: Long): Pair<LocalDate, LocalDate>? {
            val maxBit = VALIDITY_WINDOW_DAYS.toInt().coerceAtMost(63)
            var minOff = -1
            var maxOff = -1
            for (bit in 0..maxBit) {
                if ((mask and (1L shl bit)) != 0L) {
                    if (minOff == -1) minOff = bit
                    maxOff = bit
                }
            }
            if (minOff == -1) return null
            return LocalDate.ofEpochDay(baseEpochDay.toLong() + minOff) to
                LocalDate.ofEpochDay(baseEpochDay.toLong() + maxOff)
        }

        private fun readIntArray(raf: RandomAccessFile, byteOffset: Long, count: Int): IntArray {
            val out = IntArray(count)
            if (count <= 0) return out
            raf.seek(byteOffset)
            val chunk = ByteArray(minOf(64 * 1024, count * 4))
            val bb = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN)
            var idx = 0
            while (idx < count) {
                val toReadInts = minOf(count - idx, chunk.size / 4)
                raf.readFully(chunk, 0, toReadInts * 4)
                bb.position(0)
                for (i in 0 until toReadInts) {
                    out[idx + i] = bb.getInt(i * 4)
                }
                idx += toReadInts
            }
            return out
        }

        /**
         * Сверхбыстрая проверка покрытия дат без `mmap` (через последовательное чтение
         * `stopFlags`, `patternStops`, `tripPatternIdx` и `tripServiceMasks` из `RandomAccessFile`),
         * чтобы не удерживать файловое отображение перед атомарной ротацией/заменой.
         */
        fun inspectDateCoverage(
            file: File,
            todayEpochDay: Long = LocalDate.now(WARSAW_ZONE).toEpochDay(),
            allowFutureStart: Boolean = true
        ): DateCoverageSummary {
            if (!file.exists() || file.length() < HEADER_SIZE_BYTES) {
                return DateCoverageSummary(isValid = false)
            }
            return try {
                RandomAccessFile(file, "r").use { raf ->
                    val len = raf.length()
                    val headerBytes = ByteArray(HEADER_SIZE_BYTES)
                    raf.readFully(headerBytes)
                    val header = PyrtBinaryHeader.parse(headerBytes)
                    val baseEpochDay = header.baseEpochDay
                    val numStops = header.numStops
                    val numPatterns = header.numPatterns
                    val numTrips = header.numTrips
                    val offStops = header.offStopsUnsigned
                    val offPatterns = header.offPatternsUnsigned
                    val offTrips = header.offTripsUnsigned

                    if (header.magic != MAGIC_PYRT || header.version != FORMAT_VERSION ||
                        header.totalSize != len || numTrips <= 0 || numStops <= 0 || numPatterns <= 0
                    ) {
                        return DateCoverageSummary(isValid = false)
                    }
                    val startsInFuture = todayEpochDay < baseEpochDay.toLong()
                    if (startsInFuture && (!allowFutureStart || baseEpochDay.toLong() > todayEpochDay + VALIDITY_WINDOW_DAYS)) {
                        return DateCoverageSummary(isValid = false, baseEpochDay = baseEpochDay, numStops = numStops, numTrips = numTrips)
                    }
                    if (todayEpochDay > baseEpochDay.toLong() + VALIDITY_WINDOW_DAYS) {
                        return DateCoverageSummary(isValid = false, baseEpochDay = baseEpochDay, numStops = numStops, numTrips = numTrips)
                    }
                    val masksByteLen = numTrips.toLong() * 8L
                    if (offTrips + masksByteLen > len) {
                        return DateCoverageSummary(isValid = false, baseEpochDay = baseEpochDay, numStops = numStops, numTrips = numTrips)
                    }

                    // Определяем не-ж/д паттерны по stopFlags (бит 3 = isRail), чтобы 1–2% ж/д рейсов
                    // не скрывали отсутствие городских рейсов ZTM на сегодняшнюю дату.
                    val patternIsNonRail: BooleanArray? = runCatching {
                        val lastStopPatOffPos = offStops + numStops.toLong() * 4L
                        if (lastStopPatOffPos + 4L > len) return@runCatching null
                        raf.seek(lastStopPatOffPos)
                        val tmp4 = ByteArray(4)
                        raf.readFully(tmp4)
                        val totalStopPatterns = ByteBuffer.wrap(tmp4).order(ByteOrder.LITTLE_ENDIAN).getInt(0)
                        if (totalStopPatterns < 0) return@runCatching null

                        val stopFlagsOff = offStops + (numStops.toLong() + 1L + totalStopPatterns.toLong()) * 4L
                        if (stopFlagsOff + numStops.toLong() * 4L > len) return@runCatching null
                        val stopFlagsArr = readIntArray(raf, stopFlagsOff, numStops)

                        val patOffsetsBytes = (numPatterns.toLong() + 1L) * 4L
                        if (offPatterns + patOffsetsBytes > len) return@runCatching null
                        val patStopOffsets = readIntArray(raf, offPatterns, numPatterns + 1)
                        val totalPatternStops = patStopOffsets[numPatterns]
                        if (totalPatternStops < 0) return@runCatching null
                        val patStopsOff = offPatterns + patOffsetsBytes
                        if (patStopsOff + totalPatternStops.toLong() * 4L > len) return@runCatching null
                        val patStops = readIntArray(raf, patStopsOff, totalPatternStops)

                        val nonRail = BooleanArray(numPatterns)
                        for (p in 0 until numPatterns) {
                            val sStart = patStopOffsets[p]
                            val sEnd = patStopOffsets[p + 1]
                            for (k in sStart until sEnd) {
                                val sIdx = patStops[k]
                                if (sIdx in 0 until numStops && (stopFlagsArr[sIdx] and (1 shl 3)) == 0) {
                                    nonRail[p] = true
                                    break
                                }
                            }
                        }
                        nonRail
                    }.getOrNull()

                    val tripPatternIdxArr: IntArray? = if (patternIsNonRail != null) {
                        val tripPatOff = offTrips + masksByteLen + (2L * numTrips.toLong() + 1L) * 4L
                        if (tripPatOff + numTrips.toLong() * 4L <= len) {
                            runCatching { readIntArray(raf, tripPatOff, numTrips) }.getOrNull()
                        } else {
                            null
                        }
                    } else {
                        null
                    }

                    raf.seek(offTrips)
                    var combinedMask = 0L
                    var nonRailMask = 0L
                    var tripCursor = 0
                    val chunk = ByteArray(minOf(64 * 1024, numTrips * 8))
                    val bb = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN)
                    while (tripCursor < numTrips) {
                        val tripsInChunk = minOf(numTrips - tripCursor, chunk.size / 8)
                        val bytesToRead = tripsInChunk * 8
                        raf.readFully(chunk, 0, bytesToRead)
                        bb.position(0)
                        for (i in 0 until tripsInChunk) {
                            val m = bb.getLong(i * 8)
                            combinedMask = combinedMask or m
                            if (patternIsNonRail != null && tripPatternIdxArr != null) {
                                val p = tripPatternIdxArr[tripCursor + i]
                                if (p in 0 until numPatterns && patternIsNonRail[p]) {
                                    nonRailMask = nonRailMask or m
                                }
                            }
                        }
                        tripCursor += tripsInChunk
                    }
                    DateCoverageSummary(
                        isValid = true,
                        baseEpochDay = baseEpochDay,
                        activeDaysMask = combinedMask,
                        nonRailActiveDaysMask = nonRailMask,
                        numStops = numStops,
                        numTrips = numTrips
                    )
                }
            } catch (_: Exception) {
                DateCoverageSummary(isValid = false)
            }
        }

        data class ValidationResult(
            val isValid: Boolean,
            val baseEpochDay: Int = 0,
            val numStops: Int = 0,
            val numPatterns: Int = 0,
            val numTrips: Int = 0,
            val error: String? = null,
            val startsInFuture: Boolean = false
        )

        fun validateFile(
            file: File,
            verifyCrc: Boolean = true,
            todayEpochDay: Long = LocalDate.now(WARSAW_ZONE).toEpochDay(),
            allowFutureStart: Boolean = false
        ): ValidationResult {
            if (!file.exists() || file.length() < HEADER_SIZE_BYTES) {
                return ValidationResult(false, error = "File missing or smaller than 64B header")
            }
            return try {
                RandomAccessFile(file, "r").use { raf ->
                    val len = raf.length()
                    val headerBytes = ByteArray(HEADER_SIZE_BYTES)
                    raf.readFully(headerBytes)
                    val header = PyrtBinaryHeader.parse(headerBytes)
                    val baseEpochDay = header.baseEpochDay
                    val expectedCrc = header.expectedCrc
                    val numStops = header.numStops
                    val numPatterns = header.numPatterns
                    val numTrips = header.numTrips

                    if (header.magic != MAGIC_PYRT || header.version != FORMAT_VERSION) {
                        return ValidationResult(false, error = "Bad magic/version: ${header.magic}/${header.version}")
                    }
                    if (header.totalSize != len) {
                        return ValidationResult(false, error = "Size mismatch: header=${header.totalSize}, actual=$len")
                    }
                    val startsInFuture = todayEpochDay < baseEpochDay.toLong()
                    if (startsInFuture && !allowFutureStart) {
                        return ValidationResult(
                            false,
                            baseEpochDay = baseEpochDay,
                            error = "Schedule starts in future (baseEpochDay=$baseEpochDay, today=$todayEpochDay)",
                            startsInFuture = true
                        )
                    }
                    if (startsInFuture && baseEpochDay.toLong() > todayEpochDay + VALIDITY_WINDOW_DAYS) {
                        return ValidationResult(
                            false,
                            baseEpochDay = baseEpochDay,
                            error = "Schedule starts too far in future (baseEpochDay=$baseEpochDay, today=$todayEpochDay)",
                            startsInFuture = true
                        )
                    }
                    if (todayEpochDay > baseEpochDay.toLong() + VALIDITY_WINDOW_DAYS) {
                        return ValidationResult(false, baseEpochDay = baseEpochDay, error = "Schedule expired")
                    }
                    if (verifyCrc) {
                        val actualCrc = computeFileCrc32(raf, len)
                        if (actualCrc != expectedCrc) {
                            return ValidationResult(false, baseEpochDay = baseEpochDay, error = "CRC32 mismatch")
                        }
                    }
                    ValidationResult(
                        isValid = true,
                        baseEpochDay = baseEpochDay,
                        numStops = numStops,
                        numPatterns = numPatterns,
                        numTrips = numTrips,
                        startsInFuture = startsInFuture
                    )
                }
            } catch (e: Exception) {
                ValidationResult(false, error = e.message)
            }
        }

        fun open(
            file: File,
            verifyCrc: Boolean = true,
            todayEpochDay: Long = LocalDate.now(WARSAW_ZONE).toEpochDay(),
            allowFutureStart: Boolean = false
        ): RaptorBinaryStore {
            if (!file.exists() || file.length() < HEADER_SIZE_BYTES) {
                throw IOException("Invalid raptor_engine.bin: ${file.absolutePath}")
            }
            val raf = RandomAccessFile(file, "r")
            try {
                val len = raf.length()
                val mapped = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0L, len)
                mapped.order(ByteOrder.LITTLE_ENDIAN)

                val header = PyrtBinaryHeader.parse(mapped)
                if (header.magic != MAGIC_PYRT || header.version != FORMAT_VERSION) {
                    throw IOException("Unsupported PYRT magic=${header.magic} version=${header.version}")
                }
                val baseEpochDay = header.baseEpochDay
                val expectedCrc = header.expectedCrc
                val numStops = header.numStops
                val numPatterns = header.numPatterns
                val numTrips = header.numTrips
                val numStopTimes = header.numStopTimes
                val numTransfers = header.numTransfers
                val offStops = header.offStops
                val offPatterns = header.offPatterns
                val offTrips = header.offTrips
                val offStopTimes = header.offStopTimes
                val offTransfers = header.offTransfers
                val offRtLookup = header.offRtLookup
                val totalSize = header.totalSize

                if (totalSize != len) {
                    throw IOException("PYRT size mismatch: header=$totalSize actual=$len")
                }
                if (todayEpochDay < baseEpochDay.toLong()) {
                    if (!allowFutureStart || baseEpochDay.toLong() > todayEpochDay + VALIDITY_WINDOW_DAYS) {
                        throw IOException("PYRT schedule starts in future (baseEpochDay=$baseEpochDay, today=$todayEpochDay)")
                    }
                }
                if (todayEpochDay > baseEpochDay.toLong() + VALIDITY_WINDOW_DAYS) {
                    throw IOException("PYRT schedule expired (baseEpochDay=$baseEpochDay, today=$todayEpochDay)")
                }
                if (verifyCrc) {
                    val actualCrc = computeBufferCrc32(mapped, len.toInt())
                    if (actualCrc != expectedCrc) {
                        throw IOException("PYRT CRC32 mismatch: expected=$expectedCrc actual=$actualCrc")
                    }
                }

                // 1. Stops section
                val stopPatternOffsets = sliceIntBuffer(mapped, offStops, numStops + 1)
                val totalStopPatterns = stopPatternOffsets.get(numStops)
                val stopPatterns = sliceIntBuffer(mapped, offStops + (numStops + 1) * 4, totalStopPatterns)
                val stopFlags = sliceIntBuffer(mapped, offStops + (numStops + 1 + totalStopPatterns) * 4, numStops)

                // 2. Patterns section
                val patternStopOffsets = sliceIntBuffer(mapped, offPatterns, numPatterns + 1)
                val totalPatternStops = patternStopOffsets.get(numPatterns)
                val patternStops = sliceIntBuffer(mapped, offPatterns + (numPatterns + 1) * 4, totalPatternStops)
                val patternTripOffsets = sliceIntBuffer(mapped, offPatterns + (numPatterns + 1 + totalPatternStops) * 4, numPatterns + 1)
                val patternRouteUiIdx = sliceIntBuffer(mapped, offPatterns + (numPatterns + 1 + totalPatternStops + numPatterns + 1) * 4, numPatterns)

                // 3. Trips section (tripServiceMasks is 8-byte aligned at offTrips)
                val tripServiceMasks = sliceLongBuffer(mapped, offTrips, numTrips)
                val offTripsIntPart = offTrips + numTrips * 8
                val tripFirstDepartureSec = sliceIntBuffer(mapped, offTripsIntPart, numTrips)
                val tripStopTimeOffsets = sliceIntBuffer(mapped, offTripsIntPart + numTrips * 4, numTrips + 1)
                val tripPatternIdx = sliceIntBuffer(mapped, offTripsIntPart + (numTrips + 1 + numTrips) * 4, numTrips)

                // 4. StopTimes section
                val stopTimesDelta = sliceIntBuffer(mapped, offStopTimes, numStopTimes)

                // 5. Transfers section (transferData is 8-byte aligned at offTransfers)
                val transferData = sliceLongBuffer(mapped, offTransfers, numTransfers)
                val transferOffsets = sliceIntBuffer(mapped, offTransfers + numTransfers * 8, numStops + 1)

                // 6. RtLookup section (rtTripHashSorted is 8-byte aligned at offRtLookup)
                val rtTripHashSorted = sliceLongBuffer(mapped, offRtLookup, numTrips)
                val rtTripIdx = sliceIntBuffer(mapped, offRtLookup + numTrips * 8, numTrips)

                // PYRT v1 files without RFL1 end at the aligned RT index.
                val tail = (offRtLookup.toLong() + 12L * numTrips + 7L) and -8L
                val rulesOffset = if (tail == len) 0 else {
                    val countAt = tail + 4L + numTrips + numStopTimes + 8L * numTransfers
                    if (tail < 0 || countAt + 4 > len || mapped.getInt(tail.toInt()) != PyrtBinaryHeader.MAGIC_RFL1) {
                        throw IOException("Invalid RFL1 schedule extension")
                    }
                    val count = mapped.getInt(countAt.toInt())
                    if (count < 0 || ((countAt + 4 + 8L * count + 7L) and -8L) != len) {
                        throw IOException("Invalid RFL1 transfer count")
                    }
                    tail.toInt() + 4
                }
                return RaptorBinaryStore(
                    file = file,
                    raf = raf,
                    mappedBuffer = mapped,
                    rulesOffset = rulesOffset,
                    baseEpochDay = baseEpochDay,
                    crc32 = expectedCrc,
                    numStops = numStops,
                    numPatterns = numPatterns,
                    numTrips = numTrips,
                    numStopTimes = numStopTimes,
                    numTransfers = numTransfers,
                    totalStopPatterns = totalStopPatterns,
                    totalPatternStops = totalPatternStops,
                    stopPatternOffsets = stopPatternOffsets,
                    stopPatterns = stopPatterns,
                    stopFlags = stopFlags,
                    patternStopOffsets = patternStopOffsets,
                    patternStops = patternStops,
                    patternTripOffsets = patternTripOffsets,
                    patternRouteUiIdx = patternRouteUiIdx,
                    tripServiceMasks = tripServiceMasks,
                    tripFirstDepartureSec = tripFirstDepartureSec,
                    tripStopTimeOffsets = tripStopTimeOffsets,
                    tripPatternIdx = tripPatternIdx,
                    stopTimesDelta = stopTimesDelta,
                    transferData = transferData,
                    transferOffsets = transferOffsets,
                    rtTripHashSorted = rtTripHashSorted,
                    rtTripIdx = rtTripIdx
                )
            } catch (t: Throwable) {
                runCatching { raf.close() }
                throw t
            }
        }

        private fun sliceIntBuffer(mapped: MappedByteBuffer, byteOffset: Int, count: Int): IntBuffer {
            val dup = mapped.duplicate()
            dup.position(byteOffset)
            dup.limit(byteOffset + count * 4)
            return dup.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        }

        private fun sliceLongBuffer(mapped: MappedByteBuffer, byteOffset: Int, count: Int): LongBuffer {
            val dup = mapped.duplicate()
            dup.position(byteOffset)
            dup.limit(byteOffset + count * 8)
            return dup.slice().order(ByteOrder.LITTLE_ENDIAN).asLongBuffer()
        }

        private fun computeBufferCrc32(mapped: MappedByteBuffer, totalLen: Int): Long {
            val crc = CRC32()
            val dup = mapped.duplicate()
            dup.position(0)
            val chunk = ByteArray(minOf(64 * 1024, totalLen))
            var offset = 0
            while (offset < totalLen) {
                val toRead = minOf(chunk.size, totalLen - offset)
                dup.get(chunk, 0, toRead)
                if (offset == 0 && toRead >= 16) {
                    chunk[12] = 0
                    chunk[13] = 0
                    chunk[14] = 0
                    chunk[15] = 0
                }
                crc.update(chunk, 0, toRead)
                offset += toRead
            }
            return crc.value
        }

        private fun computeFileCrc32(raf: RandomAccessFile, totalLen: Long): Long {
            val crc = CRC32()
            raf.seek(0L)
            val chunk = ByteArray(64 * 1024)
            var offset = 0L
            while (offset < totalLen) {
                val toRead = minOf(chunk.size.toLong(), totalLen - offset).toInt()
                raf.readFully(chunk, 0, toRead)
                if (offset == 0L && toRead >= 16) {
                    chunk[12] = 0
                    chunk[13] = 0
                    chunk[14] = 0
                    chunk[15] = 0
                }
                crc.update(chunk, 0, toRead)
                offset += toRead
            }
            return crc.value
        }

        private fun unmapBuffer(buffer: MappedByteBuffer) {
            try {
                val cleanerMethod = buffer.javaClass.getMethod("cleaner")
                cleanerMethod.isAccessible = true
                val cleaner = cleanerMethod.invoke(buffer)
                if (cleaner != null) {
                    cleaner.javaClass.getMethod("clean").invoke(cleaner)
                }
            } catch (_: Throwable) {
                // Fallback: GC will release mapping on Android ART
            }
        }
    }
}
