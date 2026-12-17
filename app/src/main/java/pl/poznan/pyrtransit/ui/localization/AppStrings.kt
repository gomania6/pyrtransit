package pl.poznan.pyrtransit.ui.localization

import androidx.compose.runtime.staticCompositionLocalOf
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.ThemeMode
import pl.poznan.pyrtransit.domain.model.TransportMode
import java.util.Locale

data class AppExtendedStrings(
    // Strict GPS check
    val gpsRequiredTitle: String,
    val gpsPermissionRequiredBody: String,
    val gpsDisabledBody: String,
    val gpsUnavailableBody: String,
    val enableGpsAction: String,
    val enterStartStopManually: String,
    val openAppSettingsAction: String,

    // Live approaching lock
    val approachingLabel: String,

    // Trip notification settings
    val tripNotificationsSection: String,
    val tripExitAlertsTitle: String,
    val tripExitAlertsDesc: String,
    val tripExitVibrationTitle: String,
    val tripExitVibrationDesc: String,
    val tripSmartwatchMirrorTitle: String,
    val tripSmartwatchMirrorDesc: String,
    val tripAlertTimingLabel: String,
    val tripAlertOneStop: String,
    val tripAlertTwoStops: String,
    val finishTripAction: String,

    // About section & licenses
    val aboutSectionTitle: String,
    val aboutVersionLabel: (String) -> String,
    val aboutScheduleUpdatedLabel: (String, String) -> String,
    val aboutDataAttribution: String,
    val aboutDisclaimer: String,
    val privacyPolicyTitle: String,
    val privacyPolicySubtitle: String,
    val openSourceLicensesTitle: String,
    val openSourceLicensesSubtitle: String,
    val openSourceLicensesIntro: String,
    val openSourceLicensesLoading: String,
    val openSourceLicensesMissingAsset: String,

    // Settings submenus & Map/GPS options
    val settingsMoreCategoriesHeader: String,
    val settingsNotificationsCategoryTitle: String,
    val settingsNotificationsCategoryDesc: String,
    val settingsMapLocationCategoryTitle: String,
    val settingsMapLocationCategoryDesc: String,
    val settingsDataScheduleCategoryTitle: String,
    val settingsDataScheduleCategoryDesc: String,
    val settingsAppearanceCategoryDesc: String,
    val settingsAboutCategoryDesc: String,
    val mapFpsLimitLabel: String,
    val mapFpsOption30: String,
    val mapFpsOption60: String,
    val gpsHighAccuracyTitle: String,
    val gpsHighAccuracyDesc: String,
    val forceCheckUpdatesAction: String,

    // Transfer block & offline geocoding
    val walkMetersLabel: (Int) -> String,
    val waitForTransferLabel: String,
    val allowRiskyTransfersTitle: String,
    val allowRiskyTransfersDesc: String,
    val resolvingAddressLabel: String,
    val mapUpdatedDateLabel: (String) -> String,
    val wifiOnlyAutoSyncNote: String,
    val updateMapNowAction: String,
    val frequentPlacesTitle: String,
    val recentPlacesTitle: String,
    val fitEntireRouteTooltip: String,
    val considerRushHourTrafficTitle: String,
    val considerRushHourTrafficDesc: String,
    val trafficLiveDelayWarning: (Int, Int) -> String,
    val trafficRushHourWarning: (Int, Int) -> String,
    val trafficTightTransferRiskWarning: String,
    val trafficBadgeShort: String,
    val trafficSegmentWarningShort: String,
    val trafficDetailsTitle: String,
    val trafficLiveDetailsMessage: (String, Int) -> String,
    val trafficRushHourDetailsMessage: (String, Boolean, Int) -> String,
    val ztmAlertsTitle: String,
    val ztmAlertsCount: (Int) -> String,
    val linesShortPrefix: String,
    val autofillTooltip: String,
    val languageSystemDefault: String,
    val ztmAlertsButtonLabel: String,
    val ztmAlertsEmpty: String,
    val ztmAlertOpenWebsite: String,
    val ztmAlertTapLineHint: String,
    val recentLinesTitle: String,
    val mapPickerStopBadge: String,
    val coordinatesFieldLabel: String = "Координаты (широта, долгота)",
    val coordinatesFieldHint: String = "52.406374, 16.925168 или ссылка Google Maps",
    val placeNameFieldLabel: String = "Название метки (например: Дом, Склад, Вход Б)",
    val pasteFromClipboardAction: String = "Вставить из буфера",
    val invalidCoordinatesError: String = "Неверный формат координат (широта -90..90, долгота -180..180)",
    val saveCoordinatesAction: String = "Сохранить метку",
    val addSavedPlaceTitle: String = "Новая метка",
    val editSavedPlaceTitle: String = "Редактировать метку",
    val deleteSavedPlaceAction: String = "Удалить",
    val storageUsageSummary: (String, String, String) -> String = { db, cache, total ->
        "База: $db МБ • Кэш: $cache МБ • Всего: $total МБ"
    },
    val mapPinSearchHint: String = "Адрес, остановка или координаты",
    val mapPinMoveHint: String = "Передвигайте карту, чтобы выбрать точку",
    val mapPinJumpToCoords: String = "Перейти к координатам",
    val mapPinMyLocationTooltip: String = "Моё местоположение",
    val mapPinSearchTooltip: String = "Поиск адреса или координат",
    val mapPinClipboardNoCoords: String = "В буфере нет координат",

    // Via intermediate waypoint
    val viaLabel: String = "Через",
    val viaPlaceholder: String = "Через остановку или адрес...",
    val addViaTooltip: String = "Добавить промежуточную точку",
    val removeViaTooltip: String = "Убрать промежуточную точку",

    // Favorite directed transfers
    val favoriteTransfersTitle: String = "Любимые пересадки",
    val favoriteTransfersCategoryDesc: (Int) -> String = { active ->
        if (active == 0) "Направленные пересадки с выбором платформы на карте"
        else "Активных связок: $active"
    },
    val favoriteTransfersEmptyTitle: String = "Пока нет любимых пересадок",
    val favoriteTransfersEmptyBody: String = "Выберите на карте конкретную платформу высадки и посадки — маршрутизатор учтёт этот переход только в нужном направлении.",
    val addTransferFromMapAction: String = "Добавить с карты",
    val anyTripFromPlatformLabel: String = "Любой рейс с этой платформы",
    val anyTripShortLabel: String = "Любой рейс",
    val transferStep1Title: String = "Шаг 1/2: Высадка",
    val transferStep2Title: String = "Шаг 2/2: Посадка",
    val transferStep1Hint: String = "Нажмите на маркер платформы высадки на карте",
    val transferStep2Hint: String = "Нажмите на маркер платформы посадки (до 1200 м)",
    val transferTooFarError: (Int) -> String = { dist ->
        "Слишком далеко ($dist м). Выберите платформу в радиусе до 1200 м."
    },
    val transferNextStepAction: String = "Далее: выбрать посадку",
    val transferSaveAction: String = "Сохранить пересадку",
    val transferWalkBadge: (Int, Int) -> String = { mins, meters -> "🚶 $mins мин ($meters м)" },
    val transferSearchStopHint: String = "Найти остановку на карте...",
    val transferPlatformPrefix: String = "Платформа",
    val transferChangeStep1Action: String = "Изменить",
    val transferAlightFromLabel: String = "Высадка",
    val transferBoardToLabel: String = "Посадка",
    val transferLoadingPlatforms: String = "Загрузка платформ..."
)

data class AppStrings(
    // Common
    val appName: String,
    val back: String,
    val close: String,
    val refresh: String,
    val clear: String,
    val reset: String,
    val settings: String,
    val timetables: String,
    val syncAndMap: String,
    val minShort: String,
    val hourShort: String,
    val localeTag: String,
    val saveLabel: String,
    val cancelLabel: String,
    val resetLabel: String,
    val metersShort: String,
    val stopsShort: String,
    val platformsShort: String,
    val zonePrefix: String,
    val zonesPrefix: String,
    val myLocation: String,
    val myLocationGps: String,

    // Home Screen
    val pointALabel: String,
    val pointBLabel: String,
    val chooseStopPlaceholder: String,
    val swapTooltip: String,
    val resetToGpsTooltip: String,
    val buildRoute: String,
    val quickRoutesTitle: String,
    val quickRoutesHint: String,
    val quickHome: String,
    val quickCenter: String,
    val quickWork: String,
    val setStopPlaceholder: String,
    val nearbyStopsTitle: String,
    val poznanCenter: String,
    val scheduleNotLoadedTitle: String,
    val scheduleNotLoadedBody: String,
    val openSync: String,
    val searchingNearby: String,
    val noUpcomingDepartures: String,
    val stopForSlotTitle: (String) -> String,
    val searchStopPlaceholder: String,
    val mergedPlatformsSuffix: (Int) -> String,
    val favoriteTooltip: String,
    val walkApprox: (Int, Int) -> String,
    val onSchedule: String,

    // Relative time formatting
    val departingCaption: String,
    val departingNow: String,
    val inMinutes: (Int) -> String,
    val departedMinutesAgo: (Int) -> String,
    val departedLabel: String,
    val delayLate: (Int) -> String,
    val delayEarly: (Int) -> String,

    // Route Results Screen
    val routeSearchTitle: String,
    val foundVariantsMeta: (Int) -> String,
    val recalculate: String,
    val tripFiltersTooltip: String,
    val loadEarlierDeparted: String,
    val loadLaterRoutes: String,
    val loadingEarlier: String,
    val loadingLater: String,
    val noEarlierRoutes: String,
    val noLaterRoutes: String,
    val noRoutesFound: String,
    val tooCloseWalkHint: (Int, Int) -> String,
    val scheduleNotLoadedError: String,
    val directTrip: String,
    val transfersCount: (Int) -> String,
    val directAlternativeTag: String,
    val tramAlternativeTag: String,
    val busAlternativeTag: String,
    val lowFloorTag: String,
    val activeFiltersBanner: String,

    // Catchability & Tickets
    val catchComfortable: (Int, Int) -> String,
    val catchHurry: (Int, Int) -> String,
    val catchTooTight: (Int) -> String,
    val ticketRecommendationTitle: String,
    val timeTicketLabel: (String) -> String,
    val estimateMinutes: (Int) -> String,
    val cheaperBadge: String,

    // Route Details Screen
    val mapAndDetailsTitle: String,
    val selectRouteFromList: String,
    val pmTilesOffline: String,
    val baseMap: String,
    val walkTo: (String) -> String,
    val onRoute: String,
    val platformPrefix: String,

    // Onboarding Screen
    val onboardingSubtitle: String,
    val offlineMapTitle: String,
    val mapSaved: String,
    val mapSkipped: String,
    val mapSourceHint: String,
    val skipForNow: String,
    val retry: String,
    val downloadMap: String,
    val gtfsScheduleTitle: String,
    val recordsSuffix: (Int) -> String,
    val updateSchedule: String,
    val retryDownload: String,
    val startTrips: String,
    val goToHome: String,
    val gtfsStageWaiting: String,
    val gtfsStageAlreadyLoaded: String,
    val gtfsStageCheckingGithub: String,
    val gtfsStageDownloadingDirect: String,
    val gtfsStageFallbackDirect: String,
    val gtfsStageBuildingGraph: String,
    val gtfsStageReadyOffline: String,
    val mapDownloadFailed: String,
    val gtfsDownloadFailed: String,

    // Settings Screen
    val settingsTitle: String,
    val appearanceSection: String,
    val languageLabel: String,
    val themeLabel: String,
    val themeSystem: String,
    val themeLight: String,
    val themeDark: String,
    val tripSettingsSection: String,
    val routeTypeLabel: String,
    val routeConvenient: String,
    val routeConvenientDesc: String,
    val routeBest: String,
    val routeBestDesc: String,
    val routeFastest: String,
    val routeFastestDesc: String,
    val avoidTransfers: String,
    val avoidTransfersDesc: String,
    val transportModesLabel: String,
    val modeTram: String,
    val modeBus: String,
    val modeNight: String,
    val modeRail: String,
    val modeSubway: String,
    val modeTrolleybus: String,
    val modeFerry: String,
    val excludeLinesLabel: String,
    val preferredLinesLabel: String,
    val linesInputHint: String,
    val addAction: String,
    val excludeBuses: String,
    val excludeBusesDesc: String,
    val excludeZonesLabel: String,
    val lowFloorOnly: String,
    val lowFloorOnlyDesc: String,
    val minTransferTimeLabel: String,
    val minTransferValue: (Int) -> String,
    val resetTripSettings: String,
    val dataAndMapSection: String,
    val openSyncAndMapScreen: String,

    // Static Timetables Screen
    val timetablesTitle: String,
    val searchLinePlaceholder: String,
    val filterAll: String,
    val filterTrams: String,
    val filterBuses: String,
    val filterNight: String,
    val dayToday: String,
    val dayWeekday: String,
    val daySaturday: String,
    val daySunday: String,
    val directionLabel: String,
    val stopsOnLineLabel: String,
    val departuresForStop: (String) -> String,
    val noDeparturesThisDay: String,
    val noLinesFound: String,
    val hourColumn: String,
    val minutesColumn: String,
    val optionalDetourBadge: String,
    val optionalStopNotice: String,
    val variantDetourLegend: (String, String) -> String,
    val variantDestinationLegend: (String, String) -> String,

    // History
    val tripHistoryTitle: String,
    val recentStopsTitle: String,
    val addressesSectionTitle: String,
    val onDemandBadge: String,
    val todayLabel: String,
    val tomorrowLabel: String,
    val dayAfterTomorrowLabel: String,
    val tightTransferWarning: String,
    val offlineNoticeBanner: String,
    val pickOnMapLabel: String,
    val pickThisLocation: String,
    val stopsListTab: String,
    val stopsMapTab: String,
    val clearHistory: String,

    // Ulgowy ticket
    val ulgowyTicketTitle: String,
    val ulgowyTicketDesc: String,
    val tariffNormal: String,
    val tariffUlgowy: String,

    // Bottom navigation & time planning
    val navRoute: String,
    val optionsLabel: String,
    val nowLabel: String,
    val departAtLabel: String,
    val arriveByLabel: String,
    val planTimeTitle: String,
    val doneLabel: String,

    // Schedule status, alternatives, frequency & live vehicle popup
    val departureOnSchedule: String,
    val departureDelayedBy: (Int) -> String,
    val departureEarlyBy: (Int) -> String,
    val approxEveryMinutes: (Int) -> String,
    val alternativesLabel: String,
    val waitShort: String,
    val waitMinutes: (Int) -> String,
    val waitOnly: String,
    val walkAndWait: (Int, Int) -> String,
    val walkMinutesOnly: (Int) -> String,
    val transferSameStop: String,
    val changePlatformLabel: String,
    val changePlatformAndWait: (Int) -> String,
    val updatedMinSecAgo: (Long, Long) -> String,
    val updatedSecAgo: (Long) -> String,
    val vehicleLateBy: (Int) -> String,
    val vehicleEarlyBy: (Int) -> String,
    val vehicleOnSchedule: String,
    val ticket24hLabel: String,
    val tightFitWarningText: (Int, Int, Int, Int, String, String, String) -> String,

    // Rail & Live Map
    val filterRail: String,
    val railTicketBadgeShort: String,
    val railTicketNoticeWithinPoznan: String,
    val railTicketNoticeOutsidePoznan: String,
    val navMap: String,
    val liveMapSearchHint: String,
    val liveMapHeadingTo: (String) -> String,
    val liveMapCurrentStop: (String) -> String,
    val liveMapActiveVehicles: (Int) -> String,
    val liveMapNoVehicles: String,
    val liveMapTapVehicleHint: String,

    // Extra Settings
    val walkingPaceLabel: String,
    val paceSlow: String,
    val paceNormal: String,
    val paceFast: String,
    val maxWalkDistanceLabel: String,
    val liveRefreshIntervalLabel: String,
    val liveRefreshOff: String,
    val secShort: String,
    val autoUpdateScheduleTitle: String,
    val autoUpdateScheduleDesc: String,
    val showMapLandmarksTitle: String,
    val showMapLandmarksDesc: String,
    val scheduleInfoSummary: (Int, Int, String) -> String,
    val mapInfoLoaded: (String) -> String,
    val mapInfoNotDownloaded: String,
    val rebuildGraphCacheAction: String,
    val graphCacheRebuilt: String,
    val ext: AppExtendedStrings
) {
    val gpsRequiredTitle: String get() = ext.gpsRequiredTitle
    val gpsPermissionRequiredBody: String get() = ext.gpsPermissionRequiredBody
    val gpsDisabledBody: String get() = ext.gpsDisabledBody
    val gpsUnavailableBody: String get() = ext.gpsUnavailableBody
    val enableGpsAction: String get() = ext.enableGpsAction
    val enterStartStopManually: String get() = ext.enterStartStopManually
    val openAppSettingsAction: String get() = ext.openAppSettingsAction
    val approachingLabel: String get() = ext.approachingLabel
    val tripNotificationsSection: String get() = ext.tripNotificationsSection
    val tripExitAlertsTitle: String get() = ext.tripExitAlertsTitle
    val tripExitAlertsDesc: String get() = ext.tripExitAlertsDesc
    val tripExitVibrationTitle: String get() = ext.tripExitVibrationTitle
    val tripExitVibrationDesc: String get() = ext.tripExitVibrationDesc
    val tripSmartwatchMirrorTitle: String get() = ext.tripSmartwatchMirrorTitle
    val tripSmartwatchMirrorDesc: String get() = ext.tripSmartwatchMirrorDesc
    val tripAlertTimingLabel: String get() = ext.tripAlertTimingLabel
    val tripAlertOneStop: String get() = ext.tripAlertOneStop
    val tripAlertTwoStops: String get() = ext.tripAlertTwoStops
    val finishTripAction: String get() = ext.finishTripAction
    val aboutSectionTitle: String get() = ext.aboutSectionTitle
    val aboutVersionLabel: (String) -> String get() = ext.aboutVersionLabel
    val aboutScheduleUpdatedLabel: (String, String) -> String get() = ext.aboutScheduleUpdatedLabel
    val aboutDataAttribution: String get() = ext.aboutDataAttribution
    val aboutDisclaimer: String get() = ext.aboutDisclaimer
    val privacyPolicyTitle: String get() = ext.privacyPolicyTitle
    val privacyPolicySubtitle: String get() = ext.privacyPolicySubtitle
    val openSourceLicensesTitle: String get() = ext.openSourceLicensesTitle
    val openSourceLicensesSubtitle: String get() = ext.openSourceLicensesSubtitle
    val openSourceLicensesIntro: String get() = ext.openSourceLicensesIntro
    val openSourceLicensesLoading: String get() = ext.openSourceLicensesLoading
    val openSourceLicensesMissingAsset: String get() = ext.openSourceLicensesMissingAsset
    val settingsMoreCategoriesHeader: String get() = ext.settingsMoreCategoriesHeader
    val settingsNotificationsCategoryTitle: String get() = ext.settingsNotificationsCategoryTitle
    val settingsNotificationsCategoryDesc: String get() = ext.settingsNotificationsCategoryDesc
    val settingsMapLocationCategoryTitle: String get() = ext.settingsMapLocationCategoryTitle
    val settingsMapLocationCategoryDesc: String get() = ext.settingsMapLocationCategoryDesc
    val settingsDataScheduleCategoryTitle: String get() = ext.settingsDataScheduleCategoryTitle
    val settingsDataScheduleCategoryDesc: String get() = ext.settingsDataScheduleCategoryDesc
    val settingsAppearanceCategoryDesc: String get() = ext.settingsAppearanceCategoryDesc
    val settingsAboutCategoryDesc: String get() = ext.settingsAboutCategoryDesc
    val mapFpsLimitLabel: String get() = ext.mapFpsLimitLabel
    val mapFpsOption30: String get() = ext.mapFpsOption30
    val mapFpsOption60: String get() = ext.mapFpsOption60
    val gpsHighAccuracyTitle: String get() = ext.gpsHighAccuracyTitle
    val gpsHighAccuracyDesc: String get() = ext.gpsHighAccuracyDesc
    val forceCheckUpdatesAction: String get() = ext.forceCheckUpdatesAction
    val walkMetersLabel: (Int) -> String get() = ext.walkMetersLabel
    val waitForTransferLabel: String get() = ext.waitForTransferLabel
    val allowRiskyTransfersTitle: String get() = ext.allowRiskyTransfersTitle
    val allowRiskyTransfersDesc: String get() = ext.allowRiskyTransfersDesc
    val resolvingAddressLabel: String get() = ext.resolvingAddressLabel
    val mapUpdatedDateLabel: (String) -> String get() = ext.mapUpdatedDateLabel
    val wifiOnlyAutoSyncNote: String get() = ext.wifiOnlyAutoSyncNote
    val updateMapNowAction: String get() = ext.updateMapNowAction
    val frequentPlacesTitle: String get() = ext.frequentPlacesTitle
    val recentPlacesTitle: String get() = ext.recentPlacesTitle
    val fitEntireRouteTooltip: String get() = ext.fitEntireRouteTooltip
    val considerRushHourTrafficTitle: String get() = ext.considerRushHourTrafficTitle
    val considerRushHourTrafficDesc: String get() = ext.considerRushHourTrafficDesc
    fun trafficLiveDelayWarning(minMin: Int, maxMin: Int): String = ext.trafficLiveDelayWarning(minMin, maxMin)
    fun trafficRushHourWarning(minMin: Int, maxMin: Int): String = ext.trafficRushHourWarning(minMin, maxMin)
    val trafficTightTransferRiskWarning: String get() = ext.trafficTightTransferRiskWarning
    val trafficBadgeShort: String get() = ext.trafficBadgeShort
    val trafficSegmentWarningShort: String get() = ext.trafficSegmentWarningShort
    val trafficDetailsTitle: String get() = ext.trafficDetailsTitle
    fun trafficLiveDetailsMessage(corridor: String, maxMin: Int): String = ext.trafficLiveDetailsMessage(corridor, maxMin)
    fun trafficRushHourDetailsMessage(corridor: String, isEvening: Boolean, maxMin: Int): String =
        ext.trafficRushHourDetailsMessage(corridor, isEvening, maxMin)
    val ztmAlertsTitle: String get() = ext.ztmAlertsTitle
    fun ztmAlertsCount(count: Int): String = ext.ztmAlertsCount(count)
    val linesShortPrefix: String get() = ext.linesShortPrefix
    val autofillTooltip: String get() = ext.autofillTooltip
    val languageSystemDefault: String get() = ext.languageSystemDefault
    val ztmAlertsButtonLabel: String get() = ext.ztmAlertsButtonLabel
    val ztmAlertsEmpty: String get() = ext.ztmAlertsEmpty
    val ztmAlertOpenWebsite: String get() = ext.ztmAlertOpenWebsite
    val ztmAlertTapLineHint: String get() = ext.ztmAlertTapLineHint
    val recentLinesTitle: String get() = ext.recentLinesTitle
    val mapPickerStopBadge: String get() = ext.mapPickerStopBadge
    val coordinatesFieldLabel: String get() = ext.coordinatesFieldLabel
    val coordinatesFieldHint: String get() = ext.coordinatesFieldHint
    val placeNameFieldLabel: String get() = ext.placeNameFieldLabel
    val pasteFromClipboardAction: String get() = ext.pasteFromClipboardAction
    val invalidCoordinatesError: String get() = ext.invalidCoordinatesError
    val saveCoordinatesAction: String get() = ext.saveCoordinatesAction
    val addSavedPlaceTitle: String get() = ext.addSavedPlaceTitle
    val editSavedPlaceTitle: String get() = ext.editSavedPlaceTitle
    val deleteSavedPlaceAction: String get() = ext.deleteSavedPlaceAction
    val storageUsageSummary: (String, String, String) -> String get() = ext.storageUsageSummary
    val mapPinSearchHint: String get() = ext.mapPinSearchHint
    val mapPinMoveHint: String get() = ext.mapPinMoveHint
    val mapPinJumpToCoords: String get() = ext.mapPinJumpToCoords
    val mapPinMyLocationTooltip: String get() = ext.mapPinMyLocationTooltip
    val mapPinSearchTooltip: String get() = ext.mapPinSearchTooltip
    val mapPinClipboardNoCoords: String get() = ext.mapPinClipboardNoCoords
    val viaLabel: String get() = ext.viaLabel
    val viaPlaceholder: String get() = ext.viaPlaceholder
    val addViaTooltip: String get() = ext.addViaTooltip
    val removeViaTooltip: String get() = ext.removeViaTooltip
    val favoriteTransfersTitle: String get() = ext.favoriteTransfersTitle
    val favoriteTransfersCategoryDesc: (Int) -> String get() = ext.favoriteTransfersCategoryDesc
    val favoriteTransfersEmptyTitle: String get() = ext.favoriteTransfersEmptyTitle
    val favoriteTransfersEmptyBody: String get() = ext.favoriteTransfersEmptyBody
    val addTransferFromMapAction: String get() = ext.addTransferFromMapAction
    val anyTripFromPlatformLabel: String get() = ext.anyTripFromPlatformLabel
    val anyTripShortLabel: String get() = ext.anyTripShortLabel
    val transferStep1Title: String get() = ext.transferStep1Title
    val transferStep2Title: String get() = ext.transferStep2Title
    val transferStep1Hint: String get() = ext.transferStep1Hint
    val transferStep2Hint: String get() = ext.transferStep2Hint
    val transferTooFarError: (Int) -> String get() = ext.transferTooFarError
    val transferNextStepAction: String get() = ext.transferNextStepAction
    val transferSaveAction: String get() = ext.transferSaveAction
    val transferWalkBadge: (Int, Int) -> String get() = ext.transferWalkBadge
    val transferSearchStopHint: String get() = ext.transferSearchStopHint
    val transferPlatformPrefix: String get() = ext.transferPlatformPrefix
    val transferChangeStep1Action: String get() = ext.transferChangeStep1Action
    val transferAlightFromLabel: String get() = ext.transferAlightFromLabel
    val transferBoardToLabel: String get() = ext.transferBoardToLabel
    val transferLoadingPlatforms: String get() = ext.transferLoadingPlatforms

    fun languageName(language: AppLanguage): String = when (language) {
        AppLanguage.SYSTEM -> languageSystemDefault
        else -> language.nativeName
    }
    fun ticketDurationLabel(ticketId: String, maxMinutes: Int): String = when (ticketId) {
        "t24h" -> ticket24hLabel
        else -> "$maxMinutes $minShort"
    }
    fun themeName(mode: ThemeMode): String = when (mode) {
        ThemeMode.SYSTEM -> themeSystem
        ThemeMode.LIGHT -> themeLight
        ThemeMode.DARK -> themeDark
    }

    fun routePreferenceName(pref: RoutePreference): String = when (pref) {
        RoutePreference.CONVENIENT -> routeConvenient
        RoutePreference.BEST -> routeBest
        RoutePreference.FASTEST -> routeFastest
    }

    fun routePreferenceDesc(pref: RoutePreference): String = when (pref) {
        RoutePreference.CONVENIENT -> routeConvenientDesc
        RoutePreference.BEST -> routeBestDesc
        RoutePreference.FASTEST -> routeFastestDesc
    }

    fun transportModeName(mode: TransportMode): String = when (mode) {
        TransportMode.TRAM -> modeTram
        TransportMode.BUS -> modeBus
        TransportMode.NIGHT -> modeNight
        TransportMode.RAIL -> modeRail
        TransportMode.SUBWAY -> modeSubway
        TransportMode.TROLLEYBUS -> modeTrolleybus
        TransportMode.FERRY -> modeFerry
    }
}

