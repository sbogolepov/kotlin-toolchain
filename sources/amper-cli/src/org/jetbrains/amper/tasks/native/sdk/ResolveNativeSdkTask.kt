/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.core.AmperUserCacheRoot
import org.jetbrains.amper.core.extract.extractFileToCacheLocation
import org.jetbrains.amper.dependency.resolution.MavenCoordinates
import org.jetbrains.amper.dependency.resolution.ResolutionPlatform
import org.jetbrains.amper.dependency.resolution.ResolutionScope
import org.jetbrains.amper.engine.ExecutionPool
import org.jetbrains.amper.engine.ModuleTaskName
import org.jetbrains.amper.engine.Task
import org.jetbrains.amper.engine.TaskGraphExecutionContext
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.dr.resolver.MavenResolver
import org.jetbrains.amper.frontend.dr.resolver.ModuleDependencies.Companion.toRepository
import org.jetbrains.amper.frontend.dr.resolver.toIncrementalCacheResult
import org.jetbrains.amper.frontend.kotlinVersion
import org.jetbrains.amper.frontend.schema.UnscopedExternalMavenDependency
import org.jetbrains.amper.incrementalcache.IncrementalCache
import org.jetbrains.amper.incrementalcache.executeForFiles
import org.jetbrains.amper.kotlin.native.konanHostPlatform
import org.jetbrains.amper.kotlin.native.sdk.NATIVE_SDK_ARCHIVE_EXTENSION
import org.jetbrains.amper.kotlin.native.sdk.NATIVE_SDK_DESCRIPTOR_EXTENSION
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkException
import org.jetbrains.amper.kotlin.native.sdk.readNativeSdkDescriptor
import org.jetbrains.amper.maven.publish.nativeSdkPublicationVersion
import org.jetbrains.amper.problems.reporting.CollectingProblemReporter
import org.jetbrains.amper.problems.reporting.Level
import java.nio.file.Path

/**
 * Downloads the custom Kotlin/Native SDK that the [module] is built with from a Maven repository, and unpacks it.
 */
internal class ResolveNativeSdkTask(
    private val module: AmperModule,
    private val sdk: UnscopedExternalMavenDependency,
    private val userCacheRoot: AmperUserCacheRoot,
    private val incrementalCache: IncrementalCache,
) : Task<ResolveNativeSdkTask.Result> {

    override val taskName: Name = Name(module)

    override val executionPool: ExecutionPool
        get() = ExecutionPool.IoIntensive

    private val repositories = module.mavenResolveRepositories.map { it.toRepository() }.distinct()

    context(executionContext: TaskGraphExecutionContext)
    override suspend fun run(): Result = try {
        Result(downloadSdk())
    } catch (e: NativeSdkException) {
        userReadableError("Can't use Kotlin/Native SDK '${sdk.groupId}:${sdk.artifactId}:${sdk.version}': ${e.message}")
    }

    private suspend fun downloadSdk(): Path {
        val coordinates = MavenCoordinates(
            groupId = sdk.groupId,
            artifactId = sdk.artifactId,
            version = nativeSdkPublicationVersion(checkNotNull(sdk.version), module.kotlinVersion),
        )
        val [descriptorFile, host] = downloadDescriptor(coordinates)
        val descriptor = readNativeSdkDescriptor(descriptorFile)
        val archive = when (val download = download(coordinates, NATIVE_SDK_ARCHIVE_EXTENSION, host)) {
            is Download.Success -> download.file
            is Download.Failure -> reportMissingSdk(coordinates, download)
        }
        return incrementalCache.executeForFiles(
            key = taskName.id.value,
            inputValues = emptyMap(),
            inputFiles = [descriptorFile, archive],
        ) {
            descriptor.checkArchive(archive)
            [descriptor.findSdkIn(extractFileToCacheLocation(archive, userCacheRoot))]
        }.single()
    }

    /**
     * Returns the downloaded descriptor, and the host that the SDK is limited to, if any.
     */
    private suspend fun downloadDescriptor(coordinates: MavenCoordinates): Pair<Path, String?> {
        val universal = download(coordinates, NATIVE_SDK_DESCRIPTOR_EXTENSION, host = null)
        if (universal is Download.Success) return universal.file to null

        val host = konanHostPlatform()?.nameForCompiler
        if (host != null) {
            val hostSpecific = download(coordinates, NATIVE_SDK_DESCRIPTOR_EXTENSION, host)
            if (hostSpecific is Download.Success) return hostSpecific.file to host
        }
        reportMissingSdk(coordinates, universal as Download.Failure)
    }

    private suspend fun download(coordinates: MavenCoordinates, extension: String, host: String?): Download {
        val problemReporter = CollectingProblemReporter()
        val files = context(problemReporter) {
            MavenResolver(userCacheRoot, incrementalCache).resolve(
                coordinates = [coordinates.copy(classifier = host, packagingType = extension)],
                repositories = repositories,
                scope = ResolutionScope.RUNTIME,
                platform = ResolutionPlatform.JVM,
                resolveSourceMoniker = "Kotlin/Native SDK",
                transitive = false,
            )
        }.toIncrementalCacheResult().outputFiles
        val errors = problemReporter.problems.filter { it.level.atLeastAsSevereAs(Level.Error) }.map { it.message }
        return if (errors.isEmpty() && files.isNotEmpty()) Download.Success(files.single()) else Download.Failure(errors)
    }

    private fun reportMissingSdk(coordinates: MavenCoordinates, failure: Download.Failure): Nothing {
        userReadableError(
            "Kotlin/Native SDK '${sdk.groupId}:${sdk.artifactId}:${sdk.version}' is not available for Kotlin " +
                    "${module.kotlinVersion.notation} ($coordinates)." + failure.errors.joinToString("") { "\n$it" }
        )
    }

    private sealed interface Download {
        class Success(val file: Path) : Download
        class Failure(val errors: List<String>) : Download
    }

    class Result(override val sdkDir: Path) : NativeSdkResult {
        override val module: AmperModule? get() = null
    }

    class Name(module: AmperModule) : ModuleTaskName<Result>(
        module = module,
        internalName = "resolveNativeSdk",
        operationMoniker = "downloading Kotlin/Native SDK",
    )
}
