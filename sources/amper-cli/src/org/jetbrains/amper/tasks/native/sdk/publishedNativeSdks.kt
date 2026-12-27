/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import org.apache.maven.artifact.versioning.ComparableVersion
import org.jetbrains.amper.cli.parseMavenMetadataVersions
import org.jetbrains.amper.core.downloader.amperHttpClient
import org.jetbrains.amper.dependency.resolution.MavenCoordinates
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.MAVEN_CENTRAL_REPOSITORY_ID
import org.jetbrains.amper.frontend.Platform
import org.jetbrains.amper.frontend.PublicationRepository
import org.jetbrains.amper.frontend.RepositoryCredentials
import org.jetbrains.amper.frontend.ResolutionRepository
import org.jetbrains.amper.frontend.aomBuilder.readCredentials
import org.jetbrains.amper.frontend.isMavenLocal
import org.jetbrains.amper.frontend.isPublishingEnabled
import org.jetbrains.amper.frontend.publishingSettings
import org.jetbrains.amper.kotlin.native.sdk.NATIVE_SDK_DESCRIPTOR_EXTENSION
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkManifest
import org.jetbrains.amper.kotlin.native.sdk.readNativeSdkDescriptor
import org.jetbrains.amper.maven.publish.publicationCoordinates
import org.jetbrains.amper.problems.reporting.CollectingProblemReporter
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.io.path.writeText

/**
 * A custom Kotlin/Native SDK in a Maven repository.
 */
internal class PublishedNativeSdk(val version: String, val manifest: NativeSdkManifest)

/**
 * Finds the latest version of the custom Kotlin/Native SDK in the repositories that this module is published to.
 * Versions that only support other hosts are skipped.
 * Snapshots and Maven local are ignored, because other people don't rely on them.
 *
 * @param host the host that the current version of the SDK is limited to, if any
 * @param downloadDir the directory for the downloaded description of the SDK
 * @throws IOException if some of the repositories are not available
 */
internal suspend fun AmperModule.findLatestPublishedNativeSdk(host: String?, downloadDir: Path): PublishedNativeSdk? {
    if (!hasPublicationCoordinates()) return null
    val coordinates = publicationCoordinates(Platform.COMMON)
    val releases = sharedPublicationRepositories()
        .flatMap { repository -> repository.releasesOf(coordinates).map { it to repository } }
        .sortedByDescending { [version, _] -> ComparableVersion(version) }

    // The latest releases may only support other hosts
    val [version, descriptor] = releases.firstNotNullOfOrNull { [version, repository] ->
        repository.downloadDescriptor(coordinates.copy(version = version), host)?.let { version to it }
    } ?: return null
    val descriptorFile = downloadDir.createDirectories() / "published.$NATIVE_SDK_DESCRIPTOR_EXTENSION"
    descriptorFile.writeText(descriptor)
    return PublishedNativeSdk(version, readNativeSdkDescriptor(descriptorFile).manifest)
}

private fun AmperModule.hasPublicationCoordinates(): Boolean =
    isPublishingEnabled() && publishingSettings.group != null && publishingSettings.version != null

private fun AmperModule.sharedPublicationRepositories(): List<ResolutionRepository> {
    val repositories = mavenPublishRepositories.filterNot { it.isMavenLocal }
        .map { ResolutionRepository(it.id, it.url, it.readCredentialsOrThrow()) }
    // The SDK is published via the Central Portal, but it's available in the usual repository
    val mavenCentral = mavenResolveRepositories
        .filter { it.id == MAVEN_CENTRAL_REPOSITORY_ID && publishingSettings.mavenCentral.enabled }
    return repositories + mavenCentral
}

private fun PublicationRepository.readCredentialsOrThrow(): RepositoryCredentials? {
    val source = credentialsSource ?: return null
    val problemReporter = CollectingProblemReporter()
    return context(problemReporter) { source.readCredentials() }
        ?: throw IOException(problemReporter.problems.joinToString("\n") { it.message })
}

private suspend fun ResolutionRepository.releasesOf(coordinates: MavenCoordinates): List<String> =
    download("${coordinates.artifactPath()}/maven-metadata.xml")
        ?.let { parseMavenMetadataVersions(it) }
        .orEmpty()
        .filterNot { it.endsWith("-SNAPSHOT") }

private suspend fun ResolutionRepository.downloadDescriptor(coordinates: MavenCoordinates, host: String?): String? =
    // The current version can be limited to a host even if the published one isn't
    [null, host].distinct().firstNotNullOfOrNull { classifier ->
        download(coordinates.copy(classifier = classifier).descriptorPath())
    }

private fun MavenCoordinates.artifactPath(): String = "${groupId.replace('.', '/')}/$artifactId"

private fun MavenCoordinates.descriptorPath(): String {
    val classifierSuffix = classifier?.let { "-$it" }.orEmpty()
    return "${artifactPath()}/$version/$artifactId-$version$classifierSuffix.$NATIVE_SDK_DESCRIPTOR_EXTENSION"
}

/**
 * Returns the text of the file with the given [path] in this repository, or null if there is no such file.
 */
private suspend fun ResolutionRepository.download(path: String): String? {
    val fileUrl = "${url.trimEnd('/')}/$path"
    val response = amperHttpClient.get(fileUrl) {
        expectSuccess = false
        retry { noRetry() }
        credentials?.let { basicAuth(it.userName, it.password) }
    }
    return when {
        response.status == HttpStatusCode.NotFound -> null
        response.status.isSuccess() -> response.bodyAsText()
        else -> throw IOException("$fileUrl is not available: ${response.status}")
    }
}
