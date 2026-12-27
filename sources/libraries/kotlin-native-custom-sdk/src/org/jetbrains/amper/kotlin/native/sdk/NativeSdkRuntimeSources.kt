/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.isDirectory

/**
 * The sources of the Kotlin/Native runtime that belong to an SDK, so its author can change them.
 *
 * The layout of [runtimeDir] is the same as in the Kotlin repository. The files that are missing in [runtimeDir] are
 * taken from there.
 */
class NativeSdkRuntimeSources(val runtimeDir: Path) {

    private val baseRevisionFile = BaseRevisionFile(runtimeDir)

    /**
     * Replaces the runtime in [kotlinSourcesDir], which is a checkout of the given [revision], with these sources.
     *
     * The changes that were made there by the previous calls are reverted, even if [runtimeDir] doesn't exist.
     *
     * The caller must prevent concurrent access to [kotlinSourcesDir].
     *
     * @throws OutdatedNativeSdkRuntimeException if these sources are based on another revision
     */
    suspend fun applyTo(kotlinSourcesDir: Path, revision: String) {
        val sources = readRuntimeSources(runtimeDir)
        if (sources.isNotEmpty()) {
            checkBaseRevision(revision)
        }
        revertChanges(kotlinSourcesDir)
        withContext(Dispatchers.IO) {
            val targetDir = kotlinSourcesDir / RUNTIME_PATH_IN_KOTLIN
            for ([path, content] in sources) {
                writeIfChanged(targetDir / path, content)
            }
        }
    }

    private suspend fun checkBaseRevision(revision: String) {
        val baseRevision = baseRevisionFile.read() ?: throw NativeSdkException(
            "Missing ${baseRevisionFile.path}. It must contain the revision of Kotlin that the runtime sources were copied from."
        )
        if (baseRevision != revision) {
            throw OutdatedNativeSdkRuntimeException(
                "The runtime sources in $runtimeDir were copied from revision $baseRevision of Kotlin, but the " +
                        "Kotlin/Native SDK is built with revision $revision"
            )
        }
    }

    private suspend fun revertChanges(kotlinSourcesDir: Path) {
        // The runtime is missing only if the revision doesn't support custom SDKs, and the SDK builder reports it
        if (!(kotlinSourcesDir / RUNTIME_PATH_IN_KOTLIN).isDirectory()) return

        runGit(kotlinSourcesDir, "checkout", "--quiet", "HEAD", "--", RUNTIME_PATH_IN_KOTLIN)
            .orFail { "Failed to restore the original runtime in $kotlinSourcesDir" }
        runGit(kotlinSourcesDir, "clean", "-d", "--force", "--quiet", "--", RUNTIME_PATH_IN_KOTLIN)
            .orFail { "Failed to restore the original runtime in $kotlinSourcesDir" }
    }

    /**
     * Copies the runtime of the given [revision] of Kotlin to [runtimeDir]. If there are already sources from another
     * revision, replaces them and keeps the changes that were made by the author of the SDK.
     *
     * The [repository] is anything that Git can fetch from, including a path to a local repository.
     * [cacheDir] is used to store what was fetched from there. The caller must prevent concurrent access to it.
     *
     * @throws NativeSdkException if the sources can't be fetched, or if it's unknown where the existing ones come from
     */
    suspend fun update(cacheDir: Path, revision: String, repository: String): NativeSdkRuntimeUpdate {
        val current = readRuntimeSources(runtimeDir)
        val baseRevision = baseRevisionFile.read()
        if (current.isNotEmpty() && baseRevision == null) {
            throw NativeSdkException(
                "Cannot update the runtime sources in $runtimeDir, because ${baseRevisionFile.path} is missing. " +
                        "It must contain the revision of Kotlin that they were copied from."
            )
        }
        if (baseRevision == revision) {
            return NativeSdkRuntimeUpdate(conflicts = [])
        }
        val originalRuntimes = OriginalRuntimes(cacheDir, repository)
        val base = baseRevision?.let { originalRuntimes.read(it) } ?: emptyMap()
        val conflicts = merge(current, base, new = originalRuntimes.read(revision))
        baseRevisionFile.write(revision)
        return NativeSdkRuntimeUpdate(conflicts)
    }

    /**
     * Updates the [current] sources, and returns the paths to the files that have to be fixed manually.
     */
    private suspend fun merge(
        current: Map<String, ByteArray>,
        base: Map<String, ByteArray>,
        new: Map<String, ByteArray>,
    ): List<String> = (base.keys + new.keys).sorted().filterNot { path ->
        mergeFile(path, current[path], base[path], new[path])
    }

    /**
     * Returns false if both the author of the SDK and the authors of Kotlin made changes that contradict each other.
     */
    private suspend fun mergeFile(
        path: String,
        current: ByteArray?,
        base: ByteArray?,
        new: ByteArray?,
    ): Boolean {
        val result = mergeChanges(current, base, new)
        replaceFile(runtimeDir / path, result.content)
        return !result.hasConflicts
    }
}

/**
 * Thrown when the runtime of an SDK is based on another revision of Kotlin than the one used to build the SDK.
 */
class OutdatedNativeSdkRuntimeException(message: String) : NativeSdkException(message)

/**
 * The result of [NativeSdkRuntimeSources.update].
 */
class NativeSdkRuntimeUpdate(
    /**
     * The files with changes that couldn't be merged automatically. The paths are relative to the runtime directory.
     */
    val conflicts: List<String>,
)
