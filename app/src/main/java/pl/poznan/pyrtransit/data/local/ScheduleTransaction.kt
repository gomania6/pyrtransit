package pl.poznan.pyrtransit.data.local

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The schedule writer holds scheduleWriteMutex. All installed files are immutable.
 * Snapshot their names before rotation, then publish the journal with one rename.
 * A process exit before journal removal leaves the previous generation recoverable.
 */
internal class ScheduleTransaction(primary: File, vararg others: File?) {
    private val targets = listOfNotNull(primary, *others)
    private val journal = File(primary.parentFile, primary.name + ".pending")
    private val staging = File(primary.parentFile, primary.name + ".pending.tmp")
    private fun backup(target: File) = File(target.parentFile, journal.name + "." + target.name)

    fun commit(install: () -> Unit) {
        recover()
        try {
            staging.createNewFile()
            val existing = targets.filter { it.isFile }
            for (file in existing) {
                val link = backup(file).toPath()
                Files.deleteIfExists(link)
                try {
                    Files.createLink(link, file.toPath())
                } catch (_: IOException) {
                    Files.copy(file.toPath(), link)
                } catch (_: UnsupportedOperationException) {
                    Files.copy(file.toPath(), link)
                }
            }
            staging.outputStream().use { out ->
                out.write(existing.joinToString("\n") { it.name }.toByteArray())
                out.fd.sync()
            }
            Files.move(staging.toPath(), journal.toPath(), StandardCopyOption.ATOMIC_MOVE)
            install()
            Files.move(journal.toPath(), staging.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            recover()
        }
    }

    fun recover() {
        if (!journal.exists() && !staging.exists()) return
        if (journal.exists()) {
            val existing = journal.readLines().toSet()
            for (file in targets) {
                val saved = backup(file)
                if (file.name !in existing) {
                    Files.deleteIfExists(file.toPath())
                } else if (saved.exists()) {
                    // A previous recovery may already have moved some backups back.
                    Files.move(saved.toPath(), file.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                }
            }
            Files.move(journal.toPath(), staging.toPath(), StandardCopyOption.ATOMIC_MOVE)
        }
        targets.forEach { backup(it).delete() }
        staging.delete()
    }
}
