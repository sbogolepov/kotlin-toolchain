/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.div
import kotlin.io.path.readText

// Same rules as in the SDK builder. We rely on them because we use the id in paths.
private val sdkIdRegex = Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]*")

// The properties whose files are part of the fingerprint of the SDK
private val toolchainPathProperties = ["targetSysRoot", "targetToolchain", "gccToolchain", "linker"]

/**
 * The sources of a custom Kotlin/Native SDK.
 *
 * The layout of [rootDir] is defined by the SDK builder in the Kotlin repository, except for the [runtime].
 */
class NativeSdkSources(internal val rootDir: Path) {

    /**
     * The file that describes the target of the SDK.
     */
    internal val descriptionFile: Path
        get() = rootDir / "target.json"

    /**
     * The changes of the Kotlin/Native runtime. They are optional.
     */
    val runtime: NativeSdkRuntimeSources
        get() = NativeSdkRuntimeSources(rootDir / "runtime")

    /**
     * The replacements for separate services of the Kotlin/Native runtime. They are optional.
     */
    val port: NativeSdkPortSources
        get() = NativeSdkPortSources(rootDir / "port")

    /**
     * All files and directories that contribute to the SDK. Some of them may not exist.
     */
    val inputs: List<Path>
        get() = [descriptionFile] + ["files", "defs", "providers", "extensions", "port", "runtime"].map { rootDir / it }

    /**
     * Reads the parts of the [descriptionFile] that are necessary to run the SDK builder.
     * The rest is validated by the builder itself.
     *
     * @throws NativeSdkException if the file is missing or malformed
     */
    fun readDescription(): NativeSdkDescription {
        val json = readDescriptionJson()
        val id = json.stringOrNull("id")
            ?: throw NativeSdkException("Missing the 'id' of the Kotlin/Native SDK in $descriptionFile. It must be a string.")
        if (!sdkIdRegex.matches(id)) {
            throw NativeSdkException(
                "Invalid 'id' of the Kotlin/Native SDK in $descriptionFile: '$id'. It must start with an ASCII letter " +
                        "or digit, and contain only ASCII letters, digits, dots, underscores, and hyphens."
            )
        }
        return NativeSdkDescription(
            id = id,
            externalToolchainPaths = toolchainPathProperties
                .mapNotNull { json.stringOrNull(it) }
                .map { Path(it) }
                .filter { it.isAbsolute },
        )
    }

    private fun readDescriptionJson(): JsonObject {
        val text = try {
            descriptionFile.readText()
        } catch (e: NoSuchFileException) {
            throw NativeSdkException("Missing the description of the Kotlin/Native SDK: $descriptionFile", e)
        }
        val json = try {
            Json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            // The other lines are advice for the developers who use the parser
            val reason = e.message?.lineSequence()?.first()
            throw NativeSdkException("$descriptionFile is not a valid JSON object: $reason", e)
        }
        return json as? JsonObject ?: throw NativeSdkException("$descriptionFile is not a valid JSON object")
    }
}

private fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

class NativeSdkDescription(
    /**
     * The identifier of the SDK, which is also the name of the directory that contains it.
     */
    val id: String,
    /**
     * The absolute paths to the parts of the toolchain that are not packaged in the SDK.
     */
    val externalToolchainPaths: List<Path>,
)
