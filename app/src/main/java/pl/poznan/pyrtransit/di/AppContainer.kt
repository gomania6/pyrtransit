package pl.poznan.pyrtransit.di

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import okhttp3.OkHttpClient
import pl.poznan.pyrtransit.PyrTransitApp
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.gtfs.GtfsImporter
import pl.poznan.pyrtransit.data.gtfs.PrebuiltDbDownloader
import pl.poznan.pyrtransit.data.local.DatabaseHolder
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import pl.poznan.pyrtransit.data.local.UiMetaDatabase
import pl.poznan.pyrtransit.data.local.navigation.UserNavigationDatabase
import pl.poznan.pyrtransit.data.local.navigation.WalkShortcutRepository
import pl.poznan.pyrtransit.data.location.AddressSearchProvider
import pl.poznan.pyrtransit.data.location.LocationProvider
import pl.poznan.pyrtransit.data.location.OfflineAddressDatabase
import pl.poznan.pyrtransit.data.location.PedestrianRouter
import pl.poznan.pyrtransit.data.location.ReverseGeocoder
import pl.poznan.pyrtransit.data.location.WalkingRouteProvider
import pl.poznan.pyrtransit.data.map.MapDownloader
import pl.poznan.pyrtransit.data.realtime.GtfsRtClient
import pl.poznan.pyrtransit.data.realtime.RealtimeRepository
import pl.poznan.pyrtransit.data.realtime.VehicleDictionaryRepository
import pl.poznan.pyrtransit.data.realtime.ZtmAlertsRepository
import pl.poznan.pyrtransit.data.sales.SalesPointsRepository
import pl.poznan.pyrtransit.domain.navigation.LiveRerouteEngine
import pl.poznan.pyrtransit.domain.navigation.TripNavigationStateMachine
import pl.poznan.pyrtransit.domain.routing.RaptorEngine
import pl.poznan.pyrtransit.domain.routing.TransitGraphRepository
import pl.poznan.pyrtransit.ui.details.RouteDetailsViewModel
import pl.poznan.pyrtransit.ui.home.HomeViewModel
import pl.poznan.pyrtransit.ui.map.LiveMapViewModel
import pl.poznan.pyrtransit.ui.navigation.LiveNavigationViewModel
import pl.poznan.pyrtransit.ui.onboarding.OnboardingViewModel
import pl.poznan.pyrtransit.ui.results.RouteResultsViewModel
import pl.poznan.pyrtransit.ui.settings.FavoriteTransfersViewModel
import pl.poznan.pyrtransit.ui.settings.SettingsViewModel
import pl.poznan.pyrtransit.ui.timetables.TimetablesViewModel
import java.util.concurrent.TimeUnit

internal val Context.appContainer: AppContainer
    get() = (applicationContext as PyrTransitApp).container

@Composable
internal inline fun <reified VM : ViewModel> appViewModel(): VM =
    viewModel(factory = LocalContext.current.appContainer.factory)

