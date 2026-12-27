/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.jetbrains.amper.processes.output.ProcessOutputListener

/**
 * The targets that Kotlin/Native supports without any SDK, according to the given [gradleBuild] of Kotlin.
 */
class BuiltInTargets(private val gradleBuild: KotlinGradleBuild) {
    /**
     * Returns the description of the given [target] in the format of `target.json`, so that an SDK can be based on it.
     *
     * @throws NativeSdkException if there is no such target
     */
    suspend fun describe(
        target: String,
        outputListener: ProcessOutputListener = ProcessOutputListener.NOOP,
    ): String {
        val output = StdoutLines()
        gradleBuild.run(
            task = "printTargetDescription",
            properties = mapOf("customSdk.target" to target),
            outputListener = outputListener + output,
            additionalArguments = ["--quiet"],
        ).orFail { "Failed to describe Kotlin/Native target '$target'" }
        return output.findJsonObject()
            ?: throw NativeSdkException("The build of Kotlin didn't print the description of target '$target'")
    }
}

private class StdoutLines : ProcessOutputListener {
    private val lines = mutableListOf<String>()

    override fun onStdoutLine(line: String, pid: Long) {
        lines.add(line)
    }

    override fun onStderrLine(line: String, pid: Long) = Unit

    /**
     * Finds the pretty-printed JSON object among the messages of Gradle.
     */
    fun findJsonObject(): String? {
        val start = lines.indexOf("{")
        val end = lines.lastIndexOf("}")
        return if (start in 0..<end) lines.subList(start, end + 1).joinToString("\n") else null
    }
}
