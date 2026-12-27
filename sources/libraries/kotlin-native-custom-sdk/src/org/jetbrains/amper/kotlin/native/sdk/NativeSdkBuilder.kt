/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.amper.processes.output.ProcessOutputListener
import org.jetbrains.amper.stdlib.io.path.clean
import java.nio.file.Path
import kotlin.io.path.absolute
import kotlin.io.path.div
import kotlin.io.path.isDirectory

/**
 * Builds custom Kotlin/Native SDKs with the given [gradleBuild] of Kotlin.
 */
class NativeSdkBuilder(private val gradleBuild: KotlinGradleBuild) {
    /**
     * Builds an SDK from the given [sources], and places it in a subdirectory of [outputDir] named after the SDK.
     * The previous contents of [outputDir] are deleted.
     *
     * @return the directory of the SDK
     * @throws NativeSdkException if the build fails
     */
    suspend fun build(
        sources: NativeSdkSources,
        outputDir: Path,
        outputListener: ProcessOutputListener = ProcessOutputListener.NOOP,
    ): Path {
        val sdkId = sources.readDescription().id
        withContext(Dispatchers.IO) { outputDir.clean() }
        val sdkDir = outputDir.absolute() / "$sdkId.knsdk"
        assembleSdk(sources, sdkId, sdkDir, outputListener)
        if (!sdkDir.isDirectory()) {
            // Gradle silently ignores unknown properties
            throw NativeSdkException(
                "The sources of Kotlin in ${gradleBuild.kotlinSourcesDir} don't support building SDKs to a given directory. " +
                        "Please use a newer version of Kotlin."
            )
        }
        return sdkDir
    }

    private suspend fun assembleSdk(
        sources: NativeSdkSources,
        sdkId: String,
        sdkDir: Path,
        outputListener: ProcessOutputListener,
    ) {
        gradleBuild.run(
            task = "assembleCustomSdk",
            properties = mapOf(
                "customSdk.description" to "${sources.descriptionFile.toAbsolutePath()}",
                "customSdk.output" to "$sdkDir",
            ),
            outputListener = outputListener,
        ).orFail { "Failed to build Kotlin/Native SDK '$sdkId'" }
    }
}
