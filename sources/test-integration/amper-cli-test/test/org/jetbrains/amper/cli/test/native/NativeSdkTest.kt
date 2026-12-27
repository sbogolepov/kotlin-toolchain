/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.test.native

import org.jetbrains.amper.cli.test.utils.FakeKotlinNative
import org.jetbrains.amper.cli.test.utils.WAITING_FOR_SDK_MESSAGE
import org.jetbrains.amper.cli.test.utils.assertStderrContains
import org.jetbrains.amper.cli.test.utils.assertStdoutContains
import org.jetbrains.amper.cli.test.utils.getTaskOutputPath
import org.jetbrains.amper.cli.test.utils.runSlowTest
import org.jetbrains.amper.cli.test.utils.withLockedKotlinSources
import org.jetbrains.amper.processes.output.ProcessOutputListener
import org.jetbrains.amper.test.LinuxOnly
import org.junit.jupiter.api.Tag
import java.nio.channels.FileLock
import kotlin.io.path.appendText
import kotlin.io.path.div
import kotlin.io.path.pathString
import kotlin.io.path.readLines
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

@LinuxOnly
@Tag("cli-test-group-native")
class NativeSdkTest : NativeSdkTestBase() {

    @Test
    fun `build produces the SDK`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        val result = runCli(testProject("native-sdk"), kotlinNative, "build")

        val sdk = result.getTaskOutputPath(":native-sdk:buildNativeSdk") / "test-sdk.knsdk"
        assertContains((sdk / "manifest.properties").readLines(), "id=test-sdk")
        result.assertStdoutContains(sdk.pathString)
    }

    @Test
    fun `SDK is rebuilt only when its sources change`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")

        runCli(projectDir, kotlinNative, "build")
        runCli(projectDir, kotlinNative, "build")
        assertEquals(1, kotlinNative.buildsCount)

        (projectDir / "defs/device.def").appendText("package = device\n")
        runCli(projectDir, kotlinNative, "build")
        assertEquals(2, kotlinNative.buildsCount)
    }

    @Test
    fun `failure of the SDK builder is reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")
        (projectDir / "target.json").writeText("""{ "id": "broken" }""")

        val result = runCli(projectDir, kotlinNative, "build", expectedExitCode = 1)

        result.assertStderrContains("Failed to build Kotlin/Native SDK 'broken'")
        result.assertStderrContains("The target is not supported")
    }

    @Test
    fun `distribution without custom SDK support is reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        kotlinNative.setCompilerRevision("unknown")

        val result = runCli(testProject("native-sdk"), kotlinNative, "build", expectedExitCode = 1)

        result.assertStderrContains("does not support custom SDKs")
        result.assertStderrContains("settings.kotlin.version")
    }

    @Test
    fun `waiting for another build is reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        val result = withLockedKotlinSources(kotlinNative) { lock ->
            runCli(
                testProject("native-sdk"),
                "build",
                outputListener = ReleaseOnOutput(lock, WAITING_FOR_SDK_MESSAGE),
                configureEnvironment = { kotlinNative.configureEnvironment(this) },
            )
        }

        result.assertStdoutContains(WAITING_FOR_SDK_MESSAGE)
        assertEquals(1, kotlinNative.buildsCount)
    }

    @Test
    fun `SDK is not built for explicitly requested platforms`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        runCli(testProject("native-sdk"), kotlinNative, "build", "--platform=linuxX64")

        assertEquals(0, kotlinNative.buildsCount)
    }

    @Test
    fun `SDK is not an application`() = runSlowTest {
        val result = runCli(testProject("native-sdk"), "run", expectedExitCode = 1, assertEmptyStdErr = false)

        result.assertStderrContains("Module 'native-sdk' cannot be run because it is not an application module")
    }
}

/**
 * Releases the given [lock] as soon as the process prints the given [message].
 */
private class ReleaseOnOutput(private val lock: FileLock, private val message: String) : ProcessOutputListener {
    override fun onStdoutLine(line: String, pid: Long) {
        if (message in line) {
            lock.release()
        }
    }

    override fun onStderrLine(line: String, pid: Long) {}
}
