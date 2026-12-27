/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.jetbrains.amper.system.info.Arch
import org.jetbrains.amper.system.info.OsFamily
import org.jetbrains.amper.system.info.SystemInfo
import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class NativeSdkHostsTest {

    @Test
    fun `programs run on machines with the same architecture and kind of OS`() {
        val hosts = [OsFamily.Linux, OsFamily.FreeBSD, OsFamily.Windows, OsFamily.MacOs]
            .flatMap { family -> Arch.entries.map { TestSystemInfo(family, it) } }

        fun hostsFor(targetTriple: String) = hosts
            .filter { NativeSdkManifest(Path("test"), mapOf("konan.targetTriple" to targetTriple)).canRunProgramsOn(it) }
            .map { "${it.family} ${it.arch}" }

        assertEquals(["Linux X64", "FreeBSD X64"], hostsFor("x86_64-unknown-linux-gnu"))
        assertEquals(["Linux Arm64", "FreeBSD Arm64"], hostsFor("aarch64-unknown-linux-ohos"))
        assertEquals(["Windows X64"], hostsFor("x86_64-pc-windows-msvc"))
        assertEquals([], hostsFor("riscv64-unknown-linux-gnu"))
    }

    private class TestSystemInfo(override val family: OsFamily, override val arch: Arch) : SystemInfo
}
