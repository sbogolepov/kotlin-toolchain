/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.commands.tools

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.unique
import org.jetbrains.amper.cli.commands.AmperModelAwareCommand
import org.jetbrains.amper.cli.context.ProjectCliContext
import org.jetbrains.amper.cli.options.moduleOption
import org.jetbrains.amper.frontend.Model
import org.jetbrains.amper.tasks.native.sdk.updateNativeSdkRuntime

internal const val NATIVE_SDK_RUNTIME_TOOL_NAME = "native-sdk-runtime"

internal class NativeSdkRuntimeToolCommand : AmperModelAwareCommand(name = NATIVE_SDK_RUNTIME_TOOL_NAME) {

    private val modules by moduleOption(
        help = "The specific module of type `native/sdk` to change. This option can be repeated to change several " +
                "modules. By default, all modules of this type are changed."
    ).multiple().unique()

    override fun help(context: Context): String =
        "Copy the sources of the Kotlin/Native runtime to the modules of type `native/sdk`, so that you can change " +
                "them. If the sources are already there, update them to the current Kotlin version and keep your changes"

    override suspend fun run(cliContext: ProjectCliContext, model: Model) {
        model.nativeSdkModules(modules).forEach { module ->
            withNativeSdkCompiler(cliContext, model, module, "copying the Kotlin/Native runtime") { compiler ->
                updateNativeSdkRuntime(module, compiler, cliContext.userCacheRoot)
            }
        }
    }
}
