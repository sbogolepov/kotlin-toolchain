/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.test.native

import org.jetbrains.amper.cli.test.utils.FakeKotlinNative
import org.jetbrains.amper.cli.test.utils.assertStderrContains
import org.jetbrains.amper.cli.test.utils.assertStdoutContains
import org.jetbrains.amper.cli.test.utils.assertStdoutDoesNotContain
import org.jetbrains.amper.cli.test.utils.getTaskOutputPath
import org.jetbrains.amper.cli.test.utils.replaceText
import org.jetbrains.amper.cli.test.utils.runSlowTest
import org.jetbrains.amper.system.info.Arch
import org.jetbrains.amper.test.LinuxOnly
import org.junit.jupiter.api.Tag
import java.nio.file.Path
import kotlin.io.path.appendText
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.div
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests applications and libraries for the SDK that is built in the same project.
 */
@LinuxOnly
@Tag("cli-test-group-native")
class NativeSdkAppTest : NativeSdkTestBase() {

    @Test
    fun `app is built with the SDK, and the library works with any SDK`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        val result = runCli(appProject(), kotlinNative, "build", "--variant=debug")

        assertEquals(1, kotlinNative.buildsCount)
        val sdk = result.getTaskOutputPath(":sdk:buildNativeSdk") / "test-sdk.knsdk"
        val compilations = kotlinNative.compilerRuns.filter { "-target=custom_sdk" in it }
        assertEquals(compilations.size, kotlinNative.compilerRuns.size)
        val [libraries, programs] = compilations.partition { "-produce=library" in it }
        val [shared, app] = libraries.partition { "-Xshort-module-name=shared" in it }
        assertTrue(shared.single().none { it.startsWith("-Xcustom-sdk") }, "Unexpected SDK in ${shared.single()}")
        assertContains(app.single(), "-Xcustom-sdk=$sdk")
        assertContains(programs.single(), "-Xcustom-sdk=$sdk")
    }

    @Test
    fun `app is rebuilt only when the SDK changes`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = appProject()

        runCli(projectDir, kotlinNative, "build", "--variant=debug")
        val runsCount = kotlinNative.compilerRuns.size
        runCli(projectDir, kotlinNative, "build", "--variant=debug")
        assertEquals(runsCount, kotlinNative.compilerRuns.size)

        (projectDir / "sdk/files/include/device.h").createParentDirectories().writeText("int read_sensor(void);\n")
        runCli(projectDir, kotlinNative, "build", "--variant=debug")
        val newRuns = kotlinNative.compilerRuns.drop(runsCount)
        assertEquals(["-produce=library", "-produce=program"], newRuns.map { run -> run.single { it.startsWith("-produce") } })
    }

    @Test
    fun `app runs on this machine`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        val result = runCli(appProject(), kotlinNative, "run", "--", "first", "second")

        result.assertStdoutContains("Program with arguments: first second")
        result.assertStdoutDoesNotContain("Emulator")
    }

    @Test
    fun `app runs with the executor of the SDK`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = appProject(sdkArchitecture = "riscv64")
        addExecutor(projectDir)

        val result = runCli(projectDir, kotlinNative, "run", "--", "first", "second")

        result.assertStdoutContains("Emulator of app.kexe")
        result.assertStdoutContains("Program with arguments: first second")
    }

    @Test
    fun `executor of the app is used instead of the executor of the SDK`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = appProject(sdkArchitecture = "riscv64")
        addExecutor(projectDir)
        (projectDir / "app/run.sh").writeExecutor("Device")
        (projectDir / "app/module.yaml").replaceText("sdk: //sdk", "sdk: //sdk\n    executor: run.sh")

        val result = runCli(projectDir, kotlinNative, "run", "--", "first", "second")

        result.assertStdoutContains("Device of app.kexe")
        result.assertStdoutContains("Program with arguments: first second")
        result.assertStdoutDoesNotContain("Emulator")
    }

    @Test
    fun `missing executor of the app is reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = appProject()
        (projectDir / "app/module.yaml").replaceText("sdk: //sdk", "sdk: //sdk\n    executor: run.sh")

        val result = runCli(projectDir, kotlinNative, "run", expectedExitCode = 1)

        result.assertStderrContains(
            "The file from `settings.native.executor` does not exist: ${projectDir / "app/run.sh"}"
        )
    }

    @Test
    fun `app for another architecture requires an executor`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        val result = runCli(appProject(sdkArchitecture = "riscv64"), kotlinNative, "run", expectedExitCode = 1)

        result.assertStderrContains("This machine can't run programs for 'riscv64-test-linux-gnu'")
        result.assertStderrContains("`settings.nativeSdk.tests.executor` of module 'sdk'")
    }

    @Test
    fun `tests of the app are built with the SDK and run with its executor`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = appProject()
        addExecutor(projectDir)
        (projectDir / "app/test/test.kt").createParentDirectories().writeText("class Test\n")

        val result = runCli(projectDir, kotlinNative, "test", "-m", "app")

        result.assertStdoutContains("Emulator of app_test.kexe")
        result.assertStdoutContains("Passed fake test")
    }

    @Test
    fun `tests of a library that works with any SDK are not run`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = appProject()
        (projectDir / "shared/test/test.kt").createParentDirectories().writeText("class Test\n")

        runCli(projectDir, kotlinNative, "build", "-m", "shared", "--platform=customSdk")

        assertEquals([], kotlinNative.compilerRuns.filter { "-produce=program" in it })
        assertEquals(0, kotlinNative.buildsCount)
    }

    @Test
    fun `C bindings are generated with the SDK`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = appProject()
        addCinterop(projectDir / "app/cinterop")

        val result = runCli(projectDir, kotlinNative, "build", "--variant=debug")

        val sdk = result.getTaskOutputPath(":sdk:buildNativeSdk") / "test-sdk.knsdk"
        val arguments = kotlinNative.cinteropRuns.single()
        assertEquals("custom_sdk", arguments[arguments.indexOf("-target") + 1])
        assertEquals(sdk.toString(), arguments[arguments.indexOf("-Xcustom-sdk") + 1])
    }

    @Test
    fun `C bindings can't be generated without a specific SDK`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = appProject()
        addCinterop(projectDir / "shared/cinterop@customSdk")

        val result = runCli(projectDir, kotlinNative, "build", "-m", "shared", expectedExitCode = 1)

        result.assertStderrContains("Module 'shared' has C interop definitions, but no Kotlin/Native SDK")
        result.assertStderrContains("`settings.native.sdk`")
    }

    @Test
    fun `sources can be shared with other native platforms`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = appProject()
        val sharedModule = projectDir / "shared/module.yaml"
        sharedModule.replaceText("jvm, customSdk", "linuxX64, linuxArm64, customSdk")

        runCli(projectDir, kotlinNative, "build", "--variant=debug", "--platform=customSdk")

        assertEquals(3, kotlinNative.compilerRuns.size)
    }

    @Test
    fun `library for a specific SDK can't be published`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = appProject()
        (projectDir / "shared/module.yaml").appendText("""

            repositories:
              - id: mavenLocal
                url: mavenLocal
                publish: true

            settings:
              native:
                sdk: //sdk
              publishing:
                enabled: true
                group: com.example
                version: 1.0
        """.replaceIndent())

        val result = runCli(projectDir, kotlinNative, "publish", "mavenLocal", "-m", "shared", expectedExitCode = 1)

        result.assertStderrContains("Module 'shared' can't be published, because it only works with the Kotlin/Native SDK")
        result.assertStderrContains("remove `settings.native.sdk`")
    }

    private fun appProject(sdkArchitecture: String = currentArchitecture()): Path {
        val projectDir = testProject("native-sdk-app")
        val description = projectDir / "sdk/target.json"
        description.replaceText("x86_64", sdkArchitecture)
        return projectDir
    }

    private fun currentArchitecture() = when (Arch.current) {
        Arch.X64 -> "x86_64"
        Arch.Arm64 -> "aarch64"
    }

    private fun addExecutor(projectDir: Path) {
        (projectDir / "sdk/run.sh").writeExecutor("Emulator")
        (projectDir / "sdk/module.yaml").appendText("""

            settings:
              nativeSdk:
                tests:
                  executor: run.sh
        """.replaceIndent())
    }

    private fun addCinterop(definitionsDir: Path) {
        (definitionsDir.createDirectories() / "device.def").writeText("headers = device.h\n")
    }
}
