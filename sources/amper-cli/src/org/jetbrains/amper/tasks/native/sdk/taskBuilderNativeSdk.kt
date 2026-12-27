/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.engine.TaskName
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.Platform
import org.jetbrains.amper.frontend.findNativeSdkOf
import org.jetbrains.amper.frontend.kotlinVersion
import org.jetbrains.amper.frontend.nativeSdkReference
import org.jetbrains.amper.frontend.schema.ProductType
import org.jetbrains.amper.frontend.schema.UnscopedBomDependency
import org.jetbrains.amper.frontend.schema.UnscopedCatalogDependency
import org.jetbrains.amper.frontend.schema.UnscopedExternalMavenDependency
import org.jetbrains.amper.frontend.schema.UnscopedModuleDependency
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
    allModules().withEach {
        val sdk = module.nativeSdkReference as? UnscopedExternalMavenDependency ?: return@withEach
        tasks.registerTask {
            ResolveNativeSdkTask(
                module = module,
                sdk = sdk,
                userCacheRoot = context.userCacheRoot,
                incrementalCache = context.incrementalCache,
            )
        }
    }
}

/**
 * The name of the task that provides the custom Kotlin/Native SDK to build the given [module] for the given [platform],
 * or null if they don't need a specific SDK.
 */
internal fun ProjectTasksBuilder.nativeSdkTaskName(
    module: AmperModule,
    platform: Platform,
): TaskName<NativeSdkResult>? {
    if (platform != Platform.CUSTOM_SDK) return null
    return when (val reference = module.nativeSdkReference) {
        null -> null
        is UnscopedModuleDependency -> BuildNativeSdkTask.Name(
            checkNotNull(model.findNativeSdkOf(module)) { "No module in ${reference.path}" }
        )
        is UnscopedExternalMavenDependency -> ResolveNativeSdkTask.Name(module)
        is UnscopedBomDependency, is UnscopedCatalogDependency -> error("Unexpected Kotlin/Native SDK: $reference")
    }
}
