package pl.poznan.pyrtransit.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.local.dao.GtfsDao
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Потокобезопасный контейнер для [GtfsDatabase], позволяющий безопасно
 * подменять локальный файл SQLite-базы на готовый `.db` из GitHub Releases
 * без перезапуска приложения.
 */
class DatabaseHolder(private val context: Context) {

    val appContext: Context get() = context

    fun getRaptorBinFile(): File = File(context.filesDir, AppConfig.LOCAL_RAPTOR_BIN_FILENAME)

    fun getRaptorPrevBinFile(): File = File(context.filesDir, AppConfig.LOCAL_RAPTOR_PREV_BIN_FILENAME)

    fun getUiMetaDbFile(): File = File(context.filesDir, AppConfig.LOCAL_UI_META_FILENAME)

    fun getUiMetaPrevDbFile(): File = File(context.filesDir, AppConfig.LOCAL_UI_META_PREV_FILENAME)

    private val lock = Any()

    @Volatile
    private var currentDb: GtfsDatabase = buildDatabase()

    val database: GtfsDatabase
        get() = currentDb

    val dao: GtfsDao
        get() = currentDb.gtfsDao()

    val graphCacheFile: File
        get() = File(context.cacheDir, "raptor_graph_v1.bin")

    fun getDatabaseFile(): File = context.getDatabasePath(AppConfig.DATABASE_NAME)

    fun hasNonEmptyDatabaseFile(): Boolean {
        val dbFile = getDatabaseFile()
        return dbFile.exists() && dbFile.length() > 0L
    }

    fun graphCacheFileForDate(dateYyyymmdd: Int): File =
        File(context.cacheDir, "raptor_graph_v1_$dateYyyymmdd.bin")

    fun tempGtfsZipFile(): File =
        File(context.cacheDir, "ztm_gtfs_download.zip.tmp")

    private val fingerprintFile: File
        get() = File(context.cacheDir, "raptor_db_fingerprint.txt")

    fun clearGraphCaches() {
        context.cacheDir.listFiles { f -> f.name.startsWith("raptor_graph_v1") }
            ?.forEach { runCatching { it.delete() } }
        runCatching { fingerprintFile.delete() }
    }

    /**
     * Атомарно удаляет повреждённые или несовместимые файлы основного гибридного графа
     * (`raptor_engine.bin` и `ui_meta.db` + журналы), не трогая резервный слот `prev`
     * (если не передано [includePrev] = true).
     */
    fun deleteHybridFilesAtomically(includePrev: Boolean = false) {
        val bin = getRaptorBinFile()
        val ui = getUiMetaDbFile()
        listOf(
            bin,
            File(bin.parentFile, "raptor_engine.tmp"),
            File("${bin.absolutePath}.tmp"),
            ui,
            File("${ui.absolutePath}.tmp"),
            File("${ui.absolutePath}-wal"),
            File("${ui.absolutePath}-shm"),
            File("${ui.absolutePath}-journal")
        ).forEach { f ->
            runCatching { if (f.exists()) f.delete() }
        }
        if (includePrev) {
            deletePrevHybridFilesAtomically()
        }
    }

    /**
     * Атомарно удаляет повреждённые или устаревшие файлы резервного слота
     * (`raptor_engine_prev.bin` и `ui_meta_prev.db` + журналы).
     */
    fun deletePrevHybridFilesAtomically() {
        val prevBin = getRaptorPrevBinFile()
        val prevUi = getUiMetaPrevDbFile()
        listOf(
            prevBin,
            File(prevBin.parentFile, "raptor_engine_prev.tmp"),
            File("${prevBin.absolutePath}.tmp"),
            prevUi,
            File("${prevUi.absolutePath}.tmp"),
            File("${prevUi.absolutePath}-wal"),
            File("${prevUi.absolutePath}-shm"),
            File("${prevUi.absolutePath}-journal")
        ).forEach { f ->
            runCatching { if (f.exists()) f.delete() }
        }
    }

    /**
     * Удаляет устаревшую тяжёлую Room-базу `ztm_poznan_gtfs.db` (~120–150 МБ) и дисковые кэши
     * `raptor_graph_v1_*.bin` после успешной установки компактного гибридного графа (`raptor_engine.bin` + `ui_meta.db`).
     */
    fun deleteLegacyRoomDatabase() {
        synchronized(lock) {
            val targetFile = context.getDatabasePath(AppConfig.DATABASE_NAME)
            val hasRoomFiles = targetFile.exists() ||
                File("${targetFile.absolutePath}-wal").exists() ||
                File("${targetFile.absolutePath}-shm").exists()
            if (hasRoomFiles) {
                runCatching { currentDb.close() }
                listOf(
                    targetFile,
                    File("${targetFile.absolutePath}-wal"),
                    File("${targetFile.absolutePath}-shm"),
                    File("${targetFile.absolutePath}-journal")
                ).forEach { f ->
                    runCatching { if (f.exists()) f.delete() }
                }
                currentDb = buildDatabase()
            }
            clearGraphCaches()
        }
    }

