/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli

import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.TaskId
import org.jetbrains.amper.frontend.schema.ProductType
import org.jetbrains.amper.tasks.native.sdk.CheckNativeSdkTask

sealed interface CheckEntry : QualifiedEntity {
    /** Builtin 'tests' check */
    data object Tests : CheckEntry {
        override val name = QualifiedName("tests", null)
    }

    /** A check that is performed by a single task, such as a custom check from a plugin */
    data class PerformedByTask(override val name: QualifiedName, val performedBy: TaskId) : CheckEntry
}

/**
 * All checks that are available in these modules.
 */
internal fun Collection<AmperModule>.availableChecks(): List<CheckEntry> {
    val sdkChecks = filter { it.type == ProductType.NATIVE_SDK }.map {
        CheckEntry.PerformedByTask(QualifiedName("native-sdk", null), performedBy = CheckNativeSdkTask.Name(it).id)
    }
    val pluginChecks = flatMap { it.checksFromPlugins }.map {
        CheckEntry.PerformedByTask(QualifiedName(it.name, it.pluginId.value), performedBy = it.performedBy)
    }
    return [CheckEntry.Tests] + sdkChecks + pluginChecks
}
