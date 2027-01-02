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
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyImageApprovalTest {
    @Test
    fun approvalCannotBeReused() {
        val target = KeyImageApproval("fixture") { true }
        val events = mutableListOf<String>()

        fun runImport() =
            target.importOnce({ events.add("clear") }, { error("Unexpected fault") }) { endpoint ->
                events.add(endpoint)
                "imported"
            }
        assertEquals("imported", runImport())
        assertThrows(IllegalStateException::class.java) { runImport() }
        assertEquals(listOf("clear", "fixture", "clear"), events)
    }

    @Test
    fun staleRouteCannotImportAfterNativePreflight() {
        var current = true
        var clears = 0
        val target = KeyImageApproval("fixture") { current }
        assertThrows(IllegalStateException::class.java) {
            target.importOnce({
                current = false
                clears++
                true
            }, { error("Unexpected fault") }) { throw AssertionError() }
        }
        assertEquals(2, clears)
    }

    @Test
    fun failedImportRechecksUntrustedStateAndFailedResetFaultsSession() {
        for (reset in listOf(true, false)) {
            var fault = false
            var clears = 0
            var imported = false
            val target = KeyImageApproval("fixture") { true }
            assertThrows(IllegalStateException::class.java) {
                target.importOnce({
                    ++clears == 1 || reset
                }, { fault = true }) {
                    imported = true
                    error("Import failed")
                }
            }
            assertTrue(imported)
            assertEquals(!reset, fault)
            assertEquals(2, clears)
        }
    }

    @Test
    fun staleDecisionOrBlankEndpointCannotReachNativeCode() {
        for (target in listOf(KeyImageApproval("fixture") { false }, KeyImageApproval(" ") { true })) {
            assertThrows(IllegalStateException::class.java) {
                target.importOnce({ throw AssertionError() }, { throw AssertionError() }) { throw AssertionError() }
            }
        }
    }

    @Test
    fun failedPreflightConsumesDecisionWithoutImporting() {
        val target = KeyImageApproval("fixture") { true }
        var clears = 0
        repeat(2) {
            assertThrows(IllegalStateException::class.java) {
                target.importOnce({ ++clears > 1 }, { throw AssertionError() }) { throw AssertionError() }
            }
        }
        assertEquals(2, clears)
    }

    @Test
    fun failedFinalReadbackRejectsAnOtherwiseSuccessfulImport() {
        val target = KeyImageApproval("fixture") { true }
        var clears = 0
        var fault = false
        assertThrows(IllegalStateException::class.java) {
            target.importOnce({ ++clears == 1 }, { fault = true }) { "imported" }
        }
        assertTrue(fault)
        assertEquals(2, clears)
    }
}