val LocalStrings = staticCompositionLocalOf { stringsFor(AppLanguage.SYSTEM) }

fun stringsFor(
    language: AppLanguage,
    systemLocale: Locale = Locale.getDefault(),
    visualStyle: AppVisualStyle = AppVisualStyle.ORIGINAL
): AppStrings = when (language.resolve(systemLocale)) {
    AppLanguage.RU -> RussianStrings
    AppLanguage.UK -> UkrainianStrings
    AppLanguage.PL -> if (visualStyle == AppVisualStyle.BIMBA_BUS) PolishBimbaBusStrings else PolishStrings
    AppLanguage.EN -> EnglishStrings
    AppLanguage.DE -> GermanStrings
    AppLanguage.SYSTEM -> if (visualStyle == AppVisualStyle.BIMBA_BUS) PolishBimbaBusStrings else PolishStrings
}

private val RussianStrings = AppStrings(
    appName = "PyrTransit",
    back = "Назад",
    close = "Закрыть",
    refresh = "Обновить",
    clear = "Очистить",
    reset = "Сбросить",
    settings = "Настройки",
    timetables = "Расписания",
    syncAndMap = "Синхронизация и карта",
    minShort = "мин",
    hourShort = "ч",
    localeTag = "ru",
    saveLabel = "Сохранить",
    cancelLabel = "Отменить",
    resetLabel = "Сбросить",
    metersShort = "м",
    stopsShort = "ост.",
    platformsShort = "платф.",
    zonePrefix = "Зона",
    zonesPrefix = "Зоны",
    myLocation = "Моё местоположение",
    myLocationGps = "Моё местоположение (GPS)",

    pointALabel = "Пункт А (Откуда)",
    pointBLabel = "Пункт Б (Куда)",
    chooseStopPlaceholder = "Выберите остановку…",
    swapTooltip = "Поменять Пункт А и Б",
    resetToGpsTooltip = "Сбросить на GPS",
    buildRoute = "Построить маршрут",
    quickRoutesTitle = "Быстрые маршруты",
    quickRoutesHint = "Нажмите для маршрута • Удерживайте для смены остановки",
    quickHome = "Дом",
    quickCenter = "Центр",
    quickWork = "Работа",
    setStopPlaceholder = "Задать…",
    nearbyStopsTitle = "Ближайшие остановки",
    poznanCenter = "Центр Познани",
    scheduleNotLoadedTitle = "Расписание ZTM еще не загружено",
    scheduleNotLoadedBody = "Откройте синхронизацию, чтобы скачать расписание ZTM Poznań и офлайн-карту.",
    openSync = "Открыть синхронизацию",
    searchingNearby = "Ищем ближайшие остановки и отправления…",
    noUpcomingDepartures = "Нет отправлений в ближайшие 90 мин",
    stopForSlotTitle = { "Адрес или остановка для «$it»" },
    searchStopPlaceholder = "Улица, дом или остановка…",
    mergedPlatformsSuffix = { " • объединено $it платф." },
    favoriteTooltip = "Избранное",
    walkApprox = { d, m -> "$d м • пешком ~$m мин" },
    onSchedule = "По расписанию",

    departingCaption = "Через",
    departingNow = "<1 мин",
    inMinutes = { "через $it мин" },
    departedMinutesAgo = { "$it мин назад" },
    departedLabel = "Отъехал",
    delayLate = { "+$it мин опоздание" },
    delayEarly = { "$it мин раньше" },

    routeSearchTitle = "Поиск маршрута",
    foundVariantsMeta = { n ->
        val mod100 = n % 100
        val mod10 = n % 10
        when {
            mod100 in 11..14 -> "Найдено $n вариантов"
            mod10 == 1 -> "Найден $n вариант"
            mod10 in 2..4 -> "Найдено $n варианта"
            else -> "Найдено $n вариантов"
        }
    },
    recalculate = "Пересчитать",
    tripFiltersTooltip = "Настройки поездки",
    loadEarlierDeparted = "Показать ранее (уже отъехавшие)",
    loadLaterRoutes = "Показать позже",
    loadingEarlier = "Ищем более ранние рейсы…",
    loadingLater = "Ищем следующие рейсы…",
    noEarlierRoutes = "Более ранних рейсов не найдено",
    noLaterRoutes = "Более поздних рейсов не найдено",
    noRoutesFound = "Маршруты не найдены. Попробуйте изменить фильтры поездки.",
    tooCloseWalkHint = { m, min -> "Пункт назначения совсем рядом (~$m м) — быстрее дойти пешком (~$min мин)." },
    scheduleNotLoadedError = "Расписание ZTM не загружено. Выполните синхронизацию.",
    directTrip = "Прямой рейс",
    transfersCount = { n ->
        when {
            n % 100 in 11..14 -> "$n пересадок"
            n % 10 == 1 -> "$n пересадка"
            n % 10 in 2..4 -> "$n пересадки"
            else -> "$n пересадок"
        }
    },
    directAlternativeTag = "Прямой",
    tramAlternativeTag = "Трамвай",
    busAlternativeTag = "Автобус",
    lowFloorTag = "Низкий пол",
    activeFiltersBanner = "Активны фильтры поездки",

    catchComfortable = { w, m -> "Успеете спокойно (пешком $w мин, запас +$m мин)" },
    catchHurry = { w, d -> "Нужно ускориться (пешком $w мин, до рейса $d мин)" },
    catchTooTight = { d -> "Впритык / не успеть добежать ($d м)" },
    ticketRecommendationTitle = "Рекомендация по билету",
    timeTicketLabel = { "Временной $it" },
    estimateMinutes = { "Время в пути: ~$it мин" },
    cheaperBadge = "ВЫГОДНЕЕ",

    mapAndDetailsTitle = "Детали маршрута",
    selectRouteFromList = "Выберите маршрут из списка результатов",
    pmTilesOffline = "PMTiles • Офлайн",
    baseMap = "Базовая карта",
    walkTo = { "Пешком до $it" },
    onRoute = "По маршруту",
    platformPrefix = "Платформа",

    onboardingSubtitle = "Офлайн-навигатор общественного транспорта Познани без рекламы и серверов. Подготовим офлайн-карту и актуальное расписание ZTM.",
    offlineMapTitle = "Офлайн-карта Познани (.pmtiles)",
    mapSaved = "Карта сохранена на устройстве",
    mapSkipped = "Пропущено — карта будет работать в базовом режиме",
    mapSourceHint = "Источник: GitHub Releases (офлайн-карта Познани)",
    skipForNow = "Пропустить пока",
    retry = "Повторить",
    downloadMap = "Скачать карту",
    gtfsScheduleTitle = "Расписание ZTM Poznań (GTFS)",
    recordsSuffix = { " • $it записей" },
    updateSchedule = "Обновить расписание",
    retryDownload = "Повторить загрузку",
    startTrips = "Начать поездки",
    goToHome = "Перейти на главный экран",
    gtfsStageWaiting = "Ожидание загрузки расписания ZTM Poznań",
    gtfsStageAlreadyLoaded = "Расписание ZTM уже загружено",
    gtfsStageCheckingGithub = "Проверка готовой базы на GitHub Releases…",
    gtfsStageDownloadingDirect = "Загрузка GTFS ZTM Poznań…",
    gtfsStageFallbackDirect = "GitHub недоступен — загрузка напрямую с ZTM Poznań…",
    gtfsStageBuildingGraph = "Построение быстрого графа RAPTOR…",
    gtfsStageReadyOffline = "Готово к работе офлайн!",
    mapDownloadFailed = "Не удалось скачать poznan.pmtiles",
    gtfsDownloadFailed = "Ошибка загрузки расписания ZTM",

    settingsTitle = "Настройки",
    appearanceSection = "Приложение",
    languageLabel = "Язык интерфейса",
    themeLabel = "Тема оформления",
    themeSystem = "Системная",
    themeLight = "Светлая",
    themeDark = "Тёмная",
    tripSettingsSection = "Настройки поездок",
    routeTypeLabel = "Тип маршрута",
    routeConvenient = "Удобно",
    routeConvenientDesc = "Меньше пересадок и пеших переходов",
    routeBest = "Лучшее",
    routeBestDesc = "Оптимальный баланс времени и пересадок (по умолчанию)",
    routeFastest = "Быстрое",
    routeFastestDesc = "Минимальное время в пути",
    avoidTransfers = "Избегать пересадок",
    avoidTransfersDesc = "Отдавать приоритет прямым рейсам",
    transportModesLabel = "Виды транспорта",
    modeTram = "Трамвай",
    modeBus = "Автобус",
    modeNight = "Ночные",
    modeRail = "Поезд / PKM",
    modeSubway = "Метро",
    modeTrolleybus = "Троллейбус",
    modeFerry = "Паром",
    excludeLinesLabel = "Исключить линии",
    preferredLinesLabel = "Предпочитаемые линии",
    linesInputHint = "Номер линии (напр. 1, 163)",
    addAction = "Добавить",
    excludeBuses = "Исключить автобусы",
    excludeBusesDesc = "Не предлагать автобусные маршруты",
    excludeZonesLabel = "Исключить тарифные зоны",
    lowFloorOnly = "Только с низким полом",
    lowFloorOnlyDesc = "Только низкопольный транспорт (GTFS)",
    minTransferTimeLabel = "Минимальное время пересадки",
    minTransferValue = { "$it мин" },
    resetTripSettings = "Сбросить настройки поездок",
    dataAndMapSection = "Данные и карта",
    openSyncAndMapScreen = "Обновление расписания и офлайн-карты",

    timetablesTitle = "Статические расписания",
    searchLinePlaceholder = "Поиск линии (напр. 5, 163, 213)…",
    filterAll = "Все",
    filterTrams = "Трамваи",
    filterBuses = "Автобусы",
    filterNight = "Ночные",
    dayToday = "Сегодня",
    dayWeekday = "Будни",
    daySaturday = "Суббота",
    daySunday = "Вс / Праздн.",
    directionLabel = "Направление",
    stopsOnLineLabel = "Остановки маршрута",
    departuresForStop = { "Отправления: $it" },
    noDeparturesThisDay = "Нет отправлений в выбранный день",
    noLinesFound = "Линии не найдены",
    hourColumn = "Час",
    minutesColumn = "Минуты",
    optionalDetourBadge = "опц. заезд",
    optionalStopNotice = "Остановка с опциональным заездом — показаны только рейсы, которые на неё заезжают",
    variantDetourLegend = { code, via -> "$code — рейс с заездом через $via" },
    variantDestinationLegend = { code, dest -> "$code — рейс до $dest" },

    tripHistoryTitle = "История поездок",
    recentStopsTitle = "Недавние остановки",
    addressesSectionTitle = "Адреса",
    onDemandBadge = "ПТ",
    todayLabel = "Сегодня",
    tomorrowLabel = "Завтра",
    dayAfterTomorrowLabel = "Послезавтра",
    tightTransferWarning = "Короткая пересадка — транспорт может опоздать или уехать раньше",
    offlineNoticeBanner = "Нет интернета — расписание ориентировочное, опоздания не отображаются",
    pickOnMapLabel = "Выбрать на карте",
    pickThisLocation = "Выбрать эту точку",
    stopsListTab = "Список",
    stopsMapTab = "Карта",
    clearHistory = "Очистить",

    ulgowyTicketTitle = "Льготный билет (Ulgowy 50%)",
    ulgowyTicketDesc = "Скидка 50% на все билеты и tPortmonetka (предел 9 zł вместо 18 zł)",
    tariffNormal = "Normalny",
    tariffUlgowy = "Ulgowy -50%",

    navRoute = "Маршрут",
    optionsLabel = "Опции",
    nowLabel = "Сейчас",
    departAtLabel = "Отправление",
    arriveByLabel = "Прибытие",
    planTimeTitle = "Время поездки",
    doneLabel = "Готово",

    departureOnSchedule = "Отправление по расписанию",
    departureDelayedBy = { "Отправление задерживается на $it мин" },
    departureEarlyBy = { "Отправление на $it мин раньше" },
    approxEveryMinutes = { "Отправление примерно каждые $it мин" },
    alternativesLabel = "Альтернативы:",
    waitShort = "ждать",
    waitMinutes = { "Ждать $it мин" },
    waitOnly = "Ждать",
    walkAndWait = { w, wt -> "Пройти $w мин и ждать $wt мин" },
    walkMinutesOnly = { "Пройти $it мин" },
    transferSameStop = "Пересадка на той же остановке",
    changePlatformLabel = "Смена платформы",
    changePlatformAndWait = { w -> "Другая платформа • ждать $w мин" },
    updatedMinSecAgo = { m, sec -> "Обновлено: $m мин $sec сек назад" },
    updatedSecAgo = { sec -> "Обновлено: $sec сек назад" },
    vehicleLateBy = { "Опаздывает на +$it мин" },
    vehicleEarlyBy = { "Опережает расписание на $it мин" },
    vehicleOnSchedule = "Едет по расписанию",
    ticket24hLabel = "24 часа",
    tightFitWarningText = { pure, delay, buf, _, pureLbl, recLbl, price ->
        val extra = if (delay > 0) "+$delay мин опоздания, +$buf мин запаса" else "+$buf мин запаса"
        "Время в пути $pure мин ($extra). Билет $pureLbl впритык — советуем $recLbl ($price)."
    },
    filterRail = "Поезда",
    railTicketBadgeShort = "Билет KW / POLREGIO",
    railTicketNoticeWithinPoznan = "На поезд нужен отдельный билет KW / POLREGIO (разовые билеты ZTM и tPortmonetka в поезде не действуют; действует только проездной ZTM в границах Познани)",
    railTicketNoticeOutsidePoznan = "На поезд за пределы Познани нужен отдельный билет KW / POLREGIO (тариф ZTM не действует)",
    navMap = "Карта",
    liveMapSearchHint = "Линия (напр. 163, 12)…",
    liveMapHeadingTo = { "Направление: $it" },
    liveMapCurrentStop = { "Остановка: $it" },
    liveMapActiveVehicles = { "На линии: $it" },
    liveMapNoVehicles = "Нет живых данных транспорта. Проверьте подключение к интернету.",
    liveMapTapVehicleHint = "Нажмите на автобус или трамвай, чтобы увидеть маршрут и направление",
    walkingPaceLabel = "Темп ходьбы",
    paceSlow = "Спокойный",
    paceNormal = "Обычный",
    paceFast = "Быстрый",
    maxWalkDistanceLabel = "Макс. пешком до остановки",
    liveRefreshIntervalLabel = "Обновление GPS транспорта",
    liveRefreshOff = "Выкл",
    secShort = "с",
    autoUpdateScheduleTitle = "Автообновление расписания",
    autoUpdateScheduleDesc = "Проверять новое расписание ZTM и поездов при запуске",
    showMapLandmarksTitle = "Значки мест на карте",
    showMapLandmarksDesc = "Показывать университеты, парки, вокзалы и ТЦ Познани",
    scheduleInfoSummary = { stops, trips, date -> "База: $stops ост. • $trips рейсов ($date)" },
    mapInfoLoaded = { mb -> "Оффлайн-карта Познани: $mb МБ" },
    mapInfoNotDownloaded = "Оффлайн-карта не скачана",
    rebuildGraphCacheAction = "Пересобрать кэш расписания",
    graphCacheRebuilt = "Кэш расписания обновлён",
    ext = AppExtendedStrings(
        gpsRequiredTitle = "Требуется геолокация (GPS)",
        gpsPermissionRequiredBody = "Чтобы построить маршрут от «Моё местоположение», предоставьте доступ к геолокации или введите начальную остановку вручную.",
        gpsDisabledBody = "Геолокация отключена на устройстве. Включите GPS для определения ближайшей остановки или введите начальную остановку вручную.",
        gpsUnavailableBody = "Не удалось получить текущие GPS-координаты. Проверьте сигнал GPS или введите начальную остановку вручную.",
        enableGpsAction = "Включить GPS",
        enterStartStopManually = "Ввести остановку вручную",
        openAppSettingsAction = "Настройки разрешений",
        approachingLabel = "Отъезжает",
        tripNotificationsSection = "Уведомления в поездке",
        tripExitAlertsTitle = "Уведомления о выходе",
        tripExitAlertsDesc = "Всплывающее предупреждение перед пересадкой или конечной остановкой",
        tripExitVibrationTitle = "Вибрация при приближении к остановке",
        tripExitVibrationDesc = "Двойной вибросигнал перед выходом из транспорта",
        tripSmartwatchMirrorTitle = "Дублировать на смарт-часы",
        tripSmartwatchMirrorDesc = "Передавать уведомления на Wear OS, Mi Band, Zepp и Garmin",
        tripAlertTimingLabel = "Момент срабатывания",
        tripAlertOneStop = "За 1 остановку",
        tripAlertTwoStops = "За 2 остановки",
        finishTripAction = "Завершить",
        aboutSectionTitle = "О приложении",
        aboutVersionLabel = { v -> "Версия приложения: $v" },
        aboutScheduleUpdatedLabel = { date, feedVer ->
            if (feedVer.isNotBlank()) "База расписаний: $date • версия $feedVer" else "База расписаний: $date"
        },
        aboutDataAttribution = "Расписания и данные реального времени: ZTM Poznań (Otwarte Dane; данные обработаны и адаптированы PyrTransit — 60-дневное окно, упрощение геометрии линий, расчёт пересадок и объединение с ж/д), Koleje Wielkopolskie, Polregio (данные: PKP Polskie Linie Kolejowe S.A.; GTFS: Mikołaj Kuranowski, mkuran.pl/gtfs). Карты и геоданные: © OpenStreetMap contributors (ODbL), Protomaps, MapLibre.",
        aboutDisclaimer = "PyrTransit — независимый некоммерческий проект с доступным исходным кодом (PolyForm Noncommercial 1.0.0), не связанный с ZTM Poznań или какой-либо другой компанией.",
        privacyPolicyTitle = "Политика конфиденциальности",
        privacyPolicySubtitle = "Без собственного сервера, рекламы и сбора данных (gomania6.github.io)",
        openSourceLicensesTitle = "Лицензии сторонних библиотек",
        openSourceLicensesSubtitle = "Тексты лицензий и уведомления NOTICE (Apache 2.0, BSD-2-Clause)",
        openSourceLicensesIntro = "Ниже перечислены сторонние библиотеки и уведомления NOTICE, входящие в сборку приложения.",
        openSourceLicensesLoading = "Загрузка списка лицензий…",
        openSourceLicensesMissingAsset = "Файл third_party_licenses.json не сгенерирован в этой сборке. Выполните ./gradlew :app:generateThirdPartyLicenses перед релизной сборкой.",
        settingsMoreCategoriesHeader = "Дополнительно",
        settingsNotificationsCategoryTitle = "Уведомления и смарт-часы",
        settingsNotificationsCategoryDesc = "Оповещения о выходе, вибрация, дублирование на часы",
        settingsMapLocationCategoryTitle = "Карта и геолокация",
        settingsMapLocationCategoryDesc = "Ограничение FPS карты, поведение GPS и живые данные",
        settingsDataScheduleCategoryTitle = "База расписаний и данные",
        settingsDataScheduleCategoryDesc = "Обновление GTFS, оффлайн-карта, очистка кэша",
        settingsAppearanceCategoryDesc = "Язык интерфейса и тема оформления",
        settingsAboutCategoryDesc = "Версия, лицензии ZTM Poznań и OpenStreetMap",
        mapFpsLimitLabel = "Ограничение FPS карты",
        mapFpsOption30 = "30 FPS (Экономия батареи)",
        mapFpsOption60 = "60 FPS (Плавно)",
        gpsHighAccuracyTitle = "Точный GPS при поиске",
        gpsHighAccuracyDesc = "Максимальная точность геолокации. Если выключено — сбалансированный режим экономии заряда.",
        forceCheckUpdatesAction = "Проверить обновления",
        walkMetersLabel = { m -> "Идти $m м" },
        waitForTransferLabel = "Ждать пересадку",
        allowRiskyTransfersTitle = "Рискованные пересадки",
        allowRiskyTransfersDesc = "Разрешить короткие пересадки (1–2 мин) между разными линиями",
        resolvingAddressLabel = "Определение адреса...",
        mapUpdatedDateLabel = { d -> "Офлайн-карта обновлена: $d" },
        wifiOnlyAutoSyncNote = "Фоновые обновления расписания и карты выполняются строго по Wi-Fi.",
        updateMapNowAction = "Обновить карту и данные",
        frequentPlacesTitle = "Частые места",
        recentPlacesTitle = "Недавние места",
        fitEntireRouteTooltip = "Весь маршрут",
        considerRushHourTrafficTitle = "Учитывать утренние/вечерние пробки",
        considerRushHourTrafficDesc = "Предупреждать о задержках автобусов в часы пик (Пн–Пт) и риске срыва коротких пересадок",
        trafficLiveDelayWarning = { minM, maxM -> "Живая пробка на участке: задержка $minM–$maxM мин по соседним рейсам" },
        trafficRushHourWarning = { minM, maxM -> "Возможна задержка $minM–$maxM мин из-за пробок на участке" },
        trafficTightTransferRiskWarning = "Высокий риск опоздать на стыковочный рейс из-за пробок (запас < 6 мин)",
        trafficBadgeShort = "Пробки",
        trafficSegmentWarningShort = "Возможны пробки на участке",
        trafficDetailsTitle = "Пробки и задержки",
        trafficLiveDetailsMessage = { corridor, maxMin ->
            "Задержка движения на участке $corridor: транспорт идёт с опозданием до +$maxMin мин"
        },
        trafficRushHourDetailsMessage = { corridor, isEvening, maxMin ->
            val window = if (isEvening) "с 15:00 до 17:45" else "с 07:00 до 09:15"
            "На участке $corridor в будни $window обычно возникают пробки (возможна задержка до +$maxMin мин)"
        },
        ztmAlertsTitle = "Объявления ZTM",
        ztmAlertsCount = { "$it актуальных" },
        linesShortPrefix = "линии:",
        autofillTooltip = "Подставить в поиск",
        languageSystemDefault = "Системный (по умолчанию)",
        ztmAlertsButtonLabel = "Объявления",
        ztmAlertsEmpty = "Актуальных объявлений ZTM сейчас нет",
        ztmAlertOpenWebsite = "Открыть на ztm.poznan.pl",
        ztmAlertTapLineHint = "Нажмите на номер линии, чтобы открыть расписание",
        recentLinesTitle = "Недавние",
        mapPickerStopBadge = "Остановка"
    )
)

