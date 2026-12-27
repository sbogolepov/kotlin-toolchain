/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.jetbrains.amper.processes.output.ProcessOutputMode
import org.jetbrains.amper.processes.runProcess
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.test.assertEquals

internal suspend fun git(workingDir: Path, vararg args: String): String {
    val result = runProcess(
        workingDir = workingDir,
        // Independent of the Git configuration of the current user
        command = ["git", "-c", "user.name=Test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false"] + args,
        outputMode = ProcessOutputMode.capture(),
    )
    assertEquals(0, result.exitCode.value, "git ${args.joinToString(" ")} failed:\n${result.stderr}")
    return result.stdout.trim()
}

/**
 * Creates a Git repository in this directory with a commit of its current contents.
 *
 * @return the hash of the commit
 */
internal suspend fun Path.commitAll(message: String): String {
    createDirectories()
    git(this, "init", "--quiet")
    git(this, "add", "--all")
    git(this, "commit", "--quiet", "--message", message)
    return git(this, "rev-parse", "HEAD")
}
