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
 * Отдельная лёгкая Room-база пользовательских данных навигации (`user_navigation.db`).
 * Не удаляется при обновлении предсобранного GTFS-расписания (`raptor_engine.bin`).
 */
@Database(
    entities = [WalkShortcutEntity::class],
    version = 1,
    exportSchema = false
)
abstract class UserNavigationDatabase : RoomDatabase() {
    abstract fun walkShortcutDao(): WalkShortcutDao

    companion object {
        private const val DB_NAME = "pyrtransit_user_navigation.db"

        fun create(context: Context): UserNavigationDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                UserNavigationDatabase::class.java,
                DB_NAME
            )
                .fallbackToDestructiveMigration()
                .build()
    }
}
