package pl.poznan.pyrtransit.config

/**
 * Централизованная конфигурация всех URL-источников и параметров Zero-Backend архитектуры.
 */
object AppConfig {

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

    /** Лента объявлений Komunikaty ZTM Poznań (лёгкий фоллбек с ETag и лимитом трафика) */
    const val ZTM_KOMUNIKATY_RSS_URL = "https://www.ztm.poznan.pl/pl/komunikaty/rss"
    const val ZTM_KOMUNIKATY_HTML_URL = "https://www.ztm.poznan.pl/pl/komunikaty/"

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
    // 4. «Бесплатный сервер» через GitHub Actions (готовая SQLite-база)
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

    /** Локальное имя лёгкой UI SQLite-базы в `context.filesDir`. */
    const val LOCAL_UI_META_FILENAME = "ui_meta.db"

    /** Сжатая готовая SQLite-база расписаний (legacy fallback). */
    const val SCHEDULE_DB_GZ_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/poznan_schedule.db.gz"

    /** Предсобранный бинарный бандл готовых графов RAPTOR (legacy fallback). */
    const val SCHEDULE_RAPTOR_BUNDLE_URL =
        "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest/raptor_graphs.bundle.gz"

    /** Имя локального файла базы Room (legacy) */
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
    const val FOOTPATH_MAX_DISTANCE_METERS = 350.0

    /** Максимальный радиус пешего подхода от адреса/GPS пользователя до начальной остановки, в метрах */
    const val ORIGIN_WALK_MAX_DISTANCE_METERS = 800.0

    /** Средняя скорость пешехода (~4.5 км/ч = 75 м/мин = 1.25 м/с) */
    const val WALKING_SPEED_MPS = 1.25

    /** Максимум пересадок в алгоритме RAPTOR */
    const val RAPTOR_MAX_TRANSFERS = 3

    /** Размер батча при потоковой вставке CSV в Room */
    const val GTFS_DB_BATCH_SIZE = 3_000

    /** Координаты центра Познани (Stary Rynek / Rondo Kaponiera) по умолчанию */
    const val POZNAN_CENTER_LAT = 52.4082
    const val POZNAN_CENTER_LON = 16.9125
}
