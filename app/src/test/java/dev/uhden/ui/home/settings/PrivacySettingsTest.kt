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

package dev.uhden.ui.home.settings

import dev.uhden.testutil.FakeSharedPreferences
import dev.uhden.util.PREFS_DURESS_PIN_HASH
import dev.uhden.util.PREFS_PIN_HASH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacySettingsTest {
    @Test
    fun `a failed PIN replacement restores the exact active gate without changing the other profile`() {
        val records = mapOf(PREFS_PIN_HASH to "first", PREFS_DURESS_PIN_HASH to "second")
        for (key in records.keys) {
            val store = FakeSharedPreferences(records)
            store.failNextCommit()
            assertFalse(store.prefs.replacePinHash(key, "replacement"))
            assertEquals(records, store.prefs.all)
            assertTrue(store.prefs.replacePinHash(key, "replacement"))
            assertEquals(records + (key to "replacement"), store.prefs.all)
        }
    }

    @Test
    fun `missing and corrupt PIN gates cannot be replaced`() {
        val store = FakeSharedPreferences(mapOf(PREFS_PIN_HASH to 0))
        assertFalse(store.prefs.replacePinHash(PREFS_PIN_HASH, "replacement"))
        assertFalse(store.prefs.replacePinHash(PREFS_DURESS_PIN_HASH, "replacement"))
        assertEquals(0, store.rawValue(PREFS_PIN_HASH))
        assertFalse(store.prefs.contains(PREFS_DURESS_PIN_HASH))
    }

    @Test
    fun `decoy confirmation must match exactly and meet its length boundary`() {
        val short = "x".repeat(7)
        val minimum = "x".repeat(8)
        assertFalse(validDecoyPassphrase(short, short))
        assertFalse(validDecoyPassphrase(minimum, short))
        assertFalse(validDecoyPassphrase(minimum, minimum + " "))
        assertTrue(validDecoyPassphrase(minimum, StringBuilder(minimum)))
    }
}
