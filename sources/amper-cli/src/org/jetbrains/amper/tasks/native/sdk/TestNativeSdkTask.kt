/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.cli.context.AmperBuildOutputRoot
import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.core.AmperUserCacheRoot
import org.jetbrains.amper.engine.ModuleTaskName
import org.jetbrains.amper.engine.TaskDependency
import org.jetbrains.amper.engine.TaskGraphExecutionContext
import org.jetbrains.amper.engine.TestTask
import org.jetbrains.amper.engine.result
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.Platform
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkSources
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkTester
import org.jetbrains.amper.kotlin.native.sdk.TestClassReport
import org.jetbrains.amper.kotlin.native.sdk.TestOutcome
import org.jetbrains.amper.kotlin.native.sdk.readNativeSdkManifest
import org.jetbrains.amper.tasks.EmptyTaskResult
import org.jetbrains.amper.tasks.NativeSdkTestRunSettings
import org.jetbrains.amper.tasks.TaskResult
import org.jetbrains.amper.test.TestFilter
import org.jetbrains.amper.test.tagFiltersWouldMatchUntaggedTests
import org.jetbrains.amper.util.BuildType
import org.slf4j.LoggerFactory
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.isRegularFile

/**
 * Runs the tests of the Kotlin/Native compiler with a custom Kotlin/Native SDK.
 */
internal class TestNativeSdkTask(
    override val taskName: Name,
    override val module: AmperModule,
    private val runSettings: NativeSdkTestRunSettings,
    private val userCacheRoot: AmperUserCacheRoot,
    private val buildOutputRoot: AmperBuildOutputRoot,
    private val sdkDependency: TaskDependency<BuildNativeSdkTask.Result>,
) : TestTask<TaskResult> {

    // The target of the SDK is not one of the platforms known to the Kotlin Toolchain
    override val platform: Platform? = null
    override val buildType: BuildType? = null

    context(executionContext: TaskGraphExecutionContext)
    override suspend fun run(): TaskResult {
        if (!runSettings.testFilters.tagFiltersWouldMatchUntaggedTests()) {
            logger.debug("Skipping compiler tests of module '${module.userReadableName}' because they are untagged, " +
                    "and the given tag filters exclude untagged tests")
            return EmptyTaskResult
        }
        if (runSettings.testFilters.any { it !is TestFilter.TagExpression }) {
            userReadableError("The compiler tests of module '${module.userReadableName}' can't be filtered by class or " +
                    "test name. Please use the `--sdk-suite` option to select the tests, or exclude the module with " +
                    "`--exclude-module`.")
        }
        val executor = module.nativeSdkExecutor()
        val expectedFailures = getExpectedFailures()

        val sdkId = readNativeSdkManifest(sdkDependency.result.sdkDir).id
        if (executor == null) {
            logger.warn("Compiler tests are only compiled with Kotlin/Native SDK '$sdkId', and are not run, because " +
                    "`settings.nativeSdk.tests.executor` is not specified")
        }
        val reportsDir = buildOutputRoot.path / "reports" / module.userReadableName / "native-sdk" /
                runSettings.nativeSdkTestSuite.id
        val reports = withReadableSdkErrors { runTests(executor, expectedFailures, reportsDir) }
        executionContext.eventSink.emitTestReports(reports)
        reportResults(sdkId, reports, reportsDir, successMoniker = if (executor == null) "compiled" else "passed")
        return EmptyTaskResult
    }

    private fun getExpectedFailures(): Path? {
        val expectedFailures = module.nativeSdkTestSettings?.expectedFailures
        if (expectedFailures != null && !expectedFailures.isRegularFile()) {
            userReadableError(
                "The file from `settings.nativeSdk.tests.expectedFailures` does not exist: $expectedFailures"
            )
        }
        return expectedFailures
    }

    context(executionContext: TaskGraphExecutionContext)
    private suspend fun runTests(executor: Path?, expectedFailures: Path?, reportsDir: Path): List<TestClassReport> {
        val sdk = sdkDependency.result
        val outputListener = debugOutputListener(logger)
        return context(executionContext.eventSink) {
            withKotlinBuild(userCacheRoot, sdk.compiler, outputListener) { gradleBuild ->
                // The tests are built from the same sources as the SDK
                NativeSdkSources(module.source.moduleDir).runtime
                    .applyTo(gradleBuild.kotlinSourcesDir, sdk.compiler.revision.commitHash)
                NativeSdkTester(gradleBuild).test(
                    sdkDir = sdk.sdkDir,
                    suite = runSettings.nativeSdkTestSuite,
                    executor = executor,
                    expectedFailures = expectedFailures,
                    reportsDir = reportsDir,
                    outputListener = outputListener,
                )
            }
        }
    }

    private fun reportResults(sdkId: String, reports: List<TestClassReport>, reportsDir: Path, successMoniker: String) {
        val outcomes = reports.flatMap { it.tests }.map { it.outcome }
        val failedCount = outcomes.count { it is TestOutcome.Failed }
        if (failedCount > 0) {
            userReadableError("$failedCount of ${outcomes.size} compiler tests failed with Kotlin/Native SDK '$sdkId' " +
                    "(see errors above). The reports are in $reportsDir")
        }
        val passedCount = outcomes.count { it is TestOutcome.Passed }
        val skippedCount = outcomes.count { it is TestOutcome.Skipped }
        logger.info("Compiler tests with Kotlin/Native SDK '$sdkId': $passedCount $successMoniker, " +
                "$skippedCount skipped. The reports are in $reportsDir")
    }

    class Name(module: AmperModule) : ModuleTaskName<TaskResult>(
        module = module,
        internalName = "testNativeSdk",
        operationMoniker = "running compiler tests with Kotlin/Native SDK",
    )

    companion object {
        private val logger = LoggerFactory.getLogger(TestNativeSdkTask::class.java)
    }
}
