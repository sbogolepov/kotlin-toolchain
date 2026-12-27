/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

internal enum class FlagsKind { Clang, Linker }

// Paths that are used on the target device, and thus don't depend on the build machine.
// Note that the similar option `-rpath-link` accepts a path on the build machine.
private val devicePathOptions = setOf("dynamic-linker", "rpath", "soname", "install_name")

// `-I` is a short form of `-dynamic-linker` for linkers, but it's the path to headers for Clang
private val linkerDevicePathOptions = devicePathOptions + setOf("I", "R")

// Options that can be followed by a path without any separator
private val attachedPathRegex = Regex("-(I|L|B|F|R|T|isystem|cxx-isystem|idirafter|iquote|isysroot)(/.*)")

private class OptionValue(val option: String?, val value: String)

/**
 * Finds absolute paths to files of the build machine in the given compiler or linker [flags].
 */
internal fun findAbsolutePaths(flags: String, kind: FlagsKind): List<String> {
    // the comma separates the options in `-Wl,-rpath,/usr/lib`
    val arguments = flags.split(' ', '\t', '\n', ',').filter { it.isNotEmpty() }
    val deviceOptions = if (kind == FlagsKind.Linker) linkerDevicePathOptions else devicePathOptions
    return ([""] + arguments)
        .zipWithNext { previous, current -> parseOptionValue(previous, current) }
        .filterNotNull()
        .filter { it.value.startsWith("/") && it.option !in deviceOptions }
        .map { it.value }
}

private fun parseOptionValue(previousArgument: String, argument: String): OptionValue? {
    if (!argument.startsWith("-")) {
        val option = previousArgument.takeIf { it.startsWith("-") && '=' !in it }?.trimStart('-')
        return OptionValue(option, argument)
    }
    val attachedPath = attachedPathRegex.matchEntire(argument)
    if (attachedPath != null) {
        val [option, path] = attachedPath.destructured
        return OptionValue(option, path)
    }
    // The path after `-L=` is relative to the sysroot
    if ('=' !in argument || argument.startsWith("-L=")) {
        return null
    }
    return OptionValue(argument.substringBefore('=').trimStart('-'), argument.substringAfter('='))
}
