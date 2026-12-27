/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.pathString
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class KotlinSourcesTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var repository: Path
    private lateinit var firstRevision: String
    private lateinit var secondRevision: String

    private val checkoutDir get() = tempDir / "cache" / "checkout"

    @BeforeTest
    fun createRepository() = runTest {
        repository = (tempDir / "repository").createDirectories()
        (repository / ".gitignore").writeText("local.properties\n")
        (repository / "version.txt").writeText("first")
        firstRevision = repository.commitAll("First")
        (repository / "version.txt").writeText("second")
        secondRevision = repository.commitAll("Second")
    }

    @Test
    fun `only the requested revision is fetched`() = runTest {
        provideKotlinSources(repository.pathString, firstRevision, checkoutDir)

        assertEquals("first", (checkoutDir / "version.txt").readText())
        assertEquals(firstRevision, git(checkoutDir, "rev-parse", "HEAD"))

        provideKotlinSources(repository.pathString, secondRevision, tempDir / "second")

        assertEquals("1", git(tempDir / "second", "rev-list", "--count", "HEAD"), "The checkout must be shallow")
    }

    @Test
    fun `Kotlin Native build is enabled without making the checkout dirty`() = runTest {
        provideKotlinSources(repository.pathString, firstRevision, checkoutDir)

        assertContains((checkoutDir / "local.properties").readLines(), "kotlin.native.enabled=true")
        assertEquals("", git(checkoutDir, "status", "--porcelain"))
    }

    @Test
    fun `existing checkout is reused`() = runTest {
        provideKotlinSources(repository.pathString, firstRevision, checkoutDir)
        val buildOutput = checkoutDir / "build-output.txt"
        buildOutput.writeText("expensive")
        repository.deleteRecursively()

        provideKotlinSources(repository.pathString, firstRevision, checkoutDir)

        assertTrue(buildOutput.exists())
    }

    @Test
    fun `interrupted checkout is started over`() = runTest {
        checkoutDir.createDirectories()
        git(checkoutDir, "init", "--quiet")
        (checkoutDir / ".git/index.lock").writeText("")
        (checkoutDir / "version.txt").writeText("partial")

        provideKotlinSources(repository.pathString, firstRevision, checkoutDir)

        assertEquals("first", (checkoutDir / "version.txt").readText())
    }

    @Test
    fun `unknown revision is reported`() = runTest {
        val unknownRevision = "0123456789012345678901234567890123456789"

        val exception = assertFailsWith<NativeSdkException> {
            provideKotlinSources(repository.pathString, unknownRevision, checkoutDir)
        }

        assertContains(exception.message, unknownRevision)
        assertContains(exception.message, repository.pathString)
        assertContains(exception.message, "not our ref") // the reason given by Git
    }
}