    /**
     * Удаляет временные файлы (`.tmp`, `.zip`, `.txt`), старые версии БД и кэши после краша или обновления
     * в `filesDir`, `databases` и `cacheDir`, сохраняя актуальные офлайн-данные.
     *
     * ВАЖНО: `includeTmpFiles` должен быть `true` ТОЛЬКО при холодном старте приложения (до начала загрузок),
     * чтобы не удалить `.tmp`-файлы параллельно идущего скачивания карты (`poznan.pmtiles.tmp`) или расписания!
     */
    fun cleanupTemporaryAndJunkFiles(
        hybridIsValid: Boolean = false,
        includeTmpFiles: Boolean = false
    ) {
        runCatching {
            val databasesDir = context.getDatabasePath(AppConfig.DATABASE_NAME).parentFile
            val dirs = listOfNotNull(context.filesDir, databasesDir, context.cacheDir).distinctBy { it.absolutePath }
            for (dir in dirs) {
                if (!dir.exists() || !dir.isDirectory) continue
                dir.listFiles()?.forEach { file ->
                    if (!file.isFile) return@forEach
                    val name = file.name
                    val isPreserved = name == AppConfig.LOCAL_RAPTOR_BIN_FILENAME ||
                        name == AppConfig.LOCAL_RAPTOR_PREV_BIN_FILENAME ||
                        name == AppConfig.LOCAL_UI_META_FILENAME ||
                        name == AppConfig.LOCAL_UI_META_PREV_FILENAME ||
                        name == AppConfig.LOCAL_PEDESTRIAN_GRAPH_FILENAME ||
                        name == AppConfig.LOCAL_SALES_POINTS_FILENAME ||
                        name == AppConfig.LOCAL_VEHICLE_DICTIONARY_FILENAME ||
                        name.startsWith(AppConfig.LOCAL_ADDRESSES_DB_FILENAME) ||
                        name.endsWith(".pmtiles", ignoreCase = true)
                    if (isPreserved) return@forEach

                    val isTempOrLegacy = (includeTmpFiles && name.endsWith(".tmp", ignoreCase = true)) ||
                        name.endsWith(".zip", ignoreCase = true) ||
                        name.endsWith(".txt", ignoreCase = true) ||
                        name.startsWith("poznan_schedule.db") ||
                        name.startsWith("poznan_schedule_download") ||
                        name.startsWith("raptor_graphs.bundle") ||
                        (hybridIsValid && name.startsWith("raptor_graph_v1"))
                    if (isTempOrLegacy) {
                        runCatching { file.delete() }
                    }
                }
            }
            if (hybridIsValid) {
                deleteLegacyRoomDatabase()
            }
        }
    }

    data class StorageBreakdown(
        val scheduleBytes: Long,
        val cacheBytes: Long,
        val mapBytes: Long,
        val totalBytes: Long
    )

    /**
     * Подсчитывает реальный размер файлов базы расписаний, кэша и офлайн-карты на устройстве.
     */
    fun computeStorageBreakdown(): StorageBreakdown {
        var scheduleBytes = 0L
        var mapBytes = 0L
        var cacheBytes = 0L

        fun File.safeSize(): Long = if (exists() && isFile) length() else 0L

        scheduleBytes += getRaptorBinFile().safeSize()
        scheduleBytes += getRaptorPrevBinFile().safeSize()
        scheduleBytes += getUiMetaDbFile().safeSize()
        scheduleBytes += getUiMetaPrevDbFile().safeSize()
        val roomDb = getDatabaseFile()
        scheduleBytes += roomDb.safeSize()
        scheduleBytes += File("${roomDb.absolutePath}-wal").safeSize()
        scheduleBytes += File("${roomDb.absolutePath}-shm").safeSize()

        val filesDir = context.filesDir
        filesDir.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            val n = f.name
            when {
                n.endsWith(".pmtiles", ignoreCase = true) ||
                    n == AppConfig.LOCAL_PEDESTRIAN_GRAPH_FILENAME ||
                    n.startsWith(AppConfig.LOCAL_ADDRESSES_DB_FILENAME) -> mapBytes += f.length()
                n == AppConfig.LOCAL_RAPTOR_BIN_FILENAME ||
                    n == AppConfig.LOCAL_RAPTOR_PREV_BIN_FILENAME ||
                    n == AppConfig.LOCAL_UI_META_FILENAME ||
                    n == AppConfig.LOCAL_UI_META_PREV_FILENAME -> Unit
                else -> cacheBytes += f.length()
            }
        }

