package pl.poznan.pyrtransit.data.common

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object AtomicFiles {

    private val SQLITE_JOURNAL_SUFFIXES = listOf("-wal", "-shm", "-journal")

    /**
     * Атомарно заменяет [targetFile] временным файлом [tmpFile] из той же директории,
     * никогда не обрезая активный файл на месте.
     */
    fun replaceAtomically(tmpFile: File, targetFile: File) {
        if (!tmpFile.isFile || tmpFile.length() == 0L) {
            throw IOException("Временный файл ${tmpFile.name} отсутствует или пуст")
        }
        Files.move(
            tmpFile.toPath(),
            targetFile.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING
        )
    }

    fun writeTextAtomically(targetFile: File, content: String) {
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            tmpFile.writeText(content, Charsets.UTF_8)
            replaceAtomically(tmpFile, targetFile)
        } finally {
            if (tmpFile.exists()) {
                runCatching { tmpFile.delete() }
            }
        }
    }

    fun cleanupSqliteJournals(dbFile: File) {
        for (suffix in SQLITE_JOURNAL_SUFFIXES) {
            val journalFile = File("${dbFile.absolutePath}$suffix")
            if (journalFile.exists()) {
                runCatching { journalFile.delete() }
            }
        }
    }

    fun deleteWithSqliteJournals(dbFile: File) {
        cleanupSqliteJournals(dbFile)
        if (dbFile.exists()) {
            runCatching { dbFile.delete() }
        }
    }
}
