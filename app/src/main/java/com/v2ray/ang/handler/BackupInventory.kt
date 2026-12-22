package com.v2ray.ang.handler

import java.io.File

internal val requiredStores = setOf("MAIN", "PROFILE_FULL_CONFIG", "SERVER_RAW", "SERVER_AFF", "SUB", "ASSET", "SETTING")

internal fun completeBackup(directory: File): Long {
    if (requiredStores.any { !File(directory, it).isFile }) return 0
    return backupStoreCount(directory)
}

private const val INVENTORY = "netifay-stores.txt"

// Some older versions never opened the optional asset and latency stores.
// Never allow partial profile, subscription, raw configuration or settings data.
internal fun legacyStoreCount(directory: File): Long {
    if (File(directory, INVENTORY).exists()) return 0
    val absent = requiredStores.filterNot { File(directory, it).isFile }
    if (absent.isEmpty() || absent.any { it != "ASSET" && it != "SERVER_AFF" }) return 0
    return backupStoreCount(directory)
}

private fun entry(file: File): String {
    val crc = java.util.zip.CRC32()
    file.inputStream().buffered().use { input ->
        val bytes = ByteArray(32768)
        while (true) {
            val count = input.read(bytes)
            if (count < 0) break
            crc.update(bytes, 0, count)
        }
    }
    return "${file.name} ${file.length()} ${crc.value}"
}

internal fun writeBackupInventory(directory: File): Boolean {
    val files = directory.listFiles() ?: return false
    val entries = files.filter { it.name != INVENTORY }.sortedBy { it.name }
        .joinToString("\n", transform = ::entry)
    if (entries.isBlank()) return false
    File(directory, INVENTORY).writeText("v2\n$entries")
    return true
}

/** Older backups may lack stores that had never been opened. Each included store needs its CRC. */
internal fun backupStoreCount(directory: File): Long {
    val files = directory.listFiles() ?: return 0
    if (files.any { !it.isFile || it.length() == 0L }) return 0
    val inventory = File(directory, INVENTORY)
    val payloads = files.filter { it.name != INVENTORY }
    if (inventory.exists()) {
        if (inventory.length() > 8192L) return 0
        val saved = inventory.readText()
        val sorted = payloads.sortedBy { it.name }
        val expected = if (saved.startsWith("v2\n")) {
            "v2\n" + sorted.joinToString("\n", transform = ::entry)
        } else sorted.joinToString("\n") { "${it.name} ${it.length()}" }
        if (saved != expected) return 0
    }
    val names = payloads.map { it.name }.toSet()
    val stores = names.filterNot { it.endsWith(".crc") }
    if ("MAIN" !in stores || stores.size * 2 != names.size || stores.any { "$it.crc" !in names }) return 0
    return stores.size.toLong()
}
