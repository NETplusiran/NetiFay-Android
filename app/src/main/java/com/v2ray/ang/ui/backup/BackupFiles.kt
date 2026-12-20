package com.v2ray.ang.ui.backup

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

internal fun writeBackup(archive: File, destination: OutputStream?) {
    (destination ?: throw IOException("Backup destination unavailable")).use { output ->
        archive.inputStream().use { it.copyTo(output) }
    }
}

internal fun createBackup(cache: File, name: String, export: (File, File) -> Boolean): Pair<Boolean, String> {
    val id = UUID.randomUUID()
    val staging = File(cache, "backup_$id")
    val archive = File(cache, "${name}_$id.zip")
    var complete = false
    return try {
        complete = staging.mkdir() && export(staging, archive) && archive.length() > 0
        complete to if (complete) archive.absolutePath else ""
    } finally {
        staging.deleteRecursively()
        if (!complete) archive.delete()
    }
}
