package pl.poznan.pyrtransit.config

import pl.poznan.pyrtransit.BuildConfig

/**
 * Централизованная конфигурация всех URL-источников и параметров Zero-Backend архитектуры.
 */
object AppConfig {

    /** Единый User-Agent приложения для внешних HTTP-запросов (требуется политиками OSM/Photon/OSRM). */
    const val APP_USER_AGENT = "PyrTransit/${BuildConfig.VERSION_NAME} (+https://github.com/gomania6/pyrtransit)"

    /** Страница политики конфиденциальности приложения (GitHub Pages, 5 языков). */
    const val PRIVACY_POLICY_URL = "https://gomania6.github.io/pyrtransit/privacy.html"

    // -------------------------------------------------------------------------
    // 0. Внешние общественные/демо-эндпоинты и флаги dev/prod
    // -------------------------------------------------------------------------
    /**
     * Публичный демо-сервер Photon (Komoot).
     * Fair-use без SLA; не предназначен для высоконагруженного продакшена.
     * По умолчанию отключён в release-сборках (`BuildConfig.ENABLE_PUBLIC_DEMO_PHOTON = false`);
     * в release используются офлайн-БД FTS5, локальный Room-кэш и системный Android Geocoder.
     */
    const val PHOTON_API_URL = "https://photon.komoot.io/api/"
    val ENABLE_PUBLIC_DEMO_PHOTON: Boolean = BuildConfig.ENABLE_PUBLIC_DEMO_PHOTON

    /**
     * Публичный демо-сервер OSRM Foot (FOSSGIS / routing.openstreetmap.de).
     * Ограничение 1 req/s, без SLA, не предназначен для продакшен-приложений.
     * По умолчанию отключён в release-сборках (`BuildConfig.ENABLE_PUBLIC_DEMO_OSRM = false`);
     * в release используются офлайн-граф `pedestrian_graph.bin` (A*) и детерминированный fallback.
     */
    const val OSRM_FOOT_BASE_URL = "https://routing.openstreetmap.de/routed-foot/route/v1/foot"
    val ENABLE_PUBLIC_DEMO_OSRM: Boolean = BuildConfig.ENABLE_PUBLIC_DEMO_OSRM

    /**
     * Шрифтовые глифы Protomaps (GitHub Pages).
     * Требует интернет при первом рендеринге текстовых подписей на карте (до локального кэширования).
     * См. ATTRIBUTION.md для подробностей и рекомендаций по self-hosting / локальному бандлингу.
     */
    const val PROTOMAPS_GLYPHS_URL =
        "https://protomaps.github.io/basemaps-assets/fonts/{fontstack}/{range}.pbf"

    // -------------------------------------------------------------------------
    // 1. ZTM Poznań — Статический GTFS (расписания, остановки, тарифные зоны)
    // -------------------------------------------------------------------------
    /** Каталог файлов открытых данных ZTM Poznań */
    const val ZTM_GTFS_CATALOG_URL = "https://www.ztm.poznan.pl/pl/dla-deweloperow/gtfsFiles"

    /** Страница открытых данных ZTM Poznań */
    const val ZTM_OPEN_DATA_URL = "https://www.ztm.poznan.pl/otwarte-dane"

    /**
     * Прямая ссылка на актуальный ZIP-архив GTFS ZTM Poznań.
     * При отсутствии параметра `file` сервер ZTM всегда отдает самый свежий архив.
     */
    const val ZTM_GTFS_DIRECT_ZIP_URL = "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGTFSFile"

    // -------------------------------------------------------------------------
    // 2. ZTM Poznań — Real-Time GTFS-RT (без API-ключей)
    // -------------------------------------------------------------------------
    /** Прогноз прибытия и текущие задержки рейсов (Protobuf) */
    const val ZTM_GTFS_RT_TRIP_UPDATES_URL =
        "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGtfsRtFile?file=trip_updates.pb"