private val UkrainianStrings = AppStrings(
    appName = "PyrTransit",
    back = "Назад",
    close = "Закрити",
    refresh = "Оновити",
    clear = "Очистити",
    reset = "Скинути",
    settings = "Налаштування",
    timetables = "Розклади",
    syncAndMap = "Синхронізація та карта",
    minShort = "хв",
    hourShort = "год",
    localeTag = "uk",
    saveLabel = "Зберегти",
    cancelLabel = "Скасувати",
    resetLabel = "Скинути",
    metersShort = "м",
    stopsShort = "зуп.",
    platformsShort = "платф.",
    zonePrefix = "Зона",
    zonesPrefix = "Зони",
    myLocation = "Моє місцезнаходження",
    myLocationGps = "Моє місцезнаходження (GPS)",

    pointALabel = "Пункт А (Звідки)",
    pointBLabel = "Пункт Б (Куди)",
    chooseStopPlaceholder = "Оберіть зупинку…",
    swapTooltip = "Поміняти Пункт А і Б",
    resetToGpsTooltip = "Скинути на GPS",
    buildRoute = "Побудувати маршрут",
    quickRoutesTitle = "Швидкі маршрути",
    quickRoutesHint = "Натисніть для маршруту • Утримуйте для зміни зупинки",
    quickHome = "Дім",
    quickCenter = "Центр",
    quickWork = "Робота",
    setStopPlaceholder = "Задати…",
    nearbyStopsTitle = "Найближчі зупинки",
    poznanCenter = "Центр Познані",
    scheduleNotLoadedTitle = "Розклад ZTM ще не завантажено",
    scheduleNotLoadedBody = "Відкрийте синхронізацію, щоб завантажити розклад ZTM Poznań та офлайн-карту.",
    openSync = "Відкрити синхронізацію",
    searchingNearby = "Шукаємо найближчі зупинки та відправлення…",
    noUpcomingDepartures = "Немає відправлень у найближчі 90 хв",
    stopForSlotTitle = { "Адреса або зупинка для «$it»" },
    searchStopPlaceholder = "Вулиця, будинок або зупинка…",
    mergedPlatformsSuffix = { " • об'єднано $it платф." },
    favoriteTooltip = "Обране",
    walkApprox = { d, m -> "$d м • пішки ~$m хв" },
    onSchedule = "За розкладом",

    departingCaption = "За",
    departingNow = "<1 хв",
    inMinutes = { "через $it хв" },
    departedMinutesAgo = { "$it хв тому" },
    departedLabel = "Від'їхав",
    delayLate = { "+$it хв запізнення" },
    delayEarly = { "$it хв раніше" },

    routeSearchTitle = "Пошук маршруту",
    foundVariantsMeta = { n ->
        val mod100 = n % 100
        val mod10 = n % 10
        when {
            mod100 in 11..14 -> "Знайдено $n варіантів"
            mod10 == 1 -> "Знайдено $n варіант"
            mod10 in 2..4 -> "Знайдено $n варіанти"
            else -> "Знайдено $n варіантів"
        }
    },
    recalculate = "Перерахувати",
    tripFiltersTooltip = "Налаштування поїздки",
    loadEarlierDeparted = "Показати раніше (вже від'їхали)",
    loadLaterRoutes = "Показати пізніше",
    loadingEarlier = "Шукаємо раніші рейси…",
    loadingLater = "Шукаємо наступні рейси…",
    noEarlierRoutes = "Раніших рейсів не знайдено",
    noLaterRoutes = "Пізніших рейсів не знайдено",
    noRoutesFound = "Маршрутів не знайдено. Спробуйте змінити фільтри поїздки.",
    tooCloseWalkHint = { m, min -> "Пункт призначення поруч (~$m м) — швидше дійти пішки (~$min хв)." },
    scheduleNotLoadedError = "Розклад ZTM не завантажено. Виконайте синхронізацію.",
    directTrip = "Прямий рейс",
    transfersCount = { n ->
        when {
            n % 100 in 11..14 -> "$n пересадок"
            n % 10 == 1 -> "$n пересадка"
            n % 10 in 2..4 -> "$n пересадки"
            else -> "$n пересадок"
        }
    },
    directAlternativeTag = "Прямий",
    tramAlternativeTag = "Трамвай",
    busAlternativeTag = "Автобус",
    lowFloorTag = "Низька підлога",
    activeFiltersBanner = "Активні фільтри поїздки",

    catchComfortable = { w, m -> "Встигнете спокійно (пішки $w хв, запас +$m хв)" },
    catchHurry = { w, d -> "Потрібно прискоритись (пішки $w хв, до рейсу $d хв)" },
    catchTooTight = { d -> "Впритул / не встигнути ($d м)" },
    ticketRecommendationTitle = "Рекомендація квитка",
    timeTicketLabel = { "Часовий $it" },
    estimateMinutes = { "Час у дорозі: ~$it хв" },
    cheaperBadge = "ВИГІДНІШЕ",

    mapAndDetailsTitle = "Деталі маршруту",
    selectRouteFromList = "Оберіть маршрут зі списку результатів",
    pmTilesOffline = "PMTiles • Офлайн",
    baseMap = "Базова карта",
    walkTo = { "Пішки до $it" },
    onRoute = "За маршрутом",
    platformPrefix = "Платформа",

    onboardingSubtitle = "Офлайн-навігатор громадського транспорту Познані без реклами та серверів. Підготуємо офлайн-карту та актуальний розклад ZTM.",
    offlineMapTitle = "Офлайн-карта Познані (.pmtiles)",
    mapSaved = "Карту збережено на пристрої",
    mapSkipped = "Пропущено — карта працюватиме в базовому режимі",
    mapSourceHint = "Джерело: GitHub Releases (офлайн-мапа Познані)",
    skipForNow = "Пропустити поки",
    retry = "Повторити",
    downloadMap = "Завантажити карту",
    gtfsScheduleTitle = "Розклад ZTM Poznań (GTFS)",
    recordsSuffix = { " • $it записів" },
    updateSchedule = "Оновити розклад",
    retryDownload = "Повторити завантаження",
    startTrips = "Почати поїздки",
    goToHome = "На головний екран",
    gtfsStageWaiting = "Очікування завантаження розкладу ZTM Poznań",
    gtfsStageAlreadyLoaded = "Розклад ZTM вже завантажено",
    gtfsStageCheckingGithub = "Перевірка готової бази на GitHub Releases…",
    gtfsStageDownloadingDirect = "Завантаження GTFS ZTM Poznań…",
    gtfsStageFallbackDirect = "GitHub недоступний — завантаження напряму з ZTM Poznań…",
    gtfsStageBuildingGraph = "Побудова швидкого графа RAPTOR…",
    gtfsStageReadyOffline = "Готово до роботи офлайн!",
    mapDownloadFailed = "Не вдалося завантажити poznan.pmtiles",
    gtfsDownloadFailed = "Помилка завантаження розкладу ZTM",

    settingsTitle = "Налаштування",
    appearanceSection = "Додаток",
    languageLabel = "Мова інтерфейсу",
    themeLabel = "Тема оформлення",
    themeSystem = "Системна",
    themeLight = "Світла",
    themeDark = "Темна",
    tripSettingsSection = "Налаштування поїздок",
    routeTypeLabel = "Тип маршруту",
    routeConvenient = "Зручно",
    routeConvenientDesc = "Менше пересадок і піших переходів",
    routeBest = "Найкраще",
    routeBestDesc = "Оптимальний баланс часу та пересадок (за замовч.)",
    routeFastest = "Швидко",
    routeFastestDesc = "Мінімальний час у дорозі",
    avoidTransfers = "Уникати пересадок",
    avoidTransfersDesc = "Віддавати перевагу прямим рейсам",
    transportModesLabel = "Види транспорту",
    modeTram = "Трамвай",
    modeBus = "Автобус",
    modeNight = "Нічні",
    modeRail = "Поїзд / PKM",
    modeSubway = "Метро",
    modeTrolleybus = "Тролейбус",
    modeFerry = "Пором",
    excludeLinesLabel = "Виключити лінії",
    preferredLinesLabel = "Бажані лінії",
    linesInputHint = "Номер лінії (напр. 1, 163)",
    addAction = "Додати",
    excludeBuses = "Виключити автобуси",
    excludeBusesDesc = "Не пропонувати автобусні маршрути",
    excludeZonesLabel = "Виключити тарифні зони",
    lowFloorOnly = "Тільки з низькою підлогою",
    lowFloorOnlyDesc = "Тільки низькопідлоговий транспорт (GTFS)",
    minTransferTimeLabel = "Мінімальний час пересадки",
    minTransferValue = { "$it хв" },
    resetTripSettings = "Скинути налаштування поїздок",
    dataAndMapSection = "Дані та карта",
    openSyncAndMapScreen = "Оновлення розкладу та офлайн-карти",

    timetablesTitle = "Статичні розклади",
    searchLinePlaceholder = "Пошук лінії (напр. 5, 163, 213)…",
    filterAll = "Усі",
    filterTrams = "Трамваї",
    filterBuses = "Автобуси",
    filterNight = "Нічні",
    dayToday = "Сьогодні",
    dayWeekday = "Будні",
    daySaturday = "Субота",
    daySunday = "Нд / Свята",
    directionLabel = "Напрямок",
    stopsOnLineLabel = "Зупинки маршруту",
    departuresForStop = { "Відправлення: $it" },
    noDeparturesThisDay = "Немає відправлень у вибраний день",
    noLinesFound = "Ліній не знайдено",
    hourColumn = "Год",
    minutesColumn = "Хвилини",
    optionalDetourBadge = "опц. заїзд",
    optionalStopNotice = "Зупинка з опціональним заїздом — показані лише рейси, що сюди заїжджають",
    variantDetourLegend = { code, via -> "$code — рейс із заїздом через $via" },
    variantDestinationLegend = { code, dest -> "$code — рейс до $dest" },

    tripHistoryTitle = "Історія поїздок",
    recentStopsTitle = "Нещодавні зупинки",
    addressesSectionTitle = "Адреси",
    onDemandBadge = "ПВ",
    todayLabel = "Сьогодні",
    tomorrowLabel = "Завтра",
    dayAfterTomorrowLabel = "Післязавтра",
    tightTransferWarning = "Коротка пересадка — транспорт може запізнитися або поїхати раніше",
    offlineNoticeBanner = "Немає інтернету — розклад орієнтовний, запізнення не відображаються",
    pickOnMapLabel = "Вибрати на мапі",
    pickThisLocation = "Вибрати цю точку",
    stopsListTab = "Список",
    stopsMapTab = "Мапа",
    clearHistory = "Очистити",

    ulgowyTicketTitle = "Пільговий квиток (Ulgowy 50%)",
    ulgowyTicketDesc = "Знижка 50% на всі квитки та tPortmonetka (ліміт 9 zł замість 18 zł)",
    tariffNormal = "Normalny",
    tariffUlgowy = "Ulgowy -50%",

    navRoute = "Маршрут",
    optionsLabel = "Опції",
    nowLabel = "Зараз",
    departAtLabel = "Відправлення",
    arriveByLabel = "Прибуття",
    planTimeTitle = "Час поїздки",
    doneLabel = "Готово",

    departureOnSchedule = "Відправлення за розкладом",
    departureDelayedBy = { "Відправлення затримується на $it хв" },
    departureEarlyBy = { "Відправлення на $it хв раніше" },
    approxEveryMinutes = { "Відправлення приблизно кожні $it хв" },
    alternativesLabel = "Альтернативи:",
    waitShort = "чекати",
    waitMinutes = { "Чекати $it хв" },
    waitOnly = "Чекати",
    walkAndWait = { w, wt -> "Пройти $w хв і чекати $wt хв" },
    walkMinutesOnly = { "Пройти $it хв" },
    transferSameStop = "Пересадка на тій самій зупинці",
    changePlatformLabel = "Зміна платформи",
    changePlatformAndWait = { w -> "Інша платформа • чекати $w хв" },
    updatedMinSecAgo = { m, sec -> "Оновлено: $m хв $sec сек тому" },
    updatedSecAgo = { sec -> "Оновлено: $sec сек тому" },
    vehicleLateBy = { "Запізнюється на +$it хв" },
    vehicleEarlyBy = { "Випереджає розклад на $it хв" },
    vehicleOnSchedule = "Їде за розкладом",
    ticket24hLabel = "24 год",
    tightFitWarningText = { pure, delay, buf, _, pureLbl, recLbl, price ->
        val extra = if (delay > 0) "+$delay хв запізнення, +$buf хв запасу" else "+$buf хв запасу"
        "Час у дорозі $pure хв ($extra). Квиток $pureLbl впритул — радимо $recLbl ($price)."
    },
    filterRail = "Поїзди",
    railTicketBadgeShort = "Квиток KW / POLREGIO",
    railTicketNoticeWithinPoznan = "На поїзд потрібен окремий квиток KW / POLREGIO (разові квитки ZTM і tPortmonetka в поїзді не діють; діє лише проїзний ZTM у межах Познані)",
    railTicketNoticeOutsidePoznan = "На поїзд за межі Познані потрібен окремий квиток KW / POLREGIO (тариф ZTM не діє)",
    navMap = "Карта",
    liveMapSearchHint = "Лінія (напр. 163, 12)…",
    liveMapHeadingTo = { "Напрямок: $it" },
    liveMapCurrentStop = { "Зупинка: $it" },
    liveMapActiveVehicles = { "На лінії: $it" },
    liveMapNoVehicles = "Немає живих даних транспорту. Перевірте підключення до інтернету.",
    liveMapTapVehicleHint = "Натисніть на автобус або трамвай, щоб побачити маршрут і напрямок",
    walkingPaceLabel = "Темп ходьби",
    paceSlow = "Спокійний",
    paceNormal = "Звичайний",
    paceFast = "Швидкий",
    maxWalkDistanceLabel = "Макс. пішки до зупинки",
    liveRefreshIntervalLabel = "Оновлення GPS транспорту",
    liveRefreshOff = "Вимк",
    secShort = "с",
    autoUpdateScheduleTitle = "Автооновлення розкладу",
    autoUpdateScheduleDesc = "Перевіряти новий розклад ZTM і поїздів при запуску",
    showMapLandmarksTitle = "Значки місць на карті",
    showMapLandmarksDesc = "Показувати університети, парки, вокзали та ТЦ Познані",
    scheduleInfoSummary = { stops, trips, date -> "База: $stops зуп. • $trips рейсів ($date)" },
    mapInfoLoaded = { mb -> "Офлайн-карта Познані: $mb МБ" },
    mapInfoNotDownloaded = "Офлайн-карта не завантажена",
    rebuildGraphCacheAction = "Перезібрати кеш розкладу",
    graphCacheRebuilt = "Кеш розкладу оновлено",
    ext = AppExtendedStrings(
        gpsRequiredTitle = "Потрібна геолокація (GPS)",
        gpsPermissionRequiredBody = "Щоб побудувати маршрут від «Моє місцезнаходження», надайте доступ до геолокації або введіть початкову зупинку вручну.",
        gpsDisabledBody = "Геолокацію вимкнено на пристрої. Увімкніть GPS або введіть початкову зупинку вручну.",
        gpsUnavailableBody = "Не вдалося отримати GPS-координати. Перевірте сигнал GPS або введіть початкову зупинку вручну.",
        enableGpsAction = "Увімкнути GPS",
        enterStartStopManually = "Ввести зупинку вручну",
        openAppSettingsAction = "Налаштування дозволів",
        approachingLabel = "Від'їжджає",
        tripNotificationsSection = "Сповіщення в поїздці",
        tripExitAlertsTitle = "Сповіщення про вихід",
        tripExitAlertsDesc = "Спливаюче попередження перед пересадкою або кінцевою зупинкою",
        tripExitVibrationTitle = "Вібрація при наближенні до зупинки",
        tripExitVibrationDesc = "Подвійний вібросигнал перед виходом із транспорту",
        tripSmartwatchMirrorTitle = "Дублювати на смарт-годинник",
        tripSmartwatchMirrorDesc = "Передавати сповіщення на Wear OS, Mi Band, Zepp і Garmin",
        tripAlertTimingLabel = "Момент спрацьовування",
        tripAlertOneStop = "За 1 зупинку",
        tripAlertTwoStops = "За 2 зупинки",
        finishTripAction = "Завершити",
        aboutSectionTitle = "Про додаток",
        aboutVersionLabel = { v -> "Версія додатка: $v" },
        aboutScheduleUpdatedLabel = { date, feedVer ->
            if (feedVer.isNotBlank()) "База розкладів: $date • версія $feedVer" else "База розкладів: $date"
        },
        aboutDataAttribution = "Розклади та дані реального часу: ZTM Poznań (Otwarte Dane; дані оброблені й адаптовані PyrTransit — 60-денне вікно, спрощення геометрії ліній, розрахунок пересадок та об'єднання із залізницею), Koleje Wielkopolskie, Polregio (дані: PKP Polskie Linie Kolejowe S.A.; GTFS: Mikołaj Kuranowski, mkuran.pl/gtfs). Карти та геодані: © OpenStreetMap contributors (ODbL), Protomaps, MapLibre.",
        aboutDisclaimer = "PyrTransit — незалежний некомерційний проєкт із доступним вихідним кодом (PolyForm Noncommercial 1.0.0), не пов'язаний із ZTM Poznań чи будь-якою іншою компанією.",
        privacyPolicyTitle = "Політика конфіденційності",
        privacyPolicySubtitle = "Без власного сервера, реклами та збору даних (gomania6.github.io)",
        openSourceLicensesTitle = "Ліцензії сторонніх бібліотек",
        openSourceLicensesSubtitle = "Тексти ліцензій і повідомлення NOTICE (Apache 2.0, BSD-2-Clause)",
        openSourceLicensesIntro = "Нижче наведено сторонні бібліотеки та повідомлення NOTICE, включені до збірки застосунку.",
        openSourceLicensesLoading = "Завантаження списку ліцензій…",
        openSourceLicensesMissingAsset = "Файл third_party_licenses.json не згенеровано в цій збірці. Виконайте ./gradlew :app:generateThirdPartyLicenses перед релізною збіркою.",
        settingsMoreCategoriesHeader = "Додатково",
        settingsNotificationsCategoryTitle = "Сповіщення та смарт-годинник",
        settingsNotificationsCategoryDesc = "Попередження про вихід, вібрація, годинник",
        settingsMapLocationCategoryTitle = "Карта і геолокація",
        settingsMapLocationCategoryDesc = "Обмеження FPS карти, GPS та живі дані",
        settingsDataScheduleCategoryTitle = "База розкладів і дані",
        settingsDataScheduleCategoryDesc = "Оновлення GTFS, оффлайн-карта, очищення кешу",
        settingsAppearanceCategoryDesc = "Мова інтерфейсу та тема оформлення",
        settingsAboutCategoryDesc = "Версія, ліцензії ZTM Poznań та OpenStreetMap",
        mapFpsLimitLabel = "Обмеження FPS карти",
        mapFpsOption30 = "30 FPS (Економія батареї)",
        mapFpsOption60 = "60 FPS (Плавно)",
        gpsHighAccuracyTitle = "Точний GPS під час пошуку",
        gpsHighAccuracyDesc = "Максимальна точність геолокації. Якщо вимкнено — збалансований режим економії заряду.",
        forceCheckUpdatesAction = "Перевірити оновлення",
        walkMetersLabel = { m -> "Йти $m м" },
        waitForTransferLabel = "Чекати на пересадку",
        allowRiskyTransfersTitle = "Ризиковані пересадки",
        allowRiskyTransfersDesc = "Дозволити короткі пересадки (1–2 хв) між різними лініями",
        resolvingAddressLabel = "Визначення адреси...",
        mapUpdatedDateLabel = { d -> "Офлайн-карту оновлено: $d" },
        wifiOnlyAutoSyncNote = "Фонові оновлення розкладу й карти виконуються лише через Wi-Fi.",
        updateMapNowAction = "Оновити карту і дані",
        frequentPlacesTitle = "Часті місця",
        recentPlacesTitle = "Недавні місця",
        fitEntireRouteTooltip = "Весь маршрут",
        considerRushHourTrafficTitle = "Враховувати ранкові/вечірні затори",
        considerRushHourTrafficDesc = "Попереджати про затримки автобусів у години пік (Пн–Пт) і ризик зриву коротких пересадок",
        trafficLiveDelayWarning = { minM, maxM -> "Живий затор на ділянці: затримка $minM–$maxM хв за сусідніми рейсами" },
        trafficRushHourWarning = { minM, maxM -> "Можлива затримка $minM–$maxM хв через затори на ділянці" },
        trafficTightTransferRiskWarning = "Високий ризик запізнитися на пересадку через затори (запас < 6 хв)",
        trafficBadgeShort = "Затори",
        trafficSegmentWarningShort = "Можливі затори на ділянці",
        trafficDetailsTitle = "Затори та затримки",
        trafficLiveDetailsMessage = { corridor, maxMin ->
            "Затримка руху на ділянці $corridor: транспорт іде із запізненням до +$maxMin хв"
        },
        trafficRushHourDetailsMessage = { corridor, isEvening, maxMin ->
            val window = if (isEvening) "з 15:00 до 17:45" else "з 07:00 до 09:15"
            "На ділянці $corridor у будні $window зазвичай виникають затори (можлива затримка до +$maxMin хв)"
        },
        ztmAlertsTitle = "Повідомлення ZTM",
        ztmAlertsCount = { "$it актуальних" },
        linesShortPrefix = "лінії:",
        autofillTooltip = "Підставити в пошук",
        languageSystemDefault = "Системна (за замовчуванням)",
        ztmAlertsButtonLabel = "Повідомлення",
        ztmAlertsEmpty = "Актуальних повідомлень ZTM зараз немає",
        ztmAlertOpenWebsite = "Відкрити на ztm.poznan.pl",
        ztmAlertTapLineHint = "Натисніть на номер лінії, щоб відкрити розклад",
        recentLinesTitle = "Нещодавні",
        mapPickerStopBadge = "Зупинка",
        coordinatesFieldLabel = "Координати (широта, довгота)",
        coordinatesFieldHint = "52.406374, 16.925168 або посилання Google Maps",
        placeNameFieldLabel = "Назва мітки (напр.: Дім, Склад, Вхід Б)",
        pasteFromClipboardAction = "Вставити з буфера",
        invalidCoordinatesError = "Невірний формат координат (широта -90..90, довгота -180..180)",
        saveCoordinatesAction = "Зберегти мітку",
        addSavedPlaceTitle = "Нова мітка",
        editSavedPlaceTitle = "Редагувати мітку",
        deleteSavedPlaceAction = "Видалити",
        storageUsageSummary = { db, cache, total -> "База: $db МБ • Кеш: $cache МБ • Усього: $total МБ" },
        mapPinSearchHint = "Адреса, зупинка або координати",
        mapPinMoveHint = "Пересувайте мапу, щоб вибрати точку",
        mapPinJumpToCoords = "Перейти до координат",
        mapPinMyLocationTooltip = "Моє місцезнаходження",
        mapPinSearchTooltip = "Пошук адреси або координат",
        mapPinClipboardNoCoords = "У буфері немає координат",
        viaLabel = "Через",
        viaPlaceholder = "Через зупинку або адресу...",
        addViaTooltip = "Додати проміжну точку",
        removeViaTooltip = "Прибрати проміжну точку",
        favoriteTransfersTitle = "Улюблені пересадки",
        favoriteTransfersCategoryDesc = { active ->
            if (active == 0) "Спрямовані пересадки з вибором платформи на мапі"
            else "Активних зв'язок: $active"
        },
        favoriteTransfersEmptyTitle = "Поки немає улюблених пересадок",
        favoriteTransfersEmptyBody = "Оберіть на мапі конкретну платформу висадки та посадки — маршрутизатор врахує цей перехід лише в потрібному напрямку.",
        addTransferFromMapAction = "Додати з мапи",
        anyTripFromPlatformLabel = "Будь-який рейс з цієї платформи",
        anyTripShortLabel = "Будь-який рейс",
        transferStep1Title = "Крок 1/2: Висадка",
        transferStep2Title = "Крок 2/2: Посадка",
        transferStep1Hint = "Торкніться маркера платформи висадки на мапі",
        transferStep2Hint = "Торкніться маркера платформи посадки (до 1200 м)",
        transferTooFarError = { dist ->
            "Занадто далеко ($dist м). Оберіть платформу в радіусі до 1200 м."
        },
        transferNextStepAction = "Далі: обрати посадку",
        transferSaveAction = "Зберегти пересадку",
        transferWalkBadge = { mins, meters -> "🚶 $mins хв ($meters м)" },
        transferSearchStopHint = "Знайти зупинку на мапі...",
        transferPlatformPrefix = "Платформа",
        transferChangeStep1Action = "Змінити",
        transferAlightFromLabel = "Висадка",
        transferBoardToLabel = "Посадка",
        transferLoadingPlatforms = "Завантаження платформ..."
    )
)

