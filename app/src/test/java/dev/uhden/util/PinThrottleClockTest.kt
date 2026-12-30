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
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PinThrottleClockTest {
    @Test
    fun `attempts escalate and cap without discarding durable state`() {
        val store = FakeSharedPreferences()
        var now = 1_000L
        repeat(4) {
            assertEquals(0L, PinThrottle.tryAttempt(store.prefs, now))
            now += 1_000L
        }
        assertEquals(0L, PinThrottle.tryAttempt(store.prefs, now))
        val fifthRecorded = now
        assertEquals(30_000L, PinThrottle.waitLeft(store.prefs, fifthRecorded))
        assertEquals(1L, PinThrottle.waitLeft(store.prefs, fifthRecorded + 29_999L))
        assertEquals(0L, PinThrottle.waitLeft(store.prefs, fifthRecorded + 30_000L))

        store.putRaw("pin_attempts", 100)
        store.putRaw("pin_last_attempt", 5_000L)
        assertEquals(300_000L, PinThrottle.waitLeft(store.prefs, 5_000L))
        assertEquals(300_000L, PinThrottle.tryAttempt(store.prefs, 5_000L))
        assertEquals(0L, PinThrottle.tryAttempt(store.prefs, 305_000L))
    }

    @Test
    fun `clock regression rebases the wait and persists the new timestamp`() {
        val store = FakeSharedPreferences()
        store.putRaw("pin_attempts", 5)
        store.putRaw("pin_last_attempt", 100_000L)
        assertEquals(30_000L, PinThrottle.waitLeft(store.prefs, 1L))
        assertEquals(1L, store.rawValue("pin_last_attempt"))
        assertEquals(0L, PinThrottle.waitLeft(store.prefs, 31_000L))
        assertEquals(0L, PinThrottle.tryAttempt(store.prefs, 31_000L))

        val failing = FakeSharedPreferences()
        failing.putRaw("pin_attempts", 0)
        failing.putRaw("pin_last_attempt", 100_000L)
        failing.failNextCommit()
        assertEquals(30_000L, PinThrottle.waitLeft(failing.prefs, 1L))
        assertEquals(1L, failing.rawValue("pin_last_attempt"))
        assertEquals(30_000L, PinThrottle.waitLeft(failing.prefs, 1L))
        assertEquals(0L, PinThrottle.waitLeft(failing.prefs, 30_001L))
    }

    @Test
    fun `corrupt or negative values are quarantined then retry normally`() {
        for (values in listOf(
            mapOf("pin_attempts" to "5", "pin_last_attempt" to 1L),
            mapOf("pin_attempts" to -1, "pin_last_attempt" to 1L),
            mapOf("pin_attempts" to 5, "pin_last_attempt" to "1"),
            mapOf("pin_attempts" to 5, "pin_last_attempt" to -1L),
        )) {
            val store = FakeSharedPreferences(values)
            assertEquals(300_000L, PinThrottle.waitLeft(store.prefs, 60_000L))
            assertEquals(300_000L, PinThrottle.tryAttempt(store.prefs, 60_000L))
            assertEquals(0L, PinThrottle.waitLeft(store.prefs, 360_000L))
            assertEquals(0L, PinThrottle.tryAttempt(store.prefs, 360_000L))
            assertTrue(store.rawValue("pin_attempts") is Int)
            assertTrue(store.rawValue("pin_last_attempt") is Long)
        }
    }

    @Test
    fun `failed persistence cancels verification and reset clears durable counts`() {
        val store = FakeSharedPreferences()
        assertEquals(0L, PinThrottle.tryAttempt(store.prefs, 10_000L))
        assertTrue(store.rawValue("pin_attempts") == 1)
        store.failNextCommit()
        assertThrows(IllegalStateException::class.java) {
            PinThrottle.tryAttempt(store.prefs, 11_000L)
        }
        assertTrue(store.rawValue("pin_attempts") == 2)
        assertEquals(0L, PinThrottle.tryAttempt(store.prefs, 12_000L))

        PinThrottle.reset(store.prefs)
        assertNull(store.rawValue("pin_attempts"))
        assertNull(store.rawValue("pin_last_attempt"))
        assertEquals(0L, PinThrottle.tryAttempt(store.prefs, 13_000L))
    }
}
