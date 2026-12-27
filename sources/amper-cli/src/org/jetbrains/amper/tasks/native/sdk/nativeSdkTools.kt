/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.cli.commands.tools.NATIVE_SDK_PORT_TOOL_NAME
import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.compilation.KotlinNativeCompiler
import org.jetbrains.amper.core.AmperUserCacheRoot
import org.jetbrains.amper.events.sink.OperationEventSink
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.kotlin.native.sdk.BuiltInTargets
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkServices
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkSources
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("org.jetbrains.amper.tasks.native.sdk.NativeSdkTools")

/**
 * Describes the given [target], which is supported by the [compiler] itself, in the format of `target.json`, so that the
 * author of an SDK can start from it.
 */
context(eventSink: OperationEventSink)
internal suspend fun describeBuiltInTarget(
    target: String,
    compiler: KotlinNativeCompiler,
    userCacheRoot: AmperUserCacheRoot,
): String {
    checkHostSupportsSdkBuilds()
    val outputListener = debugOutputListener(logger)
    return withReadableSdkErrors {
        withKotlinBuild(userCacheRoot, compiler, outputListener) { gradleBuild ->
            BuiltInTargets(gradleBuild).describe(target, outputListener)
        }
    }
}

/**
 * Copies the implementations of the [newServices] of the Kotlin/Native runtime to the given [module] of type
 * `native/sdk`, so that the author of the SDK can replace them. Updates the existing ones to the version of the
 * [compiler].
 */
internal suspend fun updateNativeSdkPort(
    module: AmperModule,
    newServices: NativeSdkServices,
    compiler: KotlinNativeCompiler,
    userCacheRoot: AmperUserCacheRoot,
) {
    val port = NativeSdkSources(module.source.moduleDir).port
    val update = withReadableSdkErrors {
        withKotlinRuntimeCache(userCacheRoot) { cacheDir ->
            port.update(cacheDir, compiler.revision.commitHash, kotlinRepositoryForSdks, newServices)
        }
    }
    if (update.conflicts.isNotEmpty()) {
        logger.warn(
            "Some services have changed in Kotlin, but your changes in ${port.portDir} contradict them. These files " +
                    "were left as is, please check if they need the same changes:\n" + update.conflicts.toBulletList()
        )
    }
    if (newServices == NativeSdkServices.Named([])) {
        logger.info(
            "To replace a service of the Kotlin/Native runtime, run `kotlin tool $NATIVE_SDK_PORT_TOOL_NAME " +
                    "<service>`. The available services are: ${update.availableServices.joinToString()}"
        )
    } else {
        logger.info("The services of the Kotlin/Native runtime are in ${port.portDir}")
    }
}

/**
 * Copies the sources of the Kotlin/Native runtime to the given [module] of type `native/sdk`, so that the author of the
 * SDK can change them. If they are already there, updates them to the version of the [compiler] and keeps the changes.
 */
internal suspend fun updateNativeSdkRuntime(
    module: AmperModule,
    compiler: KotlinNativeCompiler,
    userCacheRoot: AmperUserCacheRoot,
) {
    val runtime = NativeSdkSources(module.source.moduleDir).runtime
    val update = withReadableSdkErrors {
        withKotlinRuntimeCache(userCacheRoot) { cacheDir ->
            runtime.update(cacheDir, compiler.revision.commitHash, kotlinRepositoryForSdks)
        }
    }
    if (update.conflicts.isNotEmpty()) {
        userReadableError(
            "The runtime sources in ${runtime.runtimeDir} are updated, but some of your changes contradict the " +
                    "changes in Kotlin. Please fix these files manually:\n" + update.conflicts.toBulletList()
        )
    }
    logger.info("The sources of the Kotlin/Native runtime are in ${runtime.runtimeDir}")
}
