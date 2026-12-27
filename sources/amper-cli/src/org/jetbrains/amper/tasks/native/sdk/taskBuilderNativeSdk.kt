/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.frontend.kotlinVersion
import org.jetbrains.amper.frontend.schema.ProductType
import org.jetbrains.amper.tasks.ProjectTasksBuilder
import org.jetbrains.amper.tasks.ProjectTasksBuilder.Companion.getTaskOutputPath

internal fun ProjectTasksBuilder.setupNativeSdkTasks() {
    allModules().filterModuleType { it == ProductType.NATIVE_SDK }.withEach {
        val taskName = BuildNativeSdkTask.Name(module)
        tasks.registerTask {
            BuildNativeSdkTask(
                taskName = taskName,
                module = module,
                userCacheRoot = context.userCacheRoot,
                taskOutputRoot = context.getTaskOutputPath(taskName),
                incrementalCache = context.incrementalCache,
                compilerDependency = dependOn(ProvideNativeSdkCompilerTask.Name(module.kotlinVersion)),
            )
        }
    }
}
