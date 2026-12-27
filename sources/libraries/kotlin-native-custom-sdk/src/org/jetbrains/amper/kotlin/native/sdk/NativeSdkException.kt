/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.kotlin.native.sdk

/**
 * Thrown when a custom Kotlin/Native SDK can't be built. The [message] is meant to be shown to the author of the SDK.
 */
open class NativeSdkException(override val message: String, cause: Throwable? = null) : Exception(message, cause)
