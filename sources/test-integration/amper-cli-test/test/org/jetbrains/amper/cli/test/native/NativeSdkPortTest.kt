/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.test.native

import org.jetbrains.amper.cli.test.utils.FakeKotlinNative
import org.jetbrains.amper.cli.test.utils.assertStderrContains
import org.jetbrains.amper.cli.test.utils.assertStdoutContains
import org.jetbrains.amper.cli.test.utils.assertStdoutDoesNotContain
import org.jetbrains.amper.cli.test.utils.getTaskOutputPath
import org.jetbrains.amper.cli.test.utils.runSlowTest
import org.jetbrains.amper.test.LinuxOnly
import org.junit.jupiter.api.Tag
import kotlin.io.path.appendText
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@LinuxOnly
@Tag("cli-test-group-native")
class NativeSdkPortTest : NativeSdkTestBase() {

    @Test
    fun `services of the runtime can be replaced`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")
        runCli(projectDir, kotlinNative, "build")

        runCli(projectDir, kotlinNative, "tool", "native-sdk-port", "Clock")
        assertFalse((projectDir / "port/ThreadId.cpp").exists())
        (projectDir / "port/Clock.cpp").appendText("changed\n")
        val result = runCli(projectDir, kotlinNative, "build")

        val sdk = result.getTaskOutputPath(":native-sdk:buildNativeSdk") / "test-sdk.knsdk"
        assertEquals("original clock\nchanged\noriginal thread id\n", (sdk / "runtime/porting.bc").readText())
        assertEquals(2, kotlinNative.buildsCount)
    }

    @Test
    fun `new project contains the services that can be replaced`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = newEmptyProjectDir(setupWrappers = true)

        runCli(projectDir, kotlinNative, "init", "--no-ai", "--from-template=native-sdk")

        assertEquals("original thread id\n", (projectDir / "port/ThreadId.cpp").readText())
        assertFalse((projectDir / "runtime").exists())

        (projectDir / "port/Clock.cpp").writeText("changed clock\n")
        val result = runCli(projectDir, kotlinNative, "build")

        val sdk = result.getTaskOutputPath(":new:buildNativeSdk") / "my-native-sdk.knsdk"
        assertEquals("changed clock\noriginal thread id\n", (sdk / "runtime/porting.bc").readText())
    }

    @Test
    fun `new project is created even if the services are not available`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        kotlinNative.setCompilerRevision("unknown")
        val projectDir = newEmptyProjectDir(setupWrappers = true)

        val result = runCli(projectDir, kotlinNative, "init", "--no-ai", "--from-template=native-sdk")

        assertFalse((projectDir / "port").exists())
        result.assertStdoutContains("does not support custom SDKs")
        result.assertStdoutContains("kotlin tool native-sdk-port --all")
        result.assertStdoutContains("Project successfully generated")
    }

    @Test
    fun `all services can be copied`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")

        runCli(projectDir, kotlinNative, "tool", "native-sdk-port", "--all")

        assertEquals("original clock\n", (projectDir / "port/Clock.cpp").readText())
        assertEquals("original thread id\n", (projectDir / "port/ThreadId.cpp").readText())

        val result = runCli(projectDir, kotlinNative, "tool", "native-sdk-port", "--all", "Clock", expectedExitCode = 1)
        result.assertStderrContains("--all")
    }

    @Test
    fun `available services are listed`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")

        val result = runCli(projectDir, kotlinNative, "tool", "native-sdk-port")

        result.assertStdoutContains("Clock, ThreadId")
        assertFalse((projectDir / "port").exists())
    }

    @Test
    fun `unknown services are reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")

        val result = runCli(projectDir, kotlinNative, "tool", "native-sdk-port", "Clocks", expectedExitCode = 1)

        result.assertStderrContains("'Clocks'")
        result.assertStderrContains("Clock, ThreadId")
    }

    @Test
    fun `services are updated when the Kotlin version changes`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")
        runCli(projectDir, kotlinNative, "tool", "native-sdk-port", "Clock", "ThreadId")
        (projectDir / "port/ThreadId.cpp").writeText("my thread id\n")
        kotlinNative.updateRuntime("porting/cpp/Clock.cpp", "new clock")

        val outdated = runCli(projectDir, kotlinNative, "build")
        outdated.assertStdoutContains("kotlin tool native-sdk-port")

        runCli(projectDir, kotlinNative, "tool", "native-sdk-port")
        assertEquals("new clock\n", (projectDir / "port/Clock.cpp").readText())
        assertEquals("my thread id\n", (projectDir / "port/ThreadId.cpp").readText())

        val updated = runCli(projectDir, kotlinNative, "build")
        updated.assertStdoutDoesNotContain("kotlin tool native-sdk-port")
    }

    @Test
    fun `services that can't be updated are reported and not changed`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")
        runCli(projectDir, kotlinNative, "tool", "native-sdk-port", "Clock")
        (projectDir / "port/Clock.cpp").writeText("my clock\n")
        kotlinNative.updateRuntime("porting/cpp/Clock.cpp", "new clock")

        val result = runCli(projectDir, kotlinNative, "tool", "native-sdk-port")

        result.assertStdoutContains("- Clock.cpp")
        assertEquals("my clock\n", (projectDir / "port/Clock.cpp").readText())
    }

    @Test
    fun `services are only available for SDK modules`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("jvm-kotlin-test-smoke")

        val result = runCli(
            projectDir, kotlinNative, "tool", "native-sdk-port", "-m", "jvm-kotlin-test-smoke", "Clock",
            expectedExitCode = 1,
        )

        result.assertStderrContains("The product type of module 'jvm-kotlin-test-smoke' is not `native/sdk`")
        assertFalse((projectDir / "port").exists())
    }
}
