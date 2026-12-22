package pl.poznan.pyrtransit.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.gtfs.GtfsImporter
import pl.poznan.pyrtransit.data.gtfs.PrebuiltDbDownloader
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository

enum class OnboardingGtfsStage {
    WAITING,
    ALREADY_LOADED,
    CHECKING_GITHUB,
    DOWNLOADING_DIRECT,
    FALLBACK_DIRECT,
    BUILDING_GRAPH,
    READY_OFFLINE,
    CUSTOM
}

enum class OnboardingStep {
    MAP,
    GTFS,
    COMPLETED
}

data class OnboardingUiState(
    val initialCheckDone: Boolean = false,
    val mapDownloaded: Boolean = false,
    val installedPacks: Int = 0,
    val backgroundRequested: Boolean = false,
    val gtfsReady: Boolean = false,
    val gtfsSyncing: Boolean = false,
    val gtfsProgress: Float = 0f,
    val gtfsStageType: OnboardingGtfsStage = OnboardingGtfsStage.WAITING,
    val gtfsStageCustom: String = "",
    val gtfsRowsImported: Int = 0,
    val gtfsError: String? = null,
    val gtfsErrorIsDefault: Boolean = false
) {
    val offlineReady: Boolean get() = mapDownloaded && installedPacks == 2
    val showMapInstall: Boolean get() = initialCheckDone && !offlineReady && !backgroundRequested
    val canContinue: Boolean get() = gtfsReady && !gtfsSyncing && (offlineReady || backgroundRequested)

    // У трёх строк равный вес. Для двух OSM-пакетов учитываем завершённые файлы,
    // а не выдаём долю скачанного архива карты за прогресс всей установки.
    fun setupPercent(mapPercent: Int): Int {
        val schedule = if (gtfsReady && !gtfsSyncing) 100 else (gtfsProgress * 100).toInt().coerceIn(0, 99)
        val map = if (mapDownloaded) 100 else mapPercent.coerceIn(0, 99)
        return (schedule + map + installedPacks.coerceIn(0, 2) * 50) / 3
    }

    val currentStep: OnboardingStep
        get() = when {
            !gtfsReady || gtfsSyncing -> OnboardingStep.GTFS
            canContinue -> OnboardingStep.COMPLETED
            else -> OnboardingStep.MAP
        }
}