private val PolishStrings = AppStrings(
    appName = "PyrTransit",
    back = "Wstecz",
    close = "Zamknij",
    refresh = "Odśwież",
    clear = "Wyczyść",
    reset = "Resetuj",
    settings = "Ustawienia",
    timetables = "Rozkłady",
    syncAndMap = "Synchronizacja i mapa",
    minShort = "min",
    hourShort = "h",
    localeTag = "pl",
    saveLabel = "Zapisz",
    cancelLabel = "Anuluj",
    resetLabel = "Resetuj",
    metersShort = "m",
    stopsShort = "przyst.",
    platformsShort = "per.",
    zonePrefix = "Strefa",
    zonesPrefix = "Strefy",
    myLocation = "Moja lokalizacja",
    myLocationGps = "Moja lokalizacja (GPS)",

    pointALabel = "Punkt A (Skąd)",
    pointBLabel = "Punkt B (Dokąd)",
    chooseStopPlaceholder = "Wybierz przystanek…",
    swapTooltip = "Zamień Punkt A i B",
    resetToGpsTooltip = "Użyj GPS",
    buildRoute = "Wyznacz trasę",
    quickRoutesTitle = "Szybkie trasy",
    quickRoutesHint = "Dotknij, aby wyszukać • Przytrzymaj, aby zmienić przystanek",
    quickHome = "Dom",
    quickCenter = "Centrum",
    quickWork = "Praca",
    setStopPlaceholder = "Ustaw…",
    nearbyStopsTitle = "Najbliższe przystanki",
    poznanCenter = "Centrum Poznania",
    scheduleNotLoadedTitle = "Rozkład ZTM nie został jeszcze pobrany",
    scheduleNotLoadedBody = "Otwórz synchronizację, aby pobrać rozkład ZTM Poznań i mapę offline.",
    openSync = "Otwórz synchronizację",
    searchingNearby = "Szukamy najbliższych przystanków i odjazdów…",
    noUpcomingDepartures = "Brak odjazdów w ciągu najbliższych 90 min",
    stopForSlotTitle = { "Adres lub przystanek dla «$it»" },
    searchStopPlaceholder = "Ulica, numer lub przystanek…",
    mergedPlatformsSuffix = { " • połączono $it per." },
    favoriteTooltip = "Ulubione",
    walkApprox = { d, m -> "$d m • pieszo ~$m min" },
    onSchedule = "Wg rozkładu",

    departingCaption = "Za",
    departingNow = "<1 min",
    inMinutes = { "za $it min" },
    departedMinutesAgo = { "$it min temu" },
    departedLabel = "Odjechał",
    delayLate = { "+$it min opóźnienia" },
    delayEarly = { "$it min wcześniej" },

    routeSearchTitle = "Wyszukiwanie trasy",
    foundVariantsMeta = { n ->
        val mod100 = n % 100
        val mod10 = n % 10
        when {
            n == 1 -> "Znaleziono 1 połączenie"
            mod100 in 12..14 -> "Znaleziono $n połączeń"
            mod10 in 2..4 -> "Znaleziono $n połączenia"
            else -> "Znaleziono $n połączeń"
        }
    },
    recalculate = "Przelicz",
    tripFiltersTooltip = "Ustawienia podróży",
    loadEarlierDeparted = "Pokaż wcześniejsze (już odjechały)",
    loadLaterRoutes = "Pokaż późniejsze",
    loadingEarlier = "Szukam wcześniejszych połączeń…",
    loadingLater = "Szukam późniejszych połączeń…",
    noEarlierRoutes = "Nie znaleziono wcześniejszych połączeń",
    noLaterRoutes = "Nie znaleziono późniejszych połączeń",
    noRoutesFound = "Nie znaleziono połączeń. Spróbuj zmienić ustawienia podróży.",
    tooCloseWalkHint = { m, min -> "Cel jest bardzo blisko (~$m m) — szybciej dojdziesz pieszo (~$min min)." },
    scheduleNotLoadedError = "Brak rozkładu ZTM. Wykonaj synchronizację.",
    directTrip = "Bezpośrednie",
    transfersCount = { n ->
        when {
            n == 1 -> "1 przesiadka"
            n % 100 in 12..14 -> "$n przesiadek"
            n % 10 in 2..4 -> "$n przesiadki"
            else -> "$n przesiadek"
        }
    },
    directAlternativeTag = "Bezpośrednio",
    tramAlternativeTag = "Tramwaj",
    busAlternativeTag = "Autobus",
    lowFloorTag = "Niskopodłogowy",
    activeFiltersBanner = "Aktywne filtry podróży",

    catchComfortable = { w, m -> "Zdążysz spokojnie (pieszo $w min, zapas +$m min)" },
    catchHurry = { w, d -> "Przyspiesz (pieszo $w min, odjazd za $d min)" },
    catchTooTight = { d -> "Na styk / trudno zdążyć ($d m)" },
    ticketRecommendationTitle = "Rekomendacja biletu",
    timeTicketLabel = { "Czasowy $it" },
    estimateMinutes = { "Czas jazdy: ~$it min" },
    cheaperBadge = "TANIEJ",

    mapAndDetailsTitle = "Szczegóły trasy",
    selectRouteFromList = "Wybierz trasę z listy wyników",
    pmTilesOffline = "PMTiles • Offline",
    baseMap = "Mapa bazowa",
    walkTo = { "Pieszo do $it" },
    onRoute = "Na trasie",
    platformPrefix = "Peron",

    onboardingSubtitle = "Nawigator komunikacji miejskiej Poznania offline, bez reklam i serwerów. Przygotujemy mapę offline i aktualny rozkład ZTM.",
    offlineMapTitle = "Mapa offline Poznania (.pmtiles)",
    mapSaved = "Mapa zapisana na urządzeniu",
    mapSkipped = "Pominięto — mapa będzie działać w trybie bazowym",
    mapSourceHint = "Źródło: GitHub Releases (mapa offline Poznania)",
    skipForNow = "Pomiń na razie",
    retry = "Ponów",
    downloadMap = "Pobierz mapę",
    gtfsScheduleTitle = "Rozkład ZTM Poznań (GTFS)",
    recordsSuffix = { " • $it rekordów" },
    updateSchedule = "Aktualizuj rozkład",
    retryDownload = "Ponów pobieranie",
    startTrips = "Rozpocznij podróże",
    goToHome = "Przejdź do ekranu głównego",
    gtfsStageWaiting = "Oczekiwanie na pobranie rozkładu ZTM Poznań",
    gtfsStageAlreadyLoaded = "Rozkład ZTM jest już pobrany",
    gtfsStageCheckingGithub = "Sprawdzanie gotowej bazy na GitHub Releases…",
    gtfsStageDownloadingDirect = "Pobieranie GTFS ZTM Poznań…",
    gtfsStageFallbackDirect = "GitHub niedostępny — pobieranie bezpośrednio z ZTM Poznań…",
    gtfsStageBuildingGraph = "Budowanie szybkiego grafu RAPTOR…",
    gtfsStageReadyOffline = "Gotowe do pracy offline!",
    mapDownloadFailed = "Nie udało się pobrać poznan.pmtiles",
    gtfsDownloadFailed = "Błąd pobierania rozkładu ZTM",

    settingsTitle = "Ustawienia",
    appearanceSection = "Aplikacja",
    languageLabel = "Język interfejsu",
    themeLabel = "Motyw",
    themeSystem = "Systemowy",
    themeLight = "Jasny",
    themeDark = "Ciemny",
    tripSettingsSection = "Ustawienia podróży",
    routeTypeLabel = "Typ trasy",
    routeConvenient = "Wygodna",
    routeConvenientDesc = "Mniej przesiadek i dojść pieszych",
    routeBest = "Najlepsza",
    routeBestDesc = "Optymalny balans czasu i przesiadek (domyślnie)",
    routeFastest = "Najszybsza",
    routeFastestDesc = "Najkrótszy czas przejazdu",
    avoidTransfers = "Unikaj przesiadek",
    avoidTransfersDesc = "Preferuj połączenia bezpośrednie",
    transportModesLabel = "Środki transportu",
    modeTram = "Tramwaj",
    modeBus = "Autobus",
    modeNight = "Nocne",
    modeRail = "Pociąg / PKM",
    modeSubway = "Metro",
    modeTrolleybus = "Trolejbus",
    modeFerry = "Prom",
    excludeLinesLabel = "Wyklucz linie",
    preferredLinesLabel = "Preferowane linie",
    linesInputHint = "Numer linii (np. 1, 163)",
    addAction = "Dodaj",
    excludeBuses = "Wyklucz autobusy",
    excludeBusesDesc = "Nie pokazuj tras autobusowych",
    excludeZonesLabel = "Wyklucz strefy taryfowe",
    lowFloorOnly = "Tylko niskopodłogowe",
    lowFloorOnlyDesc = "Tylko pojazdy niskopodłogowe (GTFS)",
    minTransferTimeLabel = "Minimalny czas na przesiadkę",
    minTransferValue = { "$it min" },
    resetTripSettings = "Resetuj ustawienia podróży",
    dataAndMapSection = "Dane i mapa",
    openSyncAndMapScreen = "Aktualizacja rozkładu i mapy offline",

    timetablesTitle = "Rozkłady statyczne",
    searchLinePlaceholder = "Szukaj linii (np. 5, 163, 213)…",
    filterAll = "Wszystkie",
    filterTrams = "Tramwaje",
    filterBuses = "Autobusy",
    filterNight = "Nocne",
    dayToday = "Dzisiaj",
    dayWeekday = "Roboczy",
    daySaturday = "Sobota",
    daySunday = "Ndz / Św.",
    directionLabel = "Kierunek",
    stopsOnLineLabel = "Przystanki na trasie",
    departuresForStop = { "Odjazdy: $it" },
    noDeparturesThisDay = "Brak odjazdów w wybranym dniu",
    noLinesFound = "Nie znaleziono linii",
    hourColumn = "Godz.",
    minutesColumn = "Minuty",
    optionalDetourBadge = "kurs wariantowy",
    optionalStopNotice = "Przystanek obsługiwany wybranymi kursami wariantowymi",
    variantDetourLegend = { code, via -> "$code — kurs z wjazdem kieszeniowym przez $via" },
    variantDestinationLegend = { code, dest -> "$code — kurs skrócony / kierunek $dest" },

    tripHistoryTitle = "Historia podróży",
    recentStopsTitle = "Ostatnie przystanki",
    addressesSectionTitle = "Adresy",
    onDemandBadge = "NŻ",
    todayLabel = "Dziś",
    tomorrowLabel = "Jutro",
    dayAfterTomorrowLabel = "Pojutrze",
    tightTransferWarning = "Krótka przesiadka — pojazd może się spóźnić lub odjechać wcześniej",
    offlineNoticeBanner = "Brak internetu — rozkład orientacyjny, opóźnienia nie są widoczne",
    pickOnMapLabel = "Wybierz na mapie",
    pickThisLocation = "Wybierz ten punkt",
    stopsListTab = "Lista",
    stopsMapTab = "Mapa",
    clearHistory = "Wyczyść",

    ulgowyTicketTitle = "Bilet ulgowy (50%)",
    ulgowyTicketDesc = "Zniżka 50% na bilety czasowe i tPortmonetkę (limit 9 zł zamiast 18 zł)",
    tariffNormal = "Normalny",
    tariffUlgowy = "Ulgowy -50%",

    navRoute = "Trasa",
    optionsLabel = "Opcje",
    nowLabel = "Teraz",
    departAtLabel = "Odjazd",
    arriveByLabel = "Przyjazd",
    planTimeTitle = "Czas podróży",
    doneLabel = "Gotowe",

    departureOnSchedule = "Odjazd zgodnie z rozkładem",
    departureDelayedBy = { "Odjazd opóźniony o $it min" },
    departureEarlyBy = { "Odjazd $it min wcześniej" },
    approxEveryMinutes = { "Odjazd mniej więcej co $it min" },
    alternativesLabel = "Alternatywy:",
    waitShort = "czekaj",
    waitMinutes = { "Czekaj $it min" },
    waitOnly = "Czekaj",
    walkAndWait = { w, wt -> "Idź $w min i czekaj $wt min" },
    walkMinutesOnly = { "Idź $it min" },
    transferSameStop = "Przesiadka na tym samym przystanku",
    changePlatformLabel = "Zmiana peronu",
    changePlatformAndWait = { w -> "Inny peron • czekać $w min" },
    updatedMinSecAgo = { m, sec -> "Zaktualizowano: $m min $sec s temu" },
    updatedSecAgo = { sec -> "Zaktualizowano: $sec s temu" },
    vehicleLateBy = { "Opóźnienie +$it min" },
    vehicleEarlyBy = { "Przyspieszenie $it min" },
    vehicleOnSchedule = "Jedzie zgodnie z rozkładem",
    ticket24hLabel = "24 godz.",
    tightFitWarningText = { pure, delay, buf, _, pureLbl, recLbl, price ->
        val extra = if (delay > 0) "+$delay min opóźnienia, +$buf min bufora" else "+$buf min bufora"
        "Czas jazdy $pure min ($extra). Bilet $pureLbl jest na styk — zalecamy $recLbl ($price)."
    },
    filterRail = "Pociągi",
    railTicketBadgeShort = "Bilet KW / POLREGIO",
    railTicketNoticeWithinPoznan = "Na pociąg potrzebny jest osobny bilet KW / POLREGIO (jednorazowe bilety ZTM i tPortmonetka nie obowiązują w pociągu; obowiązuje wyłącznie bilet okresowy ZTM w granicach Poznania)",
    railTicketNoticeOutsidePoznan = "Na pociąg poza granice Poznania potrzebny jest osobny bilet KW / POLREGIO (taryfa ZTM nie obowiązuje)",
    navMap = "Mapa",
    liveMapSearchHint = "Linia (np. 163, 12)…",
    liveMapHeadingTo = { "Kierunek: $it" },
    liveMapCurrentStop = { "Przystanek: $it" },
    liveMapActiveVehicles = { "Na trasie: $it" },
    liveMapNoVehicles = "Brak danych na żywo. Sprawdź połączenie z internetem.",
    liveMapTapVehicleHint = "Dotknij autobus lub tramwaj, aby zobaczyć trasę i kierunek",
    walkingPaceLabel = "Tempo marszu",
    paceSlow = "Spokojne",
    paceNormal = "Normalne",
    paceFast = "Szybkie",
    maxWalkDistanceLabel = "Maks. dojście pieszo",
    liveRefreshIntervalLabel = "Odświeżanie GPS pojazdów",
    liveRefreshOff = "Wył.",
    secShort = "s",
    autoUpdateScheduleTitle = "Autoaktualizacja rozkładu",
    autoUpdateScheduleDesc = "Sprawdzaj nowe rozkłady ZTM i pociągów przy starcie",
    showMapLandmarksTitle = "Punkty orientacyjne na mapie",
    showMapLandmarksDesc = "Pokazuj uczelnie, parki, dworce i galerie Poznania",
    scheduleInfoSummary = { stops, trips, date -> "Baza: $stops przyst. • $trips kursów ($date)" },
    mapInfoLoaded = { mb -> "Mapa offline Poznania: $mb MB" },
    mapInfoNotDownloaded = "Mapa offline niepobrana",
    rebuildGraphCacheAction = "Przebuduj pamięć podręczną rozkładu",
    graphCacheRebuilt = "Pamięć podręczna odświeżona",
    ext = AppExtendedStrings(
        gpsRequiredTitle = "Wymagana lokalizacja (GPS)",
        gpsPermissionRequiredBody = "Aby wyznaczyć trasę z „Moja lokalizacja”, przyznaj dostęp do GPS lub wpisz przystanek początkowy ręcznie.",
        gpsDisabledBody = "Lokalizacja w telefonie jest wyłączona. Włącz GPS lub wpisz przystanek początkowy ręcznie.",
        gpsUnavailableBody = "Nie udało się ustalić pozycji GPS. Sprawdź sygnał lub wpisz przystanek początkowy ręcznie.",
        enableGpsAction = "Włącz GPS",
        enterStartStopManually = "Wpisz przystanek ręcznie",
        openAppSettingsAction = "Ustawienia uprawnień",
        approachingLabel = "Odjeżdża",
        tripNotificationsSection = "Powiadomienia w podróży",
        tripExitAlertsTitle = "Powiadomienia o wysiadaniu",
        tripExitAlertsDesc = "Alert przed przesiadką lub przystankiem docelowym",
        tripExitVibrationTitle = "Wibracja przed przystankiem",
        tripExitVibrationDesc = "Podwójna wibracja przed wyjściem z pojazdu",
        tripSmartwatchMirrorTitle = "Dubluj na smartwatch",
        tripSmartwatchMirrorDesc = "Przesyłaj powiadomienia na Wear OS, Mi Band, Zepp i Garmin",
        tripAlertTimingLabel = "Moment powiadomienia",
        tripAlertOneStop = "1 przystanek przed",
        tripAlertTwoStops = "2 przystanki przed",
        finishTripAction = "Zakończ",
        aboutSectionTitle = "O aplikacji",
        aboutVersionLabel = { v -> "Wersja aplikacji: $v" },
        aboutScheduleUpdatedLabel = { date, feedVer ->
            if (feedVer.isNotBlank()) "Baza rozkładów: $date • wersja $feedVer" else "Baza rozkładów: $date"
        },
        aboutDataAttribution = "Rozkłady jazdy i dane czasu rzeczywistego: ZTM Poznań (Otwarte Dane; dane przetworzone i dostosowane przez PyrTransit — okno 60 dni, uproszczenie geometrii tras, czasy przesiadek i połączenie z koleją), Koleje Wielkopolskie, Polregio (dane: PKP Polskie Linie Kolejowe S.A.; GTFS: Mikołaj Kuranowski, mkuran.pl/gtfs). Mapy i geodane: © OpenStreetMap contributors (ODbL), Protomaps, MapLibre.",
        aboutDisclaimer = "PyrTransit to niezależny, niekomercyjny projekt z dostępnym kodem źródłowym (PolyForm Noncommercial 1.0.0), niezwiązany z ZTM Poznań ani żadną inną firmą.",
        privacyPolicyTitle = "Polityka prywatności",
        privacyPolicySubtitle = "Brak własnego serwera, reklam i zbierania danych (gomania6.github.io)",
        openSourceLicensesTitle = "Licencje bibliotek zewnętrznych",
        openSourceLicensesSubtitle = "Teksty licencji i noty NOTICE (Apache 2.0, BSD-2-Clause)",
        openSourceLicensesIntro = "Poniżej znajdują się biblioteki zewnętrzne oraz wymagane noty NOTICE zawarte w tej wersji aplikacji.",
        openSourceLicensesLoading = "Wczytywanie licencji…",
        openSourceLicensesMissingAsset = "Plik third_party_licenses.json nie został wygenerowany w tej kompilacji. Uruchom ./gradlew :app:generateThirdPartyLicenses przed budową wydania.",
        settingsMoreCategoriesHeader = "Więcej",
        settingsNotificationsCategoryTitle = "Powiadomienia i smartwatch",
        settingsNotificationsCategoryDesc = "Alerty wysiadania, wibracje, dublowanie na zegarek",
        settingsMapLocationCategoryTitle = "Mapa i lokalizacja",
        settingsMapLocationCategoryDesc = "Limit FPS mapy, zachowanie GPS i dane na żywo",
        settingsDataScheduleCategoryTitle = "Baza rozkładów i dane",
        settingsDataScheduleCategoryDesc = "Aktualizacja GTFS, mapa offline, pamięć podręczna",
        settingsAppearanceCategoryDesc = "Język interfejsu i motyw kolorów",
        settingsAboutCategoryDesc = "Wersja, licencje ZTM Poznań i OpenStreetMap",
        mapFpsLimitLabel = "Limit FPS mapy",
        mapFpsOption30 = "30 FPS (Oszczędzanie baterii)",
        mapFpsOption60 = "60 FPS (Płynnie)",
        gpsHighAccuracyTitle = "Dokładny GPS przy wyszukiwaniu",
        gpsHighAccuracyDesc = "Maksymalna dokładność lokalizacji. Gdy wyłączone — tryb zrównoważony oszczędzania baterii.",
        forceCheckUpdatesAction = "Sprawdź aktualizacje",
        walkMetersLabel = { m -> "Idź $m m" },
        waitForTransferLabel = "Czekaj na przesiadkę",
        allowRiskyTransfersTitle = "Ryzykowne przesiadki",
        allowRiskyTransfersDesc = "Zezwalaj na krótkie przesiadki (1–2 min) między różnymi liniami",
        resolvingAddressLabel = "Ustalanie adresu...",
        mapUpdatedDateLabel = { d -> "Mapa offline zaktualizowana: $d" },
        wifiOnlyAutoSyncNote = "Automatyczne aktualizacje rozkładu i mapy w tle działają wyłącznie przez Wi-Fi.",
        updateMapNowAction = "Zaktualizuj mapę i dane",
        frequentPlacesTitle = "Częste miejsca",
        recentPlacesTitle = "Ostatnie miejsca",
        fitEntireRouteTooltip = "Cała trasa",
        considerRushHourTrafficTitle = "Uwzględniaj korki w godzinach szczytu",
        considerRushHourTrafficDesc = "Ostrzegaj przed opóźnieniami autobusów (Pn–Pt) i ryzykiem utraty krótkiej przesiadki",
        trafficLiveDelayWarning = { minM, maxM -> "Korek na żywo: opóźnienie $minM–$maxM min na tym odcinku" },
        trafficRushHourWarning = { minM, maxM -> "Możliwe opóźnienie $minM–$maxM min z powodu korków na odcinku" },
        trafficTightTransferRiskWarning = "Wysokie ryzyko spóźnienia na przesiadkę przez korki (zapas < 6 min)",
        trafficBadgeShort = "Korki",
        trafficSegmentWarningShort = "Możliwe korki na odcinku",
        trafficDetailsTitle = "Korki i opóźnienia",
        trafficLiveDetailsMessage = { corridor, maxMin ->
            "Utrudnienia w ruchu na odcinku $corridor: pojazdy mają opóźnienie do +$maxMin min"
        },
        trafficRushHourDetailsMessage = { corridor, isEvening, maxMin ->
            val window = if (isEvening) "od 15:00 do 17:45" else "od 07:00 do 09:15"
            "Na odcinku $corridor w dni robocze $window zwykle tworzą się korki (możliwe opóźnienie do +$maxMin min)"
        },
        ztmAlertsTitle = "Komunikaty ZTM",
        ztmAlertsCount = { "$it aktualnych" },
        linesShortPrefix = "linie:",
        autofillTooltip = "Wstaw do wyszukiwarki",
        languageSystemDefault = "Systemowy (domyślny)",
        ztmAlertsButtonLabel = "Komunikaty",
        ztmAlertsEmpty = "Brak aktualnych komunikatów ZTM",
        ztmAlertOpenWebsite = "Otwórz na ztm.poznan.pl",
        ztmAlertTapLineHint = "Dotknij numeru linii, aby otworzyć rozkład",
        recentLinesTitle = "Ostatnie",
        mapPickerStopBadge = "Przystanek",
        coordinatesFieldLabel = "Współrzędne (szer., dług.)",
        coordinatesFieldHint = "52.406374, 16.925168 lub link Google Maps",
        placeNameFieldLabel = "Nazwa miejsca (np. Dom, Magazyn, Wejście B)",
        pasteFromClipboardAction = "Wklej ze schowka",
        invalidCoordinatesError = "Nieprawidłowe współrzędne (szer. -90..90, dług. -180..180)",
        saveCoordinatesAction = "Zapisz miejsce",
        addSavedPlaceTitle = "Nowe miejsce",
        editSavedPlaceTitle = "Edytuj miejsce",
        deleteSavedPlaceAction = "Usuń",
        storageUsageSummary = { db, cache, total -> "Baza: $db MB • Cache: $cache MB • Razem: $total MB" },
        mapPinSearchHint = "Adres, przystanek lub współrzędne",
        mapPinMoveHint = "Przesuń mapę, aby wybrać punkt",
        mapPinJumpToCoords = "Przejdź do współrzędnych",
        mapPinMyLocationTooltip = "Moja lokalizacja",
        mapPinSearchTooltip = "Szukaj adresu lub współrzędnych",
        mapPinClipboardNoCoords = "Brak współrzędnych w schowku",
        viaLabel = "Przez",
        viaPlaceholder = "Przez przystanek lub adres...",
        addViaTooltip = "Dodaj punkt pośredni",
        removeViaTooltip = "Usuń punkt pośredni",
        favoriteTransfersTitle = "Ulubione przesiadki",
        favoriteTransfersCategoryDesc = { active ->
            if (active == 0) "Kierunkowe przesiadki z wyborem słupka na mapie"
            else "Aktywnych połączeń: $active"
        },
        favoriteTransfersEmptyTitle = "Brak ulubionych przesiadek",
        favoriteTransfersEmptyBody = "Wskaż na mapie konkretny słupek wysiadania i wsiadania — silnik uwzględni to przejście tylko w wybranym kierunku.",
        addTransferFromMapAction = "Dodaj z mapy",
        anyTripFromPlatformLabel = "Dowolny kurs z tego przystanku",
        anyTripShortLabel = "Dowolny kurs",
        transferStep1Title = "Krok 1/2: Wysiadanie",
        transferStep2Title = "Krok 2/2: Wsiadanie",
        transferStep1Hint = "Kliknij znacznik słupka wysiadania na mapie",
        transferStep2Hint = "Kliknij znacznik słupka wsiadania (do 1200 m)",
        transferTooFarError = { dist ->
            "Za daleko ($dist m). Wybierz przystanek w promieniu do 1200 m."
        },
        transferNextStepAction = "Dalej: wybierz wsiadanie",
        transferSaveAction = "Zapisz przesiadkę",
        transferWalkBadge = { mins, meters -> "🚶 $mins min ($meters m)" },
        transferSearchStopHint = "Znajdź przystanek na mapie...",
        transferPlatformPrefix = "Słupek",
        transferChangeStep1Action = "Zmień",
        transferAlightFromLabel = "Wysiadanie",
        transferBoardToLabel = "Wsiadanie",
        transferLoadingPlatforms = "Ładowanie przystanków..."
    )
)

