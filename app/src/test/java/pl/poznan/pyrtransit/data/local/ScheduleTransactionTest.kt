package pl.poznan.pyrtransit.data.local

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ScheduleTransactionTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun failedRotationRestoresBothSlots() {
        val bin = folder.newFile("graph").apply { writeText("old") }
        val ui = folder.newFile("ui").apply { writeText("labels") }
        val prev = folder.newFile("previous").apply { writeText("yesterday") }
        val prevUi = File(folder.root, "previousUi")
        val incoming = folder.newFile("graph.tmp").apply { writeText("new") }
        val result = runCatching {
            ScheduleTransaction(bin, ui, prev, prevUi).commit {
                DatabaseHolder.atomicReplaceFile(bin, prev)
                DatabaseHolder.atomicReplaceFile(ui, prevUi)
                DatabaseHolder.atomicReplaceFile(incoming, bin)
                throw IOException("interrupted before UI replacement")
            }
        }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals("old", bin.readText())
        assertEquals("labels", ui.readText())
        assertEquals("yesterday", prev.readText())
        assertFalse(prevUi.exists())
        assertEquals(3, folder.root.listFiles()!!.size)
    }

    @Test fun startupRecoveryCanResumeAfterPartialRollback() {
        val bin = folder.newFile("graph").apply { writeText("new") }
        val ui = folder.newFile("ui").apply { writeText("already restored") }
        folder.newFile("graph.pending.graph").writeText("old")
        folder.newFile("graph.pending").writeText("graph\nui")
        repeat(2) { ScheduleTransaction(bin, ui).recover() }
        assertEquals("old", bin.readText())
        assertEquals("already restored", ui.readText())
        assertEquals(2, folder.root.listFiles()!!.size)
    }
}
