/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.readLines
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@DisabledOnOs(OS.WINDOWS, disabledReason = "Kotlin/Native SDKs can't be built on Windows yet")
class BuiltInTargetsTest {

    @TempDir
    lateinit var tempDir: Path

    private val kotlinSourcesDir get() = tempDir / "kotlin"
    private val targets
        get() = BuiltInTargets(KotlinGradleBuild(kotlinSourcesDir, tempDir / "konan", tempDir / "jdk", useDaemon = true))

    @Test
    fun `description of a target is printed by the Kotlin build`() = runTest {
        createGradleWrapper("""
            printf '%s\n' "$@" > arguments.txt
            echo '{'
            echo '  "targetSysRoot": "${'$'}gccToolchain.linux_x64/sysroot"'
            echo '}'
        """.trimIndent())

        val description = targets.describe("linux_x64")

        assertEquals(
            expected = """
                {
                  "targetSysRoot": "${'$'}gccToolchain.linux_x64/sysroot"
                }
            """.trimIndent(),
            actual = description,
        )
        assertEquals(
            expected = [
                "--console=plain",
                "--quiet",
                ":kotlin-native:printTargetDescription",
                "-PcustomSdk.target=linux_x64",
                "-Pkonan.home=${tempDir / "konan"}",
            ],
            actual = (kotlinSourcesDir / "arguments.txt").readLines(),
        )
    }

    @Test
    fun `messages of the Kotlin build are not a part of the description`() = runTest {
        createGradleWrapper("""
            echo 'warning: the cache is disabled'
            echo '{'
            echo '}'
            echo 'See the log for details'
        """.trimIndent())

        assertEquals("{\n}", targets.describe("linux_x64"))
    }

    @Test
    fun `failure of the Kotlin build is reported`() = runTest {
        createGradleWrapper("""
            echo 'Unknown target: linux' >&2
            exit 1
        """.trimIndent())

        val exception = assertFailsWith<NativeSdkException> { targets.describe("linux") }

        assertContains(exception.message, "Unknown target: linux")
    }

    @Test
    fun `missing description is reported`() = runTest {
        createGradleWrapper("echo 'nothing to do'")

        val exception = assertFailsWith<NativeSdkException> { targets.describe("linux_x64") }

        assertContains(exception.message, "linux_x64")
    }

    private fun createGradleWrapper(script: String) = kotlinSourcesDir.addScript("gradlew", script)
}
