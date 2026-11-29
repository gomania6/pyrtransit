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
import pl.poznan.pyrtransit.data.local.GtfsDatabase
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.domain.routing.RaptorBinaryStore
import pl.poznan.pyrtransit.domain.routing.RaptorDataCache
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
    @SerialName("sha256") val sha256: String = "",
    @SerialName("db_filename") val dbFilename: String = "poznan_schedule.db.gz",
    @SerialName("size_bytes") val sizeBytes: Long = 0L,
    @SerialName("compressed_size_bytes") val compressedSizeBytes: Long = 0L,
    @SerialName("stops_count") val stopsCount: Int = 0,
    @SerialName("trips_count") val tripsCount: Int = 0,
    @SerialName("rail_stops_count") val railStopsCount: Int = 0,
    @SerialName("rail_trips_count") val railTripsCount: Int = 0,
    @SerialName("room_version") val roomVersion: Int = 1,
    @SerialName("feed_version") val feedVersion: String? = null,
    @SerialName("raptor_bundle_filename") val raptorBundleFilename: String? = null,
    @SerialName("raptor_bundle_size_bytes") val raptorBundleSizeBytes: Long = 0L
)

/**
 * Быстрое обновление расписания из GitHub Releases:
 * - Гибридный режим (`format_version >= 2`): скачивает `raptor_engine.bin.gz` + `ui_meta.db.gz`
 *   во временные `.tmp`-файлы, проверяет SHA-256, `PYRT` и `CRC32`, закрывает старый `MappedByteBuffer`
 *   и атомарно подменяет файлы.
 * - Legacy fallback (`format_version == 1`): скачивает `poznan_schedule.db.gz`.
 */
class PrebuiltDbDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val databaseHolder: DatabaseHolder,
    private val preferencesRepository: PreferencesRepository,
    private val transitGraphRepository: TransitGraphRepository? = null,
    private val unusedPlaceholder: Any? = null
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun fetchRemoteVersion(
        url: String = AppConfig.SCHEDULE_VERSION_URL
    ): PrebuiltScheduleVersion? {
        if (!AppConfig.isPrebuiltScheduleConfigured()) return null
        val request = Request.Builder().url(url).build()
        return try {
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                json.decodeFromString<PrebuiltScheduleVersion>(body)
            }
        } catch (_: Exception) {
            null
        }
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

        if (isHybrid) {
            syncHybridSchedule(remote, forceDownload).collect { emit(it) }
            return@flow
        }

        // Legacy SQLite v1 fallback
        if (remote.roomVersion > GtfsDatabase.SCHEMA_VERSION) {
            throw IOException(
                "База расписания на сервере (v${remote.roomVersion}) требует обновления приложения (поддерживается v${GtfsDatabase.SCHEMA_VERSION})"
            )
        }

        val localHash = preferencesRepository.getSyncMetadata().prebuiltDbSha256
        val dbHasData = databaseHolder.dao.getStopCount() > 0
        val localHasRail = databaseHolder.dao.getRailTripCount() > 0 && databaseHolder.dao.getRailRouteCount() > 0
        val needsRailRepair = remote.railTripsCount > 0 && !localHasRail

        if (!forceDownload && dbHasData && !needsRailRepair && localHash != null && localHash.equals(remote.sha256, ignoreCase = true)) {
            emit(GtfsImportProgress("База расписания уже актуальна (${remote.buildDate.take(10)})", 1f, isFinished = true))
            return@flow
        }

        emit(GtfsImportProgress("Скачивание готовой базы poznan_schedule.db.gz…", 0.20f))

        val tmpFile = File(context.cacheDir, "poznan_schedule_download.db.tmp")
        try {
            downloadGunzipAndVerifySha256(
                url = AppConfig.SCHEDULE_DB_GZ_URL,
                destTmp = tmpFile,
                expectedSha256 = remote.sha256,
                expectedSizeBytes = remote.sizeBytes
            ) { ratio ->
                emit(
                    GtfsImportProgress(
                        stage = "Распаковка готовой базы…",
                        progress = 0.20f + ratio * 0.65f,
                        rowsImported = remote.tripsCount
                    )
                )
            }

            emit(GtfsImportProgress("Подмена локальной базы SQLite…", 0.86f, rowsImported = remote.tripsCount))
            databaseHolder.replaceDatabaseFile(tmpFile)

            val bundleName = remote.raptorBundleFilename
            val prebuiltGraphsInstalled = if (!bundleName.isNullOrBlank()) {
                emit(GtfsImportProgress("Загрузка предсобранного графа RAPTOR…", 0.92f, rowsImported = remote.tripsCount))
                downloadAndInstallRaptorBundle(bundleName)
            } else {
                0
            }

            preferencesRepository.updatePrebuiltDbMetadata(
                sha256 = remote.sha256,
                buildDate = remote.buildDate,
                feedVersion = remote.feedVersion
            )
            val readyMsg = if (prebuiltGraphsInstalled > 0) {
                "Готовая база и кэш на $prebuiltGraphsInstalled дн. загружены (${remote.stopsCount} остановок)"
            } else {
                "Готовая база обновлена (${remote.stopsCount} остановок)"
            }
            emit(
                GtfsImportProgress(
                    stage = readyMsg,
                    progress = 1f,
                    rowsImported = remote.tripsCount,
                    isFinished = true
                )
            )
        } catch (e: Exception) {
            if (tmpFile.exists()) tmpFile.delete()
            throw e
        }
    }.flowOn(Dispatchers.IO)

    private fun syncHybridSchedule(
        remote: PrebuiltScheduleVersion,
        forceDownload: Boolean
    ): Flow<GtfsImportProgress> = flow {
        val binFile = databaseHolder.getRaptorBinFile()
        val uiFile = databaseHolder.getUiMetaDbFile()
        val localHash = preferencesRepository.getSyncMetadata().prebuiltDbSha256
        val remoteBinSha = remote.raptorBinSha256.orEmpty()
        val remoteUiSha = remote.uiMetaSha256.orEmpty()

        val localBinValid = binFile.exists() &&
            uiFile.exists() &&
            uiFile.length() > 0L &&
            RaptorBinaryStore.validateFile(binFile, verifyCrc = false).isValid

        if (!forceDownload && localBinValid && localHash != null && localHash.equals(remoteBinSha, ignoreCase = true)) {
            emit(GtfsImportProgress("База расписания уже актуальна (${remote.buildDate.take(10)})", 1f, isFinished = true))
            return@flow
        }

        val binTmp = File(context.filesDir, "${AppConfig.LOCAL_RAPTOR_BIN_FILENAME}.tmp")
        val uiTmp = File(context.filesDir, "${AppConfig.LOCAL_UI_META_FILENAME}.tmp")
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
            transitGraphRepository?.closeBinaryStoreForAtomicReplace()
            atomicReplace(binTmp, binFile)
            atomicReplace(uiTmp, uiFile)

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

                    GZIPInputStream(BufferedInputStream(body.byteStream(), 256 * 1024), 256 * 1024).use { gzis ->
                        DigestOutputStream(BufferedOutputStream(FileOutputStream(destTmp), 256 * 1024), digest).use { out ->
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

    private fun atomicReplace(tmp: File, target: File) {
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun downloadAndInstallRaptorBundle(bundleFilename: String): Int = runCatching {
        val baseDir = AppConfig.SCHEDULE_DB_GZ_URL.substringBeforeLast('/')
        val bundleUrl = if (bundleFilename.startsWith("http://") || bundleFilename.startsWith("https://")) {
            bundleFilename
        } else {
            "$baseDir/$bundleFilename"
        }
        val req = Request.Builder().url(bundleUrl).build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching 0
            val stream = resp.body?.byteStream() ?: return@runCatching 0
            val fingerprint = databaseHolder.getDatabaseFingerprint()
            RaptorDataCache.installPrebuiltBundle(
                gzipStream = stream,
                cacheDir = context.cacheDir,
                dbFingerprint = fingerprint
            )
        }
    }.getOrDefault(0)
}
