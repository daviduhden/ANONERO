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

package dev.uhden.util

import dev.uhden.testutil.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferencesFoundationTest {
    @Test
    fun `typed preference readers fall back on wrong stored types`() {
        val store =
            FakeSharedPreferences(
                mapOf(
                    "string" to 7,
                    "boolean" to "true",
                    "int" to "7",
                    "long" to 7.5,
                ),
            )
        assertEquals("fallback", store.prefs.safeString("string", "fallback"))
        assertNull(store.prefs.safeString("string"))
        assertFalse(store.prefs.safeBoolean("boolean", false))
        assertTrue(store.prefs.safeBoolean("boolean", true))
        assertEquals(9, store.prefs.safeInt("int", 9))
        assertEquals(11L, store.prefs.safeLong("long", 11L))
        assertEquals("ok", store.prefs.safeString("missing", "ok"))
        assertFalse(store.prefs.safeBoolean("missing", false))
        assertEquals(3, store.prefs.safeInt("missing", 3))
        assertEquals(4L, store.prefs.safeLong("missing", 4L))
    }

    @Test
    fun `commitEdit applies its lambda once and preserves commit result`() {
        val store = FakeSharedPreferences()
        var updates = 0
        assertTrue(
            store.prefs.commitEdit {
                updates++
                putString("key", "value")
                putInt("number", 42)
            },
        )
        assertEquals(1, updates)
        assertEquals("value", store.rawValue("key"))
        assertEquals(42, store.rawValue("number"))

        store.failNextCommit()
        var failedUpdates = 0
        assertFalse(
            store.prefs.commitEdit {
                failedUpdates++
                putString("key", "updated")
                remove("number")
            },
        )
        assertEquals(1, failedUpdates)
        assertEquals("updated", store.rawValue("key"))
        assertNull(store.rawValue("number"))
    }
}
