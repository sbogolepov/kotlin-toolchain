/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.jetbrains.amper.processes.ProcessResult
import org.jetbrains.amper.processes.output.ProcessOutputListener
import org.jetbrains.amper.processes.output.ProcessOutputMode
import org.jetbrains.amper.processes.runProcess
import org.jetbrains.amper.stdlib.io.path.clean
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.writeText

/**
 * The variables that make Git work with another repository than the one in the current directory.
 * They are set, for instance, when the current process is started from a Git hook.
 */
private val gitRepositoryVariables = [
    "GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_OBJECT_DIRECTORY", "GIT_COMMON_DIR", "GIT_NAMESPACE",
]

/**
 * Makes sure that [checkoutDir] contains a shallow checkout of the given [revision] of the Kotlin [repository].
 *
 * The [repository] is anything that Git can fetch from, including a path to a local repository.
 * The [revision] must be a full commit hash.
 *
 * The caller must prevent concurrent access to [checkoutDir].
 *
 * @throws NativeSdkException if the sources can't be fetched
 */
suspend fun provideKotlinSources(
    repository: String,
    revision: String,
    checkoutDir: Path,
    outputListener: ProcessOutputListener = ProcessOutputListener.NOOP,
) {
    if (isCheckoutOf(revision, checkoutDir)) {
        return
    }
    // The previous attempt may have been interrupted at any point
    checkoutDir.clean()

    runGit(checkoutDir, "init", "--quiet").orFail { "Failed to create a Git repository in $checkoutDir" }
    runGit(checkoutDir, "fetch", "--depth=1", "--no-tags", "--progress", repository, revision, listener = outputListener)
        .orFail { "Failed to fetch revision $revision of the Kotlin sources from $repository" }

    // The file is ignored by Git in the Kotlin repository, so the checkout stays clean.
    // It has to be created first, because we consider the checkout complete as soon as HEAD is updated.
    (checkoutDir / "local.properties").writeText("kotlin.native.enabled=true\n")
    runGit(checkoutDir, "-c", "advice.detachedHead=false", "checkout", "--detach", "FETCH_HEAD", listener = outputListener)
        .orFail { "Failed to check out revision $revision of the Kotlin sources in $checkoutDir" }
}

private suspend fun isCheckoutOf(revision: String, checkoutDir: Path): Boolean {
    if (!(checkoutDir / ".git").exists()) {
        return false
    }
    // HEAD is updated after all files are written, so we don't get here with a partial checkout
    val head = runGit(checkoutDir, "rev-parse", "--verify", "--quiet", "HEAD")
    return head.exitCode.value == 0 && head.stdout.trim() == revision
}

internal suspend fun runGit(
    workingDir: Path,
    vararg args: String,
    environment: Map<String, String> = emptyMap(),
    listener: ProcessOutputListener = ProcessOutputListener.NOOP,
): ProcessResult.WithOutputs = try {
    runProcess(
        workingDir = workingDir,
        command = ["git"] + args,
        configureEnvironment = {
            keys.removeAll(gitRepositoryVariables)
            put("GIT_TERMINAL_PROMPT", "0") // fail instead of waiting for credentials
            putAll(environment)
        },
        outputMode = ProcessOutputMode.listenAndCapture(listener),
    )
} catch (e: IOException) {
    throw NativeSdkException("Cannot run Git, which is necessary to get the Kotlin sources: ${e.message}", e)
}

internal inline fun ProcessResult.WithStderr.orFail(message: () -> String) {
    if (exitCode.value != 0) {
        throw NativeSdkException("${message()} (exit code $exitCode):\n${stderr.trim()}")
    }
}