/**
 * Польская локаль с пасхалками на познаньском диалекте (*gwara poznańska*),
 * активируемая при выборе стиля оформления [AppVisualStyle.BIMBA_BUS].
 */
private val PolishBimbaBusStrings = PolishStrings.copy(
    quickHome = "Chata",
    quickCenter = "Fyrtel",
    departingNow = "Zaraz bydzie!",
    noRoutesFound = "Tej, nic nie jedzie! Spróbuj zmienić ustawienia podróży.",
    tramAlternativeTag = "Bimba",
    ticketRecommendationTitle = "Bejmy • Rekomendacja biletu",
    modeTram = "Bimba",
    filterTrams = "Bimby",
    ext = PolishStrings.ext.copy(
        approachingLabel = "Zaraz bydzie!",
        trafficBadgeShort = "Zator"
    )
)

private val EnglishStrings = AppStrings(
    appName = "PyrTransit",
    back = "Back",
    close = "Close",
    refresh = "Refresh",
    clear = "Clear",
    reset = "Reset",
    settings = "Settings",
    timetables = "Timetables",
    syncAndMap = "Sync & Map",
    minShort = "min",
    hourShort = "h",
    localeTag = "en",
    saveLabel = "Save",
    cancelLabel = "Cancel",
    resetLabel = "Reset",
    metersShort = "m",
    stopsShort = "stops",
    platformsShort = "plat.",
    zonePrefix = "Zone",
    zonesPrefix = "Zones",
    myLocation = "My location",
    myLocationGps = "My location (GPS)",

    pointALabel = "Point A (From)",
    pointBLabel = "Point B (To)",
    chooseStopPlaceholder = "Choose a stop…",
    swapTooltip = "Swap A and B",
    resetToGpsTooltip = "Reset to GPS",
    buildRoute = "Find route",
    quickRoutesTitle = "Quick routes",
    quickRoutesHint = "Tap to route • Long-press to change stop",
    quickHome = "Home",
    quickCenter = "Center",
    quickWork = "Work",
    setStopPlaceholder = "Set…",
    nearbyStopsTitle = "Nearby stops",
    poznanCenter = "Poznań Center",
    scheduleNotLoadedTitle = "ZTM schedule not loaded yet",
    scheduleNotLoadedBody = "Open sync to download the ZTM Poznań schedule and offline map.",
    openSync = "Open sync",
    searchingNearby = "Searching nearby stops and departures…",
    noUpcomingDepartures = "No departures in the next 90 min",
    stopForSlotTitle = { "Address or stop for \"$it\"" },
    searchStopPlaceholder = "Street, house or stop…",
    mergedPlatformsSuffix = { " • $it platforms merged" },
    favoriteTooltip = "Favorite",
    walkApprox = { d, m -> "$d m • walk ~$m min" },
    onSchedule = "Scheduled",

    departingCaption = "In",
    departingNow = "<1 min",
    inMinutes = { "in $it min" },
    departedMinutesAgo = { "$it min ago" },
    departedLabel = "Departed",
    delayLate = { "+$it min delay" },
    delayEarly = { "$it min early" },

    routeSearchTitle = "Route search",
    foundVariantsMeta = { n -> if (n == 1) "Found 1 route" else "Found $n routes" },
    recalculate = "Recalculate",
    tripFiltersTooltip = "Trip settings",
    loadEarlierDeparted = "Show earlier (already departed)",
    loadLaterRoutes = "Show later",
    loadingEarlier = "Loading earlier departures…",
    loadingLater = "Loading later departures…",
    noEarlierRoutes = "No earlier departures found",
    noLaterRoutes = "No later departures found",
    noRoutesFound = "No routes found. Try adjusting your trip filters.",
    tooCloseWalkHint = { m, min -> "Destination is nearby (~$m m) — it's faster to walk (~$min min)." },
    scheduleNotLoadedError = "ZTM schedule is not loaded. Please sync first.",
    directTrip = "Direct",
    transfersCount = { n -> if (n == 1) "1 transfer" else "$n transfers" },
    directAlternativeTag = "Direct",
    tramAlternativeTag = "Tram",
    busAlternativeTag = "Bus",
    lowFloorTag = "Low-floor",
    activeFiltersBanner = "Trip filters active",

    catchComfortable = { w, m -> "Plenty of time (walk $w min, +$m min spare)" },
    catchHurry = { w, d -> "Hurry up (walk $w min, leaves in $d min)" },
    catchTooTight = { d -> "Too tight / may miss ($d m)" },
    ticketRecommendationTitle = "Ticket recommendation",
    timeTicketLabel = { "Time ticket $it" },
    estimateMinutes = { "Ride time: ~$it min" },
    cheaperBadge = "CHEAPER",

    mapAndDetailsTitle = "Route details",
    selectRouteFromList = "Select a route from results",
    pmTilesOffline = "PMTiles • Offline",
    baseMap = "Base map",
    walkTo = { "Walk to $it" },
    onRoute = "On route",
    platformPrefix = "Platform",

    onboardingSubtitle = "Offline-first public transit navigator for Poznań with no ads or backend servers. Let's set up your offline map and ZTM schedule.",
    offlineMapTitle = "Poznań Offline Map (.pmtiles)",
    mapSaved = "Map saved on device",
    mapSkipped = "Skipped — map will run in basic mode",
    mapSourceHint = "Source: GitHub Releases (Poznań offline map)",
    skipForNow = "Skip for now",
    retry = "Retry",
    downloadMap = "Download map",
    gtfsScheduleTitle = "ZTM Poznań Schedule (GTFS)",
    recordsSuffix = { " • $it rows" },
    updateSchedule = "Update schedule",
    retryDownload = "Retry download",
    startTrips = "Start navigating",
    goToHome = "Go to home",
    gtfsStageWaiting = "Waiting to download ZTM Poznań schedule",
    gtfsStageAlreadyLoaded = "ZTM schedule is already loaded",
    gtfsStageCheckingGithub = "Checking prebuilt schedule on GitHub Releases…",
    gtfsStageDownloadingDirect = "Downloading ZTM Poznań GTFS…",
    gtfsStageFallbackDirect = "GitHub unavailable — downloading directly from ZTM Poznań…",
    gtfsStageBuildingGraph = "Building fast RAPTOR graph…",
    gtfsStageReadyOffline = "Ready for offline use!",
    mapDownloadFailed = "Failed to download poznan.pmtiles",
    gtfsDownloadFailed = "Failed to download ZTM schedule",

    settingsTitle = "Settings",
    appearanceSection = "App",
    languageLabel = "Language",
    themeLabel = "Theme",
    themeSystem = "System",
    themeLight = "Light",
    themeDark = "Dark",
    tripSettingsSection = "Trip settings",
    routeTypeLabel = "Route optimization",
    routeConvenient = "Convenient",
    routeConvenientDesc = "Fewer transfers and less walking",
    routeBest = "Best",
    routeBestDesc = "Balanced time and transfers (default)",
    routeFastest = "Fastest",
    routeFastestDesc = "Shortest travel time",
    avoidTransfers = "Avoid transfers",
    avoidTransfersDesc = "Prefer direct connections",
    transportModesLabel = "Transport types",
    modeTram = "Tram",
    modeBus = "Bus",
    modeNight = "Night",
    modeRail = "Train / PKM",
    modeSubway = "Subway",
    modeTrolleybus = "Trolleybus",
    modeFerry = "Ferry",
    excludeLinesLabel = "Exclude lines",
    preferredLinesLabel = "Preferred lines",
    linesInputHint = "Line number (e.g. 1, 163)",
    addAction = "Add",
    excludeBuses = "Exclude buses",
    excludeBusesDesc = "Do not suggest bus routes",
    excludeZonesLabel = "Exclude fare zones",
    lowFloorOnly = "Low-floor only",
    lowFloorOnlyDesc = "Wheelchair-accessible vehicles only (GTFS)",
    minTransferTimeLabel = "Minimum transfer time",
    minTransferValue = { "$it min" },
    resetTripSettings = "Reset trip settings",
    dataAndMapSection = "Data & Map",
    openSyncAndMapScreen = "Update schedule & offline map",

    timetablesTitle = "Static timetables",
    searchLinePlaceholder = "Search line (e.g. 5, 163, 213)…",
    filterAll = "All",
    filterTrams = "Trams",
    filterBuses = "Buses",
    filterNight = "Night",
    dayToday = "Today",
    dayWeekday = "Weekday",
    daySaturday = "Saturday",
    daySunday = "Sun / Hol.",
    directionLabel = "Direction",
    stopsOnLineLabel = "Stops on line",
    departuresForStop = { "Departures: $it" },
    noDeparturesThisDay = "No departures on selected day",
    noLinesFound = "No lines found",
    hourColumn = "Hour",
    minutesColumn = "Minutes",
    optionalDetourBadge = "variant stop",
    optionalStopNotice = "Optional stop — only variant trips serving this stop are shown",
    variantDetourLegend = { code, via -> "$code — trip via $via" },
    variantDestinationLegend = { code, dest -> "$code — trip to $dest" },

    tripHistoryTitle = "Trip history",
    recentStopsTitle = "Recent stops",
    addressesSectionTitle = "Addresses",
    onDemandBadge = "REQ",
    todayLabel = "Today",
    tomorrowLabel = "Tomorrow",
    dayAfterTomorrowLabel = "In 2 days",
    tightTransferWarning = "Tight transfer — vehicle may be delayed or depart early",
    offlineNoticeBanner = "Offline mode — static schedule only, live delays unavailable",
    pickOnMapLabel = "Pick on map",
    pickThisLocation = "Choose this location",
    stopsListTab = "List",
    stopsMapTab = "Map",
    clearHistory = "Clear",

    ulgowyTicketTitle = "Reduced ticket (Ulgowy 50%)",
    ulgowyTicketDesc = "50% discount on time tickets & tPortmonetka (cap 9 zł instead of 18 zł)",
    tariffNormal = "Normal",
    tariffUlgowy = "Ulgowy -50%",

    navRoute = "Route",
    optionsLabel = "Options",
    nowLabel = "Now",
    departAtLabel = "Departure",
    arriveByLabel = "Arrival",
    planTimeTitle = "Trip time",
    doneLabel = "Done",

    departureOnSchedule = "Departing on schedule",
    departureDelayedBy = { "Departure delayed by $it min" },
    departureEarlyBy = { "Departing $it min early" },
    approxEveryMinutes = { "Departures roughly every $it min" },
    alternativesLabel = "Alternatives:",
    waitShort = "wait",
    waitMinutes = { "Wait $it min" },
    waitOnly = "Wait",
    walkAndWait = { w, wt -> "Walk $w min & wait $wt min" },
    walkMinutesOnly = { "Walk $it min" },
    transferSameStop = "Transfer at the same stop",
    changePlatformLabel = "Platform change",
    changePlatformAndWait = { w -> "Other platform • wait $w min" },
    updatedMinSecAgo = { m, sec -> "Updated: $m min $sec s ago" },
    updatedSecAgo = { sec -> "Updated: $sec s ago" },
    vehicleLateBy = { "Delayed by +$it min" },
    vehicleEarlyBy = { "Ahead of schedule by $it min" },
    vehicleOnSchedule = "Running on schedule",
    ticket24hLabel = "24 hours",
    tightFitWarningText = { pure, delay, buf, _, pureLbl, recLbl, price ->
        val extra = if (delay > 0) "+$delay min delay, +$buf min buffer" else "+$buf min buffer"
        "Ride time $pure min ($extra). A $pureLbl ticket is tight — we recommend $recLbl ($price)."
    },
    filterRail = "Trains",
    railTicketBadgeShort = "KW / POLREGIO ticket",
    railTicketNoticeWithinPoznan = "A separate KW / POLREGIO ticket is required for the train (single ZTM tickets and tPortmonetka are not valid on trains; only ZTM period passes are valid within Poznań)",
    railTicketNoticeOutsidePoznan = "A separate KW / POLREGIO ticket is required for trains outside Poznań (ZTM fare is not valid)",
    navMap = "Map",
    liveMapSearchHint = "Line (e.g. 163, 12)…",
    liveMapHeadingTo = { "Heading to: $it" },
    liveMapCurrentStop = { "Stop: $it" },
    liveMapActiveVehicles = { "Active: $it" },
    liveMapNoVehicles = "No live vehicle data. Check your internet connection.",
    liveMapTapVehicleHint = "Tap a bus or tram to see its route line and destination",
    walkingPaceLabel = "Walking pace",
    paceSlow = "Relaxed",
    paceNormal = "Normal",
    paceFast = "Brisk",
    maxWalkDistanceLabel = "Max walk to stop",
    liveRefreshIntervalLabel = "Live GPS refresh interval",
    liveRefreshOff = "Off",
    secShort = "s",
    autoUpdateScheduleTitle = "Auto-update schedule",
    autoUpdateScheduleDesc = "Check for updated ZTM & rail schedules on launch",
    showMapLandmarksTitle = "Map landmarks",
    showMapLandmarksDesc = "Show Poznań universities, parks, stations & malls",
    scheduleInfoSummary = { stops, trips, date -> "DB: $stops stops • $trips trips ($date)" },
    mapInfoLoaded = { mb -> "Poznań offline map: $mb MB" },
    mapInfoNotDownloaded = "Offline map not downloaded",
    rebuildGraphCacheAction = "Rebuild schedule cache",
    graphCacheRebuilt = "Schedule cache rebuilt",
    ext = AppExtendedStrings(
        gpsRequiredTitle = "Location (GPS) required",
        gpsPermissionRequiredBody = "To plan a route from My location, grant location permission or enter your starting stop manually.",
        gpsDisabledBody = "Device location is turned off. Enable GPS to find nearby stops, or enter your starting stop manually.",
        gpsUnavailableBody = "Unable to obtain current GPS fix. Check your GPS signal or enter your starting stop manually.",
        enableGpsAction = "Enable GPS",
        enterStartStopManually = "Enter stop manually",
        openAppSettingsAction = "Permission settings",
        approachingLabel = "Departing",
        tripNotificationsSection = "Trip notifications",
        tripExitAlertsTitle = "Exit alerts",
        tripExitAlertsDesc = "Heads-up alert before a transfer or destination stop",
        tripExitVibrationTitle = "Vibrate when approaching stop",
        tripExitVibrationDesc = "Double vibration before getting off",
        tripSmartwatchMirrorTitle = "Mirror to smartwatch",
        tripSmartwatchMirrorDesc = "Forward notifications to Wear OS, Mi Band, Zepp, and Garmin",
        tripAlertTimingLabel = "Alert timing",
        tripAlertOneStop = "1 stop before",
        tripAlertTwoStops = "2 stops before",
        finishTripAction = "Finish",
        aboutSectionTitle = "About",
        aboutVersionLabel = { v -> "App version: $v" },
        aboutScheduleUpdatedLabel = { date, feedVer ->
            if (feedVer.isNotBlank()) "Schedule database: $date • version $feedVer" else "Schedule database: $date"
        },
        aboutDataAttribution = "Schedules and real-time data: ZTM Poznań (Otwarte Dane; processed and adapted by PyrTransit — 60-day schedule window, shape simplification, transfer buffers, and rail merging), Koleje Wielkopolskie, Polregio (data: PKP Polskie Linie Kolejowe S.A.; GTFS: Mikołaj Kuranowski, mkuran.pl/gtfs). Maps and geodata: © OpenStreetMap contributors (ODbL), Protomaps, MapLibre.",
        aboutDisclaimer = "PyrTransit is an independent, non-commercial source-available project (PolyForm Noncommercial 1.0.0) not affiliated with ZTM Poznań or any other company.",
        privacyPolicyTitle = "Privacy Policy",
        privacyPolicySubtitle = "Zero-backend, no ads, no personal data collection (gomania6.github.io)",
        openSourceLicensesTitle = "Open-source licenses",
        openSourceLicensesSubtitle = "Third-party license texts and NOTICE disclosures (Apache 2.0, BSD-2-Clause)",
        openSourceLicensesIntro = "The following third-party software libraries and NOTICE disclosures are included in this application.",
        openSourceLicensesLoading = "Loading licenses…",
        openSourceLicensesMissingAsset = "third_party_licenses.json was not generated in this build. Run ./gradlew :app:generateThirdPartyLicenses before assembling a release.",
        settingsMoreCategoriesHeader = "More",
        settingsNotificationsCategoryTitle = "Notifications & Smartwatch",
        settingsNotificationsCategoryDesc = "Exit alerts, vibration, smartwatch mirroring",
        settingsMapLocationCategoryTitle = "Map & Location",
        settingsMapLocationCategoryDesc = "Map FPS cap, GPS behavior & live data",
        settingsDataScheduleCategoryTitle = "Schedules & Data",
        settingsDataScheduleCategoryDesc = "GTFS updates, offline map, cache management",
        settingsAppearanceCategoryDesc = "App language and color theme",
        settingsAboutCategoryDesc = "Version, ZTM Poznań & OpenStreetMap licenses",
        mapFpsLimitLabel = "Map FPS limit",
        mapFpsOption30 = "30 FPS (Battery saver)",
        mapFpsOption60 = "60 FPS (Smooth)",
        gpsHighAccuracyTitle = "High-accuracy GPS",
        gpsHighAccuracyDesc = "Maximum location precision. When off, uses balanced power-saving mode.",
        forceCheckUpdatesAction = "Check for updates",
        walkMetersLabel = { m -> "Walk $m m" },
        waitForTransferLabel = "Wait for transfer",
        allowRiskyTransfersTitle = "Risky short transfers",
        allowRiskyTransfersDesc = "Allow tight 1–2 min transfers between different lines",
        resolvingAddressLabel = "Resolving address...",
        mapUpdatedDateLabel = { d -> "Offline map updated: $d" },
        wifiOnlyAutoSyncNote = "Background schedule and map auto-updates run over Wi-Fi only.",
        updateMapNowAction = "Update map & data",
        frequentPlacesTitle = "Frequent places",
        recentPlacesTitle = "Recent places",
        fitEntireRouteTooltip = "Show entire route",
        considerRushHourTrafficTitle = "Account for rush-hour traffic",
        considerRushHourTrafficDesc = "Warn about weekday bus delays in peak hours and tight transfer risks",
        trafficLiveDelayWarning = { minM, maxM -> "Live congestion ahead: $minM–$maxM min delay reported on corridor" },
        trafficRushHourWarning = { minM, maxM -> "Possible $minM–$maxM min delay due to peak-hour traffic" },
        trafficTightTransferRiskWarning = "High risk of missing connecting transit due to traffic (< 6 min buffer)",
        trafficBadgeShort = "Traffic",
        trafficSegmentWarningShort = "Possible traffic on this section",
        trafficDetailsTitle = "Traffic & delays",
        trafficLiveDetailsMessage = { corridor, maxMin ->
            "Traffic delay on $corridor: vehicles are running up to +$maxMin min late"
        },
        trafficRushHourDetailsMessage = { corridor, isEvening, maxMin ->
            val window = if (isEvening) "from 15:00 to 17:45" else "from 07:00 to 09:15"
            "Heavy traffic is common on $corridor on weekdays $window (possible delay up to +$maxMin min)"
        },
        ztmAlertsTitle = "ZTM Service Alerts",
        ztmAlertsCount = { "$it active" },
        linesShortPrefix = "lines:",
        autofillTooltip = "Insert into search",
        languageSystemDefault = "System (default)",
        ztmAlertsButtonLabel = "Alerts",
        ztmAlertsEmpty = "No active ZTM alerts right now",
        ztmAlertOpenWebsite = "Open on ztm.poznan.pl",
        ztmAlertTapLineHint = "Tap a line number to open its timetable",
        recentLinesTitle = "Recent",
        mapPickerStopBadge = "Stop",
        coordinatesFieldLabel = "Coordinates (lat, lon)",
        coordinatesFieldHint = "52.406374, 16.925168 or Google Maps link",
        placeNameFieldLabel = "Place label (e.g. Home, Warehouse, Gate B)",
        pasteFromClipboardAction = "Paste from clipboard",
        invalidCoordinatesError = "Invalid coordinates (lat -90..90, lon -180..180)",
        saveCoordinatesAction = "Save place",
        addSavedPlaceTitle = "New saved place",
        editSavedPlaceTitle = "Edit saved place",
        deleteSavedPlaceAction = "Delete",
        storageUsageSummary = { db, cache, total -> "DB: $db MB • Cache: $cache MB • Total: $total MB" },
        mapPinSearchHint = "Address, stop or coordinates",
        mapPinMoveHint = "Move the map to pick a point",
        mapPinJumpToCoords = "Go to coordinates",
        mapPinMyLocationTooltip = "My location",
        mapPinSearchTooltip = "Search address or coordinates",
        mapPinClipboardNoCoords = "No coordinates in clipboard",
        viaLabel = "Via",
        viaPlaceholder = "Via stop or address...",
        addViaTooltip = "Add intermediate waypoint",
        removeViaTooltip = "Remove intermediate waypoint",
        favoriteTransfersTitle = "Favorite transfers",
        favoriteTransfersCategoryDesc = { active ->
            if (active == 0) "Directed transfers with platform selection on map"
            else "Active links: $active"
        },
        favoriteTransfersEmptyTitle = "No favorite transfers yet",
        favoriteTransfersEmptyBody = "Pick exact alighting and boarding platforms on the map — the router will apply this transfer strictly in the chosen direction.",
        addTransferFromMapAction = "Add from map",
        anyTripFromPlatformLabel = "Any trip from this platform",
        anyTripShortLabel = "Any trip",
        transferStep1Title = "Step 1/2: Alighting",
        transferStep2Title = "Step 2/2: Boarding",
        transferStep1Hint = "Tap the alighting platform marker on the map",
        transferStep2Hint = "Tap the boarding platform marker (within 1200 m)",
        transferTooFarError = { dist ->
            "Too far ($dist m). Pick a platform within 1200 m."
        },
        transferNextStepAction = "Next: choose boarding",
        transferSaveAction = "Save transfer",
        transferWalkBadge = { mins, meters -> "🚶 $mins min ($meters m)" },
        transferSearchStopHint = "Find stop on map...",
        transferPlatformPrefix = "Platform",
        transferChangeStep1Action = "Change",
        transferAlightFromLabel = "Alight",
        transferBoardToLabel = "Board",
        transferLoadingPlatforms = "Loading platforms..."
    )
)

