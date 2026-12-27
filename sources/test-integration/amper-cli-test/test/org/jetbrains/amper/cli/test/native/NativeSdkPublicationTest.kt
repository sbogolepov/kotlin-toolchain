/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.test.native

import com.sun.net.httpserver.BasicAuthenticator
import org.jetbrains.amper.cli.test.utils.FakeKotlinNative
import org.jetbrains.amper.cli.test.utils.assertStderrContains
import org.jetbrains.amper.cli.test.utils.assertStdoutContains
import org.jetbrains.amper.cli.test.utils.assertStdoutDoesNotContain
import org.jetbrains.amper.cli.test.utils.replaceText
import org.jetbrains.amper.cli.test.utils.runSlowTest
import org.jetbrains.amper.frontend.schema.DefaultVersions
import org.jetbrains.amper.test.LinuxOnly
import org.jetbrains.amper.test.server.withFileServer
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.TestReporter
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.createParentDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

private const val CHANGED_INTERFACES = "changed since version"

private const val TEST_USER = "test-user"
private const val TEST_PASSWORD = "test-password"

/**
 * Nothing listens on this port, so requests fail immediately and don't leave the machine.
 */
private const val UNAVAILABLE_REPOSITORY = "http://127.0.0.1:1"

@LinuxOnly
@Tag("cli-test-group-native")
class NativeSdkPublicationTest : NativeSdkTestBase() {

    private val sharedRepository get() = tempRoot / "shared-repository"

    private val version = "1.0-${DefaultVersions.kotlin}"

    @Test
    fun `check links with the SDK`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        runCli(sdkProject(), kotlinNative, "check", "native-sdk").assertStdoutContains("Check successful")

