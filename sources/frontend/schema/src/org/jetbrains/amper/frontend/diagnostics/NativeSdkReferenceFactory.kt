/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.frontend.diagnostics

import org.jetbrains.amper.frontend.AmperModule
import org.jetbrains.amper.frontend.Model
import org.jetbrains.amper.frontend.asBuildProblemSource
import org.jetbrains.amper.frontend.findNativeSdkOf
import org.jetbrains.amper.frontend.kotlinVersion
import org.jetbrains.amper.frontend.nativeSdkReference
import org.jetbrains.amper.frontend.reportBundleError
import org.jetbrains.amper.frontend.schema.ProductType
import org.jetbrains.amper.frontend.schema.UnscopedBomDependency
import org.jetbrains.amper.frontend.schema.UnscopedCatalogDependency
import org.jetbrains.amper.frontend.schema.UnscopedExternalMavenDependency
import org.jetbrains.amper.frontend.schema.UnscopedModuleDependency
import org.jetbrains.amper.frontend.types.generated.*
import org.jetbrains.amper.problems.reporting.BuildProblemType
import org.jetbrains.amper.problems.reporting.ProblemReporter
import kotlin.io.path.relativeTo

/**
 * Checks that modules can be built with the custom Kotlin/Native SDK from their `settings.native.sdk`.
 */
object NativeSdkReferenceFactory : AomModelDiagnosticFactory {

    override fun analyze(model: Model, problemReporter: ProblemReporter) {
        model.modules.forEach { module ->
            val reference = module.nativeSdkReference
            when (reference) {
                null -> if (module.type == ProductType.NATIVE_APP) problemReporter.reportMissingSdk(module)
                is UnscopedModuleDependency -> problemReporter.checkReference(model, module, reference)
                is UnscopedExternalMavenDependency -> problemReporter.checkVersion(reference)
                is UnscopedBomDependency -> problemReporter.reportBom(reference)
                is UnscopedCatalogDependency -> error("Catalog references must be already substituted")
            }
        }
    }

    private fun ProblemReporter.reportMissingSdk(module: AmperModule) {
        reportBundleError(
            source = module.commonModuleNode.product.typeDelegate.asBuildProblemSource(),
            diagnosticId = FrontendDiagnosticId.NativeSdkMissing,
            messageKey = "native.sdk.missing",
            module.type,
            problemType = BuildProblemType.InconsistentConfiguration,
        )
    }

    private fun ProblemReporter.checkVersion(reference: UnscopedExternalMavenDependency) {
        if (reference.version != null) return
        reportBundleError(
            source = reference.asBuildProblemSource(),
            diagnosticId = FrontendDiagnosticId.NativeSdkWithoutVersion,
            messageKey = "native.sdk.without.version",
            "${reference.groupId}:${reference.artifactId}",
            problemType = BuildProblemType.InconsistentConfiguration,
        )
    }

    private fun ProblemReporter.reportBom(reference: UnscopedBomDependency) {
        reportBundleError(
            source = reference.asBuildProblemSource(),
            diagnosticId = FrontendDiagnosticId.NativeSdkIsBom,
            messageKey = "native.sdk.is.bom",
            problemType = BuildProblemType.InconsistentConfiguration,
        )
    }

    private fun ProblemReporter.checkReference(
        model: Model,
        module: AmperModule,
        reference: UnscopedModuleDependency,
    ) {
        val sdk = model.findNativeSdkOf(module)
        when {
            sdk == null -> reportBundleError(
                source = reference.pathDelegate.asBuildProblemSource(),
                diagnosticId = FrontendDiagnosticId.UnresolvedModuleDependency,
                messageKey = "unresolved.module",
                reference.path.relativeTo(model.projectRoot).formatModulePath(),
                problemType = BuildProblemType.UnresolvedReference,
            )
            sdk.type != ProductType.NATIVE_SDK -> reportBundleError(
                source = reference.pathDelegate.asBuildProblemSource(),
                diagnosticId = FrontendDiagnosticId.NativeSdkHasUnexpectedProductType,
                messageKey = "native.sdk.unexpected.product.type",
                sdk.userReadableName,
                sdk.type,
                problemType = BuildProblemType.InconsistentConfiguration,
            )
            sdk.kotlinVersion != module.kotlinVersion -> reportBundleError(
                source = reference.pathDelegate.asBuildProblemSource(),
                diagnosticId = FrontendDiagnosticId.NativeSdkForAnotherKotlinVersion,
                messageKey = "native.sdk.for.another.kotlin.version",
                sdk.userReadableName,
                sdk.kotlinVersion.notation,
                module.kotlinVersion.notation,
                problemType = BuildProblemType.InconsistentConfiguration,
            )
        }
    }
}
