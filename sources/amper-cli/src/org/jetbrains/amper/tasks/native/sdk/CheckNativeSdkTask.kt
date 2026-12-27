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
import org.jetbrains.amper.incrementalcache.IncrementalCache
import org.jetbrains.amper.incrementalcache.executeForFiles
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkException
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkLinkChecker
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkManifest
import org.jetbrains.amper.kotlin.native.sdk.findCaseInsensitiveDuplicates
import org.jetbrains.amper.kotlin.native.sdk.findPortabilityProblems
import org.jetbrains.amper.kotlin.native.sdk.readNativeSdkManifest
import org.jetbrains.amper.tasks.EmptyTaskResult
import org.jetbrains.amper.tasks.TaskOutputRoot
import org.jetbrains.amper.tasks.TaskResult
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.pathString

/**
 * SDKs contain system headers and libraries, so there can be thousands of similar problems.
 */
private const val MAX_LISTED_PROBLEMS = 20

/**
 * Checks that a custom Kotlin/Native SDK works, and that it doesn't depend on the current machine.
 */
internal class CheckNativeSdkTask(
    override val taskName: Name,
    val module: AmperModule,
    private val taskOutputRoot: TaskOutputRoot,
    private val incrementalCache: IncrementalCache,
    private val sdkDependency: TaskDependency<BuildNativeSdkTask.Result>,
) : Task<TaskResult> {

    override val executionPool: ExecutionPool
        get() = ExecutionPool.CpuIntensive

    context(executionContext: TaskGraphExecutionContext)
    override suspend fun run(): TaskResult {
        val sdk = sdkDependency.result
        val manifest = readNativeSdkManifest(sdk.sdkDir)
        checkPortability(manifest.id, sdk.sdkDir)
        if (!manifest.isRelease) {
            logger.warn(sdk.describeLocalSdk(manifest))
        }
        checkAbiVersion(manifest)
        withReadableSdkErrors { checkLinking(sdk) }
        return EmptyTaskResult
    }

    private fun checkPortability(sdkId: String, sdkDir: Path) {
        val problems = findPortabilityProblems(sdkDir)
        if (problems.isNotEmpty()) {
            userReadableError("Kotlin/Native SDK '$sdkId' doesn't work on other machines:\n" +
                    problems.toBulletList(MAX_LISTED_PROBLEMS))
        }
        val duplicates = findCaseInsensitiveDuplicates(sdkDir)
        if (duplicates.isNotEmpty()) {
            logger.warn(
                "Kotlin/Native SDK '$sdkId' can't be unpacked on macOS and Windows with default settings, " +
                        "because the names of some files only differ in case:\n" +
                        duplicates.map { it.joinToString() }.toBulletList(MAX_LISTED_PROBLEMS)
            )
        }
    }

    /**
     * Only warns about changed interfaces, because most changes are compatible, like a new function in a C header.
     */
    private suspend fun checkAbiVersion(manifest: NativeSdkManifest) {
        try {
            val published = module.findLatestPublishedNativeSdk(manifest.host, downloadDir = taskOutputRoot.path)
            if (published != null && manifest.changesInterfacesOf(published.manifest)) {
                logger.warn(
                    "The C headers or platform libraries of Kotlin/Native SDK '${manifest.id}' changed since version " +
                            "${published.version}, but the ABI version is still ${manifest.abiVersion}. If libraries " +
                            "compiled with that version don't work with this one, increase `abiVersion` in target.json."
                )
            }
        } catch (e: IOException) {
            warnAboutSkippedComparison(manifest, e)
        } catch (e: NativeSdkException) {
            warnAboutSkippedComparison(manifest, e)
        }
    }

    private fun warnAboutSkippedComparison(manifest: NativeSdkManifest, cause: Exception) {
        logger.warn(
            "Can't compare Kotlin/Native SDK '${manifest.id}' with its last published version, so make sure that its " +
                    "ABI version is correct: ${cause.message}"
        )
    }

    private suspend fun checkLinking(sdk: BuildNativeSdkTask.Result) {
        val konanDistribution = sdk.compiler.konanDistribution
        val _ = incrementalCache.executeForFiles(
            key = taskName.id.value,
            inputValues = mapOf(
                "konanHome" to konanDistribution.homeDir.pathString,
                "compilerRevision" to sdk.compiler.revision.toString(),
            ),
            inputFiles = [sdk.sdkDir, konanDistribution.compilerFingerprintFile],
        ) {
            NativeSdkLinkChecker(konanDistribution.homeDir, sdk.compiler.jdk.homeDir).check(
                sdkDir = sdk.sdkDir,
                workingDir = taskOutputRoot.path,
                outputListener = debugOutputListener(logger),
            )
            []
        }
    }

    class Name(module: AmperModule) : ModuleTaskName<TaskResult>(
        module = module,
        internalName = "checkNativeSdk",
        operationMoniker = "checking Kotlin/Native SDK",
    )

    companion object {
        private val logger = LoggerFactory.getLogger(CheckNativeSdkTask::class.java)
    }
}
