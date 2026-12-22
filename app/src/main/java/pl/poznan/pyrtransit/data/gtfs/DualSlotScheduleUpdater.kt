package pl.poznan.pyrtransit.data.gtfs

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.core.logging.AppLog
import pl.poznan.pyrtransit.core.time.TransitTime
import pl.poznan.pyrtransit.data.common.AppJson
import pl.poznan.pyrtransit.data.common.Sha256Utils
import pl.poznan.pyrtransit.data.common.toLowerHexString
import pl.poznan.pyrtransit.data.local.DatabaseHolder
import pl.poznan.pyrtransit.data.local.ScheduleTransaction
import pl.poznan.pyrtransit.domain.routing.RaptorBinaryStore
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

@Serializable
data class GitHubReleaseAssetDto(
    @SerialName("name") val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    @SerialName("size") val size: Long = 0L
)

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("draft") val draft: Boolean = false,
    @SerialName("prerelease") val prerelease: Boolean = false,
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("assets") val assets: List<GitHubReleaseAssetDto> = emptyList()
)

data class DualSlotSyncResult(
    val primaryUpdated: Boolean,
    val rotatedCurrentToPrev: Boolean,
    val prevDownloadedOnColdStart: Boolean,
    val primaryCoversToday: Boolean,
    val primaryCoversYesterday: Boolean,
    val prevCoversToday: Boolean,
    val prevCoversYesterday: Boolean
) {
    val hasActiveTodayCoverage: Boolean
        get() = primaryCoversToday || prevCoversToday
}

/**
 * Чистое (не зависящее от Android Context) ядро бесшовного двухслотового обновления расписания
 * (`raptor_engine.bin` + `raptor_engine_prev.bin` и парных `ui_meta.db` + `ui_meta_prev.db`):
 *
 * 1. **Обычное обновление:** скачивает и валидирует новый выпуск в `raptor_engine.tmp`,
 *    перемещает текущий рабочий `raptor_engine.bin` в резервный слот `raptor_engine_prev.bin`,
 *    затем атомарно переводит `raptor_engine.tmp` → `raptor_engine.bin`.
 * 2. **Холодный старт:** если скачанный `raptor_engine.bin` начинается только с завтрашнего дня
 *    (`today` не покрыта) и `raptor_engine_prev.bin` отсутствует, автоматически запрашивает
 *    GitHub API (`releases?per_page=5`), находит предыдущий валидный выпуск расписания,
 *    скачивает его в `raptor_engine_prev.bin` и проверяет покрытие сегодняшней (или вчерашней ночной) даты.
 *    Если основной файл уже покрывает сегодня — второй архив на старте не скачивается.
 */
