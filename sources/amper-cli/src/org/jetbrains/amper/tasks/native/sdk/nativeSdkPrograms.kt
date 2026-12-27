/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.schema.NativeSdkTestsSettings
import java.nio.file.Path
import kotlin.io.path.isExecutable
import kotlin.io.path.isRegularFile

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

private fun checkExecutor(executor: Path, setting: String) {
    if (!executor.isRegularFile()) {
        userReadableError("The file from `$setting` does not exist: $executor")
    }
    if (!executor.isExecutable()) {
        userReadableError("The file from `$setting` is not executable: $executor")
    }
}
