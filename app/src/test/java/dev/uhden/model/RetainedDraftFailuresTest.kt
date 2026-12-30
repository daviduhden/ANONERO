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

package dev.uhden.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RetainedDraftFailuresTest {
    private data class Draft(
        val id: Int,
    )

    @Test
    fun `failed draft wrappers remain owned until identity matched disposal succeeds`() {
        val tracker = RetainedDraftFailures<Draft>()
        val first = Draft(1)
        val equalButDistinct = Draft(1)
        assertFalse(tracker.hasFailures())

        tracker.retain(first)
        tracker.retain(first)
        assertEquals(1, tracker.snapshot().size)
        assertSame(first, tracker.snapshot().single())

        tracker.retain(equalButDistinct)
        assertTrue(tracker.hasFailures())
        assertEquals(2, tracker.snapshot().size)
        tracker.markDisposed(Draft(1))
        assertEquals(2, tracker.snapshot().size)

        tracker.markDisposed(first)
        assertEquals(1, tracker.snapshot().size)
        assertSame(equalButDistinct, tracker.snapshot().single())
        tracker.markDisposed(equalButDistinct)
        assertFalse(tracker.hasFailures())
        assertTrue(tracker.snapshot().isEmpty())
    }
}
