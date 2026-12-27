/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.deleteExisting
import kotlin.io.path.div
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeSdkManifestTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `portable release SDK`() {
        val manifest = readNativeSdkManifest(tempDir.createTestSdk())

        assertEquals("my-sdk", manifest.id)
        assertTrue(manifest.isRelease)
        assertNull(manifest.host)
    }

    @Test
    fun `local SDK for a specific host`() {
        val manifest = readNativeSdkManifest(tempDir.createTestSdk("mode" to "local", "host" to "linux_x64"))

        assertFalse(manifest.isRelease)
        assertEquals("linux_x64", manifest.host)
    }

    @Test
    fun `missing manifest`() {
        val sdkDir = tempDir.createTestSdk()
        (sdkDir / "manifest.properties").deleteExisting()

        val exception = assertFailsWith<NativeSdkException> { readNativeSdkManifest(sdkDir) }

        assertContains(exception.message, "manifest.properties")
    }

    @Test
    fun `interfaces are only compared with SDKs that have the same libraries`() {
        val published = interfaceManifest()

        assertFalse(interfaceManifest().changesInterfacesOf(published))
        assertTrue(interfaceManifest("interfaceFingerprint" to "changed").changesInterfacesOf(published))
        assertFalse(
            interfaceManifest("interfaceFingerprint" to "changed", "abiVersion" to "2").changesInterfacesOf(published)
        )
        assertFalse(
            interfaceManifest("interfaceFingerprint" to "changed", "id" to "other-sdk").changesInterfacesOf(published)
        )
    }

    private fun interfaceManifest(vararg changes: Pair<String, String>) = NativeSdkManifest(
        file = Path("test"),
        properties = mapOf("id" to "my-sdk", "abiVersion" to "1", "interfaceFingerprint" to "initial") + changes,
    )
}
