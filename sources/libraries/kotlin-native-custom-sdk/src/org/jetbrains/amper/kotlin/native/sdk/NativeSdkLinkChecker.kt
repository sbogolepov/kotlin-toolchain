/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.amper.processes.output.ProcessOutputListener
import org.jetbrains.amper.processes.output.ProcessOutputMode
import org.jetbrains.amper.processes.runProcess
import java.nio.file.Path
import kotlin.io.path.copyToRecursively
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.div
import kotlin.io.path.name
import kotlin.io.path.pathString
import kotlin.io.path.writeText

// Exceptions rely on parts of the C++ runtime and the linker that are easy to miss in a port
private val checkedProgram = """
    fun main() {
        try {
            error("Hello from the SDK")
        } catch (e: IllegalStateException) {
            println(e.message)
        }
    }
    
""".trimIndent()

/**
 * Checks that the compiler from the Kotlin/Native distribution in [konanHome] can use custom SDKs.
 */
class NativeSdkLinkChecker(
    private val konanHome: Path,
    private val javaHome: Path,
) {
    /**
     * Links a small program and a static library with a copy of the SDK from the given [sdkDir].
     *
     * All files are created in the [workingDir], and its previous contents are deleted.
     *
     * @throws NativeSdkException if the compiler rejects the SDK or fails to link
     */
    suspend fun check(
        sdkDir: Path,
        workingDir: Path,
        outputListener: ProcessOutputListener = ProcessOutputListener.NOOP,
    ) {
        // SDKs must work from any directory, including the ones with spaces
        val sdkCopy = workingDir / "relocated sdk" / sdkDir.name
        val source = workingDir / "check.kt"
        withContext(Dispatchers.IO) {
            workingDir.deleteRecursively()
            sdkCopy.parent.createDirectories()
            val _ = sdkDir.copyToRecursively(sdkCopy, followLinks = false, overwrite = false)
            source.writeText(checkedProgram)
        }
        coroutineScope {
            launch { link("program", sdkCopy, source, outputListener) }
            launch { link("static", sdkCopy, source, outputListener) }
        }
        withContext(Dispatchers.IO) { sdkCopy.parent.deleteRecursively() }
    }

    private suspend fun link(outputKind: String, sdkDir: Path, source: Path, outputListener: ProcessOutputListener) {
        runProcess(
            workingDir = source.parent,
            command = [
                (konanHome / "bin/konanc").pathString,
                "-Xcustom-sdk=$sdkDir",
                "-produce", outputKind,
                "-o", source.resolveSibling(outputKind).pathString,
                source.pathString,
            ],
            configureEnvironment = { put("JAVA_HOME", javaHome.pathString) },
            outputMode = ProcessOutputMode.listenAndCaptureStderr(outputListener),
        ).orFail {
            val description = if (outputKind == "static") "a static library" else "a program"
            "Failed to link $description with Kotlin/Native SDK '${readNativeSdkManifest(sdkDir).id}'"
        }
    }
}
