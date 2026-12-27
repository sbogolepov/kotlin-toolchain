/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.events.sink.EventSink
import org.jetbrains.amper.kotlin.native.sdk.TestClassReport
import org.jetbrains.amper.kotlin.native.sdk.TestOutcome
import org.jetbrains.amper.kotlin.native.sdk.TestReport
import org.jetbrains.amper.testevents.TestDescriptor
import org.jetbrains.amper.testevents.TestEvent
import org.jetbrains.amper.testevents.TestFinished
import org.jetbrains.amper.testevents.TestId
import org.jetbrains.amper.testevents.TestSkipped
import org.jetbrains.amper.testevents.TestStarted
import org.jetbrains.amper.testevents.TestSuiteFinished
import org.jetbrains.amper.testevents.TestSuiteStarted
import kotlin.uuid.Uuid

/**
 * Emits the events for tests that are already finished.
 */
internal fun EventSink<TestEvent>.emitTestReports(reports: List<TestClassReport>) {
    val runId = Uuid.random()
    reports.filter { it.tests.isNotEmpty() }.forEach { emitTestReport(it, runId) }
}

private fun EventSink<TestEvent>.emitTestReport(report: TestClassReport, runId: Uuid) {
    val suite = TestDescriptor(
        id = TestId(runId, "${report.group}/${report.className}"),
        parentId = null,
        displayName = if (report.group.isEmpty()) report.className else "${report.className} [${report.group}]",
    )
    emit(TestSuiteStarted(suite))
    report.tests.forEachIndexed { index, test ->
        // The names of dynamic tests are not necessarily unique
        val testId = TestId(runId, "${suite.id.value}#$index")
        emitTest(test, TestDescriptor(id = testId, parentId = suite.id, displayName = test.name))
    }
    emit(TestSuiteFinished(suite.id))
}

private fun EventSink<TestEvent>.emitTest(test: TestReport, descriptor: TestDescriptor) {
    when (val outcome = test.outcome) {
        is TestOutcome.Skipped -> emit(TestSkipped(descriptor, outcome.reason))
        TestOutcome.Passed -> {
            emit(TestStarted(descriptor))
            emit(TestFinished.Succeeded(descriptor.id, test.duration))
        }
        is TestOutcome.Failed -> {
            emit(TestStarted(descriptor))
            emit(TestFinished.Failed(descriptor.id, test.duration, outcome.message, outcome.stackTrace))
        }
    }
}
