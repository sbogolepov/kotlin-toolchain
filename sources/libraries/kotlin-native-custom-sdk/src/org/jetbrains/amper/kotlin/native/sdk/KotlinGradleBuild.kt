/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.jetbrains.amper.processes.ProcessResult
import org.jetbrains.amper.processes.output.ProcessOutputListener
import org.jetbrains.amper.processes.output.ProcessOutputMode
import org.jetbrains.amper.processes.runProcess
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.pathString

/**
 * The Gradle build of the Kotlin repository in [kotlinSourcesDir].
 *
 * The Kotlin/Native distribution in [konanHome] is used as is, and must be built from the same revision of Kotlin.
 *
 * The caller must prevent concurrent builds of the same sources.
 */
class KotlinGradleBuild(
    val kotlinSourcesDir: Path,
    private val konanHome: Path,
    private val javaHome: Path,
    /**
     * Whether to keep the Gradle daemon running after the build. It makes subsequent builds faster.
     */
    private val useDaemon: Boolean,
) {
    /**
     * Runs the given [task] of the `:kotlin-native` project with the prebuilt Kotlin/Native distribution.
     */
    internal suspend fun run(
        task: String,
        properties: Map<String, String>,
        outputListener: ProcessOutputListener,
        additionalArguments: List<String> = [],
    ): ProcessResult.WithStderr = runProcess(
        workingDir = kotlinSourcesDir,
        command = buildList {
            add((kotlinSourcesDir / "gradlew").pathString)
            add("--console=plain")
            if (!useDaemon) {
                add("--no-daemon")
            }
            addAll(additionalArguments)
            add(":kotlin-native:$task")
            addAll(properties.map { [name, value] -> "-P$name=$value" })
            // The compiler and the standard library are not rebuilt when this is set
            add("-Pkonan.home=${konanHome.toAbsolutePath()}")
        },
        configureEnvironment = { put("JAVA_HOME", javaHome.pathString) },
        outputMode = ProcessOutputMode.listenAndCaptureStderr(outputListener),
    )
}
