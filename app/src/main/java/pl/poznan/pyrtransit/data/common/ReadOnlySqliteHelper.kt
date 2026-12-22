package pl.poznan.pyrtransit.data.common

import android.database.sqlite.SQLiteDatabase
import java.io.File

object ReadOnlySqliteHelper {

    fun openReadOnly(dbFile: File): SQLiteDatabase? {
        if (!dbFile.exists() || dbFile.length() <= 0L) return null
        return runCatching {
            SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            )
        }.getOrNull()
    }

    fun probeFts5Table(db: SQLiteDatabase, ftsTableName: String): Boolean =
        runCatching {
            db.rawQuery("SELECT rowid FROM $ftsTableName LIMIT 1", null).use { true }
        }.getOrDefault(false)
}
