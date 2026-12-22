package com.v2ray.ang.handler

import org.junit.Assert.assertEquals
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupInventoryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun detectsSameLengthDamageAndReadsOldInventories() {
        val main = folder.newFile("MAIN").apply { writeText("data") }
        folder.newFile("MAIN.crc").writeText("crc")
        folder.newFile("netifay-stores.txt").writeText("MAIN 4\nMAIN.crc 3")
        assertEquals(1L, backupStoreCount(folder.root))
        check(writeBackupInventory(folder.root))
        assertEquals(1L, backupStoreCount(folder.root))
        main.writeText("lost")
        assertEquals(0L, backupStoreCount(folder.root))
    }

    @Test fun legacyPartialRestoreIsLimitedToOptionalStores() {
        for (name in requiredStores - "ASSET" - "SERVER_AFF") {
            folder.newFile(name).writeText("data")
            folder.newFile("$name.crc").writeText("crc")
        }
        assertEquals(5L, legacyStoreCount(folder.root))
        assertEquals(0L, completeBackup(folder.root))
        check(writeBackupInventory(folder.root))
        assertEquals(0L, legacyStoreCount(folder.root))
    }

    @Test fun missingLegacyPairIsNotAFullRestore() {
        for (name in requiredStores) {
            folder.newFile(name).writeText("data")
            folder.newFile("$name.crc").writeText("crc")
        }
        assertEquals(7L, completeBackup(folder.root))
        File(folder.root, "SUB").delete()
        File(folder.root, "SUB.crc").delete()
        assertEquals(0L, completeBackup(folder.root))
        assertEquals(0L, legacyStoreCount(folder.root))
    }

    @Test fun rejectsIncompletePairsBeforeRestore() {
        assertEquals(0L, backupStoreCount(folder.root))
        folder.newFile("MAIN").writeText("data")
        assertEquals(0L, backupStoreCount(folder.root))
        folder.newFile("MAIN.crc").writeText("crc")
        assertEquals(1L, backupStoreCount(folder.root))
        folder.newFile("SUB.crc").writeText("crc")
        assertEquals(0L, backupStoreCount(folder.root))
        val data = folder.newFile("SUB")
        assertEquals(0L, backupStoreCount(folder.root))
        data.writeText("data")
        assertEquals(2L, backupStoreCount(folder.root))
        check(writeBackupInventory(folder.root))
        assertEquals(2L, backupStoreCount(folder.root))
        data.delete()
        File(folder.root, "SUB.crc").delete()
        assertEquals(0L, backupStoreCount(folder.root))
    }
}