private val GermanStrings = AppStrings(
    appName = "PyrTransit",
    back = "Zurück",
    close = "Schließen",
    refresh = "Aktualisieren",
    clear = "Löschen",
    reset = "Zurücksetzen",
    settings = "Einstellungen",
    timetables = "Fahrpläne",
    syncAndMap = "Sync & Karte",
    minShort = "Min.",
    hourShort = "Std",
    localeTag = "de",
    saveLabel = "Speichern",
    cancelLabel = "Abbrechen",
    resetLabel = "Zurücksetzen",
    metersShort = "m",
    stopsShort = "Hst.",
    platformsShort = "Steige",
    zonePrefix = "Zone",
    zonesPrefix = "Zonen",
    myLocation = "Mein Standort",
    myLocationGps = "Mein Standort (GPS)",

    pointALabel = "Punkt A (Start)",
    pointBLabel = "Punkt B (Ziel)",
    chooseStopPlaceholder = "Haltestelle wählen…",
    swapTooltip = "Start und Ziel tauschen",
    resetToGpsTooltip = "Auf GPS zurücksetzen",
    buildRoute = "Route suchen",
    quickRoutesTitle = "Schnellrouten",
    quickRoutesHint = "Tippen für Route • Lang drücken zum Ändern",
    quickHome = "Zuhause",
    quickCenter = "Zentrum",
    quickWork = "Arbeit",
    setStopPlaceholder = "Festlegen…",
    nearbyStopsTitle = "Haltestellen in der Nähe",
    poznanCenter = "Zentrum Posen",
    scheduleNotLoadedTitle = "ZTM-Fahrplan noch nicht geladen",
    scheduleNotLoadedBody = "Öffne die Synchronisierung, um den ZTM-Fahrplan und die Offline-Karte herunterzuladen.",
    openSync = "Synchronisierung öffnen",
    searchingNearby = "Suche Haltestellen und Abfahrten…",
    noUpcomingDepartures = "Keine Abfahrten in den nächsten 90 Min.",
    stopForSlotTitle = { "Adresse oder Halt für „$it“" },
    searchStopPlaceholder = "Straße, Hausnr. oder Halt…",
    mergedPlatformsSuffix = { " • $it Steige vereint" },
    favoriteTooltip = "Favorit",
    walkApprox = { d, m -> "$d m • zu Fuß ~$m Min." },
    onSchedule = "Planmäßig",

    departingCaption = "In",
    departingNow = "<1 Min.",
    inMinutes = { "in $it Min." },
    departedMinutesAgo = { "vor $it Min." },
    departedLabel = "Abgefahren",
    delayLate = { "+$it Min. Verspätung" },
    delayEarly = { "$it Min. früher" },

    routeSearchTitle = "Routensuche",
    foundVariantsMeta = { n -> if (n == 1) "1 Verbindung gefunden" else "$n Verbindungen gefunden" },
    recalculate = "Neu berechnen",
    tripFiltersTooltip = "Fahrtoptionen",
    loadEarlierDeparted = "Frühere zeigen (bereits abgefahren)",
    loadLaterRoutes = "Spätere zeigen",
    loadingEarlier = "Lade frühere Abfahrten…",
    loadingLater = "Lade spätere Abfahrten…",
    noEarlierRoutes = "Keine früheren Verbindungen gefunden",
    noLaterRoutes = "Keine späteren Verbindungen gefunden",
    noRoutesFound = "Keine Routen gefunden. Passe ggf. die Fahrtoptionen an.",
    tooCloseWalkHint = { m, min -> "Ziel ist ganz nah (~$m m) — schneller zu Fuß (~$min Min.)." },
    scheduleNotLoadedError = "ZTM-Fahrplan nicht geladen. Bitte synchronisieren.",
    directTrip = "Direktverbindung",
    transfersCount = { n -> if (n == 1) "1 Umstieg" else "$n Umstiege" },
    directAlternativeTag = "Direkt",
    tramAlternativeTag = "Tram",
    busAlternativeTag = "Bus",
    lowFloorTag = "Niederflur",
    activeFiltersBanner = "Fahrtfilter aktiv",

    catchComfortable = { w, m -> "Bequem erreichbar (Fußweg $w Min., +$m Min. Puffer)" },
    catchHurry = { w, d -> "Beeilen (Fußweg $w Min., Abfahrt in $d Min.)" },
    catchTooTight = { d -> "Sehr knapp / evtl. verpasst ($d m)" },
    ticketRecommendationTitle = "Ticketempfehlung",
    timeTicketLabel = { "Zeitticket $it" },
    estimateMinutes = { "Fahrzeit: ~$it Min." },
    cheaperBadge = "GÜNSTIGER",

    mapAndDetailsTitle = "Routendetails",
    selectRouteFromList = "Wähle eine Route aus der Liste",
    pmTilesOffline = "PMTiles • Offline",
    baseMap = "Basiskarte",
    walkTo = { "Zu Fuß nach $it" },
    onRoute = "Unterwegs",
    platformPrefix = "Steig",

    onboardingSubtitle = "Offline-Navigator für den Nahverkehr in Posen ohne Werbung und Server. Wir richten Offline-Karte und ZTM-Fahrplan ein.",
    offlineMapTitle = "Offline-Karte Posen (.pmtiles)",
    mapSaved = "Karte auf dem Gerät gespeichert",
    mapSkipped = "Übersprungen — Karte läuft im Basismodus",
    mapSourceHint = "Quelle: GitHub Releases (Offline-Karte Posen)",
    skipForNow = "Vorerst überspringen",
    retry = "Erneut versuchen",
    downloadMap = "Karte herunterladen",
    gtfsScheduleTitle = "ZTM Poznań Fahrplan (GTFS)",
    recordsSuffix = { " • $it Einträge" },
    updateSchedule = "Fahrplan aktualisieren",
    retryDownload = "Erneut laden",
    startTrips = "Loslegen",
    goToHome = "Zum Startbildschirm",
    gtfsStageWaiting = "Warte auf Download des ZTM-Fahrplans",
    gtfsStageAlreadyLoaded = "ZTM-Fahrplan ist bereits geladen",
    gtfsStageCheckingGithub = "Prüfe fertige Datenbank auf GitHub Releases…",
    gtfsStageDownloadingDirect = "Lade ZTM Poznań GTFS herunter…",
    gtfsStageFallbackDirect = "GitHub nicht erreichbar — lade direkt von ZTM Poznań…",
    gtfsStageBuildingGraph = "Erstelle schnellen RAPTOR-Graphen…",
    gtfsStageReadyOffline = "Bereit für Offline-Nutzung!",
    mapDownloadFailed = "Download von poznan.pmtiles fehlgeschlagen",
    gtfsDownloadFailed = "Fehler beim Laden des ZTM-Fahrplans",

    settingsTitle = "Einstellungen",
    appearanceSection = "App",
    languageLabel = "Sprache",
    themeLabel = "Design",
    themeSystem = "System",
    themeLight = "Hell",
    themeDark = "Dunkel",
    tripSettingsSection = "Fahrtoptionen",
    routeTypeLabel = "Routenprofil",
    routeConvenient = "Bequem",
    routeConvenientDesc = "Weniger Umstiege und Fußwege",
    routeBest = "Beste",
    routeBestDesc = "Ausgewogen zwischen Zeit und Umstiegen (Standard)",
    routeFastest = "Schnellste",
    routeFastestDesc = "Kürzeste Fahrzeit",
    avoidTransfers = "Umstiege vermeiden",
    avoidTransfersDesc = "Direktverbindungen bevorzugen",
    transportModesLabel = "Verkehrsmittel",
    modeTram = "Straßenbahn",
    modeBus = "Bus",
    modeNight = "Nachtlinien",
    modeRail = "Zug / PKM",
    modeSubway = "U-Bahn",
    modeTrolleybus = "Obus",
    modeFerry = "Fähre",
    excludeLinesLabel = "Linien ausschließen",
    preferredLinesLabel = "Bevorzugte Linien",
    linesInputHint = "Liniennummer (z. B. 1, 163)",
    addAction = "Hinzufügen",
    excludeBuses = "Busse ausschließen",
    excludeBusesDesc = "Keine Busverbindungen vorschlagen",
    excludeZonesLabel = "Tarifzonen ausschließen",
    lowFloorOnly = "Nur Niederflur",
    lowFloorOnlyDesc = "Nur barrierefreie Fahrzeuge (GTFS)",
    minTransferTimeLabel = "Minimale Umstiegszeit",
    minTransferValue = { "$it Min." },
    resetTripSettings = "Fahrtoptionen zurücksetzen",
    dataAndMapSection = "Daten & Karte",
    openSyncAndMapScreen = "Fahrplan & Offline-Karte aktualisieren",

    timetablesTitle = "Statische Fahrpläne",
    searchLinePlaceholder = "Linie suchen (z. B. 5, 163, 213)…",
    filterAll = "Alle",
    filterTrams = "Tram",
    filterBuses = "Bus",
    filterNight = "Nacht",
    dayToday = "Heute",
    dayWeekday = "Werktag",
    daySaturday = "Samstag",
    daySunday = "So / Feiert.",
    directionLabel = "Richtung",
    stopsOnLineLabel = "Haltestellen der Linie",
    departuresForStop = { "Abfahrten: $it" },
    noDeparturesThisDay = "Keine Abfahrten an diesem Tag",
    noLinesFound = "Keine Linien gefunden",
    hourColumn = "Std.",
    minutesColumn = "Minuten",
    optionalDetourBadge = "Abstecherfahrt",
    optionalStopNotice = "Bedarfshaltestelle — angezeigt werden nur Fahrten mit Bedienung dieses Halts",
    variantDetourLegend = { code, via -> "$code — Fahrt über $via" },
    variantDestinationLegend = { code, dest -> "$code — Fahrt bis $dest" },

    tripHistoryTitle = "Fahrtverlauf",
    recentStopsTitle = "Letzte Haltestellen",
    addressesSectionTitle = "Adressen",
    onDemandBadge = "BH",
    todayLabel = "Heute",
    tomorrowLabel = "Morgen",
    dayAfterTomorrowLabel = "Übermorgen",
    tightTransferWarning = "Knapper Umstieg — Fahrzeug kann verspätet sein oder früher abfahren",
    offlineNoticeBanner = "Offline — nur statischer Fahrplan ohne Echtzeit-Verspätungen",
    pickOnMapLabel = "Auf Karte wählen",
    pickThisLocation = "Diesen Punkt wählen",
    stopsListTab = "Liste",
    stopsMapTab = "Karte",
    clearHistory = "Löschen",

    ulgowyTicketTitle = "Ermäßigtes Ticket (Ulgowy 50%)",
    ulgowyTicketDesc = "50 % Rabatt auf Zeittickets & tPortmonetka (Limit 9 zł statt 18 zł)",
    tariffNormal = "Normal",
    tariffUlgowy = "Ulgowy -50%",

    navRoute = "Route",
    optionsLabel = "Optionen",
    nowLabel = "Jetzt",
    departAtLabel = "Abfahrt",
    arriveByLabel = "Ankunft",
    planTimeTitle = "Fahrtzeit",
    doneLabel = "Fertig",

    departureOnSchedule = "Abfahrt planmäßig",
    departureDelayedBy = { "Abfahrt $it Min. verspätet" },
    departureEarlyBy = { "Abfahrt $it Min. früher" },
    approxEveryMinutes = { "Abfahrt ca. alle $it Min." },
    alternativesLabel = "Alternativen:",
    waitShort = "warten",
    waitMinutes = { "$it Min. warten" },
    waitOnly = "Warten",
    walkAndWait = { w, wt -> "$w Min. gehen & $wt Min. warten" },
    walkMinutesOnly = { "$it Min. gehen" },
    transferSameStop = "Umstieg an derselben Haltestelle",
    changePlatformLabel = "Bahnsteigwechsel",
    changePlatformAndWait = { w -> "Anderer Bahnsteig • $w Min. warten" },
    updatedMinSecAgo = { m, sec -> "Aktualisiert: vor $m Min. $sec Sek." },
    updatedSecAgo = { sec -> "Aktualisiert: vor $sec Sek." },
    vehicleLateBy = { "+$it Min. Verspätung" },
    vehicleEarlyBy = { "$it Min. früher als Plan" },
    vehicleOnSchedule = "Fährt planmäßig",
    ticket24hLabel = "24 Std.",
    tightFitWarningText = { pure, delay, buf, _, pureLbl, recLbl, price ->
        val extra = if (delay > 0) "+$delay Min. Verspätung, +$buf Min. Puffer" else "+$buf Min. Puffer"
        "Fahrzeit $pure Min. ($extra). Ein $pureLbl-Ticket ist knapp — empfohlen: $recLbl ($price)."
    },
    filterRail = "Züge",
    railTicketBadgeShort = "KW / POLREGIO Ticket",
    railTicketNoticeWithinPoznan = "Für den Zug ist ein separates KW / POLREGIO-Ticket erforderlich (ZTM-Einzeltickets und tPortmonetka gelten im Zug nicht; nur ZTM-Zeitkarten gelten innerhalb von Poznań)",
    railTicketNoticeOutsidePoznan = "Für den Zug außerhalb von Poznań ist ein separates KW / POLREGIO-Ticket erforderlich (ZTM-Tarif gilt nicht)",
    navMap = "Karte",
    liveMapSearchHint = "Linie (z. B. 163, 12)…",
    liveMapHeadingTo = { "Richtung: $it" },
    liveMapCurrentStop = { "Haltestelle: $it" },
    liveMapActiveVehicles = { "Aktiv: $it" },
    liveMapNoVehicles = "Keine Live-Fahrzeugdaten. Prüfe die Internetverbindung.",
    liveMapTapVehicleHint = "Tippe auf Bus oder Bahn, um Linie und Ziel zu sehen",
    walkingPaceLabel = "Gehtempo",
    paceSlow = "Gemütlich",
    paceNormal = "Normal",
    paceFast = "Zügig",
    maxWalkDistanceLabel = "Max. Fußweg zur Haltestelle",
    liveRefreshIntervalLabel = "Live-GPS-Intervall",
    liveRefreshOff = "Aus",
    secShort = "s",
    autoUpdateScheduleTitle = "Fahrplan automatisch aktualisieren",
    autoUpdateScheduleDesc = "Beim Start nach neuen ZTM- & Zugfahrplänen suchen",
    showMapLandmarksTitle = "Ortsmarken auf der Karte",
    showMapLandmarksDesc = "Universitäten, Parks, Bahnhöfe & Zentren anzeigen",
    scheduleInfoSummary = { stops, trips, date -> "Datenbank: $stops Haltest. • $trips Fahrten ($date)" },
    mapInfoLoaded = { mb -> "Offline-Karte Posen: $mb MB" },
    mapInfoNotDownloaded = "Offline-Karte nicht geladen",
    rebuildGraphCacheAction = "Fahrplan-Cache neu aufbauen",
    graphCacheRebuilt = "Fahrplan-Cache aktualisiert",
    ext = AppExtendedStrings(
        gpsRequiredTitle = "Standort (GPS) erforderlich",
        gpsPermissionRequiredBody = "Für eine Route ab „Mein Standort“ bitte Standortzugriff erlauben oder eine Starthaltestelle manuell eingeben.",
        gpsDisabledBody = "Standortdienste sind deaktiviert. Aktivieren Sie GPS oder geben Sie eine Starthaltestelle manuell ein.",
        gpsUnavailableBody = "Aktuelle GPS-Position konnte nicht ermittelt werden. Prüfen Sie das Signal oder geben Sie die Haltestelle manuell ein.",
        enableGpsAction = "GPS aktivieren",
        enterStartStopManually = "Haltestelle manuell eingeben",
        openAppSettingsAction = "Berechtigungen öffnen",
        approachingLabel = "Fährt ab",
        tripNotificationsSection = "Fahrtbenachrichtigungen",
        tripExitAlertsTitle = "Ausstiegsbenachrichtigungen",
        tripExitAlertsDesc = "Heads-up-Hinweis vor Umstieg oder Zielhaltestelle",
        tripExitVibrationTitle = "Vibration vor der Haltestelle",
        tripExitVibrationDesc = "Doppelte Vibration kurz vor dem Ausstieg",
        tripSmartwatchMirrorTitle = "Auf Smartwatch spiegeln",
        tripSmartwatchMirrorDesc = "Benachrichtigungen an Wear OS, Mi Band, Zepp und Garmin senden",
        tripAlertTimingLabel = "Auslösezeitpunkt",
        tripAlertOneStop = "1 Halt vorher",
        tripAlertTwoStops = "2 Halte vorher",
        finishTripAction = "Beenden",
        aboutSectionTitle = "Über die App",
        aboutVersionLabel = { v -> "App-Version: $v" },
        aboutScheduleUpdatedLabel = { date, feedVer ->
            if (feedVer.isNotBlank()) "Fahrplandatenbank: $date • Version $feedVer" else "Fahrplandatenbank: $date"
        },
        aboutDataAttribution = "Fahrpläne und Echtzeitdaten: ZTM Poznań (Otwarte Dane; von PyrTransit verarbeitet und angepasst — 60-Tage-Fenster, Linienvereinfachung, Umstiegszeiten und Zusammenführung mit Regionalzügen), Koleje Wielkopolskie, Polregio (Daten: PKP Polskie Linie Kolejowe S.A.; GTFS: Mikołaj Kuranowski, mkuran.pl/gtfs). Karten und Geodaten: © OpenStreetMap contributors (ODbL), Protomaps, MapLibre.",
        aboutDisclaimer = "PyrTransit ist ein unabhängiges, nicht-kommerzielles Source-Available-Projekt (PolyForm Noncommercial 1.0.0) ohne Verbindung zu ZTM Poznań oder einem anderen Unternehmen.",
        privacyPolicyTitle = "Datenschutzerklärung",
        privacyPolicySubtitle = "Kein eigener Server, keine Werbung, keine Datenerhebung (gomania6.github.io)",
        openSourceLicensesTitle = "Open-Source-Lizenzen",
        openSourceLicensesSubtitle = "Lizenztexte und NOTICE-Hinweise von Drittanbietern (Apache 2.0, BSD-2-Clause)",
        openSourceLicensesIntro = "Nachfolgend sind die in dieser App enthaltenen Drittanbieter-Bibliotheken und NOTICE-Hinweise aufgeführt.",
        openSourceLicensesLoading = "Lizenzen werden geladen…",
        openSourceLicensesMissingAsset = "third_party_licenses.json wurde in diesem Build nicht generiert. Führen Sie vor dem Release-Build ./gradlew :app:generateThirdPartyLicenses aus.",
        settingsMoreCategoriesHeader = "Mehr",
        settingsNotificationsCategoryTitle = "Benachrichtigungen & Smartwatch",
        settingsNotificationsCategoryDesc = "Ausstiegsalarme, Vibration, Uhr-Spiegelung",
        settingsMapLocationCategoryTitle = "Karte & Standort",
        settingsMapLocationCategoryDesc = "Karten-FPS-Limit, GPS-Verhalten & Live-Daten",
        settingsDataScheduleCategoryTitle = "Fahrpläne & Daten",
        settingsDataScheduleCategoryDesc = "GTFS-Updates, Offline-Karte, Cache leeren",
        settingsAppearanceCategoryDesc = "App-Sprache und Farbdesign",
        settingsAboutCategoryDesc = "Version, ZTM Poznań & OpenStreetMap-Lizenzen",
        mapFpsLimitLabel = "Karten-FPS-Limit",
        mapFpsOption30 = "30 FPS (Energiesparen)",
        mapFpsOption60 = "60 FPS (Flüssig)",
        gpsHighAccuracyTitle = "Hohe GPS-Genauigkeit",
        gpsHighAccuracyDesc = "Maximale Standortgenauigkeit. Aus = ausgewogener Energiesparmodus.",
        forceCheckUpdatesAction = "Nach Updates suchen",
        walkMetersLabel = { m -> "$m m gehen" },
        waitForTransferLabel = "Auf Umstieg warten",
        allowRiskyTransfersTitle = "Riskante kurze Umstiege",
        allowRiskyTransfersDesc = "Kurze Umstiege (1–2 Min.) zwischen verschiedenen Linien erlauben",
        resolvingAddressLabel = "Adresse wird ermittelt...",
        mapUpdatedDateLabel = { d -> "Offline-Karte aktualisiert: $d" },
        wifiOnlyAutoSyncNote = "Automatische Hintergrund-Updates für Fahrplan und Karte laufen nur über WLAN.",
        updateMapNowAction = "Karte & Daten aktualisieren",
        frequentPlacesTitle = "Häufige Orte",
        recentPlacesTitle = "Letzte Orte",
        fitEntireRouteTooltip = "Gesamte Route",
        considerRushHourTrafficTitle = "Berufsverkehr berücksichtigen",
        considerRushHourTrafficDesc = "Vor Busverspätungen zur Stoßzeit (Mo–Fr) und knappen Umstiegen warnen",
        trafficLiveDelayWarning = { minM, maxM -> "Live-Stau auf der Strecke: $minM–$maxM Min. Verspätung" },
        trafficRushHourWarning = { minM, maxM -> "Mögliche Verspätung von $minM–$maxM Min. durch Stau" },
        trafficTightTransferRiskWarning = "Hohes Risiko, den Anschluss wegen Stau zu verpassen (< 6 Min. Puffer)",
        trafficBadgeShort = "Stau",
        trafficSegmentWarningShort = "Möglicher Stau auf diesem Abschnitt",
        trafficDetailsTitle = "Stau & Verspätungen",
        trafficLiveDetailsMessage = { corridor, maxMin ->
            "Verkehrsbehinderung auf $corridor: Fahrzeuge haben bis zu +$maxMin Min. Verspätung"
        },
        trafficRushHourDetailsMessage = { corridor, isEvening, maxMin ->
            val window = if (isEvening) "von 15:00 bis 17:45" else "von 07:00 bis 09:15"
            "Auf $corridor kommt es werktags $window häufig zu Stau (mögliche Verspätung bis +$maxMin Min.)"
        },
        ztmAlertsTitle = "ZTM-Meldungen",
        ztmAlertsCount = { "$it aktiv" },
        linesShortPrefix = "Linien:",
        autofillTooltip = "In Suche einfügen",
        languageSystemDefault = "System (Standard)",
        ztmAlertsButtonLabel = "Meldungen",
        ztmAlertsEmpty = "Derzeit keine aktuellen ZTM-Meldungen",
        ztmAlertOpenWebsite = "Auf ztm.poznan.pl öffnen",
        ztmAlertTapLineHint = "Liniennummer antippen, um den Fahrplan zu öffnen",
        recentLinesTitle = "Zuletzt",
        mapPickerStopBadge = "Haltestelle",
        coordinatesFieldLabel = "Koordinaten (Breite, Länge)",
        coordinatesFieldHint = "52.406374, 16.925168 oder Google-Maps-Link",
        placeNameFieldLabel = "Bezeichnung (z. B. Zuhause, Lager, Eingang B)",
        pasteFromClipboardAction = "Aus Zwischenablage einfügen",
        invalidCoordinatesError = "Ungültige Koordinaten (Breite -90..90, Länge -180..180)",
        saveCoordinatesAction = "Ort speichern",
        addSavedPlaceTitle = "Neuer gespeicherter Ort",
        editSavedPlaceTitle = "Ort bearbeiten",
        deleteSavedPlaceAction = "Löschen",
        storageUsageSummary = { db, cache, total -> "DB: $db MB • Cache: $cache MB • Gesamt: $total MB" },
        mapPinSearchHint = "Adresse, Haltestelle oder Koordinaten",
        mapPinMoveHint = "Karte verschieben, um einen Punkt zu wählen",
        mapPinJumpToCoords = "Zu Koordinaten springen",
        mapPinMyLocationTooltip = "Mein Standort",
        mapPinSearchTooltip = "Adresse oder Koordinaten suchen",
        mapPinClipboardNoCoords = "Keine Koordinaten in der Zwischenablage",
        viaLabel = "Über",
        viaPlaceholder = "Über Haltestelle oder Adresse...",
        addViaTooltip = "Zwischenstopp hinzufügen",
        removeViaTooltip = "Zwischenstopp entfernen",
        favoriteTransfersTitle = "Lieblingsumstiege",
        favoriteTransfersCategoryDesc = { active ->
            if (active == 0) "Gerichtete Umstiege mit Bahnsteigwahl auf der Karte"
            else "Aktive Verbindungen: $active"
        },
        favoriteTransfersEmptyTitle = "Noch keine Lieblingsumstiege",
        favoriteTransfersEmptyBody = "Wähle auf der Karte genaue Ausstiegs- und Einstiegssteige — der Router berücksichtigt diesen Umstieg nur in der gewählten Richtung.",
        addTransferFromMapAction = "Von Karte hinzufügen",
        anyTripFromPlatformLabel = "Jede Fahrt von diesem Steig",
        anyTripShortLabel = "Jede Fahrt",
        transferStep1Title = "Schritt 1/2: Ausstieg",
        transferStep2Title = "Schritt 2/2: Einstieg",
        transferStep1Hint = "Tippe auf den Ausstiegssteig auf der Karte",
        transferStep2Hint = "Tippe auf den Einstiegssteig (bis 1200 m)",
        transferTooFarError = { dist ->
            "Zu weit entfernt ($dist m). Wähle einen Steig innerhalb von 1200 m."
        },
        transferNextStepAction = "Weiter: Einstieg wählen",
        transferSaveAction = "Umstieg speichern",
        transferWalkBadge = { mins, meters -> "🚶 $mins Min. ($meters m)" },
        transferSearchStopHint = "Haltestelle auf Karte suchen...",
        transferPlatformPrefix = "Steig",
        transferChangeStep1Action = "Ändern",
        transferAlightFromLabel = "Ausstieg",
        transferBoardToLabel = "Einstieg",
        transferLoadingPlatforms = "Bahnsteige werden geladen..."
    )
)

