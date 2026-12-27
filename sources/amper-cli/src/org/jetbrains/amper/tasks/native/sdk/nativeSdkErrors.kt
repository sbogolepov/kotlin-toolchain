/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import org.jetbrains.amper.cli.userReadableError
import org.jetbrains.amper.kotlin.native.sdk.NativeSdkException

/**
 * Runs the given [block], and reports the problems with a custom Kotlin/Native SDK to the user.
 */
internal inline fun <T> withReadableSdkErrors(block: () -> T): T = try {
    block()
} catch (e: NativeSdkException) {
    userReadableError(e.message)
}

/**
 * Formats these strings as a list with one item per line. The items above the [maxItems] limit are only counted.
 */
internal fun List<String>.toBulletList(maxItems: Int = Int.MAX_VALUE): String {
    val lines = take(maxItems).map { "  - $it" }
    val remainingCount = size - lines.size
    return (if (remainingCount > 0) lines + "  … and $remainingCount more" else lines).joinToString("\n")
}
