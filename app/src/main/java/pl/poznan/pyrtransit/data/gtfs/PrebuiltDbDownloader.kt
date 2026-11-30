package pl.poznan.pyrtransit.data.gtfs

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.local.DatabaseHolder
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.domain.routing.RaptorBinaryStore
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

@Serializable
data class PrebuiltScheduleVersion(
    @SerialName("build_date") val buildDate: String,
    @SerialName("format_version") val formatVersion: Int = 1,
    @SerialName("base_epoch_day") val baseEpochDay: Int = 0,
    @SerialName("raptor_bin_filename") val raptorBinFilename: String? = null,
    @SerialName("raptor_bin_sha256") val raptorBinSha256: String? = null,
    @SerialName("raptor_bin_size_bytes") val raptorBinSizeBytes: Long = 0L,
    @SerialName("ui_meta_filename") val uiMetaFilename: String? = null,
    @SerialName("ui_meta_sha256") val uiMetaSha256: String? = null,
    @SerialName("ui_meta_size_bytes") val uiMetaSizeBytes: Long = 0L,
    @SerialName("stops_count") val stopsCount: Int = 0,
    @SerialName("trips_count") val tripsCount: Int = 0,
    @SerialName("rail_stops_count") val railStopsCount: Int = 0,
    @SerialName("rail_trips_count") val railTripsCount: Int = 0,
    @SerialName("feed_version") val feedVersion: String? = null
)

/**
 * Быстрое обновление расписания из GitHub Releases (гибридный режим `format_version >= 2`):
 * скачивает `raptor_engine.bin.gz` + `ui_meta.db.gz` во временные `.tmp`-файлы,
 * проверяет SHA-256, `PYRT` и `CRC32`, закрывает старый `MappedByteBuffer`
 * и атомарно подменяет файлы.
 */
class PrebuiltDbDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val databaseHolder: DatabaseHolder,
    private val preferencesRepository: PreferencesRepository,
    private val transitGraphRepository: TransitGraphRepository? = null
) {
    private val json = Json { ignoreUnknownKeys = true }

    init {
        cleanupLegacyFiles()
    }

    /**
     * Удаляет устаревшие файлы от legacy-схемы (`poznan_schedule.db*`, `raptor_graphs.bundle*`
     * и их `-wal`/`-shm`/`-journal` журналы) в `filesDir`, `databases` и `cacheDir`,
     * сохраняя актуальные `raptor_engine.bin`, `ui_meta.db`, `pedestrian_graph.bin`, `poznan_addresses.db` и `.pmtiles`.
     */
    fun cleanupLegacyFiles() {
        val binValid = databaseHolder.getRaptorBinFile().let { f ->
            f.exists() && RaptorBinaryStore.validateFile(f, verifyCrc = false).isValid
        }
        databaseHolder.cleanupTemporaryAndJunkFiles(hybridIsValid = binValid)
    }

    fun fetchRemoteVersion(
        url: String = AppConfig.SCHEDULE_VERSION_URL
    ): PrebuiltScheduleVersion? {
        if (!AppConfig.isPrebuiltScheduleConfigured()) return null
        val client = okHttpClient.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        for (attempt in 1..3) {
            try {
                client.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string()
                        if (!body.isNullOrBlank()) {
                            return json.decodeFromString<PrebuiltScheduleVersion>(body)
                        }
                    }
                }
            } catch (_: Exception) {
                // Повторная попытка перед отказом, чтобы не падать на прямой ZTM при кратком сбое сети
            }
            if (attempt < 3) {
                runCatching { Thread.sleep(attempt * 600L) }
            }
        }
        return null
    }

    fun syncFromGitHubReleases(
        forceDownload: Boolean = false
    ): Flow<GtfsImportProgress> = flow {
        emit(GtfsImportProgress("Проверка version.json на GitHub…", 0.05f))

        val remote = fetchRemoteVersion()
            ?: throw IOException("Не удалось получить version.json из GitHub Releases")

        val isHybrid = remote.formatVersion >= 2 &&
            !remote.raptorBinSha256.isNullOrBlank() &&
            !remote.uiMetaSha256.isNullOrBlank()

        if (!isHybrid) {
            throw IOException("Удалённый version.json не содержит метаданных гибридного графа (format_version >= 2)")
        }

        syncHybridSchedule(remote, forceDownload).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    private fun syncHybridSchedule(
        remote: PrebuiltScheduleVersion,
        forceDownload: Boolean
    ): Flow<GtfsImportProgress> = flow {
        val binFile = databaseHolder.getRaptorBinFile()
        val uiFile = databaseHolder.getUiMetaDbFile()
        val todayEpochDay = LocalDate.now(ZoneId.of("Europe/Warsaw")).toEpochDay()
        if (remote.baseEpochDay > 0 && todayEpochDay < remote.baseEpochDay.toLong()) {
            throw IOException(
                "Сборка расписания на GitHub не покрывает сегодняшнюю дату " +
                    "(baseEpochDay=${remote.baseEpochDay}, today=$todayEpochDay)"
            )
        }
        val localHash = preferencesRepository.getSyncMetadata().prebuiltDbSha256
        val remoteBinSha = remote.raptorBinSha256.orEmpty()
        val remoteUiSha = remote.uiMetaSha256.orEmpty()

        val localBinValid = transitGraphRepository?.hasDatabaseData()
            ?: (binFile.exists() &&
                uiFile.exists() &&
                uiFile.length() > 0L &&
                RaptorBinaryStore.validateFile(binFile, verifyCrc = true).isValid)

        if (!forceDownload && localBinValid && localHash != null && localHash.equals(remoteBinSha, ignoreCase = true)) {
            emit(
                GtfsImportProgress(
                    stage = "База расписания уже актуальна (${remote.buildDate.take(10)})",
                    progress = 1f,
                    rowsImported = remote.tripsCount,
                    isFinished = true
                )
            )
            return@flow
        }

        binFile.parentFile?.mkdirs()
        uiFile.parentFile?.mkdirs()
        val binTmp = File(binFile.parentFile, "${binFile.name}.tmp")
        val uiTmp = File(uiFile.parentFile, "${uiFile.name}.tmp")
        val baseDir = AppConfig.SCHEDULE_VERSION_URL.substringBeforeLast('/')
        val binUrl = remote.raptorBinFilename?.let { "$baseDir/$it" } ?: AppConfig.SCHEDULE_RAPTOR_BIN_GZ_URL
        val uiUrl = remote.uiMetaFilename?.let { "$baseDir/$it" } ?: AppConfig.SCHEDULE_UI_META_GZ_URL

        try {
            emit(GtfsImportProgress("Скачивание графа RAPTOR (CSR)…", 0.15f))
            downloadGunzipAndVerifySha256(
                url = binUrl,
                destTmp = binTmp,
                expectedSha256 = remoteBinSha,
                expectedSizeBytes = remote.raptorBinSizeBytes
            ) { ratio ->
                emit(
                    GtfsImportProgress(
                        stage = "Распаковка графа RAPTOR…",
                        progress = 0.15f + ratio * 0.50f,
                        rowsImported = remote.tripsCount
                    )
                )
            }

            val validation = RaptorBinaryStore.validateFile(binTmp, verifyCrc = true)
            if (!validation.isValid) {
                throw IOException("Ошибка валидации PYRT/CRC32: ${validation.error}")
            }

            emit(GtfsImportProgress("Скачивание метаданных UI (FTS5 + Polyline)…", 0.70f, rowsImported = remote.tripsCount))
            downloadGunzipAndVerifySha256(
                url = uiUrl,
                destTmp = uiTmp,
                expectedSha256 = remoteUiSha,
                expectedSizeBytes = remote.uiMetaSizeBytes
            ) { ratio ->
                emit(
                    GtfsImportProgress(
                        stage = "Распаковка ui_meta.db…",
                        progress = 0.70f + ratio * 0.20f,
                        rowsImported = remote.tripsCount
                    )
                )
            }

            emit(GtfsImportProgress("Атомарное обновление графа…", 0.94f, rowsImported = remote.tripsCount))
            // Проверяем целостность скачанного ui_meta.db до подмены рабочих файлов
            val uiOk = runCatching {
                android.database.sqlite.SQLiteDatabase.openDatabase(
                    uiTmp.absolutePath,
                    null,
                    android.database.sqlite.SQLiteDatabase.OPEN_READONLY
                ).use { db ->
                    val cnt = db.rawQuery("SELECT COUNT(*) FROM stops_ui", null).use { c ->
                        if (c.moveToFirst()) c.getInt(0) else 0
                    }
                    cnt == validation.numStops && cnt > 0
                }
            }.getOrDefault(false)
            if (!uiOk) {
                throw IOException("Несовместимая или повреждённая ui_meta.db (ожидалось остановок: ${validation.numStops})")
            }

            transitGraphRepository?.closeBinaryStoreForAtomicReplace()
            DatabaseHolder.atomicReplaceFile(binTmp, binFile)
            DatabaseHolder.atomicReplaceFile(uiTmp, uiFile)

            // Гарантированно удаляем старую Room-базу (~150 МБ) и legacy-кэши, НЕ трогая активные .tmp-файлы карты
            databaseHolder.cleanupTemporaryAndJunkFiles(hybridIsValid = true, includeTmpFiles = false)

            preferencesRepository.updatePrebuiltDbMetadata(
                sha256 = remoteBinSha,
                buildDate = remote.buildDate,
                feedVersion = remote.feedVersion
            )

            emit(
                GtfsImportProgress(
                    stage = "Готово: ${remote.stopsCount} остановок, ${remote.tripsCount} рейсов",
                    progress = 1f,
                    rowsImported = remote.tripsCount,
                    isFinished = true
                )
            )
        } catch (e: Exception) {
            if (binTmp.exists()) binTmp.delete()
            if (uiTmp.exists()) uiTmp.delete()
            throw e
        }
    }

    private suspend fun downloadGunzipAndVerifySha256(
        url: String,
        destTmp: File,
        expectedSha256: String,
        expectedSizeBytes: Long,
        onProgress: suspend (Float) -> Unit
    ) {
        val downloadClient = okHttpClient.newBuilder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder().url(url).build()
        var lastError: Exception? = null
        for (attempt in 1..2) {
            if (destTmp.exists()) destTmp.delete()
            try {
                downloadClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IOException("HTTP ${resp.code} при скачивании $url")
                    }
                    val body = resp.body ?: throw IOException("Пустой ответ $url")
                    val expectedBytes = expectedSizeBytes.coerceAtLeast(1L)
                    val digest = MessageDigest.getInstance("SHA-256")
                    var writtenBytes = 0L
                    var lastEmit = 0L
                    val buffer = ByteArray(128 * 1024)

                    destTmp.parentFile?.mkdirs()
                    GZIPInputStream(BufferedInputStream(body.byteStream(), 256 * 1024), 256 * 1024).use { gzis ->
                        FileOutputStream(destTmp).use { fos ->
                            DigestOutputStream(BufferedOutputStream(fos, 256 * 1024), digest).use { out ->
                                while (true) {
                                    val read = gzis.read(buffer)
                                    if (read == -1) break
                                    out.write(buffer, 0, read)
                                    writtenBytes += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit >= 120L) {
                                        lastEmit = now
                                        onProgress((writtenBytes.toFloat() / expectedBytes.toFloat()).coerceIn(0f, 1f))
                                    }
                                }
                                out.flush()
                                fos.fd.sync()
                            }
                        }
                    }

                    val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                    if (expectedSha256.isNotBlank() && !actualSha256.equals(expectedSha256, ignoreCase = true)) {
                        throw IOException("Несовпадение SHA-256 для ${destTmp.name}")
                    }
                }
                return
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Не удалось скачать $url")
    }
}
