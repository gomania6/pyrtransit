package pl.poznan.pyrtransit

import kotlinx.coroutines.flow.first
import android.Manifest
import android.content.Context
import pl.poznan.pyrtransit.widget.QuickWidget
import pl.poznan.pyrtransit.data.local.QuickDestinationSlot
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.time.TransitTime
import pl.poznan.pyrtransit.domain.routing.RaptorBinaryStore
import kotlinx.coroutines.launch
import pl.poznan.pyrtransit.di.appContainer
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.gtfs.GtfsImporter
import pl.poznan.pyrtransit.data.gtfs.PrebuiltDbDownloader
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.location.AddressSearchProvider
import pl.poznan.pyrtransit.data.location.LocationProvider
import pl.poznan.pyrtransit.data.location.OfflineAddressDatabase
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.data.notifications.TripNotificationManager
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.data.realtime.VehicleDictionaryRepository
import pl.poznan.pyrtransit.data.sales.SalesPointsRepository
import pl.poznan.pyrtransit.data.worker.GtfsSyncWorker
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.ThemeMode
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import pl.poznan.pyrtransit.ui.components.GlassScreen
import pl.poznan.pyrtransit.ui.components.LiquidGlassFloatingNavBar
import pl.poznan.pyrtransit.ui.components.LiquidGlassNavItem
import pl.poznan.pyrtransit.ui.components.LocalFloatingNavBarBottomPadding
import pl.poznan.pyrtransit.ui.components.LocalMapMaxFps
import pl.poznan.pyrtransit.ui.components.LocalShowMapLandmarks
import pl.poznan.pyrtransit.ui.components.ZtmPoznanAccentStripe
import pl.poznan.pyrtransit.ui.details.RouteDetailsScreen
import pl.poznan.pyrtransit.ui.home.HomeScreen
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.stringsFor
import pl.poznan.pyrtransit.ui.map.LiveMapScreen
import pl.poznan.pyrtransit.ui.navigation.LiveNavigationScreen
import pl.poznan.pyrtransit.ui.onboarding.OnboardingScreen
import pl.poznan.pyrtransit.ui.results.RouteResultsScreen
import pl.poznan.pyrtransit.ui.settings.SettingsScreen
import pl.poznan.pyrtransit.ui.theme.PyrTransitTheme
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import pl.poznan.pyrtransit.ui.theme.isZtmPoznanTheme
import pl.poznan.pyrtransit.ui.timetables.TimetablesScreen

class MainActivity : ComponentActivity() {

    private val realtimeRepository: RealtimeRepository get() = appContainer.realtimeRepository
    private val transitGraphRepository: TransitGraphRepository get() = appContainer.transitGraphRepository
    private val preferencesRepository: PreferencesRepository get() = appContainer.preferencesRepository
    private val locationProvider: LocationProvider get() = appContainer.locationProvider
    private val mapDownloader: MapDownloader get() = appContainer.mapDownloader
    private val pedestrianRouter: PedestrianRouter get() = appContainer.pedestrianRouter
    private val offlineAddressDatabase: OfflineAddressDatabase get() = appContainer.offlineAddressDatabase
    private val addressSearchProvider: AddressSearchProvider get() = appContainer.addressSearchProvider
    private val prebuiltDbDownloader: PrebuiltDbDownloader get() = appContainer.prebuiltDbDownloader
    private val gtfsImporter: GtfsImporter get() = appContainer.gtfsImporter
    private val salesPointsRepository: SalesPointsRepository get() = appContainer.salesPointsRepository
    private val vehicleDictionaryRepository: VehicleDictionaryRepository get() = appContainer.vehicleDictionaryRepository

    @Volatile
    private var realtimeIntervalMs: Long = AppConfig.GTFS_RT_POLL_INTERVAL_MS

    private val widgetSlot = MutableStateFlow<QuickDestinationSlot?>(null)

    private fun readWidgetAction(intent: Intent) {
        widgetSlot.value = QuickWidget.slotFor(intent.action)
    }

