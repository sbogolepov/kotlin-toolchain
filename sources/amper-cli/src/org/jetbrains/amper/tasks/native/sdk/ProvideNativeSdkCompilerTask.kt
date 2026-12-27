/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.compilation.KotlinNativeCompiler
import org.jetbrains.amper.engine.ExecutionPool
import org.jetbrains.amper.engine.ProjectTaskName
import org.jetbrains.amper.engine.Task
import org.jetbrains.amper.engine.TaskDependency
import org.jetbrains.amper.engine.TaskGraphExecutionContext
import org.jetbrains.amper.engine.TaskName
import org.jetbrains.amper.engine.result
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.Platform
import org.jetbrains.amper.frontend.kotlinVersion
import org.jetbrains.amper.frontend.schema.KotlinVersion
import org.jetbrains.amper.kotlin.native.KonanDistribution
import org.jetbrains.amper.kotlin.native.KotlinRevision
import org.jetbrains.amper.tasks.ProvideKotlinCompilerRuntimeTask
import org.jetbrains.amper.tasks.native.ProvideKotlinNativeCompilerTask
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.absolute

/**
 * A Kotlin/Native distribution to use instead of the one that corresponds to the Kotlin version of the module.
 *
 * It is meant for distributions that are built locally from a branch of the Kotlin repository.
 */
private const val KONAN_HOME_ENV = "KOTLIN_TOOLCHAIN_NATIVE_SDK_KONAN_HOME"

internal fun customKonanHomeForSdks(): Path? =
    System.getenv(KONAN_HOME_ENV)?.takeIf { it.isNotBlank() }?.let { Path(it).absolute() }

/**
 * Provides the Kotlin/Native compiler for custom SDKs and for the modules that are built with them.
 *
 * Contrary to [ProvideKotlinNativeCompilerTask], it checks that the compiler supports custom SDKs.
 */
internal class ProvideNativeSdkCompilerTask(
    private val kotlinVersion: KotlinVersion,
    /**
     * The Kotlin/Native distribution to use instead of the [nativeCompilerDependency].
     */
    private val customKonanHome: Path?,
    private val nativeCompilerDependency: TaskDependency<ProvideKotlinNativeCompilerTask.Result>?,
    private val compilerRuntimeDependency: TaskDependency<ProvideKotlinCompilerRuntimeTask.Result>,
) : Task<ProvideKotlinNativeCompilerTask.Result> {

    override val taskName: Name = Name(kotlinVersion)

    override val executionPool: ExecutionPool
        get() = ExecutionPool.IoIntensive

    context(executionContext: TaskGraphExecutionContext)
    override suspend fun run(): ProvideKotlinNativeCompilerTask.Result {
        val compiler = if (customKonanHome != null) {
            KotlinNativeCompiler(
                konanDistribution = KonanDistribution(customKonanHome, kotlinVersion.notation),
                jdk = compilerRuntimeDependency.result.jdk,
            )
        } else {
            checkNotNull(nativeCompilerDependency).result.compiler
        }
        val distribution = compiler.konanDistribution
        if (distribution.readCompilerRevision() == null) {
            userReadableError(
                "The Kotlin/Native distribution in ${distribution.homeDir} does not support custom SDKs. " +
                        "Please use another Kotlin version in `settings.kotlin.version` instead of " +
                        "${kotlinVersion.notation}, or build Kotlin/Native locally and set the $KONAN_HOME_ENV " +
                        "environment variable to the path of the distribution."
            )
        }
        return ProvideKotlinNativeCompilerTask.Result(kotlinVersion, compiler)
    }

    class Name(kotlinVersion: KotlinVersion) : ProjectTaskName<ProvideKotlinNativeCompilerTask.Result>(
        internalName = "provideNativeSdkCompiler${kotlinVersion.notation}",
        operationMoniker = "provisioning Kotlin/Native compiler ${kotlinVersion.notation} for custom SDKs",
    )
}

/**
 * The name of the task that provides the compiler to build the given [module] for the given [platform].
 */
internal fun nativeCompilerTaskName(
    module: AmperModule,
    platform: Platform,
): TaskName<ProvideKotlinNativeCompilerTask.Result> = if (platform == Platform.CUSTOM_SDK) {
    ProvideNativeSdkCompilerTask.Name(module.kotlinVersion)
} else {
    ProvideKotlinNativeCompilerTask.Name(module.kotlinVersion)
}

/**
 * The revision of Kotlin that this compiler was built from. The compiler must support custom SDKs.
 */
internal val KotlinNativeCompiler.revision: KotlinRevision
    get() = checkNotNull(konanDistribution.readCompilerRevision()) {
        "The compiler in ${konanDistribution.homeDir} doesn't support custom SDKs"
    }
