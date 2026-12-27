/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.div
import kotlin.test.Test
import kotlin.test.assertEquals

@DisabledOnOs(OS.WINDOWS, OS.MAC, disabledReason = "Needs a case-sensitive file system and symbolic links")
class NativeSdkPortabilityTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `portable SDK has no problems`() {
        val sdkDir = tempDir.createTestSdk(
            "konan.targetTriple" to "x86_64-custom-linux-gnu",
            "konan.targetSysRoot" to "@SDK@/files/sysroot",
            // it's a part of the Kotlin/Native distribution
            "konan.gccToolchain" to "${'$'}gccToolchain.linux_x64/x86_64-unknown-linux-gnu",
            "konan.linkerKonanFlags" to "-L@SDK@/files/lib -lc",
            // it's a path on the target device
            "konan.dynamicLinker" to "/lib64/ld-linux-x86-64.so.2",
        )
        sdkDir.addFile("files/lib/libz.so.1")
        val _ = (sdkDir / "files/lib/libz.so").createSymbolicLinkPointingTo(Path("libz.so.1"))
        sdkDir.addFile("platformLibs/device/default/manifest", "linkerOpts=-lz\n")

        assertEquals([], findPortabilityProblems(sdkDir))
    }

    @Test
    fun `absolute paths in the description`() {
        val sdkDir = tempDir.createTestSdk(
            "konan.linker" to "/opt/bin/ld.lld",
            "konan.clangFlags" to "-O2 -I/opt/include",
        )

        assertEquals(
            expected = [
                "'clangFlags' in target.json contains the absolute path /opt/include",
                "'linker' in target.json contains the absolute path /opt/bin/ld.lld",
            ],
            actual = findPortabilityProblems(sdkDir),
        )
    }

    @Test
    fun `absolute paths in platform libraries`() {
        val sdkDir = tempDir.createTestSdk()
        sdkDir.addFile("platformLibs/device/default/manifest", "linkerOpts.linux_x64=-L/opt/lib -ldevice\n")

        assertEquals(
            expected = ["The linker options of platform library 'device' contain the absolute path /opt/lib"],
            actual = findPortabilityProblems(sdkDir),
        )
    }

    @Test
    fun `symbolic links that lead outside the SDK`() {
        val sdkDir = tempDir.createTestSdk()
        val libDir = (sdkDir / "files/lib").createDirectories()
        val _ = (libDir / "absolute.so").createSymbolicLinkPointingTo(libDir / "libz.so")
        val _ = (libDir / "outside.so").createSymbolicLinkPointingTo(Path("../../../libz.so"))

        assertEquals(
            expected = [
                "Symbolic link files/lib/absolute.so points to the absolute path $libDir/libz.so",
                "Symbolic link files/lib/outside.so points outside the SDK: ../../../libz.so",
            ],
            actual = findPortabilityProblems(sdkDir),
        )
    }

    @Test
    fun `names that only differ in case`() {
        val sdkDir = tempDir.createTestSdk()
        sdkDir.addFile("files/include/xt_mark.h")
        sdkDir.addFile("files/include/xt_MARK.h")
        sdkDir.addFile("files/include/Net/a.h")
        sdkDir.addFile("files/include/net/a.h")

        assertEquals(
            expected = [
                ["files/include/Net", "files/include/net"],
                ["files/include/xt_MARK.h", "files/include/xt_mark.h"],
            ],
            actual = findCaseInsensitiveDuplicates(sdkDir),
        )
        assertEquals([], findPortabilityProblems(sdkDir))
    }

    @Test
    fun `missing runtime modules`() {
        val sdkDir = tempDir.createTestSdk()
        (sdkDir / "runtime/runtime.bc").deleteExisting()

        assertEquals(["Runtime module runtime/runtime.bc is missing"], findPortabilityProblems(sdkDir))
    }

    @Test
    fun `absolute paths are found in all kinds of flags`() {
        assertEquals(
            expected = ["/a", "/b", "/c", "/d", "/e"],
            actual = findAbsolutePaths("-I/a -isystem /b --sysroot=/c -Wl,-L,/d /e", FlagsKind.Clang),
        )
        assertEquals(
            expected = [],
            actual = findAbsolutePaths(
                "-I@SDK@/files/include -Ifiles/include -O2 --target=x86_64/custom", FlagsKind.Clang
            ),
        )
    }

    @Test
    fun `paths on the target device are allowed`() {
        val flags = "-dynamic-linker /lib/ld-musl.so.1 --dynamic-linker=/lib/ld.so -I /lib/ld.so -I/lib/ld.so " +
                "-Wl,-rpath,/usr/lib -rpath=/system/lib -R /system/lib -soname /lib/a.so -install_name /lib/a.dylib"

        assertEquals([], findAbsolutePaths(flags, FlagsKind.Linker))
        assertEquals(["/opt/lib"], findAbsolutePaths("-rpath-link /opt/lib", FlagsKind.Linker))
        assertEquals(["/opt/include"], findAbsolutePaths("-I /opt/include", FlagsKind.Clang))
    }

    @Test
    fun `paths relative to the sysroot are allowed`() {
        assertEquals([], findAbsolutePaths("-L=/usr/lib -L\$SYSROOT/usr/lib", FlagsKind.Linker))
    }
}
