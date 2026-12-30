/*
 * Copyright (c) 2026, David Uhden Collado
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package dev.uhden.ui.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionDetailCopyTest {
    private fun allowed(
        ownerCurrent: Boolean = true,
        ownerMatches: Boolean = true,
        locked: Boolean = false,
        backgroundSyncRunning: Boolean = false,
        showMetadata: Boolean = true,
        hidden: Boolean = false,
        hideAmounts: Boolean = false,
        offline: Boolean = false,
        valueBlank: Boolean = false,
    ): Boolean =
        receiptCopyAllowed(
            ownerCurrent = ownerCurrent,
            ownerMatches = ownerMatches,
            locked = locked,
            backgroundSyncRunning = backgroundSyncRunning,
            showMetadata = showMetadata,
            hidden = hidden,
            hideAmounts = hideAmounts,
            offline = offline,
            valueBlank = valueBlank,
        )

    @Test
    fun copyRequiresCurrentVisibleMetadata() {
        assertTrue(allowed())
        assertTrue(allowed(hidden = true, showMetadata = true, hideAmounts = true, offline = true))
        assertFalse(allowed(ownerCurrent = false))
        assertFalse(allowed(ownerMatches = false))
        assertFalse(allowed(locked = true))
        assertFalse(allowed(backgroundSyncRunning = true))
        assertFalse(allowed(showMetadata = false))
        assertFalse(allowed(valueBlank = true))
        assertFalse(allowed(hidden = false, hideAmounts = true))
        assertFalse(allowed(hidden = false, offline = true))
    }
}
