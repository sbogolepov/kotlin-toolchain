@file:OptIn(ExperimentalNativeApi::class, ExperimentalForeignApi::class)

package deviceinfo

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ProvidesSdkFunction
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString

/**
 * Implements the `external fun deviceName(): String` that portable libraries declare
 * in the `contract` package with the `@DefinedInSdk` annotation.
 */
@ProvidesSdkFunction("contract.deviceName")
fun deviceName(): String = platform.device.device_name()!!.toKString()
