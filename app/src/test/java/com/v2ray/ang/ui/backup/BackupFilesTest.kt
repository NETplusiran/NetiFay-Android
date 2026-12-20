package com.v2ray.ang.ui.backup

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

class BackupFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun noDestinationFails() {
        assertThrows(IOException::class.java) { writeBackup(folder.newFile(), null) }
    }

    @Test fun exportPreservesBytesAndCleansStaging() {
        val (ok, path) = createBackup(folder.root, "app") { staging, file ->
            File(staging, "temp").writeText("raw")
            file.writeText("payload")
            true
        }
        assertTrue(ok)
        assertEquals(listOf(File(path)), folder.root.listFiles()!!.toList())
        val output = ByteArrayOutputStream()
        writeBackup(File(path), output)
        assertEquals("payload", output.toString())
    }

    @Test fun failedExportLeavesNoPartialFiles() {
        assertFalse(createBackup(folder.root, "app") { _, archive ->
            archive.writeText("partial")
            false
        }.first)
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test fun exceptionCleansStaging() {
        assertThrows(IOException::class.java) {
            createBackup(folder.root, "app") { staging, _ ->
                File(staging, "raw").writeText("data")
                throw IOException()
            }
        }
        assertEquals(0, folder.root.listFiles()!!.size)
    }
}
