/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.jetbrains.amper.stdlib.hashing.sha256String
import java.io.StringWriter
import java.nio.file.LinkOption
import java.nio.file.Path
import java.time.Instant
import java.util.*
import java.util.zip.GZIPOutputStream
import kotlin.io.path.createParentDirectories
import kotlin.io.path.fileSize
import kotlin.io.path.inputStream
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isExecutable
import kotlin.io.path.isSymbolicLink
import kotlin.io.path.name
import kotlin.io.path.outputStream
import kotlin.io.path.readSymbolicLink
import kotlin.io.path.relativeTo
import kotlin.io.path.writeText

// These extensions are a part of the publication format that is shared with other build tools
const val NATIVE_SDK_ARCHIVE_EXTENSION = "knsdk.tar.gz"
const val NATIVE_SDK_DESCRIPTOR_EXTENSION = "knsdk.properties"

// The same date as in reproducible archives created by Gradle
private val fixedModificationTime = Date.from(Instant.parse("1980-02-01T00:00:00Z"))

private const val EXECUTABLE_MODE = 0b111_101_101 // rwxr-xr-x
private const val REGULAR_MODE = 0b110_100_100 // rw-r--r--

/**
 * Packs the SDK in the given [sdkDir] to a `.tar.gz` [archive] with [sdkDir] as the only root directory.
 *
 * The contents of the archive only depend on the contents of the SDK.
 */
fun packNativeSdk(sdkDir: Path, archive: Path) {
    archive.createParentDirectories()
    TarArchiveOutputStream(GZIPOutputStream(archive.outputStream().buffered()), Charsets.UTF_8.name()).use { tar ->
        tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
        tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
        tar.setAddPaxHeadersForNonAsciiNames(true)
        ([sdkDir] + sdkDir.allEntries()).forEach { file ->
            tar.addFile(file, name = "${sdkDir.name}/${file.relativeTo(sdkDir).invariantSeparatorsPathString}")
        }
    }
}

private fun TarArchiveOutputStream.addFile(file: Path, name: String) {
    putArchiveEntry(createTarEntry(file, name.trimEnd('/')))
    if (!file.isSymbolicLink() && !file.isDirectory()) {
        file.inputStream().use { val _ = it.copyTo(this) }
    }
    closeArchiveEntry()
}

private fun createTarEntry(file: Path, name: String): TarArchiveEntry {
    val entry = when {
        file.isSymbolicLink() -> TarArchiveEntry(name, TarConstants.LF_SYMLINK).apply {
            linkName = file.readSymbolicLink().invariantSeparatorsPathString
        }
        file.isDirectory(LinkOption.NOFOLLOW_LINKS) -> TarArchiveEntry("$name/").apply { mode = EXECUTABLE_MODE }
        else -> TarArchiveEntry(name).apply {
            size = file.fileSize()
            mode = if (file.isExecutable()) EXECUTABLE_MODE else REGULAR_MODE
        }
    }
    // The current user and time are used by default
    entry.setIds(0, 0)
    entry.setNames("", "")
    entry.setModTime(fixedModificationTime)
    return entry
}

/**
 * Writes the [descriptor] of the SDK in the given [sdkDir] that is packed to the given [archive].
 *
 * The descriptor allows build tools to know everything about the SDK without downloading the whole archive.
 * It contains all properties of the manifest, and the checksum of the archive. Use [readNativeSdkDescriptor] to read it.
 */
fun writeNativeSdkDescriptor(sdkDir: Path, archive: Path, descriptor: Path) {
    val properties = readNativeSdkManifest(sdkDir).properties + (ARCHIVE_CHECKSUM_KEY to archive.sha256String())
    descriptor.createParentDirectories().writeText(properties.toPropertiesFileText())
}

/**
 * Contrary to [Properties.store], the result doesn't contain the current time, and the keys are sorted.
 */
private fun Map<String, String>.toPropertiesFileText(): String {
    val writer = StringWriter()
    Properties().also { it.putAll(this) }.store(writer, null)
    return writer.toString().lines().filter { it.isNotEmpty() && !it.startsWith("#") }.sorted().joinToString("") { "$it\n" }
}
