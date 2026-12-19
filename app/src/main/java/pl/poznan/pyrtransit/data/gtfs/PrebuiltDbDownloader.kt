package pl.poznan.pyrtransit.data.gtfs

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.local.DatabaseHolder
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.domain.routing.RaptorBinaryStore
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import java.io.File
import java.io.IOException

@Serializable
data class RailSource(
    val url: String? = null,
    @SerialName("retrieved_at") val retrievedAt: String? = null,
    @SerialName("feed_version") val feedVersion: String? = null,
    val publisher: String? = null
)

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
    @SerialName("feed_version") val feedVersion: String? = null,
    @SerialName("rail_source") val railSource: RailSource? = null
)

/**
 * Быстрое двухслотовое обновление расписания из GitHub Releases (`format_version >= 2`):
 * - Скачивает и валидирует `raptor_engine.bin.gz` + `ui_meta.db.gz` во временные `.tmp`-файлы.
 * - Закрывает старые `MappedByteBuffer`, ротирует текущий `raptor_engine.bin` → `raptor_engine_prev.bin`
 *   (и `ui_meta.db` → `ui_meta_prev.db`), затем переводит `.tmp` в рабочий слот.
 * - При холодном старте, если свежий выпуск начинается только с завтрашнего дня, автоматически
 *   подкачивает предыдущий релиз из GitHub API (`releases?per_page=5`) в резервный слот `prev`.
 */
class PrebuiltDbDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val databaseHolder: DatabaseHolder,
    private val preferencesRepository: PreferencesRepository,
    private val transitGraphRepository: TransitGraphRepository? = null
) {
    private val updater = DualSlotScheduleUpdater(
        okHttpClient = okHttpClient,
        binFile = databaseHolder.getRaptorBinFile(),
        binPrevFile = databaseHolder.getRaptorPrevBinFile(),
        uiFile = databaseHolder.getUiMetaDbFile(),
        uiPrevFile = databaseHolder.getUiMetaPrevDbFile(),
        versionUrl = AppConfig.SCHEDULE_VERSION_URL,
        releasesApiUrl = AppConfig.SCHEDULE_RELEASES_API_URL,
        uiMetaValidator = ::validateUiMetaSqlite,
        replaceWhileClosed = { install ->
            // The repository uses this monitor when opening either slot.
            synchronized(transitGraphRepository ?: databaseHolder) {
                transitGraphRepository?.closeBinaryStoreForAtomicReplace()
                install()
            }
        },
        prevVersionUrl = AppConfig.SCHEDULE_PREV_VERSION_URL
    )

    init {
        cleanupLegacyFiles()
    }

    /**
     * Удаляет устаревшие файлы от legacy-схемы (`poznan_schedule.db*`, `raptor_graphs.bundle*`
     * и их `-wal`/`-shm`/`-journal` журналы) в `filesDir`, `databases` и `cacheDir`,
     * сохраняя актуальные `raptor_engine.bin`, `raptor_engine_prev.bin`, `ui_meta.db`, `ui_meta_prev.db`,
     * `pedestrian_graph.bin`, `poznan_addresses.db` и `.pmtiles`.
     */
    fun cleanupLegacyFiles() {
        val binValid = databaseHolder.getRaptorBinFile().let { f ->
            f.exists() && RaptorBinaryStore.validateFile(f, verifyCrc = false, allowFutureStart = true).isValid
        } || databaseHolder.getRaptorPrevBinFile().let { f ->
            f.exists() && RaptorBinaryStore.validateFile(f, verifyCrc = false, allowFutureStart = false).isValid
        }
        databaseHolder.cleanupTemporaryAndJunkFiles(hybridIsValid = binValid)
    }

    fun fetchRemoteVersion(
        url: String = AppConfig.SCHEDULE_VERSION_URL
    ): PrebuiltScheduleVersion? {
        if (!AppConfig.isPrebuiltScheduleConfigured()) return null
        return updater.fetchRemoteVersion(url)
    }

    fun syncFromGitHubReleases(
        forceDownload: Boolean = false
    ): Flow<GtfsImportProgress> = flow {
        sync(forceDownload) { emit(it) }
    }.flowOn(Dispatchers.IO)

    suspend fun syncInBackground(): DualSlotSyncResult =
        kotlinx.coroutines.withContext(Dispatchers.IO) { sync(false) {} }

    private suspend fun sync(
        forceDownload: Boolean,
        onProgress: suspend (GtfsImportProgress) -> Unit
    ): DualSlotSyncResult = databaseHolder.scheduleWriteMutex.withLock {
        onProgress(GtfsImportProgress("Проверка version.json на GitHub…", 0.05f))

        val remote = fetchRemoteVersion()
            ?: throw IOException("Не удалось получить version.json из GitHub Releases")

        val isHybrid = remote.formatVersion >= 2 &&
            !remote.raptorBinSha256.isNullOrBlank() &&
            !remote.uiMetaSha256.isNullOrBlank()

        if (!isHybrid) {
            throw IOException("Удалённый version.json не содержит метаданных гибридного графа (format_version >= 2)")
        }

        val binFile = databaseHolder.getRaptorBinFile()
        val uiFile = databaseHolder.getUiMetaDbFile()
        val metadata = preferencesRepository.getSyncMetadata()
        val localBinValid = binFile.exists() &&
            uiFile.exists() &&
            uiFile.length() > 0L &&
            RaptorBinaryStore.validateFile(binFile, verifyCrc = true, allowFutureStart = true).isValid

        val result = updater.sync(
            remote = remote,
            localSha256 = metadata.prebuiltDbSha256,
            localUiSha256 = metadata.prebuiltUiSha256,
            localBinValid = localBinValid,
            forceDownload = forceDownload,
            onProgress = onProgress
        )

        if (result.primaryUpdated || result.prevDownloadedOnColdStart) {
            // Гарантированно удаляем старую Room-базу (~150 МБ) и legacy-кэши, НЕ трогая активные .tmp-файлы карты
            databaseHolder.cleanupTemporaryAndJunkFiles(hybridIsValid = true, includeTmpFiles = false)
        }
        // Older installations have only the graph hash. sync() checked the UI file on disk.
        if (result.primaryUpdated || result.prevDownloadedOnColdStart || metadata.prebuiltUiSha256 == null) {
            preferencesRepository.updatePrebuiltDbMetadata(
                uiSha256 = remote.uiMetaSha256.orEmpty(),
                sha256 = remote.raptorBinSha256.orEmpty(),
                buildDate = remote.buildDate,
                railSourceJson = remote.railSource?.let {
                    kotlinx.serialization.json.Json.encodeToString(RailSource.serializer(), it)
                },
                feedVersion = remote.feedVersion
            )
        }
        result
    }

    private fun validateUiMetaSqlite(uiFile: File, expectedStopsCount: Int): Boolean {
        return runCatching {
            android.database.sqlite.SQLiteDatabase.openDatabase(
                uiFile.absolutePath,
                null,
                android.database.sqlite.SQLiteDatabase.OPEN_READONLY
            ).use { db ->
                val cnt = db.rawQuery("SELECT COUNT(*) FROM stops_ui", null).use { c ->
                    if (c.moveToFirst()) c.getInt(0) else 0
                }
                cnt == expectedStopsCount && cnt > 0
            }
        }.getOrDefault(false)
    }
}
