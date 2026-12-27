/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.compilation.KotlinNativeCompiler
import org.jetbrains.amper.concurrency.FineGrainedFileMutexGroup
import org.jetbrains.amper.concurrency.withDoubleLock
import org.jetbrains.amper.core.AmperUserCacheRoot
import org.jetbrains.amper.events.sink.OperationEventSink
import org.jetbrains.amper.events.sink.operationEventScope
import org.jetbrains.amper.kotlin.native.sdk.KotlinGradleBuild
import org.jetbrains.amper.kotlin.native.sdk.provideKotlinSources
import org.jetbrains.amper.processes.GradleDaemonShutdownHook
import org.jetbrains.amper.processes.LoggingProcessOutputListener
import org.jetbrains.amper.processes.output.ProcessOutputListener
import org.jetbrains.amper.system.info.Arch
import org.jetbrains.amper.system.info.OsFamily
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.slf4j.event.Level
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.time.Duration.Companion.seconds

/**
 * The Git repository that contains the revision that the Kotlin/Native distribution was built from.
 * It can be a URL or a path to a local repository.
 */
private const val KOTLIN_REPOSITORY_ENV = "KOTLIN_TOOLCHAIN_NATIVE_SDK_KOTLIN_REPOSITORY"

private const val DEFAULT_KOTLIN_REPOSITORY = "https://github.com/JetBrains/kotlin.git"

/**
 * The URL or the path of the Git repository to get the Kotlin sources from.
 */
internal val kotlinRepositoryForSdks: String
    get() = System.getenv(KOTLIN_REPOSITORY_ENV)?.takeIf { it.isNotBlank() } ?: DEFAULT_KOTLIN_REPOSITORY

private val kotlinSourcesMutexGroup = FineGrainedFileMutexGroup()

/**
 * Whether to keep the Gradle daemon running after the builds in the Kotlin repository.
 */
private val useGradleDaemon: Boolean
    get() = System.getenv(GradleDaemonShutdownHook.NO_DAEMON_ENV) != "1"

/**
 * Reports an error if the builds in the Kotlin repository that are necessary for SDKs don't work on this machine.
 */
internal fun checkHostSupportsSdkBuilds() {
    if (!OsFamily.current.isLinux || Arch.current != Arch.X64) {
        userReadableError("Kotlin/Native SDKs can only be built on Linux x64 at the moment")
    }
}

/**
 * How long to wait for the Kotlin sources before telling the user about it.
 */
private val silentWaitingTime = 2.seconds

private val logger = LoggerFactory.getLogger("org.jetbrains.amper.tasks.native.sdk.KotlinSourcesCheckout")

/**
 * Runs the given [block] with the build of Kotlin from the same sources as the given [compiler].
 *
 * The sources are locked during the execution of the [block], because all SDKs share the intermediate files there.
 * Another process can hold the lock for hours if it runs a big test suite, so we let the user know that we're waiting.
 */
context(eventSink: OperationEventSink)
internal suspend fun <T> withKotlinBuild(
    userCacheRoot: AmperUserCacheRoot,
    compiler: KotlinNativeCompiler,
    outputListener: ProcessOutputListener,
    block: suspend (KotlinGradleBuild) -> T,
): T {
    val kotlinCacheDir = userCacheRoot.kotlinSourcesCacheDir()
    val revision = compiler.revision.commitHash
    val kotlinSourcesDir = kotlinCacheDir / "kotlin-$revision"

    return withWaitingMessage { onLockAcquired ->
        kotlinSourcesMutexGroup.withDoubleLock(kotlinCacheDir / "kotlin-$revision.lock") {
            onLockAcquired()
            operationEventScope("preparing Kotlin sources") {
                provideKotlinSources(
                    repository = kotlinRepositoryForSdks,
                    revision = revision,
                    checkoutDir = kotlinSourcesDir,
                    outputListener = outputListener,
                )
            }
            block(
                KotlinGradleBuild(
                    kotlinSourcesDir = kotlinSourcesDir,
                    konanHome = compiler.konanDistribution.homeDir,
                    javaHome = compiler.jdk.homeDir,
                    useDaemon = useGradleDaemon,
                )
            )
        }
    }
}

/**
 * Runs the given [block] with the path to the cache for the runtime of different revisions of Kotlin.
 *
 * It's separate from the sources in [withKotlinBuild], so it's not blocked by long builds.
 */
internal suspend fun <T> withKotlinRuntimeCache(
    userCacheRoot: AmperUserCacheRoot,
    block: suspend (cacheDir: Path) -> T,
): T {
    val kotlinCacheDir = userCacheRoot.kotlinSourcesCacheDir()
    return kotlinSourcesMutexGroup.withDoubleLock(kotlinCacheDir / "runtime.lock") {
        block(kotlinCacheDir / "runtime.git")
    }
}

private fun AmperUserCacheRoot.kotlinSourcesCacheDir(): Path = (path / "kotlin-native-sdk").createDirectories()

/**
 * Runs the given [block], and prints a message if it doesn't call the function that it receives soon enough.
 */
private suspend fun <T> withWaitingMessage(block: suspend (onLockAcquired: () -> Unit) -> T): T = coroutineScope {
    val message = launch {
        delay(silentWaitingTime)
        logger.info("Waiting for another build or test run of a Kotlin/Native SDK to finish…")
    }
    block { message.cancel() }
}

/**
 * Hides the output of external tools from the console. All errors are reported if the process fails.
 */
internal fun debugOutputListener(logger: Logger): ProcessOutputListener = LoggingProcessOutputListener(
    logger = logger,
    stdoutLoggingLevel = Level.DEBUG,
    stderrLoggingLevel = Level.DEBUG,
)
