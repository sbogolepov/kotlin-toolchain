/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli

private val xmlVersionElementRegex = Regex("<version>(.+?)</version>")

/**
 * Returns the versions of an artifact that are listed in its `maven-metadata.xml` file with the given [xml] content.
 */
internal fun parseMavenMetadataVersions(xml: String): List<String> =
    xmlVersionElementRegex.findAll(xml).map { it.groupValues[1] }.toList()
