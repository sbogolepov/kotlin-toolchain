/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.Platform
import org.jetbrains.amper.frontend.nativeSdkReference
import org.jetbrains.amper.frontend.schema.NativeSdkTestsSettings
import org.jetbrains.amper.kotlin.native.KonanDistribution
import org.jetbrains.amper.kotlin.native.sdk.readNativeSdkManifest
import org.jetbrains.amper.system.info.SystemInfo
import java.nio.file.Path
import kotlin.io.path.isExecutable
import kotlin.io.path.isRegularFile
import kotlin.io.path.pathString

/**
 * Whether programs and tests from this module can be linked for the given native [platform].
 *
 * A library that works with any custom Kotlin/Native SDK can only be linked as a part of an application.
 */
internal fun AmperModule.canBeLinkedFor(platform: Platform): Boolean =
    platform != Platform.CUSTOM_SDK || nativeSdkReference != null

/**
 * The files that affect the compilation for the given [platform] if it uses a custom Kotlin/Native SDK.
 */
internal fun nativeSdkInputs(platform: Platform, konanDistribution: KonanDistribution, sdkDir: Path?): List<Path> =
    if (platform == Platform.CUSTOM_SDK) {
        listOfNotNull(sdkDir, konanDistribution.compilerFingerprintFile)
    } else []

/**
 * Returns the command that runs the given [program], which is built from the [programModule] with this SDK.
 */
internal fun NativeSdkResult.commandToRun(program: Path, programModule: AmperModule, isTest: Boolean): List<String> {
    val sdkModule = module
    val executor = programModule.nativeProgramExecutor(isTest) ?: sdkModule?.nativeSdkExecutor()
    if (executor != null) return [executor.pathString, program.pathString]

    val manifest = readNativeSdkManifest(sdkDir)
    if (!manifest.canRunProgramsOn(SystemInfo.CurrentHost)) {
        val setting = if (sdkModule != null) {
            "`settings.nativeSdk.tests.executor` of module '${sdkModule.userReadableName}'"
        } else {
            "`settings.native.executor` of module '${programModule.userReadableName}'"
        }
        userReadableError(
            "This machine can't run programs for '${manifest.targetTriple}'. To run them in an emulator or on a " +
                    "device, specify $setting. The program is in $program"
        )
    }
    return [program.pathString]
}

/**
 * The settings for the tests of the SDK from this module, if there are any.
 */
internal val AmperModule.nativeSdkTestSettings: NativeSdkTestsSettings?
    get() = fragments.first { !it.isTest }.settings.nativeSdk?.tests

/**
 * The file that runs programs built with the SDK from this module, or null if they are run directly.
 */
internal fun AmperModule.nativeSdkExecutor(): Path? =
    nativeSdkTestSettings?.executor?.also { checkExecutor(it, setting = "settings.nativeSdk.tests.executor") }

/**
 * The file that runs the programs or the tests of this module, which are built with a custom Kotlin/Native SDK, or null
 * if the module doesn't specify it.
 */
private fun AmperModule.nativeProgramExecutor(isTest: Boolean): Path? {
    val fragment = leafFragments.single { it.platform == Platform.CUSTOM_SDK && it.isTest == isTest }
    return fragment.settings.native?.executor?.also { checkExecutor(it, setting = "settings.native.executor") }
}

private fun checkExecutor(executor: Path, setting: String) {
    if (!executor.isRegularFile()) {
        userReadableError("The file from `$setting` does not exist: $executor")
    }
    if (!executor.isExecutable()) {
        userReadableError("The file from `$setting` is not executable: $executor")
    }
}
