/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.jetbrains.amper.stdlib.hashing.sha256String
import java.nio.file.Path
import kotlin.io.path.div

private const val FORMAT_VERSION_KEY = "formatVersion"
private const val SUPPORTED_FORMAT_VERSION = "1"

internal const val ARCHIVE_CHECKSUM_KEY = "archive.sha256"

/**
 * The descriptor of a published Kotlin/Native SDK, see [writeNativeSdkDescriptor].
 */
class NativeSdkDescriptor internal constructor(
    /**
     * The manifest of the SDK in the archive.
     */
    val manifest: NativeSdkManifest,
    private val archiveChecksum: String,
) {
    /**
     * Checks that the [archive] is the one that was published with this descriptor.
     *
     * @throws NativeSdkException if the archive is different
     */
    fun checkArchive(archive: Path) {
        if (archive.sha256String() != archiveChecksum) {
            throw NativeSdkException(
                "$archive is corrupted: its SHA-256 checksum doesn't match the one in ${manifest.file}"
            )
        }
    }

    /**
     * Returns the directory of the SDK in the [unpackedArchive].
     *
     * @throws NativeSdkException if this directory doesn't contain the SDK from this descriptor
     */
    fun findSdkIn(unpackedArchive: Path): Path {
        val sdkDir = unpackedArchive / "${manifest.id}.knsdk"
        val actualManifest = readNativeSdkManifest(sdkDir)
        if (actualManifest.properties != manifest.properties) {
            throw NativeSdkException(
                "${actualManifest.file} doesn't match the description of the SDK in ${manifest.file}"
            )
        }
        return sdkDir
    }
}

/**
 * Reads the descriptor of a published SDK from the given [file].
 *
 * @throws NativeSdkException if the SDK has an unknown format
 */
fun readNativeSdkDescriptor(file: Path): NativeSdkDescriptor {
    val properties = file.readPropertiesMap()
    val manifest = NativeSdkManifest(file, properties - ARCHIVE_CHECKSUM_KEY)
    val formatVersion = manifest.required(FORMAT_VERSION_KEY)
    // The meaning of other properties can be different in other versions
    if (formatVersion != SUPPORTED_FORMAT_VERSION) {
        throw NativeSdkException(
            "Kotlin/Native SDK '${manifest.id}' has format version $formatVersion, but only version " +
                    "$SUPPORTED_FORMAT_VERSION is supported"
        )
    }
    val archiveChecksum = properties[ARCHIVE_CHECKSUM_KEY]
        ?: throw NativeSdkException("Missing property '$ARCHIVE_CHECKSUM_KEY' in $file")
    return NativeSdkDescriptor(manifest, archiveChecksum)
}