    private val openLiveNavigationNonce = MutableStateFlow(0L)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readWidgetAction(intent)
        if (intent.getBooleanExtra(TripNotificationManager.EXTRA_OPEN_LIVE_NAVIGATION, false)) {
            openLiveNavigationNonce.value += 1L
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) readWidgetAction(intent)
        if (intent?.getBooleanExtra(TripNotificationManager.EXTRA_OPEN_LIVE_NAVIGATION, false) == true) {
            openLiveNavigationNonce.value += 1L
        }

        lifecycleScope.launch {
            var lastScheduledWifiOnly: Boolean? = null
            preferencesRepository.appSettings.collect { settings ->
                realtimeIntervalMs = settings.realtimePollIntervalSec * 1_000L
                locationProvider.preferHighAccuracy = settings.highAccuracyGps
                if (lastScheduledWifiOnly != settings.autoUpdateWifiOnly) {
                    lastScheduledWifiOnly = settings.autoUpdateWifiOnly
                    GtfsSyncWorker.scheduleBackgroundSync(
                        context = applicationContext,
                        wifiOnly = settings.autoUpdateWifiOnly
                    )
                }
            }
        }

        lifecycleScope.launch {
            // До завершения первого запуска расписанием управляет OnboardingViewModel.
            if (!preferencesRepository.onboardingCompleted.first()) return@launch
            val status = transitGraphRepository.verifyLocalScheduleStatus()
            val loaded = if (status.isReady) transitGraphRepository.ensureLoadedForToday() else null
            if (status.isReady && loaded != null && loaded.stopCount > 0) {
                preferencesRepository.syncLocalSchedulePresenceIfNeeded(
                    dbLastModifiedMs = transitGraphRepository.getDatabaseLastModifiedMs()
                )
                transitGraphRepository.searchStopGroups("", limit = 1)
            } else {
                preferencesRepository.clearScheduleSyncMetadata()
            }
            val settings = preferencesRepository.getAppSettings()
            val needsEmergencyRecovery = transitGraphRepository.todayUncoveredByHybrid
            if (needsEmergencyRecovery || (settings.autoUpdateSchedule && isAutoUpdateNetworkAllowed(settings.autoUpdateWifiOnly))) {
                checkAndAutoUpdateScheduleInBackground(forceEmergencyFallback = needsEmergencyRecovery)
            }
        }

