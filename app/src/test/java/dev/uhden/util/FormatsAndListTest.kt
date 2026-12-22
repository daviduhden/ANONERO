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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Locale

class FormatsAndListTest {
    @Test
    fun `display masks and exact values preserve atomic units`() {
        assertEquals("0.00000000", Formats.getDisplayAmount(0L))
        assertEquals("1.00000000", Formats.getDisplayAmount(1_000_000_000_000L))
        assertEquals("##########", Formats.maskAmount(0L))
        assertEquals(Formats.getDisplayAmount(1_000_000_000_000L).length, Formats.maskAmount(1_000_000_000_000L).length)
        assertEquals("0", Formats.getExactDisplayAmount(0L))
        assertEquals("0.000000000001", Formats.getExactDisplayAmount(1L))
        assertEquals("1", Formats.getExactDisplayAmount(1_000_000_000_000L))
        assertEquals("9223372.036854775807", Formats.getExactDisplayAmount(Long.MAX_VALUE))
    }

    @Test
    fun `file size formatting handles empty and nonpositive input`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("0 B", Formats.formatFileSize(-1L))
            assertEquals("0 B", Formats.formatFileSize(0L))
            assertEquals("1.00 KB", Formats.formatFileSize(1024L))
            assertEquals("1.50 MB", Formats.formatFileSize(1024L * 1024L + 512L * 1024L))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `date formatting handles extreme timestamps without failing`() {
        assertEquals("—", Formats.formatTransactionDateTime(Long.MAX_VALUE))
        assertNotEquals("—", Formats.formatBackupTime(Long.MAX_VALUE))
    }

    @Test
    fun `shuffleExcept keeps fixed positions and all elements`() {
        val source = listOf("a", "b", "c", "d", "e")
        val shuffled = source.shuffleExcept(0, 2)
        assertEquals("a", shuffled[0])
        assertEquals("c", shuffled[2])
        assertEquals(source.toSet(), shuffled.toSet())
        assertEquals(source, source.shuffleExcept(0, 1, 2, 3, 4))
        assertEquals(source.toSet(), emptyList<String>().shuffleExcept().toSet())
        assertThrows(IllegalArgumentException::class.java) { source.shuffleExcept(5) }
        assertThrows(IllegalArgumentException::class.java) { source.shuffleExcept(-1) }
    }
}
