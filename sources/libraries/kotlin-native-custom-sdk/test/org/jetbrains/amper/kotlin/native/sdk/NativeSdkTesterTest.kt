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

private const val RESULTS_DIR = "kotlin-native/build/test-results/customSdkTest"

@DisabledOnOs(OS.WINDOWS, disabledReason = "Kotlin/Native SDKs can't be built on Windows yet")
class NativeSdkTesterTest {

    @TempDir
    lateinit var tempDir: Path

    private val kotlinSourcesDir get() = tempDir / "kotlin"
    private val konanHome get() = tempDir / "konan home"
    private val javaHome get() = tempDir / "jdk"
    private val reportsDir get() = tempDir / "reports"
    private val gradleBuild get() = KotlinGradleBuild(kotlinSourcesDir, konanHome, javaHome, useDaemon = true)

    @Test
    fun `tests are run with the given executor`() = runTest {
        createGradleWrapper("""
            printf '%s\n' "${'$'}JAVA_HOME" "$@" > arguments.txt
            ${reportCommand("box", """<testcase name="a()"/>""")}
        """.trimIndent())

        val reports = test(
            suite = NativeSdkTestSuite.Box,
            executor = tempDir / "run.sh",
            expectedFailures = tempDir / "failures.tsv",
        )

        assertEquals(["a()"], reports.flatMap { it.tests }.map { it.name })
        assertEquals(
            expected = [
                "$javaHome",
                "--console=plain",
                "--continue",
                ":kotlin-native:customSdkTest",
                "-Pkn.customSdk=${tempDir / "my-sdk.knsdk"}",
                "-PcustomSdk.testSuite=box",
                "-Pkn.executor=${tempDir / "run.sh"}",
                "-Pkn.expectedFailures=${tempDir / "failures.tsv"}",
                "-Pkonan.home=$konanHome",
            ],
            actual = (kotlinSourcesDir / "arguments.txt").readLines(),
        )
    }

    @Test
    fun `tests are only compiled without an executor`() = runTest {
        createGradleWrapper("""
            printf '%s\n' "$@" > arguments.txt
            ${reportCommand("smoke", """<testcase name="a()"/>""")}
        """.trimIndent())

        val _ = test()

        val arguments = (kotlinSourcesDir / "arguments.txt").readLines()
        assertContains(arguments, "-Pkn.compileOnly=true")
        assertFalse(arguments.any { it.startsWith("-Pkn.executor") || it.startsWith("-Pkn.expectedFailures") })
    }

    @Test
    fun `failed tests are returned`() = runTest {
        createGradleWrapper("""
            ${reportCommand("smoke", """<testcase name="a()"><failure message="Wrong result"/></testcase>""")}
            echo "There were failing tests" >&2
            exit 1
        """.trimIndent())

        val reports = test()

        assertEquals(TestOutcome.Failed("Wrong result", stackTrace = null), reports.single().tests.single().outcome)
    }

    @Test
    fun `reports are copied without the previous results`() = runTest {
        createGradleWrapper(reportCommand("smoke", """<testcase name="new()"/>"""))
        val _ = (kotlinSourcesDir / RESULTS_DIR).addFile("smoke/TEST-old.xml", "not a report")
        val _ = reportsDir.addFile("TEST-old.xml", "not a report")

        val reports = test()

        assertEquals(["new()"], reports.flatMap { it.tests }.map { it.name })
        assertTrue((reportsDir / "DEBUG/TEST-A.xml").exists())
        assertFalse((reportsDir / "TEST-old.xml").exists())
    }

    @Test
    fun `failure of the build is reported`() = runTest {
        createGradleWrapper("""
            ${reportCommand("smoke", """<testcase name="a()"/>""")}
            echo "Task 'customSdkTest' not found" >&2
            exit 1
        """.trimIndent())

        val exception = assertFailsWith<NativeSdkException> { test() }

        assertContains(exception.message, "my-sdk")
        assertContains(exception.message, "Task 'customSdkTest' not found")
    }

    @Test
    fun `run without tests is reported`() = runTest {
        createGradleWrapper("true")

        val exception = assertFailsWith<NativeSdkException> { test() }

        assertContains(exception.message, "No compiler tests were found in suite 'smoke'")
    }

    private suspend fun test(
        suite: NativeSdkTestSuite = NativeSdkTestSuite.Smoke,
        executor: Path? = null,
        expectedFailures: Path? = null,
    ) = NativeSdkTester(gradleBuild).test(
        sdkDir = tempDir.createTestSdk(),
        suite = suite,
        executor = executor,
        expectedFailures = expectedFailures,
        reportsDir = reportsDir,
    )

    private fun reportCommand(suite: String, testCases: String): String =
        "mkdir -p $RESULTS_DIR/$suite/DEBUG && " +
                "echo '<testsuite name=\"A\">$testCases</testsuite>' > $RESULTS_DIR/$suite/DEBUG/TEST-A.xml"

    private fun createGradleWrapper(script: String) = kotlinSourcesDir.addScript("gradlew", script)
}
