/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.frontend.schema.diagnostics

import org.jetbrains.amper.frontend.helpers.FrontendTestCaseBase
import org.jetbrains.amper.frontend.helpers.diagnosticsTest
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.io.path.Path
import kotlin.io.path.div

@Tag("gold-file")
class NativeSdkReferenceDiagnosticsTest :
    FrontendTestCaseBase(Path("testResources") / "diagnostics" / "native-sdk-reference") {

    @Test
    fun `valid reference`() {
        diagnosticsTest("valid/module", additionalFiles = ["valid/sdk/module.yaml", "valid/portable/module.yaml"])
    }

    @Test
    fun `published SDK`() {
        diagnosticsTest("published/module")
    }

    @Test
    fun `published SDK without a version`() {
        diagnosticsTest("published-without-version/module")
    }

    @Test
    fun `BOM instead of an SDK`() {
        diagnosticsTest("bom/module")
    }

    @Test
    fun `native app without an SDK`() {
        diagnosticsTest("missing/module")
    }

    @Test
    fun `unresolved module`() {
        diagnosticsTest("unresolved/module")
    }

    @Test
    fun `module of another type`() {
        diagnosticsTest("wrong-type/module", additionalFiles = ["wrong-type/lib/module.yaml"])
    }

    @Test
    fun `SDK for another version of Kotlin`() {
        diagnosticsTest("other-version/module", additionalFiles = ["other-version/sdk/module.yaml"])
    }

    @Test
    fun `SDK in an app with a predefined platform`() {
        diagnosticsTest("not-applicable/module", additionalFiles = ["not-applicable/sdk/module.yaml"])
    }
}
