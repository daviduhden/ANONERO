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

package dev.uhden.ui.home.spend

import dev.uhden.model.PendingPayment
import dev.uhden.model.SigningSummary
import dev.uhden.ui.home.graph.routes.ReviewDraftKind
import dev.uhden.ui.home.graph.routes.ReviewRequest
import dev.uhden.ui.home.spend.qr.persistImportedData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewDestinationsTest {
    private val pending = ReviewModel(amount = 3L, fee = 1L, total = 4L)
    private val request = PendingPayment(0, listOf("first", "second"), listOf(1L, 2L))
    private val prepared = pending.copy(pendingRows = request.review(0, 3L))
    private val route =
        ReviewRequest(
            toAddress = "",
            draftKind = ReviewDraftKind.MULTI_PENDING,
            addresses = listOf("first", "second"),
            amounts = listOf(1L, 2L),
        )
    private val importedRoute = ReviewRequest(toAddress = "", draftKind = ReviewDraftKind.UNSIGNED_IMPORT)
    private val singleRoute =
        ReviewRequest(
            toAddress = "first",
            draftKind = ReviewDraftKind.SINGLE_PENDING,
            singleAmount = 3L,
        )

    @Test
    fun hiddenReviewRequiresLocalRevealAndLockAlwaysWins() {
        assertFalse(reviewVisible(hidden = true, revealed = false, locked = false))
        assertTrue(reviewVisible(hidden = true, revealed = true, locked = false))
        assertTrue(reviewVisible(hidden = false, revealed = false, locked = false))
        assertFalse(reviewVisible(hidden = false, revealed = true, locked = true))
        assertFalse(reviewVisible(hidden = true, revealed = true, locked = true))
    }

    @Test
    fun importedOutputsRequireAnUnsignedRequestAndRejectStaleRouteFields() {
        val outputs = listOf(SigningSummary.Destination("imported", 3L))
        val imported = pending.copy(summary = SigningSummary(1L, outputs, 3L, 1L, null, 16L))
        assertEquals(outputs, imported.reviewDestinations(importedRoute))
        assertNull(imported.reviewDestinations(null))
        assertNull(imported.reviewDestinations(route))
        assertNull(imported.reviewDestinations(importedRoute.copy(toAddress = "stale")))
        assertNull(imported.reviewDestinations(importedRoute.copy(addresses = listOf("stale"), amounts = listOf(3L))))
        assertNull(imported.reviewDestinations(importedRoute.copy(singleAmount = 3L)))
        assertNull(imported.reviewDestinations(importedRoute.copy(paymentId = "synthetic")))
        val split = checkNotNull(imported.summary).copy(txCount = 2L)
        assertNull(imported.copy(summary = split).reviewDestinations(importedRoute))
        assertNull(imported.copy(confirmationMessage = "conflicting").reviewDestinations(importedRoute))
    }

    @Test
    fun unparsedConfirmationNeverUsesRouteRows() {
        val raw = pending.copy(confirmationMessage = "raw")
        assertEquals(emptyList<SigningSummary.Destination>(), raw.reviewDestinations(importedRoute))
        assertNull(raw.reviewDestinations(route))
        assertNull(pending.copy(confirmationMessage = " ").reviewDestinations(importedRoute))
        assertNull(pending.copy(pendingRows = prepared.pendingRows, confirmationMessage = "raw").reviewDestinations(importedRoute))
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
        assertNull(prepared.reviewDestinations(route.copy(singleAmount = 3L)))
        assertNull(prepared.reviewDestinations(ReviewRequest(toAddress = "", draftKind = ReviewDraftKind.UNSIGNED_IMPORT)))
        assertNull(prepared.reviewDestinations(singleRoute))
        assertNull(pending.reviewDestinations(route))
        assertNull(prepared.reviewDestinations(route.copy(addresses = listOf("second", "first"))))
        assertNull(prepared.reviewDestinations(route.copy(amounts = listOf(2L, 1L))))
        assertNull(prepared.reviewDestinations(ReviewRequest(toAddress = "", draftKind = ReviewDraftKind.MULTI_PENDING)))
        assertNull(request.review(1, 3L))
        assertNull(request.review(0, 4L))
        val sweep = pending.copy(pendingRows = PendingPayment(0, listOf("first"), null).review(0, 3L))
        assertNull(sweep.reviewDestinations(singleRoute.copy(toAddress = "other")))
        assertNull(sweep.reviewDestinations(singleRoute.copy(singleAmount = 2L)))
        assertNull(sweep.reviewDestinations(singleRoute.copy(singleAmount = null)))
        assertNull(sweep.reviewDestinations(singleRoute.copy(addresses = listOf("first"), amounts = listOf(3L))))
        assertEquals(
            listOf(SigningSummary.Destination("first", 3L)),
            sweep.reviewDestinations(singleRoute),
        )
    }

    @Test
    fun singleSendAmountMustMatchTheReviewedNativeAmount() {
        val single =
            pending.copy(
                pendingRows = PendingPayment(0, listOf("first"), listOf(3L)).review(0, 3L),
            )
        assertEquals(listOf(SigningSummary.Destination("first", 3L)), single.reviewDestinations(singleRoute))
        assertNull(single.reviewDestinations(singleRoute.copy(singleAmount = 4L)))
        assertNull(single.reviewDestinations(singleRoute.copy(singleAmount = 2L)))
        assertNull(single.reviewDestinations(singleRoute.copy(singleAmount = null)))
        assertNull(
            single.reviewDestinations(
                singleRoute.copy(
                    draftKind = ReviewDraftKind.UNSIGNED_IMPORT,
                    toAddress = "",
                    singleAmount = null,
                ),
            ),
        )
    }

    @Test
    fun pendingReviewBindsThePaymentIdToTheNativeDraft() {
        val paymentId = "ab".repeat(32)
        val withPayment = prepared.copy(paymentId = paymentId)
        assertEquals(prepared.pendingRows, withPayment.reviewDestinations(route.copy(paymentId = paymentId)))
        assertNull(withPayment.reviewDestinations(route))
        assertNull(prepared.reviewDestinations(route.copy(paymentId = paymentId)))
        val singleWithPayment =
            pending.copy(
                pendingRows = PendingPayment(0, listOf("first"), listOf(3L), paymentId).review(0, 3L),
                paymentId = paymentId,
            )
        assertEquals(
            listOf(SigningSummary.Destination("first", 3L)),
            singleWithPayment.reviewDestinations(singleRoute.copy(paymentId = paymentId)),
        )
        assertNull(singleWithPayment.reviewDestinations(singleRoute))
        assertNull(singleWithPayment.reviewDestinations(singleRoute.copy(paymentId = "cd".repeat(32))))
    }

    @Test
    fun reviewDraftBindingRequiresExactCurrentWrapperKindAndRole() {
        val pendingDraft = Any()
        val replacement = Any()
        val unsignedDraft = Any()
        assertTrue(reviewDraftBindingMatches(ReviewDraftKind.SINGLE_PENDING, pendingDraft, pendingDraft, null, null, 0, false))
        assertTrue(reviewDraftBindingMatches(ReviewDraftKind.MULTI_PENDING, pendingDraft, pendingDraft, null, null, 0, true))
        assertFalse(reviewDraftBindingMatches(ReviewDraftKind.SINGLE_PENDING, replacement, pendingDraft, null, null, 0, false))
        assertFalse(reviewDraftBindingMatches(ReviewDraftKind.MULTI_PENDING, null, pendingDraft, null, null, 0, false))
        assertFalse(reviewDraftBindingMatches(ReviewDraftKind.SINGLE_PENDING, unsignedDraft, null, unsignedDraft, 0, 0, false))
        assertFalse(reviewDraftBindingMatches(ReviewDraftKind.UNSIGNED_IMPORT, pendingDraft, pendingDraft, null, null, 0, false))
        assertTrue(reviewDraftBindingMatches(ReviewDraftKind.UNSIGNED_IMPORT, unsignedDraft, null, unsignedDraft, 0, 0, false))
        assertFalse(reviewDraftBindingMatches(ReviewDraftKind.UNSIGNED_IMPORT, unsignedDraft, null, unsignedDraft, 0, 0, true))
        assertFalse(reviewDraftBindingMatches(ReviewDraftKind.UNSIGNED_IMPORT, unsignedDraft, null, unsignedDraft, 1, 0, false))
        assertFalse(reviewDraftBindingMatches(ReviewDraftKind.UNSIGNED_IMPORT, unsignedDraft, pendingDraft, unsignedDraft, 0, 0, false))
        assertFalse(reviewDraftBindingMatches(ReviewDraftKind.SINGLE_PENDING, pendingDraft, pendingDraft, unsignedDraft, 0, 0, false))
    }

    @Test
    fun clearedRetainedReviewRequestRejectsStaleCallbacks() {
        val retained = ReviewRequest(toAddress = "first", draftKind = ReviewDraftKind.SINGLE_PENDING, singleAmount = 3L)
        assertSame(retained, currentReviewRequest(retained, retained))
        assertNull(currentReviewRequest(null, retained))
        assertNull(currentReviewRequest(retained.copy(toAddress = "replacement"), retained))
    }
}
