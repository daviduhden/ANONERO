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

package io.anonero.ui.home.spend

import io.anonero.model.PendingPayment
import io.anonero.model.SigningSummary
import io.anonero.ui.home.graph.routes.ReviewTransactionRoute
import io.anonero.ui.home.spend.qr.persistImportedData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewDestinationsTest {
    private val pending = ReviewModel(amount = 3L, fee = 1L, total = 4L)
    private val request = PendingPayment(0, listOf("first", "second"), listOf(1L, 2L))
    private val prepared = pending.copy(pendingRows = request.review(0, 3L))
    private val route = ReviewTransactionRoute("", listOf("first", "second"), listOf(1L, 2L))

    @Test
    fun importedOutputsOverrideStaleRouteEvenWhenTotalsMatch() {
        val outputs = listOf(SigningSummary.Destination("imported", 3L))
        val imported = pending.copy(summary = SigningSummary(1L, outputs, 3L, 1L, null, 16L))
        assertEquals(outputs, imported.reviewDestinations(route))
        val split = checkNotNull(imported.summary).copy(txCount = 2L)
        assertNull(imported.copy(summary = split).reviewDestinations(route))
        assertNull(imported.copy(confirmationMessage = "conflicting").reviewDestinations(route))
    }

    @Test
    fun unparsedConfirmationNeverUsesRouteRows() {
        assertEquals(emptyList<SigningSummary.Destination>(), pending.copy(confirmationMessage = "raw").reviewDestinations(route))
        assertNull(pending.copy(confirmationMessage = " ").reviewDestinations(route))
    }

    @Test
    fun importRequiresSuccessAndStorageInTheSameSession() {
        assertFalse(persistImportedData(null, { true }) { error("Unexpected store") })
        assertFalse(persistImportedData("Failed", { true }) { error("Unexpected store") })
        assertFalse(persistImportedData("Imported", { false }) { error("Unexpected store") })
        assertFalse(persistImportedData("Imported", { true }) { false })
        var unlocked = true
        assertFalse(
            persistImportedData("Imported", { unlocked }) {
                unlocked = false
                true
            },
        )
        assertTrue(persistImportedData("Imported", { true }) { true })
    }

    @Test
    fun pendingPaymentNeedsCompleteConsistentRows() {
        assertEquals(
            listOf(SigningSummary.Destination("first", 1L), SigningSummary.Destination("second", 2L)),
            prepared.reviewDestinations(route),
        )
        assertNull(prepared.reviewDestinations(route.copy(amounts = listOf(3L))))
        assertNull(prepared.reviewDestinations(route.copy(amounts = listOf(1L, 3L))))
        assertNull(prepared.reviewDestinations(route.copy(amounts = listOf(0L, 3L))))
        assertNull(prepared.reviewDestinations(route.copy(amounts = listOf(Long.MAX_VALUE, 4L))))
        assertNull(prepared.reviewDestinations(route.copy(toAddress = "conflicting")))
        assertNull(prepared.reviewDestinations(ReviewTransactionRoute("")))
        assertNull(pending.reviewDestinations(route))
        assertNull(prepared.reviewDestinations(route.copy(addresses = listOf("second", "first"))))
        assertNull(prepared.reviewDestinations(route.copy(amounts = listOf(2L, 1L))))
        assertNull(request.review(1, 3L))
        assertNull(request.review(0, 4L))
        val sweep = pending.copy(pendingRows = PendingPayment(0, listOf("first"), null).review(0, 3L))
        assertNull(sweep.reviewDestinations(ReviewTransactionRoute("other")))
        assertEquals(
            listOf(SigningSummary.Destination("first", 3L)),
            sweep.reviewDestinations(ReviewTransactionRoute("first")),
        )
    }
}