        // Фоново проверяем обновления карты (PMTiles + SHA-256), пешеходного графа, FTS5-адресов
        // и сети билетоматов ZTM Poznań (раз в 7 дней) с учётом настройки «Автообновление только по Wi-Fi»
        lifecycleScope.launch(Dispatchers.IO) {
            val settings = preferencesRepository.getAppSettings()
            // При первом запуске MapDownloadWorker сам обновит OSM после карты.
            // Иначе загрузка адресов займёт общий mutex раньше основной карты.
            if (settings.autoUpdateSchedule && isAutoUpdateNetworkAllowed(settings.autoUpdateWifiOnly) &&
                preferencesRepository.onboardingCompleted.first()
            ) {
                mapDownloader.syncMapAndOsmPacksIfUpdated(
                    forceDownload = false,
                    onGraphUpdated = { pedestrianRouter.reloadGraphIfPresent() },
                    onAddressesUpdated = {
                        offlineAddressDatabase.reloadIfPresent()
                        addressSearchProvider.clearCache()
                    }
                )
            }
            if (salesPointsRepository.isCacheStale() && GtfsSyncWorker.hasInternetConnection(applicationContext)) {
                suspendRunCatching { salesPointsRepository.syncIfStale(force = false) }
            }
            if (vehicleDictionaryRepository.isCacheStale() && GtfsSyncWorker.hasInternetConnection(applicationContext)) {
                suspendRunCatching { vehicleDictionaryRepository.syncIfStale(force = false) }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                realtimeRepository.isAppInForeground = true
                realtimeRepository.isUiForeground = true
                val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                var lastActiveNetwork: Network? = null
                val networkCallback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val prev = lastActiveNetwork
                        lastActiveNetwork = network
                        val switchedInterface = prev != null && prev != network
                        val recoveringFromOffline = realtimeRepository.status.value is RealtimeStatus.Offline
                        if (switchedInterface || recoveringFromOffline) {
                            realtimeRepository.onNetworkAvailable(evictConnections = true)
                        }
                    }

                    override fun onLost(network: Network) {
                        if (lastActiveNetwork == network) {
                            lastActiveNetwork = null
                            realtimeRepository.onNetworkLost()
                        }
                    }
                }
                val callbackRegistered = cm != null && runCatching {
                    cm.registerDefaultNetworkCallback(networkCallback)
                }.isSuccess
                try {
                    realtimeRepository.pollLoop(intervalMsProvider = { realtimeIntervalMs })
                } finally {
                    if (callbackRegistered) {
                        runCatching { cm?.unregisterNetworkCallback(networkCallback) }
                    }
                    realtimeRepository.isAppInForeground = false
                    realtimeRepository.isUiForeground = false
                    locationProvider.stopAllActiveUpdates()
                }
            }
        }

        setContent {
            val appSettings by preferencesRepository.appSettings
                .collectAsStateWithLifecycle(initialValue = AppSettings())

            val darkTheme = when (appSettings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            LaunchedEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    )
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
            }

            val configuration = LocalConfiguration.current
            val systemLocale = remember(configuration) {
                val locales = configuration.locales
                if (!locales.isEmpty) locales[0] else Locale.getDefault()
            }

            CompositionLocalProvider(
                LocalStrings provides stringsFor(appSettings.language, systemLocale, appSettings.visualStyle),
                LocalShowMapLandmarks provides appSettings.showMapLandmarks,
                LocalMapMaxFps provides appSettings.mapMaxFps
            ) {
                PyrTransitTheme(
                    darkTheme = darkTheme,
                    visualStyle = appSettings.visualStyle
                ) {
                    val onboardingDone by preferencesRepository.onboardingCompleted
                        .collectAsStateWithLifecycle(initialValue = null)
                    val loadedGraph by transitGraphRepository.graph.collectAsStateWithLifecycle()
                    var warmupTimedOut by remember { mutableStateOf(false) }
                    var hasEnteredApp by remember { mutableStateOf(false) }

                    LaunchedEffect(onboardingDone) {
                        if (onboardingDone == true && loadedGraph == null) {
                            delay(2_200L)
                            warmupTimedOut = true
                        }
                    }

                    if (onboardingDone != null) {
                        RequestStartupPermissionsOnce(firstLaunch = onboardingDone == false)
                    }

                    val readyToShowApp = hasEnteredApp ||
                        onboardingDone == false ||
                        (onboardingDone == true && (loadedGraph != null || warmupTimedOut))

                    if (readyToShowApp && !hasEnteredApp) {
                        hasEnteredApp = true
                    }

                    if (readyToShowApp) {
                        val initialDestination = remember {
                            if (onboardingDone == true) Routes.HOME else Routes.ONBOARDING
                        }
                        val quickSlot by widgetSlot.collectAsStateWithLifecycle()
                        val openNavNonce by openLiveNavigationNonce.collectAsStateWithLifecycle()
                        PyrTransitNavGraph(
                            startDestination = initialDestination,
                            widgetSlot = quickSlot,
                            consumeWidget = { widgetSlot.value = null },
                            openLiveNavigationNonce = openNavNonce,
                            onConsumedOpenLiveNavigation = { openLiveNavigationNonce.value = 0L }
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_pyrtransit_logo),
                                    contentDescription = "PyrTransit",
                                    modifier = Modifier.size(92.dp)
                                )
                                Text(
                                    text = "PyrTransit",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 2.6.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun isAutoUpdateNetworkAllowed(wifiOnly: Boolean): Boolean =
        GtfsSyncWorker.isAutoUpdateNetworkAllowed(
            wifiOnly = wifiOnly,
            isUnmetered = GtfsSyncWorker.isOnUnmeteredNetwork(this),
            hasInternet = GtfsSyncWorker.hasInternetConnection(this)
        )

    /**
     * Тихая проверка обновлений расписания ZTM при запуске приложения (в фоне на IO):
     * если вышла новая версия маршрутов/расписания — автоматически скачивает и обновляет граф.
     */
    private fun checkAndAutoUpdateScheduleInBackground(forceEmergencyFallback: Boolean = false) {
        lifecycleScope.launch(Dispatchers.IO) {
            suspendRunCatching {
                val hasData = transitGraphRepository.hasDatabaseData()
                val localMeta = preferencesRepository.getSyncMetadata()
                val todayEpochDay = TransitTime.nowWarsawDate().toEpochDay()

                if (AppConfig.isPrebuiltScheduleConfigured()) {
                    val remote = prebuiltDbDownloader.fetchRemoteVersion()
                    val remoteUsable = remote != null &&
                        remote.formatVersion >= 2 &&
                        (remote.baseEpochDay <= 0 ||
                            todayEpochDay <= remote.baseEpochDay.toLong() + RaptorBinaryStore.VALIDITY_WINDOW_DAYS)
                    if (remote != null && remoteUsable) {
                        val hasRail = transitGraphRepository.hasRailData()
                        val needsRailRepair = remote.railTripsCount > 0 && !hasRail
                        val remoteBinSha = remote.raptorBinSha256
                        val isSame = hasData &&
                            !needsRailRepair &&
                            !transitGraphRepository.todayUncoveredByHybrid &&
                            !remoteBinSha.isNullOrBlank() &&
                            localMeta.prebuiltDbSha256 != null &&
                            localMeta.prebuiltDbSha256.equals(remoteBinSha, ignoreCase = true) &&
                            !remote.uiMetaSha256.isNullOrBlank() &&
                            localMeta.prebuiltUiSha256.equals(remote.uiMetaSha256, ignoreCase = true)
                        if (!isSame) {
                            val synced = suspendRunCatching {
                                prebuiltDbDownloader.syncFromGitHubReleases(
                                    forceDownload = needsRailRepair || forceEmergencyFallback
                                ).collect()
                                val reloaded = transitGraphRepository.reloadForToday(preferDiskCache = false)
                                reloaded != null && reloaded.stopCount > 0
                            }.getOrDefault(false)
                            if (synced) return@suspendRunCatching
                        } else {
                            return@suspendRunCatching
                        }
                    }
                    // Не перезаписываем предсобранную гибридную базу через ZTM-only GtfsImporter при временном сбое сети
                    if (hasData && !forceEmergencyFallback) return@suspendRunCatching
                }

                // Аварийный потоковый импорт актуального архива ZTM на сегодняшнюю дату
                val headers = gtfsImporter.fetchRemoteHeaders()
                val unchanged = hasData && !forceEmergencyFallback && headers != null && (
                    (!headers.etag.isNullOrBlank() && headers.etag == localMeta.etag) ||
                        (!headers.lastModified.isNullOrBlank() && headers.lastModified == localMeta.lastModified) ||
                        (!headers.archiveName.isNullOrBlank() && headers.archiveName == localMeta.archiveName)
                    )
                if (!unchanged) {
                    gtfsImporter.downloadAndImport().collect()
                    transitGraphRepository.reloadForToday(preferDiskCache = false)
                }
            }
        }
    }
}

@Composable
private fun RequestStartupPermissionsOnce(firstLaunch: Boolean) {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { }
    )
    LaunchedEffect(Unit) {
        // Раздельные запросы при старте могут конфликтовать и вернуть пустой результат.
        val permissions = buildList {
            if (firstLaunch && android.os.Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        launcher.launch(permissions.toTypedArray())
    }
}

private object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val LIVE_MAP = "live_map"
    const val RESULTS = "results"
    const val DETAILS = "details"
    const val LIVE_NAVIGATION = "live_navigation"
    const val SETTINGS_TAB = "settings_tab"
    const val SETTINGS_PUSH = "settings_push"
    const val TIMETABLES = "timetables"
}

@Composable
private fun PyrTransitNavGraph(
    startDestination: String,
    widgetSlot: QuickDestinationSlot?,
    consumeWidget: () -> Unit,
    openLiveNavigationNonce: Long = 0L,
    onConsumedOpenLiveNavigation: () -> Unit = {}
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val s = LocalStrings.current

    LaunchedEffect(widgetSlot) {
        if (widgetSlot != null && currentRoute != null && currentRoute != Routes.ONBOARDING && currentRoute != Routes.HOME) {
            navController.navigate(Routes.HOME) {
                popUpTo(Routes.HOME)
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(openLiveNavigationNonce) {
        if (openLiveNavigationNonce > 0L) {
            onConsumedOpenLiveNavigation()
            navController.navigate(Routes.LIVE_NAVIGATION) {
                launchSingleTop = true
            }
        }
    }

    val tabRoutes = setOf(Routes.HOME, Routes.LIVE_MAP, Routes.TIMETABLES, Routes.SETTINGS_TAB)
    val showBottomBar = currentRoute in tabRoutes
    val isGlass = isLiquidGlassTheme
    val isZtm = isZtmPoznanTheme

    fun navigateToTab(route: String) {
        if (currentRoute == route || navController.currentDestination?.route == route) {
            return
        }
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val navItems = remember(s) {
        listOf(
            LiquidGlassNavItem(Routes.HOME, s.navRoute, Icons.Default.Directions),
            LiquidGlassNavItem(Routes.LIVE_MAP, s.navMap, Icons.Default.Map),
            LiquidGlassNavItem(Routes.TIMETABLES, s.timetables, Icons.Default.Schedule),
            LiquidGlassNavItem(Routes.SETTINGS_TAB, s.settings, Icons.Default.Tune)
        )
    }
    val selectedIndex = navItems.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
    val widthDp = LocalConfiguration.current.screenWidthDp
    val compactNav = remember(measurer, labelStyle, navItems, widthDp, density, isGlass) {
        val tabWidth = (widthDp - if (isGlass) 44 else 0) / navItems.size
        val available = with(density) { (tabWidth - 8).dp.roundToPx() }
        navItems.any { measurer.measure(it.label, labelStyle, softWrap = false).size.width > available }
    }

    if (isGlass && !compactNav) {
        GlassScreen(provideFrost = showBottomBar && currentRoute != Routes.LIVE_MAP) {
            CompositionLocalProvider(
                LocalFloatingNavBarBottomPadding provides if (showBottomBar) 96.dp else 0.dp,
                LocalContentColor provides MaterialTheme.colorScheme.onBackground
            ) {
                PyrTransitNavHost(
                    navController = navController,
                    startDestination = startDestination,
                    widgetSlot = widgetSlot,
                    consumeWidget = consumeWidget,
                    tabRoutes = tabRoutes
                )
            }

            AnimatedVisibility(
                visible = showBottomBar,
                enter = slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(200)),
                exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                LiquidGlassFloatingNavBar(
                    items = navItems,
                    selectedIndex = selectedIndex,
                    onSelect = { idx ->
                        navItems.getOrNull(idx)?.let { navigateToTab(it.route) }
                    }
                )
            }
        }
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(140))
            ) {
                Column {
                    if (isZtm) {
                        ZtmPoznanAccentStripe(height = 2.5.dp)
                    } else {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    if (compactNav) {
                        Text(
                            text = navItems[selectedIndex].label,
                            style = labelStyle,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                        )
                    }
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        val navColors = if (isZtm) {
                            NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        } else {
                            NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onSurface,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                indicatorColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                        navItems.forEach { item ->
                            NavigationBarItem(
                                selected = item.route == currentRoute,
                                onClick = { navigateToTab(item.route) },
                                icon = { Icon(item.icon, contentDescription = if (compactNav) item.label else null) },
                                label = if (compactNav) null else { { Text(item.label) } },
                                colors = navColors
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        val bottomInset = innerPadding.calculateBottomPadding()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomInset)
                .consumeWindowInsets(PaddingValues(bottom = bottomInset))
        ) {
            PyrTransitNavHost(
                navController = navController,
                startDestination = startDestination,
                widgetSlot = widgetSlot,
                consumeWidget = consumeWidget,
                tabRoutes = tabRoutes
            )
        }
    }
}

@Composable
private fun PyrTransitNavHost(
    navController: androidx.navigation.NavHostController,
    startDestination: String,
    widgetSlot: QuickDestinationSlot?,
    consumeWidget: () -> Unit,
    tabRoutes: Set<String>
) {
    NavHost(
                navController = navController,
                startDestination = startDestination,
                enterTransition = {
                    val fromTab = initialState.destination.route in tabRoutes
                    val toTab = targetState.destination.route in tabRoutes
                    if (fromTab && toTab) {
                        fadeIn(animationSpec = tween(200, easing = FastOutSlowInEasing))
                    } else {
                        slideInHorizontally(
                            animationSpec = tween(260, easing = FastOutSlowInEasing),
                            initialOffsetX = { it / 7 }
                        ) + fadeIn(animationSpec = tween(220))
                    }
                },
                exitTransition = {
                    val fromTab = initialState.destination.route in tabRoutes
                    val toTab = targetState.destination.route in tabRoutes
                    if (fromTab && toTab) {
                        fadeOut(animationSpec = tween(160, easing = FastOutSlowInEasing))
                    } else {
                        slideOutHorizontally(
                            animationSpec = tween(240, easing = FastOutSlowInEasing),
                            targetOffsetX = { -it / 12 }
                        ) + fadeOut(animationSpec = tween(180))
                    }
                },
                popEnterTransition = {
                    slideInHorizontally(
                        animationSpec = tween(260, easing = FastOutSlowInEasing),
                        initialOffsetX = { -it / 10 }
                    ) + fadeIn(animationSpec = tween(220))
                },
                popExitTransition = {
                    slideOutHorizontally(
                        animationSpec = tween(240, easing = FastOutSlowInEasing),
                        targetOffsetX = { it / 7 }
                    ) + fadeOut(animationSpec = tween(180))
                }
            ) {
                composable(Routes.ONBOARDING) {
                    val canGoBack = navController.previousBackStackEntry != null
                    OnboardingScreen(
                        showBackButton = canGoBack,
                        onBack = { navController.popBackStack() },
                        onFinished = {
                            if (canGoBack) {
                                navController.popBackStack()
                            } else {
                                navController.navigate(Routes.HOME) {
                                    popUpTo(Routes.ONBOARDING) { inclusive = true }
                                }
                            }
                        }
                    )
                }

                composable(Routes.HOME) {
                    HomeScreen(
                        widgetSlot = widgetSlot,
                        consumeWidget = consumeWidget,
                        onOpenRouteResults = {
                            navController.navigate(Routes.RESULTS)
                        },
                        onOpenSyncSettings = {
                            navController.navigate(Routes.ONBOARDING)
                        },
                        onOpenSettings = {
                            navController.navigate(Routes.SETTINGS_PUSH)
                        },
                        onResumeLiveNavigation = {
                            navController.navigate(Routes.LIVE_NAVIGATION) {
                                launchSingleTop = true
                            }
                        }
                    )
                }

                composable(Routes.LIVE_MAP) {
                    LiveMapScreen()
                }

                composable(Routes.RESULTS) {
                    RouteResultsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenDetails = { navController.navigate(Routes.DETAILS) },
                        onOpenSync = { navController.navigate(Routes.ONBOARDING) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS_PUSH) }
                    )
                }

                composable(Routes.DETAILS) {
                    RouteDetailsScreen(
                        onBack = { navController.popBackStack() },
                        onStartLiveNavigation = { navController.navigate(Routes.LIVE_NAVIGATION) }
                    )
                }

                composable(Routes.LIVE_NAVIGATION) {
                    LiveNavigationScreen(
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.SETTINGS_TAB) {
                    SettingsScreen(
                        showBackButton = false,
                        onBack = {},
                        onOpenSyncAndMap = { navController.navigate(Routes.ONBOARDING) }
                    )
                }

                composable(Routes.SETTINGS_PUSH) {
                    SettingsScreen(
                        openTripSettings = true,
                        onBack = { navController.popBackStack() },
                        onOpenSyncAndMap = { navController.navigate(Routes.ONBOARDING) }
                    )
                }

                composable(Routes.TIMETABLES) {
                    TimetablesScreen(
                        showBackButton = false,
                        onBack = { navController.popBackStack() },
                        onOpenSync = { navController.navigate(Routes.ONBOARDING) }
                    )
                }
            }
}