class OnboardingViewModel(
    private val mapDownloader: MapDownloader,
    private val prebuiltDbDownloader: PrebuiltDbDownloader,
    private val gtfsImporter: GtfsImporter,
    private val transitGraphRepository: TransitGraphRepository,
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private var gtfsJob: Job? = null

    init {
        viewModelScope.launch {
            mapDownloader.revision.collect {
                val map = suspendRunCatching { mapDownloader.isMapDownloaded() }.getOrDefault(false)
                val packs = mapDownloader.installedPackCount()
                _uiState.update { it.copy(initialCheckDone = true, mapDownloaded = map, installedPacks = packs) }
            }
        }
        checkInitialStatus()
    }

    private fun checkInitialStatus() {
        viewModelScope.launch {
            val status = transitGraphRepository.verifyLocalScheduleStatus()
            val loadedGraph = if (status.isReady) transitGraphRepository.ensureLoadedForToday() else null
            val dbHasData = status.isReady &&
                loadedGraph != null &&
                loadedGraph.stopCount > 0 &&
                transitGraphRepository.isReady.value
            if (!dbHasData) {
                preferencesRepository.clearScheduleSyncMetadata()
            }
            _uiState.update {
                it.copy(
                    gtfsReady = dbHasData,
                    gtfsProgress = if (dbHasData) 1f else 0f,
                    gtfsRowsImported = if (dbHasData) it.gtfsRowsImported else 0,
                    gtfsStageType = if (dbHasData) OnboardingGtfsStage.ALREADY_LOADED else OnboardingGtfsStage.WAITING
                )
            }
            if (!dbHasData) startGtfsSync()
        }
    }

    fun continueInBackground() {
        _uiState.update { it.copy(backgroundRequested = true) }
    }

    fun startGtfsSync(forceDownload: Boolean = false) {
        if (gtfsJob?.isActive == true) return
        gtfsJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    gtfsSyncing = true,
                    gtfsError = null,
                    gtfsErrorIsDefault = false,
                    gtfsProgress = 0.02f,
                    gtfsStageType = if (AppConfig.isPrebuiltScheduleConfigured()) {
                        OnboardingGtfsStage.CHECKING_GITHUB
                    } else {
                        OnboardingGtfsStage.DOWNLOADING_DIRECT
                    },
                    gtfsStageCustom = ""
                )
            }

            var prebuiltSucceeded = false
            var prebuiltError: String? = null
            val hadExistingData = transitGraphRepository.isReady.value && transitGraphRepository.hasDatabaseData()
            if (AppConfig.isPrebuiltScheduleConfigured()) {
                try {
                    prebuiltDbDownloader.syncFromGitHubReleases(forceDownload = forceDownload).collect { progress ->
                        _uiState.update {
                            it.copy(
                                gtfsProgress = progress.progress,
                                gtfsStageType = OnboardingGtfsStage.CUSTOM,
                                gtfsStageCustom = progress.stage,
                                gtfsRowsImported = progress.rowsImported
                            )
                        }
                        if (progress.isFinished) {
                            prebuiltSucceeded = true
                        }
                    }
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    prebuiltError = e.localizedMessage
                    if (!hadExistingData) {
                        _uiState.update {
                            it.copy(
                                gtfsStageType = OnboardingGtfsStage.FALLBACK_DIRECT,
                                gtfsStageCustom = ""
                            )
                        }
                    }
                }
            }

            if (prebuiltSucceeded) {
                finalizeGraphReload(preferPrebuiltCache = true)
                return@launch
            }

            // Если база с поездами уже есть, не перезаписываем её ZTM-only импортом при ошибке GitHub —
            // показываем ошибку пользователю, чтобы он мог повторить загрузку без потери электричек
            if (hadExistingData && AppConfig.isPrebuiltScheduleConfigured()) {
                _uiState.update {
                    it.copy(
                        gtfsSyncing = false,
                        gtfsReady = true,
                        gtfsProgress = 1f,
                        gtfsStageType = OnboardingGtfsStage.ALREADY_LOADED,
                        gtfsStageCustom = "",
                        gtfsError = prebuiltError,
                        gtfsErrorIsDefault = prebuiltError.isNullOrBlank()
                    )
                }
                return@launch
            }

            gtfsImporter.downloadAndImport()
                .catch { e ->
                    _uiState.update {
                        it.copy(
                            gtfsSyncing = false,
                            gtfsError = e.localizedMessage,
                            gtfsErrorIsDefault = e.localizedMessage.isNullOrBlank()
                        )
                    }
                }
                .collect { progress ->
                    _uiState.update {
                        it.copy(
                            gtfsProgress = progress.progress,
                            gtfsStageType = OnboardingGtfsStage.CUSTOM,
                            gtfsStageCustom = progress.stage,
                            gtfsRowsImported = progress.rowsImported
                        )
                    }
                    if (progress.isFinished) {
                        finalizeGraphReload(preferPrebuiltCache = false)
                    }
                }
        }
    }

    private suspend fun finalizeGraphReload(preferPrebuiltCache: Boolean = false) {
        _uiState.update {
            it.copy(
                gtfsStageType = OnboardingGtfsStage.BUILDING_GRAPH,
                gtfsStageCustom = ""
            )
        }
        val reloaded = transitGraphRepository.reloadForToday(preferDiskCache = preferPrebuiltCache)
        val isActuallyReady = reloaded != null &&
            reloaded.stopCount > 0 &&
            transitGraphRepository.isReady.value
        if (!isActuallyReady) {
            val detailError = transitGraphRepository.lastLoadError
            preferencesRepository.clearScheduleSyncMetadata()
            _uiState.update {
                it.copy(
                    gtfsSyncing = false,
                    gtfsReady = false,
                    gtfsProgress = 0f,
                    gtfsRowsImported = 0,
                    gtfsStageType = OnboardingGtfsStage.WAITING,
                    gtfsStageCustom = "",
                    gtfsError = detailError,
                    gtfsErrorIsDefault = detailError.isNullOrBlank()
                )
            }
            return
        }
        preferencesRepository.syncLocalSchedulePresenceIfNeeded(
            dbLastModifiedMs = transitGraphRepository.getDatabaseLastModifiedMs()
        )
        _uiState.update {
            it.copy(
                gtfsSyncing = false,
                gtfsReady = true,
                gtfsProgress = 1f,
                gtfsStageType = OnboardingGtfsStage.READY_OFFLINE,
                gtfsStageCustom = ""
            )
        }
    }

    suspend fun rememberSetupForNextLaunch() {
        preferencesRepository.setOnboardingCompleted(true)
    }
}
