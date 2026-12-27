/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.commands.tools

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.arguments.multiple
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.unique
import org.jetbrains.amper.cli.commands.AmperModelAwareCommand
import org.jetbrains.amper.cli.context.ProjectCliContext
import org.jetbrains.amper.cli.options.moduleOption
import org.jetbrains.amper.frontend.Model
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkServices
import org.jetbrains.amper.tasks.native.sdk.updateNativeSdkPort

internal const val NATIVE_SDK_PORT_TOOL_NAME = "native-sdk-port"

internal class NativeSdkPortToolCommand : AmperModelAwareCommand(name = NATIVE_SDK_PORT_TOOL_NAME) {

    private val modules by moduleOption(
        help = "The specific module of type `native/sdk` to change. This option can be repeated to change several " +
                "modules. By default, all modules of this type are changed."
    ).multiple().unique()

    private val services by argument(name = "service")
        .multiple()
        .help("The service to replace, such as `Clock` or `Console`. If not specified, the available ones are printed.")

    private val allServices by option("--all", help = "Copy all services that can be replaced").flag()

    override fun help(context: Context): String =
        "Copy the implementations of the given services of the Kotlin/Native runtime to the `port` directory in the " +
                "modules of type `native/sdk`, so that you can replace them. The services that are already there are " +
                "updated to the current Kotlin version, and your changes are kept"

    override suspend fun run(cliContext: ProjectCliContext, model: Model) {
        if (allServices && services.isNotEmpty()) {
            throw UsageError("--all can't be used together with the names of services")
        }
        val newServices = if (allServices) NativeSdkServices.All else NativeSdkServices.Named(services)
        updateNativeSdkPorts(cliContext, model, newServices, modules)
    }
}

/**
 * Copies the [newServices] of the Kotlin/Native runtime to the SDKs with the given [moduleNames], or to all SDKs of the
 * [model] if there are no names. Updates the services that are already there.
 */
internal suspend fun updateNativeSdkPorts(
    cliContext: ProjectCliContext,
    model: Model,
    newServices: NativeSdkServices,
    moduleNames: Set<String> = [],
) {
    model.nativeSdkModules(moduleNames).forEach { module ->
        withNativeSdkCompiler(cliContext, model, module, "copying the services of Kotlin/Native") { compiler ->
            updateNativeSdkPort(module, newServices, compiler, cliContext.userCacheRoot)
        }
    }
}
