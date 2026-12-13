package pl.poznan.pyrtransit.di

import okhttp3.OkHttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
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

val appModule = module {
    single {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    single { DatabaseHolder(androidContext()) }
    single { UiMetaDatabase(androidContext()) }
    single { PreferencesRepository(androidContext()) }
    single { LocationProvider(androidContext()) }
    single { OfflineAddressDatabase(androidContext()) }
    single { ReverseGeocoder(androidContext(), get()) }
    single {
        AddressSearchProvider(
            context = androidContext(),
            baseHttpClient = get(),
            offlineAddressDatabase = get(),
            geocodedAddressDao = get<UserNavigationDatabase>().geocodedAddressDao()
        )
    }
    single { WalkingRouteProvider(get()) }
    single {
        val onlineFetcher = if (pl.poznan.pyrtransit.config.AppConfig.ENABLE_PUBLIC_DEMO_OSRM) {
            get<WalkingRouteProvider>()
        } else {
            null
        }
        PedestrianRouter(androidContext(), onlineFetcher)
    }
    single { MapDownloader(androidContext(), get(), get()) }
    single {
        PrebuiltDbDownloader(
            context = androidContext(),
            okHttpClient = get<OkHttpClient>(),
            databaseHolder = get<DatabaseHolder>(),
            preferencesRepository = get<PreferencesRepository>(),
            transitGraphRepository = get<TransitGraphRepository>()
        )
    }
    single { GtfsImporter(get(), get(), get()) }
    single { GtfsRtClient(get()) }
    single { VehicleDictionaryRepository(androidContext(), get()) }
    single { RealtimeRepository(get<GtfsRtClient>(), get()) }
    single { ZtmAlertsRepository(androidContext(), get(), get()) }
    single { SalesPointsRepository(androidContext(), get()) }
    single { UserNavigationDatabase.create(androidContext()) }
    single { WalkShortcutRepository(get<UserNavigationDatabase>().walkShortcutDao()) }
    single { RaptorEngine(get(), get()) }
    single { TripNavigationStateMachine() }
    single { LiveRerouteEngine(get()) }
    single {
        TransitGraphRepository(
            databaseHolder = get<DatabaseHolder>(),
            uiMetaDatabase = get<UiMetaDatabase>(),
            realtimeRepository = get<RealtimeRepository>()
        )
    }

    viewModel { OnboardingViewModel(get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { HomeViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { RouteResultsViewModel(get(), get(), get(), get(), get(), get(), get()) }
    viewModel { RouteDetailsViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { LiveNavigationViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { SettingsViewModel(get(), get(), get(), get(), get()) }
    viewModel { FavoriteTransfersViewModel(get(), get(), get(), get(), get()) }
    viewModel { TimetablesViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { LiveMapViewModel(get(), get(), get(), get(), get()) }
}
