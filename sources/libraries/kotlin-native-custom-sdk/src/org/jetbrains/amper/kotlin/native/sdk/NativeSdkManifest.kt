/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.jetbrains.amper.stdlib.properties.readProperties
import org.jetbrains.amper.system.info.Arch
import org.jetbrains.amper.system.info.OsFamily
import org.jetbrains.amper.system.info.SystemInfo
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.util.*
import kotlin.io.path.div

/**
 * The manifest of a built Kotlin/Native SDK.
 */
class NativeSdkManifest internal constructor(
    internal val file: Path,
    internal val properties: Map<String, String>,
) {
    /**
     * The identifier of the SDK.
     */
    val id: String
        get() = required("id")

    /**
     * Whether the SDK can be used with any distribution of the Kotlin/Native compiler built from the same revision.
     * Otherwise, it only works with the very same distribution it was built with.
     */
    val isRelease: Boolean
        get() = required("mode") == "release"

    /**
     * The version of the ABI for libraries. A library works with all SDKs that have the same [id] and ABI version.
     */
    val abiVersion: String
        get() = required("abiVersion")

    /**
     * The LLVM triple of the target, like `aarch64-unknown-linux-gnu`.
     */
    val targetTriple: String
        get() = required("konan.targetTriple")

    /**
     * The only host that can use the SDK (in the Kotlin/Native format, like `linux_x64`), or null if there is no
     * such restriction.
     */
    val host: String?
        get() = properties["host"]

    /**
     * Whether programs built with this SDK can probably run on the given [system] without an emulator.
     */
    fun canRunProgramsOn(system: SystemInfo): Boolean {
        val architecture = when (system.arch) {
            Arch.X64 -> "x86_64"
            Arch.Arm64 -> "aarch64"
        }
        if (targetTriple.substringBefore('-') != architecture) return false

        val isWindowsTarget = "-windows" in targetTriple
        return when (system.family) {
            OsFamily.Windows -> isWindowsTarget
            OsFamily.MacOs -> false // custom SDKs don't support the format of macOS programs
            else -> !isWindowsTarget
        }
    }

    /**
     * Whether this SDK accepts the libraries compiled with the [published] SDK, although the C headers or platform
     * libraries that they could use are different.
     */
    fun changesInterfacesOf(published: NativeSdkManifest): Boolean =
        id == published.id && abiVersion == published.abiVersion && interfaceFingerprint != published.interfaceFingerprint

    private val interfaceFingerprint: String
        get() = required("interfaceFingerprint")

    internal fun required(key: String): String =
        properties[key] ?: throw NativeSdkException("Missing property '$key' in $file")
}

/**
 * Reads the manifest of the SDK in the given [sdkDir].
 *
 * @throws NativeSdkException if the manifest is missing
 */
fun readNativeSdkManifest(sdkDir: Path): NativeSdkManifest {
    val file = sdkDir / "manifest.properties"
    val properties = try {
        file.readPropertiesMap()
    } catch (e: NoSuchFileException) {
        throw NativeSdkException("Missing the manifest of the Kotlin/Native SDK: $file", e)
    }
    return NativeSdkManifest(file, properties)
}

internal fun Path.readPropertiesMap(): Map<String, String> {
    val properties = readProperties()
    return properties.stringPropertyNames().associateWith { properties.getProperty(it) }
}
