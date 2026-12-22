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

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileCleanupTest {
    @Test
    fun `cleanup continues through later steps after a failure and reports it`() {
        val attempted = mutableListOf<String>()
        var failureReported = false
        val actions =
            listOf<() -> Unit>(
                {
                    attempted += "modern-secret"
                    error("injected cleanup failure")
                },
                { attempted += "legacy-secret" },
                { attempted += "profile-preferences" },
            )

        val results =
            actions.map { action ->
                WalletProfileStore.attemptCleanupStep(
                    action = action,
                    onFailure = { failureReported = true },
                )
            }

        assertEquals(listOf(false, true, true), results)
        assertEquals(listOf("modern-secret", "legacy-secret", "profile-preferences"), attempted)
        assertTrue(failureReported)
    }

    @Test
    fun `cleanup step succeeds when the action completes`() {
        assertTrue(
            WalletProfileStore.attemptCleanupStep(
                action = {},
                onFailure = { error("unexpected failure callback") },
            ),
        )
    }

    @Test
    fun `cancellation aborts cleanup instead of being swallowed`() {
        val cancellation = CancellationException("injected cancellation")
        val thrown =
            assertThrows(CancellationException::class.java) {
                WalletProfileStore.attemptCleanupStep(
                    action = { throw cancellation },
                    onFailure = { error("cancellation must not be reported as a recoverable failure") },
                )
            }

        assertSame(cancellation, thrown)
    }
}
