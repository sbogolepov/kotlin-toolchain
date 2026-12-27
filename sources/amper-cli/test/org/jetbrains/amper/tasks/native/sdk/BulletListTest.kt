/*
 * Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
 */

package org.jetbrains.amper.tasks.native.sdk

import kotlin.test.Test
import kotlin.test.assertEquals

class BulletListTest {

    @Test
    fun `all items are listed by default`() {
        assertEquals("  - a\n  - b\n  - c", ["a", "b", "c"].toBulletList())
    }

    @Test
    fun `items above the limit are only counted`() {
        assertEquals("  - a\n  - b\n  … and 2 more", ["a", "b", "c", "d"].toBulletList(maxItems = 2))
        assertEquals("  - a\n  - b", ["a", "b"].toBulletList(maxItems = 2))
    }
}
