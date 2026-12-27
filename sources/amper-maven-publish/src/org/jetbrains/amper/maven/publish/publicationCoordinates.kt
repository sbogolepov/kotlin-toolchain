/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.maven.publish

import org.jetbrains.amper.dependency.resolution.MavenCoordinates
import org.jetbrains.amper.dependency.resolution.attributes.platformModuleSuffix
import org.jetbrains.amper.dependency.resolution.mavenCoordinatesTrimmed
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.Fragment
import org.jetbrains.amper.frontend.Platform
import org.jetbrains.amper.frontend.schema.KotlinVersion
import org.jetbrains.amper.frontend.schema.ProductType
import org.jetbrains.amper.frontend.schema.effectiveArtifactId

/**
 * Returns the Maven coordinates that should be used to publish this module's artifacts for the given platform.
 *
 * * For `jvm/lib` modules, it's the standard group id, artifact id, and version, without the `-jvm` suffix.
 * * For `kmp/lib` modules, the common platform gets the base artifact ID, and leaf platforms use a platform suffix.
 * * For `native/sdk` modules, the version also contains the Kotlin version, because an SDK only works with the version of
 *   the compiler it was built for.
 */
fun AmperModule.publicationCoordinates(platform: Platform): MavenCoordinates = when {
    platform == Platform.COMMON || !isMultiplatformPublication() -> rootPublicationCoordinates()
    platform.isLeaf -> kmpLeafPlatformPublicationCoordinates(platform)
    else -> error("Cannot generate Maven coordinates for $platform: only COMMON and leaf platforms are supported")
}

fun AmperModule.isMultiplatformPublication() = type.supportedPlatforms.size > 1

private fun AmperModule.kmpLeafPlatformPublicationCoordinates(platform: Platform): MavenCoordinates {
    val fragment = leafFragments.singleOrNull { !it.isTest && platform in it.platforms }
        ?: error("Cannot generate Maven coordinates for module '$userReadableName' with platform $platform: expected " +
                "a single leaf fragment supporting this platform, but got " +
                "${leafFragments.filter { platform in it.platforms }.map { it.name }}")

    // the leaf fragment should inherit publication settings from parents, no need to browse again
    return fragment.mavenCoordinates(artifactIdSuffix = "-${platformModuleSuffix(platform.schemaValue)}")
}

private fun AmperModule.rootPublicationCoordinates(): MavenCoordinates {
    val commonFragment = fragments.find { !it.isTest && it.fragmentDependencies.isEmpty() }
        ?: error("Cannot generate root Maven coordinates for module '$userReadableName': no root fragment")

    return commonFragment.mavenCoordinates(artifactIdSuffix = "")
}

// todo (AB): [AMPER-5245] Support publishing with classifier.
private fun Fragment.mavenCoordinates(artifactIdSuffix: String): MavenCoordinates = mavenCoordinatesTrimmed(
    groupId = settings.publishing.group
        ?: error("Missing 'group' in publishing settings of fragment '${name}' of module '${module.userReadableName}'"),
    artifactId = (settings.publishing.effectiveArtifactId(module)) + artifactIdSuffix,
    version = (settings.publishing.version
        ?: error("Missing 'version' in publishing settings of fragment '${name}' of module '${module.userReadableName}'"))
        .let { if (module.type == ProductType.NATIVE_SDK) nativeSdkPublicationVersion(it, settings.kotlin.version) else it }
)

private const val SNAPSHOT_SUFFIX = "-SNAPSHOT"

/**
 * Returns the version of the publication that contains the given [version] of a custom Kotlin/Native SDK for the given
 * [kotlinVersion].
 */
fun nativeSdkPublicationVersion(version: String, kotlinVersion: KotlinVersion): String {
    // Maven only supports this suffix at the very end
    val suffix = if (version.endsWith(SNAPSHOT_SUFFIX)) SNAPSHOT_SUFFIX else ""
    return "${version.removeSuffix(SNAPSHOT_SUFFIX)}-${kotlinVersion.notation}$suffix"
}
