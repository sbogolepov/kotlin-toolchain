/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.div
import kotlin.io.path.name
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class NativeSdkSourcesTest {

    @TempDir
    lateinit var sdkDir: Path

    @Test
    fun `inputs are the description, the directories known to the SDK builder, and the runtime`() {
        val inputs = NativeSdkSources(sdkDir).inputs

        assertEquals([sdkDir], inputs.map { it.parent }.distinct())
        assertEquals(["target.json", "files", "defs", "providers", "extensions", "port", "runtime"], inputs.map { it.name })
    }

    @Test
    fun `id is read from the description`() {
        assertEquals("my-sdk_1.0", readDescription("""{ "id": "my-sdk_1.0", "abi": { "Byte": "signext" } }""").id)
    }

    @Test
    fun `only toolchain paths outside of the SDK are external`() {
        val description = readDescription("""
            {
              "id": "my-sdk",
              "targetSysRoot": "/opt/sysroot",
              "targetToolchain": "@SDK@/files/toolchain",
              "linker": "/usr/bin/ld.lld",
              "dynamicLinker": "/lib64/ld-linux-x86-64.so.2"
            }
        """.trimIndent())

        assertEquals([Path("/opt/sysroot"), Path("/usr/bin/ld.lld")], description.externalToolchainPaths)
    }

    @Test
    fun `missing description is reported`() {
        val exception = assertFailsWith<NativeSdkException> { NativeSdkSources(sdkDir).readDescription() }

        assertContains(exception.message, (sdkDir / "target.json").toString())
    }

    @Test
    fun `malformed descriptions are reported`() {
        assertDescriptionFails("{ id", expectedMessage = "not a valid JSON object")
        assertDescriptionFails("[]", expectedMessage = "not a valid JSON object")
        assertDescriptionFails("{}", expectedMessage = "'id'")
        assertDescriptionFails("""{ "id": 42 }""", expectedMessage = "'id'")
        assertDescriptionFails("""{ "id": "../escape" }""", expectedMessage = "'../escape'")
        assertDescriptionFails("""{ "id": "" }""", expectedMessage = "''")
    }

    @Test
    fun `syntax errors in the description are reported without the details of the parser`() {
        val exception = assertFailsWith<NativeSdkException> { readDescription("""{ "id": "x", }""") }

        assertContains(exception.message, "Trailing comma")
        assertFalse("Json {}" in exception.message, "Unexpected message: ${exception.message}")
    }

    private fun assertDescriptionFails(json: String, expectedMessage: String) {
        val exception = assertFailsWith<NativeSdkException>("for $json") { readDescription(json) }
        assertContains(exception.message, expectedMessage)
    }

    private fun readDescription(json: String): NativeSdkDescription {
        (sdkDir / "target.json").writeText(json)
        return NativeSdkSources(sdkDir).readDescription()
    }
}