    /** Текущие GPS-координаты трамваев и автобусов (Protobuf) */
    const val ZTM_GTFS_RT_VEHICLE_POSITIONS_URL =
        "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGtfsRtFile?file=vehicle_positions.pb"

    /** Предупреждения и объявления ZTM (GTFS-RT ServiceAlerts, если активны) */
    const val ZTM_GTFS_RT_ALERTS_URL =
        "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGtfsRtFile?file=feeds.pb"

    /** Словарь транспортных средств ZTM Poznań (оснащение бортов по номеру 0–9999) */
    const val ZTM_VEHICLE_DICTIONARY_URL =
        "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGtfsRtFile?file=vehicle_dictionary.csv"

    /** Локальный офлайн-кэш словаря транспортных средств ZTM в `context.filesDir` */
    const val LOCAL_VEHICLE_DICTIONARY_FILENAME = "ztm_vehicle_dictionary.csv"

    /** Лента объявлений Komunikaty ZTM Poznań (лёгкий фоллбек с ETag и лимитом трафика) */
    const val ZTM_KOMUNIKATY_RSS_URL = "https://www.ztm.poznan.pl/pl/komunikaty/rss"
    const val ZTM_KOMUNIKATY_HTML_URL = "https://www.ztm.poznan.pl/pl/komunikaty/"

    /** Официальный REST API сети продаж билетов и билетоматов ZTM Poznań */
    const val ZTM_SALES_NETWORK_API_URL =
        "https://www.ztm.poznan.pl/wp-json/ztm-api/v1/getSalesNetwork"

    /** Официальная страница сети продаж ZTM (резервный источник `pointsData` при 404 на WP REST route) */
    const val ZTM_SALES_NETWORK_PAGE_FALLBACK_URL =
        "https://www.ztm.poznan.pl/wszystko-o-biletach/sprzedaz-biletow/"

    /** Локальный офлайн-кэш активных билетоматов и пунктов продаж ZTM в `context.filesDir` */
    const val LOCAL_SALES_POINTS_FILENAME = "ztm_sales_points.json"

    // -------------------------------------------------------------------------
    // 3. Офлайн-векторная карта (GitHub Releases — PMTiles)
    // -------------------------------------------------------------------------
    /**
     * Ссылка на релиз GitHub с офлайн-векторной картой Познани (.pmtiles).
     * >>> ЗАМЕНИТЕ `USER/REPO` НА ВАШ РЕПОЗИТОРИЙ GITHUB С РЕЛИЗОМ `poznan.pmtiles` <<<
     */
    const val MAP_DOWNLOAD_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/map-v1/poznan.pmtiles"

    /** Метаданные версии и контрольная сумма SHA-256 офлайн-карты и OSM-паков */
    const val MAP_VERSION_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/map-v1/map_version.json"

    /** Локальное имя файла карты в `context.filesDir` */
    const val LOCAL_MAP_FILENAME = "poznan.pmtiles"

    /** Сжатый бинарный граф пешеходных дорожек OSM (`PTWG` v1) */
    const val PEDESTRIAN_GRAPH_GZ_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/map-v1/pedestrian_graph.bin.gz"

    /** Локальное имя файла пешеходного графа в `context.filesDir` */
    const val LOCAL_PEDESTRIAN_GRAPH_FILENAME = "pedestrian_graph.bin"

    /** Сжатая офлайн SQLite-база адресов, улиц и POI с индексом FTS5 */
    const val ADDRESSES_DB_GZ_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/map-v1/poznan_addresses.db.gz"

    /** Локальное имя файла базы адресов в `context.filesDir` */
    const val LOCAL_ADDRESSES_DB_FILENAME = "poznan_addresses.db"

