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
import pl.poznan.pyrtransit.domain.routing.RaptorDataCache
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

@Serializable
data class PrebuiltScheduleVersion(
    @SerialName("build_date") val buildDate: String,
    @SerialName("sha256") val sha256: String,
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
 * Быстрое обновление расписания из GitHub Releases (результат ночного GitHub Actions):
 * 1. Скачивает крошечный `version.json` (~100 байт) и проверяет SHA-256.
 * 2. Если база обновилась — скачивает `poznan_schedule.db.gz`, на лету распаковывает
 *    через `GZIPInputStream`, сверяет контрольную сумму и атомарно подменяет локальную базу Room.
 */
class PrebuiltDbDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val databaseHolder: DatabaseHolder,
    private val preferencesRepository: PreferencesRepository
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

    /**
     * Проверяет `version.json` и, если вышла новая сборка, скачивает и подменяет базу за ~1 секунду.
     * Возвращает `Flow<GtfsImportProgress>` для единого отображения прогресса в UI.
     */
    fun syncFromGitHubReleases(
        forceDownload: Boolean = false
    ): Flow<GtfsImportProgress> = flow {
        emit(GtfsImportProgress("Проверка version.json на GitHub…", 0.05f))

        val remote = fetchRemoteVersion()
            ?: throw IOException("Не удалось получить version.json из GitHub Releases")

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
        val downloadClient = okHttpClient.newBuilder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder().url(AppConfig.SCHEDULE_DB_GZ_URL).build()
        try {
            var lastDownloadError: Exception? = null
            var downloadedOk = false
            for (attempt in 1..2) {
                if (tmpFile.exists()) tmpFile.delete()
                try {
                    downloadClient.newCall(request).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IOException("HTTP ${resp.code} при скачивании poznan_schedule.db.gz")
                        }
                        val body = resp.body ?: throw IOException("Пустой ответ poznan_schedule.db.gz")
                        val expectedBytes = remote.sizeBytes.coerceAtLeast(1L)

                        val digest = MessageDigest.getInstance("SHA-256")
                        var writtenBytes = 0L
                        var lastEmit = 0L
                        val buffer = ByteArray(128 * 1024)

                        GZIPInputStream(BufferedInputStream(body.byteStream(), 256 * 1024), 256 * 1024).use { gzis ->
                            DigestOutputStream(BufferedOutputStream(FileOutputStream(tmpFile), 256 * 1024), digest).use { out ->
                                while (true) {
                                    val read = gzis.read(buffer)
                                    if (read == -1) break
                                    out.write(buffer, 0, read)
                                    writtenBytes += read

                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit >= 120L) {
                                        lastEmit = now
                                        val ratio = (writtenBytes.toFloat() / expectedBytes.toFloat()).coerceIn(0f, 1f)
                                        emit(
                                            GtfsImportProgress(
                                                stage = "Распаковка готовой базы…",
                                                progress = 0.20f + ratio * 0.65f,
                                                rowsImported = remote.tripsCount
                                            )
                                        )
                                    }
                                }
                                out.flush()
                            }
                        }

                        val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                        if (remote.sha256.isNotBlank() && !actualSha256.equals(remote.sha256, ignoreCase = true)) {
                            throw IOException("Несовпадение SHA-256 базы расписаний")
                        }
                    }
                    downloadedOk = true
                    break
                } catch (e: Exception) {
                    lastDownloadError = e
                    if (attempt == 1) {
                        emit(GtfsImportProgress("Повторная попытка загрузки базы…", 0.18f))
                    }
                }
            }
            if (!downloadedOk) {
                throw lastDownloadError ?: IOException("Не удалось скачать poznan_schedule.db.gz")
            }

            emit(GtfsImportProgress("Подмена локальной базы SQLite…", 0.86f, rowsImported = remote.tripsCount))
            databaseHolder.replaceDatabaseFile(tmpFile)

            // Загружаем готовые бинарные графы RAPTOR на ближайшие 7 дней (~1.5–2.5 МБ),
            // чтобы телефон открывал расписание мгновенно (~80 мс) без долгой сборки из SQLite!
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
