/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NativeSdkDescriptorTest {

    @TempDir
    lateinit var tempDir: Path

    private val archive get() = tempDir / "my-sdk.tar.gz"
    private val descriptorFile get() = tempDir / "my-sdk.properties"

    @Test
    fun `published SDK is found in the unpacked archive`() {
        val sdkDir = tempDir.publishTestSdk("formatVersion" to "1", "host" to "linux_x64")

        val descriptor = readNativeSdkDescriptor(descriptorFile)
        descriptor.checkArchive(archive)

        assertEquals("linux_x64", descriptor.manifest.host)
        assertEquals(sdkDir, descriptor.findSdkIn(tempDir))
    }

    @Test
    fun `non-ASCII characters are preserved`() {
        val flags = "-I@SDK@/files/заголовки -DLEVEL=1"
        val sdkDir = tempDir.publishTestSdk("formatVersion" to "1", "konan.clangFlags" to flags)

        val descriptor = readNativeSdkDescriptor(descriptorFile)

        assertEquals(flags, descriptor.manifest.properties["konan.clangFlags"])
        assertEquals(sdkDir, descriptor.findSdkIn(tempDir))
    }

    @Test
    fun `unknown format is reported`() {
        tempDir.publishTestSdk("formatVersion" to "2")

        val e = assertFailsWith<NativeSdkException> { readNativeSdkDescriptor(descriptorFile) }

        assertEquals("Kotlin/Native SDK 'my-sdk' has format version 2, but only version 1 is supported", e.message)
    }

    @Test
    fun `missing format version is reported`() {
        tempDir.publishTestSdk()

        val e = assertFailsWith<NativeSdkException> { readNativeSdkDescriptor(descriptorFile) }

        assertEquals("Missing property 'formatVersion' in $descriptorFile", e.message)
    }

    @Test
    fun `corrupted archive is reported`() {
        tempDir.publishTestSdk("formatVersion" to "1")
        archive.writeText("corrupted")

        val e = assertFailsWith<NativeSdkException> { readNativeSdkDescriptor(descriptorFile).checkArchive(archive) }

        assertEquals("$archive is corrupted: its SHA-256 checksum doesn't match the one in $descriptorFile", e.message)
    }

    @Test
    fun `archive with another SDK is reported`() {
        val sdkDir = tempDir.publishTestSdk("formatVersion" to "1")
        val manifest = sdkDir / "manifest.properties"
        manifest.writeText(manifest.readText() + "\nabiVersion=2\n")

        val e = assertFailsWith<NativeSdkException> { readNativeSdkDescriptor(descriptorFile).findSdkIn(tempDir) }

        assertEquals("$manifest doesn't match the description of the SDK in $descriptorFile", e.message)
    }

    private fun Path.publishTestSdk(vararg manifestProperties: Pair<String, String>): Path {
        val sdkDir = createTestSdk(*manifestProperties)
        packNativeSdk(sdkDir, archive)
        writeNativeSdkDescriptor(sdkDir, archive, descriptorFile)
        return sdkDir
    }
}
