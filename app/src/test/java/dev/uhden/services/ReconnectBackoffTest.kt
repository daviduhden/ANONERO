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

package dev.uhden.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReconnectBackoffTest {
    @Test
    fun `reconnect delays double and remain bounded`() {
        val backoff = ReconnectBackoff(initialDelayMs = 5_000L, maxDelayMs = 60_000L)

        assertEquals(5_000L, backoff.nextDelay())
        assertEquals(10_000L, backoff.nextDelay())
        assertEquals(20_000L, backoff.nextDelay())
        assertEquals(40_000L, backoff.nextDelay())
        assertEquals(60_000L, backoff.nextDelay())
        assertEquals(60_000L, backoff.nextDelay())
    }

    @Test
    fun `flapping connections keep the raised delay until a run of healthy refreshes`() {
        val backoff = ReconnectBackoff(initialDelayMs = 1_000L, maxDelayMs = 8_000L, healthyRefreshesToReset = 2)

        assertEquals(1_000L, backoff.nextDelay())
        assertEquals(2_000L, backoff.nextDelay())
        backoff.recordHealthyRefresh()
        assertEquals(4_000L, backoff.nextDelay())
        backoff.recordHealthyRefresh()
        assertEquals(8_000L, backoff.nextDelay())
        backoff.recordHealthyRefresh()
        assertEquals(8_000L, backoff.nextDelay())

        backoff.recordHealthyRefresh()
        backoff.recordHealthyRefresh()
        assertEquals(1_000L, backoff.nextDelay())
    }

    @Test
    fun `explicit reset restores the initial delay`() {
        val backoff = ReconnectBackoff(initialDelayMs = 2_000L, maxDelayMs = 8_000L)
        assertEquals(2_000L, backoff.nextDelay())
        assertEquals(4_000L, backoff.nextDelay())
        backoff.reset()
        assertEquals(2_000L, backoff.nextDelay())
    }

    @Test
    fun `invalid backoff bounds are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            ReconnectBackoff(initialDelayMs = 0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReconnectBackoff(initialDelayMs = 10L, maxDelayMs = 5L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReconnectBackoff(healthyRefreshesToReset = 0)
        }
    }
}