internal class AppContainer(context: Context) {
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val request = if (original.header("User-Agent") == null) {
                    original.newBuilder()
                        .header("User-Agent", AppConfig.APP_USER_AGENT)
                        .build()
                } else {
                    original
                }
                chain.proceed(request)
            }
            .build()
    }

    val databaseHolder by lazy { DatabaseHolder(context) }
    private val uiMetaDatabase by lazy { UiMetaDatabase(context) }
    private val navigationDb by lazy { UserNavigationDatabase.create(context) }
    val preferencesRepository by lazy { PreferencesRepository(context) }
    val locationProvider by lazy { LocationProvider(context) }
    val offlineAddressDatabase by lazy { OfflineAddressDatabase(context) }
    private val reverseGeocoder by lazy { ReverseGeocoder(context, offlineAddressDatabase) }
    val addressSearchProvider by lazy {
        AddressSearchProvider(context, http, offlineAddressDatabase, navigationDb.geocodedAddressDao())
    }
    val pedestrianRouter by lazy {
        val online = if (AppConfig.ENABLE_PUBLIC_DEMO_OSRM) {
            WalkingRouteProvider(http)
        } else {
            null
        }
        PedestrianRouter(context, online)
    }
    val mapDownloader by lazy { MapDownloader(context, http, preferencesRepository) }
    val prebuiltDbDownloader by lazy {
        PrebuiltDbDownloader(
            context = context,
            okHttpClient = http,
            databaseHolder = databaseHolder,
            preferencesRepository = preferencesRepository,
            transitGraphRepository = transitGraphRepository
        )
    }
    val gtfsImporter by lazy { GtfsImporter(databaseHolder, http, preferencesRepository) }
    private val gtfsRtClient by lazy { GtfsRtClient(http) }
    val vehicleDictionaryRepository by lazy { VehicleDictionaryRepository(context, http) }
    val realtimeRepository by lazy { RealtimeRepository(gtfsRtClient, vehicleDictionaryRepository) }
    private val ztmAlertsRepository by lazy { ZtmAlertsRepository(context, http, gtfsRtClient) }
    val salesPointsRepository by lazy { SalesPointsRepository(context, http) }
    val walkShortcutRepository by lazy { WalkShortcutRepository(navigationDb.walkShortcutDao()) }
    private val raptorEngine by lazy { RaptorEngine(pedestrianRouter, walkShortcutRepository) }
    val stateMachine by lazy { TripNavigationStateMachine() }
    val liveRerouteEngine by lazy { LiveRerouteEngine(raptorEngine) }
    val transitGraphRepository by lazy {
        TransitGraphRepository(
            databaseHolder = databaseHolder,
            uiMetaDatabase = uiMetaDatabase,
            realtimeRepository = realtimeRepository
        )
    }

    val factory by lazy {
        viewModelFactory {
            initializer {
                FavoriteTransfersViewModel(
                    preferencesRepository,
                    transitGraphRepository,
                    pedestrianRouter,
                    mapDownloader,
                    locationProvider
                )
            }
            initializer {
                RouteDetailsViewModel(
                    transitGraphRepository,
                    realtimeRepository,
                    mapDownloader,
                    pedestrianRouter,
                    preferencesRepository,
                    salesPointsRepository
                )
            }
            initializer {
                HomeViewModel(
                    transitGraphRepository,
                    raptorEngine,
                    realtimeRepository,
                    locationProvider,
                    preferencesRepository,
                    addressSearchProvider,
                    reverseGeocoder,
                    mapDownloader,
                    stateMachine
                )
            }
            initializer {
                LiveMapViewModel(
                    realtimeRepository,
                    transitGraphRepository,
                    mapDownloader,
                    locationProvider,
                    salesPointsRepository
                )
            }
            initializer {
                LiveNavigationViewModel(
                    stateMachine,
                    liveRerouteEngine,
                    transitGraphRepository,
                    realtimeRepository,
                    preferencesRepository,
                    mapDownloader
                )
            }
            initializer {
                OnboardingViewModel(
                    mapDownloader,
                    prebuiltDbDownloader,
                    gtfsImporter,
                    transitGraphRepository,
                    preferencesRepository,
                    pedestrianRouter,
                    offlineAddressDatabase,
                    addressSearchProvider
                )
            }
            initializer {
                RouteResultsViewModel(
                    transitGraphRepository,
                    raptorEngine,
                    realtimeRepository,
                    locationProvider,
                    preferencesRepository,
                    pedestrianRouter,
                    reverseGeocoder
                )
            }
            initializer {
                SettingsViewModel(
                    preferencesRepository,
                    transitGraphRepository,
                    mapDownloader,
                    vehicleDictionaryRepository,
                    salesPointsRepository
                )
            }
            initializer {
                TimetablesViewModel(
                    transitGraphRepository,
                    mapDownloader,
                    ztmAlertsRepository,
                    preferencesRepository,
                    pedestrianRouter,
                    realtimeRepository
                )
            }
        }
    }
}
