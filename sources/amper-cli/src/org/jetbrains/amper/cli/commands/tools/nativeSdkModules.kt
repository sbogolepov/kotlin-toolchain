/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.commands.tools

import org.jetbrains.amper.cli.context.ProjectCliContext
import org.jetbrains.amper.cli.getModuleByName
import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.cli.widgets.status.standaloneOperationProgressWidget
import org.jetbrains.amper.cli.withBackend
import org.jetbrains.amper.compilation.KotlinNativeCompiler
import org.jetbrains.amper.events.sink.OperationEventSink
import org.jetbrains.amper.events.sink.operationEventScope
import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.Model
import org.jetbrains.amper.frontend.kotlinVersion
import org.jetbrains.amper.frontend.schema.ProductType
import org.jetbrains.amper.tasks.native.ProvideKotlinNativeCompilerTask
import org.jetbrains.amper.tasks.native.sdk.ProvideNativeSdkCompilerTask

/**
 * Returns the modules of type `native/sdk` with the given [names], or all such modules if there are no [names].
 */
internal fun Model.nativeSdkModules(names: Set<String>): List<AmperModule> {
    val sdkType = ProductType.NATIVE_SDK
    val selectedModules = names.map { getModuleByName(it) }
    selectedModules.find { it.type != sdkType }?.let {
        userReadableError("The product type of module '${it.userReadableName}' is not `${sdkType.value}`")
    }
    return selectedModules.ifEmpty { modules.filter { it.type == sdkType } }.ifEmpty {
        userReadableError("There are no modules with product type `${sdkType.value}` in this project")
    }
}

/**
 * Runs the given [block] with the Kotlin/Native compiler for the given [module] of type `native/sdk`. The [moniker]
 * describes what the [block] does.
 */
internal suspend fun <T> withNativeSdkCompiler(
    cliContext: ProjectCliContext,
    model: Model,
    module: AmperModule,
    moniker: String,
    block: suspend context(OperationEventSink) (KotlinNativeCompiler) -> T,
): T {
    val compilerTask = ProvideNativeSdkCompilerTask.Name(module.kotlinVersion).id
    val result = withBackend(cliContext, model) { it.runTask(compilerTask) } as ProvideKotlinNativeCompilerTask.Result
    return standaloneOperationProgressWidget(cliContext.terminal) {
        operationEventScope(moniker) { block(result.compiler) }
    }
}
