package com.v2ray.ang.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipOutputStream

class ZipUtilTest {
    @Test
    fun acceptsExactArchiveLimit() {
        val bytes = ByteArray(4097) { it.toByte() }
        val out = java.io.ByteArrayOutputStream()
        ZipUtil.copyArchive(bytes.inputStream(), out, bytes.size.toLong())
        assertTrue(bytes.contentEquals(out.toByteArray()))
    }

    @Test
    fun stopsWritingBeforeArchiveLimitIsExceeded() {
        val out = java.io.ByteArrayOutputStream()
        assertThrows(java.io.IOException::class.java) {
            ZipUtil.copyArchive(ByteArray(4097).inputStream(), out, 4096L)
        }
        assertEquals(4096, out.size())
    }

    @Test
    fun sharedLinkPreservesEncodedCharactersAndPlus() {
        val link = "https://example.org/a+b?token=a%2Bb%23"
        assertEquals("$link#A%20B", com.v2ray.ang.ui.sharedLink(link, "A%20B"))
    }

    @Test
    fun sharedLinkPreservesInnerFragment() {
        val link = "vless://host#A+B"
        assertEquals(link, com.v2ray.ang.ui.sharedLink(link, "outer"))
    }

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun unzipToFolderExtractsNestedFile() {
        val archive = createArchive("nested/config" to "value".toByteArray())
        val destination = File(temporaryFolder.root, "destination")

        assertTrue(ZipUtil.unzipToFolder(archive, destination.absolutePath))
        assertEquals("value", File(destination, "nested/config").readText())
    }

    @Test
    fun extractArchiveRejectsPathTraversal() {
        val archive = createArchive("../outside" to "overwrite".toByteArray())
        val outside = File(temporaryFolder.root, "outside")

        assertArchiveRejected(archive)

        assertFalse(outside.exists())
    }

    @Test
    fun extractArchiveRejectsOversizedArchive() {
        val archive = createArchive("config" to byteArrayOf(1))

        assertArchiveRejected(
            archive,
            extractionLimits(maxArchiveBytes = archive.length() - 1),
        )
    }

    @Test
    fun extractArchiveRejectsTooManyEntries() {
        val archive = createArchive(
            "first" to byteArrayOf(1),
            "second" to byteArrayOf(2),
        )
        assertArchiveRejected(archive, extractionLimits(maxEntries = 1))
    }

    @Test
    fun extractArchiveRejectsOversizedEntry() {
        val archive = createArchive("config" to ByteArray(5))

        assertArchiveRejected(archive, extractionLimits(maxEntryBytes = 4))
    }

    @Test
    fun extractArchiveRejectsExcessiveTotalSize() {
        val archive = createArchive(
            "first" to ByteArray(3),
            "second" to ByteArray(3),
        )
        assertArchiveRejected(archive, extractionLimits(maxTotalBytes = 5))
    }

    @Test
    fun extractArchiveRejectsExcessiveCompressionRatio() {
        val archive = createArchive("config" to ByteArray(4096))

        assertArchiveRejected(archive, extractionLimits(maxCompressionRatio = 2.0))
    }

    @Test
    fun extractArchiveRejectsDuplicateCanonicalDestination() {
        val archive = createArchive(
            "config" to byteArrayOf(1),
            "nested/../config" to byteArrayOf(2),
        )
        assertArchiveRejected(archive)
    }

    @Test
    fun extractArchiveRejectsEntryBelowFile() {
        val archive = createArchive(
            "parent" to byteArrayOf(1),
            "parent/child" to byteArrayOf(2),
        )
        assertArchiveRejected(archive)
    }

    private fun assertArchiveRejected(
        archive: File,
        limits: ZipUtil.ExtractionLimits = extractionLimits(),
    ) {
        val destination = File(temporaryFolder.root, "destination")
        assertThrows(ZipException::class.java) {
            ZipUtil.extractArchive(archive, destination, limits)
        }
        assertFalse(destination.exists())
    }

    private fun createArchive(vararg entries: Pair<String, ByteArray>): File {
        val archive = temporaryFolder.newFile()
        ZipOutputStream(archive.outputStream()).use { output ->
            entries.forEach { (name, contents) ->
                output.putNextEntry(ZipEntry(name))
                output.write(contents)
                output.closeEntry()
            }
        }
        return archive
    }

    private fun extractionLimits(
        maxArchiveBytes: Long = 1024L * 1024L,
        maxEntries: Int = 10,
        maxEntryBytes: Long = 16L * 1024L,
        maxTotalBytes: Long = 32L * 1024L,
        maxCompressionRatio: Double = 1000.0,
    ) = ZipUtil.ExtractionLimits(
        maxArchiveBytes = maxArchiveBytes,
        maxEntries = maxEntries,
        maxEntryBytes = maxEntryBytes,
        maxTotalBytes = maxTotalBytes,
        maxCompressionRatio = maxCompressionRatio,
    )
}
