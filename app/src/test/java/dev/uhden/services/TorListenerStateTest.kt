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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorListenerStateTest {
    @Test
    fun stopRejectsLateListenerAndRevokesPreviousGeneration() {
        val listeners = TorListenerState<Int>()
        assertTrue(listeners.start())
        assertFalse(listeners.start())
        listeners.update(9050)
        val first = listeners.snapshot()
        assertEquals(9050, first.first)

        listeners.reset(wantDaemon = false)
        listeners.update(9050)
        assertNull(listeners.flow.value)
        assertTrue(listeners.snapshot().second > first.second)

        assertTrue(listeners.start())
        assertNull(listeners.flow.value)
        listeners.update(9050)
        assertTrue(listeners.snapshot().second > first.second)
    }

    @Test
    fun runTokenRejectsStaleCallbacksAcrossStopAndRestart() {
        val listeners = TorListenerState<Int>()
        val first = checkNotNull(listeners.startRun())
        assertTrue(listeners.isActive(first))
        listeners.update(9050, first)
        assertEquals(9050, listeners.flow.value)

        listeners.reset(wantDaemon = false)
        val second = checkNotNull(listeners.startRun())
        assertTrue(listeners.isActive(second))
        assertTrue(second != first)

        // A callback carrying the revoked run token cannot republish even the same port.
        listeners.update(9050, first)
        assertNull(listeners.flow.value)
        listeners.update(9050, second)
        assertEquals(9050, listeners.flow.value)

        // An unexpected daemon stop rotates the token and clears the endpoint.
        val third = checkNotNull(listeners.restartRunIfActive(second))
        assertTrue(third != second)
        assertFalse(listeners.isActive(second))
        assertNull(listeners.flow.value)
        listeners.update(9050, second)
        assertNull(listeners.flow.value)
        listeners.update(9050, third)
        assertEquals(9050, listeners.flow.value)

        // A stale null update cannot clear a later run.
        val fourth = listeners.restartRun()
        listeners.update(9050, fourth)
        listeners.update(null, third)
        assertEquals(9050, listeners.flow.value)
        listeners.update(null, fourth)
        assertNull(listeners.flow.value)
    }

    @Test
    fun abandonRunClearsWantedSoALaterStartCanRetry() {
        val listeners = TorListenerState<Int>()
        val first = checkNotNull(listeners.startRun())
        listeners.update(9050, first)
        listeners.abandonRun(first)
        assertFalse(listeners.isActive(first))
        assertFalse(listeners.wanted)
        assertNull(listeners.flow.value)
        val retry = checkNotNull(listeners.startRun())
        assertTrue(listeners.isActive(retry))
    }

    @Test
    fun restartRunOnlyRotatesActiveToken() {
        val listeners = TorListenerState<Int>()
        val first = checkNotNull(listeners.startRun())
        assertNull(listeners.startRun())
        val second = checkNotNull(listeners.restartRunIfActive(first))
        assertTrue(second != first)
        assertNull(listeners.restartRunIfActive(first))

        listeners.reset(wantDaemon = false)
        assertNull(listeners.restartRunIfActive(second))
        assertNull(listeners.activeToken())
        assertFalse(listeners.isActive(second))
    }
}
