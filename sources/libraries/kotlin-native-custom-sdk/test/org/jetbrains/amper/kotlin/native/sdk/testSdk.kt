/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.div
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.relativeTo
import kotlin.io.path.walk
import kotlin.io.path.writeText

/**
 * Creates a minimal valid SDK in this directory, with additional [manifestProperties].
 */
internal fun Path.createTestSdk(vararg manifestProperties: Pair<String, String>): Path {
    val sdkDir = this / "my-sdk.knsdk"
    (sdkDir / "runtime").createDirectories()
    (sdkDir / "runtime/runtime.bc").writeText("runtime")
    (sdkDir / "runtime/compiler_interface.bc").writeText("interface")
    val properties = mapOf("id" to "my-sdk", "mode" to "release") + manifestProperties
    (sdkDir / "manifest.properties").writeText(properties.entries.joinToString("\n") { "${it.key}=${it.value}" })
    return sdkDir
}

internal fun Path.addFile(relativePath: String, text: String = ""): Path {
    val file = this / relativePath
    file.createParentDirectories().writeText(text)
    return file
}

/**
 * Adds an executable shell [script] to this directory.
 */
internal fun Path.addScript(relativePath: String, script: String) {
    val file = addFile(relativePath, "#!/bin/sh\nset -e\n$script\n")
    check(file.toFile().setExecutable(true))
}

/**
 * Returns the relative paths to all files in this directory.
 */
internal fun Path.relativeFiles(): List<String> =
    walk().map { it.relativeTo(this).invariantSeparatorsPathString }.sorted().toList()
