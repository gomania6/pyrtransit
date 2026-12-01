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
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.gtfs.GtfsImporter
import pl.poznan.pyrtransit.data.gtfs.PrebuiltDbDownloader
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.location.AddressSearchProvider
import pl.poznan.pyrtransit.data.location.OfflineAddressDatabase
import pl.poznan.pyrtransit.data.location.PedestrianRouter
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
    val mapDownloaded: Boolean = false,
    val mapDownloading: Boolean = false,
    val mapSkipped: Boolean = false,
    val mapPercent: Int = 0,
    val mapDownloadedMb: Double = 0.0,
    val mapTotalMb: Double = 0.0,
    val mapError: String? = null,
    val mapErrorIsDefault: Boolean = false,

    val gtfsReady: Boolean = false,
    val gtfsSyncing: Boolean = false,
    val gtfsProgress: Float = 0f,
    val gtfsStageType: OnboardingGtfsStage = OnboardingGtfsStage.WAITING,
    val gtfsStageCustom: String = "",
    val gtfsRowsImported: Int = 0,
    val gtfsError: String? = null,
    val gtfsErrorIsDefault: Boolean = false
) {
    val mapReadyOrSkipped: Boolean
        get() = mapDownloaded || mapSkipped

    val currentStep: OnboardingStep
        get() = when {
            mapDownloading -> OnboardingStep.MAP
            gtfsSyncing -> OnboardingStep.GTFS
            mapReadyOrSkipped && gtfsReady -> OnboardingStep.COMPLETED
            mapReadyOrSkipped -> OnboardingStep.GTFS
            else -> OnboardingStep.MAP
        }

    val overallProgress: Float
        get() = when (currentStep) {
            OnboardingStep.COMPLETED -> 1f
            OnboardingStep.GTFS -> (0.60f + gtfsProgress.coerceIn(0f, 1f) * 0.40f).coerceIn(0.60f, 1f)
            OnboardingStep.MAP -> ((mapPercent.coerceIn(0, 100) / 100f) * 0.60f).coerceIn(0f, 0.60f)
        }

    val canContinue: Boolean
        get() = gtfsReady && mapReadyOrSkipped
}

class OnboardingViewModel(
    private val mapDownloader: MapDownloader,
    private val prebuiltDbDownloader: PrebuiltDbDownloader,
    private val gtfsImporter: GtfsImporter,
    private val transitGraphRepository: TransitGraphRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pedestrianRouter: PedestrianRouter,
    private val offlineAddressDatabase: OfflineAddressDatabase,
    private val addressSearchProvider: AddressSearchProvider
) : ViewModel() {

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private var mapJob: Job? = null
    private var gtfsJob: Job? = null

    init {
        checkInitialStatus()
    }

    private fun checkInitialStatus() {
        viewModelScope.launch {
            val mapExists = mapDownloader.isMapDownloaded()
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
                    mapDownloaded = mapExists,
                    mapPercent = if (mapExists) 100 else 0,
                    gtfsReady = dbHasData,
                    gtfsProgress = if (dbHasData) 1f else 0f,
                    gtfsRowsImported = if (dbHasData) it.gtfsRowsImported else 0,
                    gtfsStageType = if (dbHasData) OnboardingGtfsStage.ALREADY_LOADED else OnboardingGtfsStage.WAITING
                )
            }
            if (!mapExists) {
                // Шаг 1: скачиваем и проверяем офлайн-карту (0% .. 60%), затем переходим к расписанию
                startMapDownload(thenSyncGtfsIfNeeded = !dbHasData)
            } else if (!dbHasData) {
                // Карта уже есть -> сразу переходим ко второму шагу (60% .. 100%)
                startGtfsSync(alsoDownloadMapIfMissing = false)
            } else {
                // Оба компонента готовы — прогреваем индекс остановок
                preferencesRepository.setOnboardingCompleted(true)
                viewModelScope.launch {
                    transitGraphRepository.searchStopGroups("", limit = 1)
                }
            }
        }
    }

    fun startMapDownload(thenSyncGtfsIfNeeded: Boolean = !_uiState.value.gtfsReady) {
        if (mapJob?.isActive == true) return
        mapJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    mapDownloading = true,
                    mapSkipped = false,
                    mapError = null,
                    mapErrorIsDefault = false
                )
            }
            mapDownloader.downloadMap()
                .catch { e ->
                    _uiState.update {
                        it.copy(
                            mapDownloading = false,
                            mapError = e.localizedMessage,
                            mapErrorIsDefault = e.localizedMessage.isNullOrBlank()
                        )
                    }
                }
                .collect { progress ->
                    val verifiedReady = progress.isCompleted && mapDownloader.isMapDownloaded()
                    _uiState.update {
                        it.copy(
                            mapDownloading = !progress.isCompleted,
                            mapDownloaded = verifiedReady,
                            mapPercent = if (verifiedReady) 100 else progress.percent.coerceIn(0, 99),
                            mapDownloadedMb = progress.downloadedMb,
                            mapTotalMb = progress.totalMb,
                            mapError = progress.errorMessage ?: if (progress.isCompleted && !verifiedReady) " " else null,
                            mapErrorIsDefault = progress.isCompleted && !verifiedReady && progress.errorMessage.isNullOrBlank()
                        )
                    }
                    if (verifiedReady) {
                        viewModelScope.launch {
                            mapDownloader.syncOfflineOsmPacksIfMissing(
                                onGraphUpdated = { pedestrianRouter.reloadGraphIfPresent() },
                                onAddressesUpdated = {
                                    offlineAddressDatabase.reloadIfPresent()
                                    addressSearchProvider.clearCache()
                                }
                            )
                        }
                        if (thenSyncGtfsIfNeeded && !_uiState.value.gtfsReady) {
                            // Строго последовательный переход к Шагу 2 (GTFS) после проверки карты
                            startGtfsSync(alsoDownloadMapIfMissing = false)
                        } else if (_uiState.value.gtfsReady) {
                            preferencesRepository.setOnboardingCompleted(true)
                        }
                    }
                }
        }
    }

    fun skipMapForNow() {
        mapJob?.cancel()
        _uiState.update {
            it.copy(
                mapDownloading = false,
                mapSkipped = true,
                mapError = null,
                mapErrorIsDefault = false
            )
        }
        if (!_uiState.value.gtfsReady) {
            startGtfsSync(alsoDownloadMapIfMissing = false)
        } else {
            viewModelScope.launch {
                preferencesRepository.setOnboardingCompleted(true)
            }
        }
    }

    fun startGtfsSync(
        alsoDownloadMapIfMissing: Boolean = true,
        forceDownload: Boolean = false
    ) {
        val current = _uiState.value
        if (alsoDownloadMapIfMissing && !current.mapReadyOrSkipped) {
            startMapDownload(thenSyncGtfsIfNeeded = true)
            return
        }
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
        if (_uiState.value.mapDownloaded || _uiState.value.mapSkipped) {
            preferencesRepository.setOnboardingCompleted(true)
        }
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

    fun markOnboardingDone(onDone: () -> Unit) {
        viewModelScope.launch {
            preferencesRepository.setOnboardingCompleted(true)
            onDone()
        }
    }
}
