package pl.poznan.pyrtransit.config

import pl.poznan.pyrtransit.BuildConfig

/** Централизованная конфигурация URL-источников и параметров приложения. */
object AppConfig {

    const val APP_USER_AGENT = "PyrTransit/${BuildConfig.VERSION_NAME} (+https://github.com/gomania6/pyrtransit)"
    const val PRIVACY_POLICY_URL = "https://gomania6.github.io/pyrtransit/privacy.html"

    // Внешние демо-эндпоинты (по умолчанию отключены в release-сборках)
    const val PHOTON_API_URL = "https://photon.komoot.io/api/"
    val ENABLE_PUBLIC_DEMO_PHOTON: Boolean = BuildConfig.ENABLE_PUBLIC_DEMO_PHOTON

    const val OSRM_FOOT_BASE_URL = "https://routing.openstreetmap.de/routed-foot/route/v1/foot"
    val ENABLE_PUBLIC_DEMO_OSRM: Boolean = BuildConfig.ENABLE_PUBLIC_DEMO_OSRM

    const val PROTOMAPS_GLYPHS_URL =
        "https://protomaps.github.io/basemaps-assets/fonts/{fontstack}/{range}.pbf"

    // ZTM Poznań — статический GTFS
    const val ZTM_GTFS_CATALOG_URL = "https://www.ztm.poznan.pl/pl/dla-deweloperow/gtfsFiles"
    const val ZTM_OPEN_DATA_URL = "https://www.ztm.poznan.pl/otwarte-dane"
    const val ZTM_GTFS_DIRECT_ZIP_URL = "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGTFSFile"

    // ZTM Poznań — GTFS-RT, Komunikaty, сеть продаж и словарь бортов
    const val ZTM_GTFS_RT_TRIP_UPDATES_URL =
        "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGtfsRtFile?file=trip_updates.pb"
    const val ZTM_GTFS_RT_VEHICLE_POSITIONS_URL =
        "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGtfsRtFile?file=vehicle_positions.pb"
    const val ZTM_GTFS_RT_ALERTS_URL =
        "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGtfsRtFile?file=feeds.pb"
    const val ZTM_VEHICLE_DICTIONARY_URL =
        "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGtfsRtFile?file=vehicle_dictionary.csv"
    const val LOCAL_VEHICLE_DICTIONARY_FILENAME = "ztm_vehicle_dictionary.csv"

    const val ZTM_KOMUNIKATY_RSS_URL = "https://www.ztm.poznan.pl/pl/komunikaty/rss"
    const val ZTM_KOMUNIKATY_HTML_URL = "https://www.ztm.poznan.pl/pl/komunikaty/"

    const val ZTM_SALES_NETWORK_API_URL =
        "https://www.ztm.poznan.pl/wp-json/ztm-api/v1/getSalesNetwork"
    const val ZTM_SALES_NETWORK_PAGE_FALLBACK_URL =
        "https://www.ztm.poznan.pl/wszystko-o-biletach/sprzedaz-biletow/"
    const val LOCAL_SALES_POINTS_FILENAME = "ztm_sales_points.json"

    // Офлайн-карта (PMTiles) и OSM-паки (GitHub Releases — map-v1)
    const val MAP_DOWNLOAD_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/map-v1/poznan.pmtiles"
    const val MAP_RELEASE_API = "https://api.github.com/repos/gomania6/pyrtransit/releases/tags/map-v1"
    const val MAP_VERSION_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/map-v1/map_version.json"
    const val LOCAL_MAP_FILENAME = "poznan.pmtiles"

    const val PEDESTRIAN_GRAPH_GZ_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/map-v1/pedestrian_graph.bin.gz"
    const val LOCAL_PEDESTRIAN_GRAPH_FILENAME = "pedestrian_graph.bin"

    const val ADDRESSES_DB_GZ_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/map-v1/poznan_addresses.db.gz"
    const val LOCAL_ADDRESSES_DB_FILENAME = "poznan_addresses.db"

    // Предсобранное гибридное расписание RAPTOR CSR + UI Meta DB (GitHub Releases)
    const val SCHEDULE_VERSION_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/version.json"
    const val SCHEDULE_RAPTOR_BIN_GZ_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/raptor_engine.bin.gz"
    const val SCHEDULE_UI_META_GZ_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/ui_meta.db.gz"

    const val LOCAL_RAPTOR_BIN_FILENAME = "raptor_engine.bin"
    const val LOCAL_RAPTOR_PREV_BIN_FILENAME = "raptor_engine_prev.bin"
    const val LOCAL_UI_META_FILENAME = "ui_meta.db"
    const val LOCAL_UI_META_PREV_FILENAME = "ui_meta_prev.db"

    const val SCHEDULE_PREV_VERSION_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/schedule-prev/version.json"
    const val SCHEDULE_RELEASES_API_URL =
        "https://api.github.com/repos/gomania6/pyrtransit/releases?per_page=10"

    /** Имя локальной Room-БД для резервного прямого импорта GTFS ZIP. */
    const val DATABASE_NAME = "ztm_poznan_gtfs.db"

    fun isPrebuiltScheduleConfigured(): Boolean =
        !SCHEDULE_VERSION_URL.contains("/USER/REPO/") && !SCHEDULE_RAPTOR_BIN_GZ_URL.contains("/USER/REPO/")

    // Параметры маршрутизации и синхронизации
    const val GTFS_RT_POLL_INTERVAL_MS = 20_000L
    const val FOOTPATH_MAX_DISTANCE_METERS = RoutingConfig.MAX_TRANSFER_WALK_METERS.toDouble()
    const val ORIGIN_WALK_MAX_DISTANCE_METERS = RoutingConfig.MAX_INITIAL_WALK_METERS
    const val WALKING_SPEED_MPS = RoutingConfig.WALK_SPEED_MPS
    const val RAPTOR_MAX_TRANSFERS = RoutingConfig.MAX_ROUNDS - 1
    const val GTFS_DB_BATCH_SIZE = 3_000

    /** Координаты центра Познани по умолчанию (Rondo Kaponiera / Stary Rynek). */
    const val POZNAN_CENTER_LAT = 52.4082
    const val POZNAN_CENTER_LON = 16.9125
}
