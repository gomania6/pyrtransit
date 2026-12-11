package pl.poznan.pyrtransit.data.realtime

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.local.DatabaseHolder
import pl.poznan.pyrtransit.domain.model.VehicleEquipmentMask
import pl.poznan.pyrtransit.domain.model.VehicleTelemetry
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringReader
import java.util.zip.GZIPInputStream

/**
 * Офлайн-репозиторий словаря транспортных средств ZTM Poznań (`vehicle_dictionary.csv`).
 *
 * - Хранит все бортовые характеристики в одном плоском массиве `ShortArray(10_000)` (~20 КБ RAM):
 *   поиск оснащения по бортовому номеру `0..9999` выполняется за O(1) без аллокаций.
 * - Кэширует исходный CSV в `filesDir/ztm_vehicle_dictionary.csv` с атомарной заменой `.tmp` -> `.csv`.
 * - Синхронизируется в фоне раз в 5 дней (или при отсутствии локальной копии), при офлайне использует кэш.
 */
class VehicleDictionaryRepository(
    private val filesDir: File,
    private val okHttpClient: OkHttpClient
) {
    constructor(context: Context, okHttpClient: OkHttpClient) : this(
        filesDir = context.filesDir,
        okHttpClient = okHttpClient
    )

    private val cacheFile: File get() = File(filesDir, AppConfig.LOCAL_VEHICLE_DICTIONARY_FILENAME)
    private val syncMutex = Mutex()

    @Volatile
    private var masksByVehicleNumber: ShortArray = ShortArray(TABLE_SIZE)

    @Volatile
    private var loadedVehicleCount: Int = 0

    @Volatile
    private var lastAttemptEpochMs: Long = 0L

    private val _dictionaryVersion = MutableStateFlow(0)
    /** Инкрементируется при каждой загрузке/обновлении словаря для реактивного обновления UI */
    val dictionaryVersion: StateFlow<Int> = _dictionaryVersion.asStateFlow()

    init {
        loadFromDiskCache()
    }

    fun getLoadedCount(): Int = loadedVehicleCount

    fun getLastUpdatedEpochMs(): Long =
        if (cacheFile.exists() && cacheFile.length() > 0L) cacheFile.lastModified() else 0L

    fun isCacheStale(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        if (loadedVehicleCount <= 0) return true
        val modified = getLastUpdatedEpochMs()
        if (modified <= 0L) return true
        return (nowEpochMs - modified) >= SYNC_INTERVAL_MS
    }

    /**
     * Zero-Allocation O(1) поиск битовой маски оснащения по бортовому номеру `0..9999`.
     * Возвращает `0` ([VehicleEquipmentMask.UNKNOWN]), если борт отсутствует в словаре.
     */
    fun lookupMask(vehicleNumber: Int): Short {
        val table = masksByVehicleNumber
        return if (vehicleNumber in 0 until TABLE_SIZE) table[vehicleNumber] else VehicleEquipmentMask.UNKNOWN
    }

    /**
     * O(1) поиск маски оснащения по строкам `vehicle.id` / `vehicle.label` из GTFS-RT.
     */
    fun lookupMask(vehicleId: String?, label: String? = null): Short {
        val num = VehicleEquipmentMask.extractVehicleNumber(vehicleId, label) ?: return VehicleEquipmentMask.UNKNOWN
        return lookupMask(num)
    }

    /**
     * Возвращает [VehicleTelemetry] по строкам `vehicle.id` / `vehicle.label`.
     */
    fun lookupTelemetry(
        vehicleId: String?,
        label: String? = null,
        isTramHint: Boolean? = null
    ): VehicleTelemetry {
        val num = VehicleEquipmentMask.extractVehicleNumber(vehicleId, label)
            ?: return VehicleTelemetry(isTram = isTramHint ?: false)
        val mask = lookupMask(num)
        return VehicleTelemetry(
            vehicleNumber = num,
            equipmentMask = mask,
            isTram = isTramHint ?: VehicleEquipmentMask.isTramFleetNumber(num)
        )
    }

    /**
     * Фоновое обновление `vehicle_dictionary.csv` раз в 5 дней (или сразу при отсутствии локальной копии).
     */
    suspend fun syncIfStale(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val nowMs = System.currentTimeMillis()
            if (!force && !isCacheStale(nowMs)) {
                return@withContext true
            }
            if (!force && lastAttemptEpochMs > 0L && (nowMs - lastAttemptEpochMs) < MIN_RETRY_COOLDOWN_MS) {
                return@withContext loadedVehicleCount > 0
            }
            lastAttemptEpochMs = nowMs

            val csvText = runCatching { fetchCsvText(AppConfig.ZTM_VEHICLE_DICTIONARY_URL) }.getOrNull()
            if (csvText.isNullOrBlank()) {
                return@withContext loadedVehicleCount > 0
            }
            val parsed = parseCsvToBitmaskTable(csvText)
            if (parsed.count <= 0) {
                return@withContext loadedVehicleCount > 0
            }

            persistAtomically(csvText, nowMs)
            masksByVehicleNumber = parsed.table
            loadedVehicleCount = parsed.count
            _dictionaryVersion.value += 1
            true
        }
    }

    fun loadFromDiskCache(): Int {
        return runCatching {
            if (!cacheFile.exists() || cacheFile.length() <= 16L) return 0
            val text = cacheFile.readText(Charsets.UTF_8)
            val parsed = parseCsvToBitmaskTable(text)
            if (parsed.count > 0) {
                masksByVehicleNumber = parsed.table
                loadedVehicleCount = parsed.count
                _dictionaryVersion.value += 1
            }
            parsed.count
        }.getOrDefault(0)
    }

    internal fun persistAtomically(csvText: String, timestampMs: Long = System.currentTimeMillis()) {
        filesDir.mkdirs()
        val tmpFile = File(filesDir, "${AppConfig.LOCAL_VEHICLE_DICTIONARY_FILENAME}.tmp")
        try {
            tmpFile.writeText(csvText, Charsets.UTF_8)
            DatabaseHolder.atomicReplaceFile(tmpFile, cacheFile)
            runCatching { cacheFile.setLastModified(timestampMs) }
        } finally {
            if (tmpFile.exists()) {
                runCatching { tmpFile.delete() }
            }
        }
    }

    private fun fetchCsvText(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "text/csv, text/plain, */*")
            .header("Accept-Encoding", "gzip")
            .header("User-Agent", "PyrTransit-Poznan/1.0 (Android)")
            .build()

        okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body ?: return null
            val isGzip = resp.header("Content-Encoding").equals("gzip", ignoreCase = true)
            val stream = if (isGzip) GZIPInputStream(body.byteStream()) else body.byteStream()
            return stream.use { readLimitedUtf8(it, MAX_CSV_BYTES) }
        }
    }

    private fun readLimitedUtf8(input: java.io.InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream(24 * 1024)
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toString("UTF-8")
    }

    internal data class ParsedDictionary(
        val table: ShortArray,
        val count: Int
    )

    companion object {
        const val TABLE_SIZE = 10_000
        /** Интервал фоновой синхронизации словаря бортов: 5 дней (в диапазоне 3–7 дней) */
        const val SYNC_INTERVAL_MS = 5L * 24L * 60L * 60L * 1000L
        private const val MIN_RETRY_COOLDOWN_MS = 10L * 60L * 1000L
        private const val MAX_CSV_BYTES = 512 * 1024

        /**
         * Парсит официальный `vehicle_dictionary.csv` ZTM Poznań в плоский `ShortArray(10_000)`
         * с поддержкой динамического порядка столбцов, BOM, разделителей `,` и `;`.
         */
        internal fun parseCsvToBitmaskTable(csvText: String): ParsedDictionary {
            val table = ShortArray(TABLE_SIZE)
            if (csvText.isBlank()) return ParsedDictionary(table, 0)

            var vehicleCol = -1
            var rampCol = -1
            var hfLfLeCol = -1
            var acCol = -1
            var bikeCol = -1
            var voiceCol = -1
            var ticketMachineCol = -1
            var driverSalesCol = -1
            var usbCol = -1
            var sep = ','
            var headerParsed = false
            var count = 0

            BufferedReader(StringReader(csvText)).use { reader ->
                var rawLine: String? = reader.readLine()
                while (rawLine != null) {
                    val line = rawLine.trimStart('\uFEFF').trim()
                    rawLine = reader.readLine()
                    if (line.isEmpty()) continue

                    if (!headerParsed) {
                        sep = if (';' in line && ',' !in line) ';' else ','
                        val headers = line.split(sep).map { it.trim().trim('"').lowercase() }
                        vehicleCol = headers.indexOfFirst { it == "vehicle" || it == "vehicle_id" || it == "nr_taborowy" }
                        if (vehicleCol < 0) {
                            // Неожиданный заголовок — не повреждаем существующий кэш
                            return ParsedDictionary(table, 0)
                        }
                        rampCol = headers.indexOf("ramp")
                        hfLfLeCol = headers.indexOf("hf_lf_le")
                        acCol = headers.indexOf("air_conditioner")
                        bikeCol = headers.indexOf("place_for_transp_bicycles")
                        voiceCol = headers.indexOf("voice_announcement_sys")
                        ticketMachineCol = headers.indexOf("ticket_machine")
                        driverSalesCol = headers.indexOf("ticket_sales_by_the_driver")
                        usbCol = headers.indexOf("usb_charger")
                        headerParsed = true
                        continue
                    }

                    val cols = line.split(sep)
                    val vehStr = cols.getOrNull(vehicleCol)?.trim()?.trim('"') ?: continue
                    val vehNum = vehStr.toIntOrNull() ?: continue
                    if (vehNum !in 0 until TABLE_SIZE) continue

                    fun intAt(idx: Int): Int =
                        if (idx >= 0) cols.getOrNull(idx)?.trim()?.trim('"')?.toIntOrNull() ?: 0 else 0

                    val mask = VehicleEquipmentMask.pack(
                        hfLfLe = intAt(hfLfLeCol),
                        ramp = intAt(rampCol) == 1,
                        airConditioner = intAt(acCol) == 1,
                        bicycleSpace = intAt(bikeCol) == 1,
                        ticketMachine = intAt(ticketMachineCol) == 1,
                        driverTicketSales = intAt(driverSalesCol) == 1,
                        usbCharger = intAt(usbCol) == 1,
                        voiceAnnouncement = intAt(voiceCol) == 1
                    )
                    if (table[vehNum] == VehicleEquipmentMask.UNKNOWN) {
                        count++
                    }
                    table[vehNum] = mask
                }
            }
            return ParsedDictionary(table, count)
        }
    }
}
