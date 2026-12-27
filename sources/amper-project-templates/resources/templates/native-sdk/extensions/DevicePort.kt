package port

import org.jetbrains.kotlin.konan.target.LinkerFlags
import org.jetbrains.kotlin.konan.target.NativeCustomSdk
import org.jetbrains.kotlin.konan.target.NativeSdkExtension
import org.jetbrains.kotlin.konan.target.Platform
import org.jetbrains.kotlin.konan.target.TargetAbi

/**
 * Changes how the compiler builds programs for the target of this SDK.
 *
 * If you don't need this, delete this directory and the `compilerExtension` property in `target.json`.
 */
class DevicePort : NativeSdkExtension() {

    /**
     * The linker of programs and libraries. You can wrap the default one to add options, or use your own.
     */
    override fun createLinker(sdk: NativeCustomSdk, platform: Platform): LinkerFlags = platform.linker

    /**
     * The rules for calling C and C++ functions. They must be the same as in Clang for the target of this SDK.
     */
    override fun createTargetAbi(sdk: NativeCustomSdk): TargetAbi = TargetAbi()
}
