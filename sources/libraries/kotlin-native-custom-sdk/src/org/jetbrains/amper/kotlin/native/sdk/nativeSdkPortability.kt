/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import java.nio.file.Path
import kotlin.io.path.PathWalkOption
import kotlin.io.path.div
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.isSymbolicLink
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.pathString
import kotlin.io.path.readSymbolicLink
import kotlin.io.path.relativeTo
import kotlin.io.path.walk

// The compiler refuses to load SDKs without these modules
private val requiredRuntimeModules = ["runtime/compiler_interface.bc", "runtime/runtime.bc"]

// The path to the dynamic linker on the target device
private const val DYNAMIC_LINKER_PROPERTY = "dynamicLinker"

/**
 * Finds the reasons why the SDK in the given [sdkDir] doesn't work on other machines.
 *
 * @return the descriptions of the problems, or an empty list if the SDK is portable
 */
fun findPortabilityProblems(sdkDir: Path): List<String> =
    findMissingRuntimeModules(sdkDir) +
            findAbsolutePathsInDescription(sdkDir) +
            findAbsolutePathsInPlatformLibraries(sdkDir) +
            findNonPortableSymbolicLinks(sdkDir)

/**
 * Finds the files and directories of the SDK in the given [sdkDir] whose names only differ in case.
 *
 * Such SDKs can't be correctly unpacked to case-insensitive file systems, which are the default on macOS and Windows.
 *
 * @return the groups of conflicting paths relative to [sdkDir]
 */
fun findCaseInsensitiveDuplicates(sdkDir: Path): List<List<String>> = sdkDir.allEntries()
    .groupBy { it.parent to it.name.lowercase() }
    .values
    .filter { it.size > 1 }
    .map { duplicates -> duplicates.map { it.relativeTo(sdkDir).invariantSeparatorsPathString } }

private fun findMissingRuntimeModules(sdkDir: Path): List<String> = requiredRuntimeModules
    .filterNot { (sdkDir / it).isRegularFile() }
    .map { "Runtime module $it is missing" }

private fun findAbsolutePathsInDescription(sdkDir: Path): List<String> = readNativeSdkManifest(sdkDir).properties
    .filterKeys { it.startsWith("konan.") }
    .map { [key, value] -> key.removePrefix("konan.") to value }
    .filterNot { [property, _] -> property == DYNAMIC_LINKER_PROPERTY }
    .sortedBy { [property, _] -> property }
    .flatMap { [property, value] ->
        val kind = if (property.startsWith("linker")) FlagsKind.Linker else FlagsKind.Clang
        findAbsolutePaths(value, kind).map { "'$property' in target.json contains the absolute path $it" }
    }

private fun findAbsolutePathsInPlatformLibraries(sdkDir: Path): List<String> {
    val librariesDir = sdkDir / "platformLibs"
    if (!librariesDir.isDirectory()) {
        return []
    }
    return librariesDir.listDirectoryEntries().sorted().flatMap { library ->
        findAbsolutePathsInLibrary(library).map {
            "The linker options of platform library '${library.name}' contain the absolute path $it"
        }
    }
}

private fun findAbsolutePathsInLibrary(library: Path): List<String> {
    val manifest = library / "default/manifest"
    if (!manifest.isRegularFile()) {
        return []
    }
    return manifest.readPropertiesMap()
        .filterKeys { it.substringBefore('.') == "linkerOpts" }
        .values
        .flatMap { findAbsolutePaths(it, FlagsKind.Linker) }
}

private fun findNonPortableSymbolicLinks(sdkDir: Path): List<String> = sdkDir.allEntries()
    .filter { it.isSymbolicLink() }
    .mapNotNull { link ->
        val target = link.readSymbolicLink()
        val linkPath = link.relativeTo(sdkDir).invariantSeparatorsPathString
        when {
            target.isAbsolute -> "Symbolic link $linkPath points to the absolute path $target"
            !link.resolveSibling(target).normalize().startsWith(sdkDir.normalize()) ->
                "Symbolic link $linkPath points outside the SDK: ${target.pathString}"
            else -> null
        }
    }

/**
 * All files, directories, and symbolic links under this directory in a stable order.
 */
internal fun Path.allEntries(): List<Path> = walk(PathWalkOption.INCLUDE_DIRECTORIES)
    .filterNot { it == this }
    .sorted()
    .toList()
