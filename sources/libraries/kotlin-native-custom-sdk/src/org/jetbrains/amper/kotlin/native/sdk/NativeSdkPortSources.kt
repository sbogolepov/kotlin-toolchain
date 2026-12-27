/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.readBytes

private const val SERVICES_PATH = "porting/cpp"

/**
 * The implementations of the services that the Kotlin/Native runtime needs from the operating system, such as the clock
 * or the console. The SDK builder uses them instead of the default ones, which are a part of Kotlin.
 *
 * Each service is implemented in the `<service>.cpp` file in [portDir]. This directory can also contain other files,
 * which belong to the author of the SDK.
 */
class NativeSdkPortSources(val portDir: Path) {

    private val baseRevisionFile = BaseRevisionFile(portDir)

    /**
     * Returns true if the services were copied from another revision of Kotlin than the given one.
     */
    suspend fun isOutdated(revision: String): Boolean = (baseRevisionFile.read() ?: revision) != revision

    /**
     * Copies the default implementations of the [newServices] from the given [revision] of Kotlin to [portDir], unless
     * they are already there. The existing services that were copied from another revision are updated, and the changes
     * that were made by the author of the SDK are kept.
     *
     * The [repository] is anything that Git can fetch from, including a path to a local repository.
     * [cacheDir] is used to store what was fetched from there. The caller must prevent concurrent access to it.
     *
     * @throws NativeSdkException if the sources can't be fetched, or if there are no such services in Kotlin
     */
    suspend fun update(
        cacheDir: Path,
        revision: String,
        repository: String,
        newServices: NativeSdkServices,
    ): NativeSdkPortUpdate {
        val originalRuntimes = OriginalRuntimes(cacheDir, repository)
        val new = originalRuntimes.read(revision).services()
        val newServiceNames = when (newServices) {
            NativeSdkServices.All -> new.keys.toList()
            is NativeSdkServices.Named -> newServices.names
        }
        checkAvailable(newServiceNames, availableServices = new.keys, revision)

        val baseRevision = baseRevisionFile.read()
        val base = when (baseRevision) {
            null -> emptyMap()
            revision -> new
            else -> originalRuntimes.read(baseRevision).services()
        }
        val conflicts = base.keys
            .filter { serviceFile(it).exists() }
            .filterNot { updateService(it, base[it], new[it]) }

        for (service in newServiceNames) {
            if (!serviceFile(service).exists()) {
                replaceFile(serviceFile(service), new[service])
            }
        }
        // Without it, the existing files were not copied from Kotlin, so there is nothing to update them from
        if (baseRevision != null || newServiceNames.isNotEmpty()) {
            baseRevisionFile.write(revision)
        }
        return NativeSdkPortUpdate(availableServices = new.keys.toList(), conflicts = conflicts.map { "$it.cpp" })
    }

    private fun checkAvailable(services: List<String>, availableServices: Set<String>, revision: String) {
        if (availableServices.isEmpty()) {
            throw NativeSdkException(
                "Revision $revision of Kotlin doesn't let Kotlin/Native SDKs replace separate services of the runtime"
            )
        }
        val unknownServices = services - availableServices
        if (unknownServices.isNotEmpty()) {
            throw NativeSdkException(
                "The Kotlin/Native runtime doesn't have these services: ${unknownServices.joinToString { "'$it'" }}. " +
                        "The available services are: ${availableServices.joinToString()}."
            )
        }
    }

    /**
     * Returns false if both the author of the SDK and the authors of Kotlin made changes that contradict each other.
     * The file is not changed in this case, because an implementation for another system can have nothing in common with
     * the default one.
     */
    private suspend fun updateService(service: String, base: ByteArray?, new: ByteArray?): Boolean {
        val file = serviceFile(service)
        val current = withContext(Dispatchers.IO) { file.readBytes() }
        val result = mergeChanges(current, base, new)
        if (!result.hasConflicts) {
            replaceFile(file, result.content)
        }
        return !result.hasConflicts
    }

    private fun serviceFile(service: String): Path = portDir / "$service.cpp"
}

/**
 * Returns the default implementations of the services by their names from all sources of the runtime.
 */
private fun Map<String, ByteArray>.services(): Map<String, ByteArray> =
    filterKeys { it.substringBeforeLast('/') == SERVICES_PATH && it.endsWith(".cpp") && !it.endsWith("Test.cpp") }
        .mapKeys { [path, _] -> path.substringAfterLast('/').removeSuffix(".cpp") }
        .toSortedMap()

/**
 * The services of the Kotlin/Native runtime to copy to an SDK.
 */
sealed interface NativeSdkServices {
    /**
     * All services that can be replaced in the current revision of Kotlin.
     */
    data object All : NativeSdkServices

    data class Named(val names: List<String>) : NativeSdkServices
}

/**
 * The result of [NativeSdkPortSources.update].
 */
class NativeSdkPortUpdate(
    /**
     * The names of all services that can be replaced in this revision of Kotlin.
     */
    val availableServices: List<String>,
    /**
     * The files that were not updated, because the changes in them contradict the changes in Kotlin.
     */
    val conflicts: List<String>,
)
