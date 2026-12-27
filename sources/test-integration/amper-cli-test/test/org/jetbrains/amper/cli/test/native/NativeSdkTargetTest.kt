/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.test.native

import org.jetbrains.amper.cli.test.utils.FakeKotlinNative
import org.jetbrains.amper.cli.test.utils.assertStderrContains
import org.jetbrains.amper.cli.test.utils.assertStdoutContains
import org.jetbrains.amper.cli.test.utils.runSlowTest
import org.jetbrains.amper.test.AmperCliResult
import org.jetbrains.amper.test.LinuxOnly
import org.junit.jupiter.api.Tag
import kotlin.test.Test

@LinuxOnly
@Tag("cli-test-group-native")
class NativeSdkTargetTest : NativeSdkTestBase() {

    @Test
    fun `built-in target is printed in the format of the SDK description`() = runSlowTest {
        val result = runTool("native-sdk", "linux_x64")

        // long lines must not be wrapped
        result.assertStdoutContains(
            """
                {
                  "targetTriple": "x86_64-unknown-linux-gnu",
                  "clangFlags": "-cc1 -emit-obj -disable-llvm-optzns -x ir -ffunction-sections -fdata-sections -femulated-tls -mrelocation-model pic -target-abi aapcs"
                }
            """.trimIndent()
        )
    }

    @Test
    fun `unknown targets are reported`() = runSlowTest {
        val result = runTool("native-sdk", "linux", expectedExitCode = 1)

        result.assertStderrContains("Unknown target: linux")
    }

    @Test
    fun `module that is not an SDK is reported`() = runSlowTest {
        val result = runTool("jvm-kotlin-test-smoke", "linux_x64", "-m", "jvm-kotlin-test-smoke", expectedExitCode = 1)

        result.assertStderrContains("The product type of module 'jvm-kotlin-test-smoke' is not `native/sdk`")
    }

    private suspend fun runTool(
        projectName: String,
        vararg args: String,
        expectedExitCode: Int = 0,
    ): AmperCliResult = runCli(
        testProject(projectName),
        FakeKotlinNative.createIn(tempRoot),
        "tool", "native-sdk-target", *args,
        expectedExitCode = expectedExitCode,
    )
}
