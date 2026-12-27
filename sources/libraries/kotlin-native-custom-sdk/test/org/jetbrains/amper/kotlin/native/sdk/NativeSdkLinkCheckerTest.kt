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
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@DisabledOnOs(OS.WINDOWS, disabledReason = "Kotlin/Native SDKs can't be built on Windows yet")
class NativeSdkLinkCheckerTest {

    @TempDir
    lateinit var tempDir: Path

    private val konanHome get() = tempDir / "konan"
    private val workingDir get() = tempDir / "work"
    private val sdkCopy get() = workingDir / "relocated sdk/my-sdk.knsdk"
    private val checker get() = NativeSdkLinkChecker(konanHome, javaHome = tempDir / "jdk")

    @Test
    fun `program and static library are linked with a relocated SDK`() = runTest {
        // The SDK is only checked by the compiler, because the copy is deleted afterwards
        createCompiler("""
            test -f '$sdkCopy/manifest.properties'
            echo "${'$'}JAVA_HOME $*" >> '${tempDir / "calls.txt"}'
        """.trimIndent())

        checker.check(tempDir.createTestSdk(), workingDir)

        assertFalse(sdkCopy.exists(), "The copy of the SDK can be big, so it must be deleted")
        val source = workingDir / "check.kt"
        assertTrue(source.exists())
        assertEquals(
            expected = setOf(
                "${tempDir / "jdk"} -Xcustom-sdk=$sdkCopy -produce program -o ${workingDir / "program"} $source",
                "${tempDir / "jdk"} -Xcustom-sdk=$sdkCopy -produce static -o ${workingDir / "static"} $source",
            ),
            actual = (tempDir / "calls.txt").readLines().toSet(),
        )
    }

    @Test
    fun `compiler errors are reported`() = runTest {
        createCompiler("""
            echo "error: undefined symbol: malloc" >&2
            exit 2
        """.trimIndent())

        val exception = assertFailsWith<NativeSdkException> { checker.check(tempDir.createTestSdk(), workingDir) }

        assertContains(exception.message, "with Kotlin/Native SDK 'my-sdk'")
        assertContains(exception.message, "undefined symbol: malloc")
    }

    private fun createCompiler(script: String) = konanHome.addScript("bin/konanc", script)
}
