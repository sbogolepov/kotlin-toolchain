/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import nl.adaptivity.xmlutil.serialization.XML
import nl.adaptivity.xmlutil.serialization.XmlSerialName
import nl.adaptivity.xmlutil.serialization.XmlValue
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.io.path.walk
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The results of the tests of a single class.
 */
data class TestClassReport(
    val className: String,
    /**
     * The group of tests that this report belongs to, or an empty string if there are no groups.
     *
     * The same class can be reported several times in different groups, for example for different compilation modes.
     */
    val group: String,
    val tests: List<TestReport>,
)

data class TestReport(
    val name: String,
    val duration: Duration,
    val outcome: TestOutcome,
)

sealed interface TestOutcome {
    data object Passed : TestOutcome
    data class Skipped(val reason: String) : TestOutcome
    data class Failed(val message: String, val stackTrace: String?) : TestOutcome
}

/**
 * Reads all JUnit XML reports from the given [reportsDir] and its subdirectories.
 *
 * The [groups][TestClassReport.group] are the paths to the subdirectories.
 */
internal fun readJUnitReports(reportsDir: Path): List<TestClassReport> = reportsDir.walk()
    .filter { it.extension == "xml" }
    .sorted()
    .map { readJUnitReport(it, group = it.parent.relativeTo(reportsDir).invariantSeparatorsPathString) }
    .toList()

private val xml = XML {
    defaultPolicy {
        ignoreUnknownChildren()
    }
}

private fun readJUnitReport(file: Path, group: String): TestClassReport {
    val suite = xml.decodeFromString<TestSuiteXml>(file.readText())
    return TestClassReport(
        className = suite.name,
        group = group,
        tests = suite.testCases.map {
            TestReport(name = it.name, duration = it.time.seconds, outcome = it.outcome())
        },
    )
}

@Serializable
@XmlSerialName("testsuite")
private data class TestSuiteXml(
    val name: String,
    val testCases: List<TestCaseXml> = [],
)

@Serializable
@XmlSerialName("testcase")
private data class TestCaseXml(
    val name: String,
    val time: Double = 0.0,
    val failures: List<FailureXml> = [],
    val errors: List<ErrorXml> = [],
    val skipped: SkippedXml? = null,
) {
    fun outcome(): TestOutcome {
        val failure = failures.firstOrNull()
        val error = errors.firstOrNull()
        return when {
            failure != null -> TestOutcome.Failed(failure.message, failure.stackTrace.ifBlank { null })
            error != null -> TestOutcome.Failed(error.message, error.stackTrace.ifBlank { null })
            skipped != null -> TestOutcome.Skipped(skipped.message)
            else -> TestOutcome.Passed
        }
    }
}

@Serializable
@XmlSerialName("failure")
private data class FailureXml(val message: String = "", @XmlValue val stackTrace: String = "")

@Serializable
@XmlSerialName("error")
private data class ErrorXml(val message: String = "", @XmlValue val stackTrace: String = "")

@Serializable
@XmlSerialName("skipped")
private data class SkippedXml(val message: String = "", @XmlValue val stackTrace: String = "")
