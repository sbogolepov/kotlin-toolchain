/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.moveTo
import kotlin.io.path.pathString
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class NativeSdkRuntimeSourcesTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var repository: Path
    private lateinit var oldRevision: String
    private lateinit var newRevision: String

    private val cacheDir get() = tempDir / "cache" / "runtime"
    private val runtimeDir get() = tempDir / "sdk" / "runtime"
    private val runtime get() = NativeSdkRuntimeSources(runtimeDir)

    @BeforeTest
    fun createRepository() = runTest {
        repository = (tempDir / "repository").createDirectories()
        (repository / ".gitignore").writeText("local.properties\n")
        writeKotlinRuntime("main/cpp/Console.cpp", "first\n\n\n\n\nlast\n")
        writeKotlinRuntime("main/cpp/Types.h", "types")
        writeKotlinRuntime("main/cpp/Old.cpp", "old")
        writeKotlinRuntime("main/kotlin/Array.kt", "class Array")
        writeKotlinRuntime("main/README.md", "readme")
        oldRevision = repository.commitAll("Old")

        writeKotlinRuntime("main/cpp/Console.cpp", "first\n\n\n\n\nlast changed in Kotlin\n")
        writeKotlinRuntime("main/cpp/Types.h", "new types")
        writeKotlinRuntime("main/cpp/New.cpp", "new")
        (repository / "kotlin-native/runtime/src/main/cpp/Old.cpp").deleteExisting()
        newRevision = repository.commitAll("New")
    }

    @Test
    fun `runtime is copied to the project without the sources of the standard library`() = runTest {
        val result = runtime.update(cacheDir, oldRevision, repository.pathString)

        assertEquals(
            ["kotlin-revision.txt", "main/cpp/Console.cpp", "main/cpp/Old.cpp", "main/cpp/Types.h"],
            runtimeDir.relativeFiles(),
        )
        assertEquals("types", readRuntime("main/cpp/Types.h"))
        assertEquals([], result.conflicts)
    }

    @Test
    fun `changes are applied to the sources of Kotlin`() = runTest {
        val checkout = checkout(oldRevision)
        runtime.update(cacheDir, oldRevision, repository.pathString)
        writeRuntime("main/cpp/Console.cpp", "patched")
        writeRuntime("port/cpp/Port.cpp", "port")
        writeRuntime("main/cpp/Console.cpp.orig", "backup")

        runtime.applyTo(checkout, oldRevision)

        assertEquals("patched", (checkout / "kotlin-native/runtime/src/main/cpp/Console.cpp").readText())
        assertEquals("port", (checkout / "kotlin-native/runtime/src/port/cpp/Port.cpp").readText())
        assertEquals(
            "M kotlin-native/runtime/src/main/cpp/Console.cpp\n?? kotlin-native/runtime/src/port/cpp/Port.cpp",
            checkout.status(),
        )
    }

    @Test
    fun `changes of other SDKs are reverted`() = runTest {
        val checkout = checkout(oldRevision)
        runtime.update(cacheDir, oldRevision, repository.pathString)
        writeRuntime("main/cpp/Console.cpp", "patched")
        writeRuntime("port/cpp/Port.cpp", "port")
        runtime.applyTo(checkout, oldRevision)

        NativeSdkRuntimeSources(tempDir / "sdk without runtime" / "runtime").applyTo(checkout, oldRevision)

        assertEquals("", checkout.status())
    }

    @Test
    fun `files that are missing in the project are taken from Kotlin`() = runTest {
        val checkout = checkout(oldRevision)
        runtime.update(cacheDir, oldRevision, repository.pathString)
        (runtimeDir / "main/cpp/Types.h").deleteExisting()

        runtime.applyTo(checkout, oldRevision)

        assertEquals("", checkout.status())
    }

    @Test
    fun `runtime of another revision is not applied`() = runTest {
        runtime.update(cacheDir, oldRevision, repository.pathString)

        val exception = assertFailsWith<NativeSdkException> { runtime.applyTo(checkout(newRevision), newRevision) }

        assertContains(exception.message, oldRevision)
        assertContains(exception.message, newRevision)
    }

    @Test
    fun `runtime of unknown revision is not applied`() = runTest {
        writeRuntime("main/cpp/Console.cpp", "patched")

        val exception = assertFailsWith<NativeSdkException> { runtime.applyTo(checkout(oldRevision), oldRevision) }

        assertContains(exception.message, "kotlin-revision.txt")
    }

    @Test
    fun `update keeps the changes of the author`() = runTest {
        runtime.update(cacheDir, oldRevision, repository.pathString)
        writeRuntime("main/cpp/Console.cpp", "first changed in SDK\n\n\n\n\nlast\n")
        writeRuntime("port/cpp/Port.cpp", "port")

        val result = runtime.update(cacheDir, newRevision, repository.pathString)

        assertEquals([], result.conflicts)
        assertEquals("first changed in SDK\n\n\n\n\nlast changed in Kotlin\n", readRuntime("main/cpp/Console.cpp"))
        assertEquals("new types", readRuntime("main/cpp/Types.h"))
        assertEquals("new", readRuntime("main/cpp/New.cpp"))
        assertEquals("port", readRuntime("port/cpp/Port.cpp"))
        assertFalse((runtimeDir / "main/cpp/Old.cpp").exists(), "The file was deleted in Kotlin and wasn't changed in the SDK")
        assertEquals(newRevision, readRuntime("kotlin-revision.txt").trim())
    }

    @Test
    fun `conflicting changes are reported`() = runTest {
        runtime.update(cacheDir, oldRevision, repository.pathString)
        writeRuntime("main/cpp/Console.cpp", "first\n\n\n\n\nlast changed in SDK\n")
        writeRuntime("main/cpp/Old.cpp", "changed in SDK")

        val result = runtime.update(cacheDir, newRevision, repository.pathString)

        assertEquals(["main/cpp/Console.cpp", "main/cpp/Old.cpp"], result.conflicts)
        val merged = readRuntime("main/cpp/Console.cpp")
        assertContains(merged, "<<<<<<<")
        assertContains(merged, "last changed in SDK")
        assertContains(merged, "last changed in Kotlin")
        assertEquals("changed in SDK", readRuntime("main/cpp/Old.cpp"))
    }

    @Test
    fun `update to the same revision changes nothing`() = runTest {
        runtime.update(cacheDir, oldRevision, repository.pathString)
        writeRuntime("main/cpp/Console.cpp", "patched")

        runtime.update(cacheDir, oldRevision, repository.pathString)

        assertEquals("patched", readRuntime("main/cpp/Console.cpp"))
        assertEquals("types", readRuntime("main/cpp/Types.h"))
    }

    @Test
    fun `interrupted download is continued from another repository`() = runTest {
        git(repository, "config", "uploadpack.allowFilter", "true")
        cacheDir.createDirectories()
        git(cacheDir, "init", "--quiet", "--bare")
        git(cacheDir, "config", "remote.origin.url", repository.pathString)
        git(cacheDir, "fetch", "--depth=1", "--filter=blob:none", "origin", "+$oldRevision:refs/kotlin/$oldRevision")
        val movedRepository = repository.moveTo(tempDir / "moved repository")

        runtime.update(cacheDir, oldRevision, movedRepository.pathString)

        assertEquals("types", readRuntime("main/cpp/Types.h"))
    }

    private suspend fun checkout(revision: String): Path {
        val checkoutDir = tempDir / "cache" / revision
        provideKotlinSources(repository.pathString, revision, checkoutDir)
        return checkoutDir
    }

    private suspend fun Path.status(): String = git(this, "status", "--porcelain", "--untracked-files=all").trimEnd()

    private fun writeKotlinRuntime(path: String, text: String) {
        val _ = (repository / "kotlin-native/runtime/src").addFile(path, text)
    }

    private fun writeRuntime(path: String, text: String) {
        val _ = runtimeDir.addFile(path, text)
    }

    private fun readRuntime(path: String): String = (runtimeDir / path).readText()
}
