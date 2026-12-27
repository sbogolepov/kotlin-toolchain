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
        val checkTaskName = CheckNativeSdkTask.Name(module)
        tasks.registerTask {
            CheckNativeSdkTask(
                taskName = checkTaskName,
                module = module,
                taskOutputRoot = context.getTaskOutputPath(checkTaskName),
                incrementalCache = context.incrementalCache,
                sdkDependency = dependOn(taskName),
            )
        }
        tasks.registerTask {
            TestNativeSdkTask(
                taskName = TestNativeSdkTask.Name(module),
                module = module,
                runSettings = runSettings,
                userCacheRoot = context.userCacheRoot,
                buildOutputRoot = context.buildOutputRoot,
                sdkDependency = dependOn(taskName),
            )
        }
        val packTaskName = PackNativeSdkTask.Name(module)
        tasks.registerTask {
            PackNativeSdkTask(
                taskName = packTaskName,
                taskOutputRoot = context.getTaskOutputPath(packTaskName),
                incrementalCache = context.incrementalCache,
                sdkDependency = dependOn(taskName),
            )
        }
        tasks.registerTask {
            val _ = dependOn(checkTaskName)
            CheckNativeSdkPublicationTask(
                taskName = CheckNativeSdkPublicationTask.Name(module),
                module = module,
                sdkDependency = dependOn(taskName),
            )
        }
    }
}