        assertEquals(2, kotlinNative.compilationsCount)
    }

    @Test
    fun `check is listed and can be skipped`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = sdkProject()

        runCli(projectDir, kotlinNative, "show", "checks", "--format=plain").assertStdoutContains("native-sdk")
        val result = runCli(projectDir, kotlinNative, "check", "--skip=native-sdk", "--skip=tests", expectedExitCode = 1)

        result.assertStderrContains("No checks were found")
        assertEquals(0, kotlinNative.buildsCount)
    }

    @Test
    fun `check reports non-portable SDKs`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = sdkProject()
        val _ = ((projectDir / "files").createDirectories() / "link").createSymbolicLinkPointingTo(Path("/etc/hosts"))

        val result = runCli(projectDir, kotlinNative, "check", "native-sdk", expectedExitCode = 1)

        result.assertStderrContains("Kotlin/Native SDK 'test-sdk' doesn't work on other machines")
        result.assertStderrContains("files/link points to the absolute path /etc/hosts")
    }

    @Test
    fun `names that only differ in case are reported as a warning`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = sdkProject()
        val filesDir = (projectDir / "files").createDirectories()
        (filesDir / "mark.h").writeText("")
        (filesDir / "MARK.h").writeText("")

        val result = runCli(projectDir, kotlinNative, "check", "native-sdk", assertEmptyStdErr = false)

        result.assertStdoutContains("files/MARK.h, files/mark.h")
    }

    @Test
    fun `SDK is published to a shared repository`(testReporter: TestReporter) = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val _ = sharedRepository.createDirectories()

        val _ = withFileServer(sharedRepository, testReporter) { baseUrl ->
            runCli(sdkProject(baseUrl), kotlinNative, "publish", "shared")
        }

        val publicationDir = sharedRepository / "com/example/test-sdk/$version"
        assertEquals(
            expected = [
                "test-sdk-$version.knsdk.properties",
                "test-sdk-$version.knsdk.tar.gz",
                "test-sdk-$version.pom",
            ],
            actual = publicationDir.artifactNames(),
        )
        val archive = publicationDir / "test-sdk-$version.knsdk.tar.gz"
        val checksum = MessageDigest.getInstance("SHA-256").digest(archive.readBytes()).toHexString()
        assertEquals(
            expected = """
                abiVersion=1
                archive.sha256=$checksum
                formatVersion=1
                id=test-sdk
                interfaceFingerprint=4294967295
                konan.targetTriple=x86_64-test-linux-gnu
                mode=release

            """.trimIndent(),
            actual = (publicationDir / "test-sdk-$version.knsdk.properties").readText(),
        )
        val pom = (publicationDir / "test-sdk-$version.pom").readText()
        assertContains(pom, "<packaging>pom</packaging>")
        assertContains(pom, "<version>$version</version>")
        // Gradle fails to resolve the publication if it has this marker without the actual Gradle metadata
        assertFalse("published-with-gradle-metadata" in pom)
    }

    @Test
    fun `SDK with tools for a specific host is published with a classifier`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = sdkProject()
        ((projectDir / "files/tools").createDirectories() / "linker").writeText("")

        runCli(projectDir, kotlinNative, "publish", "mavenLocal")

        val artifactNames = (mavenLocal / "com/example/test-sdk/$version").artifactNames()
        assertContains(artifactNames, "test-sdk-$version-linux_x64.knsdk.properties")
        assertContains(artifactNames, "test-sdk-$version-linux_x64.knsdk.tar.gz")
        assertContains(artifactNames, "test-sdk-$version.pom")
    }

    @Test
    fun `check warns about SDKs that only work with the current compiler`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        kotlinNative.setCompilerRevision(kotlinNative.revision, isClean = false)

        val result = runCli(sdkProject(), kotlinNative, "check", "native-sdk", assertEmptyStdErr = false)

        result.assertStdoutContains("Kotlin/Native SDK 'test-sdk' only works with the compiler it was built with")
        result.assertStdoutContains("Check successful")
    }

    @Test
    fun `Kotlin version is added before the SNAPSHOT suffix`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = sdkProject()
        val moduleFile = projectDir / "module.yaml"
        moduleFile.replaceText("\"1.0\"", "1.0-SNAPSHOT")

        runCli(projectDir, kotlinNative, "publish", "mavenLocal")

        val snapshotVersion = "1.0-${DefaultVersions.kotlin}-SNAPSHOT"
        val archive = mavenLocal / "com/example/test-sdk/$snapshotVersion/test-sdk-$snapshotVersion.knsdk.tar.gz"
        assertEquals(true, archive.exists(), "$archive should exist")
    }

    @Test
    fun `local SDK can only be published to Maven local`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        kotlinNative.setCompilerRevision(kotlinNative.revision, isClean = false)
        val projectDir = sdkProject()

        runCli(projectDir, kotlinNative, "publish", "mavenLocal")
        val result = runCli(projectDir, kotlinNative, "publish", "shared", expectedExitCode = 1)

        assertContains(
            (mavenLocal / "com/example/test-sdk/$version").artifactNames(), "test-sdk-$version.knsdk.tar.gz"
        )
        result.assertStderrContains("Kotlin/Native SDK 'test-sdk' only works with the compiler it was built with")
    }

    @Test
    fun `non-portable SDK can't be published to a shared repository`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = sdkProject()
        val _ = ((projectDir / "files").createDirectories() / "link").createSymbolicLinkPointingTo(Path("/etc/hosts"))

        val result = runCli(projectDir, kotlinNative, "publish", "shared", expectedExitCode = 1)

        result.assertStderrContains("files/link points to the absolute path /etc/hosts")
    }

    @Test
    fun `published version must match the version of the compiler`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        kotlinNative.setCompilerVersion("2.42.0")

        val result = runCli(sdkProject(), kotlinNative, "publish", "shared", expectedExitCode = 1)

        result.assertStderrContains("has version 2.42.0, but `settings.kotlin.version` is ${DefaultVersions.kotlin}")
    }

    @Test
    fun `check warns about interfaces that changed since the last publication`(testReporter: TestReporter) = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val _ = sharedRepository.createDirectories()

        val _ = withFileServer(sharedRepository, testReporter, TestAuthenticator) { baseUrl ->
            val projectDir = sdkProject(baseUrl)
            (projectDir / "module.yaml").replaceText("url: $baseUrl", """
                url: $baseUrl
                    credentials:
                      file: credentials.properties
                      usernameKey: user
                      passwordKey: password
            """.trimIndent())
            (projectDir / "credentials.properties").writeText("user=$TEST_USER\npassword=$TEST_PASSWORD\n")
            val header = (projectDir / "files/include").createDirectories() / "api.h"
            header.writeText("int first();")
            runCli(projectDir, kotlinNative, "publish", "shared").assertStdoutDoesNotContain(CHANGED_INTERFACES)
            header.writeText("int second();")
            (projectDir / "module.yaml").replaceText("\"1.0\"", "\"1.1\"")
            runCli(projectDir, kotlinNative, "publish", "shared", assertEmptyStdErr = false).assertStdoutContains(
                "The C headers or platform libraries of Kotlin/Native SDK 'test-sdk' changed since version $version"
            )

            // Only the last version matters: the author has already decided whether it's compatible with older ones
            runCli(projectDir, kotlinNative, "check", "native-sdk").assertStdoutDoesNotContain(CHANGED_INTERFACES)

            header.writeText("int third();")
            runCli(projectDir, kotlinNative, "check", "native-sdk", assertEmptyStdErr = false)
                .assertStdoutContains("changed since version 1.1-${DefaultVersions.kotlin}")

            (projectDir / "target.json").replaceText("\"id\"", "\"abiVersion\": 2,\n  \"id\"")
            runCli(projectDir, kotlinNative, "check", "native-sdk").assertStdoutDoesNotContain(CHANGED_INTERFACES)
        }
    }

    @Test
    fun `check compares interfaces with the SDK in Maven Central`(testReporter: TestReporter) = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        writePublishedDescriptor(
            fileName = "test-sdk-$version-linux_x64.knsdk.properties",
            text = "abiVersion=1\narchive.sha256=0\nformatVersion=1\nid=test-sdk\ninterfaceFingerprint=0\n",
        )

        val _ = withFileServer(sharedRepository, testReporter) { baseUrl ->
            val projectDir = testProject("native-sdk-publish")
            (projectDir / "module.yaml").writeText("""
                product: native/sdk

                description: A test SDK

                repositories:
                  - id: mavenCentral
                    url: $baseUrl

                settings:
                  publishing:
                    enabled: true
                    group: com.example
                    artifactId: test-sdk
                    version: "1.1"
                    signArtifacts: true
                    publishSources: true
                    mavenCentral: enabled
                    pom:
                      url: https://example.org
                      scm: https://git.example.org
                      licenses:
                        - name: MIT
                          url: https://opensource.org/licenses/MIT
                      developers:
                        - John Doe
            """.trimIndent())
            ((projectDir / "files/tools").createDirectories() / "linker").writeText("")

            runCli(projectDir, kotlinNative, "check", "native-sdk", assertEmptyStdErr = false)
                .assertStdoutContains("changed since version $version")
        }
    }

    @Test
    fun `check doesn't need access to the published SDKs`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)

        val result = runCli(sdkProject(), kotlinNative, "check", "native-sdk", assertEmptyStdErr = false)

        result.assertStdoutContains("Can't compare Kotlin/Native SDK 'test-sdk' with its last published version")
        result.assertStdoutContains("Check successful")
    }

    @Test
    fun `check finds the last SDK for the current host`(testReporter: TestReporter) = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val newVersion = "1.1-${DefaultVersions.kotlin}"
        val otherHostDir = sharedRepository / "other-host/com/example/test-sdk"
        otherHostDir.writeMavenMetadata(version, newVersion)
        for (otherHostVersion in [version, newVersion]) {
            val _ = (otherHostDir / otherHostVersion / "test-sdk-$otherHostVersion-macos_arm64.knsdk.properties")
                .createParentDirectories()
                .createFile()
        }
        writePublishedDescriptor(
            fileName = "test-sdk-$version-linux_x64.knsdk.properties",
            text = "abiVersion=1\narchive.sha256=0\nformatVersion=1\nid=test-sdk\ninterfaceFingerprint=0\n",
        )

        val _ = withFileServer(sharedRepository, testReporter) { baseUrl ->
            val projectDir = sdkProject(baseUrl)
            (projectDir / "module.yaml").replaceText("  - id: shared\n", """
                |  - id: otherHost
                |    url: $baseUrl/other-host
                |    resolve: false
                |    publish: true
                |  - id: shared
                |
            """.trimMargin())
            ((projectDir / "files/tools").createDirectories() / "linker").writeText("")

            runCli(projectDir, kotlinNative, "check", "native-sdk", assertEmptyStdErr = false)
                .assertStdoutContains("changed since version $version")
        }
    }

    @Test
    fun `incomplete description of the published SDK doesn't fail the check`(testReporter: TestReporter) = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        writePublishedDescriptor(
            fileName = "test-sdk-$version.knsdk.properties",
            text = "abiVersion=1\narchive.sha256=0\nformatVersion=1\nid=test-sdk\n",
        )

        val _ = withFileServer(sharedRepository, testReporter) { baseUrl ->
            val result = runCli(sdkProject(baseUrl), kotlinNative, "check", "native-sdk", assertEmptyStdErr = false)

            result.assertStdoutContains("Missing property 'interfaceFingerprint'")
            result.assertStdoutContains("Check successful")
        }
    }

    @Test
    fun `check doesn't need complete publishing settings`() = runSlowTest {
        val kotlinNative = FakeKotlinNative.createIn(tempRoot)
        val projectDir = sdkProject()
        (projectDir / "module.yaml").replaceText("    group: com.example\n", "")

        runCli(projectDir, kotlinNative, "check", "native-sdk").assertStdoutContains("Check successful")
    }

    private fun writePublishedDescriptor(fileName: String, text: String) {
        val artifactDir = sharedRepository / "com/example/test-sdk"
        artifactDir.writeMavenMetadata(version)
        (artifactDir / version / fileName).createParentDirectories().writeText(text)
    }

    private fun Path.writeMavenMetadata(vararg versions: String) {
        val versionElements = versions.joinToString("") { "<version>$it</version>" }
        (this / "maven-metadata.xml").createParentDirectories()
            .writeText("<metadata><versioning><versions>$versionElements</versions></versioning></metadata>")
    }

    private fun sdkProject(sharedRepositoryUrl: String = UNAVAILABLE_REPOSITORY): Path {
        val projectDir = testProject("native-sdk-publish")
        val moduleFile = projectDir / "module.yaml"
        moduleFile.replaceText("REPO_URL", sharedRepositoryUrl)
        return projectDir
    }

    private fun Path.artifactNames(): List<String> = listDirectoryEntries().map { it.name }
        .filterNot { it.startsWith("_") || it.endsWith(".md5") || it.endsWith(".sha1") }
        .sorted()
}

private object TestAuthenticator : BasicAuthenticator("test") {
    override fun checkCredentials(username: String, password: String): Boolean =
        username == TEST_USER && password == TEST_PASSWORD
}
