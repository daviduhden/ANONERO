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
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionTimeFormatTest {
    @Test
    fun `unrepresentable history timestamps leave the date unavailable`() {
        assertEquals("—", Formats.formatTransactionTime(Long.MAX_VALUE))
        assertEquals("—", Formats.formatTransactionTime(Long.MIN_VALUE))
    }

    @Test
    fun `log timestamps use an unambiguous 24-hour clock`() {
        val formatted = Formats.formatLogTime(1_781_524_800_000L)
        assertTrue(Regex(".+ \\d{2}:\\d{2}").matches(formatted))
    }

    @Test
    fun `representable date uses the requested format`() {
        // Noon UTC in mid-June remains in 2026 in every supported time zone.
        assertEquals("2026", Formats.formatTransactionTime(1_781_524_800L, "uuuu"))
    }
}