        fun dirSize(dir: File?): Long {
            if (dir == null || !dir.exists()) return 0L
            var sum = 0L
            dir.walkTopDown().forEach { if (it.isFile) sum += it.length() }
            return sum
        }
        cacheBytes += dirSize(context.cacheDir)

        return StorageBreakdown(
            scheduleBytes = scheduleBytes,
            cacheBytes = cacheBytes,
            mapBytes = mapBytes,
            totalBytes = scheduleBytes + cacheBytes + mapBytes
        )
    }

    fun pruneOldGraphCaches(keepDateYyyymmdd: Int) {
        context.cacheDir.listFiles { f -> f.name.startsWith("raptor_graph_v1_") && f.name.endsWith(".bin") }
            ?.forEach { file ->
                val datePart = file.name.removePrefix("raptor_graph_v1_").removeSuffix(".bin").toIntOrNull()
                if (datePart != null && datePart < keepDateYyyymmdd) {
                    runCatching { file.delete() }
                }
            }
    }

    /**
     * Возвращает стабильный fingerprint текущей базы SQLite, не зависящий от изменений `lastModified()`
     * при переходе SQLite в WAL-режим или checkpoint'ах Room. Сбрасывается при каждом обновлении БД.
     */
    fun getDatabaseFingerprint(): Long {
        val dbFile = context.getDatabasePath(AppConfig.DATABASE_NAME)
        if (!dbFile.exists()) return 0L
        runCatching {
            if (fingerprintFile.exists()) {
                val saved = fingerprintFile.readText().trim().toLongOrNull()
                if (saved != null && saved != 0L) return saved
            }
        }
        val computed = (dbFile.length() * 31L + dbFile.lastModified()).let { if (it == 0L) 1L else it }
        runCatching {
            fingerprintFile.parentFile?.mkdirs()
            fingerprintFile.writeText(computed.toString())
        }
        return computed
    }

    private fun writeStableFingerprint(dbFile: File): Long {
        val value = (dbFile.length() * 31L + System.currentTimeMillis()).let { if (it == 0L) 1L else it }
        runCatching {
            fingerprintFile.parentFile?.mkdirs()
            fingerprintFile.writeText(value.toString())
        }
        return value
    }

    private fun buildDatabase(): GtfsDatabase =
        Room.databaseBuilder(
            context.applicationContext,
            GtfsDatabase::class.java,
            AppConfig.DATABASE_NAME
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .fallbackToDestructiveMigration()
            .build()

    /**
     * Закрывает текущую базу Room, удаляет WAL/SHM-журналы, атомарно подменяет
     * файл базы на [downloadedDbFile] и открывает новый экземпляр Room.
     */
    fun replaceDatabaseFile(downloadedDbFile: File) {
        synchronized(lock) {
            currentDb.close()

            val targetFile = context.getDatabasePath(AppConfig.DATABASE_NAME)
            targetFile.parentFile?.mkdirs()

            File("${targetFile.absolutePath}-wal").delete()
            File("${targetFile.absolutePath}-shm").delete()
            File("${targetFile.absolutePath}-journal").delete()
            clearGraphCaches()

            if (targetFile.exists() && !targetFile.delete()) {
                throw IOException("Не удалось удалить старую базу ${targetFile.name}")
            }
            if (!downloadedDbFile.renameTo(targetFile)) {
                downloadedDbFile.copyTo(targetFile, overwrite = true)
                downloadedDbFile.delete()
            }

            currentDb = buildDatabase()
            // Сразу открываем базу (инициализируем WAL-заголовок) и фиксируем стабильный fingerprint,
            // чтобы предсобранный бандл RAPTOR не инвалидировался на первом же SQL-запросе
            runCatching { currentDb.openHelper.readableDatabase }
            writeStableFingerprint(targetFile)
        }
    }

    companion object {
        /**
         * Бесшовная двухслотовая ротация файлов расписания:
         * 1. Если [rotateCurrentToPrev] == true и текущий рабочий [binFile] существует —
         *    перемещает его в резервный слот [binPrevFile] (перезаписывая более старый `prev`),
         *    аналогично переносит парный [uiFile] → [uiPrevFile].
         * 2. Перемещает новый провалидированный [binTmp] → [binFile] (и [uiTmp] → [uiFile]).
         */
        fun rotateAndReplaceScheduleFiles(
            binTmp: File,
            binFile: File,
            binPrevFile: File,
            uiTmp: File? = null,
            uiFile: File? = null,
            uiPrevFile: File? = null,
            rotateCurrentToPrev: Boolean = true
        ) {
            if (!binTmp.exists() || binTmp.length() <= 0L) {
                throw IOException("Временный файл ${binTmp.name} отсутствует или пуст")
            }
            if (uiTmp != null && (!uiTmp.exists() || uiTmp.length() <= 0L)) {
                throw IOException("Временный файл ${uiTmp.name} отсутствует или пуст")
            }

            if (rotateCurrentToPrev && binFile.exists() && binFile.length() > 0L) {
                atomicReplaceFile(binFile, binPrevFile)
                if (uiFile != null && uiPrevFile != null && uiFile.exists() && uiFile.length() > 0L) {
                    cleanupSqliteJournals(uiPrevFile)
                    cleanupSqliteJournals(uiFile)
                    atomicReplaceFile(uiFile, uiPrevFile)
                }
            }

            atomicReplaceFile(binTmp, binFile)
            if (uiTmp != null && uiFile != null) {
                cleanupSqliteJournals(uiFile)
                atomicReplaceFile(uiTmp, uiFile)
            }
        }

        fun cleanupSqliteJournals(dbFile: File) {
            listOf("-wal", "-shm", "-journal").forEach { suffix ->
                val f = File("${dbFile.absolutePath}$suffix")
                if (f.exists()) runCatching { f.delete() }
            }
        }

        /**
         * Надёжная атомарная подмена целевого файла из временного `.tmp`-файла на Android:
         * 1. Проверяет, что `.tmp` существует и не пуст, и создаёт родительскую директорию цели.
         * 2. Пытается выполнить `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)` → `Files.move(..., REPLACE_EXISTING)`.
         * 3. При неудаче удаляет старый `targetFile` и пробует `renameTo()`.
         * 4. Fallback: потоковое копирование с `flush()` + `fd.sync()`, проверкой размера и удалением `.tmp`.
         */
        fun atomicReplaceFile(tmpFile: File, targetFile: File) {
            if (!tmpFile.exists() || tmpFile.length() <= 0L) {
                throw IOException("Временный файл ${tmpFile.name} отсутствует или пуст")
            }
            targetFile.parentFile?.mkdirs()

            val expectedLen = tmpFile.length()

            // 1. POSIX atomic move (если в одной файловой системе)
            val atomicMoved = runCatching {
                Files.move(
                    tmpFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
                true
            }.getOrDefault(false)
            if (atomicMoved && targetFile.exists() && targetFile.length() == expectedLen) return

            // 2. Standard Files.move с REPLACE_EXISTING
            val standardMoved = runCatching {
                Files.move(
                    tmpFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
                true
            }.getOrDefault(false)
            if (standardMoved && targetFile.exists() && targetFile.length() == expectedLen) return

            // 3. Явное удаление цели + renameTo
            if (targetFile.exists()) {
                runCatching { targetFile.delete() }
            }
            if (tmpFile.renameTo(targetFile) && targetFile.exists() && targetFile.length() == expectedLen) {
                return
            }

            // 4. Fallback: потоковое копирование с fsync и последующим удалением .tmp
            try {
                FileInputStream(tmpFile).use { input ->
                    FileOutputStream(targetFile).use { fos ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            fos.write(buf, 0, read)
                        }
                        fos.flush()
                        fos.fd.sync()
                    }
                }
                if (!targetFile.exists() || targetFile.length() != expectedLen) {
                    throw IOException("Размер сохранённого файла ${targetFile.name} не совпал ($expectedLen байт)")
                }
                runCatching { tmpFile.delete() }
            } catch (e: Exception) {
                throw IOException("Не удалось атомарно сохранить ${targetFile.name}: ${e.message}", e)
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `trips` ADD COLUMN `wheelchair_accessible` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `stop_times` ADD COLUMN `is_on_demand` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_stop_times_stop_id`")
                db.execSQL("DROP INDEX IF EXISTS `index_stop_times_trip_id`")
                db.execSQL("DROP INDEX IF EXISTS `index_shapes_shape_id`")
                db.execSQL("DROP INDEX IF EXISTS `index_transfers_from_stop_id`")
            }
        }
    }
}