class DualSlotScheduleUpdater(
    private val okHttpClient: OkHttpClient,
    private val binFile: File,
    private val binPrevFile: File,
    private val uiFile: File,
    private val uiPrevFile: File,
    private val versionUrl: String = AppConfig.SCHEDULE_VERSION_URL,
    private val releasesApiUrl: String = AppConfig.SCHEDULE_RELEASES_API_URL,
    private val uiMetaValidator: (File, Int) -> Boolean,
    private val replaceWhileClosed: (() -> Unit) -> Unit = { install -> install() },
    private val dateProvider: () -> LocalDate = { LocalDate.now(WARSAW_ZONE) },
    private val timeSecProvider: () -> Int = { LocalTime.now(WARSAW_ZONE).toSecondOfDay() },
    private val prevVersionUrl: String? = derivePrevVersionUrl(versionUrl)
) {
    private val json = AppJson.default

    fun fetchRemoteVersion(url: String = versionUrl): PrebuiltScheduleVersion? {
        val client = okHttpClient.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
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
                // Повторная попытка при кратком сбое сети
            }
            if (attempt < 3) {
                runCatching { Thread.sleep(attempt * 300L) }
            }
        }
        return null
    }

    fun fetchGitHubReleases(url: String = releasesApiUrl): List<GitHubReleaseDto> {
        val client = okHttpClient.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()
        for (attempt in 1..2) {
            try {
                client.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string()
                        if (!body.isNullOrBlank()) {
                            return json.decodeFromString<List<GitHubReleaseDto>>(body)
                        }
                    }
                }
            } catch (_: Exception) {
                // Повторная попытка
            }
            if (attempt < 2) {
                runCatching { Thread.sleep(300L) }
            }
        }
        return emptyList()
    }

    suspend fun sync(
        remote: PrebuiltScheduleVersion,
        localSha256: String?,
        localBinValid: Boolean,
        localUiSha256: String? = null,
        forceDownload: Boolean = false,
        onProgress: suspend (GtfsImportProgress) -> Unit = {}
    ): DualSlotSyncResult {
        val today = dateProvider()
        val yesterday = today.minusDays(1)
        val todayEpochDay = today.toEpochDay()
        val nowTimeSec = timeSecProvider()
        val isNightWindow = RaptorBinaryStore.isNightWindowSec(nowTimeSec)

        if (remote.baseEpochDay > 0) {
            if (todayEpochDay > remote.baseEpochDay.toLong() + RaptorBinaryStore.VALIDITY_WINDOW_DAYS) {
                throw IOException(
                    "Сборка расписания на GitHub устарела " +
                        "(baseEpochDay=${remote.baseEpochDay}, today=$todayEpochDay)"
                )
            }
            if (remote.baseEpochDay.toLong() > todayEpochDay + RaptorBinaryStore.VALIDITY_WINDOW_DAYS) {
                throw IOException(
                    "Сборка расписания на GitHub начинается слишком далеко в будущем " +
                        "(baseEpochDay=${remote.baseEpochDay}, today=$todayEpochDay)"
                )
            }
        }

        val remoteBinSha = remote.raptorBinSha256.orEmpty()
        val remoteUiSha = remote.uiMetaSha256.orEmpty()
        val baseDir = versionUrl.substringBeforeLast('/')
        val binUrl = remote.raptorBinFilename?.let { "$baseDir/$it" } ?: AppConfig.SCHEDULE_RAPTOR_BIN_GZ_URL
        val uiUrl = remote.uiMetaFilename?.let { "$baseDir/$it" } ?: AppConfig.SCHEDULE_UI_META_GZ_URL

        val primaryAlreadyMatches = !forceDownload &&
            localBinValid &&
            binFile.exists() &&
            localSha256 != null &&
            localSha256.equals(remoteBinSha, ignoreCase = true) &&
            uiFile.isFile && remoteUiSha.isNotBlank() &&
            (localUiSha256 ?: computeFileSha256(uiFile)).equals(remoteUiSha, ignoreCase = true)

        var primaryUpdated = false
        var rotatedCurrentToPrev = false

        if (!primaryAlreadyMatches) {
            binFile.parentFile?.mkdirs()
            uiFile.parentFile?.mkdirs()
            val binTmp = File(binFile.parentFile, TEMP_RAPTOR_FILENAME)
            val uiTmp = File(uiFile.parentFile, "${uiFile.name}.tmp")

            try {
                onProgress(GtfsImportProgress("Скачивание графа RAPTOR (CSR)…", 0.15f))
                downloadGunzipAndVerifySha256(
                    url = binUrl,
                    destTmp = binTmp,
                    expectedSha256 = remoteBinSha,
                    expectedSizeBytes = remote.raptorBinSizeBytes
                ) { ratio ->
                    onProgress(
                        GtfsImportProgress(
                            stage = "Распаковка графа RAPTOR…",
                            progress = 0.15f + ratio * 0.45f,
                            rowsImported = remote.tripsCount
                        )
                    )
                }

                val validation = RaptorBinaryStore.validateFile(
                    file = binTmp,
                    verifyCrc = true,
                    todayEpochDay = todayEpochDay,
                    allowFutureStart = true
                )
                if (!validation.isValid || validation.numStops <= 0 || validation.numTrips <= 0) {
                    throw IOException("Ошибка валидации PYRT/CRC32: ${validation.error ?: "empty graph"}")
                }

                onProgress(
                    GtfsImportProgress(
                        stage = "Скачивание метаданных UI (FTS5 + Polyline)…",
                        progress = 0.64f,
                        rowsImported = remote.tripsCount
                    )
                )
                downloadGunzipAndVerifySha256(
                    url = uiUrl,
                    destTmp = uiTmp,
                    expectedSha256 = remoteUiSha,
                    expectedSizeBytes = remote.uiMetaSizeBytes
                ) { ratio ->
                    onProgress(
                        GtfsImportProgress(
                            stage = "Распаковка ui_meta.db…",
                            progress = 0.64f + ratio * 0.18f,
                            rowsImported = remote.tripsCount
                        )
                    )
                }

                if (!uiMetaValidator(uiTmp, validation.numStops)) {
                    throw IOException(
                        "Несовместимая или повреждённая ui_meta.db (ожидалось остановок: ${validation.numStops})"
                    )
                }

                onProgress(
                    GtfsImportProgress(
                        stage = "Атомарное обновление графа…",
                        progress = 0.86f,
                        rowsImported = remote.tripsCount
                    )
                )

                val shouldRotate = decideRotationToPrev(
                    binTmp = binTmp,
                    today = today,
                    todayEpochDay = todayEpochDay
                )

                replaceWhileClosed {
                    DatabaseHolder.rotateAndReplaceScheduleFiles(
                        binTmp = binTmp,
                        binFile = binFile,
                        binPrevFile = binPrevFile,
                        uiTmp = uiTmp,
                        uiFile = uiFile,
                        uiPrevFile = uiPrevFile,
                        rotateCurrentToPrev = shouldRotate
                    )
                }
                primaryUpdated = true
                rotatedCurrentToPrev = shouldRotate
            } catch (e: Exception) {
                if (binTmp.exists()) runCatching { binTmp.delete() }
                if (uiTmp.exists()) runCatching { uiTmp.delete() }
                throw e
            }
        }

        // Проверяем покрытие дат у актуального raptor_engine.bin (today и yesterday для ночного окна 00:00–04:00)
        val primarySummary = RaptorBinaryStore.inspectDateCoverage(
            file = binFile,
            todayEpochDay = todayEpochDay,
            allowFutureStart = true
        )
        val primaryCoversToday = primarySummary.isValid && primarySummary.hasServiceForDate(today)
        val primaryCoversYesterday = primarySummary.isValid && primarySummary.hasServiceForDate(yesterday)

        var prevSummary = RaptorBinaryStore.inspectDateCoverage(
            file = binPrevFile,
            todayEpochDay = todayEpochDay,
            allowFutureStart = false
        )
        var prevCoversToday = prevSummary.isValid && prevSummary.hasServiceForDate(today)
        var prevCoversYesterday = prevSummary.isValid && prevSummary.hasServiceForDate(yesterday)
        // Проверяем также наличие и валидность парной базы ui_meta_prev.db (либо точное совпадение числа остановок с ui_meta.db),
        // чтобы TransitGraphRepository не отбросил raptor_engine_prev.bin из-за отсутствующей/несовместимой ui_meta_prev.db.
        val prevUiValid = prevSummary.isValid && isPrevUiMetaCompatible(prevSummary.numStops)

        var prevDownloadedOnColdStart = false

        // Холодный старт / восстановление слота prev:
        // если актуальный raptor_engine.bin не покрывает сегодня (начинается с завтрашнего дня),
        // а резервный raptor_engine_prev.bin + ui_meta_prev.db отсутствует, невалиден или не покрывает сегодня —
        // автоматически подтягиваем `schedule-prev` с GitHub Releases (даже при повторном ручном нажатии «Обновить расписание»).
        val hasUsablePrevSlot = prevUiValid && (prevCoversToday || (isNightWindow && prevCoversYesterday))
        val needsColdStartPrev = !primaryCoversToday && !hasUsablePrevSlot

        if (needsColdStartPrev) {
            onProgress(
                GtfsImportProgress(
                    stage = "Поиск предыдущего выпуска расписания на сегодня…",
                    progress = 0.90f,
                    rowsImported = remote.tripsCount
                )
            )
            prevDownloadedOnColdStart = fetchAndInstallPreviousRelease(
                today = today,
                yesterday = yesterday,
                isNightWindow = isNightWindow,
                currentBinUrl = binUrl,
                currentBinSha = remoteBinSha,
                onProgress = onProgress,
                rowsImported = remote.tripsCount
            )
            if (prevDownloadedOnColdStart) {
                prevSummary = RaptorBinaryStore.inspectDateCoverage(
                    file = binPrevFile,
                    todayEpochDay = todayEpochDay,
                    allowFutureStart = false
                )
                prevCoversToday = prevSummary.isValid && prevSummary.hasServiceForDate(today)
                prevCoversYesterday = prevSummary.isValid && prevSummary.hasServiceForDate(yesterday)
            }
        }

        val hasUsableTodaySchedule = primaryCoversToday ||
            prevCoversToday ||
            (isNightWindow && (primaryCoversYesterday || prevCoversYesterday))

        if (!hasUsableTodaySchedule) {
            throw IOException(
                "Свежий выпуск расписания начинается в будущем (today=$today не покрыта), " +
                    "а подходящий предыдущий выпуск на GitHub не найден"
            )
        }

        val finalStage = if (!primaryUpdated && !prevDownloadedOnColdStart) {
            "База расписания уже актуальна (${remote.buildDate.take(10)})"
        } else {
            "Готово: ${remote.stopsCount} остановок, ${remote.tripsCount} рейсов"
        }
        onProgress(
            GtfsImportProgress(
                stage = finalStage,
                progress = 1f,
                rowsImported = remote.tripsCount,
                isFinished = true
            )
        )

        return DualSlotSyncResult(
            primaryUpdated = primaryUpdated,
            rotatedCurrentToPrev = rotatedCurrentToPrev,
            prevDownloadedOnColdStart = prevDownloadedOnColdStart,
            primaryCoversToday = primaryCoversToday,
            primaryCoversYesterday = primaryCoversYesterday,
            prevCoversToday = prevCoversToday,
            prevCoversYesterday = prevCoversYesterday
        )
    }

    /**
     * Решает, нужно ли переносить текущий `raptor_engine.bin` в резервный слот `raptor_engine_prev.bin`:
     * - Если текущего рабочего файла нет или он повреждён — ротация не нужна.
     * - Если новый файл побайтово идентичен текущему и `prev` уже есть — не затираем `prev` дубликатом.
     * - Если `prev` уже покрывает сегодня, а и текущий, и новый файлы начинаются завтра
     *   (повторное дневное обновление фида) — сохраняем существующий `prev`, чтобы не потерять сегодняшний день.
     */
    private fun decideRotationToPrev(
        binTmp: File,
        today: LocalDate,
        todayEpochDay: Long
    ): Boolean {
        if (!binFile.exists() || binFile.length() <= RaptorBinaryStore.HEADER_SIZE_BYTES) return false
        val currentVal = RaptorBinaryStore.validateFile(
            file = binFile,
            verifyCrc = false,
            todayEpochDay = todayEpochDay,
            allowFutureStart = true
        )
        if (!currentVal.isValid) return false

        // Не перезаписываем существующий prev копией того же файла при forceDownload
        if (binPrevFile.exists() && binFile.length() == binTmp.length()) {
            val curSha = runCatching { computeFileSha256(binFile) }.getOrNull()
            val tmpSha = runCatching { computeFileSha256(binTmp) }.getOrNull()
            if (curSha != null && curSha == tmpSha) {
                return false
            }
        }

        // Никогда не ротируем в `prev` текущий файл, который сам НЕ покрывает ни сегодня, ни вчера
        // (например, при повторном ручном обновлении будущего фида на телефоне без `prev` или с рабочим `prev`).
        val (currentCoversToday, currentCoversYesterday) = inspectFileCoverage(
            file = binFile,
            today = today,
            yesterday = today.minusDays(1),
            allowFutureStart = true
        )
        if (!currentCoversToday && !currentCoversYesterday) {
            return false
        }

        // Защита от потери сегодняшнего дня при повторном обновлении в тот же день,
        // когда старый current не покрывает сегодня, новый tmp тоже начинается с завтра, а prev уже покрывает сегодня
        if (!currentCoversToday) {
            val tmpCoversToday = inspectFileCoverage(binTmp, today, today.minusDays(1), allowFutureStart = true).first
            val prevCoversToday = inspectFileCoverage(binPrevFile, today, today.minusDays(1), allowFutureStart = false).first
            if (!tmpCoversToday && prevCoversToday) {
                return false
            }
        }

        return true
    }

    private fun isPrevUiMetaCompatible(expectedPrevStops: Int): Boolean {
        if (expectedPrevStops <= 0) return false
        if (uiPrevFile.exists() && uiPrevFile.length() > 0L) {
            return uiMetaValidator(uiPrevFile, expectedPrevStops)
        }
        return false
    }

    private suspend fun tryDownloadAndInstallPrevCandidate(
        tagLabel: String,
        raptorUrl: String,
        uiUrl: String?,
        candidateVersion: PrebuiltScheduleVersion?,
        expectedRaptorSize: Long,
        expectedUiSize: Long,
        today: LocalDate,
        yesterday: LocalDate,
        isNightWindow: Boolean,
        currentBinUrl: String,
        currentBinSha: String,
        onProgress: suspend (GtfsImportProgress) -> Unit,
        rowsImported: Int
    ): Boolean {
        if (raptorUrl.isBlank() || raptorUrl == currentBinUrl) return false
        val todayEpochDay = today.toEpochDay()
        if (candidateVersion != null) {
            if (candidateVersion.formatVersion < 2) return false
            val candSha = candidateVersion.raptorBinSha256
            if (!candSha.isNullOrBlank() && currentBinSha.isNotBlank() &&
                candSha.equals(currentBinSha, ignoreCase = true)
            ) {
                return false
            }
            if (candidateVersion.baseEpochDay > 0) {
                if (todayEpochDay < candidateVersion.baseEpochDay.toLong()) return false
                if (todayEpochDay > candidateVersion.baseEpochDay.toLong() + RaptorBinaryStore.VALIDITY_WINDOW_DAYS) {
                    return false
                }
            }
        }

        val prevBinTmp = File(binPrevFile.parentFile, TEMP_RAPTOR_PREV_FILENAME)
        val prevUiTmp = File(uiPrevFile.parentFile, "${uiPrevFile.name}.tmp")
        try {
            if (prevBinTmp.exists()) prevBinTmp.delete()
            if (prevUiTmp.exists()) prevUiTmp.delete()

            onProgress(
                GtfsImportProgress(
                    stage = "Скачивание предыдущего расписания ($tagLabel)…",
                    progress = 0.92f,
                    rowsImported = rowsImported
                )
            )
            downloadGunzipAndVerifySha256(
                url = raptorUrl,
                destTmp = prevBinTmp,
                expectedSha256 = candidateVersion?.raptorBinSha256.orEmpty(),
                expectedSizeBytes = candidateVersion?.raptorBinSizeBytes ?: expectedRaptorSize
            ) { ratio ->
                onProgress(
                    GtfsImportProgress(
                        stage = "Распаковка резервного расписания…",
                        progress = 0.92f + ratio * 0.05f,
                        rowsImported = rowsImported
                    )
                )
            }

            val prevValidation = RaptorBinaryStore.validateFile(
                file = prevBinTmp,
                verifyCrc = true,
                todayEpochDay = todayEpochDay,
                allowFutureStart = false
            )
            if (!prevValidation.isValid || prevValidation.numStops <= 0 || prevValidation.numTrips <= 0) {
                prevBinTmp.delete()
                return false
            }

            // Сверяем фактическое не-ж/д покрытие дат: предыдущий выпуск должен покрывать сегодня
            // (или вчерашнюю дату для ночных prev_-рейсов в окне 00:00–04:00)
            val (coversToday, coversYesterday) = inspectFileCoverage(
                file = prevBinTmp,
                today = today,
                yesterday = yesterday,
                allowFutureStart = false
            )
            if (!coversToday && !(isNightWindow && coversYesterday)) {
                prevBinTmp.delete()
                return false
            }

            var hasValidUiTmp = false
            if (!uiUrl.isNullOrBlank()) {
                downloadGunzipAndVerifySha256(
                    url = uiUrl,
                    destTmp = prevUiTmp,
                    expectedSha256 = candidateVersion?.uiMetaSha256.orEmpty(),
                    expectedSizeBytes = candidateVersion?.uiMetaSizeBytes ?: expectedUiSize
                ) { }
                if (uiMetaValidator(prevUiTmp, prevValidation.numStops)) {
                    hasValidUiTmp = true
                } else {
                    prevUiTmp.delete()
                    prevBinTmp.delete()
                    return false
                }
            }

            replaceWhileClosed {
                ScheduleTransaction(binPrevFile, uiPrevFile).commit {
                    DatabaseHolder.atomicReplaceFile(prevBinTmp, binPrevFile)
                    if (hasValidUiTmp) {
                        DatabaseHolder.cleanupSqliteJournals(uiPrevFile)
                        DatabaseHolder.atomicReplaceFile(prevUiTmp, uiPrevFile)
                    }
                }
            }
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            AppLog.w(TAG, "Не удалось установить резервный слот расписания", error)
            if (prevBinTmp.exists()) runCatching { prevBinTmp.delete() }
            if (prevUiTmp.exists()) runCatching { prevUiTmp.delete() }
            return false
        }
    }

    private suspend fun fetchAndInstallPreviousRelease(
        today: LocalDate,
        yesterday: LocalDate,
        isNightWindow: Boolean,
        currentBinUrl: String,
        currentBinSha: String,
        onProgress: suspend (GtfsImportProgress) -> Unit,
        rowsImported: Int
    ): Boolean {
        // 1. Быстрый прямой путь через фиксированный релиз `schedule-prev`
        //    (не зависит от лимитов 60 req/h GitHub REST API и от `per_page` при наличии APK-релизов).
        val directPrevVerUrl = prevVersionUrl?.takeIf { it.isNotBlank() && it != versionUrl }
        if (directPrevVerUrl != null) {
            val directVersion = fetchRemoteVersion(directPrevVerUrl)
            if (directVersion != null) {
                val prevBaseDir = directPrevVerUrl.substringBeforeLast('/')
                val prevBinUrl = directVersion.raptorBinFilename?.let { "$prevBaseDir/$it" }
                    ?: "$prevBaseDir/$RAPTOR_ASSET_NAME"
                val prevUiUrl = directVersion.uiMetaFilename?.let { "$prevBaseDir/$it" }
                    ?: "$prevBaseDir/$UI_META_ASSET_NAME"
                val installedDirect = tryDownloadAndInstallPrevCandidate(
                    tagLabel = PREV_RELEASE_TAG,
                    raptorUrl = prevBinUrl,
                    uiUrl = prevUiUrl,
                    candidateVersion = directVersion,
                    expectedRaptorSize = directVersion.raptorBinSizeBytes,
                    expectedUiSize = directVersion.uiMetaSizeBytes,
                    today = today,
                    yesterday = yesterday,
                    isNightWindow = isNightWindow,
                    currentBinUrl = currentBinUrl,
                    currentBinSha = currentBinSha,
                    onProgress = onProgress,
                    rowsImported = rowsImported
                )
                if (installedDirect) return true
            }
        }

        // 2. Резервный путь: поиск среди последних релизов через GitHub API (с приоритетом schedule-prev)
        val releases = fetchGitHubReleases(releasesApiUrl)
        if (releases.isEmpty()) return false

        val scheduleReleases = releases
            .filter { rel ->
                !rel.draft && rel.assets.any { it.name.equals(RAPTOR_ASSET_NAME, ignoreCase = true) }
            }
            .sortedBy { rel ->
                if (rel.tagName.equals(PREV_RELEASE_TAG, ignoreCase = true)) 0 else 1
            }

        for (release in scheduleReleases) {
            val raptorAsset = release.assets.firstOrNull {
                it.name.equals(RAPTOR_ASSET_NAME, ignoreCase = true)
            } ?: continue
            if (raptorAsset.browserDownloadUrl.isBlank()) continue
            if (raptorAsset.browserDownloadUrl == currentBinUrl) continue

            val uiAsset = release.assets.firstOrNull {
                it.name.equals(UI_META_ASSET_NAME, ignoreCase = true)
            }
            val versionAsset = release.assets.firstOrNull {
                it.name.equals(VERSION_ASSET_NAME, ignoreCase = true)
            }

            val candidateVersion = versionAsset?.browserDownloadUrl
                ?.takeIf { it.isNotBlank() }
                ?.let { fetchRemoteVersion(it) }

            val installed = tryDownloadAndInstallPrevCandidate(
                tagLabel = release.tagName,
                raptorUrl = raptorAsset.browserDownloadUrl,
                uiUrl = uiAsset?.browserDownloadUrl?.takeIf { it.isNotBlank() },
                candidateVersion = candidateVersion,
                expectedRaptorSize = raptorAsset.size,
                expectedUiSize = uiAsset?.size ?: 0L,
                today = today,
                yesterday = yesterday,
                isNightWindow = isNightWindow,
                currentBinUrl = currentBinUrl,
                currentBinSha = currentBinSha,
                onProgress = onProgress,
                rowsImported = rowsImported
            )
            if (installed) return true
        }
        return false
    }

    private fun inspectFileCoverage(
        file: File,
        today: LocalDate,
        yesterday: LocalDate,
        allowFutureStart: Boolean
    ): Pair<Boolean, Boolean> {
        if (!file.exists() || file.length() <= RaptorBinaryStore.HEADER_SIZE_BYTES) {
            return false to false
        }
        val summary = RaptorBinaryStore.inspectDateCoverage(
            file = file,
            todayEpochDay = today.toEpochDay(),
            allowFutureStart = allowFutureStart
        )
        if (!summary.isValid) return false to false
        return summary.hasServiceForDate(today) to summary.hasServiceForDate(yesterday)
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
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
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

                    val actualSha256 = digest.digest().toLowerHexString()
                    if (expectedSha256.isNotBlank() && !actualSha256.equals(expectedSha256, ignoreCase = true)) {
                        throw IOException("Несовпадение SHA-256 для ${destTmp.name}")
                    }
                }
                return
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                lastError = error
            }
        }
        throw lastError ?: IOException("Не удалось скачать $url")
    }

    private fun computeFileSha256(file: File): String = Sha256Utils.computeFileSha256Hex(file)

    companion object {
        private const val TAG = "DualSlotScheduleUpdater"
        private val WARSAW_ZONE: ZoneId = TransitTime.WARSAW_ZONE
        private const val USER_AGENT = AppConfig.APP_USER_AGENT
        const val PREV_RELEASE_TAG = "schedule-prev"
        const val TEMP_RAPTOR_FILENAME = "raptor_engine.tmp"
        const val TEMP_RAPTOR_PREV_FILENAME = "raptor_engine_prev.tmp"
        const val RAPTOR_ASSET_NAME = "raptor_engine.bin.gz"
        const val UI_META_ASSET_NAME = "ui_meta.db.gz"
        const val VERSION_ASSET_NAME = "version.json"

        fun derivePrevVersionUrl(versionUrl: String): String? {
            if (versionUrl.contains("/schedule-latest/")) {
                return versionUrl.replace("/schedule-latest/", "/$PREV_RELEASE_TAG/")
            }
            return null
        }
    }
}
