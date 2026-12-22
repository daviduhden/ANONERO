/*
 * Copyright (c) 2026, David Uhden Collado
 * Copyright (c) 2022-2026, r4v3r23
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

package dev.uhden.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubaddressTest {
    @Test
    fun `label normalization trims and enforces a nonblank bounded label`() {
        assertEquals("Savings", Subaddress.normalizeLabel("  Savings  "))
        assertNull(Subaddress.normalizeLabel(""))
        assertNull(Subaddress.normalizeLabel("   "))
        assertNull(Subaddress.normalizeLabel("a".repeat(Subaddress.MAX_LABEL_LENGTH + 1)))
        assertEquals("a".repeat(Subaddress.MAX_LABEL_LENGTH), Subaddress.normalizeLabel("a".repeat(Subaddress.MAX_LABEL_LENGTH)))
    }

    @Test
    fun `default label detection covers empty, legacy timestamp and localized defaults`() {
        assertTrue(Subaddress(0, 3, "address", "").isDefaultLabel)
        assertTrue(Subaddress(0, 3, "address", "2024-01-02-03:04:05").isDefaultLabel)
        assertTrue(Subaddress(0, 3, "address", "SubAddress #3").isDefaultLabel)
        assertTrue(Subaddress(0, 3, "address", "Subdirección n.º 3").isDefaultLabel)
        assertTrue(Subaddress(0, 3, "address", "Подадрес №3").isDefaultLabel)
        assertTrue(Subaddress(0, 3, "address", "子地址 #3").isDefaultLabel)
        assertTrue(!Subaddress(0, 3, "address", "Savings").isDefaultLabel)
    }
}
