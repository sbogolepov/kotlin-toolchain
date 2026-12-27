/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.engine.ExecutionPool
import org.jetbrains.amper.engine.ModuleTaskName
import org.jetbrains.amper.engine.Task
import org.jetbrains.amper.engine.TaskDependency
import org.jetbrains.amper.engine.TaskGraphExecutionContext
import org.jetbrains.amper.engine.result
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.incrementalcache.IncrementalCache
import org.jetbrains.amper.incrementalcache.executeForFiles
import org.jetbrains.amper.kotlin.native.sdk.NATIVE_SDK_ARCHIVE_EXTENSION
import org.jetbrains.amper.kotlin.native.sdk.NATIVE_SDK_DESCRIPTOR_EXTENSION
import org.jetbrains.amper.kotlin.native.sdk.packNativeSdk
import org.jetbrains.amper.kotlin.native.sdk.readNativeSdkManifest
import org.jetbrains.amper.kotlin.native.sdk.writeNativeSdkDescriptor
import org.jetbrains.amper.tasks.TaskOutputRoot
import org.jetbrains.amper.tasks.TaskResult
import java.nio.file.Path
import kotlin.io.path.div

/**
 * Packs a custom Kotlin/Native SDK to an archive that can be published.
 */
internal class PackNativeSdkTask(
    override val taskName: Name,
    private val taskOutputRoot: TaskOutputRoot,
    private val incrementalCache: IncrementalCache,
    private val sdkDependency: TaskDependency<BuildNativeSdkTask.Result>,
) : Task<PackNativeSdkTask.Result> {

    override val executionPool: ExecutionPool
        get() = ExecutionPool.IoIntensive

    context(executionContext: TaskGraphExecutionContext)
    override suspend fun run(): Result {
        val sdkDir = sdkDependency.result.sdkDir
        val manifest = readNativeSdkManifest(sdkDir)

        val [archive, descriptor] = incrementalCache.executeForFiles(
            key = taskName.id.value,
            inputValues = emptyMap(),
            inputFiles = [sdkDir],
        ) {
            val archive = taskOutputRoot.path / "${manifest.id}.$NATIVE_SDK_ARCHIVE_EXTENSION"
            val descriptor = taskOutputRoot.path / "${manifest.id}.$NATIVE_SDK_DESCRIPTOR_EXTENSION"
            packNativeSdk(sdkDir, archive)
            writeNativeSdkDescriptor(sdkDir, archive, descriptor)
            [archive, descriptor]
        }
        return Result(archive = archive, descriptor = descriptor, host = manifest.host)
    }

    class Result(
        val archive: Path,
        /**
         * A small file that allows build tools to know everything about the SDK before downloading the [archive].
         */
        val descriptor: Path,
        /**
         * The only host that can use the SDK, or null if there is no such restriction.
         */
        val host: String?,
    ) : TaskResult

    class Name(module: AmperModule) : ModuleTaskName<Result>(
        module = module,
        internalName = "packNativeSdk",
        operationMoniker = "packing Kotlin/Native SDK",
    )
}
