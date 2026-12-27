/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.test.native

import org.jetbrains.amper.cli.test.CliTestBase
import org.jetbrains.amper.cli.test.utils.FakeKotlinNative
import org.jetbrains.amper.test.AmperCliResult
import java.nio.file.Path
import kotlin.io.path.absolutePathString
import kotlin.io.path.div
import kotlin.io.path.writeText

/**
 * Base class for tests that replace the Kotlin/Native compiler and the Kotlin repository with a [FakeKotlinNative].
 */
abstract class NativeSdkTestBase : CliTestBase() {

    /**
     * The local Maven repository of the current test.
     */
    protected val mavenLocal: Path
        get() = tempRoot / ".m2.test"

    /**
     * Creates a script in this [file][this] that prints the [name] before running programs.
     */
    protected fun Path.writeExecutor(name: String) {
        writeText("#!/bin/sh\necho \"$name of $(basename \"$1\")\"\nexec \"$@\"\n")
        check(toFile().setExecutable(true))
    }

    internal suspend fun runCli(
        projectDir: Path,
        kotlinNative: FakeKotlinNative,
        vararg args: String,
        expectedExitCode: Int = 0,
        assertEmptyStdErr: Boolean = expectedExitCode == 0,
    ): AmperCliResult = runCli(
        projectDir,
        *args,
        expectedExitCode = expectedExitCode,
        assertEmptyStdErr = assertEmptyStdErr,
        amperJvmArgs = ["-Dmaven.repo.local=\"${mavenLocal.absolutePathString()}\""],
        configureEnvironment = { kotlinNative.configureEnvironment(this) },
    )
}