val AppStrings.onboardingSetupTitle: String
    get() = when (localeTag) {
        "ru" -> "Подготовка офлайн-данных"
        "uk" -> "Підготовка офлайн-даних"
        "pl" -> "Przygotowanie danych offline"
        "de" -> "Offline-Daten einrichten"
        else -> "Offline Data Setup"
    }

val AppStrings.onboardingStepMap: String
    get() = when (localeTag) {
        "ru" -> "Шаг 1/2: Загрузка офлайн-карты…"
        "uk" -> "Крок 1/2: Завантаження офлайн-карти…"
        "pl" -> "Krok 1/2: Pobieranie mapy offline…"
        "de" -> "Schritt 1/2: Offline-Karte wird geladen…"
        else -> "Step 1/2: Downloading offline map…"
    }

val AppStrings.onboardingStepGtfs: String
    get() = when (localeTag) {
        "ru" -> "Шаг 2/2: Загрузка расписания ZTM…"
        "uk" -> "Крок 2/2: Завантаження розкладу ZTM…"
        "pl" -> "Krok 2/2: Pobieranie rozkładu ZTM…"
        "de" -> "Schritt 2/2: ZTM-Fahrplan wird geladen…"
        else -> "Step 2/2: Downloading ZTM schedule…"
    }

val AppStrings.onboardingStepDone: String
    get() = when (localeTag) {
        "ru" -> "Готово к работе офлайн!"
        "uk" -> "Готово до роботи офлайн!"
        "pl" -> "Gotowe do pracy offline!"
        "de" -> "Bereit für Offline-Nutzung!"
        else -> "Ready for offline use!"
    }

