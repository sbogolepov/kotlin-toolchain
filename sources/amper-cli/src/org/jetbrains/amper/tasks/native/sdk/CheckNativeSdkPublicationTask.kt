/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.engine.ExecutionPool
import org.jetbrains.amper.engine.ModuleTaskName
import org.jetbrains.amper.engine.Task
import org.jetbrains.amper.engine.TaskDependency
import org.jetbrains.amper.engine.TaskGraphExecutionContext
import org.jetbrains.amper.engine.result
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.kotlinVersion
import org.jetbrains.amper.kotlin.native.sdk.readNativeSdkManifest
import org.jetbrains.amper.tasks.EmptyTaskResult
import org.jetbrains.amper.tasks.TaskResult

/**
 * Checks that a custom Kotlin/Native SDK can be published to a repository that is shared with other machines.
 *
 * These requirements are not part of [CheckNativeSdkTask], because they depend on the compiler more than on the SDK:
 * it's fine to develop an SDK with a modified compiler, and to publish it to Maven local.
 */
internal class CheckNativeSdkPublicationTask(
    override val taskName: Name,
    private val module: AmperModule,
    private val sdkDependency: TaskDependency<BuildNativeSdkTask.Result>,
) : Task<TaskResult> {

    override val executionPool: ExecutionPool
        get() = ExecutionPool.CpuIntensive

    context(executionContext: TaskGraphExecutionContext)
    override suspend fun run(): TaskResult {
        val sdk = sdkDependency.result
        val konanDistribution = sdk.compiler.konanDistribution
        val manifest = readNativeSdkManifest(sdk.sdkDir)
        if (!manifest.isRelease) {
            userReadableError(sdk.describeLocalSdk(manifest))
        }
        // The Kotlin version is a part of the published version
        val compilerVersion = konanDistribution.readCompilerVersion()
        val kotlinVersion = module.kotlinVersion.notation
        if (compilerVersion != null && compilerVersion != kotlinVersion) {
            userReadableError(
                "Cannot publish Kotlin/Native SDK '${manifest.id}': the Kotlin/Native distribution in " +
                        "${konanDistribution.homeDir} has version $compilerVersion, but `settings.kotlin.version` is $kotlinVersion"
            )
        }
        return EmptyTaskResult
    }

    class Name(module: AmperModule) : ModuleTaskName<TaskResult>(
        module = module,
        internalName = "checkNativeSdkPublication",
        operationMoniker = "checking Kotlin/Native SDK before publication",
    )
}
