/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.test.native

import org.jetbrains.amper.cli.test.utils.FakeKotlinNative
import org.jetbrains.amper.cli.test.utils.assertStderrContains
import org.jetbrains.amper.cli.test.utils.assertStdoutContains
import org.jetbrains.amper.cli.test.utils.replaceText
import org.jetbrains.amper.cli.test.utils.runSlowTest
import org.jetbrains.amper.frontend.schema.DefaultVersions
import org.jetbrains.amper.test.Dirs
import org.jetbrains.amper.test.LinuxOnly
import org.jetbrains.amper.test.server.withFileServer
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.TestReporter
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.appendText
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.pathString
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests applications for an SDK from a Maven repository.
 */
@LinuxOnly
@Tag("cli-test-group-native")
class PublishedNativeSdkTest : NativeSdkTestBase() {

    private val version = "1.0-${DefaultVersions.kotlin}"
    private val publicationDir get() = mavenLocal / "com/example/test-sdk/$version"

    @Test
    fun `app is built with the published SDK`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        publishSdk(kotlinNative)

        val result = runCli(appProject(), kotlinNative, "run", "--", "first")

        result.assertStdoutContains("Program with arguments: first")
        assertEquals(1, kotlinNative.buildsCount) // only for the publication
        val sdkDir = kotlinNative.sdkDirOfProgram()
        assertEquals("test-sdk.knsdk", sdkDir.fileName.toString())
        assertEquals("tool", (sdkDir / "files/tool.txt").readText())
    }

    @Test
    fun `SDK is downloaded from a remote repository`(testReporter: TestReporter) = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val repository = (tempRoot / "shared-repository").createDirectories()
        // The cache is shared by all tests, so the other tests must not use the same artifact
        val artifactId = "remote-test-sdk"
        (Dirs.userCacheRoot / ".m2.cache/com/example" / artifactId).deleteRecursively()

        val _ = withFileServer(repository, testReporter) { baseUrl ->
            val sdkProjectDir = sdkProject(repositoryUrl = baseUrl)
            (sdkProjectDir / "module.yaml").replaceText("artifactId: test-sdk", "artifactId: $artifactId")
            runCli(sdkProjectDir, kotlinNative, "publish", "shared")

            val appProjectDir = appProject(repositoryUrl = baseUrl)
            (appProjectDir / "app/module.yaml").replaceText("com.example:test-sdk", "com.example:$artifactId")
            runCli(appProjectDir, kotlinNative, "build", "--variant=debug")
        }

        val sdkDir = kotlinNative.sdkDirOfProgram()
        assertContains(sdkDir.pathString, artifactId)
        assertEquals("tool", (sdkDir / "files/tool.txt").readText())
    }

    @Test
    fun `SDK for a specific host is found`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        publishSdk(kotlinNative, additionalFile = "tools/linker")

        runCli(appProject(), kotlinNative, "build", "--variant=debug")

        assertEquals("tool", (kotlinNative.sdkDirOfProgram() / "files/tools/linker").readText())
    }

    @Test
    fun `missing SDK is reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        val result = runCli(appProject(), kotlinNative, "build", expectedExitCode = 1)

        result.assertStderrContains(
            "Kotlin/Native SDK 'com.example:test-sdk:1.0' is not available for Kotlin ${DefaultVersions.kotlin}"
        )
        result.assertStderrContains("com.example:test-sdk:$version")
    }

    @Test
    fun `corrupted archive is reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        publishSdk(kotlinNative)
        (publicationDir / "test-sdk-$version.knsdk.tar.gz").writeText("corrupted")

        val result = runCli(appProject(), kotlinNative, "build", expectedExitCode = 1)

        result.assertStderrContains("test-sdk-$version.knsdk.tar.gz is corrupted")
        assertEquals([], kotlinNative.compilerRuns.filter { "-produce=program" in it })
    }

    @Test
    fun `SDK in an unknown format is reported`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        publishSdk(kotlinNative)
        (publicationDir / "test-sdk-$version.knsdk.properties").replaceText("formatVersion=1", "formatVersion=2")

        val result = runCli(appProject(), kotlinNative, "build", expectedExitCode = 1)

        result.assertStderrContains("has format version 2, but only version 1 is supported")
    }

    @Test
    fun `program and tests for another architecture run with the executor of the app`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        publishSdk(kotlinNative, architecture = "riscv64")
        val projectDir = appProject()
        (projectDir / "app/run.sh").writeExecutor("Emulator")
        (projectDir / "app/module.yaml").replaceText("test-sdk:1.0", "test-sdk:1.0\n    executor: run.sh")
        (projectDir / "app/test/test.kt").createParentDirectories().writeText("class Test\n")

        val runResult = runCli(projectDir, kotlinNative, "run", "--", "first")
        runResult.assertStdoutContains("Emulator of app.kexe")
        runResult.assertStdoutContains("Program with arguments: first")

        val testResult = runCli(projectDir, kotlinNative, "test", "-m", "app")
        testResult.assertStdoutContains("Emulator of app_test.kexe")
        testResult.assertStdoutContains("Passed fake test")
    }

    @Test
    fun `program for another architecture requires an executor`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        publishSdk(kotlinNative, architecture = "riscv64")

        val result = runCli(appProject(), kotlinNative, "run", expectedExitCode = 1)

        result.assertStderrContains("This machine can't run programs for 'riscv64-test-linux-gnu'")
        result.assertStderrContains("`settings.native.executor` of module 'app'")
        result.assertStderrContains("app.kexe")
    }

    @Test
    fun `published library works with any SDK`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        publishSdk(kotlinNative)
        val libraryProjectDir = appProject()
        (libraryProjectDir / "shared/module.yaml").appendText("""

            repositories:
              - id: mavenLocal
                url: mavenLocal
                publish: true

            settings:
              publishing:
                enabled: true
                group: com.example
                version: "1.0"
        """.replaceIndent())
        runCli(libraryProjectDir, kotlinNative, "publish", "mavenLocal", "-m", "shared")

        val projectDir = appProject()
        (projectDir / "app/module.yaml").replaceText("//shared", "com.example:shared:1.0")
        runCli(projectDir, kotlinNative, "build", "-m", "app", "--variant=debug")

        // The Kotlin Gradle plugin uses the same value of this attribute for libraries that work with any SDK
        val metadata = (mavenLocal / "com/example/shared/1.0/shared-1.0.module").readText()
        assertContains(metadata, "\"org.jetbrains.kotlin.native.target\": \"custom_sdk\"")
        val library = mavenLocal / "com/example/shared-customsdk/1.0/shared-customsdk-1.0.klib"
        val programArguments = kotlinNative.compilerRuns.last { "-produce=program" in it }
        assertTrue(programArguments.any { it.endsWith(library.toString()) }, "No $library in $programArguments")
    }

    private suspend fun publishSdk(
        kotlinNative: FakeKotlinNative,
        architecture: String = "x86_64",
        additionalFile: String = "tool.txt",
    ) {
        runCli(sdkProject(architecture, additionalFile), kotlinNative, "publish", "mavenLocal")
        check(publicationDir.exists()) { "$publicationDir should exist" }
    }

    private fun sdkProject(
        architecture: String = "x86_64",
        additionalFile: String = "tool.txt",
        repositoryUrl: String = "https://repo.example.com",
    ): Path {
        val projectDir = testProject("native-sdk-publish")
        (projectDir / "target.json").replaceText("x86_64", architecture)
        (projectDir / "module.yaml").replaceText("REPO_URL", repositoryUrl)
        (projectDir / "files" / additionalFile).createParentDirectories().writeText("tool")
        return projectDir
    }

    /**
     * The project with an application and a library, but without the module of the SDK.
     */
    private fun appProject(repositoryUrl: String = "mavenLocal"): Path {
        val projectDir = testProject("native-sdk-app")
        (projectDir / "project.yaml").replaceText("  - ./sdk\n", "")
        val moduleFile = projectDir / "app/module.yaml"
        moduleFile.replaceText("//sdk", "com.example:test-sdk:1.0")
        moduleFile.appendText("\nrepositories:\n  - $repositoryUrl\n")
        return projectDir
    }

    private fun FakeKotlinNative.sdkDirOfProgram(): Path {
        val arguments = compilerRuns.last { "-produce=program" in it }
        return Path(arguments.single { it.startsWith("-Xcustom-sdk=") }.removePrefix("-Xcustom-sdk="))
    }
}
