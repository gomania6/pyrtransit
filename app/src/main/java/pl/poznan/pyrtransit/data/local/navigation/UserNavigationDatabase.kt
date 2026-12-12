package pl.poznan.pyrtransit.data.local.navigation

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Локально обученный пеший подход («народная тропа») от ~50 м геохеша старта до `stop_id`.
 * Хранит список последних фактических времён прохождения (CSV секунд) и медианное время.
 * Активируется для Range-RAPTOR, если маршрут был пройден быстрее оценки OSRM минимум 2 раза.
 */
@Entity(
    tableName = "walk_shortcuts",
    primaryKeys = ["startGeohash", "stopId"]
)
data class WalkShortcutEntity(
    val startGeohash: String,
    val stopId: String,
    /** Количество прохождений быстрее оценки OSRM. */
    val fasterCount: Int,
    /** Медианное реальное время подхода в секундах. */
    val medianDurationSec: Int,
    /** Последняя оценка OSRM/графа для сравнения. */
    val lastOsrmEstimateSec: Int,
    /** Последние до 11 замеров фактического времени в секундах (через запятую) для точного расчёта медианы. */
    val recentSamplesCsv: String,
    val updatedAtMs: Long
)

@Dao
interface WalkShortcutDao {
    @Query("SELECT * FROM walk_shortcuts WHERE startGeohash = :geohash AND stopId = :stopId LIMIT 1")
    suspend fun get(geohash: String, stopId: String): WalkShortcutEntity?

    @Query("SELECT * FROM walk_shortcuts WHERE startGeohash = :geohash AND fasterCount >= :minCount")
    suspend fun getLearnedForGeohash(geohash: String, minCount: Int = 2): List<WalkShortcutEntity>

    @Query("SELECT * FROM walk_shortcuts WHERE fasterCount >= :minCount")
    suspend fun getAllLearned(minCount: Int = 2): List<WalkShortcutEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WalkShortcutEntity)

    @Query("DELETE FROM walk_shortcuts")
    suspend fun clearAll()
}

/**
 * Локальный кэш ранее геокодированных текстовых адресов (чтобы повторный ввод адреса
 * работал мгновенно офлайн без повторного сетевого геокодера).
 */
@Entity(
    tableName = "geocoded_address_cache",
    primaryKeys = ["normalizedQuery", "displayName", "subtitle"]
)
data class GeocodedAddressEntity(
    val normalizedQuery: String,
    val displayName: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val isPoi: Boolean,
    val cachedAtMs: Long
)

@Dao
interface GeocodedAddressDao {
    @Query("SELECT * FROM geocoded_address_cache WHERE normalizedQuery = :normalizedQuery ORDER BY cachedAtMs DESC LIMIT :limit")
    suspend fun getByQuery(normalizedQuery: String, limit: Int = 8): List<GeocodedAddressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<GeocodedAddressEntity>)

    @Query("DELETE FROM geocoded_address_cache WHERE cachedAtMs < :cutoffMs")
    suspend fun pruneOlderThan(cutoffMs: Long)

    @Query("DELETE FROM geocoded_address_cache")
    suspend fun clearAll()
}

/**
 * Отдельная лёгкая Room-база пользовательских данных навигации (`user_navigation.db`).
 * Не удаляется при обновлении предсобранного GTFS-расписания (`raptor_engine.bin`).
 */
@Database(
    entities = [WalkShortcutEntity::class, GeocodedAddressEntity::class],
    version = 2,
    exportSchema = false
)
abstract class UserNavigationDatabase : RoomDatabase() {
    abstract fun walkShortcutDao(): WalkShortcutDao
    abstract fun geocodedAddressDao(): GeocodedAddressDao

    companion object {
        private const val DB_NAME = "pyrtransit_user_navigation.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `geocoded_address_cache` (
                        `normalizedQuery` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `subtitle` TEXT NOT NULL,
                        `latitude` REAL NOT NULL,
                        `longitude` REAL NOT NULL,
                        `isPoi` INTEGER NOT NULL,
                        `cachedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`normalizedQuery`, `displayName`, `subtitle`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun create(context: Context): UserNavigationDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                UserNavigationDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration()
                .build()
    }
}
