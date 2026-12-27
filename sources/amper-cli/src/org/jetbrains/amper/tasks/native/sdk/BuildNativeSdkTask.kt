/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.cli.commands.tools.NATIVE_SDK_PORT_TOOL_NAME
import org.jetbrains.amper.cli.commands.tools.NATIVE_SDK_RUNTIME_TOOL_NAME
import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.compilation.KotlinNativeCompiler
import org.jetbrains.amper.core.AmperUserCacheRoot
import org.jetbrains.amper.engine.BuildTask
import org.jetbrains.amper.engine.ExecutionPool
import org.jetbrains.amper.engine.ModuleTaskName
import org.jetbrains.amper.engine.TaskDependency
import org.jetbrains.amper.engine.TaskGraphExecutionContext
import org.jetbrains.amper.engine.result
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.Platform
import org.jetbrains.amper.incrementalcache.IncrementalCache
import org.jetbrains.amper.incrementalcache.executeForFiles
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkBuilder
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkManifest
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkSources
import org.jetbrains.amper.kotlin.native.sdk.OutdatedNativeSdkRuntimeException
import org.jetbrains.amper.tasks.TaskOutputRoot
import org.jetbrains.amper.tasks.native.ProvideKotlinNativeCompilerTask
import org.jetbrains.amper.util.BuildType
import org.slf4j.LoggerFactory
import java.nio.file.Path
import kotlin.io.path.pathString

/**
 * Builds the custom Kotlin/Native SDK described by a module of type `native/sdk`.
 */
internal class BuildNativeSdkTask(
    override val taskName: Name,
    override val module: AmperModule,
    private val userCacheRoot: AmperUserCacheRoot,
    private val taskOutputRoot: TaskOutputRoot,
    private val incrementalCache: IncrementalCache,
    private val compilerDependency: TaskDependency<ProvideKotlinNativeCompilerTask.Result>,
) : BuildTask<BuildNativeSdkTask.Result> {

    override val executionPool: ExecutionPool
        get() = ExecutionPool.CpuIntensive

    override val isTest: Boolean = false

    // The target of the SDK is not one of the platforms known to the Kotlin Toolchain
    override val platform: Platform? = null
    override val buildType: BuildType? = null

    context(executionContext: TaskGraphExecutionContext)
    override suspend fun run(): Result {
        checkHostSupportsSdkBuilds()
        val compiler = compilerDependency.result.compiler
        val sources = NativeSdkSources(module.source.moduleDir)
        if (sources.port.isOutdated(compiler.revision.commitHash)) {
            logger.warn(
                "The services in ${sources.port.portDir} were copied from another version of Kotlin. Run `kotlin tool " +
                        "$NATIVE_SDK_PORT_TOOL_NAME` to update them, your changes will be kept."
            )
        }

        val sdkDir = withReadableSdkErrors {
            try {
                buildSdkIfNeeded(sources, compiler)
            } catch (e: OutdatedNativeSdkRuntimeException) {
                userReadableError("${e.message}. Run `kotlin tool $NATIVE_SDK_RUNTIME_TOOL_NAME` to update them, " +
                        "your changes will be kept.")
            }
        }
        logger.info("Kotlin/Native SDK is built in $sdkDir")
        return Result(module, sdkDir, compiler)
    }

    context(executionContext: TaskGraphExecutionContext)
    private suspend fun buildSdkIfNeeded(
        sources: NativeSdkSources,
        compiler: KotlinNativeCompiler,
    ): Path = incrementalCache.executeForFiles(
        key = taskName.id.value,
        inputValues = mapOf(
            "konanHome" to compiler.konanDistribution.homeDir.pathString,
            "compilerRevision" to compiler.revision.toString(),
        ),
        inputFiles = buildList {
            addAll(sources.inputs)
            addAll(sources.readDescription().externalToolchainPaths)
            add(compiler.konanDistribution.compilerFingerprintFile)
        },
    ) {
        [buildSdk(sources, compiler)]
    }.single()

    context(executionContext: TaskGraphExecutionContext)
    private suspend fun buildSdk(sources: NativeSdkSources, compiler: KotlinNativeCompiler): Path {
        val outputListener = debugOutputListener(logger)
        return context(executionContext.eventSink) {
            withKotlinBuild(userCacheRoot, compiler, outputListener) { gradleBuild ->
                sources.runtime.applyTo(gradleBuild.kotlinSourcesDir, compiler.revision.commitHash)
                NativeSdkBuilder(gradleBuild).build(sources, taskOutputRoot.path, outputListener)
            }
        }
    }

    class Result(
        override val module: AmperModule,
        override val sdkDir: Path,
        /**
         * The compiler that the SDK was built for.
         */
        val compiler: KotlinNativeCompiler,
    ) : NativeSdkResult {

        /**
         * Explains why the SDK with the given [manifest] can't be shared, if it only works with the very same [compiler].
         */
        fun describeLocalSdk(manifest: NativeSdkManifest): String {
            val reason = if (compiler.revision.isClean) {
                "the changes of the runtime are not limited to C and C++ implementation files. The compiler depends " +
                        "on the headers and on the `compiler_interface` directory"
            } else {
                "the Kotlin/Native distribution in ${compiler.konanDistribution.homeDir} was built from sources with " +
                        "local changes"
            }
            return "Kotlin/Native SDK '${manifest.id}' only works with the compiler it was built with, because " +
                    "$reason. Such an SDK can only be published to Maven local."
        }
    }

    class Name(module: AmperModule) : ModuleTaskName<Result>(
        module = module,
        internalName = "buildNativeSdk",
        operationMoniker = "building Kotlin/Native SDK",
    )

    companion object {
        private val logger = LoggerFactory.getLogger(BuildNativeSdkTask::class.java)
    }
}
