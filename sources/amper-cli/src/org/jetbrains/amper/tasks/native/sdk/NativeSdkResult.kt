/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.tasks.TaskResult
import java.nio.file.Path

/**
 * A custom Kotlin/Native SDK that other modules can be built with.
 */
internal interface NativeSdkResult : TaskResult {
    /**
     * The directory that the compiler reads the SDK from.
     */
    val sdkDir: Path

    /**
     * The module that describes the SDK, or null if the SDK comes from a Maven repository.
     */
    val module: AmperModule?
}