    // -------------------------------------------------------------------------
    // 4. «Бесплатный сервер» через GitHub Actions (гибридный граф RAPTOR CSR + UI Meta DB)
    // -------------------------------------------------------------------------
    /** Метаданные ночной сборки расписания (~100 байт). */
    const val SCHEDULE_VERSION_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/version.json"

    /** Сжатый бинарный граф RAPTOR (формат CSR `PYRT` v1 для `mmap`). */
    const val SCHEDULE_RAPTOR_BIN_GZ_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/raptor_engine.bin.gz"

    /** Сжатая лёгкая UI SQLite-база (`stops_ui`, `stops_fts`, `routes_ui`, `shapes_ui`). */
    const val SCHEDULE_UI_META_GZ_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/ui_meta.db.gz"

    /** Локальное имя бинарного графа RAPTOR в `context.filesDir`. */
    const val LOCAL_RAPTOR_BIN_FILENAME = "raptor_engine.bin"

    /** Резервный слот бинарного графа RAPTOR (предыдущий выпуск) для бесшовного покрытия сегодняшнего дня. */
    const val LOCAL_RAPTOR_PREV_BIN_FILENAME = "raptor_engine_prev.bin"

    /** Локальное имя лёгкой UI SQLite-базы в `context.filesDir`. */
    const val LOCAL_UI_META_FILENAME = "ui_meta.db"

    /** Резервный слот лёгкой UI SQLite-базы, парный к `raptor_engine_prev.bin`. */
    const val LOCAL_UI_META_PREV_FILENAME = "ui_meta_prev.db"

    /** Прямой URL резервного выпуска `schedule-prev` (без лимитов GitHub API и `per_page`). */
    const val SCHEDULE_PREV_VERSION_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/schedule-prev/version.json"

    /** GitHub Releases API (резервный поиск предыдущего выпуска расписания при холодном старте). */
    const val SCHEDULE_RELEASES_API_URL =
        "https://api.github.com/repos/gomania6/pyrtransit/releases?per_page=10"

    /** Имя локального файла базы Room (для прямого GTFS ZIP fallback) */
    const val DATABASE_NAME = "ztm_poznan_gtfs.db"

    /** Проверяет, подставил ли пользователь свой репозиторий вместо плейсхолдера USER/REPO */
    fun isPrebuiltScheduleConfigured(): Boolean =
        !SCHEDULE_VERSION_URL.contains("/USER/REPO/") && !SCHEDULE_RAPTOR_BIN_GZ_URL.contains("/USER/REPO/")

    // -------------------------------------------------------------------------
    // Параметры движка маршрутизации и синхронизации
    // -------------------------------------------------------------------------
    /** Интервал опроса GTFS-RT в миллисекундах (20 секунд) */
    const val GTFS_RT_POLL_INTERVAL_MS = 20_000L

    /** Максимальный радиус пеших пересадок (footpaths) между остановками, в метрах */
    const val FOOTPATH_MAX_DISTANCE_METERS = RoutingConfig.MAX_TRANSFER_WALK_METERS.toDouble()

    /** Максимальный радиус пешего подхода от адреса/GPS пользователя до начальной остановки, в метрах */
    const val ORIGIN_WALK_MAX_DISTANCE_METERS = RoutingConfig.MAX_INITIAL_WALK_METERS

    /** Средняя скорость пешехода (~4.5 км/ч = 75 м/мин = 1.25 м/с) */
    const val WALKING_SPEED_MPS = RoutingConfig.WALK_SPEED_MPS

    /** Максимум пересадок в алгоритме RAPTOR */
    const val RAPTOR_MAX_TRANSFERS = RoutingConfig.MAX_ROUNDS - 1

    /** Размер батча при потоковой вставке CSV в Room */
    const val GTFS_DB_BATCH_SIZE = 3_000

    /** Координаты центра Познани (Stary Rynek / Rondo Kaponiera) по умолчанию */
    const val POZNAN_CENTER_LAT = 52.4082
    const val POZNAN_CENTER_LON = 16.9125
}
