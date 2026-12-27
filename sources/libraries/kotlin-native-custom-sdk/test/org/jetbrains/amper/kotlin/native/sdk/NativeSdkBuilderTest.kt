/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@DisabledOnOs(OS.WINDOWS, disabledReason = "Kotlin/Native SDKs can't be built on Windows yet")
class NativeSdkBuilderTest {

    @TempDir
    lateinit var tempDir: Path

    private val kotlinSourcesDir get() = tempDir / "kotlin"
    private val konanHome get() = tempDir / "konan home"
    private val javaHome get() = tempDir / "jdk"
    private val outputDir get() = tempDir / "output"
    private val sources get() = NativeSdkSources(tempDir / "my sdk")

    private val gradleBuild get() = KotlinGradleBuild(kotlinSourcesDir, konanHome, javaHome, useDaemon = true)
    private val builder get() = NativeSdkBuilder(gradleBuild)

    @BeforeTest
    fun createSdkSources() {
        sources.rootDir.createDirectories()
        sources.descriptionFile.writeText("""{ "id": "my-sdk" }""")
    }

    @Test
    fun `SDK builder uses the prebuilt distribution`() = runTest {
        createGradleWrapper("""
            mkdir "${'$'}output"
            printf '%s\n' "${'$'}JAVA_HOME" "$@" > "${'$'}output/arguments.txt"
        """.trimIndent())

        val sdk = builder.build(sources, outputDir)

        assertEquals(outputDir / "my-sdk.knsdk", sdk)
        assertEquals(
            expected = [
                "$javaHome",
                "--console=plain",
                ":kotlin-native:assembleCustomSdk",
                "-PcustomSdk.description=${sources.descriptionFile}",
                "-PcustomSdk.output=${outputDir / "my-sdk.knsdk"}",
                "-Pkonan.home=$konanHome",
            ],
            actual = (sdk / "arguments.txt").readLines(),
        )
    }

    @Test
    fun `Gradle daemon can be disabled`() = runTest {
        createGradleWrapper("""
            mkdir "${'$'}output"
            echo "$@" > "${'$'}output/arguments.txt"
        """.trimIndent())

        val gradleBuild = KotlinGradleBuild(kotlinSourcesDir, konanHome, javaHome, useDaemon = false)
        val sdk = NativeSdkBuilder(gradleBuild).build(sources, outputDir)

        assertContains((sdk / "arguments.txt").readText(), "--no-daemon")
    }

    @Test
    fun `previous output is deleted before the build`() = runTest {
        // the SDK builder may refuse to replace SDKs that are built from another revision of Kotlin
        createGradleWrapper("""
            [ -z "$(ls "$(dirname "${'$'}output")")" ]
            mkdir "${'$'}output"
        """.trimIndent())
        (outputDir / "my-sdk.knsdk/runtime").createDirectories()
        (outputDir / "old-id.knsdk").createDirectories()

        val sdk = builder.build(sources, outputDir)

        assertEquals([sdk], outputDir.listDirectoryEntries())
    }

    @Test
    fun `sources of Kotlin that can't build to the given directory are reported`() = runTest {
        createGradleWrapper("mkdir -p kotlin-native/build/customSdk/my-sdk.knsdk")

        val exception = assertFailsWith<NativeSdkException> { builder.build(sources, outputDir) }

        assertContains(exception.message, "Please use a newer version of Kotlin")
    }

    @Test
    fun `failure of the SDK builder is reported`() = runTest {
        createGradleWrapper("""
            echo "Unknown SDK property 'foo'" >&2
            exit 1
        """.trimIndent())

        val exception = assertFailsWith<NativeSdkException> { builder.build(sources, outputDir) }

        assertContains(exception.message, "my-sdk")
        assertContains(exception.message, "Unknown SDK property 'foo'")
    }

    private fun createGradleWrapper(script: String) {
        val readOutput = """
            for argument in "$@"; do
              case "${'$'}argument" in
                -PcustomSdk.output=*) output="${'$'}{argument#*=}" ;;
              esac
            done
        """.trimIndent()
        kotlinSourcesDir.addScript("gradlew", "$readOutput\n$script")
    }
}
