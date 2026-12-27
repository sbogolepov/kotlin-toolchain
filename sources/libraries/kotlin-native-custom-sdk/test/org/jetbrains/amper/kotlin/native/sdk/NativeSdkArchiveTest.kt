/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.util.*
import java.util.zip.GZIPInputStream
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.div
import kotlin.io.path.inputStream
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.setLastModifiedTime
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

@DisabledOnOs(OS.WINDOWS, disabledReason = "Needs symbolic links and file permissions")
class NativeSdkArchiveTest {

    @TempDir
    lateinit var tempDir: Path

    private val archive get() = tempDir / "my-sdk.tar.gz"

    @Test
    fun `archive keeps executable files and symbolic links`() {
        val sdkDir = tempDir.createTestSdk()
        check(sdkDir.addFile("files/bin/ld", "linker").toFile().setExecutable(true))
        val _ = (sdkDir / "files/bin/ld.lld").createSymbolicLinkPointingTo(Path("ld"))
        val _ = (sdkDir / "files/empty").createDirectories()

        packNativeSdk(sdkDir, archive)

        assertEquals(
            expected = [
                "my-sdk.knsdk/ 755",
                "my-sdk.knsdk/files/ 755",
                "my-sdk.knsdk/files/bin/ 755",
                "my-sdk.knsdk/files/bin/ld 755 linker",
                "my-sdk.knsdk/files/bin/ld.lld -> ld",
                "my-sdk.knsdk/files/empty/ 755",
                "my-sdk.knsdk/manifest.properties 644 id=my-sdk\nmode=release",
                "my-sdk.knsdk/runtime/ 755",
                "my-sdk.knsdk/runtime/compiler_interface.bc 644 interface",
                "my-sdk.knsdk/runtime/runtime.bc 644 runtime",
            ],
            actual = readArchive { entry, content ->
                when {
                    entry.isSymbolicLink -> "${entry.name} -> ${entry.linkName}"
                    else -> "${entry.name} ${(entry.mode and 0b111_111_111).toString(8)} $content".trim()
                }
            },
        )
    }

    @Test
    fun `archive with long paths`() {
        val sdkDir = tempDir.createTestSdk()
        val longPath = "files/" + List(10) { "a-directory-with-a-long-name" }.joinToString("/") + "/file.h"
        sdkDir.addFile(longPath)

        packNativeSdk(sdkDir, archive)

        assertEquals(1, readArchive { entry, _ -> entry.name }.count { it == "my-sdk.knsdk/$longPath" })
    }

    @Test
    fun `archive doesn't depend on the machine`() {
        val sdkDir = tempDir.createTestSdk()
        packNativeSdk(sdkDir, archive)
        val firstArchive = archive.readBytes()

        (sdkDir / "manifest.properties").setLastModifiedTime(FileTime.fromMillis(0))
        packNativeSdk(sdkDir, archive)

        assertContentEquals(firstArchive, archive.readBytes())
        val owners = readArchive { entry, _ -> [entry.userName, entry.groupName, entry.longUserId, entry.longGroupId] }
        assertEquals([["", "", 0L, 0L]], owners.distinct())
    }

    @Test
    fun `descriptor contains the manifest and the checksum of the archive`() {
        val sdkDir = tempDir.createTestSdk("konan.clangFlags" to "-march\\=native")
        archive.writeText("archive")
        val descriptor = tempDir / "my-sdk.properties"

        writeNativeSdkDescriptor(sdkDir, archive, descriptor)

        val checksum = MessageDigest.getInstance("SHA-256").digest("archive".toByteArray()).toHexString()
        assertEquals(
            expected = """
                archive.sha256=$checksum
                id=my-sdk
                konan.clangFlags=-march\=native
                mode=release
                
            """.trimIndent(),
            actual = descriptor.readText(),
        )
        val properties = Properties().apply { descriptor.inputStream().use { load(it) } }
        assertEquals("-march=native", properties.getProperty("konan.clangFlags"))
    }

    private fun <T> readArchive(transform: (entry: TarArchiveEntry, content: String) -> T): List<T> =
        TarArchiveInputStream(GZIPInputStream(archive.inputStream())).use { tar ->
            generateSequence { tar.nextEntry }.map { transform(it, tar.readBytes().decodeToString()) }.toList()
        }
}
