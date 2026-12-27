/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.cli.commands.tools

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.help
import org.jetbrains.amper.cli.commands.AmperModelAwareCommand
import org.jetbrains.amper.cli.context.ProjectCliContext
import org.jetbrains.amper.cli.options.moduleOption
import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.frontend.Model
import org.jetbrains.amper.tasks.native.sdk.describeBuiltInTarget

internal class NativeSdkTargetToolCommand : AmperModelAwareCommand(name = "native-sdk-target") {

    private val moduleName by moduleOption(
        help = "The module of type `native/sdk` whose Kotlin version is used. It can be omitted if there is only one " +
                "such module in the project."
    )

    private val target by argument(name = "target")
        .help("The target that Kotlin/Native already supports, such as `linux_arm64`")

    override fun help(context: Context): String =
        "Print the description of a built-in Kotlin/Native target in the format of `target.json`, so that you can use " +
                "it as a starting point for your module of type `native/sdk`"

    override suspend fun run(cliContext: ProjectCliContext, model: Model) {
        val module = model.nativeSdkModules(setOfNotNull(moduleName)).singleOrNull()
            ?: userReadableError("There are several modules of type `native/sdk`. Please choose one with the -m option.")
        val description = withNativeSdkCompiler(cliContext, model, module, "describing target $target") { compiler ->
            describeBuiltInTarget(target, compiler, cliContext.userCacheRoot)
        }
        terminal.println(description)
    }
}
