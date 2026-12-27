/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.test.native

import org.jetbrains.amper.cli.test.utils.FakeKotlinNative
import org.jetbrains.amper.cli.test.utils.assertStderrContains
import org.jetbrains.amper.cli.test.utils.assertStdoutContains
import org.jetbrains.amper.cli.test.utils.assertStdoutDoesNotContain
import org.jetbrains.amper.cli.test.utils.runSlowTest
import org.jetbrains.amper.test.LinuxOnly
import org.junit.jupiter.api.Tag
import java.nio.file.Path
import kotlin.io.path.appendText
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@LinuxOnly
@Tag("cli-test-group-native")
class NativeSdkCompilerTestsTest : NativeSdkTestBase() {

    @Test
    fun `smoke tests are run with the configured executor`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        kotlinNative.setTestCases("""
            <testcase name="testThreads()" time="0.5"/>
            <testcase name="testKnownFailure()"><skipped message="XFAIL no signals"/></testcase>
        """.trimIndent())
        val projectDir = sdkProjectWithExecutor()

        val result = runCli(projectDir, kotlinNative, "test")

        val arguments = kotlinNative.testRuns.single()
        assertContains(arguments, "-PcustomSdk.testSuite=smoke")
        assertContains(arguments, "-Pkn.executor=${projectDir / "tests/run.sh"}")
        assertContains(arguments, "-Pkn.expectedFailures=${projectDir / "tests/expected-failures.tsv"}")
        result.assertStdoutContains("testThreads()")
        result.assertStdoutContains("XFAIL no signals")
        result.assertStdoutContains("Compiler tests with Kotlin/Native SDK 'test-sdk': 1 passed, 1 skipped")
        assertTrue((tempRoot / "build/reports/native-sdk/native-sdk/smoke/DEBUG/TEST-BoxTest.xml").exists())
    }

    @Test
    fun `test suite can be selected`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        runCli(sdkProjectWithExecutor(), kotlinNative, "test", "--sdk-suite=box")

        assertContains(kotlinNative.testRuns.single(), "-PcustomSdk.testSuite=box")
    }

    @Test
    fun `tests are only compiled without an executor`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        val result = runCli(testProject("native-sdk"), kotlinNative, "test", assertEmptyStdErr = false)

        assertContains(kotlinNative.testRuns.single(), "-Pkn.compileOnly=true")
        result.assertStdoutContains("`settings.nativeSdk.tests.executor` is not specified")
        result.assertStdoutContains("1 compiled")
        result.assertStdoutDoesNotContain("1 passed")
    }

    @Test
    fun `failed tests are reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        kotlinNative.setTestCases("""
            <testcase name="testOk()"/>
            <testcase name="testThreads()"><failure message="Segmentation fault"/></testcase>
        """.trimIndent())

        val result = runCli(sdkProjectWithExecutor(), kotlinNative, "test", expectedExitCode = 1)

        result.assertStdoutContains("Segmentation fault")
        result.assertStderrContains("1 of 2 compiler tests failed with Kotlin/Native SDK 'test-sdk'")
    }

    @Test
    fun `invalid settings are reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = sdkProjectWithExecutor()
        val executor = projectDir / "tests/run.sh"

        check(executor.toFile().setExecutable(false))
        runCli(projectDir, kotlinNative, "test", expectedExitCode = 1)
            .assertStderrContains("The file from `settings.nativeSdk.tests.executor` is not executable: $executor")

        check(executor.toFile().delete())
        runCli(projectDir, kotlinNative, "test", expectedExitCode = 1)
            .assertStderrContains("The file from `settings.nativeSdk.tests.executor` does not exist: $executor")

        assertEquals([], kotlinNative.testRuns)
    }

    @Test
    fun `test filters are not supported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        val result = runCli(
            sdkProjectWithExecutor(), kotlinNative, "test", "--include-classes=*Box*", expectedExitCode = 1
        )

        result.assertStderrContains("--sdk-suite")
        assertEquals([], kotlinNative.testRuns)
    }

    @Test
    fun `tests are a part of the check command`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        runCli(sdkProjectWithExecutor(), kotlinNative, "check", "tests")

        assertContains(kotlinNative.testRuns.single(), "-PcustomSdk.testSuite=smoke")
    }

    private fun sdkProjectWithExecutor(): Path {
        val projectDir = testProject("native-sdk")
        (projectDir / "module.yaml").appendText("""

            settings:
              nativeSdk:
                tests:
                  executor: tests/run.sh
                  expectedFailures: tests/expected-failures.tsv
        """.trimIndent())
        val testsDir = (projectDir / "tests").createDirectories()
        (testsDir / "expected-failures.tsv").writeText("")
        val executor = testsDir / "run.sh"
        executor.writeText("#!/bin/sh\nexec \"$@\"\n")
        check(executor.toFile().setExecutable(true))
        return projectDir
    }
}