val AppStrings.scheduleCurrentSlotLabel: String
    get() = when (localeTag) {
        "ru" -> "Основной слот (current)"
        "uk" -> "Основний слот (current)"
        "pl" -> "Slot główny (current)"
        "de" -> "Hauptslot (current)"
        else -> "Primary slot (current)"
    }

val AppStrings.schedulePrevSlotLabel: String
    get() = when (localeTag) {
        "ru" -> "Резервный слот (prev)"
        "uk" -> "Резервний слот (prev)"
        "pl" -> "Slot zapasowy (prev)"
        "de" -> "Reserveslot (prev)"
        else -> "Backup slot (prev)"
    }

val AppStrings.scheduleSlotMissing: String
    get() = when (localeTag) {
        "ru" -> "отсутствует"
        "uk" -> "відсутній"
        "pl" -> "brak"
        "de" -> "fehlt"
        else -> "missing"
    }

val AppStrings.scheduleSlotActiveTodayBadge: String
    get() = when (localeTag) {
        "ru" -> "сегодня"
        "uk" -> "сьогодні"
        "pl" -> "dziś"
        "de" -> "heute"
        else -> "today"
    }

val AppStrings.scheduleTodayUncoveredWarning: String
    get() = when (localeTag) {
        "ru" -> "Сегодняшний день не покрыт — нажмите «Проверить обновления»"
        "uk" -> "Сьогоднішній день не покрито — натисніть «Перевірити оновлення»"
        "pl" -> "Dzisiejszy dzień nie jest pokryty — kliknij «Sprawdź aktualizacje»"
        "de" -> "Heute nicht abgedeckt — «Nach Updates suchen» antippen"
        else -> "Today is not covered — tap “Check for updates”"
    }

val AppStrings.visualStyleSectionTitle: String
    get() = when (localeTag) {
        "ru" -> "Стиль оформления"
        "uk" -> "Стиль оформлення"
        "pl" -> "Styl interfejsu"
        "de" -> "Designstil"
        else -> "Visual style"
    }

val AppStrings.visualStyleOriginalTitle: String
    get() = when (localeTag) {
        "ru" -> "Оригинальная"
        "uk" -> "Оригінальна"
        "pl" -> "Oryginalny"
        "de" -> "Original"
        else -> "Original"
    }

val AppStrings.visualStyleOriginalBadge: String
    get() = "AMOLED"

val AppStrings.visualStyleOriginalDesc: String
    get() = when (localeTag) {
        "ru" -> "Контрастный AMOLED-дизайн"
        "uk" -> "Контрастний AMOLED-дизайн"
        "pl" -> "Kontrastowy styl AMOLED"
        "de" -> "Kontrastreiches AMOLED-Design"
        else -> "High-contrast AMOLED design"
    }

val AppStrings.visualStyleLiquidGlassTitle: String
    get() = when (localeTag) {
        "ru" -> "Жидкое стекло"
        "uk" -> "Рідке скло"
        "pl" -> "Płynne szkło"
        "de" -> "Flüssigglas"
        else -> "Liquid Glass"
    }

val AppStrings.visualStyleLiquidGlassBadge: String
    get() = "Android 17"

val AppStrings.visualStyleLiquidGlassDesc: String
    get() = when (localeTag) {
        "ru" -> "Полупрозрачное стекло, размытие и плавающая панель"
        "uk" -> "Напівпрозоре скло, розмиття та плаваюча панель"
        "pl" -> "Półprzezroczyste szkło, rozmycie i pływający pasek"
        "de" -> "Transparentes Glas, Unschärfe & schwebende Leiste"
        else -> "Translucent glass, blur & floating capsule bar"
    }

val AppStrings.visualStyleBimbaBusTitle: String
    get() = "Bimba & Bus"

val AppStrings.visualStyleBimbaBusBadge: String
    get() = "FYRTEL • POZNAŃ"

val AppStrings.visualStyleBimbaBusDesc: String
    get() = when (localeTag) {
        "ru" -> "Зелёно-жёлтая палитра Познани и пасхалки на познаньском диалекте"
        "uk" -> "Зелено-жовта палітра Познані та пасхалки познанським діалектом"
        "pl" -> "Zielono-żółta paleta Poznania i smaczki w gwarze poznańskiej"
        "de" -> "Grün-gelbe Posener Farbpalette mit Easter-Eggs im Posener Dialekt"
        else -> "Poznań green & yellow palette with Poznań dialect Easter eggs"
    }

fun AppStrings.visualStyleName(style: AppVisualStyle): String = when (style) {
    AppVisualStyle.ORIGINAL -> visualStyleOriginalTitle
    AppVisualStyle.LIQUID_GLASS -> "$visualStyleLiquidGlassTitle ($visualStyleLiquidGlassBadge)"
    AppVisualStyle.BIMBA_BUS -> "$visualStyleBimbaBusTitle ($visualStyleBimbaBusBadge)"
}
