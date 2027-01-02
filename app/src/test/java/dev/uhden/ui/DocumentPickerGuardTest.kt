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

package dev.uhden.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentPickerGuardTest {
    @Test
    fun resultBeforeExpiryClosesOnlyTheMatchingRequest() {
        val guard = DocumentPickerGuard()
        assertTrue(guard.begin(42, 100L))
        assertFalse(guard.begin(7, 101L))
        assertFalse(guard.finish(7))
        assertTrue(guard.waiting)
        assertEquals(1L, guard.remainingMillis(100L + PICKER_GRACE_MS - 1L))
        assertFalse(guard.finish(42))
        assertFalse(guard.waiting)
        assertNull(guard.remainingMillis(100L + PICKER_GRACE_MS))
    }

    @Test
    fun aDelayedTimerOrClockDiscontinuityCannotExtendTheGracePeriod() {
        for (elapsed in listOf(-1L, PICKER_GRACE_MS, PICKER_GRACE_MS * 10)) {
            val guard = DocumentPickerGuard()
            assertTrue(guard.begin(10, 500L))
            assertEquals(0L, guard.remainingMillis(500L + elapsed))
            assertTrue(guard.expire())
            assertFalse(guard.waiting)
            assertTrue(guard.finish(10))
        }
    }

    @Test
    fun screenOffCancelsTheOutstandingResultEvenAfterUnlock() {
        val guard = DocumentPickerGuard()
        assertTrue(guard.begin(11, 0L))
        assertTrue(guard.expire())
        assertFalse(guard.expire())
        assertFalse(guard.finish(1))
        assertFalse(guard.begin(11, 500L))
        assertTrue(guard.finish(11))
        assertTrue(guard.begin(11, 510L))
        assertFalse(guard.finish(11))
    }
}
