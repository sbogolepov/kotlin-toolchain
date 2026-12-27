/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class JUnitReportsTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `all outcomes are read`() {
        val _ = tempDir.addFile("TEST-com.example.BoxTest.xml", """
            <?xml version="1.0" encoding="UTF-8"?>
            <testsuite name="com.example.BoxTest${'$'}Nested" tests="4" skipped="1" failures="1" errors="1" timestamp="2026-12-22T10:02:30.654Z" hostname="host" time="1.5">
              <properties/>
              <testcase name="passes()" classname="com.example.BoxTest${'$'}Nested" time="0.25"/>
              <testcase name="fails()" classname="com.example.BoxTest${'$'}Nested" time="1">
                <failure message="Expected &lt;1&gt;" type="java.lang.AssertionError">java.lang.AssertionError: Expected &lt;1&gt;
            	at com.example.BoxTest.fails(BoxTest.kt:1)</failure>
              </testcase>
              <testcase name="crashes()" classname="com.example.BoxTest${'$'}Nested" time="0">
                <error message="Crash" type="java.lang.Error"/>
              </testcase>
              <testcase name="is skipped()" classname="com.example.BoxTest${'$'}Nested" time="0">
                <skipped message="XFAIL: no threads" type="org.opentest4j.TestAbortedException">stack trace</skipped>
              </testcase>
              <system-out><![CDATA[output]]></system-out>
              <system-err><![CDATA[]]></system-err>
            </testsuite>
        """.trimIndent())

        assertEquals(
            expected = [
                TestClassReport(
                    className = "com.example.BoxTest\$Nested",
                    group = "",
                    tests = [
                        TestReport("passes()", 250.milliseconds, TestOutcome.Passed),
                        TestReport(
                            name = "fails()",
                            duration = 1000.milliseconds,
                            outcome = TestOutcome.Failed(
                                message = "Expected <1>",
                                stackTrace = "java.lang.AssertionError: Expected <1>\n\tat com.example.BoxTest.fails(BoxTest.kt:1)",
                            ),
                        ),
                        TestReport("crashes()", Duration.ZERO, TestOutcome.Failed("Crash", stackTrace = null)),
                        TestReport("is skipped()", Duration.ZERO, TestOutcome.Skipped("XFAIL: no threads")),
                    ],
                ),
            ],
            actual = readJUnitReports(tempDir),
        )
    }

    @Test
    fun `reports are read from subdirectories`() {
        val _ = tempDir.addFile("box/OPT/TEST-A.xml", """<testsuite name="A"><testcase name="a()"/></testsuite>""")
        val _ = tempDir.addFile("box/DEBUG/TEST-A.xml", """<testsuite name="A"><testcase name="a()"/></testsuite>""")
        val _ = tempDir.addFile("box/DEBUG/binary/results.bin")

        assertEquals(["box/DEBUG" to "A", "box/OPT" to "A"], readJUnitReports(tempDir).map { it.group to it.className })
    }
}
