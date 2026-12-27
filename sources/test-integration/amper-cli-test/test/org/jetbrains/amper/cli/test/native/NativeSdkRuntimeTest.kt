/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.test.native

import org.jetbrains.amper.cli.test.utils.FakeKotlinNative
import org.jetbrains.amper.cli.test.utils.WAITING_FOR_SDK_MESSAGE
import org.jetbrains.amper.cli.test.utils.assertStderrContains
import org.jetbrains.amper.cli.test.utils.assertStdoutContains
import org.jetbrains.amper.cli.test.utils.assertStdoutDoesNotContain
import org.jetbrains.amper.cli.test.utils.getTaskOutputPath
import org.jetbrains.amper.cli.test.utils.runSlowTest
import org.jetbrains.amper.cli.test.utils.withLockedKotlinSources
import org.jetbrains.amper.test.LinuxOnly
import org.junit.jupiter.api.Tag
import kotlin.io.path.appendText
import kotlin.io.path.div
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

@LinuxOnly
@Tag("cli-test-group-native")
class NativeSdkRuntimeTest : NativeSdkTestBase() {

    @Test
    fun `SDK is rebuilt when the runtime changes`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")
        runCli(projectDir, kotlinNative, "build")

        runCli(projectDir, kotlinNative, "tool", "native-sdk-runtime")
        (projectDir / "runtime/main/cpp/Console.cpp").appendText("changed\n")
        val result = runCli(projectDir, kotlinNative, "build")

        val sdk = result.getTaskOutputPath(":native-sdk:buildNativeSdk") / "test-sdk.knsdk"
        assertEquals("original console\nchanged\n", (sdk / "runtime/runtime.bc").readText())
        assertEquals(2, kotlinNative.buildsCount)
    }

    @Test
    fun `changes of the runtime are kept when the Kotlin version changes`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")
        runCli(projectDir, kotlinNative, "tool", "native-sdk-runtime")
        (projectDir / "runtime/main/cpp/Console.cpp").writeText("changed console\n")
        kotlinNative.updateRuntime("main/cpp/Types.h", "new types")

        val outdated = runCli(projectDir, kotlinNative, "build", expectedExitCode = 1)
        outdated.assertStderrContains("kotlin tool native-sdk-runtime")

        runCli(projectDir, kotlinNative, "tool", "native-sdk-runtime")
        assertEquals("new types\n", (projectDir / "runtime/main/cpp/Types.h").readText())

        val result = runCli(projectDir, kotlinNative, "build")
        val sdk = result.getTaskOutputPath(":native-sdk:buildNativeSdk") / "test-sdk.knsdk"
        assertEquals("changed console\n", (sdk / "runtime/runtime.bc").readText())
    }

    @Test
    fun `conflicts with the new version of the runtime are reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")
        runCli(projectDir, kotlinNative, "tool", "native-sdk-runtime")
        val console = projectDir / "runtime/main/cpp/Console.cpp"
        console.writeText("changed console\n")
        kotlinNative.updateRuntime("main/cpp/Console.cpp", "new console")

        val result = runCli(projectDir, kotlinNative, "tool", "native-sdk-runtime", expectedExitCode = 1)

        result.assertStderrContains("main/cpp/Console.cpp")
        assertContains(console.readText(), "<<<<<<<")
    }

    @Test
    fun `runtime is copied without waiting for other builds`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")

        val result = withLockedKotlinSources(kotlinNative) {
            runCli(projectDir, kotlinNative, "tool", "native-sdk-runtime")
        }

        assertEquals("original console\n", (projectDir / "runtime/main/cpp/Console.cpp").readText())
        result.assertStdoutDoesNotContain(WAITING_FOR_SDK_MESSAGE)
    }

    @Test
    fun `changes that tie the SDK to the compiler are reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = testProject("native-sdk")
        runCli(projectDir, kotlinNative, "tool", "native-sdk-runtime")
        (projectDir / "runtime/main/cpp/Types.h").writeText("changed types\n")

        val result = runCli(projectDir, kotlinNative, "check", "native-sdk")

        result.assertStdoutContains("only works with the compiler it was built with")
        result.assertStdoutContains("headers")
    }

    @Test
    fun `runtime is only available for SDK modules`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        val result = runCli(testProject("jvm-kotlin-test-smoke"), kotlinNative, "tool", "native-sdk-runtime", expectedExitCode = 1)

        result.assertStderrContains("native/sdk")
    }
}
