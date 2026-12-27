/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.pathString
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.io.path.walk
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText

internal const val RUNTIME_PATH_IN_KOTLIN = "kotlin-native/runtime/src"

/**
 * The sources that the SDK builder compiles into the runtime of the SDK.
 *
 * The Kotlin sources in the same directory belong to the standard library, which SDKs can't change.
 */
private val runtimeSourceExtensions = setOf("c", "cc", "cpp", "cxx", "h", "hpp", "inc", "mm")

/**
 * The runtime of different revisions of the Kotlin [repository].
 *
 * It doesn't need a checkout of Kotlin, which is big and can be in use by a build for a long time.
 */
internal class OriginalRuntimes(private val cacheDir: Path, private val repository: String) {

    /**
     * Returns the contents of the runtime sources of the given [revision] by their paths.
     */
    suspend fun read(revision: String): Map<String, ByteArray> {
        fetchIfMissing(revision)
        return withTempDirectory { tempDir ->
            val treeDir = (tempDir / "tree").createDirectories()
            runGit(
                cacheDir,
                "--work-tree=${treeDir.pathString}", "checkout", "--quiet", revision, "--", RUNTIME_PATH_IN_KOTLIN,
                environment = mapOf("GIT_INDEX_FILE" to (tempDir / "index").pathString),
            ).orFail { "Failed to get the runtime sources of revision $revision of Kotlin" }
            readRuntimeSources(treeDir / RUNTIME_PATH_IN_KOTLIN)
        }
    }

    private suspend fun fetchIfMissing(revision: String) {
        if (!(cacheDir / "HEAD").exists()) {
            cacheDir.createDirectories()
            runGit(cacheDir, "init", "--quiet", "--bare").orFail { "Failed to create a Git repository in $cacheDir" }
        }
        // Git downloads missing files of already fetched revisions from this remote, so it always has to be up to date
        runGit(cacheDir, "config", "remote.origin.url", repository).orFail { "Failed to configure the repository in $cacheDir" }

        // Looking for the commit itself could make Git download it with the whole history
        val ref = "refs/kotlin/$revision"
        if (runGit(cacheDir, "show-ref", "--verify", "--quiet", ref).exitCode.value == 0) return

        // The other files of the repository are not downloaded, if it supports this. It has to be a named remote for that.
        runGit(cacheDir, "fetch", "--depth=1", "--no-tags", "--filter=blob:none", "origin", "+$revision:$ref")
            .orFail { "Failed to fetch revision $revision of the Kotlin sources from $repository" }
    }
}

/**
 * Returns the contents of the runtime sources in the given [dir] by their paths relative to it.
 */
internal suspend fun readRuntimeSources(dir: Path): Map<String, ByteArray> = withContext(Dispatchers.IO) {
    dir.walk() // empty if the directory doesn't exist
        .filter { it.extension in runtimeSourceExtensions }
        .associate { it.relativeTo(dir).invariantSeparatorsPathString to it.readBytes() }
}

internal fun writeIfChanged(file: Path, content: ByteArray) {
    if (!file.exists() || !file.readBytes().contentEquals(content)) {
        file.createParentDirectories().writeBytes(content)
    }
}

internal suspend fun <T> withTempDirectory(block: suspend (Path) -> T): T {
    val tempDir = withContext(Dispatchers.IO) { createTempDirectory("native-sdk-runtime").toRealPath() }
    return try {
        block(tempDir)
    } finally {
        withContext(Dispatchers.IO) { tempDir.deleteRecursively() }
    }
}

/**
 * The file that stores the revision of Kotlin that the sources in the same directory were copied from.
 */
internal class BaseRevisionFile(dir: Path) {

    val path: Path = dir / "kotlin-revision.txt"

    suspend fun read(): String? = withContext(Dispatchers.IO) {
        if (path.exists()) path.readText().trim() else null
    }

    suspend fun write(revision: String): Unit = withContext(Dispatchers.IO) {
        path.writeText("$revision\n")
    }
}
