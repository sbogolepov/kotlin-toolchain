/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KonanDistributionTest {

    @TempDir
    lateinit var konanHome: Path

    private val hash = "96d79f83193e0e61ccf386d9519bdf7d270dea4f"

    @Test
    fun `compiler revision is read from the distribution`() {
        assertEquals(KotlinRevision(hash, isClean = true), readRevision("clean=true\nrevision=$hash\n"))
        assertEquals(KotlinRevision(hash, isClean = false), readRevision("clean=false\nrevision=$hash\n"))
    }

    @Test
    fun `compiler revision can be unknown`() {
        assertNull(readRevision(null), "Released distributions don't have the file")
        assertNull(readRevision("clean=false\nrevision=unknown\n"))
        assertNull(readRevision("clean=false\n"))
    }

    @Test
    fun `compiler version is read from the distribution`() {
        val distribution = KonanDistribution(konanHome, kotlinVersion = "2.5.0")
        ((konanHome / "konan").createDirectories() / "konan.properties").writeText("compilerVersion=2.5.255-SNAPSHOT\n")

        assertEquals("2.5.255-SNAPSHOT", distribution.readCompilerVersion())
    }

    private fun readRevision(properties: String?): KotlinRevision? {
        if (properties != null) {
            ((konanHome / "konan").createDirectories() / "compiler.revision").writeText(properties)
        }
        return KonanDistribution(konanHome, kotlinVersion = "2.5.0").readCompilerRevision()
    }
}
