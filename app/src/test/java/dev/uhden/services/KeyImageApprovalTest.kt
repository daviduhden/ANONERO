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
        val changes = mutableListOf<Boolean>()

        fun runImport() = target.importOnce(changes::add, { error("Unexpected fault") }) { "imported" }
        assertEquals("imported", runImport())
        assertThrows(IllegalStateException::class.java) { runImport() }
        assertEquals(listOf(true, false), changes)
    }

    @Test
    fun staleRouteCannotImportEvenWhenTrustWasJustSet() {
        var current = true
        val changes = mutableListOf<Boolean>()
        val target = KeyImageApproval("fixture") { current }
        assertThrows(IllegalStateException::class.java) {
            target.importOnce({
                current = false
                changes.add(it)
            }, { error("Unexpected fault") }) { throw AssertionError() }
        }
        assertEquals(listOf(true, false), changes)
    }

    @Test
    fun failedImportRestoresTrustAndFailedResetFaultsSession() {
        for (reset in listOf(true, false)) {
            var fault = false
            val changes = mutableListOf<Boolean>()
            val target = KeyImageApproval("fixture") { true }
            assertThrows(IllegalStateException::class.java) {
                target.importOnce({
                    changes.add(it)
                    it || reset
                }, { fault = true }) { error("Import failed") }
            }
            assertEquals(!reset, fault)
            assertEquals(listOf(true, false), changes)
        }
    }

    @Test
    fun staleDecisionNeverElevatesTrust() {
        val target = KeyImageApproval("fixture") { false }
        val changes = mutableListOf<Boolean>()
        assertThrows(IllegalStateException::class.java) {
            target.importOnce(changes::add, { error("Unexpected fault") }) { throw AssertionError() }
        }
        assertTrue(changes.isEmpty())
    }
}
