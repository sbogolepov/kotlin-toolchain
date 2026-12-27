/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import kotlin.io.path.deleteIfExists
import kotlin.io.path.div
import kotlin.io.path.pathString
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes

/**
 * The result of [mergeChanges].
 */
internal class MergeResult(
    /**
     * The new content of the file, or null if the file must not exist. It has conflict markers if there are conflicts,
     * unless the file was deleted in Kotlin.
     */
    val content: ByteArray?,
    val hasConflicts: Boolean,
)

/**
 * Combines the changes that were made in a file by the author of an SDK and by the authors of Kotlin.
 *
 * All contents are null if the file doesn't exist.
 *
 * @param current the file in the SDK
 * @param base the file in the revision of Kotlin that it was copied from
 * @param new the file in the new revision of Kotlin
 */
internal suspend fun mergeChanges(current: ByteArray?, base: ByteArray?, new: ByteArray?): MergeResult {
    val isDeletedByAuthor = current == null && base != null
    return when {
        isDeletedByAuthor || current contentEquals new || base contentEquals new -> MergeResult(current, hasConflicts = false)
        current contentEquals base -> MergeResult(new, hasConflicts = false)
        current == null || new == null -> MergeResult(current, hasConflicts = true)
        else -> mergeContents(current, base ?: byteArrayOf(), new)
    }
}

private suspend fun mergeContents(current: ByteArray, base: ByteArray, new: ByteArray): MergeResult =
    withTempDirectory { tempDir ->
        val mergedFile = tempDir / "merged"
        val baseFile = tempDir / "base"
        val newFile = tempDir / "new"
        withContext(Dispatchers.IO) {
            mergedFile.writeBytes(current)
            baseFile.writeBytes(base)
            newFile.writeBytes(new)
        }
        val result = runGit(
            tempDir,
            "merge-file", "-L", "SDK", "-L", "previous Kotlin", "-L", "new Kotlin",
            mergedFile.pathString, baseFile.pathString, newFile.pathString,
        )
        // The exit code is the number of conflicts, unless there is an error
        if (result.exitCode.value !in 0..127) {
            result.orFail { "Failed to merge the changes in the sources of the runtime" }
        }
        MergeResult(
            content = withContext(Dispatchers.IO) { mergedFile.readBytes() },
            hasConflicts = result.exitCode.value != 0,
        )
    }

/**
 * Writes the [content] to the given [file], or deletes it if the [content] is null.
 */
internal suspend fun replaceFile(file: Path, content: ByteArray?) = withContext(Dispatchers.IO) {
    if (content == null) {
        val _ = file.deleteIfExists()
    } else {
        writeIfChanged(file, content)
    }
}
