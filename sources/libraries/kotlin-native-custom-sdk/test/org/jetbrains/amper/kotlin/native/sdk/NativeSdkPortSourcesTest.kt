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
import kotlin.io.path.pathString
import kotlin.io.path.readText
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class NativeSdkPortSourcesTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var repository: Path
    private lateinit var revisionWithoutServices: String
    private lateinit var oldRevision: String
    private lateinit var newRevision: String

    private val portDir get() = tempDir / "sdk" / "port"

    @BeforeTest
    fun createRepository() = runTest {
        repository = (tempDir / "repository").createDirectories()
        writeKotlinRuntime("main/cpp/Runtime.cpp", "runtime")
        revisionWithoutServices = repository.commitAll("Without services")

        writeKotlinRuntime("main/cpp/porting/Clock.hpp", "contract")
        writeKotlinRuntime("porting/cpp/Clock.cpp", "first\n\n\n\n\nlast\n")
        writeKotlinRuntime("porting/cpp/Console.cpp", "console")
        writeKotlinRuntime("porting/cpp/ThreadId.cpp", "thread id")
        writeKotlinRuntime("porting/cpp/PortingTest.cpp", "test")
        oldRevision = repository.commitAll("Old")

        writeKotlinRuntime("porting/cpp/Clock.cpp", "first\n\n\n\n\nlast changed in Kotlin\n")
        writeKotlinRuntime("porting/cpp/Console.cpp", "new console")
        writeKotlinRuntime("porting/cpp/Random.cpp", "random")
        (repository / "kotlin-native/runtime/src/porting/cpp/ThreadId.cpp").deleteExisting()
        newRevision = repository.commitAll("New")
    }

    @Test
    fun `only the requested services are added`() = runTest {
        val result = update(oldRevision, "Console")

        assertEquals(["Console.cpp", "kotlin-revision.txt"], portDir.relativeFiles())
        assertEquals("console", readPort("Console.cpp"))
        assertEquals(["Clock", "Console", "ThreadId"], result.availableServices)
        assertEquals([], result.conflicts)
    }

    @Test
    fun `all services can be added`() = runTest {
        writePort("Console.cpp", "my console")

        val result = update(newRevision, NativeSdkServices.All)

        assertEquals(["Clock.cpp", "Console.cpp", "Random.cpp", "kotlin-revision.txt"], portDir.relativeFiles())
        assertEquals("random", readPort("Random.cpp"))
        assertEquals("my console", readPort("Console.cpp"))
        assertEquals(["Clock", "Console", "Random"], result.availableServices)
    }

    @Test
    fun `nothing is created if there are no services to add or update`() = runTest {
        val result = update(oldRevision)

        assertFalse(portDir.exists())
        assertEquals(["Clock", "Console", "ThreadId"], result.availableServices)
    }

    @Test
    fun `unknown services are reported`() = runTest {
        val exception = assertFailsWith<NativeSdkException> { update(oldRevision, "Clock", "Consol") }

        assertContains(exception.message, "'Consol'")
        assertContains(exception.message, "Clock, Console, ThreadId")
        assertFalse(portDir.exists())
    }

    @Test
    fun `versions of Kotlin without services are reported`() = runTest {
        val exception = assertFailsWith<NativeSdkException> { update(revisionWithoutServices) }

        assertContains(exception.message, revisionWithoutServices)
    }

    @Test
    fun `existing services are not replaced`() = runTest {
        writePort("Console.cpp", "my console")

        update(oldRevision, "Console", "Clock")

        assertEquals("my console", readPort("Console.cpp"))
        assertEquals("first\n\n\n\n\nlast\n", readPort("Clock.cpp"))
    }

    @Test
    fun `update keeps the changes of the author`() = runTest {
        update(oldRevision, "Clock", "Console")
        writePort("Clock.cpp", "first changed in SDK\n\n\n\n\nlast\n")
        writePort("private/Helper.hpp", "helper")

        val result = update(newRevision)

        assertEquals([], result.conflicts)
        assertEquals(["Clock.cpp", "Console.cpp", "kotlin-revision.txt", "private/Helper.hpp"], portDir.relativeFiles())
        assertEquals("first changed in SDK\n\n\n\n\nlast changed in Kotlin\n", readPort("Clock.cpp"))
        assertEquals("new console", readPort("Console.cpp"))
        assertEquals("helper", readPort("private/Helper.hpp"))
        assertEquals(newRevision, readPort("kotlin-revision.txt").trim())
    }

    @Test
    fun `services with conflicting changes are reported and not changed`() = runTest {
        update(oldRevision, "Clock", "Console", "ThreadId")
        writePort("Console.cpp", "my console")
        writePort("ThreadId.cpp", "my thread id")

        val result = update(newRevision)

        assertEquals(["Console.cpp", "ThreadId.cpp"], result.conflicts)
        assertEquals("my console", readPort("Console.cpp"))
        assertEquals("my thread id", readPort("ThreadId.cpp"))
        assertEquals([], update(newRevision).conflicts, "The conflicts must be reported once")
    }

    @Test
    fun `services that don't come from Kotlin are not updated`() = runTest {
        writePort("Console.cpp", "my console")

        val result = update(newRevision)

        assertEquals([], result.conflicts)
        assertEquals(["Console.cpp"], portDir.relativeFiles())
    }

    private suspend fun update(revision: String, vararg newServices: String): NativeSdkPortUpdate =
        update(revision, NativeSdkServices.Named(newServices.toList()))

    private suspend fun update(revision: String, newServices: NativeSdkServices): NativeSdkPortUpdate =
        NativeSdkPortSources(portDir).update(tempDir / "cache", revision, repository.pathString, newServices)

    private fun writeKotlinRuntime(path: String, text: String) {
        val _ = (repository / "kotlin-native/runtime/src").addFile(path, text)
    }

    private fun writePort(path: String, text: String) {
        val _ = portDir.addFile(path, text)
    }

    private fun readPort(path: String): String = (portDir / path).readText()
}
